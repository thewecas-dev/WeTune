package com.wetune

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import com.wetune.ui.CoverTone
import com.wetune.ui.contrast
import com.wetune.ui2.Accent2
import com.wetune.ui2.Dark2
import com.wetune.ui2.kit.CoverTail
import com.wetune.ui2.kit.Deepening
import com.wetune.ui2.kit.HazeMath
import com.wetune.ui2.kit.MeltMath
import com.wetune.ui2.kit.Mesh
import com.wetune.ui2.np.NpLook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

/** Now Playing's Gradient and Melt. */
class DeepBackgroundsTest {
    private val steps = listOf(0, 64, 128, 192, 255)
    private val shades = steps.flatMap { r -> steps.flatMap { g -> steps.map { b -> (0xFF shl 24) or (r shl 16) or (g shl 8) or b } } }
    private val n = 96
    private fun argb(c: Long) = c.toInt()
    /** [top] over a foot of [foot], with a [spot] in it. */
    private fun cover(top: Int, foot: Int, spot: Int) = IntArray(n * n) { i -> val x = i % n; val y = i / n
        if (hypot(x - n * 0.3f, y - n * 0.45f) < n * 0.18f) spot else if (y < n * 0.6f) top else foot }
    private fun clouds(px: IntArray) = MeltMath.clouds(px, n, n, Accent2.field(CoverTone.foot(px, n, n), dark = true))
    private fun light(argb: Int) = Mesh.lab(argb)[0]

    /** From the page's own colour, exactly, only ever deeper, in its own hue, and read on all the way. */
    @Test fun gradientSinksFromThePagesColour() {
        for (p in shades) {
            val page = Accent2.field(p, dark = true); val s = Deepening.stops(page); val c = NpLook.inks(Dark2, page)
            assertEquals(page, s.first())
            for ((a, b) in s.zipWithNext()) assertTrue(Integer.toHexString(p), light(b.toArgb()) <= light(a.toArgb()) + 0.004f)
            if (light(page.toArgb()) > 0.2f) assertTrue(light(s.last().toArgb()) < light(page.toArgb()) * 0.55f)
            if (!Accent2.greyish(page.toArgb()) && !Accent2.greyish(s[8].toArgb())) assertTrue("${Integer.toHexString(p)}: its hue", Accent2.apart(page.toArgb(), s[8].toArgb()) < 25f)
            for (on in s) assertTrue(Integer.toHexString(p), contrast(c.text, on) >= 4.5f && contrast(c.text2.compositeOver(on), on) >= 4.4f)
        }
    }

    /** Melt: the text reads on every light of it, alone and with the cover's own surface over it. */
    @Test fun meltReads() {
        val c = NpLook.inks(Dark2, HazeMath.LIGHTEST)
        for ((i, p) in shades.withIndex()) {
            val px = cover(p, shades[(i * 7 + 3) % shades.size], shades[(i * 31 + 11) % shades.size]); val m = clouds(px)
            for (q in m) assertTrue(Integer.toHexString(p), Color(q).luminance() <= HazeMath.LIGHTEST.luminance())
            if (i % 5 != 0) continue
            val s = CoverTail.SMALL; val f = CoverTail.room(px, s, s, CoverTail.EXT_OWN)
            for (y in f.over + 1 until f.rows step 2) for (x in 0 until s step 5) {
                val on = Color(f.px[y * s + x]).compositeOver(Color(m[(y - f.over) * MeltMath.W / s * MeltMath.W + x * MeltMath.W / s]))
                assertTrue("${Integer.toHexString(p)} ${contrast(c.text2.compositeOver(on), on)}", contrast(c.text, on) >= 4.5f && contrast(c.text2.compositeOver(on), on) >= 4.4f)
            }
        }
    }

    /** Never plain black under a cover with any colour in it, also where its foot is flat or black: soft lights, left to right and on the way down, and no step between them. */
    @Test fun meltHasShapesAllTheWay() {
        val covers = mapOf(
            "black foot" to cover(argb(0xFF000000), argb(0xFF000000), argb(0xFFE05A20)),
            "flat blue" to cover(argb(0xFF0C66B4), argb(0xFF0C66B4), argb(0xFF9AD0D8)),
            "white" to cover(argb(0xFFFFFFFF), argb(0xFFFFFFFF), argb(0xFFC01020)),
            "two halves" to IntArray(n * n) { if (it % n < n / 2) argb(0xFF2A5CC8) else argb(0xFF301030) },
        )
        for ((name, px) in covers) {
            val m = clouds(px); val w = MeltMath.W
            // what shows under a Full width cover once its own surface has gone: about 0.3 … 0.65 of the width down
            val seen = m.copyOfRange(w * w * 3 / 10, w * w * 65 / 100).map(::light)
            assertTrue("$name ${seen.max()} ${seen.min()}", seen.max() > 0.3f && seen.max() - seen.min() > 0.1f)
            for (y in 0 until MeltMath.H) for (x in 1 until w) assertTrue("$name: a step", kotlin.math.abs(light(m[y * w + x]) - light(m[y * w + x - 1])) < 0.045f)
        }
        for (p in shades) if (!Accent2.greyish(p)) assertTrue(Integer.toHexString(p), clouds(IntArray(n * n) { p }).all { light(it) > 0.15f }) // one flat colour has no shapes to take
    }

    /** A grey cover stays grey. */
    @Test fun meltInventsNoHue() {
        val r = java.util.Random(4)
        for (q in clouds(IntArray(n * n) { val v = (it / n * 2 + r.nextInt(6)).coerceIn(0, 255); (0xFF shl 24) or (v shl 16) or (v shl 8) or v })) Mesh.lab(q).let { (_, a, b) -> assertTrue(hypot(a, b) < 0.01f) }
    }
}
