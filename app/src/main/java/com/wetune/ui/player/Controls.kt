package com.wetune.ui.player

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.util.lerp
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.wetune.AudioInfo
import com.wetune.Library
import com.wetune.Playback
import com.wetune.Settings
import com.wetune.rememberPosition
import com.wetune.sources.Track
import com.wetune.ui.GlyphDepth
import com.wetune.ui.Ic
import androidx.compose.ui.graphics.takeOrElse
import com.wetune.ui.Icon
import com.wetune.ui.Icons
import com.wetune.ui.Txt
import com.wetune.ui.Type
import com.wetune.ui.WT
import com.wetune.ui.press
import com.wetune.ui.likePop
import com.wetune.ui.Motion
import com.wetune.ui.barGesture
import com.wetune.ui.frost
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import com.wetune.ui.type
import kotlin.math.PI
import kotlin.math.sin

fun fmt(ms: Long): String { val s = (ms / 1000).coerceAtLeast(0); return "%d:%02d".format(s / 60, s % 60) }

@Composable
fun TitleBlock(t: Track, modifier: Modifier = Modifier, small: Boolean = false, center: Boolean = false, onArtist: (() -> Unit)? = null) {
    val c = WT.c
    // [center]: both lines centred, as the Capsule layout centres Now Playing's title (MorphTitle's center)
    Column(if (center) modifier.fillMaxWidth() else modifier, horizontalAlignment = if (center) Alignment.CenterHorizontally else Alignment.Start) {
        Txt(t.title, if (small) Type.row.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold) else Type.title)
        Txt(
            t.artist, Type.body,
            if (onArtist != null) Modifier.press("Go to ${t.artist}", onClick = onArtist) else Modifier,
            color = c.onSecondary,
        )
    }
}

@Composable
fun LikeButton(t: Track) {
    val c = WT.c
    val liked = Library.isLiked(t)
    val label = if (liked) "Liked. Remove from liked songs" else "Like"
    Box(Modifier.size(44.dp).likePop(liked, c.liked, 32.dp, t.id).press(label, scale = 0.88f) { Library.toggleLike(t) }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(32.dp).background(c.chip, CircleShape), contentAlignment = Alignment.Center) {
            Icon(if (liked) Icons.Heart else Icons.HeartOutline, if (liked) c.liked else c.on, 17.dp)
        }
    }
}

/** Small round header button (full screen / exit / more). */
@Composable
fun RoundBtn(ic: Ic, label: String, onClick: () -> Unit) {
    val c = WT.c
    Box(Modifier.size(44.dp).press(label, onClick = onClick), contentAlignment = Alignment.Center) {
        Box(Modifier.size(32.dp).background(c.chip, CircleShape), contentAlignment = Alignment.Center) {
            Icon(ic, c.on, 14.dp)
        }
    }
}

/**
 * The seek gesture and position every seek look shares (the bar, the tile deck's slot, the capsules): [frac] is read in
 * the draw phase only, [shownMs] in whole seconds; [input] is the semantics + [barGesture] to put on the touch area.
 */
internal class Seek(
    val frac: androidx.compose.runtime.State<Float>,
    val shownMs: Long,
    val dragging: Boolean,
    val grow: androidx.compose.animation.core.Animatable<Float, androidx.compose.animation.core.AnimationVector1D>,
    val bubble: androidx.compose.animation.core.Animatable<Float, androidx.compose.animation.core.AnimationVector1D>,
    val best: com.wetune.youtube.BestPart.Range?,
    val input: Modifier,
)

