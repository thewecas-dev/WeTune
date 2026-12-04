package com.wetune

import org.junit.Assert.assertEquals
import org.junit.Test

class ImmersiveStyleMigrationTest {
    @Test fun oldStylesBecomeTheirNewOnes() {
        assertEquals("pill", immersiveStyleMigration("capsule"))
        assertEquals("title", immersiveStyleMigration("type"))
    }

    @Test fun newStylesStayAndUnknownOnesGetTheDefault() {
        listOf("corner", "edge", "pill", "title", "seek", "island").forEach { assertEquals(it, immersiveStyleMigration(it)) }
        assertEquals("corner", immersiveStyleMigration("whatever"))
    }
}
