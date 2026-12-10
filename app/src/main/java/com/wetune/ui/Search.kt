package com.wetune.ui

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.width
import androidx.compose.ui.input.nestedscroll.nestedScroll
import coil3.compose.AsyncImage
import com.wetune.ui.player.fmt
import com.wetune.Playback
import com.wetune.Settings
import com.wetune.Video
import com.wetune.recentKey
import com.wetune.sources.Card
import com.wetune.sources.Track
import com.wetune.youtube.Items
import com.wetune.youtube.YouTube
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.StartOffsetType
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos

private val KINDS = listOf("all" to "All", "songs" to "Songs", "albums" to "Albums", "artists" to "Artists", "playlists" to "Playlists", "videos" to "Videos")

/**
 * One filter's results. A filter: its [items]. All: YouTube Music's own [top] result plus each filter's results in
 * [parts] (the very lists those tabs then show). [corrected]: the query YouTube searched instead (spelling fixed);
 * [exact]: searched as typed, spelling fix off.
 */
private data class Results(
    val query: String, val kind: String, val exact: Boolean, val items: Items = Items(emptyList(), emptyList()),
    val top: Any? = null, val corrected: String? = null, val parts: Map<String, Items> = emptyMap(),
)

/** Results kept for the session, so coming back to the tab shows the last search at once. */
private object SearchState {
    var results by mutableStateOf<Results?>(null)
    val byKind = HashMap<String, Results>() // each filter's results for the current query; cleared when the query changes
    val totals = HashMap<String, String>() // album / playlist browseId → "14 songs · 56 min" (see CountedRow)
}

