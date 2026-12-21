package com.wetune.ui2

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp

/** The app's root: the shell (pages row + Now Playing room, Shell.kt), the Moments viewer and the screen corner picker over it. */
@Composable
fun Root2() = Theme2 {
    val c = T2.c
    SystemBars2()
    val corner = rememberScreenCorner()
    var picking by remember { mutableStateOf(false) }
    CompositionLocalProvider(LocalScreenCorner provides corner.dp.dp) {
        com.wetune.ui2.kit.EqBars.Driver() // the one clock for every playing row's bars
        Box(Modifier.fillMaxSize().background(c.bg)) {
            Shell(onCorner = { picking = true })
            com.wetune.ui2.moments.MomentOverlay.Host() // the Moments viewer, over everything, edge to edge
            if (picking) ScreenCornerPicker { picking = false }
        }
    }
}

/** Status and navigation bar icons follow the theme in force here: dark icons on light, light on dark. */
@Composable
internal fun SystemBars2() {
    val dark = T2.c.dark
    val view = LocalView.current
    SideEffect {
        (view.context as? android.app.Activity)?.window?.let { w ->
            androidx.core.view.WindowCompat.getInsetsController(w, view).apply { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark }
        }
    }
}
