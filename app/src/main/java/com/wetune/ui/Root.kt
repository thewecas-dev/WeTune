package com.wetune.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.DraggableState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.exp
import kotlin.math.ln
import com.wetune.ui.player.NowPlaying
import com.wetune.ui.player.NowPlayingLayer
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource

/** The whole app: pages (blurred under the dock), the one dock, Now Playing above, and the shared sheet on top. */
@Composable
fun Root() = WeTheme {
    val c = WT.c
    val haze = remember { HazeState() }
    val pages = rememberSaveableStateHolder()
    NowPlaying.scope = androidx.compose.runtime.rememberCoroutineScope()
    // the moving cover is kept while Now Playing is closed, until the song changes or the queue is cleared
    val songId = com.wetune.Playback.current?.id
    androidx.compose.runtime.LaunchedEffect(songId) { com.wetune.ui.player.keepVideoCoverFor(songId) }
    // status / navigation bar icons follow the app's theme (not the phone's): dark icons on light, light on dark
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.SideEffect {
        (view.context as? android.app.Activity)?.window?.let { w ->
            androidx.core.view.WindowCompat.getInsetsController(w, view).apply { isAppearanceLightStatusBars = !c.dark; isAppearanceLightNavigationBars = !c.dark }
        }
    }
    CompositionLocalProvider(LocalHaze provides haze) {
        // every touch (seen, never taken) restarts the always-on idle timer
        Box(Modifier.fillMaxSize().background(c.bg).pointerInput(Unit) { awaitPointerEventScope { while (true) { awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial); com.wetune.ui.player.AlwaysOn.lastTouch = android.os.SystemClock.uptimeMillis() } } }) {
            // the tabs' row (pages and navbar), one group. Upright, Now Playing is the room below it: opening, the row
            // drifts up at 0.3× and its pages dim (the navbar rides the lid, Dock.kt). Moved by its layer only
            val upright = com.wetune.Playback.current != null && !com.wetune.ui.player.isWide()
            val navBottom = androidx.compose.foundation.layout.WindowInsets.navigationBars.getBottom(androidx.compose.ui.platform.LocalDensity.current)
            Box(Modifier.fillMaxSize().graphicsLayer {
                translationY = if (upright) com.wetune.ui.player.Parallax.row(Dock.lidTop(size.height, navBottom, this), NowPlaying.roomP) else 0f
            }) {
            Box(Modifier.fillMaxSize().hazeSource(haze).nestedScroll(Dock.scroll)) {
                Aura() // the light, grainy colour wash at the top of every page
                AnimatedContent(
                    targetState = Nav.route,
                    contentKey = { it.key },
                    transitionSpec = {
                        val px = 24
                        when (Nav.move) {
                            // the tabs are one row side by side: the next one slides in from its side
                            Nav.Move.Tab -> slideInHorizontally(Motion.push()) { it * Nav.tabStep } togetherWith slideOutHorizontally(Motion.push()) { -it * Nav.tabStep }
                            Nav.Move.Push -> (fadeIn(Motion.push()) + slideInHorizontally(Motion.push()) { px * 3 }) togetherWith
                                (fadeOut(tween(Motion.PUSH / 2)) + slideOutHorizontally(Motion.push()) { -px * 3 })
                            Nav.Move.Pop -> (fadeIn(Motion.push()) + slideInHorizontally(Motion.push()) { -px * 3 }) togetherWith
                                (fadeOut(tween(Motion.PUSH / 2)) + slideOutHorizontally(Motion.push()) { px * 3 })
                        }
                    },
                    label = "pages",
                ) { r -> pages.SaveableStateProvider(r.key) { Screen(r) } }
            }
            if (upright) Box(Modifier.fillMaxSize().graphicsLayer { alpha = com.wetune.ui.player.Parallax.DIM * NowPlaying.roomP }.background(Color.Black))
            DockHost()
            }
            NowPlayingLayer()
            com.wetune.ui.player.CustomizeHost() // over the dock and mini player, under the app's sheet
            SheetHost()
            com.wetune.ui.player.AlwaysOnHost()
        }
    }
    // the saved YouTube sign-in stopped working: offer to sign in again, once per launch
    val expired = com.wetune.youtube.Sync.expired
    var asked by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(expired) {
        if (expired && !asked && Nav.route !is Route.Login) { asked = true; Sheet.show { ExpiredSignInBody() } }
    }
    // a newer WeTune on GitHub: asked once a day; the sheet offers it
    androidx.compose.runtime.LaunchedEffect(Unit) { com.wetune.Updates.check(auto = true) }
    val update = com.wetune.Updates.available
    androidx.compose.runtime.LaunchedEffect(update) { if (update != null) Sheet.show { UpdateBody() } }
    // just updated: that version's notes, once (an available update's sheet goes first)
    androidx.compose.runtime.LaunchedEffect(Unit) { com.wetune.Updates.checkWhatsNew() }
    val news = com.wetune.Updates.whatsNew
    androidx.compose.runtime.LaunchedEffect(news) { if (news != null && com.wetune.Updates.available == null) Sheet.show { WhatsNewBody() } }
    BackHandler(enabled = Sheet.content == null && !NowPlaying.isOpen && Nav.canGoBack) { Nav.back() }
    BackHandler(enabled = Sheet.content == null && NowPlaying.isOpen) { NowPlaying.back() }
    BackHandler(enabled = Sheet.content != null) { Sheet.hide() }
}

