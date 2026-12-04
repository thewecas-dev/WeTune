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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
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

/** Settings › Canvas & immersive › Immersive style: stable keys (see immersiveStyleMigration) and their names. */
val ImmersiveStyles = listOf(
    "corner" to "Corner stack", "edge" to "Edge bar", "pill" to "Floating pill",
    "title" to "Title on the Canvas", "seek" to "Big seek", "island" to "Top island",
)

private val Pale = Color(0xF0F6F4F0) // the pale play button (94 %)
private val Ink = Color(0xFF1C1C1E)
private val Sub = Color.White.copy(alpha = 0.72f)

/**
 * Immersive Canvas's overlay over the full-screen Canvas, in the user's [style] (the board's A–F). [lines] (0, 1 or 3)
 * of lyrics where the style puts them; tapping them opens full lyrics. Everything else lets taps and sideways swipes
 * through to the Canvas. [a]: how far in immersive view is (0..1, draw phase): the overlay fades in over its second
 * half, after the normal controls have gone, rising a little into place (sinking, for the top island).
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
    val top = style == "island"
    CompositionLocalProvider(LocalColors provides white) {
        Box(Modifier.fillMaxSize().graphicsLayer {
            val k = ((a() - 0.45f) / 0.55f).coerceIn(0f, 1f)
            alpha = k; translationY = (1f - k) * (if (top) -16 else 24).dp.toPx()
        }) {
            when (style) {
                "edge" -> {
                    Lines(t, lyr, lines, 21, 30.dp, true, shown, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = 20.dp, end = 20.dp, bottom = 112.dp))
                    EdgeBar(t)
                }
                "pill" -> {
                    Lines(t, lyr, lines, 22, 32.dp, true, shown, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = 20.dp, end = 20.dp, bottom = 100.dp))
                    Row(
                        Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 28.dp)
                            .widthIn(max = 300.dp).height(54.dp).canvasFrost(CircleShape, light = true).padding(horizontal = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Thumb(t, 40.dp, 20.dp)
                        Titles(t, 15, 12, Modifier.weight(1f, fill = false).padding(horizontal = 10.dp), ink = Ink, sub = Ink.copy(alpha = 0.62f))
                        Play(40.dp, 40.dp, 15.dp, bg = Ink, ink = Color.White)
                    }
                }
                "title" -> {
                    Column(Modifier.align(Alignment.BottomStart).navigationBarsPadding().padding(start = 20.dp, end = 20.dp, bottom = 28.dp)) {
                        Lines(t, lyr, lines, 19, 28.dp, false, shown, Modifier.padding(bottom = 18.dp))
                        Thumb(t, 48.dp, 10.dp)
                        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.Bottom) {
                            Column(Modifier.weight(1f)) {
                                Txt(t.title, type(25.sp, 700, tracking = (-0.02).em), color = Color.White)
                                Txt(t.artist, type(14.sp, 400), Modifier.padding(top = 3.dp), color = Sub)
                            }
                            Play(64.dp, 44.dp, 17.dp, Modifier.padding(start = 12.dp))
                        }
                    }
                    // the hairline along the screen's bottom edge: how far into the song, nothing to grab
                    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(2.dp).progressLine(rememberFrac(), 0.22f))
                }
                "seek" -> Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = 14.dp, end = 14.dp, bottom = 20.dp)) {
                    // the stronger glow: this text sits straight on the Canvas, the board found the plain one weak
                    val glow = glow(strong = true)
                    Row(Modifier.padding(start = 6.dp, end = 6.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Thumb(t, 38.dp, 8.dp)
                        Column(Modifier.weight(1f).padding(start = 10.dp)) {
                            Txt(t.title, type(15.sp, 600).copy(shadow = glow), color = Color.White)
                            // lyrics on: the sung line takes the artist's place, so nothing grows
                            Box(Modifier.padding(top = 2.dp).height(18.dp)) {
                                Txt(t.artist, type(13.sp, 400).copy(shadow = glow), Modifier.align(Alignment.CenterStart).graphicsLayer { alpha = 1f - shown.value }, color = Sub)
                                Lines(t, lyr, minOf(lines, 1), 13, 18.dp, false, shown, strong = true)
                            }
                        }
                    }
                    SeekCapsule()
                }
                "island" -> {
                    Row(
                        Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility).padding(start = 16.dp, end = 16.dp, top = 8.dp)
                            .widthIn(max = 270.dp).height(48.dp).canvasFrost(CircleShape).padding(horizontal = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // the cover inside a thin ring of progress
                        val frac = rememberFrac()
                        Box(Modifier.size(38.dp).drawBehind {
                            val sw = 2.dp.toPx(); val inset = 1.5.dp.toPx()
                            val at = Offset(inset, inset); val sz = Size(size.width - 2 * inset, size.height - 2 * inset)
                            drawArc(Color.White.copy(alpha = 0.22f), 0f, 360f, false, at, sz, style = Stroke(sw))
                            drawArc(Color.White, -90f, 360f * frac(), false, at, sz, style = Stroke(sw, cap = StrokeCap.Round))
                        }, contentAlignment = Alignment.Center) { Thumb(t, 29.dp, 14.5.dp) }
                        Titles(t, 13, 11, Modifier.weight(1f, fill = false).padding(horizontal = 9.dp))
                        Play(38.dp, 38.dp, 14.dp)
                    }
                    Lines(t, lyr, lines, 20, 30.dp, true, shown, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = 20.dp, end = 20.dp, bottom = 48.dp))
                }
                // "corner" and anything unknown: no surface, a bottom-left stack spanning the width (the line runs edge to edge)
                else -> Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().navigationBarsPadding().padding(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
                    Lines(t, lyr, lines, 19, 28.dp, false, shown, Modifier.padding(bottom = 16.dp))
                    Column(Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Thumb(t, 44.dp, 9.dp)
                            Titles(t, 16, 13, Modifier.weight(1f).padding(horizontal = 12.dp))
                            Play(40.dp, 40.dp, 16.dp)
                        }
                        Box(Modifier.padding(top = 12.dp).fillMaxWidth().height(2.dp).clip(RoundedCornerShape(1.dp)).progressLine(rememberFrac(), 0.26f))
                    }
                }
            }
        }
    }
}

/** B: a frosted strip flush to the bottom; its top edge is the seek (3 dp, 8 while dragged), centred on a 24 dp touch band. */
@Composable
private fun BoxScope.EdgeBar(t: Track) {
    val s = rememberSeek()
    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
        Row(
            Modifier.padding(top = 12.dp).fillMaxWidth().canvasFrost(RectangleShape).navigationBarsPadding().padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Thumb(t, 40.dp, 7.dp)
            Titles(t, 15, 13, Modifier.weight(1f).padding(horizontal = 12.dp))
            Txt(fmt(s.shownMs), type(12.sp, 400).copy(fontFeatureSettings = "tnum"), Modifier.padding(end = 14.dp), color = Color.White.copy(alpha = 0.66f))
            Play(56.dp, 38.dp, 15.dp)
        }
        Box(Modifier.fillMaxWidth().height(24.dp).then(s.input).drawBehind {
            val h = lerp(3.dp.toPx(), 8.dp.toPx(), s.grow.value.coerceIn(0f, 1f)); val y = (size.height - h) / 2f
            drawRect(Color.White.copy(alpha = 0.22f), Offset(0f, y), Size(size.width, h))
            drawRect(Color.White, Offset(0f, y), Size(size.width * s.frac.value, h))
        })
    }
}

