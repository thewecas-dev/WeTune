package com.wetune.ui2.np

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import com.wetune.ui2.*

/**
 * The full-screen Canvas's overlay (2026-12-11, the user): only a light scrim under the status bar and the full-screen
 * button, so they read on the video. The controls are the app's own mini player at the foot and the room's one top-right
 * button; the old Corner / Floating pill styles are gone. [shown]: 0…1 as the Canvas
 * grows to fill the room; the scrim fades in over the second half.
 */
@Composable
internal fun ImmersiveOverlay(top: Dp, shown: () -> Float) {
    Box(
        Modifier.fillMaxWidth().height(top + Space2.row + Space2.l).graphicsLayer { alpha = Room2.part(shown(), 0.5f, 1f) }
            .background(Brush.verticalGradient(listOf(Dark2.bg.copy(alpha = 0.5f), Color.Transparent))),
    )
}
