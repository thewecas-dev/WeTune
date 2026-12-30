package com.wetune.ui2.kit

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.wetune.Downloads
import com.wetune.Library
import com.wetune.sources.Track
import com.wetune.ui2.*

/** Sizes the Blocks board fixes for these controls (everything else is Space2 / Shape2). */
internal object Ctl {
    // the size rule: 16 beside a label (buttons, tags), 20 for rows, top bars, sheets, tabs and IconButton2, 24 only for
    // player transport and the mini player; nothing else, and a 48 touch area always
    val ICON = 24.dp // transport (Previous, Play, Next) and the mini player
    val SMALL = 20.dp // rows, top bars, tabs, fields, quick actions: IconButton2's default
    val TINY = 16.dp // beside a label: the Follow plus, the playing marker, tags
    val DOT = 4.dp // the "on" dot under a toggle icon
    val CHIP_H = 36.dp
    val CIRCLE = 44.dp // redesign: a round icon button on art or a tinted page
    val CIRCLE_S = 36.dp
    val PLAY_CIRCLE = 64.dp // the white Play circle in page headers
    val BAR = 56.dp // segmented control, fields, title bar, toast
    val SWITCH_W = 48.dp
    val SWITCH_H = 28.dp
    val KNOB = 20.dp
    val LINE = 4.dp // seek bar / volume line at rest
    val LINE_DRAG = 8.dp
}

/** The label style buttons use; Play's label is the Row size at Label weight (Blocks: 13.5 px, 600). */
internal val PlayLabel = Type2.row.copy(fontWeight = FontWeight.SemiBold)

/**
 * Press state for a control: live from [source], or [forced] (the Kit shows each state still). Returns pressed.
 */
@Composable
internal fun pressedOf(source: MutableInteractionSource, forced: Boolean?): Boolean {
    val live by source.collectIsPressedAsState()
    return forced ?: live
}

@Composable
internal fun pressScale(pressed: Boolean, up: Float = 1f): Float =
    animateFloatAsState(if (pressed) Motion2.PRESS_SCALE else up, if (pressed) Motion2.pressIn() else Motion2.pressOut(), label = "press").value

@OptIn(ExperimentalFoundationApi::class)
internal fun Modifier.tap(source: MutableInteractionSource, label: String, enabled: Boolean, role: Role = Role.Button, onLongClick: (() -> Unit)? = null, onClick: (() -> Unit)?): Modifier =
    if (onClick == null && onLongClick == null) this
    else combinedClickable(source, null, enabled = enabled, onClickLabel = label, role = role, onLongClick = onLongClick, onClick = onClick ?: {})

/** A spinner on the 24 grid: a faint ring and a turning quarter, the same footprint as the icon it replaces. */
@Composable
fun Spinner(tint: Color, size: Dp = Ctl.SMALL, progress: Float? = null) {
    val spin = if (progress == null) rememberInfiniteTransition(label = "spin").animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "turn") else null
    // read in its own layer's draw: a turn redraws the spinner alone, not the page (the glass's backdrop) round it
    Spacer(Modifier.size(size).graphicsLayer().drawBehind {
        val turn = spin?.value ?: 0f
        val w = Ic2.STROKE.dp.toPx()
        val r = this.size.minDimension * 8f / 24f
        val tl = Offset(center.x - r, center.y - r)
        drawCircle(tint.copy(alpha = Alpha2.TRACK), r, style = Stroke(w))
        drawArc(tint, -90f + turn, if (progress != null) 360f * progress.coerceIn(0f, 1f) else 90f, false, tl, Size(2 * r, 2 * r), style = Stroke(w, cap = StrokeCap.Round))
    })
}

/**
 * The Play capsule, 48 tall: the one main button on a page (album, playlist, artist, Home hero). Pressed = 97% and a
 * slightly darker fill; [label] and [ic] (null: none) when it says more than Play; loading = a spinner in the icon's place, same width; disabled = 38%.
 */
