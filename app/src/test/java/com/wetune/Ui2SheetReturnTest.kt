package com.wetune

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composition
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import com.wetune.sources.Track
import com.wetune.ui2.Nav2
import com.wetune.ui2.Route2
import com.wetune.ui2.Tab2
import com.wetune.ui2.kit.Keep
import com.wetune.ui2.kit.Kept
import com.wetune.ui2.kit.SheetScope
import com.wetune.ui2.np.queueAt
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A page opened from a sheet: Back brings the sheet back (2026-12-17, the user). */
class Ui2SheetReturnTest {
    private val look = Route2.Group("look", "Look")
    private val login = Route2.Login
    private val nav = Nav2()
    private val sheet = SheetScope(nav.sheets)

    private fun openFromSheet(r: Route2) = sheet.openPage { nav.push(r) }

    @Test fun backFromThePageBringsTheSheetBackThenBackClosesIt() {
        nav.sheets.show {}
        sheet.push {} // a sub-page of the sheet
        val steps = nav.sheets.stack
        nav.sheets.art = "cover"
        openFromSheet(look)
        assertFalse(nav.sheets.isOpen)
        assertEquals(look, nav.route)
        nav.sheets.stack = emptyList(); nav.sheets.art = null // what the host does once it has slid away
        assertTrue(nav.back())
        assertEquals(Route2.Root(Tab2.Home), nav.route)
        assertTrue(nav.sheets.isOpen && nav.sheets.returning)
        assertEquals(steps, nav.sheets.stack) // the same steps, so each keeps its scroll
        assertEquals("cover", nav.sheets.art)
        sheet.pop() // Back: the sub-page first, then the sheet
        assertTrue(nav.sheets.isOpen)
        sheet.pop()
        assertFalse(nav.sheets.isOpen)
        assertFalse(nav.canGoBack)
    }

    @Test fun deeperPagesComeBackOneByOne() {
        nav.sheets.show {}
        openFromSheet(look)
        nav.push(login)
        nav.back()
        assertFalse(nav.sheets.isOpen) // the sign-in page wasn't opened from a sheet
        nav.sheets.show {}
        val second = nav.sheets.stack
        openFromSheet(login)
        nav.back()
        assertEquals(second, nav.sheets.stack)
        sheet.pop()
        nav.back()
        assertTrue(nav.sheets.isOpen) // and the first page's own sheet under it
    }

    @Test fun goingElsewhereDropsIt() {
        nav.sheets.show {}
        openFromSheet(look)
        nav.select(Tab2.Library)
        nav.select(Tab2.Home)
        assertEquals(look, nav.route)
        nav.back()
        assertFalse(nav.sheets.isOpen)

        nav.sheets.show {}
        openFromSheet(look)
        nav.leave() // Now Playing opened
        nav.back()
        assertFalse(nav.sheets.isOpen)
    }

    @Test fun aPageThatArrivesAfterTheUserLeftBringsNothingBack() {
        nav.sheets.show {}
        val from = nav.sheets.held() // Go to album: the link is looked up first
        nav.sheets.hide()
        nav.select(Tab2.Library)
        nav.sheets.opening(from) { nav.push(look) }
        nav.back()
        assertFalse(nav.sheets.isOpen)
    }

    @Test fun aPageNotOpenedFromASheetBringsNothingBack() {
        nav.sheets.show {}
        nav.sheets.hide()
        nav.push(look)
        nav.back()
        assertFalse(nav.sheets.isOpen)
    }

    @Test fun aGoneSubjectIsSkipped() {
        var there = true
        nav.sheets.show(valid = { there }) {}
        openFromSheet(look)
        there = false
        assertTrue(nav.back()) // the page still closes
        assertFalse(nav.sheets.isOpen)
    }

    @Test fun nowPlayingIsPutBackUnderItsSheet() {
        var playing = true
        var opened = 0
        nav.sheets.place = { { if (playing) opened++; playing } }
        nav.sheets.show {}
        openFromSheet(look)
        nav.back()
        assertEquals(1, opened)
        assertTrue(nav.sheets.isOpen)
        openFromSheet(look)
        playing = false // nothing to show the room for: no sheet over the wrong place
        nav.back()
        assertFalse(nav.sheets.isOpen)
    }

    @Test fun theQueueSheetFindsItsSongAgain() {
        fun t(id: String) = Track("yt", id, id, "")
        val q = listOf(t("a"), t("b"), t("a"))
        assertEquals(2, queueAt(q, t("a").id, 2)) // queued twice: its own copy
        assertEquals(1, queueAt(q, t("b").id, 2)) // it moved
        assertEquals(-1, queueAt(q, t("c").id, 0))
    }

    private object Nodes : AbstractApplier<Unit>(Unit) {
        override fun insertTopDown(index: Int, instance: Unit) {}
        override fun insertBottomUp(index: Int, instance: Unit) {}
        override fun remove(index: Int, count: Int) {}
        override fun move(from: Int, to: Int, count: Int) {}
        override fun onClear() {}
    }

    /** The scroll a sheet (or the room) had survives leaving the screen, only while its [Kept] is held. */
    @Test fun keptStateComesBack() = runBlocking {
        val clock = BroadcastFrameClock()
        val recomposer = Recomposer(coroutineContext + clock)
        val job = launch(clock, CoroutineStart.UNDISPATCHED) { recomposer.runRecomposeAndApplyChanges() }
        val first = Kept()
        var kept by mutableStateOf<Kept?>(first)
        var scroll: MutableIntState? = null
        val comp = Composition(Nodes, recomposer)
        comp.setContent { kept?.let { k -> Keep(k) { scroll = rememberSaveable { mutableIntStateOf(0) } } } }
        suspend fun show(k: Kept?) {
            kept = k
            Snapshot.sendApplyNotifications()
            repeat(5) { yield(); clock.sendFrame(0L) }
        }
        scroll!!.intValue = 420
        show(null)
        scroll = null
        show(first)
        assertEquals(420, scroll!!.intValue)
        show(null)
        show(Kept())
        assertEquals(0, scroll!!.intValue)
        comp.dispose()
        recomposer.cancel()
        job.cancelAndJoin()
    }
}