@Composable
fun SearchScreen() {
    val c = WT.c
    val focus = LocalFocusManager.current
    var query by rememberSaveable { mutableStateOf(SearchState.results?.query.orEmpty()) }
    var kind by rememberSaveable { mutableStateOf("all") }
    var focused by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var attempt by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    var exact by rememberSaveable(query) { mutableStateOf(false) } // "Search instead for …": spelling fix off for this query
    val state = rememberLazyListState()
    ReselectToTop(state)
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val fx = remember { Landing(scope) }
    val hue = LocalAccent.current.takeOrElse { c.on }

    // typing is debounced and keeps the previous results (dimmed) until the new ones arrive; a filter already fetched
    // for this query comes back at once, a new one shows placeholders (never another filter's results)
    LaunchedEffect(query, kind, attempt, exact) {
        val q = query.trim()
        if (q.isEmpty()) { error = null; fx.settle(); return@LaunchedEffect }
        val r = SearchState.results
        if (r != null && r.query == q && r.kind == kind && r.exact == exact) { fx.settle(); return@LaunchedEffect }
        if (SearchState.byKind.values.firstOrNull()?.let { it.query != q || it.exact != exact } == true) SearchState.byKind.clear()
        SearchState.byKind[kind]?.let { SearchState.results = it; fx.landed(); error = null; state.scrollToItem(0); return@LaunchedEffect }
        if (r != null && r.query == q) SearchState.results = null else delay(350)
        loading = true
        fx.searching()
        try {
            runCatching { search(q, kind, exact) }
                .onSuccess {
                    SearchState.byKind[kind] = it; SearchState.results = it; fx.landed(); error = null; state.scrollToItem(0)
                    // All fetched every filter's results: each tab then opens at once, the same list in the same order
                    it.parts.forEach { (k, items) -> SearchState.byKind.getOrPut(k) { Results(q, k, exact, items, corrected = it.corrected) } }
                }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; error = it.message ?: "Search failed"; fx.settle() }
        } finally { loading = false } // also when a newer query cancels this one (the dim stays for that one)
    }
    // the 2 dp hue line sweeping along the field's bottom while a search runs
    val busy = androidx.compose.animation.core.animateFloatAsState(if (loading) 1f else 0f, Motion.small(), label = "busy")
    val sweep = if (loading || busy.value > 0f) androidx.compose.animation.core.rememberInfiniteTransition(label = "sweep")
        .animateFloat(-1f, 2.6f, infiniteRepeatable(tween(1000, easing = CubicBezierEasing(0.4f, 0f, 0.2f, 1f))), label = "x") else null
    fun commit() { query.trim().takeIf { it.isNotEmpty() }?.let(Settings::addRecentSearch); focus.clearFocus() }

    Column(Modifier.fillMaxSize().statusPad().padding(horizontal = com.wetune.ui.player.wideGutter())) { // sideways: centred
        // the title folds away (and back) as the field takes focus, instead of the field jumping to the top
        androidx.compose.animation.AnimatedVisibility(
            !focused && query.isEmpty(),
            enter = androidx.compose.animation.expandVertically(Motion.fold()) + androidx.compose.animation.fadeIn(Motion.small()),
            exit = androidx.compose.animation.shrinkVertically(Motion.fold()) + androidx.compose.animation.fadeOut(Motion.small()),
        ) { PageTitle("Search") }
        // Back while searching: clear and leave the field (the × clears without leaving)
        androidx.activity.compose.BackHandler(enabled = focused || query.isNotEmpty()) { query = ""; focus.clearFocus() }
        Row(Modifier.padding(start = Space.l, end = Space.l, top = Space.m), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).height(Rows.target).glass(Radius.Control).drawWithContent {
                    drawContent()
                    val x = sweep?.value ?: return@drawWithContent
                    val l = size.height / 2; val span = size.width - 2 * l; val w = 0.4f * span; val h = 2.dp.toPx() // l: clear of the corners
                    clipRect(l, size.height - h, l + span, size.height) {
                        drawRoundRect(hue.copy(alpha = busy.value), Offset(l + w * x, size.height - h), Size(w, h), CornerRadius(h / 2))
                    }
                }.padding(start = Space.m, end = if (query.isEmpty()) Space.m else 0.dp), // the clear button brings its own room
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s),
            ) {
                Icon(Icons.Search, c.onSecondary, 18.dp)
                BasicTextField(
                    query, { query = it }, singleLine = true,
                    textStyle = Type.body.copy(color = c.on), cursorBrush = SolidColor(c.on),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { commit() }),
                    modifier = Modifier.weight(1f).onFocusChanged { focused = it.isFocused },
                    decorationBox = { inner -> Box(contentAlignment = Alignment.CenterStart) { if (query.isEmpty()) Txt("Songs, albums, artists", Type.body, color = c.onSecondary); inner() } },
                )
                if (query.isNotEmpty()) Box(Modifier.size(Rows.target).press("Clear search", shape = Radius.Small) { query = "" }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Close, c.onSecondary, 16.dp)
                }
            }
        }
        val r = SearchState.results
        LazyColumn(
            state = state, modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(bottom = Dock.bottomPadding(Playback.current != null)),
        ) {
            if (query.isBlank()) recents { query = it; Settings.addRecentSearch(it) }
            else {
                // the same segmented tabs as Library's
                item("kinds", "kinds") {
                    Segments(KINDS.map { it.second }, KINDS.indexOfFirst { it.first == kind }.coerceAtLeast(0), { kind = KINDS[it].first }, Modifier.padding(vertical = Space.m))
                }
                val e = error
                when {
                    e != null && r == null -> item("err", "err") { Failed(e) { error = null; attempt++ } }
                    r == null -> items(8, key = { "s$it" }, contentType = { "skeleton" }) { WaveRow(it) }
                    else -> results(r, fx, ::commit, { exact = true }) { kind = it }
                }
            }
        }
    }
}

/** A filter: its own request. All: the unfiltered request (only for YouTube's top result) plus every filter's, at once. */
private suspend fun search(q: String, kind: String, exact: Boolean): Results = withContext(Dispatchers.IO) {
    if (kind != "all") return@withContext Results(q, kind, exact, YouTube.searchKind(q, kind, exact))
    val top = async { YouTube.searchTop(q, exact) }
    val parts = KINDS.drop(1).map { (k, _) -> k to async { runCatching { YouTube.searchKind(q, k, exact) }.getOrNull() } }
    val (best, fixed) = top.await()
    Results(q, kind, exact, top = best, corrected = fixed, parts = parts.mapNotNull { (k, d) -> d.await()?.let { k to it } }.toMap())
}

