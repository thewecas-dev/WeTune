package com.wetune

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import com.wetune.ui.CoverTone
import com.wetune.ui.contrast
import com.wetune.ui2.Accent2
import com.wetune.ui2.Dark2
import com.wetune.ui2.kit.CanvasFoot
import com.wetune.ui2.kit.CoverLayer
import com.wetune.ui2.kit.CoverPage
import com.wetune.ui2.kit.CoverStack
import com.wetune.ui2.kit.CoverTail
import com.wetune.ui2.kit.EntryLook
import com.wetune.ui2.kit.FootArt
import com.wetune.ui2.kit.HazeMath
import com.wetune.ui2.kit.Mesh
import com.wetune.ui2.kit.alone
import com.wetune.ui2.np.NpLook
import com.wetune.ui2.np.RoomGeo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.roundToInt

/** The cover carried on below its bottom edge: Now Playing's Full width. */
class Ui2CoverTailTest {
    private val w = CoverTail.PX
    private val noise = java.util.Random(3)
    private val busy = IntArray(w * w) { 0xFF000000.toInt() or noise.nextInt(0x1000000) }

    // Centred, Wide, Capsule and Split's controls (about), the lyric slot closed, open and with its English, on ordinary, narrow, short and big screens
    private val rooms = listOf(328f, 316f, 262f, 254f).flatMap { p -> listOf(0f, 23f, 57f).flatMap { l -> listOf(501f to 1113f, 480f to 1067f, 411f to 914f, 360f to 800f, 360f to 640f, 800f to 1280f).map { (w, h) -> { edge: Boolean -> RoomGeo(w, h, 32f, 24f, 0f, 0f, p, 56f, l, edge = edge) } } } }

    @Test fun fullWidthEndsRightOverTheText() {
        for (r in rooms) {
            val e = r(true); val f = r(false)
            assertTrue(f.foot && !f.edge && e.edge && !e.foot)
            assertEquals(f.textTop - RoomGeo.FOOT_GAP, f.art.bottom, 0.01f); assertEquals(e.textTop - RoomGeo.GUTTER, e.art.bottom, 0.01f) // Edge to edge stays clear
            assertEquals(f.art, f.cover); assertEquals(f.art.top, e.art.top, 0f); assertEquals(f.art.width, e.art.width, 0f)
            assertTrue(f.w / f.image.width >= e.w / e.image.width - if (f.w == 501f) 0.016f else 0.034f) // the closer foot costs the sides next to nothing
        }
        assertFalse(RoomGeo(1067f, 480f, 32f, 0f, 0f, 0f, 262f, 56f, 0f).foot) // sideways: as it was
        assertTrue(NpLook.footed("full")); assertFalse(NpLook.footed("square")); assertFalse(NpLook.footed("edge"))
    }

    @Test fun theTailReachesTheControls() {
        for (r in rooms) r(false).let { g ->
            assertTrue(g.share in 0.5f..1f)
            assertTrue(g.art.bottom + CoverTail.EXT * g.image.width > g.restTop + 80f) // on behind the title and the seek bar
        }
    }

    private fun flat(c: (Int) -> Int) = IntArray(w * w, c)
    private fun row(top: Int, foot: Int) = flat { Mesh.mix(top, foot, (it / w) / (w - 1f)) } // a smooth cover, its light going evenly to its foot
    private val smooth = listOf(
        flat { 0xFFFFFFFF.toInt() }, flat { 0xFF000000.toInt() }, flat { 0xFFFF486A.toInt() }, row(0xFF6A4A7A.toInt(), 0xFFFF4A6E.toInt()), row(0xFFFFFFFF.toInt(), 0xFF404040.toInt()), row(0xFF202830.toInt(), 0xFFFFEE88.toInt()),
    )
    private val split = flat { if (it % w < w / 2) 0xFFFFFFFF.toInt() else 0xFF101010.toInt() } // one sharp line down to the edge: busy enough to soften
    private val covers = smooth + listOf(
        flat { 0xFFFFEE00.toInt() }, flat { 0xFF00FFCC.toInt() }, split,
        busy, flat { if ((it / w / 8 + it % w / 8) % 2 == 0) 0xFFFFFFFF.toInt() else 0xFF000000.toInt() }, // a chequered one: white squares right down to the edge
    )
    private val lens = listOf(CoverTail.EXT, CoverTail.EXT_BLACK)
    private val softened get() = listOf(busy, split, covers.last()) // their last stretch softens

