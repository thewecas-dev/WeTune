package com.wetune.ui2.kit

import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import com.wetune.ui2.Glass2

/**
 * A [radius] blur (as `Modifier.blur(radius, Rectangle)`) drawn at 1/[k] size and scaled back up, as the cover wash and the frost
 * do: the same soft picture from 1/k² of the pixels. A RenderEffect is redone whenever its layer or its clip changes (a scroll, a
 * fade, an image arriving), so a big full-size one cost a whole-screen blur on each of those frames. Only for content that is
 * soft anyway (a small decode, a blurred field): [k] px become one before the blur. API 31+ (RenderEffect); the caller decides.
 */
fun Modifier.lowBlur(radius: Dp, k: Int = LOW_BLUR) = layout { m, cs ->
    val p = m.measure(Constraints.fixed((cs.maxWidth / k).coerceAtLeast(1), (cs.maxHeight / k).coerceAtLeast(1)))
    layout(cs.maxWidth, cs.maxHeight) {
        p.placeWithLayer(0, 0) { scaleX = cs.maxWidth / p.width.toFloat(); scaleY = cs.maxHeight / p.height.toFloat(); transformOrigin = TransformOrigin(0f, 0f) }
    }
}.graphicsLayer {
    val r = Glass2.smallRadius(radius.toPx(), k.toFloat()) // the same gaussian as [radius] at full size
    renderEffect = BlurEffect(r, r, TileMode.Clamp); clip = true // BlurredEdgeTreatment.Rectangle
}

const val LOW_BLUR = 8
