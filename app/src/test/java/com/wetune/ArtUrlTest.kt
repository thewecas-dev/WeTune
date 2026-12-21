package com.wetune

import com.wetune.youtube.artFor
import com.wetune.youtube.artTries
import com.wetune.youtube.hiRes
import com.wetune.youtube.isVideoArt
import com.wetune.youtube.smallerYtimg
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtUrlTest {
    private val frame = "https://i.ytimg.com/vi/V9PVRfjEBTI/hqdefault.jpg?sqp=-oaymwEXCNACELwBSFryq4qpAwkIARUAAIhCGAE=&rs=AOn4CLA"
    private val cover = "https://lh3.googleusercontent.com/abc=w120-h120-l90-rj"

    @Test fun videoFrameGoesToTheLargestSize() = assertEquals("https://i.ytimg.com/vi/V9PVRfjEBTI/maxresdefault.jpg", hiRes(frame))

    @Test fun coverGoesTo1200() = assertEquals("https://lh3.googleusercontent.com/abc=w1200-h1200-l90-rj", hiRes(cover))

    @Test fun missingSizesStepDown() {
        val max = hiRes(frame)!!
        val hq720 = smallerYtimg(max)!!
        assertTrue(hq720.endsWith("/hq720.jpg"))
        val sd = smallerYtimg(hq720)!!
        assertTrue(sd.endsWith("/sddefault.jpg"))
        assertTrue(smallerYtimg(sd)!!.endsWith("/hqdefault.jpg"))
        assertNull(smallerYtimg(smallerYtimg(sd)!!))
        assertNull(smallerYtimg(cover))
    }

    @Test fun otherSourcesUpgrade() {
        assertEquals("https://yt3.ggpht.com/x=s1200-c-k-c0x00ffffff-no-rj", hiRes("https://yt3.ggpht.com/x=s88-c-k-c0x00ffffff-no-rj"))
        assertEquals("https://c.saavncdn.com/123/Song-English-2020-500x500.jpg", hiRes("https://c.saavncdn.com/123/Song-English-2020-150x150.jpg"))
        assertEquals("https://h/rest/getCoverArt?u=a&id=7&size=1200", hiRes("https://h/rest/getCoverArt?u=a&id=7&size=500"))
        assertEquals("content://media/external/audio/albumart/5", hiRes("content://media/external/audio/albumart/5"))
        // "=w120-h120" outside Google's hosts isn't a size to rewrite
        assertEquals("https://example.com/a=w120-h120", hiRes("https://example.com/a=w120-h120"))
    }

    @Test fun theSmallCopyIsNeverTheWholeCover() {
        assertEquals("https://lh3.googleusercontent.com/abc=w180-h180-l90-rj", com.wetune.youtube.tinyArt(cover))
        assertEquals("https://i.ytimg.com/vi/V9PVRfjEBTI/mqdefault.jpg", com.wetune.youtube.tinyArt(frame))
        assertEquals("https://c.saavncdn.com/123/Song-150x150.jpg", com.wetune.youtube.tinyArt("https://c.saavncdn.com/123/Song-500x500.jpg"))
        assertEquals("content://art/5", com.wetune.youtube.tinyArt("content://art/5"))
        assertNull(com.wetune.youtube.tinyArt("https://example.com/cover.jpg")) // one size only: not fetched early
    }

    @Test fun onlyBigPicturesUpgrade() {
        assertEquals(cover, artFor(cover, 104, 104)) // mini player
        assertEquals(cover, artFor(cover, 0, 0)) // size unknown
        assertEquals("https://lh3.googleusercontent.com/abc=w1200-h1200-l90-rj", artFor(cover, 970, 970))
    }

    @Test fun triesStepDownThenTheOriginal() {
        val max = hiRes(frame)!!
        val tries = artTries(max, frame)
        assertEquals(listOf("maxresdefault", "hq720", "sddefault", "hqdefault"), tries.dropLast(1).map { it.substringAfterLast('/').substringBefore('.') })
        assertEquals(frame, tries.last())
        assertEquals(tries.drop(1), artTries(max, frame) { it == max }) // a known miss is skipped
        assertEquals(listOf(cover), artTries(cover, cover))
    }

    @Test fun onlyYtimgIsVideoArt() {
        assertTrue(isVideoArt(frame))
        assertTrue(isVideoArt("https://i9.ytimg.com/vi_webp/abc/mqdefault.webp"))
        assertEquals("https://i.ytimg.com/vi/abc/maxresdefault.jpg", hiRes("https://i9.ytimg.com/vi_webp/abc/mqdefault.webp"))
        assertFalse(isVideoArt(cover))
        assertFalse(isVideoArt(null))
        assertNull(hiRes(null))
    }
}
