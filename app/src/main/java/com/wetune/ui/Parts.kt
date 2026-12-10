package com.wetune.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.wetune.sources.Card
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// ---- loading ------------------------------------------------------------------------------------------------------

/** A value fetched off the main thread; keeps the last good value while a retry or refresh runs. */
@Stable
class Loaded<T>(initial: T?) {
    var value by mutableStateOf(initial)
    var error by mutableStateOf<String?>(null)
    var tick by mutableIntStateOf(0)
    fun retry() { error = null; tick++ }
}

/** Fetches [fetch] on IO when [key] changes (or on retry). [initial] shows at once (a cache), then gets replaced. */
@Composable
fun <T> load(key: Any, initial: T? = null, fetch: () -> T): Loaded<T> {
    val l = remember(key) { Loaded(initial) }
    LaunchedEffect(key, l.tick) {
        runCatching { withContext(Dispatchers.IO) { fetch() } }
            .onSuccess { l.value = it; l.error = null }
            .onFailure { if (l.value == null) l.error = it.message ?: "Something went wrong" }
    }
    return l
}

/** Skeleton block: a soft sweep every 1.4 s, drawn in the draw phase only (no recomposition). */
@Composable
fun Modifier.shimmer(radius: Dp = Radius.small): Modifier {
    val c = WT.c
    val t = rememberInfiniteTransition(label = "shimmer")
    val x = t.animateFloat(-1f, 2f, infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart), label = "x")
    return drawBehind {
        val w = size.width
        drawOutline(Radius.shape(radius).createOutline(size, layoutDirection, this),
            Brush.linearGradient(listOf(c.surface, c.surfaceHigh.copy(alpha = 0.6f), c.surface), start = androidx.compose.ui.geometry.Offset(w * x.value - w, 0f), end = androidx.compose.ui.geometry.Offset(w * x.value, 0f)),
        )
    }
}

/** Skeleton of a song row at its exact final size. */
@Composable
fun SkeletonRow() = Row(Modifier.fillMaxWidth().height(Rows.two).padding(horizontal = Space.l), verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.size(48.dp).shimmer())
    Spacer(Modifier.width(Space.m))
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.s)) {
        Box(Modifier.fillMaxWidth(0.6f).height(13.dp).shimmer())
        Box(Modifier.fillMaxWidth(0.4f).height(11.dp).shimmer())
    }
}

/** Centered empty / offline message with an optional action (R11-A11). */
@Composable
fun EmptyState(ic: Ic, title: String, text: String, action: String? = null, modifier: Modifier = Modifier, onAction: () -> Unit = {}) {
    val c = WT.c
    Column(modifier.fillMaxWidth().padding(horizontal = Space.xxl, vertical = Space.xxxl), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(72.dp).background(c.surface, Radius.Container), contentAlignment = Alignment.Center) { Icon(ic, c.onSecondary, 30.dp) }
        Spacer(Modifier.height(Space.l))
        Txt(title, Type.title.copy(textAlign = TextAlign.Center), lines = 2)
        Spacer(Modifier.height(Space.s))
        Txt(text, Type.body.copy(textAlign = TextAlign.Center), color = c.onSecondary, lines = 3)
        if (action != null) {
            Spacer(Modifier.height(Space.l))
            Box(Modifier.height(Rows.target).clip(Radius.Control).background(c.primary).press(action, shape = Radius.Control, onClick = onAction).padding(horizontal = Space.xl), contentAlignment = Alignment.Center) {
                Txt(action, Type.button, color = c.onPrimary)
            }
        }
    }
}

@Composable
fun Failed(message: String, onRetry: () -> Unit) = EmptyState(Icons.Alert, "Couldn't load", message, "Try again", onAction = onRetry)

// ---- page chrome --------------------------------------------------------------------------------------------------

