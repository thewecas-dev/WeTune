package com.wetune.ui2.kit

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.wetune.Downloads
import com.wetune.Library
import com.wetune.Playback
import com.wetune.appScope
import com.wetune.sources.Card
import com.wetune.sources.Track
import com.wetune.ui2.*
import com.wetune.youtube.InnerTube
import com.wetune.youtube.Sync
import com.wetune.youtube.YouTube
import kotlinx.coroutines.Dispatchers
import com.wetune.ui2.standby.Standby2
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Sheet sizes the Blocks board fixes (rule 16). */
internal object SheetDims {
    val HANDLE_W = 36.dp
    val HANDLE_H = 4.dp
    val HEADER_ART = 96.dp // the big cover on the song and page sheets
    val MAX = 0.9f // of the screen height
    val EDGE = 8.dp // the floating sheet's gap to the screen edges
    val INSET = 16.dp // the sheet's one inset: its edge to the header cover, to the cards, and the handle band on top
    val GAP = 12.dp // the one gap between a sheet's groups: header, quick actions, each card
    val ACTION = 52.dp // a quick action circle
    const val FROST_DIM = 0.7f // the page colour over a frosted sheet: secondary ink keeps 4.5:1 even over a white page (tested)

    /** The sheet floats [EDGE] in, so its corner is the screen's, concentric. */
    fun corner(screen: Dp): Dp = Shape2.concentric(screen, EDGE)

    /** Everything [INSET] in from the sheet's edge (header cover, cards) takes the sheet's corner minus the inset: concentric. */
    fun inner(screen: Dp): Dp = Shape2.concentric(corner(screen), INSET)

}

/** When a let-go drag closes the sheet: pulled past a third of its height, or flung down fast. Pure, so it's tested. */
object SheetDrag {
    const val FRACTION = 1f / 3f
    const val FLING_DP_S = 1200f
    fun closes(dragPx: Float, heightPx: Float, velocityPxS: Float, density: Float): Boolean =
        dragPx > heightPx * FRACTION || velocityPxS > FLING_DP_S * density
}

/** One step of a sheet's content. */
typealias SheetStep = @Composable SheetScope.() -> Unit

class SheetScope(val sheets: Sheets) {
    /** Slides [step] in from the right inside the same sheet (Back slides it out). */
    fun push(step: SheetStep) { sheets.stack = sheets.stack + listOf(Step(step)) }
    fun pop() { if (sheets.stack.size > 1) sheets.stack = sheets.stack.dropLast(1) else sheets.hide() }
    fun close() = sheets.hide()

    /** The way a sheet opens a full page: it closes and [open] pushes the page; Back from that page brings the sheet back as it is now ([Nav2]). */
    fun openPage(open: () -> Unit) { val from = sheets.held(); close(); sheets.opening(from, open) }

    /** The sheet's picture: [art], the song or collection it's about (glowing at its top; no colour since 2026-12-11). */
    @Composable
    fun tintFrom(art: String?) {
        LaunchedEffect(art) { sheets.art = art }
    }
}

/** What a piece of UI's saveable state (scroll positions…) was when it last left the screen ([Keep]). */
class Kept { internal var saved: Map<String, List<Any?>>? = null }

/** [content] comes back with the saveable state it left with, for as long as someone holds on to [kept]. In memory only. */
@Composable
fun Keep(kept: Kept, content: @Composable () -> Unit) {
    val registry = remember(kept) { SaveableStateRegistry(kept.saved) { true } }
    CompositionLocalProvider(LocalSaveableStateRegistry provides registry, content = content)
    DisposableEffect(kept) { onDispose { kept.saved = registry.performSave() } } // after the content: it's disposed first, while the content's state is still there
}

/** One open step of a sheet and where it was scrolled. */
internal class Step(val content: SheetStep) { val kept = Kept() }

/**
 * A sheet as it stood when a page was opened from it. [valid]: its subject still exists; [place] goes back to what was
 * under it when that isn't the page row (Now Playing), false when it can't; [era]: see [Sheets.era].
 */
class HeldSheet internal constructor(
    internal val stack: List<Step>, internal val tint: Color?, internal val art: String?, internal val ownArt: Boolean, internal val full: Boolean,
    internal val valid: () -> Boolean, internal val place: (() -> Boolean)?, internal val era: Int,
)

