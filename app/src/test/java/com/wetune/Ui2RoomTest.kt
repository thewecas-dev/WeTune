package com.wetune

import com.wetune.ui2.np.LyricPick
import com.wetune.ui2.np.NpControls
import com.wetune.ui2.np.QueueOrder
import com.wetune.ui2.np.Room2
import com.wetune.ui2.np.Room2.Mode
import com.wetune.ui2.np.RoomGeo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Ui2RoomTest {
    // ---- the room's state machine ----

    @Test fun buttonsOpenTheirRoomAndTheOpenOneReturnsToResting() {
        val lyrics = Room2.open(Room2.Ui(), Mode.Lyrics)
        assertEquals(Mode.Lyrics, lyrics.mode)
        assertEquals(Mode.Queue, Room2.open(lyrics, Mode.Queue).mode) // switching rooms in place
        assertEquals(Room2.Ui(), Room2.open(lyrics, Mode.Lyrics)) // the lit button again: resting
        // switching rooms closes the stepper and leaves full-screen lyrics
        val busy = Room2.full(Room2.stepper(lyrics)).let { Room2.stepper(it) }
        assertTrue(busy.stepper && busy.full)
        assertEquals(Room2.Ui(mode = Mode.Audio), Room2.open(busy, Mode.Audio))
    }

    @Test fun lyricsAndQueueFoldIntoTheCompactBarAudioKeepsTheControls() {
        assertTrue(Room2.compact(Mode.Lyrics) && Room2.compact(Mode.Queue))
        assertFalse(Room2.compact(Mode.Audio) || Room2.compact(Mode.Rest))
        // the capsule: Lyrics · Audio · Queue resting and in Audio; Lyrics · Queue in the compact bar
        assertEquals(listOf(Mode.Lyrics, Mode.Audio, Mode.Queue), Room2.rooms(Mode.Rest))
        assertEquals(listOf(Mode.Lyrics, Mode.Audio, Mode.Queue), Room2.rooms(Mode.Audio))
        assertEquals(listOf(Mode.Lyrics, Mode.Queue), Room2.rooms(Mode.Lyrics))
        assertEquals(listOf(Mode.Lyrics, Mode.Queue), Room2.rooms(Mode.Queue))
    }

    @Test fun compactBarRightButtonPerRoom() {
        // the top-right button: one place, entering (false) or leaving (true); nothing there in Queue or Audio
        assertEquals(false, Room2.corner(Room2.Ui(mode = Mode.Lyrics), canvas = false)); assertEquals(true, Room2.corner(Room2.Ui(mode = Mode.Lyrics, full = true), canvas = true))
        assertEquals(false, Room2.corner(Room2.Ui(), canvas = true)); assertEquals(true, Room2.corner(Room2.Ui(immersive = true), canvas = true))
        assertNull(Room2.corner(Room2.Ui(), canvas = false))
        for (m in listOf(Mode.Queue, Mode.Audio)) assertNull(Room2.corner(Room2.Ui(mode = m), canvas = true))
        // full screen is lyrics only
        assertTrue(Room2.full(Room2.Ui(mode = Mode.Lyrics)).full)
        assertFalse(Room2.full(Room2.Ui(mode = Mode.Queue)).full)
        assertEquals(Room2.Ui(mode = Mode.Audio), Room2.full(Room2.Ui(mode = Mode.Audio)))
    }

    @Test fun stepperIsLyricsOnly() {
        assertTrue(Room2.stepper(Room2.Ui(mode = Mode.Lyrics)).stepper)
        assertEquals(Room2.Ui(mode = Mode.Queue), Room2.stepper(Room2.Ui(mode = Mode.Queue)))
        assertEquals(Room2.Ui(), Room2.stepper(Room2.Ui()))
        assertFalse(Room2.full(Room2.stepper(Room2.Ui(mode = Mode.Lyrics))).stepper) // full screen puts the stepper away
    }

    @Test fun audioTabsInOrderAndOnlyInAudio() {
        assertEquals(listOf("Overview", "Source", "Pipeline"), Room2.AudioTab.entries.map { it.label })
        val audio = Room2.open(Room2.Ui(), Mode.Audio)
        assertEquals(Room2.AudioTab.Overview, audio.tab) // opens on Overview
        val pipe = Room2.tab(audio, Room2.AudioTab.Pipeline)
        assertEquals(Room2.AudioTab.Pipeline, pipe.tab)
        assertEquals(Room2.Ui(mode = Mode.Lyrics), Room2.tab(Room2.Ui(mode = Mode.Lyrics), Room2.AudioTab.Source)) // elsewhere: nothing
        assertEquals(Room2.AudioTab.Overview, Room2.open(Room2.open(pipe, Mode.Audio), Mode.Audio).tab) // reopened: Overview again
        assertEquals(Room2.Ui(), Room2.afterBack(pipe)) // Back closes Audio
    }

    @Test fun backUndoesOneThingAtATime() {
        var ui = Room2.full(Room2.Ui(mode = Mode.Lyrics)).copy(stepper = true)
        assertEquals(Room2.Back.Full, Room2.back(ui))
        ui = Room2.afterBack(ui)
        assertEquals(Room2.Back.Stepper, Room2.back(ui))
        ui = Room2.afterBack(ui)
        assertEquals(Room2.Back.Rest, Room2.back(ui))
        ui = Room2.afterBack(ui)
        assertEquals(Room2.Ui(), ui)
        assertEquals(Room2.Back.None, Room2.back(ui)) // the shell closes the room
        val imm = Room2.immersive(Room2.Ui(), true)
        assertEquals(Room2.Back.Immersive, Room2.back(imm))
        assertEquals(Room2.Ui(), Room2.afterBack(imm))
    }

    @Test fun swipeUpFromRestingAlwaysOpensLyrics() {
        // Audio never fills the compact room: settling back from Queue keeps Queue, then Lyrics again at rest
        var shown = Room2.shown(Mode.Lyrics, Room2.open(Room2.Ui(), Mode.Queue), settled = false)
        assertEquals(Mode.Queue, shown)
        shown = Room2.shown(shown, Room2.Ui(mode = Mode.Audio), settled = false) // Queue → Audio: Queue sinks away
        assertEquals(Mode.Queue, shown)
        shown = Room2.shown(shown, Room2.Ui(), settled = true) // at rest: Lyrics again
        assertEquals(Mode.Lyrics, shown)
        val up = Room2.swipeEnd(Room2.Ui(), lands = true)
        assertEquals(Room2.Ui(mode = Mode.Lyrics), up)
        assertEquals(Mode.Lyrics, Room2.shown(Mode.Queue, up, settled = false))
        assertEquals(Room2.Ui(), Room2.swipeEnd(Room2.Ui(), lands = false))
        // risen: a swipe that doesn't go back keeps the room that was open
        val queue = Room2.Ui(mode = Mode.Queue)
        assertEquals(queue, Room2.swipeEnd(queue, lands = true))
        assertEquals(Room2.Ui(), Room2.swipeEnd(queue, lands = false))
    }

    @Test fun immersiveStartsFromResting() {
        assertEquals(Room2.Ui(immersive = true), Room2.immersive(Room2.Ui(mode = Mode.Queue), true))
    }

    @Test fun pullDownLeavesFullScreenFirst() {
        val full = Room2.full(Room2.Ui(mode = Mode.Lyrics))
        assertEquals(Room2.Ui(mode = Mode.Lyrics), Room2.pullDown(full))
        assertEquals(Room2.Ui(), Room2.pullDown(Room2.Ui(mode = Mode.Queue)))
        assertEquals(Room2.Ui(), Room2.pullDown(Room2.Ui(mode = Mode.Audio)))
        assertEquals(Room2.Ui(), Room2.pullDown(Room2.Ui()))
    }

    @Test fun swipeLandsByDistanceOrFling() {
        val d = 2.625f
        assertTrue(Room2.lands(0.6f, 0f, d))
        assertFalse(Room2.lands(0.4f, 0f, d))
        assertTrue(Room2.lands(0.1f, 2000f, d)) // flung toward the room
        assertFalse(Room2.lands(0.9f, -2000f, d)) // flung back
    }

    // ---- lyric line selection ----

    private val lines = listOf(Lyrics.Line(1000, "a"), Lyrics.Line(4000, "b"), Lyrics.Line(8000, "c"))

    @Test fun currentLineFollowsThePositionWithLeadAndOffset() {
        assertEquals(-1, LyricPick.current(lines, 0, 0)) // before the first line
        assertEquals(0, LyricPick.current(lines, 700, 0)) // 300 ms early
        assertEquals(0, LyricPick.current(lines, 3699, 0))
        assertEquals(1, LyricPick.current(lines, 3700, 0))
        assertEquals(2, LyricPick.current(lines, 99_000, 0))
        assertEquals(1, LyricPick.current(lines, 3000, 1000)) // +1 s: lines show earlier
        assertEquals(0, LyricPick.current(lines, 4500, -1000))
        assertEquals(-1, LyricPick.current(listOf(Lyrics.Line(-1, "plain")), 5000, 0)) // plain lyrics: none sung
        assertEquals(-1, LyricPick.current(emptyList(), 5000, 0))
    }

    @Test fun eachLineLooksByWhereItIs() {
        assertEquals(LyricPick.Look.Past, LyricPick.look(0, 1, true))
        assertEquals(LyricPick.Look.Now, LyricPick.look(1, 1, true))
        assertEquals(LyricPick.Look.Upcoming, LyricPick.look(2, 1, true))
        assertEquals(LyricPick.Look.Upcoming, LyricPick.look(0, -1, true)) // nothing sung yet
        assertEquals(LyricPick.Look.Plain, LyricPick.look(0, -1, false))
    }

    @Test fun handScrollWaitsFourSecondsOrUntilTheNextLine() {
        val until = 10_000L + LyricPick.HAND_MS
        assertEquals(LyricPick.HAND_MS, LyricPick.followWait(until, 10_000L, sungAtHand = 5, sung = 5))
        assertEquals(1_000L, LyricPick.followWait(until, 13_000L, 5, 5))
        assertEquals(0L, LyricPick.followWait(until, 20_000L, 5, 5)) // the pause is over
        assertEquals(0L, LyricPick.followWait(until, 11_000L, 5, 6)) // the next line started: back at once
        assertEquals(0L, LyricPick.followWait(0L, 11_000L, -1, 0)) // never touched: follows
    }

    @Test fun queueOpensAtTheTopWhenThePlayingSongFits() {
        assertEquals(0, QueueOrder.restItem(2, rows = 9)) // header + 3 songs fit: nothing hidden under the bar
        assertEquals(0, QueueOrder.restItem(0, rows = 9))
        assertEquals(30, QueueOrder.restItem(30, rows = 9)) // deep in the queue: one row above the playing song
        assertEquals(8, QueueOrder.restItem(8, rows = 9))
        assertEquals(0, QueueOrder.restItem(-1, rows = 9))
    }

    @Test fun tapSeeksWithTheOffsetTakenOut() {
        assertEquals(3000L, LyricPick.seekMs(Lyrics.Line(4000, "b"), 1000))
        assertEquals(5000L, LyricPick.seekMs(Lyrics.Line(4000, "b"), -1000))
        assertEquals(0L, LyricPick.seekMs(Lyrics.Line(500, "a"), 1000))
    }

    @Test fun offsetStepsATenthAndStaysWithinFiveSeconds() {
        assertEquals(100L, LyricPick.stepOffset(0, 1))
        assertEquals(-100L, LyricPick.stepOffset(0, -1))
        assertEquals(5000L, LyricPick.stepOffset(4950, 1))
        assertEquals(-5000L, LyricPick.stepOffset(-5000, -1))
        assertEquals("+0.3 s", LyricPick.offsetLabel(300))
        assertEquals("-1.2 s", LyricPick.offsetLabel(-1200))
        assertEquals("0.0 s", LyricPick.offsetLabel(0))
    }

    // ---- queue reorder ----

    @Test fun dragTargetRoundsToRowsAndStaysInTheList() {
        assertEquals(2, QueueOrder.target(2, 20f, 64f, 5))
        assertEquals(3, QueueOrder.target(2, 40f, 64f, 5)) // past half a row
        assertEquals(0, QueueOrder.target(2, -500f, 64f, 5))
        assertEquals(4, QueueOrder.target(2, 900f, 64f, 5))
    }

    @Test fun moveReordersOnScreen() {
        assertEquals(listOf("b", "c", "a", "d"), QueueOrder.move(listOf("a", "b", "c", "d"), 0, 2))
        assertEquals(listOf("d", "a", "b", "c"), QueueOrder.move(listOf("a", "b", "c", "d"), 3, 0))
        assertEquals(listOf("a", "b"), QueueOrder.move(listOf("a", "b"), 1, 5)) // out of range: unchanged
    }

    @Test fun playNextMovesTheRowRightAfterThePlayingSong() {
        // playing index 3: from above, the row lands at 3 (the playing song shifts up to 2)
        assertEquals(3, QueueOrder.playNextTo(0, 3))
        assertEquals(listOf("b", "c", "P", "a", "d"), QueueOrder.move(listOf("a", "b", "c", "P", "d"), 0, 3))
        assertEquals(4, QueueOrder.playNextTo(6, 3)) // from below: right after it
        assertNull(QueueOrder.playNextTo(3, 3)) // the playing song
        assertNull(QueueOrder.playNextTo(4, 3)) // already next
    }

    @Test fun repeatedSongsKeepTheirOwnKeys() {
        assertEquals(listOf("x#1", "y#1", "x#2"), QueueOrder.keys(listOf("x", "y", "x")))
    }

    // ---- where things sit ----

    @Test fun restingLineSkipsTheGaps() {
        val lines = listOf(Lyrics.Line(0, "first"), Lyrics.Line(1000, ""), Lyrics.Line(2000, "third"))
        val said = LyricPick.said(lines)
        assertEquals(listOf("first", "third"), said.map { it.first.text }) // a gap keeps the words before it
        assertEquals(listOf(1000L, 6000L), said.map { it.second }) // the gap still ends the first line
        assertTrue(LyricPick.said(listOf(Lyrics.Line(0, ""))).isEmpty())
    }

    @Test fun oneOfTheTwoRoomsAlwaysShows() {
        assertEquals(1f, Room2.rests(0f), 0f); assertEquals(0f, Room2.opens(0f), 0f)
        assertEquals(0f, Room2.rests(1f), 0f); assertEquals(1f, Room2.opens(1f), 0f)
        for (i in 0..100) assertTrue(Room2.rests(i / 100f) + Room2.opens(i / 100f) >= 0.6f)
        assertEquals(1f, Room2.opensLate(1f), 0f); assertTrue(Room2.opensLate(0.5f) < Room2.opens(0.5f))
    }

    /** Lyrics and Queue glide from the dock to the open bar: they start and end exactly on the two, whatever the style, width and font. */
    @Test fun dockButtonsFlyToTheBar() {
        for (style in NpControls.Style.entries) for (w in listOf(328f, 469f, 700f)) for (font in listOf(0.9f, 1.3f)) {
            val bar = NpControls.openBar(w, font)
            for (i in 0..1) {
                val from = NpControls.rest(style, w, i * 2, font = font)
                assertEquals(from.copy(y = from.y + bar.h - RoomGeo.DOCK), NpControls.fly(style, w, i, 0f, font))
                val to = NpControls.fly(style, w, i, 1f, font); val want = if (i == 0) bar.lyrics else bar.queue
                assertEquals(want.x, to.x, 0.01f); assertEquals(want.y, to.y, 0.01f); assertEquals(want.w, to.w, 0.01f); assertEquals(want.h, to.h, 0.01f)
            }
        }
    }

    @Test fun restingArtFillsTheWidthDownToTheText() {
        val off = RoomGeo(600f, 1067f, 24f, 24f, 0f, 0f, 263f, 211f, 0f)
        val restTop = 1067f - com.wetune.ui2.BarGeometry.rowBottom(24f) - 263f
        assertEquals(0f, off.art.left, 0.01f); assertEquals(0f, off.art.top, 0.01f); assertEquals(600f, off.art.width, 0.01f)
        assertEquals(restTop - RoomGeo.GUTTER, off.art.bottom, 0.01f)
        assertEquals(off.image.width, off.image.height, 0.01f)
        assertEquals(maxOf(off.art.width, off.art.height), off.image.width, 0.01f)
        assertEquals(off.art.center.x, off.image.center.x, 0.01f)
        // the extras sit above the title and pull the art's foot up with them
        val on = RoomGeo(600f, 1067f, 24f, 24f, 0f, 0f, 263f, 211f, 160f)
        assertTrue(on.extrasShown)
        assertEquals(restTop - 16f - 160f, on.extrasTop, 0.01f)
        assertTrue(on.art.bottom < off.art.bottom)
    }

    @Test fun theBarsFootIsTheShells() {
        // the row's foot: the gutter over gesture navigation, the bar's height over 3 buttons
        assertEquals(1067f - 16f, RoomGeo(501f, 1067f, 24f, 24f, 0f, 0f, 263f, 211f, 0f).bottomEdge, 0.01f)
        assertEquals(1067f - 48f, RoomGeo(501f, 1067f, 24f, 48f, 0f, 0f, 263f, 211f, 0f).bottomEdge, 0.01f)
    }

    @Test fun squaresBandIsNeverShorterThanHalfTheRoomNorTallerThanOneAndAHalf() {
        val tall = RoomGeo(400f, 2000f, 24f, 24f, 0f, 0f, 263f, 211f, 0f, square = true)
        assertEquals(600f, tall.art.height, 0.01f)
        val short = RoomGeo(400f, 700f, 24f, 24f, 0f, 0f, 263f, 211f, 300f, square = true)
        assertEquals(350f, short.art.height, 0.01f) // half the room at least, even with the extras up high
    }

    @Test fun sidewaysTheArtStaysLeftAndExtrasNeedRoom() {
        val g = RoomGeo(1113f, 501f, 24f, 0f, 0f, 48f, 263f, 211f, 200f)
        assertTrue(g.wide)
        assertEquals(501f, g.art.height, 0.01f)
        assertEquals(g.art.right - RoomGeo.OVERLAP, g.colLeft, 0.01f) // the column starts on the art's faded edge
        assertFalse(g.extrasShown) // 200 dp of extras don't fit above the controls here
        assertTrue(g.anchor > g.barBottom && g.anchor < g.slimTop)
    }

    @Test fun edgeAveragesTheFootOrTheRightSide() {
        // 2 × 4: top rows red, bottom rows blue; left column black, right column white only in the top row
        val red = 0xFFFF0000.toInt(); val blue = 0xFF0000FF.toInt()
        val px = intArrayOf(red, red, red, red, blue, blue, blue, blue)
        assertEquals(blue, com.wetune.ui2.np.Bleed.edge(px, 2, 4, right = false, band = 2))
        val cols = intArrayOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 0xFF000000.toInt())
        assertEquals(0xFF7F7F7F.toInt(), com.wetune.ui2.np.Bleed.edge(cols, 2, 2, right = true, band = 1))
    }

    @Test fun fieldIsTheEdgeDarkenedOnlyAsFarAsWhiteNeeds() {
        val b = com.wetune.ui2.np.Bleed
        val f = b.field(0xFFFFE680.toInt()) // a pale yellow foot: darkened just to 4.5 : 1 for white
        assertTrue(b.whiteContrast(f) >= 4.5f && b.whiteContrast(f) < 4.6f)
        assertTrue(f.red > f.blue && f.green > f.blue) // still yellow
        val deep = androidx.compose.ui.graphics.Color(0xFF1E3250.toInt()) // a dark foot white already reads on: kept as it is
        val kept = b.field(0xFF1E3250.toInt())
        assertEquals(deep.red, kept.red, 0.01f); assertEquals(deep.green, kept.green, 0.01f); assertEquals(deep.blue, kept.blue, 0.01f)
        val black = b.field(0xFF000000.toInt())
        assertEquals(b.MIN_L, black.red, 0.01f) // never pure black: the art still has somewhere to fade
    }

    @Test fun theFootComesInThreeFromTheBottomRows() {
        // 3 × 2: the bottom row red · green · blue, the top row white (never sampled with band 1)
        val px = intArrayOf(-1, -1, -1, 0xFFFF0000.toInt(), 0xFF00FF00.toInt(), 0xFF0000FF.toInt())
        assertEquals(listOf(0xFFFF0000.toInt(), 0xFF00FF00.toInt(), 0xFF0000FF.toInt()), com.wetune.ui2.np.Bleed.feet(px, 3, 2, band = 1))
    }

    @Test fun fadeRampHasNoEdges() {
        val b = com.wetune.ui2.np.Bleed
        assertEquals(0f, b.ramp(0f), 0f); assertEquals(1f, b.ramp(1f), 0f); assertEquals(0.5f, b.ramp(0.5f), 0.001f)
        assertTrue(b.ramp(0.05f) < 0.05f && b.ramp(0.95f) > 0.95f) // eases in and out
        assertEquals(8, b.STOPS.size); assertEquals(0f, b.STOPS.first().second, 0f); assertEquals(1f, b.STOPS.last().second, 0f)
    }
}
