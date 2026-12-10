package com.wetune.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import kotlin.math.PI
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.wetune.Playback
import com.wetune.Settings
import com.wetune.sources.Track
import com.wetune.ui.LocalAccent
import com.wetune.ui.LocalColors
import com.wetune.ui.Radius
import com.wetune.ui.Space
import com.wetune.ui.Txt
import com.wetune.ui.Type
import com.wetune.ui.WT
import com.wetune.ui.press
import kotlin.math.roundToInt
import kotlin.math.sin

/*
 * Customize's option tiles:
 * sketches of each option laid out as its own composable lays it out, in the playing cover's colours (below).
 */

/** The playing cover's colours (three, in its order), or a warm stand-in before anything plays. */
@Composable
internal fun pictureArt(): List<Color> {
    val c = coverColors(Playback.current?.art)
    return if (c.isNullOrEmpty()) listOf(Color(0xFFF4B03E), Color(0xFFE0583B), Color(0xFF7A2E5C)) else List(3) { c[it % c.size] }
}

/** The song the tiles show: the one playing, else the last one played with artwork, else the bundled sample cover. */
@Composable
internal fun sampleTrack(): Track = Playback.current ?: remember {
    Settings.recents().filterIsInstance<Track>().firstOrNull { it.art != null }
        ?: Track("local", "sample", "Sample song", "WeTune", art = "file:///android_asset/sample_cover.png")
}


// ---- Customize's option tiles: placeholder sketches ----------------------------------------------------------------
// Each tile draws only the part its option changes, laid out as the composable that draws it lays it out (its dp and,
// where they are shared, its constants), scaled to the tile. Colours come from the playing cover ([TileColors]): blocks
// for the cover, bars for text, never the artwork or the song's words, and never the user's other settings (each tile
// shows its option over the defaults). Nothing playing: a fixed neutral grey set.

internal val PGround = Color(0xFF1C1C1E)
private val PCover = Color(0xFF636366)
private val PLight = Color(0xFF8E8E93)
private val PDeep = Color(0xFF3A3A3C)
private val White = Color.White
private val Sub = Color.White.copy(alpha = 0.68f) // the player's onSecondary

/** The colour pickers' stand-in cover colours before anything plays (Sung line, Title colour, Card colour). */
internal val SampleColors = listOf(Color(0xFF6E7F9E), Color(0xFFA6788A), Color(0xFF8A9A78), Color(0xFF5A5F6E), Color(0xFFC4B49A), Color(0xFF3E4250))

/** The neutral stand-in for a cover's five samples (top-left, top-right, bottom-left, bottom-right, bottom edge). */
private val NeutralSamples = listOf(PLight, PCover, PCover, PDeep, PDeep)

/** The cover colours the pickers show: the playing cover's, else [SampleColors]. */
@Composable
internal fun pickerColors(): List<Color> = Playback.current?.let { coverColors(it.art) } ?: SampleColors

/**
 * The colours the tiles draw in, from the playing cover's five samples [cs] ([coverColors]), its dominant [hue]
 * ([coverHue]) and its own shape [ratio]; [live] false: nothing playing, the neutral greys. Dark theme, as the tiles sit
 * on black. Each colour is made the way the real surface makes it from the same samples.
 */
internal class TileColors(val cs: List<Color>, hue: Color?, val ratio: Float, val live: Boolean) {
    val bg = Color.Black
    private val tones = coverTones(cs)!!
    val veil = if (live) veilFor(cs, true) else Color.Transparent
    /** The default background (Gradient) around the cover, under its veil. */
    val ground = if (live) veil.compositeOver(lerp(vivid(cs, bg, 0.25f), bg, COVER_Y / 0.7f)) else PGround
    /** That background where the controls card starts. */
    val area = if (live) veil.compositeOver(controlsArea("gradient", cs, bg).first()) else PGround
    /** The cover's colours as a block (top-left to bottom-right): what stands in for the artwork. */
    fun cover(x: Float, y: Float, w: Float, h: Float, u: Float) = Brush.linearGradient(listOf(cs[0], cs[1], cs[3]), Offset(x * u, y * u), Offset((x + w) * u, (y + h) * u))
    /** The card over [area], top and bottom: Vibrant frost (Pigment below Android 12), which the controls sit on. */
    val card = materialFor(android.os.Build.VERSION.SDK_INT).let { m ->
        val t = materialTone(m, "gradient", cs, hue, true)!!
        val u = if (m == "pigment") area else saturated(area, VIBRANCY)
        t.top.compositeOver(u) to t.bottom.compositeOver(u)
    }
    /** The controls' accent ([accent]: the cover's, lifted), else the ink. */
    val accent = if (live) liftTone(tones.first, true) else White
    /** The capsules' fill ([coverFill]). */
    val fill = if (live) com.wetune.ui.liftToContrast(com.wetune.ui.reshade(tones.first, { it.coerceIn(0.3f, 0.7f) }, { it.coerceIn(0.45f, 0.7f) }), White, Color.Black) else White.copy(alpha = 0.3f)
    /** Standby's hues: the cover's main (dominant) and sharpest; null = greys. */
    val main = if (live) hueOf(hue ?: tones.second) else null
    val sharp = if (live) hueOf(tones.first) else null
    /** The phone screen's width / height. */
    val screen = coverAspect(1f, "device")
}

