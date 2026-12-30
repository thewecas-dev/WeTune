package com.wetune.ui2.standby

import androidx.compose.ui.graphics.toArgb
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wetune.Lyrics
import com.wetune.Translate
import com.wetune.translationOf
import com.wetune.ui2.Accent2
import com.wetune.ui2.Space2
import com.wetune.ui2.np.NpEnglish
import com.wetune.ui2.np.NpLine
import com.wetune.ui2.np.NpLook
import com.wetune.ui2.np.rowOf
import com.wetune.Playback
import com.wetune.Settings
import com.wetune.sources.Track
import com.wetune.ui.player.clockParts
import com.wetune.ui.player.lyricText
import com.wetune.ui2.Type2
import com.wetune.ui2.kit.ArtImage
import com.wetune.ui2.standby.StandbyPlan.Part
import com.wetune.ui2.standby.StandbyPlan.Tile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What every look shows. */
private class S(
    val t: Track, val time: String, val date: String, val progress: Float, val el: String, val len: String,
    val ink: StandbyInk, val clock: Boolean, val lyric: Boolean, val line: String?, val low: Boolean,
    val english: String?, val tr: Boolean, val lineInk: Color, // the line's English, whether there may be one, and the line's colour
    val turns: Boolean, // Disc rising's disc turns (StandbyPlan.discTurns)
    val turnS: Float, // seconds per turn, in step with the song (StandbyPlan.discTurnS)
)

private const val FRAME_W = StandbyPlan.FRAME_W
private const val FRAME_H = StandbyPlan.FRAME_H

/**
 * Standby's screen: the chosen look on pure black, still (no glide; only Disc rising's disc turns, slowly, while playing; the progress steps once a second, Low power
 * every 5 s; the sung line swaps at once), the whole of it shifted a few dp each minute against burn-in.
 */
@Composable
internal fun StandbyScreen(t: Track, look: StandbyLook = StandbyLook.of(Settings.aodStyle)) {
    val ctx = LocalContext.current
    val minute by produceState(System.currentTimeMillis() / 60_000) {
        while (true) { delay(60_000 - System.currentTimeMillis() % 60_000 + 50); value = System.currentTimeMillis() / 60_000 }
    }
    val now = remember(minute) { java.util.Date(minute * 60_000) }
    val low = Settings.aodLowPower
    val pos by steppedPosition(if (low) 5_000 else 1_000)
    val dur = remember(t.id, Playback.clock) { Playback.duration() }
    val end = com.wetune.shownLength(dur, t.durationMs)
    val tone by produceState(com.wetune.ui.CoverTone.cachedFoot(t.art), t.art) { value = com.wetune.ui.CoverTone.foot(ctx, t.art) }
    val wantLyric = Settings.aodLyrics && !low
    val (hasLyrics, line, english) = sungLine(t, wantLyric)
    val ink = StandbyInk.of(tone?.let { com.wetune.ui2.Accent2.field(it, dark = true).toArgb() }, low)
    val hues = com.wetune.ui2.rememberHues(t.art)
    val s = S(
        t,
        time = remember(minute) { clockParts(android.text.format.DateFormat.getTimeFormat(ctx).format(now)).first },
        date = remember(minute) { android.text.format.DateFormat.format("EEE d MMM", now).toString().uppercase() },
        progress = com.wetune.songFraction(pos, dur),
        el = standbyTime(com.wetune.shownAt(pos, dur, end)), len = com.wetune.ui2.kit.lengthClock(end),
        ink = ink,
        clock = Settings.aodClock,
        lyric = wantLyric && hasLyrics, // a song without synced lyrics closes up as if the line were off
        line = line, low = low,
        english = english, tr = Translate.inline,
        lineInk = ink.line(when (Settings.lyricsSung) { "seek" -> NpLook.mainHue(hues); "best" -> NpLook.accentHue(hues); else -> null }), // Lyrics colour › Main colour, Accent colour
        // shortcut: battery saver is read on entering Standby, a change while in it shows on the next entry
        turns = StandbyPlan.discTurns(Playback.clock.playing, low, remember { ctx.getSystemService(android.os.PowerManager::class.java)?.isPowerSaveMode == true }, com.wetune.ui2.reducedMotion()),
        turnS = StandbyPlan.discTurnS(com.wetune.Tempo.bpm(t.id)),
    )
    // burn-in: a 5 × 5 grid of spots 4 dp apart, a new one each minute
    val shift = Modifier.offset(((minute % 5) - 2).toInt().times(4).dp, (((minute / 5) % 5) - 2).toInt().times(4).dp)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth > maxHeight
        val fw = if (wide) FRAME_H.dp else FRAME_W.dp
        val fh = if (wide) FRAME_W.dp else FRAME_H.dp
        val k = StandbyPlan.fit(maxWidth.value, maxHeight.value)
        val d = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(d.density * k, d.fontScale)) {
            Box(Modifier.align(Alignment.Center).requiredSize(fw, fh).then(shift), contentAlignment = Alignment.Center) {
                when (look) {
                    StandbyLook.Record -> RecordLook(s, wide)
                    StandbyLook.DiscRising -> DiscRisingLook(s, wide)
                    StandbyLook.Tiles -> TilesLook(s, wide)
                    StandbyLook.Poster -> PosterLook(s, wide)
                }
            }
        }
    }
}

