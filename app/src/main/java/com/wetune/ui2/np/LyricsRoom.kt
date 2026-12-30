package com.wetune.ui2.np

import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.updateTransition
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import com.wetune.Gemini
import com.wetune.GeminiKey
import com.wetune.Lyrics
import com.wetune.Playback
import com.wetune.Settings
import com.wetune.Translate
import com.wetune.rememberPosition
import com.wetune.sources.Track
import com.wetune.translationOf
import com.wetune.ui.player.inlineLyricsFor
import com.wetune.ui.player.japaneseSong
import com.wetune.ui.player.romanLine
import com.wetune.ui2.*
import com.wetune.ui2.kit.*
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** The song's lyric lines in the version the user picked; null while loading, empty with none. */
@Composable
internal fun lyricLinesOf(t: Track, reload: Int = 0): List<Lyrics.Line>? {
    val v = key(reload) { inlineLyricsFor(t) } ?: return null
    return (v.getOrNull(Lyrics.choice[t.id] ?: 0) ?: v.firstOrNull())?.lines.orEmpty()
}

/**
 * The lyrics room (NP board B): every line at one size; past lines dim, the sung line turns full white (word by
 * word when the lyrics are timed so), upcoming lines wait in tertiary, the ones right beside the sung one halfway. Colour and brightness change, never size. The
 * sung line rests at [anchor] (a third of the way down the page; with the cover ([covered]), its middle halfway between that and the open bar), given
 * half the line's height, or null for lines that start at the top, right under the tools (not timed). Loading, the words and "No lyrics" fade one into the next, each
 * song's its own, and the words' ground never knows; scrolling by hand pauses that for
 * 4 s, then it glides back. Tap a line to play from it. [anchor] is read as it lays out, so the lines glide as the cover comes and goes.
 */
@OptIn(androidx.compose.animation.ExperimentalAnimationApi::class)
@Composable
internal fun LyricsRoom(t: Track, sung: List<Color>?, anchor: ((() -> Dp)?) -> Dp, covered: Boolean, modifier: Modifier = Modifier, turned: Boolean = true) {
    var reload by remember { mutableIntStateOf(0) }
    val lines = lyricLinesOf(t, reload)
    // the cover holds the old song a moment till its own picture is ready ([CoverStack.HOLD_MS] at most): the words change with it, not before ([turned])
    val held = remember { arrayOf(Words(t, lines)) }
    if (turned) held[0] = Words(t, lines)
    // each state carries its own song and lines: what fades out stays as it was, not emptied at once
    updateTransition(held[0], label = "lyrics").Crossfade(modifier.fillMaxSize(), Motion2.fade(), contentKey = { Triple(it.t.id, it.lines == null, it.lines?.isEmpty()) }) { (t, lines) ->
        when {
            lines == null -> LyricsSkeleton(anchor, covered)
            lines.isEmpty() -> Note(anchor, covered) { NoLyrics(t, covered) { Lyrics.clearCache(); reload++ } }
            else -> Lines(t, lines, easeInk(sung), anchor)
        }
    }
}

private data class Words(val t: Track, val lines: List<Lyrics.Line>?)

/** The loading and empty states sit where the sung line would, so nothing jumps when words arrive; [covered]: in the middle under the cover. [up]: how much of it stands over that place without the cover. */
@Composable
private fun Note(anchor: ((() -> Dp)?) -> Dp, covered: Boolean, up: Dp = 0.dp, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().layout { m, cs ->
        val p = m.measure(cs.copy(minHeight = 0))
        layout(cs.maxWidth, cs.maxHeight) { p.place(0, (if (covered) anchor { (p.height / 2f).toDp() } else (anchor { 0.dp } - up).coerceAtLeast(0.dp)).roundToPx()) }
    }.padding(horizontal = Space2.l), if (covered) Alignment.TopCenter else Alignment.TopStart) { content() }
}

