package com.wetune.ui2

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import kotlin.math.ceil


/**
 * Frosted glass (2026-12-11, the user: "throw away liquid glass, lets use the frosted look"): a blur of what's behind,
 * a translucent tint, and a uniform 1 px hairline so the shape still reads over a plain page. No lens, no invented light.
 * API 31+: one RenderEffect blur of the recorded backdrop, at 1/4 size, for all its panes; below that, a near-solid tint.
 */
object Glass2 {
    const val FROST_BLUR = 16f // dp (2026-12-11, the user: blur a third lighter; was 24)
    const val SHEET_BLUR = 28f // dp: a frosted bottom sheet's own, stronger (2026-12-27, the user)
    const val FROST_SATURATION = 1.4f
    const val SOLID_ALPHA = 0.94f // ≤ API 30: no blur at all, the frost tint at 94%
    const val PLAIN_ALPHA = 0.92f // over a plain page the frost takes the Raised colour, so the shape still shows
    const val PLAIN_COVER_ALPHA = 0.62f // over a plain page with a cover tint: the tint, stronger (2026-12-11, never the neutral grey)
    const val TINT_ALPHA = 0.42f // the frost's tint over the blur (2026-12-11, the user: less dark, the cover's colour; was 0.62 smoke)
    const val TINT_ALPHA_GREY = 0.62f // on a white cover's page (2026-12-30: with less the dock and the mini player hardly stood out)
    const val TINT_ALPHA_LIGHT = 0.58f // on a light base the cover tint needs more of itself to show (2026-12-11, the user: it went missing)
    const val FADE_TINT = 0.2f // the status-bar blur's light cover wash
    const val FADE_SOLID = 0.5f // ≤ API 30: the status-bar fade is this much tint, no blur

    const val FROST_SCALE = 4f // the frost blurs the page at 1/4 size: the blur is that wide anyway (Skia scales big blurs down itself)

    /** The blur radius at 1/[k] size that gives the same gaussian as [blurPx] at full size (RenderEffect: sigma = 0.57735 r + 0.5). Pure, so it's tested. */
    fun smallRadius(blurPx: Float, k: Float): Float = (((0.57735f * blurPx + 0.5f) / k - 0.5f) / 0.57735f).coerceAtLeast(0.1f)

    val FROST = Build.VERSION.SDK_INT >= 31

    /** Bumped when something under the glass changed without a scroll (an image arrived): the shell's glass follows for a moment. */
    var changes by mutableIntStateOf(0)
}

/** What the glass looks through: a recorded display list of the page (no pixel copy), plus a tick to redraw glass with it. */
class Backdrop(val layer: GraphicsLayer, small: GraphicsLayer) {
    var tick by mutableFloatStateOf(0f)
    private val shared = FrostCopy(small, Glass2.FROST_BLUR)

    /**
     * The page blurred ONCE for every pane of this backdrop, at 1/[Glass2.FROST_SCALE] size (2026-12-24, Home lagged: each pane
     * blurred its own full-size copy, so the RenderThread replayed the whole page once per pane every scrolled frame). Each
     * pane that draws records it again (two ops; it then re-renders with what moved under it); it renders once a frame.
     * Drawn back at [Glass2.FROST_SCALE]× from the backdrop's origin. Null till the page has been recorded.
     */
    internal fun frost(d: DrawScope): GraphicsLayer? = shared.of(layer, d)

    /** 0 busy … 1 plain: what's under the glass is flat (a settings page, Search while typing), so the tint rises to show the shape. */
    var plain by mutableFloatStateOf(0f)
    internal var origin by mutableStateOf(Offset.Zero)
}

/** A page blurred by [blur] dp into [small], at 1/[Glass2.FROST_SCALE] size: a [Backdrop]'s one for all its panes, or a frosted sheet's own ([rememberFrost]). */
class FrostCopy internal constructor(private val small: GraphicsLayer, private val blur: Float) {
    private var made = -1f

    /** Null till the page has been recorded. */
    internal fun of(page: GraphicsLayer, d: DrawScope): GraphicsLayer? {
        val s = page.size
        if (s.width <= 0 || s.height <= 0) return null
        val k = Glass2.FROST_SCALE
        val blurPx = blur * d.density
        if (made != blurPx) { small.renderEffect = frost(Glass2.smallRadius(blurPx, k)); made = blurPx }
        with(d) { small.record(IntSize(ceil(s.width / k).toInt(), ceil(s.height / k).toInt())) { scale(1f / k, Offset.Zero) { drawLayer(page) } } }
        return small
    }
}

