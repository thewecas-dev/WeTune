package com.wetune

import com.wetune.sources.Track
import com.wetune.ui2.kit.Sleeve
import com.wetune.ui2.moments.PreviewClock
import com.wetune.ui2.moments.RecapPick
import com.wetune.ui2.moments.Scene
import com.wetune.ui2.moments.Still
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Year
import java.time.YearMonth
import java.time.ZoneOffset

/** A month's and year's Moments and the 10 most played (2026-12-27): Home's card, the sleeve, and the scenes with little data. */
class RecapTest {
    private fun cover(n: Any) = "https://lh3.googleusercontent.com/$n=w544-h544"
    private fun video(n: Any) = "https://i.ytimg.com/vi/$n/hqdefault.jpg"
    private fun song(n: Any, artist: String = "Artist $n", art: String? = cover(n)) = Track("yt", "$n", "Song $n", artist, art = art)
    private fun heard(t: Track, at: String, zone: Int = 330) = Listen(t, LocalDateTime.parse(at).toInstant(ZoneOffset.ofTotalSeconds(zone * 60)).toEpochMilli(), zone, 180_000)
    private fun ten(day: String, n: Int = 10, zone: Int = 330) = (1..n).map { heard(song(it), "${day}T10:%02d".format(it), zone) }
    private fun days(l: List<Listen>, now: String) = Days(l.sortedBy { it.start }, LocalDate.parse(now))
    private val jan = YearMonth.of(2027, 1)

    // Home's card
    @Test fun theCardStaysAWeekAfterTheMonth() {
        val l = ten("2027-03-10")
        val mar = YearMonth.of(2027, 3)
        assertNull(RecapPick.ready(days(l, "2027-03-31"), emptySet()))
        assertEquals(mar, RecapPick.ready(days(l, "2027-04-01"), emptySet()))
        assertEquals(mar, RecapPick.ready(days(l, "2027-04-07"), emptySet()))
        assertNull(RecapPick.ready(days(l, "2027-04-08"), emptySet()))
    }

    @Test fun openedItDoesNotComeBack() {
        val d = days(ten("2027-03-10"), "2027-04-02")
        assertNull(RecapPick.ready(d, setOf(RecapPick.key(YearMonth.of(2027, 3)))))
        assertEquals(YearMonth.of(2027, 3), RecapPick.ready(d, setOf("2027-02")))
    }

    @Test fun underFiveSongsThereIsNoCard() {
        assertNull(RecapPick.ready(days(ten("2027-03-10", 4), "2027-04-01"), emptySet()))
        assertEquals(YearMonth.of(2027, 3), RecapPick.ready(days(ten("2027-03-10", 5), "2027-04-01"), emptySet()))
        assertTrue(RecapPick.cards(days(ten("2027-03-10", 4), "2027-03-31"), emptySet()).isEmpty())
    }

    // a moment as a picture for others
    @Test fun aMomentsPictureSaysWhatAndWhenWithoutYou() {
        val l = ten("2026-12-10") + (1..6).map { heard(song(1), "2026-12-11T10:0$it") }
        fun stills(now: String) = days(l, now).let { d -> RecapPick.moments(d, dec).map { RecapPick.still(it.scene!!, dec, RecapPick.running(dec, d.today)) } }
        assertEquals(listOf(
            Still("Most played song", "December 2026", "WeTune December 2026 song.png"), Still("Most played artist", "December 2026", "WeTune December 2026 artist.png"),
            Still("Longest day", "December 2026", "WeTune December 2026 longest day.png"), Still("That was December", "2026", "WeTune December 2026 summary.png"),
        ), stills("2027-01-02"))
        assertEquals(listOf("December 2026 so far", "December 2026 so far", "December 2026 so far", "2026"), stills("2026-12-28").map { it.period })
        assertEquals("December so far", stills("2026-12-28").last().head)
        val song = RecapPick.moments(days(l, "2027-01-02"), dec).first().scene as Scene.Song
        assertTrue(song.line, song.line.startsWith("Your top song")); assertTrue(RecapPick.stillLine(song).startsWith("Top song on "))
    }

    @Test fun aHeldMomentGoesOnFromTheSameSpot() {
        var at = 4_000L
        repeat(300) { at = PreviewClock.step(at, 33, held = true) } // ten seconds on the share page
        assertEquals(4_000L, at)
        assertEquals(4_033L, PreviewClock.step(at, 33, held = false))
    }

