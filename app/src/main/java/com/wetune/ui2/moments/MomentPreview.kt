package com.wetune.ui2.moments

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import com.wetune.sources.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A moment's preview: its own players, never the main one (the queue, its audio focus and its sound stay as they are).
 * Muted, nothing asks for audio focus. One video at a time: only the stage that's [active] (on screen, the app in
 * front) has a player, and it's let go as soon as it isn't. Video and Canvas only on Wi-Fi; on mobile data the stage
 * shows the poster (the cover or the video's frame).
 */
@Stable
class Preview(val window: Window, val id: String? = null) {
    /** The SurfaceView showing [video] (its frames are grabbed for the frost and the hand-off), main thread only. */
    var surface: android.view.SurfaceView? = null
    /** Where the moment is, in song time (the seek line, the sung line, the story segment). */
    var pos by mutableLongStateOf(window.start)
    var video by mutableStateOf<ExoPlayer?>(null)
    var videoUrl: String? = null // what [video] plays (for the hand-off)
    var audio: ExoPlayer? = null // the sound's own player, and its url
    var audioUrl: String? = null
    var aspect by mutableFloatStateOf(0f) // width / height, once the video says
    var shown by mutableStateOf(false) // the video's first frame is drawn
    val progress: Float get() = ((pos - window.start).toFloat() / (window.end - window.start).coerceAtLeast(1)).coerceIn(0f, 1f)
    var wantFrame by mutableStateOf(false) // a video or Canvas is meant to show
    var wantSound by mutableStateOf(false) // its sound is meant to play
    var sounding by mutableStateOf(false) // the sound's player is buffered and ready
    var failed by mutableStateOf(false) // a stream couldn't be found or its player gave up
    /** The sound is wanted but not ready yet (the sound button's spinner). */
    val buffering: Boolean get() = wantSound && !sounding && !failed
    /** Still waiting for the first frame or the sound: the spinner shows, and the moment's clock doesn't count yet. */
    val waiting: Boolean get() = !failed && (wantFrame && !shown || buffering)
    /** The first frame is still to come. */
    val frameWaiting: Boolean get() = !failed && wantFrame && !shown
}

/**
 * What a moment still shows when part of it fails (2026-12-12): no video or Canvas → the cover on its pan; a music
 * video lost → its sound from the audio-only stream; no sound → the moment plays on silent. Only both lost is a
 * failure. Pure, so it's tested.
 */
object MomentFallback {
    /** A video or Canvas shows: on Wi-Fi, while [active], and not [lost] (no stream, or its player gave up). */
    fun frame(kind: Kind, active: Boolean, wifi: Boolean, lost: Boolean): Boolean = active && wifi && !lost && (kind == Kind.Canvas || kind == Kind.Video)

    /** An audio-only player is wanted: unmuted, and no music video is carrying the sound ([frame] false for a lost one). */
    fun audio(kind: Kind, frame: Boolean, active: Boolean, muted: Boolean): Boolean = active && !muted && !(frame && kind == Kind.Video)

    /** The moment failed: its picture stream and its sound both lost. */
    fun failed(frameLost: Boolean, soundLost: Boolean): Boolean = frameLost && soundLost

    /** The first of [tries] that gives a link, each in turn; one that throws counts as none. */
    fun firstOf(tries: List<() -> String?>): String? = tries.firstNotNullOfOrNull { runCatching(it).getOrNull() }
}

/** A moment's clock without a player: held (a finger, its share page, still loading) it stays, then goes on from there. Pure, so it's tested. */
object PreviewClock {
    fun step(pos: Long, passed: Long, held: Boolean): Long = if (held) pos else pos + passed
}

/** Whether the phone is on a metered network (mobile data): no video then. */
fun metered(ctx: Context): Boolean =
    ctx.getSystemService(android.net.ConnectivityManager::class.java)?.isActiveNetworkMetered ?: true

/**
 * Runs [t]'s preview while [active]: the Canvas loop or the music video (Wi-Fi), the song's sound when not [muted],
 * the clock held while [paused]. [loop]: start over at the window's end (the Home card, Reduce motion), else [onEnd].
 * [small]: the Home card (its video at most [CARD_P]p; the viewer's [VIEWER_P]p).
 */
@Composable
fun rememberPreview(t: Track, d: Details?, active: Boolean, muted: Boolean, paused: Boolean, loop: Boolean, small: Boolean = false, onEnd: () -> Unit): Preview? =
    androidx.compose.runtime.key(t.id) { previewOf(t, d, active, muted, paused, loop, if (small) CARD_P else VIEWER_P, onEnd) } // a new song: all its state afresh

@Composable
private fun previewOf(t: Track, d: Details?, active: Boolean, muted: Boolean, paused: Boolean, loop: Boolean, maxP: Int, onEnd: () -> Unit): Preview? {
    if (d == null) return null
    val ctx = LocalContext.current
    val p = remember(t.id, d) { Preview(d.window, t.id) }
    val end by rememberUpdatedState(onEnd)
    val wifi = remember(active) { !metered(ctx) }
    // a lost part degrades the moment, never fails it alone ([MomentFallback])
    var frameLost by remember(t.id, d) { mutableStateOf(false) }
    var soundLost by remember(t.id, d) { mutableStateOf(false) }
    var audioFrom by remember(t.id, d) { mutableIntStateOf(0) } // the next way to the sound after a player gave up
    val frame = MomentFallback.frame(d.kind, active, wifi, frameLost)
    val videoUrl by produceState<String?>(null, t.id, d, frame) {
        value = if (!frame) null else when (d.kind) {
            Kind.Canvas -> d.canvas
            Kind.Video -> withContext(Dispatchers.IO) { Moments.videoUrl(t.ref) }
            else -> null
        }.also { if (it == null) { Moments.log("no ${d.kind} stream: the cover instead"); frameLost = true } }
    }
    // the sound: the music video carries its own; any other kind (or a video that's lost) an audio-only player, once unmuted
    val wantSound = MomentFallback.audio(d.kind, frame, active, muted) && !soundLost
    val audioUrl by produceState<String?>(null, t.id, wantSound, audioFrom) {
        value = if (wantSound) withContext(Dispatchers.IO) { Moments.audioUrl(t, audioFrom) }.also { if (it == null) { Moments.log("no audio stream: silent"); soundLost = true } } else null
    }
    // read by the caller in this same pass, so the wait never blinks off between the details and the stream
    p.wantFrame = frame
    p.wantSound = wantSound || (frame && !muted && d.kind == Kind.Video)
    // a lyric moment without its sound still moves (its lines on the frame clock): only a cover or a lost frame with no sound is nothing
    p.failed = MomentFallback.failed(frameLost || d.kind == Kind.Cover, soundLost) && !muted

    val vp = remember(videoUrl) { videoUrl?.let { u -> Warm.take(u, loop = d.kind == Kind.Canvas || loop, p) ?: player(ctx, u, if (d.kind == Kind.Video) d.window else null, loop = d.kind == Kind.Canvas || loop, maxP = maxP).also { Warm.own(it, p) } } }
    DisposableEffect(vp) {
        val url = videoUrl // the url this player plays (by dispose time the state has moved on)
        val born = android.os.SystemClock.elapsedRealtime()
        val l = object : Player.Listener {
            override fun onVideoSizeChanged(v: VideoSize) { if (v.height > 0) p.aspect = v.width * v.pixelWidthHeightRatio / v.height }
            override fun onRenderedFirstFrame() { if (!p.shown) Moments.log("first frame ${android.os.SystemClock.elapsedRealtime() - born} ms"); p.shown = true }
            override fun onIsPlayingChanged(on: Boolean) { if (on && d.kind == Kind.Video) Moments.soundStarted() }
            override fun onPlaybackStateChanged(st: Int) { if (st == Player.STATE_READY && d.kind == Kind.Video) p.sounding = true }
            override fun onPlayerError(e: androidx.media3.common.PlaybackException) { Moments.log("frame player ${e.errorCodeName}: the cover instead"); frameLost = true }
        }
        vp?.addListener(l)
        vp?.videoSize?.let { v -> if (v.height > 0) p.aspect = v.width * v.pixelWidthHeightRatio / v.height } // a warm one won't say again
        if (vp?.playbackState == Player.STATE_READY && d.kind == Kind.Video) p.sounding = true // a warmed one
        p.video = vp; p.videoUrl = url
        onDispose { vp?.let { pl -> Warm.letGo(url, pl, p) }; if (p.video === vp) { p.video = null; p.shown = false; if (d.kind == Kind.Video) p.sounding = false } }
    }
    val ap = remember(audioUrl) { audioUrl?.let { Warm.take(it, loop, p) ?: player(ctx, it, d.window, loop).also { pl -> Warm.own(pl, p) } } }
    DisposableEffect(ap) {
        val url = audioUrl
        // handed over from the card (or back): it plays on where it is and the moment follows it; else unmuted midway, the
        // sound joins where the moment is
        if (ap != null && Warm.handed(ap)) p.pos = d.window.start + ap.currentPosition
        else ap?.seekTo((p.pos - d.window.start).coerceAtLeast(0))
        val l = object : Player.Listener {
            override fun onIsPlayingChanged(on: Boolean) { if (on) Moments.soundStarted() }
            override fun onPlaybackStateChanged(st: Int) { if (st == Player.STATE_READY) p.sounding = true }
            override fun onPlayerError(e: androidx.media3.common.PlaybackException) {
                Moments.log("sound player ${e.errorCodeName}")
                Moments.forgetAudio(t)
                if (audioFrom < Moments.AUDIO_WAYS - 1) audioFrom++ else soundLost = true
            }
        }
        ap?.addListener(l)
        if (ap?.playbackState == Player.STATE_READY) p.sounding = true
        p.audio = ap; p.audioUrl = url
        onDispose { ap?.let { pl -> Warm.letGo(url, pl, p, audio = true) }; if (p.audio === ap) p.audio = null; if (d.kind != Kind.Video || ap != null) p.sounding = false }
    }

    // the sound fades in (and the last moment's out, as it's let go): a short crossfade between moments
    // only while this preview owns them: one lent to the other side (the hand-off) is the other side's to drive
    LaunchedEffect(vp, ap, muted) {
        vp?.takeIf { Warm.owns(it, p) }?.let { if (d.kind == Kind.Video) ramp(it, if (muted) 0f else 1f) else it.volume = 0f }
        ap?.takeIf { Warm.owns(it, p) }?.let { ramp(it, 1f) }
    }
    LaunchedEffect(vp, ap, paused, active) {
        vp?.takeIf { Warm.owns(it, p) }?.playWhenReady = active && !paused
        ap?.takeIf { Warm.owns(it, p) }?.playWhenReady = active && !paused
    }
    // the clock: the player with the song's sound when there is one (so the lyric follows what you hear), else the frame clock.
    // It ticks at most [TICK_MS] apart, never on every frame (2026-12-14, the lag): a frame-callback loop kept a Compose
    // frame running at the display's rate, and the progress lines it moves only need ~30 a second
    val clock = if (p.failed) null else if (d.kind == Kind.Video && vp != null) vp else ap
    LaunchedEffect(active, paused, clock) {
        if (!active) return@LaunchedEffect
        var last = android.os.SystemClock.uptimeMillis()
        while (true) {
            kotlinx.coroutines.delay(TICK_MS)
            val now = android.os.SystemClock.uptimeMillis()
            val c = clock
            val st = c?.playbackState
            when {
                c != null && (st == Player.STATE_READY || st == Player.STATE_ENDED) -> p.pos = d.window.start + c.currentPosition
                c == null -> p.pos = PreviewClock.step(p.pos, now - last, held = paused || p.waiting) // counts only once the moment is showing
                else -> {} // its player is buffering: the moment waits with it
            }
            last = now
            if (p.pos >= d.window.end) {
                if (loop) { p.pos = d.window.start; c?.seekTo(0) } else { end(); break }
            }
        }
    }
    return p
}

/**
 * A preview player: muted, no audio focus (never pauses the music), clipped to [clip] when given, its video at most
 * [maxP]p. [video] false: sound only (the warm next moment: never a second decoder beside the one showing).
 */
private fun player(ctx: Context, url: String, clip: Window?, loop: Boolean, maxP: Int = VIEWER_P, video: Boolean = true): ExoPlayer =
    lightVideoPlayer(ctx, maxP).apply {
        if (!video) videoOff(this, true)
        volume = 0f
        repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        val hls = "itunes.apple.com" in url || ".m3u8" in url // Apple's animated covers are HLS
        setMediaItem(MediaItem.Builder().setUri(url).apply {
            if (hls) setMimeType(MimeTypes.APPLICATION_M3U8)
            if (clip != null) setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setStartPositionMs(clip.start).setEndPositionMs(clip.end).build())
        }.build())
        prepare()
    }

