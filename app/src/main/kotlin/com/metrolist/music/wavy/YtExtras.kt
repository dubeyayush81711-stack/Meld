// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Free public helpers for YouTube videos: Return YouTube Dislike counts and DeArrow community titles.
 * Both are off by default (Settings > Playback) and only the video id is sent, DeArrow only its 4-character hash prefix.
 */
object YtExtras {
    private val http by lazy { okhttp3.OkHttpClient.Builder().callTimeout(8, java.util.concurrent.TimeUnit.SECONDS).build() }
    private val dislikeCache = ConcurrentHashMap<String, Long>()
    private val titleCache = ConcurrentHashMap<String, String>()
    private val noTitle = ConcurrentHashMap.newKeySet<String>()
    private val noDislike = ConcurrentHashMap.newKeySet<String>()

    private fun isYt(id: String) = id.length == 11 && id.all { it.isLetterOrDigit() || it == '-' || it == '_' }

    private fun get(url: String): String? = try {
        http.newCall(okhttp3.Request.Builder().url(url).header("User-Agent", "Wavy").build()).execute().use { if (it.isSuccessful) it.body?.string() else null }
    } catch (e: Exception) { null }

    /** Dislike count for a video, or null when unknown. */
    fun dislikes(id: String): Long? {
        if (!isYt(id) || id in noDislike) return null
        dislikeCache[id]?.let { return it }
        val body = get("https://returnyoutubedislikeapi.com/votes?videoId=$id")
        val n = try { if (body == null) null else JSONObject(body).optLong("dislikes", -1L).takeIf { it >= 0 } } catch (e: Exception) { null }
        if (n == null) noDislike.add(id) else dislikeCache[id] = n
        return n
    }

    /** DeArrow title for a video, or null when the community has none. Uses the privacy-friendly hash-prefix endpoint. */
    fun betterTitle(id: String): String? {
        if (!isYt(id) || id in noTitle) return null
        titleCache[id]?.let { return it }
        val hash = MessageDigest.getInstance("SHA-256").digest(id.toByteArray()).joinToString("") { "%02x".format(it) }.take(4)
        val body = get("https://sponsor.ajay.app/api/branding/$hash")
        val t = try {
            body?.let { JSONObject(it).optJSONObject(id)?.optJSONArray("titles") }?.let { arr: JSONArray ->
                var best: String? = null
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    if (o.optBoolean("original", false)) continue
                    if (o.optInt("votes", 0) < 0 && !o.optBoolean("locked", false)) continue
                    best = o.optString("title", "").replace(">", "").trim().ifBlank { null }
                    if (best != null) break
                }
                best
            }
        } catch (e: Exception) { null }
        if (t == null) noTitle.add(id) else titleCache[id] = t
        return t
    }

    fun compact(n: Long): String = when {
        n >= 1_000_000 -> String.format(java.util.Locale.US, "%.1fM", n / 1_000_000.0)
        n >= 1_000 -> String.format(java.util.Locale.US, "%.1fK", n / 1_000.0)
        else -> n.toString()
    }
}
