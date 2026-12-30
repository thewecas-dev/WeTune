package com.wetune.ui2.np

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import com.wetune.Lyrics
import com.wetune.ui2.Accent2
import java.util.Locale
import kotlin.math.roundToInt

/*
 * The pure rules of the Now Playing room (phase 7), so they're tested: which part of the room is open and what Back
 * does, which lyric line is sung, how the queue reorders, and where everything sits.
 */

/**
 * One room (np4, the user's controls board 2026-12-11): resting (C3's centred stage under C2's title row), Lyrics or
 * Queue open (the open bar at the foot, labelled tools at the top), or Audio (the resting controls stay, tabs and
 * the audio content take the art's place). Plus full-screen lyrics and the immersive Canvas.
 */
object Room2 {
    enum class Mode { Rest, Lyrics, Queue, Audio }

    /**
     * Whether a touch while the chrome is hidden only reveals it (and is taken): full screen (lyrics or the Canvas, one rule),
     * except on the mini player ([onMini]), which never hides. Resting: never; a tap on the art also toggles cover ↔ Canvas.
     */
    fun revealOnly(fullScreen: Boolean, onMini: Boolean): Boolean = fullScreen && !onMini

    /** Audio's three tabs at the top (board AUA: a segmented track). */
    enum class AudioTab(val label: String) { Overview("Overview"), Source("Source"), Pipeline("Pipeline") }

    /** [stepper]: the lyrics offset stepper under the tools. [immersive] only ever comes from resting. [tab]: Audio's tab. */
    data class Ui(
        val mode: Mode = Mode.Rest, val stepper: Boolean = false,
        val full: Boolean = false, val immersive: Boolean = false, val tab: AudioTab = AudioTab.Overview,
    )

    enum class Back { Immersive, Full, Stepper, Rest, None }

    /** Lyrics and Queue take the controls' place; Audio keeps the resting controls. */
    fun compact(m: Mode) = m == Mode.Lyrics || m == Mode.Queue
    fun canFull(m: Mode) = m == Mode.Lyrics

    /** The room's buttons: Lyrics · Audio · Queue resting (and in Audio); Lyrics · Queue, either side of the mini player, with one open. */
    fun rooms(m: Mode): List<Mode> = if (compact(m)) listOf(Mode.Lyrics, Mode.Queue) else listOf(Mode.Lyrics, Mode.Audio, Mode.Queue)

    /** The one button at the top right (2026-12-17, the user): true leaves full screen (the Canvas's or the lyrics'), false enters it, null: not there. [canvas]: one shows at rest. */
    fun corner(ui: Ui, canvas: Boolean): Boolean? = when {
        ui.immersive -> true
        canFull(ui.mode) -> ui.full
        ui.mode == Mode.Rest && canvas -> false
        else -> null
    }

    /**
     * Whether a tap on the cover would play the song's Canvas, so it may say so: Animated cover is [on], the cover is chosen (not [canvas]),
     * the video is [loaded], and with [wifiOnly] the phone is on Wi-Fi now ([wifi], asked last).
     */
    fun canvasReady(on: Boolean, canvas: Boolean, loaded: Boolean, wifiOnly: Boolean, wifi: () -> Boolean): Boolean = on && !canvas && loaded && (!wifiOnly || wifi())

    /** What a tap on the resting cover does: true: the song's Canvas and back ([has] one); false: it says there is none; null: nothing, Animated cover is not [on]. */
    fun tapArt(on: Boolean, has: Boolean): Boolean? = if (on) has else null

    /** Full screen has no video to show, so it closes: Animated cover is not [on], or the song's lookup is [checked] and no [canvas] shows. */
    fun videoGone(ui: Ui, canvas: Boolean, on: Boolean, checked: Boolean): Boolean = ui.immersive && !canvas && (!on || checked)

    /** A room button (or the swipe up, for Lyrics): opens [m]; the one already open (lit) goes back to resting. */
    fun open(ui: Ui, m: Mode): Ui = if (m == Mode.Rest || ui.mode == m) Ui() else Ui(mode = m)

    fun stepper(ui: Ui): Ui = if (ui.mode == Mode.Lyrics) ui.copy(stepper = !ui.stepper) else ui
    fun full(ui: Ui): Ui = if (canFull(ui.mode)) ui.copy(full = !ui.full, stepper = false) else ui
    /** Whether Lyrics' tools show: always, but with the cover over the lyrics ([cover]) or in full screen only while a touch has them up ([chrome]); the offset stepper keeps them. */
    fun lyricTools(ui: Ui, cover: Boolean, chrome: Boolean): Boolean = if (ui.full) chrome else !cover || chrome || ui.stepper
    /** Whether Now Playing's "Hide status bar" counts: at rest, and in Lyrics with the cover over it ([cover]), which looks the same up there (2026-12-28, the user). */
    fun restingBar(ui: Ui, cover: Boolean): Boolean = ui.mode == Mode.Rest || cover && ui.mode == Mode.Lyrics
    fun tab(ui: Ui, t: AudioTab): Ui = if (ui.mode == Mode.Audio) ui.copy(tab = t) else ui
    fun immersive(ui: Ui, on: Boolean): Ui = if (on) Ui(immersive = true) else ui.copy(immersive = false)

    /** What Back (and a swipe down) undoes first: the immersive view, full-screen lyrics, the stepper, the open room; then the shell closes the room. */
    fun back(ui: Ui): Back = when {
        ui.immersive -> Back.Immersive
        ui.full -> Back.Full
        ui.stepper -> Back.Stepper
        ui.mode != Mode.Rest -> Back.Rest
        else -> Back.None
    }

    fun afterBack(ui: Ui): Ui = when (back(ui)) {
        Back.Immersive -> ui.copy(immersive = false)
        Back.Full -> ui.copy(full = false)
        Back.Stepper -> ui.copy(stepper = false)
        Back.Rest -> Ui()
        Back.None -> ui
    }

    /** A pull down past the top of a list: leaves full-screen lyrics first, else returns to resting. */
    fun pullDown(ui: Ui): Ui = when {
        ui.full -> ui.copy(full = false)
        ui.mode != Mode.Rest -> Ui()
        else -> ui
    }

    /** A room swipe let go: from resting it always lands in Lyrics (Queue and Audio open only from their buttons); else settles back. */
    fun swipeEnd(st: Ui, lands: Boolean): Ui = when {
        !lands -> Ui()
        st.mode == Mode.Rest -> Ui(mode = Mode.Lyrics)
        else -> st
    }

    /** What fills the compact room: [next]'s Lyrics or Queue, else (settling back) the last one; settled at rest it's Lyrics again. */
    fun shown(last: Mode, next: Ui, settled: Boolean): Mode = when {
        compact(next.mode) -> next.mode
        settled -> Mode.Lyrics
        else -> last
    }

    /** dp/s: a release faster than this goes the way it was flung. */
    const val FLING_DP = 400f

    /** A swipe let go at room progress [k] (0 resting … 1 risen), moving [towardRoomPxS] px/s toward the room: true lands in it. */
    fun lands(k: Float, towardRoomPxS: Float, density: Float): Boolean {
        val f = FLING_DP * density
        return towardRoomPxS > f || (towardRoomPxS > -f && k > 0.5f)
    }

    /** The resting room (controls, dock) and the open one (the bar, its tools, the list) swap at the rise [k] (2026-12-17, the user: nothing shrinks, but the move must be seen): the one leaves first, sliding down [DROP], the other rises from [RISE] below; how much of each shows, always enough of one. */
    fun rests(k: Float) = 1f - part(k, 0f, 0.6f)
    fun opens(k: Float) = part(k, 0.2f, 0.85f)
    /** The bar's mini player and the tools, a little after the page. */
    fun opensLate(k: Float) = part(k, 0.35f, 1f)
    const val DROP = 24f // dp; also how far the cover drifts up, and the late ones rise
    const val RISE = 64f

    /** [v] between [from] and [to] as 0…1. */
    fun part(v: Float, from: Float, to: Float) = ((v - from) / (to - from)).coerceIn(0f, 1f)
}

/** Which lyric line is sung, how each line looks, and the timing offset. */
object LyricPick {
    /** Lines light up this much early: the eye is a beat behind the ear. */
    const val LEAD_MS = 300L
    const val STEP_MS = 100L
    const val MAX_OFFSET_MS = 5000L