/** A pane's own blur strength ([blur] dp), apart from its backdrop's shared one; it costs a second blur of the page while the pane shows. */
@androidx.compose.runtime.Composable
fun rememberFrost(blur: Float): FrostCopy {
    val small = rememberGraphicsLayer()
    return remember(small, blur) { FrostCopy(small, blur) }
}

/** [plain]: how flat what it records is to start with ([Backdrop.plain]). */
@androidx.compose.runtime.Composable
fun rememberBackdrop(plain: Float = 0f): Backdrop {
    val layer = rememberGraphicsLayer()
    val small = rememberGraphicsLayer()
    return remember(layer, small) { Backdrop(layer, small).also { it.plain = plain } }
}

/**
 * A page's own ground (its colour and the song's glow, without its content), recorded for frost that sits IN the page: the
 * page is the app backdrop's source, so it can't look through that one. Only the plain pages (settings) have it.
 */
val LocalGround = androidx.compose.runtime.staticCompositionLocalOf<Backdrop?> { null }

/** The frost's tint over the blur. Over a [plain] page it rises so the shape shows: the [cover]'s colour stronger when there is one (never the grey). A white or light grey cover's page is the least bright of all, so there the frost keeps a little more of its own ([Glass2.TINT_ALPHA_GREY]). Pure, so it's tested. */
internal fun frostTint(c: Colors2, tint: androidx.compose.ui.graphics.Color?, plain: Float): androidx.compose.ui.graphics.Color {
    val cover = Tint.calm(tint, c.frost) // a hint of the cover, not its colour (2026-12-24)
    val ta = if (!c.dark) Glass2.TINT_ALPHA_LIGHT else Glass2.TINT_ALPHA + (Glass2.TINT_ALPHA_GREY - Glass2.TINT_ALPHA) * (if (tint == null) 0f else Accent2.lightGrey(tint))
    return cover?.let { it.copy(alpha = ta + (Glass2.PLAIN_COVER_ALPHA - ta).coerceAtLeast(0f) * plain) }
        ?: lerp(c.frost.copy(alpha = Glass2.TINT_ALPHA), c.raised.copy(alpha = Glass2.PLAIN_ALPHA), plain)
}

/**
 * Records this element's drawing as the backdrop every frame it draws, and draws it as usual. [everyMs] > 0: at most
 * that often (between, it just draws): over a playing video, which redraws the element every frame, the frost blurs a
 * snapshot refreshed a few times a second instead of re-blurring every video frame (Moments' Canvas stuttered).
 * [extra]: drawn over the content in the backdrop only, never on screen (Moments: the Canvas video's captured frames,
 * so the frost shows the moving video that plays over this element, not the still under it).
 */
fun Modifier.backdropSource(bd: Backdrop, everyMs: Long = 0, extra: BackdropExtra? = null): Modifier = composed {
    val last = remember { longArrayOf(0L) }
    onGloballyPositioned { bd.origin = it.positionInRoot() }.drawWithContent {
        extra?.watch?.invoke() // read on every draw (a throttled one too), so the extra's next change redraws this
        val now = android.os.SystemClock.uptimeMillis()
        if (Glass2.FROST && (everyMs <= 0 || now - last[0] >= everyMs)) {
            last[0] = now
            bd.layer.record { this@drawWithContent.drawContent(); extra?.draw?.invoke(this) }
            if (extra != null) drawContent() else drawLayer(bd.layer)
            Snapshot.withoutReadObservation { bd.tick += 1f } // glass redraws with this frame; this element isn't subscribed
        } else drawContent()
    }
}

/** What a [backdropSource] adds to its backdrop only: [draw] over the content; [watch] reads the state [draw] depends on. */
class BackdropExtra(val watch: () -> Unit, val draw: DrawScope.() -> Unit)

/**
 * The frost's colour (2026-12-11, the user: "use the cover tint"): the song's or the page's cover colour as a page tint
 * (dark enough for white ink, light enough for dark ink in the light theme), animated by the shell; read at draw time.
 * Null: the theme's neutral frost.
 */
