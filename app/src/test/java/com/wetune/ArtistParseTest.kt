package com.wetune

import com.wetune.youtube.CAROUSEL
import com.wetune.youtube.MULTI
import com.wetune.youtube.PANEL
import com.wetune.youtube.ROW
import com.wetune.youtube.YouTube
import com.wetune.youtube.findFirst
import com.wetune.youtube.items
import com.wetune.youtube.sections
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A real WEB_REMIX artist page (music.youtube.com, Nov 2026, signed out, gl=IN; tracking fields stripped). */
class ArtistParseTest {
    private val root = JSONObject(javaClass.getResource("/artist/arijit_singh.json")!!.readText())

    @Test fun aboutHasAudienceBioAndSource() {
        val a = YouTube.about(root)!!
        assertEquals("655M monthly audience", a.stat)
        assertTrue(a.bio.startsWith("Arijit Singh is an Indian singer"))
        assertFalse(a.bio.contains("Wikipedia"))
        assertFalse(a.bio.contains("Creative Commons"))
        assertEquals("From Wikipedia", a.source)
    }

    @Test fun followUsesTheButtonsChannelNotThePageId() {
        val sub = findFirst(root, "subscribeButtonRenderer") as JSONObject
        assertEquals("UCtFOW7jJXChfFNoucRFqRmw", sub.optString("channelId"))
        assertEquals(false, sub.optBoolean("subscribed"))
    }

    /** The page's own songs (Top songs, and its Download card): the song shelf alone, never the videos' carousel. */
    @Test fun topSongsAreTheSongShelfOnly() {
        val top = items(root, setOf(ROW, PANEL, CAROUSEL, MULTI)).tracks // as YouTube.page reads them
        assertEquals(5, top.size)
        val videos = sections(root).filter { it.title.contains("video", ignoreCase = true) }.flatMap { it.tracks }
        assertTrue(videos.isNotEmpty() && videos.none { v -> top.any { it.id == v.id } })
    }

    @Test fun noInfoIsNull() = assertNull(YouTube.about(JSONObject()))
}
