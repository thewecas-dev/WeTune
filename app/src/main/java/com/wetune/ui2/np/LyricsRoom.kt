package com.wetune.ui2.np

import android.os.SystemClock
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import com.wetune.Lyrics
import com.wetune.Playback
import com.wetune.Settings
import com.wetune.rememberPosition
import com.wetune.sources.Track
import com.wetune.ui.player.inlineLyricsFor
import com.wetune.ui.player.lyricText
import com.wetune.ui.player.romanize
import com.wetune.ui2.*
import com.wetune.ui2.kit.*
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** The song's lyric lines in the version the user picked; null while loading, empty with none. */
@Composable
internal fun lyricLinesOf(t: Track, reload: Int = 0): List<Lyrics.Line>? {
    val v = key(reload) { inlineLyricsFor(t) } ?: return null
    return (v.getOrNull(Lyrics.choice[t.id] ?: 0) ?: v.firstOrNull())?.lines.orEmpty()
}

/**
 * The lyrics room (NP board B): every line at one size; past lines dim, the sung line turns full white (word by
 * word when the lyrics are timed so), upcoming lines wait in tertiary. Colour and brightness change, never size. The
 * sung line rests at [anchor] (a third down the space between the bar and the controls); scrolling by hand pauses that for
 * 4 s, then it glides back. Tap a line to play from it. Lines scroll under the frosted bar.
 */
@Composable
internal fun LyricsRoom(t: Track, sung: List<Color>?, anchor: Dp, modifier: Modifier = Modifier) {
    var reload by remember { mutableIntStateOf(0) }
    val lines = lyricLinesOf(t, reload)
    Crossfade((lines == null) to lines.isNullOrEmpty(), modifier.fillMaxSize(), animationSpec = Motion2.fade(), label = "lyrics") { (loading, none) ->
        when {
            loading -> LyricsSkeleton(anchor)
            none -> Note(anchor) { NoLyrics(t) { Lyrics.clearCache(); reload++ } }
            else -> Lines(t, lines.orEmpty(), easeInk(sung), anchor)
        }
    }
}

/** The loading and empty states sit where the sung line would, so nothing jumps when words arrive. */
@Composable
private fun Note(anchor: Dp, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().padding(top = anchor, start = Space2.l, end = Space2.l)) { content() }
}

/** The calm empty state: the lyrics glyph, a title, a line; Try another source (the Source sheet) or Search lyrics again. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun NoLyrics(t: Track, onSearch: () -> Unit) {
    val c = T2.c
    val sheets = LocalSheets.current
    Column(verticalArrangement = Arrangement.spacedBy(Space2.xs)) {
        Icon2(Icons2.Lyrics, c.text2, Ctl.ICON)
        Spacer(Modifier.height(Space2.xs))
        BasicText("No lyrics for this song", style = Type2.title.copy(color = c.text))
        BasicText("None of the sources has words for it yet.", style = Type2.secondary.copy(color = c.text2))
        FlowRow(Modifier.padding(top = Space2.s).offset(x = -Space2.s), horizontalArrangement = Arrangement.spacedBy(Space2.xs)) {
            TextButton2("Try another source") { sheets?.show { SourceSheet(t) } }
            TextButton2("Search lyrics", color = c.text2, onClick = onSearch)
        }
    }
}

/**
 * While the lyrics are found (2026-12-11, the user): "Finding lyrics…" over skeleton lines where the words will sit
 * (left-aligned, the lyric line's height and spacing, varied widths), a soft sweep in the cover tint crossing them.
 * One draw-phase canvas; Reduce motion: the bars stand still. The room's Crossfade carries it into the words.
 */
@Composable
private fun LyricsSkeleton(anchor: Dp) {
    val c = T2.c
    val d = androidx.compose.ui.platform.LocalDensity.current
    val lineH = with(d) { NpLyric.lineHeight.toDp() }
    val capH = with(d) { Type2.secondary.lineHeight.toDp() } + Space2.s
    Column(Modifier.fillMaxSize().padding(top = (anchor - capH).coerceAtLeast(0.dp), start = Space2.l, end = Space2.l)) {
        BasicText("Finding lyrics…", Modifier.height(capH), style = Type2.secondary.copy(color = c.text2))
        val row = lineH + Space2.m * 2
        Spacer(Modifier.fillMaxWidth().height(row * SKELETON.size).sweepBars(SKELETON.map { listOf(0f to it) }, row, lineH))
    }
}

private val SKELETON = listOf(0.82f, 0.6f, 0.9f, 0.52f, 0.74f, 0.46f) // six bars, as varied as sung lines

