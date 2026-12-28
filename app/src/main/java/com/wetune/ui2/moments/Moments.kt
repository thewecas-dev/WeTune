package com.wetune.ui2.moments

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.currentStateAsState
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.wetune.App
import com.wetune.Library
import com.wetune.Lyrics
import com.wetune.PlayStats
import com.wetune.Settings
import com.wetune.sources.Card
import com.wetune.sources.Track
import com.wetune.ui.HomeFeed
import com.wetune.youtube.BestPart
import com.wetune.youtube.Section
import com.wetune.youtube.Sync
import com.wetune.youtube.YouTube
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.pow

/*
 * Moments (board NuBU3JYkkEypCGBP8JmQQi, the user chose M2, 2026-12-11): Home's hero. One circle per artist, from what
 * you play a lot, what you liked and new releases from artists you follow; each plays its song's best part, muted,
 * as a Canvas, the music video, the synced lyric or (none of those) the cover on a slow pan.
 */

/** Why a moment is here: the "who and why" line's start. */
enum class Why { Played, Recent, Liked, Missed, Fresh, ForYou, Radio, Trending }

/** How a moment shows: the first the song has, in this order. */
enum class Kind { Canvas, Video, Lyric, Cover }

/** One artist's moment, or with a [scene] one of a month's or year's (Recap.kt; [track] is what it sounds of). [id] is its song's id, so a new song makes the circle new again. [plays]: for "Played 14×". */
data class Moment(val artist: String, val photo: String?, val track: Track, val why: Why, val score: Double, val plays: Int = 0, val via: String? = null, val scene: Scene? = null) {
    val id: String get() = track.id
}

/** A song that could be its artist's moment. */
data class Cand(val track: Track, val why: Why, val score: Double, val plays: Int = 0, val via: String? = null)

/** A moment seen on [day] (days since the epoch, local): the rotation's memory. */
data class Seen(val id: String, val artist: String, val day: Long)

/** The preview: [start]..[end] plays (about 30 s from the best part's lead-in); [from]..[to] is the best part itself. */
data class Window(val start: Long, val end: Long, val from: Long, val to: Long, val duration: Long)

/** What a moment shows, looked up once per song. [canvas]: the moving cover's address (Canvas kind). */
data class Details(val kind: Kind, val canvas: String?, val window: Window, val lines: List<Lyrics.Line>)

/** The picking, ordering and timing rules. Pure, so they're tested. */
object MomentPick {
    const val MAX = 12
    const val MIN_PLAYS = 3 // "played a lot": at least this many plays here
    const val PREVIEW_MS = 30_000L
    private const val LIKED = 1.2 // the newest like weighs as a song played ~once a day lately
    private const val FRESH = 2.5 // a new release from an artist you follow leads
    private const val HISTORY = 0.6 // each extra time a song shows in your YouTube Music history
    private const val RECENT = 0.8 // a song in your recent history, the newest first
    private const val FEED = 1.0 // Home's own picks for you (Quick picks, Listen again, Recommended…)
    private const val RADIO = 0.9 // a song from a top artist's radio (someone new, near what you play)
    private const val TRENDING = 0.7 // the charts: discovery, a few slots only
    private const val MISSED = 1.8 // a liked song you haven't played lately: worth bringing back
    private const val MISSED_DAYS = 14
    const val TRENDING_SLOTS = 2
    const val SEEN_FLOOR = 0.25 // a moment seen today weighs this much of its score, recovering over the days
    const val DECAY_DAYS = 3.0
    const val REPEAT_DAYS = 3 // an artist shown on this many of the last 7 days sits out (mostly) today
    const val REPEAT_WEIGHT = 0.1
    const val DEAL_MS = 6 * 3_600_000L // a new deal at most this often (and each new day)
    private const val LONG_LINE = 48 // characters: a longer sung line drops from 36 to 28 sp

