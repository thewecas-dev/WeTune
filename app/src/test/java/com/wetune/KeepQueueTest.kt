package com.wetune

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Settings › Keep my queue on: a tapped song plays now and the old queue carries on after it ([keptAt]). */
class KeepQueueTest {
    private val queue = listOf("a", "b", "c", "d") // "b" plays now

    /** The queue as it plays after tapping [song]: the list with it added, walked in [order] (or list order). */
    private fun tap(song: String, current: Int, shuffled: IntArray?): Pair<List<String>, Int> {
        val (at, order) = keptAt(queue.size, current, shuffled)
        val list = queue.toMutableList().apply { add(at, song) }
        val plays = order?.map { list[it] } ?: list
        return plays to plays.indexOf(song)
    }

    @Test fun playsNowAndTheRestFollows() {
        val (plays, now) = tap("x", current = 1, shuffled = null)
        assertEquals(listOf("a", "b", "x", "c", "d"), plays)
        assertEquals(listOf("c", "d"), plays.drop(now + 1)) // what was coming still comes, in order
    }

    @Test fun atTheEndOfTheQueue() =
        assertEquals(listOf("a", "b", "c", "d", "x"), tap("x", current = 3, shuffled = null).first)

    @Test fun shuffleKeepsItsOrderAfterTheSong() {
        val shuffled = intArrayOf(2, 1, 3, 0) // c, b (now), d, a
        val (at, order) = keptAt(queue.size, 1, shuffled)
        assertEquals(4, at) // added at the list's end, so no index in the order moves
        assertArrayEquals(intArrayOf(2, 1, 4, 3, 0), order)
        val (plays, now) = tap("x", 1, shuffled)
        assertEquals(listOf("c", "b", "x", "d", "a"), plays)
        assertEquals(listOf("d", "a"), plays.drop(now + 1))
    }

    @Test fun shuffleOffHasNoOrder() = assertNull(keptAt(4, 0, null).second)
}
