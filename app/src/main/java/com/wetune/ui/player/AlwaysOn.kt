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
import com.wetune.ui.TextSize
import com.wetune.ui.Type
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


/** "7:59 pm" → ("7:59", "pm"); "19:59" → ("19:59", ""). The space before am / pm may be a narrow no-break one. */
internal fun clockParts(time: String): Pair<String, String> {
    val t = time.trim()
    val i = t.indexOfLast { it.isWhitespace() || it == '\u202F' || it == '\u00A0' }
    if (i <= 0) return t to ""
    val tail = t.substring(i + 1)
    return if (tail.isNotEmpty() && tail.none { it.isDigit() }) t.substring(0, i).trim() to tail else t to ""
}

