package com.wetune.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.wetune.Downloads
import com.wetune.Library
import com.wetune.Settings
import com.wetune.Playback
import com.wetune.appScope
import com.wetune.sources.Track
import com.wetune.toast
import com.wetune.ui.player.NowPlaying
import com.wetune.youtube.InnerTube
import com.wetune.youtube.Sync
import com.wetune.youtube.YouTube
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.animation.togetherWith
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Song actions (design A, "Grouped sheet"): cover, title and artist with Like · three quick tiles (Play next, Add to queue, Add to playlist) ·
 * the rest in two groups (Download, Share; Go to artist, Go to album) · a facts strip that opens Song info · Remove from
 * this playlist set apart. [playlistId]: the user's YouTube playlist this row belongs to, which adds that last row.
 * Add to playlist and Song info open inside this sheet, with a Back.
 */
@Composable
fun TrackMenuBody(t: Track, playlistId: String? = null) {
    var page by remember(t.id) { mutableStateOf("") } // "" the menu | "playlist" | "info"
    androidx.activity.compose.BackHandler(page.isNotEmpty()) { page = "" }
    androidx.compose.animation.AnimatedContent(
        page, Modifier.fillMaxWidth(), label = "songMenu",
        transitionSpec = {
            (androidx.compose.animation.fadeIn(Motion.small()) togetherWith androidx.compose.animation.fadeOut(Motion.small()))
                .using(androidx.compose.animation.SizeTransform(clip = false))
        },
    ) { p ->
        Column(Modifier.fillMaxWidth()) {
            when (p) {
                "playlist" -> { BackHeader("Add to playlist") { page = "" }; AddToPlaylistBody(t) }
                "info" -> { BackHeader("Song info") { page = "" }; SongInfoBody(t) }
                else -> SongMenu(t, playlistId) { page = it }
            }
        }
    }
}

@Composable
private fun SongMenu(t: Track, playlistId: String?, open: (String) -> Unit) {
    val c = WT.c
    val liked = Library.isLiked(t)
    // the header: Like keeps a fixed 48 dp slot at the right; the text column takes what's left and ellipsizes
    Row(Modifier.fillMaxWidth().padding(start = Space.l, end = Space.s, top = Space.s, bottom = Space.s), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.m)) {
        Cover(t.art, 56.dp, Radius.small)
        Column(Modifier.weight(1f)) {
            Txt(t.title, Type.headline)
            Txt(t.artistLine, Type.sub, color = c.onSecondary)
        }
        Box(Modifier.size(Rows.target).press(if (liked) "Remove from liked songs" else "Add to liked songs", feel = Feel.Toggle) { Library.toggleLike(t) }, contentAlignment = Alignment.Center) {
            Icon(if (liked) Icons.HeartOn else Icons.Heart, if (liked) c.liked else c.on, 24.dp, Modifier.likePop(liked, c.liked, 24.dp, t.id))
        }
    }
    val acts = songActions(t, playlistId, androidx.compose.ui.platform.LocalContext.current, open).associateBy { it.id }
    val tiles = SONG_TILES.mapNotNull { acts[it] }
    // one height for all three: a label that wraps to two lines (narrow screens, large fonts) grows its row, not one tile
    if (tiles.isNotEmpty()) Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(start = Space.l, end = Space.l, top = Space.s, bottom = Space.m), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
        tiles.forEach { a -> QuickTile(a, Modifier.weight(1f).fillMaxHeight()) }
    }
    // several artists: one "Go to" row each, all shown; one YouTube doesn't link is shown dimmed
    var artists by remember(t) { mutableStateOf(t.artistList) }
    if (t.source == "yt" && artists.size > 1 && artists.all { it.browseId == null }) LaunchedEffect(t.id) {
        // a song saved before artists kept their pages: look the pages up once
        val pages = withContext(Dispatchers.IO) { runCatching { YouTube.links(t.ref) }.getOrDefault(emptyList()) }.filter { it.subtitle == "Artist" }
        artists = artists.map { a -> a.copy(browseId = pages.firstOrNull { it.title.equals(a.name, ignoreCase = true) }?.browseId) }
    }
    // the groups; an action picked as a tile isn't repeated, and a play action not picked joins the first group
    listOf(listOf("next", "queue", "radio", "playlist", "download", "share", "aod"), listOf("artist", "album")).forEach { ids ->
        val rows = ids.mapNotNull { acts[it] }.filter { it !in tiles }.flatMap { a ->
            if (a.id != "artist") listOf(a)
            // one artist: named like the several-artist rows; keeps its own run, which finds the page when none is stored
            else if (artists.size < 2) listOf(a.value?.let { SongAction(a.id, "Go to $it", a.icon, enabled = a.enabled, keepOpen = a.keepOpen, run = a.run) } ?: a)
            else artists.map { ar ->
                SongAction("artist", "Go to ${ar.name}", Icons.Artist, enabled = ar.browseId != null) { openPage(com.wetune.sources.Card(ar.browseId!!, ar.name, "Artist", null)) }
            }
        }
        if (rows.isNotEmpty()) Group(Modifier.padding(bottom = Space.m)) {
            rows.forEachIndexed { i, a ->
                GroupRow(
                    a.row, if (a.enabled) Modifier else Modifier.graphicsLayer { alpha = 0.45f }, ic = a.icon, value = a.value, chevron = false,
                    last = i == rows.lastIndex, onClick = if (a.enabled) ({ if (!a.keepOpen) Sheet.hide(); a.run() }) else null,
                )
            }
        }
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = Rows.target).press("Song info", feel = Feel.Row) { open("info") }.padding(horizontal = Space.l),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s),
    ) {
        Txt(songFacts(t).joinToString(" · "), Type.sub, Modifier.weight(1f), color = c.onSecondary)
    }
    acts["remove"]?.let { a ->
        Box(Modifier.padding(start = Space.l, end = Space.l, top = Space.s).fillMaxWidth().height(0.5.dp).background(c.separator))
        MenuRow(a.icon, a.row) { a.run() }
    }
}

