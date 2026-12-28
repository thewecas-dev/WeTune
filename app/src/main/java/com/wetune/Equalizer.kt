package com.wetune

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessorChain
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/** A named curve: [gains] in dB, one per [Eq.HZ] band. */
data class EqPreset(val name: String, val gains: List<Int>)

/** The equalizer's bands, built-in presets, stored forms and filter maths. Pure, so it's tested. */
object Eq {
    val HZ = listOf(31.25, 62.5, 125.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0, 8000.0, 16000.0)
    const val MAX_DB = 12
    const val MAX_NAME = 30
    const val AS_RECORDED = "As recorded"
    const val YOURS = "Your curve" // the unsaved one
    val FLAT = List(HZ.size) { 0 }
    val BUILT_IN = listOf(
        EqPreset(AS_RECORDED, FLAT),
        EqPreset("More bass", listOf(5, 5, 4, 2, 0, 0, 0, 0, 0, 0)),
        EqPreset("Clear voices", listOf(-4, -3, -2, 0, 1, 3, 4, 3, 1, 0)),
        EqPreset("Brighter", listOf(0, 0, 0, 0, 0, 1, 2, 3, 5, 5)),
        EqPreset("Warmer", listOf(1, 2, 3, 3, 1, 0, -1, -2, -3, -3)),
        EqPreset("Quiet listening", listOf(6, 5, 3, 1, 0, 0, 1, 2, 4, 5)),
        EqPreset("Phone speaker", listOf(-8, -6, -2, 1, 2, 2, 2, 3, 2, 1)),
    )

    /** A name as it's kept: trimmed, no line breaks or runs of spaces. */
    fun tidy(name: String) = name.trim().replace(Regex("\\s+"), " ")

    /** Why [name] can't be given to a preset beside [own]; null when it can. */
    fun nameError(name: String, own: List<EqPreset>): String? {
        val n = tidy(name)
        fun taken(by: String) = by.equals(n, ignoreCase = true)
        return when {
            n.isEmpty() -> "Give it a name"
            n.length > MAX_NAME -> "Use $MAX_NAME characters or fewer"
            taken(YOURS) || BUILT_IN.any { taken(it.name) } -> "WeTune already uses this name"
            own.any { taken(it.name) } -> "You already have a preset with this name"
            else -> null
        }
    }

    /** Stored presets read back; an unreadable, wrongly named or doubled one is left out, a gain out of range is held to it. */
    fun presets(json: String): List<EqPreset> {
        val a = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        val out = mutableListOf<EqPreset>()
        for (i in 0 until a.length()) {
            val p = runCatching { a.getJSONObject(i).let { o -> EqPreset(tidy(o.getString("n")), o.getJSONArray("g").let { g -> List(g.length()) { held(g.getDouble(it)) } }) } }.getOrNull()
            if (p != null && p.gains.size == HZ.size && nameError(p.name, out) == null) out += p
        }
        return out
    }

    fun json(presets: List<EqPreset>): String =
        if (presets.isEmpty()) "" else JSONArray(presets.map { JSONObject().put("n", it.name).put("g", JSONArray(it.gains)) }).toString()

    /** A settings file's presets with this phone's own ones kept beside them; for the same name the file's wins. */
    fun merged(file: String, phone: String): String = json((presets(file) + presets(phone)).distinctBy { it.name.lowercase() })

    /** The unsaved curve, "5,5,4,…"; null when there's none or it can't be read. */
    fun curve(csv: String): List<Int>? = csv.split(',').mapNotNull { it.trim().toDoubleOrNull()?.takeIf(Double::isFinite)?.let(::held) }.takeIf { it.size == HZ.size && csv.count { c -> c == ',' } == HZ.size - 1 }

    private fun held(db: Double) = db.roundToInt().coerceIn(-MAX_DB, MAX_DB)

    // ---- the filters: one peaking biquad per band (Audio EQ Cookbook), an octave wide ----

    private const val Q = 1.41

    /** Band [i] can be made at [rate] (16 kHz can't at 32 kHz and below). */
    fun works(i: Int, rate: Int) = HZ[i] < rate * 0.45

    /** b0, b1, b2, a1, a2 for band [i] at [db]. */
    fun coefficients(i: Int, db: Double, rate: Int, into: DoubleArray = DoubleArray(5)): DoubleArray {
        val a = 10.0.pow(db / 40); val w = 2 * PI * HZ[i] / rate
        val al = sin(w) / (2 * Q); val c = cos(w); val a0 = 1 + al / a
        into[0] = (1 + al * a) / a0; into[1] = -2 * c / a0; into[2] = (1 - al * a) / a0; into[3] = into[1]; into[4] = (1 - al / a) / a0
        return into
    }
}

