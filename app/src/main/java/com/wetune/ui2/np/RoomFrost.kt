package com.wetune.ui2.np

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.animation.animateColorAsState
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import com.wetune.AudioInfo
import com.wetune.Playback
import com.wetune.Settings
import com.wetune.shownAt
import com.wetune.shownLength
import com.wetune.songFraction
import com.wetune.youtube.BestPart
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import com.wetune.sources.Track
import com.wetune.ui2.*
import com.wetune.ui2.kit.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import kotlin.math.abs

/*
 * The room's few surfaces. No liquid glass: every surface with a background (the round buttons, the Like · More capsule,
 * the pills, the frosted bar and tray, the immersive pill) is the navbar's frost (Glass2): a blur of what's behind it
 * (here the room's own background, recorded once per drawn frame as [LocalRoomBackdrop]), the cover tint, the hairline.
 * Exceptions (the kit's buttons, 2026-12-11): Play is the kit's PlayCircle (primaryFill), the Like · More capsule the kit's frostButton.
 * Small panes, one blur each, redrawn only when the background draws. The white Play circle stays solid.
 */

/** The room's background (field, blur band, art) as a backdrop for the frost; null outside the room. */
internal val LocalRoomBackdrop = staticCompositionLocalOf<Backdrop?> { null }

/** The room frost's colour: the navbar's (the song's cover tint), not the field the room provides as [LocalFrostTint] (2026-12-12, the user). */
internal val LocalRoomGlassTint = staticCompositionLocalOf<(() -> Color?)?> { null }

/** The colour lying behind the resting controls at this moment, a Canvas's drift and the pages' moves with it: another every frame, so only ever read while drawing. Rows and buttons read [LocalFrostTint] as they're composed, which keeps to the cover's. */
internal val LocalRoomField = staticCompositionLocalOf<() -> Color?> { { null } }

/** The background behind the room's title and lyric line ([NpStyleLook.pillGround]), which coloured text is lifted to read on ([NpLook.reads]). */
internal val LocalRoomGround = staticCompositionLocalOf<() -> Color?> { { null } }

/** What is drawn behind the seek capsule ([NpStyleLook.pillGround]): its words' inks are judged on it. */
internal val LocalPillGround = staticCompositionLocalOf<() -> Color?> { { null } }

/** The navbar's frost behind this element, at [corner] (capsule: half its height); the plain fill outside the room. [neutral]: plain frost, no cover tint. */
internal fun Modifier.roomGlass(corner: Dp, neutral: Boolean = false, segment: () -> Pair<androidx.compose.ui.geometry.Rect, Float>? = { null }): Modifier = composed {
    val bd = LocalRoomBackdrop.current
    if (bd == null) background(T2.c.fill, Shape2.rounded(corner)) else glass(bd, corner, segment, if (neutral) NO_TINT else LocalRoomGlassTint.current)
}

private val NO_TINT: () -> Color? = { null }

/** A frosted surface at [corner] holding [content] (clipped to it). */
@Composable
internal fun Frost(corner: Dp, modifier: Modifier = Modifier, neutral: Boolean = false, content: @Composable BoxScope.() -> Unit) =
    Box(modifier.roomGlass(corner, neutral = neutral).clip(Shape2.rounded(corner)), content = content)

/** All the room wears for a song about to play ([art]): its colours, its tail ([foot]) and, last so it stays in memory, its cover ([prepareCover]). The song change then shows everything in one frame. One step at a time, at background priority. */
internal suspend fun prepareRoom(ctx: android.content.Context, art: String, foot: RoomFoot?, px: Int, mini: Int) = withContext(com.wetune.ui.CoverTone.quiet) {
    com.wetune.ui.CoverTone.foot(ctx, art)
    loadHaze(ctx, art)?.let { if (Melts.on) Melts.load(ctx, it) }
    foot?.open?.load(ctx, art)
    if (foot != null && foot.tall > 0f) CoverPages.prepareTall(ctx, art, foot, TallArt.look(art, foot.tall))
    prepareCover(ctx, art, px, mini)
}

/** A cover about to show: in memory at the mini player's size ([mini]) and, last (one link may serve both), as Now Playing draws it ([px]). */
internal suspend fun prepareCover(ctx: android.content.Context, art: String, px: Int, mini: Int) = withContext(com.wetune.ui.CoverTone.quiet) {
    for (s in listOf(mini, px)) SingletonImageLoader.get(ctx).execute(ImageRequest.Builder(ctx).data(art).decoderCoroutineContext(com.wetune.ui.CoverTone.quiet).size(s).build())
}

/** Now Playing closed ([up] false): all its next opening needs waits in memory (this song's cover at once), and the covers either side, for the mini player too. Open, the room readies them itself. */
@Composable
internal fun PrepareCovers(up: Boolean) {
    val t = Playback.current ?: return
    val ctx = LocalContext.current
    val screen = androidx.compose.ui.platform.LocalConfiguration.current
    val px = with(LocalDensity.current) { RoomGeo.coverPx(RoomShown.cover, Settings.npCover == "square", screen.screenWidthDp.dp.roundToPx(), screen.screenHeightDp.dp.roundToPx()) }
    val mini = with(LocalDensity.current) { MiniSizes.COVER.roundToPx() }
    val bg = NpLook.background(Settings.npBackground)
    val foot = RoomFoot(RoomShown.share, NpStyleLook.neutralFrost(bg), TallArt.shape, bg == NpLook.Background.Flow, bg == NpLook.Background.Melt).takeIf { NpLook.footed(Settings.npCover) && screen.screenHeightDp >= screen.screenWidthDp }
    val tall = if (Settings.npCover == "square") 0f else foot?.tall ?: 1f // Edge to edge, or sideways: the faces are all that's needed ahead, whatever the frame
    val beside = Playback.beside
    val roomSong = rememberRoomSong()
    val own = roomSong(t)
    LaunchedEffect(t.id, beside, px, foot, bg, tall, up) {
        if (up) return@LaunchedEffect
        launch(com.wetune.ui.CoverTone.quiet) { own.art?.let { TallArt.face(ctx, it, tall) } } // at once: the room may be opened right after the tap
        t.art?.let { prepareCover(ctx, it, px, mini) }
        delay(PREPARE_MS)
        own.art?.let { prepareRoom(ctx, it, foot, px, mini) }
        for (x in beside) x.art?.let { prepareCover(ctx, it, px, mini) }
        val shown = beside.map(roomSong) // here: it reads the play counts, which only the main thread may
        withContext(com.wetune.ui.CoverTone.quiet) { for (x in shown) x.art?.let { TallArt.face(ctx, it, tall) } }
        if (foot != null) for (x in listOf(own) + shown) { // Apple's tall pictures, asked for before the room or the song comes
            val was = TallArt.look(x.art, foot.tall)
            TallArt.find(ctx, x)
            if (x === own && TallArt.look(x.art, foot.tall) != was) x.art?.let { prepareRoom(ctx, it, foot, px, mini) }
        }
    }
}

/** A song as the room shows it: Full width, upright, shows a video by its album's own square cover where the app knows that ([com.wetune.withAlbumArt]); every other look keeps the song's own picture. */
@Composable
internal fun rememberRoomSong(): (Track) -> Track {
    val screen = androidx.compose.ui.platform.LocalConfiguration.current
    val on = NpLook.footed(Settings.npCover) && screen.screenHeightDp >= screen.screenWidthDp
    return remember(on) { { t -> if (on && com.wetune.youtube.isVideoArt(t.art)) albumSong(t) else t } }
}
@Composable
private fun roomArt(t: Track): String? = rememberRoomSong()(t).art