/** Large page title row (34 / 800) with optional trailing buttons. */
@Composable
fun PageTitle(title: String, trailing: @Composable RowScope.() -> Unit = {}) =
    Row(Modifier.fillMaxWidth().padding(start = Space.l, end = Space.m, top = Space.l), verticalAlignment = Alignment.CenterVertically) {
        Txt(title, Type.largeTitle, Modifier.weight(1f))
        trailing()
    }

/**
 * Small centred title bar that fades in once the large title scrolls away (R11-A02). Alpha is read in the draw phase,
 * so scrolling never recomposes it. Near-solid: pages are the blur source, so a bar inside them can't blur them.
 */
@Composable
/** No page title when scrolled (the user doesn't want one): only a soft fade behind the status bar so its icons stay readable over content. [title] is unused, kept for call sites. */
@Suppress("UNUSED_PARAMETER")
fun CollapsedBar(title: String, state: LazyListState) {
    val c = WT.c
    val fade = remember(c) { Brush.verticalGradient(listOf(c.bg.copy(alpha = 0.85f), c.bg.copy(alpha = 0f))) }
    Box(
        Modifier.fillMaxWidth()
            .graphicsLayer { alpha = if (state.firstVisibleItemIndex > 0) 1f else (state.firstVisibleItemScrollOffset / 120f).coerceIn(0f, 1f) }
            .background(fade).statusPad().height(Space.l),
    )
}

/** Scrolls [state] to the top when the current tab is tapped again (not when the page is merely re-shown). */
@Composable
fun ReselectToTop(state: LazyListState) {
    val start = remember { Nav.reselect }
    LaunchedEffect(Nav.reselect) { if (Nav.reselect != start) state.animateScrollToItem(0) }
}

/** "‹ Back" link row used on pushed pages (R11-A10). */
@Composable
fun BackLink(label: String) = Row(
    Modifier.padding(start = Space.s, top = Space.xs).height(Rows.target).press("Back to $label") { Nav.back() },
    verticalAlignment = Alignment.CenterVertically,
) {
    Icon(Icons.Back, WT.c.on, 20.dp)
    Txt(label, Type.body.copy(fontSize = TextSize.headline))
}

/** Album / playlist / artist as a list row (Library, search results). */
@Composable
fun CardRow(card: Card, onClick: () -> Unit) {
    val round = card.subtitle.startsWith("Artist") || card.browseId.startsWith("UC")
    Row(
        Modifier.fillMaxWidth().height(Rows.two).press(card.title, onClick = onClick).padding(horizontal = Space.l),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.m),
    ) {
        Cover(card.art, 56.dp, if (round) 28.dp else Radius.small)
        Column(Modifier.weight(1f)) {
            Txt(card.title, Type.row)
            if (card.subtitle.isNotEmpty()) Txt(card.subtitle, Type.sub, color = WT.c.onSecondary)
        }
    }
}

/** Segmented control (R11-A03): one solid primary highlight that glides to the selected segment. */
@Composable
fun Segments(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val c = WT.c
    // where the highlight is, in segments (0 = first); it slides there instead of jumping
    val at by androidx.compose.animation.core.animateFloatAsState(selected.toFloat(), Motion.small(), label = "segment")
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxWidth().padding(horizontal = Space.l).glass(Radius.Control).padding(Space.xs)) {
        val gap = Space.xs
        val w = (maxWidth - gap * (options.size - 1)) / options.size
        Box(Modifier.offset { androidx.compose.ui.unit.IntOffset(((w + gap) * at).roundToPx(), 0) }.size(w, SEGMENT_H).clip(Radius.Small).background(c.primary)) // 14 − 4 → 10
        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
            options.forEachIndexed { i, o ->
                val on = i == selected
                // the label turns as the highlight passes under it
                val cover = (1f - kotlin.math.abs(at - i)).coerceIn(0f, 1f)
                Box(
                    Modifier.weight(1f).height(SEGMENT_H).clip(Radius.Small)
                        .semantics { role = Role.Tab; this.selected = on }.press(o, shape = Radius.Small) { onSelect(i) },
                    contentAlignment = Alignment.Center,
                ) { Txt(o, Type.caption, Modifier.padding(horizontal = Space.xs).shrinkToFit(), color = androidx.compose.ui.graphics.lerp(c.on, c.onPrimary, cover)) }
            }
        }
    }
}

