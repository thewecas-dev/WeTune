package com.wetune.ui2.kit

import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.wetune.ui.player.AlwaysOn
import com.wetune.ui.contrast
import com.wetune.ui2.*
import com.wetune.youtube.Section
import com.wetune.youtube.hiRes
import com.wetune.youtube.isVideoArt
import kotlin.math.ceil

/** The wall's arithmetic. Pure, so it's tested. */
internal object CoverWall {
    const val MIN_LOOP = 4 // a column's loop, so a repeat is off screen before its twin comes in (when there are covers enough)
    const val MAX_LOOP = 5 // and no longer: that's all the covers it loads
    const val SPEED = 8f // dp a second

    /** Columns of [tile] wide enough to cover [width] and run at least a quarter tile off each side. */
    fun columns(width: Float, tile: Float, gap: Float): Int = ceil((width + gap + tile / 2) / (tile + gap)).toInt()

    /**
     * Which of [n] pictures each column loops over, top to bottom (null: a blank tile). Neighbouring columns never share a
     * picture (they pass each other), and no loop holds one twice, so a cover is never beside itself, wrap included.
     */
    fun deal(n: Int, columns: Int): List<List<Int?>> {
        val items = List(n.coerceAtMost(columns * MAX_LOOP)) { it } + List((4 - n).coerceAtLeast(0)) { null } // two pools of two at least
        val pools = (items.size / MIN_LOOP).coerceIn(2, maxOf(2, columns))
        return List(columns) { c ->
            val pool = items.filterIndexed { i, _ -> i % pools == c % pools }
            val turn = c / pools * (pool.size / 2) % pool.size // columns sharing a pool start half of it apart
            pool.drop(turn) + pool.take(turn)
        }
    }

    /** Where a column's first tile sits, in rows (-[loop] until 0), after moving [rows] down (negative: up): one loop on, the same picture again. */
    fun shift(rows: Double, loop: Int): Float = (rows.mod(loop.toDouble()) - loop).toFloat()

    /** A page's square covers, each picture once (YouTube links one at several sizes); video frames are 16:9, so they stay out. */
    fun covers(feed: List<Section>): List<String> =
        feed.flatMap { s -> s.cards.mapNotNull { it.art } + s.tracks.mapNotNull { it.art } }.filter { it.isNotBlank() && !isVideoArt(it) }.distinctBy(::hiRes)
}

/** The emblem on a [BrowseHero]: a stronger shade of the page's [tint], its glyph at 4.5:1 or more. Pure, so it's tested. */
internal object Emblem {
    private const val SAT = 0.45f
    private const val LIGHTNESS = 0.42f // dark theme; less where a bright hue (yellow, green) would wash out the white glyph

    fun fill(tint: Color?, c: Colors2): Color {
        val argb = tint?.toArgb()
        if (argb == null || Accent2.ofTint(argb, c.dark) == null) return lerp(tint ?: c.frost.copy(alpha = 1f), c.text, if (c.dark) 0.14f else 0.08f)
        if (!c.dark) return Accent2.lightPrimary(tint)!! // the Play button's own fill there
        return generateSequence(LIGHTNESS) { it - 0.01f }.map { Color.hsl(Accent2.hue(argb), SAT, it) }.first { contrast(Color.White, it) >= 4.5f }
    }

    fun ink(tint: Color?, c: Colors2): Color = if (tint == null || contrast(Color.White, fill(tint, c)) < 4.5f) c.text else Color.White
}

/** True while Now Playing is over the page, even partly (the shell's). */
internal val LocalRoomUp = staticCompositionLocalOf<() -> Boolean> { { false } }

/** [BrowseHero]'s item key in its list: the parallax follows that item. */
internal const val BROWSE_HEAD = "head" // not "hero": that key is Home's player, which hides the mini player

/**
 * The top of every browse page (a mood or genre, all moods, New releases, Charts, Podcasts; 2026-12-17, the user): a wall
 * of [count] pictures in staggered columns, off the screen's top and sides, drifting slowly and melting into whatever the
 * page sits on; the page's [glyph] on its foot, then the [title], [line] and Play / Shuffle, centred.
 * [tint]: the page's colour, the one the page sits on; null (not known yet, or a neutral page): the neutral frost.
 * [tile] fills its box with picture n, null: a blank one. [actions]: keep their row (its height is held while the page loads).
 */
