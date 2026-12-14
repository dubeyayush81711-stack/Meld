// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

/**
 * The clock behind the two-deck player, kept away from ExoPlayer so it can be tested without a phone or a network.
 *
 * A set plays each song from its hook in to its cut point. Eight seconds before the cut the next deck is loaded
 * and parked on its own hook; one fade length before the cut the two decks swap with an equal-power fade, so
 * there is no gap and no click. Everything here is pure: give it the position and the cut point, it says what to
 * do and how loud each deck should be.
 */
object DeckClock {
    const val FADE_MS = 2_600L   // a DJ-length blend, not a quick swap (Ayush, Dec 13)
    const val PRELOAD_MS = 8_000L

    /**
     * The blend the listener actually chose, in milliseconds. Off means a clean cut with a short 200 ms fade so the
     * join never clicks; on means his own 0.2-8 s, default 2.6 s. Both the set and the normal player read this.
     */
    fun fadeMsFrom(on: Boolean, chosenMs: Long): Long {
        if (!on) return 200L
        return chosenMs.coerceIn(200L, 8_000L)
    }

    /** What the ticker should do this tick. */
    enum class Step { WAIT, PRELOAD, FADE, ENDED }

    /**
     * @param posMs where the live deck is now, counted from the start of the file
     * @param exitMs the cut point of the live song
     * @param hasNext whether the set has another song after this one
     * @param nextReady whether the other deck already holds the next song
     * @param ended the live deck reported the end of its file
     */
    fun step(posMs: Long, exitMs: Long, hasNext: Boolean, nextReady: Boolean, ended: Boolean = false): Step {
        if (!hasNext) return if (ended) Step.ENDED else Step.WAIT
        if (exitMs <= 0L) return if (ended) Step.ENDED else Step.WAIT
        return when {
            // the song plays all the way to its cut, and the blend starts exactly there (Ayush, Dec 13): the next
            // song enters on its own hook while this one fades out over the crossfade, never before the cut
            posMs >= exitMs -> if (nextReady) Step.FADE else Step.PRELOAD
            posMs >= exitMs - PRELOAD_MS -> Step.PRELOAD
            else -> Step.WAIT
        }
    }

    /** The number on screen: 8 down to 1 in the last eight seconds, 0 outside that window. */
    fun countdown(posMs: Long, exitMs: Long): Int {
        if (exitMs <= 0L) return 0
        val left = exitMs - posMs
        if (left <= 0L) return 0
        if (left > PRELOAD_MS) return 0
        return ((left + 999L) / 1000L).toInt().coerceIn(1, 8)
    }

    /**
     * How fast the incoming deck should run so its pulse matches the outgoing song, the way a DJ nudges a record into
     * time. Only when the two tempos are genuinely close: a big jump is not a blend, and forcing it would sound like a
     * chipmunk. Returns 1.0 (leave it alone) when either tempo is unknown or they are too far apart.
     */
    fun tempoMatch(fromBpm: Double?, toBpm: Double?, maxPercent: Double = 0.06): Float {
        if (fromBpm == null || toBpm == null || fromBpm <= 0.0 || toBpm <= 0.0) return 1f
        val want = fromBpm / toBpm
        // half and double time are the same pulse: a 70 and a 140 song can still blend
        val options = listOf(want, want * 2.0, want / 2.0)
        val best = options.minByOrNull { kotlin.math.abs(1.0 - it) } ?: return 1f
        if (kotlin.math.abs(1.0 - best) > maxPercent) return 1f
        return best.toFloat()
    }

    /** Equal-power fade at point [t] of the fade: the outgoing deck and the incoming deck, neither dipping. */
    fun gain(t: Float): Pair<Float, Float> {
        val x = t.coerceIn(0f, 1f)
        return Math.cos(x * Math.PI / 2).toFloat() to Math.sin(x * Math.PI / 2).toFloat()
    }

    /** How long a hook is played before the cut: shorter for a quiet song, longer for a banger. 48 s to 75 s. */
    fun cutMs(energy: Int): Long {
        val e = energy.coerceIn(1, 10)
        return 48_000L + (e - 1) * 3_000L
    }
}
