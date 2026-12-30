package com.wetune.ui2.np

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.zIndex
import androidx.media3.common.Player
import com.wetune.Playback
import com.wetune.Settings
import com.wetune.sources.Track
import com.wetune.ui2.*
import com.wetune.ui2.kit.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions

/**
 * The queue room (NP board C): "Up next · from …", then every song as the board-2 song row with a drag handle. Hold
 * the handle and drag: the row lifts (102%, Raised) and the others glide; the player gets one move on release. Swipes
 * here: right = Play next (the row moves to just after the playing song), left = Remove (Undo). Tap plays it.
 */
@Composable
internal fun QueueRoom(accent: Color, openPage: (com.wetune.sources.Card) -> Unit, padTop: Dp, padBottom: Dp, modifier: Modifier = Modifier) {
    val c = T2.c
    val queue = Playback.queue
    if (queue.isEmpty()) return // still loading: the list starts, at the playing song, once there is one
    val index = Playback.index
    // shuffle on: the rows in the order they'll play (the player's shuffle), each still acting on its own queue index
    val plays = Playback.plays.takeIf { Playback.shuffle && it.size == queue.size }
    val sheets = LocalSheets.current
    val toasts = LocalToasts.current
    // it opens with the playing song on top, under the tools; the songs already played are above it
    val place = QueueOrder.place(index, plays, queue.size)
    val opened = remember { place }
    val state = rememberLazyListState(initialFirstVisibleItemIndex = QueueOrder.restItem(place))
    val rowPx = with(LocalDensity.current) { Space2.row.toPx() }
    val rowH = with(LocalDensity.current) { Space2.row.roundToPx() } // as a row is laid out
    var dragging by remember { mutableIntStateOf(-1) }
    var dragFrom by remember { mutableIntStateOf(-1) }
    var dragPx by remember { mutableFloatStateOf(0f) }
    // while dragging, the order changes on screen only; it's kept until the player's queue matches (or 1.5 s passes)
    var local by remember { mutableStateOf<List<Track>?>(null) }
    LaunchedEffect(queue, dragging) {
        val l = local ?: return@LaunchedEffect
        if (dragging >= 0) return@LaunchedEffect
        if (queue.map { it.id } != l.map { it.id }) delay(1500)
        local = null
    }
    val shown = local?.takeUnless { l -> l.size == queue.size && l.indices.all { l[it].id == queue[it].id } } ?: plays?.map { queue[it] } ?: queue
    val keys = remember(shown) { QueueOrder.keys(shown.map { it.id }) }

    /** The row held at [dragging] goes where [dragPx] has it. */
    fun settle() {
        val list = local ?: return
        val to = QueueOrder.target(dragging, dragPx, rowPx, list.size)
        if (to == dragging) return
        // hold the list still (it follows its first row by key otherwise)
        state.requestScrollToItem(state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset)
        local = QueueOrder.move(list, dragging, to)
        dragPx -= (to - dragging) * rowPx
        dragging = to
    }
    /** Where the held row is, down the part of the list that shows, and how tall that part is; null: it isn't laid out. */
    fun heldAt(): Pair<Float, Float>? = state.layoutInfo.let { l -> l.visibleItemsInfo.firstOrNull { it.index == dragging + 1 }?.let { it.offset + dragPx to (l.viewportEndOffset - l.afterContentPadding).toFloat() } }
    // a row held against the tools or the open bar takes the list along
    fun edge(): Float = if (dragging < 0) 0f else heldAt()?.let { (y, h) ->
        val slot = y - dragPx // the first and last rows' own places come into view too
        QueueOrder.edge(y, rowPx, h, moreUp = dragging > 0 || slot < 0f, moreDown = dragging < (local?.lastIndex ?: 0) || slot > h - rowPx)
    } ?: 0f
    val pushing by remember(rowPx) { derivedStateOf { edge() != 0f } }
    LaunchedEffect(pushing) {
        if (!pushing) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val by = edge() * ((now - last) / 1e9f).coerceAtMost(0.05f)
            val went = state.scrollBy(by)
            if (by != 0f && went == 0f) break // the list ends here
            dragPx += went; settle()
            last = now
        }
    }

    // nothing shows behind the tools: opened on the playing song (or at the top) the row before it is wholly gone in the gap over it, and as the list leaves that place the fade reaches down with it
    val held by animateFloatAsState(if (dragging >= 0) 1f else 0f, Motion2.fade(), label = "held") // a song in the hand shows whole
    LazyColumn(
        modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
            drawContent()
            val rest = QueueOrder.restItem(opened)
            val off = state.layoutInfo.visibleItemsInfo.minOfOrNull { if (it.index == 0 || it.index == rest) abs(it.offset).toDp().value else Float.MAX_VALUE } ?: 0f
            val gap = Space2.s.value // and a row's own air under its cover: none of the one before shows
            goneAbove(padTop.value - gap, QueueOrder.fade(off, gap, held))
        },
        state, PaddingValues(top = padTop, bottom = padBottom),
    ) {
        item("header") {
            val from = Playback.fromLine?.let { " · from $it" }.orEmpty()
            BasicText("QUEUE$from".uppercase(), Modifier.padding(horizontal = Space2.gutter, vertical = Space2.s), style = Type2.caption.copy(color = c.text3), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        itemsIndexed(shown, key = { i, _ -> keys.getOrElse(i) { "$i" } }, contentType = { _, _ -> "song" }) { i, t ->
            val idx by rememberUpdatedState(plays?.getOrNull(i) ?: i)
            val lifted = dragging == i
            val playing = t === queue.getOrNull(index) // the same object: a song queued twice marks only the playing copy
            Box(
                Modifier.then(if (lifted) Modifier.zIndex(1f) else Modifier.animateItem())
                    .graphicsLayer { translationY = if (lifted) dragPx + (heldAt()?.let { (y, h) -> QueueOrder.held(y, rowPx, h) } ?: 0f) else 0f },
            ) {
                // right = Play next (just after the playing song), left = Remove from the queue (Undo puts it back)
                // by the song: the queue may have changed since its sheet opened (Back from a page brings the sheet back)
                fun remove() { val at = queueAt(Playback.queue, t.id, idx); if (at < 0) return; Playback.remove(at); toasts.show("Removed from queue") { Playback.insert(at, t) } }
                QueueSwipe(
                    enabled = dragging < 0, canRemove = !playing,
                    onNext = { QueueOrder.playNextTo(idx, Playback.index)?.let { Playback.move(idx, it); toasts.show("Plays next") } },
                    onRemove = ::remove,
                ) { m ->
                    Row2(
                        t.title, m, lifted = lifted, marked = playing,
                        onLongClick = sheets?.let { s ->
                            {
                                s.show(valid = { queueAt(Playback.queue, t.id, idx) >= 0 }) {
                                    SongSheet(t, open = openPage, onRemove = if (playing) null else ::remove, removeLabel = "Remove from queue")
                                }
                            }
                        },
                        onClick = { Playback.skipTo(idx) },
                    ) {
                        ArtImage(t.art, Modifier.size(RowDims.ART), RowDims.ART_CORNER, size = RowDims.ART)
                        val ink = if (playing) easeInk(listOf(accent))!!.single() else c.text
                        RowText(t.title, t.artist, ink)
                        if (playing && Playback.playing) EqBars.Bars(ink) // paused: the colour only
                        // shortcut: no dragging in shuffle order (a list move doesn't move a song in the shuffle); add it with a shuffle-order command if wanted
                        Box( // its room stays either way: the rows never change width
                            Modifier.size(Space2.touch).then(if (plays != null) Modifier else Modifier.semantics { contentDescription = "Drag to reorder" }.pointerInput(Unit) {
                                detectDragGestures(
                                    onDragStart = { local = Playback.queue; dragFrom = idx; dragging = idx; dragPx = 0f },
                                    onDragEnd = {
                                        if (dragFrom >= 0 && dragging >= 0 && dragFrom != dragging) Playback.move(dragFrom, dragging)
                                        dragging = -1; dragPx = 0f; dragFrom = -1
                                    },
                                    onDragCancel = { local = null; dragging = -1; dragPx = 0f; dragFrom = -1 },
                                ) { ch, d ->
                                    ch.consume()
                                    dragPx += d.y
                                    settle()
                                }
                            }),
                            contentAlignment = Alignment.Center,
                        ) { if (plays == null) Icon2(Icons2.Grip, c.text3, Ctl.SMALL) }
                    }
                }
            }
        }
        // near the end of the queue: room under the last song, so the playing one can still sit on top
        item("tail") {
            val top = maxOf(opened, place)
            Spacer(
                Modifier.layout { m, cs -> m.measure(cs).let { p -> layout(p.width, QueueOrder.tail(p.height, rowH, top, shown.size)) {} } }
                    .fillParentMaxHeight(), // the list without its paddings
            )
        }
    }
}

/** The queue tools (labelled capsules, board 2b): Shuffle · Repeat (all / one) · Automix. */
@Composable
internal fun queueTools(): List<Tool> {
    val one = Playback.repeat == Player.REPEAT_MODE_ONE
    return listOf(
        Tool(Icons2.Shuffle, "Shuffle", Playback.shuffle) { Playback.toggleShuffle() },
        Tool(if (one) Icons2.RepeatOne else Icons2.Repeat, when { one -> "Repeat one"; Playback.repeat == Player.REPEAT_MODE_OFF -> "Repeat"; else -> "Repeat all" }, Playback.repeat != Player.REPEAT_MODE_OFF) { Playback.cycleRepeat() },
        Tool(Icons2.Automix, "Automix", Settings.autoplay) { Settings.autoplay = !Settings.autoplay },
    )
}

/**
 * The queue's own swipe (1.4.0, the user): right = Play next, left = Remove (not Like, as on other lists). The row slides
 * with the board-2 resistance, one tick at the threshold, and the uncovered strip shows what letting go does. The
 * playing row can't be removed. Never fights the list's scroll, the tap or the long-press ([sideSwipe]).
 */
@Composable
private fun QueueSwipe(enabled: Boolean, canRemove: Boolean, onNext: () -> Unit, onRemove: () -> Unit, content: @Composable (Modifier) -> Unit) {
    val c = T2.c
    val reach = with(LocalDensity.current) { QUEUE_REACH.toPx() }
    val dx = remember { Animatable(0f) }
    val held = remember { floatArrayOf(0f) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val en by rememberUpdatedState(enabled)
    val can by rememberUpdatedState(canRemove)
    val next by rememberUpdatedState(onNext)
    val remove by rememberUpdatedState(onRemove)
    Box(Modifier.fillMaxWidth().semantics {
        customActions = buildList {
            add(CustomAccessibilityAction("Play next") { onNext(); true })
            if (canRemove) add(CustomAccessibilityAction("Remove from queue") { onRemove(); true })
        }
    }) {
        val x = dx.value
        val base = swipeBase(destructive = x < 0f) // Remove: the cover-tinted red
        if (x != 0f) Row(
            Modifier.matchParentSize().drawBehind { swipeReveal(base, abs(dx.value) / reach, fromStart = dx.value > 0f) }.padding(horizontal = Space2.gutter),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space2.s, if (x > 0f) Alignment.Start else Alignment.End),
        ) {
            // the action fades in with the swipe; high contrast on the tint
            val fade = Modifier.graphicsLayer { alpha = (abs(dx.value) / reach).coerceIn(0f, 1f) }
            if (x > 0f) { Icon2(Icons2.PlayNext, c.text, Ctl.SMALL, fade); BasicText("Play next", fade, style = Type2.label.copy(color = c.text), maxLines = 1) }
            else { Icon2(Icons2.RemoveFromList, c.text, Ctl.SMALL, fade); BasicText("Remove", fade, style = Type2.label.copy(color = c.text), maxLines = 1) }
        }
        content(
            Modifier.graphicsLayer { translationX = dx.value }.sideSwipe(
                { en },
                onDrag = { d ->
                    val before = held[0]
                    held[0] = Swipe.drag(before, d, reach, edit = false).let { if (can) it else it.coerceAtLeast(0f) }
                    val to = held[0]
                    scope.launch { dx.snapTo(to) }
                    if (Swipe.crossed(before, to, reach)) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                },
                onEnd = { v ->
                    val a = if (v == null) Swipe.Act.None else NpBits.queueSwipe(held[0], reach, can)
                    held[0] = 0f
                    when (a) { Swipe.Act.PlayNext -> next(); Swipe.Act.Remove -> remove(); else -> {} }
                    scope.launch { dx.animateTo(0f, Motion2.glide()) }
                },
            ),
        )
    }
}

private val QUEUE_REACH = Space2.xxl * 2 // 96 dp, as every song row

/** Where the song [id], last seen at [was], is in [queue] now; -1: it's gone. */
internal fun queueAt(queue: List<Track>, id: String, was: Int): Int = if (queue.getOrNull(was)?.id == id) was else queue.indexOfFirst { it.id == id }