private fun androidx.compose.foundation.lazy.LazyListScope.recents(pick: (String) -> Unit) {
    val recent = Settings.recentSearches.lines().filter { it.isNotBlank() }.take(6)
    val played = Settings.picks()
    if (recent.isEmpty() && played.isEmpty()) {
        item("hint", "hint") { EmptyState(Icons.Search, "Find any song", "Search YouTube Music — songs, albums, artists and playlists.") }
        return
    }
    if (recent.isNotEmpty()) {
        item("rh", "header") { RecentHeader("Recent searches") { Settings.recentSearches = "" } }
        items(recent, key = { "r:$it" }, contentType = { "recent" }) { q ->
            Row(
                Modifier.animateItem().fillMaxWidth().height(Rows.one).press(q, scale = 0.985f) { pick(q) }.padding(start = Space.l, end = Space.xs),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.m),
            ) {
                Icon(Icons.Search, WT.c.onSecondary, 18.dp)
                Txt(q, Type.row, Modifier.weight(1f))
                IconBtn(Icons.Close, "Remove $q", tint = WT.c.onSecondary, size = 14.dp) { Settings.removeRecentSearch(q) }
            }
        }
    }
    if (played.isNotEmpty()) {
        item("ph", "header") { RecentHeader("From your searches") { Settings.searchPicks = "" } }
        items(played, key = { "p:" + recentKey(it) }, contentType = { it.javaClass.simpleName }) { x ->
            Box(Modifier.animateItem()) {
                when (x) {
                    is Track -> TrackRow(x) { Settings.addPick(x); Playback.startRadio(x) }
                    is Video -> VideoRow(x.track) { Settings.addPick(x); Playback.startRadio(x.track) }
                    is Card -> CardRow(x) { Settings.addPick(x); Nav.open(Route.Collection(x)) }
                }
            }
        }
    }
}

