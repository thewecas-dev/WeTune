package com.wetune.ui2.kit

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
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
import kotlin.math.pow
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Now Playing's Full width: the cover and everything under it as ONE surface (2026-12-17, the user: "a seamless transition from the
 * cover to the background", with nothing cropped off the cover). Below its last row each column's colour runs straight on, spreading sideways as its blur
 * grows from nothing; and one ramp takes the two together into the colour of the cover's own page (2026-12-29, the user: "like the artist page and the
 * album"), over Colour flow into its fields, over Midnight into a deep tone of its hue, only as deep as the text needs: it starts well up the cover and crosses the edge on
 * its way. Far below the edge the surface dissolves into the chosen background. Lengths are in cover widths. Pure, so it's tested.
 */
object CoverTail {
    const val PX = 288 // the picture's width, stretched over the cover's
    const val SMALL = 96 // and one made at once ([RoomFoot.quick]), or a Canvas's
    const val EXT = 0.5f // how far it runs on
    const val EXT_BLACK = 0.41f // and over Midnight
    const val EXT_OWN = 0.3f // over every other: sooner, so it shows behind the controls
    const val FROM = 0.76f // the ramp starts this far down what shows of the cover
    const val DEEP = 0.12f // and is at its deepest this far under its edge
    const val TEXT = 0.008f // the text may start this far under the edge (the letters, about 6 dp): it reads from here on
    const val INK = 0.06f // the middle of its first row: coloured text is judged here; on the edge's last light it would go pale
    const val CANVAS_BLEND = 0.34f // a Canvas's foot goes over this much into its blurred copy, which lags a second or two behind it: no line to see wherever the two differ
    private const val HOLD = 0.02f // the dissolve into the background starts under the edge, never at it
    private const val BLUR = 1.6f // the blur, as a share of how far under the edge…
    private const val SOFT = 0.035f // …once well past this

    /** [px] ([w] wide, stretched over the cover's width, [rows] tall): [over] rows lie on the cover's foot (the ramp alone, in [deep]), the rest from its end down; [deep]: how far the ramp goes. */
    class Foot(val px: IntArray, val w: Int, val rows: Int, val over: Int, val deep: Float = 0f)

    /** The ramp at [d] under the edge (negative: over the cover), [top] of the cover over it, [under] where it ends: 0 … 1, flat at both ends. */
    fun ramp(d: Float, top: Float, under: Float = DEEP): Float = smoother((d + top) / (top + under))

