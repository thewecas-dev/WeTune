package com.wetune.ui2.kit

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import coil3.SingletonImageLoader
import coil3.memory.MemoryCache
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.size.Precision
import coil3.size.Scale
import coil3.toBitmap
import com.wetune.ui.CoverTone
import com.wetune.youtube.ArtFallback
import com.wetune.youtube.isVideoArt
import com.wetune.youtube.tinyArt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * All Now Playing shows of one song behind its controls, as one thing (2026-12-17, the user: a cover stood over the last one's surface for a
 * moment): its [picture], the surface made from that very picture ([foot]; none outside Full width) and the background's colours ([haze]).
 * Without a picture it's [tint] alone, over the whole screen. [whole]: at full size, else the small copy. [tall]: how Full width's resting
 * cover draws it, everything else shows the plain [picture], at rest with its [mid] in the middle (Edge to edge, and sideways: [drawPlain]).
 */
class CoverPage(val picture: ImageBitmap?, val foot: FootArt?, val haze: Haze?, val tint: Color = Color.Black, val whole: Boolean = false, val region: Boolean = false, val note: Boolean = false, val tall: TallCover? = null, val mid: Float = tall?.mid ?: TallCover.MID) {
    val soft: Boolean get() = picture == null
    fun with(foot: FootArt, tall: TallCover?) = CoverPage(picture, foot, haze, tint, whole, region, note, tall, mid)
    /** The surface under it: its tall frame's ([rest], where it has one) or the plain cover's. */
    fun foot(rest: Boolean): FootArt? = if (rest) tall?.foot ?: foot else foot
    /** Drawn the same, but for the surface. */
    internal fun looks(o: CoverPage) = picture === o.picture && (tall == null && o.tall == null && mid == o.mid || tall?.looks(o.tall) == true)
    internal fun same(o: CoverPage) = looks(o) && foot === o.foot && tall?.foot === o.tall?.foot && soft == o.soft && note == o.note
}

/** One song's place in the [CoverStack]: it comes in by [p], over the one before it, from [dir]'s side (0: where it stands). */
class CoverLayer(val id: String, page: CoverPage, val dir: Int = 0, p: Float = 1f) {
    var page by mutableStateOf(page); private set
    /** The page it had, under the new one by 1 − [q]: the small copy giving way to the whole cover. */
    var was by mutableStateOf<CoverPage?>(null); private set
    var q by mutableFloatStateOf(1f); private set
    var p by mutableFloatStateOf(p); private set
    var turn by mutableIntStateOf(0); private set // a new fade to [fade]

    internal fun show(next: CoverPage) {
        if (next.same(page)) return
        if (q >= 1f) { was = page; q = 0f; turn++ } // else it takes the other's place in the fade under way
        page = next
    }
    /** At once, no fade: what shows already, held as a picture (a Canvas as its song ends). */
    fun freeze(now: CoverPage) { was = null; q = 1f; page = now }

    suspend fun come() { if (p < 1f) animate(p, 1f, animationSpec = tween(COME_MS, easing = FastOutSlowInEasing)) { v, _ -> p = v.coerceIn(0f, 1f) } }
    suspend fun fade() { if (q < 1f) { animate(q, 1f, animationSpec = tween(if (was?.let { it.tall?.mid ?: it.mid } == (page.tall?.mid ?: page.mid)) COVER_FADE_MS else COME_MS, easing = LinearEasing)) { v, _ -> q = v.coerceIn(0f, 1f) }; was = null } }

    /** Its surfaces and how strongly each shows; they add up to one. [rest]: the resting cover's ([CoverPage.foot]). */
    fun feet(rest: Boolean = false): List<Pair<FootArt, Float>> = listOf(was?.foot(rest) to 1f - q, page.foot(rest) to if (was?.foot(rest) == null) 1f else q).mapNotNull { (f, a) -> f?.let { it to a } }.filter { it.second > 0f }
}

/**
 * The room's songs, the one showing last: a new one fades in whole, picture, surface and background in one, over the whole old one, the two
 * drifting a little the way the queue went. So no edge ever shows between them, and none of it waits for another part.
 */
class CoverStack(first: CoverLayer) {
    var layers by mutableStateOf(listOf(first)); private set
    val top: CoverLayer get() = layers.last()
    val moving: Boolean get() = layers.size > 1 || top.q < 1f

    /** How far layer [l] is from its place, −1 … 1 of the drift. */
    fun drift(l: CoverLayer): Float = l.dir * (1f - l.p) - (layers.getOrNull(layers.indexOf(l) + 1)?.let { it.dir * it.p } ?: 0f)

    fun show(id: String, page: CoverPage, dir: Int) {
        if (top.id != id) layers = layers + CoverLayer(id, page, dir, 0f)
        else if (top.page.soft && !page.soft) layers = layers + CoverLayer(id, page, 0, 0f)
        else top.show(page)
    }
    /** [l] has come in: what it covers goes. */
    fun done(l: CoverLayer) { layers = layers.dropWhile { it !== l } }
    /** A finger has put [l] there itself. */
    fun put(l: CoverLayer) { layers = listOf(l) }

