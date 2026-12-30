package com.wetune

import android.content.Context
import android.util.Base64
import com.wetune.sources.Track
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/**
 * Animated album covers ("motion artwork") from Apple Music, for the moving cover in Now Playing.
 *
 * Apple has no public API for these. Like other players do (Vivi Music, Cider), this uses the catalog API behind
 * music.apple.com with the web player's own access key, read from the site's code: unofficial, so Apple can change or
 * block it at any time, in which case the moving cover simply doesn't show. The key is kept until it expires (months),
 * since finding it means downloading the site's page and code (~6 MB). The same answer holds the album's own tall (3:4) still, which Now
 * Playing's Full width shows ([com.wetune.ui2.kit.TallArt]).
 */
object Motion {
    private val prefs by lazy { App.ctx.getSharedPreferences("motion", Context.MODE_PRIVATE) }
    private const val SITE = "https://music.apple.com"
    private const val API = "https://amp-api.music.apple.com/v1/catalog/us"

    /**
     * What Apple has for a song: its album's moving cover, and the album's tall still and square cover, as addresses with {w} and {h}. Those two only
     * where artist and album agree strictly: a wrong still cover is worse than none.
     */
    internal class Found(val video: String?, val tall: String?, val square: String?)

    private val found = ConcurrentHashMap<String, Found>() // per song

    /** Both moving covers for [t]: (its Spotify Canvas when signed in to Spotify, Apple Music's animated album cover), either null. Blocking. */
    fun coversFor(t: Track): Pair<String?, String?> = SpotifyCanvas.canvasFor(t) to appleFor(t)

    /** Apple Music's animated album cover for [t] (an HLS stream address), or null when Apple has none or can't be reached. */
    private fun appleFor(t: Track): String? = album(t)?.video

    /** What Apple has for [t]; null when it can't be reached. One lookup a song, whoever asks first. Blocking. */
    @Synchronized
    internal fun album(t: Track): Found? {
        found[t.id]?.let { return it }
        trouble = false
        val f = runCatching { search(t) }.getOrElse { trouble = true; null }
        if (f != null && (f.video != null || !trouble)) found[t.id] = f
        return f?.takeIf { it.video != null || !trouble }
    }

    private var trouble = false // the lookup failed for network / key reasons: don't remember "none"

    /** Albums matching the song (by album and artist, then by title and artist), till one that moves. */
    private fun search(t: Track): Found {
        var tall: String? = null; var square: String? = null
        val artist = SourceMatch.firstArtist(t.artist)
        val terms = listOfNotNull(t.album.takeIf { it.isNotBlank() }?.let { "$it $artist" }, "${SourceMatch.clean(t.title)} $artist").distinct()
        for (term in terms) {
            val res = get("$API/search?types=albums&limit=6&extend=editorialVideo,editorialArtwork&term=" + URLEncoder.encode(term, "UTF-8")) ?: break
            val albums = res.optJSONObject("results")?.optJSONObject("albums")?.optJSONArray("data") ?: continue
            for (i in 0 until albums.length()) {
                if (tall != null) break
                val a = albums.optJSONObject(i)?.optJSONObject("attributes") ?: continue
                if (strict(t, a.optString("name"), a.optString("artistName"))) still(a)?.let { tall = it; square = a.optJSONObject("artwork")?.optString("url") }
            }
            for (i in 0 until albums.length()) {
                val a = albums.optJSONObject(i)?.optJSONObject("attributes") ?: continue
                if (!sameArtist(t.artist, a.optString("artistName"))) continue
                val name = a.optString("name")
                if (!sameName(name, t.album) && !sameName(name, t.title)) continue
                val video = a.optJSONObject("editorialVideo") ?: continue
                // square suits the cover's frame best; tall only when there's no square one
                listOf("motionDetailSquare", "motionSquareVideo1x1", "motionDetailTall", "motionTallVideo3x4").firstNotNullOfOrNull { k ->
                    video.optJSONObject(k)?.optString("video")?.takeIf { it.startsWith("https://") }
                }?.let { return Found(it, tall, square) }
            }
        }
        return Found(null, tall, square)
    }

    /** An album's own tall (3:4) picture: its still, or its moving cover's first frame. */
    internal fun still(album: JSONObject): String? {
        val art = album.optJSONObject("editorialArtwork"); val video = album.optJSONObject("editorialVideo")
        return listOf(art?.optJSONObject("staticDetailTall"), video?.optJSONObject("motionDetailTall")?.optJSONObject("previewFrame"), video?.optJSONObject("motionTallVideo3x4")?.optJSONObject("previewFrame"))
            .firstOrNull { it != null && it.optInt("height") > 0 && it.optInt("width") / it.optInt("height").toFloat() in 0.74f..0.76f }?.optString("url")?.takeIf { it.startsWith("https://") && "{w}" in it }
    }

