package com.wetune.ui2.moments

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.wetune.Playback
import com.wetune.ui2.*
import com.wetune.ui2.kit.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints

/**
 * The full-screen viewer: one story segment per artist, the "who and why" header with a frosted Close, the moment
 * (Canvas, video, lyric or the cover on a slow pan) and its panel. Tap the left or right third for the previous or next,
 * the middle to hear it (the best part's sound), hold to pause; swipe sideways for the next artist, down to close.
 * Play: the whole song from where the preview is, after the song playing (the queue goes on after it), then Now Playing.
 * A month's or year's moments ([Moment.scene]) are shown here too: their own stage, and the last one's two buttons for the bar.
 * Each of a month's has Share: its picture first ([MomentShare]); the moment holds under it and goes on from there.
 * A layer over everything (the dock and the mini player too; [MomentOverlay]); [onClose] gets the moment it closed on.
 */
@Composable
internal fun MomentViewer(list: List<Moment>, start: Int, openRoom: () -> Unit, from: MomentOverlay.Origin? = null, onClose: (Int) -> Unit) {
    var index by remember { mutableIntStateOf(start.coerceIn(0, list.lastIndex)) }
    val close by rememberUpdatedState { onClose(index) }
    // a layer of the activity's own root (edge to edge already), not a dialog window: the moment fills the whole
    // screen, under the status bar, the navigation bar and the cutout (2026-12-11, the user); the controls keep clear of them
    val bars = WindowInsets.systemBars.union(WindowInsets.displayCutout).asPaddingValues()
    Theme2(dark = true) {
        CompositionLocalProvider(LocalOpenRoom provides openRoom) {
            // the layer takes every touch, so nothing reaches Home under it
            Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }) { ViewerBody(list, index, bars, from, { index = it }, close) }
        }
    }
}

/** The open viewer, drawn by [Host] at the top of the app's root (Root2), over the shell, the dock and the mini player. */
internal object MomentOverlay {
    /** [of]: the month or year they are, so each can be shared; [running]: so far. */
    class Shown(val list: List<Moment>, val start: Int, val openRoom: () -> Unit, val onClose: (Int) -> Unit, val sheets: com.wetune.ui2.kit.Sheets? = null, val from: Origin? = null, val onSeen: () -> Unit = {}, val seeDays: () -> Unit = {}, val of: java.time.temporal.TemporalAccessor? = null, val running: Boolean = false)

    /** The Home card the viewer grows out of and shrinks back into: its bounds in the window, its top and bottom corners. */
    class Origin(val rect: androidx.compose.ui.geometry.Rect, val top: androidx.compose.ui.unit.Dp, val bottom: androidx.compose.ui.unit.Dp)

    /** The playing Home card's frame (set by the card), so opening it can grow from where it is. */
    var card: FrameRef? = null

    var shown by mutableStateOf<Shown?>(null)

    @Composable
    fun Host() {
        val s = shown ?: return
        key(s) { MomentViewer(s.list, s.start, s.openRoom, s.from) { last -> shown = null; s.onClose(last) } }
    }
}