@Composable
private fun RecentHeader(title: String, clear: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = Space.l, end = Space.s, top = Space.xl), verticalAlignment = Alignment.CenterVertically) {
        Txt(title, Type.title, Modifier.weight(1f))
        Box(Modifier.height(Rows.target).padding(horizontal = Space.s).press("Clear ${title.lowercase()}", onClick = clear), contentAlignment = Alignment.Center) {
            Txt("Clear", Type.body, color = WT.c.onSecondary)
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.results(r: Results, fx: Landing, commit: () -> Unit, exact: () -> Unit, more: (String) -> Unit) {
    val all = r.kind == "all"
    // every item knows its place down the list, for the staggered way in ([Landing])
    var n = 0
    fun one(key: String, type: String, content: @Composable () -> Unit) { val i = n++; item(key, type) { Box(Modifier.landing(fx, i)) { content() } } }
    fun <T> many(list: List<T>, key: (T) -> String, type: String, cover: DpSize, content: @Composable (T) -> Unit) {
        val b = n; n += list.size
        itemsIndexed(list, key = { _, x -> key(x) }, contentType = { _, _ -> type }) { k, x -> Box(Modifier.landing(fx, b + k, cover)) { content(x) } }
    }
    // All shows the start of each filter's own results, so a group and its tab always agree
    fun part(kind: String) = if (all) r.parts[kind] else r.items.takeIf { r.kind == kind }
    val songs = part("songs")?.tracks.orEmpty()
    val albums = part("albums")?.cards.orEmpty()
    val artists = part("artists")?.cards.orEmpty()
    val playlists = part("playlists")?.cards.orEmpty()
    val videos = part("videos")?.tracks.orEmpty()
    val fixed = r.corrected
    if (fixed != null) one("fixed", "fixed") {
        Column(Modifier.fillMaxWidth().padding(start = Space.l, end = Space.l, bottom = Space.s)) {
            Txt("Showing results for “$fixed”", Type.sub, color = WT.c.onSecondary)
            Box(Modifier.height(Rows.target).press("Search instead for ${r.query}", onClick = exact), contentAlignment = Alignment.CenterStart) {
                Txt("Search instead for “${r.query}”", Type.sub.copy(fontWeight = FontWeight.SemiBold))
            }
        }
    }
    // what's played or opened here is kept for the empty Search page ("From your searches")
    val open = { card: Card -> commit(); Settings.addPick(card); Nav.open(Route.Collection(card)) }
    val play = { t: Track, video: Boolean -> commit(); Settings.addPick(if (video) Video(t) else t); Playback.startRadio(t) }
    val top = r.top
    if (top == null && listOf(songs, albums, artists, playlists, videos).all { it.isEmpty() }) {
        one("none", "none") { EmptyState(Icons.Search, "No results", "Nothing found for “${r.query}”. Check the spelling or try other words.") }
        return
    }
    if (top != null) {
        one("toph", "header") { Txt("Top result", Type.title, Modifier.padding(start = Space.l, top = Space.s, bottom = Space.m)) }
        one("top", "top") {
            if (top is Track) TopResult(top.title, listOf(top.artist, top.views).filter { it.isNotEmpty() }.joinToString(" · "), top.art, round = false, playable = true) { play(top, top.views.isNotEmpty()) } // a video's line counts views, a song's plays
            else if (top is Card) TopResult(top.title, top.subtitle, top.art, top.subtitle.startsWith("Artist") || top.browseId.startsWith("UC"), playable = false) { open(top) }
        }
    }
    // All: each group under a header that opens its filter, in its own look; a filter is a plain list of everything
    fun <T> group(title: String, kind: String, list: List<T>, cap: Int = Int.MAX_VALUE): List<T> {
        if (all && list.isNotEmpty()) one("h:$kind", "header") { SectionHeader(title, onMore = { more(kind) }) }
        return if (all) list.take(cap) else list
    }

    many(group("Songs", "songs", songs, ALL_CAP), { "songs:" + it.id }, "track", DpSize(48.dp, 48.dp)) { TrackRow(it) { play(it, false) } }

    val shownAlbums = group("Albums", "albums", albums, ALL_CAP)
    if (!all) many(shownAlbums, { "albums:" + it.browseId }, "meta", DpSize(56.dp, 56.dp)) { MetaRow(it) { open(it) } }
    else if (shownAlbums.isNotEmpty()) one("albums", "albumrow") {
        LazyRow(contentPadding = PaddingValues(horizontal = Space.l), horizontalArrangement = Arrangement.spacedBy(Space.m)) {
            items(shownAlbums, key = { it.browseId }, contentType = { "tile" }) { card -> Tile(card, size = 116.dp) { open(card) } }
        }
    }

    val shownArtists = group("Artists", "artists", artists, ALL_CAP)
    if (!all) many(shownArtists, { "artists:" + it.browseId }, "card", DpSize(56.dp, 56.dp)) { CardRow(it) { open(it) } }
    else if (shownArtists.isNotEmpty()) one("artists", "portraits") { Portraits(shownArtists, open) { more("artists") } }

    val shownPlaylists = group("Playlists", "playlists", playlists, ALL_CAP)
    if (!all) many(shownPlaylists, { "playlists:" + it.browseId }, "meta", DpSize(56.dp, 56.dp)) { MetaRow(it) { open(it) } }
    else if (shownPlaylists.isNotEmpty()) one("playlists", "tilerow") {
        LazyRow(contentPadding = PaddingValues(horizontal = Space.l), horizontalArrangement = Arrangement.spacedBy(Space.m)) {
            items(shownPlaylists, key = { it.browseId }, contentType = { "tile" }) { card -> Tile(card.copy(subtitle = ""), size = 140.dp) { open(card) } }
        }
    }

    many(group("Videos", "videos", videos, ALL_CAP), { "videos:" + it.id }, "video", DpSize(120.dp, 68.dp)) { VideoRow(it) { play(it, true) } }
}

/**
 * Search's motion (option A, Wave). While a search runs, the rows on screen settle back 6 dp and dim to 45% ([dim]);
 * the new results rise 8 dp in, 35 ms apart, their covers growing from 0.9 ([rise]). Layer and draw only: the layout
 * never moves.
 */
private class Landing(private val scope: CoroutineScope) {
    var dim by mutableFloatStateOf(0f); private set
    private var age by mutableFloatStateOf(END) // ms since the current results landed; END: all in
    private var dimming: Job? = null
    private var ticking: Job? = null

    private fun dimTo(to: Float, ms: Int) { dimming?.cancel(); dimming = scope.launch { animate(dim, to, animationSpec = tween(ms, easing = Motion.Standard)) { v, _ -> dim = v } } }
    fun searching() = dimTo(1f, Motion.PUSH)
    fun settle() = dimTo(0f, Motion.SMALL)

    /** New results are in: set at once (the same frame they show), then the rows' clock runs. */
    fun landed() {
        dimming?.cancel(); dim = 0f; age = 0f
        ticking?.cancel()
        ticking = scope.launch { val t0 = withFrameMillis { it }; while (age < END) withFrameMillis { age = (it - t0).toFloat() } }
    }

    /** Item [i]'s way in, 0 → 1 (items past the first screenful come in with the last of it). */
    fun rise(i: Int) = Motion.Standard.transform(((age - STAGGER * i.coerceAtMost(LAST)) / RISE).coerceIn(0f, 1f))

    companion object { const val RISE = 300f; const val STAGGER = 35f; const val LAST = 14; const val END = RISE + STAGGER * LAST }
}

/** An item's [Landing]; [cover]: its cover's size, 16 dp in from the start and centred, which also grows in (0.9 → 1). */
private fun Modifier.landing(fx: Landing, i: Int, cover: DpSize? = null): Modifier = graphicsLayer {
    val q = fx.rise(i); val d = fx.dim
    translationY = 8.dp.toPx() * (1f - q) + 6.dp.toPx() * d
    alpha = q * (1f - 0.55f * d)
}.then(if (cover == null) Modifier else Modifier.drawWithContent {
    val s = 0.9f + 0.1f * fx.rise(i)
    if (s >= 1f) { drawContent(); return@drawWithContent }
    // the row as is around the cover, the cover's square scaled about its centre (rows have no background of their own)
    val l = Space.l.toPx(); val w = cover.width.toPx(); val h = cover.height.toPx(); val t = (size.height - h) / 2
    clipRect(right = l) { this@drawWithContent.drawContent() }
    clipRect(left = l + w) { this@drawWithContent.drawContent() }
    scale(s, Offset(l + w / 2, t + h / 2)) { clipRect(l, t, l + w, t + h) { this@drawWithContent.drawContent() } }
})

/** A placeholder at a song row's final size, breathing in the hue 6% → 14%, a wave running down the list (120 ms a row). */
@Composable
private fun WaveRow(i: Int) {
    val hue = LocalAccent.current.takeOrElse { WT.c.on }
    val p = androidx.compose.animation.core.rememberInfiniteTransition(label = "wave").animateFloat(
        0f, 1f, infiniteRepeatable(tween(1100, easing = LinearEasing), initialStartOffset = StartOffset(1100 - i * 120 % 1100, StartOffsetType.FastForward)), label = "p",
    )
    fun Modifier.breathe(r: Dp) = drawBehind { drawOutline(Radius.shape(r).createOutline(size, layoutDirection, this), hue.copy(alpha = 0.06f + 0.08f * (0.5f - 0.5f * cos(2f * PI.toFloat() * p.value)))) }
    Row(Modifier.fillMaxWidth().height(Rows.two).padding(horizontal = Space.l), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(48.dp).breathe(Radius.small))
        Spacer(Modifier.width(Space.m))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.s)) {
            Box(Modifier.fillMaxWidth(0.6f).height(13.dp).breathe(Radius.small))
            Box(Modifier.fillMaxWidth(0.4f).height(11.dp).breathe(Radius.small))
        }
    }
}

