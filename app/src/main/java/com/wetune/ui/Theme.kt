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
/** The cover tone inside Now Playing (press washes, toggles, play ring); Unspecified elsewhere, meaning WT.c.on. */
val LocalAccent = androidx.compose.runtime.compositionLocalOf { Color.Unspecified }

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

/**
 * Corners (direction C, Squircle): every corner is continuous ([Squircle]), on one scale. [container] (22) for
 * surfaces: groups, cards, tiles, covers, menus, sheets, the dock and the lid; [control] (14) for buttons, chips,
 * fields, segment tracks; [small] (10) for what nests: thumbs, icon buttons, small art (56 dp and under); [tag] (5)
 * for badges. No capsules: only true circles stay round (the cover disc, artist avatars, dots). Sheets and the Now
 * Playing card follow the screen's own corners.
 */
object Radius {
    val tag = 5.dp
    val small = 10.dp
    val control = 14.dp
    val container = 22.dp
    val Tag = Squircle(tag)
    val Small = Squircle(small)
    val Control = Squircle(control)
    val Container = Squircle(container)
    val Large get() = Container
    /** Nesting: a corner inside [outer] with [pad] between them; never under [small]. */
    fun inner(outer: Dp, pad: Dp): Dp = maxOf(outer - pad, small)
    private val made = java.util.concurrent.ConcurrentHashMap<Dp, Squircle>()
    /** A shared [Squircle] of [r] (so its cached outline is reused): the tokens above, or any nested radius. */
    fun shape(r: Dp): Squircle = made.getOrPut(r) { Squircle(r) }
}

/**
 * A continuous ("squircle", iOS-style) corner: Figma's corner smoothing at 60 %, a cubic easing out of the straight
 * edge into a short circular arc, so a corner never reads as a plain quarter circle or a capsule end. Radii in dp;
 * start/end follow the layout direction. The outline is cached per size, so drawing it every frame (press washes,
 * Haze clips) builds no new path.
 */
@Immutable
class Squircle(val topStart: Dp, val topEnd: Dp = topStart, val bottomEnd: Dp = topStart, val bottomStart: Dp = topStart) : Shape {
    private class Made(val size: Size, val density: Float, val ltr: Boolean, val outline: Outline)
    @Volatile private var made: Made? = null

    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val ltr = layoutDirection == LayoutDirection.Ltr
        made?.let { if (it.size == size && it.density == density.density && it.ltr == ltr) return it.outline }
        val s = with(density) { floatArrayOf(topStart.toPx(), topEnd.toPx(), bottomEnd.toPx(), bottomStart.toPx()) }
        val path = Path().apply {
            if (ltr) addSquircle(Rect(Offset.Zero, size), s[0], s[1], s[2], s[3]) else addSquircle(Rect(Offset.Zero, size), s[1], s[0], s[3], s[2])
        }
        return Outline.Generic(path).also { made = Made(size, density.density, ltr, it) }
    }

    override fun equals(other: Any?) = other is Squircle && topStart == other.topStart && topEnd == other.topEnd && bottomEnd == other.bottomEnd && bottomStart == other.bottomStart
    override fun hashCode() = ((topStart.hashCode() * 31 + topEnd.hashCode()) * 31 + bottomEnd.hashCode()) * 31 + bottomStart.hashCode()
    override fun toString() = "Squircle($topStart, $topEnd, $bottomEnd, $bottomStart)"
}

/** Adds a [Squircle] outline of [r] with corner radii in px (top-left, top-right, bottom-right, bottom-left). */
fun Path.addSquircle(r: Rect, tl: Float, tr: Float = tl, br: Float = tl, bl: Float = tl) {
    val p = squircleSegments(r.width, r.height, tl, tr, br, bl)
    moveTo(r.left + p[0], r.top + p[1])
    var i = 2
    while (i < p.size) { cubicTo(r.left + p[i], r.top + p[i + 1], r.left + p[i + 2], r.top + p[i + 3], r.left + p[i + 4], r.top + p[i + 5]); i += 6 }
    close()
}

