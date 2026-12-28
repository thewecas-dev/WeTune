package com.wetune.ui2.standby

import androidx.compose.ui.graphics.Color
import com.wetune.standbyStyleMigration
import com.wetune.ui2.Accent2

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
 * Pure black behind, only the elements take the cover's hue, in fixed tones ([com.wetune.ui2.Accent2.of]). [accent]: clock,
 * progress and ring; [title]: the song; [soft]: artist, date, times (accent at 70%);
 * [track]: progress tracks (20%); [outline]: tile outlines (24%).
 */
data class StandbyInk(val accent: Color, val title: Color) {
    val soft = accent.copy(alpha = 0.7f)
    val track = accent.copy(alpha = 0.2f)
    val outline = accent.copy(alpha = 0.24f)

    /** The sung line's: the title's, softer, never as bright or as full as it (2026-12-28, the user); [hue]: Lyrics colour's own (Main colour, Accent colour), at the title's strength. */
    fun line(hue: Float?): Color = Accent2.softer(hue?.let { Accent2.of(it, Accent2.Role.Ink) } ?: title, LINE)

    companion object {
        private const val LINE = 0.8f

        /** Bright grey: a colourless cover, and Low power (the screen dims to 8%, so the greys stay light). */
        val GREY = Color.hsl(0f, 0f, 0.8f)
        val TITLE_GREY = Color.hsl(0f, 0f, 0.92f)

        /** From the cover's dominant colour ([com.wetune.ui.CoverTone]); null, grey-ish or [low] → greys. */
        fun of(argb: Int?, low: Boolean): StandbyInk {
            if (argb == null || low || Accent2.greyish(argb)) return StandbyInk(GREY, TITLE_GREY)
            return Accent2.hue(argb).let { StandbyInk(Accent2.of(it, Accent2.Role.Standby), Accent2.of(it, Accent2.Role.Ink)) }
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

    /** The board's frame (480 × 1067 dp, the test phone at 0.96); every look is laid out in it. */
    const val FRAME_W = 480
    const val FRAME_H = 1067

    /** The frame's scale on a [w] × [h] dp screen: it fits whole (turned for landscape), so nothing in it leaves the screen. */
    fun fit(w: Float, h: Float): Float {
        val wide = w > h
        return minOf(w / (if (wide) FRAME_H else FRAME_W), h / (if (wide) FRAME_W else FRAME_H))
    }

    /** Disc rising: the share of the disc's height shown above its progress line (the user, 2026-12-24: at least half). */
    const val DISC_SHOWN = 0.6f

    /** Disc rising turns once every this many seconds while playing (a calm record, not 33⅓ rpm; 2026-12-28, the user: 10 felt too fast) until the song's tempo is known ([discTurnS]). */
    const val DISC_TURN_S = 20f

    /**
     * Seconds per turn for a song at [bpm] (null: not known yet → [DISC_TURN_S]): a whole power-of-two number of beats
     * (32 beats = 8 bars, …), the one nearest [DISC_TURN_S], so a turn always lasts ~14–28 s. Twice or half the tempo gives the
     * same turn, so a halftime / double-time misreading never shows.
     */
    fun discTurnS(bpm: Float?): Float {
        if (bpm == null || bpm <= 0f) return DISC_TURN_S
        val beat = 60f / bpm
        val n = Math.round(kotlin.math.log2(DISC_TURN_S / beat)).coerceIn(2, 8) // 4 … 256 beats
        return beat * (1 shl n)
    }

    /** Whether the disc turns:playing, and not Low power, battery saver or the system's Remove animations. */
    fun discTurns(playing: Boolean, low: Boolean, saver: Boolean, reduced: Boolean) = playing && !low && !saver && !reduced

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
