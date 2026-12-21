package com.wetune.ui2.np

import android.os.SystemClock
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.wetune.Lyrics
import com.wetune.Playback
import com.wetune.Settings
import com.wetune.rememberPosition
import com.wetune.sources.Track
import com.wetune.ui.player.BlurSteps
import com.wetune.ui.player.LyricLine
import com.wetune.ui.player.focusBlur
import com.wetune.ui.player.focusScale
import com.wetune.ui.player.lyricText
import com.wetune.ui.player.rememberBlurSteps
import com.wetune.ui2.*
import com.wetune.ui2.kit.*
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/*
 * The lyrics' motion (Settings › Lyrics: Animation, Light up word by word), once for every place that shows sung lines: the
 * Lyrics page, Now Playing's one line and the lyric moments (2026-12-17, the user). [SungText] lights a line, [lyricLayer] gives it
 * Focus's size and blur by its distance, [LyricRoll] moves from line to line.
 */

internal const val LINE_MS = 400
internal val BLOOM_LIFT = 3.dp // Word bloom: each word rises this much as it is sung
private const val PAST = 0.32f // ref 27: sung lines step back, upcoming ones wait a little brighter
private const val WAITING = 0.5f

/** [line]'s words in the chosen motion, easing as [look] changes; [text] in place of its own (romanized: no word timing then). [nextMs]: when the next line starts. A music break ([LyricPick.NOTE]) is a note in their place, [note] times the letters' size, a soft light crossing it while [playing]. */
@Composable
internal fun SungText(
    line: Lyrics.Line, nextMs: Long, look: LyricPick.Look, style: TextStyle, sung: List<Color>?, pos: State<Long>, id: String,
    modifier: Modifier = Modifier, text: String? = null, ink: Color = T2.c.text, lift: Dp = BLOOM_LIFT, maxLines: Int = Int.MAX_VALUE, playing: Boolean = true, note: Float = 1.25f,
) {
    if (line.text.trim() == LyricPick.NOTE) return BreakNote(look, style, sung?.firstOrNull() ?: ink, ink, playing, note, modifier)
    val near = animateFloatAsState(if (look == LyricPick.Look.Now) 1f else 0f, tween(LINE_MS), label = "near")
    val on by animateColorAsState(
        when (look) { LyricPick.Look.Past -> ink.copy(alpha = PAST); LyricPick.Look.Upcoming -> ink.copy(alpha = WAITING); else -> ink },
        tween(LINE_MS), label = "ink",
    )
    val ws = if (text == null) NpLook.words(line, Settings.lyricsWords, look != LyricPick.Look.Plain) else null
    val words = text ?: remember(line, ws) { ws?.joinToString("") { it.text } ?: line.text }
    LyricLine(words, ws, style, sung, NpLook.motion(Settings.lyricsAnim).key, { near.value }, pos, id, line.ms, nextMs, modifier, lift = lift, maxLines = maxLines, on = on)
}

/** A line's place taken by a note, [em] times the letters' size: its height, side and colour; on the middle of the small letters. */
@Composable
private fun BreakNote(look: LyricPick.Look, style: TextStyle, sung: Color, ink: Color, playing: Boolean, em: Float, modifier: Modifier) {
    val now = look == LyricPick.Look.Now
    val low by animateFloatAsState(if (now) NOTE_INK else 1f, tween(LINE_MS), label = "low")
    val tint by animateColorAsState(if (now) sung else ink.copy(alpha = if (look == LyricPick.Look.Past) PAST else WAITING), tween(LINE_MS), label = "note")
    val (h, size) = with(LocalDensity.current) { style.lineHeight.toDp() to style.fontSize.toDp() * em }
    val centre = style.textAlign == TextAlign.Center
    Box(modifier.height(h).semantics { contentDescription = "Music" }, contentAlignment = if (centre) Alignment.Center else Alignment.CenterStart) {
        // the glyph's own air would set it in from the words' edge
        Icon2(Icons2.Note, tint, size, Modifier.offset(x = if (centre) 0.dp else -size / 10, y = size / em * X_HEIGHT).sweepInk({ low }, if (now) com.wetune.ui2.moments.rememberSweep(reducedMotion() || !playing) else null))
    }
}

