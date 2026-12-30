package com.wetune.ui2.np

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.snap
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.luminance
import com.wetune.Playback
import com.wetune.Settings
import com.wetune.ui.player.NowPlaying
import com.wetune.ui.player.VideoCover
import com.wetune.ui.player.videoCheckedFor
import com.wetune.ui2.*
import com.wetune.ui2.kit.*
import com.wetune.ui2.standby.Standby2
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.clipRect
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Now Playing, one room (np4: the user's controls board, 2026-12-11). Resting: the art fills the top of the room and fades
 * into its album page's colour ([Haze.field]), which fills the rest; under it the title row, the seek bar and the transport, and the room capsule
 * Lyrics · Audio · Queue on the navbar's line. Lyrics (also a swipe up) or Queue: all of that
 * gives way to Lyrics | the mini player | Queue, the list and the room's labelled tools at the top, in one move upwards; nothing shrinks
 * (2026-12-17, the user). Audio: the controls stay; the art gives way to
 * Overview · Source · Pipeline. Swipe down or Back returns. Tap the art: Cover ↔ Canvas (none: a nudge and a tick); while
 * the Canvas shows, the top-right button grows it to the full-screen immersive view (over Lyrics: full-screen lyrics). Long-press: Standby. Always dark.
 * [modifier] carries the shell's rise and its drag (which closes the room from resting); [onClose] closes it.
 */
@Composable
fun NowPlayingRoom2(modifier: Modifier, onClose: () -> Unit) = Theme2(dark = true) { Room(modifier, onClose) }

@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
private fun Room(modifier: Modifier, onClose: () -> Unit) {
    val t = Playback.current ?: return
    val roomSong = rememberRoomSong()
    val own = roomSong(t) // whose picture and colours the room wears
    val dark = T2.c
    val colours = remember { mutableStateOf(dark) } // the room's, on this song's field ([NpLook.inks])
    val c = colours.value
    val d = LocalDensity.current
    val screen = LocalScreenCorner.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val sheets = LocalSheets.current
    val toasts = LocalToasts.current
    val openCard = LocalOpenCard.current
    // a page from Now Playing (Go to album / artist, the artist name): the room closes and the page opens on the row above
    val openPage: (com.wetune.sources.Card) -> Unit = { card -> onClose(); openCard(card) }
    fun openArtist(t: com.wetune.sources.Track) { scope.launch {
        val card = withContext(Dispatchers.IO) { runCatching { com.wetune.youtube.YouTube.links(t.ref) }.getOrDefault(emptyList()) }.firstOrNull { it.subtitle == "Artist" }
        if (card != null) openPage(card) else toasts.show("No artist page for this song")
    } }

    var ui by rememberSaveable { mutableStateOf(Room2.Ui()) } // kept while a page opened from a sheet here is up (Shell's [Keep]); else it starts at rest
    var shown by remember { mutableStateOf(Room2.shown(Room2.Mode.Lyrics, ui, settled = false)) } // what fills the room while it rises and settles back
    val k = remember { Animatable(if (Room2.compact(ui.mode)) 1f else 0f).apply { updateBounds(0f, 1f) } } // 0 resting … 1 risen
    val imm = remember { Animatable(if (ui.immersive) 1f else 0f) } // the Canvas grown to the full room
    val au = remember { Animatable(if (ui.mode == Room2.Mode.Audio) 1f else 0f).apply { updateBounds(0f, 1f) } } // Audio: the art gives way to the tabs and the audio content; the controls stay
    val reduced = reducedMotion() // every movement becomes a fade

    fun set(next: Room2.Ui) {
        if (ui.immersive && !next.immersive) NowPlaying.immersiveAutoFor = Playback.current?.id // left by hand: auto leaves this song be
        ui = next
        shown = Room2.shown(shown, next, settled = false)
        scope.launch {
            // what comes in is composed first: that one long frame used to swallow most of the move, so it read as a cut (2026-12-17, the user)
            if (k.value == 0f || k.value == 1f) repeat(2) { withFrameNanos {} }
            k.animateTo(if (Room2.compact(ui.mode)) 1f else 0f, if (reduced) Motion2.fade() else Motion2.cross()) // Lyrics and Queue take the controls' place; Audio doesn't
            shown = Room2.shown(shown, ui, settled = k.value == 0f) // settled at rest: the next swipe up shows Lyrics, never the last room
        }
    }
    val uiNow by rememberUpdatedState(ui)
    val away = { (k.value + au.value).coerceAtMost(1f) } // how far the resting cover has given way: from Audio to Lyrics the two add up, so it never shows in between
    LaunchedEffect(ui.mode == Room2.Mode.Audio) { repeat(2) { withFrameNanos {} }; au.animateTo(if (ui.mode == Room2.Mode.Audio) 1f else 0f, if (reduced) Motion2.fade() else Motion2.cross()) }
    LaunchedEffect(ui.immersive) { imm.animateTo(if (ui.immersive) 1f else 0f, Motion2.glide()) }

    // Cover ↔ Canvas: the last tap holds for every song and across launches (2026-12-11, the user: it came back on its own)
    val showCanvas = Settings.npCanvasShown
    SideEffect { NowPlaying.videoOn = showCanvas }
    val hasCanvas = Settings.npVideoCover && NowPlaying.videoFor == t.id
    val canvasOn = hasCanvas && showCanvas
    // read at tap time: the tap detector outlives a recomposition, so a captured value would flip the same way twice
    fun toggleCanvas() { val on = !Settings.npCanvasShown; Settings.npCanvasShown = on; NowPlaying.videoOn = on }
    val hasCanvasNow by rememberUpdatedState(hasCanvas)
    var nudge by remember { mutableStateOf(false) } // "No Canvas for this song", on the art
    /** A tap on the resting art. */
    fun tapArt() { when (Room2.tapArt(Settings.npVideoCover, hasCanvasNow)) { true -> toggleCanvas(); false -> nudge = true; null -> return }; haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    LaunchedEffect(t.id, canvasOn, ui.mode) {
        if (Settings.npImmersiveAuto && canvasOn && ui.mode == Room2.Mode.Rest && !ui.immersive && NowPlaying.immersiveAutoFor != t.id) set(Room2.immersive(ui, true))
    }
    LaunchedEffect(t.id, canvasOn, videoCheckedFor, Settings.npVideoCover) { if (Room2.videoGone(ui, canvasOn, Settings.npVideoCover, videoCheckedFor == t.id)) { ui = ui.copy(immersive = false) } }

    // the full-screen button shows ([chrome]) and fades after [CHROME_MS] still; a tap brings it back, and while it's hidden
    // that first tap only reveals it (2026-12-11, the user). [zones]: the full-screen lyric line and mini players, in px
    var chrome by remember { mutableStateOf(true) }
    var poke by remember { mutableIntStateOf(0) }
    LaunchedEffect(chrome, poke) { if (chrome) { delay(CHROME_MS); chrome = false } }
    // full screen (lyrics and the Canvas alike, one rule) starts bare: only the mini player; resting, the button shows, then fades
    LaunchedEffect(ui.full, ui.immersive, canvasOn) { chrome = !(ui.full || ui.immersive); poke++ }
    // full screen: the tools, the side buttons and the leave button show and hide with [chrome]
    val chromeIn by animateFloatAsState(if (chrome) 1f else 0f, if (reduced) snap() else Motion2.fade(), label = "chrome")
    // Look › Cover in lyrics, where the room is tall enough ([RoomGeo.coverRoom]): its tools lie over the cover: they show as the page opens and at a touch, then fade too
    val coverOn = Settings.lyricsCover && RoomShown.coverFits
    val coverOnNow by rememberUpdatedState(coverOn)
    LaunchedEffect(ui.mode, coverOn) { if (coverOn && ui.mode == Room2.Mode.Lyrics && !ui.full) { chrome = true; poke++ } }
    val ctxRoom = LocalContext.current
    val spoken = remember { ctxRoom.getSystemService(android.view.accessibility.AccessibilityManager::class.java)?.isTouchExplorationEnabled == true } // TalkBack: nothing hides from it
    val toolsIn by animateFloatAsState(if (Room2.lyricTools(ui, coverOn, chrome || spoken)) 1f else 0f, if (reduced) snap() else Motion2.fade(), label = "tools")
    val cov = animateFloatAsState(if (coverOn && !ui.full) 1f else 0f, if (reduced) snap() else Motion2.glide(), label = "cover") // full screen: the lines have the whole height
    val zones = remember { arrayOfNulls<Rect>(3) }
    val canvasNow by rememberUpdatedState(canvasOn)
    val corner = Room2.corner(ui, canvasOn) // the top-right button: it enters and leaves full screen in one place (2026-12-17, the user)
    // the status bar hides on the resting room and over the lyrics' cover; Lyrics without it, Queue and Audio show it (the shell reads this)
    SideEffect { RoomShown.resting = Room2.restingBar(ui, coverOn); RoomShown.bare = (ui.full || ui.immersive) && !chrome } // full screen: the status bar goes with the rest
    DisposableEffect(Unit) { onDispose { RoomShown.resting = true; RoomShown.bare = false } }

    // the nudge (no Canvas) and the one-time Standby hint, both on the art
    LaunchedEffect(nudge) { if (nudge) { delay(NUDGE_MS); nudge = false } }
    var hint by remember { mutableStateOf(!Settings.standbyHintSeen) }
    LaunchedEffect(Unit) { if (hint) { Settings.standbyHintSeen = true; delay(HINT_MS); hint = false } }
    // "Tap for Canvas", there too: this song's video is loaded behind the chosen cover ([VideoCover] loads it whichever shows), so a tap plays it
    var tapNote by remember { mutableStateOf(false) }
    fun canvasReady() = Room2.canvasReady(Settings.npVideoCover, Settings.npCanvasShown, hasCanvasNow && com.wetune.ui.player.HeldVideo.let { it.shown && it.level != null }, Settings.npVideoWifiOnly) { com.wetune.ui.player.onWifi(ctxRoom) }

    // Back: immersive, full-screen lyrics, the tray, the risen room; then the shell closes the room
    BackHandler(Room2.back(ui) != Room2.Back.None && !Standby2.on && sheets?.isOpen != true) { set(Room2.afterBack(uiNow)) }

    var roomH by remember { mutableFloatStateOf(1f) }
    // a pull down past the top of the lyrics, queue or audio list goes back
    val pullPx = with(d) { PULL.toPx() }
    var glassUntil by remember { mutableLongStateOf(0L) } // the frost follows the lists' scroll until then (uptime ms)
    val pull = remember {
        object : NestedScrollConnection {
            var acc = 0f
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput) { if (available.y > 0f) acc += available.y else if (consumed.y != 0f) acc = 0f }
                if (consumed.y != 0f) glassUntil = android.os.SystemClock.uptimeMillis() + GLASS_FOLLOW_MS
                return Offset.Zero
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (acc > pullPx && uiNow.mode != Room2.Mode.Rest) set(Room2.pullDown(uiNow))
                acc = 0f
                return Velocity.Zero
            }
        }
    }

    // the frost in the room (the navbar's material): it blurs the room's own background, tinted with the field
    val roomBd = rememberBackdrop()
    val fieldRef = remember { arrayOf<() -> Color?>({ null }) }
    val liveRef = remember { arrayOf<() -> Color?>({ null }) }
    val groundRef = remember { mutableStateOf<Color?>(null) }
    val pillRef = remember { mutableStateOf<Color?>(null) }
    val huesRef = remember { mutableStateOf<com.wetune.ui.CoverTone.Hues?>(null) } // the Canvas's, while it's the ground
    val glassRef = remember { arrayOf<() -> Color?>({ null }) } // the frost's own colour: the navbar's song tint (2026-12-12, the user)
    val stir = remember { { glassUntil = android.os.SystemClock.uptimeMillis() + GLASS_FOLLOW_MS } }
    CompositionLocalProvider(LocalColors2 provides c, LocalRoomStir provides stir, LocalRoomBackdrop provides roomBd, LocalFrostTint provides { fieldRef[0]() }, LocalRoomField provides { liveRef[0]() }, LocalRoomGlassTint provides { glassRef[0]() }, LocalRoomGround provides { groundRef.value }, LocalPillGround provides { pillRef.value }, LocalCanvasHues provides { huesRef.value }) {
        BoxWithConstraints(
            modifier.fillMaxSize().clip(RoundedCornerShape(topStart = screen, topEnd = screen)).nestedScroll(pull)
                // any touch puts the Standby hint and "Tap for Canvas" away
                .pointerInput(Unit) { awaitPointerEventScope { while (true) { awaitPointerEvent(PointerEventPass.Initial); if (hint) hint = false; tapNote = false; glassUntil = android.os.SystemClock.uptimeMillis() + GLASS_FOLLOW_MS } } } // and the frost follows what a finger moves (a drag in the queue, a tap)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        val st = uiNow
                        val fs = st.full || st.immersive
                        if (!fs && !(coverOnNow && st.mode == Room2.Mode.Lyrics) && !(canvasNow && k.value == 0f && au.value == 0f)) return@awaitEachGesture
                        if (chrome) { poke++; return@awaitEachGesture } // shown: a touch keeps it a while longer
                        chrome = true
                        // full screen: a touch only reveals, except on the mini player (lyrics: [zones] 2, Canvas: 1), which never
                        // hides. Resting, a tap on the art reveals the button AND toggles cover ↔ Canvas (2026-12-12, the user)
                        val reveal = Room2.revealOnly(fs, if (st.full) zones[2]?.contains(down.position) == true else zones[1]?.contains(down.position) == true || zones[0]?.contains(down.position) == true) // the lyric line scrolls at once too
                        if (!reveal) return@awaitEachGesture
                        down.consume()
                        do { val ev = awaitPointerEvent(PointerEventPass.Initial); ev.changes.forEach { it.consume() } } while (ev.changes.any { it.pressed })
                    }
                }
                .onSizeChanged { roomH = it.height.toFloat() }
                .roomSwipe({ uiNow }, k, { roomH * TRAVEL }, d.density, onFollowStart = { shown = Room2.Mode.Lyrics }, onSet = ::set) { scope.launch { k.snapTo(it) } },
        ) {
            val wPx = constraints.maxWidth.toFloat()
            val hPx = constraints.maxHeight.toFloat()
            val ins = WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout) // "Hide status bar" doesn't move the room
            val dir = LocalLayoutDirection.current
            var panelFull by rememberSaveable { mutableFloatStateOf(PANEL_FULL) } // the resting controls + the gap + the room capsule
            val panelSlim = RoomGeo.DOCK // the open bar (a narrow room adds its second row, [RoomGeo.twoRow])
            // the sung line's row over the title: there for every song or, switched off, for none ([LyricSlot]). The cover's place goes by the setting, never by the lyrics
            val lineOn = Settings.npShowLine
            val slotLines = if (lineOn) lyricLinesOf(t) else null
            val ctl = NpControls.style(Settings.npRoomControls) // Look › Controls
            val ctlGap = NpStyleLook.ctlGap(ctl).dp // the controls over the dock row
            val bg = NpLook.background(Settings.npBackground) // Look › Background (read reactively)
            fun geoAt(extras: Float) = RoomGeo(
                maxWidth.value, maxHeight.value,
                with(d) { ins.getTop(this).toDp().value }, with(d) { ins.getBottom(this).toDp().value },
                with(d) { ins.getLeft(this, dir).toDp().value }, with(d) { ins.getRight(this, dir).toDp().value },
                panelFull, panelSlim, extras, square = Settings.npCover == "square", edge = Settings.npCover == "edge", // Look › Cover style
                font = d.fontScale,
            )
            val geo = geoAt(0f) // without the line
            // and with it: only the art, its fade and the line sit elsewhere. Where the line's English doesn't fit (sideways on a short screen), the line alone
            val lineTwo = lyricRowH().let { h -> com.wetune.Translate.inline && geoAt(h.value).extrasShown }
            val lineH = lyricRowH(two = lineTwo).value // one height, always: loading, a short line, a long one ([InlineLyric]); with [com.wetune.Translate.inline], two rows
            val lineBox = maxOf(lineH, Space2.touch.value) // its touch area
            val geoLine = geoAt(lineH + lyricClear(lineTwo).value).takeIf { it.extrasShown } ?: geoAt(lineH)
            val geoNow = if (lineOn) geoLine else geo
            val framed = geo.cover != geo.art
            val edge = geo.edge // Edge to edge: square top, the foot rounded with the screen corner, no fade
            val frameCorner = Shape2.concentric(screen, RoomGeo.FRAME.dp) // the Square cover: concentric with the screen
            val colW = (geo.colRight - geo.colLeft).dp
            // the field: the colour the cover's album page has, eased in once it's known
            val kept = if (canvasOn) CanvasStill.of(t.id) else null
            val heldOk = remember(t.id, geo.foot) { booleanArrayOf(true) }.also { if (!canvasOn) it[0] = false } // once switched off it never cuts back in
            val held = remember(t.id, geo.foot) { kept }.takeIf { canvasOn && heldOk[0] } // only where the room opened (or turned) on the Canvas: switched on later, the video fades in over the cover
            val still = kept?.takeIf { held != null || com.wetune.ui.player.HeldVideo.let { v -> v.shown && v.url == it.url } } // the ground turns with the picture, never before it
            // the backdrop (and the tint) from the cover's small copy; a Canvas has its own ground, over whichever is set ([CanvasFoot])
            val coverHaze = rememberHaze(own.art)
            fun groundOf(id: String) = (RoomShown.canvas?.takeIf { it.first == id }?.second ?: CanvasStill.of(id)?.ground)?.takeIf { it.shape?.foot == geo.foot } // one made for another cover style isn't this one's
            val live = remember(t.id, geo.foot) { CanvasFoot(groundOf(t.id)?.foot) }
            /** How much of that ground there is now, as much as of the video itself. Read while drawing. */
            val grounded = { if (live.tail == null) 0f else canvasSeen(held != null) * live.seen }
            val neutral = NpStyleLook.neutralFrost(bg) // Midnight: no cover tint on the frost
            // the frost's tint: exactly the navbar's (Shell), so the mini player keeps its colour as the room opens
            val navTint = animateColorAsState(rememberPageTint(t.art)?.takeUnless { neutral } ?: c.frost.copy(alpha = 1f), Motion2.fade(), label = "navTint")
            glassRef[0] = remember { { navTint.value } }
            // the field: what lies behind the controls (sideways the open rooms keep the resting background)
            val lies = if (neutral || geo.wide || ui.mode == Room2.Mode.Rest) bg else NpLook.Background.Colour // upright the open rooms' ground is Cover colour's whatever is chosen
            val canvas = still?.takeIf { ui.mode == Room2.Mode.Rest } // the open pages all have the cover's colours (2026-12-30, the user)
            SideEffect { huesRef.value = canvas?.hues }
            val fieldTarget = if (neutral) Color.Black else coverHaze?.let { NpStyleLook.rise(lies, it.field) } ?: c.bg
            val field = animateColorAsState(fieldTarget, tween(FIELD_MS), label = "field")
            fieldRef[0] = remember { { field.value } }
            liveRef[0] = { live.field()?.let { androidx.compose.ui.graphics.lerp(field.value, it, grounded() * (1f - away())) } ?: field.value } // the badge's
            val ctx = LocalContext.current
            // without the line: asked for by its room, Translate (a taller line) had the cover loaded and faded in again (2026-12-28, the user: a flash)
            val coverPx = geo.image.maxDimension.dp.let { with(d) { it.roundToPx() } }
            val geoWith = geoAt((lyricRowH(two = Settings.lyricsLineEnglish) + lyricClear(Settings.lyricsLineEnglish)).value) // whether Translate is on or not
            val coverRoom = geoWith.coverRoom
            // one for every song, its line there or not; as last time till the controls are measured
            val upright = if (geo.square || geo.wide) 0f else TallArt.shape.takeIf { it > 0f && panelFull == PANEL_FULL } ?: TallArt.frame(TallArt.shape, (if (lineOn) geoWith else geo).cover.let { it.height / it.width })
            // the frame a cover is cut for, by its face ([TallArt.look]); 0: Square, or a Full width no taller than wide. Its place is the same in Full width and Edge to edge
            val tall = if (geo.square || geo.foot) upright else maxOf(1f, if (geo.wide) geo.cover.height / geo.cover.width else upright)
            val footSpec = RoomFoot(geoNow.share, neutral, if (geo.foot) tall else 0f, bg == NpLook.Background.Flow && geo.foot, bg == NpLook.Background.Melt && geo.foot) // no foot at rest: only the cover over the lyrics melts, on their ground
            SideEffect { RoomShown.coverFits = coverRoom; if (geo.foot || edge) TallArt.shape = upright }
            val footed = footSpec.takeIf { geo.foot || coverOn } // the cover over the lyrics melts whatever the resting one does
            // what shows of each song behind the controls ([CoverStack]): its picture, surface and background change as one
            fun softPage(x: com.wetune.sources.Track, note: Boolean = x.art == null, art: String? = roomSong(x).art) =
                CoverPage(null, null, null, knownHaze(art)?.field ?: com.wetune.ui.CoverTone.cachedFoot(art)?.let { Accent2.field(it, dark = true) } ?: fieldTarget, note = note)
            // Apple's tall picture ([TallLook]) shows only if it's known as the song comes ([TallArt]); found later, it waits for the song's next time. The cover's face doesn't wait
            fun appleOf(art: String?) = if (geo.foot) TallArt.apple(art, tall) else null // sideways a squarish screen's frame is tall enough for it too, but the cover itself is drawn there
            fun lookOf(art: String?) = TallArt.look(art, tall, appleOf(art))
            fun readyPage(x: com.wetune.sources.Track) = roomSong(x).art.let { CoverPages.ready(ctx, it, footed, coverPx, lookOf(it)) } ?: softPage(x)
            val stack = remember { CoverStack(CoverLayer(t.id, readyPage(t))) }
            // the old song's Canvas is gone with its song: its still stands in for it as it leaves
            val canvasWas = remember { arrayOfNulls<String>(1) }
            remember(t.id) {
                canvasWas[0]?.takeIf { id -> id != t.id && id == stack.top.id && !Room2.compact(uiNow.mode) } // over Lyrics or Queue it wasn't showing
                    ?.let { id ->
                    val s = CanvasStill.of(id); val foot = groundOf(id)?.foot
                    if (s != null && foot != null) {
                        stack.top.freeze(CoverPage(s.image, foot.takeIf { geo.foot }, stack.top.page.haze, foot.field, region = true))
                    }
                }
            }
            SideEffect { canvasWas[0] = if (canvasOn && com.wetune.ui.player.HeldVideo.shown) t.id else null }
            val dragged = remember { arrayOf({ false }) } // a finger has the cover (its swipe is made further down)
            // nothing moves and no Canvas plays; behind an open panel the resting cover is out of sight
            fun calm() = !stack.moving && !dragged[0]() && k.value.let { it == 0f || it == 1f } && au.value.let { it == 0f || it == 1f } && imm.value == 0f && RoomShown.up() && (com.wetune.ui.player.HeldVideo.level?.value ?: 0f) == 0f
            LaunchedEffect(t.id, own.art, footed, tall, coverPx) {
                val art = own.art
                val here = stack.top.id == t.id
                val shows = stack.top.takeIf { here }?.page?.tall
                val apple = if (shows == null || !geo.foot) appleOf(art) else shows.url?.takeIf { TallArt.fills(tall) } // for as long as it shows
                fun now() = TallArt.look(art, tall, apple)
                // the face is looked for as the song comes; a new song's page waits for it a moment, while the old one stands anyway, and so does another cover style's: one fade, not two
                val waits = !here || !stack.top.page.soft && (shows != null) != geo.foot
                val face = launch { if (art != null) TallArt.face(ctx, art, tall, apple) }
                val first = async { if (waits && art != null && TallArt.needsFace(art, tall, apple)) kotlinx.coroutines.withTimeoutOrNull(FACE_MS) { face.join() }; now() }
                stack.bring(t.id, Playback.step, { softPage(t) }, {
                    val look = first.await()
                    art?.let { CoverPages.small(ctx, it, footed, look) } ?: softPage(t, note = true).takeIf { art == null || com.wetune.youtube.tinyArt(art) != null } // no picture to be had: the note
                }, { art?.let { CoverPages.full(ctx, it, footed, coverPx, first.await()) } })
                if (art == null) return@LaunchedEffect
                suspend fun sharpen(look: TallLook) { if (footed != null) stack.top.takeIf { it.id == t.id && it.page.whole }?.let { l -> CoverPages.sharp(ctx, art, footed, coverPx, l.page, look)?.let { stack.show(t.id, it, 0) } } }
                val look = first.await()
                if (!face.isCompleted || TallArt.needsFace(art, tall, apple)) sharpen(look)
                face.join()
                TallArt.face(ctx, art, tall, apple) // its picture didn't come the first time: the cover's here now
                // found after its page was up: the page with its new place, picture and surface in one, fades in over it once; a slide would part the two at their seam
                val late = now()
                if (late != look) {
                    sharpen(look) // the wait may be long: a Canvas plays
                    val page = CoverPages.full(ctx, art, footed, coverPx, late)
                    snapshotFlow { stack.top.id == t.id && calm() }.first { it } // a swipe may have put the next song there already
                    page?.let { stack.show(t.id, it, 0) }
                }
                if (tall > 0f) TallArt.faceLog("shown${if (stack.top.page.tall?.url != null) ": Apple's tall picture" else ""} at ${(late.mid * 100).roundToInt()} %, ${if (late.mid == look.mid) "from the start" else "late: faded in"}")
                sharpen(late)
            }
            val footArt = stack.top.page.foot(true).takeIf { geo.foot }
            val under = if (canvas != null) (if (geo.foot) CoverTail.SEEN_LIGHTEST else CoverTail.CANVAS_LIGHTEST) else NpStyleLook.pillGround(lies, coverHaze, c.bg) // as drawn; a Canvas's: as light as it can get, so no ink flickers as it drifts
            // the songs either side, ready to show in one frame
            val beside = Playback.beside.map(roomSong)
            val miniPx = with(d) { MiniSizes.COVER.roundToPx() }
            SideEffect { RoomShown.cover = coverPx; RoomShown.share = geoNow.share }
            LaunchedEffect(t.id, beside, footed, tall, coverPx) {
                // at once, only the small copies (a few KB each): quick skips have a picture to show
                val next = listOfNotNull(Playback.after, Playback.later, Playback.before).mapNotNull { roomSong(it).art } // here: it reads the play counts, which only the main thread may
                withContext(com.wetune.ui.CoverTone.quiet) {
                    for (a in next) CoverPages.small(ctx, a, footed, lookOf(a))
                    if (tall > 0f) for (a in next) { val was = lookOf(a); TallArt.face(ctx, a, tall, appleOf(a)); lookOf(a).let { if (it != was) CoverPages.small(ctx, a, footed, it) } }
                }
                delay(PREPARE_MS)
                suspend fun prepare(a: String) { prepareRoom(ctx, a, footed, coverPx, miniPx); withContext(com.wetune.ui.CoverTone.quiet) { CoverPages.full(ctx, a, footed, coverPx, lookOf(a)) } }
                for (x in beside) x.art?.let { prepare(it) }
                if (footSpec.tall > 0f) for (x in beside + own) { val was = lookOf(x.art); TallArt.find(ctx, x); if (x !== own && lookOf(x.art) != was) x.art?.let { prepare(it) } }
                if (lineOn) Playback.beside.firstOrNull()?.let { n -> withContext(Dispatchers.IO) { runCatching { com.wetune.Lyrics.versions(n) } } } // so the next song knows its lyric row as it starts
            }
            // Full width's surface is still there behind the pill: the lighter of its two ends. Both eased: the Canvas and the cover change places as one fade
            val pillFoot = footArt.takeIf { canvas == null }
            val pillNow by animateColorAsState(pillFoot?.let { f -> geoNow.pillRows().map { f.over(under, it) }.maxByOrNull { it.luminance() } } ?: under, tween(FIELD_MS), label = "pill")
            SideEffect { groundRef.value = under; pillRef.value = pillNow; colours.value = NpLook.inks(dark, under) }
            // Lyrics colour: the cover's hues in fixed tones ([NpLook.sung])
            val coverHues = rememberHues(own.art)
            val hues = canvas?.hues ?: coverHues
            val sungKey = Settings.lyricsSung
            fun sungOn(h: com.wetune.ui.CoverTone.Hues?, on: Color) = NpLook.sung(sungKey, h)?.map { NpLook.reads(it, on) } // eased where it's drawn ([easeInk])
            val sung = remember(sungKey, hues, under) { sungOn(hues, under) }
            // the open pages' own: on the cover's ground, also while they rise over a Canvas's
            val coverUnder = NpStyleLook.pillGround(if (neutral || geo.wide) bg else NpLook.Background.Colour, coverHaze, c.bg)
            val sungPage = remember(sungKey, coverHues, coverUnder) { sungOn(coverHues, coverUnder) }
            // the queue's playing row; eased in the row itself ([QueueRoom]), or the whole room would be composed again each frame
            val accent = remember(coverHues, coverUnder, dark) { NpLook.mainHue(coverHues)?.let { NpLook.reads(Tint.calm(Accent2.accent(it, dark.dark), dark.text) ?: dark.text, coverUnder) } ?: dark.text }
            // Look › Background › Colour flow: the mesh's clock (seconds), read only while drawing. It runs on frames (so it
            // stops with the app hidden), pauses while Lyrics / Queue or the full-screen Canvas cover it, still under Reduce motion
            val flowT = remember { mutableFloatStateOf(0f) }
            val flowOn = bg == NpLook.Background.Flow && !reduced
            val grounded0 = rememberUpdatedState(grounded)
            LaunchedEffect(flowOn) {
                if (!flowOn) return@LaunchedEffect
                var last = -1L
                while (true) {
                    snapshotFlow { k.value < 1f && au.value < 1f && imm.value < 1f && grounded0.value() < 1f }.first { it } // nor under a Canvas's ground (sideways it's there again beside an open page, still)
                    withFrameMillis { now ->
                        if (last < 0L || now - last > FLOW_FRAME_MS * 4) last = now // resumed: no jump
                        if (now - last >= FLOW_FRAME_MS) { flowT.floatValue = (flowT.floatValue + (now - last) / 1000f) % FLOW_WRAP_S; last = now }
                    }
                }
            }
            // Look › Now Playing › Moving cover ([CoverDrift]): its clock (seconds), read only while drawing. It runs on frames while the cover
            // shows at rest: not with the app hidden, in Standby, while the room is dragged, or with Lyrics / Queue / Audio over it. A Canvas
            // has its own motion: the cover eases back to still under it (its surface is made for the frame as it is)
            val driftOn = Settings.npCoverDrift && CoverDrift.offered(Settings.npCover) && !reduced
            val driftT = remember { mutableFloatStateOf(0f) }
            val driftM = animateFloatAsState(if (driftOn && !canvasOn) 1f else 0f, if (driftOn) tween(CoverDrift.FADE_MS) else snap(), label = "drift")
            LaunchedEffect(driftOn) {
                if (!driftOn) return@LaunchedEffect
                var last = -1L
                while (true) {
                    snapshotFlow { k.value == 0f && au.value == 0f && imm.value == 0f && !canvasNow && !com.wetune.ui.player.AlwaysOn.on && RoomShown.up() }.first { it }
                    withFrameMillis { now ->
                        if (last < 0L || now - last > CoverDrift.FRAME_MS * 4) last = now // resumed: on from where it stopped
                        if (now - last >= CoverDrift.FRAME_MS) { driftT.floatValue += (now - last) / 1000f; last = now }
                    }
                }
            }

            val risen by remember { derivedStateOf { k.value > 0f || Room2.compact(uiNow.mode) } }
            // the frost over the lists (tools, the open bar) redraws with them: while a list scrolls, a lyric line changes
            // ([LocalRoomStir]), a finger is on the room or the song changes, as the shell's glass clock does under the navbar; still otherwise
            // (it used to tick every frame a song played: the room's blur redone 90 times a second for lyrics that move once a line)
            LaunchedEffect(t.id) { stir() } // the queue's rows move with a new song
            LaunchedEffect(risen, shown) {
                if (!risen) return@LaunchedEffect
                glassUntil = android.os.SystemClock.uptimeMillis() + GLASS_FOLLOW_MS // and while the page comes in
                while (true) {
                    if (android.os.SystemClock.uptimeMillis() < glassUntil) withFrameNanos { roomBd.tick += 1f }
                    else snapshotFlow { glassUntil > android.os.SystemClock.uptimeMillis() }.first { it }
                }
            }
            // where between Lyrics (0) and Queue (1) the room is: a finger sliding on the bar's two moves it
            val glide = if (risen) rememberTabGlide(if (shown == Room2.Mode.Queue) 1 else 0) else null
            val inBar by remember { derivedStateOf { k.value > 0.5f } }
            val rest by remember { derivedStateOf { k.value == 0f && imm.value == 0f && au.value == 0f } }
            // read through derived states, so a swipe or a glide redraws layers without recomposing the room every frame
            val videoLive by remember { derivedStateOf { (k.value < 1f && au.value < 1f) || imm.value > 0f } }
            val immOn by remember { derivedStateOf { imm.value > 0f } }
            val audioOn by remember { derivedStateOf { au.value > 0f || uiNow.mode == Room2.Mode.Audio } }
            val stepperIn by animateFloatAsState(if (ui.stepper && ui.mode == Room2.Mode.Lyrics) 1f else 0f, Motion2.fade(), label = "stepper")

            val pillH = Space2.l + Space2.xs
            // the "Playing from" row, the top-right button's and the tools' too: one place, whether the status bar shows just now or not ([PillGap.row])
            val rowTop = if (geo.wide) geo.top.dp + Space2.l
                else with(d) { PillGap.row(Settings.npHideStatus, WindowInsets.statusBarsIgnoringVisibility.getTop(this).toDp().value, WindowInsets.displayCutout.getTop(this).toDp().value) }.dp
            val toolsTop = rowTop + pillH / 2 - Space2.touch / 2 // the open room's tools: centred on the same line

            // the background (field or backdrop, art) is the frost's backdrop: every frosted surface in the room blurs it
            Box(Modifier.fillMaxSize().backdropSource(roomBd)) {
                // the art's region now (immersive: growing to the whole room), and the song change's move sideways
                // a finger moves whole pages: the song's own and, beside it, the one the swipe brings ([CoverStack])
                fun other(dir: Int): CoverLayer? = if (dir > 0) Playback.after?.let { CoverLayer(it.id, readyPage(it)) }
                    else if (Playback.prevRestarts) CoverLayer(t.id, stack.top.page) else Playback.before?.let { CoverLayer(it.id, readyPage(it)) }
                val sideRef = remember { arrayOfNulls<CoverLayer>(1) }
                val swipe = rememberSongSwipe(COVER_REACH, with(d) { wPx.toDp() }, skip = { dir ->
                    val old = stack.top; val new = sideRef[0] ?: other(dir)
                    if (new != null) {
                        stack.put(new)
                        if (dir > 0) Playback.next() else Playback.prev()
                        // the song never came: back to the one that plays
                        if (new.id != old.id) scope.launch { kotlinx.coroutines.withTimeoutOrNull(SKIP_MS) { snapshotFlow { Playback.current?.id }.first { it != old.id } } ?: stack.show(old.id, old.page, -dir) }
                    }
                }, can = { dir -> dir == 0 || dir < 0 || Playback.after != null })
                SideEffect { dragged[0] = { swipe.x.value != 0f } }
                val sideNow by remember(swipe) { derivedStateOf { if (swipe.x.value < 0f) 1 else if (swipe.x.value > 0f) -1 else 0 } } // what the finger uncovers: 1 the next song, -1 the one before
                val side = remember(sideNow, t.id, footed) { if (sideNow == 0) null else other(sideNow) }
                SideEffect { sideRef[0] = side }
                val drift = if (geo.wide || reduced) 0f else Room2.DROP * d.density
                val coverRect = { lerp(geoNow.cover.scale(d.density), Rect(0f, 0f, wPx, hPx), imm.value).translate(0f, -drift * away()) } // the sharp cover (Square: framed)
                // Full width: a Canvas lies past the frame, on under the controls ([CanvasShape]), and moves with it. Read as it's drawn
                val canvasRect = { aspect: Float -> CanvasShape.place(wPx, hPx, geoNow.cover.bottom * d.density, aspect, imm.value).translate(0f, -drift * away()) }
                // portrait: Lyrics, Queue and Audio fade their ground in over the art, at its size, drifting up a little, till it's hidden; sideways it stays
                val artAlpha = { if (geo.wide || (k.value < 1f && au.value < 1f)) 1f else 0f }

                // the frost over the pages follows them
                val onMove by remember(swipe) { derivedStateOf { stack.moving || swipe.x.value != 0f } }
                LaunchedEffect(onMove) { while (onMove) withFrameNanos { roomBd.tick += 1f } }
                // the Canvas showing: its first frame is kept ([CanvasStill]: its place while the room opens, the inks' colours), and the ground under it
                // follows it. The first time round the playing frames are read, one for each moment of its [CanvasLine], and it goes after them softly, two a
                // second ([CanvasFlow]); wherever the line is known it's played by the video's own position, with no delay and nothing read. Paused, covered or moving, it holds
                LaunchedEffect(live, canvasOn, geoNow.cover, geoNow.h) {
                    if (!canvasOn) return@LaunchedEffect
                    val video = com.wetune.ui.player.HeldVideo
                    var url: String? = null // null, or another video's: its first frame is taken even paused
                    fun still() = swipe.x.value == 0f && !stack.moving && RoomShown.up()
                    fun plays() = still() && rest && Playback.playing && !com.wetune.ui.player.AlwaysOn.on && com.wetune.ui2.moments.MomentOverlay.shown == null
                    /** [run], broken off as a page moves or the music pauses: the ground holds where it is, and goes on from there. */
                    suspend fun whilePlays(run: suspend kotlinx.coroutines.CoroutineScope.() -> Unit) = kotlinx.coroutines.coroutineScope {
                        val job = launch(block = run)
                        val stop = launch { snapshotFlow { plays() }.first { !it }; job.cancel() }
                        job.join(); stop.cancel()
                    }
                    var melt: kotlinx.coroutines.Job? = null
                    var heard = 0L // when the ground last heard a frame
                    while (true) {
                        snapshotFlow { video.shown && (plays() || url != video.url && still() && (rest || imm.value == 1f)) }.first { it } // nothing is copied while something moves
                        withFrameNanos {} // nor with the app hidden or the screen off
                        val of = video.url
                        val had = CanvasStill.of(t.id)?.takeIf { it.url == of }
                        if (had != null) url = of // paused, its ground is there already
                        val shape = CanvasShape.of(geoNow, video.aspect.takeIf { it > 0f } ?: CanvasShape.USUAL)
                        val w = shape.w; val h = shape.h
                        val line = CanvasLines.of(of, video.length, shape)
                        if (line != null && had != null && live.tail != null && plays()) {
                            val from = line.at(video.at()).toInt() // the player answers on the main thread only
                            withContext(Dispatchers.Default) { line.fill(from, CanvasLine.AHEAD + 2) }
                            if (video.url != of) continue // another video meanwhile: its frame isn't this one's
                            if (line.ready(line.at(video.at()), CanvasLine.AHEAD)) {
                                melt?.cancel()
                                whilePlays {
                                    val from = line.at(video.at())
                                    launch(Dispatchers.Default) { line.fill(from.toInt()) }
                                    live.follow(line, from)
                                    launch { live.finish() }
                                    while (video.url == of) {
                                        val at = line.at(video.at())
                                        if (!line.ready(at)) break // a moment not seen yet
                                        live.move(at)
                                        line.ground(at)?.let { g -> if (RoomShown.canvas?.second !== g) RoomShown.canvas = t.id to g }
                                        withFrameNanos {}
                                    }
                                    coroutineContext.cancelChildren()
                                }
                                continue
                            }
                        }
                        if (!live.done && melt?.isActive != true && plays()) melt = launch { whilePlays { live.finish() } } // broken off
                        val at = video.at().let { if (had == null) it.coerceAtLeast(0) else it }
                        val slot = line?.slot(at)
                        if (line != null && slot == null && had != null) { delay(line.wait(at)); continue }
                        val now = android.os.SystemClock.uptimeMillis()
                        val due = had == null || now - heard >= CANVAS_MS * 3 / 4
                        val known = if (slot != null && had != null) line[slot] else null
                        if (known != null && !due) { delay(line?.wait(at) ?: CANVAS_MS); continue }
                        val frame = if (known == null) com.wetune.ui.player.canvasFrame(if (had == null) CanvasStill.W else CanvasShape.PX, shape.ratio) else null
                        if (known == null && frame == null) { delay(CANVAS_MS); continue }
                        val was = RoomShown.canvas?.takeIf { it.first == t.id && had != null }?.second ?: had?.ground
                        val made = withContext(Dispatchers.Default) {
                            val small = if (frame != null && had == null) android.graphics.Bitmap.createScaledBitmap(frame, (frame.width * CanvasShape.PX / CanvasStill.W).coerceAtLeast(w * 2), (frame.height * CanvasShape.PX / CanvasStill.W).coerceAtLeast(h * 2), true) else frame
                            val sw = w * 2
                            val big = small?.let { val bw = it.width; val bh = it.height; CanvasShape.middle(it.takePixels(), bw, bh, sw, h * 2) }
                            val px = known ?: CanvasLine.small(big!!, sw)
                            if (slot != null) line.note(slot, px)
                            if (!due) return@withContext null
                            if (had == null && CanvasFlow.dark(px)) { frame?.recycle(); return@withContext null } // it fades in from black: the cover's ground stays till there is something to see
                            val flow = was?.takeIf { it.shape?.foot == shape.foot }?.flow?.takeIf { it.w == w && it.h == h }?.next(px) ?: CanvasFlow.of(px, w, h)
                            val ground = if (was != null && was.shape == shape && flow.same(was.flow)) CanvasGround(flow, was.foot, shape) else CanvasGround(flow, shape)
                            ground to if (had == null) CanvasStill.Still(frame!!.asImageBitmap(), canvasHues(big!!, sw, big.size / sw), ground, of) else null
                        }
                        url = of
                        if (made != null) {
                            heard = now
                            val (ground, first) = made
                            if (first != null) CanvasStill.put(t.id, first)
                            RoomShown.canvas = t.id to ground
                            if (ground.foot !== live.tail || live.following) {
                                val soft = (video.level?.value ?: 0f) > 0f
                                val fresh = live.tail == null // it comes in wholly, whatever happens; so does one made for another place, paused too
                                melt?.cancel()
                                melt = launch { if (fresh || was?.shape != shape) live.show(ground.foot, soft) else whilePlays { live.show(ground.foot, soft) } }
                            }
                        }
                        delay(line?.wait(video.at()) ?: CANVAS_MS)
                    }
                }

                // once a song per app session, with the cover alone up and nothing moving
                LaunchedEffect(t.id, showCanvas) {
                    if (showCanvas || t.id in RoomShown.canvasTold) return@LaunchedEffect
                    snapshotFlow { rest && !hint && !nudge && swipe.x.value == 0f && !stack.moving && RoomShown.up() && !Standby2.on && sheets?.isOpen != true && com.wetune.ui.player.HeldVideo.level?.value == 0f && canvasReady() }.first { it }
                    withFrameNanos {} // not while the app is hidden
                    RoomShown.canvasTold.let { if (it.size >= 500) it.clear(); it += t.id }
                    try { tapNote = true; delay(NUDGE_MS) } finally { tapNote = false }
                }

                // ---- the art: fills its region (immersive: the whole room), sharp to its last row; sideways it dissolves into the
                // background. The Canvas plays inside. Square: a framed square, its corner concentric ----
                val region = Modifier.layout { m, _ ->
                    val r = coverRect()
                    val p = m.measure(Constraints.fixed(r.width.roundToInt().coerceAtLeast(1), r.height.roundToInt().coerceAtLeast(1)))
                    layout(wPx.roundToInt(), hPx.roundToInt()) { p.place(r.left.roundToInt(), r.top.roundToInt()) }
                }
                val frame = region
                    .graphicsLayer {
                        alpha = artAlpha(); clip = true; compositingStrategy = if (geo.wide) CompositingStrategy.Offscreen else CompositingStrategy.Auto
                        if (framed) shape = RoundedCornerShape((frameCorner * (1f - imm.value)).toPx())
                        else if (edge) (screen * (1f - imm.value)).toPx().let { r -> shape = RoundedCornerShape(0f, 0f, r, r) }
                    }
                    .drawWithContent {
                        drawContent()
                        val f = 1f - imm.value
                        if (f <= 0f || framed || !geo.wide) return@drawWithContent
                        drawRect(topShade(f, geo.top)) // under the cut, or it ended in a line at the picture's side
                        // sideways, cut out at its right, so the backdrop shows through
                        val stops = Bleed.STOPS.map { (x, a) -> x to Color.Black.copy(alpha = a * f) }.toTypedArray()
                        drawRect(Brush.horizontalGradient(*stops, startX = size.width * (1f - Bleed.FADE), endX = size.width), blendMode = BlendMode.DstOut)
                    }
                val groundTop = (if (geo.foot) geoNow.cover.bottom else if (edge) geoNow.cover.bottom - screen.value else 0f).coerceAtLeast(0f).dp
                for (l in (stack.layers + listOfNotNull(side)).distinct()) key(l) {
                    val mine = l === stack.top && l.id == t.id // the playing song's: its Canvas plays in it
                    LaunchedEffect(l) { if (l.p < 1f) { l.come(); stack.done(l) } }
                    LaunchedEffect(l, l.turn) { l.fade() }
                    val x = { if (reduced) 0f else stack.drift(l) * with(d) { DRIFT.toPx() } }
                    val born = remember { androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { driftT.floatValue } } // each cover starts its own path
                    val path = remember(l.id) { CoverDrift.Path(l.id.hashCode()) }
                    val at = { path.at(driftT.floatValue - born) }
                    Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (groundHides(geo.wide, away(), imm.value)) 0f else l.p; translationX = swipe.x.value + if (l === side) sideNow * wPx else 0f; clip = true }) {
                        // ---- Look › Background: Midnight (black), Colour flow (the cover's drifting mesh), Gradient, Melt, or the page's one colour (Cover colour) ----
                        // Gradient and Melt start where the cover ends (Edge to edge: behind its round corners), under Square and sideways at the top
                        // out of sight under a Canvas's ground, none of it is drawn
                        val h = l.page.haze
                        Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (l.page.region || mine && grounded() >= 1f && !(geo.wide && away() > 0f)) 0f else 1f }) {
                            if (neutral) Box(Modifier.fillMaxSize().background(Color.Black))
                            else if (bg == NpLook.Background.Flow) MeshBackdrop(h, Modifier.fillMaxSize(), base = c.bg) { flowT.floatValue }
                            else if (bg == NpLook.Background.Gradient) GradientBackdrop(h, groundTop, Modifier.fillMaxSize(), base = c.bg)
                            else if (bg == NpLook.Background.Melt) MeltBackdrop(h, groundTop, Modifier.fillMaxSize(), base = c.bg)
                            else FieldBackdrop(h, Modifier.fillMaxSize(), base = c.bg)
                            // nothing of it here yet: its colour, down the whole screen
                            if (l.page.soft) {
                                val tone = l.page.tint.let { if (it == c.bg) it else NpStyleLook.rise(bg, it) }
                                Spacer(Modifier.fillMaxSize().drawBehind { drawRect(Brush.verticalGradient(listOf(tone, if (neutral) Color.Black else tone))) })
                            }
                        }
                        // ---- a Canvas: one ground whatever is set, the video's present colour, coming and going with it ----
                        if (l.page.region) Spacer(Modifier.fillMaxSize().drawBehind { drawRect(l.page.tint) })
                        if (mine) Spacer(Modifier.fillMaxSize().drawBehind { live.field()?.let { drawRect(it, alpha = grounded() * if (geo.wide) 1f - away() else 1f) } }) // sideways it gives way itself to the set background as a page opens; upright theirs comes over it
                        Box(frame) {
                            Spacer(
                                Modifier.fillMaxSize().then(if (l.page.note) Modifier.note() else Modifier).drawBehind {
                                    drifted(x()) { drifting(at(), driftM.value, maxOf(size.width, size.height), geo.foot, size.width / 2, if (geo.foot) size.height else size.height / 2, if (geo.foot) size.height else null) {
                                        fun one(p: CoverPage, a: Float) = if (geo.foot && p.tall != null) drawTall(p.tall, a) else p.picture?.let { b ->
                                            // a cover is the square that crops to the region; a Canvas's still fills it from its middle
                                            if (p.region) { if (!geo.foot) drawCrop(b, 0f, 0f, size.width, size.height, a) } // Full width: it goes past the frame, further down
                                            else drawPlain(b, p.mid, a)
                                        }
                                        val was = l.was?.takeIf { !it.looks(l.page) && it.picture != null }
                                        if (was != null) one(was, 1f)
                                        one(l.page, if (was != null) l.q else 1f)
                                    } }
                                },
                            )
                            if (mine && !geo.foot) {
                                // the room just opened: the Canvas's still, till its first frame is drawn
                                if (held != null) androidx.compose.foundation.Image(held.image, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                                if (Settings.npVideoCover) VideoCover(t, Modifier.fillMaxSize(), active = videoLive) // it looks the video up, loads and plays it: off, none of that
                            }
                        }
                        // Full width: the one surface over the cover's lower part and on under it ([CoverTail])
                        val leaving = l.page.picture?.takeIf { l.page.region }
                        if (geo.foot) Spacer(
                            Modifier.fillMaxSize().graphicsLayer {
                                alpha = artAlpha() * (1f - imm.value)
                                compositingStrategy = if (alone(l.feet(true).size)) CompositingStrategy.Auto else CompositingStrategy.Offscreen
                            }.drawBehind {
                                if (leaving != null || mine && grounded() >= 1f) return@drawBehind // all under the Canvas
                                val r = coverRect(); val s = RoomGeo.square(r)
                                drifted(x()) { drifting(at(), driftM.value, s.width, true, r.center.x, r.bottom) { drawFeet(l.feet(true), s.left, s.width, r.bottom, if (driftOn) CoverDrift.LAP else 0f) } }
                            },
                        )
                        // Full width's Canvas, over all of that as one thing: the video from the screen's top to its own end, and its dark surface from the frame's edge down
                        // ([CoverTail.through]). They come and go together, or the video shone undimmed behind the controls half way
                        if (geo.foot && (mine || leaving != null)) {
                            val still = leaving ?: held?.image // the leaving song's; or the room just opened: till the video's first frame is drawn
                            val spot = { canvasRect(if (leaving != null) leaving.width / leaving.height.toFloat() else com.wetune.ui.player.HeldVideo.aspect.takeIf { it > 0f && com.wetune.ui.player.HeldVideo.id == t.id } ?: still?.let { it.width / it.height.toFloat() } ?: CanvasShape.USUAL) }
                            val feet = { if (leaving != null) l.feet(true) else live.tails() }
                            val there = { if (leaving != null) 1f else if (live.tail == null) 0f else live.seen }
                            Box(Modifier.fillMaxSize().graphicsLayer {
                                alpha = artAlpha() * if (leaving != null) 1f else canvasSeen(held != null)
                                compositingStrategy = if (there() < 1f) CompositingStrategy.Offscreen else CompositingStrategy.Auto
                            }.drawWithContent {
                                drawContent()
                                val open = there() // till its surface is there, the cover's stays under the edge
                                if (open < 1f) drawRect(Color.Black, Offset(0f, coverRect().bottom.roundToInt().toFloat()), alpha = 1f - open, blendMode = BlendMode.DstOut)
                            }) {
                                if (still != null) Spacer(Modifier.fillMaxSize().drawBehind { val r = spot(); drifted(if (leaving != null) x() else 0f) { drawCrop(still, r.left, r.top, r.width, r.height) } })
                                if (mine && Settings.npVideoCover) VideoCover(t, Modifier.fillMaxSize(), active = videoLive, fades = held != null, place = spot)
                                Spacer(Modifier.fillMaxSize().graphicsLayer {
                                    compositingStrategy = if (imm.value <= 0f && there() >= 1f && alone(feet().size)) CompositingStrategy.Auto else CompositingStrategy.Offscreen
                                }.drawBehind {
                                    if (imm.value >= 1f) return@drawBehind
                                    val video = spot(); val by = there()
                                    drifted(if (leaving != null) x() else 0f) {
                                        if (by >= 1f) drawSeen(feet(), video, coverRect().bottom) else {
                                            val r = coverRect(); val s = RoomGeo.square(r); val edgeY = r.bottom.roundToInt().toFloat()
                                            clipRect(bottom = edgeY) { drawFeet(l.feet(true), s.left, s.width, r.bottom, by = 1f - by); drawSeen(feet(), video, r.bottom, by) }
                                            clipRect(top = edgeY) { drawSeen(feet(), video, r.bottom) }
                                        }
                                    }
                                    // growing to the full screen it clears, last where the video ends: no edge there on its way down
                                    if (imm.value > 0f) drawRect(Brush.verticalGradient(listOf(Color.Black.copy(alpha = imm.value), Color.Transparent), startY = video.bottom - (size.width * GROW_FADE * (1f - imm.value)).coerceAtLeast(1f), endY = video.bottom), blendMode = BlendMode.DstOut)
                                })
                            }
                        }
                    }
                }
                // the cover's touches, over whatever shows there; the lyric row's taps are its own
                val onLine by rememberUpdatedState { y: Float -> !geo.wide && LyricSlot.takes((y + coverRect().top) / d.density, geoLine.extrasTop - (lineBox - lineH) / 2, lineBox, lineOn && geoLine.extrasShown) }
                Box(
                    region
                        // a light shade under the status bar and the handle, so they read on a bright picture
                        .drawBehind {
                            val f = (1f - imm.value) * artAlpha()
                            if (f > 0f && !framed && !geo.wide) drawRect(topShade(f, geo.top)) // sideways the picture's own ([frame])
                        }
                        .semantics {
                            contentDescription = "Cover"
                            if (canvasReady()) stateDescription = "Canvas available"
                            customActions = listOfNotNull(
                                if (!Settings.npVideoCover) null else CustomAccessibilityAction(if (canvasOn) "Show cover" else "Show Canvas") { if (hasCanvas) toggleCanvas() else nudge = true; true },
                                CustomAccessibilityAction("Standby mode") { Standby2.enter(); true },
                                CustomAccessibilityAction("Next song") { Playback.next(); true },
                                CustomAccessibilityAction("Previous song") { Playback.prev(); true },
                            )
                        }
                        // sideways: left = next, right = previous (resting only; a vertical drag, tap and long-press are left alone)
                        .sideSwipe({ !uiNow.immersive && k.value == 0f }, { dx -> swipe.drag(if (swipe.x.value + dx < 0f && Playback.after == null) dx * 0.25f else dx) }, swipe::end)
                        .pointerInput(geo.wide) {
                            detectTapGestures(
                                onTap = { p ->
                                    when {
                                        onLine(p.y) -> {}
                                        uiNow.immersive || ((k.value > 0.5f || uiNow.mode == Room2.Mode.Audio) && !geo.wide) -> {}
                                        else -> tapArt()
                                    }
                                },
                                onLongPress = { if (!uiNow.immersive && ((k.value < 0.5f && uiNow.mode != Room2.Mode.Audio) || geo.wide)) { haptics.performHapticFeedback(HapticFeedbackType.LongPress); Standby2.enter() } },
                            )
                        },
                )

                // ---- Lyrics, Queue or Audio open (portrait): the page's one colour from top to foot, as behind the
                // resting controls ([FieldBackdrop]); it covers the resting art, or a Canvas and its ground, as the room opens, just as far as it's open ----
                if (!geo.wide) FieldBackdrop(if (neutral) null else coverHaze, Modifier.fillMaxSize().graphicsLayer { alpha = away() * (1f - imm.value) }, if (neutral) Color.Black else c.bg)

                // ---- Look › Cover in lyrics: the whole square from the screen's very top, melting into the page's ground ([CoverTail]); it
                // comes and goes with the page, never moving or changing size ----
                val covSeen by remember { derivedStateOf { cov.value > 0f && k.value > 0f } }
                if (covSeen && glide != null && !geo.wide) Box(Modifier.fillMaxSize().graphicsLayer { alpha = away() * cov.value * (1f - glide.at.value).coerceIn(0f, 1f) * (1f - imm.value) }) {
                    for (l in stack.layers) key(l) {
                        val x = { if (reduced) 0f else stack.drift(l) * with(d) { DRIFT.toPx() } }
                        Box(Modifier.fillMaxSize().graphicsLayer { alpha = l.p }) {
                            FieldBackdrop(if (neutral) null else l.page.haze, Modifier.fillMaxSize(), base = if (neutral) Color.Black else c.bg)
                            if (l.page.soft) Spacer(Modifier.fillMaxSize().drawBehind { drawRect(Brush.verticalGradient(listOf(l.page.tint, if (neutral) Color.Black else l.page.tint))) })
                            Spacer(Modifier.size(geo.w.dp).then(if (l.page.note) Modifier.note() else Modifier))
                            Spacer(Modifier.fillMaxSize().drawBehind { drifted(x()) {
                                val s = size.width
                                val was = l.was?.takeIf { it.picture !== l.page.picture && it.picture != null }
                                was?.picture?.let { drawCrop(it, 0f, 0f, s, s) }
                                l.page.picture?.let { drawCrop(it, 0f, 0f, s, s, if (was != null) l.q else 1f) }
                            } })
                            // two fading into each other are added up, so in a layer of their own ([alone]), or they light up the cover's foot
                            Spacer(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = if (alone(l.feet().size)) CompositingStrategy.Auto else CompositingStrategy.Offscreen }
                                .drawBehind { drifted(x()) { drawFeet(l.feet(), 0f, size.width, size.width) } })
                        }
                    }
                    Spacer(Modifier.fillMaxSize().drawBehind { drawRect(topShade(1f, geo.top)) }) // the clock reads on it
                }

                // ---- Lyrics or Queue: from the tools down to the screen's foot; the list runs on under the open bar, whose
                // frost blurs it (it's inside the backdrop), and its last row can still scroll up above the bar ----
                if (glide != null) Box(
                    Modifier.fillMaxSize()
                        .then(if (geo.wide) Modifier.padding(start = (geo.colLeft - Space2.gutter.value).dp, end = geo.right.dp) else Modifier)
                        .graphicsLayer { alpha = Room2.opens(k.value) * (1f - imm.value); translationY = if (reduced) 0f else (1f - k.value) * Room2.RISE.dp.toPx() },
                ) {
                    val foot = toolsTop + Space2.touch - geo.barTop.dp // the tools' row ends here, wherever the status bar's setting has it
                    val padTop = foot + Space2.s // as Library's list under its filters
                    val padBottom = (geo.h - geo.slimTop + Space2.s.value).dp // the bar, the gap under it and the navigation bar
                    val anchorNow by rememberUpdatedState { half: (() -> Dp)? ->
                        val bare = if (half == null) padTop.value + geo.barTop else geo.anchor // not timed: from the top
                        (bare + (if (cov.value > 0f) (geo.coverRest(half?.invoke()?.value) - bare) * cov.value else 0f) - geo.barTop).dp // under the cover, while it's there
                    }
                    val anchor = remember { { half: (() -> Dp)? -> anchorNow(half) } }
                    // from the tools' top (never over the status bar) to the screen's foot
                    Box(Modifier.fillMaxSize().padding(top = geo.barTop.dp).clipToBounds()) {
                        // side by side, Lyrics left and Queue right, and both move (Reduce motion: the fade only)
                        for ((i, m) in Room2.rooms(Room2.Mode.Lyrics).withIndex()) key(m) {
                            val near by remember(glide) { derivedStateOf { kotlin.math.abs(glide.at.value - i) < 1f } }
                            if (near || shown == m) Box(
                                Modifier.fillMaxSize().graphicsLayer {
                                    val off = i - glide.at.value
                                    if (reduced) alpha = 1f - kotlin.math.abs(off).coerceAtMost(1f) else translationX = off * size.width
                                    if (m == Room2.Mode.Lyrics && (cov.value > 0f || toolsIn > 0f)) compositingStrategy = CompositingStrategy.Offscreen // for the fades
                                }.drawWithContent {
                                    drawContent()
                                    if (m == Room2.Mode.Queue) return@drawWithContent // its own ([QueueRoom])
                                    val on = cov.value
                                    if (on > 0f) goneAbove((geo.w - geo.barTop) * on, RoomGeo.COVER_FADE * on) // the cover's foot: nothing is drawn over it
                                    if (on < 1f && toolsIn > 0f) goneAbove(foot.value - TOOL_AIR, RoomGeo.TOOLS_FADE, toolsIn * (1f - on)) // nor behind the tools (2026-12-28, the user)
                                },
                            ) {
                                if (m == Room2.Mode.Queue) QueueRoom(accent, openPage, padTop, padBottom)
                                else LyricsRoom(t, sungPage, anchor, coverOn && !ui.full, turned = stack.top.id == t.id || !(geo.wide || coverOn && !ui.full)) // Lyrics colour
                                // the cover isn't the lines': a tap on it plays none of those faded out under it (a drag down still closes the page)
                                // nor are the tools' gaps the rows' gone behind them
                                val hidden = if (m == Room2.Mode.Lyrics && coverOn && !ui.full && !geo.wide) geo.w - geo.barTop else if (ui.full) 0f else foot.value
                                if (hidden > 0f) Box(Modifier.fillMaxWidth().height(hidden.dp).pointerInput(Unit) { detectTapGestures { } })
                            }
                        }
                    }
                }
            }

            // the grabber first, "Playing from" 8 under it (2026-12-12, the user); sideways the pill sits on the left, the handle stays on top
            val from = Playback.fromLine
            val pillOn = Settings.npPlayingFrom && from != null
            val grabTop = rowTop - (PillGap.GAP + PillGap.GRABBER).dp // the grabber right over the pill
            val cornerClear = pillH + Space2.s
            val pillClear = Space2.gutter + cornerClear // the pill stays clear of that button (both sides, so it stays centred)
            val grabberSource = remember { MutableInteractionSource() }
            Box(
                Modifier.align(Alignment.TopCenter).padding(top = if (geo.wide) geo.top.dp else grabTop).size(Space2.row, PillGap.GRABBER.dp)
                    .graphicsLayer { alpha = (1f - away()) * (1f - imm.value) }
                    .tap(grabberSource, "Close Now Playing", true, onClick = onClose),
                contentAlignment = Alignment.Center,
            ) { Box(Modifier.size(36.dp, Space2.xs).background(c.text.copy(alpha = 0.5f), Shape2.rounded(Shape2.FLOOR / 2))) }
            // the source's type icon and its name on plain frost, no cover tint (2026-12-24, the user: an icon, not the words "Playing from")
            if (pillOn) Frost(
                pillH / 2,
                Modifier.align(if (geo.wide) Alignment.TopStart else Alignment.TopCenter)
                    .padding(top = rowTop, start = if (geo.wide) geo.colLeft.dp else pillClear, end = pillClear) // clear of the full-screen button
                    .graphicsLayer { alpha = (1f - away()) * (1f - imm.value) }
                    .clearAndSetSemantics { contentDescription = "Playing from $from" },
                neutral = true,
            ) {
                androidx.compose.foundation.layout.Row(
                    Modifier.height(pillH).padding(start = Space2.s, end = Space2.m),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(Space2.xs),
                ) {
                    Icon2(fromIcon(Playback.from?.first), c.text, 14.dp)
                    BasicText(
                        from.orEmpty(), Modifier.weight(1f, fill = false),
                        style = Type2.caption.copy(color = c.text, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            val sink = { if (reduced) 0f else (1f - Room2.rests(k.value)) * Room2.DROP * d.density } // what leaves slides down as it fades
            // the sung line, above the title in every style (2026-12-14, the user), in its row
            val lineLive by remember { derivedStateOf { Room2.rests(away()) > 0f && imm.value < 1f } } // it's gone by then, and takes no touch
            if (lineOn && lineLive && geoLine.extrasShown) Box(
                Modifier.offset(x = if (geo.wide) geo.colLeft.dp - Space2.gutter else 0.dp, y = (geoLine.extrasTop - (lineBox - lineH) / 2).dp)
                    .then(if (geo.wide) Modifier.width(colW + Space2.gutter * 2) else Modifier.fillMaxWidth())
                    .graphicsLayer { alpha = Room2.rests(away()) * (1f - imm.value); translationY = sink() }
                    .height(lineBox.dp),
            ) { InlineLyric(t, slotLines, sung, centre = ctl == NpControls.Style.Split, english = lineTwo) }

            // ---- Audio (board AUA): the tabs at the top, the tab's content between them and the resting controls ----
            if (audioOn) {
                val audioTop = geo.barTop + Space2.touch.value + Space2.s.value
                Box(
                    Modifier.offset(x = if (geo.wide) geo.colLeft.dp - Space2.gutter else 0.dp, y = audioTop.dp)
                        .then(if (geo.wide) Modifier.width(colW + Space2.gutter * 2) else Modifier.fillMaxWidth())
                        .height((geo.restTop - Space2.s.value - audioTop).coerceAtLeast(0f).dp).clipToBounds()
                        .graphicsLayer {
                            alpha = Room2.opens(au.value) * (1f - imm.value)
                            translationY = if (reduced) 0f else (1f - au.value) * Room2.RISE.dp.toPx()
                        },
                ) {
                    Crossfade(ui.tab, animationSpec = Motion2.fade(), label = "audioTab") { tab -> AudioRoom(t, tab, 0.dp, Space2.l) }
                }
                Box(
                    Modifier.align(Alignment.TopCenter).offset(y = geo.barTop.dp).padding(start = if (geo.wide) geo.colLeft.dp else Space2.gutter, end = Space2.gutter)
                        .graphicsLayer { alpha = Room2.opensLate(au.value) * (1f - imm.value) },
                ) {
                    // its frost follows the ground as it fades in under the tabs, and when the song's colours change
                    LaunchedEffect(coverHaze) { kotlinx.coroutines.withTimeoutOrNull(GLASS_FOLLOW_MS) { while (true) withFrameNanos { roomBd.tick += 1f } } }
                    Segmented(Room2.AudioTab.entries.map { it.label }, ui.tab.ordinal, Modifier.widthIn(max = TABS_W), roomBd, LocalRoomGlassTint.current) { i ->
                        set(Room2.tab(ui, Room2.AudioTab.entries[i]))
                    }
                }
            }

            // ---- the resting controls, on the field: they leave as Lyrics or Queue open, and are back before the first frame of the way back ----
            val restIn by remember { derivedStateOf { k.value < 1f || !Room2.compact(uiNow.mode) } }
            val restSeen = { Room2.rests(k.value) * (1f - imm.value) }
            if (restIn) RoomControls(
                t,
                Modifier.align(Alignment.BottomStart).offset(x = geo.colLeft.dp, y = -((geo.h - geo.bottomEdge).dp + RoomGeo.DOCK.dp + ctlGap)).width(colW)
                    .graphicsLayer { alpha = restSeen(); translationY = sink() }
                    .onSizeChanged { s -> if (k.value == 0f) panelFull = s.height / d.density + RoomGeo.DOCK + ctlGap.value },
                openPage = openPage, onArtist = if (t.source == "yt") ({ openArtist(t) }) else null,
                style = ctl, w = colW.value,
            )

            // ---- the room dock, and the bar it turns into on the same line: Lyrics | the mini player | Queue ----
            val footAt = Modifier.align(Alignment.BottomStart).offset(x = geo.colLeft.dp, y = -(geo.h - geo.bottomEdge).dp).width(colW)
            val onRoom = { m: Room2.Mode -> set(Room2.open(uiNow, m)) }
            if (restIn) RoomDock(ui.mode == Room2.Mode.Audio, live = !inBar, ctl, { k.value }, footAt.graphicsLayer { alpha = restSeen() }, onRoom)
            if (glide != null) OpenRoomBar(
                t, shown, live = inBar, glide, ctl, { k.value },
                footAt.graphicsLayer { alpha = 1f - imm.value }
                    .onGloballyPositioned {
                        val m = NpControls.openBar(colW.value, d.fontScale).mini
                        val b = it.boundsInParent()
                        zones[2] = Rect(b.left + m.x * d.density, b.top, b.left + (m.x + m.w) * d.density, b.top + m.h * d.density)
                    },
                chrome = { if (uiNow.full) chromeIn else 1f }, chromeOn = !ui.full || chrome, onRoom = onRoom, onBack = { set(Room2.Ui()) },
            )

            // ---- the open room's tools at the top (board 2a/2b; 2026-12-28, the user: not at the bottom), and the lyrics offset stepper under them ----
            // Source · Offset · Romanize ↔ Shuffle · Repeat · Automix crossfade with the switch
            if (risen) Crossfade(
                shown,
                Modifier.offset(x = geo.colLeft.dp, y = toolsTop).offset { IntOffset(0, if (reduced) 0 else ((1f - k.value) * Room2.DROP * d.density).roundToInt()) }.width(colW) // placed, not a layer's move: their frost follows
                    .graphicsLayer { alpha = Room2.opensLate(k.value) * (1f - imm.value) },
                tween(SWITCH_MS), label = "tools",
            ) { m -> if (m == Room2.Mode.Queue) RoomTools(queueTools()) else if (toolsIn > 0f) RoomTools(lyricsTools(t, ui.stepper) { set(Room2.stepper(ui)) }, Modifier.graphicsLayer { alpha = toolsIn }, clear = cornerClear) }
            if (stepperIn > 0f) Frost(
                Space2.touch / 2,
                Modifier.align(Alignment.TopCenter).offset(y = toolsTop + Space2.touch + Space2.s).padding(start = if (geo.wide) geo.colLeft.dp else 0.dp).width(STEPPER_W)
                    .graphicsLayer { alpha = stepperIn * Room2.opens(k.value) * toolsIn; translationY = -(1f - stepperIn) * Space2.s.toPx() },
            ) { Box(Modifier.padding(horizontal = Space2.xs)) { OffsetStepper(t) } }
            // ---- full screen: the app's own mini player at the foot is the control (Canvas and lyrics alike; it never hides) ----
            // full-screen lyrics keep the open bar's (above); the full-screen Canvas's has the row to itself
            val fsMini by remember { derivedStateOf { imm.value > 0f } }
            val fsSlot = NpControls.fullMini(colW.value)
            // Look › Show the current lyric line, in full screen too (2026-12-15, the user): centred just above the mini player,
            // the resting line's style, bigger; it stays with the mini player, never hiding with the chrome
            // it comes before the mini player, which covers the foot of the words' blur ([PATCH_BLEED])
            val fullBox = lyricRowH(full = true) + (Space2.m + PATCH_BLEED) * 2
            val fsLine = fsMini && LyricSlot.want(lineOn, slotLines) // no note over the picture for a song without lyrics
            DisposableEffect(fsLine) { onDispose { zones[0] = null } }
            if (fsLine) Box(
                Modifier.align(Alignment.BottomStart).offset(x = geo.colLeft.dp - Space2.gutter, y = -((geo.h - geo.bottomEdge).dp + fsSlot.h.dp + lyricClear() - PATCH_BLEED))
                    .width(colW + Space2.gutter * 2).height(fullBox).onGloballyPositioned { zones[0] = it.boundsInParent().let { b -> with(d) { b.copy(top = b.top + PATCH_BLEED.toPx(), bottom = b.bottom - PATCH_BLEED.toPx()) } } }.graphicsLayer { alpha = imm.value },
            ) { InlineLyric(t, slotLines, sung, centre = true, full = true) }
            if (fsMini) MiniPlayer(
                t, { fsSlot.copy(alpha = imm.value) }, Modifier, ui.immersive, { set(Room2.afterBack(uiNow)) },
                modifier = Modifier.align(Alignment.BottomStart).offset(x = geo.colLeft.dp, y = -(geo.h - geo.bottomEdge).dp).onGloballyPositioned { zones[1] = it.boundsInParent().translate(fsSlot.x * d.density, 0f) }, // the slot's own offset sits inside
                background = Modifier.roomGlass(BarGeometry.corner(screen.value).dp), cover = Modifier, openLabel = "Leave full screen", gap = BarGeometry.miniGap(colW.value).dp,
            )

            // ---- the immersive view's own overlay ----
            if (immOn) ImmersiveOverlay(geo.top.dp) { imm.value * chromeIn }

            // ---- the top-right button ([Room2.corner]): a circle as tall as "Playing from", in its row, 16 in from the right
            // (2026-12-12, the user). It stays with the open lyrics; over a Canvas and in full screen it hides with [chrome] ----
            val cornerOn = corner != null && (chrome || ui.mode == Room2.Mode.Lyrics && !ui.full)
            val cornerIn by animateFloatAsState(if (cornerOn) 1f else 0f, Motion2.fade(), label = "corner")
            val cornerLast = remember { booleanArrayOf(false) } // fading out, its icon stays
            if (corner != null) cornerLast[0] = corner
            if (cornerIn > 0f) {
                val pad = (Space2.touch - pillH) / 2
                CornerButton(
                    cornerLast[0], if (cornerLast[0]) "Leave full screen" else if (ui.mode == Room2.Mode.Lyrics) "Full-screen lyrics" else "Full-screen Canvas", pillH, cornerOn,
                    Modifier.offset(x = (geo.w - geo.right - Space2.gutter.value - pillH.value).dp - pad, y = rowTop - pad).graphicsLayer { alpha = cornerIn },
                ) { set(uiNow.let { if (it.mode == Room2.Mode.Lyrics) Room2.full(it) else Room2.immersive(it, !it.immersive) }) }
            }
            // the nudge, the hint and "Tap for Canvas" share the art's middle
            val note = when { nudge -> 1; hint && rest -> 2; tapNote && rest -> 3; else -> 0 }
            Crossfade(
                note, Modifier.offset { geoNow.cover.let { IntOffset(it.left.dp.roundToPx(), (it.center.y - PlayerDims.NUDGE_H.value / 2).dp.roundToPx()) } }.width(geo.cover.width.dp),
                Motion2.fade(), label = "note",
            ) { n ->
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    when (n) {
                        1 -> CoverNote(Icons2.Canvas, "No Canvas for this song")
                        2 -> CoverNote(Icons2.Standby, "Long-press the cover for Standby")
                        3 -> CoverNote(Icons2.Canvas, "Tap for Canvas")
                        else -> {}
                    }
                }
            }
        }
    }
}

