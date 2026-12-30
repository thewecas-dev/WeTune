package com.wetune

import android.content.SharedPreferences
import com.wetune.ui2.kit.CalmRows
import com.wetune.ui2.kit.Face
import com.wetune.ui2.kit.FaceBook
import com.wetune.ui2.kit.FaceCrop
import com.wetune.ui2.kit.FaceFinder
import com.wetune.ui2.kit.Faces
import com.wetune.ui2.kit.TallCover
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.hypot

class CoverFacesTest {
    private val square = 480f / 758f // of a square cover, what Full width shows on the test phone
    private val video = square * 9 / 16
    private fun face(x: Float, w: Float, h: Float = w * 1.3f, score: Float = 0.9f) = Face(x, 0.4f, w, h, score)
    private fun onVideo(vararg f: Face) = FaceCrop.middle(f.toList(), video, 16 / 9f)
    private fun onSquare(vararg f: Face) = FaceCrop.middle(f.toList(), square, 1f)
    private fun whole(f: Face, mid: Float, seen: Float) = f.x - f.w / 2 >= mid - seen / 2 - 1e-3f && f.x + f.w / 2 <= mid + seen / 2 + 1e-3f

    // ---- what's kept

    /** The phone's own small store, in memory. */
    private fun store(): SharedPreferences {
        val all = HashMap<String, Any?>()
        fun <T> fake(of: Class<T>, call: (String, Array<Any?>) -> Any?): T = of.cast(java.lang.reflect.Proxy.newProxyInstance(of.classLoader, arrayOf(of)) { me, m, a -> call(m.name, a ?: arrayOf()).let { if (it === Unit) me else it } })
        val edit = fake(SharedPreferences.Editor::class.java) { n, a -> when (n) { "putString" -> { all[a[0] as String] = a[1]; Unit } "clear" -> { all.clear(); Unit } else -> null } }
        return fake(SharedPreferences::class.java) { n, a -> when (n) { "getString" -> all[a[0]] ?: a[1]; "getAll" -> all; "edit" -> edit; else -> null } }
    }

    @Test fun framesInTurnNeverLoseAFace() {
        val s = store(); val left = "https://i.ytimg.com/vi/aaa/hqdefault.jpg"; val right = "https://i.ytimg.com/vi/bbb/hqdefault.jpg"
        FaceBook(s)[left] = Faces(16 / 9f, listOf(face(0.25f, 0.1f))); FaceBook(s)[right] = Faces(16 / 9f, listOf(face(0.75f, 0.1f)))
        for (i in 0 until 6) {
            val tall = if (i % 2 == 0) 1.58f else 1.46f // the lyric line on and off
            FaceBook(s)["https://i.ytimg.com/vi/new$i/hqdefault.jpg"] = Faces(16 / 9f, emptyList()) // another song's in between
            assertEquals(0.25f, FaceBook(s)[left]!!.middle(tall), 0.05f); assertEquals(0.75f, FaceBook(s)[right]!!.middle(tall), 0.05f)
        }
    }

    @Test fun aPictureIsTheSameAtEveryAddress() {
        val b = FaceBook(store()); val f = Faces(16 / 9f, listOf(face(0.3f, 0.1f), face(0.6f, 0.05f)))
        b["https://i.ytimg.com/vi/aaa/hq720.jpg?sqp=-oay&rs=AMz"] = f
        for (a in listOf("https://i.ytimg.com/vi/aaa/maxresdefault.jpg", "https://i9.ytimg.com/vi_webp/aaa/sddefault.webp?sqp=x", "https://i.ytimg.com/vi/aaa/hqdefault.jpg")) assertEquals(f.all, b[a]!!.all)
        b["https://lh3.googleusercontent.com/abc=w544-h544-l90-rj"] = Faces(1f, emptyList())
        assertEquals(0.5f, b["https://lh3.googleusercontent.com/abc=w1200-h1200-l90-rj"]!!.middle(1.58f), 0f)
        assertEquals(null, b["https://i.ytimg.com/vi/other/hqdefault.jpg"])
    }

