package com.wetune.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background

import androidx.compose.ui.semantics.selected
import androidx.compose.foundation.layout.heightIn
import com.wetune.ui.Feel
import com.wetune.ui.Rows
import com.wetune.ui.Space
import androidx.compose.ui.text.drawText
import com.wetune.ui.press
import com.wetune.ui.barGesture
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.clip
import com.wetune.ui.Radius
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import com.wetune.Settings
import com.wetune.ui.Caption
import com.wetune.ui.Group
import com.wetune.ui.GroupRow
import com.wetune.ui.Icon
import com.wetune.ui.Icons
import com.wetune.ui.Motion
import com.wetune.ui.Toggle
import com.wetune.ui.Txt
import com.wetune.ui.Type
import com.wetune.ui.WT
import kotlin.math.roundToInt

internal val SeekStyles = listOf("thin" to "Line", "thick" to "Thick", "wave" to "Wave", "waves" to "Layered waves")

internal val Aspects = listOf("1:1" to "Square", "3:4" to "3:4", "9:16" to "Tall 9:16", "fill" to "Fill the space")

internal val Lines = listOf("0" to "None", "1" to "One line", "3" to "Three lines")

internal fun nameOf(list: List<Pair<String, String>>, key: String) = list.firstOrNull { it.first == key }?.second ?: key

/**
 * Sung line (Settings.lyricsSung, Customize › Lyrics) and Title colour (Settings.titleColor, Customize › Now Playing): [SungColors] as circles in the playing cover's colours ([pickerColors]), as they read on a dark card. The
 * chosen one has a ring.
 */
@Composable
internal fun SungColourPicker(value: String, what: String, set: (String) -> Unit) {
    val c = WT.c
    val samples = pickerColors()
    val chosen = value.takeIf { k -> SungColors.any { it.first == k } } ?: "cover"
    Row(Modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = Space.xs), horizontalArrangement = Arrangement.SpaceBetween) {
        SungColors.forEach { (key, label) ->
            val on = key == chosen
            val brush = sungBrushOf(key, samples, Color(0xFF101011), true)
            val fill = Color.White // White: plain text
            Column(
                Modifier.width(52.dp).semantics { selected = on }.press("$label $what" + if (on) ", chosen" else "", shape = Radius.Control) { set(key) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.size(44.dp).border(2.dp, if (on) c.on else Color.Transparent, Radius.Control).padding(Space.xs).clip(Radius.Small) // 14 − 4 → 10
                        .drawBehind { if (brush != null) drawRect(brush) else drawRect(fill) }
                        .border(0.5.dp, c.separator, Radius.Small),
                )
                Spacer(Modifier.height(Space.xs))
                Txt(label, Type.caption, Modifier.wrapContentWidth(unbounded = true), color = if (on) c.on else c.onSecondary)
            }
        }
    }
}

/**
 * The picked chip or segment's fill and ink in Customize: the playing cover's accent, lifted as Now Playing lifts it
 * ([liftTone]), with dark or light ink, whichever reads; the plain ink on the page with nothing playing.
 */
@Composable
internal fun chipColors(): Pair<Color, Color> {
    val c = WT.c
    val tone = com.wetune.Playback.current?.let { coverTones(coverColors(it.art))?.first }
    return remember(tone, c.on, c.bg) {
        if (tone == null) c.on to c.bg
        else liftTone(tone, c.on.luminance() > 0.5f).let { f -> f to if (f.luminance() > 0.4f) Color(0xFF111111) else Color.White }
    }
}