/** A segment's height: 40 dp, inside a 48 dp track. */
private val SEGMENT_H = 40.dp

/** Grey caption above a settings group. */
@Composable
fun Caption(text: String) = Txt(text.uppercase(), Type.sub, Modifier.padding(start = Space.xxl, top = Space.xl, bottom = Space.s), color = WT.c.onSecondary)

/** Single-line text field for sheets and settings. */
@Composable
fun Field(value: String, onChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier, password: Boolean = false, keyboard: KeyboardOptions = KeyboardOptions.Default, actions: androidx.compose.foundation.text.KeyboardActions = androidx.compose.foundation.text.KeyboardActions.Default) {
    val c = WT.c
    BasicTextField(
        value, onChange, singleLine = true, textStyle = Type.body.copy(color = c.on),
        cursorBrush = SolidColor(c.on),
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = if (password) keyboard.copy(keyboardType = KeyboardType.Password) else keyboard,
        keyboardActions = actions,
        modifier = modifier.fillMaxWidth().height(Rows.target).glass(Radius.Control),
        decorationBox = { inner ->
            Box(Modifier.padding(horizontal = Space.l), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) Txt(placeholder, Type.body, color = c.onSecondary)
                inner()
            }
        },
    )
}

/** Sheet title + rows. */
@Composable
fun SheetTitle(text: String) = Txt(text, Type.headline, Modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = Space.s))

@Composable
fun MenuRow(ic: Ic?, text: String, enabled: Boolean = true, onClick: () -> Unit) {
    val c = WT.c
    Row(
        Modifier.fillMaxWidth().height(Rows.one).then(if (enabled) Modifier.press(text) { Sheet.hide(); onClick() } else Modifier.graphicsLayer { alpha = 0.45f })
            .padding(horizontal = Space.l),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.l),
    ) {
        Box(Modifier.size(22.dp)) { if (ic != null) Icon(ic, c.on, 22.dp) } // an empty slot keeps the text aligned
        Txt(text, Type.body)
    }
}

/** The account's photo (or the You icon when signed out) for a page title's right end; opens the You tab. */
@Composable
fun ProfileButton() {
    val c = WT.c
    val a = com.wetune.youtube.Sync.account
    Box(Modifier.size(Rows.target).press(if (a != null) "Profile: ${a.name}" else "Profile") { Nav.select(Tab.You) }, contentAlignment = Alignment.Center) {
        if (a?.photo != null) Cover(a.photo, 34.dp, 17.dp, description = null)
        else Box(Modifier.size(34.dp).glass(CircleShape), contentAlignment = Alignment.Center) { Icon(Icons.You, c.on, 18.dp) }
    }
}

/** A settings page's top bar: back, then this page's own title (not the page you came from). */
@Composable
fun BackTitle(title: String) = Row(Modifier.padding(start = Space.xs, top = Space.xs, end = Space.l).height(Rows.one), verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.size(Rows.target).press("Back") { Nav.back() }, contentAlignment = Alignment.Center) { Icon(Icons.Back, WT.c.on, 20.dp) }
    Txt(title, Type.title)
}

/**
 * Room for the status bar, measured as if it were always shown: Now Playing can hide the bar without anything behind
 * it moving.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun Modifier.statusPad(): Modifier = windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.statusBarsIgnoringVisibility)

/** The status bar's height (always-shown measure), for a list's top content padding so the list scrolls under the bar. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun statusTop(): androidx.compose.ui.unit.Dp =
    androidx.compose.foundation.layout.WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding()