/**
 * The room's own vertical swipe, inside the shell's (which closes the room from resting). Resting, only an upward
 * swipe is taken: Lyrics rise with the finger. Risen, only a downward one: the room settles back with the finger.
 * Immersive and full-screen lyrics: a downward swipe past [SWIPE] leaves them. The other direction is left to the shell.
 */
private fun Modifier.roomSwipe(
    ui: () -> Room2.Ui, k: Animatable<Float, *>, travel: () -> Float, density: Float,
    onFollowStart: () -> Unit, onSet: (Room2.Ui) -> Unit, onK: (Float) -> Unit,
) = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val st = ui()
        val downward = st.immersive || st.full || st.mode != Room2.Mode.Rest
        val follow = !st.immersive && !st.full && st.mode != Room2.Mode.Audio // Audio: a swipe down past [SWIPE] closes it
        val vt = VelocityTracker()
        vt.addPosition(down.uptimeMillis, down.position)
        var total = 0f
        val start = awaitVerticalTouchSlopOrCancellation(down.id) { ch, over ->
            if ((over > 0f) == downward) { ch.consume(); total = over }
        } ?: return@awaitEachGesture
        if (follow && st.mode == Room2.Mode.Rest) onFollowStart()
        val k0 = k.value
        val span = travel().coerceAtLeast(1f)
        if (follow) onK((k0 - total / span).coerceIn(0f, 1f))
        verticalDrag(start.id) { ch ->
            total += ch.positionChange().y
            ch.consume()
            vt.addPosition(ch.uptimeMillis, ch.position)
            if (follow) onK((k0 - total / span).coerceIn(0f, 1f))
        }
        val v = vt.calculateVelocity().y
        if (follow) {
            val kk = (k0 - total / span).coerceIn(0f, 1f)
            val lands = Room2.lands(kk, -v, density)
            onSet(Room2.swipeEnd(st, lands))
        } else if (total > SWIPE * density || v > Room2.FLING_DP * density) onSet(Room2.afterBack(st))
    }
}

