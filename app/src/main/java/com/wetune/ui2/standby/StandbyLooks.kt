package com.wetune.ui2.standby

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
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
import com.wetune.Lyrics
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
import kotlinx.coroutines.withContext

/** What every look shows. */
private class S(
    val t: Track, val time: String, val date: String, val progress: Float, val el: String, val len: String,
    val ink: StandbyInk, val clock: Boolean, val lyric: Boolean, val line: String?, val low: Boolean,
)

// the board's frames (480 × 1067 dp, the test phone at 0.96), scaled to fit this screen
private const val FRAME_W = 480
private const val FRAME_H = 1067

/**
 * Standby's screen: the chosen look on pure black, still (no spin, no glide; the progress steps once a second, Low power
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
    val tone by produceState(com.wetune.ui.CoverTone.cached(t.art), t.art) { value = com.wetune.ui.CoverTone.of(ctx, t.art) }
    val wantLyric = Settings.aodLyrics && !low
    val (hasLyrics, line) = sungLine(t, wantLyric)
    val s = S(
        t,
        time = remember(minute) { clockParts(android.text.format.DateFormat.getTimeFormat(ctx).format(now)).first },
        date = remember(minute) { android.text.format.DateFormat.format("EEE d MMM", now).toString().uppercase() },
        progress = if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f,
        el = standbyTime(pos), len = standbyTime(dur),
        ink = StandbyInk.of(tone, low),
        clock = Settings.aodClock,
        lyric = wantLyric && hasLyrics, // a song without synced lyrics closes up as if the line were off
        line = line, low = low,
    )
    // burn-in: a 5 × 5 grid of spots 4 dp apart, a new one each minute
    val shift = Modifier.offset(((minute % 5) - 2).toInt().times(4).dp, (((minute / 5) % 5) - 2).toInt().times(4).dp)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth > maxHeight
        val fw = if (wide) FRAME_H.dp else FRAME_W.dp
        val fh = if (wide) FRAME_W.dp else FRAME_H.dp
        val k = minOf(maxWidth / fw, maxHeight / fh)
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

/** The clock in Display over the date in Caption. */
@Composable
private fun Clock(s: S, center: Boolean = false) = Column(horizontalAlignment = horizontal(center), verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Tx(s.time, Type2.display, s.ink.accent)
    Tx(s.date, Type2.caption, s.ink.soft)
}

/** Title over artist. */
@Composable
private fun Song(s: S, center: Boolean = false, modifier: Modifier = Modifier) =
    Column(modifier, horizontalAlignment = horizontal(center), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Tx(s.t.title, Type2.title, s.ink.title, align = align(center))
        Tx(s.t.artist, Type2.secondary, s.ink.soft, align = align(center))
    }

/** The sung line, at most 2 lines; its 2-line room is kept between lines so nothing moves. */
@Composable
private fun Line(s: S, center: Boolean = false, modifier: Modifier = Modifier) {
    val h = with(LocalDensity.current) { (Type2.title.lineHeight * 2).toDp() }
    Box(modifier.height(h)) { // swaps at once: Standby is fully still
        val l = s.line
        if (l != null) Tx(l, Type2.title, s.ink.accent, Modifier.fillMaxWidth(), align(center), lines = 2)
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

// ---- 2 · Disc rising: a half disc on the progress horizon ----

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

/** The top half of the cover as a [d] dp disc, standing on a [line] dp progress line. */
@Composable
private fun HalfDisc(s: S, d: Int, line: Int) = Column(Modifier.width(line.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Box(Modifier.size(d.dp, (d / 2).dp).clipToBounds()) {
        ArtImage(s.t.art, Modifier.wrapContentHeight(Alignment.Top, unbounded = true).size(d.dp), CircleShape, size = d.dp)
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
                                if (wide && s.lyric) Line(s)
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
            Tx(s.time, Type2.display, s.ink.accent, Modifier.alignByBaseline())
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
                    Part.Lyric -> Line(s)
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

/** Whether [t] has synced lyrics, and the line being sung now (romanized as everywhere else). Not fetched when [on] is false. */
@Composable
private fun sungLine(t: Track, on: Boolean): Pair<Boolean, String?> {
    val lines by produceState<List<Lyrics.Line>?>(null, t.id, on) {
        value = if (!on) null else withContext(Dispatchers.IO) { runCatching { Lyrics.fetch(t) }.getOrNull() }
    }
    val synced = lines?.filter { it.ms >= 0 && it.text.isNotBlank() }?.takeIf { it.isNotEmpty() } ?: return false to null
    val clock = Playback.clock // a play / pause / seek re-reads the line
    val text by produceState<String?>(null, synced, clock) {
        while (true) {
            val off = Lyrics.offset(t.id)
            val pos = clock.at(System.nanoTime() / 1_000_000)
            val i = synced.indexOfLast { it.ms - off <= pos }
            value = synced.getOrNull(i)?.text
            if (!clock.playing) break
            val next = synced.getOrNull(i + 1) ?: break
            delay(((next.ms - off - pos) / clock.speed.coerceAtLeast(0.1f)).toLong().coerceAtLeast(50))
        }
    }
    val roman = Settings.lyricsRoman; val keep = Settings.romanKeep
    return true to remember(text, roman, keep) { text?.let(::lyricText) }
}

/** The position, re-read every [stepMs] while playing (and at once on play / pause / seek): still in between. */
@Composable
private fun steppedPosition(stepMs: Long): androidx.compose.runtime.State<Long> {
    val k = Playback.clock
    return produceState(k.at(System.nanoTime() / 1_000_000), k, stepMs) {
        while (true) {
            value = k.at(System.nanoTime() / 1_000_000)
            if (!k.playing) break
            delay(stepMs)
            Playback.resync() // a drifted clock re-anchors, which restarts this with the fresh one
        }
    }
}
