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

    /** The heatmap as (startMillis, 0..1) pairs, straight from the player response's markers. Null when there is none. */
    suspend fun fetch(videoId: String): List<Pair<Long, Float>>? = withContext(Dispatchers.IO) {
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
                parse(r.body?.string() ?: return@use null)
            }
        } catch (e: Exception) {
            android.util.Log.i("WavyHeat", "heat failed for " + videoId + ": " + (e.message ?: "?"))
            null
        }
    }

    /**
     * The markers live in frameworkUpdates.entityBatchUpdate as a MARKER_TYPE_HEATMAP list: one entry per bucket with
     * startMillis, durationMillis and intensityScoreNormalized. Verified against the live endpoint on 14 Dec.
     */
    private fun parse(text: String): List<Pair<Long, Float>>? {
        val root = try { JSONObject(text) } catch (e: Exception) { return null }
        val muts = root.optJSONObject("frameworkUpdates")?.optJSONObject("entityBatchUpdate")?.optJSONArray("mutations") ?: return null
        for (i in 0 until muts.length()) {
            val list = muts.optJSONObject(i)?.optJSONObject("payload")
                ?.optJSONObject("macroMarkersListEntity")?.optJSONObject("markersList") ?: continue
            if (list.optString("markerType") != "MARKER_TYPE_HEATMAP") continue
            val arr = list.optJSONArray("markers") ?: continue
            val out = ArrayList<Pair<Long, Float>>(arr.length())
            for (j in 0 until arr.length()) {
                val o = arr.optJSONObject(j) ?: continue
                val at = o.optString("startMillis").toLongOrNull() ?: continue
                val v = o.optDouble("intensityScoreNormalized", 0.0).toFloat()
                out.add(at to v)
            }
            if (out.size >= 10) return out
        }
        return null
    }

    /**
     * The hook window, worked out as the hottest sustained stretch of the curve rather than a single peak bucket:
     * the mean of every ~55 second window is taken and the best one wins, then it is opened and closed where the heat
     * falls away, kept between 30 and 90 seconds and inside the song.
     */
    fun window(points: List<Pair<Long, Float>>, durMs: Long): Pair<Long, Long>? {
        if (points.size < 10 || durMs < 45_000L) return null
        val peak = points.maxOf { it.second }
        if (peak <= 0.02f) return null
        val bucket = if (points.size > 1) (points[1].first - points[0].first).coerceAtLeast(1L) else durMs / 100
        val k = (55_000L / bucket).toInt().coerceIn(3, points.size - 1)
        var bestAt = -1
        var bestMean = -1f
        for (i in 0..(points.size - k)) {
            var sum = 0f
            for (j in i until i + k) sum += points[j].second
            val mean = sum / k
            if (mean > bestMean) { bestMean = mean; bestAt = i }
        }
        if (bestAt < 0) return null
        // open and close where the heat falls under four fifths of that stretch's own mean
        val bar = bestMean * 0.8f
        var l = bestAt
        while (l > 0 && points[l - 1].second >= bar) l--
        var r = bestAt + k - 1
        while (r < points.size - 1 && points[r + 1].second >= bar) r++
        var entry = points[l].first
        var exit = (points[r].first + bucket).coerceAtMost(durMs - 1_500L)
        if (exit - entry > 90_000L) exit = entry + 90_000L
        if (exit - entry < 30_000L) {
            val mid = (entry + exit) / 2
            entry = (mid - 15_000L).coerceAtLeast(0L)
            exit = (mid + 15_000L).coerceAtMost(durMs - 1_500L)
        }
        if (exit - entry < 20_000L) return null
        android.util.Log.i("WavyHeat", "window " + entry + "-" + exit + "ms mean=" + bestMean + " peak=" + peak)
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