@Composable
private fun Screen(r: Route) = when (r) {
    is Route.Root -> when (r.tab) {
        Tab.Home -> HomeScreen()
        Tab.Library -> LibraryScreen()
        Tab.Search -> SearchScreen()
        Tab.You -> YouScreen()
    }
    is Route.Collection -> CollectionScreen(r.card)
    is Route.Shelf -> ShelfScreen(r)
    is Route.Login -> LoginScreen()
    is Route.SpotifyLogin -> SpotifyLoginScreen()
    is Route.Settings -> SettingsScreen(r.page)
}

/** The app's one bottom sheet (song menus, pickers): the same frost as the navbar, over a dimmed screen. */
@Composable
private fun SheetHost() {
    val c = WT.c
    val content = Sheet.content
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val drag = remember { SheetDrag(scope, density) }
    androidx.compose.runtime.LaunchedEffect(content != null) { if (content != null) drag.reset() }
    AnimatedVisibility(content != null, enter = fadeIn(Motion.small()), exit = fadeOut(Motion.small())) {
        // the dim fades as the sheet is dragged down
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - drag.progress }.background(Color(0x66000000)).clickable(remember { MutableInteractionSource() }, null) { Sheet.hide() })
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(
            content != null,
            enter = slideInVertically(Motion.push()) { it } + fadeIn(Motion.small()),
            exit = slideOutVertically(tween(260, easing = Motion.Standard)) { it } + fadeOut(tween(260)),
        ) {
            // keep showing the last content while it slides away
            val shown = remember { mutableLast() }
            if (content != null) shown.value = content
            val hue = LocalAccent.current.takeOrElse { c.on }
            val rest = c.onTertiary.copy(alpha = 0.5f)
            // the screen's own corners, less the sheet's inset (concentric); flat frost: no shadow, no rim
            val shape = RoundedCornerShape(with(androidx.compose.ui.platform.LocalDensity.current) { com.wetune.ui.player.sheetRadiusPx(Space.s).toDp() })
            Column(
                Modifier.onSizeChanged { drag.height = it.height.toFloat() }.fillMaxWidth().widthIn(max = 560.dp).padding(Space.s).navigationBarsPadding()
                    .graphicsLayer { translationY = drag.offset; scaleY = drag.stretch; transformOrigin = TransformOrigin(0.5f, 1f) }
                    .nestedScroll(drag.nested)
                    .draggable(drag.state, Orientation.Vertical, onDragStarted = { drag.hold() }, onDragStopped = { drag.release(it) })
                    .frost(shape, overPlayer = true)
                    .clickable(remember { MutableInteractionSource() }, null) {}
                    .padding(top = Space.s, bottom = Space.m),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // the handle: 36 dp at rest, 56 dp in the cover hue while held (drawn only: the layout keeps its 56 dp box)
                Box(Modifier.padding(bottom = Space.s).size(56.dp, 5.dp).drawBehind {
                    val k = drag.held.value.coerceIn(0f, 1f)
                    val w = (36f + 20f * k).dp.toPx()
                    drawRoundRect(lerp(rest, hue, k), Offset((size.width - w) / 2, 0f), Size(w, size.height), CornerRadius(size.height / 2))
                })
                // sideways a long menu outgrows the screen's height: it scrolls (pulled down at its top, the sheet follows)
                // tiles and buttons in the sheet step off the sheet's frost, not the page
                androidx.compose.runtime.CompositionLocalProvider(LocalSurfaceBase provides frostBase()) {
                    if (com.wetune.ui.player.isWide()) Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) { shown.value?.invoke() }
                    else shown.value?.invoke()
                }
            }
        }
    }
}

