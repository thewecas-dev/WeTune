package com.wetune.ui.player

import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import com.wetune.Settings
import com.wetune.ui.WT
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

/**
 * Customize › Card. On: Vibrant frost, a big saturated blur of the unfaded cover under a tint in the cover's hue, its
 * alpha solved per cover for 4.5:1 (Pigment, the same tones opaque, stands in below Android 12). Off ("none"): no card.
 */
fun cardMaterial(): String = if (Settings.npCardOn) materialFor(android.os.Build.VERSION.SDK_INT) else "none"

/** Vibrant frost, or Pigment below Android 12 (no RenderEffect blur). */
internal fun materialFor(sdk: Int): String = if (sdk >= 31) "frost" else "pigment"

/** A material's tint, top and bottom of the card (alpha included). */
data class CardTone(val top: Color, val bottom: Color)

// ---- OKLCH (Björn Ottosson's OKLab), pure, so the tests can run it --------------------------------------------------

private fun lin(c: Float): Double = if (c <= 0.04045f) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
private fun gam(x: Double): Float = (if (x <= 0.0031308) 12.92 * x else 1.055 * x.pow(1 / 2.4) - 0.055).toFloat().coerceIn(0f, 1f)

/** [c] as OKLCH: lightness, chroma, hue (radians). */
internal fun oklch(c: Color): Triple<Double, Double, Double> {
    val r = lin(c.red); val g = lin(c.green); val b = lin(c.blue)
    val l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
    val m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
    val s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
    val L = 0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s
    val A = 1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s
    val B = 0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s
    return Triple(L, hypot(A, B), atan2(B, A))
}

/** OKLCH back to sRGB, each channel clipped into gamut. */
internal fun fromOklch(L: Double, C: Double, h: Double): Color {
    val a = C * cos(h); val b = C * sin(h)
    val l = (L + 0.3963377774 * a + 0.2158037573 * b).pow(3)
    val m = (L - 0.1055613458 * a - 0.0638541728 * b).pow(3)
    val s = (L - 0.0894841775 * a - 1.2914855480 * b).pow(3)
    return Color(
        gam(4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s),
        gam(-1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s),
        gam(-0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s),
    )
}

/** [c] made [s]× more saturated, as the blur's colour matrix does it. */
internal fun saturated(c: Color, s: Float): Color {
    val l = 0.213f * c.red + 0.715f * c.green + 0.072f * c.blue
    fun ch(x: Float) = (l + s * (x - l)).coerceIn(0f, 1f)
    return Color(ch(c.red), ch(c.green), ch(c.blue))
}

/** How much Vibrant frost's blur saturates. */
internal const val VIBRANCY = 1.8f

/**
 * What lies under the controls for [material] (before its tint): the backdrop's controls area under its veil, plus for
 * Vibrant frost the cover itself (it samples it unfaded), all as the blur's vibrancy leaves them.
 */
internal fun underCard(material: String, style: String, cs: List<Color>?, dark: Boolean): List<Color> {
    val veil = veilFor(cs, dark)
    val area = controlsArea(style, cs, if (dark) com.wetune.ui.Dark.bg else com.wetune.ui.Light.bg).map { veil.compositeOver(it) }
    return if (material == "frost") (area + cs.orEmpty()).map { saturated(it, VIBRANCY) } else area
}

/**
 * [material]'s tint for a cover sampled as [cs] with dominant [hue] (null: the samples' most colourful) over background
 * [style], on the theme ([dark]); null with no card. The tones are OKLCH in the cover's hue, chroma at most 0.11:
 * dark L 0.30 → 0.20 (C × 0.7), light L 0.95 → 0.88 (C × 0.5); Pigment 0.285 → 0.205. Pigment is opaque. Vibrant
 * frost's alpha is the least (from 0.42) at which the ink reads at 4.5:1 on every spot under it, the bottom 0.16 more
 * (at most 0.92); [tint] (Customize › Card › Tint, 0..1) takes both from there toward solid, so it only ever reads better.
 */
