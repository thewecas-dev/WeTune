package com.wetune.ui2

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.wetune.Settings
import com.wetune.ui.Geist
import com.wetune.ui2.kit.Mesh

/** Foundations board (G8UeyzKcUfrQ8y5ZZWKSqk) · 1 Colour: nine neutrals per theme and one red. All other colour comes from the art. */
data class Colors2(
    val dark: Boolean,
    val bg: Color, // every page (Standby is pure black, not this)
    val surface: Color, // menus, solid sheets, fields
    val raised: Color, // pressed state, selected segment
    val frost: Color, // glass fallback tint (with blur)
    val text: Color,
    val text2: Color,
    val text3: Color,
    val separator: Color,
    val liked: Color, // also the destructive red (Blocks board rule 11)
    val glassTint: Color, // what the glass is smoked with; its strength is [Glass2.tint]
    val glassInk2: Color, // unselected ink on glass (tab labels): brighter than text2 so it reads over bright covers
    val playPressed: Color, // the Play capsule's fill while pressed (Blocks rule 9: a slightly darker white)
    val fill: Color = if (dark) Color(0x1AFFFFFF) else Color(0x0F111113), // redesign: round buttons, pills and frosted cards on tinted pages
    val fillPressed: Color = if (dark) Color(0x29FFFFFF) else Color(0x1A111113),
)

val Dark2 = Colors2(
    dark = true,
    bg = Color(0xFF0A0A0B), surface = Color(0xFF1A1A1C), raised = Color(0xFF2A2A2E), frost = Color(0x9E1C1C1E), // #1C1C1E · 62%
    text = Color(0xFFF5F5F7), text2 = Color(0xB3EBEBF5), text3 = Color(0x85EBEBF5), separator = Color(0x14FFFFFF),
    liked = Color(0xFFFF6B5E), glassTint = Color(0xFF0A0A0C), glassInk2 = Color(0xE0EBEBF5), playPressed = Color(0xFFD6D6DA),
)

val Light2 = Colors2(
    dark = false,
    bg = Color(0xFFF4F4F6), surface = Color(0xFFFFFFFF), raised = Color(0xFFE9E9EE), frost = Color(0xADFFFFFF), // #FFFFFF · 68%
    text = Color(0xFF111113), text2 = Color(0xB3111113), text3 = Color(0x94111113), separator = Color(0x1A111113),
    liked = Color(0xFFE5483B), glassTint = Color(0xFFF4F4F6), glassInk2 = Color(0xE0111113), playPressed = Color(0xFF3A3A3E),
)

private fun style(size: Int, line: Int, weight: Int, tracking: Float, tabular: Boolean = false) = TextStyle(
    fontFamily = Geist, fontSize = size.sp, lineHeight = line.sp, fontWeight = FontWeight(weight), letterSpacing = tracking.em,
    fontFeatureSettings = if (tabular) "tnum" else null,
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
)

/** 2 · Type: Geist, seven styles (sp). Display only for the artist name on its photo and the Standby clock. */
object Type2 {
    val display = style(48, 52, 700, -0.03f, tabular = true)
    val hero = style(34, 40, 700, -0.03f) // redesign: page titles, centred collection titles, the You name
    val greet = style(34, 40, 300, -0.03f) // the light half of the two-tone greeting
    val largeTitle = style(32, 38, 700, -0.025f)
    val title = style(20, 26, 700, -0.01f)
    val row = style(15, 20, 500, -0.005f)
    val secondary = style(13, 18, 400, 0f)
    val label = style(13, 16, 600, 0.01f)
    val caption = style(11, 14, 500, 0.02f, tabular = true)
}

/** 3 · Spacing: seven steps of 4 dp. No 6, 10, 14 or 20. */
object Space2 {
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp
    val gutter = 16.dp // screen edge, the one gutter
    val l = 24.dp
    val xl = 32.dp
    val xxl = 48.dp
    val row = 64.dp // every list row
    val touch = 48.dp // touch target, button with a label, Play
}

