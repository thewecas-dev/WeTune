package com.wetune.ui2

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.wetune.Playback
import com.wetune.Settings
import com.wetune.Updates
import com.wetune.ui.player.AlwaysOn
import com.wetune.ui2.kit.*
import com.wetune.youtube.Sync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * The glass redraws with the page under it. Lists move their rows as layers, so the page's own draw (which records the
 * backdrop) doesn't rerun when they scroll, and a row's layer changing doesn't reach the glass's blur on its own: the
 * glass is told instead, every frame while something moves (scrolls, flings, list changes, page slides) and for a
 * moment after an image arrives, the song changes or the app comes back. Then it settles: a few single redraws after
 * the last move (2026-12-11, the user: the frost showed only while scrolling) catch what changed unannounced (a
 * crossfade ending, rows composed after a page slid in), so at rest the glass shows the page as it is now. Then it sleeps.
 * shortcut: something that animates under the glass for longer than the settle passes (an equaliser mark) shows frozen
 * there; wake the clock from it if that ever matters.
 */
private class GlassClock {
    var until by mutableLongStateOf(0L)
    fun wake(ms: Long) { val t = SystemClock.uptimeMillis() + ms; if (t > until) until = t }
    private suspend fun woken() = snapshotFlow { until }.first { it > SystemClock.uptimeMillis() }
    suspend fun run(bd: Backdrop) {
        while (true) {
            if (SystemClock.uptimeMillis() < until) { withFrameNanos { bd.tick += 1f }; continue }
            var woke = false
            for (gap in SETTLE_MS) {
                woke = kotlinx.coroutines.withTimeoutOrNull(gap) { woken() } != null
                if (woke) break
                withFrameNanos { bd.tick += 1f }
            }
            if (!woke) woken()
        }
    }

    private companion object { val SETTLE_MS = longArrayOf(150, 600, 1500) }
}

/** Back in the shell, in order (a sheet and Standby handle their own first). Pure, so it's tested. */
object Back2 {
    enum class Step { Room, Field, Page, None }

    fun step(roomOpen: Boolean, standby: Boolean, focused: Boolean, canGoBack: Boolean): Step = when {
        roomOpen -> if (standby) Step.None else Step.Room
        focused -> Step.Field
        canGoBack -> Step.Page
        else -> Step.None
    }

    /** The keyboard went down (the system's Back hides it) while the field had focus: drop the focus with it, so the next Back leaves. */
    fun dropFocus(wasUp: Boolean, up: Boolean, focused: Boolean) = wasUp && !up && focused
}

/**
 * How far the keyboard lifts the bottom row (px). A page's own field takes the row up with the keyboard; a sheet's moves
 * only the sheet: from its opening until its keyboard has slid away the row never rises, only follows a keyboard that
 * was already under it down. Pure, so it's tested.
 */
class DockLift {
    private var held = 0
    private var sheets = false // the keyboard is, or was last, a sheet's

    fun at(keyboard: Int, sheet: Boolean): Int {
        sheets = sheet || sheets && keyboard > held // closed, but its keyboard is still sliding away
        held = if (sheets) minOf(held, keyboard) else keyboard
        return held
    }
}

/** Opens Now Playing the way the mini player does (Home's and a mood's cover taps). */
val LocalOpenRoom = staticCompositionLocalOf<() -> Unit> { {} }

/** Read in composition: true while Home is out of sight (Now Playing open or rising, another page or a sheet over it). */
val LocalHomeHeld = staticCompositionLocalOf<() -> Boolean> { { false } }

/** Each page's scroll, outliving the shell. */
private val ShellLists = mutableMapOf<String, LazyListState>()

/** Now Playing's room below the row: 0 closed, 1 open. Follows the finger 1:1, then springs (open 0.9/380, close 1/450). */
private const val MINI_GONE = 0.2f // the rising room has covered the mini player by here: it fades meanwhile

