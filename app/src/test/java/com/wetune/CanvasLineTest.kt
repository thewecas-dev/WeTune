package com.wetune

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import com.wetune.ui.contrast
import com.wetune.ui2.Dark2
import com.wetune.ui2.np.B3
import com.wetune.ui2.kit.CanvasFoot
import com.wetune.ui2.kit.CoverTail
import com.wetune.ui2.kit.EntryLook
import com.wetune.ui2.kit.FootArt
import com.wetune.ui2.np.CanvasFlow
import com.wetune.ui2.np.CanvasGround
import com.wetune.ui2.np.CanvasLine
import com.wetune.ui2.np.CanvasLines
import com.wetune.ui2.np.CanvasShape
import com.wetune.ui2.np.NpLook
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** A Canvas's ground from its second round on: played by the video's own position, nothing read. */
class CanvasLineTest {
    private val w = 32; private val h = 56; private val shape = CanvasShape(true, 9f / 16f, 1f, 0.4f, 0.9f)
    private val none = java.lang.reflect.Proxy.newProxyInstance(javaClass.classLoader, arrayOf(ImageBitmap::class.java)) { _, _, _ -> null } as ImageBitmap
    private val blue = flat(0x2850A0); private val red = flat(0xA02020)
    private fun flat(c: Int) = IntArray(w * h) { c or 0xFF000000.toInt() }
    private fun line(length: Long) = CanvasLine(length, w, h) { CanvasGround(it, FootArt(none, none, Color.Black, "", field = it.field)) }

    /** The room as it goes: [ms] of [video] played, a look every 10 ms, away in [away]. Returns when frames were read. */
    private fun play(l: CanvasLine, from: Long, ms: Long, away: LongRange = LongRange.EMPTY, video: (Long) -> IntArray): List<Long> = runBlocking {
        val read = mutableListOf<Long>()
        for (t in from until from + ms step 10) {
            if (t in away) continue
            val at = t % l.length
            l.fill(l.at(at).toInt(), CanvasLine.AHEAD + 2)
            if (l.ready(l.at(at), CanvasLine.AHEAD)) continue
            val i = l.slot(at) ?: continue
            if (l[i] == null) { l.note(i, video(at)); read += t }
        }
        read
    }
    private fun known(length: Long, video: (Long) -> IntArray) = line(length).also { play(it, 0, length, video = video); runBlocking { it.fill(0) } }
    /** How far the ground at [ms] has gone from [a]'s to [b]'s. */
    private fun share(l: CanvasLine, ms: Long, a: IntArray, b: IntArray): Float {
        val c = CanvasFoot(FootArt(none, none, Color.Black, "")).also { it.follow(l, l.at(ms)) }
        runBlocking(Now) { c.finish() }
        fun red(px: IntArray) = CanvasFlow.of(px, w, h).field.red
        return (c.field()!!.red - red(a)) / (red(b) - red(a))
    }
    /** A clock whose frames come at once, 10 ms apart. */
    private object Now : androidx.compose.runtime.MonotonicFrameClock {
        private var ns = 0L
        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R { ns += 10_000_000; return onFrame(ns) }
    }

    @Test fun theSecondRoundHasNoDelayAtAHardCut() {
        for (cut in listOf(4_000L, 4_130L, 4_240L)) {
            val l = known(10_000) { if (it < cut) blue else red }
            assertTrue("$cut", share(l, cut - 550, blue, red) < 0.02f && share(l, cut + 550, blue, red) > 0.98f)
            val half = (cut - 550..cut + 550 step 10).first { share(l, it, blue, red) >= 0.5f }
            assertTrue("$cut half way at $half", abs(half - cut) < 200) // with the picture: half a moment, and what the colours between the two bend it by
            val all = (cut - 600..cut + 600 step 16).map { share(l, it, blue, red) }
            assertTrue("${all.zipWithNext { a, b -> b - a }.max()}", all.zipWithNext().all { (a, b) -> b - a in -0.01f..0.07f }) // and softly
            assertEquals(500f, 16f * all.count { it in 0.1f..0.9f }, 120f)
        }
    }

    @Test fun nothingIsReadOnceItIsKnown() {
        val l = line(10_000); val video = { t: Long -> if (t < 4_000) blue else red }
        val first = play(l, 0, 10_000, video = video)
        assertEquals(40, first.size); assertTrue(l.whole)
        assertTrue(first.zipWithNext().all { (a, b) -> b - a >= 240 })
        assertEquals(emptyList<Long>(), play(l, 10_000, 30_000, video = video))
        l.rest() // another song in between: the same frames, the grounds made again
        assertFalse(l.ready(0f)); assertEquals(emptyList<Long>(), play(l, 0, 20_000, video = video)); assertTrue(l.ready(0f))
    }

    @Test fun onlyTheGapsAreFilled() {
        val l = line(10_000); val video = { t: Long -> if (t < 4_000) blue else red }
        play(l, 0, 10_000, 3_000L..6_100L, video)
        assertFalse(l.whole); assertFalse(l.ready(l.at(4_500)))
        val then = play(l, 10_000, 10_000, video = video)
        assertTrue("$then", then.isNotEmpty() && then.all { it - 10_000 in 3_000..6_260 }); assertTrue(l.whole)
        assertEquals(emptyList<Long>(), play(l, 20_000, 20_000, video = video))
        // read late in its place, a frame would stand for the wrong time: it waits for the next round
        assertNull(l.slot(200)); assertEquals(0, l.slot(100)); assertEquals(1, l.slot(260))
        assertNull(l.slot(-20)) // the last round's last frame still shows
    }

