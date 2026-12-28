package com.wetune

import com.wetune.lyrics.Query
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException

/** What BetterLyrics' refusals mean for a song: a 404 is "no lyrics", "API key required" (401) says nothing about it. */
class BetterLyricsTest {
    private val q = Query("Kesariya", "Arijit Singh", "Kesariya", 268_000)
    private var asked = 0
    private var trouble = 0

    private fun ask(vararg replies: Any) = Lyrics.betterLyrics(q, "Brahmastra", { url ->
        when (val r = replies[asked++]) { is Int -> throw IOException("Request failed ($r) for ${url.substringBefore('?')}"); else -> r as String }
    }) { trouble++ }

    @Test fun keyRequiredIsAskedOnceAndNotTakenAsNoLyrics() {
        assertNull(ask(401))
        assertEquals(1, asked); assertEquals(1, trouble)
    }

    @Test fun notFoundIsAskedAgainWithoutLengthAndTrusted() {
        assertNull(ask(404, 404))
        assertEquals(2, asked); assertEquals(0, trouble)
    }

    @Test fun keyRequiredOnTheSecondAskIsNotTakenAsNoLyrics() {
        assertNull(ask(404, 401))
        assertEquals(2, asked); assertEquals(1, trouble)
    }

    @Test fun cachedSongStillWorks() {
        val v = ask("""{"ttml":"<tt itunes:timing=\"Line\"><p begin=\"1.0\" end=\"2.0\">Hello</p></tt>"}""")!!
        assertEquals("Hello", v.lines.single().text); assertEquals(0, trouble)
    }
}
