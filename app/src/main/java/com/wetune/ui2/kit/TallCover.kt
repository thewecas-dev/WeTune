package com.wetune.ui2.kit

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Paint
import android.os.SystemClock
import android.util.LruCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.size.Size
import coil3.toBitmap
import com.wetune.App
import com.wetune.Motion
import com.wetune.Settings
import com.wetune.sources.Track
import com.wetune.ui.CoverTone
import com.wetune.ui.player.onWifi
import com.wetune.ui2.np.NpLook
import com.wetune.youtube.ArtFallback
import com.wetune.youtube.isVideoArt
import com.wetune.youtube.tinyArt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Now Playing's Full width frame is much taller than wide, so a square cover loses its sides (2026-12-29, the user: it should look like a tall
 * picture, no AI). Here it loses less: only its plain rows (sky, wall, black) grow, those with something on them by [LEAST] at most, and what
 * that gains in height is given back as width. Rows only, so nothing leans or bends. Pure, so it's tested.
 */
object CalmRows {
    const val N = 160 // the rows of the map, and of the copy it's made from
    const val KEEP = 0.8f // the most of the cover's width it goes for
    const val LEAST = 0.04f // what a busy row may grow
    private const val MOST = 1.2f // and a plain one
    private const val CALM = 14f // how much the picture changes along a row: plain under this…
    private const val BUSY = 40f // …and busy from here
    private const val SHARP = 0.07f // judged by this much of the row, where it changes most: a thin line in a plain row counts
    private const val BARE = 5f // …and with nothing on it at all: a floor in soft light changes more
    private const val EMPTY = 0.25f // of a tall picture's height, bare at its foot: too much…
    private const val MORE = 0.15f // …where the square cover has this much less of it
    private const val NEAR = 5 // rows: a row grows no more than any this near may, so nothing busy is caught and no step shows

    /** The map: the cover [tall] times its own height, its row j (of [N]) starting [at] j, 0 … 1 down the frame. */
    class Rows(val tall: Float, val at: FloatArray) {
        /** Where in the cover (0 … 1) the row shown at [y] (0 … 1) comes from. */
        fun from(y: Float): Float {
            val i = at.binarySearch(y).let { if (it >= 0) it else -it - 2 }.coerceIn(0, N - 1)
            return ((i + (y - at[i]) / (at[i + 1] - at[i])) / N).coerceIn(0f, 1f)
        }
    }

    /** The map for a picture ([px]: its copy, [w] × [N]) in a frame [ratio] times as tall as wide, its middle at [mid]: as much width as its plain rows can pay for. */
    fun rows(px: IntArray, w: Int, ratio: Float, mid: Float = TallCover.MID): Rows {
        val steps = steps(px, w)
        var k = minOf(KEEP, w / N.toFloat() * 0.95f) // a picture narrower than square still fills the frame
        while (ratio * k > 1f) {
            val busy = busy(steps, w, k, mid)
            val calm = near(FloatArray(N) { LEAST + (MOST - LEAST) * (1f - smoother((busy[it] - CALM) / (BUSY - CALM))) })
            val a = (ratio * k - 1f) / calm.average().toFloat() // of what they may grow, what's needed
            if (a <= 1f) {
                val at = FloatArray(N + 1)
                for (y in 0 until N) at[y + 1] = at[y] + 1f + calm[y] * a
                val all = at[N]
                for (y in 0..N) at[y] = at[y] / all
                return Rows(ratio * k, at)
            }
            k -= 0.01f
        }
        return Rows(1f, FloatArray(N + 1) { it / N.toFloat() })
    }

    /** [px] ([sw] × [h], the whole picture) as a frame [w] wide and [h] tall shows it: its rows by [rows], its [mid] in the middle, its sides carried on. What the surface under it is made from ([CoverTail]): that one is wider than what shows of the cover, [seen] (0 … 1) of it, and lies under it column by column. */
    fun frame(px: IntArray, sw: Int, h: Int, rows: Rows?, w: Int, mid: Float = TallCover.MID, seen: Float = 1f): IntArray {
        val left = TallCover.left(mid, w * seen, sw.toFloat()) + w * (1f - seen) / 2
        val col = IntArray(w) { x -> (x - left + 0.5f).toInt().coerceIn(0, sw - 1) }
        return IntArray(w * h).also { out ->
            for (y in 0 until h) {
                val s = if (rows == null) y.toFloat() else (rows.from((y + 0.5f) / h) * h - 0.5f).coerceIn(0f, h - 1f); val a = s.toInt(); val b = minOf(h - 1, a + 1)
                for (x in 0 until w) out[y * w + x] = CoverTail.mix(px[a * sw + col[x]], px[b * sw + col[x]], s - a)
            }
        }
    }