private class Room(private val scope: CoroutineScope) {
    var p by mutableFloatStateOf(0f); private set
    var open by mutableStateOf(false); private set
    /** Under 1 only while Back uncovers the room ([show]). */
    var seen by mutableFloatStateOf(1f); private set
    private var job: Job? = null

    /** Open at once, fading in as the page over it fades away (Back from a page its sheet opened). */
    fun show() {
        job?.cancel()
        open = true; p = 1f; seen = 0f
        job = scope.launch { animate(0f, 1f, animationSpec = Motion2.fade()) { x, _ -> seen = x } }
    }

    fun to(open: Boolean, velocity: Float = 0f) {
        this.open = open
        job?.cancel()
        seen = 1f
        job = scope.launch {
            animate(p, if (open) 1f else 0f, velocity, if (open) Motion2.roomOpen<Float>() else Motion2.roomClose<Float>()) { x, _ -> p = x }
        }
    }

    fun drag(dy: Float, height: Float) { job?.cancel(); seen = 1f; p = (p - dy / height).coerceIn(0f, 1f) }
}

/**
 * Drags the room with the finger in screen space. The dragged element itself moves ([shift]: its layer's current
 * translation), so local positions are turned back into screen positions before taking the difference.
 */
private fun Modifier.roomDrag(room: Room, height: () -> Float, shift: () -> Float, density: Float) = pointerInput(room) {
    val vt = VelocityTracker()
    var last = 0f
    detectVerticalDragGestures(
        onDragStart = { vt.resetTracking(); last = it.y + shift() },
        onDragEnd = { val v = vt.calculateVelocity().y; room.to(RoomSettle.opens(room.p, v, density, room.open), -v / height()) },
        onDragCancel = { room.to(RoomSettle.opens(room.p, 0f, density, room.open)) },
    ) { ch, _ ->
        ch.consume()
        val abs = ch.position.y + shift()
        vt.addPosition(ch.uptimeMillis, Offset(0f, abs))
        room.drag(abs - last, height())
        last = abs
    }
}

