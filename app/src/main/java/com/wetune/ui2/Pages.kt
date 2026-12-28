package com.wetune.ui2

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import com.wetune.Library
import com.wetune.Playback
import com.wetune.Settings
import com.wetune.Video
import com.wetune.sources.Card
import com.wetune.sources.Track
import com.wetune.ui2.kit.*

/*
 * The You sheet's and Library's song lists (Liked songs, Downloads, History), and the Now Playing room placeholder
 * (the real room is phase 7, ui2/np/).
 */

private fun LazyListScope.songs(list: List<Track>, key: String, from: Pair<String, String>?) =
    itemsIndexed(list, key = { i, t -> "$key:$i:${t.id}" }, contentType = { _, _ -> "song" }) { i, t -> SongRow(t) { Playback.play(list, i, from) } }

/**
 * Liked songs, Downloads and History: a mood page's hero (2026-12-24, the user; History 2026-12-27), its wall and colour
 * from the newest covers (the page's colour from the newest one, as an Explore page's from its first), then the songs
 * (History: what was played and opened, newest first).
 */
@Composable
fun GroupPage(r: Route2.Group, list: LazyListState, pad: PaddingValues, onOpen: (Card, Origin?) -> Unit) {
    val liked = r.id == "liked"
    val history = r.id == "history"
    val recents = remember(history, Settings.recentItems) { if (history) Settings.recents() else emptyList() }
    val songs = if (liked) likedSongs() else if (history) remember(recents) { SearchSections.played(recents) } else Library.downloads
    val from = "Playlist" to r.title
    val covers = remember(if (history) recents.isEmpty() else songs) { // History keeps the wall it opened with: every song change would swap all its pictures
        CoverWall.arts(if (history) recents.map(::artOf) else songs.take(WALL_SONGS).map { it.art })
    }
    val open = opener(onOpen)
    val tint = rememberPageTint(covers.firstOrNull())
    val frost = androidx.compose.animation.animateColorAsState(tint ?: T2.c.frost.copy(alpha = 1f), Motion2.fade(), label = "pageFrost")
    CompositionLocalProvider(LocalFrostTint provides remember(frost) { { frost.value } }) { LazyColumn(Modifier.fillMaxSize().pageTint(r.key, tint), list, pad) {
        item(BROWSE_HEAD) {
            BrowseHero(
                list, pad.calculateTopPadding(), r.title, if (liked) Icons2.HeartOn else if (history) Icons2.History else Icons2.Downloaded, tint, covers.size,
                if (liked) LibraryGrid.likedLine(songs.size) else if (history) LibraryGrid.historyLine(songs.size, recents.size - songs.size) else LibraryGrid.downloadsLine(songs.size, com.wetune.Downloads.usedBytes()),
                actions = songs.isNotEmpty(),
                onShuffle = if (songs.size > 1) ({ Playback.play(songs.shuffled(), 0, from) }) else null,
                onPlay = { Playback.play(songs, 0, from) },
            ) { i, size -> ArtImage(i?.let(covers::getOrNull), Modifier.matchParentSize(), Shape2.cover(size), size = size, note = false) }
        }
        if (liked) {
            if (songs.isEmpty()) item("empty") { Note("No liked songs yet", "Swipe a song left, or tap the heart, to like it.") }
        } else if (history) {
            if (recents.isEmpty()) item("empty") { Note("Nothing here yet", "Songs you play and albums, playlists and artists you open show here.") }
            itemsIndexed(recents, key = { i, x -> "h:$i:${com.wetune.recentKey(x)}" }, contentType = { _, x -> if (x is Card) "card" else "song" }) { _, x ->
                when (x) {
                    is Track -> SongRow(x) { Playback.playSong(x) }
                    is Video -> SongRow(x.track) { Playback.playSong(x.track) }
                    is Card -> CollectionRow(x.art, x.title, Kinds.line(x.subtitle), round = Kinds.artist(x), thread = x.browseId) { openOrPlay(x) { open.row(it) } }
                }
            }
        } else {
            item("auto") { SettingSwitchRow(Icons2.Download, "Download liked songs", Settings.autoDownloadLiked, sub = "On Wi-Fi, by themselves") { Settings.autoDownloadLiked = it } }
            // in progress: each queued song with "Waiting" or its percent and a ring (1.4.0 showed these too)
            val waiting = com.wetune.Downloads.queued
            if (waiting.isNotEmpty()) {
                item("dlq") { SectionHeader("Downloading", action = null) }
                itemsIndexed(waiting, key = { _, t -> "q:${t.id}" }) { _, t ->
                    val p = com.wetune.Downloads.progress[t.id]
                    Row2(t.title, onClick = null) {
                        ArtImage(t.art, Modifier.size(RowDims.ART), RowDims.ART_CORNER, size = RowDims.ART)
                        RowText(t.title, DownloadText.status(p))
                        Box(Modifier.size(Space2.touch), contentAlignment = Alignment.Center) { Spinner(T2.c.text2, Ctl.ICON, p) }
                    }
                }
            }
            if (songs.isEmpty() && waiting.isEmpty()) item("empty") { Note("Nothing downloaded", "Downloads play without a connection. Tap Download on a song, album or playlist.") }
        }
        if (!history) songs(songs, if (liked) "liked" else "dl", from)
    } }
}

private const val WALL_SONGS = 40 // the wall loads 25 covers at most; a few spare for videos and repeats

/** A queued download's line: "Waiting" until it starts, then its percent. Pure, so it's tested. */
object DownloadText {
    fun status(progress: Float?): String = if (progress == null) "Waiting" else "${(progress.coerceIn(0f, 1f) * 100).toInt()}%"
}

/** Phase 4's Now Playing room: the cover, the song and Play/Pause. The real room is phase 7. */
@Composable
fun NowPlayingRoom(modifier: Modifier, onClose: () -> Unit) {
    val c = T2.c
    val t = Playback.current ?: return
    val screen = LocalScreenCorner.current
    Column(modifier.fillMaxSize().background(c.bg, androidx.compose.foundation.shape.RoundedCornerShape(topStart = screen, topEnd = screen)).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = Space2.xs), verticalAlignment = Alignment.CenterVertically) {
            IconButton2(Icons2.Down, "Close", onClick = onClose)
        }
        Column(Modifier.weight(1f).padding(horizontal = Space2.l), verticalArrangement = Arrangement.Center) {
            val framed = Shape2.concentric(screen, Space2.l)
            ArtImage(t.art, Modifier.fillMaxWidth().aspectRatio(1f), framed)
            Spacer(Modifier.height(Space2.l))
            BasicText(t.title, style = Type2.largeTitle.copy(color = c.text), maxLines = 2, overflow = TextOverflow.Ellipsis)
            BasicText(t.artist, style = Type2.secondary.copy(color = c.text2), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(Space2.l))
            PlayButton(Playback.wanted) { Playback.toggle() }
        }
    }
}

