package com.wetune.ui

import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import android.os.SystemClock
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import kotlinx.coroutines.launch
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.wetune.Playback
import com.wetune.sources.Card
import com.wetune.sources.Track
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect

// ---- frost (spec §1: real blur, neutral tint, no rim, no shadow) -------------------------------------------------

/** The blurred page behind every bar, mini player and sheet. Set once at the root. */
val LocalHaze = compositionLocalOf { HazeState() }

val blurSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

/*
 * Surfaces: ONE style for everything outside Now Playing, from one settings group (Settings › Surfaces): Tint, Blur,
 * Grain. Floating surfaces (dock, mini player, sheets, menus, round ‹ ⋯ buttons) use [frost]: real blur of what's
 * behind. Surfaces that sit on the page (list sheets, cards, buttons, chips) use [glass]: the same tint and grain;
 * nothing moves behind those, so there's nothing for a blur to show. Now Playing's card keeps its own settings.
 */

/*
 * The surface recipe. Every surface must stay distinguishable from what's behind it, whatever the settings: over a flat
 * page a blur shows nothing, so the tint alone has to step the surface away from the page. Tint scales from a floor
 * (still at least [SURFACE_MIN_STEP] off the page) to solid; Blur and Grain only add on top of that.
 */

/** The least a surface may differ from what it sits on: the mean sRGB channel step, 0..1. */
internal const val SURFACE_MIN_STEP = 8f / 255f

/** The surfaces' tint as 0..1 (fixed at 62 %, the tuned look). */
fun surfaceTint(): Float = 0.62f

/** The frost's tint over its blur: the theme's frost colour, from a floor that still lifts it off a flat page, to solid. */
internal fun frostTint(frost: Color, dark: Boolean, t: Float): Color {
    val floor = if (dark) 0.42f else 0.74f
    return frost.copy(alpha = floor + (1f - floor) * t.coerceIn(0f, 1f))
}

/**
 * The fill of a surface drawn on [base] (the page, or another surface): lighter in dark mode; in light mode white on the
 * page, and a grey step down on a surface that is already white (a button on a sheet), so it never vanishes into it.
 */
internal fun glassTint(base: Color, dark: Boolean, t: Float): Color {
    val k = t.coerceIn(0f, 1f)
    return when {
        dark -> Color.White.copy(alpha = 0.06f + 0.1f * k)
        (base.red + base.green + base.blue) / 3f > 0.97f -> Color.Black.copy(alpha = 0.04f + 0.04f * k)
        else -> Color.White.copy(alpha = 0.74f + 0.26f * k)
    }
}

/** What a [glass] surface sits on: unspecified for the page; a surface that holds others provides its own colour. */
val LocalSurfaceBase = compositionLocalOf { Color.Unspecified }

/** The colour [frost] gives over a flat page: what content inside a sheet sits on ([LocalSurfaceBase]). */
@Composable
fun frostBase(): Color = WT.c.let { c -> frostTint(c.frost, c.dark, surfaceTint()).compositeOver(c.bg) }

/** The surfaces' grain as a factor of the original look (fixed at 20 %). */
fun grainK(): Float = 0.4f

/** The one frost style: dock, mini player, sheets, menus, round ‹ ⋯ buttons, the Customize sheet. */
@Composable
fun frostStyle(): HazeStyle {
    val c = WT.c
    val t = surfaceTint()
    val blur = 40 // dp
    val noise = 0.06f * grainK()
    return remember(c, t, blur, noise) {
        // below Android 12 there's no blur: the same colour, firmer, still scaled by the tint
        HazeStyle(backgroundColor = c.bg, tint = HazeTint(frostTint(c.frost, c.dark, t)), blurRadius = blur.dp, noiseFactor = noise, fallbackTint = HazeTint(c.frostSolid.copy(alpha = 0.88f + 0.12f * t)))
    }
}

/**
 * Glass for surfaces that sit on the page or on another surface (list sheets, search box, grouped lists, cards,
 * buttons, chips): [glassFill] with the frost's grain. Nothing moves behind these, so there's no blur.
 */
@Composable
fun Modifier.glass(shape: Shape): Modifier {
    val fill = glassFill()
    val alpha = grainAlpha()
    val noise = remember { grainBrush() }
    return clip(shape).drawBehind { drawRect(fill); drawRect(noise, alpha = alpha) }
}

