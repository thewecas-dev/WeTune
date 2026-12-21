package com.wetune

import com.wetune.sources.Card
import com.wetune.ui2.kit.CoverWall
import com.wetune.youtube.Section
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2026-12-17: the browse pages' wall of covers: no cover beside itself, and a loop without a seam. */
class Ui2CoverWallTest {
    @Test fun neverBesideItself() {
        for (columns in 2..9) for (n in 0..60) {
            val wall = CoverWall.deal(n, columns)
            assertEquals(columns, wall.size)
            wall.forEach { loop ->
                assertTrue(loop.size >= 2)
                loop.indices.forEach { i -> if (loop[i] != null) assertTrue("$n in $columns", loop[i] != loop[(i + 1) % loop.size]) } // the wrap too
            }
            // neighbours move past each other, so they may share nothing
            wall.zipWithNext().forEach { (a, b) -> assertTrue("$n in $columns", (a.filterNotNull() intersect b.filterNotNull().toSet()).isEmpty()) }
            // all of a small page's covers show, no more than the cap of a big one's
            assertEquals(minOf(n, columns * CoverWall.MAX_LOOP), wall.flatten().filterNotNull().distinct().size)
        }
    }

    @Test fun loopHasNoSeam() {
        for (loop in 2..5) {
            assertEquals(CoverWall.shift(0.3, loop), CoverWall.shift(0.3 + loop, loop), 1e-4f)
            assertEquals(CoverWall.shift(0.3, loop), CoverWall.shift(0.3 - loop * 1000, loop), 1e-4f)
            // just before and after the wrap the first tile is a whole loop apart: the same picture in the same place
            assertEquals(loop.toFloat(), CoverWall.shift(loop - 1e-6, loop) - CoverWall.shift(loop + 1e-6, loop), 1e-4f)
            for (r in -40..40) assertTrue(CoverWall.shift(r / 7.0, loop) in -loop.toFloat()..0f) // never a gap above
        }
    }

    @Test fun columnsRunOffBothSides() {
        assertEquals(4, CoverWall.columns(480f, 142f, 12f))
        for (w in 320..1200 step 7) for (tile in listOf(90f, 142f)) {
            val over = (CoverWall.columns(w.toFloat(), tile, 12f) * (tile + 12f) - 12f - w) / 2
            assertTrue(over >= tile / 4 - 0.01f && over < tile)
        }
    }

    @Test fun coversOnceAndSquare() {
        fun card(art: String?) = Card("VL$art", "t", "", art)
        val feed = listOf(Section("a", emptyList(), listOf(card("https://lh3.googleusercontent.com/x=w226-h226-l90-rj"), card(null))), Section("b", emptyList(), listOf(card("https://lh3.googleusercontent.com/x=w544-h544-l90-rj"), card("https://i.ytimg.com/vi/abc/hqdefault.jpg"), card("https://lh3.googleusercontent.com/y=w226-h226"))))
        assertEquals(listOf("https://lh3.googleusercontent.com/x=w226-h226-l90-rj", "https://lh3.googleusercontent.com/y=w226-h226"), CoverWall.covers(feed))
    }
}
