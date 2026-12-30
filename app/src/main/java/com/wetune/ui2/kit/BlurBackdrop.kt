package com.wetune.ui2.kit

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.wetune.ui2.Accent2
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Now Playing's grounds, each made of the playing cover, at a brightness text reads on. Colour flow (2026-12-15) is a mesh of soft blobs drifting in the cover's own palette ([Mesh]).
 * Cover colour, and Now Playing's open Lyrics, Queue and Audio under every choice, is the page's one colour ([FieldBackdrop]); Gradient sinks from it ([Deepening]), and Melt is the cover's foot as soft lights ([MeltMath]).
 */

/**
 * A picture's backdrop: its small blurred copy, its average colour, and its
 * palette ([Mesh.palette]: dominant, vibrant, deep muted, the cover's foot).
 * [field]: the colour its album page has (the dark theme's, [Accent2.field]), Now Playing's ground with Cover colour.
 * [flow]: Colour flow's palette ([Mesh.flowing]); [hues]: the inks' colours; [art]: the picture's address.
 */
class Haze(val image: ImageBitmap, val avg: Color, val pal: IntArray = IntArray(0), val field: Color = Color.Black, val flow: IntArray = pal, val hues: com.wetune.ui.CoverTone.Hues? = null, val art: String = "")

object NpBackdropStyle {
    const val SATURATION = 1.25f // a day's shared picture ([Haze.image])
    const val SMOOTH_DP = 12 // API 31+: smooths the small copy's stretch; the CPU blur already did the work
}

/** The pure part: the CPU blur, the average and the readable tones. Tested. */
object HazeMath {
    const val PX = 128
    const val ZOOM = 1.3f // a blurred copy's as a ground: its blurred edges stay out of sight
    const val SIGMA_DP = 36f // the blur's sigma on screen (its reach ≈ 2 sigma ≈ 70 dp, the GPU pass adds a little)
    const val SCREEN_DP = 900f // a phone room's longer side, which the copy is stretched over (× ZOOM)

    /** The box radius (3 passes: sigma² = r(r + 1)) giving [sigmaDp] on a [screenDp] screen from a [px]-wide copy at [zoom]. */
    fun boxRadius(sigmaDp: Float, screenDp: Float, zoom: Float, px: Int): Int {
        val s = sigmaDp / (screenDp * zoom / px)
        return ((-1f + sqrt(1f + 4f * s * s)) / 2f).let { Math.round(it) }.coerceAtLeast(1)
    }

    val RADIUS = boxRadius(SIGMA_DP, SCREEN_DP, ZOOM, PX)
    const val CONTRAST = 4.5f
    const val ROOM_DARK = 0.28f // Colour flow: black's OKLab lightness there…
    const val ROOM_LIGHT = 0.40f // …and white's, and Melt's lights, as light as a page may be ([Accent2.field]): every hue leaves the text 4.5 : 1, and a button's lighter step on it too

    /** A 3-pass box blur of radius [r] over a [w] × [h] ARGB picture, edges clamped. */
    fun blur(px: IntArray, w: Int, h: Int, r: Int = RADIUS): IntArray {
        var a = px.copyOf()
        repeat(3) { a = pass(pass(a, w, h, r, true), w, h, r, false) }
        return a
    }

    private fun pass(src: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean): IntArray {
        val out = IntArray(src.size)
        val n = 2 * r + 1
        val len = if (horizontal) w else h
        for (line in 0 until if (horizontal) h else w) {
            fun at(i: Int): Int { val k = i.coerceIn(0, len - 1); return if (horizontal) src[line * w + k] else src[k * w + line] }
            var cr = 0; var cg = 0; var cb = 0
            for (j in -r..r) { val p = at(j); cr += p shr 16 and 0xFF; cg += p shr 8 and 0xFF; cb += p and 0xFF }
            for (i in 0 until len) { // the window slides: its cost doesn't grow with it
                out[if (horizontal) line * w + i else i * w + line] = (0xFF shl 24) or (((cr + r) / n) shl 16) or (((cg + r) / n) shl 8) or ((cb + r) / n) // rounded: cut off, six passes took ~3 levels away, and what little a black had left was a hue
                val p = at(i - r); val q = at(i + r + 1)
                cr += (q shr 16 and 0xFF) - (p shr 16 and 0xFF); cg += (q shr 8 and 0xFF) - (p shr 8 and 0xFF); cb += (q and 0xFF) - (p and 0xFF)
            }
        }
        return out
    }