/** A quick tile: icon over its label, the same name the action has everywhere. */
@Composable
private fun QuickTile(a: SongAction, modifier: Modifier) {
    val shape = Radius.Container
    Column(
        modifier.heightIn(min = 74.dp).glass(shape)
            .then(if (a.enabled) Modifier.press(a.row, shape = shape) { if (!a.keepOpen) Sheet.hide(); a.run() } else Modifier.graphicsLayer { alpha = 0.45f })
            .padding(horizontal = Space.xs, vertical = Space.m),
        verticalArrangement = Arrangement.spacedBy(Space.s, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(a.icon, WT.c.on, 22.dp)
        Txt(a.row, Type.sub.copy(fontWeight = FontWeight.Medium, textAlign = androidx.compose.ui.text.style.TextAlign.Center), lines = 2)
    }
}

/** A page inside the song menu's sheet: Back to the menu, then the page's title. */
@Composable
private fun BackHeader(title: String, back: () -> Unit) = Row(Modifier.fillMaxWidth().padding(start = Space.xs, end = Space.l).height(Rows.one), verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.size(Rows.target).press("Back", onClick = back), contentAlignment = Alignment.Center) { Icon(Icons.Back, WT.c.on, 20.dp) }
    Txt(title, Type.headline, Modifier.weight(1f))
}

/** One song-menu action. [id] is what Settings stores; [row] its one name; [value] what it leads to (artist, album, size). */
class SongAction(
    val id: String, val row: String, val icon: Ic, val value: String? = null,
    val enabled: Boolean = true, val keepOpen: Boolean = false, val run: () -> Unit,
)

/** The song menu's quick tiles, fixed: the three things done most from it (Start radio and the rest are rows under them). */
private val SONG_TILES = listOf("next", "queue", "playlist")

/** The actions that apply to [t] (YouTube-only ones, downloads, "remove from this playlist" only inside one). [open]: a page in the sheet. */
@Composable
private fun songActions(t: Track, playlistId: String?, ctx: android.content.Context, open: (String) -> Unit): List<SongAction> {
    val yt = t.source == "yt"
    return buildList {
        add(SongAction("next", "Play next", Icons.PlayNext) { Playback.playNext(t) })
        add(SongAction("queue", "Add to queue", Icons.AddToQueue) { Playback.enqueue(t) })
        if (yt) add(SongAction("radio", "Start radio", Icons.Radio) { Playback.startRadio(t) })
        add(SongAction("playlist", "Add to playlist", Icons.AddToPlaylist, keepOpen = true) { open("playlist") })
        if (t.source != "local") {
            val file = Downloads.file(t)
            add(when {
                file.exists() -> SongAction("download", "Remove download", Icons.RemoveDownload, value = mb(file.length()), keepOpen = true) { Downloads.delete(t) }
                t.id in Downloads.active -> SongAction("download", "Downloading…", Icons.Download, enabled = false) {}
                else -> SongAction("download", "Download", Icons.Download) { Downloads.download(t) }
            })
        }
        add(SongAction("share", "Share", Icons.Share) { share(ctx, t) })
        // in Now Playing, for the song playing: its still, low-power screen right away
        if (NowPlaying.isOpen && t.id == Playback.current?.id) add(SongAction("aod", "Standby mode", Icons.Standby) { com.wetune.ui.player.AlwaysOn.enter() })
        if (yt) {
            add(SongAction("artist", "Go to artist", Icons.Artist, value = t.artist.ifBlank { null }) { goTo(t, "Artist") })
            add(SongAction("album", "Go to album", Icons.Album, value = t.album.ifBlank { null }) { goTo(t, "Album") })
        }
        if (playlistId != null) add(SongAction("remove", "Remove from this playlist", Icons.RemoveFromList) { Sync.removeFromPlaylist(playlistId, t) })
    }
}