/** 7 · Motion: four movements. Reduce motion turns every one into [fade]. */
object Motion2 {
    fun <T> pressIn() = spring<T>(1f, 1500f)
    fun <T> pressOut() = spring<T>(1f, 400f)
    const val PRESS_SCALE = 0.97f
    fun <T> fade() = tween<T>(180, easing = FastOutSlowInEasing)
    fun <T> glide() = spring<T>(1f, 400f) // ~350 ms, page moves, sheets, the selected tab
    fun <T> cross() = spring<T>(1f, 220f) // ~400 ms, Now Playing ↔ Lyrics / Queue / Audio: slow enough to be seen
    fun <T> roomOpen() = spring<T>(0.9f, 380f) // Now Playing only: the tiny settle
    fun <T> roomClose() = spring<T>(1f, 450f)
    const val ROOM_DRIFT = 0.3f // the page above lifts at 0.3× while the room opens
    const val ROOM_DIM = 0.5f
}

/** Press: shrinks to 97% (in under 80 ms) and lets go. Rows add the Raised wash on top of this (kit/Rows.kt). */
fun Modifier.press2(label: String, onClick: () -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val down by source.collectIsPressedAsState()
    val s by animateFloatAsState(if (down) Motion2.PRESS_SCALE else 1f, if (down) Motion2.pressIn() else Motion2.pressOut(), label = "press")
    graphicsLayer { scaleX = s; scaleY = s }.clickable(source, null, onClickLabel = label, role = Role.Button, onClick = onClick)
}

val LocalColors2 = staticCompositionLocalOf { Dark2 }

object T2 {
    val c: Colors2 @Composable get() = LocalColors2.current
}

/** The theme from the existing `theme` setting (system | light | dark); [dark] forces one (the Now Playing room, Moments, dark pages). */
@Composable
fun Theme2(dark: Boolean? = null, content: @Composable () -> Unit) {
    val d = dark ?: when (Settings.theme) { "light" -> false; "dark" -> true; else -> isSystemInDarkTheme() }
    CompositionLocalProvider(LocalColors2 provides if (d) Dark2 else Light2, content = content)
}

/** Blocks board rule 2 and friends: the few opacities states use. */
object Alpha2 {
    const val DISABLED = 0.38f // disabled, unavailable (offline, not downloaded)
    const val PRESSED_ICON = 0.52f // a bare icon while pressed
    const val TRACK = 0.25f // seek bar track under the cover colour
    const val BUFFERED = 0.15f // seek bar buffered part: a faint neutral ink over the track (2026-12-11, the user: 40% was confusing)
    const val NEUTRAL_TRACK = 0.16f // volume line track (NP board rule 5)
    const val DIM = 0.5f // behind a sheet
    const val STACK_MID = 0.7f // stacked playlist layers (Collections rule 3)
    const val STACK_BACK = 0.45f
}

/**
 * Cover colour at the Foundations' fixed strength: only the hue comes from the art, so every cover gives an accent of the
 * same weight (Leo #E08C85, wash #B23E34). Pure, so it's tested.
 */
object Accent2 {
    fun hue(argb: Int): Float {
        val r = (argb shr 16 and 0xFF) / 255f; val g = (argb shr 8 and 0xFF) / 255f; val b = (argb and 0xFF) / 255f
        val mx = maxOf(r, g, b); val d = mx - minOf(r, g, b)
        if (d == 0f) return 0f
        val h = when (mx) { r -> ((g - b) / d).mod(6f); g -> (b - r) / d + 2f; else -> (r - g) / d + 4f }
        return h * 60f
    }

    /**
     * Text and fills: title, sung line, seek fill, playing marker. Dark: near the white ink's strength at every hue, L* 88 where that
     * still shows a clear colour (yellow, green, cyan), down to 80 where it would be a pastel (red, pink, blue). A fixed HSL lightness
     * left those dim, about 65 (2026-12-17, the user).
     */
    fun accent(hue: Float, dark: Boolean): Color {
        return if (dark) ink(hue, INK_FLOOR, INK_TOP, 0.1f, 0.13f) else hsl(hue, 0.55f, 0.4f)
    }

    /** The Accent choice of the title and sung line: [accent], as vivid as goes. */
    fun lively(hue: Float): Color = ink(hue, INK_FLOOR, INK_TOP, 0.12f, 0.18f)

    /** Their Primary: the same hue near white, only a tint of it left. */
    fun calm(hue: Float): Color = ink(hue, CALM, CALM, 0f, 0.035f)

