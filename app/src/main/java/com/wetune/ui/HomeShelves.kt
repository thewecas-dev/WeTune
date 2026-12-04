package com.wetune.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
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
 * Record shelf: a shelf's own albums, playlists and songs (any mix of them) in the scroll-driven spotlight (see
 * [Spotlight]): each one opens to the 220dp hero as it reaches the leading edge; a playlist opens, a song plays.
 */
@Composable
internal fun RecordShelf(s: Section, from: String) {
    val spots = remember(s) {
        (s.cards + s.tracks).take(12).map { x ->
            if (x is Track) Spot(x.art, x.title, x.by, onLong = { TrackMenu.show(x) }) { playIn(s, from, x) }
            else (x as Card).let { c -> Spot(c.art, c.title, c.line) { open(c) } }
        }
    }
    Spotlight(spots)
}

/**
 * Name posters: each card's name set large on its cover's tone, the cover small at the foot with who's in it. Behind
 * the foot, a soft blurred wash of the cover itself bleeds in from the bottom-left; the tone holds the top for the name.
 */
@Composable
internal fun NamePosters(cards: List<Card>) {
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(cards, key = { it.browseId }, contentType = { "poster" }) { c ->
            val tone = ticketPaper(c.art)
            Box(Modifier.press(c.title, shape = RoundedCornerShape(14.dp)) { open(c) }.size(180.dp, 226.dp).clip(RoundedCornerShape(14.dp)).background(tone)) {
                CoverWash(c.art, tone, Modifier.matchParentSize())
                Box(Modifier.matchParentSize().padding(16.dp)) {
                    Column {
                        Txt(kindOf(c), type(12.sp, 600), color = White.copy(alpha = 0.7f))
                        Spacer(Modifier.height(6.dp))
                        // a long single word ("Ravichander") would break mid-word at 30sp: smaller type keeps words whole
                        val long = c.title.split(" ").any { it.length > 9 }
                        Txt(c.title, if (long) PosterName.copy(fontSize = 24.sp, lineHeight = 27.sp) else PosterName, color = White, lines = 3)
                    }
                    Row(Modifier.align(Alignment.BottomStart), verticalAlignment = Alignment.Top) {
                        Art(c.art, 48.dp, 48.dp, 8.dp)
                        Txt(c.line, ShelfSub.copy(lineHeight = 15.sp), Modifier.padding(start = 10.dp, top = 2.dp), color = White.copy(alpha = 0.8f), lines = 3)
                    }
                }
            }
        }
    }
}

private val PosterName = type(30.sp, 700, family = Outfit).copy(lineHeight = 32.sp)

/**
 * A soft blurred wash of [art] bleeding in from the bottom-left of a toned card, fading out in every direction. The
 * image is blurred with clamped edges, then scaled past the card so any blur edge sits outside the card's clip; a
 * radial mask fades it; [tone] holds the top for the name. Blur needs Android 12: without it the wash is left out.
 */
@Composable
private fun CoverWash(art: String?, tone: Color, modifier: Modifier) {
    if (android.os.Build.VERSION.SDK_INT >= 31) Box(
        modifier.graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                val fade = androidx.compose.ui.graphics.Brush.radialGradient(
                    0f to Color.Black, 0.45f to Color.Black.copy(alpha = 0.75f), 1f to Color.Transparent,
                    center = androidx.compose.ui.geometry.Offset(0f, size.height), radius = size.height * 1.15f,
                )
                drawRect(fade, blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
            },
    ) {
        AsyncImage(
            art, null,
            Modifier.matchParentSize().graphicsLayer { scaleX = 1.6f; scaleY = 1.6f; alpha = 0.6f }
                .blur(28.dp, androidx.compose.ui.draw.BlurredEdgeTreatment.Rectangle),
            contentScale = ContentScale.Crop,
        )
    }
    // the tone holds the top for the name and settles lightly over the foot, so the text stays readable
    Box(modifier.background(androidx.compose.ui.graphics.Brush.verticalGradient(0f to tone, 0.4f to tone, 1f to tone.copy(alpha = 0.3f))))
}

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

private val RAIL_CARD_W = 150.dp
private val RAIL_H = 206.dp
private val RAIL_TILE = 140.dp
private val RAIL_GAP = 12.dp
private const val PER = 3 // songs per collection on the rail
private const val SLOTS = PER + 1 // a collection's name card, then its songs
private val SONGS_N = Regex("""\d[\d,]*\s+(songs?|tracks?)""", RegexOption.IGNORE_CASE)