    /** What's on screen, from the surface's first row down: the cover under its ramp, then the surface over [bg]. */
    private fun seen(src: IntArray, f: CoverTail.Foot, bg: Int): IntArray = IntArray(f.px.size) { i ->
        val y = i / f.w - f.over
        Color(f.px[i]).compositeOver(Color(if (y < 0) src[(w + y) * w + i % w] else bg)).toArgb()
    }
    private fun light(px: IntArray, y: Int): Float = (0 until w).map { x -> Mesh.lab(px[y * w + x])[0] }.average().toFloat() // as the eye sees it

    /** The whole point (2026-12-17, the user): nobody can say where the cover ends. Row to row, its light and how fast that changes go on over the edge as anywhere in the ramp. */
    @Test fun noEdgeWhereTheCoverEnds() {
        for ((n, src) in smooth.withIndex()) for ((page, flow) in listOf(null to null, foot(src) to null, null to flowing(src))) {
            val f = CoverTail.room(src, w, w, if (flow != null) CoverTail.EXT_OWN else if (page == null) CoverTail.EXT_BLACK else CoverTail.EXT, field = page, flow = flow)
            val px = seen(src, f, if (flow != null) flow[2] else (page ?: Color.Black).toArgb())
            val l = (0 until f.rows).map { light(px, it) }
            val step = l.zipWithNext { a, b -> b - a } // the slope; step[i]: from row i to i + 1
            val bend = step.zipWithNext { a, b -> abs(b - a) }
            val edge = f.over - 4..f.over + 3
            val rest = (0 until f.over - 12) + (f.over + 12 until bend.size)
            assertTrue("$n: a step", edge.maxOf { abs(step[it]) } <= (0 until f.over - 12).maxOf { abs(step[it]) } * 1.05f + 0.001f)
            assertTrue("$n: a bend", edge.maxOf { bend[it] } <= rest.maxOf { bend[it] } + 0.002f)
        }
    }

    private fun flowing(src: IntArray) = Mesh.flowing(CoverTone.hues(src, CoverTone.foot(src, w, w)), Mesh.palette(src, w, w), src)
    private fun foot(src: IntArray) = Accent2.field(CoverTone.foot(src, w, w), dark = true)

    /** Into the page's colour (2026-12-29, the user: as on the album's and artist's page): the same one, reached under the title, and no line where the cover ends. */
    @Test fun itEndsInTheAlbumPagesColour() {
        for ((n, src) in covers.withIndex()) {
            val page = foot(src); val f = CoverTail.room(src, w, w, field = page)
            val px = seen(src, f, page.toArgb())
            for (i in (f.over + (CoverTail.DEEP * w).toInt() + 1) * w until px.size step 5) for (k in listOf(0, 8, 16)) assertEquals("$n", (page.toArgb() shr k and 0xFF).toFloat(), (px[i] shr k and 0xFF).toFloat(), 2f)
            if (src in smooth) for (x in 0 until w step 7) for (k in listOf(0, 8, 16)) assertTrue("$n: a line", abs((px[(f.over - 1) * w + x] shr k and 0xFF) - (px[f.over * w + x] shr k and 0xFF)) <= 8)
            val c = NpLook.inks(Dark2, page) // the lyric line and the words under it
            for (i in (f.over + (CoverTail.INK * w).roundToInt()) * w until px.size step 5) { val on = Color(px[i])
                assertTrue("$n", contrast(c.text, on) >= 4.4f && contrast(c.text2.compositeOver(on), on) >= 4.4f) }
        }
    }

