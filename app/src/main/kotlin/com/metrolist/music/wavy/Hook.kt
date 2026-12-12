// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Where a song's best part starts, so playback can begin at the hook instead of the intro.
 *
 * The number is worked out once per song and kept, so pressing play never waits for analysis: a song that has
 * been heard once starts at its hook instantly, and the next song is prepared while the current one plays.
 * The analysis itself is the one the remix editor already uses - a song is decoded once, not twice.
 *
 * When a song cannot be analysed (no audio, a livestream, a very short clip) it falls back to a fixed point a
 * little way in and says so in the log, rather than refusing to play.
 */
object Hook {
    private const val PREF = "hook_start_"
    private const val FALLBACK_FRACTION = 0.27
    private const val MIN_HOOK_MS = 4_000L

    /** Songs the listener asked to hear from the beginning; the hook is skipped for these. */
    private val playFull = HashSet<String>()

    fun playFull(id: String) { synchronized(playFull) { playFull.add(id) } }
    fun isPlayFull(id: String) = synchronized(playFull) { id in playFull }

    private fun prefKey(id: String) = PREF + id

    /** The stored hook for a song, if it was already worked out. */
    fun cached(ctx: Context, id: String): Long? = S.s(prefKey(id)).toLongOrNull()?.takeIf { it > MIN_HOOK_MS }

    private fun store(ctx: Context, id: String, ms: Long) { S.put(prefKey(id), ms.toString()) }

    /**
     * The hook start for a song in milliseconds. Cached when known, otherwise analysed once and stored.
     * Never blocks playback: callers can use [cached] first and let this fill in for next time.
     */
    suspend fun of(ctx: Context, track: Track): Long = withContext(Dispatchers.IO) {
        cached(ctx, track.id)?.let { return@withContext it }
        val analysed = try { DjMix.analyzeTrack(ctx, track) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
        val ms = if (analysed != null && analysed.hookStartMs > MIN_HOOK_MS) {
            android.util.Log.i("WavyHook", "hook " + track.id + " " + analysed.hookStartMs + "ms (analysed, ends " + analysed.hookEndMs + "ms)")
            analysed.hookStartMs
        } else {
            val fb = (track.dur * 1000L * FALLBACK_FRACTION).toLong()
            android.util.Log.i("WavyHook", "hook " + track.id + " " + fb + "ms (fallback " + (FALLBACK_FRACTION * 100).toInt() + "%, not analysable)")
            fb
        }
        if (ms > MIN_HOOK_MS) store(ctx, track.id, ms)
        ms
    }

    /**
     * The hook as a range: where it starts and where it should be cut. Kept next to the start so the set player
     * never has to analyse the same song twice.
     */
    suspend fun range(ctx: Context, track: Track): Pair<Long, Long> = withContext(Dispatchers.IO) {
        val stored = S.s(PREF + "r_" + track.id)
        if (stored.contains(",")) {
            val p = stored.split(",")
            val a = p.getOrNull(0)?.toLongOrNull() ?: 0L
            val b = p.getOrNull(1)?.toLongOrNull() ?: 0L
            if (a > MIN_HOOK_MS && b > a) return@withContext a to b
        }
        val analysed = try { DjMix.analyzeTrack(ctx, track) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
        val start: Long; val end: Long
        if (analysed != null && analysed.hookStartMs > MIN_HOOK_MS && analysed.hookEndMs > analysed.hookStartMs) {
            start = analysed.hookStartMs; end = analysed.hookEndMs
            android.util.Log.i("WavyHook", "range " + track.id + " " + start + "-" + end + "ms (analysed)")
        } else {
            // some catalogue rows arrive without a duration; a plain four-minute shape keeps the cut sane
            val durMs = if (track.dur > 30) track.dur * 1000L else 210_000L
            start = (durMs * FALLBACK_FRACTION).toLong()
            // a cut that lasts about a minute, the length the tuned sets land on
            end = (start + 64_000L).coerceAtMost(durMs - 2_000L)
            android.util.Log.i("WavyHook", "range " + track.id + " " + start + "-" + end + "ms (fallback)")
        }
        if (end > start) { S.put(PREF + "r_" + track.id, start.toString() + "," + end.toString()); store(ctx, track.id, start) }
        start to end
    }

    /** Works out the hook of the song that will play next, while the current one is still playing. */
    suspend fun prepare(ctx: Context, track: Track) {
        if (cached(ctx, track.id) != null) return
        of(ctx, track)
    }
}
