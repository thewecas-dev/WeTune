package com.wetune.ui2

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wetune.Eq
import com.wetune.EqPreset
import com.wetune.EqState
import com.wetune.Playback
import com.wetune.ui2.kit.*
import kotlin.math.abs
import kotlin.math.roundToInt

/** The equalizer's words and curve, pure so they're tested. */
object EqLook {
    val BANDS = listOf("Rumble", "Deep bass", "Bass", "Warmth", "Body", "Middle", "Voices", "Clarity", "Sparkle", "Air")
    val SHORT = listOf("31", "62", "125", "250", "500", "1k", "2k", "4k", "8k", "16k")

    fun db(v: Int) = (if (v > 0) "+" else if (v < 0) "−" else "") + abs(v)
    fun hz(i: Int) = if (SHORT[i].endsWith("k")) SHORT[i].dropLast(1) + " kHz" else SHORT[i] + " Hz"

    fun note(s: EqState) = if (!s.on || s.gains.all { it == 0 }) "Songs play as recorded" else "Drag a point to change the sound"

    /** The slope at each of [y] (evenly spaced) for a smooth line that never swings past its points. */
    fun slopes(y: FloatArray): FloatArray {
        val d = FloatArray(y.size - 1) { y[it + 1] - y[it] }
        return FloatArray(y.size) { i ->
            when (i) { 0 -> d[0]; y.size - 1 -> d[i - 1]; else -> if (d[i - 1] * d[i] <= 0) 0f else 2 * d[i - 1] * d[i] / (d[i - 1] + d[i]) }
        }
    }
}

/** The smooth line through [y], from [x0] on, [dx] apart. */
private fun Path.curve(y: FloatArray, x0: Float, dx: Float) {
    val m = EqLook.slopes(y)
    lineTo(x0, y[0])
    for (i in 0 until y.size - 1) cubicTo(x0 + (i + 1 / 3f) * dx, y[i] + m[i] / 3, x0 + (i + 2 / 3f) * dx, y[i + 1] - m[i + 1] / 3, x0 + (i + 1) * dx, y[i + 1])
}

/** The row that opens the equalizer (Settings › Playback and the Audio room). */
@Composable
fun EqualizerRow() {
    val sheets = LocalSheets.current
    SettingValueRow(Icons2.Equalizer, "Equalizer", EqState.now().summary) { sheets?.show { EqualizerSheet() } }
}

/**
 * The equalizer (design A, the curve): ten points to drag, the presets under it. Moving a point starts "Your curve", kept
 * until it's saved under a name; your presets come first in the row, each with a ⋯ to rename or delete it.
 */
