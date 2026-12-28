package com.wetune.ui2

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wetune.Playback
import com.wetune.Settings
import com.wetune.Video
import com.wetune.sources.Card
import com.wetune.sources.Track
import com.wetune.ui.HomeFeed
import com.wetune.ui2.kit.*
import com.wetune.youtube.InnerTube
import com.wetune.youtube.YouTube
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import org.json.JSONObject

/*
 * Phase 6c (Browse board): Search. Empty: your recent searches, Explore's buttons, a strip of moods and genres, then recently played. Typing: YouTube's
 * live suggestions with a fill-in arrow, then the songs, artists and albums it suggests. Submitted: the top result,
 * then a section per kind in its own shape, with a filter row. The field is the shell's, at the top under the status bar.
 */

/** Search's sections and filters. Pure, so it's tested. */
object SearchSections {
    val KINDS = listOf("songs", "videos", "albums", "artists", "playlists")
    val FILTERS = listOf("All", "Songs", "Albums", "Artists", "Videos", "Playlists")

    /** The filter's kind ("All": null). */
    fun kindOf(filter: Int): String? = FILTERS.getOrNull(filter)?.takeIf { it != "All" }?.lowercase()

    /** Each kind's results in board order (Songs first), the top result taken out of its own section, empty kinds dropped. */
    fun of(top: Any?, byKind: Map<String, List<Any>>): List<Pair<String, List<Any>>> {
        val topKey = top?.let(::keyOf)
        return listOf("songs", "albums", "artists", "videos", "playlists").mapNotNull { k ->
            byKind[k].orEmpty().filter { keyOf(it) != topKey }.takeIf { it.isNotEmpty() }?.let { k to it }
        }
    }

    /** "Song", "Artist"… for the top result's label. */
    fun label(x: Any): String = when {
        x is Track -> if (com.wetune.youtube.isVideoArt(x.art)) "Video" else "Song"
        x is Card && Kinds.artist(x) -> "Artist"
        x is Card && Kinds.album(x) -> "Album"
        else -> "Playlist"
    }

    /** Search's "Recently played": the songs (and videos' songs) among the recents, newest first, each once. */
    fun played(recents: List<Any>): List<Track> = recents.mapNotNull { when (it) { is Track -> it; is Video -> it.track; else -> null } }.distinctBy { it.id }

    /** Typing: the recent searches that contain [q], not [q] itself (it's the first suggestion already). */
    fun recentMatches(words: List<String>, q: String): List<String> = words.filter { it.contains(q, true) && !it.equals(q, true) }.take(3)

    /** "Search instead for …": the original [q], searched exactly, when YouTube fixed its spelling to [fix]; else null. */
    fun instead(q: String, fix: String?): String? = q.takeIf { fix != null && !fix.equals(q, true) }

    private fun keyOf(x: Any): Any = when (x) { is Track -> x.id; is Card -> x.browseId; else -> x }
}

/** The moods and genres a search names, from the saved list. Pure, so it's tested. */
internal object MoodMatch {
    // words that say nothing about which mood is meant
    private val FILLER = setOf("the", "a", "an", "and", "of", "for", "best", "top", "new", "hits", "song", "songs", "music", "playlist", "mix")
    // other everyday names for YouTube's moods
    private val ALSO = mapOf("rnb" to "rb", "edm" to "electronic", "rap" to "hiphop", "bollywood" to "hindi", "gym" to "workout", "romantic" to "romance", "study" to "focus")

    private fun words(s: String): List<String> = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}"), "").split(Regex("[^\\p{L}\\p{N}\\p{M}]+")).filter { it.isNotEmpty() }

    /** The one the search spells out first, then those it names in part. */
    fun of(q: String, moods: List<YouTube.Chip>): List<YouTube.Chip> {
        val asked = words(q)
        val name = asked.joinToString("") // "hiphop", "hip hop" and "Hip-hop" are one
        val exact = moods.filter { name.isNotEmpty() && words(it.title).joinToString("") == name }
        val wanted = asked.filter { it !in FILLER }.map { ALSO[it] ?: it }
        if (wanted.isEmpty()) return exact.take(1)
        return (exact.take(1) + moods.mapNotNull { m ->
            val title = words(m.title)
            val has = title + title.zipWithNext { a, b -> a + b } // "hiphop" is in "Desi hip-hop"
            // every word asked for: "party all night" is a song, "party songs" a mood
            val whole = wanted.count { it in has }
            if (wanted.all { w -> w in has || (w.length >= 3 && has.any { it.startsWith(w) }) }) m to whole else null
        }.sortedByDescending { it.second }.map { it.first }).distinctBy { it.title }.take(MAX)
    }
    const val MAX = 4 // two lines of tiles
}

