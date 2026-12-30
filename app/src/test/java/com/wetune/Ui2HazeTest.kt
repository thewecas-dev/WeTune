package com.wetune

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import com.wetune.ui.CoverTone
import com.wetune.ui.contrast
import com.wetune.ui2.Accent2
import com.wetune.ui2.Dark2
import com.wetune.ui2.kit.Deepening
import com.wetune.ui2.kit.HazeMath
import com.wetune.ui2.kit.MeltMath
import com.wetune.ui2.kit.Mesh
import com.wetune.ui2.np.NpLook
import com.wetune.ui2.np.NpStyleLook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Now Playing's backgrounds: that each reads and looks its own; the CPU blur. */
class Ui2HazeTest {
    private fun solid(argb: Int, n: Int) = IntArray(n) { argb }

    private val shades = listOf(0, 64, 128, 192, 255).let { s -> s.flatMap { r -> s.flatMap { g -> s.map { b -> (0xFF shl 24) or (r shl 16) or (g shl 8) or b } } } }

    /** The inks and the buttons on the lightest of Melt and Colour flow, over every page colour. */
    @Test fun itsInksAndButtonsRead() {
        val on = HazeMath.LIGHTEST; val c = NpLook.inks(Dark2, on)
        assertTrue(contrast(c.text, on) >= 4.5f && contrast(c.text2.compositeOver(on), on) >= 4.5f)
        val stub = java.lang.reflect.Proxy.newProxyInstance(javaClass.classLoader, arrayOf(androidx.compose.ui.graphics.ImageBitmap::class.java)) { _, _, _ -> null } as androidx.compose.ui.graphics.ImageBitmap
        for (p in shades) {
            val page = Accent2.field(p, dark = true); val h = com.wetune.ui2.kit.Haze(stub, Color(p), field = page)
            assertEquals(page, NpStyleLook.rise(NpLook.Background.Colour, h.field))
            for (bg in listOf(NpLook.Background.Melt, NpLook.Background.Flow)) for (down in listOf(false, true)) {
                for (b in listOf(com.wetune.ui2.np.B3.fill(down, on), NpStyleLook.badge(NpStyleLook.rise(bg, h.field))).map { it.compositeOver(on) }) {
                    assertTrue("${Integer.toHexString(p)}: ${contrast(Dark2.text, b)}", contrast(Dark2.text, b) >= 4.5f)
                    assertTrue(b.luminance() > on.luminance() * 0.9f) // never a dark, sunken one
                }
            }
        }
    }

    /** One cover: behind the controls no two backgrounds look alike; Cover colour is the album page's, Midnight black. */
    @Test fun eachBackgroundLooksItsOwn() {
        val n = 64
        val covers = listOf(
            IntArray(n * n) { if (it % n < n / 2) 0xFF2A5CC8.toInt() else 0xFFE05A9A.toInt() }, // blue and pink
            IntArray(n * n) { if (it / n < n / 2) 0xFF60B0E8.toInt() else 0xFFFFE0A0.toInt() }, // sky over sand
            IntArray(n * n) { if ((it % n - n / 2) * (it % n - n / 2) + (it / n - n / 2) * (it / n - n / 2) < n * n / 8) 0xFFC01020.toInt() else 0xFFFCFCFC.toInt() }, // red on white
            IntArray(n * n) { if (it / n < n / 3) 0xFF0C5088.toInt() else 0xFF06182C.toInt() }, // a dark one
        )
        for ((i, px) in covers.withIndex()) {
            val page = Accent2.field(CoverTone.foot(px, n, n), dark = true).toArgb()
            val melt = MeltMath.clouds(px, n, n, Color(page)); val deep = Deepening.stops(Color(page)); val flow = Mesh.flowing(CoverTone.hues(px, CoverTone.foot(px, n, n)), Mesh.palette(px, n, n), px)
            val spots = (55..95 step 8).flatMap { y -> (5..95 step 15).map { x -> x / 100f to y / 100f } } // the controls' part of the screen
            fun melt(x: Float, y: Float) = melt[((y - 0.55f) / 0.45f * MeltMath.W).toInt() * MeltMath.W + (x * MeltMath.W).toInt()] // from under a Full width cover
            fun flow(x: Float, y: Float, t: Float) = Mesh.pixel(flow, Mesh.blobs(flow, t), x * 45f, y * 100f, 45f, 100f)
            val looks = mapOf<String, (Float, Float) -> Int>("Cover colour" to { _, _ -> page }, "Gradient" to { _, y -> deep[((y - 0.55f) / 0.45f * (deep.size - 1)).toInt()].toArgb() }, "Melt" to ::melt, "Flow" to { x, y -> flow(x, y, 0f) }, "Midnight" to { _, _ -> 0xFF000000.toInt() })
            fun far(a: Int, b: Int): Float { val p = Mesh.lab(a); val q = Mesh.lab(b); return kotlin.math.sqrt((0..2).map { (p[it] - q[it]) * (p[it] - q[it]) }.sum()) }
            for ((a, fa) in looks) for ((b, fb) in looks) if (a < b) spots.map { (x, y) -> far(fa(x, y), fb(x, y)) }.average().let { assertTrue("$i $a $b: $it", it >= 0.035) }
            (1..12).maxOf { t -> spots.maxOf { (x, y) -> far(flow(x, y, 0f), flow(x, y, t * 2f)) } }.let { assertTrue("$i: it moves $it", it >= 0.03f) }
        }
    }

