package com.wetune

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import com.wetune.ui2.EqLook
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

class EqualizerTest {
    private val all12 = List(10) { 12 }

    @After fun off() { EqProcessor.target = null }

    private fun eq(rate: Int = 48_000, ch: Int = 2, gains: List<Int>? = null) = EqProcessor().apply {
        EqProcessor.target = gains
        configure(AudioProcessor.AudioFormat(rate, ch, C.ENCODING_PCM_16BIT)); flush()
    }

    private fun EqProcessor.run(pcm: ShortArray, piece: Int = 1920): ShortArray {
        val out = ShortArray(pcm.size); var n = 0
        for (from in pcm.indices step piece) {
            val len = minOf(piece, pcm.size - from)
            val b = ByteBuffer.allocateDirect(len * 2).order(ByteOrder.nativeOrder())
            for (i in 0 until len) b.putShort(pcm[from + i])
            b.flip(); queueInput(b)
            assertEquals(0, b.remaining())
            val o = output
            while (o.hasRemaining()) out[n++] = o.short
        }
        assertEquals("as many samples out as in", pcm.size, n)
        return out
    }

    private fun sine(hz: Double, amp: Double, rate: Int = 48_000, frames: Int = rate, ch: Int = 2) = ShortArray(frames * ch) { (amp * sin(2 * PI * hz * (it / ch) / rate)).roundToInt().toShort() }
    private fun level(s: ShortArray) = sqrt((s.size / 2 until s.size).sumOf { s[it].toDouble().pow(2) } / (s.size / 2))
    private fun top(s: ShortArray, from: Int = s.size / 2) = (from until s.size).maxOf { abs(s[it].toInt()) }
    /** The biggest bend between three samples of the left channel. */
    private fun kink(s: ShortArray) = (4 until s.size step 2).maxOf { abs(s[it] - 2 * s[it - 2] + s[it - 4]) }

    @Test fun offAndFlatAreBitExact() {
        val noise = Random(1).let { r -> ShortArray(9_600) { r.nextInt(-32768, 32768).toShort() } }
        for (g in listOf(null, Eq.FLAT)) assertArrayEquals(noise, eq(gains = g).run(noise))
        // and again once it was on
        for (loud in listOf(noise, sine(1000.0, 8_260.0))) { // far over full scale, and only just
            val p = eq(gains = List(10) { if (it == 5) 12 else 0 }); p.run(loud)
            EqProcessor.target = null
            p.run(ShortArray(192_000)) // the limiter lets go
            assertArrayEquals(noise, p.run(noise))
        }
    }

    private fun heard(gains: List<Int>, hz: Double, rate: Int = 48_000) = sine(hz, 6_000.0, rate).let { 20 * log10(level(eq(rate, gains = gains).run(it)) / level(it)) }

    @Test fun eachBandDoesWhatItSaysAndLeavesTheOthers() {
        for (rate in listOf(44_100, 48_000, 96_000)) for (i in 0 until 10) for (db in listOf(-12, 6, 12)) {
            val g = List(10) { if (it == i) db else 0 }
            assertEquals("${Eq.HZ[i]} Hz at $rate, $db dB", db.toDouble(), heard(g, Eq.HZ[i], rate), 0.05)
        }
        for (i in 0 until 10) for (o in 0 until 10) if (abs(i - o) >= 2)
            assertEquals("${Eq.HZ[o]} Hz with ${Eq.HZ[i]} up", 0.0, heard(List(10) { if (it == i) 6 else 0 }, Eq.HZ[o]), 0.35)
    }

    @Test fun anOwnPresetSoundsAsItsNumbersSay() {
        val s = EqState.of(true, "Car", "", """[{"n":"Car","g":[0,6,0,0,0,-9,0,0,3,0]}]""")
        for (i in listOf(1, 5, 8)) assertEquals("${Eq.HZ[i]} Hz", s.gains[i].toDouble(), heard(s.gains, Eq.HZ[i]), 0.35)
    }