@Composable
private fun Lines(t: Track, lines: List<Lyrics.Line>, sung: List<Color>?, anchor: Dp) {
    val c = T2.c
    val synced = LyricPick.synced(lines)
    val pos = rememberPosition()
    val current by remember(lines) { derivedStateOf { LyricPick.current(lines, pos.value, Lyrics.offset(t.id)) } }
    val sungNow by rememberUpdatedState(current)
    val state = rememberLazyListState(initialFirstVisibleItemIndex = current.coerceAtLeast(0))
    // a hand on the list: plain fields per scroll step (no recomposition), one state bump per let-go
    val hand = remember { Hand() }
    val nested = remember(hand) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: androidx.compose.ui.geometry.Offset, source: NestedScrollSource): androidx.compose.ui.geometry.Offset {
                if (source == NestedScrollSource.UserInput) hand.touch(Snapshot.withoutReadObservation { current })
                return androidx.compose.ui.geometry.Offset.Zero
            }
            override suspend fun onPreFling(available: Velocity): Velocity { hand.touch(current); hand.lets++; return Velocity.Zero }
        }
    }
    // Other lines › Blurred: all sharp from a touch till [LyricPick.HAND_MS] after it, however fast the song (the list may follow sooner)
    LaunchedEffect(hand) {
        snapshotFlow { hand.reading && !hand.down }.collectLatest { waits ->
            if (!waits) return@collectLatest
            while (true) { val left = hand.until - SystemClock.uptimeMillis(); if (left <= 0L) break; delay(left) } // [until] may move on meanwhile
            hand.reading = false
        }
    }
    val blurred = synced && blurOthers()
    val reading = blurred && hand.reading
    val soft = animateFloatAsState(if (reading) 0f else 1f, tween(if (reading) SHARP_MS else LINE_MS), label = "reading")
    val together by remember(lines, blurred) { derivedStateOf { if (blurred) LyricPick.together(lines, current, pos.value + LyricPick.LEAD_MS + Lyrics.offset(t.id)) else emptySet() } }
    // the sung line glides back to the anchor: 4 s after the hand lets go, or as soon as the next line starts
    LaunchedEffect(state, lines) {
        snapshotFlow { current to hand.lets }.collectLatest { (cur, _) ->
            if (cur < 0) return@collectLatest
            while (true) {
                snapshotFlow { state.isScrollInProgress || hand.down }.first { !it } // never fight a finger or a fling
                val wait = LyricPick.followWait(hand.until, SystemClock.uptimeMillis(), hand.line, cur)
                if (wait <= 0L) break
                delay(wait)
            }
            state.animateScrollToItem(cur)
        }
    }
    val roman = Settings.lyricsRoman
    val keep = Settings.romanKeep
    val blurs = com.wetune.ui.player.rememberBlurSteps()
    // romanized once per song, off the main thread (each row used to transliterate as it scrolled in)
    val romans by produceState<List<String?>?>(null, lines, roman, keep) {
        value = if (roman) withContext(Dispatchers.Default) { lines.map { romanize(it.text) } } else null
    }
    // Look › Lyrics: Size and Alignment
    val centred = NpLook.centred(Settings.lyricsAlign)
    val align = if (centred) androidx.compose.ui.text.style.TextAlign.Center else androidx.compose.ui.text.style.TextAlign.Start
    val style = NpLyric.copy(fontSize = NpLook.lyricSp(Settings.lyricsSize).sp, lineHeight = NpLook.lyricLineSp(Settings.lyricsSize).sp, textAlign = align)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize().nestedScroll(nested).then(if (!blurred) Modifier else Modifier.pointerInput(hand) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial) // only watched: the tap and the scroll stay theirs
                    hand.down = true; hand.touch(sungNow)
                    try { while (awaitPointerEvent(PointerEventPass.Initial).changes.any { it.pressed }) Unit } finally { hand.down = false; hand.touch(sungNow); hand.lets++ }
                }
            }), state,
            // the first line can sit at the anchor and the last can rise to it
            contentPadding = PaddingValues(top = anchor, bottom = (maxHeight - anchor).coerceAtLeast(Space2.row)),
        ) {
            itemsIndexed(lines, key = { i, _ -> i }) { i, line ->
                val look = if (i in together) LyricPick.Look.Now else LyricPick.look(i, current, synced)
                // the line change (Look › Animation): Focus eases each line to its distance from the sung one, and that distance
                // sets a gentle scale and blur (drawn only: no layout shift); Wipe and Word bloom keep the lines still and
                // differ in how the sung line itself lights (the old UI's LyricLine, ported: soft sweep / words lifting)
                val dist by animateFloatAsState(if (synced && current >= 0 && i !in together) kotlin.math.abs(i - current).toFloat() else 0f, tween(LINE_MS), label = "dist")
                val source = remember { MutableInteractionSource() }
                Column(
                    Modifier.fillMaxWidth()
                        // its own layer: the word fill redraws only the sung line, a scroll only moves layers
                        .graphicsLayer().lyricLayer(centred, blurs, if (blurred) softLine(lines, i, current, together) { soft.value } else null) { dist }
                        .tap(source, "Play from this line", synced, onClick = if (synced) ({ Playback.seek(LyricPick.seekMs(line, Lyrics.offset(t.id))) }) else null)
                        .padding(horizontal = Space2.l, vertical = Space2.m),
                ) {
                    SungText(line, lines.getOrNull(i + 1)?.ms ?: (line.ms + 4000L), look, style, sung, pos, t.id, Modifier.fillMaxWidth(), playing = Playback.playing)
                    val r = if (!roman) null else romans?.getOrNull(i) ?: if (romans == null) remember(line.text, keep) { romanize(line.text) } else null
                    if (r != null) BasicText(r, Modifier.fillMaxWidth().padding(top = Space2.xs), style = Type2.secondary.copy(color = c.text3, textAlign = align), maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

private const val SHARP_MS = 100 // Blurred: a touch clears them at once

/** Where the hand left the lyrics: until when they stay put, the line sung then, and a count of let-gos. */
private class Hand {
    var until = 0L
    var line = -1
    var lets by mutableIntStateOf(0)
    var down by mutableStateOf(false)
    var reading by mutableStateOf(false) // since the touch, till its time is up
    fun touch(sung: Int) { reading = true; until = SystemClock.uptimeMillis() + LyricPick.HAND_MS; line = sung }
}

/** The lyric line in Now Playing: the kit's one lyric style ([LyricStyle], 25 sp bold). */
internal val NpLyric = LyricStyle

/** Resting Now Playing's current lyric line: well under the 22 sp bold title (the user: they looked the same), medium, in the cover colour. */
internal val NpLine = Type2.row.copy(fontSize = 17.sp, lineHeight = 23.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium)

/** The lyrics tools (labelled capsules, board 2a): Source (its name; a sheet of the versions), Offset (its value; opens the stepper), Romanize. */
@Composable
internal fun lyricsTools(t: Track, stepperOpen: Boolean, onStepper: () -> Unit): List<Tool> {
    val sheets = LocalSheets.current
    val offset = Lyrics.offset(t.id)
    return listOf(
        Tool(Icons2.Sources, inlineLyricsFor(t)?.let { v -> (v.getOrNull(Lyrics.choice[t.id] ?: 0) ?: v.firstOrNull())?.source } ?: "Source", false) { sheets?.show { SourceSheet(t) } },
        Tool(Icons2.Timing, if (offset == 0L) "Offset" else LyricPick.offsetLabel(offset), offset != 0L, open = stepperOpen, onClick = onStepper),
        Tool(Icons2.Romanize, "Romanize", Settings.lyricsRoman) { Settings.lyricsRoman = !Settings.lyricsRoman },
    )
}

/** The offset stepper row inside the tray: − value +, 0.1 s a step; the sung line follows each tap. Saved per song. */
@Composable
internal fun OffsetStepper(t: Track) {
    val c = T2.c
    val offset = Lyrics.offset(t.id)
    Row(Modifier.fillMaxWidth().height(Space2.touch), verticalAlignment = Alignment.CenterVertically) {
        StepButton("−", "A tenth of a second later") { Lyrics.setOffset(t.id, LyricPick.stepOffset(offset, -1)) }
        BasicText(LyricPick.offsetLabel(offset), Modifier.weight(1f), style = Type2.row.copy(color = c.text, fontFeatureSettings = "tnum", textAlign = androidx.compose.ui.text.style.TextAlign.Center))
        StepButton("+", "A tenth of a second earlier") { Lyrics.setOffset(t.id, LyricPick.stepOffset(offset, 1)) }
    }
}

@Composable
private fun StepButton(glyph: String, label: String, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val s = pressScale(pressedOf(source, null))
    Box(
        Modifier.size(Space2.touch).graphicsLayer { scaleX = s; scaleY = s }.tap(source, label, true, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { BasicText(glyph, style = Type2.title.copy(color = T2.c.text)) }
}

/** The lyrics source: every version found, the picked one checked. */
@Composable
private fun SheetScope.SourceSheet(t: Track) {
    tintFrom(t.art)
    val versions = inlineLyricsFor(t).orEmpty()
    val pick = Lyrics.choice[t.id] ?: 0
    SheetTitle("Lyrics source", Icons2.Sources)
    if (versions.isEmpty()) BasicText("No lyrics found for this song.", Modifier.padding(start = SheetDims.INSET, end = SheetDims.INSET, top = SheetDims.GAP), style = Type2.secondary.copy(color = T2.c.text2))
    if (versions.isNotEmpty()) SheetRows { SheetGroup { versions.forEachIndexed { i, v ->
        val kind = when { v.words -> "word by word"; v.synced -> "synced"; else -> "plain" }
        MenuRow2(Icons2.Check.takeIf { i == pick }, v.source, kind) { Lyrics.choice[t.id] = i; close() }
    } } }
}
