package com.wetune.ui2

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import com.wetune.Downloads
import com.wetune.Library
import com.wetune.Lyrics
import com.wetune.Playback
import com.wetune.Settings
import com.wetune.ui2.np.NpLook
import com.wetune.SpotifyCanvas
import com.wetune.Updates
import com.wetune.appScope
import com.wetune.io
import com.wetune.sources.Addons
import com.wetune.ui.player.AlwaysOn
import com.wetune.ui.player.Backdrops
import com.wetune.ui.player.LyricAnims
import com.wetune.ui.player.RomanScripts
import com.wetune.ui.player.SeekStyles
import com.wetune.ui.player.lyricAnim
import com.wetune.ui2.kit.*
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.wetune.youtube.InnerTube
import com.wetune.youtube.Sync
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * Phase 6e: the five settings groups (Look, Playback, Account and sync, Storage, About) with every option the approved
 * option list keeps (XBnZYb4xHoVddTDT2RfQGn). Removed options are not shown; merged ones show only the survivor. Values
 * are read through the cut functions (display only): nothing here migrates or rewrites a stored value.
 */

/** A settings group's page under the shell's glass title bar: the Large title, then the group. */
@Composable
fun SettingsGroupPage(id: String, title: String, list: LazyListState, pad: PaddingValues, onCorner: () -> Unit, onSignIn: () -> Unit, onSpotify: () -> Unit) {
    val c = T2.c
    LazyColumn(Modifier.fillMaxSize(), list, pad) {
        item("title") { BasicText(title, Modifier.padding(horizontal = Space2.gutter, vertical = Space2.s), style = Type2.largeTitle.copy(color = c.text), maxLines = 2, overflow = TextOverflow.Ellipsis) }
        when (id) {
            "look" -> lookGroup(onCorner)
            "playback" -> playbackGroup()
            "account" -> item("account") { AccountGroup(onSignIn, onSpotify) }
            "storage" -> item("storage") { StorageGroup() }
            "about" -> item("about") { AboutGroup() }
        }
    }
}

/** Pure helpers behind the rows' values, so they're tested. */
object SettingsText {
    /** A size on disk: whole MB below 1 GB, else GB with one decimal. */
    fun size(bytes: Long): String {
        val mb = bytes / (1L shl 20)
        return if (mb < 1024) "$mb MB" else String.format(java.util.Locale.ROOT, "%.1f GB", mb / 1024.0)
    }

    fun csv(s: String): List<String> = s.split(',').filter { it.isNotBlank() }

    /** [key] added to or taken out of a comma-separated set. */
    fun toggled(saved: String, key: String): String = csv(saved).let { if (key in it) it - key else it + key }.joinToString(",")

    /** The lyric sources in the saved order; sources added later join at the end, unknown ones drop out. */
    fun order(saved: String, all: List<String>): List<String> = csv(saved).filter { it in all }.distinct().let { it + all.filter { s -> s !in it } }

    /** [list] with entry [i] moved [by] places (clamped to the ends). */
    fun <T> moved(list: List<T>, i: Int, by: Int): List<T> = list.toMutableList().apply { add((i + by).coerceIn(0, list.lastIndex), removeAt(i)) }

    /** "Never romanize"'s value: None, the one language, or how many. */
    fun romanSummary(saved: String, scripts: List<Pair<String, String>>): String {
        val on = scripts.filter { it.first in csv(saved) }
        return when (on.size) { 0 -> "None"; 1 -> on[0].second.substringBefore(" (").substringBefore(","); else -> "${on.size} languages" }
    }
}

// ---- the pieces every group uses ----

/** A titled block of rows: the group label, the rows, and an optional note under them. */
@Composable
private fun Section(label: String, note: String? = null, content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxWidth().padding(top = Space2.l)) {
    SettingsGroupLabel(label)
    content()
    if (note != null) CaptionLine(note, Modifier.padding(top = Space2.xs), start = Space2.gutter)
}

/** A setting with a few values: the value as the second line; a tap opens a sheet of them, the current one checked. */
@Composable
private fun ChoiceRow(ic: Ic2, title: String, options: List<Pair<String, String>>, value: String, enabled: Boolean = true, note: String? = null, sample: (@Composable (String) -> Unit)? = null, set: (String) -> Unit) {
    val sheets = LocalSheets.current
    SettingValueRow(ic, title, options.firstOrNull { it.first == value }?.second ?: value, enabled = enabled) {
        sheets?.show { ChoiceSheet(ic, title, note, options, value, sample, set) }
    }
}

@Composable
private fun SheetScope.ChoiceSheet(ic: Ic2, title: String, note: String?, options: List<Pair<String, String>>, value: String, sample: (@Composable (String) -> Unit)?, set: (String) -> Unit) {
    SheetHead(title, note, bottom = 0.dp, ic = ic) // the SheetGroup below brings the GAP
    SheetGroup(Modifier.verticalScroll(rememberScrollState())) {
        options.forEach { (k, label) -> CheckRow(label, k == value, sample?.let { s -> { s(k) } }) { set(k); close() } }
    }
}

/** A seek bar style as it looks with the chosen controls: the bar itself, or the pill it fills (Thick) or sits in. Still. */
@Composable
private fun SeekSample(key: String) {
    val c = T2.c
    val st = com.wetune.ui2.np.NpControls.style(Settings.npRoomControls)
    val shape = com.wetune.ui2.np.NpLook.seekShape(key)
    val bar = @Composable { m: Modifier -> Line2(0.45f, androidx.compose.ui.graphics.SolidColor(c.text), c.text.copy(alpha = Alpha2.TRACK), m, dragging = false, thickness = shape.lineDp.dp, waves = shape.waves, thumb = shape.thumb) }
    Box(Modifier.width(SEEK_SAMPLE).clearAndSetSemantics {}, contentAlignment = Alignment.CenterStart) {
        if (st == com.wetune.ui2.np.NpControls.Style.Centred || st == com.wetune.ui2.np.NpControls.Style.Wide) bar(Modifier)
        else Row(Modifier.fillMaxWidth().height(Space2.xl).clip(Shape2.capsule).background(c.text.copy(alpha = 0.08f)).drawBehind {
            if (com.wetune.ui2.np.NpStyleLook.fills(key)) drawRect(c.text.copy(alpha = 0.55f), size = size.copy(width = com.wetune.ui2.np.NpControls.seekX(0.55f, size.width, size.height, st == com.wetune.ui2.np.NpControls.Style.Capsule)))
        }.padding(horizontal = Space2.xs), verticalAlignment = Alignment.CenterVertically) {
            if (st == com.wetune.ui2.np.NpControls.Style.Capsule) Box(Modifier.size(Space2.l).background(c.text, Shape2.capsule))
            if (!com.wetune.ui2.np.NpStyleLook.fills(key)) bar(Modifier.weight(1f).padding(horizontal = Space2.s))
        }
    }
}

