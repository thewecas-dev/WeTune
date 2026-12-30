package com.wetune

import androidx.compose.ui.graphics.toArgb
import com.wetune.ui2.washAt
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import com.wetune.ui.contrast
import com.wetune.ui2.Accent2
import com.wetune.ui2.BarGeometry
import com.wetune.ui2.Dark2
import com.wetune.ui2.Light2
import com.wetune.ui2.TabSlide
import com.wetune.ui2.frostTint
import com.wetune.ui2.kit.HazeMath
import com.wetune.ui2.tabInk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The tab switchers wear the navbar's frost (2026-12-17, the user). */
class Ui2TabsLookTest {
    @Test fun frostBlursTheSameAtAQuarter() {
        val sigma = { r: Float -> 0.57735f * r + 0.5f } // RenderEffect's radius → gaussian sigma
        val px = 16f * 2.156f // FROST_BLUR at the test phone's density
        assertEquals(sigma(px), sigma(com.wetune.ui2.Glass2.smallRadius(px, 4f)) * 4f, 0.001f)
    }

    @Test fun segmentSitsInsetAndGlides() {
        val r = Rect(0f, 0f, 308f, 48f)
        assertEquals(Rect(4f, 4f, 104f, 44f), TabSlide.segment(r, 4f, 0f, 3))
        assertEquals(Rect(54f, 4f, 154f, 44f), TabSlide.segment(r, 4f, 0.5f, 3))
        assertEquals(Rect(204f, 4f, 304f, 44f), TabSlide.segment(r, 4f, 2f, 3))
        assertEquals(24f, BarGeometry.corner(46f, 48f)) // the navbar's rule at 48 tall
    }

    /** Both inks read at 4.5:1 on the frost, on and off the segment, for every cover hue: settings (light, dark, the song's glow or none) and the room. */
    @Test fun textReadsEverywhere() {
        val fails = mutableListOf<String>()
        fun check(at: String, c: com.wetune.ui2.Colors2, ground: Color, cover: Color?, plain: Float) {
            val pane = frostTint(c, cover, plain).compositeOver(ground)
            val seg = c.fillPressed.compositeOver(pane)
            for ((on, bg) in listOf(false to pane, true to seg, false to seg)) { // the last: mid-glide
                val k = contrast(c.tabInk(on).compositeOver(bg), bg)
                if (k < 4.5f) fails += "$at on=$on: $k"
            }
        }
        for (c in listOf(Dark2, Light2)) for (hue in listOf<Float?>(null) + (0 until 360 step 15).map { it.toFloat() }) {
            val cover = hue?.let { Accent2.page(it, c.dark) }
            // the page alone, and the song's glow at its strongest
            val glow = listOf(Color.White, Color.Black, Color.Red, Color.Green, Color.Blue, Color.Yellow).map { g -> washAt(Accent2.field(g.toArgb(), c.dark), c.bg) }
            for (g in glow + c.bg) check("settings dark=${c.dark} hue=$hue", c, g, cover, 1f)
        }
        // the room: Midnight's black, and behind Audio's tabs the page's colour for the hardest covers
        check("midnight", Dark2, Color.Black, Dark2.frost.copy(alpha = 1f), 0f)
        for (art in listOf(0xFFFFFFFF, 0xFFFFEE00, 0xFF80C0FF, 0xFF00FF00, 0xFFFF00FF)) {
            for (hue in 0 until 360 step 45) Accent2.field(art.toInt(), true).let { f -> check("field art=${art.toString(16)} hue=$hue", com.wetune.ui2.np.NpLook.inks(Dark2, f), f, Accent2.page(hue.toFloat(), true), 0f) }
        }
        assertTrue(fails.joinToString("\n"), fails.isEmpty())
    }

    /** Sideways the tabs sit on Melt or Colour flow itself, at their lightest in every hue. */
    @Test fun tabsReadOnTheBackgroundInLandscape() {
        for (ground in listOf(HazeMath.LIGHTEST) + (0 until 360 step 30).map { Color(com.wetune.ui2.kit.Mesh.lch(HazeMath.ROOM_LIGHT, 0.14f, Math.toRadians(it.toDouble()).toFloat())) }) {
            for (hue in 0 until 360 step 45) {
                val pane = frostTint(Dark2, Accent2.page(hue.toFloat(), true), 0f).compositeOver(ground)
                for (on in listOf(false, true)) {
                    val bg = if (on) Dark2.fillPressed.compositeOver(pane) else pane
                    val k = contrast(Dark2.tabInk(on).compositeOver(bg), bg)
                    assertTrue("$ground hue=$hue on=$on: $k", k >= 4.5f)
                }
            }
        }
    }
}
