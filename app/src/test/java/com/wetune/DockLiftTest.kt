package com.wetune

import com.wetune.ui2.DockLift
import org.junit.Assert.assertEquals
import org.junit.Test

/** The keyboard and the bottom row: a sheet's keyboard never moves it, a page's still does (2026-12-27, the user: New playlist pushed it up). */
class DockLiftTest {
    @Test fun aPagesKeyboardCarriesTheRowUpAndDown() {
        val d = DockLift()
        assertEquals(listOf(0, 300, 900, 400, 0), listOf(0, 300, 900, 400, 0).map { d.at(it, sheet = false) })
    }

    @Test fun aSheetsKeyboardLeavesTheRowWhileItOpensClosesAndSlidesAway() {
        val d = DockLift()
        d.at(0, false)
        val open = listOf(0, 300, 900, 900).map { d.at(it, sheet = true) }
        val closed = listOf(900, 500, 100, 0).map { d.at(it, sheet = false) } // the sheet is gone first, the keyboard after
        assertEquals(List(8) { 0 }, open + closed)
        assertEquals(300, d.at(300, false)) // then a page's field lifts it again
    }

    @Test fun aSheetOverATypingPageHoldsTheRowAndItNeverJumps() {
        val d = DockLift()
        d.at(900, false)
        assertEquals(900, d.at(900, true))
        assertEquals(400, d.at(400, true)) // the keyboard leaves under the sheet: the row follows it down
        assertEquals(0, d.at(0, true))
        assertEquals(0, d.at(900, true)) // the sheet's own field brings it back: the row stays
        assertEquals(0, d.at(900, false))
    }
}