    @Test fun aYearsPictures() {
        val y = Year.of(2026)
        val l = ten("2026-03-10") + ten("2026-05-10") + ten("2026-12-20") + heard(song(1), "2026-12-21T10:00")
        val s = days(l, "2027-01-02").let { d -> RecapPick.moments(d, y).map { RecapPick.still(it.scene!!, y, false) } }
        assertEquals(listOf("2026", "2026", "2026", null), s.map { it.period })
        assertEquals("One song from every month", s[2].head); assertEquals("WeTune 2026 months.png", s[2].file); assertEquals("That was 2026", s[3].head)
    }

    // the week before: so far
    private val dec = YearMonth.of(2026, 12)
    private fun card(l: List<Listen>, now: String, opened: Set<String> = emptySet()) =
        days(l, now).let { d -> RecapPick.cards(d, opened).map { RecapPick.cardTitle(it, RecapPick.running(it, d.today)) } }

    @Test fun decemberSoFarThenReady() { // recorded from 27 December, as on the user's phone
        val l = ten("2026-12-27")
        assertEquals(listOf("Your December so far"), card(l, "2026-12-27"))
        assertEquals(listOf("Your December so far"), card(l, "2026-12-31"))
        assertEquals(listOf("Your December is ready"), card(l, "2027-01-01"))
        assertEquals(listOf("Your December is ready"), card(l, "2027-01-07"))
        assertEquals(emptyList<String>(), card(l, "2027-01-08"))
        assertEquals(emptyList<String>(), card(l, "2027-01-02", setOf("2026-12")))
    }

    @Test fun soFarIsTheLastSevenDays() {
        val l = ten("2026-12-10")
        assertEquals(emptyList<String>(), card(l, "2026-12-24")); assertEquals(1, card(l, "2026-12-25").size)
        assertFalse(RecapPick.cardWeek(LocalDate.of(2026, 12, 24))); assertTrue(RecapPick.cardWeek(LocalDate.of(2026, 12, 25))); assertFalse(RecapPick.cardWeek(LocalDate.of(2027, 1, 8)))
        assertFalse(RecapPick.cardWeek(LocalDate.of(2027, 2, 21))); assertTrue(RecapPick.cardWeek(LocalDate.of(2027, 2, 22)))
    }

    @Test fun decemberSoFarLeadsItsYear() {
        val l = ten("2026-05-10") + ten("2026-12-20")
        assertEquals(listOf("Your December so far", "Your 2026 so far"), card(l, "2026-12-27"))
        assertEquals(listOf("Your December so far", "Your 2026 so far"), card(l, "2026-12-31"))
        assertEquals(listOf("Your 2026 is ready"), card(l, "2027-01-01")) // December's follows once that's opened
        assertEquals(listOf("Your 2026 so far"), card(ten("2026-05-10") + ten("2026-12-26", 2), "2026-12-27"))
        assertEquals(listOf("Your November so far"), card(ten("2026-05-10") + ten("2026-11-20"), "2026-11-30")) // no year but in December
    }

    @Test fun soFarStaysUntilOpened() {
        val l = ten("2026-05-10") + ten("2026-12-20")
        val day = LocalDate.of(2026, 12, 28)
        val month = RecapPick.opens(dec, day)!!; val year = RecapPick.opens(Year.of(2026), day)!!
        assertEquals(listOf("Your December so far", "Your 2026 so far"), card(l, "2026-12-28"))
        assertEquals(listOf("Your 2026 so far"), card(l, "2026-12-28", setOf(month))) // each on its own
        assertEquals(listOf("Your December so far"), card(l, "2026-12-28", setOf(year)))
        val both = setOf(month, year)
        assertEquals(emptyList<String>(), card(l, "2026-12-28", both)); assertEquals(emptyList<String>(), card(l, "2026-12-31", both))
        // the ready ones still come, and the next month's
        assertEquals(listOf("Your 2026 is ready"), card(l, "2027-01-01", both))
        assertEquals(listOf("Your December is ready"), card(l, "2027-01-01", both + RecapPick.opens(Year.of(2026), LocalDate.of(2027, 1, 1))!!))
        assertEquals(listOf("Your January so far"), card(l + ten("2027-01-10"), "2027-01-25", both))
    }

    @Test fun openedInYourDaysBeforeItsCardIsDueUsesNothingUp() {
        assertNull(RecapPick.opens(Year.of(2026), LocalDate.of(2026, 11, 30)))
        assertNull(RecapPick.opens(dec, LocalDate.of(2026, 12, 24)))
        assertEquals("2026-12 so far", RecapPick.opens(dec, LocalDate.of(2026, 12, 25)))
        assertEquals("2026-12", RecapPick.opens(dec, LocalDate.of(2027, 1, 1)))
    }