private fun mb(bytes: Long) = "%.1f MB".format(bytes / 1_048_576.0)

private fun sourceName(t: Track) = when (t.source) { "yt" -> "YouTube Music"; "local" -> "On this phone"; "saavn" -> "JioSaavn"; "subsonic" -> "Your server"; else -> t.source }

/** The menu's one-line facts: album · length · source · downloaded or not. */
private fun songFacts(t: Track) = listOfNotNull(
    t.album.takeIf { it.isNotBlank() },
    t.durationMs.takeIf { it > 0 }?.let { "%d:%02d".format(it / 60_000, it / 1000 % 60) },
    sourceName(t),
    if (t.source == "local") null else if (Downloads.file(t).exists()) "Downloaded" else "Not downloaded",
)

/** Android's share sheet with the song: its YouTube Music link when it has one, else its title and artist. */
private fun share(ctx: android.content.Context, t: Track) {
    val text = "${t.title} · ${t.artist}" + if (t.source == "yt") "\nhttps://music.youtube.com/watch?v=${t.ref}" else ""
    val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, text)
    ctx.startActivity(android.content.Intent.createChooser(send, null).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** Song info: what WeTune knows about [t]. */
@Composable
private fun SongInfoBody(t: Track) {

    val file = Downloads.file(t)
    val source = sourceName(t)
    val rows = listOfNotNull(
        "Title" to t.title, (if (t.artistList.size > 1) "Artists" else "Artist") to t.artistLine, t.album.takeIf { it.isNotBlank() }?.let { "Album" to it },
        t.durationMs.takeIf { it > 0 }?.let { "Length" to "%d:%02d".format(it / 60_000, it / 1000 % 60) },
        "Source" to source,
        if (file.exists()) "Downloaded" to mb(file.length()) else null,
    )
    rows.forEach { (k, v) ->
        Row(Modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = Space.m), horizontalArrangement = Arrangement.spacedBy(Space.l)) {
            // one fixed label column (fits "Downloaded"), so every value starts on the same line
            Txt(k, Type.body, Modifier.widthIn(min = 104.dp), color = WT.c.onSecondary)
            Txt(v, Type.body, Modifier.weight(1f), lines = if (k == "Artists") 4 else 2)
        }
    }
}

/** Opens the artist or album page the song links to (looked up on YouTube), closing Now Playing first. */
private fun goTo(t: Track, kind: String) = appScope.launch {
    val card = withContext(Dispatchers.IO) { runCatching { YouTube.links(t.ref) }.getOrDefault(emptyList()) }.firstOrNull { it.subtitle == kind }
        ?: return@launch toast("No ${kind.lowercase()} page for this song")
    openPage(card)
}

private fun openPage(card: com.wetune.sources.Card) {
    if (NowPlaying.isOpen) NowPlaying.close()
    Nav.open(Route.Collection(card))
}

/** YouTube playlists (signed in, YouTube songs) and on-device playlists, plus a new one. */
@Composable
fun AddToPlaylistBody(t: Track) {
    val toYouTube = InnerTube.signedIn && t.source == "yt"

    MenuRow(Icons.Plus, "New playlist") {
        Sheet.show {
            NewPlaylistBody { name ->
                if (toYouTube) Sync.addToPlaylist(Sync.createPlaylist(name), t) else { Library.createPlaylist(name); Library.addTo(name, t) }
                toast("Added to $name")
            }
        }
    }
    LazyColumn(Modifier.heightIn(max = 420.dp)) {
        if (toYouTube) items(Sync.playlists, key = { it.browseId }) { p ->
            MenuRow(Icons.Library, p.title) { Sync.addToPlaylist(p.browseId, t); toast("Added to ${p.title}") }
        }
        items(Library.playlists, key = { "local:" + it.name }) { p ->
            MenuRow(Icons.Library, p.name) { Library.addTo(p.name, t); toast("Added to ${p.name}") }
        }
    }
}

/** Name field + Create; [onCreate] gets the trimmed name. */
@Composable
fun NewPlaylistBody(onCreate: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    fun done() { name.trim().takeIf { it.isNotEmpty() }?.let { Sheet.hide(); onCreate(it) } }
    Column(Modifier.imePadding()) {
        SheetTitle("New playlist")
        Field(
            name, { name = it }, "Playlist name", Modifier.padding(horizontal = Space.l).focusRequester(focus),
            keyboard = KeyboardOptions(imeAction = ImeAction.Done), actions = KeyboardActions(onDone = { done() }),
        )
        Spacer(Modifier.height(Space.m))
        BigButton("Create", null, primary = true, modifier = Modifier.fillMaxWidth().padding(horizontal = Space.l)) { done() }
    }
}

