package com.wetune.ui2

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import com.wetune.Downloads
import com.wetune.Library
import com.wetune.Playback
import com.wetune.Settings
import com.wetune.sources.Card
import com.wetune.sources.Track
import com.wetune.ui.HomeFeed
import com.wetune.ui.Look
import com.wetune.ui2.kit.*
import com.wetune.youtube.InnerTube
import com.wetune.youtube.Section
import com.wetune.youtube.Sync
import com.wetune.youtube.YouTube
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

/*
 * Phase 6a (Browse board): Home. The hero is the player (nothing playing: continue where you left off); then the feed
 * by intent, Continue → For you → Discover → Yours (kept low), each shelf in the one shape its content takes; the mood
 * chips sit right after the song mixes. Offline: the offline card in the hero slot and Downloads first.
 */

/** Home's shelves in order of intent, each in its shape. Pure, so it's tested. */
object HomePlan {
    enum class Intent { Continue, ForYou, Discover, Yours }
    enum class Shape { SpeedDial, Mixes, Songs, Videos, Artists, Tiles }
    data class Block(val intent: Intent, val shape: Shape, val title: String, val line: String, val section: Section)

    private val FOR_YOU = Regex("quick picks|mixed for you|my mix|supermix|song mix|for you|recommended|made for", RegexOption.IGNORE_CASE)
    private val YOURS = Regex("listen again|from your library|forgotten|your artists|played before", RegexOption.IGNORE_CASE)
    // the board's names where ours differ
    private val BOARD = mapOf("Your mixes" to "Made for you", "Videos to watch" to "Music videos", "Just out" to "New for you")

    fun intentOf(title: String): Intent = when { YOURS.containsMatchIn(title) -> Intent.Yours; FOR_YOU.containsMatchIn(title) -> Intent.ForYou; else -> Intent.Discover }

    fun shapeOf(s: Section): Shape = when (com.wetune.ui.lookFor(s, artists = s.tracks.isEmpty() && s.cards.isNotEmpty() && s.cards.all(Kinds::artist))) {
        Look.QuickPicks -> Shape.Songs
        Look.VideoCarousel -> Shape.Videos
        Look.ArtistCircles -> Shape.Artists
        Look.AlbumCarousel -> if (s.cards.isNotEmpty() && s.cards.count(Kinds::mix) * 2 >= s.cards.size) Shape.Mixes else Shape.Tiles
    }

    /**
     * [feed] in YouTube's order; [dial]: what Continue shows (Speed dial, else your top picks); [yours]: your library's
     * artists; [trending]: the country's chart songs. Each song, album or artist shows once, the first place it can.
     */
    fun of(feed: List<Section>, dial: Section?, yours: List<Card>, trending: Section?): List<Block> {
        val seen = HashSet<String>()
        val out = mutableListOf<Block>()
        dial?.let { out += Block(Intent.Continue, Shape.SpeedDial, "Continue", "", com.wetune.ui.dedupe(it, seen, min = 0)) }
        // the shelf Continue is made from, found as [dialSource]'s caller does: [dial] is a topped-up copy of it when it's short
        val used = dial?.let { d -> com.wetune.ui.speedDialOf(feed)?.takeIf { it.title == d.title } }
        val rest = feed.filter { (it.tracks.isNotEmpty() || it.cards.isNotEmpty()) && it !== used } +
            listOfNotNull(trending, if (yours.isNotEmpty()) Section("Your artists", emptyList(), yours) else null)
        rest.map { s ->
            val (name, line) = com.wetune.ui.shelfName(s.title, s.strap, s.title.ifBlank { "For you" })
            val title = BOARD[name] ?: name
            Block(intentOf(s.title), shapeOf(s), title, strap(strap(line, name), title), s) // YouTube's own name over our rename says nothing new either
        }.sortedBy { it.intent.ordinal } // stable: the feed's order within each intent
            .forEach { b -> out += b.copy(section = com.wetune.ui.dedupe(b.section, seen)) }
        return out.filter { it.section.tracks.isNotEmpty() || it.section.cards.isNotEmpty() }
    }

    /** The small line above a heading, only when it says something the heading doesn't ("Song mixes" over "Song mixes" is dropped). */
    fun strap(line: String, title: String): String = line.takeUnless { it.trim().equals(title.trim(), ignoreCase = true) }.orEmpty()

