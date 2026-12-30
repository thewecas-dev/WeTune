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
import com.wetune.ui2.kit.HazeMath
import com.wetune.ui2.kit.Mesh
import com.wetune.ui2.kit.Sleeve
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * What a cover's picture says, from one small copy ([SIZE]): its backdrop's colour ([foot]), which every page, card and sheet of it wears
 * (2026-12-29, the user: "i want the background to match with the cover, not just take some color and use it"), and its [Hues], the
 * main one the same (picked in the same way everywhere). Cached per artwork.
 */
object CoverTone {
    /** One thread at background priority, for pictures of songs that aren't playing yet: never in the audio's way. */
    val quiet: kotlinx.coroutines.CoroutineDispatcher by lazy {
        java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread({ android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND); r.run() }, "quiet") }.asCoroutineDispatcher()
    }

    /** Where picture work runs: [usual], or [quiet] when asked for from there. */
    suspend fun work(usual: kotlinx.coroutines.CoroutineDispatcher): kotlinx.coroutines.CoroutineDispatcher =
        if (kotlinx.coroutines.currentCoroutineContext()[kotlin.coroutines.ContinuationInterceptor] === quiet) quiet else usual

    private class Cover(val foot: Int, val hues: Hues)

    private val covers = ConcurrentHashMap<String, Cover>() // by the picture at any size, so a thumbnail and a big cover never give two colours

    private fun known(art: String?): Cover? = art?.let { covers[Sleeve.key(it)] }

    private suspend fun load(ctx: Context, art: String?): Cover? {
        if (art == null) return null
        known(art)?.let { return it }
        val on = work(Dispatchers.IO)
        return withContext(on) {
            runCatching {
                val r = SingletonImageLoader.get(ctx).execute(ImageRequest.Builder(ctx).data(art).decoderCoroutineContext(on).size(SIZE).allowHardware(false).build())
                val bmp = (r as? SuccessResult)?.image?.toBitmap() ?: return@runCatching null
                val px = IntArray(bmp.width * bmp.height).also { bmp.getPixels(it, 0, bmp.width, 0, 0, bmp.width, bmp.height) }
                val foot = foot(px, bmp.width, bmp.height)
                Cover(foot, hues(px, foot))
            }.getOrNull()
        }?.let { covers.putIfAbsent(Sleeve.key(art), it) ?: it }
    }

    /** [art]'s colours, its main one first; known once [foot] is. */
    fun cachedHues(art: String?): Hues? = known(art)?.hues

    fun cachedFoot(art: String?): Int? = known(art)?.foot

    /** The colour of the cover's backdrop, which its foot runs on into. */
    suspend fun foot(ctx: Context, art: String?): Int? = load(ctx, art)?.foot

    /**
     * [foot] of a [w] × [h] picture (ARGB): the colour a person would name for its background. Its pixels are gathered into groups of one
     * colour (OKLab, light and shade counting half), and the group that is most the backdrop wins: how much of the picture and above all
     * of its borders it holds (the sides, lower down more, and the foot), how even and in one piece it is, how strong its colour is;
     * skin, near black and near white count less. It gives that group's own colour, never a mix of two.
     */
    fun foot(px: IntArray, w: Int, h: Int): Int {
        if (maxOf(w, h) > SIZE) return (SIZE / maxOf(w, h).toFloat()).let { k -> (w * k).roundToInt().coerceAtLeast(1) to (h * k).roundToInt().coerceAtLeast(1) }.let { (a, b) -> foot(shrink(px, w, h, a, b), a, b) }
        val n = px.size
        val lab = Array(n) { Mesh.lab(px[it]) }
        val edge = FloatArray(n) { i ->
            val x = (i % w + 0.5f) / w; val y = (i / w + 0.5f) / h
            maxOf((1f - step(minOf(x, 1f - x), 0.04f, 0.16f)) * (0.4f + 0.6f * y), (1f - step(1f - y, 0.04f, 0.16f)) * 0.9f, (1f - step(y, 0.03f, 0.12f)) * 0.25f)
        }
        val edges = edge.sum()
        val group = IntArray(n) { -1 }
        var best = 0; var most = -1f; var left = n
        for (g in 0 until GROUPS) {
            if (left < n * 0.02f) break
            val at = heart(lab, edge, group)
            var size = 0; var border = 0f; var near = 0
            for (i in 0 until n) if (group[i] < 0) far(lab[i], at).let { d -> if (d < REACH) { group[i] = g; size++; border += edge[i]; if (d < REACH / 2) near++ } }
            if (size == 0) break
            left -= size
            var same = 0; var sides = 0
            for (i in 0 until n) if (group[i] == g) {
                if (i % w > 0) { sides++; if (group[i - 1] == g) same++ }
                if (i % w < w - 1) { sides++; if (group[i + 1] == g) same++ }
                if (i >= w) { sides++; if (group[i - w] == g) same++ }
                if (i < n - w) { sides++; if (group[i + w] == g) same++ }
            }
            val even = 0.5f * near / size + 0.5f * same / maxOf(1, sides)
            val score = (0.4f * size / n + 0.6f * border / edges) * (0.4f + 0.6f * even) * looks(at)
            if (score > most) { most = score; best = g }
        }
        return typical(lab.filterIndexed { i, _ -> group[i] == best })
    }

    /** How far two OKLab colours lie apart, light and shade counting less: a lit wall is one colour. */
    private fun far(p: FloatArray, q: FloatArray): Float { val l = (p[0] - q[0]) * 0.5f; val a = (p[1] - q[1]) * HUES; val b = (p[2] - q[2]) * HUES; return sqrt(l * l + a * a + b * b) }

    /** The middle of the densest colour among the pixels in no [group] yet, the borders' counting more. */
    private fun heart(lab: Array<FloatArray>, edge: FloatArray, group: IntArray): FloatArray {
        fun cell(p: FloatArray) = ((p[0] / 0.09f).toInt() + 1) * 256 + (floor(p[1] / 0.045f).toInt() + 8) * 16 + floor(p[2] / 0.045f).toInt() + 8 // sRGB stays off the outer cells
        val cells = FloatArray(14 * 256)
        for (i in lab.indices) if (group[i] < 0) cells[cell(lab[i])] += 1f + 2f * edge[i]
        var top = 0; var most = -1f
        for (c in cells.indices) if (cells[c] > 0f) {
            var s = 0f
            for (l in -1..1) for (a in -1..1) for (b in -1..1) s += cells[c + l * 256 + a * 16 + b] / (1 shl abs(l) + abs(a) + abs(b))
            if (s > most) { most = s; top = c }
        }
        fun mean(of: (Int) -> Boolean): FloatArray? {
            val m = FloatArray(3); var sum = 0f
            for (i in lab.indices) if (group[i] < 0 && of(i)) { val k = 1f + 2f * edge[i]; sum += k; for (c in 0..2) m[c] += lab[i][c] * k }
            return m.takeIf { sum > 0f }?.also { for (c in 0..2) m[c] /= sum }
        }
        var at = mean { cell(lab[it]) == top }!!
        repeat(4) { at = mean { i -> far(lab[i], at) < REACH * 0.7f } ?: at }
        return at
    }

    /** How much a colour is a backdrop's: strong ones more, skin, near black and near white less (alone on a cover they still win). */
    private fun looks(p: FloatArray): Float {
        val c = hypot(p[1], p[2]); val hue = atan2(p[2], p[1]) * 57.29578f
        val skin = if (p[0] > 0.4f) step(minOf(hue - 25f, 80f - hue), 0f, 8f) * step(minOf(c - 0.03f, 0.135f - c), 0f, 0.02f) else 0f
        return (0.45f + 0.75f * step(c, 0.02f, 0.14f)) * (1f - 0.6f * skin) * (0.35f + 0.65f * step(p[0], 0.12f, 0.30f)) * (1f - 0.5f * step(p[0], 0.86f, 0.95f) * (1f - step(c, 0.03f, 0.1f)))
    }

    /** The colour the group [of] is known by: past its mean toward its most colourful part, for clouds, glare and shade wash a wall out; an even one is just that colour, a next to grey one its mean. */
    private fun typical(of: List<FloatArray>): Int {
        fun chroma(p: FloatArray) = sqrt(p[1] * p[1] + p[2] * p[2])
        fun mean(l: List<FloatArray>) = FloatArray(3).also { m -> for (p in l) for (c in 0..2) m[c] += p[c] / l.size }
        val by = FloatArray(of.size) { chroma(of[it]) }.also { it.sort() }
        val rich = by[(by.size * 0.8f).toInt()]..by[(by.size * 0.97f).toInt()]
        val a = mean(of); val b = mean(of.filter { chroma(it) in rich })
        val c = hypot(b[1], b[2]); val more = (c - hypot(a[1], a[2])).coerceIn(0f, 0.03f) // what glare and shade take from it
        val k = step(c / b[0].coerceAtLeast(0.01f), 0.035f, 0.06f); val s = 1f + 0.5f * more / c.coerceAtLeast(0.01f)
        return Mesh.rgb(a[0] + (maxOf(b[0] - a[0], 0f) + more) * k, a[1] + (b[1] * s - a[1]) * k, a[2] + (b[2] * s - a[2]) * k)
    }

    /** [px] ([w] × [h]) as [a] × [b], each pixel the average of those it covers. */
    private fun shrink(px: IntArray, w: Int, h: Int, a: Int, b: Int) = IntArray(a * b) { i ->
        val x = i % a; val y = i / a
        val x0 = x * w / a; val x1 = maxOf(x0 + 1, (x + 1) * w / a); val y0 = y * h / b; val y1 = maxOf(y0 + 1, (y + 1) * h / b)
        HazeMath.average(IntArray((x1 - x0) * (y1 - y0)) { px[(y0 + it / (x1 - x0)) * w + x0 + it % (x1 - x0)] })
    }

    internal fun step(x: Float, from: Float, to: Float): Float = ((x - from) / (to - from)).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }

    private const val SIZE = 48 // the copy everything is picked from
    private const val GROUPS = 7
    private const val REACH = 0.11f // OKLab: within it, one colour
    private const val HUES = 1.2f

    /** A cover's main colour: the hue its album page wears (its [foot]'s, as [Accent2.field]); null: that page is grey. */
    private fun main(foot: Int): Int? = Accent2.field(foot, dark = true).toArgb().takeIf { Accent2.ofTint(it, dark = true) != null }?.let { Color.hsl(Accent2.hue(it), 0.6f, 0.7f).toArgb() }

    /** [own]: the cover's colours, its main one first (its album page's; a grey page: the heaviest), then up to two more clearly different hues that take a fair part of it; empty: it has none. [accent]: its liveliest colour well away from the first, however small (a yellow title, a red scarf); null: one hue is all there is. */
    data class Hues(val own: List<Color>, val accent: Color? = null)

    /** The [Hues] of [pixels], whose backdrop is [foot]. Plain maths, so it's tested. */
    fun hues(pixels: IntArray, foot: Int): Hues {
        val fair = groups(pixels) { s, v -> (s * s * v).takeIf { it >= 0.02 } ?: 0.0 } // colourful and bright counts; greys and darks hardly
        val out = listOfNotNull(main(foot)).toMutableList()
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
}

/** WCAG contrast ratio of [a] on [b] (both opaque). */
fun contrast(a: Color, b: Color): Float {
    val la = a.luminance() + 0.05f; val lb = b.luminance() + 0.05f
    return maxOf(la, lb) / minOf(la, lb)
}

