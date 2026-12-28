package com.wetune.ui2.kit

import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.wetune.ui.player.AlwaysOn
import com.wetune.ui2.*
import com.wetune.ui2.np.B3

/**
 * The one loading look (2026-12-17, the user: "like in Now Playing the background colour of the Lyrics / Queue / Audio buttons"):
 * [B3]'s fill, a faint light layer (dark ink in the light theme), over the frost's colour ([LocalFrostTint]) as the buttons' is over the
 * room's. On a page of that colour (album, mood) only the fill shows; on a plain one it brings the song's colour. Pure, so it's tested.
 */
object SkeletonLook {
    const val PERIOD_NS = 2_600_000_000L
    private const val ALPHA = 0.72f // the frosted buttons'
    private const val MOVING = 0.7f // of the period; then it rests
    val BAND = 240.dp

    fun fill(c: Colors2): Color = if (c.dark) B3.FILL else c.text.copy(alpha = B3.FILL.alpha)

    /** [fill] over [tint] as one colour, see-through unless [solid] (a cover waiting on top of other covers). */
    fun of(tint: Color?, c: Colors2, solid: Boolean = false): Color = fill(c).compositeOver((tint ?: c.frost).copy(alpha = if (solid) 1f else ALPHA))

    /** The sweep's middle, over [of]: about as much again, always lighter. */
    fun sweep(c: Colors2): Color = Color.White.copy(alpha = if (c.dark) 0.07f else 0.4f)

    /** The sweep's left edge on a screen [width] wide at [ns]; off screen while it rests. */
    fun sweepX(ns: Long, width: Float, band: Float): Float = -band + (width + band) * (ns.mod(PERIOD_NS).toFloat() / PERIOD_NS / MOVING).coerceAtMost(1f)
}

private var sweepNs by mutableLongStateOf(0L) // the frame's own time, so every skeleton is at the same point of one sweep

/** Runs the sweep while this skeleton can be seen; false with Reduce motion (no sweep at all). */
@Composable
private fun sweeps(): Boolean {
    if (reducedMotion()) return false
    val life by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val run = life.isAtLeast(Lifecycle.State.STARTED) && !LocalRoomUp.current() && LocalSheets.current?.isOpen != true && !AlwaysOn.on
    LaunchedEffect(run) { while (run) withInfiniteAnimationFrameNanos { sweepNs = it } }
    return true
}

/** A loading shape: [SkeletonLook] and the shared sweep. Only redraws, never recomposes. */
@Composable
fun Modifier.skeleton(shape: Shape): Modifier {
    val c = T2.c
    val tint = LocalFrostTint.current
    val moves = sweeps()
    val at = remember { arrayOfNulls<LayoutCoordinates>(1) }
    // its own layer: the sweep redraws the skeletons alone, never the page round them (the glass's backdrop: it re-blurred every frame)
    return onPlaced { at[0] = it }.graphicsLayer().drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val glow = SkeletonLook.sweep(c).let { listOf(it.copy(alpha = 0f), it, it.copy(alpha = 0f)) }
        val band = SkeletonLook.BAND.toPx()
        onDrawBehind {
            drawOutline(outline, SkeletonLook.of(tint(), c))
            val lc = at[0]?.takeIf { moves && it.isAttached } ?: return@onDrawBehind
            val x = SkeletonLook.sweepX(sweepNs, lc.findRootCoordinates().size.width.toFloat(), band) - lc.positionInRoot().x
            if (x < size.width && x + band > 0f) drawOutline(outline, Brush.linearGradient(glow, Offset(x, 0f), Offset(x + band, 0f)))
        }
    }
}

/** The same colour, still: behind a picture that isn't in yet. */
@Composable
internal fun Modifier.skeletonFill(shape: Shape, solid: Boolean = false): Modifier {
    val c = T2.c
    val tint = LocalFrostTint.current
    return drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        onDrawBehind { drawOutline(outline, SkeletonLook.of(tint(), c, solid)) }
    }
}

/** A skeleton list item: it fades out where it is while the content fades in ([skeletonIn]). */
internal fun LazyItemScope.skeletonOut(): Modifier = Modifier.animateItem(fadeInSpec = null, placementSpec = null, fadeOutSpec = Motion2.fade())

/** A list item that takes a skeleton's place. */
internal fun LazyItemScope.skeletonIn(): Modifier = Modifier.animateItem(fadeInSpec = Motion2.fade(), placementSpec = null, fadeOutSpec = null)

