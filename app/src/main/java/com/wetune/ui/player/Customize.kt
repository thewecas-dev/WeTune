package com.wetune.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.drawText
import com.wetune.ui.press
import com.wetune.ui.barGesture
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import com.wetune.COVER_AUTO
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

private val SeekStyles = listOf(
    "auto" to "Automatic", "thin" to "Line", "thick" to "Thick", "wave" to "Wave", "waves" to "Layered waves", "bars" to "Bars", "capsule" to "Capsule (time inside)",
)

private val Aspects = listOf(
    "1:1" to "Square", "4:5" to "4:5", "3:4" to "3:4", "9:16" to "Tall 9:16", "16:9" to "Wide 16:9",
    "device" to "Phone", "fill" to "Fill the space", "original" to "Uncropped",
)

private val Lines = listOf("0" to "None", "1" to "One line", "3" to "Three lines")

private fun nameOf(list: List<Pair<String, String>>, key: String) = list.firstOrNull { it.first == key }?.second ?: key

/**
 * Settings › Now Playing, in the screen's order from the back: the background, the cover and its shape, the controls'
 * layout, the seek bar, the card behind the controls, the top of the screen. Every picture tile is the real part.
 */
@Composable
fun NowPlayingSettingsBody() {
    val t = sampleTrack()
    val layout = controlLayout
    val seekOn = layout == "default" || layout == "tiles" || layout == "card"
    val cover = Settings.coverStyle.takeIf { s -> CoverStyles.any { it.first == s } } ?: "plain"

    Section("Background", "What fills the screen behind the cover.")
    TilePicker(Backdrops, backdrop, 84.dp, 150.dp, { Settings.npBackground = it }) { BackdropTile(t, it) }

    Section("Cover", "How the song's artwork is shown.")
    TilePicker(CoverStyles, cover, 84.dp, 112.dp, { Settings.coverStyle = it }) { CoverTile(t, drawnCoverStyle(it)) }
    CoverAdjust(t, cover)
    if (cover == "edge") Note("A full-width cover sits at the top, edge to edge, fading into the background.")

    Section("Layout", "How the play, skip and other buttons are arranged.")
    TilePicker(ControlLayouts, layout, 132.dp, 90.dp, { Settings.npControls = it }) { DeckTile(t, it) }
    if (layout == "default") Group(Modifier.padding(top = 8.dp)) {
        SwitchRow("Shuffle and Repeat beside play", Settings.npShuffleRepeat, last = true, note = "Puts them either side of the play buttons.") { Settings.npShuffleRepeat = it }
    }

    Section("Seek bar", "The bar that shows how far into the song you are.")
    if (seekOn) {
        TilePicker(SeekStyles, Settings.seekStyle, 120.dp, 36.dp, { Settings.seekStyle = it }) { SeekTile(t, it) }
        Group(Modifier.padding(top = 8.dp)) {
            Segments("Colour", listOf("theme" to "Plain", "cover" to "Cover colour"), Settings.seekColor, note = "Plain, or a colour from the cover.") { Settings.seekColor = it }
            SwitchRow("Mark the best part", Settings.bestPartMarker, last = true, note = "Shows the most replayed part brighter.") { Settings.bestPartMarker = it }
        }
        Note("The best part is the stretch people replay most; double-tap the seek bar to play from there.")
    } else Note("${nameOf(ControlLayouts, layout)} draws its own seek capsule in the cover colour, so there is nothing to pick here.")

    Section("Card", "The panel behind the controls: its material, colour and shape.")
    val material = CardMaterials.firstOrNull { it.first == Settings.npCardMaterial }?.first ?: "frost"
    TilePicker(CardMaterials, material, 132.dp, 90.dp, { Settings.npCardMaterial = it }) { DeckTile(t, layout, materialFor(it, android.os.Build.VERSION.SDK_INT)) }
    if (material == "frost" && android.os.Build.VERSION.SDK_INT < 31) Note("This phone can't blur live, so Vibrant frost shows as Pigment.")
    CardSettings(layout)

    Section("Top of screen", "What shows above the cover.")
    Group {
        SwitchRow("Grabber", Settings.npGrabber, note = "The small handle for pulling Now Playing down.") { Settings.npGrabber = it }
        SwitchRow("Playing from", Settings.npPlayingFrom, note = "The album or playlist the song is playing from.") { Settings.npPlayingFrom = it }
        SwitchRow("Hide status bar", Settings.npHideStatus, last = true, note = "Hides the clock and phone icons here.") { Settings.npHideStatus = it }
    }

    SungColourPicker()
    Note("Lyrics under the title are set in Lyrics › Where lyrics show. Defaults are marked: “Default” in lists, a notch on sliders.")
}