/**
 * The shell: the pages row (Home · Library · Search, each with its own stack, sliding sideways in nav order), the
 * bottom row and title bars beside it, and the Now Playing room below. Opening the room, the row drifts up at 0.3×
 * and dims to 50%. Also owns Back, the Standby idle timer and the app-wide sheets (sign-in expired, update, what's new).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Shell(onCorner: () -> Unit) {
    val c = T2.c
    val nav = ShellNav
    val shell = remember { ShellState() }
    val sheets = remember(nav) { Sheets().also { nav.sheets = it } }
    DisposableEffect(sheets) { onDispose { if (nav.sheets === sheets) nav.sheets = Sheets() } } // what it holds dies with this shell
    val toasts = remember { Toasts() }
    val bd = rememberBackdrop()
    val glass = remember { GlassClock() }
    LaunchedEffect(bd) { glass.wake(1000); glass.run(bd) } // the first frames: the page fills in under the glass
    // back from the background (or the screen off): the glass records the page again
    val life = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(life) {
        val o = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) glass.wake(600) }
        life.lifecycle.addObserver(o)
        onDispose { life.lifecycle.removeObserver(o) }
    }
    val scope = rememberCoroutineScope()
    val room = remember { Room(scope) }
    var roomKept by remember { mutableStateOf(Kept()) } // the room's own state: Lyrics or Queue, where they were scrolled
    sheets.place = {
        if (!room.open) null else roomKept.let { k -> { (Playback.current != null).also { if (it) { roomKept = k; room.show() } } } }
    }
    Playback.genreHere = { if (room.open) null else nav.genre }
    LaunchedEffect(room.open) { if (room.open) nav.leave() }
    val thread = remember { CoverThread() }
    val reduced = reducedMotion()
    thread.enabled = !reduced
    val homeHeld by remember { derivedStateOf { room.p > 0f || nav.route != Route2.Root(Tab2.Home) || sheets.isOpen } }
    val roomUp by remember { derivedStateOf { room.p > 0f } } // holds the browse pages' wall still under Now Playing
    // phase 6: a page opens at its top (never at an old scroll), and counts as recently opened
    val open: (com.wetune.sources.Card, Origin?) -> Unit = { card, origin ->
        ShellLists.remove(Route2.Collection(card).key)
        if (!card.browseId.startsWith(IMPORT)) com.wetune.Settings.addRecent(card)
        val page = Route2.Collection(card, origin).also { it.fromPlayer = room.p > 0f } // Now Playing is still closing then
        if (nav.route.key != page.key) thread.open(page) // a second tap: that page is already there, or on its way
        nav.push(page)
    }
    val d = LocalDensity.current
    val focus = LocalFocusManager.current
    val lists = ShellLists
    fun listFor(key: String) = lists.getOrPut(key) { LazyListState() }

    // page moves: the glass follows every frame; a new tab starts unmerged and drops the search field's focus
    LaunchedEffect(nav.route) { glass.wake(1000) } // the whole slide, then the settle passes
    LaunchedEffect(nav.onSearchPage) { if (!nav.onSearchPage) focus.clearFocus() } // leaving the Search page (a tab, or a page opened from it) drops the field and the keyboard
    LaunchedEffect(nav.reselect) { if (nav.reselect > 0) { shell.merge = BarMerge.State(); lists[nav.route.key]?.animateScrollToItem(0) } }
    // the glass follows any list change (scrolls, programmatic ones, rows arriving), an image arriving and the song changing
    LaunchedEffect(Unit) { snapshotFlow { listFor(nav.route.key).layoutInfo }.collect { glass.wake(300) } }
    // (not while Now Playing covers it all: its queue's covers arriving re-blurred the hidden page; uncovered, it catches up)
    LaunchedEffect(Unit) { snapshotFlow { Triple(Glass2.changes, Playback.current, room.p >= 1f && room.seen >= 1f) }.collect { if (!it.third) glass.wake(400) } }
    // a drag or fling that ends at an edge moves no layout (only the overscroll stretch): keep the glass following while
    // the list is touched or flung, and through the stretch's settle after
    LaunchedEffect(Unit) {
        snapshotFlow { listFor(nav.route.key).isScrollInProgress }.collectLatest { moving ->
            if (moving) while (true) { glass.wake(300); kotlinx.coroutines.delay(250) } else glass.wake(800)
        }
    }
    // a plain page (settings, Search while typing): the glass tint rises so the shapes still show
    // (2026-12-11, the user: the frost and its cover tint went off at a page's end: the end of a page is no longer "plain")
    val plain = nav.route.plain || (nav.onSearchPage && shell.focused)
    LaunchedEffect(plain) { animate(bd.plain, if (plain) 1f else 0f, animationSpec = Motion2.fade()) { v, _ -> bd.plain = v } }
    // the system's Back hides the keyboard first: the field lets go of focus with it, so there's no dead press
    val imeUp = WindowInsets.isImeVisible
    var imeWas by remember { mutableStateOf(imeUp) }
    LaunchedEffect(imeUp) { if (Back2.dropFocus(imeWas, imeUp, shell.focused)) focus.clearFocus(); imeWas = imeUp }
    val slop = with(d) { BarMerge.SLOP_DP.dp.toPx() }
    val scroll = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                shell.merge = BarMerge.scroll(shell.merge, consumed.y, available.y, slop)
                glass.wake(300)
                return Offset.Zero
            }
        }
    }

    // Home's hero is the player: while at least half of it is on screen the mini player stays away
    val heroShown by remember {
        derivedStateOf { listFor(nav.route.key).layoutInfo.visibleItemsInfo.any { it.key == "hero" && it.offset + it.size / 2 > 0 } } // only Home: a mood page's top is "head", the mini player stays
    }
    val song = Playback.current
    LaunchedEffect(song == null) { if (song == null && room.open) room.to(false) }
    LaunchedEffect(nav.askRoom) {
        if (!nav.askRoom) return@LaunchedEffect
        // opened from closed: the saved song is on its way; none after a while, forget it
        if (kotlinx.coroutines.withTimeoutOrNull(5_000) { snapshotFlow { Playback.current }.first { it != null } } != null) {
            if (AlwaysOn.on) AlwaysOn.exit()
            sheets.hide()
            room.to(true)
        }
        nav.askRoom = false
    }
    val bars = WindowInsets.systemBarsIgnoringVisibility.asPaddingValues() // the same when Now Playing or Standby hide the bars: no jump under them
    val top = bars.calculateTopPadding()
    val navBottom = bars.calculateBottomPadding()
    val rowBottom = BarGeometry.rowBottom(navBottom.value).dp
    val pagePad = PaddingValues(top = top, bottom = rowBottom + BarGeometry.height(compactNavbar(), song != null).dp + Space2.gutter)
    val groupPad = PaddingValues(top = top + Space2.s + Ctl.BAR + Space2.s, bottom = pagePad.calculateBottomPadding())
    fun pageCtx() = PageCtx(::listFor, pagePad, groupPad, open, nav, shell, sheets, onCorner)
    // Now Playing open: the status bar hides when the setting says so (the room lays out as if it were there, so nothing jumps)
    com.wetune.ui.player.HideStatusBar(room.open && (Settings.npHideStatus && com.wetune.ui2.np.RoomShown.resting || com.wetune.ui2.np.RoomShown.bare) && !AlwaysOn.on) // Queue, Audio, Lyrics without their cover: shown; full-screen lyrics: hidden with their chrome
    // the room is always dark (cover-coloured): light status bar icons once it covers the top, the theme's again after
    val roomTop by remember { derivedStateOf { room.p > 0.5f || nav.route.alwaysDark } }
    val view = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(roomTop, c.dark) {
        val w = (view.context as? android.app.Activity)?.window
        val bars = w?.let { androidx.core.view.WindowCompat.getInsetsController(it, view) }
        if (roomTop) bars?.isAppearanceLightStatusBars = false
        onDispose { bars?.isAppearanceLightStatusBars = !c.dark }
    }
    // every page change (a tab, a push, Back) starts the row unmerged: the merge follows the page you're on, never the last one
    LaunchedEffect(nav.route.key) {
        shell.merge = BarMerge.State()
    }

    // the frost's colour, one rule for every frosted thing (2026-12-11, the user): a page with its own cover (album, artist,
    // playlist, shelf, mood) and Now Playing take that cover's; Home, Library, Search, settings… the song playing; nothing
    // loaded, the neutral frost. Sheets about something take their subject's (SheetHost)
    com.wetune.ui2.kit.rememberHaze(Playback.current?.art).let { h -> // Now Playing's backdrop, ready before it opens
        val ctx = androidx.compose.ui.platform.LocalContext.current; val melts = com.wetune.ui2.kit.Melts.on
        LaunchedEffect(h, melts) { if (melts && h != null) com.wetune.ui2.kit.Melts.load(ctx, h) }
    }
    val songTint = rememberPageTint(Playback.current?.art)
    val pageTint = if (room.open) songTint else Chrome2.tint[nav.route.key] ?: songTint
    val frostState = androidx.compose.animation.animateColorAsState(pageTint ?: c.frost.copy(alpha = 1f), Motion2.fade(), label = "frost")
    val frost = remember(frostState) { { frostState.value } } // read at draw time: the colour animates without recomposing
    CompositionLocalProvider(LocalFrostTint provides frost, LocalOpenRoom provides { room.to(true) }) { SheetHost(sheets, toasts, dark = if (nav.route.alwaysDark) true else null) { CompositionLocalProvider(LocalCoverThread provides thread, LocalOpenCard provides { card -> open(card, null) }, LocalHomeHeld provides { homeHeld }, com.wetune.ui2.kit.LocalRoomUp provides { roomUp }) {
        BoxWithConstraints(
            Modifier.fillMaxSize() // Root2 paints the background once
                // every touch (seen, never taken) restarts Standby's idle timer
                .pointerInput(Unit) { awaitPointerEventScope { while (true) { awaitPointerEvent(PointerEventPass.Initial); AlwaysOn.lastTouch = SystemClock.uptimeMillis() } } },
        ) {
            val h = constraints.maxHeight.toFloat()
            val drift = { -room.p.coerceIn(0f, 1f) * room.seen * h * Motion2.ROOM_DRIFT }
            thread.drift = drift

            // the row above: pages, their title bar and the bottom row move and dim together
            Box(Modifier.fillMaxSize().graphicsLayer { translationY = drift(); alpha = if (room.p >= 1f && room.seen >= 1f) 0f else 1f }.onPlaced { thread.rowFrame = it }) {
                // one transition moves the pages and what floats over them (the title bars, Search's field): they can't drift apart
                val pages = updateTransition(nav.route, label = "pages")
                val searchGone = nav.searchGone(pages.currentState)
                LaunchedEffect(searchGone) { if (searchGone) { shell.clearSearch(); lists.remove(Route2.Root(Tab2.Search).key) } }
                Box(Modifier.fillMaxSize().backdropSource(bd).background(c.bg).nestedScroll(scroll)) {
                    pages.AnimatedContent(
                        contentKey = { it.key },
                        transitionSpec = { pageMove(reduced, nav) }, // phase 6: shared with the title bar
                    ) { r ->
                        // playlist, album and artist pages are the cover-coloured dark look in either theme (2026-12-11, the user)
                        CompositionLocalProvider(LocalThreadPage provides r.key) { Theme2(dark = if (r.alwaysDark) true else null) { OnField(r) {
                            Box(Modifier.fillMaxSize()) {
                                // pages without their own cover art: the colour of the song's cover at the top (theirs paint over it anyway)
                                val art = if (r is Route2.Month || r is Route2.Year || r is Route2.Ten) Chrome2.wash[r.key] else song?.art
                                val washed = Settings.bgWash && !r.alwaysDark && r !is Route2.Mood && !(r is Route2.Group && !r.plain) && r != Route2.Login && r != Route2.SpotifyLogin && art != null // Look › Colour wash
                                val ground = if (r.plain) rememberGround() else null // its tabs' frost looks through it
                                Box(Modifier.fillMaxSize().then(if (ground != null) Modifier.backdropSource(ground) else Modifier).background(T2.c.bg)) { if (washed) { val l = listFor(r.key); val seen = remember(l) { HashMap<Int, Int>() }; CoverWash(art, Modifier.graphicsLayer { translationY = washTop(l.layoutInfo, seen, size.height) }) } }
                                // phase 6: the real screens (Routes2.kt)
                                CompositionLocalProvider(LocalGround provides ground) { ShellPage(r, pageCtx()) }
                            }
                        } } }
                    }
                    // the tile → header cover: above the pages, under the title bar and the bottom row
                    OpenOverlay(thread, nav.route.key)
                }
                // the top: the page fades out under the status bar (Home scrolled, board 3). Same on every page: at its top a
                // page keeps its wash or photo bare behind the status bar until it scrolls (2026-12-24, the user: the tabs' strip
                // at rest drew a black band over the wash there)
                val under by remember { derivedStateOf { val l = listFor(nav.route.key); statusScrim(l.firstVisibleItemIndex, l.firstVisibleItemScrollOffset) } }
                val scrim by animateFloatAsState(if (under) 1f else 0f, Motion2.fade(), label = "scrim")
                // only the status bar is solid: the title bar is floating pieces now (2026-12-11, no full-width band behind them)
                // the blur fades from full at the screen top to nothing at 3/4 of the status bar's height (the user, 2026-12-11)
                val reach = top * 0.75f
                val solid = 0f
                // 2026-12-11, the user: a blur that fades, not a dark band (the frost's blur, its cover tint lightly)
                Box(Modifier.fillMaxWidth().height(reach).frostFade(bd, solid) { scrim })
                // the glass title bar of a pushed page: beside the page, never inside its own backdrop
                // phase 6: it slides with its page (the same move), carries the page's ⋯, and hides in playlist edit mode
                // no size transform: it would clip the pieces to the bar's height while they move
                pages.AnimatedContent(contentKey = { it.key }, transitionSpec = { pageMove(reduced, nav) using null }) { r ->
                    val title = routeTitle(r)
                    if (title != null && Chrome2.hidden[r.key] != true) {
                        val l = listFor(r.key)
                        val scrolled by remember(l) { derivedStateOf { Chrome2.titleUnder[r.key] ?: (l.firstVisibleItemIndex > 0 || l.firstVisibleItemScrollOffset > 0) } }
                        Theme2(dark = if (r.alwaysDark) true else null) { OnField(r) { TitleBar(bd, title, scrolled, Modifier.padding(top = top + Space2.s), fixed = r.barTitle, onBack = { nav.back() }, onMore = Chrome2.more[r.key]) } }
                    } else if (r == Route2.Root(Tab2.Search)) SearchChrome(bd, shell, listFor(r.key), top)
                    else if (r == Route2.Root(Tab2.Home)) HomeChrome(bd, listFor(r.key), top) { pageCtx().showYou() }
                    else if (r == Route2.Root(Tab2.Library)) LibraryChrome(bd, listFor(r.key), top)
                    else Spacer(Modifier.fillMaxWidth())
                }
                if (nav.route != Route2.Login && nav.route != Route2.SpotifyLogin && nav.route !is Route2.Share) {
                    val ime = WindowInsets.ime
                    val lift = remember { DockLift() }
                    BottomRow(
                        bd, shell, nav,
                        Modifier.align(Alignment.BottomCenter).padding(horizontal = Space2.gutter).padding(bottom = rowBottom)
                            // typing on a page: the row rides just above the keyboard; on Search the field is at the top, the row stays down; a sheet's keyboard leaves it be
                            .offset {
                                val up = lift.at(maxOf(0, ime.getBottom(this) + Space2.gutter.roundToPx() - rowBottom.roundToPx()), sheets.stack.isNotEmpty())
                                IntOffset(0, if (nav.onSearchPage) 0 else -up)
                            },
                        miniDrag = Modifier.roomDrag(room, { h }, drift, d.density),
                        hideMini = heroShown,
                        covered = { com.wetune.ui2.np.Room2.part(room.p, 0f, MINI_GONE) * room.seen },
                        onOpenRoom = { room.to(true) },
                    )
                }
            }

            // the room below: dims the row as it rises 1:1 with the finger
            val shown by remember { derivedStateOf { room.p > 0f } }
            if (shown) {
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = room.p.coerceIn(0f, 1f) * room.seen * Motion2.ROOM_DIM }.background(Color.Black))
                val roomShift = { (1f - room.p.coerceAtMost(1f)) * h }
                Keep(roomKept) { com.wetune.ui2.np.NowPlayingRoom2(Modifier.graphicsLayer { translationY = roomShift(); alpha = room.seen }.roomDrag(room, { h }, roomShift, d.density)) { room.to(false) } }
            }
            SideEffect { com.wetune.ui2.np.RoomShown.up = { room.p >= 1f } }
            LaunchedEffect(shown) { if (!shown) roomKept = Kept() } // closed: the next opening starts at rest (a sheet that opened a page holds the old one)

            // a played page's cover on its way to the mini player: above the row and the room, below Standby
            ThreadOverlay(thread)
            com.wetune.ui2.np.PrepareCovers(shown)

            com.wetune.ui2.standby.StandbyHost(room.open) // phase 8: the idle timer, window, looks and gestures
        }
    } } }

    // Back: a sheet first (SheetHost), then Standby, the room, the search field, the page stack
    val back = Back2.step(room.open, AlwaysOn.on, shell.focused, nav.canGoBack)
    BackHandler(!sheets.isOpen && back != Back2.Step.None) {
        when (back) { Back2.Step.Room -> room.to(false); Back2.Step.Field -> focus.clearFocus(); Back2.Step.Page -> nav.back(); Back2.Step.None -> {} }
    }

    // the saved YouTube sign-in stopped working: offer to sign in again, once per launch
    val expired = Sync.expired
    var asked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(expired) { if (expired && !asked && nav.route != Route2.Login) { asked = true; val was = Settings.cookie; sheets.show(valid = { Sync.expired && Settings.cookie == was }) { ExpiredSheet { nav.push(Route2.Login) } } } }
    // a newer WeTune on GitHub (asked once a day), then, just updated, that version's notes once
    LaunchedEffect(Unit) { Updates.check(auto = true); Updates.checkWhatsNew() }
    val update = Updates.available
    LaunchedEffect(update) { if (update != null) sheets.show { UpdateSheet() } }
    val news = Updates.whatsNew
    LaunchedEffect(news) { if (news != null && Updates.available == null) sheets.show { WhatsNewSheet() } }
}

/**
 * [content] knows the colour page [r] sits on, when that is its cover's ([LocalPageField]); and has inks that read there; the page colour till it's known. A cover's known colour is
 * there from the first frame, on the buttons too: a collection's frost is its own, not the shell's, which is still fading from the song's.
 */
