package com.wetune.ui.player

import androidx.compose.ui.draw.clip
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.draw.blur
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.hazeEffect
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.text.drawText
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import coil3.compose.AsyncImage
import com.wetune.Playback
import com.wetune.Settings
import com.wetune.sources.Track
import com.wetune.ui.drawPlayPause
import com.wetune.ui.Cover
import com.wetune.ui.Icons
import com.wetune.ui.Icon
import com.wetune.ui.LocalHaze
import com.wetune.ui.Motion
import com.wetune.ui.Nav
import com.wetune.ui.Route
import com.wetune.ui.TrackMenu
import com.wetune.ui.Radius
import com.wetune.ui.addSquircle
import com.wetune.ui.Rows
import com.wetune.ui.Space
import com.wetune.ui.TextSize
import com.wetune.ui.WT
import com.wetune.ui.press
import com.wetune.ui.LocalColors
import com.wetune.youtube.YouTube
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.unit.em
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import com.wetune.ui.Txt
import com.wetune.ui.Type
import androidx.compose.ui.semantics.onClick

/**
 * The full-size artwork at a fixed 1200 px. Left to the layout, Coil sizes the request to the cover at the moment it
 * loads, and a song changing under Lyrics / Queue (cover = the 52 dp thumbnail) stayed blurry once the cover grew back.
 */
@Composable
private fun hiResArt(art: String?): Any? {
    val ctx = coil3.compose.LocalPlatformContext.current
    return remember(art) { coil3.request.ImageRequest.Builder(ctx).data(com.wetune.youtube.hiRes(art)).size(1200).build() }
}

/** Where the cover sits in the layer at rest (layer coordinates), for the open/close morph from the mini player. */
private class Geo {
    var titleH = 0 // the header title's measured height (px), written while the header measures; read in the same pass
    // the big cover's own rect. Kept still while a panel opens, so the cover (and a Canvas's video view) isn't re-laid out
    // every frame of it.
    var base by mutableStateOf(Rect.Zero); var baseRadius by mutableStateOf(Corners.Zero)
    var card by mutableStateOf(androidx.compose.ui.unit.IntOffset.Zero) // the card's top-left, to line its blurred copy up with the screen
    var screen by mutableStateOf(androidx.compose.ui.unit.IntSize.Zero)
    var slotH by mutableStateOf(0f) // the mini player's height (px), for the card's round ends at rest
    var slotW = 0f // the mini player's width (px): the carousel swipe's span
    // Full width cover: how far the background slides down (px), to the top of the cover's fade, so a background's own top (where most
    // put their colour) shows below the cover instead of under it; 0 = the whole screen
    var backTop by androidx.compose.runtime.mutableIntStateOf(0)
    var art by mutableStateOf<String?>(null) // the big cover's artwork last drawn (null: none drew)
    var artKey: coil3.memory.MemoryCache.Key? = null // its image in Coil's memory cache: the next song's placeholder
    // where the surface is: k = 0 open … 1 the mini player; small = the title's small look.
    // Written by the layout each frame, read by the shared nodes in their own layout / draw
    // Now Playing's sheet while it opens / closes: a rect growing from the mini player's slot to the screen, round-cornered as the pill
    var sheet by mutableStateOf(Rect.Zero); var sheetR by androidx.compose.runtime.mutableFloatStateOf(0f)
    var k by androidx.compose.runtime.mutableFloatStateOf(1f); var small by androidx.compose.runtime.mutableFloatStateOf(1f)
    var zoom by androidx.compose.runtime.mutableFloatStateOf(1f) // sideways: the cover drawn smaller beside a panel (Landscape.kt)
}

/**
 * The player: ONE surface for every state, composed at the app root while a song is loaded. At rest it IS the mini
 * player in the dock's slot ([Dock.miniSlot]); opened, the same card is Now Playing's frosted controls sheet (normal →
 * Lyrics / Audio → full screen; Queue straight to full screen); in immersive view it fades for the Canvas overlay (Immersive.kt). The cover,
 * the title + artist and play / pause are single nodes moved between those states (never two copies); everything else
 * fades in place. The heavy parts (backdrop, big cover, panels) are composed only while Now Playing is open or moving.
 */
@Composable
@OptIn(ExperimentalLayoutApi::class)
fun NowPlayingLayer() {
    val p = NowPlaying.progress
    val visible by remember { derivedStateOf { p.value > 0f || p.isRunning } }
    val t = Playback.current
    // upright: the lid rises with the navbar as a song loads (Dock.kt)
    val lidIn by animateFloatAsState(if (t != null) 1f else 0f, com.wetune.ui.Motion.fold(), label = "lid")
    if (t == null) { if (visible) LaunchedEffect(Unit) { NowPlaying.close() }; return }
    // a page (Lyrics, Queue, Audio) up or moving, upright (PageRoom.kt)
    val pageOn by remember { derivedStateOf { NowPlaying.page.value > 0f || NowPlaying.page.isRunning } }
    val pageUp by remember { derivedStateOf { NowPlaying.page.value >= 1f } }
    HideStatusBar(Settings.npHideStatus && NowPlaying.isOpen && !pageOn) // pages keep the status bar above their lid
    val geo = remember { Geo() }
    val base = WT.c
    val appHaze = LocalHaze.current
    // upright, Now Playing is a full-size room below the tabs' row, moved by its layer only: at rest its top edge (the
    // lid) shows under the navbar ([Parallax]). Sideways the card still grows from the mini player's slot in the dock
    val room = !isWide()
    NowPlaying.wide = !room
    // turned while a page or panel is up: sideways keeps the panels, upright the pages
    LaunchedEffect(room) {
        if (!room && NowPlaying.page.value > 0f) { NowPlaying.panel = Pages.panelOf(NowPlaying.pageIndex); NowPlaying.tray = false; NowPlaying.page.snapTo(0f) }
        else if (room && NowPlaying.panel != NowPlaying.Panel.None) { NowPlaying.pageIndex = Pages.pageOf(NowPlaying.panel); NowPlaying.panel = NowPlaying.Panel.None; NowPlaying.page.snapTo(1f) }
    }
    val navBottom = WindowInsets.navigationBars.getBottom(LocalDensity.current)
    val density = LocalDensity.current
    val statusTop = WindowInsets.statusBarsIgnoringVisibility.getTop(density)
    PlayerColors(t, base) {
    Box(Modifier.fillMaxSize()) {
        // under Now Playing: the page's material (the lid's, dimmed below it), uncovered as Now Playing shrinks into the lid
        if (room && pageOn) PageBack(t, statusTop)
        if (visible) {
            // sideways the app beneath dims a little while Now Playing covers it (upright the row dims itself, Root)
            if (!room) Box(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black.copy(alpha = 0.35f * p.value)) })
            Box(Modifier.fillMaxSize().pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }) // nothing reaches the app beneath
        }
        // at rest nothing full-size is placed, so touches outside the mini player reach the app. Home's Continue card
        // stands in for the mini player while it shows: one or the other, never both
        val hideMini = com.wetune.ui.Dock.continueShown && !visible
        val miniAlpha by androidx.compose.animation.core.animateFloatAsState(if (hideMini) 0f else 1f, com.wetune.ui.Motion.small(), label = "mini")
        // only at rest: fading the whole layer while Now Playing moves let the app show through its backdrop
        val layerAlpha = if (visible) 1f else miniAlpha
        if (layerAlpha > 0f) Box(Modifier.fillMaxSize().graphicsLayer {
            alpha = layerAlpha
            if (room) {
                val span = com.wetune.ui.Dock.lidTop(size.height, navBottom, this)
                translationY = Parallax.room(span, p.value) + (size.height - span) * (1f - lidIn)
                // the lid's top corners: 22 dp continuous, square once open
                val r = com.wetune.ui.Radius.container.toPx() * (1f - p.value)
                shape = androidx.compose.foundation.shape.GenericShape { s, _ -> addSquircle(Rect(0f, 0f, s.width, s.height), r, r, 0f, 0f) }
                clip = true
            }
        }) {
            // a page coming up: Now Playing's cover, title and play glide into the page's lid (Player); not drawn once it's up
            Box(Modifier.drawWithContent { if (!room || NowPlaying.page.value < 1f) drawContent() }) { Player(t, geo, base, appHaze, visible, pageUp = room && pageUp) }
        }
        // over it: the page's tabs or tray, the pages, and the lid at the top
        if (room && pageOn) PageFront(t, statusTop)
    }
    }
}

/** Now Playing's own colours over the app's [base], and the cover accent, for [content]. */
@Composable
private fun PlayerColors(t: Track, base: com.wetune.ui.WeColors, content: @Composable () -> Unit) {
    // inside Now Playing, secondary text is see-through foreground rather than fixed grey: grey vanishes on mid-tone backdrops
    val npColors = remember(base) { base.copy(onSecondary = base.on.copy(alpha = 0.68f), onTertiary = base.on.copy(alpha = 0.46f)) }
    // the cover tone (seekColors' source, lifted the same way) for press washes, toggles and the play ring
    val tone = coverTones(coverColors(t.art))?.first
    val accent = remember(tone, base.on) { tone?.let { liftTone(it, base.on.luminance() > 0.5f) } ?: Color.Unspecified }
    CompositionLocalProvider(LocalColors provides npColors, com.wetune.ui.LocalAccent provides accent, content = content)
}

/**
 * Customize's live preview: THE player for [t], open, showing [panel] (None: Now Playing) or in immersive view, laid out
 * in whatever size it's given (the phone's). It reads the same Settings, song and clock, but never the real player's state
 * (open / drag progress, panel, immersive, Dock) and never writes any of it; the caller takes its touches.
 */
@Composable
internal fun PlayerPreview(t: Track, panel: NowPlaying.Panel = NowPlaying.Panel.None, immersive: Boolean = false) {
    val base = WT.c
    val geo = remember { Geo() }
    val haze = LocalHaze.current
    CompositionLocalProvider(LocalPlayerPreview provides remember(panel, immersive) { PreviewOf(panel, immersive) }) {
        PlayerColors(t, base) { Player(t, geo, base, haze, visible = true) }
    }
}

/** Hides the status bar while [hide] (swipe shows it briefly); always restores it when Now Playing goes away. */
@Composable
private fun HideStatusBar(hide: Boolean) {
    val view = LocalView.current
    DisposableEffect(hide) {
        val window = view.context.activity()?.window
        val ctl = window?.let { WindowCompat.getInsetsController(it, view) }
        if (hide) {
            ctl?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            ctl?.hide(WindowInsetsCompat.Type.statusBars())
        } else ctl?.show(WindowInsetsCompat.Type.statusBars())
        onDispose { ctl?.show(WindowInsetsCompat.Type.statusBars()) }
    }
}

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

/**
 * The cover's rect and corner radius in the normal state: 80 % of the screen wide, halfway between the screen's top
 * edge and the controls card's top ([cardTop]), cropped to the chosen shape. "edge" (Full width): edge to edge at the
 * very top. "fill" (Fill the space): down to the controls card.
 */
fun Density.normalCover(w: Int, h: Int, cardTop: Int, art: Float = 1f, style: String = coverStyle, aspect: String = Settings.coverAspect, floor: Int = 0): Pair<Rect, Corners> {
    val bottom = cardTop - Space.l.roundToPx()
    val ratio = coverAspect(art, aspect) // width / height
    // Never into the switch's band: a cover reaching into it ends at it from the same top, scaled down; at most to its
    // smallest size ([minH]), past which it moves up instead. Returns its top and height.
    fun fit(top: Float, ch: Float, minH: Float): Pair<Float, Float> {
        val fh = maxOf(minOf(ch, bottom - top), minOf(minH, ch, bottom.toFloat())).coerceAtLeast(1f)
        return minOf(top, bottom - fh) to fh
    }
    if (style == "edge") {
        val full = if (aspect == "fill") bottom.toFloat() else w / ratio
        // Full width stays edge to edge: it's cropped shorter rather than narrowed, so its fade ends above the switch
        val (top, ch) = fit(0f, full, full * 0.55f)
        return Rect(0f, top, w.toFloat(), top + ch) to Corners.Zero
    }
    val corners = Corners.all(Radius.container.toPx())
    if (aspect == "fill") return Rect(0f, 0f, w.toFloat(), (bottom - Space.m.toPx()).coerceAtLeast(1f)) to corners
    val ch0 = w * COVER_WIDTH / ratio
    // a boxed cover: centred between [floor] (the band Standby · Cover · Canvas takes at the top) and the card
    val (top, ch) = fit(maxOf((floor + bottom) / 2f, floor + ch0 / 2f) - ch0 / 2f, ch0, w * 0.55f / ratio)
    val cw = ch * ratio
    return Rect((w - cw) / 2f, top, (w + cw) / 2f, top + ch) to corners
}

/** The boxed cover's width (of the screen's): the old default, now fixed. Its corners are [Radius.container]. */
internal const val COVER_WIDTH = 0.8f

