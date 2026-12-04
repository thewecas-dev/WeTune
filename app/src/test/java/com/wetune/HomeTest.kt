package com.wetune

import com.wetune.sources.Card
import com.wetune.sources.Track
import com.wetune.ui.distinctCovers
import com.wetune.ui.Look
import com.wetune.ui.planHome
import com.wetune.ui.greeting
import com.wetune.ui.listRows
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

    @Test fun homePlanKeepsSpeedDialUpTopAndNoTwoLooksInARow() {
        val blocks = (1..9).map { "s$it" } + "moods"
        // s9: videos only; other even: song shelves (Quick picks twice); odd: playlist shelves (posters twice)
        val looks = { b: String ->
            when {
                b == "moods" -> emptyList()
                b == "s9" -> listOf(Look.VideoCarousel)
                b.last().code % 2 == 0 -> listOf(Look.QuickPicks, Look.QuickPicks, Look.QuickTiles)
                else -> listOf(Look.NamePosters, Look.NamePosters, Look.MixStrips, Look.PinnedIntro, Look.QuickPicks)
            }
        }
        val tops = HashSet<List<Any?>>()
        repeat(200) { seed ->
            val p = planHome(blocks, looks, speedDial = true, seed = seed.toLong())
            // the top three: Speed dial, the first song shelf as song pages, the first playlist shelf as posters, in the seed's order
            assertTrue(p.speedAt in 0..2)
            assertEquals(setOf("s2" to Look.QuickPicks, "s1" to Look.NamePosters), p.items.take(2).toSet())
            tops += p.items.take(2).toMutableList<Any?>().apply { add(p.speedAt, "speed dial") }
            // then the videos rail, posters again, the collection rail
            assertEquals(listOf("s9" to Look.VideoCarousel, "s3" to Look.NamePosters, "s5" to Look.PinnedIntro), p.items.subList(2, 5))
            assertEquals(blocks.toSet(), p.items.map { it.first }.toSet())
            p.items.zipWithNext().forEach { (a, b) -> if (a.second != null) assertTrue(a.second != b.second) }
            val again = planHome(blocks, looks, speedDial = true, seed = seed.toLong())
            assertEquals(p.items, again.items) // same seed, same page
        }
        assertEquals(6, tops.size) // every order of the top three comes up
        // no Speed dial: the other two still lead
        val noSpeed = planHome(blocks, looks, speedDial = false, seed = 1)
        assertEquals(-1, noSpeed.speedAt)
        assertEquals(setOf(Look.QuickPicks, Look.NamePosters), noSpeed.items.take(2).map { it.second }.toSet())
        // no video shelf: posters never twice in a row, the collection rail still follows the top
        repeat(50) { seed ->
            val noVideo = planHome(blocks - "s9", looks, speedDial = true, seed = seed.toLong())
            noVideo.items.zipWithNext().forEach { (a, b) -> if (a.second != null) assertTrue(a.second != b.second) }
            assertTrue(noVideo.items.subList(2, 4).any { it.second == Look.PinnedIntro })
        }
        // a new seed deals another page
        assertTrue((0L..20L).map { planHome(blocks, looks, true, it).items }.toSet().size > 1)
    }

    @Test fun speedDialAndSongPagesAlwaysLeadEvenWithoutTheUsualShelves() {
        fun t(n: Int) = Track("yt", "v$n", "song $n", "someone")
        fun p(n: Int) = Card("VLPL$n", "playlist $n", "Playlist", null)
        fun a(n: Int) = Card("UC$n", "artist $n", "Artist", null)
        // no Speed dial, no Quick picks, no song shelf: playlists, artists, and songs only inside a mixed shelf
        val feeds = listOf(
            listOf(Section("Albums for you", emptyList(), (1..6).map(::p)), Section("Artists", emptyList(), (1..6).map(::a)), Section("Mixed", (1..5).map(::t), listOf(p(9)))),
            listOf(Section("Playlists", emptyList(), (1..6).map(::p))), // no songs anywhere
        )
        feeds.forEach { feed ->
            val speed = com.wetune.ui.anyPicks(feed)
            assertTrue(speed != null)
            val blocks = if (com.wetune.ui.hasSongShelf(feed)) feed else feed + listOfNotNull(com.wetune.ui.songsFrom(feed))
            repeat(30) { seed ->
                val plan = planHome(blocks, { com.wetune.ui.looksFor(it) }, speedDial = speed != null, seed = seed.toLong())
                assertTrue(plan.speedAt in 0..2)
                // song pages within the top three, beside Speed dial; songs when the feed has any
                val top = plan.items.take(2)
                val pages = top.firstOrNull { it.second == Look.QuickPicks }
                assertTrue(pages != null)
                if (feed.any { it.tracks.isNotEmpty() }) assertTrue(pages!!.first.tracks.isNotEmpty() && pages.first.cards.isEmpty())
            }
        }
    }

    @Test fun everyShelfShapeCanTakeTheSpotlight() {
        fun t(n: Int) = Track("yt", "v$n", "song $n", "someone")
        fun p(n: Int) = Card("VLPL$n", "playlist $n", "Playlist", null)
        // RecordShelf and MixStrips share one scroll-driven spotlight: all playlists, all songs and a mix of both reach it
        val playlists = com.wetune.ui.looksFor(Section("Mixed for you", emptyList(), (1..6).map(::p)))
        assertTrue(Look.MixStrips in playlists && Look.RecordShelf in playlists)
        assertTrue(Look.RecordShelf in com.wetune.ui.looksFor(Section("Songs", (1..6).map(::t), emptyList())))
        assertTrue(Look.RecordShelf in com.wetune.ui.looksFor(Section("Mixed", (1..3).map(::t), listOf(p(1)))))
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

    @Test fun listShelvesShowSongsAndAlbumsAndDeDupeNeverGuts() {
        fun t(n: Int) = Track("yt", "v$n", "song $n", "someone")
        fun c(n: Int) = Card("MPRE$n", "album $n", "Album", null)
        // Not heard in a while: one song and four albums used to show as one row
        val forgotten = com.wetune.youtube.Section("Forgotten favorites", listOf(t(1)), listOf(c(1), c(2), c(3), c(4)))
        assertEquals(5, listRows(forgotten).size)
        // Played before minus Jump back in's songs: fine while 4+ items stay, skipped when it would leave fewer
        val again = com.wetune.youtube.Section("Listen again", (1..6).map(::t), emptyList())
        assertEquals(listOf("v3", "v4", "v5", "v6"), withoutSongs(again, setOf("yt:v1", "yt:v2")).tracks.map { it.ref })
        assertEquals(6, withoutSongs(again, setOf("yt:v1", "yt:v2", "yt:v3")).tracks.size)
    }
}
