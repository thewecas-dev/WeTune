package com.wetune.ui2

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.provider.MediaStore.Images
import android.provider.MediaStore.MediaColumns
import android.text.TextPaint
import android.text.TextUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.wetune.App
import com.wetune.DayText
import com.wetune.Days
import com.wetune.R
import com.wetune.io
import com.wetune.rememberDays
import com.wetune.ui2.kit.*
import com.wetune.youtube.isVideoArt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStream
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Year
import java.time.YearMonth
import java.time.temporal.TemporalAccessor
import java.util.concurrent.ConcurrentHashMap

/* Your days as a picture (board B5), drawn on the phone, and the page that shares one (a moment's too: moments/MomentStill.kt). It leaves the app only when the user picks where to share it. */

/** Lends other apps one picture at a time, from cache/share only. */
class ShareProvider : FileProvider(R.xml.share_paths)

/** The picture of a month, a year or a day, to share or save. Always dark, as the picture is. */
@Composable
internal fun SharePage(r: Route2.Share, top: Dp, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val days = rememberDays()
    val start = weekStart()
    val name = DayText.name(r.of)
    val file = "WeTune $name${if (r.of is YearMonth) " ${r.of.year}" else if (r.of is LocalDate) " ${r.of.year}" else ""}.png"
    val pic by produceState<Bitmap?>(null, r.of, days != null) { if (days != null) value = dayPicture(ctx, days, r.of, start) }
    val art = days?.get(r.of)?.face?.track?.art
    val tint = rememberFootTint(art)
    DisposableEffect(r.key, tint) { if (tint != null) Chrome2.tint[r.key] = tint; onDispose { Chrome2.tint.remove(r.key) } }
    ShareView("Share $name", name, file, art, pic, top, onBack)
}

/** The page of a picture ([pic], null: being made) of [of], to share or save as [file], on [art]'s colour. */
@Composable
internal fun ShareView(title: String, of: String, file: String, art: String?, pic: Bitmap?, top: Dp, onBack: () -> Unit) {
    val tint = rememberFootTint(art)
    val c = T2.c.onField(tint)
    val field by androidx.compose.animation.animateColorAsState(tint ?: c.bg, Motion2.fade(), label = "field")
    val ctx = LocalContext.current
    val toasts = LocalToasts.current
    fun saved() = toasts.show("Picture saved")
    val saveAs = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { u -> // Android 8 and 9: a place of the user's choice needs no permission
        val b = pic
        if (u != null && b != null) io(then = ::saved) { ctx.contentResolver.openOutputStream(u).png(b) }
    }
    CompositionLocalProvider(LocalFrostTint provides { tint }, LocalPageField provides tint) { Box(Modifier.fillMaxSize().background(field)) {
        Column(Modifier.fillMaxSize().padding(top = top + Space2.s).navigationBarsPadding().padding(bottom = Space2.xl)) {
            Row(Modifier.fillMaxWidth().height(Ctl.BAR).padding(horizontal = Space2.gutter), verticalAlignment = Alignment.CenterVertically) {
                CircleButton(Icons2.Close, "Close", onClick = onBack)
                BasicText(title, Modifier.weight(1f).padding(horizontal = Space2.s).semantics { heading() }, style = Type2.title.copy(color = c.text, textAlign = TextAlign.Center), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.width(Ctl.CIRCLE))
            }
            Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = Space2.xl, vertical = Space2.gutter), contentAlignment = Alignment.Center) {
                val b = pic
                if (b == null) Spinner(c.text2, Ctl.ICON)
                else Image(remember(b) { b.asImageBitmap() }, "Picture of $of", Modifier.aspectRatio(b.width / b.height.toFloat()).clip(Shape2.rounded(Shape2.COVER_MAX)))
            }
            // a message stays over the two buttons
            val px = LocalDensity.current
            DisposableEffect(toasts) { onDispose { toasts.clear = 0.dp } }
            Row(Modifier.fillMaxWidth().padding(horizontal = Space2.gutter).onGloballyPositioned { toasts.clear = with(px) { (it.findRootCoordinates().size.height - it.positionInRoot().y).toDp() } }, horizontalArrangement = Arrangement.spacedBy(Space2.m)) {
                PlayButton(false, Modifier.weight(1f), enabled = pic != null, label = "Share", ic = Icons2.Share) { pic?.let { send(ctx, it, file) } }
                PillButton(Icons2.Download, "Save picture", Modifier.weight(1f), enabled = pic != null) {
                    val b = pic
                    if (Build.VERSION.SDK_INT < 29) saveAs.launch(file) else if (b != null) io(then = ::saved) { toGallery(ctx, b, file) }
                }
            }
            BasicText("Shared as a picture. Nothing else leaves your phone.", Modifier.fillMaxWidth().padding(horizontal = Space2.gutter).padding(top = Space2.m), style = Type2.secondary.copy(color = c.text2, textAlign = TextAlign.Center))
        }
    } }
}

