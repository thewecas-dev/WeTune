package com.wetune.ui2

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.wetune.Downloads
import com.wetune.Library
import com.wetune.Playback
import com.wetune.Settings
import com.wetune.appScope
import com.wetune.sources.Card
import com.wetune.sources.Track
import com.wetune.ui2.kit.*
import com.wetune.youtube.InnerTube
import com.wetune.youtube.Section
import com.wetune.youtube.Sync
import com.wetune.youtube.YouTube
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/*
 * Phase 6d (Collections board): album, playlist and artist pages, and a Home shelf's "See all". The title bar is the
 * shell's (beside the page, so its glass never records itself); a page tells it about its ⋯ and edit mode via [Chrome2].
 */

/** What a pushed page asks of the shell's title bar: its ⋯ action, and whether to hide it (playlist edit mode). */
object Chrome2 {
    val more = mutableStateMapOf<String, () -> Unit>()
    val hidden = mutableStateMapOf<String, Boolean>()
    /** Redesign: the colour a page sits on (its cover's page tint), so the status-bar scrim matches it. */
    val tint = mutableStateMapOf<String, androidx.compose.ui.graphics.Color>()
    /** The cover behind a page's top when it isn't the playing song's (your days: the month's). */
    val wash = mutableStateMapOf<String, String>()
    /** Whether a page's big title has scrolled under the title bar (its small title shows only then); unset = any scroll. */
    val titleUnder = mutableStateMapOf<String, Boolean>()
}

/** Paints [tint] behind the page (fading in once the colour is known) and tells the shell, for the scrim. */
@Composable
internal fun Modifier.pageTint(key: String, tint: androidx.compose.ui.graphics.Color?): Modifier {
    val c = T2.c
    val shown by androidx.compose.animation.animateColorAsState(tint ?: c.bg, Motion2.fade(), label = "tint")
    DisposableEffect(key, tint) { if (tint != null) Chrome2.tint[key] = tint; onDispose { } }
    DisposableEffect(key) { onDispose { Chrome2.tint.remove(key) } }
    return this.background(shown)
}

/** Opened pages kept for the session: Back and reopening are instant. */
private object Pages2 {
    /** [next]: a mix page's radio continuation, so automix carries on where the shown songs end. [at]: when YouTube was asked. */
    class Loaded(val page: YouTube.Page, val extra: List<Section>, val next: String? = null, val at: Long = System.currentTimeMillis())

    private val kept = object : LinkedHashMap<String, Loaded>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Loaded>) = size > 30
    }

    @Synchronized fun get(id: String) = kept[id]
    @Synchronized fun put(id: String, l: Loaded) { kept[id] = l }

    /**
     * Blocking. The page, and for an artist every shelf on it: YouTube.page keeps only shelves of albums and the like,
     * and the artist page also shows its videos. shortcut: a second request for artists; fold into YouTube.page in phase 9.
     */
    fun load(card: Card): Loaded = (Kinds.radio(card)?.let { id ->
        // a mix has no browse page: its songs are its radio's first page, as YouTube Music shows them
        val r = YouTube.radio(id)
        if (r.tracks.isEmpty()) error("Couldn't load this mix")
        Loaded(YouTube.Page(r.tracks, emptyList(), radio = id), emptyList(), r.next)
    } ?: kotlinx.coroutines.runBlocking {
        coroutineScope {
            val extra = async { if (card.browseId.startsWith("UC")) runCatching { com.wetune.youtube.sections(InnerTube.post("browse", JSONObject().put("browseId", card.browseId))) }.getOrDefault(emptyList()) else emptyList() }
            val at = System.currentTimeMillis()
            Loaded(YouTube.page(card), extra.await(), at = at)
        }
    }).also { put(card.browseId, it) }
}

/** Your own playlists' chosen covers ("browseId\turl" per line in Settings.playlistCovers). Pure, so it's tested. */
object PlaylistCovers {
    fun parse(s: String): Map<String, String> = s.lines().mapNotNull { l -> l.split('\t').takeIf { it.size == 2 && it[0].isNotBlank() }?.let { it[0] to it[1] } }.toMap()
    fun put(s: String, id: String, url: String?): String =
        (parse(s) - id).let { if (url == null) it else it + (id to url) }.entries.joinToString("\n") { "${it.key}\t${it.value}" }
    fun of(id: String): String? = parse(Settings.playlistCovers)[id]
}

/** Edit mode's reordering. Pure, so it's tested. */
object EditOrder {
    fun <T> move(list: List<T>, from: Int, to: Int): List<T> {
        if (from == to || from !in list.indices) return list
        val out = list.toMutableList()
        out.add(to.coerceIn(0, list.lastIndex), out.removeAt(from))
        return out
    }

    /** Where a row at [index] dragged [dy] px (rows [row] px tall) lands among [size] rows. */
    fun target(index: Int, dy: Float, row: Float, size: Int): Int =
        (index + (dy / row).roundToInt()).coerceIn(0, (size - 1).coerceAtLeast(0))
}

/** "7 songs · 24 min", "50 songs · 3 h 12 min". */
internal fun totals(tracks: List<Track>): String {
    if (tracks.isEmpty()) return ""
    val m = tracks.sumOf { it.durationMs } / 60_000
    val n = "${tracks.size} song${if (tracks.size == 1) "" else "s"}"
    return when { m >= 60 -> "$n · ${m / 60} h ${m % 60} min"; m > 0 -> "$n · $m min"; else -> n }
}

private val YEAR = Regex("\\b(19|20)\\d{2}\\b")

/** Tracks a page can show at once: your own playlists on this device; null = ask YouTube. */
private fun localTracks(card: Card): List<Track>? = when {
    card.browseId.startsWith(LIB) -> Library.playlists.firstOrNull { LIB + it.name == card.browseId }?.tracks.orEmpty()
    card.browseId.startsWith("local-") -> emptyList() // made offline, not on YouTube yet
    else -> null
}

