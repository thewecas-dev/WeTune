package com.wetune

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.wetune.sources.Track
import com.wetune.ui.contrast
import com.wetune.ui2.kit.HazeMath

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import kotlin.coroutines.resume
import kotlin.math.sqrt

/*
 * The home screen widget (design B, "the cover is the widget", 2026-12-27): the cover runs to the edges and melts into its
 * own blur, where the title, the artist and the buttons sit. The launcher's real size often isn't the one it reports, so
 * nothing is drawn for a size (it came out stretched): the layouts place the cover, the text and the buttons at their own
 * proportions, and only the blur stretches ([WidgetArt] makes the pictures).
 */

/** Its three layouts; which one: [widgetForm]. */
internal enum class WidgetForm(val layout: Int) { Large(R.layout.widget_large), Row(R.layout.widget_row), Small(R.layout.widget_small) }

/**
 * The layout for a widget of [w] × [h] dp: cover on top when narrow or tall, else beside the text, with one row or two.
 * A launcher's cells are 50-110 dp high, more on wide ones, so what counts as one row follows the width. Pure, so it's tested.
 */
internal fun widgetForm(w: Float, h: Float): WidgetForm = when {
    w < 240 || h > w * 0.8f -> WidgetForm.Small
    h < (w / 3).coerceIn(100f, 180f) -> WidgetForm.Row
    else -> WidgetForm.Large
}

/**
 * The sizes (dp) it's laid out for: Android 12+ takes the nearest one that fits inside the widget's real size, so they're
 * placed (by a search) for that one's layout to be the real size's own. What the launcher reports is left out: it's often
 * not the real size. 16 is the most Android allows.
 */
internal val WIDGET_SIZES = listOf(
    100f to 40f, 150f to 150f, 240f to 210f, 300f to 360f, // cover on top
    240f to 30f, 240f to 50f, 280f to 60f, 335f to 70f, // one row
    240f to 100f, 260f to 100f, 290f to 110f, 310f to 125f, 310f to 150f, 240f to 160f, 260f to 160f, 290f to 165f, // two rows
)

/**
 * How wide the cover is beside the text, of its height: square if that leaves the text room (also when the widget is
 * really a little taller than [h]), a video's up to 16:9. Pure, so it's tested.
 */
internal fun coverShare(form: WidgetForm, w: Float, h: Float, video: Boolean): Float =
    minOf(if (video) 16f / 9 else 1f, if (form == WidgetForm.Large) minOf(w * 0.52f / h, (w - 128) / (h + 45)) else w * 0.3f / (h + 30))

/** What it shows with the player closed: the song [queue] (queue.json) stands at; null: nothing played yet. */
internal fun savedSong(queue: String?): Track? = runCatching {
    val o = JSONObject(queue!!)
    val items = o.optJSONArray("items").objects()
    items.getOrNull(o.optInt("index").coerceIn(0, items.size - 1))?.let(Track::fromJson)
}.getOrNull()

/** The provider, and the buttons' receiver: not exported, so only the system and WeTune's own pending intents reach it. */
class WeTuneWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = redraw()
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = redraw()

    private fun redraw() = hold { Widget.show().join() }

    override fun onReceive(context: Context, intent: Intent) {
        val button = Widget.Button.entries.firstOrNull { it.name == intent.action } ?: return super.onReceive(context, intent)
        val cold = PlaybackService.live == null
        hold { press(context.applicationContext, button, cold) }
    }

    /** Keeps the process up for [work], inside the time a broadcast gets. */
    private fun hold(work: suspend () -> Unit) {
        val done: PendingResult? = goAsync()
        appScope.launch { try { withTimeoutOrNull(8_000) { work() } } finally { done?.finish() } }
    }

    /**
     * The link starts the player service (which puts the saved queue back) as opening the app does, so no foreground
     * deadline runs: Media3 brings the service to the foreground itself once it plays. The link stays up until then.
     */
    private suspend fun press(ctx: Context, button: Widget.Button, cold: Boolean) {
        val link = MediaController.Builder(ctx, SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))).buildAsync()
        try {
            suspendCancellableCoroutine { k -> link.addListener({ if (k.isActive) k.resume(Unit) }, ContextCompat.getMainExecutor(ctx)) }
            PlaybackService.live?.press(button, cold)
            while (PlaybackService.live?.starting == true) delay(50)
        } finally { MediaController.releaseFuture(link) }
    }
}