/** The calm empty state: the lyrics glyph, a title, a line; Try another source (the Source sheet) or Search lyrics again. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun NoLyrics(t: Track, centred: Boolean, onSearch: () -> Unit) {
    val c = T2.c
    val sheets = LocalSheets.current
    Column(verticalArrangement = Arrangement.spacedBy(Space2.xs), horizontalAlignment = if (centred) Alignment.CenterHorizontally else Alignment.Start) {
        Icon2(Icons2.Lyrics, c.text2, Ctl.ICON)
        Spacer(Modifier.height(Space2.xs))
        BasicText("No lyrics for this song", style = Type2.title.copy(color = c.text))
        BasicText("None of the sources has words for it yet.", style = Type2.secondary.copy(color = subInk()))
        FlowRow(Modifier.padding(top = Space2.s).offset(x = if (centred) 0.dp else -Space2.s), horizontalArrangement = Arrangement.spacedBy(Space2.xs)) {
            TextButton2("Try another source") { sheets?.show { SourceSheet(t) } }
            TextButton2("Search lyrics", color = c.text2, onClick = onSearch)
        }
    }
}

/**
 * While the lyrics are found (2026-12-11, the user): "Finding lyrics…" over skeleton lines where the words will sit
 * (left-aligned, the lyric line's height and spacing, varied widths), a soft sweep in the cover tint crossing them.
 * It shows only once the search takes a moment ([LyricSlot.FINDING_MS]): a quick one never blinks it (2026-12-28, the user). One draw-phase canvas; Reduce motion: the bars stand still. The room's Crossfade carries it into the words.
 */
@Composable
private fun LyricsSkeleton(anchor: ((() -> Dp)?) -> Dp, covered: Boolean) {
    val c = T2.c
    var long by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(LyricSlot.FINDING_MS); long = true }
    val seen by animateFloatAsState(if (long) 1f else 0f, Motion2.fade(), label = "finding")
    if (seen == 0f) return
    val d = androidx.compose.ui.platform.LocalDensity.current
    val lineH = with(d) { NpLyric.lineHeight.toDp() }
    val capH = with(d) { Type2.secondary.lineHeight.toDp() } + Space2.s
    Note(anchor, covered, up = capH) { Column(Modifier.graphicsLayer { alpha = seen }) {
        BasicText("Finding lyrics…", Modifier.height(capH), style = Type2.secondary.copy(color = c.text2))
        val row = lineH + Space2.m * 2
        Spacer(Modifier.fillMaxWidth().height(row * SKELETON.size).sweepBars(SKELETON.map { listOf(0f to it) }, row, lineH))
    } }
}

private val SKELETON = listOf(0.82f, 0.6f, 0.9f, 0.52f, 0.74f, 0.46f) // six bars, as varied as sung lines

