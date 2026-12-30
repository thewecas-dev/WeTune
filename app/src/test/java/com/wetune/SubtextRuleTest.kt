package com.wetune

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import com.wetune.ui.CoverTone
import com.wetune.ui.contrast
import com.wetune.ui2.Accent2
import com.wetune.ui2.Colors2
import com.wetune.ui2.Dark2
import com.wetune.ui2.Light2
import com.wetune.ui2.Tint
import com.wetune.ui2.kit.lighter
import com.wetune.ui2.np.NpLook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 2026-12-29, the user: a line under a title is the title's own colour with less opacity, in every place; a cover page's title is the cover's main colour. */
class SubtextRuleTest {
    private val covers = (0 until 360 step 5).flatMap { h -> listOf(0f, 0.15f, 0.4f, 1f).flatMap { s -> listOf(0.05f, 0.2f, 0.5f).map { Color.hsl(h.toFloat(), s, it).toArgb() } } }
    private fun playing(hue: Float, c: Colors2) = Tint.calm(Accent2.accent(hue, c.dark), c.text)!! // the playing row's title ([rememberAccent])
    private fun read(ink: Color, on: Color) = contrast(ink.compositeOver(on), on)

    @Test fun itsTitlesColourAlwaysSofter() {
        for (c in listOf(Dark2, Light2)) for (argb in covers) for (on in listOf(null, c.bg, Accent2.field(argb, c.dark), Accent2.field(argb, c.dark).let { lighter(c, it).compositeOver(it) }))
            for (title in listOf(c.text, c.text3, c.liked, Accent2.title(Accent2.field(argb, c.dark), c), Accent2.accent(Accent2.hue(argb), c.dark))) {
                val sub = Accent2.softer(title, on)
                assertEquals(title.copy(alpha = 1f), sub.copy(alpha = 1f))
                assertTrue("$title $on", (sub.alpha < title.alpha || read(title.copy(alpha = title.alpha * 0.96f), on!!) < 4.5f) && sub.alpha >= title.alpha * Accent2.SOFT - 0.003f)
                if (on == null) assertEquals(title.alpha * Accent2.SOFT, sub.alpha, 0.003f)
            }
    }

    @Test fun readsOnNeutralPages() {
        for (c in listOf(Dark2, Light2)) for (on in listOf(c.bg, c.surface, c.raised, c.fill.compositeOver(c.bg))) {
            assertTrue("${read(Accent2.softer(c.text), on)}", read(Accent2.softer(c.text), on) >= 4.5f)
            for (h in 0 until 360 step 5) if (on == c.bg) playing(h.toFloat(), c).let { assertTrue("playing row $h ${c.dark} ${read(Accent2.softer(it), on)}", read(Accent2.softer(it), on) >= 4.5f) }
        }
    }

    @Test fun readsOnEveryCoversField() {
        var least = 99f; var step = 0f
        for (c in listOf(Dark2, Light2)) for (argb in covers) {
            val field = Accent2.field(argb, c.dark)
            for ((title, on) in listOf(Accent2.title(field, c) to field, c.onField(field).text to field, c.onField(field).text to lighter(c, field).compositeOver(field), Accent2.reads(playing(Accent2.hue(argb), c), field, c.onField(field).text) to field)) {
                val sub = Accent2.softer(title, on)
                assertTrue("${c.dark} $argb ${read(sub, on)}", read(sub, on) >= 3.65f)
                least = minOf(least, read(sub, on)); step = maxOf(step, sub.alpha)
            }
            for (ink in listOf(Accent2.title(field, c), Accent2.softer(Accent2.title(field, c), field))) assertTrue("hero ${c.dark} $argb ${read(ink, field)}", read(ink, field) >= 3.65f)
        }
        println("SUBTEXT least $least most $step")
    }

    /** Now Playing over Melt and Colour flow: judged on what lies there, not on the album page's colour. */
    @Test fun readsOverTheCoversOwnColours() {
        val on = com.wetune.ui2.kit.HazeMath.LIGHTEST
        for (title in listOf(Dark2.text) + covers.map { NpLook.reads(Accent2.accent(Accent2.hue(it), true), on) })
            for (sub in listOf(Accent2.softer(title), Accent2.softer(title, on))) assertTrue("$title ${read(sub, on)}", read(title, on) >= 4.5f && read(sub, on) >= 4.5f)
    }

    /** The hero's title is the shared picker's colour: the hue of the cover's page, which is the cover's main one ([CoverTone.Hues]); a grey one's is the plain ink. */
    @Test fun heroTitleIsTheCoversMainColour() {
        for (c in listOf(Dark2, Light2)) {
            for (h in 0 until 360 step 10) {
                val foot = Color.hsl(h.toFloat(), 0.8f, 0.5f).toArgb()
                val ink = Accent2.title(Accent2.field(foot, c.dark), c).toArgb()
                val main = NpLook.mainHue(CoverTone.hues(IntArray(576) { foot }, foot))!!
                val off = Accent2.apart(ink, Accent2.accent(main, c.dark).toArgb())
                assertTrue("$h ${c.dark} $off", off < 21f || Color(ink).run { minOf(red, green, blue) > 0.8f }) // next to white where the hue wouldn't read
            }
            for (grey in listOf(Color.Black, Color.Gray, Color.White)) Accent2.field(grey.toArgb(), c.dark).let { assertEquals(c.onField(it).text, Accent2.title(it, c)) }
        }
        val headers = File("src/main/java/com/wetune/ui2/kit/Headers.kt").readText()
        assertEquals(3, Regex("heroInk\\(base\\)").findAll(headers).count()) // album, playlist, artist
        assertTrue(File("src/main/java/com/wetune/ui2/RecapPages.kt").readText().contains("heroInk(rememberFootTint(")) // the 10 most played
        for (f in listOf("CollectionScreen", "ImportScreen")) assertTrue(f, File("src/main/java/com/wetune/ui2/$f.kt").readText().contains(Regex("tint = rememberFootTint\\(")))
    }

    /** No row, tile or header gives its second line a grey of its own again. */
    @Test fun noFixedGreyUnderATitle() {
        val bad = File("src/main/java/com/wetune/ui2").walk().filter { it.extension == "kt" }.flatMap { f ->
            f.readLines().filter { Regex("""BasicText\((sub|body|line3?|detail|.*[aA]rtist)\b.*Type2\.secondary.*\.text[23]\b""").containsMatchIn(it) }.map { f.name + it.trim().take(60) }
        }.toList()
        assertEquals(emptyList<String>(), bad)
    }
}
