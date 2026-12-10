package com.wetune.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.DraggableState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.ui.semantics.customActions
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.wetune.Settings
import com.wetune.ui.Aura
import com.wetune.ui.Icon
import com.wetune.ui.Icons
import com.wetune.ui.MenuRow
import com.wetune.ui.Motion
import com.wetune.ui.Rows
import com.wetune.ui.Space
import com.wetune.ui.Sheet
import com.wetune.ui.SheetTitle
import com.wetune.ui.Txt
import com.wetune.ui.Type
import com.wetune.ui.WT
import com.wetune.ui.press
import com.wetune.ui.statusTop
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Customize (You › Look, Lyrics, Standby): one screen for Now Playing, Standby and Lyrics.
 * A large live preview of the real screen (swipe it sideways for the next surface), and every option in a frosted sheet below (it opens at
 * Half, half the screen, and drags down to Peek) with one tab per group. The preview scales with the sheet's edge
 * on every frame and is never under it. Sideways, the sheet is a side panel. Drawn over the
 * whole app (dock and mini player too), under the app's sheet.
 */
object Customize {
    var isOpen by mutableStateOf(false); private set
    var surface by mutableStateOf(CustomizeSurface.NowPlaying)
    fun open(s: CustomizeSurface = surface) { surface = s; isOpen = true }
    fun close() { isOpen = false }
}

private val PEEK = 236.dp
// room kept beside the preview for the surface switch (its name, the dots, the previous and next)
private val GUTTER = Space.xxxl
// the Standby Portrait · Landscape switch and the gap above the sheet
private val SWITCH_ROOM = Rows.target + Space.s

@Composable
fun CustomizeHost() {
    AnimatedVisibility(
        Customize.isOpen,
        enter = fadeIn(Motion.push()) + slideInHorizontally(Motion.push()) { it / 8 },
        exit = fadeOut(tween(Motion.PUSH / 2)) + slideOutHorizontally(Motion.push()) { it / 8 },
    ) { CustomizeScreen() }
}

/**
 * The sheet's top edge (px from the screen's top) and its two resting heights, [anchors] = Peek, Half (half the
 * screen, where it opens). It follows the finger; a fling settles on the nearest height ([settleTarget]). Its list
 * scrolls once it's at Half.
 */
private class CustomizeSheet(private val scope: CoroutineScope) {
    var anchors = floatArrayOf(0f, 0f); private set
    var top by mutableFloatStateOf(0f); private set
    var at by mutableIntStateOf(1); private set
    private var job: Job? = null

    fun anchor(a: FloatArray) { if (!a.contentEquals(anchors)) { anchors = a; job?.cancel(); top = a[at] } }

    fun move(d: Float) { job?.cancel(); top = (top + d).coerceIn(anchors[1], anchors[0]) }

    fun go(i: Int, v: Float = 0f) {
        at = i; job?.cancel()
        job = scope.launch { animate(top, anchors[i], v, spring(1f, 500f)) { y, _ -> top = y } }
    }

    fun settle(v: Float) = go(settleTarget(top, v, anchors), v)

    val drag = DraggableState { move(it) }

    private fun resting() = anchors.any { abs(it - top) < 1f }

    val nested = object : NestedScrollConnection {
        // up: the sheet rises to Half before the list scrolls
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.UserInput || available.y >= 0f || top <= anchors[1]) return Offset.Zero
            val old = top; move(available.y); return Offset(0f, top - old)
        }
        // down, with the list at its top: the sheet comes down
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
            val old = top; move(available.y); return Offset(0f, top - old)
        }
        override suspend fun onPreFling(available: Velocity): Velocity {
            if (resting()) return Velocity.Zero
            settle(available.y); return available
        }
    }
}

/** The resting height (index into [anchors]: top edges, px) a sheet at [top] lands on when let go at [velocity] px/s. */
internal fun settleTarget(top: Float, velocity: Float, anchors: FloatArray): Int {
    val projected = top + velocity * 0.12f // where the fling would carry it in about 120 ms
    return anchors.indices.minBy { abs(anchors[it] - projected) }
}

