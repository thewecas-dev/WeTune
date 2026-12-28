package com.wetune

import com.wetune.sources.Card
import com.wetune.sources.Track
import com.wetune.ui2.ArtistShelves
import com.wetune.ui2.EditOrder
import com.wetune.ui2.HomePlan
import com.wetune.ui2.Kinds
import com.wetune.ui2.LibraryGrid
import com.wetune.ui2.PlaylistCovers
import com.wetune.ui2.SearchSections
import com.wetune.youtube.Section
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Phase 6: the screens' pure logic (Home order, Library filter and sort, Search sections, edit-mode reorder). */
class Ui2ScreensTest {
    private fun song(n: String) = Track("yt", "id$n", "Song $n", "Artist $n", art = "https://lh3.googleusercontent.com/$n=w120-h120")
    private fun songs(from: Int, n: Int) = (from until from + n).map { song("$it") }
    private fun album(n: String) = Card("MPRE$n", "Album $n", "Album • Someone • 2023", null)
    private fun artist(n: String) = Card("UC$n", "Artist $n", "Artist", null)
    private fun mix(n: String) = Card("RDCLAK$n", "Mix $n", "Playlist • YouTube Music", null)

    @Test fun homeGoesByIntentKeepingFeedOrderWithin() {
        val feed = listOf(
            Section("New releases", emptyList(), (1..5).map { album("$it") }),
            Section("Listen again", songs(10, 5), emptyList()),
            Section("Quick picks", songs(20, 6), emptyList()),
            Section("Mixed for you", emptyList(), (1..4).map { mix("$it") }),
        )
        val plan = HomePlan.of(feed, dial = Section("Speed dial", songs(40, 6), emptyList()), yours = listOf(artist("a")), trending = null)
        assertEquals(
            listOf(HomePlan.Intent.Continue, HomePlan.Intent.ForYou, HomePlan.Intent.ForYou, HomePlan.Intent.Discover, HomePlan.Intent.Yours, HomePlan.Intent.Yours),
            plan.map { it.intent },
        )
        assertEquals(listOf("Continue", "Top picks for you", "Made for you", "New for you", "Played before", "Your artists"), plan.map { it.title })
        assertEquals(
            listOf(HomePlan.Shape.SpeedDial, HomePlan.Shape.Songs, HomePlan.Shape.Mixes, HomePlan.Shape.Tiles, HomePlan.Shape.Songs, HomePlan.Shape.Artists),
            plan.map { it.shape },
        )
    }

    private val quick = Section("Quick picks", songs(20, 6), emptyList())
    private val fresh = Section("New releases", emptyList(), (1..5).map { album("$it") })
    private val mixed = Section("Mixed for you", emptyList(), (1..4).map { mix("$it") })
    private val songMixes = Section("Song mixes", songs(60, 20), emptyList())
    private val forYou = Section("Albums for you", emptyList(), (6..9).map { album("$it") })
    private fun home(vararg feed: Section) = HomePlan.of(feed.toList(), dial = Section("Speed dial", songs(40, 6), emptyList()), yours = listOf(artist("a")), trending = null)
    /** The block Moods and genres comes right after. */
    private fun before(plan: List<HomePlan.Block>) = plan.getOrNull(HomePlan.moodsAt(plan) - 1)?.title

    @Test fun moodsComeRightAfterTheSongMixes() {
        assertEquals("Song mixes", before(home(quick, fresh, songMixes, forYou)))
        assertEquals("Song mixes", before(home(mixed, fresh, quick, songMixes))) // both kinds of mixes: Song mixes counts
        assertEquals("Song mixes", before(home(songMixes, mixed)))
        assertEquals("Made for you", before(home(quick, fresh, mixed, forYou)))
        assertEquals("Top picks for you", before(home(fresh, quick, forYou))) // none: after Continue and the first shelf
        assertEquals("Continue", before(home().take(1)))
        assertEquals(0, HomePlan.moodsAt(emptyList()))
    }

