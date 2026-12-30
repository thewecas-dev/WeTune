package com.wetune

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomizationMigrationTest {
    @Test fun seekBarsCutToFour() {
        assertEquals("wave", seekStyleMigration("wavy"))
        assertEquals("wave", seekStyleMigration("squiggly"))
        listOf("thin", "thick", "wave", "waves").forEach { assertEquals(it, seekStyleMigration(it)) }
        listOf("bars", "capsule", "auto", "gone").forEach { assertEquals("thick", seekStyleMigration(it)) }
    }

    @Test fun recordsMergeAndSquircleIsPlain() {
        assertEquals("record" to "centre", coverStyleMigration("disc"))
        assertEquals("record" to "edge", coverStyleMigration("vinyl"))
        assertEquals("record" to "sleeve", coverStyleMigration("record"))
        assertEquals("plain" to "centre", coverStyleMigration("squircle"))
        // then the cuts: the vinyl (edge) record becomes the centre one, the other styles Plain or Record
        assertEquals("centre", recordVariantMigration("edge"))
        assertEquals("sleeve", recordVariantMigration("sleeve"))
        assertEquals("record", coverCutMigration("cue"))
        listOf("polaroid", "glow", "tilt", "stack", "reflection").forEach { assertEquals("plain", coverCutMigration(it)) }
        listOf("plain", "record", "edge").forEach { assertEquals(it, coverCutMigration(it)) }
    }

    @Test fun aspectsCutToFour() {
        listOf("1:1", "3:4", "9:16", "fill").forEach { assertEquals(it, aspectMigration(it)) }
        assertEquals("9:16", aspectMigration("device"))
        listOf("4:5", "16:9", "original").forEach { assertEquals("1:1", aspectMigration(it)) }
    }

    @Test fun backgroundsCutToFive() {
        val kept = (com.wetune.ui.player.Backdrops + ("black" to "Midnight")).map { it.first }
        assertEquals(5, kept.map { com.wetune.ui2.np.NpLook.background(it) }.distinct().size) // each choice in Settings is its own background
        listOf("aurora", "sweep", "glow").forEach { assertEquals("flow", backgroundMigration(it)) }
        listOf("blur", "film", "frost", "blurdark", "stripes", "video").forEach { assertEquals("melt", backgroundMigration(it)) } // Blurred art went on 2026-12-30: its nearest
        assertTrue("the default", Regex("npBackground by Str\\(\"np2_background\", \"melt\"\\)").containsMatchIn(java.io.File("src/main/java/com/wetune/Settings.kt").readText()))
        listOf("tone", "halo", "spotlight", "edge").forEach { assertEquals("colour", backgroundMigration(it)) }
    }

    /** 2026-12-30: the old "Gradient" was one colour and is now Cover colour; the new Gradient has a key of its own, so neither a start, a backup nor a second run ever turns one into the other. */
    @Test fun theOldGradientIsCoverColour() {
        assertEquals("colour", backgroundMigration("gradient")) // saved by 1.6.0, or in its backup: at start and after a file is applied, the same function
        assertEquals("Cover colour", com.wetune.ui.player.Backdrops.first { it.first == backgroundMigration("gradient") }.second)
        for ((key, _) in com.wetune.ui.player.Backdrops + ("black" to "Midnight")) assertEquals(key, backgroundMigration(key)) // a later choice stays, however often it runs
        assertFalse("no choice may be saved as the old one", com.wetune.ui.player.Backdrops.any { it.first == "gradient" })
        assertEquals(listOf("Cover colour", "Gradient", "Melt", "Colour flow"), com.wetune.ui.player.Backdrops.map { it.second })
        val backup = parseSettingsJson(settingsJson(mapOf("np2_background" to "gradient")), mapOf("np2_background" to 's'))
        assertEquals("colour", backgroundMigration(backup["np2_background"] as String))
        assertEquals("melt", backgroundMigration(parseSettingsJson(settingsJson(mapOf("np2_background" to "blur")), mapOf("np2_background" to 's'))["np2_background"] as String))
    }

    @Test fun controlsKeepFourAndBlackCardIsClassic() {
        listOf("default", "tiles", "capsule", "pale").forEach { assertEquals(it, controlsMigration(it)) }
        assertEquals("default", controlsMigration("card"))
    }

    @Test fun lyricsCuts() {
        assertEquals("center", alignMigration("center"))
        assertEquals("start", alignMigration("end")); assertEquals("start", alignMigration("start"))
        assertEquals("accent", sungMigration("vibrant"))
        assertEquals("white", sungMigration("muted"))
        com.wetune.ui2.np.NpLook.INKS.forEach { (k, _) -> assertEquals(k, sungMigration(k)) }
        assertEquals("white", sungMigration("primary")) // Pale main colour looked white
        // the seek bar's old two, onto the shared list: its "cover" was the cover's main colour, not the blend
        assertEquals("seek", seekColorMigration("cover")); assertEquals("white", seekColorMigration("theme"))
        assertEquals("cover", sungMigration("gone"))
        // the title colour: never saved → the sung line's; saved → its own, cut like the sung line
        assertEquals("dominant", titleColorMigration(null, "dominant"))
        assertEquals("white", titleColorMigration("white", "accent"))
        assertEquals("accent", titleColorMigration("vibrant", "cover"))
        assertEquals("cover", titleColorMigration("gone", "white"))
        listOf("focus", "wipe", "bloom").forEach { assertEquals(it, lyricAnimMigration(it)) }
        assertEquals("focus", lyricAnimMigration("breath"))
        assertEquals("focus", lyricAnimMigration("classic"))
    }

    @Test fun screenChoicesCutToThree() {
        listOf("sleeps", "on", "30").forEach { assertEquals(it, screenCutMigration(it)) }
        listOf("15", "60", "120").forEach { assertEquals("30", screenCutMigration(it)) }
        assertEquals("sleeps", screenMigration(false, "30"))
        assertEquals("on", screenMigration(true, "0"))
    }

    @Test fun lookFollowsTheCover() {
        assertEquals("vinyl", lookMigration("record"))
        assertEquals("poster", lookMigration("edge"))
        assertEquals("studio", lookMigration("plain"))
    }

    @Test fun cardOnFromTheOldMaterial() {
        assertFalse(cardOnMigration("seamless", null, null))
        assertFalse(cardOnMigration("classic", "none", true))
        assertFalse(cardOnMigration("classic", "black", false))
        assertTrue(cardOnMigration("classic", "black", null))
        assertTrue(cardOnMigration("frost", null, null))
        assertTrue(cardOnMigration(null, null, null))
        assertFalse(cardOnMigration(null, null, false))
    }
}