@Composable
fun SheetScope.EqualizerSheet() {
    val c = T2.c
    val toasts = LocalToasts.current
    val s = EqState.now()
    var band by remember { mutableIntStateOf(s.gains.indices.maxBy { abs(s.gains[it]) }) }
    fun move(i: Int, db: Int) {
        val was = EqState.now(); val to = was.moved(i, db)
        if (to == was) return
        to.store()
        if (was.preset.isNotEmpty() && was.custom != null) toasts.show("Replaced your unsaved curve") { EqState.now().copy(preset = "", custom = was.custom).store() }
    }
    Column {
        Box(Modifier.fillMaxWidth()) {
            SheetTitle("Equalizer", Icons2.Equalizer)
            IconButton2(Icons2.Reset, "Reset to as recorded", Modifier.align(Alignment.CenterStart).padding(start = Space2.s), enabled = s.on) { EqState.now().pick(Eq.AS_RECORDED).store() }
            Box(
                Modifier.align(Alignment.CenterEnd).padding(end = Space2.gutter).height(Space2.touch)
                    .toggleable(s.on, remember { MutableInteractionSource() }, null, role = Role.Switch) { EqState.now().copy(on = it).store() }
                    .semantics { contentDescription = "Equalizer" },
                contentAlignment = Alignment.Center,
            ) { Switch2(s.on) }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = Space2.gutter, vertical = Space2.m), horizontalArrangement = Arrangement.spacedBy(Space2.m)) {
            Column(Modifier.weight(1f)) {
                BasicText(if (s.on) s.name else "Off", style = Type2.title.copy(color = c.text), maxLines = 1, overflow = TextOverflow.Ellipsis)
                BasicText(EqLook.note(s), style = Type2.secondary.copy(color = subInk()), maxLines = if (narrowScreen()) 2 else 1, overflow = TextOverflow.Ellipsis)
            }
            if (s.on) Column(Modifier.clearAndSetSemantics {}, horizontalAlignment = Alignment.End) { // the bands say this themselves
                BasicText("${EqLook.db(s.gains[band])} dB", style = Type2.title.copy(color = c.text, fontFeatureSettings = "tnum"), maxLines = 1)
                BasicText("${EqLook.BANDS[band]} · ${EqLook.hz(band)}", style = Type2.secondary.copy(color = subInk(), fontFeatureSettings = "tnum"), maxLines = 1)
            }
        }
        // shorter where the screen is (landscape), so the presets stay in reach
        Curve(s, band, Modifier.weight(1f, fill = false).height(CURVE_H), { band = it }, ::move)
        Row(Modifier.fillMaxWidth().padding(top = Space2.xs).clearAndSetSemantics {}) {
            EqLook.SHORT.forEachIndexed { i, t ->
                val on = s.on && i == band
                BasicText(t, Modifier.weight(1f), style = Type2.caption.copy(color = if (on) c.text else c.text3, fontWeight = if (on) FontWeight.Bold else Type2.caption.fontWeight, textAlign = TextAlign.Center), maxLines = 1, softWrap = false)
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = Space2.xs).clearAndSetSemantics {}) {
            listOf("Bass" to 4f, "Voices" to 3f, "Treble" to 3f).forEach { (t, w) -> BasicText(t, Modifier.weight(w), style = Type2.secondary.copy(color = c.text2, textAlign = TextAlign.Center), maxLines = 1) }
        }
        PresetRow(s)
    }
}

/** Ten points on one line, a lane each: touch a lane to choose it, drag up or down to move its point (from where it is, so a touch never jumps it). */
@Composable
private fun Curve(s: EqState, band: Int, modifier: Modifier, onBand: (Int) -> Unit, onMove: (Int, Int) -> Unit) {
    val c = T2.c
    val glow = rememberAccent(Playback.current?.art, calm = false) ?: c.text
    val shown = s.gains.map { animateFloatAsState(it.toFloat(), Motion2.glide(), label = "band") }
    val now by rememberUpdatedState(s)
    val pick by rememberUpdatedState(onBand)
    val move by rememberUpdatedState(onMove)
    val line = remember { Path() }
    val area = remember { Path() }
    Box(
        modifier.fillMaxWidth().graphicsLayer { alpha = if (s.on) 1f else Alpha2.DISABLED }
            .then(if (!s.on) Modifier else Modifier
                .pointerInput(Unit) { detectTapGestures(onPress = { pick((it.x / size.width * BANDS).toInt().coerceIn(0, BANDS - 1)) }) }
                .pointerInput(Unit) {
                    var i = 0; var db = 0f
                    detectDragGestures(onDragStart = { i = (it.x / size.width * BANDS).toInt().coerceIn(0, BANDS - 1); db = now.gains[i].toFloat(); pick(i) }) { ch, by ->
                        ch.consume()
                        db = (db - by.y / (size.height / 2f - Space2.gutter.toPx()) * Eq.MAX_DB).coerceIn(-Eq.MAX_DB.toFloat(), Eq.MAX_DB.toFloat())
                        move(i, db.roundToInt())
                    }
                }),
    ) {
        Canvas(Modifier.matchParentSize()) {
            val w = size.width; val h = size.height; val lane = w / BANDS; val pad = Space2.gutter.toPx(); val mid = h / 2
            fun x(i: Int) = lane * (i + 0.5f)
            val y = FloatArray(BANDS) { mid - shown[it].value / Eq.MAX_DB * (mid - pad) }
            if (s.on) drawRoundRect(c.text.copy(alpha = 0.08f), Offset(band * lane, 0f), Size(lane, h), CornerRadius(pad))
            for (i in 0 until BANDS) drawLine(c.text.copy(alpha = 0.12f), Offset(x(i), pad), Offset(x(i), h - pad), 2.dp.toPx(), StrokeCap.Round)
            drawLine(c.text.copy(alpha = 0.24f), Offset(pad, mid), Offset(w - pad, mid), 1.dp.toPx())
            line.reset(); line.moveTo(0f, y[0]); line.curve(y, x(0), lane); line.lineTo(w, y.last())
            area.reset(); area.addPath(line); area.lineTo(w, mid); area.lineTo(0f, mid); area.close()
            drawPath(area, Brush.verticalGradient(0f to glow.copy(alpha = 0.62f), 0.5f to glow.copy(alpha = 0.1f), 1f to glow.copy(alpha = 0.62f)))
            drawPath(line, c.text, style = Stroke(2.5.dp.toPx()))
            for (i in 0 until BANDS) drawCircle(c.text, (if (s.on && i == band) 12 else 7).dp.toPx(), Offset(x(i), y[i]))
        }
        // TalkBack: a slider per band, 1 dB a step
        Row(Modifier.matchParentSize()) {
            for (i in 0 until BANDS) Box(Modifier.weight(1f).fillMaxHeight().semantics {
                contentDescription = "${EqLook.BANDS[i]}, ${EqLook.hz(i)}"
                stateDescription = "${EqLook.db(s.gains[i])} dB"
                progressBarRangeInfo = ProgressBarRangeInfo(s.gains[i].toFloat(), -Eq.MAX_DB.toFloat()..Eq.MAX_DB.toFloat(), 2 * Eq.MAX_DB - 1)
                if (s.on) setProgress { v -> pick(i); move(i, v.roundToInt()); true } else disabled()
            })
        }
    }
}

