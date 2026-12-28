package com.wetune

import com.wetune.Lyrics.Line
import com.wetune.Lyrics.Word
import com.wetune.ui.player.japaneseSong
import com.wetune.ui.player.kanji
import com.wetune.ui.player.romanLine
import com.wetune.ui.player.romanWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A lyric line in Latin letters takes the original's place, its word timings with it (2026-12-28, the user). */
class RomanLineTest {
    private fun timed(vararg w: String) = Line(1_000, w.joinToString("").trim(), 5_000, w.mapIndexed { i, t -> Word(1_000L + i * 100, 1_100L + i * 100, t) })
    private fun roman(l: Line, keep: String = "") = romanLine(l, false, keep)

    @Test fun everyWordKeepsItsTime() {
        val r = roman(timed("तेरा ", "नाम ", "मेरा ", "गीत"))!!
        assertEquals("tera naam mera geet", r.text)
        assertEquals(listOf("tera ", "naam ", "mera ", "geet"), r.words!!.map { it.text })
        assertEquals(listOf(1_000L, 1_100L, 1_200L, 1_300L), r.words!!.map { it.ms })
        assertEquals(1_000L to 5_000L, r.ms to r.endMs)
    }

    /** A syllable alone reads otherwise than in its word: the word's reading is shared among them, and the next word starts on its own time. */
    @Test fun aWordTimedInPiecesStaysWhole() {
        val r = roman(timed("दि", "ल", "ब", "र ", "मेरा"))!!
        assertEquals("dilbar mera", r.text)
        assertEquals(r.text, r.words!!.joinToString("") { it.text })
        assertEquals(1_400L, r.words!!.single { it.text == "mera" }.ms)
        assertEquals("dilbar ", r.words!!.dropLast(1).joinToString("") { it.text })
    }

    @Test fun otherWordCountsStillCoverTheWholeLine() {
        for (text in listOf("yue liang dai biao", "a", "hikarinonakawo aruiteita")) for (n in 1..9) {
            val ws = romanWords(text, List(n) { Word(it * 100L, it * 100L + 100, "字") })
            assertEquals(text, ws.joinToString("") { it.text })
            assertTrue(ws.zipWithNext().all { (a, b) -> a.ms < b.ms } && ws.none { it.text.isEmpty() })
        }
    }

    @Test fun withNoReadingTheOriginalStays() {
        assertNull(roman(timed("Hold ", "me")))
        assertNull(roman(timed("तेरा ", "नाम"), keep = "TAMIL,DEVANAGARI"))
        assertNull(roman(Line(0, "♪")))
        assertNull(roman(Line(-1, "नाम"))!!.words) // untimed
    }

    /** The phone reads 夜 as Chinese "ye": a Japanese song's lines with kanji stay as written, a Chinese song's don't. */
    @Test fun kanjiAreNeverReadAsChinese() {
        fun song(vararg s: String) = japaneseSong(s.map { Line(0, it) })
        assertTrue(song("ひかりのなかを", "月の光が", "永遠", "Forever"))
        assertTrue(kanji("永遠", japanese = true)); assertFalse(kanji("ひかり", japanese = true))
        assertFalse(song("月亮代表我的心", "你的名字", "永遠"))
        assertFalse(song("月亮代表我的心", "你の名字", "永遠")) // の alone is Chinese's too
        assertFalse(song("月亮代表我的心", "你的名字", "永遠", "愛", "ありがとう"))
        assertFalse(kanji("你の名字", japanese = false)); assertTrue(kanji("夜に駆ける", japanese = false))
        assertFalse(song("사랑해", "नाम"))
    }
}
