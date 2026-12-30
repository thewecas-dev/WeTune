package com.wetune.ui2.moments

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.wetune.Playback
import com.wetune.ui2.*
import com.wetune.ui2.kit.*
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/*
 * Home's Moments (2026-12-15, the user: Carousel only, Hero removed): 3:4 cards side by side, snapping one at a time,
 * the next peeking; the centred one plays muted. Each card carries its foot (cover, title and artist, Mute and Like)
 * over a fade at its bottom, and no label (2026-12-15, the user: no "Moments" on Home). Tap a card for the viewer.
 * One card plays: one decoder.
 */
@Composable
internal fun MomentsHome(onFind: () -> Unit) {
    val list = Moments.rememberList()
    val card = rememberReady() // a month or year ending or just ended: its card leads the row
    val ready = card.ready
    val loading = card.wait || list.isEmpty() && !com.wetune.ui.HomeFeed.done && com.wetune.ui.HomeFeed.error == null
    // the cards fade in over their skeletons, in the same places
    Crossfade(loading to (list.isEmpty() && ready.isEmpty()), animationSpec = Motion2.fade(), label = "moments") { (wait, none) ->
        when {
            wait -> MomentsLoadingRow()
            none -> MomentsEmpty(onFind)
            list.isNotEmpty() || ready.isNotEmpty() -> MomentsCards(list, ready)
        }
    }
}

@Composable
internal fun MomentsCards(list: List<Moment>, ready: List<Ready>) {
    var sel by rememberSaveable { mutableStateOf<String?>(null) } // a moment's or a leading card's id
    val index = list.indexOfFirst { it.id == sel }.takeIf { it >= 0 } ?: 0
    // new here: the row goes to it, wherever it stood
    var led by rememberSaveable { mutableStateOf<String?>(null) }
    val leads = ready.map { it.id }
    val lead = leads.firstOrNull()
    LaunchedEffect(lead) { if (lead != null && lead != led) { led = lead; sel = null } }
    val page = if (sel == null || lead != null && lead != led) 0 else leads.indexOf(sel).takeIf { it >= 0 } ?: (ready.size + index)
    val sheets = LocalSheets.current
    val cardCorner = Shape2.card(LocalScreenCorner.current)
    val openRoom = LocalOpenRoom.current
    // the viewer is a layer at the app's root (edge to edge), not inside Home
    // a hand-off, not a stop: the viewer (which opens with sound) claims the paused music before the card lets go, and the
    // card's playing players are parked for the viewer to take (no reload); the same way back
    fun view(at: Int) {
        VideoGrab.grabStill() // the card's last frame, for the viewer till its own first frame
        MomentsSound.turnOn(AudioOwner.VIEWER); Warm.handOff() // the viewer opens with sound
        // the open card's players go to the viewer now, before it looks for them (it used to make new ones and load again)
        if (at == index) MomentOverlay.card?.preview?.let(Warm::lend)
        // the open card grows into the viewer (and the viewer shrinks back into it)
        val from = MomentOverlay.card?.coords?.takeIf { at == index && it.isAttached }?.let { MomentOverlay.Origin(it.boundsInWindow(), cardCorner, cardCorner) }
        MomentOverlay.shown = MomentOverlay.Shown(list, at, openRoom, { last -> Warm.handOff(audio = MomentsSound.on); list.getOrNull(last)?.let { sel = it.id } }, sheets, from)
    }
    // the session's sound (one for every card): on, the card holds the paused music; off or gone, it lets go
    val soundOn = MomentsSound.on
    LaunchedEffect(soundOn) { if (soundOn) MomentsAudio.claim(AudioOwner.CARD) else MomentsAudio.release(AudioOwner.CARD) }
    DisposableEffect(Unit) { onDispose { MomentsSound.stop(); MomentsAudio.release(AudioOwner.CARD) } }
    // Play on a card: the whole song from the preview's place, then Now Playing (the viewer's Play, without the viewer)
    fun play(m: Moment, at: Long) {
        MomentsAudio.played()
        Moments.markSeen(m)
        Playback.playSong(m.track, at)
        openRoom()
    }
    key(leads) { // the row with other cards before it is a new row
        MomentsCarousel(list, page, MomentOverlay.shown == null, ready, { i -> sel = leads.getOrNull(i) ?: list.getOrNull(i - ready.size)?.id }, ::view, ::play) { r ->
            openRecap(r.of, r.running, r.id, r.list, openRoom, sheets) { ShellNav.push(if (r.of is java.time.Year) Route2.Year(r.of) else Route2.Month(r.of as java.time.YearMonth)) }
        }
    }
}

