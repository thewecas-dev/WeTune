package com.wetune

import androidx.media3.common.C
import androidx.media3.exoplayer.source.ShuffleOrder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QueuedOrderTest {
    private val shuffled = intArrayOf(3, 0, 4, 1, 2) // 0 plays now, 4 next

    private fun walk(s: ShuffleOrder): IntArray {
        val out = ArrayList<Int>(); var i = s.firstIndex
        while (i != C.INDEX_UNSET) { out += i; i = s.getNextIndex(i) }
        return out.toIntArray()
    }

    @Test fun playNextGoesRightAfterTheCurrentSong() =
        assertArrayEquals(intArrayOf(3, 0, 5, 4, 1, 2), queuedOrder(shuffled, current = 0, ahead = 0, next = true))

    @Test fun severalPlayNextKeepTheirOrder() {
        val one = queuedOrder(shuffled, 0, 0, true)
        assertArrayEquals(intArrayOf(3, 0, 5, 6, 4, 1, 2), queuedOrder(one, 0, 1, true))
    }

    @Test fun addToQueueGoesLast() =
        assertArrayEquals(intArrayOf(3, 0, 4, 1, 2, 5), queuedOrder(shuffled, 0, 0, false))

    @Test fun aStaleCountStaysInTheOrder() =
        assertArrayEquals(intArrayOf(3, 0, 4, 1, 2, 5), queuedOrder(shuffled, 0, 9, true))

    // the old way: Media3's shuffle puts the added song at a random spot, so most seeds miss "right after the current"
    @Test fun media3AloneMissesAndTheSetOrderHolds() {
        val misses = (1L..50L).count { seed ->
            walk(ShuffleOrder.DefaultShuffleOrder(shuffled, seed).cloneAndInsert(5, 1)).let { it.indexOf(5) != it.indexOf(0) + 1 }
        }
        assertTrue(misses > 0)
        val set = ShuffleOrder.DefaultShuffleOrder(queuedOrder(shuffled, 0, 0, true), 7)
        assertArrayEquals(intArrayOf(3, 0, 5, 4, 1, 2), walk(set))
    }
}