/** Owns the position polling, so only the seek look redraws 4×/s. [map]: a touch at x px on a bar width px wide → 0..1. */
@Composable
internal fun rememberSeek(previewFrac: Float? = null, map: (x: Float, w: Int) -> Float = { x, w -> x / w }): Seek {
    val pos = rememberPosition()
    // [fill] shows instead of the playhead from touch-down until a seek lands: it glides to a tap, follows a drag
    val fill = remember { androidx.compose.animation.core.Animatable(0f) }
    var holding by remember { mutableStateOf(false) }
    // the track thickens 7 → 12 dp the moment a finger lands, and a time bubble rides above it (draw phase only)
    val grow = remember { androidx.compose.animation.core.Animatable(0f) }
    val bubble = remember { androidx.compose.animation.core.Animatable(0f) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val finger = remember { floatArrayOf(0f) } // where the finger last was, 0..1
    // after a seek the thumb holds where it was let go until the player gets there (a seek fades out first, ~¼ s)
    var target by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(target, Playback.clock) {
        val to = target ?: return@LaunchedEffect
        if (kotlin.math.abs(Playback.clock.pos - to) < 1_500) { holding = false; target = null }
    }
    LaunchedEffect(target) { if (target != null) { kotlinx.coroutines.delay(3_000); holding = false; target = null } } // never stuck
    fun playhead() = Playback.knownDuration.let { d -> if (d > 0) (pos.value.toFloat() / d).coerceIn(0f, 1f) else 0f }
    fun glideTo(frac: Float, spec: androidx.compose.animation.core.AnimationSpec<Float>) {
        val from = if (holding) null else playhead()
        holding = true // at once, so a cancel right after always wins
        scope.launch { if (from != null) fill.snapTo(from); fill.animateTo(frac, spec) }
    }
    fun seekTo(frac: Float) { val ms = (frac * Playback.duration()).toLong(); glideTo(frac, Motion.glide); target = ms; Playback.seek(ms) }
    // the song's best part (YouTube's "most replayed" stretch), for the bar and double tap; null when it has none
    val bestAt = androidx.compose.runtime.produceState<com.wetune.youtube.BestPart.Range?>(null, Playback.current?.id) {
        val t = Playback.current
        value = if (t?.source != "yt") null else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { com.wetune.youtube.BestPart.of(t.ref) }.getOrNull() }
    }
    // the position moves every frame: only the draw phase reads fracState; composition reads whole seconds
    val fracState = remember(previewFrac) { derivedStateOf { previewFrac ?: if (holding) fill.value else playhead() } }
    val shownMs by remember(fracState) { derivedStateOf { (fracState.value * Playback.knownDuration).toLong() / 1000 * 1000 } } // recompose once a second
    val d = Playback.knownDuration
    val input = Modifier
        .semantics {
            contentDescription = "Song position"
            progressBarRangeInfo = ProgressBarRangeInfo(if (d > 0) (shownMs.toFloat() / d).coerceIn(0f, 1f) else 0f, 0f..1f)
            setProgress { v -> Playback.seek((v * Playback.duration()).toLong()); true }
        }
        .barGesture(
            // double tap anywhere on the bar: the best part (when the song has one)
            onDoubleTap = bestAt.value?.let { b -> { if (Playback.duration() > 0) seekTo(b.jump.toFloat() / Playback.duration()) } },
            onDown = { x, w ->
                target = null
                finger[0] = map(x, w).coerceIn(0f, 1f); glideTo(finger[0], Motion.glide)
                scope.launch { grow.animateTo(1f, Motion.seekGrow) }
                scope.launch { bubble.animateTo(1f, Motion.bubbleIn) }
            },
            onMove = { x, w -> finger[0] = map(x, w).coerceIn(0f, 1f); glideTo(finger[0], Motion.follow) },
            onUp = { cancelled ->
                if (cancelled) holding = false else seekTo(finger[0])
                scope.launch { grow.animateTo(0f, Motion.seekShrink) }
                scope.launch { bubble.animateTo(0f, Motion.bubbleOut) }
            },
        )
    return Seek(fracState, shownMs, holding, grow, bubble, bestAt.value, input)
}

/**
 * Seek bar + elapsed / −remaining (+ quality badge). Owns the position polling so only this leaf redraws 4×/s; the
 * fill is drawn in the draw phase. Drag scrubs locally and seeks on release.
 */
@Composable
fun SeekBar(badge: Boolean, modifier: Modifier = Modifier, previewFrac: Float? = null, style: String = seekStyle()) {
    // Capsule: the time lives inside the bar, so it takes the bar + times' room (46 dp) on its own
    if (style == "capsule") { CapsuleSeekBar(badge, modifier, previewFrac); return }
    val c = WT.c
    val s = rememberSeek(previewFrac)
    Column(modifier) {
        Box(Modifier.fillMaxWidth().height(24.dp).then(s.input), contentAlignment = Alignment.Center) {
            BestMark(s)
            // the bar in the cover's colour when chosen (Settings › Now Playing › Seek bar colour); its times stay neutral
            CompositionLocalProvider(com.wetune.ui.LocalColors provides seekColors(c)) { SeekLine(style, s) }
            if (previewFrac == null) SeekBubble(s)
        }
        SeekTimes(s, badge, Modifier.padding(top = 8.dp))
    }
}

