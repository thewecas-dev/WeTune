package com.wetune

import androidx.compose.ui.graphics.Color
import com.wetune.ui2.BarGeometry
import com.wetune.ui2.kit.Icons2
import com.wetune.ui2.kit.heroLabel
import org.junit.Assert.assertEquals
import org.junit.Test

class Ui2PhaseFiveFixTest {
    @Test fun theRowSharesOneCorner() {
        assertEquals(28f, BarGeometry.corner(46f), 0.001f) // a capsule, inside the screen's concentric 30
        assertEquals(24f, BarGeometry.corner(40f), 0.001f) // a flatter screen holds it down: 40 − 16
        assertEquals(4f, BarGeometry.corner(0f), 0.001f) // a square screen: the floor
    }

    @Test fun heroLabelSaysWhatTheSongIsDoing() {
        val accent = Color(0xFF88CCEE)
        val quiet = Color.Gray
        assertEquals("Playing now", heroLabel(true, accent, quiet).second)
        assertEquals(accent, heroLabel(true, accent, quiet).third)
        val paused = heroLabel(false, accent, quiet)
        assertEquals("Paused", paused.second)
        assertEquals(Icons2.Pause, paused.first) // a still mark, not the playing bars
        assertEquals(quiet, paused.third)
        assertEquals("Continue where you left off", heroLabel(null, accent, quiet).second)
        assertEquals(accent, heroLabel(null, accent, quiet).third) // the Continue strip's lead line
    }
}