/** One sheet at a time: showing a new one replaces the old. */
class Sheets {
    internal var stack by mutableStateOf<List<Step>>(emptyList())
    var isOpen by mutableStateOf(false); private set
    /** It opens by [restore]: uncovered in place, no rise. */
    internal var returning = false; private set
    private var valid: () -> Boolean = { true }
    /** What's under a sheet now, if it isn't the page row: how to get back to it (the shell sets it). */
    internal var place: () -> (() -> Boolean)? = { null }
    /** The sheet whose page is being pushed, read by [Nav2.push]. */
    internal var opener: HeldSheet? = null; private set
    /** Bumped when the user goes elsewhere: a sheet held before that is stale. */
    internal var era = 0
    /** The sheet's colour (the subject's page tint), null = the plain frost. */
    var tint by mutableStateOf<Color?>(null)
    /** The subject's picture (song cover, album / playlist cover, artist photo), blurred behind the sheet; null = the song playing. */
    var art by mutableStateOf<String?>(null)
    /** [art] is the sheet's own picture even when null (the You sheet: your photo, else the neutral frost, never the song's). */
    var ownArt by mutableStateOf(false)
    /** Only the You sheet: it may grow to the full screen height (every other sheet stops at [SheetDims.MAX]). */
    var full by mutableStateOf(false)
    /** [valid]: whether its subject still exists, asked before Back brings it back from a page it opened. */
    fun show(valid: () -> Boolean = { true }, step: SheetStep) {
        stack = listOf(Step(step)); tint = null; art = null; ownArt = false; full = false
        this.valid = valid; returning = false; isOpen = true
    }
    fun hide() { isOpen = false }

    /** The open sheet, to come back to; null when none is. */
    internal fun held(): HeldSheet? = if (!isOpen) null else HeldSheet(stack, tint, art, ownArt, full, valid, place(), era)

    /** Runs [open]; a page it pushes was opened from the sheet [from]. */
    internal fun opening(from: HeldSheet?, open: () -> Unit) { opener = from; try { open() } finally { opener = null } }

    /** Back from the page [h] opened: the sheet is there again, unless another one is, its subject is gone or its place can't be. */
    internal fun restore(h: HeldSheet) {
        if (isOpen || !h.valid() || h.place?.invoke() == false) return
        stack = h.stack; tint = h.tint; art = h.art; ownArt = h.ownArt; full = h.full
        valid = h.valid; returning = true; isOpen = true
    }
}

val LocalSheets = staticCompositionLocalOf<Sheets?> { null }

/** Opens an album / playlist / artist page (the shell's), for Go to album / artist in the song sheet. */
val LocalOpenCard = staticCompositionLocalOf<(Card) -> Unit> { {} }

/** The Undo toast's content: [undo] null = a plain note. */
class Toast2(val msg: String, val undo: (() -> Unit)?, val at: Long = 0L) {
    /** The message's hand-drawn icon, if it has one. */
    val icon: Ic2? get() = ToastIcon.of(msg)
}

/**
 * Small actions skip confirmation and offer Undo (Blocks rule 15). One at a time; a new one replaces it. The app's one
 * in-app message: the old helper (com.wetune.toast) comes here too while the new shell hosts it, so an action never
 * shows two. The same message again within [SAME_MS] is the same action told twice: kept once (one with Undo wins).
 */
class Toasts {
    var current by mutableStateOf<Toast2?>(null); private set
    internal var hosted = false
    /** How far up from the screen's foot the open page has controls of its own: a message stays above them (the share page's two buttons). */
    var clear by mutableStateOf(0.dp)
    fun show(msg: String, undo: (() -> Unit)? = null) {
        if (!hosted) return com.wetune.toast(msg)
        val now = android.os.SystemClock.uptimeMillis()
        val was = current
        if (Toasts.repeat(was?.msg, was?.at ?: 0L, msg, now) && (undo == null || was?.undo != null)) return
        current = Toast2(msg, undo, now)
    }
    fun dismiss(t: Toast2) { if (current === t) current = null }

    companion object {
        const val SHOW_MS = 2000L // a plain message
        const val UNDO_MS = 4000L // with Undo: time to reach it
        const val SAME_MS = 1500L

        /** The hosted toasts (the new shell's), for the old helper; null outside it. */
        @Volatile internal var active: Toasts? = null

        /** [msg] at [now] repeats [last] shown at [lastAt]. Pure, so it's tested. */
        fun repeat(last: String?, lastAt: Long, msg: String, now: Long) = last == msg && now - lastAt < SAME_MS
    }
}

