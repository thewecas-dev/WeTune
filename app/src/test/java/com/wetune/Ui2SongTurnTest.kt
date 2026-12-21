package com.wetune

import com.wetune.ui2.SongTurn
import com.wetune.ui2.SongTurn.Old
import com.wetune.ui2.np.RoomGeo
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

/** The song change as one move: which way, one at a time, never again after a swipe (2026-12-17, the user). */
class Ui2SongTurnTest {
    /** Frames run only when [step] lets them. */
    private class Clock : androidx.compose.runtime.MonotonicFrameClock {
        var ns = 0L
        val gate = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.UNLIMITED)
        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R { gate.receive(); ns += 16_000_000L; return onFrame(ns) }
        suspend fun step(n: Int) = repeat(n) { gate.trySend(Unit); yield(); yield() }
    }
    private val out = 100f

    @Test fun theWayTheQueueWent() {
        val q = listOf("a", "b", "c", "d")
        fun at(i: Int, next: Int = if (i < 3) i + 1 else -1, prev: Int = i - 1, ids: List<String> = q) = SongStep(ids, i, next, prev)
        assertEquals(1, at(1).to(at(2))); assertEquals(-1, at(1).to(at(0)))
        assertEquals(1, at(0).to(at(3))); assertEquals(-1, at(3).to(at(1))) // a song picked from the queue
        assertEquals(1, at(3, next = 0).to(at(0))) // repeat: round to the start is on, round to the end is back
        assertEquals(-1, at(0, prev = 3).to(at(3)))
        assertEquals(1, at(3, next = 1, prev = 2).to(at(1))); assertEquals(-1, at(1, next = 0, prev = 3).to(at(3))) // shuffle: by the order they play
        assertEquals(1, at(3).to(at(0, ids = listOf("x", "y")))) // another queue
    }

    @Test fun nextComesFromTheRightAndTheOldGoesLeft() = runBlocking<Unit> {
        val clock = Clock(); val t = SongTurn(out)
        assertEquals(Old.Gone, t.to("a", 1)); assertFalse(t.moving) // just opened: nothing moves
        assertEquals(Old.Out, t.to("b", 1))
        assertTrue(t.enter > 0f); assertEquals(0f, t.leave, 0f); assertEquals(1f, t.old, 0f) // the first frame: the old one, unmoved, over the new
        val run = launch(clock) { t.run() }
        yield(); var enter = t.enter; var leave = t.leave
        repeat(30) { clock.step(1); assertTrue(t.enter <= enter && t.leave <= leave); enter = t.enter; leave = t.leave }
        clock.step(60); run.join()
        assertEquals(0f, t.enter, 0f); assertEquals(0f, t.old, 0f); assertFalse(t.moving)
        t.to("a", -1); assertTrue(t.enter < 0f) // back: from the left
    }

    @Test fun quickPressesTurnTheOneMove() = runBlocking<Unit> {
        val clock = Clock(); val t = SongTurn(out)
        t.to("a", 1); t.to("b", 1)
        var run = launch(clock) { t.run() }
        yield(); clock.step(3)
        assertTrue(t.old > 0.5f)
        val enter = t.enter; val leave = t.leave; val old = t.old
        assertEquals(Old.Stays, t.to("c", 1)) // b had hardly come in: c takes its place, a goes on leaving from where it was
        assertEquals(enter, t.enter, 0.01f); assertEquals(leave, t.leave, 0.01f); assertEquals(old, t.old, 0.01f)
        run.cancel(); run = launch(clock) { t.run() }
        yield(); var n = 0
        while (t.old > 0.4f && n++ < 60) clock.step(1)
        val at = t.enter
        assertEquals(Old.Out, t.to("d", 1, at)) // c shows by now: it leaves, from where it was
        assertEquals(at, t.leave, 0.01f)
        run.cancel()
    }

    @Test fun aSwipeHasAlreadyMovedIt() {
        val t = SongTurn(out)
        t.to("a", 1); t.swiped(true)
        assertEquals(Old.Gone, t.to("b", 1)); assertFalse(t.moving)
        assertEquals(Old.Out, t.to("c", 1)) // only that once
        t.swiped(true); t.swiped(false) // the skip only went back to the song's start
        assertNotEquals(Old.Gone, t.to("d", 1))
    }

    @Test fun reduceMotionOnlyFades() {
        val t = SongTurn(out)
        t.to("a", 1); t.to("b", 1, still = true)
        assertTrue(t.moving); assertEquals(0f, t.enter, 0f); assertEquals(0f, t.leave, 0f); assertEquals(1f, t.old, 0f)
    }

    @Test fun theCoverWaitsAtTheSizeItIsDrawn() {
        assertEquals(1400, RoomGeo.coverPx(1400, square = false, 1080, 2400)) // Full width, Edge to edge: as last drawn
        assertEquals(970, RoomGeo.coverPx(970, square = true, 1080, 2400))
        assertEquals(2400, RoomGeo.coverPx(970, square = false, 1080, 2400)) // Square until now: too small for the others
        assertEquals(2400, RoomGeo.coverPx(0, square = true, 1080, 2400)) // never opened
    }
}
