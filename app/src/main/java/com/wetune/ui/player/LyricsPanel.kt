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

import com.wetune.ui.Radius
import com.wetune.ui.Rows
import com.wetune.ui.Space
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
import com.wetune.ui.Icons
import com.wetune.ui.MenuRow
import com.wetune.ui.shrinkToFit
import com.wetune.ui.Motion
import com.wetune.ui.Sheet
import com.wetune.ui.SheetTitle
import com.wetune.ui.Txt
import com.wetune.ui.Type
import com.wetune.ui.WT
import com.wetune.ui.press
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Full-screen lyrics. Synced lyrics follow the song: the sung line is bright, its neighbours dim,
 * the rest dimmer; the list glides to keep it near the top third. Only the line index is state the list recomposes on;
 * the sung line alone updates per frame (word-by-word fill).
 */
@Composable
fun LyricsPanel(t: Track, modifier: Modifier = Modifier, tools: Boolean = true) {
    val c = WT.c
    val v = inlineLyricsFor(t)
    // Customize › Lyrics › Size (24 / 30 / 36 sp)
    val size = Settings.lyricsSize.coerceIn(16, 48)
    val style = Type.title.copy(fontSize = size.sp, textAlign = lyricsTextAlign(), fontWeight = androidx.compose.ui.text.font.FontWeight(800), letterSpacing = (-0.02).em, lineHeight = 1.22.em)
    Column(modifier.fillMaxSize()) {
        if (tools) LyricsTools(t, v.orEmpty()) // upright they're in the page's tray (LyricsTray)
        if (v == null || v.isEmpty()) Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Txt(if (v == null) "Finding lyrics…" else "No lyrics for this song", Type.body, color = c.onSecondary)
        } else Lines(t, v, style, Modifier.weight(1f))
    }
}