    /** How much of a picture's height is bare at its foot, seen [k] of its height wide round its middle. */
    private fun bare(px: IntArray, w: Int, k: Float): Float = busy(steps(px, w), w, k, TallCover.MID).let { b -> (N - 1 - b.indexOfLast { it > BARE }) / N.toFloat() }

    /**
     * Whether [tall] ([tw] × [N]) mostly gains an empty foot over [square] ([w] × [N]), in a frame [ratio] times as tall as wide: the artwork ends and plain
     * black goes on to the lyric line (Stree 2). The cover itself looks better there.
     */
    fun emptyFoot(tall: IntArray, tw: Int, square: IntArray, w: Int, ratio: Float): Boolean {
        val foot = bare(tall, tw, 1f / ratio)
        return foot >= EMPTY && foot - bare(square, w, 1f / ratio) >= MORE
    }

    /** How much the picture changes at each pixel, down and across, as the eye takes it: a step in the dark counts more. */
    private fun steps(px: IntArray, w: Int): FloatArray {
        val l = FloatArray(w * N) { val p = px[it]; sqrt(0.3f * (p shr 16 and 0xFF) + 0.59f * (p shr 8 and 0xFF) + 0.11f * (p and 0xFF)) * 16f }
        return FloatArray(w * N) { i ->
            val y = i / w; val x = i % w
            abs(l[minOf(N - 1, y + 1) * w + x] - l[maxOf(0, y - 1) * w + x]) + abs(l[y * w + minOf(w - 1, x + 1)] - l[y * w + maxOf(0, x - 1)])
        }
    }

    /** How busy each row is where it shows: [k] of the square's width round [mid]. */
    private fun busy(steps: FloatArray, w: Int, k: Float, mid: Float): FloatArray {
        val on = (N * k).roundToInt().coerceAtMost(w); val x0 = (mid * w - on / 2f).roundToInt().coerceIn(0, w - on); val n = maxOf(1, (on * SHARP).roundToInt())
        return FloatArray(N) { y -> val r = steps.copyOfRange(y * w + x0, y * w + x0 + on); r.sort(); var s = 0f; for (i in on - n until on) s += r[i]; s / n }
    }

    /** The least within [NEAR] rows, then eased: never over what was allowed anywhere. */
    private fun near(v: FloatArray): FloatArray {
        val low = FloatArray(N) { y -> var m = v[y]; for (j in maxOf(0, y - NEAR)..minOf(N - 1, y + NEAR)) m = minOf(m, v[j]); m }
        return FloatArray(N) { y ->
            var a = 0f; var c = 0f
            for (j in maxOf(0, y - NEAR)..minOf(N - 1, y + NEAR)) { val g = NEAR + 1f - abs(j - y); a += low[j] * g; c += g }
            a / c
        }
    }

    private fun smoother(t: Float) = t.coerceIn(0f, 1f).let { it * it * it * (it * (it * 6f - 15f) + 10f) }
}

/**
 * A cover as Full width's tall frame draws it: [picture] is the cover, its rows by [rows] (null: as they are, a video's), or, with [url], Apple's own tall
 * picture of the album. As high as the frame and never less wide, so nothing of its top or foot is cropped. [foot]: the surface made from just that.
 * [mid]: where across the picture (0 … 1) the frame's middle lies, by its face ([FaceCrop]): the drawing, the row map and the surface all take it from here.
 */
class TallCover(val picture: ImageBitmap, val rows: CalmRows.Rows?, val foot: FootArt, val url: String? = null, val mid: Float = MID) {
    private var mesh = FloatArray(0); private var of = Triple(0f, 0f, 0f)