/** YouTube Music's live suggestions for what's typed: the phrases, then the songs, artists and albums. Blocking. */
private fun suggest(q: String): Pair<List<String>, List<Any>> {
    // shortcut: the suggestion endpoint is called from here, not youtube/*; move it there in phase 9
    val root = InnerTube.post("music/get_search_suggestions", JSONObject().put("input", q))
    val phrases = com.wetune.youtube.findAll(root, setOf("searchSuggestionRenderer")).mapNotNull { (_, r) ->
        r.optJSONObject("suggestion")?.optJSONArray("runs")?.let { runs -> (0 until runs.length()).joinToString("") { runs.getJSONObject(it).optString("text") } }
    }.filter { it.isNotBlank() }
    val things = com.wetune.youtube.findAll(root, setOf("musicResponsiveListItemRenderer")).mapNotNull { (_, r) -> com.wetune.youtube.parseRow(r) }
    return phrases to things
}

@Composable
fun SearchPage(list: LazyListState, page: PaddingValues, shell: ShellState, onOpen: (Card, Origin?) -> Unit, onPush: (Route2) -> Unit) {
    // the field floats at the top (the shell's SearchBar, 2026-12-11): the page starts under it
    val pad = PaddingValues(top = page.calculateTopPadding(), bottom = page.calculateBottomPadding())
    val q = shell.query.trim()
    val focus = LocalFocusManager.current
    fun submit(s: String) { shell.query = s; shell.submitted = s; Settings.addRecentSearch(s); focus.clearFocus() }
    when {
        q.isEmpty() -> SearchEmpty(list, pad, ::submit, onOpen, onPush)
        q == shell.submitted -> SearchResults(q, list, pad, shell, onOpen, onPush) { submit(it) }
        else -> Suggestions(q, list, pad, onFill = { shell.query = "$it " }, onSubmit = ::submit, onOpen = onOpen)
    }
}

/** Explore's buttons and every mood & genre: asked once a run, kept for the next visit (empty until they arrive); the moods are saved for the next run and for offline. */
internal object SearchFeed {
    private val prefs by lazy { com.wetune.App.ctx.getSharedPreferences("moods", android.content.Context.MODE_PRIVATE) }
    private var asked = false // the moods, this run
    var links by mutableStateOf<List<YouTube.Chip>>(emptyList())
    var moods by mutableStateOf(MoodList.read(prefs.getString("all", "").orEmpty())); private set
    val all: List<YouTube.Chip> get() = moods.flatMap { it.second }
    /** Blocking. */
    fun loadMoods() {
        if (asked) return
        val new = YouTube.moodGroups()
        if (new.isEmpty()) return // an odd answer never empties the saved list
        asked = true; moods = new
        prefs.edit().putString("all", MoodList.write(new)).apply()
    }
    /** Each Explore page's first covers, by its browse id (none for Moods & genres: it has no covers). */
    val covers = mutableStateMapOf<String, List<String>>()
    suspend fun load() = withContext(Dispatchers.IO) {
        coroutineScope {
            launch {
                if (links.isEmpty()) runCatching { YouTube.exploreLinks() }.onSuccess { links = it }
                links.filter { it.browseId != MOODS_ID && it.browseId !in covers }.forEach { l ->
                    launch { runCatching { YouTube.feed(l) }.onSuccess { covers[l.browseId] = ExploreLook.covers(it) } } // what its page loads
                }
            }
            launch { runCatching { loadMoods() } }
        }
    }
}

/** The saved moods list: a line per mood, its group first. Pure, so it's tested. */
internal object MoodList {
    fun write(groups: List<Pair<String, List<YouTube.Chip>>>): String = groups.flatMap { (g, cs) -> cs.map { listOf(g, it.browseId, it.params, it.title).joinToString("\t") } }.joinToString("\n")
    fun read(s: String): List<Pair<String, List<YouTube.Chip>>> =
        s.lines().map { it.split('\t') }.filter { it.size == 4 }.groupBy({ it[0] }, { YouTube.Chip(it[3], it[2], it[1]) }).toList()
}

private const val MOODS_ID = "FEmusic_moods_and_genres"

/** An Explore card's glyph, by its page: shown until its covers are in. */
internal fun linkIcon(browseId: String): Ic2 = when (browseId) {
    "FEmusic_new_releases" -> Icons2.Star
    "FEmusic_charts" -> Icons2.Chart
    MOODS_ID -> Icons2.Colour
    "FEmusic_non_music_audio" -> Icons2.Mic
    else -> Icons2.Note
}

