package com.wetune.ui2.np

import android.graphics.Bitmap
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlin.math.roundToInt

/**
 * A still of a song's Canvas: its first frame, as the room shows it ([com.wetune.ui.player.canvasFrame]). Now Playing takes its field colours from it while the Canvas shows (the cover's
 * can be far off), its blur band blurs it, and it holds the Canvas's place while the room opens, so nothing pops (the mini
 * player always shows the cover). Kept per song for the run.
 */
internal object CanvasStill {
    class Still(val image: ImageBitmap, val foot: Color, val right: Color, val haze: com.wetune.ui2.kit.Haze)

    private val stills = mutableStateMapOf<String, Still>()

    fun of(id: String?): Still? = id?.let { stills[it] }

    /** Keeps [bmp] for song [id]. The colours come from its part above the room's sideways fade ([Bleed.FADE]): its foot and its right edge; and its backdrop, made here once, off the main thread. */
    fun put(id: String, bmp: Bitmap) {
        val w = bmp.width; val h = bmp.height
        val px = IntArray(w * h).also { bmp.getPixels(it, 0, w, 0, 0, w, h) }
        val (cw, ch) = cleanSize(w, h)
        val foot = Bleed.field(Bleed.edge(crop(px, w, w, ch), w, ch, false))
        val right = Bleed.field(Bleed.edge(crop(px, w, cw, h), cw, h, true))
        stills[id] = Still(bmp.asImageBitmap(), foot, right, com.wetune.ui2.kit.hazeOf(bmp))
    }

    /** The part of a [w] × [h] grab above the room's fade (and left of it, for the sideways fade). Pure, so it's tested. */
    fun cleanSize(w: Int, h: Int): Pair<Int, Int> =
        (w * (1f - Bleed.FADE)).roundToInt().coerceIn(1, w) to (h * (1f - Bleed.FADE)).roundToInt().coerceIn(1, h)

    /** The top-left [cw] × [ch] of a [w]-wide ARGB picture. */
    fun crop(px: IntArray, w: Int, cw: Int, ch: Int): IntArray = IntArray(cw * ch) { i -> px[(i / cw) * w + i % cw] }

    const val W = 240
}
