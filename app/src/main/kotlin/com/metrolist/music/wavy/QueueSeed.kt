// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

/**
 * What plays after the song on screen.
 *
 * Ayush's rule (14 Dec): the queue follows his own listening, it is related to the song that is playing, it carries a
 * real share of songs everybody knows, and it never repeats a song or slips in a language he did not pick. The ranking
 * is plain Kotlin with no Android in it, so the rule is checked by a unit test instead of argued about on a phone.
 *
 * Every score is built from facts the phone really has: how often a song was played, how often it was finished, how
 * often it was skipped, how recently, the artist's real monthly-listener count from YouTube Music, and the language
 * the song is in. Nothing here invents a popularity number.
 */
object QueueSeed {

    /** One song as this phone remembers it: played, finished, skipped, and when it was last heard. */
    data class Play(
        val id: String,
        val title: String,
        val artist: String,
        val language: String? = null,
        val plays: Int = 0,
        val completions: Int = 0,
        val skips: Int = 0,
        val lastPlayedMs: Long = 0L,
    )

    /** A song the queue could take, with only what is really known about it. */
    data class Cand(val track: Track, val language: String? = null, val fame: Float = 0f, val play: Play? = null)

    /** One song in the finished queue, and the plain words for why it is there. */
    data class Pick(val track: Track, val reason: String)

    /** Fame at or above this is "everybody knows it": about a million monthly listeners on YouTube Music. */
    const val FAMOUS = 0.5f

    /** Share of the queue that has to be famous songs when enough of them exist. */
    const val FAMOUS_SHARE = 0.35

    private const val HALF_LIFE_MS = 14.0 * 24 * 3600 * 1000
    private const val WEEK_MS = 7L * 24 * 3600 * 1000

    private val SPLIT = Regex("[,&]| x | feat\\.?")

    /** Artist without the features, so "Karan Aujla & X" and "Karan Aujla" are one artist. */
    fun artistKey(artist: String): String = artist.lowercase().split(SPLIT).first().trim()

    /** Song key: the same song uploaded twice ("Kesariya" and "Kesariya (Official Video)") must enter the queue once. */
    fun songKey(t: Track): String = RecCheck.norm(t.title) + "|" + artistKey(t.artist)

    /**
     * How much this phone liked a song, 0..1, from its own plays: finishing counts, playing it again counts more, and
     * skipping counts against it. A listen two weeks old is worth half of one from today.
     */
    fun historyWeight(p: Play?, nowMs: Long): Double {
        if (p == null || p.plays <= 0) return 0.0
        val finish = p.completions.toDouble() / p.plays
        val skip = p.skips.toDouble() / p.plays
        val repeats = p.plays.coerceAtMost(8) / 8.0
        val raw = 0.5 * finish + 0.3 * repeats - 0.7 * skip
        val age = if (p.lastPlayedMs <= 0L) 1.0 else Math.pow(0.5, (nowMs - p.lastPlayedMs).toDouble() / HALF_LIFE_MS)
        return raw.coerceIn(0.0, 1.0) * age
    }

    /** How much this song deserves the next slot. Bigger is sooner. */
    fun score(c: Cand, seedArtist: String, seedLanguage: String?, nowMs: Long): Double {
        var s = 2.5 * historyWeight(c.play, nowMs)
        val p = c.play
        if (p != null && p.plays > 0) {
            s += 0.8 * p.completions / p.plays
            s -= 1.2 * p.skips / p.plays
            // a song he heard in the last few days is not what "more of this" means
            if (p.lastPlayedMs > 0L && nowMs - p.lastPlayedMs < WEEK_MS) s -= 0.4
        }
        s += c.fame.coerceIn(0f, 1f)
        if (seedArtist.isNotBlank() && artistKey(c.track.artist) == artistKey(seedArtist)) s += 1.2
        if (seedLanguage != null && c.language != null && c.language == seedLanguage) s += 0.4
        // a song whose language cannot be read is allowed, but never ahead of one known to be in the right language
        if (c.language == null) s -= 0.1
        return s
    }

