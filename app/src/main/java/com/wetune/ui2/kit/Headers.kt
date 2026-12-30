package com.wetune.ui2.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.graphicsLayer
import com.wetune.ui2.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow

/** Header sizes the Collections board fixes (Round 3, 2026-12-11: refs 21, 23, 25, 28). */
object HeaderDims {
    val EDIT_STACK = 136.dp // the compact stacked cover in edit mode
    const val PHOTO_SCRIM = 0.18f // ref 21: only a breath of dark under the status bar; the floating buttons are frosted
    val PHOTO_RING = 3.dp // ref 25: the light ring round it
    const val GLOW_ALPHA = 0.75f // the blurred art behind a header (refs 21, 25, 28)
    val GLOW_BLUR = 40.dp // 2026-12-11, the user: a third lighter (was 64)
    const val ARTIST_VEIL = 0.08f // how much of the artist glow is gone at its top already
    const val GLOW_EASE_FROM = 0.25f // where the glow starts melting into the page (of its height)
    const val GLOW_FALLBACK_VEIL = 0.7f // ≤ API 30: the sharp picture fades this much from its top
    val TITLE = 24.sp // ref 28: the playlist title
    val NAME = 30.sp // refs 21, 25: the album title over its photo, the artist's name
    val FOLLOW_W = 160.dp // ref 25: the one Follow capsule
}

/** Ref 28's title, refs 21 and 25's names: Hero's weight at the references' sizes. */
private val TitleStyle = Type2.hero.copy(fontSize = HeaderDims.TITLE, lineHeight = 30.sp, letterSpacing = Type2.title.letterSpacing)
private val NameStyle = Type2.hero.copy(fontSize = HeaderDims.NAME, lineHeight = 36.sp)

/**
 * The one hero (2026-12-29, the user: "ensure the space taken by the album, playlist, artist and downloads hero sections takes the same vertical
 * space", and no cover cut on any side): every collection page's top is [height] tall on a screen [w] × [h] dp, from the screen's top to the end of
 * its button row. Pure, so it's tested.
 */
class HeroGeo(val w: Float, h: Float) {
    /** A square cover: the full width, less where the screen is short or wide, so its buttons stay above the bottom row. */
    val side = minOf(w, h * SHARE, maxOf(h - DOCK - BELOW, LEAST))
    val height = side + BELOW

    /** A picture of [aspect] (width ÷ height): all of it, as big as the room for a square one allows. */
    fun picture(aspect: Float): Pair<Float, Float> = minOf(w, side * aspect).let { it to it / aspect }

    /** How far the foot of a picture [pw] × [ph] runs on under it, in its widths: gone by the hero's end. */
    fun runOn(pw: Float, ph: Float): Float = ((height - ph) / pw).coerceAtMost(CoverTail.EXT)

    companion object {
        const val BELOW = 136f // under a square cover: a title and its line, and the buttons
        const val BUTTONS = 80f // of it: 16, then the 64 every page's buttons are centred in
        const val CLEAR = 0.35f // of the cover: big type may climb over the rest; past it the hero grows, so no text is cut
        private const val SHARE = 0.6f // of the height, on tablets
        private const val DOCK = BarGeometry.HEIGHT + 16f
        private const val LEAST = 120f
    }
}

/** [back]: the page's art, from the screen's top; then [text] and [buttons], held to the hero's foot, at the same height on every page. */
@Composable
fun Hero(modifier: Modifier = Modifier, back: @Composable BoxScope.(HeroGeo) -> Unit, text: @Composable ColumnScope.() -> Unit, buttons: @Composable BoxScope.() -> Unit) {
    val h = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.toFloat()
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val g = remember(maxWidth, h) { HeroGeo(maxWidth.value, h) }
        Box(Modifier.fillMaxWidth().heightIn(min = g.height.dp)) {
            back(g)
            Column(Modifier.align(Alignment.BottomCenter).overCopy().fillMaxWidth().padding(top = (g.side * HeroGeo.CLEAR).dp), horizontalAlignment = Alignment.CenterHorizontally) {
                text()
                Box(Modifier.padding(top = (HeroGeo.BUTTONS.dp - Ctl.PLAY_CIRCLE)).height(Ctl.PLAY_CIRCLE), contentAlignment = Alignment.Center, content = buttons)
            }
        }
    }
}

