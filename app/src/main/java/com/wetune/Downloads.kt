package com.wetune

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.wetune.lyrics.Kept
import com.wetune.sources.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.IOException

/** Saves songs into app storage so they play offline. Two at a time; the rest wait their turn. */
object Downloads {
    /** Songs waiting or downloading, in the order asked for. */
    var queued by mutableStateOf(listOf<Track>()); private set
    /** Track id → 0..1 for the ones downloading now. */
    var progress by mutableStateOf(mapOf<String, Float>()); private set
    val active: Set<String> get() = queued.mapTo(HashSet()) { it.id }

    private val slots = Semaphore(2)

    /** Where they live; replaced in tests. */
    internal var dir: () -> File = { File(App.ctx.filesDir, "downloads") }

    fun file(t: Track) = File(dir(), t.id.hash("SHA-1"))

    /** Bytes the downloaded songs take. */
    fun usedBytes(): Long = dir().listFiles()?.sumOf { it.length() } ?: 0L

    fun download(t: Track, quiet: Boolean = false) = io {
        if (t.source == "local" || file(t).exists() || queued.any { it.id == t.id }) return@io
        withContext(Dispatchers.Main) { queued = queued + t }
        try {
            slots.withPermit { fetch(t) }
            withContext(Dispatchers.Main) { Library.addDownload(t) }
            Lyrics.keepSoon(t)
            if (!quiet) toast("Downloaded ${t.title}")
        } finally {
            withContext(Dispatchers.Main) { queued = queued.filter { it.id != t.id }; progress = progress - t.id }
        }
    }

    private suspend fun fetch(t: Track) {
        var url = Resolver.streamUrl(t.source, t.ref, high = true)
        val f = file(t)
        f.parentFile!!.mkdirs()
        val tmp = File(f.path + ".part")
        var body: okhttp3.ResponseBody? = null
        // YouTube turns some addresses down partway (403): the rest of the same file then comes from a new one
        fun open(range: String?) {
            for (n in 1..4) {
                val r = http.newCall(Request.Builder().url(url).header("User-Agent", UA).apply { if (range != null) header("Range", range) }.build()).execute()
                if (r.isSuccessful) { body = r.body!!; return }
                r.close()
                if (r.code != 403 || n == 4) throw IOException("Download failed (${r.code})")
                Resolver.forget(t.source, t.ref)
                url = sameStream(url, Resolver.streamUrl(t.source, t.ref, high = true))
            }
        }
        val size = youtubeSize(url)
        // YouTube's in pieces, at full speed (see RangedSource)
        val pieces = size?.let { Pieces(it, { at, n -> open("bytes=$at-${at + n - 1}") }, { b, o, n -> body!!.byteStream().read(b, o, n) }, { body!!.close() }) }
        try {
            if (pieces != null) pieces.next() else open(null)
            val total = size ?: body!!.contentLength().takeIf { it > 0 }
            var done = 0L; var shown = -1
            tmp.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = pieces?.read(buf, 0, buf.size) ?: body!!.byteStream().read(buf); if (n < 0) break
                    out.write(buf, 0, n); done += n
                    val pct = if (total != null) (done * 100 / total).toInt() else -1
                    if (pct >= 0 && pct != shown) { shown = pct; withContext(Dispatchers.Main) { progress = progress + (t.id to pct / 100f) } }
                }
            }
        } finally { body?.close() }
        if (!tmp.renameTo(f)) throw IOException("Couldn't save the download")
    }

    fun delete(t: Track) {
        file(t).delete()
        Kept.file(t).delete()
        Library.removeDownload(t)
    }

    /** On Wi-Fi, or another connection that isn't metered. */
    fun unmetered() = App.ctx.getSystemService(android.net.ConnectivityManager::class.java)?.isActiveNetworkMetered == false

    /** With "Download liked songs" on and an unmetered connection (Wi-Fi), fetches liked songs not saved yet. */
    fun autoLiked() {
        if (!Settings.autoDownloadLiked) return
        if (!unmetered()) return
        (com.wetune.youtube.Sync.liked + Library.liked).distinctBy { it.id }
            .filter { it.source != "local" && !file(it).exists() }
            .forEach { download(it, quiet = true) }
    }
}
