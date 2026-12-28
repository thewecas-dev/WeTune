package com.wetune

import com.wetune.sources.Card
import com.wetune.sources.Track
import com.wetune.ui2.ImportOrder
import com.wetune.ui2.ImportText
import com.wetune.youtube.InnerTube
import com.wetune.youtube.Sync
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.io.IOException

private const val ID = "37i9dQZF1DXcBWIGoYBM5M"

class SpotifyReadTest {
    private fun refused(f: () -> Unit): String { try { f() } catch (e: ImportError) { return e.message!! }; fail("not refused"); return "" }

    @Test fun findsOnlyRealPlaylistLinks() {
        val it = SpotifyLink.Playlist(ID)
        for (s in listOf(
            "https://open.spotify.com/playlist/$ID", "http://open.spotify.com/playlist/$ID?si=abc&pt=1", "open.spotify.com/playlist/$ID", "spotify:playlist:$ID",
            "https://open.spotify.com/intl-de/playlist/$ID#x", "https://open.spotify.com/user/someone/playlist/$ID", "https://open.spotify.com/embed/playlist/$ID",
            "Listen to this: https://OPEN.spotify.com/playlist/$ID?si=1 nice",
        )) assertEquals(s, it, SpotifyLink.find(s))
        assertEquals(SpotifyLink.Short("https://spotify.link/AbC123xyz"), SpotifyLink.find("https://spotify.link/AbC123xyz?x=1"))
        assertEquals(SpotifyLink.Other("album"), SpotifyLink.find("https://open.spotify.com/album/$ID"))
        for (s in listOf(
            "", "road trip", "https://evil.com/playlist/$ID", "https://open.spotify.com.evil.com/playlist/$ID", "https://open.spotify.com@evil.com/playlist/$ID",
            "https://evil.com/open.spotify.com/playlist/$ID", "https://open.spotify.com/playlist/short", "https://open.spotify.com/playlist/$ID/../../x$ID".replace("/$ID/", "/${ID}a/"),
            "https://notspotify.link/AbC123xyz", "https://spotify.link/../x",
        )) assertNull(s, SpotifyLink.find(s))
    }

    @Test fun readsASavedPage() {
        val html = javaClass.getResource("/spotify/embed.html")!!.readText()
        val l = SpotifyPage.parse(html)
        assertEquals("Today’s Top Hits", l.name)
        assertTrue(l.art!!.startsWith("https://i.scdn.co/"))
        assertEquals(4, l.songs.size); assertEquals(1, l.skipped); assertFalse(l.more)
        assertEquals(Wanted("BbY WOW", listOf("KAROL G", "Judeline", "rusowsky"), "", 225_834), l.songs[0])
    }

    private fun page(tracks: String, type: String = "playlist", art: String = "https://evil.com/a.jpg") =
        "<script id=\"__NEXT_DATA__\" type=\"application/json\">{\"props\":{\"pageProps\":{\"state\":{\"data\":{\"entity\":{\"type\":\"$type\",\"name\":\"A <b>\\nB\",\"coverArt\":{\"sources\":[{\"url\":\"$art\"}]},\"trackList\":[$tracks]}}}}}}</script>"

    @Test fun aHundredMayBeMoreAndABrokenPageSaysSo() {
        val t = (1..100).joinToString(",") { "{\"title\":\"S$it\",\"subtitle\":\"A\",\"duration\":1000}" }
        val l = SpotifyPage.parse(page(t))
        assertTrue(l.more); assertEquals("First 100 songs", ImportText.found(l))
        assertEquals("A b B", l.name); assertNull(l.art) // only Spotify's own pictures
        assertTrue("file" in refused { SpotifyPage.parse("<html>Are you a robot?</html>") })
        assertTrue("file" in refused { SpotifyPage.parse(page(t, type = "album")) })
        assertTrue("file" in refused { SpotifyPage.parse("<script id=\"__NEXT_DATA__\">{broken") })
        assertTrue("private" in refused { SpotifyPage.parse("<script id=\"__NEXT_DATA__\">{\"props\":{\"pageProps\":{\"status\":404}}}</script>") })
        assertTrue("empty" in refused { SpotifyPage.parse(page("")) })
    }

    private fun csv(s: String, name: String? = "road_trip.csv") = SpotifyFile.parse(name, s.toByteArray()).single()

