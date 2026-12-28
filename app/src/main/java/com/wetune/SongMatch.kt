package com.wetune

import com.wetune.sources.Track
import java.text.Normalizer
import kotlin.math.abs

/**
 * Finds a Spotify song among YouTube Music's search results, and says honestly how sure it is. Stricter than
 * [SourceMatch] (which looks for a better copy of a song already playing): here a wrong pick lands in a playlist, so
 * another language, a live or karaoke version, a different length or another artist is always the user's call.
 */
object SongMatch {
    /** Sure: title, artist and length agree. Name: title and artist agree, no length to compare. Check: the user decides. */
    enum class Verdict { Sure, Name, Check, Missing }

    /** [track]: the best one (a guess when [verdict] is Check); [options]: what to choose from; [why] it needs a look. */
    class Result(val verdict: Verdict, val track: Track? = null, val options: List<Track> = emptyList(), val why: String = "") {
        val ok get() = verdict == Verdict.Sure || verdict == Verdict.Name
    }

    private const val CLOSE_MS = 5_000L // masters of one recording differ by a few seconds
    private const val SAME_MS = 2_000L
    private const val OPTIONS = 5

    private val LANGS = setOf("telugu", "tamil", "hindi", "malayalam", "kannada", "bengali", "marathi", "punjabi", "gujarati", "bhojpuri", "odia", "english")
    private val VERSIONS = setOf(
        "remix", "mix", "edit", "extended", "live", "cover", "acoustic", "unplugged", "reprise", "lofi", "slowed", "reverb", "sped", "nightcore",
        "instrumental", "karaoke", "acapella", "mashup", "tribute", "demo", "rework", "8d",
    )
    private val BY_ARTIST = setOf("karaoke", "tribute", "cover", "instrumental", "lofi", "nightcore", "8d")
    private val BY_ALBUM = setOf("live", "unplugged", "karaoke", "tribute", "instrumental", "lofi", "acoustic")
    private val NOISE = setOf("official", "video", "audio", "lyric", "lyrics", "lyrical", "song", "full", "version", "original", "motion", "picture", "soundtrack", "ost", "hd", "4k", "remaster", "remastered")
    private val SAME_WORD = mapOf("covers" to "cover", "remixed" to "remix", "instrumentals" to "instrumental", "tributes" to "tribute")

    private val FEAT = Regex("[(\\[]\\s*(?:feat|ft|featuring|with)\\b[^)\\]]*[)\\]]|\\s(?:feat|ft)\\.\\s.*$")
    private val FROM = Regex("[(\\[]\\s*from\\b[^)\\]]*[)\\]]|\\s[-–]\\s*from\\s+\".*$")
    private val YEAR_REMASTER = Regex("\\b\\d{4}\\s+(?:digital\\s+)?remaster(?:ed)?\\b|\\bremaster(?:ed)?\\s+\\d{4}\\b")

    /** Lower case, plain quotes, no Latin accents (Indian vowel signs stay). */
    private fun fold(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("[\\u0300-\\u036f]"), "").let { Normalizer.normalize(it, Normalizer.Form.NFC) }
        .lowercase().replace(Regex("[“”„]"), "\"").replace(Regex("['’‘`]"), "")
        .replace(Regex("\\bsped[ -]up\\b"), "sped").replace(Regex("\\blo[ -]fi\\b"), "lofi").replace(Regex("\\ba cappella\\b"), "acapella")

    private fun tokens(folded: String) = folded.split(Regex("[^\\p{L}\\p{M}\\p{N}]+")).filter { it.isNotEmpty() }.map { SAME_WORD[it] ?: it }
    private fun plain(title: String) = fold(title).replace(FEAT, " ").replace(FROM, " ").replace(YEAR_REMASTER, " ")

    /** The title's own words: no "(From …)", featured names, version or language. Never empty for a title made only of those. */
    private fun core(plain: String): List<String> = tokens(plain).let { all -> all.filter { it !in NOISE && it !in LANGS && it !in VERSIONS }.ifEmpty { all } }
    private fun main(plain: String) = plain.split(" - ", " – ", "(", "[", "|").firstOrNull { it.isNotBlank() }.orEmpty()

    /** 1: the same title; 0.85: one is the other with a subtitle ("Hukum - Thalaivar Alappara"); less: the words they share. */
    internal fun title(a: String, b: String): Float {
        val pa = plain(a); val pb = plain(b)
        val x = core(pa); val y = core(pb)
        if (x.isEmpty() || y.isEmpty()) return 0f
        if (x.joinToString("") == y.joinToString("") || x.toSet() == y.toSet()) return 1f
        val mx = core(main(pa)); val my = core(main(pb))
        if (mx.isNotEmpty() && (mx == y || x == my)) return 0.85f
        val xs = x.toSet(); val ys = y.toSet()
        return 0.8f * 2 * (xs intersect ys).size / (xs.size + ys.size)
    }

    private fun name(a: String, b: String): Boolean {
        val x = tokens(fold(a)); val y = tokens(fold(b))
        if (x.isEmpty() || y.isEmpty()) return false
        return x.joinToString("") == y.joinToString("") || x.containsAll(y) || y.containsAll(x)
    }

