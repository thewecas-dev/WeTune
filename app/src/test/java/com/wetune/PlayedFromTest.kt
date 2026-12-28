package com.wetune

import com.wetune.sources.Card
import com.wetune.sources.Track
import com.wetune.ui2.Nav2
import com.wetune.ui2.Route2
import com.wetune.ui2.Tab2
import com.wetune.youtube.YouTube
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** "Playing from": the mood or genre a list was opened in, and the place in it. */
class PlayedFromTest {
    private val indie = YouTube.Chip("Indian indie", "ggMPOg1uX1h", "FEmusic_moods_and_genres_category")
    private val mix = Card("VLRDCLAK1", "Indie Chill Mix", "Playlist", null)
    private val song = Track("yt", "abc", "A song", "Someone")

    @Test fun `the genre comes first, then the place`() {
        assertEquals("Indian indie · Indie Chill Mix", PlayedFrom("Playlist" to "Indie Chill Mix", indie).line)
        assertEquals("Indie Chill Mix", PlayedFrom("Playlist" to "Indie Chill Mix").line)
        assertNull(PlayedFrom(null, indie).line)
    }

    @Test fun `the same name shows once`() {
        assertEquals("Indian Indie", PlayedFrom("Playlist" to "Indian Indie", indie).line)
    }

    @Test fun `the genre stays out of what the playing state compares`() {
        assertEquals("Playlist" to "Songs", PlayedFrom("Playlist" to "Songs", indie).from)
    }

    @Test fun `a restart keeps it`() {
        for (f in listOf(PlayedFrom("Playlist" to "Top 10000 \"hits\"", indie), PlayedFrom("Radio" to "[x]"), PlayedFrom(null))) assertEquals(f, PlayedFrom.read(f.save()))
    }

    @Test fun `values saved before read as they did`() {
        assertEquals(PlayedFrom("Playlist" to "Road trip"), PlayedFrom.read("Playlist0000Road trip"))
        assertEquals(PlayedFrom("Radio" to "Room 10000 B"), PlayedFrom.read("Radio0000Room 10000 B"))
        assertEquals(PlayedFrom(null), PlayedFrom.read(""))
        assertEquals(PlayedFrom(null), PlayedFrom.read("[broken"))
    }

    @Test fun `the genre belongs to the way the page was opened`() {
        val nav = Nav2()
        assertNull(nav.genre)
        nav.push(Route2.Collection(mix)); assertNull(nav.genre); nav.back()
        nav.push(Route2.Mood(indie)); assertEquals(indie, nav.genre)
        nav.push(Route2.Shelf("Songs", listOf(song), emptyList())); assertEquals(indie, nav.genre)
        nav.push(Route2.Collection(mix)); assertEquals(indie, nav.genre)
        nav.push(Route2.Group("history", "History")); assertNull(nav.genre) // the You sheet's pages, over it
        nav.push(Route2.Collection(mix)); assertNull(nav.genre)
        nav.select(Tab2.Search); assertNull(nav.genre)
        nav.push(Route2.Moods); nav.push(Route2.Mood(indie)); nav.push(Route2.Collection(mix)); assertEquals(indie, nav.genre)
    }

    @Test fun `a page opened from Now Playing isn't the mood page's under it`() {
        val nav = Nav2()
        nav.push(Route2.Mood(indie)); nav.push(Route2.Collection(mix).also { it.fromPlayer = true })
        assertNull(nav.genre)
        nav.back(); assertEquals(indie, nav.genre)
    }

    @Test fun `New releases and Charts are no genre`() {
        val nav = Nav2()
        nav.push(Route2.Mood(YouTube.Chip("Charts", "", "FEmusic_charts"))); assertNull(nav.genre)
        nav.back(); nav.push(Route2.Mood(YouTube.Chip("Chill", "p"))); assertEquals("Chill", nav.genre?.title)
    }
}
