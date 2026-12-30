package com.wetune.ui2.kit

import android.content.SharedPreferences
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

/** A face on a picture: its middle ([x], [y]) and size in the picture's own width and height (0 … 1), and how sure it is (0 … 1). */
data class Face(val x: Float, val y: Float, val w: Float, val h: Float, val score: Float)

/**
 * Finds faces on a small copy of a cover: YuNet (2023 March, MIT, assets/faces.bin), a net so small (53,000 numbers) that it runs in plain Kotlin:
 * no library, no Google services, no network. Its five face points are left out. About 55 ms on one core of the test phone, so only on [com.wetune.ui.CoverTone.quiet],
 * once per picture; let it go after use. Not for two threads at once. Pure, so it's tested.
 */
class FaceFinder(weights: ByteArray) {
    /** One layer: each of its [out] planes is a sum over [per] numbers, plus [add]. */
    private class Layer(val out: Int, val per: Int, val by: FloatArray, val add: FloatArray)
    /** Mixes the planes at each pixel, then looks at each plane's 3 × 3 neighbours. */
    private class Unit2(val mix: Layer, val near: Layer)
    private class Planes(val n: Int, val w: Int, val h: Int, val v: FloatArray = FloatArray(n * w * h))

    private val file = ByteBuffer.wrap(weights).order(ByteOrder.LITTLE_ENDIAN)
    private val first = layer(16, 27)
    private val body = listOf(unit(16, 16), unit(16, 16), unit(16, 32), unit(32, 32), unit(32, 64)) + List(6) { unit(64, 64) }
    private val necks = List(3) { unit(64, 64) } // for steps of 32, 16, 8 px
    private val sure = List(3) { unit(64, 1) }; private val box = List(3) { unit(64, 4) }; private val there = List(3) { unit(64, 1) } // for 8, 16, 32
    init { require(!file.hasRemaining()) { "faces.bin" } }

    /** A plane's numbers are kept as bytes with one scale. */
    private fun layer(out: Int, per: Int): Layer {
        val by = FloatArray(out * per)
        for (o in 0 until out) { val scale = file.float; for (i in 0 until per) by[o * per + i] = file.get() * scale }
        return Layer(out, per, by, FloatArray(out) { file.float })
    }
    private fun unit(from: Int, to: Int) = Unit2(layer(to, from), layer(to, 9))

    /** The faces on [px] ([w] × [h], best with its longer side at [SIDE]), at least [least] sure, the surest first. */
    fun find(px: IntArray, w: Int, h: Int, least: Float = SURE): List<Face> {
        val a = body[0].on(enter(px, w, h)).half()
        val b = body[4].on(body[3].on(body[2].on(body[1].on(a)))).half()
        val s8 = body[6].on(body[5].on(b))
        val s16 = body[8].on(body[7].on(s8.half()))
        val n32 = necks[0].on(body[10].on(body[9].on(s16.half())))
        val n16 = necks[1].on(s16.plus(n32))
        val n8 = necks[2].on(s8.plus(n16))
        val all = ArrayList<Face>()
        listOf(n8, n16, n32).forEachIndexed { l, p ->
            val step = 8 shl l; val size = p.w * p.h
            val s = sure[l].on(p, false).v; val t = there[l].on(p, false).v; val r = box[l].on(p, false).v
            for (i in 0 until size) {
                val score = sqrt(sigmoid(s[i]) * sigmoid(t[i]))
                if (score >= least) all += Face(
                    (i % p.w + r[i]) * step / w, (i / p.w + r[size + i]) * step / h,
                    exp(r[2 * size + i]) * step / w, exp(r[3 * size + i]) * step / h, score,
                )
            }
        }
        all.sortByDescending { it.score }
        val kept = ArrayList<Face>()
        for (f in all) if (kept.none { same(it, f) }) kept += f
        return kept
    }

