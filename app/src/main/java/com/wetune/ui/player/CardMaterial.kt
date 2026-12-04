package com.wetune.ui.player

import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.layer.drawLayer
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
 * Settings › Now Playing › Card › Material. Vibrant frost: a big saturated blur of the unfaded cover under a tint in the
 * cover's hue, its alpha solved per cover for 4.5:1. Pigment: the same tones, opaque (and Vibrant frost's fallback
 * below Android 12). Seamless: no card, a progressive blur and a hue field over the cover's foot. Classic: the card as it
 * was, with its own tint, strength and blur.
 */
val CardMaterials = listOf("frost" to "Vibrant frost", "pigment" to "Pigment", "seamless" to "Seamless", "classic" to "Classic")

/** The material chosen; Vibrant frost becomes Pigment below Android 12 (no RenderEffect blur). */
fun cardMaterial(): String = materialFor(Settings.npCardMaterial, android.os.Build.VERSION.SDK_INT)

internal fun materialFor(key: String, sdk: Int): String = when (key) {
    "classic", "pigment", "seamless" -> key
    else -> if (sdk >= 31) "frost" else "pigment"
}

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

/** How much the blur saturates: Vibrant frost 1.8, Seamless's progressive blur 1.7 at its strongest. */
internal fun vibrancy(material: String) = if (material == "seamless") 1.7f else 1.8f

/**
 * What lies under the controls for [material] (before its tint): the backdrop's controls area under its veil, plus for
 * Vibrant frost and Seamless the cover itself (they sample it unfaded), all as the blur's vibrancy leaves them.
 */
internal fun underCard(material: String, style: String, cs: List<Color>?, dark: Boolean): List<Color> {
    val veil = veilFor(cs, dark)
    val area = controlsArea(style, cs, if (dark) com.wetune.ui.Dark.bg else com.wetune.ui.Light.bg).map { veil.compositeOver(it) }
    return if (material == "frost" || material == "seamless") (area + cs.orEmpty()).map { saturated(it, vibrancy(material)) } else area
}

/**
 * [material]'s tint for a cover sampled as [cs] with dominant [hue] (null: the samples' most colourful) over background
 * [style], on the theme ([dark]); null for Classic. The tones are OKLCH in the cover's hue, chroma at most 0.11:
 * dark L 0.30 → 0.20 (C × 0.7), light L 0.95 → 0.88 (C × 0.5); Pigment 0.285 → 0.205, Seamless's field 0.22 → 0.15.
 * Pigment is opaque. Vibrant frost's alpha is the least (from 0.42) at which the ink reads at 4.5:1 on every spot under
 * it, the bottom 0.16 more (at most 0.92); Seamless's field from 0.55, solid at the foot.
 */
