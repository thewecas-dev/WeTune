package com.wetune

import com.wetune.youtube.BestPart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BestPartTest {
    // 100 slices of 2 s (a 200 s song)
    private fun song(vararg hot: Pair<Int, Float>) = List(100) { i -> i * 2_000L to (hot.firstOrNull { it.first == i }?.second ?: 0.2f) }

    @Test fun skipsTheOpeningEveryoneStartsAt() =
        assertEquals(BestPart.Range(59 * 2_000L - 2_000, 59 * 2_000L, 62 * 2_000L), BestPart.peak(song(0 to 1f, 1 to 1f, 59 to 0.8f, 60 to 0.9f, 61 to 0.8f)))

    @Test fun aWideHotStretchBeatsOneSpike() =
        assertEquals(39 * 2_000L, BestPart.peak(song(20 to 1f, 39 to 0.7f, 40 to 0.8f, 41 to 0.7f))!!.from)

    @Test fun tooFewSlicesIsNone() = assertNull(BestPart.peak(List(5) { it * 1_000L to 1f }))
}
