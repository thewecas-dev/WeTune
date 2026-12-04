package com.wetune.ui.player

import android.content.pm.ActivityInfo
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.em
import com.wetune.ui.CoverTone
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

    /** The looks from the round-2 design board (stable keys: they're saved). Record is the default. */
    val Styles = listOf(
        "record" to "Record", "disc" to "Disc", "disc_rising" to "Disc, rising",
        "tiles" to "Tiles", "tiles2" to "Tiles, two up", "tiles_cover" to "Tiles, cover",
        "poster" to "Poster", "stack" to "Stack",
    )
    /** The screen while Now Playing is open (Settings › Standby): sleeps, stays on, or stays on and goes to standby after a while. */
    val Screens = listOf("sleeps" to "Screen sleeps", "on" to "Stays on", "15" to "Standby after 15 s", "30" to "30 s", "60" to "1 min", "120" to "2 min")
    /** The chosen look; looks from before the redesign read as the nearest new one. */
    val style: String get() = com.wetune.standbyStyleMigration(Settings.aodStyle)
}


/** Keeps the screen on, runs the idle timer and shows standby over everything; once, at the app's root. */
@Composable
fun AlwaysOnHost() {
    val open = NowPlaying.isOpen
    val on = AlwaysOn.on
    val view = LocalView.current
    // the screen stays on while Now Playing shows (when chosen) and always in standby
    val keepOn = Settings.npScreen != "sleeps"
    val keep = on || (open && keepOn)
    DisposableEffect(keep) { view.keepScreenOn = keep; onDispose { view.keepScreenOn = false } }
    // no touch for the chosen time while Now Playing shows: standby
    val after = (Settings.npScreen.toIntOrNull() ?: 0) * 1000L
    LaunchedEffect(open, on, after) {
        if (!open || on || after <= 0) return@LaunchedEffect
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
private val Grey1 get() = if (Settings.aodSystemBrightness) Color(0xFFEDEDED) else Color(0xFFD8D8D8)
private val Grey2 get() = if (Settings.aodSystemBrightness) Color(0xFFD1D1D6) else Color(0xFF9A9A9A)
private val Grey3 get() = if (Settings.aodSystemBrightness) Color(0xFF8E8E93) else Color(0xFF6E6E6E)
private val Outline = Color(0xFF2C2C2E)
private val Track2 = Color(0xFF3A3A3C)


@Composable
internal fun AlwaysOnScreen(t: Track, style: String = AlwaysOn.style) {
    val ctx = LocalContext.current
    // the minute: the clock, the burn-in shift and the progress move on only then (the disc spins on its own)
    val minute by produceState(System.currentTimeMillis() / 60_000) {
        while (true) { delay(60_000 - System.currentTimeMillis() % 60_000 + 50); value = System.currentTimeMillis() / 60_000 }
    }
    val now = remember(minute) { java.util.Date(minute * 60_000) }
    val cal = remember(minute) { java.util.Calendar.getInstance().apply { time = now } }
    val time = remember(minute) { clockParts(android.text.format.DateFormat.getTimeFormat(ctx).format(now)).first }
    // as of this minute (it doesn't creep: nothing redraws in between); a play / pause / seek re-reads it
    val pos = remember(minute, t.id, Playback.clock) { Playback.position() }
    val dur = remember(minute, t.id, Playback.clock) { Playback.duration() }
    // the cover's main hue (its dominant colour) and its sharpest one (the most colourful sample)
    val main by produceState(CoverTone.cached(t.art), t.art) { value = CoverTone.of(ctx, t.art) }
    val sharp = coverTones(coverColors(t.art))?.first?.toArgb()
    val s = Standby(
        t, time,
        hh = time.substringBefore(':').substringBefore('.').padStart(2, '0'),
        mm = time.substringAfter(':', time.substringAfter('.', "")),
        date = remember(minute) { android.text.format.DateFormat.format("EEEE, d MMMM", now).toString() },
        dow = remember(minute) { android.text.format.DateFormat.format("EEE", now).toString() },
        dnum = cal.get(java.util.Calendar.DAY_OF_MONTH).toString(),
        h = cal.get(java.util.Calendar.HOUR_OF_DAY), m = cal.get(java.util.Calendar.MINUTE),
        clock = Settings.aodClock,
        line = if (Settings.aodLyrics) lyricLine(t) else null,
        progress = if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f,
        el = mmss(pos), len = mmss(dur),
        swap = (minute / 60) % 2 == 1L, // burn-in: the tiles trade places every hour
        main = hue(main), sharp = hue(sharp),
    )
    // burn-in: a 5×5 grid of spots 4 dp apart, a new one each minute
    val shift = Modifier.offset(((minute % 5) - 2).toInt().times(4).dp, (((minute / 5) % 5) - 2).toInt().times(4).dp)
    BoxWithConstraints(Modifier.fillMaxSize().then(shift)) {
        // every look is laid out on the design board's frame (the test phone, 501 × 1113 dp) and scaled to fit this
        // screen; text in dp, so the frame's text matches the board whatever the font scale
        val wide = maxWidth > maxHeight
        val fw = if (wide) 1113.dp else 501.dp
        val fh = if (wide) 501.dp else 1113.dp
        val k = minOf(maxWidth / fw, maxHeight / fh)
        val d = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(d.density * k, 1f)) {
            Box(Modifier.align(Alignment.Center).requiredSize(fw, fh)) {
                when (style) {
                    "tiles" -> Tiles(s, wide)
                    "tiles2" -> TilesTwo(s, wide)
                    "tiles_cover" -> TilesCover(s, wide)
                    "disc" -> DiscLook(s, wide, record = false)
                    "disc_rising" -> DiscRising(s, wide)
                    "poster" -> Poster(s, wide)
                    "stack" -> Stack(s, wide)
                    else -> DiscLook(s, wide, record = true)
                }
            }
        }
    }
}

/** What every look shows. [main] and [sharp] are the cover's hues (null for a colourless cover: greys). */
private class Standby(
    val t: Track, val time: String, val hh: String, val mm: String, val date: String, val dow: String, val dnum: String,
    val h: Int, val m: Int, val clock: Boolean, val line: String?, val progress: Float, val el: String, val len: String,
    val swap: Boolean, val main: Float?, val sharp: Float?,
) {
    // (the disc no longer steps 6° a minute: it spins as a record does, see [recordSpin])
}

private fun mmss(ms: Long) = "%d:%02d".format(ms / 60_000, ms / 1000 % 60)

/** A colour's hue, or null when it's (nearly) grey. */
private fun hue(argb: Int?): Float? {
    argb ?: return null
    val hsv = FloatArray(3).also { android.graphics.Color.colorToHSV(argb, it) }
    return if (hsv[1] < 0.15f || hsv[2] < 0.12f) null else hsv[0]
}

// the cover's hue at fixed levels, so every cover reads the same (a colourless cover gives greys)
private fun hsl(h: Float?, s: Float, l: Float) = Color.hsl(h ?: 0f, if (h == null) 0f else s, l)
private fun fill(h: Float?) = hsl(h, 0.66f, 0.72f) // tile fill, rings: light enough for dark text
private fun bright(h: Float?) = hsl(h, 0.85f, 0.6f) // lines, hands, the poster clock
private fun deep(h: Float?) = hsl(h, 0.3f, 0.15f) // a ring's track
private fun dark(h: Float?) = hsl(h, 0.3f, 0.08f) // text on a fill
private fun ink(h: Float?) = hsl(h, 0.35f, 0.24f) // quieter text on a fill

private fun Modifier.at(x: Int, y: Int) = offset(x.dp, y.dp)

/** A tile at the board's spot; every other hour mirrored across [span] (sideways when wide, up / down when tall). */
private fun Modifier.tile(s: Standby, wide: Boolean, x: Int, y: Int, w: Int, h: Int, span: IntRange) = offset(
    (if (s.swap && wide) span.first + span.last - x - w else x).dp,
    (if (s.swap && !wide) span.first + span.last - y - h else y).dp,
).size(w.dp, h.dp)

private val TileShape = RoundedCornerShape(32.dp)
private fun Modifier.outlined(color: Color = Outline) = border(2.dp, color, TileShape)

/** Text at the board's size (dp) and weight. */
@Composable
private fun T(
    text: String, size: Int, modifier: Modifier = Modifier, color: Color = Grey1, weight: Int = 400, track: Float = 0f,
    lh: Float = 0f, align: TextAlign = TextAlign.Start, lines: Int = 1,
) = Txt(
    text,
    Type.body.copy(
        fontSize = size.sp, fontWeight = FontWeight(weight), letterSpacing = track.em, textAlign = align, fontFeatureSettings = "tnum",
        lineHeight = if (lh > 0) (size * lh).sp else androidx.compose.ui.unit.TextUnit.Unspecified,
    ),
    modifier, color, lines,
)

/** The clock's digits, big and light (no am / pm: the board's clocks are digits only); with [maxW] (dp) the size steps down so the whole time fits that width. */
@Composable
private fun Clock(s: Standby, size: Int, modifier: Modifier = Modifier, weight: Int = 200, color: Color = Grey1, track: Float = -0.05f, lh: Float = 1f, align: TextAlign = TextAlign.Start, maxW: Int = Int.MAX_VALUE) =
    T(s.time, clockFit(s.time, size, maxW), modifier, color, weight, track, lh, align)

/** The sung line, small; nothing without one. */
@Composable
private fun Lyric(s: Standby, modifier: Modifier, size: Int = 17, color: Color = Grey2, lines: Int = 1, align: TextAlign = TextAlign.Start) {
    s.line?.let { T(it, size, modifier, color, align = align, lines = lines) }
}

@Composable
private fun Progress(f: Float, fill: Color, modifier: Modifier = Modifier, track: Color = Track2, h: Int = 2) =
    Box(modifier.fillMaxWidth().height(h.dp).clip(RoundedCornerShape(h.dp)).background(track)) {
        Box(Modifier.fillMaxWidth(f).fillMaxHeight().clip(RoundedCornerShape(h.dp)).background(fill))
    }

@Composable
private fun Times(s: Standby, x: Int, y: Int, w: Int, color: Color = Grey3, size: Int = 15) =
    Row(Modifier.at(x, y).width(w.dp), horizontalArrangement = Arrangement.SpaceBetween) { T(s.el, size, color = color); T(s.len, size, color = color) }

/** A 56 dp cover with the title and artist beside it. */
@Composable
private fun SongRow(s: Standby, x: Int, y: Int, w: Int, title: Int = 22) {
    Cover(s.t.art, 56.dp, 8.dp, Modifier.at(x, y).alpha(0.85f))
    T(s.t.title, title, Modifier.at(x + 72, y + 2).width((w - 72).dp), weight = 600)
    T(s.t.artist, 17, Modifier.at(x + 72, y + 10 + title).width((w - 72).dp), Grey3)
}

// ---- B1 · Tiles: the song tile in the cover colour, a dial, the date, time played ----

@Composable
private fun Tiles(s: Standby, wide: Boolean) {
    val solid = Settings.aodSystemBrightness // off: the lit tile becomes an outline in the cover colour
    val c = fill(s.main)
    val on = if (solid) dark(s.main) else Grey1
    val sub = if (solid) ink(s.main) else Grey3
    val span = if (wide) 48..1065 else 155..957
    val song = if (wide) intArrayOf(48, 48, 470, 405) else intArrayOf(48, 155, 405, 405)
    Column(
        Modifier.tile(s, wide, song[0], song[1], song[2], song[3], span).then(if (solid) Modifier.background(c, TileShape) else Modifier.outlined(c)).padding(if (wide) 32.dp else 30.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Cover(s.t.art, 52.dp, 10.dp)
            T(s.t.artist, 20, Modifier.padding(start = 14.dp), on, 600)
        }
        Column {
            T(s.t.title, if (wide) 64 else 60, color = on, weight = 600, track = -0.03f, lh = 1f, lines = 3)
            if (s.t.album.isNotBlank()) T(s.t.album, 20, Modifier.padding(top = 12.dp), sub)
            Lyric(s, Modifier.padding(top = 10.dp), color = sub, lines = 2)
        }
    }
    // the dial and the date; with the clock off the date takes the dial's place too
    val dateTile = when {
        !s.clock -> if (wide) intArrayOf(534, 48, 531, 195) else intArrayOf(48, 576, 405, 195)
        wide -> intArrayOf(745, 48, 320, 195)
        else -> intArrayOf(259, 576, 194, 195)
    }
    if (s.clock) Box(Modifier.tile(s, wide, if (wide) 534 else 48, if (wide) 48 else 576, 195, 195, span).outlined(), contentAlignment = Alignment.Center) {
        Dial(s, bright(s.sharp))
    }
    Column(Modifier.tile(s, wide, dateTile[0], dateTile[1], dateTile[2], dateTile[3], span).outlined().padding(horizontal = if (wide) 30.dp else 24.dp, vertical = if (wide) 26.dp else 24.dp)) {
        val size = if (wide) 56 else 52
        T(s.dow, size, weight = 500, track = -0.02f, lh = 1.05f)
        T(s.dnum, size, color = Grey3, weight = 500, track = -0.02f, lh = 1.05f)
    }
    val played = if (wide) intArrayOf(534, 259, 531, 194) else intArrayOf(48, 787, 405, 170)
    Column(
        Modifier.tile(s, wide, played[0], played[1], played[2], played[3], span).outlined().padding(horizontal = if (wide) 32.dp else 28.dp, vertical = if (wide) 24.dp else 22.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row {
            T(s.el, if (wide) 104 else 84, Modifier.alignByBaseline(), Grey2, 300, -0.04f, 1f)
            T("of ${s.len}", 18, Modifier.alignByBaseline().padding(start = if (wide) 14.dp else 12.dp), Grey3)
        }
        Progress(s.progress, c, track = Outline, h = 3)
    }
}

/** An analog clock: 60 ticks, hour and minute hands in [hand], on the board's 160-unit dial. */
@Composable
private fun Dial(s: Standby, hand: Color) {
    val tick = Grey3
    Canvas(Modifier.size(160.dp)) {
        val u = size.width / 160f
        drawCircle(Color(0xFF0B0B0B), 76 * u)
        drawCircle(Outline, 76 * u, style = Stroke(2 * u))
        repeat(60) { i ->
            rotate(i * 6f) { drawLine(tick, Offset(80 * u, 8 * u), Offset(80 * u, (if (i % 5 == 0) 20 else 14) * u), (if (i % 5 == 0) 2.4f else 1.2f) * u) }
        }
        rotate(((s.h % 12) + s.m / 60f) * 30f) { drawLine(hand, center, Offset(80 * u, 44 * u), 6 * u, StrokeCap.Round) }
        rotate(s.m * 6f) { drawLine(hand, center, Offset(80 * u, 22 * u), 4 * u, StrokeCap.Round) }
        drawCircle(Color(0xFFEDEDED), 5 * u)
    }
}

// ---- B2 · Tiles, two up: the song tile (cover, title, progress) in the cover colour, an outlined clock tile ----

@Composable
private fun TilesTwo(s: Standby, wide: Boolean) {
    val solid = Settings.aodSystemBrightness
    val c = fill(s.sharp)
    val on = if (solid) dark(s.sharp) else Grey1
    val sub = if (solid) ink(s.sharp) else Grey3
    val span = if (wide) 48..1065 else 170..942
    // wide: the clock tile is 501 dp so the time fits it at 145 dp+ (it was 441 and clipped the digits)
    val song = if (wide) intArrayOf(48, 48, 500, 405) else intArrayOf(48, 170, 405, 520)
    Column(
        Modifier.tile(s, wide, song[0], song[1], song[2], song[3], span).then(if (solid) Modifier.background(c, TileShape) else Modifier.outlined(c)).padding(if (wide) 32.dp else 30.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Cover(s.t.art, 72.dp, 12.dp)
        Column {
            T(s.t.title, 52, color = on, weight = 600, track = -0.03f, lh = 1f, lines = 3)
            T(s.t.artist, 20, Modifier.padding(top = 10.dp), sub)
            Lyric(s, Modifier.padding(top = 8.dp), color = sub, lines = 2)
            Progress(s.progress, if (solid) on else c, Modifier.padding(top = if (wide) 24.dp else 26.dp), if (solid) Color.Black.copy(alpha = 0.16f) else Outline, 4)
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) { T(s.el, 16, color = sub); T(s.len, 16, color = sub) }
        }
    }
    if (s.clock) Column(
        Modifier.tile(s, wide, if (wide) 564 else 48, if (wide) 48 else 706, if (wide) 501 else 405, if (wide) 405 else 236, span).outlined().padding(if (wide) 32.dp else 30.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        if (wide) { T(s.date, 18, color = Grey3); Clock(s, 150, weight = 300, maxW = 501 - 64) }
        else { Clock(s, 112, weight = 300, maxW = 405 - 60); T(s.date, 18, color = Grey3) }
    }
}

// ---- B3 · Tiles, cover: the cover as the big tile, an outlined song tile with its progress, a clock tile ----

@Composable
private fun TilesCover(s: Standby, wide: Boolean) {
    val span = if (wide) 48..1065 else 163..950
    Cover(s.t.art, 405.dp, 32.dp, Modifier.tile(s, wide, 48, if (wide) 48 else 163, 405, 405, span).alpha(0.8f))
    val line = bright(s.sharp)
    if (wide) {
        // the date above the clock: beside it, the 160 dp time left the date no room
        if (s.clock) Column(Modifier.tile(s, true, 469, 48, 596, 253, span).outlined().padding(horizontal = 32.dp, vertical = 28.dp), Arrangement.SpaceBetween) {
            T(s.date, 18, color = Grey3); Clock(s, 160, weight = 300, lh = 0.85f, maxW = 596 - 64)
        }
        Column(Modifier.tile(s, true, 469, 317, 596, 136, span).outlined().padding(horizontal = 32.dp, vertical = 22.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Row {
                T(s.t.title, 30, Modifier.alignByBaseline().weight(1f, fill = false), weight = 600, track = -0.01f)
                T(s.t.artist, 18, Modifier.alignByBaseline().padding(start = 14.dp), Grey3)
            }
            Lyric(s, Modifier, 15)
            Progress(s.progress, line, track = Outline, h = 3)
        }
    } else {
        Column(Modifier.tile(s, false, 48, 584, 405, 150, span).outlined().padding(horizontal = 28.dp, vertical = 24.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Column {
                T(s.t.title, 30, weight = 600, track = -0.01f)
                T(s.t.artist, 18, Modifier.padding(top = 4.dp), Grey3)
                Lyric(s, Modifier.padding(top = 6.dp), 15)
            }
            Progress(s.progress, line, track = Outline, h = 3)
        }
        if (s.clock) Row(Modifier.tile(s, false, 48, 750, 405, 200, span).outlined().padding(horizontal = 28.dp, vertical = 26.dp), Arrangement.SpaceBetween, Alignment.Bottom) {
            Clock(s, 104, weight = 300, lh = 0.9f, maxW = 405 - 56 - 50); T(s.dow, 18, color = Grey3)
        }
    }
}

// ---- C1 · Disc (the cover, punched, in a progress ring) and C3 · Record (a black grooved record, the cover as its label) ----

@Composable
private fun DiscLook(s: Standby, wide: Boolean, record: Boolean) {
    val hue = if (record) s.sharp else s.main
    val c = if (record) bright(hue) else fill(hue)
    when {
        record && wide -> Disc(s, 118, 70, 360, 177, cover = 136, hole = 12, grooves = 330, c, deep(hue))
        record -> Disc(s, 80, 330, 340, 167, cover = 128, hole = 12, grooves = 312, c, deep(hue))
        wide -> Disc(s, 128, 80, 340, 167, cover = 308, hole = 24, grooves = 0, c, deep(hue))
        else -> Disc(s, 96, 340, 308, 151, cover = 280, hole = 22, grooves = 0, c, deep(hue))
    }
    val w = Modifier.width(480.dp)
    if (wide) {
        if (s.clock) { Clock(s, 120, Modifier.at(572, 92), track = -0.04f); T(s.date, 18, Modifier.at(578, 226), Grey3) }
        Lyric(s, Modifier.at(578, 256).then(w))
        T(s.t.title, 28, Modifier.at(578, 300).then(w), weight = 600)
        T(s.t.artist, 20, Modifier.at(578, 342).then(w), Grey3)
        T("${s.el} of ${s.len}", 15, Modifier.at(578, 380), c)
    } else {
        val y = if (record) 10 else 0
        val mid = Modifier.fillMaxWidth().padding(horizontal = 40.dp)
        if (s.clock) {
            Clock(s, 72, Modifier.at(0, 190).then(mid), track = -0.04f, align = TextAlign.Center)
            T(s.date, 17, Modifier.at(0, 276).then(mid), Grey3, align = TextAlign.Center)
        }
        Lyric(s, Modifier.at(0, 302).then(mid), align = TextAlign.Center)
        T(s.t.title, 26, Modifier.at(0, 690 + y).then(mid), weight = 600, align = TextAlign.Center)
        T(s.t.artist, 18, Modifier.at(0, 728 + y).then(mid), Grey3, align = TextAlign.Center)
        T("${s.el} of ${s.len}", 15, Modifier.at(0, 766 + y).then(mid), c, align = TextAlign.Center)
    }
}

/** A progress ring of [d] dp (radius [r]) at x, y around the cover (or around black grooves with the cover as label). */
@Composable
private fun Disc(s: Standby, x: Int, y: Int, d: Int, r: Int, cover: Int, hole: Int, grooves: Int, ring: Color, track: Color) {
    val spin = recordSpin()
    Box(Modifier.at(x, y).size(d.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val rr = r.dp.toPx()
            drawCircle(track, rr, style = Stroke(3.dp.toPx()))
            if (s.progress > 0f) drawArc(ring, -90f, 360f * s.progress, false, center - Offset(rr, rr), Size(2 * rr, 2 * rr), style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
        }
        if (grooves > 0) Canvas(Modifier.size(grooves.dp)) {
            drawCircle(Color(0xFF0B0B0B))
            var gr = 3.5.dp.toPx()
            while (gr < size.width / 2) { drawCircle(Color(0xFF181818), gr, style = Stroke(1.dp.toPx())); gr += 4.dp.toPx() }
        }
        Cover(s.t.art, cover.dp, cover.dp, Modifier.alpha(if (grooves > 0) 0.85f else 0.8f).graphicsLayer { rotationZ = spin.value })
        Box(Modifier.size(hole.dp).background(Color.Black, CircleShape))
    }
}

// ---- C2 · Disc, rising: the cover half out of the bottom edge (wide: out of the left edge) under a half-ring of
// progress that fills over the top (wide: down its right side), a big light clock ----

@Composable
private fun DiscRising(s: Standby, wide: Boolean) {
    val spin = recordSpin()
    val c = fill(s.main)
    // wide: the disc takes the left edge (its ring reaches x 216), so the clock and song sit right of it
    val x = if (wide) 340 else 54
    val y = if (wide) 230 else 350 // the date line; the song sits below it
    val w = Modifier.width(if (wide) 700.dp else 400.dp)
    if (s.clock) {
        Clock(s, if (wide) 150 else 132, Modifier.at(x - 6, if (wide) 64 else 200))
        T(s.date, 18, Modifier.at(x, y), Grey3)
    }
    Lyric(s, Modifier.at(x, y + 32).then(w), lines = 2)
    T(s.t.title, 30, Modifier.at(x, y + 90).then(w), weight = 600, track = -0.01f)
    T(s.t.artist, 19, Modifier.at(x, y + 130).then(w), Grey3)
    T("${s.el} of ${s.len}", 15, Modifier.at(x, y + 164), c)
    val (cx, cy, r, disc) = if (wide) listOf(0f, 250.5f, 216f, 400f) else listOf(250.5f, 1060f, 236f, 440f)
    Cover(s.t.art, disc.dp, disc.dp, Modifier.at((cx - disc / 2).toInt(), (cy - disc / 2).toInt()).alpha(0.8f).graphicsLayer { rotationZ = spin.value }) // its own disc-sized layer: it turns about the disc's centre, half off-screen or not
    Box(Modifier.offset((cx - 11).dp, (cy - 11).dp).size(22.dp).background(Color.Black, CircleShape))
    // the half-ring on the side facing the screen: tall = left → over the top → right; wide = top → down the right → bottom
    val from = if (wide) -90f else 180f
    Canvas(Modifier.fillMaxSize()) {
        val tl = Offset((cx - r).dp.toPx(), (cy - r).dp.toPx())
        val sz = Size((2 * r).dp.toPx(), (2 * r).dp.toPx())
        drawArc(deep(s.main), from, 180f, false, tl, sz, style = Stroke(3.dp.toPx()))
        if (s.progress > 0f) drawArc(c, from, 180f * s.progress, false, tl, sz, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
    }
}

// ---- F · Poster: a huge thin clock in the cover colour, the song and its progress small below ----

@Composable
private fun Poster(s: Standby, wide: Boolean) {
    val c = bright(s.sharp)
    if (wide) {
        if (s.clock) {
            T(s.time, 300, Modifier.at(56, 40), c, 200, -0.06f, 0.86f)
            T(s.date, 18, Modifier.at(70, 340), Grey3)
        }
        SongRow(s, 700, 324, 349, title = 24)
        Progress(s.progress, c, Modifier.at(70, 412).width(979.dp))
        Times(s, 70, 426, 979)
        Lyric(s, Modifier.at(70, 456).width(979.dp))
    } else {
        if (s.clock) {
            T(s.hh, 300, Modifier.at(40, 150), c, 200, -0.06f, 0.86f)
            T(s.mm, 300, Modifier.at(40, 420), c, 200, -0.06f, 0.86f)
            T(s.date, 18, Modifier.at(54, 714), Grey3)
        }
        SongRow(s, 54, 780, 393, title = 24)
        Progress(s.progress, c, Modifier.at(54, 870).width(393.dp))
        Times(s, 54, 884, 393)
        Lyric(s, Modifier.at(54, 916).width(393.dp), lines = 2)
    }
}

// ---- G · Stack: one small left-aligned column, time, date, the song and its progress ----

@Composable
private fun Stack(s: Standby, wide: Boolean) {
    val x = if (wide) 102 else 54
    val top = if (wide) 96 else 380 // the clock's top; the rest follows the board's spacing below it
    val w = if (wide) 440 else 393
    if (s.clock) {
        Clock(s, if (wide) 128 else 112, Modifier.at(x - 6, top), weight = 300)
        T(s.date, 18, Modifier.at(x, if (wide) 236 else 504), Grey3)
    }
    val row = if (wide) 296 else 572
    SongRow(s, x, row, w)
    Progress(s.progress, bright(s.sharp), Modifier.at(x, row + 84).width(w.dp))
    Times(s, x, row + 98, w)
    Lyric(s, Modifier.at(x, row + 130).width(w.dp), lines = 2)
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
    // Settings › Lyrics › Romanize, as every other surface shows the line
    val roman = Settings.lyricsRoman; val keep = Settings.romanKeep
    return remember(text, roman, keep) { text?.let(::lyricText) }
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

/** "7:59 pm" → ("7:59", "pm"); "19:59" → ("19:59", ""). The space before am / pm may be a narrow no-break one. */
internal fun clockParts(time: String): Pair<String, String> {
    val t = time.trim()
    val i = t.indexOfLast { it.isWhitespace() || it == '\u202F' || it == '\u00A0' }
    if (i <= 0) return t to ""
    val tail = t.substring(i + 1)
    return if (tail.isNotEmpty() && tail.none { it.isDigit() }) t.substring(0, i).trim() to tail else t to ""
}

/**
 * The clock's size (dp) so [time] fits [maxW] dp: at most [size], each glyph taken as 0.6 em (Inter's tabular digits are
 * about 0.57 em after the clock's tracking, the colon less), so the fit keeps a little margin.
 */
internal fun clockFit(time: String, size: Int, maxW: Int): Int =
    if (maxW == Int.MAX_VALUE || time.isEmpty()) size else minOf(size, (maxW / (time.length * 0.6f)).toInt())

/**
 * A record's turn in degrees, read in the draw phase: one turn per 16 s while music plays (the Vinyl cover's speed),
 * easing up from a stop on play and down to one on pause, keeping its angle (never back to 0). The ramps are quadratic
 * over 900 ms covering 10°, so they meet the steady 22.5°/s without a jolt.
 */
@Composable
private fun recordSpin(): androidx.compose.runtime.State<Float> {
    val a = remember { androidx.compose.animation.core.Animatable(0f) }
    val on = com.wetune.Playback.playing
    LaunchedEffect(on) {
        if (on) {
            a.animateTo(a.value + 10f, tween(900, easing = { it * it }))
            while (true) a.animateTo(a.value + 360f, tween(16_000, easing = androidx.compose.animation.core.LinearEasing))
        } else a.animateTo(a.value + 10f, tween(900, easing = { 1f - (1f - it) * (1f - it) }))
    }
    return a.asState()
}
