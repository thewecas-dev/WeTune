package com.wetune

import com.wetune.ui.squircleSegments
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

class SquircleTest {
    private fun points(p: FloatArray) = (0 until p.size / 2).map { p[2 * it] to p[2 * it + 1] }

    @Test fun staysInsideItsBox() {
        for ((w, h) in listOf(200f to 48f, 48f to 48f, 30f to 300f, 4f to 4f)) {
            for ((x, y) in points(squircleSegments(w, h, 22f, 22f, 22f, 22f))) {
                assertTrue("($x, $y) outside $w×$h", x in -0.01f..w + 0.01f && y in -0.01f..h + 0.01f)
                assertTrue(!x.isNaN() && !y.isNaN())
            }
        }
    }

    @Test fun symmetricLeftRightAndTopBottom() {
        val w = 160f; val h = 60f
        val pts = points(squircleSegments(w, h, 14f, 14f, 14f, 14f))
        fun has(x: Float, y: Float) = pts.any { abs(it.first - x) < 0.01f && abs(it.second - y) < 0.01f }
        for ((x, y) in pts) {
            assertTrue("mirror x of ($x, $y)", has(w - x, y))
            assertTrue("mirror y of ($x, $y)", has(x, h - y))
        }
    }

    @Test fun arcEndsLieOnTheCornerCircle() {
        val r = 14f; val w = 200f; val h = 100f
        val p = squircleSegments(w, h, r, r, r, r)
        // the top-right corner: start (2), easing cubic ends at 6..7, arc cubic ends at 12..13; circle centre (w − r, r)
        assertEquals(w - 1.6f * r, p[0], 0.01f)
        assertEquals(r, hypot(p[6] - (w - r), p[7] - r), 0.01f)
        assertEquals(r, hypot(p[12] - (w - r), p[13] - r), 0.01f)
        assertEquals(w, p[18], 0.01f); assertEquals(1.6f * r, p[19], 0.01f)
    }

    @Test fun radiusClampsWhenTheBoxIsSmall() {
        // 22 on a 20 dp box: the radius clamps to 10 and the corner is a plain quarter circle reaching mid-side
        val p = squircleSegments(20f, 20f, 22f, 22f, 22f, 22f)
        assertEquals(10f, p[0], 0.01f)
        assertEquals(20f, p[18], 0.01f); assertEquals(10f, p[19], 0.01f)
        // zero radius: square corners
        val sq = squircleSegments(10f, 10f, 0f, 0f, 0f, 0f)
        assertEquals(10f, sq[0], 0.01f); assertEquals(0f, sq[1], 0.01f)
    }
}