@Composable
private fun CustomizeScreen() {
    val c = WT.c
    val d = LocalDensity.current
    val scope = rememberCoroutineScope()
    val sheet = remember { CustomizeSheet(scope) }
    val haze = remember { HazeState() }
    val picked = remember { mutableStateMapOf<CustomizeSurface, String>() }
    val surface = Customize.surface
    val group = picked[surface]?.takeIf { it in surface.groups } ?: surface.groups.first()
    // Standby's own Portrait · Landscape switch: it follows Always open in landscape until flipped
    var standbyWide by remember { mutableStateOf(Settings.aodLandscape) }
    val standby = surface == CustomizeSurface.Standby
    val wideF = animateFloatAsState(if (standby && standbyWide) 1f else 0f, Motion.push(), label = "standbyWide")
    val status = statusTop()
    val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    BoxWithConstraints(Modifier.fillMaxSize().background(c.bg).pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }) {
        val wide = maxWidth > maxHeight
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        fun Dp.px() = with(d) { toPx() }
        // the phone's own portrait frame (this screen is the whole window, as the player is): every preview is the real
        // screen laid out at this size, then drawn small
        val pw = minOf(maxWidth, maxHeight); val ph = maxOf(maxWidth, maxHeight)
        BackHandler(Sheet.content == null) { Customize.close() }
        Box(Modifier.fillMaxSize().hazeSource(haze)) { Aura() }
        val below = if (standby) (SWITCH_ROOM + Space.xs).px() else Space.l.px()
        // the sheet and the side panel meet the screen's edge: its own corners
        val screenR = with(d) { sheetRadiusPx(0.dp).toDp() }
        val glass = com.wetune.ui.frostStyle() // the one Surfaces recipe, like the app's other sheets
        if (!wide) {
            val previewTop = (status + Rows.one + Space.s).px()
            // Half: half the screen, where it opens; Peek gives the preview more room
            val halfTop = h * 0.5f
            val peekTop = maxOf(h - PEEK.px(), halfTop + 96.dp.px())
            remember(peekTop, halfTop) { sheet.anchor(floatArrayOf(peekTop, halfTop)) }
            // the preview fills the room above the sheet's edge, read on every frame as the sheet moves
            val rect = { fw: Float, fh: Float -> fitIn(Rect(GUTTER.px(), previewTop, w - GUTTER.px(), sheet.top - below), fw, fh) }
            TopBar(surface, Modifier.padding(top = status))
            if (standby) OrientationSwitch(standbyWide, { standbyWide = it }, Modifier.offset { IntOffset(0, (sheet.top - SWITCH_ROOM.px()).roundToInt()) })
            // the sheet: as tall as at Half, slid down to its edge
            Column(
                Modifier.offset { IntOffset(0, sheet.top.roundToInt()) }.fillMaxWidth().height(with(d) { (h - halfTop).toDp() })
                    .clip(RoundedCornerShape(topStart = screenR, topEnd = screenR)).hazeEffect(haze, glass),
            ) {
                Column(Modifier.fillMaxWidth().draggable(sheet.drag, Orientation.Vertical, onDragStopped = { sheet.settle(it) })) {
                    Box(Modifier.padding(top = Space.s).align(Alignment.CenterHorizontally).size(36.dp, 5.dp).background(c.onTertiary.copy(alpha = 0.5f), CircleShape))
                    SlidingTabs(surface.groups, surface.groups.indexOf(group), { picked[surface] = surface.groups[it] }, Modifier.padding(top = Space.m, bottom = Space.xs).padding(horizontal = Space.l))
                }
                Options(surface, group, Modifier.weight(1f).nestedScroll(sheet.nested), nav)
            }
            SwipePreviews(surface, pw, ph, wideF, rect)
        } else {
            // sideways: the title beside Back, the preview on the left 60 %, the options in a side panel
            val panelX = w * 0.6f
            val previewTop = (status + Rows.one + Space.xs).px()
            val rect = { fw: Float, fh: Float -> fitIn(Rect(GUTTER.px(), previewTop, panelX - GUTTER.px(), h - Space.l.px() - (if (standby) SWITCH_ROOM.px() else 0f)), fw, fh) }
            Row(Modifier.padding(top = status).width(with(d) { panelX.toDp() }).height(Rows.one).padding(start = Space.xs, end = Space.m), verticalAlignment = Alignment.CenterVertically) {
                BackButton()
                Txt("Customize", Type.title, Modifier.weight(1f))
                ResetButton(surface)
            }
            if (standby) OrientationSwitch(standbyWide, { standbyWide = it }, Modifier.width(with(d) { panelX.toDp() }).offset { IntOffset(0, (h - SWITCH_ROOM.px()).roundToInt()) })
            Column(
                Modifier.offset { IntOffset(panelX.roundToInt(), 0) }.width(with(d) { (w - panelX).toDp() }).fillMaxHeight()
                    .clip(RoundedCornerShape(topStart = screenR, bottomStart = screenR)).hazeEffect(haze, glass).padding(top = status + Space.s),
            ) {
                SlidingTabs(surface.groups, surface.groups.indexOf(group), { picked[surface] = surface.groups[it] }, Modifier.padding(bottom = Space.xs).padding(horizontal = Space.l))
                Options(surface, group, Modifier.weight(1f), nav)
            }
            SwipePreviews(surface, pw, ph, wideF, rect)
        }
    }
}

