package com.wetune.ui2.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.graphicsLayer
import com.wetune.ui2.*

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow

/** Header sizes the Collections board fixes (Round 3, 2026-12-11: refs 21, 23, 25, 28). */
object HeaderDims {
    val PHOTO = 440.dp // artist photo, edge to edge (old layout; kept for the Kit)
    val EDIT_STACK = 136.dp // the compact stacked cover in edit mode
    const val WASH_TOP = 0.5f // the cover-colour wash: 50% at the top, 23% halfway, then the background
    const val WASH_MID = 0.23f
    const val PHOTO_SCRIM = 0.18f // ref 21: only a breath of dark under the status bar; the floating buttons are frosted
    const val COVER_W = 0.6f // ref 28: the playlist's centred cover, 60% of the width
    val COVER_MAX = 300.dp
    const val FAN_SCALE = 0.86f // ref 28: the fanned covers a step smaller than the front one, so they read as behind…
    const val FAN_SHIFT = 0.38f // …pushed out to each side (of the front cover's width), a clear third of each showing…
    const val FAN_TILT = 38f // …turned away in perspective (degrees)…
    const val FAN_DIM = 0.3f // …slightly dimmed, not see-through…
    const val FAN_SHADE = 0.6f // …and darker still where they pass under the front cover (its shadow edge), easing out
    const val FAN_FROM = 0.82f // fanning out: they start this big, tucked behind the front cover, unturned, unseen
    const val FAN_STAGGER_MS = 70L // the second cover follows the first
    val ARTIST_PHOTO = 190.dp // ref 25: the artist's round photo (2026-12-11, the user: bigger, about 40% of the width)
    val PHOTO_RING = 3.dp // ref 25: the light ring round it
    const val GLOW_ALPHA = 0.75f // the blurred art behind a header (refs 21, 25, 28)
    val GLOW_BLUR = 40.dp // 2026-12-11, the user: a third lighter (was 64)
    val ARTIST_GLOW = 630.dp // the artist header glow's height on the phone (header ~330 + status and title bars ~100 + GLOW_BELOW): the sheets draw their picture this tall, so it's zoomed the same
    const val ARTIST_VEIL = 0.08f // the field over the artist glow at its top
    val GLOW_BELOW = 200.dp // the glow runs this far past the header's foot, so it melts into the page, no seam (2026-12-11)
    const val GLOW_EASE_FROM = 0.25f // where the glow starts easing into the page colour (of its whole height)
    const val GLOW_FALLBACK_VEIL = 0.7f // ≤ API 30: the sharp picture under this much of the field
    val TITLE = 24.sp // ref 28: the playlist title under its cover
    val NAME = 30.sp // refs 21, 25: the album title over its photo, the artist's name
    val FOLLOW_W = 160.dp // ref 25: the one Follow capsule
}

/** Ref 28's title, refs 21 and 25's names: Hero's weight at the references' sizes. */
private val TitleStyle = Type2.hero.copy(fontSize = HeaderDims.TITLE, lineHeight = 30.sp, letterSpacing = Type2.title.letterSpacing)
private val NameStyle = Type2.hero.copy(fontSize = HeaderDims.NAME, lineHeight = 36.sp)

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

/** Settings group labels: Label style, secondary grey, 32 tall. */
@Composable
fun SettingsGroupLabel(text: String, modifier: Modifier = Modifier) =
    Box(modifier.fillMaxWidth().height(Space2.xl).padding(horizontal = Space2.gutter), contentAlignment = Alignment.CenterStart) {
        BasicText(text, style = Type2.label.copy(color = T2.c.text2))
    }

/**
 * Round 3 (refs 21, 25, 28): the header's art itself, blurred big behind the header and reaching [above] it (up under
 * the status bar), fading into [base] (the page's field) at the header's foot: the page's colour comes out of the
 * picture, as in the references. One static RenderEffect blur. Below API 31 (no blur there) the picture itself,
 * darkened and tinted well into the field. [veil]: the field over the glow at its top (less = more picture). Use
 * inside a Box, behind the header's content; it never adds height.
 */
@Composable
fun BoxScope.ArtGlow(art: String?, base: Color, above: Dp = 0.dp, veil: Float = 0.2f) {
    if (art == null) return
    Box(
        Modifier.matchParentSize().layout { m, cs ->
            val extra = above.roundToPx()
            val tall = cs.maxHeight + extra + HeaderDims.GLOW_BELOW.roundToPx() // overflows the header: drawn, not measured
            val p = m.measure(cs.copy(minHeight = tall, maxHeight = tall))
            layout(cs.maxWidth, cs.maxHeight) { p.place(0, -extra) }
        },
    ) {
        GlowPicture(art, Modifier.matchParentSize())
        Box(Modifier.matchParentSize().background(glowVeil(base, veil)))
    }
}

