package com.wetune.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import com.wetune.appScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.pointerInput

/** The Now Playing layer's state, shared by the mini player (which opens it) and the layer itself. */
object NowPlaying {
    /** 0 = closed (mini player), 1 = open. Driven by open/close and by dragging. */
    val progress = Animatable(0f).apply { updateBounds(0f, 1f) } // a spring's overshoot stops at the ends

    enum class Panel { None, Lyrics, Audio, Queue }

    /** Which part of the controls sheet is open (spec §6): Lyrics / Audio grow the sheet, Queue goes full screen. */
    var panel by mutableStateOf(Panel.None)

    /** How far Now Playing travels between open and the mini player (px; upright: the lid's top), so a drag follows the finger 1:1. */
    var dragSpan = 0f


    /** With Music video cover on: the video showing (true) or the artwork (false), switched at the top of Now Playing. */
    var videoOn by mutableStateOf(true)
    /** The song whose music video was found (the Cover / Video switch shows only for it). */
    var videoFor by mutableStateOf<String?>(null)
    /** The song whose Canvases were looked up and which it has: (id, (Spotify, Apple)); the switch gets a segment for each. */
    var videoKinds by mutableStateOf<Pair<String, Pair<Boolean, Boolean>>?>(null)

    /** Immersive view: the Canvas fills the screen over compact controls. Tapping a playing Canvas goes in and out. */
    var immersive by mutableStateOf(false)
    /** The song the user tapped out of immersive view on: the auto option leaves that song out (any other goes in). */
    var immersiveAutoFor: String? = null

    val isOpen: Boolean get() = progress.targetValue > 0.5f

    /** A composition scope (set by Root): animations need its frame clock; a plain app scope crashes them. */
    var scope: kotlinx.coroutines.CoroutineScope = appScope

    /** [velocity]: progress per second to start the spring with (a release's), so it carries on without a hitch. */
    fun open(velocity: Float = 0f) = scope.launch { progress.animateTo(1f, spring(0.9f, 380f), initialVelocity = velocity) }

    fun close(velocity: Float = 0f) = scope.launch {
        // a page up (Lyrics, Queue, Audio): it folds down to Home's lid instead
        if (page.value > 0f) { foldHome(); return@launch }
        progress.animateTo(0f, spring(1f, 450f), initialVelocity = velocity)
        panel = Panel.None
    }

    // Upright, Lyrics / Queue / Audio are pages with the lid on top (PageRoom.kt); sideways they stay panels ([panel]).
    /** Held by the layer: true sideways, where the panels stay. */
    var wide = false
    /** 0 = Now Playing … 1 = a page up (the cover, title and play glided into the lid at the top, as into the mini player). */
    val page = Animatable(0f).apply { updateBounds(0f, 1f) }
    /** 0 … 1: the page folding down until its lid is Home's (then everything snaps to rest). */
    val fold = Animatable(0f).apply { updateBounds(0f, 1f) }
    /** The page shown: 0 Lyrics, 1 Audio, 2 Queue ([Pages.ALL]). */
    var pageIndex by androidx.compose.runtime.mutableIntStateOf(0)
    /** The lid's tools button: the page's tool tray in place of the tabs. */
    var tray by mutableStateOf(false)
    /** Px the page's lid drag runs over (the container's travel), so it follows the finger 1:1; set by PageRoom. */
    var pageSpan = 1f

    /** How far the tabs' row (and the navbar) sit toward Now Playing: open, less the fold back to Home. */
    val roomP: Float get() = progress.value * (1f - fold.value)

    fun openPage(i: Int) {
        if (pageIndex != i) tray = false
        pageIndex = i
        scope.launch { if (progress.value < 1f) progress.snapTo(1f); page.animateTo(1f, spring(1f, 450f)) }
    }

    /** Page → Now Playing: the mini player opening, mirrored to the top (the same spring as [open]). */
    fun closePage(velocity: Float = 0f) = scope.launch { tray = false; page.animateTo(0f, spring(0.9f, 380f), initialVelocity = velocity) }

