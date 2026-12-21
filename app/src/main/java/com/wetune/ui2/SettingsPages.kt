package com.wetune.ui2

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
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
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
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
    val bar = @Composable { m: Modifier -> Line2(0.45f, c.text, c.text.copy(alpha = Alpha2.TRACK), m, dragging = false, thickness = shape.lineDp.dp, waves = shape.waves, thumb = shape.thumb) }
    Box(Modifier.width(SEEK_SAMPLE).clearAndSetSemantics {}, contentAlignment = Alignment.CenterStart) {
        if (st == com.wetune.ui2.np.NpControls.Style.Centred) bar(Modifier)
        else Row(Modifier.fillMaxWidth().height(Space2.xl).clip(Shape2.capsule).background(c.text.copy(alpha = 0.08f)).drawBehind {
            if (com.wetune.ui2.np.NpStyleLook.fills(key)) drawRect(c.text.copy(alpha = 0.55f), size = size.copy(width = com.wetune.ui2.np.NpControls.seekX(0.55f, size.width, size.height, st == com.wetune.ui2.np.NpControls.Style.Capsule)))
        }.padding(horizontal = Space2.xs), verticalAlignment = Alignment.CenterVertically) {
            if (st == com.wetune.ui2.np.NpControls.Style.Capsule) Box(Modifier.size(Space2.l).background(c.text, Shape2.capsule))
            if (!com.wetune.ui2.np.NpStyleLook.fills(key)) bar(Modifier.weight(1f).padding(horizontal = Space2.s))
        }
    }
}

private val SEEK_SAMPLE = 128.dp

/** Title colour or Sung line [key] on the playing song: its name in that colour, on the cover's dark ground as in Now Playing (in the light theme too). */
@Composable
private fun InkSample(key: String) {
    val t = com.wetune.Playback.current ?: return
    val hues = rememberHues(t.art)
    val own = hues?.own?.firstOrNull()?.toArgb()?.takeUnless(Accent2::greyish)
    val ground = own?.let { Accent2.page(Accent2.hue(it), dark = true) } ?: Dark2.bg
    val ink = remember(key, hues) { NpLook.sungBrush(NpLook.sung(key, hues, ground)) } ?: androidx.compose.ui.graphics.SolidColor(Dark2.text)
    Box(Modifier.width(SEEK_SAMPLE).height(Space2.xl).background(ground, Shape2.capsule).padding(horizontal = Space2.m).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
        BasicText(t.title, style = Type2.label.copy(brush = ink), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

/** Why every choice looks the same on a grey cover. */
@Composable
private fun inkNote(): String? = "This song's cover has no colour, so each choice is white.".takeIf { rememberHues(com.wetune.Playback.current?.art)?.own?.all { Accent2.greyish(it.toArgb()) } == true }

/** Look › Now Playing › Cover style: three picker tiles, Edge to edge (top and sides, down to the controls, its foot on the
 * screen corner), Full width (the same frame, its foot melting into the colour below) and Square (framed). */
@Composable
private fun CoverStyleTiles() {
    val c = T2.c
    val r = SheetDims.inner(LocalScreenCorner.current)
    Column(Modifier.padding(horizontal = Space2.gutter, vertical = Space2.s)) {
        BasicText("Cover style", Modifier.padding(bottom = Space2.s), style = Type2.label.copy(color = c.text2))
        val gap = if (narrowScreen()) Space2.s else Space2.m // narrow: the label under each sketch first; two lines at worst, the tiles one height
        Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(gap)) {
            COVER_STYLES.forEach { (k, label) ->
                val on = Settings.npCover == k
                Column(
                    Modifier.weight(1f).fillMaxHeight().clip(Shape2.rounded(r)).frostButton(Shape2.rounded(r))
                        .then(if (on) Modifier.border(2.dp, primaryFill(), Shape2.rounded(r)) else Modifier)
                        .press2(label) { Settings.npCover = k }.semantics { selected = on }.padding(gap),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // a tiny Now Playing: the cover (melting away, ending on a corner, or a framed square) over the colour below
                    val ink = c.text.copy(alpha = 0.55f)
                    Box(Modifier.fillMaxWidth().height(COVER_TILE).clip(Shape2.rounded(Shape2.FLOOR * 2)).background(c.text.copy(alpha = 0.08f))) {
                        if (k == "full") Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.6f to ink, 1f to ink.copy(alpha = 0f))))
                        else if (k == "edge") Box(Modifier.fillMaxWidth().fillMaxHeight(0.72f).background(ink, androidx.compose.foundation.shape.RoundedCornerShape(bottomStart = Shape2.FLOOR * 2, bottomEnd = Shape2.FLOOR * 2)))
                        else Box(Modifier.align(Alignment.TopCenter).padding(top = Space2.s).size(COVER_TILE * 0.5f).background(ink, Shape2.rounded(Shape2.FLOOR * 2)))
                        Box(Modifier.align(Alignment.BottomStart).padding(Space2.s).fillMaxWidth(0.6f).height(Space2.xs).background(ink, Shape2.capsule))
                    }
                    BasicText(label, Modifier.padding(top = Space2.s), style = Type2.label.copy(color = if (on) c.text else c.text2, textAlign = androidx.compose.ui.text.style.TextAlign.Center))
                }
            }
        }
    }
}