// ---- shared pieces ----

@Composable
private fun Tx(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier, align: TextAlign = TextAlign.Start, lines: Int = 1) =
    BasicText(text, modifier, style.copy(color = color, textAlign = align), overflow = TextOverflow.Ellipsis, maxLines = lines)

private fun horizontal(center: Boolean) = if (center) Alignment.CenterHorizontally else Alignment.Start
private fun align(center: Boolean) = if (center) TextAlign.Center else TextAlign.Start

private val Time = Type2.display.copy(fontSize = 53.sp, lineHeight = 57.sp) // a little bigger than Display (2026-12-28, the user)

/** The clock in [Time] over the date in Caption. */
@Composable
private fun Clock(s: S, center: Boolean = false) = Column(horizontalAlignment = horizontal(center), verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Tx(s.time, Time, s.ink.accent)
    Tx(s.date, Type2.caption, s.ink.soft)
}

/** Title over artist. */
@Composable
private fun Song(s: S, center: Boolean = false, modifier: Modifier = Modifier) =
    Column(modifier, horizontalAlignment = horizontal(center), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Tx(s.t.title, Type2.title, s.ink.title, align = align(center))
        Tx(s.t.artist, Type2.secondary, Accent2.softer(s.ink.title), align = align(center))
    }

/** The sung line, as Now Playing's ([NpLine]; 2026-12-28, the user): under the title in size, weight and colour; at most 2 lines, and with Translate its English in [english] under it; their room is kept between lines so nothing moves. */
@Composable
private fun Line(s: S, center: Boolean = false, modifier: Modifier = Modifier, english: Int = 2) {
    val h = with(LocalDensity.current) { rowOf(NpLine) * 2 + if (s.tr) Space2.xs + rowOf(NpEnglish) * english else 0.dp }
    Column(modifier.height(h).wrapContentHeight(Alignment.Top, unbounded = true), verticalArrangement = Arrangement.spacedBy(Space2.xs)) { // swaps at once: Standby is fully still
        s.line?.let { Tx(it, NpLine, s.lineInk, Modifier.fillMaxWidth(), align(center), lines = 2) }
        s.english?.let { Tx(it, NpEnglish, Accent2.softer(s.lineInk), Modifier.fillMaxWidth(), align(center), lines = english) }
    }
}

