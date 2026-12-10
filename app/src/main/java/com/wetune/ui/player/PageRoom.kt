package com.wetune.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import coil3.compose.AsyncImage
import com.wetune.Playback
import com.wetune.sources.Track
import com.wetune.ui.Dock
import com.wetune.ui.Ic
import com.wetune.ui.Icon
import com.wetune.ui.Icons
import com.wetune.ui.Radius
import com.wetune.ui.addSquircle
import com.wetune.ui.Rows
import com.wetune.ui.Space
import com.wetune.ui.Txt
import com.wetune.ui.Type
import com.wetune.ui.WT
import com.wetune.ui.WeColors
import com.wetune.ui.press
import com.wetune.ui.glass
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs

/*
 * Upright, Lyrics / Audio / Queue are pages with the mini player (the lid) at the top. Now Playing → page is the mini
 * player's close mirrored to the top: Now Playing's title and play glide up into the lid's places (NowPlayingLayer,
 * [Parallax.shared]) while its other parts fade (gone by 45 %), the big cover with them; the lid's small cover never
 * glides from the big one, it fades in at the lid. The page's shade and content come in below, and this lid takes over
 * in the last 10 %. Page → Home folds the page down until its top edge is
 * Home's lid. Drawn in two layers around Now Playing: [PageBack] (the material) under it, [PageFront] (lid, tabs or
 * tray, pages) over it. Everything moves in graphicsLayer only.
 */

/** Where the lid sits on a page: under the status bar, shrinking to 0 as the page folds to Home. */
private fun lidY(statusTop: Int, fold: Float) = statusTop * (1f - fold)

/** The page's travel to Home: its top edge lands on Home's lid. */
private fun androidx.compose.ui.unit.Density.foldY(h: Float, navBottom: Int, fold: Float) = Dock.lidTop(h, navBottom, this) * fold

/**
 * The page's [shade] at [alpha], everywhere but the lid: the lid wears the bare backdrop, as Home's mini player does
 * (Now Playing's top edge), from the screen's top behind the status bar down to its 22 dp continuous bottom corners,
 * Home's lid mirrored. Folding to Home those corners square off as it becomes Home's lid.
 */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.shadeBelowLid(shade: Color, alpha: Float, statusTop: Int, fold: Float) {
    val r = Radius.container.toPx() * (1f - fold)
    val lid = Path().apply { addSquircle(Rect(0f, 0f, size.width, lidY(statusTop, fold) + Dock.lidH.toPx()), 0f, 0f, r, r) }
    clipPath(lid, androidx.compose.ui.graphics.ClipOp.Difference) { drawRect(shade, alpha = alpha) }
}

/**
 * The page's material, under Now Playing (shown once the page is up, when Now Playing stops drawing): Now Playing's own
 * backdrop under a shade that keeps the page's ink readable. Top corners round as it folds to Home.
 */
@Composable
internal fun PageBack(t: Track, statusTop: Int) {
    val navBottom = WindowInsets.navigationBars.getBottom(LocalDensity.current)
    val shade = pageShade(t)
    Box(Modifier.fillMaxSize().graphicsLayer {
        val f = NowPlaying.fold.value
        translationY = foldY(size.height, navBottom, f)
        val r = Radius.container.toPx() * f
        shape = GenericShape { s, _ -> addSquircle(Rect(0f, 0f, s.width, s.height), r, r, 0f, 0f) }; clip = true
    }) {
        Backdrop(t, live = true)
        Spacer(Modifier.fillMaxSize().drawBehind { shadeBelowLid(shade, 1f, statusTop, NowPlaying.fold.value) })
    }
}

/** The page's shade over the backdrop: its [Behind.scrim], at least 30 %. */
@Composable
private fun pageShade(t: Track): Color = pageBehind(t).scrim.let { it.copy(alpha = maxOf(it.alpha, 0.3f)) }

/** What a page's text reads on: the backdrop with no card (its [Behind.scrim] is the page's shade). */
@Composable
private fun pageBehind(t: Track): Behind {
    val cs = coverColors(t.art)
    val dark = WT.c.dark
    val style = backdrop
    return remember(style, cs, dark) { behindControls(style, cs, dark, Color.Transparent) }
}

