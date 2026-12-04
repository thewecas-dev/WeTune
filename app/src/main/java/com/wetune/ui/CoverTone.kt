package com.wetune.ui

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * A cover's dominant colour, the way a person would name it: the whole artwork at 24 × 24, its pixels grouped into 24
 * hue buckets, each pixel counting by how colourful and how bright it is (greys, black and white barely count), and
 * the colour of the heaviest bucket. Colourless covers give their average grey. Cached per artwork.
 */
object CoverTone {
    private val cache = ConcurrentHashMap<String, Int>()

    fun cached(art: String?): Int? = art?.let { cache[it] }

    suspend fun of(ctx: Context, art: String?): Int? {
        if (art == null) return null
        cache[art]?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching {
                val r = SingletonImageLoader.get(ctx).execute(ImageRequest.Builder(ctx).data(art).size(24).allowHardware(false).build())
                val bmp = (r as? SuccessResult)?.image?.toBitmap() ?: return@runCatching null
                val px = IntArray(bmp.width * bmp.height).also { bmp.getPixels(it, 0, bmp.width, 0, 0, bmp.width, bmp.height) }
                dominant(px)
            }.getOrNull()
        }?.also { cache[art] = it }
    }

    /** The dominant colour of [pixels] (ARGB). */
    fun dominant(pixels: IntArray): Int {
        val weight = DoubleArray(24); val r = DoubleArray(24); val g = DoubleArray(24); val b = DoubleArray(24)
        val hsv = FloatArray(3)
        var gr = 0L; var gg = 0L; var gb = 0L
        for (p in pixels) {
            android.graphics.Color.colorToHSV(p, hsv)
            gr += (p shr 16) and 0xFF; gg += (p shr 8) and 0xFF; gb += p and 0xFF
            val w = (hsv[1] * hsv[1] * hsv[2]).toDouble() // colourful and bright counts; greys and darks hardly
            if (w < 0.02) continue
            val k = ((hsv[0] / 15f).toInt()).coerceIn(0, 23)
            weight[k] += w; r[k] += w * ((p shr 16) and 0xFF); g[k] += w * ((p shr 8) and 0xFF); b[k] += w * (p and 0xFF)
        }
        val best = weight.indices.maxByOrNull { weight[it] } ?: return 0
        if (weight[best] < pixels.size * 0.01) { // barely any colour: the cover's average grey
            val n = pixels.size.coerceAtLeast(1)
            return android.graphics.Color.rgb((gr / n).toInt(), (gg / n).toInt(), (gb / n).toInt())
        }
        val w = weight[best]
        return android.graphics.Color.rgb((r[best] / w).toInt(), (g[best] / w).toInt(), (b[best] / w).toInt())
    }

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

/**
 * [c] with its HSV saturation and value mapped by [s] and [v], its hue kept (a grey takes hue 0, as
 * android.graphics.Color.colorToHSV gives it). Plain maths, so it runs in unit tests too.
 */
fun reshade(c: Color, s: (Float) -> Float, v: (Float) -> Float): Color {
    val mx = maxOf(c.red, c.green, c.blue); val mn = minOf(c.red, c.green, c.blue)
    val s1 = s(if (mx > 0f) (mx - mn) / mx else 0f).coerceIn(0f, 1f); val v1 = v(mx).coerceIn(0f, 1f)
    // each channel's distance below the brightest, as a share of the spread: what fixes the hue
    fun ch(x: Float, grey: Float) = v1 * (1f - s1 * (if (mx > mn) (mx - x) / (mx - mn) else grey))
    return Color(ch(c.red, 0f), ch(c.green, 1f), ch(c.blue, 1f))
}
