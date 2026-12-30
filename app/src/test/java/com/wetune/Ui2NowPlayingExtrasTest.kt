package com.wetune

import com.wetune.ui2.SideSwipe
import com.wetune.ui2.kit.Swipe
import com.wetune.ui2.np.NpBits
import com.wetune.ui2.np.queueSwipe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Ui2NowPlayingExtrasTest {
    // ---- sideways song swipes (cover, mini player) ----

    @Test fun aSwipeLocksOnlyWhenMostlySideways() {
        assertFalse(SideSwipe.locks(5f, 0f, 8f)) // under the slop
        assertTrue(SideSwipe.locks(12f, 2f, 8f))
        assertTrue(SideSwipe.locks(-12f, 2f, 8f))
        assertFalse(SideSwipe.locks(12f, 10f, 8f)) // diagonal: left to the vertical drag
    }

    @Test fun skipNeedsTheReachOrAFlickTheSameWay() {
        assertEquals(1, SideSwipe.skip(-100f, 0f, 90f, 500f, 16f)) // left = next
        assertEquals(-1, SideSwipe.skip(100f, 0f, 90f, 500f, 16f)) // right = previous
        assertEquals(0, SideSwipe.skip(-50f, 0f, 90f, 500f, 16f))
        assertEquals(1, SideSwipe.skip(-30f, -900f, 90f, 500f, 16f)) // a flick
        assertEquals(0, SideSwipe.skip(-30f, 900f, 90f, 500f, 16f)) // flicked back the other way
        assertEquals(0, SideSwipe.skip(-10f, -900f, 90f, 500f, 16f)) // too short to count
        assertEquals(0, SideSwipe.skip(0f, 900f, 90f, 500f, 16f))
    }

    // ---- the queue's swipe ----

    @Test fun queueSwipeRightPlaysNextLeftRemoves() {
        assertEquals(Swipe.Act.PlayNext, NpBits.queueSwipe(100f, 96f, true))
        assertEquals(Swipe.Act.Remove, NpBits.queueSwipe(-100f, 96f, true))
        assertEquals(Swipe.Act.None, NpBits.queueSwipe(-100f, 96f, false)) // the playing song stays
        assertEquals(Swipe.Act.None, NpBits.queueSwipe(50f, 96f, true))
    }

    // ---- the quality pill ----

    @Test fun qualityBadgeFromTheStreamLabel() {
        assertEquals("HI-RES", NpBits.qualityBadge("FLAC · 24-bit · 96 kHz"))
        assertEquals("HI-RES", NpBits.qualityBadge("FLAC · 16-bit · 96 kHz"))
        assertEquals("LOSSLESS", NpBits.qualityBadge("FLAC · 16-bit · 44.1 kHz"))
        assertEquals("LOSSLESS", NpBits.qualityBadge("ALAC · 16-bit"))
        assertEquals("HQ", NpBits.qualityBadge("AAC · 320 kbps"))
        assertEquals("HQ", NpBits.qualityBadge("Opus · 256 kbps"))
        assertEquals("SQ", NpBits.qualityBadge("Opus · 160 kbps"))
        assertEquals("SQ", NpBits.qualityBadge("AAC"))
    }

    // ---- the best part ----

    @Test fun bestSpanIsTheStretchAsFractions() {
        assertEquals(0.25f to 0.5f, NpBits.bestSpan(60_000, 120_000, 240_000))
        assertEquals(0.9f to 1f, NpBits.bestSpan(216_000, 300_000, 240_000)) // held to the song
        assertNull(NpBits.bestSpan(60_000, 120_000, 0)) // length unknown
        assertNull(NpBits.bestSpan(120_000, 120_000, 240_000)) // empty
    }

    private fun assertEquals(expected: Int, actual: Int, delta: Int) = assertTrue("$actual vs $expected", kotlin.math.abs(expected - actual) <= delta)
}