    @Test fun theCardsPlayIsTheTenTilesList() { // the same songs from the same place, so both show Pause for it
        val d = days(ten("2026-12-20", 12), "2026-12-28")
        val end = RecapPick.moments(d, dec).last().scene as Scene.End
        val sum = d[dec]!!
        assertEquals(sum.top10.map { it.track }, end.ten)
        assertEquals(RecapPick.from(dec, sum.top10.size), end.from)
    }

    @Test fun theSoFarAndTheReadyCardAreTwoCards() {
        val d = days(ten("2026-12-27"), "2026-12-27")
        assertFalse(com.wetune.ui2.moments.Ready(dec, RecapPick.moments(d, dec), true).id == com.wetune.ui2.moments.Ready(dec, RecapPick.moments(d, dec), false).id)
    }

    @Test fun aRunningMonthHasMoments() {
        val l = ten("2026-12-27", 6)
        val end = RecapPick.moments(days(l, "2026-12-27"), dec).last().scene as Scene.End
        assertEquals("December so far", end.why); assertEquals("Music on 1 of 1 day, and these 6 songs most", end.line)
        assertEquals("6 most played, December 2026", end.from.second)
        assertEquals("That was December", (RecapPick.moments(days(l, "2027-01-01"), dec).last().scene as Scene.End).why)
        assertEquals("2026 so far", (RecapPick.moments(days(l, "2026-12-27"), Year.of(2026)).last().scene as Scene.End).why)
    }

    @Test fun tooFewSongsSaysHowManyMore() {
        assertEquals("2 more songs to see your December so far in Moments", RecapPick.missing(dec, 3))
        assertEquals("1 more song to see your 2026 so far in Moments", RecapPick.missing(Year.of(2026), 4))
        assertNull(RecapPick.missing(dec, 5))
    }

    @Test fun aYearsEndShowsTheYearThenDecember() {
        val d = days(ten("2027-05-10") + ten("2027-12-20"), "2028-01-01")
        assertEquals(Year.of(2027), RecapPick.ready(d, emptySet()))
        assertEquals(YearMonth.of(2027, 12), RecapPick.ready(d, setOf("2027")))
        assertNull(RecapPick.ready(d, setOf("2027", "2027-12")))
    }

    @Test fun aYearThatIsOnlyDecemberIsJustDecember() = assertEquals(YearMonth.of(2026, 12), RecapPick.ready(days(ten("2026-12-29"), "2027-01-01"), emptySet()))

    @Test fun theMonthIsTheOneOnTheClockWhereItWasPlayed() {
        // 23:59 on 31 January in India and in New York are different instants, both January's
        val l = ten("2027-01-10", 8) + heard(song(9), "2027-01-31T23:59", 330) + heard(song(10), "2027-01-31T23:59", -300)
        assertEquals(jan, RecapPick.ready(days(l, "2027-02-01"), emptySet()))
        // flown west: the phone says 31 January again after a play on 1 February; February has begun
        val west = l + heard(song(11), "2027-02-01T00:30", 330)
        assertEquals(jan, RecapPick.ready(days(west, "2027-01-31"), emptySet()))
    }

    @Test fun aLeapFebruaryIsReadyOnTheFirstOfMarch() {
        val feb = YearMonth.of(2028, 2)
        assertTrue(RecapPick.running(feb, LocalDate.of(2028, 2, 29)))
        assertFalse(RecapPick.running(feb, LocalDate.of(2028, 3, 1)))
    }

    // the sleeve
    @Test fun aSleeveAlwaysFillsTheSquareOnce() = (0..12).forEach { n ->
        val s = Sleeve.slots((1..n).map(::cover))
        val cells = s.flatMap { q -> (0 until q.span * q.span).map { q.x + it % q.span to q.y + it / q.span } }
        assertEquals("$n covers", 16, cells.toSet().size); assertEquals("$n covers", 16, cells.size)
        assertEquals(s.size, s.map { it.art }.distinct().size)
        assertEquals(when { n >= 10 -> 10; n >= 7 -> 7; n >= 4 -> 4; else -> 1 }, s.size)
    }

    @Test fun songsOfOneAlbumShareItsCover() {
        val s = Sleeve.slots(listOf(cover("a"), cover("a"), "https://lh3.googleusercontent.com/a=w120-h120", cover("b"), null, cover("c"), cover("d")))
        assertEquals(listOf("a", "b", "c", "d").map(::cover), s.map { it.art })
    }

    @Test fun videosTakeTheSmallPlacesAndGoFirst() {
        val s = Sleeve.slots(listOf(video("v")) + (1..9).map(::cover))
        assertTrue(s.filter { it.span == 2 }.none { it.art == video("v") }); assertEquals(video("v"), s.last().art)
        assertFalse(Sleeve.slots(listOf(video("v")) + (1..4).map(::cover)).any { it.art == video("v") })
    }

