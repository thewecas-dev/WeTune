package com.wetune

import com.wetune.sources.Track
import com.wetune.ui2.arts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Year
import java.time.YearMonth
import java.time.ZoneOffset

/** Your days (2026-12-27, board B): the sums of a day, a month and a year. */
class DaysTest {
    private val india = 330
    private fun song(id: String, art: String? = "https://lh3.googleusercontent.com/$id=w544-h544") = Track("yt", id, "Song $id", "Artist", art = art)
    private fun video(id: String) = song(id, "https://i.ytimg.com/vi/$id/hqdefault.jpg")
    /** [at]: the user's clock, "2027-01-16T08:12". */
    private fun heard(t: Track, at: String, min: Long = 3, zone: Int = india, kind: String = "song") =
        Listen(t, LocalDateTime.parse(at).toInstant(ZoneOffset.ofTotalSeconds(zone * 60)).toEpochMilli(), zone, min * 60_000, kind = kind)
    private fun days(vararg l: Listen, now: String = "2027-01-31") = Days(l.toList(), LocalDate.parse(now))
    private val jan = YearMonth.of(2027, 1)

    @Test fun aDayAddsUp() {
        val d = days(heard(song("a"), "2027-01-16T08:12"), heard(song("b"), "2027-01-16T09:00", 5), heard(song("a"), "2027-01-16T18:02"))
        val day = d.day.getValue(LocalDate.of(2027, 1, 16))
        assertEquals(11 * 60_000L, day.ms)
        assertEquals(listOf("yt:a" to 2, "yt:b" to 1), day.songs.map { it.track.id to it.plays })
        assertEquals("yt:a", day.face.track.id)
    }

    @Test fun asManyPlaysTheLongerHeardLeads() {
        val d = days(heard(song("a"), "2027-01-16T08:12", 2), heard(song("b"), "2027-01-16T09:00", 5))
        assertEquals("yt:b", d.day.values.single().face.track.id)
    }

    @Test fun playThisDayHasEverySongFromTheFirst() {
        val l = listOf("a", "b", "a", "v", "c", "b").mapIndexed { i, s -> heard(if (s == "v") video(s) else song(s), "2026-12-27T16:%02d".format(5 + i)) }
        assertEquals(listOf("yt:a", "yt:b", "yt:v", "yt:c"), days(*l.toTypedArray(), now = "2026-12-27").day.values.single().inOrder.map { it.id })
    }

    @Test fun playThisDayStartsWithTheSongItShows() {
        val l = listOf("a", "b", "c", "b", "d").mapIndexed { i, s -> heard(song(s), "2026-12-28T00:%02d".format(9 + i)) }
        val day = days(*l.toTypedArray(), now = "2026-12-28").day.values.single()
        assertEquals("b", day.face.track.ref)
        assertEquals(listOf("b", "a", "c", "d"), day.fromFace.map { it.ref })
        assertEquals(listOf("a", "b", "c", "d"), day.inOrder.map { it.ref }) // a song tapped in the list goes on as listed
    }

    @Test fun midnightSplitsDaysMonthsAndYears() {
        val d = days(heard(song("a"), "2026-12-31T23:59"), heard(song("b"), "2027-01-01T00:00"))
        assertEquals("yt:a", d[Year.of(2026)]!!.songs.single().track.id)
        assertEquals("yt:b", d[Year.of(2027)]!!.songs.single().track.id)
        assertEquals("yt:a", d[YearMonth.of(2026, 12)]!!.face.track.id)
        assertEquals("yt:b", d[jan]!!.face.track.id)
        assertEquals("yt:b", d[LocalDate.of(2027, 1, 1)]!!.face.track.id)
        assertNull(d[LocalDate.of(2027, 1, 2)])
    }

    @Test fun aListenKeepsTheDateOfItsOwnTimeZone() {
        // the same moment: already the 2nd in India, still the 1st in New York
        val d = days(heard(song("a"), "2027-01-02T03:00"), heard(song("b"), "2027-01-01T16:30", zone = -300))
        assertEquals(d.day.getValue(LocalDate.of(2027, 1, 2)).listens.single().start, d.day.getValue(LocalDate.of(2027, 1, 1)).listens.single().start)
        // landed in the west: yesterday again, but the day already lived still counts
        val back = days(heard(song("a"), "2027-02-01T01:00"), now = "2027-01-31")
        assertTrue(back.counted(LocalDate.of(2027, 2, 1)))
        assertTrue(back.counted(YearMonth.of(2027, 2)))
    }

    @Test fun podcastsAreLeftOut() {
        val d = days(heard(song("p"), "2027-01-10T08:00", 60, kind = "episode"), heard(song("a"), "2027-01-11T08:00"))
        assertEquals(setOf(LocalDate.of(2027, 1, 11)), d.day.keys)
        assertEquals(3 * 60_000L, d[jan]!!.ms)
        assertTrue(d.counted(LocalDate.of(2027, 1, 10))) // but recording had begun
    }

    @Test fun aVideoGivesItsPlaceToASongWithASquareCover() {
        val both = days(heard(video("v"), "2027-01-16T08:00", kind = "video"), heard(video("v"), "2027-01-16T09:00", kind = "video"), heard(song("a"), "2027-01-16T10:00")).day.values.single()
        assertEquals("yt:v", both.songs.first().track.id) // still counted as the most played
        assertEquals("yt:a", both.face.track.id)
        val only = days(heard(video("v"), "2027-01-16T08:00", kind = "video")).day.values.single()
        assertEquals("yt:v", only.face.track.id) // shown whole, 16:9
        assertEquals("yt:v", days(heard(song("n", null), "2027-01-16T07:00"), heard(video("v"), "2027-01-16T08:00", 1)).day.values.single().face.track.id)
    }

