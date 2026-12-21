package com.wetune.ui2.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wetune.sources.Track
import com.wetune.ui2.*

/** The mini player fills the room its neighbours leave, up to this, its row centred: wider it looked lost on a tablet (2026-12-17, the user). */
internal val MINI_MAX = 480.dp

/** Blocks board · 6 Player pieces and the Feedback nudge. Glass pieces take the page's [Backdrop]. */
internal object PlayerDims {
    val PLAY = 64.dp // the round Play in the glass controls
    val ROOM_ART = 48.dp
    val NUDGE_H = 40.dp
    val AVATAR = 56.dp
    val AVATAR_BIG = 88.dp
}

/** The lyric line (redesign, refs 22 and 27; the user, 2026-12-11: "a bit smaller"): 25 sp bold, the one lyric style. Colour and brightness change, the size never does. */
val LyricStyle = Type2.title.copy(fontSize = 25.sp, lineHeight = 31.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)

enum class LyricState { Past, Now, Upcoming, Pressed }

@Composable
fun LyricLine(text: String, state: LyricState, accent: Color, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val c = T2.c
    val ink = when (state) {
        LyricState.Past -> c.text2.copy(alpha = 0.3f)
        LyricState.Now -> accent
        LyricState.Upcoming -> c.text3
        LyricState.Pressed -> c.text2
    }
    val source = remember { MutableInteractionSource() }
    BasicText(text, modifier.tap(source, "Seek here", true, onClick = onClick), style = LyricStyle.copy(color = ink))
}

/** [on]: the setting is on (the dot). [open]: the tool has its panel open in the tray (a selected background, no dot). */
class Tool(val ic: Ic2, val label: String, val on: Boolean, val open: Boolean = false, val onClick: () -> Unit)

/**
 * Home's "Continue where you left off" (2026-12-11, the user: Moments took the hero, this is a small strip under it):
 * the song's cover (16:9 whole for a video), what it's doing ([heroLabel]), its title, and Play; a tap opens Now Playing.
 */
@Composable
fun ContinueStrip(t: Track, playing: Boolean?, accent: Color, modifier: Modifier = Modifier, onPlay: () -> Unit, onOpen: () -> Unit) {
    val c = T2.c
    val shape = Shape2.rounded(Shape2.card(LocalScreenCorner.current, Space2.row))
    val art = Space2.xxl
    val video = remember(t.art) { com.wetune.youtube.isVideoArt(t.art) }
    Row(
        modifier.padding(horizontal = Space2.gutter).fillMaxWidth().height(Space2.row).frostButton(shape)
            .tap(remember { MutableInteractionSource() }, "Open Now Playing", true, onClick = onOpen).padding(horizontal = Space2.s),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space2.m),
    ) {
        ArtImage(t.art, Modifier.height(art).width(if (video) art * 16 / 9 else art), Shape2.cover(art), size = if (video) null else art)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space2.xs)) {
                val (ic, label, ink) = heroLabel(playing, accent, c.text2)
                Icon2(ic, ink, Ctl.TINY)
                BasicText(if (playing == null && narrowScreen()) "Continue" else label, style = Type2.caption.copy(color = ink), maxLines = 1, overflow = TextOverflow.Ellipsis) // the whole line is too long for a narrow strip
            }
            BasicText(t.title, style = Type2.row.copy(color = c.text), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        PlayCircle(playing == true, size = Space2.touch - Space2.s, onClick = onPlay)
    }
}

/** The hero's label: what the song is doing. Pure, so it's tested. */
fun heroLabel(playing: Boolean?, accent: Color, quiet: Color): Triple<Ic2, String, Color> = when (playing) {
    true -> Triple(Icons2.Playing, "Playing now", accent)
    false -> Triple(Icons2.Pause, "Paused", quiet)
    null -> Triple(Icons2.History, "Continue where you left off", quiet)
}

enum class SyncState { Synced, Syncing, Off }

/**
 * The You sheet's header: avatar, name, and the sync line (account and sync at a glance). [centred] (redesign, ref 25):
 * a big round avatar over the name in Hero and the sync line, all centred.
 */
@Composable
fun YouHeader(avatar: String?, name: String, sync: SyncState, detail: String, modifier: Modifier = Modifier, centred: Boolean = false) {
    val c = T2.c
    val dim = Modifier.graphicsLayer { alpha = if (sync == SyncState.Off) Alpha2.PRESSED_ICON else 1f }
    @Composable fun SyncRow() = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space2.xs)) {
        if (sync == SyncState.Syncing) Spinner(c.text2, Ctl.TINY)
        else Icon2(if (sync == SyncState.Synced) Icons2.Synced else Icons2.SyncPending, c.text2, Ctl.TINY)
        BasicText(detail, style = Type2.secondary.copy(color = c.text2), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (centred) Column(modifier.fillMaxWidth().padding(horizontal = Space2.l), horizontalAlignment = Alignment.CenterHorizontally) {
        ArtImage(avatar, Modifier.size(PlayerDims.AVATAR_BIG).then(dim), PlayerDims.AVATAR_BIG / 2)
        Spacer(Modifier.height(Space2.m))
        BasicText(name, style = Type2.hero.copy(color = c.text), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(Space2.xs))
        SyncRow()
    } else Row(modifier.fillMaxWidth().padding(horizontal = Space2.l), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space2.gutter)) {
        ArtImage(avatar, Modifier.size(PlayerDims.AVATAR).then(dim), PlayerDims.AVATAR / 2)
        Column(Modifier.weight(1f)) {
            BasicText(name, style = Type2.title.copy(color = c.text), maxLines = 1, overflow = TextOverflow.Ellipsis)
            SyncRow()
        }
    }
}