/** A section title with a one-line note under it saying what the section changes. */
@Composable
private fun Section(title: String, note: String) {
    Caption(title)
    Txt(note, Type.sub, Modifier.padding(start = 32.dp, end = 32.dp, bottom = 8.dp), color = WT.c.onSecondary, lines = 2)
}

/**
 * Title and sung line (Settings.lyricsSung, on both the Lyrics and Now Playing pages): [SungColors] as circles in the
 * sample cover's real colours, as they read on a dark card. The chosen one has a ring.
 */
@Composable
internal fun SungColourPicker() {
    val c = WT.c
    Section("Title and sung line", "The colour of the song title in Now Playing and of the lyric line being sung.")
    val cs = coverColors(sampleTrack().art)
    val chosen = Settings.lyricsSung.takeIf { k -> SungColors.any { it.first == k } } ?: "cover"
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        SungColors.forEach { (key, label) ->
            val on = key == chosen
            val brush = cs?.let { sungBrushOf(key, it, Color(0xFF101011), true) }
            val fill = if (key == "white") Color.White else Color(0xFF8E8E93) // White, or a grey until the cover's colours load
            Column(
                Modifier.width(52.dp).semantics { selected = on }.press("$label title and sung line" + if (on) ", chosen" else "", shape = CircleShape) { Settings.lyricsSung = key },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.size(44.dp).border(2.dp, if (on) c.on else Color.Transparent, CircleShape).padding(4.dp).clip(CircleShape)
                        .drawBehind { if (brush != null) drawRect(brush) else drawRect(fill) }
                        .border(0.5.dp, c.separator, CircleShape),
                )
                Spacer(Modifier.height(4.dp))
                Txt(label, Type.caption, color = if (on) c.on else c.onSecondary)
            }
        }
    }
}

/**
 * The cover's own options. Its way (Record) and its shape are pictures on the page; only the fine-tuning (size,
 * position, corners, shadow) folds under Adjust, and only the parts that apply.
 */
