package com.wetune

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The bars glide (2026-12-17, the user: they stopped and started): [PlayClock.shown] never steps or goes back at a check, [PlayClock.at] stays the song's own. */
class BarClockTest {
    private fun clock(pos: Long, at: Long, speed: Float = 1f, playing: Boolean = true) = PlayClock(pos, at, playing, speed, 200_000)

    @Test fun driftClosesWithoutAStep() = listOf(-250L, -120L, 7L, 120L, 250L).forEach { d -> listOf(0.5f, 1f, 2f).forEach { speed ->
        val a = clock(60_000, 0, speed)
        val b = clock(a.at(1_000) + d, 1_000, speed).after(a, 1_000)
        assertEquals("$d × $speed", a.shown(1_000), b.shown(1_000)) // where it was
        assertEquals(a.at(1_000) + d, b.at(1_000)) // the words and lyrics are right at once
        var last = b.shown(1_000)
        for (t in 1_016L..6_000L step 16) {
            val x = b.shown(t)
            assertTrue("$d × $speed at $t: ${x - last}", x - last in (16 * speed * 0.8f - 2).toLong()..(16 * speed * 1.2f + 2).toLong())
            last = x
        }
        assertEquals(b.at(6_000), b.shown(6_000)) // and caught up
    } }

    @Test fun aSecondCheckMidwayGoesOn() {
        val b = clock(61_200, 1_000).after(clock(60_000, 0), 1_000)
        val c = clock(b.at(1_300) - 40, 1_300).after(b, 1_300)
        assertEquals(b.shown(1_300), c.shown(1_300))
    }

    @Test fun seeksAndSongsJump() {
        val a = clock(60_000, 0)
        assertEquals(90_000, clock(90_000, 1_000).after(a, 1_000).shown(1_000))
        assertEquals(0, clock(0, 1_000).after(a, 1_000).shown(1_000))
        assertEquals(200_000, clock(199_990, 0).shown(5_000)) // never past the end
    }

    @Test fun pauseStopsAtOnce() {
        val a = clock(60_000, 0)
        val p = clock(61_030, 1_000, playing = false).after(a, 1_000)
        assertEquals(61_000, p.shown(1_000)); assertEquals(61_000, p.shown(9_000))
        val on = clock(61_030, 9_000).after(p, 9_000)
        assertEquals(61_000, on.shown(9_000)) // goes on from there
    }

    @Test fun wakesOnlyWhenItShows() {
        assertEquals(1_000 - 250 + 1L, clock(60_250, 0).toSecond(0))
        assertEquals(376L, clock(60_250, 0, 2f).toSecond(0))
        assertEquals(50L, clock(0, 0).barStep(1_000f)); assertEquals(33L, clock(0, 0, 2f).barStep(1_000f))
        assertEquals(250L, clock(0, 0).barStep(0f))
    }
}

/** The loading light's timing: never a blink, and gone at once when the user pauses. */
class WaitRuleTest {
    @Test fun neverBlinksAndPauseEndsIt() {
        assertEquals(450L, com.wetune.ui2.WaitRule.left(50, wanted = true))
        assertEquals(0L, com.wetune.ui2.WaitRule.left(900, wanted = true))
        assertEquals(0L, com.wetune.ui2.WaitRule.left(50, wanted = false))
    }
}
