// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.metrolist.music.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Find the song that is playing around the phone.
 *
 * Wavy records a few seconds, makes a Chromaprint fingerprint on the phone and asks AcoustID (free, open
 * database, 95M fingerprints) which recording it is. Then it looks that recording up in Wavy's own catalogue.
 * No Shazam brand, no Shazam API: the fingerprints and the database are open.
 *
 * Honest limits: AcoustID knows released recordings, so a live version, a cover or a very new song may not be
 * there. When nothing matches in twelve seconds it says so instead of guessing.
 */
object FindSong {
    data class Match(val title: String, val artist: String, val score: Float)

    /** The free AcoustID application key. Empty means the feature stays hidden rather than half working. */
    private val key: String get() = BuildConfig.ACOUSTID_KEY

    val available: Boolean get() = key.isNotBlank() && Fingerprint.available

    private const val SAMPLE_RATE = 11025
    /** How much audio the fingerprint looks at: enough for a match, fixed cost every round. */
    private const val FINGERPRINT_WINDOW_S = 8
    private const val FIRST_CHUNK_MS = 3000
    private const val CHUNK_MS = 2500
    private const val MAX_MS = 12000

    fun canRecord(ctx: Context): Boolean =
        ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private val http = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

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
                        if (best == null || score > best!!.score) best = Match(title, artist, score)
                        break
                    }
                }
                best
            }
        } catch (e: Exception) { null }
    }

    /** Records up to twelve seconds in short chunks and asks after each one: a confident match ends it early. */
    suspend fun listen(ctx: Context, onStatus: (String) -> Unit): Match? = withContext(Dispatchers.IO) {
        if (!canRecord(ctx)) { onStatus("Microphone permission is needed."); return@withContext null }
        val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = try {
            AudioRecord(MediaRecorder.AudioSource.MIC, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, SAMPLE_RATE * 2))
        } catch (e: Throwable) { null } ?: run { onStatus("This phone will not open the microphone."); return@withContext null }
        if (rec.state != AudioRecord.STATE_INITIALIZED) { try { rec.release() } catch (e: Throwable) { }; onStatus("The microphone is busy. Close other recording apps and try again."); return@withContext null }
        val all = ArrayList<Short>(SAMPLE_RATE * 13)
        try {
            rec.startRecording()
            var recordedMs = 0
            var chunkMs = FIRST_CHUNK_MS
            while (recordedMs < MAX_MS) {
                onStatus(if (recordedMs == 0) "Listening..." else "Still listening...")
                val want = SAMPLE_RATE * chunkMs / 1000
                val buf = ShortArray(want)
                var got = 0
                while (got < want) {
                    val n = rec.read(buf, got, minOf(want - got, buf.size - got))
                    if (n <= 0) break
                    got += n
                }
                if (got <= 0) break
                for (i in 0 until got) all.add(buf[i])
                recordedMs += chunkMs
                chunkMs = CHUNK_MS
                // fingerprint the last few seconds only: re-hashing the whole buffer every chunk grew the work
                // each round and is what made the phone crawl while it listened (seen on the API 30 test phone)
                val window = SAMPLE_RATE * FINGERPRINT_WINDOW_S
                val tail = if (all.size <= window) all.toShortArray() else all.subList(all.size - window, all.size).toShortArray()
                val fp = Fingerprint.of(tail, SAMPLE_RATE) ?: continue
                onStatus("Checking...")
                val m = lookup(fp, recordedMs / 1000)
                if (m != null && m.score >= 0.5f) return@withContext m
            }
            null
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (e: Throwable) { null
        } finally {
            try { rec.stop() } catch (e: Exception) { }
            try { rec.release() } catch (e: Exception) { }
        }
    }
}