/** The grain's strength on [glass] surfaces (Surfaces › Grain; 50 % = the original look). */
@Composable
fun grainAlpha(): Float = ((if (WT.c.dark) 0.5f else 0.3f) * grainK()).coerceAtMost(1f)

/** [glass]'s fill over [LocalSurfaceBase], for surfaces that draw their own shape (the album page's list sheet, chips). */
@Composable
fun glassFill(): Color {
    val c = WT.c
    return glassTint(LocalSurfaceBase.current.takeOrElse { c.bg }, c.dark, surfaceTint())
}

fun grainBrush() = androidx.compose.ui.graphics.ShaderBrush(androidx.compose.ui.graphics.ImageShader(grain, androidx.compose.ui.graphics.TileMode.Repeated, androidx.compose.ui.graphics.TileMode.Repeated))

/**
 * A frosted surface: what lies beneath shows through, blurred. Falls back to a near-solid fill without blur.
 * Pages are blur source 0 and Now Playing is source 1: bars ([overPlayer] false) blur only the pages; sheets and
 * menus ([overPlayer] true) blur Now Playing too when they open over it.
 */
@Composable
fun Modifier.frost(shape: Shape, overPlayer: Boolean = false): Modifier =
    clip(shape).hazeEffect(LocalHaze.current, frostStyle()) { if (!overPlayer) canDrawArea = { it.zIndex < 1f } }

// ---- press feedback ------------------------------------------------------------------------------------------------

/**
 * How [press] shows a touch. [Scale] (icons, buttons, tiles): a small shrink, 0.96 for icon-sized controls (64 dp or
 * less) and 0.98 for surfaces, under a cover-hue wash of 10 % that deepens to 20 % while the finger stays. [Toggle]
 * (shuffle, repeat, play): 0.94 and a flat 10 % wash. [Row]: no scale, a 7 % wash that deepens to 13 % when held
 * toward the long press.
 */
enum class Feel { Scale, Toggle, Row }

