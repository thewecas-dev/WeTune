package com.wetune

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.min

/**
 * A song's tempo, heard on the phone (no service gives one: Spotify's audio features are closed to new apps). Only
 * while Standby's disc turns ([listening]); each song is listened to until it's sure (about 30 s), then the result is
 * kept per song so the next play turns in step at once.
 */
object Tempo {
    /** Standby's disc is turning: only then is the sound looked at. */
    @Volatile var listening = false

    private val main = Handler(Looper.getMainLooper())
    private val prefs by lazy { App.ctx.getSharedPreferences("tempo", Context.MODE_PRIVATE) }
    private val live = androidx.compose.runtime.mutableStateMapOf<String, Float>()

    /** Song [id]'s tempo (BPM) once it's sure enough, else null. Read on the main thread. */
    fun bpm(id: String): Float? = live[id] ?: prefs.getFloat(id, 0f).takeIf { it > 0f }

    /**
     * One player's sound, copied out of its audio chain (the [TeeAudioProcessor] passes every sample on untouched).
     * Runs on the playback thread: a few adds per sample, and a 1024 × 200 autocorrelation every 2 s (well under 1 ms).
     */
    class Tee : TeeAudioProcessor.AudioBufferSink {
        /** The song this player is playing, set on the main thread at each song change. */
        @Volatile var song: String? = null
        private var rate = 0; private var channels = 0; private var encoding = C.ENCODING_INVALID
        private var est: TempoEstimator? = null
        private var estFor: String? = null
        private var known = false

        override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
            rate = sampleRateHz; channels = channelCount; this.encoding = encoding
            est = null; estFor = null // a seek or new format: the beat grid broke, start over
        }

        override fun handleBuffer(buffer: ByteBuffer) {
            if (!listening) return
            val id = song ?: return
            val float = encoding == C.ENCODING_PCM_FLOAT
            if (!float && encoding != C.ENCODING_PCM_16BIT || channels <= 0 || rate < 8000) return
            if (estFor != id) { estFor = id; est = TempoEstimator(rate); known = prefs.contains(id) }
            val e = est ?: return
            if (known || e.done) return
            val b = buffer.order(ByteOrder.nativeOrder())
            val bytes = if (float) 4 else 2
            val frame = bytes * channels
            var i = b.position()
            val end = b.limit() - frame + 1
            while (i < end) {
                var sum = 0f
                for (c in 0 until channels) sum += if (float) b.getFloat(i + c * 4) else b.getShort(i + c * 2) / 32768f
                e.add(sum / channels)
                i += frame
            }
            if (e.fresh) {
                e.fresh = false
                if (e.sure) {
                    val bpm = e.bpm
                    main.post { live[id] = bpm }
                    if (e.done) prefs.edit().putFloat(id, bpm).apply()
                }
            }
        }
    }
}

/**
 * Tempo from sound: an onset envelope at 100 frames/s (rise in loudness of three bands: lows, mids, highs, split by
 * two one-pole filters, no FFT), autocorrelated over the last ~10 s; the beat is the lag between 60 and 200 BPM with
 * the strongest echo (plus half its double), weighed toward 80–160. Re-estimated every 2 s; [bpm] is the median of the
 * last five. Pure, so it's tested on click tracks.
 */
class TempoEstimator(sampleRate: Int) {
    private val hop = maxOf(1, sampleRate / 100)
    private val fps = sampleRate.toFloat() / hop
    private val aLo = 1f - exp(-2.0 * Math.PI * 150 / sampleRate).toFloat()
    private val aHi = 1f - exp(-2.0 * Math.PI * 2500 / sampleRate).toFloat()
    private var lo = 0f; private var hi = 0f
    private var eLo = 0f; private var eMid = 0f; private var eHigh = 0f; private var n = 0
    private var pLo = 0f; private var pMid = 0f; private var pHigh = 0f
    private val env = FloatArray(N)
    private var frames = 0
    private val hist = ArrayDeque<Float>()

    /** A new estimate since this was last cleared. */
    var fresh = false
    var bpm = 0f; private set
    /** The last estimate's beat echo against silence, 0..1. */
    var confidence = 0f; private set
    /** The last three estimates agree (within 3%) and the beat is clear. */
    val sure get() = hist.size >= 3 && confidence >= MIN_CONFIDENCE && hist.takeLast(3).all { kotlin.math.abs(it / bpm - 1f) < 0.03f }
    /** Sure after 30 s: nothing more to learn for this song. */
    val done get() = frames >= DONE_FRAMES && sure

    fun add(x: Float) {
        lo += aLo * (x - lo); hi += aHi * (x - hi)
        val m = hi - lo; val h = x - hi
        eLo += lo * lo; eMid += m * m; eHigh += h * h
        if (++n < hop) return
        val l = ln(eLo / n + 1e-5f); val md = ln(eMid / n + 1e-5f); val hg = ln(eHigh / n + 1e-5f)
        env[frames % N] = maxOf(0f, l - pLo) + maxOf(0f, md - pMid) + maxOf(0f, hg - pHigh)
        pLo = l; pMid = md; pHigh = hg; eLo = 0f; eMid = 0f; eHigh = 0f; n = 0
        frames++
        if (frames >= START_FRAMES && frames % EVERY == 0) estimate()
    }

    private fun estimate() {
        val w = min(frames, N)
        val o = FloatArray(w) { env[(frames - w + it) % N] }
        val mean = o.average().toFloat()
        for (i in o.indices) o[i] -= mean
        val lMin = (fps * 60 / MAX_BPM).toInt()
        val lMax = (fps * 60 / MIN_BPM).toInt() + 1
        val maxL = min(2 * lMax + 1, w / 2)
        val r = FloatArray(maxL + 1)
        for (lag in 0..maxL) {
            var s = 0f
            for (i in lag until w) s += o[i] * o[i - lag]
            r[lag] = s / (w - lag)
        }
        if (r[0] <= 0f) return
        var best = -1; var bestS = 0f
        for (lag in lMin..min(lMax, maxL - 1)) {
            if (r[lag] < r[lag - 1] || r[lag] < r[lag + 1]) continue // peaks only
            val s = (r[lag] + 0.5f * (if (2 * lag <= maxL) r[2 * lag] else 0f)) * prior(60 * fps / lag)
            if (s > bestS) { bestS = s; best = lag }
        }
        if (best < 0) return
        val a = r[best - 1]; val b = r[best]; val c = r[best + 1]
        val d = a - 2 * b + c
        val lag = best + if (d < 0f) (0.5f * (a - c) / d).coerceIn(-0.5f, 0.5f) else 0f
        confidence = (b / r[0]).coerceIn(0f, 1f)
        hist.addLast(60 * fps / lag)
        if (hist.size > 5) hist.removeFirst()
        bpm = hist.sorted()[hist.size / 2]
        fresh = true
    }

    /** Leaning toward 80–160 BPM (a log-normal around 120), so a 174 drum'n'bass reads 87 and a 70 halftime 140 when both are heard alike. */
    private fun prior(bpm: Float): Float { val o = log2(bpm / 120f) / 0.9f; return exp(-0.5f * o * o) }

    companion object {
        const val MIN_BPM = 60f
        const val MAX_BPM = 200f
        const val MIN_CONFIDENCE = 0.1f
        private const val N = 1024 // ~10 s of envelope
        private const val START_FRAMES = 600 // first estimate after 6 s
        private const val EVERY = 200 // then every 2 s
        private const val DONE_FRAMES = 3000 // 30 s
    }
}