val LocalFrostTint = androidx.compose.runtime.staticCompositionLocalOf<() -> androidx.compose.ui.graphics.Color?> { { null } }

/**
 * The frost tint at half strength (2026-12-12, the user: too much cover colour on Search's field and pills, Library's
 * pills and cards): the surrounding tint halfway to the neutral frost; the selected pill's fill calms with it.
 */
@androidx.compose.runtime.Composable
fun calmFrostTint(): () -> androidx.compose.ui.graphics.Color? {
    val outer = LocalFrostTint.current
    val neutral = T2.c.frost.copy(alpha = 1f)
    return remember(outer, neutral) { { outer()?.let { lerp(neutral, it, CALM_TINT) } } }
}

internal const val CALM_TINT = 0.5f

/** One pane in a [glassPanes] group: [rect] and [corner] in the element's px, [alpha] its fade; [seg] a selected segment (the current tab); [tint] laid over the blur as it is, null the group's. */
class Pane(val rect: Rect, val corner: Float, val alpha: Float = 1f, val seg: Rect? = null, val segCorner: Float = 0f, val tint: androidx.compose.ui.graphics.Color? = null)

/**
 * One piece of frosted glass behind this element's content. [corner] in dp (capsule = height/2).
 * [segment]: an optional selected segment (rect in this element's px, its corner in px), drawn as a lighter fill. [frost]: its own blur, null the shared one.
 */
fun Modifier.glass(bd: Backdrop, corner: Dp, segment: () -> Pair<Rect, Float>? = { null }, tint: (() -> androidx.compose.ui.graphics.Color?)? = null, frost: FrostCopy? = null): Modifier = glassPanes(bd, tint, frost) { size ->
    val s = segment()
    listOf(Pane(Rect(Offset.Zero, size), corner.toPx(), seg = s?.first, segCorner = s?.second ?: 0f))
}

/**
 * Up to three panes of frosted glass behind this element's content, cut from the backdrop's one blur ([Backdrop.frost]), shared with
 * every other pane on it (the bottom row's mini player, tabs and search circle; Home's logo and avatar; the status bar). Nothing is
 * allocated per frame here but the caller's pane list.
 */
fun Modifier.glassPanes(bd: Backdrop, tint: (() -> androidx.compose.ui.graphics.Color?)? = null, frost: FrostCopy? = null, panes: Density.(Size) -> List<Pane>): Modifier = composed {
    val c = T2.c
    val cover = tint ?: LocalFrostTint.current // [tint]: a surface whose frost colour isn't its content's (Now Playing: the navbar's song tint, not the field)
    if (!Glass2.FROST) return@composed drawBehind {
        panes(size).forEach { p ->
            val k = Tint.calm(cover(), c.frost)
            drawRoundRect((if (k != null) k else lerp(c.frost.copy(alpha = Glass2.SOLID_ALPHA), c.raised, bd.plain)).copy(alpha = Glass2.SOLID_ALPHA * p.alpha), p.rect.topLeft, p.rect.size, CornerRadius(p.corner))
            p.seg?.let { s -> drawRoundRect(c.fillPressed.copy(alpha = c.fillPressed.alpha * p.alpha), s.topLeft, s.size, CornerRadius(p.segCorner)) }
        }
    }
    val path = remember { Path() }
    val paint = remember { Paint() }
    var pos by remember { mutableStateOf(Offset.Zero) }
    // its own layer: the tick redraws this pane alone, not the layer it sits in (the shell's row, page and all)
    onGloballyPositioned { pos = it.positionInRoot() }.graphicsLayer().drawBehind {
        bd.tick // redraw with every backdrop frame
        val ps = panes(size)
        if (ps.none { it.alpha > 0f && it.rect.width > 0f && it.rect.height > 0f }) return@drawBehind
        val f = if (frost != null) frost.of(bd.layer, this) else bd.frost(this)
        val o = pos - bd.origin
        val tint = frostTint(c, cover(), bd.plain)
        for (p in ps) {
            if (p.alpha <= 0f || p.rect.width <= 0f || p.rect.height <= 0f) continue
            val faded = p.alpha < 0.999f
            if (faded) drawIntoCanvas { cv -> paint.alpha = p.alpha; cv.saveLayer(p.rect, paint) }
            path.reset()
            path.addRoundRect(RoundRect(p.rect, CornerRadius(p.corner)))
            if (f != null) clipPath(path) { drawFrost(f, o) }
            drawRoundRect(p.tint ?: tint, p.rect.topLeft, p.rect.size, CornerRadius(p.corner))
            p.seg?.let { s -> drawRoundRect(c.fillPressed, s.topLeft, s.size, CornerRadius(p.segCorner)) }
            hairline(c.separator, p.rect, p.corner)
            if (faded) drawIntoCanvas { it.restore() }
        }
    }
}