    /** Who a song's moment belongs to: its first artist, by name (YouTube doesn't always give the page id). */
    fun artistKey(t: Track): String = t.artistList.firstOrNull()?.name?.trim()?.lowercase().orEmpty()

    /**
     * The songs that could be moments: played a lot here ([plays], faded by age as Top picks are), repeats in your YouTube
     * Music [history], [liked] (newest first) and [fresh] releases from artists you follow.
     */
    fun cands(
        plays: List<PlayStats.Entry>, history: List<Track>, liked: List<Track>, fresh: List<Track>, now: Long,
        feed: List<Track> = emptyList(), radio: List<Pair<Track, String>> = emptyList(), trending: List<Track> = emptyList(),
    ): List<Cand> {
        val out = mutableListOf<Cand>()
        plays.filter { it.n >= MIN_PLAYS }.forEach { e -> out += Cand(e.t, Why.Played, com.wetune.score(e, now), e.n) }
        val repeats = history.groupBy { it.id }.values.filter { it.size >= 2 }
        repeats.forEach { out += Cand(it.first(), Why.Played, HISTORY * it.size, it.size) }
        // the rest of your recent history, beyond what repeats: newest first
        val repeated = repeats.map { it.first().id }.toSet()
        history.distinctBy { it.id }.filter { it.id !in repeated }.take(40).forEachIndexed { i, t -> out += Cand(t, Why.Recent, RECENT * 0.96.pow(i)) }
        // liked: newest first; one you haven't played for [MISSED_DAYS] comes back stronger
        val last = plays.associate { it.t.id to it.last }
        liked.take(80).forEachIndexed { i, t ->
            val missed = (last[t.id] ?: 0L) < now - MISSED_DAYS * DAY_MS
            out += if (missed) Cand(t, Why.Missed, MISSED * 0.98.pow(i)) else Cand(t, Why.Liked, LIKED * 0.95.pow(i))
        }
        fresh.forEach { out += Cand(it, Why.Fresh, FRESH) }
        feed.take(40).forEachIndexed { i, t -> out += Cand(t, Why.ForYou, FEED * 0.97.pow(i)) }
        radio.forEachIndexed { i, (t, via) -> out += Cand(t, Why.Radio, RADIO * 0.97.pow(i), via = via) }
        trending.take(20).forEachIndexed { i, t -> out += Cand(t, Why.Trending, TRENDING * 0.97.pow(i)) }
        return out
    }

    private const val DAY_MS = 86_400_000L

    /** The artists you play most (by [artistKey]): plays here faded by age, and your history's repeats. */
    fun topArtists(plays: List<PlayStats.Entry>, history: List<Track>, now: Long, n: Int = 8): List<String> {
        val w = HashMap<String, Double>()
        plays.forEach { e -> artistKey(e.t).takeIf { it.isNotEmpty() }?.let { w[it] = (w[it] ?: 0.0) + com.wetune.score(e, now) } }
        history.forEach { t -> artistKey(t).takeIf { it.isNotEmpty() }?.let { w[it] = (w[it] ?: 0.0) + HISTORY } }
        return w.entries.sortedByDescending { it.value }.take(n).map { it.key }
    }

    private val FOR_YOU = Regex("quick picks|listen again|recommended|for you|forgotten favou?rites|similar to|your favou?rites|from your library", RegexOption.IGNORE_CASE)

    /** Home's own picks for you: the songs of its Quick picks, Listen again and recommended shelves. */
    fun forYouIn(sections: List<Section>): List<Track> =
        sections.filter { FOR_YOU.containsMatchIn(it.title) || FOR_YOU.containsMatchIn(it.strap) }.flatMap { it.tracks }.distinctBy { it.id }

    /** The day of [ms] in the phone's zone (days since the epoch). */
    fun day(ms: Long, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): Long =
        java.time.Instant.ofEpochMilli(ms).atZone(zone).toLocalDate().toEpochDay()