    /** Each step of a feed coming in only adds below what's shown, down to and with Moods and genres. */
    @Test fun lateMixesNeverPushAwayWhatsShown() {
        fun shown(feed: List<Section>, done: Boolean): List<String> {
            val plan = HomePlan.settled(home(*feed.toTypedArray()), done)
            return if (HomePlan.placed(plan, done)) plan.map { it.title }.toMutableList().apply { add(HomePlan.moodsAt(plan), "moods") }.let { it.take(it.indexOf("moods") + 1) } else plan.map { it.title }
        }
        for (feed in listOf(listOf(fresh, quick, forYou, songMixes), listOf(mixed, forYou, fresh, songMixes, quick), listOf(fresh, quick, forYou), listOf(fresh, forYou, mixed))) {
            val steps = (1..feed.size).map { shown(feed.take(it), false) } + listOf(shown(feed, true))
            steps.zipWithNext { a, b -> assertEquals(a, b.take(a.size)) }
            assertEquals("moods", steps.last().last())
        }
        assertEquals(listOf("Continue"), shown(listOf(fresh), false)) // what may still move isn't shown yet
        assertEquals(listOf("Continue", "New for you", "moods"), shown(listOf(fresh), true))
    }

    /** What Continue is made from never shows again as a shelf, and all of it is in Continue (the grid, or its "›"). */
    @Test fun theSpeedDialShowsOnce() {
        val mine = songs(80, 12)
        fun plan(vararg feed: Section) = HomePlan.of(feed.toList(), HomePlan.dialSource(com.wetune.ui.speedDialOf(feed.toList()), mine, true), emptyList(), null)
        for (name in listOf("Speed dial", "Listen again")) for (n in listOf(1, 3, 6, 7, 12)) {
            val own = songs(40, n)
            val p = plan(quick, Section(name, own, emptyList(), ordered = own), songMixes, fresh)
            assertEquals("$name $n", listOf("Continue", "Top picks for you", "Song mixes", "New for you"), p.map { it.title })
            assertEquals(own, HomePlan.dial(p[0].section).take(n)) // its own items first
            assertEquals("Song mixes", before(p))
        }
        // cards count too
        val pins = (30..32).map { album("$it") }
        assertEquals(listOf("Continue", "Song mixes"), plan(Section("Speed dial", emptyList(), pins, ordered = pins), songMixes).map { it.title })
        // none: your top picks stand in, and every shelf stays
        assertEquals(listOf("Continue", "Top picks for you", "Song mixes", "New for you"), plan(quick, songMixes, fresh).map { it.title })
        // both of YouTube's: Speed dial is Continue, Listen again keeps its shelf
        val again = songs(10, 5); val own = songs(40, 3)
        assertEquals(listOf("Continue", "Song mixes", "Played before"), plan(Section("Listen again", again, emptyList(), ordered = again), Section("Speed dial", own, emptyList(), ordered = own), songMixes).map { it.title })
    }

    @Test fun aShelfKeepsItsKeyWhenOneComesInAbove() {
        val a = home(quick, fresh); val b = home(quick, fresh, songMixes)
        assertEquals(HomePlan.keys(a), HomePlan.keys(b).filter { "Song mixes" !in it })
        val twice = home(fresh, fresh.copy(cards = (20..25).map { album("$it") }))
        assertEquals(twice.size, HomePlan.keys(twice).toSet().size)
    }

