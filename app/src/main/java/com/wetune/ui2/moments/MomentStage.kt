package com.wetune.ui2.moments

import androidx.compose.ui.graphics.toArgb
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.wetune.ui2.*
import com.wetune.ui2.kit.*
import com.wetune.ui2.np.LyricPick
import com.wetune.ui2.np.LyricRoll
import com.wetune.ui2.np.SungText
import com.wetune.ui2.np.blurOthers
import com.wetune.ui2.np.englishBrush
import com.wetune.ui2.np.lyricLayer
import com.wetune.ui2.np.softLine

/** A moment's colours from its cover: [tint] the frost's and Play's, [accent] the sung words and the seek line, [field] the lyric's ground: deeper than a page, the lines lie on a blurred cover as well. */
class MomentTone(val tint: Color, val accent: Color, val field: Color)

@Composable
internal fun rememberMomentTone(art: String?): MomentTone {
    val ctx = LocalContext.current
    val tone by produceState(com.wetune.ui.CoverTone.cachedFoot(art), art) { value = com.wetune.ui.CoverTone.foot(ctx, art) }
    return remember(tone) {
        tone?.let { Accent2.field(it, dark = true, reads = 11f) }?.let { MomentTone(Accent2.pageOn(it, dark = true), Accent2.ofTint(it.toArgb(), dark = true) ?: Dark2.text, it) }
            ?: MomentTone(Dark2.bg, Dark2.text, Dark2.surface)
    }
}

/** The frame the frosted panel blurs: where it is, so the panel's blur lines up with the art under it. */
@Stable
internal class FrameRef {
    var preview: Preview? = null // the card's, lent to the viewer as it opens
    var coords: LayoutCoordinates? = null
    var size by mutableStateOf(IntSize.Zero)
}

internal fun Modifier.frameOf(ref: FrameRef) = onGloballyPositioned { ref.coords = it; ref.size = it.size }

/**
 * What a moment shows, filling its frame: Canvas (the cover, then the loop over it at its first frame), the music video
 * (16:9 whole, never cropped, over its own blur), the lyric (the song's cover over the best part's lines on the cover's
 * blurred colour, the sung words in the tint), or the still cover. [top] / [bottom]: what the header and the panel
 * cover, so the framed pieces sit in the space between. [big]: the full-screen viewer. [reduced]: Reduce motion.
 * Nothing here moves per frame (2026-12-14, the lag: the Ken Burns pan is gone).
 */
