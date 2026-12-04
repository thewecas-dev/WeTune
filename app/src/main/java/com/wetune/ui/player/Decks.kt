package com.wetune.ui.player

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.media3.common.Player
import com.wetune.Library
import com.wetune.Playback
import com.wetune.Settings
import com.wetune.ui.Feel
import com.wetune.ui.Ic
import com.wetune.ui.Icon
import com.wetune.ui.Icons
import com.wetune.ui.LocalColors
import com.wetune.ui.PlayPauseIcon
import com.wetune.ui.Txt
import com.wetune.ui.WT
import com.wetune.ui.liftToContrast
import com.wetune.ui.likePop
import com.wetune.ui.press
import com.wetune.ui.type
import kotlin.math.roundToInt

/**
 * Now Playing's control layouts (Settings › Now Playing › Controls). "default" is the classic SeekBar · Transport ·
 * action row. Every other one hands the layer the same three parts ([DeckSeek] · [DeckTransport] · [DeckExtras]), so
 * the one mechanism collapses them all as Lyrics / Queue opens ([b] 0 → 1, the layer's "beside"): the extras fade, the
 * core row (the one with play) comes down into the bottom row and makes room for the Lyrics / Queue
 * [PanelButton]s at its sides.
 */
val ControlLayouts = listOf(
    "default" to "Classic", "tiles" to "Tiles", "capsule" to "Capsule", "card" to "Black card", "pale" to "Pale",
)

/** The control layout in use (an unknown saved key falls back to the classic one). */
val controlLayout: String get() = Settings.npControls.takeIf { k -> ControlLayouts.any { it.first == k } } ?: "default"

/**
 * A deck's gaps (seek → transport, → extras) and its core row (the one with play): [restH] tall at rest, [compactH] once
 * it is the compact bar. Card's keeps its width (its shuffle / repeat make way, as the classic's do); the others narrow by
 * [SIDE] at each side.
 */
internal class DeckSpec(val gapT: Dp, val gapA: Dp, val restH: Dp, val compactH: Dp)

/** Room at each side of the compact row for a Lyrics / Queue button and a gap. */
private val SIDE get() = sideButtonSize.first + 8.dp

internal fun deckSpec(layout: String) = when (layout) {
    "tiles" -> DeckSpec(16.dp, 8.dp, 78.dp, 56.dp)
    "capsule" -> DeckSpec(0.dp, 14.dp, 80.dp, 52.dp)
    "pale" -> DeckSpec(0.dp, 16.dp, 76.dp, 76.dp)
    else -> DeckSpec(20.dp, 14.dp, 72.dp, 72.dp) // card
}

/** The whole deck at rest (the Settings previews). */
@Composable
fun ControlDeck(layout: String) {
    val s = deckSpec(layout)
    Column(Modifier.fillMaxWidth()) {
        DeckSeek(layout) { 0f }
        Spacer(Modifier.height(s.gapT)); DeckTransport(layout) { 0f }
        Spacer(Modifier.height(s.gapA)); DeckExtras(layout)
    }
}

/** The layer's node 5. Capsule and Pale: their seek row holds play, so it is the core row. Each emits one node. */
@Composable
internal fun DeckSeek(layout: String, b: () -> Float) = when (layout) {
    "tiles" -> SeekSlot()
    "capsule" -> CapsuleRow(b)
    "pale" -> PaleRow(b)
    else -> SeekBar(badge = true)
}

/** The layer's node 6: prev · play · next (empty for the layouts whose play rides in the seek row). */
@Composable
internal fun DeckTransport(layout: String, b: () -> Float) = when (layout) {
    "tiles" -> TileTransport(b)
    "card" -> CardTransport(b)
    else -> Box(Modifier)
}

/** The layer's node 7: what fades away as Lyrics / Queue opens (mode tiles, pills, the quiet row). */
@Composable
internal fun DeckExtras(layout: String) = when (layout) {
    "tiles" -> TileModes()
    "capsule" -> CapsuleQuietRow()
    "pale" -> PalePills()
    else -> CardModes()
}

