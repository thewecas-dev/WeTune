package com.wetune.ui2.moments

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import com.wetune.DayText
import com.wetune.Days
import com.wetune.Listen
import com.wetune.Listened
import com.wetune.Played
import com.wetune.rememberDays
import com.wetune.rememberToday
import com.wetune.sources.Track
import com.wetune.ui2.kit.Sheets
import com.wetune.ui2.kit.Sleeve
import com.wetune.youtube.Sync
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.Year
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAccessor
import java.util.Locale

/*
 * A month's or a year's Moments (2026-12-27, the user): up to four in the Moments viewer: the song, the artist, the longest day (a year:
 * a song from every month), the end. The sums are Days.kt; here is which moments there are, their words and when Home shows the card.
 */

/** What a moment of a month or year shows in place of a song's Canvas, video or lyric. [why]: the viewer's line at the top. */
sealed interface Scene {
    val why: String
    /** [bars]: its plays by day (a year: by month). */
    class Song(override val why: String, val title: String, val line: String, val bars: List<Bar>, val from: String, val to: String) : Scene
    class Artist(override val why: String, val name: String, val line: String, val arts: List<String>, val photo: String?) : Scene
    /** [parts]: every play's picture, in order, by part of the day. */
    class Day(override val why: String, val title: String, val time: String, val parts: List<Pair<String, List<String?>>>) : Scene
    class Months(override val why: String, val songs: List<Pair<String, Track>>) : Scene
    class End(override val why: String, val title: String, val line: String, val ten: List<Track>, val from: Pair<String, String>) : Scene
}

/** [plays] of the song in one day (or month); [top]: it was the most played then. */
data class Bar(val plays: Int, val top: Boolean)

/** The longest day's covers: [cols] to a row; [shown] of each part of the day (all of them, unless the day is too long for the screen). */
data class DayGrid(val cols: Int, val shown: List<Int>)

/** A moment's words as a picture for others: [head] what it is, [period] from when (null: [head] says it), [file] the picture's name. */
data class Still(val head: String, val period: String?, val file: String)

/** Which moments, their words, and Home's card. Pure, so it's tested. */
object RecapPick {
    const val MIN_SONGS = 5 // a sleeve of covers and a day worth showing; fewer, and the page says how many are missing
    const val CARD_DAYS = 7L // Home's card: a month's last week (so far), and the week after (ready)
    private const val MIN_DAY = 5 // plays: fewer are no picture of a day
    private const val MIN_MONTHS = 3 // with music: fewer, and the year shows its longest day instead

    private val DAY = DateTimeFormatter.ofPattern("EEEE d", Locale.ENGLISH)

    /** "January 2027", "2027". */
    fun name(of: TemporalAccessor): String = if (of is YearMonth) "${DayText.name(of)} ${of.year}" else DayText.name(of)
    fun first(of: TemporalAccessor): LocalDate = if (of is YearMonth) of.atDay(1) else (of as Year).atDay(1)
    fun last(of: TemporalAccessor): LocalDate = if (of is YearMonth) of.atEndOfMonth() else (of as Year).atMonth(12).atEndOfMonth()
    /** Still counting: today is in it. */
    fun running(of: TemporalAccessor, today: LocalDate): Boolean = today <= last(of)
    /** Under a month or year still counting, with [songs] different ones; null: enough. */
    fun missing(of: TemporalAccessor, songs: Int): String? =
        (MIN_SONGS - songs).takeIf { it > 0 }?.let { "$it more song${if (it == 1) "" else "s"} to see your ${DayText.name(of)} so far in Moments" }
    fun key(of: TemporalAccessor): String = of.toString()
    /** A card's own key: opening the one so far doesn't use up the ready one. */
    fun cardKey(of: TemporalAccessor, running: Boolean): String = key(of) + if (running) " so far" else ""
    /** The card used up by opening [of]'s moments on [today]; null: its card so far isn't due yet (a year opened in June still gets one in December). */
    fun opens(of: TemporalAccessor, today: LocalDate): String? =
        cardKey(of, running(of, today)).takeIf { ChronoUnit.DAYS.between(today, last(of)) < CARD_DAYS }

