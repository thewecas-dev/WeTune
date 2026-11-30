package com.wetune.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.wetune.Playback
import com.wetune.sources.Card
import com.wetune.sources.Track
import com.wetune.youtube.Section
import com.wetune.youtube.hiRes

// Home's section layouts (Look in Home.kt picks which one a section gets). Sizes follow the design boards, 1px = 1dp.

internal val ShelfTitle = type(14.sp, 600)
internal val ShelfSub = type(12.sp, 400)
private val White = Color.White

@Composable
private fun Art(url: String?, w: Dp, h: Dp, radius: Dp, modifier: Modifier = Modifier) = Artwork(url, w, h, RoundedCornerShape(radius), modifier)

private fun playIn(s: Section, from: String, t: Track) = Playback.play(s.tracks, s.tracks.indexOf(t).coerceAtLeast(0), from = "Home" to from)
private fun open(c: Card) = Nav.open(Route.Collection(c))

// no counts: "Alok Behera • 829K views" shows as "Alok Behera"
private val COUNT = Regex("""\d.*\b(views?|plays?|subscribers?|listeners?|monthly)\b|^\d+ (min|sec)\b""", RegexOption.IGNORE_CASE)
internal fun clean(s: String) = s.split(" • ").filterNot { COUNT.containsMatchIn(it.trim()) }.joinToString(" • ")
private val Card.line get() = clean(subtitle)
private val Track.by get() = clean(artist)

/** What a card is, as a small label: Artist, Album, Mix or Playlist. */
private fun kindOf(c: Card) = when {
    isArtist(c) -> "Artist"
    c.browseId.startsWith("MPRE") -> "Album"
    Regex("\\bmix\\b", RegexOption.IGNORE_CASE).containsMatchIn(c.title) -> "Mix"
    else -> "Playlist"
}

/** Quick tiles: three rows of cover + title tiles on their cover's own tone, columns scrolling sideways. */
@Composable
internal fun QuickTiles(s: Section, from: String) {
    val cols = remember(s) { s.tracks.take(18).chunked(3) }
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(cols.size, key = { it }, contentType = { "tiles" }) { k ->
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                cols[k].forEach { t ->
                    val tone = lerp(Color(0xFF141213), ticketPaper(t.art), 0.75f)
                    Row(
                        Modifier.size(222.dp, 64.dp).clip(RoundedCornerShape(10.dp)).background(tone)
                            .press(t.title, onLongClick = { TrackMenu.show(t) }, scale = 0.97f) { playIn(s, from, t) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Art(t.art, 64.dp, 64.dp, 0.dp)
                        Column(Modifier.padding(start = 12.dp, end = 10.dp)) {
                            Txt(t.title, ShelfTitle, color = White)
                            Spacer(Modifier.height(3.dp))
                            Txt(t.by, ShelfSub, color = White.copy(alpha = 0.62f))
                        }
                    }
                }
            }
        }
    }
}

/** Feature + list: the first item large, the next four numbered beside it. [ranked]: a chart, so the list starts at 2. */
@Composable
internal fun FeatureList(s: Section, from: String, ranked: Boolean) {
    val rows = remember(s) { listRows(s) }
    val first = rows.firstOrNull() ?: return
    fun tap(x: Any) { if (x is Track) playIn(s, from, x) else open(x as Card) }
    fun title(x: Any) = if (x is Track) x.title else (x as Card).title
    fun sub(x: Any) = if (x is Track) x.by else (x as Card).line
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Column(Modifier.width(190.dp).press(title(first), onLongClick = { if (first is Track) TrackMenu.show(first) }, scale = 0.97f) { tap(first) }) {
            val art = if (first is Track) first.art else (first as Card).art
            Art(art, 190.dp, 190.dp, 16.dp)
            Spacer(Modifier.height(10.dp))
            Txt(title(first), type(16.sp, 700))
            Txt(sub(first), type(13.sp, 400), color = WT.c.onSecondary)
        }
        Column(Modifier.weight(1f).padding(start = 16.dp, top = 4.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            rows.drop(1).forEachIndexed { i, x ->
                Row(
                    Modifier.fillMaxWidth().press(title(x), onLongClick = { if (x is Track) TrackMenu.show(x) }, scale = 0.97f) { tap(x) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Txt("${if (ranked) i + 2 else i + 1}", type(13.sp, 400), Modifier.width(16.dp), color = WT.c.onTertiary)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Txt(title(x), ShelfTitle)
                        Spacer(Modifier.height(2.dp))
                        Txt(sub(x), ShelfSub, color = WT.c.onSecondary)
                    }
                }
            }
        }
    }
}

