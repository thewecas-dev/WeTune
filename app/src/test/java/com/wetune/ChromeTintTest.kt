package com.wetune

import androidx.compose.ui.graphics.toArgb
import com.wetune.ui.contrast
import com.wetune.ui2.*
import com.wetune.ui2.kit.Mesh
import org.junit.Assert.*
import org.junit.Test

/** 2026-12-24, the user: the chrome's cover tint was too much. It keeps the hue at about half the colour. */
class ChromeTintTest {
    private fun chroma(c: androidx.compose.ui.graphics.Color) = Mesh.lab(c.toArgb()).let { kotlin.math.hypot(it[1], it[2]) }

    @Test fun accentInkIsCalmerAndStillReads() {
        for (c in listOf(Dark2, Light2)) for (h in 0..345 step 15) {
            val full = Accent2.accent(h.toFloat(), c.dark)
            val calm = Tint.calm(full, c.text)!!
            assertTrue("$h", chroma(calm) < chroma(full) * 0.7f)
            assertTrue("$h", contrast(calm, c.bg) >= 4.5f)
            val off = kotlin.math.abs(Accent2.hue(calm.toArgb()) - Accent2.hue(full.toArgb())).let { minOf(it, 360f - it) }
            assertTrue("$h $off", off < 20f) // the hue stays
        }
    }

    @Test fun theFrostKeepsHalfTheTint() {
        for (c in listOf(Dark2, Light2)) for (h in 0..345 step 15) {
            val page = Accent2.page(h.toFloat(), c.dark)
            val pane = frostTint(c, page, 0f)
            assertEquals(if (c.dark) Glass2.TINT_ALPHA else Glass2.TINT_ALPHA_LIGHT, pane.alpha, 0.01f)
            assertTrue("$h", chroma(pane.copy(alpha = 1f)) < chroma(page) * 0.7f)
        }
        assertNull(Tint.calm(null, Dark2.frost))
    }
}