@Composable
private fun CoverAdjust(t: com.wetune.sources.Track, cover: String) {
    val record = cover == "record"
    val vinyl = record && Settings.recordVariant == "edge"
    val edge = cover == "edge"
    var open by remember { mutableStateOf(false) }
    if (record) {
        Section("Record", "Where the record sits and how it's dressed.")
        TilePicker(RecordVariants, Settings.recordVariant, 84.dp, 112.dp, { Settings.recordVariant = it }) { CoverTile(t, drawnCoverStyle("record", it)) }
    }
    // the WeTune mark and Record are round: no shape
    if (cover != "cue" && !record) {
        Section("Shape", "The cover's proportions: square, tall, wide or as it is.")
        TilePicker(Aspects, Settings.coverAspect, 72.dp, 96.dp, { Settings.coverAspect = it }) { CoverTile(t, coverStyle, aspect = it) }
    }
    // Off the edge has its own size and place: nothing more to adjust
    if (vinyl) return
    Group(Modifier.padding(top = 8.dp)) {
        Fold("Adjust size, position and corners", open, { open = !open }) {
            val place = { v: Int -> when (v) { 0 -> "At the top"; 50 -> "Middle"; 100 -> "At the bottom"; else -> "$v %" } }
            if (edge) {
                // full width: always edge to edge, so Size is its height and Position where it sits, from the top down
                SliderRow("Size", Settings.edgeSize, 55..120, { "$it %" }, key = "np2_edge_size", note = "How tall the cover is.") { Settings.edgeSize = it }
                SliderRow("Position", if (Settings.edgePlace == COVER_AUTO) 0 else Settings.edgePlace, 0..100, place, mark = 0, last = true, onReset = { Settings.edgePlace = COVER_AUTO }, note = "How far down the screen it sits.") { Settings.edgePlace = it }
                return@Fold
            }
            // "Fill the space" takes all the room above the controls: no size or position to set
            val sized = Settings.coverAspect != "fill" || cover == "cue" || record
            val fixed = record || cover == "polaroid" || cover == "cue" // their own outline: corners do nothing
            val plain = cover == "plain"
            val end = !fixed || plain
            if (sized) SliderRow("Size", Settings.coverSize, 55..120, { "$it %" }, key = "np2_cover_size", note = "How big the cover is.") { Settings.coverSize = it }
            // from touching the top edge (0 %) to touching the bottom edge (100 %); never moved = the default spot, the notch
            val auto = NowPlaying.coverAutoPos.coerceIn(0, 100)
            if (sized) SliderRow(
                "Position", if (Settings.coverPlace == COVER_AUTO) auto else Settings.coverPlace, 0..100, place, mark = auto, last = !end,
                onReset = { Settings.coverPlace = COVER_AUTO }, // double-tap: back to the real default spot, not its %
                note = "Where it sits, from the top of the screen to the bottom.",
            ) { Settings.coverPlace = it }
            if (!fixed) {
                val corner = { v: Int -> when (v) { 0 -> "Square"; 100 -> "Round"; else -> "$v %" } }
                val split = Settings.coverCornersSplit
                if (!split) SliderRow("Corners", Settings.coverRadius, 0..100, corner, key = "np2_cover_radius", note = "How round the cover's corners are.") { Settings.coverRadius = it }
                else {
                    SliderRow("Top left", Settings.coverCornerTL, 0..100, corner, key = "np2_cover_corner_tl", note = "How round this corner is.") { Settings.coverCornerTL = it }
                    SliderRow("Top right", Settings.coverCornerTR, 0..100, corner, key = "np2_cover_corner_tr", note = "How round this corner is.") { Settings.coverCornerTR = it }
                    SliderRow("Bottom right", Settings.coverCornerBR, 0..100, corner, key = "np2_cover_corner_br", note = "How round this corner is.") { Settings.coverCornerBR = it }
                    SliderRow("Bottom left", Settings.coverCornerBL, 0..100, corner, key = "np2_cover_corner_bl", note = "How round this corner is.") { Settings.coverCornerBL = it }
                }
                SwitchRow("Shape each corner", split, last = !plain, note = "Round each corner on its own.") { on ->
                    // start the four from the current shared value, so switching never jumps
                    if (on) Settings.coverRadius.let { Settings.coverCornerTL = it; Settings.coverCornerTR = it; Settings.coverCornerBR = it; Settings.coverCornerBL = it }
                    Settings.coverCornersSplit = on
                }
            }
            if (plain) {
                SwitchRow("Smooth corners", Settings.coverSmooth, note = "Softer, continuous curves at the corners.") { Settings.coverSmooth = it }
                SliderRow("Shadow", Settings.coverShadowStrength, 0..100, { if (it == 0) "Off" else "$it %" }, last = true, key = "np2_cover_shadow_strength", note = "A soft shadow under the cover.") { Settings.coverShadowStrength = it }
            }
        }
    }
}

