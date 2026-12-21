package com.wetune

import androidx.compose.ui.unit.dp
import com.wetune.ui2.ArtistInfoDims
import com.wetune.ui2.kit.Fan
import com.wetune.ui2.kit.HeaderDims
import com.wetune.ui2.kit.SheetDims
import com.wetune.ui2.np.PillGap
import com.wetune.ui2.BarGeometry
import com.wetune.ui2.np.BEST_THICK
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2026-12-11 feedback: concentric sheets, the fanned covers, the Playing-from gap, the artist info sheet. */
class Ui2P4Test {
    @Test fun sheetInsideIsConcentric() {
        val screen = 46.dp
        assertEquals(38f, SheetDims.corner(screen).value) // floats 8 in
        assertEquals(22f, SheetDims.inner(screen).value) // cover and cards: the sheet's corner minus the 16 inset
        assertEquals(SheetDims.corner(screen) - SheetDims.INSET, SheetDims.inner(screen))
    }


    @Test fun fanStartsTuckedAndEndsFanned() {
        val start = Fan.pose(0f, 1f)
        assertEquals(0f, start.shift); assertEquals(0f, start.alpha); assertEquals(HeaderDims.FAN_FROM, start.scale)
        val left = Fan.pose(1f, -1f)
        assertEquals(-HeaderDims.FAN_SHIFT, left.shift); assertEquals(HeaderDims.FAN_TILT, left.tilt); assertEquals(1f, left.scale); assertEquals(1f, left.alpha)
        assertEquals(1f, Fan.pose(0.5f, 1f).alpha) // seen before it lands, so it reads as coming out from behind
        assertFalse(Fan.ready(landing = true, loaded = true))
        assertFalse(Fan.ready(landing = false, loaded = false))
        assertTrue(Fan.ready(landing = false, loaded = true))
    }

    @Test fun bestPartIsOnlySlightlyThicker() {
        assertEquals(6f, 4f * BEST_THICK) // 4 dp line → 6 dp best part
    }

    @Test fun grabberThenPlayingFrom() {
        assertEquals(24f, PillGap.boundary(24f, 24f, 24f)) // the grabber right under the status bar; a cutout inside the bar adds nothing
        assertEquals(16f, PillGap.boundary(0f, 24f, 24f)) // bar hidden (cutout inside the bar's band): 16 off the screen edge
        assertEquals(16f, PillGap.boundary(0f, 0f, 0f)) // no bar, no cutout: still 16
        assertEquals(32f, PillGap.boundary(24f, 24f, 32f)) // a cutout reaching lower than the bar: under the cutout
        assertEquals(32f, PillGap.boundary(0f, 24f, 32f))
        assertEquals(24f + 24f + 8f, PillGap.pill(24f, 24f, 24f)) // the pill: the grabber's row, then 8
        // the one row: where it rests, and never inside a status bar that comes back over Lyrics
        assertEquals(48f, PillGap.row(true, 40f, 40f)); assertEquals(56f, PillGap.row(true, 56f, 56f)); assertEquals(72f, PillGap.row(false, 40f, 40f))
    }

    @Test fun artistStatsSkipBlanksAndRepeats() {
        assertEquals(listOf("652M monthly audience", "12M subscribers"), ArtistInfoDims.stats("652M monthly audience", "Artist • 12M subscribers"))
        assertEquals(listOf("652M monthly audience"), ArtistInfoDims.stats("652M monthly audience", "Artist"))
        assertEquals(emptyList<String>(), ArtistInfoDims.stats(null, "Artist"))
    }

    @Test fun eqBarsBounceInsideTheMarkerAndStandStillWithoutAClock() {
        assertEquals(listOf(6f, 12f, 9f, 4f), (0..3).map { com.wetune.ui2.kit.EqBars.height(it, null) }) // the still marker
        for (i in 0..3) for (s in 0..20) {
            val h = com.wetune.ui2.kit.EqBars.height(i, s / 20f)
            assertTrue(h in 3f..13f) // stays inside the 24 viewport above the baseline at 19
        }
        assertTrue((0..3).map { com.wetune.ui2.kit.EqBars.height(it, 0.1f) }.toSet().size > 1) // the bars move apart
        // calm: 35–100 % of the tallest, each bar its own 0.9–1.4 s period dividing the loop (no seam), eased
        for (i in 0..3) for (s in 0..200) assertTrue(com.wetune.ui2.kit.EqBars.height(i, s / 200f) >= 13f * com.wetune.ui2.kit.EqBars.LOW - 0.001f)
        val ps = com.wetune.ui2.kit.EqBars.PERIODS
        assertEquals(4, ps.toSet().size)
        for (p in ps) { assertTrue(p in 900..1400); assertEquals(0, com.wetune.ui2.kit.EqBars.PERIOD_MS % p) }
        for (i in 0..3) assertEquals(com.wetune.ui2.kit.EqBars.height(i, 0f), com.wetune.ui2.kit.EqBars.height(i, 1f), 0.001f)
    }
}
