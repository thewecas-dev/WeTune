package com.wetune.ui2.moments

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.wetune.ui2.*
import com.wetune.ui2.kit.*
import kotlinx.coroutines.delay

/** A moment's wait: nothing at first (a fast load never flickers), then the spinner, then the calm error. */
enum class LoadPhase { Ready, Quiet, Spinner, Failed }

/** The wait's timing rules. Pure, so they're tested. */
object LoadTiming {
    const val SHOW_MS = 250L
    // 15 s (was 8): a slow mobile network takes several seconds to resolve a stream; one automatic retry follows ([MomentLoad.fail])
    const val GIVE_UP_MS = 15_000L

    /** The phase after waiting [waitedMs] (null: not waiting); [failed]: a load said it failed. */
    fun phaseAt(waitedMs: Long?, failed: Boolean = false): LoadPhase = when {
        failed -> LoadPhase.Failed
        waitedMs == null -> LoadPhase.Ready
        waitedMs < SHOW_MS -> LoadPhase.Quiet
        waitedMs < GIVE_UP_MS -> LoadPhase.Spinner
        else -> LoadPhase.Failed
    }

    /**
     * One loader for the whole moment (2026-12-11, the user): it waits for the details, the [frame] and, until the moment
     * has first [loaded], its [sound] too. A sound turned on after that shows only on the sound button's arc ([soundArc]).
     * [moving]: a video or Canvas shows (2026-12-15: the loader only when nothing is ready): its sound waits on the arc,
     * never the loader over a playing picture.
     */
    fun waiting(details: Boolean, frame: Boolean, sound: Boolean, loaded: Boolean, moving: Boolean = false): Boolean = details || frame || (sound && !loaded && !moving)
    fun soundArc(sound: Boolean, loaded: Boolean, moving: Boolean = false): Boolean = sound && (loaded || moving)

    /** How long till [phaseAt] next changes, waiting [waitedMs]. */
    fun untilNext(waitedMs: Long): Long = (if (waitedMs < SHOW_MS) SHOW_MS - waitedMs else GIVE_UP_MS - waitedMs).coerceAtLeast(1)
}

/**
 * One moment's wait. [attempt]: bumped by Retry, which starts its preview afresh. Failed stays till Retry. [loaded] is
 * the moment's, not this composable's (2026-12-15: a card swiped back to, or the viewer opening, showed the loader again).
 */
@Stable
internal class MomentLoad(private val id: String? = null) {
    var phase by mutableStateOf(LoadPhase.Ready)
    var attempt by mutableIntStateOf(0)
    private var once by mutableStateOf(id != null && id in LoadedMoments)
    // the visual and its sound were ready once: a later unmute waits on the sound button only
    var loaded: Boolean
        get() = once
        set(v) { once = v; if (id != null) { if (v) LoadedMoments += id else LoadedMoments -= id } }
    val failed get() = phase == LoadPhase.Failed
    var retried = false // the one automatic retry is used
    fun retry() { attempt++; loaded = false; phase = LoadPhase.Ready }
    /** It gave up: the first time it quietly starts over, the second time the error shows. */
    fun fail() { if (retried) phase = LoadPhase.Failed else { retried = true; if (com.wetune.DEV_LOG) android.util.Log.d("Moments", "gave up: retrying once"); retry() } }
}

/** The moments loaded once this session (by id). */
internal val LoadedMoments: MutableSet<String> = java.util.Collections.synchronizedSet(HashSet())

/** Times [load] while [waiting] (and [running]: on screen, not held). Only phase changes recompose, never a frame. */
@Composable
internal fun WatchLoad(load: MomentLoad, waiting: Boolean, failed: Boolean, running: Boolean) {
    LaunchedEffect(load, load.attempt, waiting, failed, running) {
        if (load.failed) return@LaunchedEffect
        if (failed) { load.fail(); return@LaunchedEffect }
        if (!waiting) load.loaded = true
        if (!waiting || !running) { load.phase = LoadPhase.Ready; return@LaunchedEffect }
        val t0 = android.os.SystemClock.uptimeMillis()
        while (!load.failed) {
            val w = android.os.SystemClock.uptimeMillis() - t0
            val next = LoadTiming.phaseAt(w)
            if (next == LoadPhase.Failed) { load.fail(); break }
            load.phase = if (next == LoadPhase.Quiet && load.phase == LoadPhase.Spinner) LoadPhase.Spinner else next
            delay(LoadTiming.untilNext(w))
        }
    }
}

/** The spinner (a small frosted circle, an arc in the cover's colour) or the error with Retry, centred over the moment. */
@Composable
internal fun LoadOverlay(load: MomentLoad, accent: Color, reduced: Boolean, modifier: Modifier) = Box(modifier, contentAlignment = Alignment.Center) {
    AnimatedVisibility(load.phase == LoadPhase.Spinner, enter = fadeIn(Motion2.fade()), exit = fadeOut(Motion2.fade())) {
        Box(Modifier.size(Space2.touch).frostButton(Shape2.capsule), contentAlignment = Alignment.Center) {
            Spinner(accent, reduced, Modifier.size(Space2.l))
        }
    }
    AnimatedVisibility(load.failed, enter = fadeIn(Motion2.fade()), exit = fadeOut(Motion2.fade())) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space2.m)) {
            BasicText("Couldn't load this moment", style = Type2.secondary.copy(color = Dark2.text, textAlign = TextAlign.Center))
            PillButton(Icons2.Reset, "Retry", onClick = load::retry)
        }
    }
}

/** A spinning arc; Reduce motion: the arc stands still. Turned in the draw phase only. */
@Composable
internal fun Spinner(color: Color, reduced: Boolean, modifier: Modifier, stroke: Dp = 2.dp) {
    val turn = if (reduced) null else rememberInfiniteTransition(label = "spin").animateFloat(0f, 360f, infiniteRepeatable(tween(SPIN_MS, easing = LinearEasing)), label = "spin")
    Spacer(modifier.drawBehind {
        val w = stroke.toPx()
        drawArc(color, (turn?.value ?: 0f) - 90f, 100f, false, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), style = Stroke(w, cap = StrokeCap.Round))
    })
}

private const val SPIN_MS = 900

/** A shimmer's sweep, 0..1 on repeat (null under Reduce motion: static). Read it in the draw phase only. */
@Composable
internal fun rememberSweep(reduced: Boolean): State<Float>? =
    if (reduced) null else rememberInfiniteTransition(label = "sweep").animateFloat(0f, 1f, infiniteRepeatable(tween(SWEEP_MS, easing = LinearEasing), RepeatMode.Restart), label = "sweep")

private const val SWEEP_MS = 1_400

/** While the moments list itself loads: the carousel's first card and the next one peeking, as the loaded cards sit. */
@Composable
internal fun MomentsLoadingRow() {
    val (w, h) = momentCardSize()
    val shape = Shape2.rounded(Shape2.card(LocalScreenCorner.current))
    Row(Modifier.padding(vertical = Space2.s).padding(start = MomentsGeo.START.dp).fillMaxWidth().height(h), horizontalArrangement = Arrangement.spacedBy(MomentsGeo.GAP.dp)) {
        repeat(2) { Box(Modifier.width(w).fillMaxHeight().skeleton(shape)) }
    }
}
