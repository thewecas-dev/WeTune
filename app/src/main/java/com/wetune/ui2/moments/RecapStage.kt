package com.wetune.ui2.moments

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.wetune.DayText
import com.wetune.Playback
import com.wetune.ui2.*
import com.wetune.ui2.kit.*
import com.wetune.youtube.isVideoArt
import kotlin.math.ceil

/** What a month's or year's moment shows ([Scene]) over its song's blurred cover, between the header ([top]) and the bar ([bottom]). All of it still. */
@Composable
internal fun SceneStage(m: Moment, s: Scene, tone: MomentTone, top: Dp, bottom: Dp) = Box(Modifier.fillMaxSize().clipToBounds().background(tone.field)) {
    BlurField(m.track.art, tone.field)
    Box(Modifier.matchParentSize().background(Shade))
    if (top == 0.dp || bottom == 0.dp) return@Box // the header and the bar not measured yet: laid out once, in the room there is
    val free = Modifier.fillMaxSize().padding(top = top, bottom = bottom)
    val side = free.padding(horizontal = Space2.gutter)
    when (s) {
        is Scene.Song -> Column(side, verticalArrangement = Arrangement.spacedBy(Space2.xl)) {
            BigCover(m.track.art, Modifier.weight(1f).fillMaxWidth())
            Column(Modifier.padding(bottom = Space2.gutter)) { Say(s.title, s.line); Bars(s) }
        }
        is Scene.Artist -> Column(free) {
            if (s.arts.size >= WALL_MIN) Wall(s.arts, Modifier.weight(1f).fillMaxWidth())
            else BigCover(s.arts.firstOrNull() ?: s.photo, Modifier.weight(1f).fillMaxWidth().padding(horizontal = Space2.gutter))
            Say(s.name, s.line, Modifier.padding(start = Space2.gutter, end = Space2.gutter, top = Space2.gutter, bottom = Space2.s))
        }
        is Scene.Day -> DayCovers(s, side)
        is Scene.Months -> MonthSongs(s, side)
        is Scene.End -> EndSleeve(s, side, Space2.xl)
    }
}

/** The end: the time heard over the 10 most played, [gap] apart. */
@Composable
internal fun EndSleeve(s: Scene.End, modifier: Modifier, gap: Dp) = BoxWithConstraints(modifier) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(gap, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
        Say(s.title, s.line, Modifier.fillMaxWidth())
        SleeveArt(remember(s) { s.ten.map { it.art } }, minOf(this@BoxWithConstraints.maxWidth, (this@BoxWithConstraints.maxHeight - SAY - gap).coerceAtLeast(0.dp)), sceneCorner())
    }
}

private val SAY = 84.dp // [Say]'s two lines, and a second line of the smaller one
internal const val WALL_MIN = 4 // covers: fewer would stand beside themselves

@Composable
private fun sceneCorner(): Dp = Shape2.card(LocalScreenCorner.current)

/** A scene's big line and the one under it. */
@Composable
internal fun Say(title: String, line: String, modifier: Modifier = Modifier) = Column(modifier.semantics(mergeDescendants = true) { heading() }) {
    BasicText(title, style = Type2.hero.copy(color = Dark2.text), maxLines = 2, overflow = TextOverflow.Ellipsis)
    BasicText(line, Modifier.padding(top = Space2.xs), style = Type2.row.copy(color = Accent2.softer(Dark2.text)), maxLines = 2, overflow = TextOverflow.Ellipsis)
}

/** The cover as big as the room allows; a video's picture whole, 16:9. */
@Composable
internal fun BigCover(art: String?, modifier: Modifier, corner: Dp = sceneCorner()) = BoxWithConstraints(modifier.clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
    val ratio = if (isVideoArt(art)) 9f / 16f else 1f
    val w = minOf(maxWidth, maxHeight / ratio)
    ArtImage(art, Modifier.size(w, w * ratio), corner)
}