    /** [Near]: the one line before and the one after what is sung, halfway to the rest (the Lyrics page). */
    enum class Look { Past, Now, Near, Upcoming, Plain }

    fun synced(lines: List<Lyrics.Line>) = lines.firstOrNull()?.ms?.let { it >= 0 } == true

    /** A music break's line, shown as a note ([SungText]). */
    const val NOTE = "♪"
    const val GAP_MS = 4_000L // music for longer than this is a break

    /** No words in it: an empty line, "♪", "…". */
    fun wordless(text: String): Boolean = text.codePoints().noneMatch(Character::isLetterOrDigit)

    /**
     * The one-line slot's lines: those with words, each with when what follows starts, and a [NOTE] wherever only music plays for more than
     * [GAP_MS] (2026-12-17, the user: the last words stayed up): the intro, between two lines, and to the song's end at [durMs] (0: not known, no outro).
     * A shorter break keeps the words before it.
     */
    fun said(lines: List<Lyrics.Line>, durMs: Long = 0): List<Pair<Lyrics.Line, Long>> {
        val out = mutableListOf<Pair<Lyrics.Line, Long>>()
        lines.forEachIndexed { i, l ->
            if (wordless(l.text)) return@forEachIndexed
            if (out.isEmpty() && l.ms > GAP_MS) out += Lyrics.Line(0, NOTE) to l.ms
            val after = lines.getOrNull(i + 1)
            val next = (i + 1..lines.lastIndex).firstOrNull { !wordless(lines[it].text) }?.let { lines[it].ms }
            val end = sungEnd(l, after)
            val next0 = after?.ms ?: (l.ms + 4_000)
            if ((next ?: durMs) - end <= GAP_MS) { out += l to next0; return@forEachIndexed }
            // an empty line starts the break itself; else once the words are over ([LEAD_MS] early, as every line)
            val note = if (after != null && end == after.ms) end else end + LEAD_MS
            out += l to minOf(next0, note)
            out += Lyrics.Line(note, NOTE) to (next ?: durMs)
        }
        return out
    }

    /** When [l]'s words are over: as timed, at the empty line [after] it, or a guess from its length, slow enough for a drawn-out line. */
    private fun sungEnd(l: Lyrics.Line, after: Lyrics.Line?): Long {
        l.words?.lastOrNull()?.let { if (it.endMs > it.ms) return it.endMs }
        if (after != null && wordless(after.text)) return if (l.endMs > l.ms) minOf(l.endMs, after.ms) else after.ms
        if (l.endMs > l.ms && l.endMs != after?.ms) return l.endMs // ending as the next one starts says nothing
        return l.ms + maxOf(4_000L, 1_500L + l.text.sumOf { (if (it.code < 0x2E80) 180 else 400).toInt() }) // a Chinese, Japanese or Korean letter is a syllable
    }

    /** A neighbour's alpha in the one-line slot, [d] lines from its place: gone before it's a line away. */
    fun inlineAlpha(d: Float): Float = (1f - 1.4f * d).coerceIn(0f, 1f)

    /** The one line dragged [dy] px from [at] (in lines), lines [row] px apart: it moves exactly with the finger. */
    fun dragged(at: Float, dy: Float, row: Float, size: Int): Float = (at - dy / row).coerceIn(0f, (size - 1).coerceAtLeast(0).toFloat())

    /** How long a line browsed to in the one-line slot still waits there at [now]: until [until], whatever is sung meanwhile (2026-12-17, the user: it slid back before the tap), or till it is the sung line itself. */
    fun browseWait(until: Long, now: Long, browsed: Int, sung: Int): Long = if (browsed == sung) 0L else (until - now).coerceAtLeast(0L)

    /** The line a tap on the one-line slot plays from: the one [browsed] to; null (the tap does nothing) when there's none or it's the [sung] one. */
    fun tapped(browsed: Int?, sung: Int): Int? = browsed?.takeIf { it != sung }

    /** Where the one line settles, let go at [at] (in lines) moving [v] lines/s: the nearest, a flick at least one past [from], the line the finger landed on. */
    fun settle(at: Float, v: Float, from: Int, size: Int): Int {
        val near = (at + if (kotlin.math.abs(v) > FLICK) v * 0.05f else 0f).roundToInt()
        return (if (v > FLICK) maxOf(near, from + 1) else if (v < -FLICK) minOf(near, from - 1) else near).coerceIn(0, size - 1)
    }
    private const val FLICK = 10f // lines a second: about 230 dp/s

    /** The sung line at [posMs] with the song's [offsetMs] (+ = earlier); −1 before the first line and for plain lyrics. */
    fun current(lines: List<Lyrics.Line>, posMs: Long, offsetMs: Long): Int =
        if (!synced(lines)) -1 else lines.indexOfLast { it.ms <= posMs + LEAD_MS + offsetMs }

    fun look(i: Int, current: Int, synced: Boolean): Look = when {
        !synced -> Look.Plain
        i < current -> Look.Past
        i == current -> Look.Now
        else -> Look.Upcoming
    }

    /**
     * How far line [i] stands from what is sung ([current], and [group] with it), − before: 0 sung, 1 the nearest line with words on either side
     * (2026-12-28, the user: a step of its own), from 2 on the rest, by their distance.
     */
    fun step(lines: List<Lyrics.Line>, i: Int, current: Int, group: Set<Int>): Int {
        if (i == current || i in group) return 0
        fun real(k: Int) = k !in group && !wordless(lines[k].text)
        val far = maxOf(2, kotlin.math.abs(i - current))
        return if (i > current) (if (i == (current + 1..lines.lastIndex).firstOrNull(::real)) 1 else far)
        else if (i == (current - 1 downTo 0).firstOrNull(::real)) -1 else -far
    }

    /**
     * Other lines › Blurred: the lines sung at [now] with [current] (a duet, a voice behind, a translation timed the same), itself included:
     * they all stay sharp. Two lines only touching at their ends are not together.
     */
    fun together(lines: List<Lyrics.Line>, current: Int, now: Long): Set<Int> {
        val cur = lines.getOrNull(current) ?: return emptySet()
        return (maxOf(0, current - TOGETHER) until current).filterTo(mutableSetOf(current)) { i ->
            val l = lines[i]
            l.ms == cur.ms || (l.words?.lastOrNull()?.endMs ?: l.endMs).let { it > now && it > cur.ms + OVERLAP_MS }
        }
    }
    private const val TOGETHER = 4 // as far back as it looks
    private const val OVERLAP_MS = 500L

    /**
     * Blurred: a line's blur (dp), [d] lines after the sung one (− = before), [on] 0 (all sharp, a hand on them) … 1. It rests on one of four
     * radii and passes between them in half dp steps (never a new one every frame). [afterBreak]: music plays before it, so it can be read a little while it's next.
     * [near]: the radius one line away instead, on either side ([NEAR_BLUR]).
     */
    fun blur(d: Float, afterBreak: Boolean, on: Float = 1f, near: Float? = null): Float {
        val r = com.wetune.ui.player.steps(kotlin.math.abs(d), 0f, near ?: if (afterBreak && d > 0f) 1.5f else 4f, 5f, 6f)
        return (r * on * 2f).roundToInt() / 2f
    }

    /** [step] 1's blur (dp): half the next one's. */
    const val NEAR_BLUR = 2.5f

    /** Blurred where the phone can't (before Android 12): the line's alpha instead of [blur]. */
    fun blurFade(blur: Float): Float = (1f - 0.1f * blur).coerceIn(0f, 1f)

    /** Tapping a line plays from it, with the song's offset taken back out. */
    fun seekMs(line: Lyrics.Line, offsetMs: Long): Long = (line.ms - offsetMs).coerceAtLeast(0)

    /** The offset stepper: [steps] tenths of a second, held within ±5 s. */
    fun stepOffset(offsetMs: Long, steps: Int): Long = (offsetMs + steps * STEP_MS).coerceIn(-MAX_OFFSET_MS, MAX_OFFSET_MS)

    fun offsetLabel(ms: Long): String = if (ms == 0L) "0.0 s" else String.format(Locale.US, "%+.1f s", ms / 1000f)

    /** Lines scrolled by hand stay put this long after the hand lets go. */
    const val HAND_MS = 4000L

