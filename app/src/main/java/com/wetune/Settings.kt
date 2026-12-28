package com.wetune

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import com.wetune.sources.Card
import com.wetune.sources.Track
import org.json.JSONObject
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** SharedPreferences exposed as Compose state, so the UI updates when a setting changes. */
object Settings {
    private val prefs by lazy { App.ctx.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    // every setting by key (filled as the delegates below are created), so a settings file can be applied
    private val all = linkedMapOf<String, Pref>()

    // shortcut: cookie and Subsonic password sit in app-private prefs (unencrypted); move to Keystore-backed storage if needed.
    var cookie by Str("cookie", "")
    var subsonicUrl by Str("subsonic_url", "")
    var subsonicUser by Str("subsonic_user", "")
    var subsonicPass by Str("subsonic_pass", "")
    var spotifyDc by Str("spotify_dc", "") // the Spotify login cookie (sp_dc), for Canvas and lyrics; only ever sent to Spotify
    var theme by Str("theme", "system") // system | light | dark
    var bgWash by Bool("bg_wash", true) // the cover's colour wash at the top of every page (bg_color folded in, see migrate)
    var lyricsRoman by Bool("lyrics_roman", false) // lyrics in Latin letters on every screen (full lyrics: the original small under each line)
    var lyricsTranslate by Bool("lyrics_translate", false) // English under every lyric line, by Gemini with the user's own key (kept apart: GeminiKey)
    var romanKeep by Str("roman_keep", "") // scripts the reader knows, left as written (comma-separated, see lyricScript): TAMIL,DEVANAGARI,…
    var lyricsWords by Bool("lyrics_words", true) // prefer word-by-word lyrics and light them up letter by letter
    var lyricsOrder by Str("lyrics_order", "") // lyric sources in the order to prefer, comma-separated; "" = automatic (best match)
    var cacheV2 by Bool("cache_v2", false) // audio cache re-keyed by stream (see PlaybackService)
    var cacheMb by IntPref("cache_mb", 512) // audio cache limit; read when the cache opens (the next start)
    var radioSeed by Str("radio_seed", "") // YouTube id the current radio started from, so auto-added songs stay related
    var lastFrom by Str("last_from", "") // what the current queue was started from ([PlayedFrom])
    // Now Playing look (np2_ keys: the 0.x app left differently typed np_* keys on devices)
    var npHideStatus by Bool("np2_hide_status", true)
    var npPlayingFrom by Bool("np2_playing_from", true) // "Playing from" (album, playlist, radio…) at the top of Now Playing
    var npVideoCover by Bool("np2_video_cover", true) // the song's Canvas plays in place of the cover (muted, looping)
    var npCanvasShown by Bool("np2_canvas_shown", true) // Now Playing: the user's last tap, Canvas (true) or the cover, kept for every song and across launches
    var npVideoWifiOnly by Bool("np2_video_wifi_only", true) // ...only on Wi-Fi (saves mobile data)
    var canvasSource by Str("canvas_source", "spotify") // spotify | apple: whose Canvas plays when a song has both
    var npImmersiveAuto by Bool("np2_immersive_auto", false) // ...going in by itself when a song has a Canvas
    var npImmersiveStyle by Str("np2_immersive_style", "corner") // unused by the new UI since 2026-12-11 (its full-screen Canvas always shows the mini player); kept so old prefs load
    // Customize's Look (see LOOKS): picking one sets the keys below it; the fine-tunes change them one by one afterwards
    var npLook by Str("np2_look", "poster")
    var npBackground by Str("np2_background", "blur") // flow | gradient | blur | black (Midnight) (older choices map to the nearest; see backgroundMigration)
    var recordVariant by Str("np2_record_variant", "centre") // the Record cover: centre (disc) | sleeve
    var coverAspect by Str("np2_cover_aspect", "9:16") // 1:1 | 3:4 | 9:16 | fill (down to the controls) (see aspectMigration)
    var npCover by Str("np3_cover", "full") // the new Now Playing's cover: full (Full width, melting into the colour below) | square (framed, inset 24) | edge (Edge to edge: top and sides, filling down to the controls)
    var npCoverDrift by Bool("np3_cover_drift", false) // Moving cover: Full width and Edge to edge drift slowly in their frame (CoverDrift)
    var coverStyle by Str("np2_cover_style", "edge") // plain | record | edge (Full width) (see CoverStyles, coverCutMigration)
    var npCardOn by Bool("np2_card_on", true) // the controls card in Vibrant frost; off: no card (np2_card_material / _tint folded in, see migrate)
    var seekStyle by Str("np2_seek", "thick") // thin (Line) | thick | wave | waves (Layered waves) (see seekStyleMigration)
    var npRoomControls by Str("np5_controls", "centred") // the new Now Playing's controls: centred | capsule | split | wide (NpControls.Style)
    var npControls by Str("np2_controls", "default") // Now Playing control layout: default (Classic) | tiles | capsule | pale (see ControlLayouts)
    var seekColor by Str("np2_seek_ink", "white") // the same choices as the lyrics (NpLook.INKS); before 2026-12-28 np2_seek_color (see seekColorMigration)
    var titleColor by Str("np2_title_color", "cover") // the Now Playing title: the same choices as the sung line (see titleColorMigration)
    // the lyrics' look (full lyrics and the lines under the title)
    var lyricsAlign by Str("lyrics_align", "start") // start | center
    var lyricsCover by Bool("lyrics_cover", true) // Cover in lyrics: the whole cover on top of the Lyrics page, the lines under it (upright only)
    var lyricsSize by IntPref("lyrics_size", 30) // full lyrics, sp: 24 | 30 | 36
    var lyricsSung by Str("lyrics_sung", "cover") // the lyrics: cover (blend) | seek (main colour) | dominant (light main) | best (accent colour) | accent (light accent) | white (see NpLook.INKS)
    var lyricsLineEnglish by Bool("lyrics_line_english", true) // with Translate on: the English under the one line too (Now Playing, the full-screen Canvas, Standby)
    var lyricsAnim by Str("lyrics_anim", "focus") // the sung line's animation: focus | wipe | bloom (see LyricAnims)
    var lyricsOthers by Str("lyrics_others", "dim") // the lines not being sung, on the Lyrics page and in Moments: dim | blur
    // the best quality to reach per network: data (≈70 kbps) | high (best YouTube, ≈160 kbps) | max (JioSaavn 320 kbps when found)
    // | lossless (FLAC from the user's add-ons when found).
    // Defaults carry over the older "Play songs from" (play_from) + high-quality switches (wifi_high, mobile_high).
    var maxWifi by Str("max_wifi", if (prefs.getString("play_from", "yt") == "saavn") "max" else if (prefs.getBoolean("wifi_high", true)) "high" else "data")
    var maxMobile by Str("max_mobile", if (prefs.getBoolean("mobile_high", false)) (if (prefs.getString("play_from", "yt") == "saavn") "max" else "high") else "data")
    var saavnOn by Bool("saavn_on", true) // JioSaavn 320 kbps as a step on the quality ladder (Settings → Sources)
    var saavnRank by IntPref("saavn_rank", 99) // JioSaavn's place among the add-ons in Settings → Sources (0 = first; past the end = after all of them)
    var normalize by Bool("normalize", true)
    var skipSilence by Bool("skip_silence", SKIP_SILENCE_DEFAULT)
    const val SKIP_SILENCE_DEFAULT = false // off (2026-12-12, the user); a saved choice is kept as it was
    // the equalizer (EqState): the chosen preset's name ("" = the unsaved curve), that curve ("5,5,4,…" dB) and the user's own presets (JSON)
    var eqOn by Bool("eq_on", false)
    var eqPreset by Str("eq_preset", Eq.AS_RECORDED)
    var eqCustom by Str("eq_custom", "")
    var eqOwn by Str("eq_own", "")
    var seenVersion by Str("seen_version", "") // the version whose "What's new" was shown (or skipped)
    var updateCheckedDay by Str("update_checked_day", "") // the day (epoch days) GitHub was last asked for a new release
    var updateHow by Str("update_how", "app") // app (download and install inside WeTune) | page (open the release on GitHub)
    // the screen while Now Playing is open: sleeps (as the phone does) | on (stays on) | 30 (seconds, then Standby)
    var npScreen by Str("np_screen", "sleeps")
    var aodStyle by Str("aod_style", "record") // record | disc_rising | tiles | poster (see standbyStyleMigration)
    var aodClock by Bool("aod_clock", true)
    var aodLyrics by Bool("aod_lyrics", true) // the line being sung, as still text
    var aodLowPower by Bool("aod_low_power", false) // standby at 10 % brightness, dimmer greys, nothing moves, no lyrics, the time every 5 s (aod_system_brightness off folded in, see migrate)
    var aodLandscape by Bool("aod_landscape", false) // standby always opens sideways
    var autoDownloadLiked by Bool("auto_download_liked", false) // liked songs download by themselves on Wi-Fi
    var bestPartMarker by Bool("best_part_marker", true) // the most replayed stretch drawn brighter on the seek bar
    var frostSheets by Bool("frost_sheets", false) // Look › Bottom sheet background: Frosted (glass over the page), off: Gradient (the cover's colours)
    var startAtBestPart by Bool("start_at_best_part", false) // every song (with one) starts at its best part
    var crossfade by Str("crossfade", "6") // seconds the end of a song overlaps the next one: 0 (off) | 3 | 6 | 9 | 12
    var autoplay by Bool("autoplay", true)
    // a song tapped on its own (not in a list): on = plays now, the queue stays after it; off = replaces the queue with its radio
    var keepQueue by Bool("keep_queue", false)
    var autoplayMix by Str("autoplay_mix", "radio") // what autoplay adds: radio (songs like the seed) | artist (more by this artist)
    var pauseOnUnplug by Bool("pause_on_unplug", true) // pause when headphones or Bluetooth audio disconnect
    var stopOnSwipe by Bool("stop_on_swipe", false) // swiping WeTune out of recents stops playback too
    var sendHistory by Bool("send_history", true) // report plays to YouTube Music (history and recommendations)
    var autoRotate by Bool("auto_rotate", false)
    var recentSearches by Str("recent_searches", "") // newline-separated, newest first
    var recentItems by Str("recent_items", "") // songs played and albums / playlists / artists opened, one recentJson per line, newest first
    var searchPicks by Str("search_picks", "") // the same, but only what was played or opened from Search's results (videos too)
    // the UI rebuild (ui2)
    var screenCorner by IntPref("screen_corner", 0) // the screen's corner radius: 0 = the device's value, else dp (picked by eye)
    var compactNavbar by Bool("compact_navbar", false) // the tabs capsule shows icons only, no labels
    var npShowLine by Bool("np_show_line", false) // resting Now Playing shows the line being sung
    var npShowNext by Bool("np_show_next", false) // resting Now Playing shows the next song
    var standbyHintSeen by Bool("standby_hint_seen", false) // "Long-press the cover for Standby" was shown once
    var libraryGrid by Bool("library_grid", true) // new UI: Library as a grid of covers (false: a list)
    var librarySort by Str("library_sort", "recent") // new UI: Library order, recent | name | added
    var playlistCovers by Str("playlist_covers", "") // new UI: a chosen cover per playlist, "browseId\turl" per line

    fun addRecentSearch(q: String) {
        recentSearches = pushRecent(recentSearches.lines().filter { it.isNotBlank() }, q, 6) { it.lowercase() }.joinToString("\n")
    }

    /** [searchPicks] read back: [Track]s, [Video]s and [Card]s. */
    fun picks(): List<Any> = searchPicks.lines().mapNotNull(::recentOf)

    fun addPick(x: Any) { searchPicks = pushRecent(picks(), x, 20, ::recentKey).joinToString("\n", transform = ::recentJson) }

    fun removeRecentSearch(q: String) { recentSearches = recentSearches.lines().filter { it.isNotBlank() && it != q }.joinToString("\n") }

    /** One of [picks] off the list (Search's recents, ×). New UI. */
    fun removePick(x: Any) { val k = recentKey(x); searchPicks = picks().filter { recentKey(it) != k }.joinToString("\n", transform = ::recentJson) }

    /** [recentItems] read back: [Track]s and [Card]s. */
    fun recents(): List<Any> = recentItems.lines().mapNotNull(::recentOf)

    fun addRecent(x: Any) { recentItems = pushRecent(recents(), x, 20, ::recentKey).joinToString("\n", transform = ::recentJson) }

    /** [f] on every song in Recents and Search's picks. */
    fun fillArt(f: (Track) -> Track) {
        fun new(all: List<Any>) = all.joinToString("\n") { x -> recentJson(when (x) { is Track -> f(x); is Video -> Video(f(x.track)); else -> x }) }
        new(recents()).let { if (it != recentItems) recentItems = it }
        new(picks()).let { if (it != searchPicks) searchPicks = it }
    }

    /** [card] was opened by a link that carried no cover; now it has one. */
    fun fillArt(card: Card) { recentItems = recents().joinToString("\n") { recentJson(if (it is Card && it.browseId == card.browseId && it.art == null) card else it) } }

    /** The value [key] has when the user never changed it (null for an unknown key). */
    fun defaultOf(key: String): Any? = all[key]?.default

    /** Puts [keys] back to their defaults, written rather than removed: migrate() reads some keys' absence as an older install. */
    fun reset(keys: Collection<String>) {
        val e = prefs.edit()
        keys.forEach { k -> when (val d = all[k]?.default) { is String -> e.putString(k, d); is Boolean -> e.putBoolean(k, d); is Int -> e.putInt(k, d) } }
        e.apply()
        keys.forEach { all[it]?.reload() }
    }

    // never written to a settings file: sign-in secrets and what's playing / was searched
    private val PRIVATE = setOf("seen_version", "update_checked_day", "cookie", "subsonic_pass", "spotify_dc", "radio_seed", "last_from", "recent_searches", "recent_items", "search_picks", "cache_v2", "standby_hint_seen", "new_ui")

    /** Every setting the user changed (incl. the Now Playing style), minus sign-in secrets and passing state, as JSON. */
    fun exportJson(): String = settingsJson(all.keys.filter { it !in PRIVATE && prefs.contains(it) }.associateWith { prefs.all[it] })

    /** Applies a file from [exportJson]; unknown keys and wrong types are skipped. Returns how many settings were applied. */
    fun importJson(text: String): Int {
        // an older file's merged keys (LEGACY) are applied too, so migrate() folds them in as it does at start
        val values = parseSettingsJson(text, all.mapValues { it.value.kind } + LEGACY).filterKeys { it !in PRIVATE }
            .mapValues { (k, v) -> if (k == "eq_own") Eq.merged(v as String, eqOwn) else v } // your own presets are never replaced by a file's
        val e = prefs.edit()
        values.forEach { (k, v) -> when (v) { is String -> e.putString(k, v); is Boolean -> e.putBoolean(k, v); is Int -> e.putInt(k, v) } }
        // a file from before the Record merge: its cover style ("record" = the old sleeve) must be read the old way
        if ("np2_record_variant" !in values) e.remove("np2_record_variant")
        // a file from before the Looks: its Look is worked out again from its cover style
        if ("np2_look" !in values) e.remove("np2_look")
        e.apply()
        values.keys.forEach { all[it]?.reload() }
        migrate()
        return values.size
    }

    // keys older versions saved that were merged into others: read once by migrate(), then removed (kinds for importJson)
    private val LEGACY = mapOf(
        "np2_card" to 'b', "np_keep_on" to 'b', "aod_after" to 's', "roman_inline" to 'b', "aod_system_brightness" to 'b',
        "bg_color" to 'i', "np2_card_material" to 's', "np2_card_tint" to 's', "np2_seek_color" to 's',
    )
    // keys nothing reads any more: removed. The option cuts' settings are fixed at the value their users get (see the cut functions below)
    private val DEAD = listOf(
        "inline_words", "lyrics_motion", "lyrics_leading", "text_scale", "start_tab", "player_style", "song_menu_order",
        "song_menu_pills", "song_menu_tiles", "np2_card_shadow", "np2_cover_shadow", "crossfade_on_skip",
        "glass_tint", "glass_blur", "glass_noise", "bg_blur", "bg_noise",
        "np2_cover_size", "np2_cover_place", "np2_edge_size", "np2_edge_place", "np2_cover_radius", "np2_cover_corners_split",
        "np2_cover_corner_tl", "np2_cover_corner_tr", "np2_cover_corner_br", "np2_cover_corner_bl", "np2_cover_smooth", "np2_cover_shadow_strength",
        "np2_card_strength", "np2_card_blur", "np2_card_inset", "np2_sheet_radius", "np2_card_shadow_strength",
        "np2_shuffle_repeat", "np2_grabber", "immersive_lyrics",
    )

    /** Brings settings saved by older versions up to date (at start, and after a settings file is applied). */
    fun migrate() {
        val p = prefs
        val (b, s) = fullWidthMigration(npBackground, coverStyle)
        if (b != npBackground) { npBackground = b; coverStyle = s }
        // the Record merge runs once: the variant is always written, so a later "record" is never read as the old sleeve
        if (!p.contains("np2_record_variant")) {
            val (style, variant) = coverStyleMigration(coverStyle)
            if (style != coverStyle) coverStyle = style
            recordVariant = variant
        }
        if (p.contains("np_keep_on") || p.contains("aod_after")) npScreen = screenMigration(p.getBoolean("np_keep_on", false), p.getString("aod_after", "30") ?: "30")
        // the option cuts: a removed choice becomes the nearest kept one, a kept one stays
        fun cut(get: () -> String, set: (String) -> Unit, f: (String) -> String) = f(get()).let { if (it != get()) set(it) }
        cut({ coverStyle }, { coverStyle = it }, ::coverCutMigration)
        cut({ recordVariant }, { recordVariant = it }, ::recordVariantMigration)
        cut({ coverAspect }, { coverAspect = it }, ::aspectMigration)
        cut({ npBackground }, { npBackground = it }, ::backgroundMigration)
        cut({ npControls }, { npControls = it }, ::controlsMigration)
        cut({ seekStyle }, { seekStyle = it }, ::seekStyleMigration)
        cut({ npImmersiveStyle }, { npImmersiveStyle = it }, ::immersiveStyleMigration)
        cut({ aodStyle }, { aodStyle = it }, ::standbyStyleMigration)
        cut({ npScreen }, { npScreen = it }, ::screenCutMigration)
        cut({ lyricsAlign }, { lyricsAlign = it }, ::alignMigration)
        cut({ lyricsSung }, { lyricsSung = it }, ::sungMigration)
        p.getString("np2_seek_color", null)?.let { seekColor = seekColorMigration(it) }
        cut({ seekColor }, { seekColor = it }, ::sungMigration)
        // the title colour, once split from the sung line again: seeded from it; an old saved value is cut like the sung line
        titleColorMigration(p.getString("np2_title_color", null), lyricsSung).let { if (!p.contains("np2_title_color") || it != titleColor) titleColor = it }
        cut({ lyricsAnim }, { lyricsAnim = it }, ::lyricAnimMigration)
        listOf(24, 30, 36).minBy { kotlin.math.abs(it - lyricsSize) }.let { if (it != lyricsSize) lyricsSize = it } // the size slider became Small · Medium · Large
        // the equalizer: what can't be read (a settings file changed by hand) goes, so it's never applied
        EqState.now().store()
        // the Look, once: from the cover style; every other setting stays as the user had it
        if (!p.contains("np2_look")) npLook = lookMigration(coverStyle)
        if (p.contains("np2_card_material") || p.contains("np2_card_tint") || p.contains("np2_card"))
            npCardOn = cardOnMigration(p.getString("np2_card_material", null), p.getString("np2_card_tint", null), if (p.contains("np2_card")) p.getBoolean("np2_card", true) else null)
        if (p.contains("bg_color")) bgWash = p.getInt("bg_color", 50) > 0 // the wash's strength became on / off
        if (p.getBoolean("roman_inline", false)) lyricsRoman = true
        if (!p.getBoolean("aod_system_brightness", true)) aodLowPower = true // the dimmed standby became Low power
        val gone = (LEGACY.keys + DEAD).filter { p.contains(it) }
        if (gone.isNotEmpty()) p.edit().apply { gone.forEach(::remove) }.apply()
    }

    /** Customize's Look [l]: its cover, background, card, controls, seek bar and lyric alignment (the fine-tunes start from these). */
    fun applyLook(l: Look) {
        npLook = l.key; coverStyle = l.cover; coverAspect = l.aspect; recordVariant = "centre"; npBackground = l.background
        npCardOn = l.card; npControls = l.controls; seekStyle = l.seek; lyricsAlign = l.align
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

/** [v] if it is still a choice ([kept]), else the choice it was merged or cut into ([into]), else [default]. */
private fun cutTo(v: String, kept: Set<String>, into: Map<String, String>, default: String) = if (v in kept) v else into[v] ?: default

/** Standby's looks: 4 kept; Disc → Record, the Tiles variants → Tiles, Stack (and the older looks) → Poster; unknown → Record. */
fun standbyStyleMigration(style: String): String = cutTo(
    style, setOf("record", "disc_rising", "tiles", "poster"),
    mapOf("disc" to "record", "tiles2" to "tiles", "tiles_cover" to "tiles", "frame" to "tiles", "stack" to "poster", "split" to "poster", "strip" to "poster", "lyric" to "poster"),
    "record",
)

/** Customize's Looks, each a tested set the fine-tunes start from (see [Settings.applyLook]). Poster is today's default. */
data class Look(val key: String, val label: String, val cover: String, val aspect: String, val background: String, val card: Boolean, val controls: String, val seek: String, val align: String)

val LOOKS = listOf(
    Look("poster", "Poster", "edge", "9:16", "gradient", true, "default", "thick", "start"),
    Look("studio", "Studio", "plain", "1:1", "gradient", true, "default", "thick", "start"),
    Look("vinyl", "Vinyl", "record", "1:1", "blur", true, "default", "wave", "center"),
    Look("ambient", "Ambient", "plain", "1:1", "flow", false, "pale", "wave", "start"),
    Look("minimal", "Minimal", "plain", "1:1", "gradient", false, "capsule", "thin", "start"),
)

/** The Look an update starts on, from the (already cut) cover style: Record → Vinyl, Full width → Poster, anything else → Studio. */
fun lookMigration(coverStyle: String): String = when (coverStyle) { "record" -> "vinyl"; "edge" -> "poster"; else -> "studio" }

/** Cover styles: Plain, Record and Full width stay; the WeTune mark (round) → Record; Glow, Tilt, Polaroid, Stack, Reflection → Plain. */
fun coverCutMigration(style: String): String = cutTo(style, setOf("plain", "record", "edge"), mapOf("cue" to "record"), "plain")

/** Record's ways: Centre and In a sleeve stay; Off the edge → Centre. */
fun recordVariantMigration(v: String): String = cutTo(v, setOf("centre", "sleeve"), emptyMap(), "centre")

/** Cover shapes: Square, 3:4, Tall 9:16 and Fill the space stay; Phone → 9:16; 4:5, Wide 16:9 and Uncropped → Square. */
fun aspectMigration(a: String): String = cutTo(a, setOf("1:1", "3:4", "9:16", "fill"), mapOf("device" to "9:16"), "1:1")

/** Backgrounds: Colour flow, Gradient, Blurred art and Midnight (black) stay; the moving washes → Colour flow, Film → Blurred art, the rest → Gradient. */
fun backgroundMigration(b: String): String = cutTo(
    b, setOf("flow", "gradient", "blur", "black"),
    mapOf("aurora" to "flow", "sweep" to "flow", "ember" to "flow", "glow" to "flow", "mesh" to "flow", "film" to "blur", "frost" to "blur", "blurdark" to "blur", "stripes" to "blur", "video" to "blur"),
    "gradient",
)

/** Control layouts: Classic, Tiles, Capsule, Pale stay; Black card → Classic. */
fun controlsMigration(c: String): String = cutTo(c, setOf("default", "tiles", "capsule", "pale"), emptyMap(), "default")

/** Seek bars: Line, Thick, Wave, Layered waves stay; Automatic, Bars and Capsule → Thick (Wavy and Squiggly were one Wave). */
fun seekStyleMigration(style: String): String = cutTo(style, setOf("thin", "thick", "wave", "waves"), mapOf("wavy" to "wave", "squiggly" to "wave"), "thick")

/** Immersive's overlay: Corner stack and Floating pill stay (the old Floating capsule is the pill); the others → Corner stack. */
fun immersiveStyleMigration(style: String): String = cutTo(style, setOf("corner", "pill"), mapOf("capsule" to "pill"), "corner")

/** While Now Playing is open: Screen sleeps, Stays on and Standby after 30 s stay; the other Standby delays → 30 s. */
fun screenCutMigration(s: String): String = cutTo(s, setOf("sleeps", "on", "30"), emptyMap(), "30")

/** Lyrics alignment: Left and Centre stay; Right → Left. */
fun alignMigration(a: String): String = cutTo(a, setOf("start", "center"), emptyMap(), "start")

/** The lyrics, song title and seek bar colour (NpLook.INKS); Vibrant → Light accent, Muted and Pale main colour (it looked white) → White. */
fun sungMigration(k: String): String = cutTo(k, setOf("cover", "seek", "dominant", "best", "accent", "white"), mapOf("vibrant" to "accent", "muted" to "white", "primary" to "white"), "cover")

/** The seek bar's old two: the cover's colour → Main colour, the text's → White. */
fun seekColorMigration(old: String): String = if (old == "cover") "seek" else "white"

/** The title colour: its own saved choice (cut like the sung line), or, when it was never saved, the sung line's. */
fun titleColorMigration(saved: String?, sung: String): String = sungMigration(saved ?: sung)

/** Lyric animations: Focus, Wipe and Word bloom stay; Breath and Classic → Focus. */
fun lyricAnimMigration(k: String): String = cutTo(k, setOf("focus", "wipe", "bloom"), emptyMap(), "focus")

/**
 * The card's material and tint became one on / off switch (on = Vibrant frost): Seamless and Classic's None tint (or the
 * older card switch off) → off; everything else → on.
 */
fun cardOnMigration(material: String?, tint: String?, oldCard: Boolean?): Boolean = when {
    material == "seamless" -> false
    material == "classic" -> oldCard != false && tint != "none"
    else -> oldCard != false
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

/**
 * The cover style before the Record merge → (style, Record variant): Disc, Vinyl and Sleeve and record are one Record
 * (centre / edge / sleeve); Squircle is Plain. Run once (see [Settings.migrate]); the cuts after it fold edge into centre.
 */
fun coverStyleMigration(style: String): Pair<String, String> = when (style) {
    "disc" -> "record" to "centre"
    "vinyl" -> "record" to "edge"
    "record" -> "record" to "sleeve"
    "squircle" -> "plain" to "centre"
    else -> style to "centre"
}

/** Keep the screen on + Standby after became one choice: sleeps | on | 15 | 30 | 60 | 120. */
fun screenMigration(keepOn: Boolean, after: String): String = when {
    !keepOn -> "sleeps"
    after in setOf("15", "30", "60", "120") -> after
    else -> "on"
}