/**
 * Best Part: the replayed stretch a little brighter, behind a seek line (it shows ahead of the playhead; the played fill
 * covers it). Settings › Now Playing › Seek bar › Mark the best part.
 */
@Composable
internal fun BestMark(s: Seek) {
    val best = s.best
    val d = Playback.knownDuration
    if (best == null || d <= 0 || !Settings.bestPartMarker) return
    val c = seekColors(WT.c)
    Box(Modifier.fillMaxWidth().height(12.dp).drawBehind {
        val h = barHeight(s.grow.value); val top = (size.height - h) / 2
        val x0 = size.width * (best.from.toFloat() / d).coerceIn(0f, 1f); val x1 = size.width * (best.to.toFloat() / d).coerceIn(0f, 1f)
        drawRoundRect(c.on.copy(alpha = 0.32f), Offset(x0, top), Size(x1 - x0, h), CornerRadius(h / 2))
    })
}

/** Capsule seek in a bar's place: the capsule is the bar (the whole of it takes the drag), the times inside it. */
@Composable
private fun CapsuleSeekBar(badge: Boolean, modifier: Modifier, previewFrac: Float?) {
    val s = rememberSeek(previewFrac)
    Box(modifier.fillMaxWidth().height(46.dp).then(s.input)) {
        TimeCapsule(s, badge, Modifier.fillMaxSize())
        if (previewFrac == null) SeekBubble(s)
    }
}

/** The Capsule seek look: a capsule in the cover's tone that fills with the song, elapsed · quality · −remaining inside. */
@Composable
internal fun TimeCapsule(s: Seek, badge: Boolean, modifier: Modifier) {
    val c = WT.c
    ProgressCapsule(s, c.on.copy(alpha = 0.075f), coverFill(), modifier) {
        Row(Modifier.fillMaxSize().padding(horizontal = 22.dp), verticalAlignment = Alignment.CenterVertically) {
            Txt(fmt(s.shownMs), type(15.sp, 600).copy(fontFeatureSettings = "tnum"))
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { if (badge) AudioInfo.label?.let { Txt(qualityBadge(it), type(13.sp, 500), color = c.onSecondary) } }
            Txt("−" + fmt((Playback.knownDuration - s.shownMs).coerceAtLeast(0)), type(15.sp, 600).copy(fontFeatureSettings = "tnum"), color = c.onSecondary)
        }
    }
}

/** The seek look [style] as a line (Capsule is no line: [SeekBar] and the tile deck draw [TimeCapsule] for it instead). */
@Composable
internal fun SeekLine(style: String, s: Seek) {
    val c = WT.c
    when (style) {
        "thin" -> ThinSeek(s.frac, s.dragging)
        "wave" ->WavySeek(s.frac, s.dragging, wavelength = 56.dp, amplitude = 4.dp)
        "waves" -> WavesSeek(s.frac, s.dragging)
        "bars" -> BarsSeek(s.frac)
        else -> Box(
            Modifier.fillMaxWidth().height(12.dp).drawBehind {
                val h = barHeight(s.grow.value); val top = (size.height - h) / 2
                val r = CornerRadius(h / 2)
                drawRoundRect(c.on.copy(alpha = 0.18f), Offset(0f, top), Size(size.width, h), r)
                drawRoundRect(c.on.copy(alpha = 0.88f), Offset(0f, top), Size(size.width * s.frac.value, h), r)
            },
        )
    }
}