/** A mood or genre tile's glyph, by its name: the first match wins, so the specific names come first. Pure, so it's tested. */
internal object MoodGlyph {
    private val BY = listOf(
        // genres and scenes
        "k-pop" to Icons2.Lightstick, "j-pop" to Icons2.Lightstick, "hip-hop" to Icons2.Boombox, "hip hop" to Icons2.Boombox, "rap" to Icons2.Boombox, "worship" to Icons2.Diya,
        "r&b" to Icons2.Mic, "soul" to Icons2.Mic, "indie" to Icons2.Cassette, "90s" to Icons2.Cassette, "80s" to Icons2.Cassette,
        "2000s" to Icons2.Cassette, "retro" to Icons2.Cassette, "metal" to Icons2.Flame, "punk" to Icons2.Flame, "rock" to Icons2.Guitar,
        "folk" to Icons2.Guitar, "acoustic" to Icons2.Guitar, "country" to Icons2.Hat, "jazz" to Icons2.Trumpet, "blues" to Icons2.Trumpet,
        "classical" to Icons2.Piano, "devotional" to Icons2.Diya, "spiritual" to Icons2.Diya, "bhakti" to Icons2.Diya,
        "edm" to Icons2.Wave, "electronic" to Icons2.Wave, "house" to Icons2.Wave, "techno" to Icons2.Wave, "latin" to Icons2.Maraca,
        "reggaeton" to Icons2.Maraca, "kids" to Icons2.Balloon, "family" to Icons2.Balloon, "gaming" to Icons2.Gamepad,
        "tamil" to Icons2.Drum, "telugu" to Icons2.Drum, "kannada" to Icons2.Drum, "malayalam" to Icons2.Drum, "punjabi" to Icons2.Drum,
        "bhojpuri" to Icons2.Drum, "marathi" to Icons2.Drum, "bengali" to Icons2.Drum, "haryanvi" to Icons2.Drum,
        "bollywood" to Icons2.Clapper, "hindi" to Icons2.Clapper, "indian" to Icons2.Clapper, "pop" to Icons2.Star,
        // moods
        "sleep" to Icons2.Sleep, "sad" to Icons2.Rain, "monsoon" to Icons2.Rain, "romanc" to Icons2.Heart, "love" to Icons2.Heart,
        "workout" to Icons2.Dumbbell, "fitness" to Icons2.Dumbbell, "energ" to Icons2.Bolt, "party" to Icons2.Sparkle, "dance" to Icons2.DiscoBall,
        "feel good" to Icons2.Sun, "happy" to Icons2.Sun, "summer" to Icons2.Sun, "chill" to Icons2.Leaf, "relax" to Icons2.Leaf,
        "focus" to Icons2.Target, "study" to Icons2.Target, "commute" to Icons2.Bus, "travel" to Icons2.Bus,
    )
    fun of(title: String): Ic2 = BY.firstOrNull { title.contains(it.first, ignoreCase = true) }?.second ?: Icons2.Note
}

private const val RECENT = 5
private const val MOODS_SHOWN = 8

/**
 * Nothing typed (2026-12-12, the user), the same focused or not: your recent searches (× removes one, Clear all), YouTube
 * Music's Explore buttons (New releases, Charts, Moods and genres, Podcasts) as a 2 × 2 grid, the top moods and genres
 * as a two-column grid of gradient tiles (the explore cards are plain, with covers) with See all, then your recently played songs. Both grids share the 16 inset and 12 gap.
 */
