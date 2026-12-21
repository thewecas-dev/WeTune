package com.wetune

import com.wetune.ui2.BarGeometry
import com.wetune.ui2.kit.MINI_MAX
import com.wetune.ui2.np.NpControls
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The navbar's mini player takes all the room left, up to [MINI_MAX]; wider, the row stays centred (2026-12-17, the user). Widths are the screen's; the row gets 32 less. */
class Ui2MiniWidthTest {
    private val max = MINI_MAX.value
    private val rows = listOf(320f, 360f, 412f, 501f, 600f, 840f, 1113f).map { it - 32f } // the last: the phone in landscape

    @Test fun fillsItsRowUpToTheMax() = rows.forEach { w ->
        for (compact in listOf(false, true)) for (m in listOf(0f, 1f)) {
            val g = BarGeometry.row(w, m, compact)
            val at = "$w compact=$compact merge=$m"
            val inRow = compact || m == 1f
            val rest = if (inRow) w - g.tabs.w - g.search.w - 2 * BarGeometry.GAP else w
            assertEquals(at, minOf(max, rest), g.mini.w, 0.01f)
            val left = minOf(g.mini.x, g.tabs.x); val right = maxOf(g.mini.x + g.mini.w, g.search.x + g.search.w)
            assertEquals("$at centred", left, w - right, 0.01f)
            if (g.mini.w < max) assertEquals("$at edge to edge", 0f, left, 0.01f)
            if (inRow) { // one gap either side, whatever the width
                assertEquals(at, g.tabs.x + g.tabs.w + BarGeometry.GAP, g.mini.x, 0.01f)
                assertEquals(at, g.mini.x + g.mini.w + BarGeometry.GAP, g.search.x, 0.01f)
            } else { // two rows: the same outer edges
                assertEquals(at, g.mini.x, g.tabs.x, 0.01f)
                assertEquals(at, g.mini.x + g.mini.w, g.search.x + g.search.w, 0.01f)
            }
        }
    }

    /** Scrolling moves every piece steadily from one state to the other: never a jump, never past the max. */
    @Test fun theMergeNeverJumps() = rows.forEach { w ->
        val steps = (0..100).map { BarGeometry.row(w, it / 100f) }
        steps.forEach { assertTrue("$w", it.mini.w <= max + 0.01f) }
        for (edge in listOf<(com.wetune.ui2.BarLayout) -> Float>({ it.mini.x }, { it.mini.x + it.mini.w }, { it.tabs.x }, { it.tabs.x + it.tabs.w }, { it.search.x })) {
            val whole = kotlin.math.abs(edge(steps.last()) - edge(steps.first()))
            steps.zipWithNext { a, b -> assertEquals("$w", whole / 100, kotlin.math.abs(edge(b) - edge(a)), 0.01f) }
        }
    }

    @Test fun phonesAreAsTheyWere() = rows.filter { it <= max }.forEach { w ->
        for (compact in listOf(false, true)) for (m in listOf(0f, 0.5f, 1f)) assertEquals(BarGeometry.at(w, m, compact), BarGeometry.row(w, m, compact))
    }

    /** Now Playing's bars sit where the navbar's do: nothing jumps as the room opens or closes over it. */
    @Test fun theRoomsBarsAreTheNavbarsRow() = rows.filter { !NpControls.openBar(it).twoRow }.forEach { w ->
        val nav = BarGeometry.row(w, 1f); val room = NpControls.openBar(w)
        assertEquals("$w", listOf(nav.tabs.x, nav.mini.x, nav.mini.w, nav.search.x), listOf(room.lyrics.x, room.mini.x, room.mini.w, room.queue.x))
        assertEquals("$w", BarGeometry.row(w, 0f).mini, NpControls.fullMini(w)) // immersive: the resting navbar's
    }
}
