package com.wetune

import com.wetune.sources.Card
import com.wetune.sources.Track
import com.wetune.youtube.sections
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class SpeedDialTest {
    private fun item(title: String, nav: String) =
        """{"musicTwoRowItemRenderer":{"title":{"runs":[{"text":"$title"}]},"subtitle":{"runs":[{"text":"Song"}]},"navigationEndpoint":$nav}}"""

    @Test fun gridShelfKeepsSongsAndCardsInOrder() {
        val song = item("Netru Ponavai", """{"watchEndpoint":{"videoId":"v1"}}""")
        val album = item("Devara", """{"browseEndpoint":{"browseId":"MPREb_1"}}""")
        val song2 = item("Sooseki", """{"watchEndpoint":{"videoId":"v2"}}""")
        val root = JSONObject("""{"contents":[{"gridRenderer":{"header":{"gridHeaderRenderer":{"title":{"runs":[{"text":"Speed dial"}]}}},"items":[$song,$album,$song2]}}]}""")
        val s = sections(root).single()
        assertEquals("Speed dial", s.title)
        assertEquals(listOf("Netru Ponavai", "Devara", "Sooseki"), s.ordered.map { if (it is Track) it.title else (it as Card).title })
    }
}