    // ---- where it's cut

    @Test fun withoutAFaceNothingMoves() {
        assertEquals(0.5f, onVideo(), 0f); assertEquals(0.5f, onSquare(), 0f)
        assertEquals(0.5f, onVideo(face(0.9f, 0.01f, 0.03f)), 0f) // too small to count
        assertEquals(0.5f, FaceCrop.middle(listOf(face(0.9f, 0.1f)), 1f, 1.8f), 0f) // all of it shows anyway
    }

    @Test fun aVideosFaceComesToTheMiddle() {
        assertEquals(0.4f, onVideo(face(0.4f, 0.12f)), 0.01f)
        assertEquals(1f - video / 2, onVideo(face(0.95f, 0.08f)), 1e-3f) // as far as the picture's edge allows
        assertEquals(0.3f, onVideo(face(0.3f, 0.5f)), 0.01f) // wider than what shows
    }

    @Test fun theLargestFaceComesFirst() {
        val big = face(0.8f, 0.16f); val little = face(0.15f, 0.08f)
        assertTrue(whole(big, onVideo(little, big), video)); assertEquals(onVideo(big), onVideo(little, big), 1e-3f)
        val unsure = face(0.15f, 0.17f, score = 0.56f)
        assertTrue(whole(big, onVideo(unsure, big), video))
    }

    @Test fun anotherLargeFaceShowsTooWhereBothFit() {
        val him = face(0.6f, 0.1f); val her = face(0.8f, 0.09f)
        val mid = onVideo(him, her)
        assertTrue(whole(him, mid, video) && whole(her, mid, video))
        val far = face(0.2f, 0.09f)
        assertEquals(onVideo(him), onVideo(him, far), 1e-3f) // too far: never at the first one's cost
    }

    @Test fun theLargestFaceIsNeverCutOnAVideo() {
        for (x in 0..20) for (o in 0..20) for (w in listOf(0.06f, 0.12f, 0.2f)) {
            val a = face((x / 20f).coerceIn(w / 2, 1 - w / 2), w); val b = face((o / 20f).coerceIn(w * 0.45f, 1 - w * 0.45f), w * 0.9f)
            val mid = onVideo(a, b)
            assertTrue("$a $b", whole(a, mid, video)); assertTrue(mid >= video / 2 - 1e-4f && mid <= 1 - video / 2 + 1e-4f)
        }
    }

    @Test fun aSquareCoverMovesOnlyToSaveItsFaceAndByTheLeast() {
        assertEquals(0.5f, onSquare(face(0.74f, 0.13f)), 0f) // whole already
        assertEquals(0.5f, onSquare(face(0.78f, 0.14f)), 0f) // hardly cut
        val cut = face(0.15f, 0.25f)
        val mid = onSquare(cut)
        assertTrue(whole(cut, mid, square)); assertEquals(cut.x - cut.w * 0.55f + square / 2, mid, 1e-3f)
        assertEquals(0.5f, onSquare(face(0.9f, 0.06f)), 0f) // a small one, in a scene or a crowd: the title matters more
    }

    @Test fun aSquareCoverKeepsTwoHalvesRatherThanOneFace() {
        val him = face(0.26f, 0.48f); val her = face(0.73f, 0.48f) // cheek to cheek, over the whole cover
        assertEquals(0.5f, onSquare(him, her), 0f)
    }

    @Test fun whatIsRightForANarrowFrameIsForAWiderOne() {
        for (f in listOf(face(0.1f, 0.18f), face(0.85f, 0.2f), face(0.4f, 0.12f))) for (wide in listOf(0f, 0.1f, 0.2f)) {
            val seen = video + wide
            assertTrue(whole(f, seen / 2 - TallCover.left(onVideo(f), seen, 1f), seen)) // the middle of what that frame shows
        }
    }

