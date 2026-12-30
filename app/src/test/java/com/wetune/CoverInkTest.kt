package com.wetune

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import com.wetune.ui.CoverTone
import com.wetune.ui.contrast
import com.wetune.ui2.Accent2
import com.wetune.ui2.np.NpLook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The title and the sung line in the cover's colour: bright at every hue (2026-12-17, the user: "feels very dim"). */
class CoverInkTest {
    private val night = Color(0xFF790228) // the lightest ground measured behind a title

    @Test fun everyHueIsAsBrightAndReads() {
        for (h in 0 until 360 step 5) {
            val ink = Accent2.accent(h.toFloat(), dark = true)
            assertEquals("$h", Accent2.Role.Fill.l, lch(ink).first, 0.006f)
            assertTrue("$h still a colour", maxOf(ink.red, ink.green, ink.blue) - minOf(ink.red, ink.green, ink.blue) > 0.15f)
            val off = kotlin.math.abs(Accent2.hue(ink.toArgb()) - h).let { minOf(it, 360 - it) }
            assertTrue("$h keeps its hue, off $off", off < 25f)
        }
    }

    private fun hues(px: IntArray) = CoverTone.hues(px, CoverTone.foot(px, 24, 24))

    @Test fun greyCoversGiveThePlainInk() {
        assertEquals(CoverTone.Hues(emptyList()), hues(IntArray(576) { Color(0.2f + it / 900f, 0.2f + it / 900f, 0.2f + it / 900f).toArgb() }))
        assertTrue(Accent2.greyish(0xFF8A8C90.toInt()))
        for ((k, _) in NpLook.INKS) for (own in listOf(emptyList(), listOf(Color(0xFF8A8C90)))) assertNull(NpLook.sung(k, CoverTone.Hues(own)))
    }

    /** Mostly near-black and brown with red lettering: red leads, not their average. A hue that is only a detail is left out. */
    @Test fun theColourfulHueLeads() {
        val red = 0xFFD01818.toInt(); val teal = 0xFF107878.toInt(); val dark = 0xFF181410.toInt(); val green = 0xFF20C020.toInt()
        val px = IntArray(576) { when { it < 120 -> red; it < 200 -> teal; it < 206 -> green; else -> dark } }
        hues(px).let { h -> assertTrue("$h", h.own.size == 2 && Accent2.apart(h.own[0].toArgb(), red) < 3f && h.own[1] == Color(teal) && h.accent == Color(teal)) }
        // the Dominant choice wears the seek bar's hue, as a tint of its own
        val dominant = NpLook.sung("dominant", hues(px))!!.single()
        assertTrue(kotlin.math.abs(Accent2.hue(dominant.toArgb()) - Accent2.hue(red)).let { minOf(it, 360 - it) } < 25f)
    }

    /** A grey cover has no hue: its page tint, and with it the button and the mini player's line, stay neutral (hue 0 is red, not grey). */
    @Test fun greyCoversTintNothing() {
        for (dark in listOf(true, false)) for (grey in listOf(0xFF808080, 0xFF8A8C90, 0xFF0A0B0C).map { it.toInt() }) {
            val page = Accent2.pageOf(grey, dark)
            assertEquals(0f, lch(page).second, 0.002f)
            assertNull(Accent2.ofTint(page.toArgb(), dark)); assertNull(Accent2.button(page, dark))
        }
        assertEquals(Accent2.page(Accent2.hue(0xFFB23E34.toInt()), true), Accent2.pageOf(0xFFB23E34.toInt(), true))
    }

    /** The accent and the buttons read in both themes, whatever the hue. */
    @Test fun accentsAndButtonsReadInBothThemes() {
        for (c in listOf(com.wetune.ui2.Dark2, com.wetune.ui2.Light2)) for (h in 0 until 360 step 5) {
            val page = Accent2.page(h.toFloat(), c.dark)
            assertTrue("$h ${c.dark}", contrast(Accent2.accent(h.toFloat(), c.dark), page) >= 4.5f)
            // the mini player's line on its frost: a mark, 3:1 (WCAG 1.4.11)
            val field = Accent2.field(Color.hsl(h.toFloat(), 1f, 0.5f).toArgb(), c.dark)
            for (g in listOf(page, field)) assertTrue("$h ${c.dark}", contrast(com.wetune.ui2.Tint.calm(Accent2.accent(h.toFloat(), c.dark), c.text)!!, com.wetune.ui2.Tint.calm(g, c.frost)!!.copy(alpha = 1f)) >= 3f)
            for (down in listOf(false, true)) assertTrue("$h ${c.dark} $down", contrast(c.bg, Accent2.button(page, c.dark, down)!!) >= 4.5f)
        }
    }