/** The cards' sizes (the placement board, 2026-12-14). Pure, so they're tested. */
object MomentsGeo {
    const val PEEK = 0.7f // a card is this much of the width, the next one peeking
    const val GAP = 12f // between cards, and between the foot's pieces
    const val START = 16f // the first card from the edge
    // never past the mini player's sizes (2026-12-15, the user): see MiniSizes
    const val ROW = 48f // the foot's row: the buttons' touch targets
    const val PAD = 16f // inside a card, round its foot
    const val THUMB = 40f // the foot's song cover, the mini player's
    const val BTN = 40f // Play and Like: the visual circle (48 touch)
    const val BTN_ICON = 20f
    const val MUTE = 32f // the top-right Mute: the visual circle (48 touch)
    const val MUTE_ICON = 16f
    const val MUTE_INSET = 12f // from the card's corner

    /** [PEEK] of the width; narrower than 480 dp, wide enough for the foot's title ([TITLE] over its fixed pieces), the next card still showing [SLIVER]. */
    fun cardW(screenW: Float): Float =
        if (screenW >= 480f) screenW * PEEK else maxOf(screenW * PEEK, minOf(2 * PAD + THUMB + 2 * GAP + 2 * ROW + TITLE, screenW - START - GAP - SLIVER))
    private const val TITLE = 112f
    private const val SLIVER = 24f
    fun cardH(cardW: Float): Float = cardW * CARD_RATIO
}

/** A card's width and height: 3:4 always, held to [CARD_MAX] of the screen's height (the width follows). */
@Composable
internal fun momentCardSize(): Pair<Dp, Dp> {
    val cfg = LocalConfiguration.current
    val h = minOf(MomentsGeo.cardH(MomentsGeo.cardW(cfg.screenWidthDp.toFloat())), cfg.screenHeightDp * CARD_MAX)
    return (h / CARD_RATIO).dp to h.dp
}

/** The cards side by side, snapping one at a time; the centred one plays. [ready]: a month's and a year's card before them all. [index]: the page. */
@Composable
private fun MomentsCarousel(list: List<Moment>, index: Int, active: Boolean, ready: List<Ready>, onIndex: (Int) -> Unit, view: (Int) -> Unit, play: (Moment, Long) -> Unit, openReady: (Ready) -> Unit) {
    val before = ready.size
    val cfg = LocalConfiguration.current
    val (w, h) = momentCardSize()
    val pager = androidx.compose.foundation.pager.rememberPagerState(index) { list.size + before }
    LaunchedEffect(pager.settledPage) { if (pager.settledPage != index) onIndex(pager.settledPage) }
    LaunchedEffect(index) { if (pager.settledPage != index && !pager.isScrollInProgress) pager.animateScrollToPage(index) }
    val shape = Shape2.rounded(Shape2.card(LocalScreenCorner.current))
    androidx.compose.foundation.pager.HorizontalPager(
        pager, Modifier.padding(vertical = Space2.s).fillMaxWidth().height(h),
        contentPadding = PaddingValues(start = MomentsGeo.START.dp, end = cfg.screenWidthDp.dp - w - MomentsGeo.START.dp),
        pageSpacing = MomentsGeo.GAP.dp, key = { ready.getOrNull(it)?.id ?: list.getOrNull(it - before)?.id ?: "none" },
    ) { page ->
        val i = page - before
        ready.getOrNull(page)?.let { r -> return@HorizontalPager RecapCard(r, shape, ::playRecap) { openReady(r) } }
        // centred, Home in sight and the viewer closed: one visit, through which the tag stays
        val visiting = page == pager.settledPage && active && !LocalHomeHeld.current()
        val tag = remember { booleanArrayOf(false) }
        tag[0] = NewTag.shows(tag[0], list[i].id in Moments.seen, visiting)
        // the tag sits over both kinds of card, so it fades through the snap between them
        Box(Modifier.fillMaxSize()) {
            if (page == pager.settledPage) MomentCard(list, i, active && !pager.isScrollInProgress, tag[0], onOpen = { view(i) }, onPlay = { play(list[i], it) }, shape = shape)
            else MomentPeek(list[i], shape, tag[0], onOpen = { view(i) }, onPlay = { play(list[i], it) })
            NewCorner(tag[0])
        }
    }
}

/** The card's "New" tag (2026-12-17, the user: small): on a moment not seen yet. Pure, so it's tested. */
internal object NewTag {
    val TEXT get() = Type2.caption // never past MiniSizes.ARTIST
    const val FILL = 0.6f // black under white ink: 4.5:1 even on a white cover (the Mute's 0.35 is enough for an icon only)
    /** Not seen: shown. Seen during this visit ([was] shown, still [visiting]): kept till the card is left or the viewer opened over it. */
    fun shows(was: Boolean, seen: Boolean, visiting: Boolean): Boolean = !seen || (was && visiting)
}

/** A card's accessibility state while it has the "New" tag. */
private fun Modifier.newState(new: Boolean) = semantics { if (new) stateDescription = "New" }

