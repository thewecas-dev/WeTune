package com.wetune.youtube

import com.wetune.sources.Card
import com.wetune.sources.Source
import com.wetune.sources.Track
import org.json.JSONArray
import org.json.JSONObject
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.services.youtube.YoutubeJavaScriptPlayerManager
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.io.IOException
import com.wetune.objects
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody

/** YouTube Music: metadata via our InnerTube client, playable URLs via NewPipe Extractor (handles deciphering). */
object YouTube : Source {
    override val label = "YouTube Music"
    private const val SONGS_FILTER = "EgWKAQIIAWoMEA4QChADEAQQCRAF"

    override fun search(query: String): List<Track> =
        items(InnerTube.post("search", JSONObject().put("query", query).put("params", SONGS_FILTER))).tracks

    /**
     * The unfiltered search's Top result (YouTube Music's own pick: a song, video, album, artist or playlist) and the
     * query YouTube searched instead when it fixed the spelling (null when it didn't). [exact]: no spelling fix.
     */
    fun searchTop(query: String, exact: Boolean = false): Pair<Any?, String?> {
        val root = InnerTube.post("search", JSONObject().put("query", query).apply { if (exact) put("params", EXACT) })
        return topResult(root) to correctedQuery(root)
    }

    /** YouTube Music's own search filters: the params music.youtube.com's chips carry (taken from a search response). */
    val SearchFilters = mapOf(
        "songs" to "EgWKAQIIAWoSEAQQAxAFEAkQEBAKEBUQDhAR",
        "videos" to "EgWKAQIQAWoSEAQQAxAFEAkQEBAKEBUQDhAR",
        "albums" to "EgWKAQIYAWoSEAQQAxAFEAkQEBAKEBUQDhAR",
        "artists" to "EgWKAQIgAWoSEAQQAxAFEAkQEBAKEBUQDhAR",
        "playlists" to "EgeKAQQoAEABahIQBBADEAUQCRAQEAoQFRAOEBE=", // community playlists
    )

    /** "Search instead for …": the params of YouTube's own link, which turn its spelling fix off. */
    private const val EXACT = "QgIIAQ=="

    /** One kind of result only: songs and videos come back as tracks, the rest as cards. [exact]: no spelling fix; [anonymous]: see [InnerTube.post]. */
    fun searchKind(query: String, kind: String, exact: Boolean = false, anonymous: Boolean = false): Items {
        val filter = SearchFilters.getValue(kind)
        // params are a protobuf message, and protobuf messages merge by concatenation: filter + "no spelling fix"
        val params = if (!exact) filter else java.util.Base64.getEncoder().encodeToString(
            java.util.Base64.getDecoder().decode(filter) + java.util.Base64.getDecoder().decode(EXACT)
        )
        return items(InnerTube.post("search", JSONObject().put("query", query).put("params", params), anonymous = anonymous))
    }

    /**
     * A mood / genre chip at the top of Home ("Energize", "Relax"…): its label and the browse params for its feed.
     * [browseId]: the page the params go to (Home's chips: Home; Moods & genres: its category page; Explore's buttons: their own).
     */
    data class Chip(val title: String, val params: String, val browseId: String = "FEmusic_home")

    /** Blocking. A chip's page as shelves: a mood, a genre, New releases, Charts, Podcasts. */
    fun feed(c: Chip): List<Section> =
        sections(InnerTube.post("browse", JSONObject().put("browseId", c.browseId).apply { if (c.params.isNotEmpty()) put("params", c.params) }))

    /** Blocking. Explore's top buttons (New releases, Charts, Moods & genres, Podcasts). */
    fun exploreLinks(): List<Chip> = exploreLinks(InnerTube.post("browse", JSONObject().put("browseId", "FEmusic_explore")))

    /** Blocking. Every mood and genre YouTube Music offers, by group. */
    fun moodGroups(): List<Pair<String, List<Chip>>> = moodGroups(InnerTube.post("browse", JSONObject().put("browseId", "FEmusic_moods_and_genres")))

    /** A page of Home: its sections, the token for the next page (null when none), and the chips offered on it. */
    data class Home(val sections: List<Section>, val token: String?, val chips: List<Chip>)

