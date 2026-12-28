package com.wetune.youtube

import android.net.ConnectivityManager
import android.net.Network
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.wetune.App
import com.wetune.httpGet
import com.wetune.objects
import com.wetune.sources.Card
import com.wetune.sources.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * Two-way sync with the signed-in YouTube Music account, local-first:
 * - a mirror of the library (liked songs, saved playlists, albums, artists) that screens read instantly, offline too;
 * - every change made here applies to the mirror at once and joins a saved queue of pending changes;
 * - the queue goes to YouTube in order; network failures stay queued and retry with backoff and on reconnect;
 * - a pull (launch, resume, refresh, every 5 min in the foreground) replaces the mirror with YouTube's copy and then
 *   re-applies whatever is still pending, so changes made on YouTube Music show here and ours are never lost.
 * shortcut: the mirror is one JSON file; move to SQLite if libraries reach tens of thousands of songs.
 */
object Sync {
    data class Account(val name: String, val photo: String?)

    var account by mutableStateOf<Account?>(null); private set
    var expired by mutableStateOf(false)
    var liked by mutableStateOf(emptyList<Track>()); private set // newest first
    var playlists by mutableStateOf(emptyList<Card>()); private set
    var albums by mutableStateOf(emptyList<Card>()); private set
    var artists by mutableStateOf(emptyList<Card>()); private set
    var pending by mutableIntStateOf(0); private set // changes not yet on YouTube
    var pulling by mutableStateOf(false); private set
    var lastPull by mutableLongStateOf(0L); private set

    private val likedIds by derivedStateOf { liked.mapTo(HashSet()) { it.ref } }
    private val ops = mutableListOf<Op>()
    private val imports = LinkedHashSet<String>() // imports already handed over (Imports.kt): never taken twice
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pushLock = Mutex()
    private val pullLock = Mutex()
    private var retry: Job? = null
    private val file get() = File(App.ctx.filesDir, "sync.json")

    // ---- changes ---------------------------------------------------------------------------------------------

    /** One change waiting to reach YouTube. [apply] edits the mirror; [send] performs it (blocking). */
    private sealed class Op {
        abstract fun json(): JSONObject
        abstract fun apply()
        abstract fun send()
        /** The playlist this change edits ("" for others); a local id is swapped for YouTube's once created. */
        open var pid: String = ""

        data class Like(val t: Track, val on: Boolean) : Op() {
            override fun json() = JSONObject().put("k", "like").put("t", t.toJson()).put("on", on)
            override fun apply() { liked = if (on) listOf(t) + liked.filter { it.ref != t.ref } else liked.filter { it.ref != t.ref } }
            override fun send() { InnerTube.post(if (on) "like/like" else "like/removelike", target("videoId", t.ref)) }
        }

        /** Save or remove an album / playlist in the library. [saveId] is the playlist id YouTube's like button uses. */
        data class Save(val card: Card, val saveId: String, val on: Boolean) : Op() {
            override fun json() = JSONObject().put("k", "save").put("c", card.json()).put("s", saveId).put("on", on)
            override fun apply() {
                val album = card.browseId.startsWith("MPRE")
                fun List<Card>.edit() = if (on) listOf(card) + filter { it.browseId != card.browseId } else filter { it.browseId != card.browseId }
                if (album) albums = albums.edit() else playlists = playlists.edit()
            }
            override fun send() { InnerTube.post(if (on) "like/like" else "like/removelike", target("playlistId", saveId.removePrefix("VL"))) }
        }

        data class Add(override var pid: String, val t: Track) : Op() {
            override fun json() = JSONObject().put("k", "add").put("p", pid).put("t", t.toJson())
            override fun apply() {}
            override fun send() = edit(pid, JSONObject().put("action", "ACTION_ADD_VIDEO").put("addedVideoId", t.ref))
        }