/** A message's icon by what it says (the hand-drawn set). Pure, so it's tested. */
object ToastIcon {
    fun of(msg: String): Ic2? = when {
        msg.startsWith("Plays next") -> Icons2.PlayNext
        msg.startsWith("Added to queue") -> Icons2.AddToQueue
        msg.startsWith("Liked") || msg.startsWith("Added to Liked") -> Icons2.HeartOn
        msg.startsWith("Saved preset") || msg.startsWith("Updated preset") -> Icons2.Equalizer
        msg.startsWith("Added to") || msg.startsWith("Made ") -> Icons2.AddToPlaylist
        msg.startsWith("Removed") || msg.contains("removed") -> Icons2.Trash
        msg == com.wetune.Translate.ENGLISH || com.wetune.Gemini.Problem.entries.any { it.say == msg } -> Icons2.Translate
        msg.startsWith("Download") -> Icons2.Download
        else -> null
    }
}

/** Without a host (outside the new shell) toasts fall back to the system toast. */
val LocalToasts = staticCompositionLocalOf { Toasts() }

/**
 * Hosts sheets above [content]: the background dims to 50%, and the sheet rises from the bottom as a floating pane of
 * frost (a blur of [content] + the frost tint, the navbar's material), 8 in from the screen's edges with the screen's
 * concentric corner all round. A sheet about something with art ([SheetScope.tintFrom]) takes its colour: the cover's
 * page tint glows from the top into the frost. Drags down to close, Back pops a step or closes. Steps slide sideways.
 */
@Composable
fun SheetHost(sheets: Sheets, toasts: Toasts, modifier: Modifier = Modifier, dark: Boolean? = null, content: @Composable () -> Unit) {
    val c = T2.c
    val screen = LocalScreenCorner.current
    val density = LocalDensity.current
    val shown = remember { Animatable(0f) }
    val drag = remember { Animatable(0f) }
    var height by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val bd = rememberBackdrop()
    val seen = remember { Animatable(1f) }
    LaunchedEffect(sheets.isOpen) {
        if (sheets.isOpen && sheets.returning && shown.value == 0f) {
            // Back from a page it opened: it was there all along. It fades in where it stands exactly as that page fades away
            // ([pageMove]), so the page seems to uncover it; its frost follows the page until it's gone
            drag.snapTo(0f); seen.snapTo(0f); shown.snapTo(1f)
            launch { withTimeoutOrNull(UNCOVER_MS) { while (true) withFrameNanos { bd.tick += 1f } } }
            seen.animateTo(1f, Motion2.fade())
        } else if (sheets.isOpen) { drag.snapTo(0f); seen.snapTo(1f); shown.animateTo(1f, Motion2.glide()) }
        else { shown.animateTo(0f, Motion2.glide()); sheets.stack = emptyList(); sheets.tint = null; sheets.art = null; sheets.ownArt = false; sheets.full = false; drag.snapTo(0f) }
    }
    val sheetScope = remember(sheets) { SheetScope(sheets) }
    BackHandler(sheets.isOpen) { sheetScope.pop() }
    CompositionLocalProvider(LocalSheets provides sheets, LocalToasts provides toasts) {
        BoxWithConstraints(modifier.fillMaxSize()) {
            val maxH = maxHeight * SheetDims.MAX
            // what the sheet's frost looks through: the whole screen under it, Now Playing included
            Box(Modifier.fillMaxSize().backdropSource(bd)) { content() }
            // [dark]: a sheet over a page that is always dark (the collection pages) is dark too
            if (sheets.stack.isNotEmpty()) Theme2(dark = dark) {
                val c = T2.c
                Box(
                    Modifier.fillMaxSize().graphicsLayer { alpha = shown.value * seen.value }.background(Color.Black.copy(alpha = Alpha2.DIM))
                        .pointerInput(Unit) { detectTapGestures { sheets.hide() } },
                )
                val corner = SheetDims.corner(screen)
                // the sheet itself takes its subject's cover colours as a gradient ([SheetGlow]; a sheet about nothing in
                // particular takes the song playing). The ITEMS inside (cards,
                // rows, quick actions) are the neutral frost (2026-12-11, the user: "remove the tint" meant the items, not the sheet)
                val subject = if (sheets.ownArt) sheets.art else sheets.art ?: Playback.current?.art
                val subjectTint = rememberPageTint(subject)
                val outer = LocalFrostTint.current
                val fill by rememberUpdatedState(sheets.tint ?: subjectTint ?: if (sheets.ownArt) null else outer())
                val sheetTint = remember { { fill } }
                val frosted = com.wetune.Settings.frostSheets && Glass2.FROST // Look › Bottom sheet background
                val frost = if (frosted) rememberFrost(Glass2.SHEET_BLUR) else null
                CompositionLocalProvider(LocalFrostTint provides sheetTint) { Box(
                    Modifier.align(Alignment.BottomCenter).statusBarsPadding().navigationBarsPadding().imePadding() // every sheet stays above its keyboard
                        .padding(start = SheetDims.EDGE, end = SheetDims.EDGE, bottom = SheetDims.EDGE)
                        .fillMaxWidth().heightIn(max = if (sheets.full) maxHeight else maxH).onSizeChanged { height = it.height }
                        .graphicsLayer { translationY = (1f - shown.value) * (height + 64.dp.toPx()) + drag.value; alpha = seen.value }
                        .glass(bd, corner, frost = frost)
                        .pointerInput(Unit) { detectTapGestures { } } // taps on the sheet don't reach the dim
                ) {
                    // Frosted: the glass under it shows through, tinted by [fill], with a dim for the ink
                    if (frosted) Box(Modifier.matchParentSize().clip(Shape2.rounded(corner)).background(c.bg.copy(alpha = SheetDims.FROST_DIM)))
                    else SheetGlow(subject, corner, fill)
                    CompositionLocalProvider(LocalFrostTint provides NoTint, LocalColors2 provides remember(c) { c.inSheet() }) { Column(Modifier.padding(bottom = SheetDims.INSET)) {
                    // the handle sits centred in the top INSET band, so content starts INSET down, as it sits INSET in;
                    // the band drags the sheet; the list inside keeps its own scroll
                    Box(
                        Modifier.fillMaxWidth().height(SheetDims.INSET).pointerInput(Unit) {
                            val v = VelocityTracker()
                            detectVerticalDragGestures(
                                onDragEnd = {
                                    val fling = v.calculateVelocity().y
                                    v.resetTracking()
                                    scope.launch {
                                        if (SheetDrag.closes(drag.value, height.toFloat(), fling, density.density)) sheets.hide()
                                        else drag.animateTo(0f, Motion2.glide())
                                    }
                                },
                            ) { ch, d -> v.addPosition(ch.uptimeMillis, ch.position); ch.consume(); scope.launch { drag.snapTo((drag.value + d).coerceAtLeast(0f)) } }
                        },
                        contentAlignment = Alignment.Center,
                    ) { Box(Modifier.size(SheetDims.HANDLE_W, SheetDims.HANDLE_H).background(c.text3, Shape2.rounded(SheetDims.HANDLE_H / 2))) }
                    AnimatedContent(
                        sheets.stack, label = "step",
                        transitionSpec = {
                            val forward = targetState.size >= initialState.size
                            (slideInHorizontally(Motion2.glide()) { if (forward) it else -it } + fadeIn(Motion2.fade()))
                                .togetherWith(slideOutHorizontally(Motion2.glide()) { if (forward) -it else it } + fadeOut(Motion2.fade()))
                        },
                    ) { s -> s.lastOrNull()?.let { step -> Keep(step.kept) { Column { step.content(sheetScope) } } } }
                } } } }
            }
            ToastHost(toasts, Modifier.align(Alignment.BottomCenter), bd)
        }
    }
}

