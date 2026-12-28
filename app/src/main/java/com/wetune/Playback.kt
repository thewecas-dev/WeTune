package com.wetune

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.wetune.sources.Track
import com.wetune.youtube.YouTube
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

const val CMD_SLEEP = "wetune.sleep"
const val CMD_OUTPUT = "wetune.output" // args "id": an AudioDeviceInfo id to play through, or -1 for Android's choice
const val CMD_LIKE = "wetune.like"
const val CMD_RELOAD = "wetune.reload" // reload the playing song at the same spot (after picking another version)

/** Full MediaItem for a track. The URI is a wetune:// placeholder the service resolves when it loads. */
fun Track.toMediaItem(genre: YouTube.Chip? = null): MediaItem {
    val downloaded = Downloads.file(this)
    val uri = when {
        downloaded.exists() -> Uri.fromFile(downloaded)
        source == "local" -> Uri.parse(ref)
        // title, artist and length ride along so the resolver can find the same song on another source
        else -> Uri.Builder().scheme("wetune").authority(source).appendQueryParameter("r", ref)
            .appendQueryParameter("t", title).appendQueryParameter("a", artist).appendQueryParameter("d", durationMs.toString()).build()
    }
    return MediaItem.Builder()
        .setMediaId(id)
        .setUri(uri)

        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title).setArtist(artist).setAlbumTitle(album)
                // notification / lock screen: the high-res cover; a video frame keeps its link (Media3 has no 404 step-down)
                .setArtworkUri(bigArt()?.let(Uri::parse))
                .setExtras(bundleOf("track" to toJson().toString(), "genre" to genre?.let(::chipJson)?.toString()))
                .build()
        )
        .build()
}

/** The cover outside the app: notification, lock screen, widget. */
internal fun Track.bigArt(): String? = if (com.wetune.youtube.isVideoArt(art)) art else com.wetune.youtube.hiRes(art)

fun MediaItem.track(): Track? = mediaMetadata.extras?.getString("track")
    ?.let { runCatching { Track.fromJson(JSONObject(it)) }.getOrNull() }

/** The mood or genre whose page (or a playlist, album or mix opened inside it) this song was played from; null: elsewhere, or autoplay added it. */
fun MediaItem.genre(): YouTube.Chip? = mediaMetadata.extras?.getString("genre")?.let { runCatching { chipOf(JSONArray(it)) }.getOrNull() }

private fun chipJson(c: YouTube.Chip) = JSONArray(listOf(c.title, c.params, c.browseId))
private fun chipOf(a: JSONArray) = YouTube.Chip(a.getString(0), a.getString(1), a.getString(2))

/** A queued song in the saved queue's file, with its [genre], and back. */
internal fun MediaItem.saved(): JSONObject? = track()?.toJson()?.apply { genre()?.let { put("genre", chipJson(it)) } }
internal fun savedItem(o: JSONObject): MediaItem = Track.fromJson(o).toMediaItem(o.optJSONArray("genre")?.let { runCatching { chipOf(it) }.getOrNull() })

/** What a queue was started from: the place ([Playback.from]) and the mood or genre it was opened in. Pure, so it's tested. */
internal data class PlayedFrom(val from: Pair<String, String>?, val genre: YouTube.Chip? = null) {
    /** "Indian indie · Indie Chill Mix"; one name when both are the same. */
    val line: String? get() = from?.second?.let { name -> genre?.title?.takeIf { !it.trim().equals(name.trim(), ignoreCase = true) }?.let { "$it · $name" } ?: name }

    fun save(): String = from?.let { (kind, name) -> JSONArray().put(kind).put(name).apply { genre?.let { put(chipJson(it)) } }.toString() }.orEmpty()

    companion object {
        fun read(s: String): PlayedFrom = when {
            s.startsWith("[") -> runCatching { JSONArray(s).let { a -> PlayedFrom(a.getString(0) to a.getString(1), a.optJSONArray(2)?.let(::chipOf)) } }.getOrDefault(PlayedFrom(null))
            "0000" in s -> PlayedFrom(s.substringBefore("0000") to s.substringAfter("0000")) // as saved up to 1.5.0
            else -> PlayedFrom(null)
        }
    }
}

