package com.wetune.ui2

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextAlign
import com.wetune.ImportError
import com.wetune.Imports
import com.wetune.Playback
import com.wetune.SpotifyFile
import com.wetune.SpotifyLink
import com.wetune.SpotifyList
import com.wetune.SpotifyPage
import com.wetune.Wanted
import com.wetune.sources.Card
import com.wetune.sources.Track
import com.wetune.ui2.kit.*
import com.wetune.youtube.InnerTube
import com.wetune.youtube.Sync
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * Import from Spotify (2026-12-27, the user's pick: direction B). A sheet from New playlist takes a link or a file;
 * the playlist's page opens at once and fills in, unsure songs say Check, and it joins the library once it's settled.
 */

internal const val IMPORT = "import:"

/** An import as a Library tile and a page. */
internal fun importCard(im: Imports.Import) = Card(IMPORT + im.id, im.name, "Playlist • " + ImportText.state(im), im.cover)

/** The import's lines. Pure, so they're tested. */
object ImportText {
    fun songs(n: Int) = "$n song${if (n == 1) "" else "s"}"

    /** One line for its tile: "Importing 5 of 48", "2 to check", "Not saved yet". */
    fun state(im: Imports.Import): String = if (im.running) "Importing ${im.looked} of ${im.items.size}" else todo(im).ifEmpty { "Not saved yet" }

    /** "2 to check · 1 not found"; empty when nothing is open. */
    fun todo(im: Imports.Import): String = listOf(im.count(Imports.St.Check) to "to check", im.count(Imports.St.Missing) to "not found").filter { it.first > 0 }.joinToString(" · ") { "${it.first} ${it.second}" }

    /** Why it waits and until when ([at], a clock time). */
    fun stall(why: Imports.Trouble, at: String): Pair<String, String> = when (why) {
        Imports.Trouble.Offline -> "Can't reach YouTube Music" to "Check your connection. Tries again by itself at $at."
        Imports.Trouble.Busy -> "YouTube Music asked for a break" to "Too many searches in a short time. Goes on by itself at $at."
        Imports.Trouble.Down -> "YouTube Music has a problem" to "It answers with errors. Tries again by itself at $at."
    }

    /** Where the playlist goes, or went. [refused]: YouTube wouldn't make it, so it's kept on the phone. */
    fun place(im: Imports.Import, signedIn: Boolean, unsent: Boolean, refused: Boolean): String = when {
        !im.saved -> (if (im.running) "When it's done" else "Once saved") + if (signedIn) ", it's a private playlist on your YouTube Music account." else ", it's kept on this phone. Sign in to have it on YouTube Music."
        !signedIn -> "Saved on this phone."
        refused -> "Saved on this phone. YouTube Music didn't take it."
        unsent -> "Saved. Adding it to your YouTube Music account…"
        else -> "On your YouTube Music account, as a private playlist."
    }

    /** Under the page's title: the strong first part and the rest. */
    fun meta(im: Imports.Import, stalled: Boolean): Pair<String, String> = when {
        im.running -> (if (stalled) "Waiting for YouTube Music" else "Importing") to "${im.looked} of ${im.items.size}"
        im.saved -> songs(im.songs.size) to totals(im.songs).substringAfter(" · ", "")
        else -> songs(im.items.count { it.st != Imports.St.Out }) to todo(im)
    }

    fun searchFailed(why: Imports.Trouble?): String = when (why) {
        Imports.Trouble.Offline -> "Couldn't reach YouTube Music. Check your connection and try again."
        Imports.Trouble.Busy -> "YouTube Music refuses searches for now. Try again in a few minutes."
        else -> "YouTube Music answered with an error. Try again, or use other words."
    }

    /** "Ramya Behara, Deepu · 3:43". */
    fun line(w: Wanted) = listOf(w.artists.joinToString(", "), if (w.durationMs > 0) clock(w.durationMs) else "").filter { it.isNotBlank() }.joinToString(" · ")
    fun line(t: Track) = listOf(t.artist, if (t.durationMs > 0) clock(t.durationMs) else "", t.album).filter { it.isNotBlank() }.joinToString(" · ")

    /** The found playlist's line: a link's hundred may not be all of it. */
    fun found(l: SpotifyList) = (if (l.more) "First ${l.songs.size} songs" else songs(l.songs.size)) + if (l.skipped > 0) " · ${l.skipped} left out (not songs)" else ""
}

/** The page's order: songs to check, then those not found, then the rest, each in the playlist's order. What's saved and played keeps the playlist's own. Pure, so it's tested. */
internal object ImportOrder {
    data class Top(val check: List<Int>, val missing: List<Int>) { val isEmpty get() = check.isEmpty() && missing.isEmpty() }

    fun top(items: List<Imports.Item>) = Top(items.indices.filter { items[it].st == Imports.St.Check }, items.indices.filter { items[it].st == Imports.St.Missing })
    fun rest(n: Int, t: Top): List<Int> { val up = (t.check + t.missing).toHashSet(); return (0 until n).filter { it !in up } }

    /** The list's keys from the first heading on, as [ImportPage] lays them out. */
    fun rows(n: Int, t: Top): List<String> = buildList {
        if (t.check.isNotEmpty()) add("checkHead")
        t.check.mapTo(this) { "i:$it" }
        if (t.missing.isNotEmpty()) add("missingHead")
        t.missing.mapTo(this) { "i:$it" }
        if (!t.isEmpty) add("topEnd")
        rest(n, t).mapTo(this) { "i:$it" }
    }

    /**
     * The row at the top of the screen, [first], goes elsewhere (settled, or now to check): a list would follow it there.
     * How many places to shift so the next row that stays takes its place; null when [first] stays (the list holds it itself).
     */
    fun hold(n: Int, old: Top, new: Top, first: String?): Int? {
        fun part(t: Top, key: String) = key.removePrefix("i:").toIntOrNull()?.let { if (it in t.check) 0 else if (it in t.missing) 1 else 2 }
        if (first == null || part(old, first) == part(new, first)) return null
        val was = rows(n, old); val now = rows(n, new)
        val at = was.indexOf(first)
        val stay = was.drop(at + 1).firstOrNull { part(old, it) == part(new, it) && it in now } ?: return null
        return now.indexOf(stay) - at
    }
}

// ---- the sheet ---------------------------------------------------------------------------------------------------

/** Paste a link or open a file; what was found, then Import. */
@Composable
internal fun SheetScope.ImportStep() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val open = LocalOpenCard.current
    var text by remember { mutableStateOf("") }
    var reading by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<SpotifyList?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val link = remember(text) { SpotifyLink.find(text) }
    LaunchedEffect(text) {
        if (text.isBlank()) return@LaunchedEffect
        found = null; error = null
        delay(500) // one request once the link is whole, not one per key
        if (link == null) { error = "That's not a Spotify playlist link."; return@LaunchedEffect }
        reading = true
        try {
            runCatching { withContext(Dispatchers.IO) { SpotifyPage.read(link) } }
                .onSuccess { found = it }.onFailure { if (it is ImportError) error = it.message else if (it !is kotlinx.coroutines.CancellationException) error = "That didn't work. Open the playlist's file instead." }
        } finally { reading = false }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            text = ""; found = null; error = null; reading = true
            runCatching {
                withContext(Dispatchers.IO) {
                    val name = runCatching { ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull()
                    SpotifyFile.parse(name, ctx.contentResolver.openInputStream(uri)?.use(SpotifyFile::bytes) ?: throw ImportError("Couldn't open this file."))
                }
            }.onSuccess { if (it.size == 1) found = it[0] else push { PickStep(it) } }
                .onFailure { error = (it as? ImportError)?.message ?: "Couldn't open this file." }
            reading = false
        }
    }
    val list = found
    val fromLink = text.isNotBlank()
    StepTitle("Import from Spotify")
    SheetRows {
        Field2(text, { text = it.take(4_000); if (it.isBlank()) { found = null; error = null } }, "Paste a playlist link", Modifier.padding(horizontal = SheetDims.INSET).padding(top = Space2.xs))
        when {
            reading -> Row(Modifier.fillMaxWidth().height(Space2.row).padding(top = SheetDims.GAP), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) { Spinner(T2.c.text2) }
            error != null -> SheetNote(error!!)
            list != null -> {
                SheetGroup { Row2(list.name) {
                    ArtImage(list.art, Modifier.size(RowDims.ART), RowDims.ART_CORNER, size = RowDims.ART)
                    RowText(list.name, ImportText.found(list))
                    Box(Modifier.size(Space2.touch), contentAlignment = Alignment.Center) { Icon2(Icons2.Check, T2.c.text, Ctl.SMALL) }
                } }
                if (list.more) SheetNote(
                    if (fromLink) "A link gives the first ${SpotifyPage.LIMIT} songs. If this playlist is longer, open its file (CSV or JSON) to get them all."
                    else "Only the first ${list.songs.size} songs fit in one YouTube Music playlist.",
                )
            }
            else -> SheetNote("In Spotify, open the playlist, tap Share, then Copy link. The playlist has to be public.")
        }
        if (list == null || (fromLink && list.more)) SheetGroup {
            MenuRow2(Icons2.Import, "Open a file", if (list != null) "Also works for private playlists" else "CSV or JSON, for private or long playlists") { pick.launch(arrayOf("*/*")) }
            MenuRow2(Icons2.Info, "How to get a file") { push { FileHelpStep() } }
        }
        if (list != null) PlayButton(false, Modifier.fillMaxWidth().padding(start = SheetDims.INSET, end = SheetDims.INSET, top = Space2.gutter), ic = null, label = "Import ${ImportText.songs(list.songs.size)}") {
            val im = Imports.add(list)
            close()
            open(importCard(im))
        }
    }
}