/**
 * The app's one message (2026-12-11, the user): a frosted capsule in the cover's tint (the navbar's glass, [bd]),
 * floating just above the bottom row, never over it; 2 s, or 4 s with Undo.
 */
@Composable
fun ToastHost(toasts: Toasts, modifier: Modifier = Modifier, bd: Backdrop? = null) {
    DisposableEffect(toasts) { toasts.hosted = true; Toasts.active = toasts; onDispose { toasts.hosted = false; if (Toasts.active === toasts) Toasts.active = null } }
    ToastView(toasts, modifier, bd)
}

/** [ToastHost]'s message alone, for a layer that covers the host. */
@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
internal fun ToastView(toasts: Toasts, modifier: Modifier = Modifier, bd: Backdrop? = null) {
    val t = toasts.current
    LaunchedEffect(t) { if (t != null) { delay(if (t.undo != null) Toasts.UNDO_MS else Toasts.SHOW_MS); toasts.dismiss(t) } }
    // the bottom row's top, as Shell lays it out
    val nav = WindowInsets.systemBarsIgnoringVisibility.asPaddingValues().calculateBottomPadding()
    val bottom = maxOf((if (nav > 32.dp) nav else Space2.gutter) + BarGeometry.height(com.wetune.ui2.compactNavbar(), Playback.current != null).dp, toasts.clear) + Space2.xs // + the toast's own clear band above and below its capsule
    AnimatedVisibility(
        t != null, modifier.padding(start = Space2.gutter, end = Space2.gutter, bottom = bottom),
        enter = slideInVertically(Motion2.glide()) { it / 2 } + fadeIn(Motion2.fade()), exit = fadeOut(Motion2.fade()),
    ) {
        var last by remember { mutableStateOf(t) }
        if (t != null) last = t
        last?.let { UndoToast(it.msg, it.undo?.let { u -> { u(); toasts.dismiss(it) } }, ic = it.icon, bd = bd) }
    }
}

