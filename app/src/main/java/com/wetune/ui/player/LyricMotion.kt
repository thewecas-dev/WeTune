package com.wetune.ui.player

import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.wetune.Lyrics
import com.wetune.Settings
import com.wetune.ui.Motion
import com.wetune.ui.WT
import kotlin.math.exp
import kotlin.math.roundToInt

/** Customize › Lyrics › Animation: how the sung line arrives and how its neighbours sit (see [LyricLine]). */
val LyricAnims = listOf("focus" to "Focus", "wipe" to "Wipe", "bloom" to "Word bloom")

/** The animation chosen; an unknown saved key reads as Focus. */
fun lyricAnim(): String = Settings.lyricsAnim.takeIf { k -> LyricAnims.any { it.first == k } } ?: "focus"


/** Piecewise linear over d = 0, 1, 2, 3 lines from the sung one (≥ 3: [a3]). */
internal fun steps(d: Float, a0: Float, a1: Float, a2: Float, a3: Float = a2): Float {
    val x = d.coerceIn(0f, 3f)
    return when {
        x <= 1f -> a0 + (a1 - a0) * x
        x <= 2f -> a1 + (a2 - a1) * (x - 1f)
        else -> a2 + (a3 - a2) * (x - 2f)
    }
}

/** Focus, full lyrics: size, blur (dp) and alpha at [d] lines from the focus. */
internal fun focusScale(d: Float) = steps(d, 1f, 0.94f, 0.90f)
internal fun focusBlur(d: Float) = steps(d, 0f, 1.5f, 3f)
internal fun focusAlpha(d: Float) = steps(d, 1f, 0.45f, 0.25f, 0.15f)


/**
 * A BlurEffect per 0.25 dp step (up to 3 dp), made once: a moving list never allocates one per frame. Android 12+ only
 * (RenderEffect); [rememberBlurSteps] is null below that, and the lines just scale and dim.
 */
internal class BlurSteps(private val pxPerDp: Float) {
    private val cache = arrayOfNulls<RenderEffect>(13)
    fun at(dp: Float): RenderEffect? {
        val i = (dp * 4f).roundToInt().coerceIn(0, 12)
        if (i == 0) return null
        return cache[i] ?: BlurEffect(i * 0.25f * pxPerDp, i * 0.25f * pxPerDp, TileMode.Decal).also { cache[i] = it }
    }
}

@Composable
internal fun rememberBlurSteps(): BlurSteps? {
    val d = androidx.compose.ui.platform.LocalDensity.current.density
    return remember(d) { if (android.os.Build.VERSION.SDK_INT >= 31) BlurSteps(d) else null }
}

/**
 * A critically damped spring (dampingRatio 1) following a moving target, stepped in the draw phase by the frame's own
 * time: Wipe's edge, so the gaps between words glide instead of stepping. Solved exactly per step, never unstable.
 */
private class EdgeSpring(stiffness: Float) {
    private val w = kotlin.math.sqrt(stiffness)
    var x = 0f; private var v = 0f; private var at = 0L; var live = false
    fun step(target: Float): Float {
        val now = System.nanoTime()
        if (!live) { x = target; v = 0f; at = now; live = true; return x }
        val dt = ((now - at) / 1e9f).coerceIn(0f, 0.1f); at = now
        val a = x - target; val b = v + w * a; val e = exp(-w * dt)
        x = target + (a + b * dt) * e
        v = (b - w * (a + b * dt)) * e
        return x
    }
}

/** [colors] spread from [x0] to [edge], the last [feather] px fading out: Word bloom's colour, stretching as the line fills. */
private fun fillBrush(colors: List<Color>, x0: Float, edge: Float, feather: Float): Brush {
    val cs = if (colors.size >= 2) colors else listOf(colors.first(), colors.first())
    val span = (edge - x0).coerceAtLeast(1f)
    val fe = (feather / span).coerceIn(0f, 1f)
    val stops = cs.mapIndexed { i, c -> (i.toFloat() / cs.lastIndex) * (1f - fe) to c } + (1f to cs.last().copy(alpha = 0f))
    return Brush.horizontalGradient(*stops.toTypedArray(), startX = x0, endX = edge)
}