private val COVER_STYLES = listOf("full" to "Full width", "square" to "Square", "edge" to "Edge to edge")
private val COVER_TILE = 96.dp

/**
 * Look › Now Playing › Controls: three picker tiles, Centred (C3), Capsule (Prev | the seek capsule with Play inside | Next)
 * and Split (Play | seek | Like over Prev · Lyrics · Audio · Queue · Next). Each a tiny sketch of its transport and dock rows.
 */
@Composable
private fun ControlsTiles() {
    val c = T2.c
    val r = SheetDims.inner(LocalScreenCorner.current)
    Column(Modifier.padding(horizontal = Space2.gutter, vertical = Space2.s)) {
        BasicText("Controls", Modifier.padding(bottom = Space2.s), style = Type2.label.copy(color = c.text2))
        val gap = if (narrowScreen()) Space2.s else Space2.m // narrow: the label under each sketch first; two lines at worst, the tiles one height
        Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(gap)) {
            com.wetune.ui2.np.NpControls.Style.entries.forEach { st ->
                val on = com.wetune.ui2.np.NpControls.style(Settings.npRoomControls) == st
                Column(
                    Modifier.weight(1f).fillMaxHeight().clip(Shape2.rounded(r)).frostButton(Shape2.rounded(r))
                        .then(if (on) Modifier.border(2.dp, primaryFill(), Shape2.rounded(r)) else Modifier)
                        .press2(st.label) { Settings.npRoomControls = st.key }.semantics { selected = on }.padding(gap),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val ink = c.text.copy(alpha = 0.55f)
                    val faint = c.text.copy(alpha = 0.2f)
                    androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(CONTROLS_TILE)) {
                        val w = size.width; val u = size.height / 8; val g = u / 2
                        fun box(x: Float, y: Float, bw: Float, bh: Float, col: androidx.compose.ui.graphics.Color, cr: Float = u / 2) =
                            drawRoundRect(col, androidx.compose.ui.geometry.Offset(x, y), androidx.compose.ui.geometry.Size(bw, bh), androidx.compose.ui.geometry.CornerRadius(cr))
                        // Capsule and Split: every shape a full pill or circle, as in the room (2026-12-14)
                        fun pill(x: Float, y: Float, bw: Float, bh: Float, col: androidx.compose.ui.graphics.Color) = box(x, y, bw, bh, col, bh / 2)
                        val h2 = 2 * u; val y2 = 5 * u // the 56 buttons
                        val h1 = h2 * com.wetune.ui2.np.NpControls.row(st, 0f) / com.wetune.ui2.np.NpControls.SIDE; val y1 = if (st == com.wetune.ui2.np.NpControls.Style.Centred) u else 2.5f * u - h1 / 2
                        // the seek capsule: filled (Thick), or the bar inside it, from [x0]
                        val fills = com.wetune.ui2.np.NpStyleLook.fills(Settings.seekStyle)
                        fun seek(x: Float, bw: Float, x0: Float, play: Boolean) {
                            pill(x, y1, bw, h1, faint)
                            if (fills) { translate(x, y1) { clipPath(androidx.compose.ui.graphics.Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, bw, h1, androidx.compose.ui.geometry.CornerRadius(h1 / 2))) }) { drawRect(ink, size = androidx.compose.ui.geometry.Size(com.wetune.ui2.np.NpControls.seekX(0.55f, bw, h1, play), h1)) } }; return }
                            val lw = x + bw - h1 / 2 - x0
                            pill(x0, y1 + h1 / 2 - u / 8, lw, u / 4, faint); pill(x0, y1 + h1 / 2 - u / 8, lw * 0.6f, u / 4, c.text)
                        }
                        when (st) {
                            com.wetune.ui2.np.NpControls.Style.Centred -> {
                                box(0f, y1, w, u / 3, ink, u / 6)
                                box(w / 2 - 1.5f * u, y1 + u, 3 * u, 3 * u, ink, 1.5f * u)
                                box(w / 2 - 2 * u, y2 + u / 2, 4 * u, u * 1.5f, faint, u)
                            }
                            com.wetune.ui2.np.NpControls.Style.Capsule -> {
                                pill(0f, 1.5f * u, h2, h2, faint); pill(w - h2, 1.5f * u, h2, h2, faint)
                                seek(2 * u + g, w - 4 * u - 2 * g, 2 * u + g + h1 + g / 2, play = true)
                                pill(2 * u + g + g / 2, y1 + g / 2, h1 - g, h1 - g, c.text)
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
                    BasicText(st.label, Modifier.padding(top = Space2.s), style = Type2.label.copy(color = if (on) c.text else c.text2, textAlign = androidx.compose.ui.text.style.TextAlign.Center))
                }
            }
        }
    }
}