/** Where the queue stands: the song at [index], and the ones that play [next] and before it ([prev]; -1: none). Pure, so it's tested. */
class SongStep(val ids: List<String>, val index: Int, val next: Int, val prev: Int) {
    /** The change to [now]: 1 on to the next song (or another queue), -1 back. */
    fun to(now: SongStep): Int = when {
        now.ids != ids || now.index == next -> 1
        now.index == prev || now.index < index -> -1
        else -> 1
    }
}

/**
 * Whether a Play / Pause button shows Pause: the user wants sound and it is playing or loading (no Play flash while a
 * song loads). A call or other short focus loss ([suppressed]) shows Play, as it isn't playing; unless the user tapped
 * Play during it ([armed]): then it shows Pause and resumes after the call, and a further tap pauses for good.
 */
internal fun showsPause(playWhenReady: Boolean, state: Int, suppressed: Boolean, armed: Boolean) =
    playWhenReady && (state == Player.STATE_READY || state == Player.STATE_BUFFERING) && (!suppressed || armed)

/** The queue's indices in the order they play: the shuffled order when [shuffle] is on, else the list's. */
fun playOrder(t: androidx.media3.common.Timeline, shuffle: Boolean): IntArray {
    val out = ArrayList<Int>()
    var i = t.getFirstWindowIndex(shuffle)
    while (i != androidx.media3.common.C.INDEX_UNSET && out.size < t.windowCount) { out += i; i = t.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, shuffle) }
    return out.toIntArray()
}

/**
 * The shuffled play [order] once a song is added at the list's end (index order.size): right after [current] and the
 * [ahead] songs Play next already put there (first added plays first, as YouTube Music), or last for Add to queue.
 * The rest keeps its order; Media3's own shuffle would put the song anywhere.
 */
internal fun queuedOrder(order: IntArray, current: Int, ahead: Int, next: Boolean): IntArray {
    val at = if (next) (order.indexOf(current) + 1 + ahead).coerceIn(0, order.size) else order.size
    return (order.take(at) + order.size + order.drop(at)).toIntArray()
}

/**
 * Settings › Keep my queue: where a tapped song goes so it plays now and the queue carries on after it. The list index
 * it's added at, and with shuffle on ([shuffled]: the play order) the new play order with it right after [current].
 */
internal fun keptAt(count: Int, current: Int, shuffled: IntArray?): Pair<Int, IntArray?> =
    if (shuffled == null) (current + 1).coerceIn(0, count) to null else count to queuedOrder(shuffled, current, 0, true)

/** UI-side handle on the playback service, exposed as Compose state. */
object Playback {
    private var c: MediaController? = null

    var current by mutableStateOf<Track?>(null); private set
    var playing by mutableStateOf(false); private set
    /** The user has it playing, sounding yet or not: what a Play / Pause button shows ([playing]: it sounds). */
    var wanted by mutableStateOf(false); private set
    /** The user tapped Play while a call held the sound back (see [showsPause]). */
    private var armed = false
    /** It should sound, but nothing has come yet: its address is looked up, or it's filling up. */
    var loading by mutableStateOf(false); private set
    var queue by mutableStateOf(emptyList<Track>()); private set
    var index by mutableIntStateOf(0); private set
    /** The songs that play next and before this one, in the order they'll play (shuffle and repeat included). */
    var beside by mutableStateOf(emptyList<Track>()); private set
    /** [queue]'s indices in the order they play (shuffle included): the Queue page lists them so. */
    var plays by mutableStateOf(emptyList<Int>()); private set
    /** The song a press of next brings, the one after that, and the one before this. */
    var after by mutableStateOf<Track?>(null); private set
    var later by mutableStateOf<Track?>(null); private set
    var before by mutableStateOf<Track?>(null); private set
    /** Which way the last song change went: 1 on to the next, -1 back ([SongStep]). */
    var step by mutableIntStateOf(1); private set
    private var order = SongStep(emptyList(), 0, -1, -1)
    var shuffle by mutableStateOf(false); private set
    var repeat by mutableIntStateOf(Player.REPEAT_MODE_OFF); private set
    /** What the queue was started from, shown at the top of the player: kind ("Album", "Playlist", "Search"…) to name. */
    val from: Pair<String, String>? get() = source.from
    /** The mood or genre [from] was opened in. Apart from it, so what compares [from] doesn't see it. */
    val genre: YouTube.Chip? get() = source.genre
    /** [from] as shown: "genre · place". */
    val fromLine: String? get() = source.line
    private var source by mutableStateOf(PlayedFrom.read(Settings.lastFrom))
    private fun startedFrom(f: PlayedFrom) { source = f; Settings.lastFrom = f.save() }

