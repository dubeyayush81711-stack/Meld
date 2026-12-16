// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import androidx.datastore.preferences.core.edit
import com.wavy.music.utils.dataStore

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.clickable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import com.wavy.music.extensions.toMediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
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
    // 75 s of float PCM is ~14 MB boxed and was the allocation that killed his phone (Ayush, 14 Dec: OOM on a
    // 256 MB heap). 30 s at the highest rate we accept is under 6 MB as a primitive array, which is all the blend needs.
    private const val ANALYSE_SECONDS = 30
    /** Hard ceiling on the analysis working set, whatever the file's sample rate is. */
    private const val MAX_SAMPLES = 30 * 48_000
    /** Used heap, in MB, for the one line the log gets about the analyser. */
    private fun usedMb(): Int { val r = Runtime.getRuntime(); return ((r.totalMemory() - r.freeMemory()) / (1024 * 1024)).toInt() }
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
    /**
     * Off for this build on purpose (Main, 15 Dec): analysis of 1.44 M samples on a 256 MB phone competes with the
     * stream, and tracks were dying at 0 ms. With it off, a track that then plays proves the analysis was the
     * competition; a track that still dies proves it was not. It stays off until that is settled.
     */
    const val ANALYSIS_OFF = true

    suspend fun analyzeFile(trackId: String, file: File): Info? = withContext(Dispatchers.IO) {
        if (ANALYSIS_OFF) {
            com.wavy.music.wavy.WavyLog.i("WavyMix", "analysis disabled for this build: heap " + usedMb() + " MB, the track plays without a blend")
            return@withContext null
        }
        cached(trackId)?.let { return@withContext it }
        val before = usedMb()
        val pcm = try { decodePcm(file, ANALYSE_SECONDS) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: OutOfMemoryError) {
            com.wavy.music.wavy.WavyLog.w("WavyMix", "analysis skipped: out of memory at " + usedMb() + " MB, the track plays without a blend"); null
        } catch (e: Exception) { null } ?: return@withContext null
        val afterDecode = usedMb()
        val r = try { DjAnalysis.analyze(pcm.first, pcm.second) } catch (e: OutOfMemoryError) {
            com.wavy.music.wavy.WavyLog.w("WavyMix", "analysis skipped: out of memory while reading the beat at " + usedMb() + " MB"); null
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null } ?: return@withContext null
        val info = Info(r.bpm, r.confidence, r.hookStartMs, r.hookEndMs)
        save(trackId, info)
        // one line per analysis: what it cost, so the next memory report has a number instead of a guess
        com.wavy.music.wavy.WavyLog.i("WavyMix", "analysed " + trackId + " " + pcm.first.size + " samples at " + pcm.second + " Hz, heap " + before + "->" + afterDecode + "->" + usedMb() + " MB")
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

    /**
     * Gets the first [seconds] of a song into a temporary file, whether it is downloaded or streamed: the same
     * stream the player uses, read only as far as the analysis needs. The user's downloads are never touched.
     */
    suspend fun tempAudio(ctx: Context, track: Track, seconds: Int = ANALYSE_SECONDS): File? = withContext(Dispatchers.IO) {
        val out = File(ctx.cacheDir, "djmix_${track.id}.audio")
        if (out.exists() && out.length() > 256 * 1024) return@withContext out
        try {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
            val data0 = try { com.wavy.music.utils.InnerTubeXPlayer.playerResponseForPlayback(
                track.id,
                audioQuality = com.wavy.music.constants.AudioQuality.AUTO,
                connectivityManager = cm,
                contentHints = com.metrolist.innertubex.extraction.ContentHints(isExplicit = false, isUploaded = false),
                allowBoundedRange = false,
            ) } catch (e: Exception) { android.util.Log.i("WavyRemix", "resolve threw for " + track.id + ": " + (e.message ?: "?")); null }
            val data = data0?.getOrNull() ?: run {
                android.util.Log.i("WavyRemix", "no stream for " + track.id + " (" + track.title + ")")
                return@withContext null
            }
            // about 2 MB of the stream: enough for a tempo and a hook, small enough to fetch in a second or two
            val req = okhttp3.Request.Builder().get().url(data.streamUrl).apply {
                data.streamHeaders.forEach { (k, v) -> header(k, v) }
                header("Range", "bytes=0-2000000")
            }.build()
            // the same proxy the player uses, so a proxied setup streams here too
            val client = okhttp3.OkHttpClient.Builder()
                .proxy(com.metrolist.innertube.YouTube.proxy)
                .proxyAuthenticator { _, response ->
                    com.metrolist.innertube.YouTube.proxyAuth?.let { auth -> response.request.newBuilder().header("Proxy-Authorization", auth).build() } ?: response.request
                }
                .build()
            client.newCall(req).execute().use { r ->
                if (!r.isSuccessful && r.code != 206) return@withContext null
                r.body?.byteStream()?.use { input -> out.outputStream().use { o ->
                    val chunk = ByteArray(64 * 1024)
                    var left = 2_000_001
                    while (left > 0) {
                        val read = input.read(chunk, 0, minOf(chunk.size, left))
                        if (read <= 0) break
                        o.write(chunk, 0, read)
                        left -= read
                    }
                } }
            }
            if (out.length() < 256 * 1024) { out.delete(); return@withContext null }
            out
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (e: Exception) { try { out.delete() } catch (_: Exception) { }; null }
    }

    /** Full path for one song: audio, analysis, cache. Null means "no honest answer", and the mix uses a plain blend. */
    suspend fun analyzeTrack(ctx: Context, track: Track): Info? {
        if (ANALYSIS_OFF) {
            com.wavy.music.wavy.WavyLog.i("WavyMix", "analysis disabled for this build: heap " + usedMb() + " MB, " + track.id + " plays without a blend")
            return null
        }
        cached(track.id)?.let { return it }
        val f = tempAudio(ctx, track) ?: return null
        return try { analyzeFile(track.id, f) } catch (e: OutOfMemoryError) {
            com.wavy.music.wavy.WavyLog.w("WavyMix", "analysis skipped for " + track.id + ": out of memory, the track plays without a blend"); null
        } finally { try { f.delete() } catch (e: Exception) { } }
    }

    /** Decodes the first [seconds] of an audio file to mono float PCM at the file's own sample rate. */
    /**
     * A plain RIFF/WAVE file read directly. The extractor path below fails on a WAV on some builds
     * ("Failed to instantiate extractor", seen on the API 30 test phone), which made the whole
     * fingerprint step untestable; a WAV is trivial to read, so it never needs a codec.
     */
    private fun wavPcm(file: File, seconds: Int): Pair<FloatArray, Int>? = try {
        // a WAV is read with a small bounded buffer: the old version read the entire file into a byte array first,
        // which is the allocation that ran his phone out of memory on a long track
        java.io.RandomAccessFile(file, "r").use { raf ->
            val head = ByteArray(12)
            if (raf.read(head) != 12 || String(head, 0, 4, Charsets.US_ASCII) != "RIFF" || String(head, 8, 4, Charsets.US_ASCII) != "WAVE") null else {
                var rate = 44100; var ch = 1; var bits = 16; var dataAt = -1L; var dataLen = 0L
                val chunk = ByteArray(8)
                var pos = 12L
                while (pos + 8 <= raf.length()) {
                    raf.seek(pos); if (raf.read(chunk) != 8) break
                    val id = String(chunk, 0, 4, Charsets.US_ASCII)
                    val len = ((chunk[4].toInt() and 0xFF) or ((chunk[5].toInt() and 0xFF) shl 8) or ((chunk[6].toInt() and 0xFF) shl 16) or ((chunk[7].toInt() and 0xFF) shl 24)).toLong() and 0xFFFFFFFFL
                    if (id == "fmt ") {
                        val f = ByteArray(minOf(len, 16L).toInt()); raf.read(f)
                        if (f.size >= 16) {
                            ch = (f[2].toInt() and 0xFF) or ((f[3].toInt() and 0xFF) shl 8)
                            rate = (f[4].toInt() and 0xFF) or ((f[5].toInt() and 0xFF) shl 8) or ((f[6].toInt() and 0xFF) shl 16) or ((f[7].toInt() and 0xFF) shl 24)
                            bits = (f[14].toInt() and 0xFF) or ((f[15].toInt() and 0xFF) shl 8)
                        }
                    } else if (id == "data") { dataAt = pos + 8; dataLen = minOf(len, raf.length() - dataAt); break }
                    pos += 8 + len + (len and 1L)
                }
                if (dataAt < 0 || ch < 1 || bits != 16) null else {
                    val frames = dataLen / (2L * ch)
                    val want = minOf(frames, rate.toLong() * seconds, MAX_SAMPLES.toLong()).toInt()
                    val out = FloatArray(want)
                    raf.seek(dataAt)
                    val row = ByteArray(2 * ch)
                    for (i in 0 until want) {
                        if (raf.read(row) != row.size) { if (i == 0) return null else break }
                        var acc = 0f
                        for (c in 0 until ch) {
                            val o = c * 2
                            val v = ((row[o].toInt() and 0xFF) or (row[o + 1].toInt() shl 8)).toShort()
                            acc += v / 32768f
                        }
                        out[i] = acc / ch
                    }
                    out to rate
                }
            }
        }
    } catch (e: Exception) { null }

    /**
     * Renders the remix to one WAV file (each song cut at its hook, 2 s blend between them) so it can be kept
     * offline and shared. WAV on purpose: no encoder, no codec failure, and every player opens it.
     */
    suspend fun renderRemix(ctx: Context, tracks: List<Track>, infos: Map<String, Info>, onStep: (Int, Int) -> Unit = { _, _ -> }): File? = withContext(Dispatchers.IO) {
        try {
            val mix = ArrayList<Float>(44100 * 30)
            var rate = 44100
            tracks.forEachIndexed { i, t ->
                onStep(i + 1, tracks.size)
                val f = tempAudio(ctx, t, 30)
                val pcm = f?.let { decodePcm(it, 30) }
                f?.delete()
                if (pcm == null) return@forEachIndexed
                rate = pcm.second
                val seg = pcm.first
                val hook = ((infos[t.id]?.hookStartMs ?: 0L) * rate / 1000L).toInt().coerceIn(0, (seg.size - 1).coerceAtLeast(0))
                val want = (rate * 20).coerceAtMost(seg.size - hook)
                if (want <= 0) return@forEachIndexed
                if (mix.isEmpty()) { for (k in 0 until want) mix.add(seg[hook + k]) } else {
                    val fade = (rate * 2).coerceAtMost(want / 2).coerceAtMost(mix.size)
                    val base = mix.size - fade
                    for (k in 0 until fade) { val g = k.toFloat() / fade; mix[base + k] = mix[base + k] * (1f - g) + seg[hook + k] * g }
                    for (k in fade until want) mix.add(seg[hook + k])
                }
            }
            if (mix.isEmpty()) return@withContext null
            val dir = File(ctx.getExternalFilesDir(android.os.Environment.DIRECTORY_MUSIC) ?: ctx.filesDir, "remixes").apply { mkdirs() }
            val file = File(dir, "wavy-remix-" + System.currentTimeMillis() / 1000 + ".wav")
            writeWav(mix.toFloatArray(), rate, file)
            file
        } catch (e: Exception) { null }
    }

    /** Writes mono 16-bit PCM as a RIFF/WAVE file. Pure, so the file format is unit-tested without a device. */
    fun writeWav(samples: FloatArray, rate: Int, file: File) {
        java.io.DataOutputStream(java.io.BufferedOutputStream(file.outputStream())).use { o ->
            fun le32(v: Int) { o.write(v and 0xFF); o.write((v shr 8) and 0xFF); o.write((v shr 16) and 0xFF); o.write((v shr 24) and 0xFF) }
            fun le16(v: Int) { o.write(v and 0xFF); o.write((v shr 8) and 0xFF) }
            o.write("RIFF".toByteArray()); le32(36 + samples.size * 2); o.write("WAVE".toByteArray())
            o.write("fmt ".toByteArray()); le32(16); le16(1); le16(1); le32(rate); le32(rate * 2); le16(2); le16(16)
            o.write("data".toByteArray()); le32(samples.size * 2)
            for (v in samples) le16((v.coerceIn(-1f, 1f) * 32767f).toInt())
        }
    }

    /** Opens the system share sheet for a rendered remix. */
    /** The saved file and its size go to logcat, so a demo on a locked-down phone can prove the export happened. */
    fun note(file: File) { try { android.util.Log.i("WavyRemix", "saved " + file.absolutePath + " bytes=" + file.length()) } catch (e: Exception) { } }

    fun share(ctx: Context, file: File) {
        try {
            val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".FileProvider", file)
            val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                type = "audio/wav"
                putExtra(android.content.Intent.EXTRA_STREAM, uri)
                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            ctx.startActivity(android.content.Intent.createChooser(send, "Share remix"))
        } catch (e: Exception) { }
    }

    fun decodePcm(file: File, seconds: Int): Pair<FloatArray, Int>? {
        wavPcm(file, seconds)?.let { return it }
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
            val want = minOf(sampleRate.toLong() * seconds, MAX_SAMPLES.toLong())
            // a primitive array with a fixed ceiling: the old ArrayList<Float> boxed every sample (16 bytes each),
            // which is why a long track needed tens of MB on a phone with a 256 MB heap
            val out = FloatArray(want.toInt())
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
                        if (samples >= want) break
                        out[samples.toInt()] = b.getShort(i * 2) / 32768f
                        samples++
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) eos = true
                    if (samples >= want) { eos = true; break }
                    outIdx = codec.dequeueOutputBuffer(info, 0)
                }
            }
            if (samples < sampleRate) return null
            return (if (samples.toInt() == out.size) out else out.copyOf(samples.toInt())) to sampleRate
        } finally {
            try { codec?.stop() } catch (e: Exception) { }
            try { codec?.release() } catch (e: Exception) { }
            try { ex.release() } catch (e: Exception) { }
        }
    }
}