    fun average(px: IntArray): Int {
        if (px.isEmpty()) return 0xFF000000.toInt()
        var r = 0L; var g = 0L; var b = 0L
        px.forEach { r += it shr 16 and 0xFF; g += it shr 8 and 0xFF; b += it and 0xFF }
        val n = px.size
        return (0xFF shl 24) or ((r / n).toInt() shl 16) or ((g / n).toInt() shl 8) or (b / n).toInt()
    }

    fun whiteContrast(c: Color): Float = 1.05f / (c.luminance() + 0.05f)

    /** How much of [argb]'s hue a person sees, 0 … 1: in a near black or a grey a few levels between its channels are noise, and brought up to a readable lightness each made a hue of its own (2026-12-29, the user: stripes under a black cover). */
    fun seen(argb: Int, all: Float = SEEN): Float {
        val r = argb shr 16 and 0xFF; val g = argb shr 8 and 0xFF; val b = argb and 0xFF
        return ((maxOf(r, g, b) - minOf(r, g, b) - NOISE) / (all - NOISE)).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
    }
    private const val NOISE = 3f // levels of 255 between the channels: a JPEG's black strays that far
    private const val SEEN = 24f

    /** As light as Colour flow or Melt ever gets, whatever the hue: what the inks over it are judged on. */
    val LIGHTEST: Color by lazy { Color(Mesh.lch(ROOM_LIGHT + 0.02f, 0f, 0f)) }

    /** [argb]'s saturation scaled by [k] (the colour matrix's luminance weights, clamped). */
    fun saturate(argb: Int, k: Float): Int {
        val r = argb shr 16 and 0xFF; val g = argb shr 8 and 0xFF; val b = argb and 0xFF
        val l = 0.213f * r + 0.715f * g + 0.072f * b
        fun ch(v: Int) = (l + (v - l) * k).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
    }
}

/**
 * Colour flow (2026-12-15): a mesh of soft radial blobs in the cover's colours, picked and clamped in OKLab / OKLCH so mixes
 * stay clean, over a diagonal of two of them with a gentle falloff. Each blob moves on its own Lissajous path ([blobs] at a time in seconds), breathing in size. Pure, so the
 * same math is tested and rendered to pictures on the JVM ([pixel]).
 */
object Mesh {
    /** A blob: centre ([x] of the width, [y] of the height), radius [r] of the longer side, colour, peak alpha. */
    class Blob(val x: Float, val y: Float, val r: Float, val argb: Int, val alpha: Float)

    /** The blob's alpha from its centre (0) to its rim (1): a soft, near-Gaussian falloff. */
    val FALLOFF = listOf(0f to 1f, 0.35f to 0.78f, 0.7f to 0.28f, 1f to 0f)
    const val DIAGONAL = 0.12f // the falloff from the top-left to the bottom-right corner
    const val AMP = 0.14f // each blob swings up to 2× this (of the screen) around its place
    const val BREATH = 0.1f // and its size ±10 %

    // x, y, r, palette slot, alpha, then its periods (s) across, down and breathing, and its phase: large fields,
    // two of them side by side where the cover leaves the room free
    private val FLOW = listOf(
        floatArrayOf(0.15f, 0.30f, 0.70f, 0f, 0.85f, 31f, 43f, 29f, 0.0f), // the third colour, behind the cover
        floatArrayOf(0.05f, 0.98f, 0.55f, 2f, 0.95f, 37f, 47f, 31f, -0.46f), // the main one, lower left; these two phases swing them evenly round their places
        floatArrayOf(1.05f, 0.74f, 0.42f, 1f, 0.95f, 29f, 41f, 26f, 1.96f), // the second, right
        floatArrayOf(0.95f, 1.12f, 0.30f, 3f, 0.80f, 43f, 37f, 34f, 3.1f), // its deep shade in the corner
    )

    /** The blobs at [t] seconds for [pal] ([flowing]). */
    fun blobs(pal: IntArray, t: Float = 0f): List<Blob> = FLOW.map { s ->
        val ph = s[8]
        fun wave(period: Float, p: Float) = sin(2f * PI.toFloat() * t / period + p) - sin(p) // 0 at t = 0
        Blob(
            s[0] + AMP * wave(s[5], ph), s[1] + AMP * wave(s[6], ph * 1.3f + 0.6f),
            s[2] * (1f + BREATH * wave(s[7], ph + 2.1f) / 2f), pal[s[3].toInt()], s[4],
        )
    }

    /** The diagonal under the blobs: from a dominant / muted mix at the top-left to the muted tone at the bottom-right. */
    fun diagonal(pal: IntArray): Pair<Int, Int> = mix(pal[0], pal[2], 0.45f) to pal[2]

