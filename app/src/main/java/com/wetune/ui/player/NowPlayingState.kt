package com.wetune.ui.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Now Playing's Canvas state, shared by the room and the moving cover ([VideoCover]). */
object NowPlaying {
    /** With Music video cover on: the video showing (true) or the artwork (false), switched at the top of Now Playing. */
    var videoOn by mutableStateOf(true)
    /** The song whose music video was found (the Cover / Video switch shows only for it). */
    var videoFor by mutableStateOf<String?>(null)
    /** The song the user tapped out of immersive view on: the auto option leaves that song out (any other goes in). */
    var immersiveAutoFor: String? = null
}
