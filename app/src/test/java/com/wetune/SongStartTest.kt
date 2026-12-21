package com.wetune

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.exoplayer.audio.SilenceSkippingAudioProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class SongStartTest {
    private val rate = 48_000

    /** Ms of sound left of [pcm] (mono) after [p]. */
    private fun left(pcm: ShortArray, p: SilenceSkippingAudioProcessor): Int {
        p.setEnabled(true); p.configure(AudioProcessor.AudioFormat(rate, 1, C.ENCODING_PCM_16BIT)); p.flush()
        var out = 0
        fun drain() { while (true) { val o = p.output; if (!o.hasRemaining()) return; out += o.remaining(); o.position(o.limit()) } }
        for (from in pcm.indices step 960) {
            val n = minOf(960, pcm.size - from)
            val b = ByteBuffer.allocateDirect(n * 2).order(ByteOrder.nativeOrder())
            for (i in 0 until n) b.putShort(pcm[from + i])
            b.flip()
            while (b.hasRemaining()) { p.queueInput(b); drain() }
        }
        p.queueEndOfStream(); drain()
        return out / 2 * 1000 / rate
    }

    /** Drum strokes every 0.6 s, each ringing away to -52 dB: how "Thaalam Trip" begins. */
    private val strokes = ShortArray(rate * 6) { i ->
        val t = i % (rate * 6 / 10) / rate.toDouble()
        (maxOf(Math.exp(-t * 14), 0.0025) * 30_000 * Math.cos(i * 0.09)).toInt().toShort()
    }

    @Test fun skipSilenceLeavesTheRingBetweenStrokes() {
        assertTrue("Media3's own cuts into it", left(strokes, SilenceSkippingAudioProcessor()) < 5_000)
        assertEquals(6_000, left(strokes, gapsOnly()), 50)
    }

    @Test fun skipSilenceStillShortensARealGap() {
        val gap = ShortArray(rate * 8) { i -> if (i in rate..rate * 7) 0 else (Math.cos(i * 0.09) * 20_000).toInt().toShort() }
        assertTrue(left(gap, gapsOnly()) < 5_000)
    }

    private fun assertEquals(want: Int, got: Int, within: Int) = assertTrue("$got ms, not $want", kotlin.math.abs(got - want) <= within)

    @Test fun theFirstPieceStaysInsideTheFirstMinute() {
        fun url(size: Long, seconds: Double) = "https://rr1---sn-x.googlevideo.com/videoplayback?clen=$size&dur=$seconds"
        assertEquals("160 kbps", Pieces.SIZE, pieceSize(url(2_450_375, 140.8)))
        val low = pieceSize(url(860_499, 140.87)) // 48 kbps
        assertTrue("$low", low * 140.87 / 860_499 in 34.0..36.0)
        assertEquals("no length said", Pieces.SIZE, pieceSize("https://aac.saavncdn.com/1/a.mp4"))
    }

    @Test fun theLogKeepsTheNewestLines() {
        repeat(AudioTrace.KEEP + 5) { AudioTrace.add("line $it") }
        val l = AudioTrace.text().lines()
        assertEquals(AudioTrace.KEEP, l.size)
        assertTrue(l.last().endsWith("line ${AudioTrace.KEEP + 4}"))
    }
}
