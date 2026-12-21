package com.wetune

import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayOrderTest {
    /** Three songs whose shuffle plays 2 → 0 → 1, walked the way ExoPlayer's playlist timeline does. */
    private val shuffled = object : Timeline() {
        val order = intArrayOf(2, 0, 1)
        override fun getFirstWindowIndex(shuffle: Boolean) = if (shuffle) order.first() else 0
        override fun getLastWindowIndex(shuffle: Boolean) = if (shuffle) order.last() else 2
        override fun getNextWindowIndex(i: Int, repeat: Int, shuffle: Boolean): Int {
            if (!shuffle) return if (i == 2) (if (repeat == Player.REPEAT_MODE_ALL) 0 else C.INDEX_UNSET) else i + 1
            val at = order.indexOf(i)
            return if (at == order.lastIndex) (if (repeat == Player.REPEAT_MODE_ALL) order.first() else C.INDEX_UNSET) else order[at + 1]
        }
        override fun getWindowCount() = 3
        override fun getPeriodCount() = 3
        override fun getWindow(i: Int, w: Window, d: Long): Window = throw UnsupportedOperationException()
        override fun getPeriod(i: Int, p: Period, s: Boolean): Period = throw UnsupportedOperationException()
        override fun getIndexOfPeriod(uid: Any) = C.INDEX_UNSET
        override fun getUidOfPeriod(i: Int): Any = i
    }

    @Test fun queueFollowsTheShuffleNotTheList() {
        assertEquals(listOf(2, 0, 1), playOrder(shuffled, true).asList()) // the list order (0, 1, 2) was what the Queue showed
        assertEquals(listOf(0, 1, 2), playOrder(shuffled, false).asList())
        assertEquals(0, playOrder(Timeline.EMPTY, true).size)
    }

    @Test fun upNextIsThePlayOrdersNextSong() {
        val order = playOrder(shuffled, true)
        // playing song 2 (first in the shuffle): next is 0, where index + 1 said 3 (nothing)
        assertEquals(0, order[order.indexOf(2) + 1])
        assertEquals(order[order.indexOf(2) + 1], shuffled.getNextWindowIndex(2, Player.REPEAT_MODE_OFF, true))
    }
}