private fun lerp(a: Rect, b: Rect, t: Float) = if (t <= 0f) a else if (t >= 1f) b else
    Rect(a.left + (b.left - a.left) * t, a.top + (b.top - a.top) * t, a.right + (b.right - a.right) * t, a.bottom + (b.bottom - a.bottom) * t)

private fun Rect.scale(s: Float) = Rect(left * s, top * s, right * s, bottom * s)

private const val TRAVEL = 0.4f // a swipe across 40% of the room's height rises it fully
private const val SWIPE = 64f // dp: a swipe down this far leaves immersive / full-screen lyrics
private val PULL = 72.dp // a pull this far past the top of a list goes back
private const val NUDGE_MS = 2000L
private const val HINT_MS = 4000L
private const val FIELD_MS = 400
private const val PANEL_FULL = 322f // dp, the resting controls + the gap + the room capsule (measured once shown)
private val TABS_W = 336.dp // Audio's segmented track (board AUA)
private val STEPPER_W = 240.dp
private const val CHROME_MS = 2500L
private const val GLASS_FOLLOW_MS = 800L

/** Keeps the room's frost following for [GLASS_FOLLOW_MS]: what moves under it without a scroll (a new lyric line) calls it. */
internal val LocalRoomStir = staticCompositionLocalOf<() -> Unit> { {} }