/**
 * Artists as round portraits scrolling sideways, ending in a small "See all" circle. Dragging on past the end grows
 * the circle and, far enough, opens the Artists filter ([seeAll]); tapping the circle does the same.
 */
@Composable
private fun Portraits(cards: List<Card>, open: (Card) -> Unit, seeAll: () -> Unit) {
    val reach = with(androidx.compose.ui.platform.LocalDensity.current) { 72.dp.toPx() }
    val pull = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val pullEnd = remember {
        object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
            override fun onPostScroll(consumed: androidx.compose.ui.geometry.Offset, available: androidx.compose.ui.geometry.Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): androidx.compose.ui.geometry.Offset {
                // what the row couldn't scroll past its end, while the finger is down
                if (source == androidx.compose.ui.input.nestedscroll.NestedScrollSource.UserInput && available.x < 0) {
                    pull.floatValue -= available.x
                    if (pull.floatValue >= reach) { pull.floatValue = 0f; seeAll() }
                } else if (consumed.x != 0f) pull.floatValue = 0f
                return androidx.compose.ui.geometry.Offset.Zero
            }
            override suspend fun onPreFling(available: androidx.compose.ui.unit.Velocity): androidx.compose.ui.unit.Velocity { pull.floatValue = 0f; return androidx.compose.ui.unit.Velocity.Zero }
        }
    }
    LazyRow(
        Modifier.nestedScroll(pullEnd),
        contentPadding = PaddingValues(horizontal = Space.l), horizontalArrangement = Arrangement.spacedBy(Space.m),
    ) {
        items(cards, key = { it.browseId }, contentType = { "artist" }) { a ->
            Column(Modifier.width(88.dp).press(a.title) { open(a) }, horizontalAlignment = Alignment.CenterHorizontally) {
                Cover(a.art, 88.dp, 44.dp)
                Spacer(Modifier.height(Space.s))
                Txt(a.title, Type.row.copy(textAlign = TextAlign.Center), Modifier.fillMaxWidth())
            }
        }
        item("all", "seeall") {
            Column(Modifier.width(88.dp).press("See all artists", onClick = seeAll), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(88.dp), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier.size(48.dp).graphicsLayer { val s = 1f + 0.35f * (pull.floatValue / reach).coerceIn(0f, 1f); scaleX = s; scaleY = s }
                            .background(WT.c.chip, Radius.Control),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Chevron, WT.c.on, 18.dp) }
                }
                Spacer(Modifier.height(Space.s))
                Txt("See all", Type.row.copy(textAlign = TextAlign.Center), Modifier.fillMaxWidth(), color = WT.c.onSecondary)
            }
        }
    }
}