object Widget {
    enum class Button { TOGGLE, NEXT, PREVIOUS }

    private var job: Job? = null

    /** Draws every widget as things are now. A burst of changes (quick skips) draws once. */
    fun show(): Job { job?.cancel(); return appScope.launch { delay(60); draw(App.ctx) }.also { job = it } }

    private suspend fun draw(ctx: Context) {
        val manager = AppWidgetManager.getInstance(ctx) ?: return // a device without widgets
        val ids = manager.getAppWidgetIds(ComponentName(ctx, WeTuneWidget::class.java))
        if (ids.isEmpty()) return
        val live = PlaybackService.live
        val track = if (live != null) live.song else withContext(Dispatchers.IO) { savedSong(runCatching { PlaybackService.queueFile(ctx).readText() }.getOrNull()) }
        val wanted = live?.wanted == true
        suspend fun push(cover: Bitmap?) = withContext(Dispatchers.Default) {
            for (id in ids) runCatching { manager.updateAppWidget(id, views(ctx, manager, id, track, cover, wanted)) }.onFailure { android.util.Log.w("WeTune", "widget not drawn", it) }
        }
        if (track == null) return push(null)
        coroutineScope {
            val cover = async(Dispatchers.IO) { notifCover(ctx, track.bigArt(), track.art) }
            // a cover slow to come: the song changes now, on its colour, and the cover follows
            push(withTimeoutOrNull(700) { cover.await() } ?: run { push(coverPlaceholder(ctx, track.art)); cover.await() })
        }
    }

    private fun views(ctx: Context, manager: AppWidgetManager, id: Int, track: Track?, cover: Bitmap?, wanted: Boolean): RemoteViews {
        val sizes = if (Build.VERSION.SDK_INT >= 31) WIDGET_SIZES.map { (w, h) -> SizeF(w, h) }
            else sizes(manager.getAppWidgetOptions(id)).ifEmpty { listOf(SizeF(250f, 110f)) }
        return views(ctx, sizes, track, cover, wanted)
    }

    internal fun views(ctx: Context, sizes: List<SizeF>, track: Track?, cover: Bitmap?, wanted: Boolean): RemoteViews {
        val art = WidgetArt(ctx, cover)
        val each = sizes.map { s ->
            fun panel(dark: Boolean) = panel(ctx, s, art, track, wanted, dark)
            RemoteViews(ctx.packageName, R.layout.widget).apply {
                removeAllViews(R.id.widget_day); addView(R.id.widget_day, panel(Settings.theme == "dark"))
                removeAllViews(R.id.widget_night); addView(R.id.widget_night, panel(Settings.theme != "light"))
            }
        }
        return when {
            Build.VERSION.SDK_INT >= 31 -> RemoteViews(sizes.zip(each).toMap())
            each.size == 1 -> each[0]
            else -> RemoteViews(each[1], each[0])
        }
    }

    /** Before Android 12: the sizes (dp) the launcher says it shows it at, upright first, then sideways. Empty when it doesn't say. */
    private fun sizes(o: Bundle): List<SizeF> {
        fun dp(key: String) = o.getInt(key).toFloat()
        return listOf(
            SizeF(dp(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH), dp(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)),
            SizeF(dp(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH), dp(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)),
        ).filter { it.width > 0 && it.height > 0 }.distinct()
    }