    /** Over Colour flow (2026-12-29, the user: the cover's foot stayed one colour whatever the choice): into the flow's colours, no line and the text reading. */
    @Test fun itMeltsIntoTheFlow() {
        for ((n, src) in covers.withIndex()) for (s in listOf(w, CoverTail.SMALL)) {
            val pic = if (s == w) src else IntArray(s * s) { src[(it / s * 3 + 1) * w + it % s * 3 + 1] }
            val f = CoverTail.room(pic, s, s, CoverTail.EXT_OWN, flow = flowing(src)); val on = HazeMath.LIGHTEST; val c = NpLook.inks(Dark2, on)
            for (y in f.over + (CoverTail.TEXT * s).roundToInt() + 1 until f.rows step 5) for (x in 0 until s step 7) { val p = Color(f.px[y * s + x]).compositeOver(on)
                assertTrue("$n $y ${contrast(c.text2.compositeOver(p), p)}", contrast(c.text, p) >= 4.5f && contrast(c.text2.compositeOver(p), p) >= 4.4f) }
            if (src in smooth && s == w) for (x in 0 until w step 7) for (k in listOf(0, 8, 16)) {
                val q = f.px[(f.over - 1) * w + x]; val a = q.ushr(24) / 255f
                assertEquals("$n: a line", (src[(w - 1) * w + x] shr k and 0xFF) * (1f - a) + (q shr k and 0xFF) * a, (f.px[f.over * w + x] shr k and 0xFF).toFloat(), 8f)
            }
        }
        fun id(bg: NpLook.Background) = com.wetune.ui2.kit.RoomFoot(1f, bg == NpLook.Background.Black, flow = bg == NpLook.Background.Flow, melt = bg == NpLook.Background.Melt).id // kept apart, or a change would show the old one
        assertEquals(4, NpLook.Background.entries.map(::id).distinct().size) // Gradient starts as Cover colour: the same surface
    }

    /** The open pages' ground is Cover colour's whatever is chosen, so the cover over the lyrics melts into that one (2026-12-30: a dark band under it over Colour flow). */
    @Test fun theOpenPagesCoverMeltsIntoTheirGround() {
        fun spec(bg: NpLook.Background, tall: Float) = com.wetune.ui2.kit.RoomFoot(1f, bg == NpLook.Background.Black, tall, bg == NpLook.Background.Flow, bg == NpLook.Background.Melt)
        val page1 = com.wetune.ui2.kit.RoomFoot(1f, black = false)
        for (bg in NpLook.Background.entries) {
            val s = spec(bg, 1.5f)
            if (bg.own) assertEquals(page1, s.open) else assertTrue(s.open === s) // into the page's colour, or Midnight's black
            assertTrue(spec(bg, 0f).let { it.open === it }) // no tall one: the plain cover's is the resting one too
        }
        // on that ground, all the page's colour from the cover's foot, nothing under the ramp is darker than the page: no band
        for (src in smooth) {
            val page = foot(src); val px = seen(src, CoverTail.room(src, w, w, page1.len, field = page), page.toArgb())
            val over = px.size / w - (page1.len * w).roundToInt(); val from = Mesh.lab(src[(w - 1) * w])[0]; val to = Mesh.lab(page.toArgb())[0]
            for (y in over until px.size / w) assertTrue(light(px, y) >= minOf(from, to) - 0.02f)
        }
    }

    /** A nearly black foot whose channels stray by a few levels (2026-12-29, the user: hard grey, red and green stripes under it): no hue comes of it, and no column steps away from its neighbour. */
    @Test fun aBlackFootsNoiseMakesNoStripes() {
        val r = java.util.Random(5)
        val black = flat { val v = 3 + (it % w) * 4 / w; val ch = { v + r.nextInt(5) - 2 }; (0xFF shl 24) or (ch() shl 16) or (ch() shl 8) or ch() }
        for (s in listOf(w, CoverTail.SMALL)) {
            val f = CoverTail.room(if (s == w) black else IntArray(s * s) { black[(it / s * 3 + 1) * w + it % s * 3 + 1] }, s, s, CoverTail.EXT_OWN, flow = flowing(black))
            for (y in f.over + s / 10 until f.rows - 2 step 3) for (x in 0 until s) {
                val p = f.px[y * s + x]; val c = listOf(16, 8, 0).map { p shr it and 0xFF }
                assertTrue("$x $y ${Integer.toHexString(p)}", c.max() - c.min() <= 3)
                if (x > 0) for (k in listOf(16, 8, 0)) assertTrue("$x $y: a step", abs((p shr k and 0xFF) - (f.px[y * s + x - 1] shr k and 0xFF)) <= 2)
            }
        }
    }

