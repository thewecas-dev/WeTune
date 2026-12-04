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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.drawscope.DrawScope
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
import com.wetune.ui.LocalHaze
import com.wetune.ui.Txt
import com.wetune.ui.Type
import com.wetune.ui.WT
import com.wetune.ui.press
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlin.math.roundToInt

/*
 * The pictures on Settings' picker tiles. Each tile renders the real part of Now Playing its option changes (the same
 * composables the player draws: Backdrop, StyledCover, SeekBar, the decks, the immersive overlay, Standby), laid out on
 * a phone-sized frame and drawn small, fed with a real cover.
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

/** The plain ground under a tile's one element (a cover, a seek bar). */
internal val TILE_GROUND = Color(0xFF1C1C1E)

/** The phone's own size (dp): the frame every tile is laid out on before it is drawn small. */
@Composable
private fun phone(): Pair<Dp, Dp> = LocalConfiguration.current.let { it.screenWidthDp.dp to it.screenHeightDp.dp }

/**
 * [content] laid out on a [fw] × [fh] dp frame and drawn shrunk to fill this box (the overflow cut, centred; [fit]:
 * all of it shows). The density is scaled rather than the drawing, so blurs and images are made at the small size, never
 * rendered phone-sized first. The real buttons inside take no touch (the tile's own press does) and say nothing.
 */
@Composable
internal fun Shrunk(fw: Dp, fh: Dp, modifier: Modifier = Modifier, fit: Boolean = false, content: @Composable BoxScope.() -> Unit) {
    BoxWithConstraints(modifier.fillMaxSize().clipToBounds(), contentAlignment = Alignment.Center) {
        val k = if (fit) minOf(maxWidth / fw, maxHeight / fh) else maxOf(maxWidth / fw, maxHeight / fh)
        val d = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(d.density * k, d.fontScale)) {
            Box(Modifier.requiredSize(fw, fh).consumeWindowInsets(WindowInsets.systemBars).clearAndSetSemantics {}, content = content)
        }
        // on top: it is hit instead of the buttons under it, and lets the touch go on to the tile
        Box(Modifier.matchParentSize().pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } })
    }
}

/** Now Playing's colours over the card as set (the layer's own rule), and its cover accent, for the real controls. */
@Composable
private fun PlayerColors(t: Track, layout: String, material: String = cardMaterial(), content: @Composable () -> Unit) {
    val base = WT.c
    val c = base.copy(onSecondary = base.on.copy(alpha = 0.68f), onTertiary = base.on.copy(alpha = 0.46f))
    val behind = previewBehind(t, layout, material)
    val colors = readableOn(c, behind)
    val tone = coverTones(coverColors(t.art))?.first
    val accent = tone?.let { readableAccent(it, behind) } ?: Color.Unspecified
    CompositionLocalProvider(LocalColors provides colors, LocalAccent provides accent, LocalBehind provides behind, content = content)
}

/** [behindControls] for [layout] (the one previewed, which may not be the one in use). */
@Composable
private fun previewBehind(t: Track, layout: String, material: String = cardMaterial()): Behind {
    val tone = cardTone(t.art, material)
    if (tone != null) {
        val cs = coverColors(t.art); val dark = WT.c.dark
        return remember(material, cs, dark, tone) { materialBehind(material, backdrop, cs, dark, tone) }
    }
    val card = when {
        solidBlackCard(layout, material) -> Color(0xFF101011)
        cardTintKey() == "none" -> Color.Transparent
        else -> cardTint(t.art)
    }
    val cs = coverColors(t.art)
    val dark = WT.c.dark
    return remember(cs, dark, card) { behindControls(backdrop, cs, dark, card) }
}

/** A background [style] as the player draws it (still: a moving one shows paused). */
@Composable
internal fun BackdropTile(t: Track, style: String) {
    val (pw, ph) = phone()
    Shrunk(pw, ph) { Backdrop(t, style, live = false) }
}