/** The header glow's picture: a small decode, blurred [HeaderDims.GLOW_BLUR] at [HeaderDims.GLOW_ALPHA], cropped to fill. Shared with the sheets' backdrop. */
@Composable
internal fun GlowPicture(art: String, modifier: Modifier) {
    val blurs = android.os.Build.VERSION.SDK_INT >= 31
    val ctx = coil3.compose.LocalPlatformContext.current
    val model = remember(art, blurs) { coil3.request.ImageRequest.Builder(ctx).data(art).size(if (blurs) 96 else 540).build() } // blurred anyway: a small decode
    coil3.compose.AsyncImage(
        model, null, modifier.then(if (blurs) Modifier.blur(HeaderDims.GLOW_BLUR, BlurredEdgeTreatment.Rectangle) else Modifier).graphicsLayer { alpha = HeaderDims.GLOW_ALPHA },
        contentScale = ContentScale.Crop,
    )
}

/** The field over the glow: [veil] at its top, eased to solid [base]; below API 31 (no blur, the picture sharp) a heavier veil. */
@Composable
internal fun glowVeil(base: Color, veil: Float): Brush {
    val v = if (android.os.Build.VERSION.SDK_INT >= 31) veil else HeaderDims.GLOW_FALLBACK_VEIL
    return remember(base, v) { easedVeil(base, v) }
}

/** [base] from [v] at the top to solid at the foot, eased (smoothstep) so no band shows where it lands. */
private fun easedVeil(base: Color, v: Float): Brush {
    val from = HeaderDims.GLOW_EASE_FROM
    val stops = (0..10).map { i ->
        val t = i / 10f
        val x = ((t - from) / (1f - from)).coerceIn(0f, 1f)
        t to base.copy(alpha = v + (1f - v) * x * x * (3f - 2f * x))
    }
    return Brush.verticalGradient(*stops.toTypedArray())
}

/** Fades this (a photo) out over its lower part, so the blurred glow behind it shows through (ref 21's melt). */
private val FootFade = footFade(1f)

/** The melt's mask at strength [s] (0 none … 1 the header's own): the cover thread's copy grows into it as it lands. */
internal fun footFade(s: Float): Brush = Brush.verticalGradient(*(0..8).map { i -> val t = 0.45f + 0.55f * i / 8f; val x = i / 8f; t to Color.Black.copy(alpha = 1f - s * x * x * (3f - 2f * x)) }.toTypedArray())

private fun Modifier.fadeFoot(): Modifier = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
    drawContent()
    drawRect(FootFade, blendMode = BlendMode.DstIn)
}

/**
 * Playlist pages (and a shelf's "See all"; Round 3, ref 28): the blurred cover glowing behind (from the screen top),
 * the framed cover centred at 60% of the width (the cover thread lands there), two of its songs' covers nearly as big
 * behind it, turned away in perspective and darkened, peeking out at the sides; then one row: [extra] (the heart, a
 * plain icon, else an empty slot) · the centred title over its meta line ([owner] in primary) · [download] (plain);
 * then two equal pills: the white Play and the translucent Shuffle. [glowAbove]: how far above the header the glow reaches.
 */