    @Test fun readsExportifyCsv() {
        val l = csv("\uFEFFTrack URI,Track Name,Album Name,Artist Name(s),Duration (ms)\r\n" +
            "spotify:track:1,\"Hello, \"\"World\"\"\",\"Two\nLines\",\"A;B\",200000\r\n\r\n" +
            "spotify:track:2,Tum Hi Ho,Aashiqui 2,Mithoon;Arijit Singh,262000\r\nspotify:track:3,,X,Y,1\r\nshort,Only a title")
        assertEquals("Road trip", l.name)
        assertEquals(listOf(Wanted("Hello, \"World\"", listOf("A", "B"), "Two\nLines", 200_000), Wanted("Tum Hi Ho", listOf("Mithoon", "Arijit Singh"), "Aashiqui 2", 262_000), Wanted("Only a title", emptyList())), l.songs)
        assertEquals(1, l.skipped)
    }

    /** Exportify's file as it is today (exportify.js, 2026-12): BOM, ISRC, 25 columns, ";" between artists, \n lines; and the older kind. */
    @Test fun readsTodaysExportify() {
        val head = "Track URI,ISRC,Track Name,Album Name,Artist Name(s),Release Date,Duration (ms),Popularity,Explicit,Added By,Added At,Genres,Record Label,Danceability,Energy,Key,Loudness,Mode,Speechiness,Acousticness,Instrumentalness,Liveness,Valence,Tempo,Time Signature"
        fun row(i: Int, title: String, by: String) = "\"spotify:track:$i\",\"IN$i\",\"$title\",\"Album, $i\",\"$by\",\"2020-01-01\",\"${200_000 + i}\",\"50\",\"false\",\"me\",\"2024-01-01T00:00:00Z\",\"\",\"L\",0.5,0.5,1,-5,1,0.1,0.1,0,0.1,0.5,120,4"
        val l = csv("\uFEFF" + (listOf(head, row(1, "EARFQUAKE", "Tyler, The Creator"), row(2, "Say \"\"Hi\"\"", "A;B, C")) + (3..1200).map { row(it, "S$it", "X") }).joinToString("\n", postfix = "\n"), "My_Big_List.csv")
        assertEquals("My Big List", l.name); assertEquals(1200, l.songs.size); assertEquals(0, l.skipped); assertFalse(l.more)
        assertEquals(Wanted("EARFQUAKE", listOf("Tyler, The Creator"), "Album, 1", 200_001), l.songs[0])
        assertEquals(Wanted("Say \"Hi\"", listOf("A", "B, C"), "Album, 2", 200_002), l.songs[1])
        val old = csv("\"Track URI\",\"Track Name\",\"Artist URI(s)\",\"Artist Name(s)\",\"Album URI\",\"Album Name\",\"Track Duration (ms)\"\n\"u\",\"IFHY\",\"a\",\"Tyler\\, The Creator, Pharrell\",\"b\",\"Wolf\",\"319000\"")
        assertEquals(Wanted("IFHY", listOf("Tyler, The Creator", "Pharrell"), "Wolf", 319_000), old.songs.single())
    }

    @Test fun oddCsvs() {
        assertEquals("Naa Ready", csv("Artist Name;Track Name\nVijay;Naa Ready\n").songs[0].title) // no length, other separator and order
        assertEquals(listOf("A \"B", "C"), csv("Track Name,Artist Name\nA \"B,x\nC,y").songs.map { it.title }) // a quote inside a name
        assertEquals(2, csv("Track Name,Artist Name\n\"Never closed,x\nC,y").songs.size)
        assertEquals("Café", SpotifyFile.parse("a.csv", "Track Name\nCafé".toByteArray(charset("windows-1252"))).single().songs[0].title)
        assertEquals("కథ", SpotifyFile.parse("a.csv", byteArrayOf(-1, -2) + "Track Name\nకథ".toByteArray(Charsets.UTF_16LE)).single().songs[0].title)
        assertTrue("song names" in refused { csv("Artist,Album\nA,B") })
        assertTrue("no songs" in refused { csv("Track Name,Artist Name\n") })
        assertTrue("empty" in refused { csv("  ") })
        assertTrue("zip" in refused { SpotifyFile.parse("x.zip", byteArrayOf(0x50, 0x4b, 3, 4)) })
        assertEquals(5_000, csv("Track Name\n" + (1..5_010).joinToString("\n") { "S$it" }).let { assertTrue(it.more); it.songs.size })
    }