/** A hero's title: two lines, more only at the biggest font sizes. */
@Composable
private fun heroLines(): Int = if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f) 4 else 2

/** A hero title's colour on its page's [field] ([Accent2.title]), coming in with it. */
@Composable
internal fun heroInk(field: Color): Color {
    val c = T2.c
    return androidx.compose.animation.animateColorAsState(remember(field, c) { Accent2.title(field, c) }, Motion2.fade(), label = "heroInk").value
}

@Composable
internal fun HeroTitle(title: String, style: TextStyle, modifier: Modifier = Modifier, ink: Color = T2.c.text) = BasicText(
    title, modifier.titleWatch(), style = style.copy(color = ink, textAlign = TextAlign.Center),
    maxLines = heroLines(), overflow = TextOverflow.Ellipsis,
)

/** Draws a header's cover at its size and corner, with what lies on it and runs on under it ([HeaderArt]'s foot, at a strength), and tells its shape once it's in. */
typealias HeroCover = @Composable (size: DpSize, corner: Dp, foot: (DrawScope.(Float) -> Unit)?, onShape: (Float) -> Unit) -> Unit

/** The whole of [art] at the screen's top, its foot melting into [base]; where it's narrower than the screen, its sides too. */
@Composable
private fun BoxScope.HeroPicture(art: String?, base: Color, g: HeroGeo, cover: HeroCover?) {
    var shape by rememberSaveable(art) { mutableFloatStateOf(1f) }
    val (w, h) = g.picture(shape)
    // read as it draws: the flying cover keeps the first [draw] it was given
    val foot by rememberUpdatedState(rememberHeroFoot(art, base, g))
    val ground by rememberUpdatedState(base)
    val made by androidx.compose.animation.core.animateFloatAsState(if (foot != null) 1f else 0f, Motion2.fade(), label = "foot")
    val draw: DrawScope.(Float) -> Unit = { a ->
        drawRect(Brush.verticalGradient(0f to Color.Black.copy(alpha = HeaderDims.PHOTO_SCRIM), 1f to Color.Transparent, endY = size.height * 0.16f), alpha = a)
        if (made < 1f) drawRect(footVeil(ground, size.height), alpha = a * (1f - made))
        foot?.let { drawFoot(it, a * made, 0f, size.width, size.height) }
        g.picture(shape).let { (pw, ph) -> if (pw < g.w) drawRect(sideVeil(ground, size.width), size = Size(size.width, size.height * g.height / ph), alpha = a) }
    }
    Box(Modifier.align(Alignment.TopCenter)) {
        if (cover != null) cover(DpSize(w.dp, h.dp), 0.dp, draw) { shape = it } else HeaderArt(art, "", null, DpSize(w.dp, h.dp), 0.dp, foot = draw) { shape = it }
    }
}

/** The light theme's melt ([CoverTail]'s surface goes dark, for white text), and the dark one's till its own is made: its ramp, in the page's colour, there by the edge. */
private fun footVeil(base: Color, h: Float): Brush {
    val top = 1f - CoverTail.FROM
    return Brush.verticalGradient(*Array(9) { i -> i / 8f to base.copy(alpha = CoverTail.ramp(top * (i / 8f - 1f), top, 0f)) }, startY = h * CoverTail.FROM, endY = h)
}

/** The same ramp at a narrow picture's two sides. */
private fun sideVeil(base: Color, w: Float): Brush {
    val stops = (0..8).map { i -> SIDE * i / 8f to base.copy(alpha = CoverTail.ramp(-SIDE * i / 8f, SIDE, 0f)) }
    return Brush.horizontalGradient(*(stops + stops.reversed().map { (t, c) -> 1f - t to c }).toTypedArray(), endX = w)
}
private const val SIDE = 0.16f