        /** Many songs in one request; [tried]: a send may have got through unanswered, so YouTube's copy is read before the next. */
        data class AddMany(override var pid: String, val list: List<Track>) : Op() {
            @Volatile var tried = false
            private var refused = 0
            override fun json() = JSONObject().put("k", "addmany").put("p", pid).put("ts", JSONArray(list.map { it.toJson() })).put("tried", tried)
            override fun apply() {}
            override fun send() {
                if (pid.startsWith("local-")) throw IOException("Playlist not created yet")
                try {
                    addOnce(
                        list.map { it.ref }, tried, there = { YouTube.page(Card(pid, "", "", null)).tracks.filter { it.setVideoId != null }.map { it.ref } }, remember = { tried = true; write() },
                        send = { refs -> addRefs(pid, refs) },
                    )
                } catch (e: InnerTube.HttpError) {
                    // 403 is mostly YouTube's bot check: worth waiting out before these songs are given up
                    if (e.code == 403 && ++refused < 10) throw IOException(e.message, e) else throw e
                }
            }
        }

        data class Remove(override var pid: String, val t: Track) : Op() {
            override fun json() = JSONObject().put("k", "remove").put("p", pid).put("t", t.toJson()).put("sv", t.setVideoId)
            override fun apply() {}
            override fun send() = edit(pid, JSONObject().put("action", "ACTION_REMOVE_VIDEO").put("removedVideoId", t.ref).put("setVideoId", t.setVideoId))
        }

        /** [id] starts as a local id ("local-…") and is swapped for YouTube's once created. */
        data class Create(val id: String, val title: String, val art: String? = null) : Op() {
            /** The account's playlists of this name before the first try; null: not tried yet. */
            @Volatile var seen: List<String>? = null
            override fun json() = JSONObject().put("k", "create").put("id", id).put("title", title).put("art", art).apply { seen?.let { put("seen", JSONArray(it)) } }
            override fun apply() { if (playlists.none { it.browseId == id }) playlists = listOf(Card(id, title, "Playlist", art)) + playlists }
            override fun send() = remap(id, createOnce(title, seen, listed = { library("FEmusic_liked_playlists").cards }, remember = { seen = it; write() }) {
                "VL" + InnerTube.post("playlist/create", JSONObject().put("title", title).put("privacyStatus", "PRIVATE"))
                    .optString("playlistId").ifEmpty { throw IOException("YouTube didn't create the playlist") }
            })
        }

        data class Delete(override var pid: String) : Op() {
            override fun json() = JSONObject().put("k", "delete").put("p", pid)
            override fun apply() { playlists = playlists.filter { it.browseId != pid } }
            override fun send() { InnerTube.post("playlist/delete", JSONObject().put("playlistId", pid.removePrefix("VL"))) }
        }

        data class Rename(override var pid: String, val title: String) : Op() {
            override fun json() = JSONObject().put("k", "rename").put("p", pid).put("title", title)
            override fun apply() { playlists = playlists.map { if (it.browseId == pid) it.copy(title = title) else it } }
            override fun send() = edit(pid, JSONObject().put("action", "ACTION_SET_PLAYLIST_NAME").put("playlistName", title))
        }

        /** Moves the entry [sv] (a setVideoId) to just before entry [before]; null: to the end. */
        data class Move(override var pid: String, val sv: String, val before: String?) : Op() {
            override fun json() = JSONObject().put("k", "move").put("p", pid).put("sv", sv).put("before", before)
            override fun apply() {}
            override fun send() = edit(pid, JSONObject().put("action", "ACTION_MOVE_VIDEO_BEFORE").put("setVideoId", sv).apply { if (before != null) put("movedSetVideoIdSuccessor", before) })
        }

        companion object {
            fun from(o: JSONObject): Op? = runCatching {
                when (o.getString("k")) {
                    "like" -> Like(Track.fromJson(o.getJSONObject("t")), o.getBoolean("on"))
                    "save" -> Save(card(o.getJSONObject("c")), o.getString("s"), o.getBoolean("on"))
                    "add" -> Add(o.getString("p"), Track.fromJson(o.getJSONObject("t")))
                    "remove" -> Remove(o.getString("p"), Track.fromJson(o.getJSONObject("t")).copy(setVideoId = o.optString("sv").ifEmpty { null }))
                    "addmany" -> AddMany(o.getString("p"), o.getJSONArray("ts").objects().map(Track::fromJson)).apply { tried = o.optBoolean("tried") }
                    "create" -> Create(o.getString("id"), o.getString("title"), o.optString("art").ifEmpty { null }).apply {
                        seen = o.optJSONArray("seen")?.let { a -> (0 until a.length()).map(a::getString) }
                    }
                    "delete" -> Delete(o.getString("p"))
                    "rename" -> Rename(o.getString("p"), o.getString("title"))
                    "move" -> Move(o.getString("p"), o.getString("sv"), o.optString("before").ifEmpty { null })
                    else -> null
                }
            }.getOrNull()
        }
    }

