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

    @Test fun realSpeedDialWinsOverListenAgainAndKeepsAStatedLength() {
        val song = """{"musicTwoRowItemRenderer":{"title":{"runs":[{"text":"A"}]},"subtitle":{"runs":[{"text":"Song • X • 3:05"}]},"navigationEndpoint":{"watchEndpoint":{"videoId":"v1"}}}}"""
        val root = JSONObject("""{"contents":[
            {"musicCarouselShelfRenderer":{"header":{"musicCarouselShelfBasicHeaderRenderer":{"title":{"runs":[{"text":"Listen again"}]}}},"contents":[$song]}},
            {"gridRenderer":{"header":{"gridHeaderRenderer":{"title":{"runs":[{"text":"Speed dial"}]}}},"items":[$song]}}]}""")
        val all = sections(root)
        assertEquals("Speed dial", com.wetune.ui.speedDialOf(all)?.title)
        assertEquals("Listen again", com.wetune.ui.speedDialOf(all.take(1))?.title)
        assertEquals(185_000L, (all[1].ordered.single() as Track).durationMs)
    }

    @Test fun mixTileThatPlaysStraightAwayIsKeptAsAPlaylistCard() {
        val mix = item("My Supermix", """{"watchPlaylistEndpoint":{"playlistId":"RDTMAK5uy_x"}}""")
        val root = JSONObject("""{"contents":[{"gridRenderer":{"header":{"gridHeaderRenderer":{"title":{"runs":[{"text":"Speed dial"}]}}},"items":[$mix]}}]}""")
        assertEquals("VLRDTMAK5uy_x", (sections(root).single().ordered.single() as Card).browseId)
    }

    @Test fun tilesWithOnlyAnOverlayOrThumbnailLinkOrAnotherRendererKeepTheirPlace() {
        val song = item("Ez-Ez", """{"watchEndpoint":{"videoId":"v1"}}""")
        // no top-level link: only the overlay's play button (a song) and the thumbnail's link (a playlist)
        val overlayOnly = """{"musicTwoRowItemRenderer":{"title":{"runs":[{"text":"Jailer 2 Theme"}]},"subtitle":{"runs":[{"text":"Song • A • 2:41"}]},
            "thumbnailOverlay":{"musicItemThumbnailOverlayRenderer":{"content":{"musicPlayButtonRenderer":{"playNavigationEndpoint":{"watchEndpoint":{"videoId":"v2"}}}}}}}}"""
        val thumbOnly = """{"musicTwoRowItemRenderer":{"title":{"runs":[{"text":"2026 Recap"}]},
            "thumbnailRenderer":{"musicThumbnailRenderer":{"navigationEndpoint":{"browseEndpoint":{"browseId":"VLPLrecap"}}}}}}"""
        // a renderer the parser doesn't know by name
        val other = """{"musicSomeNewTileRenderer":{"title":{"runs":[{"text":"Replay Mix"}]},"navigationEndpoint":{"watchPlaylistEndpoint":{"playlistId":"RDTMAK5uy_r"}}}}"""
        val root = JSONObject("""{"contents":[{"gridRenderer":{"header":{"gridHeaderRenderer":{"title":{"runs":[{"text":"Speed dial"}]}}},"items":[$song,$overlayOnly,$thumbOnly,$other,$song]}}]}""")
        val s = sections(root).single()
        assertEquals(listOf("Ez-Ez", "Jailer 2 Theme", "2026 Recap", "Replay Mix"), s.ordered.map { if (it is Track) it.title else (it as Card).title })
        assertEquals(161_000L, (s.ordered[1] as Track).durationMs)
        assertEquals("VLPLrecap", (s.ordered[2] as Card).browseId)
        assertEquals("VLRDTMAK5uy_r", (s.ordered[3] as Card).browseId)
    }

    @Test fun everyTileShowsInPagesOfSixInOrder() {
        val pages = com.wetune.ui.dialPages((1..14).toList())
        assertEquals(listOf(6, 6, 2), pages.map { it.size })
        assertEquals((1..14).toList(), pages.flatten())
    }

    @Test fun shelfOfOnlyAnotherRendererIsStillASection() {
        val other = """{"musicSomeNewTileRenderer":{"title":{"runs":[{"text":"A"}]},"navigationEndpoint":{"watchEndpoint":{"videoId":"v1"}}}}"""
        val root = JSONObject("""{"contents":[{"gridRenderer":{"header":{"gridHeaderRenderer":{"title":{"runs":[{"text":"Speed dial"}]}}},"items":[$other]}}]}""")
        assertEquals("A", sections(root).single().tracks.single().title)
    }
}
