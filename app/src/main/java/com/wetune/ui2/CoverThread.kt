package com.wetune.ui2

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import com.wetune.Playback
import com.wetune.ui2.kit.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/*
 * The cover thread (Collections board filmstrip, Now Playing motion board): one cover carries you between places.
 * Every leg is one hand-made flying copy (no SharedTransitionLayout: its lookahead measured every page twice a frame);
 * whatever the copy carries is hidden at both ends meanwhile, so only one cover is ever drawn.
 * - Tile → its page header: a copy grows from the tile into the header, drawn inside the pages (under the bars).
 *   Back crossfades: the header page fades out over the list, so a shrinking cover never crosses the tile's neighbours.
 * - Play on that page → a copy of the header cover flies into the mini player; the page stays.
 * Now Playing is no part of it (2026-12-17, the user): the room rises as one sheet with its own cover, the mini player keeps its own.
 * Reduce motion (system "Remove animations") turns the thread off: covers stay in place and pages only fade.
 */

/** The pure parts of the thread, so they're tested. */
object Thread2 {
    /** The thread key: [collection] opened from [page]. Only the tile on the page it came from matches its header. */
    fun key(collection: String, page: String) = "cover:$collection@$page"

    /** The corner at [size] between a cover of ([s0], [c0]) and one of ([s1], [c1]): box and corner move as one object. */
    fun corner(size: Float, s0: Float, c0: Float, s1: Float, c1: Float): Float {
        if (s1 == s0) return c1
        val t = ((size - s0) / (s1 - s0)).coerceIn(0f, 1f)
        return c0 + (c1 - c0) * t
    }

    /** Where the flying cover is at [t] on its way from [a] to [b]. */
    fun at(a: Rect, b: Rect, t: Float) = Rect(lerp(a.left, b.left, t), lerp(a.top, b.top, t), lerp(a.right, b.right, t), lerp(a.bottom, b.bottom, t))

    /** A Play flight lands only once the mini player shows one of the songs that were played. */
    fun lands(current: String?, keys: Set<String>) = current != null && current in keys

    /** The one that draws the cover while a tile opens its page: the tile till the copy has its picture ([copyIn]), then the copy, from [landed] on the header (the copy lies on it for its last frames). */
    enum class Draws { Tile, Copy, Header }
    fun draws(copyIn: Boolean, landed: Boolean): Draws = when { landed -> Draws.Header; copyIn -> Draws.Copy; else -> Draws.Tile }

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
}

/** The square in the middle of a header's picture that isn't one: the flying cover is square, and never stretched. */
internal fun Rect.middle(): Rect = (minOf(width, height) / 2).let { Rect(center.x - it, center.y - it, center.x + it, center.y + it) }

/** The tile a collection page was opened from: its page's key and its cover's size and corner (dp). */
data class Origin(val page: String, val size: Float, val corner: Float)

/** [t]: how far it is. Each flight has its own: a shared one still stood at the last flight's end on the next one's first frame. */
class Flight(val art: String?, val from: Rect, val fromCorner: Dp, val keys: Set<String>) { internal val t = Animatable(0f) }

/** A tile growing into the header of page [to] (Route2.key): [key] (Thread2.key), from the tile's [from] rect and [fromCorner]; [t] as [Flight]'s. */
class Opening(val key: String, val to: String, val art: String?, val from: Rect, val fromCorner: Dp) { internal val t = Animatable(0f) }

/** A header's title and buttons, as drawn, and where they are. */
internal class Over(val layer: GraphicsLayer, val at: LayoutCoordinates)

/** The thread's shared state: where the mini player's cover is, and the flights. One per shell. */
@Stable
class CoverThread {
    var enabled by mutableStateOf(true)
    internal var rowFrame: LayoutCoordinates? = null // the pages row, inside its drift
    internal var drift: () -> Float = { 0f }
    internal var mini by mutableStateOf<LayoutCoordinates?>(null, referentialEqualityPolicy())
    internal var miniCorner: Dp? = null // the mini player cover's own corner (concentric with the bar), else the sixth rule
    internal var flightArt by mutableStateOf(false)

    var flight by mutableStateOf<Flight?>(null); private set
    internal var landed by mutableStateOf(true)
    internal var copy by mutableFloatStateOf(1f)
    internal var swap by mutableFloatStateOf(0f) // landed: the song's own cover fading in over the copy
    internal var songArt by mutableStateOf(false)