    @Test fun moodGradientsAreStablePerMoodAndDistinct() {
        assertEquals(com.wetune.ui2.MoodPalette.of("Chill"), com.wetune.ui2.MoodPalette.of("Chill")) // never changes
        assertEquals(3, com.wetune.ui2.MoodPalette.of("Some genre").size)
        assertEquals(com.wetune.ui2.MoodPalette.of("Indian Pop"), com.wetune.ui2.MoodPalette.of("Indian Pop"))
        assertTrue(com.wetune.ui2.MoodPalette.hue("Chill") != com.wetune.ui2.MoodPalette.hue("Party"))
        // one hue per mood (all stops within ±4°), and dark enough for the white title (WCAG 4.5:1) on every stop
        (listOf("Chill", "Feel good", "Workout", "Party", "Romance", "Focus", "Classical", "Folk", "Rock") + (0 until 40).map { "Genre $it" }).forEach { m ->
            val stops = com.wetune.ui2.MoodPalette.of(m)
            val h0 = hueOf(stops.first())
            stops.forEach { c ->
                val d = Math.abs(hueOf(c) - h0).let { minOf(it, 360f - it) }
                assertTrue("$m $c hue off by $d", d <= 4f)
                assertTrue("$m $c", 1.05f / (c.luminance() + 0.05f) >= 4.5f)
            }
        }
    }

    /** A mood's page is its card's hue (the card's own deep end in the dark), with the inks and the emblem readable on it. */
    @Test fun aMoodsPageIsItsCardsColour() {
        assertEquals(com.wetune.ui2.MoodPalette.of("Relax").first(), com.wetune.ui2.MoodPalette.page("Relax", dark = true))
        for (m in listOf("Relax", "Chill", "Feel good", "Workout", "Party", "Classical", "Folk", "Kids") + (0 until 60).map { "Genre $it" }) for (c in listOf(com.wetune.ui2.Dark2, com.wetune.ui2.Light2)) {
            val page = com.wetune.ui2.MoodPalette.page(m, c.dark)
            val card = com.wetune.ui2.MoodPalette.hue(m)
            for (x in listOf(page, com.wetune.ui2.kit.Emblem.fill(page, c))) assertTrue("$m", Math.abs(hueOf(x) - card).let { minOf(it, 360f - it) } <= 4f)
            assertTrue("$m", com.wetune.ui2.kit.EntryLook.inkContrast(page, c) >= 4.5f)
            assertTrue("$m", com.wetune.ui.contrast(com.wetune.ui2.kit.Emblem.ink(page, c), com.wetune.ui2.kit.Emblem.fill(page, c)) >= 4.5f)
            assertTrue("$m", com.wetune.ui.contrast(com.wetune.ui2.kit.Emblem.fill(page, c), page) >= 1.6f)
        }
    }

    @Test fun homesLogoShrinksSmoothlyAcrossTheFirstItem() {
        val s = com.wetune.ui2.HomeShrink
        assertEquals(1f, s.scale(0, 0f), 0f)
        assertEquals(s.scale(0, s.HEAD.value), s.scale(1, 0f), 1e-6f) // no jump where the greeting's row leaves
        assertEquals(s.SMALL, s.scale(1, 80f), 1e-6f); assertEquals(s.SMALL, s.scale(7, 0f), 1e-6f)
    }

    /** Pulling Home: the spinner stays between the greeting (which ends at [below]) and the page, whatever the screen's density. */
    @Test fun thePullsSpinnerStaysInTheGap() {
        val g = com.wetune.ui2.PullGap
        for (d in listOf(1f, 2.15f, 3.5f)) {
            val size = 24f * d; val threshold = 72f * d; val below = 90f * d
            for (i in 0..200) {
                val pull = threshold * i / 100
                if (g.alpha(pull, size, threshold) == 0f) continue
                val top = g.top(pull, size, below)
                assertTrue("$pull", top >= below && top + size <= below + pull)
            }
            assertEquals(0f, g.alpha(0f, size, threshold), 0f)
            assertEquals(1f, g.alpha(threshold * g.HOLD, size, threshold), 1e-6f) // in full while refreshing
        }
    }

    private fun hueOf(c: androidx.compose.ui.graphics.Color): Float {
        val max = maxOf(c.red, c.green, c.blue); val d = max - minOf(c.red, c.green, c.blue)
        val h = when (max) { c.red -> ((c.green - c.blue) / d).mod(6f); c.green -> (c.blue - c.red) / d + 2f; else -> (c.red - c.green) / d + 4f }
        return h * 60f
    }

