package com.wetune

import com.wetune.sources.Track
import com.wetune.ui2.kit.CalmRows
import com.wetune.ui2.kit.SamePicture
import com.wetune.ui2.kit.TallArt
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Full width's tall frame: which rows of a cover grow, and which of Apple's tall pictures are the album's own. All pictures are drawn here. */
class TallCoverTest {
    private val n = CalmRows.N
    private val ratio = 758f / 480f // the phone's
    private fun draw(at: (Int, Int) -> Int) = IntArray(n * n) { val v = at(it % n, it / n); (0xFF shl 24) or (v shl 16) or (v shl 8) or v }
    private val plain = draw { _, _ -> 200 }
    private val busy = draw { x, y -> if ((x / 5 + y / 5) % 2 == 0) 30 else 220 }
    private val half = draw { x, y -> if (y < n / 2) 200 else if ((x / 5 + y / 5) % 2 == 0) 30 else 220 } // a wall over a crowd
    private fun CalmRows.Rows.grown() = (0 until n).map { (at[it + 1] - at[it]) * n * tall }

    @Test fun theRowsFillTheFrameExactlyAndInOrder() {
        for (px in listOf(plain, busy, half)) for (r in listOf(1f, 1.2f, ratio, 2f)) {
            val m = CalmRows.rows(px, n, r)
            assertEquals(0f, m.at[0], 0f); assertEquals(1f, m.at[n], 0f)
            for (y in 0 until n) assertTrue(m.at[y + 1] > m.at[y])
            assertTrue(m.tall >= 1f && m.tall <= maxOf(1f, r * CalmRows.KEEP) + 1e-4f) // never less wide than the frame, never more width than it goes for
            assertEquals(m.tall, m.grown().sum() / n, 1e-3f)
        }
    }

    @Test fun aPlainCoverKeepsTheMostWidthAndABusyOneItsShape() {
        assertEquals(ratio * CalmRows.KEEP, CalmRows.rows(plain, n, ratio).tall, 1e-4f)
        val m = CalmRows.rows(busy, n, ratio)
        assertTrue(m.tall <= 1f + CalmRows.LEAST)
        assertTrue(m.grown().all { it <= 1f + CalmRows.LEAST + 1e-3f })
    }

    @Test fun onlyTheWallGrowsNotTheCrowdUnderIt() {
        val g = CalmRows.rows(half, n, ratio).grown()
        assertTrue(g.take(n / 2 - 12).average() > 1.3)
        assertTrue(g.drop(n / 2 - 1).all { it <= 1f + CalmRows.LEAST + 1e-3f })
        for (y in 1 until n) assertTrue(kotlin.math.abs(g[y] - g[y - 1]) < 0.25f) // eased: no step
    }

    @Test fun aThinRingAcrossAPlainCoverIsNotBent() {
        val ring = draw { x, y -> val r = kotlin.math.hypot(x - 80f, y - 80f); if (r > 44f && r < 48f) 240 else 20 }
        val g = CalmRows.rows(ring, n, ratio).grown()
        assertTrue(g.subList(32, 128).maxOrNull()!! < 1.6f)
    }

    @Test fun theSurfaceIsMadeFromWhatShows() {
        val m = CalmRows.rows(half, n, ratio)
        val f = CalmRows.frame(half, n, n, m, n)
        assertEquals(half[0], f[0]); assertEquals(200, f[n / 2 * n + n / 2] and 0xFF) // the wall reaches further down now
        assertEquals(half.takeLast(n).toList(), f.takeLast(n).toList()) // the last row is the cover's own
        val narrow = CalmRows.frame(IntArray(4) { it }, 2, 2, null, 6) // its sides carried on
        assertEquals(listOf(0, 0, 0, 1, 1, 1), narrow.take(6).map { it and 0xFF })
    }

    @Test fun aFewDpDontMakeThePicturesAgain() {
        assertEquals(1.58f, TallArt.frame(0f, ratio), 1e-4f)
        assertEquals(1.58f, TallArt.frame(1.58f, 1.62f), 0f)
        assertEquals(1.7f, TallArt.frame(1.58f, 1.7f), 1e-4f)
        assertEquals(0f, TallArt.frame(1.58f, 0.9f), 0f) // wider than tall: the plain cover
        assertTrue(TallArt.fills(ratio)); assertFalse(TallArt.fills(1.34f)) // a short frame: Apple's 3:4 would lose its top
    }

    // ---- Apple's

    private fun grey(w: Int, h: Int, at: (Float, Float) -> Float) = FloatArray(w * h) { at((it % w + 0.5f) / w, (it / w + 0.5f) / h) }
    private val scene = { x: Float, y: Float -> 120f + 60f * kotlin.math.sin(x * 9f + y * 4f) + 50f * kotlin.math.cos(y * 11f - x * 3f) }
    private val square = grey(SamePicture.S, SamePicture.S, scene)

    @Test fun aTallPictureCutFromTheCoverIsFoundOut() {
        val cut = grey(SamePicture.TW, SamePicture.TH) { x, y -> scene(0.2f + x * 0.6f, 0.1f + y * 0.8f) } // 60% of its width, as one of Apple's
        assertTrue(SamePicture.cut(square, cut))
        val more = grey(SamePicture.TW, SamePicture.TH) { x, y -> if (y in 0.2f..0.7f) scene(x, (y - 0.2f) * 2f) else 128f + 90f * kotlin.math.sin(x * 25f + y * 40f) } // the cover with more above and below
        assertFalse(SamePicture.cut(square, more))
    }