/**
 * A video player for a Canvas, an animated cover or a preview: the short [PreviewBuffer], its video's short side at
 * most [maxP] px ([VideoCap.side]: portrait Canvases too), 30 fps at most.
 */
internal fun lightVideoPlayer(ctx: Context, maxP: Int = VIEWER_P): ExoPlayer = ExoPlayer.Builder(ctx.applicationContext).setLoadControl(PreviewBuffer)
    .setMediaSourceFactory(androidx.media3.exoplayer.source.DefaultMediaSourceFactory(MomentsCache.source(ctx))).build().apply {
    val side = VideoCap.side(maxP)
    trackSelectionParameters = trackSelectionParameters.buildUpon().setMaxVideoSize(side, side).setMaxVideoFrameRate(MAX_FPS).build()
    // so the lag can be measured: adb logcat -s Moments
    addAnalyticsListener(object : androidx.media3.exoplayer.analytics.AnalyticsListener {
        override fun onDroppedVideoFrames(e: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, dropped: Int, elapsedMs: Long) =
            Moments.log("dropped $dropped video frames in $elapsedMs ms")
        override fun onVideoInputFormatChanged(e: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, f: androidx.media3.common.Format, r: androidx.media3.exoplayer.DecoderReuseEvaluation?) =
            Moments.log("video ${f.width}×${f.height} @ ${f.frameRate} fps, ${f.bitrate / 1000} kbps")
    })
}

