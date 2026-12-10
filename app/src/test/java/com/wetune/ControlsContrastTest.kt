package com.wetune

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import com.wetune.ui.Dark
import com.wetune.ui.Light
import com.wetune.ui.contrast
import com.wetune.ui.liftToContrast
import com.wetune.ui.player.Backdrops
import com.wetune.ui.player.behindControls
import com.wetune.ui.player.controlsArea
import com.wetune.ui.player.coverTones
import com.wetune.ui.player.liftTone
import com.wetune.ui.player.readableAccent
import com.wetune.ui.player.readableOn
import com.wetune.ui.player.threadStops
import com.wetune.ui.player.SungColors
import com.wetune.ui.player.sungStops
import com.wetune.ui.player.veilFor
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every background × cover × theme × card: the controls' ink reads at 4.5:1 (text) and 3:1 (icons, track) everywhere under them. */
class ControlsContrastTest {
    // a cover's five samples (four corners, bottom edge)
    private val covers = mapOf(
        "light" to List(5) { Color(0xFFE8C547) },
        "dark" to List(5) { Color(0xFF1A2340) },
        "pastel" to listOf(Color(0xFFF4C2D7), Color(0xFFC2E0F4), Color(0xFFF4C2D7), Color(0xFFD7F4C2), Color(0xFFF4E2C2)),
        "near-white" to List(5) { Color(0xFFF7F7F5) },
        "busy" to listOf(Color.Black, Color.White, Color(0xFFFF2D55), Color.White, Color(0xFF808080)),
    )

    private fun cards(dark: Boolean, cs: List<Color>) = mapOf(
        "none" to Color.Transparent,
        "frosted" to (if (dark) Dark else Light).frost.copy(alpha = 0.6f),
        "white 30%" to Color.White.copy(alpha = 0.3f),
        "black 50%" to Color.Black.copy(alpha = 0.5f),
        "dominant 50%" to coverTones(cs)!!.second.copy(alpha = 0.5f),
        "black card" to Color(0xFF101011),
    )

    @Test fun everyCombinationReads() {
        val fails = mutableListOf<String>()
        for ((style, _) in Backdrops) for ((name, cs) in covers) for (dark in listOf(true, false)) for ((card, tint) in cards(dark, cs)) {
            val b = behindControls(style, cs, dark, card = tint)
            val c = readableOn(if (dark) Dark else Light, b)
            val at = "$style / $name / ${if (dark) "dark" else "light"} / $card"
            // every spot of the controls area, as drawn: backdrop, veil, card, scrim, a tile's faint ink fill
            val bg = if (dark) Dark.bg else Light.bg
            val spots = controlsArea(style, cs, bg).map { p -> c.on.copy(alpha = 0.1f).compositeOver(b.scrim.compositeOver(tint.compositeOver(veilFor(cs, dark).compositeOver(p)))) }
            check(at, c, b, cs, spots, fails)
        }
        assertTrue(fails.joinToString("\n"), fails.isEmpty())
    }

    /** The ink, quieter text, accent, seek and every sung colour on each of [spots], as drawn. */
    private fun check(at: String, c: com.wetune.ui.WeColors, b: com.wetune.ui.player.Behind, cs: List<Color>, spots: List<Color>, fails: MutableList<String>) {
        for (s in spots) {
            if (contrast(c.on, s) < 4.5f) fails += "$at: text ${contrast(c.on, s)}"
            if (contrast(c.onSecondary, s) < 4.5f) fails += "$at: secondary ${contrast(c.onSecondary, s)}"
            if (contrast(c.onTertiary, s) < 3f) fails += "$at: tertiary ${contrast(c.onTertiary, s)}"
            val accent = readableAccent(coverTones(cs)!!.first, b)
            if (contrast(accent, s) < 4.5f) fails += "$at: accent ${contrast(accent, s)}"
            val seek = liftToContrast(liftTone(coverTones(cs)!!.first, !b.light), b.bg, c.on, 3f)
            if (contrast(seek, s) < 3f) fails += "$at: seek ${contrast(seek, s)}"
            threadStops(cs, b.bg, !b.light).forEach { if (contrast(it, s) < 4.5f) fails += "$at: lyric stop ${contrast(it, s)}" }
            // every Title and sung line choice (White is the plain text above)
            for ((key, _) in SungColors) sungStops(key, cs, b.bg, !b.light)?.forEach { if (contrast(it, s) < 4.5f) fails += "$at: sung $key ${contrast(it, s)}" }
        }
    }

