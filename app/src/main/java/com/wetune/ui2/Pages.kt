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
    itemsIndexed(list, key = { i, t -> "$key:$i:${t.id}" }) { i, t -> SongRow(t) { Playback.play(list, i, from) } }

/** Liked songs, Downloads or History: a title, then the songs (History: what was played and opened, newest first). */
@Composable
fun GroupPage(r: Route2.Group, list: LazyListState, pad: PaddingValues, onOpen: (Card, Origin?) -> Unit) {
    val c = T2.c
    val open = opener(onOpen)
    LazyColumn(Modifier.fillMaxSize(), list, pad) {
        item("title") { BasicText(r.title, Modifier.padding(horizontal = Space2.gutter, vertical = Space2.s), style = Type2.largeTitle.copy(color = c.text), maxLines = 2, overflow = TextOverflow.Ellipsis) }
        when (r.id) {
            "liked" -> {
                val liked = likedSongs()
                item("play") { PlayRow(liked, "Liked songs") }
                if (liked.isEmpty()) item("empty") { Note("No liked songs yet", "Swipe a song left, or tap the heart, to like it.") }
                songs(liked, "liked", "Playlist" to "Liked songs")
            }
            "downloads" -> {
                val dl = Library.downloads
                item("play") {
                    PlayRow(dl, "Downloads")
                    SettingSwitchRow(Icons2.Download, "Download liked songs", Settings.autoDownloadLiked, sub = "On Wi-Fi, by themselves") { Settings.autoDownloadLiked = it }
                    CaptionLine("${dl.size} songs · ${SettingsText.size(com.wetune.Downloads.usedBytes())}", Modifier.padding(top = Space2.s, bottom = Space2.xs), start = Space2.gutter)
                }
                // in progress: each queued song with "Waiting" or its percent and a ring (1.4.0 showed these too)
                val waiting = com.wetune.Downloads.queued
                if (waiting.isNotEmpty()) {
                    item("dlq") { SectionHeader("Downloading", action = null) }
                    itemsIndexed(waiting, key = { _, t -> "q:${t.id}" }) { _, t ->
                        val p = com.wetune.Downloads.progress[t.id]
                        Row2(t.title, onClick = null) {
                            ArtImage(t.art, Modifier.size(RowDims.ART), RowDims.ART_CORNER, size = RowDims.ART)
                            RowText(t.title, DownloadText.status(p))
                            Box(Modifier.size(Space2.touch), contentAlignment = Alignment.Center) { Spinner(c.text2, Ctl.ICON, p) }
                        }
                    }
                }
                if (dl.isEmpty() && waiting.isEmpty()) item("empty") { Note("Nothing downloaded", "Downloads play without a connection. Tap Download on a song, album or playlist.") }
                songs(dl, "dl", "Playlist" to "Downloads")
            }
            "history" -> itemsIndexed(Settings.recents(), key = { i, x -> "h:$i:${com.wetune.recentKey(x)}" }) { _, x ->
                when (x) {
                    is Track -> SongRow(x) { Playback.play(listOf(x)) }
                    is Video -> SongRow(x.track) { Playback.play(listOf(x.track)) }
                    is Card -> CollectionRow(x.art, x.title, Kinds.line(x.subtitle), round = Kinds.artist(x), thread = x.browseId) { openOrPlay(x) { open.row(it) } }
                }
            }
        }
    }
}

/** A queued download's line: "Waiting" until it starts, then its percent. Pure, so it's tested. */
object DownloadText {
    fun status(progress: Float?): String = if (progress == null) "Waiting" else "${(progress.coerceIn(0f, 1f) * 100).toInt()}%"
}

/** Play and Shuffle over a song list. */
@Composable
private fun PlayRow(songs: List<Track>, name: String) {
    if (songs.isEmpty()) return
    val ids = remember(songs) { songs.mapTo(HashSet()) { it.id } }
    val mine = Playback.current?.id in ids
    Row(Modifier.padding(horizontal = Space2.gutter, vertical = Space2.s), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space2.s)) {
        PlayButton(mine && Playback.wanted) { if (mine) Playback.toggle() else Playback.play(songs, 0, "Playlist" to name) }
        IconButton2(Icons2.Shuffle, "Shuffle") { Playback.play(songs.shuffled(), 0, "Playlist" to name) }
    }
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

