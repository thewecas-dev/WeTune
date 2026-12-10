package com.wetune.ui.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.wetune.Settings
import com.wetune.ui.Group
import com.wetune.ui.Motion
import com.wetune.ui.Space
import com.wetune.ui.Txt
import com.wetune.ui.Type
import com.wetune.ui.WT


/**
 * Customize's three surfaces, each with its option groups (one tab each) and the settings it owns (what Reset puts
 * back). Now Playing is one Look (a tested set of cover, background, card, controls and seek bar) and a few fine-tunes
 * over it; every other look setting is fixed.
 */
enum class CustomizeSurface(val label: String, internal val groups: List<String>, internal val keys: List<String>) {
    NowPlaying(
        "Now Playing", listOf("Look", "Fine-tune"),
        listOf(
            "np2_look", "np2_background", "np2_cover_style", "np2_record_variant", "np2_cover_aspect", "np2_controls", "np2_seek", "np2_seek_color",
            "np2_title_color", "np2_card_on", "np2_frost_tint", "np2_frost_blur", "np2_inline_lyrics", "np2_playing_from", "np2_video_cover", "np2_immersive_style",
            "canvas_source", "lyrics_align",
        ),
    ),
    Standby("Standby", listOf("Style", "Screen"), listOf("aod_style", "aod_clock", "aod_lyrics", "aod_low_power", "np_screen")),
    Lyrics("Lyrics", listOf("Look", "Reading"), listOf("lyrics_size", "lyrics_sung", "lyrics_anim", "lyrics_words", "lyrics_roman")),
}

/**
 * The options of [group] on [surface], as they sit in the sheet. Their tiles sketch the part each option changes, in the
 * cover's colours (Pictures.kt); only the live preview shows the song and the other settings.
 */
@Composable
internal fun CustomizeGroup(surface: CustomizeSurface, group: String) {
    when (surface) {
        CustomizeSurface.NowPlaying -> if (group == "Look") LookGroup() else FineTuneGroup()
        CustomizeSurface.Standby -> StandbyGroup(group)
        CustomizeSurface.Lyrics -> LyricsGroup(group)
    }
}

/**
 * A section's heading, with [reason] on the right when its options don't apply (they stay in place, dimmed). The
 * reason's room is always there, so it never moves anything.
 */
@Composable
private fun Head(title: String, reason: String? = null) {
    val c = WT.c
    val shown by animateFloatAsState(if (reason != null) 1f else 0f, Motion.small(), label = "reason")
    // the last reason stays while it fades out
    val last = remember { arrayOf("") }
    if (reason != null) last[0] = reason
    Row(Modifier.fillMaxWidth().padding(start = Space.l, end = Space.l, top = Space.xl, bottom = Space.m), verticalAlignment = Alignment.Bottom) {
        Txt(title, Type.button, Modifier.padding(end = Space.m))
        Txt(last[0], Type.sub.copy(textAlign = TextAlign.End), Modifier.weight(1f).graphicsLayer { alpha = shown }, color = c.onSecondary)
    }
}

/** [content] dimmed and inert while [off] (an option that doesn't apply now): never hidden, so nothing jumps. */
@Composable
private fun Dim(off: Boolean, content: @Composable () -> Unit) {
    val a by animateFloatAsState(if (off) 0.4f else 1f, Motion.small(), label = "dim")
    Box(Modifier.graphicsLayer { alpha = a }.semantics { if (off) disabled() }) {
        content()
        // on top: touches stop here (the options under it never see them) and still scroll the sheet around it
        if (off) Box(Modifier.matchParentSize().pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } })
    }
}

/** The five Looks, each a whole phone in the cover's colours; picking one sets its cover, background, card, controls and seek bar. */
@Composable
private fun LookGroup() {
    val p = tileColors()
    val looks = com.wetune.LOOKS
    DrawnTilePicker(looks.map { it.key to it.label }, Settings.npLook, 72.dp, 120.dp, { k -> looks.firstOrNull { it.key == k }?.let(Settings::applyLook) }) { k ->
        drawLookPic(looks.first { it.key == k }, p)
    }
    Note("Each Look sets the cover, background, card, controls and seek bar together. Fine-tune changes one part of it.")
}

