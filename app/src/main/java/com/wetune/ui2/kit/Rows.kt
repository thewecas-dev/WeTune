package com.wetune.ui2.kit

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.wetune.Library
import com.wetune.Playback
import com.wetune.sources.Track
import com.wetune.ui2.*
import androidx.lifecycle.compose.currentStateAsState
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Row sizes: every row is 64, 16 from the screen edge, 48 art at a sixth (8); the press wash sits 8 in, 8 around the art. */
internal object RowDims {
    val ART = Space2.touch
    val ART_CORNER = Shape2.cover(ART)
    val WASH_INSET = Space2.s
    val WASH_CORNER = Shape2.around(ART_CORNER, Space2.s) // 16
    val ICON_SLOT = Space2.l // a setting / menu row's leading icon column
    const val LIFT = 1.02f // a row picked up to drag (Collections rule 8)
}

/**
 * The one swipe on song rows: right = Play next, left = Like. In playlist edit mode left =
 * Remove and right does nothing. Pure, so it's tested. The Queue has its own swipe (np/QueueRoom.kt): left = Remove.
 */
object Swipe {
    enum class Act { None, PlayNext, Like, Remove }

    const val RESIST = 0.35f // past the threshold the row drags at a third of the finger
    const val MAX = 1.5f // and stops at 1.5× the threshold

    /** What letting go at [dx] (px, + = right) does, for a threshold [reach]. */
    fun act(dx: Float, reach: Float, edit: Boolean): Act = when {
        dx >= reach && !edit -> Act.PlayNext
        dx <= -reach -> if (edit) Act.Remove else Act.Like
        else -> Act.None
    }

    /** Where the row goes when the finger moves [delta] from [before]. */
    fun drag(before: Float, delta: Float, reach: Float, edit: Boolean): Float {
        val next = before + if (abs(before) > reach) delta * RESIST else delta
        return next.coerceIn(-reach * MAX, if (edit) 0f else reach * MAX)
    }

    /** True when a move crossed the threshold, either way (one haptic tick). */
    fun crossed(before: Float, after: Float, reach: Float): Boolean = (abs(before) >= reach) != (abs(after) >= reach)
}

/**
 * The 64 dp row every list uses. Press: 97% plus a Raised wash 8 in from the sides at corner 16; [lifted]: the wash
 * always, at 102% (dragging). [marked]: a soft fill in the wash's shape (the Queue's playing song). Disabled: 38%, not tappable. [pressed] forces the look (the Kit shows states still).
 */
@Composable
fun Row2(
    label: String, modifier: Modifier = Modifier, enabled: Boolean = true, pressed: Boolean? = null, lifted: Boolean = false, marked: Boolean = false,
    onLongClick: (() -> Unit)? = null, onClick: (() -> Unit)? = null, tall: Boolean = false, content: @Composable RowScope.() -> Unit, // [tall]: grows with a second line of [RowText]'s sub
) {
    val c = T2.c
    val source = remember { MutableInteractionSource() }
    val down = pressedOf(source, pressed)
    val wash by animateFloatAsState(if (down || lifted) 1f else 0f, if (down) Motion2.pressIn() else Motion2.pressOut(), label = "wash")
    val s = pressScale(down, if (lifted) RowDims.LIFT else 1f)
    val press = rowPress()
    Row(
        modifier.fillMaxWidth().then(if (tall) Modifier.heightIn(min = Space2.row) else Modifier.height(Space2.row))
            .graphicsLayer { scaleX = s; scaleY = s; alpha = if (enabled) 1f else Alpha2.DISABLED }
            .drawBehind {
                val i = RowDims.WASH_INSET.toPx()
                fun fill(color: Color) = drawRoundRect(color, Offset(i, 0f), Size(size.width - 2 * i, size.height), CornerRadius(RowDims.WASH_CORNER.toPx()))
                if (marked) fill(c.fill)
                if (wash > 0f) fill(press.copy(alpha = press.alpha * wash))
            }
            .tap(source, label, enabled, onLongClick = onLongClick, onClick = onClick)
            .padding(start = Space2.gutter, end = Space2.xs),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space2.m),
        content = content,
    )
}

