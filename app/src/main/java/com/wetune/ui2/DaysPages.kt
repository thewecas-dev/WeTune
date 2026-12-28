package com.wetune.ui2

import android.graphics.Bitmap
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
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
import com.wetune.youtube.isVideoArt
import com.wetune.youtube.tinyArt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Year
import java.time.YearMonth
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import java.util.Locale

/*
 * "Your days" (2026-12-27, board B): the song you played most each day, as a week in the You sheet, a month's calendar,
 * a day's sheet and a year. The sums are Days.kt, the picture to share DayShare.kt.
 */

/** The phone's first day of the week. */
@Composable
internal fun weekStart(): DayOfWeek { val l = LocalConfiguration.current.locales[0]; return remember(l) { WeekFields.of(l).firstDayOfWeek } }

/** A cover in a [size] square; a video's picture whole in the middle of it, never cropped square. */
@Composable
private fun SquareArt(url: String?, size: Dp, corner: Dp) = Box(Modifier.size(size), contentAlignment = Alignment.Center) {
    if (isVideoArt(url)) (size * 9 / 16).let { h -> ArtImage(url, Modifier.size(size, h), Shape2.cover(h)) }
    else ArtImage(url, Modifier.size(size), corner, size = size)
}

/** A day in a calendar: its song's cover; music that day not played: a faint square; a day not counted (before the recording, or to come): bare. */
@Composable
private fun DayTile(day: Listened?, counted: Boolean, size: Dp) {
    val r = Shape2.cover(size)
    val art = day?.face?.track?.art
    if (day != null) SquareArt(remember(art) { art?.let { tinyArt(it) ?: it } }, size, r)
    else Box(Modifier.size(size).then(if (counted) Modifier.background(homeCardFill(false), Shape2.rounded(r)) else Modifier))
}

/** The You sheet's card: the last seven days; opens the month. */
@Composable
internal fun DaysCard(modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = T2.c
    val days = rememberDays()
    val today = days?.today ?: LocalDate.now()
    val source = remember { MutableInteractionSource() }
    val down = pressedOf(source, null)
    val k = pressScale(down)
    Column(
        modifier.fillMaxWidth().graphicsLayer { scaleX = k; scaleY = k }.frostButton(Shape2.rounded(SheetDims.inner(LocalScreenCorner.current)), down)
            .tap(source, "Open your days", true, onClick = onClick).padding(Space2.gutter),
        verticalArrangement = Arrangement.spacedBy(Space2.m),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                BasicText("Your days", style = Type2.row.copy(color = c.text, fontWeight = FontWeight.SemiBold))
                BasicText("The song you played most, each day", style = Type2.secondary.copy(color = c.text2), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon2(Icons2.Chevron, c.text3, Ctl.SMALL)
        }
        BoxWithConstraints(Modifier.fillMaxWidth().clearAndSetSemantics {}) {
            val size = (maxWidth - Space2.xs * 6) / 7
            Row(horizontalArrangement = Arrangement.spacedBy(Space2.xs)) {
                for (d in (6L downTo 0L).map(today::minusDays)) Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space2.xs)) {
                    DayTile(days?.day?.get(d), true, size)
                    BasicText("${d.dayOfMonth}", style = Type2.caption.copy(color = c.text2))
                }
            }
        }
    }
}

/** What a page of days asks of the shell: [art]'s wash and colour, and Share in the title bar once there's something to share. */
@Composable
internal fun DaysChrome(key: String, art: String?, onShare: (() -> Unit)?) {
    val tint = rememberPageTint(art)
    DisposableEffect(key, art, tint) {
        if (art != null) Chrome2.wash[key] = art else Chrome2.wash.remove(key)
        if (art != null && tint != null) Chrome2.tint[key] = tint else if (art == null) Chrome2.tint.remove(key)
        onDispose { }
    }
    DisposableEffect(key, onShare != null) {
        if (onShare != null) Chrome2.more[key] = ChromeAction(Icons2.Share, "Share", onShare) else Chrome2.more.remove(key)
        onDispose { }
    }
    DisposableEffect(key) { onDispose { Chrome2.wash.remove(key); Chrome2.tint.remove(key); Chrome2.more.remove(key) } }
}

