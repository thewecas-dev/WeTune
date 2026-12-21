package com.wetune

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The volume curves of a switch between two songs, and of a song's loudness settling. Pure, so they're tested. */
internal object Fades {
    const val SKIP = 550L // a switch by hand: as long as a seek's fade out + in (250 + 300 ms)
    const val WAIT = 3_000L // a switch by hand whose new song still isn't sounding by then: the old one fades away
    const val GLIDE = 800L // a song's loudness learnt while it plays
    private const val DIP = 0.5f // a switch by hand: the old song steps back to this at once, so the tap is heard

    /**
     * (old song, new song), each 0..1. The old one holds while the new one loads ([waited] ms); the overlap runs on what
     * the new song has really played ([sounded] ms), so there's no hole and it never comes in at full volume.
     */
    fun cross(waited: Long, sounded: Long, fadeMs: Long, byHand: Boolean): Pair<Float, Float> {
        val hold = if (!byHand) 1f else (1f - (1f - DIP) * part(waited, SKIP)) * (1f - part(waited - WAIT, SKIP))
        val f = part(sounded, fadeMs) * PI / 2 // equal power: the pair stays as loud as one song
        return hold * cos(f).toFloat().coerceAtLeast(0f) to sin(f).toFloat()
    }

    /** How far through [ms] a fade [t] ms old is, 0..1. */
    fun part(t: Long, ms: Long): Float = (t / ms.toFloat()).coerceIn(0f, 1f)
}
