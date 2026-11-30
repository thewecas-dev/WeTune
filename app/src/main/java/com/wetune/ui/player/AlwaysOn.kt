package com.wetune.ui.player

import android.content.pm.ActivityInfo
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.wetune.Lyrics
import com.wetune.Playback
import com.wetune.Settings
import com.wetune.sources.Track
import com.wetune.ui.Cover
import com.wetune.ui.Ic
import com.wetune.ui.Icon
import com.wetune.ui.Icons
import com.wetune.ui.Txt
import com.wetune.ui.Type
import com.wetune.ui.press
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Standby mode: a small, still song card on pure black for leaving the phone playing (low power: nothing moves; it
 * redraws only when the minute or the lyric line changes, and shifts a few dp each minute against burn-in). Portrait
 * and landscape: while it shows, the phone may turn (following its rotation lock).
 * Settings › Now Playing › Standby mode: keep the screen on while Now Playing is open, standby after a while without a
 * touch, its look, clock, lyrics, controls and brightness. Or straight away from the Standby segment on the artwork.
 * No buttons: double tap left / middle / right for previous / play-pause / next, triple tap to leave. No swipes.
 */
object AlwaysOn {
    var on by mutableStateOf(false); private set
    /** Last touch anywhere in the app (ms, uptime): the idle timer counts from it. */
    @Volatile var lastTouch = SystemClock.uptimeMillis()

    fun enter() { on = true }
    fun exit() { on = false; lastTouch = SystemClock.uptimeMillis() }

    val Styles = listOf("split" to "Split", "strip" to "Strip", "lyric" to "Lyric", "frame" to "Frame")
    val Delays = listOf("0" to "Never", "15" to "15 s", "30" to "30 s", "60" to "1 min", "120" to "2 min")
    /** The chosen look; looks from before the redesign read as Split. */
    val style: String get() = Settings.aodStyle.takeIf { s -> Styles.any { it.first == s } } ?: "split"
}


/** Keeps the screen on, runs the idle timer and shows standby over everything; once, at the app's root. */
@Composable
fun AlwaysOnHost() {
    val open = NowPlaying.isOpen
    val on = AlwaysOn.on
    val view = LocalView.current
    // the screen stays on while Now Playing shows (when chosen) and always in standby
    val keep = on || (open && Settings.npKeepOn)
    DisposableEffect(keep) { view.keepScreenOn = keep; onDispose { view.keepScreenOn = false } }
    // no touch for the chosen time while Now Playing shows: standby
    val after = (Settings.aodAfter.toIntOrNull() ?: 0) * 1000L
    LaunchedEffect(open, on, Settings.npKeepOn, after) {
        if (!open || on || !Settings.npKeepOn || after <= 0) return@LaunchedEffect
        AlwaysOn.lastTouch = SystemClock.uptimeMillis()
        while (true) {
            val left = after - (SystemClock.uptimeMillis() - AlwaysOn.lastTouch)
            if (left <= 0) { AlwaysOn.enter(); break }
            delay(left)
        }
    }
    // Now Playing closed or the song gone: standby goes too
    LaunchedEffect(open, Playback.current == null) { if (on && (!open || Playback.current == null)) AlwaysOn.exit() }
    // the phone's brightness (or dimmed), no system bars, free to turn sideways while it shows; back to normal after
    DisposableEffect(on) {
        val a = view.context as? android.app.Activity
        val w = a?.window
        if (on && w != null) {
            if (!Settings.aodSystemBrightness) w.attributes = w.attributes.apply { screenBrightness = 0.08f }
            WindowCompat.getInsetsController(w, view).hide(WindowInsetsCompat.Type.systemBars())
            a.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER // follows the phone's rotation lock
        }
        onDispose {
            if (on && w != null) {
                w.attributes = w.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
                WindowCompat.getInsetsController(w, view).show(WindowInsetsCompat.Type.systemBars())
                a.requestedOrientation = if (Settings.autoRotate) ActivityInfo.SCREEN_ORIENTATION_USER else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            }
        }
    }
    BackHandler(on) { AlwaysOn.exit() }
    AnimatedVisibility(on, enter = fadeIn(tween(600)), exit = fadeOut(tween(250))) {
        val t = Playback.current
        // no buttons on screen: double tap the left third for previous, the middle for play / pause, the right third
        // for next; triple tap anywhere to leave. A short buzz says it was taken. Screen readers get the same as actions.
        Box(
            Modifier.fillMaxSize().background(Color.Black)
                .pointerInput(Unit) { standbyTaps(view) }
                .semantics {
                    contentDescription = "Standby"
                    customActions = listOf(
                        CustomAccessibilityAction("Previous") { Playback.prev(); true },
                        CustomAccessibilityAction("Play or pause") { Playback.toggle(); true },
                        CustomAccessibilityAction("Next") { Playback.next(); true },
                        CustomAccessibilityAction("Leave standby") { AlwaysOn.exit(); true },
                    )
                },
        ) {
            if (t != null) AlwaysOnScreen(t)
        }
    }
}