    // ---- the palette ----

    /**
     * Colour flow's palette, in [blobs]' order: the cover's own [hues] ([com.wetune.ui.CoverTone]), its main one large and richer than the page's
     * behind the controls, its accent drifting through it; a one-hue cover's second is a shade beside its own, a grey one's are its [pal]'s greys.
     * All between fixed lightnesses, never too light for the text; each only as rich as it's [shown] in the cover ([px]), so a nearly colourless one stays near its greys.
     */
    fun flowing(hues: com.wetune.ui.CoverTone.Hues, pal: IntArray, px: IntArray): IntArray {
        val mean = 0.4f + 0.6f * lab(HazeMath.average(px))[0]
        fun at(argb: Int, l: Float, least: Float = FLOW_C, turn: Float = 0f) = lab(argb).let { (_, a, b) ->
            val s = if (least == 0f) 0f else shown(px, a, b) // a dark cover's greys are darker
            lch(HazeMath.ROOM_DARK + (l - HazeMath.ROOM_DARK) * (s + (1f - s) * mean), if (least == 0f) minOf(hypot(a, b), 0.13f) * HazeMath.seen(argb) else hypot(a, b).coerceIn(least, maxOf(least, 0.13f)) * s, atan2(b, a) + turn)
        }
        val own = hues.own.map { it.toArgb() }
        val main = own.firstOrNull() ?: return intArrayOf(at(pal[0], 0.36f, 0f), at(pal[1], 0.32f, 0f), at(pal[2], HazeMath.ROOM_LIGHT, 0f), at(pal[3], HazeMath.ROOM_DARK, 0f))
        val other = hues.accent?.toArgb() ?: own.getOrNull(1); val turn = if (other == null) FLOW_TURN else 0f
        return intArrayOf(at(own.getOrNull(2) ?: other ?: main, 0.38f, turn = -turn), at(own.getOrNull(1) ?: other ?: main, if (other == null) 0.32f else 0.38f, turn = turn), at(main, HazeMath.ROOM_LIGHT, FLOW_RICH), at(other ?: main, 0.32f, turn = turn))
    }

    /** How much of the hue of ([a], [b]) there is to see in [px], 0 … 1: a small strong spot counts, noise and the warmth of a white don't. */
    fun shown(px: IntArray, a: Float, b: Float): Float {
        var sum = 0f
        for (p in px) {
            val k = HazeMath.seen(p); if (k == 0f) continue
            val (l, x, y) = lab(p); val c = hypot(x, y)
            if (x * a + y * b > SAME_HUE * c * hypot(a, b)) sum += k * ((c / sqrt(l) - 0.04f) / 0.06f).coerceIn(0f, 1f) // against its lightness: a navy is as blue as a sky
        }
        return (sum / (px.size * SHOWN)).coerceAtMost(1f)
    }
    private const val SAME_HUE = 0.82f // within 35°
    private const val SHOWN = 0.03f // of the picture
    private const val FLOW_C = 0.09f
    private const val FLOW_RICH = 0.14f // well past the page's colour, or a one-hue cover's flow looked like Gradient
    private const val FLOW_TURN = 0.3f // radians: further, and brown brought an olive that isn't in the cover

