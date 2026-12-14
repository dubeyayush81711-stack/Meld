// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

/**
 * The phone's own answer to "what is known about this song": how often it was played, finished and skipped, when it
 * was last heard, what language it is in, and how famous its artist really is. Reads the stores that already exist
 * (Recent, PlayCount, SongStats, LangGuard, Fame, Curated) so the queue planner stays plain Kotlin and testable.
 */
object QueueSeedSource {

    /** Everything this phone remembers about the songs it has heard, newest play per song. */
    fun history(): Map<String, QueueSeed.Play> {
        val out = HashMap<String, QueueSeed.Play>()
        try { Recent.load() } catch (e: Exception) { }
        val list = try { Recent.list } catch (e: Exception) { emptyList() }
        val stamp = System.currentTimeMillis()
        list.forEachIndexed { i, t ->
            if (t.id.isBlank()) return@forEachIndexed
            val counts = try { SongStats.of(t.id) } catch (e: Exception) { null }
            // Recent is newest first, so the first entry for a song is its last play; an hour apart keeps the order
            out[t.id] = QueueSeed.Play(
                id = t.id,
                title = t.title,
                artist = t.artist,
                language = try { LangGuard.verifiedLanguage(t) } catch (e: Exception) { null },
                plays = maxOf(counts?.plays ?: 0, try { PlayCount.of(t.id) } catch (e: Exception) { 0 }),
                completions = counts?.completions ?: 0,
                skips = counts?.skips ?: 0,
                lastPlayedMs = stamp - i * 3_600_000L,
            )
        }
        return out
    }

    /** Songs this phone has played before, as tracks the queue can take. */
    private fun heardTracks(): List<Track> = try { Recent.list.filter { it.id.isNotBlank() && it.title.isNotBlank() } } catch (e: Exception) { emptyList() }

    /** One candidate with the facts attached. Unknown fame stays 0, never a guess. */
    fun cand(t: Track, hist: Map<String, QueueSeed.Play>): QueueSeed.Cand = QueueSeed.Cand(
        track = t,
        language = try { LangGuard.verifiedLanguage(t) } catch (e: Exception) { null },
        fame = try { Fame.score(listOf(t.artistId)) } catch (e: Exception) { 0f },
        play = hist[t.id],
    )

    /**
     * The pool the queue is planned from: what the caller fetched (a radio page), the songs this phone has played
     * before that belong to the same language and lean towards the artist that is playing, and the famous list for
     * that language that is already cached on the phone. No network here beyond warming artist fame.
     */
    suspend fun pool(fetched: List<Track>, seed: Track, seedLanguage: String?, want: Int): List<QueueSeed.Cand> {
        val hist = history()
        val out = LinkedHashMap<String, QueueSeed.Cand>()
        fun add(t: Track) { if (t.id.isNotBlank() && t.id != seed.id && LangGuard.matches(t, seedLanguage) && !out.containsKey(t.id)) out[t.id] = cand(t, hist) }

        // what the radio returned for the song that is playing
        fetched.forEach { add(it) }
        // songs he has really played that fit the seed: same language, and the seed's artist first
        val seedArtist = QueueSeed.artistKey(seed.artist)
        val mine = heardTracks().filter { t ->
            val l = try { LangGuard.verifiedLanguage(t) } catch (e: Exception) { null }
            seedLanguage == null || l == null || l == seedLanguage
        }
        mine.filter { QueueSeed.artistKey(it.artist) == seedArtist }.forEach { add(it) }
        mine.filter { QueueSeed.artistKey(it.artist) != seedArtist }.forEach { add(it) }
        // a real share of songs everybody knows, from the chart-backed famous list already on the phone
        val langs = seedLanguage?.let { listOf(it) } ?: try { LangGuard.selected() } catch (e: Exception) { emptyList() }
        langs.forEach { lang -> try { Curated.cached(LangGuard.canonical(lang)) } catch (e: Exception) { emptyList() }.forEach { add(it) } }
        // fame comes from the artist's real monthly-listener count; only the artists actually in the pool are looked up
        try { Fame.warm(out.values.map { it.track.artistId }.filterNotNull().take(8)) } catch (e: Exception) { }
        if (out.isEmpty()) return emptyList()
        // fame is read again now that the lookups have landed
        return out.values.map { c -> c.copy(fame = try { Fame.score(listOf(c.track.artistId)) } catch (e: Exception) { c.fame }) }.take(want.coerceAtLeast(30) * 3)
    }
}