/** [CoverTail]'s surface for the whole of [art], whatever its shape, into the page's [base], gone by the hero's end; null in the light theme and till it's made. */
@Composable
private fun rememberHeroFoot(art: String?, base: Color, g: HeroGeo): FootArt? {
    if (art == null || !T2.c.dark) return null
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val key = "$art|${g.w}|${g.height}|${base.value}"
    val made by androidx.compose.runtime.produceState(heroFeet[key], key) {
        value = heroFeet[key] ?: withContext(com.wetune.ui.CoverTone.work(Dispatchers.Default)) {
            smallArt(ctx, art, CoverTail.PX)?.let { b ->
                val w = CoverTail.PX; val h = (w * b.height / b.width).coerceAtLeast(CoverTail.SMALL / 4)
                val px = IntArray(w * h).also { android.graphics.Bitmap.createScaledBitmap(b, w, h, true).getPixels(it, 0, w, 0, 0, w, h) }
                val (pw, ph) = g.picture(b.width / b.height.toFloat())
                val f = CoverTail.room(px, w, h, g.runOn(pw, ph), field = base)
                fun rows(from: Int, n: Int) = android.graphics.Bitmap.createBitmap(f.px, from * w, w, w, n, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
                FootArt(rows(0, f.over), rows(f.over, f.rows - f.over), Color.Unspecified, art)
            }
        }?.also { heroFeet.put(key, it) }
    }
    return heroFeet[key] ?: made?.takeIf { it.of == art } // never another picture's
}
private val heroFeet = android.util.LruCache<String, FootArt>(8)

/**
 * Section header (redesign, refs 21 and 25): "Title ›", the chevron joined to the title and the whole title the tap
 * target when it goes somewhere. A text [action] other than "See all" (Clear) stays on the right. [switches]: the
 * artist page's Albums · Singles as pills in the same slot. [trailing]: buttons on the right (the artist's Shuffle · Play).
 */
@Composable
fun SectionHeader(
    title: String, modifier: Modifier = Modifier, action: String? = "See all", switches: List<String> = emptyList(), selected: Int = 0,
    onSwitch: (Int) -> Unit = {}, trailing: (@Composable RowScope.() -> Unit)? = null, onAction: (() -> Unit)? = null,
) {
    val c = T2.c
    val goes = action == "See all" && onAction != null
    Row(modifier.fillMaxWidth().height(Space2.touch + Space2.xs).padding(start = Space2.gutter, end = if (trailing != null) Space2.gutter else Space2.s), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).fillMaxHeight().then(if (goes) Modifier.tap(remember { MutableInteractionSource() }, "$title, see all", true, onClick = onAction) else Modifier),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space2.xs),
        ) {
            BasicText(title, Modifier.weight(1f, fill = false), style = Type2.title.copy(color = c.text), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (goes) Icon2(Icons2.Chevron, c.text2, Ctl.SMALL)
        }
        when {
            trailing != null -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space2.s), content = trailing)
            switches.isNotEmpty() -> Row(horizontalArrangement = Arrangement.spacedBy(Space2.xs)) { switches.forEachIndexed { i, s -> Chip(s, selected = i == selected) { onSwitch(i) } } }
            action != null && action != "See all" && onAction != null -> TextButton2(action, color = c.text2, onClick = onAction)
        }
    }
}

/** Settings group headings: the section header's Title style in full ink (2026-12-24, the grey label went unnoticed); more room above than below, so it sits with its rows. */
@Composable
fun SettingsGroupLabel(text: String, modifier: Modifier = Modifier) =
    Box(modifier.fillMaxWidth().padding(start = Space2.gutter, end = Space2.gutter, top = Space2.s, bottom = Space2.xs), contentAlignment = Alignment.CenterStart) {
        BasicText(text, Modifier.semantics { heading() }, style = Type2.title.copy(color = T2.c.text))
    }