@Composable
private fun Lines(t: Track, v: List<Lyrics.Version>, style: TextStyle, modifier: Modifier) {
    val c = WT.c
    val lines = (v.getOrNull(Lyrics.choice[t.id] ?: 0) ?: v.first()).lines
    val synced = lines.firstOrNull()?.ms?.let { it >= 0 } == true
    val pos = rememberPosition()
    val current by remember(lines) { derivedStateOf { if (synced) lines.indexOfLast { it.ms <= pos.value + 300 + Lyrics.offset(t.id) } else -1 } }
    // opens at the sung line (animating there from the top built every line on the way: a stutter on opening)
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (current - 2).coerceAtLeast(0))
    // Customize › Lyrics › Animation. Focus runs on ONE clock: a float [focus] moving to the sung line, which
    // also scrolls the list frame by frame, so the scroll, size, blur and dim can never drift apart
    val anim = lyricAnim()
    val clock = anim == "focus"
    val focus = remember(lines) { androidx.compose.runtime.mutableFloatStateOf(current.toFloat()) }
    LaunchedEffect(current, clock) {
        if (current < 0) return@LaunchedEffect
        val anchor = (current - 2).coerceAtLeast(0)
        if (!clock) { state.animateScrollToItem(anchor); focus.floatValue = current.toFloat(); return@LaunchedEffect }
        val from = focus.floatValue; val to = current.toFloat()
        val item = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == anchor }
        if (kotlin.math.abs(to - from) > 3f || item == null) { state.scrollToItem(anchor); focus.floatValue = to; return@LaunchedEffect } // a seek: no long glide
        val spec = androidx.compose.animation.core.spring<Float>(1f, 120f)
        val dist = item.offset.toFloat()
        var reached = 0f
        fun at(v: Float) { reached = v; focus.floatValue = from + (to - from) * v }
        // the user dragging the list: the focus still moves, the list stays under the finger
        if (!state.isScrollInProgress) try {
            state.scroll {
                var done = 0f
                androidx.compose.animation.core.animate(0f, 1f, animationSpec = spec) { v, _ -> done += scrollBy(dist * v - done); at(v) }
            }
        } catch (e: kotlinx.coroutines.CancellationException) { ensureActive() } // a touch took the list mid-glide: not our cancel
        // the rest of the way without the scroll (else the sung line stayed dim, blurred and half-filled until the next line)
        if (reached < 1f) androidx.compose.animation.core.animate(reached, 1f, animationSpec = spec) { v, _ -> at(v) }
    }
    val blurs = if (anim == "focus") rememberBlurSteps() else null
    val originX = when (lyricsAlignment()) { Alignment.CenterHorizontally -> 0.5f; Alignment.End -> 1f; else -> 0f }
    val roman = Settings.lyricsRoman
    val colors = sungColors()

    LazyColumn(
        modifier.fillMaxSize()
            // soft top/bottom edges so lines drift in and out instead of being cut
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithCache {
                val fade = Brush.verticalGradient(0f to Color.Transparent, 0.08f to Color.Black, 0.85f to Color.Black, 1f to Color.Transparent)
                onDrawWithContent { drawContent(); drawRect(fade, blendMode = BlendMode.DstIn) }
            },
        state = state,
        contentPadding = PaddingValues(top = Space.s, bottom = 200.dp),
    ) {
        itemsIndexed(lines, key = { i, _ -> i }) { i, line ->
            val target = when { !synced -> 1f; i == current -> 1f; i == current - 1 || i == current + 1 -> 0.32f; else -> 0.2f }
            val alpha by animateFloatAsState(target, Motion.push(), label = "line")
            // the gradient crossfades in and out with the line's own brightening, never switching at once
            val hot = animateFloatAsState(if (synced && i == current) 1f else 0f, Motion.push(), label = "sung")
            // how far this line is from the focus (Focus), read in the layer and the draw only
            val d = { if (synced) kotlin.math.abs(i - focus.floatValue) else 0f }
            Column(
                Modifier.fillMaxWidth().padding(vertical = Space.s)
                    .graphicsLayer {
                        when (anim) {
                            "focus" -> {
                                val dd = d()
                                this.alpha = focusAlpha(dd)
                                val s = focusScale(dd); scaleX = s; scaleY = s
                                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(originX, 0.5f) // from the line's start edge
                                renderEffect = blurs?.at(focusBlur(dd))
                            }
                            else -> this.alpha = alpha
                        }
                    }
                    .then(if (synced) Modifier.press("Play from this line") { Playback.seek((line.ms - Lyrics.offset(t.id)).coerceAtLeast(0)) } else Modifier),
                horizontalAlignment = lyricsAlignment(),
            ) {
                // word timings on every line that has them (one text for the line, so it never re-lays out as it's sung)
                val ws = line.words?.takeIf { synced && Settings.lyricsWords }
                val text = remember(line, ws) { ws?.joinToString("") { it.text } ?: line.text }
                val near: () -> Float = if (!synced) ({ 0f }) else if (clock) ({ (1f - d()).coerceIn(0f, 1f) }) else ({ hot.value })
                LyricLine(text, ws, style, colors, anim, near, pos, t.id, line.ms, lines.getOrNull(i + 1)?.ms ?: (line.ms + 4000L))
                if (roman) remember(line.text, Settings.romanKeep) { romanize(line.text) }?.let { Txt(it, Type.body, Modifier.padding(top = Space.xs), color = c.onSecondary, lines = 3) }
            }
        }
    }
}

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

/** Source · Timing · Romanize, above the lines. Source and Timing open a sheet; Romanize toggles in place. */
@Composable
private fun LyricsTools(t: Track, versions: List<Lyrics.Version>) {
    val chosen = versions.getOrNull(Lyrics.choice[t.id] ?: 0) ?: versions.firstOrNull()
    val offset = Lyrics.offset(t.id)
    Row(
        Modifier.fillMaxWidth().padding(top = Space.xs, bottom = Space.s),
        horizontalArrangement = Arrangement.spacedBy(Space.s),
    ) {
        // always all three, in place; Source and Timing sit dimmed until the song has lyrics. Romanize is a preference,
        // not an action on these lyrics: it works (and shows on / off) while they load too.
        val has = versions.isNotEmpty()
        ToolPill(chosen?.source ?: "Source", false, Icons.Lyrics, Modifier.weight(1f), enabled = has) { Sheet.show { SourceSheet(t, versions) } }
        ToolPill(if (offset == 0L) "Timing" else "%+.1f s".format(offset / 1000f), offset != 0L, Icons.Timing, modifier = Modifier.weight(1f), enabled = has && chosen?.synced == true) { Sheet.show { TimingSheet(t, versions) } }
        ToolPill("Romanize", Settings.lyricsRoman, Icons.Romanize, modifier = Modifier.weight(1f)) { Settings.lyricsRoman = !Settings.lyricsRoman }
    }
}