    /** Where Moods and genres go among the blocks (2026-12-28, the user): right after Song mixes, else after Made for you, else [MOODS_AT]. */
    fun moodsAt(plan: List<Block>): Int = MIXES.map { r -> plan.indexOfFirst { r.containsMatchIn(it.section.title) } }.firstOrNull { it >= 0 }?.plus(1) ?: minOf(MOODS_AT, plan.size)

    /**
     * What Home may show of [plan] now: all of it once Song mixes is in or no more shelves will come ([done]); until then only
     * what stays above both, so neither Song mixes nor Moods and genres ever pushes away what's on screen.
     */
    fun settled(plan: List<Block>, done: Boolean): List<Block> = if (placed(plan, done)) plan else plan.take(moodsAt(plan)).takeWhile { it.intent <= Intent.ForYou }

    /** Song mixes is in, or won't come any more. */
    fun placed(plan: List<Block>, done: Boolean): Boolean = done || plan.any { MIXES[0].containsMatchIn(it.section.title) }

    /** Each block's key in the list: its title, counted when it repeats; never its place, which changes as shelves come in above it. */
    fun keys(plan: List<Block>): List<String> = plan.mapIndexed { i, b -> "b${plan.take(i).count { it.title == b.title }}:${b.title}" }

    /** "Continue where you left off" only when the app opened on a paused song and nothing has played since (2026-12-11, the user). */
    fun showsContinue(hasSong: Boolean, restored: Boolean): Boolean = hasSong && restored
    private val MIXES = listOf("song mix", "mixed for you|my mix|supermix").map { Regex(it, RegexOption.IGNORE_CASE) }
    private const val MOODS_AT = 2 // no mixes: after Continue and the first shelf

    /** What a Speed dial cell holds, in YouTube's order; never [hide], the song the Continue strip above already offers. */
    fun dial(s: Section, hide: String? = null): List<Any> = s.ordered.ifEmpty { s.tracks + s.cards }.let { all -> if (hide == null) all else all.filter { (it as? Track)?.id != hide } }

    /**
     * One Continue area, one heading (2026-12-24, the user: "Continue" twice in a row): with the strip showing, "Continue" heads
     * the strip and the grid right under it ([i] 0, always the dial when there is one) goes without its own. Pure, so it's tested.
     */
    fun dialHeading(i: Int, strip: Boolean): Boolean = !(strip && i == 0)

    /**
     * What Continue's grid is made from: the feed's Speed dial; your top picks ([mine]) only once the feed is in ([feedIn])
     * and has none. Never top picks first and the Speed dial swapped in when the feed lands (2026-12-24, the user: on
     * refresh it showed 6 and at once just 3). A short Speed dial is topped up from your top picks to the grid's count plus
     * one (the strip may take its song), so it never sits at 3 ("sometimes it shows only 3 items"). Pure, so it's tested.
     */
    fun dialSource(speedDial: Section?, mine: List<Track>, feedIn: Boolean): Section? {
        val base = speedDial ?: return if (feedIn && mine.size >= 4) Section("Continue", mine, emptyList()) else null
        val have = base.ordered.ifEmpty { base.tracks + base.cards }
        if (have.size > DIAL_CELLS) return base
        val ids = have.mapNotNull { (it as? Track)?.id }.toSet()
        val more = mine.filter { it.id !in ids }.take(DIAL_CELLS + 1 - have.size)
        return if (more.isEmpty()) base else base.copy(tracks = base.tracks + more, ordered = have + more)
    }

    /** The loading grid's rows for [cells] (the count shown last time): it reserves exactly the real grid's room. */
    fun dialRows(cells: Int): Int = (cells.coerceIn(0, DIAL_CELLS) + 1) / 2

    /**
     * A song shelf's columns (2026-12-24, the user: every song shows on Home, never a playlist page): the songs' indices
     * [SONG_ROWS] to a column, as Quick picks. One column is a plain list; more scroll sideways.
     */
    fun songColumns(n: Int): List<List<Int>> = (0 until n).chunked(SONG_ROWS)
    const val SONG_ROWS = 4
}

