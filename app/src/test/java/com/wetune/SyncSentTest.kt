package com.wetune

import com.wetune.sources.Card
import com.wetune.sources.Track
import com.wetune.youtube.InnerTube
import com.wetune.youtube.Sync
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** What the app shows after a change has reached YouTube (faked here): it stays, whatever copy it is laid over. */
class SyncSentTest {
    private val id = "VLPLsent"
    private val hour = 3_600_000L
    private val asked = java.util.Collections.synchronizedList(ArrayList<Pair<String, JSONObject>>())
    private var answer: (String, JSONObject) -> JSONObject = { _, _ -> JSONObject() }
    private val cookies = InnerTube.cookieProvider
    private val post = Sync.post
    private val dir = Sync.dir
    @get:Rule val tmp = TemporaryFolder()

    private fun song(ref: String, sv: String? = "s-$ref") = Track("yt", ref, "Song $ref", "Artist", setVideoId = sv)
    private fun card(n: Int, id: String = this.id, title: String = "Mine") = Card(id, title, "Playlist • Me • $n songs", null)
    private fun line() = Sync.playlists.firstOrNull { it.browseId == id }?.subtitle
    private fun shown(copy: List<Track>, at: Long, pid: String = id) = Sync.overlay(pid, copy, at).map { it.ref }
    private fun edits() = asked.filter { it.first == "browse/edit_playlist" }.map { it.second.getJSONArray("actions").getJSONObject(0) }
    private fun send() = runBlocking { Sync.push().join() }
    private val now get() = System.currentTimeMillis()

    @Before fun signIn() {
        val folder = tmp.root
        Sync.dir = { folder }
        Sync.signedOut()
        InnerTube.cookieProvider = { "SAPISID=test" }
        Sync.post = { path, body -> asked += path to body; answer(path, body) }
        Sync.mirror(emptyList(), listOf(card(16)), emptyList(), emptyList(), now - hour)
    }

    @After fun signOut() {
        InnerTube.cookieProvider = cookies
        Sync.signedOut()
        Sync.post = post; Sync.dir = dir
    }

    private val page = listOf(song("a"), song("b"), song("c"))

    @Test fun aSentRemovalStaysInTheOpenListAndTheCount() {
        val opened = now - 1
        Sync.removeFromPlaylist(id, page[1]); send()
        assertEquals(0, Sync.pending)
        assertEquals(1, edits().size)
        assertEquals(listOf("a", "c"), shown(page, opened))
        assertEquals("Playlist • Me • 15 songs", line())
    }

    @Test fun anOldAnswerJustAfterDoesNotBringItBack() {
        Sync.removeFromPlaylist(id, page[1]); send()
        assertEquals(listOf("a", "c"), shown(page, now)) // the page read again: still the old list
        Sync.mirror(null, listOf(card(16)), null, null, now)
        assertEquals("Playlist • Me • 15 songs", line())
        Sync.mirror(null, listOf(card(15)), null, null, now) // and the right one isn't counted down again
        assertEquals("Playlist • Me • 15 songs", line())
    }

    @Test fun aRestartJustAfterKeepsIt() {
        Sync.removeFromPlaylist(id, page[1]); send()
        restart()
        assertEquals(0, Sync.pending)
        assertEquals("Playlist • Me • 15 songs", line())
        assertEquals(listOf("a", "c"), shown(page, now))
    }

    private fun restart() {
        Thread.sleep(500) // saves run in the background
        val kept = listOf("sync.json.tmp", "sync.json").map { java.io.File(tmp.root, it) }.first { it.exists() }.readText() // Windows never renames over a file: the newest stays .tmp
        load(kept)
    }

    private fun load(json: String) { Sync.signedOut(); java.io.File(tmp.root, "sync.json").writeText(json); Sync.load() }