@Composable
private fun SheetNote(text: String) =
    BasicText(text, Modifier.padding(start = SheetDims.INSET + Space2.gutter, end = SheetDims.INSET + Space2.gutter, top = SheetDims.GAP), style = Type2.secondary.copy(color = T2.c.text2))

/** A file with several playlists: tick the ones to import. */
@Composable
private fun SheetScope.PickStep(lists: List<SpotifyList>) {
    val open = LocalOpenCard.current
    val toasts = LocalToasts.current
    var on by remember { mutableStateOf(emptySet<Int>()) }
    StepTitle("Choose playlists")
    SheetGroup { LazyColumn(Modifier.heightIn(max = Space2.row * 6)) {
        itemsIndexed(lists) { i, l ->
            CollectionRow(null, l.name, ImportText.found(l), trailing = if (i in on) Icons2.Check else null) { on = if (i in on) on - i else on + i }
        }
    } }
    PlayButton(false, Modifier.fillMaxWidth().padding(start = SheetDims.INSET, end = SheetDims.INSET, top = Space2.gutter), enabled = on.isNotEmpty(), ic = null, label = if (on.size < 2) "Import" else "Import ${on.size} playlists") {
        val made = on.sortedDescending().map { Imports.add(lists[it]) } // the first one ends up on top
        close()
        if (made.size == 1) open(importCard(made[0])) else toasts.show("Importing ${made.size} playlists, see Library")
    }
}

