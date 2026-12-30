package com.wetune.ui2.np

import com.wetune.ui2.kit.FootArt
import com.wetune.ui2.kit.FootLine
import com.wetune.ui2.kit.HazeMath
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.abs

/**
 * What one looping Canvas looks like all along its [length] (ms), remembered as it first plays (2026-12-30, the user: "when the canvas repeats itself, i
 * dont want the delay"): a small copy ([w] × [h]) of its frame every [STEP_MS], each at its own place in the video. Where a moment and those around it are known the ground is
 * played from here, by the video's position, and nothing is read. Each moment's ground is it and half of either neighbour, so a hard cut
 * is a soft change that has its middle on the cut, and the last moment runs into the first the same way. Pure but for the pictures, so it's tested.
 */
internal class CanvasLine(val length: Long, val w: Int, val h: Int, private val draw: (CanvasFlow) -> CanvasGround) : FootLine {
    constructor(length: Long, shape: CanvasShape) : this(length, shape.w, shape.h, { CanvasGround(it, shape) })

    val size = Math.round(length.toFloat() / STEP_MS).coerceIn(1, MOST)
    private val step = length.toFloat() / size
    private val seen = arrayOfNulls<IntArray>(size)
    private val grounds = arrayOfNulls<CanvasGround>(size) // made only for the videos last shown: six times the size of [seen]
    private val making = Mutex()

    /** Where [ms] is, in moments: 2.5 is half way from the third to the fourth. */
    fun at(ms: Long): Float = (ms.mod(length) / step).coerceAtMost(size - 0.001f)
    /** The moment a frame at [ms] stands for: null too far past its place, or while the last round's last frame still shows. */
    fun slot(ms: Long): Int? = if (ms < 0) null else at(ms).let { a -> a.toInt().takeIf { a - it < LATE } }
    /** How long till the next moment. */
    fun wait(ms: Long): Long = at(ms).let { a -> ((a.toInt() + 1 - a) * step).toLong() + 1 }
    operator fun get(i: Int): IntArray? = seen[i]
    fun note(i: Int, px: IntArray) { if (seen[i] == null) seen[i] = px }
    val whole: Boolean get() = seen.all { it != null }

    /** The grounds at [at] and the [ahead] moments after it are there to be played. */
    fun ready(at: Float, ahead: Int = 1): Boolean = (0..ahead).all { grounds[(at.toInt() + it) % size] != null }
    /** Makes what can be made of the [n] grounds from [from] on. Off the main thread. */
    suspend fun fill(from: Int, n: Int = size) = making.withLock {
        for (i in (from until from + n).map { it % size }) if (grounds[i] == null) {
            currentCoroutineContext().ensureActive()
            val flow = flow(i) ?: continue
            grounds[i] = listOf(grounds[(i + size - 1) % size], grounds[(i + 1) % size]).firstOrNull { it != null && it.flow.same(flow) } ?: draw(flow)
        }
    }
    fun rest() = grounds.fill(null)

    override fun show(at: Float): List<Pair<FootArt, Float>> {
        val i = at.toInt(); val f = at - i
        val a = grounds[i % size]; val b = grounds[(i + 1) % size]
        return if (a == null || b == null || a === b) listOfNotNull((a ?: b)?.let { it.foot to 1f }) else listOf(a.foot to 1f - f, b.foot to f)
    }
    override fun near(a: Float, b: Float): Boolean = abs(a - b).let { minOf(it, size - it) } < 0.1f
    fun ground(at: Float): CanvasGround? = grounds[Math.round(at) % size]

    private fun flow(i: Int): CanvasFlow? = CanvasFlow.mixed(listOf(i + size - 1 to 0.25f, i to 0.5f, i + 1 to 0.25f).flatMap { (j, k) -> (heard(j % size) ?: return null).map { (px, a) -> px to a * k } }, w, h)

    /** What moment [i] says: its frame; in a flash of black or white the frames around that instead. Null: not known yet. */
    private fun heard(i: Int): List<Pair<IntArray, Float>>? {
        val own = seen[i] ?: return null
        if (!CanvasFlow.blank(own)) return listOf(own to 1f)
        fun away(dir: Int): Int { var n = 1; while (n < size) { val px = seen[(i + dir * n).mod(size)] ?: return -n; if (!CanvasFlow.blank(px)) return n; n++ }; return n } // negative: unknown from there on
        val a = away(-1); val b = away(1)
        if ((abs(a) + abs(b) - 1) * step >= FLASH_MS || a >= size) return listOf(own to 1f)
        if (a < 0 || b < 0) return null
        return listOf(seen[(i - a).mod(size)]!! to b / (a + b).toFloat(), seen[(i + b) % size]!! to a / (a + b).toFloat())
    }

    companion object {
        const val STEP_MS = 250
        const val MOST = 120 // moments: of a video longer than 30 s they lie further apart
        const val AHEAD = 4 // this many known ones before the ground is played from here
        private const val LATE = 0.5f
        private const val FLASH_MS = 1_500f // [CanvasFlow.HOLD], in time

        /** Half of [px]'s size, as it's kept: about 7 KB. */
        fun small(px: IntArray, w: Int): IntArray = (w / 2).let { sw -> IntArray(sw * (px.size / w / 2)) { i -> val at = i / sw * 2 * w + i % sw * 2; HazeMath.average(intArrayOf(px[at], px[at + 1], px[at + w], px[at + w + 1])) } }
    }
}

/** The last [MOST] videos' [CanvasLine]s, for the run: about 300 KB for ten seconds, 900 KB at most; the grounds themselves (45 KB a moment) only for the last two. */
internal object CanvasLines {
    private val lines = LinkedHashMap<String, CanvasLine>(16, 0.75f, true) // the last asked for last

    /** The video at [url]'s, as the room shows it now ([shape]); null while its length isn't known. */
    fun of(url: String?, length: Long, shape: CanvasShape): CanvasLine? {
        if (url == null || length <= 0) return null
        val line = lines.getOrPut("$url|$length|$shape") { CanvasLine(length, shape) }
        while (lines.size > MOST) lines.remove(lines.keys.first())
        lines.values.toList().dropLast(2).forEach { it.rest() } // the one before may still show, fading
        return line
    }
    const val MOST = 24
}