@Composable
private fun SearchEmpty(list: LazyListState, pad: PaddingValues, submit: (String) -> Unit, onOpen: (Card, Origin?) -> Unit, onPush: (Route2) -> Unit) {
    val c = T2.c
    val open = opener(onOpen)
    val words = Settings.recentSearches.lines().filter { it.isNotBlank() }.take(RECENT)
    val picks = remember(Settings.searchPicks) { Settings.picks().take(RECENT - words.size) }
    val played = remember(Settings.recentItems) { SearchSections.played(Settings.recents()) }
    LaunchedEffect(Unit) { SearchFeed.load() }
    val links = SearchFeed.links
    // offline or not in yet: Home's own chips, so the strip is rarely empty
    val moods = SearchFeed.all.ifEmpty { HomeFeed.chips }
    LazyColumn(Modifier.fillMaxSize(), list, pad) {
        item("head") { SearchHead() }
        if (words.isNotEmpty() || picks.isNotEmpty()) item("recent") { SectionHeader("Recent searches", action = "Clear all", onAction = { Settings.recentSearches = ""; Settings.searchPicks = "" }) }
        items(words, key = { "w:$it" }) { w ->
            RecentRow(w, onRemove = { Settings.removeRecentSearch(w) }, onClick = { submit(w) }) { Icon2(Icons2.History, c.text2, Ctl.SMALL) }
        }
        items(picks, key = { "p:${com.wetune.recentKey(it)}" }) { x ->
            val round = x is Card && Kinds.artist(x)
            RecentRow(titleOf(x), onRemove = { Settings.removePick(x) }, onClick = { openOrPlay(x) { open.row(it) } }) {
                TileArt(artOf(x), (x as? Card)?.browseId, RECENT_ART, if (round) RECENT_ART / 2 else Shape2.cover(RECENT_ART))
            }
        }
        // Explore: a 2 × 2 grid of plain cards with their pages' covers (2026-12-17, the user: they looked like the moods)
        if (links.isNotEmpty()) item("links") {
            Grid2(links, Modifier.padding(top = Space2.m)) { l, m ->
                val chips = if (l.browseId == MOODS_ID) moods.take(ExploreLook.MAX).map { it.title } else emptyList()
                ExploreTile(linkIcon(l.browseId), l.title, SearchFeed.covers[l.browseId].orEmpty(), chips, m) { onPush(if (l.browseId == MOODS_ID) Route2.Moods else Route2.Mood(l)) }
            }
        }
        // the top moods and genres: a two-column grid of gradient tiles under the explore grid's columns (See all has every one)
        if (moods.isNotEmpty()) item("moods") {
            Column(Modifier.padding(top = Space2.l)) {
                SectionHeader("Moods and genres", action = null, trailing = { TextButton2("See all", color = c.text2) { onPush(Route2.Moods) } })
                Grid2(moods.take(MOODS_SHOWN)) { m, mod -> MoodTile(m, mod) { onPush(Route2.Mood(m)) } }
            }
        }
        if (played.isNotEmpty()) {
            item("played") { SectionHeader("Recently played", Modifier.padding(top = Space2.l), onAction = { onPush(Route2.Group("history", "History")) }.takeIf { played.size > PLAYED }) }
            itemsIndexed(played.take(PLAYED), key = { i, t -> "h:$i:${t.id}" }, contentType = { _, _ -> "song" }) { i, t -> SongRow(t, playing = Playback.current?.id == t.id) { Playback.play(played, i, "Playlist" to "Recently played") } }
        }
    }
}

/** A recent search or pick, denser than a list row (2026-12-15, the user): 48 tall, a 36 leading slot, one line, × keeps its 48 touch. */
@Composable
private fun RecentRow(title: String, onRemove: () -> Unit, onClick: () -> Unit, lead: @Composable () -> Unit) {
    // Row2's own height comes after this one, so this outer 48 wins
    Row2(title, Modifier.height(RECENT_ROW), onClick = onClick) {
        Box(Modifier.size(RECENT_ART), contentAlignment = Alignment.Center) { lead() }
        RowText(title)
        IconButton2(Icons2.Close, "Remove $title", tint = T2.c.text3, size = Ctl.SMALL, onClick = onRemove)
    }
}

internal val RECENT_ROW = Space2.touch
internal val RECENT_ART = Ctl.CIRCLE_S

