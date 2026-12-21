package com.wetune.ui2

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Sideways swipes (the Now Playing cover, the mini player, queue rows). Pure, so it's tested. */
object SideSwipe {
    const val FLING_DP = 500f // dp/s
    const val MIN_FLICK_DP = 16f
    /** The finger has moved [dx], [dy] px since it landed: it's a sideways swipe once past [slop] and mostly sideways. */
    fun locks(dx: Float, dy: Float, slop: Float): Boolean = abs(dx) > slop && abs(dx) > abs(dy) * 1.5f

    /**
     * Letting go at [dx] px (+ = right) with velocity [vx] px/s: +1 the next song (swiped left), −1 the previous, 0 back.
     * Past [reach], or a flick of [fling] px/s the same way after at least [minFlick] px.
     */
    fun skip(dx: Float, vx: Float, reach: Float, fling: Float, minFlick: Float): Int {
        val flick = abs(vx) > fling && sign(vx) == sign(dx) && abs(dx) > minFlick
        return if (dx != 0f && (abs(dx) >= reach || flick)) (if (dx < 0f) 1 else -1) else 0
    }
}

/** Sliding a finger along the navbar's tabs. A place is in tabs: 0 the first one's centre. Pure, so it's tested. */
object TabSlide {
    /** Where the highlight sits, centred under a finger at [x] on a capsule [width] wide whose [tabs] cells start [inset] in (one unit for all). */
    fun at(x: Float, width: Float, inset: Float, tabs: Int): Float =
        ((x - inset) / ((width - 2 * inset) / tabs) - 0.5f).coerceIn(0f, tabs - 1f)

    /** The tab under [place]. */
    fun tab(place: Float): Int = place.roundToInt()

    /** The tab a let-go selects: a flick ([vx] past [fling], px/s) the one beside [current] that way, else the one under the finger. [current] null: none is selected (Search). */
    fun release(place: Float, vx: Float, fling: Float, current: Int?, tabs: Int): Int =
        if (current != null && abs(vx) > fling) (current + sign(vx).toInt()).coerceIn(0, tabs - 1) else tab(place)

    /** The selected segment [at] (in tabs) in the capsule [r], [inset] in from its edge (px). */
    fun segment(r: Rect, inset: Float, at: Float, tabs: Int): Rect {
        val w = (r.width - 2 * inset) / tabs
        return Rect(r.left + inset + at * w, r.top + inset, r.left + inset + (at + 1) * w, r.bottom - inset)
    }
}

/** A tabs capsule's selected segment (the navbar's and [com.wetune.ui2.kit.Segmented]'s): [at] its place in tabs, [hover] the tab under a sliding finger. */
class TabGlide internal constructor(from: Int) {
    val at = androidx.compose.animation.core.Animatable(from.toFloat())
    var hover by mutableStateOf<Int?>(null); internal set
}

/** The segment glides to [current] whenever it changes. */
@androidx.compose.runtime.Composable
fun rememberTabGlide(current: Int): TabGlide {
    val g = androidx.compose.runtime.remember { TabGlide(current) }
    androidx.compose.runtime.LaunchedEffect(current) { g.at.animateTo(current.toFloat(), Motion2.glide()) }
    return g
}

/**
 * A finger sliding along the tabs: the highlight follows it, the tab under it lights up ([TabGlide.hover]), letting go
 * selects. [onStart] says how far right (dp) the capsule is about to move under the finger. [width]: the capsule's, in dp; [selected]: the lit tab, null when none is (the navbar on Search).
 */
@androidx.compose.runtime.Composable
fun Modifier.tabSlide(g: TabGlide, current: Int, selected: Int?, tabs: Int, width: () -> Float, onStart: () -> Float = { 0f }, onSelect: (Int) -> Unit): Modifier {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    val finger = androidx.compose.runtime.remember { floatArrayOf(0f) } // its x in the capsule, px
    fun place() = TabSlide.at(finger[0] / density, width(), BarGeometry.INSET, tabs)
    return sideSwipe(
        { true },
        onStart = { finger[0] = it - onStart() * density },
        onDrag = { d ->
            finger[0] += d
            val at = place()
            scope.launch { g.at.animateTo(at, Motion2.pressIn()) }
            val over = TabSlide.tab(at)
            if (over != (g.hover ?: selected)) haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
            g.hover = over
        },
        onEnd = { v ->
            val to = if (v == null) null else TabSlide.release(place(), v, SideSwipe.FLING_DP * density, selected, tabs)
            g.hover = null
            if (to != null && to != selected) onSelect(to) // back on its own tab: nothing
            scope.launch { g.at.animateTo((to ?: current).toFloat(), Motion2.glide()) }
        },
    )
}

