package com.wetune

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import com.wetune.sources.Card
import com.wetune.sources.Track
import org.json.JSONObject
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** SharedPreferences exposed as Compose state, so the UI updates when a setting changes. */
const val COVER_AUTO = Int.MIN_VALUE

object Settings {
    private val prefs by lazy { App.ctx.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    // every setting by key (filled as the delegates below are created), so a settings file can be applied
    private val all = linkedMapOf<String, Pref>()

    // shortcut: cookie and Subsonic password sit in app-private prefs (unencrypted); move to Keystore-backed storage if needed.
    var cookie by Str("cookie", "")
    var subsonicUrl by Str("subsonic_url", "")
    var subsonicUser by Str("subsonic_user", "")
    var subsonicPass by Str("subsonic_pass", "")
    var spotifyDc by Str("spotify_dc", "") // the Spotify login cookie (sp_dc), only for Canvas; only ever sent to Spotify
    var theme by Str("theme", "system") // system | light | dark
    var libraryLayout by Str("library_layout", "list") // list | grid (2 across) | grid3 (3 across)
    var glassTint by IntPref("glass_tint", 62) // frosted surfaces: how much tint over the blur, 0..100 %
    var glassBlur by IntPref("glass_blur", 40) // frosted surfaces: blur radius in dp, 0..60
    var glassNoise by IntPref("glass_noise", 20) // every surface's grain, 0..100 % (50 = the original look)
    var bgNoise by IntPref("bg_noise", 50) // the app background's grain, 0..100 % (50 = the original look)
    var bgColor by IntPref("bg_color", 50) // how much of the app background's colour wash shows, 0..100 % (50 = the original look)
    var bgBlur by IntPref("bg_blur", 50) // the app background's colour wash: how soft and spread, 0..100 % (50 = the original look)
    var lyricsRoman by Bool("lyrics_roman", false) // lyrics in Latin letters on every screen (full lyrics: a reading under each line)
    var romanKeep by Str("roman_keep", "") // scripts the reader knows, left as written (comma-separated, see lyricScript): TAMIL,DEVANAGARI,…
    var lyricsWords by Bool("lyrics_words", true) // prefer word-by-word lyrics and light them up letter by letter
    var lyricsOrder by Str("lyrics_order", "") // lyric sources in the order to prefer, comma-separated; "" = automatic (best match)
    var songMenuPills by Str("song_menu_pills", "next,like,playlist") // the song menu's top buttons (≤3 action ids, see SongActions)
    var songMenuOrder by Str("song_menu_order", "") // its rows in the user's order (action ids); "" = the default order
    var cacheV2 by Bool("cache_v2", false) // audio cache re-keyed by stream (see PlaybackService)
    var cacheMb by IntPref("cache_mb", 512) // audio cache limit; read when the cache opens (the next start)
    var radioSeed by Str("radio_seed", "") // YouTube id the current radio started from, so auto-added songs stay related
    var lastFrom by Str("last_from", "") // what the current queue was started from, kind + NUL + name
    // Now Playing look (np2_ keys: the 0.x app left differently typed np_* keys on devices)
    var npHideStatus by Bool("np2_hide_status", true)
    var npGrabber by Bool("np2_grabber", true) // the drag handle at the top of Now Playing
    var npPlayingFrom by Bool("np2_playing_from", true) // "Playing from" (album, playlist, radio…) at the top of Now Playing
    var npShuffleRepeat by Bool("np2_shuffle_repeat", true) // Shuffle and Repeat beside the play controls (they stay in the queue either way)
    var npVideoCover by Bool("np2_video_cover", true) // the song's music video plays in place of the cover (muted, looping)
    var npVideoWifiOnly by Bool("np2_video_wifi_only", true) // ...only on Wi-Fi (saves mobile data)
    var canvasSource by Str("canvas_source", "spotify") // spotify | apple: whose Canvas plays when a song has both
    var npImmersiveAuto by Bool("np2_immersive_auto", false) // ...going in by itself when a song has a Canvas
    var npImmersiveStyle by Str("np2_immersive_style", "corner") // corner | edge | pill | title | seek | island (see immersiveStyleMigration)
    var immersiveLyrics by IntPref("immersive_lyrics", 0) // lyric lines over the Canvas in immersive view: 0 | 1 | 3
    var npBackground by Str("np2_background", "gradient") // flow | gradient | blur | tone | … (older choices map to the nearest; see backdrop)
    var coverSize by IntPref("np2_cover_size", 80) // % of the screen width, 55..120 (past 100 bleeds off the edges)
    var coverRadius by IntPref("np2_cover_radius", 10) // % of half the cover: 0 sharp .. 100 circle
    // each corner on its own (top left, top right, bottom right, bottom left; same % as coverRadius) instead of coverRadius
    var coverCornersSplit by Bool("np2_cover_corners_split", false)
    var coverCornerTL by IntPref("np2_cover_corner_tl", 10)
    var coverCornerTR by IntPref("np2_cover_corner_tr", 10)
    var coverCornerBR by IntPref("np2_cover_corner_br", 10)
    var coverCornerBL by IntPref("np2_cover_corner_bl", 10)
    var coverShadowStrength by IntPref("np2_cover_shadow_strength", 0) // Plain cover's shadow, 0 (off)..100 (np2_cover_shadow folded in, see migrate)
    var coverSmooth by Bool("np2_cover_smooth", false) // Plain cover with continuous (squircle) corners
    var recordVariant by Str("np2_record_variant", "centre") // the Record cover: centre (disc) | edge (off the left edge) | sleeve
    // where the cover sits between the screen's edges, 0..100: 0 = its top on the screen's top edge, 100 = its bottom on the
    // bottom edge. COVER_AUTO = halfway between the top of the screen and the controls card. (np2_cover_pos was dp from
    // the centre, left behind.)
    var coverPlace by IntPref("np2_cover_place", COVER_AUTO)
    // the Full width cover's own size and place (its own keys: the boxed cover's values would move it on update): its
    // height as % of its shape's (or of the space, for Fill the space), and where it sits like coverPlace (COVER_AUTO = the top)
    var edgeSize by IntPref("np2_edge_size", 100)
    var edgePlace by IntPref("np2_edge_place", COVER_AUTO)
    var coverAspect by Str("np2_cover_aspect", "9:16") // 1:1 | 4:5 | 3:4 | 9:16 | 16:9 | device (the phone screen's shape) | original (the artwork's own shape, uncropped)
    var coverStyle by Str("np2_cover_style", "edge") // plain | glow | tilt | polaroid | stack | record | cue | edge | reflect (see CoverStyles, coverStyleMigration)
    var sheetRadius by IntPref("np2_sheet_radius", -1) // controls sheet corners in dp, 0..48; -1 = match the screen's own corners
    var npCardInset by IntPref("np2_card_inset", 15) // dp from the screen edges, 0..24
    var npCardTint by Str("np2_card_tint", "black") // none (no card) | auto (frosted, as the navbar) | black | white | accent | dominant | neutral (cover tones)
    var npCardStrength by IntPref("np2_card_strength", 10) // tint strength for the non-frosted tints, 0..100 %
    var npCardBlur by IntPref("np2_card_blur", 25) // dp, 0 (no blur)..80
    var npCardShadowStrength by IntPref("np2_card_shadow_strength", 50) // Appearance › Depth: the logo's depth under the Now Playing surface, 0 (off)..100
    var inlineLyrics by IntPref("np2_inline_lyrics", 1) // lines of lyrics in the normal sheet: 0 (off) | 1 | 3
    var seekStyle by Str("np2_seek", "auto") // auto (Thick) | thin (Line) | thick | wave | waves | capsule (time inside) | bars (waveform)
    var npControls by Str("np2_controls", "default") // Now Playing control layout: default | tiles | capsule | card | pale (see ControlLayouts)
    var seekColor by Str("np2_seek_color", "theme") // theme (white / black) | cover (the cover's accent tone)
    // the lyrics' look (full lyrics and the lines under the title)
    var lyricsAlign by Str("lyrics_align", "start") // start | center | end
    var lyricsSize by IntPref("lyrics_size", 30) // full lyrics, sp: 24 | 30 | 36
    // the Now Playing title and the sung lyric line: cover (the cover's gradient) | accent | dominant | vibrant | muted | white
    // (the old Sung line's "cover" and "white" kept their keys: nothing to migrate; see SungColors)
    var lyricsSung by Str("lyrics_sung", "cover")
    var lyricsAnim by Str("lyrics_anim", "focus") // the sung line's animation: focus | bloom | wipe | breath | classic (see LyricAnims)
    var npCardMaterial by Str("np2_card_material", "frost") // the controls card: frost (Vibrant frost) | pigment | seamless | classic (the tint settings below)
    // the best quality to reach per network: data (≈70 kbps) | high (best YouTube, ≈160 kbps) | max (JioSaavn 320 kbps when found)
    // | lossless (FLAC from the user's add-ons when found).
    // Defaults carry over the older "Play songs from" (play_from) + high-quality switches (wifi_high, mobile_high).
    var maxWifi by Str("max_wifi", if (prefs.getString("play_from", "yt") == "saavn") "max" else if (prefs.getBoolean("wifi_high", true)) "high" else "data")
    var maxMobile by Str("max_mobile", if (prefs.getBoolean("mobile_high", false)) (if (prefs.getString("play_from", "yt") == "saavn") "max" else "high") else "data")
    var saavnOn by Bool("saavn_on", true) // JioSaavn 320 kbps as a step on the quality ladder (Settings → Sources)
    var saavnRank by IntPref("saavn_rank", 99) // JioSaavn's place among the add-ons in Settings → Sources (0 = first; past the end = after all of them)
    var normalize by Bool("normalize", true)
    var skipSilence by Bool("skip_silence", true)
    var seenVersion by Str("seen_version", "") // the version whose "What's new" was shown (or skipped)
    var updateCheckedDay by Str("update_checked_day", "") // the day (epoch days) GitHub was last asked for a new release
    // the screen while Now Playing is open: sleeps (as the phone does) | on (stays on) | 15 | 30 | 60 | 120 (seconds, then Standby)
    var npScreen by Str("np_screen", "sleeps")
    var aodStyle by Str("aod_style", "record") // tiles | tiles2 | tiles_cover | disc | disc_rising | record | poster | stack (see standbyStyleMigration)
    var aodClock by Bool("aod_clock", true)
    var aodLyrics by Bool("aod_lyrics", true) // the line being sung, as still text
    var aodSystemBrightness by Bool("aod_system_brightness", true) // standby keeps the phone's brightness (off: dims to 8 % and greys)
    var autoDownloadLiked by Bool("auto_download_liked", false) // liked songs download by themselves on Wi-Fi
    var bestPartMarker by Bool("best_part_marker", true) // the most replayed stretch drawn brighter on the seek bar
    var startAtBestPart by Bool("start_at_best_part", false) // every song (with one) starts at its best part
    var crossfadeOnSkip by Bool("crossfade_on_skip", true) // next / previous / picking a song crossfades too, as quickly as a seek fades
    var crossfade by Str("crossfade", "6") // seconds the end of a song overlaps the next one: 0 (off) | 3 | 6 | 9 | 12
    var autoplay by Bool("autoplay", true)
    var autoplayMix by Str("autoplay_mix", "radio") // what autoplay adds: radio (songs like the seed) | artist (more by this artist)
    var pauseOnUnplug by Bool("pause_on_unplug", true) // pause when headphones or Bluetooth audio disconnect
    var stopOnSwipe by Bool("stop_on_swipe", false) // swiping WeTune out of recents stops playback too
    var sendHistory by Bool("send_history", true) // report plays to YouTube Music (history and recommendations)
    var autoRotate by Bool("auto_rotate", false)
    var recentSearches by Str("recent_searches", "") // newline-separated, newest first
    var recentItems by Str("recent_items", "") // songs played and albums / playlists / artists opened, one recentJson per line, newest first
    var searchPicks by Str("search_picks", "") // the same, but only what was played or opened from Search's results (videos too)

    fun addRecentSearch(q: String) {
        recentSearches = pushRecent(recentSearches.lines().filter { it.isNotBlank() }, q, 6) { it.lowercase() }.joinToString("\n")
    }

    /** [searchPicks] read back: [Track]s, [Video]s and [Card]s. */
    fun picks(): List<Any> = searchPicks.lines().mapNotNull(::recentOf)

    fun addPick(x: Any) { searchPicks = pushRecent(picks(), x, 20, ::recentKey).joinToString("\n", transform = ::recentJson) }

    fun removeRecentSearch(q: String) { recentSearches = recentSearches.lines().filter { it.isNotBlank() && it != q }.joinToString("\n") }

    /** [recentItems] read back: [Track]s and [Card]s. */
    fun recents(): List<Any> = recentItems.lines().mapNotNull(::recentOf)

    fun addRecent(x: Any) { recentItems = pushRecent(recents(), x, 20, ::recentKey).joinToString("\n", transform = ::recentJson) }

    /** The value [key] has when the user never changed it (null for an unknown key). */
    fun defaultOf(key: String): Any? = all[key]?.default

    // never written to a settings file: sign-in secrets and what's playing / was searched
    private val PRIVATE = setOf("seen_version", "update_checked_day", "cookie", "subsonic_pass", "spotify_dc", "radio_seed", "last_from", "recent_searches", "recent_items", "search_picks", "cache_v2")

    /** Every setting the user changed (incl. the Now Playing style), minus sign-in secrets and passing state, as JSON. */
    fun exportJson(): String = settingsJson(all.keys.filter { it !in PRIVATE && prefs.contains(it) }.associateWith { prefs.all[it] })

    /** Applies a file from [exportJson]; unknown keys and wrong types are skipped. Returns how many settings were applied. */
    fun importJson(text: String): Int {
        // an older file's merged keys (LEGACY) are applied too, so migrate() folds them in as it does at start
        val values = parseSettingsJson(text, all.mapValues { it.value.kind } + LEGACY).filterKeys { it !in PRIVATE }
        val e = prefs.edit()
        values.forEach { (k, v) -> when (v) { is String -> e.putString(k, v); is Boolean -> e.putBoolean(k, v); is Int -> e.putInt(k, v) } }
        // a file from before the Record merge: its cover style ("record" = the old sleeve) must be read the old way
        if ("np2_record_variant" !in values) e.remove("np2_record_variant")
        e.apply()
        values.keys.forEach { all[it]?.reload() }
        migrate()
        return values.size
    }

    // keys older versions saved that were merged into others: read once by migrate(), then removed (kinds for importJson)
    private val LEGACY = mapOf(
        "np2_card" to 'b', "np2_card_shadow" to 'b', "np2_cover_shadow" to 'b', "np_keep_on" to 'b', "aod_after" to 's', "roman_inline" to 'b',
    )
    // keys nothing reads any more: removed
    private val DEAD = listOf("inline_words", "lyrics_motion", "lyrics_leading", "text_scale", "start_tab", "player_style")

    /** Brings settings saved by older versions up to date (at start, and after a settings file is applied). */
    fun migrate() {
        val (b, s) = fullWidthMigration(npBackground, coverStyle)
        if (b != npBackground) { npBackground = b; coverStyle = s }
        standbyStyleMigration(aodStyle).let { if (it != aodStyle) aodStyle = it }
        immersiveStyleMigration(npImmersiveStyle).let { if (it != npImmersiveStyle) npImmersiveStyle = it }
        seekStyleMigration(seekStyle).let { if (it != seekStyle) seekStyle = it }
        listOf(24, 30, 36).minBy { kotlin.math.abs(it - lyricsSize) }.let { if (it != lyricsSize) lyricsSize = it } // the size slider became Small · Medium · Large
        // the Record merge runs once: the variant is always written, so a later "record" is never read as the old sleeve
        if (!prefs.contains("np2_record_variant")) {
            val (style, variant, smooth) = coverStyleMigration(coverStyle)
            if (style != coverStyle) coverStyle = style
            recordVariant = variant
            if (smooth) coverSmooth = true
        }
        val p = prefs
        if (p.contains("np2_card")) npCardTint = cardTintMigration(p.getBoolean("np2_card", true), npCardTint)
        // the shadow switches fold into their sliders (0 = off); a strength never set was the old default, 50
        if (p.contains("np2_card_shadow")) npCardShadowStrength = shadowMigration(p.getBoolean("np2_card_shadow", true), p.getInt("np2_card_shadow_strength", 50))
        if (p.contains("np2_cover_shadow")) coverShadowStrength = shadowMigration(p.getBoolean("np2_cover_shadow", false), p.getInt("np2_cover_shadow_strength", 50))
        if (p.contains("np_keep_on") || p.contains("aod_after")) npScreen = screenMigration(p.getBoolean("np_keep_on", false), p.getString("aod_after", "30") ?: "30")
        if (p.getBoolean("roman_inline", false)) lyricsRoman = true
        val gone = (LEGACY.keys + DEAD).filter { p.contains(it) }
        if (gone.isNotEmpty()) p.edit().apply { gone.forEach(::remove) }.apply()
    }

    private abstract class Pref(val key: String, val kind: Char) {
        init { all[key] = this }
        abstract fun reload()
        abstract val default: Any
    }

    private class Str(key: String, override val default: String) : Pref(key, 's'), ReadWriteProperty<Any?, String> {
        private val state by lazy { mutableStateOf(prefs.getString(key, default) ?: default) }
        override fun reload() { state.value = prefs.getString(key, default) ?: default }
        override fun getValue(thisRef: Any?, property: KProperty<*>) = state.value
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: String) {
            state.value = value
            prefs.edit().putString(key, value).apply()
        }
    }

