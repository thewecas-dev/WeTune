package com.wetune

import com.wetune.ui2.kit.clock
import com.wetune.ui2.kit.leftClock
import com.wetune.ui2.kit.lengthClock
import com.wetune.ui2.np.NpControls
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The next song's bar (2026-12-28, the user: full until its length was loaded): every bar's fraction and times go through these. */
class SeekUnknownLengthTest {
    @Test fun emptyWhileTheLengthIsUnknown() {
        assertEquals(0f, songFraction(62_000, 0)) // starts at its best part, or resumes, before it has loaded
        assertEquals(0f, songFraction(150, 0))
        assertEquals(0f, songFraction(62_000, -9_223_372_036_854_775_807L)) // C.TIME_UNSET
    }

    @Test fun theSongsOwnPlaceOnceKnown() {
        assertEquals(0f, songFraction(0, 200_000))
        assertEquals(0.25f, songFraction(50_000, 200_000))
        assertEquals(1f, songFraction(201_000, 200_000))
        assertEquals(songFraction(62_000, 200_000), songFraction(62_000, 200_400), 0.001f) // the track's length, then the player's
    }

    @Test fun aPlaceholderNotZero() {
        assertEquals("–:––", lengthClock(0))
        assertEquals("1:02 / –:––", NpControls.time(62_000, 0))
        assertEquals("1:02 / 3:20", NpControls.time(62_000, 200_000))
    }

    // ---- the total stays put as the song loads (2026-12-28, the user: it lost a second once playing) ----

    private fun total(length: Long, listed: Long) = lengthClock(shownLength(length, listed))

    @Test fun theTotalKeepsItsSecondWhenTheExactLengthArrives() {
        for (exact in listOf(221_621L, 222_410L, 221_000L, 223_100L)) {
            assertEquals("3:42", total(0, 222_000)); assertEquals("3:42", total(exact, 222_000))
        }
        assertEquals("–:––", total(0, 0)); assertEquals("3:41", total(221_621, 0))
        assertEquals("4:00", total(240_000, 222_000)); assertEquals("3:42", total(222_000, 240_000)) // another version: its own
    }

    @Test fun playedAndLeftAddUpToTheTotalAndMeetItAtTheEnd() {
        for ((exact, listed) in listOf(221_621L to 222_000L, 222_410L to 222_000L, 221_621L to 0L, 240_000L to 222_000L, 0L to 222_000L)) {
            val end = shownLength(exact, listed)
            val length = if (exact > 0) exact else listed // Playback.duration
            assertEquals("0:00", clock(shownAt(0, length, end))); assertEquals("−" + clock(end), leftClock(0, end))
            assertEquals("−" + clock(end), leftClock(shownAt(300, length, end), end)) // not a second less the moment it plays
            assertEquals(clock(end), clock(shownAt(length, length, end))); assertEquals("−0:00", leftClock(shownAt(length, length, end), end))
            var last = 0L
            for (p in 0..length step 250) shownAt(p, length, end).let { assertTrue(it in last..end); last = it }
            assertEquals(1f, songFraction(length, length)) // the bar goes by the exact length
        }
        assertEquals(500_000L, shownAt(500_000, 0, 0)) // endless: no ceiling
    }
}
