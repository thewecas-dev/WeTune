package com.wetune

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.ui.unit.IntSize
import com.wetune.ui2.statusScrim
import com.wetune.ui2.washTop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageWashTest {
    private fun item(i: Int, off: Int, size: Int) = object : LazyListItemInfo {
        override val index = i; override val key: Any = i; override val offset = off; override val size = size
    }
    private fun info(vararg items: LazyListItemInfo, gap: Int = 0, pad: Int = 0) = object : LazyListLayoutInfo {
        override val visibleItemsInfo = items.toList()
        override val viewportStartOffset = -pad
        override val viewportEndOffset = 1000
        override val totalItemsCount = 20
        override val viewportSize = IntSize(500, 1000)
        override val orientation = Orientation.Vertical
        override val reverseLayout = false
        override val beforeContentPadding = pad
        override val afterContentPadding = 0
        override val mainAxisItemSpacing = gap
    }

    @Test fun followsThePageTop() {
        val seen = HashMap<Int, Int>()
        assertEquals(0f, washTop(info(item(0, 0, 100), item(1, 100, 300)), seen, 360f))
        assertEquals(-40f, washTop(info(item(0, -40, 100), item(1, 60, 300)), seen, 360f))
        // item 0 gone: worked back from item 1 through its remembered size and the gap
        assertEquals(-130f, washTop(info(item(1, -20, 300), gap = 10), seen, 360f))
    }

    @Test fun neverDetachesNorSticks() {
        assertEquals(0f, washTop(info(item(0, 30, 100)), HashMap(), 360f)) // pulled down: stays at the top
        assertEquals(-360f, washTop(info(item(5, 0, 100)), HashMap(), 360f)) // unknown items above: away
        assertEquals(0f, washTop(info(), HashMap(), 360f)) // no list: as before
        // at rest under the status bar (the list padded by its height): the wash starts at the screen top, as in 1.5.0
        assertEquals(0f, washTop(info(item(0, 0, 100), item(1, 100, 300), pad = 80), HashMap(), 360f))
    }

    @Test fun statusBarBareAtTheTop() {
        assertFalse(statusScrim(0, 0)) // every page at its top: its own wash or photo under the status bar, no strip over it
        assertTrue(statusScrim(0, 1))
        assertTrue(statusScrim(3, 0))
    }
}
