package com.wetune.ui.player

import android.content.pm.ActivityInfo
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.requiredSize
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
import com.wetune.ui.Radius
import com.wetune.ui.Space
import com.wetune.ui.TextSize
import com.wetune.ui.Type
import com.wetune.ui.press
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Standby mode: a small, still song card on pure black for leaving the phone playing (the progress glides, the lyric
 * line crossfades, the disc turns; it shifts a few dp each minute against burn-in). Low power: 10 % brightness, nothing
 * moves, no lyrics, the progress steps every 5 s. Portrait and landscape: while it shows, the phone may turn
 * (following its rotation lock), or it's held sideways (Always open in landscape).
 * Settings › Standby: keep the screen on while Now Playing is open, standby after a while without a
 * touch, its look, clock, lyrics, landscape and low power. Or straight away from the Standby segment on the artwork.
 * No buttons: double tap left / middle / right for previous / play-pause / next, triple tap to leave. No swipes.
 */
object AlwaysOn {
    var on by mutableStateOf(false); private set
    /** Last touch anywhere in the app (ms, uptime): the idle timer counts from it. */
    @Volatile var lastTouch = SystemClock.uptimeMillis()

    fun enter() { on = true }
    fun exit() { on = false; lastTouch = SystemClock.uptimeMillis() }

    /** The looks (stable keys: they're saved). Record is the default. */
    val Styles = listOf("record" to "Record", "disc_rising" to "Disc, rising", "tiles" to "Tiles", "poster" to "Poster")
    /** The screen while Now Playing is open (Settings › Standby): sleeps, stays on, or stays on and goes to standby after a while. */
    val Screens = listOf("sleeps" to "Screen sleeps", "on" to "Stays on", "30" to "Standby after 30 s")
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
    // the phone's brightness (Low power: 10 %), no system bars, free to turn sideways (or held sideways) while it shows;
    // the window's brightness and orientation as they were after
    DisposableEffect(on) {
        val a = view.context as? android.app.Activity
        val w = a?.window
        val brightness = w?.attributes?.screenBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        val orientation = a?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        if (on && w != null) {
            if (Settings.aodLowPower) w.attributes = w.attributes.apply { screenBrightness = 0.1f }
            WindowCompat.getInsetsController(w, view).hide(WindowInsetsCompat.Type.systemBars())
            a.requestedOrientation = if (Settings.aodLandscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                else ActivityInfo.SCREEN_ORIENTATION_USER // follows the phone's rotation lock
        }
        onDispose {
            if (on && w != null) {
                w.attributes = w.attributes.apply { screenBrightness = brightness }
                WindowCompat.getInsetsController(w, view).show(WindowInsetsCompat.Type.systemBars())
                a.requestedOrientation = orientation
            }
        }
    }
    BackHandler(on) { AlwaysOn.exit() }
    // Low power: no fade either
    val fade = !Settings.aodLowPower
    AnimatedVisibility(on, enter = if (fade) fadeIn(tween(600)) else EnterTransition.None, exit = if (fade) fadeOut(tween(250)) else ExitTransition.None) {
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

// bright with the phone's own brightness; dimmer greys in Low power (the screen at 10 %)
private val Grey1 get() = if (!Settings.aodLowPower) Color(0xFFEDEDED) else Color(0xFFD8D8D8)
private val Grey2 get() = if (!Settings.aodLowPower) Color(0xFFD1D1D6) else Color(0xFF9A9A9A)
private val Grey3 get() = if (!Settings.aodLowPower) Color(0xFF8E8E93) else Color(0xFF6E6E6E)
private val Outline = Color(0xFF2C2C2E)
private val Track2 = Color(0xFF3A3A3C)


@Composable
internal fun AlwaysOnScreen(t: Track, style: String = AlwaysOn.style) {
    val ctx = LocalContext.current
    // the minute: the clock and the burn-in shift move on only then (the disc spins on its own)
    val minute by produceState(System.currentTimeMillis() / 60_000) {
        while (true) { delay(60_000 - System.currentTimeMillis() % 60_000 + 50); value = System.currentTimeMillis() / 60_000 }
    }
    val now = remember(minute) { java.util.Date(minute * 60_000) }
    val cal = remember(minute) { java.util.Calendar.getInstance().apply { time = now } }
    val time = remember(minute) { clockParts(android.text.format.DateFormat.getTimeFormat(ctx).format(now)).first }
    // the position glides every frame (read only while drawing the progress); Low power: re-read every 5 s
    val low = Settings.aodLowPower
    val pos = if (low) steppedPosition() else com.wetune.rememberPosition()
    val sec by remember(pos) { derivedStateOf { pos.value / 1000 } } // the time played recomposes once a second, not per frame
    val dur = remember(t.id, Playback.clock) { Playback.duration() }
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
        lyrics = Settings.aodLyrics && !low,
        line = if (Settings.aodLyrics && !low) lyricLine(t) else null,
        progress = { if (dur > 0) (pos.value.toFloat() / dur).coerceIn(0f, 1f) else 0f },
        el = mmss(sec * 1000), len = mmss(dur),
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
                    "disc_rising" -> DiscRising(s, wide)
                    "poster" -> Poster(s, wide)
                    else -> RecordLook(s, wide)
                }
            }
        }
    }
}