    /**
     * The queue: up to [want] songs for after [seed], in playing order.
     *
     * [heard] holds the ids already played in this session, so nothing comes back. [pool] is whatever the caller could
     * honestly gather (the radio page, the famous list for that language, songs he has played before); when the history
     * is thin the pool is simply the catalogue, and the famous share carries the queue.
     */
    fun plan(
        pool: List<Cand>,
        seed: Track,
        seedLanguage: String?,
        heard: Set<String> = emptySet(),
        want: Int,
        famousShare: Double = FAMOUS_SHARE,
        nowMs: Long = System.currentTimeMillis(),
    ): List<Pick> {
        if (want <= 0) return emptyList()
        val seen = HashSet<String>()
        val taken = ArrayList<Cand>()
        for (c in pool) {
            val t = c.track
            if (t.id.isBlank() || t.title.isBlank()) continue
            if (t.id == seed.id || t.id in heard) continue
            if (c.language == null || (seedLanguage != null && c.language != seedLanguage)) continue
            if (!seen.add(t.id)) continue
            if (!seen.add(songKey(t))) continue
            taken.add(c)
        }
        if (taken.isEmpty()) return emptyList()
        val ranked = taken.sortedByDescending { score(it, seed.artist, seedLanguage, nowMs) }
        val famous = ranked.filter { it.fame >= FAMOUS }
        val rest = ranked.filter { it.fame < FAMOUS }
        val byId = HashMap<String, Cand>()
        ranked.forEach { byId[it.track.id] = it }
        // a real share of songs everybody knows, mixed through the queue instead of dumped at the end
        val target = Math.ceil(want * famousShare.coerceIn(0.0, 1.0)).toInt().coerceAtMost(famous.size)
        val order = ArrayList<Cand>()
        var fi = 0
        var ri = 0
        // the merge runs well past [want] on purpose: the variety rule can hold an artist back, and a queue that stops
        // at the first twenty candidates would come up short while the pool still had songs in it
        val limit = want * 3
        while (order.size < limit && (fi < famous.size || ri < rest.size)) {
            val takeFamous = if (fi < famous.size) fi < target || ri >= rest.size else false
            if (takeFamous) order.add(famous[fi++]) else order.add(rest[ri++])
        }
        val reasonFor: (Track) -> String = { t ->
            val c = byId[t.id]
            when {
                c == null -> "for you"
                historyWeight(c.play, nowMs) >= 0.35 -> "you play it a lot"
                c.fame >= FAMOUS -> "everyone knows it"
                c.language != null && seedLanguage != null && c.language == seedLanguage -> "in the same language"
                else -> "more like this"
            }
        }
        return spread(order, want).map { Pick(it.track, reasonFor(it.track)) }
    }

    /**
     * One artist never takes three slots running, and never more than three in one queue, even when the pool is lopsided.
     * The pool's own order (history first, famous mixed through) is kept wherever the rule allows it; when no song left
     * obeys the rule the list simply ends there, because a short queue is better than one artist taking it over.
     */
    fun spread(ranked: List<Cand>, want: Int, perArtist: Int = 3): List<Cand> {
        val out = ArrayList<Cand>()
        val left = ArrayList(ranked)
        val count = HashMap<String, Int>()
        while (out.size < want && left.isNotEmpty()) {
            // the artist of the last two picks is held back, so nobody takes three slots running
            val lastTwo = out.takeLast(2)
            val blocked = if (lastTwo.size == 2 && artistKey(lastTwo[0].track.artist) == artistKey(lastTwo[1].track.artist)) artistKey(lastTwo[0].track.artist) else null
            val idx = left.indexOfFirst { c -> val k = artistKey(c.track.artist); k != blocked && (count[k] ?: 0) < perArtist }
            if (idx < 0) break
            val pick = left.removeAt(idx)
            val k = artistKey(pick.track.artist)
            count[k] = (count[k] ?: 0) + 1
            out.add(pick)
        }
        return out
    }
}
