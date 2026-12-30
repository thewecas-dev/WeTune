package com.wetune

import androidx.compose.ui.graphics.toArgb
import com.wetune.ui.CoverTone
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import com.wetune.ui.contrast
import com.wetune.ui2.Accent2
import com.wetune.ui2.BarGeometry
import com.wetune.ui2.Dark2
import com.wetune.ui2.moments.MomentsGeo
import com.wetune.ui2.np.NpControls
import com.wetune.ui2.np.NpControls.Style
import com.wetune.ui2.np.NpLook
import com.wetune.ui2.np.NpStyleLook
import com.wetune.ui2.np.RoomGeo
import com.wetune.ui2.np.ToolFit
import org.junit.Assert.*
import org.junit.Test

/** Narrow screens (2026-12-17, the user: cut titles, a hidden total time, half labels). Widths are the screen's; rows get 32 less. */
class Ui2NarrowTest {
    private val screens = listOf(320f, 360f, 393f, 412f, 480f, 501f)
    private val fonts = listOf(0.9f, 1f, 1.3f)
    private val times = listOf("2:41 / 2:41", "12:41 / 12:41", "74:05 / 74:05", "134:05 / 134:05", "1:14:05 / 1:14:05", "2:14:05 / 2:14:05")
    private fun each(f: (String, Float, Float) -> Unit) = screens.forEach { s -> fonts.forEach { k -> f("$s dp × $k", s - 32f, k) } }
    @Test fun wideKeepsItsPillsEqualAndItsNamesWhole() {
        for (w in listOf(254f, 262f, 288f, 328f, 361f, 379f, 448f, 469f)) for (k in listOf(0.9f, 1f, 1.15f, 1.3f, 1.5f, 2f)) {
            val f = NpControls.dockFit(Style.Wide, w, k)
            val cells = (0..2).map { NpControls.rest(Style.Wide, w, it, font = k) }
            assertTrue("$w $k", cells.all { it.w == cells[0].w && it.w >= 48f && it.h >= 48f } && cells[2].x + cells[2].w <= w + 0.01f)
            assertTrue("$w $k", (1..2).all { cells[it].x - cells[it - 1].x - cells[it - 1].w >= 7.99f })
            if (f.labels) assertTrue("$w $k", f.icon + f.space + 41f * k * f.sp / 13f + 16f <= cells[0].w) // "Queue" at 13 sp is 41 wide
            assertTrue("$w $k Play", w - 2 * NpControls.wideSide(w) - 2 * NpControls.GAP >= NpControls.wideSide(w) * 1.5f)
        }
        assertTrue(NpControls.dockFit(Style.Wide, 328f, 1.3f).let { it.labels && it.sp == 13f }) // a 360 dp phone with large text: full-size names
        assertFalse(NpControls.dockFit(Style.Wide, 254f, 2f).labels)
    }

    private fun text(k: Float, bar: Boolean = true) = if (bar) NpStyleLook.seekText(20f * k) else NpStyleLook.seekText(20f * k, 14f * k) // the time over the bar, or (Thick) over Up next

    @Test fun bothTimesAlwaysFit() = each { at, w, k ->
        for (st in listOf(Style.Capsule, Style.Split)) for (bar in listOf(true, false)) for (t in times) {
            val f = NpControls.seekFit(st, w, k, text(k, bar), t, bar)
            val longest = NpControls.timeText(t, f).lines().maxBy { it.length }
            assertTrue("$at $st $t", NpControls.timeW(longest, f.sp, k) <= NpControls.timeRoom(st, w, f))
            assertTrue("$at $st targets", f.side >= 48f && f.play >= 48f)
            assertTrue("$at $st two lines fit the row", !f.stacked || 2 * NpControls.STACK_LH * k + (if (bar) 24f else 16f) <= f.row + 0.01f)
            assertTrue("$at $st Play stays in the pill", st == Style.Split || f.play + 2 * NpControls.PLAY_INSET <= f.row)
        }
    }