/**
 * A sideways swipe that never fights a vertical drag, a tap or a long-press: it takes the gesture only once the finger has
 * moved past the touch slop mostly sideways (then the others see it consumed and let go); a mostly vertical move leaves
 * it to them. [onStart]: where the finger landed, as it becomes a swipe; [onDrag]: each step in px; [onEnd]: the release
 * velocity in px/s, or null when cancelled.
 */
@androidx.compose.runtime.Composable
fun Modifier.sideSwipe(enabled: () -> Boolean, onDrag: (Float) -> Unit, onEnd: (Float?) -> Unit, onStart: (Float) -> Unit = {}): Modifier {
    // the latest callbacks: pointerInput(Unit) keeps its first ones (the mini player, first shown hidden, never swiped)
    val enabledNow by rememberUpdatedState(enabled)
    val start by rememberUpdatedState(onStart)
    val drag by rememberUpdatedState(onDrag)
    val end by rememberUpdatedState(onEnd)
    return pointerInput(Unit) { awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        if (!enabledNow()) return@awaitEachGesture
        val vt = VelocityTracker() // from touch-down, or a short flick has too few points for a speed
        vt.addPosition(down.uptimeMillis, down.position)
        val slop = viewConfiguration.touchSlop
        var dx = 0f
        var dy = 0f
        while (true) {
            val ch = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
            if (!ch.pressed || ch.isConsumed) return@awaitEachGesture
            val d = ch.positionChange()
            dx += d.x; dy += d.y
            vt.addPosition(ch.uptimeMillis, ch.position)
            if (SideSwipe.locks(dx, dy, slop)) { ch.consume(); start(down.position.x); drag(dx); break }
            if (abs(dy) > slop) return@awaitEachGesture
        }
        val done = horizontalDrag(down.id) { ch ->
            drag(ch.positionChange().x)
            ch.consume()
            vt.addPosition(ch.uptimeMillis, ch.position)
        }
        end(if (done) vt.calculateVelocity().x else null)
    } }
}

/**
 * The song change as one move (2026-12-17, the user), when a button or the song's end made it: the new song comes in from
 * the side it lies on as a swipe brings it, the old one goes out the other way, fading over it. A change on the way turns the same move;
 * nothing queues up. Reduce motion: the old one only fades. [out]: how far the leaving one travels, px.
 */
class SongTurn(private val out: Float) {
    /** What becomes of the song that showed: it's [Gone] already, it goes [Out], or it had hardly come in, so the one before it [Stays] the one going out. */
    enum class Old { Gone, Out, Stays }
    private class Move(val dir: Int = 1, val enter: Float = 0f, val from: Float = 0f, val to: Float = 0f, val seen: Float = 1f, val still: Boolean = false)

    private var song: String? = null
    private var own = false
    private var move by mutableStateOf(Move())
    private var q by androidx.compose.runtime.mutableFloatStateOf(0f) // 1 the change … 0 settled
    val moving: Boolean get() = q > 0f
    /** Where the song coming in is, and the one going out, px from their place. */
    val enter: Float get() = move.enter * q
    val leave: Float get() = move.to + (move.from - move.to) * q
    /** How much of the one going out still shows. */
    val old: Float get() = if (!moving) 0f else if (move.still) move.seen * q else seen(leave)
    fun seen(x: Float): Float = 1f - (abs(x) / out).coerceIn(0f, 1f)

    /** The finger changes the song itself, and has taken the old one out ([on]); or the skip never came. */
    internal fun swiped(on: Boolean) { own = on }

    /** [id] shows now, reached by [dir] (1 next, -1 previous), while the one before it stands at [at]. Called as it's composed, so no frame shows it unmoved. */
    fun to(id: String, dir: Int, at: Float = 0f, still: Boolean = false): Old = androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation {
        val first = song == null || song == id
        song = id
        if (first || own) { own = false; q = 0f; return@withoutReadObservation Old.Gone }
        val stays = old > 0.5f
        move = when {
            still -> Move(dir, seen = if (stays) old else 1f, still = true)
            stays -> Move(dir, if (dir == move.dir) enter else dir * out * COMES, leave, -dir * out)
            else -> Move(dir, dir * out * COMES, at, -dir * out)
        }
        q = 1f
        if (stays) Old.Stays else Old.Out
    }

