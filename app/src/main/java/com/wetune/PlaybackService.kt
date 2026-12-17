package com.wetune

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.common.Format
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.session.CommandButton
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import com.wetune.sources.Track
import com.wetune.youtube.InnerTube
import com.wetune.youtube.Sync
import com.wetune.youtube.YouTube
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.pow

/** Owns ExoPlayer + MediaLibrarySession: background playback, Android Auto browse/search, notification, lock screen, queue persistence. */
@OptIn(UnstableApi::class)
class PlaybackService : MediaLibraryService() {
    private lateinit var player: ExoPlayer
    private lateinit var session: MediaLibrarySession
    private val scope = MainScope()
    private var sleepJob: Job? = null
    private var tracking: Pair<String, String>? = null // trackId to YouTube playback-tracking URL
    private var registered: String? = null
    private var lastBgCounted: String? = null
    private var radioFor: String? = null
    private var retried: String? = null // song already retried once after a playback error
    private val queueFile get() = File(filesDir, "queue.json")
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
    private fun newPlayer(focus: Boolean): ExoPlayer = ExoPlayer.Builder(this)
        // start after ~0.7 s of audio instead of 2.5 s; keep a deep buffer once playing
        .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(15_000, 50_000, 700, 2_000).build())
        .setMediaSourceFactory(DefaultMediaSourceFactory(dataSource))
        .setAudioAttributes(musicAttrs, focus)
        .setHandleAudioBecomingNoisy(Settings.pauseOnUnplug)
        .setWakeMode(C.WAKE_MODE_NETWORK)
        .build().apply {
            skipSilenceEnabled = Settings.skipSilence
            setPreferredAudioDevice(outputDevice)
            addListener(listener)
            addAnalyticsListener(audioWatcher)
        }

    private fun crossfadeTick() {
        val cf = (Settings.crossfade.toIntOrNull() ?: 0) * 1000L
        if (cf <= 0 || tail != null || !player.isPlaying || player.repeatMode == Player.REPEAT_MODE_ONE || !player.hasNextMediaItem()) return
        val d = player.duration
        if (d == C.TIME_UNSET || d < cf * 3) return // short songs play whole
        if (d - player.currentPosition > cf) return
        startCrossfade((d - player.currentPosition).coerceAtLeast(500))
    }

    /** Length of the crossfade on a song the user switches to by hand (next, previous, a queue row, a new list). */
    private val SKIP_FADE = 550L // as long as a seek's fade out + in (250 + 300 ms)

    /**
     * A switch the user asked for, done as a short crossfade when "Crossfade when you switch" is on and music is playing.
     * [list] null: a song of the current queue at [index]; else a new queue starting at [index]. False: not faded,
     * the caller switches as usual.
     */
    fun switchWithFade(index: Int, list: List<MediaItem>? = null): Boolean {
        if (!Settings.crossfadeOnSkip || !player.isPlaying) return false
        val count = list?.size ?: player.mediaItemCount
        if (index !in 0 until count) return false
        endCrossfade(cancel = true) // a switch during a fade: the older song stops, the newer one fades out
        startCrossfade(SKIP_FADE, index, list)
        return true
    }

    /** The order songs play in (the shuffled order when shuffle is on), so the new player keeps the same shuffle. */
    private fun playOrder(p: Player): IntArray {
        val t = p.currentTimeline; val out = ArrayList<Int>()
        var i = t.getFirstWindowIndex(true)
        while (i != C.INDEX_UNSET) { out += i; i = t.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, true) }
        return out.toIntArray()
    }

    /** [to]: the song to fade into (default: the next one); [list]: a new queue to play instead of the current one. */
    private fun startCrossfade(fadeMs: Long, to: Int = player.nextMediaItemIndex, list: List<MediaItem>? = null) {
        val a = player
        val next = to
        val items = list ?: (0 until a.mediaItemCount).map(a::getMediaItemAt)
        // the same queue keeps its shuffled order; a new one gets a fresh shuffle (as setMediaItems would)
        val order = if (a.shuffleModeEnabled && list == null) playOrder(a) else null
        val shuffleNew = a.shuffleModeEnabled && list != null
        val from = a.volume
        // the old player leaves the service: its events no longer count, it keeps playing out its song
        a.removeListener(listener); a.removeAnalyticsListener(audioWatcher)
        a.pauseAtEndOfMediaItems = true // it only finishes this song, never moves on through its copy of the queue
        tail = a
        xfTo = items[next].mediaId
        val b = newPlayer(focus = false)
        player = b
        b.volume = 0f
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
        fadeJob = scope.launch {
            val start = android.os.SystemClock.elapsedRealtime()
            while (true) {
                val f = ((android.os.SystemClock.elapsedRealtime() - start) / fadeMs.toFloat()).coerceIn(0f, 1f)
                // equal-power curves: the pair stays as loud as one song through the overlap; [gain] follows the new song's loudness
                a.volume = from * kotlin.math.cos(f * Math.PI / 2).toFloat()
                b.volume = gain * kotlin.math.sin(f * Math.PI / 2).toFloat()
                if (f >= 1f) break
                delay(30)
            }
            fadeJob = null
            endCrossfade(cancel = false)
        }
    }

    /** Releases the old player (the old song's end) and puts the playing one at its song's loudness. */
    private fun endCrossfade(cancel: Boolean) {
        if (cancel) { fadeJob?.cancel(); fadeJob = null }
        tail?.release(); tail = null
        player.volume = gain
    }

    companion object {
        /** The running service (same process as the app), so the app can ask for a faded switch directly. */
        var live: PlaybackService? = null; private set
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

    private var seekJob: Job? = null

    /**
     * A seek while playing, softened: a quarter-second fade out (long enough that what's already queued for the
     * speaker or Bluetooth is the quiet part), the jump, then a fade back in once the new spot plays. False when it
     * isn't playing (or mid-crossfade): the caller seeks as usual.
     */
    fun smoothSeek(ms: Long): Boolean {
        if (!player.isPlaying || tail != null) return false
        seekJob?.cancel()
        seekJob = scope.launch {
            try {
                ramp(player.volume, 0f, 250)
                player.seekTo(player.currentMediaItemIndex, ms)
                withTimeoutOrNull(5_000) { while (!player.isPlaying) delay(15) }
                ramp(0f, gain, 300)
            } finally {
                if (tail == null) player.volume = gain // cancelled (another seek, a pause…): never left quiet
                seekJob = null
            }
        }
        return true
    }

    private suspend fun ramp(from: Float, to: Float, ms: Long) {
        val start = android.os.SystemClock.elapsedRealtime()
        while (true) {
            val f = ((android.os.SystemClock.elapsedRealtime() - start) / ms.toFloat()).coerceIn(0f, 1f)
            player.volume = from + (to - from) * f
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
        val cached = CacheDataSource.Factory().setCache(App.cache).setUpstreamDataSourceFactory(OkHttpDataSource.Factory(http))
            .setCacheKeyFactory { spec -> AudioInfo.cacheKey(spec.uri.toString()) }
        val upstream = ResolvingDataSource.Factory(cached) { spec ->
            if (spec.uri.scheme != "wetune") spec
            else spec.uri.authority!!.let { source -> val ref = spec.uri.getQueryParameter("r")!!; Resolver.streamUrl(source, ref, title = spec.uri.getQueryParameter("t"), artist = spec.uri.getQueryParameter("a"), durationMs = spec.uri.getQueryParameter("d")?.toLongOrNull() ?: 0).let { AudioInfo.resolved("$source:$ref", it); spec.withUri(Uri.parse(it)) } }
        }
        dataSource = DefaultDataSource.Factory(this, upstream)
        if (!Settings.cacheV2) { // entries cached under the old song-id keys may mix streams; drop them once
            runCatching { App.cache.keys.toList().forEach(App.cache::removeResource) }
            Settings.cacheV2 = true
        }

        player = newPlayer(focus = true)
        Resolver.onUpgrade = { ref -> scope.launch { upgradeToMatch("yt:$ref") } }
        com.wetune.sources.Addons.warmUp() // free add-on servers sleep; wake them before the first song needs one
        session = MediaLibrarySession.Builder(this, player, callback)
            .setSessionActivity(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .build()
        restoring = true; restoreQueue(); restoring = false
        watchNetwork()
        scope.launch { while (true) { delay(200); crossfadeTick() } }
        // settings the player takes while it runs
        scope.launch { androidx.compose.runtime.snapshotFlow { Settings.skipSilence }.collect { player.skipSilenceEnabled = it } }
        scope.launch { androidx.compose.runtime.snapshotFlow { Settings.pauseOnUnplug }.collect { player.setHandleAudioBecomingNoisy(it) } }
        // Automix switched on mid-song (say on the last one): top up the queue now, not only at the next song change
        scope.launch { androidx.compose.runtime.snapshotFlow { Settings.autoplay to Settings.autoplayMix }.collect { (on, _) -> if (on) { radioFor = null; player.currentMediaItem?.track()?.let(::maybeAutoplay) } } }
        // Keep Android Auto's browsable tabs fresh when library or YouTube Music sync state changes
        scope.launch {
            androidx.compose.runtime.snapshotFlow {
                listOf(Library.liked, Library.downloads, Library.playlists, Sync.liked, Sync.playlists, Sync.albums, Sync.artists)
            }.collect { notifyAutoBrowseChanged() }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession = session

    private fun notifyAutoBrowseChanged() {
        runCatching {
            session.notifyChildrenChanged(AutoLibrary.ROOT_ID, 4, null)
            session.notifyChildrenChanged(AutoLibrary.TAB_HOME, Int.MAX_VALUE, null)
            session.notifyChildrenChanged(AutoLibrary.TAB_LIBRARY, Int.MAX_VALUE, null)
            session.notifyChildrenChanged(AutoLibrary.TAB_ALBUMS, Int.MAX_VALUE, null)
            session.notifyChildrenChanged(AutoLibrary.TAB_PLAYLISTS, Int.MAX_VALUE, null)
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (Settings.stopOnSwipe) player.pause()
        if (!player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        live = null
        saveQueue()
        tail?.release()
        scope.cancel()
        session.release()
        player.release()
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

        override fun onAudioUnderrun(eventTime: AnalyticsListener.EventTime, bufferSize: Int, bufferSizeMs: Long, elapsedSinceLastFeedMs: Long) {
            AudioInfo.underruns++
        }

        override fun onBandwidthEstimate(eventTime: AnalyticsListener.EventTime, totalLoadTimeMs: Int, totalBytesLoaded: Long, bitrateEstimate: Long) {
            AudioInfo.bandwidthKbps = bitrateEstimate / 1000
        }
    }

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
            val t = item?.track() ?: return
            retried = null
            if (tail != null && item?.mediaId != xfTo) endCrossfade(cancel = true) // skipped elsewhere mid-fade
            startAtBestPart(t, reason)
            // local files and downloads never go through the resolver, so their address is known right away
            item.localConfiguration?.uri?.takeIf { it.scheme != "wetune" }?.let { AudioInfo.resolved(t.id, it.toString()) }
            normalize(null)
            if (t.source == "yt") scope.launch {
                val info = withContext(Dispatchers.IO) { runCatching { YouTube.playerInfo(t.ref) }.getOrNull() }
                if (player.currentMediaItem?.mediaId != t.id) return@launch
                normalize(info?.loudnessDb)
                tracking = info?.trackingUrl?.let { t.id to it }
                maybeRegister()
            }
            maybeAutoplay(t)
            updateLikeButton()
            prefetchNext()
            // a few seconds in (after the song has settled), look up its other versions so the Audio sheet opens with them ready
            if (t.source == "yt") scope.launch { delay(3_000); if (player.currentMediaItem?.mediaId == t.id) Resolver.prefetchVersions(t) }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            // paused mid-fade (not just buffering the new song): back to one song
            if (isPlaying) {
                maybeRegister()
                // Record Android Auto / background plays when the phone UI isn't on screen to observe them
                if (!App.foreground) {
                    player.currentMediaItem?.track()?.let { t ->
                        if (lastBgCounted != t.id) {
                            lastBgCounted = t.id
                            Settings.addRecent(t)
                            PlayStats.played(t)
                        }
                    }
                }
            } else {
                saveQueue()
                if (!player.playWhenReady && tail != null) endCrossfade(cancel = true)
            }
        }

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

    /** Like YouTube: songs louder than the target are turned down by their loudnessDb; quiet songs are left alone. */
    private var gain = 1f // the current song's loudness-matched volume
    private fun normalize(loudnessDb: Double?) {
        val over = if (Settings.normalize && loudnessDb != null) loudnessDb.coerceAtLeast(0.0) else 0.0
        gain = 10.0.pow(-over / 20).toFloat()
        if (tail == null && seekJob == null) player.volume = gain // mid-crossfade or mid-seek the fade owns the volume; it ends on [gain]
        AudioInfo.gainDb = (-over).toFloat()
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
        val next = player.currentMediaItemIndex + 1
        if (next < player.mediaItemCount) player.getMediaItemAt(next).let { m -> m.track()?.let { Resolver.forget(it.source, it.ref) }; refreshed(m)?.let { player.replaceMediaItem(next, it) } }
        prefetchNext()
    }

    /** Sends the play to YouTube once per song, after it actually starts playing. */
    private fun maybeRegister() {
        val (id, url) = tracking ?: return
        if (!player.isPlaying || player.currentMediaItem?.mediaId != id || registered == id || !InnerTube.signedIn || !Settings.sendHistory) return
        registered = id
        scope.launch(Dispatchers.IO) { runCatching { Sync.registerPlayback(url) } }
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
            suspend fun radio(id: String) = withContext(Dispatchers.IO) { runCatching { YouTube.radio(id) }.getOrDefault(emptyList()) }.filter { it.id !in have }
            // a song from another source has no YouTube radio: more by its artist instead
            val more = if (Settings.autoplayMix == "artist" || t.source != "yt") withContext(Dispatchers.IO) { runCatching { YouTube.byArtist(t.artist) }.getOrDefault(emptyList()) }.filter { it.id !in have }
                else seed?.let { radio(it) }.orEmpty().ifEmpty { radio(t.ref) }
            if (more.isEmpty()) { radioFor = null; return@launch } // nothing found (offline?): try again on the next chance
            val ended = player.playbackState == Player.STATE_ENDED
            player.addMediaItems(more.map { it.toMediaItem() })
            // Automix turned on after the last song finished: carry on into the songs just added
            if (ended) { player.seekToNextMediaItem(); player.prepare(); player.play() }
        }
    }

    private fun <T> ioFuture(fallback: () -> T, block: () -> T): ListenableFuture<T> {
        val future = SettableFuture.create<T>()
        scope.launch(Dispatchers.IO) {
            val result = runCatching(block).getOrElse { fallback() }
            future.set(result)
        }
        return future
    }

    private val callback = object : MediaLibrarySession.Callback {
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
                    MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon()
                        .add(SessionCommand(CMD_SLEEP, Bundle.EMPTY))
                        .add(SessionCommand(CMD_LIKE, Bundle.EMPTY))
                        .add(SessionCommand(CMD_RELOAD, Bundle.EMPTY))
                        .add(SessionCommand(CMD_OUTPUT, Bundle.EMPTY))
                        .build()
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
        ): ListenableFuture<MutableList<MediaItem>> {
            if (!AutoLibrary.isAutoRequest(mediaItems)) {
                return Futures.immediateFuture(mediaItems.map { it.track()?.toMediaItem() ?: it }.toMutableList())
            }
            return ioFuture(fallback = { mutableListOf() }) {
                AutoLibrary.resolveAutoPlayback(mediaItems).mediaItems.toMutableList()
            }
        }

        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            if (!AutoLibrary.isAutoRequest(mediaItems)) {
                val resolved = mediaItems.map { it.track()?.toMediaItem() ?: it }
                return Futures.immediateFuture(
                    MediaSession.MediaItemsWithStartPosition(resolved, startIndex, startPositionMs)
                )
            }
            return ioFuture(
                fallback = { MediaSession.MediaItemsWithStartPosition(emptyList(), C.INDEX_UNSET, C.TIME_UNSET) },
            ) {
                AutoLibrary.resolveAutoPlayback(mediaItems)
            }
        }

        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> =
            ioFuture(
                fallback = { MediaSession.MediaItemsWithStartPosition(emptyList(), C.INDEX_UNSET, C.TIME_UNSET) },
            ) {
                AutoLibrary.loadResumption(queueFile)
            }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val (root, baseParams) = AutoLibrary.rootItem()
            val responseParams = LibraryParams.Builder()
                .setOffline(baseParams.isOffline)
                .setSuggested(baseParams.isSuggested)
                .setRecent(params?.isRecent == true)
                .setExtras(baseParams.extras)
                .build()
            return Futures.immediateFuture(LibraryResult.ofItem(root, responseParams))
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> =
            ioFuture(fallback = { LibraryResult.ofItemList(ImmutableList.of(), params) }) {
                LibraryResult.ofItemList(ImmutableList.copyOf(AutoLibrary.getChildren(parentId, page, pageSize)), params)
            }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> =
            ioFuture(fallback = { LibraryResult.ofError(SessionError.ERROR_BAD_VALUE) }) {
                AutoLibrary.getItem(mediaId)?.let { LibraryResult.ofItem(it, null) }
                    ?: LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
            }

        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<Void>> =
            ioFuture(fallback = { LibraryResult.ofVoid(params) }) {
                val count = AutoLibrary.search(query).size
                session.notifySearchResultChanged(browser, query, count, params)
                LibraryResult.ofVoid(params)
            }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> =
            ioFuture(fallback = { LibraryResult.ofItemList(ImmutableList.of(), params) }) {
                LibraryResult.ofItemList(ImmutableList.copyOf(AutoLibrary.getSearchResult(query, page, pageSize)), params)
            }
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
        val here = player.currentMediaItemIndex
        (1..3).forEach { ahead ->
            val i = here + ahead
            if (i >= player.mediaItemCount) return
            val uri = player.getMediaItemAt(i).localConfiguration?.uri ?: return@forEach
            if (uri.scheme != "wetune") return@forEach
            val source = uri.authority ?: return@forEach; val ref = uri.getQueryParameter("r") ?: return@forEach
            val title = uri.getQueryParameter("t"); val artist = uri.getQueryParameter("a"); val dur = uri.getQueryParameter("d")?.toLongOrNull() ?: 0
            scope.launch(Dispatchers.IO) {
                runCatching {
                    if (ahead == 1) Resolver.streamUrl(source, ref, title = title, artist = artist, durationMs = dur)
                    else if (source == "yt" && title != null) Resolver.prepare(ref, title, artist.orEmpty(), dur)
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
                    .setIconResId(if (liked) R.drawable.ic_heart else R.drawable.ic_heart_outline)
                    .setSessionCommand(SessionCommand(CMD_LIKE, Bundle.EMPTY))
                    .build()
            )
        )
    }

    private fun saveQueue() {
        runCatching {
            val items = JSONArray()
            for (i in 0 until player.mediaItemCount) player.getMediaItemAt(i).track()?.let { items.put(it.toJson()) }
            queueFile.writeText(
                JSONObject().put("items", items).put("index", player.currentMediaItemIndex).put("pos", player.currentPosition).toString()
            )
        }
    }

    private fun restoreQueue() {
        runCatching {
            if (!queueFile.exists()) return
            val o = JSONObject(queueFile.readText())
            val items = o.optJSONArray("items").objects().map { Track.fromJson(it).toMediaItem() }
            if (items.isNotEmpty()) player.setMediaItems(items, o.optInt("index").coerceIn(0, items.size - 1), o.optLong("pos"))
        }
    }
}
