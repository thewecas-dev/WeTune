package com.wetune.ui2.np

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.foundation.background
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import com.wetune.AudioInfo
import com.wetune.Playback
import com.wetune.Resolver
import com.wetune.Settings
import com.wetune.sources.Track
import com.wetune.ui2.*
import com.wetune.ui2.kit.*
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * The audio room (board AUA), one [tab] at a time under the segmented track. Overview: the volume line, Output, Quality,
 * Normalize, Other versions and the playing-now facts. Source: what is playing in detail (source, stream, every fact,
 * the match), with Quality and Other versions. Pipeline: the signal path stage by stage. Output, Quality and Other
 * versions open sheets.
 */
@Composable
internal fun AudioRoom(t: Track, tab: Room2.AudioTab, padTop: Dp, padBottom: Dp, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val sheets = LocalSheets.current
    val scroll = rememberScrollState()
    val tick by produceState(0) { while (true) { delay(1000); value++ } } // the stream facts and outputs change as it plays
    Column(modifier.fillMaxSize().verticalScroll(scroll).padding(top = padTop, bottom = padBottom)) {
        tick
        val quality = @Composable { SettingValueRow(Icons2.Quality, "Quality", qualityLine(currentQuality(ctx))) { sheets?.show { QualitySheet() } } }
        val versions = @Composable { if (t.source == "yt") SettingValueRow(Icons2.Versions, "Other versions", versionName(t)) { sheets?.show { VersionsSheet(t) } } }
        when (tab) {
            Room2.AudioTab.Overview -> {
                Volume(Modifier.padding(horizontal = Space2.gutter, vertical = Space2.s))
                val (outName, outKind) = output(ctx)
                SettingValueRow(if (outKind in HEADSETS) Icons2.Headphones else Icons2.Phone, "Output", outName) { sheets?.show { OutputSheet() } }
                quality()
                EqualizerRow()
                SettingSwitchRow(Icons2.Volume, "Normalize volume", Settings.normalize, sub = "Every song at the same loudness") { Settings.normalize = it }
                // the same setting as Settings › Playback (start_at_best_part; PlaybackService seeks a new song to it)
                SettingSwitchRow(Icons2.BestPart, "Start from best part", Settings.startAtBestPart, sub = "New songs start where people replay most") { Settings.startAtBestPart = it }
                versions()
                Caption("Playing now")
                Facts(streamFacts().take(3), Modifier.padding(horizontal = Space2.gutter))
            }
            Room2.AudioTab.Source -> {
                NowCard(t, Modifier.padding(horizontal = Space2.gutter, vertical = Space2.s))
                quality()
                versions()
            }
            Room2.AudioTab.Pipeline -> {
                Pipeline(t, ctx, Modifier.padding(horizontal = Space2.gutter, vertical = Space2.s))
                SettingValueRow(Icons2.Audio, "Copy audio log", "For reporting choppy sound") { copyAudioLog(ctx) }
            }
        }
    }
}

