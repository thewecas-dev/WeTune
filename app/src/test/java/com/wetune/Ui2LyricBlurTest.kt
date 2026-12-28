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

    @Test fun theLinesRightBesideTheSungOneAreAStepOfTheirOwn() {
        fun steps(texts: List<String>, current: Int, group: Set<Int> = setOf(current)) = texts.map { Lyrics.Line(0, it) }.let { ls -> ls.indices.map { LyricPick.step(ls, it, current, group) } }
        val five = List(5) { "words" }
        assertEquals(listOf(-2, -1, 0, 1, 2), steps(five, 2))
        assertEquals(listOf(0, 1, 2, 3, 4), steps(five, 0)); assertEquals(listOf(-4, -3, -2, -1, 0), steps(five, 4)) // the ends: one neighbour
        assertEquals(listOf(-1, 0, 0, 1, 2), steps(five, 2, setOf(1, 2))) // a duet: round the two
        assertEquals(listOf(-3, 0, -1, 0, 1), steps(five, 3, setOf(1, 3)))
        assertEquals(listOf(-3, -1, -2, 0, 2, 1), steps(listOf("words", "words", "♪", "words", "", "words"), 3)) // a gap isn't a line
        assertEquals(listOf(1, 2), steps(listOf("words", "words"), -1, emptySet())) // nothing sung yet: the first is next
        for (d in listOf(1f, -1f)) for (gap in listOf(true, false)) assertEquals(LyricPick.NEAR_BLUR, LyricPick.blur(d, gap, near = LyricPick.NEAR_BLUR), 0f) // both alike
        assertEquals(listOf(0f, 2.5f, 5f, 6f), (0..3).map { LyricPick.blur(it.toFloat(), false, near = LyricPick.NEAR_BLUR) }) // the rest as they were
        assertEquals(LyricPick.blur(2f, false) / 2, LyricPick.NEAR_BLUR, 0f); assertTrue(com.wetune.ui2.np.NEAR > com.wetune.ui2.np.WAITING && com.wetune.ui2.np.NEAR <= 0.65f) // halfway in blur; a little brighter than the rest, well under the sung one
        assertEquals(0f, LyricPick.blur(1f, false, on = 0f, near = LyricPick.NEAR_BLUR), 0f) // a hand on them
    }

    @Test fun withoutBlurTheyFade() {
        assertEquals(1f, LyricPick.blurFade(0f), 0f)
        assertTrue(LyricPick.blurFade(6f) < LyricPick.blurFade(4f) && LyricPick.blurFade(4f) in 0.5f..0.7f)
    }
}