/** A row's title and optional second line in its colour, softer ([plays] and [tail]: see [PlaysLine]). */
@Composable
fun RowScope.RowText(title: String, sub: String? = null, titleColor: Color = T2.c.text, subLines: Int = 1, plays: String = "", tail: String = "", titleLines: Int = 1) {
    Column(Modifier.weight(1f)) {
        BasicText(title, style = Type2.row.copy(color = titleColor), maxLines = titleLines, overflow = TextOverflow.Ellipsis)
        if (sub != null) PlaysLine(sub, plays, tail, Type2.secondary.copy(color = subInk(titleColor)), subLines)
    }
}

/**
 * A song's second line: [lead] (the artist) · [plays] · [tail] (the album). With a play count it is one line: the count shows
 * whole or not at all, the tail is cut first, then the artist, who always keeps half the line. Screen readers always get it all.
 */
@Composable
fun PlaysLine(lead: String, plays: String, tail: String = "", style: TextStyle, lines: Int = 1) {
    val all = listOf(lead, if (plays == lead) "" else plays, tail).filter { it.isNotBlank() }.joinToString(" · ") // no artist: the lead may be the count itself
    if (plays.isEmpty() || lead.isBlank() || lead == plays) return BasicText(all, style = style, maxLines = lines, overflow = TextOverflow.Ellipsis)
    Layout(
        { for (s in listOf(lead, " · $plays", if (tail.isBlank()) "" else " · $tail")) BasicText(s, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        Modifier.clearAndSetSemantics { text = AnnotatedString(all) },
    ) { (a, p, b), cs ->
        val count = p.measure(Constraints())
        val (leadW, tailW) = PlaysFit.widths(a.maxIntrinsicWidth(Constraints.Infinity), count.width, cs.maxWidth)
        val artist = a.measure(Constraints(maxWidth = leadW))
        val at = if (PlaysFit.shows(leadW, count.width, cs.maxWidth)) artist.width + count.width else artist.width
        val end = b.measure(Constraints(maxWidth = tailW))
        layout((at + end.width).coerceIn(cs.minWidth, cs.maxWidth), maxOf(artist.height, count.height)) {
            artist.placeRelative(0, 0)
            if (at > artist.width) count.placeRelative(artist.width, 0)
            if (tailW > 0) end.placeRelative(at, 0)
        }
    }
}

/** What [PlaysLine] gives each part of a line [max] wide (px). Pure, so it's tested. */
internal object PlaysFit {
    /** The count shows beside a lead [lead] wide. */
    fun shows(lead: Int, plays: Int, max: Int) = lead + plays <= max

    /** The lead's and the tail's widths, for a lead [natural] wide: the count goes when the lead would get under half the line, the tail when under a sixth is left. */
    fun widths(natural: Int, plays: Int, max: Int): Pair<Int, Int> {
        val lead = if (natural + plays <= max || max - plays < max / 2) minOf(natural, max) else max - plays
        val left = max - lead - if (shows(lead, plays, max)) plays else 0
        return lead to if (left >= max / 6) left else 0
    }
}

enum class RowMode { Plain, Edit }

/**
 * The song row: album, playlist, search, history, the Queue. Playing = title and marker in the cover colour [accent].
 * [number]: the album track row (the number sits in the art slot). [mode]: Edit makes
 * swipe-left Remove ([onRemove]) and swaps ⋯ for a drag handle. [swipePreview]: a fixed offset in dp (Kit only).
 * [plays]: its play count after the artist (album, artist and playlist pages, see showsPlays, and search's results).
 * [video]: its whole 16:9 picture in a taller row, the title on up to two lines (Search's Videos filter).
 */
@Composable
fun SongRow(
    t: Track, modifier: Modifier = Modifier, accent: Color = T2.c.text, playing: Boolean = Playback.current?.id == t.id,
    marker: Boolean = playing && Playback.playing, // the bars only while it actually plays; paused keeps the colour
    number: Int? = null, mode: RowMode = RowMode.Plain, enabled: Boolean = true, pressed: Boolean? = null, lifted: Boolean = false,
    swipe: Boolean = true, swipePreview: Dp? = null, handle: Modifier = Modifier, onRemove: (() -> Unit)? = null, divider: Boolean = false, plays: Boolean = false, video: Boolean = false,
    there: () -> Boolean = { true }, // the song is still in its list: else its sheet doesn't come back
    onMore: (() -> Unit)? = null, onClick: () -> Unit,
) {
    val c = T2.c
    val sheets = LocalSheets.current
    val openCard = LocalOpenCard.current
    val more = onMore ?: sheets?.let { s -> { s.show(valid = there) { SongSheet(t, open = openCard, onRemove = onRemove) } } }
    val toasts = LocalToasts.current
    val edit = mode == RowMode.Edit
    SwipeBox(
        edit = edit, liked = Library.isLiked(t), enabled = swipe && enabled, preview = swipePreview, modifier = modifier,
        onAct = { a ->
            when (a) {
                Swipe.Act.PlayNext -> { Playback.playNext(t); toasts.show("Plays next") }
                Swipe.Act.Like -> {
                    val wasLiked = Library.isLiked(t)
                    Library.toggleLike(t)
                    if (wasLiked) toasts.show("Removed from Liked") { Library.toggleLike(t) }
                }
                Swipe.Act.Remove -> onRemove?.invoke()
                Swipe.Act.None -> {}
            }
        },
    ) { m ->
        // [divider] (Round 3, ref 21): a hairline under the row, from the text's start to the gutter
        val line = if (!divider) Modifier else Modifier.drawBehind {
            val y = size.height - 0.5f
            drawLine(c.separator, Offset((Space2.gutter + RowDims.ART + Space2.m).toPx(), y), Offset(size.width - Space2.gutter.toPx(), y), 1f)
        }
        Row2(t.title, m.then(line), enabled = enabled, pressed = pressed, lifted = lifted, onLongClick = more, onClick = onClick, tall = video) {
            val ink = if (playing) accent else c.text
            if (number != null) Box(Modifier.size(RowDims.ART), contentAlignment = Alignment.Center) {
                BasicText("$number", style = Type2.row.copy(color = if (playing) accent else c.text3, fontFeatureSettings = "tnum"))
            } else if (video) {
                val w = ArtDims.videoRow
                val h = w * 9 / 16
                ArtImage(t.art, Modifier.padding(vertical = Space2.s).size(w, h), Shape2.cover(h))
            } else ArtImage(t.art, Modifier.size(RowDims.ART), RowDims.ART_CORNER, size = RowDims.ART)
            RowText(t.title, t.artist, ink, plays = if (plays) com.wetune.playCount(t) else "", tail = if (number == null) t.album else "", titleLines = if (video) 2 else 1)
            if (marker) EqBars.Bars(accent)
            if (mode == RowMode.Plain) {
                if (more != null) IconButton2(Icons2.More, "More for ${t.title}", tint = c.text3, size = Ctl.SMALL, onClick = more)
            } else Box(handle.size(Space2.touch).semantics { contentDescription = "Drag to reorder" }, contentAlignment = Alignment.Center) { Icon2(Icons2.Grip, c.text3, Ctl.SMALL) }
        }
    }
}

/**
 * The shared swipe: the row slides, and behind it the uncovered strip (Raised) shows the action from that edge, dim
 * until letting go would do it. One haptic tick at the threshold. Accessible as custom actions too.
 */
@Composable
fun SwipeBox(
    edit: Boolean, liked: Boolean, enabled: Boolean, onAct: (Swipe.Act) -> Unit, modifier: Modifier = Modifier, preview: Dp? = null,
    content: @Composable (Modifier) -> Unit,
) {
    val d = LocalDensity.current
    val reach = with(d) { Space2.xxl.toPx() * 2 } // 96 dp
    val dx = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val act by rememberUpdatedState(onAct)
    val off = { preview?.let { with(d) { it.toPx() } } ?: dx.value }
    if (!enabled && preview == null) return content(modifier)
    Box(modifier.fillMaxWidth().semantics {
        customActions = buildList {
            if (!edit) add(CustomAccessibilityAction("Play next") { onAct(Swipe.Act.PlayNext); true })
            add(CustomAccessibilityAction(if (edit) "Remove" else if (liked) "Unlike" else "Like") { onAct(if (edit) Swipe.Act.Remove else Swipe.Act.Like); true })
        }
    }) {
        // the uncovered strip on each side, only as wide as the row has slid
        if (!edit) SwipeStrip(Alignment.CenterStart, { off() }, reach, Icons2.PlayNext, "Play next")
        SwipeStrip(
            Alignment.CenterEnd, { -off() }, reach,
            if (edit) Icons2.RemoveFromList else if (liked) Icons2.Heart else Icons2.HeartOn,
            if (edit) "Remove" else if (liked) "Unlike" else "Like", destructive = edit,
        )
        content(
            Modifier.graphicsLayer { translationX = off() }.then(
                if (preview != null) Modifier else Modifier.pointerInput(edit) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            val a = Swipe.act(dx.value, reach, edit)
                            if (a != Swipe.Act.None) act(a)
                            scope.launch { dx.animateTo(0f, Motion2.glide()) }
                        },
                        onDragCancel = { scope.launch { dx.animateTo(0f, Motion2.glide()) } },
                    ) { ch, delta ->
                        ch.consume()
                        val before = dx.value
                        val next = Swipe.drag(before, delta, reach, edit)
                        scope.launch { dx.snapTo(next) }
                        if (Swipe.crossed(before, next, reach)) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                },
            ),
        )
    }
}

