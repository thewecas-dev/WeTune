package com.wetune.ui2.moments

import com.wetune.Playback

/**
 * The ONE owner of "Moments paused the main music" (2026-12-11, the user: the card and the viewer each paused and resumed
 * it on their own, so opening the viewer from an unmuted card resumed the song while the viewer's moment played).
 * A Moments sound [claim]s before it starts: the main music pauses in the same step, so the two never overlap. Each
 * holder [release]s when it stops; the last one out resumes the music it paused, unless the moment's song was [played].
 * Opening the viewer from the card claims for the viewer first, so the card letting go is a hand-off, not a stop.
 * Pure (the main player is passed in), so it's tested.
 */
class AudioOwner(private val mainPlaying: () -> Boolean, private val pause: () -> Unit, private val resume: () -> Unit) {
    private val holders = linkedSetOf<String>()
    var pausedMain = false; private set

    fun claim(who: String) {
        holders += who
        if (mainPlaying()) { pause(); pausedMain = true }
    }

    fun release(who: String) {
        if (!holders.remove(who) || holders.isNotEmpty() || !pausedMain) return
        pausedMain = false
        if (!mainPlaying()) resume()
    }

    /** Play: the moment's song takes over; nothing is resumed later. */
    fun played() { pausedMain = false }

    fun holds(who: String) = who in holders

    companion object {
        const val CARD = "card"
        const val VIEWER = "viewer"
    }
}

val MomentsAudio = AudioOwner({ Playback.wanted }, { if (Playback.wanted) Playback.toggle() }, { if (!Playback.wanted) Playback.toggle() })
