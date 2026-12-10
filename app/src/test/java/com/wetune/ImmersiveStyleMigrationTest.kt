package com.wetune

import org.junit.Assert.assertEquals
import org.junit.Test

class ImmersiveStyleMigrationTest {
    @Test fun floatingPillAndCornerStackStay() {
        assertEquals("pill", immersiveStyleMigration("pill"))
        assertEquals("pill", immersiveStyleMigration("capsule"))
        assertEquals("corner", immersiveStyleMigration("corner"))
    }

    @Test fun cutStylesBecomeCornerStack() {
        listOf("edge", "title", "type", "seek", "island", "whatever").forEach { assertEquals("corner", immersiveStyleMigration(it)) }
    }
}
