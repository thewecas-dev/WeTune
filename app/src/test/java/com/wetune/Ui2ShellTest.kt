package com.wetune

import com.wetune.ui2.BarGeometry
import com.wetune.ui2.BarMerge
import com.wetune.ui2.Nav2
import com.wetune.ui2.RoomSettle
import com.wetune.ui2.Route2
import com.wetune.ui2.SleepLeft
import com.wetune.ui2.ShellState
import com.wetune.ui2.SyncLine
import com.wetune.ui2.Tab2
import com.wetune.ui2.kit.SyncState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Ui2ShellTest {
    private val slop = 24f

    private fun BarMerge.State.go(vararg dy: Float) = dy.fold(this) { s, d -> BarMerge.scroll(s, d, 0f, slop) }

    @Test fun mergesAfterScrollingDownBySlop() {
        val s = BarMerge.State()
        assertFalse(s.go(-10f).merged) // a small nudge does nothing
        assertTrue(s.go(-10f, -15f).merged)
        assertTrue(s.go(-100f).merged)
    }

    @Test fun opensAgainAfterScrollingUpBySlop() {
        val merged = BarMerge.State().go(-100f)
        assertTrue(merged.go(10f).merged) // turning round restarts the run
        assertFalse(merged.go(10f, 15f).merged)
    }

    @Test fun jitterDoesNotFlip() {
        var s = BarMerge.State().go(-100f)
        repeat(20) { s = s.go(5f, -5f) }
        assertTrue(s.merged)
    }

    @Test fun pullPastTheTopOpens() {
        val merged = BarMerge.State().go(-100f)
        assertFalse(BarMerge.scroll(merged, 0f, 3f, slop).merged)
        assertEquals(merged, BarMerge.scroll(merged, 0f, 0f, slop)) // a step with no movement changes nothing
    }

    @Test fun geometryAtRestAlignsEdges() {
        val g = BarGeometry.at(448f, 0f)
        assertEquals(0f, g.mini.x); assertEquals(448f, g.mini.w); assertEquals(56f, g.mini.h) // as tall as the tabs: the navbar's twin
        assertEquals(64f, g.tabs.y) // 8 under the mini player
        assertEquals(448f - 56f - 8f, g.tabs.w) // stretched up to 8 before the circle
        assertEquals(448f, g.search.x + g.search.w) // the circle's right edge = the mini player's
    }

    @Test fun geometryMergedIsOneRow() {
        val g = BarGeometry.at(448f, 1f)
        assertEquals(56f, g.tabs.w)
        assertEquals(g.tabs.y, g.mini.y); assertEquals(56f, g.mini.h)
        assertEquals(64f, g.mini.x) // 8 after the circle
        assertEquals(g.search.x - 8f, g.mini.x + g.mini.w) // and 8 before search
    }

    @Test fun geometryMovesContinuously() {
        val a = BarGeometry.at(448f, 0.5f)
        assertEquals((448f - 64f + 56f) / 2, a.tabs.w, 0.01f) // halfway between stretched and circle
        assertEquals(56f, a.mini.h, 0.01f) // one height all the way
    }

    @Test fun searchStaysACircleTheFieldIsAtTheTop() {
        // 2026-12-11: the field moved to the top of Search; the row keeps its circle in every state
        listOf(0f, 0.5f, 1f).forEach { m -> assertEquals(56f, BarGeometry.at(448f, m).search.w); assertEquals(1f, BarGeometry.at(448f, m).search.alpha) }
        assertEquals(56f, BarGeometry.at(448f, 0f, compact = true).search.w)
    }

    @Test fun roomSettles() {
        assertTrue(RoomSettle.opens(0.47f, 0f, 3f)) // a slow drag from closed past 30% opens
        assertTrue(RoomSettle.opens(0.31f, 0f, 3f))
        assertFalse(RoomSettle.opens(0.25f, 0f, 3f))
        assertFalse(RoomSettle.opens(0.6f, 0f, 3f, wasOpen = true)) // from open, 30% down closes
        assertTrue(RoomSettle.opens(0.75f, 0f, 3f, wasOpen = true))
        assertFalse(RoomSettle.opens(0.95f, 3000f, 3f, wasOpen = true)) // a fling down closes from anywhere
        assertTrue(RoomSettle.opens(0.1f, -3000f, 3f)) // a fling up opens from anywhere
        assertFalse(RoomSettle.opens(0.9f, 3000f, 3f))
    }

    @Test fun eachTabKeepsItsStack() {
        val n = Nav2()
        n.push(Route2.Group("look", "Look"))
        n.select(Tab2.Library)
        assertEquals(Route2.Root(Tab2.Library), n.route)
        n.select(Tab2.Home)
        assertEquals(Route2.Group("look", "Look"), n.route)
        assertEquals(Nav2.Move.Tab, n.move)
        assertEquals(-1, n.tabStep)
    }

    @Test fun backPopsThenGoesHome() {
        val n = Nav2()
        n.select(Tab2.Library)
        n.push(Route2.Group("liked", "Liked songs"))
        assertTrue(n.back()); assertEquals(Route2.Root(Tab2.Library), n.route); assertEquals(Nav2.Move.Pop, n.move)
        assertTrue(n.back()); assertEquals(Tab2.Home, n.tab)
        assertFalse(n.canGoBack)
        assertFalse(n.back())
    }

    @Test fun searchRemembersWhereItCameFrom() {
        val n = Nav2()
        n.select(Tab2.Library)
        n.select(Tab2.Search)
        assertEquals(Tab2.Library, n.lastTab)
        n.select(Tab2.Search) // again: stays, lastTab kept
        assertEquals(Tab2.Library, n.lastTab)
        assertTrue(n.back())
        assertEquals(Tab2.Library, n.tab)
    }

    @Test fun leavingSearchForAnotherTabClearsItOnceOutOfSight() {
        val n = Nav2(); val home = n.route
        n.select(Tab2.Search); val search = n.route
        assertFalse(n.searchGone(home)); assertFalse(n.searchGone(search))
        n.push(Route2.Group("liked", "Liked songs")) // a result opened from Search: kept, and after Back
        assertFalse(n.searchGone(search)); assertFalse(n.searchGone(n.route))
        val result = n.route
        n.select(Tab2.Library) // from the result page
        assertFalse(n.searchGone(result)) // still sliding away
        assertTrue(n.searchGone(n.route))
        n.select(Tab2.Search); n.back()
        n.back() // Back out of Search
        assertEquals(Tab2.Library, n.tab)
        assertFalse(n.searchGone(search))
        n.select(Tab2.Search) // back mid-slide: kept
        assertFalse(n.searchGone(search))
    }

    @Test fun clearedSearchIsAsFirstOpened() {
        val s = ShellState()
        s.query = "abc"; s.submitted = "abc"; s.filter = "abc" to 2; s.results = "abc" to Triple(null, null, emptyMap())
        s.clearSearch()
        assertEquals("", s.query); assertEquals("", s.submitted); assertEquals("" to 0, s.filter); assertEquals(null, s.results)
    }

    @Test fun searchFieldOpensOnlyOnTheSearchPageItself() {
        val n = Nav2()
        assertFalse(n.onSearchPage)
        n.select(Tab2.Search)
        assertTrue(n.onSearchPage)
        n.push(Route2.Group("liked", "Liked songs")) // an album or artist opened from Search
        assertFalse(n.onSearchPage)
        assertTrue(n.back())
        assertTrue(n.onSearchPage) // Back: the field opens again
    }

    @Test fun reselectPopsToRootThenScrollsUp() {
        val n = Nav2()
        n.push(Route2.Group("a", "A")); n.push(Route2.Group("b", "B"))
        n.push(Route2.Group("b", "B")) // the same page twice is one entry
        assertEquals(3, n.stack(Tab2.Home).size)
        n.select(Tab2.Home)
        assertEquals(1, n.stack(Tab2.Home).size)
        val r = n.reselect
        n.select(Tab2.Home)
        assertEquals(r + 1, n.reselect)
    }

    @Test fun syncLine() {
        assertEquals(SyncState.Off, SyncLine.of(false, false, false, 0, null).first)
        assertEquals(SyncState.Syncing to "Syncing with YouTube Music…", SyncLine.of(true, false, true, 0, 3))
        assertEquals("1 change waiting to sync", SyncLine.of(true, false, false, 1, 3).second)
        assertEquals("Synced with YouTube Music · 2 min ago", SyncLine.of(true, false, false, 0, 2).second)
        assertEquals("Synced with YouTube Music · just now", SyncLine.of(true, false, false, 0, 0).second)
        assertEquals(SyncState.Off, SyncLine.of(true, true, false, 0, 1).first)
    }

    @Test fun sleepMinutesLeft() {
        val now = 1_000_000L
        assertEquals(null, SleepLeft.minutes(0, now)) // off
        assertEquals(null, SleepLeft.minutes(now, now)) // over
        assertEquals(1, SleepLeft.minutes(now + 1, now))
        assertEquals(30, SleepLeft.minutes(now + 30 * 60_000, now)) // just set
        // waiting for the next change always lands on the next minute, then on off
        var at = now + 1234; val ends = now + 3 * 60_000
        val seen = generateSequence(SleepLeft.minutes(ends, at)) { at += SleepLeft.next(ends, at); SleepLeft.minutes(ends, at) }.toList()
        assertEquals(listOf(3, 2, 1), seen)
    }
}