/**
 * The cover in the drawn [style] at the shape [aspect], where Now Playing puts it (normalCover) on the part of the
 * screen above the controls, on the plain ground.
 */
@Composable
internal fun CoverTile(t: Track, style: String, aspect: String = Settings.coverAspect) {
    val (pw, ph) = phone()
    val fh = ph * 0.62f // the room above the controls card, roughly
    val ratio = coverRatio(t.art)
    Shrunk(pw, fh, Modifier.background(TILE_GROUND)) {
        val (rect, corners) = with(LocalDensity.current) { normalCover(pw.roundToPx(), ph.roundToPx(), fh.roundToPx(), ratio, style, aspect) }
        PlacedCover(t, style, rect, corners)
    }
}

/** The cover as the layer draws it at [rect]: plain, squircle and Full width clipped and shadowed here, Full width faded. */
@Composable
private fun PlacedCover(t: Track, style: String, rect: Rect, corners: Corners) {
    val edge = style == "edge"
    val clips = coverClips(style)
    Box(
        Modifier.layout { m, cs ->
            val pl = m.measure(Constraints.fixed(rect.width.roundToInt().coerceAtLeast(1), rect.height.roundToInt().coerceAtLeast(1)))
            layout(cs.maxWidth, cs.maxHeight) { pl.place(rect.left.roundToInt(), rect.top.roundToInt()) }
        }.graphicsLayer {
            if (clips) { shape = corners.shapeFor(style); clip = true }
            shadowElevation = if (clips && !edge) Settings.coverShadowStrength / 100f * 36.dp.toPx() else 0f
            spotShadowColor = Color.Black; ambientShadowColor = Color.Black
        }.then(if (edge) Modifier.edgeFade { 1f } else Modifier),
    ) {
        StyledCover(t, style, corners) { AsyncImage(t.art, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}

/** The seek bar in look [style], as the player draws it (the cover colour when chosen), at a still spot in the song. */
@Composable
internal fun SeekTile(t: Track, style: String) {
    PlayerColors(t, "default") {
        Shrunk(300.dp, 60.dp, Modifier.background(TILE_GROUND), fit = true) {
            Box(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                SeekBar(badge = true, previewFrac = 0.55f, style = if (style == "auto") "thick" else style)
            }
        }
    }
}

/**
 * The controls in [layout] as Now Playing shows them: the background, the card as set (Black card: its own), the title,
 * and the real deck (Classic: seek bar, transport and the Lyrics · Audio · Queue row). No lyric lines.
 */
@Composable
internal fun DeckTile(t: Track, layout: String, material: String = cardMaterial()) {
    val (pw, ph) = phone()
    val fh = 340.dp
    val inset = Settings.npCardInset.coerceIn(0, 24).dp
    val radius = with(LocalDensity.current) { sheetRadiusPx(inset).toDp() } // measured at the real density, then drawn small
    val blackCard = layout == "card"
    // a material (Settings › Now Playing › Card): its own tones; Classic: the tint as set
    val tone = cardTone(t.art, material)
    val cardOn = when (material) { "classic" -> cardTintKey() != "none" || blackCard; "seamless" -> false; else -> true }
    val tint = (if (solidBlackCard(layout, material)) Color(0xFF101011) else cardTint(t.art)).let { if (cardOn) previewBehind(t, layout, material).scrim.compositeOver(it) else it }
    PlayerColors(t, layout, material) {
        Shrunk(pw, fh) {
            Box(Modifier.fillMaxSize().layout { m, cs ->
                // the whole screen's background, its lower part showing: the controls sit at the bottom of the screen
                val bh = ph.roundToPx()
                val pl = m.measure(Constraints.fixed(cs.maxWidth, bh))
                layout(cs.maxWidth, cs.maxHeight) { pl.place(0, cs.maxHeight - bh) }
            }) { Backdrop(t, live = false) }
            // the card's tint (its blur behind it is left out: shortcut, a frosted card reads a little clearer than in the player)
            val card = Modifier.fillMaxSize().padding(start = inset, end = inset, top = 8.dp, bottom = inset).clip(RoundedCornerShape(radius))
            when {
                tone == null -> if (cardOn) Box(card.background(tint))
                material == "seamless" -> Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to tone.top, 1f to tone.bottom.copy(alpha = 1f))))
                else -> {
                    // Vibrant frost: the backdrop under the card, blurred and saturated (Android 12+), then the tint
                    if (material == "frost" && android.os.Build.VERSION.SDK_INT >= 31) {
                        val fx = with(LocalDensity.current) { remember(density) { vibrantBlur(58.dp.toPx(), 1.8f) } }
                        Box(card.graphicsLayer { renderEffect = fx; clip = true }) {
                            Box(Modifier.layout { m, cs ->
                                val bh = ph.roundToPx()
                                val pl = m.measure(Constraints.fixed(pw.roundToPx(), bh))
                                layout(cs.maxWidth, cs.maxHeight) { pl.place(-inset.roundToPx(), fh.roundToPx() - 8.dp.roundToPx() - bh) }
                            }) { Backdrop(t, live = false) }
                        }
                    }
                    Box(card.background(Brush.verticalGradient(listOf(tone.top, tone.bottom))))
                }
            }
            Column(Modifier.fillMaxSize().padding(start = inset + 20.dp, end = inset + 20.dp, top = 30.dp)) {
                TitleBlock(t, center = layout == "capsule") // Capsule centres the title, as in Now Playing
                Spacer(Modifier.height(20.dp))
                if (layout == "default") {
                    SeekBar(badge = true, previewFrac = 0.4f)
                    Transport(Modifier.padding(top = 8.dp))
                    Box(Modifier.padding(top = 8.dp)) {
                        ActionRow()
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                            Box(Modifier.size(56.dp, 44.dp)) { PanelButton(true) { 0f } }
                            Spacer(Modifier.size(56.dp, 44.dp))
                            Box(Modifier.size(56.dp, 44.dp)) { PanelButton(false) { 0f } }
                        }
                    }
                } else ControlDeck(layout)
            }
        }
    }
}

