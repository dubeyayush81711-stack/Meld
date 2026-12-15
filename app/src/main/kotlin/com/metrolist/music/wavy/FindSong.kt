// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.wavy.music.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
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
        val via: String = "",
        /** The catalogue's own id for this song, filled only when the answer was checked against it. */
        val trackId: String? = null,
        /** True when the catalogue really has this song and it can be played. A lead is not a hit. */
        val verified: Boolean = false,
    )

    /** The free AcoustID application key, used only for the fallback. Empty means the fallback is skipped. */
    private val key: String get() = BuildConfig.ACOUSTID_KEY.ifBlank { runtimeKey ?: "" }

    /** The key comes from the backend at runtime (registered for Wavy on acoustid.org), fetched once per run. */
    @Volatile private var runtimeKey: String? = null
    private suspend fun ensureKey() {
        if (key.isNotBlank()) return
        runtimeKey = try { Gateway.idKey() } catch (e: Exception) { null }
        android.util.Log.i("WavyFind", "acoustid key " + (if (key.isNotBlank()) "ready" else "unavailable"))
    }

    /** Recognition is available whenever the phone can record: the primary service needs no key. */
    val available: Boolean get() = true

    private const val SAMPLE_RATE = 16000
    /** Five and a half seconds: the recognition service wants a few seconds, not eight. */
    private const val RECORD_MS = 5_500
    /** The first request leaves after three seconds of sound, while the rest is still being recorded. */
    private const val EARLY_MS = 3_000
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
        val t0 = android.os.SystemClock.elapsedRealtime()
        onStatus("Matching...")
        val bytes = try { file.readBytes() } catch (e: Throwable) { null }
        if (bytes == null || bytes.isEmpty()) return@withContext null
        val m = Net.chain("identify", listOf(
            Net.Provider("backend", 22_000) {
                Gateway.identify(bytes)?.let { Match(it.title, it.artist, 0.6f, it.album, it.cover, it.link, "backend") }   // one free service and no second opinion: a match, not a certainty
            }
        ))?.let { verifyPlayable(it) }
        android.util.Log.i("WavyFind", "clip=" + file.name + " bytes=" + bytes.size + " match=" +
            (m?.let { it.title + " | " + it.artist + " | " + it.album } ?: "none"))
        android.util.Log.i("WavyFind", "timing total=" + (android.os.SystemClock.elapsedRealtime() - t0) + "ms bytes=" + bytes.size)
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
    private suspend fun record(ctx: Context, ms: Int, onStatus: (String) -> Unit, onEarly: (Match) -> Unit = {}): ShortArray? = withContext(Dispatchers.IO) {
        val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = try {
            AudioRecord(MediaRecorder.AudioSource.MIC, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, SAMPLE_RATE * 2))
        } catch (e: Throwable) { null } ?: run { onStatus("This phone will not open the microphone."); return@withContext null }
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            try { rec.release() } catch (e: Throwable) { }
            onStatus("The microphone is busy. Close other recording apps and try again.")
            return@withContext null
        }
        val want = SAMPLE_RATE * ms / 1000
        val earlyWant = SAMPLE_RATE * EARLY_MS / 1000
        val out = ShortArray(want)
        // a detached scope: the early request must be able to outlive the recording that started it
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        var earlyJob: Job? = null
        var got = 0
        try {
            rec.startRecording()
            var last = ""
            while (got < want) {
                if (cancelled) break
                val n = rec.read(out, got, want - got)
                if (n <= 0) break
                got += n
                if (earlyJob == null && got >= earlyWant) {
                    // the first three seconds are enough for the service: send them now, keep recording meanwhile
                    val snap = out.copyOf(got)
                    onStatus("Matching...")
                    earlyJob = scope.launch {
                        // two answers race on the first three seconds: the backend service and the open
                        // fingerprint database. Whichever recognises the song first is the one shown.
                        val other = scope.launch {
                            if (key.isBlank() || !Fingerprint.available) return@launch
                            try {
                                val fp = Fingerprint.of(snap, SAMPLE_RATE) ?: return@launch
                                val m = lookup(fp, snap.size / SAMPLE_RATE)
                                if (m != null && m.score >= 0.5f) earlyHit.compareAndSet(null, m)
                            } catch (e: Exception) { }
                        }
                        val m = try { matchClip(ctx, snap, "listen_early.wav") { } } catch (e: Exception) { null }
                        if (m != null && earlyHit.compareAndSet(null, m)) onEarly(m.copy(score = 0.5f))   // first look: a lead, not a verdict
                        if (earlyHit.get() == null) other.cancel()
                    }
                    continue
                }
                if (earlyHit.get() != null) break
                val st = if (got < want / 2) "Listening..." else "Still listening..."
                if (st != last) { onStatus(st); last = st }
            }
        } catch (e: Throwable) { if (got <= 0) return@withContext null
        } finally {
            try { rec.stop() } catch (e: Exception) { }
            try { rec.release() } catch (e: Exception) { }
        }
        if (got <= 0) return@withContext null
        return@withContext if (got == want) out else out.copyOf(got)
    }

    /** Writes mono 16-bit PCM to a WAV file the clip host and the gateway can both read. */
    private fun wavFile(ctx: Context, pcm: ShortArray, name: String = "listen.wav"): File {
        val f = File(ctx.cacheDir, name)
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

    /** One clip through the backend, with its own file so an early attempt and the full one never collide. */
    private suspend fun matchClip(ctx: Context, pcm: ShortArray, name: String, onStatus: (String) -> Unit): Match? {
        val f = try { wavFile(ctx, pcm, name) } catch (e: Throwable) { null } ?: return null
        return try { identifyFile(f, onStatus) } finally { try { f.delete() } catch (e: Exception) { } }
    }

    /**
     * Records, recognises, and falls back to the open fingerprint database when the primary service is unsure.
     *
     * The clip is five and a half seconds, and the first request leaves after three of them: the recognition
     * service works on the first seconds anyway, so waiting for the whole take only added time. If that early
     * request answers while the rest is still being recorded, the recording stops there and the result is shown.
     */
    suspend fun listen(ctx: Context, onStatus: (String) -> Unit, onProvisional: (Match) -> Unit = {}): Match? = withContext(Dispatchers.IO) {
        // CI only: a file pushed over adb stands in for the microphone, and it wins whichever way the screen starts
        ciFile?.let { f -> ciFile = null; return@withContext identifyFile(f, onStatus) }
        if (!canRecord(ctx)) { onStatus("Microphone permission is needed."); return@withContext null }
        cancelled = false
        val t0 = android.os.SystemClock.elapsedRealtime()
        // the first three seconds are asked while the rest is still recording: that answer is shown at once as a lead
        // ("might be this"), and the full clip then either confirms it or replaces it. Two looks at two lengths of the
        // same audio is the cross-check that needs no second service and no key.
        val pcm = record(ctx, RECORD_MS, onStatus) { prov -> onProvisional(prov) } ?: return@withContext null
        val recMs = android.os.SystemClock.elapsedRealtime() - t0
        val early = earlyHit.getAndSet(null)
        onStatus("Matching...")
        val full = matchClip(ctx, pcm, "listen.wav") { onStatus(it) }
        if (Fingerprint.available) ensureKey()
        val open = if (key.isNotBlank() && Fingerprint.available) {
            onStatus("Checking the open database...")
            try { Fingerprint.of(pcm, SAMPLE_RATE)?.let { lookup(it, pcm.size / SAMPLE_RATE) }?.takeIf { it.score >= 0.5f } } catch (e: Exception) { null }
        } else null
        val out = when {
            // the open fingerprint database and the service name the same song: that is as sure as this gets for free
            open != null && (full != null || early != null) && agree(open, full ?: early!!) -> full ?: early!!.copy(score = 0.95f, via = "backend + AcoustID")
            open != null && full == null && early == null -> open.copy(score = open.score.coerceAtMost(0.8f))
            full != null && early != null && agree(full, early) -> full.copy(score = 0.92f, via = "backend, two clips")
            full != null -> full.copy(score = 0.65f)
            early != null -> early
            else -> null
        }?.let { verifyPlayable(it) }
        // a wrong song has to be findable afterwards: the clip's own hash plus what each engine said, in the error log
        try {
            if (out != null && (early == null || full == null || !agree(early, full))) {
                val d = java.security.MessageDigest.getInstance("SHA-256").digest(pcm.take(16000).fold(java.nio.ByteBuffer.allocate(32000)) { b, sh -> b.putShort(sh); b }.array())
                val hash = d.take(6).joinToString("") { String.format(java.util.Locale.US, "%02x", it) }
                ErrorLog.report("identify", "clip=" + hash + " early=" + (early?.let { it.title + "/" + it.artist + "@" + it.score } ?: "-") +
                    " full=" + (full?.let { it.title + "/" + it.artist + "@" + it.score } ?: "-") +
                    " open=" + (open?.let { it.title + "/" + it.score } ?: "-") + " shown=" + out.title + "/" + out.artist + "@" + out.score)
            }
        } catch (e: Exception) { }
        android.util.Log.i("WavyFind", "timing result record=" + recMs + "ms total=" + (android.os.SystemClock.elapsedRealtime() - t0) +
            "ms early=" + (early != null) + " full=" + (full != null) + " open=" + (open != null) + " score=" + (out?.score ?: 0f) + " via=" + (out?.via ?: "-"))
        out
    }

    /**
     * An answer only counts as a hit when Wavy can really play it: the catalogue is asked for the song and the reply is
     * matched on the title and the artist, with the spellings the catalogue actually uses ("Lollypop Lageli" for
     * "Lollipop Lagelu"). Nothing playable means the answer is reported as a lead, not as found (Ayush, 14 Dec).
     */
    private suspend fun verifyPlayable(m: Match): Match {
        val q = (m.title + " " + m.artist).trim()
        if (q.isBlank()) return m
        val rows = try {
            (Api.rpc("search_all", JSONObject().put("p_q", q).put("p_limit", 8)) as? JSONObject)?.optJSONArray("songs")?.tracks()
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
        var t = RecCheck.verify(m.title, m.artist, rows.orEmpty())
        var via = "catalogue"
        if (t == null) {
            // the catalogue's own search does not index every Bhojpuri or older upload (measured: 1 of 10 famous Bhojpuri
            // songs resolve there). YouTube Music itself does, so it is asked directly, with the same rule: the title and
            // the artist still have to agree, otherwise a wrong song would be called a hit (Ayush, 14 Dec)
            val live = try { roomSearch(q, 10) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { emptyList() }
            t = RecCheck.verify(m.title, m.artist, live)
            via = "live search"
        }
        android.util.Log.i("WavyFind", "verify q=" + q + " rows=" + (rows?.size ?: 0) + " via=" + (if (t != null) via else "none") + " playable=" + (t?.id ?: "none"))
        return if (t == null) m.copy(verified = false, score = m.score.coerceAtMost(0.45f))
        else m.copy(trackId = t.id, cover = m.cover ?: t.cover, verified = true)
    }

    /** Two answers name the same song when their titles and artists overlap: "Akhriyan Gulab" vs "Akhriyan Gulab (Song)". */
    private fun agree(a: Match, b: Match): Boolean {
        fun words(s: String) = s.lowercase().replace(Regex("[^a-z0-9\\u0900-\\u0DFF ]"), " ").split(" ").filter { it.length > 2 }.toSet()
        val ta = words(a.title); val tb = words(b.title)
        if (ta.isEmpty() || tb.isEmpty()) return false
        val titleOverlap = (ta intersect tb).size.toFloat() / minOf(ta.size, tb.size)
        if (titleOverlap < 0.6f) return false
        val aa = words(a.artist); val ab = words(b.artist)
        if (aa.isEmpty() || ab.isEmpty()) return true
        return (aa intersect ab).isNotEmpty()
    }

    /** Set when the listener backs out of the screen: the take stops there instead of finishing into the void. */
    @Volatile private var cancelled = false
    fun cancel() { cancelled = true }

    /** The early request's answer, if it arrived while the clip was still being recorded. */
    private val earlyHit = java.util.concurrent.atomic.AtomicReference<Match?>(null)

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

/**
 * The player's own audio, handed to the recognition test: the service fills these in, so a clip can be recorded from
 * real playback on a phone that is playing music (Main, 15 Dec). Nothing happens unless a clip is armed.
 */
object FpTap {
    var start: ((Int) -> Boolean)? = null
    var stop: ((java.io.File) -> Int)? = null

    /** Records [seconds] of what is playing into [file]; returns the bytes written (0 when nothing played). */
    fun record(file: java.io.File, seconds: Int): Int {
        val go = start ?: return 0
        if (!go(seconds)) return 0
        try { Thread.sleep(seconds * 1000L + 400L) } catch (e: InterruptedException) { Thread.currentThread().interrupt() }
        return stop?.invoke(file) ?: 0
    }
}