@Composable
private fun OnField(r: Route2, content: @Composable () -> Unit) {
    val cover = when (r) { is Route2.Collection -> PlaylistCovers.of(r.card.browseId) ?: r.card.art; is Route2.Shelf -> r.tracks.firstOrNull()?.art ?: r.cards.firstOrNull()?.art; else -> null }
    val field = if (r.coverField) Chrome2.tint[r.key] ?: rememberFootTint(cover) else null
    val c = T2.c
    val frost = animateColorAsState(field ?: c.frost.copy(alpha = 1f), Motion2.fade(), label = "pageFrost")
    val own = remember(frost) { { frost.value } }
    CompositionLocalProvider(
        LocalPageField provides if (r.coverField) field ?: c.bg else null,
        LocalColors2 provides remember(c, field) { field?.let { com.wetune.ui2.np.NpLook.inks(c, it) } ?: c },
        LocalFrostTint provides if (r is Route2.Collection || r is Route2.Shelf) own else LocalFrostTint.current, content = content,
    )
}

/** A page's ground recorded for the frost in the page ([LocalGround]); it redraws as the shell's glass does when a cover arrives or the song changes. */
@Composable
private fun rememberGround(): Backdrop {
    val bd = rememberBackdrop(plain = 1f)
    val clock = remember { GlassClock() }
    LaunchedEffect(bd) { clock.wake(1000); clock.run(bd) }
    LaunchedEffect(bd) { snapshotFlow { Glass2.changes to Playback.current }.collect { clock.wake(400) } }
    return bd
}