@Composable
private fun SourceSheet(t: Track, versions: List<Lyrics.Version>) {
    val pick = Lyrics.choice[t.id] ?: 0
    SheetTitle("Lyrics source")
    versions.forEachIndexed { i, v ->
        val kind = when { v.words -> "word by word"; v.synced -> "synced"; else -> "plain" }
        MenuRow(Icons.Check.takeIf { i == pick }, "${v.source} · $kind") { Lyrics.choice[t.id] = i }
    }
    // the look and the source order for every song live in Customize › Lyrics
    MenuRow(Icons.Settings, "Lyrics settings") { NowPlaying.close(); Customize.open(CustomizeSurface.Lyrics) }
}

/**
 * Lyrics timing: the sung line live at the top (so the user syncs by eye), a big readout, ±0.1 s / ±0.5 s steps either
 * side of it, a fine slider over ±5 s, and Reset. Changes apply instantly; the sheet stays open.
 */
@Composable
private fun TimingSheet(t: Track, versions: List<Lyrics.Version>) {
    val c = WT.c
    val id = t.id
    val offset = Lyrics.offset(id)
    val lines = (versions.getOrNull(Lyrics.choice[id] ?: 0) ?: versions.first()).lines
    val pos = rememberPosition()
    val current by remember(lines) { derivedStateOf { lines.indexOfLast { it.ms <= pos.value + 300 + Lyrics.offset(id) } } }
    fun set(ms: Long) = Lyrics.setOffset(id, ms.coerceIn(-5000L, 5000L))
    Column(Modifier.fillMaxWidth().padding(horizontal = Space.l), horizontalAlignment = Alignment.CenterHorizontally) {
        Txt("Lyrics timing", Type.headline, Modifier.fillMaxWidth().padding(vertical = Space.s))
        // the line being sung with this timing, sliding as it changes
        androidx.compose.animation.AnimatedContent(
            targetState = current,
            transitionSpec = {
                (androidx.compose.animation.slideInVertically(Motion.push()) { it / 2 } + androidx.compose.animation.fadeIn(Motion.push())) togetherWith
                    (androidx.compose.animation.slideOutVertically(Motion.push()) { -it / 2 } + androidx.compose.animation.fadeOut(Motion.small()))
            },
            modifier = Modifier.fillMaxWidth().padding(top = Space.s).height(Rows.one).clip(Radius.Container).background(c.on.copy(alpha = 0.06f)),
            contentAlignment = Alignment.Center,
            label = "timing-line",
        ) { i ->
            Box(Modifier.fillMaxSize().padding(horizontal = Space.l), contentAlignment = Alignment.Center) {
                Txt(lines.getOrNull(i)?.text?.ifBlank { "♪" } ?: "♪", Type.button.copy(textAlign = androidx.compose.ui.text.style.TextAlign.Center), Modifier.fillMaxWidth(), color = c.on)
            }
        }
        Txt(
            when { offset == 0L -> "In sync"; else -> "%+.1f s".format(offset / 1000f) },
            Type.largeTitle.copy(fontFeatureSettings = "tnum"), Modifier.padding(top = Space.l),
        )
        Txt(
            when { offset > 0 -> "Lines show earlier"; offset < 0 -> "Lines show later"; else -> "The lyrics' own timing" },
            Type.sub, Modifier.padding(top = Space.s), color = c.onSecondary,
        )
        Row(Modifier.fillMaxWidth().padding(top = Space.l), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
            StepPill("−0.5", "Half a second later", Modifier.weight(1f)) { set(offset - 500) }
            StepPill("−0.1", "A tenth of a second later", Modifier.weight(1f)) { set(offset - 100) }
            StepPill("+0.1", "A tenth of a second earlier", Modifier.weight(1f)) { set(offset + 100) }
            StepPill("+0.5", "Half a second earlier", Modifier.weight(1f)) { set(offset + 500) }
        }
        Box(Modifier.fillMaxWidth().padding(top = Space.m)) {
            Slider((offset / 100).toInt(), -50..50, "Lyrics timing, tenths of a second", mark = 0) { set(it * 100L) } // notch, snap and double-tap: in sync
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Txt("Later", Type.caption, color = c.onTertiary); Txt("Earlier", Type.caption, color = c.onTertiary)
        }
        ToolPill("Reset", false, Icons.Reset, Modifier.padding(top = Space.l, bottom = Space.xs).fillMaxWidth(), enabled = offset != 0L) { set(0) }
    }
}

