package com.wetune

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import java.io.EOFException

/**
 * Reads YouTube's audio a piece at a time, as its own apps do. Its servers send a plain whole-file request at about
 * 32 KB/s (1.6x a 160 kbps song's own speed; measured 2026-12-17), so a new song never got ahead of itself and ran dry
 * at the first dip; a long file is held back the same way even with an open-ended Range. Pieces come at full speed.
 * Any other address passes straight through. [refused]: the server turned an address down (403). YouTube does it partway
 * through some songs, and after a network change; the player's retry then needs a new address, not the same one again.
 */
@OptIn(UnstableApi::class)
class RangedSource(private val up: DataSource, private val note: (String) -> Unit = {}, private val refused: () -> Unit = {}) : DataSource by up {
    private var pieces: Pieces? = null

    override fun open(spec: DataSpec): Long {
        val rest = (youtubeSize(spec.uri.toString()) ?: 0) - spec.position
        pieces = null
        if (rest <= 0) return openUp(spec)
        val length = if (spec.length == C.LENGTH_UNSET.toLong()) rest else minOf(spec.length, rest)
        pieces = Pieces(length, { at, n -> openUp(spec.subrange(at, n)) }, up::read, up::close, pieceSize(spec.uri.toString())).also { it.next() }
        return length
    }

    override fun getResponseHeaders(): Map<String, List<String>> = up.responseHeaders // a Java default method: "by" leaves it out

    private fun openUp(spec: DataSpec): Long = try {
        val t = System.nanoTime()
        up.open(spec).also { note("loading ${spec.position / 1024}K+${if (it > 0) "${it / 1024}K" else "?"}, answered in ${(System.nanoTime() - t) / 1_000_000} ms") }
    } catch (e: HttpDataSource.InvalidResponseCodeException) {
        if (e.responseCode == 403) refused()
        throw e
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = pieces?.read(buffer, offset, length) ?: up.read(buffer, offset, length)

    /** YouTube refuses some addresses past a song's first minute: lookups are tried more often for that than for a lost connection. */
    class Retries : DefaultLoadErrorHandlingPolicy() {
        @Volatile private var refused = false

        override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
            refused = (info.exception as? HttpDataSource.InvalidResponseCodeException)?.responseCode == 403
            return if (refused && info.errorCount <= 3) 0 else super.getRetryDelayMsFor(info)
        }

        override fun getMinimumLoadableRetryCount(dataType: Int) = if (refused) 8 else super.getMinimumLoadableRetryCount(dataType)
    }
}

/** [length] bytes read as consecutive pieces of at most [size]: each opened ([open]: its start, its length) once the last is used up. */
internal class Pieces(
    private val length: Long, private val open: (Long, Long) -> Unit, private val read: (ByteArray, Int, Int) -> Int, private val close: () -> Unit,
    private val size: Long = SIZE,
) {
    private var at = 0L // bytes read so far
    private var end = 0L // where the open piece ends

    fun next() { open(at, minOf(size, length - at)); end = minOf(at + size, length) }

    fun read(buffer: ByteArray, offset: Int, count: Int): Int {
        if (count == 0) return 0
        if (at == length) return C.RESULT_END_OF_INPUT
        if (at == end) { close(); next() }
        val n = read.invoke(buffer, offset, minOf(count.toLong(), end - at).toInt())
        if (n < 0) throw EOFException("piece ended early")
        at += n
        return n
    }

    companion object { const val SIZE = 512L * 1024 } // about 25 s of a 160 kbps song
}

/**
 * The piece to ask for: [Pieces.SIZE], or about half a minute of a low-bitrate song. An address refused past the first minute
 * refuses any piece reaching over it, so a longer first piece would be turned down whole and the song wait for a new address.
 */
internal fun pieceSize(url: String): Long {
    val seconds = Regex("[?&]dur=([0-9.]+)").find(url)?.groupValues?.get(1)?.toDoubleOrNull()?.takeIf { it > 0 } ?: return Pieces.SIZE
    return ((youtubeSize(url) ?: return Pieces.SIZE) * 35 / seconds).toLong().coerceIn(64L * 1024, Pieces.SIZE)
}

/** The file's size as a YouTube stream address states it; null for any other address. */
internal fun youtubeSize(url: String): Long? {
    val u = runCatching { java.net.URI(url) }.getOrNull()?.takeIf { it.host?.endsWith(".googlevideo.com") == true } ?: return null
    return u.rawQuery.orEmpty().split('&').firstOrNull { it.startsWith("clen=") }?.substringAfter('=')?.toLongOrNull()
}
