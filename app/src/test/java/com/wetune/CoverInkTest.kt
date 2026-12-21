package com.wetune

import androidx.compose.ui.graphics.Color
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
            assertTrue("$h ${ink.luminance()}", ink.luminance() in Accent2.INK_FLOOR - 0.015f..Accent2.INK_TOP + 0.015f)
            assertTrue("$h", contrast(Accent2.on(ink, night), night) >= 7f)
            assertTrue("$h still a colour", maxOf(ink.red, ink.green, ink.blue) - minOf(ink.red, ink.green, ink.blue) > 0.15f)
            val off = kotlin.math.abs(Accent2.hue(ink.toArgb()) - h).let { minOf(it, 360 - it) }
            assertTrue("$h keeps its hue, off $off", off < 25f)
        }
    }

    @Test fun greyCoversGiveThePlainInk() {
        assertEquals(CoverTone.Hues(emptyList()), CoverTone.hues(IntArray(576) { Color(0.2f + it / 900f, 0.2f + it / 900f, 0.2f + it / 900f).toArgb() }))
        assertNull(Accent2.ofCover(0xFF8A8C90.toInt(), dark = true))
        for ((k, _) in NpLook.INKS) for (own in listOf(emptyList(), listOf(Color(0xFF8A8C90)))) assertNull(NpLook.sung(k, CoverTone.Hues(own), night))
    }

    /** Mostly near-black and brown with red lettering: red leads, not their average. A hue that is only a detail is left out. */
    @Test fun theColourfulHueLeads() {
        val red = 0xFFD01818.toInt(); val teal = 0xFF107878.toInt(); val dark = 0xFF181410.toInt(); val green = 0xFF20C020.toInt()
        val px = IntArray(576) { when { it < 120 -> red; it < 200 -> teal; it < 206 -> green; else -> dark } }
        assertEquals(CoverTone.Hues(listOf(Color(red), Color(teal)), Color(teal)), CoverTone.hues(px))
        assertEquals(red, CoverTone.dominant(px))
        // the seek bar's colour is the Dominant choice
        assertEquals(Accent2.accent(Accent2.hue(red), true), NpLook.sung("dominant", CoverTone.hues(px), Color.Black)!!.single())
    }

    /** A small vivid yellow title on a blue cover is the Accent, though no part of the cover's main colours; a stray pixel isn't. */
    @Test fun accentFindsTheSmallVividColour() {
        val blue = 0xFF2040A0.toInt(); val yellow = 0xFFF0D010.toInt()
        assertEquals(Color(yellow), CoverTone.hues(IntArray(576) { if (it < 6) yellow else blue }).accent)
        assertNull(CoverTone.hues(IntArray(576) { if (it < 2) yellow else blue }).accent)
    }

    /** One hue is enough for four different inks: Dominant, Accent, Primary and White are never two of a kind (2026-12-17, the user: "accent and dominant now look same"). */
    @Test fun theChoicesDifferAtEveryHue() {
        fun far(a: Color, b: Color): Float { val x = com.wetune.ui2.kit.Mesh.lab(a.toArgb()); val y = com.wetune.ui2.kit.Mesh.lab(b.toArgb()); return kotlin.math.sqrt((0..2).map { (x[it] - y[it]) * (x[it] - y[it]) }.sum()) }
        for (h in 0 until 360 step 5) {
            val hues = CoverTone.Hues(listOf(Color.hsl(h.toFloat(), 0.6f, 0.4f)))
            val inks = listOf("dominant", "accent", "primary").map { NpLook.sung(it, hues, Color(0xFF241913))!!.single() } + com.wetune.ui2.Dark2.text
            for (i in inks.indices) for (j in 0 until i) assertTrue("$h: $j and $i, ${far(inks[i], inks[j])}", far(inks[i], inks[j]) >= if (3 in listOf(i, j) && 2 in listOf(i, j)) 0.03f else 0.05f)
        }
    }
}
