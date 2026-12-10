package com.wetune

import com.wetune.ui.player.wordEnd
import com.wetune.ui.player.wordFrac
import org.junit.Assert.assertEquals
import org.junit.Test

class WordFracTest {
    private val words = listOf(Lyrics.Word(1000, 1400, "one "), Lyrics.Word(1500, 1500, "two "), Lyrics.Word(2000, 1900, "three"))

    @Test fun fillsLinearlyOverTheWord() {
        assertEquals(0f, wordFrac(words, 0, 900), 0f)
        assertEquals(0.5f, wordFrac(words, 0, 1200), 1e-6f)
        assertEquals(1f, wordFrac(words, 0, 5000), 0f)
    }

    @Test fun aWordWithNoEndRunsToTheNextWord() {
        assertEquals(2000L, wordEnd(words, 1))
        assertEquals(0.5f, wordFrac(words, 1, 1750), 1e-6f) // not a 0 ms pop to 1
        assertEquals(2300L, wordEnd(words, 2)) // last word, end before its start: 300 ms
        assertEquals(0.5f, wordFrac(words, 2, 2150), 1e-6f)
    }
}