/** A short buffer, new per player: a preview starts once half a second is in (the default waits for 2.5 s). */
private val PreviewBuffer get() = androidx.media3.exoplayer.DefaultLoadControl.Builder()
    .setBufferDurationsMs(2_000, 15_000, 500, 1_000).build()

private const val FADE_MS = 200L
private const val HANDOFF_MS = 1_500L
private const val MAX_FPS = 30
private const val TICK_MS = 33L // the clock: ~30 a second
internal const val CARD_P = 480 // the Home card's video
internal const val VIEWER_P = 720 // the viewer's

/** The video size cap. Pure, so it's tested. */
object VideoCap {
    /** Both sides at most this for a [p]p video: 16:9 landscape, 9:16 portrait or square all keep their short side ≤ [p]. */
    fun side(p: Int): Int = (p * 16 + 8) / 9 // rounded: 854 for 480p
}

/** Turns [pl]'s video track off (sound only, no decoder) or back on. */
private fun videoOff(pl: ExoPlayer, off: Boolean) {
    pl.trackSelectionParameters = pl.trackSelectionParameters.buildUpon().setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_VIDEO, off).build()
}

/** Eases [pl]'s volume to [to] over [FADE_MS]. */
private suspend fun ramp(pl: ExoPlayer, to: Float) {
    val from = pl.volume
    for (i in 1..8) { pl.volume = from + (to - from) * i / 8f; kotlinx.coroutines.delay(FADE_MS / 8) }
}

