package com.wetune

import okhttp3.Request
import okhttp3.Response
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.concurrent.TimeUnit

/*
 * Reads a playlist out of Spotify without signing in: from the public page of a pasted link (its first 100 songs), or
 * from a file (Exportify's CSV, Spotify's own "Download your data" JSON). Pages and files are untrusted: everything has
 * a size limit, and only names and lengths are taken from them.
 */

/** A song as Spotify names it; [durationMs] 0: not given (Spotify's own export has no lengths). */
data class Wanted(val title: String, val artists: List<String>, val album: String = "", val durationMs: Long = 0)

/** A playlist read from Spotify. [more]: it was cut at the limit, so it may be longer. [skipped]: entries that aren't songs. */
data class SpotifyList(val name: String, val art: String?, val songs: List<Wanted>, val more: Boolean = false, val skipped: Int = 0)

/** Something to tell the user, as it is. */
class ImportError(message: String) : Exception(message)

private const val MAX_TEXT = 300
private const val MAX_LENGTH_MS = 24 * 3_600_000L
private const val MAX_SONGS = 5_000 // what a YouTube Music playlist holds

private fun wanted(title: String, artists: List<String>, album: String, ms: Long): Wanted? =
    title.trim().take(MAX_TEXT).ifEmpty { null }?.let { t ->
        Wanted(t, artists.map { it.trim().take(MAX_TEXT) }.filter { it.isNotEmpty() }.take(20), album.trim().take(MAX_TEXT), ms.takeIf { it in 1..MAX_LENGTH_MS } ?: 0)
    }

/** A name YouTube takes too: one line, no < >, not too long. */
internal fun playlistName(s: String): String =
    s.replace(Regex("[\\p{Cc}\\p{Cf}<>]"), " ").replace(Regex("\\s+"), " ").trim().take(100).trim().ifEmpty { "Spotify playlist" }

object SpotifyLink {
    sealed interface Found
    data class Playlist(val id: String) : Found
    /** A share link that only leads to the real one. */
    data class Short(val url: String) : Found
    /** A Spotify link to something else: an album, a song… */
    data class Other(val kind: String) : Found

    private val URI = Regex("spotify:playlist:([A-Za-z0-9]{22})(?![A-Za-z0-9])")
    private val URL = Regex("(?:https?://)?([A-Za-z0-9.-]+\\.[A-Za-z]+)(/[^\\s<>\"]*)")
    private val ID = Regex("[A-Za-z0-9]{22}")
    private val CODE = Regex("[A-Za-z0-9_-]{4,40}")

    /** The Spotify link in [text] (a link, or a shared message holding one); only the id is kept, never the address itself. */
    fun find(text: String): Found? {
        val t = text.take(4_000)
        URI.find(t)?.let { return Playlist(it.groupValues[1]) }
        return URL.findAll(t).firstNotNullOfOrNull { m ->
            val segs = m.groupValues[2].substringBefore('?').substringBefore('#').split('/').filter { it.isNotEmpty() }
            when (m.groupValues[1].lowercase()) {
                "open.spotify.com", "play.spotify.com" -> {
                    var s = segs.dropWhile { it.startsWith("intl-") || it == "embed" }
                    if (s.firstOrNull() == "user") s = s.drop(2) // the old /user/<name>/playlist/<id>
                    val id = s.getOrNull(1).orEmpty()
                    when {
                        s.firstOrNull() == "playlist" && ID.matches(id) -> Playlist(id)
                        s.firstOrNull() in setOf("album", "track", "artist", "episode", "show", "collection") -> Other(s[0])
                        else -> null
                    }
                }
                "spotify.link", "spotify.app.link" -> segs.firstOrNull()?.takeIf(CODE::matches)?.let { Short("https://${m.groupValues[1].lowercase()}/$it") }
                else -> null
            }
        }
    }
}

object SpotifyPage {
    const val LIMIT = 100 // songs the public page lists
    private const val MAX_BYTES = 4L shl 20
    private const val HOPS = 5
    private const val FILE = "Open its file instead (see How to get a file)."
    private const val HIDDEN = "Spotify doesn't show this playlist. It may be private or deleted. Make it public in Spotify, or open its file."
    private const val BLOCKED = "Spotify's page couldn't be read. It may be blocked or changed. $FILE"

    /** Its own client: no redirects followed blindly, and never the Spotify sign-in used for Canvas and lyrics. */
    private val client by lazy { http.newBuilder().followRedirects(false).followSslRedirects(false).callTimeout(30, TimeUnit.SECONDS).build() }

    /** Blocking. The playlist behind [link]: one request (short links: a few to find where they lead), no retries. */
    fun read(link: SpotifyLink.Found): SpotifyList {
        val id = when (link) {
            is SpotifyLink.Playlist -> link.id
            is SpotifyLink.Short -> resolve(link)
            is SpotifyLink.Other -> throw ImportError("That link isn't a playlist. In Spotify, open the playlist, tap Share, then Copy link.")
        }
        return get("https://open.spotify.com/embed/playlist/$id") { r ->
            when (r.code) {
                200 -> parse(body(r))
                404 -> throw ImportError(HIDDEN)
                else -> throw ImportError(BLOCKED)
            }
        }
    }

