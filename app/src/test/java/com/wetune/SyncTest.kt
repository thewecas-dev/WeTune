package com.wetune

import com.wetune.sources.Track
import com.wetune.youtube.Sync
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The local-first half of sync (signed out, so nothing is sent): changes apply at once and stay queued. */
class SyncTest {
    private fun song(id: String) = Track("yt", id, "Song $id", "Artist")

    @Test
    fun likesApplyInstantlyAndQueue() {
        val before = Sync.pending
        Sync.setLiked(song("a"), true)
        assertTrue(Sync.isLiked(song("a")))
        assertEquals(before + 1, Sync.pending)
        Sync.setLiked(song("a"), false)
        assertFalse(Sync.isLiked(song("a")))
    }

    @Test
    fun offlinePlaylistOverlayAndDeleteSendNothing() {
        val id = Sync.createPlaylist("Road trip")
        assertTrue(Sync.playlists.any { it.browseId == id })
        Sync.addToPlaylist(id, song("b"))
        assertEquals(listOf("b"), Sync.overlay(id, emptyList()).map { it.ref })
        val queued = Sync.pending
        Sync.deletePlaylist(id)
        assertFalse(Sync.playlists.any { it.browseId == id })
        assertEquals(queued - 2, Sync.pending) // its create and add are dropped, no delete is queued
    }

    @Test
    fun overlayHidesQueuedRemovals() {
        val t = song("c").copy(setVideoId = "s1")
        Sync.removeFromPlaylist("VLPL1", t)
        assertEquals(emptyList<String>(), Sync.overlay("VLPL1", listOf(t)).map { it.ref })
    }

    /** Applies [moves] to [old] the way YouTube does (entry before entry; null = the end). */
    private fun replay(old: List<String>, moves: List<Pair<String, String?>>) = moves.fold(old) { cur, (sv, before) ->
        Sync.move(cur.map { song(it).copy(setVideoId = it) }, sv, before).map { it.ref }
    }

    @Test
    fun reorderIsTheFewestMoves() {
        val old = listOf("a", "b", "c", "d", "e")
        for (new in listOf(listOf("b", "c", "d", "a", "e"), listOf("e", "a", "b", "c", "d"), listOf("a", "b", "c", "d", "e"), listOf("e", "d", "c", "b", "a"), listOf("a", "c", "b", "e", "d"))) {
            val m = Sync.moves(old, new)
            assertEquals(new, replay(old, m))
            if (new == old) assertEquals(0, m.size)
        }
        assertEquals(1, Sync.moves(old, listOf("b", "c", "d", "a", "e")).size) // a dragged down
        assertEquals(1, Sync.moves(old, listOf("e", "a", "b", "c", "d")).size) // e dragged to the top
        assertEquals(emptyList<Pair<String, String?>>(), Sync.moves(old, listOf("a", "b"))) // not the same entries: nothing
    }

    @Test
    fun queuedReorderAndRenameShowAtOnce() {
        val songs = listOf("x", "y", "z").map { song(it).copy(setVideoId = "s$it") }
        Sync.reorderPlaylist("VLPL2", songs, listOf(songs[2], songs[0], songs[1]))
        assertEquals(listOf("z", "x", "y"), Sync.overlay("VLPL2", songs).map { it.ref })
        val id = Sync.createPlaylist("Old name")
        Sync.renamePlaylist(id, "New name")
        assertEquals("New name", Sync.playlists.first { it.browseId == id }.title)
        Sync.deletePlaylist(id)
    }
}