/** Whether the room rests (nothing open, or Lyrics with its cover: [Room2.restingBar]): the shell hides the status bar only then. */
internal object RoomShown {
    var resting by mutableStateOf(true)
    var coverFits by mutableStateOf(false) // room for Look › Cover in lyrics, as last measured: known before the room's first frame, or the status bar would blink
    var bare by mutableStateOf(false) // full-screen lyrics with their chrome hidden: the status bar hides too
    var up: () -> Boolean = { true } // fully open (the shell's)
    // how the room last drew its cover: its size in px (0: never) and how much of the square shows, to ready the next one by ([PrepareCovers])
    var cover = 0
    var share = 1f
    var canvas: Pair<String, CanvasGround>? = null // the last Canvas's ground, by its song: the room opens with it
    val canvasTold = mutableSetOf<String>() // the songs that have said "Tap for Canvas" since the app started, 500 at most
}
private const val TOP_SHADE = 0.3f
private const val TOP_SHADE_H = 56f // dp below the status bar
private fun androidx.compose.ui.unit.Density.topShade(strength: Float, top: Float) = Brush.verticalGradient(0f to Color.Black.copy(alpha = TOP_SHADE * strength), 1f to Color.Transparent, endY = (top + TOP_SHADE_H).dp.toPx())
private val COVER_REACH = 90.dp // a sideways swipe on the cover this far skips (or a flick)
private val DRIFT = 28.dp // how far the songs drift as one fades into the next
private const val FACE_MS = 200L // how long a new song's page waits for its face: with its picture made, still inside [CoverStack.HOLD_MS]
private const val SKIP_MS = 1_500L // a skip that brings no song by then never will
/** How much of the Canvas shows over the cover: its still, or the video's own fade. Read while drawing. */
private fun canvasSeen(still: Boolean): Float = if (still) 1f else com.wetune.ui.player.HeldVideo.level?.value ?: 0f