    @Test fun blurSpreadsAndKeepsSolids() {
        assertTrue(HazeMath.blur(solid(0xFF336699.toInt(), 16 * 16), 16, 16).all { it == 0xFF336699.toInt() })
        val dot = IntArray(16 * 16).also { it.fill(0xFF000000.toInt()); it[8 * 16 + 8] = 0xFFFFFFFF.toInt() }
        val out = HazeMath.blur(dot, 16, 16)
        assertTrue(out[8 * 16 + 8] and 0xFF < 255)
        assertTrue(out[8 * 16 + 10] and 0xFF > 0)
    }

    @Test fun averageOfTwoHalves() {
        val px = IntArray(4) { if (it < 2) 0xFFFF0000.toInt() else 0xFF0000FF.toInt() }
        assertEquals(0xFF7F007F.toInt(), HazeMath.average(px))
    }
}

/** Colour flow (2026-12-15): the cover's mesh, its palette in OKLab and the contrast it keeps. */
class Ui2MeshTest {
    private val L = { c: Int -> com.wetune.ui2.kit.Mesh.lab(c)[0] }
    private val C = { c: Int -> com.wetune.ui2.kit.Mesh.lab(c).let { kotlin.math.hypot(it[1], it[2]) } }

    @Test fun paletteStaysInItsBandsAndNeverNeon() {
        for (c in listOf(0xFFFFFFFF.toInt(), 0xFF8ACE00.toInt(), 0xFFFF00FF.toInt(), 0xFF050505.toInt(), 0xFF336699.toInt())) {
            val p = com.wetune.ui2.kit.Mesh.palette(IntArray(16 * 16) { c }, 16, 16)
            assertEquals(4, p.size)
            p.forEach { assertTrue("L ${L(it)} on ${Integer.toHexString(c)}", L(it) in 0.18f..0.49f); assertTrue(C(it) <= 0.175f) }
            assertTrue(L(p[2]) < L(p[0])) // the muted anchor is the deepest
        }
    }

    @Test fun vibrantAndFootFollowTheCover() {
        // mostly grey, a strong red patch, a calm blue foot: the vibrant pick is the red, the foot blue
        val w = 16; val h = 16
        val px = IntArray(w * h) { i -> val y = i / w; val x = i % w; if (y >= 12) 0xFF304070.toInt() else if (x < 8 && y < 8) 0xFFE02020.toInt() else 0xFF808080.toInt() }
        val p = com.wetune.ui2.kit.Mesh.palette(px, w, h)
        assertTrue(p[1] shr 16 and 0xFF > p[1] and 0xFF) // red
        assertTrue(p[3] and 0xFF > p[3] shr 16 and 0xFF) // blue
    }

    @Test fun whiteReadsOverTheControlsOnEveryCover() {
        for (c in listOf(0xFFFFFFFF.toInt(), 0xFFFFEE00.toInt(), 0xFF80C0FF.toInt(), 0xFF00FF00.toInt())) {
            val p = com.wetune.ui2.kit.Mesh.palette(IntArray(16 * 16) { c }, 16, 16)
            for (t in listOf(0f, 7f, 13f)) {
                for (y in 55..100 step 5) for (x in 0..50 step 5) {
                    val f = Mesh.flowing(CoverTone.hues(IntArray(16) { c }, c), p, IntArray(16) { c })
                    val on = Color(Mesh.pixel(f, Mesh.blobs(f, t), x.toFloat(), y.toFloat(), 50f, 100f))
                    assertTrue("${Integer.toHexString(c)} $on", on.luminance() <= HazeMath.LIGHTEST.luminance())
                }
            }
        }
    }