/** The only pages with play counts (2026-12-29, the user), besides search's results: album, artist and playlist pages, and an artist's full songs or videos; not your liked music. */
internal fun showsPlays(r: Route2): Boolean = when (r) {
    is Route2.Collection -> r.card.browseId.removePrefix("VL") != "LM"
    is Route2.Shelf -> r.artist
    else -> false
}

/** Album, playlist or artist: the artist page has its own layout. */
@Composable
fun CollectionPage(r: Route2.Collection, list: LazyListState, pad: PaddingValues, onOpen: (Card, Origin?) -> Unit, onPush: (Route2) -> Unit, onBack: () -> Unit) {
    val card = r.card
    if (card.browseId.startsWith(IMPORT)) return ImportPage(r, list, pad, onBack)
    var attempt by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    val loaded by produceState(if (localTracks(card) != null) null else Pages2.get(card.browseId), card.browseId, attempt) {
        if (localTracks(card) != null) return@produceState
        error = null
        runCatching { withContext(Dispatchers.IO) { Pages2.load(card) } }.onSuccess { l -> value = l; if (card.art == null) l.page.art?.let { Settings.fillArt(card.copy(art = it)) } }.onFailure { if (value == null) error = it.message ?: "Couldn't load this page" }
        // read just after a change made here: once more when that has settled, so one made elsewhere since shows
        if (value?.let { Sync.settling(card.browseId, it.at) } == true) { kotlinx.coroutines.delay(Sync.SETTLE); runCatching { withContext(Dispatchers.IO) { Pages2.load(card) } }.onSuccess { value = it } }
    }
    if (Kinds.artist(card) && !card.browseId.startsWith(LIB)) ArtistPage(card, r.origin, loaded, error, list, pad, onOpen, onPush) { attempt++ }
    else AlbumOrPlaylist(r, loaded, error, list, pad, onOpen, onPush, onBack) { attempt++ }
}

