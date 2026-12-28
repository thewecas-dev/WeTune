package com.wetune

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaFormat
import android.net.Uri
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.exoplayer.MediaExtractorCompat
import androidx.media3.extractor.DefaultExtractorsFactory
import com.wetune.sources.Track
import java.io.IOException
import kotlin.math.abs
import kotlin.math.sqrt

/** Where a song's sound really ends ([sound], ms), and whether it sounds right up to the file's end ([runsOn]). */
internal data class SongEnd(val sound: Long, val runsOn: Boolean)

private const val BIN = 100L // ms a level covers
private const val TAIL = 20_000L // how much of the song's end is looked at
private const val QUIET = 0.0016f // -56 dB, as [gapsOnly]: near silence only, so a soft ending still counts as sound; a recording's own hiss (-59 dB heard after a pop song) does not

/** The end from the [levels] (RMS, 0..1, one per [BIN] ms) heard from [from] ms on; null when it's all silent (nothing to go by). */
internal fun songEnd(levels: List<Float>, from: Long): SongEnd? {
    val last = levels.indexOfLast { it > QUIET }
    return if (last < 0) null else SongEnd(from + (last + 1) * BIN, runsOn = last >= levels.size - 2) // the last bit may be the encoder's padding
}

/** Where a crossfade of [cf] ms should be over: the sound's end when 1 s or more of silence follows it, else (or unknown) the file's. */
internal fun fadeEnd(duration: Long, cf: Long, end: SongEnd?): Long =
    end?.sound?.takeIf { duration - it >= 1_000 && it >= cf * 3 } ?: duration

/** Whether [a] runs straight on into [b]: it sounds to its very end, and [b] is the same album's next track. Unknown album or number: no. */
internal fun flowsInto(a: Track, b: Track, end: SongEnd?): Boolean =
    end?.runsOn == true && a.source == b.source && a.album.isNotBlank() && a.album == b.album && a.no > 0 && b.no == a.no + 1

/**
 * Blocking. Decodes the last [TAIL] ms of the song at [uri], from the cache or a file on the phone only (never the
 * network); null when it isn't all there or can't be read.
 */
@OptIn(UnstableApi::class)
internal fun findSongEnd(ctx: Context, uri: Uri, duration: Long): SongEnd? {
    val began = SystemClock.elapsedRealtime()
    val cacheOnly = CacheDataSource.Factory().setCache(App.cache).setCacheKeyFactory { AudioInfo.cacheKey(it.uri.toString()) }.setCacheWriteDataSinkFactory(null) // no upstream: a miss fails
    val ex = MediaExtractorCompat(DefaultExtractorsFactory(), DefaultDataSource.Factory(ctx, cacheOnly))
    var codec: MediaCodec? = null
    return try {
        ex.setDataSource(uri, 0)
        val track = (0 until ex.trackCount).first { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("audio/") }
        val format = ex.getTrackFormat(track)
        ex.selectTrack(track)
        ex.seekTo((duration - TAIL).coerceAtLeast(0) * 1000, MediaExtractorCompat.SEEK_TO_PREVIOUS_SYNC)
        val c = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!).also { codec = it }
        c.configure(format, null, null, 0); c.start()
        val levels = ArrayList<Float>(); var sum = 0.0; var n = 0
        var from = -1L; var until = 0L; var fed = false
        val info = MediaCodec.BufferInfo()
        while (true) {
            if (SystemClock.elapsedRealtime() - began > 15_000) throw IOException("too slow")
            if (!fed) c.dequeueInputBuffer(5_000).takeIf { it >= 0 }?.let { i ->
                val size = ex.readSampleData(c.getInputBuffer(i)!!, 0)
                fed = size < 0
                c.queueInputBuffer(i, 0, size.coerceAtLeast(0), if (fed) 0 else ex.sampleTime, if (fed) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                if (!fed) ex.advance()
            }
            val o = c.dequeueOutputBuffer(info, 5_000)
            if (o < 0) continue
            if (info.size > 0) {
                val f = c.outputFormat
                val float = when (if (f.containsKey(MediaFormat.KEY_PCM_ENCODING)) f.getInteger(MediaFormat.KEY_PCM_ENCODING) else AudioFormat.ENCODING_PCM_16BIT) {
                    AudioFormat.ENCODING_PCM_16BIT -> false; AudioFormat.ENCODING_PCM_FLOAT -> true; else -> throw IOException("unread sample format")
                }
                val perSec = f.getInteger(MediaFormat.KEY_SAMPLE_RATE) * f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                val bin = (perSec * BIN / 1000).toInt()
                val b = c.getOutputBuffer(o)!!.order(java.nio.ByteOrder.nativeOrder()) // position and limit are the buffer's sound
                val count = info.size / if (float) 4 else 2
                if (from < 0) from = info.presentationTimeUs / 1000
                until = info.presentationTimeUs / 1000 + count * 1000L / perSec
                repeat(count) {
                    val s = if (float) b.getFloat().toDouble() else b.getShort() / 32768.0
                    sum += s * s
                    if (++n == bin) { levels += sqrt(sum / n).toFloat(); sum = 0.0; n = 0 }
                }
            }
            c.releaseOutputBuffer(o, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
        }
        if (n > 0) levels += sqrt(sum / n).toFloat()
        // the extractor takes a missing piece for the end of the song: then it stops short of the length
        if (abs(until - duration) > 500) throw IOException("only read to $until of $duration ms")
        songEnd(levels, from).also {
            AudioTrace.add("song end: ${if (it == null) "silent" else "sound to ${it.sound} of $duration ms${if (it.runsOn) ", runs on" else ""}"}, took ${SystemClock.elapsedRealtime() - began} ms")
        }
    } catch (e: Exception) {
        AudioTrace.add("song end not known: ${e.javaClass.simpleName}${if (e is IOException) ": ${e.message?.take(60)}" else ""}")
        null
    } finally {
        runCatching { codec?.release() }; ex.release()
    }
}