    /**
     * The surface under cover [src] ([w] wide, [h] rows showing), over [len]. [field]: the page's colour the ramp
     * goes to; null (Midnight): a [deep] one of the cover's. [flow]: Colour flow's
     * fields instead, where they start ([Mesh.flowing]), column by column, very soft, so it runs straight into them.
     */
    fun room(src: IntArray, w: Int, h: Int, len: Float = EXT, field: Color? = null, flow: IntArray? = null): Foot {
        val ext = (len * w).roundToInt()
        val top = (1f - FROM) * h / w
        val over = (top * w).roundToInt()
        val radii = generateSequence(1) { it * 2 }.takeWhile { it <= w * 0.12f }.toList()
        val pad = radii.last() * 2
        // the cover's foot and, from its edge down, its last row carried on: a reflection brought shapes back as stains (2026-12-17, the user)
        val busy = detail(src, w, h)
        val calm = 1f - CALM / busy.coerceAtLeast(CALM)
        val blend = maxOf(if (fine(src, w, h) > FINE) FINE_BLEND else 0f, BUSY_BLEND * calm) // a busy one softens over its last stretch: it never ends in a line, so it needn't be darkened to hide one
        val up = over.coerceAtMost((blend * w).roundToInt()) + pad
        val n = up + ext + pad
        val strip = IntArray(w * n) { i -> val y = i / w - up; src[(h + y).coerceIn(0, h - 1) * w + i % w] }
        val levels = listOf(strip) + radii.map { HazeMath.blur(strip, w, n, it) }
        val sigmas = listOf(0f) + radii.map { sqrt(it * (it + 1f)) }

        val c = FloatArray(w * (up - pad + ext) * 3) // the content, without the light: [up - pad] rows over the edge, then [ext]
        val first = -(up - pad)
        for (y in first until ext) {
            val d = (y + 0.5f) / w
            val s = blur(d + blend) * w // it runs on through the edge
            val a = (sigmas.indexOfLast { it <= s }).coerceIn(0, sigmas.size - 2)
            val t = ((s - sigmas[a]) / (sigmas[a + 1] - sigmas[a])).coerceIn(0f, 1f)
            // the colour alone runs on, never how it was changing: where lettering ended just above the edge that made a dark box of its columns (2026-12-27, the user)
            for (x in 0 until w) {
                val i = (y + up) * w + x; val o = ((y - first) * w + x) * 3
                for (k in 0..2) {
                    val sh = 16 - 8 * k
                    val v0 = levels[a][i] shr sh and 0xFF; val v1 = levels[a + 1][i] shr sh and 0xFF
                    c[o + k] = v0 + (v1 - v0) * t
                }
            }
        }
        // under the edge it never gets lighter again, whatever the blur brings
        var low = Float.MAX_VALUE
        for (y in 0 until ext) {
            val row = (y - first) * w * 3
            var m = 0f
            for (o in row until row + w * 3) m += c[o]
            if (m > low) { val k = low / m; for (o in row until row + w * 3) c[o] *= k } else low = m
        }
        val one = field?.toArgb() ?: deep(src, w, h)
        val fields = flow?.let { Mesh.blobs(it) }
        val tones = IntArray(w) { x -> (if (fields != null) Mesh.pixel(flow, fields, (0.5f + (x / w.toFloat() - 0.5f) * FLOW_WIDE) * FLOW_ROOM, FLOW_AT, FLOW_ROOM, 1f) else one) and 0xFFFFFF }
        val near = if (fields != null) w / 24 else 0 // the columns' tones run into each other, between two levels too
        val deep = FloatArray(w * 3) { i -> var v = 0; for (x in i / 3 - near..i / 3 + near) v += tones[x.coerceIn(0, w - 1)] shr (16 - 8 * (i % 3)) and 0xFF; v / (2f * near + 1f) }
        val dark = (0 until w).maxOf { lum(deep[it * 3], deep[it * 3 + 1], deep[it * 3 + 2]) }
        val all = flow != null || field != null // the ramp goes there wholly
        val light = if (all) maxOf(LIGHT, dark) else LIGHT // a page can be lighter than that itself: the room's ink is, too ([com.wetune.ui2.np.NpLook.inks])
        val last = DEEP * (1f - 0.5f * calm) // a busy cover is nearer its deepest as it ends
        // the page's colour wholly, a pale cover sooner, so nothing is left for the text to darken in a line; over Midnight only as deep as the text needs
        val under = if (!all) last else generateSequence(last) { it * 0.8f }.first { it < TEXT || depth(c, dark, w, first, ext, top, it, light) <= 1.02f }
        val end = if (all) 1f else depth(c, dark, w, first, ext, top, under, light).coerceAtMost(1f)
        val px = IntArray(w * (over + ext))
        for (y in -over until ext) {
            val d = (y + 0.5f) / w
            val q = end * ramp(d, top, under) // how much of [deep]
            val g = 1f - q
            val own = smoother(d / TEXT) // a spot brighter than its row comes down to it by itself, by the text
            for (x in 0 until w) {
                val i = (y + over) * w + x
                val grain = grain(i)
                if (y < first) { px[i] = (byte(q * 255f + grain) shl 24) or tones[x]; continue }
                val dr = deep[x * 3]; val dg = deep[x * 3 + 1]; val db = deep[x * 3 + 2]
                val o = ((y - first) * w + x) * 3
                var r = c[o] * g + dr * q; var gr = c[o + 1] * g + dg * q; var b = c[o + 2] * g + db * q
                if (y >= 0) {
                    val l = lum(r, gr, b)
                    if (l > light) { val k = 1f - (1f - (light / l).pow(1f / 2.4f)) * own; r *= k; gr *= k; b *= k }
                    val a = 1f - smoother((d - HOLD) / (len - HOLD))
                    px[i] = (byte(a * 255f + grain) shl 24) or (byte(r + grain) shl 16) or (byte(gr + grain) shl 8) or byte(b + grain)
                } else { // the blurred copy coming in over the moving picture, the ramp on both
                    val m = smoother(1f + d / blend)
                    val a = 1f - (1f - m) * g
                    fun ch(v: Float, d: Float) = if (a > 0f) byte((v * m + d * q * (1f - m)) / a + grain) else 0
                    px[i] = (byte(a * 255f + grain) shl 24) or (ch(r, dr) shl 16) or (ch(gr, dg) shl 8) or ch(b, db)
                }
            }
        }
        return Foot(px, w, over + ext, over, end)
    }

