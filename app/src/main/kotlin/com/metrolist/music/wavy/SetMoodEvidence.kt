package com.wavy.music.wavy

import android.content.Context
import com.metrolist.innertube.YouTube
import com.metrolist.innertube.models.PlaylistItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

internal object SetMoodEvidence {
    private val languageLabel = mapOf("international" to "English", "hindi" to "Hindi Bollywood")
    private val terms = mapOf("wedding" to "wedding sangeet", "party" to "party dance", "birthday" to "birthday celebration", "gym / workout" to "workout", "hip-hop" to "hip hop")
    // Prevent parallel decoding and bound the number of cold streams considered per set build.
    private val analyzer = kotlinx.coroutines.sync.Mutex()
    const val COLD_LIMIT = 18

    private fun contains(title: String, word: String): Boolean =
        Regex("(?i)\\b${Regex.escape(word)}\\b").containsMatchIn(title)

    suspend fun membership(lang: String, kind: String): Set<String> = withContext(Dispatchers.IO) {
        val label = languageLabel[lang] ?: lang
        val cache = "dc_set_membership_v1_${lang}_$kind"
        val saved = runCatching { JSONObject(S.s(cache)) }.getOrNull()
        if (saved != null && System.currentTimeMillis() - saved.optLong("at") < 24 * 3_600_000L) {
            val ids = saved.optJSONArray("ids") ?: JSONArray()
            return@withContext (0 until ids.length()).map { ids.optString(it) }.toSet()
        }
        val ids = withTimeoutOrNull(6_000) {
            val query = "$label ${terms[kind] ?: kind} songs"
            val lists = YouTube.search(query, YouTube.SearchFilter.FILTER_FEATURED_PLAYLIST).getOrNull()
                ?.items.orEmpty().filterIsInstance<PlaylistItem>()
                .filter { item ->
                    val matchesLanguage = if (lang == "hindi") contains(item.title, "hindi") || contains(item.title, "bollywood")
                        else contains(item.title, label)
                    val aliases = (terms[kind] ?: kind).split(' ').filter { it.length >= 4 }
                    matchesLanguage && aliases.any { contains(item.title, it) } && item.author?.name.equals("YouTube Music", true)
                }.take(2)
            lists.flatMap { list -> YouTube.playlist(list.id.removePrefix("VL")).getOrNull()?.songs.orEmpty().map { it.id } }.toSet()
        } ?: return@withContext emptySet()
        S.put(cache, JSONObject().put("at", System.currentTimeMillis()).put("ids", JSONArray(ids.toList())).toString())
        ids
    }

    fun cached(id: String): SetAdmission.Profile? = try {
        val o = JSONObject(S.s("dc_set_energy_v1_$id"))
        val rms = o.optDouble("rms")
        val pulse = o.optDouble("pulse")
        if (rms.isFinite() && pulse.isFinite()) SetAdmission.Profile(o.optDouble("bpm").takeIf { it.isFinite() }, rms, pulse) else null
    } catch (_: Exception) { null }

    suspend fun measure(ctx: Context, track: Track): SetAdmission.Profile? = withContext(Dispatchers.IO) {
        analyzer.lock()
        try {
            cached(track.id)?.let { return@withContext it }
            val file = DjMix.tempAudio(ctx, track, 16) ?: return@withContext null
            try {
                val pcm = DjMix.decodePcm(file, 16) ?: return@withContext null
                val p = SetAdmission.profile(pcm.first, pcm.second) ?: return@withContext null
                S.put("dc_set_energy_v1_${track.id}", JSONObject().put("bpm", p.bpm).put("rms", p.rms).put("pulse", p.pulse).toString())
                p
            } finally { file.delete() }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { null }
        finally { analyzer.unlock() }
    }
}
