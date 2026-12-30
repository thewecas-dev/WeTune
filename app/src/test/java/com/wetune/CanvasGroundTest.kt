package com.wetune

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import com.wetune.ui.contrast
import com.wetune.ui.player.canvasFrame
import com.wetune.ui2.Accent2
import com.wetune.ui2.Dark2
import com.wetune.ui2.kit.CanvasFoot
import com.wetune.ui2.kit.CoverTail
import com.wetune.ui2.kit.EntryLook
import com.wetune.ui2.kit.FootArt
import com.wetune.ui2.kit.Mesh
import com.wetune.ui2.np.CanvasFlow
import com.wetune.ui2.np.CanvasGround
import com.wetune.ui2.np.CanvasShape
import com.wetune.ui2.np.CanvasStill
import com.wetune.ui2.np.NpLook
import com.wetune.ui2.np.NpStyleLook
import com.wetune.ui2.np.Room2
import com.wetune.ui2.np.RoomGeo
import com.wetune.ui2.np.canvasHues
import com.wetune.ui2.np.canvasTone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

/** The one ground under a playing Canvas: it follows the video slowly, and text always reads on it. */
class CanvasGroundTest {
    private val w = 64; private val h = 112
    private fun frame(at: (Int, Int) -> Int) = IntArray(w * h) { at(it % w, it / w) or 0xFF000000.toInt() }
    private fun flat(c: Int) = frame { _, _ -> c }
    /** A wall of [wall] with a figure in [figure] walking across it, [k] of the way. */
    private fun walk(wall: Int, figure: Int, k: Float) = frame { x, y -> if (x in (k * 48).toInt()..(k * 48).toInt() + 14 && y > 20) figure else CoverTail.mix(wall, 0x000000, 0.25f * y / h) }
    private fun start(px: IntArray) = CanvasFlow.of(px, w, h)
    /** The ground's looks as [frames] pass, two a second, the first one's first. */
    private fun run(first: CanvasFlow, frames: List<IntArray>) = frames.runningFold(first) { f, px -> f.next(px) }
    private fun surface(f: CanvasFlow) = CoverTail.through(f.px, w, h, 1f, 0.4f, 0.9f)
    /** The most any channel of what is drawn, the field or the surface, differs between [a] and [b]. */
    private fun step(a: CanvasFlow, b: CanvasFlow): Int {
        fun far(p: Int, q: Int) = (0..16 step 8).maxOf { abs((p shr it and 0xFF) - (q shr it and 0xFF)) }
        val p = surface(a); val q = surface(b)
        return maxOf(far(a.field.toArgb(), b.field.toArgb()), (p.over * p.w until p.px.size).maxOf { if (p.px[it] ushr 24 < 8) 0 else far(p.px[it], q.px[it]) })
    }
    private fun hueOf(c: Color) = Accent2.hue(c.toArgb())
    private val blue = walk(0x2850A0, 0xC09060, 0.3f); private val red = walk(0xA02020, 0x208040, 0.6f)

    @Test fun aHardCutDriftsOverOneToThreeSeconds() {
        val all = run(start(blue), List(12) { red })
        val whole = step(all.first(), start(red))
        val steps = all.zipWithNext { a, b -> step(a, b) }
        assertTrue("$steps of $whole", steps.all { it <= whole / 3 }) // half a second never brings more than about a quarter (a third where the ceiling bends it)
        val left = all.map { step(it, start(red)) / whole.toFloat() }
        assertTrue("$left", left[1] > 0.7f && left[2] in 0.35f..0.65f && left[6] < 0.15f && left[10] < 0.03f)
        assertTrue("$left", left.zipWithNext().all { (a, b) -> b <= a + 0.02f }) // straight there, never past it
        assertTrue(Accent2.apart(0xA02020, all.last().field.toArgb()) < 12f) // red lies on both ends of the wheel
    }

    @Test fun aFlashOfBlackOrWhiteIsNeverSeen() {
        for (odd in listOf(0x000000, 0xFFFFFF)) for (n in 1..CanvasFlow.HOLD) {
            val all = run(start(blue), List(n) { flat(odd) } + List(4) { blue })
            assertTrue(all.zipWithNext().all { (a, b) -> step(a, b) == 0 })
            assertTrue(all.zipWithNext().all { (a, b) -> a.same(b) }) // so nothing is made or drawn again
        }
        // on the way from one scene to another, a flash doesn't stop it either
        val cut = run(start(blue), List(2) { red } + listOf(flat(0)) + List(6) { red })
        assertTrue(cut.zipWithNext().drop(1).all { (a, b) -> step(a, start(red)) >= step(b, start(red)) })
        // a video that stays black turns the ground black, as softly as a cut
        val black = run(start(blue), List(16) { flat(0) })
        assertTrue(black.last().field.luminance() < 0.002f)
        val fades = black.zipWithNext { a, b -> step(a, b) }; val whole = step(black.first(), black.last())
        assertTrue("$fades of $whole", fades.all { it <= whole * 0.4f }) // the ceiling holds the first steps back, so the ones after are a little larger
    }