    /**
     * Under a playing Canvas in Full width, the Canvas itself (2026-12-30, the user: "i want more of the canvas to be visible there"): the video [src] ([sw] × [sh], all of
     * it, [across] times the room's width) runs on [below] under the frame's edge, darkened just as far as each place of it needs, [SEEN_LIGHT] of its light left at most.
     * [SEEN_SHARE] of the sharp video shows through its own blurred copy; where the video ends the copy turns back up it, over [len], and nothing shows through. In room widths.
     */
    fun through(src: IntArray, sw: Int, sh: Int, across: Float, below: Float, len: Float): Foot {
        val w = SMALL; val over = (CANVAS_BLEND * w).roundToInt(); val ext = (len * w).roundToInt()
        val pad = SEEN_BLUR.last() * 2; val up = over + pad; val n = up + ext + pad
        val k = sw / (w * across)
        val strip = IntArray(w * n) { i ->
            val y = (sh - (below * w - (i / w - up) - 0.5f) * k).let { if (it > sh) 2 * sh - it else it }.toInt().coerceIn(0, sh - 1)
            src[y * sw + (sw / 2f + (i % w + 0.5f - w / 2f) * k).toInt().coerceIn(0, sw - 1)]
        }
        val soft = SEEN_BLUR.map { HazeMath.blur(strip, w, n, it) }
        // the lightest thing near each place, or a small light in the dark stayed too bright
        val peaks = IntArray(w * n) { i -> var best = strip[i]; var most = -1f
            for (y in maxOf(0, i / w - 2)..minOf(n - 1, i / w + 2)) for (x in maxOf(0, i % w - 2)..minOf(w - 1, i % w + 2)) strip[y * w + x].let { p -> val l = lum((p shr 16 and 0xFF).toFloat(), (p shr 8 and 0xFF).toFloat(), (p and 0xFF).toFloat()); if (l > most) { most = l; best = p } }
            best }.let { HazeMath.blur(it, w, n, 3) }
        val most = grey(SEEN_MOST).luminance() * 0.96f
        val px = IntArray(w * (over + ext)) { i ->
            val y = i / w - over; val d = (y + 0.5f) / w; val j = (y + up) * w + i % w
            val m = smoother(1f + d / CANVAS_BLEND) // 1 from the edge on
            val q = smoother(d / 0.45f)
            fun ch(s: Int): Float { val p = soft[0][j] shr s and 0xFF; return p + ((soft[1][j] shr s and 0xFF) - p) * q }
            val p = peaks[j]
            val dim = 1f - (1f - minOf(SEEN_LIGHT, down((p shr 16 and 0xFF).toFloat(), (p shr 8 and 0xFF).toFloat(), (p and 0xFF).toFloat(), most))) * m
            val sharp = 1f - (1f - SEEN_SHARE * smoother((below - d) / 0.15f)) * m
            val a = 1f - dim * sharp; val c = if (a > 0f) dim * (1f - sharp) / a else 0f
            val r = ch(16); val g = ch(8); val b = ch(0); val grey = luma(r, g, b); val grain = grain(i)
            fun out(v: Float) = byte((grey + (v - grey) * SEEN_COLOUR) * c + grain)
            (byte(a * 255f + grain) shl 24) or (out(r) shl 16) or (out(g) shl 8) or out(b)
        }
        return Foot(px, w, over + ext, over)
    }
    private val SEEN_BLUR = intArrayOf(2, 5)
    private const val SEEN_COLOUR = 0.85f
    private const val SEEN_SHARE = 0.5f
    /** The one number for how dark a Canvas is under the controls (2026-12-30, the user's pick): how much of its light stays there. */
    private const val SEEN_LIGHT = 0.42f
    private const val SEEN_MOST = SEEN_LIGHT * 0.55f // and its blurred copy is never lighter than this grey: just under the limit every page has
    /** The lightest a Canvas gets under the controls at any moment, also just after a cut from black to white the copy hasn't followed yet: what the inks over it are judged on. */
    val SEEN_LIGHTEST: Color = grey((1f - SEEN_SHARE) * SEEN_MOST + SEEN_SHARE * SEEN_LIGHT + 0.004f)
    private fun grey(v: Float) = Color(v, v, v)