/**
 * The core row on its way into the compact bar ([b] 0 → 1, read in the layout phase: no recomposition): narrowed by
 * [inset] at each side and centred, its height eased [h0] → [h1] when given (its parts fill the height).
 */
private fun Modifier.compact(b: () -> Float, inset: Dp, h0: Dp? = null, h1: Dp? = null) = layout { m, cs ->
    val k = b()
    val w = (cs.maxWidth - 2 * inset.toPx() * k).roundToInt().coerceAtLeast(0)
    val h = if (h0 != null && h1 != null) lerp(h0.toPx(), h1.toPx(), k).roundToInt() else null
    val p = m.measure(if (h != null) Constraints.fixed(w, h) else cs.copy(minWidth = w, maxWidth = w))
    layout(cs.maxWidth, p.height) { p.place((cs.maxWidth - w) / 2, 0) }
}

/** A part joining or leaving the compact row: its share of the row's width, its scale and its alpha are all [k] (0 = gone). */
private fun Modifier.pop(k: () -> Float) = layout { m, cs ->
    val p = m.measure(cs.copy(minWidth = 0))
    val v = k().coerceIn(0f, 1f)
    layout((p.width * v).roundToInt(), p.height) {
        if (v > 0.01f) p.placeWithLayer(((p.width * v - p.width) / 2f).roundToInt(), 0) { scaleX = v; scaleY = v; alpha = v }
    }
}

/** The classic's timing: what leaves is gone by 0.4 of [b], what arrives comes in over its second half. */
private fun leaving(b: Float) = 1f - (b / 0.4f).coerceIn(0f, 1f)
private fun joining(b: Float) = ((b - 0.5f) / 0.5f).coerceIn(0f, 1f)

/** A cover tone deep enough to carry white (or, on a light card, dark) time text: the capsules' fill. */
@Composable
internal fun coverFill(): Color {
    val tone = coverTones(coverColors(Playback.current?.art))?.first ?: return WT.c.on.copy(alpha = 0.3f)
    val fill = com.wetune.ui.reshade(tone, { it.coerceIn(0.3f, 0.7f) }, { it.coerceIn(0.45f, 0.7f) })
    // the time text (the ink) reads on it at 4.5:1
    val ink = WT.c.on
    return liftToContrast(fill, ink, if (ink.luminance() > 0.5f) Color.Black else Color.White)
}

private fun upNext(): String? = Playback.queue.getOrNull(Playback.index + 1)?.title

private fun repeatLabel() = when (Playback.repeat) { Player.REPEAT_MODE_ONE -> "Repeat one"; Player.REPEAT_MODE_ALL -> "Repeat all"; else -> "Repeat" }

/** A soft-square tile: [bg] fill, the shared press. [h] unspecified: as tall as the row lets it (the modifier fills it). */
@Composable
private fun Tile(label: String, h: Dp, r: Dp, bg: Color, modifier: Modifier = Modifier, feel: Feel = Feel.Scale, onClick: () -> Unit, content: @Composable BoxScope.() -> Unit) =
    Box(modifier.then(if (h.isSpecified) Modifier.height(h) else Modifier).press(label, feel = feel, shape = RoundedCornerShape(r), onClick = onClick).clip(RoundedCornerShape(r)).drawBehind { drawRect(bg) }, contentAlignment = Alignment.Center, content = content)

/** A toggle tile or pill: cover-hue chip and ink when [on] (or [onBg] / [onInk] when given), eased over 220 ms. */
@Composable
private fun ModeTile(
    ic: Ic, label: String, on: Boolean, modifier: Modifier, h: Dp, r: Dp, text: String? = null, textSp: Int = 14,
    offBg: Color = WT.c.on.copy(alpha = 0.06f), offInk: Color = WT.c.on,
    onBg: Color = accent().copy(alpha = 0.17f), onInk: Color = accent(), onClick: () -> Unit,
) {
    val bg by animateColorAsState(if (on) onBg else offBg, tween(220), label = "tile")
    val ink by animateColorAsState(if (on) onInk else offInk, tween(220), label = "tileInk")
    Row(
        modifier.height(h).press(label, feel = Feel.Toggle, shape = RoundedCornerShape(r), onClick = onClick).semantics { stateDescription = if (on) "On" else "Off" }
            .clip(RoundedCornerShape(r)).drawBehind { drawRect(bg) },
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(ic, ink, if (text != null) (textSp + 4).dp else 21.dp)
        if (text != null) Txt(text, type(textSp.sp, 600), color = ink)
    }
}