    /** Page → Home: the page folds down and its top edge becomes Home's lid. */
    suspend fun foldHome() {
        tray = false
        fold.animateTo(1f, spring(1f, 450f))
        progress.snapTo(0f); page.snapTo(0f); fold.snapTo(0f); panel = Panel.None
    }

    fun toHome() { scope.launch { foldHome() } }

    /** The page's lid dragged by [dy] px (down = positive closes it toward Now Playing). */
    fun pageDrag(dy: Float) = scope.launch { page.snapTo((page.value - dy / pageSpan.coerceAtLeast(1f)).coerceIn(0f, 1f)) }

    /** Lid released at [velocity] px/s (down = positive): back up, or on to Now Playing (the same fling rule as Home's). */
    fun pageSettle(velocity: Float) {
        val v = -velocity / pageSpan.coerceAtLeast(1f)
        if (Parallax.opens(velocity, page.value)) scope.launch { page.animateTo(1f, spring(1f, 450f), initialVelocity = v) } else closePage(v)
    }

    /** Finger moved by [dy] px on a layer [height] px tall (up = negative opens). */
    fun drag(dy: Float, height: Float) = scope.launch { progress.snapTo((progress.value - dy / height).coerceIn(0f, 1f)) }

    /** Finger lifted: finish toward the nearer end, or the way it was flung. [velocity] in px/s, up = negative; [span]: the drag's px per unit. */
    fun settle(velocity: Float, span: Float = dragSpan) {
        val v = -velocity / span.coerceAtLeast(1f)
        if (Parallax.opens(velocity, progress.value)) open(v) else close(v)
    }

    // The Lyrics, Audio and Queue buttons: each opens its panel and closes it again; tapping the cover
    // (or Back) closes Audio.
    /** The Lyrics button always means full-screen lyrics; the sheet's own lyrics are the inline ones (Settings). */
    fun tapLyrics() = tap(Panel.Lyrics)

    fun tapQueue() = tap(Panel.Queue)

    fun tapAudio() = tap(Panel.Audio)

    /** Upright: open [p]'s page; sideways: toggle its panel. */
    private fun tap(p: Panel) { if (wide) panel = if (panel == p) Panel.None else p else openPage(Pages.pageOf(p)) }

    /** Back from inside Now Playing: tray → page → Now Playing (or an open panel → closed) → the mini player. */
    fun back() {
        when (Pages.backStep(tray, page.value, panel)) {
            Pages.BackStep.Tray -> tray = false
            Pages.BackStep.Page -> closePage()
            Pages.BackStep.Panel -> panel = Panel.None
            Pages.BackStep.Close -> close()
        }
    }

}

/** The pages' pure rules (no state), for NowPlaying and its tests. */
object Pages {
    enum class BackStep { Tray, Page, Panel, Close }

    /** What Back undoes first: the tray, then the page, then a sideways panel, then Now Playing itself. */
    fun backStep(tray: Boolean, page: Float, panel: NowPlaying.Panel): BackStep = when {
        page > 0f && tray -> BackStep.Tray
        page > 0f -> BackStep.Page
        panel != NowPlaying.Panel.None -> BackStep.Panel
        else -> BackStep.Close
    }

    /** The pages, in tab order. */
    val ALL = listOf(NowPlaying.Panel.Lyrics, NowPlaying.Panel.Audio, NowPlaying.Panel.Queue)
    val LABELS = listOf("Lyrics", "Audio", "Queue")
    fun pageOf(p: NowPlaying.Panel): Int = ALL.indexOf(p).coerceAtLeast(0)
    fun panelOf(i: Int): NowPlaying.Panel = ALL[i.coerceIn(0, ALL.lastIndex)]
}

/**
 * Customize's live preview of the player ([PlayerPreview]): the panel it shows open (None: Now Playing) and whether it's in
 * immersive view. Provided only there; null in the real player, which reads [NowPlaying] instead.
 */