@Composable
private fun ViewerBody(list: List<Moment>, index: Int, bars: PaddingValues, from: MomentOverlay.Origin?, onIndex: (Int) -> Unit, close: () -> Unit) {
    val reduced = reducedMotion()
    val scope = rememberCoroutineScope()
    val enter = remember { Animatable(0f) }
    // from the Home card: it grows to the screen (its bounds and corners, ~350 ms, emphasized) and shrinks back into it;
    // else (Reduce motion, a peek or a circle) a quick crossfade
    val grow = from != null && !reduced
    val spec = if (grow) androidx.compose.animation.core.tween<Float>(GROW_MS, easing = Emphasized) else Motion2.fade()
    LaunchedEffect(Unit) { enter.animateTo(1f, spec) }
    val dragY = remember { Animatable(0f) }
    var leaving by remember { mutableStateOf(false) }
    fun dismiss() {
        if (leaving) return
        leaving = true
        VideoGrab.grabStill() // the last frame, for the card till its own first frame (fresher one again at the end)
        scope.launch { launch { dragY.animateTo(0f, spec) }; enter.animateTo(0f, spec); VideoGrab.grabStill(); close() }
    }
    androidx.activity.compose.BackHandler { dismiss() }
    fun next() { if (index < list.lastIndex) onIndex(index + 1) else dismiss() }
    fun prev() { if (index > 0) onIndex(index - 1) }

    val muted = !MomentsSound.on // the session's sound; the viewer opens with it on (2026-12-11, the user)
    var held by remember { mutableStateOf(false) }
    var sharing by remember { mutableStateOf<Moment?>(null) }
    val recap = remember { MomentOverlay.shown?.takeIf { it.of != null } }
    // unmuted while music plays: the music pauses (never two songs at once), and plays on when the viewer closes without
    // Play: MomentsAudio holds that (one owner, shared with the card that may have opened this)
    LaunchedEffect(muted) { if (!muted) MomentsAudio.claim(AudioOwner.VIEWER) }
    DisposableEffect(Unit) { onDispose { MomentsAudio.release(AudioOwner.VIEWER) } }
    fun toggleSound() = MomentsSound.toggle(AudioOwner.VIEWER)

    val ctx = LocalContext.current
    val metered = remember { metered(ctx) }
    LaunchedEffect(index) {
        Moments.switching()
        list.getOrNull(index + 1)?.let { Moments.details(it, metered) } // the next one, ready
    }
    LaunchedEffect(index) { delay(1_200); Moments.markSeen(list[index]) }
    LaunchedEffect(Unit) { delay(GROW_MS * 2L); MomentOverlay.shown?.onSeen?.invoke() } // once it covers Home
    // the next moment's sound, buffering ahead so moving on is instant (after the switch's crossfade, so at most two players)
    LaunchedEffect(index, muted) {
        if (muted) return@LaunchedEffect Warm.clear()
        val n = list.getOrNull(index + 1) ?: return@LaunchedEffect Warm.clear()
        Warm.next(ctx, n, metered, reduced)
    }
    DisposableEffect(Unit) { onDispose { Warm.clear() } }
    val life by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val resumed = life.isAtLeast(Lifecycle.State.RESUMED)
    JankLog(resumed, "viewer")
    val h = with(LocalDensity.current) { LocalView.current.height.toFloat().coerceAtLeast(1f) }
    val openRoom = LocalOpenRoom.current

    // the page behind dims as it grows
    if (grow) Box(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black.copy(alpha = Alpha2.DIM * enter.value)) })
    // the chrome (segments, header, the row) comes in over the last 40 % and leaves first on the way back
    val chrome = { if (grow) ((enter.value - CHROME_AT) / (1f - CHROME_AT)).coerceIn(0f, 1f) else 1f }
    Box(
        Modifier.fillMaxSize()
            // the container: the card's rect to the screen's, in layout only (a video's SurfaceView follows the layout and the
            // clip, never a fade), so the same player plays on through it
            .then(if (from == null || !grow) Modifier else Modifier.layout { mm, cs ->
                val e = enter.value
                val r = from.rect
                val w = androidx.compose.ui.util.lerp(r.width, cs.maxWidth.toFloat(), e).roundToInt().coerceAtLeast(1)
                val hh = androidx.compose.ui.util.lerp(r.height, cs.maxHeight.toFloat(), e).roundToInt().coerceAtLeast(1)
                val p = mm.measure(Constraints.fixed(w, hh))
                layout(cs.maxWidth, cs.maxHeight) { p.place(androidx.compose.ui.util.lerp(r.left, 0f, e).roundToInt(), androidx.compose.ui.util.lerp(r.top, 0f, e).roundToInt()) }
            })
            .then(if (sharing != null) Modifier.clearAndSetSemantics {} else Modifier) // TalkBack reads the page over it
            .graphicsLayer {
                val e = enter.value
                val down = dragY.value / h
                // alpha per draw, no offscreen layer: a video's SurfaceView punches through to its surface only outside one
                compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
                alpha = (if (grow) 1f else e) * (1f - down * 0.6f)
                translationY = dragY.value
                val s = 1f - down * 0.08f
                scaleX = s; scaleY = s
                if (from != null && grow) {
                    val k = 1f - e
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(from.top * k, from.top * k, from.bottom * k, from.bottom * k)
                    clip = true
                }
            },
    ) {
        Crossfade(index, animationSpec = Motion2.fade(), label = "viewer") { i ->
            val m = list[i]
            val d = Moments.rememberDetails(m, metered)
            // only the shown one plays: the one fading out lets go of its player at once
            val load = remember(m.id) { MomentLoad(m.id) }
            val shown = i == index && resumed
            // a month's moment has its picture without the sound: one that never comes is let go, and the moment moves on
            var silent by remember { mutableStateOf(false) }
            val p = key(load.attempt) { rememberPreview(m.track, d?.let { if (load.failed) it.copy(kind = Kind.Cover) else it }, active = shown, muted = muted || load.failed || silent, paused = held || sharing != null, loop = reduced, onEnd = { next() }) }
            if (m.scene != null) LaunchedEffect(p?.buffering, shown, sharing) { if (p?.buffering == true && shown && sharing == null) { delay(LoadTiming.GIVE_UP_MS); silent = true } }
            else WatchLoad(load, waiting = LoadTiming.waiting(d == null, p?.frameWaiting == true, p?.buffering == true, load.loaded, moving = p?.wantFrame == true), failed = p?.failed == true, running = shown && !held && sharing == null)
            Page(
                list, i, m, d, p, load, reduced, muted, bars, chrome,
                gestures = Modifier.pointerInput(i) {
                    val w = size.width.toFloat()
                    val swipe = 64.dp.toPx()
                    val shut = 120.dp.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        var hold = false
                        var drag = Offset.Zero
                        var axis = 0 // 0 none yet, 1 sideways, 2 down
                        val slop = viewConfiguration.touchSlop
                        while (true) {
                            val waitMs = HOLD_MS - (currentEvent.changes.firstOrNull()?.uptimeMillis ?: down.uptimeMillis).minus(down.uptimeMillis)
                            val ev = if (!hold && axis == 0) withTimeoutOrNull(waitMs.coerceAtLeast(1)) { awaitPointerEvent() } else awaitPointerEvent()
                            if (ev == null) { hold = true; held = true; continue }
                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (!ch.pressed) break
                            drag += ch.positionChange()
                            if (axis == 0 && !hold && drag.getDistance() > slop) axis = if (abs(drag.x) > abs(drag.y)) 1 else 2
                            if (axis == 2) scope.launch { dragY.snapTo(drag.y.coerceAtLeast(0f)) }
                            if (axis != 0) ch.consume()
                        }
                        when {
                            hold -> held = false
                            axis == 1 -> if (drag.x < -swipe) next() else if (drag.x > swipe) prev()
                            axis == 2 -> if (drag.y > shut) dismiss() else scope.launch { dragY.animateTo(0f, Motion2.glide()) }
                            down.position.x < w / 3 -> prev()
                            down.position.x > w * 2 / 3 -> next()
                            else -> if (m.scene !is Scene.End) toggleSound()
                        }
                    }
                },
                onMute = ::toggleSound, onNext = ::next, onPrev = ::prev, onClose = ::dismiss, onShare = if (recap != null) ({ sharing = m }) else null,
                onPlay = { at ->
                    MomentsAudio.played()
                    Moments.markSeen(m)
                    Playback.playSong(m.track, at)
                    close() // the preview lets go with the viewer; Now Playing opens over Home
                    openRoom()
                },
                onTen = { ten, src -> MomentsAudio.played(); Playback.play(ten, 0, src); close(); openRoom() },
                onDays = { val go = MomentOverlay.shown?.seeDays; close(); go?.invoke() },
            )
        }
    }
    if (recap != null) Crossfade(sharing, animationSpec = Motion2.fade(), label = "share") { m ->
        if (m != null) MomentShare(m, recap.of!!, recap.running, bars.calculateTopPadding()) { sharing = null }
    }
}

