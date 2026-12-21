package com.wetune.ui2

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.wetune.PlayClock
import com.wetune.Playback
import androidx.compose.ui.unit.IntOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import com.wetune.Settings
import com.wetune.sources.Track
import com.wetune.ui2.kit.*
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

/**
 * When the bottom row merges: scrolling toward the end of a page for [slop] px folds the tabs to the current icon and
 * the mini player joins the row; scrolling back [slop] px, or pulling past the top, opens it again. Pure, so it's tested.
 */
object BarMerge {
    const val SLOP_DP = 24f

    data class State(val merged: Boolean = false, val run: Float = 0f)

    /** One nested-scroll step: [consumedY] < 0 moved the page toward its end; [availableY] > 0 is a pull past the top. */
    fun scroll(s: State, consumedY: Float, availableY: Float, slop: Float): State {
        if (availableY > 0f) return State(false, 0f)
        if (consumedY == 0f) return s
        // the run counts one direction; turning round starts it again
        val run = if (s.run == 0f || sign(s.run) == sign(consumedY)) (s.run + consumedY).coerceIn(-slop, slop) else consumedY
        val merged = when { run <= -slop -> true; run >= slop -> false; else -> s.merged }
        return State(merged, run)
    }
}

/**
 * Letting go of the Now Playing room: a fling decides; else it goes where it was dragged once dragged past [MOVE] of the
 * way from where it started ([wasOpen]): 30% up opens, 30% down closes. Pure, so it's tested.
 */
object RoomSettle {
    const val FLING_DP_S = 800f
    const val MOVE = 0.3f
    fun opens(progress: Float, velocityPxS: Float, density: Float, wasOpen: Boolean = false): Boolean = when {
        abs(velocityPxS) > FLING_DP_S * density -> velocityPxS < 0f
        wasOpen -> progress > 1f - MOVE
        else -> progress > MOVE
    }
}

/** A piece of the bottom row, in dp from the row's top-left. */
data class Slot(val x: Float, val y: Float, val w: Float, val h: Float, val alpha: Float = 1f)

data class BarLayout(val mini: Slot, val tabs: Slot, val search: Slot)

/**
 * Where the mini player, the tabs and the search circle sit for a row [width] dp wide. Every state is one set of
 * rectangles and the row moves between them, so nothing jumps: [merge] (scrolled: tabs → a circle, the mini player
 * joins the row). The search field is no longer in the row: it sits at the top of Search (SearchBar, 2026-12-11).
 * The mini player is the navbar's twin (2026-12-11, the user): the same 56 height, the same frost, the same corner.
 */
object BarGeometry {
    const val CIRCLE = 56f
    const val GAP = 8f
    const val MINI = CIRCLE // as tall as the tabs capsule: one height across the row
    const val HEIGHT = MINI + GAP + CIRCLE
    const val INSET = 4f // the selected segment's inset in the tabs capsule

    // ---- narrow rows (2026-12-17, the user: only 4 letters of the title showed on a small screen) ----
    const val WIDE = 448f // a 480 dp screen less its gutters: from here up every size is the full one, whatever the font
    const val TITLE = 83f // what a mini player's title needs at font scale 1: about 12 letters
    private const val MINI_USED = 124f // the mini player less its title: 8 + 40 cover + 12 + 12 + 48 button + 4

    /** The gaps round the mini player's title: one step tighter in a narrow row. */
    fun miniGap(row: Float): Float = if (row >= WIDE) 12f else 8f

    /** The room a mini player [slot] wide leaves its title, in a row [row] wide. */
    fun titleRoom(slot: Float, row: Float): Float = slot - MINI_USED + 2 * (12f - miniGap(row))

    private fun reads(slot: Float, row: Float, font: Float) = row >= WIDE || titleRoom(slot, row) >= TITLE * font

    /**
     * Whether the compact row can be ONE row: its mini player still shows a readable title. Too narrow, every compact row
     * (the navbar, Now Playing's bar, a moment's) is the two-row one instead: nothing is dropped and each keeps its size.
     */
    fun oneRow(width: Float, font: Float, tabs: Int = 2): Boolean = reads(at(width, 0f, compact = true, tabs).mini.w, width, font)

