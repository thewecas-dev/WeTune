package com.wetune.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import com.wetune.Playback
import com.wetune.sources.Card
import com.wetune.sources.Track
import com.wetune.youtube.Section
import com.wetune.youtube.YouTube

// Home's card layout (Look in Home.kt picks which one a section gets). Sizes follow the design boards, 1px = 1dp.

// a song tapped on Home plays with its radio, as YouTube Music does (not the shelf's mixed songs)
@Suppress("UNUSED_PARAMETER")
private fun playIn(s: Section, from: String, t: Track) = Playback.startRadio(t)
private fun open(c: Card) = Nav.open(Route.Collection(c))

// no counts: "Alok Behera • 829K views" shows as "Alok Behera"
private val COUNT = Regex("""\d.*\b(views?|plays?|subscribers?|listeners?|monthly)\b|^\d+ (min|sec)\b""", RegexOption.IGNORE_CASE)
internal fun clean(s: String) = s.split(" • ").filterNot { COUNT.containsMatchIn(it.trim()) }.joinToString(" • ")
private val Card.line get() = clean(subtitle)
private val Track.by get() = clean(artist)

/** Album carousel: 140dp covers with title and who it's by; [s]'s songs (if any) after its albums / playlists. */
@Composable
internal fun AlbumCarousel(s: Section, from: String) {
    LazyRow(contentPadding = PaddingValues(horizontal = Space.l), horizontalArrangement = Arrangement.spacedBy(Space.m)) {
        items(s.cards, key = { it.browseId }, contentType = { "tile" }) { c ->
            Tile140(c.art, c.title, c.line, round = isArtist(c)) { open(c) }
        }
        items(s.tracks, key = { "t" + it.id }, contentType = { "tile" }) { t ->
            Tile140(t.art, t.title, t.by, round = false, onLong = { TrackMenu.show(t) }) { playIn(s, from, t) }
        }
    }
}

@Composable
private fun Tile140(art: String?, title: String, sub: String, round: Boolean, onLong: (() -> Unit)? = null, onClick: () -> Unit) =
    Column(Modifier.width(140.dp).press(title, onLongClick = onLong, onClick = onClick)) {
        Artwork(art, 140.dp, 140.dp, if (round) CircleShape else Radius.Container)
        Spacer(Modifier.height(Space.s))
        Txt(title, Type.button)
        Spacer(Modifier.height(Space.xs))
        Txt(sub, Type.sub, color = WT.c.onSecondary)
    }

// ---- Moods (board direction D, "Right now + mood row") ------------------------------------------------------------

private val MOOD_CARD = 200.dp
private val MOOD_COVER = 72.dp
private val MOOD_FAN = 56.dp // each cover's step: they overlap by 16 dp

/**
 * Moods: one 200 dp card for the mood that suits the time of day ([suggested]), coloured by its covers, then a row of
 * 56 dp tiles for the others, each with a dot in its covers' colour once its feed is in. A picked mood turns the card
 * into its header at the same size (with All to go back) and the row stays to switch; in landscape the row sits beside.
 */
@Composable
internal fun MoodSection(suggested: YouTube.Chip?, pick: (YouTube.Chip?) -> Unit) {
    val chip = HomeFeed.chip
    val chips = HomeFeed.chips
    val tiles = if (chip == null) chips.filter { it != suggested } else chips
    val wide = com.wetune.ui.player.isWide()
    Column {
        SectionHeader("Moods")
        if (wide) Row(Modifier.padding(horizontal = Space.l), horizontalArrangement = Arrangement.spacedBy(Space.l)) {
            MoodCard(chip ?: suggested, chip != null, pick, Modifier.weight(1f))
            MoodTiles(tiles, chip, chips.isEmpty(), 3, PaddingValues(0.dp), pick, Modifier.weight(1f).height(MOOD_CARD))
        } else Column(verticalArrangement = Arrangement.spacedBy(Space.m)) {
            MoodCard(chip ?: suggested, chip != null, pick, Modifier.padding(horizontal = Space.l).fillMaxWidth())
            MoodTiles(tiles, chip, chips.isEmpty(), 1, PaddingValues(horizontal = Space.l), pick, Modifier.height(Rows.one))
        }
    }
}