    /** Colour flow drifts through colours that are there to see (2026-12-29, the user: a strong red under a nearly colourless cover). */
    @Test fun flowKeepsToTheCoversColours() {
        val n = 64; val r = java.util.Random(9)
        fun near(a: Int, b: Int) = Accent2.apart(a, b) < 30f
        val red = CoverTone.Hues(listOf(Color(0xFFE08585))) // a hue read out of a black's noise
        // a black with noise, a warm white shape and a little dim brown floor; and white all over
        val dark = IntArray(n * n) { val y = it / n; val x = it % n; if (y in 20..40 && x in 10..50) 0xFFC8BEB0.toInt() else if (y > 56 && x < 16) 0xFF20160F.toInt() else { val ch = { 3 + r.nextInt(5) }; (0xFF shl 24) or (ch() shl 16) or (ch() shl 8) or ch() } }
        for (px in listOf(dark, IntArray(n * n) { 0xFFFDFCFA.toInt() })) for (hues in listOf(red, CoverTone.hues(px, CoverTone.foot(px, n, n)))) for (c in Mesh.flowing(hues, Mesh.palette(px, n, n), px)) assertTrue(Integer.toHexString(c), C(c) < 0.03f)
        // two colours stay two, as rich as ever; a small strong spot on grey still counts, a navy is a colour
        val blue = 0xFF2A5CC8.toInt(); val pink = 0xFFE05A9A.toInt(); val two = IntArray(n * n) { if (it % n < n / 2) blue else pink }
        val f = Mesh.flowing(CoverTone.hues(two, CoverTone.foot(two, n, n)), Mesh.palette(two, n, n), two)
        for (c in listOf(blue, pink)) assertTrue(Integer.toHexString(c), f.any { near(it, c) && C(it) >= 0.08f })
        fun shown(c: Int, px: IntArray) = Mesh.lab(c).let { Mesh.shown(px, it[1], it[2]) }
        assertTrue(shown(0xFFC01020.toInt(), IntArray(n * n) { if (it / n < 8 && it % n < 8) 0xFFC01020.toInt() else 0xFF606060.toInt() }) > 0.4f)
        assertEquals(1f, shown(0xFF141E3C.toInt(), IntArray(n * n) { 0xFF141E3C.toInt() }), 0f)
    }

    @Test fun flowMovesAndBreathesWithinItsAmplitude() {
        val p = intArrayOf(0xFF402030.toInt(), 0xFF603020.toInt(), 0xFF101010.toInt(), 0xFF202040.toInt())
        val a = com.wetune.ui2.kit.Mesh.blobs(p, 0f); val b = com.wetune.ui2.kit.Mesh.blobs(p, 5f)
        assertTrue(a.indices.all { a[it].x != b[it].x || a[it].y != b[it].y }) // every blob moves
        for (t in 0..60) com.wetune.ui2.kit.Mesh.blobs(p, t.toFloat()).forEachIndexed { i, bl ->
            assertTrue(kotlin.math.abs(bl.x - a[i].x) <= 2 * com.wetune.ui2.kit.Mesh.AMP + 1e-4f)
            assertTrue(kotlin.math.abs(bl.r / a[i].r - 1f) <= com.wetune.ui2.kit.Mesh.BREATH + 1e-4f)
        }
    }

    @Test fun blurRadiusFollowsTheScreen() {
        assertTrue(HazeMath.RADIUS >= 1)
        // sigma on a phone room (1113 dp tall, zoomed) lands near the target, so the reach (2 sigma) is 60–90 dp
        val sigmaDp = kotlin.math.sqrt((HazeMath.RADIUS * (HazeMath.RADIUS + 1)).toFloat()) * 1113f * HazeMath.ZOOM / HazeMath.PX
        assertTrue("sigma $sigmaDp", 2 * sigmaDp in 60f..90f)
        assertTrue(HazeMath.ZOOM in 1.2f..1.4f)
    }
}