/** A 2 dp progress line with the times under its ends. */
@Composable
private fun Progress(s: S, modifier: Modifier = Modifier) = Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val p = s.progress
    Box(Modifier.fillMaxWidth().height(2.dp).background(s.ink.track).drawBehind { drawRect(s.ink.accent, size = size.copy(width = size.width * p)) })
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Tx(s.el, Type2.caption, s.ink.soft); Tx(s.len, Type2.caption, s.ink.soft)
    }
}

/** A column of [parts] with the plan's gaps; [content] draws one part. */
@Composable
private fun Stack(look: StandbyLook, wide: Boolean, parts: List<Part>, modifier: Modifier = Modifier, center: Boolean, content: @Composable ColumnScope.(Part) -> Unit) =
    Column(modifier, horizontalAlignment = horizontal(center)) {
        parts.forEachIndexed { i, part ->
            if (i > 0) Spacer(Modifier.height(StandbyPlan.gap(look, wide, parts[i - 1], part).dp))
            content(part)
        }
    }

// ---- 1 · Record: the cover as a still disc, the ring is the progress ----

@Composable
private fun RecordLook(s: S, wide: Boolean) {
    val parts = StandbyPlan.parts(StandbyLook.Record, wide, s.clock, s.lyric)
    val part: @Composable ColumnScope.(Part) -> Unit = { p ->
        when (p) {
            Part.Clock -> Clock(s, center = !wide)
            Part.Art -> Disc(s, 264)
            Part.Song -> Song(s, center = !wide, Modifier.width(400.dp))
            Part.Lyric -> Line(s, center = !wide, Modifier.width(400.dp))
        }
    }
    if (wide) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(56.dp)) {
        Disc(s, 304)
        Stack(StandbyLook.Record, true, parts, Modifier.width(400.dp), center = false, content = part)
    } else Stack(StandbyLook.Record, false, parts, center = true, content = part)
}

/** The cover as a circle of [d] dp inside a 2 dp progress ring 16 dp out, with a 12 dp spindle hole. */
@Composable
private fun Disc(s: S, d: Int) = Box(Modifier.size((d + 32).dp), contentAlignment = Alignment.Center) {
    val p = s.progress
    Canvas(Modifier.fillMaxSize()) {
        val w = 2.dp.toPx()
        val r = size.minDimension / 2 - w / 2
        drawCircle(s.ink.track, r, style = Stroke(w))
        if (p > 0f) drawArc(s.ink.accent, -90f, 360f * p, false, center - Offset(r, r), Size(2 * r, 2 * r), style = Stroke(w, cap = StrokeCap.Round))
    }
    ArtImage(s.t.art, Modifier.size(d.dp), CircleShape, size = d.dp)
    Box(Modifier.size(12.dp).background(Color.Black, CircleShape))
}

// ---- 2 · Disc rising: a disc rising over the progress horizon, more than half of it showing ----

@Composable
private fun DiscRisingLook(s: S, wide: Boolean) {
    val parts = StandbyPlan.parts(StandbyLook.DiscRising, wide, s.clock, s.lyric)
    val part: @Composable ColumnScope.(Part) -> Unit = { p ->
        when (p) {
            Part.Clock -> Clock(s, center = !wide)
            Part.Art -> HalfDisc(s, 320, 384)
            Part.Song -> Song(s, center = !wide, Modifier.width(400.dp))
            Part.Lyric -> Line(s, center = !wide, Modifier.width(400.dp))
        }
    }
    // landscape: disc and line left, text right, both ending on one line
    if (wide) Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(56.dp)) {
        HalfDisc(s, 352, 400)
        Stack(StandbyLook.DiscRising, true, parts, Modifier.width(400.dp), center = false, content = part)
    } else Stack(StandbyLook.DiscRising, false, parts, center = true, content = part)
}

/**
 * The top [StandbyPlan.DISC_SHOWN] of the cover as a [d] dp disc, standing on a [line] dp progress line. It turns once
 * every [S.turnS] s (a whole number of the song's beats, ~20 s) while [S.turns], easing to a stop and back; the angle is
 * read in the draw phase only. While it turns the song's tempo is listened for ([com.wetune.Tempo]).
 */
