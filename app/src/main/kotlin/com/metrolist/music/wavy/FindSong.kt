// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.metrolist.music.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Find the song that is playing around the phone.
 *
 * Wavy records ten seconds, hands that clip to a free recognition service and, if that service does not know
 * the song, falls back to the phone's own Chromaprint fingerprint against AcoustID (free, open, 95M prints).
 *
 * The clip is uploaded to an anonymous host that deletes it by itself within an hour, so the recording is never
 * kept anywhere. Recognition needs internet. A live version, a cover or a very new song may not be recognised;
 * then the screen says so instead of guessing.
 */
object FindSong {
    data class Match(
        val title: String,
        val artist: String,
        val score: Float,
        val album: String = "",
        val cover: String? = null,
        val link: String? = null,
        val via: String = ""
    )

    /** The free AcoustID application key, used only for the fallback. Empty means the fallback is skipped. */
    private val key: String get() = BuildConfig.ACOUSTID_KEY

    /** Recognition is available whenever the phone can record: the primary service needs no key. */
    val available: Boolean get() = true

    private const val SAMPLE_RATE = 16000
    private const val RECORD_MS = 8_000
    private const val UA = "Wavy/0.1 (Android)"

    fun canRecord(ctx: Context): Boolean =
        ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    // ---------------------------------------------------------------- the primary service

    /** Sends the clip to Wavy's backend, which stores it, looks it up and deletes it again. */
    suspend fun identifyFile(file: File, onStatus: (String) -> Unit = {}): Match? = withContext(Dispatchers.IO) {
        onStatus("Matching...")
        val bytes = try { file.readBytes() } catch (e: Throwable) { null }
        if (bytes == null || bytes.isEmpty()) return@withContext null
        val m = Net.chain("identify", listOf(
            Net.Provider("backend", 22_000) {
                Gateway.identify(bytes)?.let { Match(it.title, it.artist, 1f, it.album, it.cover, it.link, "backend") }
            }
        ))
        android.util.Log.i("WavyFind", "clip=" + file.name + " bytes=" + bytes.size + " match=" +
            (m?.let { it.title + " | " + it.artist + " | " + it.album } ?: "none"))
        m
    }

    // ---------------------------------------------------------------- the open fallback

    /** The raw AcoustID reply, for the CI check that walks the recognition steps and logs each one. */
    internal suspend fun rawLookup(fingerprint: String, durationSec: Int): String? = try {
        val body = FormBody.Builder().add("client", key).add("duration", durationSec.toString()).add("fingerprint", fingerprint).add("meta", "recordings").build()
        val req = Request.Builder().url("https://api.acoustid.org/v2/lookup").post(body).build()
        http.newCall(req).execute().use { r -> "HTTP " + r.code + " " + (r.body?.string() ?: "").take(300) }
    } catch (e: Exception) { "error: " + (e.message ?: "?") }

    /** CI only: the same lookup the screen does, reported as one line ("title | artist | score"). */
    internal suspend fun ciMatch(fingerprint: String, durationSec: Int): String {
        val m = withContext(Dispatchers.IO) { lookup(fingerprint, durationSec) } ?: return "no match"
        return m.title + " | " + m.artist + " | score=" + String.format(java.util.Locale.US, "%.2f", m.score)
    }

