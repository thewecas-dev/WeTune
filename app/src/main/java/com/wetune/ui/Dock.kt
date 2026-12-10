package com.wetune.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.runtime.Composable
import kotlinx.coroutines.launch
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.util.lerp
import com.wetune.Playback
import com.wetune.rememberPosition
import com.wetune.ui.player.NowPlaying
import com.wetune.ui.player.sheetDrag
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The navbar. Upright: a vertical frosted rail of the four tabs (22 dp continuous corners) at the right edge, standing
 * on the right end of the lid (the mini player: Now Playing's own top edge, full width at the bottom) and riding it when
 * Now Playing opens ([Parallax]); scrolling down ≥ 48dp folds it into the lid's far-right button (no song: into one
 * floating squircle button), scrolling up or tapping that button unfolds it. Sideways the tabs and the mini player share
 * one row. One instance, at the app root.
 */
object Dock {
    var folded by mutableStateOf(false)
    /** Home's "Continue where you left off" card is on screen: it stands in for the mini player, which steps aside. */
    var continueShown by mutableStateOf(false)
    private var down = 0f

    /** Watches every page's scrolling: down folds, up (or reaching the top) unfolds ([RailRule.step]). */
    val scroll = object : NestedScrollConnection {
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            val (f, d) = RailRule.step(folded, down, consumed.y, available.y, FOLD_PX)
            folded = f; down = d
            return Offset.Zero
        }
    }
    var FOLD_PX = 140f // 48dp, set from density at first composition

    /** The navbar button (the lid's far right, or the folded rail): shows the tabs, or tucks them away. */
    fun toggle() { folded = RailRule.tap(folded) }

    /** Space a page leaves at its bottom so its last row clears the dock (upright and playing: the lid, and the folded rail's button on it). */
    @Composable
    fun bottomPadding(playing: Boolean): Dp {
        if (com.wetune.ui.player.isWide()) return 92.dp // sideways: one row
        // upright the expanded rail floats over the right edge; scrolled to the end it has folded, so this clears what's left
        val nav = with(LocalDensity.current) { WindowInsets.navigationBars.getBottom(this).toDp() }
        return nav + Space.xl + if (playing) LID_H else RAIL_W + BOTTOM
    }

    /** The lid's top edge (px) on a screen [h] px tall: how far Now Playing travels, so a drag follows the finger 1:1. */
    /** The lid's height (its content row), on Home and at the top of a page. */
    val lidH: Dp get() = LID_H

    fun lidTop(h: Float, navBottom: Int, d: androidx.compose.ui.unit.Density): Float = h - navBottom - with(d) { LID_H.toPx() }

    /** The lid's content (cover, title, play) in Now Playing's own coordinates: its top [LID_H], above the gesture inset. */
    fun lidSlot(w: Int, d: androidx.compose.ui.unit.Density) = with(d) { androidx.compose.ui.geometry.Rect(Space.s.toPx(), 0f, w - Space.s.toPx(), LID_H.toPx()) }

    /** How folded the dock is (0..1, animated by [DockHost]); read in layout by the player, whose mini player sits in [miniSlot]. */
    var fold: androidx.compose.runtime.State<Float> = androidx.compose.runtime.mutableFloatStateOf(0f)

    /**
     * Sideways only: the mini player's slot beside the tabs in the one bottom row (root coordinates, px), beside the
     * folded tab button at [f] = 1. The player (NowPlayingLayer) is the one surface drawn there. (Upright the mini player
     * is the lid, [lidSlot].)
     */
    fun miniSlot(w: Int, h: Int, f: Float, navBottom: Int, d: androidx.compose.ui.unit.Density): androidx.compose.ui.geometry.Rect = with(d) {
        val bottom = BOTTOM.roundToPx() + navBottom
        val miniH = MINI_H.roundToPx(); val gap = GAP.roundToPx()
        val gw = wideGroupW(w.toDp()).roundToPx(); val wx0 = (w - gw) / 2
        val x = lerp((wx0 + wideCapW(w.toDp()).roundToPx() + gap).toFloat(), (wx0 + miniH + Space.s.roundToPx()).toFloat(), f).roundToInt()
        val y = h - bottom - miniH
        androidx.compose.ui.geometry.Rect(x.toFloat(), y.toFloat(), (wx0 + gw).toFloat(), (y + miniH).toFloat())
    }
}