    /** Whether the scrolled navbar may take the mini player into its row; else it stays two rows. */
    fun merges(width: Float, font: Float): Boolean = reads(at(width, 1f).mini.w, width, font)

    /** The row's height: compact (or nothing playing) is one row. */
    fun height(compact: Boolean, song: Boolean): Float = if (compact || !song) CIRCLE else HEIGHT

    /** Compact tabs hug their icons: a square cell per tab (the circle's inner size), so the selected segment is round. */
    fun compactTabs(tabs: Int) = tabs * (CIRCLE - 2 * INSET) + 2 * INSET

    /** The row's foot above the screen's: a 3-button navigation bar's height ([navInset] dp, over 32), else the gutter. */
    fun rowBottom(navInset: Float): Float = if (navInset > 32f) navInset else 16f

    /**
     * ONE corner for every piece of the row (mini player, tabs, search circle, the open field): a capsule, held to the
     * screen's concentric corner so it never outruns the screen curve (46 → min(28, 30) = 28).
     */
    fun corner(screen: Float, h: Float = CIRCLE): Float = minOf(h / 2, Shape2.card(screen.dp).value)

    /**
     * Stretched: the mini player above the tabs capsule + search circle; merged, the tabs fold to a circle and the mini
     * player joins the row between it and search. [compact]: ONE row always: every tab as an icon in a capsule that hugs
     * them, the mini player in the middle, search on the right.
     */
    fun at(width: Float, merge: Float, compact: Boolean = false, tabs: Int = 2): BarLayout {
        if (compact) {
            val tw = compactTabs(tabs)
            return BarLayout(Slot(tw + GAP, 0f, width - tw - CIRCLE - 2 * GAP, CIRCLE), Slot(0f, 0f, tw, CIRCLE), Slot(width - CIRCLE, 0f, CIRCLE, CIRCLE))
        }
        val y = MINI + GAP
        val rest = BarLayout(Slot(0f, 0f, width, MINI), Slot(0f, y, width - CIRCLE - GAP, CIRCLE), Slot(width - CIRCLE, y, CIRCLE, CIRCLE))
        val merged = BarLayout(Slot(CIRCLE + GAP, y, width - 2 * (CIRCLE + GAP), CIRCLE), Slot(0f, y, CIRCLE, CIRCLE), rest.search)
        return lerp(rest, merged, merge)
    }

    /**
     * [at] for a row of any width: the mini player takes all the others leave it, up to [MINI_MAX]; wider, the whole row
     * stays that size in the middle, its pieces together. Each state has its own widest row and the merge moves between them.
     */
    fun row(width: Float, merge: Float, compact: Boolean = false, tabs: Int = 2): BarLayout {
        fun fit(state: Float, beside: Float): BarLayout {
            val w = minOf(width, MINI_MAX.value + beside)
            val dx = (width - w) / 2
            return at(w, state, compact, tabs).let { BarLayout(it.mini.copy(x = it.mini.x + dx), it.tabs.copy(x = it.tabs.x + dx), it.search.copy(x = it.search.x + dx)) }
        }
        if (compact) return fit(0f, compactTabs(tabs) + CIRCLE + 2 * GAP)
        return lerp(fit(0f, 0f), fit(1f, 2 * (CIRCLE + GAP)), merge)
    }

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
    fun lerp(a: Slot, b: Slot, t: Float) = Slot(lerp(a.x, b.x, t), lerp(a.y, b.y, t), lerp(a.w, b.w, t), lerp(a.h, b.h, t), lerp(a.alpha, b.alpha, t))
    private fun lerp(a: BarLayout, b: BarLayout, t: Float) = BarLayout(lerp(a.mini, b.mini, t), lerp(a.tabs, b.tabs, t), lerp(a.search, b.search, t))
}

/** The bottom row's width: the screen less its gutters. The shell's padding, the toast and the row itself all read this one. */
@Composable
internal fun bottomRowWidth(): Float = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp - 2 * Space2.gutter.value

