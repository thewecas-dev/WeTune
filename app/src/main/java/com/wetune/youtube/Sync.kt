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
 *   re-applies whatever is still pending, so changes made on YouTube Music show here and ours are never lost;
 * - a sent change stays laid over every copy asked for before it, or up to [SETTLE] after it (YouTube may still answer with its old list).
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
    /** A change YouTube has taken, and when: kept while the app runs, as an opened page keeps the copy it loaded before. */
    private class Sent(val op: Op, val at: Long)
    private val sent = mutableListOf<Sent>()
    private const val SENT_MOST = 500 // shortcut: a page left open through more changes than this shows its old copy of the first; tie it to the open pages if that is ever seen
    private val made = HashMap<String, String>() // local id to YouTube's: a page opened before still uses the first
    const val SETTLE = 60_000L
    private var settle: Job? = null
    private val imports = LinkedHashSet<String>() // imports already handed over (Imports.kt): never taken twice
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pushLock = Mutex()
    private val pullLock = Mutex()
    private var retry: Job? = null
    internal var dir: () -> File = { App.ctx.filesDir }
    private val file get() = File(dir(), "sync.json")
    internal var post: (String, JSONObject) -> JSONObject = { path, body -> InnerTube.post(path, body) } // tests put their own folder and answers here

    // ---- changes ---------------------------------------------------------------------------------------------

    /** One change waiting to reach YouTube. [apply] edits the mirror; [send] performs it (blocking). */
    private sealed class Op {
        abstract fun json(): JSONObject
        abstract fun apply()
        abstract fun send()
        /** The playlist this change edits ("" for others); a local id is swapped for YouTube's once created. */
        open var pid: String = ""
        /** The songs it adds, and once sent the entry ids YouTube gave them (by song). */
        open val adds: List<Track> get() = emptyList()
        var entries: Map<String, String> = emptyMap()
        /** What it does to the playlist's song count. */
        open val delta: Int get() = adds.size

        data class Like(val t: Track, val on: Boolean) : Op() {
            override fun json() = JSONObject().put("k", "like").put("t", t.toJson()).put("on", on)
            override fun apply() { liked = if (on) listOf(t) + liked.filter { it.ref != t.ref } else liked.filter { it.ref != t.ref } }
            override fun send() { post(if (on) "like/like" else "like/removelike", target("videoId", t.ref)) }
        }

        /** Save or remove an album / playlist in the library. [saveId] is the playlist id YouTube's like button uses. */
        data class Save(val card: Card, val saveId: String, val on: Boolean) : Op() {
            override fun json() = JSONObject().put("k", "save").put("c", card.json()).put("s", saveId).put("on", on)
            override fun apply() {
                val album = card.browseId.startsWith("MPRE")
                fun List<Card>.edit() = if (on) listOf(card) + filter { it.browseId != card.browseId } else filter { it.browseId != card.browseId }
                if (album) albums = albums.edit() else playlists = playlists.edit()
            }
            override fun send() { post(if (on) "like/like" else "like/removelike", target("playlistId", saveId.removePrefix("VL"))) }
        }

        data class Add(override var pid: String, val t: Track) : Op() {
            override fun json() = JSONObject().put("k", "add").put("p", pid).put("t", t.toJson())
            override val adds get() = listOf(t)
            override fun apply() {}
            override fun send() { entries = edit(pid, listOf(adding(t.ref))) }
        }

        /** Many songs in one request; [tried]: a send may have got through unanswered, so YouTube's copy is read before the next. */
        data class AddMany(override var pid: String, val list: List<Track>) : Op() {
            @Volatile var tried = false
            private var refused = 0
            override val adds get() = list
            override fun json() = JSONObject().put("k", "addmany").put("p", pid).put("ts", JSONArray(list.map { it.toJson() })).put("tried", tried)
            override fun apply() {}
            override fun send() {
                if (pid.startsWith("local-")) throw IOException("Playlist not created yet")
                try {
                    addOnce(
                        list.map { it.ref }, tried, there = { YouTube.page(Card(pid, "", "", null)).tracks.filter { it.setVideoId != null }.map { it.ref } }, remember = { tried = true; write() },
                        send = { refs -> entries += edit(pid, refs.map(::adding)) },
                    )
                } catch (e: InnerTube.HttpError) {
                    // 403 is mostly YouTube's bot check: worth waiting out before these songs are given up
                    if (e.code == 403 && ++refused < 10) throw IOException(e.message, e) else throw e
                }
            }
        }

        data class Remove(override var pid: String, val t: Track) : Op() {
            var entry = t.setVideoId
            override val delta get() = -1
            override fun json() = JSONObject().put("k", "remove").put("p", pid).put("t", t.toJson()).put("sv", entry)
            override fun apply() {}
            override fun send() {
                // added here a moment ago: its entry id came with the answer to that
                if (entry == null) entry = synchronized(ops) { sent.lastOrNull { it.op.pid == pid && t.ref in it.op.entries }?.op?.entries?.get(t.ref) }
                edit(pid, listOf(JSONObject().put("action", "ACTION_REMOVE_VIDEO").put("removedVideoId", t.ref).put("setVideoId", entry)))
            }
        }

        /** [id] starts as a local id ("local-…") and is swapped for YouTube's once created. */
        data class Create(val id: String, val title: String, val art: String? = null) : Op() {
            /** The account's playlists of this name before the first try; null: not tried yet. */
            @Volatile var seen: List<String>? = null
            override fun json() = JSONObject().put("k", "create").put("id", made[id] ?: id).put("title", title).put("art", art).apply { seen?.let { put("seen", JSONArray(it)) } }
            override fun apply() { val now = made[id] ?: id; if (playlists.none { it.browseId == now }) playlists = listOf(Card(now, title, "Playlist", art)) + playlists }
            override fun send() = if (!id.startsWith("local-")) Unit /* made, then killed before that was saved */ else remap(id, createOnce(title, seen, listed = { library("FEmusic_liked_playlists").cards }, remember = { seen = it; write() }) {
                "VL" + post("playlist/create", JSONObject().put("title", title).put("privacyStatus", "PRIVATE"))
                    .optString("playlistId").ifEmpty { throw IOException("YouTube didn't create the playlist") }
            })
        }

        data class Delete(override var pid: String) : Op() {
            override fun json() = JSONObject().put("k", "delete").put("p", pid)
            override fun apply() { playlists = playlists.filter { it.browseId != pid } }
            override fun send() { post("playlist/delete", JSONObject().put("playlistId", pid.removePrefix("VL"))) }
        }

        data class Rename(override var pid: String, val title: String) : Op() {
            override fun json() = JSONObject().put("k", "rename").put("p", pid).put("title", title)
            override fun apply() { playlists = playlists.map { if (it.browseId == pid) it.copy(title = title) else it } }
            override fun send() { edit(pid, listOf(JSONObject().put("action", "ACTION_SET_PLAYLIST_NAME").put("playlistName", title))) }
        }

        /** Moves the entry [sv] (a setVideoId) to just before entry [before]; null: to the end. */
        data class Move(override var pid: String, val sv: String, val before: String?) : Op() {
            /** The entries' order after it: once sent it's laid over by this, as a move made twice can end elsewhere. */
            var order: List<String>? = null
            override fun json() = JSONObject().put("k", "move").put("p", pid).put("sv", sv).put("before", before)
            override fun apply() {}
            override fun send() { edit(pid, listOf(JSONObject().put("action", "ACTION_MOVE_VIDEO_BEFORE").put("setVideoId", sv).apply { if (before != null) put("movedSetVideoIdSuccessor", before) })) }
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

    private fun adding(ref: String) = JSONObject().put("action", "ACTION_ADD_VIDEO").put("addedVideoId", ref)

    /** Sends [actions]; the entry ids YouTube gave the songs they added, by song. */
    private fun edit(pid: String, actions: List<JSONObject>): Map<String, String> {
        if (pid.startsWith("local-")) throw IOException("Playlist not created yet") // its Create is still ahead in the queue
        val r = post("browse/edit_playlist", JSONObject().put("playlistId", pid.removePrefix("VL")).put("actions", JSONArray(actions)))
        // a refusal comes as a normal answer too; any other status, or none, is a yes: a good change is never undone
        if (r.optString("status") == "STATUS_FAILED") throw InnerTube.HttpError(400, "YouTube didn't change the playlist")
        return r.optJSONArray("playlistEditResults").objects().mapNotNull { it.optJSONObject("playlistEditVideoAddedResultData") }
            .filter { it.optString("setVideoId").isNotEmpty() }.associate { it.optString("videoId") to it.optString("setVideoId") }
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

    /** A playlist made offline got its YouTube id: point everything still queued (and the mirror) at it. */
    private fun remap(local: String, real: String) = synchronized(ops) {
        made[local] = real
        ops.forEach { if (it.pid == local) it.pid = real }
        playlists = playlists.map { if (it.browseId == local) it.copy(browseId = real) else it }.distinctBy { it.browseId } // a pull may have brought it already
    }

    private fun queue(op: Op) {
        synchronized(ops) {
            op.pid = made[op.pid] ?: op.pid
            ops += op; pending = ops.size
            op.apply()
            count(op.pid, op.delta)
        }
        save()
        push()
    }

    private val COUNT = Regex("(?<![\\d,])(\\d[\\d,]*) (song|track)s?\\b")

    /** Library's "16 songs" for playlist [pid], [by] more. Once per change, not in [Op.apply]: that one repeats. */
    private fun count(pid: String, by: Int) {
        if (by != 0) playlists = playlists.map { c ->
            if (c.browseId != pid) c else c.copy(subtitle = COUNT.replace(c.subtitle) {
                val n = (it.groupValues[1].replace(",", "").toInt() + by).coerceAtLeast(0)
                "%,d %s".format(java.util.Locale.ROOT, n, it.groupValues[2]) + if (n == 1) "" else "s"
            })
        }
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
    fun reorderPlaylist(pid: String, old: List<Track>, new: List<Track>) {
        var cur = old
        moves(old.mapNotNull { it.setVideoId }, new.mapNotNull { it.setVideoId }).forEach { (sv, before) ->
            cur = move(cur, sv, before)
            queue(Op.Move(pid, sv, before).apply { order = cur.mapNotNull { it.setVideoId } })
        }
    }
    fun deletePlaylist(id: String) {
        val pid = synchronized(ops) { made[id] ?: id }
        if (!pid.startsWith("local-")) return queue(Op.Delete(pid))
        // never reached YouTube: drop its create and everything aimed at it instead of sending anything
        synchronized(ops) { ops.removeAll { (it is Op.Create && it.id == pid) || it.pid == pid }; pending = ops.size }
        Op.Delete(pid).apply()
        save()
    }

    /** The name of playlist [id] in your library, with a rename made here; null: not in it. */
    fun title(id: String): String? = (synchronized(ops) { made[id] } ?: id).let { now -> playlists.firstOrNull { it.browseId == now }?.title }

    private fun since(at: Long) = sent.filter { it.at + SETTLE > at }

    /** Whether playlist [pid], asked for at [at], came so soon after a change made here that it may be YouTube's old copy. */
    fun settling(pid: String, at: Long) = synchronized(ops) { since(at).any { it.op.pid == pid } }

    /** A playlist's songs with the changes made here laid over YouTube's copy, asked for at [at]: the unsent ones, and those it may not have yet. */
    fun overlay(pid: String, tracks: List<Track>, at: Long = System.currentTimeMillis()): List<Track> {
        var out = tracks
        synchronized(ops) {
            val id = made[pid] ?: pid
            fun lay(op: Op, sentAt: Long?) {
                val order = (op as? Op.Move)?.order
                when {
                    op.pid != id -> {}
                    op.adds.isNotEmpty() -> out = out + op.adds.distinctBy { it.ref }.filter { t -> out.none { it.ref == t.ref } }.map { it.copy(setVideoId = op.entries[it.ref]) }
                    op is Op.Remove -> out = out.filter { it.ref != op.t.ref || (op.entry != null && it.setVideoId != op.entry) }
                    op is Op.Move && sentAt != null && order != null -> out = arrange(out, order)
                    op is Op.Move && (sentAt == null || at < sentAt) -> out = move(out, op.sv, op.before)
                }
            }
            since(at).forEach { lay(it.op, it.at) }
            ops.forEach { lay(it, null) }
        }
        return out
    }

    /** [list] with the entries named in [order] in that order; the others keep their places. */
    private fun arrange(list: List<Track>, order: List<String>): List<Track> {
        val place = order.withIndex().associate { it.value to it.index }
        val known = list.filter { it.setVideoId in place }.sortedBy { place[it.setVideoId] }.iterator()
        return list.map { if (it.setVideoId in place) known.next() else it }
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
                    synchronized(ops) {
                        if (ops.remove(op)) { // not signed out meanwhile
                            if (error == null) { sent += Sent(op, System.currentTimeMillis()); if (sent.size > SENT_MOST) sent.removeAt(0) } else count(op.pid, -op.delta)
                            if (error != null && op is Op.Move) ops.forEach { if (it is Op.Move && it.pid == op.pid) it.order = null } // theirs counted on this one
                        }
                        pending = ops.size
                    }
                    if (error != null && op is Op.Create) giveBack(op)
                    runCatching { write() } // on disk before the next goes out: killed in between, at most this one is sent again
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
            if (account != null && account?.name != a.name) synchronized(ops) { sent.clear() } // signed in again as someone else
            account = a; expired = false
            withContext(Dispatchers.Main) { com.wetune.Library.moveToYouTube() } // playlists made while signed out
            val at = System.currentTimeMillis()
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
                mirror(server[0] as List<Track>?, server[1] as List<Card>?, server[2] as List<Card>?, server[3] as List<Card>?, at)
                if (server.none { it == null }) lastPull = System.currentTimeMillis()
            }
            // laid over by changes just sent: read again once they've settled, so one made elsewhere since isn't hidden for longer (once: a clock set back would put them ahead for hours)
            if (synchronized(ops) { since(at).any { it.at <= at + SETTLE } }) { settle?.cancel(); settle = scope.launch { delay(SETTLE); pull(force = true) } }
            save()
        } finally {
            pulling = false
            pullLock.unlock()
        }
    }

    /** Takes over YouTube's lists as asked for at [at] (null: that one failed). */
    internal fun mirror(l: List<Track>?, p: List<Card>?, al: List<Card>?, ar: List<Card>?, at: Long) = synchronized(ops) {
        val ours = since(at).map { it.op } + ops
        l?.let { liked = it }
        p?.let { theirs ->
            // a count can't tell which changes it has: ours has them all
            val counted = ours.filter { it.delta != 0 }.mapTo(HashSet()) { it.pid }
            val mine = playlists.filter { it.browseId in counted && COUNT.containsMatchIn(it.subtitle) }.associateBy { it.browseId }
            playlists = theirs.map { c -> mine[c.browseId]?.let { c.copy(subtitle = it.subtitle) } ?: c }
        }
        al?.let { albums = it }
        ar?.let { artists = it }
        ours.forEach { it.apply() }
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
        synchronized(ops) { ops.clear(); sent.clear(); made.clear(); pending = 0 }
        account = null; expired = false; liked = emptyList(); playlists = emptyList(); albums = emptyList(); artists = emptyList()
        lastPull = 0
        file.delete()
    }

    // ---- YouTube reads ------------------------------------------------------------------------------------------

    private fun fetchAccount(): Account? {
        val h = findFirst(post("account/account_menu", JSONObject()), "activeAccountHeaderRenderer") as? JSONObject ?: return null
        return Account(h.optJSONObject("accountName").text(), thumbnail(h.optJSONObject("accountPhoto")))
    }

    private fun library(browseId: String) = items(post("browse", JSONObject().put("browseId", browseId)))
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
                .put("sent", JSONArray(since(System.currentTimeMillis()).map { it.op.json().put("at", it.at) }))
                .put("made", JSONObject(made as Map<*, *>)) // a change aimed at an old local id would hold up the queue for good
                .put("imports", JSONArray(imports.toList().takeLast(200)))
        }
        val tmp = File(file.path + ".tmp")
        tmp.writeText(o.toString())
        tmp.renameTo(file) // atomic: a crash mid-write never loses the queue
    }

    internal fun load() {
        val o = runCatching { JSONObject(file.readText()) }.getOrNull() ?: return
        account = o.optJSONObject("account")?.let { Account(it.optString("name"), it.optString("photo").ifEmpty { null }) }
        liked = o.optJSONArray("liked").objects().mapNotNull { runCatching { Track.fromJson(it) }.getOrNull() }
        playlists = o.optJSONArray("playlists").cards()
        albums = o.optJSONArray("albums").cards()
        artists = o.optJSONArray("artists").cards()
        lastPull = o.optLong("lastPull")
        synchronized(ops) { o.optJSONObject("made")?.let { m -> m.keys().forEach { made[it] = m.getString(it) } }; o.optJSONArray("imports")?.let { a -> for (i in 0 until a.length()) imports += a.getString(i) }; o.optJSONArray("sent").objects().forEach { s -> Op.from(s)?.let { sent += Sent(it, minOf(s.optLong("at"), System.currentTimeMillis())) } }; ops.clear(); ops += o.optJSONArray("ops").objects().mapNotNull { Op.from(it) }; pending = ops.size }
    }
}
