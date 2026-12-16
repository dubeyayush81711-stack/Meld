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

/**
 * Playlist and audio evidence for a mood. A playlist is only ever evidence when YouTube Music published it and the
 * song is on it by id; the audio is measured, never guessed from a tag.
 */
internal object SetMoodEvidence {
    private val languageLabel = mapOf("international" to "English", "hindi" to "Hindi Bollywood")
    private val terms = mapOf("wedding" to "wedding sangeet", "party" to "party dance", "birthday" to "birthday celebration", "gym / workout" to "workout", "hip-hop" to "hip hop")
    /** Any of these in a list title means the list belongs to another language and cannot stand in for this one. */
    private val otherLanguages = listOf("hindi", "bollywood", "punjabi", "bhojpuri", "haryanvi", "rajasthani", "marathi",
        "tamil", "telugu", "kannada", "malayalam", "bengali", "gujarati", "spanish", "korean", "japanese", "english")
    // Three decodes at a time: enough to hide the stream resolve, small enough for a phone.
    private val decoder = kotlinx.coroutines.sync.Semaphore(3)
    const val COLD_LIMIT = 24
    const val CLIP_SECONDS = 10

    private fun contains(title: String, word: String): Boolean =
        Regex("(?i)\\b${Regex.escape(word)}\\b").containsMatchIn(title)

    /**
     * Song ids that a YouTube Music playlist for this language and mood actually contains.
     *
     * The list may name the language, or it may name no language at all: a "Bhangra Bangers" or "Wedding Sangeet"
     * list is real evidence for the mood, and every candidate is language-checked afterwards anyway, so accepting
     * it cannot smuggle in another language. Before this, only a list whose title contained the language name
     * counted, which left "Punjabi wedding" with a single list of 61 songs (Ayush, 16 Dec).
     */
    suspend fun membership(lang: String, kind: String): Set<String> = withContext(Dispatchers.IO) {
        val label = languageLabel[lang] ?: lang
        val cache = "dc_set_membership_v3_${lang}_$kind"
        val saved = runCatching { JSONObject(S.s(cache)) }.getOrNull()
        if (saved != null && System.currentTimeMillis() - saved.optLong("at") < 24 * 3_600_000L) {
            val ids = saved.optJSONArray("ids") ?: JSONArray()
            return@withContext (0 until ids.length()).map { ids.optString(it) }.toSet()
        }
        val started = System.currentTimeMillis()
        val ids = withTimeoutOrNull(6_000) {
            val term = terms[kind] ?: kind
            val aliases = term.split(' ').filter { it.length >= 4 }
            val named = if (lang == "hindi") listOf("hindi", "bollywood") else listOf(label)
            // A wedding is the one mood whose lists are named in the local words too: "Bollywood shaadi sangeet songs"
            // finds the Bollywood Sangeet list that the English wording alone never returned (7 Hindi hits, 16 Dec).
            val queries = if (kind == "wedding") listOf("$label $term songs", "shaadi sangeet songs") else listOf("$label $term songs")
            val items = queries.flatMap { query ->
                YouTube.search(query, YouTube.SearchFilter.FILTER_FEATURED_PLAYLIST).getOrNull()
                    ?.items.orEmpty().filterIsInstance<PlaylistItem>()
                    .filter { item -> item.author?.name.equals("YouTube Music", true) && aliases.any { contains(item.title, it) } }
            }
            val own = items.filter { item -> named.any { contains(item.title, it) } }
            val neutral = items.filter { item -> otherLanguages.none { contains(item.title, it) } }
            (own + neutral).distinctBy { it.id }.take(3)
                .flatMap { list -> YouTube.playlist(list.id.removePrefix("VL")).getOrNull()?.songs.orEmpty().map { it.id } }.toSet()
        } ?: return@withContext emptySet()
        android.util.Log.i("WavySet", "membership lang=$lang kind=$kind lists=$ids ms=${System.currentTimeMillis() - started}")
        S.put(cache, JSONObject().put("at", System.currentTimeMillis()).put("ids", JSONArray(ids.toList())).toString())
        ids
    }

    fun cached(id: String): SetAdmission.Profile? = try {
        val o = JSONObject(S.s("dc_set_energy_v1_$id"))
        val rms = o.optDouble("rms")
        val pulse = o.optDouble("pulse")
        if (rms.isFinite() && pulse.isFinite()) SetAdmission.Profile(o.optDouble("bpm").takeIf { it.isFinite() }, rms, pulse) else null
    } catch (_: Exception) { null }

    /**
     * Energy from the first ten seconds of the real stream. Ten seconds is enough for an RMS level and an onset
     * pulse and halves both the download and the decode against the sixteen it used to read.
     */
    suspend fun measure(ctx: Context, track: Track): SetAdmission.Profile? = withContext(Dispatchers.IO) {
        decoder.acquire()
        try {
            cached(track.id)?.let { return@withContext it }
            val started = System.currentTimeMillis()
            val file = DjMix.tempAudio(ctx, track, CLIP_SECONDS) ?: return@withContext null
            try {
                val pcm = DjMix.decodePcm(file, CLIP_SECONDS) ?: return@withContext null
                val p = SetAdmission.profile(pcm.first, pcm.second) ?: return@withContext null
                S.put("dc_set_energy_v1_${track.id}", JSONObject().put("bpm", p.bpm).put("rms", p.rms).put("pulse", p.pulse).toString())
                android.util.Log.i("WavySet", "measured " + track.id + " ms=" + (System.currentTimeMillis() - started))
                p
            } finally { file.delete() }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { null }
        finally { decoder.release() }
    }
}