private val albumSongs = android.util.LruCache<String, Track>(64) // found once: it doesn't change under the eye
private fun albumSong(t: Track): Track = albumSongs["${t.id}|${t.art}"] ?: androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation {
    com.wetune.withAlbumArt(t, sequenceOf(Playback.queue, com.wetune.Library.liked, com.wetune.Library.downloads).flatten() + com.wetune.Library.playlists.asSequence().flatMap { it.tracks } + com.wetune.PlayStats.entries().asSequence().map { it.t })
}.also { albumSongs.put("${t.id}|${t.art}", it) }
internal const val PREPARE_MS = 3_000L // the next songs are made ready well clear of this one's start, when the audio needs the phone; a song change starts over

/** A song's ink easing to the next song's; White to a colour and back is at once. */
@Composable
internal fun easeInk(to: List<Color>?, ms: Int = 180): List<Color>? = to?.mapIndexed { i, c -> key(i, to.size) { animateColorAsState(c, tween(ms), label = "ink").value } }

/** The best part on this cover's seek bar ([NpStyleLook.best]), easing from song to song. */
@Composable
private fun bestInk(art: String?, near: List<Color>, alpha: Float = 1f): Color {
    val hues = roomHues(art)
    val key = Settings.seekColor
    return easeInk(listOf(remember(hues, key, near, alpha) { NpStyleLook.best(hues, key, near, alpha) }))!!.single()
}

/** Look › Seek bar colour [key] for this cover (a blend: its stops), else the plain ink; easing from song to song. */
@Composable
private fun seekInk(art: String?, key: String): List<Color> {
    val hues = roomHues(art)
    return easeInk(remember(key, hues) { NpLook.sung(key, hues) }) ?: listOf(T2.c.text)
}

/**
 * The resting controls on the field (np4, the user's pick 2026-12-11: C3's centred stage with C2's title row): a 
 * left-aligned title (20 over a 13 artist, 2026-12-17, the user: 24 read too big; the two lines are 48, the buttons' height), the artist (a tap opens their page) under it, Like · More sharing one frosted
 * capsule at the right of the title; the seek bar with its times, and the best part (the quality pill by the title); a 76 Play between 56 Previous / Next.
 * The room capsule (Lyrics · Audio · Queue) is [RoomDock], on the open bar's line under these.
 */
@Composable
internal fun RoomControls(
    t: Track, modifier: Modifier = Modifier, openPage: (com.wetune.sources.Card) -> Unit = {}, onArtist: (() -> Unit)? = null,
    style: NpControls.Style = NpControls.Style.Centred, w: Float, // [w]: the row they get, dp
) {
    when (style) {
        NpControls.Style.Centred, NpControls.Style.Wide -> CentredControls(t, w, modifier, openPage, onArtist, wide = style == NpControls.Style.Wide)
        else -> SplitCapsuleControls(t, style, w, modifier, openPage, onArtist)
    }
}

/** The song's title colours: Look › Title colour, or the plain ink; the artist under it wears them [Accent2.softer]. */
@Composable
private fun titleInk(t: Track): List<Color> {
    val hues = roomHues(roomArt(t))
    val key = Settings.titleColor
    val ground = LocalRoomGround.current() ?: T2.c.bg
    return easeInk(remember(key, hues, ground) { NpLook.sung(key, hues)?.map { NpLook.reads(it, ground) } }) ?: listOf(T2.c.text)
}

/**
 * Capsule (ref 52) and Split (ref 53): the title and artist (Capsule left, Like · More circles at the right; Split
 * centred, More at the right), and the transport row: Capsule Prev | the seek capsule with the
 * white Play inside | Next; Split Play | the seek capsule | Like. Their bottom row is the room dock ([RoomDock]).
 * Every shape a full pill ([NpControls.pill]), independent of the screen corner (2026-12-14, the user).
 */
@Composable
private fun SplitCapsuleControls(
    t: Track, style: NpControls.Style, w: Float, modifier: Modifier, openPage: (com.wetune.sources.Card) -> Unit, onArtist: (() -> Unit)?,
) {
    val split = style == NpControls.Style.Split
    val sheets = LocalSheets.current
    val more: () -> Unit = { sheets?.show { SongSheet(t, open = openPage, sleep = true) } }
    // full pills, whatever the screen corner (2026-12-14, the user), at full size; a narrow row steps down ([NpControls.seekFit])
    val dens = LocalDensity.current
    val dur = Playback.knownDuration.takeIf { it > 0 } ?: t.durationMs // 0: not known yet
    val bar = !NpStyleLook.fills(Settings.seekStyle)
    val fit = NpControls.seekFit(style, w, dens.fontScale, with(dens) { if (bar) NpStyleLook.seekText(Type2.row.lineHeight.toDp().value) else NpStyleLook.seekText(Type2.row.lineHeight.toDp().value, Type2.caption.lineHeight.toDp().value) }, shownLength(dur, t.durationMs).let { NpControls.time(it, it.coerceAtLeast(1)) }, bar)
    val top = NpControls.titleFit(style, w)
    val rowCorner = NpControls.pill(fit.row).dp
    val sideCorner = NpControls.pill(fit.side).dp
    Column(modifier) {
        val ink = titleInk(t)
        val title = Type2.title.copy(brush = NpLook.sungBrush(ink))
        val artistSource = remember { MutableInteractionSource() }
        val artistTap = if (onArtist != null) Modifier.tap(artistSource, "Go to ${t.artist}", true, onClick = onArtist) else Modifier
        if (split) Box(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(horizontal = (top.cell + top.gap).dp), horizontalAlignment = Alignment.CenterHorizontally) {
                TitleLine(t.title, title, centre = true, badge = !top.badgeBelow)
                ArtistLine(t.artist, ink, artistTap, top.badgeBelow)
            }
            // bare: the icon alone on the field, the same 56 target (2026-12-14, the user)
            IconButton2(Icons2.More, "More for ${t.title}", Modifier.align(Alignment.CenterEnd).size(top.cell.dp), size = NpControls.ICON.dp, onClick = more)
        } else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(top.gap.dp)) {
            Column(Modifier.weight(1f)) {
                TitleLine(t.title, title, badge = !top.badgeBelow)
                ArtistLine(t.artist, ink, artistTap, top.badgeBelow)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(NpControls.BETWEEN.dp)) {
                val corner = NpControls.pill(top.cell).dp
                LikeSquare(t, top.cell.dp, corner, Ctl.SMALL)
                PressSquare(top.cell.dp, corner) { src, m -> IconButton2(Icons2.More, "More for ${t.title}", m, pressed = false, source = src, onClick = more) }
            }
        }
        Spacer(Modifier.height(Space2.l))
        Row(Modifier.fillMaxWidth().height(fit.row.dp), horizontalArrangement = Arrangement.spacedBy(fit.gap.dp), verticalAlignment = Alignment.CenterVertically) {
            if (split) PlaySquare(fit.side.dp, sideCorner, white = false)
            else B3Square(Icons2.Prev, "Previous", sideCorner, Modifier.size(fit.side.dp), icon = NpControls.ICON.dp) { Playback.prev() }
            SeekCapsule(t, rowCorner, withPlay = !split, fit, Modifier.weight(1f).fillMaxHeight())
            if (split) LikeSquare(t, fit.side.dp, sideCorner, Ctl.ICON)
            else B3Square(Icons2.Next, "Next", sideCorner, Modifier.size(fit.side.dp), icon = NpControls.ICON.dp) { Playback.next() }
        }
    }
}