@Composable
private fun AlbumOrPlaylist(
    r: Route2.Collection, loaded: Pages2.Loaded?, error: String?, list: LazyListState, pad: PaddingValues,
    onOpen: (Card, Origin?) -> Unit, onPush: (Route2) -> Unit, onBack: () -> Unit, retry: () -> Unit,
) {
    val c = T2.c
    val card = r.card.let { if (it.art == null) it.copy(art = loaded?.page?.art) else it } // opened by a link (Go to album): the page's own cover
    val id = card.browseId
    val thread = LocalCoverThread.current
    val ctx = LocalContext.current
    val sheets = LocalSheets.current
    val toasts = LocalToasts.current
    val open = opener(onOpen)
    val album = Kinds.album(card) && !id.startsWith(LIB)
    val lib = id.startsWith(LIB)
    var libName by remember { mutableStateOf(id.removePrefix(LIB)) } // a renamed device playlist keeps its page
    val ytTitle = Sync.title(id) ?: card.title // your YouTube playlist, renamed in edit mode
    val p = loaded?.page
    // the user's own playlist (on this device, or theirs on YouTube) shows the changes made here that its copy may not have
    val owned = lib || id.startsWith("local-") || (p != null && p.saveId == null && Sync.playlists.any { it.browseId == id })
    val pending = Sync.pending
    val overlaid = remember(p, pending, owned) { p?.tracks?.let { if (owned) Sync.overlay(id, it, loaded.at) else it } }
    val tracks: List<Track>? = when {
        lib -> Library.playlists.firstOrNull { it.name == libName }?.tracks.orEmpty()
        id.startsWith("local-") -> remember(pending) { Sync.overlay(id, emptyList(), 0) }
        else -> overlaid
    }
    val songs = tracks.orEmpty()
    val ids = remember(songs) { songs.mapTo(HashSet()) { it.id } }
    val kind = if (album) "Album" else "Playlist"
    val from = kind to card.title
    val mine = Playback.current?.id in ids
    val accent = rememberAccent(Playback.current?.art?.takeIf { mine } ?: card.art) ?: c.text
    val header = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val covers = PlaylistCovers.parse(Settings.playlistCovers)
    val front = covers[id] ?: card.art
    // edit mode's small stack: its own cover in front, two of its songs' covers behind
    val arts = (listOf(front) + songs.mapNotNull { it.art }.filter { it != front }.distinct().take(2))

    // a mix page keeps its radio after play() (which clears it): automix continues the mix, as Playback.playMix does
    fun keepMix() { Kinds.radio(card)?.let { rd -> Settings.radioSeed = rd; Playback.radioNext = loaded?.next?.let { rd to it } } }

    fun play(list: List<Track>) {
        if (list.isEmpty()) return
        Playback.play(list, 0, from)
        keepMix()
        thread?.fly(header[0], 0.dp, front, list.take(1).mapTo(HashSet()) { it.id }) // the page stays; the cover flies
    }

    // edit mode (your playlist): a working copy, applied on Done
    var editing by rememberSaveable { mutableStateOf(false) }
    val work = remember { mutableStateListOf<Track>() }
    var name by remember { mutableStateOf(libName) }
    val removed = remember { mutableStateListOf<Track>() }
    // a YouTube playlist reorders by its entries' ids; one still being made (local-) has none yet
    val movable = lib || (songs.isNotEmpty() && songs.all { it.setVideoId != null })
    fun startEdit() { work.clear(); work.addAll(songs); removed.clear(); name = if (lib) libName else ytTitle; editing = true }
    fun done() {
        if (lib) {
            Library.setTracks(libName, work.toList())
            if (name.isNotBlank() && name != libName && Library.playlists.none { it.name == name }) {
                Library.rename(libName, name)
                covers[id]?.let { Settings.playlistCovers = PlaylistCovers.put(PlaylistCovers.put(Settings.playlistCovers, id, null), LIB + name, it) }
                libName = name
            }
        } else {
            removed.forEach { Sync.removeFromPlaylist(id, it) }
            if (movable) Sync.reorderPlaylist(id, songs.filter { s -> removed.none { it == s } }, work.toList())
            if (name.isNotBlank() && name != ytTitle) Sync.renamePlaylist(id, name)
        }
        editing = false
    }
    BackHandler(editing) { editing = false }
    val key = r.key
    DisposableEffect(key, editing) { Chrome2.hidden[key] = editing; onDispose { Chrome2.hidden.remove(key) } }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            runCatching { ctx.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            val was = covers[id]
            Settings.playlistCovers = PlaylistCovers.put(Settings.playlistCovers, id, uri.toString())
            toasts.show("Cover changed") { Settings.playlistCovers = PlaylistCovers.put(Settings.playlistCovers, id, was) }
        }
    }
    val menu = {
        sheets?.show {
            PageMenu(card.copy(title = if (lib) libName else ytTitle), p, songs, owned, from, canEdit = lib || (owned && InnerTube.signedIn), onEdit = ::startEdit, onDeleted = onBack)
        }
        Unit
    }
    // the latest menu: the first one was made before the page loaded (no songs, and your YouTube playlist not yet known as yours, so no Edit)
    val latestMenu by rememberUpdatedState(menu)
    DisposableEffect(key) { Chrome2.more[key] = { latestMenu() }; onDispose { Chrome2.more.remove(key) } }

    val tint = rememberFootTint(front) // the colour at the cover's foot, where its glow meets the page
    // the album's artist page: YouTube links it from the album's first song (the header's card and the album's end)
    val firstYt = songs.firstOrNull { it.source == "yt" }
    val albumArtist by produceState<Card?>(null, album, firstYt?.ref) {
        if (album && firstYt != null) value = withContext(Dispatchers.IO) { runCatching { YouTube.links(firstYt.ref) }.getOrDefault(emptyList()) }.firstOrNull { it.subtitle == "Artist" }
    }
    // the hero starts at the screen's top, under the status bar: no top padding for it
    LazyColumn(Modifier.fillMaxSize().pageTint(key, tint), list, PaddingValues(bottom = pad.calculateBottomPadding())) {
        if (editing) {
            item("edit") {
                PlaylistEditHeader(
                    arts, name, { name = it }, onCancel = { editing = false }, onDone = ::done,
                    onChangeCover = {
                        sheets?.show {
                            tintFrom(front)
                            SheetHeading("Change cover", Icons2.Cover, Modifier.padding(start = Space2.l, end = Space2.l, bottom = Space2.s))
                            MenuRow2(Icons2.Cover, "Choose from your photos") { close(); pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                            if (covers[id] != null) MenuRow2(Icons2.Reset, "Use the first song's cover") { Settings.playlistCovers = PlaylistCovers.put(Settings.playlistCovers, id, null); close() }
                            CaptionLine("Or a song's cover", Modifier.padding(top = Space2.s, bottom = Space2.xs), start = Space2.gutter)
                            LazyRow(contentPadding = PaddingValues(horizontal = Space2.gutter), horizontalArrangement = Arrangement.spacedBy(Space2.s)) {
                                items(work.mapNotNull { it.art }.distinct()) { a ->
                                    Box(Modifier.press2("Use this cover") { Settings.playlistCovers = PlaylistCovers.put(Settings.playlistCovers, id, a); close() }) { Cover2(a, ArtDims.TOP_ART) }
                                }
                            }
                        }
                    },
                    modifier = Modifier.statusBarsPadding(),
                )
                Spacer(Modifier.height(Space2.l))
                CaptionLine("${work.size} songs · ${if (movable) "drag to reorder, swipe left to remove" else "swipe left to remove"}", Modifier.padding(bottom = Space2.xs), start = Space2.gutter)
            }
            editRows(work, movable, toasts, removed)
            return@LazyColumn
        }
        item("header") { Column {
            val owner = when {
                owned -> Sync.account?.name ?: "You"
                album -> com.wetune.youtube.subtitleArtist(card.subtitle).ifBlank { songs.firstOrNull()?.artist.orEmpty() }
                else -> com.wetune.youtube.subtitleArtist(card.subtitle).ifBlank { "YouTube Music" }
            }
            val savable = !owned && InnerTube.signedIn && p?.saveId != null
            // the heart saves someone else's playlist or an album to your library: a circle on the album (ref 21's
            // star), a plain icon beside the playlist's title (ref 28)
            val heart: @Composable () -> Unit = {
                if (savable) {
                    val saved = Sync.isSaved(card)
                    val label = if (saved) "Remove from library" else "Save to library"
                    val flip = {
                        Sync.setSaved(card, p!!.saveId!!, !saved)
                        if (saved) toasts.show("Removed from your library") { Sync.setSaved(card, p.saveId!!, true) }
                    }
                    if (album) CircleButton(if (saved) Icons2.InLibrary else Icons2.SaveToLibrary, label, size = Space2.touch, tint = c.text, onClick = flip)
                    else IconButton2(if (saved) Icons2.InLibrary else Icons2.SaveToLibrary, label, tint = c.text, onClick = flip)
                }
            }
            val headerCover: HeroCover = { size, corner, foot, onShape -> HeaderArt(front, id, r.origin, size, corner, Modifier.onGloballyPositioned { header[0] = it }, foot, onShape) }
            val title = if (lib) libName else ytTitle
            val year = card.subtitle.takeIf { album }?.let { YEAR.find(it)?.value }
            if (album) AlbumHeader(
                front, title, listOfNotNull("Album", year).joinToString(" · "),
                base = tint ?: c.bg, playing = mine && Playback.wanted,
                onPlay = { if (mine) Playback.toggle() else play(songs) }, onShuffle = { play(songs.shuffled()) },
                side = {
                    if (savable) heart()
                    else CircleButton(Icons2.AddToQueue, "Add to queue", size = Space2.touch, enabled = songs.isNotEmpty()) { songs.forEach(Playback::enqueue); toasts.show("Added ${songs.size} songs to the queue") }
                },
                // ref 21's release card: the album's artist (their page, once YouTube links it), its length, Download
                // and the Download card beside it: one sideways row (FeatureRow), the Download card peeking
                card = {
                    FeatureRow(listOf(
                        { m ->
                            FeatureCard(
                                albumArtist?.art ?: front, year?.let { "Album · $it" } ?: "Album", albumArtist?.title ?: owner, totals(songs).replace(" · ", ", "), m,
                                round = albumArtist != null, artSize = 48.dp, onClick = albumArtist?.let { a -> { open.row(a, round = true) } },
                            ) { albumArtist?.let { a -> CircleButton(Icons2.Chevron, "Open ${a.title}", size = Ctl.CIRCLE_S) { open.row(a, round = true) } } }
                        },
                        { m -> DownloadCard(songs, front, m) },
                    ))
                },
                cover = headerCover,
            )
            else CollectionHeader(
                front, title, owner, totals(songs).replace(" · ", ", "), base = tint ?: c.bg, playing = mine && Playback.wanted,
                onPlay = { if (mine) Playback.toggle() else play(songs) }, onShuffle = { play(songs.shuffled()) },
                extra = heart, cover = headerCover,
            )
            // the Download card, the same on album and playlist pages (2026-12-11, the user): always shown, under the header
            // (the album's shares the artist card's row, in its header)
            if (!album) DownloadCard(songs, front, Modifier.padding(start = Space2.gutter, end = Space2.gutter, top = Space2.l))
            Spacer(Modifier.height(Space2.l))
        } }
        when {
            tracks == null && error != null -> item("err") { Note("Couldn't load this page", error, action = "Try again", onAction = retry) }
            tracks == null -> items(8, key = { "s$it" }) { SkeletonRow(skeletonOut(), number = album) }
            songs.isEmpty() -> item("empty") { Note("No songs yet", "Add songs from any song's menu: Add to playlist.") }
            else -> itemsIndexed(songs, key = { i, t -> "s:$i:${t.id}" }, contentType = { _, _ -> "song" }) { i, t ->
                SongRow(
                    t, skeletonIn(), accent = accent, number = if (album) i + 1 else null, divider = album, plays = showsPlays(r),
                    onRemove = if (owned) ({ removeNow(card, lib, libName, t, toasts) }) else null,
                    there = { !owned || (if (lib) Library.playlists.firstOrNull { it.name == libName }?.tracks.orEmpty() else Sync.overlay(id, p?.tracks.orEmpty(), loaded?.at ?: 0)).any { it.id == t.id } },
                ) { Playback.play(songs, i, from); keepMix() }
            }
        }
        if (album && p != null) albumEnd(card, songs, p.sections, albumArtist, open)
        else if (!album && p != null && p.sections.isNotEmpty()) shelves(p.sections, open)
    }
}