// bright with the phone's own brightness; dimmer greys when standby dims the screen itself
private val Grey1 get() = if (Settings.aodSystemBrightness) Color(0xFFF2F2F2) else Color(0xFFD8D8D8)
private val Grey2 get() = if (Settings.aodSystemBrightness) Color(0xFFC4C4C4) else Color(0xFF9A9A9A)
private val Grey3 get() = if (Settings.aodSystemBrightness) Color(0xFF959595) else Color(0xFF6E6E6E)
private val Track2 get() = if (Settings.aodSystemBrightness) Color(0xFF1E1E1E) else Color(0xFF161616)
private val artAlpha get() = if (Settings.aodSystemBrightness) 1f else 0.85f


@Composable
private fun AlwaysOnScreen(t: Track) {
    val ctx = LocalContext.current
    // the minute: the clock, the burn-in shift and the progress line move on only then
    val minute by produceState(System.currentTimeMillis() / 60_000) {
        while (true) { delay(60_000 - System.currentTimeMillis() % 60_000 + 50); value = System.currentTimeMillis() / 60_000 }
    }
    val now = remember(minute) { java.util.Date(minute * 60_000) }
    val s = Standby(
        t,
        time = remember(minute) { android.text.format.DateFormat.getTimeFormat(ctx).format(now) },
        date = remember(minute) { android.text.format.DateFormat.format("EEEE, d MMMM", now).toString() },
        clock = Settings.aodClock,
        line = if (Settings.aodLyrics) lyricLine(t) else null,
        // as of this minute (it doesn't creep: nothing redraws in between); a play / pause / seek re-reads it
        progress = remember(minute, t.id, Playback.clock) { Playback.duration().let { d -> if (d > 0) (Playback.position().toFloat() / d).coerceIn(0f, 1f) else 0f } },
    )
    // burn-in: a 5×5 grid of spots 4 dp apart, a new one each minute
    val shift = Modifier.offset(((minute % 5) - 2).toInt().times(4).dp, (((minute / 5) % 5) - 2).toInt().times(4).dp)
    BoxWithConstraints(Modifier.fillMaxSize().then(shift)) {
        val wide = maxWidth > maxHeight
        when (AlwaysOn.style) {
            "strip" -> if (wide) StripWide(s) else Strip(s)
            "lyric" -> if (wide) LyricWide(s) else LyricTall(s)
            "frame" -> if (wide) FrameWide(s) else Frame(s)
            else -> if (wide) SplitWide(s) else Split(s)
        }
    }
}

/** What every look shows. */
private class Standby(val t: Track, val time: String, val date: String, val clock: Boolean, val line: String?, val progress: Float)

private fun big(size: Int, weight: FontWeight = FontWeight.ExtraLight) = Type.body.copy(fontSize = size.sp, fontWeight = weight, letterSpacing = (-0.04).em, lineHeight = size.sp, fontFeatureSettings = "tnum")
private val Double.em get() = androidx.compose.ui.unit.TextUnit(this.toFloat(), androidx.compose.ui.unit.TextUnitType.Em)
private fun text(size: Int, weight: FontWeight = FontWeight.Normal, align: TextAlign = TextAlign.Start) = Type.body.copy(fontSize = size.sp, fontWeight = weight, textAlign = align)

@Composable
private fun Title(t: Track, size: Int = 17, center: Boolean = false, artistLine: String = t.artist) {
    val a = if (center) TextAlign.Center else TextAlign.Start
    Txt(t.title, text(size, FontWeight.Medium, a), color = Grey1)
    Txt(artistLine, text(14, align = a), color = Grey3)
}

@Composable
private fun Lyric(s: Standby, size: Int = 16, center: Boolean = false, modifier: Modifier = Modifier) {
    val l = s.line ?: return
    Txt(l, text(size, align = if (center) TextAlign.Center else TextAlign.Start), modifier, color = Grey2, lines = 2)
}

@Composable
private fun Progress(f: Float, modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().height(2.dp).background(Track2)) {
    Box(Modifier.fillMaxWidth(f).fillMaxHeight().background(Grey2))
}

// ---- A · Split: a big clock, the song card below (side by side when wide) ----