private val SEEK_SAMPLE = 128.dp

/** Song title, Lyrics or Seek bar colour [key] on the playing song: its name ([bar]: the seek bar and its best part) in that colour, on the cover's dark ground as in Now Playing (in the light theme too). */
@Composable
private fun InkSample(key: String, bar: Boolean = false) {
    val t = com.wetune.Playback.current ?: return
    val hues = rememberHues(t.art)
    val own = hues?.own?.firstOrNull()?.toArgb()?.takeUnless(Accent2::greyish)
    val ground = own?.let { Accent2.page(Accent2.hue(it), dark = true) } ?: Dark2.bg
    val ink = remember(key, hues) { NpLook.sungBrush(NpLook.sung(key, hues)) } ?: androidx.compose.ui.graphics.SolidColor(Dark2.text)
    Box(Modifier.width(SEEK_SAMPLE).height(Space2.xl).background(ground, Shape2.capsule).padding(horizontal = Space2.m).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
        if (bar) {
            val bar = NpLook.sung(key, hues) ?: listOf(Dark2.text)
            Line2(0.7f, ink, Dark2.text.copy(alpha = Alpha2.TRACK), dragging = false, thickness = NpLook.seekShape("thick").lineDp.dp)
            Box(Modifier.fillMaxWidth(0.25f).height(4.dp).background(com.wetune.ui2.np.NpStyleLook.best(hues, key, com.wetune.ui2.np.NpStyleLook.lineNear(bar, ground, Dark2.text)), Shape2.capsule))
        } else BasicText(t.title, style = Type2.label.copy(brush = ink), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

/** The colour rows' sheet note: [what] it changes, then why every choice looks the same on a grey cover. */
@Composable
private fun inkNote(what: String): String = what + (". This song's cover has no colour, so each choice is white.".takeIf { rememberHues(com.wetune.Playback.current?.art)?.own?.all { Accent2.greyish(it.toArgb()) } == true } ?: "")

/** Where a picker row's tile goes when it's picked. Pure, so it's tested. */
internal object PickRow {
    /** How far to scroll for a tile at [offset], [size] wide, in [room] px between the row's margins: nothing when all of it shows, else to the middle, its neighbours either side. */
    fun nudge(offset: Int, size: Int, room: Int): Int = if (offset >= 0 && offset + size <= room) 0 else offset + size / 2 - room / 2
}

/** The one hand every Look picker is drawn in: flat shapes in the text colour on a pale panel. */
private object Sketch {
    val W = 176.dp // two tiles and the edge of a third on the test phone, one and a half on a narrow one
    val H = 136.dp
    val PAD = Space2.m
    val LINE = Space2.xs // bars of text and progress
    val CORNER = Shape2.FLOOR * 2 // the panel, covers and cards
    val solid @Composable get() = T2.c.text // what's live: Play, the played part, the clock
    val ink @Composable get() = T2.c.text.copy(alpha = 0.55f) // covers and titles
    val faint @Composable get() = T2.c.text.copy(alpha = 0.2f) // buttons, tracks, cards
    val panel @Composable get() = T2.c.text.copy(alpha = 0.08f)
}

/** A Look picker: full-size tiles in a row that scrolls sideways to the screen's edges, opening on the chosen one. [sketch] draws a choice on its panel. */
@Composable
private fun TilePicker(title: String, options: List<Pair<String, String>>, chosen: String, pick: (String) -> Unit, sketch: @Composable BoxScope.(String) -> Unit) {
    val c = T2.c
    val shape = Shape2.rounded(SheetDims.inner(LocalScreenCorner.current))
    val room = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp - Space2.gutter * 2
    val middle = with(androidx.compose.ui.platform.LocalDensity.current) { ((Sketch.W + Space2.m * 2 - room) / 2).roundToPx() }
    val list = rememberLazyListState(options.indexOfFirst { it.first == chosen }.coerceAtLeast(0), middle)
    val scope = rememberCoroutineScope()
    Column(Modifier.padding(vertical = Space2.s)) {
        BasicText(title, Modifier.padding(start = Space2.gutter, end = Space2.gutter, bottom = Space2.s), style = Type2.label.copy(color = c.text2))
        LazyRow(state = list, contentPadding = PaddingValues(horizontal = Space2.gutter), horizontalArrangement = Arrangement.spacedBy(Space2.m)) {
            itemsIndexed(options, key = { _, o -> o.first }) { i, (k, label) ->
                val on = k == chosen
                Column(
                    Modifier.clip(shape).frostButton(shape).then(if (on) Modifier.border(2.dp, primaryFill(), shape) else Modifier)
                        .press2(label) {
                            pick(k)
                            val v = list.layoutInfo
                            val by = v.visibleItemsInfo.firstOrNull { it.index == i }?.let { PickRow.nudge(it.offset, it.size, v.viewportEndOffset - v.afterContentPadding) } ?: 0
                            if (by != 0) scope.launch { list.animateScrollBy(by.toFloat()) }
                        }.semantics { selected = on }.padding(Space2.m).width(Sketch.W),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.size(Sketch.W, Sketch.H).clip(Shape2.rounded(Sketch.CORNER)).background(Sketch.panel)) { sketch(k) }
                    BasicText(label, Modifier.padding(top = Space2.s), style = Type2.label.copy(color = if (on) c.text else c.text2), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** Look › Now Playing › Cover style: Full width (its foot melting into the colour below), Square (framed) and Edge to edge
 * (top and sides, down to the controls, its foot on the screen corner), each over the title and progress. */
@Composable
private fun CoverStyleTiles() = TilePicker("Cover style", COVER_STYLES, Settings.npCover, { Settings.npCover = it }) { k ->
    val ink = Sketch.ink
    if (k == "full") Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.6f to ink, 1f to ink.copy(alpha = 0f))))
    else if (k == "edge") Box(Modifier.fillMaxWidth().fillMaxHeight(0.72f).background(ink, androidx.compose.foundation.shape.RoundedCornerShape(bottomStart = Sketch.CORNER, bottomEnd = Sketch.CORNER)))
    else Box(Modifier.align(Alignment.TopCenter).padding(top = Sketch.PAD).size(Sketch.H * 0.6f).background(ink, Shape2.rounded(Sketch.CORNER)))
    Column(Modifier.align(Alignment.BottomStart).padding(Sketch.PAD), verticalArrangement = Arrangement.spacedBy(Space2.s)) {
        Box(Modifier.fillMaxWidth(0.6f).height(Sketch.LINE).background(ink, Shape2.capsule))
        Box(Modifier.fillMaxWidth().height(Sketch.LINE).background(Sketch.faint, Shape2.capsule)) { Box(Modifier.fillMaxWidth(0.55f).fillMaxHeight().background(Sketch.solid, Shape2.capsule)) }
    }
}

/** Look › Standby › Style: each look's layout, the clock, the cover and the progress where Standby has them. */
@Composable
private fun StandbyStyleTiles() {
    val solid = Sketch.solid; val ink = Sketch.ink; val faint = Sketch.faint
    TilePicker("Style", AlwaysOn.Styles, AlwaysOn.style, { Settings.aodStyle = it }) { k ->
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize().padding(Sketch.PAD)) {
            val w = size.width; val h = size.height; val t = Sketch.LINE.toPx(); val r = Sketch.CORNER.toPx(); val cx = w / 2
            fun box(x: Float, y: Float, bw: Float, bh: Float, col: androidx.compose.ui.graphics.Color, cr: Float = r) =
                drawRoundRect(col, androidx.compose.ui.geometry.Offset(x, y), androidx.compose.ui.geometry.Size(bw, bh), androidx.compose.ui.geometry.CornerRadius(cr))
            fun bar(x: Float, y: Float, bw: Float, col: androidx.compose.ui.graphics.Color = ink) = box(x, y, bw, t, col, t / 2)
            fun clock(x: Float, y: Float) = box(x, y, 10 * t, 2 * t, solid, t)
            fun progress(x: Float, y: Float, bw: Float) { bar(x, y, bw, faint); bar(x, y, bw * 0.55f, solid) }
            when (com.wetune.ui2.standby.StandbyLook.of(k)) {
                com.wetune.ui2.standby.StandbyLook.Record -> { // clock, the disc in its progress ring, title
                    clock(cx - 5 * t, 0f)
                    val top = 4 * t; val foot = h - 3 * t; val rr = (foot - top - t) / 2; val cy = (top + foot) / 2 // the ring's middle line
                    val line = androidx.compose.ui.graphics.drawscope.Stroke(t, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                    drawCircle(faint, rr, androidx.compose.ui.geometry.Offset(cx, cy), style = line)
                    drawArc(solid, -90f, 200f, false, androidx.compose.ui.geometry.Offset(cx - rr, cy - rr), androidx.compose.ui.geometry.Size(2 * rr, 2 * rr), style = line)
                    val hole = androidx.compose.ui.graphics.Path().apply { fillType = androidx.compose.ui.graphics.PathFillType.EvenOdd; for (q in listOf(rr - 1.5f * t, t)) addOval(androidx.compose.ui.geometry.Rect(androidx.compose.ui.geometry.Offset(cx, cy), q)) }
                    drawPath(hole, ink)
                    bar(w * 0.25f, h - t, w * 0.5f)
                }
                com.wetune.ui2.standby.StandbyLook.DiscRising -> { // clock, the top of a disc standing on the progress line, title
                    clock(cx - 5 * t, 0f)
                    val top = 4 * t; val foot = h - 4 * t; val rr = (foot - top) / (2 * com.wetune.ui2.standby.StandbyPlan.DISC_SHOWN)
                    clipRect(bottom = foot) { drawCircle(ink, rr, androidx.compose.ui.geometry.Offset(cx, top + rr)) }
                    progress(0f, foot, w)
                    bar(w * 0.25f, h - t, w * 0.5f)
                }
                com.wetune.ui2.standby.StandbyLook.Tiles -> { // the cover beside the clock's card, the song's card under both
                    val g = 2 * t; val sq = h * 0.56f; val x0 = cx - sq - g / 2; val y1 = sq + g; val bw = 2 * sq + g
                    box(x0, 0f, sq, sq, ink)
                    box(x0 + sq + g, 0f, sq, sq, faint); box(x0 + sq + 2 * g, sq - 2 * g, sq - 3 * g, 2 * t, solid, t)
                    box(x0, y1, bw, h - y1, faint)
                    bar(x0 + g, y1 + g, bw * 0.5f); progress(x0 + g, h - g - t, bw - 2 * g)
                }
                com.wetune.ui2.standby.StandbyLook.Poster -> { // clock and date over a big cover, title and progress
                    val y0 = 4 * t; val sq = h - y0 - 5 * t; val x0 = cx - sq / 2
                    box(x0, 0f, sq * 0.5f, 2 * t, solid, t); bar(x0 + sq * 0.7f, t, sq * 0.3f, faint)
                    box(x0, y0, sq, sq, ink)
                    bar(x0, h - 3.5f * t, sq * 0.6f); progress(x0, h - t, sq)
                }
            }
        }
    }
}

private val COVER_STYLES = listOf("full" to "Full width", "square" to "Square", "edge" to "Edge to edge")

/**
 * Look › Now Playing › Controls: Centred (C3), Capsule (Prev | the seek capsule with Play inside | Next)
 * Split (Play | seek | Like over Prev · Lyrics · Audio · Queue · Next) and Wide (the seek bar, Previous | a wide Play | Next, three equal pills). Each its transport and dock rows.
 */
@Composable
private fun ControlsTiles() = TilePicker("Controls", com.wetune.ui2.np.NpControls.Style.entries.map { it.key to it.label }, com.wetune.ui2.np.NpControls.style(Settings.npRoomControls).key, { Settings.npRoomControls = it }) { k ->
    val st = com.wetune.ui2.np.NpControls.style(k)
    val solid = Sketch.solid; val ink = Sketch.ink; val faint = Sketch.faint
    androidx.compose.foundation.Canvas(Modifier.align(Alignment.Center).padding(horizontal = Sketch.PAD).fillMaxWidth().aspectRatio(2f)) {
        val w = size.width; val u = size.height / 8; val g = u / 2; val t = Sketch.LINE.toPx()
        fun box(x: Float, y: Float, bw: Float, bh: Float, col: androidx.compose.ui.graphics.Color, cr: Float = u / 2) =
            drawRoundRect(col, androidx.compose.ui.geometry.Offset(x, y), androidx.compose.ui.geometry.Size(bw, bh), androidx.compose.ui.geometry.CornerRadius(cr))
        // Capsule and Split: every shape a full pill or circle, as in the room (2026-12-14)
        fun pill(x: Float, y: Float, bw: Float, bh: Float, col: androidx.compose.ui.graphics.Color) = box(x, y, bw, bh, col, bh / 2)
        fun bar(y: Float) { pill(0f, y, w, t, faint); pill(0f, y, w * 0.55f, t, solid) }
        val h2 = 2 * u; val y2 = 5 * u // the 56 buttons
        val h1 = h2 * com.wetune.ui2.np.NpControls.row(st, 0f) / com.wetune.ui2.np.NpControls.SIDE; val y1 = if (st == com.wetune.ui2.np.NpControls.Style.Centred) u else 2.5f * u - h1 / 2
        // the seek capsule: filled (Thick), or the bar inside it, from [x0]
        val fills = com.wetune.ui2.np.NpStyleLook.fills(Settings.seekStyle)
        fun seek(x: Float, bw: Float, x0: Float, play: Boolean) {
            pill(x, y1, bw, h1, faint)
            if (fills) { translate(x, y1) { clipPath(androidx.compose.ui.graphics.Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, bw, h1, androidx.compose.ui.geometry.CornerRadius(h1 / 2))) }) { drawRect(ink, size = androidx.compose.ui.geometry.Size(com.wetune.ui2.np.NpControls.seekX(0.55f, bw, h1, play), h1)) } }; return }
            val lw = x + bw - h1 / 2 - x0
            pill(x0, y1 + h1 / 2 - t / 2, lw, t, faint); pill(x0, y1 + h1 / 2 - t / 2, lw * 0.55f, t, solid)
        }
        when (st) {
            com.wetune.ui2.np.NpControls.Style.Centred -> {
                bar(y1)
                box(w / 2 - 1.5f * u, y1 + u, 3 * u, 3 * u, solid, 1.5f * u)
                box(w / 2 - 2 * u, y2 + u / 2, 4 * u, u * 1.5f, faint, u)
            }
            com.wetune.ui2.np.NpControls.Style.Wide -> {
                bar(u / 2)
                val h1 = 2.25f * u; val y0 = 1.75f * u; val side = w * 0.22f; val third = (w - 2 * g) / 3
                pill(0f, y0, side, h1, faint); pill(side + g, y0, w - 2 * side - 2 * g, h1, solid); pill(w - side, y0, side, h1, faint)
                repeat(3) { pill(it * (third + g), y2, third, h2, faint) }
            }
            com.wetune.ui2.np.NpControls.Style.Capsule -> {
                pill(0f, 1.5f * u, h2, h2, faint); pill(w - h2, 1.5f * u, h2, h2, faint)
                seek(2 * u + g, w - 4 * u - 2 * g, 2 * u + g + h1 + g / 2, play = true)
                pill(2 * u + g + g / 2, y1 + g / 2, h1 - g, h1 - g, solid)
                val wide = (w - 2 * u - 2 * g) / 2
                pill(0f, y2, wide, h2, faint); pill(wide + g, y2, 2 * u, h2, faint); pill(wide + 2 * u + 2 * g, y2, wide, h2, faint)
            }
            com.wetune.ui2.np.NpControls.Style.Split -> {
                pill(0f, y1, h1, h1, faint); pill(w - h1, y1, h1, h1, faint)
                seek(h1 + g, w - 2 * h1 - 2 * g, h1 + g + h1 / 2, play = false)
                val s = h2; val wide = (w - 3 * s - 4 * g) / 2 // Prev · Audio · Next circles
                var x = 0f
                listOf(s, wide, s, wide, s).forEach { bw -> pill(x, y2, bw, h2, faint); x += bw + g }
            }
        }
    }
}

/** A sheet row with a check on the right when it's the current choice. */
@Composable
private fun CheckRow(label: String, on: Boolean, sample: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    val c = T2.c
    Row2(label, Modifier.semantics { selected = on }, onClick = onClick) {
        RowText(label)
        sample?.invoke()
        Box(Modifier.size(Space2.touch), contentAlignment = Alignment.Center) { if (on) Icon2(Icons2.Check, c.text, Ctl.SMALL) }
    }
}

/** A row that only says something (version, waiting changes, space used). */
@Composable
private fun InfoRow(ic: Ic2, title: String, value: String) {
    val c = T2.c
    Row2(title) {
        Box(Modifier.width(RowDims.ICON_SLOT), contentAlignment = Alignment.Center) { Icon2(ic, c.text2, Ctl.SMALL) }
        RowText(title, value)
    }
}

/** A sheet's title and an optional line under it. */
@Composable
private fun SheetHead(title: String, body: String? = null, bottom: Dp = SheetDims.GAP, ic: Ic2? = null) {
    val c = T2.c
    Column(Modifier.padding(start = SheetDims.INSET, end = SheetDims.INSET, bottom = bottom)) {
        SheetHeading(title, ic)
        if (body != null) {
            Spacer(Modifier.height(Space2.xs))
            BasicText(body, style = Type2.secondary.copy(color = c.text2))
        }
    }
}

// ---- Look ----

private val THEMES = listOf("dark" to "Dark", "light" to "Light", "system" to "Match phone")
private val SIZES = listOf("24" to "Small", "30" to "Medium", "36" to "Large")
private val OTHERS = listOf("dim" to "Dimmed", "blur" to "Blurred")
private val SHEETS = listOf("gradient" to "Gradient", "frosted" to "Frosted")
private val ALIGNS = listOf("start" to "Left", "center" to "Centre")
private val CANVAS_SOURCES = listOf("spotify" to "Spotify", "apple" to "Apple Music")

private fun LazyListScope.lookGroup(onCorner: () -> Unit) {
    item("app") {
        val corner = rememberScreenCorner()
        Section("App") {
            Segmented(THEMES.map { it.second }, THEMES.indexOfFirst { it.first == Settings.theme }.coerceAtLeast(0), Modifier.padding(horizontal = Space2.gutter, vertical = Space2.s)) { Settings.theme = THEMES[it].first }
            SettingSwitchRow(Icons2.Navbar, "Compact navbar", Settings.compactNavbar, sub = "The bottom bar shows icons without labels") { Settings.compactNavbar = it }
            SettingValueRow(Icons2.ScreenCorner, "Screen corner", "${corner.dp.toInt()} dp", onClick = onCorner)
            SettingSwitchRow(Icons2.Colour, "Song glow on pages", Settings.bgWash, sub = "The playing song's cover glows at the top of pages") { Settings.bgWash = it }
            if (Glass2.FROST) ChoiceRow(Icons2.Appearance, "Bottom sheet background", SHEETS, if (Settings.frostSheets) "frosted" else "gradient", note = "What fills menus and pickers: the cover's colours, or the page behind them, blurred") { Settings.frostSheets = it == "frosted" }
            SettingSwitchRow(Icons2.Rotate, "Rotate with the phone", Settings.autoRotate, sub = "Pages turn sideways when you turn the phone") { Settings.autoRotate = it }
        }
    }
    item("now-playing") {
        Section("Now Playing", "The best part is the stretch people replay most. Double-tap the seek bar to play from it.") {
            CoverStyleTiles()
            if (com.wetune.ui2.np.CoverDrift.offered(Settings.npCover)) SettingSwitchRow(Icons2.Cover, "Moving cover", Settings.npCoverDrift, sub = "The cover drifts slowly in its frame") { Settings.npCoverDrift = it }
            ChoiceRow(Icons2.Colour, "Background", Backdrops + ("black" to "Midnight"), com.wetune.backgroundMigration(Settings.npBackground), note = "What fills Now Playing behind the cover and controls") { Settings.npBackground = it }
            ChoiceRow(Icons2.Colour, "Song title colour", NpLook.INKS, com.wetune.sungMigration(Settings.titleColor), note = inkNote("The colour of the song's name in Now Playing"), sample = { InkSample(it) }) { Settings.titleColor = it }
            ControlsTiles()
            ChoiceRow(Icons2.Seek, "Seek bar style", SeekStyles, com.wetune.seekStyleMigration(Settings.seekStyle), note = "How the progress bar looks", sample = { SeekSample(it) }) { Settings.seekStyle = it }
            ChoiceRow(Icons2.Seek, "Seek bar colour", NpLook.INKS, com.wetune.sungMigration(Settings.seekColor), note = inkNote("The colour of the progress bar. The best part on it is the same colour, darker"), sample = { InkSample(it, bar = true) }) { Settings.seekColor = it }
            SettingSwitchRow(Icons2.Lyrics, "Show the current lyric line", Settings.npShowLine, sub = "The line being sung, under the song") { Settings.npShowLine = it }
            SettingSwitchRow(Icons2.Queue, "Show the next song", Settings.npShowNext, sub = "What plays after this one") { Settings.npShowNext = it }
            SettingSwitchRow(Icons2.Album, "Playing from", Settings.npPlayingFrom, sub = "The album or playlist the song plays from, at the top") { Settings.npPlayingFrom = it }
            SettingSwitchRow(Icons2.StatusBar, "Hide status bar", Settings.npHideStatus, sub = "Hides the clock and battery icons in Now Playing") { Settings.npHideStatus = it }
            SettingSwitchRow(Icons2.BestPart, "Mark the best part on the seek bar", Settings.bestPartMarker, sub = "A small mark where the most replayed part starts") { Settings.bestPartMarker = it }
        }
    }
    item("canvas") {
        val video = Settings.npVideoCover
        Section("Animated covers", "Spotify Canvas or Apple Music's motion art plays in the cover's frame.") {
            SettingSwitchRow(Icons2.Canvas, "Animated cover", video, sub = "A short looping video plays in place of the cover") { Settings.npVideoCover = it }
            ChoiceRow(Icons2.Canvas, "Animated cover source", CANVAS_SOURCES, Settings.canvasSource, enabled = video, note = "Which one plays when both Spotify and Apple Music have one") { Settings.canvasSource = it }
            SettingSwitchRow(Icons2.Canvas, "Animated covers only on Wi-Fi", Settings.npVideoWifiOnly, sub = "On mobile data the still cover shows instead", enabled = video) { Settings.npVideoWifiOnly = it }
            SettingSwitchRow(Icons2.Expand, "Full screen for animated covers", Settings.npImmersiveAuto, sub = "Now Playing grows the video to full screen by itself", enabled = video) { Settings.npImmersiveAuto = it }
        }
    }
    item("lyrics") {
        val sheets = LocalSheets.current
        Section("Lyrics") {
            SettingSwitchRow(Icons2.Cover, "Cover in lyrics", Settings.lyricsCover, sub = "The whole cover stays at the top, with the lyrics under it") { Settings.lyricsCover = it }
            ChoiceRow(Icons2.Lyrics, "Lyrics size", SIZES, Settings.lyricsSize.toString(), note = "How big the lyrics are") { Settings.lyricsSize = it.toInt() }
            ChoiceRow(Icons2.Colour, "Lyrics colour", NpLook.INKS, com.wetune.sungMigration(Settings.lyricsSung), note = inkNote("The colour of the line being sung. Main colour and Accent colour also give the other lines the same colour, dimmer"), sample = { InkSample(it) }) { Settings.lyricsSung = it }
            ChoiceRow(Icons2.Lyrics, "Lyrics animation", LyricAnims, lyricAnim(), note = "How the sung line lights up. Focus: it grows. Wipe: colour sweeps across it. Word bloom: each word rises.") { Settings.lyricsAnim = it }
            ChoiceRow(
                Icons2.Lyrics, "Lines not being sung", OTHERS, Settings.lyricsOthers,
                note = "How the other lines look. " + if (android.os.Build.VERSION.SDK_INT >= 31) "Blurred leaves only the sung line readable. Touch the lyrics to read them all." else "This phone can't blur, so Blurred fades them more. Touch the lyrics to read them all.",
            ) { Settings.lyricsOthers = it }
            ChoiceRow(Icons2.Lyrics, "Lyrics alignment", ALIGNS, com.wetune.alignMigration(Settings.lyricsAlign), note = "Where the lyric lines line up") { Settings.lyricsAlign = it }
            SettingSwitchRow(Icons2.Lyrics, "Light up word by word", Settings.lyricsWords, sub = "When the lyrics have timing for each word") { Settings.lyricsWords = it }
            SettingSwitchRow(Icons2.Romanize, "Romanize lyrics", Settings.lyricsRoman, sub = "Other scripts in Latin letters, with the original small below") { Settings.lyricsRoman = it }
            SettingValueRow(Icons2.Romanize, "Never romanize", SettingsText.romanSummary(Settings.romanKeep, RomanScripts)) { sheets?.show { NeverRomanizeSheet() } }
            SettingSwitchRow(Icons2.Translate, "Translate lyrics", com.wetune.Translate.on, sub = "English under every line, by Google’s Gemini") { on ->
                if (on && !com.wetune.GeminiKey.saved) sheets?.show { TranslateSheet() } else Settings.lyricsTranslate = on
            }
            val tr = com.wetune.Translate.on
            SettingSwitchRow(Icons2.Translate, "Translation under the current line", Settings.lyricsLineEnglish, sub = if (tr) "English in Now Playing, full-screen Canvas and Standby too" else "Turn on Translate lyrics first", enabled = tr) { Settings.lyricsLineEnglish = it }
            SettingValueRow(Icons2.Translate, "Gemini key", if (com.wetune.GeminiKey.saved) "Saved" else "Not set") { sheets?.show { TranslateSheet() } }
            SettingValueRow(Icons2.Sources, "Lyrics sources", if (Settings.lyricsOrder.isBlank()) "Automatic" else "Your order") { sheets?.show { LyricSourcesSheet() } }
        }
    }
    item("standby") {
        val low = Settings.aodLowPower
        Section("Standby", "Long-press the cover, or pick Standby mode in the playing song's menu. Long-press to leave.") {
            StandbyStyleTiles()
            SettingSwitchRow(Icons2.Clock, "Clock", Settings.aodClock, sub = "Shows the time in Standby") { Settings.aodClock = it }
            SettingSwitchRow(Icons2.Lyrics, "Lyrics in Standby", Settings.aodLyrics, sub = if (low) "Low power shows no lyrics" else "The line being sung, as still text", enabled = !low) { Settings.aodLyrics = it }
            SettingSwitchRow(Icons2.LowPower, "Low power", low, sub = "Very dim and grey, nothing moves, saves battery") { Settings.aodLowPower = it }
            ChoiceRow(Icons2.Standby, "Screen in Now Playing", AlwaysOn.Screens, com.wetune.screenCutMigration(Settings.npScreen), note = "What the screen does while Now Playing stays open") { Settings.npScreen = it }
            SettingSwitchRow(Icons2.Rotate, "Always open in landscape", Settings.aodLandscape, sub = "Standby turns sideways even when the phone is upright") { Settings.aodLandscape = it }
        }
    }
}

@Composable
private fun SheetScope.NeverRomanizeSheet() {
    val keep = SettingsText.csv(Settings.romanKeep)
    SheetHead("Never romanize", "Languages you read stay as written.", ic = Icons2.Romanize)
    Column(Modifier.verticalScroll(rememberScrollState())) {
        RomanScripts.forEach { (k, label) -> CheckRow(label, k in keep) { Settings.romanKeep = SettingsText.toggled(Settings.romanKeep, k) } }
    }
}

@Composable
private fun SheetScope.LyricSourcesSheet() {
    val c = T2.c
    val toasts = LocalToasts.current
    val saved = Settings.lyricsOrder
    val auto = saved.isBlank()
    fun save(s: String) { Settings.lyricsOrder = s; Lyrics.clearCache() }
    SheetHead(
        "Lyrics sources",
        if (auto) "Automatic loads the version that best matches the song's title, artist and length, word by word and timed lyrics first."
        else "The first source with lyrics that match the song is used; you can still pick another in the lyrics view.",
        ic = Icons2.Sources,
    )
    SettingSwitchRow(Icons2.Sources, "Automatic order", auto) { on ->
        if (on) { save(""); toasts.show("Lyrics sources back to automatic") { save(saved) } }
        else save(Lyrics.Sources.joinToString(","))
    }
    if (!auto) Column(Modifier.verticalScroll(rememberScrollState())) {
        val list = SettingsText.order(saved, Lyrics.Sources)
        list.forEachIndexed { i, s ->
            Row2(s) {
                RowText("${i + 1}. $s")
                IconButton2(Icons2.MoveUp, "Move $s up", tint = c.text2, enabled = i > 0, size = Ctl.SMALL) { save(SettingsText.moved(list, i, -1).joinToString(",")) }
                IconButton2(Icons2.MoveDown, "Move $s down", tint = c.text2, enabled = i < list.lastIndex, size = Ctl.SMALL) { save(SettingsText.moved(list, i, 1).joinToString(",")) }
            }
        }
    }
}


// ---- Playback ----

/** Levels match Resolver.level(): what each step reaches when the source has it. */
private val LEVELS = listOf(
    "lossless" to "Lossless · FLAC from add-ons",
    "max" to "High · 320 kbps",
    "high" to "Normal · 160 kbps",
    "data" to "Data saver · 70 kbps",
)
private val CROSSFADES = listOf("0" to "Off", "3" to "3 s", "6" to "6 s", "9" to "9 s", "12" to "12 s")
private val MIXES = listOf("radio" to "Songs like it", "artist" to "More by the artist")

private fun LazyListScope.playbackGroup() {
    item("quality") {
        Section("Streaming quality", "The best step a source has the song in; otherwise the best YouTube copy plays.") {
            ChoiceRow(Icons2.Quality, "Quality on Wi-Fi", LEVELS, Settings.maxWifi, note = "The best quality songs play in on Wi-Fi") { Settings.maxWifi = it }
            ChoiceRow(Icons2.Quality, "Quality on mobile data", LEVELS, Settings.maxMobile, note = "The best quality songs play in on mobile data") { Settings.maxMobile = it }
        }
    }
    item("sound") {
        Section("Sound", "With crossfade on, picking or skipping a song fades too.") {
            EqualizerRow()
            SettingSwitchRow(Icons2.Volume, "Even out loudness", Settings.normalize, sub = "Songs play at about the same volume") { Settings.normalize = it }
            SettingSwitchRow(Icons2.Audio, "Skip silence", Settings.skipSilence, sub = "Skips quiet stretches in songs") { Settings.skipSilence = it }
            ChoiceRow(Icons2.Automix, "Crossfade", CROSSFADES, Settings.crossfade, note = "How long one song fades into the next") { Settings.crossfade = it }
        }
    }
    item("queue") {
        val auto = Settings.autoplay
        Section("Queue and behaviour") {
            SettingSwitchRow(Icons2.Automix, "Keep playing similar songs", auto, sub = "More music starts when your queue ends") { Settings.autoplay = it }
            ChoiceRow(Icons2.Queue, "Keep playing with", MIXES, Settings.autoplayMix, enabled = auto, note = "What plays once your queue ends") { Settings.autoplayMix = it }
            SettingSwitchRow(Icons2.Queue, "Keep my queue when I play a song", Settings.keepQueue, sub = "When off, a song you play starts its own radio") { Settings.keepQueue = it }
            SettingSwitchRow(Icons2.BestPart, "Start songs at their best part", Settings.startAtBestPart, sub = "Skips ahead to the most replayed part") { Settings.startAtBestPart = it }
            SettingSwitchRow(Icons2.Headphones, "Pause when headphones disconnect", Settings.pauseOnUnplug, sub = "Wired or Bluetooth, so music never plays out loud") { Settings.pauseOnUnplug = it }
            SettingSwitchRow(Icons2.Close, "Stop when swiped from recent apps", Settings.stopOnSwipe, sub = "Music stops when you swipe WeTune away") { Settings.stopOnSwipe = it }
        }
    }
    item("sources") {
        val sheets = LocalSheets.current
        Section("Sources") {
            SettingSwitchRow(Icons2.Sources, "JioSaavn", Settings.saavnOn, sub = "Plays a 320 kbps copy from JioSaavn when it has the song") { Settings.saavnOn = it }
            Addons.list.forEach { a ->
                SettingValueRow(Icons2.Sources, a.name, "${a.version} · ${if (a.enabled) "On" else "Off"}") { sheets?.show { AddonSheet(a.base) } }
            }
            MenuRow2(Icons2.Plus, "Add a lossless add-on", "Plays FLAC copies from an add-on's link") { sheets?.show { AddAddonSheet() } }
            SettingValueRow(Icons2.Sources, "Subsonic / Navidrome", Settings.subsonicUrl.ifBlank { "Not set" }) { sheets?.show { SubsonicSheet() } }
        }
    }
}

@Composable
private fun SheetScope.AddonSheet(base: String) {
    val a = Addons.list.firstOrNull { it.base == base } ?: return
    SheetHead(a.name, "Version ${a.version}", ic = Icons2.Sources)
    SettingSwitchRow(Icons2.Sources, "Use this add-on", a.enabled, sub = "Lossless copies from it can play") { Addons.setEnabled(a, it) }
    MenuRow2(Icons2.Trash, "Remove add-on") {
        push { ConfirmSheet("Remove ${a.name}?", "Lossless copies from it stop playing. You can add it again from its link.", "Remove add-on") { Addons.remove(a) } }
    }
}

@Composable
private fun SheetScope.AddAddonSheet() {
    val toasts = LocalToasts.current
    var link by remember { mutableStateOf("") }
    SheetHead("Add a lossless add-on", "Paste the add-on's link (…/manifest.json).", ic = Icons2.Plus)
    Column(Modifier.imePadding()) {
        Field2(link, { link = it }, "Add-on link", Modifier.padding(horizontal = Space2.gutter))
        Row(Modifier.fillMaxWidth().padding(horizontal = Space2.s), horizontalArrangement = Arrangement.End) {
            TextButton2("Add", enabled = link.isNotBlank()) {
                val l = link.trim()
                close()
                io(then = { toasts.show("Add-on added") }) { Addons.add(l) }
            }
        }
    }
}

@Composable
private fun SheetScope.SubsonicSheet() {
    var url by remember { mutableStateOf(Settings.subsonicUrl) }
    var user by remember { mutableStateOf(Settings.subsonicUser) }
    var pass by remember { mutableStateOf(Settings.subsonicPass) }
    SheetHead("Subsonic / Navidrome", "Your own server's songs, searched and played like the rest.", ic = Icons2.Sources)
    Column(Modifier.imePadding().padding(horizontal = Space2.gutter), verticalArrangement = Arrangement.spacedBy(Space2.s)) {
        Field2(url, { url = it }, "https://…", label = "Server")
        Field2(user, { user = it }, "Username", label = "User")
        Field2(pass, { pass = it }, "Password", password = true)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton2("Save") {
                Settings.subsonicUrl = url.trim(); Settings.subsonicUser = user.trim(); Settings.subsonicPass = pass
                close()
            }
        }
    }
}

// ---- Account and sync ----

@Composable
private fun AccountGroup(onSignIn: () -> Unit, onSpotify: () -> Unit) {
    val sheets = LocalSheets.current
    val signedIn = InnerTube.signedIn
    Column {
        if (signedIn) {
            val account = Sync.account
            val (state, detail) = SyncLine.of(
                true, Sync.expired, Sync.pulling, Sync.pending,
                Sync.lastPull.takeIf { it > 0 }?.let { (System.currentTimeMillis() - it) / 60_000 },
            )
            YouHeader(account?.photo, account?.name ?: "YouTube Music", state, detail, Modifier.padding(top = Space2.s))
            Section("YouTube Music") {
                if (Sync.expired) MenuRow2(Icons2.You, "Sign in again", "Changes wait here until you do", onClick = onSignIn)
                MenuRow2(Icons2.SyncNow, "Sync now", if (Sync.pulling) "Syncing…" else "Gets your latest likes and playlists now", enabled = !Sync.pulling) { Sync.pull(force = true) }
                InfoRow(Icons2.SyncPending, "Waiting to sync", if (Sync.pending == 0) "Nothing" else "${Sync.pending} change${if (Sync.pending == 1) "" else "s"}")
            }
            Section("Privacy", "Your history shapes YouTube Music's recommendations, here and everywhere you use it.") {
                SettingSwitchRow(Icons2.History, "Add plays to YouTube Music history", Settings.sendHistory, sub = "Songs you play here show in your history") { Settings.sendHistory = it }
            }
        } else Section("YouTube Music") {
            MenuRow2(Icons2.You, "Sign in to YouTube Music", "Likes, playlists and history stay in sync", onClick = onSignIn)
        }
        Section("Spotify", "Without it, animated covers come only from Apple Music, and lyrics from the other sources.") {
            val spotify = SpotifyCanvas.signedIn
            SettingValueRow(Icons2.CanvasSpotify, "Spotify account", (if (spotify) "Signed in" else "Sign in") + " · Used for Canvas videos and lyrics") {
                if (!spotify) onSpotify()
                else sheets?.show {
                    ConfirmSheet("Sign out of Spotify?", "Animated covers then come only from Apple Music, and lyrics from the other sources.", "Sign out of Spotify", Icons2.CanvasSpotify) { SpotifyCanvas.signOut() }
                }
            }
        }
        if (signedIn) Section("Account") {
            MenuRow2(Icons2.SignOut, "Sign out") {
                sheets?.show {
                    ConfirmSheet("Sign out of YouTube Music?", "Your likes and playlists stay on YouTube Music. Changes not yet synced are dropped.", "Sign out", Icons2.SignOut) {
                        Settings.cookie = ""
                        android.webkit.CookieManager.getInstance().removeAllCookies(null)
                        Sync.signedOut()
                    }
                }
            }
        }
    }
}

// ---- Storage ----

private val CACHES = listOf("256" to "256 MB", "512" to "512 MB", "1024" to "1 GB", "2048" to "2 GB")

@Composable
private fun StorageGroup() {
    val ctx = LocalContext.current
    val toasts = LocalToasts.current
    val used by produceState<Long?>(null, Library.downloads.size) { value = withContext(Dispatchers.IO) { Downloads.usedBytes() } }
    val exportLib = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { u -> u?.let { io(then = { toasts.show("Library saved") }) { Library.export(it) } } }
    val importLib = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> u?.let { io(then = { toasts.show("Library restored") }) { Library.import(it) } } }
    val exportSet = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { u ->
        u?.let { io(then = { toasts.show("Settings saved") }) { ctx.contentResolver.openOutputStream(it)?.use { o -> o.write(Settings.exportJson().toByteArray()) } } }
    }
    val importSet = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) appScope.launch {
            val text = withContext(Dispatchers.IO) { runCatching { ctx.contentResolver.openInputStream(u)?.use { it.readBytes().decodeToString() } }.getOrNull() }
            if (text == null) { toasts.show("Couldn't read that file"); return@launch }
            runCatching { Settings.importJson(text) }
                .onSuccess { toasts.show("$it settings applied") }
                .onFailure { toasts.show(it.message ?: "Couldn't load that file") }
        }
    }
    Column {
        Section("Space", "The song cache size takes effect the next time WeTune starts.") {
            val n = Library.downloads.size
            InfoRow(Icons2.Download, "Downloads", "$n song${if (n == 1) "" else "s"} · ${used?.let(SettingsText::size) ?: "…"}")
            ChoiceRow(Icons2.Storage, "Song cache size", CACHES, Settings.cacheMb.toString(), note = "Songs kept on the phone so they start fast") { Settings.cacheMb = it.toInt() }
        }
        Section("On-device library") {
            MenuRow2(Icons2.Export, "Back up library", "Saves your on-device library to a file") { exportLib.launch("wetune-library.json") }
            MenuRow2(Icons2.Import, "Restore library", "Brings back a library from a backup file") { importLib.launch(arrayOf("application/json")) }
        }
        Section("Settings backup", "Sign-ins are never saved to the file.") {
            MenuRow2(Icons2.Export, "Save settings to a file", "Keeps your choices for a new phone or reinstall") { exportSet.launch("wetune-settings.json") }
            MenuRow2(Icons2.Import, "Load settings from a file", "Applies choices from a file you saved") { importSet.launch(arrayOf("application/json")) }
        }
    }
}

