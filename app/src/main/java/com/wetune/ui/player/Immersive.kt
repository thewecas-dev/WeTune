package com.wetune.ui.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.TextStyle
import com.wetune.ui.Radius
import com.wetune.ui.Rows
import com.wetune.ui.Space
import com.wetune.ui.TextSize
import com.wetune.ui.Type
import androidx.compose.ui.util.lerp
import coil3.compose.AsyncImage
import com.wetune.Lyrics
import com.wetune.Playback
import com.wetune.Settings
import com.wetune.rememberPosition
import com.wetune.sources.Track
import com.wetune.ui.Feel
import com.wetune.ui.LocalColors
import com.wetune.ui.LocalHaze
import com.wetune.ui.Motion
import com.wetune.ui.PlayPauseIcon
import com.wetune.ui.Txt
import com.wetune.ui.WT
import com.wetune.ui.press
import com.wetune.ui.type
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect

/** Customize › Animated covers › Immersive overlay: stable keys (see immersiveStyleMigration) and their names. */
val ImmersiveStyles = listOf("corner" to "Corner stack", "pill" to "Floating pill")

private val Pale = Color(0xF0F6F4F0) // the pale play button (94 %)
private val Ink = Color(0xFF1C1C1E)
private val Sub = Color.White.copy(alpha = 0.72f)

/**
 * Immersive Canvas's overlay over the full-screen Canvas, in the user's [style] (Corner stack or Floating pill). [lines] (0, 1 or 3)
 * of lyrics where the style puts them; tapping them opens full lyrics. Everything else lets taps and sideways swipes
 * through to the Canvas. [a]: how far in immersive view is (0..1, draw phase): the overlay fades in over its second
 * half, after the normal controls have gone, rising a little into place.
 */
@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
internal fun ImmersiveOverlay(t: Track, style: String, lines: Int, versions: List<Lyrics.Version>?, a: () -> Float) {
    val base = WT.c
    val white = remember(base) { base.copy(on = Color.White, onSecondary = Sub, onTertiary = Color.White.copy(alpha = 0.5f)) }
    val synced = lines > 0 && versions?.firstOrNull()?.synced == true
    // the lines fade in once the song turns out to have timed lyrics; their room is kept either way (nothing moves)
    val shown = animateFloatAsState(if (synced) 1f else 0f, tween(Motion.PUSH, easing = Motion.Standard), label = "lines")
    val lyr = if (synced) versions else null
    CompositionLocalProvider(LocalColors provides white) {
        Box(Modifier.fillMaxSize().graphicsLayer {
            val k = ((a() - 0.45f) / 0.55f).coerceIn(0f, 1f)
            alpha = k; translationY = (1f - k) * 24.dp.toPx()
        }) {
            when (style) {
                "pill" -> {
                    // above the pill: its bottom margin, its height and a gap
                    Lines(t, lyr, lines, 32.dp, true, shown, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = Space.l, end = Space.l, bottom = Space.xl + Rows.one + Space.l))
                    Row(
                        Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = Space.l, end = Space.l, bottom = Space.xl)
                            .widthIn(max = 300.dp).height(Rows.one).canvasFrost(Radius.Container, light = true).padding(horizontal = Space.s),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Thumb(t, 40.dp, Radius.shape(Radius.inner(Radius.container, Space.s))) // 22 − 8 → 14, nested in the bar
                        Titles(t, Type.row, Modifier.weight(1f, fill = false).padding(horizontal = Space.s), ink = Ink, sub = Ink.copy(alpha = 0.62f))
                        Play(40.dp, 15.dp, bg = Ink, ink = Color.White)
                    }
                }
                // "corner" and anything unknown: no surface, a bottom-left stack spanning the width (the line runs edge to edge)
                else -> Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().navigationBarsPadding().padding(start = Space.l, end = Space.l, bottom = Space.xl)) {
                    Lines(t, lyr, lines, 32.dp, false, shown, Modifier.padding(bottom = Space.l))
                    Column(Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Thumb(t, 44.dp, Radius.Small)
                            Titles(t, Type.headline, Modifier.weight(1f).padding(horizontal = Space.m))
                            Play(40.dp, 16.dp)
                        }
                        Box(Modifier.padding(top = Space.m).fillMaxWidth().height(2.dp).clip(CircleShape).progressLine(rememberFrac(), 0.26f))
                    }
                }
            }
        }
    }
}