/**
 * Collection rail (Pinned intro): one row through ALL of [cards], each collection its own name card followed by three
 * of its songs (fetched as they near). The front collection's card sticks at the start while its songs reach its edge,
 * stop there and shrink and fade into it; the next collection's card, arriving from the right, pushes it out and sticks
 * in its place, like a sticky header. Scrolling back reverses it all. Every slot has a fixed width, so positions are
 * worked out from the scroll alone and only graphicsLayer / offsets change per frame: nothing is re-measured.
 */
@Composable
internal fun PinnedIntro(cards: List<Card>) {
    val shown = remember(cards) { cards.take(10) }
    if (shown.isEmpty()) return
    val row = androidx.compose.foundation.lazy.rememberLazyListState()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val cardW = with(density) { RAIL_CARD_W.toPx() }
    val tileW = with(density) { RAIL_TILE.toPx() }
    val gap = with(density) { RAIL_GAP.toPx() }
    val group = cardW + PER * tileW + SLOTS * gap
    // where slot i sits in the row, and how far the row has scrolled (from whichever slot is composed first)
    fun at(i: Int): Float = (i / SLOTS) * group + if (i % SLOTS == 0) 0f else cardW + gap + (i % SLOTS - 1) * (tileW + gap)
    fun scrolled(): Float = row.layoutInfo.visibleItemsInfo.firstOrNull()?.let { at(it.index) - it.offset } ?: 0f
    fun natural(i: Int, s: Float) = at(i) - s
    // where collection k's card shows: in the row, or stuck at the start until the next card pushes it out
    fun cardX(k: Int, s: Float): Float {
        val x = natural(k * SLOTS, s)
        if (x > 0f) return x
        return if (k + 1 < shown.size) minOf(0f, natural((k + 1) * SLOTS, s) - gap - cardW) else 0f
    }
    // the stuck card's collection: the last whose card has reached the start
    val front by remember(row, shown) {
        androidx.compose.runtime.derivedStateOf { val s = scrolled(); shown.indices.lastOrNull { natural(it * SLOTS, s) <= 0f } ?: 0 }
    }
    androidx.compose.runtime.LaunchedEffect(front) { (front..front + 2).mapNotNull(shown::getOrNull).forEach(PageSongs::load) }
    Box(Modifier.fillMaxWidth().height(RAIL_H)) {
        LazyRow(state = row, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(RAIL_GAP)) {
            items(shown.size * SLOTS, key = { "${shown[it / SLOTS].browseId}:${it % SLOTS}" }, contentType = { if (it % SLOTS == 0) "card" else "tile" }) { i ->
                val k = i / SLOTS
                val c = shown[k]
                if (i % SLOTS == 0) {
                    // once at the start, the stuck copy above the row draws it
                    RailCard(c, Modifier.graphicsLayer { alpha = if (natural(i, scrolled()) <= 0f) 0f else 1f })
                    return@items
                }
                val songs = PageSongs.got[c.browseId]
                val t = songs?.getOrNull(i % SLOTS - 1)
                Box(Modifier.graphicsLayer {
                    val s = scrolled()
                    val d = natural(i, s)
                    val edge = cardX(k, s) + cardW + gap // the card's right edge: songs fold in here
                    if (d < edge) {
                        val p = ((edge - d) / tileW).coerceIn(0f, 1f)
                        translationX = edge - d // held at the card's edge while it folds in
                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
                        scaleX = 1f - 0.55f * p; scaleY = 1f - 0.55f * p
                        alpha = 1f - p
                    }
                }) {
                    if (t != null) Tile140(t.art, t.title, t.by, round = false, onLong = { TrackMenu.show(t) }) { Playback.play(songs.orEmpty(), i % SLOTS - 1, from = "Home" to c.title) }
                    // fewer than three songs: the collection itself fills the slot; a placeholder of the final size while they load
                    else if (songs != null) Tile140(c.art, c.title, "Open", round = isArtist(c)) { open(c) }
                    else Box(Modifier.size(RAIL_TILE, RAIL_TILE).shimmer(10.dp))
                }
            }
        }
        RailCard(shown[front], Modifier.padding(start = 16.dp).offset { androidx.compose.ui.unit.IntOffset(cardX(front, scrolled()).toInt(), 0) })
    }
}

