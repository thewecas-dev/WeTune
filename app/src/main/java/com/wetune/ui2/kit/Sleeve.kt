package com.wetune.ui2.kit

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import coil3.request.ImageRequest
import coil3.size.Precision
import com.wetune.ui2.Shape2
import com.wetune.youtube.isVideoArt
import com.wetune.youtube.tinyArt

/** One picture on a sleeve, in quarters of its side: at ([x], [y]), [span] wide and tall. */
data class SleeveSlot(val x: Int, val y: Int, val span: Int, val art: String?)

/**
 * The 10 most played songs' sleeve (2026-12-27, the user), made from their pictures, the most played first. Every picture shows
 * once: songs from one album share theirs, at the higher song's place. Videos' pictures come after the square covers (so the big
 * places go to those, and a video's is the first to give way) and are shown whole, never cropped square ([SquarePicture]). The square is
 * filled exactly by 10 pictures (two big), 7 (three), 4 or 1; with a number between, the least played ones stay off. Pure, so it's tested.
 */
object Sleeve {
    private val QUARTERS = listOf(0 to 0, 2 to 2, 2 to 0, 0 to 2)

    /** The same picture at any size. */
    fun key(art: String): String = tinyArt(art) ?: art
    fun distinct(arts: List<String?>): List<String> = arts.filterNotNull().distinctBy(::key).sortedBy(::isVideoArt)

    fun slots(arts: List<String?>): List<SleeveSlot> {
        val all = distinct(arts)
        val n = listOf(10, 7, 4).firstOrNull { it <= all.size } ?: return listOf(SleeveSlot(0, 0, 4, all.firstOrNull()))
        val big = (16 - n) / 3
        return QUARTERS.take(big).mapIndexed { i, (x, y) -> SleeveSlot(x, y, 2, all[i]) } +
            QUARTERS.drop(big).flatMap { (x, y) -> (0..3).map { x + it % 2 to y + it / 2 } }.mapIndexed { i, (x, y) -> SleeveSlot(x, y, 1, all[big + i]) }
    }
}

/** [arts]' [Sleeve], [size] square. Every place is there from the start, so nothing moves as the pictures come in. */
@Composable
internal fun SleeveArt(arts: List<String?>, size: Dp, corner: Dp, modifier: Modifier = Modifier) {
    val slots = remember(arts) { Sleeve.slots(arts) }
    val d = LocalDensity.current
    val px = with(d) { size.roundToPx() }
    fun edge(i: Int) = px * i / 4 // whole pixels: no hairline between two covers
    Box(modifier.size(size).clip(Shape2.rounded(corner)).clearAndSetSemantics {}) {
        slots.forEach { s ->
            key(s.x, s.y) {
                val w = with(d) { (edge(s.x + s.span) - edge(s.x)).toDp() }; val h = with(d) { (edge(s.y + s.span) - edge(s.y)).toDp() }
                SquarePicture(s.art, maxOf(w, h), Modifier.offset { IntOffset(edge(s.x), edge(s.y)) }.size(w, h))
            }
        }
    }
}

/** A cover filling a square of [size]; a video's picture whole across its middle (16:9), over its own colours, very soft. */
@Composable
internal fun SquarePicture(art: String?, size: Dp, modifier: Modifier = Modifier) {
    val tiny = with(LocalDensity.current) { size.roundToPx() } <= TINY_PX
    val url = remember(art, tiny) { if (tiny) art?.let { tinyArt(it) ?: it } else art }
    if (!isVideoArt(art)) return ArtImage(url, modifier, RectangleShape, size = size)
    val none = remember(art) { mutableStateOf(false) }
    Box(modifier.clipToBounds().skeletonFill(RectangleShape, false).then(if (none.value) Modifier.note() else Modifier), contentAlignment = Alignment.Center) {
        val ctx = coil3.compose.LocalPlatformContext.current
        val soft = remember(art) { ImageRequest.Builder(ctx).data(tinyArt(art!!) ?: art).size(8).precision(Precision.EXACT).memoryCacheKey("soft:$art").build() } // a few pixels, stretched: soft on every Android, no blur pass
        coil3.compose.AsyncImage(soft, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        coil3.compose.AsyncImage(url, null, Modifier.fillMaxWidth().aspectRatio(16f / 9f), contentScale = ContentScale.Crop, onSuccess = { none.value = false }, onError = { none.value = true })
    }
}

internal const val TINY_PX = 180 // what tinyArt asks for
