package com.wetune

import com.wetune.ui2.moments.LoadTiming
import com.wetune.ui2.moments.POOL_PARKED
import com.wetune.ui2.moments.PlayerPool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2026-12-15: Moments' warm players (no reload on swiping back or opening the viewer) and the loader's rule. */
class MomentsPoolTest {
    private class Pl(val url: String) { var playing = true; var released = false }
    private val released = mutableListOf<Pl>()
    private fun pool() = PlayerPool<Pl>(POOL_PARKED, release = { it.released = true; released += it }, pause = { it.playing = false })
    private val card = Any(); private val viewer = Any()

    @Test fun swipingBackReusesThePlayerPaused() {
        val pool = pool()
        val a = Pl("a"); pool.own(a, card)
        pool.park("a", a, card) // swiped to B
        assertFalse(a.playing); assertFalse(a.released)
        assertSame(a, pool.take("a", card)) // back to A: the same player, no new one
        assertTrue(pool.handed(a)); assertFalse(pool.handed(a)) // plays on where it was (asked once)
        assertTrue(pool.owns(a, card))
        assertNull(pool.take("a", card)) // taken: no longer parked
    }

    @Test fun atMostThreeWarm() {
        val pool = pool()
        val ps = listOf("a", "b", "c", "d").map { Pl(it).also { p -> pool.own(p, card); pool.park(p.url, p, card) } }
        assertEquals(POOL_PARKED, pool.size) // with the one showing: three
        assertEquals(listOf(ps[0], ps[1]), released) // the oldest let go
        assertNull(pool.parked("a")); assertSame(ps[3], pool.parked("d"))
    }

    @Test fun theCardLendsToTheViewerAndItsLateDisposeIsNoOp() {
        val pool = pool()
        val a = Pl("a"); pool.own(a, card)
        pool.park("a", a, card, playing = true) // view(): lent, still playing
        assertTrue(a.playing)
        assertSame(a, pool.take("a", viewer)) // the viewer adopts it
        assertFalse(pool.owns(a, card)) // so the card no longer drives it
        pool.park("a", a, card) // the card's dispose comes after: nothing
        assertTrue(a.playing); assertFalse(a.released); assertEquals(0, pool.size)
        assertTrue(pool.owns(a, viewer))
        pool.park("a", a, viewer, playing = true) // closing: handed back the same way
        assertSame(a, pool.take("a", card))
    }

    @Test fun forgetLetsGoOnlyItsOwn() {
        val pool = pool()
        val a = Pl("a"); pool.own(a, viewer)
        pool.forget(a, card); assertFalse(a.released)
        pool.forget(a, viewer); assertTrue(a.released)
    }

    @Test fun releaseAllEmptiesThePool() {
        val pool = pool()
        val a = Pl("a"); pool.own(a, card); pool.park("a", a, card)
        pool.releaseAll()
        assertTrue(a.released); assertEquals(0, pool.size)
    }

    @Test fun noLoaderOverAPlayingPicture() {
        // the viewer opens with sound over a Canvas already showing: the sound waits on its arc, never the loader
        assertFalse(LoadTiming.waiting(details = false, frame = false, sound = true, loaded = false, moving = true))
        assertTrue(LoadTiming.soundArc(sound = true, loaded = false, moving = true))
        // a still moment with nothing ready: the loader, as before
        assertTrue(LoadTiming.waiting(details = false, frame = false, sound = true, loaded = false, moving = false))
        assertTrue(LoadTiming.waiting(details = false, frame = true, sound = false, loaded = true, moving = true)) // its frame still to come
    }
}
