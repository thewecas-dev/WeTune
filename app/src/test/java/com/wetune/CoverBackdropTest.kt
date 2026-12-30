package com.wetune

import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import com.wetune.ui.CoverTone
import com.wetune.ui.contrast
import com.wetune.ui2.Accent2
import com.wetune.ui2.kit.Mesh
import com.wetune.ui2.kit.glowPaints
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

/** A page wears its cover's backdrop (2026-12-29, the user: "i want the background to match with the cover, not just take some color and use it"). */
class CoverBackdropTest {
    private val red = 0xFFBB151A.toInt(); private val sky = 0xFF539ED5.toInt(); private val skin = 0xFFD8A080.toInt(); private val black = 0xFF101012.toInt()

    /** A drawn cover [n] wide; [at] gets the place, 0..1. */
    private fun foot(n: Int = 48, at: (x: Float, y: Float) -> Int) = CoverTone.foot(IntArray(n * n) { at((it % n + 0.5f) / n, (it / n + 0.5f) / n) }, n, n)
    private fun off(a: Int, b: Int): Float { val p = Mesh.lab(a); val q = Mesh.lab(b); return hypot(hypot(p[0] - q[0], p[1] - q[1]), p[2] - q[2]) }
    private fun near(want: Int, got: Int) = assertTrue("#%06X, not #%06X".format(got and 0xFFFFFF, want and 0xFFFFFF), off(want, got) < 0.04f)

    @Test fun aPersonAtTheFootOfARedWall() = near(red, foot { x, y -> if (x in 0.2f..0.8f && y > 0.75f) black else if (x in 0.25f..0.75f && y > 0.3f) skin else red })

    @Test fun aRedFigureUnderASky() = near(sky, foot { x, y -> if (x in 0.25f..0.75f && y > 0.4f) 0xFFD02020.toInt() else sky })

    @Test fun blackWhiteAndGreyStayThemselves() {
        for (c in listOf(0xFF000000, 0xFFFFFFFF, 0xFF808080).map { it.toInt() }) assertEquals(c, foot { _, _ -> c })
        for (c in listOf(0xFF000000, 0xFFFFFFFF, 0xFF808080).map { it.toInt() }) for (dark in listOf(true, false)) Accent2.field(c, dark).let { assertTrue("$it", maxOf(it.red, it.green, it.blue) - minOf(it.red, it.green, it.blue) < 0.01f) }
        for (c in listOf(0xFF000000, 0xFF0E0E10, 0xFF3D3D3D).map { it.toInt() }) assertEquals(c, Accent2.field(c, dark = true).toArgb()) // black stays black
        assertEquals(Accent2.field(0xFFFFFFFF.toInt(), dark = true), Accent2.field(0xFF808080.toInt(), dark = true)) // white and light grey: one deep grey
    }

    /** One of the two, never the muddy colour between them. */
    @Test fun twoHalvesGiveOneOfThem() {
        val blue = 0xFF2050C0.toInt(); val orange = 0xFFE08020.toInt()
        for (got in listOf(foot { x, _ -> if (x < 0.5f) blue else orange }, foot { _, y -> if (y < 0.5f) blue else orange })) assertTrue("#%06X".format(got), minOf(off(got, blue), off(got, orange)) < 0.04f)
    }

    @Test fun aThumbnailGivesTheSame() {
        fun at(n: Int) = foot(n) { x, y -> if (x in 0.25f..0.75f && y > 0.35f) skin else if (y > 0.9f) black else sky }
        for (n in listOf(96, 120, 226, 544)) assertTrue("$n", off(at(48), at(n)) < 0.02f)
    }

    /** 2026-12-30, the user: "a limit on how bright it can go; when the cover is dark or dim it matches the colour exactly": nothing is lifted, nothing passes the limit, white reads, and the hue stays the cover's. */
    @Test fun aDarkCoversPageIsItsColourAndABrightOneComesDown() {
        var same = 0; var down = 0
        everyColour { c, at ->
            val l = Mesh.lab(c)[0]; val page = Accent2.field(c, dark = true); val seen = Mesh.lab(page.toArgb())[0]
            if (l <= 0.359f) assertEquals(at, c, page.toArgb()) // dark or dim: exactly
            if (page.toArgb() == c) same++ else { down++; assertTrue("$at $l $seen", seen < l && seen > 0.357f) }
            assertTrue("$at $seen", seen <= 0.443f && (chroma(c) > 0.01f || seen <= 0.363f)) // the limit; white and grey: a step deeper
            assertTrue("$at ${contrast(Color.White, page)}", contrast(Color.White, page) >= 4.5f)
            keepsHue(at, c, page)
        }
        assertTrue("$same $down", same > 500 && down > 500)
        fun grey(v: Int) = Mesh.lab(Accent2.field(Color(v, v, v).toArgb(), dark = true).toArgb())[0]
        for (v in 1..255) assertTrue("$v", grey(v) >= grey(v - 1)) // a mid-grey cover's page is never brighter than a white one's
    }

