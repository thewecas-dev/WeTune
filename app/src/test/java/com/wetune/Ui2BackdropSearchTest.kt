package com.wetune

import com.wetune.ui2.MoodGlyph
import com.wetune.ui2.kit.HazeMath
import com.wetune.ui2.kit.Icons2
import com.wetune.ui2.kit.NpBackdropStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2026-12-12: one backdrop style for resting Now Playing, its rooms and the sheets; Search's mood tile glyphs. */
class Ui2BackdropSearchTest {
    @Test fun veilIsTheRestingOneTopToFoot() {
        val s = NpBackdropStyle.veilStops(0.7f)
        assertEquals(0f to HazeMath.VEIL_TOP, s.first())
        assertEquals(1f to 0.7f, s.last())
        assertTrue(s.zipWithNext().all { (a, b) -> a.first <= b.first && a.second <= b.second }) // never lighter toward the controls
        assertTrue(NpBackdropStyle.SATURATION in 1.2f..1.3f)
    }

    @Test fun fullScreenRevealRuleIsShared() {
        assertFalse(com.wetune.ui2.np.Room2.revealOnly(fullScreen = false, onMini = false)) // resting: an art tap toggles too
        assertTrue(com.wetune.ui2.np.Room2.revealOnly(fullScreen = true, onMini = false)) // lyrics or Canvas full screen: only reveals
        assertFalse(com.wetune.ui2.np.Room2.revealOnly(fullScreen = true, onMini = true)) // the mini player never hides, and acts
    }

    @Test fun moodGlyphsByName() {
        assertSame(Icons2.Sleep, MoodGlyph.of("Sleep"))
        assertSame(Icons2.Dumbbell, MoodGlyph.of("Workout"))
        assertSame(Icons2.Heart, MoodGlyph.of("Romance"))
        assertSame(Icons2.Leaf, MoodGlyph.of("Chill"))
        assertSame(Icons2.Sparkle, MoodGlyph.of("Party"))
        assertSame(Icons2.Target, MoodGlyph.of("Focus"))
        assertSame(Icons2.Bus, MoodGlyph.of("Commute"))
        assertSame(Icons2.Sun, MoodGlyph.of("Feel good"))
        assertSame(Icons2.Rain, MoodGlyph.of("Sad"))
        assertSame(Icons2.Bolt, MoodGlyph.of("Energy boosters"))
        assertSame(Icons2.DiscoBall, MoodGlyph.of("Dance"))
    }

    @Test fun genreGlyphsByName() {
        assertSame(Icons2.Star, MoodGlyph.of("Pop"))
        assertSame(Icons2.Boombox, MoodGlyph.of("Hip-hop"))
        assertSame(Icons2.Guitar, MoodGlyph.of("Rock"))
        assertSame(Icons2.Cassette, MoodGlyph.of("Indie & alternative"))
        assertSame(Icons2.Trumpet, MoodGlyph.of("Jazz"))
        assertSame(Icons2.Piano, MoodGlyph.of("Classical"))
        assertSame(Icons2.Diya, MoodGlyph.of("Devotional"))
        assertSame(Icons2.Diya, MoodGlyph.of("Worship")) // not hip-hop: "hip" sits inside "worship"
        assertSame(Icons2.Clapper, MoodGlyph.of("Bollywood"))
        assertSame(Icons2.Clapper, MoodGlyph.of("Indian pop")) // the scene before the genre
        assertSame(Icons2.Drum, MoodGlyph.of("Tamil"))
        assertSame(Icons2.Drum, MoodGlyph.of("Telugu"))
        assertSame(Icons2.Drum, MoodGlyph.of("Kannada"))
        assertSame(Icons2.Wave, MoodGlyph.of("EDM"))
        assertSame(Icons2.Hat, MoodGlyph.of("Country & Americana"))
        assertSame(Icons2.Guitar, MoodGlyph.of("Folk & acoustic"))
        assertSame(Icons2.Flame, MoodGlyph.of("Metal"))
        assertSame(Icons2.Mic, MoodGlyph.of("R&B & soul"))
        assertSame(Icons2.Lightstick, MoodGlyph.of("K-Pop")) // not plain pop
        assertSame(Icons2.Maraca, MoodGlyph.of("Latin"))
        assertSame(Icons2.Balloon, MoodGlyph.of("Kids"))
        assertSame(Icons2.Note, MoodGlyph.of("Something new"))
    }

    @Test fun skipSilenceIsOffByDefault() {
        // the default only: a saved choice (on or off) is read as it was
        assertFalse(com.wetune.Settings.SKIP_SILENCE_DEFAULT) // a const: read without starting Settings (it needs Android)
    }
}
