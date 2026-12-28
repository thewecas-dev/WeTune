package com.wetune.ui2.moments

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil3.intercept.Interceptor
import coil3.request.ImageResult
import coil3.request.crossfade
import com.wetune.DayText
import com.wetune.toast
import com.wetune.ui.Amber
import com.wetune.ui2.*
import com.wetune.ui2.kit.*
import com.wetune.youtube.ArtFallback
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.temporal.TemporalAccessor
import java.util.concurrent.atomic.AtomicInteger

/*
 * A month's or year's moment as a picture to share (2026-12-28, the user): the scene as on screen without the viewer's controls,
 * with the song's name, the month and WeTune on it. Drawn on the phone, out of sight; it leaves the app only when the user shares it.
 */

/** The picture, [W] × [H] px on every phone; what must be read keeps clear of what story apps lay over the top and the foot. */
private object StillGeo {
    const val W = 1080
    const val H = 1920
    const val TOP = 268
    const val FOOT = 340
    const val SCALE = 2.25f // px to a dp: 480 dp wide
    val BARS = 72.dp
    val MARK = 16.dp // the logo beside the name
}

/** The small lines: [Dark2]'s soft ink, stronger, as they stand on any cover's colours. */
private val StillInk = Dark2.text.copy(alpha = 0.88f)

/** [Shade], deeper: the small lines stand lower than on screen, and nobody can wait for a darker cover. */
private val StillShade = Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.42f), 0.18f to Color.Black.copy(alpha = 0.36f), 0.42f to Color.Black.copy(alpha = 0.22f), 0.6f to Color.Black.copy(alpha = 0.22f), 1f to Color.Black.copy(alpha = 0.36f))

/** The wall's fade, eased: no line shows where its covers begin and end. */
private val StillMask = Brush.verticalGradient(
    *(0..10).map { i -> val t = i / 10f; t to Color.Black.copy(alpha = t * t * (3 - 2 * t)) }.let { e -> e.map { (t, c) -> t * 0.2f to c } + e.reversed().map { (t, c) -> 1f - t * 0.3f to c } }.toTypedArray(),
)

/** [m]'s picture. [blur]: this phone can blur ([Glass2.FROST]); else the cover blurred once, small. */
@Composable
internal fun MomentStill(m: Moment, s: Scene, of: TemporalAccessor, running: Boolean, blur: Boolean = Glass2.FROST) = CompositionLocalProvider(LocalDensity provides Density(StillGeo.SCALE, 1f), LocalScreenCorner provides ScreenCorner.FALLBACK.dp) {
    Theme2(dark = true) {
        val tone = rememberMomentTone(m.track.art)
        Box(Modifier.fillMaxSize().clipToBounds().background(tone.field)) {
            if (blur) BlurField(m.track.art, tone.field)
            else {
                rememberHaze(m.track.art)?.let { Image(it.image, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop) }
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(tone.field.copy(alpha = 0.45f), Dark2.bg.copy(alpha = 0.8f)))))
            }
            Box(Modifier.matchParentSize().background(StillShade))
            Column(Modifier.fillMaxSize().padding(top = (StillGeo.TOP / StillGeo.SCALE).dp, bottom = (StillGeo.FOOT / StillGeo.SCALE).dp)) {
                StillHead(RecapPick.still(s, of, running))
                val free = Modifier.weight(1f).fillMaxWidth()
                val side = free.padding(horizontal = Space2.xl)
                when (s) {
                    is Scene.Song -> Column(side) {
                        BigCover(m.track.art, Modifier.weight(1f).fillMaxWidth(), Shape2.COVER_MAX)
                        // its name is the mini player's in the viewer
                        BasicText(DayText.title(m.track), Modifier.padding(top = Space2.gutter), style = Type2.title.copy(color = Dark2.text), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        BasicText(m.track.artistLine, style = Type2.row.copy(color = StillInk), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Say(s.title, RecapPick.stillLine(s), Modifier.padding(top = Space2.gutter))
                        Bars(s, StillGeo.BARS, StillInk)
                    }
                    is Scene.Artist -> Column(free) {
                        if (s.arts.size >= WALL_MIN) Wall(s.arts, Modifier.weight(1f).fillMaxWidth(), StillMask)
                        else BigCover(s.arts.firstOrNull() ?: s.photo, Modifier.weight(1f).fillMaxWidth().padding(horizontal = Space2.xl))
                        Say(s.name, s.line, Modifier.padding(start = Space2.xl, end = Space2.xl, top = Space2.gutter))
                    }
                    is Scene.Day -> DayCovers(s, side, StillInk)
                    is Scene.Months -> MonthSongs(s, side, if (s.songs.size > 9) 4 else 3) // the room is lower than a screen: a fourth column fills its width
                    is Scene.End -> EndSleeve(s, side, Space2.l)
                }
            }
        }
    }
}