/** How to get an exported file: a quick way by a website, and Spotify's own. */
@Composable
private fun SheetScope.FileHelpStep() {
    val uris = LocalUriHandler.current
    StepTitle("How to get a file")
    SheetRows {
        SheetSection("Quick: Exportify")
        SheetNote("1. Open exportify.app in your browser and sign in to Spotify there.\n2. Tap Export next to the playlist. You get a CSV file.\n3. Come back here and tap Open a file.\n\nExportify is a free website made by other people, not by Spotify or WeTune.")
        SheetGroup { MenuRow2(Icons2.External, "Open exportify.app") { runCatching { uris.openUri("https://exportify.app") } } }
        SheetSection("From Spotify itself")
        SheetNote("1. On spotify.com, open your account, then Account privacy.\n2. Under Download your data, ask for Account data. Spotify emails you a zip, usually after a few days.\n3. Unzip it and open Playlist1.json here. It holds all your playlists; you pick which.\n\nThis file has no song lengths, so matches can't be checked as well.")
    }
}

// ---- the page ----------------------------------------------------------------------------------------------------

/** A playlist coming in: the playlist page's own look, its songs filling in from the top; they play as soon as they're there. */
@Composable
internal fun ImportPage(r: Route2.Collection, list: LazyListState, pad: PaddingValues, onBack: () -> Unit) {
    val c = T2.c
    val id = r.card.browseId.removePrefix(IMPORT)
    val now = Imports.all.firstOrNull { it.id == id }
    var last by remember { mutableStateOf(now) } // cancelled: the page slides away as it was
    if (now != null) last = now
    val im = last ?: return LazyColumn(Modifier.fillMaxSize(), list, pad) { item { Note("This import is gone", "It was finished or cancelled. Finished ones are in your library.") } }
    val sheets = LocalSheets.current
    val songs = im.songs
    val ids = remember(songs) { songs.mapTo(HashSet()) { it.id } }
    val from = "Playlist" to im.name
    val mine = Playback.current?.id in ids
    val front = im.cover
    val arts = listOf(front) + remember(songs, front) { songs.mapNotNull { it.art }.filter { it != front }.distinct().take(2) }
    val tint = rememberFootTint(front)
    val accent = rememberAccent(Playback.current?.art?.takeIf { mine } ?: front) ?: c.text
    val save = { if (im.count(Imports.St.Check) > 0) sheets?.show { SaveSheet(im) } else Imports.saveNow(id, false) }
    val menu by rememberUpdatedState({ sheets?.show { ImportMenu(im, onBack) }; Unit })
    DisposableEffect(r.key, im.saved) { if (!im.saved) Chrome2.more[r.key] = { menu() }; onDispose { Chrome2.more.remove(r.key) } }
    val row: @Composable (Int) -> Unit = { i ->
        val x = im.items[i]
        val song = x.song
        when {
            song != null -> SongRow(song, accent = accent, onRemove = if (im.saved) null else ({ Imports.leaveOut(id) { n, _ -> n == i } })) { Playback.play(songs, songs.indexOfFirst { it.id == song.id }.coerceAtLeast(0), from) }
            x.st == Imports.St.Check -> {
                val check = { sheets?.show { ChooseSheet(id, i, x) }; Unit }
                Row2("Check ${x.w.title}", onClick = check) {
                    ArtImage(x.track?.art, Modifier.size(RowDims.ART).graphicsLayer { alpha = 0.45f }, RowDims.ART_CORNER, size = RowDims.ART)
                    RowText(x.w.title, x.why)
                    TextButton2("Check", onClick = check)
                }
            }
            // nothing moves: the user can find it by hand meanwhile
            x.st == Imports.St.Waiting -> Row2(x.w.title, onClick = if (Imports.stalled != null) ({ sheets?.show { SearchStep(id, i, x.w) }; Unit }) else null) {
                Box(Modifier.size(RowDims.ART).background(c.fill, Shape2.rounded(RowDims.ART_CORNER)))
                RowText(x.w.title, x.w.artists.joinToString(", "), titleColor = c.text3)
            }
            x.st == Imports.St.Missing -> MissingRow(x) { sheets?.show { SearchStep(id, i, x.w) } }
        }
    }
    // unsure songs on top; the order waits while a finger or a sheet is on the page, so no row moves under it
    var touched by remember { mutableStateOf(false) }
    var top by remember { mutableStateOf(ImportOrder.top(im.items)) }
    LaunchedEffect(id) {
        snapshotFlow { Imports.all.firstOrNull { it.id == id }?.let { ImportOrder.top(it.items) } to (touched || list.isScrollInProgress || sheets?.isOpen == true) }
            .collectLatest { (now, busy) -> if (now != null && !busy) { delay(400); top = now } }
    }
    val rest = remember(top, im.items.size) { ImportOrder.rest(im.items.size, top) }
    val shown = remember { arrayOf(top) }
    SideEffect {
        val old = shown[0]; shown[0] = top
        if (old != top) ImportOrder.hold(im.items.size, old, top, list.layoutInfo.visibleItemsInfo.firstOrNull()?.key as? String)
            ?.let { list.requestScrollToItem((list.firstVisibleItemIndex + it).coerceAtLeast(0), list.firstVisibleItemScrollOffset) }
    }
    LazyColumn(
        Modifier.fillMaxSize().pageTint(r.key, tint).pointerInput(Unit) {
            awaitPointerEventScope { while (true) touched = awaitPointerEvent(PointerEventPass.Initial).changes.any { it.pressed } }
        }, list, pad,
    ) {
        item("header") {
            val (strong, rest) = ImportText.meta(im, Imports.stalled != null)
            CollectionHeader(
                arts, im.name, strong, rest, base = tint ?: c.bg, glowAbove = pad.calculateTopPadding() + Space2.s, playing = mine && Playback.wanted,
                onPlay = { if (mine) Playback.toggle() else if (songs.isNotEmpty()) Playback.play(songs, 0, from) },
                onShuffle = { if (songs.isNotEmpty()) Playback.play(songs.shuffled(), 0, from) },
                download = { if (im.running) Spinner(c.text, Ctl.ICON, im.looked.toFloat() / im.items.size) else if (songs.isNotEmpty()) DownloadAll(songs) },
                cover = { size, corner -> HeaderArt(front, r.card.browseId, r.origin, size, corner) },
                modifier = Modifier.padding(top = Space2.s),
            )
            Spacer(Modifier.height(Space2.m))
        }
        item("place") {
            val name = im.saveAs ?: im.name
            CaptionLine(
                ImportText.place(im, InnerTube.signedIn, Sync.pending > 0, com.wetune.Library.playlists.any { it.name == name }),
                Modifier.padding(bottom = Space2.s), start = Space2.gutter,
            )
        }
        if (im.running) Imports.stalled?.let { s ->
            item("stalled") {
                val ctx = LocalContext.current
                val (what, next) = ImportText.stall(s.why, android.text.format.DateFormat.getTimeFormat(ctx).format(java.util.Date(s.next)))
                Row2("Try again", enabled = !Imports.trying, onClick = { Imports.retry() }, tall = true) {
                    RowText(if (Imports.trying) "Trying again…" else what, if (Imports.trying) "Asking YouTube Music" else next, subLines = 2)
                    if (Imports.trying) Box(Modifier.size(Space2.touch), contentAlignment = Alignment.Center) { Spinner(c.text2) }
                    else TextButton2("Try now") { Imports.retry() }
                }
            }
        }
        if (!im.running && !im.saved) {
            if (songs.isEmpty() && im.count(Imports.St.Check) == 0) item("none") { Note("Nothing to save", "None of these songs were found on YouTube Music. Search for them below, or cancel the import from the menu.") }
            else item("save") {
                Row2("Save this playlist", onClick = { save() }) {
                    RowText("Not in your library yet", if (ImportText.todo(im).isEmpty()) "Save it to keep it" else "Settle the songs below, or save it now")
                    TextButton2("Save") { save() }
                }
            }
        }
        // lengths are the real proof: say so when there were none to compare
        val byName = im.count(Imports.St.Name)
        if (!im.running && byName > 0) item("byName") {
            CaptionLine("${ImportText.songs(byName)} matched by title and artist only, there was no length to compare.", Modifier.padding(vertical = Space2.s), start = Space2.gutter)
        }
        if (top.check.isNotEmpty()) item("checkHead") { SectionHeader("${top.check.size} to check", action = null) }
        items(top.check, key = { "i:$it" }) { row(it) }
        if (top.missing.isNotEmpty()) item("missingHead") { SectionHeader("${top.missing.size} not found", action = "Leave out") { Imports.leaveOut(id) { _, x -> x.st == Imports.St.Missing } } }
        items(top.missing, key = { "i:$it" }) { row(it) }
        if (!top.isEmpty) item("topEnd") { Spacer(Modifier.height(Space2.m)) }
        items(rest, key = { "i:$it" }) { row(it) }
    }
}