    /** The file of the installed 1.6.0: no "sent", no "made", changes still waiting. */
    @Test fun theInstalledVersionsFileLosesNothing() {
        load("""{"liked":[${song("l").toJson()}],"playlists":[{"b":"$id","t":"Mine","s":"Playlist • Me • 16 songs"}],"lastPull":5,"imports":["i1"],"ops":[
            {"k":"like","t":${song("x", null).toJson()},"on":true},{"k":"remove","p":"$id","t":${song("b", null).toJson()},"sv":"s-b"},
            {"k":"addmany","p":"$id","ts":[${song("d", null).toJson()}],"tried":false},{"k":"rename","p":"$id","title":"New"},{"k":"move","p":"$id","sv":"s-c","before":"s-a"}]}""")
        assertEquals(5, Sync.pending); assertEquals(5L, Sync.lastPull); assertTrue(Sync.imported("i1")); assertTrue(Sync.isLiked(song("l")))
        assertEquals(listOf("c", "a", "d"), shown(page, now))
        send()
        assertEquals(0, Sync.pending); assertEquals(1, asked.count { it.first == "like/like" })
        assertEquals(listOf("ACTION_REMOVE_VIDEO", "ACTION_ADD_VIDEO", "ACTION_SET_PLAYLIST_NAME", "ACTION_MOVE_VIDEO_BEFORE"), edits().map { it.getString("action") })
        assertEquals("s-b", edits().first().getString("setVideoId"))
    }

    @Test fun onlyAPlainRefusalIsOne() {
        for (s in listOf(null, "", "STATUS_SOMETHING_NEW")) { answer = { _, _ -> JSONObject().put("status", s) }; Sync.removeFromPlaylist(id, page[1]); send(); assertEquals("$s", listOf("a", "c"), shown(page, now)) }
    }

    @Test fun aChangeSentIsOnDiskBeforeTheNextGoes() {
        val waiting = ArrayList<Int>()
        answer = { _, _ -> waiting += listOf("sync.json.tmp", "sync.json").map { java.io.File(tmp.root, it) }.first { it.exists() }.let { JSONObject(it.readText()).getJSONArray("ops").length() }; JSONObject() }
        val ready = CountDownLatch(1); val real = answer
        answer = { p, b -> ready.await(); Thread.sleep(300); real(p, b) } // both queued and saved first
        Sync.removeFromPlaylist(id, page[0]); Sync.removeFromPlaylist(id, page[1]); ready.countDown(); send()
        assertEquals(listOf(2, 1), waiting)
    }

    @Test fun laterYouTubeWins() {
        val back = listOf(page[0], page[2], song("b", "s-web")) // removed here, added again on the web
        Sync.removeFromPlaylist(id, page[1]); send()
        assertEquals(listOf("a", "c", "b"), shown(back, now)) // at once: it's another entry
        Sync.addToPlaylist(id, song("d", null)); send()
        assertEquals(listOf("a", "c", "b"), shown(back, now + 61_000)) // d was removed elsewhere since
        Sync.mirror(null, listOf(card(20)), null, null, now + 61_000)
        assertEquals("Playlist • Me • 20 songs", line())
    }

    @Test fun aFailedSendStaysQueuedAndIsSentOnce() {
        answer = { _, _ -> throw IOException("offline") }
        Sync.removeFromPlaylist(id, page[1]); send()
        assertEquals(1, Sync.pending)
        assertEquals(listOf("a", "c"), shown(page, now))
        assertEquals("Playlist • Me • 15 songs", line())
        answer = { _, _ -> JSONObject() }; asked.clear()
        send(); send()
        assertEquals(0, Sync.pending); assertEquals(1, edits().size)
        assertEquals("Playlist • Me • 15 songs", line())
    }

    @Test fun aRefusedRemovalComesBack() {
        val pulled = CountDownLatch(1)
        answer = { path, _ -> if (path == "account/account_menu") { pulled.countDown(); throw IOException("offline") } else JSONObject().put("status", "STATUS_FAILED") }
        Sync.removeFromPlaylist(id, page[1]); send()
        assertEquals(0, Sync.pending)
        assertEquals(listOf("a", "b", "c"), shown(page, now))
        assertEquals("Playlist • Me • 16 songs", line())
        assertTrue(pulled.await(20, TimeUnit.SECONDS)) // YouTube's copy is asked for
    }

