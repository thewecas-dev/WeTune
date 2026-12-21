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
    private class Feed(val sections: List<Section>, val token: String?, val at: Long = System.currentTimeMillis())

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
        // kept for [FEED_TTL_MS]: an app left open for days loads Home (and so Moments' sources) afresh
        if (kept != null && !force && System.currentTimeMillis() - kept.at < FEED_TTL_MS) { if (sections !== kept.sections) show(kept); return fill(c) }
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
                val grown = Feed(f.sections + s, next, f.at)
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
    // the same picture comes at different sizes ("=w120-h120" / "=w544-h544", hqdefault / sddefault): compare the picture, not the link
    fun pic(url: String) = if ("/vi/" in url) url.substringBeforeLast('/') else url.substringBefore('=')
    val seen = candidates.flatMap { own -> own.map(::pic).distinct() }.groupingBy { it }.eachCount()
    val used = HashSet<String>()
    return candidates.map { own ->
        (own.firstOrNull { seen[pic(it)] == 1 } ?: own.firstOrNull { pic(it) !in used } ?: own.firstOrNull())?.also { used += pic(it) }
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
private const val FEED_TTL_MS = 6 * 3_600_000L // Home's cached feed: stale after this
// YouTube Music's Speed dial: what you play most. The app names it Speed dial; the API still calls it "Listen again"
private val SPEED_DIAL = Regex("speed dial|listen again", RegexOption.IGNORE_CASE)
/** The feed's real Speed dial shelf; "Listen again" (recent plays, no pins) only stands in when there is none. */
internal fun speedDialOf(all: List<Section>): Section? = all.filter { SPEED_DIAL.containsMatchIn(it.title) && it.ordered.isNotEmpty() }
    .let { c -> c.firstOrNull { it.title.contains("speed dial", ignoreCase = true) } ?: c.firstOrNull() }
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

// Speed dial's last tile count, kept across launches: the loading grid reserves exactly its rows, so nothing jumps
private val homePrefs by lazy { com.wetune.App.ctx.getSharedPreferences("home", android.content.Context.MODE_PRIVATE) }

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