    /** The first page of Home, or of a chip's feed when [params] is given. */
    fun home(params: String? = null): Home {
        val body = JSONObject().put("browseId", "FEmusic_home")
        if (params != null) body.put("params", params)
        val first = InnerTube.post("browse", body)
        return Home(sections(first), continuation(findFirst(first, "sectionListRenderer")), homeChips(first))
    }

    /** The next page of Home after [token]. */
    fun homeMore(token: String): Pair<List<Section>, String?> {
        val more = InnerTube.post("browse", JSONObject().put("continuation", token))
        return sections(more) to continuation(findFirst(more, "sectionListContinuation"))
    }

    /** YouTube Music's Explore, for the listener's country: what's new, trending, the moods & genres, and the charts. */
    data class Explore(
        val newReleases: List<Card>, val trending: List<Track>, val videos: List<Track>,
        val moods: List<Chip>, val charts: List<Card>, val artists: List<Card>,
    )

    /** Blocking. Two requests: the Explore page and the charts page (the latter may fail on its own). */
    fun explore(): Explore = parseExplore(
        InnerTube.post("browse", JSONObject().put("browseId", "FEmusic_explore")),
        runCatching { InnerTube.post("browse", JSONObject().put("browseId", "FEmusic_charts")) }.getOrNull(),
    )

    fun parseExplore(root: JSONObject, chartsRoot: JSONObject?): Explore {
        val s = sections(root)
        val charts = sections(chartsRoot)
        // shelves by their (English: hl=en) titles: "New albums & singles", "Trending", "New music videos"
        fun titled(from: List<Section>, word: String) = from.firstOrNull { it.title.contains(word, ignoreCase = true) }
        return Explore(
            titled(s, "albums")?.cards.orEmpty(), titled(s, "trending")?.tracks.orEmpty(), titled(s, "video")?.tracks.orEmpty(),
            moodButtons(root),
            charts.flatMap { it.cards }.filter { it.subtitle.startsWith("Chart") },
            titled(charts, "artists")?.cards.orEmpty(),
        )
    }

    /**
     * [saveId]: the playlist id YouTube's "save to library" uses for this album or playlist (null when it can't be saved).
     * [subscribed]: whether the account follows this artist (null: not an artist page, or YouTube didn't say), and
     * [channel] the id following uses (not the page's own browse id). [about]: an artist's audience line and bio.
     * [radio]: the page's own radio playlist id from its header (RDAMPL… album / playlist, RDEM… artist), when it has one.
     */
    data class Page(
        val tracks: List<Track>, val sections: List<Section>, val saveId: String? = null, val art: String? = null,
        val subscribed: Boolean? = null, val channel: String? = null, val about: About? = null, val radio: String? = null,
    )

    /** An artist's "655M monthly audience" (or views), bio without its licence boilerplate, and where the bio is from. */
    data class About(val stat: String, val bio: String, val source: String)

    /** [About] from an artist page's header, else its "About" shelf; null when it has neither. */
    fun about(root: JSONObject): About? {
        val header = listOf("musicImmersiveHeaderRenderer", "musicVisualHeaderRenderer").firstNotNullOfOrNull { findFirst(root.opt("header"), it) as? JSONObject }
        val shelf = findFirst(root, "musicDescriptionShelfRenderer") as? JSONObject
        val stat = header?.optJSONObject("monthlyListenerCount").text().ifEmpty { shelf?.optJSONObject("subheader").text().orEmpty() }
        val text = header?.optJSONObject("description").text().ifEmpty { shelf?.optJSONObject("description").text().orEmpty() }.trim()
        // "…\n\nFrom Wikipedia (https://…) under Creative Commons …": a small source line instead
        val cut = Regex("""\s*From Wikipedia\b""").find(text)
        val about = About(stat, (if (cut != null) text.substring(0, cut.range.first) else text).trim(), if (cut != null) "From Wikipedia" else "")
        return about.takeIf { it.stat.isNotEmpty() || it.bio.isNotEmpty() }
    }

    /** Album, playlist or artist page; follows playlist continuations. */
    fun page(card: Card, maxPages: Int = 50): Page {
        val root = InnerTube.post("browse", JSONObject().put("browseId", card.browseId))
        val tracks = items(root, setOf(ROW, PANEL, CAROUSEL, MULTI)).tracks.toMutableList()
        // a podcast show (MPSP…) lists its episodes in a plain shelf, with the next page's token on it
        var token = continuation(findFirst(root, if (card.browseId.startsWith("MPSP")) SHELF else "musicPlaylistShelfRenderer"))
        var pages = 0
        while (token != null && pages++ < maxPages) {
            val more = InnerTube.post("browse", JSONObject().put("continuation", token))
            tracks += items(more).tracks
            token = continuation(more)
        }
        return pageOf(card, root, tracks)
    }

