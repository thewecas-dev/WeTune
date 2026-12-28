package com.wetune

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.wetune.sources.Track
import com.wetune.youtube.isVideoArt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Year
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAccessor
import java.util.Locale

/** One song among some listens. */
class Played(val track: Track, val plays: Int, val ms: Long)

/** One artist among some listens: [songs], how many different ones. */
class PlayedArtist(val name: String, val plays: Int, val songs: Int, val ms: Long)

/** What a day's, month's or year's [listens] (oldest first) add up to. */
class Listened(val listens: List<Listen>) {
    val ms: Long = listens.sumOf { it.ms }
    /** Most played first; as many plays: the one heard longer. */
    val songs: List<Played> = listens.groupBy { it.track.id }.values.map { l -> Played(l.last().track, l.size, l.sumOf { it.ms }) }
        .sortedWith(compareByDescending<Played> { it.plays }.thenByDescending { it.ms })
    /** The song whose cover stands for it: the most played with a square cover; only videos played, the top video (its picture is shown whole, 16:9). */
    val face: Played = songs.firstOrNull { it.track.art != null && !isVideoArt(it.track.art) } ?: songs.firstOrNull { it.track.art != null } ?: songs.first()
    val top10: List<Played> = songs.take(10)
    /** Every song once, in the order first played. */
    val inOrder: List<Track> = listens.map { it.track }.distinctBy { it.id }
    /** What "Play this day" queues: [face], the song its sheet shows on top, then the others in order. */
    val fromFace: List<Track> = (listOf(face.track) + inOrder).distinctBy { it.id }
    /** Every artist a song names has its plays; as many plays: the longer heard. Null: no song names one. */
    val artist: PlayedArtist? = listens.flatMap { l -> l.track.artistList.map { it.name to l } }.groupBy({ it.first }, { it.second })
        .map { (n, l) -> PlayedArtist(n, l.size, l.distinctBy { it.track.id }.size, l.sumOf { it.ms }) }.maxWithOrNull(compareBy<PlayedArtist> { it.plays }.thenBy { it.ms })
    /** The day with the most music in time; [Days.day] has what it adds up to. */
    val longestDay: LocalDate = listens.groupBy { it.local.toLocalDate() }.maxBy { (_, l) -> l.sumOf { it.ms } }.key
}

/** "Your days": every recorded listen but podcasts, summed by the date it started on the user's clock at the time. Pure, so it's tested. */
class Days(all: List<Listen>, now: LocalDate) {
    /** The first day recorded: before it nothing is known, so nothing is claimed. */
    val first: LocalDate? = all.minOfOrNull { it.local.toLocalDate() }
    /** Today; later when a flight west turned the clock back past midnight. */
    val today: LocalDate = maxOf(now, all.maxOfOrNull { it.local.toLocalDate() } ?: now)
    private val music = all.filter { it.kind != "episode" }
    val day: Map<LocalDate, Listened> = sums { it.local.toLocalDate() }
    private val month = sums { YearMonth.from(it.local) }
    private val year = sums { Year.from(it.local) }

    private fun <K> sums(of: (Listen) -> K): Map<K, Listened> = music.groupBy(of).mapValues { Listened(it.value) }

    /** The sum of a day (LocalDate), a month (YearMonth) or a year (Year); null: no music. */
    operator fun get(of: TemporalAccessor): Listened? = when (of) { is YearMonth -> month[of]; is Year -> year[of]; else -> day[of] }

    fun counted(d: LocalDate): Boolean = first != null && d in first..today
    fun counted(m: YearMonth): Boolean = first != null && m in YearMonth.from(first)..YearMonth.from(today)
    fun counted(y: Year): Boolean = first != null && y in Year.from(first)..Year.from(today)

    /** The line under a month's (YearMonth) or year's (Year) name. */
    fun line(of: TemporalAccessor): String {
        if (first == null) return "Your days start with the next song you play"
        if (of is YearMonth && of == YearMonth.from(first) && first.dayOfMonth > 1) return "Your days are counted from ${DayText.name(first)}"
        val dates = dates(of)
        val sum = this[of] ?: return "Nothing played"
        val n = dates.count(::counted)
        val soFar = if (dates.last() >= today) " so far" else ""
        return "${DayText.heard(sum.ms)}$soFar · music on ${dates.count { it in day }} of $n day${if (n == 1) "" else "s"}"
    }

    private fun dates(of: TemporalAccessor): List<LocalDate> = if (of is YearMonth) (1..of.lengthOfMonth()).map(of::atDay) else (of as Year).let { y -> (1..y.length()).map(y::atDay) }

    companion object {
        /** Empty places before the 1st in a calendar whose weeks begin on [start]. */
        fun lead(m: YearMonth, start: DayOfWeek): Int = (m.atDay(1).dayOfWeek.value - start.value + 7) % 7
        fun weeks(m: YearMonth, start: DayOfWeek): Int = (lead(m, start) + m.lengthOfMonth() + 6) / 7
    }
}

/** The pages' words, in the app's English. Pure, so it's tested. */
object DayText {
    private fun f(p: String) = DateTimeFormatter.ofPattern(p, Locale.ENGLISH)
    private val DAY = f("EEEE d MMMM"); private val SHORT = f("d MMMM"); private val FULL = f("d MMMM yyyy")
    private val MONTH = f("MMMM"); private val H24 = f("HH:mm"); private val H12 = f("h:mm a")

    fun day(d: LocalDate): String = DAY.format(d)
    fun full(d: LocalDate): String = FULL.format(d)
    fun time(t: LocalDateTime, h24: Boolean): String = (if (h24) H24 else H12).format(t)
    /** "January", "2027", "16 January". */
    fun name(of: TemporalAccessor): String = when (of) { is YearMonth -> MONTH.format(of); is Year -> of.toString(); else -> SHORT.format(of) }
    fun heard(ms: Long): String = (ms / 60_000).coerceAtLeast(1).let { if (it >= 6_000) "${it / 60} h" else if (it >= 60) "${it / 60} h ${it % 60} min" else "$it min" }
    fun plays(n: Int): String = "$n play${if (n == 1) "" else "s"}"
    fun times(n: Int): String = when (n) { 1 -> "once"; 2 -> "twice"; else -> "$n times" }
    /** A play whose details were lost still has its id, so it still plays. */
    fun title(t: Track): String = t.title.ifBlank { "Unknown song" }
}

/** The days as last read, kept so the pages open at once. */
private object DayBook {
    var days by mutableStateOf<Days?>(null)
    suspend fun refresh() {
        days = withContext(Dispatchers.IO) { Days(runCatching { PlayLog.between(LocalDateTime.MIN, LocalDateTime.MAX) }.getOrDefault(emptyList()), LocalDate.now()) }
    }
}

/** Today, followed past midnight (or into another time zone) while the app is open. */
@Composable
fun rememberToday(): LocalDate {
    val life = LocalLifecycleOwner.current
    var day by remember { mutableStateOf(LocalDate.now()) }
    LaunchedEffect(life) { life.repeatOnLifecycle(Lifecycle.State.STARTED) { while (true) { day = LocalDate.now(); delay(30_000) } } }
    return day
}

/** Your days, read again when the page opens, the app comes back, the date changes and the song changes. Null: not read yet. */
@Composable
fun rememberDays(): Days? {
    val life = LocalLifecycleOwner.current
    LaunchedEffect(life, Playback.current?.id, rememberToday()) { life.repeatOnLifecycle(Lifecycle.State.STARTED) { DayBook.refresh() } }
    return DayBook.days
}