/** Over Now Playing: the lid at the top, then the tabs (or the tray) and the pages, uncovered as the container lifts. */
@Composable
internal fun PageFront(t: Track, statusTop: Int) {
    val density = LocalDensity.current
    val navBottom = WindowInsets.navigationBars.getBottom(density)
    val lidPx = with(density) { Dock.lidH.toPx() }
    val c = WT.c
    val behind = pageBehind(t)
    val ink = remember(c, behind) { readableOn(c, behind) }
    val tone = coverTones(coverColors(t.art))?.first
    val accent = remember(tone, behind) { tone?.let { readableAccent(it, behind) } ?: Color.Unspecified }
    // the lid's drag runs over the container's travel, so the page follows the finger 1:1
    NowPlaying.pageSpan = androidx.compose.ui.platform.LocalView.current.height - statusTop - lidPx
    val shade = pageShade(t)
    Box(Modifier.fillMaxSize()
        .graphicsLayer { translationY = foldY(size.height, navBottom, NowPlaying.fold.value) }
        .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }, // Now Playing beneath takes nothing
    ) {
        // the page's shade darkening Now Playing as it goes; once up, Now Playing stops drawing and [PageBack] has it
        Spacer(Modifier.fillMaxSize().drawBehind { val pc = NowPlaying.page.value; if (pc < 1f) shadeBelowLid(shade, pc, statusTop, NowPlaying.fold.value) })
        CompositionLocalProvider(com.wetune.ui.LocalColors provides ink, LocalBehind provides behind, com.wetune.ui.LocalAccent provides accent) {
            Column(Modifier.fillMaxSize().padding(top = with(density) { (statusTop + lidPx).toDp() }).graphicsLayer {
                val pc = NowPlaying.page.value; val f = NowPlaying.fold.value
                // fades 30–100 % and rises 24 dp; folding to Home it's gone in the first 35 %
                alpha = Parallax.content(pc) * (1f - (f / 0.35f).coerceIn(0f, 1f))
                translationY = Parallax.contentRise(pc).dp.toPx()
            }) { PageContent(t, navBottom) }
        }
        // the lid: the same row as Home's mini player. Its cover, title and play take over from Now Playing's gliding
        // ones in the last 10 %; the config button (no counterpart there) fades in from 60 %, as the mini player's does
        Box(Modifier.graphicsLayer { translationY = lidY(statusTop, NowPlaying.fold.value) }) {
            LidRow(t, c, Modifier.pageLidGestures(), shared = { Parallax.lidParts(NowPlaying.page.value) }) {
                // config on a page, crossfading to Home's navbar button as it folds. That copy exists only while folding:
                // drawn at alpha 0 on top it would still take every tap
                val folding by remember { androidx.compose.runtime.derivedStateOf { NowPlaying.fold.value > 0f } }
                Box {
                    LidButton(Icons.Tools, if (NowPlaying.tray) "Close page settings" else "Page settings", c, on = NowPlaying.tray,
                        Modifier.graphicsLayer { alpha = Parallax.lidButton(NowPlaying.page.value) * (1f - NowPlaying.fold.value) }) { NowPlaying.tray = !NowPlaying.tray }
                    if (folding) Box(Modifier.graphicsLayer { alpha = NowPlaying.fold.value }) { NavButton(c) }
                }
            }
        }
    }
}

/** On a page's lid: drag down → Now Playing 1:1, a tap → Now Playing, a sideways swipe skips (in [LidRow]). */
private fun Modifier.pageLidGestures(): Modifier = pointerInput(Unit) {
    val tracker = VelocityTracker()
    var travelled = 0f
    detectVerticalDragGestures(
        onDragStart = { tracker.resetTracking(); travelled = 0f },
        onDragEnd = { NowPlaying.pageSettle(tracker.calculateVelocity().y) },
        onDragCancel = { NowPlaying.pageSettle(0f) },
        onVerticalDrag = { ch, dy ->
            ch.consume(); travelled += dy
            tracker.addPosition(ch.uptimeMillis, Offset(0f, travelled))
            NowPlaying.pageDrag(dy)
        },
    )
}.pointerInput(Unit) { detectTapGestures { if (NowPlaying.page.value >= 1f) NowPlaying.closePage() } }
    .semantics { contentDescription = "Back to Now Playing"; onClick("Back to Now Playing") { NowPlaying.closePage(); true } }