    /**
     * How long the list waits before gliding back to the sung line [sung]: until [handUntil] (4 s after the hand let go),
     * or not at all once the next line has started since then ([sungAtHand] was sung when the hand last scrolled).
     */
    fun followWait(handUntil: Long, now: Long, sungAtHand: Int, sung: Int): Long =
        if (sung != sungAtHand) 0L else (handUntil - now).coerceAtLeast(0L)
}

/** The English under the lyrics coming, going or replacing its bars: which line stays put. Pure, so it's tested. */
object LyricHold {
    /** The line to hold and where it is, of the [seen] ones (index to offset, px): the sung one, or with it off the screen the first one whole. */
    fun at(seen: List<Pair<Int, Int>>, current: Int): Pair<Int, Int>? = seen.firstOrNull { it.first == current } ?: seen.firstOrNull { it.second >= 0 } ?: seen.firstOrNull()

    /** How long, of the width, the bar under [text] is while its English is awaited. */
    fun bar(text: String): Float = (text.length / 50f).coerceIn(0.28f, 0.62f)
}

/**
 * The resting room's lyric line row (2026-12-17, the user: the cover jumped on every song). With the setting on it's there for every song, whatever
 * the lookup finds, so the cover above it never changes its size or place; [show]: what it holds. Pure, so it's tested.
 */
object LyricSlot {
    const val FINDING_MS = 300L // a lookup this long says so; cached lyrics never flash it

    enum class Show { Nothing, Finding, Words, Note }
    /** What the row shows of [lines] (null while they're looked up; [slow]: for [FINDING_MS] by now): with none, untimed or wordless ones the note, as while only music plays, never an empty gap. */
    fun show(lines: List<Lyrics.Line>?, slow: Boolean): Show = when {
        lines == null -> if (slow) Show.Finding else Show.Nothing
        LyricPick.synced(lines) && lines.any { !LyricPick.wordless(it.text) } -> Show.Words
        else -> Show.Note
    }

    /** Whether full screen, where nothing hangs on it, has the line. [on]: the setting; [lines]: the song's lyrics, null while they're looked up. */
    fun want(on: Boolean, lines: List<Lyrics.Line>?): Boolean = on && (lines == null || show(lines, false) == Show.Words)

    /** Whether a tap [y] down lands in the row ([top], [h] tall; [shown]: it's there): never the cover's, whatever the row shows (2026-12-17, the user: it switched to the Canvas). */
    fun takes(y: Float, top: Float, h: Float, shown: Boolean): Boolean = shown && y >= top && y < top + h

    /** How far along a line too long for the slot is at [now] (0 its start … 1 its end), sung from [from] to [to] ms: it waits at both ends. [reduced]: one step halfway. */
    fun slide(now: Long, from: Long, to: Long, reduced: Boolean): Float {
        val t = (now - from).toFloat() / (to - from).coerceAtLeast(1)
        return if (reduced) (if (t < 0.5f) 0f else 1f) else ((t - SLIDE_WAIT) / (1f - 2 * SLIDE_WAIT)).coerceIn(0f, 1f)
    }
    private const val SLIDE_WAIT = 0.2f
}

/** The queue room's reorder: the list moves on screen under the finger; the player gets one move on release. */
object QueueOrder {
    /** Where a row picked up at [from] lands after being dragged [dragPx] in rows [rowPx] tall, in a list of [size]. */
    fun target(from: Int, dragPx: Float, rowPx: Float, size: Int): Int =
        if (size <= 0 || rowPx <= 0f) from else (from + (dragPx / rowPx).roundToInt()).coerceIn(0, size - 1)

    /** How far (px) a lifted row now [y] down shows from there, so it stays whole in the list's [height]: a finger over the tools or the open bar doesn't take it under them. */
    fun held(y: Float, rowPx: Float, height: Float): Float = y.coerceIn(0f, (height - rowPx).coerceAtLeast(0f)) - y

    /** The list's scroll (px a second, + = down) while a row held at [y] pushes past either end of it, faster the further; none where there's no row [more] that way. */
    fun edge(y: Float, rowPx: Float, height: Float, moreUp: Boolean, moreDown: Boolean): Float = when {
        y < 0f && moreUp -> (y / rowPx).coerceAtLeast(-1f)
        y > height - rowPx && moreDown -> ((y - height + rowPx) / rowPx).coerceAtMost(1f)
        else -> 0f
    } * rowPx * EDGE_ROWS
    private const val EDGE_ROWS = 10f // a second, at most

    fun <T> move(list: List<T>, from: Int, to: Int): List<T> =
        if (from == to || from !in list.indices || to !in list.indices) list else list.toMutableList().apply { add(to, removeAt(from)) }

    /**
     * Swipe right (Play next) inside the queue moves the row (it's already queued) to just after the playing song at
     * [cur]: from above it the index is [cur] (the playing song shifts up one). Null when it's the playing or next song.
     */
    fun playNextTo(idx: Int, cur: Int): Int? = when {
        idx == cur || idx == cur + 1 -> null
        idx < cur -> cur
        else -> cur + 1
    }

    /** The playing song's row: the queue's [index], or where that stands in the shuffle order [plays]. By index: a song can be queued twice. */
    fun place(index: Int, plays: List<Int>?, size: Int): Int = (plays?.indexOf(index) ?: index).coerceIn(0, (size - 1).coerceAtLeast(0))

    /** The list item the queue opens at, for the playing song's row [place]: that row (the header is item 0); the first song keeps the header over it. */
    fun restItem(place: Int): Int = if (place == 0) 0 else place + 1

    /** The room under the last of [size] rows [rowPx] tall, so row [top] can sit at the top of a list [height] tall. None for the first: it's there anyway. */
    fun tail(height: Int, rowPx: Int, top: Int, size: Int): Int = if (top == 0) 0 else (height - (size - top) * rowPx).coerceAtLeast(0)

    /** How far (dp) the fade under the tools reaches with the list [off] from where it rests: the [gap] over its first row there, and as far again as it has gone, to [RoomGeo.TOOLS_FADE]; [held] (0 … 1): a row is in the hand, only the gap. */
    fun fade(off: Float, gap: Float, held: Float): Float = gap + off.coerceIn(0f, (RoomGeo.TOOLS_FADE - gap).coerceAtLeast(0f)) * (1f - held)

    /** Row keys that survive moves (a dragged row keeps its gesture); a song queued twice gets a counter. */
    fun keys(ids: List<String>): List<String> {
        val seen = HashMap<String, Int>()
        return ids.map { id -> val n = seen.merge(id, 1, Int::plus)!!; "$id#$n" }
    }
}


/**
 * Where the room's pieces sit, in dp, in a room [w] × [h] with the system bars' [top], [bottom], [left], [right]
 * insets. [panelFull] / [panelSlim]: the controls' height resting / risen; [extras]: the current lyric line and Up next
 * above the title (0 with both toggles off).
 * Portrait: the art fills the room from its very top, side to side, down to the text (the lyric line, or the title; [FOOT_GAP] over it, Edge to edge [GUTTER]),
 * centre-cropped; Lyrics or Queue open, it fades where it is. Landscape: the art fills the room's height on the left and fades to the right; the bar,
 * content and controls share the right column.
 */
