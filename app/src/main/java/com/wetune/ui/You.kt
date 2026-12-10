package com.wetune.ui

import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import kotlinx.coroutines.withContext
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.wetune.Library
import com.wetune.Playback
import com.wetune.Settings
import com.wetune.io
import com.wetune.sources.Addons
import com.wetune.toast
import com.wetune.ui.player.Note
import com.wetune.youtube.InnerTube
import com.wetune.youtube.Sync

@Composable
fun YouScreen() {
    val c = WT.c
    val state = rememberLazyListState()
    ReselectToTop(state)
    val signedIn = InnerTube.signedIn
    Box(Modifier.fillMaxSize()) {
        LazyColumn(state = state, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(start = com.wetune.ui.player.wideGutter(), end = com.wetune.ui.player.wideGutter(), top = statusTop(), bottom = Dock.bottomPadding(Playback.current != null))) {
            item("title", "title") { PageTitle("You") }
            item("account", "account") {
                if (!signedIn) SignInCard()
                else {
                    // the account; tapping it opens Account & sync (sync status, history, sign out)
                    val a = Sync.account
                    Row(
                        Modifier.padding(start = Space.l, end = Space.l, top = Space.m).fillMaxWidth().glass(Radius.Container)
                            .press("Account and sync", shape = Radius.Container) { Nav.open(Route.Settings("account")) }.padding(Space.l),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.m),
                    ) {
                        if (a?.photo != null) Cover(a.photo, 56.dp, 28.dp, description = "Profile photo")
                        else Box(Modifier.size(56.dp).background(c.surfaceHigh, androidx.compose.foundation.shape.CircleShape), contentAlignment = Alignment.Center) { Icon(Icons.You, c.onSecondary, 28.dp) }
                        Column(Modifier.weight(1f)) {
                            Txt(a?.name ?: "YouTube Music", Type.headline)
                            Spacer(Modifier.height(Space.xs))
                            SyncStatus()
                        }
                        Icon(Icons.Chevron, c.onTertiary, 14.dp)
                    }
                }
            }
            item("settings", "group") {
                Column {
                    // Look: what you see; App: how it behaves
                    listOf("Look" to LOOK, "App" to APP).forEach { (caption, pages) ->
                        Caption(caption)
                        Group {
                            pages.forEachIndexed { i, (key, title, ic) ->
                                GroupRow(title, ic = ic, last = i == pages.lastIndex) {
                                    when (key) {
                                        "look" -> com.wetune.ui.player.Customize.open(com.wetune.ui.player.CustomizeSurface.NowPlaying)
                                        "lyrics" -> com.wetune.ui.player.Customize.open(com.wetune.ui.player.CustomizeSurface.Lyrics)
                                        "standby" -> com.wetune.ui.player.Customize.open(com.wetune.ui.player.CustomizeSurface.Standby)
                                        else -> Nav.open(Route.Settings(key))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        CollapsedBar("You", state)
    }
}

/** The settings pages, as listed on the You page in two groups (one level deep: no page links to another). */
private val LOOK = listOf(
    Triple("appearance", "Appearance", Icons.Appearance),
    // Now Playing, Lyrics and Standby: Customize, one screen with a live preview over the app, opened at that screen
    Triple("look", "Look", Icons.Customize),
    Triple("lyrics", "Lyrics", Icons.Lyrics),
    Triple("standby", "Standby", Icons.Standby),
)
private val APP = listOf(
    Triple("playback", "Playback", Icons.Playback),
    Triple("sources", "Sources", Icons.Sources),
    Triple("storage", "Storage & backup", Icons.Storage),
    // the rarely changed options, together
    Triple("more", "More", Icons.More),
    Triple("about", "About", Icons.Info),
)
private val TITLES = (LOOK + APP).associate { it.first to it.second } + ("account" to "Account & sync") + ("general" to "Appearance")

/** Levels match Resolver.level(): what each step reaches when the source has it. */
private val LEVELS = listOf(
    "lossless" to "Lossless · FLAC from add-ons",
    "max" to "High · 320 kbps",
    "high" to "Normal · 160 kbps",
    "data" to "Data saver · 70 kbps",
)

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
fun SettingsScreen(page: String) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = com.wetune.ui.player.wideGutter(), end = com.wetune.ui.player.wideGutter(), top = statusTop(), bottom = Dock.bottomPadding(Playback.current != null) + Space.l)) {
        item("back", "back") { BackTitle(TITLES[page] ?: page) }
        item("body", "body") {
            Column {
                when (page) {
                    "appearance", "general" -> com.wetune.ui.player.AppearanceSettingsBody()
                    "more" -> MoreSettings()
                    "playback" -> PlaybackSettings()
                    "sources" -> Sources()
                    "storage" -> Storage()
                    "account" -> Account()
                    else -> About()
                }
            }
        }
    }
}

/** One open dropdown at a time on a page; [drop] draws one with its default marked. */
private class Drops { var open by mutableStateOf<String?>(null) }

@Composable
private fun Drops.drop(title: String, key: String, options: List<Pair<String, String>>, value: String, last: Boolean = false, set: (String) -> Unit) =
    com.wetune.ui.player.Dropdown(title, options, value, open == key, last = last, key = key, onToggle = { open = if (open == key) null else key }) { set(it); open = null }

@Composable
private fun PlaybackSettings() {
    val d = remember { Drops() }
    Caption("Quality")
    Group {
        d.drop("On Wi-Fi", "max_wifi", LEVELS, Settings.maxWifi) { Settings.maxWifi = it }
        d.drop("On mobile data", "max_mobile", LEVELS, Settings.maxMobile, last = true) { Settings.maxMobile = it }
    }
    Note("The best step a source has the song in; otherwise the best YouTube copy plays.")
    Caption("Sound")
    Group {
        ToggleRow("Even out loudness", Settings.normalize) { Settings.normalize = it }
        ToggleRow("Skip silence", Settings.skipSilence) { Settings.skipSilence = it }
        d.drop("Crossfade", "crossfade", listOf("0" to "Off", "3" to "3 s", "6" to "6 s", "9" to "9 s", "12" to "12 s"), Settings.crossfade, last = true) { Settings.crossfade = it }
    }
    Note("With crossfade on, picking or skipping a song fades too.")
    Caption("When the queue ends")
    Group {
        ToggleRow("Keep playing similar songs", Settings.autoplay, last = true) { Settings.autoplay = it }
    }
    Caption("Headphones & the app")
    Group {
        ToggleRow("Pause when headphones disconnect", Settings.pauseOnUnplug, last = true) { Settings.pauseOnUnplug = it }
    }
}

@Composable
private fun Account() {
    Caption("Sync")
    Group {
        GroupRow("Sync now", ic = Icons.SyncNow, value = if (Sync.pulling) "Syncing…" else null, chevron = false) { Sync.pull(force = true) }
        GroupRow("Waiting to sync", ic = Icons.SyncPending, value = if (Sync.pending == 0) "Nothing" else "${Sync.pending}", chevron = false)
        GroupRow(
            "Last synced", ic = Icons.Synced, chevron = false, last = true,
            value = if (Sync.lastPull == 0L) "Never" else DateUtils.getRelativeTimeSpanString(Sync.lastPull, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString(),
        )
    }
    Caption("Privacy")
    Group { ToggleRow("Add plays to YouTube Music history", Settings.sendHistory, last = true) { Settings.sendHistory = it } }
    Note("Your history shapes YouTube Music's recommendations, here and everywhere you use it.")
    Group(Modifier.padding(top = Space.xl)) {
        GroupRow("Sign out", ic = Icons.SignOut, chevron = false, last = true) {
            Settings.cookie = ""
            android.webkit.CookieManager.getInstance().removeAllCookies(null)
            Sync.signedOut()
            Nav.back()
        }
    }
}

@Composable
private fun Sources() {
    Caption("Better copies")
    Group { ToggleRow("JioSaavn (320 kbps)", Settings.saavnOn, last = true) { Settings.saavnOn = it } }
    Caption("Lossless add-ons")
    Group {
        Addons.list.forEach { a ->
            GroupRow(a.name, value = a.version, chevron = false, trailing = {
                Spacer(Modifier.size(Space.s))
                Toggle(a.enabled, "Use ${a.name}") { Addons.setEnabled(a, it) }
            }) { Sheet.show { SheetTitle(a.name); MenuRow(Icons.Trash, "Remove add-on") { Addons.remove(a) } } }
        }
        GroupRow("Add an add-on", ic = Icons.Plus, chevron = false, last = true) { Sheet.show { AddAddon() } }
    }
    Caption("Your server")
    Group {
        GroupRow("Subsonic / Navidrome", value = Settings.subsonicUrl.ifBlank { "Not set" }, last = true) { Sheet.show { SubsonicSheet() } }
    }
    Caption("Canvas")
    Group {
        // Spotify Canvas needs the user's Spotify login; without it, Apple Music's animated covers are used
        val spotify = Settings.spotifyDc.isNotBlank()
        GroupRow("Spotify Canvas", value = if (spotify) "Signed in" else "Sign in", chevron = !spotify, last = true) {
            if (!spotify) Nav.open(Route.SpotifyLogin)
            else Sheet.show {
                SheetTitle("Spotify Canvas")
                MenuRow(Icons.SignOut, "Sign out of Spotify") { com.wetune.SpotifyCanvas.signOut() }
            }
        }
    }
}

/** The options few people change, in one place (You › More). */
@Composable
private fun MoreSettings() {
    val d = remember { Drops() }
    Caption("Now Playing")
    Group {
        ToggleRow("Hide status bar", Settings.npHideStatus) { Settings.npHideStatus = it }
        ToggleRow("Mark the best part on the seek bar", Settings.bestPartMarker) { Settings.bestPartMarker = it }
        ToggleRow("Start songs at their best part", Settings.startAtBestPart, last = true) { Settings.startAtBestPart = it }
    }
    Note("The best part is the stretch people replay most. Double-tap the seek bar to play from it.")
    Caption("Canvas")
    Group {
        ToggleRow("Go immersive when a song has a Canvas", Settings.npImmersiveAuto) { Settings.npImmersiveAuto = it }
        ToggleRow("Canvas only on Wi-Fi", Settings.npVideoWifiOnly, last = true) { Settings.npVideoWifiOnly = it }
    }
    Caption("Standby")
    Group { ToggleRow("Always open in landscape", Settings.aodLandscape, last = true) { Settings.aodLandscape = it } }
    Caption("Lyrics")
    Group {
        d.drop("Alignment", "lyrics_align", listOf("start" to "Left", "center" to "Centre"), Settings.lyricsAlign) { Settings.lyricsAlign = it }
        // languages the user reads: never romanized
        val keep = Settings.romanKeep.split(',').filter { it.isNotBlank() }.toSet()
        val scripts = com.wetune.ui.player.RomanScripts
        com.wetune.ui.player.Dropdown(
            "Never romanize", scripts, "", d.open == "roman_keep", last = true, onToggle = { d.open = if (d.open == "roman_keep") null else "roman_keep" }, isOn = { it in keep },
            summary = if (keep.isEmpty()) "None" else scripts.filter { it.first in keep }.joinToString { it.second.substringBefore(" (").substringBefore(",") },
        ) { k -> Settings.romanKeep = (if (k in keep) keep - k else keep + k).joinToString(",") }
    }
    // which source's lyrics load first: automatic (the best match for title, artist and length) or the user's order
    Caption("Lyrics sources")
    Group {
        val order = Settings.lyricsOrder.split(',').filter { it.isNotBlank() }
        val auto = order.isEmpty()
        fun save(list: List<String>) { Settings.lyricsOrder = list.joinToString(","); com.wetune.Lyrics.clearCache() }
        ToggleRow("Automatic order", auto, last = auto) { on -> if (on) save(emptyList()) else save(com.wetune.Lyrics.Sources) }
        if (!auto) {
            // every source, in the chosen order (sources added later join at the end)
            val list = order.filter { it in com.wetune.Lyrics.Sources } + com.wetune.Lyrics.Sources.filter { it !in order }
            list.forEachIndexed { i, s ->
                GroupRow("${i + 1}. $s", chevron = false, last = i == list.lastIndex, trailing = {
                    Row {
                        com.wetune.ui.player.OrderButton(Icons.MoveUp, "Move $s up", i > 0) { save(list.toMutableList().apply { add(i - 1, removeAt(i)) }) }
                        com.wetune.ui.player.OrderButton(Icons.MoveDown, "Move $s down", i < list.lastIndex) { save(list.toMutableList().apply { add(i + 1, removeAt(i)) }) }
                    }
                })
            }
        }
    }
    Note(if (Settings.lyricsOrder.isBlank()) "Automatic loads the version that best matches the song's title, artist and length, word by word and timed lyrics first."
        else "The first source with lyrics that match the song is used; you can still pick another in the lyrics view.")
    Caption("Playback")
    Group {
        ToggleRow("Keep playing similar songs", Settings.autoplay, last = !Settings.autoplay) { Settings.autoplay = it }
        if (Settings.autoplay) d.drop("Play", "autoplay_mix", listOf("radio" to "Songs like it", "artist" to "More by the artist"), Settings.autoplayMix, last = true) { Settings.autoplayMix = it }
    }
    Group(Modifier.padding(top = Space.xl)) { ToggleRow("Stop when swiped from recent apps", Settings.stopOnSwipe, last = true) { Settings.stopOnSwipe = it } }
}

@Composable
private fun AddAddon() {
    var link by remember { mutableStateOf("") }
    Column(Modifier.imePadding().padding(horizontal = Space.l)) {
        SheetTitle("Add an add-on")
        Field(link, { link = it }, "Add-on link (…/manifest.json)")
        Spacer(Modifier.height(Space.m))
        BigButton("Add", null, primary = true, modifier = Modifier.fillMaxWidth()) {
            val l = link.trim()
            if (l.isNotEmpty()) { Sheet.hide(); io(success = "Add-on added") { Addons.add(l) } }
        }
    }
}

@Composable
private fun SubsonicSheet() {
    var url by remember { mutableStateOf(Settings.subsonicUrl) }
    var user by remember { mutableStateOf(Settings.subsonicUser) }
    var pass by remember { mutableStateOf(Settings.subsonicPass) }
    Column(Modifier.imePadding().padding(horizontal = Space.l), verticalArrangement = Arrangement.spacedBy(Space.m)) {
        SheetTitle("Subsonic / Navidrome")
        Field(url, { url = it }, "Server address (https://…)")
        Field(user, { user = it }, "Username")
        Field(pass, { pass = it }, "Password", password = true)
        BigButton("Save", null, primary = true, modifier = Modifier.fillMaxWidth()) {
            Settings.subsonicUrl = url.trim(); Settings.subsonicUser = user.trim(); Settings.subsonicPass = pass
            Sheet.hide()
        }
    }
}

@Composable
private fun Storage() {
    val ctx = LocalContext.current
    fun write(uri: Uri?, text: () -> String) = uri?.let { u -> io(success = "Saved") { ctx.contentResolver.openOutputStream(u)?.use { it.write(text().toByteArray()) } } }
    val exportLib = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { it?.let { u -> io(success = "Library saved") { Library.export(u) } } }
    val importLib = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { u -> io(success = "Library restored") { Library.import(u) } } }
    val exportSet = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { write(it) { Settings.exportJson() } }
    val importSet = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { u -> io { val text = ctx.contentResolver.openInputStream(u)?.use { it.readBytes().decodeToString() } ?: return@io; toast("${Settings.importJson(text)} settings applied") } }
    }
    Caption("Space")
    val d = remember { Drops() }
    Group { d.drop("Song cache", "cache_mb", listOf("256" to "256 MB", "512" to "512 MB", "1024" to "1 GB", "2048" to "2 GB"), Settings.cacheMb.toString(), last = true) { Settings.cacheMb = it.toInt() } }
    Note("Takes effect the next time WeTune starts.")
    Caption("On-device library")
    Group {
        GroupRow("Back up library", chevron = false) { exportLib.launch("wetune-library.json") }
        GroupRow("Restore library", chevron = false, last = true) { importLib.launch(arrayOf("application/json")) }
    }
    Caption("Settings")
    Group {
        GroupRow("Save settings to a file", chevron = false) { exportSet.launch("wetune-settings.json") }
        GroupRow("Load settings from a file", chevron = false, last = true) { importSet.launch(arrayOf("application/json")) }
    }
}

@Composable
private fun About() {
    val ctx = LocalContext.current
    val version = remember { runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "?" }
    Spacer(Modifier.height(Space.l))
    Group {
        GroupRow("Version", value = version, chevron = false)
        GroupRow("Check for updates", value = if (com.wetune.Updates.progress != null) "Downloading…" else null) { com.wetune.Updates.check(auto = false) }
        GroupRow("Star on GitHub") {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/thewecas-dev/WeTune")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        GroupRow("Instagram", value = "@thewecas", last = true) {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.instagram.com/thewecas/")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
    Note("Plays YouTube Music with your account, synced both ways. Not affiliated with Google or YouTube.")
    RecentVersions(version)
}

/** About › Recent versions: the latest releases from GitHub, the installed one marked; tap one for its changelog. */
@Composable
private fun RecentVersions(installed: String) {
    val c = WT.c
    var attempt by remember { mutableStateOf(0) }
    val list by produceState<List<com.wetune.Updates.Past>?>(null, attempt) {
        value = withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { com.wetune.Updates.recent() }.getOrNull() } ?: emptyList()
    }
    var open by remember { mutableStateOf(installed) }
    Caption("Recent versions")
    val l = list
    when {
        l == null -> Note("Loading…")
        l.isEmpty() -> Group { GroupRow("Couldn't load the versions", value = "Try again", chevron = false, last = true) { attempt++ } }
        else -> Group {
            l.forEachIndexed { i, v ->
                val here = v.version == installed
                val date = runCatching { java.time.LocalDate.parse(v.date).format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy")) }.getOrDefault(v.date)
                GroupRow("WeTune ${v.version}", value = if (here) "Installed · $date" else date, chevron = false, last = i == l.lastIndex && open != v.version) {
                    open = if (open == v.version) "" else v.version
                }
                // the changelog under its row (clear of the row's divider), inset to the row's text; it unfolds and folds
                androidx.compose.animation.AnimatedVisibility(
                    open == v.version,
                    enter = androidx.compose.animation.expandVertically(Motion.fold()) + androidx.compose.animation.fadeIn(Motion.small()),
                    exit = androidx.compose.animation.shrinkVertically(Motion.fold()) + androidx.compose.animation.fadeOut(Motion.small()),
                ) {
                    Column(Modifier.padding(start = Space.l, end = Space.l, top = Space.m, bottom = Space.l)) {
                        if (v.notes.isBlank()) Txt("No notes for this version.", Type.sub, color = c.onSecondary) else ReleaseNotes(v.notes, scroll = false)
                    }
                }
            }
        }
    }
}

/** A switch row: a tap anywhere on it flips the switch. */
@Composable
private fun ToggleRow(title: String, on: Boolean, last: Boolean = false, onChange: (Boolean) -> Unit) =
    GroupRow(title, chevron = false, last = last, trailing = { Spacer(Modifier.size(Space.s)); Toggle(on, title, onChange) }) { onChange(!on) }