/**
 * The round artist photo's ground: the photo itself from a small decode, cropped to fill, blurred [HeaderDims.GLOW_BLUR] at [HeaderDims.GLOW_ALPHA],
 * in [base]'s hue (before Android 10, which can't blend that: [base] alone), never brighter than a page may be ([glowPaints]: a photo on white lit up
 * the whole top). It fades out to nothing at its own foot, over the page's own
 * colour, so no edge shows even while that colour is still coming in. Below API 31 (no blur) the picture is sharp, so it's fainter.
 */
@Composable
private fun ArtGlow(art: String?, base: Color, modifier: Modifier) {
    if (art == null) return
    val blurs = android.os.Build.VERSION.SDK_INT >= 31
    val ctx = coil3.compose.LocalPlatformContext.current
    val model = remember(art, blurs) { coil3.request.ImageRequest.Builder(ctx).data(art).size(if (blurs) 96 else 540).build() } // blurred anyway: a small decode
    val melt = remember(blurs) { easedVeil(Color.Black, if (blurs) HeaderDims.ARTIST_VEIL else HeaderDims.GLOW_FALLBACK_VEIL) }
    coil3.compose.AsyncImage(
        model, null,
        modifier.graphicsLayer { alpha = HeaderDims.GLOW_ALPHA; compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent { drawContent(); glowPaints(base).forEach { (c, how) -> drawRect(c, blendMode = how) }; drawRect(melt, blendMode = BlendMode.DstOut) }
            .then(if (blurs) Modifier.lowBlur(HeaderDims.GLOW_BLUR) else Modifier), // a 96 px decode: 1/8 size loses nothing
        contentScale = ContentScale.Crop,
    )
}

/** What is drawn over the artist's blurred photo, in order: the page [base]'s hue, then the page's limit on brightness. Pure, so it's tested. */
internal fun glowPaints(base: Color): List<Pair<Color, BlendMode>> = listOf(base to BlendMode.Color, Accent2.brightest(base) to BlendMode.Darken)

/** [base] from [v] at the top (till [from]) to [most] at [to], eased (smoothstep) so no band shows where it lands. */
internal fun easedVeil(base: Color, v: Float, from: Float = HeaderDims.GLOW_EASE_FROM, to: Float = 1f, most: Float = 1f): Brush {
    val stops = (0..10).map { i ->
        val x = i / 10f
        from + (to - from) * x to base.copy(alpha = v + (most - v) * x * x * (3f - 2f * x))
    }
    return Brush.verticalGradient(*stops.toTypedArray())
}

/**
 * Playlist pages, a shelf's "See all" and an import: the whole cover from the screen's top (the cover thread lands there), melting at its foot
 * into [base] (the page's field); then one row: [extra] (the heart, a plain icon, else an empty slot) · the centred title over its meta line
 * ([owner] a little heavier) · [download] (plain); then two equal pills: the solid Play and the translucent Shuffle.
 */
@Composable
fun CollectionHeader(
    art: String?, title: String, owner: String, rest: String, modifier: Modifier = Modifier, base: Color = T2.c.bg,
    playing: Boolean = false, onPlay: () -> Unit, onShuffle: () -> Unit, shuffleOn: Boolean = false,
    download: @Composable () -> Unit = {}, extra: @Composable () -> Unit = {},
    cover: HeroCover? = null,
) = Hero(
    modifier, back = { HeroPicture(art, base, it, cover) },
    text = {
        Row(Modifier.fillMaxWidth().padding(horizontal = Space2.gutter), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(Space2.touch), contentAlignment = Alignment.Center) { extra() }
            Column(Modifier.weight(1f).padding(horizontal = Space2.s), horizontalAlignment = Alignment.CenterHorizontally) {
                val ink = heroInk(base)
                HeroTitle(title, TitleStyle, ink = ink)
                Spacer(Modifier.height(Space2.xs))
                MetaLine(owner, rest, subInk(ink))
            }
            Box(Modifier.size(Space2.touch), contentAlignment = Alignment.Center) { download() }
        }
    },
) {
    Row(Modifier.fillMaxWidth().padding(horizontal = Space2.gutter), horizontalArrangement = Arrangement.spacedBy(Space2.m)) {
        PlayButton(playing, Modifier.weight(1f), onClick = onPlay)
        PillButton(Icons2.Shuffle, "Shuffle", Modifier.weight(1f), on = shuffleOn, onClick = onShuffle)
    }
}

