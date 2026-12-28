package com.wetune

import com.wetune.sources.Track
import com.wetune.youtube.parseRow
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

class SongEndTest {
    private val from = 160_000L // the last 20 s of a 3 min song
    private val length = 180_000L
    private fun db(v: Double) = 10.0.pow(v / 20).toFloat()
    private fun tail(level: (Int) -> Double) = List(200) { db(level(it)) }

    @Test fun silenceAtTheEndIsFound() {
        assertEquals(SongEnd(172_000, false), songEnd(tail { if (it < 120) -12.0 else -90.0 }, from))
    }

    @Test fun aQuietPauseIsNotTheEnd() {
        assertEquals(SongEnd(180_000, true), songEnd(tail { if (it in 50..150) -90.0 else -12.0 }, from))
    }

    @Test fun aSoftFadeOutIsNotCut() {
        // -12 dB down to -72 dB over the 20 s: heard until -56
        val e = songEnd(tail { -12 - it * 0.3 }, from)!!
        assertTrue("${e.sound}", e.sound in 174_600..174_800)
        assertFalse(e.runsOn)
        assertEquals("a quiet last note", 180_000L, songEnd(tail { -55.0 }, from)!!.sound)
    }

    @Test fun noSilenceRunsOnEvenWithTheEncodersPadding() {
        assertEquals(SongEnd(180_000, true), songEnd(tail { -12.0 }, from))
        assertTrue(songEnd(tail { if (it == 199) -90.0 else -12.0 }, from)!!.runsOn)
        assertFalse(songEnd(tail { if (it >= 198) -90.0 else -12.0 }, from)!!.runsOn)
    }

    @Test fun allSilentIsNotKnown() {
        assertNull(songEnd(tail { -90.0 }, from))
        assertNull(songEnd(emptyList(), from))
    }

    @Test fun theFadeIsOverWhereTheSoundEnds() {
        assertEquals(172_000L, fadeEnd(length, 6_000, SongEnd(172_000, false)))
        assertEquals("under 1 s of silence: as before", length, fadeEnd(length, 6_000, SongEnd(179_100, false)))
        assertEquals("not known: as before", length, fadeEnd(length, 6_000, null))
        assertEquals("too little sound for the fade: as before", 36_000L, fadeEnd(36_000, 12_000, SongEnd(20_000, false)))
    }

    private fun song(no: Int, album: String = "Live", source: String = "yt") = Track(source, "r$no", "t", "a", album, no = no)

    @Test fun onlyTheAlbumsNextTrackFlows() {
        val on = SongEnd(length, true)
        assertTrue(flowsInto(song(3), song(4), on))
        assertFalse("a real gap", flowsInto(song(3), song(4), SongEnd(172_000, false)))
        assertFalse("end not known", flowsInto(song(3), song(4), null))
        assertFalse("out of order", flowsInto(song(3), song(5), on))
        assertFalse("backwards", flowsInto(song(4), song(3), on))
        assertFalse("another album", flowsInto(song(3), song(4, "Studio"), on))
        assertFalse("no album", flowsInto(song(3, ""), song(4, ""), on))
        assertFalse("no numbers", flowsInto(song(0), song(0), on))
        assertFalse("number missing", flowsInto(song(0), song(1), on))
        assertFalse("another source", flowsInto(song(3), song(4, source = "local"), on))
    }

    @Test fun theNumberIsReadAndKept() {
        val row = JSONObject("""{"index":{"runs":[{"text":"7"}]},"playlistItemData":{"videoId":"v"},"flexColumns":[{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Song"}]}}}]}""")
        val t = parseRow(row) as Track
        assertEquals(7, t.no)
        assertEquals(7, Track.fromJson(t.toJson()).no)
        assertEquals("saved before numbers were kept", 0, Track.fromJson(JSONObject().put("source", "yt").put("ref", "v")).no)
    }
}