/** The frosted time bubble above the finger, in a box as wide as the bar; composed only while it shows, moved in placement only. */
@Composable
internal fun SeekBubble(s: Seek, light: Boolean = false) {
    val showBubble by remember(s.bubble) { derivedStateOf { s.bubble.value > 0.01f } }
    if (showBubble) Box(
        Modifier
            .layout { m, cs ->
                val p = m.measure(cs.copy(minWidth = 0, minHeight = 0))
                layout(cs.maxWidth, cs.maxHeight) {
                    val cx = cs.maxWidth * s.frac.value.coerceIn(0.1f, 0.9f)
                    p.place((cx - p.width / 2f).roundToInt(), -p.height - 6.dp.roundToPx())
                }
            }
            .graphicsLayer {
                val b = s.bubble.value
                alpha = b.coerceIn(0f, 1f); scaleX = 0.85f + 0.15f * b; scaleY = scaleX
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f)
            }
            // [light]: the Progress capsule board's solid white bubble with dark text
            .then(if (light) Modifier.background(Color.White, RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 5.dp) else Modifier.frost(RoundedCornerShape(14.dp), overPlayer = true).padding(horizontal = 10.dp, vertical = 6.dp)),
    ) { Txt(fmt(s.shownMs), Type.sub.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"), color = if (light) Color(0xFF0B1520) else WT.c.on) }
}

/** Elapsed · quality badge · −remaining, under a seek line. */
@Composable
internal fun SeekTimes(s: Seek, badge: Boolean, modifier: Modifier = Modifier) {
    val c = WT.c
    val d = Playback.knownDuration
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val cap = Type.caption.copy(fontFeatureSettings = "tnum")
        Txt(fmt(s.shownMs), cap, color = c.onSecondary)
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
            val label = AudioInfo.label
            if (badge && label != null) Txt(
                qualityBadge(label), cap.copy(fontSize = 10.sp),
                Modifier.clip(RoundedCornerShape(4.dp)).background(c.chip).padding(horizontal = 6.dp, vertical = 1.dp),
                color = c.onSecondary,
            )
        }
        Txt("−" + fmt((d - s.shownMs).coerceAtLeast(0)), cap.copy(textAlign = TextAlign.End), color = c.onSecondary)
    }
}

/** Bars: a still waveform of 48 bars, the played ones solid. */
@Composable
internal fun BarsSeek(frac: androidx.compose.runtime.State<Float>, height: Dp = 24.dp) {
    val c = WT.c
    Box(Modifier.fillMaxWidth().height(height).drawBehind {
        val n = 48; val bw = 4.dp.toPx(); val step = (size.width - bw) / (n - 1)
        for (i in 0 until n) {
            // the canvas's pseudo-waveform: 6..28 of 30
            val h = size.height * (6f + 22f * kotlin.math.abs(sin(i * 1.7) * kotlin.math.cos(i * 0.43)).toFloat()) / 30f
            val played = (i + 0.5f) / n <= frac.value
            drawRoundRect(if (played) c.on else c.on.copy(alpha = 0.2f), Offset(i * step, (size.height - h) / 2), Size(bw, h), CornerRadius(bw / 2))
        }
    })
}

/**
 * A capsule that is the seek bar: [track] under a [fill] that grows with the song from [lead] (the part a button
 * covers), [content] (the times) inside. Swells a little while touched. Put [Seek.input] on it or around it.
 */
@Composable
internal fun ProgressCapsule(s: Seek, track: Color, fill: Color, modifier: Modifier = Modifier, lead: Dp = 0.dp, content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit) =
    Box(
        modifier.graphicsLayer { scaleY = 1f + 0.06f * s.grow.value.coerceIn(0f, 1.2f) }.clip(CircleShape).drawBehind {
            drawRect(track)
            val l = lead.toPx()
            drawRect(fill, size = Size(l + (size.width - l) * s.frac.value, size.height))
        },
        contentAlignment = Alignment.Center, content = content,
    )

/** HI-RES / LOSSLESS / HQ (256 kbps and up) / SQ from the playing stream's label. */
fun qualityBadge(label: String): String {
    val l = label.lowercase()
    val bits = Regex("""(\d+)-bit""").find(l)?.groupValues?.get(1)?.toIntOrNull()
    if ("flac" in l || bits != null) return if ((bits ?: 16) > 16 || (Regex("""([\d.]+) khz""").find(l)?.groupValues?.get(1)?.toFloatOrNull() ?: 0f) > 48f) "HI-RES" else "LOSSLESS"
    val kbps = Regex("""(\d+) kbps""").find(l)?.groupValues?.get(1)?.toIntOrNull() ?: 0
    return if (kbps >= 256) "HQ" else "SQ"
}

/** The seek bar look: the user's choice, or Thick for Automatic. */
fun seekStyle(): String = Settings.seekStyle.takeIf { it != "auto" } ?: "thick"

/** 0→1 repeating while [running]; a still 0 otherwise, so nothing ticks while paused. */
@Composable
private fun ticker(running: Boolean, periodMs: Int): androidx.compose.runtime.State<Float> =
    if (running) rememberInfiniteTransition(label = "phase").animateFloat(0f, 1f, infiniteRepeatable(tween(periodMs, easing = LinearEasing), RepeatMode.Restart), label = "phase")
    else remember { mutableFloatStateOf(0f) }

