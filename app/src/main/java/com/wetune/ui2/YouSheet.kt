package com.wetune.ui2

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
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

/** The sleep timer's minutes left, counted up so 30 minutes start at 30 and the last one says 1; null when it's off or over. Pure, so it's tested. */
object SleepLeft {
    fun minutes(endsAt: Long, now: Long): Int? = if (endsAt <= now) null else ((endsAt - now + 59_999) / 60_000).toInt()

    /** How long until [minutes] changes. */
    fun next(endsAt: Long, now: Long): Long = (endsAt - now - 1) % 60_000 + 1
}

/** [SleepLeft.minutes], counting down while on screen. */
@Composable
private fun sleepLeft(): Int? {
    val ends = Playback.sleepEndsAt
    val life = LocalLifecycleOwner.current
    var now by remember(ends) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(life, ends) {
        life.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now = System.currentTimeMillis()
                if (ends <= now) break
                delay(SleepLeft.next(ends, now))
            }
        }
    }
    return SleepLeft.minutes(ends, now)
}

/** History, Downloads and Sleep timer in one strip (2026-12-27, the user): three equal parts, the card's look and corner. The timer's part shows the minutes left while it's on. */
@Composable
private fun Shortcuts(modifier: Modifier, onHistory: () -> Unit, onDownloads: () -> Unit, onSleep: () -> Unit) {
    val r = Shape2.rounded(SheetDims.inner(LocalScreenCorner.current))
    val left = sleepLeft()
    Row(modifier.fillMaxWidth().frostButton(r).clip(r).height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
        Shortcut(Icons2.History, "History", onClick = onHistory)
        PartLine()
        Shortcut(Icons2.Download, "Downloads", onClick = onDownloads)
        PartLine()
        Shortcut(Icons2.Sleep, "Sleep timer", left?.let { "$it min" }, onSleep)
    }
}

@Composable
private fun PartLine() = Box(Modifier.width(1.dp).fillMaxHeight().padding(vertical = Space2.m).background(T2.c.separator))

/** One part of the strip; [value] stands in for [name] and is read out with it. */
@Composable
private fun RowScope.Shortcut(ic: Ic2, name: String, value: String? = null, onClick: () -> Unit) {
    val c = T2.c
    val source = remember { MutableInteractionSource() }
    val down = pressedOf(source, null)
    val wash by animateFloatAsState(if (down) 1f else 0f, if (down) Motion2.pressIn() else Motion2.pressOut(), label = "wash")
    val s = pressScale(down)
    Box(
        Modifier.weight(1f).fillMaxHeight().heightIn(min = Space2.row).drawBehind { drawRect(c.fillPressed, alpha = wash) }.tap(source, name, true, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.graphicsLayer { scaleX = s; scaleY = s }.padding(vertical = Space2.s).clearAndSetSemantics { contentDescription = if (value == null) name else "$name, $value left" },
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space2.xs),
        ) {
            Icon2(ic, c.text, Ctl.SMALL)
            BasicText(value ?: name, style = Type2.secondary.copy(color = c.text, fontWeight = if (value != null) FontWeight.SemiBold else FontWeight.Medium), maxLines = 1)
        }
    }
}

/** How tall the You sheet opens: all of it, at the default text size. */
private val YOU_OPEN = 744.dp

/**
 * The You sheet (Browse board): account and the sync line, Your days, the shortcuts (History,
 * Downloads, Sleep timer), the settings groups.
 */
@Composable
fun SheetScope.YouSheet(onPage: (Route2) -> Unit) {
    val account = Sync.account
    val (state, detail) = SyncLine.of(
        InnerTube.signedIn, Sync.expired, Sync.pulling, Sync.pending,
        Sync.lastPull.takeIf { it > 0 }?.let { (System.currentTimeMillis() - it) / 60_000 },
    )
    fun go(r: Route2) = openPage { onPage(r) }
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
    Column(Modifier.animateContentSize(Motion2.glide()).heightIn(max = if (grown) Dp.Infinity else YOU_OPEN).verticalScroll(scroll)) {
        YouHeader(account?.photo, account?.name ?: "You", state, detail, Modifier.padding(top = Space2.s, bottom = SheetDims.GAP), centred = true)
        DaysCard(Modifier.padding(start = SheetDims.INSET, end = SheetDims.INSET, bottom = SheetDims.GAP)) { go(Route2.Month(java.time.YearMonth.now())) }
        Shortcuts(
            Modifier.padding(start = SheetDims.INSET, end = SheetDims.INSET, bottom = SheetDims.GAP),
            onHistory = { go(Route2.Group("history", "History")) }, onDownloads = { go(Route2.Group("downloads", "Downloads")) }, onSleep = { push { SleepStep() } },
        )
        SettingValueRow(Icons2.Appearance, "Look", "Theme, Now Playing, lyrics and Standby") { go(Route2.Group("look", "Look")) }
        SettingValueRow(Icons2.Playback, "Playback", "Quality, crossfade, queue and sources") { go(Route2.Group("playback", "Playback")) }
        SettingValueRow(Icons2.SyncNow, "Account and sync", if (account != null) "${account.name} · YouTube Music" else "Sign in to YouTube Music") { go(Route2.Group("account", "Account and sync")) }
        SettingValueRow(Icons2.Storage, "Storage", "Downloads, cache and backups") { go(Route2.Group("storage", "Storage")) }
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

/** The Sleep timer row of Now Playing's ⋯ menu: the same step, and the minutes left while it's on. */
@Composable
internal fun SheetScope.SleepRow() = MenuRow2(Icons2.Sleep, "Sleep timer", sleepLeft()?.let { "$it min left" }) { push { SleepStep() } }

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

/** Ported: a newer WeTune on GitHub, its notes, Update (download, then Android's installer) or Open release page (Settings.updateHow), or Later. */
@Composable
fun SheetScope.UpdateSheet() {
    val rel = Updates.available ?: return
    val p = Updates.progress
    SheetText("WeTune ${rel.version} is out", "You have ${Updates.installed()}", Icons2.Download)
    if (rel.notes.isNotBlank()) Notes(rel.notes)
    if (Updates.inApp(Settings.updateHow)) MenuRow2(Icons2.Download, if (p == null) "Update" else "Downloading ${(p * 100).toInt()}%", enabled = p == null) { Updates.get(rel) }
    else MenuRow2(Icons2.External, "Open release page") { Updates.get(rel); Updates.dismiss(); close() }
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