    /** The room's secondary buttons: a lighter step of the field, their icons and words reading on it, and the field told apart from them. */
    @Test fun itsButtonsAreALighterStep() {
        for (h in 0 until 360 step 15) for (s in listOf(0f, 0.3f, 1f)) {
            val page = Accent2.field(Color.hsl(h.toFloat(), s, 0.5f).toArgb(), dark = true)
            for (down in listOf(false, true)) { val b = com.wetune.ui2.np.B3.fill(down, page).compositeOver(page)
                assertTrue("$h $s", contrast(b, page) >= 1.1f && Mesh.lab(b.toArgb())[0] > Mesh.lab(page.toArgb())[0])
                contrast(NpLook.inks(Dark2, page).text, b).let { assertTrue("$h $s $down $it", it >= if (down) 3.4f else 3.8f) } }
        }
    }

    @Test fun theCoverIsOnlyDarkenedAndBelowItRunsOn() {
        for (src in covers) for (len in lens) {
            val f = CoverTail.room(src, w, w, len)
            assertEquals(((1f - CoverTail.FROM) * w).toInt(), f.over, 1)
            val dark = (0 until f.over).map { y -> (0 until w).map { f.px[y * w + it] ushr 24 }.average() }
            if (src !in softened) assertEquals(1, f.px.take(f.over * w).map { it and 0xFFFFFF }.distinct().size) // the ramp alone, one tone: the picture stays sharp and whole (a grainy or patterned one's last stretch softens)
            assertTrue(dark.first() < 1.0); assertTrue(src in softened || dark.zipWithNext().all { (a, b) -> b - a > -0.2 && b - a < 6 }) // no line where it starts, none on the way
            if (src !in softened) for (x in 0 until w step 7) for (k in listOf(0, 8, 16)) { // the first row under the edge is the cover's last, as dark
                val c = src[(w - 1) * w + x] shr k and 0xFF; val q = f.px[(f.over - 1) * w + x].ushr(24) / 255f
                assertEquals((c * (1f - q) + (f.px[0] shr k and 0xFF) * q).toInt(), f.px[f.over * w + x] shr k and 0xFF, if (src in smooth) 4 else 12)
            }
            val a = (f.over until f.rows).map { f.px[it * w] ushr 24 }
            assertTrue(a.first() >= 254 && a.last() <= 1 && a.zipWithNext().all { (p, q) -> p - q <= 6 }) // it dissolves, slowly
        }
    }

    /** Column by column too: pale stays pale and black stays black past the edge, and nothing lights up again under it (2026-12-17, the pale cover with a black skirt). */
    @Test fun eachColumnCarriesOnAndNoneGlows() {
        val src = flat { if (it % w in w / 4..w / 2) 0xFF101012.toInt() else Mesh.mix(0xFF909090.toInt(), 0xFFE0D8D0.toInt(), it / w / (w - 1f)) }
        for (len in lens) {
            val px = seen(src, CoverTail.room(src, w, w, len), 0xFF000000.toInt()); val over = CoverTail.room(src, w, w, len).over
            fun l(x: Int, y: Int) = Mesh.lab(px[y * w + x])[0]
            for (x in listOf(w / 8, w * 3 / 8, w * 3 / 4)) for (y in over - 3..over + 3) assertTrue("$x", abs(l(x, y + 1) - l(x, y)) < 0.02f)
            val rows = (over..over + w * 35 / 100).map { light(px, it) }
            assertTrue(rows.zipWithNext().all { (a, b) -> b - a < 0.004f })
        }
    }

