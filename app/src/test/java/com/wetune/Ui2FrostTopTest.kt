package com.wetune

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import com.wetune.ui.contrast
import com.wetune.ui2.Dark2
import com.wetune.ui2.kit.FROST_LIGHTEST
import org.junit.Assert.assertTrue
import org.junit.Test

/** The frosted Back and options buttons over a page's cover. */
class Ui2FrostTopTest {
    /** A white cover's frost goes no lighter than this, so the white icons stand out (3 : 1, WCAG for icons). */
    @Test fun iconsReadOnTheLightestFrost() {
        val c = Dark2.onRaised()
        for (ink in listOf(c.text, c.text2, c.text3)) contrast(ink.compositeOver(FROST_LIGHTEST), FROST_LIGHTEST).let { assertTrue("$it", it >= 3f) }
        assertTrue(contrast(Dark2.text, Color.White) < 3f) // what it guards against
    }
}