/** The artist under the title, with the quality badge after it when the title's row has no room for both. */
@Composable
private fun ArtistLine(artist: String, title: List<Color>, tap: Modifier, badge: Boolean) = Row(
    Modifier.padding(top = Space2.xs).heightIn(min = if (badge) PILL else 0.dp), horizontalArrangement = Arrangement.spacedBy(Space2.s), verticalAlignment = Alignment.CenterVertically, // the badge comes later than the song: the cover over it mustn't move
) {
    BasicText(artist, Modifier.weight(1f, fill = false).then(tap), style = NpArtist.copy(brush = NpLook.sungBrush(title.map { Accent2.softer(it) })), maxLines = 1, overflow = TextOverflow.Ellipsis)
    if (badge) Badge()
}

/** Like · More sharing one B3 capsule, each [cell] wide and touched 48 tall (Centred). */
@Composable
private fun LikeMore(t: Track, cell: Dp, onMore: () -> Unit) {
    val likeSrc = remember { MutableInteractionSource() }
    val moreSrc = remember { MutableInteractionSource() }
    Row(Modifier.background(B3.fill(false), Shape2.capsule), verticalAlignment = Alignment.CenterVertically) {
        val at = Modifier.size(cell, NpControls.SMALL.dp)
        val touch = Modifier.requiredSize(Space2.touch)
        Box(at.b3Press(likeSrc), contentAlignment = Alignment.Center) { LikeButton(t, touch, source = likeSrc) }
        Box(at.b3Press(moreSrc), contentAlignment = Alignment.Center) { IconButton2(Icons2.More, "More for ${t.title}", touch, source = moreSrc, onClick = onMore) }
    }
}

/** Like as a B3 square ([size], [corner]): the heart, Liked-red when liked. */
@Composable
private fun LikeSquare(t: Track, size: Dp, corner: Dp, icon: Dp) =
    PressSquare(size, corner) { src, m -> LikeButton(t, m, pressed = false, source = src, size = icon) }

/** A B3 pill round a bare button: the pill shows the press, not the icon; the button's touch is the pill's, at least 48 (its middle the pill's). */
@Composable
private fun PressSquare(size: Dp, corner: Dp, button: @Composable (MutableInteractionSource, Modifier) -> Unit) {
    val src = remember { MutableInteractionSource() }
    val s = pressScale(pressedOf(src, null)) // the press scales the pill, as [B3Square]'s
    Box(Modifier.size(size).graphicsLayer { scaleX = s; scaleY = s }.background(B3.fill(pressedOf(src, null)), Shape2.rounded(corner)), contentAlignment = Alignment.Center) {
        button(src, Modifier.requiredSize(maxOf(size, Space2.touch)))
    }
}

/** Play / Pause as a square: Capsule's white one with the dark glyph ([white], nested in the seek capsule), Split's B3 one. */
@Composable
private fun PlaySquare(size: Dp, corner: Dp, white: Boolean) {
    val playing = Playback.wanted
    B3Square(
        if (playing) Icons2.Pause else Icons2.Play, if (playing) "Pause" else "Play", corner, Modifier.size(size),
        fill = if (white) Color.White else null, ink = if (white) Color.Black else T2.c.text, icon = Ctl.ICON,
    ) { Playback.toggle() }
}

/**
 * The seek capsule (Capsule, Split), B3's 8 % pill; a drag on it (right of Play) seeks, a double tap plays the best part.
 * Look › Seek bar (2026-12-17, the user): Thick fills the pill itself from its left (Capsule: all of its left end, behind Play, is filled from the start: [NpControls.seekX]) as the song plays, the rest of it the buttons' plain
 * fill, the time over "Up next · …" on both ([NpStyleLook.thick]); the others are Centred's own bar ([SeekLine]) in that calm pill, the two on one line over it. [fit]: what the row's width allows; both times always whole. [withPlay] (Capsule): the white Play nested at its left. The quality badge is by the title ([TitleLine]).
 */