    private class IntPref(key: String, override val default: Int) : Pref(key, 'i'), ReadWriteProperty<Any?, Int> {
        private val state by lazy { mutableStateOf(prefs.getInt(key, default)) }
        override fun reload() { state.value = prefs.getInt(key, default) }
        override fun getValue(thisRef: Any?, property: KProperty<*>) = state.value
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Int) {
            state.value = value
            prefs.edit().putInt(key, value).apply()
        }
    }

    private class Bool(key: String, override val default: Boolean) : Pref(key, 'b'), ReadWriteProperty<Any?, Boolean> {
        private val state by lazy { mutableStateOf(prefs.getBoolean(key, default)) }
        override fun reload() { state.value = prefs.getBoolean(key, default) }
        override fun getValue(thisRef: Any?, property: KProperty<*>) = state.value
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Boolean) {
            state.value = value
            prefs.edit().putBoolean(key, value).apply()
        }
    }
}

/** [x] first, then [list] without any earlier entry with the same [key], at most [cap] long. */
fun <T> pushRecent(list: List<T>, x: T, cap: Int, key: (T) -> Any): List<T> = (listOf(x) + list.filter { key(it) != key(x) }).take(cap)

/** A music video picked from Search: a [Track] that lists and plays as a video (16:9 frame). */
data class Video(val track: Track)

