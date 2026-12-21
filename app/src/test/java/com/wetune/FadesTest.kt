package com.wetune

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FadesTest {
    @Test fun theNewSongIsSilentUntilItSounds() {
        for (waited in 0L..6_000L step 30) for (byHand in listOf(true, false)) assertEquals(0f, Fades.cross(waited, 0, 550, byHand).second, 0f)
    }

    @Test fun theOldSongHoldsMeanwhile() {
        assertEquals(1f, Fades.cross(5_000, 0, 6_000, byHand = false).first, 0f) // it plays to its own end
        assertEquals(0.5f, Fades.cross(Fades.WAIT, 0, 550, byHand = true).first, 1e-3f)
        assertEquals("gives up at last", 0f, Fades.cross(Fades.WAIT + Fades.SKIP, 0, 550, byHand = true).first, 0f)
    }

    @Test fun noStepsAndNeverTwoAtFullVolume() {
        for (byHand in listOf(true, false)) for (late in listOf(0L, 200L, 1_500L, 3_300L, 5_000L)) {
            var last = 1f to 0f
            for (t in 0L..late + 700L step 30) {
                val now = Fades.cross(minOf(t, late), (t - late).coerceAtLeast(0), 550, byHand)
                assertTrue("a step at $t ms", kotlin.math.abs(now.first - last.first) < 0.1f && kotlin.math.abs(now.second - last.second) < 0.1f)
                assertTrue("louder than one song at $t ms", now.first * now.first + now.second * now.second < 1.001f)
                last = now
            }
            assertEquals(0f, last.first, 1e-3f); assertEquals(1f, last.second, 1e-3f)
        }
    }
}
