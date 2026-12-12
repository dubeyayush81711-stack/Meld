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

/** The listening sheet: rings that breathe, one honest line of status, and a way out at every step. */
@Composable
fun FindSongOverlay(onClose: () -> Unit, onFound: (FindSong.Match) -> Unit) {
    val ctx = LocalContext.current
    // the sheet owns the whole flow: ask, listen, result - a grant starts listening at once, no second tap
    var phase by remember { mutableStateOf(if (FindSong.canRecord(ctx)) 1 else 0) }   // 0 need permission, 1 listening, 2 found, 3 no match, 4 denied
    var status by remember { mutableStateOf("Listening...") }
    var result by remember { mutableStateOf<FindSong.Match?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok ->
        phase = if (ok) 1 else 4
    }
    LaunchedEffect(phase, attempt) {
        if (phase != 1) return@LaunchedEffect
        status = "Listening..."
        val m = try { FindSong.listen(ctx) { status = it } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Throwable) { null }
        result = m
        if (m != null) { phase = 2; onFound(m) } else phase = 3
    }
    LaunchedEffect(Unit) { if (phase == 0) ask.launch(android.Manifest.permission.RECORD_AUDIO) }
    val pulse = rememberInfiniteTransition(label = "pulse")
    val k by pulse.animateFloat(0f, 1f, infiniteRepeatable(tween(1400), RepeatMode.Restart), label = "k")
    val listening = phase == 1
    Box(Modifier.fillMaxSize().background(Color(0xF20B0B0D)), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(28.dp)) {
            Box(Modifier.size(180.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    if (listening) {
                        val c = Offset(size.width / 2f, size.height / 2f)
                        for (i in 0..2) {
                            val t = ((k + i / 3f) % 1f)
                            drawCircle(W.Pink.copy(alpha = 0.28f * (1f - t)), radius = size.minDimension * (0.22f + 0.28f * t), center = c)
                        }
                    }
                }
                Box(Modifier.size(74.dp).clip(CircleShape).background(W.Pink), contentAlignment = Alignment.Center) {
                    Text("♪", style = ts(30, FontWeight.Bold, Color.White))
                }
            }
            Spacer(Modifier.height(22.dp))
            val title = when (phase) {
                0 -> "Microphone permission"
                1 -> "Listening for the song"
                2 -> "Found it"
                3 -> "No match"
                else -> "Microphone is blocked"
            }
            Text(title, style = ts(20, FontWeight.Bold), textAlign = TextAlign.Center)
            val line = when (phase) {
                0 -> "Wavy needs the microphone to hear the song. Allow it and listening starts by itself."
                1 -> status
                2 -> result?.let { "${it.title} - ${it.artist}" } ?: "Found the song."
                3 -> "Nothing matched. Move closer to the speaker and try again."
                else -> "Allow the microphone in Settings > Apps > Wavy > Permissions, then come back."
            }
            Text(line, Modifier.padding(top = 8.dp), style = ts(13, color = W.Dim), textAlign = TextAlign.Center)
            Spacer(Modifier.height(26.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (phase == 3) Text("Try again", Modifier.clip(RoundedCornerShape(50)).background(W.Pink).clickable { attempt++; phase = 1 }.padding(horizontal = 24.dp, vertical = 12.dp), style = ts(15, FontWeight.SemiBold))
                if (phase == 4) Text("Open settings", Modifier.clip(RoundedCornerShape(50)).background(W.Pink).clickable {
                    try { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", ctx.packageName, null)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { }
                }.padding(horizontal = 24.dp, vertical = 12.dp), style = ts(15, FontWeight.SemiBold))
                Text(if (listening) "Cancel" else "Close", Modifier.clip(RoundedCornerShape(50)).background(Color(0x22FFFFFF)).clickable { onClose() }.padding(horizontal = 26.dp, vertical = 12.dp), style = ts(15, FontWeight.Medium))
            }
        }
    }
}