/** The card behind the controls: its tint (None = no card), then strength, blur, margin and corners under Adjust. */
@Composable
private fun CardSettings(layout: String) {
    val blackCard = layout == "card"
    // Black card on the Black (or None) tint keeps its own solid black: only the margin and corners apply then
    val styled = !solidBlackCard(layout)
    val tint = cardTintKey()
    var open by remember { mutableStateOf(false) }
    // the tint, strength and blur belong to Classic; the materials take their colour from the cover
    val classic = cardMaterial() == "classic"
    if (classic) {
        TintPicker()
        if (blackCard) Note("Black keeps Black card's own solid black. Any other tint colours the card, with its blur and depth.")
        if (tint == "none" && !blackCard) return
    }
    Group(Modifier.padding(top = 8.dp)) {
        Fold("Adjust the card", open, { open = !open }, last = true) {
            if (classic && styled && tint != "auto") {
                SliderRow("Strength", Settings.npCardStrength, 0..100, { when (it) { 0 -> "Clear"; 100 -> "Solid"; else -> "$it %" } }, key = "np2_card_strength", note = "How strongly the colour covers the card.") { Settings.npCardStrength = it }
                SliderRow("Blur", Settings.npCardBlur, 0..80, { if (it == 0) "None" else "$it dp" }, key = "np2_card_blur", note = "How much the card blurs what's behind it.") { Settings.npCardBlur = it }
            }
            SliderRow("Margin", Settings.npCardInset, 0..24, { if (it == 0) "None" else "$it dp" }, key = "np2_card_inset", note = "Space between the card and the screen's edges.") { Settings.npCardInset = it }
            // one slider for the corners: its top stop follows the screen's own corners (saved as −1)
            val follow = 49
            SliderRow(
                "Corners", if (Settings.sheetRadius < 0) follow else Settings.sheetRadius, 0..follow,
                { if (it == follow) "Follow the screen" else "$it dp" }, last = !classic || !styled || tint != "auto", mark = follow,
                note = "How round the card's corners are.",
            ) { Settings.sheetRadius = if (it == follow) -1 else it }
            if (classic && styled && tint == "auto") GroupRow("Same frost as the navbar", value = "Appearance", last = true) { com.wetune.ui.Nav.open(com.wetune.ui.Route.Settings("appearance")) }
        }
    }
}

/** Settings › Canvas & immersive: the animated cover, whose Canvas plays, and immersive view. */
@Composable
fun CanvasSettingsBody() {
    val t = sampleTrack()
    val video = Settings.npVideoCover
    Caption("Animated cover")
    Group {
        SwitchRow("Animated cover", video, last = !video) { Settings.npVideoCover = it }
        if (video) {
            SwitchRow("Only on Wi-Fi", Settings.npVideoWifiOnly) { Settings.npVideoWifiOnly = it }
            Segments("When a song has both", listOf("spotify" to "Spotify", "apple" to "Apple Music"), Settings.canvasSource) { Settings.canvasSource = it }
            // Spotify Canvas needs the user's Spotify login; without it, Apple Music's animated album covers are used
            val spotify = Settings.spotifyDc.isNotBlank()
            GroupRow("Spotify Canvas", value = if (spotify) "Signed in" else "Sign in", chevron = !spotify, last = true) {
                if (!spotify) com.wetune.ui.Nav.open(com.wetune.ui.Route.SpotifyLogin)
                else com.wetune.ui.Sheet.show {
                    com.wetune.ui.SheetTitle("Spotify Canvas")
                    com.wetune.ui.MenuRow(Icons.SignOut, "Sign out of Spotify") { com.wetune.SpotifyCanvas.signOut() }
                }
            }
        }
    }
    Note("Spotify Canvas or Apple Music's motion art in place of the cover. The switch on the cover picks one per song too.")
    if (!video) return
    Caption("Immersive view")
    Group { SwitchRow("Go immersive when a song has a Canvas", Settings.npImmersiveAuto, last = true) { Settings.npImmersiveAuto = it } }
    Spacer(Modifier.height(8.dp))
    TilePicker(ImmersiveStyles, Settings.npImmersiveStyle, 72.dp, 150.dp, { Settings.npImmersiveStyle = it }) { ImmersiveTile(t, it) }
    Note("Tap a playing Canvas to go in or out. Lyric lines over it: Lyrics › Where lyrics show.")
}