@Composable
fun PlayButton(playing: Boolean, modifier: Modifier = Modifier, loading: Boolean = false, enabled: Boolean = true, pressed: Boolean? = null, label: String = if (playing) "Pause" else "Play", ic: Ic2? = if (playing) Icons2.Pause else Icons2.Play, onClick: () -> Unit) {
    val c = T2.c
    val source = remember { MutableInteractionSource() }
    val down = pressedOf(source, pressed)
    val s = pressScale(down)
    Row(
        modifier.height(Space2.touch).graphicsLayer { scaleX = s; scaleY = s; alpha = if (enabled) 1f else Alpha2.DISABLED }
            .background(primaryFill(down), Shape2.capsule)
            .tap(source, label, enabled && !loading, onClick = onClick)
            .padding(start = Space2.gutter, end = Space2.l),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space2.s, Alignment.CenterHorizontally),
    ) {
        if (loading) Spinner(c.bg) else if (ic != null) Icon2(ic, c.bg, Ctl.SMALL)
        BasicText(label, style = PlayLabel.copy(color = c.bg), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

/**
 * A bare icon button: 48 touch, no box. [on] makes it a toggle: on = full white + a 4 dp dot under it, off = secondary
 * grey. Pressed = 97% at 52%; disabled = 38%.
 */
@Composable
fun IconButton2(
    ic: Ic2, label: String, modifier: Modifier = Modifier, tint: Color = T2.c.text, on: Boolean? = null,
    enabled: Boolean = true, pressed: Boolean? = null, size: Dp = Ctl.SMALL, source: MutableInteractionSource = remember { MutableInteractionSource() }, onClick: () -> Unit,
) {
    val c = T2.c
    val down = pressedOf(source, pressed)
    val s = pressScale(down)
    val ink = when (on) { null -> tint; true -> c.text; false -> c.text2 }
    Box(
        modifier.size(Space2.touch)
            .graphicsLayer { scaleX = s; scaleY = s; alpha = if (!enabled) Alpha2.DISABLED else if (down) Alpha2.PRESSED_ICON else 1f }
            .tap(source, label, enabled, onClick = onClick)
            .semantics { contentDescription = label; if (on != null) stateDescription = if (on) "On" else "Off" },
        contentAlignment = Alignment.Center,
    ) {
        Icon2(ic, ink, size)
        if (on == true) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = Space2.xs).size(Ctl.DOT).background(c.text, Shape2.rounded(Ctl.DOT / 2)))
    }
}

/** Like: the heart, filled Liked-red when the song is liked. Hook: Library.toggleLike (YouTube likes sync). */
@Composable
fun LikeButton(t: Track, modifier: Modifier = Modifier, pressed: Boolean? = null, source: MutableInteractionSource = remember { MutableInteractionSource() }, size: Dp = Ctl.SMALL) {
    val c = T2.c
    val liked = Library.isLiked(t)
    IconButton2(if (liked) Icons2.HeartOn else Icons2.Heart, if (liked) "Liked" else "Like", modifier, if (liked) c.liked else c.text, pressed = pressed, size = size, source = source) {
        Library.toggleLike(t)
    }
}

enum class DownloadState { None, Downloading, Done }

/** Which download glyph [t] shows. Hooks: Downloads.file / active / progress. */
fun downloadState(t: Track): DownloadState = when {
    t.id in Downloads.active -> DownloadState.Downloading
    Downloads.file(t).exists() -> DownloadState.Done
    else -> DownloadState.None
}

/** Download → a ring filling with progress → a tick. Tapping the tick removes the download (with Undo). */
@Composable
fun DownloadButton(t: Track, modifier: Modifier = Modifier, state: DownloadState = downloadState(t), enabled: Boolean = t.source != "local") {
    val c = T2.c
    val toasts = LocalToasts.current
    when (state) {
        DownloadState.Downloading -> Box(modifier.size(Space2.touch).semantics { contentDescription = "Downloading" }, contentAlignment = Alignment.Center) {
            Spinner(c.text, Ctl.SMALL, Downloads.progress[t.id])
        }
        DownloadState.Done -> IconButton2(Icons2.Downloaded, "Downloaded", modifier, enabled = enabled) {
            Downloads.delete(t)
            toasts.show("Download removed") { Downloads.download(t) }
        }
        DownloadState.None -> IconButton2(Icons2.Download, "Download", modifier, enabled = enabled) { Downloads.download(t) }
    }
}

/** Library and Search result filters (redesign, refs 8 and 17): a scrolling row of pills, the chosen one solid; a sort button at the end. */
@Composable
fun FilterRow(options: List<String>, selected: Int, modifier: Modifier = Modifier, onSort: (() -> Unit)? = null, onSelect: (Int) -> Unit) {
    Row(modifier.fillMaxWidth().height(Space2.touch).padding(end = Space2.xs), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).then(Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState())).padding(horizontal = Space2.gutter),
            horizontalArrangement = Arrangement.spacedBy(Space2.s), verticalAlignment = Alignment.CenterVertically,
        ) {
            options.forEachIndexed { i, o ->
                Chip(o, Modifier.semantics { stateDescription = if (i == selected) "Selected" else "" }, selected = i == selected) { onSelect(i) }
            }
        }
        if (onSort != null) CircleButton(Icons2.Sort, "Sort", size = Ctl.CIRCLE_S, onClick = onSort)
    }
}

/**
 * Two to four choices that switch a view: the navbar's tabs capsule, shorter (2026-12-17, the user). Its frost, tint and
 * hairline ([glassPanes]), corner ([BarGeometry]), selected segment, glide and sliding finger ([TabGlide]), and inks
 * ([tabInk]), so the two can't drift. [bd]: what's behind it, recorded: by default the page's ground (none: it reads as the navbar
 * over a plain page); Now Playing gives its room's, with its frost's [tint].
 */