@Composable
private fun RowScope.Skip(next: Boolean, h: Dp, r: Dp, bg: Color, width: Dp? = null, glyph: Dp = 24.dp) =
    Tile(
        if (next) "Next" else "Previous", h, r, bg,
        (if (width != null) Modifier.width(width) else Modifier.weight(1f)).then(if (h.isSpecified) Modifier else Modifier.fillMaxHeight()),
        onClick = { if (next) Playback.next() else Playback.prev() },
    ) {
        Icon(if (next) Icons.Next else Icons.Prev, WT.c.on, glyph)
    }

@Composable
private fun PlayTile(h: Dp, r: Dp, bg: Color, ink: Color, modifier: Modifier) {
    val playing = Playback.playing
    Tile(if (playing) "Pause" else "Play", h, r, bg, modifier, Feel.Toggle, onClick = { Playback.toggle() }) {
        PlayPauseIcon(playing, ink, 26.dp)
    }
}

private val lyricsOn get() = NowPlaying.panel == NowPlaying.Panel.Lyrics
private val queueOn get() = NowPlaying.panel == NowPlaying.Panel.Queue

/**
 * 1 · Tile deck: the seek slot (one fixed 68 dp, whatever its look), three transport tiles, Lyrics · Shuffle · Audio ·
 * Repeat · Queue. Compact: the seek stays full width, the tiles come down slimmer (78 → 56 dp) between Lyrics and Queue.
 */
@Composable
private fun TileTransport(b: () -> Float) {
    val c = WT.c
    val tile = c.on.copy(alpha = 0.075f)
    Row(Modifier.fillMaxWidth().compact(b, SIDE, deckSpec("tiles").restH, deckSpec("tiles").compactH), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Skip(false, Dp.Unspecified, 24.dp, tile)
        PlayTile(Dp.Unspecified, 24.dp, tile, c.on, Modifier.weight(1f).fillMaxHeight())
        Skip(true, Dp.Unspecified, 24.dp, tile)
    }
}

@Composable
private fun TileModes() {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val w = Modifier.weight(1f)
        ModeTile(Icons.Lyrics, "Lyrics", lyricsOn, w, 60.dp, 20.dp) { NowPlaying.tapLyrics() }
        ModeTile(Icons.Shuffle, "Shuffle", Playback.shuffle, w, 60.dp, 20.dp) { Playback.toggleShuffle() }
        ModeTile(Icons.Audio, "Audio: volume, output and quality", NowPlaying.panel == NowPlaying.Panel.Audio, w, 60.dp, 20.dp) { NowPlaying.tapAudio() }
        ModeTile(if (Playback.repeat == Player.REPEAT_MODE_ONE) Icons.RepeatOne else Icons.Repeat, repeatLabel(), Playback.repeat != Player.REPEAT_MODE_OFF, w, 60.dp, 20.dp) { Playback.cycleRepeat() }
        ModeTile(Icons.Queue, "Queue", queueOn, w, 60.dp, 20.dp) { NowPlaying.tapQueue() }
    }
}

/**
 * The tile deck's seek: Settings › Now Playing › Seek bar (Wavy, Capsule with the time inside, Line, Bars, …) in one
 * fixed 68 dp slot, crossfading on a change, so the tiles below never move. The whole slot takes the drag.
 */