/** The pages side by side, between the lid and the page bar at the bottom (where Home's dock sits). */
@Composable
private fun PageContent(t: Track, navBottom: Int) {
    val pager = rememberPagerState(NowPlaying.pageIndex) { Pages.ALL.size }
    val scope = rememberCoroutineScope()
    // a page asked for while this is up (or on its way down): go there
    LaunchedEffect(NowPlaying.pageIndex) { if (pager.settledPage != NowPlaying.pageIndex && !pager.isScrollInProgress) pager.scrollToPage(NowPlaying.pageIndex) }
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.collect { NowPlaying.pageIndex = it } }
    val nav = with(LocalDensity.current) { navBottom.toDp() }
    Box(Modifier.fillMaxSize()) {
        HorizontalPager(pager, Modifier.fillMaxSize(), key = { it }) { i ->
            // the page's end clears the bar: its height and the dock's gaps above and below it
            val m = Modifier.fillMaxSize().padding(start = Space.l, end = Space.l, bottom = nav + PAGE_BAR_H + Space.m * 2)
            when (Pages.panelOf(i)) {
                NowPlaying.Panel.Audio -> AudioPanel(t, m.padding(top = Space.xs))
                NowPlaying.Panel.Queue -> QueuePanel(m.padding(top = Space.xs), tools = false)
                else -> LyricsPanel(t, m, tools = false)
            }
        }
        PageBar(t, pager, Modifier.align(Alignment.BottomCenter).padding(start = Space.m, end = Space.m, bottom = nav + Space.m).widthIn(max = 400.dp)) { i ->
            scope.launch { pager.animateScrollToPage(i, animationSpec = spring(1f, 400f)) }
        }
    }
}

/** The page bar's height: the dock's (56 dp, a 48 dp row inside its 4 dp padding). */
private val PAGE_BAR_H = 56.dp
/** Its tab highlight: nested in the 22 dp bar with 4 dp between, 22 − 4 → 18 (the dock's). */
private val PAGE_TAB = Radius.shape(Radius.inner(Radius.container, Space.xs))

/**
 * The pages' bottom bar, in the dock's place and look (flat glass, 22 dp continuous corners), as wide as its tabs and
 * centred: Lyrics · Audio · Queue, equal widths (the widest's), under one 18 dp highlight that glides with the pager
 * (draw phase only). While the lid's tools are open the page's tray takes its place, on its own content-wide glass.
 */
@Composable
private fun PageBar(t: Track, pager: androidx.compose.foundation.pager.PagerState, modifier: Modifier, onTab: (Int) -> Unit) {
    val c = WT.c
    val trayK by animateFloatAsState(if (NowPlaying.tray) 1f else 0f, tween(200), label = "tray")
    val icons = Pages.ALL.map { when (it) { NowPlaying.Panel.Audio -> Icons.Audio; NowPlaying.Panel.Queue -> Icons.Queue; else -> Icons.Lyrics } }
    Box(modifier, contentAlignment = Alignment.Center) {
        if (trayK < 1f) Row(Modifier.width(IntrinsicSize.Max).height(PAGE_BAR_H).graphicsLayer { alpha = 1f - trayK; translationY = 8.dp.toPx() * trayK }
            .glass(Radius.Container).padding(Space.xs).drawBehind {
                val w = size.width / Pages.LABELS.size
                val at = (pager.currentPage + pager.currentPageOffsetFraction).coerceIn(0f, Pages.LABELS.lastIndex.toFloat())
                translate(w * at, 0f) { drawOutline(PAGE_TAB.createOutline(Size(w, size.height), layoutDirection, this), c.on.copy(alpha = 0.14f)) }
            }, verticalAlignment = Alignment.CenterVertically) {
            Pages.LABELS.forEachIndexed { i, label ->
                Row(
                    Modifier.weight(1f).fillMaxHeight()
                        .graphicsLayer { alpha = 0.55f + 0.45f * (1f - abs(pager.currentPage + pager.currentPageOffsetFraction - i)).coerceIn(0f, 1f) }
                        .press(label, shape = PAGE_TAB) { onTab(i) }
                        .semantics { role = Role.Tab; this.selected = i == pager.currentPage }
                        .padding(horizontal = Space.l),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s, Alignment.CenterHorizontally),
                ) {
                    Icon(icons[i], c.on, 18.dp)
                    Txt(label, Type.button, color = c.on)
                }
            }
        }
        if (trayK > 0f) Row(
            Modifier.height(PAGE_BAR_H).graphicsLayer { alpha = trayK; translationY = 8.dp.toPx() * (1f - trayK) }
                .glass(Radius.Container).padding(horizontal = Space.l),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.l),
        ) {
            when (Pages.panelOf(pager.currentPage)) {
                NowPlaying.Panel.Audio -> AudioTray()
                NowPlaying.Panel.Queue -> QueueTray()
                else -> LyricsTray(t)
            }
        }
    }
}

/**
 * Underline tabs: bare labels, 88 dp each, 48 dp tall, a 2 dp underline under the one at [position] (fractional
 * mid-swipe: it glides, read in the draw phase only). [selected] for screen readers.
 */