    private fun target(key: String, id: String) = JSONObject().put("target", JSONObject().put(key, id))

    private fun edit(pid: String, action: JSONObject) {
        if (pid.startsWith("local-")) throw IOException("Playlist not created yet") // its Create is still ahead in the queue
        InnerTube.post("browse/edit_playlist", JSONObject().put("playlistId", pid.removePrefix("VL")).put("actions", JSONArray().put(action)))
    }

    /**
     * Makes a playlist without ever making it twice: when an earlier try got no answer, YouTube may have made it, so a
     * playlist of that name that wasn't there before ([seen]) is that one. [remember] keeps what was there, on disk, first.
     */
    internal fun createOnce(title: String, seen: List<String>?, listed: () -> List<Card>, remember: (List<String>) -> Unit, create: () -> String): String {
        val same = listed().filter { it.title.trim() == title.trim() }.map { it.browseId }
        if (seen != null) same.firstOrNull { it !in seen }?.let { return it }
        remember(same)
        return create()
    }

    /** Adds [refs] without adding any twice: after a try that got no answer ([tried]), only what isn't [there] yet. A song YouTube refuses is left out, not the rest with it. */
    internal fun addOnce(refs: List<String>, tried: Boolean, there: () -> List<String>, remember: () -> Unit, send: (List<String>) -> Unit) {
        val todo = if (tried) refs - there().toSet() else refs
        remember()
        var asks = 0
        fun go(part: List<String>) {
            if (part.isEmpty()) return
            try { asks++; send(part) } catch (e: InnerTube.HttpError) {
                if (e.code != 400 || asks > 40) throw e
                if (part.size > 1) { go(part.take(part.size / 2)); go(part.drop(part.size / 2)) }
            }
        }
        go(todo)
    }

    private fun addRefs(pid: String, refs: List<String>) {
        val actions = JSONArray(refs.map { JSONObject().put("action", "ACTION_ADD_VIDEO").put("addedVideoId", it) })
        val status = InnerTube.post("browse/edit_playlist", JSONObject().put("playlistId", pid.removePrefix("VL")).put("actions", actions)).optString("status")
        if (status.isNotEmpty() && status != "STATUS_SUCCEEDED") throw InnerTube.HttpError(400, "YouTube didn't add the songs")
    }

    /** A playlist made offline got its YouTube id: point everything still queued (and the mirror) at it. */
    private fun remap(local: String, real: String) = synchronized(ops) {
        ops.forEach { if (it.pid == local) it.pid = real }
        playlists = playlists.map { if (it.browseId == local) it.copy(browseId = real) else it }.distinctBy { it.browseId } // a pull may have brought it already
    }

    private fun queue(op: Op) {
        synchronized(ops) { ops += op; pending = ops.size }
        op.apply()
        save()
        push()
    }

    // ---- public actions (instant; YouTube catches up) --------------------------------------------------------

    fun isLiked(t: Track) = t.ref in likedIds
    fun setLiked(t: Track, on: Boolean) = queue(Op.Like(t.copy(setVideoId = null), on))

    fun isSaved(card: Card) = (albums + playlists).any { it.browseId == card.browseId }
    fun setSaved(card: Card, saveId: String, on: Boolean) = queue(Op.Save(card, saveId, on))

    fun addToPlaylist(pid: String, t: Track) = queue(Op.Add(pid, t))
    /** Many songs at once, [BATCH] to a request. */
    fun addAllToPlaylist(pid: String, list: List<Track>) = list.chunked(BATCH).forEach { queue(Op.AddMany(pid, it)) }

