package com.wetune

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.wetune.ui.CoverTone
import com.wetune.ui2.Accent2
import com.wetune.ui2.LocalFrostTint
import com.wetune.ui2.LocalPageField
import com.wetune.ui2.kit.Sleeve
import com.wetune.ui2.rememberFootTint
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A song's menu is in its cover's colour every time, also when that colour is known already (2026-12-30: copper once, then grey). */
class Ui2SheetColourTest {
    private object Nodes : AbstractApplier<Unit>(Unit) {
        override fun insertTopDown(index: Int, instance: Unit) {}
        override fun insertBottomUp(index: Int, instance: Unit) {}
        override fun remove(index: Int, count: Int) {}
        override fun move(from: Int, to: Int, count: Int) {}
        override fun onClear() {}
    }

    private val copper = "https://lh3.googleusercontent.com/copper=w120-h120"
    private val blue = "https://lh3.googleusercontent.com/blue=w120-h120"
    private fun field(argb: Int) = Accent2.field(argb, dark = true)

    /** As if [art] had been picked before. */
    private fun know(art: String, argb: Int) {
        @Suppress("UNCHECKED_CAST") val covers = CoverTone::class.java.getDeclaredField("covers").apply { isAccessible = true }.get(CoverTone) as MutableMap<String, Any>
        covers[Sleeve.key(art)] = Class.forName("com.wetune.ui.CoverTone\$Cover").declaredConstructors.first { it.parameterCount == 2 }.apply { isAccessible = true }.newInstance(argb, CoverTone.Hues(emptyList()))
    }

    @Composable private fun Pane(content: @Composable () -> Unit) = content()

    private var art by mutableStateOf<String?>(null)
    private var drawn: Color? = null
    private var inside: Color? = null

    /** SheetGround: starts anew with each subject. */
    @Composable private fun Ground() = androidx.compose.runtime.key(art) { remember { Any() } }

    /** As SheetHost has it: what is drawn lies under a static local that stays the same. */
    @Composable private fun Host() {
        val field = rememberFootTint(art, keep = false)
        CompositionLocalProvider(LocalFrostTint provides remember { { null } }) { Pane { drawn = field; Ground(); CompositionLocalProvider(LocalPageField provides field) { Pane { inside = LocalPageField.current } } } }
    }

    @Test fun aKnownColourReachesWhatIsDrawnWithIt() = runBlocking {
        know(copper, 0xFF803010.toInt()); know(blue, 0xFF103080.toInt())
        val clock = BroadcastFrameClock()
        val recomposer = Recomposer(coroutineContext + clock)
        val job = launch(clock, CoroutineStart.UNDISPATCHED) { recomposer.runRecomposeAndApplyChanges() }
        val comp = Composition(Nodes, recomposer)
        comp.setContent {
            CompositionLocalProvider(LocalContext provides android.content.ContextWrapper(null)) {
                Host()
            }
        }
        suspend fun show(a: String?) { art = a; Snapshot.sendApplyNotifications(); repeat(5) { yield(); clock.sendFrame(0L) } }
        for ((a, argb) in listOf(copper to 0xFF803010.toInt(), blue to 0xFF103080.toInt(), copper to 0xFF803010.toInt())) {
            show(a)
            assertEquals(field(argb), drawn); assertEquals(field(argb), inside)
        }
        show(null)
        assertNull(drawn); assertNull(inside)
        comp.dispose()
        recomposer.cancel()
        job.cancelAndJoin()
    }
}