private const val HOLD_MS = 250L
private const val GROW_MS = 350
private const val CHROME_AT = 0.6f
private val Emphasized = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0f, 0f, 1f)

/** One moment's page in the viewer. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Page(
    list: List<Moment>, i: Int, m: Moment, d: Details?, p: Preview?, load: MomentLoad, reduced: Boolean, muted: Boolean, bars: PaddingValues, chrome: () -> Float, gestures: Modifier,
    onMute: () -> Unit, onNext: () -> Unit, onPrev: () -> Unit, onClose: () -> Unit, onShare: (() -> Unit)?, onPlay: (Long) -> Unit, onTen: (List<com.wetune.sources.Track>, Pair<String, String>) -> Unit, onDays: () -> Unit,
) {
    val c = T2.c
    val tone = rememberMomentTone(m.track.art)
    val bd = rememberBackdrop() // the stage, for the panel's and the buttons' frost
    val density = LocalDensity.current
    var top by remember { mutableStateOf(0.dp) }
    var foot by remember { mutableStateOf(0.dp) }
    CompositionLocalProvider(LocalFrostTint provides { tone.tint }) {
        Box(Modifier.fillMaxSize().background(Dark2.bg)) {
            val scene = m.scene
            val kind = if (load.failed || scene != null) Kind.Cover else d?.kind
            // a video moment: no backdrop and no blur at all, its panes a plain fill (2026-12-14, the lag)
            val glassy = !kind.video()
            Box(Modifier.fillMaxSize().then(if (glassy) Modifier.backdropSource(bd) else Modifier)) { if (scene != null) SceneStage(m, scene, tone, top, foot) else MomentStage(m, d, p, tone, big = true, reduced = reduced, top = top, bottom = foot, load = load, overlay = false, baseBd = bd.takeIf { kind == Kind.Video }) }
            CanvasLoop(kind, p, m.track.art, tone.field)
            // over the Canvas the bar's frost is the video's own frames (grabbed off the main thread, a few a second)
            val vf = rememberVideoFrost(p, on = kind == Kind.Canvas && p?.video != null)
            Box(Modifier.fillMaxSize().then(gestures).then(if (scene != null) Modifier.sceneActions(onNext, onPrev) else Modifier))
            LoadOverlay(load, tone.accent, reduced, Modifier.fillMaxSize().padding(top = top, bottom = foot)) // over the gestures, so Retry takes its tap
            // measured outside its padding: the status bar is part of what the header covers (inside it, the lyric's cover sat under the header)
            Column(Modifier.graphicsLayer { alpha = chrome() }.fillMaxWidth().onSizeChanged { top = with(density) { it.height.toDp() } + Space2.l }.padding(top = bars.calculateTopPadding() + Space2.s)) {
                Segments(list.size, i, p, full = scene is Scene.End, loading = scene !is Scene.End && !load.failed && LoadTiming.waiting(d == null, p?.frameWaiting == true, p?.buffering == true, load.loaded, moving = p?.wantFrame == true))
                Row(
                    Modifier.fillMaxWidth().padding(start = Space2.gutter, end = Space2.gutter, top = Space2.m),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space2.m),
                ) {
                    // the artist's face and why: the name is the mini player's, below (shown once a screen, 2026-12-15, the user)
                    if (scene is Scene.End) SleeveArt(remember(scene) { scene.ten.map { it.art } }, WHO, WHO / 2) else ArtImage(m.photo, Modifier.size(WHO), Shape2.capsule, size = WHO)
                    BasicText(scene?.why ?: MomentPick.why(m), Modifier.weight(1f), style = MiniSizes.ARTIST.copy(color = c.text), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (onShare != null) Box(Modifier.size(Ctl.CIRCLE).pane(bd, Ctl.CIRCLE / 2), contentAlignment = Alignment.Center) { IconButton2(Icons2.Share, "Share", onClick = onShare) }
                    // the bottom row's own frost, not the tinted frostButton (2026-12-24, the user)
                    Box(Modifier.size(Ctl.CIRCLE).pane(bd.takeIf { kind != Kind.Canvas }, Ctl.CIRCLE / 2, vf.takeIf { kind == Kind.Canvas }), contentAlignment = Alignment.Center) {
                        IconButton2(Icons2.Close, "Close", onClick = onClose)
                    }
                }
            }
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(foot).graphicsLayer { alpha = chrome() }.background(BottomScrim))
            Column(
                Modifier.align(Alignment.BottomCenter).graphicsLayer { alpha = chrome() }.onSizeChanged { foot = with(density) { it.height.toDp() } } // with its padding and the nav bar
                    // where the compact navbar sits: the shell's row foot and side gutter
                    .padding(bottom = BarGeometry.rowBottom(WindowInsets.systemBarsIgnoringVisibility.asPaddingValues().calculateBottomPadding().value).dp)
                    .padding(start = Space2.gutter, end = Space2.gutter, top = Space2.gutter)
                    .pointerInput(Unit) { detectTapGestures { } }, // taps on the panel stay on it (not prev / next / sound)
                verticalArrangement = Arrangement.spacedBy(Space2.gutter),
            ) {
                // the app's compact navbar row (2026-12-15, the user): the tabs capsule (Sound · Add to playlist), the mini
                // player with the moment's song, the circle (Like)
                if (scene is Scene.End) EndButtons(scene.ten.size, { onTen(scene.ten, scene.from) }, onDays)
                else MomentBar(
                    m, bd.takeIf { kind != Kind.Canvas }, vf.takeIf { kind == Kind.Canvas }, muted, buffering = LoadTiming.soundArc(p?.buffering == true, load.loaded, moving = p?.wantFrame == true), accent = tone.accent, reduced = reduced,
                    progress = { p?.progress ?: 0f }, onMute = onMute,
                    // the sheets live in the shell, under this layer: the viewer closes and the sheet opens over Home
                    onAdd = { val s = MomentOverlay.shown?.sheets; onClose(); s?.show { AddToPlaylistStep(m.track) } },
                    onPlay = { onPlay(p?.pos ?: d?.window?.start ?: 0L) },
                    onSkip = { if (it > 0) onNext() else onPrev() },
                )
            }
        }
    }
}

internal val WHO = 36.dp // under the mini player's cover

/** The story segments: one per artist, the shown one filling with its preview; [full]: it has none and stays. */
@Composable
private fun Segments(n: Int, i: Int, p: Preview?, full: Boolean, loading: Boolean) = Row(
    Modifier.fillMaxWidth().padding(horizontal = Space2.gutter).height(SEG), horizontalArrangement = Arrangement.spacedBy(Space2.xs),
) {
    repeat(n) { k ->
        // its own layer, drawn in the draw phase only: the line moves with the preview's clock (~30 a second, no shimmer:
        // 2026-12-14, the lag), never recomposing and never redrawing the panes around it
        Spacer(Modifier.weight(1f).fillMaxHeight().graphicsLayer().drawBehind {
            val f = when { k < i -> 1f; k > i -> 0f; full -> 1f; else -> p?.progress ?: 0f }
            val r = CornerRadius(size.height / 2)
            drawRoundRect(Color.White.copy(alpha = if (loading && k == i) 0.42f else 0.3f), cornerRadius = r)
            if (f > 0f) drawRoundRect(Color.White, size = Size(size.width * f, size.height), cornerRadius = r)
        })
    }
}