    @Test fun aFullScaleSongAtFullBoostNeverClipsOrJumps() {
        for (hz in listOf(31.25, 100.0, 1000.0, 7000.0)) {
            val tone = sine(hz, 32_767.0)
            val out = eq(gains = all12).run(tone)
            assertTrue("$hz Hz: ${top(out, 0)}", top(out, 0) <= 32_767)
            // a clipped tone would be louder than a clean one that just reaches full scale; the limiter may hold up to 1 % (0.09 dB) under it
            val off = 20 * log10(level(out) / level(tone))
            assertTrue("$hz Hz stays a clean tone: $off dB", off in -0.09..0.05)
            val steepest = (2 until out.size).maxOf { abs(out[it] - out[it - 2]) }
            assertTrue("$hz Hz: a step of $steepest", steepest <= 32_767 * 8 * 2 * PI * hz / 48_000 + 2) // 8: the most the bands add up to
        }
        val noise = Random(2).let { r -> ShortArray(96_000) { r.nextInt(-32768, 32768).toShort() } }
        assertTrue(top(eq(gains = all12).run(noise), 0) <= 32_767)
    }

    @Test fun theLimiterLetsGoSmoothlyAndHoldsBothSidesAlike() {
        val g = List(10) { if (it == 5) 12 else 0 }
        val loud = sine(1000.0, 30_000.0, frames = 9_600); val quiet = sine(1000.0, 3_000.0, frames = 96_000)
        val out = eq(gains = g).run(loud + quiet).copyOfRange(loud.size, loud.size + quiet.size)
        val waves = (0 until 1_000).map { w -> (0 until 96).maxOf { abs(out[w * 96 + it].toInt()) } }.drop(10) // a wave each, past the filter's own ringing
        assertTrue("never a step in loudness", waves.zipWithNext().all { (a, b) -> b >= a - 2 && b <= a * 1.04 + 2 })
        assertEquals("back at the slider's level", 12.0, 20 * log10(level(out) / level(quiet)), 0.05)
        // the right side is half as loud as the left before and after
        val wide = sine(1000.0, 30_000.0).also { for (i in 1 until it.size step 2) it[i] = (it[i] / 2).toShort() }
        val o = eq(gains = g).run(wide)
        for (i in o.size / 2 until o.size step 2) assertEquals(o[i] / 2.0, o[i + 1].toDouble(), 3.0)
    }

    @Test fun cutsAreNeverLimited() {
        val tone = sine(1000.0, 32_767.0)
        val cut = List(10) { if (it == 1) -12 else 0 }
        assertEquals(0.0, 20 * log10(level(eq(gains = cut).run(tone)) / level(tone)), 0.05)
        assertEquals("Songs play as recorded", EqLook.note(EqState(false, "More bass", null, emptyList())))
    }

    @Test fun aChangeNeverClicks() {
        val tone = sine(100.0, 6_000.0, frames = 24_000) // stays under full scale when boosted: the glide alone
        val still = kink(tone)
        val p = eq()
        val out = p.run(tone.copyOf(9_600)) + run { EqProcessor.target = listOf(0, 12, 12, 0, 0, 0, 0, 0, 0, 0); p.run(tone.copyOfRange(9_600, 28_800)) } + run { EqProcessor.target = null; p.run(tone.copyOfRange(28_800, 48_000)) }
        assertTrue("${kink(out)} against $still", kink(out) <= still * 2 + 4)
    }

