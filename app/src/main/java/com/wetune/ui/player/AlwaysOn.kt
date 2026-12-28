package com.wetune.ui.player

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.wetune.Settings

/**
 * Standby mode: a small, still song card on pure black for leaving the phone playing (the progress glides, the lyric
 * line crossfades, the disc turns; it shifts a few dp each minute against burn-in). Low power: 10 % brightness, nothing
 * moves, no lyrics, the progress steps every 5 s. Portrait and landscape: while it shows, the phone may turn
 * (following its rotation lock), or it's held sideways (Always open in landscape).
 * Settings › Standby: keep the screen on while Now Playing is open, standby after a while without a
 * touch, its look, clock, lyrics, landscape and low power. Or straight away from the Standby segment on the artwork.
 * No buttons: double tap left / middle / right for previous / play-pause / next, triple tap to leave. No swipes.
 */
object AlwaysOn {
    var on by mutableStateOf(false); private set
    /** Last touch anywhere in the app (ms, uptime): the idle timer counts from it. */
    @Volatile var lastTouch = SystemClock.uptimeMillis()

    fun enter() { on = true }
    fun exit() { on = false; lastTouch = SystemClock.uptimeMillis() }

    /** The looks (stable keys: they're saved). Record is the default. */
    val Styles = listOf("record" to "Record", "disc_rising" to "Rising disc", "tiles" to "Tiles", "poster" to "Poster")
    /** The screen while Now Playing is open (Settings › Standby): sleeps, stays on, or stays on and goes to standby after a while. */
    val Screens = listOf("sleeps" to "Sleeps as usual", "on" to "Stays on", "30" to "Goes to Standby after 30 s")
    /** The chosen look; looks from before the redesign read as the nearest new one. */
    val style: String get() = com.wetune.standbyStyleMigration(Settings.aodStyle)
}


/** "7:59 pm" → ("7:59", "pm"); "19:59" → ("19:59", ""). The space before am / pm may be a narrow no-break one. */
internal fun clockParts(time: String): Pair<String, String> {
    val t = time.trim()
    val i = t.indexOfLast { it.isWhitespace() || it == '\u202F' || it == '\u00A0' }
    if (i <= 0) return t to ""
    val tail = t.substring(i + 1)
    return if (tail.isNotEmpty() && tail.none { it.isDigit() }) t.substring(0, i).trim() to tail else t to ""
}

