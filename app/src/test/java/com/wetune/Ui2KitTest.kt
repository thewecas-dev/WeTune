package com.wetune

import androidx.compose.ui.graphics.toArgb
import com.wetune.ui2.Accent2
import com.wetune.ui2.ScreenCorner
import com.wetune.ui2.kit.SheetDrag
import com.wetune.ui2.kit.Swipe
import com.wetune.ui2.kit.Swipe.Act
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Ui2KitTest {
    private val reach = 96f

    @Test fun swipeRightIsPlayNextLeftIsLike() {
        assertEquals(Act.PlayNext, Swipe.act(96f, reach, edit = false))
        assertEquals(Act.PlayNext, Swipe.act(140f, reach, edit = false))
        assertEquals(Act.Like, Swipe.act(-96f, reach, edit = false))
        assertEquals(Act.None, Swipe.act(95f, reach, edit = false)) // short of the threshold: nothing
        assertEquals(Act.None, Swipe.act(-50f, reach, edit = false))
        assertEquals(Act.None, Swipe.act(0f, reach, edit = false))
    }

    @Test fun editModeLeftRemovesRightDoesNothing() {
        assertEquals(Act.Remove, Swipe.act(-100f, reach, edit = true))
        assertEquals(Act.None, Swipe.act(200f, reach, edit = true))
        assertEquals(0f, Swipe.drag(0f, 40f, reach, edit = true)) // the row won't even move right
        assertEquals(-40f, Swipe.drag(0f, -40f, reach, edit = true))
    }

    @Test fun dragResistsPastTheThresholdAndStopsAtOneAndAHalf() {
        assertEquals(50f, Swipe.drag(0f, 50f, reach, edit = false)) // 1:1 before it
        assertEquals(100f + 10f * Swipe.RESIST, Swipe.drag(100f, 10f, reach, edit = false), 0.001f) // a third past it
        assertEquals(reach * Swipe.MAX, Swipe.drag(reach * Swipe.MAX, 500f, reach, edit = false))
        assertEquals(-reach * Swipe.MAX, Swipe.drag(-reach * Swipe.MAX, -500f, reach, edit = false))
    }

    @Test fun oneTickWhenCrossingEitherWay() {
        assertTrue(Swipe.crossed(90f, 100f, reach))
        assertTrue(Swipe.crossed(100f, 90f, reach))
        assertTrue(Swipe.crossed(-90f, -96f, reach))
        assertFalse(Swipe.crossed(100f, 120f, reach))
        assertFalse(Swipe.crossed(10f, 60f, reach))
    }

    @Test fun sheetClosesPastAThirdOrOnAFling() {
        assertTrue(SheetDrag.closes(301f, 900f, 0f, 3f))
        assertFalse(SheetDrag.closes(299f, 900f, 0f, 3f))
        assertTrue(SheetDrag.closes(20f, 900f, 1200f * 3f + 1f, 3f))
        assertFalse(SheetDrag.closes(20f, 900f, 1000f, 3f))
    }

    @Test fun miniLineAccentFollowsTheFrostTint() {
        // a dark yellow page tint gives a yellow accent; the neutral frosts (dark #1C1C1E, light white) give none (ink instead)
        val y = Accent2.ofTint(Accent2.page(50f, dark = true).toArgb(), dark = true)!!
        assertEquals(50f, Accent2.hue(y.toArgb()), 8f)
        assertEquals(null, Accent2.ofTint(0xFF1C1C1E.toInt(), dark = true))
        assertEquals(null, Accent2.ofTint(0xFFFFFFFF.toInt(), dark = false))
    }

    @Test fun accentKeepsOnlyTheHue() {
        assertEquals(0f, Accent2.hue(0xFFFF0000.toInt()), 0.01f)
        assertEquals(120f, Accent2.hue(0xFF00FF00.toInt()), 0.01f)
        assertEquals(240f, Accent2.hue(0xFF0000FF.toInt()), 0.01f)
        assertEquals(0f, Accent2.hue(0xFF808080.toInt()), 0.01f) // grey: no hue
    }

    @Test fun fallbackCornerIsTheUsersMatch() = assertEquals(46f, ScreenCorner.FALLBACK)
}