    /** A new deal is due: none yet, [DEAL_MS] since the last, or a new day. */
    fun dealDue(lastAt: Long, now: Long, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): Boolean =
        lastAt <= 0L || now - lastAt >= DEAL_MS || day(lastAt, zone) != day(now, zone)

    /** A moment's weight in today's deal: seen lately decays it ([SEEN_FLOOR] today, back over [DECAY_DAYS]). */
    fun decay(id: String, log: List<Seen>, today: Long): Double {
        val last = log.filter { it.id == id }.maxOfOrNull { it.day } ?: return 1.0
        val d = (today - last).coerceAtLeast(0).toDouble()
        return 1.0 - (1.0 - SEEN_FLOOR) * kotlin.math.exp(-d / DECAY_DAYS)
    }

    /** An artist seen on [REPEAT_DAYS] or more of the 7 days before [today] mostly sits today out. */
    fun repeatCap(artist: String, log: List<Seen>, today: Long): Double =
        if (log.filter { it.artist == artist && today - it.day in 1..7 }.map { it.day }.distinct().size >= REPEAT_DAYS) REPEAT_WEIGHT else 1.0

    /** A stable 0..1 for [id] under [seed] (splitmix64): the deal's shuffle, the same all day, new the next. */
    fun unit(seed: Long, id: String): Double {
        var z = seed + id.hashCode().toLong() * -7046029254386353131L
        z = (z xor (z ushr 30)) * -4658895280553007687L
        z = (z xor (z ushr 27)) * -7723592293110705685L
        z = z xor (z ushr 31)
        return (z ushr 11).toDouble() / (1L shl 53)
    }

    /**
     * Today's deal: each moment weighed by its score (square-rooted, so heavy plays don't own every day), its [decay],
     * its artist's [repeatCap] and a seeded shuffle (×0.5..1.5); best first, the charts held to [TRENDING_SLOTS].
     */
    fun deal(list: List<Moment>, log: List<Seen>, today: Long, seed: Long): List<Moment> {
        val ranked = list.sortedByDescending { m ->
            kotlin.math.sqrt(m.score) * decay(m.id, log, today) * repeatCap(artistKey(m.track), log, today) * (0.5 + unit(seed, m.id))
        }
        var trending = 0
        return ranked.filter { it.why != Why.Trending || trending++ < TRENDING_SLOTS }
    }

    /** One moment per artist (its best song), YouTube songs only, then [order]ed and at most [max]. [photos]: by [artistKey]. */
    fun select(cands: List<Cand>, seen: Set<String>, photos: Map<String, String?>, max: Int = MAX, log: List<Seen>? = null, today: Long = 0, seed: Long = 0): List<Moment> {
        val best = LinkedHashMap<String, Cand>()
        for (c in cands) {
            if (c.track.source != "yt") continue
            val k = artistKey(c.track)
            if (k.isEmpty()) continue
            val have = best[k]
            if (have == null || c.score > have.score) best[k] = c
        }
        val all = best.map { (k, c) -> Moment(c.track.artistList.first().name, photos[k] ?: c.track.art, c.track, c.why, c.score, c.plays, c.via) }
        // with the rotation's memory: today's deal; without (tests), new first by score
        return (if (log != null) deal(all, log, today, seed) else order(all, seen)).take(max)
    }

    /** New first, then seen, each by score (best first). */
    fun order(list: List<Moment>, seen: Set<String>): List<Moment> =
        list.sortedWith(compareBy<Moment> { it.id in seen }.thenByDescending { it.score })

    /** Canvas if the song has one, the video for a video song, the lyric when it's synced, else the cover. */
    fun kindOf(canvas: Boolean, video: Boolean, synced: Boolean): Kind = when {
        canvas -> Kind.Canvas
        video -> Kind.Video
        synced -> Kind.Lyric
        else -> Kind.Cover
    }

