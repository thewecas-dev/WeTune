package com.wetune.youtube

import coil3.getExtra
import com.wetune.objects
import com.wetune.sources.Artist
import com.wetune.sources.Card
import com.wetune.sources.Track
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject

// InnerTube responses are deeply nested and change often, so instead of fixed paths we
// search the tree for the renderer objects we understand.

internal const val ROW = "musicResponsiveListItemRenderer"
internal const val CARD = "musicTwoRowItemRenderer"
internal const val PANEL = "playlistPanelVideoRenderer"
internal const val CAROUSEL = "musicCarouselShelfRenderer"
internal const val SHELF = "musicShelfRenderer"
internal const val MULTI = "musicMultiRowListItemRenderer" // a podcast episode

internal val LABELS = setOf("Song", "Video", "Album", "Single", "EP", "Playlist", "Artist", "Episode", "Podcast", "Profile")
private val DURATION = Regex("^(\\d+:)?\\d+:\\d{2}$")
private val YEAR = Regex("^\\d{4}$")

/** Depth-first in document order; does not descend into a match. */
fun findAll(node: Any?, keys: Set<String>, out: MutableList<Pair<String, JSONObject>> = mutableListOf()): List<Pair<String, JSONObject>> {
    when (node) {
        is JSONObject -> for (k in node.keys()) {
            val v = node.opt(k)
            if (k in keys && v is JSONObject) out += k to v else findAll(v, keys, out)
        }
        is JSONArray -> for (i in 0 until node.length()) findAll(node.opt(i), keys, out)
    }
    return out
}

fun findFirst(node: Any?, key: String): Any? {
    when (node) {
        is JSONObject -> {
            node.opt(key)?.let { return it }
            for (k in node.keys()) findFirst(node.opt(k), key)?.let { return it }
        }
        is JSONArray -> for (i in 0 until node.length()) findFirst(node.opt(i), key)?.let { return it }
    }
    return null
}

internal fun JSONObject?.runs(): List<JSONObject> = this?.optJSONArray("runs").objects()
internal fun JSONObject?.text(): String = runs().joinToString("") { it.optString("text") }
private fun JSONObject.obj(vararg path: String): JSONObject? = path.fold(this as JSONObject?) { o, k -> o?.optJSONObject(k) }
private fun String?.nonEmpty() = this?.ifEmpty { null }

fun thumbnail(node: Any?): String? {
    val arr = findFirst(node, "thumbnails") as? JSONArray ?: return null
    val url = arr.objects().lastOrNull()?.optString("url").nonEmpty() ?: return null
    val big = url.replace(Regex("=w\\d+-h\\d+"), "=w544-h544")
    return if (big.startsWith("//")) "https:$big" else big
}

fun parseDuration(s: String): Long = s.split(':').fold(0L) { acc, p -> acc * 60 + (p.toLongOrNull() ?: 0) } * 1000

private fun pageType(run: JSONObject) = run.obj(
    "navigationEndpoint", "browseEndpoint", "browseEndpointContextSupportedConfigs", "browseEndpointContextMusicConfig"
)?.optString("pageType")

private fun segments(runs: List<JSONObject>) =
    runs.joinToString("") { it.optString("text") }.split(" • ").map { it.trim() }.filter { it.isNotEmpty() }

private val STAT = Regex(".*\\b(plays|views|subscribers|monthly audience|songs)$", RegexOption.IGNORE_CASE)

private val COUNT = Regex("\\d[\\d.,]*[KMB]? (plays?|views?)", RegexOption.IGNORE_CASE)

/** [s] when it is a play or view count ("1.2B plays", "145M views"), else "": "0 plays" is none. */
fun countOf(s: String): String = s.takeIf { COUNT.matches(it) && it.substringBefore(' ').any { c -> c in '1'..'9' } }.orEmpty()

private fun countIn(segs: List<String>) = segs.firstNotNullOfOrNull { countOf(it).nonEmpty() }.orEmpty()

fun subtitleArtist(subtitle: String): String = subtitle.split(" • ").map { it.trim() }.firstOrNull {
    it.isNotEmpty() && it !in LABELS && !YEAR.matches(it) && !DURATION.matches(it) && !STAT.matches(it)
}.orEmpty()

