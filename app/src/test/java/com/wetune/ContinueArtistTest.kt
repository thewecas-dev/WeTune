package com.wetune

import com.wetune.sources.Card
import com.wetune.sources.Track
import com.wetune.ui2.lineOf
import com.wetune.youtube.items
import com.wetune.youtube.sections
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/** Home's Continue: every song shows who it's by (the user, 2026-12-24: "doesn't show artist name sometimes"). */
class ContinueArtistTest {
    private val fixtures = listOf(
        "/home/mood_workout.json", "/search/all_arijit_singh.json", "/search/all_birds_of_a_feather.json", "/search/charts_in.json",
        "/search/explore_in.json", "/search/moods_in.json", "/search/songs_birds_of_a_feather.json", "/podcast/podcasts_in.json",
        "/podcast/show.json", "/artist/arijit_singh.json",
    )

    /** Only where YouTube itself sends no name: "Song • 3:59" rows under an artist's own top result, episodes on their own show's page. */
    @Test fun everySongInTheRealFixturesHasAnArtistUnlessYouTubeSendsNone() {
        val missing = fixtures.flatMap { f ->
            items(JSONObject(javaClass.getResource(f)!!.readText())).tracks.filter { it.artist.isBlank() }.map { "$f: ${it.title.take(20)}" }
        }
        assertEquals(listOf("/search/all_arijit_singh.json: Jaan Nisaar (Arijit)", "/search/all_arijit_singh.json: Aasan Nahin Yahan",
            "/podcast/show.json: Super Cyclone Emerge", "/podcast/show.json: Army Officer's Jammu"), missing)
    }

    private fun run(text: String, page: String? = null, id: String = "UCx") =
        if (page == null) """{"text":"$text"}"""
        else """{"text":"$text","navigationEndpoint":{"browseEndpoint":{"browseId":"$id","browseEndpointContextSupportedConfigs":{"browseEndpointContextMusicConfig":{"pageType":"$page"}}}}}"""

    private fun tile(title: String, vid: String, vararg sub: String) =
        """{"musicTwoRowItemRenderer":{"title":{"runs":[{"text":"$title"}]},"subtitle":{"runs":[${sub.joinToString(",")}]},"navigationEndpoint":{"watchEndpoint":{"videoId":"$vid"}}}}"""

    @Test fun speedDialTilesTakeTheLinkedArtistOrTheVideosChannel() {
        val song = tile("Chuttamalle", "v1", run("Song"), run(" • "), run("Shilpa Rao", "MUSIC_PAGE_TYPE_ARTIST"), run(" • "), run("Devara", "MUSIC_PAGE_TYPE_ALBUM", "MPREb_1"))
        val video = tile("Hukum (Official Video)", "v2", run("Video"), run(" • "), run("Sun TV", "MUSIC_PAGE_TYPE_USER_CHANNEL"), run(" • "), run("120M views"))
        val plain = tile("Naatu Naatu", "v3", run("Rahul Sipligunj, Kaala Bhairava"))
        val root = JSONObject("""{"contents":[{"gridRenderer":{"header":{"gridHeaderRenderer":{"title":{"runs":[{"text":"Speed dial"}]}}},"items":[$song,$video,$plain]}}]}""")
        assertEquals(listOf("Shilpa Rao", "Sun TV", "Rahul Sipligunj, Kaala Bhairava"), sections(root).single().tracks.map { it.artist })
    }

    @Test fun theLineUnderATitleIsNeverEmpty() {
        assertEquals("A & B", lineOf(Track("yt", "1", "t", "A, B")))
        assertEquals("Devara", lineOf(Track("yt", "1", "t", "", album = "Devara")))
        assertEquals("1.2M views", lineOf(Track("yt", "1", "t", "", views = "1.2M views")))
        assertEquals("Song", lineOf(Track("yt", "1", "t", "")))
        assertEquals("Album · Anirudh", lineOf(Card("MPREb_1", "Jailer", "Album • Anirudh", null)))
        assertEquals("Album", lineOf(Card("MPREb_1", "Jailer", "", null)))
        assertEquals("Mix", lineOf(Card("VLRDTMAK5uy_x", "My Supermix", "", null)))
        assertEquals("Playlist", lineOf(Card("VLPLx", "Liked", "", null)))
    }

    @Test fun anOldSaveWithoutAnArtistTakesItFromHistory() {
        val old = Track("yt", "v1", "Hukum", "")
        val known = Track("yt", "v1", "Hukum", "Anirudh Ravichander")
        val picks = rankPicks(listOf(PlayStats.Entry(old, 5, 0)), listOf(known), emptyList(), now = 0)
        assertEquals("Anirudh Ravichander", picks.single().artist)
        assertEquals("Anirudh Ravichander", withArtist(known, old).artist) // a known artist is never blanked
    }
}
