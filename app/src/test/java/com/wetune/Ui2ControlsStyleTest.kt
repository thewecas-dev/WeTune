package com.wetune

import com.wetune.ui2.BarGeometry
import com.wetune.ui2.kit.MINI_MAX
import com.wetune.ui2.np.NpControls
import com.wetune.ui2.np.NpControls.Style
import com.wetune.ui2.np.NpStyleLook
import com.wetune.ui2.np.RoomGeo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Ui2ControlsStyleTest {
    private val w = 469f // the test phone's column (501 − 2 × 16)

    @Test fun styleKeysMapAndUnknownIsCentred() {
        assertEquals(Style.Capsule, NpControls.style("capsule"))
        assertEquals(Style.Split, NpControls.style("split"))
        assertEquals(Style.Centred, NpControls.style("centred"))
        assertEquals(Style.Wide, NpControls.style("wide"))
        assertEquals(Style.Centred, NpControls.style("whatever"))
    }

    @Test fun centredDockMatchesTheOldC3Row() {
        // three 48s, 16 apart, 4 in from a 184 capsule centred in the row
        val restX = (w - 184f) / 2
        for (i in 0..2) assertEquals(restX + 4f + i * 64f, NpControls.rest(Style.Centred, w, i).x, 0.001f)
        assertEquals(restX to 184f, NpControls.capsule(Style.Centred, w).let { it.first to it.second })
    }

    @Test fun capsuleDockFillsTheRow() {
        val l = NpControls.rest(Style.Capsule, w, 0); val a = NpControls.rest(Style.Capsule, w, 1); val q = NpControls.rest(Style.Capsule, w, 2)
        assertEquals(0f, l.x, 0f)
        assertEquals(w, q.x + q.w, 0.001f)
        assertEquals(NpControls.SIDE, a.w, 0f)
        assertEquals(l.w, q.w, 0.001f)
        assertEquals(l.x + l.w + NpControls.GAP, a.x, 0.001f)
    }

    @Test fun wideDockIsThreeEqualNamedPills() {
        val cells = (0..2).map { NpControls.rest(Style.Wide, w, it) }
        assertEquals(0f, cells[0].x, 0f); assertEquals(w, cells[2].x + cells[2].w, 0.01f)
        for (c in cells) { assertEquals(cells[0].w, c.w, 0f); assertEquals(NpControls.SIDE, c.h, 0f) }
        assertEquals(NpControls.DockFit(NpControls.SIDE, NpControls.GAP, true), NpControls.dockFit(Style.Wide, w, 0.9f))
        assertTrue(w - 2 * NpControls.wideSide(w) - 2 * NpControls.GAP > 2 * NpControls.wideSide(w)) // Play: more than twice the buttons beside it
    }

    @Test fun splitDockLeavesThePrevNextEnds() {
        val prev = NpControls.splitEnds(w, 0); val next = NpControls.splitEnds(w, 1)
        val l = NpControls.rest(Style.Split, w, 0); val q = NpControls.rest(Style.Split, w, 2)
        assertEquals(prev.x + prev.w + NpControls.GAP, l.x, 0.001f)
        assertEquals(next.x - NpControls.GAP, q.x + q.w, 0.001f)
        assertEquals(w, next.x + next.w, 0.001f)
    }

    @Test fun openBarIsLyricsMiniPlayerQueue() {
        for (w in listOf(328f, 361f, 448f, 469f, 548f, 808f, 1200f)) {
            val b = NpControls.openBar(w)
            assertFalse(b.twoRow); assertEquals(BarGeometry.CIRCLE, b.h, 0f)
            assertTrue(b.lyrics.w == b.lyrics.h && b.queue.w == b.lyrics.w && b.queue.h == b.lyrics.h) // equal circles
            assertEquals(b.lyrics.x + b.lyrics.w + BarGeometry.GAP, b.mini.x, 0.01f); assertEquals(b.mini.x + b.mini.w + BarGeometry.GAP, b.queue.x, 0.01f)
            assertEquals(b.lyrics.x, w - b.queue.x - b.queue.w, 0.01f) // centred
            assertEquals(minOf(w - 128f, MINI_MAX.value), b.mini.w, 0.01f) // all the room they leave, to the most
            assertEquals(minOf(w, MINI_MAX.value), NpControls.fullMini(w).w, 0f)
        }
        val narrow = NpControls.openBar(288f) // no room for the title beside them: over them
        assertTrue(narrow.twoRow); assertEquals(288f, narrow.mini.w, 0f); assertEquals(narrow.lyrics.w, narrow.queue.w, 0f)
        assertEquals(BarGeometry.HEIGHT, narrow.h, 0f); assertEquals(288f, narrow.queue.x + narrow.queue.w, 0.01f)
    }

    @Test fun scrubFollowsTheDragAndHolds() {
        assertEquals(0.75f, NpControls.scrub(0.5f, 100f, 400f), 0.0001f)
        assertEquals(1f, NpControls.scrub(0.9f, 400f, 400f), 0f)
        assertEquals(0f, NpControls.scrub(0.1f, -400f, 400f), 0f)
        assertEquals(0.3f, NpControls.scrub(0.3f, 50f, 0f), 0f)
    }

    @Test fun timeReadsPlayedOverLength() = assertEquals("2:00 / 2:41", NpControls.time(120_000, 161_000))

    // ---- Capsule / Split: full pills, independent of the screen corner (2026-12-14, the user) ----

    @Test fun capsuleAndSplitArePillsWhateverTheCorner() {
        for (h in listOf(NpControls.SMALL, NpControls.SIDE, NpControls.ROW, NpControls.SPLIT_ROW, RoomGeo.DOCK)) assertEquals(h / 2, NpControls.pill(h), 0f)
        assertEquals(NpControls.PLAY / 2, NpControls.play(), 0f) // the white Play: a circle
        // Centred still follows the screen corner
        assertNotEquals(NpControls.corner(20f, NpControls.ROW), NpControls.corner(60f, NpControls.ROW))
    }

    // ---- let them breathe: full sizes, never shrunk ----

    @Test fun controlsKeepFullSizes() {
        assertTrue(NpControls.SIDE >= NpControls.MIN_TARGET && RoomGeo.DOCK >= NpControls.MIN_TARGET)
        assertEquals(NpControls.SIDE, NpControls.PLAY, 0f) // Capsule's white Play, in line with the buttons round it
        assertTrue(NpControls.SPLIT_ROW >= NpControls.MIN_TARGET) // Split's Play circle and its seek capsule
        assertEquals(72f, NpControls.ROW, 0f); assertEquals(64f, NpControls.SPLIT_ROW, 0f) // the seek capsules, slim (2026-12-17)
        // what the seek capsule holds keeps room round it at every font size: at 1.3 in the row as it is, then the row grows
        for (st in listOf(Style.Capsule, Style.Split)) for (under in listOf(12f, com.wetune.ui2.Type2.caption.lineHeight.value)) {
            val text = NpStyleLook.seekText(com.wetune.ui2.Type2.row.lineHeight.value, under)
            assertEquals(NpControls.row(st, 0f), NpControls.row(st, text * 1.3f), 0f)
            assertTrue(NpControls.row(st, text * 2f) >= text * 2f + 16f)
        }
        assertTrue(NpControls.GAP >= 12f) // between buttons
        for (st in Style.entries) assertTrue(NpStyleLook.ctlGap(st) >= 16f) // between rows
        // the dock row's slots keep the gap at the test phone's width
        val a = NpControls.rest(Style.Split, w, 0); val b = NpControls.rest(Style.Split, w, 1)
        assertEquals(NpControls.GAP, b.x - (a.x + a.w), 0.001f)
    }

    // ---- one Look mapping for every style ----

    @Test fun lookSettingsMapForEveryStyle() {
        assertTrue(NpStyleLook.fills("thick")); for (k in listOf("thin", "wave", "waves")) assertFalse(NpStyleLook.fills(k)) // Thick fills Capsule's and Split's pill
        // Midnight: neutral frost; the others keep the cover tint
        assertTrue(NpStyleLook.neutralFrost(com.wetune.ui2.np.NpLook.Background.Black))
        for (b in com.wetune.ui2.np.NpLook.Background.entries - com.wetune.ui2.np.NpLook.Background.Black) assertFalse(NpStyleLook.neutralFrost(b))
    }
}