    /** The rows' corners for a picture [w] × [h] px from [x]; made once for a size. */
    internal fun mesh(at: FloatArray, x: Float, w: Float, h: Float): FloatArray {
        if (mesh.isEmpty() || of != Triple(x, w, h)) {
            of = Triple(x, w, h)
            mesh = FloatArray(at.size * 4) { i -> when (i % 4) { 0 -> x; 2 -> x + w; else -> at[i / 4] * h } }
        }
        return mesh
    }
    internal fun looks(o: TallCover?) = o != null && picture === o.picture && rows === o.rows && mid == o.mid
    internal fun with(foot: FootArt) = if (foot === this.foot) this else TallCover(picture, rows, foot, url, mid)
    internal val look: TallLook get() = TallLook(url, mid)

    companion object {
        /** [mid] without a face, or while it isn't known. */
        const val MID = 0.5f
        /** Where a picture [full] wide starts for its [mid] to lie in the middle of a frame [w] wide, as far as its edges reach. */
        fun left(mid: Float, w: Float, full: Float): Float = if (full <= w) (w - full) / 2 else (w / 2 - mid * full).coerceIn(w - full, 0f)
        /** Where a whole picture [aspect] times as wide as tall lies round a frame [w] × [h] that has no row map ([drawPlain]). */
        fun plain(aspect: Float, w: Float, h: Float, mid: Float): Rect { val s = maxOf(w, h); return Rect(Offset(left(mid, w, s * aspect), (h - s) / 2), androidx.compose.ui.geometry.Size(s * aspect, s)) }
    }
}

/** What's known of how a cover rests as its song comes, and kept while it shows: Apple's picture ([TallCover.url]) and where what shows of it has its middle ([TallCover.mid]). */
internal data class TallLook(val url: String? = null, val mid: Float = TallCover.MID)

private val meshPaint = Paint(Paint.FILTER_BITMAP_FLAG)

/** [c] over the whole of this frame. */
internal fun DrawScope.drawTall(c: TallCover, alpha: Float) {
    val h = size.height.roundToInt()
    val w = h * c.picture.width / c.picture.height.toFloat() / (c.rows?.tall ?: 1f)
    if (w < size.width) return drawCrop(c.picture, 0f, 0f, size.width, size.height, alpha) // too narrow a picture for this frame
    val x = TallCover.left(c.mid, size.width, w)
    if (c.rows == null) drawImage(c.picture, dstOffset = IntOffset(x.roundToInt(), 0), dstSize = IntSize(w.roundToInt(), h), alpha = alpha)
    else drawIntoCanvas {
        meshPaint.alpha = (alpha * 255f).roundToInt()
        it.nativeCanvas.drawBitmapMesh(c.picture.asAndroidBitmap(), 1, CalmRows.N, c.mesh(c.rows.at, x, w, h.toFloat()), 0, null, 0, meshPaint)
    }
}

/** [b] as Edge to edge, and any style sideways, draws it: as high as the frame's longer side, its [mid] in the middle as far as its edges reach. In the middle: just as [drawCrop] has it. */
internal fun DrawScope.drawPlain(b: ImageBitmap, mid: Float, alpha: Float) {
    val r = TallCover.plain(b.width / b.height.toFloat(), size.width, size.height, mid)
    if (mid == TallCover.MID || r.width < size.width) return maxOf(size.width, size.height).let { s -> drawCrop(b, (size.width - s) / 2, (size.height - s) / 2, s, s, alpha) }
    drawImage(b, dstOffset = IntOffset(r.left.roundToInt(), r.top.roundToInt()), dstSize = IntSize(r.width.roundToInt(), r.height.roundToInt()), alpha = alpha)
}

/**
 * What the tall frame shows of each cover, known by the cover's address at any size: its row map, and Apple Music's own tall (3:4) picture of the album
 * where there is one ([Motion]). That one is looked up ahead of the song ([find]) and only what's known as the song comes is shown: never changed under the eye.
 */
internal object TallArt {
    private const val RULE = 2 // which pictures are taken: one more whenever that changes, and what was kept by the old rule is asked again
    private val prefs by lazy { // cover: the day it was asked | its tall picture, or nothing
        App.ctx.getSharedPreferences("tall_covers", Context.MODE_PRIVATE).also { if (it.getInt("rule", 0) != RULE) it.edit().fresh(it.getFloat("shape", 0f)).apply() }
    }
    private fun SharedPreferences.Editor.fresh(shape: Float) = clear().putInt("rule", RULE).putFloat("shape", shape)
    private const val DAYS = 30L // then Apple is asked again
    private const val MOST = 2_000 // covers remembered
    private const val ASPECT = 0.75f
    private const val WAIT_MS = 5_000L // a picture that takes longer: the cover itself
    private const val TINY = 180
    private const val TW = (CalmRows.N * ASPECT).toInt() // a tall picture's columns
    private val maps = LruCache<String, CalmRows.Rows>(64)