/** The equalizer as the user left it. [preset]: the chosen one's name, "" = [custom], the curve moved by hand and not saved yet. */
data class EqState(val on: Boolean, val preset: String, val custom: List<Int>?, val own: List<EqPreset>) {
    private val chosen get() = (own + Eq.BUILT_IN).firstOrNull { it.name == preset }
    val gains: List<Int> get() = if (preset.isEmpty()) custom ?: Eq.FLAT else chosen?.gains ?: Eq.FLAT
    val name: String get() = preset.ifEmpty { Eq.YOURS }
    val summary: String get() = if (on) "On · $name" else "Off"

    fun pick(name: String) = copy(on = true, preset = name)

    /** Band [i] moved: whatever was chosen stays as it is, the curve becomes the unsaved one. */
    fun moved(i: Int, db: Int): EqState {
        val to = gains.toMutableList().also { it[i] = db.coerceIn(-Eq.MAX_DB, Eq.MAX_DB) }
        return if (to == gains) this else copy(preset = "", custom = to)
    }

    /** The unsaved curve kept as [name], a new preset or one of [own] (its curve replaced), and chosen. */
    fun saved(name: String): EqState {
        val p = EqPreset(Eq.tidy(name), custom ?: return this)
        return copy(preset = p.name, custom = null, own = if (own.any { it.name == p.name }) own.map { if (it.name == p.name) p else it } else listOf(p) + own)
    }

    fun renamed(from: String, to: String): EqState = Eq.tidy(to).let { n ->
        copy(preset = if (preset == from) n else preset, own = own.map { if (it.name == from) it.copy(name = n) else it })
    }

    fun deleted(name: String) = copy(preset = if (preset == name) Eq.AS_RECORDED else preset, own = own.filter { it.name != name })

    /** Undoes [deleted] on whatever has happened since: the preset is back at its place, and chosen if it was ([before]) and nothing else is. */
    fun restored(name: String, before: EqState): EqState {
        val at = before.own.indexOfFirst { it.name == name }
        if (at < 0 || Eq.nameError(name, own) != null) return this
        return copy(own = own.toMutableList().apply { add(at.coerceAtMost(size), before.own[at]) }, preset = if (before.preset == name && preset == Eq.AS_RECORDED) name else preset)
    }

    /** Undoes [saved] over an own preset: its old curve, and the new one unsaved again. */
    fun unsaved(name: String, before: EqState): EqState {
        val was = before.own.firstOrNull { it.name == name } ?: return this
        val back = copy(own = own.map { if (it.name == name) was else it })
        return if (preset == name && custom == null) back.copy(preset = "", custom = before.custom) else back
    }

    fun store() {
        if (Settings.eqOn != on) Settings.eqOn = on
        if (Settings.eqPreset != preset) Settings.eqPreset = preset
        custom?.joinToString(",").orEmpty().let { if (Settings.eqCustom != it) Settings.eqCustom = it }
        if (Eq.presets(Settings.eqOwn) != own) Settings.eqOwn = Eq.json(own)
    }

    companion object {
        /** From the settings (Compose state, so the UI follows). */
        fun now() = of(Settings.eqOn, Settings.eqPreset, Settings.eqCustom, Settings.eqOwn)

        /** Stored values made safe: a preset that isn't there falls back to the unsaved curve, else As recorded. */
        fun of(on: Boolean, preset: String, custom: String, own: String): EqState {
            val c = Eq.curve(custom); val o = Eq.presets(own)
            return EqState(on, if (preset.isNotEmpty() && (o + Eq.BUILT_IN).any { it.name == preset }) preset else if (c != null) "" else Eq.AS_RECORDED, c, o)
        }
    }
}

/**
 * The equalizer in one player's sound: ten biquads, each band as loud as its slider says, and a limiter for the peaks a boost
 * lifts past full scale. Off or flat it hands the samples on untouched. It stays in the chain then, as Media3 only looks at
 * the chain on a seek or a new song.
 * The sink gives its processors 16-bit sound whatever the song is (float output is off).
 */
@OptIn(UnstableApi::class)
class EqProcessor : BaseAudioProcessor() {
    private var aim: List<Int>? = null // the [target] being glided to
    private var from = DoubleArray(BANDS); private var now = DoubleArray(BANDS); private var to = DoubleArray(BANDS)
    private var glided = 1.0 // 0..1 of the way there
    private val k = Array(BANDS) { DoubleArray(5) }
    private var z = Array(0) { DoubleArray(2) } // per channel and band
    private var block = DoubleArray(0) // BLOCK frames, one channel after the other
    private var gain = 1.0; private var held = 0 // the limiter's, and the frames before it lets go
    private var rate = 0; private var channels = 0
    private var ended = false