    @Test fun readsSpotifysOwnExport() {
        val ls = SpotifyFile.parse("Playlist1.json", """{"playlists":[
            {"name":"One","items":[{"track":{"trackName":"Hukum","artistName":"Anirudh Ravichander","albumName":"Jailer"},"episode":null,"localTrack":null},
              {"track":null,"episode":{"episodeName":"E"},"localTrack":null},
              {"track":null,"episode":null,"localTrack":{"uri":"spotify:local:Some+One:Alb:My%20Song:213"}}]},
            {"name":"Empty","items":[]},{"name":null,"items":[{"track":{"trackName":"X","artistName":null}}]}]}""".toByteArray())
        assertEquals(listOf("One", "Spotify playlist"), ls.map { it.name })
        assertEquals(listOf(Wanted("Hukum", listOf("Anirudh Ravichander"), "Jailer"), Wanted("My Song", listOf("Some One"), "Alb", 213_000)), ls[0].songs)
        assertEquals(1, ls[0].skipped)
        assertTrue("Playlist1" in refused { SpotifyFile.parse("a.json", "{\"tracks\":[]}".toByteArray()) })
        refused { SpotifyFile.parse("a.json", "{nope".toByteArray()) }
        refused { SpotifyFile.parse("a.json", "[1]".toByteArray()) }
    }

    @Test fun aFileTooBigIsRefused() { refused { SpotifyFile.bytes(object : java.io.InputStream() { override fun read() = 65; override fun read(b: ByteArray) = b.size }) } }
}

class SongMatchTest {
    private var n = 0
    private fun t(title: String, artist: String, len: Int, album: String = "") = Track("yt", "v${n++}", title, artist, album, durationMs = len * 1000L)
    private fun w(title: String, artist: String, len: Int, album: String = "") = Wanted(title, artist.split(", "), album, len * 1000L)
    private fun verdict(w: Wanted, vararg c: Track) = SongMatch.pick(w, c.toList())
    private val V = SongMatch.Verdict.entries.associateBy { it.name }

    @Test fun sureNeedsTitleArtistAndLength() {
        assertEquals(V["Sure"], verdict(w("Naatu Naatu (From \"RRR\")", "Rahul Sipligunj, Kaala Bhairava", 214), t("Naatu Naatu", "Rahul Sipligunj & Kaala Bhairava", 215, "RRR")).verdict)
        assertEquals(V["Sure"], verdict(w("Hukum - Thalaivar Alappara", "Anirudh Ravichander, Super Subu", 207), t("Hukum", "Anirudh Ravichander", 208)).verdict)
        assertEquals(V["Sure"], verdict(w("Let It Happen - 2020 Remaster", "Tame Impala", 467), t("Let It Happen", "Tame Impala", 467)).verdict)
        assertEquals(V["Sure"], verdict(w("Déjà Vu (feat. X)", "Beyoncé", 240), t("Deja Vu", "Beyonce", 241)).verdict)
        assertEquals(V["Name"], verdict(w("Blinding Lights", "The Weeknd", 0), t("Blinding Lights", "The Weeknd", 200)).verdict)
        assertEquals(V["Check"], verdict(w("Blinding Lights", "The Weeknd", 200), t("Blinding Lights", "Someone Else", 200)).verdict)
        assertEquals(V["Missing"], verdict(w("Blinding Lights", "The Weeknd", 200), t("Save Your Tears", "The Weeknd", 215)).verdict)
        assertEquals(V["Missing"], verdict(w("Blinding Lights", "The Weeknd", 200)).verdict)
        assertEquals("Found a shorter one, 4:16", verdict(w("Let It Happen", "Tame Impala", 467), t("Let It Happen", "Tame Impala", 256)).why)
    }