    @Test fun theLoopPointIsSoftAndOnTime() {
        val l = known(9_870) { CoverTail.mix(0xFF2850A0.toInt(), 0xFFA02020.toInt(), it / 9_870f).let(::flat) }
        assertEquals(0.5f, share(l, 9_870 - 125, blue, red), 0.15f) // its last moment and its first one meet; the darker the ground (CANVAS_CALM), the coarser its 8-bit steps
        val all = (9_000L..10_800 step 16).map { share(l, it, blue, red) }
        assertTrue("${all.zipWithNext { a, b -> abs(b - a) }.max()}", all.zipWithNext().all { (a, b) -> abs(b - a) < 0.07f })
    }

    @Test fun aFlashIsNotHeardAndAStayingBlackIs() {
        for (odd in listOf(flat(0), flat(0xFFFFFF))) {
            val l = known(10_000) { if (it in 3_000..3_900) odd else blue }
            for (t in 0L until 10_000 step 50) assertEquals(CanvasFlow.of(blue, w, h).field.toArgb(), l.show(l.at(t)).maxBy { it.second }.first.field.toArgb())
            val round = known(10_000) { if (it < 500 || it >= 9_500) odd else blue } // over the loop's end too
            assertEquals(CanvasFlow.of(blue, w, h).field.toArgb(), round.show(0f)[0].first.field.toArgb())
        }
        val dark = known(10_000) { if (it in 3_000..6_000) flat(0) else blue }
        assertTrue(dark.show(dark.at(4_500))[0].first.field.luminance() < 0.001f)
        assertTrue(known(5_000) { flat(0) }.show(3f)[0].first.field.luminance() < 0.001f)
    }

    @Test fun aLongVideoIsThinned() {
        assertEquals(40, line(10_000).size); assertEquals(120, line(30_000).size)
        assertEquals(CanvasLine.MOST, line(90_000).size); assertEquals(1, line(90).size)
        assertTrue(CanvasLine.MOST * w * h * 4 <= 900_000) // bytes a song at most
        val l = known(90_000) { if (it < 45_000) blue else red }
        assertTrue(l.whole); assertTrue(share(l, 43_000, blue, red) < 0.02f && share(l, 47_000, blue, red) > 0.98f)
    }

    @Test fun eachVideoHasItsOwn() {
        assertNull(CanvasLines.of("a", 0, shape)); assertNull(CanvasLines.of(null, 9_000, shape))
        val a = CanvasLines.of("a", 9_000, shape)!!
        assertSame(a, CanvasLines.of("a", 9_000, shape))
        assertTrue(a !== CanvasLines.of("b", 9_000, shape))
        assertEquals(listOf(w, h), listOf(a.w, a.h)) // all of a 9:16 video
        assertTrue(a !== CanvasLines.of("a", 9_000, shape.copy(below = 0.5f))) // the lyric line came or went
        a.note(3, blue)
        for (i in 1..CanvasLines.MOST) CanvasLines.of("s$i", 9_000, shape)
        CanvasLines.of("s99", 9_000, shape)
        assertNull(CanvasLines.of("a", 9_000, shape)!![3]) // the oldest is let go
    }

    /** From one ground to another, in and out of the known part, wherever the video has got to: nothing jumps. */
    @Test fun goingOverToItNeverJumps() {
        val l = known(10_000) { if (it < 4_000) blue else red }
        val c = CanvasFoot(FootArt(none, none, Color.Black, "", field = Color.Black))
        fun same(what: () -> Unit) { val was = c.field()!!; what(); val now = c.field()!!; assertEquals(was.red, now.red, 0.005f); assertEquals(was.blue, now.blue, 0.005f) }
        same { c.follow(l, l.at(1_000)) }
        assertFalse(c.done); runBlocking(Now) { c.finish() }; assertTrue(c.done)
        same { c.follow(l, l.at(1_010)) }; assertTrue(c.done) // still there: goes straight on
        same { c.follow(l, l.at(7_000)) }; assertFalse(c.done) // the video ran on behind an open page
        runBlocking(Now) { c.finish() }
        assertEquals(CanvasFlow.of(red, w, h).field.red, c.field()!!.red, 0.01f)
    }

    /** Never lighter, calmer, and all that lies on it still reads and shows: whichever [CoverTail]'s CANVAS_CALM is, 0 to 0.4. */
    @Test fun theCalmGroundIsDarkerAndCarriesEverything() {
        fun spread(c: Color) = maxOf(c.red, c.green, c.blue) - minOf(c.red, c.green, c.blue)
        for (c in listOf(0xFFA02020, 0xFF2850A0, 0xFF206040, 0xFFFFD800, 0xFF402060).map { Color(it) }) {
            val calm = CoverTail.calm(c)
            assertTrue(calm.luminance() <= c.luminance() && spread(calm) < spread(c) * 0.9f && calm.luminance() <= CoverTail.CANVAS_LIGHTEST.luminance() + 0.001f)
        }
        assertTrue(com.wetune.ui2.kit.Mesh.lab(CoverTail.CANVAS_LIGHTEST.toArgb())[0] < 0.365f) // under the limit every page has
        assertEquals(Color.Black, CoverTail.calm(Color.Black))
        val light = CoverTail.CANVAS_LIGHTEST; val c = NpLook.inks(Dark2, light)
        assertTrue(EntryLook.inkContrast(light, c) >= 4.5f)
        for (on in listOf(light, CoverTail.calm(Color(0xFFA02020)), Color.Black)) {
            for (ink in listOf(c.text, c.text2)) assertTrue(contrast(ink.compositeOver(on), on) >= 4.5f)
            val button = B3.fill(false, light).compositeOver(on)
            assertTrue("${contrast(button, on)}", contrast(button, on) >= 1.1f && contrast(c.text.compositeOver(button), button) >= 4.5f)
        }
    }
}