/** Lets a player go: a silent one at once, one with sound after fading it out (the crossfade's other half). */
private fun fadeOutRelease(pl: ExoPlayer) {
    if (pl.volume == 0f || !pl.isPlaying) { pl.release(); return }
    videoOff(pl, true) // its sound fades; its picture is gone at once, so two decoders never overlap
    com.wetune.appScope.launch { runCatching { ramp(pl, 0f) }; pl.release() }
}

/**
 * Moments' own media cache (2026-12-15: a moment swiped back to loaded again): every preview player reads through it, so
 * bytes once fetched replay from disk. Its own bounded LRU, apart from the music's. Keyed as the music's cache is
 * ([com.wetune.streamCacheKey]: a stream's signed address changes, its key doesn't). Hits and misses go to the "Moments" log.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal object MomentsCache {
    private const val MB = 200L
    private const val PREFETCH_BYTES = 768L * 1024 // a Canvas loop's start

    private val cache by lazy {
        val ctx = com.wetune.App.ctx
        androidx.media3.datasource.cache.SimpleCache(
            java.io.File(ctx.cacheDir, "moments_media"), androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor(MB shl 20),
            androidx.media3.database.StandaloneDatabaseProvider(ctx),
        )
    }

    // network bytes per open source, logged as a miss when it closes
    private val net = java.util.concurrent.ConcurrentHashMap<androidx.media3.datasource.DataSource, Long>()
    private val meter = object : androidx.media3.datasource.TransferListener {
        override fun onTransferInitializing(s: androidx.media3.datasource.DataSource, d: androidx.media3.datasource.DataSpec, n: Boolean) {}
        override fun onTransferStart(s: androidx.media3.datasource.DataSource, d: androidx.media3.datasource.DataSpec, n: Boolean) {}
        override fun onBytesTransferred(s: androidx.media3.datasource.DataSource, d: androidx.media3.datasource.DataSpec, n: Boolean, bytes: Int) { if (n) net.merge(s, bytes.toLong(), Long::plus) }
        override fun onTransferEnd(s: androidx.media3.datasource.DataSource, d: androidx.media3.datasource.DataSpec, n: Boolean) {
            net.remove(s)?.takeIf { it > 0 }?.let { Moments.log("cache miss: ${it / 1024} KB from the network") }
        }
    }

    fun source(ctx: Context): androidx.media3.datasource.cache.CacheDataSource.Factory = androidx.media3.datasource.cache.CacheDataSource.Factory()
        .setCache(cache)
        .setUpstreamDataSourceFactory(androidx.media3.datasource.DefaultDataSource.Factory(ctx.applicationContext) { com.wetune.RangedSource(androidx.media3.datasource.DefaultHttpDataSource.Factory().createDataSource()) }.setTransferListener(meter))
        .setCacheKeyFactory { spec -> com.wetune.streamCacheKey(spec.uri.toString()) }
        .setFlags(androidx.media3.datasource.cache.CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        .setEventListener(object : androidx.media3.datasource.cache.CacheDataSource.EventListener {
            override fun onCachedBytesRead(cacheSizeBytes: Long, cachedBytesRead: Long) = Moments.log("cache hit: ${cachedBytesRead / 1024} KB from disk")
            override fun onCacheIgnored(reason: Int) = Moments.log("cache ignored ($reason)")
        })

    /** Fetches [url]'s start into the cache (a neighbour's Canvas, so a swipe to it starts from disk). Blocking. */
    fun prefetch(ctx: Context, url: String) {
        if ("itunes.apple.com" in url || ".m3u8" in url) return // HLS: a playlist, not its start
        runCatching {
            val spec = androidx.media3.datasource.DataSpec.Builder().setUri(url).setLength(PREFETCH_BYTES).build()
            androidx.media3.datasource.cache.CacheWriter(source(ctx).createDataSource(), spec, null, null).cache()
        }.onFailure { Moments.log("prefetch failed: ${it.javaClass.simpleName}") }
    }
}

