package com.wetune

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import com.wetune.ui.CoverTone
import com.wetune.ui.contrast
import com.wetune.ui2.Accent2
import com.wetune.ui2.Colors2
import com.wetune.ui2.Dark2
import com.wetune.ui2.Light2
import com.wetune.ui2.washAt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** One cover, one colour, outside Now Playing (2026-12-29, the user: "same cover, 2 different color"). */
class OneCoverColourTest {
    private val main = File("src/main/java/com/wetune")

    /** Every colour comes from CoverTone's foot or hues: nothing outside Now Playing asks for the cover's heaviest colour or a blurred copy's average. */
    @Test fun nothingElsePicksAColour() {
        assertTrue(main.isDirectory)
        val other = Regex("""CoverTone\.(of|cached|dominant|average)\(|rememberSongTint\(|Palette\.from|\.avg\b""")
        val may = mapOf(
            "ui2/Tokens.kt" to "loads the hues",
            "ui2/kit/BlurBackdrop.kt" to "Now Playing's backdrop",
            "ui2/kit/CoverStack.kt" to "Now Playing's cover",
        )
        val bad = main.walk().filter { it.extension == "kt" }.map { it.relativeTo(main).invariantSeparatorsPath to it.readText() }
            .filter { (f, t) -> !f.startsWith("ui2/np/") && f != "ui/CoverTone.kt" && f !in may && other.containsMatchIn(t) }.map { it.first }.toList()
        assertEquals(emptyList<String>(), bad)
    }

    /** Search's small thumbnail and the album page's big one: the same colour to the eye. */
    @Test fun thumbnailSizeDoesNotChangeIt() {
        fun foot(n: Int): Color { // a cover that's blue on top and pink below, with fine stripes; decoded at [n]
            val px = IntArray(n * n) { i -> val y = i / n; if (y < n * 2 / 3) 0xFF2040A0.toInt() else if (i % n * 24 / n % 2 == 0) 0xFFE06090.toInt() else 0xFFC04878.toInt() }
            return Accent2.field(CoverTone.foot(px, n, n), dark = true)
        }
        val a = foot(24)
        for (n in listOf(48, 120, 216, 544)) foot(n).let { b -> assertTrue("$n", maxOf(kotlin.math.abs(a.red - b.red), kotlin.math.abs(a.green - b.green), kotlin.math.abs(a.blue - b.blue)) < 0.02f) }
    }

    @Test fun inkReadsOnTheCardAndTheWash() {
        for (c in listOf(Dark2, Light2)) for (rgb in (0 until 360 step 15).map { Color.hsl(it.toFloat(), 0.8f, 0.5f) } + listOf(Color.White, Color.Black, Color.Gray)) {
            val field = Accent2.field(rgb.toArgb(), c.dark)
            fun reads(at: String, ink: Colors2, ground: Color) {
                for (t in listOf(ink.text, ink.text2)) contrast(t.compositeOver(ground), ground).let { assertTrue("$at dark=${c.dark} $rgb: $it", it >= 4.5f) }
            }
            reads("card", c.onField(field), field)
            reads("wash", c, washAt(field, c.bg))
        }
    }
}