/**
 * Click with feedback while pressed, draw-phase only (no recomposition of the content, no layout change). Critically
 * damped both ways (never past 1.0), holds at least 90 ms so a quick tap in a scrolling list (whose press arrives with
 * its release) still shows. The wash is [LocalAccent] (the cover tone in Now Playing), else the content colour.
 * [scale] overrides the [feel]'s shrink; 1f shows nothing (for a control that shows its own press). [shape]: the
 * element's own outline (a pill, circle or tile): the wash fills exactly that, never past its edges.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.press(
    label: String? = null, onLongClick: (() -> Unit)? = null, scale: Float? = null, feel: Feel = Feel.Scale, shape: Shape? = null,
    source: MutableInteractionSource = remember { MutableInteractionSource() }, onClick: () -> Unit,
): Modifier {
    val k = remember { Animatable(0f) } // the shrink and wash: 0 rest, 1 pressed, 1.85 held for the menu (rows)
    val deep = remember { Animatable(0f) } // Scale: the wash deepening while held, 0 → 1
    val give = remember { Animatable(0f) } // the shrink, 0 → 1: down 1.0 / 1500, back 1.0 / 400 (the wash leaves slower)
    val holds = feel == Feel.Row && onLongClick != null
    LaunchedEffect(source, holds, feel) {
        var downAt = 0L
        var held: Job? = null
        var out: Job? = null
        source.interactions.collect { i ->
            when (i) {
                is PressInteraction.Press -> {
                    downAt = SystemClock.uptimeMillis(); out?.cancel()
                    launch { k.animateTo(1f, if (feel == Feel.Row) Motion.pressIn else Motion.washIn) }
                    if (feel != Feel.Row) launch { give.animateTo(1f, Motion.pressIn) }
                    if (feel == Feel.Scale) held = launch { deep.animateTo(1f, Motion.deepen) }
                    if (holds) held = launch { delay(400); k.animateTo(1.85f, Motion.washHold) }
                }
                is PressInteraction.Release, is PressInteraction.Cancel -> {
                    held?.cancel()
                    out = launch {
                        delay((90 - (SystemClock.uptimeMillis() - downAt)).coerceAtLeast(0))
                        launch { deep.animateTo(0f, Motion.washOut) }
                        launch { give.animateTo(0f, Motion.release) }
                        k.animateTo(0f, Motion.washOut)
                    }
                }
            }
        }
    }
    val ink = if (feel == Feel.Row) WT.c.on else LocalAccent.current.takeOrElse { WT.c.on }
    val look = if (feel == Feel.Row) Modifier.drawBehind {
        val a = 0.07f * k.value
        if (a <= 0f) return@drawBehind
        val x = Space.s.toPx(); val y = Space.xs.toPx()
        translate(x, y) { drawOutline(Radius.Small.createOutline(Size(size.width - 2 * x, size.height - 2 * y), layoutDirection, this), ink.copy(alpha = a.coerceAtMost(1f))) }
    } else if (scale == 1f) Modifier // no give: the control shows its own press (the switch's knob)
    else {
        Modifier
            .graphicsLayer {
                val icon = size.maxDimension <= 64.dp.toPx()
                val to = scale ?: if (feel == Feel.Toggle) 0.94f else if (icon) 0.96f else 0.98f
                val s = 1f - (1f - to) * give.value.coerceIn(0f, 1f); scaleX = s; scaleY = s
            }
            .drawWithContent {
                val a = (0.1f + 0.1f * deep.value) * k.value.coerceIn(0f, 1f)
                if (a <= 0f) { drawContent(); return@drawWithContent }
                val wash = ink.copy(alpha = a)
                if (shape != null) { if (feel == Feel.Toggle) { drawOutline(shape.createOutline(size, layoutDirection, this), wash); drawContent() } else { drawContent(); drawOutline(shape.createOutline(size, layoutDirection, this), wash) }; return@drawWithContent }
                // icons: a small squircle behind the glyph; surfaces (tiles, cards, buttons): over them, so it shows on artwork too
                if (feel == Feel.Toggle) { drawOutline(Radius.Small.createOutline(size, layoutDirection, this), wash); drawContent() } // the on chip's shape
                else if (size.maxDimension <= 64.dp.toPx()) { val d = size.minDimension - 4.dp.toPx(); translate((size.width - d) / 2f, (size.height - d) / 2f) { drawOutline(Radius.Small.createOutline(Size(d, d), layoutDirection, this), wash) }; drawContent() }
                else { drawContent(); drawOutline(Radius.Container.createOutline(size, layoutDirection, this), wash) }
            }
    }
    return this
        .then(look)
        .combinedClickable(source, indication = null, role = Role.Button, onClickLabel = label, onLongClick = onLongClick, onClick = onClick)
        .then(if (label != null) Modifier.semantics { contentDescription = label } else Modifier)
}

/**
 * When [liked] turns on: the element pops back from 0.82 and a [ring]-coloured ring of [diameter] grows to 1.7× while
 * it fades from 45 % to nothing. Draw-phase only; nothing happens on first show or on unlike.
 */
@Composable
fun Modifier.likePop(liked: Boolean, ring: Color, diameter: Dp, id: Any?): Modifier {
    val pop = remember { Animatable(1f) }
    val grow = remember { Animatable(1f) } // 0 → 1 over the ring's life; 1 = gone
    // the song the last value belonged to: a song change (onto a liked one) just shows the new state, no pop
    val was = remember { arrayOf<Any?>(id, liked) }
    LaunchedEffect(liked, id) {
        val turnedOn = liked && was[1] == false && was[0] == id
        was[0] = id; was[1] = liked
        if (!turnedOn) { pop.snapTo(1f); grow.snapTo(1f) }
        if (!turnedOn) return@LaunchedEffect
        launch { pop.snapTo(0.82f); pop.animateTo(1f, Motion.likePop, initialVelocity = 6f) }
        grow.snapTo(0f); grow.animateTo(1f, Motion.likeRing)
    }
    return drawBehind {
        val g = grow.value.coerceIn(0f, 1f)
        if (g >= 1f) return@drawBehind
        val sw = 2.dp.toPx()
        drawCircle(ring.copy(alpha = 0.45f * (1f - g)), (diameter.toPx() - sw) / 2f * (1f + 0.7f * g), style = androidx.compose.ui.graphics.drawscope.Stroke(sw))
    }.graphicsLayer { scaleX = pop.value; scaleY = pop.value }
}