/** Big numerals: chart places set huge behind each cover, scrolling sideways. */
@Composable
internal fun Numerals(s: Section, from: String) {
    val top = remember(s) { s.tracks.take(10) }
    val ink = WT.c.on.copy(alpha = 0.1f)
    LazyRow(contentPadding = PaddingValues(start = 10.dp, end = 16.dp)) {
        itemsIndexed(top, key = { _, t -> t.id }, contentType = { _, _ -> "numeral" }) { i, t ->
            Box(Modifier.width(212.dp)) {
                Txt("${i + 1}", Numeral, Modifier.offset(y = (-6).dp), color = ink)
                Column(Modifier.padding(start = 64.dp, top = 28.dp).width(140.dp).press(t.title, onLongClick = { TrackMenu.show(t) }, scale = 0.97f) { playIn(s, from, t) }) {
                    Art(t.art, 140.dp, 140.dp, 10.dp)
                    Spacer(Modifier.height(10.dp))
                    Txt(t.title, ShelfTitle)
                    Spacer(Modifier.height(3.dp))
                    Txt(t.by, ShelfSub, color = WT.c.onSecondary)
                }
            }
        }
    }
}

private val Numeral = type(180.sp, 800, family = Outfit, tracking = (-0.045).em).copy(lineHeight = 180.sp)

/**
 * Record shelf: one record open (cover, title, who) and the rest standing as coloured spines with their name running
 * down. The record at the start edge opens once the row settles; the one before folds back to a spine. Every record
 * keeps the same height, so only widths animate and nothing below moves.
 */
@Composable
internal fun RecordShelf(s: Section, from: String) {
    val items: List<Any> = remember(s) { (s.cards + s.tracks).take(12) }
    val row = androidx.compose.foundation.lazy.rememberLazyListState()
    var focus by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    // settled (snapped to a record's start): that record opens. Not while moving, or the resizing would chase the scroll
    androidx.compose.runtime.LaunchedEffect(row) {
        androidx.compose.runtime.snapshotFlow { row.isScrollInProgress to row.firstVisibleItemIndex }.collect { (moving, i) -> if (!moving) focus = i }
    }
    LazyRow(state = row, flingBehavior = androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior(row), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        itemsIndexed(items, key = { _, x -> if (x is Track) "t" + x.id else (x as Card).browseId }, contentType = { _, _ -> "record" }) { i, x ->
            val t = x as? Track
            val title = t?.title ?: (x as Card).title
            val art = t?.art ?: (x as Card).art
            val sub = t?.by ?: (x as Card).line
            val w by animateDpAsState(if (i == focus) 220.dp else 46.dp, Motion.fold(), label = "record")
            val open = ((w - 46.dp) / 174.dp).coerceIn(0f, 1f)
            Column(Modifier.width(w).press(title, onLongClick = { if (t != null) TrackMenu.show(t) }, scale = 0.97f) { if (t != null) playIn(s, from, t) else open(x as Card) }) {
                Box(Modifier.size(w, 220.dp).clip(RoundedCornerShape(8.dp + 4.dp * open)).background(ticketPaper(art))) {
                    // the spine: its name running down, a small cover at the foot
                    Box(Modifier.size(46.dp, 220.dp).graphicsLayer { alpha = 1f - open }) {
                        Box(Modifier.align(Alignment.TopCenter).padding(top = 12.dp).size(20.dp, 150.dp), contentAlignment = Alignment.Center) {
                            Txt(title, type(13.sp, 600, family = Outfit), Modifier.requiredSize(150.dp, 20.dp).graphicsLayer { rotationZ = 90f }, color = White)
                        }
                        Art(art, 36.dp, 36.dp, 6.dp, Modifier.align(Alignment.BottomCenter).padding(bottom = 9.dp))
                    }
                    // the open record: the full cover, cut by the narrowing frame as it folds
                    if (open > 0f) Art(art, 220.dp, 220.dp, 0.dp, Modifier.wrapContentWidth(Alignment.Start, unbounded = true).graphicsLayer { alpha = open })
                }
                Spacer(Modifier.height(10.dp))
                // the same room under every record, filled only under the open one
                Column(Modifier.height(36.dp).wrapContentWidth(Alignment.Start, unbounded = true).width(220.dp).graphicsLayer { alpha = open }) {
                    Txt(title, ShelfTitle)
                    Spacer(Modifier.height(3.dp))
                    Txt(sub, ShelfSub, color = WT.c.onSecondary)
                }
            }
        }
    }
}

