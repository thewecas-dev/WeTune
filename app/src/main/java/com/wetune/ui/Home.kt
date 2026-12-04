package com.wetune.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.sp
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.unit.em
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.wetune.Playback
import com.wetune.R
import com.wetune.Settings
import com.wetune.appScope
import com.wetune.sources.Card
import com.wetune.sources.Track
import com.wetune.youtube.InnerTube
import com.wetune.youtube.Section
import com.wetune.youtube.Sync
import com.wetune.youtube.YouTube
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Home feed kept for the whole session: the All feed and each mood chip's feed, each fetched once and kept, so
 * switching tabs or chips never reloads. Pull to refresh reloads the shown one. The All feed also carries the country's
 * charts (songs, artists) and, signed in, the account's YouTube Music history (for Top picks' fallback ranking).
 */
object HomeFeed {
    private class Feed(val sections: List<Section>, val token: String?)

    var sections by mutableStateOf<List<Section>>(emptyList()); private set
    /** No more pages will come for the shown feed (its last page arrived, or paging failed). */
    var done by mutableStateOf(false); private set
    /** The account's recently played songs on YouTube Music (signed in only), behind this device's own recents. */
    var history by mutableStateOf<List<Track>>(emptyList()); private set
    /** The country's chart songs: not personal, so they go at the very end of the page. */
    var trending by mutableStateOf<List<Track>>(emptyList()); private set
    /** The mood / genre chips YouTube Music offers above Home ("Energize", "Relax"…); kept from the All feed. */
    var chips by mutableStateOf<List<YouTube.Chip>>(emptyList()); private set
    /** The chip whose feed is shown; null = All. */
    var chip by mutableStateOf<YouTube.Chip?>(null); private set
    var error by mutableStateOf<String?>(null); private set
    var refreshing by mutableStateOf(false); private set
    /** Bumped each time a feed is shown: its rows animate in once, keyed by it. */
    var generation by mutableIntStateOf(0); private set
    /** When the current feed was shown (ms): rows only animate in shortly after, never when scrolled back into view. */
    var shownAt by mutableLongStateOf(0L); private set
    /** Picks Home's section order and layouts (see planHome): new on each app open and each pull to refresh. */
    var seed by mutableLongStateOf(System.nanoTime()); private set
    fun reroll() { seed = System.nanoTime() }
    var toppedFor = 0L // the seed Home last scrolled to the top for
    /** Home's scroll, for the session. */
    val list = androidx.compose.foundation.lazy.LazyListState()
    // by chip params ("" = All); state, so a mood's scene shows its art once its feed is in
    private val cache = androidx.compose.runtime.mutableStateMapOf<String, Feed>()
    private val preloading = HashSet<String>()
    private var cacheFor: String? = null // the account the cache belongs to
    private var job: Job? = null
    private var paging = false

    private fun key(c: YouTube.Chip?) = c?.params ?: ""

    private fun show(f: Feed) { sections = f.sections; done = f.token == null; generation++; shownAt = System.currentTimeMillis() }

    /** The shown feed: from memory unless [force] (or another account signed in), else fetched; placeholders meanwhile. */
    fun load(force: Boolean = false): Job {
        // keyed by the account, not the cookie text: refreshed session cookies keep the feed
        val who = com.wetune.youtube.InnerTube.sapisid(Settings.cookie).orEmpty()
        if (cacheFor != who) { cache.clear(); cacheFor = who; history = emptyList() }
        val c = chip
        val kept = cache[key(c)]
        if (kept != null && !force) { if (sections !== kept.sections) show(kept); return fill(c) }
        job?.cancel()
        return appScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    // charts and history are extras: the feed shows without them when they fail
                    // trending songs from Explore (the charts page has no songs in some countries, India among them)
                    val charts = async { if (c == null) runCatching { YouTube.explore().trending }.getOrNull() else null }
                    val played = async { if (c == null && InnerTube.signedIn) runCatching { Sync.history() }.getOrNull() else null }
                    // the first two pages at once: Home opens fuller, with fewer shelves arriving after
                    val h = YouTube.home(c?.params)
                    val next = h.token?.let { t -> runCatching { YouTube.homeMore(t) }.getOrNull() }
                    Triple(Feed(h.sections + next?.first.orEmpty(), if (next != null) next.second else h.token) to h.chips, charts.await(), played.await())
                }
            }
                .onSuccess { (fc, charts, played) ->
                    if (chip != c) return@onSuccess // the user picked another chip meanwhile
                    val (f, chipList) = fc
                    cache[key(c)] = f
                    if (c == null && chipList.isNotEmpty()) chips = chipList
                    if (played != null) history = played
                    if (charts != null) trending = charts
                    error = null
                    show(f)
                    fill(c)
                }
                .onFailure { if (it !is kotlinx.coroutines.CancellationException && sections.isEmpty()) error = it.message ?: "Something went wrong" }
        }.also { job = it }
    }

    /**
     * YouTube sends Home a couple of sections at a time: fetch the rest straight away, so the page settles once
     * (shelves below Top picks wait for the last page, so nothing above them ever moves).
     */
    private fun fill(c: YouTube.Chip?) = appScope.launch {
        var pages = 0
        while (chip == c && cache[key(c)]?.token != null && pages < 10) {
            if (paging) { delay(100); continue } // the feed shown before is still fetching a page: wait for it, then go on
            more().join()
            pages++
        }
        if (chip == c) done = true // all in (or enough pages): show the shelves held back
    }

    /** A mood's first page, fetched ahead (its scene is on screen): gives the scene its art and makes picking it instant. */
    fun preload(c: YouTube.Chip) {
        if (cache[key(c)] != null || !preloading.add(c.params)) return
        appScope.launch {
            runCatching { withContext(Dispatchers.IO) { YouTube.home(c.params) } }
                .onSuccess { h -> if (cache[key(c)] == null) cache[key(c)] = Feed(h.sections, h.token) }
            preloading.remove(c.params)
        }
    }

    /** A mood's picture: the first cover in its feed (null until fetched). */
    fun moodArt(c: YouTube.Chip): String? = chips.indexOf(c).let { i ->
        // the moods' feeds open on the same shelves (the account's own picks), so their first covers are all alike
        if (i >= 0) distinctCovers(chips.map(::covers))[i] else covers(c).firstOrNull()
    }

    private fun covers(c: YouTube.Chip): List<String> =
        cache[key(c)]?.sections.orEmpty().flatMap { s -> s.cards.mapNotNull { it.art } + s.tracks.mapNotNull { it.art } }.distinct()

    /** The first few artists a mood's feed plays. */
    fun moodArtists(c: YouTube.Chip): String = cache[key(c)]?.sections.orEmpty().asSequence().flatMap { it.tracks }
        .flatMap { it.artist.split(", ") }.filter { it.isNotBlank() }.distinct().take(3).joinToString(" · ")

    /** Show [c]'s feed (null = All): at once if it was opened before, else placeholders until it arrives. */
    fun pick(c: YouTube.Chip?) {
        if (c == chip) return
        chip = c; error = null
        if (cache[key(c)] == null) sections = emptyList() // placeholders while it loads, never the previous mood's rows
        load()
    }

    /** Pull to refresh: the shown feed, fresh; the spinner shows at least briefly so the gesture always feels answered. */
    fun refresh() = appScope.launch {
        if (refreshing) return@launch
        refreshing = true
        val started = System.currentTimeMillis()
        load(force = true).join()
        reroll()
        delay((700 - (System.currentTimeMillis() - started)).coerceAtLeast(0))
        refreshing = false
    }

    fun more() = appScope.launch {
        val c = chip
        val f = cache[key(c)] ?: return@launch
        val t = f.token ?: return@launch
        if (paging) return@launch
        paging = true
        runCatching { withContext(Dispatchers.IO) { YouTube.homeMore(t) } }
            .onSuccess { (s, next) ->
                val grown = Feed(f.sections + s, next)
                cache[key(c)] = grown
                if (chip == c) { sections = grown.sections; done = next == null }
            }
            .onFailure { if (chip == c) done = true } // show what's held back rather than wait for a page that won't come
        paging = false
    }

    fun retry() { error = null; load(force = true) }
}