@Composable
private fun BoxScope.SwipeStrip(align: Alignment, amount: () -> Float, reach: Float, ic: Ic2, label: String, destructive: Boolean = false) {
    val c = T2.c
    val base = swipeBase(destructive)
    val armed by remember { derivedStateOf { amount() >= reach } }
    val k by animateFloatAsState(if (armed) 1f else 0f, Motion2.fade(), label = "armed")
    Box(
        Modifier.matchParentSize() // the row's height; a lazy list leaves the height unbounded
            .layout { m, cs ->
                // past the slid amount by the row's own edge padding, so the Raised panel meets the row's content with no gap
                val a = amount()
                val w = (if (a > 0f) a + Space2.gutter.toPx() else 0f).coerceIn(0f, cs.maxWidth.toFloat()).toInt()
                val p = m.measure(Constraints.fixed(w, cs.maxHeight))
                layout(cs.maxWidth, cs.maxHeight) { p.place(if (align == Alignment.CenterEnd) cs.maxWidth - w else 0, 0) }
            }
            .drawBehind { swipeReveal(base, amount() / reach, fromStart = align == Alignment.CenterStart) }.graphicsLayer { clip = true },
        contentAlignment = align,
    ) {
        Row(
            Modifier.wrapContentWidth(unbounded = true).padding(horizontal = Space2.gutter)
                .graphicsLayer { alpha = (amount() / reach).coerceIn(0f, 1f) * (Alpha2.PRESSED_ICON + (1f - Alpha2.PRESSED_ICON) * k) },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space2.s),
        ) {
            Icon2(ic, c.text, Ctl.SMALL) // high contrast on the tint
            BasicText(label, style = Type2.label.copy(color = c.text), maxLines = 1)
        }
    }
}