    @Test fun theFrameNeverRunsPastThePicture() {
        assertEquals(0f, TallCover.left(0.1f, 100f, 160f), 0f); assertEquals(-60f, TallCover.left(0.9f, 100f, 160f), 0f)
        assertEquals(-30f, TallCover.left(0.5f, 100f, 160f), 1e-4f); assertEquals(10f, TallCover.left(0.9f, 100f, 80f), 0f) // too narrow a picture: in the middle
        val px = IntArray(8 * 2) { it % 8 }
        assertEquals(listOf(4, 5, 6, 7), CalmRows.frame(px, 8, 2, null, 4, mid = 1f).take(4).map { it and 0xFF }) // the surface under it is cut the same
    }

    @Test fun theSurfaceLiesUnderTheCoverAsItIsDrawn() {
        val w = 200; val shown = 120f; val seen = shown / w; val from = 40
        for (full in listOf(200, 160, 356)) for (mid in listOf(0.1f, 0.35f, 0.5f, 0.7f, 1f)) { // a square cover, one with grown rows, a video
            val col = CalmRows.frame(IntArray(full * 2) { it % full }, full, 2, null, w, mid, seen)
            val x = TallCover.left(mid, shown, full.toFloat()) // where drawTall puts it
            for (i in 0 until shown.toInt()) assertEquals("$full $mid", i - x, (col[from + i] and 0xFFFFFF).toFloat(), 1.01f)
        }
    }

    // ---- Full width and Edge to edge, from one kept face

    private val tall = 1.58f; private val w = 501f
    /** What shows of a picture [aspect] wide in Edge to edge's frame, [high] times as tall as wide: from … to across it. */
    private fun edge(mid: Float, aspect: Float, high: Float = tall) = TallCover.plain(aspect, w, w * high, mid).let { r ->
        assertEquals(0f, r.top, 0.01f); assertEquals(w * high, r.height, 0.01f) // nothing off its top or foot
        -r.left / r.width to (w - r.left) / r.width
    }
    /** And in Full width's, a square cover's rows grown to [rows] times its height. */
    private fun full(mid: Float, aspect: Float, rows: Float = 1f) = (w * tall * aspect / rows).let { p -> val x = TallCover.left(mid, w, p); -x / p to (w - x) / p }
    private fun Pair<Float, Float>.shows(f: Face) = f.x - f.w / 2 >= first - 1e-3f && f.x + f.w / 2 <= second + 1e-3f
    private fun Pair<Float, Float>.inside() = first >= -1e-4f && second <= 1f + 1e-4f

    @Test fun oneKeptFaceShowsInBothStyles() {
        val book = FaceBook(store())
        for (aspect in listOf(1f, 16 / 9f, 0.75f)) for (x in 0..20) {
            val f = face((x / 20f).coerceIn(0.1f, 0.9f), 0.2f)
            book["a"] = Faces(aspect, listOf(f))
            val mid = FaceBook(store().also { FaceBook(it)["a"] = book["a"]!! })["a"]!!.middle(tall) // read back: the other style finds nothing again
            val cut = 0.25f * f.w // on a cover laid out by hand a face may lose this much before it moves
            for (s in listOf(edge(mid, aspect), full(mid, aspect), full(mid, aspect, if (aspect == 1f) 1.2f else 1f))) {
                assertTrue("$aspect $x $s", s.inside())
                assertTrue("$aspect $x $s", if (mid == 0.5f && aspect < 1.2f) s.shows(f.copy(w = f.w - 2 * cut)) else s.shows(f))
            }
            assertEquals(edge(mid, aspect).first, full(mid, aspect).first, 1e-4f) // a style switch doesn't move it
        }
    }

    @Test fun withoutAFaceEdgeToEdgeIsCutInTheMiddleAsBefore() {
        for (aspect in listOf(1f, 16 / 9f)) {
            val (a, b) = edge(Faces(aspect, emptyList()).middle(tall), aspect)
            assertEquals(0.5f, (a + b) / 2, 1e-4f); assertEquals(1f / (tall * aspect), b - a, 1e-4f)
        }
        edge(0.5f, 1f, 1f).let { (a, b) -> assertEquals(0f, a, 1e-4f); assertEquals(1f, b, 1e-4f) } // a square cover sideways: whole
    }