/** The one play / pause glyph for every play site: the triangle morphs straight into the two bars and back. */
@Composable
fun PlayPauseIcon(playing: Boolean, tint: Color, size: Dp, modifier: Modifier = Modifier) {
    val k = rememberPlayMorph(playing)
    val path = remember { androidx.compose.ui.graphics.Path() }
    // the clean glyph's fill and round stroke overlap: draw them opaque and fade the layer, so a translucent tint stays even
    androidx.compose.foundation.Canvas(modifier.size(size).graphicsLayer { alpha = tint.alpha }) {
        drawPlayPause(k.value, this.size.minDimension, tint.copy(alpha = 1f), path)
    }
}

/** Play ↔ pause morph progress (0 = play, 1 = pause), critically damped; read it in the draw phase. */
@Composable
fun rememberPlayMorph(playing: Boolean) = animateFloatAsState(if (playing) 1f else 0f, Motion.playMorph, label = "playPause")

// Play and pause as two four-corner shapes in the 24-unit icon box (x, y per corner), each corner gliding straight to
// its partner: the triangle's left half becomes the left bar, its right half (tip doubled) the right bar. The points
// are Icons.Play's corner-arc midpoints and Icons.Pause's bars: with the 2-unit round stroke, pause matches exactly and play reaches the same corners.
private val PlayPts = floatArrayOf(8.51f, 4.83f, 14.5f, 8.53f, 14.5f, 15.47f, 8.51f, 19.17f, 14.5f, 8.53f, 20.11f, 12f, 20.11f, 12f, 14.5f, 15.47f)
private val PausePts = floatArrayOf(7f, 5f, 9.5f, 5f, 9.5f, 19f, 7f, 19f, 14.5f, 5f, 17f, 5f, 17f, 19f, 14.5f, 19f)

/** The play (k = 0) ↔ pause (k = 1) glyph, [side] px square, at the origin; [path] is reused. Draw-phase only. */
fun androidx.compose.ui.graphics.drawscope.DrawScope.drawPlayPause(k: Float, side: Float, tint: Color, path: androidx.compose.ui.graphics.Path) {
    val a = PlayPts
    val b = PausePts
    val s = side / 24f
    path.rewind()
    for (i in a.indices step 2) {
        val x = (a[i] + (b[i] - a[i]) * k) * s
        val y = (a[i + 1] + (b[i + 1] - a[i + 1]) * k) * s
        if (i % 8 == 0) path.moveTo(x, y) else path.lineTo(x, y)
        if (i % 8 == 6) path.close()
    }
    drawPath(path, tint)
    drawPath(path, tint, style = androidx.compose.ui.graphics.drawscope.Stroke(2f * s, join = androidx.compose.ui.graphics.StrokeJoin.Round))
}

/**
 * One gesture for a horizontal bar (seek, volume, Customize sliders): [onDown] the moment a finger lands, with no wait
 * for touch slop; [onMove] once it slides sideways; [onUp] when it lifts, or with cancelled = true when the drag turns
 * out vertical (the sheet / pager under it takes it). With [onDoubleTap], a second tap within the double-tap time is
 * that instead. x is in px across the bar, which is width px wide.
 */
@Composable
fun Modifier.barGesture(
    onDoubleTap: (() -> Unit)? = null,
    onDown: (x: Float, width: Int) -> Unit, onMove: (x: Float, width: Int) -> Unit, onUp: (cancelled: Boolean) -> Unit,
): Modifier {
    val double = androidx.compose.runtime.rememberUpdatedState(onDoubleTap)
    val downFn = androidx.compose.runtime.rememberUpdatedState(onDown)
    val moveFn = androidx.compose.runtime.rememberUpdatedState(onMove)
    val upFn = androidx.compose.runtime.rememberUpdatedState(onUp)
    return pointerInput(Unit) {
        var lastTapUp = 0L
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val dt = double.value
            if (dt != null && down.uptimeMillis - lastTapUp < viewConfiguration.doubleTapTimeoutMillis) {
                down.consume(); lastTapUp = 0L; dt()
                return@awaitEachGesture
            }
            downFn.value(down.position.x, size.width)
            val slop = viewConfiguration.touchSlop
            var sliding = false
            var cancelled = false
            while (true) {
                val ch = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                if (ch == null) { cancelled = true; break }
                if (!ch.pressed) { if (!sliding) lastTapUp = ch.uptimeMillis; break }
                val dx = kotlin.math.abs(ch.position.x - down.position.x); val dy = kotlin.math.abs(ch.position.y - down.position.y)
                if (!sliding) {
                    if (ch.isConsumed || (dy > slop && dy > dx)) { cancelled = true; break } // vertical: the sheet's
                    if (dx > slop) sliding = true
                }
                if (sliding) { ch.consume(); moveFn.value(ch.position.x, size.width) }
            }
            upFn.value(cancelled)
        }
    }
}