    /** How much taller than wide the frame was when last measured; 0: never. Kept, so the room's first opening finds its pictures ready. */
    var shape: Float
        get() = prefs.getFloat("shape", 0f)
        set(v) { if (v != shape) prefs.edit().putFloat("shape", v).apply() }

    /** The frame to make pictures for, [now] measured and [known] before: a few dp more or less (a lyric line, a wrapped title) don't make them again, the drawing takes them up. 0: not taller than wide. */
    fun frame(known: Float, now: Float): Float = if (now <= 1f) 0f else if (abs(now - known) < known * 0.04f) known else (now * 100).roundToInt() / 100f

    private val faces by lazy { App.ctx.deleteSharedPreferences("tall_faces"); FaceBook(App.ctx.getSharedPreferences("cover_faces", Context.MODE_PRIVATE)) } // the first held one middle per cover

    /** All that's known now of how [art], or [url] in its place, stands in a frame [tall] times as tall as wide; 0: one it isn't moved in. */
    fun look(art: String?, tall: Float, url: String? = apple(art, tall)) = TallLook(url, middle(url ?: art, tall))
    fun middle(picture: String?, tall: Float): Float = if (picture == null || tall <= 0f) TallCover.MID else faces[picture]?.middle(tall) ?: TallCover.MID
    /** Apple's tall picture, where [art] rests as that one: only in Full width, upright. */
    fun apple(art: String?, tall: Float): String? = known(art)?.takeIf { fills(tall) && NpLook.footed(Settings.npCover) }