    /** The mood or genre of the page on screen (the shell knows): what's played or queued by hand now comes from it. */
    var genreHere: () -> YouTube.Chip? = { null }
    /** When the sleep timer stops playback (epoch ms), or 0 when no timer is set. */
    var sleepEndsAt by mutableStateOf(0L); private set

    private var appCtx: Context? = null
    private var connecting = false
    /** Commands asked for while the link to the player service was down; run once it's back. */
    private val pending = mutableListOf<(MediaController) -> Unit>()

    /**
     * Links the app to the player service. The service can be stopped or restarted by Android (in the background, or
     * after being swiped away while paused); the old link then goes dead, so this notices and links again, and any
     * button pressed meanwhile is replayed once linked (before, it silently did nothing).
     */
    fun connect(context: Context) {
        val ctx = context.applicationContext
        appCtx = ctx
        c?.let { if (it.isConnected) return else { it.release(); c = null } }
        if (connecting) return
        connecting = true
        val future = MediaController.Builder(ctx, SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java)))
            .setListener(object : MediaController.Listener {
                override fun onDisconnected(controller: MediaController) { if (c === controller) c = null }
            })
            .buildAsync()
        future.addListener({
            connecting = false
            val m = runCatching { future.get() }.getOrNull() ?: return@addListener
            c = m
            m.addListener(listener)
            sync(m, full = true)
            settleOpening(m)
            pending.toList().also { pending.clear() }.forEach { it(m) }
        }, ContextCompat.getMainExecutor(ctx))
    }

    /** Runs [f] on a live link to the player, linking again first if it dropped. */
    private fun cmd(f: (MediaController) -> Unit) {
        val m = c
        if (m != null && m.isConnected) f(m)
        else { pending += f; appCtx?.let(::connect) }
    }

    /** After a song failed to load the player sits idle: moving to another song must also start it loading again. */
    private fun revive(m: Player) { if (m.playbackState == Player.STATE_IDLE) m.prepare() }

    fun release() {
        c?.release()
        c = null
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) =
            sync(player, full = events.contains(Player.EVENT_TIMELINE_CHANGED))

        override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
            if (held?.landed(new.positionMs) == true) { held = null; c?.let(::anchor) }
            // left a song: where it stopped, for Home's Continue (played to its end: from the top next time)
            if (old.mediaItemIndex != new.mediaItemIndex) old.mediaItem?.mediaId?.let { PlayStats.stopped(it, if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) 0 else old.positionMs) }
        }
    }

    /**
     * The app was just opened (a new screen, not a pause) and found a song paused part-way: Home's "Continue where you
     * left off" shows until something plays or the song changes. Pausing while using the app never sets it.
     */
    var restored by mutableStateOf(false); private set
    private var lastCounted: String? = null
    private var opening = false

    /** Called when the app's screen is created; settles once the player link is up. */
    fun appOpened() { opening = true; c?.takeIf { it.isConnected }?.let(::settleOpening) }

    private fun settleOpening(p: Player) {
        if (!opening) return
        opening = false
        restored = !p.isPlaying && p.currentMediaItem != null
    }

    private fun sync(p: Player, full: Boolean) {
        if (full) queue = (0 until p.mediaItemCount).mapNotNull { p.getMediaItemAt(it).track() }
        index = p.currentMediaItemIndex
        val now = p.currentMediaItem?.track()
        val same = now?.id == current?.id
        val at = SongStep(if (full) queue.map { it.id } else order.ids, index, p.nextMediaItemIndex, p.previousMediaItemIndex)
        if (now?.id != current?.id) step = order.to(at)
        order = at
        beside = listOf(at.next, at.prev).distinct().filter { it != index }.mapNotNull { queue.getOrNull(it) }
        after = queue.getOrNull(at.next); before = queue.getOrNull(at.prev)
        plays = playOrder(p.currentTimeline, p.shuffleModeEnabled).asList()
        later = if (after == null) null else queue.getOrNull(p.currentTimeline.getNextWindowIndex(at.next, if (p.repeatMode == Player.REPEAT_MODE_ALL) p.repeatMode else Player.REPEAT_MODE_OFF, p.shuffleModeEnabled))
        if (now != null && now.id != current?.id) Settings.addRecent(now) // Search's "Recently played"
        if (now?.id != current?.id || p.isPlaying) restored = false // played, or another song: no longer "where you left off"
        // a song that starts playing counts once toward Top picks (not a restored song sitting paused)
        if (p.isPlaying && now != null && now.id != lastCounted) { lastCounted = now.id; PlayStats.played(now) }
        if (playing && !p.isPlaying && now != null && now.id == current?.id) PlayStats.stopped(now.id, p.currentPosition) // paused: where, for Continue
        current = now
        playing = p.isPlaying
        shuffle = p.shuffleModeEnabled
        repeat = p.repeatMode
        wanted = wants(p)
        loading = wanted && p.playbackState == Player.STATE_BUFFERING
        duration().let { if (it != knownDuration) knownDuration = it }
        anchor(p, same) // play / pause / seek / skip / speed all arrive here: the clock snaps or stops at once
        if (sleepEndsAt != 0L && System.currentTimeMillis() > sleepEndsAt) sleepEndsAt = 0L
    }

    fun play(list: List<Track>, start: Int = 0, from: Pair<String, String>? = null, ms: Long = 0L, genre: YouTube.Chip? = genreHere()) {
        if (list.isEmpty()) return
        // a new queue; startRadio sets its own seed right after (cleared here, not in cmd: a queued cmd would wipe that seed)
        Settings.radioSeed = ""
        cmd { c ->
            startedFrom(PlayedFrom(from, genre))
            val items = list.map { it.toMediaItem(genre) }; val at = start.coerceIn(0, list.size - 1)
            // playing already: the new list fades in over the old song (Settings › Crossfade when you switch); a fade starts at 0
            if (ms == 0L && PlaybackService.live?.switchWithFade(at, items) == true) return@cmd
            c.setMediaItems(items, at, ms)
            c.prepare()
            c.play()
        }
    }

    /**
     * The radio seed (see [Settings.radioSeed]) and the token for its next page, so automix continues the same radio.
     * shortcut: kept in memory only, so after a restart automix asks for the seed's radio afresh (minus songs already queued).
     */
    @Volatile var radioNext: Pair<String, String>? = null

    /**
     * Plays [t] followed by its YouTube radio (songs similar to it), or by [radio] (an album's, playlist's or artist's
     * own radio playlist id) when given. Later auto-added songs keep using that seed so they stay related, instead of
     * drifting with whatever plays last.
     */
    fun startRadio(t: Track, radio: String? = null, ms: Long = 0L, genre: YouTube.Chip? = genreHere()) {
        if (t.source != "yt") return play(listOf(t), from = "Radio" to t.title, ms = ms, genre = genre)
        val c0 = c
        if (c0 != null && c0.currentMediaItem?.mediaId == t.id) {
            // radio for the song that's already playing: it keeps playing; only the rest of the queue is replaced
            val i = c0.currentMediaItemIndex
            if (i + 1 < c0.mediaItemCount) c0.removeMediaItems(i + 1, c0.mediaItemCount)
            if (i > 0) c0.removeMediaItems(0, i)
            startedFrom(PlayedFrom("Radio" to t.title, genre))
        } else {
            // start the song at once; the similar songs join the queue behind it when they arrive
            play(listOf(t), from = "Radio" to t.title, ms = ms, genre = genre)
        }
        val seed = radio ?: t.ref
        Settings.radioSeed = seed
        appScope.launch {
            val r = withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { com.wetune.youtube.YouTube.radio(seed) }.getOrNull() } ?: return@launch
            val c = c ?: return@launch
            if (c.currentMediaItem?.mediaId != t.id || Settings.radioSeed != seed) return@launch // user moved on
            radioNext = r.next?.let { seed to it }
            // automix fetches the same radio when the song starts: skip what it already added, or every song comes twice
            val have = (0 until c.mediaItemCount).mapTo(HashSet()) { c.getMediaItemAt(it).mediaId }
            c.addMediaItems(r.tracks.filter { it.id !in have }.map { it.toMediaItem() })
        }
    }

    /**
     * A mix tile (VL + a radio id: RDAMVM…, RDEM…, RDTMAK…) plays its radio from `next` at once, as YouTube Music does:
     * those ids have no playlist page. False for any other card (RDCLAK… are real playlists), which opens its page.
     */
    fun playMix(card: com.wetune.sources.Card): Boolean {
        val id = card.browseId.removePrefix("VL")
        if (id == card.browseId || !id.startsWith("RD") || id.startsWith("RDCLAK")) return false
        val genre = genreHere() // now: another page may be open once the songs are in
        appScope.launch {
            val r = withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { com.wetune.youtube.YouTube.radio(id) }.getOrNull() }
            if (r == null || r.tracks.isEmpty()) return@launch toast("Couldn't load ${card.title}")
            play(r.tracks, from = "Radio" to card.title, genre = genre)
            Settings.radioSeed = id // after play(), which clears it: automix continues this mix
            radioNext = r.next?.let { id to it }
        }
        return true
    }

    fun playNext(t: Track) = t.toMediaItem(genreHere()).let { item -> cmd { c ->
        if (c.mediaItemCount == 0) play(listOf(t), genre = item.genre())
        else {
            // shuffle on: the service places it in the shuffled order (the controller can't set a shuffle order)
            if (PlaybackService.live?.queueShuffled(item, next = true) != true) c.addMediaItem(c.currentMediaItemIndex + 1, item)
            toast("Plays next")
        }
    } }

    /**
     * A song tapped on its own, outside a playlist / album (Search, Home, an artist's top songs, Moments, history), from
     * [ms] (Moments: where its preview was). Settings › Keep my queue on: it plays now and the queue carries on after it;
     * off, or nothing queued: the queue becomes the song and its radio. Lists play themselves with [play].
     */
    fun playSong(t: Track, ms: Long = 0L) {
        if (!Settings.keepQueue) return startRadio(t, ms = ms)
        val genre = genreHere()
        cmd { c -> if (PlaybackService.live?.playNow(t.toMediaItem(genre), ms) != true) startRadio(t, ms = ms, genre = genre) }
    }

    fun enqueue(t: Track) = t.toMediaItem(genreHere()).let { item -> cmd { c ->
        if (c.mediaItemCount == 0) play(listOf(t), genre = item.genre())
        else { if (PlaybackService.live?.queueShuffled(item, next = false) != true) c.addMediaItem(item); toast("Added to queue") }
    } }

    // not after an error (idle) or the queue's end
    internal fun wants(p: Player): Boolean {
        val suppressed = p.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE
        if (!p.playWhenReady || !suppressed) armed = false
        return showsPause(p.playWhenReady, p.playbackState, suppressed, armed)
    }

    fun toggle() = cmd { toggle(it) }

    /** Play / Pause on [c]: the app's link to the player, or the player itself (the widget). */
    internal fun toggle(c: Player) {
        when {
            wants(c) -> { armed = false; c.pause() }
            // during a call it is already set to resume: the tap only makes that visible (no player event follows)
            c.playWhenReady && c.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE -> { armed = true; wanted = wants(c); Widget.show() }
            else -> { revive(c); if (c.playbackState == Player.STATE_ENDED) c.seekToDefaultPosition(); c.play() } // the queue is over: its last song again, as the notification does
        }
    }

    // moving to another song also restarts loading if the player went idle after a failed song
    fun next() = cmd { next(it) }
    internal fun next(c: Player) { if (PlaybackService.live?.fadeNext() != true) { c.seekToNext(); revive(c) } }
    /** The previous song; past the first few seconds of a song, back to its start first (as every player does). */
    fun prev() = cmd { prev(it) }
    internal fun prev(c: Player) { if (PlaybackService.live?.fadePrev() != true) { c.seekToPrevious(); revive(c) } }
    /** Whether [prev] only goes back to this song's start. */
    val prevRestarts: Boolean get() = before == null || position() > (c?.maxSeekToPreviousPosition ?: 3_000L)
    // with the index: a restored (not yet prepared) song counts as unseekable, so seekTo(ms) alone was dropped while paused
    fun seek(ms: Long) {
        val h = HeldSeek(ms, current?.id, System.nanoTime() / 1_000_000)
        held = h
        clock = h.clock(duration())
        appScope.launch { kotlinx.coroutines.delay(HeldSeek.TIMEOUT_MS + 50); c?.let(::anchor) } // the seek never landed: back to the player's own
        cmd { c -> if (PlaybackService.live?.smoothSeek(ms) != true) c.seekTo(c.currentMediaItemIndex, ms) }
    }
    fun skipTo(i: Int) = cmd { c -> if (PlaybackService.live?.switchWithFade(i) != true) { c.seekTo(i, 0); revive(c); c.play() } }
    private var removed: MediaItem? = null // Undo puts it back with its genre
    fun remove(i: Int) = cmd { c -> if (i in 0 until c.mediaItemCount) { removed = c.getMediaItemAt(i); c.removeMediaItem(i) } }
    fun move(from: Int, to: Int) = cmd { c -> c.moveMediaItem(from, to) }
    fun insert(i: Int, t: Track) = cmd { c -> c.addMediaItem(i.coerceIn(0, c.mediaItemCount), t.toMediaItem(removed?.takeIf { it.mediaId == t.id }?.genre())) }
    fun toggleShuffle() = cmd { c -> c.shuffleModeEnabled = !c.shuffleModeEnabled }

    /** off → all → one → off */
    fun cycleRepeat() = cmd { c ->
        c.repeatMode = when (c.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun position(): Long = c?.currentPosition ?: 0

    /** Where the song was at a moment, advanced every frame by [rememberPosition] (the player reports it only now and then). */
    var clock by mutableStateOf(PlayClock(0, 0, false, 1f, 0)); private set

    /** The seek on its way, if any: [clock] stays on its spot until the player is there (a seek fades the sound out first, ~¼ s). */
    private var held: HeldSeek? = null

    /** [same]: the song the last clock was of; another one starts at its own spot, never gliding on from the old one's. */
    private fun anchor(p: Player, same: Boolean = true) {
        held = held?.takeIf { it.holds(current?.id, System.nanoTime() / 1_000_000) }
        val now = System.nanoTime() / 1_000_000
        clock = held?.clock(duration()) ?: PlayClock(p.currentPosition, now, p.isPlaying, p.playbackParameters.speed, duration()).let { if (same) it.after(clock, now) else it }
    }

    /** The slow check against the player: re-anchors only if the clock drifted, so the bar never twitches. */
    fun resync() {
        val p = c ?: return
        duration().let { if (it != knownDuration) { knownDuration = it; anchor(p) } } // the link can learn the length without an event
        if (held != null) return
        if (kotlin.math.abs(clock.at(System.nanoTime() / 1_000_000) - p.currentPosition) > 120) anchor(p)
    }
    // the player's own once known (C.TIME_UNSET before that), else the length the song came with
    fun duration(): Long = c?.duration?.takeIf { it > 0 } ?: current?.durationMs?.takeIf { it > 0 } ?: 0

    /** [duration] as state, refreshed with the position, so derived values (the seek bar) update when it becomes known. */
    var knownDuration by mutableLongStateOf(0L)

    /** The output the user picked in Audio (an AudioDeviceInfo id), or -1: Android routes as usual. Not kept across restarts (ids change). */
    var outputId by mutableIntStateOf(-1); private set

    fun setOutput(id: Int) {
        outputId = id
        c?.sendCustomCommand(SessionCommand(CMD_OUTPUT, Bundle.EMPTY), bundleOf("id" to id))
    }
    fun buffered(): Long = c?.bufferedPosition ?: 0
    /** Plays version [choice] of YouTube song [t] (from Audio options) right away, at the same spot, and from now on. */
    fun useVersion(t: Track, choice: String?) {
        Resolver.choose(t.ref, choice)
        c?.sendCustomCommand(SessionCommand(CMD_RELOAD, Bundle.EMPTY), Bundle.EMPTY)
    }

    fun speed(): Float = c?.playbackParameters?.speed ?: 1f

    /** 0 cancels the timer. */
    fun sleep(minutes: Int) {
        c?.sendCustomCommand(SessionCommand(CMD_SLEEP, Bundle.EMPTY), bundleOf("m" to minutes))
        sleepEndsAt = if (minutes > 0) System.currentTimeMillis() + minutes * 60_000L else 0L
        toast(if (minutes > 0) "Stops in $minutes min" else "Sleep timer off")
    }
}

/** How far [pos] is through a song of [length] ms, for every bar: 0 while the length isn't known (0), never full. */
fun songFraction(pos: Long, length: Long): Float = if (length <= 0) 0f else (pos.toFloat() / length).coerceIn(0f, 1f)

/**
 * The length to show for a song [listed] (Track.durationMs) and really [length] ms long: the listed one, as every row shows it, while
 * they differ only by YouTube's rounding to whole seconds, so the total never changes as the song loads; else the real one.
 */
fun shownLength(length: Long, listed: Long): Long = if (listed > 0 && (length <= 0 || kotlin.math.abs(length - listed) < 2_000)) listed else length

/** The time played to show at [pos] of a [length] ms song beside its [shown] length: at the song's end exactly that, never past it. */
fun shownAt(pos: Long, length: Long, shown: Long): Long = if (shown <= 0) pos else if (pos >= length) shown else minOf(pos, shown)

/**
 * [pos] ms at [atMs] (a monotonic ms clock), moving at [speed] while [playing], kept within 0..[duration] (0 = unknown).
 * [at] is the song's own spot (words, lyrics); [shown] is a bar's: [off] ms from it where the last clock left it ([after]), closing in a fifth
 * faster or slower than the song, so a small correction never shows as a step, and never moves back.
 */
data class PlayClock(val pos: Long, val atMs: Long, val playing: Boolean, val speed: Float, val duration: Long, val off: Long = 0) {
    fun at(nowMs: Long): Long = spot(nowMs, 0)
    fun shown(nowMs: Long): Long = spot(nowMs, off)

    private fun spot(nowMs: Long, off: Long): Long {
        val run = if (playing) ((nowMs - atMs).coerceAtLeast(0) * speed).toLong() else 0
        val left = (kotlin.math.abs(off) - run / 5).coerceAtLeast(0) * (if (off < 0) -1 else 1)
        return (pos + run + left).let { if (duration > 0) it.coerceAtMost(duration) else it }.coerceAtLeast(0)
    }

    /** This clock taking over from [last] at [nowMs]: a bar goes on from where it was, unless that's too far (a seek, another song). */
    fun after(last: PlayClock, nowMs: Long): PlayClock = (last.shown(nowMs) - at(nowMs)).let { if (kotlin.math.abs(it) <= GLIDE_MS) copy(off = it) else this }

    /** How long until the next whole second of the song. */
    fun toSecond(nowMs: Long): Long = ((1000 - at(nowMs) % 1000) / speed.coerceAtLeast(0.1f)).toLong() + 1

    /** How often a bar [px] wide is worth drawing: each quarter of a pixel it moves, 4 to 30 times a second. */
    fun barStep(px: Float): Long = (duration / (px.coerceAtLeast(1f) * 4 * speed.coerceAtLeast(0.1f))).toLong().coerceIn(33, 250)

    companion object { const val GLIDE_MS = 250L }
}

/**
 * A seek to [pos] ms in [song], asked for at [atMs] (the same clock as [PlayClock]): that spot is shown, still, until the
 * player reports the jump there ([landed]), another song plays, or [TIMEOUT_MS] pass (the seek failed). Pure, so it's tested.
 */
data class HeldSeek(val pos: Long, val song: String?, val atMs: Long) {
    /** The player jumped to [at] ms: this seek, not an earlier one still arriving. */
    fun landed(at: Long) = kotlin.math.abs(at - pos) < NEAR_MS
    fun holds(song: String?, nowMs: Long) = song == this.song && nowMs - atMs < TIMEOUT_MS
    fun clock(duration: Long) = PlayClock(pos, atMs, false, 1f, duration)

    companion object { const val NEAR_MS = 250L; const val TIMEOUT_MS = 3_000L }
}

/**
 * The song's position, advanced every display frame from [Playback.clock] while playing (smooth, instead of stepping
 * 4×/s as when it was polled), still while paused (no frames run). Read it in the draw phase so only drawing repeats.
 */
@Composable
fun rememberPosition(): State<Long> = produceState(Playback.clock.at(System.nanoTime() / 1_000_000)) {
    var synced = 0L
    while (true) {
        val k = Playback.clock
        if (!k.playing) { value = k.at(0); snapshotFlow { Playback.clock }.first { it != k }; continue }
        withFrameNanos { f ->
            val now = f / 1_000_000 // frame time: the same clock as System.nanoTime, evenly spaced at the display's rate
            value = Playback.clock.at(now)
            if (now - synced > 1000) { synced = now; Playback.resync() }
        }
    }
}