    /** One look at one size. */
    internal fun panel(ctx: Context, s: SizeF, art: WidgetArt, track: Track?, wanted: Boolean, dark: Boolean): RemoteViews {
        val form = widgetForm(s.width, s.height)
        val empty = track == null || art.cover == null
        val v = RemoteViews(ctx.packageName, if (!empty) form.layout else if (form == WidgetForm.Row) R.layout.widget_empty_row else R.layout.widget_empty)
        v.setImageViewBitmap(R.id.widget_back, art.back(s, dark))
        if (empty) {
            v.setImageViewBitmap(R.id.widget_mark, art.mark)
            v.setViewVisibility(R.id.widget_mark, if (form == WidgetForm.Row || s.height >= 150) View.VISIBLE else View.GONE)
        } else {
            v.setImageViewBitmap(R.id.widget_cover, art.cover(form, s))
            if (form == WidgetForm.Small) v.setImageViewBitmap(R.id.widget_veil, art.veil(s, dark))
        }
        v.setTextViewText(R.id.widget_title, if (empty) WidgetArt.EMPTY else track!!.title)
        v.setTextViewText(R.id.widget_artist, if (empty) "Tap to pick a song" else track!!.artist)
        v.setTextColor(R.id.widget_title, WidgetArt.ink(dark).toArgb())
        v.setTextColor(R.id.widget_artist, WidgetArt.ink2(dark).toArgb())
        if (form == WidgetForm.Large) {
            if (empty) v.setTextViewTextSize(R.id.widget_title, android.util.TypedValue.COMPLEX_UNIT_SP, 20f)
            else {
                v.setInt(R.id.widget_title, "setMaxLines", if (s.height >= 90 + 70 * ctx.resources.configuration.fontScale) 2 else 1) // two when they fit over the buttons
                if (s.height < 150) { // low rows: the text and the buttons move to the edges, so they don't touch
                    val dp = ctx.resources.displayMetrics.density
                    v.setViewPadding(R.id.widget_text, 0, (10 * dp).toInt(), 0, 0)
                    v.setViewPadding(R.id.widget_buttons, 0, 0, 0, (4 * dp).toInt())
                }
            }
        }
        v.setContentDescription(R.id.widget_panel, if (empty) "WeTune. ${WidgetArt.EMPTY}" else "${track!!.title}, ${track.artist}. Opens Now Playing")
        val open = Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).setAction(if (empty) Intent.ACTION_MAIN else MainActivity.NOW_PLAYING)
        v.setOnClickPendingIntent(R.id.widget_panel, PendingIntent.getActivity(ctx, 0, open, PendingIntent.FLAG_IMMUTABLE))
        if (empty) return v
        fun button(view: Int, b: Button, icon: Int, label: String) {
            v.setImageViewResource(view, icon)
            v.setInt(view, "setColorFilter", WidgetArt.ink(dark).toArgb())
            v.setContentDescription(view, label)
            val press = Intent(ctx, WeTuneWidget::class.java).setAction(b.name).addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            v.setOnClickPendingIntent(view, PendingIntent.getBroadcast(ctx, 0, press, PendingIntent.FLAG_IMMUTABLE))
        }
        button(R.id.widget_play, Button.TOGGLE, if (wanted) R.drawable.ic_pause else R.drawable.ic_play, if (wanted) "Pause" else "Play")
        if (form != WidgetForm.Small) button(R.id.widget_next, Button.NEXT, R.drawable.ic_next, "Next")
        if (form == WidgetForm.Large) button(R.id.widget_prev, Button.PREVIOUS, R.drawable.ic_prev, "Previous")
        return v
    }
}

/**
 * The widget's pictures for one [cover] (null: the empty state), each drawn once and shared by the sizes and themes that
 * need the same one. None carries text, and only [back] and [veil], both blur, are ever stretched.
 */
internal class WidgetArt(private val ctx: Context, val cover: Bitmap?) {
    private val dm = ctx.resources.displayMetrics
    /** A sharp picture's side: nine of them take at most two thirds of the 1.5 screens of pictures (6 bytes a pixel) Android allows. */
    private val px = sqrt(dm.widthPixels.toFloat() * dm.heightPixels * 4 / (4 * 9)).coerceAtMost(640f)
    private val made = HashMap<Any, Bitmap>()
    private val round = Build.VERSION.SDK_INT < 31 // before Android 12 the corners are drawn in; after, the phone clips its own
    /** A video's frame, 16:9 (or that in a 4:3 one, with bars): shown whole, not filled into the square. */
    val video = cover != null && cover.width > cover.height * 1.2f
    private val pic = cover?.let { middle(it, if (video) 16f / 9 else 1f) }