/** The song's plays, a bar a day (or a month): white where it was the most played. */
@Composable
internal fun Bars(s: Scene.Song, high: Dp = BARS, soft: Color = Dark2.text2) {
    val most = remember(s) { s.bars.maxOf { it.plays }.coerceAtLeast(1) }
    Column(Modifier.clearAndSetSemantics {}) { // the line above says it
        Spacer(Modifier.padding(top = Space2.l, bottom = Space2.s).fillMaxWidth().height(high).drawBehind {
            val gap = Space2.xs.toPx()
            val w = (size.width - gap * (s.bars.size - 1)) / s.bars.size
            val least = Space2.xs.toPx()
            val r = CornerRadius(minOf(w / 2, least))
            s.bars.forEachIndexed { i, b ->
                val h = maxOf(least, size.height * b.plays / most)
                drawRoundRect(if (b.top) Dark2.text else Color.White.copy(alpha = if (b.plays > 0) 0.42f else 0.14f), Offset(i * (w + gap), size.height - h), Size(w, h), r)
            }
        })
        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            listOf(s.from, s.to).forEach { BasicText(it, style = Type2.secondary.copy(color = soft)) }
        }
    }
}

private val BARS = 144.dp

/** The artist's covers from the month, three columns past both edges, fading out above and below; a video's stays 16:9. */
@Composable
internal fun Wall(arts: List<String>, modifier: Modifier, mask: Brush = WallMask) = BoxWithConstraints(
    modifier.clearAndSetSemantics {}.clipToBounds().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent { drawContent(); drawRect(mask, blendMode = BlendMode.DstIn) },
) {
    val w = (maxWidth + WALL_OUT * 2 - Space2.m * 2) / 3
    repeat(3) { c ->
        Column(Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).offset(x = (w + Space2.m) * c - WALL_OUT, y = -w * WALL_UP[c]), verticalArrangement = Arrangement.spacedBy(Space2.m)) {
            var filled = -w * WALL_UP[c]
            var i = c * 2 // two on in the next column: no cover stands beside itself
            while (filled < this@BoxWithConstraints.maxHeight) {
                val art = arts[i++ % arts.size]
                val h = if (isVideoArt(art)) w * 9 / 16 else w
                ArtImage(art, Modifier.size(w, h), Shape2.cover(h))
                filled += h + Space2.m
            }
        }
    }
}

private val WALL_OUT = 20.dp
private val WALL_UP = listOf(0.23f, 0.67f, 0.02f) // each column starts higher or lower, of a cover's side
private val WallMask = Brush.verticalGradient(0f to Color.Transparent, 0.12f to Color.Black, 0.74f to Color.Black, 1f to Color.Transparent)

/** Every play of the day as its cover, in order, by part of the day; as many plays as there may be, one drawing for them all. */
@Composable
internal fun DayCovers(s: Scene.Day, modifier: Modifier, soft: Color = Dark2.text2) = BoxWithConstraints(modifier.clipToBounds()) {
    val g = remember(s, maxWidth, maxHeight) {
        RecapPick.grid(s.parts.map { it.second.size }, maxWidth.value, (maxHeight - SAY - Space2.l).value, Space2.xs.value, DAY_LABEL.value, Space2.l.value)
    }
    val cell = (maxWidth - Space2.xs * (g.cols - 1)) / g.cols
    val plays = s.parts.sumOf { it.second.size }
    val covers = rememberMiniCovers(s, remember(s) { s.parts.flatMap { it.second }.filterNotNull().distinct() }, cell)
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space2.l, Alignment.CenterVertically)) {
        Say(s.title, RecapPick.dayLine(s.time, plays, g.shown.sum() == plays))
        s.parts.forEachIndexed { p, (name, arts) ->
            val n = g.shown[p]
            Column(Modifier.semantics(mergeDescendants = true) { contentDescription = "$name, ${DayText.plays(arts.size)}" }) {
                BasicText(name, Modifier.height(DAY_LABEL).clearAndSetSemantics {}, style = Type2.secondary.copy(color = soft), maxLines = 1)
                Spacer(Modifier.fillMaxWidth().height(cell * ceil(n / g.cols.toFloat()).toInt() + Space2.xs * (ceil(n / g.cols.toFloat()).toInt() - 1)).drawBehind {
                    val step = (cell + Space2.xs).toPx(); val side = cell.roundToPx().toFloat()
                    val r = CornerRadius(Shape2.cover(cell).toPx())
                    repeat(n) { i ->
                        val at = Offset((i % g.cols * step).toInt().toFloat(), (i / g.cols * step).toInt().toFloat())
                        val b = arts[i]?.let { covers[it] }
                        if (b != null) drawImage(b, at) else drawRoundRect(Dark2.fill, at, Size(side, side), r)
                    }
                })
            }
        }
    }
}

private val DAY_LABEL = 26.dp // a part's name and the gap under it