/** A collection's name card: its cover's tone, what it is, its name, how many songs, and › at the foot. */
@Composable
private fun RailCard(c: Card, modifier: Modifier) {
    val tone = ticketPaper(c.art)
    Box(modifier.press(c.title, shape = RoundedCornerShape(14.dp)) { open(c) }.size(RAIL_CARD_W, RAIL_H).clip(RoundedCornerShape(14.dp)).background(tone)) {
        CoverWash(c.art, tone, Modifier.matchParentSize())
        Box(Modifier.matchParentSize().padding(14.dp)) {
            Column {
                Txt(kindOf(c), type(12.sp, 600), color = White.copy(alpha = 0.72f))
                Spacer(Modifier.height(4.dp))
                Txt(c.title, type(20.sp, 600, family = Outfit).copy(lineHeight = 24.sp), color = White, lines = 2)
                Spacer(Modifier.height(6.dp))
                SONGS_N.find(c.subtitle)?.value?.let { Txt(it, ShelfSub, color = White.copy(alpha = 0.72f)) }
            }
            Box(Modifier.align(Alignment.BottomStart).size(40.dp).background(White, CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Chevron, Color.Black, 16.dp)
            }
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


private val SPOT = 220.dp
private val STRIP_W = 46.dp
private val STRIP_GAP = 6.dp

/** A rounded rect [width] px wide from the left of the layer: what shows of a spotlight item as it opens and closes. */
private class OpenShape(private val width: Float, private val radius: Float) : androidx.compose.ui.graphics.Shape {
    override fun createOutline(size: androidx.compose.ui.geometry.Size, layoutDirection: androidx.compose.ui.unit.LayoutDirection, density: androidx.compose.ui.unit.Density) =
        androidx.compose.ui.graphics.Outline.Rounded(androidx.compose.ui.geometry.RoundRect(0f, 0f, width, size.height, androidx.compose.ui.geometry.CornerRadius(radius)))
}

/** One spotlight item: its cover, the caption it shows while open, and its taps. Null [title]: a placeholder. */
private class Spot(val art: String?, val title: String?, val sub: String = "", val onLong: (() -> Unit)? = null, val onClick: (() -> Unit)? = null)

/** Mix spotlight: the mix, then its own songs (fetched; placeholders until they're in), in the [Spotlight]. */
@Composable
internal fun MixStrips(cards: List<Card>) {
    val mix = cards.firstOrNull() ?: return
    androidx.compose.runtime.LaunchedEffect(mix.browseId) { PageSongs.load(mix) }
    val songs = PageSongs.got[mix.browseId]
    val spots = remember(mix, songs) {
        // who's in it: its songs' artists once they're in, else its own line
        val who = songs?.flatMap { it.artist.split(", ") }?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct()?.take(4)?.joinToString(", ")
        listOf(Spot(mix.art, mix.title, who?.ifEmpty { null } ?: mix.line) { open(mix) }) +
            (songs?.let { all -> all.mapIndexed { i, t -> Spot(t.art, t.title, t.by, onLong = { TrackMenu.show(t) }) { Playback.play(all, i, from = "Home" to mix.title) } } }
                ?: List(5) { Spot(null, null) })
    }
    Spotlight(spots)
}

/**
 * Spotlight: [items] in one row, any of them albums, playlists or songs. The one at the leading edge is open, a 220dp
 * square showing its whole cover; the rest stand as 46dp strips on their cover's deep tone, title running down, cover
 * small at the foot. Scrolling opens the next strip as the open one closes and slides away: one continuous,
 * scroll-driven move that settles with one open. Every item keeps a fixed 220dp measure; only placement and a clip
 * change per frame. The open item's title and subtitle below.
 */
@Composable
private fun Spotlight(items: List<Spot>) {
    if (items.isEmpty()) return
    val n = items.size
    val density = androidx.compose.ui.platform.LocalDensity.current
    // one item per (SPOT + gap) of scroll: the edge between the open item and the next moves exactly with the finger
    val step = with(density) { (SPOT + STRIP_GAP).toPx() }
    val max = (n - 1) * step
    val pos = remember { androidx.compose.runtime.mutableFloatStateOf(0f) } // px scrolled; pos / step = the open item
    val scroll = androidx.compose.foundation.gestures.rememberScrollableState { delta ->
        val old = pos.floatValue
        pos.floatValue = (old - delta).coerceIn(0f, max)
        old - pos.floatValue
    }
    // a fling snaps to an item: decays toward where it's headed, then settles on that item with a critically damped spring
    val settle = androidx.compose.animation.core.spring<Float>(dampingRatio = 1f, stiffness = 700f)
    val decay = androidx.compose.animation.rememberSplineBasedDecay<Float>()
    val minFling = with(density) { 400.dp.toPx() }
    val fling = remember(step, max, decay) {
        androidx.compose.foundation.gestures.snapping.snapFlingBehavior(
            object : androidx.compose.foundation.gestures.snapping.SnapLayoutInfoProvider {
                // scroll deltas run opposite to pos: a positive velocity heads back toward item 0
                override fun calculateApproachOffset(velocity: Float, decayOffset: Float) =
                    (kotlin.math.abs(decayOffset) - step).coerceAtLeast(0f) * kotlin.math.sign(decayOffset)
                override fun calculateSnapOffset(velocity: Float): Float {
                    val f = pos.floatValue / step
                    val i = when {
                        velocity > minFling -> kotlin.math.floor(f)
                        velocity < -minFling -> kotlin.math.ceil(f)
                        else -> kotlin.math.round(f)
                    }
                    return pos.floatValue - (i * step).coerceIn(0f, max)
                }
            },
            decay, settle,
        )
    }
    // anything that stops a move halfway (a new touch, the page scrolling) still ends with one item fully open
    androidx.compose.runtime.LaunchedEffect(scroll, step, max) {
        androidx.compose.runtime.snapshotFlow { scroll.isScrollInProgress }.collect { moving ->
            val target = (kotlin.math.round(pos.floatValue / step) * step).coerceIn(0f, max)
            if (!moving && kotlin.math.abs(pos.floatValue - target) > 0.5f) scroll.animateScrollBy(pos.floatValue - target, settle)
        }
    }
    val open = { i: Int -> (1f - kotlin.math.abs(i - pos.floatValue / step)).coerceIn(0f, 1f) }
    Column {
        androidx.compose.ui.layout.Layout(
            content = { items.forEachIndexed { i, x -> SpotItem(x.art, x.title, { open(i) }, x.onLong, x.onClick) } },
            modifier = Modifier.fillMaxWidth().height(SPOT).clipToBounds()
                .scrollable(scroll, androidx.compose.foundation.gestures.Orientation.Horizontal, flingBehavior = fling),
        ) { ms, cs ->
            val spot = SPOT.roundToPx()
            val strip = STRIP_W.toPx(); val gap = STRIP_GAP.toPx()
            val ps = ms.map { it.measure(androidx.compose.ui.unit.Constraints.fixed(spot, spot)) }
            layout(cs.maxWidth, spot) {
                // placement only reads the scroll: a scroll frame re-places, never re-measures
                var x = 16.dp.toPx() - pos.floatValue / step * (strip + gap)
                ps.forEachIndexed { i, p ->
                    p.place(x.toInt(), 0)
                    x += strip + (spot - strip) * open(i) + gap
                }
            }
        }
        // the open item's title and subtitle (one line each, so nothing moves); read through derivedStateOf, so a scroll
        // frame recomposes the caption only when another item takes the lead
        val at by remember(step, n) { androidx.compose.runtime.derivedStateOf { kotlin.math.round(pos.floatValue / step).toInt().coerceIn(0, n - 1) } }
        androidx.compose.animation.Crossfade(items[at].let { (it.title ?: "") to it.sub }, animationSpec = Motion.small(), label = "spot") { (title, sub) ->
            Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
                Txt(title, type(16.sp, 600))
                Spacer(Modifier.height(3.dp))
                Txt(sub, type(13.sp, 400), color = WT.c.onSecondary)
            }
        }
    }
}

/** One spotlight item, a 220dp square cut to its open width ([open] 0 = strip, 1 = whole cover); null [title]: a placeholder. */
@Composable
private fun SpotItem(art: String?, title: String?, open: () -> Float, onLong: (() -> Unit)? = null, onClick: (() -> Unit)? = null) {
    Box(
        Modifier.size(SPOT)
            .graphicsLayer {
                val e = open()
                clip = true
                shape = OpenShape(STRIP_W.toPx() + (SPOT - STRIP_W).toPx() * e, (12 + 4 * e).dp.toPx())
            }
            .then(if (title != null && onClick != null) Modifier.press(title, onLongClick = onLong, onClick = onClick) else Modifier),
    ) {
        if (title == null) { Box(Modifier.matchParentSize().shimmer(0.dp)); return@Box }
        Box(Modifier.matchParentSize().background(ticketPaper(art)))
        // the strip: title running down, cover small at the foot; gone within the first fifth of opening, the cover in
        // by a third, so nothing lingers half-faded
        Box(Modifier.width(STRIP_W).fillMaxHeight().graphicsLayer { alpha = 1f - (open() / 0.2f).coerceIn(0f, 1f) }) {
            Box(Modifier.align(Alignment.TopCenter).padding(top = 14.dp).size(20.dp, 150.dp), contentAlignment = Alignment.Center) {
                Txt(title, type(14.sp, 600, family = Outfit), Modifier.requiredSize(150.dp, 20.dp).graphicsLayer { rotationZ = 90f }, color = White)
            }
            Art(art, 36.dp, 36.dp, 6.dp, Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp))
        }
        // open: the whole cover, revealed as the clip widens
        Box(Modifier.matchParentSize().graphicsLayer { alpha = ((open() - 0.1f) / 0.22f).coerceIn(0f, 1f) }) { Art(art, SPOT, SPOT, 0.dp) }
    }
}