    @Test fun searchRecentlyPlayedIsSongsOnlyAndRecentsMatchWhileTyping() {
        val a = song("1"); val b = song("2")
        assertEquals(listOf(a, b), SearchSections.played(listOf(a, album("x"), b, a)))
        assertEquals(listOf("Anirudh hits"), SearchSections.recentMatches(listOf("anirudh", "Anirudh hits", "rahman"), "anirudh"))
    }

    @Test fun homeShowsEachSongOnce() {
        val same = songs(1, 6)
        val plan = HomePlan.of(listOf(Section("Quick picks", same + songs(10, 4), emptyList())), dial = Section("Speed dial", same, emptyList()), yours = emptyList(), trending = null)
        assertEquals(songs(10, 4), plan[1].section.tracks) // Speed dial's songs leave the shelf below
    }

    @Test fun onlyVideosTakeTheVideoShape() {
        val v = Section("Music videos", songs(1, 4), emptyList(), wide = true)
        assertEquals(HomePlan.Shape.Videos, HomePlan.shapeOf(v))
        assertEquals(HomePlan.Shape.Artists, HomePlan.shapeOf(Section("Artists", emptyList(), listOf(artist("1"), artist("2")))))
    }

    @Test fun songShelvesShowEverySongInColumnsOfFour() {
        // a song mix (songs, at most a stray playlist) is a song shelf; playlists stay tiles, videos stay videos
        assertEquals(HomePlan.Shape.Songs, HomePlan.shapeOf(Section("Song mix", songs(1, 10), emptyList())))
        assertEquals(HomePlan.Shape.Songs, HomePlan.shapeOf(Section("Listen again", songs(1, 5), listOf(Card("VLPL1", "p", "Playlist", null)))))
        // every song, in order, four to a column; tapping index i plays the shelf from i (the indices are the queue's)
        assertEquals(listOf(listOf(0, 1, 2, 3), listOf(4, 5, 6, 7), listOf(8, 9)), HomePlan.songColumns(10))
        assertEquals((0 until 10).toList(), HomePlan.songColumns(10).flatten())
        assertEquals(1, HomePlan.songColumns(4).size) // ≤ 4: one plain list
        assertEquals(emptyList<List<Int>>(), HomePlan.songColumns(0))
    }

    @Test fun libraryFiltersAndSorts() {
        val all = listOf(Card("VLPL1", "Zed", "Playlist", null), album("b"), artist("c"), Card("PL2", "Alpha", "Playlist", null))
        assertEquals(listOf("VLPL1", "PL2"), LibraryGrid.filter(all, 1).map { it.browseId })
        assertEquals(listOf("MPREb"), LibraryGrid.filter(all, 2).map { it.browseId })
        assertEquals(listOf("UCc"), LibraryGrid.filter(all, 3).map { it.browseId })
        assertEquals(all, LibraryGrid.filter(all, 0))
        assertEquals(listOf("Album b", "Alpha", "Artist c", "Zed"), LibraryGrid.sort(all, "name", emptyList()).map { it.title })
        // recently played first, the rest in place
        assertEquals(listOf("UCc", "PL2", "VLPL1", "MPREb"), LibraryGrid.sort(all, "recent", listOf("UCc", "PL2")).map { it.browseId })
        assertEquals(all, LibraryGrid.sort(all, "added", listOf("UCc")))
    }

    @Test fun searchSectionsDropTheTopResultAndEmptyKinds() {
        val top = song("1")
        val s = SearchSections.of(top, mapOf("songs" to listOf(top, song("2")), "videos" to emptyList(), "artists" to listOf(artist("x"))))
        assertEquals(listOf("songs", "artists"), s.map { it.first })
        assertEquals(listOf(song("2")), s[0].second)
        assertEquals(null, SearchSections.kindOf(0))
        assertEquals("videos", SearchSections.kindOf(SearchSections.FILTERS.indexOf("Videos")))
        assertEquals("Artist", SearchSections.label(artist("x")))
        assertEquals("Album", SearchSections.label(album("y")))
    }