/** A card off centre: its cover, the fade, the foot and the Mute as the playing card has them (nothing moves at the snap). Tap: the viewer. */
@Composable
private fun MomentPeek(m: Moment, shape: androidx.compose.ui.graphics.Shape, new: Boolean, onOpen: () -> Unit, onPlay: (Long) -> Unit) = Theme2(dark = true) {
    val ctx = LocalContext.current
    val d = Moments.rememberDetails(m.track, remember(m.id) { metered(ctx) }) // the neighbours' are prefetched already
    Box(Modifier.fillMaxSize().clip(shape).newState(new).tap(remember { MutableInteractionSource() }, "Open ${m.artist}'s moment", true, onClick = onOpen)) {
        ArtImage(m.track.art, Modifier.matchParentSize(), 0.dp)
        FootFade()
        MomentFoot(m, FootPad.align(Alignment.BottomCenter), onPlay = { onPlay(d?.window?.start ?: 0L) })
        MuteCorner(!MomentsSound.on, onMute = { MomentsSound.toggle(AudioOwner.CARD) })
    }
}

private val FootPad = Modifier.padding(MomentsGeo.PAD.dp)

/**
 * The card's foot fade (2026-12-15, the user: no blur, it flickered): a plain black gradient rising [CardFade.FRACTION]
 * of the card, eased from none to [CardFade.MAX] and dithered so it doesn't band, so the foot reads on any cover or video.
 */
@Composable
private fun BoxScope.FootFade() = Box(
    Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(CardFade.FRACTION).drawWithCache {
        val paint = android.graphics.Paint().apply {
            isDither = true
            shader = android.graphics.LinearGradient(0f, 0f, 0f, size.height, CardFade.COLORS, CardFade.POS, android.graphics.Shader.TileMode.CLAMP)
        }
        onDrawBehind { drawIntoCanvas { it.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint) } }
    },
)

/** The card's foot fade. Pure numbers, so they're tested. */
object CardFade {
    const val FRACTION = 0.38f // of the card's height
    const val MAX = 0.75f // the black at the card's foot
    const val EASE_END = 0.7f // eased in by here, flat under the foot's text
    /** The scrim's black by place, the fade's top (0) to the card's foot (1): a smoothstep, none at the top. */
    fun alphaAt(t: Float): Float { val x = (t / EASE_END).coerceIn(0f, 1f); return MAX * x * x * (3 - 2 * x) }
    private const val STEPS = 16
    internal val POS = FloatArray(STEPS + 1) { it / STEPS.toFloat() }
    internal val COLORS = IntArray(STEPS + 1) { (alphaAt(POS[it]) * 255).roundToInt() shl 24 } // black at that alpha
}

/**
 * The centred moment's card: it plays muted only while it's on screen, the app is in front and the viewer isn't open
 * (and not once its song is the one playing). [shape]: its clip.
 */