    /** How much darker and calmer than the brightest a page may be a Canvas's even ground is (2026-12-30, the user: "feels too much color"): 0 as light as that limit, 1 black. */
    private const val CANVAS_CALM = 0.2f
    private const val DIM = 1f - CANVAS_CALM
    private const val COLOUR = 0.85f - CANVAS_CALM / 2 // the share of its colourfulness that stays

    /** A grey as light as a Canvas's even ground ever gets, whatever the video: what the inks over it are judged on, so none of them changes while it drifts. [PAGE_LIGHTEST], and then [DIM]. */
    val CANVAS_LIGHTEST = (PAGE_LIGHTEST * DIM / 255f).let { Color(it, it, it) }
    private const val PAGE_LIGHTEST = 0x3E // the lowest limit any page has, a white one's: OKLCH lightness .36
    private val FLOW_LIGHT = Color(PAGE_LIGHTEST, PAGE_LIGHTEST, PAGE_LIGHTEST).luminance() * 0.96f // the grain and the rounding stay under it too
    /** A page's colour as it lies under a Canvas: under the ceiling, darker by [DIM], with [COLOUR] of its colourfulness. Black stays black. */
    fun calm(c: Color): Color {
        val k = down(c.red * 255f, c.green * 255f, c.blue * 255f) * DIM; val grey = luma(c.red, c.green, c.blue)
        fun ch(v: Float) = (grey + (v - grey) * COLOUR) * k
        return Color(ch(c.red), ch(c.green), ch(c.blue))
    }
    private fun luma(r: Float, g: Float, b: Float) = 0.2126f * r + 0.7152f * g + 0.0722f * b
    /** What brings a colour (0…255 channels) down to the luminance [most]: 1 for one that isn't over it. */
    private fun down(r: Float, g: Float, b: Float, most: Float = FLOW_LIGHT): Float { var k = 1f; repeat(4) { val l = lum(r * k, g * k, b * k); if (l > most) k *= (most / l).pow(1f / 2.4f) }; return k } // the curve isn't a plain power: closer each time

    /** The blur's sigma [d] along. */
    private fun blur(d: Float) = if (d <= 0f) 0f else BLUR * d * d / (d + SOFT)