/** The largest [fw] × [fh] rect that fits in [area], centred. */
private fun fitIn(area: Rect, fw: Float, fh: Float): Rect {
    val s = minOf(area.width / fw, area.height / fh).coerceAtLeast(0.01f)
    val cx = area.center.x; val cy = area.center.y
    return Rect(cx - fw * s / 2f, cy - fh * s / 2f, cx + fw * s / 2f, cy + fh * s / 2f)
}

@Composable
private fun BackButton() = Box(Modifier.size(Rows.target).press("Back") { Customize.close() }, contentAlignment = Alignment.Center) { Icon(Icons.Back, WT.c.on, 20.dp) }

@Composable
private fun ResetButton(surface: CustomizeSurface) {
    val c = WT.c
    Box(
        Modifier.height(Rows.target).press("Reset ${surface.label}", shape = com.wetune.ui.Radius.Control) {
            Sheet.show {
                SheetTitle("Reset ${surface.label}?")
                Txt("Every ${surface.label} option goes back to how WeTune comes.", Type.sub, Modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = Space.xs), color = WT.c.onSecondary, lines = 3)
                MenuRow(Icons.Reset, "Reset ${surface.label}") {
                    Settings.reset(surface.keys)
                    if (surface == CustomizeSurface.Lyrics) com.wetune.Lyrics.clearCache()
                }
            }
        }.padding(horizontal = Space.s),
        contentAlignment = Alignment.Center,
    ) { Txt("Reset", Type.body, color = c.onSecondary) }
}

@Composable
private fun TopBar(surface: CustomizeSurface, modifier: Modifier) =
    Row(modifier.fillMaxWidth().height(Rows.one).padding(start = Space.xs, end = Space.m), verticalAlignment = Alignment.CenterVertically) {
        BackButton()
        Txt("Customize", Type.title, Modifier.weight(1f))
        ResetButton(surface)
    }

/**
 * The groups as one segmented capsule (the look the surface tabs had): the picked one solid, its pill gliding between
 * them. Equal segments across the row; when they'd be narrower than 96 dp the capsule keeps 96 dp each and scrolls.
 */
@Composable
private fun SlidingTabs(labels: List<String>, current: Int, onPick: (Int) -> Unit, modifier: Modifier) {
    val c = WT.c
    val pick = chipColors()
    val at = animateFloatAsState(current.toFloat(), Motion.tab, label = "tab")
    val n = labels.size.coerceAtLeast(1)
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val segW = maxOf((maxWidth - Space.s) / n, 96.dp)
        Row(
            Modifier.horizontalScroll(rememberScrollState()).width(segW * n + Space.s).height(Rows.target).clip(com.wetune.ui.Radius.Control).background(com.wetune.ui.glassFill()).drawBehind {
                val pad = Space.xs.toPx(); val sw = (size.width - 2 * pad) / n; val sh = size.height - 2 * pad
                translate(pad + sw * at.value, pad) { drawOutline(com.wetune.ui.Radius.Small.createOutline(Size(sw, sh), layoutDirection, this), pick.first) } // 14 − 4 → 10
            }.padding(Space.xs),
        ) {
            labels.forEachIndexed { i, label ->
                val on = i == current
                val ink by animateColorAsState(if (on) pick.second else c.on, Motion.small(), label = "tabInk")
                Box(
                    Modifier.weight(1f).fillMaxHeight().semantics { selected = on }.press(label + if (on) ", chosen" else "", shape = com.wetune.ui.Radius.Small) { onPick(i) },
                    contentAlignment = Alignment.Center,
                ) { Txt(label, Type.sub.copy(fontWeight = FontWeight.Medium, textAlign = TextAlign.Center), color = ink) }
            }
        }
    }
}

