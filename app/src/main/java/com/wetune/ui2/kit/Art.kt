package com.wetune.ui2.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.zIndex
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import com.wetune.sources.Track
import com.wetune.ui2.*
import com.wetune.youtube.ArtFallback

/** Tile sizes the boards fix (Blocks · Tiles; Browse rule 1; Collections rule 3). */
object ArtDims {
    val TILE = 152.dp // a square tile in a 3-across shelf at 480 (the board's 151, on the 4 grid)
    val SHELF = 144.dp // Library grid and "More by" shelves
    val ARTIST = 120.dp
    val VIDEO_W = 288.dp
    /** A video's 16:9 picture in a list row (Search's Videos filter): 72 tall, or 54 on a narrow screen. */
    val videoRow @Composable get() = if (narrowScreen()) 96.dp else 128.dp
    val MIX_W = 172.dp
    val MIX_H = 224.dp
    val ENTRY_H = 96.dp // Library's Liked songs and Downloads cards
    val MOOD_H = 112.dp
    val TOP_ART = 96.dp
    val HERO_ART = 120.dp // Search's top result, the hero of the results
    /** [HERO_ART], or smaller on a narrow screen: the name beside it gets the room. */
    val hero @Composable get() = if (narrowScreen()) 88.dp else HERO_ART
    const val PRESSED_TILE = 0.8f // a pressed tile: 97% at 80%
    const val SCRIM = 0.85f // the dark end of a scrim under text on art
}

/**
 * A picture clipped to [corner], on the skeletons' frosted fill till it's in. It fades in when it arrives (the app's image loader
 * crossfades every image, App.kt), in place: nothing moves. [size]: the picture's fixed size, if known, so a cached
 * cover is found while composing (no empty first frame, no wait for layout) and decoded at that size. [solid]: that
 * fill hides what's behind it (covers on top of covers). Till a big one is in, the copy another place already loaded shows.
 * With no picture, or while a failed one is tried again ([ArtFallback]), the fill carries a note; [note] false: never (the
 * address isn't known yet, or it's only a blurred ground).
 */
@Composable
fun ArtImage(url: String?, modifier: Modifier, corner: Dp, alignment: Alignment = Alignment.Center, description: String? = null, size: Dp? = null, solid: Boolean = false, note: Boolean = true, onLoaded: ((AsyncImagePainter.State.Success) -> Unit)? = null) =
    ArtImage(url, modifier, Shape2.rounded(corner), alignment, description, size, solid, note, onLoaded)

/** The same with any [shape] (the cover thread's corner that follows the size). */
@Composable
fun ArtImage(url: String?, modifier: Modifier, shape: Shape, alignment: Alignment = Alignment.Center, description: String? = null, size: Dp? = null, solid: Boolean = false, note: Boolean = true, onLoaded: ((AsyncImagePainter.State.Success) -> Unit)? = null) {
    val ctx = coil3.compose.LocalPlatformContext.current
    val px = with(androidx.compose.ui.platform.LocalDensity.current) { size?.roundToPx() }
    val without = remember(url) { androidx.compose.runtime.mutableStateOf(url == null) }
    val model = remember(url, px) {
        coil3.request.ImageRequest.Builder(ctx).data(url).placeholderMemoryCacheKey(url).apply {
            if (px != null) size(px)
            extras[ArtFallback.Waiting] = { without.value = true }
        }.build()
    }
    AsyncImage(
        model, description, modifier.clip(shape).skeletonFill(shape, solid).then(if (note && without.value) Modifier.note() else Modifier),
        contentScale = ContentScale.Crop, alignment = alignment,
        onSuccess = { without.value = false; Glass2.changes++; onLoaded?.invoke(it) }, // a cover arriving under the glass: the glass shows it
        onError = { without.value = true },
    )
}

/** The note on a cover's fill when there is no picture; a picture covers it. Its line thickens slower than it grows, so a big one stays light. */
@Composable
internal fun Modifier.note(): Modifier {
    val ink = T2.c.text3
    return drawWithCache {
        val s = minOf(size.minDimension * 0.36f, 72.dp.toPx())
        val path = androidx.compose.ui.graphics.vector.PathParser().parsePathString(Icons2.Note.parts[0].d).toPath()
        val line = androidx.compose.ui.graphics.drawscope.Stroke(Ic2.STROKE * kotlin.math.sqrt(24f / s.toDp().value.coerceAtLeast(24f)), cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)
        onDrawBehind {
            translate((size.width - s) / 2, (size.height - s) / 2) { scale(s / 24f, Offset.Zero) { drawPath(path, ink, style = line) } }
        }
    }
}