    /** The picture as the net takes it (blue, green, red; filled up with black to whole steps of 32), through its first layer: half the size. */
    private fun enter(px: IntArray, w: Int, h: Int): Planes {
        val fw = (w + 31) / 32 * 32; val fh = (h + 31) / 32 * 32
        val o = Planes(first.out, fw / 2, fh / 2); val row = fw + 2 // a pixel of black round it
        val src = FloatArray(3 * row * (fh + 2))
        for (y in 0 until h) for (x in 0 until w) {
            val p = px[y * w + x]; val at = ((y + 1) * row + x + 1) * 3
            src[at] = (p and 0xFF).toFloat(); src[at + 1] = (p shr 8 and 0xFF).toFloat(); src[at + 2] = (p shr 16 and 0xFF).toFloat()
        }
        for (c in 0 until o.n) {
            val k = FloatArray(27) { first.by[c * 27 + it % 3 * 9 + it / 3] } // as src lies: colours beside each other
            for (y in 0 until o.h) for (x in 0 until o.w) {
                var s = first.add[c]
                for (j in 0 until 3) { val at = ((y * 2 + j) * row + x * 2) * 3; for (i in 0 until 9) s += src[at + i] * k[j * 9 + i] }
                o.v[(c * o.h + y) * o.w + x] = if (s > 0f) s else 0f
            }
        }
        return o
    }

    private fun Unit2.on(p: Planes, cut: Boolean = true): Planes {
        val w = p.w; val h = p.h; val m = FloatArray(mix.out * w * h); val o = Planes(near.out, w, h)
        for (y in 0 until h) for (c in 0 until mix.out) {
            val to = (c * h + y) * w
            m.fill(mix.add[c], to, to + w)
            for (i in 0 until p.n) add(m, to, p.v, (i * h + y) * w, w, mix.by[c * p.n + i])
        }
        for (c in 0 until near.out) for (y in 0 until h) {
            val to = (c * h + y) * w
            o.v.fill(near.add[c], to, to + w)
            for (j in 0 until 3) {
                val from = (c * h + y + j - 1) * w
                if (y + j - 1 !in 0 until h) continue
                val at = (c * 3 + j) * 3
                add(o.v, to + 1, m, from, w - 1, near.by[at])
                add(o.v, to, m, from, w, near.by[at + 1])
                add(o.v, to, m, from + 1, w - 1, near.by[at + 2])
            }
            if (cut) for (x in to until to + w) if (o.v[x] < 0f) o.v[x] = 0f
        }
        return o
    }

    /** All the work is in this one loop, kept so plain that Android runs it four at a time. */
    private fun add(to: FloatArray, t: Int, from: FloatArray, f: Int, n: Int, by: Float) { for (i in 0 until n) to[t + i] += from[f + i] * by }

    private fun Planes.half() = Planes(n, w / 2, h / 2).also { o ->
        for (c in 0 until n) for (y in 0 until o.h) for (x in 0 until o.w) {
            val a = (c * h + y * 2) * w + x * 2
            o.v[(c * o.h + y) * o.w + x] = maxOf(maxOf(v[a], v[a + 1]), maxOf(v[a + w], v[a + w + 1]))
        }
    }

    /** With [half]'s, half the size, over it. */
    private fun Planes.plus(half: Planes) = Planes(n, w, h).also { o ->
        for (c in 0 until n) for (y in 0 until h) for (x in 0 until w) { val i = (c * h + y) * w + x; o.v[i] = v[i] + half.v[(c * half.h + y / 2) * half.w + x / 2] }
    }

    private fun sigmoid(x: Float) = 1f / (1f + exp(-x))
    private fun same(a: Face, b: Face): Boolean {
        val w = minOf(a.x + a.w / 2, b.x + b.w / 2) - maxOf(a.x - a.w / 2, b.x - b.w / 2)
        val h = minOf(a.y + a.h / 2, b.y + b.h / 2) - maxOf(a.y - a.h / 2, b.y - b.h / 2)
        return w > 0f && h > 0f && w * h > 0.3f * (a.w * a.h + b.w * b.h - w * h)
    }

    companion object {
        const val SIDE = 320
        const val SURE = 0.55f // on 131 covers: 94 of 103 main faces found; one of the 28 without a face had one
    }
}

/** What's found on a picture [aspect] times as wide as tall: its own, whatever frame it's shown in. As [text] on disk. */
class Faces(val aspect: Float, val all: List<Face>) {
    /** Where a frame [tall] times as tall as wide has its middle on it. */
    fun middle(tall: Float) = FaceCrop.middle(all, 1f / (aspect * tall), aspect)
    fun text() = (listOf(aspect) + all.flatMap { listOf(it.x, it.y, it.w, it.h, it.score) }).joinToString(" ")