    /** Skipping songs never moves the buttons: the sizes depend on the width and the font only. */
    @Test fun sizesHoldAcrossSongs() = each { at, w, k ->
        for (st in listOf(Style.Capsule, Style.Split)) for (bar in listOf(true, false))
            assertEquals("$at $st", 1, times.map { NpControls.seekFit(st, w, k, text(k, bar), it, bar).copy(sp = 0f, stacked = false, row = 0f) }.distinct().size)
    }

    @Test fun titleGetsMostOfItsRow() = each { at, w, _ ->
        for (st in Style.entries) {
            val f = NpControls.titleFit(st, w)
            assertTrue("$at $st", NpControls.titleRoom(st, w, f) >= 0.6f * w)
            assertTrue("$at $st", f.cell >= if (st == Style.Capsule) 44f else 48f) // Capsule's circles are touched 48 wide
            assertEquals("$at $st: the badge leaves a narrow title's line", w < BarGeometry.WIDE, f.badgeBelow)
        }
    }

    @Test fun dockLabelsAreWholeOrGone() = each { at, w, k ->
        for (st in listOf(Style.Capsule, Style.Split)) {
            val cells = (0..2).map { NpControls.rest(st, w, it, font = k) }
            if (NpControls.dockFit(st, w, k).labels) assertTrue("$at $st", cells[0].w >= 24f + 8f + 41f * k)
            assertTrue("$at $st targets", cells.all { it.w >= 48f && it.h >= 48f })
            for (i in 0..1) assertTrue("$at $st overlap", cells[i].x + cells[i].w <= cells[i + 1].x)
            assertTrue("$at $st inside", cells[2].x + cells[2].w <= w + 0.01f)
            if (st == Style.Split) assertTrue("$at", cells[0].x >= NpControls.splitEnds(w, 0, font = k).w && cells[2].x + cells[2].w <= NpControls.splitEnds(w, 1, font = k).x)
        }
    }

    @Test fun miniPlayerTitleReads() = each { at, w, k ->
        val need = BarGeometry.TITLE * k
        val one = BarGeometry.oneRow(w, k)
        assertTrue("$at compact", BarGeometry.titleRoom(BarGeometry.at(w, 0f, compact = one).mini.w, w) >= need)
        assertTrue("$at scrolled", BarGeometry.titleRoom(BarGeometry.at(w, if (BarGeometry.merges(w, k)) 1f else 0f).mini.w, w) >= need)
        assertTrue("$at full screen", BarGeometry.titleRoom(NpControls.fullMini(w).w, w) >= need)
        assertTrue("$at open bar", BarGeometry.titleRoom(NpControls.openBar(w, k).mini.w, w) >= need)
        val g = BarGeometry.at(w, 0f, compact = one)
        assertTrue("$at", g.mini.y + g.mini.h <= BarGeometry.height(one, song = true) && g.search.y + g.search.h <= BarGeometry.height(one, song = true))
    }

    /** Thick: the words read on both parts, for plain and cover inks on every ground the room can have; always light on the unplayed one (2026-12-17, the user). */
    @Test fun thickFillReads() {
        val steps = listOf(0, 64, 128, 192, 255)
        val room = steps.flatMap { r -> steps.flatMap { g -> steps.map { b -> Accent2.field((0xFF shl 24) or (r shl 16) or (g shl 8) or b, dark = true) } } } + Color.Black + Dark2.bg
        for (ground in room) for (ink in listOf(listOf(Dark2.text)) + (0 until 360 step 30).flatMap { h -> NpLook.INKS.mapNotNull { (k, _) -> NpLook.sung(k, CoverTone.Hues(listOf(Color.hsl(h.toFloat(), 0.7f, 0.5f)))) } }) {
            val t = NpStyleLook.thick(ink, ground, Dark2)
            val off = t.rest.compositeOver(ground)
            for (on in t.played.map { it.compositeOver(off) }) {
            for ((part, inks) in listOf(on to t.onPlayed, off to t.onRest)) for (i in listOf(inks.first, inks.second))
                assertTrue("$ink on $ground", contrast(i.compositeOver(part), part) >= 4.5f)
            assertTrue("$ink on $ground apart", contrast(on, off) >= 1.6f)
            assertTrue("$ink on $ground: the white Play shows, with no ring", contrast(Color.White, on) >= 1.9f)
            }
            assertTrue("$ink on $ground light", t.onRest.first.luminance() > 0.7f && t.onRest.second.luminance() > 0.7f)
        }
        assertEquals(Color.White, NpStyleLook.thick(listOf(Dark2.text), Color.White, Dark2).onRest.first) // even where the estimate is wrong
        // light on the dark part, dark on a bright one
        val t = NpStyleLook.thick(listOf(Dark2.text), Color(0xFF2A211E), Dark2)
        assertEquals(com.wetune.ui2.np.B3.FILL, t.rest)
        assertEquals(Dark2.text, t.onRest.first); assertEquals(Dark2.text2, t.onRest.second); assertEquals(Dark2.bg, t.onPlayed.first)
    }