/** What it is and from when; WeTune's mark and name on the first line's height. */
@Composable
private fun StillHead(w: Still) = Row(Modifier.fillMaxWidth().padding(start = Space2.xl, end = Space2.xl, bottom = Space2.l), horizontalArrangement = Arrangement.spacedBy(Space2.gutter)) {
    Column(Modifier.weight(1f)) {
        BasicText(w.head, style = Type2.row.copy(color = Dark2.text), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (w.period != null) BasicText(w.period, style = Type2.secondary.copy(color = StillInk), maxLines = 1)
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space2.xs)) {
        Canvas(Modifier.size(StillGeo.MARK)) { mark() }
        BasicText("WeTune", style = Type2.row.copy(color = StillInk), maxLines = 1)
    }
}

/** The launcher's mark (ic_launcher_foreground.xml, its units: the disc is 46 across) without its tile: the ring round the dot is cut out of the disc, so any cover shows through. */
private fun DrawScope.mark() {
    val u = size.width / 46f
    val dot = center + Offset(16.26f * u, -16.26f * u)
    fun oval(at: Offset, r: Float) = Path().apply { addOval(Rect(at, r * u)) }
    drawPath(oval(center, 23f) - oval(center, 4f) - oval(dot, 7.75f), StillInk)
    drawCircle(Amber, 5.25f * u, dot)
}

/** The viewer's Share: [m]'s picture on the calendar's share page, over the viewer, which waits under it. */
@Composable
internal fun MomentShare(m: Moment, of: TemporalAccessor, running: Boolean, top: Dp, onBack: () -> Unit) {
    val s = m.scene ?: return
    val w = remember(m) { RecapPick.still(s, of, running) }
    var pic by remember(m) { mutableStateOf<Bitmap?>(null) }
    androidx.activity.compose.BackHandler(onBack = onBack)
    val toasts = remember { Toasts.active } // the shell's own are under the viewer
    CompositionLocalProvider(LocalToasts provides (toasts ?: LocalToasts.current)) {
        Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }) {
            if (pic == null) StillMaker({ MomentStill(m, s, of, running) }, { toast("Couldn't make the picture"); onBack() }) { pic = it }
            ShareView("Share moment", listOfNotNull(w.head, w.period).joinToString(", "), w.file, m.track.art, pic, top, onBack)
            if (toasts != null) ToastView(toasts, Modifier.align(Alignment.BottomCenter))
        }
    }
}

/** Lays [content] out at the picture's size and records it instead of showing it, once its covers are in or [WAIT_MS] is over. */
@Composable
private fun StillMaker(content: @Composable () -> Unit, onFail: () -> Unit, onMade: (Bitmap) -> Unit) {
    val base = LocalContext.current
    val ctx = remember(base) { StillContext(base) }
    val layer = rememberGraphicsLayer()
    var pass by remember { mutableIntStateOf(0) }
    val drawn = remember { MutableStateFlow(-1) } // the last pass drawn: a late frame is waited for, never assumed
    CompositionLocalProvider(LocalContext provides ctx) {
        Box(
            Modifier.clearAndSetSemantics {}
                .layout { p, _ -> val b = p.measure(Constraints.fixed(StillGeo.W, StillGeo.H)); layout(0, 0) { b.place(0, 0) } }
                .drawWithContent { val n = pass; layer.record(size = IntSize(StillGeo.W, StillGeo.H)) { this@drawWithContent.drawContent() }; drawn.value = n },
        ) { content() }
    }
    fun fail(e: Throwable) { Moments.log("no picture: $e"); onFail() }
    LaunchedEffect(ctx) {
        try {
            withTimeoutOrNull(WAIT_MS) { drawn.first { it == 0 }; ctx.settle() }
            pass = 1 // once more, with what came last
            checkNotNull(withTimeoutOrNull(WAIT_MS) { drawn.first { it == 1 } }) { "never drawn" }
            val b = layer.toImageBitmap().asAndroidBitmap()
            onMade(if (b.config == Bitmap.Config.HARDWARE) checkNotNull(withContext(Dispatchers.Default) { b.copy(Bitmap.Config.ARGB_8888, false) }) else b)
        } catch (e: CancellationException) { throw e } catch (e: Exception) { fail(e) } catch (e: OutOfMemoryError) { fail(e) }
    }
}

private const val WAIT_MS = 8_000L
private const val QUIET_MS = 250L // no picture on its way for this long: a colour or a tile made of the last one is in too

/** Tells the pictures asked for by a still ([StillArt]) from the app's others. */
internal class StillContext(base: Context) : ContextWrapper(base) {
    val asked = AtomicInteger()
    val loading = AtomicInteger()
    suspend fun settle() {
        var seen = -1
        var quiet = 0L
        while (quiet < QUIET_MS) {
            delay(TICK)
            val n = asked.get()
            quiet = if (loading.get() == 0 && n == seen) quiet + TICK else 0L
            seen = n
        }
    }
    private companion object { const val TICK = 25L }
}

/** Counts a still's pictures as they load; each gets one go and no fade, so a missing one never holds the still up. */
internal object StillArt : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val c = chain.request.context as? StillContext ?: return chain.proceed()
        c.asked.incrementAndGet(); c.loading.incrementAndGet()
        try {
            return chain.withRequest(chain.request.newBuilder().crossfade(false).apply { extras[ArtFallback.Once] = true }.build()).proceed()
        } finally { c.loading.decrementAndGet() }
    }
}