/** Under 480 dp: text gets the room first, then gaps and sizes step down (2026-12-17). At 480 and over nothing changes. */
@Composable
internal fun narrowScreen(): Boolean = bottomRowWidth() < BarGeometry.WIDE

/** Look › Compact navbar, where its one row fits ([BarGeometry.oneRow]). */
@Composable
internal fun compactNavbar(): Boolean = Settings.compactNavbar && BarGeometry.oneRow(bottomRowWidth(), LocalDensity.current.fontScale)

/** What the shell shares between the pages and the bottom row. */
class ShellState {
    var merge by mutableStateOf(BarMerge.State())
    var query by mutableStateOf("")
    var focused by mutableStateOf(false) // the search field has focus
    var wantKeyboard by mutableStateOf(false) // the search circle was tapped: focus the field and raise the keyboard once it shows
    var submitted by mutableStateOf("") // the query last searched (Search key, a suggestion, a recent): results show while the field still says it
    // Search's results and filter, by query: they outlive the page while an album or artist opens from them (Back returns to the same list)
    var results by mutableStateOf<Pair<String, Triple<Any?, String?, Map<String, List<Any>>>>?>(null)
    var filter by mutableStateOf("" to 0)
}

/** A tab's icon and label on the frost: the navbar's and [Segmented]'s. */
internal fun Colors2.tabInk(on: Boolean) = if (on) text else glassInk2

/** Places a child on [s] (read at layout and draw time only: a moving slot never recomposes the row). */
internal fun Modifier.slot(s: () -> Slot) = offset { IntOffset(s().x.dp.roundToPx(), s().y.dp.roundToPx()) }
    .layout { m, _ ->
        val sl = s()
        val w = sl.w.dp.roundToPx().coerceAtLeast(0)
        val h = sl.h.dp.roundToPx().coerceAtLeast(0)
        val p = m.measure(Constraints.fixed(w, h))
        layout(w, h) { p.place(0, 0) }
    }
    .graphicsLayer { alpha = s().alpha }

/** Measures the child as usual but takes only [fraction] of its width (the rest is cut), so a label folds away in place. */
private fun Modifier.foldWidth(fraction: () -> Float) = layout { m, cs ->
    val p = m.measure(cs.copy(minWidth = 0))
    val w = (p.width * fraction().coerceIn(0f, 1f)).roundToInt()
    layout(w, p.height) { p.place(0, 0) }
}.graphicsLayer { clip = true; alpha = fraction() }

/** The song's position for a mm:ss: read on each of its whole seconds while playing, at once on play, pause or a seek. */
@Composable
internal fun rememberSeconds(): State<Long> = rememberStepped(Unit, PlayClock::at, PlayClock::toSecond)

/**
 * The song's position for a bar [px] wide (2026-12-17, the user: four steps a second looked like stopping and starting): it glides, yet wakes
 * only as often as it visibly moves ([PlayClock.barStep]), never while paused or with the app away. Read it in the draw phase. Not [on] (out of sight): once a second.
 */
@Composable
internal fun rememberBarPosition(on: Boolean = true, px: () -> Float): State<Long> = rememberStepped(on, PlayClock::shown) { if (on) barStep(px()) else 1000 }

@Composable
private fun rememberStepped(key: Any, read: PlayClock.(Long) -> Long, wait: PlayClock.(Long) -> Long): State<Long> {
    fun now() = System.nanoTime() / 1_000_000 // the clock's own time base
    val stepped = produceState(Playback.clock.let { it to it.read(now()) }, key) {
        var synced = now()
        while (true) {
            val k = Playback.clock
            value = k to k.read(now())
            val next = snapshotFlow { Playback.clock }
            if (!k.playing) { next.first { it != k }; continue }
            if (now() - synced > 1000) { synced = now(); Playback.resync() } // the slow check against the player
            withTimeoutOrNull(k.wait(now())) { next.first { it != k } }
            withFrameNanos { } // on a frame, and none come while the app is away
        }
    }
    // a clock the steps haven't seen yet (a seek just let go) is read at once: not one frame of the old spot
    return remember(stepped) { derivedStateOf { val k = Playback.clock; stepped.value.let { (of, at) -> if (of == k) at else k.read(k.atMs) } } }
}