    /** Capsule's song lies right of its white Play, whatever the width and the time's length: 0:00 clear of the button, the end at the pill's, a drag across it the whole song. */
    @Test fun capsuleSeeksRightOfPlay() = each { at, w, k ->
        for (t in times) for (bar in listOf(true, false)) {
            val f = NpControls.seekFit(Style.Capsule, w, k, text(k, bar), t, bar)
            val pill = w - 2 * f.side - 2 * f.gap
            val x0 = NpControls.seekX(0f, pill, f.row, play = true)
            assertTrue(at, x0 >= NpControls.PLAY_INSET + f.play + NpControls.PLAY_INSET - 0.01f)
            assertEquals(at, pill, NpControls.seekX(1f, pill, f.row, play = true), 0.01f)
            assertEquals(at, 1f, NpControls.scrub(0f, pill - x0, pill - x0), 0.001f)
            assertEquals(at, 0f, NpControls.seekX(0f, pill, f.row, play = false), 0f) // Split: from its own left end
        }
    }

    /** Thick's best part line: under the words, never touching them, its round ends inside the pill's; seen on the played part whatever its colour. */
    @Test fun bestPartLineStaysUnderTheWords() = each { at, w, k ->
        for (st in listOf(Style.Capsule, Style.Split)) for (t in times) {
            val f = NpControls.seekFit(st, w, k, text(k, false), t, false)
            val words = if (f.stacked) 2 * NpControls.STACK_LH * k else 34f * k
            val up = NpControls.markUp(f.row, words)
            assertTrue("$at $st $t", up - 1.5f >= 1.5f && up + 1.5f <= (f.row - words) / 2)
            val r = f.row / 2; val cap = NpControls.markEnd(f.row, up, 3f) + 1.5f // its end's round middle
            assertTrue("$at $st", cap in 0f..r && kotlin.math.hypot(r - cap, r - up) + 1.5f <= r - 2.9f || cap == r)
        }
    }

    /** The best part: darker than the bar in every colour it can have, and told apart from it, the track (buffered or not) and what's behind; Thick's pill the same, on both its parts. */
    @Test fun bestPartIsDarkerThanTheBarAndShows() {
        fun lab(c: Color) = com.wetune.ui2.kit.Mesh.lab(c.toArgb())
        fun far(a: Color, b: Color) = lab(a).zip(lab(b)).sumOf { (x, y) -> ((x - y) * (x - y)).toDouble() }.let(Math::sqrt)
        val covers = (0 until 360 step 15).map { it.toFloat() }.flatMap { h -> val own = Color.hsl(h, 0.7f, 0.5f)
            listOf(CoverTone.Hues(listOf(own)), CoverTone.Hues(listOf(own), Color.hsl((h + 60f) % 360f, 0.8f, 0.5f))) } + CoverTone.Hues(emptyList())
        for (ground in listOf(Color.Black, Dark2.bg, Color(0xFF2A0F08), Color(0xFF3B391F), Color(0xFF28304B), Color(0xFF444444), Color(0xFF505050), Color(0xFF5F6F95))) for (hues in covers) for ((key, _) in NpLook.INKS) {
            val at = "$key of ${hues.own} on $ground"
            val inks = NpLook.sung(key, hues) ?: listOf(Dark2.text)
            val near = NpStyleLook.lineNear(inks, ground, Dark2.text)
            val line = NpStyleLook.best(hues, key, near)
            for (bar in inks) assertTrue("$at: darker than the line", lab(line)[0] <= lab(bar)[0] - 0.13f)
            for (n in near) assertTrue("$at: seen on $n, ${far(line, n)}", far(line, n) >= 0.08)
            val t = NpStyleLook.thick(inks, ground, Dark2)
            val rest = t.rest.compositeOver(ground); val pill = t.played.map { it.compositeOver(rest) }
            val on = NpStyleLook.best(hues, key, pill)
            val off = NpStyleLook.best(hues, key, listOf(rest) + pill, t.played.first().alpha).compositeOver(rest)
            for (p in pill) assertTrue("$at: darker than the pill, ${lab(p)[0]} ${lab(on)[0]} ${lab(off)[0]}", lab(on)[0] <= lab(p)[0] - 0.13f && lab(off)[0] < lab(p)[0] - 0.02f)
            assertTrue("$at: seen on the pill's rest, ${far(off, rest)}", far(off, rest) >= 0.08)
            // the bar's own hue; a white bar's or a grey cover's is grey
            if (key == "white" || hues.own.isEmpty()) assertTrue(at, Accent2.greyish(line.toArgb())) else assertTrue(at, Accent2.apart(line.toArgb(), inks.first().toArgb()) < 25f)
        }
    }