@Composable
private fun HalfDisc(s: S, d: Int, line: Int) = Column(Modifier.width(line.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    val deg = remember { mutableFloatStateOf(0f) }
    val speed = remember { mutableFloatStateOf(0f) } // 0..1 of full speed, kept so a new run eases on from where the last left off
    // a new tempo (heard, or the next song's) eases in over 2.5 s, never a jump; read in the frame loop only
    val turnS by animateFloatAsState(s.turnS, tween(2500, easing = FastOutSlowInEasing), label = "turn")
    DisposableEffect(s.turns) { com.wetune.Tempo.listening = s.turns; onDispose { com.wetune.Tempo.listening = false } }
    LaunchedEffect(s.turns) {
        val v = Animatable(speed.floatValue)
        launch { v.animateTo(if (s.turns) 1f else 0f, tween(1500, easing = FastOutSlowInEasing)) }
        var last = withFrameNanos { it }
        while (s.turns || v.value > 0f) withFrameNanos { t ->
            speed.floatValue = v.value
            deg.floatValue = (deg.floatValue + v.value * 360f / turnS * (t - last) / 1e9f) % 360f
            last = t
        }
        speed.floatValue = v.value
    }
    Box(Modifier.size(d.dp, (d * StandbyPlan.DISC_SHOWN).dp).clipToBounds()) {
        ArtImage(
            s.t.art, Modifier.wrapContentHeight(Alignment.Top, unbounded = true).size(d.dp).graphicsLayer { rotationZ = deg.floatValue },
            CircleShape, size = d.dp,
        )
    }
    Progress(s, Modifier.fillMaxWidth())
}

// ---- 3 · Tiles: up to four outline tiles ----


private val TILE_MARGIN = 24.dp

@Composable
private fun TilesLook(s: S, wide: Boolean) {
    val rows = StandbyPlan.tiles(wide, s.clock, s.lyric)
    val TileShape = RoundedCornerShape(com.wetune.ui2.Shape2.concentric(com.wetune.ui2.LocalScreenCorner.current, TILE_MARGIN)) // the screen corner − the 24 margin
    val tile = Modifier.border(1.5.dp, s.ink.outline, TileShape).padding(16.dp)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                row.forEach { t ->
                    val sq = if (wide) 240.dp else 210.dp // the cover tile; a tile beside it matches it
                    when (t) {
                        Tile.Cover -> ArtImage(s.t.art, Modifier.size(sq), TileShape, size = sq)
                        Tile.Clock -> Box(Modifier.size(sq).then(tile), contentAlignment = Alignment.BottomStart) { Clock(s) }
                        Tile.Song -> {
                            val m = when {
                                wide -> Modifier.size(440.dp, sq)
                                row.size > 1 -> Modifier.size(sq)
                                else -> Modifier.width(432.dp)
                            }
                            Column(m.then(tile), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                Song(s)
                                if (wide && s.lyric) Line(s, english = 1)
                                if (wide || row.size > 1) Spacer(Modifier.weight(1f))
                                Progress(s, Modifier.fillMaxWidth())
                            }
                        }
                        Tile.Lyric -> Box(Modifier.width(432.dp).then(tile)) { Line(s) }
                    }
                }
            }
        }
    }
}

// ---- 4 · Poster: the cover leads, the clock and date its header ----