@Composable
private fun SeekSlot() {
    val c = WT.c
    val s = rememberSeek()
    val style = seekStyle()
    Box(Modifier.fillMaxWidth().height(68.dp).then(s.input)) {
        Crossfade(style, animationSpec = tween(250), label = "seekStyle") { st ->
            if (st == "capsule") TimeCapsule(s, badge = true, Modifier.padding(top = 2.dp).fillMaxWidth().height(64.dp))
            else Column(Modifier.fillMaxWidth()) {
                Box(Modifier.fillMaxWidth().height(30.dp), contentAlignment = Alignment.Center) {
                    BestMark(s)
                    CompositionLocalProvider(LocalColors provides seekColors(c)) { SeekLine(st, s) }
                }
                SeekTimes(s, badge = true, modifier = Modifier.padding(top = 4.dp))
            }
        }
        SeekBubble(s)
    }
}

/** A round frosted button (Like, skips) for the capsule layouts; [modifier] sizes it (a pill when wider than tall). */
@Composable
private fun Circle(label: String, bg: Color, modifier: Modifier, onClick: () -> Unit, content: @Composable BoxScope.() -> Unit) =
    Box(modifier.press(label, shape = CircleShape, onClick = onClick).clip(CircleShape).drawBehind { drawRect(bg) }, contentAlignment = Alignment.Center, content = content)

/** Square to the row's height: the capsule row's circles, which slim with it. */
private val round = Modifier.fillMaxHeight().aspectRatio(1f, matchHeightConstraintsFirst = true)

/**
 * 2 · Progress capsule (the board's "Birds of a Feather"): an 80 dp capsule is the seek bar (cover-colour fill, only the
 * time inside), play and like as equal circles either side; a quiet row of Previous · Lyrics · Queue · Next. Shuffle and
 * repeat are in the Queue's tray. Compact: the quiet row fades, the capsule row comes down slim (52 dp), like pops out
 * and previous / next pop in beside it: Lyrics · prev · play · capsule · next · Queue.
 */
@Composable
private fun CapsuleRow(b: () -> Float) {
    val c = WT.c
    val t = Playback.current
    val soft = c.on.copy(alpha = 0.05f)
    val s = rememberSeek()
    val playing = Playback.playing
    val join = { joining(b()) }
    Row(Modifier.fillMaxWidth().compact(b, SIDE, deckSpec("capsule").restH, deckSpec("capsule").compactH), verticalAlignment = Alignment.CenterVertically) {
        Circle("Previous", soft, Modifier.pop(join).padding(end = 10.dp).then(round), onClick = { Playback.prev() }) { Icon(Icons.Prev, c.on, 20.dp) }
        Circle(if (playing) "Pause" else "Play", soft, round, onClick = { Playback.toggle() }) { PlayPauseIcon(playing, c.on, 24.dp) }
        Box(Modifier.weight(1f).padding(start = 10.dp).fillMaxHeight().then(s.input)) {
            ProgressCapsule(s, soft, coverFill(), Modifier.fillMaxSize()) {
                Txt(
                    "${fmt(s.shownMs)} / ${fmt(Playback.knownDuration)}", type(21.sp, 600).copy(fontFeatureSettings = "tnum"),
                    Modifier.graphicsLayer { val k = 1f - 0.2f * b(); scaleX = k; scaleY = k },
                )
            }
            SeekBubble(s, light = true)
        }
        if (t != null) {
            val liked = Library.isLiked(t)
            Circle(
                if (liked) "Liked. Remove from liked songs" else "Like", soft,
                Modifier.pop { leaving(b()) }.padding(start = 10.dp).then(round).likePop(liked, c.liked, 80.dp, t.id), onClick = { Library.toggleLike(t) },
            ) {
                Icon(if (liked) Icons.Heart else Icons.HeartOutline, if (liked) c.liked else c.on, 28.dp)
            }
        }
        Circle("Next", soft, Modifier.pop(join).padding(start = 10.dp).then(round), onClick = { Playback.next() }) { Icon(Icons.Next, c.on, 20.dp) }
    }
}