@Composable
fun CollectionHeader(
    arts: List<String?>, title: String, owner: String, rest: String, modifier: Modifier = Modifier, base: Color = T2.c.bg, glowAbove: Dp = 0.dp,
    playing: Boolean = false, onPlay: () -> Unit, onShuffle: () -> Unit, shuffleOn: Boolean = false,
    download: @Composable () -> Unit = {}, extra: @Composable () -> Unit = {},
    cover: (@Composable (size: Dp, corner: Dp) -> Unit)? = null,
    landing: Boolean = LocalCoverThread.current?.opening != null, // a tile's cover still flying in: the fan waits for it
) {
    val c = T2.c
    val framed = Shape2.concentric(LocalScreenCorner.current, Space2.l)
    Box(modifier.fillMaxWidth()) {
        ArtGlow(arts.firstOrNull(), base, glowAbove, veil = 0.1f) // ref 28: a strong glow of the cover behind it
        Column(Modifier.fillMaxWidth().padding(horizontal = Space2.gutter), horizontalAlignment = Alignment.CenterHorizontally) {
            BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                val w = minOf(maxWidth * HeaderDims.COVER_W, HeaderDims.COVER_MAX)
                // the fan: the songs' covers behind, fanning out once the thread lands and each picture is in
                arts.drop(1).take(2).forEachIndexed { i, a ->
                    val r = Shape2.concentric(framed, w * (1f - HeaderDims.FAN_SCALE) / 2)
                    key(a) { FanCover(a, w, if (i == 0) -1f else 1f, landing, i * HeaderDims.FAN_STAGGER_MS, r) }
                }
                if (cover != null) cover(w, framed) else ArtImage(arts.firstOrNull(), Modifier.size(w), framed, solid = true)
            }
            Spacer(Modifier.height(Space2.l))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(Space2.touch), contentAlignment = Alignment.Center) { extra() }
                Column(Modifier.weight(1f).padding(horizontal = Space2.s), horizontalAlignment = Alignment.CenterHorizontally) {
                    BasicText(title, Modifier.titleWatch(), style = TitleStyle.copy(color = c.text, textAlign = TextAlign.Center), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(Space2.xs))
                    MetaLine(owner, rest)
                }
                Box(Modifier.size(Space2.touch), contentAlignment = Alignment.Center) { download() }
            }
            Spacer(Modifier.height(Space2.gutter))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space2.m)) {
                PlayButton(playing, Modifier.weight(1f), onClick = onPlay)
                PillButton(Icons2.Shuffle, "Shuffle", Modifier.weight(1f), on = shuffleOn, onClick = onShuffle)
            }
        }
    }
}

/** A fanned cover's pose at fan-out progress [p] (0 tucked behind the front cover, 1 fanned) on [side] (-1 left, 1 right). Pure, so it's tested. */
object Fan {
    class Pose(val shift: Float, val tilt: Float, val scale: Float, val alpha: Float)
    fun pose(p: Float, side: Float): Pose {
        val t = p.coerceIn(0f, 1f)
        return Pose(HeaderDims.FAN_SHIFT * side * t, -HeaderDims.FAN_TILT * side * t, HeaderDims.FAN_FROM + (1f - HeaderDims.FAN_FROM) * t, (t * 2f).coerceAtMost(1f))
    }

    /** Fans out only once the cover thread has landed on the header and that cover's picture is in. */
    fun ready(landing: Boolean, loaded: Boolean) = !landing && loaded

    /** The shadow edge: darkest at the side under the front cover ([side] the cover's side), easing out to none at the outer edge. */
    fun shade(side: Float): Brush {
        val dark = Color.Black.copy(alpha = HeaderDims.FAN_SHADE)
        val stops = arrayOf(0f to dark, 0.62f to dark, 1f to Color.Transparent) // the first 62% hides under the front cover anyway
        return if (side > 0f) Brush.horizontalGradient(*stops) else Brush.horizontalGradient(*stops.map { (f, c) -> (1f - f) to c }.reversed().toTypedArray())
    }
}

/**
 * One fanned cover: waits for its picture and for [landing] to end, then fans out from behind the front cover (scale,
 * turn, shift and fade together, [delayMs] after the other). Dimmed, with the front cover's shadow edge on it.
 */
@Composable
private fun FanCover(art: String?, w: Dp, side: Float, landing: Boolean, delayMs: Long, corner: Dp) {
    val s = w * HeaderDims.FAN_SCALE
    var loaded by remember(art) { mutableStateOf(art == null) }
    var done by rememberSaveable(art) { mutableStateOf(false) } // fanned once: scrolling back up doesn't replay it
    val p = remember(art) { androidx.compose.animation.core.Animatable(if (done) 1f else 0f) }
    val still = com.wetune.ui2.reducedMotion()
    androidx.compose.runtime.LaunchedEffect(art, Fan.ready(landing, loaded)) {
        if (Fan.ready(landing, loaded) && p.targetValue < 1f) { kotlinx.coroutines.delay(delayMs); p.animateTo(1f, if (still) Motion2.fade() else Motion2.glide()); done = true }
    }
    val ctx = coil3.compose.LocalPlatformContext.current
    val px = with(androidx.compose.ui.platform.LocalDensity.current) { s.roundToPx() }
    val model = remember(art, px) { coil3.request.ImageRequest.Builder(ctx).data(art).size(px).build() }
    val shade = remember(side) { Fan.shade(side) }
    Box(
        Modifier.size(s).graphicsLayer {
            val pose = Fan.pose(if (still) 1f else p.value, side)
            translationX = w.toPx() * pose.shift
            rotationY = pose.tilt
            scaleX = pose.scale; scaleY = pose.scale
            alpha = if (still) p.value else pose.alpha
            cameraDistance = 12f * density
        }.drawWithContent {
            drawContent()
            val r = CornerRadius(corner.toPx())
            drawRoundRect(Color.Black.copy(alpha = HeaderDims.FAN_DIM), cornerRadius = r)
            drawRoundRect(shade, cornerRadius = r)
        },
    ) {
        coil3.compose.AsyncImage(
            model, null, Modifier.matchParentSize().clip(Shape2.rounded(corner)).skeletonFill(Shape2.rounded(corner), solid = true),
            contentScale = ContentScale.Crop, onSuccess = { loaded = true }, onError = { loaded = true },
        )
    }
}