@Composable
private fun PosterLook(s: S, wide: Boolean) {
    val parts = StandbyPlan.parts(StandbyLook.Poster, wide, s.clock, s.lyric)
    val header = @Composable { w: Int ->
        Row(Modifier.width(w.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
            Tx(s.time, Time, s.ink.accent, Modifier.alignByBaseline())
            Tx(s.date, Type2.caption, s.ink.soft, Modifier.alignByBaseline())
        }
    }
    if (wide) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(48.dp)) {
        ArtImage(s.t.art, Modifier.size(288.dp), RoundedCornerShape(24.dp), size = 288.dp)
        // a column the cover's height: header at its top, caption at its foot; clock off, the caption centres
        Column(Modifier.size(420.dp, 288.dp), verticalArrangement = if (s.clock) Arrangement.SpaceBetween else Arrangement.Center) {
            if (s.clock) header(420)
            Stack(StandbyLook.Poster, true, parts - Part.Clock, Modifier.width(420.dp), center = false) { p ->
                when (p) {
                    Part.Song -> Column(verticalArrangement = Arrangement.spacedBy(16.dp)) { Song(s); Progress(s, Modifier.fillMaxWidth()) }
                    Part.Lyric -> Line(s, english = 1)
                    else -> {}
                }
            }
        }
    } else Stack(StandbyLook.Poster, false, parts, Modifier.width(384.dp), center = false) { p ->
        when (p) {
            Part.Clock -> header(384)
            Part.Art -> ArtImage(s.t.art, Modifier.size(384.dp), RoundedCornerShape(24.dp), size = 384.dp)
            Part.Song -> Column(verticalArrangement = Arrangement.spacedBy(16.dp)) { Song(s); Progress(s, Modifier.fillMaxWidth()) }
            Part.Lyric -> Line(s)
        }
    }
}

// ---- data ----

/** Whether [t] has synced lyrics, the line being sung now (romanized as everywhere else), and its English ([Translate.inline]). Not fetched when [on] is false. */
@Composable
private fun sungLine(t: Track, on: Boolean): Triple<Boolean, String?, String?> {
    val lines by produceState<List<Lyrics.Line>?>(null, t.id, on) {
        value = if (!on) null else withContext(Dispatchers.IO) { runCatching { Lyrics.fetch(t) }.getOrNull() }
    }
    val synced = remember(lines) { lines?.filter { it.ms >= 0 && it.text.isNotBlank() } }?.takeIf { it.isNotEmpty() } ?: return Triple(false, null, null)
    val tr = translationOf(lines.orEmpty(), Translate.inline) as? Translate.State.Done // of the whole song, as on the Lyrics page: asked for once
    val clock = Playback.clock // a play / pause / seek re-reads the line
    val now by produceState<Lyrics.Line?>(null, synced, clock) {
        while (true) {
            val off = Lyrics.offset(t.id)
            val pos = clock.at(System.nanoTime() / 1_000_000)
            val i = synced.indexOfLast { it.ms - off <= pos }
            value = synced.getOrNull(i)
            if (!clock.playing) break
            val next = synced.getOrNull(i + 1) ?: break
            delay(((next.ms - off - pos) / clock.speed.coerceAtLeast(0.1f)).toLong().coerceAtLeast(50))
        }
    }
    val roman = Settings.lyricsRoman; val keep = Settings.romanKeep
    val japanese = remember(synced) { com.wetune.ui.player.japaneseSong(synced) }
    return Triple(true, remember(now, roman, keep) { now?.text?.let { lyricText(it, japanese) } }, remember(now, tr, lines) { tr?.lines?.getOrNull(lines.orEmpty().indexOfFirst { it === now }) })
}

/** The position, re-read every [stepMs] while playing (and at once on play / pause / seek): still in between. */
@Composable
private fun steppedPosition(stepMs: Long): androidx.compose.runtime.State<Long> {
    val k = Playback.clock
    // a new clock (another song) starts afresh: not one frame of the old spot
    return androidx.compose.runtime.key(k) { produceState(k.at(System.nanoTime() / 1_000_000), stepMs) {
        while (true) {
            value = k.at(System.nanoTime() / 1_000_000)
            if (!k.playing) break
            delay(stepMs)
            Playback.resync() // a drifted clock re-anchors, which restarts this with the fresh one
        }
    } }
}