    /** The whole ground, under its veil: the cover's blur, or plain. Made for [s]'s shape only as far as the corners need it. */
    fun back(s: SizeF, dark: Boolean): Bitmap = made.getOrPut(if (round) Triple("back", s, dark) else Triple("back", wide(s) && pic != null, dark)) {
        val full = if (round) dm.density else 0f
        if (pic == null) blank(if (round) s.width * full else 2f, if (round) s.height * full else 2f) { drawColor(if (dark) 0xFF1A1A1C.toInt() else 0xFFFFFFFF.toInt()) }
            .also { if (round) corners(it, CORNER * full, CORNER * full) }
        else {
            val b = blur(wide(s))
            blank(if (round) s.width * full else b.width.toFloat(), if (round) s.height * full else b.height.toFloat()) {
                drawBitmap(b, null, RectF(0f, 0f, width.toFloat(), height.toFloat()), SMOOTH)
                drawColor(over(wide(s), dark))
            }.also { if (round) corners(it, CORNER * full, CORNER * full) }
        }
    }

    /** [WidgetForm.Small]: the ground's foot again, [VEIL] high whatever the widget's height, over the cover: whole where the text sits, gone at its top. */
    fun veil(s: SizeF, dark: Boolean): Bitmap = made.getOrPut(Triple("veil", if (round) s else null, dark)) {
        val b = back(s, dark)
        val from = (b.height * (1 - VEIL / if (round) s.height else 216f)).toInt().coerceAtLeast(0)
        Bitmap.createBitmap(b, 0, from, b.width, b.height - from).copy(Bitmap.Config.ARGB_8888, true)
            .also { Canvas(it).fade(0f, (1 - (TEXT * ctx.resources.configuration.fontScale + 20) / VEIL) * it.height, down = true, keepsStart = false) }
    }

    /** The cover, never stretched. Beside the text it fades out to its right; on top (as wide as the widget), at its foot. */
    fun cover(form: WidgetForm, s: SizeF): Bitmap {
        val p = pic!!
        if (form == WidgetForm.Small) return made.getOrPut("top" to if (round) s else null) {
            val h = px * p.height / p.width
            // drawn corners: cut to the widget's height, so its own foot is round too
            blank(px, if (round) minOf(h, px * s.height / s.width) else h) {
                drawBitmap(p, null, RectF(0f, 0f, px, h), SMOOTH)
                fade(h * if (video) 0.6f else 0.75f, h - 1, down = true)
            }.also { if (round) corners(it, CORNER / s.width * px, if (it.height < h - 1) CORNER / s.width * px else 0f) }
        }
        val step = if (video) 10 else 20
        val share = (coverShare(form, s.width, s.height, video) * step).toInt() / step.toFloat() // in steps, so sizes share it
        return made.getOrPut("side" to if (round) s else share) {
            val w = px * share
            blank(w, px) {
                if (video) {
                    // the whole frame across, its own bare blur over and under it: no edge shows
                    drawBitmap(blur(false), null, RectF(0f, 0f, w, px), SMOOTH)
                    val h = w * 9 / 16; val at = RectF(0f, (px - h) / 2, w, (px + h) / 2)
                    val layer = saveLayer(null, null)
                    drawBitmap(p, null, at, SMOOTH)
                    if (at.top > 1) { fade(at.top + h * 0.2f, at.top + 1, down = true); fade(at.bottom - h * 0.2f, at.bottom - 1, down = true) }
                    restoreToCount(layer)
                } else drawBitmap(p, null, RectF(0f, 0f, px, px), SMOOTH)
                fade(w * if (video) 0.72f else 0.58f, w * 0.99f, down = false)
            }.also { if (round) corners(it, CORNER / s.height * px, CORNER / s.height * px) }
        }
    }

    /** The app's icon, its visible 72 of 108 units. */
    val mark: Bitmap by lazy {
        val n = 64 * dm.density
        blank(n, n) {
            clipPath(Path().apply { addRoundRect(0f, 0f, n, n, n * 0.22f, n * 0.22f, Path.Direction.CW) })
            translate(-n / 4, -n / 4); scale(n * 1.5f / 108, n * 1.5f / 108)
            listOf(R.drawable.ic_launcher_background, R.drawable.ic_launcher_foreground).forEach { ContextCompat.getDrawable(ctx, it)?.apply { setBounds(0, 0, 108, 108) }?.draw(this) }
        }
    }

    private fun wide(s: SizeF) = widgetForm(s.width, s.height) != WidgetForm.Small