    /** The page in [root], whose [tracks] are read already. An album's rows carry no picture: its songs take the album's. */
    internal fun pageOf(card: Card, root: JSONObject, tracks: List<Track>): Page {
        val isAlbum = card.browseId.startsWith("MPRE")
        val fallbackArtist = subtitleArtist(card.subtitle)
        val sub = findFirst(root, "subscribeButtonRenderer") as? JSONObject
        val header = listOf("musicResponsiveHeaderRenderer", "musicImmersiveHeaderRenderer", "musicVisualHeaderRenderer", "musicDetailHeaderRenderer")
            .firstNotNullOfOrNull { findFirst(root, it) as? JSONObject }
        // the page's own artwork, for pages opened from a link that carried none (Go to album / artist); not the artist's small photo beside it
        val art = header?.let { thumbnail(it.opt("thumbnail") ?: it) }
        return Page(
            tracks.distinctBy { it.id }.map {
                it.copy(
                    art = it.art ?: card.art ?: art,
                    artist = it.artist.ifEmpty { fallbackArtist },
                    album = it.album.ifEmpty { if (isAlbum) card.title else "" },
                    no = if (isAlbum) it.no else 0, // elsewhere it's the place in that list
                )
            },
            sections(root).filter { it.cards.isNotEmpty() },
            ((findFirst(findFirst(root, "likeEndpoint"), "target") as? JSONObject)?.optString("playlistId")?.ifEmpty { null }),
            art,
            sub?.takeIf { it.has("subscribed") }?.optBoolean("subscribed"),
            sub?.optString("channelId")?.ifEmpty { null },
            if (card.browseId.startsWith("UC")) about(root) else null,
            // the header's "Start radio" / "Mix" button: params wAEB marks the radio (the plain id plays or shuffles the list)
            findAll(header, setOf("watchEndpoint", "watchPlaylistEndpoint")).map { it.second }
                .firstOrNull { it.optString("params") == "wAEB" && it.optString("playlistId").startsWith("RD") }?.optString("playlistId"),
        )
    }

    /**
     * Blocking. An album's or playlist's size, "14 songs · 56 min", from one request: the page header's totals, else
     * the first page of songs ("100+ songs" when more pages follow; their length only when it's the whole list).
     */
    fun totals(card: Card): String {
        val root = InnerTube.post("browse", JSONObject().put("browseId", card.browseId))
        val header = listOf("musicResponsiveHeaderRenderer", "musicDetailHeaderRenderer", "musicEditablePlaylistDetailHeaderRenderer")
            .firstNotNullOfOrNull { findFirst(root, it) as? JSONObject }
        header?.let { findFirst(it, "secondSubtitle") as? JSONObject }?.text()?.ifEmpty { null }?.let { return shortTotals(it) }
        val tracks = items(root, setOf(ROW, PANEL, CAROUSEL)).tracks
        if (tracks.isEmpty()) return ""
        if (continuation(findFirst(root, "musicPlaylistShelfRenderer")) != null) return "${tracks.size}+ songs"
        val m = tracks.sumOf { it.durationMs } / 60_000
        return shortTotals("${tracks.size} song${if (tracks.size == 1) "" else "s"}" + when { m >= 60 -> " • ${m / 60} hours, ${m % 60} minutes"; m > 0 -> " • $m minutes"; else -> "" })
    }

    /** A page of a radio's songs and the token for its next page (null: YouTube gave none). */
    data class Radio(val tracks: List<Track>, val next: String?)

    /**
     * Blocking. A YouTube Music radio, as its "Start radio" asks for it: [seed] a song's video id (its RDAMVM radio) or
     * a radio's own playlist id (RD…, an album's, playlist's or artist's); [continuation] the next page of the same radio.
     */
    fun radio(seed: String, continuation: String? = null): Radio {
        val body = JSONObject().put("params", "wAEB").put("isAudioOnly", true)
        if (seed.length == 11) body.put("videoId", seed).put("playlistId", "RDAMVM$seed") else body.put("playlistId", seed) // video ids are 11 characters
        val r = InnerTube.post("next", body, continuation = continuation)
        val next = (findFirst(r, "nextRadioContinuationData") as? JSONObject)?.optString("continuation")?.ifEmpty { null }
        return Radio(items(r, setOf(PANEL)).tracks.filter { it.ref != seed }, next)
    }

