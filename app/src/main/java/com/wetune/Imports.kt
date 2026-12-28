package com.wetune

import android.net.ConnectivityManager
import android.net.Network
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.wetune.sources.Track
import com.wetune.youtube.InnerTube
import com.wetune.youtube.Sync
import com.wetune.youtube.YouTube
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * Playlists being imported from Spotify. Each lives in its own file while its songs are looked up and checked, never in
 * [Library] or on YouTube; it's handed over once, whole, when every song is settled (or the user saves it). A killed app
 * picks up where it was. shortcut: runs in the app's process, so Android may pause it in the background; a foreground
 * service if people import thousands of songs with the app closed.
 */
object Imports {
    enum class St { Waiting, Sure, Name, Check, Missing, Out }

    /** One Spotify song. [track]: what was found (a guess while [St.Check]); [options] to choose from; [why] to check. */
    data class Item(val w: Wanted, val st: St = St.Waiting, val track: Track? = null, val options: List<Track> = emptyList(), val why: String = "") {
        /** Its song is settled: it plays, and it will be saved. */
        val song: Track? get() = track.takeIf { st == St.Sure || st == St.Name }
        val open get() = st == St.Check || st == St.Missing
    }

    /** [saveAs]: the name it's being handed over under, written down first so a crash can't hand it over twice. [saved]: done, kept only for its open page. */
    data class Import(val id: String, val name: String, val art: String?, val items: List<Item>, val saveAs: String? = null, val saved: Boolean = false) {
        val songs: List<Track> by lazy { items.mapNotNull { it.song }.distinctBy { it.id } }
        val running get() = items.any { it.st == St.Waiting }
        val looked get() = items.count { it.st != St.Waiting }
        fun count(st: St) = items.count { it.st == st }
        val cover get() = art ?: songs.firstOrNull()?.art
    }

    var all by mutableStateOf(emptyList<Import>()); private set
    /** Why nothing moves: no connection; YouTube refuses more searches for now; or it answers with errors. */
    enum class Trouble { Offline, Busy, Down }
    /** Waiting until [next] (a clock time) before the next try. */
    data class Stall(val why: Trouble, val next: Long)

    var stalled by mutableStateOf<Stall?>(null); private set
    /** The try after a [stalled] wait is running now. */
    var trying by mutableStateOf(false); private set