/**
 * The sheet's drag (option A, Stretch): it follows the finger down and closes past 30% of its height or at 0.6 dp/ms,
 * else springs back (0.75 / 600). Pulled up, it stretches from the bottom (at most 5%, back 0.6 / 600) instead of
 * moving. An inner list scrolls first; the sheet only moves once the list is at its top ([nested]).
 */
private class SheetDrag(private val scope: CoroutineScope, density: Density) {
    var height = 1f
    var offset by mutableFloatStateOf(0f); private set
    var stretch by mutableFloatStateOf(1f); private set
    val held = Animatable(0f)
    val progress get() = (offset / height.coerceAtLeast(1f)).coerceIn(0f, 1f)
    private var pull = 0f // the finger's travel from rest; below 0 an upward pull, shown as the stretch
    private var holding = false
    private var settle: Job? = null
    private val fast = with(density) { 600.dp.toPx() } // 0.6 dp/ms, in px/s
    private val give = with(density) { 120.dp.toPx() }

    val state = DraggableState { move(it) }

    fun reset() { settle?.cancel(); holding = false; pull = 0f; offset = 0f; stretch = 1f; scope.launch { held.snapTo(0f) } }

    fun hold() {
        settle?.cancel(); holding = true
        pull = if (stretch > 1f) give * ln(1f - ((stretch - 1f) / 0.05f).coerceAtMost(0.99f)) else offset
        scope.launch { held.animateTo(1f, spring(1f, 700f)) }
    }

    fun move(delta: Float) {
        pull += delta
        offset = pull.coerceAtLeast(0f)
        stretch = if (pull < 0f) 1f + 0.05f * (1f - exp(pull / give)) else 1f
    }

    fun release(v: Float) {
        holding = false
        scope.launch { held.animateTo(0f, spring(1f, 300f)) }
        settle = scope.launch {
            launch { animate(stretch, 1f, animationSpec = spring(0.6f, 600f)) { s, _ -> stretch = s } }
            if (offset > 0f && (offset > 0.3f * height || v > fast)) {
                animate(offset, height, v.coerceAtLeast(0f), spring(1f, 420f)) { y, _ -> offset = y }
                Sheet.hide()
            } else if (offset > 0f) animate(offset, 0f, v, spring(0.75f, 600f)) { y, _ -> offset = y }
        }
    }

    val nested = object : NestedScrollConnection {
        // the sheet out of place moves back first, up to rest, before the list scrolls
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (!holding || source != NestedScrollSource.UserInput) return Offset.Zero
            val take = if (available.y < 0f && pull > 0f) maxOf(available.y, -pull) else if (available.y > 0f && pull < 0f) minOf(available.y, -pull) else 0f
            move(take); return Offset(0f, take)
        }
        // what the list couldn't scroll (it's at its top, or its end): the sheet takes it
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.UserInput || available.y == 0f) return Offset.Zero
            if (!holding) hold()
            move(available.y); return Offset(0f, available.y)
        }
        override suspend fun onPreFling(available: Velocity): Velocity {
            if (!holding) return Velocity.Zero
            release(available.y); return available
        }
    }
}

private fun mutableLast() = androidx.compose.runtime.mutableStateOf<(@Composable () -> Unit)?>(null)
