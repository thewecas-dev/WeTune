package com.wetune

import com.wetune.ui2.moments.CARD_P
import com.wetune.ui2.moments.JankMath
import com.wetune.ui2.moments.Kind
import com.wetune.ui2.moments.MomentsGeo
import com.wetune.ui2.moments.CardFade
import com.wetune.ui2.moments.CARD_MAX
import com.wetune.ui2.moments.CARD_RATIO
import com.wetune.ui2.moments.NewTag
import com.wetune.ui2.moments.OVER_VIDEO_ALPHA
import com.wetune.ui2.moments.VIEWER_P
import com.wetune.ui2.moments.VideoCap
import com.wetune.ui2.moments.video
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2026-12-14: the Moments cards (Carousel only since 2026-12-15) and their foot fade, and the cheap video path (no frost over video, capped size, jank counter). */
class Ui2MomentsLayoutTest {
    @Test fun videoMomentsGetPlainPanes() {
        assertTrue(Kind.Canvas.video()); assertTrue(Kind.Video.video())
        assertFalse(Kind.Lyric.video()); assertFalse(Kind.Cover.video()); assertFalse((null as Kind?).video())
        assertEquals(0.35f, OVER_VIDEO_ALPHA, 0.001f)
    }

    @Test fun videoCapKeepsTheShortSide() {
        assertEquals(854, VideoCap.side(CARD_P)) // 854×480 and portrait 480×854 in, 720p out
        assertEquals(1280, VideoCap.side(VIEWER_P)) // 1280×720 and portrait 720×1280 in, 1080p out
        assertTrue(CARD_P <= 480 && VIEWER_P <= 720)
    }

    @Test fun jankIsAMissedFrame() {
        val b = JankMath.budgetNs(60f)
        assertEquals(16_666_666L, b)
        assertFalse(JankMath.janky(b, b))
        assertFalse(JankMath.janky(b * 3 / 2, b))
        assertTrue(JankMath.janky(b * 2, b))
    }

    @Test fun carouselPeeksTheNextCard() {
        val w = 480f // the board's phone
        assertEquals(336f, MomentsGeo.cardW(w), 0.01f) // 70 %
        assertEquals(448f, MomentsGeo.cardH(336f), 0.01f) // 3:4
        val peek = w - MomentsGeo.START - MomentsGeo.cardW(w) - MomentsGeo.GAP
        assertTrue(peek > 100f) // the next card shows
        assertEquals(12f, MomentsGeo.GAP, 0f); assertEquals(16f, MomentsGeo.START, 0f)
    }

    @Test fun footTextReadsOnAnyCover() {
        // the test phone (501 × 1113): the card, its fade and where the foot's text starts in it
        val h = minOf(MomentsGeo.cardH(MomentsGeo.cardW(501f)), 1113f * CARD_MAX)
        val fade = h * CardFade.FRACTION
        val textTop = 1f - (MomentsGeo.PAD + MomentsGeo.ROW) / fade // the foot's row, from the card's foot up
        assertTrue(textTop in 0f..1f)
        // white text over the scrim on a pure white cover (the worst case), sRGB compositing
        for (t in listOf(textTop, (textTop + 1f) / 2, 1f)) {
            val v = 1f - CardFade.alphaAt(t)
            val lum = Math.pow((v + 0.055) / 1.055, 2.4)
            assertTrue("contrast at $t", 1.05 / (lum + 0.05) >= 4.5)
        }
        assertEquals(0f, CardFade.alphaAt(0f), 0f) // fades to none at its top
        assertTrue(CardFade.alphaAt(1f) > CardFade.alphaAt(0.5f)) // strongest at the foot
        assertEquals(0.75f, CardFade.alphaAt(1f), 0.001f) // ~75 % black at the foot, no blur (2026-12-15, the user)
        // eased: it rises, never drops, and the dithered gradient's stops follow it
        for (k in 1 until CardFade.POS.size) assertTrue(CardFade.alphaAt(CardFade.POS[k]) >= CardFade.alphaAt(CardFade.POS[k - 1]))
        assertTrue(CardFade.alphaAt(0.05f) < 0.02f) // no hard edge at its top
        assertEquals(0, CardFade.COLORS.first()); assertEquals(Math.round(0.75f * 255) shl 24, CardFade.COLORS.last())
        assertEquals(4f / 3f, CARD_RATIO, 0f)
    }

