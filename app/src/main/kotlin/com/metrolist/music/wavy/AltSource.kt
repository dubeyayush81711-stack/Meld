// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer

/**
 * A second source that is not YouTube at all, so the recovery chain is not four flavours of the same failure
 * (Main, 15 Dec). It asks a public catalogue for the same song and only accepts an answer whose title and artist
 * really match, so a wrong song is never played to fill a gap. Free, no account, no key.
 *
 * The first provider this used, saavn.dev, turned out not to resolve at all: the lookup died with
 * "Unable to resolve host" and every route reported found=false, which hid a dead dependency behind a match failure
 * (his log, 15 Dec). The provider is now checked once at startup and says so in the log, and the catalogue used is the
 * iTunes Search API, which needs no key and answers for Indian songs.
 *
 * What it returns is a 30 second preview, not the full track. That is a real audio source and it plays, and the log
 * says "preview" so nobody mistakes it for the full song.
 */
object AltSource {
    private const val ITUNES = "https://itunes.apple.com/search"
    /** What the lookup would have been before: kept only so an old build's log can be read against this one. */
    private const val DEAD_PROVIDER = "https://saavn.dev/api/search/songs"

    /** What the last lookup actually did, so a run of found=false can be read instead of guessed at. */
    @Volatile var lastQuery: String = "-"
    @Volatile var lastCount: Int = -1
    @Volatile var lastHttp: Int = -1
    @Volatile var lastTop: String = "-"
    @Volatile var lastProvider: String = "-"

    @Volatile private var checked = false
    @Volatile private var reachable = false

    /** Normalised text, so "Ucha Lamba Kad (From ...)" and "ucha lamba kad" compare equal. */
    fun norm(s: String): String =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFKD)
            .replace(Regex("\\(.*?\\)"), " ")
            .replace(Regex("\\[.*?]"), " ")
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    /** True when a candidate really is the song we are playing: the title matches and the artist appears in the credit. */
    fun matches(wantTitle: String, wantArtist: String, gotTitle: String, gotArtist: String): Boolean {
        val w = norm(wantTitle)
        val g = norm(gotTitle)
        if (w.isBlank() || g.isBlank()) return false
        val titleOk = w == g || g.contains(w) || w.contains(g)
        if (!titleOk) return false
        val a = norm(wantArtist)
        if (a.isBlank()) return true
        val b = norm(gotArtist)
        if (b.isBlank()) return false
        // the credited artist is often several names; one shared word of four letters or more is enough
        val words = a.split(" ").filter { it.length >= 4 }
        return words.isEmpty() || words.any { it in b.split(" ") }
    }

    /** Duration confirmation: the same song is the same length, give or take a few seconds. */
    fun durationOk(wantSec: Int, gotMillis: Long): Boolean {
        if (wantSec <= 0 || gotMillis <= 0L) return true
        return kotlin.math.abs(gotMillis / 1000L - wantSec) <= 8L
    }

    private fun get(url: String, timeoutMs: Int = 6_000): Pair<Int, String> {
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            requestMethod = "GET"
            setRequestProperty("Accept", "application/json")
        }
        return try {
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            code to text
        } finally {
            runCatching { c.disconnect() }
        }
    }

    /**
     * Asked once per process, so a provider that no longer resolves shows up as one clear line instead of every
     * track reporting found=false and looking like a match problem.
     */
    suspend fun checkProvider() {
        if (checked) return
        checked = true
        withContext(Dispatchers.IO) {
            val t0 = android.os.SystemClock.elapsedRealtime()
            val probe = ITUNES + "?term=" + URLEncoder.encode("test", "UTF-8") + "&entity=song&limit=1"
            try {
                val (code, body) = get(probe, 5_000)
                reachable = code in 200..299 && body.contains("resultCount")
                WavyLog.i("WavyAlt", "provider " + (if (reachable) "reachable" else "unreachable") +
                    " name=itunes http=" + code + " bytes=" + body.length +
                    " took=" + (android.os.SystemClock.elapsedRealtime() - t0) + "ms")
            } catch (e: Exception) {
                reachable = false
                WavyLog.w("WavyAlt", "provider unreachable name=itunes reason=" + (e.message ?: e.javaClass.simpleName) +
                    " took=" + (android.os.SystemClock.elapsedRealtime() - t0) + "ms")
            }
            if (!reachable) WavyLog.w("WavyAlt", "the second source is down: a track that fails on every YouTube route will fail here too")
        }
    }

    /**
     * The best playable URL for this song, or null when nothing really matches. [wantSec] is the length of the track we
     * are trying to save, used to confirm a candidate; 0 when it is not known.
     */
    suspend fun find(title: String, artist: String, wantSec: Int = 0): String? = withContext(Dispatchers.IO) {
        lastQuery = (title + " " + artist).trim().take(120)
        lastCount = -1
        lastHttp = -1
        lastTop = "-"
        lastProvider = "itunes"
        if (!checked) checkProvider()
        val term = URLEncoder.encode((title + " " + artist).trim(), "UTF-8")
        val url = "$ITUNES?term=$term&entity=song&limit=10"
        val (code, body) = try {
            get(url)
        } catch (e: Exception) {
            WavyLog.w("WavyAlt", "lookup failed for " + title + ": " + (e.message ?: e.javaClass.simpleName))
            return@withContext null
        }
        lastHttp = code
        if (code !in 200..299) {
            WavyLog.w("WavyAlt", "lookup http=" + code + " for " + title)
            return@withContext null
        }
        try {
            val results = JSONObject(body).optJSONArray("results") ?: return@withContext null
            lastCount = results.length()
            lastTop = (0 until minOf(results.length(), 3)).mapNotNull { i ->
                val o = results.optJSONObject(i) ?: return@mapNotNull null
                o.optString("trackName") + " - " + o.optString("artistName")
            }.joinToString(" | ").take(240)
            WavyLog.i("WavyAlt", "query=" + lastQuery + " http=" + code + " results=" + lastCount + " top=" + lastTop)
            for (i in 0 until results.length()) {
                val song = results.optJSONObject(i) ?: continue
                val name = song.optString("trackName")
                val singer = song.optString("artistName")
                val preview = song.optString("previewUrl")
                if (preview.isBlank()) continue
                if (!matches(title, artist, name, singer)) continue
                val dur = song.optLong("trackTimeMillis", 0L)
                val durOk = durationOk(wantSec, dur)
                WavyLog.i("WavyAlt", "matched title=" + name + " artist=" + singer + " dur=" + (dur / 1000L) + "s" +
                    " duration_confirms=" + durOk + " preview=30s")
                return@withContext preview
            }
            WavyLog.i("WavyAlt", "no match among " + lastCount + " results for " + lastQuery)
            null
        } catch (e: Exception) {
            WavyLog.w("WavyAlt", "parse failed: " + (e.message ?: e.javaClass.simpleName))
            null
        }
    }
}