@Composable
fun HomePage(list: LazyListState, pad: PaddingValues, onOpen: (Card, Origin?) -> Unit, onPush: (Route2) -> Unit, onFind: () -> Unit = {}) {
    LaunchedEffect(InnerTube.sapisid(Settings.cookie)) { HomeFeed.load() }
    val online = rememberOnline()
    LaunchedEffect(online) { if (online && HomeFeed.sections.isEmpty()) HomeFeed.retry() }
    val open = opener(onOpen)
    val sections = HomeFeed.sections
    val history = HomeFeed.history
    val feedIn = sections.isNotEmpty() || !online || HomeFeed.error != null // offline or failed: your top picks are all there'll be
    // by the deal (seed), not each play: a tap must not re-rank the page while it's looked at
    val done = HomeFeed.done || !online || HomeFeed.error != null
    val plan = remember(sections, HomeFeed.seed, Sync.artists, HomeFeed.trending, feedIn, done) {
        val quick = sections.firstOrNull { it.tracks.isNotEmpty() && it.title.contains("quick picks", true) }
        val mine = com.wetune.PlayStats.topPicks(history, quick?.tracks.orEmpty())
        val dial = HomePlan.dialSource(com.wetune.ui.speedDialOf(sections), mine, feedIn)
        val yours = com.wetune.ui.rankArtists(Sync.artists, history + Settings.recents().filterIsInstance<Track>()).take(20)
        val trending = HomeFeed.trending.takeIf { it.isNotEmpty() }?.let {
            Section("Trending in " + java.util.Locale("", InnerTube.country).getDisplayCountry(java.util.Locale.ENGLISH).ifEmpty { "your country" }, it, emptyList())
        }
        HomePlan.settled(HomePlan.of(sections, dial, yours, trending), done)
    }
    val chips = HomeFeed.chips
    val strip = online && HomePlan.showsContinue(Playback.current != null, Playback.restored)
    val dial = plan.firstOrNull()?.takeIf { it.shape == HomePlan.Shape.SpeedDial }
    val dialCells = dial?.let { minOf(DIAL_CELLS, HomePlan.dial(it.section, if (strip) Playback.current?.id else null).size) }
    LaunchedEffect(dialCells) { dialCells?.let(HomeFeed::shownDial) } // the next launch's loading grid reserves this many
    PullRefresh2(HomeFeed.refreshing, { HomeFeed.refresh(); com.wetune.ui2.moments.Moments.redeal() }, below = pad.calculateTopPadding() + HomeShrink.HEAD) {
        LazyColumn(Modifier.fillMaxSize(), list, pad) {
            item("head") { Spacer(Modifier.height(HomeShrink.HEAD)) } // the greeting's place (below)
            // the hero is Moments (2026-12-11, the user chose M2); "Continue where you left off" a small strip under it.
            // Not keyed "hero": that key hides the mini player (Shell), which stays now
            if (online) item("moments") { com.wetune.ui2.moments.MomentsHome(onFind) }
            if (strip) item("continue") {
                val more = dial?.takeIf { HomePlan.dial(it.section, Playback.current?.id).size > DIAL_CELLS } // the grid's "›", now on the area's heading
                Continue(more?.let { b -> { onPush(Route2.Shelf(b.title, b.section.tracks, b.section.cards)) } })
            }
            if (!online) item("offline") { Note("You’re offline", "Downloads still play. Home needs a connection.", Modifier.padding(top = Space2.s), action = "Try again") { HomeFeed.retry() } }
            if (!online) offlineDownloads(onPush)
            when {
                plan.isEmpty() && HomeFeed.error != null && online -> item("err") { Note("Home didn’t load", HomeFeed.error.orEmpty(), action = "Try again") { HomeFeed.retry() } }
                plan.isEmpty() && online -> item("skeleton") { HomeSkeleton(skeletonOut(), heading = !strip) }
            }
            val held = !HomePlan.placed(plan, done)
            val moodsAt = if (held) -1 else HomePlan.moodsAt(plan)
            val keys = HomePlan.keys(plan)
            plan.forEachIndexed { i, b ->
                if (i == moodsAt && chips.isNotEmpty()) item("moods") { MoodChips(chips, onPush) }
                item(keys[i], contentType = b.shape) { Box(skeletonIn()) { HomeBlock(b, open, onPush, dim = !online, under = if (!HomePlan.dialHeading(i, strip && dial != null)) Playback.current?.id else null) } } // a shelf leaving re-used by the next of its shape
            }
            if (moodsAt == plan.size && moodsAt > 0 && chips.isNotEmpty()) item("moods") { MoodChips(chips, onPush) }
            if (held && plan.isNotEmpty()) item("more") { ShelfSkeleton(skeletonOut()) } // the rest waits for Song mixes
        }
    }
    // the greeting, between the floating logo and avatar (HomeChrome, in the shell). It lies over the list, not in it, and follows
    // only its scroll: a pull to refresh or the stretch at the top leaves it where it is (2026-12-17, the user)
    Row(
        Modifier.semantics { isTraversalGroup = true; traversalIndex = -1f } // TalkBack reads it before the list, as when it was in it
            .graphicsLayer { alpha = if (list.firstVisibleItemIndex == 0) 1f else 0f; translationY = -list.firstVisibleItemScrollOffset.toFloat() }
            .padding(top = pad.calculateTopPadding() + Space2.s).fillMaxWidth().height(Space2.touch).padding(horizontal = Space2.gutter + Space2.touch + Space2.m),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) { HomeGreeting(Modifier.weight(1f)) }
}