    @Test fun sidewaysAVideoIsCutByItsFaceAndASquareCoverIsNot() {
        val f = face(0.12f, 0.15f)
        assertTrue(edge(Faces(16 / 9f, listOf(f)).middle(1f), 16 / 9f, 1f).let { it.inside() && it.shows(f) })
        assertEquals(0.5f, Faces(1f, listOf(f)).middle(1f), 0f)
    }

    @Test fun severalFacesShowTogetherInEdgeToEdgeWhereTheyFit() {
        val him = face(0.12f, 0.1f); val her = face(0.3f, 0.09f)
        assertTrue(edge(Faces(16 / 9f, listOf(him, her)).middle(tall), 16 / 9f).let { it.shows(him) && it.shows(her) })
    }

    // ---- the finder itself, on drawn faces

    private val finder by lazy { FaceFinder(File("src/main/assets/faces.bin").readBytes()) }

    @Test fun findsDrawnFaces() {
        val w = 320; val h = 180
        val px = IntArray(w * h) { 0x5577AA }
        px.face(w, 230, 90, 80f); px.face(w, 60, 90, 45f)
        val found = finder.find(px, w, h)
        assertEquals(2, found.size)
        val big = found.maxByOrNull { it.w }!!
        assertEquals(230f / w, big.x, 0.03f); assertEquals(0.5f, big.y, 0.06f); assertEquals(80f / w, big.w, 0.08f)
        assertEquals(60f / w, found.minByOrNull { it.w }!!.x, 0.03f)
    }

    @Test fun findsNothingWhereThereIsNone() {
        assertTrue(finder.find(IntArray(320 * 320), 320, 320).isEmpty())
        assertTrue(finder.find(IntArray(320 * 320) { if ((it % 320 / 14 + it / 320 / 20) % 2 == 0) 0xFFFFFF else 0x111111 }, 320, 320).isEmpty())
        assertTrue(finder.find(IntArray(7) { 0x808080 }, 7, 1).isEmpty()) // any size will do
    }

    /** A plain drawn face, its middle at [cx], [cy] and [s] px across, on a plain ground. */
    private fun IntArray.face(w: Int, cx: Int, cy: Int, s: Float) {
        fun oval(x0: Float, y0: Float, rx: Float, ry: Float, r: Int, g: Int, b: Int, soft: Float = 0.25f) {
            for (i in indices) {
                val d = hypot((i % w - cx - x0 * s) / (rx * s), (i / w - cy - y0 * s) / (ry * s)); if (d >= 1f) continue
                val a = ((1f - d) / soft).coerceAtMost(1f); val p = this[i]
                fun mix(of: Int, to: Int) = (of + (to - of) * a).toInt()
                this[i] = (mix(p shr 16 and 0xFF, r) shl 16) or (mix(p shr 8 and 0xFF, g) shl 8) or mix(p and 0xFF, b)
            }
        }
        oval(0f, -0.12f, 0.62f, 0.74f, 35, 25, 22) // hair
        oval(0f, 0.75f, 0.3f, 0.4f, 185, 130, 105) // neck
        oval(0f, 0.05f, 0.5f, 0.66f, 222, 170, 140) // face
        for (e in listOf(-1, 1)) {
            oval(e * 0.21f, -0.2f, 0.13f, 0.035f, 50, 35, 30) // brow
            oval(e * 0.21f, -0.07f, 0.12f, 0.06f, 245, 240, 238); oval(e * 0.21f, -0.07f, 0.055f, 0.06f, 30, 22, 20) // eye
            oval(e * 0.06f, 0.2f, 0.04f, 0.03f, 140, 85, 70) // nostril
        }
        oval(0f, 0.1f, 0.05f, 0.16f, 236, 190, 162); oval(0f, 0.36f, 0.17f, 0.05f, 170, 70, 70) // nose, mouth
    }
}
