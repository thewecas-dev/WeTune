package com.wetune

import com.wetune.ui.RailRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RailRuleTest {
    private val fold = 140f // 48 dp

    /** Runs scroll steps (consumed, available) from an open rail; returns whether it ends folded. */
    private fun run(vararg steps: Pair<Float, Float>): Boolean {
        var folded = false; var down = 0f
        for ((c, a) in steps) { val r = RailRule.step(folded, down, c, a, fold); folded = r.first; down = r.second }
        return folded
    }

    @Test fun scrollingDownPastTheThresholdFolds() {
        assertFalse(run(-100f to 0f)) // not yet
        assertTrue(run(-100f to 0f, -50f to 0f)) // 150 px down in a row
        assertTrue(run(-200f to 0f))
    }

    @Test fun anUpwardScrollResetsTheCount() {
        assertFalse(run(-100f to 0f, 3f to 0f, -100f to 0f))
    }

    @Test fun scrollingUpOrPullingAtTheTopUnfolds() {
        assertFalse(run(-200f to 0f, 10f to 0f)) // up past 6 px
        assertTrue(run(-200f to 0f, 5f to 0f)) // a twitch keeps it folded
        assertFalse(run(-200f to 0f, 0f to 20f)) // at the top, pulled further
    }

    @Test fun reachingTheEndKeepsItFolded() {
        assertTrue(run(-200f to 0f, 0f to -40f)) // overscroll at the end: nothing consumed, available downward
    }

    @Test fun theButtonToggles() {
        assertFalse(RailRule.tap(true))
        assertTrue(RailRule.tap(false))
    }

    @Test fun theButtonShowsAnArrowOnlyWhileTheRailIsOut() {
        assertTrue(RailRule.showsArrow(folded = false)) // expanded: a down arrow collapses it
        assertFalse(RailRule.showsArrow(folded = true)) // collapsed: the current tab's icon
        assertEquals(RailRule.showsArrow(false), !RailRule.showsArrow(RailRule.tap(false))) // a tap flips it
    }
}