@Composable
fun Segmented(
    options: List<String>, selected: Int, modifier: Modifier = Modifier,
    bd: com.wetune.ui2.Backdrop? = com.wetune.ui2.LocalGround.current, tint: (() -> Color?)? = null,
    onSelect: (Int) -> Unit,
) {
    val c = T2.c
    val flat = com.wetune.ui2.rememberBackdrop(plain = 1f) // never recorded: only the tint shows
    val inset = BarGeometry.INSET.dp
    val corner = BarGeometry.corner(LocalScreenCorner.current.value, Space2.touch.value).dp
    val glide = rememberTabGlide(selected)
    val density = LocalDensity.current.density
    val width = remember { floatArrayOf(0f) } // dp
    Row(
        modifier.fillMaxWidth().height(Space2.touch).selectableGroup().onSizeChanged { width[0] = it.width / density }
            .glassPanes(bd ?: flat, tint) { size ->
                val r = Rect(Offset.Zero, size)
                listOf(Pane(r, corner.toPx(), seg = TabSlide.segment(r, inset.toPx(), glide.at.value, options.size), segCorner = Shape2.concentric(corner, inset).toPx()))
            }
            .tabSlide(glide, selected, selected, options.size, { width[0] }, onSelect = onSelect)
            .padding(horizontal = inset), // only sideways: a tab takes touches over the whole height
    ) {
        options.forEachIndexed { i, o ->
            Box(
                Modifier.weight(1f).fillMaxHeight().semantics { this.selected = i == selected }
                    .tap(remember { MutableInteractionSource() }, o, true, Role.Tab) { onSelect(i) },
                contentAlignment = Alignment.Center,
            ) { BasicText(o, style = Type2.label.copy(color = c.tabInk(i == (glide.hover ?: selected))), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }
        }
    }
}

/** Chips (redesign, refs 8 and 17): 36 tall pills. Selected = solid ink with dark text (like Play); the rest translucent. */
@Composable
fun Chip(text: String, modifier: Modifier = Modifier, selected: Boolean = false, enabled: Boolean = true, pressed: Boolean? = null, onClick: () -> Unit) {
    val c = T2.c
    val source = remember { MutableInteractionSource() }
    val down = pressedOf(source, pressed)
    val s = pressScale(down)
    // 2026-12-11, the user: the pills wear the frost of what's around them, always. Beside the page (Search's pinned row)
    // the navbar's glass of the app backdrop + its tint + hairline; in a page the secondary buttons' frost (the sort
    // button's). It used to blur only the page's dim cover wash at a thinner tint, so it matched neither. Selected: the primary fill.
    val bd = LocalChromeBackdrop.current
    val frost = if (bd != null) (if (down) c.fillPressed else Color.Transparent) else frostFill(down)
    val primary = primaryFill()
    val bg by animateColorAsState(if (selected) primary else frost, Motion2.fade(), label = "chip")
    Box(
        modifier.height(Ctl.CHIP_H).graphicsLayer { scaleX = s; scaleY = s; alpha = if (enabled) 1f else Alpha2.DISABLED }
            .then(if (bd != null && !selected) Modifier.glass(bd, Ctl.CHIP_H / 2) else Modifier)
            .background(bg, Shape2.capsule).then(if (selected || bd != null || LocalPageField.current != null) Modifier else Modifier.border(Dp.Hairline, c.separator, Shape2.capsule))
            .tap(source, text, enabled, onClick = onClick).padding(horizontal = Space2.gutter),
        contentAlignment = Alignment.Center,
    ) { BasicText(text, style = Type2.label.copy(color = if (selected) c.bg else c.text)) }
}

/**
 * Redesign (refs 18–21): the round white Play, a dark glyph; the centre of a header's or the player's button row.
 * [touch]: a larger touch area around a smaller circle (Home's song shelves: 36 drawn on a 44 target).
 */
@Composable
fun PlayCircle(playing: Boolean, modifier: Modifier = Modifier, size: Dp = Ctl.PLAY_CIRCLE, loading: Boolean = false, touch: Dp = size, icon: Dp = Ctl.ICON, label: String? = null, onClick: () -> Unit) {
    val c = T2.c
    val source = remember { MutableInteractionSource() }
    val down = pressedOf(source, null)
    val s = pressScale(down)
    Box(
        modifier.size(touch).graphicsLayer { scaleX = s; scaleY = s }
            .tap(source, label ?: if (playing) "Pause" else "Play", !loading, onClick = onClick)
            .padding((touch - size) / 2).background(primaryFill(down), Shape2.capsule),
        contentAlignment = Alignment.Center,
    ) { if (loading) Spinner(c.bg, icon) else Icon2(if (playing) Icons2.Pause else Icons2.Play, c.bg, icon) }
}

/** Redesign (refs 19–21): an icon in a translucent circle. [on]: a toggle, the circle solid when on. */
@Composable
fun CircleButton(ic: Ic2, label: String, modifier: Modifier = Modifier, tint: Color = T2.c.text, size: Dp = Ctl.CIRCLE, on: Boolean? = null, enabled: Boolean = true, onClick: () -> Unit) {
    val c = T2.c
    val source = remember { MutableInteractionSource() }
    val down = pressedOf(source, null)
    val s = pressScale(down)
    val bd = LocalChromeBackdrop.current // beside the page (Library's pinned row): the navbar's glass, as the pills beside it
    Box(
        modifier.size(size).graphicsLayer { scaleX = s; scaleY = s; alpha = if (enabled) 1f else Alpha2.DISABLED }
            .then(when {
                on == true -> Modifier.background(primaryFill(down), Shape2.capsule)
                bd != null -> Modifier.glass(bd, size / 2).background(if (down) c.fillPressed else Color.Transparent, Shape2.capsule)
                else -> Modifier.frostButton(Shape2.capsule, down)
            })
            .tap(source, label, enabled, onClick = onClick)
            .semantics { contentDescription = label; if (on != null) stateDescription = if (on) "On" else "Off" },
        contentAlignment = Alignment.Center,
    ) { Icon2(ic, if (on == true) c.bg else tint, Ctl.SMALL) }
}

/** A circle around any 48 control (the download states, the like heart): the same translucent fill as [CircleButton]. */
@Composable
fun Circled(modifier: Modifier = Modifier, content: @Composable () -> Unit) =
    Box(modifier.size(Space2.touch).frostButton(Shape2.capsule), contentAlignment = Alignment.Center) { content() }

/** Redesign (ref 19's Shuffle): a translucent pill with an icon and a label, 48 tall; the partner of the white Play pill. */
@Composable
fun PillButton(ic: Ic2?, label: String, modifier: Modifier = Modifier, on: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val c = T2.c
    val source = remember { MutableInteractionSource() }
    val down = pressedOf(source, null)
    val s = pressScale(down)
    Row(
        modifier.height(Space2.touch).graphicsLayer { scaleX = s; scaleY = s; alpha = if (enabled) 1f else Alpha2.DISABLED }
            .frostButton(Shape2.capsule, down).tap(source, label, enabled, onClick = onClick)
            .semantics { stateDescription = if (on) "On" else "" }.padding(horizontal = if (narrowScreen()) Space2.gutter else Space2.l),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space2.s, Alignment.CenterHorizontally),
    ) {
        if (ic != null) Icon2(ic, c.text, Ctl.SMALL)
        BasicText(label, style = PlayLabel.copy(color = c.text), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

/** Redesign (refs 21, 24): a small translucent pill caption over art or a tinted page. */
@Composable
fun PillTag(text: String, modifier: Modifier = Modifier, ink: Color = T2.c.text2, ic: Ic2? = null) =
    Row(
        modifier.height(Space2.l + Space2.xs).frostButton(Shape2.capsule).padding(horizontal = Space2.m),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space2.xs),
    ) {
        if (ic != null) Icon2(ic, ink, Ctl.TINY)
        BasicText(text, style = Type2.caption.copy(color = ink), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }

/** Quiet actions (Undo, Try again, See all, Follow): the label style, no box. Pressed = tertiary. */
@Composable
fun TextButton2(
    label: String, modifier: Modifier = Modifier, color: Color = T2.c.text, leading: Ic2? = null, chevron: Boolean = false,
    enabled: Boolean = true, pressed: Boolean? = null, onClick: () -> Unit,
) {
    val c = T2.c
    val source = remember { MutableInteractionSource() }
    val ink = if (pressedOf(source, pressed)) c.text3 else color
    Row(
        modifier.height(Space2.touch).graphicsLayer { alpha = if (enabled) 1f else Alpha2.DISABLED }.tap(source, label, enabled, onClick = onClick).padding(horizontal = Space2.s),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space2.xs),
    ) {
        if (leading != null) Icon2(leading, ink, Ctl.TINY)
        BasicText(label, style = Type2.label.copy(color = ink))
        if (chevron) Icon2(Icons2.Chevron, ink, Ctl.TINY)
    }
}

/**
 * The one switch: 48×28 track, 20 dp knob, both corners from Screen corner ([Shape2.switchTrack], [Shape2.switchKnob]:
 * a capsule on round screens, a rounded rectangle on square ones). On = white track, dark knob.
 */
@Composable
fun Switch2(on: Boolean, modifier: Modifier = Modifier) {
    val c = T2.c
    val k by animateFloatAsState(if (on) 1f else 0f, Motion2.glide(), label = "switch")
    val screen = LocalScreenCorner.current
    Spacer(modifier.size(Ctl.SWITCH_W, Ctl.SWITCH_H).drawBehind {
        val r = Shape2.switchTrack(screen, Ctl.SWITCH_H).toPx()
        val knob = Ctl.KNOB.toPx()
        val pad = Space2.xs.toPx()
        val bw = (Space2.xs / 2).toPx() // the off track's outline: half the inset, so the knob sits 2 inside it
        if (k > 0f) drawRoundRect(c.text.copy(alpha = k), cornerRadius = CornerRadius(r))
        if (k < 1f) drawRoundRect(c.text3.copy(alpha = c.text3.alpha * (1f - k)), Offset(bw / 2, bw / 2), Size(size.width - bw, size.height - bw), CornerRadius(r - bw / 2), style = Stroke(bw))
        val x = pad + (size.width - 2 * pad - knob) * k
        drawRoundRect(androidx.compose.ui.graphics.lerp(c.text3, c.bg, k), Offset(x, (size.height - knob) / 2), Size(knob, knob), CornerRadius(Shape2.switchKnob(screen, Ctl.SWITCH_H, Space2.xs, Ctl.KNOB).toPx()))
    })
}

/** mm:ss, the caption under seek bars. */
fun clock(ms: Long): String = (ms.coerceAtLeast(0) / 1000).let { "%d:%02d".format(it / 60, it % 60) }

/** A song's length as [clock]; a placeholder while it isn't known (0). */
fun lengthClock(ms: Long): String = if (ms > 0) clock(ms) else "–:––"

/** What's left of a [length] at [at], in the whole seconds both show: together they are always the length (0:00 and all of it at the start). */
fun leftClock(at: Long, length: Long): String = if (length > 0) "−" + clock((length / 1000 - at / 1000) * 1000) else lengthClock(length)

/**
 * The line under seek bars and the volume: [fill] (a gradient spans the whole line) over a [track], 4 dp (8 while dragging), corner 4. Tap or drag sets it;
 * [onChange] while dragging, [onDone] on release. [buffered] draws a middle layer (seek bar). [moving]: the value read while drawing, for one that glides. [light]: it's loading.
 */
@Composable
fun Line2(
    value: Float, fill: androidx.compose.ui.graphics.Brush, track: Color, modifier: Modifier = Modifier, buffered: Float = 0f, bufferedColor: Color = track,
    dragging: Boolean? = null, label: String = "", onChange: ((Float) -> Unit)? = null, onDone: ((Float) -> Unit)? = null,
    thickness: Dp = Ctl.LINE, waves: Int = 0, thumb: Boolean = false, phase: () -> Float = { 0f }, swell: () -> Float = { 1f },
    mark: LineMark? = null, moving: (() -> Float)? = null, light: com.wetune.ui2.BarLight? = null,
) {
    // [thickness], [waves] (the played part as 1..3 moving sine waves; [phase] 0..1 moves them), [thumb]: Now Playing's
    // Look › Seek bar (Line · Thick · Wave · Layered waves); [swell] 0..1 eases the waves flat (paused)
    var live by remember { mutableStateOf<Float?>(null) }
    val wave = remember { androidx.compose.ui.graphics.Path() }
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    val drag = dragging ?: (live != null)
    val h by animateFloatAsState(if (drag) 1f else 0f, Motion2.fade(), label = "line")
    var width by remember { mutableFloatStateOf(1f) }
    fun at(x: Float) = (x / width).coerceIn(0f, 1f)
    Spacer(
        modifier.fillMaxWidth().height(Space2.l).semantics { contentDescription = label }
            .then(if (onChange == null && onDone == null) Modifier else Modifier
                .pointerInput(Unit) { width = size.width.toFloat(); detectTapGestures { at(it.x).let { f -> change?.invoke(f); done?.invoke(f) } } }
                .pointerInput(Unit) {
                    width = size.width.toFloat()
                    detectHorizontalDragGestures(
                        onDragStart = { live = at(it.x) },
                        onDragEnd = { live?.let { done?.invoke(it) }; live = null },
                        onDragCancel = { live = null },
                    ) { ch, _ -> ch.consume(); live = at(ch.position.x).also { change?.invoke(it) } }
                })
            .drawBehind {
                val th = (thickness + (Ctl.LINE_DRAG - thickness) * h).toPx()
                val y = (size.height - th) / 2
                val r = CornerRadius(th / 2) // round caps
                val v = live ?: moving?.invoke() ?: value
                val x = size.width * v.coerceIn(0f, 1f)
                val wavy = waves > 0 && h < 0.5f && swell() > 0f
                // waves: the unplayed part only is the straight track (none under the wave)
                val from = if (wavy) x else 0f
                fun wave(k: Int, ink: androidx.compose.ui.graphics.Brush, stroke: Float, lo: Float = 0f, hi: Float = x, alpha: Float = 1f) {
                    val layered = waves > 1
                    val pts = WaveMath.points(x, size.height, th, WaveMath.amp(k).dp.toPx() * swell(), WaveMath.len(k).dp.toPx(), phase() + WaveMath.offset(k), layered, (if (layered) 3 else 1).dp.toPx(), lo, hi)
                    wave.reset()
                    if (pts.isNotEmpty()) wave.moveTo(pts[0], pts[1])
                    val n = pts.size / 2
                    // Catmull-Rom through the points as cubics: smooth curves from a coarse step
                    fun px(j: Int) = pts[2 * j.coerceIn(0, n - 1)]
                    fun py(j: Int) = pts[2 * j.coerceIn(0, n - 1) + 1]
                    for (i in 0 until n - 1) {
                        wave.cubicTo(
                            px(i) + (px(i + 1) - px(i - 1)) / 6, py(i) + (py(i + 1) - py(i - 1)) / 6,
                            px(i + 1) - (px(i + 2) - px(i)) / 6, py(i + 1) - (py(i + 2) - py(i)) / 6, px(i + 1), py(i + 1),
                        )
                    }
                    drawPath(wave, ink, alpha, style = Stroke(stroke, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
                }
                drawRoundRect(track, Offset(from, y), Size(size.width - from, th), r)
                if (buffered > v) drawRoundRect(bufferedColor, Offset(from, y), Size(size.width * buffered.coerceIn(0f, 1f) - from, th), r)
                val on = light?.rest ?: 1f
                if (!wavy) drawRoundRect(fill, Offset(0f, y), Size(x, th), r, alpha = on)
                else for (k in waves - 1 downTo 0) wave(k, fill, th, alpha = WaveMath.alpha(k) * on) // the back wave first, the crisp front one over it
                if (light != null && light.k.value > 0f) { // along the bar's own shape
                    val b = light.brush(track.copy(alpha = 1f), 0f, size.width)
                    if (wavy) wave(0, b, th)
                    drawRoundRect(b, Offset(from, y), Size(size.width - from, th), r)
                }
                if (mark != null && waves > 0) { // the same wave and track, a little stronger, with round ends
                    val a = size.width * mark.from; val b = size.width * mark.to
                    val mt = th * LineMark.WIDER
                    val my = (size.height - mt) / 2
                    val m = minOf(b, x)
                    if (m > a) if (wavy) wave(0, androidx.compose.ui.graphics.SolidColor(mark.ink), mt, a + mt / 2, m - mt / 2) else drawRoundRect(mark.ink, Offset(a, my), Size(m - a, mt), CornerRadius(mt / 2))
                    if (b > x) maxOf(a, x).let { drawRoundRect(mark.ink, Offset(it, my), Size(b - it, mt), CornerRadius(mt / 2)) }
                }
                // Line: the thumb always; the others only while dragging
                val ta = if (thumb) 1f else h
                if (ta > 0f) drawCircle(fill, th / 2 + 4.dp.toPx(), Offset(x, size.height / 2), ta)
            },
    )
}

/** A stretch of a wavy [Line2] that stands out (the best part), [from]..[to] of its width, in [ink]. */
class LineMark(val from: Float, val to: Float, val ink: Color) {
    companion object {
        const val WIDER = 1.4f // a wave's marked stretch against its stroke
    }
}

/**
 * The seek bar's waves, pure so they're tested: the played part (0..[x]) as a sine wave of stroke [stroke] centred in
 * [height]. Its points run from stroke/2 to x − stroke/2, so the round caps end exactly at 0 and at the thumb; the
 * amplitude is held so the stroke never leaves the height; it tapers to the track's line at both ends ([layered]: over
 * a whole wavelength, so two waves on one baseline meet the line calmly at the start and at the thumb).
 * Layered waves (2026-12-14, redesigned): two only, the crisp front one (k 0) and a wider, softer back one (k 1) at 30 %.
 */
object WaveMath {
    fun amp(k: Int): Float = if (k == 0) WAVE_AMP else WAVE_AMP + 1f // dp: 3, the back one 4
    fun len(k: Int): Float = if (k == 0) WAVE_LEN else WAVE_LEN * 1.6f // dp: 28, the back one ≈ 45
    fun alpha(k: Int): Float = if (k == 0) 1f else 0.3f
    fun offset(k: Int): Float = if (k == 0) 0f else 0.35f // the back wave's phase lead, in turns

    /** x, y pairs. [phase]: whole turns; [step]: px between points; [lo]..[hi]: only that stretch, on the same curve. Empty when the played part (or the stretch) is shorter than the stroke. */
    fun points(x: Float, height: Float, stroke: Float, amp: Float, wl: Float, phase: Float, layered: Boolean, step: Float, lo: Float = 0f, hi: Float = x): FloatArray {
        val a = stroke / 2; val b = x - stroke / 2
        val s = maxOf(a, lo); val e = minOf(b, hi)
        if (e <= s || wl <= 0f) return FloatArray(0)
        val cy = height / 2
        val am = minOf(amp, (height - stroke) / 2).coerceAtLeast(0f)
        val n = maxOf(1, ((e - s) / step.coerceAtLeast(0.5f)).toInt())
        val taper = if (layered) wl else wl / 2
        return FloatArray((n + 1) * 2).also { out ->
            for (i in 0..n) {
                val px = s + (e - s) * i / n
                val env = minOf(px - a, b - px).div(taper).coerceIn(0f, 1f).let { t -> t * t * (3 - 2 * t) }
                out[2 * i] = px
                out[2 * i + 1] = cy + am * env * kotlin.math.sin(((px / wl) + phase) * 2 * Math.PI).toFloat()
            }
        }
    }
}

private const val WAVE_AMP = 3f // dp, the first wave's height
private const val WAVE_LEN = 28f // dp, the first wave's length

/** The audio room's volume line: seek-bar geometry with a neutral white fill on a 16% track, speaker icon, value. */
@Composable
fun VolumeLine(value: Float, modifier: Modifier = Modifier, onChange: (Float) -> Unit) {
    val c = T2.c
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space2.m)) {
        Icon2(Icons2.Volume, c.text2, Ctl.SMALL)
        Line2(value, androidx.compose.ui.graphics.SolidColor(c.text), c.text.copy(alpha = Alpha2.NEUTRAL_TRACK), Modifier.weight(1f), label = "Volume ${(value * 100).toInt()}%", onChange = onChange, onDone = onChange)
        BasicText("${(value * 100).toInt()}", Modifier.widthIn(min = Space2.l), style = Type2.caption.copy(color = c.text3))
    }
}

/** What a field shows for [value]: [shown] untouched (cursor, keyboard composition) while the text is what was typed; text set from outside puts the cursor at its end. */
internal fun fieldValue(shown: TextFieldValue?, value: String): TextFieldValue =
    if (shown?.text == value) shown else TextFieldValue(value, TextRange(value.length))

/**
 * A field: 56 tall at the card corner, Surface (or [background], e.g. glass for Search). Optional [label] as a caption
 * inside (the playlist name field), a leading icon, and a clear button once there's text.
 */
@Composable
fun Field2(
    value: String, onChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier, label: String? = null,
    leading: Ic2? = null, background: Modifier? = null, focus: androidx.compose.ui.focus.FocusRequester? = null, onClear: (() -> Unit)? = { onChange("") },
    onSearch: (() -> Unit)? = null, // the keyboard's Search key
    password: Boolean = false, // hides the text, password keyboard
) {
    val c = T2.c
    var shown by remember { mutableStateOf(fieldValue(null, value)) }
    val field = fieldValue(shown, value)
    SideEffect { if (shown != field) shown = field }
    Row(
        modifier.fillMaxWidth().height(Ctl.BAR).then(background ?: Modifier.background(c.surface, Shape2.capsule)) // redesign: fields are pills
            .padding(start = Space2.gutter, end = Space2.xs),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space2.m),
    ) {
        if (leading != null) Icon2(leading, c.text2, Ctl.SMALL)
        if (label != null) BasicText(label, style = Type2.caption.copy(color = c.text3))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) BasicText(placeholder, style = Type2.row.copy(color = c.text3), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            BasicTextField(
                field, { val typed = it.text != shown.text; shown = it; if (typed) onChange(it.text) },
                Modifier.fillMaxWidth().then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
                    // opened again: the cursor at the end (a tap on the text focuses first, then places its own cursor)
                    .onFocusChanged { if (it.isFocused) shown = shown.copy(selection = TextRange(shown.text.length)) }.semantics { contentDescription = label ?: placeholder },
                textStyle = Type2.row.copy(color = c.text), singleLine = true, cursorBrush = SolidColor(c.text),
                keyboardOptions = when {
                    password -> androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password)
                    onSearch != null -> androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search)
                    else -> androidx.compose.foundation.text.KeyboardOptions.Default
                },
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { onSearch?.invoke() }),
                visualTransformation = if (password) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
            )
        }
        if (onClear != null && value.isNotEmpty()) IconButton2(Icons2.Close, "Clear", tint = c.text2, size = Ctl.SMALL, onClick = onClear)
        else if (onClear != null) Spacer(Modifier.width(Space2.xs))
    }
}

