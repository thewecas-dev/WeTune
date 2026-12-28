package com.wetune.ui.player


import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import com.wetune.Lyrics
import com.wetune.Roman
import com.wetune.Settings
import com.wetune.sources.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val romanizer by lazy {
    if (android.os.Build.VERSION.SDK_INT >= 29) runCatching { android.icu.text.Transliterator.getInstance("Any-Latin; Latin-ASCII") }.getOrNull() else null
}

/** The scripts offered in Settings › Lyrics › "Never romanize" (key = [lyricScript]'s answer). */
val RomanScripts = listOf(
    "TAMIL" to "Tamil", "DEVANAGARI" to "Hindi, Marathi (Devanagari)", "TELUGU" to "Telugu", "KANNADA" to "Kannada",
    "MALAYALAM" to "Malayalam", "BENGALI" to "Bengali", "GURMUKHI" to "Punjabi (Gurmukhi)", "GUJARATI" to "Gujarati",
    "ARABIC" to "Arabic, Urdu", "HANGUL" to "Korean", "JAPANESE" to "Japanese", "CHINESE" to "Chinese",
    "CYRILLIC" to "Russian, Ukrainian (Cyrillic)", "GREEK" to "Greek", "HEBREW" to "Hebrew", "THAI" to "Thai",
)

/** The writing system of a lyric line: its first non-Latin letter's script; kana anywhere = Japanese, other Han = Chinese. */
fun lyricScript(text: String): String? {
    var han = false
    var first: String? = null
    var i = 0
    while (i < text.length) {
        val cp = text.codePointAt(i); i += Character.charCount(cp)
        if (cp < 0x250 || !Character.isLetter(cp)) continue
        when (val s = Character.UnicodeScript.of(cp)) {
            Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA -> return "JAPANESE"
            Character.UnicodeScript.HAN -> han = true
            else -> if (first == null) first = s.name
        }
    }
    return first ?: if (han) "CHINESE" else null
}

/**
 * A lyric line as every single-line surface shows it (inline lyrics, the Canvas overlays, Standby): romanized when
 * Settings › Lyrics › Romanize is on and the line isn't in Latin letters already, else as written. Full lyrics keep
 * the original small under it. Synchronous (a lookup table and ICU), so there is nothing to wait for. [japanese]: [japaneseSong].
 */
fun lyricText(raw: String, japanese: Boolean): String = if (Settings.lyricsRoman) romanize(raw, japanese) ?: raw else raw

/** Latin letters for a lyric in another script; null when it's already Latin, or holds kanji ([japanese]: [japaneseSong]). Hindi and Tamil the way lyrics are typed, others via ICU. */
fun romanize(text: String, japanese: Boolean, keep: String = Settings.romanKeep): String? {
    if (text.all { it.code < 0x250 }) return null
    if (lyricScript(text) in keep.split(',')) return null // a script the user reads: leave it as written
    if (kanji(text, japanese)) return null // ICU reads them as Chinese
    return latin(text).takeIf { it.isNotBlank() && it != text }
}

private fun latin(text: String): String {
    val pre = Roman.convert(text)
    return if (pre.all { it.code < 0x250 }) pre else runCatching { romanizer?.transliterate(pre) }.getOrNull() ?: pre
}

/** Whether [text]'s Chinese characters are read in Japanese. */
internal fun kanji(text: String, japanese: Boolean) = hasHan(text) && (japanese || hasKana(text))

private fun hasHan(text: String) = text.codePoints().anyMatch { Character.UnicodeScript.of(it) == Character.UnicodeScript.HAN }

/** Any kana but の, which Chinese lyrics borrow. */
private fun hasKana(text: String) = text.any { it != 'の' && Character.UnicodeScript.of(it.code).let { s -> s == Character.UnicodeScript.HIRAGANA || s == Character.UnicodeScript.KATAKANA } }

/** Whether a song's lines without kana are Japanese too, not Chinese: enough of the others have some. */
fun japaneseSong(lines: List<Lyrics.Line>): Boolean {
    val kana = lines.count { hasKana(it.text) }
    return kana > 0 && kana * 2 >= lines.count { hasHan(it.text) && !hasKana(it.text) }
}

/** [line] in Latin letters, its word timings with it; null when [romanize] has none. */
fun romanLine(line: Lyrics.Line, japanese: Boolean, keep: String = Settings.romanKeep): Lyrics.Line? =
    romanize(line.text, japanese, keep)?.let { r -> line.copy(text = r, words = line.words?.takeIf { it.isNotEmpty() }?.let { romanWords(r, it) }) }

/** [text], a whole line's reading, shared among the timed pieces [ws] of the original: word for word when both have as many, else over the line. */
internal fun romanWords(text: String, ws: List<Lyrics.Word>): List<Lyrics.Word> {
    val said = mutableListOf<MutableList<Lyrics.Word>>() // a word may be timed in several pieces
    for (w in ws) if (said.isEmpty() || said.last().last().text.lastOrNull()?.isWhitespace() == true && w.text.isNotBlank()) said += mutableListOf(w) else said.last() += w
    val read = Regex("""\S+\s*""").findAll(text).map { it.value }.toList()
    return if (said.size == read.size) said.zip(read).flatMap { (w, r) -> share(r, w) } else share(text, ws)
}

/** [text] cut into [ws]' own readings, or by how long each of them is where they don't add up to it (a syllable reads otherwise within its word). */
private fun share(text: String, ws: List<Lyrics.Word>): List<Lyrics.Word> {
    val own = ws.map { latin(it.text.trim()) }
    var at = 0
    val exact = own.map { r -> at = if (at >= 0 && text.startsWith(r, at)) (at + r.length).let { e -> e + text.drop(e).takeWhile(Char::isWhitespace).length } else -1; at }
    val all = own.sumOf { it.length }.coerceAtLeast(1)
    val ends = if (exact.last() == text.length) exact else own.runningFold(0) { a, r -> a + r.length }.drop(1).map { it * text.length / all }.dropLast(1) + text.length
    return ws.indices.map { i -> ws[i].copy(text = text.substring(if (i == 0) 0 else ends[i - 1], ends[i])) }.filter { it.text.isNotEmpty() }
}

/**
 * The song's lyric versions, loaded off the main thread (cache-aware); null while loading. Starts from this song's
 * cache on every song change (produceState would keep showing the previous song's lyrics).
 */
@Composable
fun inlineLyricsFor(t: Track): List<Lyrics.Version>? {
    val s = remember(t.id) { mutableStateOf(Lyrics.cached(t.id)) }
    LaunchedEffect(t.id) {
        if (s.value == null) s.value = withContext(Dispatchers.IO) { runCatching { Lyrics.versions(t) }.getOrDefault(emptyList()) }
    }
    return s.value
}

