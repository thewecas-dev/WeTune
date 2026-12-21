package com.wetune

import com.wetune.youtube.YouTube
import com.wetune.youtube.episodeLength
import com.wetune.youtube.exploreLinks
import com.wetune.youtube.items
import com.wetune.youtube.moodGroups
import com.wetune.youtube.sections
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Real WEB_REMIX pages (music.youtube.com, Dec 2026, signed out, gl=IN; tracking, menus and descriptions stripped, shelves
 * cut short): a podcast show, the Podcasts feed, Moods & genres. No cookies, nothing personal.
 */
class PodcastParseTest {
    private fun fixture(path: String) = JSONObject(javaClass.getResource("/$path.json")!!.readText())

    @Test fun aShowsEpisodesAreTracks() {
        // the bug (2026-12-12): a show's page read only song rows, so its episodes (multi-row items) were "No songs yet"
        val eps = items(fixture("podcast/show")).tracks
        assertEquals(2, eps.size)
        val e = eps.first()
        assertEquals("yt:H25s_JbjULc", e.id)
        assertTrue(e.title.startsWith("Super Cyclone Emergency Shift"))
        assertEquals("2d ago · 31 min", e.album) // the row's line: when, and how long
        assertEquals(31 * 60_000L, e.durationMs)
        assertEquals("495K views", e.views)
    }

    @Test fun showContinuationIsOnItsShelf() {
        val shelf = com.wetune.youtube.findFirst(fixture("podcast/show"), "musicShelfRenderer")
        assertTrue(com.wetune.youtube.continuation(shelf) != null)
    }

    @Test fun podcastsFeedHasShowsAndEpisodes() {
        val s = sections(fixture("podcast/podcasts_in"))
        val shows = s.first { it.title == "Popular shows" }
        assertTrue(shows.cards.isNotEmpty() && shows.cards.all { it.browseId.startsWith("MPSP") })
        val eps = s.first { it.title == "Popular episodes" }
        assertTrue(eps.tracks.isNotEmpty() && eps.tracks.all { it.durationMs > 0 })
    }

    @Test fun episodeLengths() {
        assertEquals(31 * 60_000L, episodeLength("31 min"))
        assertEquals((3 * 60 + 16) * 60_000L, episodeLength("3 hr 16 min"))
        assertEquals(45_000L, episodeLength("45 sec"))
        assertEquals(3_723_000L, episodeLength("1:02:03"))
        assertEquals(0L, episodeLength("Played"))
    }

    @Test fun exploreButtonsAreTheirOwnPages() {
        val links = exploreLinks(JSONObject(javaClass.getResource("/search/explore_in.json")!!.readText()))
        assertEquals(listOf("New releases", "Charts", "Moods & genres", "Podcasts"), links.map { it.title })
        assertEquals(listOf("FEmusic_new_releases", "FEmusic_charts", "FEmusic_moods_and_genres", "FEmusic_non_music_audio"), links.map { it.browseId })
        assertEquals("sgYPRkVtdXNpY19leHBsb3Jl", links[1].params)
    }

    @Test fun everyMoodAndGenre() {
        val g = moodGroups(fixture("search/moods_in"))
        assertEquals(listOf("Moods & moments", "Genres"), g.map { it.first })
        assertTrue(g.sumOf { it.second.size } >= 40) // YouTube offers ~50; Home's chips are only ~10
        assertTrue(g.flatMap { it.second }.all { it.browseId == "FEmusic_moods_and_genres_category" && it.params.isNotEmpty() })
        assertEquals(YouTube.Chip("Chill", g[0].second[0].params, "FEmusic_moods_and_genres_category"), g[0].second[0])
    }
}