    /** The pill's ground is the background as drawn there: white reads on it for every cover colour, bright ones too. */
    @Test fun pillGroundIsWhatIsDrawn() {
        val stub = java.lang.reflect.Proxy.newProxyInstance(javaClass.classLoader, arrayOf(androidx.compose.ui.graphics.ImageBitmap::class.java)) { _, _, _ -> null } as androidx.compose.ui.graphics.ImageBitmap
        val steps = listOf(0, 64, 128, 192, 255)
        for (r in steps) for (g in steps) for (b in steps) {
            val px = IntArray(64) { (0xFF shl 24) or (r shl 16) or (g shl 8) or b }
            val page = Accent2.field(CoverTone.foot(px, 8, 8), dark = true)
            val h = com.wetune.ui2.kit.Haze(stub, Color(px[0]), com.wetune.ui2.kit.Mesh.palette(px, 8, 8), field = page)
            for (bg in NpLook.Background.entries) assertTrue("$r $g $b $bg", contrast(Color.White, NpStyleLook.pillGround(bg, h, Dark2.bg)) >= 4.5f)
            for (bg in NpLook.Background.entries) { // the words and a coloured title on it
                val on = NpStyleLook.pillGround(bg, h, Dark2.bg); val c = NpLook.inks(Dark2, on)
                assertTrue("$r $g $b $bg", contrast(c.text2.compositeOver(on), on) >= 4.5f)
                for (ink in listOf(0xFFF7A3A5, 0xFFE0B771, 0xFF87C4FB, 0xFFCAC072).map { Color(it) }) assertTrue("$r $g $b $bg", contrast(NpLook.reads(ink, on), on) >= 4.5f)
            }
            for (bg in listOf(NpLook.Background.Colour, NpLook.Background.Gradient)) assertEquals(page, NpStyleLook.pillGround(bg, h, Dark2.bg)) // the album page's colour, exactly
            assertEquals(Color.Black, NpStyleLook.pillGround(NpLook.Background.Black, h, Dark2.bg))
        }
    }

    /** The lists stop above the open bar, one row or two. */
    @Test fun roomFollowsItsBar() = each { at, w, k ->
        val g = RoomGeo(w + 32f, 800f, 24f, 24f, 0f, 0f, 225f, RoomGeo.DOCK, 0f, font = k)
        val b = NpControls.openBar(w, k)
        assertEquals(at, b.twoRow, g.twoRow)
        assertEquals(at, g.bottomEdge - b.h, g.slimTop, 0.01f)
        assertTrue("$at", b.lyrics.x >= 0f && b.queue.x + b.queue.w <= w + 0.01f)
    }

    @Test fun toolsFitOrGoIconOnly() = each { at, w, k ->
        for (ls in listOf(listOf(46f, 41f, 62f, 60f), listOf(81f, 41f, 62f, 60f), listOf(47f, 72f, 53f))) {
            val l = ls.map { it * k }
            assertTrue("$at $ls", ToolFit.width(ToolFit.of(w, l), l) <= w)
            // beside the top-right button: clear of it, whatever the width
            val used = ToolFit.width(ToolFit.of(w - 36f, l), l)
            assertTrue("$at $ls corner", (w - ToolFit.end(w, used, 36f) + used) / 2 <= w - 36f + 0.01f)
        }
    }