/** Removing one song from your playlist from its row's sheet: at once, with Undo. */
private fun removeNow(card: Card, lib: Boolean, name: String, t: Track, toasts: Toasts) {
    if (lib) {
        val before = Library.playlists.firstOrNull { it.name == name }?.tracks ?: return
        Library.removeFrom(name, t)
        toasts.show("Removed “${t.title}”") { Library.setTracks(name, before) }
    } else {
        Sync.removeFromPlaylist(card.browseId, t)
        toasts.show("Removed “${t.title}”") { Sync.addToPlaylist(card.browseId, t) }
    }
}

/** Edit mode's rows: drag the handle to reorder ([reorder]: a device playlist), swipe left to remove (with Undo). */
private fun LazyListScope.editRows(work: SnapshotStateList<Track>, reorder: Boolean, toasts: Toasts, removed: SnapshotStateList<Track>) {
    itemsIndexed(work, key = { _, t -> "e:${t.id}" }) { i, t ->
        val rowPx = with(LocalDensity.current) { Space2.row.toPx() }
        var dy by remember { mutableFloatStateOf(0f) }
        var lifted by remember { mutableStateOf(false) }
        val handle = if (!reorder) Modifier.graphicsLayer { alpha = 0f } else Modifier.pointerInput(t.id) {
            detectDragGestures(
                onDragStart = { lifted = true },
                onDragEnd = { lifted = false; dy = 0f },
                onDragCancel = { lifted = false; dy = 0f },
            ) { ch, drag ->
                ch.consume()
                dy += drag.y
                val from = work.indexOfFirst { it.id == t.id }
                val to = EditOrder.target(from, dy, rowPx, work.size)
                if (to != from) {
                    val moved = EditOrder.move(work.toList(), from, to)
                    work.clear(); work.addAll(moved)
                    dy -= (to - from) * rowPx
                }
            }
        }
        SongRow(
            t, Modifier.animateItem(placementSpec = if (lifted) null else Motion2.glide<androidx.compose.ui.unit.IntOffset>()).graphicsLayer { translationY = dy }, mode = RowMode.Edit, lifted = lifted, handle = handle,
            onRemove = {
                val at = work.indexOfFirst { it.id == t.id }
                if (at >= 0) {
                    work.removeAt(at); removed += t
                    toasts.show("Removed “${t.title}”") { if (work.none { it.id == t.id }) { work.add(at.coerceAtMost(work.size), t); removed -= t } }
                }
            },
            onMore = {}, plays = true,
        ) {}
    }
}

