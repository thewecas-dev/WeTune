package com.wetune

import android.app.Application
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import com.wetune.youtube.InnerTube
import com.wetune.youtube.NewPipeDownloader
import com.wetune.youtube.Sync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.NewPipe
import coil3.request.crossfade
import java.io.File

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        ctx = this
        Settings.migrate()
        // Covers fade in instead of popping.
        coil3.SingletonImageLoader.setSafe { coil3.ImageLoader.Builder(it).crossfade(200).components { add(com.wetune.ui2.moments.StillArt); add(com.wetune.youtube.ArtFallback) }.build() }
        // a cover that failed is asked for again when the network is back, but never in another song's first seconds;
        // downloads without lyrics and songs without a cover get theirs (also called at start when connected)
        getSystemService(android.net.ConnectivityManager::class.java)?.registerDefaultNetworkCallback(object : android.net.ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: android.net.Network) { com.wetune.youtube.ArtFallback.networkBack(); Lyrics.fillIn(); MissingArt.fill() }
        })
        var songAt = 0L
        appScope.launch { androidx.compose.runtime.snapshotFlow { Playback.current?.id }.collect { songAt = android.os.SystemClock.uptimeMillis() } }
        com.wetune.youtube.ArtFallback.hold = { art -> if (art == Playback.current?.art) 0L else songAt + 3_000L - android.os.SystemClock.uptimeMillis() }
        NewPipe.init(NewPipeDownloader)
        InnerTube.cookieProvider = { Settings.cookie }
        InnerTube.onAuthError = { Sync.expired = true }
        // only for the same account: a sign-out (or another sign-in) meanwhile wins
        InnerTube.onCookies = { c -> appScope.launch { if (InnerTube.sapisid(c) == InnerTube.sapisid(Settings.cookie)) Settings.cookie = c } }
        Library.load()
        Sync.start()
        Imports.start() // Spotify playlists still being looked up when the app was last closed
        // liked songs (here or on YouTube Music) download on Wi-Fi when that setting is on
        appScope.launch { androidx.compose.runtime.snapshotFlow { Triple(Sync.liked, Library.liked, Settings.autoDownloadLiked) }.collect { Downloads.autoLiked() } }
    }

    companion object {
        lateinit var ctx: App

        /** True while an activity is on screen; background pulls pause otherwise. */
        @Volatile var foreground = false

        @OptIn(UnstableApi::class)
        val cache: SimpleCache by lazy {
            SimpleCache(File(ctx.cacheDir, "media"), LeastRecentlyUsedCacheEvictor(Settings.cacheMb.coerceAtLeast(128).toLong() shl 20), StandaloneDatabaseProvider(ctx))
        }
    }
}

/** Lives as long as the process, so work started from a list row survives scrolling away. */
val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

/** Runs [block] on IO; toasts [success] or the error message. */
fun io(success: String? = null, then: () -> Unit = {}, block: suspend () -> Unit) = appScope.launch {
    runCatching { withContext(Dispatchers.IO) { block() } }
        .onSuccess { success?.let(::toast); then() }
        .onFailure { toast(it.message ?: "Something went wrong") }
}
