package com.wetune.ui2

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.wetune.ui2.kit.HeldSheet
import com.wetune.ui2.kit.Ic2
import com.wetune.ui2.kit.Icons2
import com.wetune.ui2.kit.Sheets

/** The pages row, in nav order: tab switches slide sideways along it. */
enum class Tab2(val label: String, val ic: Ic2) { Home("Home", Icons2.Home), Library("Library", Icons2.Library), Search("Search", Icons2.Search) }

/** Every page of the new shell. [key] identifies it for scroll state and transitions. */
sealed interface Route2 {
    val key: String

    data class Root(val tab: Tab2) : Route2 { override val key get() = "tab:$tab" }
    /** A You-sheet destination (settings group, History, Downloads) (SettingsPages.kt, Pages.kt). */
    data class Group(val id: String, val title: String) : Route2 { override val key get() = "group:$id" }
    /**
     * An album, playlist or artist page (CollectionScreen.kt). [origin]: the tile it was opened from, so its
     * cover grows from there into the header and Back shrinks it home (CoverThread.kt). [fromPlayer]: opened from Now Playing, not the page under it.
     */
    data class Collection(val card: com.wetune.sources.Card, val origin: Origin? = null) : Route2 { override val key get() = "col:${card.browseId}"; var fromPlayer = false }
    /** A Home section's "See all": its songs and / or albums, playlists, artists as one page. [artist]: an artist page's songs or videos. */
    data class Shelf(val title: String, val tracks: List<com.wetune.sources.Track>, val cards: List<com.wetune.sources.Card>, val artist: Boolean = false) : Route2 { override val key get() = "shelf:$title:${tracks.size}:${cards.size}" }
    /** A mood or genre (Home's chips, Search's tiles): its own feed, laid out like Home. [art]: the cover the tapped tile showed, the page's top keeps it. */
    data class Mood(val chip: com.wetune.youtube.YouTube.Chip) : Route2 { override val key get() = "mood:${chip.browseId}:${chip.params}" }
    /** Search's "Moods and genres" See all: every mood and genre YouTube Music offers. */
    data object Moods : Route2 { override val key get() = "moods" }
    /** Your days (DaysPages.kt), opened at the month or year [of]; [at]: the one shown now, kept while the page is in the stack. */
    data class Month(val of: java.time.YearMonth) : Route2 { override val key get() = "month:$of"; var at by mutableStateOf(of) }
    data class Year(val of: java.time.Year) : Route2 { override val key get() = "year:$of"; var at by mutableStateOf(of) }
    /** The 10 most played songs of a month or year (RecapPages.kt). */
    data class Ten(val of: java.time.temporal.TemporalAccessor) : Route2 { override val key get() = "ten:$of" }
    /** A month, a year or a day (YearMonth, Year, LocalDate) as a picture to share (DayShare.kt). */
    data class Share(val of: java.time.temporal.TemporalAccessor) : Route2 { override val key get() = "share:$of" }
    /** YouTube Music sign-in (the old WebView, which carries the cookie logic). */
    data object Login : Route2 { override val key get() = "login" }
    /** Spotify sign-in (for Canvas and lyrics), the old WebView. */
    data object SpotifyLogin : Route2 { override val key get() = "spotify" }
}

/** A settings page: plain text on the page colour, nothing for the glass to show through. */
val Route2.plain: Boolean get() = this is Route2.Group && id in setOf("look", "playback", "account", "storage", "about")

/** Its title is the title bar's, always there; the other pushed pages have theirs on their picture. */
val Route2.barTitle: Boolean get() = plain || this is Route2.Month || this is Route2.Year || this == Route2.Login || this == Route2.SpotifyLogin

/** Dark in either theme: the cover-coloured collection pages, and the picture to share. */
val Route2.alwaysDark: Boolean get() = this is Route2.Collection || this is Route2.Share

/** Its whole page is a field in its cover's (or mood's) colour ([pageTint]): its secondary buttons and cards are a light layer over that ([LocalPageField]). */
val Route2.coverField: Boolean get() = this is Route2.Collection || this is Route2.Shelf || this is Route2.Mood || this is Route2.Group && !plain