/** The rail's pure rules (no state), for [Dock] and its tests. */
object RailRule {
    /**
     * One scroll step: [consumed] / [available] are the page's scroll (y, px; negative = toward the end). Scrolling
     * down more than [foldPx] in a row folds; scrolling up (past 6 px) or pulling at the top unfolds. Returns
     * (folded, distance scrolled down so far).
     */
    fun step(folded: Boolean, down: Float, consumed: Float, available: Float, foldPx: Float): Pair<Boolean, Float> = when {
        consumed < 0f -> (folded || down - consumed > foldPx) to down - consumed
        consumed > 0f || available > 0f -> (folded && consumed <= 6f && available <= 0f) to 0f
        else -> folded to down
    }

    /** The navbar button: folded shows the tabs, shown tucks them away. */
    fun tap(folded: Boolean) = !folded

    /** What the lid's navbar button shows: a down arrow while the rail is out (tap tucks it away), else the current tab. */
    fun showsArrow(folded: Boolean) = !folded
}

private val SIDE = Space.m
// upright: the rail, 4 tabs of 48 dp with 4 dp between and around, 8 dp in from the right edge (the lid's own inset)
private val RAIL_W = Rows.target + Space.xs * 2
private val RAIL_H = Rows.target * 4 + Space.xs * 5
// the tabs and the mini player never grow past this, centred on wide screens: four tabs then top out near 76dp each
// (the selected one 1.8× that, ≈ 137dp) instead of stretching with tablets and landscape
private val MAX_W = 400.dp
private val BOTTOM = Space.m
private val NAV_H = 56.dp
private val MINI_H = 60.dp
private val GAP = Space.m
// upright: the lid (the mini player, full width at the bottom) is this tall above the gesture inset; the navbar sits LID_GAP above it
private val LID_H = 64.dp
private val LID_GAP = Space.s
// Sideways (landscape): the tabs and the mini player share one row at the bottom instead of stacking, so pages keep
// their height. The row stays clear of a side navigation bar or camera cutout (56 dp each side).
private fun wideGroupW(w: Dp) = minOf(w - 112.dp, 812.dp)
private fun wideCapW(w: Dp) = minOf(380.dp, wideGroupW(w) * 0.46f)

@Composable
fun DockHost() {
    val c = WT.c
    val density = LocalDensity.current
    Dock.FOLD_PX = with(density) { 48.dp.toPx() }
    val playing = Playback.current != null
    val wide = com.wetune.ui.player.isWide()
    // sideways the capsule folds only beside a mini player; upright the rail folds with or without one
    val foldState = animateFloatAsState(if (Dock.folded && (playing || !wide)) 1f else 0f, Motion.fold(), label = "fold")
    Dock.fold = foldState
    val fold by foldState
    val navInset = WindowInsets.navigationBars
    // upright: the lid rises under the navbar as a song loads (and the navbar with it); the only time it moves at rest
    val lidInState = animateFloatAsState(if (playing) 1f else 0f, Motion.fold(), label = "lid")
    val lidIn by lidInState
    if (!wide) { RailHost(playing, lidInState, foldState); return }

    // the mini player (upright the lid below the capsule, sideways beside it) is the player itself, drawn by
    // NowPlayingLayer: the dock lays out only the capsule
    Layout(
        modifier = Modifier.fillMaxSize(),
        content = { TabCapsule(foldProvider = { fold }) },
    ) { measurables, constraints ->
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val wide = w > h
        val navBottom = navInset.getBottom(this)
        val side = SIDE.roundToPx()
        val bottom = navBottom + (if (wide) BOTTOM.toPx() else lerp(BOTTOM.toPx(), (LID_H + LID_GAP).toPx(), lidIn)).roundToInt()
        val navH = NAV_H.roundToPx(); val miniH = MINI_H.roundToPx()
        val f = fold
        // one centred column for both: the screen width less the sides, at most MAX_W
        val groupW = minOf(w - 2 * side, MAX_W.roundToPx()); val x0 = (w - groupW) / 2
        // sideways: the capsule starts the row the mini player ends, centred on its height
        val restW = if (wide) wideCapW(w.toDp()).roundToPx() else groupW
        val capX = if (wide) (w - wideGroupW(w.toDp()).roundToPx()) / 2 else x0
        // capsule: full width × 56 at rest → 60 × 60 circle when folded
        val capW = lerp(restW.toFloat(), miniH.toFloat(), f).roundToInt()
        val capH = lerp(navH.toFloat(), miniH.toFloat(), f).roundToInt()
        val cap = measurables[0].measure(Constraints.fixed(capW, capH))
        // upright it rides the lid while Now Playing opens (a layer move: nothing re-laid out per frame)
        val span = Dock.lidTop(h.toFloat(), navBottom, this)
        layout(w, h) {
            cap.placeWithLayer(capX, h - bottom - capH - (if (wide) (miniH - capH) / 2 else 0)) {
                translationY = if (wide || !playing) 0f else com.wetune.ui.player.Parallax.dock(span, NowPlaying.roomP)
            }
        }
    }
}