private val ARTIST_SEPARATORS = arrayOf(", ", " & ", " feat. ", " ft. ")

/**
 * All of a song's artists, in order, each with its page when YouTube links it. YouTube links only some of them
 * ("Sachin-Jigar, Ed Sheeran, Arijit Singh & Madhubanti Bagchi" links two), so the whole artist part of the line is
 * used — the " • " segment holding the first linked artist. A linked run is one artist even with "&" in its name.
 */
fun artistsOf(runs: List<JSONObject>, segs: List<String> = segments(runs)): List<Artist> {
    fun linked(r: JSONObject) = pageType(r) == "MUSIC_PAGE_TYPE_ARTIST"
    if (runs.none(::linked)) return subtitleArtist(segs.joinToString(" • ")).nonEmpty()?.let { listOf(Artist(it)) }.orEmpty()
    val out = mutableListOf<Artist>()
    var plain = "" // unlinked text since the last linked run: names and separators
    var found = false
    fun flush() { plain.split(*ARTIST_SEPARATORS).map { it.trim() }.filter { it.isNotEmpty() }.forEach { out += Artist(it) }; plain = "" }
    for (r in runs) {
        val text = r.optString("text")
        if (linked(r)) { flush(); found = true; out += Artist(text.trim(), r.obj("navigationEndpoint", "browseEndpoint")?.optString("browseId").nonEmpty()); continue }
        val pieces = text.split(" • ")
        plain += pieces.first()
        if (pieces.size > 1) { if (found) break; out.clear(); plain = pieces.last() } // a new segment: drop the one before
    }
    flush()
    return out.distinctBy { it.name }
}

/** [artistsOf]'s names joined ("A, B, C"): the single-string artist every caller uses. */
fun artistOf(runs: List<JSONObject>, segs: List<String> = segments(runs)): String = artistsOf(runs, segs).names()

private fun List<Artist>.names() = joinToString(", ") { it.name }

private fun albumOf(runs: List<JSONObject>) =
    runs.firstOrNull { pageType(it) == "MUSIC_PAGE_TYPE_ALBUM" }?.optString("text").orEmpty()

fun parseRow(r: JSONObject): Any? {
    val flex = r.optJSONArray("flexColumns").objects().map { it.obj("musicResponsiveListItemFlexColumnRenderer", "text").runs() }
    val first = flex.firstOrNull()?.firstOrNull() ?: return null
    val title = first.optString("text").nonEmpty() ?: return null
    // columns have no separator between them: a " • " run marks each edge, so an artist never runs into the plays or album column
    val rest = flex.drop(1).flatMapIndexed { i, col -> if (i == 0) col else listOf(JSONObject().put("text", " • ")) + col }
    val segs = flex.drop(1).flatMap { segments(it) } // per column: columns have no separator between them
    val art = thumbnail(r.optJSONObject("thumbnail"))
    r.obj("navigationEndpoint", "browseEndpoint")?.optString("browseId").nonEmpty()?.let {
        return Card(it, title, segs.joinToString(" • "), art)
    }
    val videoId = r.obj("playlistItemData")?.optString("videoId").nonEmpty()
        ?: first.obj("navigationEndpoint", "watchEndpoint")?.optString("videoId").nonEmpty()
        ?: (findFirst(r.optJSONObject("overlay"), "watchEndpoint") as? JSONObject)?.optString("videoId").nonEmpty()
        ?: return null
    val fixed = r.optJSONArray("fixedColumns").objects()
        .flatMap { it.obj("musicResponsiveListItemFixedColumnRenderer", "text").runs() }.map { it.optString("text").trim() }
    val duration = (fixed + segs).firstOrNull { DURATION.matches(it) }
    val by = artistsOf(rest, segs)
    return Track(
        "yt", videoId, title, by.names(), albumOf(rest), art,
        duration?.let(::parseDuration) ?: 0,
        r.obj("playlistItemData")?.optString("playlistSetVideoId").nonEmpty(),
        countIn(segs),
        by,
        r.optJSONObject("index").text().trim().toIntOrNull() ?: 0,
    )
}