/** "[owner] · [rest]", centred: the owner a little heavier. */
@Composable
private fun MetaLine(owner: String, rest: String, ink: Color) = BasicText(
    buildAnnotatedString {
        withStyle(SpanStyle(fontWeight = FontWeight.Medium)) { append(owner) }
        if (rest.isNotBlank()) append(if (owner.isBlank()) rest else " · $rest")
    },
    style = Type2.secondary.copy(color = ink, textAlign = TextAlign.Center), maxLines = 1, overflow = TextOverflow.Ellipsis,
)

/**
 * Album pages (Round 3, refs 21 and 23): the whole cover edge to edge from the screen's top (the cover thread lands on it), melting at its
 * foot into [base] (the page's field); a [tag] pill and the title centred over the melt; then three circles: Shuffle · the solid Play
 * (bigger) · [side] (the heart, or Add to queue); then, under the hero, [card] (the album's artist, its length and Download).
 */
@Composable
fun AlbumHeader(
    art: String?, title: String, tag: String, modifier: Modifier = Modifier, base: Color = T2.c.bg,
    playing: Boolean = false, onPlay: () -> Unit, onShuffle: () -> Unit,
    side: @Composable () -> Unit = {}, card: @Composable () -> Unit = {},
    cover: HeroCover? = null,
) = Column(modifier) {
    Hero(
        back = { HeroPicture(art, base, it, cover) },
        text = {
            if (tag.isNotBlank()) PillTag(tag, ink = T2.c.text, ic = Icons2.Album)
            Spacer(Modifier.height(Space2.s))
            HeroTitle(title, NameStyle, Modifier.padding(horizontal = Space2.l), heroInk(base))
        },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space2.l)) {
            CircleButton(Icons2.Shuffle, "Shuffle", size = Space2.touch, onClick = onShuffle)
            PlayCircle(playing, onClick = onPlay)
            Box(Modifier.size(Space2.touch), contentAlignment = Alignment.Center) { side() }
        }
    }
    Box(Modifier.padding(top = Space2.l)) { card() } // edge to edge: the card(s) keep their own inset ([FeatureRow])
}

/**
 * The artist page (Round 3, ref 25; 2026-12-29, the user: the round photo, in the same hero as an album): a circle in a light ring on its own
 * blurred glow, under the title bar ([top]), the name, [sub] as a quiet line, then ONE solid Follow capsule (+ Follow / ✓ Following).
 * Play and Shuffle sit on the "Top songs" header.
 */