/** Name posters: each card's name set large on its cover's tone, the cover small at the foot with who's in it. */
@Composable
internal fun NamePosters(cards: List<Card>) {
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(cards, key = { it.browseId }, contentType = { "poster" }) { c ->
            Box(Modifier.size(180.dp, 226.dp).clip(RoundedCornerShape(14.dp)).background(ticketPaper(c.art)).press(c.title, scale = 0.97f) { open(c) }.padding(16.dp)) {
                Column {
                    Txt(kindOf(c), type(12.sp, 600), color = White.copy(alpha = 0.7f))
                    Spacer(Modifier.height(6.dp))
                    // a long single word ("Ravichander") would break mid-word at 30sp: smaller type keeps words whole
                    val long = c.title.split(" ").any { it.length > 9 }
                    Txt(c.title, if (long) PosterName.copy(fontSize = 24.sp, lineHeight = 27.sp) else PosterName, color = White, lines = 3)
                }
                Row(Modifier.align(Alignment.BottomStart), verticalAlignment = Alignment.Top) {
                    Art(c.art, 48.dp, 48.dp, 8.dp)
                    Txt(c.line, ShelfSub.copy(lineHeight = 15.sp), Modifier.padding(start = 10.dp, top = 2.dp), color = White.copy(alpha = 0.75f), lines = 3)
                }
            }
        }
    }
}

private val PosterName = type(30.sp, 700, family = Outfit).copy(lineHeight = 32.sp)

/** The first page of songs of a playlist, album or artist (fetched once per session), for Fanned and Pinned intro. */
private object PageSongs {
    val got = androidx.compose.runtime.mutableStateMapOf<String, List<Track>>()
    private val asked = HashSet<String>()
    fun load(c: Card) {
        if (!asked.add(c.browseId)) return
        com.wetune.appScope.launch {
            // one page, no continuations: only the first few songs are needed; a failed fetch is tried once more
            val page = suspend { withContext(Dispatchers.IO) { com.wetune.youtube.YouTube.page(c, maxPages = 0) } }
            val p = runCatching { page() }.recoverCatching { page() }.getOrNull()
            got[c.browseId] = p?.tracks.orEmpty().take(12)
            // a failure or a short page isn't final: the next time the card shows, it asks again
            if (p == null || p.tracks.size < 3) asked.remove(c.browseId)
        }
    }
}

