package com.wetune

import android.Manifest
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.wetune.youtube.Sync

class MainActivity : ComponentActivity() {
    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        // the system launch screen (Theme.WeTune.Starting) is only the plain page colour. On a cold start the first
        // frame is ui/Splash.kt on that same colour, so it goes at once; otherwise it fades into the app.
        if (savedInstanceState == null) Playback.appOpened() // a fresh open (not a rotation): may offer "Continue where you left off"
        if (savedInstanceState == null) com.wetune.ui.HomeFeed.reroll() // a fresh open: Home deals new section layouts
        if (savedInstanceState == null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) asked(intent) // never again on a rotation or from Recents
        val splash = savedInstanceState == null && !com.wetune.ui.splashPlayed
        com.wetune.ui.splashPlayed = true
        installSplashScreen().setOnExitAnimationListener { s ->
            if (splash) s.remove()
            else s.view.animate().alpha(0f).setDuration(250).withEndAction { s.remove() }.start()
        }
        super.onCreate(savedInstanceState)
        // see-through bars, no scrims: the app's own background shows under the status and navigation bars
        val clear = androidx.activity.SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = clear, navigationBarStyle = clear)
        if (Build.VERSION.SDK_INT >= 29) { window.isStatusBarContrastEnforced = false; window.isNavigationBarContrastEnforced = false }
        // draw into the camera cutout's band too, always: with the status bar hidden (Now Playing) the app keeps its
        // full height instead of being letterboxed below the cutout, so nothing moves when the bar hides or returns
        if (Build.VERSION.SDK_INT >= 28) window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30) android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            else android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        Playback.connect(this)
        val needed = buildList {
            if (Build.VERSION.SDK_INT >= 33) {
                add(Manifest.permission.POST_NOTIFICATIONS)
                add(Manifest.permission.READ_MEDIA_AUDIO)
            } else add(Manifest.permission.READ_EXTERNAL_STORAGE)
        }.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (needed.isNotEmpty()) permissions.launch(needed.toTypedArray())
        setContent {
            // Portrait unless the user opts in; "user" orientation then follows the phone's own auto-rotate toggle.
            LaunchedEffect(Settings.autoRotate) {
                requestedOrientation = if (Settings.autoRotate) ActivityInfo.SCREEN_ORIENTATION_USER else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            }
            com.wetune.ui2.Root2()
            var showSplash by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(splash) }
            if (showSplash) com.wetune.ui.Splash { showSplash = false }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        asked(intent)
    }

    /** The widget opens Now Playing. */
    private fun asked(i: Intent) { if (i.action == NOW_PLAYING) com.wetune.ui2.ShellNav.askRoom = true }

    companion object {
        const val NOW_PLAYING = "com.wetune.NOW_PLAYING"
        private var turning = false // stopped only to be recreated (a rotation): the user is still looking
    }

    override fun onStart() {
        super.onStart()
        App.foreground = true
        if (!turning) com.wetune.ui.HomeFeed.dealGenres() // the app opened again: before anything is seen
        fastFrames(true)
        Sync.pull() // picks up changes made on YouTube Music elsewhere
    }

    override fun onStop() {
        App.foreground = false
        turning = isChangingConfigurations
        fastFrames(false)
        super.onStop()
    }

    /**
     * Many phones run an app at 60 Hz unless it asks for more: ask for the fastest mode at the current resolution that
     * doesn't exceed the rate the user chose in the phone's Settings (when readable). Not in battery saver (left to the system), nor in Standby (it asks for the default itself, a still screen).
     */
    private fun fastFrames(on: Boolean) {
        @Suppress("DEPRECATION") val d = (if (Build.VERSION.SDK_INT >= 30) display else windowManager.defaultDisplay) ?: return
        val saver = getSystemService(android.os.PowerManager::class.java)?.isPowerSaveMode == true
        val id = if (on && !saver && !com.wetune.ui.player.AlwaysOn.on) fastestMode(d.supportedModes.map { ModeInfo(it.modeId, it.physicalWidth, it.physicalHeight, it.refreshRate) }, d.mode.physicalWidth, d.mode.physicalHeight, userPeakHz { k -> setting(k) }) ?: 0 else 0
        if (window.attributes.preferredDisplayModeId != id) window.attributes = window.attributes.apply { preferredDisplayModeId = id }
    }

    /** A Settings value by key: "secure:" prefix reads Settings.Secure, else Settings.System. Null if unreadable (Android 12+ may refuse hidden keys). */
    private fun setting(key: String): String? = try {
        if (key.startsWith("secure:")) android.provider.Settings.Secure.getString(contentResolver, key.removePrefix("secure:"))
        else android.provider.Settings.System.getString(contentResolver, key)
    } catch (_: Exception) { null }

    override fun onDestroy() {
        Playback.release()
        super.onDestroy()
    }
}

/** A display mode: its id, resolution and refresh rate. */
internal class ModeInfo(val id: Int, val width: Int, val height: Int, val hz: Float)

/**
 * The fastest of [modes] at [width]×[height] (never another resolution) not above [capHz] (small slack for 59.94 vs 60);
 * the slowest there if all exceed it; null if none matches. Pure, so it's tested.
 */
internal fun fastestMode(modes: List<ModeInfo>, width: Int, height: Int, capHz: Float? = null): Int? {
    val here = modes.filter { it.width == width && it.height == height }
    return (here.filter { capHz == null || it.hz <= capHz + 0.5f }.maxByOrNull { it.hz } ?: here.minByOrNull { it.hz })?.id
}

/**
 * The refresh rate the user chose in the phone's Settings, or null (no cap: use the fastest). [read] returns a
 * setting by key ("secure:" = Settings.Secure). Samsung "Standard" motion smoothness = 60 Hz; Xiaomi/HyperOS store the
 * chosen Hz; AOSP/Pixel and most others store peak_refresh_rate ("Infinity" = highest).
 * shortcut: OnePlus/Oppo/Vivo enum keys aren't mapped (meanings differ by model); their system caps apps by itself.
 */
internal fun userPeakHz(read: (String) -> String?): Float? {
    if (read("secure:refresh_rate_mode") == "0") return 60f
    return listOf("user_refresh_rate", "miui_refresh_rate", "peak_refresh_rate")
        .firstNotNullOfOrNull { k -> read(k)?.trim()?.toFloatOrNull()?.takeIf { it > 0f && !it.isNaN() } }
        ?.takeIf { !it.isInfinite() }
}
