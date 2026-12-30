package com.wetune

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import com.wetune.sources.Card
import com.wetune.ui.contrast
import com.wetune.ui2.*
import com.wetune.ui2.kit.lighter
import com.wetune.ui2.kit.onCard
import com.wetune.ui2.np.B3
import com.wetune.ui2.np.NpStyleLook
import com.wetune.youtube.YouTube
import org.junit.Assert.*
import org.junit.Test

/** 2026-12-29, the user: the secondary buttons and cards on album, artist and playlist pages are a lighter version of the cover's colour, never darker, and see-through, never opaque; so are Now Playing's. */
class RaisedSurfaceTest {
    /** Every hue, from black to bright and grey to vivid, as the pages' two kinds of field. */
    private fun grounds(dark: Boolean) = (0 until 360 step 5).flatMap { h ->
        listOf(0f, 0.2f, 0.4f, 1f).flatMap { s -> listOf(0f, 0.04f, 0.1f, 0.25f, 0.5f).map { l -> Accent2.field(Color.hsl(h.toFloat(), s, l).toArgb(), dark) } } + Accent2.page(h.toFloat(), dark)
    } + Accent2.pageOf(0xFF808080.toInt(), dark) + if (dark) samples else emptyList()

    /** The pages of the user's samples: red, sky, lilac, dark grey, black. */
    private val samples = listOf(0xFFBB151A, 0xFF539ED5, 0xFF8977B5, 0xFF3D3D3D, 0xFF000000, 0xFFC91527, 0xFF807E7E).map { Accent2.field(it.toInt(), dark = true) }

    /** [ink] on [s], a surface over [page]: 4.5:1, or [of] what it has on the page itself. */
    private fun reads(at: String, ink: Color, s: Color, page: Color, need: Float = 4.5f, of: Float = 0.74f) =
        assertTrue("$at ${contrast(ink.compositeOver(s), s)} of ${contrast(ink, page)}", contrast(ink.compositeOver(s), s) >= minOf(need, of * contrast(ink.copy(alpha = 1f), page)))

    @Test fun seeThroughLighterThanThePageAndTheInksRead() {
        for (c in listOf(Dark2, Light2)) for (page in grounds(c.dark)) {
            val rest = lighter(c, page); val pressed = lighter(c, page, pressed = true)
            val card = rest.compositeOver(page)
            val down = pressed.compositeOver(page)
            val at = "${c.dark} $page"; val ink = com.wetune.ui2.np.NpLook.inks(c, page)
            for (s in listOf(rest, pressed)) assertTrue("$at ${s.alpha}", s.alpha <= if (!c.dark) 0.65f else if (contrast(c.fill.compositeOver(page), page) >= 1.12f) 0.165f else 0.35f) // more only where 10 % can't be seen: a neon blue page
            assertTrue(at, card.luminance() > page.luminance() && down.luminance() > page.luminance())
            assertTrue("$at ${contrast(card, page)}", contrast(card, page) >= if (c.dark) 1.12f else 1.08f)
            assertNotEquals(at, card, down)
            reads(at, ink.text, card, page)
            reads(at, ink.text, down, page, 4f, 0.69f) // while the finger is on it: 16 % white leaves 70 % of the brightest pages' contrast (3.4:1 on a yellow)
            // a circle on the card: a step lighter again, its icon a mark (3:1)
            val circle = rest.compositeOver(card)
            assertTrue(at, circle.luminance() > card.luminance())
            reads(at, ink.text, circle, card, 3f)
        }
    }

    /** Now Playing's buttons, and its quality badge: the glass's own see-through amount, on a flat field exactly as light as the buttons beside it. */
    @Test fun nowPlayingsAreSeeThroughAndLighter() {
        assertEquals(0.08f, B3.fill(false, Dark2.bg).alpha, 0.003f); assertEquals(0.14f, B3.fill(true, Dark2.bg).alpha, 0.003f)
        for (page in grounds(true) + com.wetune.ui2.kit.HazeMath.LIGHTEST) {
            val button = B3.fill(false, page).compositeOver(page)
            val badge = NpStyleLook.badge(page)
            assertEquals(Glass2.TINT_ALPHA, badge.alpha, 0.003f)
            val seen = badge.compositeOver(page)
            for ((a, b) in listOf(seen.red to button.red, seen.green to button.green, seen.blue to button.blue)) assertEquals("$page", b, a, 0.01f)
            for (s in listOf(button, seen)) { assertTrue("$page", s.luminance() > page.luminance()); reads("$page", Dark2.text, s, page) }
            assertTrue("$page", frostTint(Dark2, null, 0f).compositeOver(page).luminance() < seen.luminance()) // the plain dark frost never gets that light
        }
    }

    /** The inks a card wears: 4.5:1, or plain white, title and small text alike (the title is semibold and larger); and a page's captions 3:1. */
    @Test fun smallTextReads() {
        val least = HashMap<String, Pair<Float, Color>>()
        for (c in listOf(Dark2, Light2)) for (page in grounds(c.dark)) {
            val ink = com.wetune.ui2.np.NpLook.inks(c, page); val card = lighter(c, page).compositeOver(page)
            val onCard = ink.onCard(page)
            for ((name, i, s) in listOf(Triple("card title", onCard.text, card), Triple("card line", onCard.text2, card), Triple("card caption", onCard.text3, card), Triple("page title", ink.text, page), Triple("page line", Accent2.softer(ink.text, page), page), Triple("page caption", ink.text3, page))) {
                val at = contrast(i.compositeOver(s), s)
                assertTrue("$name $page $i $at", at >= if (s == page) (if (name == "page caption") 3f else 4.5f) else if (i == Color.White) 3.95f else 4.5f)
                val key = "${if (c.dark) "dark" else "light"} $name"
                if (at < (least[key]?.first ?: 99f)) least[key] = at to page
            }
            assertTrue("$page", contrast(onCard.text, card) >= contrast(onCard.text2.compositeOver(card), card)) // the title is never the weaker
        }
        println("SMALL TEXT least " + least.toSortedMap().map { (k, v) -> "$k ${v.first} on #${Integer.toHexString(v.second.toArgb())}" })
    }

    @Test fun keepsTheCoversHueAndStaysUnderPlay() {
        for (page in grounds(true)) {
            val card = lighter(Dark2, page).compositeOver(page)
            if (Accent2.greyish(page.toArgb())) { assertTrue("$page", maxOf(card.red, card.green, card.blue) - minOf(card.red, card.green, card.blue) < 0.1f); continue }
            val off = Accent2.apart(card.toArgb(), page.toArgb())
            assertTrue("$page $off", off < 18f)
            Accent2.button(page, true)?.let { assertTrue("$page", contrast(it, card) >= 2.2f) } // Play and Follow stay far lighter
        }
    }

    @Test fun onlyCoverColouredPages() {
        val card = Card("MPREx", "Album", "Album • A • 2024", null)
        for (r in listOf(Route2.Collection(card), Route2.Shelf("All", emptyList(), emptyList()), Route2.Mood(YouTube.Chip("Chill", "b", "p")), Route2.Group("liked", "Liked songs"))) assertTrue("$r", r.coverField)
        for (r in Tab2.entries.map { Route2.Root(it) } + listOf(Route2.Group("look", "Look"), Route2.Moods, Route2.Login)) assertFalse("$r", r.coverField)
    }
}
