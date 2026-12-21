package com.wetune

import androidx.compose.ui.geometry.Rect
import com.wetune.ui2.Thread2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Ui2ThreadTest {
    @Test fun keysMatchOnlyTheTileItCameFrom() {
        val header = Thread2.key("MPREb_leo", "tab:Home") // opened from Home
        assertEquals(header, Thread2.key("MPREb_leo", "tab:Home")) // Back: Home's tile matches
        assertNotEquals(header, Thread2.key("MPREb_leo", "tab:Library")) // the same album on Library never glides on a tab switch
        assertNotEquals(header, Thread2.key("MPREb_jailer", "tab:Home"))
    }

    @Test fun cornerFollowsTheSizeBetweenBothEnds() {
        // a 48 tile (8) growing into a 432 framed header (22)
        assertEquals(8f, Thread2.corner(48f, 48f, 8f, 432f, 22f), 0.001f)
        assertEquals(22f, Thread2.corner(432f, 48f, 8f, 432f, 22f), 0.001f)
        assertEquals(15f, Thread2.corner(240f, 48f, 8f, 432f, 22f), 0.001f) // halfway in size, halfway in corner
        // past either end it holds (a spring's settle, a header a few dp off the estimate)
        assertEquals(22f, Thread2.corner(440f, 48f, 8f, 432f, 22f), 0.001f)
        assertEquals(8f, Thread2.corner(40f, 48f, 8f, 432f, 22f), 0.001f)
        // shrinking works the same way round (header → mini player), and equal sizes don't divide by zero
        assertEquals(15f, Thread2.corner(240f, 432f, 22f, 48f, 8f), 0.001f)
        assertEquals(5f, Thread2.corner(48f, 48f, 9f, 48f, 5f), 0.001f)
    }

    @Test fun flyingCoverFollowsProgress() {
        val mini = Rect(16f, 900f, 64f, 948f)
        val np = Rect(24f, 200f, 456f, 632f)
        assertEquals(mini, Thread2.at(mini, np, 0f))
        assertEquals(np, Thread2.at(mini, np, 1f))
        val half = Thread2.at(mini, np, 0.5f)
        assertEquals(20f, half.left, 0.001f)
        assertEquals(550f, half.top, 0.001f)
        assertEquals(240f, half.width, 0.001f) // the size moves with the position, one object
    }

    @Test fun flightLandsOnlyOnAPlayedSong() {
        val album = setOf("a", "b", "c")
        assertFalse(Thread2.lands(null, album)) // nothing playing yet: wait
        assertFalse(Thread2.lands("old", album)) // still the previous song
        assertTrue(Thread2.lands("b", album)) // shuffle may start anywhere in it
    }
}