/** "[owner] · [rest]", centred: the owner in primary. */
@Composable
private fun MetaLine(owner: String, rest: String) = BasicText(
    buildAnnotatedString {
        withStyle(SpanStyle(color = T2.c.text, fontWeight = FontWeight.Medium)) { append(owner) }
        if (rest.isNotBlank()) append(if (owner.isBlank()) rest else " · $rest")
    },
    style = Type2.secondary.copy(color = T2.c.text2, textAlign = TextAlign.Center), maxLines = 1, overflow = TextOverflow.Ellipsis,
)

/**
 * Album pages (Round 3, refs 21 and 23): the cover edge to edge and square, up under the status bar (the cover thread
 * lands on it), melting at its foot into its own blur, which fades into [base] (the page's field); over the melt a [tag]
 * pill and the title centred; then three circles: Shuffle · the white Play (bigger) · [side] (the heart, or Add to
 * queue); then [card] (the album's artist, its length and Download, in a frosted card, as ref 21's release card).
 */
@Composable
fun AlbumHeader(
    art: String?, title: String, tag: String, modifier: Modifier = Modifier, base: Color = T2.c.bg,
    playing: Boolean = false, onPlay: () -> Unit, onShuffle: () -> Unit,
    side: @Composable () -> Unit = {}, card: @Composable () -> Unit = {},
    cover: (@Composable (size: Dp, corner: Dp) -> Unit)? = null,
) {
    val c = T2.c
    Box(modifier.fillMaxWidth()) {
        ArtGlow(art, base)
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val w = maxWidth
                Box(Modifier.size(w)) {
                    Box(Modifier.matchParentSize().fadeFoot()) { if (cover != null) cover(w, 0.dp) else ArtImage(art, Modifier.size(w), 0.dp, size = w) }
                    Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = HeaderDims.PHOTO_SCRIM), 0.16f to Color.Transparent, 0.6f to Color.Transparent, 0.85f to base.copy(alpha = 0.3f), 1f to Color.Transparent)))
                    Column(Modifier.align(Alignment.BottomCenter).padding(horizontal = Space2.l), horizontalAlignment = Alignment.CenterHorizontally) {
                        if (tag.isNotBlank()) PillTag(tag, ink = c.text, ic = Icons2.Album)
                        Spacer(Modifier.height(Space2.s))
                        BasicText(title, Modifier.titleWatch(), style = NameStyle.copy(color = c.text, textAlign = TextAlign.Center), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Row(Modifier.padding(top = Space2.gutter), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space2.l)) {
                CircleButton(Icons2.Shuffle, "Shuffle", size = Space2.touch, onClick = onShuffle)
                PlayCircle(playing, onClick = onPlay)
                Box(Modifier.size(Space2.touch), contentAlignment = Alignment.Center) { side() }
            }
            Box(Modifier.padding(top = Space2.l)) { card() } // edge to edge: the card(s) keep their own inset ([FeatureRow])
        }
    }
}

/**
 * The artist page (Round 3, ref 25): a profile, centred, on the photo's blurred glow (from the screen top, [glowAbove]):
 * the photo as a circle in a light ring (the cover thread lands there), the name, [sub] as a quiet line, then ONE solid
 * Follow capsule (+ Follow / ✓ Following). Play and Shuffle sit on the "Top songs" header.
 */
