package com.wetune

import com.wetune.sources.Track
import com.wetune.ui2.MoodList
import com.wetune.ui2.MoodMatch
import com.wetune.youtube.YouTube
import com.wetune.youtube.moodGroups
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Home's moods and genres by what was played from them, and the ones a search names. */
class GenreTest {
    @get:Rule val dir = TemporaryFolder()
    private val today = 20_815L
    private val groups = moodGroups(JSONObject(javaClass.getResource("/search/moods_in.json")!!.readText()))
    private val all = groups.flatMap { it.second }
    private fun g(title: String) = all.first { it.title == title }
    private fun plays(title: String, n: Int, ago: Long) = GenreLog.Plays(today - ago, n, g(title))
    private fun order(vararg p: GenreLog.Plays) = GenreLog.rank(p.toList(), all, today).map { it.title }

    @Test fun recentDaysWeighMost() {
        assertEquals(listOf("Indian indie", "Telugu"), order(plays("Telugu", 30, 9), plays("Indian indie", 4, 0)))
        assertEquals(listOf("Telugu", "Indian indie"), order(plays("Telugu", 5, 2), plays("Indian indie", 4, 0))) // two days ago still counts fully
        assertEquals(listOf("Indian indie"), order(plays("Telugu", 90, 14), plays("Indian indie", 1, 0))) // two weeks: gone
    }

    @Test fun severalOutrankOneAndOneIsEnough() {
        assertEquals(listOf("Indian indie", "Telugu"), order(plays("Indian indie", 5, 1), plays("Telugu", 1, 0)))
        assertEquals(listOf("Telugu"), order(plays("Telugu", 1, 0)))
        assertEquals(listOf("Telugu", "Hindi"), order(plays("Hindi", 2, 1), plays("Telugu", 2, 0))) // even: the latest
    }

    @Test fun rowKeepsYouTubesOrderBehind() {
        val home = listOf("Chill", "Party", "Sad").map { YouTube.Chip(it, "p$it") }
        assertEquals(home, GenreLog.row(emptyList(), home))
        assertEquals(listOf("Indian indie", "Chill", "Party", "Sad"), GenreLog.row(listOf(g("Indian indie")), home).map { it.title })
        assertEquals(listOf(g("Sad"), home[0], home[1]), GenreLog.row(listOf(g("Sad")), home)) // in both of YouTube's lists: once
    }

    @Test fun aGenreIsItsIdNotItsName() {
        val hindi = g("Indian indie").copy(title = "भारतीय इंडी")
        val log = GenreLog.add(GenreLog.add(emptyList(), g("Indian indie"), today), hindi, today)
        assertEquals(listOf(GenreLog.Plays(today, 2, hindi)), log)
        assertEquals(listOf("Indian indie"), GenreLog.rank(log, all, today).map { it.title })
        assertEquals(listOf("भारतीय इंडी"), GenreLog.rank(log, emptyList(), today).map { it.title }) // no longer listed: still there
    }

    /** Home's chips as YouTube sent them on 2026-12-28 (shortened): the params list the whole row, the chosen one marked. */
    @Test fun homeChipKeepsItsIdWhenTheRowChanges() {
        val a = YouTube.Chip("Energize", "ggNCSgQIDBABSgQICBABSgQIBBABSgQICRAD")
        val b = YouTube.Chip("Energize", "ggNCSgQICRADSgQIDBABSgQICBAB")
        assertEquals(GenreLog.key(a), GenreLog.key(b))
        assertTrue(GenreLog.key(a) != GenreLog.key(YouTube.Chip("Feel good", "ggNCSgQIDBABSgQICBADSgQIBBABSgQICRAB")))
        assertEquals(listOf(b), GenreLog.rank(listOf(GenreLog.Plays(today, 1, a)), listOf(b), today)) // opened by today's params
    }

    @Test fun logSurvivesSavingAndForgetsOldDays() {
        val log = GenreLog.add(listOf(plays("Telugu", 3, 14), plays("Hindi", 3, 13)), g("Jazz"), today)
        assertEquals(listOf("Hindi", "Jazz"), log.map { it.chip.title })
        assertEquals(log, GenreLog.read(GenreLog.write(log)))
        assertEquals(emptyList<GenreLog.Plays>(), GenreLog.read("") + GenreLog.read("x\ty\nnot a line"))
        assertEquals(groups, MoodList.read(MoodList.write(groups)))
    }

    @Test fun eachPlayCountsOnceWhenItCounts() {
        val heard = mutableListOf<Pair<String, String?>>()
        fun song(id: String) = Track("yt", id, "Song $id", "Artist", "", null, 200_000)
        fun now(id: String, sec: Long, genre: YouTube.Chip?, on: Boolean = true) = Meter.Now(song(id), on, sec * 1000, 200_000, sec * 1000, 1_798_000_000_000 + sec * 1000, 330, genre)
        fun book() = PlayBook(dir.root) { heard += it.track.id to it.genre?.title }
        var m = Meter(book()::save)
        m.at(now("a", 0, g("Jazz"))); m.at(now("a", 20, g("Jazz"))); assertEquals(0, heard.size)
        m.at(now("a", 40, g("Jazz"))); m.at(now("a", 60, g("Jazz"))); m.end(61_000, PlayBook.State.LEFT)
        m = Meter(book()::save) // the service restarted: the same listen goes on
        m.at(now("a", 62, g("Jazz"))); m.at(now("a", 110, g("Jazz"))); m.end(111_000)
        m.at(now("b", 120, null)); m.end(125_000) // skipped
        m.at(now("c", 130, null)); m.end(190_000) // autoplay's, or from elsewhere
        assertEquals(listOf("yt:a" to "Jazz", "yt:c" to null), heard)
    }

    private fun match(q: String) = MoodMatch.of(q, all).map { it.title }

    @Test fun searchFindsMoodsByWordsAndStarts() {
        assertEquals(listOf("Indian indie", "Indie & alternative"), match("indie"))
        assertEquals(listOf("Party"), match("party"))
        assertEquals(listOf("Romance"), match("  Románce! "))
        assertEquals(listOf("Telugu"), match("TELUGU"))
        assertEquals(listOf("Telugu"), match("telugu songs"))
        assertEquals(listOf("Hip-hop", "Desi hip-hop"), match("hiphop")); assertEquals(listOf("K-Pop"), match("k pop"))
        assertEquals(listOf("Romance"), match("roman"))
        assertEquals(listOf("R&B & soul"), match("rnb")); assertEquals(listOf("Hindi"), match("bollywood songs"))
        assertEquals("Pop", match("pop").first()); assertEquals(MoodMatch.MAX, match("pop").distinct().size) // its own name first, then the others
    }

    @Test fun songSearchesDontBringMoods() {
        for (q in listOf("love", "the", "in", "songs", "love story", "party all night", "sad but true", "country roads", "tum hi ho", "a", "&", "")) assertEquals(q, emptyList<String>(), match(q))
        assertTrue(match("ind").size <= MoodMatch.MAX)
    }
}
