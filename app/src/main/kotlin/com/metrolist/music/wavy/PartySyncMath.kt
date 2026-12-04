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

    /** The one link state the room screen shows: clock, socket and drift folded into a single answer. */
    enum class PartyLink { Connecting, Syncing, InStep, CatchingUp, Reconnecting, Loading }

    /** [loading] = this phone has not finished loading the room's song: say so, instead of sticking on a stale drift reading. */
    fun linkState(clockState: String, realtimeConnected: Boolean, driftMs: Int, loading: Boolean = false): PartyLink = when {
        clockState == "failed" && !realtimeConnected -> PartyLink.Reconnecting
        clockState != "done" -> if (realtimeConnected) PartyLink.Syncing else PartyLink.Connecting
        loading -> PartyLink.Loading
        abs(driftMs) > 300 -> PartyLink.CatchingUp
        else -> PartyLink.InStep
    }

    /** How long after the server-side change every phone in the room starts it: long enough for the phones to
     *  hear about the change and preload, short enough to still feel instant. */
    const val START_DELAY_MS = 1200L

    /** The stored position behind a server-advanced one (the server adds elapsed time before sending). */
    fun rawPosition(advancedMs: Long, serverTimeMs: Long, posAtMs: Long): Long =
        if (serverTimeMs > 0 && posAtMs > 0) (advancedMs - (serverTimeMs - posAtMs)).coerceAtLeast(0L) else advancedMs

    /** The server-clock instant at which every phone starts a playback change together. */
    fun startAnchor(posAtMs: Long): Long = posAtMs + START_DELAY_MS

    /** Where this phone's player should sit at the anchor: the room position there, led by this output's delay. */
    fun anchorTarget(rawMs: Long, latencyMs: Long): Long = (rawMs + START_DELAY_MS + latencyMs).coerceAtLeast(0L)
}

/** The room client's sync engine: one owner for the seek, stall and scheduled-start flags the drift loop used to
 *  track in separate arrays, so they can never contradict each other. Times are elapsedRealtime. */
class PartySyncEngine {
    val driftHistory = ArrayList<Int>()
    var lastSeekAt = 0L; private set            // when the last hard seek happened (0 = never)
    var pendingSeekCheck = false; private set   // a hard seek happened; the next in-window reading measures where it landed
    var stallResyncAt = 0L; private set         // playback recovered from a stall then (0 = consumed)
    var scheduledUntil = 0L; private set        // a scheduled start owns playback until this time

    /** Drift correction pauses while a scheduled start is pending. */
    fun scheduled(now: Long) = now < scheduledUntil

    fun scheduleStart(now: Long, waitMs: Long) { scheduledUntil = now + waitMs + 600; driftHistory.clear() }

    fun onStallRecovered(now: Long) { stallResyncAt = now }

    /** Milliseconds since the last hard seek, for the seek throttle; a fresh stall recovery jumps the throttle once. */
    fun sinceSeek(now: Long): Long {
        if (stallResyncAt > 0) { stallResyncAt = 0; return Long.MAX_VALUE / 2 }
        return now - lastSeekAt
    }

    fun recordSeek(now: Long) { lastSeekAt = now; pendingSeekCheck = true; driftHistory.clear() }

    /** True once, 700-8000 ms after a hard seek: this reading says where that seek landed. */
    fun seekLanded(now: Long): Boolean = if (pendingSeekCheck && now - lastSeekAt in 700..8000L) { pendingSeekCheck = false; true } else false

    fun addDrift(raw: Int) { driftHistory.add(raw); if (driftHistory.size > 3) driftHistory.removeAt(0) }
}