@Composable
internal fun tileColors(): TileColors {
    val art = Playback.current?.art
    val cs = coverColors(art)?.takeIf { it.size >= 5 }
    val hue = coverHue(art)
    val ratio = coverRatio(art)
    return remember(cs, hue, ratio) { if (cs == null) TileColors(NeutralSamples, null, 1f, false) else TileColors(cs, hue, ratio, true) }
}

// Standby's colours, as AlwaysOn.kt makes them (its helpers are private there): the cover's hue at fixed levels
private fun hueOf(c: Color): Float? {
    val hsv = FloatArray(3).also { android.graphics.Color.colorToHSV(c.toArgb(), it) }
    return if (hsv[1] < 0.15f || hsv[2] < 0.12f) null else hsv[0]
}
private fun sbHsl(h: Float?, s: Float, l: Float) = Color.hsl(h ?: 0f, if (h == null) 0f else s, l)
private fun sbFill(h: Float?) = sbHsl(h, 0.66f, 0.72f)
private fun sbBright(h: Float?) = sbHsl(h, 0.85f, 0.6f)
private fun sbDeep(h: Float?) = sbHsl(h, 0.3f, 0.15f)
private fun sbDark(h: Float?) = sbHsl(h, 0.3f, 0.08f)
private fun sbInk(h: Float?) = sbHsl(h, 0.35f, 0.24f)
private val SbGrey1 = Color(0xFFEDEDED)
private val SbGrey2 = Color(0xFFD1D1D6)
private val SbGrey3 = Color(0xFF8E8E93)
private val SbOutline = Color(0xFF2C2C2E)
private val SbTrack = Color(0xFF3A3A3C)

private fun DrawScope.dot(x: Float, y: Float, r: Float, u: Float, c: Color) = drawCircle(c, r * u, Offset(x * u, y * u))
private fun DrawScope.dot(x: Float, y: Float, r: Float, u: Float, b: Brush) = drawCircle(b, r * u, Offset(x * u, y * u))

/** A line of text [h] tall: a rounded bar. */
private fun DrawScope.bar(x: Float, y: Float, w: Float, h: Float, u: Float, c: Color) = box(x, y, w, h, u, c, h / 2f)

/** Where an icon of [s] sits: a soft square a little smaller than its box. */
private fun DrawScope.icon(cx: Float, cy: Float, s: Float, u: Float, c: Color) = box(cx - s * 0.38f, cy - s * 0.38f, s * 0.76f, s * 0.76f, u, c, s * 0.2f)

/** A play triangle in an [s] box. */
private fun DrawScope.playGlyph(cx: Float, cy: Float, s: Float, u: Float, c: Color) {
    val h = s * 0.36f
    drawPath(Path().apply { moveTo((cx - h * 0.8f) * u, (cy - h) * u); lineTo((cx + h) * u, cy * u); lineTo((cx - h * 0.8f) * u, (cy + h) * u); close() }, c)
}

/** A previous / next glyph in an [s] box: a triangle and a bar. */
private fun DrawScope.skipGlyph(cx: Float, cy: Float, s: Float, next: Boolean, u: Float, c: Color) {
    val h = s * 0.3f; val d = if (next) 1f else -1f
    drawPath(Path().apply { moveTo((cx - d * h) * u, (cy - h) * u); lineTo((cx + d * h * 0.8f) * u, cy * u); lineTo((cx - d * h) * u, (cy + h) * u); close() }, c)
    box(cx + d * h * 0.8f - (if (next) 0f else s * 0.08f), cy - h, s * 0.08f, 2 * h, u, c, s * 0.04f)
}

/** A capsule ([x], [y], [w] × [h]) that is a seek bar: [track], [fill] from its left to [lead] + [frac] of the rest. */
private fun DrawScope.capsule(x: Float, y: Float, w: Float, h: Float, u: Float, track: Color, fill: Color, frac: Float, lead: Float = 0f) {
    val shape = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(x * u, y * u, (x + w) * u, (y + h) * u, CornerRadius(h / 2f * u))) }
    clipPath(shape) {
        drawRect(track, Offset(x * u, y * u), Size(w * u, h * u))
        drawRect(fill, Offset(x * u, y * u), Size((lead + (w - lead) * frac) * u, h * u))
    }
}

/** [draw] on a [pw] × [ph] frame (dp), fitted and centred on the tile; [ground] fills the whole tile first. */
private fun DrawScope.frame(pw: Float, ph: Float, ground: Brush, draw: DrawScope.(u: Float) -> Unit) {
    drawRect(ground)
    val u = minOf(size.width / pw, size.height / ph)
    translate((size.width - pw * u) / 2f, (size.height - ph * u) / 2f) { draw(u) }
}

// ---- Now Playing ----

/** The controls deck's width (dp): the card's inside on the board phone (501 − 2 × (15 dp margin + 20 dp padding)). */
private const val DECK_W = 431f

/** The thick seek bar ([SeekLine] at rest) with its times below ([SeekTimes]): 46 dp tall, 40 % played. */
private fun DrawScope.thickSeek(y: Float, u: Float) {
    box(0f, y + 8.5f, DECK_W, 7f, u, White.copy(alpha = 0.18f), 3.5f)
    box(0f, y + 8.5f, DECK_W * 0.4f, 7f, u, White.copy(alpha = 0.88f), 3.5f)
    bar(0f, y + 35f, 26f, 8f, u, Sub); bar(DECK_W - 32f, y + 35f, 32f, 8f, u, Sub)
}