@Composable
private fun SeekCapsule(t: Track, corner: Dp, withPlay: Boolean, fit: NpControls.SeekFit, modifier: Modifier) {
    val c = T2.c
    val pos by rememberSeconds()
    val dur = Playback.knownDuration.takeIf { it > 0 } ?: t.durationMs // 0: not known yet
    val best = bestPart(t)
    val span = best?.let { NpBits.bestSpan(it.from, it.to, dur) }?.takeIf { Settings.bestPartMarker }
    val jump by rememberUpdatedState(best?.let { b -> { Playback.seek(b.jump) } })
    // Look › Seek bar colour and Seek bar, as in Centred (NpStyleLook)
    val ink = seekInk(roomArt(t), Settings.seekColor)
    val ground = LocalPillGround.current() ?: c.bg
    val deepest = if (LocalCanvasHues.current() != null || NpLook.background(Settings.npBackground).sinks) Color.Black else ground // a Canvas's ground drifts anywhere between the two; Gradient and Melt go deeper
    val thick = if (NpStyleLook.fills(Settings.seekStyle)) remember(ink, ground, deepest, c) { NpStyleLook.thick(ink, ground, c, deepest) } else null
    val rest = thick?.rest?.compositeOver(ground) ?: ground
    val pill = thick?.played?.map { it.compositeOver(rest) }.orEmpty()
    val bestPlayed = bestInk(roomArt(t), pill.ifEmpty { NpStyleLook.lineNear(ink, B3.fill(false, ground).compositeOver(ground), c.text) })
    val bestRest = if (thick == null) bestPlayed else bestInk(roomArt(t), listOf(rest) + pill, thick.played.first().alpha) // as see-through as the fill: darker than it too
    val light = rememberBarLight()
    val lineW = remember { floatArrayOf(0f) } // the song's width, px: the finger moves it one to one
    val bar = rememberBarPosition { lineW[0] }
    var drag by remember(t.id) { mutableStateOf<Float?>(null) }
    val end = shownLength(dur, t.durationMs) // the times' total; the bar and seeks go by the exact length
    val f = { drag ?: songFraction(bar.value, dur) } // read while drawing: it glides, and only the words recompose
    val fNow by rememberUpdatedState(f)
    val length by rememberUpdatedState(dur)
    val at = shownAt(drag?.let { (it * dur).toLong() } ?: pos, dur, end)
    Box(
        modifier.clip(Shape2.rounded(corner)).background(thick?.rest ?: B3.fill(false, ground))
            .drawBehind {
                if (thick == null) return@drawBehind
                val x = NpControls.seekX(f(), size.width, size.height, withPlay)
                drawRect(NpLook.sungBrush(thick.played)!!, size = size.copy(width = x))
                if (light.k.value > 0f) drawRect(light.brush(c.text.copy(alpha = PILL_LIGHT), 0f, size.width)) // under the words
                span?.let { (from, to) -> // Line's own mark, low in the pill, under the words
                    val th = BEST_LINE.toPx(); val row = size.height.toDp().value
                    val up = NpControls.markUp(row, if (fit.stacked) 2 * NpControls.STACK_LH * fontScale else (Type2.row.lineHeight.toDp() + Type2.caption.lineHeight.toDp()).value)
                    val end = NpControls.markEnd(row, up, BEST_LINE.value).dp.toPx()
                    val a = NpControls.seekX(from, size.width, size.height, withPlay).coerceIn(end, size.width - end - th)
                    val b = NpControls.seekX(to, size.width, size.height, withPlay).coerceIn(a + th, size.width - end)
                    val y = size.height - up.dp.toPx()
                    clipRect(left = x) { bestLine(bestRest, a, b, y, th) }
                    clipRect(right = x) { bestLine(bestPlayed, a, b, y, th) }
                }
            }
            .then(if (thick == null) Modifier else Modifier.onSizeChanged { lineW[0] = it.width - NpControls.seekX(0f, it.width.toFloat(), it.height.toFloat(), withPlay) }),
        contentAlignment = if (withPlay) Alignment.CenterStart else Alignment.Center,
    ) {
        // the finger's part, right of Play: a touch that begins on that never seeks
        Spacer(
            Modifier.matchParentSize().padding(start = if (withPlay) (NpControls.PLAY_INSET + fit.play).dp else 0.dp)
                .pointerInput(t.id) { // not restarted when the length comes in (a drag then would never end); another song ends it, seeking nothing
                    var from = 0f
                    var dx = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { from = fNow(); dx = 0f; drag = from.takeIf { length > 0 } }, // no length yet: nowhere to seek to
                        onDragEnd = { drag?.let { if (length > 0) Playback.seek((it * length).toLong()) }; drag = null },
                        onDragCancel = { drag = null },
                    ) { ch, d -> ch.consume(); dx += d; if (drag != null) drag = NpControls.scrub(from, dx, lineW[0]) }
                }
                .doubleTap { jump?.invoke() }
                .semantics {
                    contentDescription = seekLabel(at, end)
                    progressBarRangeInfo = androidx.compose.ui.semantics.ProgressBarRangeInfo(drag ?: songFraction(pos, dur), 0f..1f)
                    setProgress { v -> if (dur > 0) Playback.seek((v.coerceIn(0f, 1f) * dur).toLong()); dur > 0 }
                    if (best != null) customActions = listOf(CustomAccessibilityAction("Play the best part") { jump?.invoke(); true })
                },
        )
        val time = Type2.row.copy(color = c.text, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum", fontSize = fit.sp.sp)
            .let { if (fit.stacked) it.copy(lineHeight = NpControls.STACK_LH.sp) else it }
        val times = NpControls.timeText(NpControls.time(at, end), fit)
        val lines = if (fit.stacked) 2 else 1
        val pads = Modifier.padding(start = fit.padStart.dp, end = fit.padEnd.dp)
        if (thick != null) {
            // the same words twice, cut at the playhead: each part in the inks that read on it. Capsule: from Play's right; Split: centred
            val room = Modifier.padding(start = if (withPlay) (NpControls.PLAY_INSET + fit.play).dp else 0.dp, end = if (withPlay) NpControls.PLAY_INSET.dp else 0.dp).then(pads)
            val align = if (withPlay) TextAlign.Start else TextAlign.Center
            for (played in listOf(false, true)) Column(
                Modifier.matchParentSize().then(if (played) Modifier.clearAndSetSemantics {} else Modifier).drawWithContent {
                    val x = NpControls.seekX(f(), size.width, size.height, withPlay)
                    clipRect(left = if (played) 0f else x, right = if (played) x else size.width) { this@drawWithContent.drawContent() }
                }.then(room),
                verticalArrangement = Arrangement.Center,
            ) {
                val (first, second) = if (played) thick.onPlayed else thick.onRest
                BasicText(times, Modifier.fillMaxWidth(), style = time.copy(color = first, textAlign = align), maxLines = lines)
                if (!fit.stacked) UpNextLine(Modifier.fillMaxWidth(), align, second, light.long)
            }
            if (withPlay) Box(Modifier.padding(start = NpControls.PLAY_INSET.dp)) { PlaySquare(fit.play.dp, NpControls.pill(fit.play).dp, white = true) }
        } else Row(Modifier.fillMaxWidth().padding(start = if (withPlay) NpControls.PLAY_INSET.dp else 0.dp), verticalAlignment = Alignment.CenterVertically) {
            if (withPlay) PlaySquare(fit.play.dp, NpControls.pill(fit.play).dp, white = true)
            // the bar's box is mostly air: a nudge down centres what shows (two lines of time need that air)
            Column(Modifier.weight(1f).then(pads).offset(y = if (fit.stacked) 0.dp else Space2.xs)) {
                // two lines in Split: centred, clear of the pill's round corner
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (fit.stacked && !withPlay) Arrangement.Center else Arrangement.Start, verticalAlignment = Alignment.CenterVertically) {
                    BasicText(times, style = time, maxLines = lines, softWrap = false) // never cut: Up next gives way
                    if (!fit.stacked) UpNextLine(Modifier.weight(1f).padding(start = Space2.m).clearBelow(NEXT_MIN), align = TextAlign.End, long = light.long)
                }
                Box(Modifier.fillMaxWidth().onSizeChanged { lineW[0] = it.width.toFloat() }.clearAndSetSemantics {}) { // the pill speaks
                    SeekLine(f, drag != null, ink, bestPlayed, span, songFraction(Playback.buffered(), dur), light)
                }
            }
        }
    }
}

/** "Up next · <title>" (Look › Show the next song), in every style's progress element: one look, the caption in the second ink. [long]: why nothing sounds yet, in its place. */
@Composable
private fun UpNextLine(modifier: Modifier = Modifier, align: TextAlign = TextAlign.Start, ink: Color = T2.c.text2, long: Boolean = false) {
    val next = Playback.after // the player's own next (shuffle and repeat-all included), not the list's
    val words = if (long) { if (rememberOnline()) "Still loading…" else "You’re offline" } else next?.takeIf { Settings.npShowNext }?.let { "Up next · ${it.title}" }
    if (words != null) BasicText(
        words, modifier, maxLines = 1, overflow = TextOverflow.Ellipsis,
        style = Type2.caption.copy(color = ink, textAlign = align),
    )
}


/** Left out where it would get less than [min] of width, rather than shown as a couple of letters. */
private fun Modifier.clearBelow(min: Dp) = layout { m, cs ->
    if (cs.maxWidth < min.roundToPx()) layout(cs.minWidth, 0) {} else m.measure(cs).let { p -> layout(p.width, p.height) { p.place(0, 0) } }
}

private const val PILL_LIGHT = 0.2f // the loading light through Thick's pill: the words stay clear on it
private val NEXT_MIN = 72.dp // "Up next · " and a little of the title
private val NEXT_CLEAR = 56.dp // Centred's Up next keeps clear of the times at either end

/** Centred (C3/B3): see [RoomControls]. [wide] (Wide): the same down to the seek bar, then its own row of buttons ([WideRow]). */
@Composable
private fun CentredControls(t: Track, w: Float, modifier: Modifier, openPage: (com.wetune.sources.Card) -> Unit, onArtist: (() -> Unit)?, wide: Boolean) {
    val top = NpControls.titleFit(NpControls.Style.Centred, w)
    val ink = titleInk(t)
    val soft = ink.map { Accent2.softer(it) }
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(top.gap.dp)) {
            Column(Modifier.weight(1f)) {
                TitleLine(t.title, Type2.title.copy(brush = NpLook.sungBrush(ink)), badge = !top.badgeBelow)
                Row(Modifier.padding(top = Space2.xs).heightIn(min = if (top.badgeBelow) PILL else 0.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space2.s)) { // as [ArtistLine]
                    // the artist opens the artist's page (YouTube songs)
                    val artistSource = remember { MutableInteractionSource() }
                    Row(
                        Modifier.weight(1f, fill = false).then(if (onArtist != null) Modifier.tap(artistSource, "Go to ${t.artist}", true, onClick = onArtist) else Modifier),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BasicText(t.artist, Modifier.weight(1f, fill = false), style = Type2.secondary.copy(brush = NpLook.sungBrush(soft)), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (onArtist != null) Icon2(Icons2.Chevron, soft.last(), Ctl.TINY)
                    }
                    if (top.badgeBelow) Badge()
                }
            }
            // C2: Like and the song's sheet beside the title, one B3 capsule (2026-12-12, the user's pick: plain white 8 %)
            val sheets = LocalSheets.current
            LikeMore(t, top.cell.dp) { sheets?.show { SongSheet(t, open = openPage, sleep = true) } }
        }
        Spacer(Modifier.height(Space2.l))
        Seek(t, w)
        Spacer(Modifier.height(Space2.l))
        if (wide) WideRow(roomArt(t), w)
        else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(TRANSPORT_GAP, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
            GlassCircle(Icons2.Prev, "Previous") { Playback.prev() }
            BigPlay(roomArt(t))
            GlassCircle(Icons2.Next, "Next") { Playback.next() }
        }
    }
}