    @Test fun aTallPictureWithAnEmptyFootIsNotTaken() {
        val tw = n * 3 / 4
        fun tall(at: (Int, Int) -> Int) = IntArray(tw * n) { val v = at(it % tw, it / tw); (0xFF shl 24) or (v shl 16) or (v shl 8) or v }
        val crowd = { x: Int, y: Int -> if ((x / 5 + y / 5) % 2 == 0) 30 else 220 }
        fun foot(from: Float, v: Int = 0) = tall { x, y -> if (y < n * from) crowd(x, y) else v }
        fun empty(t: IntArray, square: IntArray = busy) = CalmRows.emptyFoot(t, tw, square, n, ratio)
        assertTrue(empty(foot(0.62f))); assertTrue(empty(foot(0.62f, 200))) // as Stree 2's, black or not
        assertFalse(empty(tall(crowd))); assertFalse(empty(foot(0.85f))) // artwork to the foot, or nearly
        assertFalse(empty(foot(0.62f), draw { x, y -> if (y < n * 0.7f) crowd(x, y) else 0 })) // the cover has it too
        assertFalse(empty(tall { x, y -> if (y < n * 0.62f) crowd(x, y) else 200 - (y - n / 2) + 10 * (x / 6 % 2) })) // a floor in soft light, as Harry's House
    }

    @Test fun anotherCoverIsNotThisOne() {
        assertTrue(SamePicture.same(square, FloatArray(square.size) { square[it] * 0.9f + 12f })) // printed a little paler
        assertFalse(SamePicture.same(square, grey(SamePicture.S, SamePicture.S) { x, y -> 250f * x * y }))
        val white = FloatArray(square.size) { 250f }
        assertTrue(SamePicture.same(white, FloatArray(square.size) { 247f })); assertFalse(SamePicture.same(white, FloatArray(square.size) { 20f }))
    }

    @Test fun onlyTheVeryAlbumCounts() {
        val t = Track("yt", "1", "As It Was", "Harry Styles", album = "Harry's House")
        assertTrue(Motion.strict(t, "Harry’s House", "Harry Styles"))
        assertFalse(Motion.strict(t, "Harry's House (Deluxe)", "Harry Styles")); assertFalse(Motion.strict(t, "Harry's House", "The Harrys")); assertFalse(Motion.strict(t.copy(album = ""), "", "Harry Styles"))
        val film = Track("yt", "2", "Arjan Vailly", "Bhupinder Babbal, Manan Bhardwaj", album = "ANIMAL")
        assertTrue(Motion.strict(film, "ANIMAL (Original Motion Picture Soundtrack)", "Manan Bhardwaj, Vishal Mishra & Jaani"))
        assertFalse(Motion.strict(film, "ANIMAL (Tamil) [Original Motion Picture Soundtrack]", "Manan Bhardwaj"))
        assertFalse(Motion.strict(film, "Animals", "Manan Bhardwaj")); assertFalse(Motion.strict(film, "ANIMAL", "Various Artists"))
    }

    @Test fun theStillComesFromTheAnswerTheMovingCoverIsIn() {
        fun pic(u: String, w: Int = 2048, h: Int = 2732) = """{"url":"https://x/$u/{w}x{h}bb.{f}","width":$w,"height":$h}"""
        fun album(s: String) = Motion.still(JSONObject(s))
        assertEquals("https://x/v/{w}x{h}bb.{f}", album("""{"editorialVideo":{"motionDetailTall":{"video":"https://y","previewFrame":${pic("v")}}}}"""))
        assertEquals("https://x/s/{w}x{h}bb.{f}", album("""{"editorialArtwork":{"staticDetailTall":${pic("s")}},"editorialVideo":{"motionDetailTall":{"previewFrame":${pic("v")}}}}"""))
        // nothing tall: the cover itself, by its calm rows
        assertNull(album("{}")); assertNull(album("""{"editorialArtwork":{"staticDetailTall":${pic("s", 3000, 3000)}}}""")); assertNull(album("""{"editorialVideo":{"motionDetailSquare":{"video":"https://y"}}}"""))
    }

    // ---- a video's

    @Test fun aVideoTakesItsAlbumsCoverOnlyWhereItsKnown() {
        val video = Track("yt", "v", "Malare (Official Video)", "Vijay Yesudas, Rajesh Murugesan", art = "https://i.ytimg.com/vi/abc/hq720.jpg")
        val song = Track("yt", "s", "Malare", "Vijay Yesudas", album = "Premam", art = "https://lh3.googleusercontent.com/x=w120-h120")
        val got = withAlbumArt(video, sequenceOf(video, song))
        assertEquals(song.art, got.art); assertEquals("Premam", got.album); assertEquals(video.id, got.id); assertEquals(video.title, got.title)
        assertSame(song, withAlbumArt(song, sequenceOf(video)))
        for (no in listOf(song.copy(title = "Malare (Live)"), song.copy(artist = "Someone"), song.copy(art = video.art), song.copy(album = ""))) assertSame(video, withAlbumArt(video, sequenceOf(no)))
        assertEquals(song.art, withAlbumArt(video.copy(title = "Aluva Puzha", album = "Premam"), sequenceOf(song)).art) // another song of that album
    }
}
