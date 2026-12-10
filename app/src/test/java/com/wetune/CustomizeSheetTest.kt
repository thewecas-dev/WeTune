package com.wetune

import com.wetune.ui.player.CustomizeSurface
import com.wetune.ui.player.settleTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomizeSheetTest {
    // top edges in px: Peek, Half (half the screen; there is no Full)
    private val anchors = floatArrayOf(900f, 500f)

    @Test fun letGoSettlesOnTheNearestHeight() {
        assertEquals(0, settleTarget(800f, 0f, anchors))
        assertEquals(1, settleTarget(560f, 0f, anchors))
        assertEquals(1, settleTarget(500f, 0f, anchors))
    }

    @Test fun aFlingCarriesItOn() {
        assertEquals(1, settleTarget(800f, -4000f, anchors)) // up fast from near Peek: Half
        assertEquals(0, settleTarget(520f, 4000f, anchors)) // down fast from near Half: Peek
        assertEquals(1, settleTarget(500f, -9000f, anchors)) // up hard at Half: stays at Half, never past it
    }

    @Test fun everySurfaceHasGroupsAndNoKeyIsShared() {
        // one to five chips a surface, each named once; a group holds three options or more on average, unless the whole
        // surface is small (six options or fewer, as Standby), where two fuller groups beat four thin ones
        CustomizeSurface.entries.forEach {
            assertTrue(it.groups.size in 1..5 && it.groups.size == it.groups.toSet().size)
            assertTrue(it.name, it.keys.size <= 6 || it.keys.size / it.groups.size >= 3)
        }
        val keys = CustomizeSurface.entries.flatMap { it.keys }
        assertEquals(keys.size, keys.toSet().size)
        // the Look, the card switch and Standby's low power are on their surfaces; the title wears the sung colour
        assertTrue("np2_look" in CustomizeSurface.NowPlaying.keys && "np2_card_on" in CustomizeSurface.NowPlaying.keys)
        assertTrue("aod_low_power" in CustomizeSurface.Standby.keys && "lyrics_sung" in CustomizeSurface.Lyrics.keys)
        assertEquals(3, CustomizeSurface.entries.size)
    }
}