/**
 * One picture per mood from each mood's own covers ([candidates], in mood order): the first that no other mood's feed
 * has, else the first no earlier mood took, else its first; null while a mood's feed isn't in.
 */
internal fun distinctCovers(candidates: List<List<String>>): List<String?> {
    val seen = candidates.flatten().groupingBy { it }.eachCount()
    val used = HashSet<String>()
    return candidates.map { own ->
        (own.firstOrNull { seen[it] == 1 } ?: own.firstOrNull { it !in used } ?: own.firstOrNull())?.also { used += it }
    }
}

/**
 * The account's library artists, most played first: a play counts for each artist named on a song in [played]
 * (YouTube Music history and this device's recents); artists never played keep their library order after.
 */
internal fun rankArtists(artists: List<Card>, played: List<Track>): List<Card> {
    val plays = played.flatMap { t -> t.artist.split(", ").map { it.trim().lowercase() } }.groupingBy { it }.eachCount()
    return artists.sortedByDescending { plays[it.title.trim().lowercase()] ?: 0 }
}

internal fun isArtist(c: Card) = c.subtitle.startsWith("Artist") || c.browseId.removePrefix("MPLA").startsWith("UC") // MPLAUC…: a library artist
private val MIX = Regex("mix|for you|radio|new release", RegexOption.IGNORE_CASE)
private val MIX_CARD = Regex("""\bmix\b|radio""",RegexOption.IGNORE_CASE)
private val RANKED = Regex("trending|top|chart", RegexOption.IGNORE_CASE)
private val TOP_PICKS = Regex("quick picks", RegexOption.IGNORE_CASE)
// YouTube Music's Speed dial: what you play most. The app names it Speed dial; the API still calls it "Listen again"
private val SPEED_DIAL = Regex("speed dial|listen again", RegexOption.IGNORE_CASE)
private val SHORTS = Regex("shorts", RegexOption.IGNORE_CASE) // "Heard in Shorts": right after Song mixes
private val SONG_MIXES = Regex("song mix", RegexOption.IGNORE_CASE) // YouTube Music's "Song mixes": single songs, shown right after Top picks

/** Our own words for the feed's shelves, by what they hold (YouTube's titles are matched, never shown as headings). */
private val NAMES = listOf(
    "quick picks" to "Top picks for you",
    "listen again" to "Played before",
    "mixed for you|my mix|supermix" to "Your mixes",
    "forgotten fav" to "Not heard in a while",
    "from your library" to "From your library",
    "new release" to "Just out",
    "trending songs" to "Trending songs for you",
    "trending albums" to "Trending albums",
    "trending" to "Trending now",
    "top songs|top 100|chart" to "Top songs",
    "top artists" to "Top artists",
    "video" to "Videos to watch",
    "albums for you" to "Albums to try",
    "community playlists" to "Made by listeners",
    "\bcovers?\b|remix" to "Covers & remixes", // not "Discover mix"
    "long listening" to "For a long stretch",
).map { (p, n) -> Regex(p, RegexOption.IGNORE_CASE) to n }

/**
 * A shelf's heading and the small line above it: our name when we know the shelf, else [fallback] (named by its
 * content) with YouTube's theme ("Hindi Hits") kept as the small line, since it says what the shelf is about.
 */
internal fun shelfName(title: String, strap: String, fallback: String): Pair<String, String> {
    if (strap.equals("similar to", ignoreCase = true)) return "More like $title" to ""
    NAMES.firstOrNull { it.first.containsMatchIn(title) }?.let { return it.second to "" }
    return fallback to title
}

/** How a shelf is laid out (see HomeShelves.kt); each Home section picks one its content fits, at random. */
internal enum class Look { Fanned, FeatureList, QuickTiles, RecordShelf, NamePosters, Numerals, AlbumCarousel, QuickPicks, ArtistCircles, VideoCarousel, PinnedIntro, MixStrips }

/**
 * The layouts a shelf's content fits, by the user's rules: a shelf of only music videos in 16:9 frames (Video carousel);
 * song layouts for songs (videos among them cropped like the covers), card layouts for albums / playlists / artists, a
 * few for anything. A layout listed twice is picked more often. Two or more different ones (but for videos), so a
 * neighbour can be avoided.
 */