/** Thin line with a round thumb. */
@Composable
private fun ThinSeek(frac: androidx.compose.runtime.State<Float>, dragging: Boolean) {
    val c = WT.c
    Box(Modifier.fillMaxWidth().height(16.dp).drawBehind {
        val cy = size.height / 2; val x = size.width * frac.value; val s = 3.dp.toPx()
        drawLine(c.on.copy(alpha = 0.2f), Offset(x, cy), Offset(size.width, cy), s, StrokeCap.Round)
        drawLine(c.on, Offset(0f, cy), Offset(x, cy), s, StrokeCap.Round)
        drawCircle(c.on, (if (dragging) 8.dp else 6.dp).toPx(), Offset(x, cy))
    })
}

private val WAVE_AMP = floatArrayOf(7f, 9.5f, 5f) // dp
private val WAVE_LEN = floatArrayOf(70f, 110f, 46f) // dp
private val WAVE_SPEED = floatArrayOf(1f, -1f, 2f)

/** Several translucent waves layered over the played part, swelling in the middle and meeting the line at both ends, and a haloed thumb. */
@Composable
private fun WavesSeek(frac: androidx.compose.runtime.State<Float>, dragging: Boolean) {
    val c = WT.c
    val playing = Playback.playing && !dragging
    val phase = ticker(playing, 3200)
    val paths = remember { List(3) { Path() } }
    Box(Modifier.fillMaxWidth().height(24.dp).drawBehind {
        val w = size.width; val cy = size.height / 2; val x = w * frac.value; val base = 3.dp.toPx()
        drawLine(c.on.copy(alpha = 0.2f), Offset(x, cy), Offset(w, cy), base, StrokeCap.Round)
        if (x > 1f) for (k in 0..2) {
            val path = paths[k]; val amp = WAVE_AMP[k].dp.toPx(); val wl = WAVE_LEN[k].dp.toPx()
            path.reset(); path.moveTo(0f, cy)
            var px = 0f
            while (px <= x) {
                val env = sin(PI * px / x).toFloat()
                val s = 0.5f + 0.5f * sin((px / wl + phase.value * WAVE_SPEED[k]) * 2 * PI).toFloat()
                path.lineTo(px, cy - amp * env * s)
                px += 3f
            }
            drawPath(path, if (k == 1) c.onSecondary.copy(alpha = 0.55f) else c.on.copy(alpha = if (k == 0) 0.55f else 0.35f), style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
        }
        drawLine(c.on, Offset(0f, cy), Offset(x, cy), base, StrokeCap.Round)
        drawCircle(c.on.copy(alpha = 0.25f), (if (dragging) 13.dp else 11.dp).toPx(), Offset(x, cy))
        drawCircle(c.on, 7.dp.toPx(), Offset(x, cy))
    })
}

/** Wavy played part (moving while playing), flat remaining part, 4×16 handle. Short [wavelength] = squiggle, long = gentle wave. */
@Composable
private fun WavySeek(frac: androidx.compose.runtime.State<Float>, dragging: Boolean, wavelength: Dp, amplitude: Dp) {
    val c = WT.c
    val playing = Playback.playing && !dragging
    val phase = ticker(playing, 1400)
    val path = remember { Path() }
    Box(Modifier.fillMaxWidth().height(16.dp).drawBehind {
        val w = size.width; val cy = size.height / 2; val x = w * frac.value
        val stroke = 3.5.dp.toPx(); val gap = 6.dp.toPx()
        val amp = if (playing) amplitude.toPx() else 0f
        val wl = wavelength.toPx()
        path.reset()
        path.moveTo(0f, cy)
        var px = 0f
        val end = (x - gap).coerceAtLeast(0f)
        while (px <= end) {
            path.lineTo(px, cy + amp * sin((px / wl + phase.value) * 2 * PI).toFloat())
            px += 2f
        }
        drawPath(path, c.on, style = Stroke(stroke, cap = StrokeCap.Round))
        if (x + gap < w) drawLine(c.on.copy(alpha = 0.22f), Offset(x + gap, cy), Offset(w, cy), stroke, StrokeCap.Round)
        drawRoundRect(c.on, Offset(x - 2.dp.toPx(), cy - 8.dp.toPx()), Size(4.dp.toPx(), 16.dp.toPx()), CornerRadius(2.dp.toPx()))
    })
}

/**
 * Shuffle · prev · play · next · repeat. In full screen ([sides] → 1) shuffle and repeat fade out and the Lyrics and
 * Queue buttons fly into their places (NowPlayingLayer positions them), so the row itself never changes shape.
 */
@Composable
fun Transport(modifier: Modifier = Modifier, sides: () -> Float = { 0f }, play: Boolean = true) {
    val c = WT.c
    val playing = Playback.playing
    // gone in the first 40 %, before the Lyrics / Queue buttons fly into their spots (no two buttons at once)
    val fadeSides = Modifier.graphicsLayer { alpha = (1f - sides() * 2.5f).coerceIn(0f, 1f) }
    // one fixed 66dp height (the 64dp glyph centres in it), so the seek bar above and the row below never move
    Row(
        modifier.fillMaxWidth().height(66.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        // Shuffle and Repeat can be hidden (Settings › Now Playing); their space stays, so play keeps its place and the
        // Lyrics / Queue buttons still land there in full screen. They remain in the queue's pills either way.
        val sides = Settings.npShuffleRepeat
        val (sw, sh) = sideButtonSize
        if (sides) Box(fadeSides) { ModeButton(Icons.Shuffle, "Shuffle", Playback.shuffle) { Playback.toggleShuffle() } }
        else Spacer(Modifier.size(sw, sh))
        Glyph(Icons.Prev, "Previous", 60.dp, 38.dp) { Playback.prev() }
        if (!play) Spacer(Modifier.size(64.dp)) else Box(
            Modifier.size(64.dp).press(if (playing) "Pause" else "Play", feel = com.wetune.ui.Feel.Toggle, shape = CircleShape) { Playback.toggle() },
            contentAlignment = Alignment.Center,
        ) { GlyphDepth(42.dp) { com.wetune.ui.PlayPauseIcon(playing, it, 42.dp) }; com.wetune.ui.PlayPauseIcon(playing, WT.c.on, 42.dp) }
        Glyph(Icons.Next, "Next", 60.dp, 38.dp) { Playback.next() }
        val mode = Playback.repeat
        val ic = Icons.Repeat
        if (sides) Box(fadeSides) {
            ModeButton(ic, when (mode) { Player.REPEAT_MODE_ONE -> "Repeat one"; Player.REPEAT_MODE_ALL -> "Repeat all"; else -> "Repeat" }, mode != Player.REPEAT_MODE_OFF, one = mode == Player.REPEAT_MODE_ONE) { Playback.cycleRepeat() }
        } else Spacer(Modifier.size(sw, sh))
    }
}

/** Width × height of shuffle / repeat: where Lyrics and Queue land in full screen. */
val sideButtonSize: Pair<Dp, Dp> get() = 40.dp to 44.dp
/** Width × height of a Lyrics · Audio · Queue button. */
val actionButtonSize: Pair<Dp, Dp> get() = 56.dp to 44.dp

@Composable
private fun Glyph(ic: Ic, label: String, box: Dp, size: Dp, onClick: () -> Unit) =
    Box(Modifier.size(box).press(label, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(ic, WT.c.on, size)
    }

/**
 * Shuffle / repeat, "soft chip": the icon never moves. A press shrinks it to 0.94 under a 10 % hue wash; turned on, an
 * 18 % cover-hue chip fades in behind it and the icon eases to the cover hue over 220 ms. [one] (repeat one) fades its
 * "1" in over the plain repeat icon, no pop.
 */
@Composable
private fun ModeButton(ic: Ic, label: String, on: Boolean, one: Boolean = false, onClick: () -> Unit) {
    val c = WT.c
    val hue = accent()
    val chip = remember { androidx.compose.animation.core.Animatable(if (on) 1f else 0f) }
    LaunchedEffect(on) { chip.animateTo(if (on) 1f else 0f, com.wetune.ui.Motion.chip) }
    val ink by androidx.compose.animation.animateColorAsState(if (on) hue else c.onSecondary, tween(220), label = "mode")
    val oneA by androidx.compose.animation.core.animateFloatAsState(if (one) 1f else 0f, tween(220), label = "one")
    val size = 21.dp
    Box(
        Modifier.size(40.dp, 44.dp)
            .drawBehind { if (chip.value > 0f) drawRoundRect(hue.copy(alpha = 0.18f * chip.value), cornerRadius = CornerRadius(tileR.toPx())) }
            .press(label, feel = com.wetune.ui.Feel.Toggle, shape = RoundedCornerShape(tileR), onClick = onClick)
            .semantics { stateDescription = if (on) "On" else "Off" },
        contentAlignment = Alignment.Center,
    ) {
        Icon(ic, ink, size)
        // the repeat-one glyph over the plain one: their arrows coincide, so only the "1" fades
        if (oneA > 0f) Icon(Icons.RepeatOne, ink, size, Modifier.graphicsLayer { alpha = oneA })
    }
}

/** The cover hue inside Now Playing ([LocalAccent]), else the content colour. */
@Composable
internal fun accent(): Color = com.wetune.ui.LocalAccent.current.takeOrElse { WT.c.on }

/**
 * Lyrics · Audio · Queue, icons only (spec §6). Only Audio is drawn here: Lyrics and Queue are [PanelButton]s the
 * layer positions over the empty first and last slots, so they can fly to the transport row in full screen.
 */
@Composable
fun ActionRow(modifier: Modifier = Modifier) {
    val c = WT.c
    val on = NowPlaying.panel == NowPlaying.Panel.Audio
    val label = "Audio: volume, output and quality" + if (on) ", open" else ""
    // icon buttons, no pills
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
        Spacer(Modifier.size(56.dp, 44.dp))
        Box(
            Modifier.size(56.dp, 44.dp).clip(RoundedCornerShape(tileR)).background(if (on) c.on.copy(alpha = 0.14f) else Color.Transparent)
                .press(label, shape = RoundedCornerShape(tileR)) { NowPlaying.tapAudio() },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Audio, if (on) c.on else c.onSecondary, 23.dp) }
        Spacer(Modifier.size(56.dp, 44.dp))
    }
}

/**
 * The Lyrics or Queue button. The layer sizes and places it: in the Lyrics · Audio · Queue row normally, beside
 * prev / play / next in full screen ([full] = how far along). [lyrics] = which one.
 */
@Composable
fun PanelButton(lyrics: Boolean, full: () -> Float) {
    val c = WT.c
    val panel = if (lyrics) NowPlaying.Panel.Lyrics else NowPlaying.Panel.Queue
    val on = NowPlaying.panel == panel
    val label = when {
        lyrics && on -> "Lyrics, open. Close lyrics"
        lyrics -> "Lyrics"
        on -> "Queue, open. Close queue"
        else -> "Queue"
    }
    val ic = if (lyrics) Icons.Lyrics else Icons.Queue
    val bg = if (on) c.on.copy(alpha = 0.14f) else Color.Transparent // a soft fill while open
    Box(
        Modifier.fillMaxSize()
            .graphicsLayer {
                val f = full()
                shape = RoundedCornerShape(tileR)
                clip = true
            }
            .drawBehind { drawRect(bg) }
            .press(label, shape = RoundedCornerShape(tileR)) { if (lyrics) NowPlaying.tapLyrics() else NowPlaying.tapQueue() },
        contentAlignment = Alignment.Center,
    ) { Icon(ic, if (on) c.on else c.onSecondary, 23.dp) }
}

/** Shuffle / Repeat / Automix as in R8-A5 (equal segments) and R8-M5 (outlined chips); selected = solid white, black text. */
@Composable
fun QueuePills(modifier: Modifier = Modifier) {
    val repeatOne = Playback.repeat == Player.REPEAT_MODE_ONE
    val items = listOf(
        Triple(Icons.Shuffle, "Shuffle", Playback.shuffle),
        Triple(if (repeatOne) Icons.RepeatOne else Icons.Repeat, if (repeatOne) "Repeat one" else "Repeat", Playback.repeat != Player.REPEAT_MODE_OFF),
        Triple(Icons.Automix, "Automix", Settings.autoplay),
    )
    val actions = listOf({ Playback.toggleShuffle() }, { Playback.cycleRepeat() }, { Settings.autoplay = !Settings.autoplay })
    val c = WT.c
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEachIndexed { i, (ic, text, on) ->
            val (offBg, fgTo) = pillColors(on, c)
            // on / off eases instead of snapping (220 ms, as shuffle / repeat's icon)
            val bg by androidx.compose.animation.animateColorAsState(if (on) Color.White else offBg, tween(220), label = "pill")
            val fg by androidx.compose.animation.animateColorAsState(fgTo, tween(220), label = "pillInk")
            val shape = RoundedCornerShape(10.dp)
            Row(
                // equal thirds, filled
                Modifier.weight(1f).height(36.dp).clip(shape)
                    .drawBehind { drawRect(bg) }
                    .press(text, shape = shape, onClick = { actions[i]() })
                    .semantics { stateDescription = if (on) "On" else "Off" },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            ) {
                Icon(ic, fg, 16.dp)
                Txt(text, Type.sub.copy(fontWeight = FontWeight.SemiBold), color = fg)
            }
        }
    }
}

