package com.wetune

import com.wetune.ui2.np.NpLook
import com.wetune.ui2.np.PatchMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import org.junit.Test

/** The Look settings as the new Now Playing reads them. */
class Ui2LookTest {
    private val hues = com.wetune.ui.CoverTone.Hues(listOf(Color(0xFFFF2D55), Color(0xFFE8C547), Color(0xFF2E7D32)), Color(0xFFE8C547))

    @Test fun titleAndSungLineChoicesEachLookDifferent() {
        val gradient = NpLook.sung("cover", hues)!!
        val accent = NpLook.sung("accent", hues)!!
        val dominant = NpLook.sung("dominant", hues)!!
        assertTrue(gradient.size >= 2) // a gradient
        assertEquals(1, accent.size); assertEquals(1, dominant.size)
        assertNotEquals(accent, dominant) // they used to collapse into one accent
        assertNotEquals(gradient, accent)
        assertEquals(listOf("seek", "best"), NpLook.INKS.map { it.first }.filter(NpLook::everyLine))
        assertNull(NpLook.sung("white", hues)) // the plain ink
        assertEquals(accent, NpLook.sung("vibrant", hues)) // an old choice, migrated to Accent
        assertNull(NpLook.sung("muted", hues)) // an old choice, migrated to White
        assertNull(NpLook.sung("cover", null)) // colours not known yet: the plain ink meanwhile
    }

    /** One list for the title, the lyrics and the seek bar: no two choices look alike, whatever the cover; Pale main colour, gone, looked like White. */
    @Test fun noTwoColourChoicesLookAlike() {
        fun lab(c: Color) = com.wetune.ui2.kit.Mesh.lab(c.toArgb())
        fun far(a: Color, b: Color) = lab(a).zip(lab(b)).sumOf { (x, y) -> ((x - y) * (x - y)).toDouble() }.let(Math::sqrt)
        val white = com.wetune.ui2.Dark2.text
        for (h in 0 until 360 step 5) for (second in listOf(null, 60f, 120f, 180f)) {
            val own = Color.hsl(h.toFloat(), 0.7f, 0.5f)
            val x = com.wetune.ui.CoverTone.Hues(listOf(own), second?.let { Color.hsl((h + it) % 360f, 0.8f, 0.5f) })
            val all = NpLook.INKS.map { (k, _) -> k to (NpLook.sung(k, x) ?: listOf(white)) }
            for ((i, a) in all.withIndex()) for (b in all.drop(i + 1)) if (a.second.size == b.second.size) assertTrue("$h $second ${a.first} ${b.first} ${far(a.second[0], b.second[0])}", far(a.second[0], b.second[0]) >= (if (setOf(a.first, b.first) == setOf("dominant", "accent")) 0.02 else 0.04)) // the two light tints get close only where the cover's two hues are
            assertTrue(far(com.wetune.ui2.Accent2.of(h.toFloat(), com.wetune.ui2.Accent2.Role.Pale), white) < 0.035)
        }
        assertEquals(NpLook.INKS.size, NpLook.INKS.map { it.second }.toSet().size)
    }

    @Test fun seekBarStylesDiffer() {
        val shapes = listOf("thin", "thick", "wave", "waves").map(NpLook::seekShape)
        assertEquals(4, shapes.toSet().size)
        assertEquals(NpLook.SeekShape.Line, NpLook.seekShape("thin")); assertTrue(NpLook.SeekShape.Line.thumb)
        assertEquals(0, NpLook.SeekShape.Thick.waves); assertEquals(1, NpLook.SeekShape.Wave.waves); assertEquals(2, NpLook.SeekShape.Waves.waves)
        assertTrue(NpLook.SeekShape.Line.lineDp < NpLook.SeekShape.Thick.lineDp); assertEquals(6f, NpLook.SeekShape.Thick.lineDp)
        assertEquals(NpLook.SeekShape.Wave, NpLook.seekShape("squiggly")) // an old style
    }

    @Test fun lyricAnimationsDiffer() {
        assertEquals(NpLook.LyricMotion.Focus, NpLook.motion("focus")); assertTrue(NpLook.LyricMotion.Focus.scales)
        assertEquals(NpLook.LyricMotion.Wipe, NpLook.motion("wipe")); assertFalse(NpLook.LyricMotion.Wipe.scales)
        assertEquals(NpLook.LyricMotion.Bloom, NpLook.motion("bloom"))
        assertEquals(NpLook.LyricMotion.Focus, NpLook.motion("gone")) // unknown: Focus
        assertEquals(3, listOf("focus", "wipe", "bloom").map { NpLook.motion(it).key }.toSet().size) // each drawn its own way (LyricLine)
    }

    @Test fun wordByWordFollowsTheSwitch() {
        val ws = listOf(com.wetune.Lyrics.Word(0, 300, "Hel"), com.wetune.Lyrics.Word(300, 600, "lo"))
        val line = com.wetune.Lyrics.Line(0, "Hello", words = ws)
        assertEquals(ws, NpLook.words(line, on = true, synced = true))
        assertNull(NpLook.words(line, on = false, synced = true)) // off: the line lights as one
        assertNull(NpLook.words(line, on = true, synced = false))
        assertNull(NpLook.words(com.wetune.Lyrics.Line(0, "Hello"), on = true, synced = true)) // no word timings
    }

    @Test fun backgroundsDiffer() {
        assertEquals(NpLook.Background.Melt, NpLook.background("blur")) // Blurred art, once
        assertEquals(NpLook.Background.Colour, NpLook.background("gradient")) // its key once
        assertEquals(NpLook.Background.Gradient, NpLook.background("shade"))
        assertEquals(NpLook.Background.Melt, NpLook.background("melt"))
        assertEquals(NpLook.Background.Flow, NpLook.background("flow"))
        assertEquals(NpLook.Background.Flow, NpLook.background("aurora")) // an old one
        assertEquals(NpLook.Background.Black, NpLook.background("black")) // Midnight
    }

    @Test fun seekColourAndAlignment() {
        assertTrue(NpLook.centred("center"))
        assertFalse(NpLook.centred("start"))
        assertFalse(NpLook.centred("weird")) // unknown: left
    }

    @Test fun fullScreenLineIsAQuarterOfTheWayToTheLyricsPage() {
        assertEquals(18.75f, NpLook.fullLineSp(24, 17f), 0f)
        assertEquals(20.25f, NpLook.fullLineSp(30, 17f), 0f)
        assertEquals(21.75f, NpLook.fullLineSp(36, 17f), 0f)
    }

    /** The blur under the words: nothing where there are none, full under the letters, and no step on the way. */
    @Test fun patchFadesWithoutAnEdge() {
        for (top in listOf(30, 60, 200)) {
            assertEquals(0, PatchMath.alpha(0, top)); assertEquals(255, PatchMath.alpha(top, top))
            for (v in 1..top) assertTrue(PatchMath.alpha(v, top) >= PatchMath.alpha(v - 1, top))
        }
        assertEquals(0, PatchMath.alpha(0, 0)) // an empty row
    }

    @Test fun lyricSizesAreSmallMediumLarge() {
        assertEquals(24f, NpLook.lyricSp(24), 0f)
        assertEquals(36f, NpLook.lyricSp(40), 0f)
        assertEquals(30f * 1.24f, NpLook.lyricLineSp(30), 0.01f)
    }
}