/** Download every song of the page: a tick when all are here. */
@Composable
internal fun DownloadAll(songs: List<Track>) {
    val toasts = LocalToasts.current
    val playable = songs.filter { it.source != "local" }
    val done = playable.isNotEmpty() && playable.all { Downloads.file(it).exists() }
    val busy = playable.any { it.id in Downloads.active }
    when {
        busy -> Box(Modifier.size(Space2.touch), contentAlignment = androidx.compose.ui.Alignment.Center) {
            val got = playable.sumOf { t -> (if (t.id in Downloads.active) Downloads.progress[t.id] ?: 0f else if (Downloads.file(t).exists()) 1f else 0f).toDouble() }
            Spinner(T2.c.text, Ctl.SMALL, (got / playable.size).toFloat())
        }
        done -> IconButton2(Icons2.Downloaded, "Downloaded") { toasts.show("All ${playable.size} songs are downloaded") }
        else -> IconButton2(Icons2.Download, "Download", enabled = playable.isNotEmpty()) {
            playable.forEach { Downloads.download(it) }
            toasts.show("Downloading ${playable.size} songs")
        }
    }
}

/** The Download card's title and line. Pure, so it's tested. */
object DownloadLine {
    fun of(total: Int, done: Int, busy: Boolean, size: String): Pair<String, String> {
        val n = "$total song${if (total == 1) "" else "s"}"
        return when {
            total == 0 -> "Download" to "Nothing to download yet"
            busy -> "Downloading" to "$done of $n"
            done == total -> "Downloaded · $n · $size" to "Plays offline"
            done > 0 -> "Download" to "$done of $n on this phone"
            else -> "Download" to "$n for offline listening"
        }
    }
}

/**
 * Album and playlist pages, under the header, and an artist's top songs (2026-12-11, the user): a frosted
 * card with the cover, "Download" or "Downloaded · N songs · size", the state, and the action (download / progress / tick).
 */
@Composable
private fun DownloadCard(songs: List<Track>, art: String?, modifier: Modifier = Modifier, eyebrow: String = "Offline") {
    val ctx = LocalContext.current
    val playable = remember(songs) { songs.filter { it.source != "local" } }
    val busy = playable.any { it.id in Downloads.active }
    val queued = Downloads.queued
    // disk checks once per change of the queue, not every progress tick
    val (done, bytes) = remember(playable, queued) { playable.map(Downloads::file).filter { it.exists() }.let { it.size to it.sumOf { f -> f.length() } } }
    val (title, sub) = DownloadLine.of(playable.size, done, busy, android.text.format.Formatter.formatShortFileSize(ctx, bytes))
    FeatureCard(art, eyebrow, title, sub, modifier, artSize = 48.dp) { Circled { DownloadAll(songs) } }
}

/** The page's ⋯: save, queue, radio, download, edit and delete (your playlist; delete asks first). */
@Composable
private fun SheetScope.PageMenu(card: Card, p: YouTube.Page?, tracks: List<Track>, owned: Boolean, from: Pair<String, String>, canEdit: Boolean, onEdit: () -> Unit, onDeleted: () -> Unit) {
    val toasts = LocalToasts.current
    fun act(f: () -> Unit): () -> Unit = { f(); close() }
    // the sheet takes the collection's colour, with its cover big on top and the quick actions under it
    tintFrom(card.art ?: p?.art)
    SheetHeader(card.art ?: p?.art, card.title, listOf(from.first, totals(tracks)).filter { it.isNotBlank() }.joinToString(" · "))
    if (tracks.isNotEmpty()) QuickActions {
        QuickAction(Icons2.Shuffle, "Shuffle", onClick = act { Playback.play(tracks.shuffled(), 0, from) })
        QuickAction(Icons2.AddToQueue, "Add to queue", onClick = act { tracks.forEach(Playback::enqueue); toasts.show("Added ${tracks.size} songs to the queue") })
        if (tracks[0].source == "yt") QuickAction(Icons2.Radio, "Start radio", onClick = act { Playback.startRadio(tracks[0], p?.radio) })
        QuickAction(Icons2.Download, "Download all", onClick = act { tracks.forEach { Downloads.download(it) }; toasts.show("Downloading ${tracks.size} songs") })
    }
    val save = !owned && InnerTube.signedIn && p?.saveId != null
    SheetRows {
    if (save || canEdit) SheetGroup {
        if (save) {
            val saved = Sync.isSaved(card)
            MenuRow2(if (saved) Icons2.InLibrary else Icons2.SaveToLibrary, if (saved) "Remove from library" else "Save to library", onClick = act { Sync.setSaved(card, p!!.saveId!!, !saved) })
        }
        if (canEdit) MenuRow2(Icons2.Edit, "Edit playlist", onClick = act(onEdit))
    }
    if (owned) SheetGroup(destructive = true) { MenuRow2(Icons2.Trash, "Delete playlist", destructive = true) {
        push {
            ConfirmSheet("Delete “${card.title}”?", "It goes from your library${if (card.browseId.startsWith(LIB)) "" else " and YouTube Music"}. This can't be undone.", "Delete playlist") {
                if (card.browseId.startsWith(LIB)) Library.deletePlaylist(card.browseId.removePrefix(LIB)) else Sync.deletePlaylist(card.browseId)
                onDeleted()
            }
        }
    } }
    } }

/** An album's end: date, songs and length, then More by, then the artist. */
private fun LazyListScope.albumEnd(card: Card, songs: List<Track>, sections: List<Section>, artist: Card?, open: (Card, Float, Float) -> Unit) {
    item("footer") {
        val lines = listOfNotNull(YEAR.find(card.subtitle)?.value, totals(songs).ifEmpty { null })
        if (lines.isNotEmpty()) AlbumFooter(lines, Modifier.padding(top = Space2.l, bottom = Space2.s))
    }
    shelves(sections, open)
    item("artist") {
        artist?.let { a ->
            Column {
                SectionHeader("Artist", Modifier.padding(top = Space2.l), action = null)
                ArtistRow(a.art, a.title, sub = "Artist", chevron = true) { open.row(a, round = true) }
            }
        }
    }
}