/**
 * Search's field and, with results, its filter pills: one unit under the page's "Search" title, rising with it to the top
 * as it scrolls away and pinned there. It moves with its page (2026-12-17, the user: it used to pop into place), but sits
 * beside it, so the field and the pills take the navbar's frost of the app backdrop.
 */
@Composable
private fun SearchChrome(bd: Backdrop, shell: ShellState, l: LazyListState, top: androidx.compose.ui.unit.Dp) =
    CompositionLocalProvider(LocalFrostTint provides calmFrostTint()) { // half the cover tint (2026-12-12, the user)
        val q = shell.query.trim()
        Box(Modifier.fillMaxSize()) { // the page's own size: the same slide, and nothing cut while it fades
            Column(
                Modifier.padding(top = top + Space2.s).offset {
                    val below = (SEARCH_TITLE - Space2.s).toPx()
                    IntOffset(0, if (l.firstVisibleItemIndex == 0) (below - l.firstVisibleItemScrollOffset).coerceAtLeast(0f).toInt() else 0)
                },
                verticalArrangement = Arrangement.spacedBy(Space2.s),
            ) {
                SearchBar(bd, shell, Modifier.padding(horizontal = Space2.gutter))
                if (q.isNotEmpty() && q == shell.submitted) CompositionLocalProvider(LocalChromeBackdrop provides bd) {
                    FilterRow(SearchSections.FILTERS, shell.filter.takeIf { it.first == q }?.second ?: 0) { shell.filter = q to it }
                }
            }
        }
    }