    @Test fun otherVersionsAreNeverSure() {
        val song = w("Kesariya", "Arijit Singh", 268)
        for (c in listOf(t("Kesariya (Live)", "Arijit Singh", 268), t("Kesariya", "Arijit Singh", 268, "Live in London"), t("Kesariya (Sped Up)", "Arijit Singh", 268), t("Kesariya Lo-Fi", "Arijit Singh", 268), t("Kesariya (Cover)", "Arijit Singh", 268), t("Kesariya", "Arijit Singh, Karaoke Masters", 268)))
            verdict(song, c).let { assertEquals(c.title, V["Check"], it.verdict); assertTrue(it.why, it.why.startsWith("Found another version")) }
        val real = t("Kesariya (From \"Brahmastra\")", "Pritam, Arijit Singh", 269)
        assertEquals(real.id, verdict(song, t("Kesariya (Live)", "Arijit Singh", 268), real).track!!.id)
        // the live one is right when that's what Spotify has
        assertEquals(V["Sure"], verdict(w("Fix You - Live", "Coldplay", 300), t("Fix You (Live)", "Coldplay", 301)).verdict)
        assertEquals("Couldn't find the live version", verdict(w("Fix You - Live", "Coldplay", 300), t("Fix You", "Coldplay", 300)).why)
    }

    @Test fun filmSongsInTheWrongLanguage() {
        val telugu = w("Dheevara (Telugu)", "Ramya Behara, Deepu", 223)
        verdict(telugu, t("Dheevara (Tamil)", "Ramya Behara, Deepu", 223)).let { assertEquals(V["Check"], it.verdict); assertEquals("May be the Tamil version", it.why) }
        val right = t("Dheevara (Telugu)", "Ramya Behara, Deepu", 223)
        verdict(telugu, t("Dheevara (Tamil)", "Ramya Behara, Deepu", 223), right).let { assertEquals(V["Sure"], it.verdict); assertEquals(right.id, it.track!!.id) }
        // Spotify doesn't say, and the same people sing both: the user's call
        val open = w("Dheevara", "Ramya Behara, Deepu", 223)
        verdict(open, t("Dheevara (Tamil)", "Ramya Behara, Deepu", 223), right).let { assertEquals(V["Check"], it.verdict); assertEquals(2, it.options.size) }
        // the singers tell the dubs apart; only the composer in common doesn't
        assertEquals(V["Sure"], verdict(w("Monica", "Anirudh Ravichander, Subhlashini", 215), t("Monica (Tamil)", "Anirudh Ravichander, Subhlashini", 215), t("Monica (Telugu)", "Anirudh Ravichander, Someone", 215)).verdict)
        assertEquals(V["Check"], verdict(w("Monica", "Anirudh Ravichander, Subhlashini", 215), t("Monica (Telugu)", "Anirudh Ravichander, Someone", 215)).verdict)
        // the language can sit in the album's name
        assertEquals(V["Check"], verdict(w("Naa Ready", "Anirudh Ravichander", 248, "Leo (Telugu)"), t("Naa Ready", "Anirudh Ravichander", 248, "Leo (Tamil)")).verdict)
    }

    @Test fun songsComeBeforeVideosAndSearchesStopWhenSure() {
        val song = t("Hukum", "Anirudh Ravichander", 207); val video = t("Hukum", "Anirudh Ravichander", 207)
        assertEquals(song.id, SongMatch.pick(w("Hukum", "Anirudh Ravichander", 207), listOf(song), listOf(video)).track!!.id)
        val asked = mutableListOf<String>()
        SongMatch.find(w("Hukum (feat. X)", "Anirudh Ravichander", 207)) { q, k -> asked += "$k:$q"; listOf(song) }
        assertEquals(listOf("songs:Hukum Anirudh Ravichander"), asked)
        asked.clear()
        assertEquals(V["Missing"], SongMatch.find(w("Hukum", "Anirudh Ravichander", 207, "Jailer")) { q, k -> asked += "$k:$q"; emptyList() }.verdict)
        assertEquals(listOf("songs:Hukum Anirudh Ravichander", "songs:Hukum Jailer", "videos:Hukum Anirudh Ravichander"), asked)
    }
}

class ImportsTest {
    private fun t(i: Int, len: Long = 200_000) = Track("yt", "id$i", "Song $i", "Artist", durationMs = len)
    private fun list(n: Int) = SpotifyList("Road trip", null, (1..n).map { Wanted("Song $it", listOf("Artist"), "", 200_000) })
    private fun until(what: String, f: () -> Boolean) { val end = System.currentTimeMillis() + 10_000; while (!f()) { if (System.currentTimeMillis() > end) fail(what); Thread.sleep(10) } }
    private fun num(q: String) = q.split(' ')[1].toInt()