/**
 * The one bottom row (Bars board): at rest the mini player above the stretched tabs capsule + search circle, 8 dp
 * apart with the same outer edges. Scrolled, the tabs fold to the current icon and the mini player joins the row; on
 * Search no tab is selected, only the search circle (2026-12-14, the user), and the mini player stays. Three panes of ONE frost (one recording,
 * one blur), beside the page, all at ONE corner. [Settings.compactNavbar]: one row always: the tabs as icons on the left,
 * the mini player in the middle, search on the right.
 * The merge progress is read in layout and draw only, so the row doesn't recompose while it moves.
 * [covered]: how far Now Playing rising over the mini player has faded it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BottomRow(bd: Backdrop, shell: ShellState, nav: Nav2, modifier: Modifier = Modifier, miniDrag: Modifier = Modifier, hideMini: Boolean = false, covered: () -> Float = { 0f }, onOpenRoom: () -> Unit) {
    val c = T2.c
    val screen = LocalScreenCorner.current
    val song = Playback.current
    val onSearch = nav.onSearchPage // the field is at the page's top (SearchBar); the row doesn't merge there
    val merged by remember(shell) { derivedStateOf { shell.merge.merged } } // the run under the slop changes every scroll step
    val compact = compactNavbar()
    val merges = BarGeometry.merges(bottomRowWidth(), LocalDensity.current.fontScale)
    val mS = animateFloatAsState(if (merged && merges && song != null && !onSearch && !compact) 1f else 0f, Motion2.glide(), label = "merge")
    // Home's hero is the player: the mini player waits (the shell decides, [hideMini])
    val hS = animateFloatAsState(if (hideMini) 1f else 0f, Motion2.fade(), label = "hideMini")
    val miniLive by remember { derivedStateOf { hS.value < 0.5f } }
    BoxWithConstraints(modifier.fillMaxWidth().height((if (compact) BarGeometry.CIRCLE else BarGeometry.HEIGHT).dp)) {
        val rowW = maxWidth.value
        val tabs = listOf(Tab2.Home, Tab2.Library)
        val geo = remember(rowW, compact) { derivedStateOf { BarGeometry.row(rowW, mS.value, compact, tabs.size).let { it.copy(mini = it.mini.copy(alpha = it.mini.alpha * (1f - hS.value) * (1f - covered()))) } } }
        val g = { geo.value }
        val current = (if (nav.tab == Tab2.Search) nav.lastTab else nav.tab).ordinal.coerceAtMost(tabs.lastIndex)
        val chosen = current.takeIf { nav.tab != Tab2.Search }
        val glide = rememberTabGlide(current)
        val lit = glide.hover ?: chosen
        val open = BarGeometry.row(rowW, 0f, compact, tabs.size).tabs // the capsule unfolded
        val tabSlide = Modifier.tabSlide(
            glide, current, chosen, tabs.size, { open.w },
            onStart = { val from = g().tabs.x; shell.merge = BarMerge.State(); open.x - from }, // folded: it opens under the finger, as a tap opens it
        ) { nav.select(tabs[it]) }
        // on Search ONLY the circle is lit, in the tabs' selected look (2026-12-14, the user: no tab is selected there; the
        // tab you came from lets its segment go, shrinking into its centre as the circle's grows)
        val searchS = animateFloatAsState(if (lit == null) 1f else 0f, Motion2.glide(), label = "searchOn")
        val fold = { if (compact) 0f else mS.value } // compact: every tab stays, always
        val inset = Space2.xs
        val corner = BarGeometry.corner(screen.value).dp // one corner for the mini player, tabs, search and the field

        // the glass behind all three, drawn first: mini player, tabs (with the selected segment), search
        Box(Modifier.matchParentSize().glassPanes(bd) {
            fun Slot.px() = Rect(this.x.dp.toPx(), this.y.dp.toPx(), (this.x + this.w).dp.toPx(), (this.y + this.h).dp.toPx())
            val gl = g()
            val tabsR = gl.tabs.px()
            val k = fold()
            // the selected segment is a lighter fill; folding, it shrinks into its own centre
            val sc = (1f - k) * (1f - searchS.value)
            val seg = if (sc <= 0.001f) null else {
                val r = TabSlide.segment(tabsR, inset.toPx(), glide.at.value, tabs.size)
                Rect(r.center.x - r.width / 2 * sc, r.center.y - r.height / 2 * sc, r.center.x + r.width / 2 * sc, r.center.y + r.height / 2 * sc)
            }
            listOfNotNull(
                if (song != null) Pane(gl.mini.px(), corner.toPx(), gl.mini.alpha) else null,
                Pane(tabsR, corner.toPx(), gl.tabs.alpha, seg, Shape2.concentric(corner, inset).toPx() * sc),
                gl.search.px().let { r ->
                    val k = searchS.value
                    val i = inset.toPx()
                    // grows from its centre, as the tab segment folds into its own
                    val seg = if (k <= 0.001f) null else Rect(r.center.x - (r.width / 2 - i) * k, r.center.y - (r.height / 2 - i) * k, r.center.x + (r.width / 2 - i) * k, r.center.y + (r.height / 2 - i) * k)
                    Pane(r, corner.toPx(), gl.search.alpha, seg, Shape2.concentric(corner, inset).toPx() * k)
                },
            )
        })

        if (song != null) MiniPlayer(song, { g().mini }, if (miniLive) miniDrag else Modifier, miniLive, onOpenRoom, gap = BarGeometry.miniGap(rowW).dp)

        // the tabs: Home and Library share the capsule; folded (scrolled, or on Search) it is a circle with one icon
        val tabsShown by remember(geo) { derivedStateOf { geo.value.tabs.alpha > 0f } }
        val tabsLive by remember(geo) { derivedStateOf { geo.value.tabs.alpha > 0.5f } }
        if (tabsShown) Box(Modifier.slot { g().tabs }.then(tabSlide)) {
            Layout(
                content = {
                    tabs.forEachIndexed { i, tab ->
                        val on = i == lit // on Search no tab is selected (2026-12-14, the user)
                        val ink = c.tabInk(on)
                        Row(
                            Modifier.fillMaxHeight().tap(remember { MutableInteractionSource() }, tab.label, tabsLive) {
                                when {
                                    compact -> nav.select(tab)
                                    fold() > 0.5f -> shell.merge = BarMerge.State()
                                    else -> nav.select(tab)
                                }
                            },
                            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon2(tab.ic, ink, Ctl.SMALL)
                            if (!compact) Row(Modifier.foldWidth { 1f - fold() }, verticalAlignment = Alignment.CenterVertically) {
                                Spacer(Modifier.width(Space2.s))
                                BasicText(tab.label, style = Type2.label.copy(color = ink), maxLines = 1)
                            }
                        }
                    }
                },
                modifier = Modifier.fillMaxSize().padding(inset),
            ) { ms, cs ->
                val inner = cs.maxWidth.toFloat()
                val half = inner / tabs.size
                val k = fold()

                val placed = ms.mapIndexed { i, p ->
                    val w = (if (i == current) half + (inner - half) * k else half * (1 - k)).roundToInt().coerceAtLeast(0)
                    p.measure(Constraints.fixed(w, cs.maxHeight))
                }
                layout(cs.maxWidth, cs.maxHeight) {
                    var at = 0
                    placed.forEach { it.place(at, 0); at += it.width }
                }
            }
        }

        // the search circle: opens Search with the keyboard up (on Search, it raises the keyboard again)
        Box(
            Modifier.slot { g().search }.tap(remember { MutableInteractionSource() }, "Search", true) { shell.wantKeyboard = true; nav.select(Tab2.Search) }
                .semantics { selected = nav.tab == Tab2.Search },
            contentAlignment = Alignment.Center,
        ) { Icon2(Icons2.Search, c.text, Ctl.SMALL) }
    }
}

/**
 * Search's field (2026-12-11, the user: back at the top, under the status bar, as it was; the bottom row keeps its
 * tabs and search circle). Frosted at the row's one corner; the search circle's tap focuses it and raises the keyboard.
 */