/** The picked group's options, each group with its own scroll, crossfading on a change. */
@Composable
private fun Options(surface: CustomizeSurface, group: String, modifier: Modifier, nav: Dp) {
    Crossfade(surface to group, modifier, Motion.small(), label = "options") { (s, g) ->
        // the groups sit on the sheet: they step off its frost, not the page
        androidx.compose.runtime.CompositionLocalProvider(com.wetune.ui.LocalSurfaceBase provides com.wetune.ui.frostBase()) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = Space.xs, bottom = nav + Space.xl)) { CustomizeGroup(s, g) }
        }
    }
}

/** Standby's preview: Portrait · Landscape, centred. */
@Composable
private fun OrientationSwitch(wide: Boolean, set: (Boolean) -> Unit, modifier: Modifier) {
    val c = WT.c
    val pick = chipColors()
    Box(modifier.fillMaxWidth().wrapContentWidth()) {
        Row(Modifier.height(Rows.target).clip(com.wetune.ui.Radius.Control).background(com.wetune.ui.glassFill()).padding(Space.xs), horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
            listOf(false to "Portrait", true to "Landscape").forEach { (k, label) ->
                val on = k == wide
                val bg by animateColorAsState(if (on) pick.first else Color.Transparent, Motion.small(), label = "orient")
                val ink by animateColorAsState(if (on) pick.second else c.on, Motion.small(), label = "orientInk")
                Box(
                    Modifier.fillMaxHeight().clip(com.wetune.ui.Radius.Small).drawBehind { drawRect(bg) }.semantics { selected = on }
                        .press("$label preview", shape = com.wetune.ui.Radius.Small) { set(k) }.padding(horizontal = Space.l),
                    contentAlignment = Alignment.Center,
                ) { Txt(label, Type.sub.copy(fontWeight = FontWeight.Medium), color = ink) }
            }
        }
    }
}

/**
 * The live previews, swiped sideways between the surfaces: the current one, and while a swipe moves it the neighbour
 * coming in beside it (smaller and dimmed until it lands, the leaving one the same in reverse). Only the preview's own area
 * takes the swipe, so the sheet's tile rows never fight it; past a third of its width or on a flick it lands on the
 * neighbour, otherwise it springs back. Nothing sits on the preview: the surface's name runs up beside its top-left, the
 * dots beside its top-right, the previous and next surfaces (tap to switch) beside its bottom corners.
 */