private val SEG = 3.dp

/**
 * The viewer's foot: the app's compact navbar row itself (BarGeometry.at(compact) and the shared [MiniPlayer]), so it reads
 * as the navbar with its mini player (2026-12-15, the user). Left, the tabs capsule's two cells: Sound and Add to playlist
 * (no Play next in Moments: 2026-12-15, the user); middle, the mini player with
 * the moment's song (tap or its Play: the whole song from here, then Now Playing; its line the preview; a swipe moves the
 * moment, never the queue); right, the search circle's slot: Like. One frost for the three over the stage ([bd]); over a
 * playing Canvas [vf]'s frost of its grabbed frames (a plain fill till the first grab or if PixelCopy fails).
 */
@Composable
private fun MomentBar(
    m: Moment, bd: Backdrop?, vf: VideoFrost?, muted: Boolean, buffering: Boolean, accent: Color, reduced: Boolean, progress: () -> Float,
    onMute: () -> Unit, onAdd: () -> Unit, onPlay: () -> Unit, onSkip: (Int) -> Unit,
) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val c = T2.c
    val corner = BarGeometry.corner(LocalScreenCorner.current.value).dp
    val oneRow = BarGeometry.oneRow(maxWidth.value, LocalDensity.current.fontScale) // narrow: the mini player over the buttons, as the navbar
    val g = BarGeometry.row(maxWidth.value, 0f, compact = oneRow, tabs = 2)
    Spacer(Modifier.height(BarGeometry.height(oneRow, song = true).dp))
    val panes: androidx.compose.ui.unit.Density.(androidx.compose.ui.geometry.Size) -> List<Pane> = {
        fun Slot.px() = androidx.compose.ui.geometry.Rect(x.dp.toPx(), y.dp.toPx(), (x + w).dp.toPx(), (y + h).dp.toPx())
        listOf(Pane(g.mini.px(), corner.toPx()), Pane(g.tabs.px(), corner.toPx()), Pane(g.search.px(), corner.toPx()))
    }
    if (bd != null) Box(Modifier.matchParentSize().glassPanes(bd, panes = panes))
    else if (vf != null) Box(Modifier.matchParentSize().videoFrost(vf, panes))
    val fill = if (bd == null && vf == null) Modifier.pane(null, corner) else Modifier
    MiniPlayer(
        m.track, { g.mini }, Modifier, true, onPlay, background = fill, cover = Modifier, openLabel = "Play ${m.track.title}",
        progress = progress, onPlay = onPlay, onSkip = onSkip, gap = BarGeometry.miniGap(maxWidth.value).dp,
    )
    // the tabs capsule's look: square icon cells inside its inset, unselected ink
    Row(Modifier.slot { g.tabs }.then(fill).padding(BarGeometry.INSET.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            IconButton2(if (muted) Icons2.SoundOff else Icons2.Volume, if (muted) "Turn sound on" else "Turn sound off", tint = if (muted) c.glassInk2 else c.text, onClick = onMute)
            // unmuted, the sound still buffering: a small arc runs round the button
            androidx.compose.animation.AnimatedVisibility(buffering, Modifier.size(Space2.touch), enter = androidx.compose.animation.fadeIn(Motion2.fade()), exit = androidx.compose.animation.fadeOut(Motion2.fade())) {
                Spinner(accent, reduced, Modifier.fillMaxSize().padding(Space2.xs))
            }
        }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { IconButton2(Icons2.AddToPlaylist, "Add to playlist", tint = c.glassInk2, onClick = onAdd) }
    }
    Box(Modifier.slot { g.search }.then(fill), contentAlignment = Alignment.Center) { LikeButton(m.track) }
}
