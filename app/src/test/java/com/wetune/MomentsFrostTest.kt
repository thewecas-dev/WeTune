package com.wetune

import com.wetune.ui2.moments.FrostBlur
import org.junit.Assert.assertEquals
import org.junit.Test

/** Moments' frost over a playing Canvas: the blur radius at the grab's 1/8 scale. */
class MomentsFrostTest {
    @Test fun radiusFollowsTheNavbarBlurAtAnEighth() {
        assertEquals(2, FrostBlur.radius(16f * 2.16f)) // 16 dp at density 345: ~35 px → ~4 px at 1/8, halved for 3 passes
        assertEquals(1, FrostBlur.radius(1f)) // never no blur
        assertEquals(8, FrostBlur.radius(10_000f)) // capped
    }
}