    /** Tiles on screen that open a page (by thread key), so a tap knows where the cover starts. */
    internal val tiles = HashMap<String, LayoutCoordinates>()
    var opening by mutableStateOf<Opening?>(null); private set
    internal var header by mutableStateOf<LayoutCoordinates?>(null, referentialEqualityPolicy())
    internal var headerCorner: Dp? = null // the header cover's own corner (0, or a round artist photo's)
    internal var openArt by mutableStateOf(false)
    internal var openShown by mutableStateOf(false) // landed: the header shows under the copy for a frame before it goes
    internal var headerFoot: (DrawScope.(Float) -> Unit)? = null // what lies on the header's cover (its melt into the page): the copy takes it on as it lands
    internal var headerArt by mutableStateOf(false) // the header's own picture is in: the copy can hand over with no gap
    internal val openT: Float get() = opening?.t?.value ?: 1f
    internal var over by mutableStateOf<Over?>(null)

    private fun rect(frame: LayoutCoordinates?, c: LayoutCoordinates?): Rect? =
        if (frame != null && c != null && frame.isAttached && c.isAttached) frame.localBoundingBoxOf(c, false) else null

    /** The mini player's cover in shell space, riding the row's drift. */
    internal fun miniRect(): Rect? = rect(rowFrame, mini)?.let { it.translate(0f, drift()) }

    internal fun miniHidden(id: String): Boolean = !landed && flightArt && flight?.keys?.contains(id) == true

    /** Play pressed under the header cover [from]: a copy flies into the mini player once it shows one of [keys]. */
    fun fly(from: LayoutCoordinates?, corner: Dp, art: String?, keys: Set<String>) {
        if (!enabled) return
        val r = rect(rowFrame, from)?.middle() ?: return
        landed = false
        flightArt = false
        copy = 1f; swap = 0f
        flight = Flight(art, r, corner, keys)
    }

    internal fun done() { landed = true; flight = null }

    /** A tile tapped on [r]'s origin: its cover grows into the header of [r], the page being pushed. */
    fun open(r: Route2.Collection) {
        val origin = r.origin
        if (!enabled || origin == null) return
        val key = Thread2.key(r.card.browseId, origin.page)
        val from = rect(rowFrame, tiles[key]) ?: return
        over = null; header = null; headerCorner = null; headerFoot = null; headerArt = false
        openArt = false
        openShown = false
        opening = Opening(key, r.key, r.card.art, from, origin.corner.dp)
    }

    /** Who draws [key]'s cover; null: it isn't on its way, so whoever has it. */
    internal fun draws(key: String): Thread2.Draws? = if (opening?.key == key) Thread2.draws(openArt, openShown) else null

    /** Whether the copy's overlay draws page [to]'s title and buttons, above the copy, instead of the page. */
    internal fun lifts(to: String) = opening?.to == to && over != null && Thread2.draws(openArt, openShown) != Thread2.Draws.Tile

    /** Where [c] is among the pages. */
    internal fun place(c: LayoutCoordinates): Offset? = rowFrame?.takeIf { it.isAttached && c.isAttached }?.localPositionOf(c, Offset.Zero)

    internal fun headerRect(): Rect? = rect(rowFrame, header)?.middle()

    internal fun opened() { opening = null; header = null; over = null }
}

/** The key of the page a composable sits on (Route2.key), for the thread keys. */
val LocalThreadPage = compositionLocalOf { "" }
val LocalCoverThread = staticCompositionLocalOf<CoverThread?> { null }