/** A list group in the Audio and Queue panels: one inset group with separators. */
@Composable
fun PanelGroup(rows: List<@Composable () -> Unit>, modifier: Modifier = Modifier) {
    val c = WT.c
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.chip)) {
        rows.forEachIndexed { i, row ->
            row()
            if (i < rows.lastIndex) Box(Modifier.padding(start = 16.dp).fillMaxWidth().height(0.5.dp).background(c.separator))
        }
    }
}

@Composable
fun PanelLabel(text: String) = Txt(text.uppercase(), Type.caption, Modifier.padding(start = 4.dp, top = 16.dp, bottom = 6.dp), color = WT.c.onSecondary)

@Composable
fun Gap(h: Dp) = Spacer(Modifier.height(h))

@Composable
fun HGap(w: Dp) = Spacer(Modifier.width(w))

/**
 * The seek bar's colours: the theme's, or with "cover colour" chosen, the cover's accent tone, lifted (or deepened on a
 * light card) until it stands out from what's behind it.
 */
@Composable
fun seekColors(c: com.wetune.ui.WeColors): com.wetune.ui.WeColors {
    if (Settings.seekColor != "cover") return c
    val accent = coverTones(coverColors(Playback.current?.art))?.first ?: return c
    val tone = liftTone(accent, c.on.luminance() > 0.5f) // light text = a dark surface behind the bar
    // in Now Playing: to 3:1 on what the controls read on
    return c.copy(on = LocalBehind.current?.let { com.wetune.ui.liftToContrast(tone, it.bg, c.on, 3f) } ?: tone)
}

