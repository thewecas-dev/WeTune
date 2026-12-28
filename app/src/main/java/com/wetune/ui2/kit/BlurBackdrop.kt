package com.wetune.ui2.kit

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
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
 * T4 (the user's pick, 2026-12-12): one picture as a whole surface's ground: a small copy of it, blurred on the CPU (the
 * same on every API), zoomed a little, stretched to fill, saturated and dimmed under a veil that deepens towards the
 * controls. Gradient and Colour flow (2026-12-15) are a mesh of soft blobs in the cover's own palette ([Mesh]): Gradient
 * still, Colour flow drifting. The sheets and Now Playing's Lyrics / Queue use the still mesh too ([GradientBackdrop]).
 */

/**
 * A picture's backdrop: its small blurred copy, its average colour, the veil over the controls ([veilFoot]), and its
 * mesh palette for a dark and a light ground ([Mesh.palette]: dominant, vibrant, deep muted, the cover's foot).
 * [tabsDim]: the black tabs at its lightly veiled top need over their frost to read ([HazeMath.tabsDim]), 0 for most.
 */
class Haze(val image: ImageBitmap, val avg: Color, val veilFoot: Float, val pal: IntArray = IntArray(0), val palLight: IntArray = IntArray(0), val tabsDim: Float = 0f)

/**
 * Blurred art (2026-12-15 retune): the cover recognisable as soft colour shapes. [HazeMath.ZOOM]× so no edge shows,
 * saturated [SATURATION]×, a [SMOOTH_DP] GPU pass on top of the CPU blur, and a vertical veil: light at the top
 * ([HazeMath.VEIL_TOP] down to [TOP_UNTIL]) deepening to the picture's own foot veil from [HazeMath.CONTROLS].
 */
object NpBackdropStyle {
    const val SATURATION = 1.25f
    const val SMOOTH_DP = 12 // API 31+: smooths the small copy's stretch; the CPU blur already did the work
    const val TOP_UNTIL = 0.25f

    /** The veil's stops (position → black alpha) for a picture whose foot needs [veilFoot]. Pure, so it's tested. */
    fun veilStops(veilFoot: Float): List<Pair<Float, Float>> =
        listOf(0f to HazeMath.VEIL_TOP, TOP_UNTIL to HazeMath.VEIL_TOP, HazeMath.CONTROLS to veilFoot, 1f to veilFoot)
}

/** The pure part: the CPU blur, the average and the veil. Tested. */
object HazeMath {
    const val PX = 128
    const val ZOOM = 1.3f // Blurred art's zoom: its blurred edges stay off screen
    const val SIGMA_DP = 36f // the blur's sigma on screen (its reach ≈ 2 sigma ≈ 70 dp, the GPU pass adds a little)
    const val SCREEN_DP = 900f // a phone room's longer side, which the copy is stretched over (× ZOOM)

    /** The box radius (3 passes: sigma² = r(r + 1)) giving [sigmaDp] on a [screenDp] screen from a [px]-wide copy at [zoom]. */
    fun boxRadius(sigmaDp: Float, screenDp: Float, zoom: Float, px: Int): Int {
        val s = sigmaDp / (screenDp * zoom / px)
        return ((-1f + sqrt(1f + 4f * s * s)) / 2f).let { Math.round(it) }.coerceAtLeast(1)
    }

    val RADIUS = boxRadius(SIGMA_DP, SCREEN_DP, ZOOM, PX)
    const val VEIL_TOP = 0.22f // lighter at the top: the colour shows
    const val VEIL_FOOT = 0.55f // and at least this under the controls (the board's shade)
    const val CONTROLS = 0.55f // the controls' share of the screen from its foot starts here
    const val CONTRAST = 4.5f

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
                out[if (horizontal) line * w + i else i * w + line] = (0xFF shl 24) or ((cr / n) shl 16) or ((cg / n) shl 8) or (cb / n)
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

    /** [argb] under a black veil of [a]. */
    fun dim(argb: Int, a: Float): Color { val f = 1f - a; return Color((argb shr 16 and 0xFF) / 255f * f, (argb shr 8 and 0xFF) / 255f * f, (argb and 0xFF) / 255f * f) }

    fun whiteContrast(c: Color): Float = 1.05f / (c.luminance() + 0.05f)

    /** What white at [CONTRAST] : 1 on the whole picture needs on top of the [VEIL_TOP] it has; 0: nothing. */
    fun tabsDim(px: IntArray, w: Int, h: Int): Float = 1f - (1f - veil(px, w, h, 0f, VEIL_TOP)) / (1f - VEIL_TOP)

    /** [argb]'s saturation scaled by [k] (the colour matrix's luminance weights, clamped). */
    fun saturate(argb: Int, k: Float): Int {
        val r = argb shr 16 and 0xFF; val g = argb shr 8 and 0xFF; val b = argb and 0xFF
        val l = 0.213f * r + 0.715f * g + 0.072f * b
        fun ch(v: Int) = (l + (v - l) * k).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
    }

    /**
     * The least black veil (at least [floor]) under which white keeps [CONTRAST] : 1 on every pixel of rows [from]..1
     * (fractions of [h]) of a [w] × [h] picture: sized on its brightest pixel there.
     */
    fun veil(px: IntArray, w: Int, h: Int, from: Float, floor: Float): Float {
        val y0 = (h * from).toInt().coerceIn(0, h - 1)
        var worst = px[y0 * w]
        for (i in y0 * w until w * h) if (Color(px[i]).luminance() > Color(worst).luminance()) worst = px[i]
        if (whiteContrast(dim(worst, floor)) >= CONTRAST) return floor
        var lo = floor; var hi = 1f
        repeat(18) { val m = (lo + hi) / 2; if (whiteContrast(dim(worst, m)) >= CONTRAST) hi = m else lo = m }
        return hi
    }
}

/**
 * Gradient and Colour flow (2026-12-15, the user: they looked flat): a mesh of soft radial blobs in the cover's palette,
 * picked and clamped in OKLab / OKLCH so mixes stay clean: the dominant colour large at the top-left, the vibrant one at
 * the right, the cover's foot colour low on the left, and a deep muted tone anchoring the foot where the controls sit,
 * over a diagonal of dominant → muted. A local veil deepens only towards the controls, and a gentle diagonal falloff.
 * Colour flow moves each blob on its own Lissajous path ([blobs] at a time in seconds), breathing in size. Pure, so the
 * same math is tested and rendered to pictures on the JVM ([pixel]).
 */
object Mesh {
    /** A blob: centre ([x] of the width, [y] of the height), radius [r] of the longer side, colour, peak alpha. */
    class Blob(val x: Float, val y: Float, val r: Float, val argb: Int, val alpha: Float)

    /** The blob's alpha from its centre (0) to its rim (1): a soft, near-Gaussian falloff. */
    val FALLOFF = listOf(0f to 1f, 0.35f to 0.78f, 0.7f to 0.28f, 1f to 0f)
    /** The local veil (black, light theme white): none over the upper half, deepening behind the controls. */
    val VEIL = listOf(0f to 0f, 0.5f to 0f, 0.8f to 0.1f, 1f to 0.2f)
    const val DIAGONAL = 0.12f // the falloff from the top-left to the bottom-right corner
    const val AMP = 0.14f // Colour flow: each blob swings up to 2× this (of the screen) around its place
    const val BREATH = 0.1f // and its size ±10 %

    // x, y, r, palette slot, alpha, then Colour flow's periods (s) across, down and breathing, and its phase
    private val LAYOUT = listOf(
        floatArrayOf(0.12f, 0.12f, 0.90f, 0f, 0.85f, 17f, 23f, 13f, 0.0f), // dominant, top-left
        floatArrayOf(0.92f, 0.46f, 0.65f, 1f, 0.85f, 19f, 14f, 16f, 1.7f), // vibrant, right / middle
        floatArrayOf(0.10f, 0.70f, 0.60f, 3f, 0.80f, 23f, 18f, 21f, 3.1f), // the cover's foot, lower left
        floatArrayOf(0.55f, 1.10f, 0.75f, 2f, 0.85f, 13f, 21f, 12f, 4.4f), // deep muted, anchoring the controls
    )

    /** The blobs at [t] seconds (0: the still Gradient composition) for [pal] (see [palette]). */
    fun blobs(pal: IntArray, t: Float = 0f): List<Blob> = LAYOUT.map { s ->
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
     * The mesh palette of a [w] × [h] ARGB picture: dominant (the most-weighted hue family), vibrant (chroma × weight),
     * a deep muted tone (the dominant's hue, dark and calm) and the foot (its bottom quarter's mean), each held in a
     * lightness band ([dark]: 19–48 %, else 72–93 %) with the chroma clamped, rich but never neon.
     */
    fun palette(px: IntArray, w: Int, h: Int, dark: Boolean = true): IntArray {
        val n = BINS + 1
        val cnt = IntArray(n); val sl = FloatArray(n); val sa = FloatArray(n); val sb = FloatArray(n)
        var fl = 0f; var fa = 0f; var fb = 0f; var fn = 0
        val footFrom = h * 3 / 4
        for (i in px.indices) {
            val (l, a, b) = lab(px[i])
            val c = hypot(a, b)
            val k = if (c < NEUTRAL_C) BINS else (((atan2(b, a) + 2 * PI) % (2 * PI)) / (2 * PI) * BINS).toInt().coerceIn(0, BINS - 1)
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
        return if (dark) intArrayOf(
            fit(dom, 0.30f, 0.44f, 0.13f), fit(vib, 0.36f, 0.48f, 0.17f), fit(dom, 0.21f, 0.24f, 0.06f), fit(foot, 0.20f, 0.30f, 0.09f),
        ) else intArrayOf(
            fit(dom, 0.80f, 0.88f, 0.08f), fit(vib, 0.72f, 0.84f, 0.11f), fit(dom, 0.90f, 0.93f, 0.03f), fit(foot, 0.86f, 0.92f, 0.05f),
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

    private fun lin(c: Int): Float { val v = c / 255f; return if (v <= 0.04045f) v / 12.92f else ((v + 0.055f) / 1.055f).pow(2.4f) }
    private fun gam(v: Float): Int { val x = v.coerceIn(0f, 1f); return (255f * (if (x <= 0.0031308f) 12.92f * x else 1.055f * x.pow(1f / 2.4f) - 0.055f) + 0.5f).toInt().coerceIn(0, 255) }

    fun lab(argb: Int): FloatArray {
        val r = lin(argb shr 16 and 0xFF); val g = lin(argb shr 8 and 0xFF); val b = lin(argb and 0xFF)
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

    /** The mesh's colour at ([x], [y]) px of a [w] × [h] ground; [dark]: the veil is black, else white. */
    fun pixel(pal: IntArray, blobs: List<Blob>, x: Float, y: Float, w: Float, h: Float, dark: Boolean = true): Int {
        val (d0, d1) = diagonal(pal)
        val t = ((x * w + y * h) / (w * w + h * h)).coerceIn(0f, 1f)
        var r = lerpCh(d0, d1, 16, t); var g = lerpCh(d0, d1, 8, t); var b = lerpCh(d0, d1, 0, t)
        val side = maxOf(w, h)
        for (bl in blobs) {
            val d = hypot(x - bl.x * w, y - bl.y * h) / (bl.r * side)
            val a = stop(FALLOFF, d) * bl.alpha
            r += ((bl.argb shr 16 and 0xFF) / 255f - r) * a; g += ((bl.argb shr 8 and 0xFF) / 255f - g) * a; b += ((bl.argb and 0xFF) / 255f - b) * a
        }
        val ink = if (dark) 0f else 1f
        for (a in floatArrayOf(DIAGONAL * t, stop(VEIL, y / h))) { r += (ink - r) * a; g += (ink - g) * a; b += (ink - b) * a }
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

/** [Haze] for a picture (a cover's small decode, a Canvas still): scaled to [HazeMath.PX] wide, blurred on the CPU. */
fun hazeOf(src: Bitmap): Haze {
    val w = HazeMath.PX
    val h = (w * src.height / src.width.coerceAtLeast(1)).coerceAtLeast(1)
    val small = Bitmap.createScaledBitmap(src, w, h, true)
    val px = IntArray(w * h).also { small.getPixels(it, 0, w, 0, 0, w, h) }
    val out = HazeMath.blur(px, w, h)
    return Haze(
        Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888).asImageBitmap(), Color(HazeMath.average(out)),
        HazeMath.veil(out, w, h, HazeMath.CONTROLS, HazeMath.VEIL_FOOT), Mesh.palette(px, w, h, true), Mesh.palette(px, w, h, false),
        HazeMath.tabsDim(IntArray(out.size) { HazeMath.saturate(out[it], NpBackdropStyle.SATURATION) }, w, h),
    )
}

/** A small readable copy of [art], about [px] across, its shape kept. [once]: a failure isn't waited out ([com.wetune.youtube.ArtFallback]). */
internal suspend fun smallArt(ctx: android.content.Context, art: String, px: Int, once: Boolean = false): Bitmap? {
    val r = SingletonImageLoader.get(ctx).execute(ImageRequest.Builder(ctx).data(art).decoderCoroutineContext(com.wetune.ui.CoverTone.work(Dispatchers.IO)).size(px).allowHardware(false).apply { extras[com.wetune.youtube.ArtFallback.Once] = once }.build())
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
    runCatching { smallArt(ctx, art, HazeMath.PX)?.let(::hazeOf) }.getOrNull()
}?.also { hazes[art] = it }

private val hazes = ConcurrentHashMap<String, Haze>()
internal fun knownHaze(art: String?): Haze? = art?.let { hazes[it] }
internal fun keepHaze(art: String, h: Haze) { hazes[art] = h }

/** The backdrop for [haze] in [NpBackdropStyle], filling this, crossfading from one picture to the next. [base]: under it. */
@Composable
fun BlurBackdrop(haze: Haze?, modifier: Modifier = Modifier, base: Color = Color.Black) {
    val grain = rememberGrain()
    Melt(haze, modifier.clipToBounds().drawBehind { drawRect(base) }) { h ->
        if (h != null) Box(Modifier.fillMaxSize()) {
            Image(
                h.image, null,
                Modifier.fillMaxSize().graphicsLayer { scaleX = HazeMath.ZOOM; scaleY = HazeMath.ZOOM }
                    .then(if (android.os.Build.VERSION.SDK_INT >= 31) Modifier.lowBlur(NpBackdropStyle.SMOOTH_DP.dp, SMOOTH_K) else Modifier),
                contentScale = ContentScale.Crop, colorFilter = SATURATE,
            )
            val veil = remember(h) { Brush.verticalGradient(*NpBackdropStyle.veilStops(h.veilFoot).map { (y, a) -> y to Color.Black.copy(alpha = a) }.toTypedArray()) }
            // the grain dithers the stretched copy, so no step or band shows
            Box(Modifier.fillMaxSize().drawBehind { drawRect(veil); drawRect(grain, alpha = GRAIN_ALPHA) })
        }
    }
}

/** [BlurBackdrop] for a picture by its address. */
@Composable
fun BlurBackdrop(art: String?, modifier: Modifier = Modifier, base: Color = Color.Black) =
    BlurBackdrop(rememberHaze(art), modifier, base)

private const val FADE_MS = 400
private const val SMOOTH_K = 4 // the smoothing pass at 1/4 screen: still twice the 128 px picture's own detail, so its stretch stays smooth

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
private val SATURATE = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(NpBackdropStyle.SATURATION) })

/**
 * The cover's [Mesh]: still (Gradient, the sheets, Lyrics and Queue) or, with [time] (seconds, read only while
 * drawing, so it never recomposes), Colour flow's drifting blobs. [dark]: the dark palette and a black veil, else the
 * light ones. A faint grain over it so the long blends never band. Crossfades between pictures; [base] alone until known.
 */
@Composable
fun MeshBackdrop(haze: Haze?, modifier: Modifier = Modifier, base: Color = Color.Black, dark: Boolean = true, time: (() -> Float)? = null) {
    val grain = rememberGrain()
    Melt(haze?.takeIf { it.pal.size == 4 }, modifier.drawBehind { drawRect(base) }) { h ->
        if (h != null) {
            val pal = if (dark) h.pal else h.palLight
            val still = remember(pal) { Mesh.blobs(pal) }
            val diag = remember(pal) { Mesh.diagonal(pal).let { (a, b) -> listOf(Color(a), Color(b)) } }
            val ink = if (dark) Color.Black else Color.White
            val veil = remember(dark) { Mesh.VEIL.map { (y, a) -> y to ink.copy(alpha = a) }.toTypedArray() }
            Box(Modifier.fillMaxSize().drawBehind {
                val w = size.width; val hh = size.height; val side = maxOf(w, hh)
                drawRect(Brush.linearGradient(diag, Offset.Zero, Offset(w, hh)))
                for (b in time?.let { Mesh.blobs(pal, it()) } ?: still) {
                    val c = Color(b.argb)
                    drawRect(Brush.radialGradient(*Mesh.FALLOFF.map { (p, a) -> p to c.copy(alpha = a * b.alpha) }.toTypedArray(), center = Offset(b.x * w, b.y * hh), radius = b.r * side))
                }
                drawRect(Brush.linearGradient(listOf(ink.copy(alpha = 0f), ink.copy(alpha = Mesh.DIAGONAL)), Offset.Zero, Offset(w, hh)))
                drawRect(Brush.verticalGradient(*veil))
                drawRect(grain, alpha = GRAIN_ALPHA)
            })
        }
    }
}

/** A bottom sheet's ground and Now Playing's open rooms: the still [MeshBackdrop] of [haze]. */
@Composable
fun GradientBackdrop(haze: Haze?, modifier: Modifier = Modifier, base: Color = Color.Black, dark: Boolean = true) =
    MeshBackdrop(haze, modifier, base, dark)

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