/** Just opened, the song to continue from where it stopped: a small strip under Moments, in the neutral frost. */
@Composable
private fun Continue(onAll: (() -> Unit)?) {
    val openRoom = LocalOpenRoom.current
    val t = Playback.current ?: return
    val accent = rememberAccent(t.art) ?: T2.c.text
    val at = Playback.clock.at(System.nanoTime() / 1_000_000) // paused: the spot it stopped at
    CompositionLocalProvider(LocalFrostTint provides { null }) {
        Column(Modifier.padding(top = Space2.l)) {
            SectionHeader("Continue", onAction = onAll) // the area's one heading; the grid below goes without (HomePlan.dialHeading)
            ContinueStrip(t, if (Playback.restored) null else Playback.wanted, accent, at = at, length = com.wetune.shownLength(Playback.knownDuration, t.durationMs), onPlay = { Playback.toggle() }, onOpen = openRoom)
        }
    }
}

/** Offline: what's downloaded leads; songs that aren't stay dimmed below. */
private fun LazyListScope.offlineDownloads(onPush: (Route2) -> Unit) {
    item("dl") {
        val dl = Library.downloads
        Column(Modifier.padding(top = Space2.l)) {
            SectionHeader("Downloads", onAction = { onPush(Route2.Group("downloads", "Downloads")) })
            if (dl.isEmpty()) CaptionLine("Nothing downloaded yet.", start = Space2.gutter)
            dl.take(5).forEachIndexed { i, t -> SongRow(t) { Playback.play(dl, i, "Playlist" to "Downloads") } }
            CaptionLine("Not downloaded songs stay dimmed until you’re back online.", Modifier.padding(top = Space2.s), start = Space2.gutter)
        }
    }
}

@Composable
private fun HomeSkeleton(modifier: Modifier, heading: Boolean) = Column(modifier.padding(top = if (heading) Space2.l else Space2.m)) { // Speed dial, then the mixes: the places HomeBlock gives them
    if (heading) SkeletonHeader() // under the Continue strip the grid has none
    Column(Modifier.padding(horizontal = Space2.gutter), verticalArrangement = Arrangement.spacedBy(Space2.m)) {
        repeat(HomePlan.dialRows(HomeFeed.dialCells)) { Row(horizontalArrangement = Arrangement.spacedBy(Space2.m)) { repeat(2) { SkeletonCell(Modifier.weight(1f)) } } }
    }
    Column(Modifier.padding(top = Space2.l)) { SkeletonHeader(); repeat(HomePlan.SONG_ROWS) { SkeletonRow(Modifier.width(androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp - SONG_PEEK)) } } // Quick picks' column
    ShelfSkeleton(tile = { SkeletonMix() })
}

@Composable
private fun ShelfSkeleton(modifier: Modifier = Modifier, tile: @Composable () -> Unit = { SkeletonTile(ArtDims.SHELF) }) = Column(modifier.padding(top = Space2.l)) {
    SkeletonHeader()
    Row(Modifier.padding(start = Space2.gutter).wrapContentWidth(androidx.compose.ui.Alignment.Start, unbounded = true), horizontalArrangement = Arrangement.spacedBy(Space2.m)) { repeat(4) { tile() } }
}

/*
 * Moods and genres, right after Song mixes on Home (2026-12-28, the user): the ones you played songs from lately come first (2026-12-28, the user;
 * [com.wetune.GenreLog]). One big card for the first of them, else for the mood that suits the time of day, with its
 * name, the artists it plays and a fan of its covers; then a sideways row of tiles for the others. Each sits on its own
 * gradient ([MoodPalette]: fixed per mood, never the playing cover's tint, never changing as feeds arrive). Each opens its page.
 */
