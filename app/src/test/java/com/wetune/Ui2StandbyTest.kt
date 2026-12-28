package com.wetune

import androidx.compose.ui.graphics.Color
import com.wetune.ui2.Nav2
import com.wetune.ui2.standby.Standby2
import com.wetune.ui2.standby.StandbyGestures
import com.wetune.ui2.standby.StandbyGestures.Act
import com.wetune.ui2.standby.StandbyInk
import com.wetune.ui2.standby.StandbyLook
import com.wetune.ui2.standby.StandbyPlan
import com.wetune.ui2.standby.StandbyPlan.Part
import com.wetune.ui2.standby.StandbyPlan.Tile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class Ui2StandbyTest {
    // ---- look mapping ----

    @Test fun savedStylesKeepTheirLook() {
        assertEquals(StandbyLook.Record, StandbyLook.of("record"))
        assertEquals(StandbyLook.DiscRising, StandbyLook.of("disc_rising"))
        assertEquals(StandbyLook.Tiles, StandbyLook.of("tiles"))
        assertEquals(StandbyLook.Poster, StandbyLook.of("poster"))
    }

    @Test fun oldCutStylesGoThroughTheMigration() {
        assertEquals(StandbyLook.Record, StandbyLook.of("disc"))
        assertEquals(StandbyLook.Tiles, StandbyLook.of("frame"))
        assertEquals(StandbyLook.Poster, StandbyLook.of("lyric"))
        assertEquals(StandbyLook.Record, StandbyLook.of("centred")) // the dropped 5th look never existed as a value
        assertEquals(StandbyLook.Record, StandbyLook.of(""))
    }

    // ---- gestures ----

    private val w = 900
    private fun press(last: Long, down: Long, up: Long?, x: Float) = StandbyGestures.press(last, down, up, x, w, 400, 300)

    @Test fun singleTapDoesNothingButRemembersItsLift() {
        assertEquals(null to 1080L, press(-1, 1000, 1080, 450f))
    }

    @Test fun doubleTapActsByThirdOfTheSecondTap() {
        assertEquals(Act.Previous to -1L, press(1080, 1200, 1260, 100f))
        assertEquals(Act.PlayPause to -1L, press(1080, 1200, 1260, 450f))
        assertEquals(Act.Next to -1L, press(1080, 1200, 1260, 800f))
    }

    @Test fun secondTapTooLateIsANewFirstTap() {
        assertEquals(null to 1500L, press(1080, 1400, 1500, 450f))
    }

    @Test fun holdingExitsWhetherStillDownOrLiftedLate() {
        assertEquals(Act.Exit to -1L, press(-1, 1000, null, 450f))
        assertEquals(Act.Exit to -1L, press(-1, 1000, 1400, 450f))
        // a hold right after a tap still leaves, it isn't read as the second tap
        assertEquals(Act.Exit to -1L, press(1080, 1200, null, 100f))
    }

    @Test fun aThirdTapStartsAfresh() {
        val (_, last) = press(1080, 1200, 1260, 450f) // the double acted
        assertEquals(null to 1400L, press(last, 1340, 1400, 450f))
    }

    @Test fun zonesAreThirds() {
        assertEquals(Act.Previous, StandbyGestures.zone(299f, w))
        assertEquals(Act.PlayPause, StandbyGestures.zone(300f, w))
        assertEquals(Act.PlayPause, StandbyGestures.zone(600f, w))
        assertEquals(Act.Next, StandbyGestures.zone(601f, w))
    }

    // ---- layout: what's off takes no room ----

    @Test fun portraitStacksCloseUp() {
        assertEquals(listOf(Part.Clock, Part.Art, Part.Song, Part.Lyric), StandbyPlan.parts(StandbyLook.Record, false, clock = true, lyric = true))
        assertEquals(listOf(Part.Art, Part.Song), StandbyPlan.parts(StandbyLook.Record, false, clock = false, lyric = false))
        assertEquals(listOf(Part.Art, Part.Song, Part.Lyric), StandbyPlan.parts(StandbyLook.Poster, false, clock = false, lyric = true))
        assertEquals(listOf(Part.Clock, Part.Art, Part.Song), StandbyPlan.parts(StandbyLook.DiscRising, false, clock = true, lyric = false))
    }

    @Test fun wideListsOnlyTheTextColumn() {
        assertEquals(listOf(Part.Clock, Part.Song, Part.Lyric), StandbyPlan.parts(StandbyLook.Record, true, clock = true, lyric = true))
        assertEquals(listOf(Part.Song), StandbyPlan.parts(StandbyLook.DiscRising, true, clock = false, lyric = false))
    }

    @Test fun gapsFollowTheBoard() {
        assertEquals(32, StandbyPlan.gap(StandbyLook.Record, false, Part.Clock, Part.Art))
        assertEquals(24, StandbyPlan.gap(StandbyLook.Record, false, Part.Song, Part.Lyric))
        assertEquals(24, StandbyPlan.gap(StandbyLook.DiscRising, true, Part.Clock, Part.Song))
        assertEquals(24, StandbyPlan.gap(StandbyLook.Poster, false, Part.Clock, Part.Art))
        assertEquals(16, StandbyPlan.gap(StandbyLook.Poster, true, Part.Song, Part.Lyric))
    }

    @Test fun tilesCloseUp() {
        assertEquals(listOf(listOf(Tile.Cover, Tile.Clock), listOf(Tile.Song), listOf(Tile.Lyric)), StandbyPlan.tiles(false, clock = true, lyric = true))
        assertEquals(listOf(listOf(Tile.Cover, Tile.Song)), StandbyPlan.tiles(false, clock = false, lyric = false))
        assertEquals(listOf(listOf(Tile.Cover, Tile.Song), listOf(Tile.Lyric)), StandbyPlan.tiles(false, clock = false, lyric = true))
        assertEquals(listOf(listOf(Tile.Cover, Tile.Clock, Tile.Song)), StandbyPlan.tiles(true, clock = true, lyric = true))
        assertEquals(listOf(listOf(Tile.Cover, Tile.Song)), StandbyPlan.tiles(true, clock = false, lyric = true))
    }

    // ---- tint ----

    @Test fun inkIsTheCoversHueInFixedTones() {
        val leo = StandbyInk.of(0xFFB23E34.toInt(), low = false) // Leo's red
        val hue = com.wetune.ui2.Accent2.hue(0xFFB23E34.toInt())
        assertEquals(com.wetune.ui2.Accent2.of(hue, com.wetune.ui2.Accent2.Role.Standby), leo.accent)
        assertEquals(com.wetune.ui2.Accent2.of(hue, com.wetune.ui2.Accent2.Role.Ink), leo.title)
        assertEquals(0.7f, leo.soft.alpha, 0.005f)
        assertEquals(0.2f, leo.track.alpha, 0.005f)
        assertEquals(0.24f, leo.outline.alpha, 0.005f)
    }

    /** The title leads: the sung line under it is smaller, dimmer and no fuller, whatever the cover and Lyrics colour (2026-12-28, the user), and its English still reads. */
    @Test fun theSungLineStaysUnderTheTitle() {
        val black = androidx.compose.ui.graphics.Color.Black
        fun seen(c: androidx.compose.ui.graphics.Color) = com.wetune.ui.contrast(androidx.compose.ui.graphics.Color(c.red * c.alpha, c.green * c.alpha, c.blue * c.alpha), black)
        fun full(c: androidx.compose.ui.graphics.Color) = listOf(c.red, c.green, c.blue).let { (it.max() - it.min()) * c.alpha }
        for (hue in 0 until 360 step 15) {
            val ink = StandbyInk(StandbyInk.GREY, com.wetune.ui2.Accent2.of(hue.toFloat(), com.wetune.ui2.Accent2.Role.Ink))
            for (own in listOf(null, 0f, 45f, 120f, 210f, 300f)) {
                val line = ink.line(own)
                assertTrue("$hue $own", seen(line) < seen(ink.title) * 0.8f)
                assertTrue("$hue $own", full(line) < full(own?.let { com.wetune.ui2.Accent2.of(it, com.wetune.ui2.Accent2.Role.Ink) } ?: ink.title))
                assertTrue("$hue $own", seen(com.wetune.ui2.Accent2.softer(line)) > 4.5f)
            }
        }
        assertTrue(com.wetune.ui2.np.NpLine.fontSize.value < com.wetune.ui2.Type2.title.fontSize.value)
    }

    @Test fun greysForColourlessCoversAndLowPower() {
        assertEquals(StandbyInk.GREY, StandbyInk.of(0xFF808080.toInt(), low = false).accent)
        assertEquals(StandbyInk.GREY, StandbyInk.of(0xFFB23E34.toInt(), low = true).accent)
        assertEquals(StandbyInk.GREY, StandbyInk.of(null, low = false).accent)
    }

    @Test fun timeFormat() {
        assertEquals("1:24", com.wetune.ui2.standby.standbyTime(84_500))
    }

    // ---- the song menu's row ----

    @Test fun onlyThePlayingSongsMenuHasStandby() {
        assertTrue(Standby2.inMenu("yt:a", "yt:a"))
        assertFalse(Standby2.inMenu("yt:b", "yt:a"))
        assertFalse(Standby2.inMenu("yt:a", null))
    }

    @Test fun theSheetClosesAndTheRoomOpensBeforeStandby() {
        val nav = Nav2()
        nav.sheets.show {}
        val steps = mutableListOf<String>()
        Standby2.enterFrom(
            close = { assertFalse(Standby2.on); nav.sheets.hide(); steps += "close" },
            openRoom = { assertFalse(Standby2.on); steps += "room" },
        )
        assertEquals(listOf("close", "room"), steps)
        assertTrue(Standby2.on)
        Standby2.exit()
        nav.back()
        assertFalse(nav.sheets.isOpen) // leaving Standby, or Back after it, never brings the menu back
    }

    // ---- Disc rising ----

    @Test fun discRisingShowsAtLeastHalfTheDiscOnEveryScreen() {
        assertTrue(StandbyPlan.DISC_SHOWN >= 0.5f)
        // the whole frame (the disc inside it) stays on screen: test phone, small, landscape, tablet
        for ((w, h) in listOf(501f to 1113f, 360f to 640f, 1113f to 501f, 800f to 1280f, 1280f to 800f)) {
            val k = StandbyPlan.fit(w, h)
            val (fw, fh) = if (w > h) StandbyPlan.FRAME_H to StandbyPlan.FRAME_W else StandbyPlan.FRAME_W to StandbyPlan.FRAME_H
            assertTrue("$w x $h", fw * k <= w + 0.01f && fh * k <= h + 0.01f)
            assertTrue("$w x $h fills one side", abs(fw * k - w) < 0.01f || abs(fh * k - h) < 0.01f)
        }
    }

    @Test fun discTurnsOnlyWhilePlayingAndNeverInLowPowerSaverOrReducedMotion() {
        assertTrue(StandbyPlan.discTurns(playing = true, low = false, saver = false, reduced = false))
        assertFalse(StandbyPlan.discTurns(playing = false, low = false, saver = false, reduced = false))
        assertFalse(StandbyPlan.discTurns(playing = true, low = true, saver = false, reduced = false))
        assertFalse(StandbyPlan.discTurns(playing = true, low = false, saver = true, reduced = false))
        assertFalse(StandbyPlan.discTurns(playing = true, low = false, saver = false, reduced = true))
        assertTrue(StandbyPlan.DISC_TURN_S in 16f..24f) // calm, far slower than a record
    }
}