    private fun lch(c: Color) = com.wetune.ui2.kit.Mesh.lab(c.toArgb()).let { Triple(it[0], kotlin.math.hypot(it[1], it[2]), kotlin.math.atan2(it[2], it[1])) }
    private fun far(a: Color, b: Color): Float { val x = com.wetune.ui2.kit.Mesh.lab(a.toArgb()); val y = com.wetune.ui2.kit.Mesh.lab(b.toArgb()); return kotlin.math.sqrt((0..2).map { (x[it] - y[it]) * (x[it] - y[it]) }.sum()) }

    /** 2026-12-27, the user: "get hue from cover, but use fixed brightness and saturation". */
    @Test fun everyRoleIsOneLightnessAndChromaAtEveryHue() {
        for (role in Accent2.Role.entries) for (h in 0 until 360 step 5) {
            val (l, c, at) = lch(Accent2.of(h.toFloat(), role))
            assertEquals("$role $h lightness", role.l, l, 0.006f)
            assertEquals("$role $h chroma", role.c, c, 0.006f)
            val want = lch(Color.hsl(h.toFloat(), 0.6f, 0.7f)).third
            val off = Math.toDegrees(kotlin.math.abs(at - want).toDouble()).let { minOf(it, 360 - it) }
            assertTrue("$role $h hue off $off", role.c == 0f || off < 9)
        }
    }

    /** Whatever the cover's colour: the sung line reads on the lightest ground, the lines after it on an ordinary one, and full screen the shade under it is dark enough. */
    @Test fun everyChoiceReads() {
        for (h in 0 until 360 step 10) for (src in listOf(Color.hsl(h.toFloat(), 1f, 0.5f), Color.hsl(h.toFloat(), 0.4f, 0.2f), Color.hsl(h.toFloat(), 0.5f, 0.85f))) for ((k, _) in NpLook.INKS) {
            val inks = NpLook.sung(k, CoverTone.Hues(listOf(src))) ?: continue
            for (ink in inks) {
                assertTrue("$h $k ${contrast(ink, night)}", contrast(ink, night) >= 4.5f)
                assertTrue("$h $k under the title", contrast(Accent2.softer(ink).compositeOver(Color(0xFF1B1410)), Color(0xFF1B1410)) >= 4.5f)
            }
            val shade = com.wetune.ui2.np.PatchMath.ceiling(inks)
            assertTrue(inks.all { contrast(it, shade) >= 4.5f } && shade.luminance() > 0.03f)
        }
        assertEquals(0x68, com.wetune.ui2.np.PatchMath.ceiling(listOf(com.wetune.ui2.Dark2.text)).toArgb() and 0xFF) // white ink: as light as it was
    }

    @Test fun theLineUnderIsItsParentSofter() {
        val ink = Accent2.of(20f, Accent2.Role.Ink)
        assertEquals(ink, Accent2.softer(ink).copy(alpha = 1f))
        assertTrue(Accent2.softer(ink.copy(alpha = 0.5f)).alpha < 0.5f)
    }

    /** A gentle step (2026-12-28, the user: at 75 % it read as darker): on every cover's deep field it keeps at least two thirds of its parent's contrast, and never all of it. */
    @Test fun theLineUnderIsOnlyAStepSofter() {
        for (h in 0 until 360 step 10) for (ink in listOf(Color.White, Accent2.of(h.toFloat(), Accent2.Role.Ink), Accent2.of(h.toFloat(), Accent2.Role.Best))) {
            val ground = Accent2.pageOf(Color.hsl(h.toFloat(), 0.8f, 0.5f).toArgb(), dark = true)
            val share = contrast(Accent2.softer(ink).compositeOver(ground), ground) / contrast(ink, ground)
            assertTrue("$h $share", share in 0.67f..0.9f)
        }
    }

    /** A small vivid yellow title on a blue cover is the Accent, though no part of the cover's main colours; a stray pixel isn't. */
    @Test fun accentFindsTheSmallVividColour() {
        val blue = 0xFF2040A0.toInt(); val yellow = 0xFFF0D010.toInt()
        assertEquals(Color(yellow), hues(IntArray(576) { if (it < 6) yellow else blue }).accent)
        assertNull(hues(IntArray(576) { if (it < 2) yellow else blue }).accent)
    }

    /** One hue is enough for four different inks: Dominant, Accent, Primary and White are never two of a kind (2026-12-17, the user: "accent and dominant now look same"). */
    @Test fun theChoicesDifferAtEveryHue() {
        for (h in 0 until 360 step 5) {
            val hues = CoverTone.Hues(listOf(Color.hsl(h.toFloat(), 0.6f, 0.4f)))
            val inks = listOf("dominant", "accent").map { NpLook.sung(it, hues)!!.single() } + Accent2.of(NpLook.mainHue(hues)!!, Accent2.Role.Pale) + com.wetune.ui2.Dark2.text
            for (i in inks.indices) for (j in 0 until i) assertTrue("$h: $j and $i, ${far(inks[i], inks[j])}", far(inks[i], inks[j]) >= 0.025f)
        }
    }
}
