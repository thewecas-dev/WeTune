package com.wetune.ui2

import androidx.compose.foundation.layout.*
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import com.wetune.Library
import com.wetune.Playback
import com.wetune.Settings
import com.wetune.sources.Card
import com.wetune.sources.Track
import com.wetune.ui2.kit.*
import com.wetune.youtube.InnerTube
import com.wetune.youtube.Sync
import kotlinx.coroutines.launch

/*
 * Phase 6b (Browse board): Library. Liked songs and Downloads as entry tiles; then one mixed grid (albums square,
 * artists round, playlists stacked) by recently played, a plain-text filter row with the sort icon, a grid / list
 * toggle, and New playlist.
 */

/** Library's filter and order. Pure, so it's tested. */
object LibraryGrid {
    val FILTERS = listOf("All", "Playlists", "Albums", "Artists", "Songs")
    /** The selected filter, kept for the session (the page leaves the composition when an album opens). */
    val selected = mutableIntStateOf(0)
    /** Songs follows the grid / list toggle like the cards do (it used to always show rows). */
    fun songGrid(f: Int, grid: Boolean): Boolean = grid && FILTERS.getOrNull(f) == "Songs"
    /** Song indices in rows of [cols], for the Songs grid. */
    fun songCells(n: Int, cols: Int): List<IntRange> = (0 until n step cols).map { it until minOf(it + cols, n) }
    val SORTS = listOf("recent" to "Recently played", "name" to "Name", "added" to "Recently added")

    fun filter(items: List<Card>, f: Int): List<Card> = when (FILTERS.getOrNull(f)) {
        "Playlists" -> items.filter(Kinds::playlist)
        "Albums" -> items.filter { Kinds.album(it) && !Kinds.artist(it) }
        "Artists" -> items.filter(Kinds::artist)
        else -> items
    }

    /** [recent]: browse ids, most recently opened or played first; the rest keep their place (YouTube's newest first). */
    fun sort(items: List<Card>, by: String, recent: List<String>): List<Card> = when (by) {
        "name" -> items.sortedBy { it.title.lowercase() }
        "recent" -> { val at = recent.withIndex().associate { it.value to it.index }; items.sortedBy { at[it.browseId] ?: Int.MAX_VALUE } }
        else -> items
    }

    /** A Library card's covers: the newest songs' (lists are newest first), each picture once, four at most. */
    fun covers(songs: List<Track>): List<String> = songs.mapNotNull { it.art?.takeIf(String::isNotBlank) }.distinct().take(4)

    /** The Liked songs and Downloads cards' count lines ("1,204 songs", "86 songs · 412 MB"). */
    fun likedLine(n: Int): String = if (n == 0) "No liked songs yet" else String.format(java.util.Locale.ROOT, "%,d songs", n)
    fun downloadsLine(n: Int, bytes: Long): String = if (n == 0) "Nothing downloaded yet" else String.format(java.util.Locale.ROOT, "%,d songs · %s", n, SettingsText.size(bytes))

    /** History's count line: [opened] are the albums, playlists and artists among it. */
    fun historyLine(songs: Int, opened: Int): String = listOfNotNull(
        "$songs songs".takeIf { songs > 1 }, "1 song".takeIf { songs == 1 }, "$opened opened".takeIf { opened > 0 },
    ).joinToString(" · ").ifEmpty { "Nothing played yet" }
}

/** Your songs marked liked: YouTube's (signed in) and this device's own. */
internal fun likedSongs(): List<Track> = if (InnerTube.signedIn) Sync.liked + Library.liked.filter { it.source != "yt" } else Library.liked

/** Everything in the library as cards: YouTube's playlists, this device's playlists, albums, artists. */
private fun libraryCards(): List<Card> =
    Sync.playlists + Library.playlists.map { p -> Card(LIB + p.name, p.name, "Playlist · ${p.tracks.size} songs", PlaylistCovers.of(LIB + p.name) ?: p.tracks.firstOrNull()?.art) } +
        Sync.albums + Sync.artists

