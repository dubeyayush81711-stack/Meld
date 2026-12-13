// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.metrolist.music.playback.PlayerConnection
import com.metrolist.music.playback.queues.ListQueue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** One song in a remix, with the slice of it that the mix plays. */
object RemixAudio {
    private const val BARS = 180

    private fun cacheFile(ctx: Context, id: String) = File(ctx.cacheDir, "env_$id.txt")

    fun cached(ctx: Context, id: String): FloatArray? = try {
        val f = cacheFile(ctx, id)
        if (!f.exists()) null else f.readText().trim().split(' ').mapNotNull { it.toFloatOrNull() }.toFloatArray().takeIf { it.size > 8 }
    } catch (e: Exception) { null }

    /** The whole song's audio, kept in the cache while a remix is being built. */
    private suspend fun fullAudio(ctx: Context, track: Track): File? = withContext(Dispatchers.IO) {
        val out = File(ctx.cacheDir, "mixfull_${track.id}.audio")
        if (out.exists() && out.length() > 512 * 1024) return@withContext out
        try {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
            val data = com.metrolist.music.utils.InnerTubeXPlayer.playerResponseForPlayback(
                track.id,
                audioQuality = com.metrolist.music.constants.AudioQuality.AUTO,
                connectivityManager = cm,
                contentHints = com.metrolist.innertubex.extraction.ContentHints(isExplicit = false, isUploaded = false),
                allowBoundedRange = false,
            ).getOrNull() ?: return@withContext null
            val req = okhttp3.Request.Builder().get().url(data.streamUrl).apply {
                data.streamHeaders.forEach { (k, v) -> header(k, v) }
            }.build()
            val client = okhttp3.OkHttpClient.Builder().proxy(com.metrolist.innertube.YouTube.proxy).build()
            client.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return@withContext null
                r.body?.byteStream()?.use { i -> out.outputStream().use { o -> i.copyTo(o, 64 * 1024) } }
            }
            if (out.length() < 512 * 1024) { out.delete(); return@withContext null }
            out
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { try { out.delete() } catch (_: Exception) { }; null }
    }

    /** Bars for the whole song, 0..1. Null when the audio could not be read. */
    suspend fun envelope(ctx: Context, track: Track, onStatus: (String) -> Unit = {}): FloatArray? = withContext(Dispatchers.IO) {
        cached(ctx, track.id)?.let { return@withContext it }
        onStatus("Reading the song...")
        val file = fullAudio(ctx, track) ?: return@withContext null
        onStatus("Drawing the wave...")
        val bars = decodeBars(file, BARS) ?: return@withContext null
        try { cacheFile(ctx, track.id).writeText(bars.joinToString(" ") { (it * 1000).toInt().toString() }) } catch (e: Exception) { }
        bars
    }

    /** Streams the file through the decoder and keeps only the loudness of each bar. */
    private fun decodeBars(file: File, bars: Int): FloatArray? {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(file.absolutePath)
            var track = -1; var format: MediaFormat? = null
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) { track = i; format = f; break }
            }
            if (track < 0 || format == null) return null
            ex.selectTrack(track)
            val rate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) format.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 44100
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L
            val total = if (durationUs > 0) (durationUs * rate / 1_000_000L) else rate * 240L
            val sum = DoubleArray(bars); val cnt = LongArray(bars)
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec.configure(format, null, null, 0)
            codec.start()
            val info = MediaCodec.BufferInfo()
            var eos = false; var done = 0L
            while (!eos) {
                val inIdx = codec.dequeueInputBuffer(10_000)
                if (inIdx >= 0) {
                    val buf = codec.getInputBuffer(inIdx)!!
                    val n = ex.readSampleData(buf, 0)
                    if (n < 0) codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    else { codec.queueInputBuffer(inIdx, 0, n, ex.sampleTime, 0); ex.advance() }
                }
                var outIdx = codec.dequeueOutputBuffer(info, 10_000)
                while (outIdx >= 0) {
                    val b: ByteBuffer = codec.getOutputBuffer(outIdx)!!
                    b.order(ByteOrder.LITTLE_ENDIAN)
                    val shorts = info.size / 2
                    var i = 0
                    while (i < shorts) {
                        val idx = ((done * bars) / total).toInt().coerceIn(0, bars - 1)
                        val v = b.getShort(i * 2) / 32768f
                        sum[idx] += (v * v).toDouble(); cnt[idx]++; done++; i++
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) eos = true
                    if (done > total) { eos = true; break }
                    outIdx = codec.dequeueOutputBuffer(info, 0)
                }
            }
            if (done < rate) return null
            val out = FloatArray(bars) { i -> if (cnt[i] == 0L) 0f else Math.sqrt(sum[i] / cnt[i]).toFloat() }
            val peak = out.maxOrNull() ?: 0f
            if (peak <= 0.0001f) return null
            // scale so the strip fills the row whatever the song's own level is
            return FloatArray(bars) { (out[it] / peak).coerceIn(0f, 1f) }
        } catch (e: Exception) { return null
        } finally {
            try { codec?.stop() } catch (e: Exception) { }
            try { codec?.release() } catch (e: Exception) { }
            try { ex.release() } catch (e: Exception) { }
        }
    }
}