@Composable
fun UndoToast(msg: String, onUndo: (() -> Unit)?, modifier: Modifier = Modifier, ic: Ic2? = null, bd: Backdrop? = null) {
    val c = T2.c
    val h = Space2.xl + Space2.s // the visible capsule (2026-12-24, the user: smaller and thinner)
    // the row stays a touch target tall so Undo keeps its 48 dp hit area; the glass is only the middle [h]
    Box(modifier, contentAlignment = Alignment.CenterStart) {
        Spacer(Modifier.matchParentSize().padding(vertical = (Space2.touch - h) / 2).then(if (bd != null) Modifier.glass(bd, h / 2) else Modifier.frostButton(Shape2.capsule)))
        Row(
            Modifier.height(Space2.touch).padding(start = Space2.m, end = if (onUndo != null) Space2.xs else Space2.m),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space2.s),
        ) {
            if (ic != null) Icon2(ic, c.text, Ctl.TINY)
            BasicText(msg, Modifier.weight(1f, fill = false), style = Type2.secondary.copy(color = c.text), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (onUndo != null) TextButton2("Undo", onClick = onUndo)
        }
    }
}

/**
 * A sheet's header (song and page sheets): the big cover (the sixth rule), the title in Title, and a quiet line under
 * it. [round]: an artist's photo. The cover sits [SheetDims.INSET] in from the sheet's top and side, its corner concentric.
 */