/**
 * A page without its own cover art (Home's feed, Library, Search, settings…): a faint hint of the active cover's hue (the song
 * playing; [washAt]; 2026-12-29, the user: not the picture itself) at the top, fading into the page
 * colour (2026-12-11, the user, ref 33). The page's scroll only moves it ([washTop], draw phase), so it rides up and away with the
 * page's top (2026-12-24, the user: it stuck to the top).
 */
@Composable
private fun CoverWash(art: String?, modifier: Modifier = Modifier) {
    val c = T2.c
    val top by androidx.compose.animation.animateColorAsState(rememberFootTint(art)?.let { washAt(it, c.bg) } ?: c.bg, Motion2.fade(), label = "wash")
    Box(modifier.fillMaxWidth().height(WASH_H).drawBehind { drawRect(Brush.verticalGradient(listOf(top, c.bg))) })
}

/**
 * The app's ground where its colour is strongest, at the screen's top: only the hue of the cover's [field], at one low lightness and
 * strength for every cover, next to the page's [bg] (2026-12-29, the user: "taking too much colour"; a bright cover lit up the app). A grey field: grey.
 */
internal fun washAt(field: Color, bg: Color): Color {
    val dark = bg.luminance() < 0.5f
    val (_, a, b) = Mesh.lab(field.toArgb())
    val chroma = if (Accent2.ofTint(field.toArgb(), dark) == null) 0f else if (dark) 0.016f else 0.010f
    return androidx.compose.ui.graphics.lerp(bg, Color(Mesh.lch(if (dark) 0.19f else 0.945f, chroma, kotlin.math.atan2(b, a))), WASH)
}

/**
 * Where the page's top is now (≤ 0, in px): item 0's offset, or worked back from the first item shown through the sizes
 * [seen] so far (by index). An item never seen above it: the wash is scrolled away ([hide] up). Never below 0: a pull
 * or overscroll doesn't detach it from the screen top.
 */
/** The frosted strip under the status bar: only once the page has scrolled; at its top the page shows bare there. */
internal fun statusScrim(firstIndex: Int, firstOffset: Int): Boolean = firstIndex > 0 || firstOffset > 0

internal fun washTop(info: androidx.compose.foundation.lazy.LazyListLayoutInfo, seen: HashMap<Int, Int>, hide: Float): Float {
    val items = info.visibleItemsInfo
    val first = items.firstOrNull() ?: return 0f
    items.forEach { seen[it.index] = it.size }
    var y = first.offset.toFloat()
    for (i in first.index - 1 downTo 0) {
        if (y <= -hide) break
        y -= (seen[i] ?: return -hide) + info.mainAxisItemSpacing
    }
    return y.coerceIn(-hide, 0f)
}

private val WASH_H = 360.dp
private const val WASH = 1f // the wash's strength: 1 = faint, 0.5 = almost none (2026-12-29)