// ---- small pieces --------------------------------------------------------------------------------------------------

@Composable
fun Txt(text: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = WT.c.on, lines: Int = 1) =
    BasicText(text, modifier, style.copy(color = color), overflow = TextOverflow.Ellipsis, maxLines = lines, softWrap = lines > 1)

/** Icon-only button, 48 dp target. [circle] puts it on the translucent squircle chip used in Now Playing headers. */
@Composable
fun IconBtn(ic: Ic, label: String, modifier: Modifier = Modifier, tint: Color = WT.c.on, size: Dp = 22.dp, circle: Boolean = false, frosted: Boolean = false, onClick: () -> Unit) {
    Box(
        modifier.size(Rows.target).press(label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (circle) Box(Modifier.size(32.dp).then(if (frosted) Modifier.frost(Radius.Small) else Modifier.glass(Radius.Small)), contentAlignment = Alignment.Center) { Icon(ic, tint, size) }
        else Icon(ic, tint, size)
    }
}

/** Cover art on a neutral placeholder of the final size, so nothing jumps when it loads (it fades in). */
@Composable
fun Cover(url: String?, size: Dp, radius: Dp, modifier: Modifier = Modifier, description: String? = null) {
    val shape = if (radius >= size / 2) CircleShape else Radius.shape(radius) // a circle only for artists
    AsyncImage(
        model = url, contentDescription = description, contentScale = ContentScale.Crop,
        modifier = modifier.size(size).clip(shape).background(WT.c.surface),
    )
}

/** Toggle chip (a squircle, never a capsule): selected = solid primary with inverted content (spec §2). */
@Composable
fun Pill(text: String, selected: Boolean, ic: Ic? = null, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = WT.c
    val fg = if (selected) c.onPrimary else c.on
    Row(
        modifier.height(Rows.target).then(if (selected) Modifier.clip(Radius.Control).background(c.primary) else Modifier.glass(Radius.Control)).press(text, shape = Radius.Control, onClick = onClick).padding(horizontal = Space.l),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s),
    ) {
        if (ic != null) Icon(ic, fg, 16.dp)
        Txt(text, Type.caption, color = fg)
    }
}

/** Large page button (Play / Shuffle on album pages, Sign in). */
@Composable
fun BigButton(text: String, ic: Ic?, primary: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = WT.c
    val fg = if (primary) c.onPrimary else c.on
    Row(
        modifier.height(Rows.target).then(if (primary) Modifier.clip(Radius.Control).background(c.primary) else Modifier.glass(Radius.Control)).press(text, shape = Radius.Control, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        if (ic != null) { Icon(ic, fg, 18.dp); Spacer(Modifier.width(Space.s)) }
        Txt(text, Type.button, Modifier.shrinkToFit(), color = fg)
    }
}

/** One-line text too wide for its room is scaled down to fit (centred) rather than cut: narrow screens, large fonts. */
fun Modifier.shrinkToFit() = layout { m, cs ->
    val p = m.measure(cs.copy(minWidth = 0, maxWidth = Constraints.Infinity))
    val w = minOf(p.width, cs.maxWidth)
    val k = w / p.width.coerceAtLeast(1).toFloat()
    layout(w, p.height) { p.placeWithLayer((w - p.width) / 2, 0) { scaleX = k; scaleY = k } }
}

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, strap: String = "", onMore: (() -> Unit)? = null) {
    Row(
        modifier.fillMaxWidth().padding(start = Space.l, end = Space.l, top = Space.xl, bottom = Space.m)
            .then(if (onMore != null) Modifier.press("$title, see all", onClick = onMore) else Modifier),
        verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(Space.xs),
    ) {
        // [strap]: the small line some shelves carry above their title ("SIMILAR TO")
        Column(Modifier.weight(1f, fill = false)) {
            if (strap.isNotEmpty()) Txt(strap, Type.caption, color = WT.c.onSecondary)
            // the arrow sits in the title's own line, centred on it (not on the strap, not on the row's bottom edge)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                Txt(title, Type.title, Modifier.weight(1f, fill = false))
                if (onMore != null) Icon(Icons.Chevron, WT.c.onSecondary, 16.dp)
            }
        }
    }
}