@Composable
internal fun BrowseHero(
    list: LazyListState, bleed: Dp, title: String, glyph: Ic2, tint: Color?, count: Int, line: String? = null,
    actions: Boolean = false, onShuffle: (() -> Unit)? = null, onPlay: (() -> Unit)? = null, tile: @Composable BoxScope.(index: Int?, size: Dp) -> Unit,
) {
    val c = T2.c
    val screen = LocalConfiguration.current
    val wide = screen.screenWidthDp > screen.screenHeightDp
    // 2026-12-17, the user: the emblem is the page's own colour, never the mood's; all three change together ([pageTint]'s fade)
    val page by animateColorAsState(tint ?: c.bg, Motion2.fade(), label = "page")
    val emblem by animateColorAsState(Emblem.fill(tint, c), Motion2.fade(), label = "emblem")
    val ink by animateColorAsState(Emblem.ink(tint, c), Motion2.fade(), label = "emblemInk")
    val shape = Shape2.rounded(Shape2.card(LocalScreenCorner.current, EMBLEM))
    val wallH = screen.screenHeightDp.dp * (if (wide) WALL_WIDE else if (actions) WALL else WALL_BARE)
    Box(
        // up under the status bar, as Home's cover: placed the top padding higher, taking that much less in the list
        Modifier.fillMaxWidth().layout { m, cs ->
            val up = bleed.roundToPx()
            val p = m.measure(cs)
            layout(p.width, (p.height - up).coerceAtLeast(0)) { p.place(0, -up) }
        },
    ) {
        Wall(list, count, screen.screenWidthDp.dp, wallH, (if (wide) screen.screenHeightDp * TILE_WIDE else screen.screenWidthDp * TILE).dp, tile)
        // the page colour over the top, so the status icons and the back button read on any cover, in either theme
        Box(Modifier.fillMaxWidth().height(bleed * SHADE_REACH).background(Brush.verticalGradient(0f to page.copy(alpha = SHADE), 0.4f to page.copy(alpha = SHADE), 1f to page.copy(alpha = 0f))))
        Column(Modifier.fillMaxWidth().padding(top = wallH - EMBLEM, start = Space2.gutter, end = Space2.gutter, bottom = Space2.s), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(EMBLEM).background(emblem, shape).border(Dp.Hairline, c.separator, shape), contentAlignment = Alignment.Center) { Icon2(glyph, ink, Space2.xl) }
            BasicText(title, Modifier.padding(top = Space2.m).titleWatch(), style = Type2.hero.copy(color = c.text, textAlign = TextAlign.Center), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (line != null) BasicText(line, Modifier.padding(top = Space2.xs), style = Type2.secondary.copy(color = c.text2, textAlign = TextAlign.Center), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (actions) Row(Modifier.padding(top = Space2.gutter).widthIn(max = ACTIONS_MAX).fillMaxWidth().height(Space2.touch), horizontalArrangement = Arrangement.spacedBy(Space2.m, Alignment.CenterHorizontally)) {
                if (onPlay != null) PlayButton(false, if (onShuffle != null) Modifier.weight(1f) else Modifier.fillMaxWidth(0.5f), onClick = onPlay)
                if (onShuffle != null) PillButton(Icons2.Shuffle, "Shuffle", Modifier.weight(1f), onClick = onShuffle)
            }
        }
    }
}

/** The wall itself: decoration, so TalkBack skips it. One clock; a column is one layer that moves, nothing recomposes or redraws. */
@Composable
private fun Wall(list: LazyListState, count: Int, width: Dp, height: Dp, size: Dp, tile: @Composable BoxScope.(Int?, Dp) -> Unit) {
    val gap = Space2.m
    val pitch = size + gap
    val columns = CoverWall.columns(width.value, size.value, gap.value)
    val loops = remember(count, columns) { CoverWall.deal(count, columns) }
    val shown = ceil(height / pitch).toInt() + 1 // tiles on screen at most
    val scrolled = { -(list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == BROWSE_HEAD }?.offset ?: 0) }
    val px = with(LocalDensity.current) { height.toPx() }
    val gone by remember(list, px) { derivedStateOf { scrolled() >= px } }
    val life by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val run = !gone && !reducedMotion() && life.isAtLeast(Lifecycle.State.STARTED) && !LocalRoomUp.current() && LocalSheets.current?.isOpen != true && !AlwaysOn.on
    var ns by remember { mutableLongStateOf(0L) } // read in the columns' layers only
    LaunchedEffect(run) {
        var last = 0L
        // 30 a second at most: each step also re-blurs the glass over the wall
        while (run) withInfiniteAnimationFrameNanos { if (last == 0L) last = it else if (it - last >= STEP_NS) { ns += it - last; last = it } }
    }
    Box(
        Modifier.fillMaxWidth().height(height).clearAndSetSemantics {}.clipToBounds()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent { drawContent(); drawRect(WallFade, blendMode = BlendMode.DstIn) },
    ) {
        loops.forEachIndexed { c, loop ->
            Column(
                Modifier.align(Alignment.TopCenter).offset(x = pitch * (c - (columns - 1) / 2f)).wrapContentHeight(Alignment.Top, unbounded = true).requiredWidth(size)
                    .graphicsLayer {
                        val way = if (c % 2 == 0) 1 else -1 // neighbours pass each other
                        val rows = way * (STAGGER + ns / 1e9 * CoverWall.SPEED / pitch.value) + PARALLAX * scrolled() / pitch.toPx()
                        translationY = CoverWall.shift(rows, loop.size) * pitch.toPx()
                    },
                verticalArrangement = Arrangement.spacedBy(gap),
            ) { repeat(loop.size + shown) { i -> Box(Modifier.size(size)) { tile(loop[i % loop.size], size) } } }
        }
    }
}

// shares of the screen: with the title (and buttons) under it the hero is about half a phone's height (2026-12-17, the user: a bit taller)
internal const val WALL = 0.36f
internal const val WALL_BARE = 0.4f
private const val WALL_WIDE = 0.28f
internal const val TILE = 0.296f // of the width: four columns, the outer two half off the sides
private const val TILE_WIDE = 0.2f // of the height
private const val STAGGER = 0.2 // rows, each way
private const val PARALLAX = 0.25f // the pictures lag the page by a quarter
private const val STEP_NS = 32_000_000L // a hair under 1/30 s, so a 60 Hz screen steps every second frame
private const val SHADE = 0.6f
private const val SHADE_REACH = 0.75f // of the status and title bars: the back button has its own frost
private val EMBLEM = 56.dp
private val ACTIONS_MAX = 360.dp
// eased to nothing at the foot (footFade's curve, from higher up)
private val WallFade = Brush.verticalGradient(*(0..8).map { i -> val x = i / 8f; (0.58f + 0.42f * x) to Color.Black.copy(alpha = 1f - x * x * (3f - 2f * x)) }.toTypedArray())
