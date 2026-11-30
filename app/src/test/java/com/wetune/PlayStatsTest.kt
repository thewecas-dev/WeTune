package com.wetune

import com.wetune.sources.Track
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayStatsTest {
    private fun song(id: String) = Track("yt", id, "Song $id", "Artist")
    private val now = 100L * 86_400_000

    @Test fun oftenAndRecentlyPlayedComeFirst() {
        val local = listOf(
            PlayStats.Entry(song("old"), 10, now - 60L * 86_400_000), // many plays, two months ago
            PlayStats.Entry(song("new"), 4, now - 86_400_000),        // fewer, yesterday
        )
        assertEquals(listOf("new", "old"), rankPicks(local, emptyList(), emptyList(), now).map { it.ref }.take(2))
    }

    @Test fun historyAddsUpAndTopsUpFromFill() {
        val r = rankPicks(emptyList(), listOf(song("a"), song("b"), song("a")), listOf(song("x"), song("a")), now)
        assertEquals(listOf("a", "b", "x"), r.map { it.ref })
    }
}
