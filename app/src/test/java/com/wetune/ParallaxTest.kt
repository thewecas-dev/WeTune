package com.wetune

import com.wetune.ui.player.Parallax
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ParallaxTest {
    private val span = 1029f // the lid's top on the 501 × 1113 dp phone

    @Test fun roomTravelsTheWholeSpan() {
        assertEquals(span, Parallax.room(span, 0f), 0.01f)
        assertEquals(0f, Parallax.room(span, 1f), 0.01f)
        assertEquals(span / 2f, Parallax.room(span, 0.5f), 0.01f)
    }

    @Test fun rowDriftsAtAThird() {
        assertEquals(0f, Parallax.row(span, 0f), 0.01f)
        assertEquals(-308.7f, Parallax.row(span, 1f), 0.01f)
    }

    @Test fun railStaysOnTheLid() {
        // row + navbar move together by exactly the room's travel, so the navbar keeps its 8 dp above the lid
        for (p in listOf(0f, 0.25f, 0.5f, 0.9f, 1f)) {
            val lidTop = Parallax.room(span, p)
            val navBottom = span - 8f + Parallax.row(span, p) + Parallax.dock(span, p)
            assertEquals(lidTop - 8f, navBottom, 0.01f)
        }
    }

    @Test fun ownPartsFadeInLate() {
        assertEquals(0f, Parallax.fadeIn(0.3f), 0f)
        assertEquals(0f, Parallax.fadeIn(0.55f), 0f)
        assertEquals(0.5f, Parallax.fadeIn(0.775f), 0.001f)
        assertEquals(1f, Parallax.fadeIn(1f), 0f)
    }

    @Test fun releaseSettlesByFlingThenNearerEnd() {
        assertTrue(Parallax.opens(-900f, 0.1f)) // flung up
        assertFalse(Parallax.opens(900f, 0.9f)) // flung down
        assertTrue(Parallax.opens(-100f, 0.6f))
        assertFalse(Parallax.opens(100f, 0.4f))
        assertFalse(Parallax.opens(-799f, 0.4f))
    }
}
