package com.wetune.ui2

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import com.wetune.Settings
import com.wetune.youtube.InnerTube
import com.wetune.youtube.Sync

/*
 * Sign-in pages, ported from ui/Login.kt with the same WebView logic: the captured cookie belongs to WeTune alone, so
 * no browser rotates it out from under us. The shell's title bar carries Back; the page sits under it.
 */

private const val GOOGLE = "https://accounts.google.com/ServiceLogin?ltmpl=music&service=youtube&passive=true" +
    "&continue=https%3A%2F%2Fwww.youtube.com%2Fsignin%3Faction_handle_signin%3Dtrue%26next%3Dhttps%253A%252F%252Fmusic.youtube.com%252F"
private const val SPOTIFY = "https://accounts.spotify.com/login?continue=https%3A%2F%2Fopen.spotify.com%2F"

/** YouTube Music sign-in; [onDone] once a working sign-in cookie is saved. */
@Composable
fun LoginPage2(pad: PaddingValues, onDone: () -> Unit) = Web(pad, GOOGLE, clear = true) { url ->
    if (!url.startsWith(InnerTube.ORIGIN)) return@Web false
    val cookie = CookieManager.getInstance().getCookie(InnerTube.ORIGIN).orEmpty()
    if (InnerTube.sapisid(cookie) == null) return@Web false
    Settings.cookie = cookie
    Sync.pull(force = true)
    onDone()
    true
}

/** Spotify sign-in, only for Canvas: keeps the sp_dc cookie (sent only to Spotify, never written to a settings file). */
@Composable
fun SpotifyLoginPage2(pad: PaddingValues, onDone: () -> Unit) = Web(pad, SPOTIFY, clear = false) { url ->
    if (!url.startsWith("https://open.spotify.com")) return@Web false
    val dc = CookieManager.getInstance().getCookie("https://open.spotify.com").orEmpty()
        .split(';').map { it.trim() }.firstOrNull { it.startsWith("sp_dc=") }?.removePrefix("sp_dc=")
    if (dc.isNullOrBlank()) return@Web false
    Settings.spotifyDc = dc
    com.wetune.toast("Signed in to Spotify: Canvas will show on covers that have one")
    onDone()
    true
}

/** A WebView at [start]; [finished] sees each loaded page and returns true once signed in (then it stops looking). */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun Web(pad: PaddingValues, start: String, clear: Boolean, finished: (String) -> Boolean) {
    val bg = T2.c.bg
    Box(Modifier.fillMaxSize().background(bg).padding(top = pad.calculateTopPadding()).navigationBarsPadding()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                if (clear) CookieManager.getInstance().removeAllCookies(null)
                WebView(ctx).apply {
                    // AndroidView defaults to WRAP_CONTENT, which makes CSS 100vh = 0: Spotify's page collapses to blank
                    layoutParams = android.view.ViewGroup.LayoutParams(-1, -1)
                    // the glass records the page into a layer that drops the WebView's GPU-composited parts: draw in software
                    setLayerType(android.view.View.LAYER_TYPE_SOFTWARE, null)
                    setBackgroundColor(bg.toArgb()) // no white flash between pages in dark mode
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    webViewClient = object : WebViewClient() {
                        private var done = false
                        override fun onPageFinished(view: WebView, url: String) { if (!done) done = finished(url) }
                    }
                    loadUrl(start)
                }
            },
        )
    }
}
