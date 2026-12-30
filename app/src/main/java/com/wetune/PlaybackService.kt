package com.wetune

import androidx.compose.ui.graphics.toArgb
import android.app.PendingIntent
import coil3.request.allowHardware
import coil3.toBitmap
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.common.Format
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.wetune.sources.Track
import com.wetune.youtube.InnerTube
import com.wetune.youtube.Sync
import com.wetune.youtube.YouTube
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.pow

/** Owns ExoPlayer + MediaSession: background playback, notification, lock screen, queue persistence. */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private lateinit var player: ExoPlayer
    private lateinit var session: MediaSession
    private val scope = MainScope()
    private var sleepJob: Job? = null
    private var tracking: Pair<String, String>? = null // trackId to YouTube playback-tracking URL
    private var registered: String? = null
    private var radioFor: String? = null
    private var retried: String? = null // song already retried once after a playback error
    private val queueFile get() = queueFile(this)
    private lateinit var dataSource: DefaultDataSource.Factory

    // ---- crossfade: a song that's playing is never moved (Bluetooth headphones hold up to a second of sound that can't
    // be taken back, so a move repeats or skips). At the fade's start a fresh player takes over the session with the
    // same queue and starts the next song, fading in; the old player plays out its song, fading away, then is released. ----

    private var tail: ExoPlayer? = null // the previous player, finishing the old song
    private var fadeJob: Job? = null
    private var xfTo: String? = null // the song the new player started with for this crossfade
    private var outputDevice: android.media.AudioDeviceInfo? = null // the output picked in Audio (every player plays there)
    private val musicAttrs = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build()

    /** A player set up as WeTune plays: its buffering, sources, outputs and the service's listeners. */
    private fun newPlayer(focus: Boolean): ExoPlayer = ExoPlayer.Builder(this, renderers)
        // start after 1.5 s of audio (0.7 s started on too thin a buffer and stuttered), 4 s after a rebuffer; a deep buffer once playing
        // (loading resumes with 50 s left, not 15: the connection left idle is often dead by then, and noticing takes up to 30 s)
        .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(50_000, 50_000, 1_500, 4_000).build())
        .setMediaSourceFactory(DefaultMediaSourceFactory(dataSource).setLoadErrorHandlingPolicy(RangedSource.Retries()))
        .setAudioAttributes(musicAttrs, focus)
        .setHandleAudioBecomingNoisy(Settings.pauseOnUnplug)
        .setWakeMode(C.WAKE_MODE_NETWORK)
        .build().apply {
            skipSilenceEnabled = Settings.skipSilence
            setPreferredAudioDevice(outputDevice)
            addListener(listener)
            addAnalyticsListener(audioWatcher)
            addAnalyticsListener(AudioLog(this, ++playerNo))
            addAnalyticsListener(PlayLog.Watcher(this, scope) { this === player })
            builtTee?.let { tee -> addAnalyticsListener(object : AnalyticsListener { // this player's song, for its tempo
                override fun onMediaItemTransition(eventTime: AnalyticsListener.EventTime, mediaItem: MediaItem?, reason: Int) { tee.song = mediaItem?.track()?.id }
            }) }
        }

    /** Half a second of sound waits in the speaker's own buffer (Media3 1.5's 250 ms ran dry on a short stall; its newer versions use 500 too). */
    private val renderers by lazy {
        object : androidx.media3.exoplayer.DefaultRenderersFactory(this) {
            override fun buildAudioSink(context: android.content.Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
                Tempo.Tee().also { builtTee = it }.let { tee -> androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(context).setEnableFloatOutput(enableFloatOutput).setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioTrackBufferSizeProvider(androidx.media3.exoplayer.audio.DefaultAudioTrackBufferSizeProvider.Builder().setMinPcmBufferDurationUs(500_000).build())
                    .setAudioProcessorChain(withEqualizer(androidx.media3.exoplayer.audio.DefaultAudioSink.DefaultAudioProcessorChain(arrayOf(androidx.media3.exoplayer.audio.TeeAudioProcessor(tee)), gapsOnly(), androidx.media3.common.audio.SonicAudioProcessor())))
                    .build() }
        }
    }

    private var playerNo = 0
    private var builtTee: Tempo.Tee? = null // the tee of the sink the player being built just got (built inside ExoPlayer.Builder.build)

    /**
     * One player's sound in the log (adb logcat -s WeTuneAudio), by its number, so an overlap of two shows. It stays on
     * the old player through a crossfade, when the other listeners have moved on.
     */
    private inner class AudioLog(private val p: ExoPlayer, private val n: Int) : AnalyticsListener {
        private var seeking = false // a seek buffers too; that's no rebuffer
        private var seeks = 0
        private var check: Job? = null

        private fun log(what: String) { AudioTrace.add("p$n${if (p === player) "" else " (old)"} $what") }

        override fun onAudioTrackInitialized(eventTime: AnalyticsListener.EventTime, c: AudioSink.AudioTrackConfig) =
            log("sink: ${c.sampleRate} Hz, ${Integer.bitCount(c.channelConfig)} ch, encoding ${c.encoding}, buffer ${c.bufferSize} bytes, offload ${c.offload}")

        override fun onAudioInputFormatChanged(eventTime: AnalyticsListener.EventTime, f: Format, r: DecoderReuseEvaluation?) =
            log("format: ${f.sampleMimeType} ${f.codecs.orEmpty()}, ${f.sampleRate} Hz, ${f.channelCount} ch")

        override fun onIsPlayingChanged(eventTime: AnalyticsListener.EventTime, isPlaying: Boolean) {
            log("${if (isPlaying) "sounds" else "silent"}: ${p.currentMediaItem?.mediaId} at ${p.currentPosition} ms, speed ${p.playbackParameters.speed}, pitch ${p.playbackParameters.pitch}, skip silence ${p.skipSilenceEnabled}, volume ${p.volume}, ${p.totalBufferedDuration} ms buffered, ${AudioInfo.bandwidthKbps} kbps, players sounding ${listOfNotNull(player, tail).count { it.isPlaying }}")
            check?.cancel()
            if (isPlaying) check = scope.launch {
                // the song's clock against the wall's: ahead = sound skipped or fast, behind = it stalled
                val from = p.currentPosition; val at = android.os.SystemClock.elapsedRealtime(); val dry = AudioInfo.underruns; val s = seeks
                lateMax = 0
                delay(3_000)
                log("first ${android.os.SystemClock.elapsedRealtime() - at} ms: song moved ${p.currentPosition - from} ms${if (seeks != s) " (with a seek)" else ""}, ${AudioInfo.underruns - dry} underruns, main thread late up to $lateMax ms, volume ${p.volume}")
            }
        }

        override fun onPositionDiscontinuity(eventTime: AnalyticsListener.EventTime, old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK) { seeking = true; seeks++; log("seek ${old.positionMs} → ${new.positionMs} ms") }
            // INTERNAL: the sound's timestamps jumped without a seek
            if (reason == Player.DISCONTINUITY_REASON_INTERNAL) log("position jumped ${old.positionMs} → ${new.positionMs} ms")
        }

        override fun onPlaybackStateChanged(eventTime: AnalyticsListener.EventTime, state: Int) {
            if (state == Player.STATE_READY) seeking = false
            // playing ran dry: a rebuffer (counted beside the dropouts in the Audio room)
            if (state == Player.STATE_BUFFERING && p.playWhenReady && p.currentPosition > 0 && !seeking) {
                AudioInfo.rebuffers++
                log("rebuffer: ${p.totalBufferedDuration} ms buffered, ${AudioInfo.bandwidthKbps} kbps, song ${p.currentMediaItem?.mediaId}")
            }
        }

        override fun onAudioUnderrun(eventTime: AnalyticsListener.EventTime, bufferSize: Int, bufferSizeMs: Long, elapsedSinceLastFeedMs: Long) {
            AudioInfo.underruns++
            log("underrun: buffer $bufferSizeMs ms, $elapsedSinceLastFeedMs ms since last feed, ${p.totalBufferedDuration} ms buffered, main thread last late by $late ms, ${android.os.SystemClock.elapsedRealtime() - lateAt} ms ago")
        }

        // e.g. UnexpectedDiscontinuityException: samples missing from the stream, heard as a jump ahead
        override fun onAudioSinkError(eventTime: AnalyticsListener.EventTime, e: Exception) = log("sink error: ${e.javaClass.simpleName}: ${e.message?.take(120)}")
    }

    // how late the main thread ran: the last time it was held up, and the most since a song began to sound
    private var late = 0L
    private var lateAt = 0L
    private var lateMax = 0L

    private fun crossfadeTick() {
        val cf = (Settings.crossfade.toIntOrNull() ?: 0) * 1000L
        if (cf <= 0 || tail != null || seekJob != null || !player.isPlaying || player.repeatMode == Player.REPEAT_MODE_ONE || !player.hasNextMediaItem()) return
        val d = player.duration
        if (d == C.TIME_UNSET || d < cf * 3) return // short songs play whole
        val known = songEnd(d)
        val end = fadeEnd(d, cf, known)
        if (end - player.currentPosition > cf) return
        // album songs that run into each other: the player goes on by itself, without a gap (not when the next one starts at its best part)
        val a = player.currentMediaItem?.track(); val b = player.getMediaItemAt(player.nextMediaItemIndex).track()
        if (a != null && b != null && !Settings.startAtBestPart && flowsInto(a, b, known)) return
        startCrossfade((end - player.currentPosition).coerceAtLeast(500), byHand = false, end = end)
    }

    private val ends = HashMap<String, SongEnd?>() // by audio file, this run's; null: being looked at, or not known

    /** Where the playing song's sound ends, once known. Looked up when the song has loaded to its end ([d]), so it's all on the phone. */
    private fun songEnd(d: Long): SongEnd? {
        if (player.bufferedPosition < d) return null
        val m = player.currentMediaItem ?: return null
        val uri = m.localConfiguration?.uri?.let { if (it.scheme == "wetune") AudioInfo.urlFor(m.mediaId)?.let(Uri::parse) else it } ?: return null
        val key = AudioInfo.cacheKey(uri.toString())
        if (key !in ends) {
            ends[key] = null
            scope.launch { ends[key] = withContext(Dispatchers.IO) { findSongEnd(this@PlaybackService, uri, d) } }
        }
        return ends[key]
    }

    /**
     * A switch the user asked for, done as a short crossfade when "Crossfade when you switch" is on and music is playing.
     * [list] null: a song of the current queue at [index]; else a new queue starting at [index]. False: not faded,
     * the caller switches as usual.
     */
    fun switchWithFade(index: Int, list: List<MediaItem>? = null): Boolean {
        if (Settings.crossfade == "0") return false // switches fade whenever crossfade is on
        val count = list?.size ?: player.mediaItemCount
        if (index !in 0 until count) return false
        if (!player.isPlaying) {
            if (tail == null || !player.playWhenReady) return false
            // switched again before the last pick made a sound: the song still heard holds on, for the newest pick
            xfTo = (list?.get(index) ?: player.getMediaItemAt(index)).mediaId
            if (list != null) player.setMediaItems(list, index, 0) else player.seekTo(index, 0)
            player.prepare()
            return true
        }
        fadeJob?.cancel(); fadeJob = null
        tail?.let(::letGo); tail = null // a switch during a fade: the older song goes quickly, the newer one fades out from where it is
        startCrossfade(Fades.SKIP, index, list)
        return true
    }


    /** [to]: the song to fade into (default: the next one); [list]: a new queue to play instead of the current one; [end]: where the old song's sound ends. */
    private fun startCrossfade(fadeMs: Long, to: Int = player.nextMediaItemIndex, list: List<MediaItem>? = null, byHand: Boolean = true, end: Long? = null) {
        seekJob?.cancel(); seekJob = null
        val a = player
        val next = to
        val items = list ?: (0 until a.mediaItemCount).map(a::getMediaItemAt)
        // the same queue keeps its shuffled order; a new one gets a fresh shuffle (as setMediaItems would)
        val order = if (a.shuffleModeEnabled && list == null) playOrder(a.currentTimeline, true) else null // so the new player keeps the same shuffle
        val shuffleNew = a.shuffleModeEnabled && list != null
        val from = a.volume
        // the old player leaves the service: its events no longer count, it keeps playing out its song
        a.removeListener(listener); a.removeAnalyticsListener(audioWatcher)
        a.pauseAtEndOfMediaItems = true // it only finishes this song, never moves on through its copy of the queue
        tail = a
        // the old player keeps only its own song: it never preloads the next one alongside the new player
        a.removeMediaItems(a.currentMediaItemIndex + 1, a.mediaItemCount); a.removeMediaItems(0, a.currentMediaItemIndex)
        if (!byHand) a.currentMediaItem?.let { PlayStats.stopped(it.mediaId, 0) } // played to its end: from the top next time
        xfTo = items[next].mediaId
        AudioTrace.add("crossfade to $xfTo: ${if (byHand) "switched by hand" else "the song's end"}, $fadeMs ms")
        val b = newPlayer(focus = false)
        player = b
        level = 0f
        b.repeatMode = a.repeatMode
        // "Start songs at their best part": the next song comes in at it when it's already known
        val startAt = if (Settings.startAtBestPart) items[next].track()?.takeIf { it.source == "yt" }?.let { com.wetune.youtube.BestPart.cached(it.ref)?.jump } ?: 0L else 0L
        b.setMediaItems(items, next, startAt)
        if (order != null) { b.setShuffleOrder(androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder(order, System.nanoTime())); b.shuffleModeEnabled = true }
        if (shuffleNew) b.shuffleModeEnabled = true
        b.prepare(); b.play()
        // audio focus moves to the new player (the old one plays on without it for the few seconds left)
        a.setAudioAttributes(musicAttrs, false); b.setAudioAttributes(musicAttrs, true)
        session.player = b
        if (tail !== a) return // refused the audio focus (a call): already ended
        fadeJob = scope.launch {
            var last = android.os.SystemClock.elapsedRealtime(); var waited = 0L; var sounded = 0L; var length = fadeMs
            while (true) {
                val now = android.os.SystemClock.elapsedRealtime(); val dt = now - last; last = now
                // the new song loading, then playing; while it stalls after that, both stay as they are
                if (player.isPlaying) { if (sounded == 0L) length = ((end ?: a.duration) - a.currentPosition).coerceIn(500, maxOf(fadeMs, 500)); sounded += dt }
                else if (sounded == 0L) waited += dt
                val (old, new) = Fades.cross(waited, sounded, length, byHand)
                a.volume = from * old
                level = new
                if (sounded >= length) break
                delay(30)
            }
            fadeJob = null
            endCrossfade()
        }
    }

    /** Releases the old player (the old song's end) and puts the playing one at its song's loudness. */
    private fun endCrossfade() {
        if (tail != null) AudioTrace.add("crossfade over")
        fadeJob?.cancel(); fadeJob = null
        tail?.release(); tail = null
        level = 1f
    }

    /** Releases a player that's still heard, its sound gone in a blink instead of cut. */
    private fun letGo(p: ExoPlayer) {
        val from = p.volume
        scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { try { ramp(120) { p.volume = from * (1 - it) } } finally { p.release() } }
    }

    companion object {
        /** The running service (same process as the app), so the app can ask for a faded switch directly. */
        var live: PlaybackService? = null; private set
        fun queueFile(ctx: android.content.Context) = File(ctx.filesDir, "queue.json")
    }

    // ---- the home screen widget (Widget.kt) ----

    val song: Track? get() = player.currentMediaItem?.track()
    /** Whether Play / Pause shows Pause, as in the app. */
    val wanted: Boolean get() = Playback.wants(player)
    /** Asked to play, but not in the foreground yet. */
    val starting: Boolean get() = wanted && !isPlaybackOngoing
    private var onWidget: Pair<String?, Boolean>? = null

    /** A widget button. [cold]: the player was closed, so next and previous start it playing too. */
    internal fun press(b: Widget.Button, cold: Boolean) {
        when (b) {
            Widget.Button.TOGGLE -> Playback.toggle(player)
            Widget.Button.NEXT -> Playback.next(player)
            Widget.Button.PREVIOUS -> Playback.prev(player)
        }
        if (cold && !player.playWhenReady) player.play()
    }


    /**
     * "Start songs at their best part": a song that just started jumps to the part people replay most. Known already
     * (looked up ahead with the queue): at once; else when the lookup answers, faded like a seek. Not on a repeat-one
     * replay, nor for the paused song put back at launch, nor once the song is already past its start.
     */
    private var restoring = false

    private fun startAtBestPart(t: Track, reason: Int) {
        if (!Settings.startAtBestPart || t.source != "yt" || reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) return
        if (restoring) return // the paused song put back at launch stays where it was
        fun still(r: com.wetune.youtube.BestPart.Range) =
            player.currentMediaItem?.mediaId == t.id && player.currentPosition <= 20_000 && player.currentPosition < r.jump - 3_000
        // known: the song hasn't made a sound yet, so it simply starts there
        com.wetune.youtube.BestPart.cached(t.ref)?.let { r -> if (still(r)) player.seekTo(player.currentMediaItemIndex, r.jump); return }
        // found later: once the song is really playing (and any crossfade is over), fade across like a seek
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { com.wetune.youtube.BestPart.of(t.ref) }.getOrNull() } ?: return@launch
            withTimeoutOrNull(10_000) { while (player.currentMediaItem?.mediaId == t.id && !(player.isPlaying && tail == null)) delay(50) }
            if (still(r) && !smoothSeek(r.jump)) player.seekTo(player.currentMediaItemIndex, r.jump)
        }
    }
    /** Next / previous as a short crossfade (see [switchWithFade]); previous past its first seconds restarts the song instead. */
    fun fadeNext(): Boolean = player.hasNextMediaItem() && switchWithFade(player.nextMediaItemIndex)

    private var playedNext = 0 // songs Play next put after this one (the next goes after them); reset when the song changes

    /** With shuffle on, adds [item] where Play next / Add to queue mean in the shuffled order ([queuedOrder]); false otherwise. */
    fun queueShuffled(item: MediaItem, next: Boolean): Boolean {
        if (!player.shuffleModeEnabled || player.mediaItemCount == 0) return false
        val order = queuedOrder(playOrder(player.currentTimeline, true), player.currentMediaItemIndex, playedNext, next)
        player.addMediaItem(item) // at the list's end, so no index in the order moves
        player.setShuffleOrder(androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder(order, System.nanoTime()))
        if (next) playedNext++
        return true
    }

    /** Settings › Keep my queue: [item] plays now from [ms], the queue carrying on after it ([keptAt]); false with nothing queued. */
    fun playNow(item: MediaItem, ms: Long): Boolean {
        if (player.mediaItemCount == 0) return false
        val now = player.currentMediaItemIndex
        val at = if (player.currentMediaItem?.mediaId == item.mediaId) now else { // tapped the song playing: no second copy
            val (i, order) = keptAt(player.mediaItemCount, now, if (player.shuffleModeEnabled) playOrder(player.currentTimeline, true) else null)
            player.addMediaItem(i, item)
            order?.let { player.setShuffleOrder(androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder(it, System.nanoTime())) }
            i
        }
        if (at == now || ms != 0L || !switchWithFade(at)) { player.seekTo(at, ms); if (player.playbackState == Player.STATE_IDLE) player.prepare(); player.play() }
        return true
    }

    private var seekJob: Job? = null

    /**
     * A seek while playing, softened: a quarter-second fade out (long enough that what's already queued for the
     * speaker or Bluetooth is the quiet part), the jump, then a fade back in once the new spot plays. False when it
     * isn't playing (or mid-crossfade): the caller seeks as usual.
     */
    fun smoothSeek(ms: Long): Boolean {
        if (!player.isPlaying || tail != null) return false
        seekJob?.cancel()
        val song = player.currentMediaItem?.mediaId
        seekJob = scope.launch {
            val from = level
            ramp(250) { level = from * (1 - it) }
            // skipped during the fade: the spot was the last song's
            if (player.currentMediaItem?.mediaId == song) { player.seekTo(player.currentMediaItemIndex, ms); sounding.value = false }
            sounding.first { it } // however long it loads, or stays paused: the fade in waits for the sound
            ramp(300) { level = it }
            seekJob = null
        }
        return true
    }

    /** The player is making sound (see [listener]). */
    private val sounding = MutableStateFlow(false)

    /** Runs [step] from 0 to 1 over [ms]. */
    private suspend fun ramp(ms: Long, step: (Float) -> Unit) {
        val start = android.os.SystemClock.elapsedRealtime()
        while (true) {
            val f = Fades.part(android.os.SystemClock.elapsedRealtime() - start, ms)
            step(f)
            if (f >= 1f) return
            delay(15)
        }
    }
    fun fadePrev(): Boolean = player.currentPosition <= player.maxSeekToPreviousPosition && player.hasPreviousMediaItem() && switchWithFade(player.previousMediaItemIndex)

    override fun onCreate() {
        super.onCreate()
        live = this
        // wetune://<source>?r=<ref> is resolved to a real URL on the loader thread, so network calls are fine here.
        // Cache sits under the resolver and is keyed by the real stream (YouTube video+format, JioSaavn file), so two
        // different streams for the same song can never be mixed into one cached file.
        val upstream = androidx.media3.datasource.DataSource.Factory {
            // one source per loaded song: it stays on the file it started, at the quality it started (see sameStream)
            var started: String? = null; var song: Pair<String, String>? = null
            val high by lazy { Resolver.highQuality() }
            val cached = CacheDataSource.Factory().setCache(App.cache).setCacheKeyFactory { spec -> AudioInfo.cacheKey(spec.uri.toString()) }
                .setUpstreamDataSourceFactory {
                    RangedSource(OkHttpDataSource.Factory(http).createDataSource(), AudioTrace::add) {
                        AudioTrace.add("address refused (403), asking for a new one")
                        song?.let { (source, ref) -> Resolver.forget(source, ref) }
                    }
                }
            ResolvingDataSource(cached.createDataSource()) { spec ->
                if (spec.uri.scheme != "wetune") spec
                else {
                    val source = spec.uri.authority!!; val ref = spec.uri.getQueryParameter("r")!!
                    song = source to ref
                    val fresh = Resolver.streamUrl(source, ref, high, title = spec.uri.getQueryParameter("t"), artist = spec.uri.getQueryParameter("a"), durationMs = spec.uri.getQueryParameter("d")?.toLongOrNull() ?: 0)
                    val url = sameStream(started, fresh)
                    started = url
                    AudioInfo.resolved("$source:$ref", url)
                    spec.withUri(Uri.parse(url))
                }
            }
        }
        dataSource = DefaultDataSource.Factory(this, upstream)
        if (!Settings.cacheV2) { // entries cached under the old song-id keys may mix streams; drop them once
            runCatching { App.cache.keys.toList().forEach(App.cache::removeResource) }
            Settings.cacheV2 = true
        }

        player = newPlayer(focus = true)
        Resolver.onUpgrade = { ref -> scope.launch { upgradeToMatch("yt:$ref") } }
        com.wetune.sources.Addons.warmUp() // free add-on servers sleep; wake them before the first song needs one
        session = MediaSession.Builder(this, player)
            .setBitmapLoader(NotifArt(this, scope))
            .setCallback(callback)
            .setSessionActivity(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .build()
        setMediaNotificationProvider(NotificationIcons(this))
        restoring = true; restoreQueue(); restoring = false
        watchNetwork()
        scope.launch {
            while (true) {
                val t = android.os.SystemClock.elapsedRealtime()
                delay(200)
                val by = android.os.SystemClock.elapsedRealtime() - t - 200
                if (by > 100) { late = by; lateAt = t + 200; lateMax = maxOf(lateMax, by); if (player.isPlaying) AudioTrace.add("main thread late by $by ms") }
                crossfadeTick()
            }
        }
        scope.launch { while (true) { delay(10_000); if (player.isPlaying) saveQueue() } } // the spot, should the process be killed
        // settings the player takes while it runs
        scope.launch { androidx.compose.runtime.snapshotFlow { Settings.skipSilence }.collect { player.skipSilenceEnabled = it } }
        scope.launch { androidx.compose.runtime.snapshotFlow { EqState.now().let { if (it.on) it.gains else null } }.collect { EqProcessor.target = it } }
        scope.launch { androidx.compose.runtime.snapshotFlow { Settings.pauseOnUnplug }.collect { player.setHandleAudioBecomingNoisy(it) } }
        scope.launch { androidx.compose.runtime.snapshotFlow { Settings.theme }.collect { Widget.show() } } // also the first draw
        // Automix switched on mid-song (say on the last one): top up the queue now, not only at the next song change
        scope.launch { androidx.compose.runtime.snapshotFlow { Settings.autoplay to Settings.autoplayMix }.collect { (on, _) -> if (on) { radioFor = null; player.currentMediaItem?.track()?.let(::maybeAutoplay) } } }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (Settings.stopOnSwipe) player.pause()
        if (!player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        live = null
        saveQueue(now = true)
        tail?.release()
        scope.cancel()
        session.release()
        player.release()
        Widget.show() // closed: Play, from the saved queue
        super.onDestroy()
    }

    /** Feeds [AudioInfo] with the decoded format and decoder of the song that's playing. */
    private val audioWatcher = object : AnalyticsListener {
        override fun onAudioInputFormatChanged(eventTime: AnalyticsListener.EventTime, format: Format, decoderReuseEvaluation: DecoderReuseEvaluation?) {
            AudioInfo.mime = format.sampleMimeType ?: format.containerMimeType
            AudioInfo.container = format.containerMimeType
            AudioInfo.codecs = format.codecs
            AudioInfo.bitrate = maxOf(format.averageBitrate, format.bitrate, 0)
            AudioInfo.sampleRate = maxOf(format.sampleRate, 0)
            AudioInfo.channels = maxOf(format.channelCount, 0)
        }

        override fun onAudioDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
            AudioInfo.decoder = decoderName
            AudioInfo.decoderInitMs = initializationDurationMs
        }

        override fun onAudioTrackInitialized(eventTime: AnalyticsListener.EventTime, audioTrackConfig: AudioSink.AudioTrackConfig) {
            AudioInfo.outEncoding = when (audioTrackConfig.encoding) {
                C.ENCODING_PCM_16BIT -> "16-bit PCM"; C.ENCODING_PCM_FLOAT -> "32-bit float PCM"; C.ENCODING_PCM_24BIT -> "24-bit PCM"
                C.ENCODING_PCM_32BIT -> "32-bit PCM"; C.ENCODING_PCM_8BIT -> "8-bit PCM"; else -> "Compressed (passed through)"
            }
            AudioInfo.outRate = audioTrackConfig.sampleRate
            AudioInfo.outChannels = Integer.bitCount(audioTrackConfig.channelConfig)
            AudioInfo.outBufferBytes = audioTrackConfig.bufferSize
            AudioInfo.offload = audioTrackConfig.offload
        }

        override fun onLoadError(eventTime: AnalyticsListener.EventTime, loadEventInfo: androidx.media3.exoplayer.source.LoadEventInfo, mediaLoadData: androidx.media3.exoplayer.source.MediaLoadData, error: java.io.IOException, wasCanceled: Boolean) {
            // the host only: stream URLs carry tokens
            AudioTrace.add("load error from ${loadEventInfo.uri.host}: ${error.javaClass.simpleName}: ${error.message?.take(120)}${if (wasCanceled) " (canceled)" else ""}")
        }

        override fun onBandwidthEstimate(eventTime: AnalyticsListener.EventTime, totalLoadTimeMs: Int, totalBytesLoaded: Long, bitrateEstimate: Long) {
            AudioInfo.bandwidthKbps = bitrateEstimate / 1000
        }
    }

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
            playedNext = 0
            val t = item?.track() ?: return
            retried = null
            AudioTrace.add("song ${t.id}: skip silence ${Settings.skipSilence}, crossfade ${Settings.crossfade} s, start at best part ${Settings.startAtBestPart}")
            if (tail != null && item?.mediaId != xfTo) endCrossfade() // skipped elsewhere mid-fade
            startAtBestPart(t, reason)
            // local files and downloads never go through the resolver, so their address is known right away
            item.localConfiguration?.uri?.takeIf { it.scheme != "wetune" }?.let { AudioInfo.resolved(t.id, it.toString()) }
            // not known yet: the last song's level stays until it is (most songs are turned down, so full volume would be the jump)
            (if (t.source == "yt") loudness[t.ref] else 0.0)?.let { normalize(it, starting = true) }
            saveQueue()
            tracking = null
            if (t.source == "yt") scope.launch {
                suspend fun info() = withContext(Dispatchers.IO) { runCatching { YouTube.playerInfo(t.ref) }.getOrNull() }
                val info = info()
                if (info != null) loudness[t.ref] = info.loudnessDb ?: 0.0
                info?.type?.let { PlayLog.types[t.id] = it }
                if (player.currentMediaItem?.mediaId != t.id) return@launch
                normalize(loudness[t.ref] ?: 0.0, starting = false)
                // a bot check or a network blip left this song without its history link: ask again a few times
                var url = info?.trackingUrl
                for (n in 1..3) {
                    if (url != null) break
                    delay(5_000L * n)
                    if (player.currentMediaItem?.mediaId != t.id) return@launch
                    url = info()?.trackingUrl
                }
                if (url == null) android.util.Log.w("WeTune", "history: no tracking link for ${t.title}")
                tracking = url?.let { t.id to it }
                maybeRegister()
            }
            maybeAutoplay(t)
            updateLikeButton()
            prefetchNext()
            // a few seconds in (after the song has settled), look up its other versions so the Audio sheet opens with them ready
            if (t.source == "yt") scope.launch { delay(3_000); if (player.currentMediaItem?.mediaId == t.id) Resolver.prefetchVersions(t) }
        }

        override fun onEvents(p: Player, events: Player.Events) {
            val now = song?.id to wanted
            if (now != onWidget) { onWidget = now; Widget.show() }
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) { // songs added, removed or moved
            saveQueue()
            if ((0 until player.mediaItemCount).any { player.getMediaItemAt(it).run { mediaId.startsWith("yt:") && mediaMetadata.artworkUri == null } }) MissingArt.fill()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            sounding.value = isPlaying
            if (isPlaying) maybeRegister() else saveQueue()
        }

        // paused mid-fade, even before the new song sounds, or held by a call: back to one song
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) { if (!playWhenReady && tail != null) endCrossfade() }
        override fun onPlaybackSuppressionReasonChanged(reason: Int) { if (reason != Player.PLAYBACK_SUPPRESSION_REASON_NONE && tail != null) endCrossfade() }

        override fun onPlayerError(error: PlaybackException) {
            android.util.Log.w("WeTune", "player error on ${player.currentMediaItem?.mediaMetadata?.title}: ${error.errorCodeName}", error)
            val t = player.currentMediaItem?.track()
            t?.let { Resolver.invalidate(it.source, it.ref) }
            // a broken cached copy or an expired link: drop the cached bytes and try this song once more with a fresh stream
            t?.let { tr -> AudioInfo.urlFor(tr.id)?.let { runCatching { App.cache.removeResource(AudioInfo.cacheKey(it)) } } }
            if (t != null && retried != t.id) {
                retried = t.id
                val at = player.currentPosition
                player.prepare(); player.seekTo(at); player.play()
                return
            }
            toast("Couldn't play ${t?.title ?: "this song"}, skipping")
            if (player.hasNextMediaItem()) {
                player.seekToNextMediaItem()
                player.prepare()
                player.play()
            }
        }
    }

    // the playing player's volume is [level] (the fades' part, 0..1) x [gain] (its song's loudness), each with one writer
    private var level = 1f
        set(v) { field = v; player.volume = v * gain }
    private var gain = 1f
        set(v) { field = v; player.volume = level * v }
    private var gainJob: Job? = null
    private val loudness = java.util.concurrent.ConcurrentHashMap<String, Double>() // YouTube id to its loudnessDb, this run's

    /**
     * Like YouTube: songs louder than the target are turned down by their loudnessDb; quiet songs are left alone. At once
     * before the song sounds ([starting]: it only begins now), else gliding there.
     */
    private fun normalize(loudnessDb: Double, starting: Boolean) {
        val over = if (Settings.normalize) loudnessDb.coerceAtLeast(0.0) else 0.0
        val to = 10.0.pow(-over / 20).toFloat(); val from = gain
        AudioInfo.gainDb = (-over).toFloat()
        gainJob?.cancel()
        if (starting || !player.isPlaying) gain = to
        AudioTrace.add("loudness: volume ${"%.2f".format(from)} → ${"%.2f".format(to)}${if (starting || !player.isPlaying) "" else ", gliding"}")
        if (!starting && player.isPlaying && to != from) gainJob = scope.launch { ramp(Fades.GLIDE) { gain = from + (to - from) * it } }
    }

    /** [ref]'s loudness looked up ahead, so it starts at its level. Blocking. */
    private fun learnLoudness(ref: String) {
        if (Settings.normalize && !loudness.containsKey(ref)) loudness[ref] = YouTube.playerInfo(ref).loudnessDb ?: 0.0
    }

    // ---- quality: keep stepping up to the chosen maximum ----

    private var lastLevel = -1

    /** When the connection gets better (e.g. mobile data → Wi-Fi), the playing song reloads at the higher quality. */
    private fun watchNetwork() {
        lastLevel = Resolver.level()
        // raising the maximum in Settings upgrades the playing song too
        scope.launch {
            androidx.compose.runtime.snapshotFlow { Settings.maxWifi to Settings.maxMobile }.collect {
                val now = Resolver.level()
                if (now > lastLevel) upgradeCurrent("maximum raised to ${Resolver.levelName(now)}")
                lastLevel = now
            }
        }
        val cm = getSystemService(android.net.ConnectivityManager::class.java)
        cm.registerDefaultNetworkCallback(object : android.net.ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: android.net.Network, caps: android.net.NetworkCapabilities) {
                scope.launch {
                    val now = Resolver.level()
                    val was = lastLevel
                    lastLevel = now
                    if (now > was) upgradeCurrent("connection allows ${Resolver.levelName(now)}")
                }
            }
        })
    }

    /** A better connection or a higher ceiling: the songs coming up start at the new level (the playing one isn't swapped). */
    private fun upgradeCurrent(why: String) {
        UpgradeLog.add("level up: $why")
        val next = player.nextMediaItemIndex // shuffle's next, not the list's
        if (next != C.INDEX_UNSET && next != player.currentMediaItemIndex) player.getMediaItemAt(next).let { m -> m.track()?.let { Resolver.forget(it.source, it.ref) }; refreshed(m)?.let { player.replaceMediaItem(next, it) } }
        prefetchNext()
    }

    /** Sends the play to YouTube once per song, after it actually starts playing. */
    private fun maybeRegister() {
        val (id, url) = tracking ?: return
        if (!player.isPlaying || player.currentMediaItem?.mediaId != id || registered == id || !InnerTube.signedIn || !Settings.sendHistory) return
        registered = id
        // a failed send used to lose the song for good; try again, and let a later play of it try if all fail
        scope.launch {
            for (n in 1..3) {
                if (withContext(Dispatchers.IO) { runCatching { Sync.registerPlayback(url) }.isSuccess }) return@launch
                delay(10_000L * n)
            }
            android.util.Log.w("WeTune", "history: YouTube didn't take the play")
            if (registered == id) registered = null
        }
    }

    /** Near the end of the queue, append YouTube's radio for the current song. */
    /**
     * Infinite: near the end of the queue, add similar songs. From the radio's seed first (so a radio stays on its
     * vibe), then from the song playing now once the seed's radio is used up.
     */
    private fun maybeAutoplay(t: Track) {
        if (!Settings.autoplay || radioFor == t.id) return
        if (player.currentMediaItemIndex < player.mediaItemCount - 2) return
        radioFor = t.id
        val seed = Settings.radioSeed.ifBlank { null }
        scope.launch {
            val have = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }.toSet()
            // the next page of the same radio (YouTube's continuation), not its first page again
            suspend fun radio(id: String): List<Track> {
                val token = Playback.radioNext?.takeIf { it.first == id }?.second
                val r = withContext(Dispatchers.IO) { runCatching { YouTube.radio(id, token) }.getOrNull() } ?: return emptyList()
                Playback.radioNext = r.next?.let { id to it }
                return r.tracks.filter { it.id !in have }
            }
            // a song from another source has no YouTube radio: more by its artist instead
            val more = if (Settings.autoplayMix == "artist" || t.source != "yt") withContext(Dispatchers.IO) { runCatching { YouTube.byArtist(t.artist) }.getOrDefault(emptyList()) }.filter { it.id !in have }
                // no seed (an album or playlist ran out): the song playing now starts the radio later top-ups continue
                else seed?.let { radio(it) }.orEmpty().ifEmpty { radio(t.ref).also { if (it.isNotEmpty() && Settings.radioSeed.isBlank()) Settings.radioSeed = t.ref } }
            if (more.isEmpty()) { radioFor = null; return@launch } // nothing found (offline?): try again on the next chance
            // Start radio fetches the same songs alongside this: skip what it added meanwhile, or every song comes twice
            val now = (0 until player.mediaItemCount).mapTo(HashSet()) { player.getMediaItemAt(it).mediaId }
            val ended = player.playbackState == Player.STATE_ENDED
            player.addMediaItems(more.filter { it.id !in now }.map { it.toMediaItem() })
            // Automix turned on after the last song finished: carry on into the songs just added
            if (ended) { player.seekToNextMediaItem(); player.prepare(); player.play() }
        }
    }

    private val callback = object : MediaSession.Callback {
        // next / previous from the notification, lock screen or headphone buttons: the same short crossfade as in the app
        @Suppress("DEPRECATION")
        override fun onPlayerCommandRequest(session: MediaSession, controller: MediaSession.ControllerInfo, playerCommand: Int): Int {
            val faded = when (playerCommand) {
                Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> fadeNext()
                Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> fadePrev()
                else -> false
            }
            return if (faded) SessionResult.RESULT_INFO_SKIPPED else SessionResult.RESULT_SUCCESS // done here: the plain switch is skipped
        }

        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult =
            MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(
                    MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon().add(SessionCommand(CMD_SLEEP, Bundle.EMPTY)).add(SessionCommand(CMD_LIKE, Bundle.EMPTY)).add(SessionCommand(CMD_RELOAD, Bundle.EMPTY)).add(SessionCommand(CMD_OUTPUT, Bundle.EMPTY)).build()
                )
                .build()

        override fun onCustomCommand(
            session: MediaSession, controller: MediaSession.ControllerInfo, customCommand: SessionCommand, args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction == CMD_LIKE) player.currentMediaItem?.track()?.let { t ->
                io(then = { updateLikeButton() }) { Library.toggleLike(t) }
            }
            if (customCommand.customAction == CMD_RELOAD) player.currentMediaItem?.let { m ->
                // the user picked another version: load it at the same spot (a deliberate switch, so a short reload is fine)
                m.track()?.let { Resolver.forget(it.source, it.ref) }
                val at = player.currentPosition
                refreshed(m)?.let { player.replaceMediaItem(player.currentMediaItemIndex, it); player.seekTo(at) }
            }
            if (customCommand.customAction == CMD_OUTPUT) {
                // play through the picked device (null: Android's routing); if it disconnects, Android falls back by itself
                val id = args.getInt("id", -1)
                outputDevice = if (id < 0) null else getSystemService(android.media.AudioManager::class.java).getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { it.id == id }
                player.setPreferredAudioDevice(outputDevice)
            }
            if (customCommand.customAction == CMD_SLEEP) {
                sleepJob?.cancel()
                val minutes = args.getInt("m")
                if (minutes > 0) sleepJob = scope.launch {
                    delay(minutes * 60_000L)
                    player.pause()
                }
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        // Controllers strip the URI when sending items across; rebuild them from the track stored in the metadata.
        override fun onAddMediaItems(
            session: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> =
            Futures.immediateFuture(mediaItems.map { it.track()?.toMediaItem(it.genre()) ?: it }.toMutableList())
    }

    /**
     * A better copy of [id] was found in the background. The playing song is never swapped mid-song (any swap is
     * audible); the copy is kept for its next play. A song further down the queue that the player already started
     * loading is reloaded, so it begins on the better copy.
     */
    private fun upgradeToMatch(id: String) {
        if (player.currentMediaItem?.mediaId == id) { AudioInfo.upgrading(id, "none"); return }
        val i = (0 until player.mediaItemCount).firstOrNull { it != player.currentMediaItemIndex && player.getMediaItemAt(it).mediaId == id } ?: return
        val m = player.getMediaItemAt(i)
        m.track()?.let { Resolver.forget(it.source, it.ref) }
        refreshed(m)?.let { player.replaceMediaItem(i, it) }
        UpgradeLog.add("queued $id at #$i will start on its better copy")
    }

    /** The same item with a changed address, so the player loads it again (through the resolver, which now picks the better copy). */
    private fun refreshed(m: MediaItem): MediaItem? {
        val uri = m.localConfiguration?.uri ?: return null
        val u = uri.buildUpon().clearQuery().apply { uri.queryParameterNames.filter { it != "u" }.forEach { k -> appendQueryParameter(k, uri.getQueryParameter(k)) } }
        return m.buildUpon().setUri(u.appendQueryParameter("u", System.currentTimeMillis().toString()).build()).build()
    }

    /**
     * While a song plays, the next three are looked up ahead of time: their best copies are searched and matched
     * (a few KB of search results each, no audio), so each starts at the highest quality allowed right away.
     * The very next song's address is also resolved, so skipping starts instantly; the player itself buffers its
     * audio only near the end of the current one (for gapless playback).
     */
    private fun prefetchNext() {
        var i = player.currentMediaItemIndex
        (1..3).forEach { ahead ->
            i = player.currentTimeline.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, player.shuffleModeEnabled) // the order they'll play in
            if (i == C.INDEX_UNSET) return
            val uri = player.getMediaItemAt(i).localConfiguration?.uri ?: return@forEach
            if (uri.scheme != "wetune") return@forEach
            val source = uri.authority ?: return@forEach; val ref = uri.getQueryParameter("r") ?: return@forEach
            val title = uri.getQueryParameter("t"); val artist = uri.getQueryParameter("a"); val dur = uri.getQueryParameter("d")?.toLongOrNull() ?: 0
            scope.launch(Dispatchers.IO) {
                runCatching {
                    if (ahead == 1) Resolver.streamUrl(source, ref, title = title, artist = artist, durationMs = dur)
                    else if (source == "yt" && title != null) Resolver.prepare(ref, title, artist.orEmpty(), dur)
                    if (ahead == 1 && source == "yt") runCatching { learnLoudness(ref) }
                    if (source == "yt" && Settings.startAtBestPart) com.wetune.youtube.BestPart.of(ref) // ready for its start
                }
            }
        }
    }

    /** The heart in the media notification and on the lock screen; filled when the current song is liked. */
    private fun updateLikeButton() {
        val t = player.currentMediaItem?.track() ?: return
        val liked = Library.isLiked(t)
        session.setCustomLayout(
            listOf(
                CommandButton.Builder()
                    .setDisplayName(if (liked) "Remove from Liked" else "Like")
                    .setIconResId(if (liked) R.drawable.ic_heart_on else R.drawable.ic_heart)
                    .setSessionCommand(SessionCommand(CMD_LIKE, Bundle.EMPTY))
                    .build()
            )
        )
    }

    /**
     * The queue, song and spot, so the app reopens where it was even after Android kills the process (no onDestroy then):
     * on every song change, queue edit, pause and every 10 s of play. The JSON is built here on the main thread (the
     * player lives there) and written on IO; [now] writes at once (onDestroy, the scope is about to go).
     */
    private fun saveQueue(now: Boolean = false) {
        val s = runCatching {
            val items = JSONArray()
            for (i in 0 until player.mediaItemCount) player.getMediaItemAt(i).saved()?.let(items::put)
            JSONObject().put("items", items).put("index", player.currentMediaItemIndex).put("pos", player.currentPosition).toString()
        }.getOrNull() ?: return
        queueJson = s
        if (now) writeQueue() else scope.launch(Dispatchers.IO) { writeQueue() }
    }

    @Volatile private var queueJson: String? = null

    /** Writes the newest saved state (taken under the lock, so an older one never lands last); temp file + rename. */
    @Synchronized private fun writeQueue() {
        val s = queueJson ?: return
        queueJson = null
        runCatching { val tmp = File(queueFile.path + ".tmp"); tmp.writeText(s); if (!tmp.renameTo(queueFile)) tmp.delete() }
    }

    fun queued(): List<Track> = (0 until player.mediaItemCount).mapNotNull { player.getMediaItemAt(it).track() }

    /** [f] on the queue's songs. The address stays the same, so the playing one plays on: the player takes only the new details. */
    fun fillArt(f: (Track) -> Track) {
        for (i in 0 until player.mediaItemCount) {
            val m = player.getMediaItemAt(i); val t = m.track() ?: continue
            val new = f(t).takeIf { it != t } ?: continue
            player.replaceMediaItem(i, m.buildUpon().setMediaMetadata(new.toMediaItem(m.genre()).mediaMetadata).build())
        }
        Widget.show()
    }

    private fun restoreQueue() {
        runCatching {
            if (!queueFile.exists()) return
            val o = JSONObject(queueFile.readText())
            val items = o.optJSONArray("items").objects().map(::savedItem)
            if (items.isNotEmpty()) player.setMediaItems(items, o.optInt("index").coerceIn(0, items.size - 1), o.optLong("pos"))
        }
    }
}