@Composable
private fun StepPill(text: String, label: String, modifier: Modifier, onClick: () -> Unit) {
    val (bg, fg) = pillColors(false, WT.c)
    Box(
        modifier.height(Rows.target).clip(Radius.Control).background(bg).press(label, shape = Radius.Control, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Txt("$text s", Type.button.copy(fontFeatureSettings = "tnum"), color = fg) }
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

/** Inline lyrics' row height (dp) under the title (their text is Type.body, a size under the title's, so three lines never crowd). */
const val INLINE_ROW = 26f

/**
 * Inline lyrics in the normal sheet ([lines] = 1 or 3: previous dim, sung bright, next dim), sliding up as the song
 * moves on. Recomposes only when the sung line changes. Tapping opens full-screen lyrics.
 */
@Composable
fun InlineLyrics(t: Track, versions: List<Lyrics.Version>, lines: Int, look: TextStyle? = null, lineHeight: androidx.compose.ui.unit.Dp = INLINE_ROW.dp, center: Boolean = false) {
    val c = WT.c
    val all = (versions.getOrNull(Lyrics.choice[t.id] ?: 0) ?: versions.first()).lines
    val pos = rememberPosition()
    val current by remember(all) { derivedStateOf { all.indexOfLast { it.ms <= pos.value + 300 + Lyrics.offset(t.id) } } }
    // regular weight, a size under the title: it reads as the words being sung, not as a second title above them
    val style = look ?: Type.body
    // as the sung line advances every line slides up one row: one line rolls over on the way, three lines scroll calmly
    // with the middle line slightly larger. Only one float animates, read in the layer.
    val roll = remember(all) { androidx.compose.animation.core.Animatable(current.toFloat()) }
    // dragging the lines up or down scrolls through the song's lines; letting go plays from the line in the middle
    var dragging by remember { androidx.compose.runtime.mutableStateOf(false) }
    // the line a drag let go on: held until the player's position gets there (it reports a beat later; without this the
    // lines rolled back to the old line first, then forward again), at most 1.5 s
    var landing by remember { androidx.compose.runtime.mutableIntStateOf(-1) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val lineH = with(androidx.compose.ui.platform.LocalDensity.current) { lineHeight.toPx() }
    // Settings › Lyrics › Animation: the roll is the one clock the lines' size, blur, dim and colour all read
    val anim = lyricAnim()
    val colors = sungColors()
    val blurs = if (anim == "focus") rememberBlurSteps() else null
    LaunchedEffect(current, dragging, landing) {
        if (dragging) return@LaunchedEffect
        if (landing >= 0) { if (current == landing) landing = -1 else return@LaunchedEffect }
        if (kotlin.math.abs(current - roll.value) > 3f) roll.snapTo(current.toFloat()) // a seek: no long spin
        else roll.animateTo(current.toFloat(), when (anim) {
            "focus" -> androidx.compose.animation.core.spring(1f, 140f)
            else -> tween(520, easing = Motion.Standard)
        })
    }
    // the lines drawn are the ones around the drum's centre (the sung line, or where a drag has scrolled to)
    val centre by remember(all) { derivedStateOf { roll.value.roundToInt() } }
    val reach = if (lines == 3) 1.6f else 1f // how far from the centre (in lines) a line stays visible
    // Settings › Lyrics › Alignment, or centred where the layout centres its title (the Capsule layout, the Canvas)
    val align = if (center) Alignment.CenterHorizontally else lyricsAlignment()
    val originX = when (align) { Alignment.CenterHorizontally -> 0.5f; Alignment.End -> 1f; else -> 0f }
    Box(
        Modifier.fillMaxSize().clipToBounds()
            .pointerInput(all) {
                var start = 0f; var drag = 0f
                detectVerticalDragGestures(
                    onDragStart = { dragging = true; start = roll.value; drag = 0f },
                    onVerticalDrag = { ch, dy ->
                        ch.consume(); drag += dy
                        scope.launch { roll.snapTo((start - drag / lineH).coerceIn(0f, all.lastIndex.toFloat())) }
                    },
                    onDragEnd = {
                        val k = roll.value.roundToInt().coerceIn(0, all.lastIndex)
                        scope.launch { roll.animateTo(k.toFloat(), tween(220, easing = Motion.Standard)) }
                        all.getOrNull(k)?.let { Playback.seek((it.ms - Lyrics.offset(t.id)).coerceAtLeast(0)) } // plays from that line
                        landing = k
                        scope.launch { delay(1500); if (landing == k) landing = -1 }
                        dragging = false
                    },
                    onDragCancel = { dragging = false },
                )
            }
            .press("Lyrics. Open full screen; drag to scroll") {
                if (NowPlaying.wide) NowPlaying.panel = NowPlaying.Panel.Lyrics else NowPlaying.openPage(0)
            },
        contentAlignment = Alignment.Center,
    ) {
        for (k in (centre - 2)..(centre + 2)) androidx.compose.runtime.key(k) {
            // an instrumental stretch (a blank line, or before the first line): a still music note
            val music = all.getOrNull(k)?.text.isNullOrBlank() && (k == centre || all.getOrNull(k) != null)
            val raw = all.getOrNull(k)?.text ?: ""
            val text = lyricText(raw)
            val line = Modifier.fillMaxWidth().height(lineHeight).graphicsLayer {
                    val d = k - roll.value // lines from the centre, fractional while rolling
                    val dist = kotlin.math.abs(d)
                    translationY = d * lineHeight.toPx()
                    if (lines == 1) {
                        // one line: the lines sit on a turning drum, [step]° apart, on a radius that keeps them a line
                        // apart: the leaving one curves up and away tipping its top back, the arriving one rises from
                        // under (positive rotationX tips the top edge away), each a little smaller as it turns off the front
                        val step = 32f
                        val deg = (d * step).coerceIn(-90f, 90f)
                        val rad = Math.toRadians(deg.toDouble())
                        val radius = lineHeight.toPx() / kotlin.math.sin(Math.toRadians(step.toDouble())).toFloat()
                        translationY = radius * kotlin.math.sin(rad).toFloat()
                        rotationX = -deg
                        val s = 1f - 0.15f * (1f - kotlin.math.cos(rad).toFloat())
                        scaleX = s; scaleY = s
                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(originX, 0.5f) // from the lines' own side
                        cameraDistance = 10f * density
                    } else {
                        // three lines: a calm scroll; the line arriving in the middle grows a little, the one leaving settles back
                        // (Focus 0.92, the others 0.90)
                        val s = 1f - (if (anim == "focus") 0.08f else 0.1f) * dist.coerceAtMost(1f)
                        scaleX = s; scaleY = s
                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(originX, 0.5f) // from the lines' own side
                    }
                    // fades out at the rim; neighbours dim
                    alpha = (reach - dist).coerceIn(0f, 1f) * (1f - 0.62f * dist.coerceAtMost(1f))
                    if (blurs != null) renderEffect = blurs.at(dist.coerceAtMost(1f)) // Focus: neighbours 1 dp out of focus
                }
            val words = all.getOrNull(k)?.words
            val at = Modifier.wrapContentWidth(align)
            if (music) Txt("♪", style.copy(fontSize = TextSize.title), line.wrapContentHeight(Alignment.CenterVertically).then(at), color = c.on.copy(alpha = 0.8f))
            else {
                // the sung line word by word as in full-screen lyrics (romanized text has no word timings: line timing)
                val ws = words?.takeIf { k == current && !dragging && Settings.lyricsWords && text == raw }
                val shown = remember(text, ws) { ws?.joinToString("") { it.text } ?: text }
                val start = all.getOrNull(k)?.ms ?: 0L
                LyricLine(
                    shown, ws, style, colors, anim, { 1f - kotlin.math.abs(k - roll.value) }, pos, t.id, start, all.getOrNull(k + 1)?.ms ?: (start + 4000L),
                    line.wrapContentHeight(Alignment.CenterVertically).then(at), lift = 1.dp, maxLines = 1,
                )
            }
        }
    }
}

/**
 * While a song's lyrics load: "Loading lyrics…", gently pulsing, where the lines will appear, on their side (Settings ›
 * Lyrics › Alignment, or centred where the layout centres its title, as [InlineLyrics]).
 */
@Composable
fun InlineLoading(center: Boolean = false) {
    val c = WT.c
    val pulse by androidx.compose.animation.core.rememberInfiniteTransition(label = "loading")
        .animateFloat(0.35f, 0.75f, androidx.compose.animation.core.infiniteRepeatable(tween(900, easing = Motion.Standard), androidx.compose.animation.core.RepeatMode.Reverse), label = "a")
    val at = when (if (center) Alignment.CenterHorizontally else lyricsAlignment()) {
        Alignment.CenterHorizontally -> Alignment.Center; Alignment.End -> Alignment.CenterEnd; else -> Alignment.CenterStart
    }
    Box(Modifier.fillMaxSize(), contentAlignment = at) {
        Txt("Loading lyrics…", Type.row, Modifier.graphicsLayer { alpha = pulse }, color = c.on)
    }
}

/** Off pills: near-white on a translucent fill; on: solid white, black text. Shared by the lyrics tools and the queue. */
fun pillColors(on: Boolean, c: com.wetune.ui.WeColors): Pair<Color, Color> =
    if (on) Color.White to Color.Black else c.on.copy(alpha = 0.1f) to c.on.copy(alpha = if (c.dark) 0.9f else 1f)

/** One lyrics tool pill, same look as the queue's Shuffle / Repeat / Automix. */
@Composable
internal fun ToolPill(text: String, on: Boolean, ic: com.wetune.ui.Ic? = null, modifier: Modifier = Modifier, enabled: Boolean = true, icModifier: Modifier = Modifier, onClick: () -> Unit) {
    val (bg, fg) = pillColors(on, WT.c)
    // unavailable dims only the label and icon: the pill keeps its shape and fill, so off, on and unavailable pills
    // still read as one row (fading the whole pill left an off pill as bare text and an on pill as dark text on nothing)
    val dim by androidx.compose.animation.core.animateFloatAsState(if (enabled) 1f else 0.4f, Motion.small(), label = "pill")
    Row(
        modifier.height(Rows.target).clip(Radius.Control).background(bg)
            .then(if (enabled) Modifier.press(text, shape = Radius.Control, onClick = onClick) else Modifier.semantics { contentDescription = "$text, unavailable"; disabled() })
            .padding(horizontal = Space.s),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        Row(Modifier.graphicsLayer { alpha = dim }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s)) {
            if (ic != null) com.wetune.ui.Icon(ic, fg, 16.dp, icModifier)
            Txt(text, Type.sub.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), Modifier.shrinkToFit(), color = fg)
        }
    }
}

/** The sung line's gradient, or choice [key]'s (the title's, Settings.titleColor); null until the cover's colours are known, or for White. */
@Composable
internal fun sungBrush(key: String = Settings.lyricsSung): Brush? {
    val c = WT.c
    val art = com.wetune.Playback.current?.art
    val cs = coverColors(art) ?: return null
    // in Now Playing: each stop to 4.5:1 on the hardest spot the controls read on
    val bg = LocalBehind.current?.bg ?: coverTones(cs)?.second?.let { Color.Black.copy(alpha = 0.1f).compositeOver(it) } ?: return null
    return sungBrushOf(key, cs, bg, c.on.luminance() > 0.5f)
}

/** The sung line's colours as stops, for the lyric animations that lay their own gradient; null for White. */
@Composable
internal fun sungColors(art: String? = com.wetune.Playback.current?.art): List<Color>? {
    val cs = coverColors(art) ?: return null
    val bg = LocalBehind.current?.bg ?: coverTones(cs)?.second?.let { Color.Black.copy(alpha = 0.1f).compositeOver(it) } ?: return null
    val onDark = WT.c.on.luminance() > 0.5f
    val key = Settings.lyricsSung
    return remember(key, cs, bg, onDark) { sungStops(key, cs, bg, onDark) }
}

/** [sungStops] as a brush: a gradient for Gradient, a plain fill for one colour; null for White (plain text). */
@Composable
internal fun sungBrushOf(key: String, cs: List<Color>, bg: Color, onDark: Boolean): Brush? = remember(key, cs, bg, onDark) {
    sungStops(key, cs, bg, onDark)?.let { if (it.size >= 2) Brush.horizontalGradient(it) else androidx.compose.ui.graphics.SolidColor(it.single()) }
}

/** Customize › Lyrics › Sung line and Now Playing › Title colour: the colours the sung lyric line and the Now Playing title wear. Gradient, White, and two of the cover's own colours. */
val SungColors = listOf("cover" to "Gradient", "white" to "White", "accent" to "Accent", "dominant" to "Dominant")

/**
 * The colours of choice [key] (see [SungColors]) for a cover sampled as [cs], each lifted to 4.5:1 on [bg] (toward
 * white for light text [onDark], black for dark): Gradient = the "Thread" stops ([threadStops]); Accent = the controls'
 * accent ([liftTone]); Dominant = the card's tone ([coverTones]). Null for White, or with too few samples. An unknown
 * saved key reads as Gradient.
 */
fun sungStops(key: String, cs: List<Color>, bg: Color, onDark: Boolean): List<Color>? {
    val toward = if (onDark) Color.White else Color.Black
    val (accent, dominant, _) = coverTones(cs) ?: return null
    val tone = when (key) {
        "white" -> return null
        "accent" -> liftTone(accent, onDark)
        "dominant" -> dominant
        else -> return threadStops(cs, bg, onDark).takeIf { it.size >= 2 }
    }
    return listOf(com.wetune.ui.liftToContrast(tone, bg, toward))
}

/** Settings › Lyrics › Alignment as a column alignment. */
fun lyricsAlignment(): Alignment.Horizontal = if (Settings.lyricsAlign == "center") Alignment.CenterHorizontally else Alignment.Start

/** Settings › Lyrics › Alignment for wrapped lines. */
fun lyricsTextAlign(): androidx.compose.ui.text.style.TextAlign = when (Settings.lyricsAlign) {
    "center" -> androidx.compose.ui.text.style.TextAlign.Center; else -> androidx.compose.ui.text.style.TextAlign.Start
}

/** Upright, the Lyrics page's tray (the lid's tools): Source · Timing · Romanize, the same actions as [LyricsTools]. */
@Composable
internal fun LyricsTray(t: Track) {
    val versions = inlineLyricsFor(t).orEmpty()
    val chosen = versions.getOrNull(Lyrics.choice[t.id] ?: 0) ?: versions.firstOrNull()
    val offset = Lyrics.offset(t.id)
    val has = versions.isNotEmpty()
    TrayItem(Icons.Lyrics, chosen?.source ?: "Source", has, enabled = has) { Sheet.show { SourceSheet(t, versions) } }
    TrayItem(Icons.Timing, if (offset == 0L) "Timing" else "%+.1f s".format(offset / 1000f), offset != 0L, enabled = has && chosen?.synced == true) { Sheet.show { TimingSheet(t, versions) } }
    TrayItem(Icons.Romanize, "Romanize", Settings.lyricsRoman) { Settings.lyricsRoman = !Settings.lyricsRoman }
}