/** A row of [weights] (negative: a fixed width) spaced [gap] across the deck: each one's left x and width. */
private fun row(weights: List<Float>, gap: Float): List<Pair<Float, Float>> {
    val fixed = weights.filter { it < 0 }.sumOf { -it.toDouble() }.toFloat() + gap * (weights.size - 1)
    val per = (DECK_W - fixed) / weights.filter { it > 0 }.sum().coerceAtLeast(0.0001f)
    var x = 0f
    return weights.map { wt -> val w = if (wt < 0) -wt else wt * per; (x to w).also { x += w + gap } }
}

/** A mode tile / pill: [bg] rounded [r], an icon of [ic] and, with [text], a word after it. */
private fun DrawScope.modeTile(x: Float, y: Float, w: Float, h: Float, r: Float, bg: Color, ink: Color, ic: Float, text: Float?, u: Float) {
    box(x, y, w, h, u, bg, r)
    if (text == null) icon(x + w / 2f, y + h / 2f, ic, u, ink)
    else { val tw = text * 2.6f; val l = x + (w - ic - 6f - tw) / 2f; icon(l + ic / 2f, y + h / 2f, ic, u, ink); bar(l + ic + 6f, y + h / 2f - text * 0.28f, tw, text * 0.56f, u, ink) }
}

/** A control layout (Decks.kt / Controls.kt): its whole deck at rest, on the default card. */
internal fun DrawScope.drawControlsPic(k: String, p: TileColors) {
    val s = if (k == "default") null else deckSpec(k)
    val h = when (k) {
        "tiles" -> 68f + s!!.gapT.value + s.restH.value + s.gapA.value + 60f
        "capsule" -> s!!.restH.value + s.gapA.value + 56f
        "pale" -> s!!.restH.value + s.gapA.value + 44f
        else -> 46f + 8f + 66f + 8f + actionButtonSize.second.value
    }
    frame(DECK_W + 40f, h + 40f, Brush.verticalGradient(listOf(p.card.first, p.card.second))) { u ->
        translate(20f * u, 20f * u) {
            when (k) {
                "tiles" -> {
                    // the seek slot (68 dp: the line in its 30 dp box, the times under it), three transport tiles, three mode tiles
                    box(0f, 11.5f, DECK_W, 7f, u, White.copy(alpha = 0.18f), 3.5f); box(0f, 11.5f, DECK_W * 0.4f, 7f, u, White.copy(alpha = 0.88f), 3.5f)
                    bar(0f, 36f, 26f, 8f, u, Sub); bar(DECK_W - 32f, 36f, 32f, 8f, u, Sub)
                    val y0 = 68f + s!!.gapT.value; val th = s.restH.value
                    row(listOf(1f, 1f, 1f), 8f).forEachIndexed { i, (x, w) ->
                        box(x, y0, w, th, u, White.copy(alpha = 0.075f), 24f)
                        if (i == 1) playGlyph(x + w / 2f, y0 + th / 2f, 26f, u, White) else skipGlyph(x + w / 2f, y0 + th / 2f, 24f, i == 2, u, White)
                    }
                    val y1 = y0 + th + s.gapA.value
                    row(List(3) { 1f }, 8f).forEach { (x, w) -> modeTile(x, y1, w, 60f, 20f, White.copy(alpha = 0.06f), White, 21f, null, u) }
                }
                "capsule" -> {
                    // play and like as circles either side of the capsule (the time inside), then Previous · Lyrics · Audio · Queue · Next
                    val rh = s!!.restH.value; val soft = White.copy(alpha = 0.05f)
                    dot(rh / 2f, rh / 2f, rh / 2f, u, soft); playGlyph(rh / 2f, rh / 2f, 24f, u, White)
                    capsule(rh + 10f, 0f, DECK_W - 2 * (rh + 10f), rh, u, soft, p.fill, 0.4f)
                    bar(DECK_W / 2f - 55f, rh / 2f - 6f, 110f, 12f, u, White)
                    dot(DECK_W - rh / 2f, rh / 2f, rh / 2f, u, soft); icon(DECK_W - rh / 2f, rh / 2f, 28f, u, White)
                    val y1 = rh + s.gapA.value
                    row(listOf(80f, 115.5f, -56f, 115.5f, 80f), 10f).forEachIndexed { i, (x, w) ->
                        when (i) {
                            0, 4 -> { box(x, y1, w, 56f, u, soft, 28f); skipGlyph(x + w / 2f, y1 + 28f, 22f, i == 4, u, White) }
                            2 -> modeTile(x, y1, w, 56f, 28f, soft, White, 21f, null, u)
                            else -> modeTile(x, y1, w, 56f, 28f, soft, White, 19f, 15f, u)
                        }
                    }
                }
                "pale" -> {
                    // play inside the capsule's left end, the skips outside it; Lyrics · Audio · Queue pills
                    val rh = s!!.restH.value; val frost = White.copy(alpha = 0.1f)
                    dot(28f, rh / 2f, 28f, u, frost); skipGlyph(28f, rh / 2f, 20f, false, u, White)
                    dot(DECK_W - 28f, rh / 2f, 28f, u, frost); skipGlyph(DECK_W - 28f, rh / 2f, 20f, true, u, White)
                    val cx = 64f; val cw = DECK_W - 128f
                    capsule(cx, 0f, cw, rh, u, frost, p.fill, 0.4f, lead = 76f)
                    bar(cx + 84f, 22f, 100f, 11f, u, White); bar(cx + 84f, 42f, 130f, 7f, u, Sub)
                    dot(cx + 38f, 38f, 32f, u, White); playGlyph(cx + 38f, 38f, 22f, u, Color(0xFF111111))
                    val y1 = rh + s.gapA.value
                    row(listOf(1f, -44f, 1f), 8f).forEachIndexed { i, (x, w) ->
                        modeTile(x, y1, w, 44f, 22f, frost, White, 18f, if (i == 1) null else 14f, u)
                    }
                }
                else -> {
                    // Classic: seek bar, prev · play · next (66 dp, spread, room either side), Lyrics · Audio · Queue
                    thickSeek(0f, u)
                    val (sw, _) = sideButtonSize
                    val parts = listOf(sw.value, 60f, 64f, 60f, sw.value)
                    val gap = (DECK_W - parts.sum()) / 4f
                    var x = 0f; val cy = 54f + 33f
                    parts.forEachIndexed { i, w ->
                        val c = x + w / 2f
                        when (i) { 0, 4 -> Unit; 1 -> skipGlyph(c, cy, 38f, false, u, White); 3 -> skipGlyph(c, cy, 38f, true, u, White); else -> playGlyph(c, cy, 42f, u, White) }
                        x += w + gap
                    }
                    val (aw, ah) = actionButtonSize
                    val around = (DECK_W - 3 * aw.value) / 3f
                    repeat(3) { i -> icon(around / 2f + aw.value / 2f + i * (aw.value + around), 128f + ah.value / 2f, 23f, u, Sub) }
                }
            }
        }
    }
}

