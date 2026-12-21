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

    private fun near(a: Color, b: Color) = abs(a.red - b.red) < 0.01f && abs(a.green - b.green) < 0.01f && abs(a.blue - b.blue) < 0.01f

    @Test fun inkFollowsTheBoardRecipe() {
        val leo = StandbyInk.of(0xFFB23E34.toInt(), low = false) // Leo's red
        assertTrue("accent ${leo.accent}", near(leo.accent, Color(0xFFE08C85)))
        assertTrue("title ${leo.title}", near(leo.title, Color(243, 209, 206)))
        assertEquals(0.7f, leo.soft.alpha, 0.005f)
        assertEquals(0.2f, leo.track.alpha, 0.005f)
        assertEquals(0.24f, leo.outline.alpha, 0.005f)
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
}
