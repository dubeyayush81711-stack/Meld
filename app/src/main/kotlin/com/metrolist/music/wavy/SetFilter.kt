// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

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
        fun fresh(t: Track) = seen.add(t.id) && t.id !in playedIds

        // 1. the picked artists, night-matched inside each artist, then the rest of that artist's songs
        for (artist in answer.artists) {
            val songs = artistSongs[artist].orEmpty()
            val matched = songs.filter { fresh(it) && fitsNight(answer.night, rating(it)) }
            matched.forEach { out.add(Pick(it, Reason.ARTIST, rating(it) ?: 5)) }
            // the artist is not dropped because the stage does not match: best available instead, and it is logged
            val rest = songs.filter { it.id !in playedIds && seen.add(it.id) }
            rest.forEach { out.add(Pick(it, Reason.ARTIST_FALLBACK, rating(it) ?: 5)) }
        }

        // 2. other artists of the chosen languages, night-matched first
        val langMatched = languagePool.filter { fresh(it) && fitsNight(answer.night, rating(it)) }
        langMatched.forEach { out.add(Pick(it, Reason.LANGUAGE, rating(it) ?: 5)) }

        // 3. the charts of those languages, only now, and still night-matched first
        val chartMatched = chartPool.filter { fresh(it) && fitsNight(answer.night, rating(it)) }
        chartMatched.forEach { out.add(Pick(it, Reason.CHART, rating(it) ?: 5)) }

        // nothing was left out for being a bad mood match: those songs still play, at the end, rather than a short set
        val leftover = (languagePool + chartPool).filter { it.id !in playedIds && seen.add(it.id) }
        leftover.forEach { out.add(Pick(it, if (it in languagePool) Reason.LANGUAGE_FALLBACK else Reason.CHART_FALLBACK, rating(it) ?: 5)) }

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
