package com.wetune.ui

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import com.wetune.Settings
import com.wetune.youtube.InnerTube
import com.wetune.youtube.Sync

private const val LOGIN_URL = "https://accounts.google.com/ServiceLogin?ltmpl=music&service=youtube&passive=true" +
    "&continue=https%3A%2F%2Fwww.youtube.com%2Fsignin%3Faction_handle_signin%3Dtrue%26next%3Dhttps%253A%252F%252Fmusic.youtube.com%252F"

/**
 * Google sign-in in a WebView. The captured cookie belongs to WeTune alone, so no browser rotates it
 * out from under us (the reason a cookie pasted from a desktop browser stops working).
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun LoginScreen() {
    val bg = WT.c.bg
    Column(Modifier.fillMaxSize().background(bg).statusPad().navigationBarsPadding()) {
        BackLink("Back")
        AndroidView(
            modifier = Modifier.weight(1f),
            factory = { ctx ->
                CookieManager.getInstance().removeAllCookies(null)
                WebView(ctx).apply {
                    // AndroidView defaults to WRAP_CONTENT, which makes CSS 100vh = 0: Spotify's page collapses to blank
                    layoutParams = android.view.ViewGroup.LayoutParams(-1, -1)
                    // hazeSource records pages into a layer that drops the WebView's GPU-composited parts (Spotify's buttons): draw in software
                    setLayerType(android.view.View.LAYER_TYPE_SOFTWARE, null)
                    setBackgroundColor(bg.toArgb()) // no white flash between Google's pages in dark mode
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    webViewClient = object : WebViewClient() {
                        private var done = false
                        override fun onPageFinished(view: WebView, url: String) {
                            if (done || !url.startsWith(InnerTube.ORIGIN)) return
                            val cookie = CookieManager.getInstance().getCookie(InnerTube.ORIGIN).orEmpty()
                            if (InnerTube.sapisid(cookie) == null) return
                            done = true
                            Settings.cookie = cookie
                            Sync.pull(force = true)
                            Nav.back()
                        }
                    }
                    loadUrl(LOGIN_URL)
                }
            },
        )
    }
}

/**
 * Spotify sign-in in a WebView, only to show Spotify Canvas on the cover. Once Spotify's web player is reached
 * with the login cookie (sp_dc) set, the cookie is kept in WeTune's settings and this closes. It's only ever sent
 * to Spotify, and never written to a settings file.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SpotifyLoginScreen() {
    val bg = WT.c.bg
    Column(Modifier.fillMaxSize().background(bg).statusPad().navigationBarsPadding()) {
        BackLink("Back")
        AndroidView(
            modifier = Modifier.weight(1f),
            factory = { ctx ->
                WebView(ctx).apply {
                    layoutParams = android.view.ViewGroup.LayoutParams(-1, -1) // MATCH_PARENT: see LoginScreen
                    setLayerType(android.view.View.LAYER_TYPE_SOFTWARE, null) // see LoginScreen
                    setBackgroundColor(bg.toArgb())
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    webViewClient = object : WebViewClient() {
                        private var done = false
                        override fun onPageFinished(view: WebView, url: String) {
                            if (done || !url.startsWith("https://open.spotify.com")) return
                            val dc = CookieManager.getInstance().getCookie("https://open.spotify.com").orEmpty()
                                .split(';').map { it.trim() }.firstOrNull { it.startsWith("sp_dc=") }?.removePrefix("sp_dc=")
                            if (dc.isNullOrBlank()) return
                            done = true
                            Settings.spotifyDc = dc
                            com.wetune.toast("Signed in to Spotify: Canvas will show on covers that have one")
                            Nav.back()
                        }
                    }
                    loadUrl("https://accounts.spotify.com/login?continue=https%3A%2F%2Fopen.spotify.com%2F")
                }
            },
        )
    }
}

/** Shown once per launch when YouTube stops accepting the saved sign-in: sign in again right here, or later. */
@Composable
fun ExpiredSignInBody() {
    val c = WT.c
    Column(Modifier.padding(horizontal = Space.l, vertical = Space.s), verticalArrangement = Arrangement.spacedBy(Space.s)) {
        Txt("YouTube sign-in expired", Type.title)
        Txt("Sign in again to keep your likes, playlists and history in sync. Changes you make meanwhile wait and sync after.", Type.sub, color = c.onSecondary, lines = 3)
        Row(Modifier.padding(top = Space.s), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
            BigButton("Later", null, primary = false, modifier = Modifier.weight(1f)) { Sheet.hide() }
            BigButton("Sign in", Icons.You, primary = true, modifier = Modifier.weight(1f)) { Sheet.hide(); Nav.open(Route.Login) }
        }
    }
}

