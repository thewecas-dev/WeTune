package com.wetune

import com.wetune.ui2.np.LyricPick
import com.wetune.ui2.np.LyricSlot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Now Playing's lyric line: its slot, and stepping through the lines by hand. */
class Ui2LyricLineTest {
    /** A tap in the row is never the cover's (it switched to the Canvas), and plays only from a line browsed to as the finger landed (2026-12-17, the user). */
    @Test fun theRowKeepsItsTaps() {
        for (y in listOf(700f, 720f, 747.9f)) assertTrue(LyricSlot.takes(y, 700f, 48f, true))
        for (y in listOf(699.9f, 748f)) assertFalse(LyricSlot.takes(y, 700f, 48f, true)) // round it: the cover's
        assertFalse(LyricSlot.takes(720f, 700f, 48f, false)) // no lyrics, no row
        assertEquals(6, LyricPick.tapped(6, 4))
        assertEquals(null, LyricPick.tapped(null, 4)); assertEquals(null, LyricPick.tapped(4, 4))
        assertEquals(0, LyricPick.tapped(0, -1)) // a line browsed to before the first is sung
    }

    private val timed = listOf(Lyrics.Line(0, ""), Lyrics.Line(20_000, "words")) // a long intro first
    private val plain = listOf(Lyrics.Line(-1, "words"))

    /** The resting row is there for every song, so the cover never moves (2026-12-30, the user): whatever the lookup brings, once it's over the row holds something. */
    @Test fun theRowIsNeverLeftEmpty() {
        assertEquals(LyricSlot.Show.Nothing, LyricSlot.show(null, false)); assertEquals(LyricSlot.Show.Finding, LyricSlot.show(null, true))
        val music = listOf(Lyrics.Line(0, LyricPick.NOTE), Lyrics.Line(9_000, "")) // an instrumental
        for (slow in listOf(false, true)) { // a quick answer or a late one
            assertEquals(LyricSlot.Show.Words, LyricSlot.show(timed, slow)); assertTrue(LyricPick.said(timed).isNotEmpty())
            for (l in listOf(emptyList(), plain, music)) assertEquals(LyricSlot.Show.Note, LyricSlot.show(l, slow))
        }
    }

    /** Full screen: only a song known to have no timed lyrics lets it go. */
    @Test fun fullScreenKeepsTheRowUntilItsKnownToBeEmpty() {
        assertTrue(LyricSlot.want(true, null))
        assertTrue(LyricSlot.want(true, timed)) // a gap or an intro is still lyrics
        assertFalse(LyricSlot.want(true, emptyList())) // none, or a failed lookup
        assertFalse(LyricSlot.want(true, plain)); assertFalse(LyricSlot.want(true, listOf(Lyrics.Line(0, LyricPick.NOTE)))) // nor an instrumental: an empty row took touches there
        for (l in listOf(null, timed)) assertFalse(LyricSlot.want(false, l)) // the setting off
    }

    @Test fun findingWaitsForASlowLookup() = assertTrue(LyricSlot.FINDING_MS in 201..300)

    @Test fun aLongLineSlidesAlongAsItsSung() {
        fun at(t: Long, reduced: Boolean = false) = LyricSlot.slide(t, 1_000, 5_000, reduced)
        assertEquals(0f, at(0), 0f); assertEquals(0f, at(1_700), 0f) // its start waits to be read
        assertEquals(0.5f, at(3_000), 0.01f)
        assertEquals(1f, at(4_300), 0f); assertEquals(1f, at(60_000), 0f)
        assertEquals(0f, at(2_900, true), 0f); assertEquals(1f, at(3_000, true), 0f)
        assertEquals(1f, LyricSlot.slide(9, 5, 5, false), 0f) // no length
    }

    @Test fun aDragSettlesOnTheNearestLine() {
        assertEquals(4, LyricPick.settle(4.4f, 0f, 4, 10))
        assertEquals(5, LyricPick.settle(4.6f, 0f, 4, 10))
        assertEquals(7, LyricPick.settle(7.1f, 1f, 4, 10)) // dragged across several
    }

    @Test fun aFlickMovesAtLeastOneLineAndStaysInside() {
        assertEquals(5, LyricPick.settle(4.1f, 12f, 4, 10))
        assertEquals(3, LyricPick.settle(3.9f, -12f, 4, 10))
        assertEquals(0, LyricPick.settle(0f, -18f, 0, 10)); assertEquals(9, LyricPick.settle(9f, 18f, 9, 10))
    }

    @Test fun theLinesFollowTheFingerFromTheOneShowing() {
        assertEquals(4f, LyricPick.dragged(4f, 0f, 23f, 10), 0f) // no jump as it starts
        assertEquals(5f, LyricPick.dragged(4f, -23f, 23f, 10), 0.001f) // a line's height is a line
        assertEquals(3.5f, LyricPick.dragged(4f, 11.5f, 23f, 10), 0.001f)
        assertEquals(0f, LyricPick.dragged(0f, 50f, 23f, 10), 0f); assertEquals(9f, LyricPick.dragged(9f, -50f, 23f, 10), 0f)
    }