/** Settings › Standby: its look, what it shows, and when Now Playing turns into it. */
@Composable
fun StandbySettingsBody() {
    val t = sampleTrack()
    Caption("Style")
    TilePicker(AlwaysOn.Styles, AlwaysOn.style, 72.dp, 150.dp, { Settings.aodStyle = it }) { StandbyTile(t, it) }
    Caption("Show")
    Group {
        SwitchRow("Clock", Settings.aodClock) { Settings.aodClock = it }
        SwitchRow("Match system brightness", Settings.aodSystemBrightness, last = true) { Settings.aodSystemBrightness = it }
    }
    Note("Off: dims to 8 % and greys. Lyrics in Standby: Lyrics › Where lyrics show.")
    Caption("While Now Playing is open")
    Group { Segments(null, AlwaysOn.Screens, Settings.npScreen, last = true) { Settings.npScreen = it } }
    Note("Double-tap left, middle or right for previous, play or next. Triple-tap to leave. Or tap Standby beside Cover on the artwork.")
}

/** Settings › Lyrics: a preview, the look, reading, where lyrics show, and the source order. */
@Composable
fun LyricsSettingsBody() {
    var open by remember { mutableStateOf<String?>(null) }
    LyricsPreview()

    Caption("Look")
    Group {
        Segments("Size", listOf("24" to "Small", "30" to "Medium", "36" to "Large"), Settings.lyricsSize.toString()) { Settings.lyricsSize = it.toInt() }
        Segments("Alignment", listOf("start" to "Left", "center" to "Centre", "end" to "Right"), Settings.lyricsAlign) { Settings.lyricsAlign = it }
        Segments("Animation", LyricAnims, lyricAnim(), last = true) { Settings.lyricsAnim = it }
        // the chosen animation, live, on one line
        LyricAnimSample(lyricAnim(), Type.button, Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 14.dp).wrapContentWidth(lyricsAlignment()))
    }
    SungColourPicker()
    Note("Each colour is brightened or deepened until it reads clearly on what's behind it.")

    Caption("Reading")
    Group {
        SwitchRow("Light up word by word", Settings.lyricsWords) { Settings.lyricsWords = it }
        SwitchRow("Romanize", Settings.lyricsRoman) { Settings.lyricsRoman = it }
        // languages the user reads: never romanized
        val keep = Settings.romanKeep.split(',').filter { it.isNotBlank() }.toSet()
        Dropdown(
            "Never romanize", RomanScripts, "", open == "keep", last = true, onToggle = { open = if (open == "keep") null else "keep" },
            isOn = { it in keep },
            summary = if (keep.isEmpty()) "None" else RomanScripts.filter { it.first in keep }.joinToString { it.second.substringBefore(" (").substringBefore(",") },
        ) { k -> Settings.romanKeep = (if (k in keep) keep - k else keep + k).joinToString(",") }
    }
    Note("Word by word also prefers word-timed versions when picking a source. Romanize adds Latin letters on every screen; the player's Romanize pill flips the same switch.")

    Caption("Where lyrics show")
    Group {
        Segments("Under the title", Lines, Settings.inlineLyrics.toString()) { Settings.inlineLyrics = it.toInt() }
        Segments("On the Canvas", Lines, Settings.immersiveLyrics.toString()) { Settings.immersiveLyrics = it.toInt() }
        SwitchRow("In Standby", Settings.aodLyrics, last = true) { Settings.aodLyrics = it }
    }

    // which source's lyrics load first: automatic (the best match for title, artist and length) or the user's order
    Caption("Sources")
    Group {
        val order = Settings.lyricsOrder.split(',').filter { it.isNotBlank() }
        val auto = order.isEmpty()
        fun save(list: List<String>) { Settings.lyricsOrder = list.joinToString(","); com.wetune.Lyrics.clearCache() }
        SwitchRow("Automatic order", auto, last = auto) { on -> if (on) save(emptyList()) else save(com.wetune.Lyrics.Sources) }
        if (!auto) {
            // every source, in the chosen order (sources added later join at the end)
            val list = order.filter { it in com.wetune.Lyrics.Sources } + com.wetune.Lyrics.Sources.filter { it !in order }
            list.forEachIndexed { i, s ->
                GroupRow("${i + 1}. $s", chevron = false, last = i == list.lastIndex, trailing = {
                    Row {
                        OrderButton(Icons.Up, "Move $s up", i > 0) { save(list.toMutableList().apply { add(i - 1, removeAt(i)) }) }
                        OrderButton(Icons.Down, "Move $s down", i < list.lastIndex) { save(list.toMutableList().apply { add(i + 1, removeAt(i)) }) }
                    }
                })
            }
        }
    }
    Note(if (Settings.lyricsOrder.isBlank()) "Automatic loads the version that best matches the song's title, artist and length, word by word and timed lyrics first."
        else "The first source with lyrics that match the song is used; you can still pick another in the lyrics view.")
}