    @Test fun momentTitleReads() = screens.forEach { s ->
        val room = MomentsGeo.cardW(s) - 2 * MomentsGeo.PAD - MomentsGeo.THUMB - 2 * MomentsGeo.ROW - 2 * MomentsGeo.GAP
        assertTrue("$s: $room", room >= if (s < 360f) 72f else 96f)
        assertTrue("$s: the next one peeks", s - MomentsGeo.START - MomentsGeo.cardW(s) - MomentsGeo.GAP >= 24f)
    }

    /** 360 × 640 with a 3-button bar, the tallest controls: nothing sits over anything, the Square cover gives way. */
    @Test fun shortScreenKeepsEverythingApart() {
        for (panel in listOf(225f, 302f, 319f)) for (extras in listOf(0f, 52f)) {
            val g = RoomGeo(360f, 640f, 24f, 48f, 0f, 0f, panel, RoomGeo.DOCK, extras, square = true)
            assertTrue("$panel $extras", g.cover.bottom <= g.textTop)
            assertTrue("$panel $extras", g.cover.top >= 24f && g.cover.height >= 96f)
            assertTrue("$panel $extras", g.textTop > 24f + 72f) // under the grabber and "Playing from"
        }
    }

    /** At 480 dp and wider every size is the one it always was, whatever the font. */
    @Test fun wideIsUntouched() = listOf(448f, 469f).forEach { w -> listOf(0.9f, 1f, 1.3f, 2f).forEach { k ->
        for (t in times) {
            val text = text(k)
            assertEquals(NpControls.SeekFit(56f, 12f, 56f, 12f, 24f, NpControls.row(Style.Capsule, text), 15f), NpControls.seekFit(Style.Capsule, w, k, text, t))
            val row = NpControls.row(Style.Split, text)
            assertEquals(NpControls.SeekFit(row, 12f, 64f, 24f, 24f, row, 15f), NpControls.seekFit(Style.Split, w, k, text, t))
        }
        for (t in times) { // Thick
            val text = text(k, false)
            assertEquals(NpControls.SeekFit(56f, 12f, 56f, 12f, 12f, NpControls.row(Style.Capsule, text), 15f), NpControls.seekFit(Style.Capsule, w, k, text, t, false))
            val row = NpControls.row(Style.Split, text)
            assertEquals(NpControls.SeekFit(row, 12f, 64f, 12f, 12f, row, 20f), NpControls.seekFit(Style.Split, w, k, text, t, false))
        }
        assertEquals(NpControls.TitleFit(48f, 16f, true, false), NpControls.titleFit(Style.Centred, w))
        assertEquals(NpControls.titleFit(Style.Centred, w), NpControls.titleFit(Style.Wide, w))
        for (st in listOf(Style.Capsule, Style.Split)) {
            assertEquals(NpControls.TitleFit(if (st == Style.Capsule) 44f else 56f, 12f, false, false), NpControls.titleFit(st, w))
            assertEquals(NpControls.DockFit(56f, 12f, true), NpControls.dockFit(st, w, k))
        }
        assertTrue(BarGeometry.oneRow(w, k) && BarGeometry.merges(w, k))
        assertEquals(12f, BarGeometry.miniGap(w), 0f)
        assertFalse(NpControls.openBar(w, k).twoRow)
        assertEquals((w + 32f) * 0.7f, MomentsGeo.cardW(w + 32f), 0.01f)
    } }

    /** Look's pickers: a tile in full view stays, a cut one goes to the middle. */
    @Test fun aCutPickerTileComesToTheMiddle() {
        val nudge = com.wetune.ui2.PickRow::nudge
        assertEquals(0, nudge(0, 200, 469)); assertEquals(0, nudge(269, 200, 469))
        assertEquals(424 + 100 - 234, nudge(424, 200, 469)) // cut on the right: on
        assertEquals(-50 + 100 - 234, nudge(-50, 200, 469)) // cut on the left: back
    }
}