    /** One thread of its own at background priority: one picture at a time, and never behind the pages [CoverTone.quiet] makes. */
    private val finder by lazy { java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread({ android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND); r.run() }, "faces") }.asCoroutineDispatcher() }

    /** Whether the face on the picture shown for [art] ([look]) is still to be found; 0 for [tall]: a cover style that doesn't move it. */
    fun needsFace(art: String, tall: Float, url: String? = apple(art, tall)) = tall > 0f && faces[url ?: art] == null

    /**
     * Finds the faces on it if they're needed ([needsFace]), once per picture whatever the cover style, on a small copy; [look] has them from then on. Without a picture, or if it fails: another time. A video's copy is its
     * mqdefault: always 16:9 and a few KB, where the lists' own link can be 4:3 with black bars, which made the frame look wider on it than it is.
     */
    suspend fun face(ctx: Context, art: String, tall: Float, url: String? = apple(art, tall)) {
        if (!needsFace(art, tall, url)) return
        val picture = url ?: art
        val from = SystemClock.elapsedRealtime()
        val b = withTimeoutOrNull(WAIT_MS) { smallArt(ctx, if (url != null) small(url, FaceFinder.SIDE) else if (isVideoArt(art)) Sleeve.key(art) else art, FaceFinder.SIDE, once = true, keep = false) } ?: return faceLog("failed: no picture, ${SystemClock.elapsedRealtime() - from} ms")
        withContext(finder) {
            if (faces[picture] != null) return@withContext // someone else asked too
            val s = FaceFinder.SIDE / maxOf(b.width, b.height).toFloat()
            val w = (b.width * s).roundToInt().coerceAtLeast(1); val h = (b.height * s).roundToInt().coerceAtLeast(1)
            val found = runCatching { FaceFinder(ctx.assets.open("faces.bin").use { it.readBytes() }).find(pixels(b, w, h), w, h) }.getOrElse { return@withContext faceLog("failed: ${it.javaClass.simpleName}") }
            faces[picture] = Faces(w / h.toFloat(), found)
            faceLog("${if (found.isEmpty()) "none" else "found ${found.size}"} on $w x $h, ${SystemClock.elapsedRealtime() - from} ms")
        }
    }
    /** One line per picture, in the release build too: how it's checked on the phone. Never a title or an address. */
    fun faceLog(what: String) { android.util.Log.i("WeTuneFace", what) }

    /** Whether a 3:4 picture fills a frame [tall] times as tall as wide, side to side. */
    fun fills(tall: Float) = tall * ASPECT >= 1.04f

    /** Apple's tall picture of [art]'s album, as far as it's known now. */
    fun known(art: String?): String? = art?.let { prefs.getString(Sleeve.key(it), null) }?.substringAfter('|')?.ifEmpty { null }

    /**
     * Asks Apple about [t]'s album, once a month: strictly its artist and album, whose square cover there is this very cover, and whose tall one is more than a cut
     * of it or an empty foot under it. "Animated covers only on Wi-Fi" holds for the asking (the same answer, and at times Apple's key); a picture once known loads as any cover does.
     */
    suspend fun find(ctx: Context, t: Track) {
        val art = t.art ?: return
        val day = System.currentTimeMillis() / 86_400_000L
        prefs.getString(Sleeve.key(art), null)?.substringBefore('|')?.toLongOrNull()?.let { if (day - it < DAYS) return }
        if (t.album.isBlank() || isVideoArt(art) || (Settings.npVideoWifiOnly && !onWifi(ctx))) return
        val a = withContext(Dispatchers.IO) { Motion.album(t) } ?: return // no answer: another time
        val own = if (a.tall == null || a.square == null) false else {
            val ours = smallArt(ctx, tinyArt(art) ?: art, TINY, once = true) ?: return
            val theirs = smallArt(ctx, at(a.square, TINY, TINY), TINY, once = true) ?: return
            val tall = smallArt(ctx, small(a.tall), TINY, once = true) ?: return
            withContext(CoverTone.quiet) {
                val cover = grey(ours, SamePicture.S, SamePicture.S)
                SamePicture.same(cover, grey(theirs, SamePicture.S, SamePicture.S)) && !SamePicture.cut(cover, grey(tall, SamePicture.TW, SamePicture.TH)) &&
                    !CalmRows.emptyFoot(pixels(tall, TW, CalmRows.N), TW, pixels(ours, CalmRows.N, CalmRows.N), CalmRows.N, shape.takeIf { it > 1f } ?: (1f / CalmRows.KEEP))
            }
        }
        val e = prefs.edit()
        if (prefs.all.size > MOST) e.fresh(shape)
        e.putString(Sleeve.key(art), "$day|${if (own) a.tall else ""}").apply()
        if (own) face(ctx, art, shape) // so it comes with its place
    }

    private fun at(url: String, w: Int, h: Int) = url.replace("{w}", "$w").replace("{h}", "$h").replace("{c}", "bb").replace("{f}", "jpg")
    private fun small(url: String, h: Int = TINY) = at(url, (h * ASPECT).toInt(), h)
    /** [url] as big as a frame [tall] times the screen's width needs, in steps, so both who ask get the same one. */
    fun big(ctx: Context, url: String, tall: Float): String {
        val h = ctx.resources.displayMetrics.let { ((minOf(it.widthPixels, it.heightPixels) * tall / 64).toInt() + 1) * 64 }.coerceAtMost(2_732)
        return at(url, (h * ASPECT).toInt(), h)
    }
    suspend fun picture(ctx: Context, url: String, tall: Float, whole: Boolean): Bitmap? = withTimeoutOrNull(WAIT_MS) {
        val r = SingletonImageLoader.get(ctx).execute(ImageRequest.Builder(ctx).data(if (whole) big(ctx, url, tall) else small(url)).decoderCoroutineContext(CoverTone.work(Dispatchers.IO)).size(Size.ORIGINAL).apply { extras[ArtFallback.Once] = true }.build())
        (r as? SuccessResult)?.image?.toBitmap()
    }

    fun knownRows(art: String, tall: Float, mid: Float): CalmRows.Rows? = maps["${Sleeve.key(art)}|$tall|$mid"]
    /** [art]'s row map, made once from its smallest copy, so its small and its whole picture stand alike. Null: a video's (it keeps its shape), or no picture to be had. */
    suspend fun rows(ctx: Context, art: String, tall: Float, mid: Float): CalmRows.Rows? {
        if (isVideoArt(art)) return null
        knownRows(art, tall, mid)?.let { return it }
        val b = withTimeoutOrNull(WAIT_MS) { smallArt(ctx, tinyArt(art) ?: art, TINY, once = true) ?: smallArt(ctx, art, TINY * 2, once = true) } ?: return null
        return withContext(CoverTone.work(Dispatchers.Default)) {
            val w = (CalmRows.N * b.width / b.height).coerceAtLeast(CalmRows.N / 2)
            CalmRows.rows(pixels(b, w, CalmRows.N), w, tall, mid).also { maps.put("${Sleeve.key(art)}|$tall|$mid", it) }
        }
    }

    private fun pixels(b: Bitmap, w: Int, h: Int) = IntArray(w * h).also { Bitmap.createScaledBitmap(b, w, h, true).getPixels(it, 0, w, 0, 0, w, h) }
    private fun grey(b: Bitmap, w: Int, h: Int): FloatArray = pixels(b, w, h).let { px -> FloatArray(px.size) { val p = px[it]; 0.3f * (p shr 16 and 0xFF) + 0.59f * (p shr 8 and 0xFF) + 0.11f * (p and 0xFF) } }

    /** What a surface [w] px square, under a frame [tall] times as tall as wide, shows of [b] ([CalmRows.frame]). */
    fun framed(b: Bitmap, rows: CalmRows.Rows?, w: Int, mid: Float, tall: Float): IntArray {
        val sw = (w * b.width / b.height.toFloat() / (rows?.tall ?: 1f)).roundToInt().coerceAtLeast(2)
        return CalmRows.frame(pixels(b, sw, w), sw, w, rows, w, mid, 1f / maxOf(1f, tall))
    }
}