@Composable
private fun Lines(t: Track, lines: List<Lyrics.Line>, sung: List<Color>?, anchor: ((() -> Dp)?) -> Dp) {
    val c = T2.c
    val d = androidx.compose.ui.platform.LocalDensity.current
    val synced = LyricPick.synced(lines)
    // a song on its way out keeps its last place while it fades
    val clock = rememberPosition()
    val pos = remember(t.id) { var last = clock.value; derivedStateOf { if (Playback.current?.id == t.id) last = clock.value; last } }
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
    // the room's frost follows the lines while they move: a new line eases every line's size, blur and ink ([LINE_MS])
    val stir = LocalRoomStir.current
    LaunchedEffect(current) { stir() }
    val tr = translationOf(lines)
    val roman = Settings.lyricsRoman
    val soon = remember(lines) { Soon() }.also { it.see(tr) }
    // half the sung line's height, its original and English rows too, so its middle rests there ([RoomGeo.coverRest]): taken as its turn comes, and it glides from the last one's.
    // Rows that come or go under the line being sung leave it where it is, till the next one
    val half = remember(lines) { Animatable(0f) }
    suspend fun middle(i: Int) {
        val size = snapshotFlow { state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == i }?.size }.filterNotNull()
        if (half.value == 0f || soon.born) size.takeWhile { half.value == 0f || soon.born }.collect { half.snapTo(it / 2f) }
        else half.animateTo(size.first() / 2f)
    }
    // the sung line to its rest, said anew each frame: rows open and close over it meanwhile, and a list's own scroll aims only once, then jumps to where it should have been
    val gliding = remember { booleanArrayOf(false) }
    suspend fun rest(i: Int) {
        val from = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == i }?.offset ?: return state.animateScrollToItem(i)
        var taken = false // by a hand
        gliding[0] = true
        try { animate(from.toFloat(), 0f, animationSpec = spring(visibilityThreshold = 0.5f)) { y, _ -> if (state.isScrollInProgress) taken = true; if (!taken) state.requestScrollToItem(i, -y.roundToInt()) } }
        finally { gliding[0] = false }
    }
    // the sung line glides back to the anchor: 4 s after the hand lets go, or as soon as the next line starts
    LaunchedEffect(state, lines) {
        snapshotFlow { current to hand.lets }.collectLatest { (cur, _) ->
            if (cur < 0) return@collectLatest middle(0)
            while (true) {
                snapshotFlow { state.isScrollInProgress || hand.down }.first { !it } // never fight a finger or a fling
                val wait = LyricPick.followWait(hand.until, SystemClock.uptimeMillis(), hand.line, cur)
                if (wait <= 0L) break
                delay(wait)
            }
            coroutineScope {
                launch { middle(cur) }
                stir()
                rest(cur)
                stir() // and its last frames
            }
        }
    }
    // rows under the lines come and go (Romanize, Translate, what's known at the next line): the sung line, or what's being read, stays exactly where it is while the others glide round it
    val still = remember(lines) { booleanArrayOf(false) }
    LaunchedEffect(lines, tr, roman, current) {
        if (!still[0]) { still[0] = true; return@LaunchedEffect } // as they came up
        stir()
        val until = SystemClock.uptimeMillis() + GROW_MS * 3 / 2
        var at: Pair<Int, Int>? = null
        while (SystemClock.uptimeMillis() < until) withFrameNanos {
            if (gliding[0] || state.isScrollInProgress) { at = null; return@withFrameNanos } // [rest] and a hand have it
            val (i, y) = at ?: LyricHold.at(state.layoutInfo.visibleItemsInfo.map { it.index to it.offset }, sungNow)?.also { at = it } ?: return@withFrameNanos
            if (y != 0) state.requestScrollToItem(i, -y) // at its rest the list holds it by itself
        }
        stir()
    }
    val keep = Settings.romanKeep
    val blurs = com.wetune.ui.player.rememberBlurSteps()
    // romanized once per song, off the main thread (each row used to transliterate as it scrolled in)
    val japanese = remember(lines) { japaneseSong(lines) }
    var romans by remember(lines, roman, keep) { mutableStateOf<List<Lyrics.Line?>?>(null) }
    LaunchedEffect(lines, roman, keep) { if (roman) romans = withContext(Dispatchers.Default) { lines.map { romanLine(it, japanese) } } }
    val ink = lyricInk(sung)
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
            contentPadding = remember(anchor, maxHeight, synced, half) { val h = { with(d) { half.value.toDp() } }; AnchorPadding({ anchor(h.takeIf { synced }) }, { maxHeight - anchor(h) }) },
        ) {
            itemsIndexed(lines, key = { i, _ -> i }) { i, line ->
                val step = if (synced) remember(lines, i, current, together) { LyricPick.step(lines, i, current, together) } else 0
                val look = if (i in together) LyricPick.Look.Now else if (step == 1 || step == -1) LyricPick.Look.Near else LyricPick.look(i, current, synced)
                // the line change (Look › Animation): Focus eases each line to its distance from the sung one, and that distance
                // sets a gentle scale and blur (drawn only: no layout shift); Wipe and Word bloom keep the lines still and
                // differ in how the sung line itself lights (the old UI's LyricLine, ported: soft sweep / words lifting)
                val dist by animateFloatAsState(if (current >= 0) kotlin.math.abs(step).toFloat() else 0f, tween(LINE_MS), label = "dist")
                val source = remember { MutableInteractionSource() }
                Column(
                    Modifier.fillMaxWidth()
                        // its own layer: the word fill redraws only the sung line, a scroll only moves layers
                        .graphicsLayer().lyricLayer(centred, blurs, if (blurred) softLine(lines, i, current, together, step) { soft.value } else null) { dist }
                        .tap(source, "Play from this line", synced, onClick = if (synced) ({ if (Playback.current?.id == t.id) Playback.seek(LyricPick.seekMs(line, Lyrics.offset(t.id))) }) else null)
                        .padding(horizontal = Space2.l, vertical = Space2.m),
                ) {
                    val r = if (!roman) null else romans.let { if (it != null) it[i] else remember(line, keep) { romanLine(line, japanese) } }
                    // Romanize: one fades into the other in the same place, whose height follows with the rows under it
                    AnimatedContent(
                        r ?: line, Modifier.fillMaxWidth(), contentKey = { it.text }, label = "script",
                        transitionSpec = { fadeIn(tween(GROW_MS)) togetherWith fadeOut(tween(GROW_MS)) using SizeTransform(clip = false) { _, _ -> tween(GROW_MS) } },
                    ) { SungText(it, lines.getOrNull(i + 1)?.ms ?: (line.ms + 4000L), look, style, sung, pos, t.id, Modifier.fillMaxWidth(), ink = ink, playing = Playback.playing, unsung = leastUnsung()) }
                    val under = englishBrush(look, sung, ink)
                    val faint = englishBrush(look, sung, ink, least = true) // the least of the three (2026-12-28, the user)
                    UnderLine(line.text.takeIf { r != null }) { BasicText(it, Modifier.fillMaxWidth(), style = Type2.secondary.copy(brush = faint, textAlign = align), maxLines = 3, overflow = TextOverflow.Ellipsis) }
                    val awaits = !LyricPick.wordless(line.text) && (tr == Translate.State.Loading || (tr as? Translate.State.Done)?.awaits(i) == true)
                    // its place is kept from the start, and once kept it stays, needed or not, till the lines move anyway: at the next one sung
                    val kept = remember(current, tr.asks(), soon.n) { booleanArrayOf(false) }.also { if (awaits) it[0] = true }[0]
                    key(soon.fresh) { UnderLine(
                        (tr as? Translate.State.Done)?.lines?.getOrNull(i), line.text.takeIf { kept }, Type2.row.copy(textAlign = align),
                        bar = if (awaits) ({ EnglishBar(LyricHold.bar(line.text), centred) }) else null,
                    ) { BasicText(it, Modifier.fillMaxWidth(), style = Type2.row.copy(brush = under, textAlign = align)) } }
                }
            }
            if (tr is Translate.State.Done) item("credit") {
                BasicText("Translated by Gemini. It can get lines wrong.", Modifier.fillMaxWidth().padding(horizontal = Space2.l, vertical = Space2.m), style = Type2.secondary.copy(color = c.text3, textAlign = align))
            }
        }
    }
}

