package com.wetune

import com.wetune.ui2.DownloadLine
import org.junit.Assert.assertEquals
import org.junit.Test

/** 2026-12-11 feedback: the Download card on album and playlist pages. */
class Ui2DownloadCardTest {
    @Test fun downloadCardSaysWhatIsOnThePhone() {
        assertEquals("Download" to "Nothing to download yet", DownloadLine.of(0, 0, false, "0 B"))
        assertEquals("Download" to "12 songs for offline listening", DownloadLine.of(12, 0, false, "0 B"))
        assertEquals("Downloading" to "3 of 12 songs", DownloadLine.of(12, 3, true, "9 MB"))
        assertEquals("Download" to "3 of 12 songs on this phone", DownloadLine.of(12, 3, false, "9 MB"))
        assertEquals("Downloaded · 1 song · 4 MB" to "Plays offline", DownloadLine.of(1, 1, false, "4 MB"))
    }
}