private const val NOTE_INK = 0.6f // the light brings it to full
private const val X_HEIGHT = 0.08f // em, the small letters' middle under the line's (Geist)

/** Focus: a line's size and blur [dist] lines from the sung one, read in its layer only; the other motions leave it alone. [soft] ([softLine]): the blur instead, in every motion. */
@Composable
internal fun Modifier.lyricLayer(centred: Boolean, blurs: BlurSteps?, soft: (() -> Float)? = null, dist: () -> Float): Modifier {
    val scales = NpLook.motion(Settings.lyricsAnim).scales
    if (!scales && soft == null) return this
    return graphicsLayer {
        if (scales) {
            val s = focusScale(dist())
            scaleX = s; scaleY = s
            transformOrigin = TransformOrigin(if (centred) 0.5f else 0f, 0.5f) // lines scale from where they're aligned
        }
        val r = soft?.invoke() ?: focusBlur(dist())
        renderEffect = blurs?.at(r)
        if (soft != null && blurs == null) alpha = LyricPick.blurFade(r)
    }
}

/** Settings › Lyrics › Other lines › Blurred. */
internal fun blurOthers(): Boolean = Settings.lyricsOthers == "blur"

/** [blurOthers]: line [i]'s blur ([LyricPick.blur]), easing with the line change; [together]: the lines sung now; [on]: 0 … 1, how much of it shows. Reduce motion's zero animator scale makes it a switch. */
@Composable
internal fun softLine(lines: List<Lyrics.Line>, i: Int, current: Int, together: Set<Int>, on: () -> Float = { 1f }): () -> Float {
    val d = animateFloatAsState(if (i in together) 0f else (i - current).toFloat(), tween(LINE_MS), label = "soft")
    val afterBreak = remember(lines, i) { i == 0 || LyricPick.wordless(lines[i - 1].text) }
    return { LyricPick.blur(d.value, afterBreak, on()) }
}

/**
 * Where a few lines stand: [at], in lines (2.5: between the third and fourth), gliding to the sung one. A jump of more than
 * [FAR] lines (a seek, a loop) and Reduce motion fade through [veil] instead.
 */
internal class LyricRoll(start: Int) {
    val at = Animatable(start.toFloat())
    val veil = Animatable(1f)

    suspend fun to(i: Int, reduced: Boolean) {
        if (at.value == i.toFloat() && veil.value == 1f) return
        if (at.value != i.toFloat() && (reduced || abs(at.value - i) > FAR)) {
            veil.animateTo(0f, tween(VEIL_MS))
            at.snapTo(i.toFloat())
            veil.animateTo(1f, tween(VEIL_MS))
        } else coroutineScope {
            launch { veil.animateTo(1f, tween(VEIL_MS)) }
            at.animateTo(i.toFloat(), tween(LINE_MS))
        }
    }

    private companion object { const val FAR = 2f; const val VEIL_MS = 120 }
}

/** What the slot shows. */
private class SlotShow(val id: String, val finding: Boolean, val lines: List<Lyrics.Line>, val durMs: Long)

/**
 * Now Playing's lyric line (np_show_line), resting and over the full-screen Canvas: the sung line in the Lyrics page's motion,
 * always one line tall (2026-12-17, the user), so loading, a short line and a long one sit the same; a line too long for the width
 * slides along as it's sung ([LyricSlot.slide]). Give it a touch target's height and the width of the gutters too: the row is its middle. As on that page: a drag browses, a tap on a browsed line plays from it,
 * and it goes back to the sung one [LyricPick.HAND_MS] after the hand lets go ([LyricPick.browseWait]). Any other tap does nothing.
 * While only music plays: a note ([LyricPick.said]). While the lyrics are looked up: "Finding lyrics…", once that takes [LyricSlot.FINDING_MS].
 * [lines]: the song's, null while they're looked up.
 */
