package com.wetune

import com.wetune.sources.Artist
import com.wetune.sources.Card
import com.wetune.sources.Track
import com.wetune.ui2.moments.Cand
import com.wetune.ui2.moments.Kind
import com.wetune.ui2.moments.Moment
import com.wetune.ui2.moments.MomentPick
import com.wetune.ui2.moments.Why
import com.wetune.youtube.BestPart
import com.wetune.youtube.Section
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MomentsTest {
    private fun song(ref: String, artist: String, source: String = "yt") = Track(source, ref, "Song $ref", artist, artists = listOf(Artist(artist)))
    private val now = 1_000_000_000_000L
    private val day = 86_400_000L

    // ---- selection ----

    @Test fun onlySongsPlayedALotCount() {
        val plays = listOf(PlayStats.Entry(song("a", "Anirudh"), 5, now - day), PlayStats.Entry(song("b", "Rahman"), 1, now - day))
        val c = MomentPick.cands(plays, emptyList(), emptyList(), emptyList(), now)
        assertEquals(listOf("a"), c.map { it.track.ref })
        assertEquals(Why.Played, c.single().why)
        assertEquals(5, c.single().plays)
    }

    @Test fun historyRepeatsCountAsPlays() {
        val h = listOf(song("a", "X"), song("b", "Y"), song("a", "X"))
        val c = MomentPick.cands(emptyList(), h, emptyList(), emptyList(), now)
        val played = c.filter { it.why == Why.Played }
        assertEquals(listOf("a"), played.map { it.track.ref })
        assertEquals(2, played.single().plays)
        assertEquals(listOf("b"), c.filter { it.why == Why.Recent }.map { it.track.ref }) // the rest of your history counts too
    }

    @Test fun oneMomentPerArtistTheirBestSong() {
        val cands = listOf(
            Cand(song("a1", "Anirudh"), Why.Liked, 1.0),
            Cand(song("a2", "Anirudh"), Why.Played, 4.0),
            Cand(song("r1", "Rahman"), Why.Fresh, 2.5),
        )
        val m = MomentPick.select(cands, emptySet(), emptyMap())
        assertEquals(listOf("a2", "r1"), m.map { it.track.ref })
        assertEquals(1, m.count { it.artist == "Anirudh" })
    }

    @Test fun sameArtistByNameWhateverTheCase() {
        val m = MomentPick.select(listOf(Cand(song("a", "Anirudh"), Why.Liked, 1.0), Cand(song("b", "anirudh "), Why.Liked, 2.0)), emptySet(), emptyMap())
        assertEquals(listOf("b"), m.map { it.track.ref })
    }

    @Test fun onlyYouTubeSongs() {
        val m = MomentPick.select(listOf(Cand(song("a", "X", source = "local"), Why.Played, 9.0), Cand(song("b", "Y"), Why.Liked, 1.0)), emptySet(), emptyMap())
        assertEquals(listOf("b"), m.map { it.track.ref })
    }

    @Test fun artistPhotoWhenKnownElseTheCover() {
        val t = song("a", "Anirudh").copy(art = "cover")
        val m = MomentPick.select(listOf(Cand(t, Why.Liked, 1.0), Cand(song("b", "Rahman").copy(art = "c2"), Why.Liked, 0.5)), emptySet(), mapOf("anirudh" to "photo"))
        assertEquals("photo", m[0].photo)
        assertEquals("c2", m[1].photo)
    }

    @Test fun atMostTwelve() {
        val cands = (1..20).map { Cand(song("s$it", "Artist $it"), Why.Liked, it.toDouble()) }
        assertEquals(MomentPick.MAX, MomentPick.select(cands, emptySet(), emptyMap()).size)
    }

    @Test fun freshReleasesOnlyFromFollowedArtists() {
        val shelf = Section("New releases", listOf(song("a", "Anirudh"), song("z", "Someone")), listOf(Card("MPREx", "Album", "Single • Anirudh • 2026", null), Card("MPREy", "B", "Album • Other", null)))
        val other = Section("Quick picks", listOf(song("q", "Anirudh")), emptyList())
        val (songs, albums) = MomentPick.freshIn(listOf(shelf, other), setOf("anirudh"))
        assertEquals(listOf("a"), songs.map { it.ref })
        assertEquals(listOf("MPREx"), albums.map { it.browseId })
        assertTrue(MomentPick.freshIn(listOf(shelf), emptySet()).first.isEmpty())
    }

    // ---- ordering ----

    @Test fun newFirstThenSeenEachByScore() {
        fun m(ref: String, score: Double) = Moment(ref, null, song(ref, ref), Why.Liked, score)
        val list = listOf(m("a", 1.0), m("b", 5.0), m("c", 3.0), m("d", 4.0))
        val out = MomentPick.order(list, setOf("yt:b", "yt:c"))
        assertEquals(listOf("d", "a", "b", "c"), out.map { it.track.ref })
    }

    // ---- kind ----

    @Test fun kindFollowsCanvasVideoLyricCover() {
        assertEquals(Kind.Canvas, MomentPick.kindOf(canvas = true, video = true, synced = true))
        assertEquals(Kind.Video, MomentPick.kindOf(canvas = false, video = true, synced = true))
        assertEquals(Kind.Lyric, MomentPick.kindOf(canvas = false, video = false, synced = true))
        assertEquals(Kind.Cover, MomentPick.kindOf(canvas = false, video = false, synced = false))
    }

    // ---- the preview window ----

    @Test fun windowStartsAtTheBestPartsLeadIn() {
        val w = MomentPick.window(BestPart.Range(58_000, 60_000, 75_000), 240_000)
        assertEquals(58_000, w.start)
        assertEquals(58_000 + MomentPick.PREVIEW_MS, w.end)
        assertEquals(60_000, w.from)
        assertEquals(75_000, w.to)
    }

    @Test fun windowWithoutBestPartAndNearTheEnd() {
        assertEquals(60_000, MomentPick.window(null, 200_000).start) // 30 % in
        val late = MomentPick.window(BestPart.Range(198_000, 199_000, 200_000), 200_000)
        assertEquals(195_000, late.start) // never past 5 s before the end
        assertEquals(200_000, late.end)
    }

    // ---- lyrics ----

    @Test fun linesLeaveTheBlockUnseen() {
        for (big in listOf(false, true)) {
            assertEquals(1f, MomentPick.lineAlpha(0f, big), 0f); assertEquals(1f, MomentPick.lineAlpha(-1f, big), 0f); assertEquals(1f, MomentPick.lineAlpha(1f, big), 0f)
            assertEquals(0f, MomentPick.lineAlpha(-2f, big), 0f) // composed two above and three below: gone before they're dropped
            assertEquals(0f, MomentPick.lineAlpha(3f, big), 0f)
        }
        assertEquals(0.55f, MomentPick.lineAlpha(2f, true), 0.001f); assertEquals(0f, MomentPick.lineAlpha(2f, false), 0f)
    }

    @Test fun theSungLineByItsStart() {
        val line = Lyrics.Line(0, "hello there world")
        assertEquals(0, MomentPick.lineAt(listOf(line, Lyrics.Line(3_000, "x")), 2_000))
        assertEquals(-1, MomentPick.lineAt(listOf(Lyrics.Line(5_000, "x")), 2_000))
    }

    @Test fun longLinesDropTo28() {
        assertEquals(36, MomentPick.lyricSp("and the city hums"))
        assertEquals(28, MomentPick.lyricSp("I kept every letter you never sent me, folded them into paper lanterns"))
    }

    // ---- seen state ----

    @Test fun seenSurvivesASaveAndLoad() {
        var seen = MomentPick.seenDecode(null)
        seen = MomentPick.seenAdd(seen, "yt:a")
        seen = MomentPick.seenAdd(seen, "yt:b")
        seen = MomentPick.seenAdd(seen, "yt:a") // seen again: moves to newest, no duplicate
        assertEquals(listOf("yt:b", "yt:a"), MomentPick.seenDecode(MomentPick.seenEncode(seen)))
    }

    @Test fun seenKeepsTheNewestOnly() {
        var seen = emptyList<String>()
        (1..5).forEach { seen = MomentPick.seenAdd(seen, "id$it", cap = 3) }
        assertEquals(listOf("id3", "id4", "id5"), seen)
    }

    @Test fun whyLineSaysWhoAndHow() {
        val m = Moment("Anirudh", null, song("a", "Anirudh"), Why.Played, 3.0, plays = 14)
        assertEquals("Played 14× lately", MomentPick.why(m)) // never the kind (2026-12-15)
        assertEquals("You liked this", MomentPick.why(m.copy(why = Why.Liked)))
    }

    @Test fun whyNeverRepeatsTheArtist() {
        val m = Moment("Anirudh", null, song("a", "Anirudh"), Why.Radio, 3.0, via = "anirudh")
        assertEquals("Near what you play", MomentPick.why(m)) // the name already shows beside it
        assertEquals("Because you play Ilaiyaraaja", MomentPick.why(m.copy(via = "Ilaiyaraaja")))
    }
}