/** Upright: the rail at the right edge, its bottom [LID_GAP] above the lid (no song: [BOTTOM] above the navigation bar). */
@Composable
private fun RailHost(playing: Boolean, lidIn: androidx.compose.runtime.State<Float>, fold: androidx.compose.runtime.State<Float>) {
    val navInset = WindowInsets.navigationBars
    Layout(modifier = Modifier.fillMaxSize(), content = { Rail(fold, playing) }) { ms, cs ->
        val w = cs.maxWidth; val h = cs.maxHeight
        val navBottom = navInset.getBottom(this)
        val rail = ms[0].measure(Constraints.fixed(RAIL_W.roundToPx(), RAIL_H.roundToPx()))
        val bottom = navBottom + lerp(BOTTOM.toPx(), (LID_H + LID_GAP).toPx(), lidIn.value).roundToInt()
        val span = Dock.lidTop(h.toFloat(), navBottom, this)
        layout(w, h) {
            // it rides the lid while Now Playing opens (a layer move: nothing re-laid out per frame)
            rail.placeWithLayer(w - Space.s.roundToPx() - rail.width, h - bottom - rail.height) {
                translationY = if (playing) com.wetune.ui.player.Parallax.dock(span, NowPlaying.roomP) else 0f
            }
        }
    }
}

/**
 * The vertical rail: the four tabs under ONE sliding 18 dp squircle. Folding (draw phase only) its clip closes from the
 * top down to its bottom cell, which shows the current tab; with a song that cell slides on down behind the lid, into
 * the lid's own navbar button (NowPlayingLayer), so the rail ends as that button.
 */
