package com.wetune

import com.wetune.sources.Card
import com.wetune.sources.Track
import com.wetune.youtube.ROW
import com.wetune.youtube.YouTube
import com.wetune.youtube.items
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDateTime

/** "Go to album", then a song: no cover (2026-12-27, the user, "Befikre"). The answers are shaped as YouTube Music's were that day. */
class AlbumCoverTest {
    @get:Rule val dir = TemporaryFolder()
    private val cover = "https://yt3.googleusercontent.com/viaCZ=w544-h544-l90-rj"
    private fun thumb(url: String) = """{"musicThumbnailRenderer":{"thumbnail":{"thumbnails":[{"url":"${url.replace("w544-h544", "w60-h60")}"},{"url":"$url"}]}}}"""
    // an album's row carries no picture at all
    private fun row(id: String, thumb: String = "") = """{"musicResponsiveListItemRenderer":{$thumb"playlistItemData":{"videoId":"$id"},
        "flexColumns":[{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Song $id"}]}}}]}}"""
    private fun album(vararg rows: String) = JSONObject("""{"contents":[{"musicResponsiveHeaderRenderer":{"straplineThumbnail":${thumb("https://yt3/artist=w544-h544")},
        "title":{"runs":[{"text":"Befikre"}]},"thumbnail":${thumb(cover)}}},{"musicShelfRenderer":{"contents":[${rows.joinToString()}]}}]}""")
    private fun page(card: Card, root: JSONObject) = YouTube.pageOf(card, root, items(root, setOf(ROW)).tracks)
    private val link = Card("MPREb_OR079RtPnIU", "Befikre", "Album", null) // as pageLinks makes it: Go to album knows no cover

    @Test fun anAlbumOpenedFromASongGivesItsSongsItsCover() {
        val p = page(link, album(row("a"), row("b")))
        assertEquals(listOf(cover, cover), p.tracks.map { it.art })
        assertEquals(cover, p.art) // not the artist's photo beside the title
    }

    @Test fun aRowsOwnPictureAndTheCardsStillWin() {
        assertEquals(listOf("https://yt3/own=w544-h544", "https://card"), page(link.copy(art = "https://card"), album(row("a", "\"thumbnail\":${thumb("https://yt3/own=w544-h544")},"), row("b"))).tracks.map { it.art })
    }

    @Test fun songsKeptBareGetTheirCover() {
        val arts = YouTube.artsOf(JSONObject("""{"queueDatas":[{"content":{"playlistPanelVideoRenderer":{"videoId":"a","title":{"runs":[{"text":"A"}]},"thumbnail":{"thumbnails":[{"url":"$cover"}]}}}},
            {"content":{"playlistPanelVideoRenderer":{"videoId":"b","title":{"runs":[{"text":"B"}]}}}}]}"""))
        assertEquals(mapOf("a" to cover), arts)
        fun t(id: String, art: String? = null, source: String = "yt") = Track(source, id, id, "", art = art)
        assertEquals(listOf("a", "b"), bareRefs(listOf(t("a"), t("a"), t("b"), t("c", "https://c"), t("d", source = "local"))))
        assertEquals(cover, withArt(t("a"), arts).art)
        assertNull(withArt(t("b"), arts).art)
        assertEquals("https://own", withArt(t("a", "https://own"), arts).art)
        assertNull(withArt(t("a", source = "local"), arts).art)
    }

    @Test fun thePlayLogsSongsGetTheirCoverAndKeepTheirPlays() {
        fun all() = PlayBook(dir.root).between(LocalDateTime.MIN, LocalDateTime.MAX)
        fun play(b: PlayBook, id: String, art: String?, at: Long) = b.save(Listen(Track("yt", id, "Song $id", "Artist", art = art), at, 0, 60_000, 0, 200_000, "video"), PlayBook.State.DONE)
        PlayBook(dir.root).run { play(this, "a", null, 1_000_000); play(this, "b", "https://b", 2_000_000); play(this, "a", null, 3_000_000) }
        val was = all()
        val bare = PlayBook(dir.root).bare()
        assertEquals(listOf("yt:a"), bare.map { it.track.id })
        PlayBook(dir.root).add(bare.map { it.copy(track = it.track.copy(art = cover)) })
        assertEquals(was.map { if (it.track.ref == "a") it.copy(track = it.track.copy(art = cover)) else it }, all())
        assertEquals(emptyList<Listen>(), PlayBook(dir.root).bare())
    }
}