class RoomGeo(
    val w: Float, val h: Float, val top: Float, val bottom: Float, val left: Float, val right: Float,
    val panelFull: Float, val panelSlim: Float, extras: Float, val square: Boolean = false, edge: Boolean = false,
    font: Float = 1f,
) {
    val wide = w > h
    /** Look › Cover style › Edge to edge (portrait only; sideways it falls back to Full width): the cover ends on the screen's
     *  corner, no fade. */
    val edge = edge && !wide
    /** Full width (portrait): its foot melts into the background ([CoverTail]) right over the lyric line, [FOOT_GAP] off it (2026-12-29, the user: it ended well above). */
    val foot = !wide && !square && !edge
    /** Where the text starts: the lyric line, or the controls. */
    val textTop: Float
    val bottomEdge = h - com.wetune.ui2.BarGeometry.rowBottom(bottom) // the bottom row's foot, as the shell places it
    val restTop = bottomEdge - panelFull
    /** The open bar in two rows, where one has no room for the title ([NpControls.OpenBar]). */
    val twoRow: Boolean
    val slimTop: Float
    val barTop = top + BAR_GAP
    val barBottom = barTop + BAR
    val colLeft: Float
    val colRight: Float
    /** The art's region resting: the picture fills it and fades out at its foot (portrait) or its right edge. */
    val art: Rect
    /** The square the picture is drawn in (cropped to [art]). */
    val image: Rect
    /**
     * The sharp cover: [art] (Full width), or with [square] (Look › Cover style › Square) a framed square [FRAME] in from
     * the art region's sides, centred between the status bar and the title; the blurred band still fills [art] behind it.
     */
    val cover: Rect
    /** Whether the extras fit at all (a short landscape screen leaves them out). */
    val extrasShown: Boolean
    val extrasTop: Float

    init {
        val artW = minOf(h, w * WIDE_SHARE)
        colLeft = if (wide) maxOf(artW - OVERLAP, left + GUTTER) else left + GUTTER
        colRight = w - right - GUTTER
        twoRow = NpControls.openBar(colRight - colLeft, font).twoRow
        slimTop = bottomEdge - panelSlim - (if (twoRow) com.wetune.ui2.BarGeometry.HEIGHT - DOCK else 0f)
        if (!wide) {
            extrasShown = extras > 0f
            extrasTop = restTop - GUTTER - extras
            textTop = if (extrasShown) extrasTop else restTop
            val lo = minOf(w, h * MIN_SHARE) // Square: the band it is centred in
            val artH = (textTop + OVERLAP).coerceIn(lo, maxOf(lo, w * MAX_TALL))
            art = Rect(0f, 0f, w, if (square) artH else (textTop - if (edge) GUTTER else FOOT_GAP).coerceAtLeast(1f))
        } else {
            art = Rect(0f, 0f, artW, h)
            extrasShown = extras > 0f && restTop - GUTTER - (top + GUTTER) >= extras
            extrasTop = restTop - GUTTER - extras
            textTop = restTop
        }
        cover = if (!square) art else {
            // portrait: between the status bar's place and the art's faded tail; sideways: the left half
            val area = Rect(art.left, if (wide) art.top else top, art.right - if (wide) OVERLAP else 0f, if (wide) art.bottom else minOf(art.bottom - OVERLAP, textTop)) // a framed cover has no fade: on a short screen it shrinks, never runs under the text
            val s = (minOf(area.width, area.height) - 2 * FRAME).coerceAtLeast(1f)
            Rect(area.center.x - s / 2, area.center.y - s / 2, area.center.x + s / 2, area.center.y + s / 2)
        }
        image = if (square) cover else square(art)
    }

    /** Where Capsule's and Split's pill starts and ends under the cover, in the picture's widths, as [com.wetune.ui2.kit.CoverTail] counts. */
    fun pillRows(): List<Float> = (bottomEdge - DOCK - GUTTER).let { listOf(it - PILL, it) }.map { (it - cover.bottom) / image.width }

    /** How much of the square picture shows, from its top: all of it, unless the art is wider than tall. */
    val share = (cover.bottom - image.top) / image.height

    /** The sung line rests a third of the way down the space between the bar and the slim controls. */
    val anchor = barBottom + (slimTop - barBottom) / 3f
    /** Whether Look › Cover in lyrics fits: upright, the whole square, with room for a few lines under it. */
    val coverRoom = !wide && art.height >= w && slimTop - w >= COVER_LINES
    /** Where the sung line rests under that cover: the first one, right under it. */
    val coverAnchor = w + COVER_GAP
    /** Where a line of twice [half] starts under that cover: its middle halfway between the cover and the open bar (2026-12-28, the user), but never over the cover; null: [coverAnchor]. */
    fun coverRest(half: Float?): Float = if (half == null) coverAnchor else maxOf((w + slimTop) / 2 - half, coverAnchor)

    companion object {
        const val GUTTER = 16f
        const val FOOT_GAP = 4f
        private const val PILL = 72f // the pill at its tallest, about
        const val BAR = 64f
        const val BAR_GAP = 8f
        const val COVER_GAP = 8f
        const val COVER_FADE = 20f // the lines go out over this much right under the cover
        const val TOOLS_FADE = 32f // and over this much under the tools, without it
        const val COVER_LINES = 160f
        const val DOCK = com.wetune.ui2.BarGeometry.CIRCLE // the room dock and the open bar: the navbar's height
        const val OVERLAP = 48f // the art's faded tail runs this far under the title (or the right column)
        const val MAX_TALL = 1.5f // Square's band is at most 1.5× as tall as wide
        const val MIN_SHARE = 0.5f // and at least half the room's height
        const val WIDE_SHARE = 0.5f
        const val FRAME = 24f // the Square cover's inset from the art region's sides

        /** How big (px) the room will ask for its cover: as it last did ([known], 0: never), unless that was the smaller Square's and it isn't now; then the screen's long side, which serves any of them. */
        fun coverPx(known: Int, square: Boolean, w: Int, h: Int): Int = if (known > 0 && (square || known >= minOf(w, h))) known else maxOf(w, h)

        /** The square a cropped square picture fills [r] with: as big as its longer side, centred on it. */
        fun square(r: Rect): Rect {
            val s = maxOf(r.width, r.height)
            return Rect(r.center.x - s / 2, r.center.y - s / 2, r.center.x + s / 2, r.center.y + s / 2)
        }
    }
}

/** How the art bleeds into the page (ref 27): the picture fades into it along an eased ramp, so no band shows. */
object Bleed {
    /** The share of the art (from its right edge, sideways) that fades. */
    const val FADE = 0.45f

    /** The fade's alpha (0 the picture … 1 the field) at [t] along it: smoothstep, so it starts and ends without an edge. */
    fun ramp(t: Float): Float { val x = t.coerceIn(0f, 1f); return x * x * (3f - 2f * x) }

    /** Eight stops of [ramp] for a gradient brush. */
    val STOPS: List<Pair<Float, Float>> = (0..7).map { val t = it / 7f; t to ramp(t) }
}


/** The seek bar's extras and the title's quality pill. Pure, so it's tested. */
object NpBits {
    /** HI-RES / LOSSLESS / HQ (256 kbps and up) / SQ from the playing stream's label (ported from 1.4.0's qualityBadge). */
    fun qualityBadge(label: String): String {
        val l = label.lowercase()
        val bits = Regex("""(\d+)-bit""").find(l)?.groupValues?.get(1)?.toIntOrNull()
        if ("flac" in l || bits != null) return if ((bits ?: 16) > 16 || (Regex("""([\d.]+) khz""").find(l)?.groupValues?.get(1)?.toFloatOrNull() ?: 0f) > 48f) "HI-RES" else "LOSSLESS"
        val kbps = Regex("""(\d+) kbps""").find(l)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        return if (kbps >= 256) "HQ" else "SQ"
    }

    /** The best part [fromMs]..[toMs] as fractions of a [durationMs] song, held in 0..1; null with no length or an empty stretch. */
    fun bestSpan(fromMs: Long, toMs: Long, durationMs: Long): Pair<Float, Float>? {
        if (durationMs <= 0) return null
        val a = (fromMs.toFloat() / durationMs).coerceIn(0f, 1f)
        val b = (toMs.toFloat() / durationMs).coerceIn(0f, 1f)
        return if (b > a) a to b else null
    }
}

/** The queue's swipe on letting go at [dx] px (+ = right): Play next, Remove (only when [canRemove]), or nothing. */
fun NpBits.queueSwipe(dx: Float, reach: Float, canRemove: Boolean): com.wetune.ui2.kit.Swipe.Act = when {
    dx >= reach -> com.wetune.ui2.kit.Swipe.Act.PlayNext
    dx <= -reach && canRemove -> com.wetune.ui2.kit.Swipe.Act.Remove
    else -> com.wetune.ui2.kit.Swipe.Act.None
}

/**
 * The top of Now Playing (dp, 2026-12-12, the user): the boundary, then the grabber, then [GAP], then "Playing from".
 * The boundary is the status bar's bottom when it shows ([statusBar], 0 when hidden), else the screen's top + [EDGE].
 * The cutout counts only when it reaches lower than the status bar would ([bar]: its height even when hidden); it used
 * to be added whenever there was one, so with the bar hidden everything hung a whole bar lower. Pure, so it's tested.
 */
