package com.wetune

import androidx.compose.ui.unit.dp
import com.wetune.ui2.Shape2
import com.wetune.ui2.kit.SheetDims
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Settings › Screen corner reaches the sheets and the switch. */
class Ui2CornerFollowTest {
    private val h = 28.dp; private val pad = 4.dp; private val knob = 20.dp

    @Test fun sheetFollowsTheSetting() {
        assertNotEquals(SheetDims.corner(46.dp), SheetDims.corner(24.dp))
        assertEquals(46.dp - SheetDims.EDGE, SheetDims.corner(46.dp))
        assertEquals(46.dp - SheetDims.EDGE - SheetDims.INSET, SheetDims.inner(46.dp))
    }

    @Test fun switchIsACapsuleOnRoundScreensAndSquarerOnSquareOnes() {
        assertEquals(h / 2, Shape2.switchTrack(46.dp, h)) // round screen: a capsule
        assertEquals(knob / 2, Shape2.switchKnob(46.dp, h, pad, knob))
        val small = Shape2.switchTrack(30.dp, h)
        assertTrue(small < h / 2) // 30 − 16 − 12 → the floor
        assertEquals(Shape2.FLOOR, small)
        assertNotEquals(Shape2.switchTrack(46.dp, h), small)
        assertTrue(Shape2.switchKnob(30.dp, h, pad, knob) <= small)
    }
}
