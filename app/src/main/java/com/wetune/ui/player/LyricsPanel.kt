package com.wetune.ui.player

import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.height
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Column

import com.wetune.ui.TextSize
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.wetune.Lyrics
import com.wetune.Playback
import com.wetune.Roman
import com.wetune.Settings
import com.wetune.rememberPosition
import com.wetune.sources.Track
import com.wetune.ui.Motion
import com.wetune.ui.Type
import com.wetune.ui.WT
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
 * the original with this reading under it. Synchronous (a lookup table and ICU), so there is nothing to wait for.
 */
fun lyricText(raw: String): String = if (Settings.lyricsRoman) romanize(raw) ?: raw else raw

/** Latin letters for a lyric in another script; null when it's already Latin. Hindi and Tamil the way lyrics are typed, others via ICU. */
fun romanize(text: String): String? {
    if (text.all { it.code < 0x250 }) return null
    if (lyricScript(text) in Settings.romanKeep.split(',')) return null // a script the user reads: leave it as written
    val pre = Roman.convert(text)
    val out = if (pre.all { it.code < 0x250 }) pre else runCatching { romanizer?.transliterate(pre) }.getOrNull() ?: pre
    return out.takeIf { it.isNotBlank() && it != text }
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