/** The list's own room over and under its lines, read as it lays out ([anchor] moves with the cover). */
private class AnchorPadding(val top: () -> Dp, val bottom: () -> Dp) : PaddingValues {
    override fun calculateTopPadding() = top()
    override fun calculateBottomPadding() = bottom().coerceAtLeast(Space2.row)
    override fun calculateLeftPadding(layoutDirection: androidx.compose.ui.unit.LayoutDirection) = 0.dp
    override fun calculateRightPadding(layoutDirection: androidx.compose.ui.unit.LayoutDirection) = 0.dp
}

/** Whether a line may have its English under it now: Translate is on, and there's no saying yet that the song needs none. */
private fun Translate.State?.asks() = this == Translate.State.Loading || this is Translate.State.Done

/** What's known of the English within [SOON_MS] of the words coming up, or of Translate switched on, was there all along: it's only being read from its file. */
internal class Soon(private val now: () -> Long = SystemClock::uptimeMillis) {
    private var until = now() + SOON_MS
    private var tr: Translate.State? = null
    private var first = true
    /** The words have just come up. */
    val born get() = first && now() < until
    /** Up with each such answer: no place is kept for what it says isn't needed. */
    var n = 0; private set
    /** And with one for words that have just come up: their rows start afresh, there from the start. */
    var fresh = 0; private set
    fun see(next: Translate.State?) {
        if (next === tr) return
        if (born) fresh++ else first = false
        if (now() < until) n++
        if (!first && next.asks() != tr.asks()) until = now() + SOON_MS
        tr = next
    }
}

