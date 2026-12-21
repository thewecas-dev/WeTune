package com.wetune

import com.wetune.ui2.BarGeometry
import com.wetune.ui2.TabSlide
import org.junit.Assert.assertEquals
import org.junit.Test

class Ui2TabSlideTest {
    private val inset = BarGeometry.INSET

    @Test fun highlightCentresUnderTheFingerInBothForms() {
        for (compact in listOf(false, true)) {
            val w = BarGeometry.at(469f, 0f, compact, 2).tabs.w
            val cell = (w - 2 * inset) / 2
            assertEquals(0f, TabSlide.at(inset + cell / 2, w, inset, 2), 0.001f)
            assertEquals(0.5f, TabSlide.at(w / 2, w, inset, 2), 0.001f)
            assertEquals(1f, TabSlide.at(w - inset - cell / 2, w, inset, 2), 0.001f)
            assertEquals(0f, TabSlide.at(-40f, w, inset, 2), 0f) // off either end: the end tab
            assertEquals(1f, TabSlide.at(w + 40f, w, inset, 2), 0f)
            assertEquals(0, TabSlide.tab(TabSlide.at(w / 2 - 1, w, inset, 2)))
            assertEquals(1, TabSlide.tab(TabSlide.at(w / 2 + 1, w, inset, 2)))
        }
    }

    @Test fun theRoomsBarSlidesFromLyricsToQueue() { // over the mini player between them
        for (w in listOf(328f, 379f, 448f)) {
            val b = com.wetune.ui2.np.NpControls.openBar(w)
            assertEquals(0f, TabSlide.at(b.lyrics.x + b.lyrics.w / 2, w, BarGeometry.INSET, 2), 0.01f)
            assertEquals(0.5f, TabSlide.at(w / 2, w, BarGeometry.INSET, 2), 0.01f)
            assertEquals(1f, TabSlide.at(b.queue.x + b.queue.w / 2, w, BarGeometry.INSET, 2), 0.01f)
        }
    }

    @Test fun lettingGoPicksTheTabUnderTheFinger() {
        assertEquals(1, TabSlide.release(0.7f, 100f, 500f, 0, 2))
        assertEquals(0, TabSlide.release(0.3f, -100f, 500f, 0, 2))
    }

    @Test fun aFlickPicksTheNeighbour() {
        assertEquals(1, TabSlide.release(0.1f, 900f, 500f, 0, 2))
        assertEquals(0, TabSlide.release(0.9f, -900f, 500f, 1, 2))
        assertEquals(0, TabSlide.release(0.1f, -900f, 500f, 0, 2)) // nothing further that way
        assertEquals(1, TabSlide.release(0.2f, 900f, 500f, 1, 2))
    }

    @Test fun onSearchAFlickTooTakesTheTabUnderTheFinger() {
        assertEquals(0, TabSlide.release(0.2f, 900f, 500f, null, 2))
        assertEquals(1, TabSlide.release(0.8f, -900f, 500f, null, 2))
    }
}