@Composable
private fun CapsuleQuietRow() {
    val c = WT.c
    val soft = c.on.copy(alpha = 0.05f)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Skip(false, 56.dp, 28.dp, soft, width = 80.dp, glyph = 22.dp)
        ModeTile(Icons.Lyrics, "Lyrics", lyricsOn, Modifier.weight(1f), 56.dp, 28.dp, "Lyrics", 15, offBg = soft, offInk = c.on, onBg = accent().copy(alpha = 0.2f)) { NowPlaying.tapLyrics() }
        ModeTile(Icons.Queue, "Queue", queueOn, Modifier.weight(1f), 56.dp, 28.dp, "Queue", 15, offBg = soft, offInk = c.on, onBg = accent().copy(alpha = 0.2f)) { NowPlaying.tapQueue() }
        Skip(true, 56.dp, 28.dp, soft, width = 80.dp, glyph = 22.dp)
    }
}

/**
 * Shuffle / repeat beside the tiles: the icon in the cover hue when on and a small dot under it (no colour-only state, no
 * shift). As Lyrics / Queue opens ([sides]) it fades as the classic's shuffle / repeat do, and stops taking taps.
 */
@Composable
private fun DotToggle(ic: Ic, label: String, on: Boolean, sides: () -> Float, onClick: () -> Unit) {
    val c = WT.c
    val hue = accent()
    val ink by animateColorAsState(if (on) hue else c.onTertiary, tween(220), label = "dotInk")
    val dot by animateFloatAsState(if (on) 1f else 0f, tween(200), label = "dot")
    val gone by remember { derivedStateOf { sides() >= 0.4f } }
    if (gone) { Spacer(Modifier.size(44.dp, 72.dp)); return }
    Box(
        Modifier.size(44.dp, 72.dp).graphicsLayer { alpha = leaving(sides()) }.press(label, feel = Feel.Toggle, onClick = onClick).semantics { stateDescription = if (on) "On" else "Off" }
            .drawBehind { if (dot > 0f) drawCircle(hue.copy(alpha = dot), 2.dp.toPx(), Offset(size.width / 2f, size.height - 14.dp.toPx())) },
        contentAlignment = Alignment.Center,
    ) { Icon(ic, ink, 21.dp) }
}

/**
 * 4 · Black card tiles (today's default, polished): the seek bar as set, shuffle · 72 dp prev / play / next tiles ·
 * repeat (dots when on), then Lyrics · Audio · Queue. The card itself is the layer's: solid black on the Black tint
 * ([solidBlackCard]), otherwise the card tint as set; the tiles are ink-relative, so they read on either. Compact: the
 * classic's own move: shuffle / repeat fade and Lyrics / Queue take their places, the row unchanged.
 */
@Composable
private fun CardTransport(b: () -> Float) {
    val c = WT.c
    val tile = c.on.copy(alpha = 0.08f)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        DotToggle(Icons.Shuffle, "Shuffle", Playback.shuffle, b) { Playback.toggleShuffle() }
        Skip(false, 72.dp, 22.dp, tile)
        // the glyph: dark on a bright accent (the black card), white on a deep one (a light tint deepens the accent)
        val play = accent()
        PlayTile(72.dp, 24.dp, play, if (play.luminance() > 0.3f) Color(0xFF1C1B18) else Color.White, Modifier.weight(1.45f))
        Skip(true, 72.dp, 22.dp, tile)
        DotToggle(if (Playback.repeat == Player.REPEAT_MODE_ONE) Icons.RepeatOne else Icons.Repeat, repeatLabel(), Playback.repeat != Player.REPEAT_MODE_OFF, b) { Playback.cycleRepeat() }
    }
}

@Composable
private fun CardModes() {
    val c = WT.c
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val w = Modifier.weight(1f); val soft = c.on.copy(alpha = 0.05f); val ink = c.onSecondary
        ModeTile(Icons.Lyrics, "Lyrics", lyricsOn, w, 50.dp, 16.dp, "Lyrics", offBg = soft, offInk = ink) { NowPlaying.tapLyrics() }
        ModeTile(Icons.Audio, "Audio: volume, output and quality", NowPlaying.panel == NowPlaying.Panel.Audio, w, 50.dp, 16.dp, "Audio", offBg = soft, offInk = ink) { NowPlaying.tapAudio() }
        ModeTile(Icons.Queue, "Queue", queueOn, w, 50.dp, 16.dp, "Queue", offBg = soft, offInk = ink) { NowPlaying.tapQueue() }
    }
}