@Composable
private fun SwipePreviews(surface: CustomizeSurface, pw: Dp, ph: Dp, wideF: State<Float>, rect: (Float, Float) -> Rect) {
    val d = LocalDensity.current
    val scope = rememberCoroutineScope()
    val swipe = remember { androidx.compose.animation.core.Animatable(0f) }
    val all = CustomizeSurface.entries
    val pwPx = with(d) { pw.toPx() }; val phPx = with(d) { ph.toPx() }
    val flat = remember { mutableFloatStateOf(0f) }
    fun wideOf(s: CustomizeSurface): State<Float> = if (s == CustomizeSurface.Standby) wideF else flat
    fun rectOf(s: CustomizeSurface) = wideOf(s).value.let { f -> rect(lerp(pwPx, phPx, f), lerp(phPx, pwPx, f)) }
    val gap = with(d) { Space.xl.toPx() }
    val span = { rectOf(surface).width + gap }
    // both neighbours stay composed (ready before a swipe starts); each is placed, so drawn, only while the swipe moves
    // toward it (finger left: the next one), read in the placement, never recomposing
    listOfNotNull(all.getOrNull(surface.ordinal - 1), surface, all.getOrNull(surface.ordinal + 1)).forEach { s ->
        val step = s.ordinal - surface.ordinal
        androidx.compose.runtime.key(s) {
            Preview(s, pw, ph, wideOf(s), rect, { swipe.value + step * span() }, span) {
                step == 0 || (step == 1 && swipe.value < 0f) || (step == -1 && swipe.value > 0f)
            }
        }
    }
    fun land(v: Float) {
        val dx = swipe.value
        val step = if (dx < 0f) 1 else -1
        val target = all.getOrNull(surface.ordinal + step)
        val flick = abs(v) > with(d) { 500.dp.toPx() } && kotlin.math.sign(v) == kotlin.math.sign(dx) && abs(dx) > with(d) { 16.dp.toPx() }
        scope.launch {
            if (dx != 0f && target != null && (abs(dx) > span() / 3f || flick)) {
                swipe.animateTo(-step * span(), spring(1f, 420f), initialVelocity = v)
                Customize.surface = target; swipe.snapTo(0f)
            } else swipe.animateTo(0f, spring(0.8f, 500f), initialVelocity = v)
        }
    }
    val prev = all.getOrNull(surface.ordinal - 1); val next = all.getOrNull(surface.ordinal + 1)
    // the swipe area: exactly the current preview
    Box(
        Modifier.layout { m, cs ->
            val r = rectOf(surface)
            val p = m.measure(Constraints.fixed(r.width.roundToInt().coerceAtLeast(1), r.height.roundToInt().coerceAtLeast(1)))
            layout(cs.maxWidth, cs.maxHeight) { p.place(r.left.roundToInt(), r.top.roundToInt()) }
        }.semantics {
            contentDescription = "${surface.label} preview, ${surface.ordinal + 1} of ${all.size}. Swipe left or right for the other screens"
            customActions = listOfNotNull(
                next?.let { androidx.compose.ui.semantics.CustomAccessibilityAction("Show ${it.label}") { Customize.surface = it; true } },
                prev?.let { androidx.compose.ui.semantics.CustomAccessibilityAction("Show ${it.label}") { Customize.surface = it; true } },
            )
        }.pointerInput(surface) {
            val tracker = androidx.compose.ui.input.pointer.util.VelocityTracker()
            detectHorizontalDragGestures(
                onDragStart = { tracker.resetTracking() },
                onDragEnd = { land(tracker.calculateVelocity().x) },
                onDragCancel = { scope.launch { swipe.animateTo(0f, spring(0.8f, 500f)) } },
            ) { ch, dx ->
                ch.consume()
                val before = swipe.value
                // no surface that way: it gives a little, never lands
                val to = before + if (all.getOrNull(surface.ordinal + if (before + dx < 0f) 1 else -1) == null) dx * 0.35f else dx
                tracker.addPosition(ch.uptimeMillis, Offset(to, 0f))
                scope.launch { swipe.snapTo(to) }
            }
        },
    )
    // beside the preview, never on it: they follow its edges on every frame (sheet, scale) and fade while it's swiped
    val c = WT.c
    val here = { rectOf(surface) }
    val fade = { (1f - abs(swipe.value) / span() * 3f).coerceIn(0f, 1f) }
    val edge = with(d) { Space.xs.toPx() }
    // the name reading up the left edge from its top; the dots down the right edge from its top
    Beside(here, fade, { r, w, _ -> Offset(r.left - edge - w, r.top) }, Modifier.clearAndSetSemantics {}) {
        Box(Modifier.width(40.dp), contentAlignment = Alignment.TopCenter) {
            Txt(surface.label, Type.caption, Modifier.upright(), color = c.on)
        }
    }
    Beside(here, fade, { r, _, _ -> Offset(r.right + edge, r.top) }, Modifier.clearAndSetSemantics {}) {
        Column(Modifier.width(40.dp).padding(top = Space.xs), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            all.forEach { s -> Box(Modifier.size(5.dp).background(c.on.copy(alpha = if (s == surface) 1f else 0.3f), CircleShape)) }
        }
    }
    // the previous one by the bottom-left corner, the next one by the bottom-right: tap to switch
    prev?.let { s -> Beside(here, fade, { r, w, h -> Offset(r.left - edge - w, r.bottom - h) }) { SurfaceStep(s, next = false) } }
    next?.let { s -> Beside(here, fade, { r, _, h -> Offset(r.right + edge, r.bottom - h) }) { SurfaceStep(s, next = true) } }
}