    private fun resolve(first: SpotifyLink.Short): String {
        var at = first
        repeat(HOPS) {
            val next = get(at.url) { r -> SpotifyLink.find(r.header("Location") ?: if (r.code == 200) body(r) else "") }
            when (next) {
                is SpotifyLink.Playlist -> return next.id
                is SpotifyLink.Short -> at = next
                else -> throw ImportError("This short link doesn't lead to a playlist. Copy the link again from Spotify's Share menu.")
            }
        }
        throw ImportError(BLOCKED)
    }

    private fun <T> get(url: String, use: (Response) -> T): T = try {
        client.newCall(Request.Builder().url(url).header("User-Agent", UA).build()).execute().use(use)
    } catch (e: IOException) {
        throw ImportError("Couldn't reach Spotify. Check your connection and try again.")
    }

    private fun body(r: Response): String {
        val src = r.body!!.source()
        if (src.request(MAX_BYTES + 1)) throw ImportError(BLOCKED)
        return src.buffer.readUtf8()
    }

    /** The embed page's own data. Pure, so it's tested on a saved page. */
    fun parse(html: String): SpotifyList {
        val at = html.indexOf("id=\"__NEXT_DATA__\"").takeIf { it >= 0 }?.let { html.indexOf('>', it) + 1 } ?: throw ImportError(BLOCKED)
        val props = try {
            JSONObject(html.substring(at, html.indexOf("</script>", at).coerceAtLeast(at))).optJSONObject("props")?.optJSONObject("pageProps")
        } catch (e: JSONException) { null } catch (e: StackOverflowError) { null }
        if (props?.optInt("status") == 404) throw ImportError(HIDDEN)
        val e = props?.optJSONObject("state")?.optJSONObject("data")?.optJSONObject("entity")
        val list = e?.optJSONArray("trackList")
        if (e == null || list == null || e.optString("type") != "playlist") throw ImportError(BLOCKED)
        val all = list.objects()
        val songs = all.filter { it.str("entityType")?.equals("track") ?: true }.mapNotNull { t ->
            wanted(t.str("title").orEmpty(), t.str("subtitle").orEmpty().replace('\u00a0', ' ').split(", "), "", t.optLong("duration"))
        }
        if (songs.isEmpty()) throw ImportError(if (all.isEmpty()) "This playlist is empty." else BLOCKED)
        val art = e.optJSONObject("coverArt")?.optJSONArray("sources").objects().mapNotNull { it.str("url") }.lastOrNull(::picture)
        return SpotifyList(playlistName(e.str("name") ?: e.str("title").orEmpty()), art, songs, more = all.size >= LIMIT, skipped = all.size - songs.size)
    }

    /** Only pictures from Spotify's own servers. */
    private fun picture(url: String) = Regex("https://[a-z0-9.-]+\\.(?:scdn\\.co|spotifycdn\\.com)/\\S{1,500}").matches(url)
}

object SpotifyFile {
    private const val MAX_BYTES = 20 shl 20
    private const val UNREADABLE = "This file isn't a Spotify export. Choose Exportify's CSV, or Playlist1.json from Spotify's own export."