/** The Pale layout's colours: ink as the layer sets it, the solid play's glyph, the frost. */
private class Pale(val ink: Color, val onSolid: Color, val frost: Color)

@Composable
private fun pale(): Pale {
    val dark = WT.c.on.luminance() > 0.5f // white ink: the surface under it (cover or card) is dark
    return Pale(WT.c.on, if (dark) Color(0xFF111111) else Color.White, Color.White.copy(alpha = if (dark) 0.1f else 0.42f))
}

/**
 * 5 · Pale capsule: play rides inside the capsule's left end, skips outside; Lyrics · Shuffle · Repeat · Queue pills.
 * Ink as the layer sets it from what the controls read on ([behindControls]), the fill lifted until the time reads on it
 * ([coverFill]). Dark surface: white ink, frost down to 10 %. Compact: the pills fade, the capsule row (play still in
 * its capsule) comes down, the capsule narrowing to make room for Lyrics and Queue.
 */
@Composable
private fun PaleRow(b: () -> Float) {
    val p = pale()
    val fill = coverFill()
    val leadPx = with(LocalDensity.current) { 76.dp.toPx() }
    // the fill starts behind the play button: the pointer maps onto the part right of it
    val s = rememberSeek(map = { x, w -> (x - leadPx) / (w - leadPx).coerceAtLeast(1f) })
    val playing = Playback.playing
    Row(Modifier.fillMaxWidth().compact(b, SIDE), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Circle("Previous", p.frost, Modifier.size(56.dp), onClick = { Playback.prev() }) { Icon(Icons.Prev, p.ink, 20.dp) }
        Box(Modifier.weight(1f).height(76.dp)) {
            Box(Modifier.fillMaxSize().then(s.input)) {
                ProgressCapsule(s, p.frost, fill, Modifier.fillMaxSize(), lead = 76.dp) {
                    Column(Modifier.fillMaxWidth().padding(start = 84.dp, end = 16.dp)) {
                        Txt("${fmt(s.shownMs)} / ${fmt(Playback.knownDuration)}", type(19.sp, 600).copy(fontFeatureSettings = "tnum"), color = p.ink)
                        upNext()?.let { Txt("Up next · $it", type(13.sp, 400), Modifier.padding(top = 1.dp), color = WT.c.onSecondary) }
                    }
                }
                SeekBubble(s)
            }
            Box(
                Modifier.offset(6.dp, 6.dp).size(64.dp).press(if (playing) "Pause" else "Play", feel = Feel.Toggle, shape = CircleShape) { Playback.toggle() }
                    .clip(CircleShape).drawBehind { drawRect(p.ink) },
                contentAlignment = Alignment.Center,
            ) { PlayPauseIcon(playing, p.onSolid, 22.dp) }
        }
        Circle("Next", p.frost, Modifier.size(56.dp), onClick = { Playback.next() }) { Icon(Icons.Next, p.ink, 20.dp) }
    }
}

@Composable
private fun PalePills() {
    val p = pale()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val w = Modifier.weight(1f)
        @Composable fun pill(ic: Ic, label: String, on: Boolean, text: String = label, tap: () -> Unit) =
            ModeTile(ic, label, on, w, 44.dp, 22.dp, text, offBg = p.frost, offInk = p.ink, onBg = p.ink, onInk = p.onSolid, onClick = tap)
        pill(Icons.Lyrics, "Lyrics", lyricsOn) { NowPlaying.tapLyrics() }
        pill(Icons.Shuffle, "Shuffle", Playback.shuffle) { Playback.toggleShuffle() }
        pill(if (Playback.repeat == Player.REPEAT_MODE_ONE) Icons.RepeatOne else Icons.Repeat, repeatLabel(), Playback.repeat != Player.REPEAT_MODE_OFF, "Repeat") { Playback.cycleRepeat() }
        pill(Icons.Queue, "Queue", queueOn) { NowPlaying.tapQueue() }
    }
}
