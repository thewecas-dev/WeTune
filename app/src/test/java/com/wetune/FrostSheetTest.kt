package com.wetune

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import com.wetune.ui.contrast
import com.wetune.ui2.Accent2
import com.wetune.ui2.Dark2
import com.wetune.ui2.Glass2
import com.wetune.ui2.Light2
import com.wetune.ui2.frostTint
import com.wetune.ui2.kit.SheetDims
import org.junit.Assert.assertTrue
import org.junit.Test

/** Frosted sheets (Look › Bottom sheet background): secondary ink keeps 4.5:1 over any page behind, any cover tint, both themes. */
class FrostSheetTest {
    @Test fun secondaryInkReadsOverAnyPage() {
        val pages = listOf(Color.White, Color.Black, Color(0xFF808080), Color(0xFFFFEB3B), Color(0xFF1565C0))
        for (c in listOf(Dark2, Light2)) for (page in pages) for (tint in (0 until 360 step 30).flatMap { listOf(Accent2.page(it.toFloat(), c.dark), Accent2.field(Color.hsl(it.toFloat(), 0.8f, 0.5f).toArgb(), c.dark)) } + listOf<Color?>(null)) {
            val sheet = c.bg.copy(alpha = SheetDims.FROST_DIM).compositeOver(frostTint(c, tint, 0f).compositeOver(page))
            val r = contrast(c.text2.compositeOver(sheet), sheet)
            assertTrue("dark=${c.dark} page=$page tint=$tint: $r", r >= 4.5f)
        }
    }

    /** The sheet's blur is clearly wider than the shared one, at the shared copy's size. */
    @Test fun sheetBlursMoreThanTheNavbar() {
        val px = 2.156f
        assertTrue(Glass2.smallRadius(Glass2.SHEET_BLUR * px, Glass2.FROST_SCALE) >= 1.5f * Glass2.smallRadius(Glass2.FROST_BLUR * px, Glass2.FROST_SCALE))
    }
}