internal fun looksFor(s: Section, artists: Boolean = s.tracks.isEmpty() && s.cards.all(::isArtist)): List<Look> {
    val t = s.tracks; val c = s.cards
    return when {
        c.isEmpty() && (s.wide || t.all { com.wetune.youtube.isVideoArt(it.art) }) -> listOf(Look.VideoCarousel)
        c.isEmpty() -> buildList {
            if (RANKED.containsMatchIn(s.title)) { add(Look.Numerals); add(Look.Numerals) }
            add(Look.QuickPicks); add(Look.QuickPicks) // anything, mainly songs
            add(Look.QuickTiles); add(Look.AlbumCarousel)
            if (t.size >= 3) add(Look.RecordShelf)
        }
        t.isEmpty() -> buildList {
            if (artists) { add(Look.ArtistCircles); add(Look.PinnedIntro) } // artists: the collection rail runs through them, a few top songs each
            else {
                // mixes mostly as the mix spotlight (it repeats down the page); other playlists lead Home as posters
                val mixes = MIX.containsMatchIn(s.title) || c.count { MIX_CARD.containsMatchIn(it.title) } * 2 >= c.size
                repeat(if (mixes) 3 else 1) { add(Look.MixStrips) }
                repeat(if (mixes) 1 else 2) { add(Look.NamePosters) }
            }
            add(Look.Fanned); add(Look.PinnedIntro); add(Look.AlbumCarousel); add(Look.QuickPicks)
            if (c.size >= 2) add(Look.FeatureList)
            if (c.size >= 3) add(Look.RecordShelf)
        }
        else -> listOfNotNull(Look.AlbumCarousel, Look.QuickPicks, Look.RecordShelf.takeIf { t.size + c.size >= 3 })
    }
}

// a song's video and audio count as one: its title without "(Official Video)", "(From …)" and the like, and its first
// artist's first name (a video names "Anirudh Ravichander" where the song has "Anirudh")
private val NOISE = Regex("""[(\[][^)\]]*\b(official|video|audio|lyrics?|visuali[sz]er|full|hd|4k|from)\b[^)\]]*[)\]]""", RegexOption.IGNORE_CASE)
private fun norm(s: String) = s.lowercase().filter(Char::isLetterOrDigit)
internal fun songKey(t: Track) = norm(t.title.replace(NOISE, "")) + "|" + norm(t.artist.substringBefore(" • ").substringBefore(",").substringBefore(" & ").trim().substringBefore(" "))
private fun keysOf(x: Any): List<String> = when (x) {
    is Track -> listOf("id:" + x.id, "song:" + songKey(x))
    is Card -> listOfNotNull("card:" + x.browseId, if (isArtist(x)) "artist:" + norm(x.title) else null)
    else -> emptyList()
}

/**
 * [s] without what an earlier section already showed ([seen], which then takes what [s] shows), unless that leaves
 * it under [min] items: then it keeps its duplicates rather than look empty.
 */
internal fun dedupe(s: Section, seen: MutableSet<String>, min: Int = 4): Section {
    val tracks = s.tracks.filter { keysOf(it).none(seen::contains) }.distinctBy(::songKey)
    val cards = s.cards.filter { keysOf(it).none(seen::contains) }
    val out = if (tracks.size + cards.size >= minOf(min, s.tracks.size + s.cards.size)) s.copy(tracks = tracks, cards = cards) else s
    (out.tracks + out.cards).forEach { seen += keysOf(it) }
    return out
}

/** Every song in [all] once (no music videos), for song pages when the feed has no song shelf of its own; null if none. */
internal fun songsFrom(all: List<Section>): Section? =
    all.flatMap { it.tracks }.filterNot { com.wetune.youtube.isVideoArt(it.art) }.distinctBy { it.id }.take(20)
        .takeIf { it.isNotEmpty() }?.let { Section("Songs for you", it, emptyList()) }

/** Speed dial's last resort: the feed's albums and playlists (else its songs) as tickets; null for an empty feed. */
internal fun anyPicks(all: List<Section>): Section? {
    val cards = all.flatMap { it.cards }.filterNot(::isArtist).distinctBy { it.browseId }.take(12)
    val picks: List<Any> = cards.ifEmpty { all.flatMap { it.tracks }.distinctBy { it.id }.take(12) }
    return if (picks.isEmpty()) null else Section("Top picks for you", picks.filterIsInstance<Track>(), picks.filterIsInstance<Card>(), ordered = picks)
}

/** The feed has a shelf song pages take first (songs, not videos): see looksFor. */
internal fun hasSongShelf(all: List<Section>) = all.any { s -> looksFor(s).count { it == Look.QuickPicks } >= 2 }

/** [blocks] shuffled, each with the layout it takes (null: a block with no layout options, e.g. Moods), and Speed dial's place. */
internal class HomePlan<T>(val items: List<Pair<T, Look?>>, val speedAt: Int)

/**
 * Home's top three, in an order from [seed] alone (so the loading placeholders match it): null = Speed dial's tickets,
 * a song shelf as song pages, a playlist shelf as posters.
 */
internal fun topOrder(seed: Long): List<Look?> = listOf(null, Look.QuickPicks, Look.NamePosters).shuffled(kotlin.random.Random(seed))
/** Fixed shelves right under the top three: the videos rail, playlist posters again, the collection rail. */
private val NEXT = listOf(Look.VideoCarousel, Look.NamePosters, Look.PinnedIntro)

/** The first block in feed order that fits [l] best (listed most often in [looks]), taken out of [rest]; null if none fits. */
private fun <T> MutableList<T>.takeFor(l: Look, looks: (T) -> List<Look>): Pair<T, Look>? =
    maxByOrNull { b -> looks(b).count { it == l } }?.takeIf { b -> l in looks(b) }?.let { remove(it); it to l }

/**
 * Home's order and layouts for [seed]: the top three in [topOrder] (Speed dial only when [speedDial]; a slot nothing
 * fits is left out), then one block per [NEXT] layout (skipped when nothing fits it, or when it would sit right under the
 * same layout), then the rest in a random order, each in a random layout from [looks] that differs from the one above it.
 * Same seed, same page.
 */
internal fun <T> planHome(blocks: List<T>, looks: (T) -> List<Look>, speedDial: Boolean, seed: Long): HomePlan<T> {
    val rnd = kotlin.random.Random(seed)
    val rest = blocks.toMutableList()
    // taken in a fixed order (songs first), placed in the seed's order
    val top = listOf(Look.QuickPicks, Look.NamePosters).associateWith { rest.takeFor(it, looks) }
    val order = topOrder(seed).filter { if (it == null) speedDial else top[it] != null }
    val lead = order.mapNotNull { it?.let(top::get) }.toMutableList()
    val speedAt = order.indexOf(null)
    NEXT.forEach { l -> if (lead.lastOrNull()?.second != l) rest.takeFor(l, looks)?.let(lead::add) }
    var prev: Look? = lead.lastOrNull()?.second
    val items = lead + rest.shuffled(rnd).map { b ->
        val opts = looks(b)
        val pick = opts.shuffled(rnd).firstOrNull { it != prev } ?: opts.firstOrNull()
        prev = pick
        b to pick
    }
    return HomePlan(items, speedAt)
}