@Composable
internal fun InlineLyric(t: Track, lines: List<Lyrics.Line>?, sung: List<Color>?, modifier: Modifier = Modifier, centre: Boolean = false) {
    var slow by remember(t.id) { mutableStateOf(false) }
    LaunchedEffect(t.id, lines == null) { if (lines == null) { delay(LyricSlot.FINDING_MS); slow = true } }
    val finding = lines == null && slow
    val show = remember(t.id, finding, lines) { SlotShow(t.id, finding, lines.orEmpty().takeIf(LyricPick::synced).orEmpty(), t.durationMs) }
    val ink = easeInk(sung)
    Crossfade(show, modifier.fillMaxSize(), animationSpec = Motion2.fade(), label = "lyric") { s ->
        when {
            s.finding -> Finding(centre)
            s.lines.isNotEmpty() -> RollingLine(s.id, s.lines, s.durMs, s.id == t.id, ink, centre)
        }
    }
}

/** The finding state: one row, where the sung line will be, a soft light crossing its letters (still with Reduce motion). */
@Composable
private fun Finding(centre: Boolean) = Box(Modifier.fillMaxSize().padding(horizontal = Space2.gutter), contentAlignment = if (centre) Alignment.Center else Alignment.CenterStart) {
    val sweep = com.wetune.ui2.moments.rememberSweep(reducedMotion())
    BasicText(
        "Finding lyrics…",
        Modifier.sweepInk({ if (sweep == null) STILL else WAITING }, sweep),
        style = Type2.secondary.copy(color = T2.c.text), maxLines = 1, // smaller than the words to come, as the note (2026-12-17, the user)
    )
}

/** What's drawn at [low] of its strength, and a soft light crossing it at full, at [sweep] (null: none). */
private fun Modifier.sweepInk(low: () -> Float, sweep: State<Float>?): Modifier = if (sweep == null) graphicsLayer { alpha = low() } else graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
    drawContent()
    val band = size.width * SWEEP
    val x = -band + (size.width + band) * sweep.value
    val dim = Color.Black.copy(alpha = low())
    drawRect(Brush.horizontalGradient(listOf(dim, Color.Black, dim), startX = x, endX = x + band), blendMode = BlendMode.DstIn) // a mask: only the letters
}

private const val STILL = 0.7f // Reduce motion: the second ink
private const val INLINE_NOTE = 0.9f // em, in the one line (2026-12-17, the user: 1.25 was too big there)
private const val SWEEP = 0.5f // the light's width, of the words'

/** A line wider than its slot: at [slide] (0 its start … 1 its end) along the part that doesn't fit; a narrower one just fills the slot. */
private fun Modifier.slideLong(slide: () -> Float) = layout { m, cs ->
    val p = m.measure(cs.copy(minWidth = cs.maxWidth, maxWidth = Constraints.Infinity))
    layout(cs.maxWidth, p.height) { p.placeWithLayer(0, 0) { translationX = -(p.width - cs.maxWidth) * slide() } }
}

/** A too long line's ends run out softly over [GUTTER]s at the slot's sides, never cut. */
private fun Modifier.softSides() = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
    drawContent()
    val g = Space2.gutter.toPx()
    val x = g / size.width
    drawRect(Brush.horizontalGradient(0f to Color.Transparent, x to Color.Black, 1f - x to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
}

/** Skeleton lyrics: [rows] of bars (start and width, in this width), each row [row] tall, its bars as tall as [line]'s letters, a soft sweep in the cover tint crossing them. */
@Composable
internal fun Modifier.sweepBars(rows: List<List<Pair<Float, Float>>>, row: Dp, line: Dp): Modifier {
    val ink = T2.c.text
    val tint = LocalFrostTint.current
    val sweep = com.wetune.ui2.moments.rememberSweep(reducedMotion())
    return drawBehind {
        val bh = line.toPx() * BAR_SHARE
        val r = androidx.compose.ui.geometry.CornerRadius(bh / 2)
        val glow = (tint() ?: ink).let { androidx.compose.ui.graphics.lerp(it, ink, 0.5f) }.copy(alpha = 0.22f)
        val band = size.width * 0.6f
        val x = sweep?.let { -band + (size.width + band) * it.value }
        rows.forEachIndexed { i, bars ->
            for ((from, w) in bars) {
                val tl = androidx.compose.ui.geometry.Offset(size.width * from, i * row.toPx() + (row.toPx() - bh) / 2)
                val sz = androidx.compose.ui.geometry.Size(size.width * w, bh)
                drawRoundRect(ink.copy(alpha = 0.08f), tl, sz, r)
                if (x != null) drawRoundRect(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Color.Transparent, glow, Color.Transparent), startX = x, endX = x + band), tl, sz, r)
            }
        }
    }
}

