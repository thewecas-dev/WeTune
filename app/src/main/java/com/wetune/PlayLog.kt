package com.wetune

import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.analytics.AnalyticsListener
import com.wetune.sources.Track
import com.wetune.youtube.episodeLength
import com.wetune.youtube.isVideoArt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/** One listen: [ms] is time the song was really heard (no pauses, loading or jumps); [pos] is where it stood, [length] the song's. */
data class Listen(
    val track: Track, val start: Long, val zone: Int, // UTC ms, and the phone's offset from UTC then, in minutes
    val ms: Long, val pos: Long = 0, val length: Long = 0, val kind: String = "song", // song | video | episode (a podcast's)
    val genre: com.wetune.youtube.YouTube.Chip? = null, // the mood or genre page it was played from; not in the files, [GenreLog] counts it
) {
    /** Heard for 30 s or half the song, whichever is less. */
    val counts: Boolean get() = ms >= if (length > 0) minOf(30_000, length / 2) else 30_000
    /** The date and time on the user's clock when it started, wherever they were. */
    val local: LocalDateTime get() = LocalDateTime.ofInstant(Instant.ofEpochMilli(start), ZoneOffset.ofTotalSeconds(zone * 60))
}

/** Dated plays for "your month / your year in music". They stay on this phone: never logged or sent. */
object PlayLog {
    private val book by lazy { PlayBook(App.ctx.filesDir) { l -> l.genre?.let { GenreLog.played(it, l.local.toLocalDate()) } } }
    @kotlin.OptIn(ExperimentalCoroutinesApi::class) private val disk = Dispatchers.IO.limitedParallelism(1) // one at a time, in order
    /** Song id to YouTube's own word for what it is (musicVideoType), as the service learns it. */
    val types = ConcurrentHashMap<String, String>()

    /** Counted plays that started from [from] up to (not including) [to], on the user's clock at the time; oldest first. Blocking. */
    fun between(from: LocalDateTime, to: LocalDateTime): List<Listen> = book.between(from, to)

    /** The songs in the log without a cover, a listen of each; [add] writes their details again, and the last ones count. */
    suspend fun bare(): List<Listen> = withContext(disk) { runCatching { book.bare() }.getOrDefault(emptyList()) }
    suspend fun add(songs: List<Listen>) = withContext(disk) { runCatching { book.add(songs) }; Unit }

    private fun save(l: Listen, state: PlayBook.State) {
        appScope.launch(disk) { runCatching { book.save(l.copy(kind = kindOf(l.track, types[l.track.id])), state) } }
    }

    /** Follows one player, staying on it through a crossfade; [main]: it's still the service's own (not fading out). */
    @OptIn(UnstableApi::class)
    class Watcher(private val p: Player, private val scope: CoroutineScope, private val main: () -> Boolean) : AnalyticsListener {
        private val meter = Meter(::save)
        private var ticks: Job? = null

        private fun now(item: MediaItem? = p.currentMediaItem): Meter.Now {
            val wall = System.currentTimeMillis()
            return Meter.Now(item?.track(), p.isPlaying, p.currentPosition, p.duration, android.os.SystemClock.elapsedRealtime(), wall, TimeZone.getDefault().getOffset(wall) / 60_000, item?.genre())
        }

        override fun onIsPlayingChanged(eventTime: AnalyticsListener.EventTime, isPlaying: Boolean) {
            meter.at(now())
            ticks?.cancel()
            if (isPlaying) ticks = scope.launch { while (true) { delay(10_000); meter.at(now()) } } // should the process be killed
        }

        override fun onMediaItemTransition(eventTime: AnalyticsListener.EventTime, mediaItem: MediaItem?, reason: Int) {
            // the playing song reloaded as another version (the service's refreshed(), which adds "u"): the same listen
            val reloaded = reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED && mediaItem?.mediaId == meter.song &&
                mediaItem?.localConfiguration?.uri?.let { it.isHierarchical && it.getQueryParameter("u") != null } == true
            if (!reloaded) meter.end(android.os.SystemClock.elapsedRealtime())
            meter.at(now(mediaItem))
        }

