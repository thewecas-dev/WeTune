package com.wetune

import com.wetune.sources.Artist
import com.wetune.sources.Track
import com.wetune.ui2.moments.AudioOwner
import com.wetune.ui2.moments.Cand
import com.wetune.ui2.moments.Moment
import com.wetune.ui2.moments.MomentPick
import com.wetune.ui2.moments.Seen
import com.wetune.ui2.moments.SoundSession
import com.wetune.ui2.moments.Why
import com.wetune.youtube.Section
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

/** 2026-12-14: Moments rotate (seen decay, artist repeats, a daily seeded shuffle, wider sources) and share one sound switch. */
class MomentsRotationTest {
    private fun song(ref: String, artist: String) = Track("yt", ref, "Song $ref", artist, artists = listOf(Artist(artist)))
    private fun m(ref: String, artist: String = ref, score: Double = 1.0, why: Why = Why.Liked) = Moment(artist, null, song(ref, artist), why, score)
    private val day = 86_400_000L
    private val now = 1_800_000_000_000L

    @Test fun seenDecaysAndRecovers() {
        val log = listOf(Seen("yt:a", "a", 100))
        assertEquals(MomentPick.SEEN_FLOOR, MomentPick.decay("yt:a", log, 100), 1e-9) // seen today: a quarter
        val later = MomentPick.decay("yt:a", log, 103)
        assertTrue(later > MomentPick.SEEN_FLOOR && later < 1.0)
        assertTrue(MomentPick.decay("yt:a", log, 110) > 0.95) // back after a week and a half
        assertEquals(1.0, MomentPick.decay("yt:b", log, 100), 0.0) // never seen
    }

    @Test fun anArtistOnThreeOfTheLastSevenDaysSitsOut() {
        val log = listOf(Seen("yt:1", "x", 97), Seen("yt:2", "x", 98), Seen("yt:3", "x", 99), Seen("yt:1", "x", 99))
        assertEquals(MomentPick.REPEAT_WEIGHT, MomentPick.repeatCap("x", log, 100), 0.0)
        assertEquals(1.0, MomentPick.repeatCap("x", log.drop(2), 100), 0.0) // two days: fine
        assertEquals(1.0, MomentPick.repeatCap("x", log, 120), 0.0) // long ago
        assertEquals(1.0, MomentPick.repeatCap("y", log, 100), 0.0)
    }

    @Test fun theSeedHoldsAllDayAndChangesTheNext() {
        val list = (1..12).map { m("s$it", score = 2.0) }
        val a = MomentPick.deal(list, emptyList(), 100, seed = 42)
        assertEquals(a, MomentPick.deal(list, emptyList(), 100, seed = 42)) // the same deal: the same order
        assertNotEquals(a.map { it.id }, MomentPick.deal(list, emptyList(), 100, seed = 43).map { it.id }) // a new deal reshuffles
        for (s in 0..50) { val u = MomentPick.unit(s.toLong(), "x"); assertTrue(u >= 0.0 && u < 1.0) }
    }

    @Test fun seenTodaySinksUnderEqualScores() {
        val list = listOf(m("a", score = 4.0), m("b", score = 4.0))
        val log = listOf(Seen("yt:a", "a", 100))
        // whatever the shuffle, a seen-today moment (×0.25) can't beat an unseen equal one (the shuffle spans ×3 at most)
        for (seed in 0L..20L) assertEquals("b", MomentPick.deal(list, log, 100, seed).first().track.ref)
    }

    @Test fun chartsTakeAFewSlotsOnly() {
        val list = (1..6).map { m("t$it", why = Why.Trending, score = 9.0) } + m("l", score = 1.0)
        val out = MomentPick.deal(list, emptyList(), 100, 7)
        assertEquals(MomentPick.TRENDING_SLOTS, out.count { it.why == Why.Trending })
        assertTrue(out.any { it.track.ref == "l" })
    }

