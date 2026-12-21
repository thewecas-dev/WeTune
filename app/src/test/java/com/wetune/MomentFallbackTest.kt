package com.wetune

import com.wetune.ui2.moments.Kind
import com.wetune.ui2.moments.LoadPhase
import com.wetune.ui2.moments.MomentLoad
import com.wetune.ui2.moments.MomentFallback
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MomentFallbackTest {
    @Test fun aLostFrameFallsBackToTheCover() {
        assertTrue(MomentFallback.frame(Kind.Video, active = true, wifi = true, lost = false))
        assertFalse(MomentFallback.frame(Kind.Video, active = true, wifi = true, lost = true))
        assertFalse(MomentFallback.frame(Kind.Canvas, active = true, wifi = false, lost = false)) // mobile data: the poster
        assertFalse(MomentFallback.frame(Kind.Lyric, active = true, wifi = true, lost = false))
    }

    @Test fun aLostVideoGetsItsSoundFromTheAudioStream() {
        assertFalse(MomentFallback.audio(Kind.Video, frame = true, active = true, muted = false)) // the video carries it
        assertTrue(MomentFallback.audio(Kind.Video, frame = false, active = true, muted = false))
        assertTrue(MomentFallback.audio(Kind.Canvas, frame = true, active = true, muted = false))
        assertFalse(MomentFallback.audio(Kind.Cover, frame = false, active = true, muted = true))
    }

    @Test fun onlyBothLostIsAFailure() {
        assertFalse(MomentFallback.failed(frameLost = true, soundLost = false))
        assertFalse(MomentFallback.failed(frameLost = false, soundLost = true))
        assertTrue(MomentFallback.failed(frameLost = true, soundLost = true))
    }

    @Test fun streamsAreTriedInTurn() {
        assertEquals("b", MomentFallback.firstOf(listOf({ null }, { "b" }, { "c" })))
        assertEquals("c", MomentFallback.firstOf(listOf({ error("NewPipe broke") }, { null }, { "c" })))
        assertNull(MomentFallback.firstOf(listOf({ error("x") }, { null })))
    }

    @Test fun givesUpOnceQuietlyThenShowsTheError() {
        val l = MomentLoad()
        l.fail() // the first time: an automatic retry
        assertEquals(LoadPhase.Ready, l.phase)
        assertEquals(1, l.attempt)
        l.fail()
        assertEquals(LoadPhase.Failed, l.phase)
    }
}