/** The few things worth changing on top of a Look. */
@Composable
private fun FineTuneGroup() {
    val p = tileColors()
    val cover = com.wetune.coverCutMigration(Settings.coverStyle)
    val record = cover == "record"
    // the real backgrounds, still, for the song the preview shows
    val t = sampleTrack()
    Head("Background")
    TilePicker(Backdrops, backdrop, 104.dp, 56.dp, { Settings.npBackground = it }) { BackdropTile(t, it) }

    Head("Cover shape", if (record) "Record is round" else null)
    Dim(record) { DrawnTilePicker(Aspects, com.wetune.aspectMigration(Settings.coverAspect), 72.dp, 60.dp, { Settings.coverAspect = it }) { drawAspectPic(it, p) } }
    Head("Record", if (!record) "Only for the Vinyl look" else null)
    Dim(!record) { DrawnTilePicker(RecordVariants, com.wetune.recordVariantMigration(Settings.recordVariant), 72.dp, 60.dp, { Settings.recordVariant = it }) { drawRecordPic(it, p) } }

    val layout = controlLayout
    Head("Controls")
    DrawnTilePicker(ControlLayouts, layout, 120.dp, 52.dp, { Settings.npControls = it }) { drawControlsPic(it, p) }
    // Capsule and Pale draw their own seek capsule
    val line = layout == "default" || layout == "tiles"
    Head("Seek bar", if (!line) "${nameOf(ControlLayouts, layout)} draws its own" else null)
    Dim(!line) {
        DrawnTilePicker(SeekStyles, seekStyle(), 120.dp, 52.dp, { Settings.seekStyle = it }) { drawSeekPic(it, p) }
    }
    Dim(!line) {
        Group { Segments("Seek bar colour", listOf("theme" to "Plain", "cover" to "Cover colour"), Settings.seekColor, last = true) { Settings.seekColor = it } }
    }

    // the card: Vibrant frost or none; its tint and blur (both read by the live card, the switch and the side panel)
    val card = Settings.npCardOn
    val blurs = android.os.Build.VERSION.SDK_INT >= 31
    Head("Card")
    Group {
        SwitchRow("Card behind the controls", card, last = !card, note = "Vibrant frost: the cover, blurred, in its own colour.") { Settings.npCardOn = it }
        if (card) {
            SliderRow("Tint", Settings.npFrostTint, 0..100, { when (it) { 0 -> "Clearest"; 100 -> "Solid"; else -> "$it %" } }, key = "np2_frost_tint", note = "From the clearest that still reads to solid.") { Settings.npFrostTint = it }
            Dim(!blurs) { SliderRow("Blur", Settings.npFrostBlur, 0..80, { if (it == 0) "None" else "$it dp" }, last = true, key = "np2_frost_blur", note = "How much the card blurs the cover behind it.") { Settings.npFrostBlur = it } }
        }
    }
    if (card && !blurs) Note("This phone can't blur live, so the card is solid.")

    Head("Title colour")
    SungColourPicker(Settings.titleColor, "title") { Settings.titleColor = it }
    Head("Lyrics under the title")
    Group { Segments(null, Lines, Settings.inlineLyrics.toString(), last = true) { Settings.inlineLyrics = it.toInt() } }
    Note("Also over the Canvas in immersive view, when the song has timed lyrics.")
    Head("Top of screen")
    Group { SwitchRow("Playing from", Settings.npPlayingFrom, last = true, note = "The album or playlist the song is playing from.") { Settings.npPlayingFrom = it } }

    val video = Settings.npVideoCover
    Head("Animated covers")
    Group { SwitchRow("Animated cover", video, last = true, note = "Spotify Canvas or Apple Music's motion art in place of the cover.") { Settings.npVideoCover = it } }
    Dim(!video) {
        DrawnTilePicker(ImmersiveStyles, com.wetune.immersiveStyleMigration(Settings.npImmersiveStyle), 64.dp, 88.dp, { Settings.npImmersiveStyle = it }) { drawImmersivePic(it, p) }
    }
    Dim(!video) {
        Group { Segments("When a song has both", listOf("spotify" to "Spotify", "apple" to "Apple Music"), Settings.canvasSource, last = true) { Settings.canvasSource = it } }
    }
    Note("Tap a playing Canvas to go immersive. The switch above the controls picks one per song.")
}

@Composable
private fun StandbyGroup(group: String) {
    when (group) {
        "Style" -> {
            val p = tileColors()
            DrawnTilePicker(AlwaysOn.Styles, AlwaysOn.style, 88.dp, 60.dp, { Settings.aodStyle = it }) { drawStandbyPic(it, p) }
            val low = Settings.aodLowPower
            Head("On the screen", if (low) "Low power shows no lyrics" else null)
            Group {
                SwitchRow("Clock", Settings.aodClock) { Settings.aodClock = it }
                Dim(low) { SwitchRow("Lyrics in Standby", Settings.aodLyrics, last = true, note = "The line being sung, as still text.") { Settings.aodLyrics = it } }
            }
        }
        else -> {
            Group {
                Segments("While Now Playing is open", AlwaysOn.Screens, Settings.npScreen) { Settings.npScreen = it }
                SwitchRow("Low power", Settings.aodLowPower, last = true, note = "10 % brightness, nothing moves, no lyrics, the time every 5 s.") { Settings.aodLowPower = it }
            }
            Note("Double-tap left, middle or right for previous, play or next. Triple-tap to leave. Or tap Standby above the controls.")
        }
    }
}

@Composable
private fun LyricsGroup(group: String) {
    when (group) {
        "Look" -> {
            Group { Segments("Size", listOf("24" to "Small", "30" to "Medium", "36" to "Large"), Settings.lyricsSize.toString(), last = true) { Settings.lyricsSize = it.toInt() } }
            Head("Sung line")
            SungColourPicker(Settings.lyricsSung, "sung line") { Settings.lyricsSung = it }
            Note("Each colour is brightened or deepened until it reads clearly on what's behind it.")
            Head("Animation")
            Group { Segments(null, LyricAnims, lyricAnim(), last = true) { Settings.lyricsAnim = it } }
        }
        else -> {
            Group {
                SwitchRow("Light up word by word", Settings.lyricsWords) { Settings.lyricsWords = it }
                SwitchRow("Romanize", Settings.lyricsRoman, last = true) { Settings.lyricsRoman = it }
            }
            Note("Word by word also prefers word-timed versions when picking a source. Romanize adds Latin letters on every screen; languages to leave alone, alignment and sources are in You › More.")
        }
    }
}