@Composable
private fun MissingRow(x: Imports.Item, onSearch: () -> Unit) = Row2("Search for ${x.w.title}", onClick = onSearch) {
    Box(Modifier.size(RowDims.ART).background(T2.c.fill, Shape2.rounded(RowDims.ART_CORNER)), contentAlignment = Alignment.Center) { Icon2(Icons2.Search, T2.c.text3, Ctl.SMALL) }
    RowText(x.w.title, x.why.ifEmpty { ImportText.line(x.w) })
    TextButton2("Search", onClick = onSearch)
}

/** An unsure song: what Spotify says, the candidates (the guess ticked), search, or leave it out. */
@Composable
private fun SheetScope.ChooseSheet(id: String, i: Int, x: Imports.Item) {
    SheetTitle("Which one is it?")
    OnSpotify(x.w)
    SheetRows {
        SheetGroup {
            x.options.forEach { t -> CollectionRow(t.art, t.title, ImportText.line(t), trailing = if (t.id == x.track?.id) Icons2.Check else null) { Imports.choose(id, i, t); close() } }
        }
        SheetGroup {
            MenuRow2(Icons2.Search, "Search for it") { push { SearchStep(id, i, x.w) } }
            MenuRow2(Icons2.Close, "Leave it out") { Imports.leaveOut(id) { n, _ -> n == i }; close() }
        }
    }
}

