package com.wetune

import androidx.media3.common.Player
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayButtonCallTest {
    @Test fun playingAndLoadingShowPause() {
        assertTrue(showsPause(true, Player.STATE_READY, suppressed = false, armed = false))
        assertTrue(showsPause(true, Player.STATE_BUFFERING, suppressed = false, armed = false)) // no Play flash while loading
    }

    @Test fun pausedEndedOrFailedShowPlay() {
        assertFalse(showsPause(false, Player.STATE_READY, suppressed = false, armed = false))
        assertFalse(showsPause(true, Player.STATE_ENDED, suppressed = false, armed = false))
        assertFalse(showsPause(true, Player.STATE_IDLE, suppressed = false, armed = false))
    }

    @Test fun callShowsPlayUntilTapped() {
        assertFalse(showsPause(true, Player.STATE_READY, suppressed = true, armed = false))
        assertTrue(showsPause(true, Player.STATE_READY, suppressed = true, armed = true)) // tapped Play: resumes after the call
        assertFalse(showsPause(false, Player.STATE_READY, suppressed = true, armed = true)) // tapped again: paused for good
    }
}