    @Test fun noCoversIsOneEmptySleeve() = assertEquals(null, Sleeve.slots(List(10) { null }).single().art)

    // the scenes
    private fun kinds(d: Days, of: java.time.temporal.TemporalAccessor) = RecapPick.moments(d, of).map { it.scene!!::class }

    @Test fun aFullMonthHasFour() {
        val l = ten("2027-01-10") + (1..5).map { heard(song(1), "2027-01-1${it}T09:00") } + heard(song(1), "2027-01-15T10:00")
        val m = RecapPick.moments(days(l, "2027-02-01"), jan)
        assertEquals(listOf(Scene.Song::class, Scene.Artist::class, Scene.Day::class, Scene.End::class), m.map { it.scene!!::class })
        val song = m[0].scene as Scene.Song
        assertEquals(31, song.bars.size); assertEquals(7, song.bars.sumOf { it.plays })
        assertEquals("7 plays", song.title); assertEquals("Your top song on 6 days, most on Friday 15", song.line)
        assertEquals("Music on 6 of 22 days, and these 10 songs most", (m[3].scene as Scene.End).line) // counted from the 10th
        assertEquals("Four, from your January", RecapPick.tileLine(m.size, jan))
    }

    @Test fun everySongOnceHasNoTopSongOrArtist() = assertEquals(listOf(Scene.Day::class, Scene.End::class), kinds(days(ten("2027-01-10"), "2027-02-01"), jan))

    @Test fun nothingToSayLeavesTheEnd() {
        val l = (1..10).map { heard(song(it, artist = "", art = null), "2027-01-%02dT10:00".format(it)) }
        assertEquals(listOf(Scene.End::class), kinds(days(l, "2027-02-01"), jan))
        assertEquals("Your month in one moment", RecapPick.cardLine(1, jan))
    }

    @Test fun underFiveSongsHasNoMoments() {
        assertTrue(kinds(days(ten("2027-01-10", 4), "2027-02-01"), jan).isEmpty())
        assertTrue(kinds(days(emptyList(), "2027-02-01"), jan).isEmpty())
    }

    @Test fun aYearHasASongFromEachMonth() {
        val l = listOf("01", "04", "09").flatMap { ten("2027-$it-10") } + heard(song(1), "2027-04-11T10:00")
        val y = RecapPick.moments(days(l, "2028-01-01"), Year.of(2027)).map { it.scene!! }
        val months = y.filterIsInstance<Scene.Months>().single().songs
        assertEquals(listOf("January", "April", "September"), months.map { it.first })
        assertEquals(3, months.map { it.second.id }.distinct().size)
        assertEquals(12, (y.first() as Scene.Song).bars.size)
        // two months are too few for that: the longest day
        assertTrue(kinds(days(ten("2027-01-10") + ten("2027-02-10"), "2028-01-01"), Year.of(2027)).contains(Scene.Day::class))
    }

    @Test fun afterMidnightComesFirst() {
        val l = listOf("00:10", "08:00", "13:00", "18:00", "23:00").map { heard(song(it.take(2)), "2027-01-10T$it") }
        assertEquals(listOf("After midnight", "Morning", "Afternoon", "Evening", "Night"), RecapPick.parts(l).map { it.first })
    }

    // the longest day's covers
    private fun high(g: com.wetune.ui2.moments.DayGrid): Float { val cell = (469f - 4 * (g.cols - 1)) / g.cols; return g.shown.sumOf { n -> 26.0 + (n + g.cols - 1) / g.cols * (cell + 4) - 4 }.toFloat() + (g.shown.size - 1) * 24 }
    private fun grid(vararg n: Int) = RecapPick.grid(n.toList(), 469f, 700f, 4f, 26f, 24f)

    @Test fun aDaysCoversAlwaysFit() {
        assertEquals(7, grid(7, 5, 7, 12).cols)
        for (n in listOf(1, 31, 80, 150, 300, 480, 2000)) grid(n / 4, n / 4 + 1, n / 4, n / 4 + 1).let { assertTrue("$n plays", high(it) <= 701f); assertTrue(it.shown.all { s -> s >= 0 }) }
        assertEquals(listOf(50, 90, 40, 60), grid(50, 90, 40, 60).shown) // 240 plays: all there
        assertTrue(grid(500, 500, 500, 500).shown.sum() < 2000)
    }

    @Test fun aCutDayDoesNotClaimEveryPlay() {
        assertEquals("2 h. Every cover is one play, 31 in all", RecapPick.dayLine("2 h", 31, true))
        assertEquals("9 h, 2000 plays", RecapPick.dayLine("9 h", 2000, false))
    }
}
