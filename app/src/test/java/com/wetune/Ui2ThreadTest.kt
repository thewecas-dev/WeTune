package com.wetune

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import com.wetune.sources.Card
import com.wetune.ui2.CoverThread
import com.wetune.ui2.Origin
import com.wetune.ui2.Route2
import com.wetune.ui2.Thread2
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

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

    /** From the tap to the landing exactly one of tile, copy and header has the cover, and every flight starts on its tile, also after another one. */
    @Test fun oneCoverFromTheTapToTheLanding() {
        val at = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(LayoutCoordinates::class.java)) { _, m, _ -> if (m.name == "isAttached") true else Rect(0f, 0f, 48f, 48f) } as LayoutCoordinates
        val thread = CoverThread().apply { rowFrame = at }
        for (id in listOf("a", "b")) {
            val key = Thread2.key(id, "tab:Home")
            val page = Route2.Collection(Card(id, id, "Album", null), Origin("tab:Home", 48f, 8f))
            thread.open(page)
            assertNull("no tile: no flight, the header has its cover", thread.draws(key))
            thread.tiles[key] = at
            thread.open(page)
            assertEquals("the first frame, before the copy has its picture", Thread2.Draws.Tile, thread.draws(key))
            assertEquals("on the tile, not where the last flight ended", 0f, thread.openT, 0f)
            thread.openArt = true
            assertEquals(Thread2.Draws.Copy, thread.draws(key))
            assertNull("another page's cover is its own", thread.draws(Thread2.key(id, "tab:Library")))
            runBlocking { thread.opening!!.t.snapTo(1f) }
            thread.openShown = true
            assertEquals(Thread2.Draws.Header, thread.draws(key))
            thread.opened()
            assertNull("landed or cancelled: the page has its cover", thread.draws(key))
        }
        thread.enabled = false // reduced motion
        thread.open(Route2.Collection(Card("a", "a", "Album", null), Origin("tab:Home", 48f, 8f)))
        assertNull(thread.opening)
    }
}