/** A mood's colour: the liveliest of its first cover's sampled colours; null until known. */
@Composable
private fun moodTone(art: String?): Color? = com.wetune.ui.player.coverColors(art)?.maxByOrNull { c ->
    FloatArray(3).also { android.graphics.Color.colorToHSV(c.toArgb(), it) }.let { it[1] * it[2] }
}

/** The card: [m]'s name, a few of its covers and the artists it plays, on its covers' colour (grey until they're in). [header]: [m] is picked. */
@Composable
private fun MoodCard(m: YouTube.Chip?, header: Boolean, pick: (YouTube.Chip?) -> Unit, modifier: Modifier) {
    val c = WT.c
    val n = if (LocalConfiguration.current.screenWidthDp < 400) 2 else 3 // at 360 dp the covers fan 2
    val covers = m?.let { HomeFeed.moodCovers(it, n) }.orEmpty()
    val tone = moodTone(covers.firstOrNull())
    // darkened just enough for white text (as Now Playing's veil does)
    val bg by animateColorAsState(tone?.let { com.wetune.ui.player.veilFor(listOf(it), true).compositeOver(it) } ?: glassFill(), tween(Motion.GLOW), label = "mood")
    val ink by animateColorAsState(if (tone != null) Color.White else c.on, tween(Motion.GLOW), label = "moodInk")
    val sub = ink.copy(alpha = 0.8f)
    val fanW = MOOD_COVER + MOOD_FAN * (n - 1)
    Box(
        modifier.height(MOOD_CARD).clip(Radius.Container).background(bg)
            .then(if (!header && m != null) Modifier.press("Open ${m.title}", shape = Radius.Container) { pick(m) } else Modifier)
            .padding(Space.xl),
    ) {
        Column(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(end = if (header) 88.dp else 0.dp), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            Txt(if (header) "Mood" else "Right now · ${dayPart()}", Type.sub, color = sub)
            Txt(m?.title.orEmpty(), Type.largeTitle, Modifier.shrinkToFit(), color = ink)
        }
        val artists = m?.let { HomeFeed.moodArtists(it) }.orEmpty()
        if (artists.isNotEmpty()) Txt(artists, Type.body, Modifier.align(Alignment.BottomStart).padding(end = fanW + Space.m), color = sub, lines = 2)
        Box(Modifier.align(Alignment.BottomEnd).width(fanW).height(MOOD_COVER)) {
            repeat(n) { i -> Cover(covers.getOrNull(i), MOOD_COVER, Radius.small, Modifier.offset(x = MOOD_FAN * i)) }
        }
        if (header) Pill("All", false, ic = Icons.Close, modifier = Modifier.align(Alignment.TopEnd).offset(x = Space.s, y = -Space.s)) { pick(null) }
    }
}

/** The other moods as 56 dp tiles in [rows] rows that scroll sideways; [chip] (picked) filled; [waiting]: moods not known yet. */
@Composable
private fun MoodTiles(tiles: List<YouTube.Chip>, chip: YouTube.Chip?, waiting: Boolean, rows: Int, pad: PaddingValues, pick: (YouTube.Chip?) -> Unit, modifier: Modifier) {
    LazyHorizontalGrid(
        GridCells.Fixed(rows), modifier, contentPadding = pad,
        horizontalArrangement = Arrangement.spacedBy(Space.s), verticalArrangement = Arrangement.spacedBy(Space.s),
    ) {
        if (waiting) items(5) { Box(Modifier.width(112.dp).height(Rows.one).shimmer(Radius.control)) }
        else items(tiles, key = { it.title }) { m -> MoodTile(m, m == chip) { pick(m) } }
    }
}

@Composable
private fun MoodTile(m: YouTube.Chip, on: Boolean, onClick: () -> Unit) {
    val c = WT.c
    val dot by animateColorAsState(moodTone(HomeFeed.moodArt(m)) ?: c.surfaceHigh, tween(Motion.GLOW), label = "dot")
    val shape = Radius.Control // a chip: 14 (22 on 56 dp would read as a capsule)
    Row(
        Modifier.height(Rows.one).then(if (on) Modifier.clip(shape).background(c.primary) else Modifier.glass(shape))
            .press(m.title, shape = shape, onClick = onClick).padding(horizontal = Space.l),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s),
    ) {
        Box(Modifier.size(16.dp).clip(CircleShape).background(dot))
        Txt(m.title, Type.row, color = if (on) c.onPrimary else c.on)
    }
}