/** A newer WeTune on GitHub: its version and release notes, Later or Update (download, then Android's installer). */
@Composable
fun UpdateBody() {
    val c = WT.c
    val rel = com.wetune.Updates.available ?: return
    val p = com.wetune.Updates.progress
    Column(Modifier.padding(horizontal = Space.l, vertical = Space.s), verticalArrangement = Arrangement.spacedBy(Space.s)) {
        Txt("WeTune ${rel.version} is out", Type.title)
        Txt("You have ${com.wetune.Updates.installed()}", Type.sub, color = c.onSecondary)
        if (rel.notes.isNotBlank()) ReleaseNotes(rel.notes)
        Row(Modifier.padding(top = Space.s), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
            BigButton("Later", null, primary = false, modifier = Modifier.weight(1f)) { com.wetune.Updates.dismiss(); Sheet.hide() }
            BigButton(if (p == null) "Update" else "Downloading ${(p * 100).toInt()}%", null, primary = true, modifier = Modifier.weight(1f)) { com.wetune.Updates.install(rel) }
        }
    }
}

/** Once after an update: that version's release notes from GitHub. */
@Composable
fun WhatsNewBody() {
    val c = WT.c
    val rel = com.wetune.Updates.whatsNew ?: return
    Column(Modifier.padding(horizontal = Space.l, vertical = Space.s), verticalArrangement = Arrangement.spacedBy(Space.s)) {
        Txt("What's new in WeTune ${rel.version}", Type.title)
        ReleaseNotes(rel.notes)
        BigButton("Got it", null, primary = true, modifier = Modifier.fillMaxWidth().padding(top = Space.s)) { com.wetune.Updates.dismissWhatsNew(); Sheet.hide() }
    }
}

/** Release notes as written on GitHub: headings, bullets and text, scrolling when they're long ([scroll] off: all of it, for a list that scrolls itself). */
@Composable
fun ReleaseNotes(md: String, scroll: Boolean = true) {
    val c = WT.c
    // reading text, not labels: a little larger, with real line height (the app's styles trim it for one-line labels)
    val textStyle = type(TextSize.body, 400, tracking = 0.em).copy(lineHeight = 1.4.em)
    val headStyle = type(TextSize.body, 600, tracking = 0.em).copy(lineHeight = 1.33.em)
    Column(if (scroll) Modifier.heightIn(max = 380.dp).verticalScroll(androidx.compose.foundation.rememberScrollState()) else Modifier) {
        var prev: com.wetune.Updates.Kind? = null
        com.wetune.Updates.noteLines(md).forEach { (kind, text) ->
            // room before a heading, a little between paragraphs, points in a list close together
            val gap = when {
                prev == null -> 0.dp
                kind == com.wetune.Updates.Kind.Heading -> Space.l
                prev == com.wetune.Updates.Kind.Heading -> Space.s
                kind == com.wetune.Updates.Kind.Bullet && prev == com.wetune.Updates.Kind.Bullet -> Space.xs
                else -> Space.m
            }
            val m = Modifier.padding(top = gap)
            when (kind) {
                com.wetune.Updates.Kind.Heading -> Txt(text, headStyle, m, color = c.on, lines = 3)
                com.wetune.Updates.Kind.Bullet -> Row(m) {
                    Txt("•", textStyle, Modifier.width(18.dp), color = c.onSecondary)
                    Txt(text, textStyle, Modifier.weight(1f), color = c.on, lines = 20)
                }
                com.wetune.Updates.Kind.Text -> Txt(text, textStyle, m, color = c.onSecondary, lines = 20)
            }
            prev = kind
        }
    }
}
