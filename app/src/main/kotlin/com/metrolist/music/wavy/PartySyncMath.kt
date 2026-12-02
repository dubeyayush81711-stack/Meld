package com.metrolist.music.wavy

import kotlin.math.abs

/** Pure party-sync decisions, pulled out of the player screen so unit tests can prove them.
 *  The drift loop in Party.kt calls these; keep them free of Android and Compose imports. */
object PartySyncMath {

    sealed interface Action {
        /** drift is small: play at the listener's own speed */
        data object Steady : Action
        /** gentle catch-up: multiply the listener's own speed by [factor] */
        data class SpeedNudge(val factor: Float) : Action
        /** too far off: jump to [targetMs] in the track */
        data class HardSeek(val targetMs: Long) : Action
    }

    /** Median of the last up-to-3 raw drift readings, so one slow reply does not cause a seek. */
    fun medianOfLast3(hist: List<Int>): Int {
        require(hist.isNotEmpty()) { "median needs at least one reading" }
        val last = hist.takeLast(3).sorted()
        return last[last.size / 2]
    }

    /** Where the room is right now when the server did not stamp a position: its last position plus travel time. */
    fun expectedPosition(stamped: Long?, positionMs: Long, oneWayMs: Long, roundTripMs: Long): Long =
        stamped ?: (positionMs + (if (oneWayMs > 0) minOf(oneWayMs, roundTripMs / 2 + 150) else roundTripMs / 2))

    /** What to do about [driftMs] (this phone minus the room, in ms).
     *  [sinceSeekMs] is how long ago the last hard seek happened; [seekLeadMs] and [latencyMs] feed the seek target. */
    fun decide(driftMs: Int, sinceSeekMs: Long, expectedMs: Long, seekLeadMs: Long, latencyMs: Long): Action {
        val a = abs(driftMs)
        // running AHEAD of the room by over a second is fixed at once, not after the usual wait
        return if (a > 300 && (sinceSeekMs > 2500 || (driftMs > 1000 && sinceSeekMs > 1200))) {
            // when this phone was ahead, aim exactly at the room: no extra lead
            Action.HardSeek((expectedMs + (if (driftMs > 0) 0L else seekLeadMs.coerceAtMost(900L)) + latencyMs).coerceAtLeast(0L))
        } else if (a > 40) {
            // a gentle nudge only: at most 4 percent, so a small constant offset can never leave the song audibly slow
            Action.SpeedNudge(1f - (driftMs / 2000f).coerceIn(-0.04f, 0.04f))
        } else {
            Action.Steady
        }
    }

    /** Learn from how a hard seek landed: if it missed by [rawMs], aim the next seek further ahead. */
    fun landedLead(currentLeadMs: Long, rawMs: Int): Long =
        if (abs(rawMs) < 1500) (currentLeadMs - (rawMs * 0.5f).toLong()).coerceIn(0L, 1000L) else currentLeadMs
}