/** An unfiltered search's Top result card: a [Track] (song or video) or a [Card] (album, artist, playlist); null when there's none. */
fun topResult(root: Any?): Any? {
    val c = findFirst(root, "musicCardShelfRenderer") as? JSONObject ?: return null
    val title = c.optJSONObject("title").runs().firstOrNull() ?: return null
    val sub = c.optJSONObject("subtitle").runs()
    val segs = segments(sub)
    val art = thumbnail(c.optJSONObject("thumbnail"))
    title.obj("navigationEndpoint", "watchEndpoint")?.optString("videoId").nonEmpty()?.let {
        val duration = segs.firstOrNull { s -> DURATION.matches(s) }?.let(::parseDuration) ?: 0
        val by = artistsOf(sub, segs)
        return Track("yt", it, title.optString("text"), by.names(), albumOf(sub), art, duration, views = countIn(segs), artists = by)
    }
    return title.obj("navigationEndpoint", "browseEndpoint")?.optString("browseId").nonEmpty()?.let { Card(it, title.optString("text"), segs.joinToString(" • "), art) }
}

/** The query YouTube searched instead when it fixed the spelling ("Showing results for …"), or null. */
fun correctedQuery(root: Any?): String? =
    (findFirst(root, "showingResultsForRenderer") as? JSONObject)?.obj("correctedQueryEndpoint", "searchEndpoint")?.optString("query").nonEmpty()

private val ENDPOINTS = listOf("watchEndpoint", "browseEndpoint", "watchPlaylistEndpoint")
private val LIST_KINDS = listOf("Playlist", "Mix", "Album", "Radio", "EP", "Single")

fun parseCard(c: JSONObject): Any? {
    val title = c.optJSONObject("title").text().nonEmpty() ?: return null
    val sub = c.optJSONObject("subtitle").runs()
    val art = thumbnail(c.optJSONObject("thumbnailRenderer") ?: c.optJSONObject("thumbnail"))
    // the tile's own link, else its overlay's play button or its thumbnail's (some Speed dial tiles carry only those)
    val links = listOf(c.opt("navigationEndpoint"), findFirst(c.opt("thumbnailOverlay") ?: c.opt("overlay"), "playNavigationEndpoint"),
        findFirst(c.opt("thumbnailRenderer") ?: c.opt("thumbnail"), "navigationEndpoint"))
        .filterIsInstance<JSONObject>().filter { n -> ENDPOINTS.any(n::has) }
    val segs = segments(sub)
    // a page link anywhere wins over a play button: a playlist tile's play button is a watchEndpoint on its first song
    links.firstNotNullOfOrNull { it.obj("browseEndpoint")?.optString("browseId").nonEmpty() }?.let { return Card(it, title, segs.joinToString(" • "), art) }
    val nav = links.firstOrNull() ?: return null
    nav.obj("watchEndpoint")?.let { w ->
        val list = w.optString("playlistId").nonEmpty()
        // a playlist, mix or album that only carries "play its first song": keep the list, not the song
        if (list != null && segs.firstOrNull()?.let { s -> LIST_KINDS.any { s.equals(it, ignoreCase = true) } } == true)
            return Card("VL$list", title, segs.joinToString(" • "), art)
        w.optString("videoId").nonEmpty()?.let {
            // a length only when the subtitle carries one (Speed dial's tiles mostly don't)
            val len = segs.firstOrNull { s -> DURATION.matches(s) }?.let(::parseDuration) ?: 0
            val by = artistsOf(sub)
            return Track("yt", it, title, by.names(), "", art, len, views = countIn(segs), artists = by)
        }
    }
    // a mix or playlist tile that plays straight away: a playlist card; radio ids (RDAMVM…, RDEM…) have no page, so
    // opening one plays it through `next` instead (Playback.playMix)
    nav.obj("watchPlaylistEndpoint")?.optString("playlistId").nonEmpty()?.let { return Card("VL$it", title, segments(sub).joinToString(" • "), art) }
    return null
}

