package com.wetune

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import com.wetune.ui.contrast
import com.wetune.ui2.kit.HazeMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetTest {
    @Test fun theLayoutFollowsTheSize() {
        assertEquals(WidgetForm.Large, widgetForm(444f, 216f)) // the board's sizes
        assertEquals(WidgetForm.Row, widgetForm(444f, 100f))
        assertEquals(WidgetForm.Small, widgetForm(214f, 216f))
        assertEquals(WidgetForm.Large, widgetForm(328f, 176f)) // a 360 dp phone
        assertEquals(WidgetForm.Row, widgetForm(328f, 80f))
        assertEquals(WidgetForm.Small, widgetForm(160f, 80f)) // 2 x 1
        assertEquals(WidgetForm.Small, widgetForm(444f, 444f)) // 4 x 4: the cover on top
        assertEquals(WidgetForm.Large, widgetForm(250f, 110f)) // Android's own least 4 x 2
        assertEquals(WidgetForm.Row, widgetForm(250f, 40f))
    }

    /** What Android 12+ takes for a widget really [w] x [h]: the nearest of the sizes that fit in it, else the smallest. */
    private fun taken(w: Float, h: Float) = WIDGET_SIZES.filter { it.first <= w + 1 && it.second <= h + 1 }.minByOrNull { (w - it.first).let { d -> d * d } + (h - it.second).let { d -> d * d } } ?: WIDGET_SIZES.minBy { it.first * it.second }

    /** Whatever the launcher reported: at any real size the cover, as wide as its height makes it, leaves the buttons and some text their room. */
    @Test fun anyRealSizeLeavesRoomForTheButtons() {
        for (w in 240..700 step 5) for (h in 40..500 step 5) for (video in listOf(false, true)) {
            val (tw, th) = taken(w.toFloat(), h.toFloat())
            val form = widgetForm(tw, th)
            val left = w - h * coverShare(form, tw, th, video)
            if (form == WidgetForm.Large) assertTrue("$w x $h took $tw x $th: $left", left >= 114) // a phone gives over 144; only an odd size on the way has the buttons touch
            if (form == WidgetForm.Row) assertTrue("$w x $h took $tw x $th: $left", left >= 150)
        }
    }

    @Test fun oneRowTakesTheRowAndTwoTakeTheButtons() {
        fun form(w: Int, h: Int) = taken(w.toFloat(), h.toFloat()).let { widgetForm(it.first, it.second) }
        // 2026-12-27, the user's phone: 4 x 1 came without its cover (under 60 dp high) and 4 x 2 as 4 x 1 (under 150)
        for (w in 240..500 step 5) {
            for (h in 30..95 step 5) assertEquals("$w x $h", WidgetForm.Row, form(w, h))
            for (h in maxOf(110, w / 3 + 10)..(w * 0.72f).toInt() step 5) assertEquals("$w x $h", WidgetForm.Large, form(w, h))
        }
        for (w in 140..235 step 5) for (h in 40..300 step 10) assertEquals("$w x $h", WidgetForm.Small, form(w, h))
        assertTrue(WIDGET_SIZES.size <= 16) // Android's most
    }

    /** Only the blur may stretch: the launcher's real size often isn't the one it reports (2026-12-27, the user: the cover and text came out stretched). */
    @Test fun onlyTheBlurStretches() {
        for (n in listOf("widget_large", "widget_row", "widget_small", "widget_empty", "widget_empty_row")) {
            val images = Regex("<ImageView[^>]*>").findAll(java.io.File("src/main/res/layout/$n.xml").readText()).map { it.value }.toList()
            assertTrue(n, images.isNotEmpty())
            for (i in images) assertEquals("$n $i", "widget_back" in i || "widget_veil" in i, "fitXY" in i)
            for (i in images.filter { "widget_cover" in it }) assertTrue(n, "adjustViewBounds=\"true\"" in i && ("fitStart" in i || "centerCrop" in i))
        }
    }

    @Test fun theVeilKeepsTheArtistReadable() {
        val covers = listOf(intArrayOf(-1), intArrayOf(0xFF000000.toInt()), intArrayOf(0xFFFFE000.toInt(), 0xFF101010.toInt()), IntArray(256) { 0xFF000000.toInt() or (it * 0x010101) }, intArrayOf(0xFF2E6AFF.toInt(), 0xFFFF2020.toInt()))
        for (px in covers) for (dark in listOf(true, false)) {
            val a = WidgetArt.veil(px, dark)
            for (p in px) for (ink in listOf(WidgetArt.ink(dark), WidgetArt.ink2(dark))) {
                val on = WidgetArt.veiled(Color(p), a, dark)
                assertTrue("${Integer.toHexString(p)} dark=$dark veil=$a", contrast(ink.compositeOver(on), on) >= HazeMath.CONTRAST - 0.01f)
            }
        }
    }

    @Test fun theVeilStaysLightWhenItCan() {
        assertEquals(0.52f, WidgetArt.veil(intArrayOf(0xFF301010.toInt()), true), 0f)
        assertEquals(0.66f, WidgetArt.veil(intArrayOf(0xFFF0E8D8.toInt()), false), 0f)
    }

    @Test fun closedItShowsTheSavedSong() {
        fun t(n: Int) = """{"source":"yt","ref":"r$n","title":"Song $n","artist":"A"}"""
        assertEquals("Song 2", savedSong("""{"items":[${t(1)},${t(2)}],"index":1,"pos":5}""")?.title)
        assertEquals("Song 2", savedSong("""{"items":[${t(1)},${t(2)}],"index":9}""")?.title)
    }

    @Test fun nothingPlayedYet() {
        assertNull(savedSong(null))
        assertNull(savedSong(""))
        assertNull(savedSong("""{"items":[],"index":0}"""))
        assertNull(savedSong("not json"))
    }
}