    @Test fun albumSongsThatRunIntoEachOtherStayWhole() {
        val g = Eq.BUILT_IN[1].gains; val tone = sine(62.5, 8_000.0)
        val whole = eq(gains = g).run(tone)
        val p = eq(gains = g)
        val a = p.run(tone.copyOf(48_000))
        p.queueEndOfStream(); p.configure(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT)); p.flush()
        assertArrayEquals(whole, a + p.run(tone.copyOfRange(48_000, tone.size)))
    }

    @Test fun oddFormats() {
        eq(8_000, 1, all12).run(sine(440.0, 9_000.0, 8_000, ch = 1), 700) // most bands are above what 8 kHz can hold
        eq(192_000, 6, all12).run(sine(440.0, 9_000.0, 192_000, 9_600, 6), 600)
        val p = EqProcessor().apply { configure(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_FLOAT)); flush() }
        assertTrue("left out, never an error", !p.isActive)
    }

    // ---- presets ----

    private val start = EqState(true, "More bass", null, emptyList())

    @Test fun saveRenameUpdateDelete() {
        val moved = start.moved(0, 9)
        assertEquals("", moved.preset); assertEquals(Eq.YOURS, moved.name); assertEquals(9, moved.gains[0])
        assertEquals("a built-in never changes", 5, Eq.BUILT_IN[1].gains[0])
        assertEquals("a move to where it is changes nothing", start, start.moved(0, 5))
        val saved = moved.saved("  Evening   drive ")
        assertEquals("Evening drive", saved.preset); assertEquals(moved.gains, saved.gains); assertNull(saved.custom)
        val updated = saved.moved(1, -3).saved("Evening drive")
        assertEquals(1, updated.own.size); assertEquals(-3, updated.gains[1])
        assertEquals("undo: the old curve is back, the new one unsaved", saved.gains, updated.unsaved("Evening drive", saved.moved(1, -3)).own[0].gains)
        assertEquals(-3, updated.unsaved("Evening drive", saved.moved(1, -3)).gains[1])
        val renamed = updated.renamed("Evening drive", "Car")
        assertEquals("Car", renamed.preset); assertEquals(updated.gains, renamed.gains)
        val gone = renamed.deleted("Car")
        assertEquals(Eq.AS_RECORDED, gone.preset); assertTrue(gone.own.isEmpty())
        assertEquals(renamed, gone.restored("Car", renamed))
        assertEquals("something else picked since stays", "Warmer", gone.pick("Warmer").restored("Car", renamed).preset)
    }

    @Test fun theUnsavedCurveOutlivesOtherPicks() {
        val s = start.moved(3, 7).pick("Brighter")
        assertEquals(7, s.pick("").gains[3])
    }

    @Test fun names() {
        val own = listOf(EqPreset("Car", all12))
        listOf("", "   ", "x".repeat(31), "car", " Car ", "more BASS", "your curve").forEach { assertNotNull(it, Eq.nameError(it, own)) }
        listOf("Car 2", "x".repeat(30), "இரவு").forEach { assertNull(it, Eq.nameError(it, own)) }
    }

    @Test fun storedAndRestored() {
        val own = listOf(EqPreset("Say \"hi\", ok", listOf(-12, -1, 0, 1, 2, 3, 4, 5, 6, 12)), EqPreset("Car", all12))
        val file = settingsJson(mapOf("eq_own" to Eq.json(own), "eq_on" to true, "eq_preset" to "Car"))
        val v = parseSettingsJson(file, mapOf("eq_own" to 's', "eq_on" to 'b', "eq_preset" to 's'))
        assertEquals(EqState(true, "Car", null, own), EqState.of(v["eq_on"] as Boolean, v["eq_preset"] as String, "", v["eq_own"] as String))
        assertEquals("this phone's own ones stay", listOf("Say \"hi\", ok", "Car", "Home"), Eq.presets(Eq.merged(Eq.json(own), Eq.json(listOf(EqPreset("CAR", Eq.FLAT), EqPreset("Home", Eq.FLAT))))).map { it.name })
        assertEquals("", Eq.json(emptyList()))
    }

    @Test fun badStoredData() {
        for (bad in listOf("", "x", "{}", "[1,null,{}]", """[{"n":"A"}]""", """[{"n":"A","g":[1,2]}]""", """[{"n":" ","g":[0,0,0,0,0,0,0,0,0,0]}]""", """[{"n":"A","g":[0,0,0,"x",0,0,0,0,0,0]}]""", """[{"n":"Warmer","g":[0,0,0,0,0,0,0,0,0,0]}]"""))
            assertEquals(bad, emptyList<EqPreset>(), Eq.presets(bad))
        assertEquals(listOf(12, -12, 3, 0, 0, 0, 0, 0, 0, 0), Eq.presets("""[{"n":"A","g":[99,-1e9,2.6,0,0,0,0,0,0,0]},{"n":"a","g":[0,0,0,0,0,0,0,0,0,0]}]""").single().gains)
        for (bad in listOf("", "1,2", "a,b,c,d,e,f,g,h,i,j", "0,0,0,0,0,0,0,0,0,0,0", "0,0,0,0,NaN,0,0,0,0,0")) assertNull(bad, Eq.curve(bad))
        assertEquals(Eq.AS_RECORDED, EqState.of(true, "Gone", "bad", "bad").preset)
        assertEquals("", EqState.of(true, "Gone", "1,0,0,0,0,0,0,0,0,0", "").preset)
        assertEquals(Eq.FLAT, EqState.of(true, "", "", "").gains)
    }

    @Test fun theLineNeverSwingsPastItsPoints() {
        assertEquals(0f, EqLook.slopes(floatArrayOf(0f, 5f, 0f))[1], 0f)
        assertEquals("−3", EqLook.db(-3)); assertEquals("+3", EqLook.db(3)); assertEquals("0", EqLook.db(0))
        assertEquals("62 Hz", EqLook.hz(1)); assertEquals("16 kHz", EqLook.hz(9))
    }
}