/** What every look shows. [main] and [sharp] are the cover's hues (null for a colourless cover: greys). */
private class Standby(
    val t: Track, val time: String, val hh: String, val mm: String, val date: String, val dow: String, val dnum: String,
    val h: Int, val m: Int, val clock: Boolean, val lyrics: Boolean, val line: String?, val progress: () -> Float, val el: String, val len: String,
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

// one spacing scale for every look (the frame's dp): the screen's margin; between blocks (clock · lyric · disc · song);
// between tiles, or things side by side; between the lines of one block; inside a tile
// (the app's Space scale, as the frame's Int dp)
private val EDGE = Space.xxxl.value.toInt()
private val BLOCK = Space.xxl.value.toInt()
private val GAP = Space.l.value.toInt()
private val LINE = Space.s.value.toInt()
private val PAD = Space.xl.value.toInt()
// the app's text sizes (TextSize) as the frame's Int sizes. The clock, the big title, the day and the time played stay
// display sizes: they are the look, laid out on the frame and scaled with it to the screen
private val BODY = TextSize.body.value.toInt()
private val HEADLINE = TextSize.headline.value.toInt()
private val TITLE = TextSize.title.value.toInt()
private val DISPLAY = TextSize.display.value.toInt()
private const val LYRIC_LH = 1.3f // the lyric's line height (em): its kept room is this tall per line

/** A tile at the board's spot; every other hour mirrored across [span] (sideways when wide, up / down when tall). */
private fun Modifier.tile(s: Standby, wide: Boolean, x: Int, y: Int, w: Int, h: Int, span: IntRange) = offset(
    (if (s.swap && wide) span.first + span.last - x - w else x).dp,
    (if (s.swap && !wide) span.first + span.last - y - h else y).dp,
).size(w.dp, h.dp)

private val TileShape = Radius.Container
private fun Modifier.outlined(color: Color = Outline) = border(2.dp, color, TileShape)

/**
 * Text at the board's size (dp) and weight. [lh] only tightens the gaps between lines: the first line keeps the font's
 * full ascent and the last its descent (Trim.Both), so a clipped or ellipsized line never cuts a glyph. [digits] (the
 * clock: no descenders, nothing above the caps) makes even one line [lh] tall, as the board's line-height.
 */
@Composable
private fun T(
    text: String, size: Int, modifier: Modifier = Modifier, color: Color = Grey1, weight: Int = 400, track: Float = 0f,
    lh: Float = 0f, align: TextAlign = TextAlign.Start, lines: Int = 1, digits: Boolean = false,
) = Txt(
    text,
    Type.body.copy(
        fontSize = size.sp, fontWeight = FontWeight(weight), letterSpacing = track.em, textAlign = align, fontFeatureSettings = "tnum",
        lineHeight = if (lh > 0) (size * lh).sp else androidx.compose.ui.unit.TextUnit.Unspecified,
        lineHeightStyle = if (digits) androidx.compose.ui.text.style.LineHeightStyle(androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center, androidx.compose.ui.text.style.LineHeightStyle.Trim.None)
            else Type.body.lineHeightStyle,
    ),
    modifier, color, lines,
)

/** The clock's digits, big and light (no am / pm: the board's clocks are digits only); with [maxW] (dp) the size steps down so the whole time fits that width. */
@Composable
private fun Clock(s: Standby, size: Int, modifier: Modifier = Modifier, weight: Int = 200, color: Color = Grey1, track: Float = -0.05f, lh: Float = 1f, align: TextAlign = TextAlign.Start, maxW: Int = Int.MAX_VALUE) {
    val px = clockFit(s.time, size, maxW)
    T(s.time, px, if (align == TextAlign.Start) modifier.optical(px) else modifier, color, weight, track, lh, align, digits = true)
}

/** Big digits start with their side bearing: nudged left so their ink lines up with the text under them. */
private fun Modifier.optical(size: Int) = offset(x = (-0.045f * size).dp)

/** The clock and the date under it; nothing with the clock off. */
@Composable
private fun ClockDate(s: Standby, size: Int, align: TextAlign = TextAlign.Start, weight: Int = 200, track: Float = -0.05f, maxW: Int = Int.MAX_VALUE) {
    if (s.clock) Column(Modifier.fillMaxWidth()) {
        Clock(s, size, Modifier.fillMaxWidth(), weight, track = track, align = align, maxW = maxW)
        T(s.date, HEADLINE, Modifier.fillMaxWidth().padding(top = LINE.dp), Grey3, align = align)
    }
}

/** The title, the artist and the time played, stacked. */
@Composable
private fun SongLines(s: Standby, c: Color, title: Int, artist: Int, align: TextAlign = TextAlign.Start) = Column(Modifier.fillMaxWidth()) {
    T(s.t.title, title, Modifier.fillMaxWidth(), weight = 600, align = align)
    T(s.t.artist, artist, Modifier.fillMaxWidth().padding(top = LINE.dp), Grey3, align = align)
    T("${s.el} of ${s.len}", BODY, Modifier.fillMaxWidth().padding(top = LINE.dp), c, align = align)
}

/**
 * The sung line, small, crossfading into the next. Its room is kept while there's no line, so nothing around it moves
 * when one comes; with lyrics off (or Low power) it takes no room at all.
 */
@Composable
private fun Lyric(s: Standby, modifier: Modifier = Modifier, size: Int = HEADLINE, color: Color = Grey2, lines: Int = 1, align: TextAlign = TextAlign.Start) {
    if (!s.lyrics) return
    Crossfade(s.line, modifier.fillMaxWidth().height((size * LYRIC_LH * lines).dp), tween(450), label = "standby lyric") { line ->
        line?.let { T(it, size, Modifier.fillMaxWidth(), color, lh = LYRIC_LH, align = align, lines = lines) }
    }
}

/** A bar filled to [f], read while drawing (it moves every frame without recomposing). */
@Composable
private fun Progress(f: () -> Float, fill: Color, modifier: Modifier = Modifier, track: Color = Track2, h: Int = 2) =
    Box(modifier.fillMaxWidth().height(h.dp).clip(CircleShape).background(track).drawBehind {
        drawRoundRect(fill, size = size.copy(width = size.width * f()), cornerRadius = CornerRadius(size.height / 2))
    })

@Composable
private fun Times(s: Standby, color: Color = Grey3, size: Int = BODY) =
    Row(Modifier.fillMaxWidth().padding(top = LINE.dp), horizontalArrangement = Arrangement.SpaceBetween) { T(s.el, size, color = color); T(s.len, size, color = color) }

/** A 56 dp cover with the title and artist beside it. */
@Composable
private fun SongRow(s: Standby, modifier: Modifier = Modifier, title: Int = TITLE) = Row(modifier, verticalAlignment = Alignment.CenterVertically) {
    Cover(s.t.art, 56.dp, Radius.small, Modifier.alpha(0.85f))
    Column(Modifier.padding(start = GAP.dp)) {
        T(s.t.title, title, Modifier.fillMaxWidth(), weight = 600)
        T(s.t.artist, HEADLINE, Modifier.fillMaxWidth(), Grey3)
    }
}

// ---- B1 · Tiles: the song tile in the cover colour, a dial, the date, time played ----

@Composable
private fun Tiles(s: Standby, wide: Boolean) {
    val solid = !Settings.aodLowPower // Low power: the lit tile becomes an outline in the cover colour
    val c = fill(s.main)
    val on = if (solid) dark(s.main) else Grey1
    val sub = if (solid) ink(s.main) else Grey3
    val span = if (wide) 48..1065 else 155..957
    val song = if (wide) intArrayOf(48, 48, 470, 405) else intArrayOf(48, 155, 405, 405)
    Column(
        Modifier.tile(s, wide, song[0], song[1], song[2], song[3], span).then(if (solid) Modifier.background(c, TileShape) else Modifier.outlined(c)).padding(PAD.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Cover(s.t.art, 52.dp, Radius.small)
            T(s.t.artist, TITLE, Modifier.padding(start = GAP.dp), on, 600)
        }
        Column {
            T(s.t.title, if (wide) 64 else 60, color = on, weight = 600, track = -0.03f, lh = 1f, lines = 3)
            if (s.t.album.isNotBlank()) T(s.t.album, TITLE, Modifier.padding(top = LINE.dp), sub)
            Lyric(s, Modifier.padding(top = LINE.dp), color = sub, lines = 2)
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
    Column(Modifier.tile(s, wide, dateTile[0], dateTile[1], dateTile[2], dateTile[3], span).outlined().padding(PAD.dp)) {
        val size = if (wide) 56 else 52
        T(s.dow, size, weight = 500, track = -0.02f, lh = 1.05f)
        T(s.dnum, size, color = Grey3, weight = 500, track = -0.02f, lh = 1.05f)
    }
    val played = if (wide) intArrayOf(534, 259, 531, 194) else intArrayOf(48, 787, 405, 170)
    Column(
        Modifier.tile(s, wide, played[0], played[1], played[2], played[3], span).outlined().padding(PAD.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row {
            T(s.el, if (wide) 104 else 84, Modifier.alignByBaseline(), Grey2, 300, -0.04f, 1f)
            T("of ${s.len}", HEADLINE, Modifier.alignByBaseline().padding(start = GAP.dp), Grey3)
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

// ---- C3 · Record: a black grooved record, the cover as its label, in a progress ring ----

@Composable
private fun RecordLook(s: Standby, wide: Boolean) {
    val hue = s.sharp
    val c = bright(hue)
    val disc = @Composable {
        if (wide) Disc(s, 360, 177, cover = 136, hole = 12, grooves = 330, c, deep(hue))
        else Disc(s, 340, 167, cover = 128, hole = 12, grooves = 312, c, deep(hue))
    }
    if (wide) {
        // the clock and song on the left, the disc on the right; both centred top to bottom, EDGE from the screen's edges
        Row(Modifier.fillMaxSize().padding(EDGE.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = BLOCK.dp), verticalArrangement = Arrangement.spacedBy(BLOCK.dp)) {
                ClockDate(s, 120, track = -0.04f, maxW = 560)
                Lyric(s)
                SongLines(s, c, DISPLAY, TITLE)
            }
            disc()
        }
    } else {
        // the disc at the screen's centre; the clock and lyric stand on it from above, the song hangs below, BLOCK away
        Column(Modifier.fillMaxSize().padding(horizontal = EDGE.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.weight(1f).fillMaxWidth().padding(bottom = BLOCK.dp), verticalArrangement = Arrangement.spacedBy(BLOCK.dp, Alignment.Bottom)) {
                ClockDate(s, 72, TextAlign.Center, track = -0.04f, maxW = 501 - 2 * EDGE)
                Lyric(s, align = TextAlign.Center)
            }
            disc()
            Box(Modifier.weight(1f).fillMaxWidth().padding(top = BLOCK.dp)) { SongLines(s, c, TITLE, HEADLINE, TextAlign.Center) }
        }
    }
}

/** A progress ring of [d] dp (radius [r]) around the cover (or around black grooves with the cover as label). */
@Composable
private fun Disc(s: Standby, d: Int, r: Int, cover: Int, hole: Int, grooves: Int, ring: Color, track: Color) {
    val spin = recordSpin()
    Box(Modifier.size(d.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val rr = r.dp.toPx()
            drawCircle(track, rr, style = Stroke(3.dp.toPx()))
            val p = s.progress(); if (p > 0f) drawArc(ring, -90f, 360f * p, false, center - Offset(rr, rr), Size(2 * rr, 2 * rr), style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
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

// ---- C2 · Disc, rising: the cover half out of the bottom edge (wide: out of the right edge, the text on the left as in
// every look) under a half-ring of progress that fills over the top (wide: down its left side), a big light clock ----

@Composable
private fun DiscRising(s: Standby, wide: Boolean) {
    val spin = recordSpin()
    val c = fill(s.main)
    val (cx, cy, r, disc) = if (wide) listOf(1113f, 250.5f, 216f, 400f) else listOf(250.5f, 1060f, 236f, 440f)
    // the clock and song centred in the room the ring leaves (wide: left of it, tall: above it), BLOCK clear of the ring
    val room = if (wide) Modifier.fillMaxHeight().width((cx - r - BLOCK).dp).padding(start = EDGE.dp, top = EDGE.dp, bottom = EDGE.dp)
        else Modifier.fillMaxWidth().height((cy - r - BLOCK).dp).padding(start = EDGE.dp, end = EDGE.dp, top = EDGE.dp)
    Column(room, verticalArrangement = Arrangement.spacedBy(BLOCK.dp, Alignment.CenterVertically)) {
        ClockDate(s, if (wide) 150 else 132, maxW = if (wide) 800 else 501 - 2 * EDGE)
        Lyric(s, lines = 2)
        SongLines(s, c, DISPLAY, TITLE)
    }
    Cover(s.t.art, disc.dp, disc.dp, Modifier.at((cx - disc / 2).toInt(), (cy - disc / 2).toInt()).alpha(0.8f).graphicsLayer { rotationZ = spin.value }) // its own disc-sized layer: it turns about the disc's centre, half off-screen or not
    Box(Modifier.offset((cx - 11).dp, (cy - 11).dp).size(22.dp).background(Color.Black, CircleShape))
    // the half-ring on the side facing the screen: tall = left → over the top → right; wide = top → down the left → bottom
    val from = if (wide) -90f else 180f
    val sweep = if (wide) -180f else 180f
    Canvas(Modifier.fillMaxSize()) {
        val tl = Offset((cx - r).dp.toPx(), (cy - r).dp.toPx())
        val sz = Size((2 * r).dp.toPx(), (2 * r).dp.toPx())
        drawArc(deep(s.main), from, sweep, false, tl, sz, style = Stroke(3.dp.toPx()))
        val p = s.progress(); if (p > 0f) drawArc(c, from, sweep * p, false, tl, sz, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
    }
}

// ---- F · Poster: a huge thin clock in the cover colour, the song and its progress small below ----

@Composable
private fun Poster(s: Standby, wide: Boolean) {
    val c = bright(s.sharp)
    Column(Modifier.fillMaxSize().padding(EDGE.dp), verticalArrangement = Arrangement.Center) {
        if (wide) {
            // 280, not 300: the clock, song, progress and lyric fit the 405 dp between the margins
            if (s.clock) Clock(s, 280, color = c, track = -0.06f, lh = 0.86f, maxW = 1113 - 2 * EDGE)
            Row(Modifier.fillMaxWidth().padding(top = LINE.dp), verticalAlignment = Alignment.Bottom) {
                if (s.clock) T(s.date, HEADLINE, Modifier.weight(1f), Grey3) else Spacer(Modifier.weight(1f))
                SongRow(s, Modifier.width(349.dp), title = TITLE)
            }
        } else {
            if (s.clock) {
                T(s.hh, 300, Modifier.optical(300), c, 200, -0.06f, 0.86f, digits = true)
                T(s.mm, 300, Modifier.optical(300), c, 200, -0.06f, 0.86f, digits = true)
                T(s.date, HEADLINE, Modifier.padding(top = LINE.dp, bottom = BLOCK.dp), Grey3)
            }
            SongRow(s, Modifier.fillMaxWidth(), title = TITLE)
        }
        Progress(s.progress, c, Modifier.padding(top = GAP.dp))
        Times(s)
        Lyric(s, Modifier.padding(top = GAP.dp), lines = if (wide) 1 else 2)
    }
}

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

/** Low power's position: re-read every 5 s while playing (and at once on play / pause / seek), nothing in between. */
@Composable
private fun steppedPosition(): androidx.compose.runtime.State<Long> {
    val k = Playback.clock
    return produceState(k.at(System.nanoTime() / 1_000_000), k) {
        while (true) {
            value = k.at(System.nanoTime() / 1_000_000)
            if (!k.playing) break
            delay(5_000)
            Playback.resync() // a drifted clock re-anchors, which restarts this with the fresh one
        }
    }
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
 * The clock's size (dp) so [time] fits [maxW] dp: at most [size], each glyph taken as 0.6 em (Geist's tabular digits are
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
    val low = Settings.aodLowPower // Low power: still, at whatever angle it had
    LaunchedEffect(on, low) {
        if (low) return@LaunchedEffect
        if (on) {
            a.animateTo(a.value + 10f, tween(900, easing = { it * it }))
            while (true) a.animateTo(a.value + 360f, tween(16_000, easing = androidx.compose.animation.core.LinearEasing))
        } else a.animateTo(a.value + 10f, tween(900, easing = { 1f - (1f - it) * (1f - it) }))
    }
    return a.asState()
}