    /** [hue] as light as [top] (luminance) while it keeps a chroma (OKLCH) of [colour], else down to [floor]; never past [most]. */
    private fun ink(hue: Float, floor: Float, top: Float, colour: Float, most: Float): Color {
        val (_, a, b) = Mesh.lab(hsl(hue, 0.6f, 0.7f).toArgb())
        val h = kotlin.math.atan2(b, a)
        fun fits(l: Float): Boolean { // light enough is enough; past the floor only while it stays a colour
            val argb = Mesh.lch(l, most, h); val y = Color(argb).luminance()
            return y <= floor || (y <= top && Mesh.lab(argb).let { kotlin.math.hypot(it[1], it[2]) } >= colour)
        }
        var lo = 0.5f; var hi = 1f
        repeat(12) { val m = (lo + hi) / 2; if (fits(m)) lo = m else hi = m }
        return Color(Mesh.lch(lo, most, h))
    }
    const val INK_FLOOR = 0.567f // luminance: L* 80
    const val INK_TOP = 0.718f // L* 88
    private const val CALM = 0.83f // L* 93

    /** Degrees between two colours' hues. */
    fun apart(a: Int, b: Int): Float = kotlin.math.abs(hue(a) - hue(b)).let { minOf(it, 360f - it) }
    const val ACCENT_APART = 38f // closer, two inks look the same

    /** The neighbour of [hue] a one-hue cover's Accent takes, in the same mood: red goes to orange, orange to gold (never on to lime), gold back to coral, green to yellow, blue to cyan, purple to rose. */
    fun neighbour(hue: Float): Float = when {
        hue < GOLD - 20f -> minOf(hue + ACCENT_APART, GOLD)
        hue in 100f..160f -> 60f // the greens look alike: on to yellow
        hue < 235f -> (hue - ACCENT_APART).mod(360f)
        hue in 262f..315f -> 345f // so do the purples: on to rose
        else -> (hue + ACCENT_APART).mod(360f)
    }
    private const val GOLD = 48f

    /** [accent] of a cover's own colour; null when that is next to grey: the plain ink then, never a made-up hue. */
    fun ofCover(argb: Int, dark: Boolean): Color? = if (greyish(argb)) null else accent(hue(argb), dark)

    /** Next to no colour, or too dark to name one. */
    fun greyish(argb: Int): Boolean {
        val r = argb shr 16 and 0xFF; val g = argb shr 8 and 0xFF; val b = argb and 0xFF
        val mx = maxOf(r, g, b)
        return mx < 0.12f * 255 || mx - minOf(r, g, b) < 0.15f * mx
    }

    /** Cover-coloured text on [bg]: 7 : 1 at least, lighter only as far as that takes, its hue kept (white where nothing less does). */
    fun on(ink: Color, bg: Color): Color {
        fun reads(c: Color) = com.wetune.ui.contrast(c, bg) >= 7f
        if (reads(ink)) return ink
        val (l, a, b) = Mesh.lab(ink.toArgb())
        val c = kotlin.math.hypot(a, b); val h = kotlin.math.atan2(b, a)
        var lo = l; var hi = 1f
        repeat(10) { val m = (lo + hi) / 2; if (reads(Color(Mesh.lch(m, c, h)))) hi = m else lo = m }
        return Color(Mesh.lch(hi, c, h))
    }

    /** The accent of a tint's hue (the frost's page or song tint); null for a grey tint (the neutral frost, grey art), which has no hue. */
    fun ofTint(argb: Int, dark: Boolean): Color? {
        val r = argb shr 16 and 0xFF; val g = argb shr 8 and 0xFF; val b = argb and 0xFF
        return if (maxOf(r, g, b) - minOf(r, g, b) < GREY_SPREAD) null else accent(hue(argb), dark)
    }

    private const val GREY_SPREAD = 8 // of 255: below this a channel spread is grey, not a hue (the darkest page tint spreads ~18)

    /** The page wash behind headers (used at reduced alpha). */
    fun wash(hue: Float): Color = hsl(hue, 0.55f, 0.45f)

    /** Redesign: the page tint, a deep cover-coloured field a whole page sits on (album, artist, Now Playing). */
    // light: a clearer pastel (2026-12-11, the user: the tint went missing in light mode at 35% / 93%)
    fun page(hue: Float, dark: Boolean): Color = if (dark) hsl(hue, 0.3f, 0.12f) else hsl(hue, 0.5f, 0.88f)

