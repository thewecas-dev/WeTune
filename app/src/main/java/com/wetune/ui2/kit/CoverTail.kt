package com.wetune.ui2.kit

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.wetune.ui2.Dark2
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Now Playing's Full width: the cover and everything under it as ONE surface (2026-12-17, the user: "a seamless transition from the
 * cover to the background", with nothing cropped off the cover). Below its last row each column's colour runs straight on, spreading sideways as its blur
 * grows from nothing, its brightness going on the way it was going; and one ramp takes the two together down into a deep tone of the cover's own hue: it starts well up
 * the cover, crosses the edge on its way, and is as deep under the text as this cover needs (a dark one, hardly at all). Far below the
 * edge the surface dissolves into the chosen background. Lengths are in cover widths. Pure, so it's tested.
 */
object CoverTail {
    const val PX = 288 // the picture's width, stretched over the cover's
    const val SMALL = 96 // and one made at once ([RoomFoot.quick]), or a Canvas's frame
    const val EXT = 0.5f // how far it runs on
    const val EXT_BLACK = 0.42f // and over Midnight
    const val FROM = 0.68f // the ramp starts this far down what shows of the cover
    const val DEEP = 0.12f // and is at its deepest this far under its edge
    const val TEXT = 0.02f // the text may start this far under the edge (the letters, about 15 dp): it reads from here on
    const val INK = 0.06f // the middle of its first row: coloured text is judged here; on the edge's last light it would go pale
    const val CANVAS_BLEND = 0.2f // a Canvas: its last fifth fades into the blurred copy, which lags a second behind it
    const val CANVAS_NEW = 0.4f // how much of its newest frame goes into the copy: with [CANVAS_FADE_MS], about a second behind
    private const val HOLD = 0.02f // the dissolve into the background starts under the edge, never at it
    private const val BLUR = 1.6f // the blur, as a share of how far under the edge…
    private const val SOFT = 0.035f // …once well past this
    private const val TREND = 0.04f // the brightness goes on as it was over this much of the foot…
    private const val SETTLE = 0.05f // …and settles over this

    /** [px] ([w] wide, stretched over the cover's width, [rows] tall): [over] rows lie on the cover's foot (the ramp alone, in [deep]), the rest from its end down; [deep]: how far the ramp goes. */
    class Foot(val px: IntArray, val w: Int, val rows: Int, val over: Int, val deep: Float = 0f)

    /** The ramp at [d] under the edge (negative: over the cover), [top] of the cover over it, [under] where it ends: 0 … 1, flat at both ends. */
    fun ramp(d: Float, top: Float, under: Float = DEEP): Float = smoother((d + top) / (top + under))