/**
 * Wide's transport (2026-12-27, the user): Previous | Play | Next, flat full pills filling the row. Play is solid: only the cover's hue, at the
 * fixed next-to-white tone ([Accent2.Role.Pale]); a grey cover's is white.
 */
@Composable
private fun WideRow(art: String?, w: Float) {
    val hues = roomHues(art)
    val fill = easeInk(listOf(remember(hues) { NpLook.mainHue(hues)?.let { Accent2.of(it, Accent2.Role.Pale) } ?: Color.White }))!!.single()
    val corner = NpControls.pill(NpControls.ROW).dp
    val side = Modifier.width(NpControls.wideSide(w).dp).fillMaxHeight()
    val playing = Playback.wanted
    Row(Modifier.fillMaxWidth().height(NpControls.ROW.dp), horizontalArrangement = Arrangement.spacedBy(NpControls.GAP.dp)) {
        B3Square(Icons2.Prev, "Previous", corner, side, icon = NpControls.ICON.dp) { Playback.prev() }
        B3Square(if (playing) Icons2.Pause else Icons2.Play, if (playing) "Pause" else "Play", corner, Modifier.weight(1f).fillMaxHeight(), fill = fill, ink = T2.c.bg, icon = PLAY_ICON) { Playback.toggle() }
        B3Square(Icons2.Next, "Next", corner, side, icon = NpControls.ICON.dp) { Playback.next() }
    }
}

/** The 76 Play: the primary fill, the ink on it, a 32 glyph (24 is lost in a circle this big). */
@Composable
private fun BigPlay(art: String?) {
    val main = roomHues(art)?.let { NpLook.mainHue(it) }?.let { Accent2.of(it, Accent2.Role.Fill) } // the seek bar's hue, not the field's average
    val source = remember { MutableInteractionSource() }
    val down = pressedOf(source, null)
    val s = pressScale(down)
    val playing = Playback.wanted
    Box(
        Modifier.size(PLAY_BIG).graphicsLayer { scaleX = s; scaleY = s }.background(primaryFill(down, main), Shape2.capsule)
            .tap(source, if (playing) "Pause" else "Play", true) { Playback.toggle() },
        contentAlignment = Alignment.Center,
    ) { Icon2(if (playing) Icons2.Pause else Icons2.Play, T2.c.bg, PLAY_ICON) }
}

/**
 * The seek bar in white (refs 24, 27; C3), with its own position, gliding as it's drawn ([rememberBarPosition]), so only its times recompose while playing.
 * Under it the time played and the time left (the quality pill is by the title). The best part (1.4.0): YouTube's most replayed
 * stretch is a stronger part of the bar itself (Look › Mark the best part, no label); a double tap plays from it.
 */
@Composable
private fun Seek(t: Track, w: Float) {
    val c = T2.c
    val pos by rememberSeconds()
    val wide = with(LocalDensity.current) { w.dp.toPx() }
    val bar = rememberBarPosition { wide }
    val dur = Playback.knownDuration.takeIf { it > 0 } ?: t.durationMs // 0: not known yet
    val best = bestPart(t)
    val fill = seekInk(roomArt(t), Settings.seekColor) // Look › Seek bar colour
    val span = best?.let { NpBits.bestSpan(it.from, it.to, dur) }?.takeIf { Settings.bestPartMarker }
    val light = rememberBarLight()
    val jump by rememberUpdatedState(best?.let { b -> { Playback.seek(b.jump) } })
    var drag by remember(t.id) { mutableStateOf<Float?>(null) }
    val end = shownLength(dur, t.durationMs) // the times' total; the bar and seeks go by the exact length
    val f = { drag ?: songFraction(bar.value, dur) } // read while drawing
    Column(Modifier.fillMaxWidth()) {
        SeekLine(
            f, drag != null, fill, bestInk(roomArt(t), NpStyleLook.lineNear(fill, LocalPillGround.current() ?: c.bg, c.text)), span, songFraction(Playback.buffered(), dur), light,
            Modifier.doubleTap { jump?.invoke() }
                .then(if (best != null) Modifier.semantics { customActions = listOf(CustomAccessibilityAction("Play the best part") { jump?.invoke(); true }) } else Modifier),
            label = seekLabel(shownAt(pos, dur, end), end), onChange = { if (dur > 0) drag = it }, onDone = { drag = null; if (dur > 0) Playback.seek((it * dur).toLong()) },
        )
        Box(Modifier.fillMaxWidth().padding(top = Space2.xs)) {
            val time = Type2.caption.copy(color = if (drag != null) c.text else c.text3, fontFeatureSettings = "tnum")
            val at = shownAt(drag?.let { (it * dur).toLong() } ?: pos, dur, end)
            BasicText(clock(at), Modifier.align(Alignment.CenterStart), style = time)
            BasicText(leftClock(at, end), Modifier.align(Alignment.CenterEnd), style = time)
            // Centred: Up next directly under the bar, centred between the times (no row of its own: nothing moves)
            UpNextLine(Modifier.align(Alignment.Center).padding(horizontal = NEXT_CLEAR * (if (w < BarGeometry.WIDE) maxOf(1f, LocalDensity.current.fontScale) else 1f)), align = TextAlign.Center, long = light.long)
        }
    }
}

/** YouTube's most replayed stretch of [t], once looked up; keyed whole, so never the last song's, not even for a frame. */
@Composable
private fun bestPart(t: Track): BestPart.Range? = key(t.id) {
    produceState<BestPart.Range?>(null) {
        if (t.source == "yt") value = withContext(Dispatchers.IO) { runCatching { BestPart.of(t.ref) }.getOrNull() }
    }.value
}

private fun seekLabel(at: Long, dur: Long) = "Seek, ${clock(at)}" + if (dur > 0) " of ${clock(dur)}" else ""

/**
 * The seek bar itself in the chosen Look › Seek bar, at [f] (0..1, read while drawing), the same in every controls style: Centred's own, and inside
 * Capsule / Split's pill (no [onChange]: the pill takes the finger). [span]: the best part's stretch, in [best].
 */
