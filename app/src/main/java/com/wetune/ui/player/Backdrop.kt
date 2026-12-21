package com.wetune.ui.player

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.animation.core.Easing
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.layout
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.runtime.getValue
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.compositeOver
import com.wetune.ui.contrast
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.wetune.Playback
import com.wetune.Settings
import com.wetune.sources.Track
import com.wetune.ui.Motion
import com.wetune.ui.WT
import com.wetune.ui.LocalColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Backdrop styles, in the order the picker lists them: value to label. Three, each clearly its own kind of picture. */
val Backdrops = listOf("gradient" to "Gradient", "blur" to "Blurred art", "flow" to "Colour flow")

/** Loads what a backdrop needs before it shows: the cover's colours and the small image the blurred styles draw. */
private suspend fun prepare(ctx: android.content.Context, art: String?) {
    if (art == null) return
    kotlinx.coroutines.coroutineScope {
        launch { loadColors(ctx, art) }
        launch(Dispatchers.IO) { runCatching { SingletonImageLoader.get(ctx).execute(ImageRequest.Builder(ctx).data(art).size(BLUR_PX).build()) } }
    }
}

/** The cover's sampled colours (cached), and its own width / height into [ratios]. */
internal suspend fun loadColors(ctx: android.content.Context, art: String, on: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO): List<Color>? = colorCache[art] ?: withContext(on) {
    runCatching {
        val r = SingletonImageLoader.get(ctx).execute(ImageRequest.Builder(ctx).data(art).decoderCoroutineContext(on).size(12).allowHardware(false).build())
        (r as? SuccessResult)?.image?.toBitmap()?.also { ratios[art] = it.width.toFloat() / it.height.coerceAtLeast(1) }?.let(::sample)
    }.getOrNull()
}?.also { colorCache[art] = it }

/** Four corners (top-left, top-right, bottom-left, bottom-right) and the bottom edge, averaged from a 12px copy. */
private val colorCache = ConcurrentHashMap<String, List<Color>>()

/** Width / height of each artwork seen, for the "original" cover shape (filled in by the same tiny fetch). */
private val ratios = androidx.compose.runtime.mutableStateMapOf<String, Float>()

/** [art]'s colours, at once when cached; until they're known the last picture's stay (2026-12-17, the user: the title flashed white). Null: it has none. */
@Composable
fun coverColors(art: String?): List<Color>? {
    val ctx = LocalContext.current
    val v by produceState(art?.let { colorCache[it] }, art) { value = if (art == null) null else loadColors(ctx, art) }
    return if (art == null) null else colorCache[art] ?: v
}

private fun sample(b: Bitmap): List<Color> {
    val w = b.width; val h = b.height
    fun avg(x0: Int, y0: Int, x1: Int, y1: Int): Color {
        var r = 0L; var g = 0L; var bl = 0L; var n = 0
        for (y in y0 until y1) for (x in x0 until x1) { val p = b.getPixel(x, y); r += (p shr 16) and 0xFF; g += (p shr 8) and 0xFF; bl += p and 0xFF; n++ }
        n = n.coerceAtLeast(1)
        return Color((r / n).toInt(), (g / n).toInt(), (bl / n).toInt())
    }
    return listOf(avg(0, 0, w / 2, h / 2), avg(w / 2, 0, w, h / 2), avg(0, h / 2, w / 2, h), avg(w / 2, h / 2, w, h), avg(0, h - 1, w, h))
}

// ---- styles -------------------------------------------------------------------------------------------------------

/** Size (px) of the cover copy the blurred backgrounds draw; [prepare] loads this same size so it's ready on the first frame. */
private const val BLUR_PX = 128

/**
 * The moving cover's player, kept while Now Playing is closed so reopening shows the video at once (no new lookup, no
 * new buffering). Let go when the song changes or is cleared ([keepVideoCoverFor]).
 */
internal object HeldVideo {
    var id: String? = null; private var url: String? = null
    var covers: Pair<String?, String?>? = null // the held song's (Spotify, Apple) lookup, so reopening keeps the source option
    var player: androidx.media3.exoplayer.ExoPlayer? = null; private set
    var aspect by mutableFloatStateOf(0f) // width / height, once the video says
    var shown by androidx.compose.runtime.mutableStateOf(false) // its first frame has been drawn
    var view: android.view.TextureView? = null // where it plays
    var level by androidx.compose.runtime.mutableStateOf<androidx.compose.runtime.State<Float>?>(null) // how much of it shows over the cover now: what lies under the two fades with it