/** Whether two small grey pictures are one ([same]), and whether a tall one is only a piece cut out of the square one ([cut]). Pure, so it's tested. */
object SamePicture {
    const val S = 32 // the square covers' copies
    const val TW = 15; const val TH = 20 // the tall one's
    private const val SAME = 0.9f
    private const val CUT = 0.93f
    private const val FLAT = 6f // hardly anything on it: only its tone can be compared

    /** The same cover, whatever the print's tone: how alike the two run; a plain one by its tone. */
    fun same(a: FloatArray, b: FloatArray): Boolean = alike(a, b) >= SAME || (spread(a) < FLAT && spread(b) < FLAT && abs(a.average() - b.average()) < 2 * FLAT)

    /** [tall] ([TW] × [TH]) is found whole inside [square] ([S] × [S]), at some size and place. */
    fun cut(square: FloatArray, tall: FloatArray): Boolean = found(square, tall) >= CUT || (spread(square) < FLAT && spread(tall) < FLAT)

    internal fun found(square: FloatArray, tall: FloatArray): Float {
        var best = -1f
        val piece = FloatArray(TW * TH)
        for (h in S / 2..S) { // its height in the square's pixels
            val w = h * TW / TH.toFloat(); var y = 0f
            while (y <= S - h) {
                var x = 0f
                while (x <= S - w) {
                    for (i in piece.indices) piece[i] = at(square, x + (i % TW + 0.5f) * w / TW - 0.5f, y + (i / TW + 0.5f) * h / TH - 0.5f)
                    best = maxOf(best, alike(piece, tall))
                    x += 1f
                }
                y += 1f
            }
        }
        return best
    }

    private fun at(p: FloatArray, x: Float, y: Float): Float {
        val cx = x.coerceIn(0f, S - 1f); val cy = y.coerceIn(0f, S - 1f)
        val x0 = cx.toInt(); val y0 = cy.toInt(); val x1 = minOf(S - 1, x0 + 1); val y1 = minOf(S - 1, y0 + 1); val u = cx - x0; val v = cy - y0
        return (p[y0 * S + x0] * (1 - u) + p[y0 * S + x1] * u) * (1 - v) + (p[y1 * S + x0] * (1 - u) + p[y1 * S + x1] * u) * v
    }

    /** −1 … 1: 1 where one is the other, brighter or paler. */
    internal fun alike(a: FloatArray, b: FloatArray): Float {
        val ma = a.average().toFloat(); val mb = b.average().toFloat()
        var ab = 0f; var aa = 0f; var bb = 0f
        for (i in a.indices) { val x = a[i] - ma; val y = b[i] - mb; ab += x * y; aa += x * x; bb += y * y }
        return ab / sqrt(aa * bb).coerceAtLeast(1f)
    }
    private fun spread(a: FloatArray): Float { val m = a.average().toFloat(); var s = 0f; for (v in a) s += (v - m) * (v - m); return sqrt(s / a.size) }
}