    @Test fun footButtonsAreSmall() {
        // 2026-12-15, the user: Play and Like 40 circles, 20 icons; Mute a 32 circle in the top-right, 16 icon, 12 in; all 48 to touch
        assertEquals(40f, MomentsGeo.BTN, 0f); assertEquals(20f, MomentsGeo.BTN_ICON, 0f)
        assertEquals(32f, MomentsGeo.MUTE, 0f); assertEquals(16f, MomentsGeo.MUTE_ICON, 0f); assertEquals(12f, MomentsGeo.MUTE_INSET, 0f)
        assertEquals(48f, MomentsGeo.ROW, 0f)
        assertTrue(MomentsGeo.MUTE < MomentsGeo.BTN && MomentsGeo.MUTE_ICON < MomentsGeo.BTN_ICON)
        assertTrue(MomentsGeo.PAD >= 16f)
    }

    @Test fun momentsNeverOutsizeTheMiniPlayer() {
        // 2026-12-15, the user: every font and icon in Moments the mini player's size or smaller
        val mini = com.wetune.ui2.MiniSizes
        assertTrue(MomentsGeo.THUMB <= mini.COVER.value)
        assertTrue(MomentsGeo.BTN_ICON <= mini.ICON.value && MomentsGeo.MUTE_ICON < MomentsGeo.BTN_ICON)
        assertTrue(MomentsGeo.BTN <= mini.BUTTON.value && MomentsGeo.ROW <= mini.BUTTON.value && MomentsGeo.MUTE < MomentsGeo.BTN)
        assertTrue(NewTag.TEXT.fontSize.value <= mini.ARTIST.fontSize.value && NewTag.TEXT.lineHeight.value <= mini.ARTIST.lineHeight.value) // the "New" tag
        assertTrue(com.wetune.ui2.moments.WHO.value <= mini.COVER.value) // the viewer's avatar
        assertTrue(com.wetune.ui2.kit.Ctl.CIRCLE.value <= mini.BUTTON.value) // the viewer's Close
        assertTrue(com.wetune.ui2.kit.Ctl.SMALL.value <= mini.ICON.value) // its glyph and the bar's cells (IconButton2's default)
    }

    @Test fun newTagStaysForTheVisitThenGoes() {
        assertTrue(NewTag.shows(was = false, seen = false, visiting = false)) // a peek not seen yet
        assertTrue(NewTag.shows(was = true, seen = true, visiting = true)) // seen while looked at: kept
        assertFalse(NewTag.shows(was = true, seen = true, visiting = false)) // left, or the viewer opened
        assertFalse(NewTag.shows(was = false, seen = true, visiting = true)) // back on a seen one: none
        assertTrue(NewTag.shows(was = true, seen = false, visiting = false)) // swiped past before it counted: still new
    }

    @Test fun newTagReadsOnAWhiteCover() {
        val v = 1.0 - NewTag.FILL
        val lum = Math.pow((v + 0.055) / 1.055, 2.4)
        assertTrue(1.05 / (lum + 0.05) >= 4.5)
    }

    @Test fun footCirclesSitBesideTheTitle() {
        // MomentFoot in the card: the cover, the title block (weight 1, GAP each side), then Play and Like in their 48 touch cells
        val w = MomentsGeo.cardW(501f) - 2 * MomentsGeo.PAD
        val title = w - MomentsGeo.THUMB - 2 * MomentsGeo.ROW - 2 * MomentsGeo.GAP
        assertTrue(title >= 100f) // room for a title on the test phone
        assertEquals(40f, MomentsGeo.THUMB, 0f)
        assertEquals(12f, MomentsGeo.GAP, 0f)
    }

    @Test fun viewerBarIsTheCompactNavbar() {
        // MomentBar: the compact row (two icon cells, the mini player, the circle) at the navbar's sizes
        val bar = com.wetune.ui2.BarGeometry.at(469f, 0f, compact = true, tabs = 2)
        assertEquals(com.wetune.ui2.BarGeometry.compactTabs(2), bar.tabs.w, 0f)
        assertEquals(bar.tabs.w + com.wetune.ui2.BarGeometry.GAP, bar.mini.x, 0f)
        assertEquals(469f - com.wetune.ui2.BarGeometry.CIRCLE, bar.search.x, 0f)
        assertEquals(com.wetune.ui2.BarGeometry.CIRCLE, bar.mini.h, 0f)
    }
}