/** "31 min", "3 hr 16 min", "45 sec" or "1:02:03" in ms (0 when it's none of these). */
fun episodeLength(s: String): Long {
    if (DURATION.matches(s)) return parseDuration(s)
    fun n(unit: String) = Regex("(\\d+)\\s*$unit").find(s)?.groupValues?.get(1)?.toLong() ?: 0
    return ((n("hr") * 60 + n("min")) * 60 + n("sec")) * 1000
}

/**
 * A podcast episode (a show's page, the Podcasts feed): it plays as a track, the show as its artist.
 * shortcut: its "2d ago · 31 min" line rides in [Track.album] (rows show it there); give episodes their own field if they get more UI.
 */
fun parseEpisode(r: JSONObject): Track? {
    val id = r.obj("onTap", "watchEndpoint")?.optString("videoId").nonEmpty()
        ?: (findFirst(r.opt("overlay"), "watchEndpoint") as? JSONObject)?.optString("videoId").nonEmpty() ?: return null
    val title = r.optJSONObject("title").text().nonEmpty() ?: return null
    val show = r.optJSONObject("secondTitle").text()
    val len = segments(r.obj("playbackProgress", "musicPlaybackProgressRenderer", "durationText").runs()).firstOrNull().orEmpty()
    val sub = segments(r.optJSONObject("subtitle").runs())
    val views = sub.firstOrNull { it.endsWith(" views", ignoreCase = true) }.orEmpty()
    val line = listOf(sub.lastOrNull { it != views }.orEmpty(), len).filter { it.isNotEmpty() }.joinToString(" · ")
    return Track("yt", id, title, show, line, thumbnail(r.optJSONObject("thumbnail")), episodeLength(len), views = views,
        artists = if (show.isEmpty()) emptyList() else listOf(Artist(show)))
}

fun parsePanel(p: JSONObject): Track? {
    val id = p.optString("videoId").nonEmpty() ?: return null
    val byline = p.optJSONObject("longBylineText").runs()
    val len = p.optJSONObject("lengthText").text()
    val by = artistsOf(byline)
    return Track(
        "yt", id, p.optJSONObject("title").text(), by.names(), albumOf(byline),
        thumbnail(p.optJSONObject("thumbnail")), if (DURATION.matches(len)) parseDuration(len) else 0,
        views = countIn(segments(byline)), artists = by,
    )
}

data class Items(val tracks: List<Track>, val cards: List<Card>)

fun items(node: Any?, keys: Set<String> = setOf(ROW, CARD, PANEL, MULTI)): Items {
    val parsed = findAll(node, keys).mapNotNull { (k, o) ->
        when (k) {
            ROW -> parseRow(o)
            CARD -> parseCard(o)
            PANEL -> parsePanel(o)
            MULTI -> parseEpisode(o)
            else -> null
        }
    }
    return Items(parsed.filterIsInstance<Track>().distinctBy { it.id }, parsed.filterIsInstance<Card>().distinctBy { it.browseId })
}

/**
 * A shelf of a feed. [strap]: the small line YouTube sets above some titles ("SIMILAR TO"); [wide]: 16:9 items (music
 * videos); [ordered]: its songs and cards together in YouTube's own order (Speed dial mixes songs, albums, playlists).
 */
data class Section(val title: String, val tracks: List<Track>, val cards: List<Card>, val strap: String = "", val wide: Boolean = false, val ordered: List<Any> = emptyList())

internal const val GRID = "gridRenderer" // Speed dial comes as a grid, not a carousel