@Composable
fun ArtistHeader(
    photo: String?, name: String, sub: String, modifier: Modifier = Modifier, following: Boolean = false, base: Color = T2.c.bg, top: Dp = 0.dp,
    onFollow: () -> Unit,
    cover: HeroCover? = null,
) {
    val c = T2.c
    Hero(
        modifier,
        back = { g ->
            val names = androidx.compose.ui.text.rememberTextMeasurer(1)
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val d = androidx.compose.ui.platform.LocalDensity.current
                val wide = with(d) { (maxWidth - Space2.l * 2).roundToPx() }
                val lines = heroLines()
                val nameH = remember(name, wide, d, lines) { names.measure(name, NameStyle, maxLines = lines, constraints = androidx.compose.ui.unit.Constraints(maxWidth = wide)).size.height }
                // where the name starts: the glow is gone by there, and the photo takes the room over it, less over a two-line name
                val free = g.height.dp - HeroGeo.BUTTONS.dp - with(d) { nameH.toDp() + Type2.secondary.lineHeight.toDp() } - Space2.xs
                val s = maxOf(free - Space2.gutter - top - HeaderDims.PHOTO_RING * 2, (g.side / 2).dp)
                ArtGlow(photo, base, Modifier.fillMaxWidth().height(maxOf(free, (g.side / 2).dp)))
                Box(Modifier.align(Alignment.TopCenter).padding(top = top).border(HeaderDims.PHOTO_RING, c.text.copy(alpha = 0.3f), CircleShape).padding(HeaderDims.PHOTO_RING)) {
                    if (cover != null) cover(DpSize(s, s), s / 2, null) {} else ArtImage(photo, Modifier.size(s), s / 2, size = s)
                }
            }
        },
        text = {
            val ink = heroInk(base)
            HeroTitle(name, NameStyle, Modifier.padding(horizontal = Space2.l), ink)
            BasicText(sub, Modifier.padding(top = Space2.xs, start = Space2.l, end = Space2.l), style = Type2.secondary.copy(color = subInk(ink), textAlign = TextAlign.Center), maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
    ) {
        val source = remember { MutableInteractionSource() }
        val k = pressScale(pressedOf(source, null))
        Row(
            Modifier.widthIn(min = HeaderDims.FOLLOW_W).height(Space2.touch).graphicsLayer { scaleX = k; scaleY = k }
                .then(if (following) Modifier.frostButton(Shape2.capsule) else Modifier.background(primaryFill(), Shape2.capsule))
                .tap(source, if (following) "Following" else "Follow", true, onClick = onFollow).padding(horizontal = Space2.l),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space2.s, Alignment.CenterHorizontally),
        ) {
            val ink = if (following) c.text else c.bg
            Icon2(if (following) Icons2.Check else Icons2.Plus, ink, Ctl.SMALL)
            BasicText(if (following) "Following" else "Follow", style = PlayLabel.copy(color = ink))
        }
    }
}

/**
 * Redesign (refs 21 and 25): a frosted card at the gutter: a cover ([artSize]), a caption [eyebrow], the title and
 * [sub], and a [trailing] control (a circle button, a step lighter than the card). The artist's latest release, the album's artist.
 */
@Composable
fun FeatureCard(art: String?, eyebrow: String, title: String, sub: String, modifier: Modifier = Modifier, round: Boolean = false, artSize: Dp, onClick: (() -> Unit)? = null, trailing: @Composable () -> Unit = {}) {
    val page = LocalPageField.current
    val c = T2.c.onCard(page)
    val card = page?.let { lighter(c, it).compositeOver(it) } // as drawn
    val r = Shape2.card(LocalScreenCorner.current, artSize + Space2.gutter * 2)
    val source = remember { MutableInteractionSource() }
    val down = pressedOf(source, null) && onClick != null
    val k = pressScale(down)
    Row(
        // the page seen through a light layer; pressed = lighter still (never a neutral dark)
        modifier.fillMaxWidth().graphicsLayer { scaleX = k; scaleY = k }.frostButton(Shape2.rounded(r), down)
            .then(if (onClick != null) Modifier.tap(source, title, true, onClick = onClick) else Modifier).padding(Space2.m),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space2.m),
    ) {
        ArtImage(art, Modifier.size(artSize), if (round) artSize / 2 else Shape2.cover(artSize), size = artSize)
        Column(Modifier.weight(1f)) {
            BasicText(eyebrow.uppercase(), style = Type2.caption.copy(color = c.text3), maxLines = 1)
            BasicText(title, style = Type2.row.copy(color = c.text, fontWeight = FontWeight.SemiBold), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (sub.isNotBlank()) BasicText(sub, style = Type2.secondary.copy(color = Accent2.softer(c.text, card)), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        trailing()
    }
}

/**
 * The feature cards under a page's header (2026-12-14, the user): two or more share ONE row that scrolls sideways, each
 * [FEATURE_PEEK] of the width so the next peeks in from the right, 12 apart from the 16 inset, snapping card by card,
 * all one height. One card: at the gutter, full width. Each card takes the [Modifier] it's given.
 */
@Composable
fun FeatureRow(cards: List<@Composable (Modifier) -> Unit>, modifier: Modifier = Modifier) {
    if (cards.isEmpty()) return
    if (cards.size == 1) return cards[0](modifier.padding(horizontal = Space2.gutter))
    // one height for all: a 2-line title's card, so none grows past its neighbours
    val h = featureRowHeight()
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val w = maxWidth * FEATURE_PEEK
        val st = androidx.compose.foundation.lazy.rememberLazyListState()
        androidx.compose.foundation.lazy.LazyRow(
            state = st, contentPadding = PaddingValues(horizontal = Space2.gutter), horizontalArrangement = Arrangement.spacedBy(FEATURE_GAP),
            flingBehavior = androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior(st, androidx.compose.foundation.gestures.snapping.SnapPosition.Start),
        ) { items(cards.size) { i -> cards[i](Modifier.width(w).height(h)) } }
    }
}

@Composable
internal fun featureRowHeight(): Dp = with(androidx.compose.ui.platform.LocalDensity.current) {
    (Type2.caption.lineHeight.toDp() + Type2.row.lineHeight.toDp() * 2 + Type2.secondary.lineHeight.toDp())
} + Space2.m * 2

const val FEATURE_PEEK = 0.85f
private val FEATURE_GAP = 12.dp

/** The end of an album: release date, songs and length, label, as three caption lines before "More by". */
@Composable
fun AlbumFooter(lines: List<String>, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(horizontal = Space2.l)) {
        lines.forEach { BasicText(it, style = Type2.caption.copy(color = T2.c.text3)) }
    }
}