/** The unsaved curve and Save, your presets, then the built-in ones. */
@Composable
private fun SheetScope.PresetRow(s: EqState) {
    val saves = if (s.custom != null) 1 else 0
    val at = if (s.preset.isEmpty()) 0 else 2 * saves + (s.own + Eq.BUILT_IN).indexOfFirst { it.name == s.preset }
    val list = rememberLazyListState(at)
    LaunchedEffect(s.preset, s.custom == null) { // the chosen one is always in sight, also when the row grows in front of it
        val v = list.layoutInfo
        if (v.visibleItemsInfo.none { it.index == at && it.key == s.preset && it.offset >= 0 && it.offset + it.size <= v.viewportEndOffset }) list.animateScrollToItem(at)
    }
    LazyRow(Modifier.fillMaxWidth().padding(top = Space2.gutter), list, PaddingValues(horizontal = Space2.gutter), horizontalArrangement = Arrangement.spacedBy(Space2.s)) {
        s.custom?.let { g ->
            item("") { PresetTile(Eq.YOURS, g, s.on && s.preset.isEmpty()) { EqState.now().pick("").store() } }
            item("save\n") { SaveTile { push { SavePresetStep() } } } // no preset's name has a line break
        }
        items(s.own, key = { it.name }) { p -> PresetTile(p.name, p.gains, s.on && s.preset == p.name, onMore = { push { PresetStep(p.name) } }) { EqState.now().pick(p.name).store() } }
        items(Eq.BUILT_IN, key = { it.name }) { p -> PresetTile(p.name, p.gains, s.on && s.preset == p.name) { EqState.now().pick(p.name).store() } }
    }
}