    /**
     * The mesh palette of a [w] × [h] ARGB picture: dominant (the most-weighted hue family), vibrant (chroma × weight),
     * a deep muted tone (the dominant's hue, dark and calm) and the foot (its bottom quarter's mean), each held in a
     * lightness band (19–48 %) with the chroma clamped, rich but never neon.
     */
    fun palette(px: IntArray, w: Int, h: Int): IntArray {
        val n = BINS + 1
        val cnt = IntArray(n); val sl = FloatArray(n); val sa = FloatArray(n); val sb = FloatArray(n)
        var fl = 0f; var fa = 0f; var fb = 0f; var fn = 0
        val footFrom = h * 3 / 4
        for (i in px.indices) {
            val (l, a, b) = lab(px[i])
            val c = hypot(a, b)
            val k = if (c * HazeMath.seen(px[i]) < NEUTRAL_C) BINS else (((atan2(b, a) + 2 * PI) % (2 * PI)) / (2 * PI) * BINS).toInt().coerceIn(0, BINS - 1)
            cnt[k]++; sl[k] += l; sa[k] += a; sb[k] += b
            if (i / w >= footFrom) { fl += l; fa += a; fb += b; fn++ }
        }
        fun mean(k: Int) = floatArrayOf(sl[k] / cnt[k], sa[k] / cnt[k], sb[k] / cnt[k])
        // the most-weighted family, greys counting a little less (a colour beats a grey of about the same share)
        val dom = (0 until n).maxByOrNull { if (it == BINS) cnt[it] * GREY_WEIGHT else cnt[it].toFloat() }!!.let(::mean)
        val domH = atan2(dom[2], dom[1])
        val total = px.size.coerceAtLeast(1)
        // vibrant: chroma² × √share, favouring a hue apart from the dominant (a small strong accent can win)
        fun apart(m: FloatArray) = abs(((atan2(m[2], m[1]) - domH + 3 * PI.toFloat()) % (2 * PI.toFloat())) - PI.toFloat()) / PI.toFloat()
        val vib0 = (0 until BINS).filter { cnt[it] >= total * VIB_MIN }
            .maxByOrNull { k -> mean(k).let { m -> hypot(m[1], m[2]).let { it * it } * sqrt(cnt[k].toFloat()) * (0.4f + apart(m)) } }?.let(::mean) ?: dom
        // one hue family only: the vibrant is its analogous neighbour, so the mesh still has two colours
        val vib = if (hypot(dom[1], dom[2]) >= NEUTRAL_C && apart(vib0) < NEAR) hypot(vib0[1], vib0[2]).coerceAtLeast(hypot(dom[1], dom[2])).let { c ->
            val h2 = atan2(vib0[2], vib0[1]) + ANALOGOUS; floatArrayOf(vib0[0], c * cos(h2), c * sin(h2))
        } else vib0
        val foot = if (fn == 0) dom else floatArrayOf(fl / fn, fa / fn, fb / fn)
        return intArrayOf(
            fit(dom, 0.30f, 0.44f, 0.13f), fit(vib, 0.36f, 0.48f, 0.17f), fit(dom, 0.21f, 0.24f, 0.06f), fit(foot, 0.20f, 0.30f, 0.09f),
        )
    }

    /** [c] (OKLab) with its lightness held in [lo]..[hi] and its chroma at most [maxC], then into sRGB. */
    private fun fit(c: FloatArray, lo: Float, hi: Float, maxC: Float): Int {
        val ch = hypot(c[1], c[2]); val hue = atan2(c[2], c[1])
        return lch(c[0].coerceIn(lo, hi), minOf(ch, maxC), hue)
    }

    /** [a] and [b] mixed in OKLab, [t] of the way to [b]. */
    fun mix(a: Int, b: Int, t: Float): Int {
        val x = lab(a); val y = lab(b)
        return rgb(x[0] + (y[0] - x[0]) * t, x[1] + (y[1] - x[1]) * t, x[2] + (y[2] - x[2]) * t)
    }

    // ---- OKLab (Björn Ottosson) ----

    private val LIN = FloatArray(256) { val v = it / 255f; if (v <= 0.04045f) v / 12.92f else ((v + 0.055f) / 1.055f).pow(2.4f) }
    private fun gam(v: Float): Int { val x = v.coerceIn(0f, 1f); return (255f * (if (x <= 0.0031308f) 12.92f * x else 1.055f * x.pow(1f / 2.4f) - 0.055f) + 0.5f).toInt().coerceIn(0, 255) }

    fun lab(argb: Int): FloatArray {
        val r = LIN[argb shr 16 and 0xFF]; val g = LIN[argb shr 8 and 0xFF]; val b = LIN[argb and 0xFF]
        val l = cbrt(0.4122214708f * r + 0.5363325363f * g + 0.0514459929f * b)
        val m = cbrt(0.2119034982f * r + 0.6806995451f * g + 0.1073969566f * b)
        val s = cbrt(0.0883024619f * r + 0.2817188376f * g + 0.6299787005f * b)
        return floatArrayOf(
            0.2104542553f * l + 0.7936177850f * m - 0.0040720468f * s,
            1.9779984951f * l - 2.4285922050f * m + 0.4505937099f * s,
            0.0259040371f * l + 0.7827717662f * m - 0.8086757660f * s,
        )
    }

    private fun linear(l0: Float, a: Float, b: Float): FloatArray {
        val l = (l0 + 0.3963377774f * a + 0.2158037573f * b).let { it * it * it }
        val m = (l0 - 0.1055613458f * a - 0.0638541728f * b).let { it * it * it }
        val s = (l0 - 0.0894841775f * a - 1.2914855480f * b).let { it * it * it }
        return floatArrayOf(
            4.0767416621f * l - 3.3077115913f * m + 0.2309699292f * s,
            -1.2684380046f * l + 2.6097574011f * m - 0.3413193965f * s,
            -0.0041960863f * l - 0.7034186147f * m + 1.7076147010f * s,
        )
    }

