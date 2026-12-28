package com.wetune.ui2

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.wetune.Playback
import com.wetune.Video
import com.wetune.sources.Card
import com.wetune.sources.Track
import com.wetune.ui2.kit.*
import com.wetune.youtube.Sync
import kotlinx.coroutines.launch

/*
 * What the phase 6 screens share: the page title, card kinds, opening and playing what a tile holds, the online state
 * and pull to refresh.
 */

/** A page's top (redesign): the title in Hero, 64 tall with 8 more air above, and [trailing] (Home: the avatar that opens the You sheet). */
@Composable
internal fun PageHeader(title: String, trailing: @Composable RowScope.() -> Unit = {}) {
    val c = T2.c
    Row(Modifier.fillMaxWidth().padding(top = Space2.s).height(Space2.row).padding(start = Space2.gutter, end = Space2.xs), verticalAlignment = Alignment.CenterVertically) {
        BasicText(title, Modifier.weight(1f), style = Type2.hero.copy(color = c.text), maxLines = 1, overflow = TextOverflow.Ellipsis)
        trailing()
    }
}

/**
 * Home's logo and avatar, floating (2026-12-17, the user: sticky while the page scrolls): beside the page like the title bars, so
 * they blur what passes under them; only the greeting scrolls away. [list]: Home's, its scroll read in the draw phase.
 */
@Composable
internal fun HomeChrome(bd: Backdrop, list: androidx.compose.foundation.lazy.LazyListState, top: androidx.compose.ui.unit.Dp, onYou: () -> Unit) {
    val d = LocalDensity.current
    val ramp = with(d) { Space2.l.toPx() }
    val behind = { if (list.firstVisibleItemIndex > 0) 1f else (list.firstVisibleItemScrollOffset / ramp).coerceAtMost(1f) }
    // 2026-12-17, the user: a bit smaller once the page scrolls
    val scale = { HomeShrink.scale(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset / d.density) }
    Row(
        // TalkBack reads them first, as when they were in the page
        Modifier.semantics { isTraversalGroup = true; traversalIndex = -1f }.padding(top = top + Space2.s).fillMaxWidth().padding(horizontal = Space2.gutter),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) { AppLogo(bd, behind, scale); Avatar(bd, behind, scale, onYou) }
}

/** How big Home's logo and avatar are as it scrolls. Pure, so it's tested. */
internal object HomeShrink {
    const val SMALL = 0.8f
    const val OVER = 80f // dp of scroll
    val HEAD = Space2.s + Space2.touch // the greeting's row, the list's first item

    /** At [offset] dp into item [index]. */
    fun scale(index: Int, offset: Float): Float {
        val y = when (index) { 0 -> offset; 1 -> HEAD.value + offset; else -> OVER }
        return 1f - (1f - SMALL) * (y / OVER).coerceIn(0f, 1f)
    }
}

/** The avatar in Home's corner: the account photo, else the You glyph on Surface. */
@Composable
private fun Avatar(bd: Backdrop, behind: () -> Float, scale: () -> Float, onClick: () -> Unit) {
    val c = T2.c
    FrostRing(bd, behind, scale, 1f, Modifier.tap(remember { MutableInteractionSource() }, "You", true, onClick = onClick)) {
        val photo = Sync.account?.photo
        if (photo != null) ArtImage(photo, Modifier.size(AVATAR), AVATAR / 2)
        else Box(Modifier.size(AVATAR).background(c.surface, Shape2.capsule), contentAlignment = Alignment.Center) { Icon2(Icons2.You, c.text, Ctl.SMALL) }
    }
}

/**
 * Home's top left (2026-12-11, the user: "add the WeTune logo… the same size as the profile"): the app icon itself (its
 * adaptive layers, the tile and the mark, cropped to the visible circle), in the same frosted ring as the avatar.
 */
