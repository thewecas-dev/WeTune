package com.wetune

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import com.wetune.Gemini.Problem
import com.wetune.ui2.np.LyricHold
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import okhttp3.Call
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.buffer
import okio.sink
import okio.source
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException

/** Translated lyrics, with Gemini's answers mocked: nothing here reaches Google. */
class TranslateTest {
    @get:Rule val tmp = TemporaryFolder()
    private val fakeKey = "not-a-real-key-0123456789"
    private val telugu = listOf("వాన పడుతోంది", "Oh my love", "నీ పేరు")
    private val good = answer(1 to "The rain is falling", 2 to "", 3 to "Your name")

    // ---- the request and the answer ----

    private val sent = mutableListOf<Request>()
    private fun server(vararg replies: Pair<Int, String>) = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
        val (code, body) = replies[minOf(sent.size, replies.lastIndex)]
        sent += chain.request()
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("").body(body.toResponseBody("application/json".toMediaType())).build()
    }).build()

    private fun answer(vararg lines: Pair<Int, String>) =
        JSONObject().put("lines", JSONArray(lines.map { (n, en) -> JSONObject().put("n", n).put("en", en) })).toString()
    /** Line by line, with the language Gemini named. */
    private fun judged(vararg lines: Pair<String, String>) =
        JSONObject().put("lines", JSONArray(lines.mapIndexed { i, (lang, en) -> JSONObject().put("n", i + 1).put("lang", lang).put("en", en) })).toString()
    private fun event(o: JSONObject, type: String) = "event: $type\ndata: ${o.put("event_type", type)}\n\n"
    private fun piece(text: String) = event(JSONObject().put("index", 1).put("delta", JSONObject().put("type", "text").put("text", text)), "step.delta")
    private fun end(status: String) = event(JSONObject().put("interaction", JSONObject().put("status", status)), "interaction.completed")
    /** Google's events for [text], in pieces that end anywhere. */
    private fun reply(text: String, status: String = "completed") =
        event(JSONObject().put("index", 0).put("delta", JSONObject().put("type", "thought_signature").put("signature", "{\"")), "step.delta") +
            text.chunked(7).joinToString("") { piece(it) } + end(status) + "event: done\ndata: [DONE]\n\n"

    /** One question: the lines that came, and the missed ones. */
    private fun ask(lines: List<String>, calls: Call.Factory, came: MutableList<Gemini.Line> = mutableListOf()): Pair<Map<Int, String?>, Set<Int>> {
        Gemini.ask(fakeKey, lines, lines.indices.toList(), lines.indices.toSet(), calls) { came += it }
        return came.filter { !it.missed }.associate { it.i to it.en } to came.filter { it.missed }.map { it.i }.toSet()
    }
    private fun error(code: String, message: String = "") = JSONObject().put("error", JSONObject().put("code", code).put("message", message)).toString()

    private fun problem(vararg replies: Pair<Int, String>): Problem {
        sent.clear()
        try { ask(telugu, server(*replies)) } catch (e: Gemini.Failed) {
            assertFalse(e.toString().contains(fakeKey)); assertNull(e.cause)
            return e.problem
        }
        fail("no error"); throw AssertionError()
    }

    @Test fun sendsOnlyTheLinesAndTheKeyInAHeader() {
        assertEquals(mapOf(0 to "The rain is falling", 1 to null, 2 to "Your name"), ask(telugu, server(200 to reply(good))).first)
        val r = sent.single()
        assertEquals("https://generativelanguage.googleapis.com/v1beta/interactions", r.url.toString())
        assertEquals(fakeKey, r.header("x-goog-api-key"))
        val body = Buffer().also { r.body!!.writeTo(it) }.readUtf8()
        assertFalse(body.contains(fakeKey))
        val o = JSONObject(body)
        assertEquals(setOf("model", "store", "stream", "generation_config", "system_instruction", "input", "response_format"), o.keySet())
        assertEquals("gemini-3.5-flash-lite", o.getString("model"))
        assertFalse(o.getBoolean("store")); assertTrue(o.getBoolean("stream"))
        assertEquals("minimal", o.getJSONObject("generation_config").getString("thinking_level"))
        assertEquals(telugu.mapIndexed { i, t -> (i + 1) to t }, JSONArray(o.getString("input")).objects().map { it.getInt("n") to it.getString("t") })
    }

    @Test fun linesGoByNumber() {
        val came = mutableListOf<Gemini.Line>()
        assertEquals(mapOf(0 to "A", 1 to "B", 2 to "C"), ask(telugu, server(200 to reply(answer(3 to "C", 1 to "A", 2 to "B"))), came).first)
        assertEquals(listOf(2, 0, 1), came.map { it.i })
        for (bad in listOf(answer(1 to "A", 2 to "B", 2 to "C"), answer(0 to "A"), answer(4 to "D"), """{"lines":[{"en":"A"}]}""")) {
            sent.clear()
            try { ask(telugu, server(200 to reply(bad))); fail(bad) } catch (_: Gemini.Confused) {}
        }
        for (none in listOf("[]", "not json", "", "{\"lines\":[]}")) { sent.clear(); assertTrue(ask(telugu, server(200 to reply(none))).first.isEmpty()) }
    }

    @Test fun onlyWholeLinesAreTaken() {
        val got = mutableListOf<String>()
        val o = Gemini.Objects { got += it.optString("en") }
        for (c in """{"lines":[{"n":1,"en":"a } \" { b\\"}, {"n":2,"en":"half""") o.add(c.toString())
        assertEquals(listOf("a } \" { b\\"), got)
    }

    @Test fun onlyTheWantedLinesAreNumbered() {
        val a = JSONArray(JSONObject(Gemini.body(telugu, listOf(1, 2, 0), setOf(0, 2))).getString("input")).objects()
        assertEquals(listOf(telugu[1], telugu[2], telugu[0]), a.map { it.getString("t") })
        assertEquals(listOf(0, 3, 1), a.map { it.optInt("n") })
    }

    @Test fun answersArePlainOneLineEnglish() {
        fun one(en: String, line: String): Pair<Map<Int, String?>, Set<Int>> { sent.clear(); return ask(listOf(line), server(200 to reply(answer(1 to en)))) }
        assertEquals("The rain is falling", one(" The\nrain\u0000  is\u202E falling ", "వాన").first[0])
        assertEquals(mapOf(0 to null), one("oh my LOVE", "Oh my love").first)
        assertEquals(setOf(0), one("నీ పేరు", "నీ పేరు").second) // still Telugu: missed
        assertEquals(400, one("a".repeat(5_000), "వాన").first[0]!!.length)
        assertEquals("The rain is falling", one("The rain is falling", "vaana padutondi").first[0])
    }

    // ---- several languages in one song ----

    private val mixed = listOf("main kal bazaar gaya", "abre la ventana, amor", "the lamp is on the table", "baby, tu kahan hai", "la la la")
    private val mixedEn = listOf("I went to the market yesterday", "Open the window, love", null, "Baby, where are you", null)

    @Test fun everyLineIsAskedItsLanguageBeforeItsEnglish() {
        val o = JSONObject(Gemini.body(mixed, mixed.indices.toList(), mixed.indices.toSet()))
        val line = o.getJSONObject("response_format").getJSONObject("schema").getJSONObject("properties").getJSONObject("lines").getJSONObject("items")
        assertEquals(listOf("n", "lang"), line.getJSONArray("required").let { a -> (0 until a.length()).map(a::getString) })
        assertEquals(setOf("n", "lang", "en"), line.getJSONObject("properties").keySet())
    }

    private fun real(calls: Call.Factory) { Translate.ask = { l, order, want, calling, each -> Gemini.ask(fakeKey, l, order, want, calls, calling, each) } }

    /** The whole way from Google's answers to the screen: [lines]' English. */
    private fun shown(lines: List<String>, vararg replies: Pair<Int, String>): List<String?>? {
        sent.clear(); Translate.forget(); File(tmp.root, "translations").deleteRecursively()
        val s = song(*lines.toTypedArray())
        real(server(*replies)); run(s)
        return (state(s) as? Translate.State.Done)?.lines
    }

    @Test fun aMixedSongIsTranslatedLineByLine() {
        assertEquals(mixedEn, shown(mixed, 200 to reply(judged("hi" to mixedEn[0]!!, "es" to mixedEn[1]!!, "en" to "", "hi" to mixedEn[3]!!, "und" to "la la la"))))
        assertEquals(1, sent.size) // neither the English line nor the sung sounds count as missed
    }

    @Test fun oneForeignLineInAnEnglishSongIsKept() {
        val lines = listOf("the lamp is on the table", "où est le pain", "Close the door")
        assertEquals(listOf(null, "Where is the bread", null), shown(lines, 200 to reply(judged("en" to "", "fr" to "Where is the bread", "English" to ""))))
        assertEquals(1, sent.size)
    }

    private val holes = judged("hi" to mixedEn[0]!!, "es" to "", "en" to "", "hi" to mixedEn[3]!!, "en" to "")

    @Test fun missedLinesAloneAreAskedOnceMore() {
        assertEquals(mixedEn, shown(mixed, 200 to reply(holes), 200 to reply(answer(2 to mixedEn[1]!!))))
        val second = Buffer().also { sent[1].body!!.writeTo(it) }.readUtf8()
        assertEquals(listOf(2), numbered(JSONObject(second)))
        assertEquals(2, sent.size)
    }

    @Test fun theFirstAnswerShowsWhileMissedLinesAreFetched() {
        val during = mutableListOf<Translate.State>()
        val s = song(*mixed.toTypedArray())
        val calls = server(200 to reply(holes), 200 to reply(answer(2 to mixedEn[1]!!)))
        Translate.ask = { l, order, want, calling, each -> during += state(s); Gemini.ask(fakeKey, l, order, want, calls, calling, each) }
        run(s)
        val first = during[1] as Translate.State.Done
        assertEquals(listOf(mixedEn[0], null, null, mixedEn[3], null), first.lines)
        assertEquals(listOf(1), mixed.indices.filter(first::awaits))
        assertEquals(mixedEn, (state(s) as Translate.State.Done).lines)
    }

    @Test fun aLineMissedTwiceFailsNoSong() {
        val rest = listOf(mixedEn[0], null, null, mixedEn[3], null)
        for (second in listOf(200 to reply(judged()), 200 to reply("not json"), 429 to error("quota_exceeded"), 503 to "", 200 to piece("{"))) {
            assertEquals(rest, shown(mixed, 200 to reply(holes), second))
            assertEquals(2, sent.size)
        }
        assertTrue(told.isEmpty())
    }

    @Test fun aRepeatedNumberTakesTheWholeAnswerBack() {
        val again = answer(1 to "A", 2 to "B", 2 to "C")
        assertEquals(listOf("The rain is falling", null, "Your name"), shown(telugu, 200 to reply(again), 200 to reply(good)))
        assertNull(shown(telugu, 200 to reply(again)))
        assertEquals(2, sent.size)
        assertEquals(listOf(Problem.Other.say), told)
    }

    @Test fun linesLeftOutAreAskedForAndNotTakenForDone() {
        assertEquals(listOf("The rain is falling", null, "Your name"), shown(telugu, 200 to reply(answer(1 to "The rain is falling")), 200 to reply(answer(2 to "", 3 to "Your name"))))
        assertEquals(listOf("The rain is falling", null, null), shown(telugu, 200 to reply(answer(1 to "The rain is falling")), 200 to reply(judged())))
        assertTrue(File(tmp.root, "translations").list().isNullOrEmpty()) // the next start asks for the rest
    }

    @Test fun aLineInAnotherScriptIsMissedWhateverItIsCalled() {
        assertEquals(setOf(2), ask(telugu, server(200 to reply(judged("te" to "The rain is falling", "en" to "", "en" to "")))).second)
    }

    private fun failed(code: String) = event(JSONObject().put("interaction", JSONObject("""{"status":"failed","errors":[{"code":"$code"}]}""")), "interaction.completed")

    @Test fun errorsSayWhatHappened() {
        assertEquals(Problem.Key, problem(401 to error("authentication")))
        assertEquals(Problem.Key, problem(400 to error("invalid_request", "API key not valid: $fakeKey")))
        assertEquals(Problem.Access, problem(403 to error("permission_denied")))
        assertEquals(Problem.Limit, problem(429 to error("quota_exceeded")))
        assertEquals(Problem.Busy, problem(429 to error("rate_limit_exceeded")))
        assertEquals(Problem.Busy, problem(503 to error("service_unavailable")))
        assertEquals(Problem.Blocked, problem(400 to error("recitation")))
        assertEquals(Problem.Blocked, problem(200 to failed("safety")))
        assertEquals(Problem.Other, problem(400 to error("invalid_request")))
        assertEquals(Problem.Busy, problem(500 to "<html>"))
        assertEquals(Problem.Busy, problem(504 to error("deadline_exceeded")))
        assertEquals(Problem.Busy, problem(200 to failed("service_unavailable")))
        assertEquals(Problem.Busy, problem(200 to piece("{") + event(JSONObject(error("gateway_timeout")), "error")))
        assertEquals(Problem.Busy, problem(200 to piece("{\"lines\":["))) // broke off
    }

    private fun quota(id: String) = """{"error":{"code":429,"status":"RESOURCE_EXHAUSTED","details":[
        {"@type":"type.googleapis.com/google.rpc.QuotaFailure","violations":[{"quotaId":"$id"}]},
        {"@type":"type.googleapis.com/google.rpc.RetryInfo","retryDelay":"13.5s"}]}}"""

    @Test fun aDaysLimitIsToldFromAMinutes() {
        assertEquals(Problem.Limit, problem(429 to quota("GenerateRequestsPerDayPerProjectPerModel-FreeTier"))) // though it says 13.5 s
        assertEquals(Problem.Busy, problem(429 to quota("GenerateRequestsPerMinutePerProjectPerModel-FreeTier")))
    }

    @Test fun googlesWaitIsRead() {
        fun wait(body: String, header: String?): Long {
            val calls = server(429 to body).newBuilder().addInterceptor(Interceptor { c -> c.proceed(c.request()).let { r -> if (header == null) r else r.newBuilder().header("Retry-After", header).build() } })
            // the last added runs nearest the server: put the header one first
            calls.interceptors().reverse()
            return try { ask(telugu, calls.build()); -1 } catch (e: Gemini.Failed) { e.waitMs }
        }
        assertEquals(0L, wait(error("rate_limit_exceeded"), null))
        assertEquals(30_000L, wait(error("rate_limit_exceeded"), "30"))
        assertEquals(0L, wait(error("rate_limit_exceeded"), "soon"))
        assertEquals(13_500L, wait(quota("PerMinute"), null))
    }

    // ---- once per song, kept ----

    private val oldDir = Translate.dir; private val oldAsk = Translate.ask; private val oldAt = Translate.at; private val oldTell = Translate.tell
    private val oldNow = Translate.now; private val oldWait = Translate.wait
    private val oldNext = Translate.upNext; private val oldLyrics = Translate.lyrics; private val oldSeen = Translate.seen; private val oldScope = Translate.scope
    private var clock = 1_000_000L
    private val asked = mutableListOf<List<String>>()
    private val told = mutableListOf<String>()
    private var result: () -> List<String?> = { listOf("Rain", null) }
    private fun song(vararg t: String) = t.mapIndexed { i, s -> Lyrics.Line(i * 1_000L, s) }
    private val song = song("వాన", "♪", "Oh love")
    private fun run(lines: List<Lyrics.Line> = song, tapped: Boolean = false) = runBlocking { Translate.run(lines, tapped) }
    private fun state(lines: List<Lyrics.Line> = song) = Translate.state(Translate.id(lines))
    private fun failWith(p: Problem) { result = { throw Gemini.Failed(p) } }

    @Before fun setUp() {
        Translate.forget()
        Translate.dir = { File(tmp.root, "translations") }
        Translate.ask = { lines, order, want, _, each -> asked += lines; val r = result(); order.filter { it in want }.forEach { each(Gemini.Line(it, r[it], false)) } }
        Translate.at = { 0 }
        Translate.tell = { told += it }
        Translate.now = { clock }
        Translate.wait = { clock += it; yield() }
    }

    @After fun tearDown() { Translate.forget(); Translate.dir = oldDir; Translate.ask = oldAsk; Translate.at = oldAt; Translate.tell = oldTell; Translate.now = oldNow; Translate.wait = oldWait
        Translate.upNext = oldNext; Translate.lyrics = oldLyrics; Translate.seen = oldSeen; Translate.scope = oldScope
    }

    @Test fun askedOnceAndKept() {
        run(); run()
        assertEquals(listOf(listOf("వాన", "Oh love")), asked) // the music break isn't sent
        assertEquals(listOf("Rain", null, null), (state() as Translate.State.Done).lines)
        Translate.forget() // a restart, offline
        result = { throw IOException() }
        run()
        assertEquals(listOf("Rain", null, null), (state() as Translate.State.Done).lines)
        assertEquals(1, asked.size)
        assertTrue(told.isEmpty())
    }

    @Test fun otherLyricsAreAskedAgain() {
        run()
        run(song("వాన పడుతోంది", "Oh love"))
        assertEquals(2, asked.size)
    }

    @Test fun aBrokenFileIsAskedAgain() {
        run(); Translate.forget()
        File(Translate.dir(), Translate.id(song)).writeText("[\"Rain\"")
        run()
        assertEquals(2, asked.size)
    }

    // ---- kept from the older question ----

    private fun keepOld(vararg en: String?) =
        File(Translate.dir().apply { mkdirs() }, Translate.id(song)).also { it.writeText(JSONArray(en.map { e -> e ?: JSONObject.NULL }).toString()) }
    private fun english() = (state() as Translate.State.Done).lines

    @Test fun anOlderTranslationShowsTillTheNewOneReplacesIt() {
        val file = keepOld("Old rain", null, null)
        var during: List<String?>? = null
        result = { during = english(); listOf("Rain", "Oh love") }
        onScreen { assertEquals("Old rain", english()[0]); Translate.run(song, tapped = false) }
        assertEquals(listOf("Old rain", null, null), during)
        assertEquals(listOf("Rain", null, "Oh love"), english())
        Translate.forget(); run()
        assertEquals(listOf("Rain", null, "Oh love"), english())
        assertEquals(1, asked.size)
        assertEquals(listOf(file.name), file.parentFile!!.list()!!.toList())
    }

    @Test fun anOlderTranslationStaysWhenAskingFails() {
        for ((p, again) in listOf(Problem.Limit to 0, Problem.Offline to 1, Problem.Other to 0, Problem.Blocked to 0)) {
            Translate.forget(); asked.clear()
            keepOld("Old rain", null, null)
            failWith(p)
            run()
            assertEquals("Old rain", english()[0])
            assertEquals(1, asked.size)
            run()
            assertEquals(p.name, 1 + again, asked.size)
            assertEquals("Old rain", english()[0])
        }
        assertTrue(told.isEmpty())
    }

    @Test fun anOlderTranslationStaysWhenLeftWhileBusy() {
        keepOld("Old rain", null, null)
        failWith(Problem.Busy)
        run()
        assertEquals("Old rain", english()[0])
        assertEquals(1, asked.size)
    }

    @Test fun anOlderEnglishSongIsAskedAgain() {
        keepOld(null, null, null)
        run()
        assertEquals("Rain", english()[0])
    }

    @Test fun englishIsSaidOnlyToATap() {
        result = { listOf(null, null) }
        run()
        assertEquals(Translate.State.English, state())
        assertTrue(told.isEmpty())
        run(tapped = true)
        assertEquals(listOf(Translate.ENGLISH), told)
        assertEquals(1, asked.size)
    }

    @Test fun aUsedUpLimitStopsAskingTillATap() {
        failWith(Problem.Limit)
        run(); run(song("నీ")); run(song("ఈ"))
        assertEquals(1, asked.size)
        assertEquals(listOf(Problem.Limit.say), told)
        assertEquals(Problem.Limit, (state(song("ఈ")) as Translate.State.Failed).why)
        result = { listOf("Rain", null) }
        run(tapped = true)
        assertTrue(state() is Translate.State.Done)
    }

    @Test fun offlineIsSaidOnceButEverySongTries() {
        result = { throw IOException("x") }
        run(); run(song("నీ"))
        assertEquals(2, asked.size)
        assertEquals(listOf(Problem.Offline.say), told)
        run(tapped = true)
        assertEquals(2, told.size)
    }

    /** Now Playing's line stays up: nobody opens the Lyrics page to ask for it again. */
    @Test fun aLostConnectionIsAskedAgainWhileTheSameScreenStaysUp() = runBlocking {
        val fails = ArrayDeque(listOf(IOException("x"), IOException("x")))
        result = { fails.removeFirstOrNull()?.let { throw it }; listOf("Rain", null) }
        Translate.scope = { this }
        Translate.seen = { true }
        val seen = launch { Translate.show(Translate.id(song), song) }
        kotlinx.coroutines.withTimeoutOrNull(5_000) { while (state() !is Translate.State.Done) { Snapshot.sendApplyNotifications(); delay(1) } }
        seen.cancelAndJoin()
        assertEquals(listOf("Rain", null, null), (state() as Translate.State.Done).lines)
        assertEquals(3, asked.size)
        assertEquals(listOf(Problem.Offline.say), told) // once
    }

    // ---- skipping songs, and a busy Gemini ----

    /** [lines] on the screen while [work] runs. The settle never ends here: run() is what comes after it. */
    private fun onScreen(lines: List<Lyrics.Line> = song, work: suspend (leave: suspend () -> Unit) -> Unit) = runBlocking {
        val real = Translate.wait
        var settling = false
        Translate.wait = { settling = true; awaitCancellation() }
        val seen = launch(start = CoroutineStart.UNDISPATCHED) { Translate.show(Translate.id(lines), lines) }
        while (!settling) yield()
        Translate.scope = { this }
        Translate.wait = real
        try { work { seen.cancelAndJoin() } } finally { seen.cancelAndJoin() }
    }

    @Test fun theWaitsGrowAndEnd() {
        assertEquals(listOf(1_500L, 5_000L, 15_000L, 40_000L, null), (0..4).map { Translate.retryIn(it, 0) })
        assertEquals(30_000L, Translate.retryIn(0, 30_000))
        assertEquals(40_000L, Translate.retryIn(3, 30_000))
        assertNull(Translate.retryIn(0, 600_000))
    }

    @Test fun aSkippedSongIsNotSent() = runBlocking {
        val waits = mutableListOf<Long>()
        Translate.wait = { waits += it; awaitCancellation() }
        for (s in listOf(song, song("నీ"), song("ఈ"))) {
            val seen = launch(start = CoroutineStart.UNDISPATCHED) { Translate.show(Translate.id(s), s) }
            while (waits.size == 0) yield()
            seen.cancelAndJoin(); waits.clear()
        }
        assertTrue(asked.isEmpty())
    }

    @Test fun aSongUnderwayWaitsLess() {
        fun waited(at: Long): Long {
            val from = clock
            Translate.forget(); asked.clear(); Translate.at = { at }; File(tmp.root, "translations").deleteRecursively()
            runBlocking {
                Translate.scope = { this }
                val seen = launch { Translate.show(Translate.id(song), song) }
                while (asked.isEmpty()) yield()
                seen.cancelAndJoin()
            }
            return clock - from
        }
        assertEquals(1_100L, waited(0)) // 0.3 and then what's missing of 0.8 (the song stands still here)
        assertEquals(300L, waited(60_000))
    }

    @Test fun theSungLineIsAskedForFirst() {
        val s = song("ఒకటి", "రెండు", "♪", "మూడు", "నాలుగు")
        var order: List<Int>? = null
        Translate.at = { 3_500 } // మూడు
        Translate.ask = { _, o, _, _, each -> order = o; o.forEach { each(Gemini.Line(it, "E$it", false)) } }
        run(s)
        assertEquals(listOf(2, 3, 0, 1), order)
        assertEquals(listOf("E0", "E1", null, "E2", "E3"), (state(s) as Translate.State.Done).lines)
        run(song("ఒకటి", "రెండు").map { it.copy(ms = -1) }.reversed()) // not timed: from the top
        assertEquals(listOf(0, 1), order)
    }

    // ---- as it comes: a server on this PC that takes its time ----

    private val bodies = java.util.Collections.synchronizedList(mutableListOf<JSONObject>())
    private fun numbered(o: JSONObject) = JSONArray(o.getString("input")).objects().filter { it.has("n") }.map { it.getInt("n") }

    /** Each answer: events, and the ms before each; null: the connection is cut there. */
    private fun slowly(vararg answers: List<Pair<Long, String?>>): Call.Factory {
        val socket = java.net.ServerSocket(0, 5, java.net.InetAddress.getLoopbackAddress())
        kotlin.concurrent.thread(isDaemon = true) {
            for (a in answers) socket.accept().use { c ->
                val from = c.getInputStream().source().buffer()
                val length = generateSequence { from.readUtf8Line()?.ifEmpty { null } }.toList().first { it.startsWith("content-length", true) }.substringAfter(':').trim().toLong()
                bodies += JSONObject(from.readUtf8(length))
                val out = c.getOutputStream().sink().buffer()
                out.writeUtf8("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nTransfer-Encoding: chunked\r\n\r\n").flush()
                for ((ms, e) in a) {
                    Thread.sleep(ms)
                    if (e == null) return@use
                    out.writeUtf8(e.toByteArray().size.toString(16)).writeUtf8("\r\n").writeUtf8(e).writeUtf8("\r\n").flush()
                }
                out.writeUtf8("0\r\n\r\n").flush()
            }
        }
        val plain = OkHttpClient()
        return Call.Factory { plain.newCall(it.newBuilder().url("http://127.0.0.1:${socket.localPort}/").build()) }
    }

    /** A 40 line song: a while till the first words, then a line every 50 ms. */
    private val long = song(*Array(40) { "పాట ${'అ' + it}" })
    private fun written(ns: Iterable<Int>, first: Long = 700) = ns.mapIndexed { i, n ->
        (if (i == 0) first else 50L) to piece((if (i == 0) "{\"lines\":[" else ",") + """{"n":$n,"lang":"te","en":"Line $n"}""")
    }
    private val over = listOf(0L to piece("]}"), 0L to end("completed"))

    @Test fun theFirstLineShowsLongBeforeTheLast() {
        real(slowly(written(1..40) + over))
        val from = System.nanoTime(); fun ms() = (System.nanoTime() - from) / 1_000_000
        var first = 0L; var sizes = listOf<Int>()
        runBlocking {
            val work = launch { Translate.run(long, tapped = false) }
            while (work.isActive) {
                (state(long) as? Translate.State.Done)?.let { d ->
                    if (first == 0L) first = ms()
                    d.lines.forEachIndexed { i, en -> assertTrue(en == null || en == "Line ${i + 1}"); assertEquals(en == null, d.awaits(i)) }
                    sizes = (sizes + d.lines.count { it != null }).distinct()
                }
                delay(5)
            }
        }
        val all = ms()
        println("fake server: first line on the screen after $first ms, the last after $all ms")
        assertTrue("$first", first >= 700)
        assertTrue("$all", all > first + 1_500)
        assertTrue(sizes.size > 10); assertEquals(sizes.sorted(), sizes)
    }

    @Test fun aBrokenAnswerKeepsItsLinesAndOnlyTheRestIsAskedFor() {
        real(slowly(written(1..5, 10) + (0L to piece(",{\"n\":6,\"lang\":\"te\",\"en\":\"Li")) + (0L to null), written(6..40, 10) + over))
        val seen = mutableListOf<List<String?>>()
        val step = Translate.wait
        onScreen(long) {
            Translate.wait = { seen += (state(long) as Translate.State.Done).lines; step(it) }
            Translate.run(long, tapped = false)
        }
        assertTrue(seen.isNotEmpty())
        seen.forEach { assertEquals(List(40) { i -> if (i < 5) "Line ${i + 1}" else null }, it) } // half a line never shows
        assertEquals((1..40).toList(), numbered(bodies[0]))
        assertEquals((6..40).toList(), numbered(bodies[1]))
        assertEquals(List(40) { "Line ${it + 1}" }, (state(long) as Translate.State.Done).lines)
        assertTrue(told.isEmpty())
    }

    @Test fun whatCameStaysWhenTheRestFailsOrTheSongIsLeft() {
        for (p in listOf(Problem.Busy, Problem.Limit, Problem.Blocked)) {
            Translate.forget()
            var tries = 0
            Translate.ask = { _, _, want, _, each -> tries++; if (0 in want) each(Gemini.Line(0, "Rain", false)); throw Gemini.Failed(p) }
            run() // not on the screen: no retry
            assertEquals(1, tries)
            val d = state() as Translate.State.Done
            assertEquals(listOf("Rain", null, null), d.lines)
            assertFalse(p.name, d.awaits(2))
        }
        // back on the screen, only the rest is asked for
        Translate.forget()
        Translate.ask = { _, _, _, _, each -> each(Gemini.Line(0, "Rain", false)); throw Gemini.Failed(Problem.Busy) }
        run()
        var wanted: Set<Int>? = null
        Translate.ask = { _, _, want, _, each -> wanted = want; each(Gemini.Line(1, "Love", false)) }
        onScreen { Translate.run(song, tapped = false) }
        assertEquals(setOf(1), wanted)
        assertEquals(listOf("Rain", null, "Love"), english())
    }

    // ---- the next song, ahead of time ----

    /** A queue of [names], each a song of two lines, played by hand: [playing] is the one on now, and time only passes in waits. */
    private inner class Player(val names: List<String>) {
        var playing by mutableStateOf(0)
        var queue by mutableStateOf(names)
        var since = clock
        val requests = java.util.Collections.synchronizedList(mutableListOf<String>())
        fun lines(name: String) = song("$name వాన", "$name నీ పేరు")
        private fun track(name: String) = com.wetune.sources.Track("t", name, name, "")
        init {
            Translate.at = { clock - since }
            Translate.seen = { true }
            Translate.upNext = { queue.getOrNull(playing) to queue.getOrNull(playing + 1)?.let(::track) }
            Translate.lyrics = { lines(it.title) }
        }
        fun go(to: Int) { playing = to; since = clock; Snapshot.sendApplyNotifications() }
        fun edit(to: List<String>) { queue = to; Snapshot.sendApplyNotifications() }
        fun now() = lines(queue[playing])
        fun english(name: String) = (state(lines(name)) as? Translate.State.Done)?.lines
        /** Answers at once. */
        fun quick() { Translate.ask = { l, o, _, _, each -> requests += l[0].substringBefore(' '); o.forEach { each(Gemini.Line(it, "E$it", false)) } } }
    }

    /** The player open with [p]'s songs, until [work] is over; each step of a wait lets the others work too. */
    private fun listening(p: Player, work: suspend (settle: suspend (Long) -> Unit) -> Unit) = runBlocking {
        val host = this
        Translate.scope = { host }
        // a clock of our own: waits end when [work] has let that much time pass
        Translate.wait = { ms -> val till = clock + ms; while (clock < till) delay(1) }
        val screen = launch {
            launch { Translate.follow() }
            var on: Job? = null; var at = -1
            while (true) { if (p.playing != at) { on?.cancel(); at = p.playing; val l = p.now(); on = launch { Translate.show(Translate.id(l), l) } }; delay(1) }
        }
        try { work { ms -> repeat((ms / 100).toInt()) { clock += 100; delay(5) }; delay(100) } } finally { screen.cancelAndJoin() }
    }

    @Test fun theNextSongIsReadyAtTheSwitch() {
        val p = Player(listOf("A", "B", "C")); p.quick()
        listening(p) { pass ->
            pass(5_000); assertEquals(listOf("A"), p.requests.toList())
            pass(8_000); assertEquals(listOf("A", "B"), p.requests.toList())
            pass(60_000); assertEquals(2, p.requests.size) // one song only
            assertEquals(listOf("E0", "E1"), p.english("B")) // there before it plays
            p.go(1)
            pass(5_000); assertEquals(2, p.requests.size)
            pass(8_000); assertEquals(listOf("A", "B", "C"), p.requests.toList())
        }
        Translate.forget() // kept as any other
        run(p.lines("B")); assertEquals(3, p.requests.size)
    }

    @Test fun aSwitchInTheMiddleKeepsTheRequestAndItsLinesShow() {
        val p = Player(listOf("A", "B"))
        val gate = java.util.concurrent.CountDownLatch(1)
        Translate.ask = { l, _, _, _, each ->
            val n = l[0].substringBefore(' '); p.requests += n
            each(Gemini.Line(0, "E0", false))
            if (n == "B") gate.await()
            each(Gemini.Line(1, "E1", false))
        }
        listening(p) { pass ->
            pass(13_000); assertEquals(listOf("A", "B"), p.requests.toList())
            p.go(1); pass(3_000)
            assertEquals(listOf("E0", null), p.english("B"))
            assertTrue((state(p.lines("B")) as Translate.State.Done).awaits(1))
            gate.countDown(); pass(1_000)
            assertEquals(listOf("E0", "E1"), p.english("B"))
            assertEquals(2, p.requests.size)
        }
    }

    @Test fun aSwitchToAnotherSongEndsTheRequestAhead() {
        val p = Player(listOf("A", "B", "C"))
        var running = 0; var most = 0; var ended = false
        val real = slowly(listOf(60_000L to end("completed"))) // B's never comes
        Translate.ask = { l, o, w, calling, each ->
            val n = l[0].substringBefore(' '); p.requests += n
            synchronized(p) { running++; most = maxOf(most, running) }
            try { if (n == "B") Gemini.ask(fakeKey, l, o, w, real, calling, each) else o.forEach { each(Gemini.Line(it, "E$it", false)) } }
            catch (e: Exception) { ended = true; throw e } finally { synchronized(p) { running-- } }
        }
        listening(p) { pass ->
            pass(13_000); assertEquals(listOf("A", "B"), p.requests.toList())
            p.go(2); pass(3_000)
            assertEquals(listOf("A", "B", "C"), p.requests.toList())
            assertEquals(listOf("E0", "E1"), p.english("C"))
        }
        assertTrue(ended); assertEquals(1, most)
        assertTrue(told.isEmpty())
    }

    @Test fun aChangedQueueIsFollowed() {
        val p = Player(listOf("A", "B", "C")); p.quick()
        listening(p) { pass ->
            pass(8_000); p.edit(listOf("A", "X", "B")) // before B was asked for
            pass(8_000); assertEquals(listOf("A"), p.requests.toList())
            pass(5_000); assertEquals(listOf("A", "X"), p.requests.toList())
            p.edit(listOf("A", "C")); pass(13_000)
            assertEquals(listOf("A", "X", "C"), p.requests.toList())
            p.edit(listOf("A")); pass(30_000); p.edit(listOf("A", "A")); pass(30_000) // the last song, or repeat one
            assertEquals(3, p.requests.size)
        }
    }

    @Test fun skippingThroughTenSongsAsksForNoneOfThem() {
        val p = Player(('A'..'L').map { it.toString() }); p.quick()
        listening(p) { pass ->
            for (i in 1..9) { pass(500); p.go(i) }
            pass(5_000)
            assertEquals(listOf("J"), p.requests.toList()) // where it stopped
            for (i in 0..3) { p.go(i); pass(5_000) } // five seconds of each: itself, never the next
            assertEquals(listOf("J", "A", "B", "C", "D"), p.requests.toList())
        }
    }

    @Test fun aheadStopsQuietlyWhenGeminiHasEnough() {
        for ((why, rest) in listOf(Problem.Limit to 3_600_000L, Problem.Busy to 300_000L)) {
            Translate.forget(); File(tmp.root, "translations").deleteRecursively()
            val p = Player(listOf("A", "B", "C", "D"))
            var fail = true
            Translate.ask = { l, o, _, _, each ->
                val n = l[0].substringBefore(' '); p.requests += n
                if (n == "B" && fail) throw Gemini.Failed(why)
                o.forEach { each(Gemini.Line(it, "E$it", false)) }
            }
            listening(p) { pass ->
                pass(13_000); assertEquals(listOf("A", "B"), p.requests.toList())
                p.edit(listOf("A", "C", "B", "D")); pass(30_000)
                assertEquals(2, p.requests.size) // no other either
                assertEquals(Translate.State.Loading, state(p.lines("B")))
                clock += rest
                p.edit(listOf("A", "D")); pass(13_000)
                assertEquals(listOf("A", "B", "D"), p.requests.toList())
                fail = false
                p.edit(listOf("A", "B")); p.go(1); pass(3_000) // it plays: asked for itself
                assertEquals(listOf("E0", "E1"), p.english("B"))
            }
            assertTrue(told.isEmpty()); assertNull(Translate.last)
        }
    }

    @Test fun nothingIsAskedAheadWithTheAppAway() {
        val p = Player(listOf("A", "B")); p.quick()
        Translate.seen = { false }
        listening(p) { pass -> pass(60_000); assertEquals(listOf("A"), p.requests.toList()) }
    }

    @Test fun aSavedSongShowsWithoutSettling() {
        run(); Translate.forget()
        Translate.wait = { error("waited") }
        runBlocking {
            val seen = launch { Translate.show(Translate.id(song), song) }
            while (state() == Translate.State.Loading) yield()
            seen.cancelAndJoin()
        }
        assertTrue(state() is Translate.State.Done)
        assertEquals(1, asked.size)
    }

    @Test fun busyIsAskedAgainQuietly() {
        val fails = ArrayDeque(listOf(Gemini.Failed(Problem.Busy), Gemini.Failed(Problem.Busy, 30_000), SocketTimeoutException()))
        result = { fails.removeFirstOrNull()?.let { throw it }; listOf("Rain", null) }
        val from = clock
        onScreen { Translate.run(song, tapped = false) }
        assertTrue(state() is Translate.State.Done)
        assertEquals(4, asked.size)
        assertEquals(1_500L + 30_000 + 15_000, clock - from)
        assertTrue(told.isEmpty())
    }

    @Test fun busyForLongIsSaidOnceAndTriedAgainWhenItPlaysAgain() {
        failWith(Problem.Busy)
        onScreen { Translate.run(song, tapped = false) }
        assertEquals(5, asked.size)
        assertEquals(Problem.Busy, (state() as Translate.State.Failed).why)
        val other = song("నీ")
        onScreen(other) { Translate.run(other, tapped = false) }
        assertEquals(listOf(Problem.Busy.say), told)
        result = { listOf("Rain", null) }
        onScreen { assertEquals(Translate.State.Loading, state()); Translate.run(song, tapped = false) }
        assertTrue(state() is Translate.State.Done)
    }

    @Test fun leavingTheSongEndsItsRetries() {
        failWith(Problem.Busy)
        onScreen { leave ->
            val step = Translate.wait
            Translate.wait = { step(it); leave() }
            Translate.run(song, tapped = false)
        }
        assertEquals(1, asked.size)
        assertTrue(told.isEmpty())
        assertEquals(Translate.State.Loading, state()) // not failed: it starts afresh when it's back
    }

    @Test fun theNextSongWaitsOutTheLimitInsteadOfFailing() {
        failWith(Problem.Busy)
        run() // skipped while busy
        result = { listOf("You") }
        val from = clock; val next = song("నీ")
        onScreen(next) { Translate.run(next, tapped = false) }
        assertTrue(state(next) is Translate.State.Done)
        assertEquals(1_500L, clock - from)
        assertTrue(told.isEmpty())
    }

    @Test fun aRefusedKeyIsSaidAtOnce() {
        failWith(Problem.Key)
        onScreen { Translate.run(song, tapped = false) }
        assertEquals(1, asked.size)
        assertEquals(listOf(Problem.Key.say), told)
    }

    // ---- the key stays private ----

    @Test fun keyIsInNoBackup() {
        for (f in listOf("backup_rules.xml", "data_extraction_rules.xml")) {
            val xml = File("src/main/res/xml/$f").readText()
            val kept = Regex("""<include domain="(\w+)" path="([^"]+)"""").findAll(xml).map { it.groupValues[1] to it.groupValues[2] }.toList()
            assertTrue(kept.isNotEmpty())
            // an include list leaves out everything it doesn't name
            assertTrue(f, kept.none { (d, p) -> p == "." || p == "translations" || d == "sharedpref" && p == "${GeminiKey.PREFS}.xml" || d == "root" })
        }
        assertFalse(GeminiKey.PREFS == "settings") // the settings file holds only that one's
    }

    @Test fun onlyAPlainWordIsAKey() {
        assertTrue(GeminiKey.valid(fakeKey))
        for (bad in listOf("", "short", "$fakeKey\n", "two words $fakeKey", "కీ$fakeKey")) assertFalse(GeminiKey.valid(bad))
    }

    // ---- on the screen ----

    @Test fun theSungLineIsHeld() {
        val seen = listOf(3 to -40, 4 to 60, 5 to 160)
        assertEquals(5 to 160, LyricHold.at(seen, 5))
        assertEquals(4 to 60, LyricHold.at(seen, 9)) // scrolled away from it: what's being read
        assertEquals(3 to -40, LyricHold.at(seen.take(1), -1))
        assertNull(LyricHold.at(emptyList(), 0))
    }

    /** What's read from its file right after the words, or the switch, was there all along; what comes later was asked for, and its lines keep the places they got. */
    @Test fun whatComesAtOnceWasThereAllAlong() {
        var at = 0L
        val s = com.wetune.ui2.np.Soon { at }
        s.see(Translate.State.Loading); at = 20
        val (n, fresh) = s.n to s.fresh
        s.see(Translate.State.Done(listOf("A", null)))
        assertTrue(s.n > n && s.fresh > fresh) // the words just came up: the rows are simply there
        at = 5_000
        val (n2, fresh2) = s.n to s.fresh
        s.see(null); at = 9_000; s.see(Translate.State.Loading); at = 9_020
        s.see(Translate.State.Done(listOf("A", null)))
        assertTrue(s.n > n2); assertEquals(fresh2, s.fresh) // switched on later: no place for the line that needs none, but it all glides in
        val n3 = s.n
        at = 12_000; s.see(Translate.State.Done(listOf("A", "B")))
        assertEquals(n3, s.n)
    }
}