@Composable
fun LibraryPage(list: LazyListState, pad: PaddingValues, onGroup: (Route2) -> Unit, onOpen: (Card, Origin?) -> Unit) {
    val c = T2.c
    val open = opener(onOpen)
    val sheets = LocalSheets.current
    val openCard = LocalOpenCard.current
    var filter by LibraryGrid.selected // kept for the session: opening an album and coming Back keeps Albums (and the list keeps its scroll)
    val grid = Settings.libraryGrid
    val sort = Settings.librarySort
    val recent = remember(Settings.recents()) { Settings.recents().filterIsInstance<Card>().map { it.browseId } }
    // playlists still coming in from Spotify lead, whatever the order
    val importing = if (filter <= 1) com.wetune.Imports.all.filter { !it.saved }.map(::importCard) else emptyList()
    val cards = importing + LibraryGrid.sort(LibraryGrid.filter(libraryCards(), filter), sort, recent)
    val liked = likedSongs()
    val dl = Library.downloads
    // three across need 480 dp; under it two, each half the row, so names stay readable
    val narrow = narrowScreen()
    val cols = if (narrow) 2 else 3
    val tile = if (narrow) ((bottomRowWidth() - Space2.m.value) / 2).dp else ArtDims.SHELF
    LazyColumn(Modifier.fillMaxSize(), list, pad) {
        item("head") {
            PageHeader("Library") {
                IconButton2(if (grid) Icons2.List else Icons2.Grid, if (grid) "Show as a list" else "Show as a grid") { Settings.libraryGrid = !grid }
            }
        }
        // Liked songs and Downloads stacked, full width, on Home's frost with no cover tint (direction C, 2026-12-24)
        item("entries") {
            Column(Modifier.padding(horizontal = Space2.gutter, vertical = Space2.s), verticalArrangement = Arrangement.spacedBy(Space2.s)) {
                EntryTile(Icons2.HeartOn, c.liked, "Liked songs", LibraryGrid.likedLine(liked.size), covers = LibraryGrid.covers(liked)) { onGroup(Route2.Group("liked", "Liked songs")) }
                EntryTile(Icons2.Downloaded, c.text, "Downloads", LibraryGrid.downloadsLine(dl.size, com.wetune.Downloads.usedBytes()), covers = LibraryGrid.covers(dl)) { onGroup(Route2.Group("downloads", "Downloads")) }
            }
        }
        // scrolled past, the shell's pinned copy ([LibraryChrome]) takes its place: this one hides so the two never show at once
        item("filters") { LibraryFilters(list, Modifier.padding(vertical = Space2.s).graphicsLayer { alpha = if (libraryPinned(list)) 0f else 1f }) }
        if (LibraryGrid.FILTERS[filter] == "Songs") {
            if (liked.isEmpty()) item("none") { Note("No songs yet", "Songs you like show up here.") }
            val play = { i: Int -> Playback.play(liked, i, "Playlist" to "Liked songs") }
            if (LibraryGrid.songGrid(filter, grid)) {
                // the same tiles as the cards' grid: cover, title, artist; long-press = the song menu
                items(LibraryGrid.songCells(liked.size, cols), key = { row -> "sg:${row.first}:${liked[row.first].id}" }, contentType = { "songs" }) { row ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = Space2.gutter, vertical = Space2.s), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                        row.forEach { i ->
                            val t = liked[i]
                            CoverTile(t.art, t.title, t.artist, size = tile, playing = playingAccent(t.id), onLongClick = { sheets?.show { SongSheet(t, open = openCard) } }) { play(i) }
                        }
                        repeat(cols - row.count()) { Spacer(Modifier.width(tile)) }
                    }
                }
            } else itemsIndexed(liked, key = { i, t -> "s:$i:${t.id}" }, contentType = { _, _ -> "song" }) { i, t -> SongRow(t) { play(i) } }
            return@LazyColumn
        }
        val newPlaylist = { sheets?.show { NewPlaylistSheet() }; Unit }
        if (cards.isEmpty() && filter != 0) item("none") { Note("Nothing here yet", "Albums, artists and playlists you save show up here.") }
        if (grid) {
            // New playlist first; [cols] across, squares and circles dropped to the stacks' baseline
            val cells: List<Card?> = (if (filter == 0 || filter == 1) listOf<Card?>(null) else emptyList()) + cards
            items(cells.chunked(cols), key = { row -> "g:" + row.joinToString { it?.browseId ?: "new" } }) { row ->
                Row(Modifier.fillMaxWidth().padding(horizontal = Space2.gutter, vertical = Space2.s), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                    row.forEach { x ->
                        when {
                            x == null -> NewPlaylistTile(size = tile, onClick = newPlaylist)
                            Kinds.playlist(x) && !Kinds.mix(x) -> {
                                val arts = if (x.browseId.startsWith(LIB)) listOf(x.art) + Library.playlists.firstOrNull { LIB + it.name == x.browseId }?.tracks.orEmpty().mapNotNull { it.art }.filter { it != x.art }.distinct().take(2) else listOf(x.art)
                                StackedTile(arts, x.title, Kinds.line(x.subtitle), size = tile) { open.tile(x, tile) }
                            }
                            else -> CardTile(x, open, tile, Modifier.padding(top = Space2.s * 2))
                        }
                    }
                    repeat(cols - row.size) { Spacer(Modifier.width(tile)) }
                }
            }
        } else {
            if (filter == 0 || filter == 1) item("new") { MenuRow2(Icons2.Plus, "New playlist", onClick = newPlaylist) }
            items(cards, key = { "l:${it.browseId}" }) { x ->
                CollectionRow(x.art, x.title, Kinds.line(x.subtitle), round = Kinds.artist(x), thread = x.browseId) { open.row(x) }
            }
        }
    }
}

