package com.wetune

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.wetune.sources.Track
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.pow

/**
 * What you actually play: a play count and last-played time per song, kept on the phone (most played 300). Feeds
 * Home's "Top picks for you", so it's your own listening rather than YouTube's guesses.
 */
object PlayStats {
    class Entry(val t: Track, val n: Int, val last: Long)

    private val prefs by lazy { App.ctx.getSharedPreferences("play_stats", Context.MODE_PRIVATE) }
    private val map: LinkedHashMap<String, Entry> by lazy { load() }
    /** Bumped on every counted play, so Home re-ranks. */
    var version by mutableIntStateOf(0); private set

    /** [t] started playing. */
    fun played(t: Track, now: Long = System.currentTimeMillis()) {
        val e = map[t.id]
        map[t.id] = Entry(t, (e?.n ?: 0) + 1, now)
        if (map.size > 300) map.entries.minByOrNull { score(it.value, now) }?.let { map.remove(it.key) }
        save()
        version++
    }

    /** How many times [id] has played on this phone (0 when never). */
    fun count(id: String): Int = map[id]?.n ?: 0

    /** Every song counted here (Moments picks the ones you play a lot). */
    fun entries(): List<Entry> = map.values.toList()

    /** Top picks: your plays here and your YouTube Music [history], best first; [fill] tops it up when there's too little. */
    fun topPicks(history: List<Track>, fill: List<Track>, now: Long = System.currentTimeMillis()): List<Track> =
        rankPicks(map.values.toList(), history, fill, now)

    private fun load(): LinkedHashMap<String, Entry> {
        val out = LinkedHashMap<String, Entry>()
        runCatching {
            val a = JSONArray(prefs.getString("all", "[]"))
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                val t = Track.fromJson(o.getJSONObject("t"))
                out[t.id] = Entry(t, o.optInt("n"), o.optLong("last"))
            }
        }
        return out
    }

    private fun save() {
        val a = JSONArray()
        map.values.forEach { a.put(JSONObject().put("t", it.t.toJson()).put("n", it.n).put("last", it.last)) }
        prefs.edit().putString("all", a.toString()).apply()
    }
}

private const val DAY = 86_400_000.0

/** A song's weight from its plays here: each play counts, halving every two weeks since it was last played. */
internal fun score(e: PlayStats.Entry, now: Long): Double = e.n * 0.5.pow(((now - e.last).coerceAtLeast(0) / DAY) / 14.0)

/**
 * Plays here (count, faded by age) plus YouTube Music history (newest first; a song showing up more than once adds
 * up, nearer the top counts more), best first; topped up from [fill] when fewer than 8 songs have any plays.
 */
internal fun rankPicks(local: List<PlayStats.Entry>, history: List<Track>, fill: List<Track>, now: Long, count: Int = 20): List<Track> {
    val score = HashMap<String, Double>(); val track = LinkedHashMap<String, Track>()
    local.forEach { e -> score[e.t.id] = (score[e.t.id] ?: 0.0) + score(e, now); track.putIfAbsent(e.t.id, e.t) }
    history.forEachIndexed { i, t -> score[t.id] = (score[t.id] ?: 0.0) + 1.5 * 0.5.pow(i / 25.0); track.putIfAbsent(t.id, t) }
    val ranked = track.values.sortedByDescending { score[it.id] ?: 0.0 }
    val topped = if (ranked.size >= 8) ranked else ranked + fill.filter { f -> ranked.none { it.id == f.id } }
    return topped.take(count)
}