@Composable
private fun OnSpotify(w: Wanted) =
    BasicText(
        "On Spotify: " + listOf(w.title, ImportText.line(w)).filter { it.isNotBlank() }.joinToString(" · "),
        Modifier.fillMaxWidth().padding(horizontal = SheetDims.INSET + Space2.gutter), style = Type2.secondary.copy(color = T2.c.text2, textAlign = TextAlign.Center), maxLines = 3,
    )

/** The user's own search for one song: songs, then videos. */
@Composable
private fun SheetScope.SearchStep(id: String, i: Int, w: Wanted) {
    val scope = rememberCoroutineScope()
    var q by remember { mutableStateOf("${w.title} ${w.artists.firstOrNull().orEmpty()}".trim()) }
    var busy by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<Track>?>(null) }
    var failed by remember { mutableStateOf<String?>(null) }
    fun search() {
        if (q.isBlank() || busy) return
        busy = true; failed = null
        scope.launch {
            val r = runCatching { withContext(Dispatchers.IO) { (Imports.byHand(q, "songs").take(10) + runCatching { Imports.byHand(q, "videos").take(5) }.getOrDefault(emptyList())).distinctBy { it.id } } }
            results = r.getOrNull(); failed = r.exceptionOrNull()?.let { ImportText.searchFailed(Imports.trouble(it)) }; busy = false
        }
    }
    LaunchedEffect(Unit) { search() }
    StepTitle("Search for it")
    OnSpotify(w)
    Field2(q, { q = it }, "Song and artist", Modifier.padding(horizontal = SheetDims.INSET).padding(top = SheetDims.GAP), onSearch = ::search)
    val list = results.orEmpty()
    when {
        busy -> Box(Modifier.fillMaxWidth().height(Space2.row), contentAlignment = Alignment.Center) { Spinner(T2.c.text2) }
        failed != null -> SheetNote(failed!!)
        list.isEmpty() -> SheetNote("Nothing found. Try fewer words.")
        else -> SheetGroup { LazyColumn(Modifier.heightIn(max = Space2.row * 5)) {
            items(list, key = { it.id }) { t -> CollectionRow(t.art, t.title, ImportText.line(t)) { Imports.choose(id, i, t); close() } }
        } }
    }
    SheetGroup { MenuRow2(Icons2.Close, "Leave it out") { Imports.leaveOut(id) { n, _ -> n == i }; close() } }
}