object PillGap {
    const val GAP = 8f // between the grabber and the pill
    const val EDGE = 16f // off the screen's top with the status bar hidden: closer sat in the screen's corner curve
    const val GRABBER = 24f // the grabber's touch row (its 4 dp bar centred in it)
    /** Where the grabber starts. [statusBar]: the visible status bar's height (0 hidden); [bar]: its height even when hidden; [cutout]: the cutout's. */
    fun boundary(statusBar: Float, bar: Float, cutout: Float): Float {
        val low = if (cutout > bar) cutout else 0f
        return if (statusBar > 0f) maxOf(statusBar, low) else maxOf(EDGE, low)
    }
    /** Where "Playing from" starts: under the grabber, [GAP] apart. */
    fun pill(statusBar: Float, bar: Float, cutout: Float): Float = boundary(statusBar, bar, cutout) + GRABBER + GAP
    /**
     * The room's one top row: "Playing from", the full-screen button and the open rooms' tools. [hides]: the setting that hides the
     * status bar at rest. Never whether it shows just now, so the row never moves (2026-12-17, the user); and never inside the bar.
     */
    fun row(hides: Boolean, bar: Float, cutout: Float): Float = if (hides) maxOf(pill(0f, bar, cutout), bar) else pill(bar, bar, cutout)
}

/**
 * What the Look settings mean in this room (2026-12-11, the user: they must reach the new Now Playing). Pure, so tested.
 * Title colour and Sung line: White = the ink, any other choice = a tint made from the cover's hues ([sung]).
 */
object NpLook {
    /** Song title colour, Lyrics colour and Seek bar colour: one list, in the settings' order ([sung]). The keys are older than the names. */
    val INKS = listOf("seek" to "Main colour", "cover" to "Cover blend", "dominant" to "Light main colour", "best" to "Accent colour", "accent" to "Light accent colour", "white" to "White")

    /** The hue of a cover's accent: its liveliest other colour's, or its own one's neighbour; null: a grey cover, or not known yet. */
    fun accentHue(hues: com.wetune.ui.CoverTone.Hues?): Float? {
        val main = mainHue(hues) ?: return null
        return hues?.accent?.let { Accent2.hue(it.toArgb()) } ?: Accent2.neighbour(main)
    }

    /** The hue of a cover's main colour, its album page's; null as [accentHue]. */
    fun mainHue(hues: com.wetune.ui.CoverTone.Hues?): Float? = hues?.own.orEmpty().map { it.toArgb() }.firstOrNull { !Accent2.greyish(it) }?.let(Accent2::hue)

    /** The two full colours: in the lyrics they colour every line, not only the sung one ([lyricInk]). */
    fun everyLine(key: String): Boolean = key == "seek" || key == "best"

    /**
     * Song title, Lyrics and Seek bar colour: the colours choice [key] wears for a cover of these [hues] ([com.wetune.ui.CoverTone.hues]), each a hue
     * of the cover's in a fixed lightness and chroma ([Accent2.of]). Blend = the first and those near it on the wheel (opposites meet in
     * grey), Main = the first, Accent = the liveliest other hue (a one-hue cover: its neighbour), each also a lighter tint. White, a grey cover or not known yet = null (the plain ink).
     */
    fun sung(key: String, hues: com.wetune.ui.CoverTone.Hues?): List<Color>? {
        val own = hues?.own.orEmpty().map { it.toArgb() }.filterNot(Accent2::greyish)
        if (own.isEmpty()) return null
        val first = Accent2.hue(own[0])
        val accent = accentHue(hues) ?: Accent2.neighbour(first)
        return when (com.wetune.sungMigration(key)) {
            "white" -> null
            "dominant" -> listOf(Accent2.of(first, Accent2.Role.Ink))
            "accent" -> listOf(Accent2.of(accent, Accent2.Role.Ink))
            "seek" -> listOf(Accent2.of(first, Accent2.Role.Fill))
            "best" -> listOf(Accent2.of(accent, Accent2.Role.Best))
            else -> own.filter { Accent2.apart(it, own[0]) <= 90f }.map { Accent2.of(Accent2.hue(it), Accent2.Role.Ink) }.let { if (it.size > 1) it else it + Accent2.of(first, Accent2.Role.Pale) } // one colour: into its calmer self
        }
    }

    /** Cover [ink] on [ground], as it is or, where it wouldn't read (a yellow page), whitened (toward [to]) just till it and the softer line under it read. */
    fun reads(ink: Color, ground: Color, to: Color = Color.White): Color = (0..10).map { to.copy(alpha = it / 10f).compositeOver(ink) }
        .firstOrNull { com.wetune.ui.contrast(Accent2.softer(it).compositeOver(ground), ground) >= NpStyleLook.READS } ?: to

    /** The room's and a cover page's colours on [ground]: where the second ink wouldn't read, the greys go up till it does. */
    fun inks(c: com.wetune.ui2.Colors2, ground: Color): com.wetune.ui2.Colors2 =
        listOf(c.text2, c.glassInk2, c.text).let { l -> l.firstOrNull { com.wetune.ui.contrast(it.compositeOver(ground), ground) >= NpStyleLook.READS } ?: c.text }
            .let { if (com.wetune.ui.contrast(c.text, ground) < NpStyleLook.READS) c.onField(ground) else if (it == c.text2) c else c.copy(text2 = it, text3 = c.text2) }
            .let { if (com.wetune.ui.contrast(c.liked, ground) >= 3f) it else it.copy(liked = c.text) } // a red heart on a red page
            .let { if (com.wetune.ui.contrast(it.text3.compositeOver(ground), ground) >= 3f) it else it.copy(text3 = it.text2) } // a caption
            .let { if (com.wetune.ui.contrast(it.glassInk2.compositeOver(ground), ground) >= NpStyleLook.READS) it else it.copy(glassInk2 = it.text) } // the tools and tabs at the top, on the same ground

    /** [sung] as a brush: a gradient for several stops, a plain fill for one; null = White. */
    fun sungBrush(stops: List<Color>?): androidx.compose.ui.graphics.Brush? =
        stops?.let { if (it.size >= 2) androidx.compose.ui.graphics.Brush.horizontalGradient(it) else androidx.compose.ui.graphics.SolidColor(it.single()) }

    /**
     * Look › Background: Cover colour (the album page's one colour, from top to foot, [com.wetune.ui2.kit.Haze.field]), Gradient (that colour sinking into a deep shade of it, [com.wetune.ui2.kit.Deepening]), Melt (the default: Midnight's soft light under the cover, all the way down, [com.wetune.ui2.kit.MeltMath]), Colour flow (the mesh drifting), Midnight
     * (pure black #000000, in the light theme too; neutral frost, no cover tint). [own]: the cover's own colours down to the foot, not the page's one: the
     * inks are judged on the lightest those get.
     */
    enum class Background(val own: Boolean) { Colour(false), Gradient(false), Melt(true), Flow(true), Black(false);
        /** It is darker in places than what the inks are judged on ([NpStyleLook.pillGround]). */
        val sinks get() = this == Gradient || this == Melt
    }
    fun background(key: String): Background = when (com.wetune.backgroundMigration(key)) { "shade" -> Background.Gradient; "melt" -> Background.Melt; "flow" -> Background.Flow; "black" -> Background.Black; else -> Background.Colour }
    /** Full width: the cover melts into the background ([CoverTail]), over Midnight into the black. */
    fun footed(cover: String): Boolean = cover != "square" && cover != "edge"

    /** Settings › Look › Seek bar: Line (2 dp + a thumb), Thick (6 dp, the thumb only while dragging), Wave (the played part one moving wave), Layered waves (two: a crisp front wave over a soft back one). */
    enum class SeekShape(val lineDp: Float, val waves: Int, val thumb: Boolean) { Line(2f, 0, true), Thick(6f, 0, false), Wave(3f, 1, false), Waves(2.75f, 2, false) }
    fun seekShape(key: String): SeekShape = when (com.wetune.seekStyleMigration(key)) {
        "thin" -> SeekShape.Line; "wave" -> SeekShape.Wave; "waves" -> SeekShape.Waves; else -> SeekShape.Thick
    }

    /**
     * Lyrics › Animation: Focus (lines scale and blur by their distance from the sung one, the words fill with a hard edge),
     * Wipe (lines stand still, a soft edge sweeps the colour across), Word bloom (each word lifts and brightens as it's sung).
     */
    enum class LyricMotion(val key: String, val scales: Boolean) { Focus("focus", true), Wipe("wipe", false), Bloom("bloom", false) }
    fun motion(key: String): LyricMotion = when (com.wetune.lyricAnimMigration(key)) { "wipe" -> LyricMotion.Wipe; "bloom" -> LyricMotion.Bloom; else -> LyricMotion.Focus }

