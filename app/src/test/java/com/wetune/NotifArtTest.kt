package com.wetune

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** The notification's cover is never blank: the picture if it comes in time, else the placeholder. Retries themselves: [ArtRetryTest]. */
class NotifArtTest {
    @Test fun thePictureWhenItLoads() = runBlocking { assertEquals("art", coverOrPlaceholder(1_000, { "art" }) { "ph" }) }
    @Test fun thePlaceholderWhenItsGone() = runBlocking { assertEquals("ph", coverOrPlaceholder<String>(1_000, { null }) { "ph" }) }
    @Test fun thePlaceholderWhenTriesRunPastTheWait() = runBlocking { assertEquals("ph", coverOrPlaceholder(50, { delay(5_000); "art" }) { "ph" }) }
    @Test fun aLaterTryInTimeStillCounts() = runBlocking {
        var goes = 0
        assertEquals("art", coverOrPlaceholder(1_000, { while (++goes < 3) delay(10); "art" }) { "ph" })
    }
}