/** A month: its calendar, then its songs. */
@Composable
internal fun MonthPage(r: Route2.Month, list: LazyListState, pad: PaddingValues, onPush: (Route2) -> Unit) {
    val days = rememberDays()
    val m = r.at
    val sum = days?.get(m)
    val sheets = LocalSheets.current
    val more = songMenu()
    DaysChrome(r.key, sum?.face?.track?.art, if (sum != null) ({ onPush(Route2.Share(r.at)) }) else null)
    // the year's link sits in the title bar's row but belongs to the page, so it scrolls away with it
    val bar = Ctl.BAR + Space2.s
    LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(top = pad.calculateTopPadding() - bar, bottom = pad.calculateBottomPadding())) {
        item("head") {
            Box(Modifier.fillMaxWidth().height(bar).padding(bottom = Space2.s, end = Space2.gutter + Ctl.CIRCLE), contentAlignment = Alignment.CenterEnd) { YearLink(m.year) { onPush(Route2.Year(Year.of(m.year))) } }
            SpanHead(DayText.name(m), days?.line(m), "month", days?.counted(m.minusMonths(1)) == true, days?.counted(m.plusMonths(1)) == true) { r.at = m.plusMonths(it) }
        }
        item("days") { MonthGrid(m, days) { d, day -> sheets?.show { DaySheet(d, day) { onPush(Route2.Share(d)) } } } }
        if (sum != null) underCalendar(m, days, sum, onPush, more)
    }
}

@Composable
private fun YearLink(year: Int, onClick: () -> Unit) {
    val c = T2.c
    Row(Modifier.height(Space2.touch).tap(remember { MutableInteractionSource() }, "Open the year", true, onClick = onClick).padding(start = Space2.gutter, end = Space2.m), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space2.xs)) {
        BasicText("$year", style = PlayLabel.copy(color = c.text))
        Icon2(Icons2.Chevron, c.text, Ctl.TINY)
    }
}

/** Long-press on a song: its sheet. */
@Composable
internal fun songMenu(): (Track) -> Unit {
    val sheets = LocalSheets.current
    val open = LocalOpenCard.current
    return { t -> sheets?.show { SongSheet(t, open = open) } }
}

/** What stands under a month's or a year's calendar ([of]): the 10 most played and Moments; with too few songs for those, the songs and how many are missing. */
private fun LazyListScope.underCalendar(of: java.time.temporal.TemporalAccessor, days: Days, sum: Listened, onPush: (Route2) -> Unit, more: (Track) -> Unit) {
    val missing = RecapPick.missing(of, sum.songs.size) ?: return item("recap") { RecapTiles(of, days, sum, onPush) }
    val name = DayText.name(of)
    val songs = sum.songs.map { it.track }
    item("played") { SectionHeader("Played in $name", Modifier.padding(top = Space2.m), action = null) }
    if (RecapPick.running(of, days.today)) item("missing") { BasicText(missing, Modifier.padding(horizontal = Space2.gutter).padding(bottom = Space2.s), style = Type2.secondary.copy(color = T2.c.text2)) }
    itemsIndexed(sum.songs, key = { _, p -> "p:${p.track.id}" }) { i, p ->
        PlayedRow(p.track, DayText.plays(p.plays), { more(p.track) }) { Playback.play(songs, i, "Playlist" to "Played in $name") }
    }
}