    /** The preview window: from the best part's lead-in ([range]), else 30 % in, for [PREVIEW_MS], inside the song. */
    fun window(range: BestPart.Range?, durationMs: Long): Window {
        val d = durationMs.takeIf { it > 0 } ?: maxOf(range?.to ?: 0L, 210_000L)
        val start = (range?.jump ?: (d * 3 / 10)).coerceIn(0, maxOf(d - 5_000, 0))
        val end = minOf(start + PREVIEW_MS, d)
        return Window(start, end, range?.from ?: start, range?.to ?: end, d)
    }

    /** The "who and why" line: never what kind the moment is (2026-12-15, the user). */
    fun why(m: Moment): String = when (m.why) {
        Why.Played -> "Played ${m.plays}× lately"
        Why.Recent -> "Played recently"
        Why.Liked -> "You liked this"
        Why.Missed -> "You liked this · not played lately"
        Why.Fresh -> "New release"
        Why.ForYou -> "From your Home"
        Why.Radio -> m.via?.takeUnless { it.equals(m.artist, ignoreCase = true) }?.let { "Because you play $it" } ?: "Near what you play" // never the artist shown beside it
        Why.Trending -> "Trending now"
    }

    /** The sung line at [pos] (index into [lines]); -1 before the first. */
    fun lineAt(lines: List<Lyrics.Line>, pos: Long): Int = lines.indexOfLast { it.ms in 0..pos }

    /** The sung line's size: 36 sp, 28 when it's long. */
    fun lyricSp(text: String): Int = if (text.length > LONG_LINE) 28 else 36

    /** A lyric moment's line [d] lines after the sung one (− = before): its neighbours show (the viewer's second next one faintly), the rest fade out. */
    fun lineAlpha(d: Float, big: Boolean): Float =
        if (d > 1f && big) (if (d < 2f) 1f - 0.45f * (d - 1f) else 0.55f * (3f - d)).coerceIn(0f, 1f) else (2f - kotlin.math.abs(d)).coerceIn(0f, 1f)

    /** Seen moments as saved: newest last, the oldest dropped past [cap]. */
    fun seenAdd(seen: List<String>, id: String, cap: Int = 300): List<String> = (seen - id + id).takeLast(cap)
    fun seenEncode(seen: List<String>): String = seen.joinToString("\n")
    fun seenDecode(s: String?): List<String> = s.orEmpty().split('\n').filter { it.isNotBlank() }

    /** The rotation's memory: one entry per moment per day, the oldest dropped past [cap]. */
    fun logAdd(log: List<Seen>, e: Seen, cap: Int = 400): List<Seen> = if (e in log) log else (log + e).takeLast(cap)
    fun logEncode(log: List<Seen>): String = log.joinToString("\n") { "${it.id}\t${it.artist}\t${it.day}" }
    fun logDecode(s: String?): List<Seen> = s.orEmpty().split('\n').mapNotNull { l ->
        l.split('\t').takeIf { it.size == 3 }?.let { (id, a, d) -> d.toLongOrNull()?.let { Seen(id, a, it) } }
    }

    private val NEW = Regex("new release|just out|new for you|latest|new music|new singles", RegexOption.IGNORE_CASE)

    /** Songs and albums in Home's new-release shelves by an artist in [followed] (lowercase names). */
    fun freshIn(sections: List<Section>, followed: Set<String>): Pair<List<Track>, List<Card>> {
        if (followed.isEmpty()) return emptyList<Track>() to emptyList()
        val shelves = sections.filter { NEW.containsMatchIn(it.title) || NEW.containsMatchIn(it.strap) }
        val songs = shelves.flatMap { it.tracks }.filter { artistKey(it) in followed }
        val albums = shelves.flatMap { it.cards }.filter { c -> followed.any { c.subtitle.contains(it, ignoreCase = true) } }
        return songs to albums
    }
}

/** The moments' state: the seen ones (saved), new releases looked up, and each song's details and stream addresses. */
object Moments {
    private val prefs by lazy { App.ctx.getSharedPreferences("moments", Context.MODE_PRIVATE) }

