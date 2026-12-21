package com.wetune

import com.wetune.ui2.np.LyricPick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Settings › Lyrics › Other lines › Blurred: which lines stay sharp, and how soft the others are. */
class Ui2LyricBlurTest {
    private fun line(ms: Long, end: Long = -1) = Lyrics.Line(ms, "words", end)

    @Test fun onlyTheSungLineIsSharp() {
        val ls = listOf(line(0, 5_200), line(5_000, 9_000), line(9_000))
        assertEquals(setOf(1), LyricPick.together(ls, 1, 5_000)) // ends that only touch are not a duet
        assertEquals(setOf(2), LyricPick.together(ls, 2, 9_000))
        assertEquals(emptySet<Int>(), LyricPick.together(ls, -1, 0)) // before the first
    }

    @Test fun linesSungTogetherAreAllSharpUntilTheyEnd() {
        val words = listOf(Lyrics.Word(0, 8_000, "ooh"))
        val ls = listOf(Lyrics.Line(0, "ooh", words = words), line(3_000, 6_000), line(6_000))
        assertEquals(setOf(0, 1), LyricPick.together(ls, 1, 4_000))
        assertEquals(setOf(0, 2), LyricPick.together(ls, 2, 7_000)); assertEquals(setOf(2), LyricPick.together(ls, 2, 8_000))
        assertEquals(setOf(0, 1), LyricPick.together(listOf(line(0), line(0)), 1, 500)) // a line and its translation
    }

    @Test fun furtherIsSofterInAFewFixedRadii() {
        assertEquals(listOf(0f, 4f, 5f, 6f, 6f), (0..4).map { LyricPick.blur(it.toFloat(), false) })
        assertEquals(listOf(4f, 5f, 6f), (1..3).map { LyricPick.blur(-it.toFloat(), false) })
        assertTrue((0..400).map { LyricPick.blur(it / 100f, false) }.toSet().size <= 25) // a line change reuses them too
    }

    @Test fun aHandOnThemClearsThemAll() = (-5..5).forEach { assertEquals(0f, LyricPick.blur(it.toFloat(), false, on = 0f), 0f) }

    @Test fun theLineAfterABreakCanBeReadALittle() {
        assertEquals(1.5f, LyricPick.blur(1f, true), 0f)
        assertEquals(4f, LyricPick.blur(-1f, true), 0f) // sung: as any other
        assertEquals(5f, LyricPick.blur(2f, true), 0f)
    }

    @Test fun withoutBlurTheyFade() {
        assertEquals(1f, LyricPick.blurFade(0f), 0f)
        assertTrue(LyricPick.blurFade(6f) < LyricPick.blurFade(4f) && LyricPick.blurFade(4f) in 0.5f..0.7f)
    }
}