    /** Blocking. Songs by [artist] (its first name when several), for autoplay's "Same artist". */
    fun byArtist(artist: String): List<Track> {
        val name = artist.substringBefore(",").trim()
        return if (name.isEmpty()) emptyList() else search(name).filter { it.artist.contains(name, ignoreCase = true) }
    }

    /** Blocking. The covers of songs [ids] (at most ~50), by id. */
    fun arts(ids: List<String>): Map<String, String> = artsOf(InnerTube.post("music/get_queue", JSONObject().put("videoIds", JSONArray(ids)), anonymous = true))
    internal fun artsOf(root: JSONObject): Map<String, String> = items(root, setOf(PANEL)).tracks.mapNotNull { t -> t.art?.let { t.ref to it } }.toMap()

    /** Blocking. The artist and album pages song [videoId] links to (for "Go to artist / album"). */
    fun links(videoId: String): List<Card> {
        val r = InnerTube.post("next", JSONObject().put("videoId", videoId).put("isAudioOnly", true))
        val panel = findFirst(r, "playlistPanelVideoRenderer") as? JSONObject ?: return emptyList()
        return pageLinks(panel.optJSONObject("longBylineText").runs())
    }

    /**
     * What kind of YouTube Music item [videoId] is: MUSIC_VIDEO_TYPE_ATV (a song: audio with its cover), _OMV (an
     * official music video), _UGC (a user upload)… Null when YouTube doesn't say.
     */
    fun videoType(videoId: String): String? =
        findFirst(InnerTube.post("next", JSONObject().put("videoId", videoId).put("isAudioOnly", true)), "musicVideoType") as? String

    /** [type]: as [videoType]. */
    data class PlayerInfo(val loudnessDb: Double?, val trackingUrl: String?, val type: String?)

    fun playerInfo(videoId: String): PlayerInfo {
        // Without the player JS signature timestamp YouTube answers UNPLAYABLE with no tracking/loudness data.
        val sts = runCatching { YoutubeJavaScriptPlayerManager.getSignatureTimestamp(videoId) }.getOrDefault(0)
        val r = InnerTube.post(
            "player", JSONObject().put("videoId", videoId)
                .put("playbackContext", JSONObject().put("contentPlaybackContext", JSONObject().put("signatureTimestamp", sts)))
        )
        val audio = r.optJSONObject("playerConfig")?.optJSONObject("audioConfig")
        val db = audio?.takeIf { it.has("loudnessDb") }?.optDouble("loudnessDb")
        val url = r.optJSONObject("playbackTracking")?.optJSONObject("videostatsPlaybackUrl")?.optString("baseUrl")?.ifEmpty { null }
        return PlayerInfo(db, url, r.optJSONObject("videoDetails")?.optString("musicVideoType")?.ifEmpty { null })
    }

    /** NewPipe first (it deciphers web streams); when YouTube breaks it, YouTube's own VR-client player answer. */
    override fun streamUrl(ref: String, high: Boolean): String = try {
        newPipeStream(ref, high)
    } catch (e: Exception) {
        // cancelled (a better copy was found meanwhile): no fallback
        if (e is java.io.InterruptedIOException || e is InterruptedException || Thread.currentThread().isInterrupted) throw e
        android.util.Log.w("WeTune", "NewPipe failed for $ref, trying the VR client", e)
        runCatching { vrStream(ref, high) }.getOrElse { throw e }
    }