    @Test fun theLoopPointIsAsSoftAsAnyCut() {
        val loop = (0..7).map { walk(CoverTail.mix(0x2850A0, 0xA02020, it / 7f), 0xE0C080, it / 7f) }
        val all = run(start(loop[0]), List(5) { loop }.flatten().drop(1))
        val whole = step(start(loop.first()), start(loop.last()))
        assertTrue(all.zipWithNext().all { (a, b) -> step(a, b) <= whole * 0.27f + 2 })
    }

    @Test fun aFlickeringVideoDoesNotPump() {
        val all = run(start(blue), List(20) { if (it % 2 == 0) red else blue }).drop(8)
        val whole = step(start(blue), start(red))
        assertTrue(all.zipWithNext().all { (a, b) -> step(a, b) <= whole * 0.25f })
    }

    private val frames get() = listOf(flat(0xFFFFFF), flat(0xFFE000), flat(0x00FFFF), flat(0xFF00FF), flat(0x00FF00), flat(0xFF2020), flat(0x000000), frame { x, y -> if ((x / 8 + y / 8) % 2 == 0) 0xFFFFFF else 0x101010 },
        frame { x, y -> if (x in 30..33 && y % 20 in 8..11) 0xFFFFFF else 0x080808 }, blue, red)
    /** The rooms a Canvas shows in, Full width: phones of several shapes, a tablet; with and without the lyric line. */
    private val rooms = listOf(480f to 1067f, 501f to 1113f, 360f to 640f, 412f to 915f, 393f to 852f, 800f to 1280f, 673f to 841f).flatMap { (a, b) -> listOf(0f, 60f).map { RoomGeo(a, b, 32f, 24f, 0f, 0f, 300f, 88f, it) } }
    private val aspects = listOf(9f / 16f, 0.75f, 1f)

    /** The even ground beside the video, and the video itself under the controls: also in the moment after a cut, the new frame under the old one's surface. */
    @Test fun nothingUnderTheEdgeIsEverTooBright() {
        val even = CoverTail.CANVAS_LIGHTEST.luminance() + 0.001f; val seen = CoverTail.SEEN_LIGHTEST.luminance() + 0.001f
        for (a in frames) for (b in frames) for (f in run(start(a), listOf(b, b))) {
            assertTrue(f.field.luminance() <= even)
            val s = surface(f)
            for (i in s.over * s.w until s.px.size) {
                val p = s.px[i]
                assertTrue(Color(p).compositeOver(Color.White).luminance() <= seen) // whatever the video has there by now
                assertTrue(Color(p or 0xFF000000.toInt()).luminance() <= CoverTail.CANVAS_LIGHTEST.luminance() * 1.6f)
            }
        }
        for (light in listOf(CoverTail.CANVAS_LIGHTEST, CoverTail.SEEN_LIGHTEST)) assertTrue(EntryLook.inkContrast(light, NpLook.inks(Dark2, light)) >= 4.5f)
    }