/**
 * The frosted button surface (2026-12-11, the user: "any button that has a background… the same frosty effect we have
 * in the navbar"): the frost's colour (LocalFrostTint: the page's or song's cover tint) a step toward the ink so it
 * stands off the page, and the navbar's 1 px hairline. One rule for round buttons, pills, chips, tags, the sheets'
 * cards and quick actions. shortcut: no blur behind it: these sit inside the page, which is the glass's own backdrop
 * (blurring it there would record itself); the blurred frost stays on things beside the page (bars, title buttons, sheets).
 * On a cover-coloured page ([LocalPageField]) it is a light see-through layer instead, with no hairline ([lighter]).
 */
@Composable
fun frostFill(pressed: Boolean = false): Color = animateColorAsState(frostTarget(pressed), Motion2.fade(), label = "frostFill").value

/** [frostFill] without the animation: the pressed wash of rows (cover-tinted, never the neutral dark Raised; 2026-12-11, the user). */
@Composable
fun frostTarget(pressed: Boolean): Color {
    val c = T2.c
    LocalPageField.current?.let { return remember(c, it, pressed) { lighter(c, it, pressed) } }
    return com.wetune.ui2.Tint.calm(LocalFrostTint.current(), c.frost)?.let { androidx.compose.ui.graphics.lerp(it, c.text, if (pressed) FROST_LIFT_PRESSED else FROST_LIFT).copy(alpha = FROST_ALPHA) }
        ?: if (pressed) c.fillPressed else c.fill
}

