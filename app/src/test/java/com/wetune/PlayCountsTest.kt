package com.wetune

import com.wetune.sources.Card
import com.wetune.sources.Track
import com.wetune.ui2.Route2
import com.wetune.ui2.Tab2
import com.wetune.ui2.kit.PlaysFit
import com.wetune.ui2.kit.menuLine3
import com.wetune.ui2.showsPlays
import com.wetune.youtube.YouTube
import com.wetune.youtube.countOf
import com.wetune.youtube.items
import com.wetune.youtube.topResult
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PlayCountsTest {
    @get:Rule val dir = TemporaryFolder()
    private fun fixture(path: String) = JSONObject(javaClass.getResource(path)!!.readText())
    private fun song(ref: String, views: String = "", source: String = "yt") = Track(source, ref, "T $ref", "A", views = views)

    @Test fun readsOnlyARealCount() {
        for (s in listOf("1.2B plays", "145M views", "231 plays", "1,204 views", "1 play")) assertEquals(s, countOf(s))
        for (s in listOf("0 plays", "No views", "", "6M likes", "655M monthly audience", "3:20", "The 5 plays")) assertEquals("", countOf(s))
    }

    @Test fun pagesThatCarryTheCount() {
        val top = items(fixture("/artist/arijit_singh.json")).tracks
        assertEquals("1B plays", top.first { it.ref == "i1o1p_DD6TU" }.views)
        assertEquals("400K views", top.first { it.ref == "xX27vpdTLOg" }.views) // a video tile
        assertEquals("2B plays", items(fixture("/search/songs_birds_of_a_feather.json")).tracks[0].views)
    }

    /** Search's own answer carries the counts, so its results are hardly ever looked up. */
    @Test fun searchResultsCarryTheCount() {
        assertEquals("1B views", countOf((topResult(fixture("/search/all_birds_of_a_feather.json")) as Track).views))
        val songs = items(fixture("/search/songs_birds_of_a_feather.json")).tracks
        assertTrue(songs.isNotEmpty())
        assertEquals(emptyList<String>(), songs.filter { countOf(it.views).isEmpty() }.map { it.title })
    }

    /** Search's Videos filter: the views come with the row, after the artist; a row without them still reads. */
    @Test fun videoResultsCarryTheirViews() {
        fun row(id: String, vararg line: String) = """{"musicResponsiveListItemRenderer":{"playlistItemData":{"videoId":"$id"},"flexColumns":[{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"T"}]}}},""" +
            """{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[${line.joinToString(",") { """{"text":"$it"}""" }}]}}}]}}"""
        val got = items(JSONObject("""{"contents":[${row("a", "Some Artist", " • ", "2.8M views", " • ", "1:44")},${row("b", "Some Artist", " • ", "3:20")}]}""")).tracks
        assertEquals(listOf("2.8M views", ""), got.map { it.views })
        assertEquals(listOf("Some Artist", "Some Artist"), got.map { it.artist })
    }

    @Test fun theQueueAnswerTellsVideosFromSongs() {
        fun panel(id: String, line: String, album: Boolean) = """{"playlistPanelVideoRenderer":{"videoId":"$id","title":{"runs":[{"text":"T"}]},"longBylineText":{"runs":[{"text":"Artist"},{"text":" • "},""" +
            (if (album) """{"text":"$line","navigationEndpoint":{"browseEndpoint":{"browseId":"MPRE1","browseEndpointContextSupportedConfigs":{"browseEndpointContextMusicConfig":{"pageType":"MUSIC_PAGE_TYPE_ALBUM"}}}}}""" else """{"text":"$line"}""") + "]}}}"
        val root = JSONObject("""{"queueDatas":[${panel("v", "1.8B views", false)},${panel("s", "Album", true)},${panel("p", "Nov 18, 2026", false)}]}""")
        assertEquals(mapOf("v" to "1.8B views", "s" to null, "p" to ""), YouTube.countsOf(root))
    }

    @Test fun theArtistKeepsHalfTheLineAndTheCountIsWholeOrGone() {
        assertEquals(100 to 130, PlaysFit.widths(100, 70, 300)) // room for all: the tail takes what is left
        assertEquals(230 to 0, PlaysFit.widths(400, 70, 300)) // a long artist is cut, the count stays
        assertEquals(100 to 0, PlaysFit.widths(200, 70, 100)) // a small tile: the artist alone
        assertTrue(PlaysFit.shows(230, 70, 300)); assertTrue(!PlaysFit.shows(100, 70, 100))
    }

    /** Runs [on]/off with [tracks] on screen; returns the ids asked for and the counts shown. */
    private fun screen(tracks: List<Track>, on: Boolean = true, until: (CountBook) -> Boolean, asked: MutableList<String> = mutableListOf()): List<String> = runBlocking {
        val book = CountBook(dir.root.resolve("c.tsv"), this, { on }, { ids -> asked += ids; ids.associateWith { if (it.startsWith("s")) null else "5M views" } }, { asked += "search " + it.ref; "1B plays" }, settleMs = 5)
        val rows = tracks.map { launch { book.watch(it) } }
        withTimeout(5_000) { while (!until(book)) delay(5) }
        rows.forEach { it.cancelAndJoin() } // off the screen; the worker saves and ends, and runBlocking waits for it
        asked
    }

    @Test fun nothingIsAskedWhileOffOrForOtherSources() = runBlocking {
        val asked = mutableListOf<String>()
        for ((on, t) in listOf(false to song("v"), true to song("v", source = "local"), true to song("v", source = "saavn"), true to song("v", views = "7M plays"))) {
            val book = CountBook(dir.root.resolve("off.tsv"), this, { on }, { asked += it; emptyMap() }, { asked += it.ref; "" }, settleMs = 1)
            val row = launch { book.watch(t) }
            delay(60); row.cancelAndJoin()
        }
        assertEquals(emptyList<String>(), asked)
    }

    @Test fun asksOnceForAllAndKeepsIt() {
        val rows = listOf(song("v"), song("s1"), song("v")) // the same video twice on screen
        val done = { b: CountBook -> b.shown("v").value == "5M views" && b.shown("s1").value == "1B plays" }
        assertEquals(listOf("v", "s1", "search s1"), screen(rows, until = done))
        assertEquals(emptyList<String>(), screen(rows, until = done)) // the next launch reads the file
    }

    @Test fun onlyAlbumArtistAndPlaylistPagesShowCounts() {
        fun page(id: String) = Route2.Collection(Card(id, "T", "", null))
        val songs = listOf(song("s"))
        for (r in listOf(page("MPREb_1"), page("UC1"), page("VLPL1"), page("lib:Mine"), page("local-1"), Route2.Shelf("A · Songs", songs, emptyList(), artist = true))) assertTrue("$r", showsPlays(r))
        for (r in listOf(page("VLLM"), Route2.Shelf("Quick picks", songs, emptyList())) + Tab2.entries.map { Route2.Root(it) } + listOf("liked", "downloads", "history").map { Route2.Group(it, it) }) assertTrue("$r", !showsPlays(r))
    }

    /** After a fast scroll: four searches at a time, none for a row that left, and the new rows (the song menu's first) next. */
    @Test fun rowsScrolledPastAreDroppedForTheOnesOnScreen() = runBlocking {
        val batches = java.util.Collections.synchronizedList(mutableListOf<List<String>>())
        val searched = java.util.Collections.synchronizedList(mutableListOf<String>())
        val gate = java.util.concurrent.CountDownLatch(1)
        val book = CountBook(dir.root.resolve("s.tsv"), this, { true }, { ids -> batches += ids; ids.associateWith { null } }, { searched += it.ref; gate.await(); "1B plays" }, settleMs = 5)
        val old = (1..15).map { launch { book.watch(song("old$it")) } }
        withTimeout(5_000) { while (searched.size < 4) delay(5) }
        delay(50)
        assertEquals(4, searched.size)
        old.forEach { it.cancelAndJoin() }
        val new = (1..6).map { launch { book.watch(song("new$it")) } }
        val menu = launch { book.watch(song("menu"), first = true) }
        delay(20)
        gate.countDown()
        withTimeout(5_000) { while (searched.size < 11) delay(5) }
        assertEquals(listOf("menu") + (1..6).map { "new$it" }, batches[1])
        assertEquals((1..4).map { "old$it" }.toSet() + "menu" + (1..6).map { "new$it" }, searched.toSet())
        assertEquals(11, searched.size)
        (new + menu).forEach { it.cancelAndJoin() }
    }

    @Test fun theSongMenusThirdLineIsThereFromTheStart() {
        assertEquals("Album", menuLine3("", "Album", mayCome = true)) // before the count: only the text changes
        assertEquals("1.2B plays · Album", menuLine3("1.2B plays", "Album", mayCome = true))
        assertEquals(" ", menuLine3("", "", mayCome = true)) // no album: its place is kept
        assertEquals("1.2B plays", menuLine3("1.2B plays", "", mayCome = true))
        assertEquals("Album", menuLine3("", "Album", mayCome = false)) // switched off, or a file on the phone
        assertEquals(null, menuLine3("", "", mayCome = false))
    }

    @Test fun aFailureWaitsLongerEachTime() {
        assertEquals(listOf(15_000L, 30_000L, 60_000L, 120_000L, 240_000L, 300_000L, 300_000L), (1..7).map(CountBook::backoff))
    }

    @Test fun afterAFailureItWaits() = runBlocking {
        val asks = java.util.concurrent.atomic.AtomicInteger()
        val book = CountBook(dir.root.resolve("f.tsv"), this, { true }, { asks.incrementAndGet(); throw java.io.IOException("429") }, { "" }, settleMs = 1)
        val row = launch { book.watch(song("v")) }
        withTimeout(5_000) { while (asks.get() == 0) delay(5) }
        delay(150)
        assertEquals(1, asks.get())
        row.cancelAndJoin()
        coroutineContext[kotlinx.coroutines.Job]!!.children.forEach { it.cancel() } // the worker, still waiting
    }
}
