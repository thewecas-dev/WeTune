package com.wetune

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HeldSeekTest {
    private val seek = HeldSeek(pos = 90_000, song = "yt:a", atMs = 1_000)

    @Test fun showsTheReleasedSpotStill() {
        assertTrue(seek.holds("yt:a", 1_300))
        assertEquals(90_000, seek.clock(200_000).at(1_300))
        assertEquals(90_000, seek.clock(200_000).at(2_900)) // never creeps while it waits
        assertEquals(200_000, HeldSeek(250_000, "yt:a", 0).clock(200_000).at(0)) // never past the song's end
    }

    @Test fun onlyItsOwnJumpConfirmsIt() {
        assertTrue(seek.landed(90_000))
        assertTrue(seek.landed(90_120))
        assertFalse(seek.landed(60_000)) // an earlier quick seek arriving late
        assertFalse(seek.landed(0))
    }

    @Test fun letsGoWhenTheSeekNeverLands() {
        assertTrue(seek.holds("yt:a", 1_000 + HeldSeek.TIMEOUT_MS - 1))
        assertFalse(seek.holds("yt:a", 1_000 + HeldSeek.TIMEOUT_MS))
    }

    @Test fun anotherSongDropsIt() {
        assertFalse(seek.holds("yt:b", 1_100))
        assertFalse(seek.holds(null, 1_100))
    }
}
