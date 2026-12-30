package com.wetune.ui2.np

import android.graphics.Bitmap
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import com.wetune.ui.CoverTone
import com.wetune.ui2.Accent2
import com.wetune.ui2.kit.CoverTail
import com.wetune.ui2.kit.FootArt
import com.wetune.ui2.kit.Mesh
import com.wetune.ui2.kit.canvasFoot
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp

/** What lies under a Canvas at one moment: [foot] as it's drawn, made from [flow], which the next moment goes on from. */
internal class CanvasGround(val flow: CanvasFlow, val foot: FootArt, val shape: CanvasShape? = null) {
    constructor(flow: CanvasFlow, shape: CanvasShape) : this(flow, canvasFoot(flow.px, shape, flow.field), shape)
}

/**
 * How the room shows a Canvas. Full width ([foot]): all of it from the top of the screen, side to side, and on under the frame's edge as far as it goes
 * ([below]; one that would end above the edge fills the frame, its sides cut: [across] is then over 1), [len] being what is left to the screen's end. In room
 * widths. Everywhere else its middle, in the frame's shape. [ratio]: of what its ground is made from. Pure, so it's tested.
 */
internal data class CanvasShape(val foot: Boolean, val ratio: Float, val across: Float = 1f, val below: Float = 0f, val len: Float = 0f) {
    /** The size its frames are kept in ([CanvasLine]). */
    val w: Int get() = PX / 2
    val h: Int get() = (PX / ratio).toInt().coerceAtLeast(2) / 2

    companion object {
        const val PX = 64 // a playing frame's copy, across: the ground is all blur, and the picks need no more
        const val USUAL = 9f / 16f // till the video says

        fun of(geo: RoomGeo, aspect: Float): CanvasShape {
            if (!geo.foot) return CanvasShape(false, geo.cover.width / geo.cover.height)
            val v = fill(geo.w, geo.cover.bottom, aspect)
            return CanvasShape(true, aspect, v.width / geo.w, (v.height - geo.cover.bottom) / geo.w, (geo.h - geo.cover.bottom + Room2.DROP) / geo.w) // an opening page lifts it by that much
        }
        /** Where the whole video lies in a [w] × [h] room whose frame ends at [seam]; [full]: how far it has grown to the full screen, which it fills from its middle. */
        fun place(w: Float, h: Float, seam: Float, aspect: Float, full: Float): Rect = lerp(fill(w, seam, aspect), fill(w, h, aspect).let { it.translate(0f, (h - it.height) / 2) }, full)
        private fun fill(w: Float, h: Float, aspect: Float): Rect { val vh = maxOf(w / aspect, h); val vw = vh * aspect; return Rect((w - vw) / 2, 0f, (w + vw) / 2, vh) }

        /** The middle [w] × [h] of a picture [sw] × [sh]. */
        fun middle(px: IntArray, sw: Int, sh: Int, w: Int, h: Int): IntArray = if (sw == w && sh == h) px else IntArray(w * h) { px[((sh - h) / 2 + it / w) * sw + (sw - w) / 2 + it % w] }
    }
}

/**
 * A still of a song's Canvas, all of the picture ([com.wetune.ui.player.canvasFrame]): its first frame that isn't black, and the [CanvasGround] under it.
 * It holds the Canvas's place while the room opens, so nothing pops, and a song's second showing starts on its ground (the mini player always shows
 * the cover). The last [MOST] songs' are kept for the run.
 */
internal object CanvasStill {
    /** [hues]: the inks', the same for as long as the video plays: only the ground follows it. [url]: the video it's of (a song can have two). */
    class Still(val image: ImageBitmap, val hues: CoverTone.Hues, val ground: CanvasGround, val url: String?)

    private val stills = mutableStateMapOf<String, Still>()
    private val order = LinkedHashSet<String>() // oldest first

    fun of(id: String?): Still? = id?.let { stills[it] }
    fun put(id: String, still: Still) {
        stills[id] = still
        order.remove(id); order.add(id)
        while (order.size > MOST) order.first().let { order.remove(it); stills.remove(it) }
    }

    const val W = 240
    const val MOST = 24 // about 500 KB each
}

/** The colours the room's inks come from while the Canvas is its ground: the video's; null: the cover's own ([roomHues]). */
internal val LocalCanvasHues = androidx.compose.runtime.staticCompositionLocalOf<() -> CoverTone.Hues?> { { null } }

