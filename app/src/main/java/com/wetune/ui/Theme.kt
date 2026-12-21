package com.wetune.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.wetune.R
import com.wetune.Settings

/** Design spec §2. Neutral surfaces; the cover never tints UI, it only glows faintly behind Now Playing. */
@Immutable
data class WeColors(
    val dark: Boolean,
    val bg: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val frost: Color, // tint over the blurred backdrop
    val frostSolid: Color, // devices without blur (Android 11 and older)
    val on: Color,
    val onSecondary: Color,
    val onTertiary: Color,
    val separator: Color,
    val chip: Color, // translucent circle behind small icon buttons
    val primary: Color, // play, selected pills / tab
    val onPrimary: Color,
    val liked: Color,
    val success: Color,
)

val Dark = WeColors(
    dark = true, bg = Color.Black, surface = Color(0xFF1C1C1E), surfaceHigh = Color(0xFF3A3A3C),
    frost = Color(0x9E1E1E20), frostSolid = Color(0xF21C1C1E), on = Color.White, onSecondary = Color(0xFF98989F),
    onTertiary = Color(0xFF636366), separator = Color(0x14FFFFFF), chip = Color(0x1FFFFFFF),
    primary = Color(0xFFF2F2F2), onPrimary = Color.Black, liked = Color(0xFFFF6B5E), success = Color(0xFF30D158),
)

val Light = WeColors(
    dark = false, bg = Color(0xFFF2F2F7), surface = Color.White, surfaceHigh = Color(0xFFE5E5EA),
    frost = Color(0xB8FFFFFF), frostSolid = Color(0xF7F9F9FB), on = Color.Black, onSecondary = Color(0xFF6C6C70),
    onTertiary = Color(0xFF8E8E93), separator = Color(0x1F3C3C43), chip = Color(0x14000000),
    primary = Color(0xFF1C1C1E), onPrimary = Color.White, liked = Color(0xFFFF3B30), success = Color(0xFF34C759),
)

/**
 * One weight of a variable font in assets, built with its own wght axis by Typeface.Builder. Not a res/font Font:
 * Compose applies a resource font's variation through one shared Paint, whose setFontVariationSettings() skips a text
 * equal to the last one it applied, so the same weight loaded twice in a row (a weight like 650 matched to 700 again,
 * or a typeface cache eviction) came back as the font's default, thinnest instance.
 */
@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private class AxisFont(val path: String, override val weight: FontWeight) :
    androidx.compose.ui.text.font.AndroidFont(androidx.compose.ui.text.font.FontLoadingStrategy.Blocking, Loader, FontVariation.Settings(FontVariation.weight(weight.weight))) {
    override val style = androidx.compose.ui.text.font.FontStyle.Normal

    object Loader : TypefaceLoader {
        override fun loadBlocking(context: android.content.Context, font: androidx.compose.ui.text.font.AndroidFont): android.graphics.Typeface =
            (font as AxisFont).let { f ->
                android.graphics.Typeface.Builder(context.assets, f.path).setFontVariationSettings("'wght' ${f.weight.weight}").build()
            }
        override suspend fun awaitLoad(context: android.content.Context, font: androidx.compose.ui.text.font.AndroidFont) = loadBlocking(context, font)
    }
}

private fun variable(path: String) = FontFamily(listOf(200, 300, 400, 500, 600, 700, 800).map { AxisFont(path, FontWeight(it)) })

/** Geist everywhere (OFL, Vercel; assets/fonts/geist-OFL.txt). */
val Geist = variable("fonts/geist.ttf")

val LocalColors = staticCompositionLocalOf { Dark }
object WT {
    val c: WeColors @Composable get() = LocalColors.current
}

fun type(size: TextUnit, weight: Int, color: Color = Color.Unspecified, family: FontFamily = Geist, tracking: TextUnit = (-0.01).em) = TextStyle(
    fontFamily = family, fontSize = size, fontWeight = FontWeight(weight), color = color, letterSpacing = tracking,
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
)

// ---- the one scale (Tier 1): every corner, gap, text size and row height in the app comes from here ----------------

/** Five text sizes, all Geist. */
object TextSize {
    val display = 34.sp
    val title = 21.sp
    val headline = 17.sp
    val body = 15.sp
    val caption = 13.sp
}

/** The styles, each one of the five [TextSize]s. */
object Type {
    val largeTitle = type(TextSize.display, 700, tracking = (-0.02).em)
    val title = type(TextSize.title, 700) // page titles and section headings
    val headline = type(TextSize.headline, 600)
    val row = type(TextSize.body, 500)
    val body = type(TextSize.body, 400)
    val button = type(TextSize.body, 600)
    val sub = type(TextSize.caption, 400)
    val caption = type(TextSize.caption, 600)
}

/** Spec §7: the tweens never bounce; the springs below are the touch feedback (some settle with a little give). */
object Motion {
    val Standard = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val Decelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f) // emphasized-decelerate
    const val SMALL = 200
    const val FOLD = 280
    const val PUSH = 400
    const val GLOW = 600
    fun <T> small(): FiniteAnimationSpec<T> = tween(SMALL, easing = Standard)
    fun <T> fold(): FiniteAnimationSpec<T> = tween(FOLD, easing = Decelerate)
    fun <T> push(): FiniteAnimationSpec<T> = tween(PUSH, easing = Decelerate)
    // springs (dampingRatio, stiffness) for touch feedback
    val pressIn = spring<Float>(1f, 1500f) // press down
    val release = spring<Float>(1f, 400f) // back up, no bounce
    val washIn = spring<Float>(1f, 3000f) // a press wash arriving
    val deepen = spring<Float>(1f, 40f) // a held press wash slowly deepening 10 % → 20 %
    val chip = spring<Float>(1f, 300f) // shuffle / repeat's on chip easing in and out
    val washOut = spring<Float>(1f, 180f) // a row's wash fading
    val washHold = spring<Float>(1f, 200f) // a held row's wash deepening toward the menu
    val likePop = spring<Float>(0.38f, 500f) // like pops back from 0.82
    val likeRing = spring<Float>(1f, 90f) // its ring growing out and fading
    val playMorph = spring<Float>(1f, 700f) // play triangle ↔ pause bars, no overshoot
    val seekGrow = spring<Float>(0.8f, 800f) // seek track 7 → 12 dp on touch
    val seekShrink = spring<Float>(0.9f, 500f)
    val bubbleIn = spring<Float>(0.8f, 900f) // the time bubble
    val bubbleOut = spring<Float>(1f, 700f)
    val glide = spring<Float>(1f, 400f) // a tap on a bar glides the fill there
    val follow = spring<Float>(1f, 2400f) // the fill following a drag
    val knobIn = spring<Float>(1f, 900f) // switch knob stretching while held
    val knobOut = spring<Float>(1f, 600f)
    val knobTravel = spring<Float>(0.62f, 700f)
    val tab = spring<Float>(0.78f, 380f) // nav pill
    val tabPop = spring<Float>(0.45f, 600f) // the new tab's icon popping in from 0.82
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
