package com.wetune

import com.wetune.ui2.np.NpControls
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Capsule / Split: Previous / Next and the dock's Audio look alike (the visible pill and the icon); Like and More by the title are smaller (2026-12-17, the user). */
class NpCapsuleSizesTest {
    @Test fun transportMatchesTheDockAndLikeMoreAreSmaller() {
        val w = 469f
        val audio = NpControls.rest(NpControls.Style.Capsule, w, 1)
        assertEquals(44f, NpControls.SMALL, 0f)
        assertTrue(NpControls.SMALL + NpControls.BETWEEN >= NpControls.TOUCH) // two 48 targets on their middles never meet
        // the visible pill: the same width and height for Previous · Next (SIDE) and Audio's slot
        assertEquals(NpControls.SIDE, audio.w, 0f)
        assertEquals(NpControls.SIDE, audio.h, 0f)
        val end = NpControls.splitEnds(w, 0)
        assertEquals(NpControls.SIDE, end.w, 0f); assertEquals(NpControls.SIDE, end.h, 0f)
        // the same full-pill corner
        assertEquals(NpControls.pill(NpControls.SIDE), NpControls.pill(audio.h), 0f)
        // one icon size for all of them (the transport's 24)
        assertEquals(com.wetune.ui2.kit.Ctl.ICON.value, NpControls.ICON, 0f)
    }
}