    private fun newPipeStream(ref: String, high: Boolean): String {
        val info = StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$ref")
        val streams = info.audioStreams
            .filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }
            .sortedBy { it.averageBitrate }
        val pick = (if (high) streams.lastOrNull() else streams.firstOrNull()) ?: throw IOException("No audio stream found for this song")
        return pick.content
    }

    private const val VR_VERSION = "1.61.48"
    private const val VR_UA = "com.google.android.apps.youtube.vr.oculus/$VR_VERSION (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"

    /**
     * The ANDROID_VR client gets plain stream URLs (no cipher, no player JS), so it keeps working when NewPipe's
     * deciphering is broken by a YouTube change.
     * shortcut: client version is hard-coded; bump VR_VERSION when YouTube starts refusing it.
     */
    private fun vrStream(ref: String, high: Boolean): String {
        val client = JSONObject().put("clientName", "ANDROID_VR").put("clientVersion", VR_VERSION)
            .put("deviceMake", "Oculus").put("deviceModel", "Quest 3").put("androidSdkVersion", 32)
            .put("osName", "Android").put("osVersion", "12L").put("hl", "en")
        val body = JSONObject().put("context", JSONObject().put("client", client)).put("videoId", ref)
            .put("contentCheckOk", true).put("racyCheckOk", true)
        val req = okhttp3.Request.Builder().url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
            .header("User-Agent", VR_UA).header("X-YouTube-Client-Name", "28").header("X-YouTube-Client-Version", VR_VERSION)
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        val r = com.wetune.http.newCall(req).execute().use { if (!it.isSuccessful) throw IOException("VR player ${it.code}"); JSONObject(it.body!!.string()) }
        val status = r.optJSONObject("playabilityStatus")?.optString("status")
        if (status != "OK") throw IOException("VR player: $status")
        val audio = r.optJSONObject("streamingData")?.optJSONArray("adaptiveFormats").objects()
            .filter { it.optString("mimeType").startsWith("audio/") && it.has("url") }
            .sortedBy { it.optLong("bitrate") }
        return (if (high) audio.lastOrNull() else audio.firstOrNull())?.getString("url") ?: throw IOException("VR player: no audio")
    }
}


/** Best Part: the most replayed stretch of a song, from YouTube's "most replayed" graph, kept per run. */
object BestPart {
    /** [jump]: where to start for it (a short lead-in before the peak); [from]..[to]: the stretch itself, for the seek bar. */
    data class Range(val jump: Long, val from: Long, val to: Long)

    private val NONE = Range(-1, -1, -1)
    private val found = java.util.concurrent.ConcurrentHashMap<String, Range>()

    /** Already known for [videoId] (null: not looked up yet, or none). Never blocks. */
    fun cached(videoId: String): Range? = found[videoId]?.takeIf { it !== NONE }

    /** [videoId]'s best part, or null when YouTube has no graph for it. Blocking. */
    fun of(videoId: String): Range? {
        found[videoId]?.let { return it.takeIf { r -> r !== NONE } }
        val body = JSONObject().put("context", JSONObject().put("client", JSONObject().put("clientName", "WEB").put("clientVersion", "2.20241126.01.00").put("hl", "en")))
            .put("videoId", videoId)
        val req = okhttp3.Request.Builder().url("https://www.youtube.com/youtubei/v1/next?prettyPrint=false").header("User-Agent", com.wetune.UA)
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        val root = com.wetune.http.newCall(req).execute().use { if (!it.isSuccessful) throw IOException("next ${it.code}"); JSONObject(it.body!!.string()) }
        val list = (findFirst(root, "macroMarkersListEntity") as? JSONObject)?.optJSONObject("markersList")?.optJSONArray("markers").objects()
            .map { (it.optString("startMillis").toLongOrNull() ?: 0L) to it.optDouble("intensityScoreNormalized", 0.0).toFloat() }
        return peak(list).also { found[videoId] = it ?: NONE }
    }

    /**
     * The most replayed stretch: each slice scored with its neighbours (one hot slice isn't a part), the opening (first
     * 8 %, at least 10 s: everyone starts there) and the last few slices left out. The stretch is the winning three
     * slices; the jump starts 2 s before them.
     */
    fun peak(slices: List<Pair<Long, Float>>): Range? {
        val n = slices.size
        if (n < 10) return null
        val step = slices.last().first - slices[n - 2].first
        val total = slices.last().first + step
        val start = (1 until n).first { slices[it].first >= maxOf(total * 8 / 100, 10_000L) }
        var best = -1; var score = -1f
        for (i in start until n - 3) {
            val s = slices[i - 1].second + slices[i].second + slices[i + 1].second
            if (s > score) { score = s; best = i }
        }
        if (best < 0) return null
        val from = slices[best - 1].first; val to = slices[best + 1].first + step
        return Range((from - 2_000).coerceAtLeast(0), from, to)
    }
}
