package com.wetune

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import com.wetune.ui.contrast
import com.wetune.ui2.*
import com.wetune.ui2.kit.*
import org.junit.Assert.*
import org.junit.Test

/** 2026-12-17: loading shapes and the browse emblem take the page's colour, or the neutral frost. */
class Ui2SkeletonTest {
    private val themes = listOf(Dark2, Light2)

    @Test fun itIsTheRoomButtonsFill() {
        assertEquals(com.wetune.ui2.np.B3.FILL, SkeletonLook.fill(Dark2))
        assertEquals(Light2.text.copy(alpha = com.wetune.ui2.np.B3.FILL.alpha), SkeletonLook.fill(Light2)) // dark ink, the same strength
    }

    /** Seen but quiet: on the plain page, on black (Midnight), on a mood's, a song's and an album's colour; the sweep too. */
    @Test fun standsOffThePage() {
        for (c in themes) {
            val tinted = (0..345 step 15).flatMap { h -> listOf(Accent2.page(h.toFloat(), c.dark), Accent2.field(android(Color.hsl(h.toFloat(), 0.5f, 0.5f)), c.dark)) }
            val moods = (0..40).map { MoodPalette.page("Genre $it", c.dark) }
            val plain = listOfNotNull(c.bg, Color.Black.takeIf { c.dark })
            // a tinted page gives its own colour; a plain one the song's, or none
            for ((bg, tint) in (tinted + moods).map { it to it } + plain.flatMap { p -> (tinted.filterIndexed { i, _ -> i % 2 == 0 } + null).map { p to it } }) {
                val still = SkeletonLook.of(tint, c).compositeOver(bg)
                assertTrue("${c.dark} $bg $tint ${contrast(still, bg)}", contrast(still, bg) in 1.08f..1.8f)
                assertTrue(contrast(SkeletonLook.sweep(c).compositeOver(still), still) in 1.05f..1.6f)
            }
        }
    }

    @Test fun aPlainPageTakesTheSongsColourAndATintedPageOnlyTheFill() {
        for (c in themes) for (h in 0..345 step 15) {
            val song = Accent2.page(h.toFloat(), c.dark)
            val off = kotlin.math.abs(Accent2.hue(android(SkeletonLook.of(song, c).compositeOver(c.bg))) - h)
            assertTrue("$h $off", minOf(off, 360 - off) < 15f)
            val a = SkeletonLook.of(song, c).compositeOver(song); val b = SkeletonLook.fill(c).compositeOver(song)
            for ((x, y) in listOf(a.red to b.red, a.green to b.green, a.blue to b.blue)) assertEquals(y, x, 0.01f)
        }
    }

    @Test fun theSweepCrossesThenRests() {
        assertEquals(-240f, SkeletonLook.sweepX(0, 480f, 240f), 0.01f)
        assertEquals(480f, SkeletonLook.sweepX(SkeletonLook.PERIOD_NS - 1, 480f, 240f), 0.01f)
        assertEquals(SkeletonLook.sweepX(5, 480f, 240f), SkeletonLook.sweepX(5 + SkeletonLook.PERIOD_NS * 1000, 480f, 240f), 0.01f)
    }

    @Test fun theEmblemIsThePagesHue() {
        for (c in themes) {
            for (h in 0..355 step 5) {
                val page = Accent2.page(h.toFloat(), c.dark)
                val e = Emblem.fill(page, c)
                val off = kotlin.math.abs(Accent2.hue(android(e)) - h)
                assertTrue("$h $off", minOf(off, 360 - off) < 4f)
                assertTrue(contrast(Emblem.ink(page, c), e) >= 4.5f)
                assertTrue("$h ${contrast(e, page)}", contrast(e, page) >= 1.8f)
            }
            assertTrue(contrast(Emblem.ink(null, c), Emblem.fill(null, c)) >= 4.5f)
            assertTrue(contrast(Emblem.fill(null, c), c.bg) >= 1.08f)
        }
    }

    private fun android(c: Color): Int = (0xFF shl 24) or (Math.round(c.red * 255) shl 16) or (Math.round(c.green * 255) shl 8) or Math.round(c.blue * 255)

    @Test fun theTallerWallStillLoopsOffScreen() { // a picture's twin is a loop below it: never both on the wall
        for ((w, h) in listOf(480 to 1067, 411 to 891, 360 to 800, 501 to 1113)) {
            val tile = w * TILE
            assertTrue(CoverWall.MIN_LOOP * (tile + 12f) >= wall(HeroGeo(w.toFloat(), h.toFloat())) + tile)
        }
    }
}