        override fun onPositionDiscontinuity(eventTime: AnalyticsListener.EventTime, old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK && old.mediaItemIndex == new.mediaItemIndex) meter.seek(old.positionMs, new.positionMs, now())
        }

        override fun onPlaybackStateChanged(eventTime: AnalyticsListener.EventTime, state: Int) {
            if (state == Player.STATE_ENDED) meter.end(android.os.SystemClock.elapsedRealtime()) // played again from here: another listen
        }

        override fun onPlayerReleased(eventTime: AnalyticsListener.EventTime) {
            ticks?.cancel()
            // the service closing: the song may go on when it's back
            meter.end(android.os.SystemClock.elapsedRealtime(), if (main()) PlayBook.State.LEFT else PlayBook.State.DONE)
        }
    }
}

/** What [t] is: YouTube's word for it, else (offline, other sources) its saved details: an episode's album line ends in its length (parseEpisode). */
internal fun kindOf(t: Track, type: String?): String = when {
    type == "MUSIC_VIDEO_TYPE_PODCAST_EPISODE" || (t.durationMs > 0 && episodeLength(t.album.substringAfterLast(" · ")) == t.durationMs) -> "episode"
    if (type != null) type != "MUSIC_VIDEO_TYPE_ATV" else isVideoArt(t.art) -> "video"
    else -> "song"
}

/** Times one player's listens by the clock, only while it sounds. */
internal class Meter(private val save: (Listen, PlayBook.State) -> Unit) {
    /** The player right now; [clock] is a steady ms clock, [wall] the date's. */
    class Now(val track: Track?, val playing: Boolean, val pos: Long, val length: Long, val clock: Long, val wall: Long, val zone: Int, val genre: com.wetune.youtube.YouTube.Chip? = null)

    private var listen: Listen? = null
    private var since: Long? = null // sounding since, on the steady clock
    val song: String? get() = listen?.track?.id

    private fun Listen.upTo(clock: Long) = copy(ms = ms + (since?.let { clock - it } ?: 0))

    fun at(n: Now) {
        // paused on one day and played on another: a listen of its own, or the new day's first song would only be in the old day
        if (n.playing && since == null && listen?.let { it.local.toLocalDate() != it.copy(start = n.wall, zone = n.zone).local.toLocalDate() } == true) end(n.clock)
        val l = listen
        val next = if (l != null) l.upTo(n.clock).copy(pos = n.pos, length = if (n.length > 0) n.length else l.length)
            else if (n.playing && n.track != null) Listen(n.track, n.wall, n.zone, 0, n.pos, if (n.length > 0) n.length else n.track.durationMs, genre = n.genre)
            else return
        listen = next
        since = if (n.playing) n.clock else null
        save(next, PlayBook.State.OPEN)
    }

    /** A jump back to the start of a song already mostly played: it's being played again. */
    fun seek(from: Long, to: Long, n: Now) {
        val l = listen?.upTo(n.clock) ?: return
        if (l.counts && l.length > 0 && from > l.length / 2 && to < 3_000) { end(n.clock); at(n) }
    }

    fun end(clock: Long, state: PlayBook.State = PlayBook.State.DONE) {
        listen?.let { save(it.upTo(clock), state) }
        listen = null; since = null
    }
}

/**
 * The files. plays.log only grows: a line per play, [start,zone,ms,"id"], and before a song's first play its details, the
 * track's JSON plus "kind". plays_now.log is small and rewritten: the listens under way, in the same lines, so a killed
 * process loses seconds and the song goes on as the same listen. [counted] hears of each listen once, when it starts to count.
 */
internal class PlayBook(dir: File, private val counted: (Listen) -> Unit = {}) {
    /** LEFT: cut off by the service closing, it may go on. */
    enum class State { OPEN, LEFT, DONE }