    /** The tone the ramp goes to: the hue of the cover's lower part (a white or grey foot borrows the rest's), deep and rich, never neon. */
    private fun deep(src: IntArray, w: Int, h: Int): Int {
        fun mean(from: Int): Pair<Float, Float> {
            var a = 0f; var b = 0f; var n = 0
            for (y in from until h step 3) for (x in 0 until w step 3) Mesh.lab(src[y * w + x]).let { a += it[1]; b += it[2]; n++ }
            return a / n to b / n
        }
        val (fa, fb) = mean((h * FROM).toInt()); val (wa, wb) = mean(0)
        val rich = maxOf(hypot(fa, fb), hypot(wa, wb)) * 1.2f
        return Mesh.lch(DEEP_L, minOf(rich, DEEP_C), atan2(fb + wb / 2, fa + wa / 2))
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

    /** How far into the deep tone ([dark]: its luminance) this cover goes where the ramp ends: no further than the text under it needs (0: it's dark already; over 1: not reachable on this ramp). */
    private fun depth(c: FloatArray, dark: Float, w: Int, first: Int, ext: Int, top: Float, under: Float, light: Float): Float {
        // from the edge on, or a pale cover came down in a line there; each row's brighter part, not its one brightest spot: that comes down by itself
        val rows = (0 until minOf(ext, (TEXT_END * w).toInt())).map { y ->
            val ls = FloatArray(w) { x -> val o = ((y - first) * w + x) * 3; lum(c[o], c[o + 1], c[o + 2]) }.also { it.sort() }
            ls[(w * 0.9f).toInt()] to ramp((y + 0.5f) / w, top, under)
        }
        val low = enc(dark); val most = enc(light)
        return rows.maxOfOrNull { (l, r) -> if (l <= light) 0f else (enc(l) - most) / (enc(l) - low) / r } ?: 0f
    }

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
    private const val FLOW_WIDE = 1.35f // a portrait room is narrower than the cover it shows
    private const val FLOW_ROOM = 0.45f // its shape…
    private const val FLOW_AT = 0.7f // …and how far down the surface ends
    private const val CONTRAST = 4.75f // over 4.5: the grain, and what a colour differs from a grey
    private const val TEXT_END = 0.2f
    private const val DEEP_L = 0.16f
    private const val DEEP_C = 0.09f
    private const val FINE = 1.5f // under it: a smooth picture's own rounding
    private const val FINE_BLEND = 0.09f // how much of a textured cover's foot softens
    private const val CALM = 4f // the detail that may be left sharp where the cover ends
    private const val BUSY_BLEND = 0.10f // how much of a busy cover's foot softens at most
    private fun enc(l: Float) = l.pow(1f / 2.4f)

    /** Half a level of noise either way, the same each time: the long dark ramps never band. */
    private fun grain(i: Int): Float { var h = i * -0x61c88647; h = h xor (h ushr 15); h *= -0x7a143589; h = h xor (h ushr 13); return (h and 0xFFFF) / 65536f - 0.5f }
    private fun byte(v: Float) = (v + 0.5f).toInt().coerceIn(0, 255)
    private fun smoother(t: Float) = t.coerceIn(0f, 1f).let { it * it * it * (it * (it * 6f - 15f) + 10f) }
}

/** A drawn [CoverTail.Foot]: [ramp] lies on the cover, [image] under it (two pictures: one would run into the other across the edge as it's stretched); [tone]: its lightest colour behind the first row of text; [of]: what it's under; [lights]: each row's lightest pixel under the edge; [field]: what lies under a Canvas's; [across], [below]: where its video lies ([com.wetune.ui2.np.CanvasShape]). */
class FootArt(val ramp: ImageBitmap, val image: ImageBitmap, val tone: Color, val of: String, private val lights: IntArray = IntArray(0), val field: Color = Color.Black, val across: Float = 1f, val below: Float = 0f) {
    /** The lightest there is [d] under the edge, over the background's [under]. */
    fun over(under: Color, d: Float): Color = lights.getOrNull((d * image.width).toInt())?.let { Color(it).compositeOver(under) } ?: under
}

/** How the room's foot is made: [rows] of the square cover show, from its top (a short room crops its foot as well); [black]: over Midnight; [flow]: into Colour flow's fields; [melt]: Midnight's light over Melt's ground, ending sooner; else into the page's colour ([Haze.field]); [tall]: the frame's height in its widths where the resting cover is drawn for it ([TallCover]), 0: nowhere. */
class RoomFoot(share: Float, private val black: Boolean, internal val tall: Float = 0f, private val flow: Boolean = false, private val melt: Boolean = false) {
    internal val rows = (CoverTail.PX * share).roundToInt().coerceIn(MIN_ROWS, CoverTail.PX)
    internal val len = if (black) CoverTail.EXT_BLACK else CoverTail.EXT_OWN // over a colour that sinks, too
    /** What tells two apart, in every place one is kept: the row count and the way it melts. */
    internal val id = "room$rows|$black|$tall|$flow|$melt"
    /** The plain cover's: where the resting one has its own ([tall]), that one lies only over the open pages, whose ground is the page's one colour whatever is chosen (over Midnight black). */
    internal val open: RoomFoot = if ((flow || melt) && tall > 0f) RoomFoot(share, black) else this
    private fun key(of: String, shape: String = "") = "$of|$shape|$id"
    private fun rowsAt(w: Int) = (w * rows / CoverTail.PX.toFloat()).roundToInt().coerceAtLeast(2)