@Composable
internal fun UnderlineTabs(labels: List<String>, selected: Int, modifier: Modifier = Modifier, position: (() -> Float)? = null, onSelect: (Int) -> Unit) {
    val c = WT.c
    val tabW = 88.dp
    val under by animateFloatAsState(selected.toFloat(), spring(1f, 400f), label = "underline")
    Row(modifier.height(Rows.target).drawBehind {
        val s = position?.invoke() ?: under
        val w = 40.dp.toPx(); val x = s * tabW.toPx() + (tabW.toPx() - w) / 2f
        drawRect(c.on, Offset(x, size.height - 4.dp.toPx()), Size(w, 2.dp.toPx()))
    }) {
        labels.forEachIndexed { i, label ->
            Box(
                Modifier.width(tabW).fillMaxHeight()
                    .graphicsLayer { alpha = 0.55f + 0.45f * (1f - abs((position?.invoke() ?: under) - i)).coerceIn(0f, 1f) }
                    .press(label) { onSelect(i) }
                    .semantics { role = Role.Tab; this.selected = i == selected },
                contentAlignment = Alignment.Center,
            ) { Txt(label, Type.button, color = c.on) }
        }
    }
}

/** One tool in a page's tray: a bare line icon and its label, white when on, 48 dp tall. */
@Composable
internal fun TrayItem(ic: Ic, text: String, on: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    val c = WT.c
    val ink = if (on) c.on else c.on.copy(alpha = 0.6f)
    Row(
        Modifier.height(Rows.target).graphicsLayer { alpha = if (enabled) 1f else 0.4f }
            .then(if (enabled) Modifier.press(text, shape = Radius.Control) { onClick() }.semantics { stateDescription = if (on) "On" else "Off" }
                else Modifier.semantics { contentDescription = "$text, unavailable"; disabled() }),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s),
    ) {
        Icon(ic, ink, 20.dp)
        Txt(text, Type.sub.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), color = ink)
    }
}

/** The lid's second button, 48 dp at the lid's right end: open-up on Home, tools on a page ([on]: a 12 dp underline). */
@Composable
internal fun LidButton(ic: Ic, label: String, colors: WeColors, on: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(modifier.size(Rows.target).press(label) { onClick() }, contentAlignment = Alignment.Center) {
        Icon(ic, colors.on, 22.dp)
        if (on) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp).size(12.dp, 2.dp).background(colors.on))
    }
}

/**
 * The lid's navbar button (Home's lid, and its copy as a page folds to Home): a down arrow while the rail is out (a tap
 * tucks it away), else the current tab's icon (a tap brings the rail out). The two crossfade, the arrow turning in, in
 * the draw phase only.
 */
@Composable
internal fun NavButton(colors: WeColors) {
    val arrow = animateFloatAsState(if (com.wetune.ui.RailRule.showsArrow(Dock.folded)) 1f else 0f, tween(220), label = "navArrow")
    val tab = com.wetune.ui.Nav.tab
    Box(Modifier.size(Rows.target).press(if (Dock.folded) "Tabs, current: ${tab.label}. Show all tabs" else "Hide tabs") { Dock.toggle() }, contentAlignment = Alignment.Center) {
        Icon(tab.ic, colors.on, 22.dp, Modifier.graphicsLayer { val a = arrow.value; alpha = 1f - a; scaleX = 1f - 0.3f * a; scaleY = scaleX })
        Icon(Icons.Down, colors.on, 22.dp, Modifier.graphicsLayer { val a = arrow.value; alpha = a; rotationZ = -90f * (1f - a) })
    }
}

/**
 * THE lid's row as a page shows it: Home's resting mini player, part for part (NowPlayingLayer draws the same parts at
 * the same spots at rest: [Dock.lidSlot], the cover disc 30 dp in, title from 66 dp, play / pause, then the second
 * button at the far right), with the progress line along its bottom edge. 64 dp tall, full width. A sideways swipe
 * skips songs, the neighbours sliding in from the edges as on Home. [shared]: the alpha of the parts Now Playing's own
 * nodes hand over to it (cover, title, play, line).
 */