private data class Shelf(val index: Int, val section: Section, val name: String, val line: String)

private fun shelf(i: Int, s: Section) = shelfName(s.title, s.strap, fallbackName(s)).let { (n, l) -> Shelf(i, s, n, l) }

private fun fallbackName(s: Section) = when {
    s.cards.isEmpty() && s.wide -> "Videos to watch"
    s.cards.isEmpty() -> if (RANKED.containsMatchIn(s.title)) "Top songs" else "Songs for you"
    s.tracks.isEmpty() && s.cards.all(::isArtist) -> "Artists to explore"
    s.cards.isNotEmpty() && s.cards.all { it.browseId.startsWith("MPRE") } -> "Albums to try"
    else -> "Playlists"
}

/** Home's own blocks between the shelves. */
private enum class Block { Moods }

@Composable
fun HomeScreen() {
    // kept in HomeFeed, not saved state: a reopened app deals a new page, which must not open at the old page's offset
    val state = HomeFeed.list
    LaunchedEffect(com.wetune.youtube.InnerTube.sapisid(Settings.cookie)) { HomeFeed.load() }
    // a new deal of sections (app open, pull to refresh) starts at the top, never at an old offset on the new order
    LaunchedEffect(HomeFeed.seed) { if (HomeFeed.toppedFor != HomeFeed.seed) { HomeFeed.toppedFor = HomeFeed.seed; state.scrollToItem(0) } }
    ReselectToTop(state)
    val sections = HomeFeed.sections
    val gen = HomeFeed.generation
    val chip = HomeFeed.chip
    val mood = chip != null
    val done = HomeFeed.done
    val usable = remember(sections) {
        sections.withIndex().filter { it.value.cards.isNotEmpty() || it.value.tracks.isNotEmpty() }
    }
    // YouTube's Quick picks; failing that (YouTube renames shelves), the feed's first plain song shelf
    val ytPicks = if (mood) null else usable.map { it.value }.let { all ->
        all.firstOrNull { it.tracks.isNotEmpty() && TOP_PICKS.containsMatchIn(it.title) }
            ?: all.firstOrNull { it.cards.isEmpty() && !it.wide && !RANKED.containsMatchIn(it.title) && it.tracks.size >= 4 }
    }
    // Top picks: what you actually play (here, and your YouTube Music history), topped up with YouTube's picks
    val mine = remember(com.wetune.PlayStats.version, HomeFeed.history, ytPicks) {
        com.wetune.PlayStats.topPicks(HomeFeed.history, ytPicks?.tracks.orEmpty())
    }
    // first choice: YouTube Music's Speed dial (exactly what you play most, songs, albums and playlists as YouTube orders them)
    // YouTube's order untouched
    val speedRaw = if (mood) null else sections.firstOrNull { SPEED_DIAL.containsMatchIn(it.title) && it.ordered.isNotEmpty() }
    val speed = speedRaw?.copy(title = "Speed dial")
    // last resort, so Speed dial always has a place up top: the feed's own albums, playlists or songs
    val topPicks = if (mood) null else speed ?: (if (mine.size >= 5) Section("Top picks for you", mine, emptyList()) else ytPicks) ?: anyPicks(usable.map { it.value })
    // the account's library artists, the ones played most first (empty when signed out)
    val yours = remember(Sync.artists, Settings.recentItems, HomeFeed.history) {
        rankArtists(Sync.artists, HomeFeed.history + Settings.recents().filterIsInstance<Track>()).take(20)
    }
    val trending = HomeFeed.trending
    val hasMoods = HomeFeed.chips.isNotEmpty()
    // every section in a random order and layout (see planHome), re-rolled on each app open and pull to refresh
    val plan = remember(usable, mood, yours, trending, hasMoods, topPicks, HomeFeed.seed) {
        val blocks = buildList<Any> {
            if (mood) {
                // a mood's shelves keep YouTube's own titles ("In the gym", "Cardio"): they say what the mood is
                usable.forEach { (i, s) -> add(shelf(i, s).let { it.copy(name = s.title.ifEmpty { it.name }, line = "") }) }
            } else {
                // YouTube's Quick picks stay a shelf (song pages) unless they are what Speed dial shows
                usable.filter { it.value !== topPicks && !SPEED_DIAL.containsMatchIn(it.value.title) }.forEach { (i, s) ->
                    // YouTube's own names for Song mixes and Heard in Shorts
                    val own = SONG_MIXES.containsMatchIn(s.title) || SHORTS.containsMatchIn(s.title)
                    add(shelf(i, s).let { if (own) it.copy(name = s.title, line = "") else it })
                }
                if (hasMoods) add(Block.Moods)
                if (yours.isNotEmpty()) add(Shelf(-1, Section("Your artists", emptyList(), yours), "Your artists", ""))
                if (trending.isNotEmpty()) {
                    val name = "Trending in " + java.util.Locale("", InnerTube.country).getDisplayCountry(java.util.Locale.ENGLISH).ifEmpty { "your country" }
                    add(Shelf(-2, Section(name, trending, emptyList()), name, ""))
                }
                // no song shelf at all: song pages from every song in the feed, so they always have a place up top
                val shelves = filterIsInstance<Shelf>().map { it.section }
                if (!hasSongShelf(shelves)) songsFrom(shelves)?.let { add(Shelf(-3, it, "Songs for you", "")) }
            }
        }
        val p = planHome(blocks, { b -> if (b !is Shelf) emptyList() else looksFor(b.section, artists = b.index == -1 || b.section.tracks.isEmpty() && b.section.cards.all(::isArtist)) }, speedDial = topPicks != null, seed = HomeFeed.seed)
        // each song, album, playlist or artist once on the page where it can be: Speed dial's first, then section by section
        val seen = HashSet<String>()
        topPicks?.let { sd -> dedupe(sd.copy(tracks = sd.ordered.filterIsInstance<Track>().ifEmpty { sd.tracks }, cards = sd.ordered.filterIsInstance<Card>() + sd.cards), seen, min = 0) }
        HomePlan(p.items.map { (b, look) -> (if (b is Shelf) b.copy(section = dedupe(b.section, seen)) else b) to look }, p.speedAt)
    }
    val scope = rememberCoroutineScope()
    // picking or dropping a mood re-flows the page from the top
    val pick = { m: YouTube.Chip? -> HomeFeed.pick(m); scope.launch { state.animateScrollToItem(0) }; Unit }
    // the backdrop takes the chosen mood's picture, else the focused pick's cover, while Home shows
    var focus by remember { mutableStateOf<String?>(null) }
    val backdrop = if (chip != null) HomeFeed.moodArt(chip) else focus
    SideEffect { AuraArt.art = backdrop }
    DisposableEffect(Unit) { onDispose { AuraArt.art = null } }
    Column(Modifier.fillMaxSize()) {
        // a chosen mood: the logo row and the mood's capsule hold their own space above the feed, which scrolls below them
        androidx.compose.animation.AnimatedVisibility(
            mood, enter = expandVertically(Motion.fold()) + fadeIn(Motion.small()), exit = shrinkVertically(Motion.fold()) + fadeOut(Motion.small()),
        ) {
            Column {
                TopBar()
                val shown = remember { mutableStateOf(chip) }
                if (chip != null) shown.value = chip // keep it while it folds away
                shown.value?.let { MoodCapsule(it, pick) }
            }
        }
        Box(Modifier.weight(1f)) {
            PullRefresh(HomeFeed.refreshing, onRefresh = { HomeFeed.refresh() }) {
                LazyColumn(
                    state = state, modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = Dock.bottomPadding(Playback.current != null && !Dock.continueShown)),
                ) {
                    val picksItem = { item("picks", "picks") { TopPicks(topPicks!!) { focus = it } } }
                    if (!mood) {
                        item("top", "top") { TopBar() }
                        // the last song, paused part-way (as after reopening the app): pick up from there
                        if (Playback.restored && Playback.current != null && Playback.clock.pos > 5_000) item("resume", "resume") { ResumeCard() }
                    }
                    if (!done || sections.isEmpty()) {
                        // while the feed loads: placeholders shaped like the top three it opens with
                        item("state", "state") {
                            Crossfade(HomeFeed.error, label = "home") { e ->
                                if (e != null) Failed(e) { HomeFeed.retry() } else HomeSkeleton(speedDial = !mood)
                            }
                        }
                    } else {
                        var n = 0
                        plan.items.forEachIndexed { k, (b, look) ->
                            if (k == plan.speedAt) picksItem()
                            when (b) {
                                is Shelf -> shelfItems(b, look ?: Look.AlbumCarousel, gen, n++)
                                Block.Moods -> {
                                    item("moods-h", "header") { SectionHeader("Moods") }
                                    item("moods", "moods") { MoodScenes(pick) }
                                }
                            }
                        }
                        if (plan.speedAt == plan.items.size) picksItem()
                    }
                }
            }
            if (!mood) CollapsedBar("Home", state) // a soft fade behind the status bar once content scrolls under it
        }
    }
}

