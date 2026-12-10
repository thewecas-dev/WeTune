package com.wetune.ui.player

import android.os.Build
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.wetune.Playback
import com.wetune.Settings
import com.wetune.sources.Track
import com.wetune.ui.Txt
import com.wetune.ui.Type
import kotlin.math.min

/** The cover styles offered (Customize › Look and Fine-tune); Record has its own two ways (see [coverStyle]). */
val CoverStyles = listOf("plain" to "Plain", "record" to "Record", "edge" to "Full width")

/** The Record cover's two ways (Customize › Fine-tune › Record). */
val RecordVariants = listOf("centre" to "Centre", "sleeve" to "In a sleeve")

/**
 * The cover style drawn: the chosen one, with Record as its way (disc in the centre, or in a sleeve). "edge" (Full
 * width): the cover edge to edge at the very top, fading into the background.
 */
val coverStyle: String get() = drawnCoverStyle(com.wetune.coverCutMigration(Settings.coverStyle))

/** The style drawn for the user-facing [style] key, given the Record [variant]. */
fun drawnCoverStyle(style: String, variant: String = Settings.recordVariant): String =
    if (style == "record") (if (variant == "sleeve") "sleeve" else "disc") else style

/** Styles drawn inside the cover's own rounded rect: the cover layer clips them itself. */
fun coverClips(style: String) = style == "plain" || style == "edge"

/** The cover's outline: plain rounded corners. */
@Suppress("UNUSED_PARAMETER")
fun Corners.shapeFor(style: String): Shape = shape()

/**
 * The cover in its [style], inside the cover's rect. [art] draws the artwork (and the animated cover over it) filling
 * whatever box it's given. Moving styles move only while music plays and hold still otherwise.
 */
@Composable
fun StyledCover(t: Track, style: String, corners: Corners, art: @Composable () -> Unit) {
    when (style) {
        "disc" -> Disc(t, art)
        "sleeve" -> Record(t, corners, art)
        else -> art()
    }
}


/** Degrees turned, one turn per [ms] while [on]; holds where it is otherwise. */
@Composable
private fun spin(ms: Int, on: Boolean): State<Float> =
    turning(ms, on)

/** Whether the animated cover is showing for [t] (round styles stop turning then: a spinning video is hard to watch). */
private fun videoShowing(t: Track) = Settings.npVideoCover && NowPlaying.videoOn && NowPlaying.videoFor == t.id

/**
 * The playlist pages' art: [left] and [right] fanned out behind [art]. [fan] 0..1 is how far they
 * have come out from behind it (1 = resting; read in draw only); [shadow] the front cover's shadow.
 */
@Composable
fun StackedCovers(left: String?, right: String?, shape: Shape, fan: () -> Float = { 1f }, shadow: androidx.compose.ui.unit.Dp = 18.dp, art: @Composable () -> Unit) {
    val dim = remember { ColorFilter.tint(Color.Black.copy(alpha = 0.5f), BlendMode.SrcAtop) }
    Box(Modifier.fillMaxSize()) {
        listOf(left to -1f, right to 1f).forEach { (a, side) ->
            if (a != null) AsyncImage(
                a, null, contentScale = ContentScale.Crop, colorFilter = dim,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    val f = fan()
                    scaleX = 0.88f; scaleY = 0.88f
                    translationX = side * size.width * 0.16f * f; rotationZ = side * 7f * f
                    this.shape = shape; clip = true
                },
            )
        }
        Box(Modifier.fillMaxSize().shadow(shadow, shape, ambientColor = Color.Black, spotColor = Color.Black).clip(shape)) { art() }
    }
}

/** Disc: the cover as a round disc with a clear centre hole and hub, turning once every 30 s while music plays. */
@Composable
private fun Disc(t: Track, art: @Composable () -> Unit) {
    val turn = spin(30_000, Playback.playing && !videoShowing(t))
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val d = min(maxWidth.value, maxHeight.value).dp
        Box(
            Modifier.size(d).shadow(16.dp, CircleShape, ambientColor = Color.Black, spotColor = Color.Black)
                .graphicsLayer { rotationZ = turn.value; shape = CircleShape; clip = true; compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    val r = size.minDimension / 2f
                    drawCircle(Color.White.copy(alpha = 0.22f), r * 0.30f) // the hub
                    drawCircle(Color.Black.copy(alpha = 0.22f), r * 0.30f, style = Stroke(r * 0.012f))
                    drawCircle(Color.Black, r * 0.12f, blendMode = BlendMode.Clear) // the hole: the background shows through
                },
        ) { art() }
    }
}

/**
 * Sleeve and record: the sleeve (the cover in its own shape) with the record slid half out to its right (94 % of the
 * sleeve's shorter side, the cover as its label), turning once every 12 s while music plays. Both fit the cover's space.
 */
@Composable
private fun Record(t: Track, corners: Corners, art: @Composable () -> Unit) {
    val turn = spin(12_000, Playback.playing)
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
        val r = maxWidth / maxHeight // the cover's shape, width / height
        val k = 0.94f * min(1f, 1f / r) // record ÷ sleeve width
        // sleeve width: the record's outer half still fits on the right, and the sleeve's height fits
        val sw = min(maxWidth.value / (1f + k / 2f), maxHeight.value * r).dp
        val sleeveSize = androidx.compose.ui.unit.DpSize(sw, sw / r); val disc = sw * k; val sleeve = sw
        // the record, centred on the sleeve's right edge
        Box(
            Modifier.offset(x = sleeve - disc / 2f).size(disc)
                .shadow(14.dp, CircleShape, ambientColor = Color.Black, spotColor = Color.Black)
                .graphicsLayer { rotationZ = turn.value; shape = CircleShape; clip = true }
                .drawBehind {
                    val r = size.minDimension / 2f
                    drawCircle(Color(0xFF111113), r)
                    var g = r * 0.97f // grooves, 1.8 % apart, out to the label
                    while (g > r * 0.40f) { drawCircle(Color(0xFF1C1C20), g, style = Stroke(r * 0.012f)); g -= r * 0.036f }
                },
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(t.art, null, Modifier.size(disc * 0.38f).clip(CircleShape), contentScale = ContentScale.Crop)
            Box(Modifier.size(disc * 0.03f).background(Color(0xFF0A0A0C), CircleShape))
        }
        val sleeveShape = corners.scale(sw.value / maxWidth.value).shape() // the cover's corners, at the sleeve's size
        Box(Modifier.size(sleeveSize).shadow(14.dp, sleeveShape, ambientColor = Color.Black, spotColor = Color.Black).clip(sleeveShape)) { art() }
    }
}