@Composable
private fun MomentCard(list: List<Moment>, index: Int, active: Boolean, new: Boolean, onOpen: () -> Unit, onPlay: (Long) -> Unit, shape: androidx.compose.ui.graphics.Shape) {
    val m = list[index]
    val ctx = LocalContext.current
    val metered = remember(m.id) { metered(ctx) }
    val d = Moments.rememberDetails(m.track, metered)
    LaunchedEffect(index) { listOfNotNull(list.getOrNull(index + 1), list.getOrNull(index - 1)).forEach { Warm.prefetch(ctx, it, metered) } } // the neighbours, ready for a swipe
    val life by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    var visible by remember { mutableStateOf(false) }
    // live: Moments is on screen and the app in front, the music not playing; [active] off (the viewer open, a snap) only
    // pauses this card: the session's sound stays as it is for the next moment
    val live = visible && life.isAtLeast(Lifecycle.State.RESUMED) && !Playback.playing
    val on = active && live && Playback.current?.id != m.id // the music playing: let go, no download beside it
    val reduced = reducedMotion()
    // paused (not let go, so it picks up where it was): Now Playing open or rising, a page or sheet over Home, or the music playing
    val held = LocalHomeHeld.current() || Playback.playing
    // the Mute circle unmutes the card in place: the music pauses meanwhile (never two songs at once) and plays on when it's
    // muted again or the card stops (scrolled off, a page over Home, the viewer opened) without Play, as the viewer does
    // who paused the music is MomentsAudio's one record (never this card's own), so the viewer can take it over
    val sound = remember { CardSound() }
    val muted = sound.muted
    // stops on going from live to not (a new card starts unmeasured, never live: that is no stop)
    var wasLive by remember { mutableStateOf(false) }
    LaunchedEffect(live) { if (live) wasLive = true else if (wasLive) MomentsSound.stop() }
    // unmuted: the next moment's sound buffers ahead, so a snap on plays it at once ([Warm], as the viewer does)
    LaunchedEffect(index, muted, on) { if (on) { if (muted) Warm.clear() else list.getOrNull(index + 1)?.let { Warm.next(ctx, it, metered, loop = true) } } }
    val load = remember(m.id) { MomentLoad(m.id) }
    val p = key(load.attempt) { rememberPreview(m.track, d?.let { if (load.failed) it.copy(kind = Kind.Cover) else it }, on, muted = muted || load.failed, paused = held, loop = true, small = true, onEnd = {}) }
    WatchLoad(load, waiting = LoadTiming.waiting(d == null, p?.frameWaiting == true, p?.buffering == true, load.loaded, moving = p?.wantFrame == true), failed = p?.failed == true, running = on && !held)
    JankLog(on && !held, "card")
    val buffering = LoadTiming.soundArc(p?.buffering == true, load.loaded, moving = p?.wantFrame == true)
    LaunchedEffect(m.id, on, held) { if (on && !held) { delay(SEEN_AFTER_MS); Moments.markSeen(m) } }
    val tone = rememberMomentTone(m.track.art)
    val ref = remember { FrameRef() }
    SideEffect { ref.preview = p }
    DisposableEffect(ref) { MomentOverlay.card = ref; onDispose { if (MomentOverlay.card === ref) MomentOverlay.card = null } }
    Theme2(dark = true) {
        Box(
            Modifier.fillMaxSize()
                .onGloballyPositioned { visible = it.boundsInWindow().height > it.size.height * 0.25f }
                .graphicsLayer { this.shape = shape; clip = true }
                .frameOf(ref)
                .newState(new)
                .tap(remember { MutableInteractionSource() }, "Open ${m.artist}'s moment", true, onClick = onOpen),
        ) {
            // keyed by the moment only: its preview arriving fades its video or words in, never the whole card again
            val kind = if (load.failed) Kind.Cover else d?.kind
            // by id: a refresh re-scoring the same moment is no change (no fade)
            val byId = remember { HashMap<String, Moment>() }.also { it[m.id] = m }
            Crossfade(m.id, Modifier.fillMaxSize(), animationSpec = Motion2.fade(), label = "moment") { id ->
                val x = byId[id] ?: m
                val xp = p.takeIf { x.id == m.id }
                MomentStage(x, Moments.rememberDetails(x.track, metered), xp, tone, big = false, reduced = reduced, top = Space2.gutter, bottom = PANEL_H, load = load.takeIf { x.id == m.id })
            }
            CanvasLoop(kind, p, m.track.art, tone.field)
            FootFade()
            MomentFoot(m, FootPad.align(Alignment.BottomCenter), onPlay = { onPlay(p?.pos ?: d?.window?.start ?: 0L) })
            MuteCorner(muted, buffering = buffering, accent = tone.accent, reduced = reduced, onMute = sound::toggle)
        }
    }
}

internal const val CARD_RATIO = 4f / 3f // 3:4 portrait (width:height, 2026-12-14, the user)
internal const val CARD_MAX = 0.5f // of the screen's height
private const val SEEN_AFTER_MS = 3_000L // shown this long in the card: seen
private val PANEL_H = (MomentsGeo.PAD * 2 + MomentsGeo.ROW).dp // what the foot covers at the card's foot: the lyric and the video sit above it

/** No moments yet: what they are, and a way to start (Search, to follow artists). */
@Composable
private fun MomentsEmpty(onFind: () -> Unit) = Column(Modifier.padding(top = Space2.s)) {
    val c = T2.c
    SectionHeader("Moments", action = null)
    Column(
        Modifier.padding(horizontal = Space2.gutter).fillMaxWidth().frostButton(Shape2.rounded(Shape2.card(LocalScreenCorner.current))).padding(Space2.l),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(Space2.m)) {
            listOf(Icons2.History, Icons2.Heart, Icons2.Artist).forEach { ic ->
                Box(Modifier.size(EMPTY_RING).drawBehind {
                    val w = 1.5.dp.toPx()
                    drawCircle(c.text2, radius = size.minDimension / 2 - w / 2, center = Offset(size.width / 2, size.height / 2), style = Stroke(w, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))))
                }, contentAlignment = Alignment.Center) { Icon2(ic, c.text2, Ctl.SMALL) }
            }
        }
        BasicText("Moments start as you listen", Modifier.padding(top = Space2.gutter), style = Type2.title.copy(color = c.text))
        BasicText("Replay a favourite, like a song or follow an artist. Their best parts show up here.", Modifier.padding(top = Space2.xs), style = Type2.secondary.copy(color = subInk()))
        PillButton(Icons2.Artist, "Find artists to follow", Modifier.padding(top = Space2.gutter), onClick = onFind)
    }
}

private val EMPTY_RING = 52.dp