/** Album or playlist (Library list, search, discography): square art, or [round] for an artist. [trailing]: a mark instead of ⋯. */
@Composable
fun CollectionRow(
    art: String?, title: String, sub: String, modifier: Modifier = Modifier, round: Boolean = false, pressed: Boolean? = null,
    trailing: Ic2? = null, onMore: (() -> Unit)? = null, thread: String? = null, onClick: () -> Unit,
) {
    val c = T2.c
    Row2(title, modifier, pressed = pressed, onLongClick = onMore, onClick = onClick) {
        TileArt(art, thread, RowDims.ART, if (round) RowDims.ART / 2 else RowDims.ART_CORNER)
        RowText(title, sub)
        when {
            trailing != null -> Box(Modifier.size(Space2.touch), contentAlignment = Alignment.Center) { Icon2(trailing, c.text3, Ctl.SMALL) }
            onMore != null -> IconButton2(Icons2.More, "More for $title", tint = c.text3, size = Ctl.SMALL, onClick = onMore)
        }
    }
}

/** An artist: circle art, no ⋯ ([chevron] where it opens the page from an album's end). */
@Composable
fun ArtistRow(art: String?, name: String, modifier: Modifier = Modifier, sub: String = "Artist", chevron: Boolean = false, pressed: Boolean? = null, thread: String? = null, onClick: () -> Unit) =
    CollectionRow(art, name, sub, modifier, round = true, pressed = pressed, trailing = if (chevron) Icons2.Chevron else null, thread = thread, onClick = onClick)