    private fun langs(title: String, album: String) = tokens(fold("$title $album")).filterTo(HashSet()) { it in LANGS }
    private fun versions(title: String, artist: String, album: String): Set<String> =
        tokens(plain(title)).filter { it in VERSIONS }.toSet() + tokens(fold(artist)).filter { it in BY_ARTIST } + tokens(fold(album)).filter { it in BY_ALBUM }

    private class Fact(w: Wanted, val t: Track, video: Boolean) {
        val title = title(w.title, t.title)
        private val names = w.artists.count { a -> t.artistList.any { name(a, it.name) } }
        val by = names > 0
        val full = by && names == w.artists.size
        val gap = if (w.durationMs > 0 && t.durationMs > 0) abs(w.durationMs - t.durationMs) else null
        val versions = versions(t.title, t.artist, t.album)
        val wantVersions = versions(w.title, w.artists.joinToString(" "), w.album)
        val sameVersion = versions == wantVersions
        val langs = langs(t.title, t.album)
        val wantLangs = langs(w.title, w.album)
        val otherLang = langs.isNotEmpty() && wantLangs.isNotEmpty() && (langs intersect wantLangs).isEmpty()
        /** Worth showing at all; a title in another script still counts when the artist and the length agree. */
        val plausible = title >= 0.5f || (by && gap != null && gap <= SAME_MS)
        val score = title * 50 + (if (by) 20 + 5f * names / w.artists.size else 0f) +
            (when { gap == null -> 5; gap <= SAME_MS -> 20; gap <= CLOSE_MS -> 15; gap <= 10_000 -> 5; gap <= 30_000 -> 0; else -> -10 }) +
            (if (sameVersion) 0 else -40) + (if (otherLang) -40 else if (langs.isNotEmpty() && wantLangs.isNotEmpty()) 5 else if (langs != wantLangs) -3 else 0) -
            (if (video) 10 else 0)
    }

    /** The best of [songs] and [videos] (a song wins over an equal video) for [w]. Pure, so it's tested. */
    fun pick(w: Wanted, songs: List<Track>, videos: List<Track> = emptyList()): Result {
        val facts = (songs.map { Fact(w, it, false) } + videos.map { Fact(w, it, true) }).distinctBy { it.t.id }.filter { it.plausible }.sortedByDescending { it.score }
        val best = facts.firstOrNull() ?: return Result(Verdict.Missing)
        // the same title by the same people in another language: only the singers tell film dubs apart
        val rivals = facts.filter { it !== best && it.title >= 0.85f && it.by && it.sameVersion && it.langs != best.langs }
        val langKnown = best.langs.isNotEmpty() && best.wantLangs.isNotEmpty()
        val langOk = !best.otherLang && (langKnown || (best.langs == best.wantLangs && rivals.isEmpty()) || (best.full && rivals.none { it.full }))
        val near = best.gap != null && best.gap <= CLOSE_MS
        val same = best.by && best.sameVersion && langOk
        val verdict = when {
            same && near && (best.title == 1f || (best.title >= 0.85f && best.gap!! <= SAME_MS)) -> Verdict.Sure
            same && best.gap == null && best.title == 1f -> Verdict.Name
            else -> Verdict.Check
        }
        if (verdict != Verdict.Check) return Result(verdict, best.t)
        return Result(verdict, best.t, facts.take(OPTIONS).map { it.t }, why(w, best, langOk))
    }

    private fun why(w: Wanted, f: Fact, langOk: Boolean): String {
        val extra = (f.versions - f.wantVersions).firstOrNull(); val lost = (f.wantVersions - f.versions).firstOrNull()
        return when {
            extra != null -> "Found another version: ${label(extra)}"
            lost != null -> "Couldn't find the ${label(lost)} version"
            !langOk && f.langs.isNotEmpty() -> "May be the ${f.langs.first().replaceFirstChar { it.uppercase() }} version"
            f.gap != null && f.gap > CLOSE_MS -> "Found a ${if (f.t.durationMs < w.durationMs) "shorter" else "longer"} one, ${time(f.t.durationMs)}"
            !f.by && f.t.artist.isNotBlank() -> "Found under ${f.t.artist}"
            !langOk -> "May be in another language"
            else -> "Not sure this is the one"
        }
    }

    private fun label(v: String) = if (v == "sped") "sped up" else v
    private fun time(ms: Long) = (ms / 1000).let { "%d:%02d".format(it / 60, it % 60) }

    /**
     * Blocking. Searches with [search] (query, "songs" or "videos") until something certain turns up: songs by title and
     * artist, songs by title and film or second artist, then videos. Three requests at most.
     */
    fun find(w: Wanted, search: (String, String) -> List<Track>): Result {
        val title = w.title.replace(Regex(FEAT.pattern, RegexOption.IGNORE_CASE), " ").replace(Regex("[\"“”]"), "").trim().take(150)
        fun q(extra: String) = "$title ${extra.take(80)}".trim()
        val by = w.artists.firstOrNull().orEmpty()
        val asks = listOf(q(by), q(w.album.ifEmpty { w.artists.getOrNull(1).orEmpty() })).distinct()
        var songs = emptyList<Track>()
        for (a in asks) {
            songs = songs + search(a, "songs")
            pick(w, songs).let { if (it.ok) return it }
        }
        return pick(w, songs, search(asks[0], "videos"))
    }
}