    var seen by mutableStateOf(MomentPick.seenDecode(prefs.getString("seen", null)))
        private set

    /** Home's month and year cards whose moments were opened (saved, [RecapPick.cardKey]): they don't come back. */
    var opened by mutableStateOf(prefs.getStringSet("recaps", null).orEmpty().toSet())
        private set

    fun markOpened(card: String) {
        if (card in opened) return
        opened = opened + card
        prefs.edit().putStringSet("recaps", opened).apply()
    }

    /** The rotation's memory (saved): which moment, whose, which day. */
    private var log = MomentPick.logDecode(prefs.getString("log", null))

    fun markSeen(m: Moment) {
        if (m.scene != null) return // a month's moments are no part of the rotation
        val e = Seen(m.id, MomentPick.artistKey(m.track), MomentPick.day(System.currentTimeMillis()))
        if (e !in log) { log = MomentPick.logAdd(log, e); prefs.edit().putString("log", MomentPick.logEncode(log)).apply() }
        if (seen.lastOrNull() == m.id || m.id in seen) return
        seen = MomentPick.seenAdd(seen, m.id)
        prefs.edit().putString("seen", MomentPick.seenEncode(seen)).apply()
    }

    /**
     * The deal: its shuffle's seed and when it was dealt (saved, so reopening the app within the hour keeps the order).
     * Dealt again each new day, on opening Home [MomentPick.DEAL_MS] after the last ([maybeRedeal]) and on a pull to refresh ([redeal]).
     */
    var dealAt by mutableStateOf(prefs.getLong("deal_at", 0L))
        private set

    fun redeal(now: Long = System.currentTimeMillis()) { dealAt = now; prefs.edit().putLong("deal_at", now).apply() }

    /** Home opened (or the app came back): a new deal when one is due. */
    fun maybeRedeal(now: Long = System.currentTimeMillis()) { if (MomentPick.dealDue(dealAt, now)) redeal(now) }

    /** Songs from the radios of your top artists ([radioFor]), with whose radio each came from. */
    var radio by mutableStateOf<List<Pair<Track, String>>>(emptyList())
        private set
    private var radioAt = 0L
    private var radioKey = emptyList<String>()

    private suspend fun loadRadio(top: List<Pair<String, Track>>) {
        val key = top.map { it.first }
        if (key == radioKey && System.currentTimeMillis() - radioAt < MomentPick.DEAL_MS) return // TTL: a few hours
        radio = withContext(Dispatchers.IO) {
            top.take(RADIOS).flatMap { (artist, t) ->
                runCatching { YouTube.radio(t.ref).tracks }.getOrDefault(emptyList())
                    .filter { MomentPick.artistKey(it) != artist }.take(RADIO_SONGS).map { it to t.artistList.first().name }
            }
        }
        radioKey = key; radioAt = System.currentTimeMillis()
    }

    private const val RADIOS = 3
    private const val RADIO_SONGS = 4

    /** New releases from followed and much-played artists: the shelves' songs, plus the first song of up to 4 albums (one page each). */
    var fresh by mutableStateOf<List<Track>>(emptyList())
        private set

    private suspend fun loadFresh(sections: List<Section>, followed: Set<String>) {
        val (songs, albums) = MomentPick.freshIn(sections, followed)
        fresh = songs
        if (albums.isEmpty()) return
        val more = withContext(Dispatchers.IO) {
            albums.take(4).mapNotNull { a -> runCatching { YouTube.page(a, maxPages = 1).tracks.firstOrNull() }.getOrNull() }
        }
        fresh = (songs + more).distinctBy { it.id }
    }