/** [n] lyric lines (the sung one in the cover's gradient) with a soft glow for reading over the video; room kept while there are none. */
@Composable
private fun Lines(t: Track, versions: List<Lyrics.Version>?, n: Int, lineH: Dp, center: Boolean, shown: State<Float>, modifier: Modifier = Modifier) {
    if (n <= 0) return
    val look = type(TextSize.title, 700).copy(shadow = glow(), textAlign = if (center) TextAlign.Center else TextAlign.Start)
    Box(modifier.fillMaxWidth().height(lineH * n).graphicsLayer { alpha = shown.value }) {
        if (versions != null) InlineLyrics(t, versions, n, look, lineH, center)
    }
}

@Composable
private fun glow(): Shadow {
    val blur = with(LocalDensity.current) { 10.dp.toPx() }
    return remember(blur) { Shadow(Color.Black.copy(alpha = 0.32f), blurRadius = blur) }
}

@Composable
private fun Titles(t: Track, title: TextStyle, modifier: Modifier, ink: Color = Color.White, sub: Color = Sub) = Column(modifier) {
    Txt(t.title, title, color = ink)
    Txt(t.artist, Type.sub, color = sub)
}

@Composable
private fun Thumb(t: Track, size: Dp, shape: Shape) =
    AsyncImage(t.art, null, Modifier.size(size).clip(shape), contentScale = ContentScale.Crop)

/** Play / pause: a pale (or [bg]) squircle of [d] in a [Rows.target] touch area, the app's play / pause morph. */
@Composable
private fun Play(d: Dp, glyph: Dp, bg: Color = Pale, ink: Color = Ink) {
    val playing = Playback.playing
    Box(
        Modifier.size(Rows.target).press(if (playing) "Pause" else "Play", feel = Feel.Toggle, shape = Radius.Small) { Playback.toggle() },
        contentAlignment = Alignment.Center,
    ) { Box(Modifier.size(d).clip(Radius.Small).background(bg), contentAlignment = Alignment.Center) { PlayPauseIcon(playing, ink, glyph) } }
}

/** How far into the song (0..1), read in the draw phase. */
@Composable
private fun rememberFrac(): () -> Float {
    val pos = rememberPosition()
    return { Playback.knownDuration.let { d -> if (d > 0) (pos.value.toFloat() / d).coerceIn(0f, 1f) else 0f } }
}

private fun Modifier.progressLine(frac: () -> Float, track: Float) = drawBehind {
    drawRect(Color.White.copy(alpha = track))
    drawRect(Color.White, size = size.copy(width = size.width * frac()))
}

/** The Canvas's frost: blur and a tint only (dark, or the pill's pale one), no rim or shadow; grain as Surfaces › Noise. */
@Composable
private fun Modifier.canvasFrost(shape: Shape, light: Boolean = false): Modifier {
    val noise = 0.06f * com.wetune.ui.grainK()
    val style = remember(light, noise) {
        val tint = if (light) Color(0xFFF0EEEC).copy(alpha = 0.55f) else Color(0xFF101012).copy(alpha = 0.34f)
        HazeStyle(backgroundColor = Color.Black, tint = HazeTint(tint), blurRadius = 24.dp, noiseFactor = noise, fallbackTint = HazeTint(tint.copy(alpha = if (light) 0.92f else 0.8f)))
    }
    return clip(shape).hazeEffect(LocalHaze.current, style)
}