    companion object {
        fun of(text: String): Faces = text.split(' ').map { it.toFloat() }.let { n -> Faces(n[0], n.drop(1).chunked(5) { (x, y, w, h, s) -> Face(x, y, w, h, s) }) }
    }
}

/** Every picture's [Faces], once found, by its address without its size. Never cleared by a frame's shape: with one middle per shape, two shapes in turn wiped each other's (2026-12-30, the user: it came and went). */
class FaceBook(private val kept: SharedPreferences) {
    operator fun get(art: String): Faces? = kept.getString(Sleeve.key(art), null)?.let { runCatching { Faces.of(it) }.getOrNull() } // one that can't be read: found again
    operator fun set(art: String, f: Faces) { kept.edit().apply { if (kept.all.size > MOST) clear() }.putString(Sleeve.key(art), f.text()).apply() }
    private companion object { const val MOST = 2_000 }
}

/** Where a cover that loses its sides is cut, so its main face shows (2026-12-29, the user: the largest one comes first). Pure, so it's tested. */
object FaceCrop {
    private const val SMALL = 0.04f // of the picture's height: a smaller face doesn't count…
    private const val SMALL_SQUARE = 0.1f // …nor one under this on a square cover: there it's one of many, or a figure in a scene
    private const val ROOM = 0.25f // beside the main face on a wide picture, of its width: its hair
    private const val AIR = 0.05f // on a square one: only what keeps it off the edge
    private const val CUT = 0.75f // a face with less than this showing is cut
    private const val LARGE = 0.3f // others count from this much of the main one's weight…
    private const val WHOLE = 0.75f // …and on a wide picture where this much of them shows
    private const val WIDE = 1.2f // times as wide as tall: a video's
    private const val STEPS = 100

    /**
     * Where across a picture [aspect] times as wide as tall the middle of what shows lies (0 … 1), [seen] (0 … 1) of its width showing. No face: the middle.
     * A wide picture has its largest face whole and, with others nearly as large that fit beside it, as near the middle as its edges allow. A square cover
     * was laid out round its own middle, its title too: it moves only where its largest face would be cut, by the least that saves it, and only if the
     * large faces show more for it, all told. What's right for a narrow frame is for a wider one too, so one number per cover will do.
     */
    fun middle(faces: List<Face>, seen: Float, aspect: Float): Float {
        if (seen >= 1f) return 0.5f
        val wide = aspect >= WIDE
        val main = faces.filter { it.h >= if (wide) SMALL else SMALL_SQUARE }.maxByOrNull(::weight) ?: return 0.5f
        val all = faces.filter { it === main || weight(it) >= weight(main) * LARGE }
        val half = seen / 2
        if (!wide && shown(main, 0.5f, half) >= CUT) return 0.5f
        val need = minOf(half, main.w * (0.5f + if (wide) ROOM else AIR))
        val lo = (main.x + need - half).coerceIn(half, 1f - half); val hi = (main.x - need + half).coerceIn(half, 1f - half).coerceAtLeast(lo)
        if (!wide) {
            val to = 0.5f.coerceIn(lo, hi)
            fun sum(mid: Float) = all.fold(0f) { s, f -> s + weight(f) * shown(f, mid, half) }
            return if (sum(to) > sum(0.5f)) to else 0.5f
        }
        var best = lo; var most = -1f; var off = 0f
        for (i in 0..STEPS) {
            val mid = lo + (hi - lo) * i / STEPS
            var sum = 0f; var at = 0f
            for (f in all) { val v = weight(f) * if (f === main) 1f else shown(f, mid, half).let { if (it < WHOLE) 0f else it }; sum += v; at += v * f.x }
            val far = abs(mid - at / sum)
            if (sum > most * 1.001f || (sum > most * 0.999f && far < off)) { best = mid; most = sum; off = far }
        }
        return best
    }

    private fun weight(f: Face) = f.w * f.h * f.score
    /** How much of [f] shows (0 … 1). */
    private fun shown(f: Face, mid: Float, half: Float) = ((minOf(f.x + f.w / 2, mid + half) - maxOf(f.x - f.w / 2, mid - half)) / f.w).coerceIn(0f, 1f)
}
