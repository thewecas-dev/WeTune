package com.wetune

import com.wetune.lyrics.saavnLines
import com.wetune.sources.Track
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NewLyricsTest {
    @Test fun saavnSplitsOnBreaksAndUnescapes() {
        val l = saavnLines("Line one<br>It&#039;s two<br/><br />  three &amp; four ")
        assertEquals(listOf("Line one", "It's two", "three & four"), l.map { it.text })
        assertTrue(l.all { it.ms == -1L })
    }

    private val t = Track("yt", "x", "Song", "Artist", durationMs = 200_000)

    @Test fun spotifySyncedKeepsTimesAndDropsNotes() {
        val o = JSONObject("""{"lyrics":{"syncType":"LINE_SYNCED","lines":[{"startTimeMs":"1200","words":"Hello"},{"startTimeMs":"3000","words":"♪"},{"startTimeMs":"4000","words":"World"}]}}""")
        val v = SpotifyCanvas.spotifyLyrics(o, t)!!
        assertTrue(v.synced)
        assertEquals(listOf(1200L, 4000L), v.lines.map { it.ms })
        assertEquals("Spotify", v.source)
    }

    @Test fun spotifyUnsyncedIsPlain() {
        val v = SpotifyCanvas.spotifyLyrics(JSONObject("""{"lyrics":{"syncType":"UNSYNCED","lines":[{"startTimeMs":"0","words":"Hi"}]}}"""), t)!!
        assertFalse(v.synced)
        assertEquals(-1L, v.lines.single().ms)
    }
}