    @Test fun onlyTheEntryMeantGoesWhenASongIsInTwice() {
        val twice = listOf(song("a", "s1"), song("b"), song("a", "s2"))
        Sync.removeFromPlaylist(id, twice[2]); send()
        assertEquals(listOf("s1", "s-b"), Sync.overlay(id, twice, 0).map { it.setVideoId })
        assertEquals("Playlist • Me • 15 songs", line())
    }

    @Test fun addedSongsStayAndUndoCanBeRemovedAgain() {
        answer = { _, body ->
            val added = body.getJSONArray("actions").getJSONObject(0).optString("addedVideoId")
            JSONObject().put("status", "STATUS_SUCCEEDED").apply {
                if (added.isNotEmpty()) put("playlistEditResults", JSONArray().put(JSONObject().put("playlistEditVideoAddedResultData", JSONObject().put("videoId", added).put("setVideoId", "new-$added"))))
            }
        }
        val opened = now - 1
        Sync.removeFromPlaylist(id, page[1]); send()
        Sync.addToPlaylist(id, page[1]); send() // Undo
        assertEquals(listOf("s-a", "s-c", "new-b"), Sync.overlay(id, page, opened).map { it.setVideoId })
        assertEquals("Playlist • Me • 16 songs", line())
        Sync.removeFromPlaylist(id, song("b", null)); send()
        assertEquals("new-b", edits().last().getString("setVideoId"))
        assertEquals(listOf("a", "c"), shown(page, opened))
        Sync.addAllToPlaylist(id, listOf(song("d", null), song("e", null))); send()
        assertEquals(listOf("a", "c", "d", "e"), shown(page, opened))
        assertEquals("Playlist • Me • 17 songs", line())
    }

    @Test fun aSentOrderStaysOverOldAndNewCopies() {
        val old = listOf("a", "b", "c", "d").map(::song); val new = listOf(3, 1, 2, 0).map(old::get)
        val opened = now - 1
        Sync.reorderPlaylist(id, old, new); send()
        assertTrue(edits().size > 1)
        assertEquals(listOf("d", "b", "c", "a"), shown(old, opened))
        assertEquals(listOf("d", "b", "c", "a"), shown(old, now))
        assertEquals(listOf("d", "b", "c", "a"), shown(new, now)) // already right: not moved again
    }

    @Test fun likesRenamesAndDeletesSurviveAnOldList() {
        val asOf = now - 1
        Sync.setLiked(song("a"), true); Sync.renamePlaylist(id, "New"); Sync.deletePlaylist("VLgone"); send()
        Sync.mirror(emptyList(), listOf(card(16), card(3, "VLgone")), null, null, asOf)
        assertTrue(Sync.isLiked(song("a")))
        assertEquals(listOf("New"), Sync.playlists.map { it.title })
        Sync.setLiked(song("a"), false); send()
        Sync.mirror(listOf(song("a")), null, null, null, now)
        assertFalse(Sync.isLiked(song("a")))
    }

    @Test fun aPageOpenedBeforeYouTubeMadeThePlaylistKeepsWorking() {
        answer = { path, _ -> if (path == "playlist/create") JSONObject().put("playlistId", "PLnew") else JSONObject() }
        val local = Sync.createPlaylist("Trip"); send()
        Sync.addToPlaylist(local, song("a", null)); Sync.addToPlaylist(local, song("b", null)); send()
        assertEquals(0, Sync.pending)
        assertEquals(listOf("a", "b"), shown(emptyList(), 0, local))
        assertEquals("PLnew", asked.last { it.first == "browse/edit_playlist" }.second.getString("playlistId"))
        Sync.mirror(null, listOf(card(16)), null, null, now) // an old list without it
        assertEquals(1, Sync.playlists.count { it.browseId == "VLPLnew" })
        restart(); Sync.addToPlaylist(local, song("c", null)); send() // its old id still leads there
        assertEquals(0, Sync.pending); assertEquals(1, asked.count { it.first == "playlist/create" })
        Sync.deletePlaylist(local); send()
        assertEquals("PLnew", asked.last { it.first == "playlist/delete" }.second.getString("playlistId"))
    }
}
