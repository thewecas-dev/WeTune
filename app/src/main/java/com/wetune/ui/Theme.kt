package com.wetune.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.wetune.Settings

/** Neutral surfaces; the cover never tints UI, it only glows faintly behind Now Playing. */
@Immutable
data class WeColors(val dark: Boolean, val bg: Color, val on: Color)

val Dark = WeColors(dark = true, bg = Color.Black, on = Color.White)
val Light = WeColors(dark = false, bg = Color(0xFFF2F2F7), on = Color.Black)

/**
 * One weight of a variable font in assets, built with its own wght axis by Typeface.Builder. Not a res/font Font:
 * Compose applies a resource font's variation through one shared Paint, whose setFontVariationSettings() skips a text
 * equal to the last one it applied, so the same weight loaded twice in a row (a weight like 650 matched to 700 again,
 * or a typeface cache eviction) came back as the font's default, thinnest instance.
 */
@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private class AxisFont(val path: String, override val weight: FontWeight, override val style: androidx.compose.ui.text.font.FontStyle) :
    androidx.compose.ui.text.font.AndroidFont(androidx.compose.ui.text.font.FontLoadingStrategy.Blocking, Loader, FontVariation.Settings(FontVariation.weight(weight.weight))) {
    object Loader : TypefaceLoader {
        override fun loadBlocking(context: android.content.Context, font: androidx.compose.ui.text.font.AndroidFont): android.graphics.Typeface =
            (font as AxisFont).let { f ->
                android.graphics.Typeface.Builder(context.assets, f.path).setFontVariationSettings("'wght' ${f.weight.weight}").build()
            }
        override suspend fun awaitLoad(context: android.content.Context, font: androidx.compose.ui.text.font.AndroidFont) = loadBlocking(context, font)
    }
}

private fun variable(path: String, style: androidx.compose.ui.text.font.FontStyle) = listOf(200, 300, 400, 500, 600, 700, 800).map { AxisFont(path, FontWeight(it), style) }

/** Geist everywhere, upright and its own italic (OFL, Vercel; assets/fonts/geist-OFL.txt covers both). */
val Geist = FontFamily(variable("fonts/geist.ttf", androidx.compose.ui.text.font.FontStyle.Normal) + variable("fonts/geist-italic.ttf", androidx.compose.ui.text.font.FontStyle.Italic))

val LocalColors = staticCompositionLocalOf { Dark }
object WT {
    val c: WeColors @Composable get() = LocalColors.current
}

object Motion {
    val Decelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f) // emphasized-decelerate
    const val GLOW = 600
}

@Composable
fun WeTheme(content: @Composable () -> Unit) {
    val dark = when (Settings.theme) { "light" -> false; "dark" -> true; else -> isSystemInDarkTheme() }
    val c = if (dark) Dark else Light
    CompositionLocalProvider(
        LocalColors provides c,
        LocalTextSelectionColors provides TextSelectionColors(c.on, c.on.copy(alpha = 0.25f)),
        content = content,
    )
}