/**
 * The phone's whole screen shape, width / height in portrait, status and navigation bars included (the app window's
 * size leaves them out and gives too short a shape).
 */
private val screenRatio: Float by lazy {
    val wm = com.wetune.App.ctx.getSystemService(android.view.WindowManager::class.java)
    val (a, b) = if (android.os.Build.VERSION.SDK_INT >= 30) wm.maximumWindowMetrics.bounds.let { it.width() to it.height() }
    else android.util.DisplayMetrics().also { @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(it) }.let { it.widthPixels to it.heightPixels }
    minOf(a, b).toFloat() / maxOf(a, b).coerceAtLeast(1)
}

/** Width / height of the cover's crop (Settings.coverAspect); "device" (the phone's screen) is for the pickers' sketches only. */
@Suppress("UNUSED_PARAMETER")
fun coverAspect(art: Float, key: String = Settings.coverAspect): Float = when (key) {
    "3:4" -> 0.75f; "9:16" -> 9f / 16f
    "device" -> screenRatio
    else -> 1f
}

/**
 * The controls sheet's corner radius in px: concentric with the screen's own rounded corners (screen radius − the
 * sheet's [inset]), never under [Radius.container]. No corner info (before Android 12): 30dp.
 */
@Composable
fun sheetRadiusPx(inset: androidx.compose.ui.unit.Dp): Float {
    val d = LocalDensity.current
    val view = LocalView.current
    val screen = remember(view) {
        if (android.os.Build.VERSION.SDK_INT >= 31) view.rootWindowInsets?.getRoundedCorner(android.view.RoundedCorner.POSITION_BOTTOM_LEFT)?.radius ?: 0 else 0
    }
    return with(d) { if (screen <= 0) 30.dp.toPx() else maxOf(screen - inset.toPx(), Radius.container.toPx()) }
}

/** The controls card's margin from the screen's edges (the old default, now fixed). */
val CARD_INSET = Space.l

/**
 * Three tones from a cover's sampled colours: accent (the most colourful), dominant (their average) and neutral (the
 * least colourful, dimmed toward grey). Null until the cover's colours are known.
 */
fun coverTones(colors: List<Color>?): Triple<Color, Color, Color>? {
    if (colors.isNullOrEmpty()) return null
    fun sat(c: Color): Float { val hsv = FloatArray(3); android.graphics.Color.colorToHSV(c.toArgb(), hsv); return hsv[1] * hsv[2] }
    val accent = colors.maxBy(::sat)
    val dominant = Color(colors.sumOf { it.red.toDouble() }.toFloat() / colors.size, colors.sumOf { it.green.toDouble() }.toFloat() / colors.size, colors.sumOf { it.blue.toDouble() }.toFloat() / colors.size)
    val neutral = androidx.compose.ui.graphics.lerp(colors.minBy(::sat), Color(0xFF8E8E93), 0.45f)
    return Triple(accent, dominant, neutral)
}

/**
 * [c] with its text colours set for reading on [b] (keeps everything else, incl. the theme): near-black ink on a light
 * surface, white on a dark one; the quieter text lifted to 4.5:1 and the faintest to 3:1 on the area's hardest spot.
 */
fun readableOn(c: com.wetune.ui.WeColors, b: Behind): com.wetune.ui.WeColors {
    val on = if (b.light) INK_DARK else Color.White
    fun quiet(alpha: Float, min: Float) = com.wetune.ui.liftToContrast(on.copy(alpha = alpha).compositeOver(b.bg), b.bg, on, min)
    return if (b.light) c.copy(
        on = on, onSecondary = quiet(0.64f, 4.5f), onTertiary = quiet(0.44f, 3f),
        chip = Color.Black.copy(alpha = 0.08f), primary = Color(0xFF1C1C1E), onPrimary = Color.White,
    ) else c.copy(
        on = on, onSecondary = quiet(0.68f, 4.5f), onTertiary = quiet(0.46f, 3f),
        chip = Color.White.copy(alpha = 0.12f), primary = Color(0xFFF2F2F2), onPrimary = Color.Black,
    )
}