    private fun start() { if (!started) { started = true; runCatching { Imports.start() } } else runBlocking { Imports.reload() } } // the network callback needs a phone
    private companion object { var started = false }
    private fun setUp(answer: (String) -> List<Track>): MutableList<List<String>> {
        val dir = File(System.getProperty("java.io.tmpdir"), "imports-${System.nanoTime()}").apply { mkdirs(); deleteOnExit() }
        val saved = java.util.Collections.synchronizedList(mutableListOf<List<String>>())
        Imports.dir = { dir }; Imports.pauseMs = 0; Imports.waitMs = { _, _ -> 60_000 }
        Imports.search = { q, _ -> answer(q) }; Imports.delivered = { false }
        Imports.deliver = { _, _, songs -> saved += songs.map { it.ref } }
        start()
        return saved
    }
    private fun now(im: Imports.Import) = Imports.all.first { it.id == im.id }
    private fun st(im: Imports.Import, i: Int) = now(im).items[i - 1].st

    @Test fun oneBadSongNeverHoldsUpTheOthers() {
        for (error in listOf(InnerTube.HttpError(500, "x"), java.net.SocketTimeoutException(), InnerTube.HttpError(400, "x"), IllegalStateException(), org.json.JSONException("<html>"))) {
            setUp { q -> if (num(q) in 1..2 || num(q) == 9) throw error else listOf(t(num(q))) }
            val im = Imports.add(list(9))
            until("done despite $error") { !now(im).running }
            assertEquals(listOf(1, 2, 9), (1..9).filter { st(im, it) == Imports.St.Missing })
            assertTrue(now(im).items[0].why.isNotEmpty())
            assertNull(Imports.stalled)
            Imports.cancel(im.id)
        }
    }

    @Test fun refusedSearchesWaitThenGoOnByTryNow() {
        var refuse = true; val asked = java.util.concurrent.atomic.AtomicInteger()
        val saved = setUp { q -> asked.incrementAndGet(); if (refuse && num(q) > 4) throw InnerTube.HttpError(403, "Sorry"); listOf(t(num(q)).let { if (num(q) == 2) it.copy(title = "Song 2 (Live)") else it }) }
        val im = Imports.add(list(8))
        until("waits") { Imports.stalled?.why == Imports.Trouble.Busy }
        assertEquals("one refusal is enough to stop asking", 7, asked.get()) // 1, 3 and 4 once, 2 three times, 5 refused
        // Try now asks once, at once, and says so again
        val before = Imports.stalled
        Thread.sleep(20); Imports.retry()
        until("tried again") { Imports.stalled !== before && Imports.stalled != null && !Imports.trying }
        assertEquals(8, asked.get())
        // Check and Waiting songs can be settled meanwhile
        assertEquals(Imports.St.Check, st(im, 2)); assertTrue(now(im).items[1].options.isNotEmpty())
        Imports.choose(im.id, 1, t(2)); Imports.choose(im.id, 7, t(8))
        assertEquals(Imports.St.Sure, st(im, 2)); assertEquals(Imports.St.Sure, st(im, 8))
        refuse = false; Imports.retry()
        until("saved") { saved.isNotEmpty() }
        assertEquals((1..8).map { "id$it" }, saved.single())
        until("quiet") { Imports.stalled == null && !Imports.trying }
    }

    @Test fun noConnectionLosesNothingAndGoesOnByItself() {
        var off = true
        val saved = setUp { q -> if (off) throw java.net.UnknownHostException() else listOf(t(num(q))) }
        Imports.waitMs = { _, _ -> 30 }
        val im = Imports.add(list(3))
        until("waits") { Imports.stalled?.why == Imports.Trouble.Offline }
        Thread.sleep(500) // many rounds
        assertTrue(now(im).items.all { it.st == Imports.St.Waiting })
        off = false
        until("saved") { saved.isNotEmpty() }
        assertEquals(3, saved.single().size)
    }