/**
 * One back stack per tab, so switching tabs keeps each where it was. Plain state, so it's unit-tested.
 *
 * Sheets: ONE rule. A page opened from a sheet (any sheet: [SheetScope.openPage]) remembers it, and Back from that page brings
 * the sheet back as it was, over the same place. Going elsewhere (a tab, Now Playing: [leave]) forgets every one.
 */
class Nav2 {
    /** The shell's sheets; a new shell starts with none held. */
    var sheets = Sheets(); set(v) { field = v; under.clear() }
    private val under = mutableMapOf<Int, HeldSheet>() // the sheet a page was opened from, by the page's depth in the current tab's stack

    /** The home screen widget was tapped: the shell opens Now Playing once there's a song. */
    var askRoom by mutableStateOf(false)

    /** The user went elsewhere: no sheet comes back. */
    fun leave() { under.clear(); sheets.era++ }

    var tab by mutableStateOf(Tab2.Home); private set
    private val stacks = Tab2.entries.associateWith { mutableStateListOf<Route2>(Route2.Root(it)) }

    /** The tab Search was opened from: Search's tab circle shows it and goes back to it. */
    var lastTab by mutableStateOf(Tab2.Home); private set

    val route: Route2 get() = stacks.getValue(tab).last()
    /** The Search page itself, not a page opened from it: only then is the search field open (2026-12-11, the user). */
    val onSearchPage: Boolean get() = tab == Tab2.Search && route is Route2.Root
    fun stack(t: Tab2): List<Route2> = stacks.getValue(t)
    /** The mood or genre the page on screen was opened in: its own page, or a playlist, album, artist or shelf opened from it. New releases, Charts and Podcasts aren't one. */
    val genre: com.wetune.youtube.YouTube.Chip? get() {
        for (r in stacks.getValue(tab).asReversed()) when (r) {
            is Route2.Mood -> return r.chip.takeIf { linkIcon(it.browseId) === Icons2.Note }
            is Route2.Collection -> if (r.fromPlayer) return null
            is Route2.Shelf -> Unit
            else -> return null
        }
        return null
    }
    val canGoBack: Boolean get() = stacks.getValue(tab).size > 1 || tab != Tab2.Home
    /** [shown]: the page on screen once a slide has settled. Search's tab was left and is out of sight: its search is cleared (2026-12-27, the user); coming back mid-slide keeps it. */
    fun searchGone(shown: Route2): Boolean = tab != Tab2.Search && shown == route

    enum class Move { Push, Pop, Tab }
    var move by mutableStateOf(Move.Tab); private set
    /** The last tab switch's way along the row: 1 to a tab on the right, -1 to the left. */
    var tabStep by mutableIntStateOf(1); private set
    /** Bumped when the current tab is tapped again at its root: the page scrolls to the top. */
    var reselect by mutableIntStateOf(0); private set

    fun push(r: Route2) {
        val s = stacks.getValue(tab)
        if (s.last() == r) return
        move = Move.Push
        s.add(r)
        sheets.opener?.takeIf { it.era == sheets.era }?.let { under[s.size] = it }
    }

    /** Pops the stack; at a root, Search goes back to the tab it came from and Library to Home. False: nothing to do. */
    fun back(): Boolean {
        val s = stacks.getValue(tab)
        return when {
            s.size > 1 -> {
                val from = under.remove(s.size)
                move = Move.Pop; s.removeAt(s.lastIndex)
                from?.let(sheets::restore)
                true
            }
            tab == Tab2.Search -> { select(if (lastTab == Tab2.Search) Tab2.Home else lastTab); true }
            tab != Tab2.Home -> { select(Tab2.Home); true }
            else -> false
        }
    }

    /** Switches tab; the current tab again pops to its root, or at the root asks the page to scroll up. */
    fun select(t: Tab2) {
        leave()
        if (t == tab) {
            val s = stacks.getValue(t)
            if (s.size > 1) { move = Move.Pop; while (s.size > 1) s.removeAt(s.lastIndex) } else reselect++
            return
        }
        if (t == Tab2.Search) lastTab = tab
        move = Move.Tab
        tabStep = if (t.ordinal > tab.ordinal) 1 else -1
        tab = t
    }
}

/** The app's one shell navigation; it outlives rotation. */
internal val ShellNav = Nav2()
