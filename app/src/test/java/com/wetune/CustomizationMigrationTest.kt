package com.wetune

import org.junit.Assert.assertEquals
import org.junit.Test

class CustomizationMigrationTest {
    @Test fun wavyAndSquigglyBecomeWave() {
        assertEquals("wave", seekStyleMigration("wavy"))
        assertEquals("wave", seekStyleMigration("squiggly"))
        assertEquals("bars", seekStyleMigration("bars"))
        assertEquals("auto", seekStyleMigration("gone"))
    }

    @Test fun recordsMergeAndSquircleIsSmoothPlain() {
        assertEquals(Triple("record", "centre", false), coverStyleMigration("disc"))
        assertEquals(Triple("record", "edge", false), coverStyleMigration("vinyl"))
        assertEquals(Triple("record", "sleeve", false), coverStyleMigration("record"))
        assertEquals(Triple("plain", "centre", true), coverStyleMigration("squircle"))
        assertEquals(Triple("polaroid", "centre", false), coverStyleMigration("polaroid"))
    }

    @Test fun cardOffIsTintNone() {
        assertEquals("none", cardTintMigration(false, "black"))
        assertEquals("black", cardTintMigration(true, "black"))
    }

    @Test fun shadowOffIsZero() {
        assertEquals(0, shadowMigration(false, 70))
        assertEquals(70, shadowMigration(true, 70))
        assertEquals(100, shadowMigration(true, 140))
    }

    @Test fun keepOnAndStandbyAfterBecomeOneChoice() {
        assertEquals("sleeps", screenMigration(false, "30"))
        assertEquals("60", screenMigration(true, "60"))
        assertEquals("on", screenMigration(true, "0"))
    }
}