@Composable
fun ArtistHeader(
    photo: String?, name: String, sub: String, modifier: Modifier = Modifier, following: Boolean = false, base: Color = T2.c.bg, glowAbove: Dp = 0.dp,
    onFollow: () -> Unit,
    cover: (@Composable (size: Dp, corner: Dp) -> Unit)? = null,
) {
    val c = T2.c
    val s = HeaderDims.ARTIST_PHOTO
    Box(modifier.fillMaxWidth()) {
        ArtGlow(photo, base, glowAbove, veil = HeaderDims.ARTIST_VEIL) // ref 21's placement: the photo full bleed behind the profile, blurred
        Column(Modifier.fillMaxWidth().padding(horizontal = Space2.l), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.border(HeaderDims.PHOTO_RING, c.text.copy(alpha = 0.3f), CircleShape).padding(HeaderDims.PHOTO_RING)) {
                if (cover != null) cover(s, s / 2) else ArtImage(photo, Modifier.size(s), s / 2, size = s)
            }
            Spacer(Modifier.height(Space2.gutter))
            BasicText(name, Modifier.titleWatch(), style = NameStyle.copy(color = c.text, textAlign = TextAlign.Center), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (sub.isNotBlank()) BasicText(sub, Modifier.padding(top = Space2.xs), style = Type2.secondary.copy(color = c.text2, textAlign = TextAlign.Center), maxLines = 1, overflow = TextOverflow.Ellipsis)
            val source = remember { MutableInteractionSource() }
            val k = pressScale(pressedOf(source, null))
            Row(
                Modifier.padding(top = Space2.gutter).widthIn(min = HeaderDims.FOLLOW_W).height(Space2.touch).graphicsLayer { scaleX = k; scaleY = k }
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
}

/**
 * The artist's bio (ported from 1.4.0's Bio): three lines, More / Less when it runs longer, and its source ("From
 * Wikipedia") as a caption.
 */
@Composable
fun ArtistBio(bio: String, source: String, modifier: Modifier = Modifier) {
    if (bio.isBlank()) return
    val c = T2.c
    var open by rememberSaveable { mutableStateOf(false) }
    var long by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth().padding(horizontal = Space2.gutter).animateContentSize(Motion2.glide())) {
        BasicText(
            bio, style = Type2.secondary.copy(color = c.text2), maxLines = if (open) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!open) long = it.hasVisualOverflow },
        )
        if (long || open) TextButton2(if (open) "Less" else "More", Modifier.offset(x = -Space2.s)) { open = !open }
        if (source.isNotBlank()) BasicText(source, style = Type2.caption.copy(color = c.text3))
    }
}

/**
 * Redesign (refs 21 and 25): a frosted card at the gutter: a cover ([artSize]), a caption [eyebrow], the title and
 * [sub], and a [trailing] control (a circle button). The artist's latest release, the album's artist, the You sheet's now playing.
 */
@Composable
fun FeatureCard(art: String?, eyebrow: String, title: String, sub: String, modifier: Modifier = Modifier, round: Boolean = false, artSize: Dp = FEATURE_ART, onClick: (() -> Unit)? = null, trailing: @Composable () -> Unit = {}) {
    val c = T2.c
    val r = Shape2.card(LocalScreenCorner.current, artSize + Space2.gutter * 2)
    val source = remember { MutableInteractionSource() }
    val down = pressedOf(source, null) && onClick != null
    val k = pressScale(down)
    Row(
        // frosted in the cover tint; pressed = the frost a step lighter in that tint (never a neutral dark)
        modifier.fillMaxWidth().graphicsLayer { scaleX = k; scaleY = k }.frostButton(Shape2.rounded(r), down)
            .then(if (onClick != null) Modifier.tap(source, title, true, onClick = onClick) else Modifier).padding(Space2.m),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space2.m),
    ) {
        ArtImage(art, Modifier.size(artSize), if (round) artSize / 2 else Shape2.cover(artSize), size = artSize)
        Column(Modifier.weight(1f)) {
            BasicText(eyebrow.uppercase(), style = Type2.caption.copy(color = c.text3), maxLines = 1)
            BasicText(title, style = Type2.row.copy(color = c.text, fontWeight = FontWeight.SemiBold), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (sub.isNotBlank()) BasicText(sub, style = Type2.secondary.copy(color = c.text2), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        trailing()
    }
}

private val FEATURE_ART = 64.dp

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
                BasicText("From a song in the playlist or your photos", style = Type2.secondary.copy(color = c.text2))
            }
        }
        Spacer(Modifier.height(Space2.l))
        Field2(name, onName, "Playlist name", Modifier.padding(horizontal = Space2.gutter), label = "Name")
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