/** Saving with songs still unsure: the best guesses, or without them. */
@Composable
private fun SheetScope.SaveSheet(im: Imports.Import) {
    val unsure = im.count(Imports.St.Check); val missing = im.count(Imports.St.Missing)
    SheetTitle("Save “${im.name}”?", Icons2.SaveToLibrary)
    BasicText(
        "${ImportText.songs(unsure)} still to check." + if (missing > 0) " ${ImportText.songs(missing)} not found, left out." else "",
        Modifier.fillMaxWidth().padding(horizontal = SheetDims.INSET + Space2.gutter), style = Type2.secondary.copy(color = T2.c.text2, textAlign = TextAlign.Center),
    )
    SheetGroup {
        MenuRow2(Icons2.Check, "Use the best guesses", "Some may be the wrong version") { Imports.saveNow(im.id, true); close() }
        if (im.songs.isNotEmpty()) MenuRow2(Icons2.RemoveFromList, "Leave the unsure ones out") { Imports.saveNow(im.id, false); close() }
        MenuRow2(Icons2.Close, "Cancel") { close() }
    }
}

/** The page's ⋯ while it isn't saved: stop looking and keep what's found, or drop the import. */
@Composable
private fun SheetScope.ImportMenu(im: Imports.Import, onBack: () -> Unit) {
    tintFrom(im.cover)
    SheetHeader(im.cover, im.name, "Import from Spotify")
    SheetGroup {
        if (im.running && im.looked > 0) MenuRow2(Icons2.Check, "Stop and keep the first ones", "${im.looked} of ${im.items.size} looked up") { Imports.stop(im.id); close() }
        MenuRow2(Icons2.Trash, "Cancel import", destructive = true) {
            push { ConfirmSheet("Cancel this import?", "“${im.name}” isn't saved yet, so nothing of it is kept.", "Cancel import") { Imports.cancel(im.id); onBack() } }
        }
    }
}