@Composable
internal fun MomentStage(m: Moment, d: Details?, p: Preview?, tone: MomentTone, big: Boolean, reduced: Boolean, top: Dp, bottom: Dp, load: MomentLoad? = null, overlay: Boolean = true, baseBd: Backdrop? = null) {
    val art = m.track.art
    val kind = if (load?.failed == true) Kind.Cover else d?.kind // gave up: the still cover, never black
    val corner = Shape2.card(LocalScreenCorner.current)
    Box(Modifier.fillMaxSize().clipToBounds().background(tone.field)) {
        // [baseBd]: the ground alone is the frost's backdrop (a music video: its still field under the panes, never the video)
        Box(Modifier.matchParentSize().then(if (baseBd != null) Modifier.backdropSource(baseBd) else Modifier)) {
            // drawn at once, never black: the cover's colour, and a tiny blurred decode of the cover (cached, instant) under whatever loads
            BareArt(art, Modifier.matchParentSize().lowBlur(48.dp), small = true)
            when (kind) {
                Kind.Lyric, Kind.Video -> BlurField(art, tone.field)
                Kind.Cover -> if (big) BlurField(art, tone.field) else BareArt(art, Modifier.matchParentSize())
                Kind.Canvas, null -> BareArt(art, Modifier.matchParentSize())
            }
            // a Canvas loop is drawn over the stage by the caller ([CanvasLoop]), never in it: see there
            // a light shade at the top and the foot, so the tags and the panel read
            Box(Modifier.matchParentSize().background(Shade))
        }
        val free = Modifier.fillMaxSize().padding(top = top, bottom = bottom)
        when (kind) {
            Kind.Canvas -> {} // its loop is the caller's [CanvasLoop], over this stage
            Kind.Video -> Column(free, verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                val shape = Shape2.rounded(Shape2.concentric(corner, Space2.gutter))
                Box(Modifier.padding(horizontal = Space2.gutter).fillMaxWidth().aspectRatio(16f / 9f).clip(shape)) {
                    // the poster: the video's own frame, over the video till its first frame (always, on mobile data)
                    if (p?.video != null) VideoView(p, Modifier.matchParentSize()) { ArtImage(art, Modifier.fillMaxSize(), 0.dp) }
                    else ArtImage(art, Modifier.matchParentSize(), 0.dp)
                    Box(Modifier.matchParentSize().border(Dp.Hairline, Dark2.separator, shape))
                }
            }
            // the song's cover over the lines (2026-12-14, the user), the lines centred in the room left under it;
            // the viewer centres both (the cover under the header, the lines under the cover)
            Kind.Lyric -> Column(free.padding(horizontal = Space2.l), horizontalAlignment = if (big) Alignment.CenterHorizontally else Alignment.Start) {
                val size = if (big) LYRIC_COVER_BIG else LYRIC_COVER
                ArtImage(art, Modifier.padding(top = Space2.s, bottom = if (big) Space2.l else 0.dp).size(size), Shape2.rounded(Shape2.concentric(corner, Space2.l)), size = size)
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    androidx.compose.animation.AnimatedVisibility(p != null, Modifier.fillMaxSize(), enter = androidx.compose.animation.fadeIn(Motion2.fade())) { // the words fade in once ready
                        p?.let { LyricBlock(d, it, tone.accent, big, Modifier.fillMaxSize()) }
                    }
                }
            }
            Kind.Cover -> if (big) Box(free, contentAlignment = Alignment.Center) {
                val shape = Shape2.rounded(Shape2.concentric(corner, Space2.gutter))
                BareArt(art, Modifier.padding(horizontal = Space2.gutter).fillMaxWidth().aspectRatio(1f).clip(shape))
            }
            null -> {}
        }
        if (overlay) load?.let { LoadOverlay(it, tone.accent, reduced, free) }
    }
}

internal val LYRIC_COVER = 96.dp
internal val LYRIC_COVER_BIG = 120.dp

internal val Shade = Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.28f), 0.18f to Color.Transparent, 0.6f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.3f))

/**
 * The cover blurred, under the cover's colour: the ground of the lyric and the video; none of it is brighter than a page may be ([Accent2.held];
 * 2026-12-30, the user). Till it's made the colour alone. Drawn once, never per frame.
 */
@Composable
internal fun BlurField(art: String?, field: Color) = Box(Modifier.fillMaxSize().background(field)) {
    val ctx = LocalContext.current
    val made by produceState(art?.let(grounds::get), art) { value = art?.let { grounds[it] ?: ground(ctx, it) } }
    val pic = art?.let(grounds::get) ?: made
    val seen by key(art) { animateFloatAsState(if (pic == null) 0f else 1f, if (ctx is StillContext) snap() else Motion2.fade(), label = "ground") } // known: there from the start
    pic?.let { Image(it, null, Modifier.matchParentSize().graphicsLayer { alpha = seen }.then(if (Glass2.FROST) Modifier.lowBlur(NpBackdropStyle.SMOOTH_DP.dp) else Modifier), contentScale = ContentScale.Crop) }
    Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(field.copy(alpha = 0.45f), Dark2.bg.copy(alpha = 0.8f)))))
}

