package com.wetune

import com.wetune.sources.Card
import com.wetune.youtube.Section
import com.wetune.sources.Track
import com.wetune.ui2.HomePlan
import com.wetune.ui2.kit.Icons2
import com.wetune.ui2.kit.heroLabel
import com.wetune.ui2.kit.stoppedAt
import com.wetune.ui2.kit.stoppedFraction
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Home's Continue as one area (2026-12-24, the user): one heading, the strip's song not again below, resume where it stopped. */
class ContinueAreaTest {
    @Test fun aContinueTapResumesWhereItStoppedButNotAtTheVeryStartOrEnd() {
        assertEquals(134_000L, resumeAt(134_000, 245_000))
        assertEquals(0L, resumeAt(4_000, 245_000)) // barely started: from the top
        assertEquals(0L, resumeAt(240_000, 245_000)) // as good as over
        assertEquals(0L, resumeAt(0, 245_000)) // played to its end (saved as 0)
        assertEquals(1_800_000L, resumeAt(1_800_000, 0)) // an episode with no known length still resumes
    }

    @Test fun theStripsSongIsNotInTheGridBelowIt() {
        val now = Track("yt", "v1", "Chuttamalle", "Shilpa Rao")
        val other = Track("yt", "v2", "Badass", "Anirudh")
        val mix = Card("VLRDTMAK5uy_x", "My Supermix", "", null)
        val s = Section("Speed dial", listOf(now, other), listOf(mix))
        assertEquals(listOf(other, mix), HomePlan.dial(s, hide = now.id))
        assertEquals(listOf(now, other, mix), HomePlan.dial(s)) // no strip: everything
    }

    @Test fun neverTwoContinueHeadingsInARow() {
        assertFalse(HomePlan.dialHeading(0, strip = true)) // the strip's "Continue" heads the grid too
        assertTrue(HomePlan.dialHeading(0, strip = false))
        assertTrue(HomePlan.dialHeading(1, strip = true)) // other shelves keep theirs
    }

    @Test fun theStripSaysWhereItStopped() {
        assertEquals("Stopped at 2:14 of 4:05", stoppedAt(134_000, 245_000))
        assertEquals("Stopped at 2:14", stoppedAt(134_000, 0))
        assertNull(stoppedAt(0, 245_000))
        assertEquals(Icons2.Seek, heroLabel(null, Color.White, Color.Gray).first) // the Seek glyph, not History
        assertEquals(Color.White, heroLabel(null, Color.White, Color.Gray).third) // in the accent: the strip leads the area
    }

    @Test fun theStripsLineShowsHowFarItGot() {
        assertEquals(134f / 245f, stoppedFraction(134_000, 245_000)!!, 0.0001f)
        assertNull(stoppedFraction(134_000, 0)) // no length: no line
        assertNull(stoppedFraction(0, 245_000)) // at the start: nothing to show
        assertEquals(1f, stoppedFraction(300_000, 245_000)!!, 0f)
    }

    @Test fun theGridNeverStartsOnTopPicksAndSwapsToTheSpeedDial() {
        val mine = (1..8).map { Track("yt", "m$it", "Mine $it", "A") }
        val dial = Section("Speed dial", (1..4).map { Track("yt", "d$it", "Dial $it", "B") }, emptyList())
        assertNull(HomePlan.dialSource(null, mine, feedIn = false)) // feed not in: the loading grid, not 6 top picks that then shrink
        assertEquals(dial.tracks, HomePlan.dialSource(dial, mine, feedIn = false)!!.tracks.take(4)) // the Speed dial leads (topped up below it)
        assertEquals(dial.tracks, HomePlan.dialSource(dial, mine, feedIn = true)!!.tracks.take(4))
        assertEquals(mine, HomePlan.dialSource(null, mine, feedIn = true)!!.tracks) // the feed has no Speed dial: top picks
        assertNull(HomePlan.dialSource(null, mine.take(3), feedIn = true))
    }

    @Test fun aShortSpeedDialIsToppedUpSoTheGridIsFullEvenWithTheStripsSongOut() {
        val mine = (1..8).map { Track("yt", "m$it", "Mine $it", "A") }
        val now = Track("yt", "d1", "Playing", "B")
        val dial = Section("Speed dial", listOf(now) + (2..4).map { Track("yt", "d$it", "Dial $it", "B") }, emptyList())
        val full = HomePlan.dialSource(dial, mine + now, feedIn = true)!!
        val cells = HomePlan.dial(full, hide = now.id).take(6)
        assertEquals(6, cells.size) // was 3: four in the Speed dial, the strip's song out
        assertEquals(listOf("d2", "d3", "d4", "m1", "m2", "m3"), cells.map { (it as Track).ref }) // the Speed dial's own first, no repeats
        val big = Section("Speed dial", (1..9).map { Track("yt", "b$it", "B $it", "B") }, emptyList())
        assertEquals(big, HomePlan.dialSource(big, mine, feedIn = true)) // a full one is left as YouTube sent it
    }

    @Test fun theLoadingGridReservesTheLastGridsRows() {
        assertEquals(3, HomePlan.dialRows(6))
        assertEquals(2, HomePlan.dialRows(3))
        assertEquals(0, HomePlan.dialRows(0))
        assertEquals(3, HomePlan.dialRows(40))
    }
}