/** A seek bar look ([SeekLine]): the bar's left part on the card, 40 % played, the elapsed time under it. */
internal fun DrawScope.drawSeekPic(k: String, p: TileColors) = frame(220f, 95f, Brush.verticalGradient(listOf(p.card.first, p.card.second))) { u ->
    // the bar runs from 16 dp on a 420 dp deck, its right part off the tile
    val x0 = 16f; val w = 420f; val at = x0 + w * 0.4f; val cy = 36f
    when (k) {
        "thin" -> {
            drawLine(White.copy(alpha = 0.2f), Offset(at * u, cy * u), Offset((x0 + w) * u, cy * u), 3f * u, StrokeCap.Round)
            drawLine(White, Offset(x0 * u, cy * u), Offset(at * u, cy * u), 3f * u, StrokeCap.Round)
            dot(at, cy, 6f, u, White)
        }
        "wave" -> {
            // played: a 56 dp wave, 4 dp high, stopping 6 dp short of the 4 × 16 handle
            val path = Path().apply { moveTo(x0 * u, cy * u); var px = 0f; while (px <= at - x0 - 6f) { lineTo((x0 + px) * u, (cy + 4f * sin((px / 56f) * 2 * PI).toFloat()) * u); px += 2f } }
            drawPath(path, White, style = Stroke(3.5f * u, cap = StrokeCap.Round))
            drawLine(White.copy(alpha = 0.22f), Offset((at + 6f) * u, cy * u), Offset((x0 + w) * u, cy * u), 3.5f * u, StrokeCap.Round)
            box(at - 2f, cy - 8f, 4f, 16f, u, White, 2f)
        }
        "waves" -> {
            drawLine(White.copy(alpha = 0.2f), Offset(at * u, cy * u), Offset((x0 + w) * u, cy * u), 3f * u, StrokeCap.Round)
            val amps = floatArrayOf(7f, 9.5f, 5f); val lens = floatArrayOf(70f, 110f, 46f); val len = at - x0
            for (j in 0..2) {
                val path = Path().apply { moveTo(x0 * u, cy * u); var px = 0f; while (px <= len) { val env = sin(PI * px / len).toFloat(); lineTo((x0 + px) * u, (cy - amps[j] * env * (0.5f + 0.5f * sin((px / lens[j]) * 2 * PI).toFloat())) * u); px += 3f } }
                drawPath(path, if (j == 1) Sub.copy(alpha = 0.55f * Sub.alpha) else White.copy(alpha = if (j == 0) 0.55f else 0.35f), style = Stroke(2f * u, cap = StrokeCap.Round))
            }
            drawLine(White, Offset(x0 * u, cy * u), Offset(at * u, cy * u), 3f * u, StrokeCap.Round)
            dot(at, cy, 11f, u, White.copy(alpha = 0.25f)); dot(at, cy, 7f, u, White)
        }
        else -> { box(x0, cy - 3.5f, w, 7f, u, White.copy(alpha = 0.18f), 3.5f); box(x0, cy - 3.5f, at - x0, 7f, u, White.copy(alpha = 0.88f), 3.5f) } // Thick
    }
    bar(x0, cy + 23f, 26f, 8f, u, Sub)
}

/**
 * A background as the real [Backdrop] draws it for [t] in style [k], still (live off): the phone's screen laid out at
 * its own dp but a density that makes it the tile's width (so its blurs and buffers are tile-sized, not screen-sized),
 * showing its band around the cover.
 */
@Composable
internal fun BackdropTile(t: Track, k: String) = BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
    val conf = LocalConfiguration.current
    val pw = minOf(conf.screenWidthDp, conf.screenHeightDp).toFloat(); val ph = maxOf(conf.screenWidthDp, conf.screenHeightDp).toFloat()
    val k0 = constraints.maxWidth / pw // px per phone dp
    val hPx = (ph * k0).roundToInt()
    Box(Modifier.layout { m, cs ->
        val p = m.measure(Constraints.fixed(cs.maxWidth, hPx))
        layout(cs.maxWidth, cs.maxHeight) { p.place(0, (cs.maxHeight / 2f - hPx * COVER_Y).roundToInt()) }
    }) { CompositionLocalProvider(LocalDensity provides Density(k0, LocalDensity.current.fontScale)) { Backdrop(t, k, live = false) } }
}

