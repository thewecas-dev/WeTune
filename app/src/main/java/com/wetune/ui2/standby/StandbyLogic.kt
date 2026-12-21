package com.wetune.ui2.standby

import androidx.compose.ui.graphics.Color
import com.wetune.standbyStyleMigration

/** The four Standby looks (board JLBidt4jjs442c5qg27zUT), read from the saved `aod_style` so everyone keeps their choice. Pure, so it's tested. */
enum class StandbyLook {
    Record, DiscRising, Tiles, Poster;

    companion object {
        /** `aod_style` → look; old cut looks first go to the nearest kept one ([standbyStyleMigration]). */
        fun of(aodStyle: String): StandbyLook = when (standbyStyleMigration(aodStyle)) {
            "disc_rising" -> DiscRising
            "tiles" -> Tiles
            "poster" -> Poster
            else -> Record
        }
    }
}

/**
 * The board's tint recipe: pure black behind, only the elements take the cover colour. [accent]: clock, sung line,
 * progress and ring; [title]: the song, 40% accent on white; [soft]: artist, date, times (accent at 70%);
 * [track]: progress tracks (20%); [outline]: tile outlines (24%).
 */
data class StandbyInk(val accent: Color) {
    val title = Color(0.6f + 0.4f * accent.red, 0.6f + 0.4f * accent.green, 0.6f + 0.4f * accent.blue) // mixed in sRGB, as the board
    val soft = accent.copy(alpha = 0.7f)
    val track = accent.copy(alpha = 0.2f)
    val outline = accent.copy(alpha = 0.24f)

    companion object {
        /** Bright grey: a colourless cover, and Low power (the screen dims to 8%, so the greys stay light). */
        val GREY = Color.hsl(0f, 0f, 0.8f)

        /** From the cover's dominant colour ([com.wetune.ui.CoverTone]); null, grey-ish or [low] → greys. Accent = Foundations' dark accent (hsl h, 60%, 70%). */
        fun of(argb: Int?, low: Boolean): StandbyInk {
            if (argb == null || low || com.wetune.ui2.Accent2.greyish(argb)) return StandbyInk(GREY)
            return StandbyInk(Color.hsl(com.wetune.ui2.Accent2.hue(argb), 0.6f, 0.7f)) // the board's own: softer than the room's ink, it stays lit for hours
        }
    }
}

/**
 * What each look stacks, top to bottom. A part switched off (clock, sung line) is left out, so the rest close up and the
 * centred stack re-centres. Wide (landscape) lists only the text column: the art sits beside it.
 */
object StandbyPlan {
    enum class Part { Clock, Art, Song, Lyric }
    enum class Tile { Cover, Clock, Song, Lyric }

    fun parts(look: StandbyLook, wide: Boolean, clock: Boolean, lyric: Boolean): List<Part> = buildList {
        if (clock) add(Part.Clock)
        if (!wide && look != StandbyLook.Tiles) add(Part.Art)
        add(Part.Song)
        if (lyric) add(Part.Lyric)
    }

    /** The gap (dp) between two parts that follow each other: 32 between blocks, 24 song → sung line; Poster 24 (wide 16). */
    fun gap(look: StandbyLook, wide: Boolean, a: Part, b: Part): Int = when {
        look == StandbyLook.Poster -> if (wide) 16 else 24
        a == Part.Song && b == Part.Lyric -> 24
        wide -> 24
        else -> 32
    }

    /**
     * Tiles' rows. Portrait: cover + clock, then the song (with progress), then the sung line; clock off, the song takes
     * the clock's place beside the cover. Landscape: one row; the sung line goes inside the song tile.
     */
    fun tiles(wide: Boolean, clock: Boolean, lyric: Boolean): List<List<Tile>> = when {
        wide -> listOf(listOfNotNull(Tile.Cover, Tile.Clock.takeIf { clock }, Tile.Song))
        else -> buildList {
            add(listOf(Tile.Cover, if (clock) Tile.Clock else Tile.Song))
            if (clock) add(listOf(Tile.Song))
            if (lyric) add(listOf(Tile.Lyric))
        }
    }
}

/**
 * Standby's touches, no buttons: double-tap the left third = previous, middle = play / pause, right third = next;
 * hold anywhere = leave. A single tap does nothing (pockets, a stray touch). No triple tap.
 */
object StandbyGestures {
    enum class Act { Previous, PlayPause, Next, Exit }

    fun zone(x: Float, width: Int): Act = when {
        x < width / 3f -> Act.Previous
        x > width * 2f / 3f -> Act.Next
        else -> Act.PlayPause
    }

    /**
     * One press. [lastUpMs]: when the previous lone tap lifted (−1: none); [upMs] null = still held after [longMs].
     * Returns what to do and the new lastUp (−1 once something acted, so a third tap starts afresh).
     */
    fun press(lastUpMs: Long, downMs: Long, upMs: Long?, x: Float, width: Int, longMs: Long, doubleMs: Long): Pair<Act?, Long> = when {
        upMs == null || upMs - downMs >= longMs -> Act.Exit to -1L
        lastUpMs >= 0 && downMs - lastUpMs in 0..doubleMs -> zone(x, width) to -1L
        else -> null to upMs
    }
}

/** "1:05" from ms. */
internal fun standbyTime(ms: Long) = "%d:%02d".format(ms / 60_000, ms / 1000 % 60)