    /** Blocking. [stream]'s bytes, never more than the limit. */
    fun bytes(stream: InputStream): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = stream.read(buf)
            if (n < 0) return out.toByteArray()
            out.write(buf, 0, n)
            if (out.size() > MAX_BYTES) throw ImportError("This file is too big to be a playlist.")
        }
    }

    /** The playlists in a file: one in a CSV (named after the file), any number in Spotify's JSON. */
    fun parse(fileName: String?, bytes: ByteArray): List<SpotifyList> {
        if (bytes.size > 2 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte())
            throw ImportError("This is a zip. Unzip it in your Files app first, then choose the CSV or Playlist1.json inside.")
        val text = decode(bytes).trimStart()
        if (text.isEmpty()) throw ImportError("This file is empty.")
        val lists = if (text[0] == '{' || text[0] == '[') json(text) else listOf(csv(fileName, text))
        return lists.filter { it.songs.isNotEmpty() }.ifEmpty { throw ImportError("There are no songs in this file.") }
    }

    /** UTF-8 (with or without its mark), UTF-16 with its mark, else the old Windows encoding. */
    internal fun decode(b: ByteArray): String {
        fun at(i: Int) = b.getOrNull(i)?.toInt()?.and(0xff)
        if (at(0) == 0xEF && at(1) == 0xBB && at(2) == 0xBF) return String(b, 3, b.size - 3, Charsets.UTF_8)
        if (at(0) == 0xFF && at(1) == 0xFE) return String(b, 2, b.size - 2, Charsets.UTF_16LE)
        if (at(0) == 0xFE && at(1) == 0xFF) return String(b, 2, b.size - 2, Charsets.UTF_16BE)
        return try {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(b)).toString()
        } catch (e: java.nio.charset.CharacterCodingException) { String(b, Charset.forName("windows-1252")) }
    }

    private fun json(text: String): List<SpotifyList> {
        val root = try { JSONObject(text) } catch (e: JSONException) { throw ImportError(UNREADABLE) } catch (e: StackOverflowError) { throw ImportError(UNREADABLE) }
        val lists = root.optJSONArray("playlists") ?: throw ImportError("This file has no playlists. In Spotify's export they are in Playlist1.json.")
        return lists.objects().map { p ->
            val items = p.optJSONArray("items").objects()
            val songs = items.mapNotNull { i ->
                val t = i.optJSONObject("track")
                if (t != null) wanted(t.str("trackName").orEmpty(), listOfNotNull(t.str("artistName")), t.str("albumName").orEmpty(), 0)
                else local((i.optJSONObject("localTrack")?.str("uri") ?: i.str("localTrack")).orEmpty())
            }
            SpotifyList(playlistName(p.str("name").orEmpty()), null, songs.take(MAX_SONGS), songs.size > MAX_SONGS, items.size - songs.size)
        }
    }

    /** A song from the phone or computer in a Spotify playlist: "spotify:local:Artist:Album:Title:213". */
    private fun local(uri: String): Wanted? {
        val p = uri.split(':')
        if (p.size != 6 || p[1] != "local") return null
        fun text(i: Int) = runCatching { java.net.URLDecoder.decode(p[i], "UTF-8") }.getOrDefault("")
        return wanted(text(4), listOf(text(2)), text(3), (p[5].toLongOrNull() ?: 0) * 1000)
    }

    private fun csv(fileName: String?, text: String): SpotifyList {
        val head = text.lineSequence().first()
        val sep = listOf(',', ';', '\t').maxBy { s -> head.count { it == s } }
        val rows = rows(text, sep)
        val names = rows.first().map { it.lowercase().replace(Regex("[^a-z]"), "") }
        fun col(vararg n: String) = n.firstNotNullOfOrNull { x -> names.indexOf(x).takeIf { it >= 0 } }
        val title = col("trackname", "songname", "title", "track", "song", "name") ?: throw ImportError("There are no song names in this file. Choose Exportify's CSV, or Playlist1.json from Spotify's own export.")
        val artist = col("artistnames", "artistname", "artists", "artist")
        val album = col("albumname", "album")
        val length = col("durationms", "trackdurationms", "duration")
        val songs = rows.drop(1).filter { r -> r.any { it.isNotBlank() } }
        // Exportify joins artists with ";" (commas are then part of a name: "Tyler, The Creator"), its older kind with ", " and "\," inside a name
        val split = if (artist != null && songs.any { ';' in it.getOrNull(artist).orEmpty() }) Regex(";\\s*") else Regex("(?<!\\\\),\\s*")
        val read = songs.mapNotNull { r ->
            fun at(i: Int?) = i?.let(r::getOrNull).orEmpty()
            val len = at(length).trim()
            wanted(at(title), at(artist).split(split).map { it.replace("\\,", ",") }, at(album), len.toLongOrNull() ?: if (':' in len) com.wetune.youtube.parseDuration(len) else 0)
        }
        val name = fileName.orEmpty().substringAfterLast('/').replace(Regex("(?i)\\.(csv|tsv|txt)$"), "").replace('_', ' ').trim().replaceFirstChar { it.uppercase() }
        return SpotifyList(playlistName(name), null, read.take(MAX_SONGS), read.size > MAX_SONGS, songs.size - read.size)
    }

    /** CSV rows: quoted fields may hold separators, "" and line breaks. A quote never closed is just a character. */
    internal fun rows(text: String, sep: Char, quotes: Boolean = true): List<List<String>> {
        val out = ArrayList<List<String>>(); var row = ArrayList<String>(); val f = StringBuilder()
        var quoted = false; var i = 0
        fun field() { row.add(f.toString()); f.setLength(0) }
        fun line() { field(); out += row; row = ArrayList() }
        while (i < text.length) {
            val ch = text[i]
            when {
                quoted -> if (ch != '"') f.append(ch) else if (text.getOrNull(i + 1) == '"') { f.append('"'); i++ } else quoted = false
                ch == '"' && quotes && f.isEmpty() -> quoted = true
                ch == sep -> field()
                ch == '\n' -> line()
                ch == '\r' -> { if (text.getOrNull(i + 1) == '\n') i++; line() }
                else -> f.append(ch)
            }
            i++
        }
        if (quoted) return rows(text, sep, quotes = false)
        if (f.isNotEmpty() || row.isNotEmpty()) line()
        return out
    }
}
