package com.wetune.ui2.standby

import android.content.pm.ActivityInfo
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.wetune.Playback
import com.wetune.Settings
import com.wetune.ui.player.AlwaysOn
import com.wetune.ui2.Motion2
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Standby (phase 8). The on / off state stays [AlwaysOn]'s, so the old UI, the shell's Back and the room's Back read
 * the same flag; this is the entry the new UI calls (the room's long-press on the cover, its accessibility action).
 */
object Standby2 {
    val on: Boolean get() = AlwaysOn.on
    fun enter() = AlwaysOn.enter()
    fun exit() = AlwaysOn.exit()

    /** A song menu has the Standby row only for the song playing: Standby shows nothing else. */
    fun inMenu(id: String, playing: String?) = id == playing

    /** From that menu: the sheet goes first (so Back is Standby's), then Now Playing opens if it isn't (Standby leaves without it), then Standby. */
    fun enterFrom(close: () -> Unit, openRoom: () -> Unit) { close(); openRoom(); enter() }
}

/**
 * Once, in the shell, above everything: keeps the screen on while the room is open (unless "Screen sleeps") and in
 * Standby, runs the idle timer (np_screen = N s without a touch while the room is open), and shows Standby: pure
 * black, full screen, system bars hidden, free to turn (or held sideways: aod_landscape), Low power at 8% brightness.
 * Leaves when the room closes, the song goes, Back, or a long-press.
 */
@Composable
fun StandbyHost(open: Boolean) {
    val view = LocalView.current
    val on = AlwaysOn.on
    val keep = on || (open && Settings.npScreen != "sleeps")
    DisposableEffect(keep) { view.keepScreenOn = keep; onDispose { view.keepScreenOn = false } }
    val after = (Settings.npScreen.toIntOrNull() ?: 0) * 1000L
    LaunchedEffect(open, on, after) {
        if (!open || on || after <= 0) return@LaunchedEffect
        AlwaysOn.lastTouch = SystemClock.uptimeMillis()
        while (true) {
            val left = after - (SystemClock.uptimeMillis() - AlwaysOn.lastTouch)
            if (left <= 0) { Standby2.enter(); break }
            delay(left)
        }
    }
    LaunchedEffect(open, Playback.current == null) { if (on && (!open || Playback.current == null)) Standby2.exit() }
    val low = Settings.aodLowPower
    // the window as it was, put back after
    DisposableEffect(on) {
        val a = view.context as? android.app.Activity
        val w = a?.window
        val brightness = w?.attributes?.screenBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        val mode = w?.attributes?.preferredDisplayModeId ?: 0 // MainActivity asks for the fastest refresh rate; Standby is still, the default does
        val orientation = a?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        if (on && w != null) {
            w.attributes = w.attributes.apply { if (low) screenBrightness = LOW_BRIGHTNESS; preferredDisplayModeId = 0 }
            WindowCompat.getInsetsController(w, view).hide(WindowInsetsCompat.Type.systemBars())
            a.requestedOrientation = if (Settings.aodLandscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                else ActivityInfo.SCREEN_ORIENTATION_USER // follows the phone's rotation lock
        }
        onDispose {
            if (on && w != null) {
                w.attributes = w.attributes.apply { screenBrightness = brightness; preferredDisplayModeId = mode }
                WindowCompat.getInsetsController(w, view).show(WindowInsetsCompat.Type.systemBars())
                a.requestedOrientation = orientation
            }
        }
    }
    BackHandler(on) { Standby2.exit() }
    AnimatedVisibility(
        on,
        enter = if (low) EnterTransition.None else fadeIn(Motion2.fade()),
        exit = if (low) ExitTransition.None else fadeOut(Motion2.fade()),
    ) {
        Box(
            Modifier.fillMaxSize().background(Color.Black)
                .pointerInput(Unit) { standbyGestures(view) }
                .semantics {
                    contentDescription = "Standby"
                    customActions = listOf(
                        CustomAccessibilityAction("Previous") { Playback.prev(); true },
                        CustomAccessibilityAction("Play or pause") { Playback.toggle(); true },
                        CustomAccessibilityAction("Next") { Playback.next(); true },
                        CustomAccessibilityAction("Leave Standby") { Standby2.exit(); true },
                    )
                },
        ) {
            Playback.current?.let { StandbyScreen(it) }
        }
    }
}

/** Low power's window brightness (Match system brightness off). */
private const val LOW_BRIGHTNESS = 0.08f

/** Double taps by thirds, hold to leave ([StandbyGestures]); a haptic tick on each. Every touch is taken: nothing below sees it. */
private suspend fun PointerInputScope.standbyGestures(view: android.view.View) {
    var lastUp = -1L
    awaitEachGesture {
        val down = awaitFirstDown()
        down.consume()
        val long = viewConfiguration.longPressTimeoutMillis
        var cancelled = false
        val up = withTimeoutOrNull(long) { waitForUpOrCancellation().also { if (it == null) cancelled = true } }
        if (cancelled) { lastUp = -1; return@awaitEachGesture }
        up?.consume()
        val (act, next) = StandbyGestures.press(
            lastUp, down.uptimeMillis, up?.uptimeMillis, (up ?: down).position.x, size.width, long, viewConfiguration.doubleTapTimeoutMillis,
        )
        lastUp = next
        when (act) {
            null -> {}
            StandbyGestures.Act.Exit -> {
                view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                Standby2.exit()
                // the finger still down: keep its lift from reaching the room below
                do { val e = awaitPointerEvent(); e.changes.forEach { it.consume() } } while (e.changes.any { it.pressed })
            }
            else -> {
                view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                when (act) {
                    StandbyGestures.Act.Previous -> Playback.prev()
                    StandbyGestures.Act.Next -> Playback.next()
                    else -> Playback.toggle()
                }
            }
        }
    }
}