    /** Full width: the whole video from the top, side to side; one that would end above the frame's edge fills the frame instead. Elsewhere its middle, as ever. */
    @Test fun whereTheVideoLies() {
        for (g in rooms) for (a in aspects) {
            val s = CanvasShape.of(g, a); val seam = g.cover.bottom
            val v = CanvasShape.place(g.w, g.h, seam, a, 0f)
            assertTrue(s.foot && g.foot)
            assertEquals(a, v.width / v.height, 0.001f); assertEquals(0f, v.top, 0f); assertEquals(g.w / 2, v.center.x, 0.01f)
            assertTrue(v.width >= g.w - 0.01f && v.bottom >= seam - 0.01f) // no empty strip beside it or over the edge
            assertTrue(abs(v.width - g.w) < 0.01f || abs(v.bottom - seam) < 0.01f) // and no larger than it has to be
            assertEquals(v.bottom, seam + s.below * g.w, 0.1f); assertEquals(v.width, s.across * g.w, 0.1f)
            assertTrue(seam + s.len * g.w >= g.h + Room2.DROP - 0.1f) // the surface reaches the screen's end, a page opening over it too
            // the full screen: filled from the video's middle, and there from here without a jump
            val full = CanvasShape.place(g.w, g.h, seam, a, 1f)
            assertEquals(g.w / 2, full.center.x, 0.01f); assertEquals(g.h / 2, full.center.y, 0.01f); assertTrue(full.width >= g.w - 0.01f && full.height >= g.h - 0.01f)
            val way = (0..60).map { CanvasShape.place(g.w, g.h, seam, a, it / 60f) }
            assertTrue(way.all { it.left <= 0.01f && it.right >= g.w - 0.01f && it.bottom >= seam - 0.01f && abs(it.width / it.height - a) < 0.001f })
            assertTrue(way.zipWithNext().all { (p, q) -> abs(q.bottom - p.bottom) < g.h / 30 && q.top <= p.top + 0.01f })
        }
        val phone = CanvasShape.of(rooms[2], 9f / 16f) // the test phone
        assertTrue("$phone", phone.below > 0.15f && phone.across == 1f && phone.w == 32 && phone.h == 56)
        for (g in listOf(RoomGeo(480f, 1067f, 32f, 24f, 0f, 0f, 300f, 88f, 0f, edge = true), RoomGeo(480f, 1067f, 32f, 24f, 0f, 0f, 300f, 88f, 0f, square = true), RoomGeo(1067f, 480f, 0f, 0f, 0f, 0f, 300f, 88f, 0f)))
            assertEquals(CanvasShape(false, g.cover.width / g.cover.height), CanvasShape.of(g, 0.75f))
    }

    @Test fun theMiddleIsCutOutWhole() {
        val px = IntArray(8 * 10) { it }
        assertTrue(px === CanvasShape.middle(px, 8, 10, 8, 10))
        assertEquals(listOf(2 * 8 + 0, 2 * 8 + 7), CanvasShape.middle(px, 8, 10, 8, 6).let { listOf(it.first(), it[7]) })
        assertEquals(listOf(2, 9 * 8 + 5), CanvasShape.middle(px, 8, 10, 4, 10).let { listOf(it.first(), it.last()) })
    }

    /** What is drawn, video and surface, from well above the frame's edge to the screen's end: no row parts from the next, neither at the edge nor where the video ends. */
    @Test fun noEdgeShows() {
        for (g in rooms) for (a in aspects) {
            val c = CanvasShape.of(g, a); val sh = Math.round(w / a)
            fun pic(at: (Int, Int) -> Int) = IntArray(w * sh) { at(it % w, it / w) or 0xFF000000.toInt() }
            for (px in listOf(pic { _, _ -> 0xF4F0E8 }, pic { _, _ -> 0xFFD800 }, pic { x, _ -> if (x < w / 2) 0xF0F0F0 else 0x102040 }, pic { _, y -> CoverTail.mix(0x2850A0, 0xF0E0D0, y / (sh - 1f)) and 0xFFFFFF })) {
                val s = CoverTail.through(px, w, sh, c.across, c.below, c.len); val field = start(IntArray(w * h) { px[it % px.size] }).field; val k = w / (s.w * c.across)
                for (x in listOf(s.w / 4, s.w / 2 + 6)) {
                    val shown = (s.over - 28 until s.rows).map { y ->
                        val row = sh - (c.below * s.w - (y - s.over) - 0.5f) * k // the video's, there
                        val under = if (row >= sh) field else Color(px[row.toInt().coerceIn(0, sh - 1) * w + ((x + 0.5f - s.w / 2f) * k + w / 2f).toInt().coerceIn(0, w - 1)])
                        Mesh.lab((if (y < 0) under else Color(s.px[y * s.w + x]).compositeOver(under)).toArgb())[0]
                    }
                    assertTrue("${g.w}x${g.h} $a: ${shown.zipWithNext { p, q -> abs(q - p) }.max()}", shown.zipWithNext().all { (p, q) -> abs(q - p) < 0.05f })
                }
                // past the video's end nothing shows through; before it, where there is room, it does
                for (y in s.over until s.rows) if ((y - s.over) / s.w.toFloat() >= c.below) assertTrue(s.px[y * s.w + 9] ushr 24 >= 253)
                if (c.below > 0.2f) assertTrue(s.px[(s.over + 3) * s.w + 9] ushr 24 < 235)
            }
        }
    }

    /** More of the Canvas shows: shapes in the video are still there behind the controls, dark ones hardly dimmed further than they are. */
    @Test fun theVideoIsSeenUnderTheControls() {
        val s = surface(start(frame { x, _ -> if (x / 8 % 2 == 0) 0x909090 else 0x303030 })); val y = s.over + 12
        fun lum(x: Int) = Color(s.px[y * s.w + x]).compositeOver(if (x * w / s.w / 8 % 2 == 0) Color(0xFF909090) else Color(0xFF303030)).luminance()
        val rows = (0 until s.w).map(::lum)
        assertTrue("${rows.max()} ${rows.min()}", (rows.max() + 0.05f) / (rows.min() + 0.05f) > 1.15f)
    }