@Composable
private fun Rail(fold: androidx.compose.runtime.State<Float>, playing: Boolean) {
    val c = WT.c
    // its frost is frozen while Now Playing moves or shows (as the capsule's): no re-blur per frame of the move
    val still = androidx.compose.ui.graphics.rememberGraphicsLayer()
    var frozen by remember { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    val moving by remember { androidx.compose.runtime.derivedStateOf { NowPlaying.progress.value > 0f } }
    LaunchedEffect(moving) { frozen = if (moving) runCatching { still.toImageBitmap() }.getOrNull() else null }
    val tabsOn by remember { androidx.compose.runtime.derivedStateOf { fold.value < 0.99f } }
    val faceOn by remember { androidx.compose.runtime.derivedStateOf { fold.value > 0.01f } }
    val p = animateFloatAsState(Tab.entries.indexOf(Nav.tab).toFloat(), Motion.tab, label = "tabs")
    Box(Modifier.fillMaxSize().graphicsLayer {
        val k = fold.value
        val top = (size.height - size.width) * k
        val r = Radius.container.toPx()
        shape = androidx.compose.foundation.shape.GenericShape { s, _ -> addSquircle(androidx.compose.ui.geometry.Rect(0f, top, s.width, s.height), r) }
        clip = true
        // the folded cell's centre onto the lid button's: LID_GAP, half the cell, half the lid
        translationY = if (playing) k * (LID_GAP + RAIL_W / 2 + LID_H / 2).toPx() else 0f
    }.drawWithContent {
        val img = frozen
        if (img != null && img.width == size.width.roundToInt() && img.height == size.height.roundToInt()) drawImage(img)
        else { still.record { this@drawWithContent.drawContent() }; drawLayer(still) }
    }.frost(Radius.Container)) {
        if (tabsOn) Column(
            Modifier.fillMaxSize().graphicsLayer { alpha = (1f - fold.value * 1.8f).coerceIn(0f, 1f) }.drawBehind {
                val cell = Rows.target.toPx(); val pad = Space.xs.toPx()
                translate(pad, pad + (cell + pad) * p.value) { drawOutline(TAB_SHAPE.createOutline(Size(cell, cell), layoutDirection, this), c.primary) }
            }.padding(Space.xs),
            verticalArrangement = Arrangement.spacedBy(Space.xs),
        ) { Tab.entries.forEachIndexed { i, t -> RailCell(t) { (1f - abs(p.value - i)).coerceIn(0f, 1f) } } }
        if (faceOn) Box(
            Modifier.align(Alignment.BottomCenter).size(RAIL_W).graphicsLayer { alpha = (fold.value * 1.8f - 0.8f).coerceIn(0f, 1f) }
                .press("Tabs, current: ${Nav.tab.label}. Show all tabs", shape = Radius.Container) { Dock.toggle() },
            contentAlignment = Alignment.Center,
        ) { Box(Modifier.size(Rows.target).background(c.primary, TAB_SHAPE), contentAlignment = Alignment.Center) { Icon(Nav.tab.ic, c.onPrimary, 22.dp) } }
    }
}

/** One tab on the rail: its icon, grey → the highlight's ink as the squircle arrives ([on] 0…1). */
@Composable
private fun RailCell(t: Tab, on: () -> Float) {
    val c = WT.c
    Box(
        Modifier.size(Rows.target).press(t.label, scale = 0.94f, shape = TAB_SHAPE) { Nav.select(t) }
            .semantics { role = androidx.compose.ui.semantics.Role.Tab; selected = Nav.tab == t },
        contentAlignment = Alignment.Center,
    ) {
        Icon(t.ic, if (c.dark) Color.White.copy(alpha = 0.78f) else Color(0xFF8E8E93), 21.dp, Modifier.graphicsLayer { alpha = 1f - on() })
        Icon(t.ic, c.onPrimary, 21.dp, Modifier.graphicsLayer { alpha = on() })
    }
}

@Composable
private fun TabCapsule(foldProvider: () -> Float) {
    val c = WT.c
    val fold = foldProvider()
    // its frost is frozen while Now Playing moves or shows: a still copy of it, taken as it starts, so the blur isn't
    // recomputed each frame of the move (the first frame or two are live while the copy is taken)
    val still = androidx.compose.ui.graphics.rememberGraphicsLayer()
    var frozen by remember { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    val moving by remember { androidx.compose.runtime.derivedStateOf { NowPlaying.progress.value > 0f } }
    LaunchedEffect(moving) { frozen = if (moving) runCatching { still.toImageBitmap() }.getOrNull() else null }
    Box(Modifier.drawWithContent {
        val img = frozen
        if (img != null && img.width == size.width.roundToInt() && img.height == size.height.roundToInt()) drawImage(img)
        else { still.record { this@drawWithContent.drawContent() }; drawLayer(still) }
    }.frost(Radius.Container)) { // the dock: a 22 dp continuous bar (folded: a 60 dp squircle)
        // the four tabs, laid out at full width so folding clips them instead of squeezing them
        if (fold < 0.99f) TabRow(
            Modifier.fillMaxHeight().wrapContentWidth(Alignment.Start, unbounded = true).requiredWidth(capsuleRestW()) // the capsule's own resting width
                .graphicsLayer { alpha = (1f - foldProvider() * 1.8f).coerceIn(0f, 1f) }.padding(Space.xs),
        )
        if (fold > 0.01f) Box(
            Modifier.fillMaxSize().graphicsLayer { alpha = (foldProvider() * 1.8f - 0.8f).coerceIn(0f, 1f) }
                .press("Tabs, current: ${Nav.tab.label}. Show all tabs", shape = Radius.Container) { Dock.folded = false },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(Rows.target).background(c.primary, TAB_SHAPE), contentAlignment = Alignment.Center) { Icon(Nav.tab.ic, c.onPrimary, 22.dp) }
        }
    }
}

@Composable
private fun WidthOfScreen(): Dp = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp

/** The tab capsule's resting width: the dock's column (sideways: its share of the one row). */
@Composable
private fun capsuleRestW(): Dp = if (com.wetune.ui.player.isWide()) wideCapW(WidthOfScreen()) else minOf(WidthOfScreen() - SIDE * 2, MAX_W)

/**
 * The four tabs and ONE white 18 dp squircle that slides between them. Everything follows a single animated value, the
 * selected index as a float: tab widths, the pill's position and width, and each label's fade all come from it,
 * so they move together. Read only during layout and draw: switching tabs relayouts, never recomposes.
 */
@Composable
private fun TabRow(modifier: Modifier) {
    val c = WT.c
    val p = animateFloatAsState(Tab.entries.indexOf(Nav.tab).toFloat(), Motion.tab, label = "tabs")
    val gap = Space.xs
    val geo = remember { TabGeometry() }
    Layout(
        modifier = modifier.drawBehind {
            geo.update(size.width, p.value, gap.toPx())
            // the spring settles with a little give: past either end it carries on along the nearest pair of tabs
            val i = kotlin.math.floor(p.value).toInt().coerceIn(0, 2); val j = i + 1; val f = p.value - i
            val left = lerp(geo.left[i], geo.left[j], f)
            val width = lerp(geo.width[i], geo.width[j], f)
            translate(left, 0f) { drawOutline(TAB_SHAPE.createOutline(Size(width, size.height), layoutDirection, this), c.primary) }
        },
        content = { Tab.entries.forEachIndexed { i, t -> TabItem(t) { (1f - abs(p.value - i)).coerceIn(0f, 1f) } } },
    ) { ms, cons ->
        geo.update(cons.maxWidth.toFloat(), p.value, gap.toPx())
        val placeables = ms.mapIndexed { i, m -> m.measure(Constraints.fixed(geo.width[i].roundToInt(), cons.maxHeight)) }
        layout(cons.maxWidth, cons.maxHeight) { placeables.forEachIndexed { i, pl -> pl.place(geo.left[i].roundToInt(), 0) } }
    }
}

/** Tab widths at fractional selection [p]: the selected tab is 1.8× as wide, blending between neighbours. */
private class TabGeometry {
    val left = FloatArray(4)
    val width = FloatArray(4)
    fun update(total: Float, p: Float, gap: Float) {
        val weights = FloatArray(4) { 1f + 0.8f * (1f - abs(p - it)).coerceIn(0f, 1f) }
        val unit = (total - gap * 3) / weights.sum()
        var x = 0f
        for (i in 0..3) { left[i] = x; width[i] = weights[i] * unit; x += width[i] + gap }
    }
}

/** Icon (grey → dark as the pill arrives) and a label that fades and slides in; [on] is 0…1. */
@Composable
private fun TabItem(t: Tab, on: () -> Float) {
    val c = WT.c
    // the newly chosen tab's icon pops in from 0.82 (not on first show)
    val selected = Nav.tab == t
    val pop = remember { androidx.compose.animation.core.Animatable(1f) }
    val was = remember { booleanArrayOf(selected) }
    LaunchedEffect(selected) {
        val arrived = selected && !was[0]
        was[0] = selected
        if (arrived) { pop.snapTo(0.82f); pop.animateTo(1f, Motion.tabPop) }
    }
    Layout(
        modifier = Modifier.fillMaxHeight().press(t.label, scale = 0.94f, shape = TAB_SHAPE) { Nav.select(t) },
        content = {
            Icon(t.ic, if (c.dark) Color.White.copy(alpha = 0.78f) else Color(0xFF8E8E93), 21.dp, Modifier.graphicsLayer { alpha = 1f - on(); scaleX = pop.value; scaleY = pop.value })
            Icon(t.ic, c.onPrimary, 21.dp, Modifier.graphicsLayer { alpha = on(); scaleX = pop.value; scaleY = pop.value })
            Txt(t.label, Type.button, Modifier.graphicsLayer { alpha = on() }, color = c.onPrimary)
        },
    ) { ms, cons ->
        val loose = cons.copy(minWidth = 0, minHeight = 0)
        val grey = ms[0].measure(loose); val dark = ms[1].measure(loose); val label = ms[2].measure(loose.copy(maxWidth = Constraints.Infinity))
        val o = on(); val space = Space.s.toPx()
        val content = grey.width + (space + label.width) * o
        val x = ((cons.maxWidth - content) / 2).roundToInt()
        layout(cons.maxWidth, cons.maxHeight) {
            val iy = (cons.maxHeight - grey.height) / 2
            grey.place(x, iy); dark.place(x, iy)
            label.place((x + grey.width + space * o).roundToInt(), (cons.maxHeight - label.height) / 2)
        }
    }
}


/** The selected tab's highlight (and the folded dock's tab): nested in the 22 dp bar with 4 dp between, 22 − 4 → 18. */
private val TAB_SHAPE = Radius.shape(Radius.inner(Radius.container, Space.xs))
