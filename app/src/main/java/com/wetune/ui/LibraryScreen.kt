package com.wetune.ui

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.wetune.Library
import com.wetune.Playback
import com.wetune.sources.Card
import com.wetune.youtube.InnerTube
import com.wetune.youtube.Sync

private val SEGMENTS = listOf("Playlists", "Albums", "Artists", "Songs", "Downloads")

@Composable
fun LibraryScreen() {
    val c = WT.c
    val state = rememberLazyListState()
    ReselectToTop(state)
    var seg by rememberSaveable { mutableIntStateOf(0) }
    val signedIn = InnerTube.signedIn
    // sideways: grids get more columns (see laidOut)
    val wideW = if (com.wetune.ui.player.isWide()) androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp else 0
    val liked = if (signedIn) Sync.liked + Library.liked.filter { it.source != "yt" } else Library.liked
    Box(Modifier.fillMaxSize()) {
        LazyColumn(state = state, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(top = statusTop(), bottom = Dock.bottomPadding(Playback.current != null))) {
            item("title", "title") {
                PageTitle("Library") {
                    Box(Modifier.size(Rows.target).press("New playlist", shape = Radius.Small) { newPlaylist() }, contentAlignment = Alignment.Center) {
                        Box(Modifier.size(36.dp).glass(Radius.Small), contentAlignment = Alignment.Center) {
                            Icon(Icons.Plus, c.on, 18.dp)
                        }
                    }
                }
            }
            item("status", "status") { SyncStatus(Modifier.padding(start = Space.l, top = Space.xs)) }
            if (!signedIn) item("signin", "signin") { SignInCard() }
            item("segments", "segments") { Segments(SEGMENTS, seg, { seg = it }, Modifier.padding(top = Space.l, bottom = Space.s)) }
            when (seg) {
                0 -> {
                    item("liked", "liked") {
                        Group(Modifier.padding(top = Space.s)) {
                            GroupRow("Liked songs", ic = Icons.HeartOn, value = "${liked.size}", last = true) { seg = 3 }
                        }
                    }
                    val yt = Sync.playlists
                    val local = Library.playlists
                    if (yt.isEmpty() && local.isEmpty()) item("empty", "empty") {
                        EmptyState(Icons.Library, "No playlists yet", "Make one here, or on YouTube Music — it shows up in both.", "New playlist") { newPlaylist() }
                    } else {
                        item("ph", "header") { SectionHeader("Your playlists") }
                        // YouTube playlists and the ones on this device, in the chosen layout (list or grid)
                        val all = yt.map { it to { Nav.open(Route.Collection(it)) } } + local.map { p ->
                            Card("local:" + p.name, p.name, "On this device · ${p.tracks.size} songs", p.tracks.firstOrNull()?.art) to { Nav.open(Route.Shelf(p.name, p.tracks, emptyList())) }
                        }
                        laidOut(all, wideW)
                    }
                }
                1 -> cards(Sync.albums, Icons.Album, "No saved albums", "Albums you save here or on YouTube Music show up here.", wideW)
                2 -> cards(Sync.artists, Icons.Artist, "No artists yet", "Artists from songs you like and subscribe to show up here.", wideW)
                3 -> if (liked.isEmpty()) item("empty", "empty") {
                    EmptyState(Icons.Heart, "No liked songs", "Tap the heart on any song. Likes sync with YouTube Music both ways.")
                } else itemsIndexed(liked, key = { _, t -> "l:" + t.id }, contentType = { _, _ -> "track" }) { i, t ->
                    TrackRow(t) { Playback.play(liked, i, from = "Playlist" to "Liked songs") }
                }
                else -> {
                    val d = Library.downloads
                    item("dl-head", "dl-head") { DownloadsHeader(d.size) }
                    val waiting = com.wetune.Downloads.queued
                    itemsIndexed(waiting, key = { _, t -> "q:" + t.id }, contentType = { _, _ -> "track" }) { _, t ->
                        val p = com.wetune.Downloads.progress[t.id]
                        TrackRow(t, swipe = false, trailing = { Txt(if (p == null) "Waiting" else "${(p * 100).toInt()}%", Type.sub, color = WT.c.onSecondary) }) {}
                    }
                    if (d.isEmpty() && waiting.isEmpty()) item("empty", "empty") {
                        EmptyState(Icons.Download, "Nothing downloaded yet", "Download songs, albums or playlists to listen when you're offline.", "Browse music") { Nav.select(Tab.Home) }
                    } else itemsIndexed(d, key = { _, t -> "d:" + t.id }, contentType = { _, _ -> "track" }) { i, t ->
                        TrackRow(t) { Playback.play(d, i, from = "Playlist" to "Downloads") }
                    }
                }
            }
        }
        CollapsedBar("Library", state)
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.cards(list: List<Card>, ic: Ic, title: String, text: String, wideW: Int) =
    if (list.isEmpty()) item("empty", "empty") { EmptyState(ic, title, text) }
    else laidOut(list.map { it to { Nav.open(Route.Collection(it)) } }, wideW)

/**
 * Albums, artists and playlists in the layout chosen in Settings › General › Library layout: rows (cover, title,
 * subtitle), or a grid of covers two or three across. Grid rows are lazy like list rows.
 */
private fun androidx.compose.foundation.lazy.LazyListScope.laidOut(list: List<Pair<Card, () -> Unit>>, wideW: Int = 0) {
    val base = when (com.wetune.Settings.libraryLayout) { "grid" -> 2; "grid3" -> 3; else -> 0 }
    // sideways ([wideW] the screen's width, dp): as many columns as fit at about the tile size portrait gives
    val across = if (base == 0 || wideW == 0) base else maxOf(base, (wideW - 20) / (if (base == 2) 240 else 160))
    if (across == 0) items(list, key = { it.first.browseId }, contentType = { "card" }) { (c, open) -> CardRow(c, open) }
    else items(list.chunked(across), key = { row -> "g:" + row.first().first.browseId }, contentType = { "grid" }) { row ->
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = Space.s)) {
            val gap = Space.m
            val size = (maxWidth - gap * (across - 1)) / across
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                row.forEach { (c, open) -> Tile(c, size = size, onClick = open) }
            }
        }
    }
}