    /**
     * Home's moments, dealt again on a new deal ([dealAt]: daily, after hours away, a pull to refresh) and when your plays,
     * likes or the feed change (never on a seen mark: no re-ranking while looked at).
     */
    @Composable
    fun rememberList(): List<Moment> {
        val sections = HomeFeed.sections
        val deal = dealAt
        // the app back in front (or Home opened): a new deal when due, and the feed again once its cache is stale
        val life by androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle.currentStateAsState()
        val resumed = life.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
        LaunchedEffect(resumed) { if (resumed) { maybeRedeal(); HomeFeed.load() } }
        val top = remember(PlayStats.version, HomeFeed.history) { MomentPick.topArtists(PlayStats.entries(), HomeFeed.history, System.currentTimeMillis()) }
        val followed = remember(Sync.artists, top) { Sync.artists.map { it.title.trim().lowercase() }.toSet() + top.take(5) }
        LaunchedEffect(sections, followed) { loadFresh(sections, followed) }
        LaunchedEffect(top, deal) {
            // each top artist's most played song seeds its radio
            val seeds = top.mapNotNull { a -> PlayStats.entries().filter { MomentPick.artistKey(it.t) == a && it.t.source == "yt" }.maxByOrNull { it.n }?.let { a to it.t } }
            loadRadio(seeds)
        }
        val dealt = remember(PlayStats.version, HomeFeed.history, Sync.liked, Library.liked, fresh, Sync.artists, sections, radio, HomeFeed.trending, deal) {
            val photos = HashMap<String, String?>()
            (sections.flatMap { s -> s.cards.filter(com.wetune.ui2.Kinds::artist) } + Sync.artists).forEach { c ->
                if (c.art != null) photos[c.title.trim().lowercase()] = c.art
            }
            val liked = (Sync.liked + Library.liked).distinctBy { it.id }
            val now = System.currentTimeMillis()
            val cands = MomentPick.cands(PlayStats.entries(), HomeFeed.history, liked, fresh, now, MomentPick.forYouIn(sections), radio, HomeFeed.trending)
            MomentPick.select(cands, androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { seen.toSet() }, photos, log = log, today = MomentPick.day(now), seed = deal)
        }
        // a refresh lands source by source: the section shows the first deal at once, then only the settled one (no flashing)
        val settle = remember { DealSettle<Moment>() }
        androidx.compose.runtime.SideEffect { settle.offer(dealt, System.currentTimeMillis()) }
        LaunchedEffect(dealt) { kotlinx.coroutines.delay(DealSettle.QUIET_MS); settle.tick(System.currentTimeMillis()) }
        return settle.shown.ifEmpty { dealt }
    }

    private val details = mutableStateMapOf<String, Details>()
    private val detailsAt = ConcurrentHashMap<String, Long>()

    /** A cached lookup, while it's fresh ([TTL_MS]: a Canvas address or a best part can change; stale ones go). */
    private fun cached(k: String): Details? {
        val at = detailsAt[k] ?: return null
        if (System.currentTimeMillis() - at < TTL_MS) return details[k]
        details.remove(k); detailsAt.remove(k); return null
    }

    /** [t]'s details, once looked up (null meanwhile). */
    @Composable
    fun rememberDetails(t: Track, metered: Boolean): Details? =
        androidx.compose.runtime.key(t.id, metered) { produceState(cached(key(t, metered))) { value = details(t, metered) }.value }

    /** [m]'s details: of a month's moment only the sound's window, as its picture is its own ([soundOnly]). */
    suspend fun details(m: Moment, metered: Boolean): Details = if (m.scene != null) soundOnly(m.track) else details(m.track, metered)

    @Composable
    internal fun rememberDetails(m: Moment, metered: Boolean): Details? = when (m.scene) {
        null -> rememberDetails(m.track, metered)
        is Scene.End -> null // silent
        else -> androidx.compose.runtime.key(m.id) { produceState<Details?>(null) { value = soundOnly(m.track) }.value }
    }