fun sections(root: Any?): List<Section> = findAll(root, setOf(CAROUSEL, SHELF, GRID)).mapNotNull { (_, s) ->
    val title = (s.optJSONObject("header")?.let { findFirst(it, "title") } as? JSONObject).text()
        .ifEmpty { s.optJSONObject("title").text() }
    val contents = s.optJSONArray("contents") ?: s.optJSONArray("items")
    val it = items(contents)
    val strap = (s.optJSONObject("header")?.let { findFirst(it, "strapline") } as? JSONObject).text()
    val wide = findFirst(contents, "aspectRatio") == "MUSIC_TWO_ROW_ITEM_THUMBNAIL_ASPECT_RATIO_RECTANGLE_16_9"
    // each tile in order; a tile in a renderer we don't know by name is read like a two-row card
    val ordered = contents.objects().flatMap { e ->
        findAll(e, setOf(ROW, CARD, PANEL, MULTI)).ifEmpty { e.keys().asSequence().mapNotNull { k -> (e.opt(k) as? JSONObject)?.let { k to it } }.toList() }
    }.mapNotNull { (k, o) -> when (k) { ROW -> parseRow(o); PANEL -> parsePanel(o); MULTI -> parseEpisode(o); else -> parseCard(o) } }
        .distinctBy { x -> if (x is Track) "t:" + x.id else "c:" + (x as Card).browseId }
    val tracks = it.tracks.ifEmpty { ordered.filterIsInstance<Track>() }
    val cards = it.cards.ifEmpty { ordered.filterIsInstance<Card>() }
    if (tracks.isEmpty() && cards.isEmpty()) null else Section(title, tracks, cards, strap, wide, ordered)
}

fun continuation(node: Any?): String? =
    (findFirst(node, "continuationCommand") as? JSONObject)?.optString("token").nonEmpty()
        ?: (findFirst(node, "nextContinuationData") as? JSONObject)?.optString("continuation").nonEmpty()

/**
 * The artist and album pages a song links to, from its byline in YouTube's queue data (artists first, then the album).
 * Only names YouTube links come back; the rest have no page to open.
 */
fun pageLinks(byline: List<JSONObject>): List<Card> = byline.mapNotNull { r ->
    val id = r.obj("navigationEndpoint", "browseEndpoint")?.optString("browseId")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
    when (pageType(r)) {
        "MUSIC_PAGE_TYPE_ARTIST" -> Card(id, r.optString("text"), "Artist", null)
        "MUSIC_PAGE_TYPE_ALBUM" -> Card(id, r.optString("text"), "Album", null)
        else -> null
    }
}.sortedBy { it.subtitle != "Artist" }

/** The mood / genre chips at the top of a Home page, each with the browse params of its feed. */
fun homeChips(root: Any?): List<YouTube.Chip> = findAll(root, setOf("chipCloudChipRenderer")).mapNotNull { (_, c) ->
    val p = c.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")?.optString("params")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
    c.optJSONObject("text").text().takeIf { it.isNotBlank() }?.let { YouTube.Chip(it, p) }
}.distinctBy { it.title }.filterNot { it.title.equals("Podcasts", ignoreCase = true) } // a music app: no podcast feed

/** Explore's mood & genre buttons ("Chill", "Bhojpuri"…), each with the params of its playlists page. */
fun moodButtons(root: Any?): List<YouTube.Chip> = findAll(root, setOf("musicNavigationButtonRenderer")).mapNotNull { (_, b) ->
    val e = b.obj("clickCommand", "browseEndpoint")?.takeIf { it.optString("browseId") == "FEmusic_moods_and_genres_category" } ?: return@mapNotNull null
    val p = e.optString("params").nonEmpty() ?: return@mapNotNull null
    b.optJSONObject("buttonText").text().nonEmpty()?.let { YouTube.Chip(it, p, MOOD_CATEGORY) }
}.distinctBy { it.title }

private const val MOOD_CATEGORY = "FEmusic_moods_and_genres_category"

/** Moods & genres, all of them (FEmusic_moods_and_genres): each group's title ("Moods & moments", "Genres") and its buttons. */
fun moodGroups(root: Any?): List<Pair<String, List<YouTube.Chip>>> = findAll(root, setOf(GRID)).mapNotNull { (_, g) ->
    moodButtons(g).takeIf { it.isNotEmpty() }?.let { (findFirst(g.opt("header"), "title") as? JSONObject).text() to it }
}

/** Explore's top buttons ("New releases", "Charts", "Moods & genres", "Podcasts"), each a browse page of its own. */
fun exploreLinks(root: Any?): List<YouTube.Chip> = findAll(root, setOf("musicNavigationButtonRenderer")).mapNotNull { (_, b) ->
    val e = b.obj("clickCommand", "browseEndpoint") ?: return@mapNotNull null
    val id = e.optString("browseId").takeIf { it.startsWith("FEmusic_") && it != MOOD_CATEGORY } ?: return@mapNotNull null
    b.optJSONObject("buttonText").text().nonEmpty()?.let { YouTube.Chip(it, e.optString("params"), id) }
}.distinctBy { it.browseId }