    /** Lettering or a bright patch that ends just above the edge leaves no box under it (2026-12-27, the user: dark boxes behind the controls): from a few px on, no step across or down that the eye would find. */
    @Test fun letteringAtTheFootLeavesNoBoxUnderIt() {
        class Ink(val from: Float, val to: Float, val top: Float, val foot: Float, val letters: Boolean = true)
        val inks = mapOf(
            "centre" to Ink(0.35f, 0.65f, 0.84f, 0.97f), "left" to Ink(0.04f, 0.4f, 0.86f, 0.96f), "right" to Ink(0.6f, 0.96f, 0.86f, 0.97f),
            "full width" to Ink(0.03f, 0.97f, 0.9f, 0.96f), "patch" to Ink(0.35f, 0.65f, 0.8f, 0.97f, false), "plain" to Ink(0f, 0f, 0f, 0f),
        )
        for (s in listOf(w, CoverTail.SMALL)) for ((n, k) in inks) for ((ground, ink) in listOf(0xFF0A3058 to 0xFFFFFFFF, 0xFF080808 to 0xFFFF3030, 0xFF5A3520 to 0xFFFFF0D0)) for (len in lens) {
            val src = IntArray(s * s) {
                val x = (it % s + 0.5f) / s; val y = (it / s + 0.5f) / s
                val on = x in k.from..k.to && y in k.top..k.foot && !(k.letters && ((x - k.from) % 0.06f > 0.045f || (x - k.from) % 0.06f in 0.015f..0.03f && y > k.top + 0.03f)) // rows of n's
                (if (on) ink else ground).toInt()
            }
            val f = CoverTail.room(src, s, s, len)
            val l = Array(f.rows - f.over) { y -> FloatArray(s) { x -> Mesh.lab(f.px[(f.over + y) * s + x])[0] } }
            fun soft(x: Int, y: Int): Float { var v = 0f; for (j in -2..2) for (i in -2..2) v += l[(y + j).coerceIn(l.indices)][(x + i).coerceIn(0, s - 1)]; return v / 25 } // without the grain
            val d = s / 72 // half of a 36th of the width: about 11 dp each way
            var across = 0f; var bend = 0f
            for (y in d * 2 until (s * 0.35f).toInt()) for (x in d until s - d) {
                across = maxOf(across, abs(soft(x + d, y) - soft(x - d, y)))
                bend = maxOf(bend, abs(soft(x, y + d) + soft(x, y - d) - 2 * soft(x, y))) // a glow fading evenly is fine, a line isn't
            }
            assertTrue("$n $s: a side, $across", across < 0.018f); assertTrue("$n $s: a line, $bend", bend < 0.007f)
        }
    }

    @Test fun aDarkCoverIsLeftAsItIs() {
        val f = CoverTail.room(flat { 0xFF141014.toInt() }, w, w)
        assertTrue(f.px.take(f.over * w).all { it ushr 24 <= 1 })
    }

    /** Both inks on every pixel from where the text may start, over any background white reads on. */
    @Test fun theTextReads() {
        for ((n, src) in covers.withIndex()) for (len in lens) for (bg in listOf(0xFF000000.toInt(), 0xFF454545.toInt())) {
            val f = CoverTail.room(src, w, w, len); val px = seen(src, f, bg)
            for (i in (f.over + (CoverTail.TEXT * w).roundToInt()) * w until px.size) {
                assertTrue("$n", EntryLook.inkContrast(Color(px[i]), Dark2) >= 4.5f)
                assertTrue("$n", com.wetune.ui.contrast(Dark2.text.compositeOver(Color(px[i])), Color(px[i])) >= 7f) // the title and the sung line
            }
        }
    }

    /** A busy cover is darkened only as much as its text needs (2026-12-21, the user: its lower third went too dark), and keeps its own light above the ramp. */
    @Test fun aBusyCoverIsDarkenedOnlyAsTheTextNeeds() {
        val r = java.util.Random(5)
        val dim = IntArray(w * w) { val v = 20 + r.nextInt(50); 0xFF000000.toInt() or (v shl 16) or (v / 2 shl 8) or v } // busy, but dark: white reads on it already
        assertTrue(CoverTail.room(dim, w, w).deep < 0.1f)
        val f = CoverTail.room(busy, w, w)
        assertTrue(f.px.take((f.over * 0.3f).toInt() * w).all { it ushr 24 < 40 }) // the ramp's first stretch hardly darkens it
    }

