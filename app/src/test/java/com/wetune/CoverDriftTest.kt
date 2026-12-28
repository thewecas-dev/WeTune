package com.wetune

import com.wetune.ui2.np.CoverDrift
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class CoverDriftTest {
    private val times = (0..30_000).map { it * 0.01f } // 300 s
    private val seeds = listOf("dQw4w9WgXcQ", "kJQP7kiw5Fk", "a", "", "song-42").map { it.hashCode() } + (1..40)

    @Test fun offeredOnlyForFullWidthAndEdgeToEdge() {
        assertTrue(CoverDrift.offered("full"))
        assertTrue(CoverDrift.offered("edge"))
        assertFalse(CoverDrift.offered("square"))
    }

    @Test fun startsStillWhereverItsPathStarts() {
        for (seed in seeds) {
            val path = CoverDrift.Path(seed)
            val p = path.at(0f); val q = path.at(0.02f)
            assertTrue(hypot(q.x - p.x, q.y - p.y) < 1e-4f) // no jump, hardly moving yet
        }
        // and not all from the middle, nor from one place
        val starts = seeds.map { CoverDrift.Path(it).at(0f) }
        assertTrue(starts.count { hypot(it.x, it.y) > 0.2f } > seeds.size / 2)
        assertTrue(starts.maxOf { it.x } - starts.minOf { it.x } > 0.8f)
    }

    @Test fun sameSongSamePathOtherSongsOtherPaths() {
        for (seed in seeds) assertEquals(CoverDrift.Path(seed).at(37.5f), CoverDrift.Path(seed).at(37.5f))
        for (i in 1 until seeds.size) {
            val a = CoverDrift.Path(seeds[i - 1]); val b = CoverDrift.Path(seeds[i])
            val apart = (0..300 step 5).maxOf { t -> hypot(a.at(t.toFloat()).x - b.at(t.toFloat()).x, a.at(t.toFloat()).y - b.at(t.toFloat()).y) }
            assertTrue("apart $apart", apart > 0.3f)
        }
    }

    @Test fun neverRepeatsWithinASong() {
        // where it is at one moment, it isn't again a while later: no loop of a minute or two comes back the same way
        for (seed in seeds.take(10)) {
            val path = CoverDrift.Path(seed)
            for (lag in listOf(20f, 30f, 45f, 56f, 60f, 90f, 120f)) {
                val off = (10..200 step 2).maxOf { t -> path.at(t.toFloat()).let { p -> path.at(t + lag).let { q -> hypot(p.x - q.x, p.y - q.y) } } }
                assertTrue("seed $seed lag $lag off $off", off > 0.1f)
            }
        }
    }

    @Test fun picturesAlwaysCoverTheFrame() {
        // Edge to edge grows about the middle; Full width about its foot and only moves up. The square is at least as big as the frame
        for (seed in seeds) {
            val path = CoverDrift.Path(seed)
            for (s in listOf(1000f, 1400f)) for (t in times.filterIndexed { i, _ -> i % 5 == 0 }) {
                val p = path.at(t)
                assertTrue(abs(p.x) <= 1f && abs(p.y) <= 1f)
                val (k, dx, dy) = CoverDrift.move(p, 1f, s, foot = false)
                val room = (k * s - 1000f) / 2 // frame 1000 px both ways at most
                assertTrue(abs(dx) <= room && abs(dy) <= room)
                val (kf, dxf, dyf) = CoverDrift.move(p, 1f, s, foot = true)
                assertTrue(abs(dxf) <= (kf * s - 1000f) / 2)
                assertTrue(dyf <= 0f && dyf >= -2 * CoverDrift.REACH * s - 1e-3f) // its foot never goes under the frame
            }
        }
    }

    @Test fun continuousSlowNeverStopsNoSharpTurns() {
        val s = 1080f // px: the phone's square (501 dp at 2.16)
        val dp = s / 501f
        for (seed in seeds) {
            val path = CoverDrift.Path(seed)
            var most = 0f; var least = Float.MAX_VALUE; var turn = 0f
            var last: Pair<Float, Float>? = null
            for (i in 1 until times.size) {
                val a = path.at(times[i - 1]); val b = path.at(times[i])
                val vx = (b.x - a.x) * CoverDrift.REACH * s / 0.01f; val vy = (b.y - a.y) * CoverDrift.REACH * s / 0.01f // px a second
                val v = hypot(vx, vy)
                most = maxOf(most, v)
                if (times[i] > CoverDrift.EASE_S) {
                    least = minOf(least, v)
                    last?.let { (lx, ly) -> turn = maxOf(turn, abs(atan2(lx * vy - ly * vx, lx * vx + ly * vy)) / 0.01f) } // rad a second
                    last = vx to vy
                }
            }
            assertTrue("seed $seed peak ${most / dp} dp/s", most / dp <= 4f) // a fraction of a pixel a frame
            assertTrue("seed $seed slowest ${least / dp} dp/s", least / dp > 0.3f) // never comes to rest
            assertTrue("seed $seed turn $turn rad/s", turn < 3f) // no sharp turn
        }
    }

    @Test fun offIsStill() {
        val (k, dx, dy) = CoverDrift.move(CoverDrift.Path(7).at(13f), 0f, 1000f, foot = true)
        assertEquals(1f, k, 0f); assertEquals(0f, dx, 0f); assertEquals(0f, dy, 0f)
    }

    // ---- the seam (2026-12-24, the user: a thin line flashed where the cover ends and its surface begins) ----

    /**
     * One column of the screen around Full width's seam, each piece's edge anti-aliased by how much of a pixel it covers (a model of the
     * GPU, not the GPU). The picture (its frame's layer, clipped at the frame's whole-px foot [frameEnd]; with [lap], its last px carried
     * on that far under it) over [bg]; then the surface as drawFoot draws it: the ramp (the deep tone at [q]) on the picture, with [lap]
     * its strip, its image from the seam; [plus]: several surfaces added up in a layer of their own (no strip). Under the ramp the
     * picture's foot and the image's first row are the same colour, so anything else on a row is the line. The picture grows by [k] about
     * [frameEnd] (may be a px off the seam), the surface about the cover's unrounded foot [pivot]; both move by [dy].
     */
    private fun column(bg: Float, pic: Float, tone: Float, q: Float, dy: Float, k: Float, pivot: Float, frameEnd: Float, lap: Float, plus: Boolean = false): FloatArray {
        val seam = pivot.roundToInt().toFloat()
        fun ft(y: Float) = pivot + (y - pivot) * k + dy
        val picEnd = min(frameEnd, frameEnd + dy + lap * k)
        val under = pic * (1 - q) + tone * q
        return FloatArray(ceil(seam + 20).toInt()) { j ->
            fun cov(a: Float, b: Float) = max(0f, min(b, j + 1f) - max(a, j.toFloat()))
            var c = bg
            val p = cov(-1e6f, picEnd); c = c * (1 - p) + pic * p // the picture's layer
            val r = cov(ft(seam - 40), ft(seam)) * q
            val i = cov(ft(seam), 1e6f)
            if (plus) { val a = r + i; c = c * (1 - a) + tone * r + under * i } // ramp and image added up in their layer
            else {
                c = c * (1 - r) + tone * r // the ramp
                if (lap > 0f) { val l = cov(ft(seam - ceil(lap)), ft(seam + 1)); c = c * (1 - l) + under * l }
                c = c * (1 - i) + under * i // the image
            }
            c
        }
    }

    /** The worst step from the even colour on the rows round the seam, over sub-pixel moves, scales and a frame a px off, in levels of 255. */
    private fun worst(lap: Float, bg: Float, pic: Float, plus: Boolean = false): Float {
        var worst = 0f
        val q = 0.5f; val tone = 0.1f; val even = pic * (1 - q) + tone * q
        for (far in listOf(false, true)) for (step in 0..10) for (k in listOf(1f, 1.03f, 1.07f)) for (pivot in listOf(800f, 800.3f, 800.5f, 800.7f)) {
            // far up its foot may be a px off the frame's; at the frame's foot only as it is at rest
            for (off in if (far) listOf(-1f, 0f, 1f) else listOf(0f)) {
                val col = column(bg, pic, tone, q, -step * 0.1f - (if (far) 7f else 0f), k, pivot, pivot.roundToInt() + off, lap, plus)
                for (j in 770 until 801) worst = max(worst, abs(col[j] - even) * 255f)
            }
        }
        return worst
    }

    @Test fun noLineAtTheSeamAtAnySubPixelOffset() {
        for ((bg, pic) in listOf(1f to 0.2f, 0f to 0.9f, 0.5f to 0.5f)) for (plus in listOf(false, true)) {
            val w = worst(CoverDrift.LAP, bg, pic, plus)
            assertTrue("lap: $w", w < 0.5f) // even to the last level, as when still
        }
        // without the lap the same model shows the line the user saw: the background or the bare picture through the half-covered row
        assertTrue("no lap: ${worst(0f, 1f, 0.2f)}", worst(0f, 1f, 0.2f) > 20f)
        assertTrue("no lap, dark ground: ${worst(0f, 0f, 0.9f)}", worst(0f, 0f, 0.9f) > 20f)
        System.getenv("DRIFT_PNG")?.let { png(it) }
    }

    /** A close-up of the seam: left without the lap, right with it, a strip per tenth of a pixel moved, each pixel 8 × 8. */
    private fun png(path: String) {
        val offsets = (0..10).map { it * 0.1f }
        val rows = 30; val z = 8; val strip = 6 * z
        val iw = (offsets.size * 2 + 1) * strip; val ih = rows * z; val img = IntArray(iw * ih) { 0x202020 }
        fun put(x0: Int, col: FloatArray) {
            for (j in 0 until rows) {
                val v = col[778 + j] // a red-brown picture over a white backdrop
                val rgb = ((v * 255).roundToInt().coerceIn(0, 255) shl 16) or ((v * 200).roundToInt().coerceIn(0, 255) shl 8) or (v * 190).roundToInt().coerceIn(0, 255)
                for (yy in 0 until z) for (xx in 0 until strip - 2) img[(j * z + yy) * iw + x0 + xx] = rgb
            }
        }
        offsets.forEachIndexed { i, o ->
            put(i * strip, column(1f, 0.25f, 0.1f, 0.3f, -o - 7f, 1.07f, 800.5f, 801f, 0f))
            put((offsets.size + 1 + i) * strip, column(1f, 0.25f, 0.1f, 0.3f, -o - 7f, 1.07f, 800.5f, 801f, CoverDrift.LAP))
        }
        writePng(java.io.File(path), img, iw, ih)
    }
}

/** A plain RGB PNG (android.jar has no ImageIO). */
private fun writePng(f: java.io.File, px: IntArray, w: Int, h: Int) {
    val raw = java.io.ByteArrayOutputStream()
    for (y in 0 until h) { raw.write(0); for (x in 0 until w) px[y * w + x].let { raw.write(it shr 16 and 0xFF); raw.write(it shr 8 and 0xFF); raw.write(it and 0xFF) } }
    val out = java.io.DataOutputStream(f.outputStream())
    fun chunk(type: String, data: ByteArray) {
        out.writeInt(data.size); val t = type.toByteArray(); out.write(t); out.write(data)
        out.writeInt(java.util.zip.CRC32().apply { update(t); update(data) }.value.toInt())
    }
    out.write(byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10))
    chunk("IHDR", java.nio.ByteBuffer.allocate(13).putInt(w).putInt(h).put(8).put(2).put(0).put(0).put(0).array())
    chunk("IDAT", java.io.ByteArrayOutputStream().also { b -> java.util.zip.DeflaterOutputStream(b).use { it.write(raw.toByteArray()) } }.toByteArray())
    chunk("IEND", ByteArray(0))
    out.close()
}
