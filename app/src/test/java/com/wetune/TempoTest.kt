package com.wetune

import com.wetune.ui2.standby.StandbyPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

class TempoTest {
    private val rate = 22_050

    /** [seconds] of a drum loop at [bpm]: hits from [hits] (beat offset → kind), with white noise at [noise]. */
    private fun loop(bpm: Float, seconds: Int, hits: List<Pair<Float, Char>>, barBeats: Int = 4, noise: Float = 0f, seed: Int = 1): FloatArray {
        val out = FloatArray(rate * seconds)
        val rnd = Random(seed)
        val beat = 60f / bpm
        var bar = 0f
        while (bar < seconds) {
            for ((at, kind) in hits) {
                val start = ((bar + at * beat) * rate).toInt()
                for (k in 0 until rate / 8) {
                    val i = start + k
                    if (i !in out.indices) break
                    val t = k.toFloat() / rate
                    out[i] += when (kind) {
                        'k' -> 0.8f * sin(2 * PI * 60 * t).toFloat() * exp(-t * 25)             // kick
                        's' -> 0.5f * (rnd.nextFloat() * 2 - 1) * exp(-t * 30)                  // snare
                        'h' -> 0.2f * (rnd.nextFloat() * 2 - 1) * exp(-t * 120)                 // hat
                        else -> 0.6f * (rnd.nextFloat() * 2 - 1) * exp(-t * 200)                // click
                    }
                }
            }
            bar += barBeats * beat
        }
        if (noise > 0f) for (i in out.indices) out[i] += noise * (rnd.nextFloat() * 2 - 1)
        return out
    }

    private fun clicks(bpm: Float, s: Int = 40, noise: Float = 0f) = loop(bpm, s, listOf(0f to 'c', 1f to 'c', 2f to 'c', 3f to 'c'), noise = noise)

    private fun run(x: FloatArray): TempoEstimator = TempoEstimator(rate).also { e -> x.forEach(e::add) ; println("read ${e.bpm} (confidence ${e.confidence})") }

    /** Same tempo, or twice / half it (the turn is the same either way). */
    private fun near(got: Float, want: Float, tol: Float = 0.02f) = listOf(want, want * 2, want / 2).any { abs(got / it - 1f) < tol }

    @Test fun clickTracksReadTheirTempo() {
        for (bpm in listOf(90f, 120f, 128f)) {
            val e = run(clicks(bpm))
            assertTrue("$bpm read ${e.bpm}", abs(e.bpm / bpm - 1f) < 0.02f)
            assertTrue(e.sure); assertTrue(e.done)
        }
        val dnb = run(clicks(174f))
        assertTrue("174 read ${dnb.bpm}", near(dnb.bpm, 174f)) // 87 is the 80–160 reading
        assertTrue(dnb.bpm in 80f..180f)
    }

    @Test fun drumLoopsWithSwingAndNoise() {
        val beat = listOf(0f to 'k', 1f to 's', 2f to 'k', 3f to 's')
        val hats = (0 until 4).flatMap { listOf(it.toFloat() to 'h', it + 2f / 3f to 'h') } // swung eighths
        for (bpm in listOf(96f, 124f)) {
            val e = run(loop(bpm, 40, beat + hats, noise = 0.05f, seed = bpm.toInt()))
            assertTrue("$bpm swung read ${e.bpm}", near(e.bpm, bpm)); assertTrue(e.sure)
        }
        val e = run(clicks(110f, noise = 0.15f))
        assertTrue("noisy 110 read ${e.bpm}", near(e.bpm, 110f)); assertTrue(e.sure)
    }

    @Test fun halftimeReadsEitherOctaveAndTurnsTheSame() {
        // 140 BPM hats, kick on 1, snare on 3: felt at 70
        val hits = listOf(0f to 'k', 2f to 's') + (0 until 4).map { it.toFloat() to 'h' }
        val e = run(loop(140f, 40, hits, noise = 0.02f))
        assertTrue("halftime read ${e.bpm}", near(e.bpm, 140f)); assertTrue(e.sure)
        assertEquals(StandbyPlan.discTurnS(140f), StandbyPlan.discTurnS(e.bpm), 0.3f)
    }

    @Test fun noiseAndSilenceAreNeverSure() {
        val noise = run(FloatArray(rate * 40).also { val r = Random(7); for (i in it.indices) it[i] = 0.3f * (r.nextFloat() * 2 - 1) })
        assertFalse(noise.sure)
        assertFalse(run(FloatArray(rate * 40)).sure)
    }

    @Test fun firstEstimateWithinTenSeconds() {
        val e = TempoEstimator(rate)
        clicks(120f, s = 10).forEach(e::add)
        assertTrue(e.sure); assertFalse(e.done) // sure early, still listening until 30 s
        assertEquals(120f, e.bpm, 2f)
    }

    @Test fun turnIsAWholePowerOfTwoBeatsNearTwentySeconds() {
        assertEquals(StandbyPlan.DISC_TURN_S, StandbyPlan.discTurnS(null), 0f)
        for (bpm in 60..200) {
            val s = StandbyPlan.discTurnS(bpm.toFloat())
            assertTrue("$bpm → $s", s in 14f..28.4f)
            val beats = s * bpm / 60f
            assertEquals(Integer.highestOneBit(Math.round(beats)).toFloat(), beats, 0.01f)
            assertEquals(s, StandbyPlan.discTurnS(bpm * 2f), 0.01f) // octave errors never show
        }
        assertEquals(16f, StandbyPlan.discTurnS(120f), 0.01f) // 32 beats = 8 bars
    }
}