@Composable
private fun SeekLine(
    f: () -> Float, dragging: Boolean, fill: List<Color>, best: Color, span: Pair<Float, Float>?, buffered: Float, light: BarLight, modifier: Modifier = Modifier,
    label: String = "", onChange: ((Float) -> Unit)? = null, onDone: ((Float) -> Unit)? = null,
) {
    val ink = T2.c.text
    val shape = NpLook.seekShape(Settings.seekStyle)
    val lineW = shape.lineDp.dp
    // the waves move while playing (read in draw only); still otherwise
    val run = if (shape.waves > 0 && Playback.playing && !reducedMotion()) androidx.compose.animation.core.rememberInfiniteTransition(label = "wave")
        .animateFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(tween(if (shape.waves > 1) WAVE_MS * 2 else WAVE_MS, easing = androidx.compose.animation.core.LinearEasing)), label = "phase") else null
    val stood = remember { floatArrayOf(0f) } // where the waves stopped: still while it loads, and they go on from there
    val from = remember(run == null) { stood[0] }
    val phase = { (if (run == null) from else (from + run.value) % 1f).also { stood[0] = it } }
    val swell = animateFloatAsState(if (Playback.playing || Playback.loading) 1f else 0f, tween(WAVE_SETTLE_MS), label = "swell") // paused: the waves ease flat
    Line2(
        0f, NpLook.sungBrush(fill)!!, ink.copy(alpha = Alpha2.TRACK),
        modifier
            .then(if (span == null || shape.waves > 0) Modifier else Modifier.drawWithContent {
                val line = shape == NpLook.SeekShape.Line
                val th = BEST_LINE.toPx() // a little wider than Line's line, half of Thick's
                val a = size.width * span.first; val b = size.width * span.second; val y = size.height / 2
                val x = size.width * f().coerceIn(0f, 1f)
                drawContent()
                val clear = if (dragging) Ctl.LINE_DRAG.toPx() else if (line) Ctl.LINE_DRAG.toPx() / 2 + lineW.toPx() / 2 else 0f // the thumb
                clipRect(right = (x - clear).coerceAtLeast(0f)) { bestLine(best, a, b, y, th) }
                clipRect(left = x + clear) { bestLine(best, a, b, y, th) }
            }),
        buffered = buffered, bufferedColor = ink.copy(alpha = Alpha2.BUFFERED), dragging = dragging, // a faint neutral, never the tint
        label = label, thickness = lineW, waves = shape.waves, thumb = shape.thumb, phase = phase, swell = { swell.value },
        onChange = onChange, onDone = onDone, moving = f, light = light,
        // the waves' best part is a stretch of themselves: the same wave and track, stronger
        mark = span?.takeIf { shape.waves > 0 }?.let { (a, b) -> LineMark(a, b, best) },
    )
}

/**
 * A double tap, watched beside the bar's own tap and drag and never taken from them: it runs on the second tap's lift,
 * after that tap's own seek, so the jump wins. A drag never counts.
 */
private fun Modifier.doubleTap(onDouble: () -> Unit) = pointerInput(Unit) {
    var lastUp = 0L
    var lastAt = Offset.Zero
    var downAt = Offset.Zero
    var armed = false
    val slop = viewConfiguration.touchSlop
    awaitPointerEventScope {
        while (true) {
            val ch = awaitPointerEvent(PointerEventPass.Final).changes.firstOrNull() ?: continue
            if (ch.changedToDownIgnoreConsumed()) {
                downAt = ch.position
                armed = lastUp > 0 && ch.uptimeMillis - lastUp <= viewConfiguration.doubleTapTimeoutMillis && (ch.position - lastAt).getDistance() < slop * 4
            } else if (ch.changedToUpIgnoreConsumed()) {
                when {
                    (ch.position - downAt).getDistance() > slop -> { lastUp = 0; armed = false } // a drag
                    armed -> { onDouble(); lastUp = 0; armed = false }
                    else -> { lastUp = ch.uptimeMillis; lastAt = ch.position }
                }
            }
        }
    }
}

private val BEST_LINE = (NpLook.SeekShape.Line.lineDp * BEST_THICK).dp // the best part in Line and Thick
private fun androidx.compose.ui.graphics.drawscope.DrawScope.bestLine(ink: Color, a: Float, b: Float, y: Float, th: Float) =
    drawRoundRect(ink, Offset(a, y - th / 2), Size(b - a, th), CornerRadius(th / 2))
internal const val BEST_THICK = 1.5f // the best part: only slightly thicker than the line (4 → 6 dp; 2026-12-11, the user: 2× was too thick)
private const val WAVE_MS = 1600
private const val WAVE_SETTLE_MS = 300

/**
 * The room's foot on the navbar's line, resting (and in Audio): Lyrics · Audio · Queue in one capsule, centred (Capsule, Split, Wide: a
 * pill each, Split's Previous and Next at the ends). [live]: it takes the touches. [audio]: Audio is open, its segment lit.
 * [k]: as Lyrics or Queue open, those two glide to their places in [OpenRoomBar], where its own two take over on the way.
 */
@Composable
internal fun RoomDock(audio: Boolean, live: Boolean, style: NpControls.Style, k: () -> Float, modifier: Modifier = Modifier, onRoom: (Room2.Mode) -> Unit) {
    val centred = style == NpControls.Style.Centred
    // Capsule / Split / Wide: each button its own B3 surface, a full pill (2026-12-14, the user), whatever the screen corner
    val ownCorner = NpControls.pill(RoomGeo.DOCK)
    val cellCorner = Shape2.concentric(BarGeometry.corner(LocalScreenCorner.current.value).dp, BarGeometry.INSET.dp).value
    val font = LocalDensity.current.fontScale
    BoxWithConstraints(modifier.fillMaxWidth().height(RoomGeo.DOCK.dp)) {
        val w = maxWidth.value
        val fit = NpControls.dockFit(style, w, font)
        val (capX, capW) = NpControls.capsule(style, w, font)
        val still = reducedMotion() // only the fade
        val litIn = animateFloatAsState(if (audio) 1f else 0f, Motion2.glide(), label = "litIn")
        val segInk = T2.c.fillPressed; val capFill = B3.fill(false)
        // B3's plain white 8 % (56 / 28, no blur, tint or hairline: 2026-12-12, the user's pick), Audio's segment growing in its slot
        Spacer(Modifier.offset(capX.dp).size(capW.dp, RoomGeo.DOCK.dp).drawBehind {
            if (centred) drawRoundRect(capFill, cornerRadius = CornerRadius(size.height / 2))
            val sc = litIn.value
            if (sc > 0f) NpControls.rest(style, w, 1, font = font).let { s ->
                val sz = Size(s.w.dp.toPx() * sc, s.h.dp.toPx() * sc)
                drawRoundRect(segInk, Offset((s.x - capX + s.w / 2).dp.toPx() - sz.width / 2, (s.y + s.h / 2).dp.toPx() - sz.height / 2), sz, CornerRadius((if (centred) cellCorner else ownCorner).dp.toPx() * sc))
            }
        })
        if (style == NpControls.Style.Split) listOf(Icons2.Prev to "Previous", Icons2.Next to "Next").forEachIndexed { i, (ic, label) ->
            val sl = NpControls.splitEnds(w, i, font = font)
            B3Square(ic, label, ownCorner.dp, Modifier.offset(sl.x.dp, sl.y.dp).size(sl.w.dp, sl.h.dp), enabled = live, icon = NpControls.ICON.dp) { if (i == 0) Playback.prev() else Playback.next() }
        }
        Room2.rooms(Room2.Mode.Rest).forEachIndexed { i, m ->
            val sl = NpControls.rest(style, w, i, font = font)
            val up = NpControls.openBar(w, font).h - RoomGeo.DOCK // the bar's box starts this much higher
            RoomButton(
                m, audio && m == Room2.Mode.Audio, live, Modifier.slot { if (i == 1) sl else NpControls.fly(style, w, i / 2, if (still) 0f else k(), font).let { it.copy(y = it.y - up) } }, bare = true,
                own = !centred, ownCorner = ownCorner.dp, fit = fit, label = (m != Room2.Mode.Audio || style == NpControls.Style.Wide) && fit.labels, // where the whole word fits
            ) { onRoom(m) }
        }
    }
}

