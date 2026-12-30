package com.wetune.sources

import com.wetune.objects
import org.json.JSONArray
import org.json.JSONObject

/**
 * A playable song from any source.
 * [ref] is the source's own id: YouTube videoId, content:// uri, JioSaavn encrypted url, Subsonic song id.
 */
data class Track(
    val source: String, // yt | local | saavn | subsonic
    val ref: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val art: String? = null,
    val durationMs: Long = 0,
    val setVideoId: String? = null, // YouTube playlist entry id, needed to remove it from a playlist
    val views: String = "", // "12M views" or "1.2B plays", when the page it came from says so (not saved)
    val artists: List<Artist> = emptyList(), // every artist in order, with pages (YouTube); [artist] is their names joined
    val no: Int = 0, // its number on [album] (disc x 1000 + track where discs are known); 0: not known
) {
    val id: String get() = "$source:$ref"

    /** Every artist in order; a song without [artists] (other sources, saved before they were kept) splits [artist], no pages. */
    val artistList: List<Artist> get() = artists.ifEmpty { artist.split(", ").map { it.trim() }.filter { it.isNotEmpty() }.map { Artist(it) } }

    /** "A, B & C". */
    val artistLine: String get() = artistList.map { it.name }.let { if (it.size < 2) it.joinToString() else it.dropLast(1).joinToString(", ") + " & " + it.last() }

    fun toJson(): JSONObject = JSONObject()
        .put("source", source).put("ref", ref).put("title", title).put("artist", artist)
        .put("album", album).put("art", art).put("durationMs", durationMs)
        .apply { if (no > 0) put("no", no) }
        .apply { if (artists.isNotEmpty()) put("artists", JSONArray(artists.map { JSONObject().put("name", it.name).put("id", it.browseId) })) }

    companion object {
        fun fromJson(o: JSONObject) = Track(
            source = o.getString("source"),
            ref = o.getString("ref"),
            title = o.optString("title"),
            artist = o.optString("artist"),
            album = o.optString("album"),
            art = if (o.isNull("art")) null else o.optString("art").ifEmpty { null },
            durationMs = o.optLong("durationMs"),
            artists = o.optJSONArray("artists").objects().map { Artist(it.optString("name"), it.optString("id").ifEmpty { null }) },
            no = o.optInt("no"),
        )
    }
}

/** One of a song's artists; [browseId] is its artist page, null when YouTube doesn't link the name. */
data class Artist(val name: String, val browseId: String? = null)

/** A browsable YouTube Music page: album, playlist or artist. */
data class Card(val browseId: String, val title: String, val subtitle: String, val art: String?)

interface Source {
    val label: String

    /** Blocking; call off the main thread. */
    fun search(query: String): List<Track>

    /** Blocking; returns a URL ExoPlayer can play. */
    fun streamUrl(ref: String, high: Boolean): String
}