/**
 * The preview players kept warm (2026-12-15: swiping back, or opening the viewer, loaded the moment again). A player in
 * use has one owner (a [Preview]); let go, it's parked by its url, paused (or still playing in a hand-off), for whoever
 * shows that url next: no re-prepare, at its last place. At most [cap] parked (with the one in use: the current, the
 * previous and the next); past that the oldest is let go. Pure but for [release] and [pause], so it's tested.
 */
internal class PlayerPool<P : Any>(private val cap: Int, private val release: (P) -> Unit, private val pause: (P) -> Unit) {
    private val parked = LinkedHashMap<String, P>()
    private val owners = java.util.IdentityHashMap<P, Any>()
    private val handed = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<P, Boolean>())

    val size: Int get() = parked.size
    fun parked(url: String): P? = parked[url]
    fun own(p: P, owner: Any) { owners[p] = owner }
    fun owns(p: P, owner: Any): Boolean = owners[p] === owner

    /** [url]'s parked player, now [owner]'s; null when none is. */
    fun take(url: String, owner: Any): P? = parked.remove(url)?.also { owners[it] = owner; handed += it }

    /** [p] came out of the pool (asked once): it plays on where it was. */
    fun handed(p: P): Boolean = handed.remove(p)

    /**
     * [owner] lets go of [p] (playing [url]): parked, paused unless [playing]. Taken over by someone else meanwhile (the
     * hand-off lent it): nothing, it's theirs.
     */
    fun park(url: String, p: P, owner: Any, playing: Boolean = false) {
        if (owners[p] !== owner) return
        owners.remove(p)
        if (!playing) pause(p)
        parked.remove(url)?.takeIf { it !== p }?.let(::drop)
        parked[url] = p
        while (parked.size > cap) parked.remove(parked.keys.first())?.let(::drop)
    }

    /** [owner] lets go of [p] for good (nothing to park it by). */
    fun forget(p: P, owner: Any) { if (owners[p] === owner) { owners.remove(p); drop(p) } }

    fun pauseAll() = parked.values.forEach(pause)
    fun releaseAll() { parked.values.toList().forEach(::drop); parked.clear() }

    private fun drop(p: P) { handed.remove(p); release(p) }
}