    /** [art]'s, once made ([load]); never another song's. */
    fun ready(art: String?): FootArt? = art?.let { feet[key(it)] }
    /** The same under its [TallCover]: with [url], Apple's picture. */
    internal fun readyTall(art: String, look: TallLook): FootArt? = feet[key(art, shape(look))]
    internal suspend fun loadTall(ctx: Context, art: String, look: TallLook, rows: CalmRows.Rows?): FootArt? = foot(art, key(art, shape(look))) {
        smallArt(ctx, if (look.url != null) TallArt.big(ctx, look.url, tall) else art, CoverTail.PX * 2, once = true)?.let { whole(TallArt.framed(it, rows, CoverTail.PX, look.mid, tall), loadHaze(ctx, art)) }
    }
    private fun shape(look: TallLook) = (look.url ?: TALL) + look.mid

    internal suspend fun load(ctx: Context, art: String): FootArt? = foot(art, key(art)) { coverPx(ctx, art, once = true)?.let { whole(it, loadHaze(ctx, art)) } }
        // the picture failed: wait for it out here, or every other song's tail would wait with it
        ?: withContext(com.wetune.ui.CoverTone.work(Dispatchers.Default)) { runCatching { coverPx(ctx, art) }.getOrNull() }?.let { px -> foot(art, key(art)) { whole(px, loadHaze(ctx, art)) } }
    private fun whole(px: IntArray, haze: Haze?) = CoverTail.room(px, CoverTail.PX, rows, len, field = field(haze), flow = flow(haze))
    private fun flow(haze: Haze?) = haze?.flow?.takeIf { flow && it.size == 4 }
    private fun field(haze: Haze?) = haze?.field?.takeUnless { black || melt }

    /** From [cover] (readable) as it was just loaded, when its own isn't made yet: the same surface, softer; a few ms, so it comes with the picture ([CoverPages]). */
    internal suspend fun quick(art: String, cover: Bitmap, haze: Haze, px: (Int) -> IntArray = { square(cover, it) }): FootArt = withContext(com.wetune.ui.CoverTone.work(Dispatchers.Default)) {
        drawn(CoverTail.room(px(CoverTail.SMALL), CoverTail.SMALL, rowsAt(CoverTail.SMALL), len, field = field(haze), flow = flow(haze)), art)
    }

    override fun equals(other: Any?) = other is RoomFoot && other.id == id
    override fun hashCode() = id.hashCode()