    private fun lastWeek(today: LocalDate): Boolean = today.lengthOfMonth() - today.dayOfMonth < CARD_DAYS

    /** Home has a reason to read the days: a month ends or ended within the week. */
    fun cardWeek(today: LocalDate): Boolean = today.dayOfMonth <= CARD_DAYS || lastWeek(today)

    /** What Home's cards are about, in order: in a month's last week the month so far (December: then its year, unless that is only December), each until [opened]; else the one [ready]. */
    fun cards(days: Days, opened: Set<String>): List<TemporalAccessor> {
        if (!lastWeek(days.today)) return listOfNotNull(ready(days, opened))
        val month = YearMonth.from(days.today)
        return listOfNotNull(month, endingYear(days, month)).filter { cardKey(it, running = true) !in opened && enough(days, it) }
    }

    private fun enough(days: Days, of: TemporalAccessor) = (days[of]?.songs?.size ?: 0) >= MIN_SONGS
    /** The year that ends with [month], if it has music in another month too. */
    private fun endingYear(days: Days, month: YearMonth): Year? = Year.of(month.year).takeIf { month.monthValue == 12 && months(days, it).size > 1 }

    /**
     * What Home's card is about: the year or month that ended in the last [CARD_DAYS] days, with [MIN_SONGS] songs and not [opened] yet.
     * After a year's end the year leads and its December follows once that's opened; a year with music in December only is just December.
     */
    fun ready(days: Days, opened: Set<String>): TemporalAccessor? {
        if (days.today.dayOfMonth > CARD_DAYS) return null
        val month = YearMonth.from(days.today).minusMonths(1)
        return listOfNotNull(endingYear(days, month), month).firstOrNull { key(it) !in opened && enough(days, it) }
    }

    private fun months(days: Days, y: Year): List<Pair<YearMonth, Listened>> = (1..12).map(y::atMonth).mapNotNull { m -> days[m]?.let { m to it } }

    /** [of]'s moments; empty: too few songs. Those with nothing to say are left out, the end always stays. */
    fun moments(days: Days, of: TemporalAccessor, photo: (String) -> String? = { null }): List<Moment> {
        val sum = days[of]?.takeIf { it.songs.size >= MIN_SONGS } ?: return emptyList()
        val used = HashSet<String>()
        // each moment sounds of a song of its own while there is one
        fun voice(songs: List<Played>): Track = (songs.firstOrNull { it.track.id !in used } ?: songs.first()).track.also { used += it.id }
        fun moment(t: Track, scene: Scene, face: String? = t.art) = Moment(t.artistLine, face, t, Why.Played, 0.0, scene = scene)

        val top = sum.songs.first()
        val artist = sum.artist?.takeIf { it.plays > 1 }
        val months = if (of is Year) months(days, of) else emptyList()
        return listOfNotNull(
            if (top.plays > 1) moment(voice(sum.songs), song(days, of, top)) else null,
            artist?.let { a ->
                val theirs = Listened(sum.listens.filter { l -> l.track.artistList.any { it.name == a.name } }).songs
                val face = photo(a.name)
                val songs = "${a.songs} song${if (a.songs == 1) "" else "s"}"
                voice(theirs).let { moment(it, Scene.Artist("The artist you came back to", a.name, "${DayText.plays(a.plays)}, $songs, ${DayText.heard(a.ms)}", Sleeve.distinct(theirs.map { p -> p.track.art }), face), face ?: it.art) }
            },
            if (months.size >= MIN_MONTHS) {
                val seen = HashSet<String>()
                // a song that led two months stands for the first; the second shows its next
                val songs = months.map { (m, s) -> DayText.name(m) to (s.songs.firstOrNull { it.track.id !in seen } ?: s.songs.first()).track.also { seen += it.id } }
                moment(voice(songs.map { Played(it.second, 0, 0) }), Scene.Months("One song from every month", songs))
            } else days.day[sum.longestDay]?.takeIf { it.listens.size >= MIN_DAY }?.let { d ->
                val date = sum.longestDay
                moment(voice(listOf(d.face) + d.songs), Scene.Day("Your longest day", if (of is Year) DayText.day(date) else DAY.format(date), DayText.heard(d.ms), parts(d.listens)))
            },
            moment(top.track, end(days, of, sum)),
        )
    }

