package com.wetune.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import com.wetune.sources.Track
import kotlinx.coroutines.delay
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.wetune.ui.Radius
import com.wetune.ui.Rows
import com.wetune.ui.Space
import androidx.compose.ui.zIndex
import com.wetune.Playback
import com.wetune.ui.Cover
import com.wetune.ui.Icon
import com.wetune.ui.Icons
import com.wetune.ui.Txt
import com.wetune.ui.Type
import com.wetune.ui.WT
import com.wetune.ui.press
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import com.wetune.ui.Motion
import com.wetune.ui.SwipeAction

/**
 * The queue (full screen): Shuffle / Repeat / Automix pills, then every song. Drag a row's handle to reorder, swipe a
 * row left to remove it, tap to play it. The playing row is marked.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun QueuePanel(modifier: Modifier = Modifier, tools: Boolean = true) {
    val c = WT.c
    val queue = Playback.queue
    val index = Playback.index
    Column(modifier.fillMaxSize()) {
        // R8-A5: pills, then "Playing Next · from …"
        if (tools) QueuePills() // upright they're in the page's tray (QueueTray)
        Row(Modifier.fillMaxWidth().padding(top = Space.l, bottom = Space.xs), verticalAlignment = Alignment.Bottom) {
            Txt("Playing Next", Type.title)
            val sub = Playback.from?.second?.let { "from $it" }.orEmpty()
            Txt(sub, Type.sub.copy(textAlign = androidx.compose.ui.text.style.TextAlign.End), Modifier.weight(1f).padding(start = Space.s), color = c.onSecondary)
        }
        // opens at the playing song (scrolling there after the first layout built the top rows, then built these again)
        val state = rememberLazyListState(initialFirstVisibleItemIndex = (index - 1).coerceAtLeast(0))
        val rowPx = with(LocalDensity.current) { Rows.two.toPx() }
        var dragging by remember { mutableIntStateOf(-1) }
        var dragOffset by remember { mutableFloatStateOf(0f) }
        // While a row is dragged the list reorders here only (instant, under the finger); the player gets one move on
        // release, and this order stays on screen until the player's queue matches it (moving the player on every
        // step made its slower replies redraw the list mid-drag: rows jumped about).
        var local by remember { mutableStateOf<List<Track>?>(null) }
        var dragFrom by remember { mutableIntStateOf(-1) }
        LaunchedEffect(queue, dragging) {
            if (local == null || dragging >= 0) return@LaunchedEffect
            if (queue.map { it.id } == local!!.map { it.id }) local = null
            else { delay(1500); local = null } // the player never confirmed: show what it has
        }
        // once the player's queue matches the order on screen, show it this very frame: it holds new Track objects, and the
        // old copy kept until the effect above cleared it never matched the playing one (that row's mark blinked off)
        val shown = local?.takeUnless { l -> l.size == queue.size && l.indices.all { l[it].id == queue[it].id } } ?: queue
        val playing = queue.getOrNull(index)
        val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
        val reach = with(LocalDensity.current) { 88.dp.toPx() } // how far a slide must go to count, as on song rows
        // keys survive moves so a row being dragged keeps its gesture; repeats of the same song get a counter
        val keys = remember(shown) { val seen = HashMap<String, Int>(); shown.map { t -> val n = seen.merge(t.id, 1, Int::plus)!!; "${t.id}#$n" } }
        LazyColumn(Modifier.weight(1f), state = state, contentPadding = PaddingValues(bottom = Space.m)) {
            itemsIndexed(shown, key = { i, _ -> keys.getOrElse(i) { "$i" } }) { i, t ->
                val current = t === playing
                val isDragged = dragging == i
                val swipe = remember { Animatable(0f) }
                val scope = rememberCoroutineScope()
                val idx by rememberUpdatedState(i)
                Box(
                    Modifier.fillMaxWidth().height(Rows.two)
                        .then(if (isDragged) Modifier.zIndex(1f) else Modifier.animateItem())
                        .graphicsLayer { translationY = if (isDragged) dragOffset else 0f },
                ) {
                // behind the row, only as wide as it has slid: right plays it next, left removes it
                SwipeAction(Icons.PlayNext, "Play next", Alignment.CenterStart, { swipe.value }, reach)
                SwipeAction(Icons.RemoveFromList, "Remove", Alignment.CenterEnd, { -swipe.value }, reach)
                Row(
                    Modifier.fillMaxWidth().height(Rows.two)
                        .graphicsLayer { translationX = swipe.value }
                        .clip(Radius.Container)
                        .background(if (current || isDragged) c.chip else Color.Transparent)
                        .pointerInput(Unit) {
                            detectHorizontalDragGestures(
                                onDragEnd = {
                                    val v = swipe.value
                                    scope.launch {
                                        if (v <= -reach) { swipe.animateTo(-size.width.toFloat(), Motion.small()); Playback.remove(idx); swipe.snapTo(0f) }
                                        else {
                                            val cur = Playback.index
                                            // moved, not added again; from above the playing song it lands right after it at `cur`
                                            if (v >= reach && idx != cur && idx != cur + 1) Playback.move(idx, if (idx < cur) cur else cur + 1)
                                            swipe.animateTo(0f, Motion.small())
                                        }
                                    }
                                },
                                onDragCancel = { scope.launch { swipe.animateTo(0f, Motion.small()) } },
                                onHorizontalDrag = { ch, d ->
                                    ch.consume()
                                    val before = swipe.value
                                    // past the threshold it drags with resistance, and stops at 1.5× it
                                    val next = (before + if (abs(before) > reach) d * 0.35f else d).coerceIn(-reach * 1.5f, reach * 1.5f)
                                    scope.launch { swipe.snapTo(next) }
                                    if ((abs(before) < reach) != (abs(next) < reach)) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                },
                            )
                        }
                        // long-press: the same song menu as everywhere else
                        .press(if (current) "${t.title}, playing" else "Play ${t.title}", onLongClick = { com.wetune.ui.TrackMenu.show(t) }, feel = com.wetune.ui.Feel.Row) { Playback.skipTo(i) }
                        .semantics {
                            customActions = listOfNotNull(
                                CustomAccessibilityAction("Remove from queue") { Playback.remove(idx); true },
                                Playback.index.let { cur -> if (idx != cur && idx != cur + 1) CustomAccessibilityAction("Play next") { Playback.move(idx, if (idx < cur) cur else cur + 1); true } else null },
                                if (idx > 0) CustomAccessibilityAction("Move up") { Playback.move(idx, idx - 1); true } else null,
                                if (idx < queue.lastIndex) CustomAccessibilityAction("Move down") { Playback.move(idx, idx + 1); true } else null,
                            )
                        }
                        .padding(start = Space.s),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.m),
                ) {
                    Box {
                        Cover(t.art, 44.dp, Radius.small)
                        if (current) Box(Modifier.size(44.dp).clip(Radius.Small).background(Color(0x66000000)), contentAlignment = Alignment.Center) {
                            Icon(Icons.Playing, Color.White, 18.dp)
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        Txt(t.title, Type.row)
                        Txt(t.artist, Type.sub, color = c.onSecondary)
                    }
                    Box(
                        Modifier.size(Rows.target).pointerInput(Unit) {
                            detectDragGestures(
                                onDragStart = { local = Playback.queue; dragFrom = idx; dragging = idx; dragOffset = 0f },
                                onDragEnd = {
                                    if (dragFrom >= 0 && dragging >= 0 && dragFrom != dragging) Playback.move(dragFrom, dragging) // one move, on release
                                    dragging = -1; dragOffset = 0f; dragFrom = -1
                                },
                                onDragCancel = { local = null; dragging = -1; dragOffset = 0f; dragFrom = -1 },
                                onDrag = { ch, d ->
                                    ch.consume()
                                    dragOffset += d.y
                                    val list = local ?: return@detectDragGestures
                                    val steps = (dragOffset / rowPx).roundToInt()
                                    val to = (dragging + steps).coerceIn(0, list.lastIndex)
                                    if (steps != 0 && to != dragging) {
                                        // hold the list still: by default it follows its top row by key, so dragging the
                                        // top visible song down scrolled every row above it out of view
                                        state.requestScrollToItem(state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset)
                                        local = list.toMutableList().apply { add(to, removeAt(dragging)) } // on screen only
                                        dragOffset -= (to - dragging) * rowPx
                                        dragging = to
                                    }
                                },
                            )
                        },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Grip, c.onSecondary, 18.dp) }
                }
                }
            }
        }
    }
}

/** Upright, the Queue page's tray (the lid's tools): Shuffle · Repeat · Automix, as [QueuePills]. */
@Composable
internal fun QueueTray() {
    val repeatOne = Playback.repeat == androidx.media3.common.Player.REPEAT_MODE_ONE
    TrayItem(Icons.Shuffle, "Shuffle", Playback.shuffle) { Playback.toggleShuffle() }
    TrayItem(if (repeatOne) Icons.RepeatOne else Icons.Repeat, if (repeatOne) "Repeat one" else "Repeat", Playback.repeat != androidx.media3.common.Player.REPEAT_MODE_OFF) { Playback.cycleRepeat() }
    TrayItem(Icons.Automix, "Automix", com.wetune.Settings.autoplay) { com.wetune.Settings.autoplay = !com.wetune.Settings.autoplay }
}