/** A titled row of choices as wrapping chips (never truncated); the picked one solid, in the cover's accent. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun Segments(title: String?, options: List<Pair<String, String>>, value: String, last: Boolean = false, note: String? = null, onPick: (String) -> Unit) {
    val c = WT.c
    val pick = chipColors()
    Column(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = Space.l, vertical = Space.m), verticalArrangement = Arrangement.spacedBy(Space.m)) {
            if (title != null) Column {
                Txt(title, Type.body)
                if (note != null) Txt(note, Type.sub, color = c.onSecondary, lines = 2)
            }
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.s), verticalArrangement = Arrangement.spacedBy(Space.s)) {
                options.forEach { (k, label) ->
                    val on = k == value
                    val off = com.wetune.ui.glassFill()
                    val bg by androidx.compose.animation.animateColorAsState(if (on) pick.first else off, Motion.small(), label = "chip")
                    val ink by androidx.compose.animation.animateColorAsState(if (on) pick.second else c.on, Motion.small(), label = "chipInk")
                    Box(
                        Modifier.height(Rows.target).clip(Radius.Control).drawBehind { drawRect(bg) }
                            .semantics { selected = on }.press(label + if (on) ", chosen" else "", shape = Radius.Control) { onPick(k) }.padding(horizontal = Space.l),
                        contentAlignment = Alignment.Center,
                    ) { Txt(label, Type.sub.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium), color = ink) }
                }
            }
        }
        if (!last) Box(Modifier.padding(start = Space.l).fillMaxWidth().height(0.5.dp).background(c.separator))
    }
}

@Composable
internal fun Note(text: String) = Txt(text, Type.sub, Modifier.padding(start = Space.xxl, end = Space.xxl, top = Space.s), color = WT.c.onSecondary, lines = Int.MAX_VALUE)

/** A switch row: a tap anywhere on it flips the switch. */
@Composable
internal fun SwitchRow(title: String, on: Boolean, last: Boolean = false, note: String? = null, set: (Boolean) -> Unit) {
    if (note == null) return GroupRow(title, chevron = false, last = last, trailing = { Toggle(on, title) { set(it) } }) { set(!on) }
    // with a note: the title over its one-line note, the switch beside both
    val c = WT.c
    Column(Modifier.fillMaxWidth().press(title, feel = Feel.Row) { set(!on) }) {
        Row(Modifier.fillMaxWidth().heightIn(min = Rows.two).padding(horizontal = Space.l, vertical = Space.m), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = Space.m)) {
                Txt(title, Type.body, lines = 2)
                Txt(note, Type.sub, color = c.onSecondary, lines = 2)
            }
            Toggle(on, title) { set(it) }
        }
        if (!last) Box(Modifier.padding(start = Space.l).fillMaxWidth().height(0.5.dp).background(c.separator))
    }
}

/**
 * A settings row showing the current choice; tapping it unfolds the options beneath (chevron turns), picking folds it.
 * The option that is the setting's default ([key]) says so.
 */
@Composable
internal fun Dropdown(
    title: String, options: List<Pair<String, String>>, value: String, open: Boolean, last: Boolean, onToggle: () -> Unit,
    // multi-select: which options are ticked, and the summary shown on the row (picking then toggles, without folding)
    isOn: ((String) -> Boolean)? = null, summary: String? = null,
    key: String? = null,
    onSelect: (String) -> Unit,
) {
    val c = WT.c
    val turn by animateFloatAsState(if (open) 1f else 0f, Motion.small(), label = "chevron")
    val default = key?.let { Settings.defaultOf(it)?.toString() }
    Column(Modifier.fillMaxWidth()) {
        GroupRow(
            title, value = summary ?: options.firstOrNull { it.first == value }?.second, chevron = false, last = last && !open,
            trailing = { Box(Modifier.padding(start = Space.s).graphicsLayer { rotationZ = 90f + 180f * turn }) { Icon(Icons.Chevron, c.onTertiary, 14.dp) } },
            onClick = onToggle,
        )
        AnimatedVisibility(open, enter = expandVertically(Motion.push()) + fadeIn(Motion.small()), exit = shrinkVertically(Motion.fold()) + fadeOut(Motion.small())) {
            Column(Modifier.fillMaxWidth().background(c.on.copy(alpha = 0.04f))) {
                options.forEachIndexed { i, (v, label) ->
                    GroupRow(
                        label, modifier = Modifier.padding(start = Space.m), chevron = false, last = last && i == options.lastIndex,
                        value = if (v == default) "Default" else null,
                        trailing = { Box(Modifier.padding(start = Space.s).width(18.dp)) { if (isOn?.invoke(v) ?: (v == value)) Icon(Icons.Check, c.on, 18.dp) } },
                    ) { onSelect(v) }
                }
            }
        }
    }
}

