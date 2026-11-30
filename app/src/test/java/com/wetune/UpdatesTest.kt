package com.wetune

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatesTest {
    @Test fun comparesNumerically() {
        assertTrue(Updates.newer("1.10.0", "1.9.2"))
        assertTrue(Updates.newer("1.2.2", "1.2.1"))
        assertTrue(Updates.newer("1.3", "1.2.9"))
        assertFalse(Updates.newer("1.2.1", "1.2.1"))
        assertFalse(Updates.newer("1.2", "1.2.0"))
        assertFalse(Updates.newer("1.2.0", "1.2.1"))
    }
}