/**
 * A secondary surface on a cover-coloured page: white, see-through, so whatever lies behind it shows, lighter (2026-12-29, the user's samples:
 * "not darker, rather a lighter version", and never opaque). On a card it lies over the card's own, a step lighter again. On a vivid [page] a little more of it, or it couldn't be seen ([shows]). Pure, so it's tested.
 */
internal fun lighter(c: Colors2, page: Color, pressed: Boolean = false): Color =
    if (!c.dark) Color.White.copy(alpha = if (pressed) 0.35f else 0.6f) // light: pressed sinks back toward the page
    else c.fill.shows(page, 1.12f).let { if (pressed) it.copy(alpha = it.alpha + c.fillPressed.alpha - c.fill.alpha) else it }

/** This see-through white, with only as much more of it as [on] needs to be told from it by [least] : 1: a pure blue hardly gets lighter from a little white. */
internal fun Color.shows(on: Color, least: Float): Color {
    var a = alpha
    while (a < 0.9f && com.wetune.ui.contrast(copy(alpha = a).compositeOver(on), on) < least) a += 0.01f
    return copy(alpha = a)
}

/** The inks on a card ([lighter]) over a cover-coloured [page]: small text at 4.5 : 1, plain white where the ink itself hasn't that; a neutral page (null): [Colors2.onRaised]. */
internal fun Colors2.onCard(page: Color?): Colors2 = if (page == null) onRaised() else onField(lighter(this, page).compositeOver(page))