/** Overview's playing-now facts: up to three small frosted tiles in a row (board AUA: codec, bitrate, rate). */
@Composable
private fun Facts(facts: List<Pair<String, String>>, modifier: Modifier) = BoxWithConstraints(modifier.fillMaxWidth()) {
    val c = T2.c
    // "SAMPLE RATE" whole, else two to a row (2026-12-17, narrow screens)
    val cols = if (maxWidth.value >= BarGeometry.WIDE || (maxWidth.value - 2 * Space2.s.value) / 3 - 2 * Space2.m.value >= FACT * LocalDensity.current.fontScale) 3 else 2
    Column(verticalArrangement = Arrangement.spacedBy(Space2.s)) {
        facts.chunked(cols).forEach { line ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space2.s)) {
                line.forEach { (k, v) ->
                    Column(Modifier.weight(1f).background(c.fill, Shape2.rounded(Space2.gutter)).padding(Space2.m), verticalArrangement = Arrangement.spacedBy(Space2.xs)) {
                        BasicText(k.uppercase(), style = Type2.caption.copy(color = c.text3), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        BasicText(v, style = Type2.row.copy(color = c.text), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (facts.size > cols) repeat(cols - line.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

private const val FACT = 77f // "SAMPLE RATE" at font scale 1

@Composable
private fun Caption(text: String) =
    BasicText(text.uppercase(), Modifier.padding(start = Space2.gutter, end = Space2.gutter, top = Space2.l, bottom = Space2.xs), style = Type2.caption.copy(color = T2.c.text3))

/** The phone's music volume on the volume line; follows the volume keys too. */
@Composable
private fun Volume(modifier: Modifier) {
    val ctx = LocalContext.current
    val am = remember { ctx.getSystemService(AudioManager::class.java) }
    val max = remember { am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var vol by remember { mutableIntStateOf(am.getStreamVolume(AudioManager.STREAM_MUSIC)) }
    DisposableEffect(Unit) {
        val r = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { vol = am.getStreamVolume(AudioManager.STREAM_MUSIC) } }
        val filter = IntentFilter("android.media.VOLUME_CHANGED_ACTION")
        if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(r, filter, Context.RECEIVER_NOT_EXPORTED) else ctx.registerReceiver(r, filter)
        onDispose { ctx.unregisterReceiver(r) }
    }
    VolumeLine(vol.toFloat() / max, modifier) { f ->
        val v = (f * max).roundToInt().coerceIn(0, max)
        vol = v
        am.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0)
    }
}

/** A frosted card in the room: the fill at the card corner. */
@Composable
private fun cardShape() = Shape2.rounded(Shape2.card(LocalScreenCorner.current))

/**
 * What's playing, in detail (1.4.0's All tab): the source and the stream with its quality pill, then the stream's facts
 * two to a row (unknown ones left out), and what a YouTube song was matched to.
 */
@Composable
private fun NowCard(t: Track, modifier: Modifier) {
    val c = T2.c
    val label = AudioInfo.label
    Column(modifier.fillMaxWidth().background(c.fill, cardShape()).padding(Space2.gutter), verticalArrangement = Arrangement.spacedBy(Space2.s)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space2.s)) {
            Column(Modifier.weight(1f)) {
                BasicText(sourceName(t), style = Type2.row.copy(color = c.text), maxLines = 1, overflow = TextOverflow.Ellipsis)
                BasicText(label ?: "Loading…", style = Type2.secondary.copy(color = subInk()), maxLines = if (narrowScreen()) 2 else 1, overflow = TextOverflow.Ellipsis)
            }
            if (label != null) QualityPill(NpBits.qualityBadge(label))
        }
        streamFacts().chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth()) {
                pair.forEach { (k, v) ->
                    Column(Modifier.weight(1f)) {
                        BasicText(k.uppercase(), style = Type2.caption.copy(color = c.text3), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        BasicText(v, style = Type2.row.copy(color = c.text), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        AudioInfo.match?.let { BasicText("Matched: $it", style = Type2.secondary.copy(color = c.text2), maxLines = 2) }
    }
}

/** The stream's facts as (name, value), unknown ones left out. */
private fun streamFacts(): List<Pair<String, String>> {
    val hifi = AudioInfo.hifiNow
    return listOfNotNull(
        AudioInfo.codecName?.let { "Codec" to it },
        AudioInfo.kbps?.let { "Bitrate" to "$it kbps" },
        (hifi?.third?.takeIf { it > 0 } ?: AudioInfo.sampleRate.takeIf { it > 0 })?.let { "Sample rate" to "${AudioInfo.formatKhz(it)} kHz" },
        hifi?.second?.takeIf { it > 0 }?.let { "Bit depth" to "$it-bit" },
        AudioInfo.channels.takeIf { it > 0 }?.let { "Channels" to when (it) { 1 -> "Mono"; 2 -> "Stereo"; else -> "$it" } },
        AudioInfo.container?.let { "Container" to it },
        AudioInfo.contentBytes().takeIf { it > 0 }?.let { "Size" to "%.1f MB".format(it / 1_048_576f) },
        "Loudness" to loudness(),
    )
}

private fun loudness() = when { !Settings.normalize -> "Off"; AudioInfo.gainDb < -0.05f -> "−%.1f dB".format(-AudioInfo.gainDb); else -> "As is" }

private fun sourceName(t: Track): String {
    val playing = if (t.source == "yt") Resolver.playingChoice(t.ref, AudioInfo.url) else null
    return when {
        t.source == "local" -> "This phone"
        t.source == "subsonic" -> "Your server"
        t.source == "saavn" -> "JioSaavn"
        playing == null || playing == "yt" -> "YouTube Music"
        playing.startsWith("saavn|") -> "JioSaavn"
        else -> Resolver.copyName(t.ref)?.substringAfter(" · ") ?: "Add-on"
    }
}

/**
 * The signal path stage by stage (1.4.0's Pipeline tab): Source → Stream → Decoder → Processing → Output → Device, each a
 * row in one frosted card with a dot on the line joining them. Read every second with the room's tick.
 */
@Composable
private fun Pipeline(t: Track, ctx: Context, modifier: Modifier) {
    val c = T2.c
    val host = AudioInfo.url?.let { runCatching { android.net.Uri.parse(it).host }.getOrNull() }
    val ahead = ((Playback.buffered() - Playback.position()) / 1000).coerceAtLeast(0)
    val dec = AudioInfo.decoder
    val stages = listOf(
        Triple("Source", sourceName(t), listOfNotNull(host?.takeIf { t.source != "local" }, AudioInfo.container ?: AudioInfo.mime).joinToString(" · ").ifBlank { null }),
        Triple(
            "Stream", AudioInfo.kbps?.let { "$it kbps" } ?: "Waiting for audio…",
            listOfNotNull("$ahead s buffered ahead", AudioInfo.bandwidthKbps.takeIf { it > 0 }?.let { "network ≈ %.1f Mbps".format(it / 1000f) }).joinToString(" · "),
        ),
        Triple(
            "Decoder", listOfNotNull(AudioInfo.codecName, dec?.let { if (it.startsWith("c2.android") || it.startsWith("OMX.google")) "software" else "hardware" }).joinToString(" · ").ifBlank { "Starting…" },
            listOfNotNull(dec, AudioInfo.decoderInitMs.takeIf { it > 0 }?.let { "ready in $it ms" }).joinToString(" · ").ifBlank { null },
        ),
        Triple(
            "Processing",
            when { !Settings.normalize -> "Loudness as recorded"; AudioInfo.gainDb < -0.05f -> "Loudness −%.1f dB".format(-AudioInfo.gainDb); else -> "Loudness unchanged" },
            listOfNotNull(com.wetune.EqState.now().takeIf { it.on }?.let { "equalizer: ${it.name}" }, if (Settings.skipSilence) "skipping silence" else null, Playback.speed().takeIf { it != 1f }?.let { "speed ${it}×" }).joinToString(" · ").ifBlank { null },
        ),
        Triple(
            "Output", listOfNotNull(AudioInfo.outEncoding, AudioInfo.outRate.takeIf { it > 0 }?.let { "${AudioInfo.formatKhz(it)} kHz" }).joinToString(" · ").ifBlank { "—" },
            listOfNotNull(
                AudioInfo.outChannels.takeIf { it > 0 }?.let { if (it == 2) "stereo" else "$it ch" },
                if (AudioInfo.offload) "offloaded to the audio chip (saves battery)" else null,
                AudioInfo.outBufferBytes.takeIf { it > 0 && AudioInfo.outRate > 0 }?.let { b -> "${b * 1000L / (AudioInfo.outRate * 4L)} ms buffer" },
            ).joinToString(" · ").ifBlank { null },
        ),
        Triple("Device", outputName(ctx), (if (AudioInfo.underruns > 0) "${AudioInfo.underruns} dropouts" else "no dropouts") + if (AudioInfo.rebuffers > 0) " · ${AudioInfo.rebuffers} rebuffers" else ""),
    )
    val line = c.text.copy(alpha = 0.18f)
    val dot = c.text
    Column(
        modifier.fillMaxWidth().background(c.fill, cardShape()).padding(vertical = Space2.s)
            .drawBehind {
                // the line through the dots, from the first stage to the last
                val x = (Space2.gutter + DOT / 2).toPx()
                drawLine(line, Offset(x, (Space2.s + Space2.m + DOT / 2).toPx()), Offset(x, size.height - (Space2.s + Space2.l).toPx()), 2.dp.toPx())
            },
    ) {
        stages.forEach { (name, value, detail) ->
            Row(Modifier.fillMaxWidth().padding(horizontal = Space2.gutter, vertical = Space2.s), horizontalArrangement = Arrangement.spacedBy(Space2.m)) {
                Box(Modifier.padding(top = Space2.xs).size(DOT).background(dot, Shape2.capsule))
                Column(Modifier.weight(1f)) {
                    BasicText(name.uppercase(), style = Type2.caption.copy(color = c.text3), maxLines = 1)
                    BasicText(value, style = Type2.row.copy(color = c.text), maxLines = 2)
                    detail?.let { BasicText(it, style = Type2.secondary.copy(color = subInk()), maxLines = 3) }
                }
            }
        }
    }
}

private val DOT = 10.dp

/** [com.wetune.AudioTrace] with the settings that shape the sound, to the clipboard. The output by its kind only: its name can be a person's. */
private fun copyAudioLog(ctx: Context) {
    val head = "WeTune ${runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "?"}, ${Build.MODEL}, Android ${Build.VERSION.RELEASE}, output ${output(ctx).second ?: "speaker"}\n" +
        "skip silence ${Settings.skipSilence}, crossfade ${Settings.crossfade} s, best part ${Settings.startAtBestPart}, normalize ${Settings.normalize}, equalizer ${com.wetune.EqState.now().let { if (it.on) it.gains else "off" }}, ${AudioInfo.label}, ${AudioInfo.underruns} dropouts, ${AudioInfo.rebuffers} rebuffers\n"
    ctx.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("WeTune audio log", head + com.wetune.AudioTrace.text()))
    com.wetune.toast("Audio log copied")
}

// ---- outputs (the old Audio panel's rules, kept private there) ----

private fun kindOf(d: AudioDeviceInfo): String? = when (d.type) {
    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Speaker"
    AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Wired"
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, 26 /* BLE headset */, 27 /* BLE speaker */ -> "Bluetooth"
    AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_ACCESSORY -> "USB"
    AudioDeviceInfo.TYPE_HDMI -> "HDMI"
    AudioDeviceInfo.TYPE_LINE_ANALOG, AudioDeviceInfo.TYPE_LINE_DIGITAL -> "Line out"
    else -> null
}

private fun deviceName(d: AudioDeviceInfo, kind: String): String = when (kind) {
    "Speaker" -> "This phone"
    "Wired" -> "Wired headphones"
    else -> d.productName?.toString()?.takeIf { it.isNotBlank() && it != Build.MODEL } ?: kind
}

private fun outputs(am: AudioManager): List<Pair<AudioDeviceInfo, String>> =
    am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).mapNotNull { d -> kindOf(d)?.let { d to it } }.distinctBy { (d, k) -> k + deviceName(d, k) }

private fun activeOutput(list: List<Pair<AudioDeviceInfo, String>>): AudioDeviceInfo? =
    list.firstOrNull { it.first.id == Playback.outputId }?.first
        ?: listOf("Bluetooth", "USB", "Wired", "HDMI", "Line out", "Speaker").firstNotNullOfOrNull { k -> list.firstOrNull { it.second == k }?.first }

/** The output playing now: its name and kind (null kind: this phone). */
private fun output(ctx: Context): Pair<String, String?> {
    val list = outputs(ctx.getSystemService(AudioManager::class.java))
    val d = activeOutput(list) ?: return "This phone" to null
    val kind = list.first { it.first.id == d.id }.second
    return deviceName(d, kind) to kind
}

private fun outputName(ctx: Context): String = output(ctx).first

/** Outputs worn on the head: the row shows headphones, not the phone. */
private val HEADSETS = setOf("Bluetooth", "Wired")

/** Every connected output; tapping one plays through it. "More outputs" opens Android's own picker (casting). */
@Composable
private fun SheetScope.OutputSheet() {
    val ctx = LocalContext.current
    val am = remember { ctx.getSystemService(AudioManager::class.java) }
    var list by remember { mutableStateOf(outputs(am)) }
    DisposableEffect(Unit) {
        val cb = object : android.media.AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) { list = outputs(am) }
            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>?) { list = outputs(am) }
        }
        am.registerAudioDeviceCallback(cb, null)
        onDispose { am.unregisterAudioDeviceCallback(cb) }
    }
    val active = activeOutput(list)
    SheetTitle("Play on", Icons2.Headphones)
    SheetRows { SheetGroup {
    list.forEach { (d, kind) ->
        val on = d.id == active?.id
        ChoiceRow(deviceName(d, kind), kind, on) { Playback.setOutput(if (Playback.outputId < 0 && on) -1 else d.id); close() }
    }
    MenuRow2(Icons2.Cast, "More outputs…", "Including casting") {
        val panel = Intent("com.android.settings.panel.action.MEDIA_OUTPUT").putExtra("com.android.settings.panel.extra.PACKAGE_NAME", ctx.packageName)
        runCatching { if (Build.VERSION.SDK_INT >= 29) ctx.startActivity(panel.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) else error("old") }
            .recoverCatching { ctx.startActivity(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        close()
    }
    } }
}

// ---- quality (Settings max_wifi / max_mobile) ----

private val QUALITIES = listOf("data" to "Data saver", "high" to "High", "max" to "Max", "lossless" to "Lossless")
private val QUALITY_SUBS = mapOf("data" to "About 70 kbps", "high" to "Best YouTube, about 160 kbps", "max" to "JioSaavn 320 kbps when found", "lossless" to "FLAC from your add-ons when found")

private fun qualityName(k: String) = QUALITIES.firstOrNull { it.first == k }?.second ?: k

/** The Quality row: the setting phrased as a ceiling, and the stream actually playing (the same kbps as the signal line). */
private fun qualityLine(k: String): String = "Up to ${qualityName(k)}" + (AudioInfo.kbps?.let { " · playing $it kbps" } ?: "")

private fun onWifi(ctx: Context): Boolean {
    val cm = ctx.getSystemService(android.net.ConnectivityManager::class.java) ?: return false
    val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
    return caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET)
}

/** The quality for the network the phone is on now. */
private fun currentQuality(ctx: Context) = if (onWifi(ctx)) Settings.maxWifi else Settings.maxMobile

@Composable
private fun SheetScope.QualitySheet() {
    SheetTitle("Quality", Icons2.Quality)
    SheetRows {
    SheetSection("On Wi-Fi")
    SheetGroup {
    QUALITIES.forEach { (k, name) -> ChoiceRow(name, QUALITY_SUBS[k], Settings.maxWifi == k) { Settings.maxWifi = k } }
    }
    SheetSection("On mobile data")
    SheetGroup {
    QUALITIES.forEach { (k, name) -> ChoiceRow(name, QUALITY_SUBS[k], Settings.maxMobile == k) { Settings.maxMobile = k } }
    }
    }
}

// ---- other versions (Resolver) ----

private fun versionName(t: Track): String = Resolver.pin(t.ref)?.let { Resolver.copyName(t.ref) ?: "Picked" } ?: "Automatic"

/** Every version of the song found across sources; a pick sticks for this song. */
@Composable
private fun SheetScope.VersionsSheet(t: Track) {
    tintFrom(t.art)
    SheetTitle("Other versions", Icons2.Versions)
    val pinned = Resolver.pin(t.ref)
    val playing = Resolver.playingChoice(t.ref, AudioInfo.url)
    val sources = remember(t.id) { Resolver.versionSources(t) }
    val tick by produceState(0, sources) { while (sources.any { !it.future.isDone }) { delay(150); value++ }; value++ }
    tick
    val found = sources.filter { it.future.isDone }.flatMap { runCatching { it.future.get() }.getOrDefault(emptyList()) } + Resolver.original(t)
    val waiting = sources.count { !it.future.isDone }
    SheetRows { SheetGroup {
    ChoiceRow("Automatic", "Best match from your sources", pinned == null) { Playback.useVersion(t, null); close() }
    found.forEach { v ->
        val sub = "${v.source} · ${v.quality}" + if (v.choice == playing) " · playing" else ""
        ChoiceRow(v.title, sub, v.choice == pinned) { Playback.useVersion(t, v.choice); close() }
    }
    }
    if (waiting > 0) BasicText("Searching $waiting more source${if (waiting > 1) "s" else ""}…", Modifier.padding(horizontal = Space2.gutter, vertical = Space2.s), style = Type2.secondary.copy(color = T2.c.text3)) }
}

/** A choice in a sheet: name, detail, a check on the chosen one. */
@Composable
private fun ChoiceRow(title: String, sub: String?, chosen: Boolean, onClick: () -> Unit) {
    val c = T2.c
    Row2(title + if (chosen) ", chosen" else "", onClick = onClick) {
        RowText(title, sub)
        androidx.compose.foundation.layout.Box(Modifier.size(Space2.touch), contentAlignment = androidx.compose.ui.Alignment.Center) {
            if (chosen) Icon2(Icons2.Check, c.text, Ctl.SMALL)
        }
    }
}
