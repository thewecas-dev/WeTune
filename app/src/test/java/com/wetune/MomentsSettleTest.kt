package com.wetune

import com.wetune.ui2.moments.DealSettle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MomentsSettleTest {
    @Test fun aRefreshIsOneVisibleChange() {
        val s = DealSettle<String>()
        s.offer(listOf("a", "b"), 0)
        assertEquals(listOf("a", "b"), s.shown) // the first deal shows at once
        // a refresh: the sources land one by one, each dealing again, then the feed empties for a moment
        var changes = 0
        var t = 10_000L
        listOf(listOf("c", "a"), listOf("a", "c", "d"), emptyList(), listOf("d", "a", "c")).forEach { d ->
            s.offer(d, t); t += 300
            if (s.tick(t)) changes++
            assertEquals(listOf("a", "b"), s.shown) // never mid-refresh, never empty
        }
        t += DealSettle.QUIET_MS
        if (s.tick(t)) changes++
        assertEquals(1, changes)
        assertEquals(listOf("d", "a", "c"), s.shown)
    }

    @Test fun theSameDealChangesNothing() {
        val s = DealSettle<String>()
        s.offer(listOf("a"), 0)
        s.offer(listOf("a"), 1)
        assertFalse(s.tick(10_000))
        s.offer(listOf("b"), 20_000)
        assertTrue(s.tick(20_000 + DealSettle.QUIET_MS))
    }
}