/** [frostFill] behind this, in [shape], with the hairline (none on a cover-coloured page). */
@Composable
fun Modifier.frostButton(shape: androidx.compose.ui.graphics.Shape, pressed: Boolean = false): Modifier =
    background(frostFill(pressed), shape).then(if (LocalPageField.current != null) Modifier else Modifier.border(Dp.Hairline, T2.c.hairline, shape))

private const val FROST_LIFT = 0.1f
private const val FROST_LIFT_PRESSED = 0.18f
private const val FROST_ALPHA = 0.72f

/**
 * The PRIMARY button fill (2026-12-11, the user, ref 25's Follow): solid, no frost: the cover's hue (LocalFrostTint)
 * in the button's fixed tone ([Accent2.button]), so it reads as a filled button and the ink on it ([Colors2.bg]) keeps high
 * contrast. Play, Follow, the selected chip and segment, a toggle that's on. No cover tint: the plain ink (white).
 * Secondary buttons take [frostButton].
 */
@Composable
fun primaryFill(pressed: Boolean = false, tint: Color? = LocalFrostTint.current()): Color {
    val c = T2.c
    val target = tint?.let { Accent2.button(it, c.dark, pressed) }
        ?: if (pressed) c.playPressed else c.text
    return animateColorAsState(target, Motion2.fade(), label = "primaryFill").value
}

/**
 * A row's pressed wash (sheet rows, menus, lists; 2026-12-11, the user: never a plain dark background): the cover tint
 * lifted a clear step toward the ink, so it reads over the frosted cards; no tint: the neutral pressed fill.
 */
@Composable
fun rowPress(): Color {
    val c = T2.c
    return com.wetune.ui2.Tint.calm(LocalFrostTint.current(), c.frost)?.let { androidx.compose.ui.graphics.lerp(it, c.text, ROW_LIFT).copy(alpha = FROST_ALPHA) } ?: c.fillPressed
}

private const val ROW_LIFT = 0.28f