    @Test fun widerSourcesAllCount() {
        val liked = (0..2).map { song("l$it", "L$it") }
        val plays = listOf(PlayStats.Entry(liked[0], 1, now - day)) // l0 played yesterday; l1, l2 not for ages
        val c = MomentPick.cands(
            plays, listOf(song("h", "H")), liked, emptyList(), now,
            feed = listOf(song("f", "F")), radio = listOf(song("r", "R") to "Top"), trending = listOf(song("t", "T")),
        )
        fun why(ref: String) = c.single { it.track.ref == ref }.why
        assertEquals(Why.Recent, why("h")); assertEquals(Why.ForYou, why("f")); assertEquals(Why.Radio, why("r")); assertEquals(Why.Trending, why("t"))
        assertEquals(Why.Liked, why("l0")); assertEquals(Why.Missed, why("l1"))
        assertEquals("Top", c.single { it.track.ref == "r" }.via)
        val sel = MomentPick.select(c, emptySet(), emptyMap(), log = emptyList(), today = 100, seed = 1)
        assertEquals("Because you play Top", MomentPick.why(sel.single { it.track.ref == "r" }))
    }

    @Test fun homeShelvesForYouAndTopArtists() {
        val s = listOf(Section("Quick picks", listOf(song("q", "Q")), emptyList()), Section("Listen again", listOf(song("q", "Q"), song("w", "W")), emptyList()), Section("Charts", listOf(song("c", "C")), emptyList()))
        assertEquals(listOf("q", "w"), MomentPick.forYouIn(s).map { it.ref })
        val plays = listOf(PlayStats.Entry(song("a", "A"), 9, now), PlayStats.Entry(song("b", "B"), 2, now))
        assertEquals(listOf("a", "b"), MomentPick.topArtists(plays, emptyList(), now).take(2))
    }

    @Test fun aDealIsDueDailyAndAfterSixHours() {
        val z = ZoneOffset.UTC
        val noon = 20_000L * day + 12 * 3_600_000L
        assertTrue(MomentPick.dealDue(0, noon, z))
        assertFalse(MomentPick.dealDue(noon, noon + 3_600_000L, z))
        assertTrue(MomentPick.dealDue(noon, noon + MomentPick.DEAL_MS, z))
        assertTrue(MomentPick.dealDue(noon + 11 * 3_600_000L, noon + 13 * 3_600_000L, z)) // past midnight: a new day
    }

    @Test fun theLogSurvivesASaveAndKeepsOneADay() {
        var log = MomentPick.logDecode(null)
        log = MomentPick.logAdd(log, Seen("yt:a", "x", 1))
        log = MomentPick.logAdd(log, Seen("yt:a", "x", 1))
        log = MomentPick.logAdd(log, Seen("yt:a", "x", 2))
        assertEquals(2, log.size)
        assertEquals(log, MomentPick.logDecode(MomentPick.logEncode(log)))
        assertEquals(emptyList<Seen>(), MomentPick.logDecode("just-an-old-id"))
    }

    @Test fun selectWithoutTheLogKeepsTheOldOrder() {
        val c = listOf(Cand(song("a", "A"), Why.Liked, 1.0), Cand(song("b", "B"), Why.Liked, 3.0))
        assertEquals(listOf("b", "a"), MomentPick.select(c, emptySet(), emptyMap()).map { it.track.ref })
    }

    // ---- one sound switch for the session ----

    @Test fun soundCarriesToTheNextMomentAndMusicStaysPaused() {
        var playing = true
        var resumed = 0
        val owner = AudioOwner({ playing }, { playing = false }, { playing = true; resumed++ })
        val s = SoundSession(owner)
        assertFalse(s.on)
        s.toggle(AudioOwner.CARD); owner.claim(AudioOwner.CARD) // the card unmutes (Home's effect holds it while on)
        assertTrue(s.on); assertFalse(playing)
        // a swipe to the next moment changes nothing: still on, the music still paused
        assertTrue(s.on); assertFalse(playing); assertEquals(0, resumed)
        // the viewer opens with sound, then closes: the card carries on unmuted, the music still paused
        s.turnOn(AudioOwner.VIEWER); owner.release(AudioOwner.VIEWER)
        assertTrue(s.on); assertFalse(playing)
        // muted: the card lets go, the music resumes once
        s.toggle(AudioOwner.CARD); owner.release(AudioOwner.CARD)
        assertFalse(s.on); assertTrue(playing); assertEquals(1, resumed)
        // and stays muted on the next moment
        assertFalse(s.on)
    }

    @Test fun stoppingMomentsTurnsTheSoundOff() {
        val owner = AudioOwner({ false }, {}, {})
        val s = SoundSession(owner)
        s.toggle(AudioOwner.CARD)
        s.stop()
        assertFalse(s.on)
    }
}
