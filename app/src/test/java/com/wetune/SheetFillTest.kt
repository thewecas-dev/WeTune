package com.wetune

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import com.wetune.ui.contrast
import com.wetune.ui2.Accent2
import com.wetune.ui2.Colors2
import com.wetune.ui2.Dark2
import com.wetune.ui2.Light2
import com.wetune.ui2.frostTint
import com.wetune.ui2.kit.Mesh
import com.wetune.ui2.kit.NOTE_LIGHTEST
import com.wetune.ui2.kit.SheetFill
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/** Bottom sheets in their subject's own colour (2026-12-30, the user): as bright for every cover, in its hue, and everything on them reads. */
class SheetFillTest {
    private val covers = (0 until 360 step 5).flatMap { h -> listOf(0.2f, 0.5f, 1f).flatMap { s -> listOf(0.15f, 0.5f, 0.85f).map { l -> Color.hsl(h.toFloat(), s, l).toArgb() } } } + listOf(0xFFFFFFFF, 0xFF000000, 0xFF808080).map { it.toInt() }
    private fun chroma(c: Color) = Mesh.lab(c.toArgb()).let { hypot(it[1], it[2]) }
    private fun hue(c: Color) = Mesh.lab(c.toArgb()).let { Math.toDegrees(atan2(it[2], it[1]).toDouble()) }
    private fun apart(a: Color, b: Color) = abs((hue(a) - hue(b) + 540).mod(360.0) - 180)
    private fun solid(c: Color) = c.copy(alpha = 1f)
    private fun reads(at: String, ink: Color, on: Color, least: Float = 4.5f) = contrast(ink.compositeOver(on), on).let { assertTrue("$at $it", it >= least - 0.01f) }
    /** A page in the cover's own colour with only a ceiling on its brightness: a dark cover's is dark. */
    private fun capped(argb: Int) = Mesh.lab(argb).let { (l, a, b) -> Color(Mesh.lch(minOf(l, 0.5f), hypot(a, b), atan2(b, a))) }
    private val dim = (0 until 360 step 5).flatMap { h -> listOf(0.1f, 0.5f, 1f).flatMap { s -> listOf(0.02f, 0.05f, 0.1f).map { l -> Color.hsl(h.toFloat(), s, l).toArgb() } } } + 0xFF093050.toInt()
    private fun each(f: (at: String, c: Colors2, field: Color?) -> Unit) { for (c in listOf(Dark2, Light2)) for (argb in covers + listOf<Int?>(null)) { val field = argb?.let { Accent2.field(it, c.dark) }; f("dark=${c.dark} #${argb?.let(Integer::toHexString)}", c, field) }
        for (argb in covers + dim) f("capped #${Integer.toHexString(argb)}", Dark2, capped(argb)) }

    @Test fun theFrostedSheetsTilesAreQuieterThanTheAppsAndPressedStillShows() {
        for (c in listOf(Dark2, Light2)) {
            val s = c.inSheet()
            assertTrue(s.fill.alpha in 0.03f..c.fill.alpha * 0.7f)
            assertEquals(c.fillPressed, s.fillPressed)
            assertTrue(s.fillPressed.alpha >= 2f * s.fill.alpha)
            assertEquals(c.separator, s.separator)
        }
    }

    @Test fun asBrightForEveryCoverInItsOwnHue() = each { at, c, field ->
        val fill = solid(SheetFill.of(field, c.dark)); val l = Mesh.lab(fill.toArgb())[0]
        if (field == null) { assertTrue(at, chroma(fill) < 0.005f); return@each }
        assertTrue("$at $l", l in if (c.dark) 0.355f..0.425f else 0.895f..0.905f) // greys .36, colours .38, yellow up to .42
        if (chroma(field) > 0.04f && chroma(fill) > 0.03f) assertTrue("$at ${apart(fill, field)}", apart(fill, field) < 5) else if (chroma(field) < 0.008f) assertTrue(at, chroma(fill) < 0.01f)
    }

    /** A dark page still gives a coloured sheet, about as strong as a bright one of its hue; a near-black or grey one none, whatever hue its noise has. */
    @Test fun darkPagesKeepTheirColourAndBlackOnesStayNeutral() {
        fun fill(argb: Long) = solid(SheetFill.of(Color(argb), true))
        for (page in listOf(0xFF093050, 0xFF4A0A12, 0xFF0B3318, 0xFF33104A, 0xFF3A2400)) { val f = fill(page); assertTrue("${chroma(f)}", chroma(f) > 0.06f && apart(f, Color(page)) < 5) }
        for (page in listOf(0xFF000000, 0xFF030104, 0xFF0A0606, 0xFF0E0E10, 0xFF141210, 0xFF1C1C1C, 0xFF3D3D3D)) assertTrue("${chroma(fill(page))}", chroma(fill(page)) < 0.012f)
    }

    @Test fun yellowIsLighterAndStrongerThanTheRest() {
        fun fill(argb: Long) = solid(SheetFill.of(Accent2.field(argb.toInt(), true), true)).let { Mesh.lab(it.toArgb())[0] to chroma(it) }
        for (other in listOf(0xFF1565C0, 0xFF2E7D32, 0xFFC62828)) { assertTrue(fill(0xFFF8D25A).first > fill(other).first + 0.03f); assertTrue(fill(0xFFFF9800).first > fill(other).first + 0.01f) }
        assertTrue(fill(0xFFF8D25A).second > 0.085f)
    }