/** One made-up sung line in the lyrics' look as set (size, alignment, sung line, romanized), over the cover's tones. */
@Composable
private fun LyricsPreview() {
    val a = pictureArt()
    val line = "हम चलते रहे"
    val bg = androidx.compose.ui.graphics.lerp(a[2], Color.Black, 0.55f)
    val brush = sungBrushOf(Settings.lyricsSung, a, bg, true)
    val style = Type.title.copy(fontSize = (Settings.lyricsSize * 0.75f).sp, lineHeight = 1.2.em, textAlign = lyricsTextAlign())
    Column(
        Modifier.padding(horizontal = 16.dp).padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(Brush.verticalGradient(listOf(androidx.compose.ui.graphics.lerp(a[1], Color.Black, 0.5f), bg))).padding(horizontal = 20.dp, vertical = 22.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = lyricsAlignment(),
    ) {
        Column(horizontalAlignment = lyricsAlignment()) {
            if (brush != null) androidx.compose.foundation.text.BasicText(line, style = style.copy(brush = brush))
            else Txt(line, style, color = Color.White, lines = 2)
            if (Settings.lyricsRoman) romanize(line)?.let { Txt(it, Type.sub, color = Color.White.copy(alpha = 0.62f)) }
        }
    }
}

/** A titled row of choices as wrapping chips (never truncated); the picked one solid. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun Segments(title: String?, options: List<Pair<String, String>>, value: String, last: Boolean = false, note: String? = null, onPick: (String) -> Unit) {
    val c = WT.c
    Column(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (title != null) Column {
                Txt(title, Type.body)
                if (note != null) Txt(note, Type.sub, color = c.onSecondary, lines = 2)
            }
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                options.forEach { (k, label) ->
                    val on = k == value
                    val bg by androidx.compose.animation.animateColorAsState(if (on) c.on else c.on.copy(alpha = 0.08f), Motion.small(), label = "chip")
                    val ink by androidx.compose.animation.animateColorAsState(if (on) c.bg else c.on, Motion.small(), label = "chipInk")
                    Box(
                        Modifier.height(36.dp).clip(CircleShape).drawBehind { drawRect(bg) }
                            .semantics { selected = on }.press(label + if (on) ", chosen" else "", shape = CircleShape) { onPick(k) }.padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) { Txt(label, Type.sub.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium), color = ink) }
                }
            }
        }
        if (!last) Box(Modifier.padding(start = 16.dp).fillMaxWidth().height(0.5.dp).background(c.separator))
    }
}

/** A row that folds its [content] open and shut beneath it (the chevron turns). */
@Composable
private fun Fold(title: String, open: Boolean, onToggle: () -> Unit, last: Boolean = true, content: @Composable () -> Unit) {
    val c = WT.c
    val turn by animateFloatAsState(if (open) 1f else 0f, Motion.small(), label = "fold")
    GroupRow(
        title, chevron = false, last = last && !open, onClick = onToggle,
        trailing = { Box(Modifier.padding(start = 8.dp).graphicsLayer { rotationZ = 90f * turn }) { Icon(Icons.Chevron, c.onTertiary, 14.dp) } },
    )
    AnimatedVisibility(open, enter = expandVertically(Motion.push()) + fadeIn(Motion.small()), exit = shrinkVertically(Motion.fold()) + fadeOut(Motion.small())) {
        Column(Modifier.fillMaxWidth()) { content() }
    }
}

@Composable
internal fun Note(text: String) = Txt(text, Type.sub, Modifier.padding(start = 32.dp, end = 32.dp, top = 8.dp), color = WT.c.onSecondary, lines = 3)

@Composable
internal fun SwitchRow(title: String, on: Boolean, last: Boolean = false, note: String? = null, set: (Boolean) -> Unit) {
    if (note == null) return GroupRow(title, chevron = false, last = last, trailing = { Toggle(on, title) { set(it) } })
    // with a note: the title over its one-line note, the switch beside both
    val c = WT.c
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Txt(title, Type.body)
                Txt(note, Type.sub, color = c.onSecondary, lines = 2)
            }
            Toggle(on, title) { set(it) }
        }
        if (!last) Box(Modifier.padding(start = 16.dp).fillMaxWidth().height(0.5.dp).background(c.separator))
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
            trailing = { Box(Modifier.padding(start = 8.dp).graphicsLayer { rotationZ = 90f + 180f * turn }) { Icon(Icons.Chevron, c.onTertiary, 14.dp) } },
            onClick = onToggle,
        )
        AnimatedVisibility(open, enter = expandVertically(Motion.push()) + fadeIn(Motion.small()), exit = shrinkVertically(Motion.fold()) + fadeOut(Motion.small())) {
            Column(Modifier.fillMaxWidth().background(c.on.copy(alpha = 0.04f))) {
                options.forEachIndexed { i, (v, label) ->
                    GroupRow(
                        label, modifier = Modifier.padding(start = 12.dp), chevron = false, last = last && i == options.lastIndex,
                        value = if (v == default) "Default" else null,
                        trailing = { Box(Modifier.padding(start = 10.dp).width(18.dp)) { if (isOn?.invoke(v) ?: (v == value)) Icon(Icons.Check, c.on, 18.dp) } },
                    ) { onSelect(v) }
                }
            }
        }
    }
}