/** The cover as a round [d] disc centred at x, y, its hub and hole ([StyledCover]'s Disc). */
private fun DrawScope.discCover(x: Float, y: Float, d: Float, u: Float, p: TileColors) {
    val r = d / 2f
    dot(x, y, r, u, p.cover(x - r, y - r, d, d, u))
    dot(x, y, r * 0.3f, u, White.copy(alpha = 0.22f))
    drawCircle(Color.Black.copy(alpha = 0.22f), r * 0.3f * u, Offset(x * u, y * u), style = Stroke(r * 0.012f * u))
    dot(x, y, r * 0.12f, u, p.ground)
}

/** A record's grooves: rings of [c], [w] wide, every [step] from [from] in to [to] (radii) around x, y. */
private fun DrawScope.grooves(x: Float, y: Float, from: Float, to: Float, step: Float, w: Float, u: Float, c: Color) {
    var g = from
    while (g > to) { drawCircle(c, g * u, Offset(x * u, y * u), style = Stroke(w * u)); g -= step }
}

/** A Record way ([StyledCover]'s Disc and Record). */
internal fun DrawScope.drawRecordPic(k: String, p: TileColors) {
    val u = size.width / 72f
    drawRect(p.ground)
    when (k) {
        "sleeve" -> {
            // the sleeve, the record half out to its right (94 % of the sleeve, the cover as its 38 % label)
            val sw = 40f / 1.47f; val d = sw * 0.94f; val sx = 16f; val sy = 30f - sw / 2f; val cx = sx + sw
            dot(cx, 30f, d / 2f, u, Color(0xFF111113))
            grooves(cx, 30f, d / 2f * 0.97f, d / 2f * 0.4f, d / 2f * 0.036f * 2f, d / 2f * 0.012f, u, Color(0xFF1C1C20))
            val lr = d * 0.19f
            dot(cx, 30f, lr, u, p.cover(cx - lr, 30f - lr, 2 * lr, 2 * lr, u))
            box(sx, sy, sw, sw, u, p.cover(sx, sy, sw, sw, u), sw / 2f * 0.1f)
        }
        else -> discCover(36f, 30f, 36f, u, p) // Centre: the cover as a turning disc
    }
}

/**
 * A cover shape ([coverAspect], placed as [normalCover] places it): the whole board phone, the cover at its default
 * 80 % width halfway down to the switch above the card, scaled down to end above the switch when it's too tall (Fill the
 * space: edge to edge down to it), the card below.
 */
internal fun DrawScope.drawAspectPic(k: String, p: TileColors) {
    val u = size.height / 60f
    drawRect(p.ground.copy(alpha = 0.35f).compositeOver(Color.Black))
    val sh = 56f; val sw = sh * p.screen; val sx = size.width / u / 2f - sw / 2f; val sy = 2f
    val sc = sh / 1113f // dp → units
    val cardTop = (1113f - 340f + 8f) * sc
    val bottom = cardTop - 56f * sc // normalCover keeps the Standby · Cover · Canvas switch's band (SWITCH_ROOM, 56 dp) clear above the card
    clipPath(Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(sx * u, sy * u, (sx + sw) * u, (sy + sh) * u, CornerRadius(4f * u))) }) {
        drawRect(Brush.verticalGradient(0f to p.ground, 0.7f to p.bg, endY = (sy + sh) * u), Offset(sx * u, sy * u), Size(sw * u, sh * u))
        if (k == "fill") { val ch = bottom - 12f * sc; box(sx, sy, sw, ch, u, p.cover(sx, sy, sw, ch, u), minOf(sw, ch) / 2f * 0.1f) }
        else {
            // too tall for the room above the switch (9:16, Phone): scaled down to fit it, like normalCover
            val ratio = coverAspect(p.ratio, k); val ch = minOf(sw * 0.8f / ratio, bottom); val cw = ch * ratio; val cy = bottom / 2f
            box(sx + (sw - cw) / 2f, sy + cy - ch / 2f, cw, ch, u, p.cover(sx, sy + cy - ch / 2f, cw, ch, u), minOf(cw, ch) / 2f * 0.1f)
        }
        val inset = 15f * sc
        box(sx + inset, sy + cardTop, sw - 2 * inset, sh - cardTop - inset, u, Brush.verticalGradient(listOf(p.card.first, p.card.second)), 30f * sc)
    }
}


/**
 * A Look ([com.wetune.LOOKS]): the whole board phone with that Look's background, cover and card (or none), in the
 * cover's colours: the cover placed as [normalCover] places it, the controls as bars on the card.
 */