/**
 * With Lyrics or Queue open, in the dock's place (2026-12-17, the user): Lyrics | the mini player | Queue ([NpControls.openBar]), each
 * the navbar's frost. The open one ([lit]) wears the navbar's selected segment; a finger sliding from either switches, the segment
 * shrinking in one as it grows in the other, as Search's does beside the tabs. The mini player keeps its own swipes; a tap on it goes back.
 * [k]: how open: the two come from the dock's places in [style], the mini player rises in between them. [glide]: where between the two the room is.
 * [chrome]/[chromeOn]: full-screen lyrics hide the two, never the mini player, until a tap reveals them.
 */
@Composable
internal fun OpenRoomBar(
    t: Track, lit: Room2.Mode, live: Boolean, glide: com.wetune.ui2.TabGlide, style: NpControls.Style, k: () -> Float,
    modifier: Modifier = Modifier, chrome: () -> Float = { 1f }, chromeOn: Boolean = true,
    onRoom: (Room2.Mode) -> Unit, onBack: () -> Unit,
) {
    val corner = BarGeometry.corner(LocalScreenCorner.current.value).dp // the bottom row's one corner
    val font = LocalDensity.current.fontScale
    val density = LocalDensity.current.density
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val w = maxWidth.value
        val bar = NpControls.openBar(w, font)
        Spacer(Modifier.height(bar.h.dp))
        val tab = PAIR.indexOf(lit).coerceAtLeast(0)
        val still = reducedMotion() // only the fade
        val hover = glide.hover?.let { PAIR[it] }
        // round the buttons, under the mini player: its touches stay its own
        Box(Modifier.matchParentSize().then(if (live && chromeOn) Modifier.tabSlide(glide, tab, tab, PAIR.size, { w }) { onRoom(PAIR[it]) } else Modifier)) {
            PAIR.forEachIndexed { i, m ->
                val at = { NpControls.fly(style, w, i, if (still) 1f else k(), font) }
                RoomButton(
                    m, m == (hover ?: lit), live && chromeOn,
                    Modifier.slot { at().copy(alpha = chrome() * Room2.opens(k())) }.roomGlass(corner) {
                        val sl = at()
                        val k = 1f - abs(glide.at.value - i).coerceIn(0f, 1f)
                        if (k <= 0f) null else {
                            val inset = BarGeometry.INSET * density
                            val cx = sl.w * density / 2; val cy = sl.h * density / 2
                            androidx.compose.ui.geometry.Rect(cx - (cx - inset) * k, cy - (cy - inset) * k, cx + (cx - inset) * k, cy + (cy - inset) * k) to Shape2.concentric(corner, BarGeometry.INSET.dp).value * density * k
                        }
                    },
                    label = bar.twoRow,
                ) { onRoom(m) }
            }
        }
        // the app's own mini player (BottomRow's, 2026-12-11, the user), with its own cover
        val rise = if (still) 0f else Room2.DROP
        MiniPlayer(
            t, { k().let { bar.mini.copy(y = bar.mini.y + (1f - it) * rise, alpha = Room2.opensLate(it)) } }, Modifier, live, onBack,
            background = Modifier.roomGlass(corner), cover = Modifier, openLabel = "Back to Now Playing", gap = BarGeometry.miniGap(w).dp,
        )
    }
}

private val PAIR = listOf(Room2.Mode.Lyrics, Room2.Mode.Queue) // the open bar's two, left and right

/** The room's one top-right button ([Room2.corner]), a circle [size] across in a 48 touch area: only its icon changes. */
@Composable
internal fun CornerButton(leave: Boolean, label: String, size: Dp, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Box(modifier.size(Space2.touch).tap(source, label, enabled, onClick = onClick), contentAlignment = Alignment.Center) {
        Box(Modifier.size(size).roomGlass(size / 2), contentAlignment = Alignment.Center) {
            androidx.compose.animation.Crossfade(leave, animationSpec = Motion2.fade(), label = "corner") { Icon2(if (it) Icons2.Collapse else Icons2.Expand, Dark2.text, Ctl.TINY) }
        }
    }
}

/** A room button, as a compact navbar tab: the open room's icon in the ink, the others in the glass's second ink (the segment is the capsule's). */
@Composable
private fun RoomButton(
    m: Room2.Mode, lit: Boolean, enabled: Boolean, modifier: Modifier, bare: Boolean = false,
    own: Boolean = false, ownCorner: Dp = 0.dp, label: Boolean = false, fit: NpControls.DockFit? = null, onClick: () -> Unit,
) {
    val c = T2.c
    val source = remember { MutableInteractionSource() }
    val down = pressedOf(source, null)
    val s = pressScale(down)
    // [bare]: resting, on the B3 capsule: the closed rooms in the secondary ink ([own]: on its own B3 fill, the ink)
    val ink = if (lit) c.text else if (bare) (if (own) c.text else c.text2) else c.glassInk2
    val (ic, name) = when (m) { Room2.Mode.Lyrics -> Icons2.Lyrics to "Lyrics"; Room2.Mode.Queue -> Icons2.Queue to "Queue"; else -> Icons2.Audio to "Audio" }
    Box(
        modifier.graphicsLayer { scaleX = s; scaleY = s }
            .then(
                if (own) Modifier.background(B3.fill(down), Shape2.rounded(ownCorner))
                else if (bare && down) Modifier.background(B3.OVER, Shape2.capsule) else Modifier,
            )
            .tap(source, if (lit) "Close ${name.lowercase()}" else name, enabled, onClick = onClick)
            .semantics { contentDescription = name; stateDescription = if (lit) "Open" else "" },
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(fit?.space?.dp ?: Space2.s)) {
            Icon2(ic, ink, if (own) (fit?.icon ?: NpControls.ICON).dp else Ctl.SMALL) // resting in Capsule / Split / Wide the 24 of the buttons round it, else the navbar tab's
            if (label) BasicText(name, style = Type2.label.copy(color = ink, fontWeight = FontWeight.SemiBold, fontSize = fit?.sp?.sp ?: Type2.label.fontSize), maxLines = 1, softWrap = false)
        }
    }
}

