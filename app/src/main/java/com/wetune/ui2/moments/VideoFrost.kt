package com.wetune.ui2.moments

import android.graphics.Bitmap
import android.view.PixelCopy
import android.view.SurfaceView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.wetune.ui2.Glass2
import com.wetune.ui2.LocalFrostTint
import com.wetune.ui2.Pane
import com.wetune.ui2.T2
import kotlinx.coroutines.delay
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/**
 * Frames of a moment's video SurfaceView, grabbed off the main thread: PixelCopy runs on [VideoGrab]'s own HandlerThread
 * (its copy is synchronous below API 34, so it's never called on the main thread), and so does the frost's blur.
 */
internal object VideoGrab {
    private val thread by lazy { android.os.HandlerThread("MomentsFrost").apply { start() } }
    val bg: android.os.Handler by lazy { android.os.Handler(thread.looper) }
    val main = android.os.Handler(android.os.Looper.getMainLooper())

    /** The video surface on screen (the newest one shown) and its moment's track id. */
    var live: Pair<SurfaceView, String>? = null

    /**
     * The last frame of the hand-off (card ⇄ viewer), by track id: shown over the other side's new surface till its first
     * frame, so the Canvas never blinks to the cover (a new SurfaceView is a new surface: nothing on it till then).
     */
    var still by mutableStateOf<Pair<String, ImageBitmap>?>(null)

    fun stillOf(id: String?): ImageBitmap? = still?.takeIf { it.first == id }?.second

    /** Grabs the [live] surface's frame (half size) as the hand-off's [still]; nothing on failure (the cover then, as before). */
    fun grabStill() {
        val (sv, id) = live ?: return
        val f = sv.holder.surfaceFrame
        if (f.width() <= 0 || f.height() <= 0) return
        val bmp = Bitmap.createBitmap((f.width() / 2).coerceAtLeast(1), (f.height() / 2).coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        bg.post {
            val t0 = android.os.SystemClock.elapsedRealtime()
            runCatching {
                PixelCopy.request(sv, bmp, { r ->
                    if (com.wetune.DEV_LOG) android.util.Log.d("MomentsPerf", "hand-off still ${if (r == PixelCopy.SUCCESS) "ok" else "failed $r"} in ${android.os.SystemClock.elapsedRealtime() - t0} ms")
                    if (r == PixelCopy.SUCCESS) main.post { still = id to bmp.asImageBitmap() }
                }, bg)
            }
        }
    }

    /** Lets go of [id]'s still once its surface shows (and the poster's fade is over). */
    fun drop(id: String?) { if (still?.first == id) still = null }
}

/**
 * The frost over a playing video (2026-12-15, the user: real frost, not the plain fill): a ~1/[SCALE] frame of the strip
 * behind the panes, grabbed from the SurfaceView a few times a second and blurred off the main thread, crossfading
 * between grabs. Until the first grab (or if PixelCopy fails) the panes are the plain fill.
 */
internal class VideoFrost {
    /** The panes' bounds in the window, with the blur's margin. */
    var strip: Rect? = null
    var cur by mutableStateOf<Frame?>(null)
    var prev: Frame? = null
    val mix = Animatable(1f)
    var failed by mutableStateOf(false)

