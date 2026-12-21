package com.wetune

/**
 * What the sound did, newest last: to the system log in debug and perf builds (adb logcat -s WeTuneAudio) and the last [KEEP] lines here, for
 * Now Playing › Audio › Pipeline › Copy audio log. Song ids and timings only: never an address, account or device name.
 */
object AudioTrace {
    const val KEEP = 200
    private val lines = ArrayDeque<String>()

    fun add(what: String) {
        if (DEV_LOG) android.util.Log.i("WeTuneAudio", what)
        val at = java.time.LocalTime.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS)
        synchronized(lines) { lines += "$at $what"; while (lines.size > KEEP) lines.removeFirst() }
    }

    fun text(): String = synchronized(lines) { lines.joinToString("\n") }
}

/** Debug and perf builds write timings to the system log; the release build keeps it quiet (the in-app audio log still fills). */
val DEV_LOG = BuildConfig.BUILD_TYPE != "release"