private const val BAR_SHARE = 0.62f // of the lyric line's height: about its letters' height

/** [all] (of a song [durMs] long) one line at a time, the slot's height apart. [live]: this is the playing song (else it's on its way out, and stands still). */
@Composable
private fun RollingLine(id: String, all: List<Lyrics.Line>, durMs: Long, live: Boolean, sung: List<Color>?, centre: Boolean) {
    val said = remember(all) { LyricPick.said(all, durMs) }
    if (said.isEmpty()) return
    val pos = rememberPosition()
    val playing by remember(said) { derivedStateOf { said.indexOfLast { it.first.ms <= pos.value + LyricPick.LEAD_MS + Lyrics.offset(id) } } }
    val last = remember(said) { intArrayOf(-1) }
    if (live) last[0] = playing
    val current = last[0] // −1 before the first line: it waits, dimmed
    val rest = current.coerceAtLeast(0)
    val reduced = reducedMotion()
    val roll = remember(said) { LyricRoll(rest) }
    val blurs = rememberBlurSteps()
    val scope = rememberCoroutineScope()
    // the hand: until when a browsed line stays
    var until by remember(said) { mutableLongStateOf(0L) }
    var held by remember(said) { mutableStateOf(false) }
    var browsed by remember(said) { mutableStateOf<Int?>(null) }
    LaunchedEffect(roll, current, held, until) {
        if (held) return@LaunchedEffect
        browsed?.let { b ->
            if (LyricPick.browseWait(until, SystemClock.uptimeMillis(), b, current) > 0) { roll.to(b, reduced); delay(LyricPick.browseWait(until, SystemClock.uptimeMillis(), b, current)) }
            browsed = null
        }
        roll.to(rest, reduced || said[rest].first.text == LyricPick.NOTE) // the words fade to the note; the next line rolls in as ever
    }
    fun browse(i: Int) { browsed = i.coerceIn(0, said.lastIndex); held = false; until = SystemClock.uptimeMillis() + LyricPick.HAND_MS }
    fun play(i: Int) { until = SystemClock.uptimeMillis() + LyricPick.HAND_MS; Playback.seek(LyricPick.seekMs(said[i].first, Lyrics.offset(id))) } // it stays there till the song arrives
    val hand = remember { floatArrayOf(0f, 0f) } // where the finger has the lines, and where it took them
    val rowPx = with(LocalDensity.current) { NpLine.lineHeight.toPx() } // a line for a line's height: the touch box is taller
    var pick by remember(said) { mutableStateOf<Int?>(null) } // the line a tap plays from, as the finger lands
    val landed by rememberUpdatedState { pick = LyricPick.tapped(browsed, current) }
    val letGo by rememberUpdatedState { v: Float -> browse(LyricPick.settle(hand[0], v, Math.round(hand[1]), said.size)) }
    val base by remember(roll) { derivedStateOf { Math.round(roll.at.value) } }
    val shown = browsed ?: rest
    Box(
        Modifier.fillMaxSize()
            .then(if (!live) Modifier else Modifier.lineDrag(
                onDown = { landed() },
                onStart = { held = true; hand[0] = roll.at.value; hand[1] = hand[0]; scope.launch { roll.veil.snapTo(1f) } },
                onDrag = { dy -> val to = LyricPick.dragged(hand[0], dy, rowPx, said.size); hand[0] = to; scope.launch { roll.at.snapTo(to) } },
                onEnd = { v -> letGo(v / rowPx) }, onTap = { pick?.let(::play) },
            ))
            .wrapContentHeight().height(with(LocalDensity.current) { NpLine.lineHeight.toDp() }).softSides().padding(horizontal = Space2.gutter)
            .graphicsLayer { alpha = roll.veil.value }
            .clearAndSetSemantics {
                contentDescription = said[shown].first.text.let { if (it == LyricPick.NOTE) "Music" else lyricText(it) }
                if (browsed != null && shown != current) onClick("Play from this line") { play(shown); true }
                customActions = listOf(
                    CustomAccessibilityAction("Next line") { browse(shown + 1); true },
                    CustomAccessibilityAction("Previous line") { browse(shown - 1); true },
                )
            },
    ) {
        for (i in maxOf(0, base - 1)..minOf(said.lastIndex, base + 1)) key(i) {
            val (line, next) = said[i]
            val sungTo = line.words?.lastOrNull()?.endMs?.takeIf { it > line.ms } ?: line.endMs.takeIf { it > line.ms } ?: next
            val roman = if (Settings.lyricsRoman) remember(line.text, Settings.romanKeep) { com.wetune.ui.player.romanize(line.text) } else null
            Box(
                Modifier.fillMaxSize().graphicsLayer {
                    val d = i - roll.at.value
                    translationY = d * size.height
                    alpha = LyricPick.inlineAlpha(abs(d))
                }.lyricLayer(centre, blurs) { abs(i - roll.at.value) },
            ) {
                SungText(
                    line, next, LyricPick.look(i, current, true), NpLine.copy(textAlign = if (centre) TextAlign.Center else TextAlign.Start), sung, pos, id,
                    Modifier.slideLong {
                        when {
                            i == current -> LyricSlot.slide(pos.value + Lyrics.offset(id), line.ms, sungTo, reduced)
                            i == current - 1 && browsed != i -> 1f // it leaves as it ended, never sliding back first
                            else -> 0f
                        }
                    }, text = roman, lift = 1.dp, maxLines = 1, playing = live && Playback.playing, note = INLINE_NOTE,
                )
            }
        }
    }
}