    override fun onConfigure(f: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat =
        if (f.encoding == C.ENCODING_PCM_16BIT) f else AudioProcessor.AudioFormat.NOT_SET

    override fun onQueueEndOfStream() { ended = true }

    override fun onFlush() {
        // songs that run into each other flush after the stream's end: the sound goes on, so the filters do too
        val goesOn = ended && rate == inputAudioFormat.sampleRate && channels == inputAudioFormat.channelCount
        ended = false
        if (goesOn) return
        rate = inputAudioFormat.sampleRate; channels = inputAudioFormat.channelCount
        z = Array(maxOf(channels, 0) * BANDS) { DoubleArray(2) }
        block = DoubleArray(maxOf(channels, 0) * BLOCK)
        gain = 1.0; held = 0
        glideTo(target); step(1.0)
    }

    private fun glideTo(t: List<Int>?) {
        aim = t
        now.copyInto(from)
        val g = t ?: Eq.FLAT
        for (i in to.indices) to[i] = g[i].toDouble()
        glided = 0.0
    }

    private fun step(by: Double) {
        glided = minOf(1.0, glided + by)
        for (i in now.indices) {
            now[i] = from[i] + (to[i] - from[i]) * glided
            if (rate > 0) Eq.coefficients(i, now[i], rate, k[i])
        }
    }

    /**
     * Turns down only what would pass full scale, all channels alike: at once on a peak, then held and slowly let go.
     * shortcut: no look-ahead, so the first crest of a loud passage is flattened; delay the sound a few ms if that is ever heard.
     */
    private fun limit(frames: Int) {
        if (gain == 1.0 && now.none { it > 0 }) return
        val letGo = exp(-1 / (rate * RELEASE_S))
        for (j in 0 until frames) {
            var peak = 0.0
            for (c in 0 until channels) peak = maxOf(peak, abs(block[c * BLOCK + j]))
            val most = if (peak > FULL) FULL / peak else 1.0
            if (most < 1 && most <= gain * 1.01) { gain = minOf(gain, most); held = (rate * HOLD_S).toInt() } // 1 %: a steady note's crests are never sampled quite alike
            else if (held > 0) held--
            else gain = minOf(most, 1 - (1 - gain) * letGo).let { if (it > 0.9999 && most == 1.0) 1.0 else it }
            for (c in 0 until channels) block[c * BLOCK + j] *= gain
        }
    }

    override fun queueInput(input: ByteBuffer) {
        val n = input.remaining()
        if (n == 0) return
        if (target != aim) glideTo(target)
        val out = replaceOutputBuffer(n)
        if (glided == 1.0 && gain == 1.0 && now.all { it == 0.0 }) {
            z.forEach { it.fill(0.0) }
            out.put(input); out.flip()
            return
        }
        val at = input.position(); val frames = n / 2 / channels
        for (p in 0 until frames step BLOCK) {
            val len = minOf(BLOCK, frames - p)
            if (glided < 1.0) step(len / (rate * GLIDE_S))
            for (c in 0 until channels) {
                val o = c * BLOCK
                for (j in 0 until len) block[o + j] = input.getShort(at + ((p + j) * channels + c) * 2).toDouble()
                for (i in 0 until BANDS) if ((now[i] != 0.0 || from[i] != 0.0 || to[i] != 0.0) && Eq.works(i, rate)) {
                    val (b0, b1, b2, a1, a2) = k[i]
                    val d = z[c * BANDS + i]; var d0 = d[0]; var d1 = d[1]
                    for (j in 0 until len) { val x = block[o + j]; val y = b0 * x + d0; d0 = b1 * x - a1 * y + d1; d1 = b2 * x - a2 * y; block[o + j] = y }
                    d[0] = d0; d[1] = d1
                }
            }
            limit(len)
            for (c in 0 until channels) for (j in 0 until len)
                out.putShort(((p + j) * channels + c) * 2, block[c * BLOCK + j].roundToInt().coerceIn(-32768, 32767).toShort())
        }
        input.position(input.limit())
        out.position(0).limit(n)
    }

    override fun onReset() { rate = 0; channels = 0; ended = false; z = Array(0) { DoubleArray(2) } }

    companion object {
        /** What every player should sound like, null: off. Set by the service from the settings, read by the players' audio threads. */
        @Volatile var target: List<Int>? = null
        private val BANDS = Eq.HZ.size
        private const val BLOCK = 32 // frames between two steps of a glide
        const val GLIDE_S = 0.12 // a change takes this long, so it never clicks
        private const val FULL = 32767.0
        private const val HOLD_S = 0.02 // longer than half a wave of the deepest bass, so a steady note keeps its shape
        private const val RELEASE_S = 0.1
    }
}

/** [chain] with an equalizer of its own at the end: after skip silence, which must hear the song as recorded. */
@OptIn(UnstableApi::class)
internal fun withEqualizer(chain: AudioProcessorChain): AudioProcessorChain = object : AudioProcessorChain by chain {
    private val all = chain.audioProcessors + EqProcessor()
    override fun getAudioProcessors() = all
}
