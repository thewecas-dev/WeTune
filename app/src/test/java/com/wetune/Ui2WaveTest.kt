package com.wetune

import com.wetune.ui2.kit.WaveMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test


/** The seek bar's waves stay inside the played part and the bar's height. */
class Ui2WaveTest {
    @Test fun pointsStayInsideTheProgressAndHeight() {
        val stroke = 9f; val h = 72f
        for (x in listOf(20f, 133f, 600f)) for (layered in listOf(false, true)) for (k in 0..1) for (phase in listOf(0f, 0.3f, 0.77f)) {
            val p = WaveMath.points(x, h, stroke, WaveMath.amp(k) * 3f, WaveMath.len(k) * 3f, phase, layered, 3f)
            for (i in p.indices step 2) {
                assertTrue(p[i] - stroke / 2 >= -1e-3f && p[i] + stroke / 2 <= x + 1e-3f) // the caps end at 0 and at the thumb
                assertTrue(p[i + 1] - stroke / 2 >= -1e-3f && p[i + 1] + stroke / 2 <= h + 1e-3f)
            }
            assertEquals(stroke / 2, p[0], 1e-3f); assertEquals(x - stroke / 2, p[p.size - 2], 1e-3f)
        }
    }

    @Test fun ampHeldInsideAShortBar() {
        val p = WaveMath.points(300f, 10f, 6f, 50f, 80f, 0.1f, false, 2f)
        for (i in 1 until p.size step 2) assertTrue(p[i] in 3f..7f)
    }

    @Test fun endsMeetTheTrackLine() {
        val p = WaveMath.points(300f, 40f, 6f, 9f, 80f, 0.25f, false, 2f)
        assertEquals(20f, p[1], 1e-3f); assertEquals(20f, p[p.size - 1], 1e-3f)
    }

    @Test fun theBestPartFollowsTheSameCurve() {
        val all = WaveMath.points(300f, 40f, 6f, 9f, 80f, 0.25f, false, 0.5f)
        val some = WaveMath.points(300f, 40f, 6f, 9f, 80f, 0.25f, false, 2f, 100f, 180f)
        assertEquals(100f, some[0], 1e-3f); assertEquals(180f, some[some.size - 2], 1e-3f)
        for (i in some.indices step 2) {
            val near = all.indices.filter { it % 2 == 0 }.minBy { kotlin.math.abs(all[it] - some[i]) }
            assertEquals(all[near + 1], some[i + 1], 0.3f)
        }
        assertEquals(0, WaveMath.points(90f, 40f, 6f, 9f, 80f, 0f, false, 2f, 100f, 180f).size) // not reached yet
    }

    @Test fun nothingWhenShorterThanTheStroke() = assertEquals(0, WaveMath.points(4f, 24f, 6f, 3f, 28f, 0f, false, 1f).size)
}

/** Layered waves (2026-12-14): two waves on one baseline, the back one wider and softer, both flat at the start and the thumb. */
class Ui2LayeredWaveTest {
    @Test fun twoWavesBackOneWiderAndSofter() {
        assertTrue(WaveMath.len(1) > WaveMath.len(0)); assertTrue(WaveMath.alpha(1) in 0.2f..0.4f); assertEquals(1f, WaveMath.alpha(0))
        assertTrue(WaveMath.offset(1) != WaveMath.offset(0))
    }

    @Test fun layeredMeetsTheBaselineAtBothEndsAndStaysInside() {
        val h = 66f; val stroke = 8f
        for (k in 0..1) for (phase in listOf(0f, 0.35f, 0.9f)) {
            val p = WaveMath.points(500f, h, stroke, WaveMath.amp(k) * 3f, WaveMath.len(k) * 3f, phase + WaveMath.offset(k), true, 9f)
            assertEquals(h / 2, p[1], 1e-3f); assertEquals(h / 2, p[p.size - 1], 1e-3f)
            for (i in 1 until p.size step 2) assertTrue(p[i] - stroke / 2 >= 0f && p[i] + stroke / 2 <= h)
        }
    }
}
