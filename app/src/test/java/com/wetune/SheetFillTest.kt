package com.wetune

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import com.wetune.ui.contrast
import com.wetune.ui2.Dark2
import com.wetune.ui2.Light2
import com.wetune.ui2.kit.Mesh
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The tiles and groups in bottom sheets: quieter than the app's fill, pressed still clear, ink readable on the gradient. */
class SheetFillTest {
    @Test fun quieterThanTheAppsFillAndPressedStillShows() {
        for (c in listOf(Dark2, Light2)) {
            val s = c.inSheet()
            assertTrue(s.fill.alpha in 0.03f..c.fill.alpha * 0.7f)
            assertEquals(c.fillPressed, s.fillPressed)
            assertTrue(s.fillPressed.alpha >= 2f * s.fill.alpha)
            assertEquals(c.separator, s.separator)
        }
    }

    @Test fun titleInkReadsOnTheGradientInBothThemes() {
        for (c in listOf(Dark2, Light2)) for (rgb in listOf(0xFFFFFF, 0x000000, 0xFFEB3B, 0xC62828, 0x1565C0, 0x2E7D32)) {
            val pal = Mesh.palette(IntArray(256) { (0xFF shl 24) or rgb }, 16, 16, c.dark)
            for (p in pal) {
                val ground = c.inSheet().fill.compositeOver(Color(p))
                assertTrue("dark=${c.dark} #${rgb.toString(16)}", contrast(c.text, ground) >= 4.5f)
            }
        }
    }
}
