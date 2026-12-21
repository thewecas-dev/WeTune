package com.wetune

import com.wetune.ui2.np.NpLook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import androidx.compose.ui.graphics.Color
import org.junit.Test

/** The Look settings as the new Now Playing reads them. */
class Ui2LookTest {
    private val field = Color(0xFF1A2340)

    private val hues = com.wetune.ui.CoverTone.Hues(listOf(Color(0xFFFF2D55), Color(0xFFE8C547), Color(0xFF2E7D32)), Color(0xFFE8C547))

    @Test fun titleAndSungLineChoicesEachLookDifferent() {
        val gradient = NpLook.sung("cover", hues, field)!!
        val accent = NpLook.sung("accent", hues, field)!!
        val dominant = NpLook.sung("dominant", hues, field)!!
        assertTrue(gradient.size >= 2) // a gradient
        assertEquals(1, accent.size); assertEquals(1, dominant.size)
        assertNotEquals(accent, dominant) // they used to collapse into one accent
        assertNotEquals(gradient, accent)
        assertNull(NpLook.sung("white", hues, field)) // the plain ink
        assertEquals(accent, NpLook.sung("vibrant", hues, field)) // an old choice, migrated to Accent
        assertNull(NpLook.sung("muted", hues, field)) // an old choice, migrated to White
        assertNull(NpLook.sung("cover", null, field)) // colours not known yet: the plain ink meanwhile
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
        assertEquals(NpLook.Background.Blur, NpLook.background("blur")); assertTrue(NpLook.Background.Blur.haze)
        assertEquals(NpLook.Background.Gradient, NpLook.background("gradient")); assertFalse(NpLook.Background.Gradient.haze)
        assertEquals(NpLook.Background.Flow, NpLook.background("flow")); assertFalse(NpLook.Background.Flow.haze)
        assertEquals(NpLook.Background.Flow, NpLook.background("aurora")) // an old one
        assertEquals(NpLook.Background.Black, NpLook.background("black")); assertFalse(NpLook.Background.Black.haze) // Midnight
    }

    @Test fun seekColourAndAlignment() {
        assertTrue(NpLook.seekCover("cover"))
        assertFalse(NpLook.seekCover("theme"))
        assertTrue(NpLook.centred("center"))
        assertFalse(NpLook.centred("start"))
        assertFalse(NpLook.centred("weird")) // unknown: left
    }

    @Test fun lyricSizesAreSmallMediumLarge() {
        assertEquals(24f, NpLook.lyricSp(24), 0f)
        assertEquals(36f, NpLook.lyricSp(40), 0f)
        assertEquals(30f * 1.24f, NpLook.lyricLineSp(30), 0.01f)
    }
}