private const val CANVAS_MS = 500L // between two frames of the Canvas its surface goes after, the first time round: each has melted into the next by then ([com.wetune.ui2.kit.CANVAS_FADE_MS])
private const val GROW_FADE = 0.3f // over this much of the width, up from the video's end, the surface clears as the Canvas grows to the full screen
private const val FLOW_WRAP_S = 3_600f // Colour flow's clock wraps hourly, a float staying precise (one small jump an hour)
private const val FLOW_FRAME_MS = 33L // Colour flow redraws at 30 fps

/** The "Playing from" row's icon: the source's own kind (Playback.from's first: Radio, Artist, Album, Playlist). */
internal fun fromIcon(kind: String?): Ic2 = when (kind) {
    "Radio" -> Icons2.Radio
    "Artist" -> Icons2.Artist
    "Album" -> Icons2.Album
    else -> Icons2.Queue // a playlist, or a list of songs
}

/** In a layer of its own: nothing of it above [from] dp, all of it from [over] further down; [by]: how much of that. */
internal fun androidx.compose.ui.graphics.drawscope.DrawScope.goneAbove(from: Float, over: Float, by: Float = 1f) =
    drawRect(Brush.verticalGradient(*Bleed.STOPS.map { (x, a) -> x to Color.Black.copy(alpha = 1f - by * (1f - a)) }.toTypedArray(), startY = from.dp.toPx(), endY = (from + over).dp.toPx()), size = size.copy(height = (from + over).dp.toPx().coerceIn(0f, size.height)), blendMode = BlendMode.DstIn) // no lower: all of it stays there, and a whole-screen blend cost every scrolled frame

/** Upright, the open rooms' ground ([FieldBackdrop], opaque) is all there and covers the songs' own backgrounds: drawn under it, each scrolled frame painted them for nothing. */
internal fun groundHides(wide: Boolean, away: Float, immersive: Float) = !wide && away >= 1f && immersive <= 0f

internal const val TOOL_AIR = 4f // a tool's touch box runs this far past its pill
