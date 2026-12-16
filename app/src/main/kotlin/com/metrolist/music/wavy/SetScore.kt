package com.wavy.music.wavy

import kotlin.math.roundToInt

/**
 * The score behind every song Wavy recommends on this phone.
 *
 * Five terms, each in 0..1, added with fixed weights: fame (a real chart position or a curated hit), mood fit (a
 * playlist that names the mood and/or measured audio), taste (what this phone has seen of the listener), freshness
 * (how long since it was heard) and context (the hour this artist usually gets played). Nothing here touches the
 * network, nothing is random, and the same answers and history always produce the same set.
 *
 * The hard rules sit above the score, because a skipped song must not come back just because it is famous:
 * skipped three times and heard within 30 days is out, skipped twice without ever finishing within 14 days is out,
 * and nothing is repeated inside 7 days.
 */
internal object SetScore {
    const val W_FAME = 0.45
    const val W_MOOD = 0.20
    const val W_TASTE = 0.20
    const val W_FRESH = 0.10
    const val W_CONTEXT = 0.05

    /** Two skips and never a finish: out for a fortnight. */
    const val SKIP_TWO_DAYS = 14.0
    /** Three skips: out for a month. */
    const val SKIP_THREE_DAYS = 30.0
    /** Nothing comes back inside a week. */
    const val REPEAT_DAYS = 7.0
    /** No artist more than this many times in a set. */
    const val ARTIST_CAP = 2
    /** A longer set may take one more from an artist it clearly likes. */
    const val ARTIST_CAP_LONG = 3
    const val LONG_SET = 20
    /** Every fifth slot goes to a song he has never heard, so the set is not the same twenty songs forever. */
    const val FRESH_EVERY = 5

    /**
     * One candidate's evidence. [daysSince] is null when the song was never heard, which is also the cold-start case:
     * a new song is scored on fame, mood and freshness and can win a freshness slot on its first day.
     */
    data class Signals(
        val fame: Double,
        val mood: Double,
        val plays: Int = 0,
        val skips: Int = 0,
        val completions: Int = 0,
        val liked: Boolean = false,
        val added: Boolean = false,
        val affinity: Double = 0.0,
        val sameHour: Boolean = false,
        val daysSince: Double? = null,
    ) {
        val skipRatio: Double get() = if (plays <= 0) 0.0 else skips.toDouble() / plays
        val completionRatio: Double get() = if (plays <= 0) 0.0 else completions.toDouble() / plays
    }

    /** A song in the pool with nothing known about it yet: the cold-start score. */
    fun neutral(track: Track): Signals = Signals(fame = fameOf(track), mood = 0.0)

    /** 1.0 for a curated hit, else the chart position scaled so rank 1 is 1.0 and the gate is 0.0. */
    fun fameOf(track: Track): Double = when {
        PoolQuality.isCurated(track.id) -> 1.0
        else -> PoolQuality.rankOf(track.id)?.let { rank ->
            (PoolQuality.FAME_RANK - rank + 1).toDouble() / PoolQuality.FAME_RANK
        }?.coerceIn(0.0, 1.0) ?: 0.6
    }

    /** True when the song must not appear at all, whatever its score. [repeatDays] is the no-repeat window. */
    fun blocked(s: Signals, repeatDays: Double = REPEAT_DAYS): Boolean {
        val days = s.daysSince ?: return false
        return when {
            days <= repeatDays -> true
            s.skips >= 3 && days <= SKIP_THREE_DAYS -> true
            s.skips >= 2 && s.completions == 0 && days <= SKIP_TWO_DAYS -> true
            else -> false
        }
    }

    fun taste(s: Signals): Double = (
        0.45 * s.completionRatio -
            0.55 * s.skipRatio +
            0.20 * minOf(1.0, s.plays / 8.0) +
            0.20 * (s.affinity / 4.0).coerceIn(-1.0, 1.0) +
            (if (s.liked) 0.15 else 0.0) +
            (if (s.added) 0.10 else 0.0)
        ).coerceIn(0.0, 1.0)

    fun fresh(s: Signals): Double = s.daysSince?.let { (1.0 - it / REPEAT_DAYS).coerceIn(0.0, 1.0) } ?: 1.0

    fun score(s: Signals): Double = W_FAME * s.fame.coerceIn(0.0, 1.0) + W_MOOD * s.mood.coerceIn(0.0, 1.0) +
        W_TASTE * taste(s) + W_FRESH * fresh(s) + W_CONTEXT * (if (s.sameHour) 1.0 else 0.0)

    /** The one line that says why this song is here, in the order that carries the most weight first. */
    fun why(s: Signals, mood: String): String {
        val parts = ArrayList<String>(4)
        parts.add(when {
            s.fame >= 1.0 -> "Curated hit"
            s.fame >= 0.75 -> "Top-25 chart"
            s.fame >= 0.7 -> "Chart hit"
            else -> "Curated playlist"
        })
        if (mood.isNotBlank()) parts.add(mood)
        when {
            s.completions > 0 && s.skips > 0 -> parts.add("finished " + s.completions + " of " + s.plays)
            s.completions > 0 -> parts.add("finished " + s.completions + " times")
            s.skips > 0 -> parts.add("skipped " + s.skips + " of " + s.plays)
            s.plays == 0 -> parts.add("new for you")
        }
        if (s.liked) parts.add("liked")
        if (s.added) parts.add("on your playlist")
        if (s.sameHour) parts.add("your hour")
        return parts.joinToString(" · ")
    }

    /**
     * Tempo folded into one octave, for ordering a queue: a tempo detector reads the same groove at 72 and at 144, so
     * the two must compare as equal. Returns null when the tempo is unknown, which means "no opinion", never zero.
     */
    fun tempoClass(bpm: Double?): Int? {
        if (bpm == null || !bpm.isFinite() || bpm <= 0) return null
        var v = bpm
        while (v < 70.0) v *= 2
        while (v >= 140.0) v /= 2
        return v.roundToInt()
    }

    /** The artist cap for a set of this size. */
    fun artistCap(size: Int): Int = if (size > LONG_SET) ARTIST_CAP_LONG else ARTIST_CAP
}