    private companion object { const val MIN_ROWS = 24; const val TALL = "tall" }
}

/** Under a playing Canvas: itself, darker ([CoverTail.through]); outside Full width nothing but its [field]. */
internal fun canvasFoot(px: IntArray, shape: com.wetune.ui2.np.CanvasShape, field: Color): FootArt =
    if (!shape.foot) FootArt(noFoot, noFoot, Color.Black, "canvas", field = field)
    else drawn(CoverTail.through(px, shape.w, shape.h, shape.across, shape.below, shape.len), "canvas", field, shape.across, shape.below)
private val noFoot by lazy { ImageBitmap(1, 1) }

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

private fun drawn(f: CoverTail.Foot, of: String, field: Color = Color.Black, across: Float = 1f, below: Float = 0f): FootArt {
    val text = (f.over + (CoverTail.INK * f.w).toInt()) * f.w
    val tone = Color((text until text + f.w).maxBy { Color(f.px[it]).luminance() }.let { f.px[it] }).copy(alpha = 1f)
    fun rows(from: Int, n: Int) = Bitmap.createBitmap(f.px, from * f.w, f.w, f.w, n, Bitmap.Config.ARGB_8888).asImageBitmap()
    return FootArt(rows(0, f.over), rows(f.over, f.rows - f.over), tone, of, field = field, across = across, below = below, lights = IntArray(f.rows - f.over) { y ->
        var best = 0; var most = -1
        for (i in (f.over + y) * f.w until (f.over + y + 1) * f.w) { val p = f.px[i]; val l = (p shr 16 and 0xFF) * 3 + (p shr 8 and 0xFF) * 6 + (p and 0xFF); if (l > most) { most = l; best = p } }
        best
    })
}

private val feet = LruCache<String, FootArt>(16) // ~350 KB each
private val building = Mutex() // the room and the flying cover ask for the same one

/** Draws [foot] on and under a cover [width] px wide from [left] that ends at [seam]. */
fun DrawScope.drawFoot(foot: FootArt, alpha: Float, left: Float, width: Float, seam: Float, blend: BlendMode = BlendMode.SrcOver, lap: Float = 0f) {
    val x = left.roundToInt(); val w = ceil(left + width).toInt() - x
    val y = seam.roundToInt()
    val px = width / foot.image.width
    val from = (seam - foot.ramp.height * px).roundToInt()
    drawImage(foot.ramp, dstOffset = IntOffset(x, from), dstSize = IntSize(w, y - from), alpha = alpha, blendMode = blend)
    // [lap] (the moving cover): its first row carried up over the ramp's last px and one into the image. Moved by a fraction of a pixel, the ramp's foot and
    // the image's top are half-covered pixels on one row, and drawn one over the other the picture showed through: a thin line flashing (2026-12-24, the user)
    if (lap > 0f && blend == BlendMode.SrcOver) ceil(lap).toInt().let { n -> drawImage(foot.image, IntOffset.Zero, IntSize(foot.image.width, 1), IntOffset(x, y - n), IntSize(w, n + 1), alpha, blendMode = blend) } // added up (Plus), they meet exactly
    drawImage(foot.image, dstOffset = IntOffset(x, y), dstSize = IntSize(w, (foot.image.height * px).roundToInt()), alpha = alpha, blendMode = blend)
}

/** Surfaces known for a whole video ([com.wetune.ui2.np.CanvasLine]): what shows [at] a place in it, and whether two places are near each other. */
internal interface FootLine {
    fun show(at: Float): List<Pair<FootArt, Float>>
    fun near(a: Float, b: Float): Boolean
}

/** The playing Canvas's surface ([canvasFoot]), each fading into the next; or, once they are known, those of the video's own place ([follow]). */
internal class CanvasFoot(first: FootArt?) {
    var tail by mutableStateOf(first); private set
    private var line by mutableStateOf<FootLine?>(null)
    private var at by mutableFloatStateOf(0f)
    private var from: List<Pair<FootArt, Float>> = emptyList() // what showed as the fade began, itself perhaps on its way
    private var p by mutableFloatStateOf(1f)
    /** How much of it there is: it comes in softly under a video that shows already (one that began black). */
    var seen by mutableFloatStateOf(1f); private set

    val following: Boolean get() = line != null
    /** Nothing of a fade is left to do: one broken off by a pause goes on, also where the video itself stands still. */
    val done: Boolean get() = p >= 1f && seen >= 1f