/** The media notification in WeTune's own glyphs (res/drawable, same paths as ui/Icons.kt) instead of Media3's. */
@OptIn(UnstableApi::class)
private class NotificationIcons(context: android.content.Context) : DefaultMediaNotificationProvider(context) {
    init { setSmallIcon(R.drawable.ic_notification) }

    override fun getMediaButtons(
        session: MediaSession, playerCommands: Player.Commands, customLayout: com.google.common.collect.ImmutableList<CommandButton>, showPauseButton: Boolean,
    ): com.google.common.collect.ImmutableList<CommandButton> = com.google.common.collect.ImmutableList.copyOf(
        super.getMediaButtons(session, playerCommands, customLayout, showPauseButton).map { b ->
            val res = when (b.playerCommand) {
                Player.COMMAND_PLAY_PAUSE -> if (showPauseButton) R.drawable.ic_pause else R.drawable.ic_play
                Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> R.drawable.ic_prev
                Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> R.drawable.ic_next
                else -> return@map b // the custom layout (the heart) already carries its own drawable
            }
            CommandButton.Builder(b.icon).setPlayerCommand(b.playerCommand).setDisplayName(b.displayName).setExtras(b.extras)
                .setEnabled(b.isEnabled).setCustomIconResId(res).build()
        },
    )
}