@Composable
internal fun SearchBar(bd: Backdrop, shell: ShellState, modifier: Modifier = Modifier) {
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    LaunchedEffect(shell.wantKeyboard) {
        if (shell.wantKeyboard) { shell.wantKeyboard = false; focus.requestFocus(); keyboard?.show() }
    }
    val corner = BarGeometry.corner(LocalScreenCorner.current.value).dp
    Field2(
        shell.query, { shell.query = it }, "Songs, albums, artists", modifier.onFocusChanged { shell.focused = it.hasFocus },
        leading = Icons2.Search, background = Modifier.glass(bd, corner), focus = focus,
        onSearch = { shell.query.trim().takeIf { it.isNotEmpty() }?.let { shell.submitted = it; com.wetune.Settings.addRecentSearch(it) }; focusManager.clearFocus() },
    )
}

/**
 * The one mini player (the room's lid): cover, title and artist, Play/Pause (no Next: the user, 2026-12-11), and a 2 dp progress line in the
 * cover colour along its foot. Tap or drag up opens Now Playing. It is the navbar's twin: 56 tall, the same frost and corner, a 40 cover.
 */
// Shared (2026-12-11, the user): Now Playing's open bar and its full-screen modes show this same one: [background] carries
// their frost (the row's own is drawn by the row's glass), [cover] their cover thread, [openLabel] what a tap does there.
private const val MINI_LINE_CONTRAST = 3f // a non-text mark on the frost (WCAG 1.4.11)