/**
 * A row under a line that comes and goes: its place opens and closes over [GROW_MS], every line's as one, and the words only fade. One that's there as the line is laid out just is.
 * [kept]: the place these words would take in [style] is kept for it, [bar] in it while it's awaited.
 */
@Composable
private fun ColumnScope.UnderLine(text: String?, kept: String? = null, style: androidx.compose.ui.text.TextStyle = Type2.row, bar: (@Composable () -> Unit)? = null, row: @Composable (String) -> Unit) {
    val open = text != null || kept != null
    val last = remember { arrayOf(text, kept) } // what it was, while it closes
    if (open) { last[0] = text; last[1] = kept }
    val (words, room) = last.toList()
    AnimatedVisibility(open, enter = expandVertically(tween(GROW_MS), Alignment.Top) + fadeIn(tween(GROW_MS)), exit = shrinkVertically(tween(GROW_MS), Alignment.Top) + fadeOut(tween(GROW_MS / 2))) {
        Box(Modifier.padding(top = Space2.xs).animateContentSize(tween(GROW_MS))) {
            if (room != null) BasicText(room, Modifier.fillMaxWidth().clearAndSetSemantics {}.drawWithContent {}, style = style)
            Crossfade(words ?: "".takeIf { bar != null }, animationSpec = Motion2.fade(), label = "under") { if (it == "") bar?.invoke() else if (it != null) row(it) }
        }
    }
}

/** Where a line's English will be, exactly one row of it tall, [w] of the width long. */
@Composable
private fun EnglishBar(w: Float, centred: Boolean) {
    val h = with(androidx.compose.ui.platform.LocalDensity.current) { Type2.row.lineHeight.toDp() }
    Spacer(Modifier.fillMaxWidth().height(h).sweepBars(listOf(listOf((if (centred) (1f - w) / 2 else 0f) to w)), h, h * 0.75f))
}

private const val SHARP_MS = 100 // Blurred: a touch clears them at once
private const val GROW_MS = LINE_MS // rows under the lines open and close
private const val SOON_MS = 120L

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

/** Resting Now Playing's current lyric line: well under the 22 sp bold title (the user: they looked the same), medium, in the cover colour, italic as a film's subtitles are for a song (2026-12-27, the user). */
internal val NpLine = Type2.row.copy(fontSize = 17.sp, lineHeight = 23.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)

/** Now Playing's artist line, under the title. */
internal val NpArtist = Type2.secondary

/** The lyrics tools (labelled capsules, board 2a): Source (its name; a sheet of the versions), Offset (its value; opens the stepper), Romanize, Translate. */
@Composable
internal fun lyricsTools(t: Track, stepperOpen: Boolean, onStepper: () -> Unit): List<Tool> {
    val sheets = LocalSheets.current
    val offset = Lyrics.offset(t.id)
    val lines = lyricLinesOf(t).orEmpty()
    val tr = translationOf(lines)
    // unlit where it did nothing for this song (failed, already English): a tap tries again
    val english = Translate.on && tr !is Translate.State.Failed && tr != Translate.State.English
    return listOf(
        Tool(Icons2.Sources, inlineLyricsFor(t)?.let { v -> (v.getOrNull(Lyrics.choice[t.id] ?: 0) ?: v.firstOrNull())?.source } ?: "Source", false) { sheets?.show { SourceSheet(t) } },
        Tool(Icons2.Timing, if (offset == 0L) "Offset" else LyricPick.offsetLabel(offset), offset != 0L, open = stepperOpen, onClick = onStepper),
        Tool(Icons2.Romanize, "Romanize", Settings.lyricsRoman) { Settings.lyricsRoman = !Settings.lyricsRoman },
        Tool(Icons2.Translate, "Translate", english) {
            val why = (tr as? Translate.State.Failed)?.why
            when {
                !GeminiKey.saved || why == Gemini.Problem.Key || why == Gemini.Problem.Access -> sheets?.show { tintFrom(t.art); TranslateSheet(lines) }
                english -> Settings.lyricsTranslate = false
                else -> { Settings.lyricsTranslate = true; Translate.start(lines, tapped = true) }
            }
        },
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
        MenuRow2(Icons2.Check.takeIf { i == pick }, v.source, kind) { Lyrics.choose(t, i, versions); close() }
    } } }
}