    /** Blocking. Takes over the finished import [id]: its playlist and songs join the queue together and are on disk when this returns; taken once only. */
    fun importPlaylist(id: String, title: String, list: List<Track>, art: String?) {
        val create = Op.Create("local-$id", title, art)
        synchronized(ops) {
            if (!imports.add(id)) return
            ops += create
            list.chunked(BATCH).forEach { ops += Op.AddMany(create.id, it) }
            pending = ops.size
        }
        create.apply()
        write()
        push()
    }

    fun imported(id: String) = synchronized(ops) { id in imports }
    private const val BATCH = 50

    fun removeFromPlaylist(pid: String, t: Track) = queue(Op.Remove(pid, t))
    fun createPlaylist(title: String): String = "local-${java.util.UUID.randomUUID()}".also { queue(Op.Create(it, title)) } // several in one ms (moving device playlists)
    fun renamePlaylist(pid: String, title: String) = queue(Op.Rename(pid, title))
    /** Edit mode's new order for your YouTube playlist [old] (songs with their setVideoId), sent as the fewest moves. */
    fun reorderPlaylist(pid: String, old: List<Track>, new: List<Track>) =
        moves(old.mapNotNull { it.setVideoId }, new.mapNotNull { it.setVideoId }).forEach { (sv, before) -> queue(Op.Move(pid, sv, before)) }
    fun deletePlaylist(pid: String) {
        if (!pid.startsWith("local-")) return queue(Op.Delete(pid))
        // never reached YouTube: drop its create and everything aimed at it instead of sending anything
        synchronized(ops) { ops.removeAll { (it is Op.Create && it.id == pid) || it.pid == pid }; pending = ops.size }
        Op.Delete(pid).apply()
        save()
    }

    /** A playlist's songs with this device's unsent adds and removes laid over YouTube's copy. */
    fun overlay(pid: String, tracks: List<Track>): List<Track> {
        var out = tracks
        synchronized(ops) {
            ops.forEach { op ->
                when {
                    op is Op.Add && op.pid == pid && out.none { it.ref == op.t.ref } -> out = out + op.t
                    op is Op.AddMany && op.pid == pid -> out = (out + op.list).distinctBy { it.ref }
                    op is Op.Remove && op.pid == pid -> out = out.filter { it.ref != op.t.ref || (op.t.setVideoId != null && it.setVideoId != op.t.setVideoId) }
                    op is Op.Move && op.pid == pid -> out = move(out, op.sv, op.before)
                }
            }
        }
        return out
    }

    /** [list] with the entry [sv] moved to just before entry [before] (null or not found: to the end). */
    internal fun move(list: List<Track>, sv: String, before: String?): List<Track> {
        val t = list.firstOrNull { it.setVideoId == sv } ?: return list
        val rest = list - t
        val at = rest.indexOfFirst { it.setVideoId == before }.takeIf { before != null && it >= 0 } ?: rest.size
        return rest.subList(0, at) + t + rest.subList(at, rest.size)
    }

    /**
     * Moves (entry, entry it goes before; null = the end) that turn order [old] into [new] (the same entries): one
     * pass from the front and one from the back, whichever needs fewer (a single drag up or down is one move).
     */
    internal fun moves(old: List<String>, new: List<String>): List<Pair<String, String?>> {
        if (old.toSet() != new.toSet() || old.size != new.size || old.toSet().size != old.size) return emptyList()
        val front = ArrayList<Pair<String, String?>>(); var cur = old.toMutableList()
        for (i in new.indices) if (cur[i] != new[i]) { front += new[i] to cur[i]; cur.remove(new[i]); cur.add(i, new[i]) }
        val back = ArrayList<Pair<String, String?>>(); cur = old.toMutableList()
        for (i in new.indices.reversed()) if (cur[i] != new[i]) {
            val next = new.getOrNull(i + 1)
            back += new[i] to next; cur.remove(new[i]); cur.add(if (next == null) cur.size else cur.indexOf(next), new[i])
        }
        return if (back.size < front.size) back else front
    }