    fun rgb(l: Float, a: Float, b: Float): Int = linear(l, a, b).let { (0xFF shl 24) or (gam(it[0]) shl 16) or (gam(it[1]) shl 8) or gam(it[2]) }

    /** OKLCH → sRGB, the chroma eased down until it fits the gamut (the hue and lightness kept). */
    fun lch(l: Float, c: Float, h: Float): Int {
        fun fits(cc: Float) = linear(l, cc * cos(h), cc * sin(h)).all { it in -0.0005f..1.0005f }
        var cc = c
        if (!fits(cc)) { var lo = 0f; var hi = c; repeat(14) { val m = (lo + hi) / 2; if (fits(m)) lo = m else hi = m }; cc = lo }
        return rgb(l, cc * cos(h), cc * sin(h))
    }

    // ---- the reference renderer (the draw below, pixel by pixel), for tests and pictures ----

    /** The mesh's colour at ([x], [y]) px of a [w] × [h] ground. */
    fun pixel(pal: IntArray, blobs: List<Blob>, x: Float, y: Float, w: Float, h: Float): Int {
        val (d0, d1) = diagonal(pal)
        val t = ((x * w + y * h) / (w * w + h * h)).coerceIn(0f, 1f)
        var r = lerpCh(d0, d1, 16, t); var g = lerpCh(d0, d1, 8, t); var b = lerpCh(d0, d1, 0, t)
        val side = maxOf(w, h)
        for (bl in blobs) {
            val d = hypot(x - bl.x * w, y - bl.y * h) / (bl.r * side)
            val a = stop(FALLOFF, d) * bl.alpha
            r += ((bl.argb shr 16 and 0xFF) / 255f - r) * a; g += ((bl.argb shr 8 and 0xFF) / 255f - g) * a; b += ((bl.argb and 0xFF) / 255f - b) * a
        }
        val dim = 1f - DIAGONAL * t
        r *= dim; g *= dim; b *= dim
        fun q(v: Float) = (v * 255f + 0.5f).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (q(r) shl 16) or (q(g) shl 8) or q(b)
    }

    private fun lerpCh(a: Int, b: Int, sh: Int, t: Float) = ((a shr sh and 0xFF) + ((b shr sh and 0xFF) - (a shr sh and 0xFF)) * t) / 255f

    /** [stops]' value at [p] (linear between stops, held at the ends). */
    fun stop(stops: List<Pair<Float, Float>>, p: Float): Float {
        if (p <= stops.first().first) return stops.first().second
        for (i in 1 until stops.size) {
            val (x1, v1) = stops[i]
            if (p <= x1) { val (x0, v0) = stops[i - 1]; return v0 + (v1 - v0) * ((p - x0) / (x1 - x0)) }
        }
        return stops.last().second
    }

    private const val BINS = 12
    private const val NEUTRAL_C = 0.035f // below this chroma a pixel counts as grey
    private const val VIB_MIN = 0.008f // a vibrant colour needs at least 0.8 % of the picture
    private const val GREY_WEIGHT = 0.6f
    private const val NEAR = 0.14f // of a half turn (25°): the same hue family
    private const val ANALOGOUS = 0.6f // rad (≈ 35°)
}

/** Background › Gradient (2026-12-30, the user's pick of three): the page's own colour ([Haze.field]) sinking into a deep shade of the same hue at the screen's foot. Mixed in OKLab. Never lighter than the page's colour, so what reads there reads here. */
object Deepening {
    fun stops(field: Color): List<Color> {
        val (l, a, b) = Mesh.lab(field.toArgb()); val c = hypot(a, b); val h = atan2(b, a)
        return List(STEPS + 1) { i -> if (i == 0) field else (1f - (1f - DEPTH) * i / STEPS).let { Color(Mesh.lch(l * it, c * it.pow(0.6f), h)) } }
    }
    private const val DEPTH = 0.48f // of its lightness, at the foot
    private const val STEPS = 16
}

/**
 * Background › Melt (2026-12-30, the user: Midnight's "blurred kind of thing" in the middle, "where this expands till the end"): the cover's lower part running on
 * under it and back again as big soft lights over a deep ground, all the way down. Full width's surface over it is Midnight's own ([CoverTail]). The dark
 * between the lights stays dark. Pure, so it's tested.
 */
object MeltMath {
    const val W = 64
    const val H = 154 // longer than any phone is

