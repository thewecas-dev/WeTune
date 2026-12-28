package com.wetune

import com.wetune.ui2.ArtistInfoDims
import com.wetune.ui2.Greeting
import com.wetune.ui2.HomePlan
import com.wetune.ui2.LibraryGrid
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2026-12-11 fixes: the Continue rule, the Library filter kept, the audience hero, the greeting. */
class Ui2FixBatchTest {
    @Test fun continueShowsOnlyForASongRestoredAtOpen() {
        assertTrue(HomePlan.showsContinue(hasSong = true, restored = true))
        assertFalse(HomePlan.showsContinue(hasSong = true, restored = false)) // played since launch
        assertFalse(HomePlan.showsContinue(hasSong = false, restored = false)) // nothing to continue
        assertFalse(HomePlan.showsContinue(hasSong = false, restored = true))
    }

    @Test fun libraryFilterOutlivesThePage() {
        val was = LibraryGrid.selected.intValue
        LibraryGrid.selected.intValue = LibraryGrid.FILTERS.indexOf("Albums")
        assertEquals("Albums", LibraryGrid.FILTERS[LibraryGrid.selected.intValue]) // held outside any composition
        LibraryGrid.selected.intValue = was
    }

    @Test fun songsFollowTheGridToggle() {
        val songs = LibraryGrid.FILTERS.indexOf("Songs")
        assertTrue(LibraryGrid.songGrid(songs, grid = true))
        assertFalse(LibraryGrid.songGrid(songs, grid = false))
        assertFalse(LibraryGrid.songGrid(LibraryGrid.FILTERS.indexOf("Albums"), grid = true)) // cards have their own grid
        assertEquals(listOf(0..2, 3..5, 6..6), LibraryGrid.songCells(7, 3))
        assertEquals(listOf(0..1), LibraryGrid.songCells(2, 2))
        assertTrue(LibraryGrid.songCells(0, 3).isEmpty())
    }

    @Test fun audienceSplitsIntoNumberAndLabel() {
        assertEquals("652M" to "monthly audience", ArtistInfoDims.audience("652M monthly audience"))
        assertEquals("1.2B" to "", ArtistInfoDims.audience(" 1.2B "))
        assertNull(ArtistInfoDims.audience(""))
        assertNull(ArtistInfoDims.audience(null))
    }

    @Test fun greetingFollowsTheHourAndFirstName() {
        assertEquals("Good evening", Greeting.of(23))
        assertEquals("Good afternoon", Greeting.of(16))
        assertEquals("Ada", Greeting.first("Ada Lovelace"))
        assertNull(Greeting.first("  "))
    }

    @Test fun oneMessagePerActionWithItsIcon() {
        assertTrue(com.wetune.ui2.kit.Toasts.repeat("Plays next", 1_000, "Plays next", 1_400)) // the helper and the sheet told the same action
        assertFalse(com.wetune.ui2.kit.Toasts.repeat("Plays next", 1_000, "Plays next", 3_000)) // a second action later
        assertFalse(com.wetune.ui2.kit.Toasts.repeat("Plays next", 1_000, "Added to queue", 1_100))
        assertEquals(com.wetune.ui2.kit.Icons2.PlayNext, com.wetune.ui2.kit.ToastIcon.of("Plays next"))
        assertEquals(com.wetune.ui2.kit.Icons2.HeartOn, com.wetune.ui2.kit.ToastIcon.of("Added to Liked"))
        assertEquals(com.wetune.ui2.kit.Icons2.AddToPlaylist, com.wetune.ui2.kit.ToastIcon.of("Added to Road trip"))
        assertNull(com.wetune.ui2.kit.ToastIcon.of("Couldn't update"))
    }
}