    /** From the best part, if it's known within [BEST_WAIT_MS]; without one, 30 % in ([MomentPick.window]). */
    private suspend fun soundOnly(t: Track): Details {
        val look = if (t.source == "yt") com.wetune.appScope.async(Dispatchers.IO) { runCatching { BestPart.of(t.ref) }.getOrNull() } else null
        val range = look?.let { kotlinx.coroutines.withTimeoutOrNull(BEST_WAIT_MS) { it.await() } }
        return Details(Kind.Cover, null, MomentPick.window(range, t.durationMs), emptyList())
    }

    private const val BEST_WAIT_MS = 4_000L

    private fun key(t: Track, metered: Boolean) = t.id + if (metered) "|m" else ""

    /**
     * Looks [t] up once: its best part, its Canvas (on Wi-Fi only: video is never fetched on mobile data) and its synced
     * lyrics, all at once (the lyrics count only with no Canvas and no video); a video song's stream, or the song's sound
     * for unmuting, is fetched alongside into the URL caches, so the preview starts without waiting. Calls for the same
     * song share one lookup. Blocking work runs on IO. Timings go to the "Moments" log.
     */
    suspend fun details(t: Track, metered: Boolean): Details {
        val k = key(t, metered)
        cached(k)?.let { return it }
        val job = synchronized(lookups) {
            lookups.getOrPut(k) { com.wetune.appScope.async(Dispatchers.IO) { lookUp(t, metered) } }
        }
        return try { job.await().also { details[k] = it; detailsAt[k] = System.currentTimeMillis() } } finally { synchronized(lookups) { if (lookups[k] === job && job.isCompleted) lookups.remove(k) } }
    }

    private val lookups = HashMap<String, kotlinx.coroutines.Deferred<Details>>()

    private suspend fun lookUp(t: Track, metered: Boolean): Details = coroutineScope {
        val t0 = android.os.SystemClock.elapsedRealtime()
        fun ms() = android.os.SystemClock.elapsedRealtime() - t0
        val video = com.wetune.youtube.isVideoArt(t.art)
        // the stream, fetched now so it's cached by the time the card wants it
        if (!com.wetune.Playback.playing) com.wetune.appScope.launch(Dispatchers.IO) { // not a child: details doesn't wait for it; never beside the music
            if (video && !metered) videoUrl(t.ref) else audioUrl(t)
            log("stream ${if (video) "video" else "audio"} ${ms()} ms")
        }
        val range = async { runCatching { BestPart.of(t.ref) }.getOrNull().also { log("best part ${ms()} ms") } }
        val canvas = async {
            if (metered) null else runCatching {
                val (sp, ap) = com.wetune.Motion.coversFor(t)
                when (com.wetune.ui.player.canvasPick(Settings.canvasSource, sp != null, ap != null)) { "apple" -> ap; "spotify" -> sp; else -> null }
            }.getOrNull().also { log("canvas ${ms()} ms") }
        }
        val lyrics = com.wetune.appScope.async(Dispatchers.IO) { // not a child: a Canvas found first doesn't wait on it
            if (video) emptyList() else runCatching { Lyrics.fetch(t) }.getOrDefault(emptyList()).filter { it.ms >= 0 }.takeIf { ls -> ls.any { it.text.isNotBlank() } }.orEmpty().also { log("lyrics ${ms()} ms") }
        }
        val cv = canvas.await()
        val lines = if (cv != null) emptyList() else lyrics.await()
        val d = Details(MomentPick.kindOf(cv != null, video, lines.isNotEmpty()), cv, MomentPick.window(range.await(), t.durationMs), lines)
        log("details ${d.kind} ${ms()} ms")
        d
    }

    /** Timings only (stage and milliseconds), never what's played. */
    internal fun log(msg: String) { if (com.wetune.DEV_LOG) android.util.Log.d("Moments", msg) }

    private var switchAt = 0L

    /** The viewer moved to another moment: the time till its sound plays is logged. */
    fun switching() { switchAt = android.os.SystemClock.elapsedRealtime() }