    /**
     * The surface under cover [src] ([w] wide, [h] rows showing), over [len]. [blend]: so much of the picture's own foot fades into the
     * blurred copy (a Canvas: its copy is a small frame a moment old, so there's no sharp row to meet; a cover: none, unless it's [fine]).
     * [least]: the ramp goes at least this far (a Canvas: as far as any of its frames needed, so it doesn't pump).
     */
    fun room(src: IntArray, w: Int, h: Int, len: Float = EXT, blend: Float = 0f, least: Float = 0f): Foot {
        val ext = (len * w).roundToInt()
        val top = (1f - FROM) * h / w
        val over = (top * w).roundToInt()
        val radii = generateSequence(1) { it * 2 }.takeWhile { it <= w * 0.12f }.toList()
        val pad = radii.last() * 2
        // the cover's foot and, from its edge down, its last row carried on: a reflection brought shapes back as stains (2026-12-17, the user)
        val busy = detail(src, w, h)
        val calm = 1f - CALM / busy.coerceAtLeast(CALM)
        val blend = maxOf(blend, if (fine(src, w, h) > FINE) FINE_BLEND else 0f, BUSY_BLEND * calm) // a busy one softens over its last stretch: it never ends in a line, so it needn't be darkened to hide one
        val up = over.coerceAtMost((blend * w).roundToInt()) + pad
        val n = up + ext + pad
        val strip = IntArray(w * n) { i -> val y = i / w - up; src[(h + y).coerceIn(0, h - 1) * w + i % w] }
        val levels = listOf(strip) + radii.map { HazeMath.blur(strip, w, n, it) }
        val sigmas = listOf(0f) + radii.map { sqrt(it * (it + 1f)) }
        val trend = trend(src, w, h)

        val c = FloatArray(w * (up - pad + ext) * 3) // the content, without the light: [up - pad] rows over the edge, then [ext]
        val first = -(up - pad)
        for (y in first until ext) {
            val d = (y + 0.5f) / w
            val s = blur(d + blend) * w // it runs on through the edge
            val a = (sigmas.indexOfLast { it <= s }).coerceIn(0, sigmas.size - 2)
            val t = ((s - sigmas[a]) / (sigmas[a + 1] - sigmas[a])).coerceIn(0f, 1f)
            // the trend goes on (one getting brighter, for less: it must not glow under the edge)
            val down = if (y < 0) 0f else (y + 0.5f) * exp(-d / SETTLE)
            val rise = if (y < 0) 0f else (y + 0.5f) * exp(-d * 2.5f / SETTLE)
            for (x in 0 until w) {
                val i = (y + up) * w + x; val o = ((y - first) * w + x) * 3
                for (k in 0..2) {
                    val sh = 16 - 8 * k
                    val v0 = levels[a][i] shr sh and 0xFF; val v1 = levels[a + 1][i] shr sh and 0xFF
                    val v = v0 + (v1 - v0) * t
                    c[o + k] = (v + trend[x * 3 + k].let { it * if (it > 0f) rise else down }.coerceAtLeast(-0.2f * v)).coerceIn(0f, 255f) // no hole under a steep one
                }
            }
        }
        // under the edge it never gets lighter again, whatever the trend and the blur bring
        var low = Float.MAX_VALUE
        for (y in 0 until ext) {
            val row = (y - first) * w * 3
            var m = 0f
            for (o in row until row + w * 3) m += c[o]
            if (m > low) { val k = low / m; for (o in row until row + w * 3) c[o] *= k } else low = m
        }
        val deep = deep(src, w, h)
        val under = DEEP * (1f - 0.5f * calm) // a busy cover is nearer its deepest as it ends
        val end = maxOf(depth(c, deep, w, first, ext, top, under), least) // only as deep as the text needs
        val tone = (deep[0] + 0.5f).toInt() shl 16 or ((deep[1] + 0.5f).toInt() shl 8) or (deep[2] + 0.5f).toInt()
        val px = IntArray(w * (over + ext))
        for (y in -over until ext) {
            val d = (y + 0.5f) / w
            val q = end * ramp(d, top, under) // how much of [deep]
            val g = 1f - q
            val own = smoother(d / TEXT) // a spot brighter than its row comes down to it by itself, by the text
            for (x in 0 until w) {
                val i = (y + over) * w + x
                val grain = grain(i)
                if (y < first) { px[i] = (byte(q * 255f + grain) shl 24) or tone; continue }
                val o = ((y - first) * w + x) * 3
                var r = c[o] * g + deep[0] * q; var gr = c[o + 1] * g + deep[1] * q; var b = c[o + 2] * g + deep[2] * q
                if (y >= 0) {
                    val l = lum(r, gr, b)
                    if (l > LIGHT) { val k = 1f - (1f - (LIGHT / l).pow(1f / 2.4f)) * own; r *= k; gr *= k; b *= k }
                    val a = 1f - smoother((d - HOLD) / (len - HOLD))
                    px[i] = (byte(a * 255f + grain) shl 24) or (byte(r + grain) shl 16) or (byte(gr + grain) shl 8) or byte(b + grain)
                } else { // the blurred copy coming in over the moving picture, the ramp on both
                    val m = smoother(1f + d / blend)
                    val a = 1f - (1f - m) * g
                    fun ch(v: Float, k: Int) = if (a > 0f) byte((v * m + deep[k] * q * (1f - m)) / a + grain) else 0
                    px[i] = (byte(a * 255f + grain) shl 24) or (ch(r, 0) shl 16) or (ch(gr, 1) shl 8) or ch(b, 2)
                }
            }
        }
        return Foot(px, w, over + ext, over, end)
    }

    /** The blur's sigma [d] along. */
    private fun blur(d: Float) = if (d <= 0f) 0f else BLUR * d * d / (d + SOFT)