/**
 * The same artwork at full size for big displays like Now Playing; lists keep the lighter default. Covers: 1200 px.
 * A video's frame (i.ytimg.com): the largest size, maxresdefault (1280×720); [ArtFallback] steps down when it's missing.
 * Google covers (lh3 / ggpht): the size part goes to 1200, crop flags kept. JioSaavn: 500×500, its largest.
 * Subsonic: the server's resize asks for 1200. Anything else (local files, add-ons) is left as it is.
 */
fun hiRes(url: String?): String? {
    url ?: return null
    YTIMG.find(url)?.let { return frame(it.groupValues[1], YT_SIZES[0]) }
    return when {
        GOOGLE.containsMatchIn(url) -> url.replace(Regex("=w[0-9]+-h[0-9]+"), "=w1200-h1200").replace(Regex("=s[0-9]+(?=-|$)"), "=s1200")
        "saavncdn.com/" in url -> url.replace(Regex("""-\d+x\d+(\.\w+)$"""), "-500x500$1")
        "getCoverArt" in url -> url.replace(Regex("""([?&]size=)\d+""")) { it.groupValues[1] + "1200" }
        else -> url
    }
}

/** The same artwork at a few KB, for the songs a quick skip may pass ([com.wetune.ui2.kit.CoverPages]); null: it comes in one size only. */
fun tinyArt(url: String): String? {
    YTIMG.find(url)?.let { return frame(it.groupValues[1], "mqdefault") }
    return when {
        GOOGLE.containsMatchIn(url) -> url.replace(Regex("=w[0-9]+-h[0-9]+"), "=w180-h180").replace(Regex("=s[0-9]+(?=-|$)"), "=s180")
        "saavncdn.com/" in url -> url.replace(Regex("""-\d+x\d+(\.\w+)$"""), "-150x150$1")
        "getCoverArt" in url -> url.replace(Regex("""([?&]size=)\d+""")) { it.groupValues[1] + "180" }
        else -> url.takeUnless { it.startsWith("http") } // on the phone: no download
    }
}

private val GOOGLE = Regex("""^https?://[^/]*(googleusercontent\.com|ggpht\.com)/""")

/** Above this many pixels on its longer side a picture loads at [hiRes]; smaller ones keep the light default (w544, hqdefault). */
const val HI_RES_PX = 544

/** A video's thumbnail (16:9 frame) rather than a song's square cover. */
fun isVideoArt(url: String?) = url != null && YTIMG.containsMatchIn(url)

// any ytimg host / webp variant of a frame; the sizes are fetched as plain public jpgs
private val YTIMG = Regex("""^https?://i\d?\.ytimg\.com/vi(?:_webp)?/([^/]+)/([a-z0-9_]+)\.(?:jpg|webp)""")
private fun frame(id: String, size: String) = "https://i.ytimg.com/vi/$id/$size.jpg"
// best first: hq720 (1280×720, no bars) before sddefault (640×480 with bars)
private val YT_SIZES = listOf("maxresdefault", "hq720", "sddefault", "hqdefault")

/** The next smaller frame after [url]'s ytimg size, or null (not a ytimg frame, or already the smallest we try). */
fun smallerYtimg(url: String): String? {
    val m = YTIMG.find(url) ?: return null
    val i = YT_SIZES.indexOf(m.groupValues[2])
    return if (i < 0 || i == YT_SIZES.lastIndex) null else frame(m.groupValues[1], YT_SIZES[i + 1])
}

/** A picture drawn at [w] × [h] px (≤ 0: size unknown) loads at [hiRes] when it's bigger than the default serves. */
fun artFor(url: String, w: Int, h: Int): String = if (maxOf(w, h) > HI_RES_PX) hiRes(url) ?: url else url

/**
 * The links to try in turn: [first], each smaller frame not known [missing], the [original] link itself, and last, for a video,
 * the plain frame every video has: YouTube's own link to it can be signed, and stop working.
 */