    /** From a [w] × [h] picture: [W] × [H], its top row the cover's foot. [field]: the page's colour, which all of it leans to, or it was a patchwork with grey fog in it. */
    fun clouds(px: IntArray, w: Int, h: Int, field: Color): IntArray {
        val all = PARTS.map { (from, to) -> from * h to ((to - from) * h).coerceAtLeast(2f) }.map { (from, reach) -> lazy {
            val strip = IntArray(W * H) { i ->
                val up = (i / W + 0.5f) / W * w % (2f * reach) // up the picture from its foot, and down again
                val y = h - 1 - (from + minOf(up, 2f * reach - up)).toInt().coerceIn(0, h - 1); val x = i % W * w / W; val n = maxOf(1, w / W)
                HazeMath.average(IntArray(n) { px[y * w + (x + it).coerceAtMost(w - 1)] })
            }
            HazeMath.blur(strip, W, H, BLUR).map(Mesh::lab)
        } } // mostly the first will do
        // the first part with lights and darks to show, where they're seen under a Full width cover: not a flat or black foot
        fun range(c: List<FloatArray>) = c.take(W * W * 2 / 3).map { it[0] }.sorted().let { it[it.size / 20] to it[it.size * 19 / 20] }
        val lab = (all.firstOrNull { range(it.value).let { (lo, hi) -> hi - lo >= ENOUGH } } ?: all.maxBy { range(it.value).let { (lo, hi) -> hi - lo } }).value
        val page = Mesh.lab(field.toArgb()); val lean = if (hypot(page[1], page[2]) < 0.02f) LEAN_GREY else LEAN
        val (lo, hi) = range(lab); val mid = (lo + hi) / 2; val span = maxOf(hi - lo, LEAST)
        return IntArray(W * H) { i ->
            val (l, a0, b0) = lab[i]; val seen = HazeMath.seen(Mesh.rgb(l, a0, b0), 14f) // blurred, its noise is gone: a night's blue is still blue
            val a = a0 * seen + (page[1] - a0 * seen) * lean; val b = b0 * seen + (page[2] - b0 * seen) * lean; val c = hypot(a, b)
            val t = ((l - mid) / span + 0.5f).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
            val to = DARK + (LIGHT_GREY + (HazeMath.ROOM_LIGHT - LIGHT_GREY) * (c / 0.05f).coerceAtMost(1f) - DARK) * t
            Mesh.lch(to, (c * RICH).coerceAtMost(MOST), atan2(b, a))
        }
    }
    private val PARTS = listOf(0f to 0.45f, 0.2f to 0.7f, 0.4f to 1f) // of the picture, up from its foot
    private const val BLUR = 6 // the radius, of [W]
    private const val ENOUGH = 0.16f // OKLab lightness between its lights and darks
    private const val LEAST = 0.10f // less than this isn't stretched to the full range: noise would be a shape
    private const val DARK = 0.19f
    private const val LIGHT_GREY = 0.36f // a grey light is a step deeper, as a grey page is, or it's concrete
    private const val LEAN = 0.4f
    private const val LEAN_GREY = 0.8f // a white cover's: its few colours were brown smoke
    private const val RICH = 1.4f // blurred that far, colours lose their strength
    private const val MOST = 0.14f
}

/** [Haze] for a picture (a cover's small decode): scaled to [HazeMath.PX] wide, blurred on the CPU. [foot]: its [com.wetune.ui.CoverTone.foot], if known. */
fun hazeOf(src: Bitmap, art: String, foot: Int? = null): Haze {
    val w = HazeMath.PX
    val h = (w * src.height / src.width.coerceAtLeast(1)).coerceAtLeast(1)
    val small = Bitmap.createScaledBitmap(src, w, h, true)
    val px = IntArray(w * h).also { small.getPixels(it, 0, w, 0, 0, w, h) }
    val out = HazeMath.blur(px, w, h)
    val pal = Mesh.palette(px, w, h)
    val tone = foot ?: com.wetune.ui.CoverTone.foot(px, w, h)
    val field = Accent2.field(tone, dark = true) // Now Playing is always dark
    val hues = com.wetune.ui.CoverTone.hues(px, tone)
    return Haze(
        Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888).asImageBitmap(), Color(HazeMath.average(out)),
        pal, field, Mesh.flowing(hues, pal, px), hues, art,
    )
}