@Composable
private fun BoxScope.Split(s: Standby) {
    if (s.clock) Column(Modifier.align(Alignment.TopStart).padding(start = 40.dp, top = 260.dp)) {
        BigClock(s.time, 104)
        Txt(s.date, text(16), Modifier.padding(start = 6.dp, top = 8.dp), color = Grey3)
    }
    Column(Modifier.align(Alignment.BottomStart).padding(start = 40.dp, end = 40.dp, bottom = 150.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Lyric(s)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Cover(s.t.art, 60.dp, 10.dp, Modifier.alpha(artAlpha))
            Column(Modifier.padding(start = 14.dp)) { Title(s.t) }
        }
    }
}

@Composable
private fun BoxScope.SplitWide(s: Standby) {
    Row(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).fillMaxHeight().padding(start = 72.dp), verticalArrangement = Arrangement.Center) {
            if (s.clock) { BigClock(s.time, 92); Txt(s.date, text(15), Modifier.padding(start = 5.dp, top = 6.dp), color = Grey3) }
        }
        Box(Modifier.width(1.dp).fillMaxHeight().background(Track2))
        Column(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 72.dp), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) {
            Cover(s.t.art, 140.dp, 14.dp, Modifier.alpha(artAlpha))
            Column { Title(s.t) }
            Lyric(s)
        }
    }
}

// ---- B · Strip: one row (cover, title, artist), a hairline of progress, the lyric ----

@Composable
private fun StripBody(s: Standby) {
    if (s.clock) Txt("${s.time} · ${s.date}", text(15), color = Grey3)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Cover(s.t.art, 64.dp, 12.dp, Modifier.alpha(artAlpha))
        Column(Modifier.padding(start = 16.dp)) { Title(s.t, size = 18, artistLine = listOf(s.t.artist, s.t.album).filter { it.isNotBlank() }.joinToString(" · ")) }
    }
    Progress(s.progress)
    Lyric(s, size = 15)
}