/** [colors] across a row ([x0]..[x1]) kept only left of a soft [feather]-px ramp centred on [edge]: Wipe's sung part. */
private fun wipeBrush(colors: List<Color>, x0: Float, x1: Float, edge: Float, feather: Float): Brush {
    val cs = (if (colors.size >= 2) colors else listOf(colors.first(), colors.first())).map { it.toArgb() }.toIntArray()
    val col = android.graphics.LinearGradient(x0, 0f, maxOf(x1, x0 + 1f), 0f, cs, null, android.graphics.Shader.TileMode.CLAMP)
    val mask = android.graphics.LinearGradient(edge - feather / 2f, 0f, edge + feather / 2f, 0f, android.graphics.Color.BLACK, android.graphics.Color.TRANSPARENT, android.graphics.Shader.TileMode.CLAMP)
    val shader = android.graphics.ComposeShader(col, mask, android.graphics.PorterDuff.Mode.DST_IN)
    return object : ShaderBrush() { override fun createShader(size: Size): Shader = shader }
}

/** When word [i] ends: its own end, or (a TTML span with none) the next word's start, else 300 ms on: never a 0 ms pop. */
internal fun wordEnd(words: List<Lyrics.Word>, i: Int): Long {
    val w = words[i]
    return if (w.endMs > w.ms) w.endMs else words.getOrNull(i + 1)?.ms?.takeIf { it > w.ms } ?: (w.ms + 300)
}

/** How far word [i] is sung at [t]: 0 before it starts, 1 once it ends, linear between. */
internal fun wordFrac(words: List<Lyrics.Word>, i: Int, t: Long): Float =
    ((t - words[i].ms).toFloat() / (wordEnd(words, i) - words[i].ms)).coerceIn(0f, 1f)

/** Where word [i] sits on [l]: its row and its box from its first letter to the next word's (spaces included, no overlap). */
private class WordBox(val row: Int, val left: Float, val right: Float)

private fun wordBox(l: TextLayoutResult, starts: List<Int>, i: Int, len: Int): WordBox? {
    val s = starts[i].coerceAtMost(len - 1)
    if (s < 0) return null
    val row = l.getLineForOffset(s)
    if (row >= l.lineCount) return null
    val next = starts[i + 1].coerceAtMost(len)
    val left = l.getHorizontalPosition(s, true)
    val right = if (next < len && l.getLineForOffset(next) == row) l.getHorizontalPosition(next, true) else l.getLineRight(row)
    return WordBox(row, minOf(left, right), maxOf(left, right))
}

/**
 * One lyric line in [anim]'s look (Focus, Wipe or Word bloom).
 * Everything that moves is read in the draw phase, so nothing recomposes per frame: [near] (0..1: 1 = the sung line,
 * eased on the caller's clock: Focus's spring, the line's 400 ms dim), [now] (the song's position) for
 * the words. [words]: its word timings when drawn word by word (the [text] is then their joined text), null for line
 * timing only. [startMs] / [nextMs]: this line's start and the next one's (Wipe's line-only fallback). [colors]: the sung
 * line's colours (Settings › Lyrics › Title and sung line), null for White. [lift]: Word bloom's rise (1.5 dp full, 1 dp
 * inline).
 * shortcut: fills run left to right; right-to-left scripts fill in the wrong direction (as the old Classic fill did).
 */