/** [content] placed by [at] (from the preview's [rect], px, and its own size) at alpha [alpha], both read every frame. */
@Composable
private fun Beside(rect: () -> Rect, alpha: () -> Float, at: (Rect, Float, Float) -> Offset, modifier: Modifier = Modifier, content: @Composable () -> Unit) = Box(
    modifier.layout { m, cs ->
        val p = m.measure(Constraints())
        layout(cs.maxWidth, cs.maxHeight) {
            val o = at(rect(), p.width.toFloat(), p.height.toFloat())
            p.placeWithLayer(o.x.roundToInt(), o.y.roundToInt()) { this.alpha = alpha() }
        }
    },
) { content() }

/** Another surface beside the preview: a chevron and its name reading up, 40 dp wide; tapping shows it. */
@Composable
private fun SurfaceStep(s: CustomizeSurface, next: Boolean) {
    val c = WT.c
    Column(
        Modifier.width(40.dp).press("Show ${s.label}", shape = com.wetune.ui.Radius.Control) { Customize.surface = s }.padding(vertical = Space.m),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space.s),
    ) {
        Txt(s.label, Type.caption, Modifier.upright(), color = c.onSecondary)
        Box(Modifier.graphicsLayer { rotationZ = if (next) 0f else 180f }) { Icon(Icons.Chevron, c.onSecondary, 14.dp) }
    }
}

/** Turned a quarter left, reading bottom to top, taking the turned size. */
private fun Modifier.upright() = layout { m, _ ->
    val p = m.measure(Constraints())
    layout(p.height, p.width) { p.placeWithLayer((p.height - p.width) / 2, (p.width - p.height) / 2) { rotationZ = -90f } }
}

/**
 * One live preview: the real screen of [surface] laid out at the phone's own size ([pw] × [ph]; Standby turns it sideways
 * by [wideF]) and density, so its layout, insets and px are exactly the phone's; then moved and scaled in the draw phase to
 * [rect] (px, for the frame's px size) shifted by [dx] (a swipe; it shrinks and dims as it moves a [span] away), so
 * following the sheet or the finger never lays it out again. Placed (so drawn) only while [shown]. It takes no touches.
 */
@Composable
private fun Preview(surface: CustomizeSurface, pw: Dp, ph: Dp, wideF: State<Float>, rect: (Float, Float) -> Rect, dx: () -> Float, span: () -> Float, shown: () -> Boolean) {
    val d = LocalDensity.current
    val pwPx = with(d) { pw.toPx() }; val phPx = with(d) { ph.toPx() }
    Box(
        Modifier.layout { m, cs ->
            val fw = lerp(pwPx, phPx, wideF.value); val fh = lerp(phPx, pwPx, wideF.value)
            val p = m.measure(Constraints.fixed(fw.roundToInt().coerceAtLeast(1), fh.roundToInt().coerceAtLeast(1)))
            layout(cs.maxWidth, cs.maxHeight) {
                if (shown()) p.placeWithLayer(0, 0) {
                    val r = rect(fw, fh)
                    val off = dx(); val f = (1f - abs(off) / span().coerceAtLeast(1f)).coerceIn(0f, 1f); val k = 0.9f + 0.1f * f
                    val s = r.width / fw * k
                    transformOrigin = TransformOrigin(0f, 0f); scaleX = s; scaleY = s
                    translationX = r.left + off + r.width * (1f - k) / 2f; translationY = r.top + r.height * (1f - k) / 2f
                    alpha = 0.5f + 0.5f * f
                }
            }
        },
    ) {
        // the phone drawn small: the screen's own corners (it is laid out at the phone's size, then scaled)
        val screenR = with(d) { sheetRadiusPx(0.dp).toDp() }
        Box(Modifier.fillMaxSize().clip(RoundedCornerShape(screenR)).background(Color.Black).clearAndSetSemantics {}) {
            val t = sampleTrack()
            when (surface) {
                CustomizeSurface.NowPlaying -> PlayerPreview(t)
                CustomizeSurface.Standby -> {
                    AlwaysOnScreen(t)
                    // Low power dims the real screen to 10 % brightness: the preview dims instead
                    val dim by animateFloatAsState(if (Settings.aodLowPower) 0.55f else 0f, Motion.small(), label = "lowPower")
                    Box(Modifier.fillMaxSize().graphicsLayer { alpha = dim }.background(Color.Black))
                }
                CustomizeSurface.Lyrics -> PlayerPreview(t, NowPlaying.Panel.Lyrics)
            }
        }
        // on top: the preview's real buttons take no touch
        Box(Modifier.matchParentSize().pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } })
    }
}