/** A month's or year's name, what it adds up to, and the [unit]s beside it ([onStep]: -1 or 1). */
@Composable
private fun SpanHead(name: String, line: String?, unit: String, before: Boolean, after: Boolean, onStep: (Long) -> Unit) {
    val c = T2.c
    Row(Modifier.fillMaxWidth().padding(start = Space2.gutter, end = Space2.xs, bottom = Space2.m), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            BasicText(name, Modifier.titleWatch().semantics { heading() }, style = Type2.hero.copy(color = c.text), maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicText(line.orEmpty(), style = Type2.secondary.copy(color = c.text2), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        IconButton2(Icons2.Back, "Previous $unit", enabled = before) { onStep(-1) }
        IconButton2(Icons2.Chevron, "Next $unit", enabled = after) { onStep(1) }
    }
}

@Composable
private fun MonthGrid(m: YearMonth, days: Days?, onDay: (LocalDate, Listened) -> Unit) {
    val c = T2.c
    val start = weekStart()
    val size = (LocalConfiguration.current.screenWidthDp.dp - Space2.gutter * 2 - Space2.xs * 6) / 7
    val lead = Days.lead(m, start)
    Column(Modifier.padding(horizontal = Space2.gutter), verticalArrangement = Arrangement.spacedBy(Space2.xs)) {
        Row(Modifier.clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(Space2.xs)) {
            for (i in 0L..6L) Box(Modifier.width(size).padding(bottom = Space2.xs), contentAlignment = Alignment.Center) {
                BasicText(start.plus(i).getDisplayName(TextStyle.NARROW, Locale.ENGLISH), style = Type2.caption.copy(color = c.text3))
            }
        }
        repeat(Days.weeks(m, start)) { w ->
            Row(horizontalArrangement = Arrangement.spacedBy(Space2.xs)) {
                for (i in 0..6) {
                    val n = w * 7 + i - lead + 1
                    if (n in 1..m.lengthOfMonth()) key(n) { DayCell(m.atDay(n), days, size, onDay) } else Spacer(Modifier.width(size))
                }
            }
        }
    }
}

@Composable
private fun DayCell(d: LocalDate, days: Days?, size: Dp, onDay: (LocalDate, Listened) -> Unit) {
    val c = T2.c
    val day = days?.day?.get(d)
    val counted = days?.counted(d) == true
    val source = remember { MutableInteractionSource() }
    val k = pressScale(pressedOf(source, null))
    val says = DayText.day(d) + if (day == null) ", nothing played" else ", ${DayText.title(day.face.track)}, ${DayText.plays(day.face.plays)}"
    Column(
        Modifier.width(size).graphicsLayer { scaleX = k; scaleY = k }.tap(source, "Open the day", true, onClick = day?.let { { onDay(d, it) } })
            .then(if (counted) Modifier.semantics(mergeDescendants = true) { contentDescription = says } else Modifier),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        DayTile(day, counted, size)
        BasicText("${d.dayOfMonth}", Modifier.padding(vertical = 2.dp).clearAndSetSemantics {}, style = Type2.caption.copy(color = if (counted) c.text2 else c.text3))
    }
}

/** A song: its [rank] in a list of the most played, its cover, and [note] at the end (its plays, or the time it was played). */
@Composable
internal fun PlayedRow(t: Track, note: String, onMore: (() -> Unit)? = null, rank: Int? = null, onClick: () -> Unit) {
    val title = DayText.title(t)
    Row2(title, onLongClick = onMore, onClick = onClick) {
        if (rank != null) BasicText("$rank", Modifier.widthIn(min = Space2.gutter), style = Type2.secondary.copy(color = T2.c.text2, fontFeatureSettings = "tnum"), maxLines = 1)
        SquareArt(t.art, RowDims.ART, RowDims.ART_CORNER)
        RowText(title, t.artistLine.ifBlank { null })
        BasicText(note, Modifier.padding(end = Space2.m), style = Type2.secondary.copy(color = T2.c.text2, fontFeatureSettings = "tnum"), maxLines = 1)
    }
}

/** A day: its song, what it adds up to, and everything played, in order. */
@Composable
private fun SheetScope.DaySheet(d: LocalDate, day: Listened, onShare: () -> Unit) {
    val c = T2.c
    val top = day.face
    val h24 = android.text.format.DateFormat.is24HourFormat(LocalContext.current)
    val songs = day.inOrder
    val from = "Playlist" to DayText.full(d)
    tintFrom(top.track.art)
    Row(Modifier.padding(horizontal = SheetDims.INSET), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space2.gutter)) {
        SquareArt(top.track.art, SheetDims.HEADER_ART, SheetDims.inner(LocalScreenCorner.current))
        Column(Modifier.weight(1f)) {
            BasicText(DayText.day(d), Modifier.semantics { heading() }, style = Type2.title.copy(color = c.text), maxLines = 2, overflow = TextOverflow.Ellipsis)
            BasicText("${DayText.heard(day.ms)} · ${DayText.plays(day.listens.size)}", style = Type2.secondary.copy(color = c.text2))
            BasicText("${DayText.title(top.track)}, ${DayText.times(top.plays)}", style = Type2.secondary.copy(color = c.text2), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = SheetDims.INSET).padding(top = Space2.gutter, bottom = Space2.s), horizontalArrangement = Arrangement.spacedBy(Space2.m)) {
        PlayButton(false, Modifier.weight(1f), label = "Play this day") { Playback.play(day.fromFace, 0, from) }
        PillButton(Icons2.Share, "Share", Modifier.weight(1f)) { openPage(onShare) }
    }
    LazyColumn { items(day.listens) { l -> PlayedRow(l.track, DayText.time(l.local, h24)) { Playback.play(songs, songs.indexOfFirst { it.id == l.track.id }, from) } } }
}

/** A year: its twelve months small, every day's cover in each, then its songs. */
@Composable
internal fun YearPage(r: Route2.Year, list: LazyListState, pad: PaddingValues, onPush: (Route2) -> Unit) {
    val days = rememberDays()
    val y = r.at
    val sum = days?.get(y)
    val more = songMenu()
    DaysChrome(r.key, sum?.face?.track?.art, if (sum != null) ({ onPush(Route2.Share(r.at)) }) else null)
    val width = (LocalConfiguration.current.screenWidthDp.dp - Space2.gutter * 2 - Space2.m * 3) / 4
    val cell = (width - MINI_GAP * 6) / 7
    val covers = rememberMiniCovers(y, remember(days, y) { days?.arts(y).orEmpty() }, cell)
    LazyColumn(Modifier.fillMaxSize(), list, pad) {
        item("head") { SpanHead("$y", days?.line(y), "year", days?.counted(y.minusYears(1)) == true, days?.counted(y.plusYears(1)) == true) { r.at = y.plusYears(it) } }
        items((1..12).chunked(4), key = { "q:${it.first()}" }) { row ->
            Row(Modifier.padding(horizontal = Space2.gutter).padding(bottom = Space2.m), horizontalArrangement = Arrangement.spacedBy(Space2.m)) {
                row.forEach { n -> MiniMonth(y.atMonth(n), days, covers, width, cell) { onPush(Route2.Month(y.atMonth(n))) } }
            }
        }
        if (sum != null) underCalendar(y, days, sum, onPush, more)
    }
}

private val MINI_GAP = 2.dp

/**
 * [arts], [of] a year (or a long day in Moments), each once, as squares of [cell] with their corners already cut. One drawing per month reads them, so the
 * page is twelve things to lay out and scroll, not 365 pictures. What failed is asked for again when the phone is back online.
 */
@Composable
internal fun rememberMiniCovers(of: Any, arts: List<String>, cell: Dp): Map<String, ImageBitmap> {
    val px = with(LocalDensity.current) { cell.roundToPx() }
    val corner = with(LocalDensity.current) { Shape2.cover(cell).toPx() }
    val ctx = LocalContext.current
    val online = rememberOnline()
    val out = remember(of, px) { mutableStateMapOf<String, ImageBitmap>() }
    LaunchedEffect(arts, of, px, online) {
        eachCover(ctx, arts.filter { it !in out }, px) { art, b ->
            val tile = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
            android.graphics.Canvas(tile).cover(b, 0f, 0f, px.toFloat(), corner, isVideoArt(art))
            out[art] = tile.asImageBitmap()
        }
    }
    return out
}

/** The covers of a day, or of each day of a month or year, each once. */
internal fun Days.arts(of: java.time.temporal.TemporalAccessor): List<String> = when (of) {
    is LocalDate -> listOfNotNull(day[of])
    is YearMonth -> day.filterKeys { YearMonth.from(it) == of }.values
    else -> day.filterKeys { Year.from(it) == of }.values
}.mapNotNull { it.face.track.art }.distinct()

/** Loads [arts] about [px] across, a few at a time; [got] runs off the main thread for each that came. */
internal suspend fun eachCover(ctx: android.content.Context, arts: Collection<String>, px: Int, got: (String, Bitmap) -> Unit) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
    coroutineScope {
        val gate = Semaphore(8)
        arts.forEach { a -> launch { gate.withPermit { smallArt(ctx, if (px <= TINY_PX) tinyArt(a) ?: a else a, px, once = true)?.let { got(a, it) } } } }
    }
}

@Composable
private fun MiniMonth(m: YearMonth, days: Days?, covers: Map<String, ImageBitmap>, width: Dp, cell: Dp, onClick: () -> Unit) {
    val c = T2.c
    val start = weekStart()
    val open = days?.counted(m) == true
    val source = remember { MutableInteractionSource() }
    val k = pressScale(pressedOf(source, null))
    val played = remember(days, m) { (1..m.lengthOfMonth()).count { days?.day?.containsKey(m.atDay(it)) == true } }
    val none = homeCardFill(false)
    Column(
        Modifier.width(width).graphicsLayer { scaleX = k; scaleY = k }.tap(source, "Open the month", open, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = "${DayText.name(m)} ${m.year}" + if (open) ", music on $played day${if (played == 1) "" else "s"}" else "" },
        verticalArrangement = Arrangement.spacedBy(Space2.s),
    ) {
        BasicText(DayText.name(m), Modifier.clearAndSetSemantics {}, style = Type2.label.copy(color = if (open) c.text else c.text3), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.size(width, cell * 6 + MINI_GAP * 5).drawBehind {
            val s = cell.roundToPx().toFloat(); val step = (cell + MINI_GAP).toPx()
            val r = CornerRadius(Shape2.cover(cell).toPx())
            val lead = Days.lead(m, start)
            for (n in 1..m.lengthOfMonth()) {
                val d = m.atDay(n)
                if (days?.counted(d) != true) continue
                val at = Offset(((lead + n - 1) % 7 * step).toInt().toFloat(), ((lead + n - 1) / 7 * step).toInt().toFloat())
                val day = days.day[d]
                val b = day?.face?.track?.art?.let { covers[it] }
                if (b != null) drawImage(b, at) else drawRoundRect(if (day != null) c.fill else none, at, Size(s, s), r)
            }
        })
    }
}
