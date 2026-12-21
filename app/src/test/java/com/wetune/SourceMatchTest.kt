package com.wetune

import com.wetune.sources.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceMatchTest {
    private fun saavn(title: String, artist: String, ms: Long) = Track("saavn", "x", title, artist, durationMs = ms)

    @Test fun cleansYouTubeTitles() {
        assertEquals("monica tamil", SourceMatch.clean("Monica (From \"Coolie\") (Tamil)"))
        assertEquals("kesariya", SourceMatch.clean("Kesariya (Official Video)"))
    }

    @Test fun matchesSameRecording() {
        assertTrue(SourceMatch.same("Kesariya (From \"Brahmastra\")", "Arijit Singh, Pritam", 268_000, saavn("Kesariya", "Pritam, Arijit Singh", 268_000 + 2_000)))
    }

    @Test fun acceptsLabelChannelWhenTitleAndLengthAgree() {
        // YouTube lists the label channel as the artist; title and length match closely
        assertTrue(SourceMatch.same("Kesariya (Official Video)", "Sony Music India", 268_000, saavn("Kesariya", "Arijit Singh", 269_000)))
        // ...but not when the length is only roughly the same
        assertFalse(SourceMatch.same("Kesariya", "Sony Music India", 268_000, saavn("Kesariya", "Arijit Singh", 271_500)))
        // composer listed first on YouTube, singer first on JioSaavn
        assertTrue(SourceMatch.same("Chaleya", "Anirudh Ravichander, Arijit Singh", 0, saavn("Chaleya", "Arijit Singh, Shilpa Rao", 0)))
    }

    @Test fun rejectsOtherVersionsArtistsAndLengths() {
        assertFalse(SourceMatch.same("Kesariya", "Arijit Singh", 268_000, saavn("Kesariya (Remix)", "Arijit Singh", 268_000)))
        assertFalse(SourceMatch.same("Kesariya", "Arijit Singh", 268_000, saavn("Kesariya", "Some Cover Band", 274_000)))
        assertFalse(SourceMatch.same("Kesariya", "Arijit Singh", 268_000, saavn("Kesariya (Cover)", "Some Cover Band", 268_000)))
        assertFalse(SourceMatch.same("Kesariya", "Arijit Singh", 268_000, saavn("Kesariya", "Arijit Singh", 300_000)))
        assertTrue(SourceMatch.same("Kesariya", "Arijit Singh", 268_000, saavn("Kesariya", "Arijit Singh", 274_000)))
        assertFalse(SourceMatch.same("Chaleya", "Arijit Singh", 0, saavn("Kesariya", "Arijit Singh", 0)))
    }
}

class CacheKeyTest {
    @Test fun youtubeByVideoAndFormat() {
        org.junit.Assert.assertEquals("gv:abc:251", streamCacheKey("https://rr1---sn-x.googlevideo.com/videoplayback?expire=1&id=abc&itag=251&sig=zz"))
    }

    private fun gv(id: String, itag: Int, stamp: Int) = "https://rr1---sn-x.googlevideo.com/videoplayback?expire=$id&id=$id&itag=$itag&clen=3433755&lmt=$stamp&sig=$id"

    @Test fun youtubeFileKeepsItsKeyAcrossLookups() {
        org.junit.Assert.assertEquals("the id changes with every lookup", streamCacheKey(gv("o-A1", 251, 7)), streamCacheKey(gv("o-B2", 251, 7)))
        org.junit.Assert.assertNotEquals(streamCacheKey(gv("o-A1", 251, 7)), streamCacheKey(gv("o-A1", 251, 8)))
    }

    @Test fun aSongReopenedPartwayStaysOnItsFile() {
        val started = gv("o-A1", 251, 7)
        org.junit.Assert.assertEquals(started, sameStream(null, started))
        org.junit.Assert.assertEquals("same file, fresh link", gv("o-B2", 251, 7), sameStream(started, gv("o-B2", 251, 7)))
        org.junit.Assert.assertEquals("another quality", started, sameStream(started, gv("o-B2", 249, 9)))
        org.junit.Assert.assertEquals("another source", started, sameStream(started, "https://aac.saavncdn.com/123/abc_320.mp4"))
    }

    @Test fun youtubeIsReadInPiecesWithoutLosingAByte() {
        org.junit.Assert.assertEquals(3433755L, youtubeSize(gv("a", 251, 7)))
        org.junit.Assert.assertNull("other sources pass straight through", youtubeSize("https://aac.saavncdn.com/123/abc_320.mp4?clen=5"))
        for (size in listOf(1, Pieces.SIZE.toInt(), Pieces.SIZE.toInt() + 1, 3_433_755 / 2)) {
            val file = ByteArray(size).also { java.util.Random(1).nextBytes(it) }
            val asked = ArrayList<Pair<Long, Long>>(); var piece = file.inputStream(); var closed = 0
            val p = Pieces(size.toLong(), { at, n -> asked += at to n; piece = file.copyOfRange(at.toInt(), (at + n).toInt()).inputStream() }, { b, o, n -> piece.read(b, o, n) }, { closed++ })
            p.next()
            val got = java.io.ByteArrayOutputStream(); val buf = ByteArray(10_007)
            while (true) { val n = p.read(buf, 0, buf.size); if (n < 0) break; got.write(buf, 0, n) }
            org.junit.Assert.assertArrayEquals(file, got.toByteArray())
            org.junit.Assert.assertEquals((size + Pieces.SIZE.toInt() - 1) / Pieces.SIZE.toInt(), asked.size)
            org.junit.Assert.assertEquals("the last piece is the player's to close", asked.size - 1, closed)
            org.junit.Assert.assertTrue(asked.all { it.second <= Pieces.SIZE })
        }
    }

    @Test fun qobuzFilesSharingAPathStayApart() {
        val a = streamCacheKey("https://streaming-qobuz-std.akamaized.net/file?uid=1&eid=239301166&fmt=6&profile=raw&etsp=1793813582&hmac=x1")
        val b = streamCacheKey("https://streaming-qobuz-std.akamaized.net/file?uid=1&eid=460477109&fmt=6&profile=raw&etsp=1793813999&hmac=y2")
        val a2 = streamCacheKey("https://streaming-qobuz-std.akamaized.net/file?uid=1&eid=239301166&fmt=6&profile=raw&etsp=1799999999&hmac=other")
        org.junit.Assert.assertNotEquals(a, b)
        org.junit.Assert.assertEquals("same file, new signature", a, a2)
    }

    @Test fun plainPathsUnchanged() {
        org.junit.Assert.assertEquals("https://aac.saavncdn.com/123/abc_320.mp4", streamCacheKey("https://aac.saavncdn.com/123/abc_320.mp4"))
    }
}
