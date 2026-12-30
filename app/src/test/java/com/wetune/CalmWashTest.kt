package com.wetune

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.wetune.ui2.Accent2
import com.wetune.ui2.Dark2
import com.wetune.ui2.Light2
import com.wetune.ui2.kit.Mesh
import com.wetune.ui2.washAt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2026-12-29, the user: the app's background took too much colour. A hint of the song's hue, just as dark whatever the cover. */
class CalmWashTest {
    private val covers = (0 until 360 step 5).flatMap { h -> listOf(0.03f, 0.08f, 0.2f, 0.5f, 0.8f).map { Color.hsl(h.toFloat(), 1f, it) } } + listOf(Color.White, Color.Black, Color.Gray)

    @Test fun asDarkForEveryCoverAndCloseToThePage() {
        for (c in listOf(Dark2, Light2)) {
            val page = Mesh.lab(c.bg.toArgb())[0]
            val seen = covers.map { washAt(Accent2.field(it.toArgb(), c.dark), c.bg) }.map { Mesh.lab(it.toArgb()) }
            assertTrue(seen.maxOf { it[0] } - seen.minOf { it[0] } < 0.012f)
            for (s in seen) { assertTrue("${s[0]}", kotlin.math.abs(s[0] - page) < 0.06f); assertTrue(kotlin.math.hypot(s[1], s[2]) < 0.03f) }
            if (c.dark) assertTrue(seen.all { it[0] < 0.21f })
        }
    }

    @Test fun keepsTheHueAndGreyStaysGrey() {
        for (c in listOf(Dark2, Light2)) for (h in 0 until 360 step 15) {
            val field = Accent2.field(Color.hsl(h.toFloat(), 1f, 0.5f).toArgb(), c.dark)
            val (_, a, b) = Mesh.lab(field.toArgb()); val (_, x, y) = Mesh.lab(washAt(field, c.bg).toArgb())
            assertTrue("$h", a * x + b * y > 0.8f * kotlin.math.hypot(a, b) * kotlin.math.hypot(x, y))
        }
        for (g in listOf(Color.White, Color.Black, Color.Gray, Color(0xFF0E0E10), Color(0xFF828486), Color(0xFFF4F4F1))) washAt(Accent2.field(g.toArgb(), true), Dark2.bg).let { assertEquals(it.red, it.green, 0.01f); assertEquals(it.green, it.blue, 0.012f) }
    }
}
