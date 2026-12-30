package com.wetune

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import com.wetune.ui.contrast
import com.wetune.ui2.Accent2
import com.wetune.ui2.Dark2
import com.wetune.ui2.dayShade
import com.wetune.ui2.kit.HazeMath
import com.wetune.ui2.kit.Mesh
import com.wetune.ui2.kit.NpBackdropStyle
import com.wetune.ui2.kit.SheetFill
import com.wetune.ui2.kit.lighter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2026-12-30, the user: nothing in a cover's colour is brighter than its page may be: the cover itself, blurred, as a ground (Moments, the shared pictures, the widget), and the sheets. */
class GroundLimitTest {
    private val colours = (0 until 360 step 15).flatMap { h -> listOf(0.1f, 0.5f, 1f).flatMap { s -> listOf(0.05f, 0.2f, 0.5f, 0.7f, 0.9f).map { l -> Color.hsl(h.toFloat(), s, l).toArgb() } } } + listOf(0xFFFFFFFF, 0xFF808080, 0xFF000000).map { it.toInt() }
    private fun field(argb: Int) = Accent2.field(argb, dark = true, reads = 11f)
    private fun moment(px: Int, field: Color) = field.copy(alpha = 0.45f).compositeOver(Color(Accent2.held(px)))
    private fun l(c: Color) = Mesh.lab(c.toArgb())[0]

    @Test fun aBlurredCoverIsHeldUnderThePagesLimit() {
        for (c in colours) assertTrue("%08X %.3f".format(c, l(Color(Accent2.held(c)))), !Accent2.tooBright(Color(Accent2.held(c))))
        for (f in colours) for (c in colours) { val on = moment(c, field(f)); assertTrue("%08X on %08X".format(c, f), l(on) <= 0.444f && contrast(Color.White, on) >= 4.5f) }
    }

    @Test fun itsDarkPartsAreLeftAndItsShapesStay() {
        for (c in listOf(0xFF000000, 0xFF101A24, 0xFF161618).map { it.toInt() }) assertEquals(c, Accent2.held(c))
        val greys = (0..255).map { l(Color(Accent2.held(Color(it, it, it).toArgb()))) }
        assertTrue(greys.zipWithNext().all { (a, b) -> b >= a - 0.002f }) // what is lighter stays lighter
        assertTrue(greys[255] - greys[90] > 0.02f && greys[90] - greys[30] > 0.08f)
    }

    @Test fun theSharedDayPictureToo() {
        assertEquals(0.5f, dayShade(intArrayOf(0xFF093050.toInt(), 0xFF202024.toInt())), 0f)
        for (c in colours) { val a = dayShade(intArrayOf(c)); assertTrue("%08X".format(c), !Accent2.tooBright(Color(0xFF0A0A0B).copy(alpha = a).compositeOver(Color(HazeMath.saturate(c, NpBackdropStyle.SATURATION))))) }
    }

    @Test fun andTheDarkWidget() { for (c in colours) assertTrue("%08X".format(c), !Accent2.tooBright(WidgetArt.veiled(Color(c), WidgetArt.veil(intArrayOf(c), true), true))) }

    @Test fun aSheetIsNotBrighterThanItsPageMayBe() {
        for (c in colours) {
            val page = Accent2.field(c, true); val (_, a, b) = Mesh.lab(page.toArgb()); val grey = kotlin.math.hypot(a, b) < 0.008f
            val bright = Accent2.field(Mesh.lch(0.85f, if (grey) 0f else 0.12f, kotlin.math.atan2(b, a)), true) // the brightest page of its hue
            assertTrue("%08X".format(c), Mesh.lab(SheetFill.of(page, true).copy(alpha = 1f).toArgb())[0] <= Mesh.lab(bright.toArgb())[0] + 0.004f)
        }
    }

    /** The dock and the mini player are a step deeper than any bright cover's page, a white one's too (there it was .027). */
    @Test fun theDockStandsOutFromThePage() {
        for (c in colours) {
            val page = Accent2.field(c, true); if (page.toArgb() == c) continue // a dark or dim cover: as it always was
            val step = l(page) - l(com.wetune.ui2.frostTint(Dark2, page, 0f).compositeOver(page))
            assertTrue("%08X %.4f".format(c, step), step in 0.03f..0.07f) // as much as a card at least
        }
    }

    /** The cards and buttons on it stay lighter, clearly, pressed ones again. */
    @Test fun cardsStillStandOutFromTheirPage() {
        for (c in colours) {
            val page = Accent2.field(c, true); if (page.luminance() < 0.02f) continue
            val card = lighter(Dark2, page).compositeOver(page); val down = lighter(Dark2, page, pressed = true).compositeOver(page)
            assertTrue("%08X".format(c), l(card) - l(page) in 0.03f..0.12f && l(down) - l(card) > 0.02f)
        }
    }
}
