package com.wetune.ui

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Surfaces (dock, mini player, sheets) are flat frost: no shadow, no rim, no lighter top. Only the bare play glyph, which
// has no surface under it, keeps a soft drop so it reads on any cover.

/** The logo peaks around 20 % black; dark pages need a little more for the same lift. */
fun depthAlpha(dark: Boolean, strength: Float = 1f) = ((if (dark) 0.34f else 0.2f) * strength).coerceIn(0f, 0.6f)

/**
 * A soft shadow for a bare glyph with no surface (the Apple-style play button): the glyph itself, black, blurred and
 * dropped. Needs real blur, so Android 12+ only; the blur is a layer effect, redrawn only when the glyph changes.
 * [glyph] draws it in the colour it is given.
 */
@Composable
fun GlyphDepth(size: Dp, strength: Float = 1f, glyph: @Composable (Color) -> Unit) {
    if (android.os.Build.VERSION.SDK_INT < 31) return
    val a = depthAlpha(WT.c.dark, strength)
    // room around the glyph so the blur isn't cut at the layer's edge
    androidx.compose.foundation.layout.Box(
        Modifier.size(size + 16.dp).graphicsLayer {
            translationY = 3.dp.toPx()
            renderEffect = BlurEffect(5.dp.toPx(), 5.dp.toPx(), TileMode.Decal)
        },
        contentAlignment = androidx.compose.ui.Alignment.Center,
    ) { glyph(Color.Black.copy(alpha = a)) }
}
