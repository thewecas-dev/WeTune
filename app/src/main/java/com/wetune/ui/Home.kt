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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.layout.layout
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
    // kept across launches, so the Moods card names its suggestion before the feed arrives
    var chips by mutableStateOf(homePrefs.getString("chips", "").orEmpty().lines().mapNotNull { l ->
        l.split('\t').takeIf { it.size == 2 && it[0].isNotBlank() }?.let { YouTube.Chip(it[0], it[1]) }
    }); private set
    /** The chip whose feed is shown; null = All. */
    var chip by mutableStateOf<YouTube.Chip?>(null); private set
    var error by mutableStateOf<String?>(null); private set
    var refreshing by mutableStateOf(false); private set
    /** Bumped each time a feed is shown: its rows animate in once, keyed by it. */
    var generation by mutableIntStateOf(0); private set
    /** When the current feed was shown (ms): rows only animate in shortly after, never when scrolled back into view. */
    var shownAt by mutableLongStateOf(0L); private set
    /** One "deal" of Home (Top picks' ranking, the resume card, the scroll reset): new on each app open and each pull to refresh. */
    var seed by mutableLongStateOf(System.nanoTime()); private set
    fun reroll() { seed = System.nanoTime() }
    /** "Continue where you left off" as dealt with [seed]: held for the deal, so it only leaves when [Resume.left] (its song played). */
    var resume by mutableStateOf<Resume?>(null)
    class Resume(val seed: Long, val track: Track, val pos: Long, val from: String?) {
        /** Its song was played: the card folds away and stays gone until the next deal. */
        var left by mutableStateOf(false)
    }
    var toppedFor = 0L // the seed Home last scrolled to the top for
    /** Home's scroll, for the session. */
    val list = androidx.compose.foundation.lazy.LazyListState()
    // by chip params ("" = All); state, so a mood's scene shows its art once its feed is in
    private val cache = androidx.compose.runtime.mutableStateMapOf<String, Feed>()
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
                    if (c == null && chipList.isNotEmpty() && chipList != chips) {
                        chips = chipList
                        homePrefs.edit().putString("chips", chipList.joinToString("\n") { it.title + "\t" + it.params }).apply()
                    }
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

    /** A mood's picture: the first cover in its feed (null until fetched). */
    fun moodArt(c: YouTube.Chip): String? = chips.indexOf(c).let { i ->
        // the moods' feeds open on the same shelves (the account's own picks), so their first covers are all alike
        if (i >= 0) distinctCovers(chips.map(::covers))[i] else covers(c).firstOrNull()
    }

    private val fetching = HashSet<String>()

    /** [c]'s first page into the cache without showing it (the Moods card's suggestion, then the row's dots), so its tap is instant. */
    fun prefetch(c: YouTube.Chip) = appScope.launch {
        val k = key(c)
        if (cache[k] != null || !fetching.add(k)) return@launch
        val who = cacheFor
        runCatching { withContext(Dispatchers.IO) { YouTube.home(c.params) } }
            .onSuccess { h -> if (cacheFor == who && cache[k] == null) cache[k] = Feed(h.sections, h.token) }
        fetching -= k
    }

    /** A few covers of [c]'s feed for the Moods card: the ones All doesn't show, when there are enough of those. */
    fun moodCovers(c: YouTube.Chip, n: Int): List<String> {
        val all = covers(c)
        val own = all - cache[""]?.sections.orEmpty().flatMap { s -> s.cards.mapNotNull { it.art } + s.tracks.mapNotNull { it.art } }.toSet()
        return (if (own.size >= n) own else all).take(n)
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
private val RANKED = Regex("trending|top|chart", RegexOption.IGNORE_CASE)
private val TOP_PICKS = Regex("quick picks", RegexOption.IGNORE_CASE)
// YouTube Music's Speed dial: what you play most. The app names it Speed dial; the API still calls it "Listen again"
private val SPEED_DIAL = Regex("speed dial|listen again", RegexOption.IGNORE_CASE)
/** The feed's real Speed dial shelf; "Listen again" (recent plays, no pins) only stands in when there is none. */
internal fun speedDialOf(all: List<Section>): Section? = all.filter { SPEED_DIAL.containsMatchIn(it.title) && it.ordered.isNotEmpty() }
    .let { c -> c.firstOrNull { it.title.contains("speed dial", ignoreCase = true) } ?: c.firstOrNull() }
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

/** How a shelf is laid out; each Home section always takes the one its content calls for (see [lookFor]). */
internal enum class Look { AlbumCarousel, QuickPicks, VideoCarousel, ArtistCircles }

/**
 * A shelf's one layout, by its content: only music videos in 16:9 frames (Video carousel), songs as song pages (Quick
 * picks; a chart's carry their place), artists as circles, albums / playlists as the album carousel. A mixed shelf
 * goes by what it holds more of.
 */
internal fun lookFor(s: Section, artists: Boolean = s.tracks.isEmpty() && s.cards.all(::isArtist)): Look {
    val t = s.tracks; val c = s.cards
    return when {
        c.isEmpty() && (s.wide || t.all { com.wetune.youtube.isVideoArt(it.art) }) -> Look.VideoCarousel
        c.isEmpty() -> Look.QuickPicks
        t.isEmpty() -> if (artists) Look.ArtistCircles else Look.AlbumCarousel
        else -> if (t.size > c.size) Look.QuickPicks else Look.AlbumCarousel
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

/** Speed dial's last resort: the feed's albums and playlists (else its songs) as tiles; null for an empty feed. */
internal fun anyPicks(all: List<Section>): Section? {
    val cards = all.flatMap { it.cards }.filterNot(::isArtist).distinctBy { it.browseId }.take(12)
    val picks: List<Any> = cards.ifEmpty { all.flatMap { it.tracks }.distinctBy { it.id }.take(12) }
    return if (picks.isEmpty()) null else Section("Top picks for you", picks.filterIsInstance<Track>(), picks.filterIsInstance<Card>(), ordered = picks)
}

/** The feed has a song shelf (songs, not videos or albums) that shows as song pages: see lookFor. */
internal fun hasSongShelf(all: List<Section>) = all.any { s -> s.cards.isEmpty() && lookFor(s) == Look.QuickPicks }

/** Home's shelves in feed order (no shuffle), each in the one layout its content takes ([look]). */
internal fun <T> planHome(blocks: List<T>, look: (T) -> Look): List<Pair<T, Look>> = blocks.map { it to look(it) }

private data class Shelf(val index: Int, val section: Section, val name: String, val line: String)

private fun shelf(i: Int, s: Section) = shelfName(s.title, s.strap, fallbackName(s)).let { (n, l) -> Shelf(i, s, n, l) }

private fun fallbackName(s: Section) = when {
    s.cards.isEmpty() && s.wide -> "Videos to watch"
    s.cards.isEmpty() -> if (RANKED.containsMatchIn(s.title)) "Top songs" else "Songs for you"
    s.tracks.isEmpty() && s.cards.all(::isArtist) -> "Artists to explore"
    s.cards.isNotEmpty() && s.cards.all { it.browseId.startsWith("MPRE") } -> "Albums to try"
    else -> "Playlists"
}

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
    // by the deal (seed), not each play: a tap must not re-rank Speed dial or bring a shelf in while the page is looked at
    val mine = remember(HomeFeed.seed, HomeFeed.history, ytPicks) {
        com.wetune.PlayStats.topPicks(HomeFeed.history, ytPicks?.tracks.orEmpty())
    }
    // first choice: YouTube Music's Speed dial (exactly what you play most, songs, albums and playlists as YouTube orders them)
    // YouTube's order untouched
    val speedRaw = if (mood) null else speedDialOf(sections)
    val speed = speedRaw?.copy(title = "Speed dial")
    // last resort, so Speed dial always has a place up top: the feed's own albums, playlists or songs
    val topPicks = if (mood) null else speed ?: (if (mine.size >= 5) Section("Top picks for you", mine, emptyList()) else ytPicks) ?: anyPicks(usable.map { it.value })
    // the account's library artists, the ones played most first (empty when signed out)
    val yours = remember(HomeFeed.seed, Sync.artists, HomeFeed.history) { // by the deal too, not each play
        rankArtists(Sync.artists, HomeFeed.history + Settings.recents().filterIsInstance<Track>()).take(20)
    }
    val trending = HomeFeed.trending
    // every section in feed order, each in the layout its content takes (see planHome)
    val plan = remember(usable, mood, yours, trending, topPicks) {
        val blocks = buildList<Shelf> {
            if (mood) {
                // a mood's shelves keep YouTube's own titles ("In the gym", "Cardio"): they say what the mood is
                usable.forEach { (i, s) -> add(shelf(i, s).let { it.copy(name = s.title.ifEmpty { it.name }, line = "") }) }
            } else {
                // YouTube's Quick picks stay a shelf (song pages) unless they are what Speed dial shows
                usable.filter { it.value !== topPicks && it.value !== speedRaw }.forEach { (i, s) ->
                    // YouTube's own names for Song mixes and Heard in Shorts
                    val own = SONG_MIXES.containsMatchIn(s.title) || SHORTS.containsMatchIn(s.title)
                    add(shelf(i, s).let { if (own) it.copy(name = s.title, line = "") else it })
                }
                if (yours.isNotEmpty()) add(Shelf(-1, Section("Your artists", emptyList(), yours), "Your artists", ""))
                if (trending.isNotEmpty()) {
                    val name = "Trending in " + java.util.Locale("", InnerTube.country).getDisplayCountry(java.util.Locale.ENGLISH).ifEmpty { "your country" }
                    add(Shelf(-2, Section(name, trending, emptyList()), name, ""))
                }
                // no song shelf at all: song pages from every song in the feed, so the page still has some
                val shelves = map { it.section }
                if (!hasSongShelf(shelves)) songsFrom(shelves)?.let { add(Shelf(-3, it, "Songs for you", "")) }
            }
        }
        val p = planHome(blocks) { b -> lookFor(b.section, artists = b.index == -1 || b.section.tracks.isEmpty() && b.section.cards.all(::isArtist)) }
        // each song, album, playlist or artist once on the page where it can be: Speed dial's tiles first, then section by section
        val seen = HashSet<String>()
        topPicks?.let { sd -> dialPicks(sd).let { d -> dedupe(sd.copy(tracks = d.filterIsInstance<Track>(), cards = d.filterIsInstance<Card>()), seen, min = 0) } }
        p.map { (b, look) -> b.copy(section = dedupe(b.section, seen)) to look }
    }
    val scope = rememberCoroutineScope()
    // picking or dropping a mood re-flows the page from the top
    val pick = { m: YouTube.Chip? -> HomeFeed.pick(m); scope.launch { state.animateScrollToItem(0) }; Unit }
    // the backdrop takes the chosen mood's picture, else the focused pick's cover, while Home shows
    var focus by remember { mutableStateOf<String?>(null) }
    val backdrop = if (chip != null) HomeFeed.moodArt(chip) else focus
    // "Continue where you left off", held for this deal: playing the song clears Playback.restored, which must not pull
    // the card out from under the page; it folds away itself (Resume.left) and comes back only with a new deal
    if (HomeFeed.resume?.seed != HomeFeed.seed) Playback.current?.takeIf { Playback.restored && Playback.clock.pos > 5_000 }?.let {
        HomeFeed.resume = HomeFeed.Resume(HomeFeed.seed, it, Playback.clock.pos, Playback.from?.second)
    }
    val resume = HomeFeed.resume?.takeIf { it.seed == HomeFeed.seed }
    SideEffect { AuraArt.art = backdrop }
    DisposableEffect(Unit) { onDispose { AuraArt.art = null } }
    // the Moods card's suggestion for the time of day: only its feed loads up front, so its tap is instant
    val suggested = suggestMood(HomeFeed.chips)
    LaunchedEffect(suggested) { suggested?.let { HomeFeed.prefetch(it) } }
    // the row's dots: the other moods' feeds, one at a time, once Home has settled
    LaunchedEffect(done && !mood) {
        if (!done || mood) return@LaunchedEffect
        delay(1500)
        HomeFeed.chips.forEach { HomeFeed.prefetch(it).join(); delay(400) }
    }
    // the Moods section holds its size from the first frame: a grey card while the moods aren't known yet
    val moodsShown = HomeFeed.chips.isNotEmpty() || (!done && HomeFeed.error == null)
    val loading = !done || sections.isEmpty()
    Box(Modifier.fillMaxSize()) {
        PullRefresh(HomeFeed.refreshing, onRefresh = { HomeFeed.refresh() }) {
            LazyColumn(
                state = state, modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = Dock.bottomPadding(Playback.current != null)),
            ) {
                item("top", "top") { TopBar() }
                if (!mood) {
                    // the last song, paused part-way (as after reopening the app): pick up from there
                    // once played it folds up as the mini player fades in below, so the page glides instead of jumping
                    resume?.let { r ->
                        item("resume", "resume") {
                            androidx.compose.animation.AnimatedVisibility(!r.left, exit = shrinkVertically(Motion.fold()) + fadeOut(Motion.small())) { ResumeCard(r) }
                        }
                    }
                    // Speed dial first (its placeholder grid while loading), then Moods
                    if (loading) { if (HomeFeed.error == null) item("dialSkel", "dialSkel") { DialSkeleton() } }
                    else topPicks?.let { tp -> item("picks", "picks") { TopPicks(tp) { focus = it } } }
                }
                // one item in both states: picking a mood glides it up to the top, where it is the mood's header
                if (moodsShown) item("moods", "moods") { Box(Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)) { MoodSection(suggested, pick) } }
                if (loading) {
                    // while the feed loads: placeholders shaped like the top it opens with
                    item("state", "state") {
                        Crossfade(HomeFeed.error, label = "home") { e ->
                            if (e != null) Failed(e) { HomeFeed.retry() } else HomeSkeleton()
                        }
                    }
                } else plan.forEachIndexed { n, (b, look) -> shelfItems(b, look, gen, n) }
            }
        }
        CollapsedBar("Home", state) // a soft fade behind the status bar once content scrolls under it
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
                Look.VideoCarousel -> Videos(s, name)
                Look.ArtistCircles -> Artists(cards, 112.dp, label = true)
                Look.AlbumCarousel -> AlbumCarousel(s, name)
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
private fun TopBar() = Row(Modifier.fillMaxWidth().padding(start = Space.m, end = Space.m, top = statusTop() + Space.s), verticalAlignment = Alignment.CenterVertically) {
    AppMark()
    // the greeting in two lines, so a long name never runs into the profile: the time of day small, the name large
    val name = Sync.account?.name?.trim()?.substringBefore(' ')?.takeIf { it.isNotEmpty() }
    Column(Modifier.padding(horizontal = Space.s).weight(1f)) {
        if (name != null) {
            Txt(greeting(null), type(TextSize.caption, 500), color = WT.c.onSecondary)
            Txt(name, type(TextSize.title, 650))
        } else Txt(greeting(null), type(TextSize.title, 650))
    }
    ProfileButton()
}

private const val DIAL_PAGE = 6 // 2 × 3 tiles a page
private val DIAL_TILE = 56.dp
private val DIAL_GAP = Space.s
private val DIAL_SHAPE = Radius.Container

// Speed dial's last tile count, kept across launches: the loading grid reserves exactly its rows, so nothing jumps
private val homePrefs by lazy { com.wetune.App.ctx.getSharedPreferences("home", android.content.Context.MODE_PRIVATE) }

/** What Speed dial shows: every tile, in YouTube's own order. */
private fun dialPicks(s: Section): List<Any> = s.ordered.ifEmpty { s.tracks }

/** Speed dial's pages: [DIAL_PAGE] tiles each, in order; the last holds what's left. */
internal fun <T> dialPages(items: List<T>): List<List<T>> = items.chunked(DIAL_PAGE)

/**
 * Top picks (YouTube Music's Speed dial, in its own order) as 2 × 3 pages of compact tiles, swiped sideways with the
 * next page peeking in: a 56dp cover and the title. Tap: a song plays with its radio, an album or playlist opens;
 * long-press a song for its menu. [onFocus]: the first tile's cover (Home tints its backdrop with it).
 */
@Composable
private fun TopPicks(s: Section, onFocus: (String?) -> Unit) {
    val picks = remember(s) { dialPicks(s) }
    val pages = remember(picks) { dialPages(picks) }
    LaunchedEffect(picks) { picks.firstOrNull()?.let { x -> onFocus(if (x is Track) x.art else (x as Card).art) } }
    LaunchedEffect(picks.size) { homePrefs.edit().putInt("dial_count", picks.size).apply() }
    val open = { x: Any -> if (x is Track) Playback.startRadio(x) else Nav.open(Route.Collection(x as Card)) }
    val tile: @Composable (Any, Modifier) -> Unit = { x, m ->
        val t = x as? Track
        val title = t?.title ?: (x as Card).title
        Row(
            m.height(DIAL_TILE).clip(DIAL_SHAPE).glass(DIAL_SHAPE)
                .press(title, shape = DIAL_SHAPE, onLongClick = t?.let { { TrackMenu.show(it) } }) { open(x) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Artwork(t?.art ?: (x as Card).art, DIAL_TILE, DIAL_TILE, androidx.compose.ui.graphics.RectangleShape, hi = false, description = title)
            Txt(title, Type.button, Modifier.padding(horizontal = Space.m))
        }
    }
    Column(Modifier.fillMaxWidth().padding(top = Space.xs, bottom = Space.s)) {
        SectionHeader(if (SPEED_DIAL.containsMatchIn(s.title)) "Speed dial" else "Top picks for you")
        if (pages.size <= 1) DialGrid(picks.size, Modifier.padding(horizontal = Space.l)) { i, m -> tile(picks[i], m) }
        else {
            val row = rememberLazyListState()
            // the screen's width rather than BoxWithConstraints (as SongPages): the next page peeks in by a gutter
            val pageW = (LocalConfiguration.current.screenWidthDp.dp - Space.l * 2 - Space.xl).let { if (com.wetune.ui.player.isWide()) minOf(it, 440.dp) else it }
            LazyRow(
                state = row, flingBehavior = rememberSnapFlingBehavior(row),
                contentPadding = PaddingValues(horizontal = Space.l), horizontalArrangement = Arrangement.spacedBy(DIAL_GAP),
            ) {
                items(pages.size, key = { it }, contentType = { "dialPage" }) { p ->
                    // every page as tall as a full one (blank cells), so a short last page doesn't move the page
                    DialGrid(pages[p].size, Modifier.width(pageW), slots = DIAL_PAGE) { i, m -> tile(pages[p][i], m) }
                }
            }
        }
    }
}

/**
 * Speed dial's grid: [n] cells two to a row, each drawn by [cell] with its weighted modifier; [slots] (at least [n])
 * keeps room for blank cells, so the grid is as tall as that many.
 */
@Composable
private fun DialGrid(n: Int, modifier: Modifier, slots: Int = n, cell: @Composable (Int, Modifier) -> Unit) =
    Column(modifier, verticalArrangement = Arrangement.spacedBy(DIAL_GAP)) {
        (0 until maxOf(n, slots)).chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(DIAL_GAP)) {
                pair.forEach { if (it < n) cell(it, Modifier.weight(1f)) else Spacer(Modifier.weight(1f).height(DIAL_TILE)) }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }

/** Speed dial while the feed loads: one page of its grid, as many tiles as it had last time, so the top doesn't jump when they arrive. */
@Composable
private fun DialSkeleton() {
    val dial = remember { homePrefs.getInt("dial_count", DIAL_PAGE).coerceAtMost(DIAL_PAGE) }
    if (dial > 0) Column(Modifier.padding(top = Space.xs, bottom = Space.s)) {
        SectionHeader("…")
        DialGrid(dial, Modifier.padding(horizontal = Space.l)) { _, m -> Box(m.height(DIAL_TILE).shimmer(Radius.container)) }
    }
}

/** The shelves while the feed loads: a page of songs at their final sizes. */
@Composable
private fun HomeSkeleton() = Column {
    SectionHeader("…")
    repeat(4) { SkeletonRow() }
}

/**
 * The mood YouTube offers that suits [hour]: the first chip named like the time of day's choices, in their order
 * (morning: Energize; working hours: Focus; evening: Chill; late night: Sleep); else the first mood. Null: no moods.
 */
internal fun suggestMood(chips: List<YouTube.Chip>, hour: Int = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)): YouTube.Chip? {
    val wanted = when (hour) {
        in 5..9 -> listOf("energize", "workout", "commute", "feel good")
        in 10..16 -> listOf("focus", "feel good", "energize", "commute")
        in 17..21 -> listOf("chill", "relax", "feel good", "romance", "party")
        else -> listOf("sleep", "chill", "relax", "romance")
    }
    return wanted.firstNotNullOfOrNull { w -> chips.firstOrNull { it.title.contains(w, ignoreCase = true) } } ?: chips.firstOrNull()
}

/** "Tuesday evening": the card's small line, by the phone's clock. */
internal fun dayPart(cal: java.util.Calendar = java.util.Calendar.getInstance()): String {
    val part = when (cal.get(java.util.Calendar.HOUR_OF_DAY)) { in 5..11 -> "morning"; in 12..16 -> "afternoon"; in 17..21 -> "evening"; else -> "night" }
    return cal.getDisplayName(java.util.Calendar.DAY_OF_WEEK, java.util.Calendar.LONG, java.util.Locale.ENGLISH) + " " + part
}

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
    // (sideways: pages of a phone's width, two or more side by side)
    val pageW = (LocalConfiguration.current.screenWidthDp.dp - 40.dp).let { if (com.wetune.ui.player.isWide()) minOf(it, 440.dp) else it }
    LazyRow(state = row, flingBehavior = rememberSnapFlingBehavior(row)) {
        items(pages.size, key = { it }, contentType = { "page" }) { p ->
            Column(Modifier.width(pageW)) {
                pages[p].forEachIndexed { j, x ->
                    if (x is Card) { CardRow(x) { Nav.open(Route.Collection(x)) }; return@forEachIndexed }
                    val t = x as Track
                    val play = { Playback.startRadio(t) }
                    // swipe off: a sideways slide here pages the shelf
                    if (!ranked) TrackRow(t, swipe = false, onClick = play)
                    else Row(verticalAlignment = Alignment.CenterVertically) {
                        Txt("${p * 4 + j + 1}", Type.title.copy(textAlign = TextAlign.End), Modifier.padding(start = Space.m).width(26.dp), color = WT.c.onSecondary)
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
    LazyRow(contentPadding = PaddingValues(horizontal = Space.l), horizontalArrangement = Arrangement.spacedBy(Space.l)) {
        itemsIndexed(s.tracks, key = { _, t -> t.id }, contentType = { _, _ -> "video" }) { i, t ->
            Column(Modifier.width(300.dp).press(t.title, onLongClick = { TrackMenu.show(t) }) { Playback.startRadio(t) }) {
                AsyncImage(t.art, null, Modifier.size(300.dp, 169.dp).clip(Radius.Container).background(WT.c.surface), contentScale = ContentScale.Crop)
                Spacer(Modifier.height(Space.m))
                Txt(t.title, Type.button)
                Spacer(Modifier.height(Space.xs))
                Txt(listOf(clean(t.artist), "Video").filter { it.isNotEmpty() }.joinToString(" · "), Type.sub, color = WT.c.onSecondary)
            }
        }
    }
}

/** Artists: round portraits of [size] with the name centred under them; [label]: "Artist" under the name. */
@Composable
private fun Artists(cards: List<Card>, size: Dp = 96.dp, label: Boolean = false) {
    LazyRow(contentPadding = PaddingValues(horizontal = Space.l), horizontalArrangement = Arrangement.spacedBy(if (label) Space.l else Space.m)) {
        items(cards, key = { it.browseId }, contentType = { "artist" }) { a ->
            Column(Modifier.width(size).press(a.title) { Nav.open(Route.Collection(a)) }, horizontalAlignment = Alignment.CenterHorizontally) {
                Cover(com.wetune.youtube.hiRes(a.art) ?: a.art, size, size / 2)
                Spacer(Modifier.height(if (label) Space.m else Space.s))
                Txt(a.title, (if (label) Type.caption else Type.row).copy(textAlign = TextAlign.Center), Modifier.fillMaxWidth())
                if (label) Txt("Artist", Type.sub.copy(textAlign = TextAlign.Center), Modifier.fillMaxWidth().padding(top = Space.xs), color = WT.c.onSecondary)
            }
        }
    }
}


/** WeTune's mark, small, at the start of the header. */
@Composable
private fun AppMark() {
    Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
        // the launcher icon's own two layers, so the header badge always matches the app icon
        Box(Modifier.size(34.dp).clip(Radius.Small), contentAlignment = Alignment.Center) {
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
private fun ResumeCard(r: HomeFeed.Resume) {
    val c = WT.c
    val t = r.track
    val mine = Playback.current?.id == t.id
    // until its song plays the card stands in for that song's mini player (Dock.continueShown); then it leaves, and the
    // mini player fades in as it folds (same frame). Another song loaded: the mini player shows for that one
    val stand = mine && !r.left
    DisposableEffect(stand) { Dock.continueShown = stand; onDispose { Dock.continueShown = false } }
    // played from anywhere (this card, the notification, a headset): the card leaves
    LaunchedEffect(mine && Playback.playing) { if (mine && Playback.playing) r.left = true }
    val shape = Radius.Container
    Row(
        Modifier.fillMaxWidth().padding(start = Space.l, end = Space.l, top = Space.m, bottom = Space.s).clip(shape).glass(shape)
            // shortcut: once another song has replaced it, a tap plays it from the start, not from r.pos
            .press("Continue ${t.title}", shape = shape) {
                if (mine) Playback.toggle() else Playback.play(listOf(t), 0, from = r.from?.let { "Home" to it })
                r.left = true // at once, not after buffering
            }.padding(Space.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(t.art, 60.dp, 60.dp, Radius.shape(Radius.inner(Radius.container, Space.m)), hi = false)
        // the label leads (it's what the card is for); the song under it, then where it stopped
        Column(Modifier.weight(1f).padding(horizontal = Space.m), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            Txt("Continue where you left off", Type.button, color = c.on)
            Txt(t.title, Type.body, color = c.onSecondary)
            val from = r.from?.let { " · $it" }.orEmpty()
            Txt("From ${com.wetune.ui.player.fmt(r.pos)}$from", Type.sub, color = c.onTertiary)
        }
        // play / pause: the card shows its song playing rather than leaving
        Box(Modifier.size(Rows.target).clip(Radius.Control).background(c.primary), contentAlignment = Alignment.Center) {
            PlayPauseIcon(mine && Playback.playing, c.onPrimary, 22.dp)
        }
    }
}
