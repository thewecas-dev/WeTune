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
import androidx.compose.ui.graphics.Shape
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
import androidx.compose.ui.util.lerp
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
import com.wetune.ui.Radius
import com.wetune.ui.Rows
import com.wetune.ui.Space
import com.wetune.ui.TextSize
import com.wetune.ui.Type
import com.wetune.ui.WT
import com.wetune.ui.liftToContrast
import com.wetune.ui.likePop
import com.wetune.ui.shrinkToFit
import com.wetune.ui.press
import com.wetune.ui.type
import kotlin.math.roundToInt

/**
 * Now Playing's control layouts (Customize › Controls). "default" is the classic SeekBar · Transport ·
 * action row. Every other one hands the layer the same three parts ([DeckSeek] · [DeckTransport] · [DeckExtras]), so
 * the one mechanism collapses them all as Lyrics / Queue opens ([b] 0 → 1, the layer's "beside"): the extras fade, the
 * core row (the one with play) comes down into the bottom row and makes room for the Lyrics / Queue
 * [PanelButton]s at its sides.
 */
val ControlLayouts = listOf(
    "default" to "Classic", "tiles" to "Tiles", "capsule" to "Capsule", "pale" to "Pale",
)

/** The control layout in use (a retired one, Black card, reads as the classic one). */
val controlLayout: String get() = com.wetune.controlsMigration(Settings.npControls)

/**
 * A deck's gaps (seek → transport, → extras) and its core row (the one with play): [restH] tall at rest, [compactH] once
 * it is the compact bar. They narrow by [SIDE] at each side.
 */
internal class DeckSpec(val gapT: Dp, val gapA: Dp, val restH: Dp, val compactH: Dp)

/** Room at each side of the compact row for a Lyrics / Queue button and a gap. */
private val SIDE get() = sideButtonSize.first + Space.s

internal fun deckSpec(layout: String) = when (layout) {
    "tiles" -> DeckSpec(Space.l, Space.s, 78.dp, 56.dp)
    "capsule" -> DeckSpec(0.dp, Space.m, 80.dp, 52.dp)
    else -> DeckSpec(0.dp, Space.l, 76.dp, 76.dp) // pale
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
    else -> Box(Modifier)
}

