package com.wetune

import com.wetune.ui2.Accent2
import com.wetune.ui2.DownloadText
import com.wetune.ui2.SearchSections
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Round 3 (2026-12-11): the collection pages' field colour, downloads in progress, Search instead for. */
class Ui2RoundThreeTest {
    @Test fun downloadStatus() {
        assertEquals("Waiting", DownloadText.status(null))
        assertEquals("0%", DownloadText.status(0f))
        assertEquals("42%", DownloadText.status(0.425f))
        assertEquals("100%", DownloadText.status(1.3f))
    }

    @Test fun searchInsteadIsTheOriginalQuery() {
        assertEquals("anirud", SearchSections.instead("anirud", "anirudh"))
        assertNull(SearchSections.instead("anirudh", null)) // no spelling fix
        assertNull(SearchSections.instead("Anirudh", "anirudh")) // only the case differs
    }

    @Test fun fieldKeepsTheCoversOwnColour() {
        val grey = Accent2.field(0xFF808080.toInt(), dark = true)
        assertTrue(kotlin.math.abs(grey.red - grey.blue) < 0.01f) // grey art stays grey
        val red = Accent2.field(0xFFE01010.toInt(), dark = true)
        assertTrue(red.red > red.green * 2) // vivid art stays vivid
        assertTrue((red.red + red.green + red.blue) / 3 < 0.3f) // dark enough for white ink
        val light = Accent2.field(0xFFE01010.toInt(), dark = false)
        assertTrue((light.red + light.green + light.blue) / 3 > 0.75f) // light enough for dark ink
    }
}
