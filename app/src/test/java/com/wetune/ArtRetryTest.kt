package com.wetune

import coil3.Image
import coil3.intercept.Interceptor
import coil3.network.HttpException
import coil3.network.NetworkResponse
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.ImageResult
import coil3.request.SuccessResult
import coil3.size.Size
import com.wetune.youtube.ArtFallback
import com.wetune.youtube.artGone
import com.wetune.youtube.artTries
import com.wetune.youtube.keepLoading
import java.io.IOException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

/** 2026-12-17, the user: "sometimes the cover doesn't load, it stays blank". */
class ArtRetryTest {
    private val ctx = object : android.content.ContextWrapper(null) { override fun getApplicationContext() = this }
    private val picture = object : Image {
        override val size = 1L; override val width = 1; override val height = 1; override val shareable = true
        override fun draw(canvas: android.graphics.Canvas) {}
    }
    private fun http(code: Int) = HttpException(NetworkResponse(code = code))

    /** The image loader's end of the chain: [answer] is what asking for a link gives (null: the picture). */
    private inner class Chain(override val request: ImageRequest, val asked: MutableList<String>, val answer: (String) -> Throwable?, override val size: Size = Size(1000, 1000)) : Interceptor.Chain {
        override fun withRequest(request: ImageRequest) = Chain(request, asked, answer, size)
        override fun withSize(size: Size) = Chain(request, asked, answer, size)
        override suspend fun proceed(): ImageResult {
            val url = request.data as String
            asked += url
            return answer(url)?.let { ErrorResult(null, request, it) } ?: SuccessResult(picture, request)
        }
    }

    private fun load(url: String, asked: MutableList<String> = mutableListOf(), waiting: () -> Unit = {}, answer: (String) -> Throwable?): ImageResult = runBlocking {
        withTimeout(10_000) { ArtFallback.intercept(Chain(ImageRequest.Builder(ctx).data(url).apply { extras[ArtFallback.Waiting] = waiting }.build(), asked, answer)) }
    }

    private fun frame(id: String, size: String) = "https://i.ytimg.com/vi/$id/$size.jpg"

    /** What Coil does offline: it asks for a stored copy only, and OkHttp says 504. Not an IOException, as the loader believed. */
    @Test fun offlineLooksLikeAServerError() {
        val r = okhttp3.OkHttpClient().newCall(okhttp3.Request.Builder().url("https://i.ytimg.com/x.jpg").header("Cache-Control", "only-if-cached, max-stale=2147483647").build()).execute()
        assertEquals(504, r.code)
        assertFalse(artGone("https://i.ytimg.com/x.jpg", http(504)))
    }

    @Test fun aFailureIsTriedAgainAndShowsTheNoteMeanwhile() {
        var goes = 0; var waits = 0
        val r = load("https://a.b/c1.jpg", waiting = { waits++ }) { if (goes++ == 0) http(503) else null }
        assertTrue(r is SuccessResult); assertEquals(2, goes); assertEquals(1, waits)
    }

    @Test fun anOrdinaryLoadNeverShowsTheNote() {
        var waits = 0
        load(frame("fine", "hqdefault"), waiting = { waits++ }) { if ("maxres" in it) http(404) else null } // nor does stepping down a size
        assertEquals(0, waits)
    }

    @Test fun theNetworkComingBackLoadsItAtOnce() = runBlocking {
        val asked = mutableListOf<String>(); var online = false
        val job = async { ArtFallback.intercept(Chain(ImageRequest.Builder(ctx).data("https://a.b/c2.jpg").build(), asked, { if (online) null else http(504) })) }
        delay(100)
        assertFalse(job.isCompleted)
        online = true
        ArtFallback.networkBack()
        assertTrue(withTimeout(1_000) { job.await() } is SuccessResult) // well before the first timed go
        assertEquals(2, asked.size)
    }

    @Test fun aBusyMomentDoesntLoseTheBigPictureForGood() {
        var busy = true
        for (e in listOf(http(429), http(403), http(504), IOException())) {
            busy = true
            val id = "big${e.hashCode()}"
            assertTrue(load(frame(id, "hqdefault")) { if (busy && "maxres" in it) e else null } is SuccessResult) // a smaller one meanwhile
            busy = false
            val asked = mutableListOf<String>()
            load(frame(id, "hqdefault"), asked) { null }
            assertEquals(listOf(frame(id, "maxresdefault")), asked)
        }
    }

    @Test fun whatIsntThereIsntAskedForAgain() {
        val asked = mutableListOf<String>(); var waits = 0
        assertTrue(load(frame("none", "hqdefault"), asked, { waits++ }) { http(404) } is ErrorResult)
        assertEquals(4, asked.size); assertEquals(0, waits)
        asked.clear()
        load(frame("none", "hqdefault"), asked) { http(404) }
        assertEquals(listOf(frame("none", "hqdefault")), asked) // the bigger ones are known to be missing
        asked.clear()
        assertTrue(load("content://media/external/audio/albumart/5", asked) { java.io.FileNotFoundException() } is ErrorResult) // a song on the phone without a cover
        assertEquals(1, asked.size)
    }

    @Test fun aDeadSignedLinkFallsBackToTheVideosPlainFrame() {
        val signed = "https://i9.ytimg.com/vi_webp/abc/mqdefault.webp?sqp=x&rs=y"
        assertEquals(listOf(signed, frame("abc", "hqdefault")), artTries(signed, signed))
        assertTrue(load(signed) { if ("i9" in it || "hqdefault" !in it) http(404) else null } is SuccessResult)
    }

    @Test fun workThatHoldsOthersUpGoesOnce() = runBlocking {
        val asked = mutableListOf<String>()
        val r = ArtFallback.intercept(Chain(ImageRequest.Builder(ctx).data("https://a.b/c3.jpg").apply { extras[ArtFallback.Once] = true }.build(), asked, { http(503) }))
        assertTrue(r is ErrorResult); assertEquals(1, asked.size)
    }

    @Test fun timedGoesRunOutThenOnlyTheNetworkCounts() = runBlocking {
        val net = MutableStateFlow(0); var goes = 0
        val job = async { keepLoading(net, listOf(1L, 1L), { 0L }, { it: Int -> it == 4 }) { ++goes } }
        delay(300)
        assertEquals(3, goes); assertFalse(job.isCompleted)
        net.value = 1
        assertEquals(4, withTimeout(1_000) { job.await() })
    }

    @Test fun anotherSongsStartHoldsARetryBack() = runBlocking {
        val until = System.nanoTime() + 200_000_000L; var goes = 0
        keepLoading(MutableStateFlow(0), listOf(1L), { (until - System.nanoTime()) / 1_000_000 }, { it: Int -> it == 2 }) { ++goes }
        assertTrue(System.nanoTime() >= until - 2_000_000L)
    }
}
