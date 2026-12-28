package com.wetune

import com.wetune.sources.Track
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Spotify Canvas (the short looping videos Spotify shows behind songs), for the moving cover in Now Playing, and Spotify's lyrics.
 *
 * Unofficial, as in other players that show them (Vivi Music): Spotify's web player key is issued for the user's own
 * Spotify login (the sp_dc cookie from signing in inside WeTune) plus a rotating time code, and the Canvas comes from
 * Spotify's internal canvas service. Spotify changes this from time to time; when it fails the cover just stays still.
 * The login cookie stays on the phone and is only ever sent to Spotify.
 */
object SpotifyCanvas {
    val signedIn: Boolean get() = Settings.spotifyDc.isNotBlank()

    /** Per song: the Canvas video address, or "" when the song has none. */
    private val found = ConcurrentHashMap<String, String>()

    /** The Canvas for [t] (an MP4 address), or null. Blocking. */
    fun canvasFor(t: Track): String? {
        if (!signedIn) return null
        found[t.id]?.let { return it.ifEmpty { null } }
        val result = runCatching {
            val id = trackId(t) ?: return@runCatching ""
            canvas(id).orEmpty()
        }
        // a failure (network, expired login, Spotify changes) isn't remembered as "no Canvas": the next play asks again
        result.onSuccess { found[t.id] = it }.onFailure { android.util.Log.w("WeTune", "Spotify Canvas: ${it.message}") }
        return result.getOrNull()?.ifEmpty { null }
    }

    /** Spotify track id per song ("" = not on Spotify), shared by Canvas and lyrics so a song is searched once. */
    private val ids = ConcurrentHashMap<String, String>()

    /**
     * Spotify's synced lyrics for [t] (licensed from Musixmatch), or null. Blocking. Same unofficial web player key as
     * the Canvas; signed out of Spotify, nothing is asked.
     */
    fun lyrics(t: Track): Lyrics.Version? {
        if (!signedIn) return null
        val id = trackId(t) ?: return null
        val req = Request.Builder().url("https://spclient.wg.spotify.com/color-lyrics/v2/track/$id?format=json&vocalRemoval=false&market=from_token")
            .header("Authorization", "Bearer ${token()}").header("App-Platform", "WebPlayer").header("User-Agent", UA).build()
        val o = http.newCall(req).execute().use { r ->
            if (r.code == 404) return null // no lyrics for this song
            if (!r.isSuccessful) error("Spotify lyrics answered ${r.code}")
            JSONObject(r.body?.string().orEmpty())
        }
        return spotifyLyrics(o, t)
    }

    /** The color-lyrics answer as a version: LINE_SYNCED lines keep their start times; anything else is plain. */
    internal fun spotifyLyrics(o: JSONObject, t: Track): Lyrics.Version? {
        val l = o.optJSONObject("lyrics") ?: return null
        val synced = l.optString("syncType") == "LINE_SYNCED"
        val lines = l.optJSONArray("lines").objects()
            .map { Lyrics.Line(if (synced) it.optString("startTimeMs").toLongOrNull() ?: 0 else -1, it.optString("words").trim()) }
            .filter { it.text.isNotEmpty() && it.text != "♪" }
        if (lines.isEmpty()) return null
        return Lyrics.Version(-1, t.title, t.artist, t.album, synced, lines, source = "Spotify", durationMs = t.durationMs)
    }

    /** The Spotify track for [t]: searched by title and artist, kept only if it's the same recording (title, artist, length). */
    private fun trackId(t: Track): String? {
        ids[t.id]?.let { return it.ifEmpty { null } }
        return findTrackId(t).also { ids[t.id] = it.orEmpty() }
    }

    private fun findTrackId(t: Track): String? {
        val q = SourceMatch.queries(t.title, t.artist).first()
        val items = search(q).optJSONObject("data")?.optJSONObject("searchV2")?.optJSONObject("tracksV2")?.optJSONArray("items") ?: return null
        for (i in 0 until items.length()) {
            val it = items.optJSONObject(i)?.optJSONObject("item")?.optJSONObject("data") ?: continue
            val a = it.optJSONObject("artists")?.optJSONArray("items")
            val artists = if (a == null) "" else (0 until a.length()).joinToString(", ") { j -> a.optJSONObject(j)?.optJSONObject("profile")?.optString("name").orEmpty() }
            val ms = it.optJSONObject("duration")?.optLong("totalMilliseconds") ?: 0L
            val candidate = Track("spotify", it.optString("id"), it.optString("name"), artists, durationMs = ms)
            if (SourceMatch.same(t.title, t.artist, t.durationMs, candidate)) return candidate.ref
        }
        return null
    }