    fun soundStarted() { if (switchAt > 0) { log("switch sound ${android.os.SystemClock.elapsedRealtime() - switchAt} ms"); switchAt = 0 } }

    // stream addresses expire (YouTube's after ~6 h): kept [URL_TTL_MS] at most
    private val videos = ConcurrentHashMap<String, Pair<String, Long>>()
    private val audios = ConcurrentHashMap<String, Pair<String, Long>>()
    private fun ConcurrentHashMap<String, Pair<String, Long>>.fresh(k: String): String? =
        get(k)?.let { (u, at) -> if (System.currentTimeMillis() - at < URL_TTL_MS) u else { remove(k); null } }
    private fun stamp(u: String) = u to System.currentTimeMillis()
    private const val TTL_MS = 6 * 3_600_000L
    private const val URL_TTL_MS = 3 * 3_600_000L

    /** A video song's muxed stream (video and sound in one, ~360p: a preview, cheap to decode). Blocking. */
    fun videoUrl(ref: String): String? = videos.fresh(ref)?.also { log("url cache hit (video)") } ?: synchronized(inflight.computeIfAbsent("v:$ref") { Any() }) {
        // one fetch per song at a time: a second caller waits for the first, then reads its cache
        videos.fresh(ref) ?: runCatching {
            StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$ref").videoStreams
            .filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }
            .minByOrNull { abs(it.height - 360) }?.content
        }.getOrNull()?.also { videos[ref] = stamp(it); log("url fetched (video)") }
    }

    // the in-flight url lookups' locks, by song
    private val inflight = ConcurrentHashMap<String, Any>()

    /**
     * The song's sound, for the preview you unmute. Blocking. In turn from [from]: YouTube's audio-only stream, then the
     * app's own resolver (its cache, JioSaavn when YouTube has none).
     */
    fun audioUrl(t: Track, from: Int = 0): String? = if (from > 0) fetchAudio(t, from) else audios.fresh(t.ref)?.also { log("url cache hit (audio)") }
        ?: synchronized(inflight.computeIfAbsent("a:${t.ref}") { Any() }) { audios.fresh(t.ref) ?: fetchAudio(t, 0) }

    private fun fetchAudio(t: Track, from: Int): String? {
        val ways = listOfNotNull<() -> String?>(if (t.source == "yt") ({ YouTube.streamUrl(t.ref, false) }) else null, { com.wetune.Resolver.streamUrl(t.source, t.ref, false, t.title, t.artist, t.durationMs) })
        return MomentFallback.firstOf(ways.drop(from))?.also { audios[t.ref] = stamp(it) }
    }

    const val AUDIO_WAYS = 2

    /** A stream that failed to play: asked afresh next time. */
    fun forgetAudio(t: Track) { audios.remove(t.ref) }
}

/**
 * A refresh's deals settle before they show (2026-12-15: Moments flashed while each source landed and dealt again). The
 * first deal shows at once; after that a new one waits until no newer one came for [QUIET_MS], so a refresh is one change.
 * Never empty over content, and the same deal again changes nothing. Pure but for its state, so it's tested.
 */
internal class DealSettle<T> {
    var shown by mutableStateOf(emptyList<T>()); private set
    private var pending: List<T>? = null
    private var at = 0L

    /** A new deal at [now] (ms). */
    fun offer(dealt: List<T>, now: Long) {
        if (dealt === pending || dealt === shown) return // the same emission, seen again on recomposition
        when {
            shown.isEmpty() -> { shown = dealt; pending = null }
            dealt.isEmpty() || dealt == shown -> pending = null
            else -> { pending = dealt; at = now }
        }
    }

    /** At [now]: the waiting deal shows once it's been quiet long enough. True when the shown list changed. */
    fun tick(now: Long): Boolean {
        val p = pending ?: return false
        if (now - at < QUIET_MS) return false
        shown = p; pending = null
        return true
    }

    companion object { const val QUIET_MS = 800L }
}