/** Melt's grounds ([MeltMath]): made only while it's the chosen background, with the page they belong to, or by the backdrop itself just after the switch. The last few kept. */
object Melts {
    private val made = android.util.LruCache<String, ImageBitmap>(16) // ~40 KB each
    val on: Boolean get() = com.wetune.ui2.np.NpLook.background(com.wetune.Settings.npBackground) == com.wetune.ui2.np.NpLook.Background.Melt
    private fun key(h: Haze) = "${h.field.toArgb()}|${h.art}" // a first, near colour's isn't the final one's
    fun ready(h: Haze): ImageBitmap? = made[key(h)]
    /** From [src], readable. */
    fun make(h: Haze, src: Bitmap): ImageBitmap = ready(h) ?: run {
        val w = HazeMath.PX; val hh = (w * src.height / src.width.coerceAtLeast(1)).coerceAtLeast(1)
        val px = IntArray(w * hh).also { Bitmap.createScaledBitmap(src, w, hh, true).getPixels(it, 0, w, 0, 0, w, hh) }
        Bitmap.createBitmap(MeltMath.clouds(px, w, hh, h.field), MeltMath.W, MeltMath.H, Bitmap.Config.ARGB_8888).asImageBitmap().also { made.put(key(h), it) }
    }
    /** Null if the picture can't be had. */
    internal suspend fun load(ctx: android.content.Context, h: Haze): ImageBitmap? = ready(h) ?: withContext(com.wetune.ui.CoverTone.work(Dispatchers.IO)) {
        try { smallArt(ctx, h.art, HazeMath.PX)?.let { make(h, it) } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
    }
}

/** A small readable copy of [art], about [px] across, its shape kept. [once]: a failure isn't waited out ([com.wetune.youtube.ArtFallback]). [keep] false: it doesn't take the big one's place in memory. */
internal suspend fun smallArt(ctx: android.content.Context, art: String, px: Int, once: Boolean = false, keep: Boolean = true): Bitmap? {
    val r = SingletonImageLoader.get(ctx).execute(ImageRequest.Builder(ctx).data(art).decoderCoroutineContext(com.wetune.ui.CoverTone.work(Dispatchers.IO)).size(px).allowHardware(false).apply { extras[com.wetune.youtube.ArtFallback.Once] = once; if (!keep) memoryCachePolicy(coil3.request.CachePolicy.READ_ONLY) }.build())
    return (r as? SuccessResult)?.image?.toBitmap()
}

/** [art]'s [Haze], decoded and blurred once per picture (cached for the run); null until known or with no picture. */
@Composable
fun rememberHaze(art: String?): Haze? {
    val ctx = LocalContext.current
    val v by produceState(art?.let { hazes[it] }, art) {
        value = if (art == null) null else loadHaze(ctx, art)
    }
    return art?.let { hazes[it] } ?: v // known: at once, with the song
}

internal suspend fun loadHaze(ctx: android.content.Context, art: String): Haze? = hazes[art] ?: withContext(com.wetune.ui.CoverTone.work(Dispatchers.IO)) {
    runCatching { smallArt(ctx, art, HazeMath.PX)?.let { hazeOf(it, art, com.wetune.ui.CoverTone.foot(ctx, art)) } }.getOrNull()
}?.also { hazes[art] = it }

private val hazes = ConcurrentHashMap<String, Haze>()
internal fun knownHaze(art: String?): Haze? = art?.let { hazes[it] }
internal fun keepHaze(art: String, h: Haze) { hazes[art] = h }

private const val FADE_MS = 400
private const val SMOOTH_K = 4 // the smoothing pass at 1/4 screen: still far more than the small picture's own detail, so its stretch stays smooth

/**
 * [target] fades in over what showed, which stays whole under it until it's covered: a crossfade dims both halfway and the base
 * shows through (2026-12-18, the user: a flicker as the Canvas turned back into the cover). A change on the way fades in over both.
 */
@Composable
private fun <T> Melt(target: T, modifier: Modifier, content: @Composable (T) -> Unit) = Box(modifier) {
    val shown = remember { mutableStateListOf(target to Animatable(1f)) }
    if (shown.last().first != target) shown += target to Animatable(0f)
    for ((i, s) in shown.withIndex()) key(s) {
        LaunchedEffect(s) { s.second.animateTo(1f, tween(FADE_MS, easing = LinearEasing)); repeat(shown.indexOf(s)) { shown.removeAt(0) } }
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (i == 0) 1f else s.second.value }) { content(s.first) }
    }
}

/**
 * Colour flow: the cover's [Mesh] in its own colours ([Haze.flow]), its blobs drifting with [time] (seconds, read only while drawing, so it
 * never recomposes). A faint grain over it so the long blends never band. Crossfades between pictures; [base] alone until known.
 */