/** The layer's node 7: what fades away as Lyrics / Queue opens (mode tiles, pills, the quiet row). */
@Composable
internal fun DeckExtras(layout: String) = when (layout) {
    "tiles" -> TileModes()
    "capsule" -> CapsuleQuietRow()
    "pale" -> PalePills()
    else -> Box(Modifier)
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

/** A soft-square tile: [bg] fill, the shared press. [h] unspecified: as tall as the row lets it (the modifier fills it). */
@Composable
private fun Tile(label: String, h: Dp, shape: Shape, bg: Color, modifier: Modifier = Modifier, feel: Feel = Feel.Scale, onClick: () -> Unit, content: @Composable BoxScope.() -> Unit) =
    Box(modifier.then(if (h.isSpecified) Modifier.height(h) else Modifier).press(label, feel = feel, shape = shape, onClick = onClick).clip(shape).drawBehind { drawRect(bg) }, contentAlignment = Alignment.Center, content = content)

/** A toggle tile or pill: cover-hue chip and ink when [on] (or [onBg] / [onInk] when given), eased over 220 ms. */
@Composable
private fun ModeTile(
    ic: Ic, label: String, on: Boolean, modifier: Modifier, h: Dp, shape: Shape, text: String? = null,
    offBg: Color = WT.c.on.copy(alpha = 0.06f), offInk: Color = WT.c.on,
    onBg: Color = accent().copy(alpha = 0.17f), onInk: Color = accent(), onClick: () -> Unit,
) {
    val bg by animateColorAsState(if (on) onBg else offBg, tween(220), label = "tile")
    val ink by animateColorAsState(if (on) onInk else offInk, tween(220), label = "tileInk")
    Row(
        modifier.height(h).press(label, feel = Feel.Toggle, shape = shape, onClick = onClick).semantics { stateDescription = if (on) "On" else "Off" }
            .clip(shape).drawBehind { drawRect(bg) },
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(ic, ink, if (text != null) 19.dp else 21.dp)
        // a narrow tile (small screen, large font) keeps just its icon rather than a cut-off word
        if (text != null) Txt(text, Type.button, Modifier.layout { m, cs ->
            val p = m.measure(cs.copy(minWidth = 0, maxWidth = Constraints.Infinity))
            if (p.width > cs.maxWidth) layout(0, 0) {} else layout(p.width, p.height) { p.place(0, 0) }
        }.padding(start = Space.xs), color = ink)
    }
}

@Composable
private fun RowScope.Skip(next: Boolean, h: Dp, shape: Shape, bg: Color, width: Dp? = null, glyph: Dp = 24.dp, weight: Float = 1f) =
    Tile(
        if (next) "Next" else "Previous", h, shape, bg,
        (if (width != null) Modifier.width(width) else Modifier.weight(weight)).then(if (h.isSpecified) Modifier else Modifier.fillMaxHeight()),
        onClick = { if (next) Playback.next() else Playback.prev() },
    ) {
        Icon(if (next) Icons.Next else Icons.Prev, WT.c.on, glyph)
    }

@Composable
private fun PlayTile(h: Dp, shape: Shape, bg: Color, ink: Color, modifier: Modifier) {
    val playing = Playback.playing
    Tile(if (playing) "Pause" else "Play", h, shape, bg, modifier, Feel.Toggle, onClick = { Playback.toggle() }) {
        PlayPauseIcon(playing, ink, 26.dp)
    }
}

private val lyricsOn @Composable get() = shownPanel == NowPlaying.Panel.Lyrics
private val queueOn @Composable get() = shownPanel == NowPlaying.Panel.Queue

/**
 * 1 · Tile deck: the seek slot (one fixed 68 dp, whatever its look), three transport tiles, Lyrics · Audio · Queue. Compact: the seek stays full width, the tiles come down slimmer (78 → 56 dp) between Lyrics and Queue.
 */
@Composable
private fun TileTransport(b: () -> Float) {
    val c = WT.c
    val tile = c.on.copy(alpha = 0.075f)
    Row(Modifier.fillMaxWidth().compact(b, SIDE, deckSpec("tiles").restH, deckSpec("tiles").compactH), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
        Skip(false, Dp.Unspecified, Radius.Container, tile)
        PlayTile(Dp.Unspecified, Radius.Container, tile, c.on, Modifier.weight(1f).fillMaxHeight())
        Skip(true, Dp.Unspecified, Radius.Container, tile)
    }
}

@Composable
private fun TileModes() {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
        val w = Modifier.weight(1f)
        ModeTile(Icons.Lyrics, "Lyrics", lyricsOn, w, 60.dp, Radius.Container) { NowPlaying.tapLyrics() }
        ModeTile(Icons.Audio, "Audio: volume, output and quality", shownPanel == NowPlaying.Panel.Audio, w, 60.dp, Radius.Container) { NowPlaying.tapAudio() }
        ModeTile(Icons.Queue, "Queue", queueOn, w, 60.dp, Radius.Container) { NowPlaying.tapQueue() }
    }
}

/**
 * The tile deck's seek: Customize › Seek bar (Line, Thick, Wave, Layered waves) in one
 * fixed 68 dp slot, crossfading on a change, so the tiles below never move. The whole slot takes the drag.
 */
@Composable
private fun SeekSlot() {
    val c = WT.c
    val s = rememberSeek()
    val style = seekStyle()
    Box(Modifier.fillMaxWidth().height(68.dp).then(s.input)) {
        Crossfade(style, animationSpec = tween(250), label = "seekStyle") { st ->
            Column(Modifier.fillMaxWidth()) {
                Box(Modifier.fillMaxWidth().height(30.dp), contentAlignment = Alignment.Center) {
                    BestMark(s)
                    CompositionLocalProvider(LocalColors provides seekColors(c)) { SeekLine(st, s) }
                }
                SeekTimes(s, badge = true, modifier = Modifier.padding(top = Space.xs))
            }
        }
        SeekBubble(s)
    }
}