    @Test fun theTextStartsWhereItReads() {
        for (r in rooms) r(false).let { g -> assertTrue(CoverTail.TEXT * g.image.width <= RoomGeo.FOOT_GAP + 5f) } // its letters start 5 dp into their line
    }

    @Test fun theEdgesColoursStayApartLeftToRight() {
        val f = CoverTail.room(flat { if (it % w < w / 2) 0xFF2060FF.toInt() else 0xFFFF6020.toInt() }, w, w)
        val row = (f.over + w / 6) * w
        val l = f.px[row + 10]; val r = f.px[row + w - 10]
        assertTrue((l and 0xFF) - (l shr 16 and 0xFF) > 30); assertTrue((r shr 16 and 0xFF) - (r and 0xFF) > 30)
    }

    /** The one made at once is the same surface, only softer: nothing under the cover changes as the sharp one takes over. */
    @Test fun aQuickOneLooksTheSame() {
        val s = CoverTail.SMALL
        for (src in smooth) {
            val small = IntArray(s * s) { src[(it / s * 3 + 1) * w + it % s * 3 + 1] }
            val q = CoverTail.room(small, s, s); val f = CoverTail.room(src, w, w)
            for (y in 0 until q.rows) for (k in listOf(0, 8, 16, 24)) {
                val i = y * s + s / 2; val j = ((y - q.over) * 3 + 1 + f.over).coerceIn(0, f.rows - 1) * w + w / 2
                if (q.px[i] ushr 24 > 60) assertEquals(f.px[j] ushr k and 0xFF, q.px[i] ushr k and 0xFF, 6)
            }
        }
    }

    /** Under a Canvas the blurred copy has wholly taken over by the edge, so the two can't part there as the video moves. */
    @Test fun aCanvasMeetsItsCopyAboveTheEdge() {
        val s = CoverTail.SMALL
        val f = CoverTail.through(IntArray(64 * 90) { 0xFFCC5040.toInt() }, 64, 90, 1f, 0f, 0.6f) // one that ends with the frame
        assertTrue((0 until s).all { f.px[(f.over - 1) * s + it] ushr 24 >= 250 })
        val a = (0 until f.over).map { f.px[it * s + 5] ushr 24 }
        assertTrue(a.zipWithNext().all { (p, q) -> q - p in -1..60 })
    }

    /** Added up without a layer of its own the surface glowed over the picture, several times a second (2026-12-17, the user): only a single one, whole, goes without. */
    @Test fun onlyOneSurfaceAloneNeedsNoLayer() {
        assertTrue(alone(1)); assertFalse(alone(0)); assertFalse(alone(2))
    }

    /** One Canvas surface melts into the next: whatever comes when, what shows never jumps. */
    @Test fun theCanvassSurfacesNeverJump() {
        val time = Time(); val scope = CoroutineScope(time + time.frames)
        val foot = (0..4).map { i -> stub().let { FootArt(it, it, Color.Black, "$i") } }
        val c = CanvasFoot(foot[0])
        scope.launch { for (f in foot.drop(1)) withTimeoutOrNull(300) { c.show(f) } } // each cut off on its way
        var last = mapOf("0" to 1f)
        for (t in 0L..3000L step 16) {
            time.runTo(t)
            val now = c.tails().associate { (f, a) -> f.of to a }
            assertEquals(1f, now.values.sum(), 0.001f)
            for (k in now.keys + last.keys) assertTrue("$t $k", abs((now[k] ?: 0f) - (last[k] ?: 0f)) < 0.1f)
            last = now
        }
        scope.coroutineContext[Job]?.cancel()
    }

    /** The pill's words are judged on what lies behind it: this surface, not the bare background. */
    @Test fun thePillSeesTheSurface() {
        val f = CoverTail.room(flat { 0xFFFF486A.toInt() }, w, w)
        val stub = java.lang.reflect.Proxy.newProxyInstance(javaClass.classLoader, arrayOf(androidx.compose.ui.graphics.ImageBitmap::class.java)) { _, m, _ -> if (m.name == "getWidth") w else null } as androidx.compose.ui.graphics.ImageBitmap
        val foot = FootArt(stub, stub, Color.Black, "", IntArray(f.rows - f.over) { f.px[(f.over + it) * w] })
        val g = rooms.first()(false)
        for (d in g.pillRows()) { val on = foot.over(Color.Black, d); assertTrue(d > 0f && on != Color.Black && EntryLook.inkContrast(on, Dark2) >= 4.5f) }
        assertEquals(Color.Black, foot.over(Color.Black, 2f)) // past it, the background
    }