/**
 * An album or playlist in its filter's list: cover, title, and one short line: who, year and song count, without
 * the "Album" / "Playlist" label the tab already gives. Albums' search results carry no song count, so once the row
 * is on screen it comes from the page's header ([YouTube.totals], one request, kept for the session).
 */
@Composable
private fun MetaRow(card: Card, onClick: () -> Unit) {
    val segs = card.subtitle.split(" • ").filter { it !in LABELS && !it.endsWith(" views") }
    val given = segs.firstOrNull { it.matches(SONGS) }
    var count by remember(card.browseId) { mutableStateOf(given ?: SearchState.totals[card.browseId]) }
    LaunchedEffect(card.browseId) {
        if (count != null) return@LaunchedEffect
        runCatching { withContext(Dispatchers.IO) { YouTube.totals(card) } }.getOrNull()
            ?.split(" · ")?.firstOrNull { it.matches(SONGS) }?.let { SearchState.totals[card.browseId] = it; count = it }
    }
    Row(
        Modifier.fillMaxWidth().height(Rows.two).press(card.title, scale = 0.985f, onClick = onClick).padding(horizontal = Space.l),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.m),
    ) {
        Cover(card.art, 56.dp, Radius.small)
        Column(Modifier.weight(1f)) {
            Txt(card.title, Type.row)
            Txt((segs.filter { it != given } + listOfNotNull(count)).joinToString(" · "), Type.sub, color = WT.c.onSecondary)
        }
    }
}

private val LABELS = setOf("Album", "Playlist")
private val SONGS = Regex("[\\d,.]+[KM]?\\+? songs?", RegexOption.IGNORE_CASE)

/** A video as a row: its 16:9 frame with the length on its corner, then title and "channel · views" (search gives no like counts). */
@Composable
private fun VideoRow(t: Track, onClick: () -> Unit) {
    Row(
        // taller than [Rows.two]: the 16:9 frame is 68 dp high
        Modifier.fillMaxWidth().height(80.dp).press(t.title, onLongClick = { TrackMenu.show(t) }, scale = 0.985f, onClick = onClick).padding(horizontal = Space.l),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.m),
    ) {
        Box(contentAlignment = Alignment.BottomEnd) {
            AsyncImage(t.art, null, Modifier.size(120.dp, 68.dp).clip(Radius.Container).background(WT.c.surface), contentScale = ContentScale.Crop)
            if (t.durationMs > 0) Txt(
                fmt(t.durationMs), Type.caption, Modifier.padding(Space.xs).background(androidx.compose.ui.graphics.Color(0xB3000000), Radius.Small).padding(horizontal = Space.xs),
                color = androidx.compose.ui.graphics.Color.White,
            )
        }
        Column(Modifier.weight(1f)) {
            Txt(t.title, Type.row)
            Txt(listOf(t.artist, t.views).filter { it.isNotEmpty() }.joinToString(" · "), Type.sub, color = WT.c.onSecondary)
        }
    }
}

private const val ALL_CAP = 7 // items per group in All; the group's header (and its tab) has the rest

@Composable
private fun TopResult(title: String, subtitle: String, art: String?, round: Boolean, playable: Boolean, onClick: () -> Unit) {
    val c = WT.c
    Row(
        Modifier.padding(horizontal = Space.l).fillMaxWidth().glass(Radius.Container).press(title, scale = 0.98f, shape = Radius.Container, onClick = onClick).padding(Space.m),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.m),
    ) {
        Cover(art, 72.dp, if (round) 36.dp else Radius.inner(Radius.container, Space.m))
        Column(Modifier.weight(1f)) {
            Txt(title, Type.headline.copy(fontWeight = FontWeight.Bold))
            Spacer(Modifier.height(Space.xs))
            Txt(subtitle, Type.sub, color = c.onSecondary)
        }
        Box(Modifier.size(44.dp).background(c.primary, Radius.Control), contentAlignment = Alignment.Center) { Icon(if (playable) Icons.Play else Icons.Chevron, c.onPrimary, 18.dp) }
    }
}