    private fun song(days: Days, of: TemporalAccessor, top: Played): Scene.Song {
        fun bar(s: Listened?) = Bar(s?.listens?.count { it.track.id == top.track.id } ?: 0, s?.songs?.first()?.track?.id == top.track.id)
        val month = of as? YearMonth
        val bars = if (month != null) (1..month.lengthOfMonth()).map { bar(days.day[month.atDay(it)]) } else (1..12).map { bar(days[(of as Year).atMonth(it)]) }
        val most = bars.indices.maxBy { bars[it].plays } + 1
        val on = bars.count { it.top }
        val at = if (month != null) "on ${DAY.format(month.atDay(most))}" else "in ${DayText.name((of as Year).atMonth(most))}"
        val unit = if (month != null) "on $on day" else "in $on month"
        val line = if (on == 0) "Most $at" else "Your top song $unit${if (on == 1) "" else "s"}, most $at"
        return Scene.Song("The song you played most", DayText.plays(top.plays), line, bars, DayText.name(if (month != null) month.atDay(1) else (of as Year).atMonth(1)), if (month != null) "${bars.size}" else "December")
    }

    private fun end(days: Days, of: TemporalAccessor, sum: Listened): Scene.End {
        val from = maxOf(days.first ?: first(of), first(of)) // counted only since the recording began
        val n = ChronoUnit.DAYS.between(from, minOf(last(of), days.today)) + 1
        val music = sum.listens.distinctBy { it.local.toLocalDate() }.size
        val ten = sum.top10.size
        val title = if (running(of, days.today)) soFar(of) else "That was ${DayText.name(of)}"
        return Scene.End(title, DayText.heard(sum.ms), "Music on $music of $n day${if (n == 1L) "" else "s"}, and these $ten songs most", sum.top10.map { it.track }, from(of, ten))
    }

    /** What Now Playing says the 10 play from; also how their Play button knows they're the ones playing. */
    fun from(of: TemporalAccessor, songs: Int): Pair<String, String> = "Playlist" to "$songs most played, ${name(of)}"

    /** A day's plays by part of the day, in order (the greeting's hours); after midnight comes first, as it did. */
    fun parts(listens: List<Listen>): List<Pair<String, List<String?>>> = listens.groupBy {
        when (it.local.hour) { in 0..4 -> "After midnight"; in 5..11 -> "Morning"; in 12..16 -> "Afternoon"; in 17..21 -> "Evening"; else -> "Night" }
    }.map { (part, l) -> part to l.map { it.track.art } }

    /** "2 h 14 min. Every cover is one play, 31 in all"; not every play shown: just how many. */
    fun dayLine(time: String, plays: Int, all: Boolean): String = if (all) "$time. Every cover is one play, $plays in all" else "$time, ${DayText.plays(plays)}"

    const val COLS = 7
    const val COLS_MAX = 20

    /**
     * The day's covers in [w] × [h] (dp) for parts of [counts] plays: as big as fit, [COLS] to a row down to [COLS_MAX]; a day with
     * still more shows its parts' first rows, the longest parts cut first. [gap] between covers, [label] a part's name, [apart] between parts.
     */
    fun grid(counts: List<Int>, w: Float, h: Float, gap: Float, label: Float, apart: Float): DayGrid {
        fun rows(n: Int, cols: Int) = (n + cols - 1) / cols
        fun room(cols: Int): Int { // rows that fit
            val cell = (w - gap * (cols - 1)) / cols
            return ((h - counts.size * (label - gap) - (counts.size - 1) * apart) / (cell + gap)).toInt()
        }
        val cols = (COLS..COLS_MAX).firstOrNull { c -> counts.sumOf { rows(it, c) } <= room(c) }
        if (cols != null) return DayGrid(cols, counts)
        val each = counts.map { rows(it, COLS_MAX) }.toIntArray()
        while (each.sum() > room(COLS_MAX) && each.any { it > 1 }) each[each.indices.maxBy { each[it] }]--
        return DayGrid(COLS_MAX, counts.mapIndexed { i, n -> minOf(n, each[i] * COLS_MAX) })
    }