/** A slider with its value; [mark] (or the default of [key]) is shown as a notch on the track. */
@Composable
internal fun SliderRow(title: String, value: Int, range: IntRange, label: (Int) -> String, last: Boolean = false, key: String? = null, mark: Int? = null, onReset: (() -> Unit)? = null, note: String? = null, onChange: (Int) -> Unit) {
    val c = WT.c
    val notch = mark ?: key?.let { Settings.defaultOf(it) as? Int }
    Column(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = Space.l, vertical = Space.m)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt(title, Type.body, Modifier.weight(1f))
                Txt(label(value), Type.body, color = c.onSecondary)
            }
            if (note != null) Txt(note, Type.sub, color = c.onSecondary, lines = 2)
            Slider(value, range, title, notch, onReset, onChange)
        }
        if (!last) Box(Modifier.padding(start = Space.l).fillMaxWidth().height(0.5.dp).background(c.separator))
    }
}

/** A plain slider: drag or tap anywhere on the track; announces and accepts values for accessibility. [mark]: a notch (the default). */
@Composable
fun Slider(value: Int, range: IntRange, label: String, mark: Int? = null, onReset: (() -> Unit)? = null, onChange: (Int) -> Unit) {
    val c = WT.c
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    // the gesture handlers live across recompositions: read the current value and callbacks, not the first ones
    val latest = androidx.compose.runtime.rememberUpdatedState(value)
    val change = androidx.compose.runtime.rememberUpdatedState(onChange)
    val reset = androidx.compose.runtime.rememberUpdatedState(onReset ?: mark?.let { m -> { onChange(m) } })
    val span = (range.last - range.first).coerceAtLeast(1)
    val frac = (value - range.first).toFloat() / span
    // the finger's spot on the track (the knob's travel, inset by its radius) → a value, pulled onto the default or a
    // step of 5 when close; a light tick when it lands on one
    fun set(x: Float, width: Int) {
        val r = 12.dp.value * density; val travel = (width - 2 * r).coerceAtLeast(1f)
        val raw = range.first + ((x - r) / travel).coerceIn(0f, 1f) * span
        val v = snapValue(raw, range, mark, unitPx = travel / span, markPx = 14.dp.value * density, stepPx = 7.dp.value * density)
        if (v != latest.value) {
            if (v == mark || v % 5 == 0) haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
            change.value(v)
        }
    }
    // the knob's drawn spot: glides to a tap, follows a drag, glides back if the touch turns into a scroll; it only
    // sets the value once the finger lifts or slides, so scrolling past a slider never changes it
    val shown = remember { androidx.compose.animation.core.Animatable(frac) }
    val held = remember { booleanArrayOf(false) }
    val downAt = remember { floatArrayOf(0f, 1f) } // the finger's last x, the width
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    androidx.compose.runtime.LaunchedEffect(frac) { shown.animateTo(frac, if (held[0]) Motion.follow else Motion.glide) }
    Box(
        Modifier.fillMaxWidth().height(Rows.target)
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(value.toFloat(), range.first.toFloat()..range.last.toFloat())
                setProgress { v -> onChange(v.roundToInt().coerceIn(range)); true }
            }
            // touch: the knob glides there; double-tap: back to the default
            .barGesture(
                onDoubleTap = reset.value?.let { r -> { haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); r() } },
                onDown = { x, w ->
                    held[0] = true; downAt[0] = x; downAt[1] = w.toFloat()
                    val r = 12.dp.value * density
                    scope.launch { shown.animateTo(((x - r) / (w - 2 * r).coerceAtLeast(1f)).coerceIn(0f, 1f), Motion.glide) }
                },
                onMove = { x, w -> downAt[0] = x; set(x, w) },
                onUp = { cancelled ->
                    held[0] = false
                    if (!cancelled) set(downAt[0], downAt[1].toInt())
                    scope.launch { shown.animateTo((latest.value - range.first).toFloat() / span, Motion.glide) }
                },
            )
            .drawBehind {
                val cy = size.height / 2; val r = 12.dp.toPx(); val track = 4.dp.toPx()
                val x = r + (size.width - 2 * r) * shown.value
                drawRoundRect(c.surfaceHigh, Offset(0f, cy - track / 2), Size(size.width, track), CornerRadius(track / 2))
                drawRoundRect(c.on, Offset(0f, cy - track / 2), Size(x, track), CornerRadius(track / 2))
                if (mark != null && mark in range) {
                    // the default: a small notch through the track
                    val mx = r + (size.width - 2 * r) * ((mark - range.first).toFloat() / span)
                    val w = 2.dp.toPx(); val h = 12.dp.toPx()
                    drawRoundRect(c.onSecondary, Offset(mx - w / 2, cy - h / 2), Size(w, h), CornerRadius(w / 2))
                }
                drawCircle(Color.Black.copy(alpha = 0.18f), r + 1.dp.toPx(), Offset(x, cy + 1.dp.toPx()))
                drawCircle(Color.White, r, Offset(x, cy))
            },
    )
}