/** Two equal columns at the 16 inset, 12 apart both ways: Search's explore and mood grids, so their columns line up. */
@Composable
private fun <T> Grid2(xs: List<T>, modifier: Modifier = Modifier, cell: @Composable (T, Modifier) -> Unit) {
    Column(modifier.padding(horizontal = Space2.gutter), verticalArrangement = Arrangement.spacedBy(Space2.m)) {
        xs.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(Space2.m)) {
                pair.forEach { cell(it, Modifier.weight(1f)) }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/**
 * An Explore card (2026-12-17, the user: told apart from the mood tiles): Library's entry cards' calm fill, a bit
 * taller than the mood tiles, the title at the left, at the right a small stack of its page's [covers], or of [moods]' own colours. Until the
 * front cover is in (or offline) [ic] sits in the same slot, so nothing moves.
 */
@Composable
private fun ExploreTile(ic: Ic2, title: String, covers: List<String>, moods: List<String>, modifier: Modifier, onClick: () -> Unit) {
    val c = T2.c
    val source = remember { MutableInteractionSource() }
    val down = pressedOf(source, null)
    val s = pressScale(down)
    val shape = Shape2.rounded(Shape2.card(LocalScreenCorner.current, ExploreLook.HEIGHT.dp))
    val tint = LocalFrostTint.current
    var loaded by remember(covers) { mutableStateOf(false) }
    val shown by animateFloatAsState(if (loaded || moods.isNotEmpty()) 1f else 0f, Motion2.fade(), label = "covers")
    BoxWithConstraints(
        modifier.height(ExploreLook.HEIGHT.dp).graphicsLayer { scaleX = s; scaleY = s; this.shape = shape; clip = true }
            .drawBehind { drawRect(EntryLook.fill(if (down) c.raised else c.surface, tint(), c)) } // tint read at draw time
            .tap(source, title, true, onClick = onClick),
    ) {
        val font = LocalDensity.current.fontScale
        val n = ExploreLook.count(maxWidth.value, font)
        val cover = ExploreLook.cover(maxWidth.value, font).dp
        Row(Modifier.fillMaxSize().padding(horizontal = Space2.m), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space2.s)) {
            BasicText(title, Modifier.weight(1f), style = Type2.row.copy(color = c.text, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Box(Modifier.size(ExploreLook.width(n, cover.value).dp, cover), contentAlignment = Alignment.CenterEnd) {
                Icon2(ic, c.text2, ExploreLook.GLYPH.dp, Modifier.graphicsLayer { alpha = 1f - shown })
                CoverStack(minOf(n, maxOf(covers.size, moods.size)), cover, Modifier.graphicsLayer { alpha = shown }, step = ExploreLook.STEP.dp) { i, m ->
                    if (moods.isNotEmpty()) Box(m.background(androidx.compose.ui.graphics.Brush.horizontalGradient(MoodPalette.of(moods[i])), Shape2.rounded(Shape2.cover(cover))))
                    else ArtImage(covers[i], m, Shape2.cover(cover), size = cover, onLoaded = if (i == 0) ({ loaded = true }) else null)
                }
            }
        }
    }
}

/** An Explore card's stack: what it shows and how much fits beside a one-line title. Pure, so it's tested. */
internal object ExploreLook {
    const val MAX = 3
    const val HEIGHT = 80f // the mood tiles are 64 (2026-12-17, the user: a bit bigger than them)
    const val COVER = 40f
    const val COVER_S = 32f // the one cover left beside large text
    const val GLYPH = 28f
    const val STEP = 12f
    const val TITLE = 116f // "Moods & genres", the longest, 15 sp semibold at font scale 1

    fun width(n: Int, cover: Float = COVER): Float = cover + STEP * (n - 1)
    fun titleRoom(card: Float, n: Int, cover: Float = COVER): Float = card - 2 * Space2.m.value - Space2.s.value - width(n, cover)
    /** The covers' size: smaller only when even one full one would cut the title. */
    fun cover(card: Float, fontScale: Float): Float = if (titleRoom(card, 1) >= TITLE * fontScale) COVER else COVER_S
    /** The most covers (1 to [MAX]) that leave the title whole: the stack gives way first. */
    fun count(card: Float, fontScale: Float): Int = (MAX downTo 2).firstOrNull { titleRoom(card, it) >= TITLE * fontScale } ?: 1

    /** An Explore page's first pictures, in the page's order, each once. */
    fun covers(page: List<com.wetune.youtube.Section>): List<String> = page.flatMap(HomePlan::dial).mapNotNull(::artOf).distinct().take(MAX)
}

/**
 * A mood or genre (Search's grid and See all, Home's row): 64 tall, its one hue running left → right (MoodPalette), the
 * name white at the bottom left, its glyph ([MoodGlyph]) large and faded at the right.
 */
@Composable
internal fun MoodTile(m: YouTube.Chip, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val title = m.title
    val r = Shape2.card(LocalScreenCorner.current, Space2.row)
    val brush = remember(title) { androidx.compose.ui.graphics.Brush.horizontalGradient(MoodPalette.of(title)) }
    val narrow = narrowScreen()
    Box(modifier.height(Space2.row).clip(Shape2.rounded(r)).background(brush).press2(title, onClick)) {
        Icon2(MoodGlyph.of(title), Color.White.copy(alpha = MOOD_GLYPH_ALPHA), MOOD_GLYPH, Modifier.align(Alignment.CenterEnd).padding(end = Space2.m))
        BasicText(
            // narrow: two lines, over the faded glyph, rather than a cut name
            title, Modifier.align(Alignment.BottomStart).padding(start = Space2.m, end = if (narrow) Space2.m else Space2.m + MOOD_GLYPH, bottom = if (narrow) Space2.s else Space2.m),
            style = Type2.row.copy(color = Color.White, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), maxLines = if (narrow) 2 else 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

internal val MOOD_GLYPH = 40.dp
internal const val MOOD_GLYPH_ALPHA = 0.22f

/** Moods and genres, all of them (Search's See all): each group under its title, two tiles a line. */
@Composable
fun MoodsPage(list: LazyListState, pad: PaddingValues, onPush: (Route2) -> Unit) {
    var attempt by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(attempt) {
        if (SearchFeed.moods.isNotEmpty()) return@LaunchedEffect
        error = null
        runCatching { withContext(Dispatchers.IO) { SearchFeed.loadMoods() } }.onFailure { error = it.message ?: "Couldn't load" }
    }
    val groups = SearchFeed.moods
    val wall = groups.flatMap { it.second }.ifEmpty { HomeFeed.chips }
    LazyColumn(Modifier.fillMaxSize(), list, pad) {
        item(BROWSE_HEAD) {
            BrowseHero(list, pad.calculateTopPadding(), "Moods and genres", linkIcon("FEmusic_moods_and_genres"), null, wall.size) { i, size -> MoodWallTile(i?.let(wall::getOrNull), size) }
        }
        when {
            groups.isEmpty() && error != null -> item("err") { Note("Couldn't load moods & genres", error.orEmpty(), action = "Try again") { attempt++ } }
            groups.isEmpty() -> {
                item("skh") { SkeletonHeader(skeletonOut()) }
                items(5, key = { "sk$it" }) {
                    Row(skeletonOut().padding(horizontal = Space2.gutter, vertical = Space2.m / 2), horizontalArrangement = Arrangement.spacedBy(Space2.m)) { repeat(2) { SkeletonCell(Modifier.weight(1f)) } }
                }
            }
        }
        groups.forEachIndexed { g, (title, chips) ->
            item("g$g") { SectionHeader(title.ifBlank { "Moods and genres" }, skeletonIn().padding(top = if (g > 0) Space2.l else 0.dp), action = null) }
            items(chips.chunked(2), key = { "m:$g:${it.first().params}" }) { pair ->
                Row(skeletonIn().padding(horizontal = Space2.gutter, vertical = Space2.m / 2), horizontalArrangement = Arrangement.spacedBy(Space2.m)) { // Search's grid: 12 apart both ways
                    pair.forEach { m -> MoodTile(m, Modifier.weight(1f)) { onPush(Route2.Mood(m)) } }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

/** No covers on the all-moods page: each wall tile is a mood's own colour and glyph. */
@Composable
private fun BoxScope.MoodWallTile(m: YouTube.Chip?, size: androidx.compose.ui.unit.Dp) {
    val shape = Shape2.rounded(Shape2.cover(size))
    if (m == null) return Box(Modifier.matchParentSize().skeletonFill(shape))
    val brush = remember(m.title) { androidx.compose.ui.graphics.Brush.linearGradient(MoodPalette.of(m.title)) }
    Box(Modifier.matchParentSize().background(brush, shape), contentAlignment = Alignment.Center) { Icon2(MoodGlyph.of(m.title), Color.White.copy(alpha = WALL_GLYPH_ALPHA), size * 0.45f) }
}

private const val WALL_GLYPH_ALPHA = 0.8f
private const val PLAYED = 6

/** The title first (2026-12-11, the user), then room for the shell's field and, with [filters], its pinned pills: they float under the title and rise to the top as it scrolls away (Shell). */
@Composable
private fun SearchHead(filters: Boolean = false) = Column { PageHeader("Search"); Spacer(Modifier.height(Ctl.BAR + Space2.s + if (filters) Space2.touch + Space2.s else 0.dp)) }

/** [PageHeader]'s height: where the field sits under the title. */
internal val SEARCH_TITLE = Space2.s + Space2.row

/** Typing: YouTube's suggestions, each with a fill-in arrow, then the things it suggests. */
@Composable
private fun Suggestions(q: String, list: LazyListState, pad: PaddingValues, onFill: (String) -> Unit, onSubmit: (String) -> Unit, onOpen: (Card, Origin?) -> Unit) {
    val open = opener(onOpen)
    var shown by remember { mutableStateOf<Pair<List<String>, List<Any>>>(emptyList<String>() to emptyList()) }
    LaunchedEffect(q) {
        delay(150) // a pause in typing, not every key
        runCatching { withContext(Dispatchers.IO) { suggest(q) } }.onSuccess { shown = it }
    }
    val (phrases, things) = shown
    LazyColumn(Modifier.fillMaxSize(), list, pad) {
        item("head") { SearchHead() }
        // what's typed is always the first suggestion, so Search is one tap even before YouTube answers
        items((listOf(q) + phrases.filter { !it.equals(q, true) }).take(8), key = { "s:$it" }) { s -> SuggestionRow(s, onFill = { onFill(s) }) { onSubmit(s) } }
        // your recent searches that match, under what's typed (2026-12-11: recents only while the field is focused)
        items(SearchSections.recentMatches(Settings.recentSearches.lines().filter { it.isNotBlank() }, q), key = { "rw:$it" }) { w ->
            RecentRow(w, onRemove = { Settings.removeRecentSearch(w) }, onClick = { onSubmit(w) }) { Icon2(Icons2.History, T2.c.text2, Ctl.SMALL) }
        }
        items(things.take(5), key = { "t:${com.wetune.recentKey(it)}" }) { x ->
            when (x) {
                is Track -> SongRow(x) { Settings.addPick(x); Playback.playSong(x) }
                is Card -> CollectionRow(x.art, x.title, Kinds.line(x.subtitle), round = Kinds.artist(x), thread = x.browseId) { Settings.addPick(x); openOrPlay(x) { open.row(it) } }
            }
        }
    }
}

/** Submitted: the top result, then each kind in its own shape; the filter row narrows to one kind. */
@Composable
private fun SearchResults(q: String, list: LazyListState, pad: PaddingValues, shell: ShellState, onOpen: (Card, Origin?) -> Unit, onPush: (Route2) -> Unit, onSearch: (String) -> Unit) {
    val c = T2.c
    val open = opener(onOpen)
    val hero = ArtDims.hero
    val filter = shell.filter.takeIf { it.first == q }?.second ?: 0
    fun setFilter(v: Int) { shell.filter = q to v }
    // a new filter (the pinned pills or a shelf's See all) starts the list at the top; coming Back keeps the scroll
    var shownFilter by remember(q) { mutableIntStateOf(filter) }
    LaunchedEffect(filter) { if (filter != shownFilter) { shownFilter = filter; list.scrollToItem(0) } }
    var attempt by remember { mutableIntStateOf(0) }
    var error by remember(q) { mutableStateOf<String?>(null) }
    var exact by remember(q) { mutableStateOf(false) } // "Search instead for": the query as typed, no spelling fix
    // top, YouTube's spelling fix, and each kind; one request per kind, all at once. Kept in the shell by query, so
    // coming Back from a page opened here shows the same results (and scroll) without asking again.
    val got = shell.results?.takeIf { it.first == q }?.second
    // by the list as it was when the results came, so nothing moves under them; with the spelling YouTube fixed
    val moods = remember(got) { MoodMatch.of(got?.second?.takeIf { !exact } ?: q, SearchFeed.all.ifEmpty { HomeFeed.chips }) }
    LaunchedEffect(q, attempt, exact) {
        if (got != null && attempt == 0 && !exact) return@LaunchedEffect
        error = null
        runCatching {
            withContext(Dispatchers.IO) {
                coroutineScope {
                    val top = async { runCatching { YouTube.searchTop(q, exact) }.getOrDefault(null to null) }
                    val kinds = SearchSections.KINDS.map { k -> async { k to runCatching { YouTube.searchKind(q, k, exact).let { it.tracks + it.cards } }.getOrDefault(emptyList()) } }
                    val (t, fix) = top.await()
                    Triple(t, fix, kinds.awaitAll().toMap())
                }
            }
        }.onSuccess { shell.results = q to it }.onFailure { error = it.message ?: "Search didn't work" }
    }
    fun pick(x: Any) { Settings.addPick(x); openOrPlay(x) { open.row(it) } }
    LazyColumn(Modifier.fillMaxSize(), list, pad) {
        item("head") { SearchHead(filters = true) }
        val r = got
        when {
            r == null && error != null -> { item("err") { Note("Search didn't work", error.orEmpty(), action = "Try again") { attempt++ } }; return@LazyColumn }
            r == null -> { // the shape of the results the filter shows
                when (SearchSections.kindOf(filter)) {
                    null -> {
                        item("skt") { SkeletonTopResult(skeletonOut()) }
                        item("skh") { SkeletonHeader(skeletonOut().padding(top = Space2.l)) }
                        items(4, key = { "sk$it" }) { SkeletonRow(skeletonOut()) }
                    }
                    "videos" -> items(3, key = { "sk$it" }) { SkeletonVideo(skeletonOut().padding(horizontal = Space2.gutter, vertical = Space2.s)) }
                    else -> items(8, key = { "sk$it" }) { SkeletonRow(skeletonOut(), round = SearchSections.kindOf(filter) == "artists") }
                }
                return@LazyColumn
            }
        }
        val (top, fix, byKind) = r!!
        if (!exact) SearchSections.instead(q, fix)?.let { orig -> item("fix") {
            Row2("Search instead for $orig", onClick = { exact = true }) { RowText("Showing results for “$fix”", "Search instead for “$orig”") }
        } }
        val kind = SearchSections.kindOf(filter)
        if (kind != null) {
            val only = byKind[kind].orEmpty()
            if (only.isEmpty()) item("none") { Note("No ${SearchSections.FILTERS[filter].lowercase()} for “$q”", "Try another spelling, or All.") }
            if (kind == "videos") items(only.filterIsInstance<Track>(), key = { "v:${it.id}" }) { v ->
                VideoTile(v.art, v.title, v.artist, skeletonIn().padding(horizontal = Space2.gutter, vertical = Space2.s)) { pick(v) }
            } else itemsIndexed(only, key = { i, x -> "k:$i:${com.wetune.recentKey(x)}" }, contentType = { _, _ -> "result" }) { i, x -> Box(skeletonIn()) { ResultRow(x, ::pick) } }
            return@LazyColumn
        }
        // the moods and genres the search names, under the songs, one or many (2026-12-28, the user)
        fun named() { if (moods.isNotEmpty()) item("moods") {
            Column(skeletonIn().padding(top = Space2.l)) {
                SectionHeader("Moods and genres", action = null)
                Grid2(moods) { m, mod -> MoodTile(m, mod) { onPush(Route2.Mood(m)) } } // one alone keeps its half, as in every grid (2026-12-28, the user)
            }
        } }
        if (top == null && moods.isEmpty() && byKind.values.all { it.isEmpty() }) item("none") { Note("Nothing found for “$q”", "Check the spelling, or try fewer words.") }
        top?.let { x ->
            item("top") {
                val sheets = LocalSheets.current
                val openCard = LocalOpenCard.current
                if (x is Track) TopResultCard(x, skeletonIn().padding(horizontal = Space2.gutter), playing = Playback.current?.id == x.id && Playback.wanted, onPlay = { if (Playback.current?.id == x.id) Playback.toggle() else pick(x) }, onMore = { sheets?.show { SongSheet(x, open = openCard) } })
                else Box(skeletonIn()) { TopCard(x as Card) { Settings.addPick(x); openOrPlay(x) { open.tile(it, hero) } } }
            }
        }
        val shelves = SearchSections.of(top, byKind)
        if (shelves.firstOrNull()?.first != "songs") named()
        shelves.forEach { (k, xs) ->
            val title = k.replaceFirstChar { it.uppercase() }
            val all = { setFilter(SearchSections.FILTERS.indexOf(title)) }
            item("h:$k") { SectionHeader(title, skeletonIn().padding(top = Space2.l), onAction = all) }
            when (k) {
                "songs" -> itemsIndexed(xs.take(4), key = { i, x -> "s:$i:${com.wetune.recentKey(x)}" }) { i, x -> Box(skeletonIn()) { ResultRow(x, ::pick) } }
                "videos" -> item("r:$k") {
                    LazyRow(contentPadding = PaddingValues(horizontal = Space2.gutter), horizontalArrangement = Arrangement.spacedBy(Space2.m)) {
                        items(xs.filterIsInstance<Track>(), key = { it.id }) { v -> VideoTile(v.art, v.title, v.artist) { pick(v) } }
                    }
                }
                else -> item("r:$k") { CardShelf(xs.filterIsInstance<Card>(), { card, size, corner -> Settings.addPick(card); open(card, size, corner) }) }
            }
            if (k == "songs") named()
        }
    }
}

/** A result as a row: songs play on their own ([Playback.playSong]), the rest open. */
@Composable
private fun ResultRow(x: Any, pick: (Any) -> Unit) {
    when (x) {
        is Track -> SongRow(x, playing = Playback.current?.id == x.id) {
            Settings.addPick(x)
            Playback.playSong(x)
        }
        is Card -> CollectionRow(x.art, x.title, Kinds.line(x.subtitle), round = Kinds.artist(x), thread = x.browseId) { pick(x) }
    }
}

/** The top result when it's an album, artist or playlist: the same hero card, its art round for an artist; Play plays it, the card opens it. */
@Composable
private fun TopCard(x: Card, onClick: () -> Unit) {
    val round = Kinds.artist(x)
    var loading by remember(x.browseId) { mutableStateOf(false) }
    val toasts = LocalToasts.current
    TopResultFrame(
        x.art, Modifier.padding(horizontal = Space2.gutter), round = round, thread = x.browseId, label = "Open ${x.title}", onClick = onClick,
        head = { TopResultText(SearchSections.label(x), x.title, Kinds.line(x.subtitle)) },
    ) {
        PlayButton(false, loading = loading) {
            Settings.addPick(x)
            if (!Playback.playMix(x)) {
                loading = true
                com.wetune.appScope.launch {
                    val songs = withContext(Dispatchers.IO) { runCatching { YouTube.page(x, maxPages = 1).tracks }.getOrDefault(emptyList()) }
                    loading = false
                    if (songs.isNotEmpty()) Playback.play(songs, 0, SearchSections.label(x) to x.title, genre = null) else toasts.show("Couldn't play ${x.title}")
                }
            }
        }
        Spacer(Modifier.weight(1f))
        CircleButton(Icons2.Chevron, "Open ${x.title}", size = Ctl.CIRCLE_S, onClick = onClick)
    }
}
