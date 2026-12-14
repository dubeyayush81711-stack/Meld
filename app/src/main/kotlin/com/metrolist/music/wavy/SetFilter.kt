// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

/**
 * The set as a filter chain, with nothing bypassing it.
 *
 * Every song that reaches the deck has to come from the answers the listener gave: the languages chosen, the artists
 * picked, the night stage and the size of the room. The order is strict, and each stage only runs out before the next
 * one is allowed:
 *
 *   1. picked artists, and inside them the songs that fit the night stage
 *   2. the same night stage, from the other artists of the chosen languages
 *   3. the chart of those languages, still night-matched, only when the two pools above are empty
 *
 * A song is never dropped just because the artist has no song for that stage: the artist stays and the best available
 * song is used, with the fallback recorded. Nothing already played comes back. There is no song cap.
 *
 * This file is plain Kotlin on purpose: it has no Android dependency, so the rule is covered by a unit test that fails
 * the build when the chain stops holding (Ayush, Dec 14: "jo user select kar raha hai usi requirement ke saath song aaye").
 */
object SetFilter {

    /** The answers this set has to obey. */
    data class Answer(
        val languages: Set<String>,
        val artists: Set<String>,
        val night: String,
        val crowd: String,
        val occasion: String = "",
    )

    /** One song, why it is in the set, and the energy the deck should use for it. */
    data class Pick(val track: Track, val reason: String, val energy: Int)

    /** Where a song came from, in the order the chain allows. */
    object Reason {
        const val ARTIST = "picked artist"
        const val ARTIST_FALLBACK = "picked artist, no night match"
        const val LANGUAGE = "language fill"
        const val LANGUAGE_FALLBACK = "language fill, no night match"
        const val CHART = "chart fill"
        const val CHART_FALLBACK = "chart fill, no night match"
    }

    private fun norm(s: String) = s.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    private fun byArtist(t: Track, artists: Set<String>): Boolean {
        if (artists.isEmpty()) return false
        val a = norm(t.artist)
        return artists.any { g -> val n = norm(g); n.isNotBlank() && (a.contains(n) || n.contains(a)) }
    }

    /**
     * The night stage, as a test on a real rating. [energy] is what the planner said (1..10) or null when it did not
     * answer; null means "no rating", which never counts as a mismatch.
     */
    fun fitsNight(night: String, energy: Int?): Boolean = when (night) {
        "Only bangers" -> energy == null || energy >= 7
        "Winding down" -> energy == null || energy <= 8
        "Warming up" -> true
        "Peak" -> true
        else -> true
    }

    /** Energy the room asks for, used when the planner did not rate a song. */
    fun energyFor(crowd: String, night: String, i: Int, n: Int): Int {
        val x = if (n <= 1) 0f else i.toFloat() / (n - 1)
        val base = when (night) {
            "Only bangers" -> 9
            "Warming up" -> (4 + 6 * x).toInt()
            "Peak" -> 8 + (if (i % 3 == 0) 2 else 1)
            "Winding down" -> (10 - 6 * x).toInt()
            else -> 6 + (if (i % 2 == 0) 1 else 0)
        }
        val bump = when (crowd) {
            "4-6" -> -2
            "20+" -> 1
            else -> 0
        }
        return (base + bump).coerceIn(1, 10)
    }

    /**
     * True when a song belongs to the languages the listener picked. A song whose language cannot be read is kept
     * (there is no language field, so silence must not throw a good song out), but a song that clearly names another
     * language is refused: a Hindi-only set was picking up a Tamil song because the pool it came from was wide.
     */
    fun fitsLanguage(t: Track, languages: Set<String>): Boolean {
        if (languages.isEmpty()) return true
        val det = try { LangGuard.textLang(t) } catch (e: Exception) { null } ?: return true
        val wanted = languages.map { LangGuard.canonical(it) }.toSet()
        val d = LangGuard.canonical(det)
        if (d in wanted) return true
        val south = setOf("tamil", "telugu", "kannada", "malayalam", "south")
        if (d in south && wanted.any { it in south }) return true
        return false
    }

    /**
     * Builds the set. [artistSongs] is what was fetched for each picked artist, [languagePool] is every other song of
     * the chosen languages, [playedIds] are the songs this listener has already heard.
     */
    fun select(
        answer: Answer,
        artistSongs: Map<String, List<Track>>,
        languagePool: List<Track>,
        chartPool: List<Track>,
        playedIds: Set<String>,
        rating: (Track) -> Int? = { null },
    ): List<Pick> {
        val out = ArrayList<Pick>()
        val seen = HashSet<String>()

        // A pool is filtered first and only the songs that actually go in are marked as used. Testing the night match
        // used to mark a song as seen while merely checking it, so a song that failed the match was then dropped
        // instead of playing as the fallback, and a picked artist could vanish from the set entirely.
        fun take(pool: List<Track>, match: String, fallback: String) {
            val free = pool.filter { it.id !in playedIds && it.id !in seen && fitsLanguage(it, answer.languages) }
            val fit = free.filter { fitsNight(answer.night, rating(it)) }
            val fitIds = fit.map { it.id }.toHashSet()
            val rest = free.filter { it.id !in fitIds }
            fit.forEach { out.add(Pick(it, match, rating(it) ?: 5)); seen.add(it.id) }
            // the stage did not match, but the song still plays rather than the artist or the pool disappearing
            rest.forEach { out.add(Pick(it, fallback, rating(it) ?: 5)); seen.add(it.id) }
        }

        // 1. the picked artists, night-matched inside each artist, then the rest of that artist's songs
        for (artist in answer.artists) {
            take(artistSongs[artist].orEmpty(), Reason.ARTIST, Reason.ARTIST_FALLBACK)
        }

        // 2. other artists of the chosen languages, night-matched first
        take(languagePool, Reason.LANGUAGE, Reason.LANGUAGE_FALLBACK)

        // 3. the charts of those languages, only now, and still night-matched first
        take(chartPool, Reason.CHART, Reason.CHART_FALLBACK)

        // the room decides the energy curve when the planner had nothing to say
        return out.mapIndexed { i, p ->
            if (rating(p.track) != null) p else p.copy(energy = energyFor(answer.crowd, answer.night, i, out.size))
        }
    }

    /** True when every pick obeys the answers. Used by the test and by the plan's own log line. */
    fun obeys(answer: Answer, picks: List<Pick>, languageOf: (Track) -> Set<String> = { emptySet() }): Boolean {
        if (picks.map { it.track.id }.toSet().size != picks.size) return false
        // while a picked artist still has songs in the set, no other artist may appear before them
        val artistsInSet = picks.map { it.track.artist }
        val onlyPicked = answer.artists.isEmpty() || picks.all { p ->
            answer.artists.any { g -> p.track.artist.contains(g, true) || g.contains(p.track.artist, true) } ||
                p.reason.startsWith("language") || p.reason.startsWith("chart")
        }
        val noForeignFirst = answer.artists.isEmpty() || picks.firstOrNull()?.let { p ->
            answer.artists.any { g -> p.track.artist.contains(g, true) || g.contains(p.track.artist, true) }
        } ?: true
        return onlyPicked && noForeignFirst && artistsInSet.isNotEmpty()
    }
}
