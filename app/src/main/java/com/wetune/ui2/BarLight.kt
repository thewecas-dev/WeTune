package com.wetune.ui2

import android.os.SystemClock
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalView
import com.wetune.Playback
import com.wetune.ui2.moments.rememberSweep
import kotlinx.coroutines.delay

/** When a song that should sound and doesn't says so: not at once (most load quickly), then long enough to be seen. Pure, so it's tested. */
object WaitRule {
    const val SHOW_MS = 400L
    const val LEAST_MS = 500L
    const val LONG_MS = 10_000L // "Still loading…"

    /** How much longer it shows once the wait is over, after [shownMs]; paused by the user ([wanted] false): it goes at once. */
    fun left(shownMs: Long, wanted: Boolean): Long = if (wanted) (LEAST_MS - shownMs).coerceAtLeast(0) else 0
}

/**
 * The seek bars' loading light (2026-12-17, the user: nothing said a song was still loading): a soft light running along the bar, in its own shape, at
 * "Finding lyrics…"'s pace ([at]; null under Reduce motion: the whole bar a little brighter). [k]: how much of it shows. Read both while drawing. [long]: it has taken [WaitRule.LONG_MS].
 */
class BarLight(val k: State<Float>, private val at: State<Float>?, val long: Boolean) {
    /** The played part's strength under it: the light brings it back to full. */
    val rest: Float get() = 1f - k.value / 2

    /** The light in [ink] over a bar from [x0] to [x1]. */
    fun brush(ink: Color, x0: Float, x1: Float): Brush {
        val glow = ink.copy(alpha = ink.alpha * k.value)
        val band = (x1 - x0) / 2
        val x = x0 - band + (x1 - x0 + band) * (at ?: return SolidColor(glow.copy(alpha = glow.alpha * STILL))).value
        return Brush.horizontalGradient(listOf(glow.copy(alpha = 0f), glow, glow.copy(alpha = 0f)), startX = x, endX = x + band)
    }

    private companion object { const val STILL = 0.4f }
}

/** The playing song's [BarLight]; no frames run unless it shows. Not [on]: out of sight. */
@Composable
internal fun rememberBarLight(on: Boolean = true): BarLight {
    val loading = on && Playback.loading
    val wanted = Playback.wanted
    var shown by remember { mutableStateOf(false) }
    var long by remember { mutableStateOf(false) }
    val since = remember { longArrayOf(0) }
    LaunchedEffect(loading, wanted, Playback.current?.id) {
        long = false
        if (loading) {
            if (!shown) { delay(WaitRule.SHOW_MS); since[0] = SystemClock.uptimeMillis(); shown = true }
            delay(WaitRule.LONG_MS - WaitRule.SHOW_MS)
            long = true
        } else if (shown) { delay(WaitRule.left(SystemClock.uptimeMillis() - since[0], wanted)); shown = false }
    }
    val view = LocalView.current
    @Suppress("DEPRECATION") // once, in words: the bar's own label changes every second, so it can't be the live region
    LaunchedEffect(shown) { if (shown) view.announceForAccessibility("Loading") }
    val k = animateFloatAsState(if (shown) 1f else 0f, Motion2.fade(), label = "light")
    val lit by remember { derivedStateOf { k.value > 0f } }
    return BarLight(k, if (shown || lit) rememberSweep(reducedMotion()) else null, long)
}