internal fun DrawScope.drawLookPic(look: com.wetune.Look, p: TileColors) {
    val u = size.height / 60f
    drawRect(p.ground.copy(alpha = 0.35f).compositeOver(Color.Black))
    val sh = 56f; val sw = sh * p.screen; val sx = size.width / u / 2f - sw / 2f; val sy = 2f
    val sc = sh / 1113f // dp → units
    val cardTop = (1113f - 340f + 8f) * sc
    val bottom = cardTop - 56f * sc
    clipPath(Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(sx * u, sy * u, (sx + sw) * u, (sy + sh) * u, CornerRadius(4f * u))) }) {
        // the background: Gradient (the cover's tone fading down), Blurred art (its colours, soft and dimmed), Colour flow (blobs)
        when (look.background) {
            "blur" -> {
                drawRect(p.cover(sx, sy, sw, sh, u), Offset(sx * u, sy * u), Size(sw * u, sh * u))
                drawRect(Color.Black.copy(alpha = 0.45f), Offset(sx * u, sy * u), Size(sw * u, sh * u))
            }
            "flow" -> {
                drawRect(p.bg, Offset(sx * u, sy * u), Size(sw * u, sh * u))
                listOf(Triple(0.2f, 0.2f, p.cs[0]), Triple(0.85f, 0.45f, p.cs[1]), Triple(0.3f, 0.8f, p.cs[3])).forEach { (fx, fy, col) ->
                    val c = Offset((sx + sw * fx) * u, (sy + sh * fy) * u)
                    drawCircle(Brush.radialGradient(listOf(col.copy(alpha = 0.8f), Color.Transparent), c, sw * 0.7f * u), sw * 0.7f * u, c)
                }
            }
            else -> drawRect(Brush.verticalGradient(0f to p.ground, 0.7f to p.bg, endY = (sy + sh) * u), Offset(sx * u, sy * u), Size(sw * u, sh * u))
        }
        when (look.cover) {
            "edge" -> {
                val ch = sw * 16f / 9f
                drawRect(p.cover(sx, sy, sw, ch, u), Offset(sx * u, sy * u), Size(sw * u, ch * u))
                drawRect(Brush.verticalGradient(0.55f to Color.Transparent, 1f to p.ground, startY = sy * u, endY = (sy + ch) * u), Offset(sx * u, sy * u), Size(sw * u, ch * u))
            }
            "record" -> { val d = sw * 0.8f; discCover(sx + sw / 2f, sy + bottom / 2f, minOf(d, bottom), u, p) }
            else -> { val s = minOf(sw * 0.8f, bottom); box(sx + (sw - s) / 2f, sy + bottom / 2f - s / 2f, s, s, u, p.cover(sx + (sw - s) / 2f, sy + bottom / 2f - s / 2f, s, s, u), s / 2f * 0.1f) }
        }
        val inset = 15f * sc
        if (look.card) box(sx + inset, sy + cardTop, sw - 2 * inset, sh - cardTop - inset, u, Brush.verticalGradient(listOf(p.card.first, p.card.second)), 30f * sc)
        // the title and the seek bar's line on the card (or straight on the background)
        val x = sx + inset + 20f * sc; val w = sw - 2 * (inset + 20f * sc)
        bar(x, sy + cardTop + 30f * sc, w * 0.55f, 18f * sc, u, White)
        bar(x, sy + cardTop + 60f * sc, w * 0.35f, 12f * sc, u, Sub)
        box(x, sy + cardTop + 120f * sc, w, (if (look.seek == "thin") 3f else 7f) * sc, u, White.copy(alpha = 0.3f), 4f * sc)
        box(x, sy + cardTop + 120f * sc, w * 0.4f, (if (look.seek == "thin") 3f else 7f) * sc, u, White, 4f * sc)
        dot(sx + sw / 2f, sy + cardTop + 200f * sc, 30f * sc, u, if (look.controls == "default") Color.Transparent else White.copy(alpha = 0.12f))
        playGlyph(sx + sw / 2f, sy + cardTop + 200f * sc, 36f * sc, u, White)
    }
}

// ---- Immersive ----

/**
 * An immersive overlay ([ImmersiveOverlay]): a 360 dp wide phone's bottom over the Canvas (the
 * cover's colours), the overlay at its dp. No lyric lines (they follow their own setting).
 */
internal fun DrawScope.drawImmersivePic(k: String, p: TileColors) {
    val u = size.width / 360f; val B = size.height / u // the tile's height in dp; the overlay's bottom edge
    drawRect(Brush.verticalGradient(listOf(lerp(p.cs[0], p.cs[1], 0.5f), lerp(p.cs[2], p.cs[3], 0.5f))))
    val pale = Color(0xF0F6F4F0); val ink = Color(0xFF1C1C1E); val frost = Color(0xFF101012).copy(alpha = 0.34f)
    fun thumb(x: Float, y: Float, s: Float, r: Float) = box(x, y, s, s, u, p.cover(x, y, s, s, u), r)
    fun titles(x: Float, cy: Float, t: Float, a: Float, w: Float, c: Color = White, sc: Color = Sub) { bar(x, cy - t * 0.62f, w, t * 0.6f, u, c); bar(x, cy + a * 0.35f, w * 0.6f, a * 0.55f, u, sc) }
    when (k) {
        "pill" -> {
            // a pale frosted pill, 300 dp at most, 28 dp up
            box(30f, B - 82f, 300f, 54f, u, Color(0xFFF0EEEC).copy(alpha = 0.55f), 27f)
            thumb(37f, B - 75f, 40f, 20f); titles(87f, B - 55f, 15f, 12f, 110f, ink, ink.copy(alpha = 0.62f))
            dot(303f, B - 55f, 20f, u, ink); playGlyph(303f, B - 55f, 15f, u, White)
        }
        else -> {
            // Corner stack: no surface, the cover · titles · play row over a 2 dp progress line, 24 dp up
            thumb(20f, B - 82f, 44f, 9f); titles(76f, B - 60f, 16f, 13f, 130f)
            dot(320f, B - 60f, 20f, u, pale); playGlyph(320f, B - 60f, 16f, u, ink)
            box(20f, B - 26f, 320f, 2f, u, White.copy(alpha = 0.26f), 1f); box(20f, B - 26f, 128f, 2f, u, White, 1f)
        }
    }
}

// ---- Standby ----