    /** Every ink is judged on one ground, as light as it can get, so none changes while it drifts: they read there and on black. */
    @Test fun theInksHoldOnAllOfIt() {
        for (light in listOf(CoverTail.CANVAS_LIGHTEST, CoverTail.SEEN_LIGHTEST)) { val c = NpLook.inks(Dark2, light)
        for (px in listOf(blue, red, walk(0xE8D020, 0x2040C0, 0.4f), walk(0x20A060, 0xF04090, 0.4f), flat(0x909090))) for (key in NpLook.INKS.map { it.first }) {
            val hues = canvasHues(px, w, h)
            val inks = NpLook.sung(key, hues) ?: listOf(c.text)
            for (on in listOf(light, Color.Black)) {
                for (ink in inks.map { NpLook.reads(it, light) } + c.text) assertTrue(contrast(Accent2.softer(ink).compositeOver(on), on) >= 4.5f)
                val t = NpStyleLook.thick(inks, light, c, Color.Black); val rest = t.rest.compositeOver(on)
                for (i in listOf(t.onRest.first, t.onRest.second)) assertTrue(contrast(i.compositeOver(rest), rest) >= 4.5f)
                for (p in t.played) { val fill = p.compositeOver(rest); for (i in listOf(t.onPlayed.first, t.onPlayed.second)) assertTrue("$key $on ${contrast(i.compositeOver(fill), fill)}", contrast(i.compositeOver(fill), fill) >= 4.5f) }
            }
        } }
    }

    /** Neither what the ground is made from nor how it is drawn knows which background is set. */
    @Test fun theSameGroundWhateverIsSet() {
        val made = File("src/main/java/com/wetune/ui2/np/CanvasStill.kt").readText() + File("src/main/java/com/wetune/ui2/kit/CoverTail.kt").readText().substringAfter("fun through(").substringBefore("fun calm(")
        assertFalse(Regex("npBackground|NpLook|neutral").containsMatchIn(made))
        val drawn = File("src/main/java/com/wetune/ui2/np/NowPlayingRoom2.kt").readLines().filter { "live.field()?.let { drawRect(" in it }
        assertEquals(1, drawn.size)
        assertTrue(drawn.none { "neutral" in it || "bg" in it })
    }

    @Test fun whatIsDrawnIsBetweenTheTwo() {
        fun foot(c: Color) = FootArt(none, none, Color.Black, "", field = c)
        assertNull(CanvasFoot(null).field())
        assertEquals(Color.Red, CanvasFoot(foot(Color.Red)).field())
    }

    @Test fun aGreyVideoStaysNeutral() {
        val grey = walk(0x9A9A9A, 0x101010, 0.5f)
        assertNull(Accent2.ofTint(start(grey).field.toArgb(), true))
        assertTrue(canvasHues(grey, w, h).own.isEmpty())
    }

    @Test fun theLowerPartDecides() {
        val px = frame { _, y -> if (y < h / 3) 0xD02020 else 0x206040 }
        assertEquals(Accent2.hue(0x206040), Accent2.hue(canvasTone(px, w, h)), 8f)
    }

    @Test fun withNoFrameTheCoverStays() {
        assertNull(canvasFrame(CanvasStill.W, 1f)) // no video to read
        assertNull(CanvasStill.of("a song never seen")) // the room then wears its cover's
        assertTrue(CanvasFlow.dark(flat(0x050505))) // a video fading in from black says nothing yet
        assertFalse(CanvasFlow.blank(walk(0x202030, 0, 0f)))
    }

    @Test fun onlyTheLastSongsAreKept() {
        val still = CanvasStill.Still(none, canvasHues(blue, w, h), CanvasGround(start(blue), FootArt(none, none, Color.Black, "")), null)
        for (i in 0 until CanvasStill.MOST) CanvasStill.put("s$i", still)
        CanvasStill.put("s0", still) // seen again
        CanvasStill.put("new", still)
        assertNull(CanvasStill.of("s1")); assertNotNull(CanvasStill.of("s0")); assertNotNull(CanvasStill.of("new"))
    }
    private val none = java.lang.reflect.Proxy.newProxyInstance(javaClass.classLoader, arrayOf(ImageBitmap::class.java)) { _, _, _ -> null } as ImageBitmap
}