fun recentKey(x: Any): Any = when (x) { is Track -> x.id; is Video -> x.track.id; is Card -> x.browseId; else -> x }

/** A recent song or album / playlist / artist as one line of JSON; [recentOf] reads it back (null if unreadable). */
fun recentJson(x: Any): String = when (x) {
    is Track -> JSONObject().put("t", x.toJson())
    is Video -> JSONObject().put("v", x.track.toJson())
    is Card -> JSONObject().put("c", JSONObject().put("b", x.browseId).put("t", x.title).put("s", x.subtitle).put("a", x.art))
    else -> throw IllegalArgumentException("not a song or page: $x")
}.toString()

fun recentOf(line: String): Any? = runCatching {
    val o = JSONObject(line)
    o.optJSONObject("t")?.let(Track::fromJson)
        ?: o.optJSONObject("v")?.let { Video(Track.fromJson(it)) }
        ?: o.getJSONObject("c").let { Card(it.getString("b"), it.optString("t"), it.optString("s"), if (it.isNull("a")) null else it.optString("a").ifEmpty { null }) }
}.getOrNull()

/** Full-width cover was a background ("edge"); it's now a cover style ("edge") over the same cover-edge colour ("tone"). */
fun fullWidthMigration(background: String, coverStyle: String): Pair<String, String> =
    if (background == "edge") "tone" to "edge" else background to coverStyle