fun materialTone(material: String, style: String, cs: List<Color>?, hue: Color?, dark: Boolean, tint: Float = 0f): CardTone? {
    if (material != "frost" && material != "pigment") return null
    val (_, cHue, h) = oklch(hue ?: coverTones(cs)?.first ?: Color(0xFF808080))
    val chroma = minOf(cHue, 0.11)
    val (lt, lb, k) = when {
        !dark -> if (material == "pigment") Triple(0.94, 0.88, 0.5) else Triple(0.95, 0.88, 0.5)
        material == "pigment" -> Triple(0.285, 0.205, 0.7)
        else -> Triple(0.30, 0.20, 0.7)
    }
    val top = fromOklch(lt, chroma, h)
    val bottom = fromOklch(lb, chroma * k, h)
    if (material == "pigment") return CardTone(top, bottom)
    val ink = if (dark) Color.White else INK_DARK
    val under = underCard(material, style, cs, dark)
    val lift = 0.16f; val cap = 0.92f
    fun reads(a: Float) = under.all { u ->
        listOf(top.copy(alpha = a), bottom.copy(alpha = minOf(a + lift, cap).coerceAtLeast(a))).all { tint ->
            com.wetune.ui.contrast(ink, ink.copy(alpha = 0.1f).compositeOver(tint.compositeOver(u))) >= 4.5f
        }
    }
    val floor = 0.42f
    var a = floor
    if (!reads(floor)) {
        var lo = floor; var hi = 1f
        repeat(14) { val mid = (lo + hi) / 2f; if (reads(mid)) hi = mid else lo = mid }
        a = hi
    }
    val t = tint.coerceIn(0f, 1f)
    val aTop = a + (1f - a) * t
    val aBottom = minOf(a + lift, cap).coerceAtLeast(a).let { it + (1f - it) * t }
    return CardTone(top.copy(alpha = aTop), bottom.copy(alpha = aBottom))
}

/** What the controls read on over [material]'s [tone]: every spot under the card, under its top AND its bottom tint. */
fun materialBehind(material: String, style: String, cs: List<Color>?, dark: Boolean, tone: CardTone): Behind =
    behindControls(style, cs, dark, Color.Transparent, underCard(material, style, cs, dark).flatMap { u -> listOf(tone.top.compositeOver(u), tone.bottom.compositeOver(u)) })

/** A blur of [radiusPx], then [sat]× saturation, as one RenderEffect (Android 12+): the vibrancy costs nothing extra. */
@androidx.annotation.RequiresApi(31)
fun vibrantBlur(radiusPx: Float, sat: Float): androidx.compose.ui.graphics.RenderEffect {
    val saturate = android.graphics.RenderEffect.createColorFilterEffect(android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix().apply { setSaturation(sat) }))
    val blur = android.graphics.RenderEffect.createBlurEffect(radiusPx, radiusPx, android.graphics.Shader.TileMode.CLAMP)
    return android.graphics.RenderEffect.createChainEffect(saturate, blur).asComposeRenderEffect() // blur first, then saturate
}

/** A material's grain alpha: Frost 6 %, Pigment 7 % (what the old Surfaces › Grain default gave). */
fun materialGrain(material: String): Float = if (material == "frost") 0.06f else 0.07f

/** The cover's dominant colour ([com.wetune.ui.CoverTone]), null until it's known. */
@Composable
fun coverHue(art: String?): Color? {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val tone by produceState(com.wetune.ui.CoverTone.cached(art), art) { value = com.wetune.ui.CoverTone.of(ctx, art) }
    return tone?.let { Color(it) }
}

/** [materialTone] for the playing cover and theme, at the card's own tint. */
@Composable
fun cardTone(art: String?, material: String = cardMaterial(), style: String = backdrop): CardTone? {
    val cs = coverColors(art)
    val hue = coverHue(art)
    val dark = WT.c.dark
    val tint = Settings.npFrostTint / 100f
    return remember(material, style, cs, hue, dark, tint) { materialTone(material, style, cs, hue, dark, tint) }
}