/** E: a full-width frosted capsule that is the seek, the time inside, the pale play in its left end. */
@Composable
private fun SeekCapsule() {
    val lead = with(LocalDensity.current) { 54.dp.toPx() } // the part the play button covers
    val s = rememberSeek(map = { x, w -> (x - lead) / (w - lead).coerceAtLeast(1f) })
    Box(Modifier.fillMaxWidth().height(54.dp)) {
        Box(
            Modifier.matchParentSize().then(s.input).graphicsLayer { scaleY = 1f + 0.06f * s.grow.value.coerceIn(0f, 1.2f) }.canvasFrost(CircleShape)
                .drawBehind { drawRect(Color.White.copy(alpha = 0.2f), size = Size(lead + (size.width - lead) * s.frac.value, size.height)) }
                .padding(start = 64.dp, end = 20.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Row(Modifier.fillMaxWidth()) {
                val time = type(14.sp, 600).copy(fontFeatureSettings = "tnum")
                Txt(fmt(s.shownMs), time, Modifier.weight(1f), color = Color.White)
                Txt("−" + fmt((Playback.knownDuration - s.shownMs).coerceAtLeast(0)), time, color = Color.White.copy(alpha = 0.6f))
            }
        }
        Play(44.dp, 44.dp, 16.dp, Modifier.align(Alignment.CenterStart).padding(start = 5.dp))
    }
}

/** [n] lyric lines (the sung one in the cover's gradient) with a soft glow for reading over the video; room kept while there are none. */
@Composable
private fun Lines(t: Track, versions: List<Lyrics.Version>?, n: Int, size: Int, lineH: Dp, center: Boolean, shown: State<Float>, modifier: Modifier = Modifier, strong: Boolean = false) {
    if (n <= 0) return
    val look = type(size.sp, 700).copy(shadow = glow(strong), textAlign = if (center) TextAlign.Center else TextAlign.Start)
    Box(modifier.fillMaxWidth().height(lineH * n).graphicsLayer { alpha = shown.value }) {
        if (versions != null) InlineLyrics(t, versions, n, look, lineH, center)
    }
}

@Composable
private fun glow(strong: Boolean): Shadow {
    val blur = with(LocalDensity.current) { (if (strong) 14 else 10).dp.toPx() }
    return remember(strong, blur) { Shadow(Color.Black.copy(alpha = if (strong) 0.6f else 0.32f), blurRadius = blur) }
}

@Composable
private fun Titles(t: Track, titleSize: Int, artistSize: Int, modifier: Modifier, ink: Color = Color.White, sub: Color = Sub) = Column(modifier) {
    Txt(t.title, type(titleSize.sp, 600), color = ink)
    Txt(t.artist, type(artistSize.sp, 400), Modifier.padding(top = 2.dp), color = sub)
}

@Composable
private fun Thumb(t: Track, size: Dp, radius: Dp) =
    AsyncImage(t.art, null, Modifier.size(size).clip(RoundedCornerShape(radius)), contentScale = ContentScale.Crop)

/** Play / pause: pale (or [bg]) circle or capsule, the app's play / pause morph. */
@Composable
private fun Play(w: Dp, h: Dp, glyph: Dp, modifier: Modifier = Modifier, bg: Color = Pale, ink: Color = Ink) {
    val playing = Playback.playing
    Box(
        modifier.size(w, h).clip(CircleShape).background(bg).press(if (playing) "Pause" else "Play", feel = Feel.Toggle, shape = CircleShape) { Playback.toggle() },
        contentAlignment = Alignment.Center,
    ) { PlayPauseIcon(playing, ink, glyph) }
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
    val noise = 0.06f * Settings.glassNoise.coerceIn(0, 100) / 50f
    val style = remember(light, noise) {
        val tint = if (light) Color(0xFFF0EEEC).copy(alpha = 0.55f) else Color(0xFF101012).copy(alpha = 0.34f)
        HazeStyle(backgroundColor = Color.Black, tint = HazeTint(tint), blurRadius = 24.dp, noiseFactor = noise, fallbackTint = HazeTint(tint.copy(alpha = if (light) 0.92f else 0.8f)))
    }
    return clip(shape).hazeEffect(LocalHaze.current, style)
}
