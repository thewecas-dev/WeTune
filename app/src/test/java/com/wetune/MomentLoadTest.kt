package com.wetune

import com.wetune.ui2.moments.LoadPhase
import com.wetune.ui2.moments.LoadTiming
import org.junit.Assert.assertEquals
import org.junit.Test

class MomentLoadTest {
    @Test fun nothingShowsForAFastLoad() {
        assertEquals(LoadPhase.Ready, LoadTiming.phaseAt(null))
        assertEquals(LoadPhase.Quiet, LoadTiming.phaseAt(0))
        assertEquals(LoadPhase.Quiet, LoadTiming.phaseAt(249))
    }

    @Test fun spinnerAfterAQuarterSecondThenGivesUpAtFifteen() {
        assertEquals(LoadPhase.Spinner, LoadTiming.phaseAt(250))
        assertEquals(LoadPhase.Spinner, LoadTiming.phaseAt(14_999))
        assertEquals(LoadPhase.Failed, LoadTiming.phaseAt(15_000))
    }

    @Test fun aReportedFailureFailsAtOnce() {
        assertEquals(LoadPhase.Failed, LoadTiming.phaseAt(10, failed = true))
        assertEquals(LoadPhase.Failed, LoadTiming.phaseAt(null, failed = true))
    }

    @Test fun wakesExactlyAtEachChange() {
        assertEquals(250L, LoadTiming.untilNext(0))
        assertEquals(50L, LoadTiming.untilNext(200))
        assertEquals(14_750L, LoadTiming.untilNext(250))
        assertEquals(1L, LoadTiming.untilNext(16_000))
    }

    @Test fun oneLoaderWaitsForTheVisualAndTheSound() {
        assertEquals(true, LoadTiming.waiting(details = false, frame = false, sound = true, loaded = false))
        assertEquals(true, LoadTiming.waiting(details = false, frame = true, sound = false, loaded = false))
        assertEquals(true, LoadTiming.waiting(details = true, frame = false, sound = false, loaded = false))
        assertEquals(false, LoadTiming.waiting(details = false, frame = false, sound = false, loaded = false))
        // while the one loader shows, no arc on the sound button
        assertEquals(false, LoadTiming.soundArc(sound = true, loaded = false))
    }

    @Test fun aLaterUnmuteShowsOnlyTheSoundArc() {
        assertEquals(false, LoadTiming.waiting(details = false, frame = false, sound = true, loaded = true))
        assertEquals(true, LoadTiming.soundArc(sound = true, loaded = true))
        assertEquals(true, LoadTiming.waiting(details = false, frame = true, sound = true, loaded = true)) // a frame still to come keeps the loader
    }
}