/** The cover accent ([liftTone]) lifted until it reads at 4.5:1 on [b] (it colours toggles' labels and icons). */
fun readableAccent(tone: Color, b: Behind): Color {
    val toward = if (b.light) INK_DARK else Color.White
    return com.wetune.ui.liftToContrast(liftTone(tone, !b.light), b.bg, toward)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Player(t: Track, geo: Geo, appColors: com.wetune.ui.WeColors, appHaze: HazeState, visible: Boolean, pageUp: Boolean = false) {
    val c = WT.c
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    // Customize's preview (PlayerPreview): open, still, its own panel; it never reads or writes the real player's state
    val preview = LocalPlayerPreview.current
    val panel = preview?.panel ?: NowPlaying.panel
    val full = panel != NowPlaying.Panel.None // every panel (Lyrics, Queue, Audio) takes the full screen
    // Lyrics / Queue also move their buttons beside prev · play · next; Audio keeps the bottom row (with its own button)
    val beside = panel == NowPlaying.Panel.Queue || panel == NowPlaying.Panel.Lyrics
    val f = animateFloatAsState(if (full) 1f else 0f, Motion.push(), label = "full")
    val b = animateFloatAsState(if (beside) 1f else 0f, Motion.push(), label = "beside")
    // sideways (Landscape.kt): the cover stays in its left pane, so what a panel does to it in portrait (fade, flatten) is off
    val land = preview == null && isWide() // the preview is the phone held upright
    // upright (NowPlayingLayer): Now Playing is a full-size room under the tabs' row, its top edge the lid (the mini
    // player). Its backdrop is the lid's material, so it's there at rest; the shared parts glide to the lid
    val room = preview == null && !land
    val backOn = visible || room
    // what the lid's title, play and chip read on: the room's backdrop upright, the app's frost sideways
    val miniColors = if (room) c else appColors
    val sides = wideSides()
    val fc: () -> Float = { if (land) 0f else f.value }
    // the panel showing or last shown (it stays while it fades out), for the panel's laid-out height
    val lastPanel = remember { arrayOf(NowPlaying.Panel.Lyrics) }
    if (panel != NowPlaying.Panel.None) lastPanel[0] = panel
    // Immersive Canvas: the Canvas full screen over a compact bar (art · title · plain progress · play)
    // whether this song has a moving cover; while a new song's lookup is out, the last answer holds (going out of immersive
    // view and back in, or the switch blinking, at every song change looked broken)
    val videoKnown = !Settings.npVideoCover || videoCheckedFor == t.id
    val hadVideo = remember { booleanArrayOf(false) }
    if (videoKnown) hadVideo[0] = NowPlaying.videoFor == t.id
    val hasVideo = Settings.npVideoCover && hadVideo[0]
    val canImmersive = hasVideo && NowPlaying.videoOn
    // Standby / Cover (/ Canvas when the song has one) is always there now: Standby works for every song
    val switchShow = animateFloatAsState(
        1f,
        if (hasVideo) androidx.compose.animation.core.spring(dampingRatio = 0.85f, stiffness = 320f) else tween(180, easing = Motion.Standard),
        label = "switchShow",
    )
    // one even curve both ways: the emphasized one did most of this full-screen morph in its first two frames
    val ivOn = if (preview != null) preview.immersive else canImmersive && NowPlaying.immersive && !full
    val iv = animateFloatAsState(if (ivOn) 1f else 0f, tween(IMMERSIVE_MS, easing = Motion.Standard), label = "immersive")
    // Full width: the background slides below the cover only while an artwork is drawn (none: it fills the screen)
    val artIn = animateFloatAsState(if (geo.art != null) 1f else 0f, tween(Motion.GLOW), label = "art")
    val autoIn = Settings.npImmersiveAuto
    if (preview == null) LaunchedEffect(canImmersive && videoKnown && visible, t.id, autoIn) {
        // the auto option: in whenever the song turns out to have a Canvas (while Now Playing shows, or as it opens),
        // except the song the user tapped out of
        if (visible && canImmersive && videoKnown && autoIn && NowPlaying.immersiveAutoFor != t.id) NowPlaying.immersive = true
    }
    // a song that turns out to have no Canvas leaves immersive view (iv eases out); going in again is the tap's or the
    // auto option's call for the next song
    if (preview == null) LaunchedEffect(videoKnown && !hasVideo, t.id) { if (videoKnown && !hasVideo) NowPlaying.immersive = false }
    // the card fades away and the style's own overlay (Immersive.kt) takes over, with the lines under the title's count of lyrics
    val immStyle = Settings.npImmersiveStyle
    val immLines = Settings.inlineLyrics.takeIf { it == 1 || it == 3 } ?: 0
    val immVersions = if (immLines > 0 && visible) inlineLyricsFor(t) else null
    // fixed insets: hiding the status bar must not move anything
    val status = WindowInsets.statusBarsIgnoringVisibility
    val nav = WindowInsets.navigationBars
    val haze = remember { HazeState() }
    // a drag moves the sheet exactly with the finger: progress runs over the sheet's full height (it slides by that much)
    val dragPx = androidx.compose.ui.platform.LocalView.current.height.toFloat().coerceAtLeast(1f)
    val progress: androidx.compose.runtime.State<Float> = if (preview != null) remember { androidx.compose.runtime.mutableFloatStateOf(1f) } else NowPlaying.progress.asState()
    val mixK: () -> Float = { if (room) progress.value else bgAlpha(progress.value) }
    // a page (Lyrics, Queue, Audio) coming up, upright: the mini player's close mirrored to the top. [pe] is Now Playing's
    // effective open progress, its parts going (and the shared ones gliding to the page's lid) as toward the mini player
    val pageK: () -> Float = { if (room) NowPlaying.page.value else 0f }
    val pe: () -> Float = { Parallax.shared(progress.value, pageK()) }
    // upright the big cover never meets the lid's small one (11): it fades in place with Now Playing's own parts, opening
    // from the mini player and closing to a page alike
    val coverHand: () -> Float = { if (room && f.value == 0f) ctlAlpha(pe(), room) else 1f }
    val edge = coverStyle == "edge"
    val artRatio = if (visible) coverRatio(t.art) else 1f
    // the control layout (Customize › Controls)
    val layoutKey = controlLayout
    val deck = layoutKey != "default"
    // Customize › Card: Vibrant frost (Pigment below Android 12), or "none": no card at rest, the app's frost behind a panel
    val material = cardMaterial()
    val cardOn = material != "none"
    val inset = CARD_INSET
    val sheetRadius = sheetRadiusPx(inset)
    // Vibrant frost: Customize › Card › Blur (0..80 dp); Pigment: none; no card: the app's surfaces' blur behind a panel
    val blur = when (material) { "frost" -> Settings.npFrostBlur.coerceIn(0, 80); "pigment" -> 0; else -> 40 }
    // what the controls read on (backdrop, veil, card)
    val behind = behindControls(t.art)
    val tint = com.wetune.ui.frostTint(c.frost, c.dark, com.wetune.ui.surfaceTint()) // no card: the navbar's own frost, behind a panel
    // a material's tint, top and bottom, crossfading (in Oklab) on a song change
    val mTone = cardTone(t.art, material)
    val mTop by androidx.compose.animation.animateColorAsState(mTone?.top ?: Color.Transparent, tween(Motion.GLOW), label = "cardTop")
    val mBottom by androidx.compose.animation.animateColorAsState(mTone?.bottom ?: Color.Transparent, tween(Motion.GLOW), label = "cardBottom")
    // Vibrant frost's blur: saturate 1.8 chained after the blur (one effect, same cost as the plain blur), at a quarter of
    // the size, as the card's blur is drawn
    val vibrant = remember(material, density, blur) {
        if (android.os.Build.VERSION.SDK_INT < 31 || material != "frost" || blur == 0) null
        else with(density) { vibrantBlur(blur.dp.toPx() / 4f, VIBRANCY) }
    }
    // the cover as drawn before its Full width fade, for Vibrant frost's blur (it frosts the artwork, not a dark ramp)
    val coverRaw = androidx.compose.ui.graphics.rememberGraphicsLayer()
    // sideways swipe on the cover: next / previous song
    val coverSwipe = remember { androidx.compose.animation.core.Animatable(0f) }
    val swipeReach = with(density) { 90.dp.toPx() }
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    // the backdrop + cover as drawn this frame, and its blurred copy for the controls card (a live blur, see the card)
    val under = androidx.compose.ui.graphics.rememberGraphicsLayer()
    val blurred = androidx.compose.ui.graphics.rememberGraphicsLayer()
    // the controls stay readable on any backdrop and tint: dark text on a light surface, light text on a dark one
    val cardColors = remember(c, behind) { readableOn(c, behind) }
    val tone = coverTones(coverColors(t.art))?.first
    val cardAccent = remember(tone, behind) { tone?.let { readableAccent(it, behind) } ?: Color.Unspecified }
    // inline lyrics (Settings.inlineLyrics lines) reserve their height only once the song turns out to have synced lyrics
    // (none on a short phone held sideways: the card wouldn't fit top to bottom)
    val inlineLines = (Settings.inlineLyrics.takeIf { it == 1 || it == 3 } ?: 0).let { if (land && androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 420) 0 else it }
    val inlineVersions = if (inlineLines > 0 && visible) inlineLyricsFor(t) else null
    val hasInline = inlineLines > 0 && inlineVersions?.firstOrNull()?.synced == true
    val loadingInline = inlineLines > 0 && inlineVersions == null
    // the space opens while lyrics load ("Loading lyrics…", so a new song never shrinks then grows it) and stays for timed
    // lyrics; it eases in and out over ~half a second with the standard curve
    val inlineH = animateFloatAsState(if (loadingInline || hasInline) inlineLines * INLINE_ROW else 0f, tween(520, easing = Motion.Standard), label = "inline") // dp
    // how far the lyrics are in (0..1), apart from their height: switching 1 ↔ 3 lines grows the height without the gaps jumping
    val inlineShown = animateFloatAsState(if (loadingInline || hasInline) 1f else 0f, tween(520, easing = Motion.Standard), label = "inlineShown")

    // the mini player's gestures, on the card and on the title (the parts it shows at rest): drag up opens under the
    // finger, a tap opens, a sideways swipe skips. Carousel: the previous and next songs sit just off each edge and slide
    // in 1:1 with the finger (the capsule's tint drifting to the next cover's hue); past a third of the width or on a
    // flick it lands (critically damped), otherwise it springs back. Each checks the state when it fires: the modifiers
    // stay the same while the surface morphs, so a drag never restarts.
    val swipe = remember { androidx.compose.animation.core.Animatable(0f) }
    // the carousel's neighbours and their cover hues (the capsule's tint drifts toward the incoming one)
    val prevT = Playback.queue.getOrNull(Playback.index - 1); val nextT = Playback.queue.getOrNull(Playback.index + 1)
    val prevHue = coverTones(coverColors(prevT?.art))?.first; val nextHue = coverTones(coverColors(nextT?.art))?.first
    val miniGestures = Modifier.sheetDrag(dragPx)
        .pointerInput(Unit) {
            val tracker = androidx.compose.ui.input.pointer.util.VelocityTracker()
            fun neighbour(dir: Float) = Playback.queue.getOrNull(Playback.index + if (dir < 0) 1 else -1)
            detectHorizontalDragGestures(
                onDragStart = { tracker.resetTracking() },
                onDragEnd = {
                    val dx = swipe.value; val v = tracker.calculateVelocity().x; val span = geo.slotW.coerceAtLeast(1f)
                    val dir = if (dx < 0) -1f else 1f
                    val flick = kotlin.math.abs(v) > 500.dp.toPx() && kotlin.math.sign(v) == dir && kotlin.math.abs(dx) > 16.dp.toPx()
                    scope.launch {
                        if (dx != 0f && neighbour(dir) != null && (kotlin.math.abs(dx) > span / 3f || flick)) {
                            val from = Playback.current?.id
                            swipe.animateTo(dir * span, androidx.compose.animation.core.spring(1f, 420f), initialVelocity = v)
                            if (dir < 0) Playback.next() else Playback.prev()
                            // hold the neighbour in place until it IS the song, so the old one never flashes back
                            kotlinx.coroutines.withTimeoutOrNull(800) { androidx.compose.runtime.snapshotFlow { Playback.current?.id }.first { it != from } }
                            swipe.snapTo(0f)
                        } else swipe.animateTo(0f, androidx.compose.animation.core.spring(0.62f, 600f), initialVelocity = v)
                    }
                },
                onDragCancel = { scope.launch { swipe.animateTo(0f, androidx.compose.animation.core.spring(0.62f, 600f)) } },
            ) { ch, dx ->
                if (progress.value > 0f) return@detectHorizontalDragGestures // only the mini player skips this way
                ch.consume()
                val before = swipe.value
                // no song that way: it gives a little, never lands
                val to = before + if (neighbour(before + dx) == null) dx * 0.35f else dx
                tracker.addPosition(ch.uptimeMillis, androidx.compose.ui.geometry.Offset(to, 0f))
                scope.launch { swipe.snapTo(to) }
                val third = geo.slotW / 3f
                if (kotlin.math.abs(before) < third && kotlin.math.abs(to) >= third) haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
            }
        }
        .pointerInput(Unit) { detectTapGestures { if (progress.value == 0f) NowPlaying.open() } }

    fun openArtist() {
        if (t.source != "yt") return
        scope.launch {
            val card = withContext(Dispatchers.IO) { runCatching { YouTube.links(t.ref) }.getOrDefault(emptyList()) }.firstOrNull() ?: return@launch
            NowPlaying.close(); Nav.open(Route.Collection(card))
        }
    }

    CompositionLocalProvider(LocalHaze provides haze, LocalColors provides cardColors, LocalBehind provides behind, com.wetune.ui.LocalAccent provides cardAccent) {
        Layout(
            content = {
                // 0: backdrop + cover, the frosted sheet's backdrop. Tapping the cover closes an open Lyrics / Audio sheet.
                // Only while Now Playing shows (the mini player alone has none).
                if (!backOn) Box(Modifier) else Box(
                    // recorded each frame into [under] (then drawn as usual), for the card's live blur above it. Never
                    // faded: opaque, clipped to the sheet growing from the mini player (a half-faded backdrop let the app
                    // show through it); the clip is outside the recording, so the card's blur is unaffected
                    Modifier.fillMaxSize().sheetClip(geo).background(c.bg).drawWithContent {
                        under.record { this@drawWithContent.drawContent() }; drawLayer(under)
                    }
                        // the app's blur source too, so sheets opened over Now Playing blur it (the card's own frost
                        // leaves this layer out)
                        .hazeSource(haze).then(if (preview == null) Modifier.hazeSource(appHaze, zIndex = 1f) else Modifier).sheetDrag(dragPx)
                        // swipe sideways: left = next song, right = previous; the cover follows the finger, the next slides in
                        .pointerInput(Unit) {
                            detectHorizontalDragGestures(
                                onDragEnd = {
                                    val dx = coverSwipe.value
                                    scope.launch {
                                        if (kotlin.math.abs(dx) >= swipeReach) {
                                            val dir = if (dx < 0) -1f else 1f
                                            coverSwipe.animateTo(dir * swipeReach * 2.5f, tween(170, easing = Motion.Standard)) // the old cover leaves
                                            if (dir < 0) Playback.next() else Playback.prev()
                                            coverSwipe.snapTo(-dir * swipeReach * 1.6f) // the new one comes from the other side
                                            coverSwipe.animateTo(0f, tween(Motion.PUSH, easing = Motion.Decelerate))
                                        } else coverSwipe.animateTo(0f, tween(Motion.SMALL, easing = Motion.Standard))
                                    }
                                },
                                onDragCancel = { scope.launch { coverSwipe.animateTo(0f) } },
                            ) { ch, dx ->
                                if (progress.value < 1f) return@detectHorizontalDragGestures // the cover is Now Playing's, not the lid's
                                ch.consume()
                                val before = coverSwipe.value
                                scope.launch { coverSwipe.snapTo(before + dx) }
                                if (kotlin.math.abs(before) < swipeReach && kotlin.math.abs(before + dx) >= swipeReach) haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                            }
                        }
                        .pointerInput(Unit) {
                        detectTapGestures {
                            val pn = NowPlaying.panel
                            if (progress.value == 0f) NowPlaying.open() // the lid, below its content
                            else if (pn == NowPlaying.Panel.Audio) NowPlaying.panel = NowPlaying.Panel.None
                            // Immersive Canvas: the cover goes in and out (read fresh: this gesture outlives compositions)
                            else if (pn == NowPlaying.Panel.None && Settings.npVideoCover && NowPlaying.videoOn &&
                                NowPlaying.videoFor == Playback.current?.id) {
                                // tapping out keeps the auto option out for this song (the next song with a Canvas goes in again)
                                if (NowPlaying.immersive) NowPlaying.immersiveAutoFor = Playback.current?.id
                                NowPlaying.immersive = !NowPlaying.immersive
                            }
                        }
                    },
                ) {
                    // slid down (not resized: no re-layout) below a full-width cover, only while an artwork is drawn; back in place
                    // as a full-screen panel hides the cover. Wherever the cover leaves the gap above open (a sideways swipe, a
                    // panel, a cover placed lower), the background's own top row stretches up over it
                    Box(Modifier.drawWithContent {
                        // back in place as a page comes up (the page's own backdrop under it is unslid)
                        val top = geo.backTop * (1f - f.value) * artIn.value * (1f - pageK())
                        translate(top = top) { this@drawWithContent.drawContent() }
                        // upright always: the lid is the room's top edge, and with the cover not drawn there (at rest, or
                        // fading) a bare strip showed the page's neutral colour instead of the cover's backdrop
                        if (top > 0f && (room || coverSwipe.value != 0f || f.value > 0f || artIn.value < 1f || geo.base.top > 0f || pageK() > 0f)) clipRect(bottom = top) {
                            scale(1f, top + 1f, pivot = androidx.compose.ui.geometry.Offset.Zero) { this@drawWithContent.drawContent() }
                        }
                    }) { Backdrop(t, live = visible && !pageUp) }
                    // its own layer under the controls: sized and placed only by the cover settings, free to slide under the
                    // card. Reports the screen's size so a cover wider than the screen (>100 %) is never re-centred.
                    if (visible) Box(Modifier.layout { m, cs ->
                        val r = geo.base
                        val pl = m.measure(Constraints.fixed(r.width.roundToInt().coerceAtLeast(1), r.height.roundToInt().coerceAtLeast(1)))
                        layout(cs.maxWidth, cs.maxHeight) { pl.place(0, 0) }
                    }.graphicsLayer {
                        val r = geo.base
                        // in full screen the lifted copy (11) shows instead; a sideways swipe fades it as it slides
                        // stays put while a panel opens, the card growing over it, and fades away under it (a full-screen
                        // card over a cover read as a light band); while Now Playing opens or closes, only its part under
                        // the card stays here (clipped below), the flying copy is the rest
                        // upright it fades in place with Now Playing's own parts (the lid's cover, 11, never glides here)
                        alpha = (1f - fc()) * (1f - kotlin.math.abs(coverSwipe.value) / (swipeReach * 2.5f)).coerceIn(0f, 1f) * coverHand()
                        transformOrigin = TransformOrigin(0f, 0f)
                        translationX = r.left + coverSwipe.value; translationY = r.top
                        scaleX = geo.zoom; scaleY = geo.zoom
                        // plain covers are clipped here; Record draws its own parts
                        val styled = coverStyle
                        if (coverClips(styled)) { shape = geo.baseRadius.shapeFor(styled); clip = true } else clip = false
                    }.then(if (edge) Modifier.edgeFade { (1f - fc()) * (1f - iv.value) } else Modifier)
                        // inside the fade: the cover unfaded, kept for Vibrant frost's blur
                        .then(if (edge && material == "frost") Modifier.drawWithContent { coverRaw.record { this@drawWithContent.drawContent() }; drawLayer(coverRaw) } else Modifier)) {
                        StyledCover(t, coverStyle, geo.baseRadius) {
                            // the usual artwork, with the full-size one laid over it once it arrives (no blank moment)
                            Box(Modifier.fillMaxSize()) {
                                // the last artwork drawn stays until a new song's has decoded (it's the request's placeholder,
                                // straight from the memory cache): a song changed by the buttons or by ending never shows an
                                // empty slot. One image node: a second one, added at the change, itself loaded empty first
                                val ctx = androidx.compose.ui.platform.LocalContext.current
                                val req = remember(t.art) { coil3.request.ImageRequest.Builder(ctx).data(t.art).placeholderMemoryCacheKey(geo.artKey).build() }
                                AsyncImage(
                                    req, "Album artwork: ${t.title}", Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
                                    onSuccess = { geo.art = t.art; geo.artKey = it.result.memoryCacheKey }, onError = { geo.art = null; geo.artKey = null },
                                )
                                AsyncImage(hiResArt(t.art), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                // not in the preview: the one held video player (and its switch state) is the real one's
                                if (Settings.npVideoCover && preview == null) VideoCover(t, active = (!full || land) && !pageUp) // over the artwork; paused under a panel (sideways it stays in view)
                            }
                        }
                    }
                }
                // 1: the top strip: drag here to close; the grabber and "Playing from" (hidden in immersive view)
                // it sits on the artwork: white type and grabber with a faint shadow, and only where the cover's top is too
                // bright for them, a soft fade in the cover's own hue (never a black bar) from the sheet's own top edge
                // down past it (so no edge to see while the sheet grows), easing in with the open progress
                val topCs = coverColors(t.art)
                val topShade = remember(topCs) { headerShade(topCs) }
                val shadeA by androidx.compose.animation.core.animateFloatAsState(topShade.second, tween(Motion.GLOW), label = "topShade")
                val shadeC by androidx.compose.animation.animateColorAsState(topShade.first, tween(Motion.GLOW), label = "topShadeC")
                if (!backOn) Box(Modifier) else Box(
                    Modifier.fillMaxWidth().height(if (land) Rows.one else FROM_TOP + Space.xl).graphicsLayer { alpha = 1f - fc() }.sheetDrag(dragPx)
                        // its shade reaches up to the screen's edge: kept inside the sheet, never over the app
                        .sheetClip(geo) { status.getTop(density).toFloat() }
                        .drawBehind {
                            val a = shadeA * span(pe(), 0.85f, 1f)
                            if (a <= 0.01f) return@drawBehind
                            val from = geo.sheet.top - status.getTop(density) // the sheet's top edge, in the strip's terms
                            val to = size.height + 36.dp.toPx()
                            drawRect(
                                Brush.verticalGradient(0f to shadeC.copy(alpha = a), 0.55f to shadeC.copy(alpha = a * 0.43f), 1f to Color.Transparent, startY = from, endY = to),
                                topLeft = androidx.compose.ui.geometry.Offset(0f, from), size = androidx.compose.ui.geometry.Size(size.width, (to - from).coerceAtLeast(0f)),
                            )
                        },
                ) { // immersive: its placement fades it
                    val lift = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.45f), blurRadius = 8f)
                    // the grabber is Now Playing's own: never on the lid (it fades in with the open, as "Playing from")
                    Box(Modifier.align(Alignment.TopCenter).padding(top = Space.xs).size(36.dp, 5.dp).graphicsLayer { alpha = if (room) ctlAlpha(pe(), room) else 1f }.background(Color.White.copy(alpha = 0.7f), CircleShape))
                    val from = Playback.from
                    // one line: the overline, then the source's name (ellipsised), centred; upright under Standby · Cover · Canvas
                    if (Settings.npPlayingFrom && from != null) Txt(
                        "PLAYING FROM · ${from.second}", Type.caption.copy(letterSpacing = 0.06.em, shadow = lift),
                        Modifier.align(Alignment.TopCenter).padding(top = if (land) Space.l else FROM_TOP).padding(horizontal = Space.xxxl + Space.xl)
                            .graphicsLayer { alpha = if (room) ctlAlpha(pe(), room) else 1f }, // Now Playing's own, as the grabber
                        color = Color.White.copy(alpha = 0.85f),
                    )
                }
                // 2: the card: frosted over the backdrop and cover, corners concentric with the screen's; in full screen it
                // spreads edge to edge, square. Turned off, it shows only behind an open panel.
                // At rest this card IS the mini player's pill; it grows into Now Playing's sheet.
                // immersive: it fades out for the style's own overlay. Toward the mini player it is solid (it is the mini
                // player). It outlasts the controls on it (they're gone by 0.45), so no text is left on nothing.
                val cardAlpha = {
                    val pv = progress.value; val k = 1f - pv
                    val rest = (if (cardOn) 1f else f.value) * (1f - span(iv.value * pv, 0.25f, 0.85f))
                    if (room) rest * Parallax.fadeIn(1f - pageK()) else lerp(rest, 1f, (k / 0.3f).coerceAtMost(1f)) // upright it rides the room, never the mini player; a page coming up fades it
                }
                val cardRadius: androidx.compose.ui.unit.Density.() -> Float = {
                    lerp(lerp(sheetRadius, 0f, fc()), com.wetune.ui.Radius.container.toPx(), if (room) 0f else 1f - progress.value)
                }
                Box(
                    // flat frost, as the dock: no shadow at any size
                    Modifier.graphicsLayer {
                        alpha = cardAlpha()
                        val cr = cardRadius(); shape = androidx.compose.foundation.shape.GenericShape { s, _ -> addSquircle(Rect(0f, 0f, s.width, s.height), cr) }; clip = true
                    }.then(miniGestures).then(
                        if (preview == null && !room && !NowPlaying.isOpen) Modifier.semantics { contentDescription = "Open Now Playing"; onClick("Open Now Playing") { NowPlaying.open(); true } } else Modifier,
                    ),
                ) {
                    // the app's frost (the mini player's): what's under the card while Now Playing's backdrop is faded;
                    // dropped once the backdrop fully covers it
                    val appFrost by remember(room) { derivedStateOf { !room && bgAlpha(progress.value) < 1f } }
                    if (appFrost) Box(Modifier.matchParentSize().hazeEffect(appHaze, com.wetune.ui.frostStyle()) { canDrawArea = { it.zIndex < 1f } })
                    // the carousel swipe: the capsule's tint drifts toward the incoming song's cover hue
                    Box(Modifier.matchParentSize().drawBehind {
                        val s = swipe.value
                        val hue = (if (s < 0f) nextHue else if (s > 0f) prevHue else null) ?: return@drawBehind
                        drawRect(hue.copy(alpha = 0.28f * (kotlin.math.abs(s) / geo.slotW.coerceAtLeast(1f)).coerceIn(0f, 1f)))
                    })
                    // Now Playing's own card look over it, as solid as the backdrop under it: one surface, never two
                    if (visible) Box(Modifier.matchParentSize().graphicsLayer { alpha = if (room) 1f else bgAlpha(progress.value) }) {
                    // the blur: what's really under the card, live. The backdrop + cover layer (0) is recorded each frame
                    // (see [under]); here that same recording is drawn blurred and shifted to line up with the screen, so
                    // the card follows anything moving beneath it (an animated cover, Colour flow, the cover sliding).
                    // Android 12+; older phones get the tint alone.
                    // Blurred at a quarter of the size and scaled back up: a moving cover changes [under] every video
                    // frame, and a full-size blur each frame was most of the render thread's time (Now Playing lagged)
                    if (blur > 0 && android.os.Build.VERSION.SDK_INT >= 31) Box(Modifier.matchParentSize().drawBehind {
                        val k = 4f
                        blurred.renderEffect = vibrant ?: androidx.compose.ui.graphics.BlurEffect(blur.dp.toPx() / k, blur.dp.toPx() / k, androidx.compose.ui.graphics.TileMode.Clamp)
                        blurred.record(androidx.compose.ui.unit.IntSize((geo.screen.width / k).roundToInt().coerceAtLeast(1), (geo.screen.height / k).roundToInt().coerceAtLeast(1))) {
                            scale(1f / k, 1f / k, pivot = androidx.compose.ui.geometry.Offset.Zero) {
                                drawLayer(under)
                                // Vibrant frost: the cover over it as it is before its fade (the blur frosts the artwork)
                                if (edge && material == "frost") {
                                    val a = (1f - fc()) * (1f - kotlin.math.abs(coverSwipe.value) / (swipeReach * 2.5f)).coerceIn(0f, 1f)
                                    val r = geo.base
                                    if (a > 0f) translate(r.left + coverSwipe.value, r.top) { scale(geo.zoom, geo.zoom, pivot = androidx.compose.ui.geometry.Offset.Zero) {
                                        drawContext.canvas.saveLayer(androidx.compose.ui.geometry.Rect(0f, 0f, r.width, r.height), androidx.compose.ui.graphics.Paint().apply { alpha = a })
                                        drawLayer(coverRaw)
                                        drawContext.canvas.restore()
                                    } }
                                }
                            }
                        }
                        translate(-geo.card.x.toFloat(), -geo.card.y.toFloat()) {
                            scale(k, k, pivot = androidx.compose.ui.geometry.Offset.Zero) { drawLayer(blurred) }
                        }
                    })
                    val noise = remember { androidx.compose.ui.graphics.ShaderBrush(androidx.compose.ui.graphics.ImageShader(com.wetune.ui.grain, androidx.compose.ui.graphics.TileMode.Repeated, androidx.compose.ui.graphics.TileMode.Repeated)) }
                    // a material: its tint top to bottom (no tone brush, no rim), grain in Overlay (Frost 6 %, Pigment 7 %)
                    if (mTone != null) Box(Modifier.matchParentSize().drawBehind {
                        drawRect(Brush.verticalGradient(listOf(mTop, mBottom)))
                        drawRect(noise, alpha = materialGrain(material), blendMode = androidx.compose.ui.graphics.BlendMode.Overlay)
                    })
                    else { val ga = com.wetune.ui.grainAlpha(); Box(Modifier.matchParentSize().drawBehind { drawRect(tint); drawRect(noise, alpha = ga) }) } // no card: the navbar's frost and grain, behind a panel
                    }
                }
                // 3: the header's like / more (the header's title and thumbnail are the shared nodes 14 and 11)
                // immersive: gone early, before the title's flight takes them along
                if (!visible) Box(Modifier) else Row(Modifier.sheetDrag(dragPx).graphicsLayer { alpha = ctlAlpha(pe(), room) * (1f - span(iv.value, 0f, 0.3f)) }, verticalAlignment = Alignment.CenterVertically) {
                    if (layoutKey != "capsule") LikeButton(t) // Progress capsule has its own beside the capsule
                    RoundBtn(Icons.More, "More for ${t.title}") { TrackMenu.show(t) }
                }
                // 4: the open panel
                // alpha multiplied into each draw: a plain alpha layer copied the whole panel offscreen every frame of the fade
                Box(Modifier.graphicsLayer { alpha = f.value * ctlAlpha(pe(), room); compositingStrategy = CompositingStrategy.ModulateAlpha }.padding(horizontal = Space.l)) {
                    // sideways (and Customize's preview) only: upright, Lyrics / Queue / Audio are pages (PageRoom.kt)
                    if (visible && (land || preview != null)) AnimatedContent(
                        targetState = panel,
                        // the old pane is gone before the new one starts (Lyrics ↔ Queue overlapped in the same spot)
                        transitionSpec = { fadeIn(tween(Motion.FOLD, Motion.SMALL, Motion.Standard)) togetherWith fadeOut(tween(Motion.SMALL, easing = Motion.Standard)) },
                        label = "panel",
                    ) { pnl ->
                        when (pnl) {
                            NowPlaying.Panel.Lyrics -> LyricsPanel(t)
                            NowPlaying.Panel.Audio -> AudioPanel(t)
                            NowPlaying.Panel.Queue -> QueuePanel()
                            NowPlaying.Panel.None -> Box(Modifier.fillMaxSize())
                        }
                    }
                }
                // 5: seek (a control layout other than the classic one: its seek part, Decks.kt; Capsule / Pale: the row with play)
                if (!visible) Box(Modifier) else if (deck) DeckSeek(layoutKey) { b.value } else SeekBar(badge = panel == NowPlaying.Panel.None)
                // 6: transport (shuffle / repeat fade out in full screen); its play / pause is the shared node 15 (a deck's own)
                if (!visible) Box(Modifier) else if (deck) DeckTransport(layoutKey) { b.value } else Transport(play = false)
                // 7: the action row (Audio; empty slots under Lyrics and Queue) or a deck's extras, folding away in full screen
                Box(Modifier.graphicsLayer { alpha = (1f - b.value * 2f).coerceIn(0f, 1f) }) { if (visible) { if (deck) DeckExtras(layoutKey) else ActionRow() } }
                // 8, 9: Lyrics and Queue, flying between the action row and the sides of the transport (a deck: joining
                // its compact row at the sides, its own Lyrics / Queue tiles having faded with the extras)
                Box { if (visible) PanelButton(lyrics = true) }
                Box { if (visible) PanelButton(lyrics = false) }
                // 10: inline lyrics in the normal sheet; tapping them opens full-screen lyrics
                // back only once the panel's own content has gone (they share this spot: both at once overlapped)
                Box(Modifier.graphicsLayer { alpha = (1f - f.value / 0.3f).coerceIn(0f, 1f) * inlineShown.value }) {
                    if (inlineVersions != null && hasInline) InlineLyrics(t, inlineVersions, inlineLines, center = layoutKey == "capsule")
                    else if (loadingInline && visible) InlineLoading(center = layoutKey == "capsule")
                }
                // 11: THE cover thumbnail, one node: the mini player's round cover at rest, a dot at the header title's
                // left growing into the 52dp cover in full screen. Placed, scaled and clipped
                // by the layout. (The big cover in 0 is Now Playing's own, behind the card.)
                Box(Modifier.background(appColors.surface)) {
                    AsyncImage(t.art, "Album artwork: ${t.title}", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    AsyncImage(hiResArt(t.art), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
                // 12: Standby / Cover / Canvas, upright just below the grabber (sideways above the controls card): springs in and fades out as the song gains or
                // loses a moving cover
                val switchOn by remember { derivedStateOf { switchShow.value > 0f } }
                // its track in the card's own material: its top tone and blur (no card: the app's frost)
                val switchTint = if (mTone != null) mTop else tint
                val switchBlur = blur
                Box { if (switchOn && visible) CoverVideoSwitch(hasVideo, NowPlaying.videoKinds?.takeIf { it.first == t.id }?.second, switchTint, switchBlur) }
                // 13: immersive view's overlay, full screen (composed only while it shows)
                val barOn by remember { derivedStateOf { iv.value > 0f } }
                Box { if (barOn && visible) ImmersiveOverlay(t, immStyle, immLines, immVersions) { iv.value } } // the close morph fades its placement (pv)
                // 14: THE title + artist, one node: the mini player's, the header's. Its colours follow
                // what's under it (the app's frost → the card), in the draw phase.
                MorphTitle(
                    t, miniColors, cardColors, mix = mixK, small = { geo.small },
                    onOpenH = { geo.titleH = it }, shift = { swipe.value },
                    // Progress capsule: centred open, gliding to the mini player's left edge as it closes (and to the
                    // thumbnail's side in full screen)
                    center = { if (layoutKey == "capsule") progress.value * (1f - f.value) else 0f },
                    glow = { pe() },
                    byline = t.artist,
                    onArtist = if (t.source == "yt" && preview == null && NowPlaying.isOpen) ::openArtist else null,
                    modifier = miniGestures,
                )
                // 15: THE play / pause, one node: on the mini player's cover (ringed with progress), the transport's
                // middle button
                PlayMorph(t, miniColors, small = { geo.small }, mix = mixK, ring = !room) // upright the lid's line shows progress
                // 16: upright the navbar button at the lid's far right (the folded rail ends as it: Dock.kt), the slot a page's
                // lid wears as its config button (LidButton); sideways the 36dp open chip
                if (room) NavButton(miniColors)
                else Box(Modifier.press("Open Now Playing") { NowPlaying.open() }, contentAlignment = Alignment.Center) {
                    Box(Modifier.size(36.dp).background(miniColors.chip, com.wetune.ui.Radius.Small), contentAlignment = Alignment.Center) { com.wetune.ui.Icon(Icons.OpenUp, miniColors.on, 16.dp) }
                }
                // 17, 18: the carousel's previous and next songs, just off the mini player's edges (placed only while it swipes)
                MiniNeighbour(prevT, miniColors)
                MiniNeighbour(nextT, miniColors)
                // 19: sideways, the open panel's own card in the right-hand column (Landscape.kt)
                if (land && visible) WidePanelCard(
                    blurred, blur > 0 && android.os.Build.VERSION.SDK_INT >= 31, mTone, { mTop }, { mBottom },
                    materialGrain(material), tint, c.dark, sheetRadius,
                ) else Box(Modifier)
                // 20: upright, the lid's own touch area over its full width (the mini player's gestures: drag up, tap,
                // swipe to skip), tinted toward the incoming song's hue while it swipes
                if (room) Box(miniGestures.then(
                    if (!NowPlaying.isOpen) Modifier.semantics { contentDescription = "Open Now Playing"; onClick("Open Now Playing") { NowPlaying.open(); true } } else Modifier,
                ).drawBehind {
                    val s = swipe.value
                    val hue = (if (s < 0f) nextHue else if (s > 0f) prevHue else null) ?: return@drawBehind
                    drawRect(hue.copy(alpha = 0.28f * (kotlin.math.abs(s) / geo.slotW.coerceAtLeast(1f)).coerceIn(0f, 1f)))
                }) else Box(Modifier)
                // 21: upright, the lid's progress line along its bottom edge (a page's lid draws its own: LidRow)
                if (room) LidProgress({ androidx.compose.ui.graphics.lerp(miniColors.on, cardColors.on, mixK()) }) else Box(Modifier)
            },
        ) { ms, cs ->
            val w = cs.maxWidth; val h = cs.maxHeight
            val side = inset.roundToPx(); val inner = Space.l.roundToPx()
            // sideways (Landscape.kt): the card sits in the right-hand column and glides under the cover in the left pane as
            // a panel opens (wp); [ox] / [colW] stand in for the screen's edges in all the card lays out. No thumbnail in
            // its header there (thumbF): the cover stays in view
            val wd = if (land) wideSplit(w, h, status.getTop(this), nav.getBottom(this), sides.getLeft(this, layoutDirection), sides.getRight(this, layoutDirection)) else null
            val wp = f.value
            val ox = if (wd == null) 0 else lerp(wd.colL.toFloat(), wd.paneL.toFloat(), wp).roundToInt() - side
            val colW = if (wd == null) w else lerp(wd.colW.toFloat(), wd.paneW.toFloat(), wp).roundToInt() + side * 2
            val thumbF = if (wd == null) f.value else 0f
            val gk = wd?.gk ?: 1f
            val sheetW = colW - side * 2; val rowW = sheetW - inner * 2
            // eased with the card (a switch here jumped the card's top edge and the cover on the first frame of a panel)
            val padTop0 = Space.xl.roundToPx(); val padTop1 = Space.l.roundToPx()
            val padTop = lerp(padTop0.toFloat(), padTop1.toFloat(), f.value).roundToInt(); val padBottom = Space.m.roundToPx() // the Lyrics · Audio · Queue row sits low in the card, under a wider gap
            // the card sits [side] above the navigation bar, as far in as from the sides; everything inside follows it
            val top = status.getTop(this); val bottomGap = side + nav.getBottom(this)
            val fv = f.value; val bv = b.value
            val like = ms[3].measure(Constraints(maxWidth = sheetW))
            // where the surface is between its states: k = 0 open … 1 the mini player (in the dock's slot, folded or not)
            // [pv]: open progress less a page coming up ([Parallax.shared]); [kb]: toward the bottom lid only
            val pg = pageK()
            val pv = Parallax.shared(progress.value, pg); val k = 1f - pv; val kb = 1f - progress.value
            val ivv = iv.value
            // the preview has no mini player (k = 0): any slot will do, and the Dock isn't read. Upright the lid, in the
            // room's own coordinates: the room moves by its layer (NowPlayingLayer), and as that move is linear in k the
            // same lerps glide every shared part between Now Playing and the lid on screen
            val slot = if (preview != null) Rect(0f, h - 60.dp.toPx(), w.toFloat(), h.toFloat())
                // a page coming up: the page's lid at the top, under the status bar (PageFront's LidRow)
                else if (room) com.wetune.ui.Dock.lidSlot(w, this).let { if (pg > 0f) it.translate(0f, top.toFloat()) else it }
                else com.wetune.ui.Dock.miniSlot(w, h, com.wetune.ui.Dock.fold.value, nav.getBottom(this), this)
            val small = k // the title's small look: the mini player's
            // upright nothing grows from a slot: the room is whole, unclipped (and nothing here changes per frame, so
            // the backdrop and the card's blur aren't redrawn while it moves)
            val ck = if (room) 0f else k
            geo.slotH = slot.height; geo.slotW = slot.width; geo.k = ck; geo.small = small
            geo.sheet = Rect(lerp(0f, slot.left, ck), lerp(0f, slot.top, ck), lerp(w.toFloat(), slot.right, ck), lerp(h.toFloat(), slot.bottom, ck)); geo.sheetR = com.wetune.ui.Radius.container.toPx() * ck
            // the shared title, measured first: its open height sets the header's. Its width: the header's room (beside
            // the thumbnail and like / more) → the mini player's
            // Progress capsule (centred title): as far in on the left as more is on the right, so the centre is the card's
            // and the title never runs under the button
            val mirror = if (layoutKey == "capsule") like.width * (1f - fv) else 0f
            val titleW = lerp(sheetW - 2 * inner - 64.dp.toPx() * thumbF - like.width - mirror, slot.width - (LID_TITLE + LID_END).toPx(), k).roundToInt().coerceAtLeast(1)
            val title = ms[14].measure(Constraints(minWidth = titleW, maxWidth = titleW))
            val headerH = maxOf(geo.titleH, like.height)
            val row = Constraints(maxWidth = rowW, minWidth = rowW)
            val seek = ms[5].measure(row); val transport = ms[6].measure(row); val action = ms[7].measure(row)
            // Three groups that read as groups with no box around them: title · controls (lyric, seek, transport) · the
            // Lyrics · Audio · Queue row. Gaps are set by what's SEEN: 48dp between groups, tighter inside one. Each
            // number here is that seen gap minus the empty margin the pieces carry (touch targets, the bar's padding):
            // transport glyphs ~20dp above and below their ink, the action icons ~12dp, the bar 8.5dp, a lyric line ~7dp.
            // seek · 28 · transport (66, fixed) · 28 · action row (that last part folds away)
            // Four sections, 28dp apart as seen in Expressive (whose pill and pills fill their boxes): title · seek (lyric,
            // bar, times, badge) · controls · more (Lyrics · Audio · Queue). The same numbers in both styles, to the dp:
            // switching Clean ↔ Expressive moves nothing (Clean's icons float in their boxes, so it reads airier there)
            // a control deck: its own gaps (none above an empty transport: Capsule / Pale's play rides in the seek row)
            val spec = deckSpec(layoutKey)
            val gapT = ((if (!deck) Space.xl else if (transport.height > 0) spec.gapT else 0.dp) * gk).roundToPx()
            val gapA = ((if (deck) spec.gapA else Space.xl) * gk).roundToPx()
            // Lyrics / Queue open: the action row stays exactly where it is and prev · play · next come down into it (their
            // centre on its centre), so the cluster shrinks from the top: seek · 20 · [transport in the action row]
            // a control deck: its extras fade and its core row (transport, or Capsule / Pale's seek row) comes down to the
            // card's bottom, easing itself to [DeckSpec.compactH] with the same b (Decks.kt), so it ends as one compact bar
            val coreH = spec.compactH.roundToPx()
            val bottomH1 = if (!deck) seek.height + gapT + (action.height + transport.height) / 2 else if (transport.height > 0) seek.height + gapT + coreH else coreH
            // at rest, whatever the core's height this frame: the sheet and the cover (both sized from it) never move with it
            val coreNow = if (transport.height > 0) transport.height else seek.height
            val bottomH0 = seek.height + gapT + transport.height + gapA + action.height + (if (deck) spec.restH.roundToPx() - coreNow else 0)
            val bottomH = if (deck) (seek.height + gapT + transport.height + (gapA + action.height) * (1f - bv)).roundToInt()
                else lerp(bottomH0.toFloat(), bottomH1.toFloat(), bv).roundToInt()
            // header · 28 (seen) · seek with no lyrics (20 above the bar's own 8.5 margin). With lyrics: header · 32 · lyrics · 32 ·
            // controls, as SEEN (ink to ink), so the block sits centred between them with room to breathe. A lyric row
            // (INLINE_ROW 26 dp, 15 sp) carries ~10.5 dp above its caps and ~7 below its baseline; what each layout carries
            // above its first ink: [deckInk]. The lyrics' height animates in once the song turns out to have them; the gaps
            // follow [inlineShown], never jumping.
            val inlinePx = inlineH.value.dp.roundToPx()
            val shown = inlineShown.value.coerceIn(0f, 1f)
            val deckInk = when (layoutKey) { "tiles" -> 11.5f; "capsule", "pale" -> 0f; else -> 8.5f } // Tiles' 30 dp seek box; capsules fill theirs
            val gapH = (lerp(Space.l.toPx(), (Space.xxl - 10.5.dp).toPx(), shown) * gk).roundToInt()
            val inlinePart = inlinePx + ((Space.xxl - (7f + deckInk).dp).toPx() * shown).roundToInt()
            val natural = padTop + headerH + gapH + inlinePart + bottomH0 + padBottom
            val inline = ms[10].measure(Constraints.fixed(rowW, inlinePx.coerceAtLeast(0)))
            val hFull = h - bottomGap - top - Space.s.roundToPx()
            // sideways: never taller than its content (the panel has its own card); centred in the column, then down to
            // the pane's foot beside a panel, the inline lyrics folding away
            val sheetH = if (wd != null) padTop + headerH + gapH + (inlinePart * (1f - wp)).roundToInt() + bottomH + padBottom
                else lerp(natural.toFloat(), hFull.toFloat(), fv).roundToInt()
            // sideways the card and the switch above it ([SWITCH_ROOM]) are centred together in the column
            val sheetTop = if (wd != null) lerp(((wd.t + SWITCH_ROOM.roundToPx() + wd.b - sheetH) / 2f).coerceAtMost((wd.b - sheetH).toFloat()), (wd.b - sheetH).toFloat(), wp).roundToInt() else h - bottomGap - sheetH
            val seekY = sheetTop + sheetH - padBottom - bottomH
            val transportY = seekY + seek.height + gapT
            val actionY = sheetTop + sheetH - padBottom - action.height // fixed to the card's bottom in every state
            val midTop = sheetTop + padTop + headerH + Space.m.roundToPx()
            val midBottom = seekY - Space.m.roundToPx()
            // the panel is laid out once at its full-screen height and only uncovered as the card grows: sizing it to the
            // card each frame re-laid out its list (and resized its offscreen layers) on every frame of the transition
            val cluster = if (lastPanel[0] == NowPlaying.Panel.Audio) bottomH0 else bottomH1
            val midFull = (h - bottomGap - padBottom - cluster - Space.m.roundToPx()) -
                (top + Space.s.roundToPx() + padTop1 + headerH + Space.m.roundToPx())
            val midShown = (midBottom - midTop).coerceAtLeast(0)
            // sideways: the panel fills the right-hand column on its own card (19), 8 dp in from its top and bottom
            val panelPad = Space.s.roundToPx()
            val middle = ms[4].measure(if (wd != null) Constraints.fixed(wd.colW, (wd.b - wd.t - panelPad * 2).coerceAtLeast(0)) else Constraints.fixed(sheetW, midFull.coerceAtLeast(0)))
            val panelCard = if (wd != null) ms[19].measure(Constraints.fixed(wd.colW, wd.b - wd.t)) else null
            // sideways: the grabber and "Playing from" over the cover's pane
            val bar = ms[1].measure(Constraints(maxWidth = wd?.paneW ?: w))
            // immersive view: the card fades where it is (the overlay is the style's own)
            // the card: exactly the area its content uses (so the edge spacing moves the controls too); full screen: every edge
            val cardL0 = if (wd != null) (ox + side).toFloat() else lerp(side.toFloat(), 0f, fv); val cardT0 = if (wd != null) sheetTop.toFloat() else lerp(sheetTop.toFloat(), 0f, fv)
            val cardR0 = if (wd != null) (ox + colW - side).toFloat() else lerp((w - side).toFloat(), w.toFloat(), fv)
            val cardB0 = if (wd != null) (sheetTop + sheetH).toFloat() else lerp((h - bottomGap).toFloat(), h.toFloat(), fv)
            // open / close: the card IS the mini player's pill at k = 1; everything that rides it (title, thumbnail, play)
            // is interpolated with the same k, so it stays on the card the whole way
            val ive = ivv * pv // immersive's own controls give way to the morph
            val ctl = ctlAlpha(pv, room)
            // a drag moves the card's top exactly with the finger (never less than a quarter screen, e.g. from the capsule);
            // measured only while Now Playing's parts are composed (at rest they measure nothing)
            // upright: the lid's top, the room's whole travel
            if (room) NowPlaying.dragSpan = com.wetune.ui.Dock.lidTop(h.toFloat(), nav.getBottom(this), this)
            else if (visible && preview == null) NowPlaying.dragSpan = maxOf(slot.top - cardT0, h / 4f)
            val cardL = lerp(cardL0, slot.left, ck).roundToInt(); val cardT = lerp(cardT0, slot.top, ck).roundToInt()
            val cardR = lerp(cardR0, slot.right, ck).roundToInt(); val cardB = lerp(cardB0, slot.bottom, ck).roundToInt()
            geo.card = androidx.compose.ui.unit.IntOffset(cardL, cardT); geo.screen = androidx.compose.ui.unit.IntSize(w, h)
            val surface = ms[2].measure(Constraints.fixed((cardR - cardL).coerceAtLeast(0), (cardB - cardT).coerceAtLeast(0)))

            // Lyrics / Queue: action-row slot (first / last) → beside prev · play · next (shuffle / repeat's places)
            val (aw, ah) = actionButtonSize; val (sw, sh) = sideButtonSize
            // the same spread in both styles (three buttons spaced around the row), as ActionRow lays out Audio
            val slotW = aw.roundToPx()
            val slotGap = (rowW - 3 * slotW) / 3
            val slotH = ah.roundToPx()
            val slot0X = slotGap / 2
            val slot2X = slotGap / 2 + 2 * (slotW + slotGap)
            val sideW = sw.roundToPx(); val sideH = sh.roundToPx()
            val btnW = if (deck) sideW else lerp(slotW.toFloat(), sideW.toFloat(), bv).roundToInt()
            val btnH = slotH // Lyrics / Queue only ever slide sideways: same height, same row, every frame
            // a deck: at the sides of its core row, riding down with it (they fade in once its extras have gone)
            val btnY = if (!deck) actionY else if (transport.height > 0) transportY + (transport.height - btnH) / 2 else seekY + (seek.height - btnH) / 2
            val lyricsX = if (deck) 0 else lerp(slot0X.toFloat(), 0f, bv).roundToInt()
            val queueX = if (deck) rowW - sideW else lerp(slot2X.toFloat(), (rowW - sideW).toFloat(), bv).roundToInt()
            val lyricsBtn = ms[8].measure(Constraints.fixed(btnW, btnH))
            val queueBtn = ms[9].measure(Constraints.fixed(btnW, btnH))
            // cover: the user's normal placement → top edge when the sheet grows → thumbnail in full screen
            // the cover assumes the inline-lyrics space the setting asks for, so lyrics loading (or not) never moves it
            // (kept at its old 28 dp rows + 20: the roomier gaps fit inside it, so the cover sits exactly where it did)
            val reserved = if (inlineLines > 0) (inlineLines * 28).dp.roundToPx() + Space.l.roundToPx() else 0
            val naturalTop = h - bottomGap - (natural - padTop + padTop0 - inlinePart - (gapH - Space.l.roundToPx()) + reserved) // lyrics in or out: the cover stays // the normal state's, in every state
            // upright a boxed cover stays below Standby · Cover · Canvas (and "Playing from") at the top
            val band = (if (Settings.npPlayingFrom && Playback.from != null) FROM_TOP + Space.xl else SWITCH_TOP + Rows.target + Space.s).roundToPx()
            val (normal, normalRadius) = if (wd != null) wideCover(wd, artRatio) else normalCover(w, h, naturalTop, artRatio, floor = top + band)
            // the cover stays put while a panel opens: the card grows over it. It never leaves Now Playing: on close it
            // fades where it is (with the backdrop, child 0)
            // immersive view: the cover grows to the whole screen, square-cornered
            // sideways: drawn smaller above the card beside a panel (scaled and moved, never re-laid out)
            val seen = if (wd != null) wideSeen(normal, wd, wd.b - sheetH, wp) else normal
            geo.zoom = if (wd != null) lerp(seen.width / normal.width.coerceAtLeast(1f), 1f, ivv) else 1f
            geo.base = lerpRect(Rect(seen.topLeft, normal.size), Rect(0f, 0f, w.toFloat(), h.toFloat()), ivv)
            geo.baseRadius = normalRadius.lerp(Corners.Zero, ivv)
            geo.backTop = if (edge && backdrop != "tone" && wd == null) (normal.top + normal.height * EDGE_FADE_FROM).roundToInt() else 0
            val back = ms[0].measure(Constraints.fixed(w, h)) // after geo, so the cover lays out at this frame's rect
            val switch = ms[12].measure(Constraints())
            val switchA = (1f - fv) * (1f - ivv)
            val compact = ms[13].measure(Constraints.fixed(w, h))

            // The three shared nodes, each at one spot per state: the header (open), the mini player.
            // Mini player: cover centre 30dp in, title from 66dp, the second button, play / pause centred 30dp from the end.
            val hx = ox + side; val hy = sheetTop + padTop
            val x0 = ox + side + inner
            val openCy = hy + headerH / 2f; val miniCy = slot.center.y
            val discX = slot.left + LID_DISC_X.toPx()
            // play / pause: right of the title, the navbar button (sideways the open chip) at the far right
            val playX = slot.right - (if (room) LID_BTN + 26.dp else 30.dp).toPx()
            // the title: the full-screen header's is smaller (0.78); the small look is its own (MorphTitle)
            val outer = lerp(lerp(1f, 0.78f, thumbF), 1f, small)
            val titleX = lerp(x0 + 64.dp.toPx() * thumbF + mirror, slot.left + LID_TITLE.toPx(), k)
            val titleY = lerp(openCy, miniCy, k) - title.height * outer / 2f

            // the cover: a dot at the title's left edge that grows into the 52dp cover as the title moves right (full
            // screen), the 40dp round cover of the mini player. Upright it never glides to or from the big cover: it
            // stays on the lid (riding it as the room moves, or at a page's lid at the top) and fades with the lid's
            // own parts, while the big cover fades in place with Now Playing's ([coverHand])
            val thumbSize = 52.dp.toPx()
            val tsz0 = thumbSize * thumbF
            val tcx = if (room) discX else lerp(x0 + 26.dp.toPx() * thumbF, discX, k)
            val tcy = if (room) miniCy else lerp(openCy, miniCy, k)
            val tsz = if (room) LID_DISC.toPx() else lerp(tsz0, LID_DISC.toPx(), k)
            val trad = if (room) tsz / 2f else lerp(lerp(tsz0 / 2f, Radius.small.toPx(), thumbF), tsz / 2f, k)
            val discA = if (room) span(k, 0.6f, 1f) else 1f
            val lifted = ms[11].measure(Constraints.fixed(thumbSize.roundToInt(), thumbSize.roundToInt()))

            // play / pause: the transport's middle button → the ringed 52dp disc over the cover (mini player)
            val pw = lerp(64.dp.toPx(), 52.dp.toPx(), small).roundToInt()
            val ph = lerp(64.dp.toPx(), 52.dp.toPx(), small).roundToInt()
            // it crosses prev only once the transport has faded (gone by k 0.3): sideways in the middle of the move
            val pcx = lerp(x0 + rowW / 2f, playX, smooth(span(k, 0.25f, 0.7f)))
            val pcy = lerp(transportY + transport.height / 2f, miniCy, k)
            val play = ms[15].measure(Constraints.fixed(pw, ph))
            val chevron = ms[16].measure(Constraints.fixed(Rows.target.roundToPx(), Rows.target.roundToPx()))
            val prevN = ms[17].measure(Constraints.fixed(slot.width.roundToInt().coerceAtLeast(1), slot.height.roundToInt().coerceAtLeast(1)))
            val lidZone = ms[20].measure(Constraints.fixed(w, slot.bottom.roundToInt().coerceAtLeast(1)))
            val nextN = ms[18].measure(Constraints.fixed(slot.width.roundToInt().coerceAtLeast(1), slot.height.roundToInt().coerceAtLeast(1)))
            val line = ms[21].measure(Constraints.fixed(slot.width.roundToInt().coerceAtLeast(1), LINE_H.roundToPx()))

            layout(w, h) {
                // the normal controls fade out for immersive view (gone and untouchable once it's in), and early on close
                // (immersive: gone in the first 45 %, before the card has shrunk past them and before its own controls come)
                val out = 1f - span(ive, 0f, 0.45f)
                fun androidx.compose.ui.layout.Placeable.put(x: Int, y: Int, a: Float = out * ctl) { if (a > 0.01f) placeWithLayer(x, y) { alpha = a } }
                if (backOn) back.place(0, 0)
                // the top strip and the header carry the drag: kept placed while they fade, or the drag would end.
                // Upright its grabber rides the lid's top edge (its "Playing from" fades on its own)
                if (backOn && 1f - ive > 0.01f) bar.placeWithLayer(wd?.paneL ?: 0, if (room) lerp(top.toFloat(), 0f, kb).roundToInt() else top) { alpha = if (room) out else out * ctl }
                surface.place(cardL, cardT)
                // the lid's touch area: always placed (unplaced, a drag that started on it would end), under the rest
                if (room) lidZone.place(0, 0)
                if (visible && 1f - ive > 0.01f) like.placeWithLayer(ox + side + sheetW - inner - like.width, hy + (headerH - like.height) / 2) { alpha = out }
                inline.put(ox + side + inner, sheetTop + padTop + headerH + gapH)
                // sideways: the panel's card and the panel come in from a little to the right
                if (wd != null) {
                    val slide = (1f - wp) * 24.dp.toPx()
                    val pa = wp * ctl * out
                    if (pa > 0.01f) panelCard?.placeWithLayer(wd.colL, wd.t) { alpha = pa; translationX = slide }
                    middle.placeWithLayer(wd.colL, wd.t + panelPad) { translationX = slide }
                } else {
                // clipped to the card as well, which shrinks away from it on close
                val clipTop = (cardT - midTop).coerceAtLeast(0).toFloat(); val clipBottom = minOf(midShown, cardB - midTop).toFloat()
                middle.placeWithLayer(side, midTop) { clip = true; shape = androidx.compose.foundation.shape.GenericShape { s, _ -> addRect(Rect(0f, clipTop, s.width, clipBottom.coerceAtLeast(clipTop))) } }
                }
                seek.put(x0, seekY)
                transport.put(x0, transportY)
                // a deck's extras stop taking taps once faded: they lie under its compact row (the classic's Audio sits
                // under play, placed above it)
                action.put(x0, actionY, if (deck && bv >= 0.5f) 0f else out * ctl)
                // a deck's Lyrics / Queue tiles are in its extras: these come in only after those have gone (no two at once)
                val btnA = if (deck) span(bv, 0.5f, 1f) else 1f
                lyricsBtn.put(x0 + lyricsX, btnY, out * ctl * btnA)
                queueBtn.put(x0 + queueX, btnY, out * ctl * btnA)
                // centred on the screen (sideways: on the controls column), [SWITCH_GAP] above the card, whatever the cover
                // does; 48dp tall, 32 of it drawn. It springs in (0.85 → 1, settling 4dp up) or fades out (→ 0.9) in the draw phase
                val sv = switchShow.value
                val swA = switchA * ctl * sv.coerceIn(0f, 1f)
                if (swA > 0.01f) switch.placeWithLayer(ox + (colW - switch.width) / 2, if (wd == null) top + SWITCH_TOP.roundToPx() else cardT - SWITCH_GAP.roundToPx() - switch.height) {
                    alpha = swA
                    val s = lerp(if (hasVideo) 0.85f else 0.9f, 1f, sv); scaleX = s; scaleY = s
                    translationY = if (hasVideo) (1f - sv) * 4.dp.toPx() else 0f
                }
                // the overlay's own title and play are gone before the header's title comes back on close (no two at once)
                compact.put(0, 0, if (ive > 0.01f) span(pv, 0.5f, 1f) else 0f)
                // the shared nodes, on top of the card: the header's title and play fade out for the overlay's own
                val shared = out
                // the carousel swipe (mini player only): the song's cover, title and play slide 1:1 with the finger, the
                // neighbours come in from just off each edge, everything clipped to the pill (nothing bleeds past it)
                val sw = if (k >= 1f) swipe.value else 0f
                val pill = if (room) 0f else Radius.container.toPx() // the lid: square, edge to edge; sideways a 22 dp squircle
                // the slot's outline in a node's own coordinates: the node's top-left at (dx, dy) on screen, drawn at scale [s]
                fun pillAt(dx: Float, dy: Float, s: Float = 1f) = androidx.compose.ui.graphics.Path().apply {
                    addSquircle(Rect((slot.left - dx) / s, (slot.top - dy) / s, (slot.right - dx) / s, (slot.bottom - dy) / s), pill / s)
                }
                fun pillShape(dx: Float, dy: Float) = androidx.compose.foundation.shape.GenericShape { _, _ -> addPath(pillAt(dx, dy)) }
                if (tsz > 0.5f && discA > 0.01f) lifted.placeWithLayer(0, 0) {
                    alpha = discA
                    val s = tsz / thumbSize
                    val tx = tcx - tsz / 2f + sw; val ty = tcy - tsz / 2f
                    transformOrigin = TransformOrigin(0f, 0f)
                    translationX = tx; translationY = ty
                    scaleX = s; scaleY = s
                    shape = if (sw == 0f) androidx.compose.foundation.shape.GenericShape { sz, _ -> addSquircle(Rect(0f, 0f, sz.width, sz.height), trad / s) } else androidx.compose.foundation.shape.GenericShape { sz, _ ->
                        val round = androidx.compose.ui.graphics.Path().apply { addSquircle(Rect(0f, 0f, sz.width, sz.height), trad / s) }
                        val inPill = pillAt(tx, ty, s)
                        op(round, inPill, androidx.compose.ui.graphics.PathOperation.Intersect)
                    }
                    clip = true
                }
                if (shared > 0.01f) title.placeWithLayer(titleX.roundToInt(), titleY.roundToInt()) {
                    alpha = shared
                    transformOrigin = TransformOrigin(0f, 0f); scaleX = outer; scaleY = outer
                    // a skip slides the lines inside the title's box (MorphTitle's shift), clipped to the pill
                    if (sw != 0f) { shape = pillShape(titleX.roundToInt().toFloat(), titleY.roundToInt().toFloat()); clip = true } else clip = false
                }
                // a control deck has its own play: this one only shows toward the mini player, after the deck's has
                // faded, so two never show at once
                val playA = if (deck) span(k, 0.3f, 0.6f) else 1f
                if (shared * playA > 0.01f) play.placeWithLayer((pcx - pw / 2f).roundToInt(), (pcy - ph / 2f).roundToInt()) {
                    alpha = shared * playA
                    translationX = sw
                    if (sw != 0f) { shape = pillShape((pcx - pw / 2f).roundToInt() + sw, (pcy - ph / 2f).roundToInt().toFloat()); clip = true } else clip = false
                }
                if (sw != 0f) listOf(prevN to -1f, nextN to 1f).forEach { (n, side) ->
                    val nx = slot.left + side * slot.width + sw
                    n.placeWithLayer(nx.roundToInt(), slot.top.roundToInt()) { shape = pillShape(nx.roundToInt().toFloat(), slot.top.roundToInt().toFloat()); clip = true }
                }
                // the lid's own parts (no counterpart in Now Playing) fade in from 60 %: the navbar button only at the
                // bottom (a page's lid has its config button: PageRoom), the progress line at either
                val chevA = span(if (room) kb else k, 0.6f, 1f)
                val chevX = if (room) slot.right - (Space.xs + Rows.target).toPx() else slot.right - (LID_END - Space.xs).toPx()
                if (chevA > 0.01f) chevron.placeWithLayer(chevX.roundToInt(), (miniCy - chevron.height / 2f).roundToInt()) { alpha = chevA }
                val lineA = span(k, 0.6f, 1f)
                if (room && lineA > 0.01f) line.placeWithLayer(slot.left.roundToInt(), (slot.bottom - (LINE_H + 1.dp).toPx()).roundToInt()) { alpha = lineA }
            }
        }
    }
}


/**
 * THE title + artist of the player, one node in every state. Laid out at Now Playing's header size; [small] (0..1, read
 * in layout) shrinks each line on its own to the mini player's look (row title over sub artist), so the lines keep
 * their real width (ellipsis in the right place) at every size. Colours blend from [from] (over the app's frost) to
 * [to] (over the card) by [mix], in the draw phase. [onOpenH] gets the header-size height (title + artist);
 * [shift]: the mini player's skip swipe, sliding the lines (the caller clips them to the title's box).
 */
@Composable
internal fun MorphTitle(
    t: Track, from: com.wetune.ui.WeColors, to: com.wetune.ui.WeColors, mix: () -> Float, small: () -> Float,
    onOpenH: (Int) -> Unit, shift: () -> Float, onArtist: (() -> Unit)?, modifier: Modifier = Modifier, byline: String = t.artist,
    center: () -> Float = { 0f }, glow: () -> Float = { 0f },
) {
    // a firm title over a slightly smaller artist line, so the two read as heading and byline
    val ts = Type.title.copy(fontWeight = androidx.compose.ui.text.font.FontWeight(600))
    val ars = Type.body
    val tk = Type.row.fontSize.value / ts.fontSize.value
    val ak = Type.sub.fontSize.value / ars.fontSize.value
    // open, the title wears its cover colour (Title colour; none when White), drawn over the plain
    // title with the open progress as its alpha, as the lyrics' sung line fades in: the mini player's stays plain
    val brush = sungBrush(Settings.titleColor)
    var titleLayout by remember { mutableStateOf<androidx.compose.ui.text.TextLayoutResult?>(null) }
    Layout(
        modifier = modifier,
        content = {
            androidx.compose.foundation.text.BasicText(t.title,
                Modifier.drawWithContent {
                    drawContent()
                    val k = glow().coerceIn(0f, 1f)
                    val l = titleLayout
                    if (brush != null && l != null && k > 0.01f) drawText(l, brush, alpha = k, shadow = androidx.compose.ui.graphics.Shadow.None)
                },
                style = ts, onTextLayout = { titleLayout = it }, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, maxLines = 1, softWrap = false,
                color = { androidx.compose.ui.graphics.lerp(from.on, to.on, mix()) })
            androidx.compose.foundation.text.BasicText(
                byline, if (onArtist != null) Modifier.press("Go to ${t.artist}", onClick = onArtist) else Modifier,
                style = ars, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, maxLines = 1, softWrap = false,
                color = { androidx.compose.ui.graphics.lerp(from.onSecondary, to.onSecondary, mix()) },
            )
        },
    ) { ms, cs ->
        val s = small()
        val st = lerp(1f, tk, s); val sa = lerp(1f, ak, s)
        val w = cs.maxWidth
        val a = ms[0].measure(Constraints(maxWidth = (w / st).roundToInt().coerceAtLeast(1)))
        val b = ms[1].measure(Constraints(maxWidth = (w / sa).roundToInt().coerceAtLeast(1)))
        onOpenH(a.height + b.height)
        val ah = (a.height * st).roundToInt()
        layout(w, ah + (b.height * sa).roundToInt()) {
            // [center] (0 start … 1 centred) slides each line across its box: one node, never a second copy
            val c = center()
            a.placeWithLayer(((w - a.width * st) * c / 2f).roundToInt(), 0) { transformOrigin = TransformOrigin(0f, 0f); scaleX = st; scaleY = st; translationX = shift() }
            b.placeWithLayer(((w - b.width * sa) * c / 2f).roundToInt(), ah) { transformOrigin = TransformOrigin(0f, 0f); scaleX = sa; scaleY = sa; translationX = shift() }
        }
    }
}

/**
 * THE play / pause of the player, one node in every state, drawn in the draw phase so it morphs without recomposing:
 * [small] (0..1) toward the mini player's look, which the immersive capsule shares (a small white glyph on a dimmed
 * disc over the round cover, ringed with the song's progress); otherwise the transport's (a big glyph with its
 * straight-down shadow). [mix]: the app's colours (0) → the card's (1), for
 * the ring. The layout sizes and places it.
 */
@Composable
internal fun PlayMorph(t: Track, app: com.wetune.ui.WeColors, small: () -> Float, mix: () -> Float, ring: Boolean = true) {
    val c = WT.c
    val playing = Playback.playing
    val morph = com.wetune.ui.rememberPlayMorph(playing)
    val glyphPath = remember { androidx.compose.ui.graphics.Path() }
    val pos = com.wetune.rememberPosition()
    val openInk = c.on
    val openG = 42.dp
    Box(
        // the shared play / pause morph (as PlayPauseIcon): this glyph is drawn here because its size morphs too
        Modifier
            .press(if (playing) "Pause ${t.title}" else "Play ${t.title}", feel = com.wetune.ui.Feel.Toggle, shape = com.wetune.ui.Radius.Container) { Playback.toggle() },
        contentAlignment = Alignment.Center,
    ) {
        // the lifted glyph: its shadow belongs to the transport look only
        Box(Modifier.graphicsLayer {
            val km = small()
            alpha = 1f - km
            val s = lerp(1f, 15f / 42f, km); scaleX = s; scaleY = s
        }) { com.wetune.ui.GlyphDepth(openG) { com.wetune.ui.PlayPauseIcon(playing, it, openG) } }
        Spacer(Modifier.matchParentSize().drawBehind {
            val km = small()
            // the progress ring round the button on the lid (play sits at its right end, off the cover)
            val ringK = if (ring) km else 0f
            if (ringK > 0.01f) {
                val sw = lerp(3.dp.toPx(), 2.6.dp.toPx(), km)
                val r = size.minDimension / 2f - lerp(sw / 2f, sw, km)
                val ink = androidx.compose.ui.graphics.lerp(app.on, c.on, mix())
                val at = androidx.compose.ui.geometry.Offset(center.x - r, center.y - r); val box = androidx.compose.ui.geometry.Size(r * 2f, r * 2f)
                drawCircle(ink.copy(alpha = 0.18f * ringK), r, style = androidx.compose.ui.graphics.drawscope.Stroke(sw))
                val d = Playback.duration()
                if (d > 0) drawArc(ink.copy(alpha = ringK), -90f, 360f * (pos.value.toFloat() / d).coerceIn(0f, 1f), false, at, box,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(sw, cap = androidx.compose.ui.graphics.StrokeCap.Round))
            }
            // the glyph
            val g = lerp(openG.toPx(), (if (ring) 15.dp else 20.dp).toPx(), km) // ringless (the lid): a little larger
            val ink = androidx.compose.ui.graphics.lerp(openInk, androidx.compose.ui.graphics.lerp(app.on, c.on, mix()), km)
            translate(center.x - g / 2f, center.y - g / 2f) {
                drawPlayPause(morph.value, g, ink, glyphPath)
            }
        })
    }
}

private fun lerpRect(a: Rect, b: Rect, t: Float) = Rect(lerp(a.left, b.left, t), lerp(a.top, b.top, t), lerp(a.right, b.right, t), lerp(a.bottom, b.bottom, t))

/** Immersive Canvas's morph, in and out. */
private const val IMMERSIVE_MS = 520
/** Smoothstep: eases in and out over 0..1. */
private fun smooth(t: Float) = t * t * (3f - 2f * t)
/** [v] (0..1) as it passes [from]..[to], 0..1: lets what leaves and what arrives take turns instead of overlapping. */
private fun span(v: Float, from: Float, to: Float) = ((v - from) / (to - from)).coerceIn(0f, 1f)

/** "edge" (Full width) cover style: the cover's lower part dissolves into the background colour below it ([amount] 0 = no fade). */
/** Where the full-width cover starts fading, as a share of its height. */
private const val EDGE_FADE_FROM = 0.55f

/** Upright, Standby · Cover · Canvas's 48 dp box sits this far below the top (its 32 dp track just under the grabber). */
private val SWITCH_TOP = 6.dp
/** Upright, "Playing from" sits this far below the top, under the switch. */
private val FROM_TOP = 56.dp
/** Sideways, Standby · Cover · Canvas sits this far above the controls card. */
private val SWITCH_GAP = Space.s
/** The band above the card the switch takes (its 48dp box + [SWITCH_GAP]): a cover that fits stays above it. */
private val SWITCH_ROOM = Rows.target + SWITCH_GAP

internal fun Modifier.edgeFade(amount: () -> Float): Modifier = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithCache {
        val k = amount()
        val fade = Brush.verticalGradient(EDGE_FADE_FROM to Color.Black, 1f to Color.Black.copy(alpha = 1f - k))
        onDrawWithContent { drawContent(); if (k > 0f) drawRect(fade, blendMode = BlendMode.DstIn) }
    }

// The open / close morph's curves over progress p (1 open … 0 at the mini player):
/** The card's look and the title / play colours: the mini player's (app frost) → Now Playing's, early in the open, while
 *  the card is still small (the backdrop itself is opaque and clipped, see [sheetClip]). */
private fun bgAlpha(p: Float) = (p / 0.3f).coerceIn(0f, 1f)

/** Clips to Now Playing's sheet ([Geo.sheet]) while it opens or closes, so nothing of it draws over the app around the
 *  growing sheet; no clip once open. [dy]: the node's top in the layer (px). */
private fun Modifier.sheetClip(geo: Geo, dy: () -> Float = { 0f }): Modifier = drawWithCache {
    val path = androidx.compose.ui.graphics.Path()
    onDrawWithContent {
        if (geo.k <= 0f) drawContent() else {
            path.reset()
            path.addSquircle(geo.sheet.translate(0f, -dy()), geo.sheetR)
            clipPath(path) { this@onDrawWithContent.drawContent() }
        }
    }
}
/** The card's controls (seek, transport, panel, like / more…): gone early, before the card shrinks past them. Upright
 *  ([room]) they ride the room and fade in from 55 % ([Parallax.fadeIn]). */
private fun ctlAlpha(p: Float, room: Boolean = false) = if (room) Parallax.fadeIn(p) else ((p - 0.7f) / 0.3f).coerceIn(0f, 1f)

/** A cover's four corner radii in px (top left, top right, bottom right, bottom left), for shapes that animate. */
@androidx.compose.runtime.Immutable
data class Corners(val tl: Float, val tr: Float, val br: Float, val bl: Float) {
    fun lerp(to: Corners, t: Float) = Corners(lerp(tl, to.tl, t), lerp(tr, to.tr, t), lerp(br, to.br, t), lerp(bl, to.bl, t))
    fun shape(): androidx.compose.ui.graphics.Shape = androidx.compose.foundation.shape.GenericShape { s, _ -> addSquircle(Rect(0f, 0f, s.width, s.height), tl, tr, br, bl) }
    fun scale(k: Float) = Corners(tl * k, tr * k, br * k, bl * k)
    companion object {
        val Zero = Corners(0f, 0f, 0f, 0f)
        fun all(r: Float) = Corners(r, r, r, r)
    }
}


/**
 * Standby / Cover / Canvas, centred just above the controls card: the app's pill language made compact and frosted. Standby (the still low-power screen), still picture, and Canvas when the song has one ([FrostSegments]).
 * Standby is an action, so the pill never rests on it. Each Canvas the song has is its own segment, the frame with the
 * service's mark (Apple Music, Spotify); picking one plays it and keeps that service for every song (canvas_source).
 * [kinds]: (Spotify, Apple) found, null until looked up.
 */
@Composable
private fun CoverVideoSwitch(hasVideo: Boolean, kinds: Pair<Boolean, Boolean>?, tint: Color, blur: Int) {
    val on = NowPlaying.videoOn && hasVideo
    fun ic(i: com.wetune.ui.Ic): @Composable (Color) -> Unit = { ink -> com.wetune.ui.Icon(i, ink, 14.dp) }
    val (spotify, apple) = kinds ?: (false to false)
    // the Canvas playing: the chosen service when the song has both, else whichever it has (as Backdrop picks it)
    val playingApple = canvasPick(Settings.canvasSource, spotify, apple) == "apple"
    val segs = buildList {
        add(Seg("Standby", false, { AlwaysOn.enter() }, ic(com.wetune.ui.Icons.Standby)))
        add(Seg("Cover", !on, { NowPlaying.videoOn = false }, ic(com.wetune.ui.Icons.Cover)))
        if (hasVideo && apple) add(Seg("Apple Music Canvas", on && playingApple, { Settings.canvasSource = "apple"; NowPlaying.videoOn = true }, ic(com.wetune.ui.Icons.CanvasApple)))
        if (hasVideo && spotify) add(Seg("Spotify Canvas", on && !playingApple, { Settings.canvasSource = "spotify"; NowPlaying.videoOn = true }, ic(com.wetune.ui.Icons.CanvasSpotify)))
        // found but not yet told which: the plain Canvas frame
        if (hasVideo && !apple && !spotify) add(Seg("Canvas", on, { NowPlaying.videoOn = true }, ic(com.wetune.ui.Icons.Canvas)))
    }
    FrostSegments(segs, 32.dp, tint, blur) // compact: 32 dp drawn a segment, still 48 dp to touch
}

private class Seg(val label: String, val selected: Boolean, val pick: () -> Unit, val draw: @Composable (Color) -> Unit)

/**
 * A frosted track of [segW]-wide segments in the controls card's own material ([tint] over a [blur] dp blur, no rim),
 * its ink the card's readable ink. The selected one sits under a solid pill in that ink (the card's primary) that
 * springs between them, and the content turns to the ink chosen against it exactly where that pill covers it (a clipped
 * copy, so the colour change follows the pill instead of snapping). Touch reaches past the drawn track: 48dp tall and
 * at least 48dp wide a segment, the hit boxes split evenly. Screen readers get tabs with their selected state.
 */
@Composable
private fun FrostSegments(segs: List<Seg>, segW: androidx.compose.ui.unit.Dp, tint: Color, blur: Int) {
    val c = WT.c
    val n = segs.size
    val at = segs.indexOfFirst { it.selected }.coerceAtLeast(0)
    val x = animateFloatAsState(at.toFloat(), androidx.compose.animation.core.spring(dampingRatio = 0.78f, stiffness = 500f), label = "switch")
    // the track grows or shrinks smoothly when a segment comes or goes (a song with or without a Canvas)
    val grow = animateFloatAsState(n.toFloat(), tween(Motion.FOLD), label = "segments")
    val haze = LocalHaze.current
    val noise = 0.06f * com.wetune.ui.grainK()
    val frost = remember(c.bg, tint, blur, noise) {
        HazeStyle(backgroundColor = c.bg, tint = HazeTint(tint), blurRadius = blur.dp, noiseFactor = noise, fallbackTint = HazeTint(tint))
    }
    val track = com.wetune.ui.Radius.Control; val pill = com.wetune.ui.Radius.Small // 14 − 3 → 10
    @Composable fun icon(s: Seg, ink: Color) =
        Box(Modifier.clearAndSetSemantics {}, contentAlignment = Alignment.Center) { s.draw(ink) }
    Layout(
        content = {
            // 0 track, 1 pill, then n hit boxes, n icons in the card's ink, n in the pill's ink (shown only under the pill)
            Box(Modifier.clip(track).then(if (android.os.Build.VERSION.SDK_INT >= 31 && blur > 0) Modifier.hazeEffect(haze, frost) { canDrawArea = { true } } else Modifier.background(tint)))
            Box(Modifier.background(c.primary, pill))
            segs.forEach { s -> Box(Modifier.selectable(s.selected, interactionSource = null, indication = null, role = androidx.compose.ui.semantics.Role.Tab, onClick = s.pick).semantics { contentDescription = s.label }) }
            segs.forEach { icon(it, c.on) }
            segs.forEach { icon(it, c.onPrimary) }
        },
        modifier = Modifier.selectableGroup(),
    ) { ms, _ ->
        val hh = Rows.target.roundToPx(); val seg = segW.roundToPx(); val pad = Space.xs.roundToPx()
        val nf = grow.value
        val tw = (seg * nf).roundToInt() + pad * 2; val th = 32.dp.roundToPx()
        val pw = seg - Space.xs.roundToPx(); val ph = 26.dp.roundToPx()
        // 48dp a segment to touch (at least the track)
        val w = maxOf((Rows.target.toPx() * nf).roundToInt(), tw)
        val tx = (w - tw) / 2; val ty = (hh - th) / 2
        val sx = tx + pad // first segment's left edge
        val bg = ms[0].measure(Constraints.fixed(tw, th))
        val ind = ms[1].measure(Constraints.fixed(pw, ph))
        val edges = (0..n).map { it * w / n }
        val hits = (0 until n).map { ms[2 + it].measure(Constraints.fixed(edges[it + 1] - edges[it], hh)) }
        val icons = (0 until 2 * n).map { ms[2 + n + it].measure(Constraints.fixed(seg, th)) }
        val ix = (seg - pw) / 2; val iy = (th - ph) / 2 // the pill inside a segment
        layout(w, hh) {
            bg.place(tx, ty)
            ind.placeWithLayer(sx + ix, ty + iy) { translationX = x.value * seg }
            for (i in 0 until n) icons[i].placeWithLayer(sx + i * seg, ty) { alpha = (grow.value - i).coerceIn(0f, 1f) } // a new segment fades in as the track reaches it
            for (i in 0 until n) icons[n + i].placeWithLayer(sx + i * seg, ty) {
                val l = ix + (x.value - i) * seg
                clip = true
                shape = androidx.compose.foundation.shape.GenericShape { _, _ -> addRect(Rect(l, iy.toFloat(), l + pw, (iy + ph).toFloat())) }
            }
            for (i in 0 until n) hits[i].place(edges[i], 0)
        }
    }
}


/**
 * The mini player's look for a queue neighbour [t] (round 40dp cover 10dp in, title from 66dp), the size of the pill:
 * the carousel slides it in from just off the edge. Nothing when there's no song that way.
 */
@Composable
internal fun MiniNeighbour(t: Track?, colors: com.wetune.ui.WeColors) {
    if (t == null) Box(Modifier) else Row(Modifier.fillMaxSize().padding(start = 10.dp, end = LID_END), verticalAlignment = Alignment.CenterVertically) {
        AsyncImage(t.art, null, Modifier.size(40.dp).clip(CircleShape).background(colors.surface), contentScale = ContentScale.Crop) // the cover disc
        Spacer(Modifier.width(Space.l))
        Column {
            Txt(t.title, Type.row.copy(fontWeight = androidx.compose.ui.text.font.FontWeight(600)), color = colors.on)
            Txt(t.artist, Type.sub, color = colors.onSecondary)
        }
    }
}

/**
 * The header's shade for a cover sampled as [cs]: a deep tone in the hue of its top (the brighter top corner), and how
 * much of it the white "Playing from" needs to read at 4.5:1 there (0: none, the usual case; at most 0.6). None until
 * the cover's colours are known.
 */
fun headerShade(cs: List<Color>?): Pair<Color, Float> {
    val top = cs?.take(2)?.maxByOrNull { it.luminance() } ?: return Color.Black to 0f
    val deep = com.wetune.ui.reshade(top, { it }, { 0.12f })
    if (com.wetune.ui.contrast(Color.White, top) >= 4.5f) return deep to 0f
    var lo = 0f; var hi = 1f
    repeat(12) { val m = (lo + hi) / 2f; if (com.wetune.ui.contrast(Color.White, androidx.compose.ui.graphics.lerp(top, deep, m)) >= 4.5f) hi = m else lo = m }
    return deep to hi.coerceAtMost(0.6f)
}

/** The lid's right end, from the slot's edge: the second button (48 dp, 4 dp in) at the far right and play / pause (52 dp) left of it, 4 dp clear of the title. */
internal val LID_END = 108.dp
/** Play / pause's right edge from the slot's: the far-right button (48 dp) and its 4 dp inset. */
internal val LID_BTN = 52.dp
/** The lid's cover disc (Home's and a page's top one): its size and its centre's distance from the slot's left edge. */
internal val LID_DISC = 40.dp
internal val LID_DISC_X = 30.dp
/** Where the lid's title starts, from the slot's left edge. */
internal val LID_TITLE = 66.dp