    /**
     * The light theme's primary fill for a cover [tint]: the tint's own hue, deep enough that the light ink on it keeps
     * 4.5 : 1 at every hue (the dark theme carries the tint toward its white ink instead); null for a grey tint.
     */
    fun lightPrimary(tint: Color, pressed: Boolean = false): Color? {
        val argb = tint.toArgb()
        return if (ofTint(argb, false) == null) null else hsl(hue(argb), LIGHT_PRIMARY_S, if (pressed) LIGHT_PRIMARY_L - 0.06f else LIGHT_PRIMARY_L)
    }
    const val LIGHT_PRIMARY_S = 0.5f
    const val LIGHT_PRIMARY_L = 0.3f

    /**
     * Round 3 (refs 21, 23, 25, 28): an album, playlist or artist page's field, the cover's OWN colour: its hue and its
     * saturation (grey art stays grey, vivid art stays vivid, capped), at a lightness the ink reads on (white ink in the
     * dark theme, dark ink in the light one).
     */
    fun field(argb: Int, dark: Boolean): Color {
        val r = (argb shr 16 and 0xFF) / 255f; val g = (argb shr 8 and 0xFF) / 255f; val b = (argb and 0xFF) / 255f
        val mx = maxOf(r, g, b); val mn = minOf(r, g, b); val l = (mx + mn) / 2f
        val s = if (mx == mn) 0f else (mx - mn) / (1f - kotlin.math.abs(2f * l - 1f))
        return hsl(hue(argb), s.coerceIn(0f, FIELD_SAT), if (dark) FIELD_DARK else FIELD_LIGHT)
    }

    const val FIELD_SAT = 0.55f
    const val FIELD_DARK = 0.24f
    const val FIELD_LIGHT = 0.87f

    private fun hsl(h: Float, s: Float, l: Float) = Color.hsl(h, s, l)
}

/** The accent for [art], at once when its colour is cached; until it's known the last one's stays (2026-12-17, the user: never a flash of white). Null: no colour at all. */
@Composable
fun rememberAccent(art: String?): Color? {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val dark = T2.c.dark
    val tone by androidx.compose.runtime.produceState(com.wetune.ui.CoverTone.cached(art), art) { value = com.wetune.ui.CoverTone.of(ctx, art) }
    return (com.wetune.ui.CoverTone.cached(art) ?: tone).let { argb -> androidx.compose.runtime.remember(argb, dark) { argb?.let { Accent2.ofCover(it, dark) } } }
}

/** [art]'s own colours ([com.wetune.ui.CoverTone.hues]), kept from song to song as [rememberAccent]. Null: not known; empty: it has none. */
@Composable
fun rememberHues(art: String?): com.wetune.ui.CoverTone.Hues? {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val hues by androidx.compose.runtime.produceState(com.wetune.ui.CoverTone.cachedHues(art), art) { com.wetune.ui.CoverTone.of(ctx, art); value = com.wetune.ui.CoverTone.cachedHues(art) }
    return com.wetune.ui.CoverTone.cachedHues(art) ?: hues
}

/** Redesign: the page tint for [art] once its colour is known, else null (the page stays [Colors2.bg] meanwhile). */
@Composable
fun rememberPageTint(art: String?): Color? {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val dark = T2.c.dark
    val tone by androidx.compose.runtime.produceState(com.wetune.ui.CoverTone.cached(art), art) { value = com.wetune.ui.CoverTone.of(ctx, art) }
    return tone?.let { Accent2.page(Accent2.hue(it), dark) }
}

/**
 * A header page's field taken from the foot of its cover (CoverTone.foot), so the blurred glow and the page colour
 * meet without a seam (the user, 2026-12-11); null until known.
 */
@Composable
fun rememberFootTint(art: String?): Color? {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val dark = T2.c.dark
    val tone by androidx.compose.runtime.produceState(com.wetune.ui.CoverTone.cachedFoot(art), art) { value = com.wetune.ui.CoverTone.foot(ctx, art) }
    return tone?.let { Accent2.field(it, dark) }
}

/** Round 3: a collection page's field ([Accent2.field]) for [art] once its colour is known, else null. */
@Composable
fun rememberFieldTint(art: String?): Color? {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val dark = T2.c.dark
    val tone by androidx.compose.runtime.produceState(com.wetune.ui.CoverTone.cached(art), art) { value = com.wetune.ui.CoverTone.of(ctx, art) }
    return tone?.let { Accent2.field(it, dark) }
}