@Composable
fun SheetHeader(art: String?, title: String, sub: String, round: Boolean = false) {
    val c = T2.c
    val s = SheetDims.HEADER_ART
    Row(Modifier.padding(horizontal = SheetDims.INSET), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space2.gutter)) {
        ArtImage(art, Modifier.size(s), if (round) s / 2 else SheetDims.inner(LocalScreenCorner.current), size = s)
        Column(Modifier.weight(1f)) {
            BasicText(title, style = Type2.title.copy(color = c.text), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (sub.isNotBlank()) BasicText(sub, style = Type2.secondary.copy(color = c.text2), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The song sheet's header: the big cover, title, artist · album. */
@Composable
fun SongSheetHeader(t: Track) = SheetHeader(t.art, t.title, listOf(t.artist, t.album).filter { it.isNotBlank() }.joinToString(" · "))

/** A sheet's rows, scrolling when the screen is too short for them all (never round a list that scrolls itself). */
@Composable
fun SheetRows(content: @Composable ColumnScope.() -> Unit) = Column(Modifier.verticalScroll(rememberScrollState()), content = content)

/** A row of quick actions under a sheet's header: frosted circles with a caption, spread evenly. */
@Composable
fun QuickActions(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth().padding(start = SheetDims.INSET, end = SheetDims.INSET, top = SheetDims.GAP), horizontalArrangement = Arrangement.SpaceEvenly, content = content)

/** One quick action: a [SheetDims.ACTION] circle in the fill, its icon, and a caption under it. [on]: the icon in [onInk]. */
@Composable
fun RowScope.QuickAction(ic: Ic2, label: String, on: Boolean = false, onInk: Color = T2.c.text, enabled: Boolean = true, onClick: () -> Unit) {
    val c = T2.c
    val source = remember { MutableInteractionSource() }
    val s = pressScale(pressedOf(source, null))
    Column(
        Modifier.weight(1f, fill = false).width(SheetDims.ACTION + Space2.l).graphicsLayer { scaleX = s; scaleY = s; alpha = if (enabled) 1f else Alpha2.DISABLED }.tap(source, label, enabled, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space2.xs),
    ) {
        Box(Modifier.size(SheetDims.ACTION).frostButton(Shape2.capsule, pressedOf(source, null)), contentAlignment = Alignment.Center) { Icon2(ic, if (on) onInk else c.text, Ctl.SMALL) }
        BasicText(label, style = Type2.caption.copy(color = c.text2, textAlign = androidx.compose.ui.text.style.TextAlign.Center), maxLines = 2)
    }
}

/**
 * Rows grouped in a frosted card inside the sheet: [SheetDims.INSET] in from the sheet's sides, its corner the sheet's
 * minus that inset (concentric, the same as the header cover), [SheetDims.GAP] above it from whatever comes before.
 */
@Composable
fun SheetGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val r = SheetDims.inner(LocalScreenCorner.current)
    Column(modifier.padding(start = SheetDims.INSET, end = SheetDims.INSET, top = SheetDims.GAP).fillMaxWidth().frostButton(Shape2.rounded(r)).clip(Shape2.rounded(r)).padding(vertical = Space2.xs), content = content)
}

/**
 * Long-press or ⋯ on a song: the sheet takes the song's colour; the big cover, title and artist; four quick actions
 * (Play next, Add to queue, Like, Share); then grouped rows. Hooks: Playback.playNext / enqueue, Library.toggleLike,
 * Downloads, YouTube.links (album / artist pages, opened with [open]), ui.share. [onRemove]: the red last row, labelled
 * [removeLabel] ("Remove from playlist" inside your playlist, "Remove from queue" in the queue). [sleep]: the Sleep timer row (Now Playing's ⋯).
 */
@Composable
fun SheetScope.SongSheet(t: Track, open: (Card) -> Unit, onRemove: (() -> Unit)? = null, removeLabel: String = "Remove from playlist", sleep: Boolean = false) {
    val c = T2.c
    val toasts = LocalToasts.current
    val ctx = LocalContext.current
    val openRoom = com.wetune.ui2.LocalOpenRoom.current
    fun act(f: () -> Unit): () -> Unit = { f(); close() }
    tintFrom(t.art)
    SongSheetHeader(t)
    val liked = Library.isLiked(t)
    QuickActions {
        QuickAction(Icons2.PlayNext, "Play next", onClick = act { Playback.playNext(t); toasts.show("Plays next") })
        QuickAction(Icons2.AddToQueue, "Add to queue", onClick = act { Playback.enqueue(t); toasts.show("Added to queue") })
        QuickAction(if (liked) Icons2.HeartOn else Icons2.Heart, if (liked) "Liked" else "Like", on = liked, onInk = c.liked, onClick = act {
            Library.toggleLike(t)
            if (liked) toasts.show("Removed from Liked") { Library.toggleLike(t) }
        })
        QuickAction(Icons2.Share, "Share", onClick = act { com.wetune.ui.share(ctx, t) })
    }
    SheetRows {
    SheetGroup {
        if (t.source == "yt") MenuRow2(Icons2.Radio, "Start radio", onClick = act { Playback.startRadio(t) })
        MenuRow2(Icons2.AddToPlaylist, "Add to playlist") { push { AddToPlaylistStep(t) } }
        if (t.source != "local") when (downloadState(t)) {
            DownloadState.Done -> MenuRow2(Icons2.RemoveDownload, "Remove download", onClick = act { Downloads.delete(t); toasts.show("Download removed") { Downloads.download(t) } })
            DownloadState.Downloading -> MenuRow2(Icons2.Download, "Downloading…", enabled = false) {}
            DownloadState.None -> MenuRow2(Icons2.Download, "Download", onClick = act { Downloads.download(t) })
        }
    }
    if (t.source == "yt") SheetGroup {
        MenuRow2(Icons2.Album, "Go to album", t.album.ifBlank { null }, onClick = act { goTo(t, "Album", open, toasts) })
        MenuRow2(Icons2.Artist, "Go to artist", onClick = act { goTo(t, "Artist", open, toasts) })
    }
    val standby = Standby2.inMenu(t.id, Playback.current?.id)
    if (sleep || standby) SheetGroup {
        if (sleep) SleepRow()
        if (standby) MenuRow2(Icons2.Standby, "Standby mode") { Standby2.enterFrom(::close, openRoom) }
    }
    if (onRemove != null) SheetGroup { MenuRow2(Icons2.RemoveFromList, removeLabel, destructive = true, onClick = act(onRemove)) }
    }
}

private fun SheetScope.goTo(t: Track, kind: String, open: (Card) -> Unit, toasts: Toasts) {
    val from = sheets.held() // it closes now; the page comes once its link is found
    appScope.launch {
    val card = withContext(Dispatchers.IO) { runCatching { YouTube.links(t.ref) }.getOrDefault(emptyList()) }.firstOrNull { it.subtitle == kind }
    if (card != null) sheets.opening(from) { open(card) } else toasts.show("No ${kind.lowercase()} page for this song")
    }
}

/** Step 2 inside the song sheet: Back + title, New playlist, then your playlists (a check where it's already in). Tap adds and closes. */
@Composable
fun SheetScope.AddToPlaylistStep(t: Track) {
    val c = T2.c
    val toasts = LocalToasts.current
    val toYouTube = InnerTube.signedIn && t.source == "yt"
    StepTitle("Add to playlist", Icons2.AddToPlaylist)
    SheetGroup { Row2("New playlist", onClick = { push { NewPlaylistStep(t, toYouTube) } }) {
        Box(Modifier.size(Space2.touch).frostButton(Shape2.rounded(Shape2.cover(Space2.touch))), contentAlignment = Alignment.Center) { Icon2(Icons2.Plus, c.text, Ctl.SMALL) }
        RowText("New playlist")
    }
    LazyColumn(Modifier.heightIn(max = Space2.row * 6)) {
        if (toYouTube) items(Sync.playlists, key = { it.browseId }) { p ->
            CollectionRow(p.art, p.title, "Playlist", onMore = null) { Sync.addToPlaylist(p.browseId, t); toasts.show("Added to ${p.title}"); close() }
        }
        items(Library.playlists, key = { "local:" + it.name }) { p ->
            val has = p.tracks.any { it.id == t.id }
            CollectionRow(p.tracks.firstOrNull()?.art, p.name, "Playlist · ${p.tracks.size} songs", onMore = null, trailing = if (has) Icons2.Check else null) {
                if (!has) { Library.addTo(p.name, t); toasts.show("Added to ${p.name}") { Library.removeFrom(p.name, t) } }
                close()
            }
        }
    } }
}

@Composable
private fun SheetScope.NewPlaylistStep(t: Track, toYouTube: Boolean) {
    val toasts = LocalToasts.current
    var name by remember { mutableStateOf("") }
    StepTitle("New playlist", Icons2.Plus)
    Field2(name, { name = it }, "Playlist name", Modifier.padding(horizontal = SheetDims.INSET), label = "Name")
    Row(Modifier.fillMaxWidth().padding(horizontal = Space2.s), horizontalArrangement = Arrangement.End) {
        TextButton2("Create", enabled = name.isNotBlank()) {
            val n = name.trim()
            if (toYouTube) Sync.addToPlaylist(Sync.createPlaylist(n), t) else { Library.createPlaylist(n); Library.addTo(n, t) }
            toasts.show("Added to $n")
            close()
        }
    }
}

@Composable
internal fun SheetScope.StepTitle(title: String, ic: Ic2? = null) {
    Box(Modifier.fillMaxWidth()) {
        IconButton2(Icons2.Back, "Back", Modifier.align(Alignment.CenterStart).padding(start = Space2.xs)) { pop() }
        SheetTitle(title, ic)
    }
}

/**
 * A sheet's title (2026-12-11, the user: a heading jammed into the sheet's curved corner looked odd): no box, centred
 * under the handle on the sheet itself, a row tall, kept a button's width clear of each side, so it never meets the corner
 * curve and a Back can sit beside it. A cover header ([SheetHeader]) instead nests: [SheetDims.INSET] in, its corner concentric.
 */
@Composable
fun SheetTitle(text: String, ic: Ic2? = null) =
    Row(
        Modifier.fillMaxWidth().heightIn(min = Space2.touch).padding(horizontal = Space2.touch + Space2.xs),
        horizontalArrangement = Arrangement.spacedBy(Space2.s, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (ic != null) Icon2(ic, T2.c.text, Ctl.SMALL) // a hand-drawn icon before a text-only title (2026-12-11, the user)
        BasicText(
            text, Modifier.weight(1f, fill = false),
            style = Type2.title.copy(color = T2.c.text, textAlign = androidx.compose.ui.text.style.TextAlign.Center), maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }

/** A left-aligned sheet heading (settings sheets): [ic] before the title, as [SheetTitle]. */
@Composable
fun SheetHeading(text: String, ic: Ic2?, modifier: Modifier = Modifier) =
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(Space2.s), verticalAlignment = Alignment.CenterVertically) {
        if (ic != null) Icon2(ic, T2.c.text, Ctl.SMALL)
        BasicText(text, Modifier.weight(1f, fill = false), style = Type2.title.copy(color = T2.c.text))
    }

/** A label over a group further down a sheet: the group's rows' inset, the secondary ink. */
@Composable
fun SheetSection(text: String) =
    BasicText(text, Modifier.padding(start = SheetDims.INSET + Space2.gutter, end = SheetDims.INSET, top = SheetDims.GAP + Space2.s), style = Type2.label.copy(color = T2.c.text2))

/** Only for what can't be undone: calm and small, red only on the destructive action. */
@Composable
fun SheetScope.ConfirmSheet(title: String, body: String, action: String, ic: Ic2 = Icons2.Trash, onConfirm: () -> Unit) {
    val c = T2.c
    SheetTitle(title, ic)
    BasicText(body, Modifier.fillMaxWidth().padding(horizontal = SheetDims.INSET + Space2.gutter), style = Type2.secondary.copy(color = c.text2, textAlign = androidx.compose.ui.text.style.TextAlign.Center))
    SheetGroup {
        MenuRow2(ic, action, destructive = true) { onConfirm(); close() }
        MenuRow2(Icons2.Close, "Cancel") { close() }
    }
}

/**
 * The title bar on album, playlist, artist and You pages (2026-12-11, the user: no full-width bar): three separate
 * floating pieces of frost: a round Back on the left, a round ⋯ on the right, and once the header scrolls away
 * ([scrolled]) a title capsule in the middle that hugs its text. Without a backdrop ([bd] null) the frost tint alone.
 */
@Composable
fun TitleBar(bd: Backdrop?, title: String, scrolled: Boolean, modifier: Modifier = Modifier, onBack: () -> Unit, onMore: (() -> Unit)? = null) {
    val c = T2.c
    val k = androidx.compose.animation.core.animateFloatAsState(if (scrolled) 1f else 0f, Motion2.fade(), label = "bar").value
    val h = Ctl.CIRCLE
    fun Modifier.frost(r: Dp) = if (bd != null) glass(bd, r) else background(c.frost, Shape2.rounded(r))
    Box(modifier.fillMaxWidth().padding(horizontal = Space2.gutter).height(Ctl.BAR), contentAlignment = Alignment.Center) {
        Box(Modifier.align(Alignment.CenterStart).size(h).frost(h / 2), contentAlignment = Alignment.Center) { IconButton2(Icons2.Back, "Back", size = Ctl.SMALL, onClick = onBack) }
        if (k > 0f) Box(
            Modifier.padding(horizontal = h + Space2.s).graphicsLayer { alpha = k }.height(h).frost(h / 2).padding(horizontal = Space2.gutter),
            contentAlignment = Alignment.Center,
        ) { BasicText(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = PlayLabel.copy(color = c.text, textAlign = androidx.compose.ui.text.style.TextAlign.Center)) }
        val action = onMore as? ChromeAction // a page's own button in the ⋯ slot (the artist's Info)
        if (onMore != null) Box(Modifier.align(Alignment.CenterEnd).size(h).frost(h / 2), contentAlignment = Alignment.Center) {
            IconButton2(action?.icon ?: Icons2.More, action?.label ?: "More", tint = if (action != null) c.text2 else c.text3, size = Ctl.SMALL, onClick = onMore)
        }
    }
}

/** What a page puts in the title bar's ⋯ slot when it isn't a menu: its own [icon] and [label] (the artist page's Info). */
class ChromeAction(val icon: Ic2, val label: String, private val f: () -> Unit) : () -> Unit {
    override fun invoke() = f()
}

private const val UNCOVER_MS = 600L // the page's whole slide away

/** A sheet's items: no cover colour (neutral frost cards, rows and actions, the neutral primary). */
private val NoTint: () -> Color? = { null }

/**
 * Behind a sheet's content (2026-12-14, the user: "the bottom sheets should use gradients"): the whole sheet is a smooth
 * gradient of its subject's picture's colours ([GradientBackdrop]: top-left → average → foot, deep enough for white
 * text, grained against banding), no longer the blurred picture itself; with no picture the cover colour [fill] (null:
 * the sheet's own frost). The items on it stay the neutral frost.
 */
@Composable
private fun BoxScope.SheetGlow(art: String?, corner: Dp, fill: Color?) {
    // its colour at [Tint.AMOUNT] of the cover's saturation, its lightness kept (2026-12-24, the user: too much tint)
    val clip = Modifier.matchParentSize().clip(Shape2.rounded(corner)).drawWithContent {
        drawContext.canvas.saveLayer(androidx.compose.ui.geometry.Rect(androidx.compose.ui.geometry.Offset.Zero, size), SHEET_CALM)
        drawContent()
        drawContext.canvas.restore()
    }
    if (art != null) GradientBackdrop(rememberHaze(art), clip, base = fill ?: T2.c.bg, dark = T2.c.dark) // the light theme's dark ink needs the light palette
    else if (fill != null) Box(clip.background(fill))
}

private val SHEET_CALM = androidx.compose.ui.graphics.Paint().apply {
    colorFilter = androidx.compose.ui.graphics.ColorFilter.colorMatrix(androidx.compose.ui.graphics.ColorMatrix().apply { setToSaturation(Tint.AMOUNT) })
}