    /** The cover blurred, small: for a [wide] widget or an upright one. */
    private fun blur(wide: Boolean): Bitmap = made.getOrPut("blur" to wide) {
        val w = HazeMath.PX; val h = if (wide) w * 9 / 20 else w
        val px = IntArray(w * h).also { Bitmap.createScaledBitmap(middle(pic!!, w.toFloat() / h), w, h, true).getPixels(it, 0, w, 0, 0, w, h) }
        Bitmap.createBitmap(HazeMath.blur(px, w, h, HazeMath.boxRadius(BLUR, if (wide) 444f else 214f, 1f, w)), w, h, Bitmap.Config.ARGB_8888)
    }

    /** The veil over [blur], sized where the text and buttons sit: the right of a wide widget, the lower half of an upright one. */
    private fun over(wide: Boolean, dark: Boolean): Int {
        val b = blur(wide); val x = if (wide) b.width / 5 else 0; val y = if (wide) 0 else b.height / 2
        val px = IntArray((b.width - x) * (b.height - y)).also { b.getPixels(it, 0, b.width - x, x, y, b.width - x, b.height - y) }
        return veilInk(dark).copy(alpha = veil(px, dark)).toArgb()
    }

    companion object {
        const val EMPTY = "Nothing played yet"
        private const val CORNER = 28f // dp
        private const val BLUR = 26f // the blur's sigma, dp
        private const val VEIL = 131f // widget_veil's height, dp
        private const val TEXT = 38f // the title and artist's height at font scale 1, dp
        private val SMOOTH = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)

        fun ink(dark: Boolean) = if (dark) Color(0xFFF5F5F7) else Color(0xFF111113)
        fun ink2(dark: Boolean) = com.wetune.ui2.Accent2.softer(ink(dark))
        private fun veilInk(dark: Boolean) = if (dark) Color(0xFF0A0A0C) else Color(0xFFF8F6F4)

        /** The least veil (dark 52 %, light 66 % at least) under which the artist line, the fainter ink, keeps 4.5 : 1 on every one of [px]; dark, none of them is brighter than a page of the app either. Tested. */
        fun veil(px: IntArray, dark: Boolean): Float {
            val colors = px.distinct().map { Color(it) }
            fun reads(a: Float) = colors.all { c -> veiled(c, a, dark).let { contrast(ink2(dark).compositeOver(it), it) >= HazeMath.CONTRAST && !(dark && com.wetune.ui2.Accent2.tooBright(it)) } }
            var lo = if (dark) 0.52f else 0.66f; var hi = 1f
            if (reads(lo)) return lo
            repeat(8) { val m = (lo + hi) / 2; if (reads(m)) hi = m else lo = m }
            return hi
        }

        fun veiled(c: Color, a: Float, dark: Boolean) = veilInk(dark).copy(alpha = a).compositeOver(c)

        private fun blank(w: Float, h: Float, draw: Canvas.() -> Unit): Bitmap =
            Bitmap.createBitmap(w.toInt().coerceAtLeast(1), h.toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888).also { Canvas(it).draw() }

        /** Keeps what's drawn at [from] and none of it at [to] ([keepsStart] false: the other way round). */
        private fun Canvas.fade(from: Float, to: Float, down: Boolean, keepsStart: Boolean = true) = drawPaint(Paint().apply {
            val solid = 0xFF000000.toInt()
            shader = LinearGradient(if (down) 0f else from, if (down) from else 0f, if (down) 0f else to, if (down) to else 0f, if (keepsStart) solid else 0, if (keepsStart) 0 else solid, Shader.TileMode.CLAMP)
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        })

        /** Cuts [b]'s corners out: [top] and [foot] radii, px. */
        private fun corners(b: Bitmap, top: Float, foot: Float) = Canvas(b).drawPath(
            Path().apply { addRoundRect(RectF(0f, 0f, b.width.toFloat(), b.height.toFloat()), floatArrayOf(top, top, top, top, foot, foot, foot, foot), Path.Direction.CW); toggleInverseFillType() },
            Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) },
        )

        /** The middle of [b] at [aspect] (width / height). */
        private fun middle(b: Bitmap, aspect: Float): Bitmap {
            val w = minOf(b.width, (b.height * aspect).toInt()).coerceAtLeast(1); val h = minOf(b.height, (b.width / aspect).toInt()).coerceAtLeast(1)
            return Bitmap.createBitmap(b, (b.width - w) / 2, (b.height - h) / 2, w, h)
        }
    }
}