@Composable
fun MeshBackdrop(haze: Haze?, modifier: Modifier = Modifier, base: Color = Color.Black, time: () -> Float) {
    val grain = rememberGrain()
    Melt(haze?.takeIf { it.flow.size == 4 }, modifier.drawBehind { drawRect(base) }) { h ->
        if (h != null) {
            val diag = remember(h) { Mesh.diagonal(h.flow).let { (a, b) -> listOf(Color(a), Color(b)) } }
            Box(Modifier.fillMaxSize().drawBehind {
                val w = size.width; val hh = size.height; val side = maxOf(w, hh)
                drawRect(Brush.linearGradient(diag, Offset.Zero, Offset(w, hh)))
                for (b in Mesh.blobs(h.flow, time())) {
                    val c = Color(b.argb)
                    drawRect(Brush.radialGradient(*Mesh.FALLOFF.map { (p, a) -> p to c.copy(alpha = a * b.alpha) }.toTypedArray(), center = Offset(b.x * w, b.y * hh), radius = b.r * side))
                }
                drawRect(Brush.linearGradient(listOf(Color.Transparent, Color.Black.copy(alpha = Mesh.DIAGONAL)), Offset.Zero, Offset(w, hh)))
                drawRect(grain, alpha = GRAIN_ALPHA)
            })
        }
    }
}

/** Gradient: [haze]'s page colour sinking from [from] to the foot ([Deepening]); above it, that colour. */
@Composable
fun GradientBackdrop(haze: Haze?, from: Dp, modifier: Modifier = Modifier, base: Color = Color.Black) {
    val grain = rememberGrain()
    Melt(haze?.field, modifier.drawBehind { drawRect(base) }) { f ->
        if (f != null) {
            val stops = remember(f) { Deepening.stops(f) }
            Box(Modifier.fillMaxSize().drawBehind { drawRect(Brush.verticalGradient(stops, from.toPx(), size.height)); drawRect(grain, alpha = GRAIN_ALPHA) })
        }
    }
}

/** Melt: [haze]'s soft lights ([Melts]) from [from] down, its page colour until they're made; what is above lies under the cover. */
@Composable
fun MeltBackdrop(haze: Haze?, from: Dp, modifier: Modifier = Modifier, base: Color = Color.Black) {
    val grain = rememberGrain()
    val ctx = LocalContext.current
    val loaded by produceState(haze?.let(Melts::ready), haze) { value = haze?.let { Melts.load(ctx, it) } }
    Melt<Any?>(haze?.let(Melts::ready) ?: loaded ?: haze?.field, modifier.drawBehind { drawRect(base) }) { on ->
        if (on is Color) Box(Modifier.fillMaxSize().drawBehind { drawRect(on) })
        if (on is ImageBitmap) Box(Modifier.fillMaxSize().padding(top = from)) {
            Image(
                on, null,
                Modifier.fillMaxSize().then(if (android.os.Build.VERSION.SDK_INT >= 31) Modifier.lowBlur(NpBackdropStyle.SMOOTH_DP.dp, SMOOTH_K) else Modifier),
                alignment = Alignment.TopCenter, contentScale = ContentScale.Crop,
            )
            Box(Modifier.fillMaxSize().drawBehind { drawRect(grain, alpha = GRAIN_ALPHA) })
        }
    }
}

/** Now Playing with Cover colour, and its open Lyrics, Queue and Audio: [haze]'s page colour alone, from top to foot (2026-12-30: a second colour was a muddy patch). [base] until known. */
@Composable
fun FieldBackdrop(haze: Haze?, modifier: Modifier = Modifier, base: Color = Color.Black) =
    Melt(haze?.field, modifier.drawBehind { drawRect(base) }) { f -> if (f != null) Box(Modifier.fillMaxSize().drawBehind { drawRect(f) }) }

@Composable
private fun rememberGrain() = remember { ShaderBrush(ImageShader(grainTile(), TileMode.Repeated, TileMode.Repeated)) }

/** A [GRAIN_PX]² tile of black at random alphas (seeded: the same grain every run), the grain's dither. */
private fun grainTile(): ImageBitmap {
    val r = java.util.Random(7)
    val px = IntArray(GRAIN_PX * GRAIN_PX) { r.nextInt(256) shl 24 }
    return Bitmap.createBitmap(px, GRAIN_PX, GRAIN_PX, Bitmap.Config.ARGB_8888).asImageBitmap()
}

private const val GRAIN_PX = 64
private const val GRAIN_ALPHA = 0.06f // ≈ ±1.5 % light: enough to break 8-bit bands, never seen as texture
