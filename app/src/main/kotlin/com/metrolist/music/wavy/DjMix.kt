// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.media3.common.MediaItem
import com.metrolist.music.extensions.toMediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * DJ Mix, first version: a song is cut at its hook and blended into the next one.
 *
 * The analysis (tempo and hook) is DjAnalysis, which is tested on its own. This file gets the audio, keeps the
 * result per song so a second mix is instant, and builds the clipped queue the player needs. Nothing here claims
 * beat-perfect mixing: when two songs are too far apart in tempo, the mix falls back to a plain crossfade and the
 * screen says so.
 */
object DjMix {
    data class Info(val bpm: Double, val confidence: Float, val hookStartMs: Long, val hookEndMs: Long)

    /** How much of a song is decoded for the analysis: enough for a tempo and a hook, short enough to stay quick. */
    private const val ANALYSE_SECONDS = 75
    private const val PREF = "dc_dj_"

    fun cached(trackId: String): Info? {
        val raw = S.s(PREF + trackId, "")
        if (raw.isBlank()) return null
        return try {
            val o = JSONObject(raw)
            Info(o.optDouble("bpm", 0.0), o.optDouble("conf", 0.0).toFloat(), o.optLong("hs", 0), o.optLong("he", 0))
        } catch (e: Exception) { null }
    }

    private fun save(trackId: String, i: Info) {
        try { S.put(PREF + trackId, JSONObject().put("bpm", i.bpm).put("conf", i.confidence).put("hs", i.hookStartMs).put("he", i.hookEndMs).toString()) } catch (e: Exception) { }
    }

    /** Analyses a local audio file (a download, or a temporary copy of a stream). */
    suspend fun analyzeFile(trackId: String, file: File): Info? = withContext(Dispatchers.IO) {
        cached(trackId)?.let { return@withContext it }
        val pcm = try { decodePcm(file, ANALYSE_SECONDS) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null } ?: return@withContext null
        val r = DjAnalysis.analyze(pcm.first, pcm.second) ?: return@withContext null
        val info = Info(r.bpm, r.confidence, r.hookStartMs, r.hookEndMs)
        save(trackId, info)
        info
    }

    /** The queue for a set: every song starts at its hook and stops at the hook's end, so the set plays the good parts only. */
    fun setQueue(title: String, tracks: List<Track>, infos: Map<String, Info>): List<MediaItem> = tracks.map { t ->
        val base = t.toMeta().toMediaItem()
        val info = infos[t.id]
        if (info == null || info.hookEndMs <= info.hookStartMs + 5_000) base
        else base.buildUpon().setClippingConfiguration(
            MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(info.hookStartMs)
                .setEndPositionMs(info.hookEndMs)
                .build()
        ).build()
    }

    /** Decodes the first [seconds] of an audio file to mono float PCM at the file's own sample rate. */
    fun decodePcm(file: File, seconds: Int): Pair<FloatArray, Int>? {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(file.absolutePath)
            var track = -1
            var format: MediaFormat? = null
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) { track = i; format = f; break }
            }
            if (track < 0 || format == null) return null
            ex.selectTrack(track)
            val sampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) format.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 44100
            val mime = format.getString(MediaFormat.KEY_MIME)!!
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()
            val want = sampleRate.toLong() * seconds
            val out = ArrayList<Float>((want).toInt().coerceAtMost(1 shl 22))
            val info = MediaCodec.BufferInfo()
            var eos = false
            var samples = 0L
            while (!eos && samples < want) {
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
                    for (i in 0 until shorts) {
                        out.add(b.getShort(i * 2) / 32768f)
                        samples++
                        if (samples >= want) break
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) eos = true
                    if (samples >= want) { eos = true; break }
                    outIdx = codec.dequeueOutputBuffer(info, 0)
                }
            }
            if (out.size < sampleRate) return null
            return out.toFloatArray() to sampleRate
        } finally {
            try { codec?.stop() } catch (e: Exception) { }
            try { codec?.release() } catch (e: Exception) { }
            try { ex.release() } catch (e: Exception) { }
        }
    }
}