@Composable
private fun MoodChips(chips: List<YouTube.Chip>, onPush: (Route2) -> Unit) = CompositionLocalProvider(LocalFrostTint provides { null }) {
    val played = HomeFeed.genres
    val row = remember(chips, played) { com.wetune.GenreLog.row(played, chips) }
    val suggested = remember(chips, played) { played.firstOrNull() ?: com.wetune.ui.suggestMood(chips) }
    LaunchedEffect(suggested) { suggested?.let { HomeFeed.prefetch(it) } }
    // the other moods' feeds (their pictures and artists), one at a time, once Home has settled
    LaunchedEffect(chips) { kotlinx.coroutines.delay(1500); chips.forEach { HomeFeed.prefetch(it).join(); kotlinx.coroutines.delay(400) } }
    Column(Modifier.padding(top = Space2.l)) {
        SectionHeader("Moods and genres", action = null)
        suggested?.let { m -> MoodCard(m, played.isNotEmpty(), Modifier.padding(horizontal = Space2.gutter).fillMaxWidth()) { onPush(Route2.Mood(m)) } }
        key(played) { LazyRow(Modifier.padding(top = Space2.m), contentPadding = PaddingValues(horizontal = Space2.gutter), horizontalArrangement = Arrangement.spacedBy(Space2.s)) { // a new order starts at its first
            items(row.filter { it != suggested }, key = { it.params }) { m -> MoodTile(m, Modifier.width(MOOD_TILE_W)) { onPush(Route2.Mood(m)) } }
        } }
    }
}

/**
 * Each mood's gradient: one hue from its name (known moods a fitting one, others a stable hash), never two colours
 * (the user, 2026-12-11): a deep shade into a brighter one of the same hue, all dark enough for white ink. Pure, so it's tested.
 */
object MoodPalette {
    private val HUES = listOf(
        "chill" to 190f, "relax" to 175f, "sleep" to 235f, "focus" to 210f, "commute" to 28f, "energ" to 12f, "work" to 0f,
        "party" to 300f, "feel good" to 45f, "romanc" to 335f, "love" to 340f, "sad" to 222f, "gaming" to 268f, "pop" to 318f,
        "hip" to 255f, "rock" to 355f, "indie" to 150f, "devotional" to 38f, "dance" to 285f, "jazz" to 24f, "classical" to 50f,
        "folk" to 95f, "r&b" to 278f, "k-pop" to 325f, "edm" to 265f, "metal" to 5f, "country" to 32f, "latin" to 18f, "kids" to 55f,
        "bollywood" to 330f, "tamil" to 20f, "telugu" to 350f, "kannada" to 42f, "blues" to 225f,
    )

    fun hue(title: String): Float = HUES.firstOrNull { title.contains(it.first, ignoreCase = true) }?.second ?: Math.floorMod(title.lowercase().hashCode(), 360).toFloat()

    fun of(title: String): List<androidx.compose.ui.graphics.Color> = ofHue(hue(title))

    /**
     * The mood's page (2026-12-17, the user: a green card opened an orange page): its card's own deep end in the dark theme, the
     * same hue as a pastel in the light one. The one place a mood page's colour comes from.
     */
    fun page(title: String, dark: Boolean): androidx.compose.ui.graphics.Color = if (dark) of(title).first() else Accent2.page(hue(title), false)

    /** One hue's three stops. */
    private fun ofHue(h: Float): List<androidx.compose.ui.graphics.Color> = listOf(hsv(h, 0.72f, 0.24f), hsv(h, 0.64f, 0.34f), hsv(h, 0.54f, 0.44f))

    private fun hsv(h: Float, s: Float, v: Float) = androidx.compose.ui.graphics.Color.hsv(h % 360f, s, v)
}

private fun moodBrush(title: String) = androidx.compose.ui.graphics.Brush.horizontalGradient(MoodPalette.of(title)) // left → right, as the tiles

private const val DIAL_CELLS = 6
private val MOOD_CARD = 200.dp
private val MOOD_COVER = 72.dp
private val MOOD_TILE_W = 160.dp // the row's tiles: wide enough for a name beside the glyph
private val MOOD_CARD_GLYPH = 96.dp
private val MOOD_FAN = 56.dp // each cover's step: they overlap by 16
private val MoodInk = androidx.compose.ui.graphics.Color.White