    /** One AcoustID lookup for a fingerprint. Returns the best recording or null. */
    private fun lookup(fingerprint: String, durationSec: Int): Match? {
        if (key.isBlank()) return null
        val body = FormBody.Builder()
            .add("client", key)
            .add("duration", durationSec.toString())
            .add("fingerprint", fingerprint)
            .add("meta", "recordings")
            .build()
        val req = Request.Builder().url("https://api.acoustid.org/v2/lookup").post(body).build()
        return try {
            http.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return null
                val text = r.body?.string() ?: return null
                val root = JSONObject(text)
                if (root.optString("status") != "ok") return null
                val results = root.optJSONArray("results") ?: return null
                var best: Match? = null
                for (i in 0 until results.length()) {
                    val res = results.getJSONObject(i)
                    val score = res.optDouble("score", 0.0).toFloat()
                    val recs = res.optJSONArray("recordings") ?: continue
                    for (j in 0 until recs.length()) {
                        val rec = recs.getJSONObject(j)
                        val title = rec.optString("title")
                        if (title.isBlank()) continue
                        val artists = rec.optJSONArray("artists")
                        val artist = if (artists != null && artists.length() > 0)
                            (0 until artists.length()).mapNotNull { k -> artists.optJSONObject(k)?.optString("name")?.takeIf { it.isNotBlank() } }.joinToString(", ")
                        else ""
                        if (best == null || score > best!!.score) best = Match(title, artist, score, via = "AcoustID")
                        break
                    }
                }
                best
            }
        } catch (e: Exception) { null }
    }

    // ---------------------------------------------------------------- recording

    /**
     * Records ten seconds of mono PCM. One straight take: the primary service wants a continuous clip, and a
     * single take is cheaper on a small phone than re-hashing a growing buffer every couple of seconds.
     */
    private fun record(ms: Int, onStatus: (String) -> Unit): ShortArray? {
        val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = try {
            AudioRecord(MediaRecorder.AudioSource.MIC, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, SAMPLE_RATE * 2))
        } catch (e: Throwable) { null } ?: run { onStatus("This phone will not open the microphone."); return null }
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            try { rec.release() } catch (e: Throwable) { }
            onStatus("The microphone is busy. Close other recording apps and try again.")
            return null
        }
        val want = SAMPLE_RATE * ms / 1000
        val out = ShortArray(want)
        try {
            rec.startRecording()
            var got = 0
            var last = ""
            while (got < want) {
                val n = rec.read(out, got, want - got)
                if (n <= 0) break
                got += n
                val st = if (got < want / 2) "Listening..." else "Still listening..."
                if (st != last) { onStatus(st); last = st }
            }
            if (got <= 0) return null
            return if (got == want) out else out.copyOf(got)
        } catch (e: Throwable) { return null
        } finally {
            try { rec.stop() } catch (e: Exception) { }
            try { rec.release() } catch (e: Exception) { }
        }
    }

    /** Writes mono 16-bit PCM to a WAV file the clip host and the gateway can both read. */
    private fun wavFile(ctx: Context, pcm: ShortArray): File {
        val f = File(ctx.cacheDir, "listen.wav")
        java.io.DataOutputStream(java.io.BufferedOutputStream(f.outputStream())).use { o ->
            val dataLen = pcm.size * 2
            fun le32(v: Int) { o.write(v and 0xff); o.write((v shr 8) and 0xff); o.write((v shr 16) and 0xff); o.write((v shr 24) and 0xff) }
            fun le16(v: Int) { o.write(v and 0xff); o.write((v shr 8) and 0xff) }
            o.writeBytes("RIFF"); le32(36 + dataLen); o.writeBytes("WAVEfmt "); le32(16)
            le16(1); le16(1); le32(SAMPLE_RATE); le32(SAMPLE_RATE * 2); le16(2); le16(16)
            o.writeBytes("data"); le32(dataLen)
            val bb = java.nio.ByteBuffer.allocate(dataLen).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            for (s in pcm) bb.putShort(s)
            o.write(bb.array())
        }
        return f
    }

    /** Records, recognises, and falls back to the open fingerprint database when the primary service is unsure. */
    suspend fun listen(ctx: Context, onStatus: (String) -> Unit): Match? = withContext(Dispatchers.IO) {
        // CI only: a file pushed over adb stands in for the microphone, and it wins whichever way the screen starts
        ciFile?.let { f -> ciFile = null; return@withContext identifyFile(f, onStatus) }
        if (!canRecord(ctx)) { onStatus("Microphone permission is needed."); return@withContext null }
        val pcm = record(RECORD_MS, onStatus) ?: return@withContext null
        val wav = try { wavFile(ctx, pcm) } catch (e: Throwable) { null }
        if (wav != null) {
            val m = identifyFile(wav) { onStatus(it) }
            try { wav.delete() } catch (e: Exception) { }
            if (m != null) return@withContext m
        }
        if (key.isNotBlank() && Fingerprint.available) {
            onStatus("Trying the open database...")
            val fp = Fingerprint.of(pcm, SAMPLE_RATE)
            if (fp != null) {
                val m = lookup(fp, pcm.size / SAMPLE_RATE)
                if (m != null && m.score >= 0.5f) return@withContext m
            }
        }
        null
    }

    /**
     * CI only: identify a file that was pushed over adb instead of the microphone, so the same screen and the
     * same result card can be exercised on an emulator that has no microphone at all.
     */
    @Volatile internal var ciFile: File? = null

    /** CI only: the answer the route worked out, shown by the screen exactly as a live attempt would be. */
    @Volatile internal var ciResult: Match? = null

    /** Bumped when [ciFile] is set, so the screen restarts its attempt instead of reading a value that arrived late. */
    private val ciTickState = androidx.compose.runtime.mutableIntStateOf(0)
    internal var ciTick: Int
        get() = ciTickState.intValue
        set(v) { ciTickState.intValue = v }
}