/** A Capsule / Split square: B3's plain white 8 % (14 % pressed) at [corner], the icon in the ink (or [content]). */
@Composable
internal fun B3Square(
    ic: Ic2?, label: String, corner: Dp, modifier: Modifier, enabled: Boolean = true, fill: Color? = null, ink: Color = T2.c.text,
    icon: Dp = Ctl.ICON, onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val down = pressedOf(source, null)
    val s = pressScale(down)
    Box(
        modifier.graphicsLayer { scaleX = s; scaleY = s }.background(fill ?: B3.fill(down), Shape2.rounded(corner))
            .tap(source, label, enabled, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { if (ic != null) Icon2(ic, ink, icon) }
}

/**
 * The open room's tools at the top (board 2a/2b, style A): labelled capsules in a centred row, 40 tall, each the navbar's frost; on (or open) =
 * the navbar's selected look (its lighter segment fill, the ink), off = the glass's second ink. Lyrics: Source · Offset · Romanize;
 * Queue: Shuffle · Repeat · Automix. [clear]: kept free at the row's right end (the top-right button); they stay centred where that still clears it.
 */
@Composable
internal fun RoomTools(tools: List<Tool>, modifier: Modifier = Modifier, clear: Dp = 0.dp) {
    val m = androidx.compose.ui.text.rememberTextMeasurer()
    val d = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxWidth().height(Space2.touch)) {
        val labels = tools.map { with(d) { m.measure(it.label, TOOL_TEXT, maxLines = 1, softWrap = false).size.width.toDp().value } }
        val fit = ToolFit.of(maxWidth.value - clear.value, labels)
        Row(Modifier.fillMaxSize().padding(end = ToolFit.end(maxWidth.value, ToolFit.width(fit, labels), clear.value).dp), horizontalArrangement = Arrangement.spacedBy(Space2.s, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
            tools.forEach { tool -> ToolPill(tool, fit) }
        }
    }
}

/** How the tools sit in their row: as drawn (Full), closer round their words (Tight), or icons alone ([Icons]), never a cut word. Pure, so it's tested. */
internal enum class ToolFit(val start: Float, val gap: Float, val end: Float) {
    Full(12f, 8f, 16f), Tight(8f, 4f, 12f), Icons(14f, 0f, 14f);
    companion object {
        fun width(f: ToolFit, labels: List<Float>) = labels.map { f.start + 20f + f.gap + f.end + if (f == Icons) 0f else it }.sum() + 8f * (labels.size - 1)
        /** What to leave at the right of tools [used] wide, centred in [w], so they end [clear] before its edge. */
        fun end(w: Float, used: Float, clear: Float) = (used + 2 * clear - w).coerceIn(0f, clear)
        fun of(w: Float, labels: List<Float>): ToolFit = if (width(Full, labels) <= w) Full else if (width(Tight, labels) <= w) Tight else Icons
    }
}
private val TOOL_TEXT get() = Type2.label.copy(fontWeight = FontWeight.SemiBold)

@Composable
private fun ToolPill(tool: Tool, fit: ToolFit) {
    val c = T2.c
    val source = remember { MutableInteractionSource() }
    val down = pressedOf(source, null)
    val s = pressScale(down)
    val on = tool.on || tool.open
    val h = TOOL_H
    // the navbar's frost always; on = the navbar's selected segment (its lighter fill) over it, the ink as a selected tab's
    Row(
        Modifier.height(h).graphicsLayer { scaleX = s; scaleY = s }
            .roomGlass(h / 2).then(if (on) Modifier.background(c.fillPressed, Shape2.capsule) else Modifier)
            .tap(source, tool.label, true, onClick = tool.onClick)
            .semantics { stateDescription = if (tool.on) "On" else "Off" }
            .padding(start = fit.start.dp, end = fit.end.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(fit.gap.dp),
    ) {
        val ink = if (on) c.text else c.glassInk2
        Icon2(tool.ic, ink, Ctl.SMALL)
        if (fit != ToolFit.Icons) BasicText(tool.label, style = TOOL_TEXT.copy(color = ink), maxLines = 1, overflow = TextOverflow.Ellipsis) // the tap says the label
    }
}

/** A small note on the art (the No-Canvas nudge, "Tap for Canvas", the Standby hint), with its icon: "Playing from"'s plain frost, size and type; over a bright cover or Canvas no lighter than its words can stand. */
@Composable
internal fun CoverNote(ic: Ic2, text: String, modifier: Modifier = Modifier) {
    val c = T2.c
    val r = PlayerDims.NUDGE_H / 2
    Row(
        modifier.height(PlayerDims.NUDGE_H).roomGlass(r, neutral = true).noLighter(NOTE_LIGHTEST, r).padding(start = Space2.s, end = Space2.m),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space2.xs),
    ) {
        Icon2(ic, c.text2, 14.dp)
        BasicText(text, Modifier.weight(1f, fill = false), style = Type2.caption.copy(color = c.text, fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private val TRANSPORT = 56.dp // frosted Previous / Next (2026-12-11, the user: was 64)
private val PLAY_BIG = 76.dp // the primary Play (2026-12-11, the user: 96 was too big)
private val PLAY_ICON = 32.dp
private val TRANSPORT_GAP = Space2.xl // Previous · Play · Next, a touch wider now the circles are smaller
private val TOOL_H = 40.dp
internal const val SWITCH_MS = 250 // Lyrics ↔ Queue: the lit circle's slide and the content's

/** HI-RES / LOSSLESS / HQ / SQ by the title: a small pill of plain frost (2026-12-24, the user), over a coloured field a lighter one ([NpStyleLook.badge]). */
@Composable
internal fun QualityPill(text: String, modifier: Modifier = Modifier) {
    val c = T2.c
    val bd = LocalRoomBackdrop.current
    val field = LocalRoomField.current
    val frost = if (bd == null) modifier.roomGlass(PILL / 2) else modifier.glassPanes(bd, NO_TINT) { size ->
        listOf(Pane(androidx.compose.ui.geometry.Rect(Offset.Zero, size), size.height / 2, tint = field()?.takeIf { it != Color.Black }?.let(NpStyleLook::badge))) // black: Midnight
    }
    BasicText(
        text, frost.height(PILL).wrapContentHeight().padding(horizontal = Space2.s),
        style = Type2.caption.copy(color = c.text, fontWeight = FontWeight.SemiBold), maxLines = 1,
    )
}

/** Previous / Next: a [TRANSPORT] circle in B3's plain white 8 % (14 % pressed), the 24 icon in the ink; the press scales it. */
@Composable
private fun GlassCircle(ic: Ic2, label: String, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val down = pressedOf(source, null)
    val s = pressScale(down)
    Box(
        Modifier.size(TRANSPORT).graphicsLayer { scaleX = s; scaleY = s }.background(B3.fill(down), Shape2.capsule)
            .tap(source, label, true, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon2(ic, T2.c.text, Ctl.ICON) }
}

/**
 * B3 · Neutral 8 % fill (board, 2026-12-12, the user's pick): Previous / Next, the Like · More capsule and the resting room
 * capsule are plain white at 8 %, see-through (2026-12-29, the user: never opaque), no blur, no cover tint, no hairline; pressed ~14 %. Play keeps its solid primary fill.
 */
internal object B3 {
    val FILL = Color.White.copy(alpha = 0.08f)
    val PRESSED = Color.White.copy(alpha = 0.14f)
    val OVER = Color.White.copy(alpha = 0.065f) // a pressed cell inside an 8 % capsule: 8 % + 6.5 % over it ≈ 14 %
    /** On a vivid [ground] a little more white, or the button couldn't be seen on it. */
    fun fill(pressed: Boolean, ground: Color): Color = FILL.shows(ground, 1.1f).let { if (pressed) it.copy(alpha = it.alpha + PRESSED.alpha - FILL.alpha) else it }

    @Composable
    fun fill(pressed: Boolean): Color { val on = LocalPillGround.current() ?: T2.c.bg; return remember(pressed, on) { fill(pressed, on) } }
}

/** A cell inside a B3 capsule: its own ~14 % circle while [source] is pressed. */
private fun Modifier.b3Press(source: MutableInteractionSource): Modifier = composed {
    if (pressedOf(source, null)) background(B3.OVER, Shape2.capsule) else this
}

private val PILL = 20.dp

/**
 * The song's title with the quality badge right after it (2026-12-14, the user: in every controls style), centred on
 * the title's line; the title ellipsizes before the badge. [centre]: the pair centred (Split).
 */
@Composable
private fun TitleLine(title: String, style: androidx.compose.ui.text.TextStyle, centre: Boolean = false, badge: Boolean = true) = Row(
    Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.spacedBy(Space2.s, if (centre) Alignment.CenterHorizontally else Alignment.Start),
    verticalAlignment = Alignment.CenterVertically,
) {
    BasicText(title, Modifier.weight(1f, fill = false), style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
    if (badge) Badge()
}

/** The playing stream's quality, once it's known. */
@Composable
private fun Badge() { AudioInfo.label?.let { QualityPill(NpBits.qualityBadge(it)) } }
