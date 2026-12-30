package com.wetune.ui2

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.wetune.DayText
import com.wetune.Days
import com.wetune.Listened
import com.wetune.Playback
import com.wetune.rememberDays
import com.wetune.sources.Track
import com.wetune.ui2.kit.*
import com.wetune.ui2.moments.RecapPick
import com.wetune.ui2.moments.openRecap
import com.wetune.ui2.moments.rememberRecap
import java.time.temporal.TemporalAccessor

/* A month's or year's 10 most played and its Moments (2026-12-27, the user): the two tiles under the calendar, and the 10's page. */

/** "38 min"; null while a song's length isn't known. */
private fun Listened.tenTime(): String? = top10.takeIf { l -> l.all { it.track.durationMs > 0 } }?.let { l -> DayText.heard(l.sumOf { it.track.durationMs }) }

private fun ten(of: TemporalAccessor, sum: Listened) = RecapPick.from(of, sum.top10.size)
/** The 10 [from] ([RecapPick.from]) are what's playing (or paused). */
internal fun playingTen(from: Pair<String, String>) = Playback.current != null && Playback.from == from
internal fun playTen(songs: List<Track>, from: Pair<String, String>) = if (playingTen(from)) Playback.toggle() else Playback.play(songs, 0, from)
private fun playingTen(of: TemporalAccessor, sum: Listened) = playingTen(ten(of, sum))
private fun playTen(of: TemporalAccessor, sum: Listened) = playTen(sum.top10.map { it.track }, ten(of, sum))

@Composable
internal fun RecapTiles(of: TemporalAccessor, days: Days, sum: Listened, onPush: (Route2) -> Unit) {
    val size = (LocalConfiguration.current.screenWidthDp.dp - Space2.gutter * 2 - Space2.m) / 2
    val corner = Shape2.cover(size)
    val running = RecapPick.running(of, days.today)
    val recap = rememberRecap(days, of)
    val openRoom = LocalOpenRoom.current
    val sheets = LocalSheets.current
    Row(Modifier.padding(horizontal = Space2.gutter).padding(top = Space2.m), horizontalArrangement = Arrangement.spacedBy(Space2.m)) {
        val ten = "${sum.top10.size} most played" + if (running) " so far" else ""
        Tile(size, ten, sum.tenTime(), "Open", { onPush(Route2.Ten(of)) }) {
            SleeveArt(remember(sum) { sum.top10.map { it.track.art } }, size, corner)
            PlayCircle(playingTen(of, sum) && Playback.wanted, Modifier.align(Alignment.BottomEnd).padding(Space2.m), size = Space2.touch, label = if (playingTen(of, sum) && Playback.wanted) "Pause" else "Play the ${sum.top10.size}") { playTen(of, sum) }
        }
        val line = if (running) RecapPick.soFar(of) else recap?.let { RecapPick.tileLine(it.size, of) }
        Tile(size, "Moments", line, "Watch", recap?.let { { openRecap(of, running, RecapPick.opens(of, days.today), it, openRoom, sheets) } }) {
            Box(Modifier.fillMaxSize().clip(Shape2.rounded(corner)).background(homeCardFill(false))) {
                // the second moment's cover: the first one's already leads the sleeve beside it
                recap?.let { SquarePicture((it.getOrNull(1) ?: it.first()).track.art, size, Modifier.fillMaxSize()) }
                if (recap != null) Box(Modifier.fillMaxWidth().height(Space2.row).background(TILE_SHADE))
                Row(Modifier.fillMaxWidth().padding(horizontal = Space2.gutter, vertical = Space2.m), horizontalArrangement = Arrangement.spacedBy(Space2.xs)) {
                    repeat(recap?.size ?: 4) { i -> Box(Modifier.weight(1f).height(2.dp).background(if (recap == null) T2.c.separator else if (i == 0) Color.White else Color.White.copy(alpha = 0.4f), Shape2.capsule)) }
                }
            }
        }
    }
}

private val TILE_SHADE = Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.5f), Color.Transparent)) // the segments read on any cover

/** A square with its [title] and [line] under it; the whole of it is [action]. */
@Composable
private fun Tile(size: Dp, title: String, line: String?, action: String, onClick: (() -> Unit)?, content: @Composable BoxScope.() -> Unit) {
    val c = T2.c
    val source = remember { MutableInteractionSource() }
    val k = pressScale(pressedOf(source, null))
    Column(
        Modifier.width(size).graphicsLayer { scaleX = k; scaleY = k }.tap(source, action, true, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = listOfNotNull(title, line).joinToString(", ") },
    ) {
        Box(Modifier.size(size), content = content)
        BasicText(title, Modifier.padding(top = Space2.s).clearAndSetSemantics {}, style = Type2.row.copy(color = c.text, fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
        BasicText(line.orEmpty(), Modifier.clearAndSetSemantics {}, style = Type2.secondary.copy(color = subInk()), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The 10 most played songs of a month or year, as an album. */
@Composable
internal fun TenPage(r: Route2.Ten, list: LazyListState, pad: PaddingValues, onPush: (Route2) -> Unit) {
    val c = T2.c
    val days = rememberDays()
    val sum = days?.get(r.of)
    val more = songMenu()
    DaysChrome(r.key, sum?.face?.track?.art, if (sum != null) ({ onPush(Route2.Share(r.of)) }) else null)
    if (sum == null) return
    val songs = sum.top10.map { it.track }
    val ink = heroInk(rememberFootTint(sum.face.track.art) ?: c.bg)
    LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(bottom = pad.calculateBottomPadding())) {
        item("head") {
            Hero(
                back = { g ->
                    val top = pad.calculateTopPadding()
                    val size = minOf(SLEEVE, (g.w - 32f).dp, maxOf((g.height - HeroGeo.BUTTONS - 58f).dp - Space2.gutter - top, (g.side / 2).dp)) // the room between the title bar and the title
                    SleeveArt(remember(sum) { sum.top10.map { it.track.art } }, size, Shape2.cover(size), Modifier.align(Alignment.TopCenter).padding(top = top))
                },
                text = {
                    HeroTitle(RecapPick.name(r.of), Type2.hero, Modifier.padding(horizontal = Space2.gutter).semantics { heading() }, ink)
                    val what = "${songs.size} most played" + if (RecapPick.running(r.of, days.today)) " so far" else ""
                    BasicText(listOfNotNull(what, sum.tenTime()).joinToString(" · "), Modifier.padding(horizontal = Space2.gutter), style = Type2.secondary.copy(color = subInk(ink)), maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
            ) {
                Row(Modifier.fillMaxWidth().padding(horizontal = Space2.gutter), horizontalArrangement = Arrangement.spacedBy(Space2.m)) {
                    PlayButton(playingTen(r.of, sum) && Playback.wanted, Modifier.weight(1f)) { playTen(r.of, sum) }
                    PillButton(Icons2.Shuffle, "Shuffle", Modifier.weight(1f)) { Playback.play(songs.shuffled(), 0, ten(r.of, sum)) }
                }
            }
            Spacer(Modifier.height(Space2.l))
        }
        itemsIndexed(sum.top10, key = { _, p -> p.track.id }) { i, p ->
            PlayedRow(p.track, DayText.plays(p.plays), { more(p.track) }, rank = i + 1) { Playback.play(songs, i, ten(r.of, sum)) }
        }
    }
}

private val SLEEVE = 300.dp