/** The hues [art]'s song has in the room: its cover's, or its Canvas's while that shows. */
@androidx.compose.runtime.Composable
internal fun roomHues(art: String?): CoverTone.Hues? = com.wetune.ui2.rememberHues(art).let { LocalCanvasHues.current() ?: it }

/** The backdrop's colour of one Canvas frame, picked as a cover's is ([CoverTone.foot]) from its [lower] part, which the ground meets. */
internal fun canvasTone(px: IntArray, w: Int, h: Int): Int = lower(px, w, h).let { CoverTone.foot(it, w, it.size / w) }
internal fun canvasHues(px: IntArray, w: Int, h: Int): CoverTone.Hues = CoverTone.hues(lower(px, w, h), canvasTone(px, w, h))
private fun lower(px: IntArray, w: Int, h: Int): IntArray = px.copyOfRange((h * UPPER).toInt() * w, h * w)
private const val UPPER = 0.33f // left out

/** All of this small copy's pixels; the copy itself is let go. */
internal fun Bitmap.takePixels(): IntArray = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height); recycle() }

/**
 * A playing Canvas as the ground under it follows it (2026-12-30, the user: "it should slowly change the color as the canvas moves"): the picture [px]
 * and the even colour [field], each going towards the video's newest frame through two steps a sample, so a hard cut, or the loop's end, starts and ends
 * softly: half the way in one second, nine tenths in three. A flash of black or white isn't heard at all, only one that stays [HOLD] samples. Pure, so it's tested.
 */
internal class CanvasFlow private constructor(val w: Int, val h: Int, private val near: FloatArray, private val now: FloatArray, private val odd: Int) {
    val px: IntArray = IntArray(w * h) { ch(now[it * 3]) shl 16 or (ch(now[it * 3 + 1]) shl 8) or ch(now[it * 3 + 2]) or (0xFF shl 24) }
    private fun ch(v: Float) = (v + 0.5f).toInt().coerceIn(0, 255)
    val field: Color = now.size.let { n -> CoverTail.calm(Accent2.field(Mesh.rgb(now[n - 3], now[n - 2], now[n - 1]), dark = true)) } // the ceiling again: between two colours under it

    /** [frame] ([w] × [h]) seen, half a second after the last one. */
    fun next(frame: IntArray): CanvasFlow {
        val quiet = odd < HOLD && blank(frame)
        val to = if (quiet) near else values(frame, w, h) // a flash: on to where it was going
        val a = if (quiet) near else FloatArray(near.size) { near[it] + (to[it] - near[it]) * STEP }
        return CanvasFlow(w, h, a, FloatArray(now.size) { now[it] + (a[it] - now[it]) * STEP }, if (blank(frame)) odd + 1 else 0)
    }
    fun same(o: CanvasFlow) = field == o.field && px.contentEquals(o.px)

    companion object {
        const val STEP = 0.5f
        const val HOLD = 3 // samples: a second and a half

        /** Frames of one video as one, each with its share ([CanvasLine]). */
        fun mixed(of: List<Pair<IntArray, Float>>, w: Int, h: Int): CanvasFlow = FloatArray(w * h * 3 + 3).also { sum -> for ((px, k) in of) values(px, w, h).forEachIndexed { i, v -> sum[i] += v * k } }.let { CanvasFlow(w, h, it, it, 0) }
        fun of(frame: IntArray, w: Int, h: Int): CanvasFlow = values(frame, w, h).let { CanvasFlow(w, h, it, it, 0) }
        /** The picture's channels, then its field's (OKLab: no colour between two is a muddy one of its own). */
        private fun values(px: IntArray, w: Int, h: Int): FloatArray {
            val lab = Mesh.lab(Accent2.field(canvasTone(px, w, h), dark = true).toArgb())
            return FloatArray(w * h * 3 + 3) { i -> if (i < w * h * 3) (px[i / 3] shr (16 - 8 * (i % 3)) and 0xFF).toFloat() else lab[i - w * h * 3] }
        }
        /** All black or all white, but for a speck: it says nothing of the video's colour. */
        fun blank(px: IntArray): Boolean = dark(px) || px.count { minOf(it shr 16 and 0xFF, it shr 8 and 0xFF, it and 0xFF) > 235 } > px.size * ALL
        fun dark(px: IntArray): Boolean = px.count { maxOf(it shr 16 and 0xFF, it shr 8 and 0xFF, it and 0xFF) < 24 } > px.size * ALL
        private const val ALL = 0.97f
    }
}