    @Test fun saysWhyAndWhere() {
        assertTrue("connection" in ImportText.stall(Imports.Trouble.Offline, "7:42").second); assertTrue("7:42" in ImportText.stall(Imports.Trouble.Busy, "7:42").second)
        val run = Imports.Import("a", "N", null, list(1).songs.map { Imports.Item(it) }); val saved = run.copy(saved = true)
        assertTrue("private playlist on your YouTube Music" in ImportText.place(run, true, false, false)); assertTrue("this phone" in ImportText.place(run, false, false, false))
        assertTrue("Adding" in ImportText.place(saved, true, true, false)); assertTrue("didn't take" in ImportText.place(saved, true, false, true))
        assertEquals("On your YouTube Music account, as a private playlist.", ImportText.place(saved, true, false, false))
    }

    @Test fun songsToCheckComeFirstAndNothingJumps() {
        fun im(vararg s: Imports.St) = Imports.Import("a", "N", null, s.mapIndexed { i, x -> Imports.Item(Wanted("Song ${i + 1}", emptyList()), x, t(i + 1)) })
        val C = Imports.St.Check; val M = Imports.St.Missing; val S = Imports.St.Sure
        val a = im(S, M, C, S, C, M); val top = ImportOrder.top(a.items)
        assertEquals(listOf("checkHead", "i:2", "i:4", "missingHead", "i:1", "i:5", "topEnd", "i:0", "i:3"), ImportOrder.rows(6, top))
        assertEquals((0..3).map { "i:$it" }, ImportOrder.rows(4, ImportOrder.top(im(S, S, S, S).items)))
        // settled: back in its own place, and saved in the playlist's order whatever the page shows
        val b = im(S, M, S, S, C, M); val after = ImportOrder.top(b.items)
        assertEquals(listOf("checkHead", "i:4", "missingHead", "i:1", "i:5", "topEnd", "i:0", "i:2", "i:3"), ImportOrder.rows(6, after))
        assertEquals(listOf("id1", "id3", "id4"), b.songs.map { it.ref })
        // the settled row was the first on screen: the next one takes its place, the list doesn't follow it down
        assertEquals(0, ImportOrder.hold(6, top, after, "i:2"))
        // the first row on screen turns out unsure: the page stays where it was, one row further in the list
        assertEquals("i:0", ImportOrder.rows(6, after)[6]); assertEquals(1, ImportOrder.hold(6, after, ImportOrder.top(im(C, M, S, S, C, M).items), "i:0"))
        // rows that stay are held by the list itself
        assertNull(ImportOrder.hold(6, top, after, "i:3")); assertNull(ImportOrder.hold(6, top, after, "header")); assertNull(ImportOrder.hold(6, top, after, null))
    }

    /** One run through the real runner: add, look up, save once; then a file left by a killed app is finished without redoing or doubling. */
    @Test fun fillsInOrderSavesOnceAndResumes() {
        val dir = File(System.getProperty("java.io.tmpdir"), "imports-${System.nanoTime()}").apply { mkdirs() }
        val asked = java.util.Collections.synchronizedList(mutableListOf<Int>()); val saved = java.util.Collections.synchronizedList(mutableListOf<Pair<String, List<String>>>())
        val done = java.util.Collections.synchronizedSet(mutableSetOf("crashed"))
        Imports.dir = { dir }; Imports.pauseMs = 0
        Imports.search = { q, _ -> asked += num(q); if (num(q) == 7) emptyList() else listOf(t(num(q))) }
        Imports.delivered = { it.id in done }
        Imports.deliver = { im, name, songs -> done += im.id; saved += name to songs.map { it.ref } }

        // left behind: one killed halfway (songs 1 and 2 known), one killed after its hand-over but before its file went
        val half = Imports.Import("half", "Half", null, list(5).songs.mapIndexed { i, w -> if (i < 2) Imports.Item(w, Imports.St.Sure, t(i + 1)) else Imports.Item(w) })
        val crashed = Imports.Import("crashed", "Crashed", null, list(2).songs.mapIndexed { i, w -> Imports.Item(w, Imports.St.Sure, t(i + 1)) }, saveAs = "Crashed")
        for (im in listOf(half, crashed)) File(dir, "${im.id}.json").writeText(Imports.toJson(im).toString())
        File(dir, "broken.json").writeText("{")

        start()
        until("the half one is saved") { saved.isNotEmpty() }
        assertEquals("Half" to (1..5).map { "id$it" }, saved.single())
        assertEquals(setOf(3, 4, 5), asked.toSet()); assertEquals(3, asked.size) // what was known isn't searched again
        until("the crashed one is gone") { Imports.all.none { it.id == "crashed" } && !File(dir, "crashed.json").exists() }

        val im = Imports.add(list(12))
        until("all looked up") { Imports.all.first { it.id == im.id }.let { !it.running } }
        Thread.sleep(200)
        assertEquals("nothing is saved while a song is open", 1, saved.size)
        assertTrue(File(dir, "${im.id}.json").exists())
        assertEquals("1 not found", ImportText.todo(Imports.all.first { it.id == im.id }))
        repeat(3) { Imports.saveNow(im.id, true) } // an impatient finger
        until("saved") { saved.size > 1 && Imports.all.first { it.id == im.id }.saved }
        Thread.sleep(200)
        assertEquals(2, saved.size)
        assertEquals("Road trip" to ((1..12) - 7).map { "id$it" }, saved[1])
        assertFalse(File(dir, "${im.id}.json").exists())

        val gone = Imports.add(list(3)); Imports.cancel(gone.id)
        Thread.sleep(300)
        assertEquals(2, saved.size); assertFalse(File(dir, "${gone.id}.json").exists())
        dir.deleteRecursively()
    }

