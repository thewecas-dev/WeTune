package com.wetune

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.wetune.ui.CoverTone
import com.wetune.ui2.Accent2
import com.wetune.ui2.np.NpLook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** One main colour a cover: the album page's Play button and Now Playing's first choice (2026-12-29, the user: Future Nostalgia's pink was missing there). */
class AlbumColourTest {
    private fun hues(px: IntArray) = CoverTone.hues(px, CoverTone.foot(px, 24, 24))
    /** The album page's Play button for [px], as the page makes it: its foot's field, then the main button in that hue. */
    private fun play(px: IntArray) = Accent2.button(Accent2.field(CoverTone.foot(px, 24, 24), dark = true), dark = true)
    private fun cover(at: (x: Int, y: Int) -> Long) = IntArray(576) { at(it % 24, it / 24).toInt() }

    /** As Future Nostalgia: a blue moon on black, a dark blue car with red seats, skin, and a pink shirt down to the foot. */
    private val nostalgia = cover { x, y ->
        when {
            y < 7 && x < 8 -> 0xFF4A90C0
            y < 9 -> 0xFF050507
            y < 13 -> if (x in 9..14) 0xFFD0A080 else if (x in 15..17) 0xFF8A2A2A else 0xFF12303A
            x in 5..17 -> 0xFFC070A0
            x < 4 -> 0xFF5A1A1A
            else -> 0xFF30201C
        }
    }

    @Test fun futureNostalgiaIsPinkInNowPlayingToo() {
        val main = NpLook.sung(NpLook.INKS.first().first, hues(nostalgia))!!.single()
        assertTrue("the page is pink", Accent2.hue(play(nostalgia)!!.toArgb()) in 300f..360f)
        assertTrue(Accent2.apart(main.toArgb(), play(nostalgia)!!.toArgb()) < 8f)
        assertTrue("blue is still one of its colours", hues(nostalgia).own.any { Accent2.hue(it.toArgb()) in 190f..220f })
    }

    @Test fun thePagesColourIsAlwaysTheFirstChoice() {
        assertEquals("seek" to "Main colour", NpLook.INKS.first())
        for (top in 0 until 360 step 15) for (foot in 0 until 360 step 15) for ((s, l) in listOf(0.8f to 0.5f, 0.3f to 0.2f, 0.5f to 0.85f)) {
            val a = Color.hsl(top.toFloat(), 0.8f, 0.5f).toArgb().toLong(); val b = Color.hsl(foot.toFloat(), s, l).toArgb().toLong()
            val px = cover { _, y -> if (y < 18) a else b }
            val h = hues(px); val ink = NpLook.sung("seek", h)!!.single()
            assertTrue("$top $foot", Accent2.apart(ink.toArgb(), play(px)!!.toArgb()) < 10f)
            assertTrue("$top $foot reads", com.wetune.ui.contrast(ink, Color(0xFF790228)) >= 4.5f)
            assertTrue("$top $foot no twins", h.own.size <= 3 && h.own.drop(1).all { Accent2.apart(it.toArgb(), h.own[0].toArgb()) >= 30f })
        }
    }

    /** Picks are saved by name, never by place: each keeps its name and its meaning, and nothing was added or lost. */
    @Test fun savedPicksKeepTheirNames() {
        val before = mapOf("cover" to "Cover blend", "seek" to "Main colour", "dominant" to "Light main colour", "best" to "Accent colour", "accent" to "Light accent colour", "white" to "White")
        assertEquals(before, NpLook.INKS.toMap())
        for (k in before.keys) assertEquals(k, sungMigration(k))
    }

    /** A black foot under a blue wall: the page is the wall's, not the foot's. No colour anywhere: the plain ink. */
    @Test fun coversWithoutAPageColour() {
        val px = cover { _, y -> if (y < 18) 0xFF2040A0 else 0xFF000000 }
        assertTrue(Accent2.hue(hues(px).own.first().toArgb()) in 210f..240f)
        assertTrue(Accent2.hue(play(px)!!.toArgb()) in 210f..240f)
        val grey = IntArray(576) { 0xFF808080.toInt() }
        for ((k, _) in NpLook.INKS) assertNull(NpLook.sung(k, hues(grey)))
    }

    /** The colours are kept by this: a thumbnail and the big cover are one picture. A file on the phone is itself. */
    @Test fun everySizeOfACoverIsOnePicture() {
        fun key(a: String) = com.wetune.ui2.kit.Sleeve.key(a)
        assertEquals(key("https://lh3.googleusercontent.com/abc=w60-h60-l90-rj"), key("https://lh3.googleusercontent.com/abc=w1200-h1200-l90-rj"))
        assertEquals("content://art/5", key("content://art/5"))
    }
}