@Composable
private fun AppLogo(bd: Backdrop, behind: () -> Float, scale: () -> Float) = FrostRing(bd, behind, scale, 0f, Modifier.semantics { contentDescription = "WeTune" }) {
    Box(Modifier.size(AVATAR).clip(Shape2.capsule), contentAlignment = Alignment.Center) {
        // an adaptive icon is 108 units with 72 visible: 1.5× the circle so the visible part fills it
        val full = AVATAR * 1.5f
        androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(com.wetune.R.drawable.ic_launcher_background), null, Modifier.requiredSize(full))
        androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(com.wetune.R.drawable.ic_launcher_foreground), null, Modifier.requiredSize(full))
    }
}

/**
 * A 48 frosted circle with a 40 picture inset (the logo, the avatar): the in-page buttons' tint and hairline while nothing is under
 * it, easing to the floating title buttons' blurred frost as content passes [behind] (0..1).
 * It draws at [scale] against its outer edge ([edge]: 0 left, 1 right), the touch target staying 48. Both are read when drawn.
 */
@Composable
private fun FrostRing(bd: Backdrop, behind: () -> Float, scale: () -> Float, edge: Float, modifier: Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(
        // the pane is drawn smaller, not scaled: a scaled layer would shift the blur off the page under it
        modifier.size(Space2.touch).glassPanes(bd) { s ->
            val side = s.height * scale()
            listOf(Pane(androidx.compose.ui.geometry.Rect(Offset((s.width - side) * edge, (s.height - side) / 2), androidx.compose.ui.geometry.Size(side, side)), side / 2, behind()))
        },
    ) {
        Box(
            Modifier.matchParentSize().graphicsLayer { scaleX = scale(); scaleY = scaleX; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(edge, 0.5f) },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.matchParentSize().graphicsLayer { alpha = 1f - behind() }.frostButton(Shape2.capsule))
            content()
        }
    }
}


private val AVATAR = 40.dp

/** What a card is, from YouTube's ids and lines. Pure, so it's tested. */
object Kinds {
    fun artist(c: Card) = c.browseId.startsWith("UC") || c.subtitle.startsWith("Artist") || c.browseId.removePrefix("MPLA").startsWith("UC")
    fun album(c: Card) = c.browseId.startsWith("MPRE") || c.subtitle.startsWith("Album") || c.subtitle.startsWith("Single") || c.subtitle.startsWith("EP")
    /** A mix YouTube makes (My Mix, Supermix, an artist's mix): plays as a radio, shown as a mix card. */
    fun mix(c: Card) = c.browseId.removePrefix("VL").startsWith("RD")
    /** A mix's radio id (VL + RDAMVM…, RDEM…, RDTMAK…, RDMM…): it has no browse page, its page is loaded from `next`. Null otherwise (RDCLAK… are real playlists). */
    fun radio(c: Card): String? = c.browseId.removePrefix("VL").takeIf { it != c.browseId && it.startsWith("RD") && !it.startsWith("RDCLAK") }
    fun playlist(c: Card) = !artist(c) && !album(c)
    /** "Album · Anirudh · 2023" from YouTube's "Album • Anirudh • 2023". */
    fun line(sub: String) = sub.replace(" • ", " · ")
}

internal fun artOf(x: Any): String? = when (x) { is Track -> x.art; is Card -> x.art; is Video -> x.track.art; else -> null }
internal fun titleOf(x: Any): String = when (x) { is Track -> x.title; is Card -> x.title; is Video -> x.track.title; else -> "" }

/** The line under a title: who it's by, else what it is; never empty (Continue showed no artist, 2026-12-24). Pure, so it's tested. */
internal fun lineOf(x: Any): String = when (x) {
    is Track -> x.artistLine.ifBlank { x.album }.ifBlank { x.views }.ifBlank { "Song" }
    is Card -> Kinds.line(x.subtitle).ifBlank { when { Kinds.artist(x) -> "Artist"; Kinds.album(x) -> "Album"; Kinds.mix(x) -> "Mix"; else -> "Playlist" } }
    is Video -> lineOf(x.track)
    else -> ""
}

