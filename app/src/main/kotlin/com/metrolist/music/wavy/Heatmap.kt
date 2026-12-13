// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Where the hook really is: YouTube's own "most replayed" heatmap.
 *
 * The heatmap is the aggregate of where listeners replay a video, which is the chorus far more reliably than anything
 * we can detect from the audio in a few seconds (this is also exactly how NAUX does it). One hundred buckets, each a
 * share of the video's own peak. The hook is the hottest sustained run: entry just before it starts climbing, exit
 * where it falls away. No key, no account, nothing leaves the phone but a video id.
 *
 * A hook the listener dragged always wins over this, and both are stored, so the same song opens on the same part next
 * time (Ayush, Dec 14: "famous part ache se nahi bajne de raha").
 */
object Heatmap {
    private val http = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .build()

    private const val KEY = "AIzaSyAO_FJ2SlqU8Q4STEHLGCilw_Y9_11qcW8"   // the public web key every player uses
    private val json = "application/json; charset=utf-8".toMediaType()

    /** 100 buckets, each 0..1 against the video's own peak. Null when YouTube has no heatmap for it. */
    suspend fun fetch(videoId: String): FloatArray? = withContext(Dispatchers.IO) {
        try {
            val body = JSONObject()
                .put("context", JSONObject().put("client", JSONObject()
                    .put("clientName", "WEB").put("clientVersion", "2.20240101.00.00").put("hl", "en").put("gl", "IN")))
                .put("videoId", videoId)
            val req = Request.Builder()
                .url("https://www.youtube.com/youtubei/v1/next?key=" + KEY + "&prettyPrint=false")
                .post(body.toString().toRequestBody(json))
                .header("User-Agent", "Mozilla/5.0")
                .build()
            http.newCall(req).execute().use { r ->
                if (!r.isSuccessful) { android.util.Log.i("WavyHeat", "heat HTTP " + r.code + " for " + videoId); return@use null }
                val text = r.body?.string() ?: return@use null
                parse(text)
            }
        } catch (e: Exception) {
            android.util.Log.i("WavyHeat", "heat failed for " + videoId + ": " + (e.message ?: "?"))
            null
        }
    }

    private fun parse(text: String): FloatArray? {
        val root = try { JSONObject(text) } catch (e: Exception) { return null }
        val markers = root.optJSONObject("playerOverlays")
            ?.optJSONObject("playerOverlayRenderer")
            ?.optJSONObject("decoratedPlayerBarRenderer")
            ?.optJSONObject("decoratedPlayerBarRenderer")
            ?.optJSONObject("playerBar")
            ?.optJSONObject("multiMarkersPlayerBarRenderer")
            ?.optJSONArray("markersMap") ?: return null
        for (i in 0 until markers.length()) {
            val value = markers.optJSONObject(i)?.optJSONObject("value") ?: continue
            val chapters = value.optJSONArray("chapters") ?: continue
            for (j in 0 until chapters.length()) {
                val heat = chapters.optJSONObject(j)?.optJSONArray("heatmap") ?: continue
                val out = FloatArray(heat.length())
                for (k in 0 until heat.length()) {
                    out[k] = heat.optJSONObject(k)?.optDouble("intensityScoreNormalized", 0.0)?.toFloat() ?: 0f
                }
                if (out.isNotEmpty()) return out
            }
        }
        return null
    }

    /**
     * The hook window from a heatmap: the longest run that stays above three quarters of the peak, opened a little
     * before it and closed where it falls away. Kept between 30 and 90 seconds and inside the song.
     */
    fun window(heat: FloatArray, durMs: Long): Pair<Long, Long>? {
        if (heat.isEmpty() || durMs < 45_000L) return null
        val peak = heat.maxOrNull() ?: return null
        if (peak <= 0.02f) return null
        val bar = peak * 0.75f
        var bestStart = -1
        var bestLen = 0
        var runStart = -1
        for (i in heat.indices) {
            if (heat[i] >= bar) {
                if (runStart < 0) runStart = i
                val len = i - runStart + 1
                if (len > bestLen) { bestLen = len; bestStart = runStart }
            } else runStart = -1
        }
        if (bestStart < 0 || bestLen < 2) return null
        val bucket = durMs.toDouble() / heat.size
        // open one bucket early (the climb) and close one late (the fall)
        var entry = ((bestStart - 1).coerceAtLeast(0) * bucket).toLong()
        var exit = ((bestStart + bestLen + 1).coerceAtMost(heat.size) * bucket).toLong()
        // a hook shorter than half a minute is a mistake in the data, not a chorus
        if (exit - entry < 30_000L) {
            val mid = (entry + exit) / 2
            entry = (mid - 15_000L).coerceAtLeast(0L)
            exit = (mid + 15_000L)
        }
        if (exit - entry > 90_000L) exit = entry + 90_000L
        exit = exit.coerceAtMost(durMs - 1_500L)
        if (exit - entry < 20_000L) return null
        return entry to exit
    }

    private fun key(id: String) = "heat_r_" + id

    fun cached(id: String): Pair<Long, Long>? {
        val raw = try { S.s(key(id)) } catch (e: Exception) { "" }
        if (!raw.contains(",")) return null
        val p = raw.split(",")
        val a = p.getOrNull(0)?.toLongOrNull() ?: return null
        val b = p.getOrNull(1)?.toLongOrNull() ?: return null
        return if (b > a) a to b else null
    }

    /** The hook for a song from its heatmap, remembered once it is worked out. */
    suspend fun hookFor(id: String, durMs: Long): Pair<Long, Long>? {
        cached(id)?.let { return it }
        val heat = fetch(id) ?: return null
        val w = window(heat, durMs) ?: run {
            android.util.Log.i("WavyHeat", "heat found but no clear chorus for " + id)
            return null
        }
        try { S.put(key(id), w.first.toString() + "," + w.second.toString()) } catch (e: Exception) { }
        android.util.Log.i("WavyHeat", "hook from heatmap " + id + " " + w.first + "-" + w.second + "ms of " + durMs)
        return w
    }
}