/** One shelf: its heading, then its row in [look]. */
private fun androidx.compose.foundation.lazy.LazyListScope.shelfItems(x: Shelf, look: Look, gen: Int, n: Int) {
    val (i, s, name, line) = x
    val cards = s.cards
    val ranked = RANKED.containsMatchIn(s.title)
    item("$gen:h$i", "header") {
        Box(Modifier.arrive(n * 2)) {
            SectionHeader(name, strap = line, onMore = if (s.tracks.size > 4 || cards.size > 6) ({ Nav.open(Route.Shelf(name, s.tracks, s.cards)) }) else null)
        }
    }
    item("$gen:s$i", look) {
        Box(Modifier.arrive(n * 2 + 1)) {
            // new content (a re-deal, or dedupe settling) gets a fresh row from its start, not one kept scrolled by its old first item
            androidx.compose.runtime.key(look, s.tracks.firstOrNull()?.id, s.cards.firstOrNull()?.browseId) { when (look) {
                Look.QuickPicks -> SongPages(s, name, ranked)
                Look.QuickTiles -> QuickTiles(s, name)
                Look.FeatureList -> FeatureList(s, name, ranked)
                Look.Numerals -> Numerals(s, name)
                Look.VideoCarousel -> Videos(s, name)
                Look.ArtistCircles -> Artists(cards, 112.dp, label = true)
                Look.AlbumCarousel -> AlbumCarousel(s, name)
                Look.RecordShelf -> RecordShelf(s, name)
                Look.NamePosters -> NamePosters(cards)
                Look.Fanned -> Fanned(cards)
                Look.PinnedIntro -> PinnedIntro(cards)
                Look.MixStrips -> MixStrips(cards)
            } }
        }
    }
}

/** "Good evening, Vikas": by the phone's clock, with the account's first name when signed in. */
internal fun greeting(name: String?, hour: Int = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)): String {
    val part = when (hour) { in 5..11 -> "Good morning"; in 12..16 -> "Good afternoon"; in 17..21 -> "Good evening"; else -> "Good night" }
    val first = name?.trim()?.substringBefore(' ')?.takeIf { it.isNotEmpty() }
    return if (first != null) "$part, $first" else part
}

/** The top of Home: WeTune's mark at the start, the profile at the end. */
@Composable
private fun TopBar() = Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = statusTop() + 6.dp), verticalAlignment = Alignment.CenterVertically) {
    AppMark()
    // the greeting in two lines, so a long name never runs into the profile: the time of day small, the name large
    val name = Sync.account?.name?.trim()?.substringBefore(' ')?.takeIf { it.isNotEmpty() }
    Column(Modifier.padding(start = 8.dp, end = 8.dp).weight(1f)) {
        if (name != null) {
            Txt(greeting(null), type(13.sp, 500), color = WT.c.onSecondary)
            Txt(name, type(20.sp, 650, family = Outfit))
        } else Txt(greeting(null), type(20.sp, 650, family = Outfit))
    }
    ProfileButton()
}

private const val AUTO_MS = 4000L
private val PICK_GAP = 12.dp
private val PICK_PEEK = 80.dp // how much room the next card gets at the right edge
private val PICK_MAX = 340.dp

/** The front card's width: the screen less the margin, the gap and the peek, never past [PICK_MAX] (wide screens). */
@Composable
private fun pickSize(): androidx.compose.ui.unit.Dp = minOf(LocalConfiguration.current.screenWidthDp.dp - 16.dp - PICK_GAP - PICK_PEEK, PICK_MAX)