/** The system's "Remove animations": every movement becomes a fade. */
@Composable
internal fun reducedMotion(): Boolean {
    val ctx = LocalContext.current
    return remember { android.provider.Settings.Global.getFloat(ctx.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}

/** A tile's cover ([size], [corner]) that grows into [collection]'s page header when tapped. No [collection]: a plain cover. */
@Composable
fun TileArt(url: String?, collection: String?, size: Dp, corner: Dp, modifier: Modifier = Modifier) {
    val thread = LocalCoverThread.current
    if (collection == null || thread == null) return ArtImage(url, modifier.size(size), corner, size = size)
    val key = Thread2.key(collection, LocalThreadPage.current)
    DisposableEffect(thread, key) { onDispose { thread.tiles.remove(key) } }
    ArtImage(
        url, modifier.size(size).onPlaced { if (thread.tiles[key] !== it) thread.tiles[key] = it } // placement only: no position work per scroll frame
            .graphicsLayer { alpha = if (thread.draws(key) == Thread2.Draws.Copy) 0f else 1f },
        corner, size = size,
    )
}

/**
 * The page header's cover: the other end of the tile's thread when opened from one ([origin]). [foot] lies on it and runs on under it, at a
 * strength: it comes in with the flying cover. [onShape]: the picture's width ÷ height, once it's in.
 */
@Composable
fun HeaderArt(
    url: String?, collection: String, origin: Origin?, size: DpSize, corner: Dp, modifier: Modifier = Modifier,
    foot: (DrawScope.(Float) -> Unit)? = null, onShape: (Float) -> Unit = {},
) {
    val thread = LocalCoverThread.current
    val key = origin?.let { Thread2.key(collection, it.page) }
    // from the tap on, not only once the copy has its picture: the header never shows before the copy lands
    fun flying() = key != null && thread?.draws(key).let { it != null && it != Thread2.Draws.Header }
    val square = size.width == size.height
    ArtImage(
        url, modifier.size(size).onPlaced { if (key != null && thread?.opening?.key == key) { thread.header = it; thread.headerCorner = corner; thread.headerFoot = foot } }
            .drawWithContent { drawContent(); foot?.invoke(this, if (flying()) thread!!.openT else 1f) }
            // a wide photo's sides come in as the square cover lands on its middle
            .graphicsLayer { alpha = if (!flying()) 1f else if (square) 0f else (thread!!.openT * 2 - 1f).coerceIn(0f, 1f) },
        corner, size = maxOf(size.width, size.height), solid = true,
        onLoaded = { if (key != null && thread?.opening?.key == key) thread.headerArt = true; it.result.image.let { i -> if (i.height > 0) onShape(i.width / i.height.toFloat()) } },
    )
}

/** On a header's title and buttons, which may climb over its cover: while the copy flies [OpenOverlay] draws them above it, so nothing is hidden till it lands. */
@Composable
internal fun Modifier.overCopy(): Modifier {
    val thread = LocalCoverThread.current ?: return this
    val page = LocalThreadPage.current
    val layer = rememberGraphicsLayer()
    return onGloballyPositioned { if (thread.opening?.to == page) thread.over = Over(layer, it) }.drawWithContent {
        if (thread.opening?.to != page) drawContent()
        else { layer.record { this@drawWithContent.drawContent() }; if (!thread.lifts(page)) drawLayer(layer) }
    }
}

/** The mini player's cover: where the thread lands and leaves from; hidden while a Play flight carries it. */
fun Modifier.miniCover(thread: CoverThread?, id: String, corner: Dp? = null): Modifier = if (thread == null) this else
    onGloballyPositioned { thread.mini = it; thread.miniCorner = corner }.graphicsLayer { alpha = if (thread.miniHidden(id)) 0f else 1f }

/** Puts a picture laid out at [base] onto [r], clipped to [cornerPx] (scaled, so it stays one sharp image). */
private fun GraphicsLayerScope.carry(r: Rect, base: IntSize, cornerPx: Float) {
    transformOrigin = TransformOrigin(0f, 0f)
    translationX = r.left
    translationY = r.top
    scaleX = r.width / base.width
    scaleY = r.height / base.height
    shape = RoundedCornerShape(cornerPx / scaleX)
    clip = true
}

/**
 * The tile → header copy, drawn inside the pages (above them, under the title bar and the bottom row): it starts on
 * the tile and follows the header as the page slides in. [page]: the one shown; another than the flight's (Back, a tab): the flight is off.
 */
@Composable
internal fun OpenOverlay(thread: CoverThread, page: String) {
    val o = thread.opening ?: return
    if (o.to != page) { SideEffect { thread.opened() }; return }
    val hs = LocalConfiguration.current.screenWidthDp.dp
    val ctx = LocalContext.current
    LaunchedEffect(o) {
        // the page's field (its cover's foot colour) worked out during the flight, so the header lands on its own colour
        launch { runCatching { com.wetune.ui.CoverTone.foot(ctx, o.art) } }
        // no picture to carry (the tile's own isn't in): no flight, the header shows
        withTimeoutOrNull(COPY_WAIT_MS) { snapshotFlow { thread.openArt }.first { it } } ?: return@LaunchedEffect thread.opened()
        // the new page's header lays out on its first frame
        val ready = withTimeoutOrNull(LAND_WAIT_MS) { snapshotFlow { thread.header?.isAttached == true }.first { it } }
        if (ready != null) o.t.animateTo(1f, Motion2.glide())
        // the header's own picture in (it loads under the copy during the flight), then it shows under the copy, so the
        // copy never leaves a gap while the header draws
        withTimeoutOrNull(ART_WAIT_MS) { snapshotFlow { thread.headerArt }.first { it } }
        thread.openShown = true
        withFrameNanos { }; withFrameNanos { }
        thread.opened()
    }
    Box(
        Modifier.size(hs).graphicsLayer {
            if (!thread.openArt) { alpha = 0f; return@graphicsLayer }
            alpha = 1f
            thread.over // the page moved (its slide, a scroll): so does the copy
            val to = thread.headerRect() ?: o.from
            val r = Thread2.at(o.from, to, o.t.value)
            val side = hs.toPx().coerceAtLeast(1f).toInt()
            carry(r, IntSize(side, side), Thread2.corner(r.width, o.from.width, o.fromCorner.toPx(), to.width, (thread.headerCorner ?: 0.dp).toPx()))
        }.drawWithContent {
            drawContent()
            // the header's melt, growing in over the flight: the copy lands already blended into the page
            thread.headerFoot?.invoke(this, o.t.value)
        },
    ) {
        // the tile's own picture first, already decoded: the copy is there on the first frame
        val model = remember(o) { coil3.request.ImageRequest.Builder(ctx).data(o.art).placeholderMemoryCacheKey(o.art).build() }
        AsyncImage(model, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, onState = {
            if (it is AsyncImagePainter.State.Error) thread.opened() else if (it is AsyncImagePainter.State.Success || it.painter != null) thread.openArt = true
        })
    }
    Spacer(Modifier.fillMaxSize().drawBehind {
        val over = thread.over ?: return@drawBehind
        if (thread.lifts(o.to)) thread.place(over.at)?.let { translate(it.x, it.y) { drawLayer(over.layer) } }
    })
}

/** The Play flight's copy, drawn above the whole shell. */
@Composable
internal fun ThreadOverlay(thread: CoverThread) {
    if (!thread.enabled) return
    val d = LocalDensity.current
    val song = Playback.current
    val f = thread.flight ?: return
    LaunchedEffect(f) {
        // the first song may take a moment to become current (and the mini player to appear, if nothing was playing)
        val ready = withTimeoutOrNull(LAND_WAIT_MS) {
            snapshotFlow { Thread2.lands(Playback.current?.id, f.keys) && thread.mini?.isAttached == true }.first { it }
        }
        if (ready == null) return@LaunchedEffect thread.done()
        withFrameNanos { } // its first layout
        f.t.animateTo(1f, Motion2.glide())
        // landed: the copy fades from the collection's cover to the song's own (a playlist's differ), then the mini
        // player's identical cover shows under it and the copy goes; no picture of the song yet: the copy just fades
        if (thread.songArt) animate(0f, 1f, animationSpec = Motion2.fade()) { v, _ -> thread.swap = v }
        thread.landed = true
        if (thread.songArt) withFrameNanos { } else animate(1f, 0f, animationSpec = Motion2.fade()) { v, _ -> thread.copy = v }
        thread.done()
    }
    val base = IntSize(f.from.width.toInt().coerceAtLeast(1), f.from.height.toInt().coerceAtLeast(1))
    Box(
        Modifier.size(with(d) { base.width.toDp() }, with(d) { base.height.toDp() }).graphicsLayer {
            val to = thread.miniRect()
            if (to == null || !thread.flightArt || !Thread2.lands(Playback.current?.id, f.keys)) { alpha = 0f; return@graphicsLayer }
            alpha = thread.copy
            val t = f.t.value
            val r = Thread2.at(f.from, to, t)
            carry(r, base, Thread2.corner(r.width, f.from.width, f.fromCorner.toPx(), to.width, (thread.miniCorner ?: Shape2.cover((to.width / density).dp)).toPx()))
        },
    ) {
        AsyncImage(f.art, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, onState = { thread.flightArt = it is AsyncImagePainter.State.Success })
        // the song's own cover, loaded during the flight, fades in over the collection's on landing
        val songArt = song?.art?.takeIf { song.id in f.keys && it != f.art }
        LaunchedEffect(songArt) { if (songArt == null) thread.songArt = false }
        if (songArt != null) AsyncImage(
            songArt, null, Modifier.fillMaxSize().graphicsLayer { alpha = thread.swap }, contentScale = ContentScale.Crop,
            onState = { thread.songArt = it is AsyncImagePainter.State.Success },
        )
    }
}

private const val LAND_WAIT_MS = 3000L
private const val COPY_WAIT_MS = 100L // the copy's picture: the tile already shows it, so it's in memory
private const val ART_WAIT_MS = 600L // the header's picture, at most this long after landing (it's cached by then, nearly always)
/** The browse-id prefix for a playlist kept on this device (Library.playlists), opened as a collection page. */
internal const val LIB = "lib:"