    /** Light up word by word: a synced line's word timings when it's on, else null (the line lights as one). */
    fun words(line: Lyrics.Line, on: Boolean, synced: Boolean): List<Lyrics.Word>? = line.words?.takeIf { on && synced && it.isNotEmpty() }
    fun centred(align: String): Boolean = com.wetune.alignMigration(align) == "center"
    /** Lyrics › Size (Small 24 · Medium 30 · Large 36 sp) and its line height. */
    fun lyricSp(size: Int): Float = size.coerceIn(24, 36).toFloat()
    /** The one line over the full-screen Canvas, for a resting line of [line] sp: a quarter of the way to the Lyrics page's (2026-12-27, the user: halfway was too big). */
    fun fullLineSp(size: Int, line: Float): Float = line + (lyricSp(size) - line) / 4f
    fun lyricLineSp(size: Int): Float = lyricSp(size) * LINE
    private const val LINE = 1.24f
}

/**
 * Look › Now Playing › Controls (2026-12-12): Centred (C3/B3, the default), Capsule (ref 52: Prev | a big seek capsule
 * with the white Play inside it | Next, then Lyrics | Audio | Queue) and Split (ref 53: Play | seek capsule | Like,
 * then Prev | Lyrics | Audio | Queue | Next). Wide (2026-12-27): Centred down to its seek bar, then Previous | a wide Play | Next over
 * Lyrics | Audio | Queue, three equal named pills. Capsule and Split are all full pills (2026-12-14, the user: corner = half the
 * height, circles for square buttons, whatever the screen corner) at full size: 56+ targets, Play 72+, the seek capsule
 * 72+ tall, 12 between buttons ([pill]). Centred keeps the screen-corner rule ([com.wetune.ui2.BarGeometry.corner]).
 * The bottom row is the room dock ([rest]), or with Lyrics or Queue open the bar ([openBar]).
 */
object NpControls {
    enum class Style(val key: String, val label: String) { Centred("centred", "Centred"), Capsule("capsule", "Capsule"), Split("split", "Split"), Wide("wide", "Wide") }
    fun style(key: String): Style = Style.entries.firstOrNull { it.key == key } ?: Style.Centred

    // slimmer (2026-12-17, the user: the seek capsule read too thick)
    const val ROW = 72f // Capsule's seek capsule: the 56 white Play inside it, 8 round it
    const val SPLIT_ROW = 64f // Split's transport row: its seek capsule and the Play · Like circles
    const val SIDE = 56f // Capsule's Previous / Next circles, Split's dock circles
    const val SMALL = 44f // Like · More by the title in Centred and Capsule (2026-12-17, the user: they felt too big), the icon 20 …
    const val BETWEEN = 8f // … and between Capsule's two: their [TOUCH] targets, centred on them, never meet
    // every other Capsule / Split button (Split's Like and bare More, Previous, Next, the resting dock's Lyrics · Audio · Queue): one 56 pill, one 24 icon
    const val ICON = 24f
    const val PLAY_INSET = 8f // the white Play inside the capsule
    const val GAP = 12f // between buttons in a row
    const val MIN_TARGET = 56f

    /** Capsule / Split: a full pill [h] tall (a circle when square), independent of the screen corner. */
    fun pill(h: Float): Float = h / 2

    /** Wide's Previous and Next in a row [w] wide, either side of its Play ([ROW] tall, as they are). */
    fun wideSide(w: Float): Float = maxOf(MIN_TARGET, w * 0.22f)

    // ---- narrow rows (under 480 dp less the gutters, [BarGeometry.WIDE]; 2026-12-17, the user: the title, the total time and the
    // Split labels were cut off). One order everywhere: gaps, then sizes (never under 48), then text, then another place.
    // Text widths are Geist's, measured, with [SLACK] over them.
    const val TITLE_SHARE = 0.6f // of the title's row
    private const val TIGHT = 8f
    const val TOUCH = 48f
    private const val SLACK = 1.04f
    private const val DIGIT = 0.627f; private const val COLON = 0.303f; private const val SLASH = 0.967f // em, tnum 600
    private const val LABEL = 41f // "Queue" at 13 sp, the wider of the two dock labels
    private const val USUAL = "00:00 / 00:00" // sizes hold for any song under an hour; only a longer one changes its time text

    /** The title row: Like · More [cell] wide each, [gap] from the title, as two circles or [joined] in Centred's capsule (Split: More alone); [badgeBelow]: the quality badge by the artist. */
    data class TitleFit(val cell: Float, val gap: Float, val joined: Boolean, val badgeBelow: Boolean)
    fun titleRoom(style: Style, w: Float, f: TitleFit): Float = when {
        style == Style.Split -> w - 2 * (f.cell + f.gap) // centred: More's room kept on both sides
        f.joined -> w - 2 * f.cell - f.gap
        else -> w - 2 * f.cell - BETWEEN - f.gap
    }
    fun titleFit(style: Style, w: Float): TitleFit {
        if (style == Style.Wide) return titleFit(Style.Centred, w) // its own title row
        val cell = when (style) { Style.Centred -> TOUCH; Style.Capsule -> SMALL; else -> SIDE }
        val full = TitleFit(cell, if (style == Style.Centred) 16f else GAP, joined = style == Style.Centred, badgeBelow = w < com.wetune.ui2.BarGeometry.WIDE)
        return if (!full.badgeBelow || titleRoom(style, w, full) >= TITLE_SHARE * w) full
        else full.copy(cell = minOf(cell, TOUCH), gap = if (style == Style.Split) TIGHT else GAP)
    }

    /** How wide [time] is at [sp], dp. */
    fun timeW(time: String, sp: Float, font: Float): Float =
        sp * font * SLACK * (time.count { it.isDigit() } * DIGIT + time.count { it == ':' } * COLON + (if ('/' in time) SLASH else 0f))

    /** The transport row: the circles at its ends [side], [gap] between, Capsule's white [play], the time's [pad]s, its [sp], on two lines when [stacked]. */
    data class SeekFit(val side: Float, val gap: Float, val play: Float, val padStart: Float, val padEnd: Float, val row: Float, val sp: Float = 0f, val stacked: Boolean = false)
    fun timeRoom(style: Style, w: Float, f: SeekFit): Float =
        w - 2 * f.side - 2 * f.gap - f.padStart - f.padEnd - (if (style == Style.Split) 0f else f.play + 2 * PLAY_INSET)

    /**
     * [text]: what the pill holds, dp tall ([NpStyleLook.seekText]); [time]: the total over itself ("2:41 / 2:41"), so nothing moves as
     * it plays. [bar]: the seek bar lies under the time, and Up next beside it takes only what the time leaves; else (Thick) Up next is under the time.
     */
    fun seekFit(style: Style, w: Float, font: Float, text: Float, time: String, bar: Boolean = true): SeekFit {
        val split = style == Style.Split
        fun step(gap: Float, size: Float, start: Float, end: Float): SeekFit { // [size]: Split's circles, else Capsule's circles and Play
            val row = maxOf(if (split) size else size + 2 * PLAY_INSET, text + 2 * PLAY_INSET)
            return SeekFit(if (split) row else size, gap, size, start, end, row)
        }
        val big = if (split && !bar) SPLIT_TIME else TIME
        val full = step(GAP, if (split) SPLIT_ROW else SIDE, if (split && bar) BAR_END else GAP, if (bar) BAR_END else GAP)
        if (w >= com.wetune.ui2.BarGeometry.WIDE) return full.copy(sp = big)
        // the bar's end stays clear of the pill's curve
        val start = if (split && bar) GAP else TIGHT
        val end = if (bar) GAP else if (split) TIGHT else 4f
        val steps = listOf(full, step(TIGHT, full.play, start, end), step(TIGHT, if (split) SIDE else TOUCH, start, end))
        val fit = steps.firstOrNull { timeRoom(style, w, it) >= timeW(USUAL, big, font) } ?: steps.last()
        val room = timeRoom(style, w, fit)
        val small = if (split && !bar) TIME else TIME_SMALL
        return when {
            timeW(time, big, font) <= room -> fit.copy(sp = big)
            timeW(time, small, font) <= room -> fit.copy(sp = small)
            else -> fit.copy(sp = small, stacked = true, row = maxOf(fit.row, 2 * STACK_LH * font + if (bar) BAR_BOX else 2 * PLAY_INSET))
        }
    }
    private const val BAR_END = 24f // the bar's air from the pill's end
    private const val BAR_BOX = 24f // [Line2]'s own height
    /** [time] as [f] shows it: one line, or the total on a second ([STACK_LH] apart) with Up next left out. */
    fun timeText(time: String, f: SeekFit): String = if (f.stacked) time.replace(" / ", "\n/ ") else time
    const val STACK_LH = 16f
    const val TIME = 15f
    const val SPLIT_TIME = 20f // Split's, with Thick
    const val TIME_SMALL = 13f