    @Test fun lostDetailsStillCount() {
        val d = days(heard(Track("yt", "x", "", ""), "2027-01-16T08:00"))
        assertEquals("Unknown song", DayText.title(d.day.values.single().face.track))
        assertEquals(emptyList<String>(), d.arts(jan))
    }

    @Test fun coversAreAskedForOnce() {
        val d = days(heard(song("a"), "2027-01-01T08:00"), heard(song("a"), "2027-01-02T08:00"), heard(song("b"), "2027-02-02T08:00"))
        assertEquals(1, d.arts(jan).size)
        assertEquals(2, d.arts(Year.of(2027)).size)
        assertEquals(1, d.arts(LocalDate.of(2027, 1, 1)).size)
    }

    @Test fun theLineUnderAMonthAndAYear() {
        val l = arrayOf(heard(song("a"), "2026-12-28T08:00"), heard(song("a"), "2027-01-01T08:00", 90), heard(song("a"), "2027-01-03T08:00"))
        assertEquals("1 h 33 min · music on 2 of 31 days", days(*l, now = "2027-02-10").line(jan))
        assertEquals("1 h 33 min so far · music on 2 of 10 days", days(*l, now = "2027-01-10").line(jan)) // only days gone by
        assertEquals("Your days are counted from 28 December", days(*l).line(YearMonth.of(2026, 12)))
        assertEquals("Nothing played", days(*l, now = "2027-02-10").line(YearMonth.of(2027, 2)))
        assertEquals("1 h 33 min so far · music on 2 of 41 days", days(*l, now = "2027-02-10").line(Year.of(2027)))
        assertEquals("3 min · music on 1 of 4 days", days(*l).line(Year.of(2026))) // only since the recording began
    }

    @Test fun nothingRecordedYet() {
        val none = days()
        assertNull(none[jan]); assertFalse(none.counted(jan)); assertFalse(none.counted(Year.of(2027))); assertFalse(none.counted(LocalDate.of(2027, 1, 31)))
        assertEquals("Your days start with the next song you play", none.line(jan))
    }

    @Test fun topTenArtistAndLongestDay() {
        val duet = song("d").copy(artist = "Anirudh, Shreya")
        val l = (1..12).map { heard(song("s$it"), "2027-01-0${1 + it % 3}T1${it % 10}:00") } +
            List(4) { heard(duet, "2027-01-05T0$it:00", 1) } + List(3) { heard(song("o").copy(artist = "Shreya"), "2027-01-06T0$it:00", 1) } +
            heard(song("long").copy(artist = ""), "2027-01-20T10:00", 90)
        val m = Days(l, LocalDate.of(2027, 1, 31))[jan]!!
        assertEquals(10, m.top10.size); assertEquals(listOf("yt:d", "yt:o", "yt:long"), m.top10.take(3).map { it.track.id })
        assertEquals("Artist", m.artist!!.name); assertEquals(12, m.artist!!.songs)
        val few = Days(l.drop(12), LocalDate.of(2027, 1, 31))[Year.of(2027)]!!
        assertEquals("Shreya", few.artist!!.name); assertEquals(7, few.artist!!.plays); assertEquals(2, few.artist!!.songs)
        assertEquals(LocalDate.of(2027, 1, 20), few.longestDay)
        assertNull(days(heard(song("x").copy(artist = ""), "2027-01-20T10:00"))[jan]!!.artist)
    }

    @Test fun monthsReachFromTheFirstDayToToday() {
        val d = days(heard(song("a"), "2026-12-28T08:00"))
        assertFalse(d.counted(YearMonth.of(2026, 11))); assertTrue(d.counted(YearMonth.of(2026, 12))); assertTrue(d.counted(jan)); assertFalse(d.counted(YearMonth.of(2027, 2)))
        assertFalse(d.counted(LocalDate.of(2026, 12, 27))); assertTrue(d.counted(LocalDate.of(2026, 12, 28)))
    }

    @Test fun theCalendarFollowsTheWeeksFirstDay() {
        assertEquals(4, Days.lead(jan, DayOfWeek.MONDAY)) // 1 January 2027 is a Friday
        assertEquals(5, Days.lead(jan, DayOfWeek.SUNDAY))
        assertEquals(6, Days.lead(jan, DayOfWeek.SATURDAY))
        assertEquals(5, Days.weeks(jan, DayOfWeek.MONDAY)); assertEquals(6, Days.weeks(jan, DayOfWeek.SUNDAY))
        assertEquals(4, Days.weeks(YearMonth.of(2027, 2), DayOfWeek.MONDAY)) // 28 days from a Monday
        assertEquals(5, Days.weeks(YearMonth.of(2028, 2), DayOfWeek.MONDAY)) // a leap year
    }

    @Test fun words() {
        assertEquals("1 min", DayText.heard(10_000)); assertEquals("27 h 40 min", DayText.heard(1_660 * 60_000L)); assertEquals("286 h", DayText.heard(17_170 * 60_000L))
        assertEquals("Saturday 16 January", DayText.day(LocalDate.of(2027, 1, 16)))
        assertEquals("1 play", DayText.plays(1)); assertEquals("41 plays", DayText.plays(41))
        assertEquals("08:12", DayText.time(LocalDateTime.parse("2027-01-16T08:12"), true)); assertEquals("9:30 PM", DayText.time(LocalDateTime.parse("2027-01-16T21:30"), false))
        assertEquals(listOf("January", "2027", "16 January"), listOf(jan, Year.of(2027), LocalDate.of(2027, 1, 16)).map(DayText::name))
    }
}