    private val log = File(dir, "plays.log")
    private val nowFile = File(dir, "plays_now.log")
    private val open = LinkedHashMap<Long, Listen>()
    private val before = HashMap<Long, Listen>() // an open listen's part from before a restart
    private val left by lazy { read(nowFile).toMutableList() }
    /** Songs whose details are in the log, and whether with an artist. */
    private val known by lazy { HashMap<String, Boolean>().also { k -> read(log) { t -> k[t.id] = t.artist.isNotBlank() } } }

    @Synchronized fun save(l: Listen, state: State) {
        if (l.start !in open) { // just began: a listen a restart cut off goes on if this is it, the others are over
            val same = left.firstOrNull { it.track.id == l.track.id && abs(it.pos - l.pos) <= 15_000 && it.local.toLocalDate() == l.local.toLocalDate() } // on another day: a new one, as in [Meter.at]
            left.filter { it !== same }.forEach(::done)
            left.clear()
            same?.let { before[l.start] = it }
        }
        val whole = before[l.start]?.let { l.copy(start = it.start, zone = it.zone, ms = it.ms + l.ms) } ?: l
        val was = open[l.start] ?: before[l.start]
        if (whole.counts && was?.counts != true) counted(whole)
        open[l.start] = whole
        if (state != State.OPEN) {
            if (state == State.LEFT) left += whole else done(whole)
            open.remove(l.start); before.remove(l.start)
        }
        val tmp = File(nowFile.path + ".tmp")
        tmp.writeText((left + open.values).joinToString("") { details(it) + line(it).put(it.pos).put(it.length) + "\n" })
        Files.move(tmp.toPath(), nowFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }

    @Synchronized fun between(from: LocalDateTime, to: LocalDateTime): List<Listen> =
        // a listen cut off between the two files' writes is in both: once is enough
        (read(log) + read(nowFile).filter { it.counts }).associateBy { it.start to it.track.id }.values
            .filter { it.local >= from && it.local < to }.sortedBy { it.start }

    private fun done(l: Listen) {
        if (!l.counts) return
        val id = l.track.id
        val new = id !in known || (known[id] == false && l.track.artist.isNotBlank())
        append((if (new) details(l) else "") + line(l) + "\n")
        known[id] = l.track.artist.isNotBlank() || known[id] == true
    }

    @Synchronized fun bare(): List<Listen> = read(log).filter { it.track.art == null && it.track.title.isNotEmpty() }.distinctBy { it.track.id }
    @Synchronized fun add(songs: List<Listen>) { if (songs.isNotEmpty()) append(songs.joinToString("") { details(it) }) }

    private fun append(s: String) {
        RandomAccessFile(log, "rw").use { f ->
            // a line cut short by a crash stays on its own, unreadable, instead of spoiling this one
            val torn = f.length() > 0 && run { f.seek(f.length() - 1); f.read() != '\n'.code }
            f.seek(f.length())
            f.write(((if (torn) "\n" else "") + s).toByteArray())
        }
    }

    private fun details(l: Listen) = "${l.track.toJson().put("kind", l.kind)}\n"
    private fun line(l: Listen) = JSONArray().put(l.start).put(l.zone).put(l.ms).put(l.track.id)

    /** [f]'s plays; a damaged line is skipped, and a play whose details were lost keeps its id. */
    private fun read(f: File, song: (Track) -> Unit = {}): List<Listen> {
        if (!f.exists()) return emptyList()
        val songs = HashMap<String, Pair<Track, String>>(); val plays = ArrayList<JSONArray>()
        f.forEachLine { s ->
            runCatching {
                if (s.startsWith("{")) JSONObject(s).let { o -> val t = Track.fromJson(o); songs[t.id] = t to o.optString("kind", "song"); song(t) }
                else plays += JSONArray(s).also { it.getLong(0); it.getInt(1); it.getLong(2); it.getString(3) }
            }
        }
        return plays.map { a ->
            val id = a.getString(3)
            val (t, kind) = songs[id] ?: (Track(id.substringBefore(':'), id.substringAfter(':'), "", "") to "song")
            Listen(t, a.getLong(0), a.getInt(1), a.getLong(2), a.optLong(4), a.optLong(5), kind)
        }
    }
}
