package com.wetune

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FastestModeTest {
    @Test
    fun fastestAtTheCurrentResolutionOnly() {
        val modes = listOf(
            ModeInfo(1, 1080, 2400, 60f), ModeInfo(2, 1080, 2400, 120f), ModeInfo(3, 1080, 2400, 90f),
            ModeInfo(4, 1440, 3200, 144f), // faster, but another resolution: never picked
        )
        assertEquals(2, fastestMode(modes, 1080, 2400))
        assertEquals(4, fastestMode(modes, 1440, 3200))
        assertNull(fastestMode(modes, 720, 1600))
    }
}

class UserPeakTest {
    private val modes = listOf(ModeInfo(1, 1080, 2400, 60f), ModeInfo(2, 1080, 2400, 90f), ModeInfo(3, 1080, 2400, 120f))
    private fun pick(vararg s: Pair<String, String>) = fastestMode(modes, 1080, 2400, userPeakHz(mapOf(*s)::get))

    @Test fun nothingReadableMeansFastest() = assertEquals(3, pick())
    @Test fun pixelPeak90() = assertEquals(2, pick("peak_refresh_rate" to "90.0"))
    @Test fun pixelSmoothDisplayOff() = assertEquals(1, pick("peak_refresh_rate" to "60.0"))
    @Test fun infinityMeansHighest() = assertEquals(3, pick("peak_refresh_rate" to "Infinity"))
    @Test fun samsungStandard() = assertEquals(1, pick("secure:refresh_rate_mode" to "0", "peak_refresh_rate" to "120.0"))
    @Test fun samsungAdaptive() = assertEquals(3, pick("secure:refresh_rate_mode" to "1"))
    @Test fun xiaomiChoiceBeatsPeak() = assertEquals(2, pick("user_refresh_rate" to "90", "peak_refresh_rate" to "120"))
    @Test fun junkIgnored() = assertEquals(3, pick("user_refresh_rate" to "0", "peak_refresh_rate" to "abc"))
    @Test fun oddRatesAndCapBelowAll() {
        val odd = listOf(ModeInfo(1, 1080, 2400, 59.94f), ModeInfo(2, 1080, 2400, 120f))
        assertEquals(1, fastestMode(odd, 1080, 2400, 60f))
        assertEquals(1, fastestMode(odd, 1080, 2400, 30f)) // below every mode: the slowest
    }
}
