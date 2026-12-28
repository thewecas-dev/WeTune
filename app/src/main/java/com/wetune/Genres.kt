package com.wetune

import android.content.Context
import com.wetune.youtube.YouTube
import java.time.LocalDate
import kotlin.math.pow

/**
 * How many songs were played by way of each mood or genre page, per day: what orders Home's Moods and genres. The last
 * [DAYS] days are kept, on this phone only.
 */
object GenreLog {
    /** [n] songs of [chip] played on [day] (days since 1970). */
    data class Plays(val day: Long, val n: Int, val chip: YouTube.Chip)

    const val DAYS = 14
    private const val FULL_DAYS = 2 // today and the two days before count fully, then half as much every [HALF] days
    private const val HALF = 2.0
    private val prefs by lazy { App.ctx.getSharedPreferences("genres", Context.MODE_PRIVATE) }

    /** A song from [chip]'s page counted as a play. */
    @Synchronized fun played(chip: YouTube.Chip, day: LocalDate) =
        prefs.edit().putString("plays", write(add(read(prefs.getString("plays", "").orEmpty()), chip, day.toEpochDay()))).apply()

    /** The moods and genres played lately, best first, as [known] has them now. */
    fun top(known: List<YouTube.Chip>, today: LocalDate = LocalDate.now()): List<YouTube.Chip> = rank(read(prefs.getString("plays", "").orEmpty()), known, today.toEpochDay())

    /**
     * YouTube's own id for [c]. A chip of Home's row names the whole row in its params, a slot per chip with the chosen
     * one marked (…ADSgQI… instead of …ABSgQI…), so they change whenever the row does: only the marked slot is its own.
     */
    internal fun key(c: YouTube.Chip): String = c.browseId + ":" + (HOME_SLOT.find(c.params)?.groupValues?.get(1)?.takeIf { c.browseId == "FEmusic_home" } ?: c.params)
    private val HOME_SLOT = Regex("SgQI(..)AD")

    internal fun add(all: List<Plays>, chip: YouTube.Chip, day: Long): List<Plays> {
        val (same, rest) = all.filter { it.day > day - DAYS }.partition { it.day == day && key(it.chip) == key(chip) }
        return rest + Plays(day, same.sumOf { it.n } + 1, chip) // newest last, with YouTube's newest title
    }

    internal fun rank(all: List<Plays>, known: List<YouTube.Chip>, today: Long): List<YouTube.Chip> {
        val now = known.associateBy(::key)
        return all.filter { it.day > today - DAYS }.reversed().groupBy { key(it.chip) }.entries // reversed: the latest first when even
            .sortedByDescending { (_, ps) -> ps.sumOf { it.n * 0.5.pow((today - it.day - FULL_DAYS).coerceAtLeast(0) / HALF) } }
            .map { (k, ps) -> now[k] ?: ps.first().chip }
    }

    /** Home's row: [played] first, then [chips] in YouTube's order. The same mood can come from both of YouTube's lists: once is enough. */
    fun row(played: List<YouTube.Chip>, chips: List<YouTube.Chip>): List<YouTube.Chip> = (played + chips).distinctBy { it.title.lowercase() }

    internal fun write(all: List<Plays>): String = all.joinToString("\n") { listOf(it.day, it.n, it.chip.browseId, it.chip.params, it.chip.title).joinToString("\t") }
    internal fun read(s: String): List<Plays> = s.lines().mapNotNull { l ->
        val f = l.split('\t')
        if (f.size == 5) Plays(f[0].toLongOrNull() ?: return@mapNotNull null, f[1].toIntOrNull() ?: return@mapNotNull null, YouTube.Chip(f[4], f[3], f[2])) else null
    }
}
