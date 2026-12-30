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
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.wetune.Settings
import com.wetune.ui.Geist
import com.wetune.ui.contrast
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
    val glassInk2: Color, // unselected ink on glass (tab labels): brighter than text2 so it reads over bright covers
    val playPressed: Color, // the Play capsule's fill while pressed (Blocks rule 9: a slightly darker white)
    val fill: Color = if (dark) Color(0x1AFFFFFF) else Color(0x0F111113), // redesign: round buttons, pills and frosted cards on tinted pages
    val fillPressed: Color = if (dark) Color(0x29FFFFFF) else Color(0x1A111113),
    val hairline: Color = separator, // round a frosted button or card
) {
    /** Inside a bottom sheet (2026-12-27, the user: the tiles and groups looked too white): a quieter [fill], no outline; pressed stays. */
    fun inSheet() = copy(fill = if (dark) Color(0x0DFFFFFF) else Color(0x0A111113), hairline = Color.Transparent)

    /** On a lighter surface of unknown ground (the title bar's frost over a cover): the quiet inks are the text's own, a touch softer. On a card: [com.wetune.ui2.kit.onCard]. */
    fun onRaised() = (if (text == Color.White) text else text.copy(alpha = 0.96f)).let { copy(text2 = it, text3 = it) }

    /** On an [Accent2.field] itself ([on]; null: not known yet): or on a card there: the quiet inks a clear step softer, as far as they read; everything plain white where the text itself wouldn't. */
    fun onField(on: Color?) = if (on != null && dark && contrast(text, on) < 4.5f) copy(text = Color.White, text2 = Color.White, text3 = Color.White) else Accent2.softer(text, on).let { copy(text2 = it, text3 = it) }
}

val Dark2 = Colors2(
    dark = true,
    bg = Color(0xFF0A0A0B), surface = Color(0xFF1A1A1C), raised = Color(0xFF2A2A2E), frost = Color(0x9E1C1C1E), // #1C1C1E · 62%
    text = Color(0xFFF5F5F7), text2 = Color(0xB3EBEBF5), text3 = Color(0x85EBEBF5), separator = Color(0x14FFFFFF),
    liked = Color(0xFFFF6B5E), glassInk2 = Color(0xE0EBEBF5), playPressed = Color(0xFFD6D6DA),
)

