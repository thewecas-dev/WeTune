package com.wetune

import com.wetune.ui2.kit.HazeMath
import com.wetune.ui2.np.NpLook
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** T4 · Blurred backdrop: the Background mapping, the CPU blur and the contrast veil. */
class Ui2HazeTest {
    private fun solid(argb: Int, n: Int) = IntArray(n) { argb }

    @Test fun blurredArtIsTheDefaultAndT4() {
        assertEquals(NpLook.Background.Blur, NpLook.background("blur")) // Settings.npBackground defaults to "blur"
        assertTrue(NpLook.Background.Blur.haze)
        assertEquals(NpLook.Background.Blur, NpLook.background("frost")) // an old choice
    }

    @Test fun veilKeepsWhiteReadableOnBrightCovers() {
        for (c in listOf(0xFFFFFFFF.toInt(), 0xFFFFEE00.toInt(), 0xFF80C0FF.toInt(), 0xFF00FF00.toInt())) {
            val px = solid(c, 64 * 64)
            val v = HazeMath.veil(px, 64, 64, HazeMath.CONTROLS, HazeMath.VEIL_FOOT)
            assertTrue("contrast on ${Integer.toHexString(c)}", HazeMath.whiteContrast(HazeMath.dim(c, v)) >= HazeMath.CONTRAST)
            assertTrue(v < 1f)
        }
    }

    @Test fun veilNeverBelowItsFloorOnDarkCovers() {
        val v = HazeMath.veil(solid(0xFF101010.toInt(), 64 * 64), 64, 64, 0f, HazeMath.VEIL_FOOT)
        assertEquals(HazeMath.VEIL_FOOT, v, 0f)
    }

    @Test fun veilLooksOnlyAtTheControlsRows() {
        // bright top half, dark bottom half: the controls' veil stays at the floor, the whole picture's doesn't
        val px = IntArray(64 * 64) { if (it / 64 < 32) 0xFFFFFFFF.toInt() else 0xFF000000.toInt() }
        assertEquals(0.2f, HazeMath.veil(px, 64, 64, HazeMath.CONTROLS, 0.2f), 0f)
        assertTrue(HazeMath.veil(px, 64, 64, 0f, 0.2f) > 0.2f)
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

/** Gradient, Colour flow and the sheets (2026-12-15): the cover's mesh, its palette in OKLab and the contrast it keeps. */
class Ui2MeshTest {
    private val L = { c: Int -> com.wetune.ui2.kit.Mesh.lab(c)[0] }
    private val C = { c: Int -> com.wetune.ui2.kit.Mesh.lab(c).let { kotlin.math.hypot(it[1], it[2]) } }

    @Test fun paletteStaysInItsBandsAndNeverNeon() {
        for (c in listOf(0xFFFFFFFF.toInt(), 0xFF8ACE00.toInt(), 0xFFFF00FF.toInt(), 0xFF050505.toInt(), 0xFF336699.toInt())) {
            val p = com.wetune.ui2.kit.Mesh.palette(IntArray(16 * 16) { c }, 16, 16)
            assertEquals(4, p.size)
            p.forEach { assertTrue("L ${L(it)} on ${Integer.toHexString(c)}", L(it) in 0.18f..0.49f); assertTrue(C(it) <= 0.175f) }
            assertTrue(L(p[2]) < L(p[0])) // the muted anchor is the deepest
            com.wetune.ui2.kit.Mesh.palette(IntArray(16 * 16) { c }, 16, 16, dark = false).forEach { assertTrue(L(it) in 0.71f..0.94f) }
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
                val b = com.wetune.ui2.kit.Mesh.blobs(p, t)
                for (y in 55..100 step 5) for (x in 0..50 step 5) {
                    val px = com.wetune.ui2.kit.Mesh.pixel(p, b, x.toFloat(), y.toFloat(), 50f, 100f)
                    assertTrue(HazeMath.whiteContrast(androidx.compose.ui.graphics.Color(px)) >= HazeMath.CONTRAST)
                }
            }
        }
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
