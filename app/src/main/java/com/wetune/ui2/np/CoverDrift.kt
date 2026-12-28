package com.wetune.ui2.np

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Look › Now Playing › Moving cover (2026-12-24, the user): with Full width or Edge to edge the cover is a little larger than its
 * frame and drifts slowly inside it, never stopping or turning sharply. Each song wanders its own way (2026-12-24, the user: one
 * figure of eight from the middle "felt repetitive"): three slow circles of its own sizes, speeds, turns and starting points added up,
 * so it never comes back the same way within a song, and the same song always moves the same way.
 * Full width moves its surface with it ([com.wetune.ui2.kit.CoverTail]): grown from its foot, so the row on the seam is the one its surface
 * was made from, and moved only upwards, so its foot never goes under the frame. Pure, so it's tested.
 */
object CoverDrift {
    const val SCALE = 1.07f // the overscan: 3.5% cropped off each side
    const val REACH = 0.025f // how far it goes each way, in the square picture's widths: inside the overscan
    const val EASE_S = 2f // a new cover starts still, wherever its path starts, and eases into it (under the song change's fade)
    const val FRAME_MS = 33L // its clock ticks at 30 fps: a fraction of a pixel a tick
    const val FADE_MS = 1000 // the move eases away (a Canvas plays) and back
    const val LAP = 3f // px: Full width's surface reaches this far up over the moving picture's foot, so no edge of either lands between them

    /** Only these cover styles fill a frame the picture can move in. */
    fun offered(cover: String) = cover == "full" || cover == "edge"

    /**
     * Song [seed]'s path. Its circles' radii add up to at most 1 (so it stays in −1 … 1 both ways); the first one's speed is more than the
     * other two's together, so the sum never comes to rest, and their speeds add up to under 0.25 a second (about 3 dp/s on the phone).
     */
    class Path(seed: Int) {
        private val r = FloatArray(3); private val w = FloatArray(3); private val ph = FloatArray(3)
        init {
            val g = java.util.Random(seed.toLong() * 0x5DEECE66DL + 11)
            fun f(a: Float, b: Float) = a + (b - a) * g.nextFloat()
            val radii = floatArrayOf(f(0.40f, 0.50f), f(0.25f, 0.30f), f(0.15f, 0.20f))
            val speeds = floatArrayOf(f(0.13f, 0.16f), f(0.04f, 0.06f), f(0.01f, 0.025f)) // units a second
            for (i in 0..2) {
                r[i] = radii[i]
                w[i] = speeds[i] / radii[i] * (if (g.nextBoolean()) 1f else -1f) // each turns its own way
                ph[i] = f(0f, 2f * PI.toFloat())
            }
        }

        /** Where on its path, both ways -1 … 1, [t] seconds after the cover came. */
        fun at(t: Float): Offset {
            // its clock speeds up from still over EASE_S (smoothstep), so it never moves faster than it will
            val x = t / EASE_S
            val tau = if (x >= 1f) t - EASE_S / 2f else if (x <= 0f) 0f else EASE_S * (x * x * x - x * x * x * x / 2f)
            var px = 0f; var py = 0f
            for (i in 0..2) { val a = w[i] * tau + ph[i]; px += r[i] * cos(a); py += r[i] * sin(a) }
            return Offset(px, py)
        }
    }

    /** The picture's scale and offset (px) for path point [p], [m] of the way on, the square [s] px wide; [foot]: Full width (moves only upwards). */
    fun move(p: Offset, m: Float, s: Float, foot: Boolean): Triple<Float, Float, Float> {
        val r = REACH * s * m
        return Triple(1f + (SCALE - 1f) * m, p.x * r, if (foot) -(1f + p.y) * r else p.y * r)
    }
}

/** [draw] as the moving cover shows it at path point [p]: grown about ([cx], [cy]) and moved; [seam]: Full width's foot, where the picture stops. */
internal fun DrawScope.drifting(p: Offset, m: Float, s: Float, foot: Boolean, cx: Float, cy: Float, seam: Float? = null, draw: DrawScope.() -> Unit) {
    if (m <= 0f) return draw()
    val (k, dx, dy) = CoverDrift.move(p, m, s, foot)
    withTransform({ translate(dx, dy); scale(k, k, Offset(cx, cy)) }) {
        if (seam == null) return@withTransform draw()
        clipRect(-size.width, -size.height, size.width * 2f, seam) { draw() } // only its foot: the sides and top are the frame's
        // its last px again, under it: its foot (a fraction of a pixel off) lies under the surface's opaque top, never on the background
        translate(0f, CoverDrift.LAP) { clipRect(-size.width, seam - CoverDrift.LAP, size.width * 2f, seam) { draw() } }
    }
}
