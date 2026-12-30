package com.wetune

import com.wetune.ui2.kit.HeroGeo
import com.wetune.ui2.middle
import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2026-12-29, the user: no cover cut on any side, and one hero height on every collection page. */
class HeroTest {
    private val phones = listOf(480f to 1067f, 501f to 1113f, 411f to 891f, 360f to 640f, 360f to 800f)
    private val screens = phones + listOf(1067f to 480f, 891f to 411f, 640f to 360f, 800f to 1280f, 1280f to 800f)

    @Test fun theWholePictureShows() {
        for ((w, h) in screens) for (a in listOf(1f, 16 / 9f, 2.4f, 4 / 3f, 0.75f, 0.67f, 0.5f)) {
            val g = HeroGeo(w, h); val (pw, ph) = g.picture(a)
            assertEquals("its own shape: $w $h $a", a, pw / ph, 0.001f)
            assertTrue("$w $h $a", pw <= w && ph <= g.side + 0.01f && ph <= g.height)
            assertTrue("as big as it can be", pw > w - 0.01f || ph > g.side - 0.01f)
            assertTrue("gone by the hero's end", ph + pw * g.runOn(pw, ph) <= g.height + 0.01f)
        }
        for ((w, h) in phones) assertEquals("a square cover: the full width", w, HeroGeo(w, h).picture(1f).first, 0f)
    }

    /** What each page puts on the hero's foot, in the type's line heights, over the buttons' room. */
    private fun content(lines: Int, font: Float) = mapOf(
        "album" to 28 + 8 + 36 * lines * font,
        "playlist, shelf, import" to maxOf(48f, (30 * lines + 18) * font + 4),
        "artist" to (36 * lines + 18) * font + 4,
        "liked, downloads, history, mood" to 56 + 12 + 4 + (40 * lines + 18) * font,
        "the 10" to (40 * lines + 18) * font,
    ).mapValues { it.value + HeroGeo.BUTTONS }

    @Test fun everyPageIsAsTall() {
        for ((w, h) in screens) for ((page, tall) in content(1, 1f)) {
            val g = HeroGeo(w, h)
            assertEquals("$page on $w × $h", g.height, maxOf(g.height, tall + g.side * HeroGeo.CLEAR), 0f)
        }
        for ((w, h) in phones) for (font in listOf(0.9f, 1f, 1.3f)) for ((page, tall) in content(2, font)) { // a two-line title, and bigger type
            val g = HeroGeo(w, h)
            assertTrue("$page on $w × $h at $font", tall + g.side * HeroGeo.CLEAR <= g.height)
        }
    }

    @Test fun aOneLineTitleIsClearOfTheCover() { // the playlist's; the album's tag reaches a few dp onto its faded foot
        assertTrue(content(1, 1f).getValue("playlist, shelf, import") <= HeroGeo.BELOW)
        assertTrue(content(1, 1f).getValue("album") <= HeroGeo.BELOW + 16)
    }

    @Test fun theButtonsStayAboveTheBottomRow() {
        for ((w, h) in screens.filter { it.second >= 411f }) assertTrue("$w × $h", HeroGeo(w, h).height <= h - 136f)
    }

    @Test fun theFlyingCoverLandsOnTheMiddleOfAWideOne() {
        assertEquals(Rect(105f, 0f, 375f, 270f), Rect(0f, 0f, 480f, 270f).middle())
        assertEquals(Rect(0f, 0f, 480f, 480f), Rect(0f, 0f, 480f, 480f).middle())
    }
}