    @Test fun midnightIsBlackAgainByTheScreensEnd() {
        val f = CoverTail.room(flat { 0xFFFFFFFF.toInt() }, w, w, CoverTail.EXT_BLACK)
        for (r in rooms) r(false).takeIf { it.w < 600f }?.let { g -> // phones; the home bar's strip, at the very end: a trace at most
            val y = f.over + ((g.h - g.art.bottom) / g.image.width * w).toInt()
            assertTrue("${g.h}", y >= f.rows || f.px[y * w] ushr 24 < 20)
        }
    }

    private fun assertEquals(expected: Int, actual: Int, delta: Int) = assertTrue("$actual vs $expected", abs(expected - actual) <= delta)

    @Test fun underATexturedCoverTheColourIsSmooth() {
        val stripes = IntArray(w * w) { val x = it % w; if (x % 4 < 2) 0xFF909090.toInt() else 0xFF606060.toInt() }
        for (src in listOf(busy, stripes)) {
            val f = CoverTail.room(src, w, w)
            fun rough(row: Int) = (1 until w).map { x -> abs((f.px[row * w + x] shr 8 and 0xFF) - (f.px[row * w + x - 1] shr 8 and 0xFF)) }.average()
            for (y in f.over + 3 until f.rows - w / 8) assertTrue("$y: ${rough(y)}", rough(y) < 1.6) // the dither, no more
            val px = seen(src, f, 0xFF000000.toInt()) // and no line where the cover ends
            assertTrue((0 until w).map { x -> abs((px[(f.over - 1) * w + x] shr 8 and 0xFF) - (px[f.over * w + x] shr 8 and 0xFF)) }.average() < 2.0)
            assertTrue((f.over - 5 until f.over).any { f.px[it * w + 9] and 0xFFFFFF != f.px[0] and 0xFFFFFF }) // it softens over the cover's last stretch
        }
        val plain = CoverTail.room(flat { 0xFF808080.toInt() }, w, w) // a smooth one keeps its own last row: the ramp alone lies on it
        assertEquals(1, (0 until plain.over).map { plain.px[it * w] and 0xFFFFFF }.distinct().size)
    }

    // ---- the room's songs, each one thing ----