/**
 * The squircle's outline in a [w]×[h] box, clockwise from the top-right corner's start: a start point, then 15 cubics
 * (x1 y1 x2 y2 x y each): per corner a straight cubic from the last corner (none before the first; close() draws the
 * top edge), an easing cubic, the arc (as a cubic), an easing cubic. Each radius is clamped to half the shorter side;
 * when a corner has no room for its easing, the smoothing shrinks (at the clamp it's a plain quarter circle).
 */
internal fun squircleSegments(w: Float, h: Float, tl: Float, tr: Float, br: Float, bl: Float, smoothing: Float = 0.6f): FloatArray {
    val budget = maxOf(minOf(w, h) / 2f, 0f)
    val out = FloatArray(2 + 15 * 6)
    val cx = floatArrayOf(w, w, 0f, 0f); val cy = floatArrayOf(0f, h, h, 0f) // top-right, bottom-right, bottom-left, top-left
    val dx = floatArrayOf(1f, 0f, -1f, 0f); val dy = floatArrayOf(0f, 1f, 0f, -1f) // the edge leading into each corner
    val rs = floatArrayOf(tr, br, bl, tl)
    var n = 0
    var lastX = 0f; var lastY = 0f
    for (i in 0..3) {
        val l = squircleCorner(rs[i].coerceIn(0f, budget), budget, smoothing)
        // local (X along the incoming edge, Y along the outgoing one) to the box
        fun x(k: Int) = cx[i] + l[k] * dx[i] - l[k + 1] * dy[i]
        fun y(k: Int) = cy[i] + l[k] * dy[i] + l[k + 1] * dx[i]
        if (i == 0) { out[n++] = x(0); out[n++] = y(0) }
        else { out[n++] = lastX; out[n++] = lastY; out[n++] = x(0); out[n++] = y(0); out[n++] = x(0); out[n++] = y(0) }
        for (k in 2 until 20 step 2) { out[n++] = x(k); out[n++] = y(k) }
        lastX = x(18); lastY = y(18)
    }
    return out
}

/** One corner at the origin, entering along +X and leaving along +Y: start, then 3 cubics (20 floats). Figma's method. */
private fun squircleCorner(r: Float, budget: Float, smoothing: Float): FloatArray {
    if (r <= 0f) return FloatArray(20)
    val s = minOf(smoothing, budget / r - 1f).coerceAtLeast(0f)
    val p = (1f + s) * r
    fun rad(deg: Float) = deg * (PI.toFloat() / 180f)
    val arc = 90f * (1f - s)
    val arcLen = sin(rad(arc / 2f)) * r * sqrt(2f)
    val alpha = (90f - arc) / 2f
    val p34 = r * tan(rad(alpha / 2f))
    val beta = 45f * s
    val c = p34 * cos(rad(beta))
    val d = c * tan(rad(beta))
    val b = (p - arcLen - c - d) / 3f
    val a = 2f * b
    // the arc's ends on the circle centred at (-r, r), and its cubic handles along the tangents
    val e1x = -p + a + b + c; val e1y = d
    val e2x = -d; val e2y = p - a - b - c
    val k = 4f / 3f * tan(rad(arc) / 4f)
    return floatArrayOf(
        -p, 0f,
        -p + a, 0f, -p + a + b, 0f, e1x, e1y,
        e1x - (e1y - r) * k, e1y + (e1x + r) * k, e2x + (e2y - r) * k, e2y - (e2x + r) * k, e2x, e2y,
        0f, p - a - b, 0f, p - a, 0f, p,
    )
}

/** The spacing scale: 4 · 8 · 12 · 16 · 24 · 32 · 48 dp. */
object Space {
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp // the page gutter
    val xl = 24.dp
    val xxl = 32.dp // between sections
    val xxxl = 48.dp
}

/** Row heights; every touch target is at least [target]. */
object Rows {
    val one = 56.dp // one line
    val two = 64.dp // two lines (songs, cards)
    val target = 48.dp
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