@Composable
private fun PresetTile(name: String, gains: List<Int>, on: Boolean, onMore: (() -> Unit)? = null, onClick: () -> Unit) {
    val c = T2.c
    val ink = if (on) c.bg else c.text
    Box {
        Tile(name, on, Modifier.semantics { selected = on }, onClick) {
            MiniCurve(gains, ink)
            BasicText(name, style = Type2.label.copy(color = ink), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onMore != null) IconButton2(Icons2.More, "Rename or delete $name", Modifier.align(Alignment.TopEnd), tint = ink, onClick = onMore)
    }
}

@Composable
private fun SaveTile(onClick: () -> Unit) = Tile("Save this curve", false, Modifier, onClick) {
    Icon2(Icons2.Plus, T2.c.text, Ctl.SMALL)
    BasicText("Save", style = Type2.label.copy(color = T2.c.text), maxLines = 1)
}

@Composable
private fun Tile(label: String, on: Boolean, modifier: Modifier, onClick: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val shape = Shape2.rounded(SheetDims.inner(LocalScreenCorner.current))
    Column(
        modifier.press2(label, onClick).size(TILE_W, TILE_H).then(if (on) Modifier.background(primaryFill(), shape) else Modifier.frostButton(shape)).padding(Space2.m),
        verticalArrangement = Arrangement.SpaceBetween, content = content,
    )
}

/** A preset's shape, small. */
@Composable
private fun MiniCurve(gains: List<Int>, ink: Color) = Canvas(Modifier.size(Space2.row, Space2.l)) {
    val pad = 2.dp.toPx(); val mid = size.height / 2
    val y = FloatArray(gains.size) { mid - gains[it] / MINI_DB * (mid - pad) }
    drawPath(Path().apply { moveTo(pad, y[0]); curve(y, pad, (size.width - 2 * pad) / (y.size - 1)) }, ink, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
}

/** Step 2: the unsaved curve under a new name, or in place of one of your presets. */
@Composable
private fun SheetScope.SavePresetStep() {
    val toasts = LocalToasts.current
    val own = EqState.now().own
    Column(Modifier.imePadding().verticalScroll(rememberScrollState())) {
        StepTitle("Save preset", Icons2.Equalizer)
        NameField("", own, "Save") { n ->
            EqState.now().saved(n).store()
            toasts.show("Saved preset $n"); pop()
        }
        if (own.isNotEmpty()) {
            SheetSection("Or update one of yours")
            SheetGroup {
                own.forEach { p ->
                    Row2("Update ${p.name}", onClick = {
                        val was = EqState.now()
                        was.saved(p.name).store()
                        toasts.show("Updated preset ${p.name}") { EqState.now().unsaved(p.name, was).store() }
                        pop()
                    }) {
                        Spacer(Modifier.width(Space2.xs))
                        RowText(p.name)
                        MiniCurve(p.gains, T2.c.text2)
                        Spacer(Modifier.width(Space2.s))
                    }
                }
            }
        }
    }
}

/** ⋯ on one of your presets. */
@Composable
private fun SheetScope.PresetStep(name: String) {
    val toasts = LocalToasts.current
    StepTitle(name, Icons2.Equalizer)
    SheetGroup {
        MenuRow2(Icons2.Edit, "Rename") { push { RenamePresetStep(name) } }
        MenuRow2(Icons2.Trash, "Delete", destructive = true) {
            val was = EqState.now()
            was.deleted(name).store()
            toasts.show("Removed $name") { EqState.now().restored(name, was).store() }
            pop()
        }
    }
}

@Composable
private fun SheetScope.RenamePresetStep(name: String) {
    Column(Modifier.imePadding()) {
        StepTitle("Rename preset", Icons2.Edit)
        NameField(name, EqState.now().own.filter { it.name != name }, "Rename") { n ->
            EqState.now().renamed(name, n).store()
            sheets.stack = sheets.stack.take(1) // the ⋯ step is about the old name
        }
    }
}

/** A preset's name with what's wrong with it under the field (its line is always there, so nothing moves), and [action]. */
@Composable
private fun NameField(start: String, taken: List<EqPreset>, action: String, onDone: (String) -> Unit) {
    val c = T2.c
    var name by remember { mutableStateOf(start) }
    val error = Eq.nameError(name, taken)
    Field2(name, { name = it }, "Preset name", Modifier.padding(horizontal = SheetDims.INSET), label = "Name")
    Row(Modifier.fillMaxWidth().padding(start = SheetDims.INSET + Space2.gutter, end = Space2.s), verticalAlignment = Alignment.CenterVertically) {
        BasicText(
            if (name.isBlank()) "" else error.orEmpty(), Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
            style = Type2.secondary.copy(color = c.liked), maxLines = 2,
        )
        TextButton2(action, enabled = error == null) { onDone(Eq.tidy(name)) }
    }
}

private val CURVE_H = 336.dp
private val TILE_W = 124.dp
private val TILE_H = 80.dp
private const val BANDS = 10
private const val MINI_DB = 9f // the tile's full height, so gentle presets still show their shape