    private const val IN_A_ROW = 3 // songs failing one after another: it isn't the songs
    private const val SLOWEST = 3
    private const val WRITE_EVERY = 3_000L
    /** Before every search, one at a time, and doubled each time YouTube refuses: it blocks searches that come too fast (403). About a minute for 60 songs. */
    internal var pauseMs = 500L
    internal var waitMs: (Trouble, Int) -> Long = { why, round ->
        if (why == Trouble.Busy) (60_000L shl round.coerceAtMost(5)).coerceAtMost(10 * 60_000L) else (15_000L shl round.coerceAtMost(5)).coerceAtMost(5 * 60_000L)
    }
    internal var dir = { File(App.ctx.filesDir, "imports") }
    internal var search: (String, String) -> List<Track> = { q, kind -> YouTube.searchKind(q, kind, anonymous = true).tracks }
    /** A search the user makes for one song: an ordinary one, like the Search tab's, so it works while the import's own are refused. */
    internal var byHand: (String, String) -> List<Track> = { q, kind -> YouTube.searchKind(q, kind).tracks }
    /** Hands a finished playlist over to YouTube (signed in) or this device, on disk before it returns. */
    internal var deliver: suspend (Import, String, List<Track>) -> Unit = { im, name, songs ->
        if (InnerTube.signedIn) Sync.importPlaylist(im.id, name, songs, im.art ?: songs.firstOrNull()?.art)
        else withContext(Dispatchers.Main) { Library.addPlaylist(name, songs) }
        toast(if (InnerTube.signedIn) "Saving “$name” to YouTube Music" else "Saved “$name” on this phone")
    }
    /** Whether [deliver] already happened for it (the app died before its file was cleared). */
    internal var delivered: (Import) -> Boolean = { im ->
        Sync.imported(im.id) || Library.playlists.any { p -> p.name == im.saveAs && p.tracks.map { it.id } == im.songs.map { it.id } }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val again = Channel<Unit>(Channel.CONFLATED)
    private val saving = Mutex()
    // the worker's own (one coroutine)
    private val fails = HashMap<Pair<String, Int>, Int>()
    private var inARow = 0
    private var round = 0
    private var slow = 0
    private var answers = 0
    private var lastGood = "Blinding Lights" // a search that YouTube answers, to tell its trouble from one song's
    private var wroteAt = 0L

    /** Once per launch: picks up unfinished imports, then looks songs up whenever there are some. */
    fun start() {
        scope.launch {
            load()
            for (x in wake) {
                while (true) {
                    val (id, i) = next() ?: break
                    lookUp(id, i)
                    if (get(id)?.running == false) { write(id); finish(id) }
                }
                fails.clear(); inARow = 0; round = 0; stalled = null; trying = false
            }
        }
        wake.trySend(Unit)
        App.ctx.getSystemService(ConnectivityManager::class.java)?.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { retry() }
        })
    }

    internal suspend fun reload() { load(); wake.trySend(Unit) } // tests

    /** Try again now instead of waiting out the pause. */
    fun retry() {
        if (stalled != null) trying = true
        again.trySend(Unit)
        wake.trySend(Unit)
    }

    // ---- what the user does ----------------------------------------------------------------------------------

    fun add(list: SpotifyList): Import {
        val im = synchronized(this) {
            Import(java.util.UUID.randomUUID().toString(), freeName(list.name, names(null)), list.art, list.songs.map { Item(it) }).also { all = listOf(it) + all }
        }
        scope.launch { write(im.id) }
        wake.trySend(Unit)
        return im
    }

    /** [t] is the song for item [i]. */
    fun choose(id: String, i: Int, t: Track) = settle(id) { n, x -> if (n == i) x.copy(st = St.Sure, track = t, options = emptyList(), why = "") else x }
    /** Leaves out every item [which] picks. */
    fun leaveOut(id: String, which: (Int, Item) -> Boolean) = settle(id) { n, x -> if (which(n, x)) x.copy(st = St.Out, options = emptyList()) else x }
    /** Saves it as it stands: unsure songs take the best guess ([guess]) or go, and what wasn't found goes. */
    fun saveNow(id: String, guess: Boolean) = settle(id) { _, x ->
        if (x.st == St.Check && guess) x.copy(st = St.Sure, options = emptyList(), why = "") else if (x.open) x.copy(st = St.Out, options = emptyList()) else x
    }
    /** Stops looking; what was found so far is kept. */
    fun stop(id: String) = leaveOut(id) { _, x -> x.st == St.Waiting }

    fun cancel(id: String) {
        synchronized(this) { all = all.filter { it.id != id } }
        retry() // a worker waiting on it moves on to the next import
        scope.launch { delete(id) }
    }

    private fun settle(id: String, f: (Int, Item) -> Item) {
        edit(id) { it.copy(items = it.items.mapIndexed(f)) }
        if (get(id)?.running == false) retry()
        scope.launch { write(id); finish(id) }
    }

    // ---- the work --------------------------------------------------------------------------------------------

    @Synchronized private fun edit(id: String, f: (Import) -> Import) { all = all.map { if (it.id == id && !it.saved) f(it) else it } }
    private fun get(id: String) = all.firstOrNull { it.id == id }

    /** The next song to look up, in any import; one that failed goes behind all the others. */
    private fun next(): Pair<String, Int>? = all.filter { !it.saved }.flatMap { im -> im.items.indices.filter { im.items[it].st == St.Waiting }.map { im.id to it } }.minByOrNull { fails[it] ?: 0 }

    /** Null: YouTube is fine and this search is what it doesn't take (or our reading of the answer broke). */
    internal fun trouble(e: Throwable): Trouble? = when (e) {
        is InnerTube.HttpError -> when (e.code) { 400 -> null; 403, 429 -> Trouble.Busy; else -> Trouble.Down }
        is IOException -> Trouble.Offline
        is org.json.JSONException -> Trouble.Down // a web page instead of an answer
        else -> null
    }

    /** One search, never faster than YouTube likes. */
    private fun ask(q: String, kind: String): List<Track> {
        Thread.sleep(pauseMs shl slow)
        return search(q, kind).also { lastGood = q; if (++answers % 50 == 0 && slow > 0) slow-- }
    }

    /** One song. A failure sends it to the back; a second one asks YouTube something it answered before: if that works, it's this song, not YouTube. */
    private suspend fun lookUp(id: String, i: Int) {
        val w = get(id)?.items?.getOrNull(i)?.w ?: return
        val r = runCatching { SongMatch.find(w, ::ask) }
        val e = r.exceptionOrNull()
        var why = e?.let(::trouble)
        if (why != null) {
            val n = (fails[id to i] ?: 0) + 1
            fails[id to i] = n; inARow++
            if (why != Trouble.Busy && n == 1 && inARow < IN_A_ROW) return
            if (why != Trouble.Busy && n > 1) why = runCatching { ask(lastGood, "songs") }.exceptionOrNull()?.let { trouble(it) ?: why }
            if (why != null) return pause(why)
        }
        inARow = 0; round = 0; stalled = null; trying = false
        if (e != null) android.util.Log.w("WeTune", "import: a song was given up: ${e.javaClass.simpleName}")
        val m = r.getOrDefault(SongMatch.Result(SongMatch.Verdict.Missing, why = "YouTube Music gave no answer for this one"))
        edit(id) { im -> im.copy(items = im.items.mapIndexed { n, x -> if (n != i || x.st != St.Waiting) x else Item(w, St.valueOf(m.verdict.name), m.track, m.options, m.why) }) }
        if (System.currentTimeMillis() - wroteAt > WRITE_EVERY) write(id)
    }

    /** Waits before the next try, longer each time; Try now ends it at once and doesn't make the next one longer. */
    private suspend fun pause(why: Trouble) {
        if (why == Trouble.Busy) slow = (slow + 1).coerceAtMost(SLOWEST)
        val ms = waitMs(why, round)
        again.tryReceive() // an old tap
        stalled = Stall(why, System.currentTimeMillis() + ms); trying = false
        if (withTimeoutOrNull(ms) { again.receive() } == null) round++
        trying = true
    }

    /** Hands the import over once nothing in it is open. Its name is on disk first, and its file goes only after: never twice. */
    private suspend fun finish(id: String) = saving.withLock {
        val im = get(id)?.takeIf { !it.saved && it.items.none { x -> x.st == St.Waiting || x.open } && it.songs.isNotEmpty() } ?: return@withLock
        val done = runCatching {
            if (delivered(im)) return@runCatching
            val name = freeName(im.name, names(id))
            edit(id) { it.copy(saveAs = name) }
            write(id)
            deliver(im, name, im.songs)
        }
        done.exceptionOrNull()?.let { android.util.Log.w("WeTune", "import not saved", it); toast("Couldn't save “${im.name}”"); return@withLock } // its page keeps a Save button
        edit(id) { it.copy(saved = true) }
        delete(id)
    }

    private fun names(except: String?): Set<String> =
        (Sync.playlists.map { it.title } + Library.playlists.map { it.name } + all.filter { it.id != except && !it.saved }.map { it.name }).toSet()

    /** [name], or "name 2", "name 3"… when it's taken. Pure, so it's tested. */
    internal fun freeName(name: String, taken: Set<String>): String {
        val low = taken.mapTo(HashSet()) { it.trim().lowercase() }
        return generateSequence(1) { it + 1 }.map { if (it == 1) name else "$name $it" }.first { it.lowercase() !in low }
    }

    // ---- disk -----------------------------------------------------------------------------------------------

    private val disk = Any()

    /** Atomic: a crash mid-write leaves the last good copy. Nothing is written for an import that's gone or handed over. */
    private fun write(id: String) = synchronized(disk) {
        val im = get(id)?.takeIf { !it.saved } ?: return
        wroteAt = System.currentTimeMillis()
        runCatching {
            val d = dir().apply { mkdirs() }
            val tmp = File(d, "$id.tmp")
            tmp.writeText(toJson(im).toString())
            tmp.renameTo(File(d, "$id.json"))
        }
        Unit
    }

    private fun delete(id: String) = synchronized(disk) { runCatching { File(dir(), "$id.json").delete() }; Unit }

    private suspend fun load() {
        val read = dir().listFiles { f -> f.name.endsWith(".json") }.orEmpty().sortedByDescending { it.lastModified() }
            .mapNotNull { f -> runCatching { fromJson(JSONObject(f.readText())) }.getOrNull() }
        synchronized(this) { all = all + read.filter { r -> all.none { it.id == r.id } } }
        read.forEach { im -> if (im.saveAs != null && runCatching { delivered(im) }.getOrDefault(false)) cancel(im.id) else finish(im.id) }
    }

    internal fun toJson(im: Import): JSONObject = JSONObject().put("id", im.id).put("name", im.name).put("art", im.art).put("saveAs", im.saveAs)
        .put("items", JSONArray(im.items.map { x ->
            JSONObject().put("t", x.w.title).put("a", JSONArray(x.w.artists)).put("al", x.w.album).put("d", x.w.durationMs).put("s", x.st.name)
                .put("m", x.track?.toJson()).put("why", x.why).apply { if (x.options.isNotEmpty()) put("o", JSONArray(x.options.map { it.toJson() })) }
        }))

    internal fun fromJson(o: JSONObject) = Import(
        o.getString("id"), o.getString("name"), o.str("art"),
        o.getJSONArray("items").objects().map { x ->
            val a = x.optJSONArray("a")
            Item(
                Wanted(x.getString("t"), (0 until (a?.length() ?: 0)).map { a!!.getString(it) }, x.optString("al"), x.optLong("d")),
                St.valueOf(x.getString("s")), x.optJSONObject("m")?.let(Track::fromJson), x.optJSONArray("o").objects().map(Track::fromJson), x.optString("why"),
            )
        },
        o.str("saveAs"),
    )
}