@Composable
private fun RowScope.LeadIcon(ic: Ic2, tint: Color) = Box(Modifier.width(RowDims.ICON_SLOT), contentAlignment = Alignment.Center) { Icon2(ic, tint, Ctl.SMALL) }

/** An on/off setting; the whole row toggles. The switch is a rounded rect, not a capsule. */
@Composable
fun SettingSwitchRow(ic: Ic2, title: String, on: Boolean, modifier: Modifier = Modifier, sub: String? = null, enabled: Boolean = true, pressed: Boolean? = null, onChange: (Boolean) -> Unit) {
    val c = T2.c
    Row2(title, modifier.semantics { stateDescription = if (on) "On" else "Off" }, enabled = enabled, pressed = pressed, onClick = { onChange(!on) }, tall = narrowScreen()) {
        LeadIcon(ic, c.text2)
        RowText(title, sub, subLines = if (narrowScreen()) 2 else 1)
        Switch2(on, Modifier.padding(end = Space2.m))
    }
}

/** A setting that opens a choice or a page: its value as the second line, a chevron. */
@Composable
fun SettingValueRow(ic: Ic2, title: String, value: String, modifier: Modifier = Modifier, enabled: Boolean = true, pressed: Boolean? = null, onClick: () -> Unit) {
    val c = T2.c
    Row2(title, modifier, enabled = enabled, pressed = pressed, onClick = onClick, tall = narrowScreen()) {
        LeadIcon(ic, c.text2)
        RowText(title, value, subLines = if (narrowScreen()) 2 else 1)
        // nudged so the chevron's stroke ends on a switch's right edge (row end − 16; centred it ends at row end − 24.7)
        Box(Modifier.size(Space2.touch), contentAlignment = Alignment.Center) { Icon2(Icons2.Chevron, c.text3, Ctl.SMALL, Modifier.offset(x = 8.dp)) }
    }
}

/** Song sheet, ⋯ menus. Red only for the destructive one. */
@Composable
fun MenuRow2(ic: Ic2?, label: String, sub: String? = null, modifier: Modifier = Modifier, destructive: Boolean = false, enabled: Boolean = true, pressed: Boolean? = null, onClick: () -> Unit) {
    val c = T2.c
    val ink = if (destructive) c.liked else c.text
    Row2(label, modifier, enabled = enabled, pressed = pressed, onClick = onClick) {
        if (ic != null) LeadIcon(ic, ink) else Spacer(Modifier.width(RowDims.ICON_SLOT)) // no icon: the slot stays, so labels line up
        RowText(label, sub, ink)
    }
}

/** A live search suggestion: the menu row with a search icon, and a fill-in arrow that puts it into the field. */
@Composable
fun SuggestionRow(text: String, modifier: Modifier = Modifier, pressed: Boolean? = null, onFill: () -> Unit, onClick: () -> Unit) {
    val c = T2.c
    Row2(text, modifier, pressed = pressed, onClick = onClick) {
        Box(Modifier.width(RowDims.ART), contentAlignment = Alignment.Center) { Icon2(Icons2.Search, c.text2, Ctl.SMALL) }
        RowText(text)
        IconButton2(Icons2.FillIn, "Fill in $text", tint = c.text3, size = Ctl.SMALL, onClick = onFill)
    }
}

/**
 * The playing marker as a live equaliser (2026-12-11, the user): ONE shared infinite transition ([Driver], in Root2)
 * runs only while a bar is on screen, the song plays, the app is visible and motion is on; every bar reads its
 * phase in the draw phase, so rows never recompose per frame. Reduce motion: the still marker's heights.
 */
