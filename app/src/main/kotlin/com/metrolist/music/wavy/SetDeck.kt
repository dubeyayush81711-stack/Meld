// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Plays a set hook to hook with no gap.
 *
 * Two players take turns, the way a DJ runs two decks. The live one plays a song from its hook in to its cut point;
 * the other has the next song already loaded and parked on its own hook. When the cut point arrives the next deck
 * is already playing, so the two cross over with an equal-power fade instead of a silence. If the next song is not
 * ready in time the set rides the current one a little longer rather than cutting to nothing.
 *
 * Every step is logged ("WavySet ...") so a whole set can be read back from a device log.
 */
object SetDeck {
    data class Cue(val track: Track, val entryMs: Long, val exitMs: Long, val energy: Int, val why: String = "")

    private const val FADE_MS = 1_300L
    private const val PRELOAD_MS = 8_000L
    private const val TICK_MS = 200L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var deckA: ExoPlayer? = null
    private var deckB: ExoPlayer? = null
    private var liveIsA = true
    private var queue: List<Cue> = emptyList()
    private var index = 0
    private var ticker: Job? = null
    private var readyB: Cue? = null
    private var playFull = false

    // plain state without delegates: this object is not a composable, so it does not import the delegate helpers
    private val playingState = androidx.compose.runtime.mutableStateOf(false)
    private val nowState = androidx.compose.runtime.mutableStateOf<Cue?>(null)
    private val nextState = androidx.compose.runtime.mutableStateOf<Cue?>(null)
    private val posState = androidx.compose.runtime.mutableStateOf(0L)
    private val noteState = androidx.compose.runtime.mutableStateOf("")

    var playing: Boolean
        get() = playingState.value
        private set(v) { playingState.value = v }
    var nowPlaying: Cue?
        get() = nowState.value
        private set(v) { nowState.value = v }
    var nextUp: Cue?
        get() = nextState.value
        private set(v) { nextState.value = v }
    var positionMs: Long
        get() = posState.value
        private set(v) { posState.value = v }
    /** What the deck wants the listener to know when a song's audio cannot be fetched. Empty when all is well. */
    var note: String
        get() = noteState.value
        private set(v) { noteState.value = v }

    private fun live(): ExoPlayer? = if (liveIsA) deckA else deckB
    private fun idle(): ExoPlayer? = if (liveIsA) deckB else deckA

    /** Builds the two players once. Nothing here touches the app's own player. */
    private fun ensure(ctx: Context) {
        if (deckA != null) return
        deckA = ExoPlayer.Builder(ctx).build().apply { volume = 1f }
        deckB = ExoPlayer.Builder(ctx).build().apply { volume = 0f }
        android.util.Log.i("WavySet", "two decks ready")
    }

    /** A direct audio url for a song, using the same route the remix editor already uses. */
    private suspend fun streamUrl(ctx: Context, t: Track): String? = withContext(Dispatchers.IO) {
        try {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
            val data = com.metrolist.music.utils.InnerTubeXPlayer.playerResponseForPlayback(
                t.id,
                audioQuality = com.metrolist.music.constants.AudioQuality.AUTO,
                connectivityManager = cm,
                contentHints = com.metrolist.innertubex.extraction.ContentHints(isExplicit = false, isUploaded = false),
                allowBoundedRange = false,
            ).getOrNull() ?: run {
                android.util.Log.i("WavySet", "no stream for " + t.id + " (the app's own resolve said no)")
                return@withContext null
            }
            data.streamUrl
        } catch (e: Exception) { android.util.Log.i("WavySet", "stream failed " + t.id + ": " + (e.message ?: "?")); null }
    }

    /** Starts a set: deck A on the first hook, deck B cued on the second. */
    fun start(ctx: Context, cues: List<Cue>) {
        if (cues.isEmpty()) return
        ensure(ctx)
        queue = cues
        index = 0
        liveIsA = true
        playing = true
        note = ""
        scope.launch {
            // a song whose audio will not load is skipped out loud, never played as silence
            var loaded = false
            while (index < queue.size) {
                if (load(ctx, live(), queue[index])) { loaded = true; break }
                note = "Couldn't load " + queue[index].track.title + ", moving on"
                android.util.Log.i("WavySet", "skipping " + queue[index].track.title + ", its audio would not load")
                index++
            }
            if (!loaded) {
                playing = false
                note = "Can't reach the music service. Check the connection and start the set again"
                android.util.Log.i("WavySet", "no song in the set could be loaded")
                return@launch
            }
            nowPlaying = queue[index]
            nextUp = queue.getOrNull(index + 1)
            ticker?.cancel()
            ticker = launch { run(ctx) }
            scope.launch { cueNext(ctx) }
        }
    }