/**
 * The players' pool ([PlayerPool]) and the next moment's sound, prepared ahead (one held at a time). The card ⇄ viewer
 * hand-off: for [HANDOFF_MS] after [handOff], a player let go keeps playing for the other side to [take]; the card
 * lends its own at once ([lend]), so the viewer never makes a new one. Parked players not taken in [KEEP_MS] are let go.
 */
internal object Warm {
    private var held: Pair<String, ExoPlayer>? = null
    private val fades = java.util.IdentityHashMap<ExoPlayer, kotlinx.coroutines.Job>()
    private val pool = PlayerPool<ExoPlayer>(POOL_PARKED, release = { cancelFade(it); fadeOutRelease(it) }, pause = ::fadePause)
    private var handingUntil = 0L
    private var handAudio = true
    private var idle: kotlinx.coroutines.Job? = null

    fun put(ctx: Context, url: String, clip: Window, loop: Boolean) {
        if (held?.first == url) return
        clear()
        held = url to player(ctx, url, clip, loop, video = false) // sound only till it shows
    }

    /** [url]'s warm player for [owner] (the pool's, else the held sound), null when none: [owner] makes one ([own]). */
    fun take(url: String, loop: Boolean, owner: Any): ExoPlayer? {
        val pl = pool.take(url, owner)?.also { cancelFade(it); Moments.log("pool hit") }
            ?: held?.takeIf { it.first == url }?.second?.also { held = null; videoOff(it, false); pool.own(it, owner) }
        if (pl == null) Moments.log("pool miss: a new player")
        pl?.repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        return pl
    }

    fun own(pl: ExoPlayer, owner: Any) = pool.own(pl, owner)
    fun owns(pl: ExoPlayer, owner: Any) = pool.owns(pl, owner)
    fun handed(pl: ExoPlayer): Boolean = pool.handed(pl)

    /** [audio]: the sound players too (card → viewer); the way back with the sound off, only the picture plays on. */
    fun handOff(audio: Boolean = true) {
        handAudio = audio
        handingUntil = android.os.SystemClock.uptimeMillis() + HANDOFF_MS
        com.wetune.appScope.launch { kotlinx.coroutines.delay(HANDOFF_MS); if (android.os.SystemClock.uptimeMillis() >= handingUntil) pool.pauseAll() }
    }

    /** [owner] lets go of [pl] (playing [url]): parked for the next to show it, or let go when there's no url. */
    fun letGo(url: String?, pl: ExoPlayer, owner: Any, audio: Boolean = false) {
        if (url == null) return pool.forget(pl, owner)
        pool.park(url, pl, owner, playing = android.os.SystemClock.uptimeMillis() <= handingUntil && (!audio || handAudio))
        idle?.cancel()
        idle = com.wetune.appScope.launch { kotlinx.coroutines.delay(KEEP_MS); pool.releaseAll() }
    }