/** A cover tone made to stand out: richer, and bright on a dark surface ([onDark]) or deep on a light one. */
fun liftTone(tone: Color, onDark: Boolean): Color =
    com.wetune.ui.reshade(tone, { it.coerceAtLeast(0.45f) }, { if (onDark) it.coerceAtLeast(0.9f) else it.coerceAtMost(0.55f) })

/**
 * The "Thread" text gradient: the cover's three most colourful sampled colours, left to right in the cover's own order,
 * lifted as [liftTone] does and then to 4.5:1 on [bg] (toward white for light text [onDark], black for dark). Null
 * until the cover's colours are known.
 */
@Composable
fun coverBrush(bg: Color, onDark: Boolean = true): androidx.compose.ui.graphics.Brush? {
    val colors = coverColors(Playback.current?.art) ?: return null
    return remember(colors, bg, onDark) { threadStops(colors, bg, onDark).takeIf { it.size >= 2 }?.let { androidx.compose.ui.graphics.Brush.horizontalGradient(it) } }
}

/** [coverBrush]'s colours for a cover sampled as [colors]. */
fun threadStops(colors: List<Color>, bg: Color, onDark: Boolean): List<Color> {
    val toward = if (onDark) Color.White else Color.Black
    return colors.withIndex().sortedByDescending { maxOf(it.value.red, it.value.green, it.value.blue) - minOf(it.value.red, it.value.green, it.value.blue) } // HSV saturation × value
        .take(3).sortedBy { it.index }.map { com.wetune.ui.liftToContrast(liftTone(it.value, onDark), bg, toward) }
}


/** The seek capsule's thickness: 7 dp at rest, 12 dp while touched ([g] 0 → 1, a spring, so it may pass 1 a little). */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.barHeight(g: Float) = (7f + 5f * g).dp.toPx()

/** The card's inner tiles' corners: 14 dp on the Classic card, 16 dp (the card's 36 − 20 dp padding) on the materials. */
private val tileR: androidx.compose.ui.unit.Dp get() = if (cardMaterial() == "classic") 14.dp else 16.dp
