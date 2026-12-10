package com.wetune.ui.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.wetune.Settings
import com.wetune.ui.Radius
import com.wetune.ui.Space
import kotlin.math.roundToInt

/*
 * Now Playing sideways: the cover in a left pane, the controls card in the right-hand column. A panel (Lyrics, Queue,
 * Audio) takes the right-hand column on its own card, and the controls card glides under the cover, which shrinks to
 * make room. Portrait never reaches any of this.
 */

/** Wider than tall: Now Playing (and the app) lay out sideways. */
@Composable
fun isWide(): Boolean = LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }

/** The edges the layout keeps clear of sideways: the camera cutout and a side navigation bar. */
@Composable
internal fun wideSides(): WindowInsets = WindowInsets.displayCutout.union(WindowInsets.navigationBars)

/**
 * The sideways split, px. The left pane runs [paneL]..[paneL] + [paneW] (the cover from [coverT] down to [b]); the
 * right-hand column [colL]..[colL] + [colW]; both from [t] down to [b]. [gk] scales the card's gaps on short screens.
 */
internal class Wide(val paneL: Int, val paneW: Int, val colL: Int, val colW: Int, val t: Int, val coverT: Int, val b: Int, val gk: Float)

internal fun Density.wideSplit(w: Int, h: Int, top: Int, bottom: Int, left: Int, right: Int): Wide {
    val g = Space.l.roundToPx()
    val t = top + Space.s.roundToPx(); val b = h - bottom - g
    val coverT = t + Space.xl.roundToPx() // room for the grabber and "Playing from" above the cover
    val paneW = minOf(b - coverT, ((w - left - right) * 0.42f).roundToInt()).coerceAtLeast(1)
    val paneL = left + g; val colL = paneL + paneW + g
    // the card's gaps close up a little on short phones (640 × 360) so it still fits top to bottom
    val gk = ((b - t).toDp().value - 280f).div(120f).coerceIn(0.4f, 1f)
    return Wide(paneL, paneW, colL, (w - right - g - colL).coerceAtLeast(1), t, coverT, b, gk)
}

/** The cover's rect at rest sideways: fitted whole into the left pane at 80 %, centred. */
internal fun Density.wideCover(wd: Wide, art: Float, style: String = coverStyle, aspect: String = Settings.coverAspect): Pair<Rect, Corners> {
    val box = Rect(wd.paneL.toFloat(), wd.coverT.toFloat(), (wd.paneL + wd.paneW).toFloat(), wd.b.toFloat())
    // Full width and Fill the space: the whole pane
    if (style == "edge") return box to Corners.Zero
    val r = if (aspect == "fill") box else {
        val ratio = coverAspect(art, aspect)
        val cw = minOf(box.width, box.height * ratio) * COVER_WIDTH; val ch = cw / ratio
        Rect(box.center.x - cw / 2f, box.center.y - ch / 2f, box.center.x + cw / 2f, box.center.y + ch / 2f)
    }
    return r to Corners.all(Radius.container.toPx())
}

/**
 * Where the cover shows sideways: [rest] as it is, shrinking (same shape, scaled) into the pane's room above the card
 * ([cardTop]) as a panel opens ([p] 0..1). Only its scale and place change, so it's never re-laid out.
 */
internal fun Density.wideSeen(rest: Rect, wd: Wide, cardTop: Int, p: Float): Rect {
    val room = (cardTop - Space.m.toPx() - wd.coverT).coerceAtLeast(0f)
    val boxH = lerp(wd.b - wd.coverT.toFloat(), room, p)
    val z = minOf(1f, wd.paneW / rest.width.coerceAtLeast(1f), boxH / rest.height.coerceAtLeast(1f))
    val cx = lerp(rest.center.x, wd.paneL + wd.paneW / 2f, p); val cy = lerp(rest.center.y, wd.coverT + boxH / 2f, p)
    return Rect(Offset(cx - rest.width * z / 2f, cy - rest.height * z / 2f), Size(rest.width * z, rest.height * z))
}

/**
 * The open panel's own card in the right-hand column: the controls card's look (the same live blur of what's under it,
 * tint or material), no rim, no shine. [blurred] is the controls card's blur, recorded earlier in the same frame.
 */
@Composable
internal fun WidePanelCard(
    blurred: GraphicsLayer, blurOn: Boolean, tone: CardTone?, top: () -> Color, bottom: () -> Color,
    grain: Float, tint: Color, dark: Boolean, radius: Float,
) {
    var at by remember { mutableStateOf(Offset.Zero) }
    val noise = remember { androidx.compose.ui.graphics.ShaderBrush(androidx.compose.ui.graphics.ImageShader(com.wetune.ui.grain, androidx.compose.ui.graphics.TileMode.Repeated, androidx.compose.ui.graphics.TileMode.Repeated)) }
    Box(Modifier.onPlaced { at = it.positionInParent() }.clip(RoundedCornerShape(radius)).drawBehind {
        if (blurOn) translate(-at.x, -at.y) { scale(4f, 4f, pivot = Offset.Zero) { drawLayer(blurred) } }
        if (tone != null) {
            drawRect(Brush.verticalGradient(listOf(top(), bottom())))
            drawRect(noise, alpha = grain, blendMode = androidx.compose.ui.graphics.BlendMode.Overlay)
        } else { drawRect(tint); drawRect(noise, alpha = (if (dark) 0.5f else 0.3f) * com.wetune.ui.grainK()) } // no card: the navbar's frost
    })
}

/**
 * Sideways, the room each side of a page of rows (Search, You, Settings) that keeps it at most [max] wide and centred,
 * so rows don't stretch across the whole screen; 0 in portrait.
 */
@Composable
fun wideGutter(max: androidx.compose.ui.unit.Dp = 720.dp): androidx.compose.ui.unit.Dp =
    if (!isWide()) 0.dp else ((LocalConfiguration.current.screenWidthDp.dp - max) / 2).coerceAtLeast(0.dp)
