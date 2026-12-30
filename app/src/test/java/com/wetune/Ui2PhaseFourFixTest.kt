package com.wetune

import androidx.compose.ui.unit.dp
import com.wetune.ui2.Back2
import com.wetune.ui2.BarGeometry
import com.wetune.ui2.Route2
import com.wetune.ui2.Shape2
import com.wetune.ui2.Tab2
import com.wetune.ui2.barTitle
import com.wetune.ui2.plain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The fixes from the phase 4 phone check: corner caps, the compact navbar, Back order, plain pages. */
class Ui2PhaseFourFixTest {
    @Test fun smallCardsNeverReadAsPills() {
        val screen = 46.dp // card = 30
        assertEquals(16f, Shape2.card(screen, 64.dp).value) // speed dial: 64 tall → a quarter
        assertEquals(22f, Shape2.card(screen, 88.dp).value) // Library entry tile
        assertEquals(14f, Shape2.card(screen, 56.dp).value) // segmented control, field, toast
        assertEquals(28f, Shape2.card(screen, 112.dp).value) // mood tile
        assertEquals(30f, Shape2.card(screen, 200.dp).value) // a big card keeps the concentric corner
        assertEquals(4f, Shape2.card(screen, 8.dp).value) // never under the floor
        assertEquals(4f, Shape2.card(0.dp, 64.dp).value) // a square screen: the floor
    }

    @Test fun artInASmallCardStaysConcentricWhereTheyAgree() {
        // the speed dial's 48 art, 8 in from its 64 card: capped card 16 − 8 = 8 = the sixth rule
        assertEquals(Shape2.cover(48.dp), Shape2.concentric(Shape2.card(46.dp, 64.dp), 8.dp))
    }

    @Test fun compactIsOneRowWithSearchOnTheRight() {
        val g = BarGeometry.at(448f, 0f, compact = true, tabs = 2)
        assertEquals(104f, g.tabs.w) // two 48 cells + 4 in at each end: every tab stays
        assertEquals(0f, g.tabs.x)
        assertEquals(448f, g.search.x + g.search.w) // search on the right
        assertEquals(112f, g.mini.x); assertEquals(g.search.x - 8f, g.mini.x + g.mini.w) // the mini player between, 8 apart
        assertEquals(g.tabs.y, g.mini.y); assertEquals(g.tabs.y, g.search.y); assertEquals(56f, g.mini.h)
        assertEquals(56f, BarGeometry.height(compact = true, song = true))
    }

    @Test fun compactNeverMerges() {
        assertEquals(BarGeometry.at(448f, 0f, compact = true), BarGeometry.at(448f, 1f, compact = true))
    }

    @Test fun stretchedIsUnchanged() {
        assertEquals(BarGeometry.at(448f, 0.3f), BarGeometry.at(448f, 0.3f, compact = false))
    }

    @Test fun backOrder() {
        assertEquals(Back2.Step.Room, Back2.step(roomOpen = true, standby = false, focused = true, canGoBack = true))
        assertEquals(Back2.Step.None, Back2.step(roomOpen = true, standby = true, focused = false, canGoBack = true)) // Standby's own Back
        assertEquals(Back2.Step.Field, Back2.step(roomOpen = false, standby = false, focused = true, canGoBack = true))
        assertEquals(Back2.Step.Page, Back2.step(roomOpen = false, standby = false, focused = false, canGoBack = true))
        assertEquals(Back2.Step.None, Back2.step(roomOpen = false, standby = false, focused = false, canGoBack = false))
    }

    @Test fun keyboardDownDropsFocusSoTheNextBackLeaves() {
        assertTrue(Back2.dropFocus(wasUp = true, up = false, focused = true)) // the system's Back hid the keyboard
        assertFalse(Back2.dropFocus(wasUp = false, up = false, focused = true)) // focus taken before the keyboard shows
        assertFalse(Back2.dropFocus(wasUp = false, up = true, focused = true))
        assertFalse(Back2.dropFocus(wasUp = true, up = false, focused = false))
        // Search typing: Back 1 hides the keyboard and drops focus together, Back 2 leaves Search
        val focused = !Back2.dropFocus(true, false, true)
        assertEquals(Back2.Step.Page, Back2.step(false, false, focused, true))
    }

    @Test fun plainPagesAreTheSettingsGroups() {
        assertTrue(Route2.Group("look", "Look").plain)
        assertTrue(Route2.Group("about", "About").plain)
        assertFalse(Route2.Group("history", "History").plain) // song rows with covers
        assertFalse(Route2.Group("liked", "Liked songs").plain)
        assertFalse(Route2.Root(Tab2.Home).plain)
    }

    /** Every pushed page has its title once: in the title bar's row, or on its picture. */
    @Test fun pagesWithoutAPictureHaveTheirTitleInTheBar() {
        for (r in listOf("look", "playback", "account", "storage", "about").map { Route2.Group(it, it) } +
            listOf(Route2.Month(java.time.YearMonth.of(2026, 12)), Route2.Year(java.time.Year.of(2026)), Route2.Login, Route2.SpotifyLogin)) assertTrue("$r", r.barTitle)
        for (r in Tab2.entries.map { Route2.Root(it) } + listOf(Route2.Group("history", "History"), Route2.Group("liked", "Liked songs"), Route2.Moods, Route2.Ten(java.time.Year.of(2026)))) assertFalse("$r", r.barTitle)
    }
}
