package com.wetune.youtube

import com.wetune.UA
import com.wetune.hash
import com.wetune.http
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException

/** Minimal YouTube Music (WEB_REMIX) InnerTube client. Signed in when a cookie with SAPISID is set. */
object InnerTube {
    class HttpError(val code: Int, message: String) : IOException(message)

    const val ORIGIN = "https://music.youtube.com"
    const val clientVersion = "1.20261027.10.00"

    var cookieProvider: () -> String = { "" }
    var onAuthError: () -> Unit = {}
    /** YouTube refreshed some session cookies: the merged cookie to keep, so the sign-in doesn't quietly run out. */
    var onCookies: (String) -> Unit = {}

    /**
     * [cookie] with the name=value pairs of [setCookies] (Set-Cookie headers) applied, or null when nothing changed.
     * shortcut: deletions (empty / EXPIRED / Max-Age=0) are ignored so a stray one can't sign the user out; honour them if stale cookies ever cause trouble.
     */
    fun mergeCookies(cookie: String, setCookies: List<String>): String? {
        val jar = LinkedHashMap<String, String>()
        cookie.split(';').map { it.trim() }.filter { '=' in it }.forEach { jar[it.substringBefore('=')] = it.substringAfter('=') }
        var changed = false
        for (h in setCookies) {
            val kv = h.substringBefore(';').trim()
            val name = kv.substringBefore('=', "").trim(); val value = kv.substringAfter('=', "")
            if (name.isEmpty() || value.isEmpty() || value == "EXPIRED" || Regex("(?i);\\s*max-age=0\\b").containsMatchIn(h)) continue
            if (jar[name] != value) { jar[name] = value; changed = true }
        }
        return if (changed) jar.entries.joinToString("; ") { "${it.key}=${it.value}" } else null
    }

    val cookie: String get() = cookieProvider()
    val signedIn: Boolean get() = sapisid(cookie) != null

    fun sapisid(cookie: String): String? {
        val parts = cookie.split(';').map { it.trim() }
        fun value(name: String) = parts.firstOrNull { it.startsWith("$name=") }?.substringAfter('=')?.ifEmpty { null }
        return value("SAPISID") ?: value("__Secure-3PAPISID")
    }

    fun sapisidHash(sapisid: String, timestamp: Long, origin: String = ORIGIN): String =
        "SAPISIDHASH ${timestamp}_" + "$timestamp $sapisid $origin".hash("SHA-1")

    fun headers(): Map<String, String> = buildMap {
        put("Origin", ORIGIN)
        put("X-Origin", ORIGIN)
        put("Referer", "$ORIGIN/")
        put("X-YouTube-Client-Name", "67")
        put("X-YouTube-Client-Version", clientVersion)
        val c = cookie
        sapisid(c)?.let {
            put("Cookie", c)
            put("Authorization", sapisidHash(it, System.currentTimeMillis() / 1000))
            put("X-Goog-AuthUser", "0")
        }
    }

    /** Blocking POST to youtubei/v1/[endpoint]; [client]/[version] override the context client (e.g. ANDROID_MUSIC for timed lyrics). */
    /**
     * The visitor id YouTube hands out with every answer. It has to go back with later requests: without it, the next
     * pages of Home (and other continuations) come back empty, so Home stopped after its first two sections.
     */
    @Volatile private var visitor: String? = null

    /**
     * The listener's country, so Home, charts and new releases are local: the SIM's (else the mobile network's) country,
     * not the phone's language region (an en-GB phone in India got the UK's charts); India when neither is known.
     */
    val country: String by lazy {
        runCatching {
            val tm = com.wetune.App.ctx.getSystemService(android.telephony.TelephonyManager::class.java)
            listOf(tm.simCountryIso, tm.networkCountryIso).firstOrNull { it != null && it.length == 2 }?.uppercase()
        }.getOrNull() ?: "IN"
    }

    /**
     * [continuation]: the next page's token, sent as YouTube's ctoken / continuation URL parameters (a radio's next songs).
     * [anonymous]: not as the user, so hundreds of searches (an import) never land in their search history.
     */
    fun post(endpoint: String, body: JSONObject = JSONObject(), client: String = "WEB_REMIX", version: String = clientVersion, continuation: String? = null, anonymous: Boolean = false): JSONObject {
        val v = if (anonymous) null else visitor
        val signedIn = !anonymous && signedIn
        body.put(
            "context", JSONObject().put(
                "client", JSONObject()
                    .put("clientName", client).put("clientVersion", version)
                    .put("hl", "en").put("gl", country)
                    .apply { if (v != null) put("visitorData", v) }
            )
        )
        val b = Request.Builder()
            .url("$ORIGIN/youtubei/v1/$endpoint?prettyPrint=false" + continuation?.let { "&ctoken=$it&continuation=$it&type=next" }.orEmpty()) // tokens come URL-encoded already
            .header("User-Agent", UA)
            .post(body.toString().toRequestBody("application/json".toMediaType()))
        headers().filterKeys { !anonymous || (it != "Cookie" && it != "Authorization" && it != "X-Goog-AuthUser") }.forEach { (k, v) -> b.header(k, v) }
        if (v != null) b.header("X-Goog-Visitor-Id", v)
        http.newCall(b.build()).execute().use { r ->
            // 401 only: a 403 is usually YouTube's bot check, not a lapsed sign-in
            if (r.code == 401 && signedIn) onAuthError()
            if (signedIn) mergeCookies(cookie, r.headers("Set-Cookie"))?.let(onCookies)
            if (r.code == 401) throw HttpError(401, "YouTube sign-in expired. Sign in again from the You tab.")
            if (!r.isSuccessful) throw HttpError(r.code, "YouTube Music request failed (${r.code})")
            return JSONObject(r.body!!.string()).also { o ->
                o.optJSONObject("responseContext")?.optString("visitorData")?.takeIf { it.isNotBlank() }?.let { if (!anonymous) visitor = it }
            }
        }
    }
}