private val HAIR = Stroke(1f) // px: a hairline, not a rim

private fun DrawScope.hairline(color: androidx.compose.ui.graphics.Color, r: Rect, corner: Float) =
    drawRoundRect(color, Offset(r.left + 0.5f, r.top + 0.5f), Size(r.width - 1f, r.height - 1f), CornerRadius(maxOf(corner - 0.5f, 0f)), style = HAIR)

/** [Backdrop.frost]'s small layer, back at full size where the page is: [o] is this element's place from the backdrop's origin. */
internal fun DrawScope.drawFrost(f: GraphicsLayer, o: Offset) = translate(-o.x, -o.y) { scale(Glass2.FROST_SCALE, Offset.Zero) { drawLayer(f) } }

private fun frost(blur: Float): androidx.compose.ui.graphics.RenderEffect {
    val sat = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(Glass2.FROST_SATURATION) })
    return RenderEffect.createColorFilterEffect(sat, RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP)).asComposeRenderEffect()
}

/**
 * The status-bar blur (2026-12-11, the user: "instead of dark, let's use blur here that fades"): the page under this
 * element through the frost's one RenderEffect blur, a light wash of the frost's cover tint, the whole fading from full
 * at [solid] (a fraction of the height: the status bar) to nothing at the foot. [alpha] read at draw time. Redrawn with
 * the backdrop's ticks, like every frosted pane. Below API 31: a light tint fade alone.
 */
fun Modifier.frostFade(bd: Backdrop, solid: Float, alpha: () -> Float): Modifier = composed {
    val c = T2.c
    val cover = LocalFrostTint.current
    if (!Glass2.FROST) return@composed drawBehind {
        val a = alpha()
        if (a <= 0f) return@drawBehind
        val t = Tint.calm(cover(), c.bg) ?: c.bg
        drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(0f to t.copy(alpha = Glass2.FADE_SOLID * a), solid to t.copy(alpha = Glass2.FADE_SOLID * a * 0.6f), 1f to t.copy(alpha = 0f)))
    }
    val paint = remember { Paint() }
    var pos by remember { mutableStateOf(Offset.Zero) }
    onGloballyPositioned { pos = it.positionInRoot() }.graphicsLayer().drawBehind { // its own layer, as a pane's
        bd.tick // redraw with every backdrop frame
        val a = alpha()
        if (a <= 0f || size.width <= 0f || size.height <= 0f) return@drawBehind
        val f = bd.frost(this)
        val all = Rect(Offset.Zero, size)
        drawIntoCanvas { it.saveLayer(all, paint) }
        if (f != null) clipRect { drawFrost(f, pos - bd.origin) }
        (Tint.calm(cover(), c.frost) ?: c.frost).let { t -> drawRect(t.copy(alpha = Glass2.FADE_TINT)) }
        drawRect(
            androidx.compose.ui.graphics.Brush.verticalGradient(0f to androidx.compose.ui.graphics.Color.Black.copy(alpha = a), solid to androidx.compose.ui.graphics.Color.Black.copy(alpha = a), 1f to androidx.compose.ui.graphics.Color.Transparent),
            blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
        )
        drawIntoCanvas { it.restore() }
    }
}

/**
 * The backdrop for kit pieces drawn BESIDE the page (the shell's chrome: Search's pinned filter pills): the app backdrop
 * the navbar blurs, so they take its exact frost. Null inside a page: the page is that backdrop's source and can't blur
 * itself, so in-page pills take the secondary buttons' frost ([com.wetune.ui2.kit.frostButton]) like the buttons beside them.
 */
val LocalChromeBackdrop = androidx.compose.runtime.staticCompositionLocalOf<Backdrop?> { null }