/**
 * Edit mode for your playlist: Cancel / Done replace Back / More; a compact header (136 stacked cover + "Change cover");
 * the name field (Surface, 56, card corner, caption label inside).
 */
@Composable
fun PlaylistEditHeader(arts: List<String?>, name: String, onName: (String) -> Unit, onCancel: () -> Unit, onDone: () -> Unit, onChangeCover: () -> Unit, modifier: Modifier = Modifier) {
    val c = T2.c
    val framed = Shape2.concentric(LocalScreenCorner.current, Space2.l)
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = Space2.s)) {
            TextButton2("Cancel", color = c.text2, onClick = onCancel)
            Spacer(Modifier.weight(1f))
            TextButton2("Done", onClick = onDone)
        }
        Spacer(Modifier.height(Space2.s))
        Row(Modifier.padding(horizontal = Space2.l), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space2.l)) {
            StackedArt(arts, HeaderDims.EDIT_STACK, step = Space2.l, rise = Space2.m, corner = { framed })
            Column {
                BasicText("Cover", style = Type2.caption.copy(color = c.text3))
                TextButton2("Change cover", Modifier.offset(x = -Space2.s), onClick = onChangeCover)
                BasicText("From a song in the playlist or your photos", style = Type2.secondary.copy(color = subInk()))
            }
        }
        Spacer(Modifier.height(Space2.l))
        CompositionLocalProvider(LocalColors2 provides c.onCard(LocalPageField.current)) { Field2(name, onName, "Playlist name", Modifier.padding(horizontal = Space2.gutter), label = "Name", background = Modifier.frostButton(Shape2.capsule)) }
    }
}

/** A caption line over a list (Up next, "12 songs · drag to reorder"). */
@Composable
fun CaptionLine(text: String, modifier: Modifier = Modifier, start: Dp = Space2.l) =
    BasicText(text, modifier.padding(start = start, end = Space2.gutter), style = Type2.caption.copy(color = T2.c.text3))

/**
 * On a page's big title: tells the shell (Chrome2.titleUnder) once the title's foot has scrolled under the floating
 * title bar, so the bar's small title fades in only then, never over the big one at rest (2026-12-11, the user).
 */
@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
internal fun Modifier.titleWatch(): Modifier {
    val key = LocalThreadPage.current
    val d = androidx.compose.ui.platform.LocalDensity.current
    val barFoot = WindowInsets.systemBarsIgnoringVisibility.getTop(d) + with(d) { (Space2.s + Ctl.BAR).toPx() } // where Shell floats the bar
    androidx.compose.runtime.DisposableEffect(key) { onDispose { Chrome2.titleUnder.remove(key) } }
    return onGloballyPositioned {
        val under = it.positionInWindow().y + it.size.height < barFoot
        if (Chrome2.titleUnder[key] != under) Chrome2.titleUnder[key] = under
    }
}