    /** The resting dock's circles [side] and [gap], and whether Lyrics and Queue have room for their [labels]: whole words or the icon alone; a label's [icon], the [space] after it and its [sp]. */
    data class DockFit(val side: Float, val gap: Float, val labels: Boolean, val icon: Float = ICON, val space: Float = 8f, val sp: Float = LABEL_SP)
    /** Wide's three pills, always equal: the gaps give way, then the icon, then the text; then all three are icons alone (Queue is the longest name, so none fits where it doesn't). */
    private fun wideFit(w: Float, font: Float): DockFit {
        val full = DockFit(SIDE, GAP, true)
        val tight = full.copy(gap = TIGHT)
        return listOf(full, tight, tight.copy(space = 4f), tight.copy(space = 4f, icon = ICON_SMALL), tight.copy(space = 4f, icon = ICON_SMALL, sp = LABEL_SMALL))
            .firstOrNull { wideCell(w, it) >= it.icon + it.space + LABEL * SLACK * font * it.sp / LABEL_SP + 2 * PILL_PAD } ?: tight.copy(labels = false)
    }
    fun wideCell(w: Float, f: DockFit): Float = (w - 2 * f.gap) / 3
    private const val LABEL_SP = 13f; private const val LABEL_SMALL = 11f // Type2's label and caption sizes
    private const val ICON_SMALL = 20f
    private const val PILL_PAD = 8f // clear of the pill's round ends
    private fun dockWide(style: Style, w: Float, f: DockFit) = if (style == Style.Split) (w - 3 * f.side - 4 * f.gap) / 2 else (w - f.side - 2 * f.gap) / 2
    fun dockFit(style: Style, w: Float, font: Float): DockFit {
        if (style == Style.Wide) return wideFit(w, font)
        val full = DockFit(SIDE, GAP, style != Style.Centred)
        if (style == Style.Centred || w >= com.wetune.ui2.BarGeometry.WIDE) return full
        val need = ICON + 8f + LABEL * SLACK * font + GAP
        return listOf(full, full.copy(gap = TIGHT), DockFit(TOUCH, TIGHT, true)).firstOrNull { dockWide(style, w, it) >= need }
            ?: listOf(full, full.copy(side = TOUCH)).firstOrNull { dockWide(style, w, it) >= it.side }?.copy(labels = false)
            ?: DockFit(TOUCH, TIGHT, false)
    }

    /** The dock's Lyrics (0) · Audio (1) · Queue (2) resting in a row [w] wide, [h] tall (Centred: three 48s in a centred capsule). */
    fun rest(style: Style, w: Float, i: Int, h: Float = RoomGeo.DOCK, font: Float = 1f): com.wetune.ui2.Slot {
        val fit = dockFit(style, w, font)
        val side = fit.side; val gap = fit.gap; val y = (h - side) / 2
        val inset = com.wetune.ui2.BarGeometry.INSET
        val cell = h - 2 * inset
        return when (style) {
            Style.Centred -> {
                val restW = 3 * cell + 2 * 16f + 2 * inset
                com.wetune.ui2.Slot((w - restW) / 2 + inset + i * (cell + 16f), inset, cell, cell)
            }
            Style.Wide -> wideCell(w, fit).let { com.wetune.ui2.Slot(i * (it + gap), y, it, side) }
            else -> {
                val wide = dockWide(style, w, fit)
                val x0 = if (style == Style.Split) side + gap else 0f
                listOf(com.wetune.ui2.Slot(x0, y, wide, side), com.wetune.ui2.Slot(x0 + wide + gap, y, side, side), com.wetune.ui2.Slot(x0 + wide + side + 2 * gap, y, wide, side))[i]
            }
        }
    }

    /** Split's Previous (0) and Next (1) at the dock row's ends. */
    fun splitEnds(w: Float, i: Int, h: Float = RoomGeo.DOCK, font: Float = 1f) =
        dockFit(Style.Split, w, font).side.let { com.wetune.ui2.Slot(if (i == 0) 0f else w - it, (h - it) / 2, it, it) }

    /** With Lyrics or Queue open (2026-12-17, the user): three things only, Lyrics | the mini player | Queue. */
    class OpenBar(val lyrics: com.wetune.ui2.Slot, val mini: com.wetune.ui2.Slot, val queue: com.wetune.ui2.Slot) {
        val twoRow get() = mini.y != lyrics.y
        val h get() = lyrics.y + lyrics.h
    }

    /**
     * [OpenBar] in a row [w] wide: the scrolled navbar's own row (two circles, the mini player filling what they leave, [com.wetune.ui2.BarGeometry.row]).
     * Too narrow for the title to read ([com.wetune.ui2.BarGeometry.merges]): the mini player over the two, half the row each.
     */
    fun openBar(w: Float, font: Float = 1f): OpenBar {
        val bar = com.wetune.ui2.BarGeometry
        if (bar.merges(w, font)) return bar.row(w, 1f).let { OpenBar(it.tabs.copy(y = 0f), it.mini.copy(y = 0f), it.search.copy(y = 0f)) }
        val half = (w - bar.GAP) / 2; val y = bar.CIRCLE + bar.GAP
        return OpenBar(com.wetune.ui2.Slot(0f, y, half, bar.CIRCLE), fullMini(w), com.wetune.ui2.Slot(half + bar.GAP, y, half, bar.CIRCLE))
    }

    /** Lyrics (0) or Queue (1) on its way from the resting dock to its place in the open bar, [k] of the way, in that bar's box. */
    fun fly(style: Style, w: Float, i: Int, k: Float, font: Float = 1f): com.wetune.ui2.Slot {
        val bar = openBar(w, font)
        val from = rest(style, w, i * 2, font = font)
        return com.wetune.ui2.BarGeometry.lerp(from.copy(y = from.y + bar.h - RoomGeo.DOCK), if (i == 0) bar.lyrics else bar.queue, k)
    }

    /** The mini player alone in its row (the full-screen Canvas): the resting navbar's. */
    fun fullMini(w: Float): com.wetune.ui2.Slot = com.wetune.ui2.BarGeometry.row(w, 0f).mini

    /** The dock capsule's x and width resting: Centred's capsule round its three; the other styles' span of the row. */
    fun capsule(style: Style, w: Float, font: Float = 1f): Pair<Float, Float> {
        val inset = com.wetune.ui2.BarGeometry.INSET
        val a = rest(style, w, 0, font = font); val b = rest(style, w, 2, font = font)
        return if (style == Style.Centred) (a.x - inset) to (b.x + b.w + inset - a.x + inset) else a.x to (b.x + b.w - a.x)
    }

    /** The transport row's height: its own, or more when large text ([text]: the time and Up next, dp) needs it. */
    fun row(style: Style, text: Float): Float = maxOf(if (style == Style.Split) SPLIT_ROW else ROW, text + 2 * PLAY_INSET)

    /** A drag across the seek capsule: from [from] (0..1), [dx] px across a capsule [width] px wide, held to 0..1. */
    fun scrub(from: Float, dx: Float, width: Float): Float = if (width <= 0f) from else (from + dx / width).coerceIn(0f, 1f)

    /** Where [f] (0..1) of the song is in Thick's capsule, [w] × [h] px. Capsule's song starts where its round end, the white Play's, is over ([play]), so no part of it lies under the button (2026-12-17, the user). */
    fun seekX(f: Float, w: Float, h: Float, play: Boolean): Float = (if (play) h else 0f).let { it + (w - it) * f.coerceIn(0f, 1f) }

