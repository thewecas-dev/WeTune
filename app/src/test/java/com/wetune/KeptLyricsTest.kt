package com.wetune

import com.wetune.Lyrics.Line
import com.wetune.Lyrics.Version
import com.wetune.Lyrics.Word
import com.wetune.lyrics.Kept
import com.wetune.sources.Track
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.util.concurrent.CountDownLatch

/** Downloaded songs keep their lyrics: with the download, offline, and gone with it. */
class KeptLyricsTest {
    @get:Rule val tmp = TemporaryFolder()
    private val t = Track("yt", "kept", "Song", "Artist", durationMs = 200_000)
    private val timed = Version(-1, "Song", "Artist", "Album", true,
        listOf(Line(1_000, "Hello world", 2_000, listOf(Word(1_000, 1_400, "Hello "), Word(1_400, 2_000, "world"))), Line(3_000, "Again")),
        source = "BetterLyrics", words = true, durationMs = 200_000)
    private val plain = Version(7, "Song", "Artist", "", false, listOf(Line(-1, "Hello plain")), source = "LRCLIB")

    private val oldDir = Downloads.dir
    private val oldSearch = Lyrics.search

    @Before fun setUp() {
        Downloads.dir = { tmp.root }
        Downloads.file(t).writeText("audio")
        restart()
    }

    @After fun tearDown() { restart(); Downloads.dir = oldDir; Lyrics.search = oldSearch }

    /** As after an app restart: nothing in memory. */
    private fun restart() { Lyrics.clearCache(); Lyrics.choice.clear() }
    private fun online(vararg v: Version) { Lyrics.search = { _, kept -> Lyrics.withKept(v.toList(), kept) } }
    private fun offline() = online()
    private fun keep() = runBlocking { Lyrics.keepSoon(t).join() }

    @Test fun keptOnDownloadAndUsedOffline() {
        online(timed, plain); keep()
        assertNull(Lyrics.cached(t.id)) // on disk only, not in memory
        restart(); offline()
        assertEquals(listOf(timed), Lyrics.versions(t)) // word timing and all
        assertEquals(timed.lines, Lyrics.fetch(t))
    }

    @Test fun removedWithTheDownload() {
        online(timed); keep()
        assertTrue(Kept.file(t).exists())
        runCatching { Downloads.delete(t) } // the library's own file needs Android; the song's files go first
        assertFalse(Downloads.file(t).exists())
        assertTrue(tmp.root.list()!!.isEmpty())
        keep() // a lookup that ends after the removal leaves nothing behind
        assertTrue(tmp.root.list()!!.isEmpty())
    }

    @Test fun downloadUnaffectedByLyricsFailure() {
        Lyrics.search = { _, _ -> throw IOException("no lyrics server") }
        keep()
        assertEquals("audio", Downloads.file(t).readText())
        assertFalse(Kept.file(t).exists()) // so it's tried again later
    }

    @Test fun downloadDoesNotWaitForLyrics() {
        val answer = CountDownLatch(1)
        Lyrics.search = { _, _ -> answer.await(); listOf(timed) }
        val job = Lyrics.keepSoon(t) // returns while the provider is still thinking
        assertTrue(job.isActive)
        answer.countDown()
        runBlocking { job.join() }
        assertEquals(timed, Kept.read(t)!!.version)
    }

    @Test fun pickBeforeTheDownloadIsKept() {
        online(timed, plain)
        Lyrics.versions(t); Lyrics.choice[t.id] = 1
        keep(); restart(); offline()
        assertEquals(plain.lines, Lyrics.fetch(t))
    }

    @Test fun pickedSourceStaysPickedOnline() {
        online(timed, plain)
        Lyrics.versions(t); Lyrics.choice[t.id] = 1
        keep(); restart()
        assertEquals(plain.lines, Lyrics.fetch(t))
        assertEquals(1, Lyrics.choice[t.id])
        assertEquals(listOf(timed, plain), Lyrics.versions(t)) // the others can still be chosen
        assertTrue(Kept.read(t)!!.picked)
    }

    @Test fun choosingLaterReplacesTheKeptOne() {
        online(timed, plain); keep()
        runBlocking { Lyrics.choose(t, 1, Lyrics.versions(t))!!.join() }
        assertEquals(plain, Kept.read(t)!!.version)
    }

    @Test fun keptDoesNotBlockABetterResult() {
        online(plain); keep(); restart()
        Lyrics.search = { _, kept -> Lyrics.rank(Lyrics.withKept(listOf(timed), kept), 200_000, true, t.title, t.artist) }
        assertEquals(listOf(timed, plain), Lyrics.versions(t))
        assertEquals(timed, Kept.read(t)!!.version)
    }

    @Test fun nothingFoundIsRememberedButNeverReplacesKeptLyrics() {
        offline(); keep()
        assertEquals(0L, Kept.file(t).length()); assertTrue(Kept.file(t).exists()); assertNull(Kept.read(t))
        online(timed); keep(); offline(); keep()
        assertEquals(timed, Kept.read(t)!!.version)
    }

    private fun failing(vararg messages: String) {
        Lyrics.search = { t, kept -> messages.forEach { Lyrics.trouble(t.id, IOException(it)) }; listOfNotNull(kept) }
    }
    private val refused = "Request failed (401) for https://lyrics"
    private val day = 24 * 3_600_000L

    @Test fun backgroundAsksAtMostOnceAWeek() {
        for (ask in listOf({ offline() }, { failing(refused) })) { // "no lyrics", then refused
            Kept.file(t).delete()
            assertTrue(Kept.due(t))
            ask(); keep()
            val asked = Kept.file(t).lastModified()
            assertFalse(Kept.due(t, asked + 7 * day - 1)); assertTrue(Kept.due(t, asked + 7 * day))
            Kept.file(t).setLastModified(asked - 8 * day)
            assertTrue(Kept.due(t))
            restart(); keep()
            assertFalse(Kept.due(t)) // the new try starts a new week
        }
    }

    @Test fun noConnectionDoesNotUseUpTheWeek() {
        failing("Unable to resolve host"); keep()
        assertTrue(Kept.due(t)); assertFalse(Kept.file(t).exists())
        failing(refused, "timeout"); keep()
        assertTrue(Kept.due(t))
    }

    @Test fun keptLyricsAreNeverDueOrLostToARefusal() {
        online(timed); keep(); restart()
        failing(refused); keep()
        assertEquals(timed, Kept.read(t)!!.version)
        assertFalse(Kept.due(t, System.currentTimeMillis() + 30 * day))
    }

    @Test fun openingTheLyricsStillAsksWithinTheWeek() {
        failing(refused); keep()
        assertFalse(Kept.due(t))
        assertTrue(Lyrics.versions(t).isEmpty()); assertNull(Lyrics.cached(t.id))
        online(timed)
        assertEquals(listOf(timed), Lyrics.versions(t))
    }

    @Test fun songsNotDownloadedKeepNothing() {
        Downloads.file(t).delete()
        online(timed); Lyrics.versions(t)
        assertTrue(tmp.root.list()!!.isEmpty())
    }
}