/** A frosted squircle button (Like, skips) for the capsule layouts; [modifier] sizes it. */
@Composable
private fun Circle(label: String, bg: Color, modifier: Modifier, onClick: () -> Unit, content: @Composable BoxScope.() -> Unit) =
    Box(modifier.press(label, shape = Radius.Container, onClick = onClick).clip(Radius.Container).drawBehind { drawRect(bg) }, contentAlignment = Alignment.Center, content = content)

/** Square to the row's height: the capsule row's circles, which slim with it. */
private val round = Modifier.fillMaxHeight().aspectRatio(1f, matchHeightConstraintsFirst = true)

/**
 * 2 · Progress capsule (the board's "Birds of a Feather"): an 80 dp capsule is the seek bar (cover-colour fill, only the
 * time inside), play and like as equal circles either side; a quiet row of Previous · Lyrics · Audio · Queue · Next. Shuffle and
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
    // a narrow screen leaves no room for previous / next in the compact bar (the capsule would vanish): they stay out
    val roomy = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 420
    val join = { if (roomy) joining(b()) else 0f }
    Row(Modifier.fillMaxWidth().compact(b, SIDE, deckSpec("capsule").restH, deckSpec("capsule").compactH), verticalAlignment = Alignment.CenterVertically) {
        Circle("Previous", soft, Modifier.pop(join).padding(end = Space.s).then(round), onClick = { Playback.prev() }) { Icon(Icons.Prev, c.on, 20.dp) }
        Circle(if (playing) "Pause" else "Play", soft, round, onClick = { Playback.toggle() }) { PlayPauseIcon(playing, c.on, 24.dp) }
        Box(Modifier.weight(1f).padding(start = Space.s).fillMaxHeight().then(s.input)) {
            ProgressCapsule(s, soft, coverFill(), Modifier.fillMaxSize()) {
                Txt(
                    "${fmt(s.shownMs)} / ${fmt(Playback.knownDuration)}", type(TextSize.title, 600).copy(fontFeatureSettings = "tnum"),
                    Modifier.graphicsLayer { val k = 1f - 0.2f * b(); scaleX = k; scaleY = k }.shrinkToFit(),
                )
            }
            SeekBubble(s, light = true)
        }
        if (t != null) {
            val liked = Library.isLiked(t)
            Circle(
                if (liked) "Liked. Remove from liked songs" else "Like", soft,
                Modifier.pop { leaving(b()) }.padding(start = Space.s).then(round).likePop(liked, c.liked, 80.dp, t.id), onClick = { Library.toggleLike(t) },
            ) {
                Icon(if (liked) Icons.HeartOn else Icons.Heart, if (liked) c.liked else c.on, 28.dp)
            }
        }
        Circle("Next", soft, Modifier.pop(join).padding(start = Space.s).then(round), onClick = { Playback.next() }) { Icon(Icons.Next, c.on, 20.dp) }
    }
}

@Composable
private fun CapsuleQuietRow() {
    val c = WT.c
    val soft = c.on.copy(alpha = 0.05f)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
        // shares, not fixed widths: 80 · 115.5 · 115.5 · 80 dp on a 421 dp row, narrowing together on smaller screens
        Skip(false, 56.dp, Radius.Control, soft, glyph = 22.dp, weight = 80f)
        ModeTile(Icons.Lyrics, "Lyrics", lyricsOn, Modifier.weight(115.5f), 56.dp, Radius.Control, "Lyrics", offBg = soft, offInk = c.on, onBg = accent().copy(alpha = 0.2f)) { NowPlaying.tapLyrics() }
        // Audio: a round icon between the two, so Lyrics and Queue keep their words
        ModeTile(Icons.Audio, "Audio: volume, output and quality", shownPanel == NowPlaying.Panel.Audio, Modifier.width(56.dp), 56.dp, Radius.Control, offBg = soft, offInk = c.on, onBg = accent().copy(alpha = 0.2f)) { NowPlaying.tapAudio() }
        ModeTile(Icons.Queue, "Queue", queueOn, Modifier.weight(115.5f), 56.dp, Radius.Control, "Queue", offBg = soft, offInk = c.on, onBg = accent().copy(alpha = 0.2f)) { NowPlaying.tapQueue() }
        Skip(true, 56.dp, Radius.Control, soft, glyph = 22.dp, weight = 80f)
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
 * 5 · Pale capsule: play rides inside the capsule's left end, skips outside; Lyrics · Audio · Queue pills.
 * Ink as the layer sets it from what the controls read on ([behindControls]), the fill lifted until the time reads on it
 * ([coverFill]). Dark surface: white ink, frost down to 10 %. Compact: the pills fade, the capsule row (play still in
 * its capsule) comes down, the capsule narrowing to make room for Lyrics and Queue.
 */
