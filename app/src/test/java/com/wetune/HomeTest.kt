package com.wetune

import com.wetune.sources.Card
import com.wetune.sources.Track
import com.wetune.ui.distinctCovers
import com.wetune.ui.Look
import com.wetune.ui.planHome
import com.wetune.ui.greeting
import com.wetune.ui.suggestMood
import com.wetune.youtube.YouTube
import com.wetune.ui.withoutSongs
import com.wetune.ui.rankArtists
import com.wetune.ui.shelfName
import com.wetune.youtube.Section
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeTest {
    @Test fun namesShelvesOurWay() {
        assertEquals("Top picks for you" to "", shelfName("Quick picks", "", "Songs for you"))
        assertEquals("More like Arijit Singh" to "", shelfName("Arijit Singh", "SIMILAR TO", "Playlists"))
        // unknown shelves: named by content, YouTube's theme kept as the small line
        assertEquals("Playlists" to "Hindi Hits", shelfName("Hindi Hits", "", "Playlists"))
        assertEquals("Playlists" to "Discover mix", shelfName("Discover mix", "", "Playlists"))
    }

    @Test fun eachShelfTakesTheOneLayoutItsContentCallsFor() {
        fun t(n: Int) = Track("yt", "v$n", "song $n", "someone")
        fun p(n: Int) = Card("VLPL$n", "playlist $n", "Playlist", null)
        fun a(n: Int) = Card("UC$n", "artist $n", "Artist", null)
        fun look(s: Section) = com.wetune.ui.lookFor(s)
        assertEquals(Look.QuickPicks, look(Section("Quick picks", (1..6).map(::t), emptyList())))
        assertEquals(Look.QuickPicks, look(Section("Top songs", (1..6).map(::t), emptyList()))) // a chart: song pages with places
        assertEquals(Look.VideoCarousel, look(Section("Music videos", (1..6).map(::t), emptyList(), wide = true)))
        assertEquals(Look.AlbumCarousel, look(Section("Mixed for you", emptyList(), (1..6).map(::p))))
        assertEquals(Look.ArtistCircles, look(Section("Artists", emptyList(), (1..6).map(::a))))
        // mixed shelves go by what they hold more of
        assertEquals(Look.AlbumCarousel, look(Section("Forgotten favorites", listOf(t(1)), (1..4).map(::p))))
        assertEquals(Look.QuickPicks, look(Section("Mixed", (1..5).map(::t), listOf(p(9)))))
    }

    @Test fun homePlanKeepsFeedOrder() {
        val blocks = listOf("songs", "playlists", "videos", "artists")
        val looks = mapOf("songs" to Look.QuickPicks, "playlists" to Look.AlbumCarousel, "videos" to Look.VideoCarousel, "artists" to Look.ArtistCircles)
        assertEquals(blocks.map { it to looks.getValue(it) }, planHome(blocks) { looks.getValue(it) })
    }

    @Test fun speedDialAndSongsHaveAPlaceEvenWithoutTheUsualShelves() {
        fun t(n: Int) = Track("yt", "v$n", "song $n", "someone")
        fun p(n: Int) = Card("VLPL$n", "playlist $n", "Playlist", null)
        fun a(n: Int) = Card("UC$n", "artist $n", "Artist", null)
        // no Speed dial, no Quick picks, no song shelf: playlists, artists, and songs only inside a mixed shelf
        val feed = listOf(Section("Albums for you", emptyList(), (1..6).map(::p)), Section("Artists", emptyList(), (1..6).map(::a)), Section("Mixed", (1..5).map(::t), listOf(p(9))))
        assertTrue(com.wetune.ui.anyPicks(feed) != null)
        assertTrue(!com.wetune.ui.hasSongShelf(feed))
        val songs = com.wetune.ui.songsFrom(feed)!!
        assertTrue(songs.tracks.isNotEmpty() && songs.cards.isEmpty())
        assertEquals(Look.QuickPicks, com.wetune.ui.lookFor(songs))
    }

    @Test fun homeShowsEachSongOnceWhereItCan() {
        fun t(ref: String, title: String, by: String) = Track("yt", ref, title, by)
        val seen = HashSet<String>()
        val first = com.wetune.ui.dedupe(com.wetune.youtube.Section("a", listOf(t("1", "Hukum", "Anirudh"), t("2", "Kissik", "Sublahshini"), t("3", "Badass", "Anirudh"), t("4", "Leo", "Anirudh")), emptyList()), seen)
        assertEquals(4, first.tracks.size)
        // the video of Hukum (another id, another title) and Kissik again are dropped; four new ones are left
        val later = com.wetune.youtube.Section("b", listOf(t("9", "Hukum (Official Video)", "Anirudh Ravichander, Rajinikanth"), t("2", "Kissik", "Sublahshini"), t("5", "A", "x"), t("6", "B", "x"), t("7", "C", "x"), t("8", "D", "x")), emptyList())
        assertEquals(listOf("A", "B", "C", "D"), com.wetune.ui.dedupe(later, seen).tracks.map { it.title })
        // a shelf that would be left too thin keeps its duplicates
        val thin = com.wetune.youtube.Section("c", listOf(t("1", "Hukum", "Anirudh"), t("2", "Kissik", "Sublahshini"), t("10", "E", "y")), emptyList())
        assertEquals(3, com.wetune.ui.dedupe(thin, seen).tracks.size)
    }

    @Test fun ranksArtistsByPlays() {
        fun a(n: String) = Card("UC$n", n, "Artist", null)
        var n = 0
        fun t(by: String) = Track("yt", "v${n++}", "song", by)
        val library = listOf(a("Alka Yagnik"), a("Anirudh Ravichander"), a("Lady Gaga"), a("Bruno Mars"))
        val played = listOf(t("Lady Gaga, Bruno Mars"), t("Anirudh Ravichander"), t("Anirudh Ravichander"), t("anirudh ravichander"), t("Lady Gaga"))
        // most played first; never-played ones keep their library order after
        assertEquals(listOf("Anirudh Ravichander", "Lady Gaga", "Bruno Mars", "Alka Yagnik"), rankArtists(library, played).map { it.title })
    }

    @Test fun eachMoodGetsItsOwnPicture() {
        // every mood's feed opens on the same shared shelf ("shared"); each should still get a cover of its own
        val romance = listOf("shared", "r1", "r2")
        val relax = listOf("shared", "x1")
        val feelGood = listOf("shared")
        assertEquals(listOf("r1", "x1", "shared", null), distinctCovers(listOf(romance, relax, feelGood, emptyList())))
    }

    @Test fun suggestsAMoodForTheTimeOfDay() {
        val chips = listOf("Energize", "Relax", "Feel good", "Workout", "Commute", "Focus", "Party", "Romance", "Sleep").map { YouTube.Chip(it, it) }
        assertEquals("Energize", suggestMood(chips, hour = 7)?.title)
        assertEquals("Focus", suggestMood(chips, hour = 14)?.title)
        assertEquals("Relax", suggestMood(chips, hour = 19)?.title) // no Chill on Home: the next calm one
        assertEquals("Chill", suggestMood(chips + YouTube.Chip("Chill", "c"), hour = 19)?.title)
        assertEquals("Sleep", suggestMood(chips, hour = 1)?.title)
        assertEquals("Hindi", suggestMood(listOf(YouTube.Chip("Hindi", "h")), hour = 19)?.title) // none matches: the first
        assertEquals(null, suggestMood(emptyList()))
    }

    @Test fun greetsByTimeOfDay() {
        assertEquals("Good evening, Vikas", greeting("Vikas M", hour = 19))
        assertEquals("Good morning", greeting(null, hour = 7))
        assertEquals("Good night", greeting("  ", hour = 2))
    }

    @Test fun moodFeedIsTheMoodsOwn() {
        // FEmusic_home with the Workout chip's own params: the request music.youtube.com makes when the chip is tapped
        // (signed out, gl=IN, trimmed). Its shelves are the mood's, not the general Home's
        val s = com.wetune.youtube.sections(JSONObject(javaClass.getResource("/home/mood_workout.json")!!.readText()))
        assertEquals(listOf("In the gym", "Cardio", "Outdoor"), s.map { it.title })
        assertEquals("Bollywood Workout", s[0].cards.first().title)
        assertTrue(s.all { it.cards.size == 10 })
    }

    @Test fun deDupeNeverGuts() {
        fun t(n: Int) = Track("yt", "v$n", "song $n", "someone")
        // Played before minus Jump back in's songs: fine while 4+ items stay, skipped when it would leave fewer
        val again = com.wetune.youtube.Section("Listen again", (1..6).map(::t), emptyList())
        assertEquals(listOf("v3", "v4", "v5", "v6"), withoutSongs(again, setOf("yt:v1", "yt:v2")).tracks.map { it.ref })
        assertEquals(6, withoutSongs(again, setOf("yt:v1", "yt:v2", "yt:v3")).tracks.size)
    }
}