@Composable
private fun BoxScope.Strip(s: Standby) =
    Column(Modifier.align(Alignment.Center).padding(horizontal = 40.dp).padding(bottom = 60.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) { StripBody(s) }

@Composable
private fun BoxScope.StripWide(s: Standby) =
    Column(Modifier.align(Alignment.Center).widthIn(max = 640.dp).padding(horizontal = 40.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) { StripBody(s) }

// ---- C · Lyric: the sung line in the middle, the song small ----

@Composable
private fun BoxScope.LyricTall(s: Standby) {
    if (s.clock) Txt(s.time, text(15, align = TextAlign.Center), Modifier.align(Alignment.TopCenter).padding(top = 96.dp), color = Grey3)
    Column(Modifier.align(Alignment.Center).padding(horizontal = 48.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        // no synced lyrics (or lyrics off): the title takes the line's place
        if (s.line != null) Txt(s.line, text(26, FontWeight.Medium, TextAlign.Center), color = Grey1, lines = 4)
        else Txt(s.t.title, text(26, FontWeight.Medium, TextAlign.Center), color = Grey1, lines = 2)
        Txt(if (s.line != null) "${s.t.title} · ${s.t.artist}" else s.t.artist, text(14, align = TextAlign.Center), color = Grey3)
    }
}

@Composable
private fun BoxScope.LyricWide(s: Standby) {
    val main = s.line ?: s.t.title
    Txt(main, text(36, FontWeight.Medium, TextAlign.Center), Modifier.align(Alignment.Center).padding(horizontal = 120.dp), color = Grey1, lines = 3)
    Row(Modifier.align(Alignment.BottomStart).padding(start = 72.dp, bottom = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Cover(s.t.art, 40.dp, 8.dp, Modifier.alpha(artAlpha))
        Txt("${s.t.title} · ${s.t.artist}", text(14), Modifier.padding(start = 12.dp), color = Grey2)
    }
    if (s.clock) Txt(s.time, text(15), Modifier.align(Alignment.BottomEnd).padding(end = 72.dp, bottom = 56.dp), color = Grey3)
}

// ---- D · Frame: a larger cover with the title (cover left, clock and title right when wide) ----

@Composable
private fun BoxScope.Frame(s: Standby) {
    if (s.clock) Txt(s.time, text(15, align = TextAlign.Center), Modifier.align(Alignment.TopCenter).padding(top = 96.dp), color = Grey3)
    Column(Modifier.align(Alignment.Center).padding(bottom = 60.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Cover(s.t.art, 220.dp, 18.dp, Modifier.alpha(artAlpha))
        Spacer(Modifier.height(18.dp))
        Title(s.t, center = true)
        Lyric(s, size = 15, center = true, modifier = Modifier.padding(top = 14.dp).widthIn(max = 320.dp))
    }
}

@Composable
private fun BoxScope.FrameWide(s: Standby) {
    Row(Modifier.align(Alignment.Center).padding(horizontal = 72.dp), verticalAlignment = Alignment.CenterVertically) {
        Cover(s.t.art, 260.dp, 20.dp, Modifier.alpha(artAlpha))
        Column(Modifier.padding(start = 56.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (s.clock) BigClock(s.time, 72, Modifier.padding(bottom = 12.dp))
            Txt(s.t.title, text(26, FontWeight.Medium), color = Grey1)
            Txt(listOf(s.t.artist, s.t.album).filter { it.isNotBlank() }.joinToString(" · "), text(16), color = Grey3)
            Lyric(s, modifier = Modifier.padding(top = 6.dp))
        }
    }
}


/**
 * The lyric line being sung, as still text: it changes only when the next synced line starts (a timer to that line,
 * nothing in between). Null without synced lyrics.
 */
@Composable
private fun lyricLine(t: Track): String? {
    val lines by produceState<List<Lyrics.Line>?>(null, t.id) { value = withContext(Dispatchers.IO) { runCatching { Lyrics.fetch(t) }.getOrNull() } }
    val synced = lines?.filter { it.ms >= 0 && it.text.isNotBlank() }?.takeIf { it.isNotEmpty() } ?: return null
    val clock = Playback.clock // a play / pause / seek re-reads the line
    val text by produceState<String?>(null, synced, clock) {
        while (true) {
            val off = Lyrics.offset(t.id)
            val pos = clock.at(System.nanoTime() / 1_000_000) // the clock's own time base
            val i = synced.indexOfLast { it.ms - off <= pos }
            value = synced.getOrNull(i)?.text
            if (!clock.playing) break
            val next = synced.getOrNull(i + 1) ?: break
            delay(((next.ms - off - pos) / clock.speed.coerceAtLeast(0.1f)).toLong().coerceAtLeast(50))
        }
    }
    return text
}

/** Taps closer together than this count as one double or triple tap. */
private const val MULTI_TAP_MS = 320L

/**
 * Standby's taps: counts taps that land close together in time; once the taps stop, two of them act by where the
 * second landed (left third: previous, middle: play / pause, right third: next) and three or more leave standby.
 * A single tap does nothing (pockets, a stray touch).
 */
private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.standbyTaps(view: android.view.View) {
    var count = 0
    var lastX = 0f
    kotlinx.coroutines.coroutineScope {
        var pending: kotlinx.coroutines.Job? = null
        awaitEachGesture {
            awaitFirstDown()
            val up = waitForUpOrCancellation() ?: return@awaitEachGesture
            lastX = up.position.x
            count++
            pending?.cancel()
            pending = launch {
                delay(MULTI_TAP_MS) // wait: a third tap may still come
                val n = count; count = 0
                val third = lastX / size.width
                val act: (() -> Unit)? = when {
                    n >= 3 -> AlwaysOn::exit
                    n == 2 && third < 1f / 3 -> Playback::prev
                    n == 2 && third > 2f / 3 -> Playback::next
                    n == 2 -> Playback::toggle
                    else -> null
                }
                if (act != null) { view.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY); act() }
            }
        }
    }
}

/**
 * A big clock whose digits carry it: a 12-hour "am" / "pm" (whatever the phone's language calls it) is set at a third
 * of the size on the same baseline, so it reads as a label, not as two more giant letters.
 */
@Composable
private fun BigClock(time: String, size: Int, modifier: Modifier = Modifier) {
    val (digits, suffix) = clockParts(time)
    val text = androidx.compose.ui.text.buildAnnotatedString {
        append(digits)
        if (suffix.isNotEmpty()) {
            pushStyle(androidx.compose.ui.text.SpanStyle(fontSize = (size * 0.32f).sp, fontWeight = FontWeight.Light, letterSpacing = 0.sp))
            append(" "); append(suffix)
            pop()
        }
    }
    androidx.compose.foundation.text.BasicText(text, modifier, big(size).copy(color = Grey1), maxLines = 1, softWrap = false)
}

/** "7:59 pm" → ("7:59", "pm"); "19:59" → ("19:59", ""). The space before am / pm may be a narrow no-break one. */
internal fun clockParts(time: String): Pair<String, String> {
    val t = time.trim()
    val i = t.indexOfLast { it.isWhitespace() || it == '\u202F' || it == '\u00A0' }
    if (i <= 0) return t to ""
    val tail = t.substring(i + 1)
    return if (tail.isNotEmpty() && tail.none { it.isDigit() }) t.substring(0, i).trim() to tail else t to ""
}
