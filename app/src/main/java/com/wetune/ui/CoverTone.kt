package com.wetune.ui

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.wetune.ui2.Accent2
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * A cover's dominant colour, the way a person would name it: the whole artwork at 24 × 24, its pixels grouped into 24
 * hue buckets, each pixel counting by how colourful and how bright it is (greys, black and white barely count), and
 * the colour of the heaviest bucket. Colourless covers give their average grey. Cached per artwork.
 */
object CoverTone {
    /** One thread at background priority, for pictures of songs that aren't playing yet: never in the audio's way. */
    val quiet: kotlinx.coroutines.CoroutineDispatcher by lazy {
        java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread({ android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND); r.run() }, "quiet") }.asCoroutineDispatcher()
    }

    /** Where picture work runs: [usual], or [quiet] when asked for from there. */
    suspend fun work(usual: kotlinx.coroutines.CoroutineDispatcher): kotlinx.coroutines.CoroutineDispatcher =
        if (kotlinx.coroutines.currentCoroutineContext()[kotlin.coroutines.ContinuationInterceptor] === quiet) quiet else usual

    private val cache = ConcurrentHashMap<String, Int>()

    fun cached(art: String?): Int? = art?.let { cache[it] }

    suspend fun of(ctx: Context, art: String?): Int? {
        if (art == null) return null
        cache[art]?.let { return it }
        val on = work(Dispatchers.IO)
        return withContext(on) {
            runCatching {
                val r = SingletonImageLoader.get(ctx).execute(ImageRequest.Builder(ctx).data(art).decoderCoroutineContext(on).size(24).allowHardware(false).build())
                val bmp = (r as? SuccessResult)?.image?.toBitmap() ?: return@runCatching null
                val px = IntArray(bmp.width * bmp.height).also { bmp.getPixels(it, 0, bmp.width, 0, 0, bmp.width, bmp.height) }
                hues[art] = hues(px)
                dominant(px)
            }.getOrNull()
        }?.also { cache[art] = it }
    }

    private val hues = ConcurrentHashMap<String, Hues>()

    /** [art]'s [hues], known once [of] is. */
    fun cachedHues(art: String?): Hues? = art?.let { hues[it] }

    private val footCache = ConcurrentHashMap<String, Int>()

    fun cachedFoot(art: String?): Int? = art?.let { footCache[it] }

    /** The average colour of the cover's bottom rows (24 × 24): what its blurred glow shows where it meets the page. */
    suspend fun foot(ctx: Context, art: String?): Int? {
        if (art == null) return null
        footCache[art]?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching {
                val r = SingletonImageLoader.get(ctx).execute(ImageRequest.Builder(ctx).data(art).size(24).allowHardware(false).build())
                val bmp = (r as? SuccessResult)?.image?.toBitmap() ?: return@runCatching null
                val rows = maxOf(1, bmp.height / 6)
                val px = IntArray(bmp.width * rows).also { bmp.getPixels(it, 0, bmp.width, 0, bmp.height - rows, bmp.width, rows) }
                average(px)
            }.getOrNull()
        }?.also { footCache[art] = it }
    }

    /** The plain average of [pixels] (ARGB, opaque). */
    fun average(pixels: IntArray): Int {
        var r = 0L; var g = 0L; var b = 0L
        for (p in pixels) { r += (p shr 16) and 0xFF; g += (p shr 8) and 0xFF; b += p and 0xFF }
        val n = pixels.size.coerceAtLeast(1)
        return (0xFF shl 24) or ((r / n).toInt() shl 16) or ((g / n).toInt() shl 8) or (b / n).toInt()
    }

    /** The dominant colour of [pixels] (ARGB); barely any colour: their average grey. */
    fun dominant(pixels: IntArray): Int = hues(pixels).own.firstOrNull()?.toArgb() ?: average(pixels)

    /** [own]: the cover's colours, the heaviest first ([dominant]), then up to two more clearly different hues that take a fair part of it; empty: it has none. [accent]: its liveliest colour well away from the first, however small (a yellow title, a red scarf); null: one hue is all there is. */
    data class Hues(val own: List<Color>, val accent: Color? = null)

    /** The [Hues] of [pixels]. Plain maths, so it's tested. */
    fun hues(pixels: IntArray): Hues {
        val fair = groups(pixels) { s, v -> (s * s * v).takeIf { it >= 0.02 } ?: 0.0 } // colourful and bright counts; greys and darks hardly
        val out = mutableListOf<Int>()
        for (g in fair) {
            if (g.weight < pixels.size * 0.01 || (out.isNotEmpty() && g.weight < fair[0].weight * HUE_SHARE)) break
            if (out.none { Accent2.apart(it, g.argb) < HUE_APART }) out += g.argb
            if (out.size == 3) break
        }
        val first = out.firstOrNull() ?: return Hues(emptyList())
        val accent = groups(pixels) { s, v -> if (s > 0.35 && v > 0.3) s * s * v else 0.0 }
            .filter { it.count >= pixels.size * 0.004 && Accent2.apart(it.argb, first) >= Accent2.ACCENT_APART }
            .map { it to it.weight / it.count * kotlin.math.sqrt(it.count / pixels.size.toDouble()) } // how vivid first, how much of it second
            .maxByOrNull { it.second }?.takeIf { it.second >= STANDS_OUT }?.first
        return Hues(out.map { Color(it) }, accent?.let { Color(it.argb) })
    }

    private class Group(val argb: Int, val weight: Double, val count: Int)

    /** [pixels] by hue, 15° each, a pixel of some saturation and value counting as [weigh] says; the heaviest first. */
    private fun groups(pixels: IntArray, weigh: (Double, Double) -> Double): List<Group> {
        val weight = DoubleArray(24); val r = DoubleArray(24); val g = DoubleArray(24); val b = DoubleArray(24); val n = IntArray(24)
        for (p in pixels) {
            val mx = maxOf(p shr 16 and 0xFF, p shr 8 and 0xFF, p and 0xFF); val mn = minOf(p shr 16 and 0xFF, p shr 8 and 0xFF, p and 0xFF)
            val w = weigh(if (mx == 0) 0.0 else (mx - mn) / mx.toDouble(), mx / 255.0)
            if (w <= 0.0) continue
            val k = (Accent2.hue(p) / 15f).toInt().coerceIn(0, 23)
            n[k]++; weight[k] += w; r[k] += w * (p shr 16 and 0xFF); g[k] += w * (p shr 8 and 0xFF); b[k] += w * (p and 0xFF)
        }
        return weight.indices.filter { n[it] > 0 }.sortedByDescending { weight[it] }.map { k ->
            fun ch(x: DoubleArray) = (x[k] / weight[k] + 0.5).toInt()
            Group((0xFF shl 24) or (ch(r) shl 16) or (ch(g) shl 8) or ch(b), weight[k], n[k])
        }
    }

    private const val STANDS_OUT = 0.01 // less is a stray pixel or a dull one
    private const val HUE_SHARE = 0.15 // of the heaviest's weight: less is a detail, not the cover's colour
    private const val HUE_APART = 30f // degrees: closer is the same colour by name

    /** A deep paper shade of [tone]: its hue, saturation kept rich (a grey stays grey), dark enough for white type. */
    fun paper(tone: Int): Color {
        val hsv = FloatArray(3).also { android.graphics.Color.colorToHSV(tone, it) }
        val s = if (hsv[1] < 0.12f) hsv[1] else hsv[1].coerceIn(0.45f, 0.75f)
        return Color(android.graphics.Color.HSVToColor(floatArrayOf(hsv[0], s, 0.30f)))
    }
}

/** WCAG contrast ratio of [a] on [b] (both opaque). */
fun contrast(a: Color, b: Color): Float {
    val la = a.luminance() + 0.05f; val lb = b.luminance() + 0.05f
    return maxOf(la, lb) / minOf(la, lb)
}

/**
 * [c] moved the least toward [toward] (white for light text, black for dark) that reads at [min]:1 on [bg]; [toward]
 * itself when even that can't (then it's as readable as plain text there).
 */
fun liftToContrast(c: Color, bg: Color, toward: Color, min: Float = 4.5f): Color {
    if (contrast(c, bg) >= min) return c
    if (contrast(toward, bg) < min) return toward
    var lo = 0f; var hi = 1f
    repeat(14) { val mid = (lo + hi) / 2f; if (contrast(androidx.compose.ui.graphics.lerp(c, toward, mid), bg) >= min) hi = mid else lo = mid }
    return androidx.compose.ui.graphics.lerp(c, toward, hi)
}