@Composable
internal fun LyricLine(
    text: String, words: List<Lyrics.Word>?, style: TextStyle, colors: List<Color>?, anim: String,
    near: () -> Float, now: State<Long>, id: String, startMs: Long, nextMs: Long,
    modifier: Modifier = Modifier, lift: Dp = 1.5.dp, maxLines: Int = Int.MAX_VALUE,
) {
    val on = WT.c.on
    val ink = colors ?: listOf(on)
    val brush = remember(colors) { colors?.let { if (it.size >= 2) Brush.horizontalGradient(it) else SolidColor(it.single()) } }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val starts = remember(words) { words?.runningFold(0) { a, w -> a + w.text.length } }
    val spring = remember { EdgeSpring(300f) }
    val clip = remember { Path() }
    // the base text's colour: the unsung part dims as the line comes in (never in one frame)
    val dimTo = when (anim) { "wipe" -> 0.35f; "focus" -> if (words != null) 0.4f else 1f; else -> 1f }
    BasicText(
        text,
        modifier.drawWithContent {
            val k = near().coerceIn(0f, 1f)
            val l = layout
            if (k <= 0f || l == null || text.isEmpty()) { spring.live = false; drawContent(); return@drawWithContent }
            val t = now.value + Lyrics.offset(id)
            when (anim) {
                "wipe" -> {
                    drawContent()
                    // the edge as a distance in reading order (row 1, then row 2), smoothed by the spring
                    val rows = l.lineCount
                    var total = 0f
                    for (r in 0 until rows) total += l.getLineRight(r) - l.getLineLeft(r)
                    val target = if (words != null && starts != null) {
                        val wi = words.indexOfLast { it.ms <= t }
                        if (wi < 0) 0f else {
                            // today's per-word edge: start of the word + progress × its width
                            val w = words[wi]
                            val s = starts[wi].coerceAtMost(text.length - 1)
                            val en = (starts[wi] + w.text.trimEnd().length).coerceIn(s, text.length)
                            val row = l.getLineForOffset(s)
                            val xs = l.getHorizontalPosition(s, true)
                            val xe = if (l.getLineForOffset((en - 1).coerceAtLeast(s)) == row) l.getHorizontalPosition(en, true) else l.getLineRight(row)
                            val frac = wordFrac(words, wi, t)
                            var before = 0f
                            for (r in 0 until row) before += l.getLineRight(r) - l.getLineLeft(r)
                            before + (xs - l.getLineLeft(row)) + (xe - xs) * frac
                        }
                    } else total * ((t - startMs).toFloat() / (0.85f * (nextMs - startMs).coerceAtLeast(1))).coerceIn(0f, 1f) // finishes 15 % early
                    val e = spring.step(target)
                    val feather = 28.dp.toPx()
                    var acc = 0f
                    for (r in 0 until rows) {
                        val x0 = l.getLineLeft(r); val x1 = l.getLineRight(r)
                        val local = e - acc
                        acc += x1 - x0
                        if (local <= -feather / 2f) break
                        clipRect(0f, l.getLineTop(r), size.width, l.getLineBottom(r)) {
                            drawText(l, wipeBrush(ink, x0, x1, x0 + local, feather), alpha = k, shadow = androidx.compose.ui.graphics.Shadow.None)
                        }
                    }
                }
                "bloom" -> if (words == null || starts == null) {
                    // line timing only: the whole line lifts and colours
                    val dy = -lift.toPx() * k
                    translate(top = dy) {
                        this@drawWithContent.drawContent()
                        if (brush != null) drawText(l, brush, alpha = k, shadow = androidx.compose.ui.graphics.Shadow.None)
                    }
                } else drawWords(l, words, starts, text.length, t, k, on, ink, lift.toPx())
                else -> { // focus
                    drawContent()
                    if (words != null && starts != null) {
                        // today's fill: same timing, hard edge; the colour leaves with the focus
                        val wi = words.indexOfLast { it.ms <= t }
                        if (wi >= 0) {
                            val w = words[wi]
                            val s = starts[wi].coerceAtMost(text.length - 1)
                            val en = (starts[wi] + w.text.trimEnd().length).coerceIn(s, text.length)
                            val frac = wordFrac(words, wi, t)
                            val row = l.getLineForOffset(s)
                            val xs = l.getHorizontalPosition(s, true)
                            val xe = if (l.getLineForOffset((en - 1).coerceAtLeast(s)) == row) l.getHorizontalPosition(en, true) else l.getLineRight(row)
                            val top = l.getLineTop(row)
                            clip.reset()
                            if (top > 0f) clip.addRect(androidx.compose.ui.geometry.Rect(0f, 0f, size.width, top))
                            clip.addRect(androidx.compose.ui.geometry.Rect(0f, top, xs + (xe - xs) * frac, l.getLineBottom(row)))
                            clipPath(clip) {
                                if (brush != null) drawText(l, brush, alpha = k, shadow = androidx.compose.ui.graphics.Shadow.None)
                                else drawText(l, on, alpha = k, shadow = androidx.compose.ui.graphics.Shadow.None)
                            }
                        }
                    } else if (brush != null) drawText(l, brush, alpha = k, shadow = androidx.compose.ui.graphics.Shadow.None)
                }
            }
        },
        style.copy(color = Color.Unspecified), onTextLayout = { layout = it },
        overflow = TextOverflow.Ellipsis, maxLines = maxLines, softWrap = maxLines > 1,
        color = { on.copy(alpha = on.alpha * (1f + (dimTo - 1f) * near().coerceIn(0f, 1f))) },
    )
}

