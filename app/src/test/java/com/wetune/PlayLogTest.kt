package com.wetune

import com.wetune.sources.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime

class PlayLogTest {
    @get:Rule val dir = TemporaryFolder()
    private val t0 = 1_798_741_800_000 // 2026-12-31T18:30Z: midnight, 1 January 2027 in India
    private val india = 330
    private fun song(id: String, ms: Long = 200_000) = Track("yt", id, "Song $id", "Artist", "Album", "https://x/$id", ms)
    private val log get() = File(dir.root, "plays.log")
    private fun book() = PlayBook(dir.root)
    private fun PlayBook.all() = between(LocalDateTime.MIN, LocalDateTime.MAX)

    /** A player whose clock the test moves. */
    private inner class Fake(book: PlayBook, var clock: Long = 0) {
        val meter = Meter(book::save)
        var t = song("a"); var pos = 0L; var on = false
        fun now() = Meter.Now(t, on, pos, t.durationMs, clock, t0 + clock, india)
        fun play() { on = true; meter.at(now()) }
        fun pause() { on = false; meter.at(now()) }
        fun wait(s: Int) { clock += s * 1000L; if (on) pos += s * 1000L }
        fun song(next: Track) { meter.end(clock); t = next; pos = 0; meter.at(now()) }
    }

    @Test fun countsAt30SecondsOrHalf() {
        fun l(ms: Long, length: Long) = Listen(song("a"), 0, 0, ms, 0, length).counts
        assertTrue(l(30_000, 200_000)); assertTrue(!l(29_999, 200_000))
        assertTrue(l(20_000, 40_000)); assertTrue(!l(19_999, 40_000))
        assertTrue(l(30_000, 0)); assertTrue(!l(29_999, 0)) // length unknown
    }

    @Test fun onlySoundCounts() {
        val b = book(); val p = Fake(b)
        p.play(); p.wait(10); p.pause(); p.wait(600); p.play(); p.pos = 150_000; p.meter.at(p.now()); p.wait(10); p.song(song("b"))
        assertEquals(0, b.all().size) // 20 s heard, however far the jump and long the pause
        p.wait(45); p.song(song("c"))
        assertEquals(listOf("yt:b" to 45_000L), b.all().map { it.track.id to it.ms })
    }

    @Test fun skippedSongIsntCountedAndRepeatsAre() {
        val b = book(); val p = Fake(b)
        p.play(); p.wait(200); p.song(song("a")); p.wait(200); p.song(song("b")); p.wait(5); p.song(song("c"))
        assertEquals(listOf("yt:a", "yt:a"), b.all().map { it.track.id })
        assertEquals(1, log.readLines().count { it.startsWith("{") }) // details once
    }

    @Test fun backToTheStartIsAnotherPlayOnlyOnceMostlyHeard() {
        val b = book(); val p = Fake(b)
        fun restart() { val from = p.pos; p.pos = 0; p.meter.seek(from, 0, p.now()) }
        p.play(); p.wait(40); restart(); p.wait(190); restart(); p.wait(60); p.song(song("b"))
        assertEquals(listOf(230_000L, 60_000L), b.all().map { it.ms })
    }

    @Test fun crossfadeCountsBothSongs() {
        val b = book(); val old = Fake(b); val new = Fake(b, 194_000).apply { t = song("b") }
        old.play(); old.wait(194)
        new.play(); old.wait(6); new.wait(6); old.meter.end(old.clock); new.wait(94); new.meter.end(new.clock)
        assertEquals(listOf(200_000L, 100_000L), b.all().map { it.ms })
    }

    @Test fun killedMidSongGoesOnAsOneListen() {
        val p = Fake(book())
        p.play(); p.wait(100); p.meter.at(p.now()); p.wait(8) // killed: 8 s lost
        val b = book()
        assertEquals(100_000L, b.all().single().ms) // already there, before anything plays
        val q = Fake(b, 900_000).apply { pos = 100_000 }
        q.play(); q.wait(100); q.meter.end(q.clock)
        val l = book().all().single()
        assertEquals(200_000L, l.ms); assertEquals(t0, l.start)
    }

    /** What "Play this day" queues for 31 December and 1 January. */
    private fun PlayBook.days() = Days(all(), LocalDate.of(2027, 1, 1)).let { d -> listOf(LocalDate.of(2026, 12, 31), LocalDate.of(2027, 1, 1)).map { d[it]?.inOrder?.map { t -> t.ref } } }
    private val evening = -3_600_000L // 23:00 on 31 December