/**
 * The line's own vertical drag: while the finger is on it every move is taken, so the room never closes, opens its lyrics or
 * skips the song from here. [onDown]: it landed; [onDrag]: each step, px, from where it became a drag; [onEnd]: the speed, px a second (+ = towards the next line).
 */
@Composable
private fun Modifier.lineDrag(onDown: () -> Unit, onStart: () -> Unit, onDrag: (Float) -> Unit, onEnd: (Float) -> Unit, onTap: () -> Unit): Modifier {
    val landed by rememberUpdatedState(onDown)
    val start by rememberUpdatedState(onStart)
    val drag by rememberUpdatedState(onDrag)
    val end by rememberUpdatedState(onEnd)
    val tap by rememberUpdatedState(onTap)
    return pointerInput(Unit) { awaitEachGesture {
        val down = awaitFirstDown()
        landed()
        val vt = VelocityTracker()
        vt.addPosition(down.uptimeMillis, down.position)
        var moved = androidx.compose.ui.geometry.Offset.Zero
        var dragging = false
        while (true) {
            val ch = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
            if (ch == null || ch.isConsumed) { if (dragging) end(0f); break }
            if (!ch.pressed) {
                ch.consume()
                if (dragging) end(-vt.calculateVelocity().y)
                else if (moved.getDistance() < viewConfiguration.touchSlop && ch.uptimeMillis - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis) tap()
                break
            }
            val d = ch.positionChange()
            moved += d
            vt.addPosition(ch.uptimeMillis, ch.position)
            ch.consume()
            if (!dragging && abs(moved.y) > viewConfiguration.touchSlop) { dragging = true; start() }
            else if (dragging) drag(d.y)
        }
    } }
}