    /** How the brightness changes a row, at the foot of each column (×3 channels), smoothed across. */
    private fun trend(src: IntArray, w: Int, h: Int): FloatArray {
        val n = (TREND * w).roundToInt().coerceIn(1, h / 2)
        val wide = (w * 0.03f).roundToInt().coerceAtLeast(1)
        val s = FloatArray(w * 3)
        for (x in 0 until w) for (k in 0..2) {
            fun mean(from: Int): Float { var v = 0f; for (y in from until from + n) v += src[y * w + x] shr (16 - 8 * k) and 0xFF; return v / n }
            s[x * 3 + k] = (mean(h - n) - mean(h - 2 * n)) / n
        }
        return FloatArray(w * 3) { i -> var v = 0f; var m = 0; for (x in (i / 3 - wide)..(i / 3 + wide)) if (x in 0 until w) { v += s[x * 3 + i % 3]; m++ }; v / m }
    }

    /** The tone the ramp goes to: the hue of the cover's lower part (a white or grey foot borrows the rest's), deep and rich, never neon. */
    private fun deep(src: IntArray, w: Int, h: Int): FloatArray {
        fun mean(from: Int): Pair<Float, Float> {
            var a = 0f; var b = 0f; var n = 0
            for (y in from until h step 3) for (x in 0 until w step 3) Mesh.lab(src[y * w + x]).let { a += it[1]; b += it[2]; n++ }
            return a / n to b / n
        }
        val (fa, fb) = mean((h * FROM).toInt()); val (wa, wb) = mean(0)
        val rich = maxOf(hypot(fa, fb), hypot(wa, wb)) * 1.2f
        val p = Mesh.lch(DEEP_L, minOf(rich, DEEP_C), atan2(fb + wb / 2, fa + wa / 2))
        return floatArrayOf((p shr 16 and 0xFF).toFloat(), (p shr 8 and 0xFF).toFloat(), (p and 0xFF).toFloat())
    }