/** Opens a card's page from a cover on this page ([size] and [corner] of that cover, dp), so the cover grows from there. */
@Composable
internal fun opener(onOpen: (Card, Origin?) -> Unit): (Card, Float, Float) -> Unit {
    val page = LocalThreadPage.current
    // an artist's page leads with a wide photo, not a framed cover: no thread to grow into
    return { card, size, corner -> onOpen(card, if (Kinds.artist(card)) null else Origin(page, size, corner)) }
}

/** A row's 48 cover opening its page ([round]: an artist). */
internal fun ((Card, Float, Float) -> Unit).row(card: Card, round: Boolean = Kinds.artist(card)) =
    this(card, RowDims.ART.value, (if (round) RowDims.ART / 2 else RowDims.ART_CORNER).value)

/** A tile's cover of [size] opening its page. */
internal fun ((Card, Float, Float) -> Unit).tile(card: Card, size: androidx.compose.ui.unit.Dp, round: Boolean = Kinds.artist(card)) =
    this(card, size.value, (if (round) size / 2 else Shape2.cover(size)).value)

/** Plays a song or a video; albums, playlists, mixes and artists open their page (its Play button plays). */
internal fun openOrPlay(x: Any, open: (Card) -> Unit) = when (x) {
    is Track -> Playback.playSong(x)
    is Video -> Playback.playSong(x.track)
    is Card -> open(x)
    else -> Unit
}

/** The cover colour while this song plays (not paused: tiles show the playing marker only then). */
@Composable
internal fun playingAccent(id: String?): androidx.compose.ui.graphics.Color? =
    if (id != null && Playback.current?.id == id && Playback.playing) rememberAccent(Playback.current?.art) ?: T2.c.text else null

/** Whether the phone has a network now, following changes. */
@Composable
internal fun rememberOnline(): Boolean {
    val ctx = LocalContext.current
    val cm = remember { ctx.getSystemService(android.net.ConnectivityManager::class.java) }
    fun now() = cm?.activeNetwork?.let { cm.getNetworkCapabilities(it) }?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    var online by remember { mutableStateOf(now()) }
    DisposableEffect(cm) {
        val cb = object : android.net.ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: android.net.Network) { online = true }
            override fun onLost(network: android.net.Network) { online = now() }
        }
        runCatching { cm?.registerDefaultNetworkCallback(cb) }
        onDispose { runCatching { cm?.unregisterNetworkCallback(cb) } }
    }
    return online
}

/** An empty or failed state: a title, a line, and an optional action. */
@Composable
internal fun Note(title: String, body: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) {
    val c = T2.c
    Column(modifier.fillMaxWidth().padding(horizontal = Space2.gutter, vertical = Space2.l), verticalArrangement = Arrangement.spacedBy(Space2.xs)) {
        BasicText(title, style = Type2.title.copy(color = c.text))
        BasicText(body, style = Type2.secondary.copy(color = c.text2))
        if (action != null) TextButton2(action, Modifier.offset(x = -Space2.s), onClick = onAction)
    }
}

/**
 * Pull down at the top of a list to refresh: the list follows the finger with resistance, a tick past the threshold,
 * then a spinner while [refreshing], in the gap that opens [below] the page's top. What must stay put while pulling lies
 * outside [content]. Read only in layer and draw, so pulling never recomposes the list.
 */
