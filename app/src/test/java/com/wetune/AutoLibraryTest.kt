package com.wetune

import com.wetune.sources.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoLibraryTest {
    private fun track(
        id: String,
        title: String,
        artist: String = "Artist",
        album: String = "Album",
        art: String? = "https://example.com/$id.jpg",
    ) = Track(source = "yt", ref = id, title = title, artist = artist, album = album, art = art, durationMs = 210_000)

    @Test
    fun `track media id round-trips context and track id with special characters`() {
        val ctx = "card/VLPL123:abc/xyz"
        val trackId = "local:content://media/external/audio/media/42"
        val encoded = AutoLibrary.encodeTrackMediaId(ctx, trackId)
        assertEquals(ctx to trackId, AutoLibrary.parseTrackMediaId(encoded))
    }

    @Test
    fun `track media id round-trips unicode titles and spaces`() {
        val ctx = "lalbum/Vaaranam Aayiram (Original)"
        val trackId = "yt:abc_123-XYZ"
        val encoded = AutoLibrary.encodeTrackMediaId(ctx, trackId)
        assertEquals(ctx to trackId, AutoLibrary.parseTrackMediaId(encoded))
        assertNull(AutoLibrary.parseTrackMediaId("yt:abc_123-XYZ"))
        assertNull(AutoLibrary.parseTrackMediaId("auto:track:"))
    }

    @Test
    fun `paginate respects bounds and caps page size for IPC safety`() {
        val items = (0 until 320).toList()
        assertEquals((0 until 50).toList(), AutoLibrary.paginate(items, page = 0, pageSize = 50))
        assertEquals((50 until 100).toList(), AutoLibrary.paginate(items, page = 1, pageSize = 50))
        assertEquals((300 until 320).toList(), AutoLibrary.paginate(items, page = 6, pageSize = 50))
        assertTrue(AutoLibrary.paginate(items, page = 10, pageSize = 50).isEmpty())
        assertEquals(150, AutoLibrary.paginate(items, page = 0, pageSize = 9999).size)
        assertEquals(150, AutoLibrary.paginate(items, page = 0, pageSize = 0).size)
    }

    @Test
    fun `windowAround keeps tapped item centered and bounded`() {
        val items = (0 until 200).toList()
        val (slice, localIdx) = AutoLibrary.windowAround(items, index = 50, before = 15, after = 45)
        assertEquals(61, slice.size)
        assertEquals(35, slice.first())
        assertEquals(95, slice.last())
        assertEquals(50, slice[localIdx])

        val (startSlice, startIdx) = AutoLibrary.windowAround(items, index = 3, before = 15, after = 45)
        assertEquals(0, startSlice.first())
        assertEquals(3, startSlice[startIdx])
    }

    @Test
    fun `groupAlbums and groupArtists deduplicate and sort cleanly`() {
        val t1 = track("1", "Mundhinam", "Harris Jayaraj, Naresh Iyer", "Vaaranam Aayiram")
        val t2 = track("2", "Nenjukkul Peidhidum", "Harris Jayaraj, Hariharan", "Vaaranam Aayiram")
        val t3 = track("3", "Munbe Vaa", "A.R. Rahman, Shreya Ghoshal", "Sillunu Oru Kaadhal")
        val dup = t1.copy()

        val albums = AutoLibrary.groupAlbums(listOf(t1, t2, t3, dup))
        assertEquals(listOf("Sillunu Oru Kaadhal", "Vaaranam Aayiram"), albums.map { it.name })
        assertEquals(2, albums[1].tracks.size)
        assertEquals("Harris Jayaraj, Naresh Iyer · 2 songs", albums[1].subtitle)

        val artists = AutoLibrary.groupArtists(listOf(t1, t2, t3, dup))
        assertEquals(listOf("A.R. Rahman", "Harris Jayaraj"), artists.map { it.name })
        assertEquals(2, artists[1].tracks.size)
    }

    @Test
    fun `matchesQuery checks title, artist, and album case-insensitively`() {
        val t = track("1", "Nenjukkul Peidhidum", "Harris Jayaraj", "Vaaranam Aayiram")
        assertTrue(AutoLibrary.matchesQuery(t, "nenjukkul"))
        assertTrue(AutoLibrary.matchesQuery(t, "HARRIS"))
        assertTrue(AutoLibrary.matchesQuery(t, "vaaranam"))
        assertFalse(AutoLibrary.matchesQuery(t, "anirudh"))
        assertFalse(AutoLibrary.matchesQuery(t, "   "))
    }
}
