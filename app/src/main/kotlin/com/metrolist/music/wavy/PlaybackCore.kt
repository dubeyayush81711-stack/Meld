// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

/**
 * The rules behind playback, kept as plain functions so they can be tested without a phone.
 *
 * Tonight's failure (Ayush, 15 Dec: "songs do not play at all") came from three different places each deciding on its
 * own whether a list was playable, and one of them silently returning nothing. Everything now goes through the
 * functions here, and the tests in PlaybackCoreTest pin the behaviour so it cannot come back quietly.
 */
object PlaybackRules {
    /** What a tap is allowed to play: the list it was given, minus entries with no id to resolve. */
    fun playable(list: List<Track>): List<Track> = list.filter { it.id.isNotBlank() }

    /** The index to start at, clamped into the playable list; -1 when there is nothing to play. */
    fun startIndex(count: Int, wanted: Int): Int = if (count <= 0) -1 else wanted.coerceIn(0, count - 1)

    /** True when a dead or expired stream URL must be re-resolved instead of shown as an error. */
    fun isStaleUrl(errorCode: Int, httpStatus: Int?): Boolean = when {
        errorCode == ERROR_FILE_NOT_FOUND -> true
        httpStatus != null && (httpStatus == 403 || httpStatus == 404 || httpStatus == 410) -> true
        errorCode == ERROR_BAD_HTTP_STATUS -> true
        errorCode == ERROR_READ_OUT_OF_RANGE -> true
        else -> false
    }

    /**
     * Whether the idle grace timer should run: nothing is playing, nothing is about to play, and the player is not in
     * the middle of preparing something. This is what stops the service from being torn down right after it starts.
     */
    fun shouldArmIdle(playbackState: Int, playWhenReady: Boolean, isPlaying: Boolean): Boolean {
        if (isPlaying || playWhenReady) return false
        // READY with nothing playing is a pause, which is exactly when the timer must run; only preparing is exempt
        return playbackState != STATE_BUFFERING
    }

    /** The idle timer must never stop the service while something is playing or about to. */
    fun stillIdleAtFireTime(isPlaying: Boolean, playWhenReady: Boolean): Boolean = !isPlaying && !playWhenReady

    /** A real stop: the player has nothing left, so everything goes immediately instead of after a grace period. */
    fun isRealStop(playbackState: Int, mediaItemCount: Int): Boolean = playbackState == STATE_IDLE && mediaItemCount == 0

    /**
     * Two routes per track, and no more (Main, 15 Dec: "one recovery attempt, logged, then the track fails and the
     * player moves on"; then, an hour later: "if YouTube gives no URL the app plays the track from JioSaavn").
     * Route 1 re-resolves YouTube; route 2 asks the second source, JioSaavn first and the iTunes preview last. A third
     * is refused, so a track can never spin: his log reached route=5/4 and kept going, and the tests pin the cap.
     */
    const val MAX_STALE_ROUTES = 2

    fun staleRouteAllowed(attempt: Int): Boolean = attempt in 1..MAX_STALE_ROUTES

    /** True when this route is the second source rather than another try at YouTube. */
    fun isSecondSourceRoute(attempt: Int): Boolean = attempt >= 2

    /** A language change ends the queue only when the choice really changed. */
    fun selectionChanged(before: Set<String>, after: Set<String>): Boolean = before != after

    // media3 Player constants, repeated here so the tests need no player
    const val STATE_IDLE = 1
    const val STATE_BUFFERING = 2
    const val STATE_READY = 3
    const val STATE_ENDED = 4

    const val ERROR_FILE_NOT_FOUND = 2005
    const val ERROR_BAD_HTTP_STATUS = 2004
    const val ERROR_READ_OUT_OF_RANGE = 2008
}

/** The typed answer a tap gets back, so "nothing happened" is never the only outcome. */
sealed class PlayResult {
    data class Started(val queued: Int, val firstId: String) : PlayResult()
    data object NoPlayer : PlayResult()
    data object EmptyList : PlayResult()
    data class Failed(val reason: String) : PlayResult()
}

/**
 * What the player is doing, in one place the UI can watch. Nothing-playing is always explainable: idle, resolving,
 * buffering, playing, or failed with a reason a person can read.
 */
object PlaybackHealth {
    enum class State { IDLE, RESOLVING, BUFFERING, PLAYING, FAILED }

    private val stateValue = androidx.compose.runtime.mutableStateOf(State.IDLE)
    private val reasonValue = androidx.compose.runtime.mutableStateOf("")
    private val detailValue = androidx.compose.runtime.mutableStateOf("")

    var state: State
        get() = stateValue.value
        private set(v) { stateValue.value = v }
    var reason: String
        get() = reasonValue.value
        private set(v) { reasonValue.value = v }
    /** The last thing that happened, for a log line or a screenshot: never empty once something was tried. */
    var detail: String
        get() = detailValue.value
        private set(v) { detailValue.value = v }

    fun mark(state: State, reason: String = "", detail: String = "") {
        this.state = state
        this.reason = reason
        this.detail = detail
        com.wavy.music.wavy.WavyLog.i("WavyPlayState", state.name + " reason=" + reason.ifBlank { "-" } + " detail=" + detail.ifBlank { "-" })
    }

    fun started(queued: Int, firstId: String) = mark(State.PLAYING, "", "queued=" + queued + " first=" + firstId)
    fun resolving(detail: String) = mark(State.RESOLVING, "", detail)
    fun buffering(detail: String = "") = mark(State.BUFFERING, "", detail)
    fun failed(reason: String, detail: String = "") {
        mark(State.FAILED, reason, detail)
        // a failure on his phone used to end with him unable to export anything: it now sends itself, throttled
        try { com.wavy.music.wavy.DiagUp.onPlaybackFailure(AppCtx.ctx, reason, detail) } catch (t: Throwable) { }
    }
    fun idle(detail: String = "") = mark(State.IDLE, "", detail)
}