/** A page's own shelves (More by, Featured on…): tiles in a row, circles for artists. */
private fun LazyListScope.shelves(sections: List<Section>, open: (Card, Float, Float) -> Unit) {
    sections.forEachIndexed { i, s ->
        item("shelf:$i") {
            Column(Modifier.padding(top = Space2.l)) {
                SectionHeader(s.title, action = null)
                CardShelf(s.cards, open)
            }
        }
    }
}

/** A row of albums, playlists or artists, each in its own shape. */
@Composable
internal fun CardShelf(cards: List<Card>, open: (Card, Float, Float) -> Unit, size: androidx.compose.ui.unit.Dp = ArtDims.SHELF) {
    LazyRow(contentPadding = PaddingValues(horizontal = Space2.gutter), horizontalArrangement = Arrangement.spacedBy(Space2.m)) {
        items(cards, key = { it.browseId }) { x -> CardTile(x, open, if (Kinds.artist(x)) ArtDims.ARTIST else size) }
    }
}

/** An album, playlist, mix or artist (a circle) as a tile; its cover grows into the page it opens. */
@Composable
internal fun CardTile(x: Card, open: (Card, Float, Float) -> Unit, size: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    if (Kinds.artist(x)) ArtistCircle(x.art, x.title, modifier, size = size) { open.tile(x, size, round = true) }
    else Column(modifier.width(size).press2(x.title) { open.tile(x, size) }, verticalArrangement = Arrangement.spacedBy(Space2.s)) {
        TileArt(x.art, x.browseId, size, Shape2.cover(size))
        Column {
                    androidx.compose.foundation.text.BasicText(x.title, style = Type2.row.copy(color = T2.c.text), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    androidx.compose.foundation.text.BasicText(Kinds.line(x.subtitle), style = Type2.secondary.copy(color = subInk()), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
    }
}

/** The artist's shelves sorted into the board's sections. Pure, so it's tested. */
object ArtistShelves {
    data class Sorted(val albums: List<Card>, val singles: List<Card>, val videos: List<Track>, val similar: List<Card>, val other: List<Section>)

    fun of(sections: List<Section>): Sorted {
        var albums = emptyList<Card>(); var singles = emptyList<Card>(); var videos = emptyList<Track>(); var similar = emptyList<Card>()
        val other = mutableListOf<Section>()
        sections.forEach { s ->
            val t = s.title.lowercase()
            when {
                t.contains("single") && s.cards.isNotEmpty() -> if (singles.isEmpty()) singles = s.cards
                t.contains("album") && s.cards.isNotEmpty() -> if (albums.isEmpty()) albums = s.cards
                t.contains("video") && s.tracks.isNotEmpty() -> if (videos.isEmpty()) videos = s.tracks
                s.cards.isNotEmpty() && s.cards.all(Kinds::artist) -> if (similar.isEmpty()) similar = s.cards
                s.tracks.isEmpty() && s.cards.isNotEmpty() -> other += s
            }
        }
        return Sorted(albums, singles, videos, similar, other)
    }
}

@Composable
private fun ArtistPage(card: Card, origin: Origin?, loaded: Pages2.Loaded?, error: String?, list: LazyListState, pad: PaddingValues, onOpen: (Card, Origin?) -> Unit, onPush: (Route2) -> Unit, retry: () -> Unit) {
    val c = T2.c
    val open = opener(onOpen)
    val p = loaded?.page
    val songs = p?.tracks.orEmpty()
    val ids = remember(songs) { songs.mapTo(HashSet()) { it.id } }
    val mine = Playback.current?.id in ids
    val from = "Artist" to card.title
    val sorted = remember(loaded) { ArtistShelves.of(loaded?.extra?.ifEmpty { null } ?: p?.sections.orEmpty()) }
    var singles by rememberSaveable { mutableIntStateOf(0) }
    val toasts = LocalToasts.current
    // follow state as YouTube gave it with the page; flips at once, back if YouTube refuses
    var following by remember(p) { mutableStateOf(p?.let { if (it.channel != null) it.subscribed else null }) }
    val accent = rememberAccent(Playback.current?.art?.takeIf { mine } ?: songs.firstOrNull()?.art) ?: c.text
    val photo = p?.art ?: card.art
    val face = card.art ?: photo // the picture on the tile it was opened from: the page has that tile's colour, and keeps it once its own photo is in
    val tint = rememberFootTint(face)
    // the top-right Info circle: the artist's photo, audience, other stats and the full bio in a sheet
    val sheets = LocalSheets.current
    val pageKey = Route2.Collection(card).key
    val info = ChromeAction(Icons2.Info, "About ${card.title}") { sheets?.show { ArtistInfoSheet(photo, card, p?.about) } }
    val latestInfo by rememberUpdatedState(info)
    DisposableEffect(pageKey) { Chrome2.more[pageKey] = ChromeAction(Icons2.Info, "About ${card.title}") { latestInfo() }; onDispose { Chrome2.more.remove(pageKey) } }
    LazyColumn(Modifier.fillMaxSize().pageTint(pageKey, tint), list, PaddingValues(bottom = pad.calculateBottomPadding())) {
        item("photo") {
            ArtistHeader(
                photo, card.title, p?.about?.stat?.ifBlank { null } ?: Kinds.line(card.subtitle).removePrefix("Artist").removePrefix(" · ").ifBlank { "Artist" },
                following = following == true, base = tint ?: c.bg, top = pad.calculateTopPadding(),
                cover = { size, corner, foot, onShape -> HeaderArt(photo, card.browseId, origin, size, corner, foot = foot, onShape = onShape) },
                onFollow = {
                    val was = following
                    val channel = p?.channel
                    if (!InnerTube.signedIn) toasts.show("Sign in to YouTube Music to follow artists")
                    else if (was != null && channel != null) {
                        following = !was
                        appScope.launch {
                            runCatching { withContext(Dispatchers.IO) { InnerTube.post(if (was) "subscription/unsubscribe" else "subscription/subscribe", JSONObject().put("channelIds", JSONArray().put(channel))) } }
                                .onSuccess { p?.let { Pages2.put(card.browseId, Pages2.Loaded(it.copy(subscribed = !was), loaded?.extra.orEmpty())) } }
                                .onFailure { following = was; toasts.show(it.message ?: "Couldn't update") }
                        }
                    }
                },
            )
        }
        when {
            p == null && error != null -> item("err") { Note("Couldn't load this page", error, action = "Try again", onAction = retry) }
            p == null -> {
                item("sf") { SkeletonFeatures(skeletonOut().padding(top = Space2.l)) }
                item("sh") { SkeletonHeader(skeletonOut().padding(top = Space2.l)) }
                items(5, key = { "s$it" }) { SkeletonRow(skeletonOut()) }
            }
        }
        // ref 25's card under the Follow capsule: the latest release, frosted, a small cover; the top songs' Download card
        // beside it (2026-12-17, the user), for the songs the Top songs section has; no songs (or not loaded yet): no card
        val latest = sorted.albums.firstOrNull() ?: sorted.singles.firstOrNull()
        val cards = listOfNotNull<@Composable (Modifier) -> Unit>(
            latest?.let { l -> { m ->
                FeatureCard(
                    l.art, "Latest release", l.title, Kinds.line(l.subtitle), m,
                    artSize = 48.dp, onClick = { open(l, 48f, Shape2.cover(48.dp).value) },
                ) { CircleButton(Icons2.Chevron, "Open ${l.title}", size = Ctl.CIRCLE_S) { open.row(l) } }
            } },
            if (songs.isNotEmpty()) { m -> DownloadCard(songs, songs[0].art, m, eyebrow = "Top songs") } else null,
        )
        if (cards.isNotEmpty()) item("latest") { FeatureRow(cards, skeletonIn().padding(top = Space2.l)) }
        // Play and Shuffle ride on the Top songs header (ref 25 has one button, Follow, under the name)
        val play: () -> Unit = { if (mine) Playback.toggle() else if (songs.isNotEmpty()) Playback.play(songs, 0, from) else p?.radio?.let { Playback.playMix(Card("VL$it", card.title, "", card.art)) } }
        val buttons: @Composable RowScope.() -> Unit = {
            if (songs.isNotEmpty()) CircleButton(Icons2.Shuffle, "Shuffle", size = Ctl.CIRCLE) { Playback.play(songs.shuffled(), 0, from) }
            PlayCircle(mine && Playback.wanted, size = Ctl.CIRCLE, onClick = play)
        }
        if (songs.isNotEmpty()) {
            item("top") { SectionHeader("Top songs", skeletonIn().padding(top = Space2.l), onAction = if (songs.size > 5) ({ onPush(Route2.Shelf("${card.title} · Songs", songs, emptyList(), artist = true)) }) else null, trailing = buttons) }
            itemsIndexed(songs.take(5), key = { _, t -> "t:${t.id}" }, contentType = { _, _ -> "song" }) { i, t -> SongRow(t, skeletonIn(), accent = accent, divider = i < 4 && i < songs.size - 1, plays = true) { Playback.playSong(t) } }
        } else if (p?.radio != null) item("radio") { SectionHeader("${card.title} radio", Modifier.padding(top = Space2.l), action = null, trailing = buttons) }
        val discs = listOf("Albums" to sorted.albums, "Singles" to sorted.singles).filter { it.second.isNotEmpty() }
        if (discs.isNotEmpty()) item("discs") {
            val at = singles.coerceIn(0, discs.lastIndex)
            Column(Modifier.padding(top = Space2.l)) {
                if (discs.size == 2) SectionHeader(discs[at].first, switches = discs.map { it.first }, selected = at, onSwitch = { singles = it })
                else SectionHeader(discs[0].first, action = null)
                CardShelf(discs[at].second, open)
            }
        }
        if (sorted.videos.isNotEmpty()) item("videos") {
            Column(Modifier.padding(top = Space2.l)) {
                SectionHeader("Videos", onAction = { onPush(Route2.Shelf("${card.title} · Videos", sorted.videos, emptyList(), artist = true)) })
                LazyRow(contentPadding = PaddingValues(horizontal = Space2.gutter), horizontalArrangement = Arrangement.spacedBy(Space2.m)) {
                    items(sorted.videos, key = { it.id }) { v -> VideoTile(v.art, v.title, listOf(v.album, v.artist, com.wetune.playCount(v), if (v.durationMs > 0) clock(v.durationMs) else "").filter { it.isNotBlank() }.take(2).joinToString(" · ")) { Playback.playSong(v) } }
                }
            }
        }
        sorted.other.forEachIndexed { i, s ->
            item("o$i") { Column(Modifier.padding(top = Space2.l)) { SectionHeader(s.title, action = null); CardShelf(s.cards, open) } }
        }
        if (sorted.similar.isNotEmpty()) item("similar") {
            Column(Modifier.padding(top = Space2.l)) {
                SectionHeader("Similar artists", action = null)
                CardShelf(sorted.similar, open)
            }
        }
    }
}

/** A Home shelf's "See all" (and an artist's songs or videos): its first cover, Play · Shuffle · Download, the list. */
@Composable
fun ShelfPage(r: Route2.Shelf, list: LazyListState, pad: PaddingValues, onOpen: (Card, Origin?) -> Unit) {
    val open = opener(onOpen)
    val songs = r.tracks
    val ids = remember(songs) { songs.mapTo(HashSet()) { it.id } }
    val mine = Playback.current?.id in ids
    val from = "Playlist" to r.title
    val accent = rememberAccent(Playback.current?.art?.takeIf { mine }) ?: T2.c.text
    val tint = rememberFootTint(songs.firstOrNull()?.art ?: r.cards.firstOrNull()?.art)
    LazyColumn(Modifier.fillMaxSize().pageTint(r.key, tint), list, PaddingValues(bottom = pad.calculateBottomPadding())) {
        item("header") {
            CollectionHeader(
                songs.firstNotNullOfOrNull { it.art } ?: r.cards.firstNotNullOfOrNull { it.art }, r.title, if (songs.isNotEmpty()) "Songs" else "${r.cards.size} items", totals(songs).replace(" · ", ", "),
                base = tint ?: T2.c.bg,
                playing = mine && Playback.wanted,
                onPlay = { if (mine) Playback.toggle() else if (songs.isNotEmpty()) Playback.play(songs, 0, from) },
                onShuffle = { if (songs.isNotEmpty()) Playback.play(songs.shuffled(), 0, from) },
                download = { if (songs.isNotEmpty()) DownloadAll(songs) },
            )
            Spacer(Modifier.height(Space2.l))
        }
        itemsIndexed(songs, key = { i, t -> "t:$i:${t.id}" }, contentType = { _, _ -> "song" }) { i, t -> SongRow(t, accent = accent, plays = showsPlays(r)) { Playback.play(songs, i, from) } }
        itemsIndexed(r.cards, key = { i, x -> "c:$i:${x.browseId}" }) { _, x ->
            CollectionRow(x.art, x.title, Kinds.line(x.subtitle), round = Kinds.artist(x), thread = x.browseId) { open.row(x) }
        }
    }
}

/** The artist info sheet's sizes (2026-12-11, the user's Info button; laid out after their ref image 6). */
internal object ArtistInfoDims {
    val PHOTO = 128.dp // the round photo, centred on top
    val BIO_MAX = 320.dp // the bio card scrolls past this
    val NAME = 26.sp

    /** The stat lines worth a capsule: the audience, then the page subtitle's own facts (subscribers…), no repeats. Pure, so it's tested. */
    fun stats(stat: String?, subtitle: String): List<String> =
        listOfNotNull(stat, Kinds.line(subtitle).removePrefix("Artist").removePrefix(" · ")).map { it.trim() }.filter { it.isNotBlank() }.distinct()

    /** The audience line split for the hero stat: "652M monthly audience" → ("652M", "monthly audience"); null if blank. Pure, so it's tested. */
    fun audience(stat: String?): Pair<String, String>? {
        val s = stat?.trim().orEmpty().ifEmpty { return null }
        val i = s.indexOf(' ')
        return if (i < 0) s to "" else s.substring(0, i) to s.substring(i + 1).trim()
    }
}

/**
 * The artist page's Info: centred and calm (ref 6): the round photo in its light ring, the name big, the audience and
 * any other stats as capsules, then the whole Wikipedia bio in a card that scrolls, with its source under it.
 */
@Composable
private fun SheetScope.ArtistInfoSheet(photo: String?, card: Card, about: YouTube.About?) {
    val c = T2.c
    val s = ArtistInfoDims.PHOTO
    tintFrom(card.art ?: photo)
    Column(Modifier.fillMaxWidth().padding(horizontal = SheetDims.INSET), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.border(HeaderDims.PHOTO_RING, c.text.copy(alpha = 0.3f), CircleShape).padding(HeaderDims.PHOTO_RING)) { ArtImage(photo, Modifier.size(s), s / 2, size = s) }
        Spacer(Modifier.height(SheetDims.GAP))
        BasicText(card.title, style = Type2.hero.copy(fontSize = ArtistInfoDims.NAME, lineHeight = 32.sp, color = sheetInk(), textAlign = TextAlign.Center), maxLines = 2)
        // the audience is the hero stat: a big number in the primary tint over a small label; the rest stay capsules
        val hero = ArtistInfoDims.audience(about?.stat)
        if (hero != null) Column(Modifier.padding(top = Space2.m), horizontalAlignment = Alignment.CenterHorizontally) {
            BasicText(hero.first, style = Type2.display.copy(color = primaryFill(), textAlign = TextAlign.Center), maxLines = 1)
            if (hero.second.isNotBlank()) BasicText(hero.second, style = Type2.label.copy(color = subInk(primaryFill()), textAlign = TextAlign.Center), maxLines = 1)
        }
        val stats = ArtistInfoDims.stats(if (hero != null) null else about?.stat, card.subtitle)
        if (stats.isNotEmpty()) Row(Modifier.padding(top = Space2.s), horizontalArrangement = Arrangement.spacedBy(Space2.s)) { stats.forEach { PillTag(it, ink = c.text) } }
    }
    SheetGroup {
        Column(Modifier.heightIn(max = ArtistInfoDims.BIO_MAX).verticalScroll(rememberScrollState()).padding(horizontal = SheetDims.INSET, vertical = Space2.m)) {
            val bio = about?.bio.orEmpty()
            BasicText(bio.ifBlank { "YouTube Music has no bio for ${card.title} yet." }, style = Type2.secondary.copy(color = if (bio.isBlank()) c.text3 else c.text))
            if (bio.isNotBlank() && about?.source?.isNotBlank() == true) BasicText(about.source, Modifier.padding(top = Space2.s), style = Type2.caption.copy(color = c.text3))
        }
    }
}