/** A free-standing square cover: its corner is a sixth of its size, 4–24. */
@Composable
fun Cover2(url: String?, size: Dp, modifier: Modifier = Modifier) = ArtImage(url, modifier.size(size), Shape2.cover(size), size = size)

/** Press for tiles: 97% at 80%. */
@Composable
private fun Modifier.tilePress(label: String, pressed: Boolean?, onClick: (() -> Unit)?, onLongClick: (() -> Unit)? = null): Modifier {
    val source = remember { MutableInteractionSource() }
    val down = pressedOf(source, pressed)
    val s = pressScale(down)
    return graphicsLayer { scaleX = s; scaleY = s; alpha = if (down) ArtDims.PRESSED_TILE else 1f }.tap(source, label, true, onLongClick = onLongClick, onClick = onClick)
}

@Composable
private fun TileText(title: String, sub: String?, ink: Color = T2.c.text, center: Boolean = false, marker: Color? = null) {
    val c = T2.c
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (center) Alignment.CenterHorizontally else Alignment.Start) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space2.xs)) {
            if (marker != null) Icon2(Icons2.Playing, marker, Ctl.TINY)
            BasicText(title, style = Type2.row.copy(color = ink, textAlign = if (center) TextAlign.Center else TextAlign.Start), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (sub != null) BasicText(sub, style = Type2.secondary.copy(color = subInk(ink)), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Albums and playlists in grids and shelves. [playing]: title in the cover colour with the marker. */
@Composable
fun CoverTile(url: String?, title: String, sub: String?, modifier: Modifier = Modifier, size: Dp = ArtDims.TILE, playing: Color? = null, pressed: Boolean? = null, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    Column(modifier.width(size).tilePress(title, pressed, onClick, onLongClick), verticalArrangement = Arrangement.spacedBy(Space2.s)) {
        Cover2(url, size)
        TileText(title, sub, playing ?: T2.c.text, marker = playing)
    }
}

/**
 * Stacked covers for a playlist, so it reads apart from an album: up to two layers behind the front one, each [step]
 * narrower and [rise] higher, at 70% and 45%. [corner] for a layer of a given size (the sixth rule for tiles, the
 * framed corner for headers). Takes the front size plus [rise] per layer of height.
 */
@Composable
fun StackedArt(
    arts: List<String?>, size: Dp, modifier: Modifier = Modifier, step: Dp = Space2.gutter, rise: Dp = Space2.s, corner: (Dp) -> Dp = Shape2::cover,
    front: (@Composable (size: Dp, corner: Dp) -> Unit)? = null, // draws the front layer instead (the cover thread's header end)
) {
    val layers = arts.take(3).ifEmpty { listOf(null) }
    val behind = layers.size - 1
    Box(modifier.size(size, size + rise * behind)) {
        for (i in behind downTo 0) {
            val s = size - step * i
            if (i == 0 && front != null) Box(Modifier.offset(y = rise * behind)) { front(s, corner(s)) }
            else ArtImage(
                layers[i], Modifier.offset(x = step * i / 2, y = rise * (behind - i)).size(s)
                    .graphicsLayer { alpha = when (i) { 0 -> 1f; 1 -> Alpha2.STACK_MID; else -> Alpha2.STACK_BACK } },
                corner(s), solid = true,
            )
        }
    }
}

@Composable
fun StackedTile(arts: List<String?>, title: String, sub: String?, modifier: Modifier = Modifier, size: Dp = ArtDims.TILE, pressed: Boolean? = null, onClick: () -> Unit) {
    Column(modifier.width(size).tilePress(title, pressed, onClick), verticalArrangement = Arrangement.spacedBy(Space2.s)) {
        // a single cover still sits on the stack's baseline, so a row of tiles lines up
        StackedArt(arts, size, Modifier.padding(top = Space2.s * (2 - (arts.size.coerceIn(1, 3) - 1))))
        TileText(title, sub)
    }
}

/** "New playlist" in the Library grid: a Surface square with a plus, on the stacks' baseline. */
@Composable
fun NewPlaylistTile(modifier: Modifier = Modifier, size: Dp = ArtDims.TILE, onClick: () -> Unit) {
    val c = T2.c
    Column(modifier.width(size).tilePress("New playlist", null, onClick), verticalArrangement = Arrangement.spacedBy(Space2.s)) {
        Box(Modifier.padding(top = Space2.s * 2).size(size).background(c.surface, Shape2.rounded(Shape2.cover(size))), contentAlignment = Alignment.Center) {
            Icon2(Icons2.Plus, c.text, Ctl.ICON)
        }
        TileText("New playlist", null)
    }
}

/** An artist: a circle and the name under it. */
@Composable
fun ArtistCircle(url: String?, name: String, modifier: Modifier = Modifier, size: Dp = ArtDims.ARTIST, pressed: Boolean? = null, onClick: () -> Unit) {
    Column(modifier.width(size).tilePress(name, pressed, onClick), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space2.s)) {
        ArtImage(url, Modifier.size(size), size / 2, size = size)
        TileText(name, null, center = true)
    }
}

/**
 * A music video: the whole 16:9 picture, never cropped to a square; corner a sixth of the short side. YouTube's
 * 4:3 thumbnails letterbox the 16:9 picture, so filling a 16:9 frame trims only the black bars. Length goes in the text.
 */
@Composable
fun VideoTile(url: String?, title: String, sub: String, modifier: Modifier = Modifier, width: Dp = ArtDims.VIDEO_W, pressed: Boolean? = null, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    val h = width * 9 / 16
    Column(modifier.width(width).tilePress(title, pressed, onClick, onLongClick), verticalArrangement = Arrangement.spacedBy(Space2.s)) {
        ArtImage(url, Modifier.size(width, h), Shape2.cover(h))
        TileText(title, sub)
    }
}

/** A scrim from clear at [from] to dark at [full] and on down, so text on art reads. */
private fun scrim(from: Float, full: Float = 1f) = Color(0xFF0A0A0B).copy(alpha = ArtDims.SCRIM).let { Brush.verticalGradient(from to Color.Transparent, full to it, 1f to it) }

/** "Made for you" mixes: art with the name on it. Text on art is always light, whatever the theme. */
@Composable
fun MixCard(url: String?, title: String, sub: String, modifier: Modifier = Modifier, pressed: Boolean? = null, onClick: () -> Unit) {
    val r = Shape2.cover(ArtDims.MIX_W)
    Box(modifier.size(ArtDims.MIX_W, ArtDims.MIX_H).tilePress(title, pressed, onClick).clip(Shape2.rounded(r))) {
        ArtImage(url, Modifier.matchParentSize(), r)
        // dark in full under the name, so it reads over light art and pressed (80%) too
        Box(Modifier.matchParentSize().background(scrim(0.3f, 0.7f)))
        Column(Modifier.align(Alignment.BottomStart).padding(Space2.gutter)) {
            BasicText(title, style = Type2.title.copy(color = Dark2.text), maxLines = 2, overflow = TextOverflow.Ellipsis)
            BasicText(sub, style = Type2.secondary.copy(color = Accent2.softer(Dark2.text)), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Mood and genre tiles on Search (two per line): a card at the gutter, art under a scrim, the name bottom left. */
@Composable
fun MoodTile(url: String?, title: String, modifier: Modifier = Modifier, pressed: Boolean? = null, onClick: () -> Unit) {
    val r = Shape2.card(LocalScreenCorner.current, ArtDims.MOOD_H)
    Box(modifier.height(ArtDims.MOOD_H).tilePress(title, pressed, onClick).clip(Shape2.rounded(r))) {
        ArtImage(url, Modifier.matchParentSize(), r, BiasAlignment(0f, -0.4f))
        Box(Modifier.matchParentSize().background(scrim(0f)))
        BasicText(title, Modifier.align(Alignment.BottomStart).padding(Space2.gutter), style = Type2.title.copy(color = Dark2.text), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Home quick picks, two per line: a Surface card at the gutter, 64 tall; its 48 art 8 in, at the sixth rule (8), never concentric. */
@Composable
fun SpeedDialCell(url: String?, title: String, modifier: Modifier = Modifier, sub: String = "", playing: Color? = null, pressed: Boolean? = null, thread: String? = null, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    val c = T2.c
    val r = Shape2.card(LocalScreenCorner.current, Space2.row)
    val source = remember { MutableInteractionSource() }
    val down = pressedOf(source, pressed)
    val s = pressScale(down)
    Row(
        modifier.height(Space2.row).graphicsLayer { scaleX = s; scaleY = s }
            .background(homeCardFill(down), Shape2.rounded(r))
            .tap(source, title, true, onLongClick = onLongClick, onClick = onClick).padding(Space2.s),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (narrowScreen()) Space2.s else Space2.m),
    ) {
        // a video: its whole 16:9 picture letterboxed in the square slot, so every title starts at the same place (2026-12-24, the user)
        if (com.wetune.youtube.isVideoArt(url)) Box(Modifier.size(RowDims.ART), contentAlignment = Alignment.Center) {
            ArtImage(url, Modifier.size(RowDims.ART, RowDims.ART * 9 / 16), Shape2.cover(RowDims.ART * 9 / 16))
        } else TileArt(url, thread, RowDims.ART, Shape2.cover(RowDims.ART))
        Column(Modifier.weight(1f)) {
            BasicText(title, style = Type2.row.copy(color = playing ?: c.text), maxLines = if (sub.isBlank()) 2 else 1, overflow = TextOverflow.Ellipsis)
            if (sub.isNotBlank()) BasicText(sub, style = Type2.secondary.copy(color = subInk(playing ?: c.text)), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Home's card material (the Speed dial cells; 2026-12-11, the user: a faint neutral frost, no outline; the Continue strip above takes the plain fill); pressed = the plain fill. */
@Composable
fun homeCardFill(down: Boolean): Color = T2.c.fill.let { if (down) it else it.copy(alpha = it.alpha * 0.5f) }

/**
 * Liked songs and Downloads (direction C, 2026-12-24, the user): a full-width card at the gutter on Home's frost
 * ([homeCardFill], no cover tint), [height] tall (96 in Library, 140 opening the page), its corner concentric with the
 * screen's; at the right a strip of the newest [covers] (up to three, filled from the right) fading into the frost toward
 * the left, so no text sits on art; the [glyph] and name in the title step, the count under it. [onClick] null: not a button.
 */
@Composable
fun EntryTile(glyph: Ic2, glyphTint: Color, title: String, sub: String, modifier: Modifier = Modifier, covers: List<String> = emptyList(), height: Dp = ArtDims.ENTRY_H, pressed: Boolean? = null, onClick: (() -> Unit)? = null) {
    val c = T2.c
    val source = remember { MutableInteractionSource() }
    val down = pressedOf(source, pressed) && onClick != null
    val s = pressScale(down)
    val shape = Shape2.rounded(Shape2.card(LocalScreenCorner.current, height))
    val n = minOf(covers.size, 3)
    Box(
        modifier.fillMaxWidth().height(height).graphicsLayer { scaleX = s; scaleY = s; this.shape = shape; clip = true }
            .background(homeCardFill(down))
            .then(if (onClick != null) Modifier.tap(source, title, true, onClick = onClick) else Modifier)
            .semantics(mergeDescendants = true) {},
    ) {
        if (n > 0) Row(
            // each third of 62% of the card (96 wide in Library's card); the mask runs over the covers there are
            Modifier.align(Alignment.CenterEnd).fillMaxWidth(EntryStrip.WIDTH * n / 3).fillMaxHeight()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent { drawContent(); drawRect(EntryStrip.mask, blendMode = BlendMode.DstIn) },
        ) { covers.take(n).asReversed().forEach { ArtImage(it, Modifier.weight(1f).fillMaxHeight(), RectangleShape, size = height, note = false) } }
        Column(Modifier.align(Alignment.CenterStart).padding(horizontal = Space2.gutter).fillMaxWidth(EntryStrip.TEXT)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space2.s)) {
                Icon2(glyph, glyphTint, Ctl.TINY)
                BasicText(title, style = Type2.title.copy(color = c.text), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            BasicText(sub, Modifier.padding(top = 2.dp), style = Type2.secondary.copy(color = subInk()), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** [EntryTile]'s cover strip: its share of the card's width, and the mask that fades it in from the left (clear to solid by 60%). */
object EntryStrip {
    const val WIDTH = 0.62f
    const val TEXT = 0.5f // the name and count stop at half the card, where the art is still mostly frost
    val mask = Brush.horizontalGradient(0f to Color.Transparent, 0.6f to Color.Black)
}

/** A small stack ([EntryTile], Search's explore cards): [n] squares of [size], the first on top at the right, each a [step] to the left under the one before. */
@Composable
fun CoverStack(n: Int, size: Dp, modifier: Modifier = Modifier, step: Dp = Space2.m, item: @Composable (Int, Modifier) -> Unit) = Box(modifier) {
    repeat(n) { i -> item(i, Modifier.align(Alignment.TopEnd).padding(end = step * i).size(size).zIndex(-i.toFloat())) }
}

/** The entry cards' fill: [base] with up to a quarter of the page [tint], less where it would take the ink under 4.5:1. Pure, so it's tested. */
object EntryLook {
    const val TINT = 0.25f
    const val MIN_CONTRAST = 4.5f

    fun fill(base: Color, tint: Color?, c: Colors2): Color {
        val tint = com.wetune.ui2.Tint.calm(tint, c.frost) ?: return base
        var k = TINT
        while (k > 0f) {
            val f = androidx.compose.ui.graphics.lerp(base, tint.copy(alpha = 1f), k)
            if (inkContrast(f, c) >= MIN_CONTRAST) return f
            k -= 0.05f
        }
        return base
    }

    /** The weaker of the two inks (the title, the translucent count laid over the fill) against [fill]. */
    fun inkContrast(fill: Color, c: Colors2): Float =
        minOf(com.wetune.ui.contrast(c.text.compositeOver(fill), fill), com.wetune.ui.contrast(c.text2.compositeOver(fill), fill))
}

/**
 * Search's top result, the hero of the results (2026-12-11, the user): a card at the 16 gutter, the screen's concentric
 * corner, on its cover's colour, the very one of the page it opens ([rememberFootTint]; neutral till it's known); the [art] big at card − 16,
 * then [content] (the kind, the name, a line, and a primary Play). The card's own tint drives its buttons. [onClick]: the whole card.
 */
@Composable
fun TopResultFrame(art: String?, modifier: Modifier = Modifier, round: Boolean = false, thread: String? = null, label: String = "Open top result", onClick: (() -> Unit)? = null, head: @Composable ColumnScope.() -> Unit, actions: @Composable RowScope.() -> Unit) {
    val r = Shape2.card(LocalScreenCorner.current)
    val shape = Shape2.rounded(r)
    val tint = rememberFootTint(art, keep = false) // never the last result's
    val field by androidx.compose.animation.animateColorAsState(tint ?: T2.c.surface, Motion2.fade(), label = "topTint")
    CompositionLocalProvider(LocalFrostTint provides { tint }, LocalPageField provides tint, LocalColors2 provides T2.c.onField(tint)) {
        Box(modifier.fillMaxWidth().clip(shape).background(field).then(if (onClick != null) Modifier.press2(label, onClick) else Modifier)) {
            Column(Modifier.padding(Space2.gutter), verticalArrangement = Arrangement.spacedBy(Space2.gutter)) {
                // the cover pinned at the card's 16 inset, top and left alike (concentric), whatever the text's length or the
                // kind (2026-12-11, the user): the row aligns to the top; the text centres beside the cover only while it's shorter
                Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(Space2.gutter)) {
                    val size = ArtDims.hero
                    TileArt(art, thread, size, if (round) size / 2 else Shape2.concentric(r, Space2.gutter))
                    Column(Modifier.weight(1f).heightIn(min = size), verticalArrangement = Arrangement.spacedBy(Space2.xs, Alignment.CenterVertically), content = head)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (narrowScreen()) 0.dp else Space2.s), content = actions) // 48 targets already stand apart
            }
        }
    }
}

/** The top result's kind, name and line ([plays] and [tail]: see [PlaysLine]). */
@Composable
fun ColumnScope.TopResultText(kind: String, title: String, sub: String, plays: String = "", tail: String = "", lines: Int = 2) {
    val c = T2.c
    PillTag("Top result · $kind", ink = c.text)
    BasicText(title, style = Type2.largeTitle.copy(color = c.text).let { if (narrowScreen()) it.copy(fontSize = HeaderDims.TITLE, lineHeight = Type2.title.lineHeight * 1.15f) else it }, maxLines = 2, overflow = TextOverflow.Ellipsis)
    if (sub.isNotBlank() || tail.isNotBlank()) PlaysLine(sub, plays, tail, Type2.secondary.copy(color = subInk()), lines)
}

/** Search's top result when it's a song: the hero card, Play (primary), Like, Download, ⋯ at the end. */
@Composable
fun TopResultCard(t: Track, modifier: Modifier = Modifier, playing: Boolean = false, onPlay: () -> Unit, onMore: () -> Unit) = TopResultFrame(
    t.art, modifier,
    head = {
        TopResultText(
            if (com.wetune.youtube.isVideoArt(t.art)) "Video" else "Song", t.title, t.artist, com.wetune.playCount(t),
            listOf(t.album, if (t.durationMs > 0) clock(t.durationMs) else "").filter { it.isNotBlank() }.joinToString(" · "),
            lines = if (com.wetune.Settings.playCounts && t.source == "yt") 1 else 2, // one from the start, so the count's arrival never moves the text
        )
    },
) {
    PlayButton(playing, onClick = onPlay)
    LikeButton(t)
    DownloadButton(t)
    Spacer(Modifier.weight(1f))
    IconButton2(Icons2.More, "More for ${t.title}", tint = T2.c.text2, onClick = onMore)
}