    /** [s] of [of] as a picture others see: no "you", and always from when. */
    fun still(s: Scene, of: TemporalAccessor, running: Boolean): Still {
        val period = name(of) + if (running) " so far" else ""
        fun made(head: String, kind: String, at: String? = period) = Still(head, at, "WeTune ${name(of)} $kind.png")
        return when (s) {
            is Scene.Song -> made("Most played song", "song")
            is Scene.Artist -> made("Most played artist", "artist")
            is Scene.Day -> made("Longest day", "longest day")
            is Scene.Months -> made(s.why, "months")
            is Scene.End -> made(s.why, "summary", (of as? YearMonth)?.let { "${it.year}" }) // it says the month or year itself
        }
    }
    /** The song's line without "Your". */
    fun stillLine(s: Scene.Song): String = s.line.removePrefix("Your ").replaceFirstChar { it.uppercase() }

    /** "Four, from your January"; "Your month in four moments". */
    private val WORDS = listOf("none", "one", "two", "three", "four")
    fun tileLine(n: Int, of: TemporalAccessor): String = "${WORDS[n].replaceFirstChar { it.uppercase() }}, from your ${DayText.name(of)}"
    fun cardLine(n: Int, of: TemporalAccessor): String = "Your ${if (of is Year) "year" else "month"} in ${WORDS[n]} moment${if (n == 1) "" else "s"}"
    /** "December so far". */
    fun soFar(of: TemporalAccessor): String = "${DayText.name(of)} so far"
    fun cardTitle(of: TemporalAccessor, running: Boolean): String = if (running) "Your ${soFar(of)}" else "Your ${DayText.name(of)} is ready"
}

/** [of]'s moments, worked out off the main thread; null: not yet (or no [days]). */
@Composable
internal fun rememberRecap(days: Days?, of: TemporalAccessor?): List<Moment>? {
    val made by produceState<Pair<TemporalAccessor, List<Moment>>?>(null, days, of) {
        if (days != null && of != null) value = of to withContext(Dispatchers.Default) { RecapPick.moments(days, of) { name -> Sync.artists.firstOrNull { it.title.equals(name, ignoreCase = true) }?.art } }
    }
    return made?.takeIf { it.first == of }?.second
}

/** One of Home's cards: what it's about and its moments; [running]: so far. */
internal class Ready(val of: TemporalAccessor, val list: List<Moment>, val running: Boolean) {
    /** The card's place in the row: the ready one is another card than the one so far. */
    val id: String = RecapPick.cardKey(of, running)
}

/** Home's cards, if any. [wait]: not known yet, so the row isn't shown first and a card pushed in before it. */
internal class ReadyState(val ready: List<Ready>, val wait: Boolean)

@Composable
internal fun rememberReady(): ReadyState {
    if (!RecapPick.cardWeek(rememberToday())) return ReadyState(emptyList(), false)
    val days = rememberDays() ?: return ReadyState(emptyList(), true)
    val cards = RecapPick.cards(days, Moments.opened).map { of -> key(of) { of to rememberRecap(days, of) } }
    return ReadyState(cards.mapNotNull { (of, list) -> list?.let { Ready(of, it, RecapPick.running(of, days.today)) } }, cards.any { it.second == null })
}

/** [list], [of]'s moments ([running]: so far), in the viewer; [card]: Home's card this uses up ([RecapPick.opens]). [seeDays]: where "See your days" goes; from the days' own page, nowhere: closing is enough. */
internal fun openRecap(of: TemporalAccessor, running: Boolean, card: String?, list: List<Moment>, openRoom: () -> Unit, sheets: Sheets?, seeDays: () -> Unit = {}) {
    if (list.isEmpty()) return
    MomentsSound.turnOn(AudioOwner.VIEWER) // it opens with sound, as from a card
    val opened = { card?.let(Moments::markOpened); Unit }
    MomentOverlay.shown = MomentOverlay.Shown(list, 0, openRoom, onClose = { MomentsSound.stop(); opened() }, sheets = sheets, onSeen = opened, seeDays = seeDays, of = of, running = running)
}
