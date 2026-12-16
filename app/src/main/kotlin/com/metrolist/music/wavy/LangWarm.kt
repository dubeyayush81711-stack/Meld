// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import com.metrolist.innertube.YouTube
import com.metrolist.innertube.models.PlaylistItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/**
 * The languages whose chart cannot prove enough of its own songs, warmed from their own playlists.
 *
 * The Tamil, Telugu, Kannada and Malayalam charts are uploaded with romanized titles by labels and TV channels, so
 * only 35, 29, 16 and 9 of 50 chart rows prove their language (measured 16 Dec, with the real gate). A set with no
 * mood picked then refuses in those languages, because the base pool is the chart. Their own playlists are the honest
 * source: the list title is the language evidence, and three language-named lists carry 133 Tamil, 189 Telugu, 89
 * Kannada and 113 Malayalam songs past the same gate.
 *
 * This never runs from the language screen. It runs in the background warm pass, once every twelve hours a language,
 * and the counts on the cards stand on what is already on the phone until the new songs arrive.
 */
internal object LangWarm {
    private const val KEY = "dc_lang_lists_v1_"
    private const val LISTS = 3
    private const val TTL = 12L * 3_600_000L
    /** Each language's own name, and the film industry whose name is that language's. */
    private val names = mapOf(
        "tamil" to listOf("tamil", "kollywood"),
        "telugu" to listOf("telugu", "tollywood"),
        "kannada" to listOf("kannada", "sandalwood"),
        "malayalam" to listOf("malayalam", "mollywood"),
    )
    private val other = listOf("hindi", "bollywood", "punjabi", "bhojpuri", "haryanvi", "rajasthani", "marathi",
        "tamil", "telugu", "kannada", "malayalam", "bengali", "gujarati", "english",
        "kollywood", "tollywood", "sandalwood", "mollywood")

    fun warmable(lang: String): Boolean = LangGuard.canonical(lang) in names

    fun cached(lang: String): List<Track> {
        val code = LangGuard.canonical(lang)
        val list = decode(S.s(KEY + code))
        // A stored list proves its own language: without this, a romanized title has no language after a restart.
        if (list.isNotEmpty()) LangGuard.rememberChart(code, list)
        return list
    }

    fun fresh(lang: String): Boolean {
        val raw = S.s(KEY + LangGuard.canonical(lang))
        if (raw.isBlank()) return false
        val at = try { JSONObject(raw).optLong("at", 0L) } catch (e: Exception) { 0L }
        return System.currentTimeMillis() - at < TTL
    }

    /** Background only: read the language's own lists and keep the songs. Returns what it stored. */
    suspend fun refresh(lang: String): List<Track> = withContext(Dispatchers.IO) {
        val code = LangGuard.canonical(lang)
        val own = names[code] ?: return@withContext emptyList()
        if (fresh(code)) return@withContext cached(code)
        val label = code.replaceFirstChar { it.uppercase() }
        val started = System.currentTimeMillis()
        val got = withTimeoutOrNull(12_000) {
            val found = ArrayList<PlaylistItem>()
            for (filter in listOf(YouTube.SearchFilter.FILTER_FEATURED_PLAYLIST, YouTube.SearchFilter.FILTER_COMMUNITY_PLAYLIST)) {
                YouTube.search("$label songs", filter).getOrNull()?.items.orEmpty()
                    .filterIsInstance<PlaylistItem>().forEach { found.add(it) }
            }
            found.filter { item ->
                val title = item.title
                // The list title is the evidence, so a list that names another language never counts for this one:
                // a Kannada search returns Mollywood and Tollywood lists.
                item.author?.name?.isNotBlank() == true &&
                    own.any { word(title, it) } &&
                    other.none { word(title, it) && it !in own }
            }.distinctBy { it.id }.take(LISTS)
                .flatMap { list -> YouTube.playlist(list.id.removePrefix("VL")).getOrNull()?.songs.orEmpty().map { it.toTrack() } }
                .distinctBy { it.id }
        } ?: emptyList()
        if (got.isNotEmpty()) {
            LangGuard.rememberChart(code, got)
            S.put(KEY + code, encode(got))
        }
        android.util.Log.i("WavyLang", "warm lists $code songs=" + got.size + " ms=" + (System.currentTimeMillis() - started))
        got
    }

    private fun word(title: String, w: String) =
        Regex("(?i)\\b" + Regex.escape(w) + "\\b").containsMatchIn(title)

    private fun encode(list: List<Track>): String {
        val arr = JSONArray()
        list.forEach { t ->
            arr.put(JSONObject().put("i", t.id).put("t", t.title).put("a", t.artist)
                .put("c", t.cover ?: "").put("d", t.dur).put("ai", t.artistId ?: "").put("al", t.album ?: ""))
        }
        return JSONObject().put("at", System.currentTimeMillis()).put("tracks", arr).toString()
    }

    private fun decode(raw: String): List<Track> = try {
        val arr = JSONObject(raw).optJSONArray("tracks") ?: return emptyList()
        (0 until arr.length()).mapNotNull { i ->
            val t = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = t.optString("i")
            if (id.isBlank()) null else Track(id, t.optString("t"), t.optString("a"),
                t.optString("c").takeIf { it.isNotBlank() }, t.optInt("d"),
                t.optString("ai").takeIf { it.isNotBlank() }, t.optString("al").takeIf { it.isNotBlank() })
        }
    } catch (e: Exception) { emptyList() }
}