/**
 * A slider's value for raw position [raw]: the default [mark] if within [markPx] of it, else the nearest multiple of 5
 * if within [stepPx], else the nearest whole value ([unitPx] = pixels per unit on the track).
 */
internal fun snapValue(raw: Float, range: IntRange, mark: Int?, unitPx: Float, markPx: Float, stepPx: Float): Int {
    if (mark != null && mark in range && kotlin.math.abs(raw - mark) * unitPx <= markPx) return mark
    val step = ((raw / 5f).roundToInt() * 5).coerceIn(range)
    if (kotlin.math.abs(raw - step) * unitPx <= stepPx) return step
    return raw.roundToInt().coerceIn(range)
}

/** Settings › Appearance: the theme, frosted surfaces, the background wash, the library, rotation (Depth: Customize › Now Playing › Shape). */
@Composable
fun AppearanceSettingsBody() {
    val a = pictureArt()
    Caption("Theme")
    DrawnTilePicker(listOf("system" to "Automatic", "light" to "Light", "dark" to "Dark"), Settings.theme, 84.dp, 84.dp, { Settings.theme = it }) { drawThemePic(it) }
    Note("Automatic follows the phone's dark mode.")
    Caption("Background")
    Group { SwitchRow("Colour wash", Settings.bgWash, last = true) { Settings.bgWash = it } }
    Note("The soft colour of the playing cover at the top of every page.")
    Caption("Library")
    DrawnTilePicker(listOf("list" to "List", "grid" to "Grid", "grid3" to "Compact grid"), Settings.libraryLayout, 84.dp, 84.dp, { Settings.libraryLayout = it }) { drawLibraryPic(it, a) }
    Caption("Screen")
    Group { SwitchRow("Rotate with the phone", Settings.autoRotate, last = true) { Settings.autoRotate = it } }
    Note("With rotation off, WeTune stays upright.")
}


/** A small up / down arrow for reordering a list row; dimmed and inert at the ends. */
@Composable
internal fun OrderButton(ic: com.wetune.ui.Ic, label: String, enabled: Boolean, onClick: () -> Unit) {
    val c = WT.c
    Box(
        Modifier.size(Rows.target).graphicsLayer { alpha = if (enabled) 1f else 0.3f }
            .then(if (enabled) Modifier.press(label, onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) { Icon(ic, c.on, 16.dp) }
}