    /** Fades to [next] and returns once it's there: it starts from what shows, so nothing ever jumps. */
    suspend fun show(next: FootArt, soft: Boolean = false) {
        if (tail == null) { if (soft) seen = 0f } else leave()
        line = null; tail = next
        finish()
    }
    /** From now on what [line] has at each place the video comes to ([move]); it fades in ([finish]) unless it's there already. */
    fun follow(line: FootLine, at: Float) {
        if (this.line !== line || !line.near(this.at, at)) leave()
        this.line = line; move(at)
    }
    fun move(at: Float) { this.at = (at * FINE).roundToInt() / FINE } // not drawn again for less than can be seen
    private fun leave() { from = tails(); p = 0f }
    suspend fun finish() {
        if (p < 1f) animate(p, 1f, animationSpec = tween((CANVAS_FADE_MS * (1f - p)).roundToInt(), easing = LinearEasing)) { v, _ -> p = v.coerceIn(0f, 1f) }
        if (p >= 1f) from = emptyList()
        if (seen < 1f) animate(seen, 1f, animationSpec = tween(CANVAS_FADE_MS, easing = LinearEasing)) { v, _ -> seen = v.coerceIn(0f, 1f) }
    }
    /** The even colour the surface calms into, the whole screen's; null: none yet. Read while drawing. */
    fun field(): Color? = tails().let { l -> l.singleOrNull()?.first?.field ?: if (l.isEmpty()) null else {
        fun ch(of: (Color) -> Float) = l.fold(0f) { s, (f, a) -> s + of(f.field) * a }.coerceIn(0f, 1f)
        Color(ch { it.red }, ch { it.green }, ch { it.blue })
    } }
    /** How strongly each shows; they add up to one. */
    fun tails(): List<Pair<FootArt, Float>> {
        val now = line?.show(at) ?: listOfNotNull(tail?.let { it to 1f })
        if (p >= 1f || from.isEmpty()) return now.filter { it.second > 0f }
        val all = LinkedHashMap<FootArt, Float>()
        for ((f, a) in from) all.merge(f, a * (1f - p), Float::plus)
        for ((f, a) in now) all.merge(f, a * p, Float::plus)
        return all.toList().filter { it.second > 0.0004f }
    }
    private companion object { const val FINE = 32f }
}

/** A song's surface: [feet] (how strongly each shows). In a layer of its own unless one shows [alone]: they are added up there, so none shows through another. */
internal fun DrawScope.drawFeet(feet: List<Pair<FootArt, Float>>, left: Float, width: Float, seam: Float, lap: Float = 0f, by: Float = 1f) =
    feet.forEach { (f, a) -> drawFoot(f, a * by, left, width, seam, blend(feet, by), lap) }

/** A Canvas's surfaces, [by] of them, each where it was made for over the video in [video]: the lyric line may have come or gone since, and its picture still meets the video's.
 *  Never lower than the frame's [edge] now: the other service's video has another shape, and it shone undimmed behind the title till its own surface came. */
internal fun DrawScope.drawSeen(feet: List<Pair<FootArt, Float>>, video: androidx.compose.ui.geometry.Rect, edge: Float, by: Float = 1f) =
    feet.forEach { (f, a) -> (video.width / f.across).let { w -> drawFoot(f, a * by, video.center.x - w / 2, w, minOf(video.bottom - f.below * w, edge), blend(feet, by)) } }
private fun blend(feet: List<Pair<FootArt, Float>>, by: Float) = if (by >= 1f && alone(feet.size)) BlendMode.SrcOver else BlendMode.Plus

/** Only one of [feet] shows, so it needs no layer. The layer and the drawing both ask here: added up without one, they glowed over the picture (2026-12-17, the user: it flickered). */
internal fun alone(feet: Int): Boolean = feet == 1

internal const val CANVAS_FADE_MS = 450 // one Canvas surface into the next: there just before the one after comes

internal const val COVER_FADE_MS = 200 // the image loader's own crossfade (App.kt)