/** Library's filter pills and sort button; a new filter starts the list at the top. */
@Composable
private fun LibraryFilters(list: LazyListState, modifier: Modifier = Modifier) = CompositionLocalProvider(LocalFrostTint provides calmFrostTint()) {
    val sheets = LocalSheets.current
    val scope = rememberCoroutineScope()
    var filter by LibraryGrid.selected
    val sort = Settings.librarySort
    FilterRow(LibraryGrid.FILTERS, filter, modifier, onSort = {
        sheets?.show {
            SheetHeading("Sort by", Icons2.Sort, Modifier.padding(start = SheetDims.INSET, end = SheetDims.INSET, bottom = SheetDims.GAP))
            LibraryGrid.SORTS.forEach { (k, label) -> MenuRow2(Icons2.Check.takeIf { k == sort }, label) { Settings.librarySort = k; close() } }
        }
    }) { if (it != filter) { filter = it; scope.launch { list.scrollToItem(0) } } }
}

/** The filter row has scrolled up to its pinned place (the list's top, under the status bar). Read at draw/layout time. */
internal fun libraryPinned(list: LazyListState): Boolean =
    list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "filters" }?.let { it.offset < 0 } ?: (list.firstVisibleItemIndex > 0)

/**
 * The filter row pinned at the top of Library once it scrolls up there (2026-12-24, the user: keep the pills and sort on
 * screen). Beside the page like Search's pills, so they take the navbar's frost of the app backdrop ([LocalChromeBackdrop]):
 * the page can't blur itself. Shown only while pinned, exactly where the list's row would be, so nothing jumps.
 */
@Composable
internal fun LibraryChrome(bd: Backdrop, list: LazyListState, top: androidx.compose.ui.unit.Dp) {
    val pinned by remember(list) { derivedStateOf { libraryPinned(list) } }
    Box(Modifier.fillMaxSize()) { // the page's own size: the same slide as the page
        if (pinned) CompositionLocalProvider(LocalChromeBackdrop provides bd) { LibraryFilters(list, Modifier.padding(top = top + Space2.s)) }
    }
}

/** New playlist: a name, then Create (on YouTube Music when signed in, else on this device). */
@Composable
private fun SheetScope.NewPlaylistSheet() {
    val toasts = LocalToasts.current
    var name by remember { mutableStateOf("") }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Column(Modifier.padding(horizontal = SheetDims.INSET), verticalArrangement = Arrangement.spacedBy(SheetDims.GAP)) {
        SheetHeading("New playlist", Icons2.Plus)
        Field2(name, { name = it }, "Name", focus = focus)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton2("Create", enabled = name.isNotBlank()) {
                val n = name.trim()
                if (InnerTube.signedIn) Sync.createPlaylist(n) else Library.createPlaylist(n)
                toasts.show("Made “$n”")
                close()
            }
        }
    }
    SheetGroup { MenuRow2(Icons2.Import, "Import from Spotify", "Paste a playlist link or open a file") { push { ImportStep() } } }
}
