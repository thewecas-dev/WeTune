package com.wetune.ui2.np

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextPainter
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.wetune.ui2.*
import com.wetune.ui2.kit.HazeMath
import kotlin.math.ceil
import kotlin.math.roundToInt

/*
 * What makes the lyric line read over the full-screen Canvas (2026-12-27, the user: "text based background blur just under
 * the text"): the picture blurred and its bright parts held down, only where the words are. The words' own shape, softened,
 * is the mask: a tiny picture made once per line. The blur is the one the mini player's frost already makes of the room
 * ([Backdrop.frost]; the Canvas is a TextureView, so its frames are in it), so none is added.
 */

/** A row of text's softened shape: [mask]'s alpha, one pixel to [PatchMath.CELL] dp, [PatchMath.PAD] of air round the text; the text is [w] × [h] px. */
internal class TextPatch(val mask: ImageBitmap, val w: Int, val h: Int)

/** The blur runs on this far past the full-screen line's touch area, above and below (there under the mini player). */
internal val PATCH_BLEED = 16.dp

internal object PatchMath {
    const val CELL = 2f // dp
    const val RADIUS = 4 // cells: three box passes reach 3 × this
    const val PAD = RADIUS * 3

    /** The lightest grey left under words in [inks], so they read ([READS] : 1); white ink allows [LIGHTEST], and a dark picture keeps its own colours. */
    fun ceiling(inks: List<Color>): Color = (LIGHTEST downTo 0).map { Color(it, it, it) }.first { g -> inks.all { com.wetune.ui.contrast(it, g) >= READS } }
    const val LIGHTEST = 0x68
    const val READS = 5f // so the English, softer than its line, reads too

    /** The mask's alpha for a softened coverage [v] in a row whose densest is [top] (thin letters cover little of theirs): full under the letters, a long soft foot, so it has no edge and two rows melt into one. */
    fun alpha(v: Int, top: Int): Int { val x = 1f - v.toFloat() / top.coerceAtLeast(1); return ((1f - x * x) * 255f).roundToInt() }
}

/** [text] in one row of [style], as [TextPatch]; made once per text. */
@Composable
internal fun rememberPatch(text: String, style: TextStyle): TextPatch {
    val measurer = rememberTextMeasurer(1)
    val cell = PatchMath.CELL * LocalDensity.current.density
    return remember(text, style, cell, measurer) {
        val l = measurer.measure(text, style.copy(color = Color.White), softWrap = false, maxLines = 1)
        val w = ceil(l.size.width / cell).toInt() + PatchMath.PAD * 2; val h = ceil(l.size.height / cell).toInt() + PatchMath.PAD * 2
        val b = ImageBitmap(w, h)
        Canvas(b).run {
            drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { color = Color.Black })
            translate(PatchMath.PAD.toFloat(), PatchMath.PAD.toFloat()); scale(1f / cell, 1f / cell)
            TextPainter.paint(this, l)
        }
        val px = IntArray(w * h).also { b.readPixels(it) }
        val soft = HazeMath.blur(px, w, h, PatchMath.RADIUS)
        val top = soft.maxOf { it and 0xFF }
        for (i in soft.indices) soft[i] = PatchMath.alpha(soft[i] and 0xFF, top) shl 24
        TextPatch(android.graphics.Bitmap.createBitmap(soft, w, h, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap(), l.size.width, l.size.height)
    }
}

/** [p] where its text is drawn: centred between the gutters, or [slide] along when it's too long ([slideLong]); the row's top at [top]. */
internal fun DrawScope.patch(p: TextPatch, top: Float, slide: Float, alpha: Float) {
    if (alpha <= 0f) return
    val g = Space2.gutter.toPx()
    val spare = size.width - 2 * g - p.w
    val cell = PatchMath.CELL * density
    val x = g + if (spare >= 0f) spare / 2 else spare * slide
    drawImage(
        p.mask, dstOffset = IntOffset((x - PatchMath.PAD * cell).roundToInt(), (top - PatchMath.PAD * cell).roundToInt()),
        dstSize = IntSize((p.mask.width * cell).roundToInt(), (p.mask.height * cell).roundToInt()), alpha = alpha,
    )
}

/** The room blurred and calmed where [masks] draws ([patch]), nothing elsewhere; it runs out at the sides as a long line does. [ceiling] ([PatchMath.ceiling]): nothing under the words is brighter. [veil]: how much of it shows. Below Android 12, or outside the room: a soft shade. */
@Composable
internal fun TextPatches(ceiling: Color, veil: () -> Float = { 1f }, masks: DrawScope.() -> Unit) {
    val bd = LocalRoomBackdrop.current.takeIf { Glass2.FROST }
    var pos by remember { mutableStateOf(Offset.Zero) }
    val within = remember { Paint().apply { blendMode = BlendMode.SrcIn } }
    val hue = remember { Paint().apply { blendMode = BlendMode.Color } }
    // the blur is made again only with a new picture under it (a Canvas frame), not for a line that slides
    val had = remember(bd) { object { var tick = Float.NaN; var frost: GraphicsLayer? = null } }
    val draw by rememberUpdatedState(masks)
    val under by rememberUpdatedState(ceiling)
    Spacer(
        Modifier.fillMaxSize().onGloballyPositioned { pos = it.positionInRoot() }
            .graphicsLayer { alpha = veil(); compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithCache {
                val all = Rect(Offset.Zero, size)
                val sides = softSides(size.width)
                onDrawBehind {
                    draw()
                    if (bd == null) drawRect(SHADE, blendMode = BlendMode.SrcIn)
                    else {
                        if (had.tick != bd.tick || had.frost == null) { had.tick = bd.tick; had.frost = bd.frost(this) }
                        drawIntoCanvas { it.saveLayer(all, within) }
                        had.frost?.let {
                            drawFrost(it, pos - bd.origin)
                            drawRect(under, blendMode = BlendMode.Darken)
                            // held down channel by channel, a red went olive: its own hue back at the new lightness
                            drawIntoCanvas { c -> c.saveLayer(all, hue) }
                            drawFrost(it, pos - bd.origin)
                            drawIntoCanvas { c -> c.restore() }
                        }
                        drawIntoCanvas { it.restore() }
                    }
                    drawRect(sides, blendMode = BlendMode.DstIn)
                }
            },
    )
}

private val SHADE = Color.Black.copy(alpha = 0.6f)