val Light2 = Colors2(
    dark = false,
    bg = Color(0xFFF4F4F6), surface = Color(0xFFFFFFFF), raised = Color(0xFFE9E9EE), frost = Color(0xADFFFFFF), // #FFFFFF · 68%
    text = Color(0xFF111113), text2 = Color(0xB3111113), text3 = Color(0x94111113), separator = Color(0x1A111113),
    liked = Color(0xFFE5483B), glassInk2 = Color(0xE0111113), playPressed = Color(0xFF3A3A3E),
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

/** The colour of the cover-coloured page, whose secondary surfaces are a light layer over it ([com.wetune.ui2.kit.lighter]); null on neutral pages, in sheets and in the dock: the frost. */
val LocalPageField = androidx.compose.runtime.compositionLocalOf<Color?> { null }

object T2 {
    val c: Colors2 @Composable get() = LocalColors2.current
}

/** The line under a title, wherever it stands: [title]'s own colour, softer ([Accent2.softer]), on the page, card or room it's on. Pass the title's colour when it isn't the plain ink. */
@Composable
fun subInk(title: Color = T2.c.text): Color {
    val on = com.wetune.ui2.np.LocalRoomGround.current() ?: LocalPageField.current // in Now Playing: what is really drawn there ([com.wetune.ui2.np.NpStyleLook.pillGround])
    return remember(title, on) { Accent2.softer(title, on) }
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
 * How much of a cover's colour the chrome keeps: the navbar, mini player, buttons, sheets, skeletons and accent ink
 * (2026-12-24, the user: "reduce the tint … feels like it's too much"): a hint of the song, not coloured. Pages' own
 * fields and Now Playing's Look choices (background, title, sung line, seek) keep their full colour.
 */
object Tint {
    const val AMOUNT = 0.5f

    /** [tint] [AMOUNT] of the way from [neutral] (the frost for fills, the ink for text); its alpha kept. Null stays null. */
    fun calm(tint: Color?, neutral: Color): Color? = tint?.let { androidx.compose.ui.graphics.lerp(neutral.copy(alpha = it.alpha), it, AMOUNT) }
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

    /** The accent on text, icons and lines: the seek bar, the playing marker, "Playing now". */
    fun accent(hue: Float, dark: Boolean): Color = of(hue, if (dark) Role.Fill else Role.OnLight)

    /**
     * What a cover's colour may look like on text, icons and controls (2026-12-27, the user: "get hue from cover, but use fixed brightness and
     * saturation"): one OKLCH lightness and chroma a job, so a yellow and a blue song look equally bright. Every hue holds these in sRGB.
     */
    enum class Role(val l: Float, val c: Float) {
        Ink(0.88f, 0.058f), // titles and the sung line
        Pale(0.95f, 0.022f), // the same, next to white
        Fill(0.80f, 0.10f), // the seek bar, the accent on text and icons
        Best(0.76f, 0.122f), // the lyrics' and the seek bar's Accent colour
        Mark(0.62f, 0.10f), MarkGrey(0.70f, 0f), MarkDeep(0.32f, 0.053f), // the best part on the seek bar: darker than every colour the bar can have (NpStyleLook.best)
        Standby(0.74f, 0.09f), // calmer: it stays lit for hours
        Button(0.94f, 0.022f), ButtonDown(0.86f, 0.03f), // the main button, under dark ink: nearly white, a hint of the hue, so it stands off every page
        Deep(0.52f, 0.085f), // a fill under white ink
        // the light theme's
        OnLight(0.47f, 0.078f), // the accent
        ButtonLight(0.40f, 0.045f), ButtonLightDown(0.34f, 0.045f), // the main button, under light ink
    }

    /** A cover's [hue] (HSL degrees; null: grey) in its [role]. */
    fun of(hue: Float?, role: Role): Color = Color(if (hue == null) Mesh.lch(role.l, 0f, 0f) else Mesh.lch(role.l, role.c, okHue(hue)))

    /**
     * The one rule for secondary text (2026-12-29, the user: "take the color from its parent then reduce the opacity … follow this in every place"):
     * the line under a title or a lyric is its [parent]'s own colour, one step softer, the same step everywhere. In a composable: [subInk].
     * [on]: the coloured ground it lies on, if any; where the step wouldn't read there, it's as much smaller as it takes, down to none.
     */
    fun softer(parent: Color, on: Color? = null): Color {
        fun at(by: Float) = parent.copy(alpha = parent.alpha * by)
        if (on == null) return at(SOFT)
        return generateSequence(SOFT) { it + 0.02f }.takeWhile { it < SOFT_MOST }.map(::at).firstOrNull { contrast(it.compositeOver(on), on) >= 4.5f } ?: parent
    }
    const val SOFT = 0.84f // clear, yet gentle (2026-12-28, the user: at three quarters it read as darker than its parent, not softer); white at it reads on every cover's field
    private const val SOFT_MOST = 0.96f

    /** A cover page's big title (2026-12-29, the user: "make the title there use the main color from cover"): the hue of its [field] ([rememberFootTint]), just as near the plain ink as it and the line under it need to read; a grey field: the plain ink. */
    fun title(field: Color, c: Colors2): Color = c.onField(field).text.let { to -> ofTint(field.toArgb(), c.dark)?.let { reads(it, field, to) } ?: to }

    /** [ink] on a cover's [field], only as much nearer the plain ink [to] as it takes for it and the line under it to read: 4.5:1, or 85 % of what [to] itself has, so a trace of the hue stays. */
    fun reads(ink: Color, field: Color, to: Color): Color {
        val need = (contrast(to, field) * 0.85f).coerceIn(3f, 4.5f)
        return (0..10).map { to.copy(alpha = it / 10f).compositeOver(ink) }.firstOrNull { contrast(softer(it, field).compositeOver(field), field) >= need } ?: to
    }

    /** [hue] (HSL degrees) as an OKLCH hue angle. */
    private fun okHue(hue: Float): Float = Mesh.lab(hsl(hue, 0.6f, 0.7f).toArgb()).let { kotlin.math.atan2(it[2], it[1]) }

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

    /** Next to no colour, or too dark to name one. */
    fun greyish(argb: Int): Boolean {
        val r = argb shr 16 and 0xFF; val g = argb shr 8 and 0xFF; val b = argb and 0xFF
        val mx = maxOf(r, g, b)
        return mx < 0.12f * 255 || mx - minOf(r, g, b) < 0.15f * mx
    }

    /** The accent of a tint's hue (the frost's page or song tint); null for a grey tint (the neutral frost, grey art), which has no hue. */
    fun ofTint(argb: Int, dark: Boolean): Color? {
        val r = argb shr 16 and 0xFF; val g = argb shr 8 and 0xFF; val b = argb and 0xFF
        return if (maxOf(r, g, b) - minOf(r, g, b) < maxOf(GREY_SPREAD, maxOf(r, g, b) * 2 / 25)) null else accent(hue(argb), dark)
    }

    private const val GREY_SPREAD = 10 // of 255 (a light one: 8 %): below this a channel spread is grey, not a hue (the darkest page tint spreads ~18)

    /** Redesign: the page tint, a deep cover-coloured field a whole page sits on (album, artist, Now Playing). */
    // light: a clearer pastel (2026-12-11, the user: the tint went missing in light mode at 35% / 93%)
    fun page(hue: Float, dark: Boolean): Color = if (dark) hsl(hue, 0.3f, 0.12f) else hsl(hue, 0.5f, 0.88f)

    /** [page] for a cover's own colour [argb]; one next to grey has no hue to take, so it stays grey, and so do the buttons and lines on it ([ofTint]). */
    fun pageOf(argb: Int, dark: Boolean): Color = if (greyish(argb)) hsl(0f, 0f, if (dark) 0.12f else 0.88f) else page(hue(argb), dark)

    /** [page] in the hue of a cover's [field]: the same colour, deeper, for the frost. */
    fun pageOn(field: Color, dark: Boolean): Color = field.toArgb().let { if (ofTint(it, dark) == null) pageOf(0xFF808080.toInt(), dark) else page(hue(it), dark) }

    /** The main button's fill in the hue of a cover [tint]; null for a grey tint. */
    fun button(tint: Color, dark: Boolean, pressed: Boolean = false): Color? = tint.toArgb().let { argb ->
        if (ofTint(argb, dark) == null) null
        else of(hue(argb), if (dark) (if (pressed) Role.ButtonDown else Role.Button) else if (pressed) Role.ButtonLightDown else Role.ButtonLight)
    }

    /**
     * An album, playlist or artist page's field: the cover's backdrop [argb] ([com.wetune.ui.CoverTone.foot]) exactly as it is, but never brighter than
     * [PAGE] (2026-12-30, the user: "a limit on how bright it can go; when the cover is dark or dim it matches the colour exactly"): a brighter one comes
     * down to it in its own hue, a neon's strength eased. A yellow may be a little lighter, or it turns to mud; white and light grey go a step deeper, or
     * they look like concrete. Light theme, the mirror: never darker than [LIGHT]. [reads]: for a ground pictures lie on as well, only deeper till white
     * ink has that contrast there.
     */
    fun field(argb: Int, dark: Boolean, reads: Float? = null): Color {
        val (l, a, b) = Mesh.lab(argb)
        val c = kotlin.math.hypot(a, b); val h = kotlin.math.atan2(b, a)
        if (dark && reads != null) return deeper(argb, l, c, h, reads)
        fun step(x: Float, from: Float, to: Float) = com.wetune.ui.CoverTone.step(x, from, to)
        val own = step(c, 0.01f, 0.03f) // how much of a colour it is: 0 for black, grey and white
        fun eased(c: Float, from: Float, most: Float) = (if (c <= from) c else most - (most - from) * kotlin.math.exp((from - c) / (most - from))) * step(own, 0f, 0.3f)
        if (!dark) {
            val to = l.coerceIn(LIGHT_GREY + (LIGHT - LIGHT_GREY) * own, LIGHTEST)
            return Color(Mesh.lch(to, eased(c * minOf(to / l.coerceAtLeast(0.05f), 1.2f), 0.07f, 0.11f), h))
        }
        val most = most(c, h)
        if (l <= most) return Color(argb)
        val calm = eased(c * kotlin.math.sqrt(most / l), 0.15f, 0.20f)
        return Color(Mesh.lch(most, c + (calm - c) * step(l, most, most + 0.06f), h)) // the strength eases in, so covers just past the limit don't jump
    }

    /** The lightness a page of chroma [c] and hue [h] may have. */
    private fun most(c: Float, h: Float): Float {
        return PAGE_GREY + (PAGE + PAGE_YELLOW * yellow(c, h) - PAGE_GREY) * com.wetune.ui.CoverTone.step(c, 0.01f, 0.03f)
    }

    /** How much of a yellow or an orange a colour of chroma [c] and hue [h] is, 0 … 1. */
    internal fun yellow(c: Float, h: Float): Float {
        fun step(x: Float, from: Float, to: Float) = com.wetune.ui.CoverTone.step(x, from, to)
        val deg = h * 57.29578f
        return step(deg, 42f, 78f) * (1f - step(deg, 105f, 130f)) * step(c, 0.05f, 0.1f)
    }

    /** How much of a white or light grey cover's page [page] is, 0 … 1: no colour, and at its limit. */
    internal fun lightGrey(page: Color): Float = Mesh.lab(page.toArgb()).let { (l, a, b) ->
        (1f - com.wetune.ui.CoverTone.step(kotlin.math.hypot(a, b), 0.01f, 0.03f)) * com.wetune.ui.CoverTone.step(l, 0.28f, PAGE_GREY)
    }

    /** Whether [on] is brighter than a page of its colour may be. */
    fun tooBright(on: Color): Boolean = Mesh.lab(on.toArgb()).let { (l, a, b) -> l > most(kotlin.math.hypot(a, b), kotlin.math.atan2(b, a)) + 0.004f } // a rounding's worth

    /**
     * [argb] of a cover's own picture that is a ground itself (blurred): a dark one as it is, a brighter one eased down so that none passes a page's limit,
     * in its own hue; lighter parts stay lighter, so its shapes do too.
     */
    fun held(argb: Int): Int {
        val (l, a, b) = Mesh.lab(argb)
        val c = kotlin.math.hypot(a, b); val h = kotlin.math.atan2(b, a)
        val most = most(c * 0.5f, h); val from = most * 0.6f // judged on about the strength it ends up with
        if (l <= from) return argb
        val to = most - (most - from) * kotlin.math.exp((from - l) / (most - from))
        return Mesh.lch(to, c * kotlin.math.sqrt(to / l), h)
    }

    /** A page's [field] as bright as [field] lets one of its colour be: the limit for what lies on the page as part of its ground (the artist's glow). */
    fun brightest(field: Color): Color {
        val (_, a, b) = Mesh.lab(field.toArgb())
        val c = kotlin.math.hypot(a, b); val h = kotlin.math.atan2(b, a)
        return Color(Mesh.lch(most(c, h), c, h))
    }

    /** [argb] (its lightness [l], chroma [c] and hue [h]), as much deeper as it takes for white ink to have [reads] : 1 on it. */
    private fun deeper(argb: Int, l: Float, c: Float, h: Float, reads: Float): Color {
        fun ok(c: Color) = contrast(Color.White, c) >= reads
        if (ok(Color(argb))) return Color(argb)
        var lo = 0f; var hi = l
        repeat(10) { val m = (lo + hi) / 2; if (ok(Color(Mesh.lch(m, c, h)))) lo = m else hi = m }
        return Color(Mesh.lch(lo, c, h))
    }

    // how bright a page may be (OKLCH lightness; 2026-12-30, the user chose it: at 0.50 "a few pages look too bright"); white ink reads on all of them
    private const val PAGE = 0.40f
    private const val PAGE_YELLOW = 0.04f // so much more for a yellow
    private const val PAGE_GREY = 0.36f
    private const val LIGHT = 0.87f // the light theme's: how dark it may be
    private const val LIGHT_GREY = 0.90f
    private const val LIGHTEST = 0.93f // a white cover's: its cards still show

    private fun hsl(h: Float, s: Float, l: Float) = Color.hsl(h, s, l)
}

/**
 * The accent for [art], at once when its colour is cached; until it's known the last one's stays (2026-12-17, the user: never a flash of white). Null: no colour at all.
 * [calm]: as the chrome's ink takes it, [Tint.AMOUNT] of the way from the text colour (closer to the ink, so higher contrast); false: the full accent (Now Playing's seek, a Look choice).
 */
@Composable
fun rememberAccent(art: String?, calm: Boolean = true): Color? {
    val c = T2.c
    val last = rememberFootTint(art)
    val tint = com.wetune.ui.CoverTone.cachedFoot(art)?.let { Accent2.field(it, c.dark) } ?: last
    val on = LocalPageField.current
    return androidx.compose.runtime.remember(tint, c, calm, on) { tint?.let { Accent2.ofTint(it.toArgb(), c.dark) }?.let { if (calm) Tint.calm(it, c.text) else it }?.let { if (on != null) Accent2.reads(it, on, c.text) else it } }
}

/** [art]'s own colours ([com.wetune.ui.CoverTone.hues]), kept from song to song as [rememberAccent]. Null: not known; empty: it has none. */
@Composable
fun rememberHues(art: String?): com.wetune.ui.CoverTone.Hues? {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val hues by androidx.compose.runtime.produceState(com.wetune.ui.CoverTone.cachedHues(art), art) { com.wetune.ui.CoverTone.foot(ctx, art); value = com.wetune.ui.CoverTone.cachedHues(art) }
    return com.wetune.ui.CoverTone.cachedHues(art) ?: hues
}

/** The song's tint on the frost of the pages, the navbar and the mini player: [rememberFootTint]'s colour, deeper. */
@Composable
fun rememberPageTint(art: String?): Color? = rememberFootTint(art)?.let { Accent2.pageOn(it, T2.c.dark) }

/**
 * The one place a cover's colour is picked (2026-12-29, the user: "same cover, 2 different color"; "use the same thing
 * everywhere"): pages, cards, sheets, the wash, the frost ([rememberPageTint]) and accents ([rememberAccent]) all show this one. Its backdrop's
 * (CoverTone.foot), as it is up to a limit on its brightness ([Accent2.field]); null until known. [keep]: until a new [art]'s is known the last one's stays; false: never another cover's, null instead.
 */
@Composable
fun rememberFootTint(art: String?, keep: Boolean = true): Color? {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val dark = T2.c.dark
    // [keep] instead of key(art) { } around the call: with the colour known at once, Compose (1.7.6) then skips the content of a static CompositionLocalProvider after it
    val tone = androidx.compose.runtime.remember(if (keep) Unit else art) { androidx.compose.runtime.mutableStateOf(com.wetune.ui.CoverTone.cachedFoot(art)) }
    androidx.compose.runtime.LaunchedEffect(art) { tone.value = com.wetune.ui.CoverTone.foot(ctx, art) }
    return androidx.compose.runtime.remember(tone.value, dark) { tone.value?.let { Accent2.field(it, dark) } }
}
