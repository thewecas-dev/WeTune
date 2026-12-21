package com.wetune

import androidx.compose.ui.unit.dp
import com.wetune.ui2.CornerSource
import com.wetune.ui2.ScreenCorner
import com.wetune.ui2.Shape2
import org.junit.Assert.assertEquals
import org.junit.Test

class Ui2ShapeTest {
    @Test fun innerIsOuterMinusGap() {
        assertEquals(24f, Shape2.concentric(40.dp, 16.dp).value) // mini player in a 40 dp screen
        assertEquals(16f, Shape2.concentric(24.dp, 8.dp).value)
        assertEquals(24f, Shape2.concentric(28.dp, 4.dp).value) // the tabs' selected segment
    }

    @Test fun neverBelowTheFloor() {
        assertEquals(4f, Shape2.concentric(12.dp, 8.dp).value) // the Shape board's tag: 12 − 8 = 4
        assertEquals(4f, Shape2.concentric(10.dp, 16.dp).value)
        assertEquals(4f, Shape2.card(0.dp).value)
    }

    @Test fun freeCoversTakeASixthClamped() {
        assertEquals(8f, Shape2.cover(48.dp).value)
        assertEquals(4f, Shape2.cover(12.dp).value)
        assertEquals(24f, Shape2.cover(300.dp).value)
        assertEquals(16f, Shape2.cover(96.dp).value)
    }

    @Test fun nestedSmallCoversTakeTheSixthNotConcentric() {
        // the mini player at a 46 screen: card 30; concentric would give its 48 cover 22 (nearly round)
        val card = Shape2.card(46.dp)
        assertEquals(22f, Shape2.concentric(card, 8.dp).value)
        assertEquals(8f, Shape2.cover(48.dp).value) // what it uses
        assertEquals(40f / 6, Shape2.cover(40.dp).value, 0.001f) // merged into the row: 40 cover
        assertEquals(64f / 6, Shape2.cover(64.dp).value, 0.001f) // the song sheet header
    }

    @Test fun cornerFallbackOrder() {
        // a pick overrides whatever the device says
        ScreenCorner.resolve(40, 99, 77, 3f).let { assertEquals(40f, it.dp); assertEquals(CornerSource.Picked, it.source) }
        // 0 = device: the RoundedCorner API first
        ScreenCorner.resolve(0, 120, 90, 3f).let { assertEquals(40f, it.dp); assertEquals(CornerSource.Device, it.source) }
        // then the system dimen
        ScreenCorner.resolve(0, 0, 90, 3f).let { assertEquals(30f, it.dp); assertEquals(CornerSource.System, it.source) }
        // a phone that reports nothing (the realme): the fallback
        ScreenCorner.resolve(0, 0, 0, 2.25f).let { assertEquals(ScreenCorner.FALLBACK, it.dp); assertEquals(CornerSource.Fallback, it.source) }
    }
}