/** [played]: it's here because you played songs from it, not for the time of day. */
@Composable
private fun MoodCard(m: YouTube.Chip, played: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val n = if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 400) 2 else 3
    val covers = HomeFeed.moodCovers(m, n)
    val sub = MoodInk.copy(alpha = 0.8f)
    val fanW = MOOD_COVER + MOOD_FAN * (n - 1)
    val shape = Shape2.rounded(Shape2.card(LocalScreenCorner.current))
    Box(modifier.height(MOOD_CARD).background(moodBrush(m.title), shape).clip(shape).press2("Open ${m.title}", onClick).padding(Space2.l)) {
        // the tiles' glyph, large and faded, top right (the covers fan out below it)
        Icon2(MoodGlyph.of(m.title), MoodInk.copy(alpha = MOOD_GLYPH_ALPHA), MOOD_CARD_GLYPH, Modifier.align(androidx.compose.ui.Alignment.TopEnd))
        Column(Modifier.align(androidx.compose.ui.Alignment.TopStart).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space2.xs)) {
            androidx.compose.foundation.text.BasicText(if (played) "Played lately" else "Right now · ${com.wetune.ui.dayPart()}", style = Type2.secondary.copy(color = sub))
            androidx.compose.foundation.text.BasicText(m.title, style = Type2.largeTitle.copy(color = MoodInk), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        val artists = HomeFeed.moodArtists(m)
        if (artists.isNotEmpty()) androidx.compose.foundation.text.BasicText(artists, Modifier.align(androidx.compose.ui.Alignment.BottomStart).padding(end = fanW + Space2.m), style = Type2.secondary.copy(color = sub), maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        Box(Modifier.align(androidx.compose.ui.Alignment.BottomEnd).width(fanW).height(MOOD_COVER)) {
            repeat(n) { i -> ArtImage(covers.getOrNull(i), Modifier.offset(x = MOOD_FAN * i).size(MOOD_COVER), Shape2.cover(MOOD_COVER), size = MOOD_COVER, note = false) }
        }
    }
}

/** One shelf of Home (or a mood page) in its shape. [dim]: offline, songs not downloaded fade back. */
@Composable
internal fun HomeBlock(b: HomePlan.Block, open: (Card, Float, Float) -> Unit, onPush: (Route2) -> Unit, dim: Boolean = false, under: String? = null) {
    val s = b.section
    val all = { onPush(Route2.Shelf(b.title, s.tracks, s.cards)) }
    val sheets = LocalSheets.current
    val openCard = LocalOpenCard.current
    // long-press a song tile: its song menu, as rows have
    fun menu(t: Track): () -> Unit = { sheets?.show { SongSheet(t, open = openCard) } }
    fun faded(t: Track) = if (dim && !Downloads.file(t).exists()) Modifier.graphicsLayer { alpha = Alpha2.DISABLED } else Modifier
    // [under]: the Speed dial right under the Continue strip (the strip's song): one area, the grid's 12 gap, no heading of its own
    Column(Modifier.padding(top = if (under != null) Space2.m else Space2.l)) {
        if (b.line.isNotBlank()) CaptionLine(b.line, start = Space2.gutter)
        when (b.shape) {
            // Continue keeps the neutral frost, never the playing cover's tint (2026-12-11, the user)
            HomePlan.Shape.SpeedDial -> CompositionLocalProvider(LocalFrostTint provides { null }) {
                val dial = remember(s, under) { HomePlan.dial(s, under) }
                val cells = dial.take(DIAL_CELLS)
                if (under == null) SectionHeader(b.title, onAction = all.takeIf { dial.size > cells.size }) // "›" only when there's more to see, as on every shelf
                Column(Modifier.padding(horizontal = Space2.gutter), verticalArrangement = Arrangement.spacedBy(Space2.m)) { // the one 12 gap
                    cells.chunked(2).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(Space2.m)) {
                            pair.forEach { x ->
                                val card = x as? Card
                                SpeedDialCell(artOf(x), titleOf(x), Modifier.weight(1f), sub = lineOf(x), playing = playingAccent((x as? Track)?.id), thread = card?.browseId, onLongClick = (x as? Track)?.let(::menu)) {
                                    when (x) { is Track -> Playback.playSong(x, com.wetune.PlayStats.resume(x)); is Card -> open.row(x) } // a song or episode: on from where it stopped
                                }
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
            HomePlan.Shape.Mixes -> {
                SectionHeader(b.title, onAction = all.takeIf { s.cards.size > 4 })
                LazyRow(contentPadding = PaddingValues(horizontal = Space2.gutter), horizontalArrangement = Arrangement.spacedBy(Space2.m)) {
                    items(s.cards, key = { it.browseId }) { x -> MixCard(x.art, x.title, Kinds.line(x.subtitle)) { open.tile(x, ArtDims.MIX_W) } }
                }
            }
            HomePlan.Shape.Songs -> {
                // every song here, no "›" page; Play on the right plays them all from the first (2026-12-24, the user)
                fun play(i: Int) = Playback.play(s.tracks, i, "Playlist" to b.title)
                SectionHeader(b.title, action = null, trailing = { TextButton2("Play", Modifier.offset(x = Space2.s).semantics { contentDescription = "Play ${b.title}" }, color = T2.c.text2, leading = Icons2.Play) { play(0) } }) // quiet text button, no fill: Home already has many Play circles (2026-12-24, the user)
                // a tapped song: Keep my queue on, it plays now and the queue stays; off, the shelf is the queue from it
                SongColumns(s.tracks, ::faded) { i -> if (Settings.keepQueue) Playback.playSong(s.tracks[i]) else play(i) }
            }
            HomePlan.Shape.Videos -> {
                SectionHeader(b.title, onAction = all.takeIf { s.tracks.size > 2 })
                LazyRow(contentPadding = PaddingValues(horizontal = Space2.gutter), horizontalArrangement = Arrangement.spacedBy(Space2.m)) {
                    items(s.tracks, key = { it.id }) { v ->
                        VideoTile(v.art, v.title, listOf(v.artist, if (v.durationMs > 0) clock(v.durationMs) else "").filter { it.isNotBlank() }.joinToString(" · "), faded(v), onLongClick = menu(v)) { Playback.playSong(v) }
                    }
                }
            }
            HomePlan.Shape.Artists -> {
                SectionHeader(b.title, action = null)
                CardShelf(s.cards, open)
            }
            HomePlan.Shape.Tiles -> {
                SectionHeader(b.title, onAction = all.takeIf { s.cards.size + s.tracks.size > 6 })
                if (s.cards.isNotEmpty()) CardShelf(s.cards, open)
                // a second row under the cards: the same 12 gap as between the tiles
                if (s.tracks.isNotEmpty()) LazyRow(Modifier.padding(top = if (s.cards.isNotEmpty()) Space2.m else 0.dp), contentPadding = PaddingValues(horizontal = Space2.gutter), horizontalArrangement = Arrangement.spacedBy(Space2.m)) {
                    itemsIndexed(s.tracks, key = { _, t -> t.id }) { i, t ->
                        CoverTile(t.art, t.title, t.artist, faded(t), size = ArtDims.SHELF, playing = playingAccent(t.id), onLongClick = menu(t)) { Playback.play(s.tracks, i, "Playlist" to b.title) }
                    }
                }
            }
        }
    }
}

/**
 * A song shelf's songs as rows, [HomePlan.SONG_ROWS] to a column. More than one column: they scroll sideways a column
 * at a time, the next one peeking [SONG_PEEK] (its gutter and the edge of its covers). Rows don't swipe here: the shelf does.
 */
@Composable
private fun SongColumns(tracks: List<Track>, faded: (Track) -> Modifier, onPlay: (Int) -> Unit) {
    val cols = remember(tracks.size) { HomePlan.songColumns(tracks.size) }
    if (cols.size <= 1) return Column { tracks.forEachIndexed { i, t -> SongRow(t, faded(t)) { onPlay(i) } } }
    val st = androidx.compose.foundation.lazy.rememberLazyListState()
    BoxWithConstraints {
        val w = maxWidth - SONG_PEEK
        LazyRow(state = st, flingBehavior = androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior(st, androidx.compose.foundation.gestures.snapping.SnapPosition.Start)) {
            items(cols, key = { it.first() }) { col ->
                Column(Modifier.width(w)) { col.forEach { i -> val t = tracks[i]; SongRow(t, faded(t), swipe = false) { onPlay(i) } } }
            }
        }
    }
}

private val SONG_PEEK = Space2.xxl // 48: the next column's gutter and a strip of its covers

/** A mood or genre: its own page of shelves, YouTube's titles kept (they say what the mood is). */
@Composable
fun MoodPage(r: Route2.Mood, list: LazyListState, pad: PaddingValues, onOpen: (Card, Origin?) -> Unit, onPush: (Route2) -> Unit) {
    val open = opener(onOpen)
    var attempt by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    val feed by produceState<List<Section>?>(null, r.chip.params, attempt) {
        error = null
        runCatching { withContext(Dispatchers.IO) { YouTube.feed(r.chip) } }.onSuccess { value = it }.onFailure { error = it.message ?: "Couldn't load" }
    }
    val plan = remember(feed) {
        val seen = HashSet<String>()
        feed.orEmpty().filter { it.tracks.isNotEmpty() || it.cards.isNotEmpty() }.map { s ->
            HomePlan.Block(HomePlan.Intent.Discover, HomePlan.shapeOf(s), s.title.ifBlank { r.chip.title }, "", com.wetune.ui.dedupe(s, seen))
        }
    }
    val ours = r.chip.browseId == "FEmusic_home" // HomeFeed knows Home's chips only: anything else would read as Home's own feed
    val explore = linkIcon(r.chip.browseId).takeIf { it !== Icons2.Note } // New releases, Charts, Podcasts: their Search tile's glyph
    // a mood's page is its card's colour, from the first frame; the Explore cards are plain, so theirs is the feed's first cover's
    val art = if (explore == null) null else remember(feed) { feed?.firstNotNullOfOrNull { s -> s.cards.firstNotNullOfOrNull { it.art } ?: s.tracks.firstNotNullOfOrNull { it.art } } }
    val coverTint = rememberPageTint(art)
    val tint = if (explore == null) MoodPalette.page(r.chip.title, T2.c.dark) else coverTint
    val covers = remember(feed) { CoverWall.covers(feed.orEmpty()) }
    val songs = remember(feed) { feed.orEmpty().flatMap { it.tracks }.distinctBy { it.id } }
    // no songs in the feed (Commute and most moods are all playlists): Play plays the first playlist. Kinds.mix also
    // matches RDCLAK… playlists, which playMix refuses, so Play used to do nothing there (2026-12-11, the user)
    val first = remember(feed) { feed.orEmpty().flatMap { it.cards }.let { cs -> cs.firstOrNull(Kinds::mix) ?: cs.firstOrNull(Kinds::playlist) } }
    val toasts = LocalToasts.current
    val from = "Playlist" to r.chip.title
    val artists = (if (ours) HomeFeed.moodArtists(r.chip) else "").ifEmpty { songs.flatMap { it.artist.split(", ") }.filter { it.isNotBlank() }.distinct().take(3).joinToString(" · ") }
    // [tint] is the page's one colour: its field, the emblem, the buttons, the skeletons. An Explore page's are neutral till it's known, as the page is
    val frost = androidx.compose.animation.animateColorAsState(tint ?: T2.c.frost.copy(alpha = 1f), Motion2.fade(), label = "pageFrost")
    CompositionLocalProvider(LocalFrostTint provides remember(frost) { { frost.value } }) { LazyColumn(Modifier.fillMaxSize().pageTint(r.key, tint), list, pad) {
        item(BROWSE_HEAD) {
            BrowseHero(
                list, pad.calculateTopPadding(), r.chip.title, explore ?: MoodGlyph.of(r.chip.title),
                tint, covers.size,
                // an Explore page with no artists has no line (Charts always has some: its line's room is held while it loads)
                artists.ifEmpty { when { explore == null -> "Playlists for ${r.chip.title}"; feed == null && r.chip.browseId == "FEmusic_charts" -> " "; else -> null } },
                actions = if (feed == null) error == null else songs.isNotEmpty() || first != null,
                onShuffle = if (songs.size > 1) ({ Playback.play(songs.shuffled(), 0, from) }) else null,
                onPlay = when { songs.isNotEmpty() -> ({ Playback.play(songs, 0, from) }); first != null -> ({ playCard(first, toasts) }); else -> null },
            ) { i, size -> ArtImage(i?.let(covers::getOrNull), Modifier.matchParentSize(), Shape2.cover(size), size = size, note = false) }
        }
        when {
            feed == null && error != null -> item("err") { Note("Couldn't load ${r.chip.title}", error.orEmpty(), action = "Try again") { attempt++ } }
            feed == null -> items(2, key = { "sk$it" }) { ShelfSkeleton(skeletonOut()) } // mostly shelves
        }
        plan.forEachIndexed { i, b -> item("b$i") { Box(skeletonIn()) { HomeBlock(b, open, onPush) } } }
    } }
}

/** Plays [card]: a radio mix from `next`, else its playlist page's songs (loaded off the main thread). */
private fun playCard(card: Card, toasts: Toasts) {
    if (Playback.playMix(card)) return
    val genre = Playback.genreHere() // now: another page may be open once the songs are in
    com.wetune.appScope.launch {
        val tracks = withContext(Dispatchers.IO) { runCatching { YouTube.page(card, maxPages = 2).tracks }.getOrDefault(emptyList()) }
        if (tracks.isEmpty()) toasts.show("Couldn't load ${card.title}") else Playback.play(tracks, 0, "Playlist" to card.title, genre = genre)
    }
}