    /** A blurred grab and the window rect it shows. */
    class Frame(val image: ImageBitmap, val rect: Rect)
}

/** Grabs [p]'s video behind the panes every [FROST_MS] while [on] (and its first frame is out). */
@Composable
internal fun rememberVideoFrost(p: Preview?, on: Boolean): VideoFrost {
    val vf = remember { VideoFrost() }
    val radius = with(LocalDensity.current) { FrostBlur.radius(Glass2.FROST_BLUR * density) }
    LaunchedEffect(p, on) {
        if (!on || p == null) return@LaunchedEffect
        val busy = AtomicBoolean(false)
        val stats = LongArray(3) // grabs, copy ms, blur ms
        while (true) {
            delay(FROST_MS)
            val sv = p.surface ?: continue
            val strip = vf.strip ?: continue
            if (!p.shown || busy.get()) continue // the cap: never a second grab while one runs
            val src = FrostBlur.source(sv, strip) ?: continue
            busy.set(true)
            val w = (src.width() / SCALE).coerceAtLeast(1); val h = (src.height() / SCALE).coerceAtLeast(1)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val loc = IntArray(2).also(sv::getLocationInWindow)
            val sx = sv.width / sv.holder.surfaceFrame.width().toFloat(); val sy = sv.height / sv.holder.surfaceFrame.height().toFloat()
            val rect = Rect(loc[0] + src.left * sx, loc[1] + src.top * sy, loc[0] + src.right * sx, loc[1] + src.bottom * sy)
            VideoGrab.bg.post {
                val t0 = android.os.SystemClock.elapsedRealtime()
                val ok = runCatching {
                    PixelCopy.request(sv, src, bmp, { r ->
                        val t1 = android.os.SystemClock.elapsedRealtime()
                        if (r == PixelCopy.SUCCESS) FrostBlur.blur(bmp, radius)
                        val t2 = android.os.SystemClock.elapsedRealtime()
                        stats[0]++; stats[1] += t1 - t0; stats[2] += t2 - t1
                        if (stats[0] % LOG_EVERY == 0L) {
                            if (com.wetune.DEV_LOG) android.util.Log.d("MomentsPerf", "frost: ${w}×$h, copy ${stats[1] / LOG_EVERY} ms, blur ${stats[2] / LOG_EVERY} ms (avg of $LOG_EVERY)")
                            stats[1] = 0; stats[2] = 0
                        }
                        VideoGrab.main.post {
                            busy.set(false)
                            if (r != PixelCopy.SUCCESS) { if (!vf.failed && com.wetune.DEV_LOG) android.util.Log.d("MomentsPerf", "frost: PixelCopy failed $r, the plain fill"); vf.failed = true; return@post }
                            vf.failed = false
                            vf.prev = vf.cur
                            vf.cur = VideoFrost.Frame(bmp.asImageBitmap(), rect)
                        }
                    }, VideoGrab.bg)
                }.isSuccess
                if (!ok) VideoGrab.main.post { busy.set(false); vf.failed = true }
            }
        }
    }
    // a new grab crossfades in over the last
    LaunchedEffect(vf.cur) { if (vf.prev != null) { vf.mix.snapTo(0f); vf.mix.animateTo(1f, tween(FADE_MS)) } }
    return vf
}

/**
 * Panes of [vf]'s frost behind this element's content: the blurred grab, the navbar's tint and its hairline (as
 * [com.wetune.ui2.glassPanes]); before the first grab or after a failure, the plain fill.
 */
internal fun Modifier.videoFrost(vf: VideoFrost, panes: Density.(Size) -> List<Pane>): Modifier = composed {
    val c = T2.c
    val cover = LocalFrostTint.current
    val path = remember { Path() }
    var pos by remember { mutableStateOf(Offset.Zero) }
    val sat = remember { ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(Glass2.FROST_SATURATION) }) }
    val density = LocalDensity.current.density
    onGloballyPositioned {
        pos = it.positionInWindow()
        val m = Glass2.FROST_BLUR * 3 * density
        val b = it.boundsInWindow()
        vf.strip = b.inflate(m)
    }.drawBehind {
        val f = vf.cur.takeIf { !vf.failed }
        val k = vf.mix.value
        val tint = (com.wetune.ui2.Tint.calm(cover(), c.frost) ?: c.frost).copy(alpha = Glass2.TINT_ALPHA)
        for (p in panes(size)) {
            if (p.rect.width <= 0f || p.rect.height <= 0f) continue
            val r = CornerRadius(p.corner)
            if (f == null) drawRoundRect(Color.Black.copy(alpha = OVER_VIDEO_ALPHA), p.rect.topLeft, p.rect.size, r)
            else {
                path.reset(); path.addRoundRect(RoundRect(p.rect, r))
                clipPath(path) {
                    vf.prev?.takeIf { k < 1f }?.let { frame(it, pos, 1f, sat) }
                    frame(f, pos, if (vf.prev == null) 1f else k, sat)
                }
                drawRoundRect(tint, p.rect.topLeft, p.rect.size, r)
            }
            drawRoundRect(c.separator, Offset(p.rect.left + 0.5f, p.rect.top + 0.5f), Size(p.rect.width - 1f, p.rect.height - 1f), CornerRadius(maxOf(p.corner - 0.5f, 0f)), style = HAIR)
        }
    }
}

private val HAIR = Stroke(1f)

private fun DrawScope.frame(f: VideoFrost.Frame, pos: Offset, alpha: Float, sat: ColorFilter) = drawImage(
    f.image, dstOffset = IntOffset((f.rect.left - pos.x).roundToInt(), (f.rect.top - pos.y).roundToInt()),
    dstSize = IntSize(f.rect.width.roundToInt(), f.rect.height.roundToInt()), alpha = alpha, colorFilter = sat, filterQuality = FilterQuality.Low,
)

/** The frost's pieces. [radius] is pure, so it's tested. */
internal object FrostBlur {
    /** The box radius at 1/[SCALE] for a blur of [blurPx] screen px (three box passes ≈ a gaussian). */
    fun radius(blurPx: Float): Int = (blurPx / SCALE / 2f).roundToInt().coerceIn(1, 8)

    /** [strip] (window px) in [sv]'s surface px, held to the surface; null when they don't meet. */
    fun source(sv: SurfaceView, strip: Rect): android.graphics.Rect? {
        val fr = sv.holder.surfaceFrame
        if (sv.width <= 0 || sv.height <= 0 || fr.width() <= 0) return null
        val loc = IntArray(2).also(sv::getLocationInWindow)
        val sx = fr.width() / sv.width.toFloat(); val sy = fr.height() / sv.height.toFloat()
        val r = android.graphics.Rect(((strip.left - loc[0]) * sx).toInt(), ((strip.top - loc[1]) * sy).toInt(), ((strip.right - loc[0]) * sx).toInt(), ((strip.bottom - loc[1]) * sy).toInt())
        return if (r.intersect(0, 0, fr.width(), fr.height()) && r.width() >= SCALE && r.height() >= SCALE) r else null
    }

    /** Blurs [b] in place (the haze's 3-pass box blur, [com.wetune.ui2.kit.HazeMath]). */
    fun blur(b: Bitmap, radius: Int) {
        val w = b.width; val h = b.height
        val px = IntArray(w * h)
        b.getPixels(px, 0, w, 0, 0, w, h)
        b.setPixels(com.wetune.ui2.kit.HazeMath.blur(px, w, h, radius), 0, w, 0, 0, w, h)
    }
}

private const val SCALE = 8 // the grab's scale: 1/8 of the surface
private const val FROST_MS = 280L // ~3.5 grabs a second
private const val FADE_MS = 240
private const val LOG_EVERY = 20L
