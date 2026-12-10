package com.wetune

import com.wetune.ui.player.NowPlaying.Panel
import com.wetune.ui.player.Pages
import com.wetune.ui.player.Pages.BackStep
import com.wetune.ui.player.Parallax
import org.junit.Assert.assertEquals
import org.junit.Test

class PagesTest {
    @Test fun backGoesTrayThenPageThenNowPlaying() {
        assertEquals(BackStep.Tray, Pages.backStep(tray = true, page = 1f, panel = Panel.None))
        assertEquals(BackStep.Page, Pages.backStep(tray = false, page = 1f, panel = Panel.None))
        assertEquals(BackStep.Page, Pages.backStep(tray = false, page = 0.4f, panel = Panel.None)) // mid-move
        assertEquals(BackStep.Close, Pages.backStep(tray = false, page = 0f, panel = Panel.None))
        assertEquals(BackStep.Close, Pages.backStep(tray = true, page = 0f, panel = Panel.None)) // a stale tray with no page
        assertEquals(BackStep.Panel, Pages.backStep(tray = false, page = 0f, panel = Panel.Queue)) // sideways
    }

    @Test fun pageIndexFollowsTabOrder() {
        // Lyrics, Audio, Queue: the bar's tabs, the pager and Now Playing's buttons all in this order
        assertEquals(listOf(0, 1, 2), listOf(Panel.Lyrics, Panel.Audio, Panel.Queue).map(Pages::pageOf))
        assertEquals(listOf("Lyrics", "Audio", "Queue"), Pages.LABELS)
        assertEquals(Panel.Queue, Pages.panelOf(2))
        assertEquals(Panel.Lyrics, Pages.panelOf(-1))
        assertEquals(Panel.Queue, Pages.panelOf(7))
        for (i in 0..2) assertEquals(i, Pages.pageOf(Pages.panelOf(i)))
    }

    @Test fun pageMirrorsTheMiniPlayer() {
        // a page coming up is Now Playing closing to a lid at the top: its effective progress falls as the page rises
        assertEquals(1f, Parallax.shared(1f, 0f), 0f)
        assertEquals(0.5f, Parallax.shared(1f, 0.5f), 0f)
        assertEquals(0f, Parallax.shared(1f, 1f), 0f)
        // so Now Playing's own parts are gone by 45 % of the page, as by 55 % open toward the mini player
        assertEquals(0f, Parallax.fadeIn(Parallax.shared(1f, 0.45f)), 0f)
        assertEquals(1f, Parallax.fadeIn(Parallax.shared(1f, 0f)), 0f)
    }

    @Test fun timingTable() {
        assertEquals(0f, Parallax.lidParts(0.9f), 0f) // the page's lid takes over only in the last 10 %…
        assertEquals(1f, Parallax.lidParts(1f), 0f)
        assertEquals(0f, Parallax.lidButton(0.6f), 0f) // …its config button from 60 %, as the mini player's navbar button
        assertEquals(0.5f, Parallax.lidButton(0.8f), 0.001f)
        assertEquals(0f, Parallax.content(0.3f), 0f)
        assertEquals(24f, Parallax.contentRise(0.2f), 0f)
        assertEquals(0f, Parallax.contentRise(1f), 0f)
    }
}