    // ---- push / pull ------------------------------------------------------------------------------------------

    /** Sends queued changes in order. Network trouble keeps them queued and retries later; YouTube refusing one drops it. */
    fun push(): Job = scope.launch {
        if (!InnerTube.signedIn) return@launch
        pushLock.withLock {
            var failures = 0
            while (true) {
                val op = synchronized(ops) { ops.firstOrNull() } ?: break
                val error = runCatching { op.send() }.exceptionOrNull()
                if (error == null || (error is InnerTube.HttpError && error.code in 400..499 && error.code !in setOf(401, 408, 429))) {
                    synchronized(ops) { ops.remove(op); pending = ops.size }
                    if (error != null && op is Op.Create) giveBack(op)
                    save()
                    if (error != null) pullSoon() // YouTube said no: its copy wins
                } else {
                    failures++
                    scheduleRetry(failures)
                    break
                }
            }
        }
    }

    /**
     * YouTube refused to make a playlist: everything aimed at it would wait forever (and hold up the queue behind it),
     * so it's dropped and the songs go back into a playlist on this device instead of being lost.
     */
    private suspend fun giveBack(c: Op.Create) {
        val songs = synchronized(ops) {
            ops.filter { it.pid == c.id }.flatMap { if (it is Op.Add) listOf(it.t) else (it as? Op.AddMany)?.list.orEmpty() }.also { ops.removeAll { it.pid == c.id }; pending = ops.size }
        }
        withContext(Dispatchers.Main) { com.wetune.Library.keepHere(c.title, songs) }
    }

    private fun scheduleRetry(failures: Int) {
        retry?.cancel()
        retry = scope.launch { delay((15_000L shl (failures - 1).coerceAtMost(4)).coerceAtMost(5 * 60_000L)); push() }
    }

    private fun pullSoon() { scope.launch { delay(1500); pull(force = true) } }

    /**
     * Replaces the mirror with YouTube's library, then re-applies unsent changes. Skips when pulled in the last
     * 5 minutes unless [force]. Safe to call from anywhere; never throws.
     */
    fun pull(force: Boolean = false): Job = scope.launch {
        if (!InnerTube.signedIn) { clear(); return@launch }
        if (!force && System.currentTimeMillis() - lastPull < 5 * 60_000) return@launch
        if (!pullLock.tryLock()) return@launch
        pulling = true
        try {
            push().join()
            val r = runCatching { fetchAccount() }
            // offline or a server hiccup isn't an expired sign-in: only a signed-out answer or a 401 is
            if (r.exceptionOrNull().let { it != null && (it as? InnerTube.HttpError)?.code != 401 }) return@launch
            val a = r.getOrNull()
            if (a == null) { expired = true; return@launch }
            account = a; expired = false
            withContext(Dispatchers.Main) { com.wetune.Library.moveToYouTube() } // playlists made while signed out
            // a failing async child cancels this launch and goes to the uncaught handler (crash), so each catches its own
            // network error; a list that failed keeps its mirror copy and lastPull stays old, so the next pull retries
            fun <T> fetch(read: () -> T) = async { try { read() } catch (e: IOException) { null } }
            val l = fetch { YouTube.page(Card("VLLM", "Liked music", "", null)).tracks }
            val p = fetch { library("FEmusic_liked_playlists").cards.filter { it.browseId != "VLLM" && it.browseId != "VLSE" } }
            val al = fetch { library("FEmusic_liked_albums").cards }
            val ar = fetch { library("FEmusic_library_corpus_track_artists").cards }
            val server = listOf(l.await(), p.await(), al.await(), ar.await())
            if (server.all { it == null }) return@launch
            withContext(Dispatchers.Main) {
                @Suppress("UNCHECKED_CAST")
                (server[0] as List<Track>?)?.let { liked = it }
                @Suppress("UNCHECKED_CAST")
                (server[1] as List<Card>?)?.let { playlists = it }
                @Suppress("UNCHECKED_CAST")
                (server[2] as List<Card>?)?.let { albums = it }
                @Suppress("UNCHECKED_CAST")
                (server[3] as List<Card>?)?.let { artists = it }
                synchronized(ops) { ops.forEach { it.apply() } }
                if (server.none { it == null }) lastPull = System.currentTimeMillis()
            }
            save()
        } finally {
            pulling = false
            pullLock.unlock()
        }
    }

