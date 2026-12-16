package com.wavy.music.wavy

/** Song-level evidence only. Search relevance and artist fame are not song popularity. */
internal object PoolQuality {
    data class Evidence(val track: Track, val rank: Int? = null, val curated: Boolean = false)
    /**
     * A proven hit is a chart position inside the top 100, or an identified curated hit. The bar was the top 50,
     * which left a language with barely enough songs to build a set out of (Punjabi had 49, Bhojpuri 39 against a
     * 40-song floor), so the wizard could offer a combination and then find nothing to play (Ayush, 16 Dec:
     * "0 matched hits"). A top-100 position is still a chart position, never a search result.
     */
    const val FAME_RANK = 100
    /** The tighter bar the ordering prefers inside that gate. */
    const val TOP_RANK = 50
    fun strong(e: Evidence): Boolean = e.curated || (e.rank != null && e.rank in 1..FAME_RANK)
    fun top(e: Evidence): Boolean = e.curated || (e.rank != null && e.rank in 1..TOP_RANK)

    // What the ranker saw, kept so a recommendation can say how famous a song is without re-reading the chart.
    private val ranks = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private val curated = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    internal fun remember(e: Evidence) {
        e.rank?.let { r -> ranks.merge(e.track.id, r, ::minOf) }
        if (e.curated) curated.add(e.track.id)
    }

    fun rankOf(id: String): Int? = ranks[id]
    fun isCurated(id: String): Boolean = curated.contains(id)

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
            remember(e.copy(rank = rank))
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
