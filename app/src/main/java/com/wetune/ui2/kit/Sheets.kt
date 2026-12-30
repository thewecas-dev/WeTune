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
import androidx.compose.foundation.border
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.wetune.Downloads
import com.wetune.Library
import com.wetune.Playback
import com.wetune.appScope
import com.wetune.sources.Card
import com.wetune.sources.Track
import com.wetune.ui.contrast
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

    /** What the sheet is about: the song, album, playlist or artist with the picture [art], whose colour it takes ([SheetFill]). A sheet that names none is neutral. */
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
    internal val stack: List<Step>, internal val art: String?, internal val full: Boolean,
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
    /** The subject's picture (song cover, album / playlist cover, artist photo), whose colour the sheet takes; null = none, neutral. */
    var art by mutableStateOf<String?>(null)
    /** Only the You sheet: it may grow to the full screen height (every other sheet stops at [SheetDims.MAX]). */
    var full by mutableStateOf(false)
    /** [valid]: whether its subject still exists, asked before Back brings it back from a page it opened. */
    fun show(valid: () -> Boolean = { true }, step: SheetStep) {
        stack = listOf(Step(step)); art = null; full = false
        this.valid = valid; returning = false; isOpen = true
    }
    fun hide() { isOpen = false }

    /** The open sheet, to come back to; null when none is. */
    internal fun held(): HeldSheet? = if (!isOpen) null else HeldSheet(stack, art, full, valid, place(), era)

    /** Runs [open]; a page it pushes was opened from the sheet [from]. */
    internal fun opening(from: HeldSheet?, open: () -> Unit) { opener = from; try { open() } finally { opener = null } }

    /** Back from the page [h] opened: the sheet is there again, unless another one is, its subject is gone or its place can't be. */
    internal fun restore(h: HeldSheet) {
        if (isOpen || !h.valid() || h.place?.invoke() == false) return
        stack = h.stack; art = h.art; full = h.full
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
 * frost (one blur of [content] under its colour, [SheetFill]), 8 in from the screen's edges with the screen's concentric corner all
 * round. A sheet about something with art ([SheetScope.tintFrom]) takes that cover's own colour; every other one is neutral. Drags down to close, Back pops a step or closes. Steps slide sideways.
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
        else { shown.animateTo(0f, Motion2.glide()); sheets.stack = emptyList(); sheets.art = null; sheets.full = false; drag.snapTo(0f) }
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
                // the sheet takes its subject's colour, never the playing song's ([SheetFill]); the items inside (cards, rows, quick actions) a light layer over it
                val art = sheets.art
                val field = rememberFootTint(art, keep = false)
                val frosted = com.wetune.Settings.frostSheets && Glass2.FROST // Look › Bottom sheet background
                val calm by rememberUpdatedState(if (frosted) field?.let { Accent2.pageOn(it, c.dark) } else null)
                val frost = if (Glass2.FROST) rememberFrost(Glass2.SHEET_BLUR) else null // the sheet's only blur: with its own, the glass doesn't draw the shared one
                val inks = remember(c, field, frosted) { if (frosted) c.inSheet() else SheetFill.inks(c, field) }
                val ground = remember(c, field, frosted) { if (frosted || field == null) null else SheetFill.ground(field, c) }
                CompositionLocalProvider(LocalFrostTint provides remember { { calm } }) { Box(
                    Modifier.align(Alignment.BottomCenter).statusBarsPadding().navigationBarsPadding().imePadding() // every sheet stays above its keyboard
                        .padding(start = SheetDims.EDGE, end = SheetDims.EDGE, bottom = SheetDims.EDGE)
                        .fillMaxWidth().heightIn(max = if (sheets.full) maxHeight else maxH).onSizeChanged { height = it.height }
                        .graphicsLayer { translationY = (1f - shown.value) * (height + 64.dp.toPx()) + drag.value; alpha = seen.value }
                        .glass(bd, corner, frost = frost)
                        .pointerInput(Unit) { detectTapGestures { } } // taps on the sheet don't reach the dim
                ) {
                    // Frosted: the glass under it shows through, tinted by [calm], with a dim for the ink
                    if (frosted) Box(Modifier.matchParentSize().clip(Shape2.rounded(corner)).background(c.bg.copy(alpha = SheetDims.FROST_DIM)))
                    else SheetGround(corner, art, field)
                    CompositionLocalProvider(LocalFrostTint provides NoTint, LocalColors2 provides inks, LocalPageField provides ground) { Column(Modifier.padding(bottom = SheetDims.INSET)) {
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
        Spacer(Modifier.matchParentSize().padding(vertical = (Space2.touch - h) / 2).then(if (bd != null) Modifier.glass(bd, h / 2).then(if (c.dark) Modifier.noLighter(NOTE_LIGHTEST, h / 2) else Modifier) else Modifier.frostButton(Shape2.capsule)))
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
 * it, or two ([line3]: see [menuLine3]). [round]: an artist's photo. The cover sits [SheetDims.INSET] in from the sheet's top and side, its corner concentric.
 */
@Composable
fun SheetHeader(art: String?, title: String, sub: String, round: Boolean = false, line3: String? = null) {
    val ink = sheetInk()
    val s = SheetDims.HEADER_ART
    Row(Modifier.padding(horizontal = SheetDims.INSET), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space2.gutter)) {
        ArtImage(art, Modifier.size(s), if (round) s / 2 else SheetDims.inner(LocalScreenCorner.current), size = s)
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) { // read out as one
            BasicText(title, style = Type2.title.copy(color = ink), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (sub.isNotBlank()) BasicText(sub, style = Type2.secondary.copy(color = subInk(ink)), maxLines = if (line3 == null) 2 else 1, overflow = TextOverflow.Ellipsis)
            if (line3 != null) BasicText(line3, style = Type2.secondary.copy(color = subInk(ink)), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The song sheet's header: the big cover, then the title, the artist, and play count · album (2026-12-29, the user: three lines). */
@Composable
fun SongSheetHeader(t: Track) = SheetHeader(
    t.art, t.title, t.artist, line3 = menuLine3(com.wetune.playCount(t, first = true), t.album, mayCome = com.wetune.Settings.playCounts && t.source == "yt"),
)

/** The song sheet's third line: "1.2B plays · Album". Blank keeps its place while a count [mayCome], so nothing moves; null: no line. Pure, so it's tested. */
internal fun menuLine3(plays: String, album: String, mayCome: Boolean): String? =
    listOf(plays, album).filter { it.isNotBlank() }.joinToString(" · ").ifEmpty { if (mayCome) " " else null }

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
 * [destructive]: a red row is in it; on a dark sheet in a cover's colour its ground is a little deeper, so the red stays red ([SheetFill.sunk]).
 */
@Composable
fun SheetGroup(modifier: Modifier = Modifier, destructive: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val r = Shape2.rounded(SheetDims.inner(LocalScreenCorner.current))
    val c = T2.c
    val on = LocalPageField.current
    val sunk = remember(c, on, destructive) { if (destructive && c.dark && on != null) SheetFill.sunk(on) else null }
    val inks = remember(c, on, sunk) { if (sunk == null || on == null) c else c.copy(liked = SheetFill.red(c, sunk.compositeOver(on))) }
    val layer = if (on == null) null else sunk ?: c.fill // [SheetFill.inks] is worked out for this one: no more white on a vivid sheet, as a page's cards get
    val ground = remember(on, layer) { if (on == null) null else layer?.compositeOver(on) } // what the rows' second lines have to read on
    CompositionLocalProvider(LocalColors2 provides inks, LocalPageField provides ground) {
        Column(modifier.padding(start = SheetDims.INSET, end = SheetDims.INSET, top = SheetDims.GAP).fillMaxWidth().then(if (layer != null) Modifier.background(layer, r) else Modifier.frostButton(r)).clip(r).padding(vertical = Space2.xs), content = content)
    }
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
    val on = LocalPageField.current
    val heart = remember(c, on) { if (on == null) c.liked else SheetFill.red(c, lighter(c, on).compositeOver(on), 3f) } // an icon: 3 : 1 is enough, so it stays redder than text could
    QuickActions {
        QuickAction(Icons2.PlayNext, "Play next", onClick = act { Playback.playNext(t); toasts.show("Plays next") })
        QuickAction(Icons2.AddToQueue, "Add to queue", onClick = act { Playback.enqueue(t); toasts.show("Added to queue") })
        QuickAction(if (liked) Icons2.HeartOn else Icons2.Heart, if (liked) "Liked" else "Like", on = liked, onInk = heart, onClick = act {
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
    if (onRemove != null) SheetGroup(destructive = true) { MenuRow2(Icons2.RemoveFromList, removeLabel, destructive = true, onClick = act(onRemove)) }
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
    tintFrom(t.art) // also opened by itself (Moments)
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
        if (ic != null) Icon2(ic, sheetInk(), Ctl.SMALL) // a hand-drawn icon before a text-only title (2026-12-11, the user)
        BasicText(
            text, Modifier.weight(1f, fill = false),
            style = Type2.title.copy(color = sheetInk(), textAlign = androidx.compose.ui.text.style.TextAlign.Center), maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }

/** A left-aligned sheet heading (settings sheets): [ic] before the title, as [SheetTitle]. */
@Composable
fun SheetHeading(text: String, ic: Ic2?, modifier: Modifier = Modifier) =
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(Space2.s), verticalAlignment = Alignment.CenterVertically) {
        if (ic != null) Icon2(ic, sheetInk(), Ctl.SMALL)
        BasicText(text, Modifier.weight(1f, fill = false), style = Type2.title.copy(color = sheetInk()))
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
    BasicText(body, Modifier.fillMaxWidth().padding(horizontal = SheetDims.INSET + Space2.gutter), style = Type2.secondary.copy(color = subInk(), textAlign = androidx.compose.ui.text.style.TextAlign.Center))
    SheetGroup(destructive = true) {
        MenuRow2(ic, action, destructive = true) { onConfirm(); close() }
        MenuRow2(Icons2.Close, "Cancel") { close() }
    }
}

/**
 * The title bar on album, playlist, artist and You pages (2026-12-11, the user: no full-width bar): three separate
 * floating pieces of frost: a round Back on the left, a round ⋯ on the right, and once the header scrolls away
 * ([scrolled]) a title capsule in the middle that hugs its text. [fixed] (2026-12-29, the user: one row, not two): the page has no
 * title of its own, so it always stands here, and only its frost comes with the scroll. Without a backdrop ([bd] null) the frost tint alone
 * (2026-12-29, the user: frosted as before, not the page's solid lighter step). Over a white cover the white icons got lost in it, so
 * there the frost goes no lighter than [FROST_LIGHTEST]; anywhere darker it is the navbar's exactly.
 */
@Composable
fun TitleBar(bd: Backdrop?, title: String, scrolled: Boolean, modifier: Modifier = Modifier, fixed: Boolean = false, onBack: () -> Unit, onMore: (() -> Unit)? = null) {
    val field = LocalPageField.current != null
    val c = T2.c.let { if (field) it.onRaised() else it }
    val k = androidx.compose.animation.core.animateFloatAsState(if (scrolled) 1f else 0f, Motion2.fade(), label = "bar").value
    val h = Ctl.CIRCLE
    fun Modifier.frost(r: Dp) = if (bd == null) background(c.frost, Shape2.rounded(r)) else glass(bd, r).then(
        if (field && c.dark) Modifier.noLighter(FROST_LIGHTEST, r) else Modifier,
    )
    Box(modifier.fillMaxWidth().padding(horizontal = Space2.gutter).height(Ctl.BAR), contentAlignment = Alignment.Center) {
        Box(Modifier.align(Alignment.CenterStart).size(h).frost(h / 2), contentAlignment = Alignment.Center) { IconButton2(Icons2.Back, "Back", size = Ctl.SMALL, onClick = onBack) }
        // the same room kept on both sides, whatever stands there: the title is centred on the screen and cut before the buttons
        if (fixed || k > 0f) Box(Modifier.padding(horizontal = h + Space2.s).height(h), contentAlignment = Alignment.Center) {
            if (k > 0f) Box(Modifier.matchParentSize().graphicsLayer { alpha = k }.frost(h / 2))
            val big = fixed && !narrowScreen() && LocalDensity.current.fontScale <= 1.3f
            BasicText(
                title, Modifier.padding(horizontal = Space2.gutter).then(if (fixed) Modifier.semantics { heading() } else Modifier.graphicsLayer { alpha = k }),
                maxLines = 1, overflow = TextOverflow.Ellipsis, style = (if (big) Type2.title else PlayLabel).copy(color = c.text, textAlign = androidx.compose.ui.text.style.TextAlign.Center),
            )
        }
        val action = onMore as? ChromeAction // a page's own button in the ⋯ slot (the artist's Info)
        if (onMore != null) Box(Modifier.align(Alignment.CenterEnd).size(h).frost(h / 2), contentAlignment = Alignment.Center) {
            IconButton2(action?.icon ?: Icons2.More, action?.label ?: "More", tint = if (action != null) c.text2 else c.text3, size = Ctl.SMALL, onClick = onMore)
        }
    }
}

/** The title bar's frost at its lightest in the dark theme: white icons are 3 : 1 on it. */
internal val FROST_LIGHTEST = Color(0xFF88888C)

/** A small note's frost at its lightest in the dark theme: its words are 5 : 1 on it. */
internal val NOTE_LIGHTEST = Color(0xFF68686C)

/** After [glass] with corner [r]: over anything brighter the frost goes no lighter than [most]; elsewhere it stays as it is. */
internal fun Modifier.noLighter(most: Color, r: Dp) =
    drawBehind { drawRoundRect(most, cornerRadius = androidx.compose.ui.geometry.CornerRadius(r.toPx()), blendMode = androidx.compose.ui.graphics.BlendMode.Darken) }

/** What a page puts in the title bar's ⋯ slot when it isn't a menu: its own [icon] and [label] (the artist page's Info). */
class ChromeAction(val icon: Ic2, val label: String, private val f: () -> Unit) : () -> Unit {
    override fun invoke() = f()
}

private const val UNCOVER_MS = 600L // the page's whole slide away

/** A sheet's items: no cover colour (neutral frost cards, rows and actions, the neutral primary). */
private val NoTint: () -> Color? = { null }

/** Behind a sheet's content: [SheetFill]'s colour for its subject's [field] over the one blur, and the frost's hairline. The colour of [art] is there at once when it's known, else it fades in once, from the neutral. */
@Composable
private fun BoxScope.SheetGround(corner: Dp, art: String?, field: Color?) = key(art) {
    val c = T2.c
    val calm = SheetFill.of(null, c.dark)
    val own = remember(field, c.dark) { SheetFill.of(field, c.dark) }
    val k by androidx.compose.animation.core.animateFloatAsState(if (field != null) 1f else 0f, Motion2.fade(), label = "sheetFill")
    val shape = Shape2.rounded(corner)
    Box(Modifier.matchParentSize().clip(shape).drawBehind { drawRect(lerp(calm, own, k)) }.border(Dp.Hairline, c.separator, shape))
}

/** A sheet title's ink: on a sheet in its subject's colour a light tint of it ([SheetFill.title]); else the plain ink. */
@Composable
internal fun sheetInk(): Color { val c = T2.c; val on = LocalPageField.current; return remember(c, on) { if (on == null) c.text else SheetFill.title(on, c) } }

/**
 * A sheet's colour and the inks on it (2026-12-30, the user chose "the cover's own colour"): a song's, album's, artist's or playlist's sheet is in its
 * page's hue ([Accent2.field]) at one deep brightness for every cover, a black page's too; a sheet about nothing in particular is the neutral
 * frost. Lighter than the dimmed page behind it, so it stands out from one of its own hue. See-through, over the blur. Pure, so it's tested.
 */
internal object SheetFill {
    fun of(field: Color?, dark: Boolean): Color {
        if (field == null) return Color(Mesh.lch(if (dark) 0.21f else 0.955f, 0f, 0f)).copy(alpha = 0.88f)
        val (l, a, b) = Mesh.lab(field.toArgb())
        val raw = kotlin.math.hypot(a, b); val h = kotlin.math.atan2(b, a); val deg = h * 57.29578f
        fun step(x: Float, from: Float, to: Float) = com.wetune.ui.CoverTone.step(x, from, to)
        val own = step(raw, 0.008f, 0.03f) * step(l, 0.10f, 0.22f) // how much of a colour it is: 0 for black, grey and white, a step deeper; a near-black's hue is mostly noise
        val chroma = if (dark) raw * (0.5f / l.coerceAtLeast(0.01f)).coerceIn(1f, 2f) else raw // as strong as a page of full brightness would have it: a dark page has less, and gave a dull sheet
        val warm = step(deg, 32f, 62f) * (1f - step(deg, 105f, 130f)) * step(chroma, 0.05f, 0.1f) // orange and yellow: stronger, or they turn to brown and olive; a yellow lighter too, as its page is, and never past that
        val fill = if (dark) Mesh.lch(0.36f + 0.02f * own + 0.04f * Accent2.yellow(chroma, h) * own, minOf(chroma * (0.75f + 0.25f * warm), 0.115f + 0.015f * warm) * own, h)
        else Mesh.lch(0.90f, minOf(chroma * 0.8f, 0.06f) * own, h)
        return Color(fill).copy(alpha = 0.92f)
    }

    /** The sheet where it's hardest to read on: over a white page in the dark theme, a black one in the light. */
    fun ground(field: Color?, c: Colors2): Color = of(field, c.dark).compositeOver(frostTint(c, null, 0f).compositeOver(if (c.dark) Color.White else Color.Black))

    /**
     * The title on the sheet [on] (2026-12-30, the user: lighter, it was too weak in the cover's main colour): next to white in the sheet's own hue, in
     * the light theme next to black, and up to half of the rest of the way where it needs that for 7 : 1. A grey sheet: the plain ink.
     */
    fun title(on: Color, c: Colors2): Color {
        if (Accent2.ofTint(on.toArgb(), c.dark) == null) return c.text
        val ink = Accent2.of(Accent2.hue(on.toArgb()), if (c.dark) Accent2.Role.Pale else Accent2.Role.ButtonLightDown)
        return (0..5).map { (if (c.dark) Color.White else c.text).copy(alpha = it / 10f).compositeOver(ink) }.let { all -> all.firstOrNull { contrast(it, on) >= 7f } ?: all.last() }
    }

    /** [c] on that sheet: groups and round buttons a light see-through layer, and inks that read on them. */
    fun inks(c: Colors2, field: Color?): Colors2 {
        val s = c.inSheet().copy(fill = Color.White.copy(alpha = if (c.dark) 0.07f else 0.6f))
        val sheet = ground(field, c); val card = s.fill.compositeOver(sheet)
        fun soft(ink: Color): Color = generateSequence(ink.alpha) { it + 0.02f }.takeWhile { it < 1f }.map { ink.copy(alpha = it) }.firstOrNull { listOf(sheet, card).all { on -> contrast(it.compositeOver(on), on) >= 4.5f } } ?: c.text
        val sub = c.text.copy(alpha = Accent2.SOFT)
        return s.copy(text2 = soft(if (field == null) c.text2 else sub), text3 = soft(if (field == null) c.text3 else sub), liked = red(c, card))
    }

    /** The red on [on], only as much nearer the plain ink as it takes to have [least] : 1 there. */
    fun red(c: Colors2, on: Color, least: Float = 4.5f): Color {
        val red = (if (c.dark) Dark2 else Light2).liked
        return (0..20).map { c.text.copy(alpha = it / 20f).compositeOver(red) }.firstOrNull { contrast(it, on) >= least } ?: c.text
    }

    /** Dark theme: what lies under a group with a destructive row on the sheet [on]: only as much black as the red itself needs to read, for on the light layer it would have to turn pink. */
    fun sunk(on: Color): Color = (6..50).map { Color.Black.copy(alpha = it / 100f) }.let { all -> all.firstOrNull { contrast(Dark2.liked, it.compositeOver(on)) >= 4.5f } ?: all.last() }
}