    @Test fun aSongPausedAtNightAndPlayedOnInTheMorningIsTodaysFirst() {
        val b = book(); val p = Fake(b, evening)
        p.play(); p.wait(60); p.pause(); p.wait(10 * 3600); p.play(); p.wait(60); p.song(song("b")); p.wait(60); p.meter.end(p.clock)
        assertEquals(listOf(listOf("a"), listOf("a", "b")), b.days())
        assertEquals(listOf(60_000L, 60_000L, 60_000L), b.all().map { it.ms })
    }

    @Test fun theSameWhenTheAppWasClosedOvernight() {
        val p = Fake(book(), evening)
        p.play(); p.wait(60); p.meter.at(p.now()); p.meter.end(p.clock, PlayBook.State.LEFT)
        val b = book(); val q = Fake(b, 9 * 3_600_000L).apply { pos = 60_000 }
        q.play(); q.wait(60); q.song(song("b")); q.wait(60); q.meter.end(q.clock)
        assertEquals(listOf(listOf("a"), listOf("a", "b")), b.days())
    }

    @Test fun playingThroughMidnightStaysOneListen() {
        val b = book(); val p = Fake(b, -60_000)
        p.play(); p.wait(50); p.meter.at(p.now()); p.wait(60); p.meter.at(p.now()); p.meter.end(p.clock)
        assertEquals(listOf(listOf("a"), null), b.days())
        assertEquals(110_000L, b.all().single().ms)
    }

    @Test fun cutOffListenEndsWhenAnotherSongPlays() {
        val p = Fake(book())
        p.play(); p.wait(50); p.meter.end(p.clock, PlayBook.State.LEFT) // the service closed
        val b = book(); val q = Fake(b, 900_000).apply { t = song("b") }
        q.play(); q.wait(5); q.meter.end(q.clock)
        assertEquals(listOf("yt:a" to 50_000L), book().all().map { it.track.id to it.ms })
        assertEquals("", File(dir.root, "plays_now.log").readText())
    }

    @Test fun damagedLastLineLosesOnlyItself() {
        val p = Fake(book())
        p.play(); p.wait(60); p.song(song("b")); p.wait(60); p.song(song("c")); p.meter.end(p.clock)
        log.writeText(log.readText().trimEnd().dropLast(4)) // "yt:b"'s play cut short
        assertEquals(listOf("yt:a"), book().all().map { it.track.id })
        val b = book(); val q = Fake(b, 900_000)
        q.play(); q.wait(60); q.meter.end(q.clock)
        assertEquals(listOf(t0, t0 + 900_000), book().all().map { it.start })
        assertEquals(song("a"), book().all().last().track)
    }

    @Test fun daysFollowTheUsersClock() {
        val b = book()
        fun at(id: String, start: Long, zone: Int) = b.save(Listen(song(id), start, zone, 60_000), PlayBook.State.DONE)
        at("eve", t0 - 1, india); at("midnight", t0, india)
        at("tokyo", t0 - 3 * 3_600_000, 540) // 1 January there, still December in India and UTC
        at("newYork", t0 + 3_600_000, -300)  // later, but still 31 December there
        val jan = LocalDateTime.of(2027, 1, 1, 0, 0)
        assertEquals(listOf("tokyo", "midnight"), b.between(jan, jan.plusMonths(1)).map { it.track.ref })
        assertEquals(listOf("eve", "newYork"), b.between(jan.minusMonths(1), jan).map { it.track.ref })
        assertEquals(jan, b.between(jan, jan.plusNanos(1_000_000)).single { it.track.ref == "midnight" }.local)
    }

    @Test fun kinds() {
        val ep = Track("yt", "e", "Ep", "Show", "2d ago · 31 min", null, 31 * 60_000L)
        assertEquals("episode", kindOf(ep, null))
        assertEquals("episode", kindOf(song("a"), "MUSIC_VIDEO_TYPE_PODCAST_EPISODE"))
        assertEquals("video", kindOf(song("a"), "MUSIC_VIDEO_TYPE_OMV"))
        assertEquals("video", kindOf(song("a").copy(art = "https://i.ytimg.com/vi/a/hqdefault.jpg"), null))
        assertEquals("song", kindOf(song("a"), "MUSIC_VIDEO_TYPE_ATV"))
        val b = book(); b.save(Listen(ep, t0, india, 60_000, kind = "episode"), PlayBook.State.DONE)
        assertEquals("episode", book().all().single().kind)
    }
}
