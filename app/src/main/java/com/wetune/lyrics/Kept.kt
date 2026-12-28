package com.wetune.lyrics

import com.wetune.Downloads
import com.wetune.Lyrics.Line
import com.wetune.Lyrics.Version
import com.wetune.Lyrics.Word
import com.wetune.sources.Track
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * The lyrics of a downloaded song, in a file beside its audio, so they show with no internet and go when the download
 * goes. An empty file: looked up (its date says when) and none found. [picked]: the user chose this version over the best match.
 */
class Kept(val version: Version, val picked: Boolean) {
    companion object {
        fun file(t: Track) = File(Downloads.file(t).path + ".lyrics")

        fun read(t: Track): Kept? = runCatching {
            val f = file(t)
            if (f.length() == 0L) null else fromJson(JSONObject(f.readText()))
        }.getOrNull()

        /** Whether the background may look for [t]'s lyrics: none kept, and not asked in the last 7 days. */
        fun due(t: Track, now: Long = System.currentTimeMillis()): Boolean {
            val f = file(t)
            return !f.exists() || (f.length() == 0L && now - f.lastModified() !in 0 until 7 * 24 * 3_600_000L)
        }

        /** Keeps [v] (null: there are none) for [t], only while it's downloaded. "None" never replaces kept lyrics. */
        @Synchronized fun save(t: Track, v: Version?, picked: Boolean) {
            val f = file(t)
            if (!Downloads.file(t).exists()) return
            if (v == null && f.exists()) { if (f.length() == 0L) f.setLastModified(System.currentTimeMillis()); return }
            val tmp = File(f.path + ".part")
            tmp.writeText(if (v == null) "" else toJson(v, picked).toString())
            Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING)
            if (!Downloads.file(t).exists()) f.delete() // the download was removed meanwhile
        }

        // lines as [ms, endMs, text] and, when timed by word, a fourth item: [[ms, endMs, text], …]
        fun toJson(v: Version, picked: Boolean): JSONObject = JSONObject()
            .put("id", v.id).put("title", v.title).put("artist", v.artist).put("album", v.album).put("source", v.source)
            .put("synced", v.synced).put("words", v.words).put("durationMs", v.durationMs).put("picked", picked)
            .put("lines", JSONArray(v.lines.map { l ->
                JSONArray(listOf(l.ms, l.endMs, l.text)).apply {
                    l.words?.let { ws -> put(JSONArray(ws.map { JSONArray(listOf(it.ms, it.endMs, it.text)) })) }
                }
            }))

        fun fromJson(o: JSONObject): Kept {
            fun JSONArray.arrays() = (0 until length()).map { getJSONArray(it) }
            val lines = o.getJSONArray("lines").arrays().map { l ->
                Line(l.getLong(0), l.getString(2), l.getLong(1), l.optJSONArray(3)?.arrays()?.map { Word(it.getLong(0), it.getLong(1), it.getString(2)) })
            }
            return Kept(Version(o.getLong("id"), o.getString("title"), o.getString("artist"), o.getString("album"), o.getBoolean("synced"), lines,
                o.getString("source"), o.getBoolean("words"), o.getLong("durationMs")), o.getBoolean("picked"))
        }
    }
}