/** A year: one song for each month with music, its cover and the month's name. */
@Composable
internal fun MonthSongs(s: Scene.Months, modifier: Modifier, cols: Int = 3) = BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
    val rows = s.songs.chunked(cols)
    val cell = minOf((maxWidth - Space2.m * (cols - 1)) / cols, (maxHeight + Space2.gutter) / rows.size - Space2.l - Space2.gutter).coerceAtLeast(Space2.touch)
    Column(verticalArrangement = Arrangement.spacedBy(Space2.gutter)) {
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(Space2.m)) {
                row.forEach { (month, t) ->
                    Column(Modifier.width(cell).semantics(mergeDescendants = true) { contentDescription = "$month, ${DayText.title(t)}" }) {
                        SquarePicture(t.art, cell, Modifier.size(cell).clip(Shape2.rounded(Shape2.cover(cell))))
                        BasicText(month, Modifier.padding(top = Space2.xs).clearAndSetSemantics {}, style = Type2.row.copy(color = Dark2.text), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/** Next and previous for TalkBack, which has no thirds of the screen to tap. */
internal fun Modifier.sceneActions(next: () -> Unit, prev: () -> Unit): Modifier = semantics {
    customActions = listOf(CustomAccessibilityAction("Next") { next(); true }, CustomAccessibilityAction("Previous") { prev(); true })
}

/** The last moment's foot, in the bar's place: the 10, or the calendar. */
@Composable
internal fun EndButtons(songs: Int, onPlay: () -> Unit, onDays: () -> Unit) = Row(Modifier.fillMaxWidth().height(BarGeometry.height(true, song = true).dp), horizontalArrangement = Arrangement.spacedBy(Space2.m), verticalAlignment = Alignment.CenterVertically) {
    CompositionLocalProvider(LocalFrostTint provides { null }) { PlayButton(false, Modifier.weight(1f), label = "Play the $songs", onClick = onPlay) } // plain white: the scene has colour enough
    PillButton(Icons2.Chevron, "See your days", Modifier.weight(1f), onClick = onDays)
}

/** Home's card for a month or year, finished or so far (2026-12-27, the user: the first Moments card): the sleeve on the top song's colours. [onPlay]: its Play, the 10 most played; the rest of the card opens its moments. */
@Composable
internal fun RecapCard(ready: Ready, shape: androidx.compose.ui.graphics.Shape, onPlay: (Scene.End) -> Unit, onOpen: () -> Unit) = Theme2(dark = true) {
    val first = ready.list.first()
    val end = ready.list.last().scene as Scene.End
    val tone = rememberMomentTone(first.track.art)
    val title = RecapPick.cardTitle(ready.of, ready.running); val line = RecapPick.cardLine(ready.list.size, ready.of)
    val c = T2.c
    BoxWithConstraints(
        Modifier.fillMaxSize().clip(shape).background(tone.field).tap(remember { MutableInteractionSource() }, "Open", true, onClick = onOpen)
            .semantics { contentDescription = "$title. $line" },
    ) {
        BlurField(first.track.art, tone.field)
        val pad = MomentsGeo.PAD.dp
        SleeveArt(remember(end) { end.ten.map { it.art } }, maxWidth - pad * 2, Shape2.concentric(Shape2.card(LocalScreenCorner.current), pad), Modifier.padding(pad))
        Row(Modifier.align(Alignment.BottomCenter).padding(pad).fillMaxWidth().height(MomentsGeo.ROW.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = MomentsGeo.GAP.dp).clearAndSetSemantics {}) { // the card says it
                BasicText(title, style = MiniSizes.TITLE.copy(color = c.text, fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                BasicText(line, style = MiniSizes.ARTIST.copy(color = subInk()), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val playing = playingTen(end.from) && Playback.wanted
            Box(Modifier.size(Space2.touch), contentAlignment = Alignment.Center) {
                Box(Modifier.size(MomentsGeo.BTN.dp).pane(null, (MomentsGeo.BTN / 2).dp))
                IconButton2(if (playing) Icons2.Pause else Icons2.Play, if (playing) "Pause" else "Play the ${end.ten.size}", size = MomentsGeo.BTN_ICON.dp) { onPlay(end) }
            }
        }
    }
}

/** A card's Play: its 10, nothing opens. A moment's sound still on lets go first, without the music it paused coming back under them. */
internal fun playRecap(end: Scene.End) {
    MomentsAudio.played()
    MomentsSound.stop()
    playTen(end.ten, end.from)
}