// ---- About ----

private val UPDATE_HOW = listOf("app" to "Download and install in the app", "page" to "Open the release page")

@Composable
private fun AboutGroup() {
    val ctx = LocalContext.current
    val sheets = LocalSheets.current
    val installed = remember { Updates.installed() }
    fun open(url: String) { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
    var attempt by remember { mutableIntStateOf(0) }
    val versions by produceState<List<Updates.Past>?>(null, attempt) {
        value = withContext(Dispatchers.IO) { runCatching { Updates.recent() }.getOrNull() } ?: emptyList()
    }
    Column {
        Section("WeTune", "Plays YouTube Music with your account, synced both ways. Not affiliated with Google or YouTube.") {
            InfoRow(Icons2.Info, "Version", installed)
            MenuRow2(Icons2.Star, "Star on GitHub", "Opens WeTune's page on GitHub") { open("https://github.com/thewecas-dev/WeTune") }
            MenuRow2(Icons2.External, "Instagram", "@thewecas") { open("https://www.instagram.com/thewecas/") }
        }
        Section("Updates", "In the app: WeTune downloads the new version and Android asks you to install it. Release page: opens it on GitHub to download yourself.") {
            val p = Updates.progress
            MenuRow2(Icons2.SyncNow, "Check for updates", if (p != null) "Downloading ${(p * 100).toInt()}%" else "Looks for a newer WeTune now", enabled = p == null) { Updates.check(auto = false) }
            ChoiceRow(Icons2.Download, "How updates install", UPDATE_HOW, Settings.updateHow, note = "How a new version gets onto your phone") { Settings.updateHow = it }
        }
        Section("Recent versions") {
            val l = versions
            when {
                l == null -> CaptionLine("Loading…", Modifier.padding(vertical = Space2.s), start = Space2.gutter)
                l.isEmpty() -> MenuRow2(Icons2.Reset, "Couldn't load the versions", "Try again") { attempt++ }
                else -> l.forEach { v ->
                    val date = runCatching { java.time.LocalDate.parse(v.date).format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy")) }.getOrDefault(v.date)
                    SettingValueRow(Icons2.Info, "WeTune ${v.version}", if (v.version == installed) "Installed · $date" else date) {
                        sheets?.show { SheetHead("WeTune ${v.version}", date, ic = Icons2.Info); Notes(v.notes) }
                    }
                }
            }
        }
    }
}

