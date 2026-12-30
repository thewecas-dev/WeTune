package com.wetune

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.wetune.sources.Track
import com.wetune.youtube.YouTube
import com.wetune.youtube.countOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private val book by lazy { CountBook(File(App.ctx.cacheDir, "play_counts.tsv"), appScope, { Settings.playCounts }, YouTube::counts, YouTube::songPlays) }

/** Settings › Show play counts: [t]'s public count as YouTube writes it ("1.2B plays", a video's "145M views"); "" when off, not known yet, or it has none. [first]: asked before the rest (the song menu). */
@Composable
fun playCount(t: Track, first: Boolean = false): String {
    if (!Settings.playCounts || t.source != "yt") return ""
    val life = LocalLifecycleOwner.current
    LaunchedEffect(life, t.ref, t.views) { life.repeatOnLifecycle(Lifecycle.State.STARTED) { book.watch(t, first) } } // nothing is asked, or tried again, in the background
    return countOf(t.views).ifEmpty { book.shown(t.ref).value }
}

/**
 * The play counts of YouTube songs on screen, kept for [KEEP_MS] in [file]. A page that brought a song's count (artist, album)
 * costs nothing; the rest are asked for together: [videos] answers up to 50 ids at once (null: a song, whose count
 * it leaves out), then [song] for those, [SEARCHES] at a time. All state is touched on [scope]'s one thread (Main).
 */
internal class CountBook(
    private val file: File, private val scope: CoroutineScope, private val on: () -> Boolean,
    private val videos: (List<String>) -> Map<String, String?>, private val song: (Track) -> String,
    private val settleMs: Long = 250, private val now: () -> Long = System::currentTimeMillis,
) {
    private class Entry(val text: String, val at: Long)

    private val known = HashMap<String, Entry>() // "" = asked, it has none
    private val shown = HashMap<String, MutableState<String>>()
    private val wanted = ArrayList<Track>() // one per place on screen
    private val songs = HashSet<String>() // the ids [videos] has no count for: these go to [song]
    private var worker: Job? = null
    private var loaded = false
    private var dirty = false
    private var fails = 0
    private var retryAt = 0L

    fun shown(ref: String): State<String> = shown.getOrPut(ref) { mutableStateOf(known[ref]?.text.orEmpty()) }

    /** While [t] is on screen: cancelled with its place there, so a song scrolled past is never asked for. */
    suspend fun watch(t: Track, first: Boolean = false) {
        if (!on() || t.source != "yt" || t.ref.isEmpty()) return
        val own = countOf(t.views)
        if (own.isNotEmpty()) { if (known[t.ref]?.text != own || due(t)) keep(t.ref, own) } else wanted.add(if (first) 0 else wanted.size, t)
        try {
            if (worker?.isActive != true) worker = scope.launch { work() }
            if (own.isEmpty()) awaitCancellation()
        } finally { if (own.isEmpty()) wanted.remove(t) }
    }

    private fun due(t: Track) = known[t.ref].let { it == null || now() - it.at !in 0 until KEEP_MS }

    private fun keep(ref: String, text: String) { known[ref] = Entry(text, now()); shown[ref]?.value = text; dirty = true }

    private suspend fun work() {
        if (!loaded) load()
        while (true) {
            delay(maxOf(settleMs, retryAt - now()))
            val ask = if (on()) wanted.distinctBy { it.ref }.filter(::due).take(50) else emptyList()
            if (ask.isEmpty()) { if (dirty) save() else return; continue }
            try { round(ask); fails = 0 } catch (e: CancellationException) { throw e } catch (e: Exception) { retryAt = now() + backoff(++fails) }
        }
    }

    private suspend fun round(ask: List<Track>) {
        val new = ask.filter { it.ref !in songs }
        if (new.isNotEmpty()) {
            val got = withContext(Dispatchers.IO) { videos(new.map { it.ref }) }
            for (t in new) if (t.ref in got && got[t.ref] == null) songs += t.ref else keep(t.ref, got[t.ref].orEmpty())
        }
        val asked = HashSet<String>()
        coroutineScope {
            repeat(SEARCHES) { launch {
                while (on()) {
                    val t = next(asked) ?: break
                    asked += t.ref
                    keep(t.ref, withContext(Dispatchers.IO) { song(t) })
                }
            } }
        }
    }

    /** The next song to search, from what is on screen now; null once a new one came on screen: the round ends, so it isn't kept waiting for the rest. */
    private fun next(asked: Set<String>): Track? {
        val left = wanted.filter(::due)
        return if (left.all { it.ref in songs }) left.firstOrNull { it.ref !in asked } else null
    }

    private suspend fun load() {
        val old = withContext(Dispatchers.IO) { runCatching { file.readLines() }.getOrDefault(emptyList()) }
        for (l in old) {
            val f = l.split('\t')
            if (f.size != 3 || f[0] in known) continue
            known[f[0]] = Entry(f[2], f[1].toLongOrNull() ?: continue)
            shown[f[0]]?.value = f[2]
        }
        loaded = true
    }

    private suspend fun save() {
        dirty = false
        val text = known.entries.sortedByDescending { it.value.at }.take(MAX).joinToString("\n") { (k, e) -> "$k\t${e.at}\t${e.text}" }
        withContext(Dispatchers.IO) { runCatching { file.writeText(text) } } // a cut-off write only loses counts, asked for again
    }

    companion object {
        const val KEEP_MS = 4 * 24 * 3_600_000L
        private const val MAX = 5_000
        private const val SEARCHES = 4

        /** The wait after [fails] failures in a row: 15 s, doubling, 5 minutes at most. */
        fun backoff(fails: Int): Long = (15_000L shl (fails - 1).coerceIn(0, 5)).coerceAtMost(300_000L)
    }
}
