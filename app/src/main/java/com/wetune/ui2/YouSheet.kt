package com.wetune.ui2

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.animateContentSize
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.wetune.Playback
import com.wetune.Settings
import com.wetune.Updates
import com.wetune.youtube.InnerTube
import com.wetune.youtube.Sync
import com.wetune.ui2.kit.*

/** The sync line under the account: what the You sheet says about YouTube Music right now. Pure, so it's tested. */
object SyncLine {
    fun of(signedIn: Boolean, expired: Boolean, pulling: Boolean, pending: Int, minutesAgo: Long?): Pair<SyncState, String> = when {
        !signedIn -> SyncState.Off to "Not signed in · local library only"
        expired -> SyncState.Off to "Sign-in expired · changes wait here"
        pulling -> SyncState.Syncing to "Syncing with YouTube Music…"
        pending > 0 -> SyncState.Syncing to "$pending change${if (pending == 1) "" else "s"} waiting to sync"
        minutesAgo == null -> SyncState.Synced to "Synced with YouTube Music"
        minutesAgo < 1 -> SyncState.Synced to "Synced with YouTube Music · just now"
        minutesAgo < 60 -> SyncState.Synced to "Synced with YouTube Music · $minutesAgo min ago"
        else -> SyncState.Synced to "Synced with YouTube Music · ${minutesAgo / 60} h ago"
    }
}

@Composable
private fun Separator() = Box(Modifier.padding(horizontal = Space2.gutter, vertical = Space2.xs).fillMaxWidth().height(1.dp).background(T2.c.separator))

/**
 * The You sheet (Browse board): account and the sync line, shortcuts (History, Downloads, Sleep timer), the settings
 * groups.
 */
@Composable
fun SheetScope.YouSheet(onGroup: (Route2.Group) -> Unit) {
    val account = Sync.account
    val (state, detail) = SyncLine.of(
        InnerTube.signedIn, Sync.expired, Sync.pulling, Sync.pending,
        Sync.lastPull.takeIf { it > 0 }?.let { (System.currentTimeMillis() - it) / 60_000 },
    )
    fun go(g: Route2.Group) = openPage { onGroup(g) }
    // behind it: your own photo, blurred (2026-12-11, the user: never the song's cover while signed in). Signed out
    // (2026-12-21, the user): the song playing's colours, like any other sheet; nothing playing, the neutral frost
    tintFrom(account?.photo)
    val own = account != null || Playback.current == null
    LaunchedEffect(own) { sheets.ownArt = own }
    LaunchedEffect(Unit) { sheets.full = true }
    // the one sheet that may go full screen: once you scroll it, it grows to the screen's height
    val scroll = rememberScrollState()
    var grown by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(scroll.value > 0) { if (scroll.value > 0) grown = true }
    Column(Modifier.animateContentSize(Motion2.glide()).heightIn(max = if (grown) Dp.Infinity else 720.dp).verticalScroll(scroll)) {
        YouHeader(account?.photo, account?.name ?: "You", state, detail, Modifier.padding(top = Space2.s, bottom = SheetDims.GAP), centred = true)
        // redesign (ref 25): what's playing, as a frosted card with its Play circle
        Playback.current?.let { t ->
            FeatureCard(t.art, if (Playback.wanted) "Now playing" else "Paused", t.title, t.artist, Modifier.padding(start = SheetDims.INSET, end = SheetDims.INSET, bottom = SheetDims.GAP)) {
                PlayCircle(Playback.wanted, size = Space2.touch) { Playback.toggle() }
            }
        }
        Separator()
        MenuRow2(Icons2.History, "History") { go(Route2.Group("history", "History")) }
        MenuRow2(Icons2.Download, "Downloads") { go(Route2.Group("downloads", "Downloads")) }
        MenuRow2(Icons2.Sleep, "Sleep timer", Playback.sleepEndsAt.takeIf { it > 0 }?.let { "On · ends in ${((it - System.currentTimeMillis()) / 60_000).coerceAtLeast(1)} min" }) { push { SleepStep() } }
        Separator()
        SettingValueRow(Icons2.Appearance, "Look", "Theme, navbar, screen corner") { go(Route2.Group("look", "Look")) }
        SettingValueRow(Icons2.Playback, "Playback", "Audio quality, crossfade, Canvas") { go(Route2.Group("playback", "Playback")) }
        SettingValueRow(Icons2.SyncNow, "Account and sync", if (account != null) "${account.name} · YouTube Music" else "Sign in to YouTube Music") { go(Route2.Group("account", "Account and sync")) }
        SettingValueRow(Icons2.Storage, "Storage", "Downloads and cache") { go(Route2.Group("storage", "Storage")) }
        SettingValueRow(Icons2.Info, "About", "WeTune ${Updates.installed()}") { go(Route2.Group("about", "About")) }
    }
}

