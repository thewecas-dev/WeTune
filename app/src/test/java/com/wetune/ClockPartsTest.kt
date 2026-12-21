package com.wetune

import com.wetune.ui.player.clockParts
import org.junit.Assert.assertEquals
import org.junit.Test

class ClockPartsTest {
    @Test fun twelveHourSplitsOffTheSuffix() = assertEquals("7:59" to "pm", clockParts("7:59 pm"))
    @Test fun narrowNoBreakSpace() = assertEquals("7:59" to "PM", clockParts("7:59\u202FPM"))
    @Test fun twentyFourHourHasNone() = assertEquals("19:59" to "", clockParts("19:59"))
}