    /**
     * Every card material × background × cover × theme × cover hue: the ink reads on the tint (top and bottom) over every
     * spot under it (the veiled backdrop, and the cover the frost blur samples), with no grey scrim added.
     */
    @Test fun everyMaterialReads() {
        val fails = mutableListOf<String>()
        val hues = listOf(null, Color(0xFFFF2D55), Color(0xFF2E7D32), Color(0xFF1E5BFF), Color(0xFFFFD60A))
        for (m in listOf("frost", "pigment")) for ((style, _) in Backdrops) for ((name, cs) in covers) for (dark in listOf(true, false)) for (hue in hues) {
            val at = "$m / $style / $name / ${if (dark) "dark" else "light"} / hue $hue"
            val tone = com.wetune.ui.player.materialTone(m, style, cs, hue, dark)!!
            val under = com.wetune.ui.player.underCard(m, style, cs, dark)
            val b = com.wetune.ui.player.materialBehind(m, style, cs, dark, tone)
            if (b.scrim.alpha > 0f) fails += "$at: needed a scrim ${b.scrim.alpha}"
            if (m == "pigment" && (tone.top.alpha < 1f || tone.bottom.alpha < 1f)) fails += "$at: pigment not opaque"
            if (m == "frost" && tone.top.alpha !in 0.41f..1f) fails += "$at: frost alpha ${tone.top.alpha}" // 0.42, stored in 8 bits
            val c = readableOn(if (dark) Dark else Light, b)
            val spots = under.flatMap { u -> listOf(tone.top, tone.bottom).map { c.on.copy(alpha = 0.1f).compositeOver(b.scrim.compositeOver(it.compositeOver(u))) } }
            check(at, c, b, cs, spots, fails)
        }
        assertTrue("${fails.size} fails\n" + fails.take(40).joinToString("\n"), fails.isEmpty())
    }

    @Test fun cardOffHasNoToneAndTintReachesSolid() {
        assertTrue(com.wetune.ui.player.materialTone("none", "gradient", covers["light"], null, true) == null)
        assertTrue(com.wetune.ui.player.materialFor(30) == "pigment" && com.wetune.ui.player.materialFor(31) == "frost")
        val solid = com.wetune.ui.player.materialTone("frost", "gradient", covers["pastel"], null, true, tint = 1f)!!
        assertTrue(solid.top.alpha > 0.99f && solid.bottom.alpha > 0.99f)
        val clear = com.wetune.ui.player.materialTone("frost", "gradient", covers["pastel"], null, true)!!
        assertTrue(clear.top.alpha < solid.top.alpha)
    }

    @Test fun calmBackdropsNeedNoScrim() {
        // a dark cover on a dark theme, or anything on the black card, is left as it is
        for ((style, _) in Backdrops) {
            assertTrue(style, behindControls(style, covers["dark"], true, Color.Transparent).scrim.alpha == 0f)
            assertTrue(style, behindControls(style, covers["near-white"], true, Color(0xFF101011)).scrim.alpha == 0f)
        }
    }
}

/** The old Sung line setting's values are still Title and sung line choices: Cover gradient → Gradient, White → White. */
class SungColourMigrationTest {
    @Test fun oldValuesKeepTheirMeaning() {
        assertTrue(SungColors.first() == ("cover" to "Gradient"))
        assertTrue(SungColors.any { it == ("white" to "White") })
        assertTrue(SungColors.size == 4) // gradient, white and two cover colours
        val cs = listOf(Color(0xFFFF2D55), Color(0xFF1A2340), Color(0xFFE8C547), Color(0xFF808080), Color(0xFF2E7D32))
        assertTrue(sungStops("white", cs, Color.Black, true) == null) // plain text
        assertTrue(sungStops("cover", cs, Color.Black, true)!!.size >= 2) // a gradient
        assertTrue(sungStops("gone-key", cs, Color.Black, true) == sungStops("cover", cs, Color.Black, true)) // unknown → Gradient
    }
}

/** The "Playing from" header's shade: none on a dark cover top, the cover's own deep hue (never plain black) on a bright one. */
class HeaderShadeTest {
    @Test fun onlyWhereNeeded() {
        assertTrue(com.wetune.ui.player.headerShade(List(5) { Color(0xFF1A2340) }).second == 0f)
        val (tone, a) = com.wetune.ui.player.headerShade(List(5) { Color(0xFFE8C547) })
        assertTrue(a > 0f && a <= 0.6f)
        assertTrue(tone.red > tone.blue) // yellow's hue, deep
        assertTrue(com.wetune.ui.player.headerShade(null).second == 0f)
    }
}