/**
 * Top picks (YouTube Music's Speed dial, in its own order) as gig tickets in two rows that scroll sideways, the second
 * set in a little: each the cover, a perforated tear, "ADMIT ONE · NO. n", title, who it's by, how often you've played it
 * here, and Play (Open for an album or playlist). Tap a ticket: a song plays the picks' songs from it, an album or
 * playlist opens; long-press a song for its menu. [onFocus]: the first ticket's cover (Home tints its backdrop with it).
 */
@Composable
private fun TopPicks(s: Section, onFocus: (String?) -> Unit) {
    val picks: List<Any> = remember(s) { s.ordered.ifEmpty { s.tracks }.take(20) }
    val songs = remember(picks) { picks.filterIsInstance<Track>() }
    LaunchedEffect(picks) { picks.firstOrNull()?.let { x -> onFocus(if (x is Track) x.art else (x as Card).art) } }
    val open = { x: Any -> if (x is Track) Playback.play(songs, songs.indexOf(x).coerceAtLeast(0), from = "Home" to s.title.ifEmpty { "Top picks" }) else Nav.open(Route.Collection(x as Card)) }
    Column(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 8.dp)) {
        SectionHeader(if (SPEED_DIAL.containsMatchIn(s.title)) "Speed dial" else "Top picks for you")
        Column(Modifier.fillMaxWidth().horizontalScroll(remember(HomeFeed.seed) { androidx.compose.foundation.ScrollState(0) }).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // three rows of equal tickets, dealt across them in order. The middle row slides out past the left edge and
            // opens with the end of one more ticket, cut off there: a play-all button that sets the rows off like bricks
            listOf(0, 1, 2).forEach { row ->
                Row(Modifier.offset(x = if (row == 1 && songs.isNotEmpty()) -STUB_HIDDEN else 0.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (row == 1 && songs.isNotEmpty()) PlayAllStub(art = Playback.current?.art ?: songs.first().art) { Playback.play(songs, 0, from = "Home" to s.title.ifEmpty { "Top picks" }) }
                    picks.withIndex().filter { it.index % 3 == row }.forEach { (i, x) ->
                        Ticket(x, i + 1, TICKET_W, Modifier.press(if (x is Track) x.title else (x as Card).title, onLongClick = { if (x is Track) TrackMenu.show(x) }) { open(x) })
                    }
                }
            }
        }
    }
}

private val TICKET_W = 244.dp
private val TICKET_H = 80.dp // 244 × 80: ref 7's 3:1, shorter for the 501dp phone
private val STUB_HIDDEN = 56.dp // how much of the play-all ticket sits off the left edge
private val STUB_SHOWN = 148.dp // how much of it shows: room for the button and "Play all"

/**
 * The end of a ticket cut off at the screen's edge: paper in the colour of the song playing (or the one to continue),
 * and a play mark, centred in the part that shows, that plays the picks in order.
 */
@Composable
private fun PlayAllStub(art: String?, onPlay: () -> Unit) = Box(
    Modifier.size(STUB_HIDDEN + STUB_SHOWN, TICKET_H).clip(RoundedCornerShape(14.dp)).background(ticketPaper(art))
        .press("Play Speed dial in order", shape = RoundedCornerShape(14.dp), onClick = onPlay),
) {
    TicketBackdrop(art)
    // what shows runs from the screen's edge (STUB_HIDDEN − the page margin into the card) to its end; the button
    // and its label sit centred in it
    val shownFrom = STUB_HIDDEN - 16.dp
    Row(
        Modifier.align(Alignment.CenterStart).padding(start = shownFrom).width(STUB_HIDDEN + STUB_SHOWN - shownFrom),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp).background(Color.White, CircleShape), contentAlignment = Alignment.Center) { PlayPauseIcon(false, Color.Black, 16.dp) }
        Txt("Play all", type(15.sp, 700, family = Outfit), color = Color.White)
    }
}
/**
 * A ticket's paper: the cover's own dominant colour (see [CoverTone]), darkened to a deep shade that still keeps its
 * colour, under white type. Dark grey while it loads or for a colourless cover.
 */
@Composable
internal fun ticketPaper(art: String?): Color {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val tone by androidx.compose.runtime.produceState<Int?>(CoverTone.cached(art), art) { value = CoverTone.of(ctx, art) }
    val target = tone?.let { CoverTone.paper(it) } ?: Color(0xFF26262A)
    return androidx.compose.animation.animateColorAsState(target, Motion.small(), label = "paper").value
}

/** One ticket: cover · tear · the stub's text, on paper in its cover's own deep tone with light ink. */
@Composable
private fun Ticket(x: Any, no: Int, width: androidx.compose.ui.unit.Dp, modifier: Modifier) {
    val t = x as? Track
    val title = t?.title ?: (x as Card).title
    val art = t?.art ?: (x as Card).art
    val by = clean(t?.artist ?: (x as Card).subtitle) // no durations or counts on a ticket
    val playing = t != null && Playback.current?.id == t.id && Playback.playing
    val paper = ticketPaper(art)
    Box(modifier.size(width, TICKET_H).clip(RoundedCornerShape(14.dp)).background(paper)) {
    TicketBackdrop(art)
    Row(Modifier.fillMaxSize()) {
        Artwork(art, TICKET_H, TICKET_H, androidx.compose.ui.graphics.RectangleShape, description = title)
        // the perforation: a dashed line down the tear
        Box(Modifier.fillMaxHeight().width(2.dp).drawBehind {
            val dash = 6.dp.toPx(); val gap = 4.dp.toPx()
            drawLine(Color.White.copy(alpha = 0.22f), Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), strokeWidth = size.width,
                pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(dash, gap)))
        })
        Column(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Column {
                Txt(title, type(16.sp, 700, family = Outfit), color = Color.White)
                if (by.isNotEmpty()) Txt(by, type(12.sp, 400), color = Color.White.copy(alpha = 0.7f))
            }
            // just a mark of what a tap does: play a song, open an album or playlist
            if (t != null) PlayPauseIcon(playing, Color.White.copy(alpha = 0.85f), 14.dp, Modifier.align(Alignment.End)) else Icon(Icons.Chevron, Color.White.copy(alpha = 0.85f), 14.dp, Modifier.align(Alignment.End))
        }
    }
    }
}

