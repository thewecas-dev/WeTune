package com.wetune

import com.wetune.ui2.kit.Ic2
import com.wetune.ui2.kit.Icons2
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** The notification's vector drawables must draw exactly what ui2/kit/Icons.kt (Icons2) draws: same paths, same fill and stroke. */
class IconDrawablesTest {
    private fun parts(ic: Ic2) = ic.parts.map { Triple(it.d, it.fill, it.stroke) }

    private fun drawable(name: String) = Regex("<path ([^>]*)/>").findAll(File("src/main/res/drawable/$name.xml").readText()).map {
        val attrs = it.groupValues[1]
        Triple(Regex("pathData=\"([^\"]*)\"").find(attrs)!!.groupValues[1], "fillColor" in attrs, "strokeColor" in attrs)
    }.toList()

    @Test fun notificationDrawablesMatchIcons() {
        mapOf(
            "ic_play" to Icons2.Play, "ic_pause" to Icons2.Pause, "ic_prev" to Icons2.Prev, "ic_next" to Icons2.Next,
            "ic_heart" to Icons2.Heart, "ic_heart_on" to Icons2.HeartOn,
        ).forEach { (name, ic) -> assertEquals(name, parts(ic), drawable(name)) }
    }
}