private fun OutputStream?.png(b: Bitmap) = checkNotNull(this) { "Couldn't write the picture" }.use { check(b.compress(Bitmap.CompressFormat.PNG, 100, it)) { "Couldn't write the picture" } }

private fun send(ctx: Context, b: Bitmap, name: String) {
    val f = File(App.ctx.cacheDir, "share/$name")
    io(then = {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.share", f)
        val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(send, null))
    }) {
        f.parentFile!!.mkdirs()
        // yesterday's go; a newer one may still be on its way to another app
        f.parentFile!!.listFiles()?.filter { it.lastModified() < System.currentTimeMillis() - 86_400_000 }?.forEach { it.delete() }
        f.outputStream().png(b)
    }
}

/** Into Pictures/WeTune: an app may add its own pictures without asking (Android 10 and later). */
@androidx.annotation.RequiresApi(29)
private fun toGallery(ctx: Context, b: Bitmap, name: String) {
    val to = ctx.contentResolver
    val v = ContentValues().apply {
        put(MediaColumns.DISPLAY_NAME, name); put(MediaColumns.MIME_TYPE, "image/png")
        put(MediaColumns.RELATIVE_PATH, "Pictures/WeTune"); put(MediaColumns.IS_PENDING, 1)
    }
    val u: Uri = checkNotNull(to.insert(Images.Media.EXTERNAL_CONTENT_URI, v)) { "Couldn't save the picture" }
    try {
        to.openOutputStream(u).png(b)
        to.update(u, ContentValues().apply { put(MediaColumns.IS_PENDING, 0) }, null, null)
    } catch (e: Exception) { to.delete(u, null, null); throw e }
}

/** [b] in a [side] square at ([x], [y]), corners cut [r]; a [video]'s picture whole across its middle (4:3 thumbnails only lose their black bars). */
internal fun Canvas.cover(b: Bitmap, x: Float, y: Float, side: Float, r: Float, video: Boolean) {
    val h = if (video) side * 9 / 16 else side
    val to = RectF(x, y + (side - h) / 2, x + side, y + (side + h) / 2)
    val k = maxOf(to.width() / b.width, to.height() / b.height)
    val fit = Matrix().apply { setScale(k, k); postTranslate(to.centerX() - b.width * k / 2, to.centerY() - b.height * k / 2) }
    val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(fit) } }
    drawRoundRect(to, r, r, p)
}

/** The picture's sizes, in the board's units ([SCALE] px each). */
private object Pic {
    const val SCALE = 2.5f // 1080 px wide
    const val W = 432f
    const val PAD = 24f
    const val IN = W - 2 * PAD
    const val HEAD = 76f // the name, a line and the gap under them
    const val FOOT = 38f
    const val YEAR_GAP = 16f
    const val YEAR_NAME = 24f
}

private val Ink = Dark2.text.toArgb()
private val Ink2 = Accent2.softer(Dark2.text).toArgb()

private val DAY_VEIL = Color(0xFF0A0A0B)

/** How much of [DAY_VEIL] lies over the picture's blurred cover [px]: half, more only where a part of it would be brighter than a page may be. Pure, so it's tested. */
internal fun dayShade(px: IntArray): Float {
    val seen = px.distinct().map { Color(HazeMath.saturate(it, NpBackdropStyle.SATURATION)) }
    fun ok(a: Float) = seen.none { Accent2.tooBright(DAY_VEIL.copy(alpha = a).compositeOver(it)) }
    if (ok(0.5f)) return 0.5f
    var lo = 0.5f; var hi = 1f
    repeat(8) { val m = (lo + hi) / 2; if (ok(m)) hi = m else lo = m }
    return hi
}