    /**
     * The song is [id] now. The old one stays as it is until the new one's [full] page is there, its [small] one after [HOLD_MS], or, with
     * neither, [soft]. Cancelled by the next song: one passed over that quickly never shows, and one on its way in is let in first.
     */
    suspend fun bring(id: String, dir: Int, soft: () -> CoverPage, small: suspend () -> CoverPage?, full: suspend () -> CoverPage?) = coroutineScope {
        val little = async { small() }
        val whole = async { full() }
        val here = top.id == id
        suspend fun ready() { while (top.id != id && layers.size > 1 && top.p < YOUNG) withFrameNanos {} }
        if (!here) withTimeoutOrNull(HOLD_MS) { whole.await() } // a missing picture is null at once
        if (!whole.isCompleted || whole.await() == null) {
            ready()
            if (!whole.isCompleted || whole.await() == null) {
                val s = if (little.isCompleted) little.await() else null
                if (s != null) { if (!(top.id == id && top.page.whole)) show(id, s, dir) } else if (top.id != id) show(id, soft(), dir)
                if (s == null) launch { little.await()?.let { if (top.id == id && !top.page.whole) show(id, it, dir) } }
            }
        }
        whole.await()?.let { little.cancel(); ready(); show(id, it, dir) }
    }

    companion object { const val HOLD_MS = 350L; private const val YOUNG = 0.5f }
}

private const val COME_MS = 360

/** [draw] moved [x] px sideways in its frame, the strip it leaves filled with its own reflection: no edge shows. */
internal fun DrawScope.drifted(x: Float, draw: DrawScope.() -> Unit) {
    if (abs(x) < 0.5f) return draw()
    val m = if (x > 0f) x else size.width + x
    clipRect(left = maxOf(x, 0f), right = minOf(size.width, size.width + x)) { translate(left = x) { draw() } }
    clipRect(left = if (x > 0f) 0f else m, right = if (x > 0f) m else size.width) { scale(-1f, 1f, Offset(m, 0f)) { translate(left = x) { draw() } } }
}

/** [b]'s middle, filling [w] × [h] from ([x], [y]). */
internal fun DrawScope.drawCrop(b: ImageBitmap, x: Float, y: Float, w: Float, h: Float, alpha: Float = 1f) {
    val k = minOf(b.width / w, b.height / h)
    val sw = (w * k).roundToInt().coerceIn(1, b.width); val sh = (h * k).roundToInt().coerceIn(1, b.height)
    drawImage(b, IntOffset((b.width - sw) / 2, (b.height - sh) / 2), IntSize(sw, sh), IntOffset(x.roundToInt(), y.roundToInt()), IntSize(w.roundToInt(), h.roundToInt()), alpha)
}

/** The pages themselves, made off the main thread, picture and surface together; the last few kept. */
internal object CoverPages {
    private val whole = LruCache<String, CoverPage>(3) // this song's and the two beside it: their pictures are the image loader's own copies
    private val small = LruCache<String, CoverPage>(8) // ~150 KB each

    private fun key(art: String, spec: RoomFoot?, look: TallLook) = "$art|${spec?.id}|${look.url.orEmpty()}|${look.mid}"

    /** [art]'s page if it can be shown right now. [look]: how it rests ([TallArt.look]). */
    fun ready(ctx: Context, art: String?, spec: RoomFoot?, px: Int, look: TallLook): CoverPage? {
        val k = key(art ?: return null, spec, look)
        return whole["$k|$px"] ?: made(ctx, art, spec, look) ?: small[k]
    }
    /** From what's in memory: prepared while the room was closed. */
    private fun made(ctx: Context, art: String, spec: RoomFoot?, look: TallLook): CoverPage? {
        val haze = knownHaze(art) ?: return null
        val foot = if (spec == null) null else spec.open.ready(art) ?: return null
        val b = inMemory(ctx, art) ?: return null
        val tall = if (spec == null || spec.tall == 0f) null else {
            val url = look.url?.takeIf { TallArt.fills(spec.tall) }; val at = if (url != null) look else TallLook(mid = look.mid)
            val p = if (url == null) b else inMemory(ctx, TallArt.big(ctx, url, spec.tall)) ?: return null
            val rows = if (url != null || isVideoArt(art)) null else TallArt.knownRows(art, spec.tall, at.mid) ?: return null
            TallCover(p.asImageBitmap(), rows, spec.readyTall(art, at) ?: return null, url, at.mid)
        }
        return CoverPage(b.asImageBitmap(), foot, haze, tall = tall, mid = bare(art, spec, tall, look))
    }
    /** Into memory, all that [made] needs of the tall frame. */
    suspend fun prepareTall(ctx: Context, art: String, spec: RoomFoot, look: TallLook) {
        val url = look.url?.takeIf { TallArt.fills(spec.tall) && TallArt.picture(ctx, it, spec.tall, whole = true) != null }
        if (url != null) { spec.loadTall(ctx, art, look, null); return }
        val mid = plain(art, spec, look)
        spec.loadTall(ctx, art, TallLook(mid = mid), TallArt.rows(ctx, art, spec.tall, mid))
    }
    /** Where the cover itself has its middle, if Apple's picture, whose place [look] has, didn't come. */
    private fun plain(art: String, spec: RoomFoot, look: TallLook) = if (look.url == null) look.mid else TallArt.middle(art, spec.tall)
    /** The cover's own middle, for where the page draws the cover and not Apple's picture: just after the phone is turned or the cover style changed. */
    private fun bare(art: String, spec: RoomFoot?, tall: TallCover?, look: TallLook) = if (spec != null && tall?.url != null) TallArt.middle(art, spec.tall) else tall?.mid ?: look.mid
    private fun inMemory(ctx: Context, art: String): Bitmap? = (SingletonImageLoader.get(ctx).memoryCache?.get(MemoryCache.Key(art))?.image as? coil3.BitmapImage)?.bitmap

