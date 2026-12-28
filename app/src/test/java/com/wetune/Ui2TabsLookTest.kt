package com.wetune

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
import com.wetune.ui2.kit.Mesh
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
            // the page alone, and the song's glow at its strongest (38 % of a cover, darkened to 82 %)
            val glow = listOf(Color.White, Color.Black, Color.Red, Color.Green, Color.Blue, Color.Yellow).map { g ->
                c.bg.copy(alpha = 0.62f).compositeOver(Color(g.red * 0.82f, g.green * 0.82f, g.blue * 0.82f))
            }
            for (g in glow + c.bg) check("settings dark=${c.dark} hue=$hue", c, g, cover, 1f)
        }
        // the room: Midnight's black, and the cover's mesh behind Audio's tabs (the top of the screen) for the hardest covers
        check("midnight", Dark2, Color.Black, Dark2.frost.copy(alpha = 1f), 0f)
        for (art in listOf(0xFFFFFFFF, 0xFFFFEE00, 0xFF80C0FF, 0xFF00FF00, 0xFFFF00FF)) {
            val p = Mesh.palette(IntArray(16 * 16) { art.toInt() }, 16, 16)
            val blobs = Mesh.blobs(p)
            for (y in 0..20 step 4) for (x in 0..50 step 10) for (hue in 0 until 360 step 45)
                check("room art=${art.toString(16)} hue=$hue", Dark2, Color(Mesh.pixel(p, blobs, x.toFloat(), y.toFloat(), 50f, 100f)), Accent2.page(hue.toFloat(), true), 0f)
        }
        assertTrue(fails.joinToString("\n"), fails.isEmpty())
    }

    /** Sideways the tabs sit on Blurred art itself: the brightest covers get just the black they need, the others none. */
    @Test fun brightArtInLandscapeIsDimmedOnlyWhenNeeded() {
        for (art in listOf(0xFFFFFFFF, 0xFFFFEE00, 0xFF80C0FF, 0xFF00FF00, 0xFFFF80C0, 0xFF909090, 0xFF202020).map { it.toInt() }) {
            val d = HazeMath.tabsDim(intArrayOf(art), 1, 1)
            val ground = HazeMath.dim(art, HazeMath.VEIL_TOP)
            if (HazeMath.whiteContrast(ground) >= 4.5f) assertEquals(0f, d, 1e-4f) else assertTrue(d > 0f)
            for (hue in 0 until 360 step 45) {
                val pane = frostTint(Dark2, Accent2.page(hue.toFloat(), true), 0f).compositeOver(ground)
                for (on in listOf(false, true)) {
                    val bg = Color.Black.copy(alpha = d).compositeOver(if (on) Dark2.fillPressed.compositeOver(pane) else pane)
                    val k = contrast(Dark2.tabInk(on).compositeOver(bg), bg)
                    assertTrue("${art.toUInt().toString(16)} hue=$hue on=$on: $k", k >= 4.5f)
                }
            }
        }
    }
}