/** Draws [of]; null: no music in it. A cover that can't be loaded is left a plain square. */
private suspend fun dayPicture(ctx: Context, days: Days, of: TemporalAccessor, start: DayOfWeek): Bitmap? = withContext(Dispatchers.Default) {
    val sum = days[of] ?: return@withContext null
    val monthCell = (Pic.IN - 4f * 6) / 7
    val yearW = (Pic.IN - 2 * Pic.YEAR_GAP) / 3; val yearCell = (yearW - 2f * 6) / 7
    val yearBlock = Pic.YEAR_NAME + 6 * (yearCell + 2) + 8
    val (cell, body) = when (of) {
        is YearMonth -> monthCell to Days.weeks(of, start) * (monthCell + 4) - 4
        is Year -> yearCell to 4 * yearBlock
        else -> Pic.IN to Pic.IN
    }
    val covers = ConcurrentHashMap<String, Bitmap>()
    eachCover(ctx, days.arts(of), (cell * Pic.SCALE).toInt() + 1) { a, b -> covers[a] = b }
    val height = Pic.PAD + Pic.HEAD + body + 49 + Pic.FOOT + Pic.PAD
    val out = Bitmap.createBitmap((Pic.W * Pic.SCALE).toInt(), (height * Pic.SCALE).toInt(), Bitmap.Config.ARGB_8888)
    val c = Canvas(out).apply { drawColor(0xFF101012.toInt()); scale(Pic.SCALE, Pic.SCALE) }
    var shade = 0.5f
    sum.face.track.art?.let { loadHaze(ctx, it) }?.image?.asAndroidBitmap()?.let { b ->
        shade = dayShade(IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) })
        val k = maxOf(Pic.W / b.width, height / b.height) * HazeMath.ZOOM
        val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG).apply { colorFilter = ColorMatrixColorFilter(android.graphics.ColorMatrix().apply { setSaturation(NpBackdropStyle.SATURATION) }) }
        c.drawBitmap(b, Matrix().apply { setScale(k, k); postTranslate((Pic.W - b.width * k) / 2, (height - b.height * k) / 2) }, p)
    }
    c.drawColor(DAY_VEIL.copy(alpha = shade).toArgb())

    val faces = HashMap<Int, Typeface>()
    fun text(s: String, x: Float, y: Float, line: Float, size: Float, weight: Int, color: Int, max: Float, right: Boolean = false, fit: Boolean = false) {
        val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = faces.getOrPut(weight) { Typeface.Builder(ctx.assets, "fonts/geist.ttf").setFontVariationSettings("'wght' $weight").build() ?: Typeface.DEFAULT }
            this.color = color; textSize = size; if (size > 30) letterSpacing = -0.03f
        }
        if (fit) p.textSize = size * minOf(1f, max / p.measureText(s))
        val shown = TextUtils.ellipsize(s, p, max + 1, TextUtils.TruncateAt.END).toString()
        val m = p.fontMetrics
        c.drawText(shown, if (right) x - p.measureText(shown) else x, y + (line - m.descent - m.ascent) / 2, p)
    }
    val none = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Dark2.fill.toArgb(); alpha /= 2 }
    val plain = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Dark2.fill.toArgb() }
    fun day(d: LocalDate, x: Float, y: Float, r: Float) {
        if (!days.counted(d)) return
        val art = days.day[d]?.face?.track?.art
        val b = art?.let { covers[it] }
        if (b != null) c.cover(b, x, y, cell, r, isVideoArt(art)) else c.drawRoundRect(RectF(x, y, x + cell, y + cell), r, r, if (d in days.day) plain else none)
    }
    fun month(m: YearMonth, x: Float, y: Float, gap: Float, r: Float) {
        val lead = Days.lead(m, start)
        for (n in 0 until m.lengthOfMonth()) day(m.atDay(n + 1), x + (lead + n) % 7 * (cell + gap), y + (lead + n) / 7 * (cell + gap), r)
    }

    val x = Pic.PAD
    val headY = if (of is LocalDate) Pic.PAD + body + 16 else Pic.PAD
    val bodyY = if (of is LocalDate) Pic.PAD else Pic.PAD + Pic.HEAD
    text(if (of is LocalDate) DayText.day(of) else DayText.name(of), x, headY, 40f, 34f, 700, Ink, Pic.IN, fit = true)
    text(when (of) { is YearMonth -> "${of.year}"; is LocalDate -> "${DayText.heard(sum.ms)} · ${DayText.plays(sum.listens.size)}"; else -> "Every day's song" }, x, headY + 40, 20f, 15f, 500, Ink2, Pic.IN)
    when (of) {
        is YearMonth -> month(of, x, bodyY, 4f, 9f)
        is Year -> for (n in 0..11) {
            val mx = x + n % 3 * (yearW + Pic.YEAR_GAP); val my = bodyY + n / 3 * yearBlock
            text(DayText.name(of.atMonth(n + 1)), mx, my, 18f, 13f, 600, Ink, yearW)
            month(of.atMonth(n + 1), mx, my + Pic.YEAR_NAME, 2f, 3f)
        }
        else -> day(of as LocalDate, x, bodyY, 24f)
    }
    val foot = height - Pic.PAD - Pic.FOOT
    val top = if (of is LocalDate) sum.face else sum.songs.first()
    text(if (of is LocalDate) "Played ${DayText.times(top.plays)}" else "Most played", x, foot, 18f, 13f, 400, Ink2, 280f)
    text(DayText.title(top.track), x, foot + 18, 20f, 15f, 600, Ink, 280f)
    text("WeTune", Pic.W - Pic.PAD, foot + 18, 20f, 15f, 600, Ink, 90f, right = true)
    out
}