/**
 * A song row ([Rows.two] tall): 48dp art, title, artist; the playing one shows a small waveform instead of the title colour change.
 * [swipe]: slide right to add it to the queue, left to play it next (off in rows that sit in a sideways-scrolling shelf).
 */
@Composable
fun TrackRow(t: Track, modifier: Modifier = Modifier, index: Int? = null, swipe: Boolean = true, ring: Boolean = false, playlistId: String? = null, trailing: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    val c = WT.c
    val current = Playback.current?.id == t.id
    val dx = remember { androidx.compose.animation.core.Animatable(0f) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val reach = with(androidx.compose.ui.platform.LocalDensity.current) { 88.dp.toPx() } // how far a slide must go to count
    Box(modifier.fillMaxWidth().height(Rows.two)) {
        if (swipe) {
            // behind the row, only as wide as it has slid: the action, filled in once letting go would do it
            SwipeAction(Icons.AddToQueue, "Queue", Alignment.CenterStart, { dx.value }, reach)
            SwipeAction(Icons.PlayNext, "Play next", Alignment.CenterEnd, { -dx.value }, reach)
        }
        TrackRowContent(t, current, index, ring, playlistId, trailing, onClick, Modifier.graphicsLayer { translationX = dx.value }.then(
            if (!swipe) Modifier else Modifier.pointerInput(t.id) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        val v = dx.value
                        if (v >= reach) Playback.enqueue(t) else if (v <= -reach) Playback.playNext(t)
                        scope.launch { dx.animateTo(0f, Motion.small()) }
                    },
                    onDragCancel = { scope.launch { dx.animateTo(0f, Motion.small()) } },
                ) { ch, d ->
                    ch.consume()
                    val before = dx.value
                    // past the threshold it drags with resistance, and stops at 1.5× it
                    val next = (before + if (kotlin.math.abs(before) > reach) d * 0.35f else d).coerceIn(-reach * 1.5f, reach * 1.5f)
                    scope.launch { dx.snapTo(next) }
                    if ((kotlin.math.abs(before) < reach) != (kotlin.math.abs(next) < reach)) haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                }
            },
        ))
    }
}

/**
 * What a slide on a song row does, revealed behind it from [align]'s edge as far as [amount] px, on the Like button's
 * chip fill; once ≥ [reach] (letting go would do it) its icon and label go from dim to full strength and the icon grows.
 */
@Composable
internal fun androidx.compose.foundation.layout.BoxScope.SwipeAction(ic: Ic, label: String, align: Alignment, amount: () -> Float, reach: Float) {
    val c = WT.c
    val on by remember { androidx.compose.runtime.derivedStateOf { amount() >= reach } }
    val armed by androidx.compose.animation.core.animateFloatAsState(if (on) 1f else 0f, Motion.small(), label = "swipe")
    Box(
        Modifier.align(align).fillMaxHeight().padding(vertical = Space.xs)
            .layout { m, cs ->
                val w = amount().coerceAtLeast(0f).toInt()
                val p = m.measure(Constraints.fixed(w, cs.maxHeight))
                layout(w, cs.maxHeight) { p.place(0, 0) }
            }
            .drawBehind { drawOutline(Radius.Container.createOutline(size, layoutDirection, this), c.chip) }
            .graphicsLayer { clip = true; shape = Radius.Container },
        contentAlignment = if (align == Alignment.CenterStart) Alignment.CenterStart else Alignment.CenterEnd,
    ) {
        Row(
            Modifier.padding(horizontal = Space.l).graphicsLayer { alpha = (amount() / reach).coerceIn(0f, 1f) * (0.5f + 0.5f * armed) },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s),
        ) {
            Box(Modifier.graphicsLayer { val s = 1f + 0.15f * armed; scaleX = s; scaleY = s }) { Icon(ic, c.on, 18.dp) }
            Txt(label, Type.sub, color = c.on)
        }
    }
}