@androidx.compose.runtime.Immutable
class PreviewOf(val panel: NowPlaying.Panel, val immersive: Boolean)
val LocalPlayerPreview = androidx.compose.runtime.staticCompositionLocalOf<PreviewOf?> { null }

/** The panel open: the preview's own inside Customize's preview, else the real player's. */
val shownPanel: NowPlaying.Panel @androidx.compose.runtime.Composable get() = LocalPlayerPreview.current?.panel ?: NowPlaying.panel

/** Vertical drag that opens / closes Now Playing, following the finger and settling by fling velocity. [heightPx]: the
 *  drag's span until Now Playing has measured its own ([NowPlaying.dragSpan]). */
fun androidx.compose.ui.Modifier.sheetDrag(heightPx: Float): androidx.compose.ui.Modifier = pointerInput(heightPx) {
    val tracker = androidx.compose.ui.input.pointer.util.VelocityTracker()
    var travelled = 0f // the layer moves under the finger, so track distance dragged, not the position in the layer
    fun span() = NowPlaying.dragSpan.takeIf { it > 1f } ?: heightPx
    detectVerticalDragGestures(
        onDragStart = { tracker.resetTracking(); travelled = 0f },
        onDragEnd = { NowPlaying.settle(tracker.calculateVelocity().y, span()) },
        onDragCancel = { NowPlaying.settle(0f, span()) },
        onVerticalDrag = { change, dy ->
            change.consume()
            travelled += dy
            tracker.addPosition(change.uptimeMillis, androidx.compose.ui.geometry.Offset(0f, travelled))
            NowPlaying.drag(dy, span())
        },
    )
}

/**
 * Motion B, Parallax (upright): the tabs' row sits above Now Playing. Opening, Now Playing rises 1:1 with the finger
 * from the lid (the mini player, its own top edge) by [span] px; the row drifts up at [ROW]× and dims; the navbar rides
 * the lid, so it leaves through the top with it. p: 0 closed … 1 open.
 */
object Parallax {
    const val ROW = 0.3f
    const val DIM = 0.5f
    /** A release faster than this (px/s) goes the way it was flung. */
    const val FLING = 800f
    /** Now Playing's offset down the screen. */
    fun room(span: Float, p: Float) = span * (1f - p)
    /** The row's (pages and navbar) offset. */
    fun row(span: Float, p: Float) = -ROW * span * p
    /** The navbar's offset on top of the row's: together it moves with the lid. */
    fun dock(span: Float, p: Float) = -(1f - ROW) * span * p
    /** Now Playing's own parts (no counterpart on the lid) fade in late: 0 until 55 %, 1 at open. */
    fun fadeIn(p: Float) = ((p - 0.55f) / 0.45f).coerceIn(0f, 1f)
    /** A release at [velocity] px/s (up = negative) from [p]: true opens. */
    fun opens(velocity: Float, p: Float) = velocity < -FLING || (velocity < FLING && p > 0.5f)

    // Now Playing → page, over the page's progress c (0 Now Playing … 1 the page up): the mini player's close mirrored
    // to the top. The cover, title and play glide up into the page's lid (Now Playing's own nodes, the effective
    // progress [shared] of them); Now Playing's own parts fade as they do toward the mini player (gone by 45 %).
    /** Now Playing's effective open progress with a page coming up: [p] less the page's [c]. */
    fun shared(p: Float, c: Float) = p * (1f - c)
    /** The page's own lid takes over from the gliding nodes in the last 10 %. */
    fun lidParts(c: Float) = part(c, 0.9f, 1f)
    /** The lid's button that has no counterpart in Now Playing (tools) fades in as the mini player's does: from 60 %. */
    fun lidButton(c: Float) = part(c, 0.6f, 1f)
    /** The page's content (tabs, pages) fades in from 30 % … */
    fun content(c: Float) = part(c, 0.3f, 1f)
    /** … rising this many dp into place. */
    fun contentRise(c: Float) = 24f * (1f - content(c))
    private fun part(v: Float, from: Float, to: Float) = ((v - from) / (to - from)).coerceIn(0f, 1f)
}