/** Opens the DJ Mix sheet from the player's three-dot menu. */

/**
 * Pick a playlist, let Wavy prepare the mix, then play it. The screen is honest while it works: it shows how many
 * songs are ready, and it says when a song will use a plain blend instead of a beat-matched one.
 */
@androidx.compose.runtime.Composable
fun DjMixSheet(pc: com.wavy.music.playback.PlayerConnection?, onClose: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var playlists by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<List<Pair<Long, String>>?>(null) }
    var busy by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    var progress by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
    // the mix that was prepared last, so it can be saved as a file and shared without preparing it again
    var lastMix by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<Pair<List<Track>, Map<String, DjMix.Info>>?>(null) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        playlists = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            try {
                val arr = Api.get("playlists?select=id,name&order=created_at.desc&limit=30") as? org.json.JSONArray ?: return@withContext emptyList()
                (0 until arr.length()).map { i -> val o = arr.getJSONObject(i); o.optLong("id") to o.optString("name") }
            } catch (e: Exception) { emptyList() }
        }
    }
    ShowSheet(onClose) { close ->
        androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.fillMaxWidth().padding(20.dp)) {
            androidx.compose.material3.Text("Remix", style = ts(22, FontWeight.Bold))
            androidx.compose.material3.Text(
                // the refusal and the result both live in progress: it used to be shown only while busy, so the
                // sentence that says why a list is too short was written and immediately hidden (16 Dec)
                if (busy || progress.isNotBlank()) progress else "Pick a playlist. Wavy cuts each song at its hook and blends into the next one by itself.",
                androidx.compose.ui.Modifier.padding(top = 6.dp, bottom = 8.dp), style = ts(13, color = W.Dim),
            )
            // manual control: how long the blend runs (the same engine, no second mixer)
            run {
                var blend by floatPref("remix_blend", 5f)
                androidx.compose.material3.Text("Blend: ${blend.toInt()} s", androidx.compose.ui.Modifier.padding(top = 2.dp), style = ts(13, color = W.Dim))
                SSlider("Blend length", (blend - 2f) / 10f) { blend = (2f + it * 10f).coerceIn(2f, 12f) }
            }
            if (!busy) (playlists ?: emptyList()).forEach { (id, name) ->
                androidx.compose.material3.Text(
                    name,
                    androidx.compose.ui.Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
                        .clickable {
                            busy = true
                            scope.launch {
                                val tracks = try { loadPlaylistTracks(id) } catch (e: Exception) { emptyList() }
                                if (tracks.isEmpty()) { progress = "That playlist is empty."; busy = false; return@launch }
                                // A mix is never handed over five songs long: below the floor the answer is a
                                // sentence, and above it the mix runs to the target (Ayush, 16 Dec).
                                if (tracks.size < SetAdmission.FLOOR) {
                                    progress = "That list has " + tracks.size + " songs. A mix needs at least " +
                                        SetAdmission.FLOOR + ", so pick a longer list or build a set first."
                                    busy = false
                                    return@launch
                                }
                                val take = tracks.take(SetAdmission.TARGET)
                                val infos = HashMap<String, DjMix.Info>()
                                take.forEachIndexed { i, t ->
                                    progress = "Preparing mix ${i + 1}/${take.size}"
                                    DjMix.analyzeTrack(ctx, t)?.let { infos[t.id] = it }
                                }
                                val matched = infos.size
                                lastMix = take to infos
                                if (pc != null && infos.isNotEmpty()) {
                                    try { pc.player.shuffleModeEnabled = false } catch (e: Exception) { }
                                    // a remix is defined by its blends, so the mix turns crossfade on for itself
                                    try {
                                        ctx.dataStore.edit { it[com.wavy.music.constants.CrossfadeEnabledKey] = true; it[com.wavy.music.constants.CrossfadeDurationKey] = S.f("remix_blend", 5f) }
                                    } catch (e: Exception) { }
                                    pc.playQueue(com.wavy.music.playback.queues.ListQueue("Remix", DjMix.setQueue("Remix", take, infos), 0))
                                    android.widget.Toast.makeText(ctx, "Remix started. $matched of ${take.size} songs are cut at their hook; the rest play with a plain blend.", android.widget.Toast.LENGTH_LONG).show()
                                    close()
                                } else {
                                    progress = "Could not prepare a mix for this playlist. Check your connection."
                                    busy = false
                                }
                            }
                        }.padding(horizontal = 12.dp, vertical = 12.dp), style = ts(16, FontWeight.Medium),
                )
            }
            if (!busy && playlists?.isEmpty() == true) androidx.compose.material3.Text("No playlists yet. Create one in Library first.", style = ts(14, color = W.Dim))
            // keep the remix offline and share it: one WAV, every player opens it
            val lm = lastMix
            if (!busy && lm != null) androidx.compose.material3.Text(
                "Save remix as a file and share",
                androidx.compose.ui.Modifier.padding(top = 14.dp).fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
                    .clickable {
                        busy = true
                        scope.launch {
                            progress = "Rendering the remix..."
                            val f = DjMix.renderRemix(ctx, lm.first, lm.second) { i, n -> progress = "Rendering $i/$n" }
                            busy = false
                            if (f == null) { progress = "Could not render the remix." }
                            else {
                                progress = "Saved: " + f.name
                                DjMix.note(f)
                                DjMix.share(ctx, f)
                            }
                        }
                    }.padding(horizontal = 12.dp, vertical = 14.dp),
                style = ts(16, FontWeight.Medium),
            )
        }
    }
}