/** An immersive overlay [style] as the player draws it, over the cover standing in for the Canvas (a portrait screen). */
@Composable
internal fun ImmersiveTile(t: Track, style: String) {
    val (pw, ph) = phone()
    val haze = remember { HazeState() }
    CompositionLocalProvider(LocalHaze provides haze) {
        Shrunk(pw, ph, Modifier.background(Color.Black)) {
            AsyncImage(t.art, null, Modifier.fillMaxSize().hazeSource(haze), contentScale = ContentScale.Crop)
            ImmersiveOverlay(t, style, 0, null) { 1f }
        }
    }
}

/** A Standby look [style] as Standby draws it (its own frame, scaled to the tile). */
@Composable
internal fun StandbyTile(t: Track, style: String) {
    val (pw, ph) = phone()
    Shrunk(pw, ph, Modifier.background(Color.Black)) { AlwaysOnScreen(t, style) }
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
    val scroll = rememberScrollState(with(density) { ((w + 20.dp) * (at - 1).coerceAtLeast(0)).roundToPx() })
    Row(Modifier.horizontalScroll(scroll).padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        options.forEach { (key, label) ->
            val on = key == value
            val shape = RoundedCornerShape(14.dp)
            Column(
                Modifier.width(w + 10.dp).semantics { selected = on }.press(label + if (on) ", chosen" else "", shape = shape) { onPick(key) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.border(2.dp, if (on) c.on else Color.Transparent, shape).padding(3.dp)) {
                    Box(Modifier.size(w, h).clip(RoundedCornerShape(10.dp)).background(Color.Black)) { tile(key) }
                }
                Txt(label, Type.caption.copy(textAlign = TextAlign.Center), Modifier.padding(top = 6.dp, bottom = 2.dp), color = if (on) c.on else c.onSecondary, lines = 2)
            }
        }
    }
}
