// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Wavy's own backend, and the only place the app asks for music data it cannot get itself.
 *
 * All provider decisions live behind it, so switching a provider never needs an app update: ranking, the fallback
 * chain, retries, timeouts and the circuit breaker are all server side. The app sends a recording or a query and
 * gets a plain answer, and shows no provider name anywhere.
 *
 * Routes: POST /identify (audio bytes), GET /search?q=, GET /stream?url=, GET /recommend?artist=&n=
 */
object Gateway {
    private val BASE get() = Api.URL + "/functions/v1/wavy"

    data class Song(val title: String, val artist: String, val album: String, val cover: String?, val link: String?)
    data class Audio(val title: String, val artist: String, val durationSec: Int, val streamUrl: String)

    private val http = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private fun get(url: String): JSONObject? = try {
        val req = Request.Builder().url(url).build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) { android.util.Log.i("WavyGw", "HTTP " + r.code + " " + url.take(80)); null }
            else r.body?.string()?.let { JSONObject(it) }
        }
    } catch (e: Exception) { android.util.Log.i("WavyGw", "failed " + (e.message ?: "?")); null }

    /** The free AcoustID application key, handed out by the backend so the public repo never carries it. */
    suspend fun idKey(): String? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        get(BASE + "/idkey")?.optString("acoustid")?.takeIf { it.isNotBlank() }
    }

    private fun song(o: JSONObject): Song? {
        val title = o.optString("title").trim()
        if (title.isBlank()) return null
        return Song(title, o.optString("artist").trim(), o.optString("album").trim(),
            o.optString("cover").takeIf { it.startsWith("http") }, o.optString("link").takeIf { it.startsWith("http") })
    }

    /** Recognises a recorded clip. The backend stores it, looks it up and deletes it again. */
    /** Wakes the backend before it is needed: a cold start is about a second the listener would otherwise wait. */
    suspend fun warm() = withContext(Dispatchers.IO) { try { get(BASE + "/warm") } catch (e: Exception) { null } }

    suspend fun identify(wav: ByteArray): Song? = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder().url(BASE + "/identify")
                .post(wav.toRequestBody("audio/wav".toMediaType()))
                .build()
            http.newCall(req).execute().use { r ->
                val text = r.body?.string()
                if (text == null) { android.util.Log.i("WavyGw", "identify empty body, HTTP " + r.code); return@withContext null }
                if (!r.isSuccessful) { android.util.Log.i("WavyGw", "identify HTTP " + r.code + " " + text.take(120)); return@withContext null }
                val root = JSONObject(text)
                if (!root.optBoolean("matched")) { android.util.Log.i("WavyGw", "identify no match: " + text.take(160)); return@withContext null }
                song(root.optJSONObject("track") ?: return@withContext null)
            }
        } catch (e: Exception) { android.util.Log.i("WavyGw", "identify failed " + (e.message ?: "?")); null }
    }

    /** Songs for a text query. Metadata only: these are not playable by themselves. */
    suspend fun search(query: String, limit: Int = 10): List<Song> = withContext(Dispatchers.IO) {
        val root = get(BASE + "/search?q=" + java.net.URLEncoder.encode(query, "UTF-8")) ?: return@withContext emptyList()
        val arr = root.optJSONArray("results") ?: return@withContext emptyList()
        val out = ArrayList<Song>()
        for (i in 0 until arr.length()) {
            if (out.size >= limit) break
            arr.optJSONObject(i)?.let { song(it) }?.let { out.add(it) }
        }
        out
    }

    /** A direct audio url for a watch link, used when the app's own stream resolution fails. */
    /** One line for the deck, written by the model from what the deck is doing. Null when the model did not answer. */
    data class Said(val line: String, val model: String, val ms: Long)

    suspend fun say(now: String, artist: String, cut: String, next: String, night: String, crowd: String, party: String, did: String): Said? = withContext(Dispatchers.IO) {
        try {
            val body = JSONObject()
                .put("now", now).put("artist", artist).put("cut", cut).put("next", next)
                .put("night", night).put("crowd", crowd).put("party", party).put("did", did)
            val req = Request.Builder().url(BASE + "/say")
                .post(body.toString().toRequestBody("application/json".toMediaType()))
                .build()
            http.newCall(req).execute().use { r ->
                val text = r.body?.string() ?: return@withContext null
                if (!r.isSuccessful) { android.util.Log.i("WavyAI", "say HTTP " + r.code); return@withContext null }
                val root = JSONObject(text)
                if (!root.optBoolean("ok")) { android.util.Log.i("WavyAI", "say no answer model=" + root.optString("model")); return@withContext null }
                val line = root.optString("line")
                if (line.isBlank()) return@withContext null
                android.util.Log.i("WavyAI", "say model=" + root.optString("model") + " ms=" + root.optLong("ms") + " chars=" + line.length)
                Said(line, root.optString("model"), root.optLong("ms"))
            }
        } catch (e: Exception) { android.util.Log.i("WavyAI", "say failed " + (e.message ?: "?")); null }
    }

    suspend fun stream(watchUrl: String): Audio? = withContext(Dispatchers.IO) {
        val root = get(BASE + "/stream?url=" + java.net.URLEncoder.encode(watchUrl, "UTF-8")) ?: return@withContext null
        val url = root.optString("url").takeIf { it.startsWith("http") } ?: return@withContext null
        Audio(root.optString("title").orEmpty(), "", root.optInt("duration") ?: 0, url)
    }

    data class PlanRow(val id: String, val energy: Int, val why: String)

    /**
     * Asks the backend to order the set for the night stage and to rate each song's energy.
     * The backend does the model call and falls back to a plain curve if it cannot, so a null here means the
     * request itself did not get through and the caller keeps its own order.
     */
    suspend fun plan(languages: List<String>, kinds: List<String>, night: String, crowd: String, songs: List<Song>, party: String = ""): List<PlanRow>? = withContext(Dispatchers.IO) {
        try {
            val body = JSONObject()
                .put("languages", org.json.JSONArray(languages))
                .put("kinds", org.json.JSONArray(kinds))
                .put("night", night)
                .put("crowd", crowd)
                .put("party", party)
                // only the song text leaves the phone: the planner gets a position, never a catalogue id, an account
                // id or anything about the listener
                .put("songs", org.json.JSONArray().also { arr ->
                    songs.forEachIndexed { i, s -> arr.put(JSONObject().put("id", i.toString()).put("title", s.title).put("artist", s.artist)) }
                })
            val req = Request.Builder().url(BASE + "/plan")
                .post(body.toString().toRequestBody("application/json".toMediaType()))
                .build()
            http.newCall(req).execute().use { r ->
                val text = r.body?.string() ?: return@withContext null
                if (!r.isSuccessful) { android.util.Log.i("WavyGw", "plan HTTP " + r.code); return@withContext null }
                val root = JSONObject(text)
                val arr = root.optJSONArray("songs") ?: return@withContext null
                val out = ArrayList<PlanRow>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    out.add(PlanRow(o.optString("id"), o.optInt("energy", 5), o.optString("why")))
                }
                android.util.Log.i("WavyGw", "plan source=" + root.optString("source") + " rows=" + out.size)
                out.ifEmpty { null }
            }
        } catch (e: Exception) { android.util.Log.i("WavyGw", "plan failed " + (e.message ?: "?")); null }
    }

    /** More songs from the same artist, same-language taste kept by the caller. */
    suspend fun recommend(artist: String, n: Int = 12): List<Song> = withContext(Dispatchers.IO) {
        val root = get(BASE + "/recommend?artist=" + java.net.URLEncoder.encode(artist, "UTF-8") + "&n=" + n) ?: return@withContext emptyList()
        val arr = root.optJSONArray("results") ?: return@withContext emptyList()
        val out = ArrayList<Song>()
        for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { song(it) }?.let { out.add(it) }
        out
    }
}