    /** While the app is open: pull every 5 minutes, and push the moment the network comes back. */
    fun start() {
        load()
        pull(force = true)
        scope.launch { while (true) { delay(5 * 60_000L); if (App.foreground) pull() } }
        App.ctx.getSystemService(ConnectivityManager::class.java)?.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { if (pending > 0) push() }
        })
    }

    fun signedOut() = clear()

    private fun clear() {
        synchronized(ops) { ops.clear(); pending = 0 }
        account = null; expired = false; liked = emptyList(); playlists = emptyList(); albums = emptyList(); artists = emptyList()
        lastPull = 0
        file.delete()
    }

    // ---- YouTube reads ------------------------------------------------------------------------------------------

    private fun fetchAccount(): Account? {
        val h = findFirst(InnerTube.post("account/account_menu"), "activeAccountHeaderRenderer") as? JSONObject ?: return null
        return Account(h.optJSONObject("accountName").text(), thumbnail(h.optJSONObject("accountPhoto")))
    }

    private fun library(browseId: String) = items(InnerTube.post("browse", JSONObject().put("browseId", browseId)))
    fun history(): List<Track> = library("FEmusic_history").tracks

    private const val CPN_CHARS = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-_"

    /** Tells YouTube the song was played, so it shows in history and shapes recommendations. */
    fun registerPlayback(trackingUrl: String) {
        val cpn = (1..16).map { CPN_CHARS.random() }.joinToString("")
        httpGet(trackingUrl.replace("https://s.youtube.com", InnerTube.ORIGIN) + "&ver=2&c=WEB_REMIX&cpn=$cpn", InnerTube.headers())
    }

    // ---- disk -------------------------------------------------------------------------------------------------

    private fun Card.json() = JSONObject().put("b", browseId).put("t", title).put("s", subtitle).put("a", art)
    private fun card(o: JSONObject) = Card(o.getString("b"), o.optString("t"), o.optString("s"), o.optString("a").ifEmpty { null }.takeIf { it != "null" })
    private fun JSONArray?.cards() = objects().mapNotNull { runCatching { card(it) }.getOrNull() }

    private fun save() = scope.launch { runCatching { write() } }

    @Synchronized private fun write() { // saves run in parallel on IO and share the temp file
        val o = synchronized(ops) {
            JSONObject()
                .put("account", account?.let { JSONObject().put("name", it.name).put("photo", it.photo) })
                .put("liked", JSONArray(liked.map { it.toJson() }))
                .put("playlists", JSONArray(playlists.map { it.json() }))
                .put("albums", JSONArray(albums.map { it.json() }))
                .put("artists", JSONArray(artists.map { it.json() }))
                .put("lastPull", lastPull)
                .put("ops", JSONArray(ops.map { it.json() }))
                .put("imports", JSONArray(imports.toList().takeLast(200)))
        }
        val tmp = File(file.path + ".tmp")
        tmp.writeText(o.toString())
        tmp.renameTo(file) // atomic: a crash mid-write never loses the queue
    }

    private fun load() {
        val o = runCatching { JSONObject(file.readText()) }.getOrNull() ?: return
        account = o.optJSONObject("account")?.let { Account(it.optString("name"), it.optString("photo").ifEmpty { null }) }
        liked = o.optJSONArray("liked").objects().mapNotNull { runCatching { Track.fromJson(it) }.getOrNull() }
        playlists = o.optJSONArray("playlists").cards()
        albums = o.optJSONArray("albums").cards()
        artists = o.optJSONArray("artists").cards()
        lastPull = o.optLong("lastPull")
        synchronized(ops) { o.optJSONArray("imports")?.let { a -> for (i in 0 until a.length()) imports += a.getString(i) }; ops.clear(); ops += o.optJSONArray("ops").objects().mapNotNull { Op.from(it) }; pending = ops.size }
    }
}