    /** How busy the picture is at its edge: what a blur there would take away, 0…255. A busy one softens over more of its foot, or its sharpness would end in a line. */
    private fun detail(src: IntArray, w: Int, h: Int): Float {
        val k = maxOf(1, w / SMALL) // found on a small copy whatever the size, so the quick surface and the sharp one are as deep
        val sw = w / k; val sh = minOf(h / k, sw / 6)
        val low = IntArray(sw * sh) { i ->
            fun ch(s: Int): Int { var v = 0; for (y in 0 until k) for (x in 0 until k) v += src[(h - (sh - i / sw) * k + y) * w + i % sw * k + x] shr s and 0xFF; return v / (k * k) }
            (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
        }
        val soft = HazeMath.blur(low, sw, sh, 1)
        val from = sw * (sh - maxOf(1, sw / 24).coerceAtMost(sh))
        var v = 0f
        for (i in from until sw * sh) for (s in 0..16 step 8) { val e = (low[i] shr s and 0xFF) - (soft[i] shr s and 0xFF); v += e * e }
        return sqrt(v / ((sw * sh - from) * 3))
    }

    /** How grainy or finely striped the picture's foot is all along, 0…255: that texture would stop in a line where smooth colour takes over (2026-12-17, the user), so it softens first. */
    private fun fine(src: IntArray, w: Int, h: Int): Float {
        val n = minOf(h, maxOf(4, w / 12))
        val foot = src.copyOfRange((h - n) * w, h * w)
        val soft = HazeMath.blur(foot, w, n, 1)
        return foot.indices.map { abs((foot[it] shr 8 and 0xFF) - (soft[it] shr 8 and 0xFF)) }.sorted()[foot.size / 2].toFloat() // the middle one: a few sharp lines don't count
    }

    /** How far into [deep] this cover goes where the ramp ends: no further than the text under it needs (0: it's dark already). */
    private fun depth(c: FloatArray, deep: FloatArray, w: Int, first: Int, ext: Int, top: Float, under: Float): Float {
        // each row's brighter part, not its one brightest spot: that comes down by itself
        val rows = ((TEXT * w).toInt() until minOf(ext, (TEXT_END * w).toInt())).map { y ->
            val ls = FloatArray(w) { x -> val o = ((y - first) * w + x) * 3; lum(c[o], c[o + 1], c[o + 2]) }.also { it.sort() }
            ls[(w * 0.9f).toInt()] to ramp((y + 0.5f) / w, top, under)
        }
        val low = enc(lum(deep[0], deep[1], deep[2])); val most = enc(LIGHT)
        return rows.maxOfOrNull { (l, r) -> if (l <= LIGHT) 0f else (enc(l) - most) / (enc(l) - low) / r }?.coerceIn(0f, 1f) ?: 0f
    }

    /** A Canvas frame [src] ([sw] × [h]) as the middle of a picture [w] wide, its sides carried on: it fills the room's frame, not the square. */
    fun widen(src: IntArray, sw: Int, h: Int, w: Int): IntArray = IntArray(w * h) { i -> src[(i / w) * sw + (i % w - (w - sw) / 2).coerceIn(0, sw - 1)] }

    /** [a] and [b] mixed, [t] of the way to [b]. */
    fun mix(a: Int, b: Int, t: Float): Int {
        fun ch(s: Int) = ((a shr s and 0xFF) + ((b shr s and 0xFF) - (a shr s and 0xFF)) * t + 0.5f).toInt()
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /** Luminance of sRGB 0…255 channels. */
    private fun lum(r: Float, g: Float, b: Float) = 0.2126f * lin(r) + 0.7152f * lin(g) + 0.0722f * lin(b)
    private fun lin(v: Float) = LIN[(v * 4f + 0.5f).toInt().coerceIn(0, 1020)]
    private val LIN = FloatArray(1021) { val v = it / 1020f; if (v <= 0.04045f) v / 12.92f else ((v + 0.055f) / 1.055f).pow(2.4f) }

    /** The lightest ground the dimmer second line still reads on (a grey's luminance). */
    private val LIGHT: Float by lazy {
        var lo = 0f; var hi = 1f
        repeat(16) { val m = (lo + hi) / 2; if (EntryLook.inkContrast(Color(m, m, m), Dark2) >= CONTRAST) lo = m else hi = m }
        Color(lo, lo, lo).luminance()
    }
    private const val CONTRAST = 4.75f // over 4.5: the grain, and what a colour differs from a grey
    private const val TEXT_END = 0.2f
    private const val DEEP_L = 0.16f
    private const val DEEP_C = 0.09f
    private const val FINE = 1.5f // under it: a smooth picture's own rounding
    private const val FINE_BLEND = 0.09f // how much of a textured cover's foot softens
    private const val CALM = 4f // the detail that may be left sharp where the cover ends
    private const val BUSY_BLEND = 0.18f // how much of a busy cover's foot softens at most
    private fun enc(l: Float) = l.pow(1f / 2.4f)

    /** Half a level of noise either way, the same each time: the long dark ramps never band. */
    private fun grain(i: Int): Float { var h = i * -0x61c88647; h = h xor (h ushr 15); h *= -0x7a143589; h = h xor (h ushr 13); return (h and 0xFFFF) / 65536f - 0.5f }
    private fun byte(v: Float) = (v + 0.5f).toInt().coerceIn(0, 255)
    private fun smoother(t: Float) = t.coerceIn(0f, 1f).let { it * it * it * (it * (it * 6f - 15f) + 10f) }
}

/** A drawn [CoverTail.Foot]: [ramp] lies on the cover, [image] under it (two pictures: one would run into the other across the edge as it's stretched); [tone]: its lightest colour behind the first row of text; [of]: what it's under; [lights]: each row's lightest pixel under the edge. */
class FootArt(val ramp: ImageBitmap, val image: ImageBitmap, val tone: Color, val of: String, private val lights: IntArray = IntArray(0), val deep: Float = 0f) {
    /** The lightest there is [d] under the edge, over the background's [under]. */
    fun over(under: Color, d: Float): Color = lights.getOrNull((d * image.width).toInt())?.let { Color(it).compositeOver(under) } ?: under
}

/** How the room's foot is made: [rows] of the square cover show, from its top (a short room crops its foot as well); [black]: over Midnight. */
class RoomFoot(share: Float, black: Boolean) {
    internal val rows = (CoverTail.PX * share).roundToInt().coerceIn(MIN_ROWS, CoverTail.PX)
    internal val len = if (black) CoverTail.EXT_BLACK else CoverTail.EXT
    private fun key(of: String) = "$of|room$rows$len"
    private fun rowsAt(w: Int) = (w * rows / CoverTail.PX.toFloat()).roundToInt().coerceAtLeast(2)

    /** [art]'s, once made ([load]); never another song's. */
    fun ready(art: String?): FootArt? = art?.let { feet[key(it)] }

    internal suspend fun load(ctx: Context, art: String): FootArt? = foot(art, key(art)) { coverPx(ctx, art, once = true)?.let { CoverTail.room(it, CoverTail.PX, rows, len) } }
        // the picture failed: wait for it out here, or every other song's tail would wait with it
        ?: withContext(com.wetune.ui.CoverTone.work(Dispatchers.Default)) { runCatching { coverPx(ctx, art) }.getOrNull() }?.let { px -> foot(art, key(art)) { CoverTail.room(px, CoverTail.PX, rows, len) } }

    /** Under the Canvas, from its playing [frame] (just what the room shows of it, small) eased from the [last] one, so no spark flickers, and as deep as it ever was ([least]); [across]: how much of the square the frame is, side to side. */
    internal suspend fun canvas(frame: Bitmap, last: IntArray?, across: Float, least: Float): Pair<FootArt, IntArray> = withContext(Dispatchers.Default) {
        val w = CoverTail.SMALL; val h = rowsAt(w)
        val sw = (w * across).roundToInt().coerceIn(2, w)
        val px = IntArray(sw * h).also { Bitmap.createScaledBitmap(frame, sw, h, true).getPixels(it, 0, sw, 0, 0, sw, h) }
        if (last?.size == px.size) for (i in px.indices) px[i] = CoverTail.mix(last[i], px[i], CoverTail.CANVAS_NEW)
        drawn(CoverTail.room(CoverTail.widen(px, sw, h, w), w, h, len, CoverTail.CANVAS_BLEND, least), CANVAS) to px
    }

    /** From [cover] (readable) as it was just loaded, when its own isn't made yet: the same surface, softer; a few ms, so it comes with the picture ([CoverPages]). */
    internal suspend fun quick(art: String, cover: Bitmap): FootArt = withContext(com.wetune.ui.CoverTone.work(Dispatchers.Default)) {
        drawn(CoverTail.room(square(cover, CoverTail.SMALL), CoverTail.SMALL, rowsAt(CoverTail.SMALL), len), art)
    }

    override fun equals(other: Any?) = other is RoomFoot && other.rows == rows && other.len == len
    override fun hashCode() = 31 * rows + len.hashCode()

    private companion object { const val MIN_ROWS = 24 }
}

/** A [FootArt.of] for the Canvas's. */
internal const val CANVAS = "canvas"

/** Made once per [key], off the main thread, and kept. */
private suspend fun foot(of: String, key: String, make: suspend () -> CoverTail.Foot?): FootArt? = feet[key] ?: withContext(com.wetune.ui.CoverTone.work(Dispatchers.Default)) {
    building.withLock {
        feet[key] ?: try { make()?.let { drawn(it, of) }?.also { feet.put(key, it) } } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
    }
}

/** [art]'s middle square, as the room shows it, at [CoverTail.PX]. */
private suspend fun coverPx(ctx: Context, art: String, once: Boolean = false): IntArray? = smallArt(ctx, art, CoverTail.PX * 2, once)?.let { square(it, CoverTail.PX) }

/** [b]'s middle square, [w] px across. */
private fun square(b: Bitmap, w: Int): IntArray {
    val s = minOf(b.width, b.height)
    return IntArray(w * w).also { Bitmap.createScaledBitmap(Bitmap.createBitmap(b, (b.width - s) / 2, (b.height - s) / 2, s, s), w, w, true).getPixels(it, 0, w, 0, 0, w, w) }
}

private fun drawn(f: CoverTail.Foot, of: String): FootArt {
    val text = (f.over + (CoverTail.INK * f.w).toInt()) * f.w
    val tone = Color((text until text + f.w).maxBy { Color(f.px[it]).luminance() }.let { f.px[it] }).copy(alpha = 1f)
    fun rows(from: Int, n: Int) = Bitmap.createBitmap(f.px, from * f.w, f.w, f.w, n, Bitmap.Config.ARGB_8888).asImageBitmap()
    return FootArt(rows(0, f.over), rows(f.over, f.rows - f.over), tone, of, deep = f.deep, lights = IntArray(f.rows - f.over) { y ->
        var best = 0; var most = -1
        for (i in (f.over + y) * f.w until (f.over + y + 1) * f.w) { val p = f.px[i]; val l = (p shr 16 and 0xFF) * 3 + (p shr 8 and 0xFF) * 6 + (p and 0xFF); if (l > most) { most = l; best = p } }
        best
    })
}

private val feet = LruCache<String, FootArt>(16) // ~350 KB each
private val building = Mutex() // the room and the flying cover ask for the same one

/** Draws [foot] on and under a cover [width] px wide from [left] that ends at [seam]. */
fun DrawScope.drawFoot(foot: FootArt, alpha: Float, left: Float, width: Float, seam: Float, blend: BlendMode = BlendMode.SrcOver) {
    val x = left.roundToInt(); val w = ceil(left + width).toInt() - x
    val y = seam.roundToInt()
    val px = width / foot.image.width
    val from = (seam - foot.ramp.height * px).roundToInt()
    drawImage(foot.ramp, dstOffset = IntOffset(x, from), dstSize = IntSize(w, y - from), alpha = alpha, blendMode = blend)
    drawImage(foot.image, dstOffset = IntOffset(x, y), dstSize = IntSize(w, (foot.image.height * px).roundToInt()), alpha = alpha, blendMode = blend)
}

/** The playing Canvas's surface ([RoomFoot.canvas]), each fading into the next. */
internal class CanvasFoot(first: FootArt?) {
    var tail by mutableStateOf(first); private set
    private var from: FootArt? = null
    private var p by mutableFloatStateOf(1f)

    /** Fades to [next] and returns once it's there: the one after starts from what shows, so nothing ever jumps. */
    suspend fun show(next: FootArt) {
        run()
        if (tail != null) { from = tail; p = 0f }
        tail = next
        run()
    }
    private suspend fun run() { if (p < 1f) { animate(p, 1f, animationSpec = tween((CANVAS_FADE_MS * (1f - p)).roundToInt(), easing = LinearEasing)) { v, _ -> p = v.coerceIn(0f, 1f) }; from = null } }
    /** How strongly each shows; they add up to one. */
    fun tails(): List<Pair<FootArt, Float>> = listOf(from to 1f - p, tail to p).mapNotNull { (f, a) -> f?.let { it to a } }.filter { it.second > 0f }
}

/**
 * A song's surface: [feet] (how strongly each shows), and over them the Canvas's by [by], as it shows over the cover. In a layer of its own unless
 * one shows [alone]: they are added up there, so none shows through another.
 */
internal fun DrawScope.drawFeet(feet: List<Pair<FootArt, Float>>, left: Float, width: Float, seam: Float, canvas: List<Pair<FootArt, Float>>, by: Float) {
    val c = if (canvas.isEmpty()) 0f else by
    val blend = if (alone(feet.size, canvas.size, by)) BlendMode.SrcOver else BlendMode.Plus
    if (c < 1f) feet.forEach { (f, a) -> drawFoot(f, a, left, width, seam, blend) }
    if (c > 0f) {
        if (c < 1f) drawRect(Color.Black, alpha = c, blendMode = BlendMode.DstOut)
        canvas.forEach { (f, a) -> drawFoot(f, a * c, left, width, seam, blend) }
    }
}

/** Only one of [feet] covers' and [canvas] Canvas's surfaces shows, so it needs no layer. The layer and the drawing both ask here: added up without one, they glowed over the picture (2026-12-17, the user: it flickered). */
internal fun alone(feet: Int, canvas: Int, by: Float): Boolean = if (canvas == 0 || by <= 0f) feet == 1 else by >= 1f && canvas == 1

internal const val CANVAS_FADE_MS = 500 // one Canvas surface into the next, without a pause

internal const val COVER_FADE_MS = 200 // the image loader's own crossfade (App.kt)