/**
 * "Skip silence" that takes out real gaps only: over 1.5 s of near silence (-56 dB). Media3's own cuts anything under
 * -30 dB for 0.1 s, which is the ring between drum strokes: 2.4 s of the first 8 s of "Thaalam Trip" went, heard as choppy and fast.
 */
@OptIn(UnstableApi::class)
internal fun gapsOnly() = androidx.media3.exoplayer.audio.SilenceSkippingAudioProcessor(1_500_000, 0.2f, 2_000_000, 10, 50)

/** The notification's cover: [load] for up to [wait] ms, else [placeholder]. Never blank. Pure, so it's tested. */
internal suspend fun <T : Any> coverOrPlaceholder(wait: Long, load: suspend () -> T?, placeholder: () -> T): T =
    withTimeoutOrNull(wait) { load() } ?: placeholder()

/** Covers the back-off of [com.wetune.youtube.ArtFallback] (2 + 5 + 15 + 30 s) and a slow first go. */
internal const val NOTIF_ART_WAIT = 75_000L

/**
 * The notification's and lock screen's cover, through the app's image loader like every in-app cover: a failure is tried
 * again with back-off, smaller links and the video's plain frame ([com.wetune.youtube.ArtFallback]); Media3 puts it in when
 * it arrives. If it never does (gone, or past [NOTIF_ART_WAIT]): the song's colour, else the app's icon art, never blank.
 * shortcut: a picture that only arrives after [NOTIF_ART_WAIT] (network back much later) keeps the placeholder till the next song.
 */