/**
 * Behind a ticket: Edge colour, the colour along the cover's right edge (the side that meets the tear) carried across
 * the ticket, so it reads as the artwork running on. Darkened just enough for white type, a touch deeper at the bottom.
 */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.TicketBackdrop(art: String?) {
    val tones = com.wetune.ui.player.coverColors(art) ?: return // corners: top-left, top-right, bottom-left, bottom-right, bottom
    val edge = androidx.compose.ui.graphics.lerp(tones[1], tones[3], 0.5f)
    val top = readable(androidx.compose.ui.graphics.lerp(edge, Color.Black, 0.3f))
    val bottom = androidx.compose.ui.graphics.lerp(top, Color.Black, 0.35f)
    val t by androidx.compose.animation.animateColorAsState(top, Motion.small(), label = "edgeTop")
    val bt by androidx.compose.animation.animateColorAsState(bottom, Motion.small(), label = "edgeBottom")
    Box(Modifier.matchParentSize().drawBehind { drawRect(Brush.verticalGradient(listOf(t, bt))) })
}

/** [c] darkened until white type reads well on it (luminance at most 0.16); dark colours are left as they are. */
private fun readable(c: Color): Color {
    var x = c
    while (x.luminance() > 0.16f) x = androidx.compose.ui.graphics.lerp(x, Color.Black, 0.15f)
    return x
}

/**
 * Home while the feed loads: the top three's shapes at their final sizes, in this deal's order (see [topOrder]), so the
 * top doesn't jump when they arrive. [speedDial]: Speed dial's tickets have a place (not in a mood's feed).
 */
@Composable
private fun HomeSkeleton(speedDial: Boolean) = Column {
    topOrder(HomeFeed.seed).forEach { look ->
        when (look) {
            null -> if (speedDial) Column(Modifier.padding(top = 6.dp, bottom = 8.dp)) {
                SectionHeader("…")
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    repeat(3) { row ->
                        Row(Modifier.offset(x = if (row == 1) -STUB_HIDDEN else 0.dp).horizontalScroll(rememberScrollState(), enabled = false), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (row == 1) Box(Modifier.size(STUB_HIDDEN + STUB_SHOWN, TICKET_H).shimmer(14.dp))
                            repeat(2) { Box(Modifier.size(TICKET_W, TICKET_H).shimmer(14.dp)) }
                        }
                    }
                }
            }
            Look.QuickPicks -> { SectionHeader("…"); repeat(4) { SkeletonRow() } }
            else -> {
                SectionHeader("…")
                Row(Modifier.horizontalScroll(rememberScrollState(), enabled = false).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    repeat(3) { Box(Modifier.size(180.dp, 226.dp).shimmer(14.dp)) }
                }
            }
        }
    }
}

/**
 * Moods as tall scenes, each the mood's own picture (the first cover in its feed, fetched once its scene is on screen)
 * with its word set big. Tap to tune Home to it.
 */
@Composable
private fun MoodScenes(pick: (YouTube.Chip?) -> Unit) {
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(HomeFeed.chips, key = { it.title }, contentType = { "scene" }) { m ->
            LaunchedEffect(m) { HomeFeed.preload(m) }
            Box(Modifier.size(170.dp, 228.dp).clip(RoundedCornerShape(18.dp)).background(WT.c.surface).press(m.title, scale = 0.97f, shape = RoundedCornerShape(18.dp)) { pick(m) }) {
                val art = HomeFeed.moodArt(m)
                Artwork(art, 170.dp, 228.dp, RoundedCornerShape(18.dp), hi = false)
                // legibility: a scrim rising from the bottom in the picture's own darkest colour, under white type
                val dark = com.wetune.ui.player.coverColors(art)?.minByOrNull { it.luminance() }?.let { androidx.compose.ui.graphics.lerp(it, Color.Black, 0.55f) } ?: Color.Black
                val scrim by androidx.compose.animation.animateColorAsState(dark, Motion.small(), label = "scrim")
                Box(Modifier.matchParentSize().drawBehind {
                    drawRect(Color.Black.copy(alpha = 0.12f))
                    drawRect(Brush.verticalGradient(0.3f to scrim.copy(alpha = 0f), 0.72f to scrim.copy(alpha = 0.78f), 1f to scrim.copy(alpha = 0.95f)))
                })
                Column(Modifier.align(Alignment.BottomStart).padding(14.dp)) {
                    Txt(m.title, MoodWord, color = Color.White, lines = 2)
                    val who = HomeFeed.moodArtists(m)
                    Txt(who, Type.sub, Modifier.padding(top = 4.dp), color = Color.White.copy(alpha = 0.9f))
                }
            }
        }
    }
}

private val MoodWord = type(32.sp, 700, family = Outfit).copy(lineHeight = 32.sp)

/**
 * The chosen mood, pinned under the logo row (the feed scrolls below it, never under it): one glass capsule with
 * the mood's picture and name, a quick switch to the next ones, and × to go back to all of Home.
 */
@Composable
private fun MoodCapsule(m: YouTube.Chip, pick: (YouTube.Chip?) -> Unit) {
    val c = WT.c
    val chips = HomeFeed.chips
    val next = chips.indexOf(m).let { i -> (1..2).mapNotNull { chips.getOrNull((i + it) % chips.size) }.filter { it != m } }
    Row(
        Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 8.dp).fillMaxWidth().height(64.dp)
            .glass(CircleShape).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Artwork(HomeFeed.moodArt(m), 48.dp, 48.dp, CircleShape, hi = false)
        Column(Modifier.weight(1f)) {
            Txt("MOOD", Type.caption, color = c.onSecondary)
            Txt(m.title, type(23.sp, 600, family = Outfit))
        }
        if (next.isNotEmpty()) Box(Modifier.height(44.dp).press("Switch to ${next.first().title}") { pick(next.first()) }, contentAlignment = Alignment.Center) {
            Txt(next.joinToString(" · ") { it.title } + " ›", Type.sub, color = c.onSecondary)
        }
        Box(Modifier.size(40.dp).clip(CircleShape).background(Color(0xFFF2F2F2)).press("Turn off ${m.title}", shape = CircleShape) { pick(null) }, contentAlignment = Alignment.Center) {
            Icon(Icons.Close, Color.Black, 14.dp)
        }
    }
}

/**
 * The rows a list shelf shows: its songs and its albums / playlists both (Not heard in a while mixes them; showing
 * only the songs once left it a single row), at most [max].
 */
internal fun listRows(s: Section, max: Int = 5): List<Any> = (s.tracks + s.cards).take(max)

/** [s] without the songs in [ids], unless that would leave it under [min] items: a de-dupe never guts a shelf. */
internal fun withoutSongs(s: Section, ids: Set<String>, min: Int = 4): Section {
    val kept = s.tracks.filter { it.id !in ids }
    return if (kept.size + s.cards.size >= min) s.copy(tracks = kept) else s
}

