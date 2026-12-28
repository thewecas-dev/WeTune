package com.wetune

import com.wetune.ui2.Accent2
import com.wetune.ui2.Greeting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import androidx.compose.ui.graphics.luminance

class Ui2RedesignTest {
    @Test fun greetingFollowsTheHour() {
        assertEquals("Good morning", Greeting.of(5))
        assertEquals("Good morning", Greeting.of(11))
        assertEquals("Good afternoon", Greeting.of(12))
        assertEquals("Good evening", Greeting.of(17))
        assertEquals("Good evening", Greeting.of(2))
    }

    @Test fun greetingUsesTheFirstName() {
        assertEquals("Maya", Greeting.first("Maya Rao"))
        assertEquals("Ana", Greeting.first("  Ana "))
        assertNull(Greeting.first(null))
        assertNull(Greeting.first("  "))
    }

    @Test fun pageTintIsDeepInDarkAndPaleInLight() {
        assertTrue(Accent2.page(5f, dark = true).let { (it.red + it.green + it.blue) / 3 } < 0.2f)
        assertTrue(Accent2.page(5f, dark = false).let { (it.red + it.green + it.blue) / 3 } > 0.85f)
    }

    @Test fun lightModeKeepsTheCoverTint() {
        // the light page tint carries its hue (it was near white), and the light primary is the hue itself with the light ink at 4.5 : 1
        val pale = Accent2.page(5f, dark = false)
        assertTrue(maxOf(pale.red, pale.green, pale.blue) - minOf(pale.red, pale.green, pale.blue) > 0.1f)
        val ink = com.wetune.ui2.Light2.bg
        for (h in 0 until 360 step 5) {
            val p = Accent2.button(Accent2.page(h.toFloat(), dark = false), dark = false)!!
            val lo = p.luminance(); val hi = ink.luminance()
            assertTrue("hue $h", (hi + 0.05f) / (lo + 0.05f) >= 4.5f)
        }
        assertNull(Accent2.button(androidx.compose.ui.graphics.Color(0xFF808080), dark = false)) // grey: the plain ink
    }
}