    @Test fun editMovesRows() {
        val l = listOf("a", "b", "c", "d")
        assertEquals(listOf("b", "c", "a", "d"), EditOrder.move(l, 0, 2))
        assertEquals(listOf("d", "a", "b", "c"), EditOrder.move(l, 3, 0))
        assertEquals(l, EditOrder.move(l, 1, 1))
        assertEquals(l, EditOrder.move(l, 9, 0))
        assertEquals(2, EditOrder.target(1, 70f, 64f, 4)) // past half a row: the next place
        assertEquals(1, EditOrder.target(1, 20f, 64f, 4))
        assertEquals(3, EditOrder.target(1, 900f, 64f, 4)) // never past the end
        assertEquals(0, EditOrder.target(1, -900f, 64f, 4))
    }

    @Test fun playlistCoversRoundTrip() {
        var s = PlaylistCovers.put("", "lib:Gym", "content://a")
        s = PlaylistCovers.put(s, "PL1", "https://x")
        assertEquals(mapOf("lib:Gym" to "content://a", "PL1" to "https://x"), PlaylistCovers.parse(s))
        s = PlaylistCovers.put(s, "lib:Gym", null)
        assertEquals(mapOf("PL1" to "https://x"), PlaylistCovers.parse(s))
    }

    @Test fun mixesLoadTheirPageFromTheirRadio() {
        fun radio(id: String) = Kinds.radio(Card(id, "", "", null))
        assertEquals("RDMM", radio("VLRDMM")) // My Mix
        assertEquals("RDAMVMabc", radio("VLRDAMVMabc"))
        assertEquals("RDEMxyz", radio("VLRDEMxyz"))
        assertEquals("RDTMAKq", radio("VLRDTMAKq"))
        assertEquals(null, radio("VLRDCLAKq")) // a real playlist: browsed like any other
        assertEquals(null, radio("VLPL1"))
        assertEquals(null, radio("RDAMVMabc")) // no VL: not a mix tile
        assertEquals(null, radio("MPREx"))
    }


    @Test fun kindsAndArtistShelves() {
        assertTrue(Kinds.artist(artist("1"))); assertTrue(Kinds.album(album("1"))); assertTrue(Kinds.mix(Card("VLRDx", "", "", null)))
        assertFalse(Kinds.playlist(album("1")))
        val sorted = ArtistShelves.of(listOf(
            Section("Albums", emptyList(), listOf(album("1"))),
            Section("Singles", emptyList(), listOf(album("2"))),
            Section("Videos", songs(1, 2), emptyList()),
            Section("Fans might also like", emptyList(), listOf(artist("2"))),
            Section("Featured on", emptyList(), listOf(Card("VLPL", "P", "Playlist", null))),
        ))
        assertEquals(listOf("MPRE1"), sorted.albums.map { it.browseId })
        assertEquals(listOf("MPRE2"), sorted.singles.map { it.browseId })
        assertEquals(2, sorted.videos.size)
        assertEquals(listOf("UC2"), sorted.similar.map { it.browseId })
        assertEquals(listOf("Featured on"), sorted.other.map { it.title })
    }

    @Test fun strapOnlyWhenItDiffersFromTheTitle() {
        assertEquals("", HomePlan.strap("Song mixes", "Song mixes"))
        assertEquals("", HomePlan.strap("fresh drops ", "Fresh drops"))
        assertEquals("Because you like Anirudh", HomePlan.strap("Because you like Anirudh", "Similar artists"))
        // through the plan: a feed shelf named by YouTube alone keeps no strap
        val plan = HomePlan.of(listOf(Section("Song mixes", emptyList(), (1..4).map { mix("$it") })), dial = null, yours = emptyList(), trending = null)
        assertEquals("", plan.single().line)
    }
}