    fun take(ctx: android.content.Context, id: String, u: String): androidx.media3.exoplayer.ExoPlayer {
        player?.let { if (this.id == id && url == u) return it }
        release()
        this.id = id; url = u
        return com.wetune.ui2.moments.lightVideoPlayer(ctx).apply { // 720p at most, a short buffer: never competes with the music
            volume = 0f
            repeatMode = androidx.media3.common.Player.REPEAT_MODE_ONE
            // Apple's covers are HLS streams (said so, as their addresses don't always end in .m3u8); Spotify's Canvas is a plain MP4
            val hls = "itunes.apple.com" in u || ".m3u8" in u
            setMediaItem(androidx.media3.common.MediaItem.Builder().setUri(u).apply { if (hls) setMimeType(androidx.media3.common.MimeTypes.APPLICATION_M3U8) }.build())
            addListener(object : androidx.media3.common.Player.Listener {
                override fun onVideoSizeChanged(v: androidx.media3.common.VideoSize) { if (v.height > 0) aspect = v.width * v.pixelWidthHeightRatio / v.height }
                override fun onRenderedFirstFrame() { shown = true }
            })
            prepare()
            player = this
        }
    }

    /** The held song's moving covers for song [id], when it's the one held. */
    fun coversFor(id: String): Pair<String?, String?>? = covers.takeIf { this.id == id && player != null }

    fun release() { player?.release(); player = null; id = null; url = null; covers = null; aspect = 0f; shown = false; view = null }
}

/**
 * The song whose moving-cover lookup has answered (with a video or without). Until it's the current song, whether that
 * song has one is unknown: Now Playing then keeps what it showed (Immersive Canvas, the switch) instead of bouncing.
 */
var videoCheckedFor by androidx.compose.runtime.mutableStateOf<String?>(null)
    private set

/**
 * The moving cover's frame on screen now, [w] px wide, as [VideoCover] shows it in a frame of [ratio] (width / height); null until
 * there is one. A small copy the GPU makes, a few ms: on the main thread, as the view is asked.
 */
fun canvasFrame(w: Int, ratio: Float): android.graphics.Bitmap? {
    val v = HeldVideo.view?.takeIf { HeldVideo.shown && it.isAvailable && it.width > 0 && it.height > 0 } ?: return null
    val h = (w / ratio).toInt().coerceAtLeast(1)
    val a = v.width.toFloat() / v.height // the view is the whole video; what its frame crops goes here too
    val (bw, bh) = if (a > ratio) (h * a).toInt().coerceAtLeast(w) to h else w to (w / a).toInt().coerceAtLeast(h)
    val all = runCatching { v.getBitmap(bw, bh) }.getOrNull() ?: return null
    return android.graphics.Bitmap.createBitmap(all, (bw - w) / 2, (bh - h) / 2, w, h)
}

/**
 * A moving cover in place of the artwork (source: [animatedCoverUrl]): muted, looping,
 * cropped to the cover's own frame and shape (the caller clips), fading in over the artwork at its first frame. Nothing
 * on mobile data when Settings.npVideoWifiOnly, nor when the song has no video: the artwork simply stays. Follows the
 * music (paused with it); kept, paused, while Now Playing is closed ([HeldVideo]).
 */