    /** The card's players, lent to the viewer at once (still playing), before the viewer looks for them. */
    fun lend(p: Preview) {
        p.video?.let { letGo(p.videoUrl, it, p) }
        p.audio?.let { letGo(p.audioUrl, it, p, audio = true) }
    }

    fun clear() { held?.second?.release(); held = null }

    /** [n]'s sound (a video moment's stream) put ahead, after the switch's crossfade, so at most two players. */
    suspend fun next(ctx: Context, n: Moment, metered: Boolean, loop: Boolean) {
        if (n.scene is Scene.End) return clear()
        val nd = Moments.details(n, metered)
        kotlinx.coroutines.delay(300)
        val url = withContext(Dispatchers.IO) { if (nd.kind == Kind.Video) (if (metered) null else Moments.videoUrl(n.track.ref)) else Moments.audioUrl(n.track) }
        if (url != null) put(ctx, url, nd.window, loop)
    }

    /** [n]'s details looked up and, for a Canvas (Wi-Fi only), its loop's start fetched into [MomentsCache]. */
    suspend fun prefetch(ctx: Context, n: Moment, metered: Boolean) {
        val d = Moments.details(n.track, metered)
        if (!metered && !com.wetune.Playback.playing && d.kind == Kind.Canvas) d.canvas?.let { withContext(Dispatchers.IO) { MomentsCache.prefetch(ctx, it) } }
    }

    // a player parked while it played with sound: its sound eases out, then it pauses (the crossfade's other half)
    private fun fadePause(pl: ExoPlayer) {
        cancelFade(pl)
        if (pl.volume == 0f || !pl.isPlaying) { pl.playWhenReady = false; return }
        fades[pl] = com.wetune.appScope.launch { runCatching { ramp(pl, 0f) }; pl.playWhenReady = false; fades.remove(pl) }
    }

    private fun cancelFade(pl: ExoPlayer) { fades.remove(pl)?.cancel() }
}

internal const val POOL_PARKED = 2 // with the one showing: three warm players at most
private const val KEEP_MS = 60_000L // parked and not taken this long: let go
/**
 * A frame-time log while [on] (adb logcat -s MomentsPerf): every 2 s, how many frames, how many janky (over 1.5 of the
 * display's refresh interval) and the worst gap. A Choreographer callback only, it draws nothing.
 */
@Composable
internal fun JankLog(on: Boolean, where: String) {
    val view = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(on) {
        if (!on || !com.wetune.DEV_LOG) return@DisposableEffect onDispose {}
        val ch = android.view.Choreographer.getInstance()
        val budget = JankMath.budgetNs(view.display?.refreshRate ?: 60f)
        val cb = object : android.view.Choreographer.FrameCallback {
            var last = 0L; var from = 0L; var n = 0; var janky = 0; var worst = 0L
            override fun doFrame(t: Long) {
                if (last > 0) { val dt = t - last; n++; if (JankMath.janky(dt, budget)) janky++; worst = maxOf(worst, dt) }
                if (from == 0L) from = t
                last = t
                if (t - from >= JankMath.EVERY_NS) {
                    android.util.Log.d("MomentsPerf", "$where: $n frames, $janky janky, worst ${worst / 1_000_000} ms")
                    from = t; n = 0; janky = 0; worst = 0
                }
                ch.postFrameCallback(this)
            }
        }
        ch.postFrameCallback(cb)
        onDispose { ch.removeFrameCallback(cb) }
    }
}

/** The jank counter's rules. Pure, so they're tested. */
object JankMath {
    const val EVERY_NS = 2_000_000_000L
    fun budgetNs(hz: Float): Long = (1_000_000_000.0 / hz.coerceAtLeast(1f)).toLong()
    /** A frame gap over 1.5 refresh intervals: at least one frame missed. */
    fun janky(dtNs: Long, budgetNs: Long): Boolean = dtNs * 2 > budgetNs * 3
}