/** A slider with its value; [mark] (or the default of [key]) is shown as a notch on the track. */
@Composable
private fun SliderRow(title: String, value: Int, range: IntRange, label: (Int) -> String, last: Boolean = false, key: String? = null, mark: Int? = null, onReset: (() -> Unit)? = null, note: String? = null, onChange: (Int) -> Unit) {
    val c = WT.c
    val notch = mark ?: key?.let { Settings.defaultOf(it) as? Int }
    Column(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt(title, Type.body, Modifier.weight(1f))
                Txt(label(value), Type.body, color = c.onSecondary)
            }
            if (note != null) Txt(note, Type.sub, color = c.onSecondary, lines = 2)
            Slider(value, range, title, notch, onReset, onChange)
        }
        if (!last) Box(Modifier.padding(start = 16.dp).fillMaxWidth().height(0.5.dp).background(c.separator))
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
        Modifier.fillMaxWidth().height(32.dp)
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

/** Settings › Appearance: the theme, frosted surfaces and their depth, the background wash, the library, rotation. */
@Composable
fun AppearanceSettingsBody() {
    val a = pictureArt()
    Caption("Theme")
    DrawnTilePicker(listOf("system" to "Automatic", "light" to "Light", "dark" to "Dark"), Settings.theme, 84.dp, 84.dp, { Settings.theme = it }) { drawThemePic(it) }
    Note("Automatic follows the phone's dark mode.")
    Caption("Surfaces")
    Group {
        SliderRow("Tint", Settings.glassTint, 0..100, { when (it) { 0 -> "Clear"; 100 -> "Solid"; else -> "$it %" } }, key = "glass_tint") { Settings.glassTint = it }
        SliderRow("Blur", Settings.glassBlur, 0..60, { if (it == 0) "None" else "$it dp" }, key = "glass_blur") { Settings.glassBlur = it }
        SliderRow("Grain", Settings.glassNoise, 0..100, { if (it == 0) "None" else "$it %" }, key = "glass_noise") { Settings.glassNoise = it }
        SliderRow("Depth", Settings.npCardShadowStrength, 0..100, { if (it == 0) "Off" else "$it %" }, last = true, key = "np2_card_shadow_strength") { Settings.npCardShadowStrength = it }
    }
    Note("The navbar, mini player, menus, sheets and buttons. Depth is the soft shadow under the mini player and the Now Playing card.")
    Caption("Background wash")
    Group {
        SliderRow("Colour", Settings.bgColor, 0..100, { if (it == 0) "None" else "$it %" }, key = "bg_color") { Settings.bgColor = it }
        SliderRow("Softness", Settings.bgBlur, 0..100, { "$it %" }, key = "bg_blur") { Settings.bgBlur = it }
        SliderRow("Grain", Settings.bgNoise, 0..100, { if (it == 0) "None" else "$it %" }, last = true, key = "bg_noise") { Settings.bgNoise = it }
    }
    Note("The soft colour wash at the top of every page: how strong, how widely it spreads, and its grain.")
    Caption("Library")
    DrawnTilePicker(listOf("list" to "List", "grid" to "Grid", "grid3" to "Compact grid"), Settings.libraryLayout, 84.dp, 84.dp, { Settings.libraryLayout = it }) { drawLibraryPic(it, a) }
    Caption("Screen")
    Group { SwitchRow("Rotate with the phone", Settings.autoRotate, last = true) { Settings.autoRotate = it } }
    Note("With rotation off, WeTune stays upright.")
}

