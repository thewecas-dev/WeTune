package com.wetune.ui2.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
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
 * the song's cover (16:9 whole for a video), what it's doing ([heroLabel]; restored: where it stopped, [stoppedAt]), its
 * title, who it's by, and Play; a tap opens Now Playing. No outline (2026-12-24, the user). It leads the Continue area (2026-12-24,
 * the user: "give it some emphasis"): taller than the cells with a 64 cover, the title a step up, "Stopped at" in the cover's
 * accent, the plain fill (the cells take half), and a thin line along its bottom edge for how far the song got ([stoppedFraction]).
 */
@Composable
fun ContinueStrip(t: Track, playing: Boolean?, accent: Color, modifier: Modifier = Modifier, at: Long = 0, length: Long = 0, onPlay: () -> Unit, onOpen: () -> Unit) {
    val c = T2.c
    val h = Space2.row + Space2.gutter
    val shape = Shape2.rounded(Shape2.card(LocalScreenCorner.current, h))
    val art = Space2.row
    val video = remember(t.art) { com.wetune.youtube.isVideoArt(t.art) }
    val got = if (playing == null) stoppedFraction(at, length) else null
    Row(
        modifier.padding(horizontal = Space2.gutter).fillMaxWidth().height(h).clip(shape).background(c.fill)
            .drawWithContent {
                drawContent()
                got?.let { f -> // the track, then how far it got, flush with the bottom edge (the clip rounds its ends with the corners)
                    val line = PROGRESS_LINE.toPx(); val y = size.height - line
                    drawRect(c.separator, androidx.compose.ui.geometry.Offset(0f, y), androidx.compose.ui.geometry.Size(size.width, line))
                    drawRect(accent, androidx.compose.ui.geometry.Offset(0f, y), androidx.compose.ui.geometry.Size(size.width * f, line))
                }
            }
            .tap(remember { MutableInteractionSource() }, "Open Now Playing", true, onClick = onOpen)
            // each end sits as far from its side as from the top and bottom; the line's room is always kept, so nothing shifts when it goes
            .padding(start = (h - PROGRESS_LINE - art) / 2, end = (h - PROGRESS_LINE - Ctl.CIRCLE) / 2, bottom = PROGRESS_LINE),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space2.m),
    ) {
        ArtImage(t.art, Modifier.height(art).width(if (video) art * 16 / 9 else art), Shape2.cover(art), size = if (video) null else art)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space2.xs)) {
                val (ic, label, ink) = heroLabel(playing, accent, c.text2)
                Icon2(ic, ink, Ctl.TINY)
                val text = (if (playing == null) stoppedAt(at, length) else null) ?: if (playing == null && narrowScreen()) "Continue" else label // the whole line is too long for a narrow strip
                BasicText(text, style = Type2.caption.copy(color = ink), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            BasicText(t.title, style = Type2.title.copy(color = c.text), maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicText(com.wetune.ui2.lineOf(t), style = Type2.secondary.copy(color = c.text2), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        PlayCircle(playing == true, size = Ctl.CIRCLE, onClick = onPlay) // the house size, as the shelves' and pages' Play
    }
}

/** "Stopped at 2:14 of 4:05" (no length known: "Stopped at 2:14"); null at the very start, where there's nothing to say. Pure, so it's tested. */
fun stoppedAt(at: Long, length: Long): String? = when {
    at < 1000 -> null
    length > 0 -> "Stopped at ${clock(at)} of ${clock(length)}"
    else -> "Stopped at ${clock(at)}"
}

/** How far the stopped song got (0..1) for the strip's bottom line; null when there's nothing to draw (no length, or at the start). Pure, so it's tested. */
fun stoppedFraction(at: Long, length: Long): Float? = if (length <= 0 || at < 1000) null else (at.toFloat() / length).coerceIn(0f, 1f)
private val PROGRESS_LINE = 2.dp

/** The hero's label: what the song is doing. Pure, so it's tested. */
fun heroLabel(playing: Boolean?, accent: Color, quiet: Color): Triple<Ic2, String, Color> = when (playing) {
    true -> Triple(Icons2.Playing, "Playing now", accent)
    false -> Triple(Icons2.Pause, "Paused", quiet)
    null -> Triple(Icons2.Seek, "Continue where you left off", accent) // the strip's lead line, in the cover's accent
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