/** One line of text in [style]: a bar in the middle of the line's own height, so the words land where it was. */
@Composable
private fun SkeletonLine(style: TextStyle, share: Float, bar: Dp) = Box(Modifier.fillMaxWidth().height(with(LocalDensity.current) { style.lineHeight.toDp() }), contentAlignment = Alignment.CenterStart) {
    Box(Modifier.fillMaxWidth(share).height(bar).skeleton(Shape2.rounded(Shape2.FLOOR)))
}

@Composable
private fun SkeletonText(title: Float, sub: Float?, modifier: Modifier = Modifier) = Column(modifier) {
    SkeletonLine(Type2.row, title, Space2.m)
    if (sub != null) SkeletonLine(Type2.secondary, sub, Space2.s)
}

/** A tile: the cover (or an artist's circle) and its lines. */
@Composable
fun SkeletonTile(size: Dp = ArtDims.TILE, round: Boolean = false) =
    Column(Modifier.width(size), verticalArrangement = Arrangement.spacedBy(Space2.s)) {
        Box(Modifier.size(size).skeleton(if (round) CircleShape else Shape2.rounded(Shape2.cover(size))))
        if (round) Box(Modifier.fillMaxWidth(0.7f).align(Alignment.CenterHorizontally)) { SkeletonText(1f, null) } else SkeletonText(0.7f, 0.45f)
    }

/** A [MixCard]. */
@Composable
internal fun SkeletonMix() = Box(Modifier.size(ArtDims.MIX_W, ArtDims.MIX_H).skeleton(Shape2.rounded(Shape2.cover(ArtDims.MIX_W))))

@Composable
fun SkeletonVideo(modifier: Modifier = Modifier, width: Dp = ArtDims.VIDEO_W) = Column(modifier.width(width), verticalArrangement = Arrangement.spacedBy(Space2.s)) {
    val h = width * 9 / 16
    Box(Modifier.size(width, h).skeleton(Shape2.rounded(Shape2.cover(h))))
    SkeletonText(0.7f, 0.45f)
}

/** A 64 tall card: a Speed dial cell, a mood tile. */
@Composable
fun SkeletonCell(modifier: Modifier = Modifier) = Box(modifier.height(Space2.row).skeleton(Shape2.rounded(Shape2.card(LocalScreenCorner.current, Space2.row))))

/** A list row. [number]: an album's, with the track number in the cover's place. */
@Composable
fun SkeletonRow(modifier: Modifier = Modifier, round: Boolean = false, number: Boolean = false) =
    Row(modifier.fillMaxWidth().height(Space2.row).padding(start = Space2.gutter, end = Space2.xs), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space2.m)) {
        Box(Modifier.size(RowDims.ART), contentAlignment = Alignment.Center) {
            if (number) Box(Modifier.size(Space2.m).skeleton(Shape2.rounded(Shape2.FLOOR)))
            else Box(Modifier.matchParentSize().skeleton(Shape2.rounded(if (round) RowDims.ART / 2 else RowDims.ART_CORNER)))
        }
        SkeletonText(0.52f, 0.34f, Modifier.weight(1f))
    }

/** A [SectionHeader]'s title. */
@Composable
internal fun SkeletonHeader(modifier: Modifier = Modifier) = Box(modifier.height(Space2.touch + Space2.xs).padding(start = Space2.gutter), contentAlignment = Alignment.CenterStart) {
    Box(Modifier.size(ArtDims.TILE, Space2.gutter).skeleton(Shape2.rounded(Shape2.FLOOR)))
}

/** A [FeatureRow]: the first card and the next one peeking. */
@Composable
internal fun SkeletonFeatures(modifier: Modifier = Modifier) {
    val w = LocalConfiguration.current.screenWidthDp.dp * FEATURE_PEEK
    val h = featureRowHeight()
    Row(modifier.padding(start = Space2.gutter).height(h).wrapContentWidth(Alignment.Start, unbounded = true), horizontalArrangement = Arrangement.spacedBy(Space2.m)) {
        repeat(2) { Box(Modifier.width(w).fillMaxHeight().skeleton(Shape2.rounded(Shape2.card(LocalScreenCorner.current, 48.dp + Space2.gutter * 2)))) }
    }
}

/** Search's top result ([TopResultFrame]): its card. */
@Composable
internal fun SkeletonTopResult(modifier: Modifier = Modifier) =
    Box(modifier.padding(horizontal = Space2.gutter).fillMaxWidth().height(ArtDims.hero + Space2.gutter * 3 + Space2.touch).skeleton(Shape2.rounded(Shape2.card(LocalScreenCorner.current))))