    /** Thick's best part, a line [th] thick low in a capsule [row] tall holding [text] (dp): how far its middle is over the foot: nearer that than the words, or it would underline them … */
    fun markUp(row: Float, text: Float): Float = minOf(5f, (row - text) / 5)
    /** … and the least its ends keep from the capsule's, so it stays [MARK_AIR] inside the round ones. */
    fun markEnd(row: Float, up: Float, th: Float): Float {
        val r = row / 2
        val reach = r - th / 2 - MARK_AIR; val down = r - up
        return r - th / 2 - kotlin.math.sqrt((reach * reach - down * down).coerceAtLeast(0f))
    }
    private const val MARK_AIR = 3f

    /** "2:00 / 2:41". */
    fun time(posMs: Long, durMs: Long): String = "${com.wetune.ui2.kit.clock(posMs)} / ${com.wetune.ui2.kit.lengthClock(durMs)}"
}

/**
 * Look › Now Playing, mapped once for every controls style (2026-12-14, the user: some options worked only in Centred),
 * so the three can't drift. Pure, so it's tested.
 */
object NpStyleLook {
    /* "Up next · …" sits in every style's progress element (2026-12-14, the user): Capsule beside its Play, Split under the
     * time in its capsule, Centred under the seek bar; never a row of its own, so the sung line stays the block's top. */

    /** The controls over the dock row: 24 Centred, 16 the others (never under 16: the user, let them breathe). */
    fun ctlGap(style: NpControls.Style): Float = if (style == NpControls.Style.Centred) 24f else 16f

    /** Look › Seek bar in Capsule / Split's seek capsule: Thick fills the whole capsule as the song plays; Line, Wave and Layered waves are Centred's own bar inside it. */
    fun fills(seekKey: String): Boolean = NpLook.seekShape(seekKey) == NpLook.SeekShape.Thick

    /** What the seek capsule (Capsule, Split) holds, in dp, at text height [row]: the time over the bar (whose box is mostly air), or (Thick) over Up next ([under], its height). Sizes the row ([NpControls.row]). */
    fun seekText(row: Float, under: Float = 12f): Float = row + under

    /** Thick's capsule: [rest], the buttons' own fill, the [played] part over it, and the inks (the time, Up next) on either part. */
    class Thick(val rest: Color, val played: List<Color>, val onPlayed: Pair<Color, Color>, val onRest: Pair<Color, Color>)

    /**
     * [Thick] in [inks] (a blend: all of them) on [ground], what is really drawn behind the pill ([pillGround]). The unplayed part is never darkened and its words
     * are always light, like the buttons beside it (2026-12-17, the user); its fill gives way if they need it. On the played part they go
     * dark only where it is too bright for light ones. 4.5:1 on each. The white Play lies on it with no ring (2026-12-17, the user): a fill too near white goes deeper.
     * [deepest]: the ground may change down to this under them, and the words on the played part still read.
     */
    fun thick(inks: List<Color>, ground: Color, c: com.wetune.ui2.Colors2, deepest: Color = ground): Thick {
        fun reads(i: Color, on: Color) = com.wetune.ui.contrast(i.compositeOver(on), on) >= READS
        val fill = (8 downTo 0).map { Color.White.copy(alpha = it / 100f) }.let { f -> f.firstOrNull { reads(Color.White, it.compositeOver(ground)) } ?: B3.fill(false, ground) }
        val rest = fill.compositeOver(ground)
        fun List<Color>.over(min: Float, of: Color) = all { com.wetune.ui.contrast(of, it.compositeOver(rest)) >= min }
        val fills = ((55..95 step 5) + (50 downTo 20 step 5)).map { a -> inks.map { it.copy(alpha = a / 100f) } }.filter { it.over(APART, rest) }
        val rests = listOf(rest, fill.compositeOver(deepest)).distinct()
        fun List<Color>.shown() = flatMap { p -> rests.map { p.compositeOver(it) } }
        fun List<Color>.on(under: List<Color>) = firstOrNull { i -> under.all { reads(i, it) } }
        val words = listOf(c.text, Color.White, c.bg, Color.Black)
        val played = fills.firstOrNull { it.over(PLAY, Color.White) && (rests.size == 1 || words.on(it.shown()) != null) } ?: fills.takeIf { rests.size > 1 }?.firstOrNull { words.on(it.shown()) != null } ?: fills.minByOrNull { it[0].alpha } ?: listOf(c.text.copy(alpha = 0.55f))
        val on = played.shown()
        return Thick(
            fill, played,
            (listOf(c.text, Color.White, c.bg).on(on) ?: Color.Black) to (listOf(c.text2, c.text, Color.White, c.bg.copy(alpha = 0.75f), c.bg).on(on) ?: Color.Black),
            (listOf(c.text).on(listOf(rest)) ?: Color.White) to (listOf(c.text2, c.text).on(listOf(rest)) ?: Color.White),
        )
    }

    /** What lies behind the controls in [bg] (under a Canvas, whatever is set: [com.wetune.ui2.kit.CoverTail.CANVAS_LIGHTEST]): the page's colour (Cover colour; where Gradient starts, its lightest), as light as Melt or the drifting mesh ever gets, or black; white reads on each. [haze] null: not known yet. Full width's surface lies over it ([FootArt.over]). */
    fun pillGround(bg: NpLook.Background, haze: com.wetune.ui2.kit.Haze?, base: Color): Color = when {
        neutralFrost(bg) -> Color.Black
        haze == null -> base
        bg.own -> com.wetune.ui2.kit.HazeMath.LIGHTEST
        else -> haze.field
    }

    /** The one colour that stands for what lies behind the controls in [bg]: the page's [field]; over the cover's own colours, as light as those get. */
    fun rise(bg: NpLook.Background, field: Color): Color =
        if (!bg.own) field else com.wetune.ui2.kit.Mesh.lab(field.toArgb()).let { (_, a, b) -> Color(com.wetune.ui2.kit.Mesh.lch(com.wetune.ui2.kit.HazeMath.ROOM_LIGHT, kotlin.math.hypot(a, b), kotlin.math.atan2(b, a))) }

    /** The quality badge's frost: the glass's own see-through amount in [field] a step lighter, as much as [B3.fill] lifts the buttons beside it (the plain dark frost sank into a coloured field). */
    fun badge(field: Color): Color = B3.fill(false, field).let { it.copy(alpha = it.alpha / com.wetune.ui2.Glass2.TINT_ALPHA) }.compositeOver(field).copy(alpha = com.wetune.ui2.Glass2.TINT_ALPHA)

    internal const val READS = 4.5f // black or white always reaches it
    private const val APART = 1.6f // the played part against the unplayed
    private const val PLAY = 2f // the white Play against the played part

    /**
     * The best part on a seek bar in [seekKey]: the bar's own hue, darker (2026-12-28, the user); a white bar's or a grey cover's is a darker grey. Of the two
     * fixed tones, the one that stands out most from all it touches, [near]: the bar, its track and what lies behind. [alpha]: laid on see-through, over the first of [near].
     */
    fun best(hues: com.wetune.ui.CoverTone.Hues?, seekKey: String, near: List<Color>, alpha: Float = 1f): Color {
        val hue = when (com.wetune.sungMigration(seekKey)) { "white" -> null; "best", "accent" -> NpLook.accentHue(hues); else -> NpLook.mainHue(hues) }
        val labs = near.map { com.wetune.ui2.kit.Mesh.lab(it.toArgb()) }
        return listOf(if (hue == null) com.wetune.ui2.Accent2.Role.MarkGrey else com.wetune.ui2.Accent2.Role.Mark, com.wetune.ui2.Accent2.Role.MarkDeep).map { com.wetune.ui2.Accent2.of(hue, it).copy(alpha = alpha) }.maxBy { tone ->
            val seen = com.wetune.ui2.kit.Mesh.lab(tone.compositeOver(near.first()).toArgb())
            labs.minOf { l -> l.indices.sumOf { i -> ((l[i] - seen[i]) * (l[i] - seen[i])).toDouble() } }
        }
    }

    /** What the best part touches on a line [bar] over [ground]: that, the track without and with the buffer over it, and the bar. */
    fun lineNear(bar: List<Color>, ground: Color, ink: Color): List<Color> {
        val track = ink.copy(alpha = com.wetune.ui2.Alpha2.TRACK).compositeOver(ground)
        return listOf(ground, track, ink.copy(alpha = com.wetune.ui2.Alpha2.BUFFERED).compositeOver(track)) + bar
    }

    /** Look › Background › Midnight: the frost and fills go neutral (no cover tint) on the black. */
    fun neutralFrost(bg: NpLook.Background): Boolean = bg == NpLook.Background.Black
}