@Composable
internal fun MiniPlayer(
    t: Track, slot: () -> Slot, drag: Modifier, live: Boolean, onOpen: () -> Unit,
    modifier: Modifier = Modifier, background: Modifier = Modifier, cover: Modifier? = null, openLabel: String = "Open Now Playing",
    // a song that is not the playing one (a moment): its own progress, its Play, what a swipe moves on
    progress: (() -> Float)? = null, onPlay: (() -> Unit)? = null, onSkip: ((Int) -> Unit)? = null,
    gap: Dp = Space2.m, // round the title: [BarGeometry.miniGap]
) {
    val c = T2.c
    // the line's colour has the frost's source (the active page's cover, else the playing song's: the user, 2026-12-11): the
    // accent of the frost tint's hue, eased because the shell eases the frost, and lifted until it reads on the frost
    val frostTint = LocalFrostTint.current
    val wide = remember { floatArrayOf(0f) } // its line's width, px
    val pos = rememberBarPosition(live && progress == null) { wide[0] }
    val light = rememberBarLight(live && progress == null)
    val corner = BarGeometry.corner(LocalScreenCorner.current.value).dp
    // sideways: left = next, right = previous; the cover and the song slide with the finger (Play/Pause stays)
    val swipe = rememberSongSwipe(MINI_REACH, MINI_OUT, onSkip)
    // a button or the song's end changes the song: the same move ([SongTurn]), the old one going out over the new. A moment moves by its own pages
    val reduced = reducedMotion()
    val was = remember { arrayOfNulls<Track>(2) } // the song showing, and the one going out
    val leaving = remember(t.id) {
        was[1] = when (if (onSkip != null) SongTurn.Old.Gone else swipe.turn.to(t.id, Playback.step, swipe.at, reduced)) { SongTurn.Old.Gone -> null; SongTurn.Old.Out -> was[0]; SongTurn.Old.Stays -> was[1] }
        was[0] = t
        mutableStateOf(was[1])
    }
    LaunchedEffect(t.id) { swipe.turn.run(); leaving.value = null }
    Row(
        modifier.slot(slot).then(background)
            // its own layer: the line (read every frame over a moment) redraws without re-recording the frost behind it
            .graphicsLayer()
            .drawWithContent {
                drawContent()
                // read in the draw phase only: the line moves without recomposing
                val dur = Playback.knownDuration.takeIf { it > 0 } ?: t.durationMs
                val inset = corner.toPx() // the line stays on the flat foot, inside the capsule's ends
                val lh = 2.dp.toPx()
                val w = size.width - 2 * inset
                wide[0] = w
                val y = size.height - lh
                val ground = (frostTint() ?: c.frost).copy(alpha = 1f)
                val accent = Accent2.ofTint(ground.toArgb(), c.dark) ?: c.text
                val line = com.wetune.ui.liftToContrast(accent, ground, if (c.dark) androidx.compose.ui.graphics.Color.White else androidx.compose.ui.graphics.Color.Black, MINI_LINE_CONTRAST)
                drawRoundRect(line.copy(alpha = Alpha2.TRACK), Offset(inset, y), Size(w, lh), CornerRadius(lh / 2))
                val f = progress?.invoke() ?: if (dur > 0) pos.value.toFloat() / dur else 0f
                drawRoundRect(line, Offset(inset, y), Size(w * f.coerceIn(0f, 1f), lh), CornerRadius(lh / 2), alpha = light.rest)
                if (light.k.value > 0f) drawRoundRect(light.brush(c.text, inset, inset + w), Offset(inset, y), Size(w, lh), CornerRadius(lh / 2))
            }
            .then(drag)
            .sideSwipe({ live }, swipe::drag, swipe::end)
            .tap(remember { MutableInteractionSource() }, openLabel, live, onClick = onOpen)
            .padding(start = MINI_INSET, end = Space2.xs),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(gap),
    ) {
        // the small cover: the cover thread lands here and leaves from here.
        // Its size follows the slot at layout time (40, as tall as the row allows).
        val art = MiniSizes.COVER
        // concentric with the bar (the user, 2026-12-11): the same gap left, top and bottom, the corner the bar's minus it
        // (28 − 8 = 20: a circle for the 40 cover). The cover thread lands on this corner
        val artCorner = Shape2.concentric(corner, MINI_INSET)
        @Composable
        fun song(t: Track, cover: Modifier, m: Modifier) = Row(m.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(gap)) {
            // always the song's cover, even while its Canvas shows in Now Playing (2026-12-12, the user)
            Box(
                cover.layout { m, _ ->
                    val s = (slot().h - 2 * MINI_INSET.value).dp.roundToPx().coerceAtLeast(0)
                    val p = m.measure(Constraints.fixed(s, s))
                    layout(s, s) { p.place(0, 0) }
                }.graphicsLayer { clip = true; shape = Shape2.rounded(artCorner) },
            ) {
                ArtImage(t.art, Modifier.fillMaxSize(), 0.dp, size = art)
            }
            RowText(t.title, t.artist)
        }
        Box(Modifier.weight(1f).graphicsLayer { clip = true }, contentAlignment = Alignment.CenterStart) {
            song(t, cover ?: Modifier.miniCover(LocalCoverThread.current, t.id, artCorner), Modifier.graphicsLayer { translationX = swipe.at; alpha = swipe.seen * (1f - swipe.turn.old) })
            leaving.value?.let { song(it, Modifier, Modifier.clearAndSetSemantics {}.graphicsLayer { translationX = swipe.turn.leave; alpha = swipe.turn.old }) }
        }
        if (onPlay != null) IconButton2(Icons2.Play, "Play ${t.title}", size = MiniSizes.ICON, onClick = onPlay)
        else IconButton2(if (Playback.wanted) Icons2.Pause else Icons2.Play, if (Playback.wanted) "Pause" else "Play", size = MiniSizes.ICON) { Playback.toggle() }
    }
}

/** The mini player's sizes: Moments' fonts, covers and buttons are these or smaller, never bigger (2026-12-15, the user). */
internal object MiniSizes {
    val COVER = BarGeometry.MINI.dp - Space2.gutter // 40
    val ICON = Ctl.ICON
    val BUTTON = Space2.touch
    val TITLE get() = Type2.row // RowText's
    val ARTIST get() = Type2.secondary
}

private val MINI_REACH = 72.dp // a sideways swipe this far skips (or a flick)
private val MINI_OUT = 160.dp
private val MINI_INSET = Space2.s // the cover's gap from the bar's edge, left, top and bottom