fun artTries(first: String, original: String, missing: (String) -> Boolean = { false }): List<String> =
    (generateSequence(first, ::smallerYtimg).filterNot(missing) + original + listOfNotNull(YTIMG.find(original)?.let { frame(it.groupValues[1], YT_SIZES.last()) })).distinct().toList()

/** [url] failed with [e] for good: the server says it isn't there, or it's a file on the phone. Offline isn't: Coil then asks for its stored copy only, which fails as a 504. */
fun artGone(url: String, e: Throwable): Boolean =
    !url.startsWith("http") || (e as? coil3.network.HttpException)?.response?.code.let { it == 404 || it == 410 }

/**
 * [load] (true: again) until [done]: after each of [waits], or at once when [net] changes (the network is back, which starts the
 * waits over); past the last it waits for that alone. Cancelled with the picture's place on screen.
 */
suspend fun <T> keepLoading(net: kotlinx.coroutines.flow.StateFlow<Int>, waits: List<Long>, hold: () -> Long, done: (T) -> Boolean, load: suspend (Boolean) -> T): T {
    var n = 0
    var again = false
    while (true) {
        val seen = net.value
        load(again).let { if (done(it)) return it }
        again = true
        val back = waits.getOrNull(n++).let { w -> if (w == null) net.first { it != seen } else kotlinx.coroutines.withTimeoutOrNull(w) { net.first { it != seen } } }
        if (back != null) n = 0
        while (true) kotlinx.coroutines.delay(hold().takeIf { it > 0 } ?: break)
    }
}

/**
 * Every picture the app loads: a big one (Now Playing, Standby, headers, the Home hero…) gets its high-res link
 * ([artFor], from the size it's drawn at), small rows and tiles keep the light one. Not every video has every frame
 * size: a missing one (404) loads the next size down, then the original link; misses are remembered. Any other failure
 * (offline, a timeout, a busy server) is tried again while the picture is still wanted ([keepLoading]): Coil itself never does.
 */
object ArtFallback : coil3.intercept.Interceptor {
    /** Called when the first go failed and the picture is being waited for. */
    val Waiting = coil3.Extras.Key<(() -> Unit)?>(default = null)
    /** One go only, for work that holds others up. */
    val Once = coil3.Extras.Key(default = false)

    private val WAITS = listOf(2_000L, 5_000L, 15_000L, 30_000L)
    private val net = kotlinx.coroutines.flow.MutableStateFlow(0)
    fun networkBack() = net.update { it + 1 }
    /** How long (ms) another go at this picture should still keep out of the way. */
    @Volatile var hold: (String) -> Long = { 0L }

    private val missing = java.util.Collections.synchronizedSet(HashSet<String>())

    override suspend fun intercept(chain: coil3.intercept.Interceptor.Chain): coil3.request.ImageResult {
        val original = chain.request.data as? String ?: return chain.proceed()
        if (chain.request.getExtra(Once)) return load(chain, original, false).first
        return keepLoading(net, WAITS, { hold(original) }, { (r, gone) -> (r !is coil3.request.ErrorResult || gone).also { if (!it) chain.request.getExtra(Waiting)?.invoke() } }) { load(chain, original, it) }.first
    }

    /** One go at every link, and whether a failure is for good. [again]: past the stored copy, in case that's what is broken. */
    private suspend fun load(chain: coil3.intercept.Interceptor.Chain, original: String, again: Boolean): Pair<coil3.request.ImageResult, Boolean> {
        val px = { d: coil3.size.Dimension -> (d as? coil3.size.Dimension.Pixels)?.px ?: 0 }
        val tries = artTries(artFor(original, px(chain.size.width), px(chain.size.height)), original) { it in missing }
        var result: coil3.request.ImageResult? = null
        var gone = true
        for (url in tries) {
            val r = chain.withRequest(chain.request.newBuilder().data(url).apply { if (again) diskCachePolicy(coil3.request.CachePolicy.WRITE_ONLY) }.build()).proceed()
            result = r
            if (r !is coil3.request.ErrorResult) return r to false
            if (!artGone(url, r.throwable)) gone = false else if (url != original) missing += url
        }
        return result!! to gone // tries always holds the original
    }
}