/**
 * Word bloom, word by word: each word drawn on its own (clipped to its box, so a Hindi vowel sign stays with its
 * letter), its alpha easing 40 % → full and up [liftPx] over min(260 ms, the word) as it starts, the colour stretching
 * from the line start to a 6 dp soft fill edge. [k] eases the line in and out (its lift and colour settle back with the
 * line's dim).
 */
private fun DrawScope.drawWords(
    l: TextLayoutResult, words: List<Lyrics.Word>, starts: List<Int>, len: Int, t: Long, k: Float,
    on: Color, ink: List<Color>, liftPx: Float,
) {
    val rest = 1f + (0.4f - 1f) * k // an unsung word, dimming as the line comes in
    // the fill edge: today's word timing (start of word + progress × its width)
    var edgeRow = -1; var edgeX = 0f
    val wi = words.indexOfLast { it.ms <= t }
    if (wi >= 0) wordBox(l, starts, wi, len)?.let { b ->
        edgeRow = b.row; edgeX = b.left + (b.right - b.left) * wordFrac(words, wi, t)
    }
    val feather = 6.dp.toPx()
    var brushRow = -2; var rowBrush: Brush? = null
    for (i in words.indices) {
        val b = wordBox(l, starts, i, len) ?: continue
        val w = words[i]
        val p = if (w.ms > t) 0f else Motion.Decelerate.transform(((t - w.ms).toFloat() / minOf(260L, wordEnd(words, i) - w.ms)).coerceIn(0f, 1f))
        val a = rest + (1f - rest) * p
        val dy = -liftPx * p * k
        val top = l.getLineTop(b.row); val bottom = l.getLineBottom(b.row)
        clipRect(b.left, top - liftPx, b.right, bottom) {
            translate(top = dy) {
                drawText(l, on, alpha = a, shadow = androidx.compose.ui.graphics.Shadow.None)
                if (b.row <= edgeRow) {
                    if (brushRow != b.row) {
                        brushRow = b.row
                        val x0 = l.getLineLeft(b.row)
                        rowBrush = if (b.row < edgeRow) fillBrush(ink, x0, l.getLineRight(b.row) + feather, feather) else fillBrush(ink, x0, edgeX + feather, feather)
                    }
                    rowBrush?.let { drawText(l, it, alpha = k, shadow = androidx.compose.ui.graphics.Shadow.None) }
                }
            }
        }
    }
}

