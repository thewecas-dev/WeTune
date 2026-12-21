package com.wetune.ui2

import android.os.Build
import android.view.RoundedCorner
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

import androidx.compose.ui.unit.dp
import com.wetune.Settings
import kotlin.math.roundToInt

/** Where the screen corner came from, in the order it's looked for. */
enum class CornerSource { Picked, Device, System, Fallback }

data class Corner(val dp: Float, val source: CornerSource)

/**
 * The screen's corner radius. The user's pick (screen_corner > 0) overrides; else the RoundedCorner API (Android 12+),
 * else the framework's rounded_corner_radius dimen, else [FALLBACK]. Some OEMs (the realme RMX3392) report 0 for both.
 */
object ScreenCorner {
    const val FALLBACK = 46f // the user matched their realme by eye at 46 (2026-12-11); a typical modern corner

    fun resolve(pickedDp: Int, apiPx: Int, systemPx: Int, density: Float): Corner = when {
        pickedDp > 0 -> Corner(pickedDp.toFloat(), CornerSource.Picked)
        apiPx > 0 -> Corner(apiPx / density, CornerSource.Device)
        systemPx > 0 -> Corner(systemPx / density, CornerSource.System)
        else -> Corner(FALLBACK, CornerSource.Fallback)
    }

    // what the device reports, read once the window is attached (-1 = not read yet)
    var apiPx by mutableIntStateOf(-1)
    var systemPx by mutableIntStateOf(-1)

    fun read(view: android.view.View) {
        apiPx = if (Build.VERSION.SDK_INT >= 31) view.rootWindowInsets?.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT)?.radius ?: 0 else 0
        val res = android.content.res.Resources.getSystem()
        systemPx = listOf("rounded_corner_radius_bottom", "rounded_corner_radius").firstNotNullOfOrNull { n ->
            res.getIdentifier(n, "dimen", "android").takeIf { it != 0 }?.let(res::getDimensionPixelSize)?.takeIf { it > 0 }
        } ?: 0
    }
}

val LocalScreenCorner = staticCompositionLocalOf { ScreenCorner.FALLBACK.dp }

/** The resolved corner, live with the setting; reads the device after the first frame. */
@Composable
fun rememberScreenCorner(): Corner {
    val view = LocalView.current
    LaunchedEffect(view) { withFrameNanos { }; ScreenCorner.read(view) }
    return ScreenCorner.resolve(Settings.screenCorner, ScreenCorner.apiPx.coerceAtLeast(0), ScreenCorner.systemPx.coerceAtLeast(0), view.resources.displayMetrics.density)
}

/**
 * Match the corner by eye: a line drawn along the real screen edge with the picked radius, and a slider.
 * Saves on Done; "Use device value" stores 0 (device, else the fallback).
 */
@Composable
fun ScreenCornerPicker(onClose: () -> Unit) {
    val c = T2.c
    val start = rememberScreenCorner()
    var v by remember { mutableFloatStateOf(start.dp) }
    BackHandler(onBack = onClose)
    Box(
        Modifier.fillMaxSize().background(c.bg)
            .pointerInput(Unit) { detectTapGestures { } } // the page under it stays still
            .drawBehind {
                val w = 2.dp.toPx()
                val r = v.dp.toPx() - w / 2
                drawRoundRect(c.text, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), CornerRadius(r, r), style = Stroke(w))
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(Modifier.padding(horizontal = Space2.l), horizontalAlignment = Alignment.CenterHorizontally) {
            BasicText("Screen corner", style = Type2.title.copy(color = c.text))
            Spacer(Modifier.height(Space2.s))
            BasicText(
                "Slide until the line follows the curve of your screen's corners.",
                style = Type2.secondary.copy(color = c.text2, textAlign = androidx.compose.ui.text.style.TextAlign.Center),
            )
            Spacer(Modifier.height(Space2.l))
            BasicText("${v.roundToInt()} dp", style = Type2.largeTitle.copy(color = c.text, fontFeatureSettings = "tnum"))
            Spacer(Modifier.height(Space2.m))
            val range = 8f..72f
            com.wetune.ui2.kit.Line2(
                (v - range.start) / (range.endInclusive - range.start), c.text, c.text.copy(alpha = Alpha2.NEUTRAL_TRACK), Modifier.fillMaxWidth(),
                label = "Screen corner ${v.roundToInt()} dp", onChange = { v = (range.start + it * (range.endInclusive - range.start)).roundToInt().toFloat() },
            )
            Spacer(Modifier.height(Space2.s))
            val device = ScreenCorner.resolve(0, ScreenCorner.apiPx.coerceAtLeast(0), ScreenCorner.systemPx.coerceAtLeast(0), 1f)
                .let { if (it.source == CornerSource.Device || it.source == CornerSource.System) "Your phone reports its corner" else "Your phone doesn't report its corner" }
            BasicText(device, style = Type2.caption.copy(color = c.text3))
            Spacer(Modifier.height(Space2.l))
            Row(horizontalArrangement = Arrangement.spacedBy(Space2.s)) {
                com.wetune.ui2.kit.TextButton2("Use device value", color = c.text2) { Settings.screenCorner = 0; onClose() }
                com.wetune.ui2.kit.TextButton2("Done") { Settings.screenCorner = v.roundToInt(); onClose() }
            }
        }
    }
}