private fun newPlaylist() = Sheet.show {
    NewPlaylistBody { name -> if (InnerTube.signedIn) Sync.createPlaylist(name) else Library.createPlaylist(name) }
}

/** "In sync with YouTube Music · 2 min ago" / "3 changes waiting to sync" / "Syncing…" (R11-A03). */
@Composable
fun SyncStatus(modifier: Modifier = Modifier) {
    val c = WT.c
    val (ic, text) = when {
        !InnerTube.signedIn -> Icons.Phone to "Saved on this device"
        Sync.expired -> Icons.Alert to "Sign-in expired — sign in again from You"
        Sync.pending > 0 -> Icons.SyncPending to "${Sync.pending} change${if (Sync.pending == 1) "" else "s"} waiting to sync"
        Sync.pulling -> Icons.Synced to "Syncing with YouTube Music…"
        Sync.lastPull > 0 -> Icons.Synced to "In sync with YouTube Music · ${DateUtils.getRelativeTimeSpanString(Sync.lastPull, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)}"
        else -> Icons.Synced to "Syncing with YouTube Music…"
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s)) {
        Icon(ic, if (Sync.pending > 0 || Sync.expired) c.onSecondary else c.success, 16.dp)
        Txt(text, Type.sub, color = c.onSecondary, lines = 2)
    }
}

/** Signed-out prompt: everything works on the device; signing in syncs it with YouTube Music. */
@Composable
fun SignInCard() {
    val c = WT.c
    Column(Modifier.padding(start = Space.l, end = Space.l, top = Space.m).fillMaxWidth().glass(Radius.Container).padding(Space.l)) {
        Txt("Sync with YouTube Music", Type.button)
        Spacer(Modifier.height(Space.xs))
        Txt("Sign in and your likes, playlists and albums stay the same here and on YouTube Music.", Type.sub, color = c.onSecondary, lines = 3)
        Spacer(Modifier.height(Space.m))
        BigButton("Sign in", Icons.You, primary = true, modifier = Modifier.fillMaxWidth()) { Nav.open(Route.Login) }
    }
}

/** Above the downloads: how many and how much space they take, and the switch for liked songs downloading on Wi-Fi. */
@Composable
private fun DownloadsHeader(count: Int) {
    val c = WT.c
    // recounted when a download finishes or is removed
    val used = androidx.compose.runtime.remember(count) { com.wetune.Downloads.usedBytes() }
    Column(Modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = Space.s), verticalArrangement = Arrangement.spacedBy(Space.s)) {
        Txt("$count ${if (count == 1) "song" else "songs"} · ${android.text.format.Formatter.formatShortFileSize(androidx.compose.ui.platform.LocalContext.current, used)}", Type.sub, color = c.onSecondary)
        // the whole row flips the switch
        Row(Modifier.heightIn(min = Rows.one).press(feel = Feel.Row) { com.wetune.Settings.autoDownloadLiked = !com.wetune.Settings.autoDownloadLiked }, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Txt("Download liked songs", Type.body)
                Txt("On Wi-Fi, every song you like is saved", Type.sub, color = c.onSecondary)
            }
            Toggle(com.wetune.Settings.autoDownloadLiked, "Download liked songs") { com.wetune.Settings.autoDownloadLiked = it }
        }
    }
}