fun materialTone(material: String, style: String, cs: List<Color>?, hue: Color?, dark: Boolean): CardTone? {
    if (material != "frost" && material != "pigment" && material != "seamless") return null
    val (_, cHue, h) = oklch(hue ?: coverTones(cs)?.first ?: Color(0xFF808080))
    val chroma = minOf(cHue, 0.11)
    val (lt, lb, k) = when {
        !dark -> if (material == "pigment") Triple(0.94, 0.88, 0.5) else Triple(0.95, 0.88, 0.5)
        material == "pigment" -> Triple(0.285, 0.205, 0.7)
        material == "seamless" -> Triple(0.22, 0.15, 0.7)
        else -> Triple(0.30, 0.20, 0.7)
    }
    val top = fromOklch(lt, chroma, h)
    val bottom = fromOklch(lb, chroma * k, h)
    if (material == "pigment") return CardTone(top, bottom)
    val ink = if (dark) Color.White else INK_DARK
    val under = underCard(material, style, cs, dark)
    val lift = if (material == "seamless") 0.37f else 0.16f
    val cap = if (material == "seamless") 1f else 0.92f
    fun reads(a: Float) = under.all { u ->
        listOf(top.copy(alpha = a), bottom.copy(alpha = minOf(a + lift, cap).coerceAtLeast(a))).all { tint ->
            com.wetune.ui.contrast(ink, ink.copy(alpha = 0.1f).compositeOver(tint.compositeOver(u))) >= 4.5f
        }
    }
    val floor = if (material == "seamless") 0.55f else 0.42f
    var a = floor
    if (!reads(floor)) {
        var lo = floor; var hi = 1f
        repeat(14) { val mid = (lo + hi) / 2f; if (reads(mid)) hi = mid else lo = mid }
        a = hi
    }
    return CardTone(top.copy(alpha = a), bottom.copy(alpha = minOf(a + lift, cap).coerceAtLeast(a)))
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

/**
 * A material's grain alpha: [base] (Frost 6 %, Pigment / Seamless 7 %) at Surfaces › Grain's default (20 %), scaled
 * with it (0 = none, up to 2.5×).
 */
fun materialGrain(base: Float): Float = (base * Settings.glassNoise.coerceIn(0, 100) / 20f).coerceIn(0f, 0.18f)

/**
 * Seamless, drawn over the backdrop + cover ([under], already on screen): a blurred, saturated copy ([seam], [effect])
 * masked in from 45 % to 72 % of the screen (a gradient-masked blur standing in for a varying radius), then the hue
 * field: clear at 40 %, [top] by the controls (55 %), near-solid at 78 %, solid [bottom] at the foot, grain on the
 * bottom half. [show]: 0..1 (immersive view fades it). Below Android 12 ([effect] null): the field alone.
 */
internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSeamless(
    under: androidx.compose.ui.graphics.layer.GraphicsLayer, seam: androidx.compose.ui.graphics.layer.GraphicsLayer,
    effect: androidx.compose.ui.graphics.RenderEffect?, top: Color, bottom: Color, noise: androidx.compose.ui.graphics.Brush, show: Float,
) {
    if (show <= 0f) return
    val w = size.width; val h = size.height
    if (effect != null) {
        val k = 4f // a quarter of the size, scaled back up, as the card's blur
        seam.renderEffect = effect
        seam.record(androidx.compose.ui.unit.IntSize((w / k).toInt().coerceAtLeast(1), (h / k).toInt().coerceAtLeast(1))) {
            scale(1f / k, 1f / k, pivot = androidx.compose.ui.geometry.Offset.Zero) { drawLayer(under) }
        }
        drawContext.canvas.saveLayer(androidx.compose.ui.geometry.Rect(0f, 0f, w, h), androidx.compose.ui.graphics.Paint())
        scale(k, k, pivot = androidx.compose.ui.geometry.Offset.Zero) { drawLayer(seam) }
        drawRect(
            androidx.compose.ui.graphics.Brush.verticalGradient(0.45f to Color.Transparent, 0.72f to Color.Black.copy(alpha = show)),
            blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
        )
        drawContext.canvas.restore()
    }
    val mid = androidx.compose.ui.graphics.lerp(top, bottom, 0.5f).copy(alpha = bottom.alpha)
    drawRect(
        androidx.compose.ui.graphics.Brush.verticalGradient(0.40f to top.copy(alpha = 0f), 0.55f to top, 0.78f to mid, 1f to bottom.copy(alpha = 1f)),
        alpha = show,
    )
    drawRect(noise, androidx.compose.ui.geometry.Offset(0f, h / 2f), androidx.compose.ui.geometry.Size(w, h / 2f), alpha = materialGrain(0.07f) * show, blendMode = androidx.compose.ui.graphics.BlendMode.Overlay)
}

/** The cover's dominant colour ([com.wetune.ui.CoverTone]), null until it's known. */
@Composable
fun coverHue(art: String?): Color? {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val tone by produceState(com.wetune.ui.CoverTone.cached(art), art) { value = com.wetune.ui.CoverTone.of(ctx, art) }
    return tone?.let { Color(it) }
}

/** [materialTone] for the playing cover and theme (as [material] previews it in a tile). */
@Composable
fun cardTone(art: String?, material: String = cardMaterial(), style: String = backdrop): CardTone? {
    val cs = coverColors(art)
    val hue = coverHue(art)
    val dark = WT.c.dark
    return remember(material, style, cs, hue, dark) { materialTone(material, style, cs, hue, dark) }
}
