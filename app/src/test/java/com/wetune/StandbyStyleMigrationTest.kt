package com.wetune

import org.junit.Assert.assertEquals
import org.junit.Test

class StandbyStyleMigrationTest {
    @Test fun fourLooksStay() {
        listOf("record", "disc_rising", "tiles", "poster").forEach { assertEquals(it, standbyStyleMigration(it)) }
    }

    @Test fun cutLooksBecomeTheNearestKeptOne() {
        assertEquals("record", standbyStyleMigration("disc"))
        listOf("tiles2", "tiles_cover", "frame").forEach { assertEquals("tiles", standbyStyleMigration(it)) }
        listOf("stack", "split", "strip", "lyric").forEach { assertEquals("poster", standbyStyleMigration(it)) }
        assertEquals("record", standbyStyleMigration("ember"))
    }
}