/** Standby's looks before the round-2 redesign, read as the nearest new one; unknown keys become the default, Record. */
fun standbyStyleMigration(style: String): String = when (style) {
    "split", "strip" -> "stack"
    "frame" -> "tiles_cover"
    "lyric" -> "poster"
    "tiles", "tiles2", "tiles_cover", "disc", "disc_rising", "record", "poster", "stack" -> style
    else -> "record"
}

/** The settings file: {"wetune_settings": 1, "values": {key: value}}. */
fun settingsJson(values: Map<String, Any?>): String =
    JSONObject().put("wetune_settings", 1).put("values", JSONObject().apply { values.forEach { (k, v) -> if (v != null) put(k, v) } }).toString(2)

/** The values in a settings file, only for keys in [kinds] whose type matches ('s' text, 'b' on/off, 'i' whole number). */
fun parseSettingsJson(text: String, kinds: Map<String, Char>): Map<String, Any> {
    val root = JSONObject(text)
    require(root.has("wetune_settings")) { "This isn't a WeTune settings file" }
    val v = root.getJSONObject("values")
    return kinds.mapNotNull { (k, kind) ->
        if (!v.has(k)) return@mapNotNull null
        when (val x = v.get(k)) {
            is String -> x.takeIf { kind == 's' }
            is Boolean -> x.takeIf { kind == 'b' }
            is Number -> x.toInt().takeIf { kind == 'i' && x.toDouble() == it.toDouble() }
            else -> null
        }?.let { k to it }
    }.toMap()
}