    /** The song's very album, by one of its artists: the whole name (but for "soundtrack", "EP" and the like) and one artist's whole name are the same. */
    internal fun strict(t: Track, album: String, artist: String): Boolean = sameAlbum(t.album, album) && sharesArtist(t.artist, artist)

    private val KIND = Regex("""[(\[]\s*(?:the\s+)?(?:original\s+)?(?:motion\s+picture\s+)?soundtrack\s*[)\]]|\s-\s(?:ep|single)\s*$""", RegexOption.IGNORE_CASE)
    internal fun sameAlbum(a: String, b: String): Boolean = SourceMatch.clean(a.replace(KIND, " ")).let { it.isNotEmpty() && it == SourceMatch.clean(b.replace(KIND, " ")) }
    internal fun sharesArtist(a: String, b: String): Boolean {
        fun names(s: String) = s.split(',', '&', '|').map { SourceMatch.clean(it) }.filter { it.isNotEmpty() }.toSet()
        return (names(a) intersect names(b)).isNotEmpty()
    }

    private fun words(s: String) = SourceMatch.clean(s).split(' ').filter { it.length > 1 }.toSet()

    /** Album / song names agree when most of the shorter one's words are in the other ("After Hours (Deluxe)" ~ "After Hours"). */
    internal fun sameName(a: String, b: String): Boolean {
        val x = words(a); val y = words(b)
        if (x.isEmpty() || y.isEmpty()) return false
        return (x intersect y).size.toFloat() / minOf(x.size, y.size) >= 0.75f
    }

    /** Any of the song's artists among the album's ("Diljit Dosanjh, Hanumankind" ~ "Diljit Dosanjh & Hanumankind"). */
    internal fun sameArtist(ours: String, theirs: String): Boolean {
        val t = SourceMatch.clean(theirs)
        return ours.split(',', '&', '|').map { SourceMatch.clean(it) }.any { it.length > 2 && (t.contains(it) || it.contains(t)) }
    }

    // ---- the web player's key ----

    /** A GET to Apple's catalog with the key; on 401 / 403 the key is refreshed once. Null on failure. */
    private fun get(url: String, retry: Boolean = true): JSONObject? {
        val key = key() ?: run { trouble = true; return null }
        val req = Request.Builder().url(url).header("Authorization", "Bearer $key")
            .header("Origin", SITE).header("Referer", "$SITE/").header("User-Agent", UA).build()
        http.newCall(req).execute().use { r ->
            if ((r.code == 401 || r.code == 403) && retry) { prefs.edit().clear().apply(); return get(url, retry = false) }
            if (!r.isSuccessful) { trouble = true; return null }
            return JSONObject(r.body?.string().orEmpty())
        }
    }

    /** The saved key while it's valid, else a fresh one from music.apple.com's code. */
    @Synchronized
    private fun key(): String? {
        val saved = prefs.getString("key", null)
        if (saved != null && prefs.getLong("exp", 0) * 1000 > System.currentTimeMillis() + 3_600_000) return saved
        val page = fetch("$SITE/us/browse") ?: return null
        val scripts = Regex("/assets/index[^\"]*\\.js").findAll(page).map { it.value }.distinct().toList()
        for (s in scripts) {
            val code = fetch(SITE + s) ?: continue
            val key = jwt.findAll(code).map { it.value }.firstOrNull { expiry(it) * 1000 > System.currentTimeMillis() } ?: continue
            prefs.edit().putString("key", key).putLong("exp", expiry(key)).apply()
            return key
        }
        return null
    }

    private val jwt = Regex("eyJ[A-Za-z0-9_-]*\\.eyJ[A-Za-z0-9_-]*\\.[A-Za-z0-9_-]+")

    /** A JWT's expiry (seconds since 1970), from its middle part; 0 when unreadable. */
    internal fun expiry(token: String): Long = runCatching {
        val body = token.split('.')[1]
        JSONObject(String(Base64.decode(body, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP))).optLong("exp")
    }.getOrDefault(0L)

    private fun fetch(url: String): String? = runCatching {
        http.newCall(Request.Builder().url(url).header("User-Agent", UA).build()).execute().use { r -> if (r.isSuccessful) r.body?.string() else null }
    }.getOrNull()

    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Safari/537.36"
}