    /** Runs the move [to] set off. */
    suspend fun run() {
        if (q > 0f) androidx.compose.animation.core.animate(1f, 0f, animationSpec = if (move.still) Motion2.fade() else Motion2.glide()) { v, _ -> q = v.coerceIn(0f, 1f) }
    }

    internal companion object { const val COMES = 0.6f } // the new one comes from this much of [out]
}

/**
 * A song swipe's offset (the cover, the mini player): it follows the finger with one tick at [reach]; let go past it
 * (or flicked) the old song leaves that way, the song skips, and the new one comes in from the other side.
 */
class SongSwipe internal constructor(
    private val scope: kotlinx.coroutines.CoroutineScope, private val haptics: androidx.compose.ui.hapticfeedback.HapticFeedback,
    private val reach: Float, private val out: Float, private val fling: Float, private val minFlick: Float,
    private val skip: ((Int) -> Unit)? = null, // null: the main queue (next / previous song); else what a swipe moves on (Moments: the moment)
    private val can: ((Int) -> Boolean)? = null, // whole pages ([CoverStack]): [skip] puts the next one in place as this one leaves; with none that way it springs back
) {
    val x = androidx.compose.animation.core.Animatable(0f)
    /** The same move made by a button or the song's end ([SongTurn]), and where the two put the song: [at], px, showing [seen]. */
    val turn = SongTurn(out)
    val at: Float get() = x.value + turn.enter
    val seen: Float get() = turn.seen(at)
    private var held = 0f

    fun drag(d: Float) {
        val before = held
        held += d
        val to = held
        scope.launch { x.snapTo(to) }
        if ((abs(before) >= reach) != (abs(to) >= reach)) haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
    }

    fun end(v: Float?) {
        val dx = held
        held = 0f
        val dir = (if (v == null) 0 else SideSwipe.skip(dx, v, reach, fling, minFlick)).let { if (can?.invoke(it) == false) 0 else it }
        scope.launch {
            if (dir == 0) { x.animateTo(0f, Motion2.glide()); return@launch }
            val side = if (dir > 0) -1f else 1f // next leaves to the left
            val from = com.wetune.Playback.current?.id
            x.animateTo(side * out, androidx.compose.animation.core.tween(if (can != null) 260 else 170))
            if (skip != null) skip(dir) else {
                turn.swiped(true)
                if (dir > 0) com.wetune.Playback.next() else com.wetune.Playback.prev()
                // hold it out until the song has changed, so the old one never slides back in
                kotlinx.coroutines.withTimeoutOrNull(600) { androidx.compose.runtime.snapshotFlow { com.wetune.Playback.current?.id }.first { it != from } } ?: turn.swiped(false)
            }
            if (can != null) { x.snapTo(0f); return@launch } // in the same frame as [skip]
            x.snapTo(-side * out * SongTurn.COMES)
            x.animateTo(0f, Motion2.glide())
        }
    }
}

/** [reach]: the swipe that skips; [out]: how far the leaving song travels; [can]: [SongSwipe]. */
@androidx.compose.runtime.Composable
fun rememberSongSwipe(reach: androidx.compose.ui.unit.Dp, out: androidx.compose.ui.unit.Dp, skip: ((Int) -> Unit)? = null, can: ((Int) -> Boolean)? = null): SongSwipe {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val d = androidx.compose.ui.platform.LocalDensity.current
    val now = androidx.compose.runtime.rememberUpdatedState(skip) // the latest callback, not the first one remembered
    val may = androidx.compose.runtime.rememberUpdatedState(can)
    val custom = skip != null
    return androidx.compose.runtime.remember(reach, out, d, custom) {
        with(d) { SongSwipe(scope, haptics, reach.toPx(), out.toPx(), SideSwipe.FLING_DP * density, SideSwipe.MIN_FLICK_DP * density, if (custom) { dir -> now.value?.invoke(dir) } else null, if (can != null) { dir -> may.value?.invoke(dir) != false } else null) }
    }
}
