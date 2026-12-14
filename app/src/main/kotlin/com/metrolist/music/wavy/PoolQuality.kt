package com.wavy.music.wavy

/** Song-level evidence only. Search relevance and artist fame are not song popularity. */
internal object PoolQuality {
    data class Evidence(val track: Track, val rank: Int? = null, val curated: Boolean = false)
    const val FAME_RANK = 50
    fun strong(e: Evidence): Boolean = e.curated || (e.rank != null && e.rank in 1..FAME_RANK)

    data class Listens(val completions: Int = 0, val skips: Int = 0)
    private val videoId = Regex("[A-Za-z0-9_-]{11}")
    private val suspect = Regex("(?i)\\b(cover|karaoke|mashup|reprise|re.?recorded|sped up|slowed|reverb|lofi|lo-fi)\\b")

    private fun qualifies(track: Track, lang: String) = videoId.matches(track.id) &&
        track.title.isNotBlank() && track.artist.isNotBlank() &&
        !suspect.containsMatchIn(track.title) && LangGuard.eligible(track, listOf(lang))

    fun matchCurated(seed: String, candidates: List<Track>, lang: String): Track? {
        val title = seed.substringBeforeLast(" - ")
        val artist = seed.substringAfterLast(" - ", "")
        if (artist.isBlank()) return null
        return candidates.filter { qualifies(it, lang) && RecCheck.sameArtist(artist, it.artist) &&
            (RecCheck.norm(title) == RecCheck.norm(it.title) || RecCheck.similarity(title, it.title) >= 0.80) }
            .maxByOrNull { RecCheck.similarity(title, it.title) }
    }

    fun select(input: List<Evidence>, lang: String, limit: Int, stats: (Track) -> Listens = { Listens() }): List<Evidence> {
        if (limit <= 0) return emptyList()
        val byId = linkedMapOf<String, Evidence>()
        input.forEach { e ->
            val rank = e.rank?.takeIf { it > 0 }
            if (!strong(e.copy(rank = rank)) || !qualifies(e.track, lang)) return@forEach
            val prior = byId[e.track.id]
            byId[e.track.id] = Evidence(prior?.track ?: e.track,
                listOfNotNull(prior?.rank, rank).minOrNull(), e.curated || prior?.curated == true)
        }
        val ranked = byId.values.sortedByDescending {
            val listening = stats(it.track)
            val chart = it.rank?.let { r -> 100.0 / (1.0 + (r - 1) / 40.0) } ?: 0.0
            chart + (if (it.curated) 65 else 0) +
                3 * listening.completions.coerceIn(0, 5) - 5 * listening.skips.coerceIn(0, 5)
        }
        val artists = hashMapOf<String, Int>()
        val seen = hashSetOf<String>()
        return ranked.filter { e ->
            val lead = QueueSeed.artistKey(e.track.artist)
            val count = artists[lead] ?: 0
            if (count >= 4 || !seen.add(QueueSeed.songKey(e.track))) false
            else { artists[lead] = count + 1; true }
        }.take(limit)
    }
}
