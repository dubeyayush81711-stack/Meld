package com.wavy.music.wavy

import com.metrolist.innertube.YouTube
import com.metrolist.innertube.models.PlaylistItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/**
 * Editorial playlists as a language source.
 *
 * Wavy's chart mirror carries no rows at all for Rajasthani, Bengali, Gujarati or Marathi, so those languages could
 * not be offered however low the threshold went (16 Dec). YouTube Music does publish editorial playlists for them,
 * by name and by publisher, and a playlist curated for a language is the same kind of evidence as a curated hit:
 * somebody at the source chose the song for that language. It is weaker than a chart position, which is why it is
 * only consulted when the chart gives a language too little to play, and it is never a search result.
 *
 * A track that arrives this way is remembered with its language, because Rajasthani and Marathi share Devanagari
 * with Hindi and nothing inside the title can tell them apart.
 */
internal object LangEditorial {
    private val words = mapOf(
        "rajasthani" to listOf("rajasthani", "marwadi", "marwari", "manganiyar"),
        "bengali" to listOf("bengali", "bangla"),
        "gujarati" to listOf("gujarati", "garba", "dandiya", "navratri"),
        "marathi" to listOf("marathi"),
        "bhojpuri" to listOf("bhojpuri"),
        "haryanvi" to listOf("haryanvi"),
        "kannada" to listOf("kannada", "sandalwood"),
        "tamil" to listOf("tamil", "kollywood"),
        "telugu" to listOf("telugu", "tollywood"),
        "malayalam" to listOf("malayalam", "mollywood"),
        "punjabi" to listOf("punjabi", "bhangra"),
        "hindi" to listOf("hindi", "bollywood"),
        "international" to listOf("english"),
    )
    private val label = mapOf("international" to "English", "hindi" to "Hindi Bollywood")
    private val special = mapOf(
        "rajasthani" to listOf("Rajasthani folk songs", "Rajasthani songs"),
        "gujarati" to listOf("Gujarati garba songs", "Gujarati songs"),
        "bengali" to listOf("Bengali songs", "Bengali hits"),
        "marathi" to listOf("Marathi songs", "Marathi hits"),
    )
    private const val KEY = "dc_lang_editorial_v1_"
    private const val MAX_AGE_MS = Refresh.EDITORIAL_MS

    private fun contains(title: String, word: String): Boolean =
        Regex("(?i)\\b${Regex.escape(word)}\\b").containsMatchIn(title)

    private fun queries(lang: String): List<String> = special[lang] ?: listOf(
        "${label[lang] ?: lang.replaceFirstChar { it.uppercase() }} songs",
        "${label[lang] ?: lang.replaceFirstChar { it.uppercase() }} hits",
    )

    /** Editorial playlists for this language, newest read cached for a week. Empty when the source has none. */
    suspend fun tracks(lang: String): List<Track> = withContext(Dispatchers.IO) {
        val code = LangGuard.canonical(lang)
        val saved = S.s(KEY + code, "")
        if (saved.length > 20) {
            val at = runCatching { JSONObject(saved).optLong("at") }.getOrDefault(0L)
            if (System.currentTimeMillis() - at < MAX_AGE_MS) return@withContext decode(saved)
        }
        val own = words[code] ?: return@withContext emptyList()
        val others = words.filterKeys { it != code }.values.flatten().distinct()
        val started = System.currentTimeMillis()
        val out = withTimeoutOrNull(12_000) {
            val lists = ArrayList<PlaylistItem>()
            for (q in queries(code)) {
                YouTube.search(q, YouTube.SearchFilter.FILTER_FEATURED_PLAYLIST).getOrNull()
                    ?.items.orEmpty().filterIsInstance<PlaylistItem>()
                    .filter { item ->
                        item.author?.name.equals("YouTube Music", true) &&
                            own.any { contains(item.title, it) } && others.none { contains(item.title, it) }
                    }.forEach { lists.add(it) }
            }
            lists.distinctBy { it.id }.take(4).flatMap { list ->
                YouTube.playlist(list.id.removePrefix("VL")).getOrNull()?.songs.orEmpty().map { it.toTrack() }
            }.distinctBy { it.id }
        } ?: emptyList()
        android.util.Log.i("WavySet", "editorial lang=$code songs=" + out.size + " ms=" + (System.currentTimeMillis() - started))
        if (out.isNotEmpty()) S.put(KEY + code, encode(out))
        out
    }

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