object EqBars {
    private val X = floatArrayOf(6f, 10f, 14f, 18f) // the Playing icon's four bars, in its 24 viewport
    private val STILL = floatArrayOf(6f, 12f, 9f, 4f) // their still heights (Icons2.Playing)
    private val OFFSET = floatArrayOf(0f, 0.37f, 0.71f, 0.19f)
    // calm (2026-12-14, the user: too fast): each bar its own up-and-down period, so they never sync; each divides
    // the shared clock's loop, so the loop has no seam
    internal val PERIODS = intArrayOf(1_050, 1_400, 900, 1_260)
    const val PERIOD_MS = 12_600 // the shared clock's loop
    private const val TOP = 13f // the tallest bar (24 viewport, above the baseline at 19)
    const val LOW = 0.35f // the shortest a bar gets, of [TOP]

    /** Bar [i]'s height (24 viewport) at [phase] 0..1 of the loop; null phase = still. Eased (a cosine), 35–100 %. Pure, so it's tested. */
    fun height(i: Int, phase: Float?): Float {
        if (phase == null) return STILL[i]
        val cycles = phase * PERIOD_MS / PERIODS[i] + OFFSET[i]
        val s = 0.5f - 0.5f * kotlin.math.cos(cycles * 2f * Math.PI.toFloat())
        return TOP * (LOW + (1f - LOW) * s)
    }

    private var shown by mutableIntStateOf(0)
    private var phase by mutableStateOf<State<Float>?>(null)

    /** The one clock: placed once at the root. */
    @Composable
    fun Driver() {
        val life = androidx.lifecycle.compose.LocalLifecycleOwner.current
        val visible = life.lifecycle.currentStateAsState()
        val run = shown > 0 && Playback.playing && !com.wetune.ui2.reducedMotion() && visible.value.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
        if (run) {
            val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "eq")
            val p = t.animateFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(PERIOD_MS, easing = androidx.compose.animation.core.LinearEasing)), label = "eq")
            DisposableEffect(p) { phase = p; onDispose { if (phase === p) phase = null } }
        }
    }

    /** The bars, [tint], [size]: bounce while the clock runs, else stand still. */
    @Composable
    fun Bars(tint: Color, size: Dp = Ctl.TINY) {
        DisposableEffect(Unit) { shown++; onDispose { shown-- } }
        // its own layer: each frame redraws the bars alone, never the page round them (a page is the glass's backdrop: it re-blurred every frame a song played)
        Spacer(Modifier.size(size).graphicsLayer().drawBehind {
            val u = this.size.width / 24f
            val w = Ic2.STROKE.dp.toPx() // the hand-drawn set's line weight
            val ph = phase?.value
            for (i in X.indices) {
                val h = height(i, ph)
                drawLine(tint, Offset(X[i] * u, 19f * u), Offset(X[i] * u, (19f - h) * u), w, androidx.compose.ui.graphics.StrokeCap.Round)
            }
        })
    }

}

/** The swipe reveal's colour: the page or song's cover tint; destructive = red pulled toward that tint. */
@Composable
internal fun swipeBase(destructive: Boolean): Color {
    val c = T2.c
    val tint = (com.wetune.ui2.Tint.calm(LocalFrostTint.current(), c.frost) ?: c.raised).copy(alpha = 1f)
    return if (destructive) androidx.compose.ui.graphics.lerp(c.liked, tint, 0.3f) else tint
}

/** A swipe reveal: [base] as a gradient from the uncovered edge, stronger as the swipe goes, at the row wash's concentric corner. */
internal fun androidx.compose.ui.graphics.drawscope.DrawScope.swipeReveal(base: Color, progress: Float, fromStart: Boolean) {
    val p = progress.coerceIn(0f, 1f)
    val i = RowDims.WASH_INSET.toPx()
    val w = (size.width - 2 * i).coerceAtLeast(0f)
    if (w <= 0f) return
    val edge = base.copy(alpha = 0.35f + 0.6f * p)
    val inner = base.copy(alpha = 0.08f + 0.4f * p)
    val brush = androidx.compose.ui.graphics.Brush.horizontalGradient(if (fromStart) listOf(edge, inner) else listOf(inner, edge), startX = i, endX = i + w)
    drawRoundRect(brush, Offset(i, 0f), Size(w, size.height), CornerRadius(RowDims.WASH_CORNER.toPx()))
}
