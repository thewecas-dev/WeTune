package com.wetune

import com.wetune.ui.Ic
import com.wetune.ui.Icons
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** The notification's vector drawables must draw exactly what ui/Icons.kt draws: same paths, same fill and stroke. */
class IconDrawablesTest {
    private fun parts(ic: Ic) = ic.parts.map { Triple(it.d, it.fill, it.stroke) }

    private fun drawable(name: String) = Regex("<path ([^>]*)/>").findAll(File("src/main/res/drawable/$name.xml").readText()).map {
        val attrs = it.groupValues[1]
        Triple(Regex("pathData=\"([^\"]*)\"").find(attrs)!!.groupValues[1], "fillColor" in attrs, "strokeColor" in attrs)
    }.toList()

    @Test fun notificationDrawablesMatchIcons() {
        mapOf(
            "ic_play" to Icons.Play, "ic_pause" to Icons.Pause, "ic_prev" to Icons.Prev, "ic_next" to Icons.Next,
            "ic_heart" to Icons.Heart, "ic_heart_on" to Icons.HeartOn,
        ).forEach { (name, ic) -> assertEquals(name, parts(ic), drawable(name)) }
    }
}