/**
 * The card's tint as a row of colour circles: None (no card), Frosted (the navbar's glass), Black, White, and the
 * playing cover's Accent, Dominant and Neutral tones (shown in their real colours). The chosen one has a ring.
 */
@Composable
private fun TintPicker() {
    val c = WT.c
    val tones = coverTones(coverColors(com.wetune.Playback.current?.art))
    val grey = Color(0xFF8E8E93)
    val options = listOf(
        Triple("none", "None", Color.Transparent),
        Triple("auto", "Frosted", null as Color?),
        Triple("black", "Black", Color.Black), Triple("white", "White", Color.White),
        Triple("accent", "Accent", tones?.first ?: grey), Triple("dominant", "Dominant", tones?.second ?: grey), Triple("neutral", "Neutral", tones?.third ?: grey),
    )
    val chosen = cardTintKey()
    val noise = remember { androidx.compose.ui.graphics.ShaderBrush(androidx.compose.ui.graphics.ImageShader(com.wetune.ui.grain, androidx.compose.ui.graphics.TileMode.Repeated, androidx.compose.ui.graphics.TileMode.Repeated)) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        options.forEach { (key, label, color) ->
            val on = key == chosen
            Column(
                Modifier.width(48.dp).semantics { selected = on }.press("$label card" + if (on) ", chosen" else "", shape = CircleShape) { Settings.npCardTint = key },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.size(44.dp).border(2.dp, if (on) c.on else Color.Transparent, CircleShape).padding(4.dp).clip(CircleShape)
                        .drawBehind {
                            when {
                                color == null -> { // frosted: the frost colour with its grain
                                    drawRect(Brush.linearGradient(listOf(c.frost.copy(alpha = 0.9f), c.on.copy(alpha = 0.25f))))
                                    drawRect(noise, alpha = 0.7f)
                                }
                                key == "none" -> { // no card: a struck-through empty circle
                                    drawRect(c.on.copy(alpha = 0.06f))
                                    drawLine(c.onSecondary, Offset(size.width * 0.2f, size.height * 0.8f), Offset(size.width * 0.8f, size.height * 0.2f), 1.5.dp.toPx())
                                }
                                else -> drawRect(color)
                            }
                        }
                        .border(0.5.dp, c.separator, CircleShape),
                )
                Spacer(Modifier.height(4.dp))
                Txt(label, Type.caption, color = if (on) c.on else c.onSecondary)
            }
        }
    }
}

/** A small up / down arrow for reordering a list row; dimmed and inert at the ends. */
@Composable
private fun OrderButton(ic: com.wetune.ui.Ic, label: String, enabled: Boolean, onClick: () -> Unit) {
    val c = WT.c
    Box(
        Modifier.size(40.dp).graphicsLayer { alpha = if (enabled) 1f else 0.3f }
            .then(if (enabled) Modifier.press(label, onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) { Icon(ic, c.on, 16.dp) }
}
