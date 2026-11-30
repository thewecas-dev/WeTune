package com.wetune.ui

import android.content.Context
import androidx.compose.ui.graphics.Color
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
