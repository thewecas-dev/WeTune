package com.wetune

import com.wetune.ui2.np.groundHides
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RoomGroundTest {
    @Test fun songsBackgroundsStopOnlyOnceTheGroundCoversThem() {
        assertTrue(groundHides(wide = false, away = 1f, immersive = 0f))
        assertFalse(groundHides(wide = false, away = 0.99f, immersive = 0f)) // still fading in over them
        assertFalse(groundHides(wide = false, away = 1f, immersive = 0.01f)) // the ground gives way to the full-screen Canvas
        assertFalse(groundHides(wide = true, away = 1f, immersive = 0f)) // sideways there is no such ground
    }

    /** The open pages follow the still cover, a Canvas or not: only the resting page's inks are the video's, and only under it lies its ground. */
    @Test fun onlyTheRestingPageWearsTheCanvas() {
        val room = File("src/main/java/com/wetune/ui2/np/NowPlayingRoom2.kt").readText()
        assertTrue("still?.takeIf { ui.mode == Room2.Mode.Rest }" in room)
        assertTrue("rows and buttons read the frost tint as they're composed: never the drifting colour", "fieldRef[0] = remember { { field.value } }" in room)
        assertEquals(1, Regex("live\\.field\\(\\)\\?\\.let \\{ drawRect\\(").findAll(room).count())
    }

    /** Every cover has a haze, only a chosen Melt its picture: the other backgrounds pay nothing for it (2026-12-30). */
    @Test fun meltIsMadeOnlyWhereChosen() {
        val made = File("src/main/java").walk().filter { it.extension == "kt" }.flatMap { it.readLines() }.map(String::trim).filter { Regex("MeltMath\\.clouds\\(|Melts\\.(make|load)\\(").containsMatchIn(it) }.toList()
        assertEquals(made.toString(), 5, made.size) // the maker, the page, the playing song's (the room closed too), what is prepared ahead, and the backdrop itself
        assertTrue(made.toString(), made.count { "if (Melts.on)" in it || "if (melts)" in it || "if (melts && " in it } == 3)
    }

    /** Lyrics, Queue and Audio, and with Cover colour the resting page too (sideways, the Square cover, a song without one), stand on one colour from top to foot: the mesh brought a second one, a muddy patch at the upper right (olive on Starboy's red). */
    @Test fun theGroundIsOneColour() {
        val ui2 = File("src/main/java/com/wetune/ui2")
        val ground = File(ui2, "kit/BlurBackdrop.kt").readText().substringAfter("fun FieldBackdrop(").substringBefore("@Composable")
        assertTrue(ground, "?.field" in ground && !Regex("Mesh|\\bpal\\b|[gG]radient").containsMatchIn(ground))
        val room = File(ui2, "np/NowPlayingRoom2.kt").readLines()
        assertEquals("only Colour flow has the mesh", listOf(true), room.filter { "MeshBackdrop(" in it }.map { "bg == NpLook.Background.Flow" in it })
        assertEquals("at rest, upright under the open pages, under the lyrics' cover", 3, room.count { "FieldBackdrop(" in it })
    }
}
