package com.wetune

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import com.wetune.ui.Dark
import com.wetune.ui.Light
import com.wetune.ui.SURFACE_MIN_STEP
import com.wetune.ui.frostTint
import com.wetune.ui.glassTint
import org.junit.Assert.assertTrue
import org.junit.Test

/** Surfaces never vanish: at any tint, in both themes, a surface stays a visible step off what it sits on. */
class SurfaceRecipeTest {
    private fun step(fill: Color, base: Color): Float {
        val o = fill.compositeOver(base)
        return (kotlin.math.abs(o.red - base.red) + kotlin.math.abs(o.green - base.green) + kotlin.math.abs(o.blue - base.blue)) / 3f
    }

    @Test fun everySurfaceStepsOffItsBase() {
        for (c in listOf(Dark, Light)) for (pct in 0..100) {
            val t = pct / 100f
            val frost = frostTint(c.frost, c.dark, t)
            val sheet = frost.compositeOver(c.bg)
            val card = glassTint(c.bg, c.dark, t).compositeOver(c.bg)
            val cases = mapOf(
                "frost on page" to step(frost, c.bg),
                "glass on page" to step(glassTint(c.bg, c.dark, t), c.bg),
                "glass on sheet" to step(glassTint(sheet, c.dark, t), sheet),
                "glass on glass" to step(glassTint(card, c.dark, t), card),
            )
            cases.forEach { (what, s) -> assertTrue("$what, dark=${c.dark}, tint=$pct: $s", s >= SURFACE_MIN_STEP) }
        }
    }
}