    @Test fun survivesTheFile() {
        val im = Imports.Import("a", "N", "https://i.scdn.co/x", listOf(Imports.Item(Wanted("T", listOf("A", "B"), "C", 5), Imports.St.Check, t(1), listOf(t(1), t(2)), "why"), Imports.Item(Wanted("U", emptyList()))), "N 2")
        assertEquals(im, Imports.fromJson(JSONObject(Imports.toJson(im).toString())))
    }

    @Test fun aFreeName() {
        assertEquals("Road trip", Imports.freeName("Road trip", setOf("Other")))
        assertEquals("Road trip 3", Imports.freeName("Road trip", setOf("road TRIP", "Road trip 2")))
    }

    // ---- YouTube: never twice ----

    @Test fun aPlaylistIsMadeOnceEvenWhenTheAnswerIsLost() {
        val yt = mutableListOf(Card("VLold", "Road trip", "", null)) // the user's own one of that name
        var seen: List<String>? = null; var lost = true
        fun go() = Sync.createOnce("Road trip", seen, { yt.toList() }, { seen = it }) { yt += Card("VLnew", "Road trip", "", null); if (lost) throw IOException("timeout"); "VLnew" }
        assertTrue(runCatching { go() }.isFailure)
        lost = false
        assertEquals("VLnew", go())
        assertEquals(2, yt.size)
        // it never got there: made now
        yt.removeAt(1); assertEquals("VLnew", go()); assertEquals(2, yt.size)
    }

    @Test fun songsAreAddedOnceEvenWhenTheAnswerIsLost() {
        val yt = mutableListOf<String>(); var tried = false; var lost = true
        val refs = (1..50).map { "v$it" }
        fun go() = Sync.addOnce(refs, tried, { yt.toList() }, { tried = true }) { yt += it; if (lost) throw IOException("timeout") }
        assertTrue(runCatching { go() }.isFailure)
        lost = false; go()
        assertEquals(refs, yt)
    }

    @Test fun oneRefusedSongDoesntTakeTheOthers() {
        val yt = mutableListOf<String>()
        Sync.addOnce((1..50).map { "v$it" }, false, { yt }, {}) { if ("v17" in it) throw InnerTube.HttpError(400, "no"); yt += it }
        assertEquals((1..50).map { "v$it" } - "v17", yt)
        assertTrue(runCatching { Sync.addOnce(listOf("a", "b"), false, { yt }, {}) { throw InnerTube.HttpError(404, "gone") } }.isFailure)
    }

    @Test fun anImportJoinsTheQueueOnceWholeAndInOrder() {
        val before = Sync.pending; val songs = (1..120).map { t(it) }
        repeat(2) { runCatching { Sync.importPlaylist("once", "Road trip", songs, null) } } // no disk in a unit test
        assertEquals(before + 4, Sync.pending) // create + 3 batches
        assertTrue(Sync.imported("once"))
        assertEquals(songs.map { it.ref }, Sync.overlay("local-once", emptyList()).map { it.ref })
        Sync.deletePlaylist("local-once")
        assertEquals(before, Sync.pending)
    }
}