    /** Over the hardest page behind; the title, its lines and the captions on the sheet, the rows and their second lines on a group. */
    @Test fun allTextReads() = each { at, c, field ->
        val s = SheetFill.inks(c, field); val sheet = SheetFill.ground(field, c); val group = s.fill.compositeOver(sheet)
        val title = if (field == null) s.text else SheetFill.title(sheet, s)
        reads("title $at", title, sheet); reads("subtext $at", Accent2.softer(title, sheet.takeIf { field != null }), sheet)
        for (on in listOf(sheet, group)) for (ink in listOf(s.text, s.text2, s.text3)) reads("$ink $at", ink, on)
        reads("row's second line $at", Accent2.softer(s.text, group.takeIf { field != null }), group)
    }

    /** 2026-12-30, the user: the title was too weak in the cover's main colour. It is a light tint of the sheet's own hue, one strength for every cover, and its lines are its own colour, softer. */
    @Test fun theTitleIsALightTintOfTheSheet() {
        for (c in listOf(Dark2, Light2)) for (argb in covers + dim) {
            val at = "dark=${c.dark} #${Integer.toHexString(argb)}"
            val sheet = SheetFill.ground(Accent2.field(argb, c.dark), c); val title = SheetFill.title(sheet, c); val sub = Accent2.softer(title, sheet)
            val yellow = c.dark && Mesh.lab(sheet.toArgb())[0] > 0.44f // the lighter sheets: no ink has more there
            reads("title $at", title, sheet, if (yellow) 6f else 7f); reads("subtext $at", sub, sheet)
            assertEquals(title, sub.copy(alpha = 1f)); assertTrue(at, sub.alpha < 1f)
            if (title == c.text) assertTrue(at, chroma(sheet) < 0.03f)
            else assertTrue("$at ${apart(title, sheet)}", chroma(title) > 0.008f && (chroma(sheet) < 0.04f || apart(title, sheet) < 25))
        }
    }

    /** "Tap for Canvas" and the app's messages: plain frost over any picture, held down only where a bright one would drown the words. */
    @Test fun aNotesWordsReadOverAnyPicture() {
        for (behind in listOf(Color.White, Color.Black, Color(0xFFFFEB3B), Color(0xFF00E5FF), Color(0xFF808080), Color(0xFFC62828))) {
            val frost = frostTint(Dark2, null, 0f).compositeOver(behind)
            val on = Color(minOf(frost.red, NOTE_LIGHTEST.red), minOf(frost.green, NOTE_LIGHTEST.green), minOf(frost.blue, NOTE_LIGHTEST.blue)) // BlendMode.Darken
            reads("words on $behind", Dark2.text, on); reads("icon on $behind", Dark2.text2, on, 3f)
            if (behind == Color.Black) assertEquals(frost, on)
        }
    }

    @Test fun removeIsClearlyRedAndReads() = each { at, c, field ->
        val s = SheetFill.inks(c, field); val sheet = SheetFill.ground(field, c)
        val on = if (c.dark && field != null) SheetFill.sunk(sheet).compositeOver(sheet) else s.fill.compositeOver(sheet)
        val red = SheetFill.red(c, on)
        reads("red $at", red, on); reads("text beside it $at", s.text, on); reads("subtext beside it $at", Accent2.softer(s.text, on), on)
        assertTrue("$at ${chroma(red)} ${apart(red, c.liked)}", chroma(red) > 0.13f && apart(red, c.liked) < 6)
    }

    /** The page behind is under the 50 % dim: the sheet is clearly lighter than a page of its own colour. */
    @Test fun standsOutFromAPageOfItsOwnColour() = each { at, c, field ->
        val behind = field ?: c.bg
        val sheet = SheetFill.of(field, c.dark).compositeOver(frostTint(c, null, 0f).compositeOver(behind)); val page = Color.Black.copy(alpha = 0.5f).compositeOver(behind)
        val by = Mesh.lab(sheet.toArgb())[0] - Mesh.lab(page.toArgb())[0]
        assertTrue("$at $by", by > 0.05f)
    }

    /** The Look's other choice is another material: far more of the page shows through it, and it's calmer. */
    @Test fun frostedStaysClearlyDifferent() {
        for (c in listOf(Dark2, Light2)) for (argb in listOf(0xFFC62828, 0xFF1565C0, 0xFFF8D25A)) {
            val field = Accent2.field(argb.toInt(), c.dark)
            fun frosted(page: Color) = c.bg.copy(alpha = com.wetune.ui2.kit.SheetDims.FROST_DIM).compositeOver(frostTint(c, Accent2.pageOn(field, c.dark), 0f).compositeOver(page))
            fun coloured(page: Color) = SheetFill.of(field, c.dark).compositeOver(frostTint(c, null, 0f).compositeOver(page))
            fun shows(of: (Color) -> Color) = of(Color.White).green - of(Color.Black).green
            assertTrue("${shows(::frosted)} ${shows(::coloured)}", shows(::frosted) > 2.5f * shows(::coloured))
            assertTrue(chroma(coloured(c.bg)) > 2f * chroma(frosted(c.bg)))
        }
    }
}
