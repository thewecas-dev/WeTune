package com.wetune

import com.wetune.ui2.moments.AudioOwner
import com.wetune.ui2.moments.AudioOwner.Companion.CARD
import com.wetune.ui2.moments.AudioOwner.Companion.VIEWER
import com.wetune.ui2.np.RoomGeo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Moments' one owner of the paused music (card ⇄ viewer hand-off), and the Square cover's geometry. */
class Ui2HandoffTest {
    private class Main(var playing: Boolean = true) { var pauses = 0; var resumes = 0 }
    private fun owner(m: Main) = AudioOwner({ m.playing }, { m.playing = false; m.pauses++ }, { m.playing = true; m.resumes++ })

    @Test fun cardUnmuteOpenViewerCloseResumesOnce() {
        val m = Main(); val o = owner(m)
        o.claim(CARD) // unmute the card: the music pauses in the same step
        assertFalse(m.playing)
        o.claim(VIEWER) // open the viewer: it claims before the card lets go
        o.release(CARD) // the card stops: a hand-off, nothing resumes
        assertFalse(m.playing); assertEquals(0, m.resumes)
        o.release(VIEWER) // close without Play
        assertTrue(m.playing); assertEquals(1, m.resumes); assertEquals(1, m.pauses)
        o.release(VIEWER); o.release(CARD) // again: nothing more
        assertEquals(1, m.resumes)
    }

    @Test fun cardUnmuteOpenViewerPlayNeverResumes() {
        val m = Main(); val o = owner(m)
        o.claim(CARD); o.claim(VIEWER); o.release(CARD)
        o.played() // Play: the moment's song takes over
        m.playing = true // (the main player now plays the moment's song)
        o.release(VIEWER)
        assertEquals(0, m.resumes)
    }

    @Test fun mutedCardThenViewerPausesAndCloseResumes() {
        val m = Main(); val o = owner(m)
        o.claim(VIEWER) // the viewer opens with sound: it pauses the music
        assertFalse(m.playing); assertTrue(o.pausedMain)
        o.release(CARD) // the muted card never held it
        assertFalse(m.playing)
        o.release(VIEWER)
        assertTrue(m.playing); assertEquals(1, m.resumes)
    }

    @Test fun nothingPlayingNothingResumed() {
        val m = Main(playing = false); val o = owner(m)
        o.claim(CARD); o.release(CARD)
        assertFalse(m.playing); assertEquals(0, m.resumes)
    }

    @Test fun squareCoverIsFramedAndCentred() {
        val full = RoomGeo(501f, 1113f, 32f, 24f, 0f, 0f, 328f, 56f, 0f)
        assertEquals(full.art, full.cover) // Full width: the cover is the art region
        val sq = RoomGeo(501f, 1113f, 32f, 24f, 0f, 0f, 328f, 56f, 0f, square = true)
        assertEquals(sq.cover.width, sq.cover.height, 0.01f) // a square
        assertTrue(sq.cover.left >= RoomGeo.FRAME - 0.01f && sq.cover.right <= 501f - RoomGeo.FRAME + 0.01f) // 24 in
        assertTrue(sq.cover.top >= 32f) // under the status bar's place
        assertEquals(sq.art.center.x, sq.cover.center.x, 0.01f) // centred
        assertEquals(sq.cover, sq.image) // the mini player's cover lands on the framed square
    }

    @Test fun edgeCoverFillsDownToTheControls() {
        for (extras in listOf(0f, 40f)) {
            val g = RoomGeo(501f, 1113f, 32f, 24f, 0f, 0f, 328f, 56f, extras, edge = true)
            assertTrue(g.edge)
            assertEquals(0f, g.cover.top, 0f); assertEquals(0f, g.cover.left, 0f); assertEquals(501f, g.cover.right, 0f) // top and sides
            val textTop = if (g.extrasShown) g.extrasTop else g.restTop
            assertEquals(textTop - RoomGeo.GUTTER, g.cover.bottom, 0.01f) // fills down to the controls block, 16 clear
            assertEquals(g.art, g.cover) // not framed: one region
            assertEquals(g.cover.height, g.image.width, 0.01f); assertEquals(g.cover.center.x, g.image.center.x, 0.01f) // centre-cropped square
        }
        val wide = RoomGeo(1113f, 501f, 24f, 0f, 0f, 48f, 263f, 211f, 0f, edge = true)
        assertFalse(wide.edge) // sideways: Full width's layout
        assertEquals(wide.art, RoomGeo(1113f, 501f, 24f, 0f, 0f, 48f, 263f, 211f, 0f).art)
    }
}
