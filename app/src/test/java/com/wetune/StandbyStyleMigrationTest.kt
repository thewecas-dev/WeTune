package com.wetune

import org.junit.Assert.assertEquals
import org.junit.Test

class StandbyStyleMigrationTest {
    @Test fun oldLooksBecomeTheNearestNewOne() {
        assertEquals("stack", standbyStyleMigration("split"))
        assertEquals("stack", standbyStyleMigration("strip"))
        assertEquals("tiles_cover", standbyStyleMigration("frame"))
        assertEquals("poster", standbyStyleMigration("lyric"))
    }

    @Test fun newLooksStayAndUnknownOnesGetTheDefault() {
        assertEquals("disc_rising", standbyStyleMigration("disc_rising"))
        assertEquals("record", standbyStyleMigration("record"))
        assertEquals("record", standbyStyleMigration("ember"))
    }
}