@Composable
private fun PaleRow(b: () -> Float) {
    val p = pale()
    val fill = coverFill()
    val leadPx = with(LocalDensity.current) { 76.dp.toPx() }
    // the skips: 56 dp on a 501 dp screen, slimming to 48 (the touch target) on narrow ones so the capsule keeps room for its time
    val skip = (56.dp * (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp - 80) / 421f).coerceIn(Rows.target, 56.dp)
    // the fill starts behind the play button: the pointer maps onto the part right of it
    val s = rememberSeek(map = { x, w -> (x - leadPx) / (w - leadPx).coerceAtLeast(1f) })
    val playing = Playback.playing
    Row(Modifier.fillMaxWidth().compact(b, SIDE), horizontalArrangement = Arrangement.spacedBy(Space.s), verticalAlignment = Alignment.CenterVertically) {
        Circle("Previous", p.frost, Modifier.size(skip), onClick = { Playback.prev() }) { Icon(Icons.Prev, p.ink, 20.dp) }
        Box(Modifier.weight(1f).height(76.dp)) {
            Box(Modifier.fillMaxSize().then(s.input)) {
                ProgressCapsule(s, p.frost, fill, Modifier.fillMaxSize(), lead = 76.dp) {
                    Column(Modifier.fillMaxWidth().padding(start = 76.dp + Space.s, end = Space.l)) {
                        Txt("${fmt(s.shownMs)} / ${fmt(Playback.knownDuration)}", type(TextSize.headline, 600).copy(fontFeatureSettings = "tnum"), Modifier.shrinkToFit(), color = p.ink)
                        upNext()?.let { Txt("Up next · $it", Type.sub, color = WT.c.onSecondary) }
                    }
                }
                SeekBubble(s)
            }
            Box(
                Modifier.offset(6.dp, 6.dp).size(64.dp).press(if (playing) "Pause" else "Play", feel = Feel.Toggle, shape = PALE_PLAY) { Playback.toggle() }
                    .clip(PALE_PLAY).drawBehind { drawRect(p.ink) },
                contentAlignment = Alignment.Center,
            ) { PlayPauseIcon(playing, p.onSolid, 22.dp) }
        }
        Circle("Next", p.frost, Modifier.size(skip), onClick = { Playback.next() }) { Icon(Icons.Next, p.ink, 20.dp) }
    }
}

@Composable
private fun PalePills() {
    val p = pale()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
        val w = Modifier.weight(1f)
        @Composable fun pill(ic: Ic, label: String, on: Boolean, text: String = label, tap: () -> Unit) =
            ModeTile(ic, label, on, w, Rows.target, Radius.Control, text, offBg = p.frost, offInk = p.ink, onBg = p.ink, onInk = p.onSolid, onClick = tap)
        pill(Icons.Lyrics, "Lyrics", lyricsOn) { NowPlaying.tapLyrics() }
        // Audio: a round icon pill between the two worded ones
        ModeTile(Icons.Audio, "Audio: volume, output and quality", shownPanel == NowPlaying.Panel.Audio, Modifier.width(Rows.target), Rows.target, Radius.Control, offBg = p.frost, offInk = p.ink, onBg = p.ink, onInk = p.onSolid) { NowPlaying.tapAudio() }
        pill(Icons.Queue, "Queue", queueOn) { NowPlaying.tapQueue() }
    }
}

/** The Pale deck's play: nested 6 dp inside the 22 dp capsule-turned-squircle, 22 − 6 → 16. */
private val PALE_PLAY = Radius.shape(Radius.inner(Radius.container, 6.dp))