@Composable
internal fun PullRefresh2(refreshing: Boolean, onRefresh: () -> Unit, below: androidx.compose.ui.unit.Dp, content: @Composable BoxScope.() -> Unit) {
    val c = T2.c
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val threshold = with(LocalDensity.current) { (Space2.xxl + Space2.l).toPx() }
    var pull by remember { mutableFloatStateOf(0f) }
    val busy by rememberUpdatedState(refreshing)
    val refresh by rememberUpdatedState(onRefresh)
    fun settle(to: Float) = scope.launch { animate(pull, to, animationSpec = Motion2.glide()) { v, _ -> pull = v } }
    LaunchedEffect(refreshing) { if (refreshing) settle(threshold * PullGap.HOLD) else if (pull > 0f) settle(0f) }
    val connection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y >= 0f || pull <= 0f || busy) return Offset.Zero
                val take = maxOf(available.y, -pull)
                pull += take
                return Offset(0f, take)
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y <= 0f || busy) return Offset.Zero
                val before = pull
                pull += available.y * 0.5f * (1f - (pull / (threshold * 2.2f)).coerceIn(0f, 0.85f))
                if (before < threshold && pull >= threshold) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                return Offset(0f, available.y)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (pull <= 0f || busy) return Velocity.Zero
                if (pull >= threshold) refresh() else settle(0f)
                return available
            }
        }
    }
    Box(Modifier.fillMaxSize().nestedScroll(connection)) {
        Box(Modifier.fillMaxSize().graphicsLayer { translationY = pull }) { content() }
        val spin = if (refreshing) rememberInfiniteTransition(label = "spin").animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "spin").value else 0f
        Box(
            Modifier.align(Alignment.TopCenter).graphicsLayer {
                alpha = PullGap.alpha(pull, size.height, threshold)
                translationY = PullGap.top(pull, size.height, below.toPx())
                rotationZ = if (busy) spin else pull
            },
        ) { Spinner(c.text, Ctl.ICON, if (refreshing) null else (pull / threshold).coerceIn(0f, 1f) * 0.85f) }
    }
}

/** The spinner in the gap a pull opens (px). Pure, so it's tested. */
internal object PullGap {
    const val HOLD = 0.8f // of the threshold: how far the page stays down while refreshing

    /** The top of a spinner [size] tall, centred in the gap of [pull] under [below]. */
    fun top(pull: Float, size: Float, below: Float): Float = below + (pull - size) / 2

    /** It shows only once the gap holds it, in full where it rests. */
    fun alpha(pull: Float, size: Float, threshold: Float): Float = ((pull - size) / (threshold * HOLD - size)).coerceIn(0f, 1f)
}

/** Home's greeting: by the hour, and your first name. Pure, so it's tested. */
object Greeting {
    fun of(hour: Int): String = when (hour) { in 5..11 -> "Good morning"; in 12..16 -> "Good afternoon"; else -> "Good evening" }
    fun first(name: String?): String? = name?.trim()?.split(' ')?.firstOrNull()?.takeIf { it.isNotBlank() }
}

/** Home's top, beside the logo (2026-12-11, the user): the time-of-day greeting small over your first name; no name, the greeting alone. */
@Composable
internal fun HomeGreeting(modifier: Modifier = Modifier) {
    val c = T2.c
    val name = Greeting.first(Sync.account?.name)
    val hello = remember { Greeting.of(java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)) }
    Column(modifier, verticalArrangement = Arrangement.Center) {
        // between the pinned logo and avatar: narrow with large text, a size down so "Good afternoon" stays whole
        val room = bottomRowWidth() - 2 * (Space2.touch + Space2.m).value
        val small = narrowScreen() && GREETING * LocalDensity.current.fontScale > room
        if (name == null) BasicText(hello, style = (if (small) Type2.row else Type2.title).copy(color = c.text), maxLines = 1, overflow = TextOverflow.Ellipsis)
        else {
            BasicText(hello, style = Type2.secondary.copy(color = c.text2), maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicText(name, style = Type2.title.copy(color = c.text), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private const val GREETING = 157f // "Good afternoon" in Title at font scale 1

/** The app's name as a wordmark (Home's top left): Geist bold, tight; the app has no separate logo artwork. */
@Composable
internal fun Wordmark() = BasicText("WeTune", style = Type2.title.copy(color = T2.c.text, fontSize = 24.sp, lineHeight = 28.sp, letterSpacing = (-0.03f).em))
