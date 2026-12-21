package com.wetune

import com.wetune.ui2.SettingsText
import org.junit.Assert.assertEquals
import org.junit.Test

class Ui2SettingsTest {
    @Test fun sizes() {
        assertEquals("0 MB", SettingsText.size(0))
        assertEquals("512 MB", SettingsText.size(512L shl 20))
        assertEquals("1.5 GB", SettingsText.size(1536L shl 20))
    }

    @Test fun toggledAddsAndRemoves() {
        assertEquals("TAMIL", SettingsText.toggled("", "TAMIL"))
        assertEquals("TAMIL,HANGUL", SettingsText.toggled("TAMIL", "HANGUL"))
        assertEquals("HANGUL", SettingsText.toggled("TAMIL,HANGUL", "TAMIL"))
    }

    @Test fun orderKeepsSavedThenAppendsNewAndDropsUnknown() {
        val all = listOf("A", "B", "C")
        assertEquals(all, SettingsText.order("", all))
        assertEquals(listOf("C", "A", "B"), SettingsText.order("C,X,A", all))
    }

    @Test fun movedClampsAtTheEnds() {
        val l = listOf("A", "B", "C")
        assertEquals(listOf("B", "A", "C"), SettingsText.moved(l, 1, -1))
        assertEquals(listOf("A", "C", "B"), SettingsText.moved(l, 1, 1))
        assertEquals(l, SettingsText.moved(l, 2, 1))
        assertEquals(l, SettingsText.moved(l, 0, -1))
    }

    @Test fun romanSummary() {
        val s = listOf("TAMIL" to "Tamil", "DEVANAGARI" to "Hindi, Marathi (Devanagari)", "GURMUKHI" to "Punjabi (Gurmukhi)")
        assertEquals("None", SettingsText.romanSummary("", s))
        assertEquals("Hindi", SettingsText.romanSummary("DEVANAGARI", s))
        assertEquals("Punjabi", SettingsText.romanSummary("GURMUKHI", s))
        assertEquals("2 languages", SettingsText.romanSummary("TAMIL,GURMUKHI", s))
    }
}