    private fun stub() = object : androidx.compose.ui.graphics.ImageBitmap {
        override val width = 1; override val height = 1; override val hasAlpha = true
        override val colorSpace get() = androidx.compose.ui.graphics.colorspace.ColorSpaces.Srgb
        override val config get() = androidx.compose.ui.graphics.ImageBitmapConfig.Argb8888
        override fun readPixels(buffer: IntArray, startX: Int, startY: Int, width: Int, height: Int, bufferOffset: Int, stride: Int) = Unit
        override fun prepareToDraw() = Unit
    }
    private fun page(of: String, whole: Boolean = true) = stub().let { CoverPage(it, FootArt(it, it, Color.Black, of), null, whole = whole) }
    private val soft = { CoverPage(null, null, null) }
    /** Its own clock, so a busy machine changes nothing. */
    @OptIn(kotlinx.coroutines.InternalCoroutinesApi::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private class Time : kotlinx.coroutines.CoroutineDispatcher(), kotlinx.coroutines.Delay {
        var now = 0L; private var n = 0L
        private class Due(val at: Long, val n: Long, val go: Runnable)
        private val due = java.util.PriorityQueue<Due>(compareBy({ it.at }, { it.n }))
        override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) { due += Due(now, n++, block) }
        override fun scheduleResumeAfterDelay(timeMillis: Long, continuation: kotlinx.coroutines.CancellableContinuation<Unit>) { due += Due(now + timeMillis, n++) { with(continuation) { resumeUndispatched(Unit) } } }
        override fun invokeOnTimeout(timeMillis: Long, block: Runnable, context: kotlin.coroutines.CoroutineContext) = Due(now + timeMillis, n++, block).let { d -> due += d; kotlinx.coroutines.DisposableHandle { due.remove(d) } }
        fun runTo(ms: Long) { while ((due.peek()?.at ?: Long.MAX_VALUE) <= ms) due.poll()!!.let { now = it.at; it.go.run() }; now = ms }
        val frames = object : androidx.compose.runtime.MonotonicFrameClock {
            override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R { kotlinx.coroutines.delay(16); return onFrame(now * 1_000_000) }
        }
    }
    private var changed = 0L // when the top song last changed, ms
    /** Runs [go] with the room's own effects, looking at every frame: no picture without the surface made from it. */
    private fun watch(st: CoverStack, ms: Long = 900, go: suspend CoroutineScope.() -> Unit): List<String> {
        val time = Time(); val scope = CoroutineScope(time + time.frames); var failed: Throwable? = null
        val seen = mutableListOf(st.top.id); val ran = HashSet<Any>()
        scope.launch { try { go() } catch (e: Throwable) { failed = e } }
        for (t in 0..ms step 8) {
            time.runTo(t)
            for (l in st.layers) {
                if (ran.add(l)) scope.launch { l.come(); st.done(l) }
                if (ran.add(l to l.turn)) scope.launch { l.fade() }
                if (l.page.picture != null) { assertTrue(l.page.foot?.image === l.page.picture); assertEquals(1f, l.feet().map { it.second }.sum(), 0.001f) }
            }
            assertEquals(1f, st.layers.first().p, 0f) // something always covers the whole screen
            val top = st.top.let { it.id + if (it.page.soft) "?" else if (it.page.whole) "" else "-" }
            if (seen.lastOrNull() != top) { seen += top; changed = t }
        }
        scope.coroutineContext[Job]?.cancel(); failed?.let { throw it }
        assertEquals(1, st.layers.size)
        return seen
    }
    private fun stack() = CoverStack(CoverLayer("a", page("a")))

    @Test fun theOldSongStaysUntilTheNewOneIsWhole() {
        assertEquals(listOf("a", "b"), stack().let { s -> watch(s) { s.bring("b", 1, soft, { page("b", false) }, { page("b") }) } })
        val s = stack()
        assertEquals(listOf("a", "b"), watch(s) { s.bring("b", 1, soft, { page("b", false) }, { delay(150); page("b") }) })
        assertTrue("$changed", changed in 150..180)
    }

    @Test fun aLateCoverShowsItsSmallCopyThenItself() =
        assertEquals(listOf("a", "b-", "b"), stack().let { s -> watch(s, 1300) { s.bring("b", 1, soft, { page("b", false) }, { delay(700); page("b") }) } })

    @Test fun withNothingYetTheWholeScreenIsItsColour() {
        assertEquals(listOf("a", "b?", "b-", "b"), stack().let { s -> watch(s, 1800) { s.bring("b", 1, soft, { delay(600); page("b", false) }, { delay(1000); page("b") }) } })
        assertEquals(listOf("a", "b?"), stack().let { s -> watch(s) { s.bring("b", 1, soft, { null }, { null }) } }) // no picture at all: at once
    }

    @Test fun songsSkippedPastNeverShow() {
        val s = stack()
        assertEquals(listOf("a", "b", "f"), watch(s, 1500) {
            s.bring("b", 1, soft, { null }, { page("b") })
            for (id in listOf("c", "d", "e")) withTimeoutOrNull(40) { s.bring(id, 1, soft, { null }, { page(id) }) }
            s.bring("f", 1, soft, { null }, { page("f") })
        })
    }

    @Test fun theTwoDriftTogetherAndAFingerPutsAPageInPlace() {
        val s = stack(); s.show("b", page("b"), 1)
        assertEquals(1f, s.drift(s.top), 0f); assertEquals(0f, s.drift(s.layers[0]), 0f) // the new one from the right, the old one unmoved
        val c = CoverLayer("c", page("c")); s.put(c)
        s.show("c", c.page, 1); assertTrue(s.top === c); assertFalse(s.moving) // its song arrives: nothing moves again
    }
}