    @Test fun theLineStoppedOnWaitsForTheTapAndPlays() {
        val said = List(10) { Lyrics.Line(it * 2_000L, "line $it") }
        val at = LyricPick.settle(LyricPick.dragged(4f, -3 * 23f, 23f, said.size), 0f, 4, said.size) // three lines on from the sung one
        assertEquals(7, at)
        val until = LyricPick.HAND_MS
        // two more lines are sung before the tap: it still waits (it used to go back as the first one started)
        assertEquals(1_000L, LyricPick.browseWait(until, 3_000L, at, sung = 6))
        assertEquals(0L, LyricPick.browseWait(until, 4_000L, at, sung = 6))
        assertEquals(0L, LyricPick.browseWait(until, 100L, at, sung = 7)) // it plays: the roll follows the song again
        assertEquals(7, LyricPick.current(said, LyricPick.seekMs(said[at], 500L), 500L)) // and the song is on that very line
    }

    // ---- music breaks ----

    private fun shown(lines: List<Lyrics.Line>, pos: Long, dur: Long = 0) =
        LyricPick.said(lines, dur).map { it.first }.let { s -> s.getOrNull(LyricPick.current(s, pos, 0))?.text }
    private val note = LyricPick.NOTE

    @Test fun aBreakShowsTheNoteAndTheNextLineComesBackJustBefore() {
        val ls = listOf(Lyrics.Line(0, "first line", endMs = 3_000), Lyrics.Line(20_000, "second"))
        assertEquals("first line", shown(ls, 2_999)) // never cut while it's sung
        assertEquals(note, shown(ls, 3_000)); assertEquals(note, shown(ls, 19_699))
        assertEquals("second", shown(ls, 19_700))
        assertFalse(LyricPick.said(listOf(ls[0], Lyrics.Line(7_000, "second"))).any { it.first.text == note }) // 4 s: not a break
    }

    @Test fun wordTimesSayWhenItsOver() {
        val words = listOf(Lyrics.Word(0, 400, "oh "), Lyrics.Word(400, 9_000, "yeah"))
        val ls = listOf(Lyrics.Line(0, "oh yeah", endMs = 3_000, words = words), Lyrics.Line(20_000, "second"))
        assertEquals("oh yeah", shown(ls, 8_999)); assertEquals(note, shown(ls, 9_000))
    }

    @Test fun anUntimedEndIsGuessedSlowly() {
        val text = "a line of about thirty letters"
        for (end in listOf(-1L, 60_000L)) { // not known, or only "till the next one starts"
            val ls = listOf(Lyrics.Line(0, text, end), Lyrics.Line(60_000, "next"))
            assertEquals(text, shown(ls, 6_500)); assertEquals(note, shown(ls, 7_500))
        }
        assertEquals("oh", shown(listOf(Lyrics.Line(0, "oh"), Lyrics.Line(60_000, "next")), 3_900)) // a short one may be held
        assertFalse(LyricPick.said(listOf(Lyrics.Line(0, text), Lyrics.Line(10_000, "next"))).any { it.first.text == note }) // a slow song
    }

    @Test fun anEmptyOrNoteLineStartsItAtOnce() {
        for (t in listOf("", " ", "♪", "♪♪", "…")) {
            val ls = listOf(Lyrics.Line(0, "first"), Lyrics.Line(2_000, t), Lyrics.Line(12_000, "next"))
            assertEquals(note, shown(ls, 1_800)); assertEquals("next", shown(ls, 11_800))
            assertEquals(listOf("first", note, "next"), LyricPick.said(ls).map { it.first.text }) // one note only
        }
        for (t in listOf("ಹಾಡು", "歌", "♪ la la ♪", "1, 2")) assertFalse(t, LyricPick.wordless(t))
    }

    @Test fun introAndOutro() {
        val ls = listOf(Lyrics.Line(15_000, "first", 17_000), Lyrics.Line(17_000, "last", 20_000))
        assertEquals(note, shown(ls, 0, 60_000)); assertEquals("first", shown(ls, 14_700, 60_000))
        assertEquals(note, shown(ls, 20_000, 60_000))
        assertEquals("last", shown(ls, 23_000, 23_500)) // it ends with the words
        assertEquals("last", shown(ls, 30_000)) // no length known
        assertEquals(null, shown(listOf(Lyrics.Line(3_000, "first")), 0)) // a short intro: the first line waits, as before
    }

    @Test fun neighboursAreGoneBeforeTheyreDropped() {
        assertEquals(1f, LyricPick.inlineAlpha(0f), 0f)
        assertEquals(0f, LyricPick.inlineAlpha(1f), 0f) // one line above and below are composed
    }
}