private val CONTROLS_TILE = 64.dp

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

private val THEMES = listOf("dark" to "Dark", "light" to "Light", "system" to "Auto")
private val SIZES = listOf("24" to "Small", "30" to "Medium", "36" to "Large")
private val OTHERS = listOf("dim" to "Dimmed", "blur" to "Blurred")
private val ALIGNS = listOf("start" to "Left", "center" to "Centre")
private val SEEK_COLOURS = listOf("theme" to "Plain", "cover" to "Cover colour")
private val CANVAS_SOURCES = listOf("spotify" to "Spotify", "apple" to "Apple Music")

private fun LazyListScope.lookGroup(onCorner: () -> Unit) {
    item("app") {
        val corner = rememberScreenCorner()
        Section("App") {
            Segmented(THEMES.map { it.second }, THEMES.indexOfFirst { it.first == Settings.theme }.coerceAtLeast(0), Modifier.padding(horizontal = Space2.gutter, vertical = Space2.s)) { Settings.theme = THEMES[it].first }
            SettingSwitchRow(Icons2.Navbar, "Compact navbar", Settings.compactNavbar, sub = "Icons only, no labels") { Settings.compactNavbar = it }
            SettingValueRow(Icons2.ScreenCorner, "Screen corner", "${corner.dp.toInt()} dp", onClick = onCorner)
            SettingSwitchRow(Icons2.Colour, "Song glow on pages", Settings.bgWash, sub = "Home, Library, Search and Settings show the playing song's cover, blurred, at the top") { Settings.bgWash = it }
            SettingSwitchRow(Icons2.Rotate, "Rotate with the phone", Settings.autoRotate) { Settings.autoRotate = it }
        }
    }
    item("now-playing") {
        Section("Now Playing", "The best part is the stretch people replay most. Double-tap the seek bar to play from it.") {
            CoverStyleTiles()
            ChoiceRow(Icons2.Colour, "Background", Backdrops + ("black" to "Midnight"), com.wetune.backgroundMigration(Settings.npBackground)) { Settings.npBackground = it }
            ChoiceRow(Icons2.Colour, "Title colour", NpLook.INKS, com.wetune.sungMigration(Settings.titleColor), note = inkNote(), sample = { InkSample(it) }) { Settings.titleColor = it }
            ControlsTiles()
            ChoiceRow(Icons2.Seek, "Seek bar", SeekStyles, com.wetune.seekStyleMigration(Settings.seekStyle), sample = { SeekSample(it) }) { Settings.seekStyle = it }
            ChoiceRow(Icons2.Seek, "Seek bar colour", SEEK_COLOURS, Settings.seekColor) { Settings.seekColor = it }
            SettingSwitchRow(Icons2.Lyrics, "Show the current lyric line", Settings.npShowLine) { Settings.npShowLine = it }
            SettingSwitchRow(Icons2.Queue, "Show the next song", Settings.npShowNext) { Settings.npShowNext = it }
            SettingSwitchRow(Icons2.Album, "Playing from", Settings.npPlayingFrom, sub = "The album or playlist it plays from") { Settings.npPlayingFrom = it }
            SettingSwitchRow(Icons2.StatusBar, "Hide status bar", Settings.npHideStatus) { Settings.npHideStatus = it }
            SettingSwitchRow(Icons2.BestPart, "Mark the best part on the seek bar", Settings.bestPartMarker) { Settings.bestPartMarker = it }
        }
    }
    item("canvas") {
        val video = Settings.npVideoCover
        Section("Animated covers", "Spotify Canvas or Apple Music's motion art plays in the cover's frame.") {
            SettingSwitchRow(Icons2.Canvas, "Animated cover", video) { Settings.npVideoCover = it }
            ChoiceRow(Icons2.Canvas, "When a song has both", CANVAS_SOURCES, Settings.canvasSource, enabled = video) { Settings.canvasSource = it }
            SettingSwitchRow(Icons2.Canvas, "Canvas only on Wi-Fi", Settings.npVideoWifiOnly, enabled = video) { Settings.npVideoWifiOnly = it }
            SettingSwitchRow(Icons2.Expand, "Go immersive when a song has a Canvas", Settings.npImmersiveAuto, enabled = video) { Settings.npImmersiveAuto = it }
        }
    }
    item("lyrics") {
        val sheets = LocalSheets.current
        Section("Lyrics") {
            ChoiceRow(Icons2.Lyrics, "Size", SIZES, Settings.lyricsSize.toString()) { Settings.lyricsSize = it.toInt() }
            ChoiceRow(Icons2.Colour, "Sung line", NpLook.INKS, com.wetune.sungMigration(Settings.lyricsSung), note = inkNote(), sample = { InkSample(it) }) { Settings.lyricsSung = it }
            ChoiceRow(Icons2.Lyrics, "Animation", LyricAnims, lyricAnim()) { Settings.lyricsAnim = it }
            ChoiceRow(
                Icons2.Lyrics, "Other lines", OTHERS, Settings.lyricsOthers,
                note = if (android.os.Build.VERSION.SDK_INT >= 31) "Blurred leaves only the sung line readable. Touch the lyrics to read them all." else "This phone can't blur, so Blurred fades them more. Touch the lyrics to read them all.",
            ) { Settings.lyricsOthers = it }
            ChoiceRow(Icons2.Lyrics, "Alignment", ALIGNS, com.wetune.alignMigration(Settings.lyricsAlign)) { Settings.lyricsAlign = it }
            SettingSwitchRow(Icons2.Lyrics, "Light up word by word", Settings.lyricsWords) { Settings.lyricsWords = it }
            SettingSwitchRow(Icons2.Romanize, "Romanize", Settings.lyricsRoman, sub = "Latin letters on every screen") { Settings.lyricsRoman = it }
            SettingValueRow(Icons2.Romanize, "Never romanize", SettingsText.romanSummary(Settings.romanKeep, RomanScripts)) { sheets?.show { NeverRomanizeSheet() } }
            SettingValueRow(Icons2.Sources, "Lyrics sources", if (Settings.lyricsOrder.isBlank()) "Automatic" else "Your order") { sheets?.show { LyricSourcesSheet() } }
        }
    }
    item("standby") {
        val low = Settings.aodLowPower
        Section("Standby", "Long-press the cover, or pick Standby mode in the playing song's menu. Long-press to leave.") {
            ChoiceRow(Icons2.Standby, "Style", AlwaysOn.Styles, AlwaysOn.style) { Settings.aodStyle = it }
            SettingSwitchRow(Icons2.Clock, "Clock", Settings.aodClock) { Settings.aodClock = it }
            SettingSwitchRow(Icons2.Lyrics, "Lyrics in Standby", Settings.aodLyrics, sub = if (low) "Low power shows no lyrics" else "The line being sung, as still text", enabled = !low) { Settings.aodLyrics = it }
            SettingSwitchRow(Icons2.LowPower, "Low power", low, sub = "8 % brightness, greys, nothing moves") { Settings.aodLowPower = it }
            ChoiceRow(Icons2.Standby, "While Now Playing is open", AlwaysOn.Screens, com.wetune.screenCutMigration(Settings.npScreen)) { Settings.npScreen = it }
            SettingSwitchRow(Icons2.Rotate, "Always open in landscape", Settings.aodLandscape) { Settings.aodLandscape = it }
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
        Section("Quality", "The best step a source has the song in; otherwise the best YouTube copy plays.") {
            ChoiceRow(Icons2.Quality, "On Wi-Fi", LEVELS, Settings.maxWifi) { Settings.maxWifi = it }
            ChoiceRow(Icons2.Quality, "On mobile data", LEVELS, Settings.maxMobile) { Settings.maxMobile = it }
        }
    }
    item("sound") {
        Section("Sound", "With crossfade on, picking or skipping a song fades too.") {
            SettingSwitchRow(Icons2.Volume, "Even out loudness", Settings.normalize) { Settings.normalize = it }
            SettingSwitchRow(Icons2.Audio, "Skip silence", Settings.skipSilence) { Settings.skipSilence = it }
            ChoiceRow(Icons2.Automix, "Crossfade", CROSSFADES, Settings.crossfade) { Settings.crossfade = it }
        }
    }
    item("queue") {
        val auto = Settings.autoplay
        Section("Queue and behaviour") {
            SettingSwitchRow(Icons2.Automix, "Keep playing similar songs", auto, sub = "When the queue ends") { Settings.autoplay = it }
            ChoiceRow(Icons2.Queue, "Play", MIXES, Settings.autoplayMix, enabled = auto) { Settings.autoplayMix = it }
            SettingSwitchRow(Icons2.BestPart, "Start songs at their best part", Settings.startAtBestPart) { Settings.startAtBestPart = it }
            SettingSwitchRow(Icons2.Headphones, "Pause when headphones disconnect", Settings.pauseOnUnplug) { Settings.pauseOnUnplug = it }
            SettingSwitchRow(Icons2.Close, "Stop when swiped from recent apps", Settings.stopOnSwipe) { Settings.stopOnSwipe = it }
        }
    }
    item("sources") {
        val sheets = LocalSheets.current
        Section("Sources") {
            SettingSwitchRow(Icons2.Sources, "JioSaavn (320 kbps)", Settings.saavnOn) { Settings.saavnOn = it }
            Addons.list.forEach { a ->
                SettingValueRow(Icons2.Sources, a.name, "${a.version} · ${if (a.enabled) "On" else "Off"}") { sheets?.show { AddonSheet(a.base) } }
            }
            MenuRow2(Icons2.Plus, "Add a lossless add-on") { sheets?.show { AddAddonSheet() } }
            SettingValueRow(Icons2.Sources, "Subsonic / Navidrome", Settings.subsonicUrl.ifBlank { "Not set" }) { sheets?.show { SubsonicSheet() } }
        }
    }
}

@Composable
private fun SheetScope.AddonSheet(base: String) {
    val a = Addons.list.firstOrNull { it.base == base } ?: return
    SheetHead(a.name, "Version ${a.version}", ic = Icons2.Sources)
    SettingSwitchRow(Icons2.Sources, "Use this add-on", a.enabled) { Addons.setEnabled(a, it) }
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
                MenuRow2(Icons2.SyncNow, "Sync now", if (Sync.pulling) "Syncing…" else null, enabled = !Sync.pulling) { Sync.pull(force = true) }
                InfoRow(Icons2.SyncPending, "Waiting to sync", if (Sync.pending == 0) "Nothing" else "${Sync.pending} change${if (Sync.pending == 1) "" else "s"}")
            }
            Section("Privacy", "Your history shapes YouTube Music's recommendations, here and everywhere you use it.") {
                SettingSwitchRow(Icons2.History, "Add plays to YouTube Music history", Settings.sendHistory) { Settings.sendHistory = it }
            }
        } else Section("YouTube Music") {
            MenuRow2(Icons2.You, "Sign in to YouTube Music", "Likes, playlists and history stay in sync", onClick = onSignIn)
        }
        Section("Spotify", "Spotify's login is used only for Canvas. Without it, Apple Music's animated covers play.") {
            val spotify = SpotifyCanvas.signedIn
            SettingValueRow(Icons2.CanvasSpotify, "Spotify Canvas", if (spotify) "Signed in" else "Sign in") {
                if (!spotify) onSpotify()
                else sheets?.show {
                    ConfirmSheet("Sign out of Spotify?", "Songs show Apple Music's animated covers instead of Canvas.", "Sign out of Spotify", Icons2.CanvasSpotify) { SpotifyCanvas.signOut() }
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
            ChoiceRow(Icons2.Storage, "Song cache", CACHES, Settings.cacheMb.toString()) { Settings.cacheMb = it.toInt() }
        }
        Section("On-device library") {
            MenuRow2(Icons2.Export, "Back up library") { exportLib.launch("wetune-library.json") }
            MenuRow2(Icons2.Import, "Restore library") { importLib.launch(arrayOf("application/json")) }
        }
        Section("Settings", "Sign-ins are never saved to the file.") {
            MenuRow2(Icons2.Export, "Save settings to a file") { exportSet.launch("wetune-settings.json") }
            MenuRow2(Icons2.Import, "Load settings from a file") { importSet.launch(arrayOf("application/json")) }
        }
    }
}

// ---- About ----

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
            val p = Updates.progress
            MenuRow2(Icons2.SyncNow, "Check for updates", if (p != null) "Downloading ${(p * 100).toInt()}%" else null, enabled = p == null) { Updates.check(auto = false) }
            MenuRow2(Icons2.Star, "Star on GitHub") { open("https://github.com/thewecas-dev/WeTune") }
            MenuRow2(Icons2.External, "Instagram", "@thewecas") { open("https://www.instagram.com/thewecas/") }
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

