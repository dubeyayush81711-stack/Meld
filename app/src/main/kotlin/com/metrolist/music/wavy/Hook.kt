// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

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
    /**
     * The hook as a range: where it starts and where it must be cut.
     *
     * The cut is a fixed length that follows the song's energy (48 s for a quiet one, 75 s for a banger), not the
     * end of the analysed hook: a set needs a predictable cut, and the analysis only has to say where the good part
     * begins. Both numbers are stored together, so the deck never has to work the same song out twice.
     */
    suspend fun range(ctx: Context, track: Track, energy: Int = 6): Pair<Long, Long> = withContext(Dispatchers.IO) {
        val durMs = if (track.dur > 30) track.dur * 1000L else 210_000L
        // a hook the listener dragged themselves is the last word on that song
        val dragged = S.s("hook_user_" + track.id)
        if (dragged.contains(",")) {
            val p = dragged.split(",")
            val a = p.getOrNull(0)?.toLongOrNull() ?: 0L
            val b = p.getOrNull(1)?.toLongOrNull() ?: 0L
            if (b > a + MIN_HOOK_MS) return@withContext a to b
        }
        // then YouTube's own most-replayed curve, which is where the chorus actually is
        val heat = try { Heatmap.hookFor(track.id, durMs) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
        if (heat != null) {
            val a = heat.first.coerceAtLeast(0L)
            val b = heat.second.coerceAtMost(durMs - 1_500L)
            if (b > a + MIN_HOOK_MS) {
                android.util.Log.i("WavyHook", "range " + track.id + " " + a + "-" + b + "ms (heatmap)")
                return@withContext a to b
            }
        }
        val stored = S.s(PREF + "r_" + track.id)
        if (stored.contains(",")) {
            val p = stored.split(",")
            val a = p.getOrNull(0)?.toLongOrNull() ?: 0L
            val b = p.getOrNull(1)?.toLongOrNull() ?: 0L
            if (a > MIN_HOOK_MS && b > a) return@withContext a to b
        }
        val analysed = try { DjMix.analyzeTrack(ctx, track) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
        // no hook found means the whole song plays (Ayush, Dec 13: never cut a song in the middle because the hook was
        // not detected). Only a real hook gives a window.
        if (analysed == null || analysed.hookStartMs <= MIN_HOOK_MS) {
            // no analysis (the decode failed, or the song gave nothing): starting at 0 means the listener hears the
            // intro and never reaches the part they know. Start where a chorus usually sits instead, and say so
            // (Ayush, Dec 14: "famous part ache se nahi bajne de raha")
            val guess = (durMs * 0.32).toLong()
            val cut = DeckClock.cutMs(energy)
            val end = (guess + cut).coerceAtMost(durMs - 1_500L)
            android.util.Log.i("WavyHook", "range " + track.id + " no analysis, starting at " + guess + "ms (32%) to " + end + "ms")
            return@withContext if (end > guess + MIN_HOOK_MS) guess to end else 0L to durMs
        }
        // a cut lands on music, not on a random millisecond: the phrase grid comes from the analysed tempo, four
        // beats to the bar, so the hand-over happens where a DJ would do it (Ayush, Dec 14)
        val bpm = analysed.bpm
        val beatMs = if (analysed.confidence > 0.25f && bpm in 55.0..210.0) 60_000.0 / bpm else 0.0
        val phraseMs = beatMs * 4
        fun snapPhrase(ms: Long): Long = if (phraseMs <= 1.0) ms else (Math.round(ms / phraseMs) * phraseMs).toLong()
        val rawStart = analysed.hookStartMs
        val start = snapPhrase(rawStart).coerceAtLeast(0L)
        val cut = DeckClock.cutMs(energy)
        // never run past the end of the song, and always leave a second of tail for the fade
        val end = snapPhrase(start + cut).coerceAtMost(durMs - 1_500L).coerceAtLeast(start + MIN_HOOK_MS)
        android.util.Log.i("WavyHook", "range " + track.id + " " + start + "-" + end + "ms bpm=" + String.format("%.1f", bpm) +
            " conf=" + String.format("%.2f", analysed.confidence) + " phrase=" + phraseMs.toLong() + "ms snappedFrom=" + rawStart)
        if (end > start) { S.put(PREF + "r_" + track.id, start.toString() + "," + end.toString()); store(ctx, track.id, start) }
        start to end
    }

    /** Works out the hook of the song that will play next, while the current one is still playing. */
    suspend fun prepare(ctx: Context, track: Track) {
        if (cached(ctx, track.id) != null) return
        of(ctx, track)
    }
}
