package com.wetune.ui2

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Foundations · 4 Shape: corners follow the screen. The outer curve is the screen's own corner ([ScreenCorner]);
 * anything inside a shape takes its parent's corner minus the gap between them, never below 4. Covers are the
 * exception: they always take the sixth rule ([cover]), nested or not.
 * Capsules only for the tabs, the search circle and a screen's main Play.
 */
object Shape2 {
    val FLOOR = 4.dp
    val COVER_MAX = 24.dp

    /** Inner corner of a shape inset [gap] inside one with corner [outer]. */
    fun concentric(outer: Dp, gap: Dp): Dp = maxOf(outer - gap, FLOOR)

    /**
     * A cover: a sixth of its size, 4–24. Free-standing covers and tiles, and also small covers nested in glass, a row,
     * a card or a capsule (mini player, room bar, quick picks, sheet header): concentric would make those look round.
     */
    fun cover(size: Dp): Dp = (size / 6).coerceIn(FLOOR, COVER_MAX)

    /** A card or sheet at the gutter: the screen corner minus the gutter. */
    fun card(screen: Dp): Dp = concentric(screen, Space2.gutter)

    /**
     * Never a pill: a card's corner is at most a quarter of its shorter side (64 → 16, 88 → 22, 56 → 14), floor 4.
     * Big cards keep the concentric corner; only short ones are held down.
     */
    fun capped(corner: Dp, short: Dp): Dp = minOf(corner, maxOf(short / 4, FLOOR))

    /** A card at the gutter whose shorter side is [short]: concentric where it fits, else capped. */
    fun card(screen: Dp, short: Dp): Dp = capped(card(screen), short)

    /** The shape around an inner one, [gap] out: the pressed row wash is 8 around the 8 dp cover = 16. */
    fun around(inner: Dp, gap: Dp): Dp = inner + gap

    val CHIP = 8.dp // Blocks: chips; never a pill

    /**
     * The switch's track (2026-12-12, the user: it must follow Screen corner): a switch sits [Space2.m] inside a card at
     * the gutter, so its corner is the card's minus that, concentric, held to a capsule at [h] / 2; squarer screens give
     * a rounded rectangle. The knob nests [pad] inside it ([concentric]).
     */
    fun switchTrack(screen: Dp, h: Dp): Dp = minOf(h / 2, concentric(card(screen), Space2.m))
    fun switchKnob(screen: Dp, h: Dp, pad: Dp, knob: Dp): Dp = minOf(knob / 2, concentric(switchTrack(screen, h), pad))

    fun rounded(r: Dp) = RoundedCornerShape(r)
    val capsule = RoundedCornerShape(50)
}
