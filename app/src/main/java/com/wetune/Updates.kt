package com.wetune

import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException

/** New versions from the GitHub releases: checked once a day (and from About), downloaded and handed to Android's installer. */
object Updates {
    private const val LATEST = "https://api.github.com/repos/thewecas-dev/WeTune/releases/latest"

    data class Release(val version: String, val notes: String, val apkUrl: String, val sizeBytes: Long, val page: String = PAGE)
    private const val PAGE = "https://github.com/thewecas-dev/WeTune/releases/latest"

    /** A release newer than this install, once one is found. */
    var available by mutableStateOf<Release?>(null); private set
    /** 0..1 while the APK downloads, null otherwise. */
    var progress by mutableStateOf<Float?>(null); private set

    fun installed(): String = runCatching { App.ctx.packageManager.getPackageInfo(App.ctx.packageName, 0).versionName }.getOrNull() ?: "0"

    /** [auto]: at most once a day and quietly; otherwise (About › Check for updates) every time, saying what it found. */
    fun check(auto: Boolean) = appScope.launch {
        val today = (System.currentTimeMillis() / 86_400_000L).toString()
        if (auto && Settings.updateCheckedDay == today) return@launch
        val r = runCatching { withContext(Dispatchers.IO) { latest() } }
        r.onSuccess { rel ->
            Settings.updateCheckedDay = today
            if (rel != null && newer(rel.version, installed())) available = rel
            else if (!auto) toast("WeTune ${installed()} is the latest version")
        }.onFailure { if (!auto) toast("Couldn't check for updates") }
    }

    private fun latest(): Release? {
        val o = JSONObject(httpGet(LATEST, mapOf("Accept" to "application/vnd.github+json")))
        val apk = o.optJSONArray("assets").objects().firstOrNull { it.optString("name").endsWith(".apk") } ?: return null
        return Release(o.optString("tag_name").removePrefix("v"), o.optString("body").trim(), apk.optString("browser_download_url"), apk.optLong("size"), o.optString("html_url").ifBlank { PAGE })
    }

    fun dismiss() { available = null }

    /** The notes of the version just updated to, shown once after an update ("What's new"). */
    var whatsNew by mutableStateOf<Release?>(null); private set

    /**
     * Once after WeTune updates itself (or is updated): that version's release notes from GitHub. A first install
     * shows nothing; a version with no release (or offline) is skipped quietly and not asked again.
     */
    fun checkWhatsNew() = appScope.launch {
        val now = installed(); val seen = Settings.seenVersion
        if (seen.isEmpty()) { Settings.seenVersion = now; return@launch }
        if (seen == now || !newer(now, seen)) return@launch
        val notes = runCatching { withContext(Dispatchers.IO) { JSONObject(httpGet("https://api.github.com/repos/thewecas-dev/WeTune/releases/tags/v$now", mapOf("Accept" to "application/vnd.github+json"))).optString("body").trim() } }.getOrNull()
        Settings.seenVersion = now
        if (!notes.isNullOrBlank()) whatsNew = Release(now, notes, "", 0)
    }

    fun dismissWhatsNew() { whatsNew = null }

    /** A published version for About's list: its number, when it came out (ISO date) and its notes. */
    data class Past(val version: String, val date: String, val notes: String)

    /** The latest [count] releases on GitHub, newest first. Blocking. */
    fun recent(count: Int = 10): List<Past> =
        org.json.JSONArray(httpGet("https://api.github.com/repos/thewecas-dev/WeTune/releases?per_page=$count", mapOf("Accept" to "application/vnd.github+json")))
            .objects().filter { !it.optBoolean("draft") }
            .map { Past(it.optString("tag_name").removePrefix("v"), it.optString("published_at").take(10), it.optString("body").trim()) }

    enum class Kind { Heading, Bullet, Text }

    /** GitHub release notes (Markdown) as lines to show: headings, bullets and text, with **, `code` and [links](…) made plain. */
    fun noteLines(md: String): List<Pair<Kind, String>> = md.lines().mapNotNull { raw ->
        val l = raw.trim()
        fun plain(x: String) = x.replace(Regex("""\[([^\]]*)]\([^)]*\)"""), "$1").replace("**", "").replace("__", "").replace("`", "").trim()
        when {
            l.isEmpty() || l.matches(Regex("""[-*_]{3,}""")) -> null
            l.startsWith("#") -> Kind.Heading to plain(l.trimStart('#'))
            l.startsWith("- ") || l.startsWith("* ") || l.startsWith("+ ") -> Kind.Bullet to plain(l.substring(2))
            l.matches(Regex("""\d+[.)]\s.*""")) -> Kind.Bullet to plain(l.substringAfter(' '))
            else -> Kind.Text to plain(l)
        }
    }.filter { it.second.isNotEmpty() }

    /** Settings.updateHow: "page" opens the release on GitHub; anything else (the default "app") downloads and installs here. */
    fun inApp(how: String) = how != "page"

    /** The update sheet's button: install here, or open the release page in the browser. */
    fun get(rel: Release) {
        if (inApp(Settings.updateHow)) install(rel)
        else runCatching { App.ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(rel.page)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    /** Downloads the APK into the cache and opens Android's install screen for it (same signing key, so it updates in place). */
    fun install(rel: Release) = io {
        if (progress != null) return@io
        withContext(Dispatchers.Main) { progress = 0f }
        try {
            val f = File(App.ctx.cacheDir, "updates/WeTune-${rel.version}.apk")
            f.parentFile!!.mkdirs()
            http.newCall(Request.Builder().url(rel.apkUrl).build()).execute().use { r ->
                if (!r.isSuccessful) throw IOException("Update download failed (${r.code})")
                val total = r.body!!.contentLength().takeIf { it > 0 } ?: rel.sizeBytes
                var done = 0L; var shown = -1
                f.outputStream().use { out ->
                    r.body!!.byteStream().use { inp ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = inp.read(buf); if (n < 0) break
                            out.write(buf, 0, n); done += n
                            val pct = if (total > 0) (done * 100 / total).toInt() else -1
                            if (pct >= 0 && pct != shown) { shown = pct; withContext(Dispatchers.Main) { progress = pct / 100f } }
                        }
                    }
                }
            }
            val uri = FileProvider.getUriForFile(App.ctx, "${App.ctx.packageName}.updates", f)
            App.ctx.startActivity(
                Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } finally {
            withContext(Dispatchers.Main) { progress = null }
        }
    }

    /** Whether [a] is a later version than [b], comparing dotted numbers ("1.10.0" > "1.9.2"; missing parts count as 0). */
    fun newer(a: String, b: String): Boolean {
        val x = a.split('.', '-').map { it.toIntOrNull() ?: 0 }; val y = b.split('.', '-').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
            if (d != 0) return d > 0
        }
        return false
    }
}
