package com.wetune

import androidx.compose.ui.graphics.Color
import com.wetune.sources.Card
import com.wetune.ui2.Dark2
import com.wetune.ui2.ExploreLook
import com.wetune.ui2.Light2
import com.wetune.ui2.RECENT_ART
import com.wetune.ui2.RECENT_ROW
import com.wetune.ui2.Space2
import com.wetune.ui2.kit.EntryLook
import com.wetune.youtube.Section
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2026-12-15: denser recent searches; Library's entry cards keep their ink at 4.5:1 whatever the page tint. */
class Ui2SearchLibraryTweaksTest {
    @Test fun recentRowsAreDenseButKeepTheTouch() {
        assertEquals(Space2.touch, RECENT_ROW)
        assertTrue(RECENT_ART < RECENT_ROW)
    }

    @Test fun exploreTitlesFitBesideTheStack() {
        val card = (480f - 2 * 16f - 12f) / 2 // the 2 x 2 at 480
        assertEquals(3, ExploreLook.count(card, 1f))
        assertEquals(ExploreLook.COVER, ExploreLook.cover(card, 1f), 0f)
        for (font in listOf(1f, 1.15f, 1.3f)) { // bigger text: the stack gives way first, the title stays whole
            val room = ExploreLook.titleRoom(card, ExploreLook.count(card, font), ExploreLook.cover(card, font))
            assertTrue("font $font", room >= ExploreLook.TITLE * font)
        }
        assertEquals(1, ExploreLook.count(card, 1.3f))
        assertEquals(1, ExploreLook.count(120f, 2f))
        assertTrue(ExploreLook.HEIGHT > Space2.row.value) // a bit bigger than the mood tiles
        assertTrue(ExploreLook.COVER < ExploreLook.HEIGHT)
    }

    @Test fun exploreCoversAreThePagesFirstPictures() {
        fun card(n: Int, art: String?) = Card("MPRE$n", "A$n", "Album", art)
        val page = listOf(Section("New", emptyList(), listOf(card(1, "a"), card(2, null), card(3, "a"))), Section("More", emptyList(), listOf(card(4, "b"), card(5, "c"), card(6, "d"))))
        assertEquals(listOf("a", "b", "c"), ExploreLook.covers(page))
        assertTrue(ExploreLook.covers(emptyList()).isEmpty())
    }

    @Test fun entryInkReadsOnEveryTint() {
        val tints = listOf(null, Color.Black, Color.White, Color.Red, Color(0xFF3355AA), Color(0xFFE0C040), Color(0xFF808080), Color(0xFF204020))
        for (c in listOf(Light2, Dark2)) for (base in listOf(c.surface, c.raised)) for (t in tints) {
            val f = EntryLook.fill(base, t, c)
            assertTrue("dark=${c.dark} base=$base tint=$t", EntryLook.inkContrast(f, c) >= EntryLook.MIN_CONTRAST)
        }
    }

    @Test fun entryCountLines() {
        assertEquals("No liked songs yet", com.wetune.ui2.LibraryGrid.likedLine(0))
        assertEquals("1,204 songs", com.wetune.ui2.LibraryGrid.likedLine(1204))
        assertEquals("Nothing downloaded yet", com.wetune.ui2.LibraryGrid.downloadsLine(0, 0))
        assertEquals("86 songs · 412 MB", com.wetune.ui2.LibraryGrid.downloadsLine(86, 412L shl 20))
        assertEquals("Nothing played yet", com.wetune.ui2.LibraryGrid.historyLine(0, 0))
        assertEquals("1 song", com.wetune.ui2.LibraryGrid.historyLine(1, 0))
        assertEquals("14 songs · 6 opened", com.wetune.ui2.LibraryGrid.historyLine(14, 6))
        assertEquals("2 opened", com.wetune.ui2.LibraryGrid.historyLine(0, 2))
    }
}