/** Immersive Canvas's overlay: the old Floating capsule is now the Floating pill, Title on the Canvas stays; unknown keys get the default, Corner stack. */
fun immersiveStyleMigration(style: String): String = when (style) {
    "capsule" -> "pill"
    "type" -> "title"
    "corner", "edge", "pill", "title", "seek", "island" -> style
    else -> "corner"
}

/** Wavy and Squiggly became one "wave" (Wavy's wider amplitude); unknown looks get Automatic. */
fun seekStyleMigration(style: String): String = when (style) {
    "wavy", "squiggly" -> "wave"
    "auto", "thin", "thick", "wave", "waves", "capsule", "bars" -> style
    else -> "auto"
}

/**
 * The cover style before the merge → (style, Record variant, smooth corners): Disc, Vinyl and Sleeve and record are one
 * Record (centre / edge / sleeve); Squircle is Plain with smooth corners. Run once (see [Settings.migrate]).
 */
fun coverStyleMigration(style: String): Triple<String, String, Boolean> = when (style) {
    "disc" -> Triple("record", "centre", false)
    "vinyl" -> Triple("record", "edge", false)
    "record" -> Triple("record", "sleeve", false)
    "squircle" -> Triple("plain", "centre", true)
    else -> Triple(style, "centre", false)
}

/** The card's on / off switch became the "None" tint: off → none, on keeps the tint. */
fun cardTintMigration(card: Boolean, tint: String): String = if (card) tint else "none"

/** A shadow switch and its strength became one slider where 0 is off. */
fun shadowMigration(on: Boolean, strength: Int): Int = if (on) strength.coerceIn(0, 100) else 0

/** Keep the screen on + Standby after became one choice: sleeps | on | 15 | 30 | 60 | 120. */
fun screenMigration(keepOn: Boolean, after: String): String = when {
    !keepOn -> "sleeps"
    after in setOf("15", "30", "60", "120") -> after
    else -> "on"
}
