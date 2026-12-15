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
 */
object AltSource {
    private const val BASE = "https://saavn.dev/api/search/songs"

    /** What the last lookup actually did, so a run of found=false can be read instead of guessed at. */
    @Volatile var lastQuery: String = "-"
    @Volatile var lastCount: Int = -1
    @Volatile var lastHttp: Int = -1
    @Volatile var lastTop: String = "-"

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

    /** The best playable URL for this song, or null when nothing really matches. */
    suspend fun find(title: String, artist: String): String? = withContext(Dispatchers.IO) {
        val q = URLEncoder.encode("$title $artist", "UTF-8")
        lastQuery = (title + " " + artist).trim().take(120)
        lastCount = -1
        lastHttp = -1
        lastTop = "-"
        val body = try {
            val c = (URL("$BASE?query=$q&limit=10").openConnection() as HttpURLConnection).apply {
                connectTimeout = 6_000; readTimeout = 6_000; requestMethod = "GET"
                setRequestProperty("Accept", "application/json")
            }
            val text = c.inputStream.bufferedReader().use { it.readText() }
            val code = c.responseCode
            c.disconnect()
            lastHttp = code
            WavyLog.i("WavyAlt", "lookup title=" + title + " artist=" + artist + " http=" + code + " bytes=" + text.length)
            if (code !in 200..299) return@withContext null
            text
        } catch (e: Exception) {
            WavyLog.i("WavyAlt", "lookup failed for " + title + ": " + (e.message ?: "?"))
            return@withContext null
        }
        try {
            val results = JSONObject(body).optJSONObject("data")?.optJSONArray("results") ?: return@withContext null
            lastCount = results.length()
            lastTop = (0 until minOf(results.length(), 3)).mapNotNull { i ->
                val o = results.optJSONObject(i) ?: return@mapNotNull null
                o.optString("name") + " - " + (o.optJSONObject("artists")?.optJSONObject("primary")
                    ?.let { p -> p.keys().asSequence().mapNotNull { p.optJSONObject(it)?.optString("name") }.joinToString(" ") }
                    ?: o.optString("primaryArtists"))
            }.joinToString(" | ").take(240)
            WavyLog.i("WavyAlt", "results=" + lastCount + " top=" + lastTop)
            for (i in 0 until results.length()) {
                val song = results.optJSONObject(i) ?: continue
                val name = song.optString("name")
                val singer = song.optJSONObject("artists")?.optJSONObject("primary")
                    ?.let { p -> p.keys().asSequence().mapNotNull { p.optJSONObject(it)?.optString("name") }.joinToString(" ") }
                    ?: song.optString("primaryArtists")
                if (!matches(title, artist, name, singer)) continue
                val urls = song.optJSONArray("downloadUrl") ?: continue
                var best: String? = null
                var bestQ = 0
                for (j in 0 until urls.length()) {
                    val u = urls.optJSONObject(j) ?: continue
                    val link = u.optString("link")
                    val quality = u.optString("quality").filter { it.isDigit() }.toIntOrNull() ?: 0
                    if (link.isNotBlank() && quality >= bestQ) { best = link; bestQ = quality }
                }
                if (best != null) {
                    android.util.Log.i("WavyAlt", "matched title=" + name + " artist=" + singer + " quality=" + bestQ)
                    return@withContext best
                }
            }
            null
        } catch (e: Exception) {
            android.util.Log.i("WavyAlt", "parse failed: " + (e.message ?: "?"))
            null
        }
    }
}