/**
 * Songs four to a page, pages swiped sideways and snapping into place; the next page peeks in at the edge. [ranked]:
 * a chart, so each row carries its place.
 */
@Composable
private fun SongPages(s: Section, from: String, ranked: Boolean) {
    // songs first, then albums / playlists / artists as rows (counts and durations left out)
    val rows: List<Any> = remember(s) { (s.tracks.take(20) + s.cards.take(20 - s.tracks.size.coerceAtMost(20)).map { it.copy(subtitle = clean(it.subtitle)) }) }
    val pages = rows.chunked(4)
    val row = rememberLazyListState()
    // the screen's width rather than BoxWithConstraints: no subcomposition for a row that scrolls with the page
    val pageW = LocalConfiguration.current.screenWidthDp.dp - 40.dp
    LazyRow(state = row, flingBehavior = rememberSnapFlingBehavior(row)) {
        items(pages.size, key = { it }, contentType = { "page" }) { p ->
            Column(Modifier.width(pageW)) {
                pages[p].forEachIndexed { j, x ->
                    if (x is Card) { CardRow(x) { Nav.open(Route.Collection(x)) }; return@forEachIndexed }
                    val t = x as Track
                    val play = { Playback.play(s.tracks, s.tracks.indexOf(t).coerceAtLeast(0), from = "Home" to from) }
                    // swipe off: a sideways slide here pages the shelf
                    if (!ranked) TrackRow(t, swipe = false, onClick = play)
                    else Row(verticalAlignment = Alignment.CenterVertically) {
                        Txt("${p * 4 + j + 1}", Type.title.copy(textAlign = TextAlign.End), Modifier.padding(start = 12.dp).width(26.dp), color = WT.c.onSecondary)
                        TrackRow(t, Modifier.weight(1f), swipe = false, onClick = play)
                    }
                }
            }
        }
    }
}

/** Music videos: wide 16:9 frames, played in place. */
@Composable
private fun Videos(s: Section, from: String) {
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        itemsIndexed(s.tracks, key = { _, t -> t.id }, contentType = { _, _ -> "video" }) { i, t ->
            Column(Modifier.width(300.dp).press(t.title, onLongClick = { TrackMenu.show(t) }) { Playback.play(s.tracks, i, from = "Home" to from) }) {
                AsyncImage(t.art, null, Modifier.size(300.dp, 169.dp).clip(RoundedCornerShape(12.dp)).background(WT.c.surface), contentScale = ContentScale.Crop)
                Spacer(Modifier.height(12.dp))
                Txt(t.title, ShelfTitle)
                Spacer(Modifier.height(3.dp))
                Txt(listOf(clean(t.artist), "Video").filter { it.isNotEmpty() }.joinToString(" · "), ShelfSub, color = WT.c.onSecondary)
            }
        }
    }
}

/** Artists: round portraits of [size] with the name centred under them; [label]: "Artist" under the name. */
@Composable
private fun Artists(cards: List<Card>, size: Dp = 96.dp, label: Boolean = false) {
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(if (label) 16.dp else 14.dp)) {
        items(cards, key = { it.browseId }, contentType = { "artist" }) { a ->
            Column(Modifier.width(size).press(a.title) { Nav.open(Route.Collection(a)) }, horizontalAlignment = Alignment.CenterHorizontally) {
                Cover(com.wetune.youtube.hiRes(a.art) ?: a.art, size, size / 2)
                Spacer(Modifier.height(if (label) 12.dp else 8.dp))
                Txt(a.title, (if (label) type(13.sp, 600) else Type.tile).copy(textAlign = TextAlign.Center), Modifier.fillMaxWidth())
                if (label) Txt("Artist", ShelfSub.copy(textAlign = TextAlign.Center), Modifier.fillMaxWidth().padding(top = 3.dp), color = WT.c.onSecondary)
            }
        }
    }
}


/** WeTune's mark, small, at the start of the header. */
@Composable
private fun AppMark() {
    Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
        // the launcher icon's own two layers, so the header badge always matches the app icon
        Box(Modifier.size(34.dp).clip(CircleShape), contentAlignment = Alignment.Center) {
            Image(painterResource(R.drawable.ic_launcher_background), null, Modifier.size(34.dp))
            Image(painterResource(R.drawable.ic_launcher_foreground), "WeTune", Modifier.size(34.dp))
        }
    }
}

/**
 * A row arriving with a fresh feed: rises 18dp and fades in, staggered by its place on screen. Rows composed later
 * (scrolled into view) are simply there, with no animation state at all; only the layer animates, never the layout.
 */
@Composable
private fun Modifier.arrive(order: Int): Modifier {
    val fresh = remember { System.currentTimeMillis() - HomeFeed.shownAt < 1200 && order < 14 }
    if (!fresh) return this
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) { delay(order * 55L); a.animateTo(1f, tween(460, easing = Motion.Decelerate)) }
    return graphicsLayer { alpha = a.value; translationY = (1f - a.value) * 18.dp.toPx() }
}

/** "Continue where you left off": the paused song, how far in it was, and a play button that resumes it there. */
@Composable
private fun ResumeCard() {
    val c = WT.c
    // while this card is on screen it takes the mini player's place (Dock.continueShown hides the mini player)
    DisposableEffect(Unit) { Dock.continueShown = true; onDispose { Dock.continueShown = false } }
    val t = Playback.current ?: return
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp)
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp).clip(shape).glass(shape)
            .press("Continue ${t.title}", shape = shape) { Playback.toggle() }.padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(t.art, 60.dp, 60.dp, RoundedCornerShape(12.dp), hi = false)
        // the label leads (it's what the card is for); the song under it, then where it stopped
        Column(Modifier.weight(1f).padding(start = 14.dp, end = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Txt("Continue where you left off", type(15.sp, 600), color = c.on)
            Txt(t.title, type(14.sp, 400), color = c.onSecondary)
            val from = Playback.from?.second?.let { " · $it" }.orEmpty()
            Txt("From ${com.wetune.ui.player.fmt(Playback.clock.pos)}$from", type(12.sp, 400), color = c.onTertiary)
        }
        Box(Modifier.size(48.dp).clip(androidx.compose.foundation.shape.CircleShape).background(c.primary), contentAlignment = Alignment.Center) {
            Icon(Icons.Play, c.onPrimary, 22.dp)
        }
    }
}