@Composable
private fun TrackRowContent(t: Track, current: Boolean, index: Int?, ring: Boolean, playlistId: String?, trailing: (@Composable () -> Unit)?, onClick: () -> Unit, modifier: Modifier) {
    val c = WT.c
    Row(
        modifier.fillMaxWidth().height(Rows.two).press(onLongClick = { TrackMenu.show(t, playlistId) }, feel = Feel.Row, onClick = onClick).padding(horizontal = Space.l),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.m),
    ) {
        if (index != null) Box(Modifier.width(24.dp), contentAlignment = Alignment.Center) {
            if (current) { if (ring) ProgressRing(24.dp, c.on); Icon(Icons.Playing, c.on, if (ring) 12.dp else 16.dp) }
            else Txt("$index", Type.sub, color = c.onSecondary)
        } else Box(contentAlignment = Alignment.Center) {
            // on album / playlist pages (ring) a video keeps its 16:9 frame (64×36) instead of a square crop; its title sits 16dp further in
            val w = if (ring && com.wetune.youtube.isVideoArt(t.art)) 64.dp else 48.dp
            val h = if (w > 48.dp) 36.dp else 48.dp
            Artwork(t.art, w, h, Radius.Small, hi = false)
            if (current) Box(Modifier.size(w, h).background(Color(0x66000000), Radius.Small), contentAlignment = Alignment.Center) {
                if (ring) ProgressRing(36.dp, Color.White)
                Icon(Icons.Playing, Color.White, if (ring) 14.dp else 18.dp)
            }
        }
        Column(Modifier.weight(1f)) {
            Txt(t.title, Type.row)
            Txt(t.artist, Type.sub, color = c.onSecondary)
        }
        if (trailing != null) trailing() else IconBtn(Icons.More, "More for ${t.title}", tint = c.onSecondary, size = 18.dp) { TrackMenu.show(t, playlistId) }
    }
}

/** The mini player's progress ring (a faint track, the played part bright) for the playing row; position changes only redraw it. */
@Composable
private fun ProgressRing(size: Dp, ink: Color) {
    val pos = com.wetune.rememberPosition()
    Spacer(Modifier.size(size).drawBehind {
        val sw = 2.dp.toPx()
        val r = this.size.minDimension / 2f - sw / 2f
        drawCircle(ink.copy(alpha = 0.18f), r, style = androidx.compose.ui.graphics.drawscope.Stroke(sw))
        val d = Playback.duration()
        if (d > 0) drawArc(
            ink, -90f, 360f * (pos.value.toFloat() / d).coerceIn(0f, 1f), false,
            androidx.compose.ui.geometry.Offset(center.x - r, center.y - r), androidx.compose.ui.geometry.Size(r * 2f, r * 2f),
            style = androidx.compose.ui.graphics.drawscope.Stroke(sw, cap = androidx.compose.ui.graphics.StrokeCap.Round),
        )
    })
}

/** 150dp square tile for albums / playlists / artists (artists are round). */
@Composable
fun Tile(card: Card, modifier: Modifier = Modifier, size: Dp = 150.dp, onClick: () -> Unit) {
    val round = card.subtitle.startsWith("Artist") || card.browseId.startsWith("UC")
    Column(modifier.width(size).press(card.title, onClick = onClick)) {
        Cover(card.art, size, if (round) size / 2 else Radius.container)
        Spacer(Modifier.height(Space.s))
        Txt(card.title, Type.row)
        if (card.subtitle.isNotEmpty()) Txt(card.subtitle, Type.sub, color = WT.c.onSecondary)
    }
}

/** Grouped list (spec §4, Apple-like): [Radius.container] corners, inset separators. */
@Composable
fun Group(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val base = glassFill().compositeOver(LocalSurfaceBase.current.takeOrElse { WT.c.bg })
    Column(modifier.padding(horizontal = Space.l).fillMaxWidth().glass(Radius.Container)) {
        androidx.compose.runtime.CompositionLocalProvider(LocalSurfaceBase provides base) { content() } // chips in a group step off it
    }
}