/** [art]'s blurred copy with its bright parts held down, at half the size: it's that soft. */
private suspend fun ground(ctx: android.content.Context, art: String): ImageBitmap? = loadHaze(ctx, art)?.image?.let { b ->
    withContext(Dispatchers.Default) {
        val w = b.width; val px = IntArray(w * b.height).also { b.readPixels(it) }
        val out = IntArray((w / 2) * (b.height / 2)) { Accent2.held(px[it / (w / 2) * 2 * w + it % (w / 2) * 2]) }
        android.graphics.Bitmap.createBitmap(out, w / 2, b.height / 2, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
    }
}?.also { grounds.put(art, it) }
private val grounds = android.util.LruCache<String, ImageBitmap>(24)

/**
 * A moment's Canvas loop, over its stage: a SurfaceView ([VideoView]) with the stage's still cover over it till the
 * first frame, and the stage's shade. Nothing records or blurs it (2026-12-14, the lag). [kind]: what the stage shows
 * (Cover once a load gave up).
 */
@Composable
internal fun CanvasLoop(kind: Kind?, p: Preview?, art: String?, field: Color) {
    if (kind != Kind.Canvas) return
    val still = VideoGrab.stillOf(p?.id)
    if (p?.video != null) VideoView(p, Modifier.fillMaxSize(), shade = true) {
        Box(Modifier.fillMaxSize().background(field)) { BareArt(art, Modifier.matchParentSize()) }
    }
    // a hand-off with no player yet on this side: the other side's last frame, never the cover
    else if (still != null) Box(Modifier.fillMaxSize()) {
        androidx.compose.foundation.Image(still, null, Modifier.matchParentSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        Box(Modifier.matchParentSize().background(Shade))
    }
}


/**
 * The preview's video on a SurfaceView (2026-12-14, the lag: hardware-composited, no per-frame copy into the app's own
 * drawing as a TextureView makes), filling its frame at its own shape, the overflow clipped by the frame (the hole the
 * SurfaceView punches follows the ancestors' clip, rounded corners included). A SurfaceView can't fade, so [poster] sits
 * over it and fades out at the first frame. [shade]: the stage's shade over it.
 */
@Composable
private fun VideoView(p: Preview, modifier: Modifier, shade: Boolean = false, poster: @Composable () -> Unit) {
    val vp = p.video
    val cover by animateFloatAsState(if (p.shown) 0f else 1f, Motion2.fade(), label = "poster")
    // the card ⇄ viewer hand-off: the other side's last frame is the poster (a new surface shows nothing till its first
    // frame; the cover there was the blink); let go once this surface shows and the poster has faded
    val still = VideoGrab.stillOf(p.id)
    LaunchedEffect(p.shown) { if (p.shown) { kotlinx.coroutines.delay(STILL_DROP_MS); VideoGrab.drop(p.id) } }
    Box(modifier.clipToBounds()) {
        if (vp != null) key(vp) {
            AndroidView(
                factory = { android.view.SurfaceView(it).also { sv -> vp.setVideoSurfaceView(sv); p.surface = sv; VideoGrab.live = sv to (p.id ?: "") } },
                onRelease = { sv ->
                    vp.clearVideoSurfaceView(sv)
                    if (p.surface === sv) p.surface = null
                    if (VideoGrab.live?.first === sv) VideoGrab.live = null
                },
                modifier = Modifier.layout { m, cs ->
                    val w = cs.maxWidth; val h = cs.maxHeight
                    val a = if (p.aspect > 0f) p.aspect else 16f / 9f
                    val (vw, vh) = if (w.toFloat() / h > a) w to (w / a).toInt() else (h * a).toInt() to h
                    val pl = m.measure(Constraints.fixed(vw.coerceAtLeast(1), vh.coerceAtLeast(1)))
                    layout(w, h) { pl.place((w - vw) / 2, (h - vh) / 2) }
                },
            )
        }
        if (cover > 0f) Box(Modifier.matchParentSize().graphicsLayer { alpha = cover }) {
            if (still != null) androidx.compose.foundation.Image(still, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop) else poster()
        }
        if (shade) Box(Modifier.matchParentSize().background(Shade))
    }
}

private const val STILL_DROP_MS = 800L // past the poster's fade

/**
 * The frost of the stage ([bd]); over a playing video, [vf]'s grabbed and blurred frames (no RenderEffect over a moving
 * video: 2026-12-14, the lag); with neither, a plain translucent fill and the hairline.
 */
internal fun Modifier.pane(bd: Backdrop?, corner: Dp, vf: VideoFrost? = null): Modifier = when {
    bd != null -> glass(bd, corner)
    vf != null -> videoFrost(vf) { size -> listOf(Pane(androidx.compose.ui.geometry.Rect(Offset.Zero, size), corner.toPx())) }
    else -> Shape2.rounded(corner).let { s -> background(Color.Black.copy(alpha = OVER_VIDEO_ALPHA), s).border(Dp.Hairline, Dark2.separator, s) }
}

internal const val OVER_VIDEO_ALPHA = 0.35f

/** A moment that plays a video (Canvas or music video): no backdrop, no blur, plain panes. */
internal fun Kind?.video() = this == Kind.Canvas || this == Kind.Video

/**
 * The best part's lines in the Lyrics page's own motion ([SungText], [lyricLayer], [LyricRoll]: 2026-12-17, the user; a line
 * change was a cut): the sung one big in the middle, the one before and the next smaller round it, gliding up as the song moves
 * on. A line is laid out once, at its sung size; the glide only places and scales layers. A line taller than the room
 * slides past as it's sung. The card leaves Focus's blur and Other lines › Blurred out (it plays inside Home's list).
 */
@Composable
private fun LyricBlock(d: Details?, p: Preview, accent: Color, big: Boolean, modifier: Modifier) {
    val lines = remember(d?.lines) { com.wetune.ui2.np.LyricPick.said(d?.lines.orEmpty(), d?.window?.duration ?: 0).map { it.first } } // with a note for each music break
    if (lines.isEmpty()) return
    val current by remember(lines) { derivedStateOf { MomentPick.lineAt(lines, p.pos) } }
    val rest = current.coerceAtLeast(0)
    val roll = remember(lines) { LyricRoll(rest) }
    val reduced = reducedMotion()
    LaunchedEffect(roll, rest, reduced) { roll.to(rest, reduced) }
    val pos = remember(p) { derivedStateOf { p.pos } }
    val colors = remember(accent) { listOf(accent) }
    val blurred = big && blurOthers()
    val together by remember(lines, blurred) { derivedStateOf { if (blurred) LyricPick.together(lines, current, p.pos) else emptySet() } }
    val blurs = if (big) com.wetune.ui.player.rememberBlurSteps() else null
    val base by remember(roll) { derivedStateOf { Math.round(roll.at.value) } }
    val shown = (maxOf(0, base - 2)..minOf(lines.lastIndex, base + 3)).toList()
    val align = if (big) androidx.compose.ui.text.style.TextAlign.Center else androidx.compose.ui.text.style.TextAlign.Start
    fun next(i: Int) = lines.getOrNull(i + 1)?.ms ?: (lines[i].ms + 4_000)
    val gap = if (big) Space2.l else Space2.gutter
    // Romanize and Translate, as in Now Playing's line; the card has no room for the English
    val all = d?.lines.orEmpty()
    val japanese = remember(all) { com.wetune.ui.player.japaneseSong(all) }
    val said = shown.map { i -> key(i) { if (com.wetune.Settings.lyricsRoman) remember(lines[i], com.wetune.Settings.romanKeep, japanese) { com.wetune.ui.player.romanLine(lines[i], japanese) } ?: lines[i] else lines[i] } }
    val tr = com.wetune.translationOf(all, big && com.wetune.Translate.inline, ask = false) as? com.wetune.Translate.State.Done
    val english = remember(all, tr) { tr?.let { all.zip(it.lines).toMap() }.orEmpty() }
    Layout(
        {
            shown.forEachIndexed { n, i -> key(i) { Column(Modifier.fillMaxWidth().lyricLayer(big, blurs, if (blurred) softLine(lines, i, current, together) else null) { kotlin.math.abs(i - roll.at.value) }) {
                val line = said[n]
                val sp = MomentPick.lyricSp(line.text)
                val look = if (i in together) LyricPick.Look.Now else LyricPick.look(i, current, true)
                SungText(
                    line, next(i), look, LyricType.copy(fontSize = sp.sp, lineHeight = (sp * 1.3f).sp, textAlign = align), colors, pos, "",
                    Modifier.fillMaxWidth(), ink = Dark2.text,
                )
                english[lines[i]]?.let { BasicText(it, Modifier.fillMaxWidth().padding(top = Space2.xs), style = MomentEnglish.copy(brush = englishBrush(look, colors, Dark2.text), textAlign = align), maxLines = 2, overflow = TextOverflow.Ellipsis) }
            } } }
        },
        // cut above and below only: a blurred line spreads past the sides
        modifier.drawWithContent { clipRect(left = -Space2.l.toPx(), right = size.width + Space2.l.toPx()) { this@drawWithContent.drawContent() } }.graphicsLayer { alpha = roll.veil.value },
    ) { ms, cs ->
        val ps = ms.map { it.measure(Constraints(maxWidth = cs.maxWidth)) }
        val w = cs.maxWidth; val h = cs.maxHeight
        layout(w, h) {
            val at = roll.at.value
            fun scale(n: Int): Float { // beside the sung line: the small size
                val small = NEXT_SP / MomentPick.lyricSp(said[n].text)
                return 1f + (small - 1f) * kotlin.math.abs(shown[n] - at).coerceAtMost(1f)
            }
            val tops = FloatArray(ps.size)
            for (n in 1 until ps.size) tops[n] = tops[n - 1] + ps[n - 1].height * scale(n - 1) + gap.toPx()
            // what sits in the room's middle: the sung line's, or (too tall for the room) the part of it being sung
            fun middle(n: Int): Float {
                val tall = ps[n].height * scale(n)
                val over = tall - h
                if (over <= 0f) return tops[n] + tall / 2
                val i = shown[n]
                val f = ((p.pos - lines[i].ms).toFloat() / (next(i) - lines[i].ms).coerceAtLeast(1)).coerceIn(0f, 1f)
                return tops[n] + h / 2f + over * f
            }
            val a = shown.indexOf(at.toInt().coerceIn(shown.first(), shown.last())); val b = (a + 1).coerceAtMost(ps.lastIndex)
            val mid = middle(a) + (middle(b) - middle(a)) * (at - shown[a]).coerceIn(0f, 1f)
            ps.forEachIndexed { n, pl ->
                val s = scale(n)
                pl.placeWithLayer(0, 0) {
                    translationY = h / 2f + tops[n] - mid
                    scaleX = s; scaleY = s
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(if (big) 0.5f else 0f, 0f)
                    alpha = MomentPick.lineAlpha(shown[n] - at, big)
                }
            }
        }
    }
}

private const val NEXT_SP = 26f // the lines beside the sung one

private val MomentEnglish = Type2.row.copy(fontSize = 19.sp, lineHeight = 25.sp)
private val LyricType = Type2.title.copy(fontWeight = FontWeight.Bold)

/**
 * A Home card's foot (2026-12-15, the user), in the card over its fade: the song's cover, its title over its artist (the
 * mini player's sizes, never bigger), and on the right two small circles: Play (solid: the whole song from the preview's
 * place, then Now Playing) then Like. A tap elsewhere on the card opens the viewer. Mute is [MuteCorner], top right.
 */
@Composable
internal fun MomentFoot(m: Moment, modifier: Modifier = Modifier, onPlay: () -> Unit) =
    Row(modifier.fillMaxWidth().height(MomentsGeo.ROW.dp), verticalAlignment = Alignment.CenterVertically) {
        val c = T2.c
        val t = m.track
        val thumb = MomentsGeo.THUMB.dp
        // concentric with the card: its corner less the foot's inset
        ArtImage(t.art, Modifier.size(thumb), Shape2.rounded(Shape2.concentric(Shape2.card(LocalScreenCorner.current), MomentsGeo.PAD.dp)), size = thumb)
        Column(Modifier.weight(1f).padding(horizontal = MomentsGeo.GAP.dp)) {
            BasicText(t.title, style = MiniSizes.TITLE.copy(color = c.text), maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicText(t.artist, style = MiniSizes.ARTIST.copy(color = subInk()), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        // Play is Like's twin (2026-12-24, the user: the solid disc read bigger): same circle, same fill, same icon size
        Box(Modifier.size(Space2.touch), contentAlignment = Alignment.Center) {
            Box(Modifier.size(MomentsGeo.BTN.dp).pane(null, (MomentsGeo.BTN / 2).dp))
            IconButton2(Icons2.Play, "Play ${t.title}", size = MomentsGeo.BTN_ICON.dp, onClick = onPlay)
        }
        Box(Modifier.size(Space2.touch), contentAlignment = Alignment.Center) {
            Box(Modifier.size(MomentsGeo.BTN.dp).pane(null, (MomentsGeo.BTN / 2).dp))
            LikeButton(t, size = MomentsGeo.BTN_ICON.dp)
        }
    }

/**
 * A Home card's sound switch (2026-12-15, the user): a tiny circle in its top-right corner, a translucent dark fill (no
 * blur), [MomentsGeo.MUTE_INSET] from the card's edges; unmuted and still buffering, a small arc runs round it.
 */
@Composable
internal fun BoxScope.MuteCorner(muted: Boolean, buffering: Boolean = false, accent: Color = Dark2.text, reduced: Boolean = false, onMute: () -> Unit) {
    val v = MomentsGeo.MUTE.dp
    // the 48 touch target centred on the visual circle, its edge MUTE_INSET from the card's
    Box(Modifier.align(Alignment.TopEnd).padding(MomentsGeo.MUTE_INSET.dp).size(v).wrapContentSize(unbounded = true).size(Space2.touch), contentAlignment = Alignment.Center) {
        Box(Modifier.size(v).pane(null, v / 2))
        IconButton2(if (muted) Icons2.SoundOff else Icons2.Volume, if (muted) "Turn sound on" else "Turn sound off", size = MomentsGeo.MUTE_ICON.dp, onClick = onMute)
        androidx.compose.animation.AnimatedVisibility(buffering, Modifier.size(v), enter = androidx.compose.animation.fadeIn(Motion2.fade()), exit = androidx.compose.animation.fadeOut(Motion2.fade())) {
            Spinner(accent, reduced, Modifier.fillMaxSize())
        }
    }
}

/** A Home card's "New" tag ([NewTag]), top left: level with [MuteCorner], the same inset. The card says it to TalkBack. */
@Composable
internal fun BoxScope.NewCorner(shown: Boolean) =
    androidx.compose.animation.AnimatedVisibility(
        shown, Modifier.align(Alignment.TopStart).padding(MomentsGeo.MUTE_INSET.dp).clearAndSetSemantics {},
        enter = androidx.compose.animation.fadeIn(Motion2.fade()), exit = androidx.compose.animation.fadeOut(Motion2.fade()),
    ) {
        Box(Modifier.heightIn(min = MomentsGeo.MUTE.dp), contentAlignment = Alignment.Center) {
            BasicText(
                "New", Modifier.background(Color.Black.copy(alpha = NewTag.FILL), Shape2.capsule).border(Dp.Hairline, Dark2.separator, Shape2.capsule).padding(horizontal = Space2.s, vertical = Space2.xs),
                style = NewTag.TEXT.copy(color = Color.White), maxLines = 1,
            )
        }
    }

/** The playing card's sound switch. Muted is the session's ([MomentsSound]). */
internal class CardSound {
    val muted: Boolean get() = !MomentsSound.on
    fun toggle() = MomentsSound.toggle(AudioOwner.CARD)
}

/**
 * Moments' sound, one switch for the session (2026-12-14, the user): unmuted on one moment, the next one (a swipe,
 * a Carousel snap, the viewer) plays unmuted too, and muted stays muted. Off when Moments stops without
 * Play. Who paused the main music stays [AudioOwner]'s. Pure but for its state, so it's tested.
 */
internal class SoundSession(private val owner: AudioOwner) {
    var on by mutableStateOf(false)
    /** The music pauses in the same step as the sound comes on (never two songs at once). */
    fun toggle(who: String) { if (!on) owner.claim(who); on = !on }
    /** Turned on by [who] (the viewer opens with sound). */
    fun turnOn(who: String) { owner.claim(who); on = true }
    /** Moments stopped (scrolled off, the app left, the music playing): off; the holders let go as they see it. */
    fun stop() { on = false }
}

internal val MomentsSound = SoundSession(MomentsAudio)

/** Under the foot: the title and the buttons read on a bright cover. */
internal val BottomScrim = Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.55f))

/**
 * The cover with no placeholder fill (ArtImage paints Surface until it loads, which read as a black card): until the
 * picture is in, what's under it shows. [small]: a 96 px decode, the instant base layer.
 */
@Composable
private fun BareArt(art: String?, modifier: Modifier, small: Boolean = false) {
    val ctx = coil3.compose.LocalPlatformContext.current
    val model = remember(art, small) { if (small) coil3.request.ImageRequest.Builder(ctx).data(art).size(96).build() else art }
    coil3.compose.AsyncImage(model, null, modifier, contentScale = androidx.compose.ui.layout.ContentScale.Crop)
}

