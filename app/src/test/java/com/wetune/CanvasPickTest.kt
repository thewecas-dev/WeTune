package com.wetune

import com.wetune.ui.player.canvasPick
import org.junit.Assert.assertEquals
import org.junit.Test

/** The Canvas switch's choice → whose Canvas plays (the player and the selected segment both use [canvasPick]). */
class CanvasPickTest {
    @Test fun bothFollowTheChoice() {
        assertEquals("apple", canvasPick("apple", spotify = true, apple = true))
        assertEquals("spotify", canvasPick("spotify", spotify = true, apple = true))
    }

    @Test fun oneFallsBackToWhatTheSongHas() {
        assertEquals("spotify", canvasPick("apple", spotify = true, apple = false))
        assertEquals("apple", canvasPick("spotify", spotify = false, apple = true))
        assertEquals(null, canvasPick("apple", spotify = false, apple = false))
    }
}