@Composable
fun GroupRow(title: String, modifier: Modifier = Modifier, ic: Ic? = null, value: String? = null, chevron: Boolean = true, last: Boolean = false, trailing: (@Composable () -> Unit)? = null, onClick: (() -> Unit)? = null) {
    val c = WT.c
    Column(if (onClick != null) modifier.press(title, feel = Feel.Row, onClick = onClick) else modifier) {
        // at least [Rows.one]; a long title wraps to a second line (small screens, large fonts) instead of being cut
        Row(Modifier.fillMaxWidth().heightIn(min = Rows.one).padding(horizontal = Space.l, vertical = Space.s), verticalAlignment = Alignment.CenterVertically) {
            if (ic != null) { Icon(ic, c.on, 20.dp); Spacer(Modifier.width(Space.m)) }
            Txt(title, Type.body, Modifier.weight(1f), lines = 2)
            // the value is measured first: capped at 55 % of the row so it can never squeeze the title to "On W…"
            if (value != null) Txt(value, Type.body, Modifier.padding(start = Space.s).layout { m, cs ->
                val p = m.measure(cs.copy(maxWidth = (cs.maxWidth * 0.55f).toInt()))
                layout(p.width, p.height) { p.place(0, 0) }
            }, color = c.onSecondary)
            if (trailing != null) trailing()
            if (chevron && onClick != null) { Spacer(Modifier.width(Space.s)); Icon(Icons.Chevron, c.onTertiary, 14.dp) }
        }
        if (!last) Box(Modifier.padding(start = if (ic != null) Space.l + 20.dp + Space.m else Space.l).fillMaxWidth().height(0.5.dp).background(c.separator))
    }
}

/** iOS-style switch: the knob stretches 27 → 33 dp while held and travels on a spring. Drawn only, never recomposed per frame. */
@Composable
fun Toggle(on: Boolean, label: String, onChange: (Boolean) -> Unit) {
    val c = WT.c
    val x = animateFloatAsState(if (on) 1f else 0f, Motion.knobTravel, label = "toggle")
    val source = remember { MutableInteractionSource() }
    val held by source.collectIsPressedAsState()
    val k = animateFloatAsState(if (held) 1f else 0f, if (held) Motion.knobIn else Motion.knobOut, label = "knob")
    Box(
        Modifier.size(51.dp, 31.dp).clip(Radius.Small)
            .drawBehind {
                drawRect(androidx.compose.ui.graphics.lerp(c.surfaceHigh, c.success, x.value.coerceIn(0f, 1f)))
                val s = k.value; val d = 27.dp.toPx(); val w = d + 6.dp.toPx() * s
                val left = 2.dp.toPx() + x.value * (20.dp.toPx() - 6.dp.toPx() * s)
                translate(left, 2.dp.toPx()) { drawOutline(Radius.Small.createOutline(Size(w, d), layoutDirection, this), Color.White) } // the knob nests at the same 10
            }
            .press(label, scale = 1f, source = source) { onChange(!on) }
            .semantics { stateDescription = if (on) "On" else "Off" },
    )
}

// ---- one bottom sheet for the whole app (song menus, pickers) ----------------------------------------------------

object Sheet {
    var content by mutableStateOf<(@Composable () -> Unit)?>(null); private set
    fun show(c: @Composable () -> Unit) { content = c }
    fun hide() { content = null }
}

object TrackMenu {
    /** Song actions; the sheet's body lives in Menus.kt. */
    fun show(t: Track, playlistId: String? = null) = Sheet.show { TrackMenuBody(t, playlistId) }
}

/**
 * Cover art of [w] × [h], cropped to fill it. A music video's thumbnail is first cut to its 16:9 picture (ytimg's 4:3
 * sizes letterbox it in black bars), then that picture fills the shape like a song cover, centred: a video among songs
 * looks like the songs. Shelves of only videos show them in 16:9 frames, where nothing is cut. [hi]: the large size.
 */
@Composable
fun Artwork(url: String?, w: Dp, h: Dp, shape: Shape, modifier: Modifier = Modifier, hi: Boolean = true, description: String? = null) {
    if (com.wetune.youtube.isVideoArt(url)) Box(modifier.size(w, h).clip(shape).background(WT.c.surface), contentAlignment = Alignment.Center) {
        // the smallest 16:9 picture that covers the shape; the shape's clip trims what spills over
        val pw = maxOf(w, h * 16f / 9f)
        AsyncImage(url, description, Modifier.requiredSize(pw, pw * 9f / 16f), contentScale = ContentScale.Crop)
    } else AsyncImage(
        (if (hi) com.wetune.youtube.hiRes(url) else null) ?: url, description,
        modifier.size(w, h).clip(shape).background(WT.c.surface), contentScale = ContentScale.Crop,
    )
}