@Composable
internal fun LidRow(t: Track, colors: WeColors, modifier: Modifier = Modifier, shared: () -> Float = { 1f }, second: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val swipe = remember { Animatable(0f) }
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val prevT = Playback.queue.getOrNull(Playback.index - 1); val nextT = Playback.queue.getOrNull(Playback.index + 1)
    val side = Space.s
    Box(modifier.fillMaxWidth().height(Dock.lidH).pointerInput(Unit) {
        val tracker = VelocityTracker()
        fun neighbour(dir: Float) = Playback.queue.getOrNull(Playback.index + if (dir < 0) 1 else -1)
        val span = size.width - 2 * side.toPx()
        detectHorizontalDragGestures(
            onDragStart = { tracker.resetTracking() },
            onDragEnd = {
                val dx = swipe.value; val v = tracker.calculateVelocity().x
                val dir = if (dx < 0) -1f else 1f
                val flick = abs(v) > 500.dp.toPx() && kotlin.math.sign(v) == dir && abs(dx) > 16.dp.toPx()
                scope.launch {
                    if (dx != 0f && neighbour(dir) != null && (abs(dx) > span / 3f || flick)) {
                        val from = Playback.current?.id
                        swipe.animateTo(dir * span, spring(1f, 420f), initialVelocity = v)
                        if (dir < 0) Playback.next() else Playback.prev()
                        kotlinx.coroutines.withTimeoutOrNull(800) { snapshotFlow { Playback.current?.id }.first { it != from } }
                        swipe.snapTo(0f)
                    } else swipe.animateTo(0f, spring(0.62f, 600f), initialVelocity = v)
                }
            },
            onDragCancel = { scope.launch { swipe.animateTo(0f, spring(0.62f, 600f)) } },
        ) { ch, dx ->
            ch.consume()
            val before = swipe.value
            val to = before + if (neighbour(before + dx) == null) dx * 0.35f else dx
            tracker.addPosition(ch.uptimeMillis, Offset(to, 0f))
            scope.launch { swipe.snapTo(to) }
            if (abs(before) < span / 3f && abs(to) >= span / 3f) haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
        }
    }) {
        // the song and its neighbours, clipped to the lid's slot (nothing bleeds past it while it swipes)
        Box(Modifier.fillMaxSize().padding(horizontal = side).graphicsLayer { clip = true; alpha = shared() }) {
            Box(Modifier.fillMaxSize().graphicsLayer { translationX = swipe.value }) {
                // the cover disc at the left; play / pause with the progress ring at the right end: Home's PlayMorph at its small look
                AsyncImage(t.art, "Album artwork: ${t.title}", Modifier.offset(LID_DISC_X - LID_DISC / 2, (Dock.lidH - LID_DISC) / 2).size(LID_DISC).clip(CircleShape).background(colors.surface), contentScale = ContentScale.Crop)
                Box(Modifier.align(Alignment.CenterEnd).offset(x = -LID_BTN).size(52.dp)) { PlayMorph(t, colors, small = { 1f }, mix = { 0f }, ring = false) }
                Box(Modifier.fillMaxHeight().padding(start = LID_TITLE, end = LID_END), contentAlignment = Alignment.CenterStart) {
                    MorphTitle(t, colors, colors, mix = { 0f }, small = { 1f }, onOpenH = {}, shift = { 0f }, onArtist = null, modifier = Modifier.fillMaxWidth())
                }
            }
            if (prevT != null) Box(Modifier.fillMaxSize().graphicsLayer { translationX = swipe.value - size.width; alpha = if (swipe.value > 0f) 1f else 0f }) { MiniNeighbour(prevT, colors) }
            if (nextT != null) Box(Modifier.fillMaxSize().graphicsLayer { translationX = swipe.value + size.width; alpha = if (swipe.value < 0f) 1f else 0f }) { MiniNeighbour(nextT, colors) }
        }
        LidProgress({ colors.on }, Modifier.align(Alignment.BottomCenter).padding(horizontal = side).padding(bottom = 1.dp).fillMaxWidth().height(LINE_H).graphicsLayer { alpha = shared() })
        Box(Modifier.align(Alignment.CenterEnd).padding(end = side + Space.xs)) { second() } // the far right, right of play / pause
    }
}

/** The mini player's progress line, along its bottom edge: a 2 dp track and the song's played part, no times. */
@Composable
internal fun LidProgress(ink: () -> Color, modifier: Modifier = Modifier) {
    val pos = com.wetune.rememberPosition()
    Spacer(modifier.drawBehind {
        val y = size.height / 2f; val sw = size.height
        val on = ink()
        drawLine(on.copy(alpha = 0.18f), Offset(sw / 2f, y), Offset(size.width - sw / 2f, y), sw, androidx.compose.ui.graphics.StrokeCap.Round)
        val d = Playback.duration()
        if (d > 0) {
            val x = sw / 2f + (size.width - sw) * (pos.value.toFloat() / d).coerceIn(0f, 1f)
            drawLine(on, Offset(sw / 2f, y), Offset(x, y), sw, androidx.compose.ui.graphics.StrokeCap.Round)
        }
    })
}

/** The progress line's thickness. */
internal val LINE_H = 2.dp