@Composable
fun VideoCover(t: Track, modifier: Modifier = Modifier, active: Boolean = true) {
    val ctx = LocalContext.current
    val wifiOnly = Settings.npVideoWifiOnly
    // per song: (song id, its (Spotify, Apple) videos). Keyed by the id, so a song change never shows (or offers the switch
    // for) the previous song's video while the new one is looked up: produceState keeps its last value across key changes.
    // Starts from the held videos when they're this song's (Now Playing reopened).
    val found by produceState<Pair<String, Pair<String?, String?>>?>(HeldVideo.coversFor(t.id)?.let { t.id to it }, t.id, wifiOnly) {
        if (value?.first == t.id && value?.second?.let { it.first ?: it.second } != null && (!wifiOnly || onWifi(ctx))) return@produceState
        value = null
        value = t.id to withContext(Dispatchers.IO) {
            runCatching {
                if (wifiOnly && !onWifi(ctx)) null
                else animatedCoversFor(t)
            }.getOrNull() ?: (null to null)
        }
    }
    val covers = found?.takeIf { it.first == t.id }?.second
    val (spotify, apple) = covers ?: (null to null)
    if (covers != null) androidx.compose.runtime.SideEffect {
        videoCheckedFor = t.id
        NowPlaying.videoKinds = t.id to ((spotify != null) to (apple != null))
    }
    // the user's source when the song has both, else whichever it has
    val target = when (canvasPick(Settings.canvasSource, spotify != null, apple != null)) { "apple" -> apple; "spotify" -> spotify; else -> null } ?: return
    androidx.compose.runtime.SideEffect { NowPlaying.videoFor = t.id } // offers the Cover / Video switch for this song
    val on = NowPlaying.videoOn
    // switching Apple ↔ Spotify on the same song: the showing video fades out to the artwork first, then the other one
    // takes its place and fades in at its first frame (no black frame, no cut)
    var u by remember(t.id) { androidx.compose.runtime.mutableStateOf(target) }
    var swapping by remember(t.id) { androidx.compose.runtime.mutableStateOf(false) }
    LaunchedEffect(target) {
        if (target == u) return@LaunchedEffect
        swapping = true
        if (HeldVideo.shown && on) kotlinx.coroutines.delay(Motion.GLOW.toLong())
        u = target; swapping = false
    }
    val player = remember(t.id, u) { HeldVideo.take(ctx, t.id, u) }
    androidx.compose.runtime.SideEffect { HeldVideo.covers = covers }
    val aspect = HeldVideo.aspect
    val shown = HeldVideo.shown
    // closing Now Playing pauses the held video; it's let go only when the song changes or is cleared
    DisposableEffect(player) { onDispose { player.playWhenReady = false } }
    // paused while the artwork shows, and while a panel covers it ([active])
    // and while Moments' viewer is open: one video decoder at a time (2026-12-14, the Moments lag)
    val moments = com.wetune.ui2.moments.MomentOverlay.shown != null
    LaunchedEffect(player, Playback.playing, on, active, moments) { player.playWhenReady = Playback.playing && on && active && !moments }
    val fade = androidx.compose.animation.core.animateFloatAsState(if (shown && on && !swapping) 1f else 0f, tween(Motion.GLOW), label = "video")
    DisposableEffect(fade) { HeldVideo.level = fade; onDispose { if (HeldVideo.level === fade) HeldVideo.level = null } }
    val screen = androidx.compose.ui.platform.LocalView.current
    // a view per player: the factory runs once, so a player swapped in (the other service's Canvas) needs its own
    // TextureView, or it renders to nothing and the artwork stays (the "switch does nothing" bug)
    Box(modifier.fillMaxSize().clipToBounds()) { androidx.compose.runtime.key(player) {
        androidx.compose.ui.viewinterop.AndroidView(
            factory = { android.view.TextureView(it).also { v -> player.setVideoTextureView(v); HeldVideo.view = v } },
            modifier = Modifier
                .layout { m, cs ->
                    // fill the cover's frame at the video's own shape, centred (the overflow is clipped): never stretched
                    val w = cs.maxWidth; val h = cs.maxHeight
                    val a = if (aspect > 0f) aspect else 16f / 9f
                    fun fit(w: Int, h: Int) = if (w.toFloat() / h > a) w to (w / a).toInt() else (h * a).toInt() to h
                    val (vw, vh) = fit(w, h)
                    // the view keeps one size (enough for the whole screen) and is scaled to the frame: resizing a
                    // TextureView reallocates its buffers, and the frame changes size every frame of Immersive Canvas
                    val (bw, bh) = fit(maxOf(w, screen.width), maxOf(h, screen.height)).let { (x, y) -> x.coerceAtLeast(1) to y.coerceAtLeast(1) }
                    val pl = m.measure(androidx.compose.ui.unit.Constraints.fixed(bw, bh))
                    layout(w, h) { pl.placeWithLayer((w - bw) / 2, (h - bh) / 2) { scaleX = vw.toFloat() / bw; scaleY = vh.toFloat() / bh } }
                }
                .graphicsLayer { alpha = fade.value },
        )
    } }
}

/**
 * Whose Canvas plays: [source] (Settings.canvasSource: "apple" | "spotify") when the song has both, else whichever it
 * has; null with none. Shared by the player ([VideoCover]) and the switch's selected segment, so they always agree.
 */
fun canvasPick(source: String, spotify: Boolean, apple: Boolean): String? = when {
    apple && (source == "apple" || !spotify) -> "apple"
    spotify -> "spotify"
    else -> null
}

/** Whether the phone is on Wi-Fi (or Ethernet) right now. */
private fun onWifi(ctx: android.content.Context): Boolean {
    val cm = ctx.getSystemService(android.net.ConnectivityManager::class.java) ?: return false
    val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
    return caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET)
}

/** Where a moving cover's video comes from: Spotify's Canvas and Apple Music's animated album cover (never YouTube videos). Blocking. */
private fun animatedCoversFor(t: Track): Pair<String?, String?> = com.wetune.Motion.coversFor(t)