/** Fanned: three of each card's song covers fanned out, its name under them; its own cover alone until they're in. */
@Composable
internal fun Fanned(cards: List<Card>) {
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        items(cards, key = { it.browseId }, contentType = { "fan" }) { c ->
            androidx.compose.runtime.LaunchedEffect(c.browseId) { PageSongs.load(c) }
            // its first three songs or videos (never its own collage cover; a video thumb is cropped like a cover), or one
            // cover when it truly has fewer than three
            val songs = PageSongs.got[c.browseId]?.mapNotNull { it.art }?.distinct()?.take(3)
            val fan = if (songs != null && songs.size >= 3) songs else listOf(songs?.firstOrNull() ?: c.art)
            Column(Modifier.width(200.dp).press(c.title, scale = 0.97f) { open(c) }) {
                Box(Modifier.size(200.dp, 130.dp)) {
                    fan.indices.reversed().forEach { k ->
                        Box(Modifier.offset(x = if (fan.size == 1) 0.dp else (84 - 42 * k).dp)) {
                            Art(fan[k], 116.dp, 116.dp, 12.dp)
                            if (k > 0) Box(Modifier.size(116.dp).clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.28f)))
                        }
                    }
                }
                Txt(c.title, type(15.sp, 600))
                Spacer(Modifier.height(2.dp))
                Txt(c.line, ShelfSub, color = WT.c.onSecondary)
            }
        }
    }
}

/** Pinned intro: the first card as a coloured lead card naming it, then its own songs (fetched) as covers after it. */
@Composable
internal fun PinnedIntro(cards: List<Card>) {
    val first = cards.firstOrNull() ?: return
    androidx.compose.runtime.LaunchedEffect(first.browseId) { PageSongs.load(first) }
    val songs = PageSongs.got[first.browseId]
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        item("lead", "lead") {
            Box(Modifier.padding(end = 2.dp).size(150.dp, 206.dp).clip(RoundedCornerShape(14.dp)).background(ticketPaper(first.art)).press(first.title, scale = 0.97f) { open(first) }.padding(14.dp)) {
                Column {
                    Txt(kindOf(first), type(12.sp, 600), color = White.copy(alpha = 0.72f))
                    Spacer(Modifier.height(4.dp))
                    Txt(first.title, type(20.sp, 600, family = Outfit).copy(lineHeight = 24.sp), color = White, lines = 2)
                    Spacer(Modifier.height(6.dp))
                    Txt(first.line, ShelfSub.copy(lineHeight = 17.sp), color = White.copy(alpha = 0.72f), lines = 3)
                }
                Box(Modifier.align(Alignment.BottomStart).size(40.dp).background(White, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Chevron, Color.Black, 16.dp)
                }
            }
        }
        // placeholders of the final size while its songs load
        if (songs == null) items(3, key = { "wait$it" }, contentType = { "tile" }) { Box(Modifier.size(140.dp, 140.dp).shimmer(10.dp)) }
        else itemsIndexed(songs, key = { _, t -> "t" + t.id }, contentType = { _, _ -> "tile" }) { i, t ->
            Tile140(t.art, t.title, t.by, round = false, onLong = { TrackMenu.show(t) }) { Playback.play(songs, i, from = "Home" to first.title) }
        }
    }
}

/** Album carousel: 140dp covers with title and who it's by; [s]'s songs (if any) after its albums / playlists. */
@Composable
internal fun AlbumCarousel(s: Section, from: String) {
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(s.cards, key = { it.browseId }, contentType = { "tile" }) { c ->
            Tile140(c.art, c.title, c.line, round = isArtist(c)) { open(c) }
        }
        items(s.tracks, key = { "t" + it.id }, contentType = { "tile" }) { t ->
            Tile140(t.art, t.title, t.by, round = false, onLong = { TrackMenu.show(t) }) { playIn(s, from, t) }
        }
    }
}

@Composable
private fun Tile140(art: String?, title: String, sub: String, round: Boolean, onLong: (() -> Unit)? = null, onClick: () -> Unit) =
    Column(Modifier.width(140.dp).press(title, onLongClick = onLong, scale = 0.97f, onClick = onClick)) {
        Art(art, 140.dp, 140.dp, if (round) 70.dp else 10.dp)
        Spacer(Modifier.height(10.dp))
        Txt(title, ShelfTitle)
        Spacer(Modifier.height(3.dp))
        Txt(sub, ShelfSub, color = WT.c.onSecondary)
    }

