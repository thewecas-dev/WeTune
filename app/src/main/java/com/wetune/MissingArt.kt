package com.wetune

import com.wetune.sources.Track
import com.wetune.youtube.YouTube
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Songs kept on the phone without a cover get it: up to 2026-12-27 an album opened with Go to album gave its songs none, and they went on
 * so into the queue, Continue, Recents, playlists, downloads and the play log. Asks YouTube once for each.
 */
object MissingArt {
    private val asked = HashSet<String>() // this run: YouTube has none for the ones still bare
    private val one = Mutex()
    private var logged = false // the play log is long: read once a run

    /** Called when the network is there and when the queue has bare songs. Offline it does nothing, and is called again. */
    fun fill() = appScope.launch {
        one.withLock {
            val plays = if (logged) emptyList() else PlayLog.bare()
            val songs = Library.playlists.flatMap { it.tracks } + Library.liked + Library.downloads + PlayStats.entries().map { it.t } +
                (Settings.recents() + Settings.picks()).mapNotNull { (it as? Video)?.track ?: it as? Track } + PlaybackService.live?.queued().orEmpty() + plays.map { it.track }
            for (refs in bareRefs(songs).filter { it !in asked }.chunked(50)) {
                val arts = withContext(Dispatchers.IO) { runCatching { YouTube.arts(refs) }.getOrNull() } ?: return@withLock
                asked += refs
                if (arts.isEmpty()) continue
                val f = { t: Track -> withArt(t, arts) }
                PlaybackService.live?.fillArt(f) // first: it's what shows
                Library.fillArt(f); PlayStats.fillArt(f); Settings.fillArt(f)
                PlayLog.add(plays.map { it.copy(track = f(it.track)) }.filter { it.track.art != null })
            }
            logged = true
        }
    }
}

/** The YouTube ids of the [songs] that have no cover. */
internal fun bareRefs(songs: List<Track>): List<String> = songs.filter { it.source == "yt" && it.art == null && it.ref.isNotEmpty() }.map { it.ref }.distinct()

/** [t] with its cover from [arts] (YouTube id to link), if it has none. */
internal fun withArt(t: Track, arts: Map<String, String>): Track = if (t.art != null || t.source != "yt") t else arts[t.ref]?.let { t.copy(art = it) } ?: t