    /** The light theme mirrors it: a pale cover's page is its colour, a darker one comes up to the same lightness, a strong one calmer; dark ink reads. */
    @Test fun theLightThemesPagesAreNeverDark() = everyColour { c, at ->
        val l = Mesh.lab(c)[0]; val page = Accent2.field(c, dark = false); val seen = Mesh.lab(page.toArgb())[0]
        assertTrue("$at $seen", seen in 0.867f..0.933f)
        if (l in 0.905f..0.925f && chroma(c) in 0.03f..0.07f) assertTrue(at, off(c, page.toArgb()) < 0.01f)
        assertTrue("$at ${contrast(com.wetune.ui2.Light2.text, page)}", contrast(com.wetune.ui2.Light2.text, page) >= 11f)
        keepsHue(at, c, page)
    }

    /** An artist's blurred photo behind the round one takes the page's hue, and its limit too: a white wall made the top of the page nearly white. A dark photo's glow stays as it was. */
    @Test fun theArtistsGlowIsNeverBrighterThanAPageMayBe() = everyColour { c, at ->
        val page = Accent2.field(c, dark = true); val most = Mesh.lab(Accent2.brightest(page).toArgb())[0]
        assertTrue("$at $most", most <= 0.443f)
        for (photo in listOf(1f, 0.8f, 0.5f, 0.1f)) {
            fun after(paints: List<Pair<Color, BlendMode>>) = paints.fold(Color(photo, photo, photo)) { on, (with, how) -> paint(on, with, how) }
            val shown = Mesh.lab(after(glowPaints(page)).toArgb())[0]
            assertTrue("$at $photo $shown", shown <= most + 0.005f)
            if (photo == 0.1f && page.luminance() > 0.02f) assertTrue(at, off(after(glowPaints(page).take(1)).toArgb(), after(glowPaints(page)).toArgb()) < 0.015f)
        }
    }

    /** What the two blend modes of the glow do, by the W3C compositing rules. */
    private fun paint(on: Color, with: Color, how: BlendMode): Color {
        if (how == BlendMode.Darken) return Color(minOf(on.red, with.red), minOf(on.green, with.green), minOf(on.blue, with.blue))
        check(how == BlendMode.Color)
        fun lum(v: List<Float>) = 0.3f * v[0] + 0.59f * v[1] + 0.11f * v[2]
        val s = listOf(with.red, with.green, with.blue); val l = lum(listOf(on.red, on.green, on.blue)); val v = s.map { it + l - lum(s) }
        val lo = v.min(); val hi = v.max()
        return v.map { if (lo < 0f) l + (it - l) * l / (l - lo) else it }.map { if (hi > 1f) l + (it - l) * (1f - l) / (hi - l) else it }.map { it.coerceIn(0f, 1f) }.let { Color(it[0], it[1], it[2]) }
    }

    private fun everyColour(f: (c: Int, at: String) -> Unit) { for (h in 0 until 360 step 5) for (s in listOf(0f, 0.05f, 0.2f, 0.5f, 1f)) for (l in 0..20) f(Color.hsl(h.toFloat(), s, l / 20f).toArgb(), "$h $s ${l / 20f}") }
    private fun hue(argb: Int) = Mesh.lab(argb).let { Math.toDegrees(kotlin.math.atan2(it[2], it[1]).toDouble()) }
    private fun chroma(argb: Int) = Mesh.lab(argb).let { hypot(it[1], it[2]) }
    private fun keepsHue(at: String, c: Int, page: Color) {
        if (chroma(c) > 0.04f) assertTrue("$at ${hue(c)} ${hue(page.toArgb())}", kotlin.math.abs((hue(c) - hue(page.toArgb()) + 540).mod(360.0) - 180) < 4) // 8-bit steps turn a weak one a little
        else if (chroma(c) < 0.01f) assertTrue(at, chroma(page.toArgb()) < 0.011f)
    }
}