@OptIn(UnstableApi::class)
private class NotifArt(private val ctx: android.content.Context, private val scope: kotlinx.coroutines.CoroutineScope) : androidx.media3.common.util.BitmapLoader {
    private val plain = androidx.media3.datasource.DataSourceBitmapLoader(ctx)
    override fun supportsMimeType(mimeType: String) = plain.supportsMimeType(mimeType)
    override fun decodeBitmap(data: ByteArray) = plain.decodeBitmap(data)
    override fun loadBitmap(uri: Uri) = load(uri, null)
    override fun loadBitmapFromMetadata(metadata: androidx.media3.common.MediaMetadata): ListenableFuture<android.graphics.Bitmap>? {
        val uri = metadata.artworkUri
        if (metadata.artworkData != null || uri == null) return super.loadBitmapFromMetadata(metadata)
        val art = metadata.extras?.getString("track")?.let { runCatching { Track.fromJson(JSONObject(it)).art }.getOrNull() }
        return load(uri, art)
    }

    private fun load(uri: Uri, art: String?): ListenableFuture<android.graphics.Bitmap> {
        val f = com.google.common.util.concurrent.SettableFuture.create<android.graphics.Bitmap>()
        scope.launch(Dispatchers.IO) { f.set(notifCover(ctx, uri.toString(), art)) }
        return f
    }
}

/** [url]'s picture for the notification and the widget, else [art]'s placeholder: see [NotifArt]. */
internal suspend fun notifCover(ctx: android.content.Context, url: String?, art: String?): android.graphics.Bitmap = coverOrPlaceholder(NOTIF_ART_WAIT, {
    val r = coil3.SingletonImageLoader.get(ctx).execute(coil3.request.ImageRequest.Builder(ctx).data(url).size(1024).allowHardware(false).build())
    (r as? coil3.request.SuccessResult)?.image?.toBitmap()
}) { coverPlaceholder(ctx, art) }

internal fun coverPlaceholder(ctx: android.content.Context, art: String?): android.graphics.Bitmap {
    val px = 512
    val b = android.graphics.Bitmap.createBitmap(px, px, android.graphics.Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(b)
    val tone = com.wetune.ui.CoverTone.cachedFoot(art)
    if (tone != null) c.drawColor(com.wetune.ui2.Accent2.field(tone, dark = true).toArgb()) // its album page's colour
    else listOf(R.drawable.ic_launcher_background, R.drawable.ic_launcher_foreground).forEach { androidx.core.content.ContextCompat.getDrawable(ctx, it)?.apply { setBounds(0, 0, px, px) }?.draw(c) }
    return b
}
