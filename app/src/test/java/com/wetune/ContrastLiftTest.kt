package com.wetune

import androidx.compose.ui.graphics.Color
import com.wetune.ui.contrast
import com.wetune.ui.liftToContrast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContrastLiftTest {
    private val card = Color(0xFF1C1C22)

    @Test fun darkHueIsLiftedToReadable() {
        val lifted = liftToContrast(Color(0xFF2030A0), card, Color.White)
        assertTrue(contrast(lifted, card) >= 4.5f)
        assertTrue(contrast(lifted, card) < 5f) // the least lift, not plain white
    }

    @Test fun readableHueIsKept() = assertEquals(Color(0xFFFFD27A), liftToContrast(Color(0xFFFFD27A), card, Color.White))

    @Test fun unreachableFallsBackToPlainInk() = assertEquals(Color.White, liftToContrast(Color(0xFFB0B0B0), Color(0xFFC0C0C0), Color.White))
}