    /** The cover as it's drawn, [px] across; waits out a failure. */
    suspend fun full(ctx: Context, art: String, spec: RoomFoot?, px: Int, look: TallLook): CoverPage? {
        val k = "${key(art, spec, look)}|$px"
        whole[k]?.let { return it }
        val io = CoverTone.work(Dispatchers.IO)
        val r = SingletonImageLoader.get(ctx).execute(ImageRequest.Builder(ctx).data(art).decoderCoroutineContext(io).size(px).scale(Scale.FILL).precision(Precision.INEXACT).build())
        return page(ctx, art, (r as? SuccessResult)?.image, spec, true, CoverTone.foot(ctx, art), look)?.also { if (look != TallLook()) whole.remove("${key(art, spec, TallLook())}|$px"); whole.put(k, it) }
    }
    /** [page] with its surface at full sharpness, once that's made. */
    suspend fun sharp(ctx: Context, art: String, spec: RoomFoot, px: Int, page: CoverPage, look: TallLook): CoverPage? {
        val foot = spec.open.load(ctx, art) ?: return null
        val tall = page.tall?.let { t -> t.with(spec.loadTall(ctx, art, t.look, t.rows) ?: t.foot) }
        return (if (foot === page.foot && tall === page.tall) page else page.with(foot, tall)).also { whole.put("${key(art, spec, look)}|$px", it) }
    }

    /** The small copy: whatever size is in memory, else a few KB ([tinyArt]); null for a picture that comes in one size only. */
    suspend fun small(ctx: Context, art: String, spec: RoomFoot?, look: TallLook): CoverPage? {
        small[key(art, spec, look)]?.let { return it }
        val image = SingletonImageLoader.get(ctx).memoryCache?.get(MemoryCache.Key(art))?.image ?: tinyArt(art)?.let { url ->
            val io = CoverTone.work(Dispatchers.IO)
            (SingletonImageLoader.get(ctx).execute(ImageRequest.Builder(ctx).data(url).decoderCoroutineContext(io).size(TINY).apply { extras[ArtFallback.Once] = true }.build()) as? SuccessResult)?.image
        }
        return page(ctx, art, image, spec, false, CoverTone.cachedFoot(art), look)?.also { small.put(key(art, spec, look), it) }
    }

    /** [tone]: the cover's [CoverTone.foot]; null: not known yet, so its colour here is only near and isn't kept. */
    private suspend fun page(ctx: Context, art: String, image: coil3.Image?, spec: RoomFoot?, whole: Boolean, tone: Int?, look: TallLook): CoverPage? = if (image == null) null else withContext(CoverTone.work(Dispatchers.Default)) {
        try {
            val b = (image as? coil3.BitmapImage)?.bitmap ?: image.toBitmap()
            val foot = spec?.open?.ready(art)
            val known = knownHaze(art)
            val melts = Melts.on && (known == null || Melts.ready(known) == null)
            val soft = if ((foot != null || spec == null) && known != null && !melts) b else if (b.config == Bitmap.Config.HARDWARE) b.copy(Bitmap.Config.ARGB_8888, false) else b // readable
            val haze = known ?: hazeOf(soft, art, tone).also { if (tone != null) keepHaze(art, it) }
            if (melts) Melts.make(haze, soft)
            val tall = if (spec == null || spec.tall == 0f) null else {
                val url = look.url?.takeIf { TallArt.fills(spec.tall) }
                val own = url?.let { TallArt.picture(ctx, it, spec.tall, whole) }
                val p = own ?: b; val at = if (own != null) look else TallLook(mid = plain(art, spec, look))
                val rows = if (own == null) TallArt.rows(ctx, art, spec.tall, at.mid) else null
                TallCover(p.asImageBitmap(), rows, spec.readyTall(art, at) ?: (if (p === b) soft else p).let { s -> if (s.config == Bitmap.Config.HARDWARE) s.copy(Bitmap.Config.ARGB_8888, false) else s }
                    .let { s -> spec.quick(art, s, haze) { TallArt.framed(s, rows, it, at.mid, spec.tall) } }, at.url, at.mid)
            }
            CoverPage(b.asImageBitmap(), foot ?: spec?.open?.quick(art, soft, haze), haze, whole = whole, tall = tall, mid = bare(art, spec, tall, look))
        } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
    }
    private const val TINY = 180
}