/**
 * A Standby look ([AlwaysOnScreen]) sideways: its 1113 × 501 dp board frame (the disc on the right) fitted to the tile
 * on black, text as bars, at full brightness with the clock on (each look over the defaults).
 */
internal fun DrawScope.drawStandbyPic(k: String, p: TileColors) = frame(1113f, 501f, SolidColor(Color.Black)) { u ->
    val main = p.main; val sharp = p.sharp
    fun clock(x: Float, y: Float, sz: Float, c: Color = SbGrey1) = bar(x, y + sz * 0.15f, sz * 0.6f * 4.6f, sz * 0.7f, u, c)
    fun text(x: Float, y: Float, sz: Float, w: Float, c: Color) = bar(x, y + sz * 0.2f, w, sz * 0.62f, u, c)
    fun tile(x: Float, y: Float, w: Float, h: Float) = drawRoundRect(SbOutline, Offset(x * u, y * u), Size(w * u, h * u), CornerRadius(32f * u), style = Stroke(2f * u))
    fun progress(x: Float, y: Float, w: Float, h: Float, fill: Color, track: Color = SbTrack) { box(x, y, w, h, u, track, h / 2f); box(x, y, w * 0.4f, h, u, fill, h / 2f) }
    fun disc(cx: Float, cy: Float, r: Float, cover: Float, hole: Float, grooves: Float, ring: Color, track: Color) {
        drawCircle(track, r * u, Offset(cx * u, cy * u), style = Stroke(3f * u))
        drawArc(ring, -90f, 144f, false, Offset((cx - r) * u, (cy - r) * u), Size(2 * r * u, 2 * r * u), style = Stroke(3f * u, cap = StrokeCap.Round))
        if (grooves > 0f) { dot(cx, cy, grooves / 2f, u, Color(0xFF0B0B0B)); var g = 3.5f; while (g < grooves / 2f) { drawCircle(Color(0xFF181818), g * u, Offset(cx * u, cy * u), style = Stroke(u)); g += 8f } }
        drawCircle(p.cover(cx - cover / 2f, cy - cover / 2f, cover, cover, u), cover / 2f * u, Offset(cx * u, cy * u), alpha = if (grooves > 0f) 0.85f else 0.8f)
        dot(cx, cy, hole / 2f, u, Color.Black)
    }
    fun songRow(x: Float, y: Float, w: Float, title: Float) {
        box(x, y, 56f, 56f, u, p.cover(x, y, 56f, 56f, u), 8f)
        text(x + 72f, y + 2f, title, minOf(220f, w - 72f), SbGrey1); text(x + 72f, y + 10f + title, 17f, minOf(140f, w - 72f), SbGrey3)
    }
    when (k) {
        "tiles" -> {
            val c = sbFill(main)
            box(48f, 48f, 470f, 405f, u, c, 32f)
            box(80f, 80f, 52f, 52f, u, p.cover(80f, 80f, 52f, 52f, u), 10f); text(146f, 92f, 20f, 120f, sbDark(main))
            text(80f, 247f, 64f, 380f, sbDark(main)); text(80f, 311f, 64f, 250f, sbDark(main)); text(80f, 387f, 20f, 160f, sbInk(main))
            tile(534f, 48f, 195f, 195f)
            dot(631.5f, 145.5f, 76f, u, Color(0xFF0B0B0B)); drawCircle(SbOutline, 76f * u, Offset(631.5f * u, 145.5f * u), style = Stroke(2f * u))
            repeat(12) { i -> rotate(i * 30f, Offset(631.5f * u, 145.5f * u)) { drawLine(SbGrey3, Offset(631.5f * u, 73.5f * u), Offset(631.5f * u, 85.5f * u), 2.4f * u) } }
            rotate(305f, Offset(631.5f * u, 145.5f * u)) { drawLine(sbBright(sharp), Offset(631.5f * u, 145.5f * u), Offset(631.5f * u, 109.5f * u), 6f * u, StrokeCap.Round) }
            rotate(54f, Offset(631.5f * u, 145.5f * u)) { drawLine(sbBright(sharp), Offset(631.5f * u, 145.5f * u), Offset(631.5f * u, 87.5f * u), 4f * u, StrokeCap.Round) }
            tile(745f, 48f, 320f, 195f); text(775f, 74f, 56f, 110f, SbGrey1); text(775f, 133f, 56f, 60f, SbGrey3)
            tile(534f, 259f, 531f, 194f); text(566f, 283f, 104f, 230f, SbGrey2); text(810f, 340f, 18f, 70f, SbGrey3)
            progress(566f, 426f, 467f, 3f, c, SbOutline)
        }
        "disc_rising" -> {
            // the cover half out of the right edge under a half-ring of progress (mirrors the board's left-edge disc)
            val c = sbFill(main); val cx = 1113f; val cy = 250.5f; val r = 216f
            drawCircle(p.cover(cx - 200f, cy - 200f, 400f, 400f, u), 200f * u, Offset(cx * u, cy * u), alpha = 0.8f)
            dot(cx, cy, 11f, u, Color.Black)
            drawArc(sbDeep(main), 90f, 180f, false, Offset((cx - r) * u, (cy - r) * u), Size(2 * r * u, 2 * r * u), style = Stroke(3f * u))
            drawArc(c, 90f, 72f, false, Offset((cx - r) * u, (cy - r) * u), Size(2 * r * u, 2 * r * u), style = Stroke(3f * u, cap = StrokeCap.Round))
            clock(61f, 64f, 150f); text(67f, 230f, 18f, 190f, SbGrey3)
            text(67f, 320f, 30f, 300f, SbGrey1); text(67f, 360f, 19f, 160f, SbGrey3); text(67f, 394f, 15f, 90f, c)
        }
        "poster" -> {
            val c = sbBright(sharp)
            clock(56f, 40f, 300f, c); text(70f, 340f, 18f, 190f, SbGrey3)
            songRow(700f, 324f, 349f, 24f)
            progress(70f, 412f, 979f, 2f, c)
            text(70f, 426f, 15f, 34f, SbGrey3); text(1015f, 426f, 15f, 34f, SbGrey3)
        }
        else -> { // Record: a black grooved record, the cover its label, in a progress ring (the disc on the right)
            val c = sbBright(sharp)
            disc(815f, 250f, 177f, 136f, 12f, 330f, c, sbDeep(sharp))
            clock(61f, 92f, 120f); text(67f, 226f, 18f, 190f, SbGrey3)
            text(67f, 300f, 28f, 260f, SbGrey1); text(67f, 342f, 20f, 160f, SbGrey3); text(67f, 380f, 15f, 90f, c)
        }
    }
}