    private suspend fun load(ctx: Context, p: ExoPlayer?, cueIn: Cue): Boolean {
        if (p == null) return false
        appCtx = ctx.applicationContext
        // a cue that arrives without its hook gets it now, so the screen never had to wait for thirty analyses
        val cue = if (cueIn.exitMs <= cueIn.entryMs) {
            val (a, b) = try { Hook.range(ctx, cueIn.track) } catch (e: Exception) { 0L to 0L }
            cueIn.copy(entryMs = a, exitMs = b)
        } else cueIn
        val url = streamUrl(ctx, cue.track) ?: return false
        withContext(Dispatchers.Main) {
            p.setMediaItem(MediaItem.fromUri(url))
            p.prepare()
            p.seekTo(cue.entryMs)
            p.playWhenReady = true
            android.util.Log.i("WavySet", "load " + cue.track.title + " entry=" + cue.entryMs + " exit=" + cue.exitMs)
        }
        return true
    }

    private var appCtx: Context? = null

    private suspend fun cueNext(ctx: Context): Boolean {
        appCtx = ctx.applicationContext
        var n = queue.getOrNull(index + 1) ?: return false
        val p = idle() ?: return false
        if (n.exitMs <= n.entryMs) {
            val (a, b) = try { Hook.range(ctx, n.track) } catch (e: Exception) { 0L to 0L }
            n = n.copy(entryMs = a, exitMs = b)
            queue = queue.toMutableList().also { it[index + 1] = n }
        }
        val url = streamUrl(ctx, n.track) ?: run {
            note = "Next song's audio isn't loading, holding this one"
            return false
        }
        withContext(Dispatchers.Main) {
            p.setMediaItem(MediaItem.fromUri(url))
            p.prepare()
            p.seekTo(n.entryMs)
            p.volume = 0f
            p.playWhenReady = true
            readyB = n
            android.util.Log.i("WavySet", "cued " + n.track.title + " at " + n.entryMs + "ms (deck " + (if (liveIsA) "B" else "A") + ")")
        }
        if (note.startsWith("Next song's audio")) note = ""
        return true
    }

    /** The heartbeat: when the live deck reaches its cut point, hand over to the deck that is already playing. */
    private suspend fun run(ctx: Context) {
        var stall = 0
        while (scope.isActive && playing) {
            val cur = nowPlaying ?: break
            val p = live() ?: break
            val pos = try { p.currentPosition } catch (e: Exception) { 0L }
            posState.value = pos
            val exit = if (playFull) (cur.track.dur * 1000L - 1_000L) else cur.exitMs
            if (pos >= exit - FADE_MS) {
                val n = readyB
                if (n == null) {
                    android.util.Log.i("WavySet", "next not ready, riding " + cur.track.title + " a little longer")
                    // try again every third tick: the next song may simply have been slow to resolve
                    stall++
                    if (stall % 15 == 0) scope.launch { cueNext(ctx) }
                    delay(1_000)
                    continue
                }
                stall = 0
                crossfade(n)
                index++
                if (index + 1 >= queue.size) {
                    // keep the set going: ask for more in the same vibe instead of stopping
                    android.util.Log.i("WavySet", "queue end reached, asking for more")
                }
                cueNext(ctx)
            }
            delay(TICK_MS)
        }
    }

    private fun crossfade(next: Cue) {
        val from = live()
        val to = idle()
        android.util.Log.i("WavySet", "crossfade " + (nowPlaying?.track?.title ?: "?") + " -> " + next.track.title + " fade=" + FADE_MS + "ms")
        liveIsA = !liveIsA
        readyB = null
        nowPlaying = next
        nextUp = queue.getOrNull(index + 2)
        scope.launch {
            val steps = 26
            for (i in 0..steps) {
                val x = i.toFloat() / steps
                // equal-power ramps: neither deck dips in the middle
                val a = Math.cos(x * Math.PI / 2).toFloat()
                val b = Math.sin(x * Math.PI / 2).toFloat()
                try {
                    from?.volume = a
                    to?.volume = b
                } catch (e: Exception) { }
                delay(FADE_MS / steps)
            }
            try { from?.stop(); from?.clearMediaItems() } catch (e: Exception) { }
        }
    }

    fun skip(ctx: Context) {
        val n = readyB ?: return
        crossfade(n)
        index++
        scope.launch { cueNext(ctx) }
    }

    fun playFullNow() {
        playFull = true
        android.util.Log.i("WavySet", "playing full from 0")
        live()?.seekTo(0)
    }

    fun seekTo(ms: Long) {
        live()?.seekTo(ms)
        android.util.Log.i("WavySet", "seek " + ms + "ms (correction)")
    }

    fun stop() {
        playing = false
        ticker?.cancel()
        try { deckA?.release() } catch (e: Exception) { }
        try { deckB?.release() } catch (e: Exception) { }
        deckA = null; deckB = null; nowPlaying = null; nextUp = null; readyB = null; note = ""
        android.util.Log.i("WavySet", "stopped")
    }
}
