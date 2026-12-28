package com.wetune.ui2

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import com.wetune.sources.Card
import com.wetune.ui2.kit.Sheets

/** What the shell hands every page. */
class PageCtx(
    val listFor: (String) -> LazyListState, val pagePad: PaddingValues, val groupPad: PaddingValues,
    val open: (Card, Origin?) -> Unit, val nav: Nav2, val shell: ShellState, val sheets: Sheets,
    val onCorner: () -> Unit,
)

/** Settings groups (SettingsPages.kt); the other Group ids are song lists (Pages.kt). */
private val SETTINGS = setOf("look", "playback", "account", "storage", "about")

/** One page of the shell, by its route. */
@Composable
internal fun ShellPage(r: Route2, x: PageCtx) {
    val list = x.listFor(r.key)
    when (r) {
        is Route2.Root -> when (r.tab) {
            Tab2.Home -> HomePage(list, x.pagePad, onOpen = x.open, onPush = x.nav::push, onFind = { x.nav.select(Tab2.Search) })
            Tab2.Library -> LibraryPage(list, x.pagePad, onGroup = x.nav::push, onOpen = x.open)
            Tab2.Search -> SearchPage(list, x.pagePad, x.shell, onOpen = x.open, onPush = x.nav::push)
        }
        is Route2.Group ->
            if (r.id in SETTINGS) SettingsGroupPage(r.id, r.title, list, x.groupPad, x.onCorner, onSignIn = { x.nav.push(Route2.Login) }, onSpotify = { x.nav.push(Route2.SpotifyLogin) })
            else GroupPage(r, list, x.groupPad, onOpen = x.open)
        is Route2.Collection -> CollectionPage(r, list, x.groupPad, x.open, x.nav::push, onBack = { x.nav.back() })
        is Route2.Shelf -> ShelfPage(r, list, x.groupPad, x.open)
        is Route2.Mood -> MoodPage(r, list, x.groupPad, x.open, x.nav::push)
        Route2.Moods -> MoodsPage(list, x.groupPad, x.nav::push)
        is Route2.Month -> MonthPage(r, list, x.groupPad, x.nav::push)
        is Route2.Year -> YearPage(r, list, x.groupPad, x.nav::push)
        is Route2.Ten -> TenPage(r, list, x.groupPad, x.nav::push)
        is Route2.Share -> SharePage(r, x.pagePad.calculateTopPadding()) { x.nav.back() }
        Route2.Login -> LoginPage2(x.groupPad) { x.nav.back() }
        Route2.SpotifyLogin -> SpotifyLoginPage2(x.groupPad) { x.nav.back() }
    }
}

/** The title bar's title for a pushed page; null: the page has none (the tab roots). */
internal fun routeTitle(r: Route2): String? = when (r) {
    is Route2.Root -> null
    is Route2.Group -> r.title
    is Route2.Collection -> r.card.title
    is Route2.Shelf -> r.title
    is Route2.Mood -> r.chip.title
    is Route2.Month -> com.wetune.DayText.name(r.at)
    is Route2.Year -> com.wetune.DayText.name(r.at)
    is Route2.Ten -> com.wetune.ui2.moments.RecapPick.name(r.of)
    is Route2.Share -> null // its own top, over the picture
    Route2.Moods -> "Moods and genres"
    Route2.Login -> "Sign in to YouTube Music"
    Route2.SpotifyLogin -> "Sign in to Spotify"
}

/**
 * How pages move along the row: tabs slide whole; a pushed page comes in a third of the way, opaque the whole way (no
 * fade on it); the deeper page draws on top, so Back fades the page you leave over the one under it. The title bar
 * makes the same move, so it travels with its page.
 */
internal fun AnimatedContentTransitionScope<Route2>.pageMove(reduced: Boolean, nav: Nav2): ContentTransform = when {
    reduced -> fadeIn(Motion2.fade()) togetherWith fadeOut(Motion2.fade())
    nav.move == Nav2.Move.Tab -> slideInHorizontally(Motion2.glide()) { it * nav.tabStep } togetherWith slideOutHorizontally(Motion2.glide()) { -it * nav.tabStep }
    nav.move == Nav2.Move.Push -> slideInHorizontally(Motion2.glide()) { it / 3 } togetherWith (slideOutHorizontally(Motion2.glide()) { -it / 3 } + fadeOut(Motion2.fade()))
    else -> slideInHorizontally(Motion2.glide()) { -it / 3 } togetherWith (slideOutHorizontally(Motion2.glide()) { it / 3 } + fadeOut(Motion2.fade()))
}.apply { targetContentZIndex = nav.stack(nav.tab).size.toFloat() }

/** The You sheet. */
internal fun PageCtx.showYou() = sheets.show { YouSheet(onPage = nav::push) }
