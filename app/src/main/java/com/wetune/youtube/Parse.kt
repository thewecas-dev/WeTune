package com.wetune.youtube

import com.wetune.objects
import com.wetune.sources.Artist
import com.wetune.sources.Card
import com.wetune.sources.Track
import org.json.JSONArray
import org.json.JSONObject

// InnerTube responses are deeply nested and change often, so instead of fixed paths we
// search the tree for the renderer objects we understand.

internal const val ROW = "musicResponsiveListItemRenderer"
internal const val CARD = "musicTwoRowItemRenderer"
internal const val PANEL = "playlistPanelVideoRenderer"
internal const val CAROUSEL = "musicCarouselShelfRenderer"
internal const val SHELF = "musicShelfRenderer"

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

/** A page header's totals made short: "14 songs • 56 minutes" → "14 songs · 56 min", "1 hour, 22 minutes" → "1 h 22 min". */
fun shortTotals(s: String): String =
    s.split(" • ").joinToString(" · ").replace(Regex(" hours?,?"), " h").replace(Regex(" minutes?"), " min")

fun parseDuration(s: String): Long = s.split(':').fold(0L) { acc, p -> acc * 60 + (p.toLongOrNull() ?: 0) } * 1000

private fun pageType(run: JSONObject) = run.obj(
    "navigationEndpoint", "browseEndpoint", "browseEndpointContextSupportedConfigs", "browseEndpointContextMusicConfig"
)?.optString("pageType")

private fun segments(runs: List<JSONObject>) =
    runs.joinToString("") { it.optString("text") }.split(" • ").map { it.trim() }.filter { it.isNotEmpty() }

private val STAT = Regex(".*\\b(plays|views|subscribers|monthly audience|songs)$", RegexOption.IGNORE_CASE)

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
    val rest = flex.drop(1).flatten()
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
        segs.firstOrNull { it.endsWith(" views", ignoreCase = true) }.orEmpty(),
        by,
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
        return Track("yt", it, title.optString("text"), by.names(), albumOf(sub), art, duration, views = segs.firstOrNull { s -> s.endsWith(" views") }.orEmpty(), artists = by)
    }
    return title.obj("navigationEndpoint", "browseEndpoint")?.optString("browseId").nonEmpty()?.let { Card(it, title.optString("text"), segs.joinToString(" • "), art) }
}

/** The query YouTube searched instead when it fixed the spelling ("Showing results for …"), or null. */
fun correctedQuery(root: Any?): String? =
    (findFirst(root, "showingResultsForRenderer") as? JSONObject)?.obj("correctedQueryEndpoint", "searchEndpoint")?.optString("query").nonEmpty()

private val ENDPOINTS = listOf("watchEndpoint", "browseEndpoint", "watchPlaylistEndpoint")

fun parseCard(c: JSONObject): Any? {
    val title = c.optJSONObject("title").text().nonEmpty() ?: return null
    val sub = c.optJSONObject("subtitle").runs()
    val art = thumbnail(c.optJSONObject("thumbnailRenderer") ?: c.optJSONObject("thumbnail"))
    // the tile's own link, else its overlay's play button or its thumbnail's (some Speed dial tiles carry only those)
    val nav = listOf(c.opt("navigationEndpoint"), findFirst(c.opt("thumbnailOverlay") ?: c.opt("overlay"), "playNavigationEndpoint"),
        findFirst(c.opt("thumbnailRenderer") ?: c.opt("thumbnail"), "navigationEndpoint"))
        .filterIsInstance<JSONObject>().firstOrNull { n -> ENDPOINTS.any(n::has) } ?: return null
    nav.obj("watchEndpoint")?.optString("videoId").nonEmpty()?.let {
        // a length only when the subtitle carries one (Speed dial's tiles mostly don't)
        val len = segments(sub).firstOrNull { s -> DURATION.matches(s) }?.let(::parseDuration) ?: 0
        val by = artistsOf(sub)
        return Track("yt", it, title, by.names(), "", art, len, artists = by)
    }
    nav.obj("browseEndpoint")?.optString("browseId").nonEmpty()?.let { return Card(it, title, segments(sub).joinToString(" • "), art) }
    // a mix or playlist tile that plays straight away: a playlist card; radio ids (RDAMVM…, RDEM…) have no page, so
    // opening one plays it through `next` instead (Playback.playMix)
    nav.obj("watchPlaylistEndpoint")?.optString("playlistId").nonEmpty()?.let { return Card("VL$it", title, segments(sub).joinToString(" • "), art) }
    return null
}

fun parsePanel(p: JSONObject): Track? {
    val id = p.optString("videoId").nonEmpty() ?: return null
    val byline = p.optJSONObject("longBylineText").runs()
    val len = p.optJSONObject("lengthText").text()
    val by = artistsOf(byline)
    return Track(
        "yt", id, p.optJSONObject("title").text(), by.names(), albumOf(byline),
        thumbnail(p.optJSONObject("thumbnail")), if (DURATION.matches(len)) parseDuration(len) else 0,
        artists = by,
    )
}

data class Items(val tracks: List<Track>, val cards: List<Card>)

fun items(node: Any?, keys: Set<String> = setOf(ROW, CARD, PANEL)): Items {
    val parsed = findAll(node, keys).mapNotNull { (k, o) ->
        when (k) {
            ROW -> parseRow(o)
            CARD -> parseCard(o)
            PANEL -> parsePanel(o)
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
        findAll(e, setOf(ROW, CARD, PANEL)).ifEmpty { e.keys().asSequence().mapNotNull { k -> (e.opt(k) as? JSONObject)?.let { k to it } }.toList() }
    }.mapNotNull { (k, o) -> when (k) { ROW -> parseRow(o); PANEL -> parsePanel(o); else -> parseCard(o) } }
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
    b.optJSONObject("buttonText").text().nonEmpty()?.let { YouTube.Chip(it, p) }
}.distinctBy { it.title }

/**
 * The same artwork at full size for big displays like Now Playing; lists keep the lighter default. Covers: 1200 px.
 * A video's frame (i.ytimg.com): the largest size, maxresdefault (1280×720); [ArtFallback] steps down when it's missing.
 */
fun hiRes(url: String?): String? {
    url ?: return null
    YTIMG.find(url)?.let { return frame(it.groupValues[1], YT_SIZES[0]) }
    return url.replace(Regex("=w[0-9]+-h[0-9]+"), "=w1200-h1200")
}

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

/** Not every video has every frame size: a missing one (404) loads the next size down; misses are remembered. */
object ArtFallback : coil3.intercept.Interceptor {
    private val missing = java.util.Collections.synchronizedSet(HashSet<String>())
    override suspend fun intercept(chain: coil3.intercept.Interceptor.Chain): coil3.request.ImageResult {
        var url = chain.request.data as? String ?: return chain.proceed()
        while (url in missing) url = smallerYtimg(url) ?: break
        var result = chain.withRequest(chain.request.newBuilder().data(url).build()).proceed()
        while (result is coil3.request.ErrorResult) {
            val next = smallerYtimg(url) ?: break
            missing += url; url = next
            result = chain.withRequest(chain.request.newBuilder().data(url).build()).proceed()
        }
        return result
    }
}