@Composable
private fun SheetScope.StepHead(title: String) {
    Row(Modifier.fillMaxWidth().padding(start = Space2.xs, bottom = Space2.s), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        IconButton2(Icons2.Back, "Back") { pop() }
        BasicText(title, style = Type2.title.copy(color = T2.c.text))
    }
}

@Composable
private fun SheetScope.SleepStep() {
    StepHead("Sleep timer")
    listOf(15, 30, 45, 60).forEach { m ->
        MenuRow2(Icons2.Sleep, "$m minutes") { Playback.sleep(m); close() }
    }
    if (Playback.sleepEndsAt > 0) MenuRow2(Icons2.Close, "Turn off") { Playback.sleep(0); close() }
}


/** A calm sheet's text: title and body, as in the confirmation sheet. */
@Composable
private fun SheetText(title: String, body: String?, ic: Ic2? = null) {
    val c = T2.c
    Column(Modifier.padding(start = SheetDims.INSET, end = SheetDims.INSET, bottom = SheetDims.GAP)) {
        SheetHeading(title, ic)
        if (body != null) {
            Spacer(Modifier.height(Space2.xs))
            BasicText(body, style = Type2.secondary.copy(color = c.text2))
        }
    }
}

/** Ported from the old Root: the saved YouTube sign-in stopped working. */
@Composable
fun SheetScope.ExpiredSheet(onSignIn: () -> Unit) {
    SheetText("YouTube sign-in expired", "Sign in again to keep your likes, playlists and history in sync. Changes you make meanwhile wait and sync after.", Icons2.Alert)
    MenuRow2(Icons2.You, "Sign in") { openPage(onSignIn) }
    MenuRow2(Icons2.Close, "Later") { close() }
}

/** Ported: a newer WeTune on GitHub, its notes, Update (download, then Android's installer) or Later. */
@Composable
fun SheetScope.UpdateSheet() {
    val rel = Updates.available ?: return
    val p = Updates.progress
    SheetText("WeTune ${rel.version} is out", "You have ${Updates.installed()}", Icons2.Download)
    if (rel.notes.isNotBlank()) Notes(rel.notes)
    MenuRow2(Icons2.Download, if (p == null) "Update" else "Downloading ${(p * 100).toInt()}%", enabled = p == null) { Updates.install(rel) }
    MenuRow2(Icons2.Close, "Later") { Updates.dismiss(); close() }
}

/** Ported: once after an update, that version's notes. */
@Composable
fun SheetScope.WhatsNewSheet() {
    val rel = Updates.whatsNew ?: return
    SheetText("What's new in WeTune ${rel.version}", null, Icons2.Info)
    Notes(rel.notes)
    MenuRow2(null, "Got it") { Updates.dismissWhatsNew(); close() }
}

/** Release notes as written on GitHub (headings, bullets, text), scrolling when long. */
@Composable
internal fun Notes(md: String) {
    val c = T2.c
    Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()).padding(horizontal = SheetDims.INSET).padding(bottom = Space2.s)) {
        if (md.isBlank()) BasicText("No notes for this version.", style = Type2.secondary.copy(color = c.text2))
        Updates.noteLines(md).forEach { (kind, text) ->
            when (kind) {
                Updates.Kind.Heading -> BasicText(text, Modifier.padding(top = Space2.m), style = Type2.row.copy(color = c.text))
                Updates.Kind.Bullet -> BasicText("•  $text", Modifier.padding(top = Space2.xs), style = Type2.secondary.copy(color = c.text, lineHeight = Type2.row.lineHeight))
                Updates.Kind.Text -> BasicText(text, Modifier.padding(top = Space2.s), style = Type2.secondary.copy(color = c.text2, lineHeight = Type2.row.lineHeight))
            }
        }
    }
}