    /** Asks Spotify's canvas service for track [id]; the reply (protobuf) carries the video's address as plain text. */
    private fun canvas(id: String): String? {
        val uri = "spotify:track:$id".toByteArray()
        val inner = byteArrayOf(0x0A, uri.size.toByte()) + uri
        val body = byteArrayOf(0x0A, inner.size.toByte()) + inner
        val req = Request.Builder().url("https://spclient.wg.spotify.com/canvaz-cache/v0/canvases")
            .header("Authorization", "Bearer ${token()}").header("Accept", "application/x-protobuf")
            .post(body.toRequestBody("application/x-protobuf".toMediaType())).build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) error("canvas service answered ${r.code}")
            val text = String(r.body?.bytes() ?: return null, Charsets.UTF_8)
            return Regex("https://[A-Za-z0-9./_\\-?=&#]+").findAll(text).map { it.value }.firstOrNull { "canvaz" in it || "video" in it }
        }
    }

    /**
     * The web player's own track search. The public one (api.spotify.com/v1/search) answers 429 to web player keys
     * nearly every time. shortcut: the query hash is copied from the web player's xpui-routes-search chunk and Spotify
     * rotates it; when search starts failing, take the current "searchTracks" hash from open.spotify.com's JS.
     */
    private fun search(q: String): JSONObject {
        val vars = JSONObject().put("searchTerm", q).put("offset", 0).put("limit", 8).put("numberOfTopResults", 8)
            .put("includeAudiobooks", false).put("includePreReleases", false).put("includeAuthors", false)
        val body = JSONObject().put("variables", vars).put("operationName", "searchTracks").put("extensions",
            JSONObject().put("persistedQuery", JSONObject().put("version", 1).put("sha256Hash", SEARCH_TRACKS_HASH)))
        val req = Request.Builder().url("https://api-partner.spotify.com/pathfinder/v2/query")
            .header("Authorization", "Bearer ${token()}").header("App-Platform", "WebPlayer").header("User-Agent", UA)
            .post(body.toString().toRequestBody("application/json;charset=UTF-8".toMediaType())).build()
        http.newCall(req).execute().use { r ->
            if (r.code == 401) { token = null; error("Spotify refused the key") }
            if (r.code == 412) error("Spotify search hash is out of date: update SEARCH_TRACKS_HASH")
            if (!r.isSuccessful) error("Spotify search answered ${r.code} (retry after ${r.header("Retry-After")} s)")
            return JSONObject(r.body?.string().orEmpty())
        }
    }

    // ---- the web player's key, issued for the user's login ----

    @Volatile private var token: Pair<String, Long>? = null // key, valid until (ms)

    @Synchronized
    private fun token(): String {
        token?.let { (t, until) -> if (until > System.currentTimeMillis() + 60_000) return t }
        for (attempt in 0..1) {
            val (secret, version) = secret(fresh = attempt == 1)
            val code = totp(secret, serverTime())
            val url = "https://open.spotify.com/api/token?reason=transport&productType=web-player&totp=$code&totpServer=$code&totpVer=$version"
            val req = Request.Builder().url(url).header("Cookie", "sp_dc=${Settings.spotifyDc}")
                .header("User-Agent", UA).header("Accept", "application/json").build()
            val o = http.newCall(req).execute().use { r -> if (r.isSuccessful) JSONObject(r.body?.string().orEmpty()) else null } ?: continue
            val key = o.optString("accessToken")
            if (key.isBlank() || o.optBoolean("isAnonymous")) continue // the time code's secret may have rotated: once more with a fresh one
            token = key to o.optLong("accessTokenExpirationTimestampMs", System.currentTimeMillis() + 30 * 60_000)
            return key
        }
        error("Spotify sign-in expired: sign in again in Profile › Account and sync")
    }

    @Volatile private var nuance: Pair<String, Int>? = null

    /** Spotify's current time-code secret and its version, as published by the community (cached for the app run). */
    private fun secret(fresh: Boolean): Pair<String, Int> {
        if (!fresh) nuance?.let { return it }
        val got = runCatching {
            val gist = http.newCall(Request.Builder().url("https://api.github.com/gists/22ed9c6ba463899e933427f7de1f0eef").build()).execute().use { JSONObject(it.body?.string().orEmpty()) }
            val files = gist.getJSONObject("files")
            val list = JSONArray(files.getJSONObject(files.keys().next()).getString("content"))
            (0 until list.length()).map { list.getJSONObject(it) }.maxBy { it.getInt("v") }.let { it.getString("s") to it.getInt("v") }
        }.getOrNull() ?: error("couldn't get Spotify's time-code secret")
        nuance = got
        return got
    }

    /** Spotify's clock in seconds (the time code must match it); the phone's when it can't be reached. */
    private fun serverTime(): Long = runCatching {
        http.newCall(Request.Builder().url("https://open.spotify.com/api/server-time").header("User-Agent", UA).build()).execute()
            .use { JSONObject(it.body?.string().orEmpty()).getLong("serverTime") }
    }.getOrDefault(System.currentTimeMillis() / 1000)

    /** Standard 6-digit, 30-second TOTP (HMAC-SHA1) for a base32 [secret] at [seconds]. */
    internal fun totp(secret: String, seconds: Long): String {
        val key = base32(secret)
        var counter = seconds / 30
        val msg = ByteArray(8)
        for (i in 7 downTo 0) { msg[i] = (counter and 0xFF).toByte(); counter = counter shr 8 }
        val hash = Mac.getInstance("HmacSHA1").apply { init(SecretKeySpec(key, "HmacSHA1")) }.doFinal(msg)
        val o = hash.last().toInt() and 0x0F
        val n = ((hash[o].toInt() and 0x7F) shl 24) or ((hash[o + 1].toInt() and 0xFF) shl 16) or ((hash[o + 2].toInt() and 0xFF) shl 8) or (hash[o + 3].toInt() and 0xFF)
        return (n % 1_000_000).toString().padStart(6, '0')
    }

    internal fun base32(s: String): ByteArray {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
        val out = java.io.ByteArrayOutputStream()
        var buffer = 0; var bits = 0
        for (ch in s.uppercase()) {
            val v = alphabet.indexOf(ch); if (v < 0) continue
            buffer = (buffer shl 5) or v; bits += 5
            if (bits >= 8) { out.write((buffer shr (bits - 8)) and 0xFF); bits -= 8 }
        }
        return out.toByteArray()
    }

    fun signOut() { Settings.spotifyDc = ""; token = null; found.clear(); ids.clear() }

    private const val SEARCH_TRACKS_HASH = "b02683192a98dde7966b5e6655a79eeb62713eab703eda9902c932818dd52751"
    private const val UA ="Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
}