private fun art(a: List<Color>) = Brush.linearGradient(a + Color(0xFF2B1F4A))

private fun DrawScope.box(x: Float, y: Float, w: Float, h: Float, u: Float, b: Brush, r: Float = 0f, alpha: Float = 1f) =
    drawRoundRect(b, Offset(x * u, y * u), Size(w * u, h * u), CornerRadius(r * u), alpha = alpha)

private fun DrawScope.box(x: Float, y: Float, w: Float, h: Float, u: Float, c: Color, r: Float = 0f) =
    drawRoundRect(c, Offset(x * u, y * u), Size(w * u, h * u), CornerRadius(r * u))

/** The app's theme [k] (84 × 84 units): a light, dark or half-and-half page. */
internal fun DrawScope.drawThemePic(k: String) {
    val light = Color(0xFFF5F5F7); val dark = Color(0xFF0E0E10)
    when (k) {
        "light" -> drawRect(light)
        "dark" -> drawRect(dark)
        else -> { drawRect(light, size = Size(size.width / 2f, size.height)); drawRect(dark, Offset(size.width / 2f, 0f), Size(size.width / 2f, size.height)) }
    }
    val u = size.width / 84f
    val ink = Color(0xFF8E8E93); val row = Color(0x40808080)
    box(10f, 14f, 40f, 5f, u, ink, 2f); box(10f, 28f, 64f, 18f, u, row, 5f); box(10f, 52f, 64f, 18f, u, row, 5f)
}

/** A library layout [k] (84 × 84 units): list rows, or a grid of two or three across. */
internal fun DrawScope.drawLibraryPic(k: String, a: List<Color>) {
    drawRect(Color(0xFF1C1C1E))
    val u = size.width / 84f
    if (k == "list") for (i in 0..3) { box(8f, 8f + i * 18f, 12f, 12f, u, art(a), 3f); box(24f, 11f + i * 18f, 46f, 5f, u, Color.White.copy(alpha = 0.18f), 2f) }
    else {
        val n = if (k == "grid") 2 else 3; val step = if (k == "grid") 35f else 23.5f; val s = if (k == "grid") 31f else 20f
        for (r in 0..2) for (c in 0 until n) box(8f + c * step, 8f + r * step, s, s, u, art(a), 4f, alpha = 0.85f)
    }
}

/** A row of picture tiles drawn by [draw] (see [TilePicker]). */
@Composable
internal fun DrawnTilePicker(options: List<Pair<String, String>>, value: String, w: Dp, h: Dp, onPick: (String) -> Unit, draw: DrawScope.(String) -> Unit) =
    TilePicker(options, value, w, h, onPick) { k -> Canvas(Modifier.fillMaxSize()) { draw(k) } }

/**
 * A row of picture tiles, one per option (picked one ringed, its label bright); scrolls sideways when they don't fit and
 * opens scrolled to the picked one. [tile] shows an option's picture.
 */
@Composable
internal fun TilePicker(options: List<Pair<String, String>>, value: String, w: Dp, h: Dp, onPick: (String) -> Unit, tile: @Composable (String) -> Unit) {
    val c = WT.c
    val at = options.indexOfFirst { it.first == value }.coerceAtLeast(0)
    val density = LocalDensity.current
    // the picked tile in view from the start: at most the tiles before it, less one so its neighbour shows
    val scroll = rememberScrollState(with(density) { ((w + Space.s + Space.m) * (at - 1).coerceAtLeast(0)).roundToPx() })
    Row(Modifier.horizontalScroll(scroll).padding(horizontal = Space.l, vertical = Space.xs), horizontalArrangement = Arrangement.spacedBy(Space.m)) {
        options.forEach { (key, label) ->
            val on = key == value
            val shape = Radius.Container
            Column(
                Modifier.width(w + Space.s).semantics { selected = on }.press(label + if (on) ", chosen" else "", shape = shape) { onPick(key) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.border(2.dp, if (on) c.on else Color.Transparent, shape).padding(Space.xs)) {
                    Box(Modifier.size(w, h).clip(Radius.shape(Radius.inner(Radius.container, Space.xs))).background(Color.Black)) { tile(key) }
                }
                Txt(label, Type.caption.copy(textAlign = TextAlign.Center), Modifier.padding(top = Space.s), color = if (on) c.on else c.onSecondary, lines = 2)
            }
        }
    }
}
