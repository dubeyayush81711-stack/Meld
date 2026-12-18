// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import android.content.Context
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.wavy.music.extensions.toMediaItem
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
 * Each song is handed to its player already clipped (start = hook in, end = cut), so the cut is enforced by the
 * player itself and not only by this ticker: even if a tick is late, the song stops at its cut point.
 *
 * Every step is logged ("WavySet ...") so a whole set can be read back from a device log, and the reason for any
 * failure (no stream, player error code, stuck position) is logged with it.
 */
object SetDeck {
    data class Cue(
        val track: Track,
        val entryMs: Long,
        val exitMs: Long,
        val energy: Int,
        val why: String = "",
        /** CI only: play this local file instead of resolving a stream, so the cut can be timed without a network. */
        val localUri: String? = null,
    )

    private val FADE_MS = DeckClock.FADE_MS
    private val PRELOAD_MS = DeckClock.PRELOAD_MS

    /** The blend he chose in Playback settings: off means a clean 200 ms join, on means his own 0.2-8 s. */
    private fun chosenFadeMs(): Long {
        val on = try { S.b("blend_on", true) } catch (e: Exception) { true }
        val ms = try { S.s("blend_ms").toLongOrNull() ?: DeckClock.FADE_MS } catch (e: Exception) { DeckClock.FADE_MS }
        return DeckClock.fadeMsFrom(on, ms)
    }
    private fun blendTailMs(): Long = chosenFadeMs() + 600L
    private const val TICK_MS = 200L
    /** Extra audio kept past the cut so the outgoing deck can be faded out while the next one comes in. */
    private val BLEND_TAIL get() = blendTailMs()
    /** A cut shorter than this is not a hook, it is a mistake in the data. */
    private const val MIN_HOOK_MS = 8_000L
    /** While a blend is running the deck that is fading out must not be reloaded. */
    @Volatile private var blendUntil = 0L

    /** Set by the app: plays the set on the normal player when neither deck can fetch audio, so a set never dies silent. */
    @Volatile var onFallback: ((List<Track>) -> Unit)? = null

    /**
     * The app player's own data source. A bare audio url is not enough on a real phone (the stream is signed, and
     * sometimes only the app's resolver can fetch it), so the decks are built with the same source the rest of the
     * app plays through and a song is handed over as its media item, not as a link.
     */
    @Volatile var dsfProvider: (() -> androidx.media3.datasource.DataSource.Factory?)? = null

    /** Set by the app: stops its own player when a set takes over, so two players never play at once. */
    @Volatile var onTakeOver: (() -> Unit)? = null
    private var dsf: androidx.media3.datasource.DataSource.Factory? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    @Volatile private var deckA: ExoPlayer? = null
    @Volatile private var deckB: ExoPlayer? = null
    @Volatile private var liveIsA = true
    private var queue: List<Cue> = emptyList()
    /** Where more songs come from when the queue runs out: the same answers, minus what has already played. */
    @Volatile private var more: (suspend (Context) -> List<Cue>)? = null
    @Volatile private var fetchingMore = false
    private var index = 0
    private var ticker: Job? = null
    private var readyB: Cue? = null
    private var playFull = false
    private var lastPreloadTry = 0L
    /** Where the live clip starts in the song: a clipped player counts from its own zero. */
    private var lastRel = -1L
    private var ticks = 0L
    /** The last url handed to a deck, so a failure can say which host refused it. */
    @Volatile private var lastUrl: String? = null
    /** How many times the song that is playing has been re-loaded, so a bad source cannot loop for ever. */
    private val retries = HashMap<String, Int>()
    private var stuckTicks = 0
    private var quietTicks = 0
    /** True while the person (or a call) has paused the set: the watchdog must not fight a deliberate pause. */
    @Volatile private var userPaused = false
    private var offsetMs = 0L
    /** The live song's cut point in song time, 0 when it plays full. */
    private var liveExitMs = 0L

    // plain state without delegates: this object is not a composable, so it does not import the delegate helpers
    private val playingState = androidx.compose.runtime.mutableStateOf(false)
    private val nowState = androidx.compose.runtime.mutableStateOf<Cue?>(null)
    private val nextState = androidx.compose.runtime.mutableStateOf<Cue?>(null)
    private val posState = androidx.compose.runtime.mutableStateOf(0L)
    private val noteState = androidx.compose.runtime.mutableStateOf("")
    private val deckState = androidx.compose.runtime.mutableStateOf("A")
    private val countState = androidx.compose.runtime.mutableStateOf(0)
    private val errState = androidx.compose.runtime.mutableStateOf("")
    private val sourceState = androidx.compose.runtime.mutableStateOf("")
    private val audioState = androidx.compose.runtime.mutableStateOf(false)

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

    /**
     * True only while the live deck is really playing: the player says it is playing AND its clock has moved since the
     * last tick. Calling play() is not playing (Ayush, 14 Dec: the player showed LIVE at 0:00 with no sound).
     */
    var audioMoving: Boolean
        get() = audioState.value
        private set(v) { audioState.value = v }

    /** What the deck wants the listener to know when a song's audio cannot be fetched. Empty when all is well. */
    var note: String
        get() = noteState.value
        private set(v) { noteState.value = v }

    /** Which deck is live, "A" or "B". */
    var deck: String
        get() = deckState.value
        private set(v) { deckState.value = v }

    /** 8 down to 1 while the next song is coming in, otherwise 0. */
    var countdown: Int
        get() = countState.value
        private set(v) { countState.value = v }

    /** The last player error, in plain words, for the debug line on screen. */
    var lastError: String
        get() = errState.value
        private set(v) { errState.value = v }

    /** Where the audio came from: "stream", "file", "none". */
    var source: String
        get() = sourceState.value
        private set(v) { sourceState.value = v }

    private fun live(): ExoPlayer? = if (liveIsA) deckA else deckB
    private fun idle(): ExoPlayer? = if (liveIsA) deckB else deckA

    /** Builds the two players once. Nothing here touches the app's own player. */
    private fun ensure(ctx: Context) {
        if (deckA != null) return
        dsf = try { dsfProvider?.invoke() } catch (e: Exception) { null }
        val src = dsf
        val attrs = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build()
        fun make(): ExoPlayer = ExoPlayer.Builder(ctx)
            .apply { if (src != null) setMediaSourceFactory(androidx.media3.exoplayer.source.DefaultMediaSourceFactory(src)) }
            .build().apply {
            // the app's player already holds audio focus; a deck that asks for it again can be suppressed into silence
            setAudioAttributes(attrs, false)
            setHandleAudioBecomingNoisy(true)
            setWakeMode(C.WAKE_MODE_NETWORK)
            volume = 0f
            addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    // the real reason is at the bottom of the cause chain (the extractor's own words), and an HTTP
                    // status is carried by the data-source exception: both go on screen, not just "Source error"
                    var deep: Throwable? = error
                    var http = ""
                    while (deep != null) {
                        val c = deep
                        if (c is androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) http = " HTTP " + c.responseCode
                        if (c.cause != null) deep = c.cause else break
                    }
                    val real = generateSequence(error as Throwable?) { it.cause }.lastOrNull()?.message ?: ""
                    val line = "code=" + error.errorCode + " " + error.errorCodeName + " " +
                        (error.message ?: "") + (if (real.isNotBlank() && real != error.message) " · " + real.take(90) else "") + http
                    errState.value = line.take(120)
                    com.wavy.music.wavy.WavyLog.i("WavyPlay", "player error " + line + " src=" + source + " engine=" + (if (dsf != null) "app" else "raw") + " url=" + hostOf(lastUrl))
                    if (error.errorCode == 2000 || error.errorCode == 2003) {
                        // the deck could not read the source: ask it directly so the log carries the real status code
                        scope.launch { probeSource(lastUrl) }
                    }
                    appCtx?.let { c -> nowPlaying?.let { cur -> recoverOrSkip(c, cur, "error " + error.errorCodeName) } }
                }
            })
        }
        deckA = make()
        deckB = make()
        android.util.Log.i("WavySet", "two decks ready source=" + (if (dsf != null) "app" else "url"))
    }

    /** A direct audio url for a song, using the same route the rest of the app uses. */
    // internal, not private: the curated set builds itself through this same resolve path before it writes anything, so a
    // song it cannot resolve is dropped and counted rather than added to make the number up (main, 17 Dec)
    internal suspend fun streamUrl(ctx: Context, t: Track): String? = withContext(Dispatchers.IO) {
        try {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
            // a song that only played from another upload last time goes straight there
            val remembered = try { S.s("alt_" + t.id) } catch (e: Exception) { "" }
            val wantedId = remembered.ifBlank { t.id }
            val data = com.wavy.music.utils.InnerTubeXPlayer.playerResponseForPlayback(
                wantedId,
                audioQuality = com.wavy.music.constants.AudioQuality.AUTO,
                connectivityManager = cm,
                contentHints = com.metrolist.innertubex.extraction.ContentHints(isExplicit = false, isUploaded = false),
                allowBoundedRange = false,
            ).getOrNull()
            val primary = data?.streamUrl
            if (primary != null) { lastClient = data.streamClient; return@withContext primary }
            // The app's own resolver said no. Before this song is dropped from the set, the other extractor gets one
            // try: in the demo run two songs in a row came back "no stream" from the first one and were skipped
            // (Ayush, Dec 14: "kai baar to bilkul bhi nahi play hota hai"). Logged either way, so it stays visible.
            val backup = try { com.wavy.music.wavy.NewPipeFallback.find(t.id) } catch (e: Exception) { null }
            if (backup?.url != null) {
                com.wavy.music.wavy.WavyLog.i("WavyPlay", "backup extractor for " + t.id + " via " + backup.format)
                return@withContext backup.url
            }
            // The chain continues off YouTube (Main, 15 Dec): JioSaavn for the full song, then the iTunes preview last.
            // Matched on title plus artist, so a wrong song is never played to fill a gap, and the log says which
            // provider served the track.
            val saavn = try {
                com.wavy.music.wavy.Saavn.find(t.title, t.artist, t.dur)
            } catch (e: Exception) {
                null
            }
            com.wavy.music.wavy.WavyLog.i("WavyPlay", "provider=saavn " + t.id + " found=" + (saavn != null) +
                " http=" + com.wavy.music.wavy.Saavn.lastHttp + " results=" + com.wavy.music.wavy.Saavn.lastCount +
                " reject=" + com.wavy.music.wavy.Saavn.lastReject)
            if (!saavn.isNullOrBlank()) {
                com.wavy.music.wavy.WavyLog.i("WavyPlay", "provider=saavn served " + t.id + " (full song)")
                // keep it: the player asks again at the moment of play, and it may not even know the track's name then
                com.wavy.music.wavy.PlayUrls.put(t.id, saavn, "saavn-full")
                com.wavy.music.wavy.PlayNames.put(t.id, t.title, t.artist)
                lastClient = "saavn-full"
                return@withContext saavn
            }
            val preview = try {
                com.wavy.music.wavy.AltSource.find(t.title, t.artist, t.dur)
            } catch (e: Exception) {
                null
            }
            if (!preview.isNullOrBlank()) {
                com.wavy.music.wavy.WavyLog.i("WavyPlay", "provider=itunes served " + t.id + " (30 second preview)")
                lastClient = "itunes-preview-30s"
                return@withContext preview
            }
            android.util.Log.i("WavySet", "no stream for " + t.id + " (both extractors and both providers said no)")
            return@withContext null
        } catch (e: Exception) {
            android.util.Log.i("WavySet", "stream failed " + t.id + ": " + (e.message ?: "?"))
            null
        }
    }

    /** Fills in a cue that arrived without its hook, and stores the answer so the next set is instant. */
    private suspend fun resolved(ctx: Context, cue: Cue): Cue {
        val durMs = if (cue.track.dur > 30) cue.track.dur * 1000L else 0L
        // a cut is only usable when it is a real slice of the song: in before out, long enough to hear, inside the
        // track. A bad range used to cut a song off in the middle (Ayush, Dec 14)
        fun usable(a: Long, b: Long) = a >= 0L && b > a + MIN_HOOK_MS && (durMs == 0L || b <= durMs)
        if (usable(cue.entryMs, cue.exitMs)) return cue
        // the analyser is a nicety, never a gate: it gets a few seconds, and if it cannot answer (slow phone, out of
        // memory, broken file) the song simply plays whole instead of the deck waiting forever (Ayush, 14 Dec: OOM)
        val (a, b) = try {
            kotlinx.coroutines.withTimeoutOrNull(8_000L) { Hook.range(ctx, cue.track, cue.energy) } ?: (0L to 0L)
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Throwable) { 0L to 0L }
        if (usable(a, b)) {
            android.util.Log.i("WavySet", "hook recomputed for " + cue.track.title + " " + a + "-" + b)
            return cue.copy(entryMs = a, exitMs = b)
        }
        // nothing usable: play it whole, which can never cut it short
        val end = if (durMs > 0) durMs - 1_000L else 0L
        android.util.Log.i("WavySet", "bad hook for " + cue.track.title + " (" + cue.entryMs + "-" + cue.exitMs + " of " + durMs + "), playing it whole")
        return cue.copy(entryMs = 0L, exitMs = end)
    }

    /** Starts a set: deck A on the first hook, deck B cued on the second. */
    fun start(ctx: Context, cues: List<Cue>, moreSongs: (suspend (Context) -> List<Cue>)? = null) {
        more = moreSongs
        PlayGate.pauseDecks = { pauseDecks() }; PlayGate.resumeDecks = { resumeLive() }
        // the phone's own media controls come up with the set, so the music can always be stopped from outside
        SetMediaService.start(ctx)
        if (cues.isEmpty()) return
        ensure(ctx)
        queue = cues
        index = 0
        liveIsA = true
        playing = true
        try { onTakeOver?.invoke() } catch (e: Exception) { }
        note = ""
        lastError = ""
        countdown = 0
        deck = "A"
        scope.launch {
            // a song whose audio will not load is skipped out loud, never played as silence
            var loaded = false
            while (index < queue.size) {
                val cue = resolved(ctx, queue[index])
                if (prepare(ctx, live(), cue)) {
                    queue = queue.toMutableList().also { it[index] = cue }
                    nowPlaying = cue
                    loaded = true
                    break
                }
                note = "Couldn't load " + queue[index].track.title + ", moving on"
                android.util.Log.i("WavySet", "skipping " + queue[index].track.title + ", its audio would not load")
                index++
            }
            if (!loaded) {
                playing = false
                val fb = onFallback
                if (fb != null) {
                    note = "Playing on the normal player, without the cut"
                    android.util.Log.i("WavySet", "no deck could load a song, handing the set to the app's own player")
                    fb(queue.map { it.track })
                } else {
                    note = "Can't reach the music service. Check the connection and start the set again"
                    android.util.Log.i("WavySet", "no song in the set could be loaded")
                }
                return@launch
            }
            nextUp = queue.getOrNull(index + 1)
            ticker?.cancel()
            ticker = launch { run(ctx) }
            scope.launch { cueNext(ctx) }
        }
    }

    /** Hands one song to one deck, already clipped to its hook. Returns false when the audio could not be found. */
    private suspend fun prepare(ctx: Context, p: ExoPlayer?, cueIn: Cue, fresh: Boolean = false): Boolean {
        if (p == null) return false
        val cue = resolved(ctx, cueIn)
        if (dsf == null) dsf = try { dsfProvider?.invoke() } catch (e: Exception) { null }
        // A retry has to ask the source again: the app's own factory can hand back the same signed url it already
        // failed on, so both reloads died on the same expired link and the set skipped the song (Ayush, Dec 14:
        // "2 song chalne ke baad song play hona band ho jate hai"). fresh=true resolves a new url instead.
        val engine = dsf != null && cue.localUri == null && !fresh
        val uri: String? = if (engine) null else (cue.localUri ?: streamUrl(ctx, cue.track) ?: return false)
        source = when { engine -> "app"; cue.localUri != null -> "file"; fresh -> "fresh"; else -> "stream" }
        val start = cue.entryMs.coerceAtLeast(0L)
        // the clip runs a little past the cut, so the outgoing deck still has audio to fade out while the next one
        // comes in. Without the tail the clip ends exactly at the cut and the blend fades silence (Ayush, Dec 14:
        // "pehla gaana poora band ho jata hai, fir dusara aarha")
        val end = if (cue.exitMs > start) cue.exitMs + BLEND_TAIL else C.TIME_UNSET
        val base1 = if (engine) cue.track.toMeta().toMediaItem() else MediaItem.fromUri(Uri.parse(uri ?: return false))
        val item1 = base1.buildUpon()
            .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(start)
                    .apply { if (end != C.TIME_UNSET) setEndPositionMs(end) }
                    .build()
            )
            .build()
        lastUrl = uri
        withContext(Dispatchers.Main) {
            p.setMediaItem(item1)
            p.prepare()
            p.seekTo(0)
            p.volume = 1f
            p.playWhenReady = true
            offsetMs = start
            liveExitMs = if (cue.exitMs > start) cue.exitMs else 0L
            android.util.Log.i("WavySet", "load " + cue.track.title + " in=" + start + " out=" + end + " src=" + source + " vol=" + p.volume + " state=" + p.playbackState)
        }
        return true
    }

    private var appCtx: Context? = null
    /** Which extraction client gave the last url, so a failure can rule it out and the retry gets a different one. */
    @Volatile private var lastClient: String = ""
    /** Songs that have already had their one alternate-upload try, so a bad song cannot loop. */
    private val triedAlternate = java.util.Collections.synchronizedSet(HashSet<String>())
    /** True from the moment a handover starts until the new deck is live: one cut, one handover. */
    @Volatile private var advancing = false

    /** Loads the next song on the idle deck and parks it on its own hook, volume down. */
    private suspend fun cueNext(ctx: Context): Boolean {
        appCtx = ctx.applicationContext
        val wait = blendUntil - android.os.SystemClock.uptimeMillis()
        if (wait > 0L) {
            android.util.Log.i("WavySet", "cue waits " + wait + "ms for the blend to finish")
            kotlinx.coroutines.delay(wait)
        }
        val n0 = queue.getOrNull(index + 1) ?: return false
        val p = idle() ?: return false
        val n = resolved(ctx, n0)
        if (n.entryMs != n0.entryMs || n.exitMs != n0.exitMs) queue = queue.toMutableList().also { it[index + 1] = n }
        if (dsf == null) dsf = try { dsfProvider?.invoke() } catch (e: Exception) { null }
        val engine = dsf != null && n.localUri == null
        val uri: String? = if (engine) null else (n.localUri ?: streamUrl(ctx, n.track) ?: run {
            note = "Next song's audio isn't loading, holding this one"
            return false
        })
        source = when { engine -> "app"; n.localUri != null -> "file"; else -> "stream" }
        val end = if (n.exitMs > n.entryMs) n.exitMs + BLEND_TAIL else C.TIME_UNSET
        val base2 = if (engine) n.track.toMeta().toMediaItem() else MediaItem.fromUri(Uri.parse(uri ?: return false))
        val item2 = base2.buildUpon()
            .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(n.entryMs.coerceAtLeast(0L))
                    .apply { if (end != C.TIME_UNSET) setEndPositionMs(end) }
                    .build()
            )
            .build()
        withContext(Dispatchers.Main) {
            p.setMediaItem(item2)
            p.prepare()
            p.seekTo(0)
            p.volume = 0f
            // parked, not playing: a deck that runs silently ahead would hand over a song already half played
            p.playWhenReady = false
            readyB = n
            android.util.Log.i("WavySet", "cued " + n.track.title + " at " + n.entryMs + "ms (deck " + (if (liveIsA) "B" else "A") + ")")
        }
        if (note.startsWith("Next song's audio")) note = ""
        return true
    }

    /** The heartbeat: the clock says when to load the next song and when to hand over. */
    private suspend fun run(ctx: Context) {
        while (scope.isActive && playing) {
            val cur = nowPlaying ?: break
            val p = live() ?: break
            // a clipped player counts from the start of its clip, so the cut is measured the same way
            val rel = try { p.currentPosition } catch (e: Exception) { 0L }
            val ended = try { p.playbackState == Player.STATE_ENDED } catch (e: Exception) { false }
            posState.value = offsetMs + rel
            val isPlayingNow = try { p.isPlaying } catch (e: Exception) { false }
            val advanced = rel != lastRel
            audioState.value = isPlayingNow && advanced
            // a player that is not advancing says so, with its own state, instead of sitting there silently
            // a song that stops itself (focus, the system, another player) must say why and carry on
            val pwr = try { p.playWhenReady } catch (e: Exception) { true }
            if (!isPlayingNow && !pwr && !advancing && !userPaused) {
                quietTicks++
                if (quietTicks == 10 && playing) {
                    android.util.Log.i(
                        "WavyStop",
                        "stopped on its own on " + cur.track.title + " at " + (offsetMs + rel) + "ms state=" +
                            (try { p.playbackState } catch (e: Exception) { -1 }) + " err=" + lastError,
                    )
                    try { p.playWhenReady = true; p.play() } catch (e: Exception) { }
                    note = "Resumed after the player stopped by itself"
                }
            } else {
                quietTicks = 0
            }
            // a live deck that is playing must be at full volume: a cancelled blend used to leave it at zero,
            // which is exactly "the song plays but there is no sound" (Ayush, Dec 14)
            if (isPlayingNow && !advancing) {
                val vol = try { p.volume } catch (e: Exception) { 1f }
                if (vol < 0.99f) {
                    try { p.volume = 1f } catch (e: Exception) { }
                    android.util.Log.i("WavyVol", "live deck was at " + vol + ", restored to 1 on " + cur.track.title)
                }
            }
            if (!advanced) {
                stuckTicks++
                // three seconds of a player that will not start is a failure, not a slow load: retry it, then move on
                // ready but silent for three seconds: the deck has the song and is not playing it, which is a failure
                val pState = try { p.playbackState } catch (e: Exception) { -1 }
                if (stuckTicks == 15 && !isPlayingNow && pState == Player.STATE_READY && !userPaused) {
                    com.wavy.music.wavy.WavyLog.i("WavyPlay", "ready but silent for 3s on " + cur.track.title + " src=" + source)
                    note = cur.track.title + " did not start, retrying"
                    recoverOrSkip(ctx, cur, "did not start")
                }
                // six seconds and still nothing at all: give the song up rather than sit on it
                if (stuckTicks == 30 && !isPlayingNow && !userPaused) {
                    com.wavy.music.wavy.WavyLog.i("WavyPlay", "no audio in 6s on " + cur.track.title + " state=" + pState + " err=" + lastError + " src=" + source)
                    note = cur.track.title + " would not start, moving on"
                    stuckTicks = 0
                    skipNow(ctx)
                }
                // fifteen seconds without the clock moving is a stall, not a slow load: retry the song, then move on
                if (stuckTicks == 75 && !userPaused) {
                    com.wavy.music.wavy.WavyLog.i("WavyPlay", "stalled at " + rel + "ms on " + cur.track.title + " err=" + lastError + " src=" + source)
                    stuckTicks = 0
                    recoverOrSkip(ctx, cur, "buffering stalled")
                }
                if (stuckTicks == 15) {
                    val st = try { p.playbackState } catch (e: Exception) { -1 }
                    val why = lastError
                    android.util.Log.i("WavySet", "position stuck at " + rel + "ms state=" + st + " ready=" + (try { p.playWhenReady } catch (e: Exception) { false }) + " err=" + why)
                }
            } else { stuckTicks = 0; lastRel = rel }
            val exitAbs = if (playFull) (cur.track.dur * 1000L - 1_000L) else cur.exitMs
            val exitRel = if (exitAbs > 0L) exitAbs - offsetMs else 0L
            countdown = DeckClock.countdown(rel, exitRel)
            // the notification clock follows the deck, not a guess
            if (ticks % 5L == 0L) try { SetMediaService.refreshQuietly(ctx) } catch (e: Exception) { }
            ticks++
            when (DeckClock.step(rel, exitRel, index + 1 < queue.size, readyB != null, ended)) {
                DeckClock.Step.FADE -> {
                    val n = readyB
                    if (n != null && !advancing) {
                        advancing = true
                        crossfade(n)
                        index++
                        if (index + 1 >= queue.size) requestMore(ctx)
                        cueNext(ctx)
                    }
                }
                DeckClock.Step.PRELOAD -> {
                    // ask for the next song at most every few seconds: it may simply have been slow to resolve
                    val now = android.os.SystemClock.uptimeMillis()
                    if (readyB == null && now - lastPreloadTry > 4_000L) {
                        lastPreloadTry = now
                        if (!cueNext(ctx)) android.util.Log.i("WavySet", "next not ready, riding " + cur.track.title + " a little longer")
                    }
                }
                DeckClock.Step.ENDED -> {
                    // the cut arrived before the next deck was ready: join the next song now rather than sit in silence
                    val n = readyB
                    android.util.Log.i("WavySet", "cut reached with next ready=" + (n != null) + " at " + (offsetMs + rel) + "ms (cut was " + exitAbs + ")")
                    if (n != null && !advancing) { advancing = true; crossfade(n); index++; cueNext(ctx) } else {
                        // the next deck is not ready: the song that is playing keeps going. It loops its hook rather
                        // than going silent, and the cue is retried until it lands (Ayush, Dec 14)
                        note = "Next song is still loading, holding this one"
                        android.util.Log.i("WavySet", "cut with nothing ready, looping the hook of " + cur.track.title)
                        try { p.seekTo(0); p.playWhenReady = true; p.play() } catch (e: Exception) { }
                        offsetMs = cur.entryMs
                        val ok = cueNext(ctx)
                        if (ok) note = ""
                        android.util.Log.i("WavySet", "retry cue after a held cut ok=" + ok)
                    }
                }
                DeckClock.Step.WAIT -> Unit
            }
            delay(TICK_MS)
        }
    }

    private fun crossfade(next: Cue) {
        val from = live()
        val to = idle()
        // the song that is leaving, kept before nowPlaying is replaced: its tempo is what the new one is nudged to
        val outgoing = nowPlaying
        val at = try { from?.currentPosition ?: 0L } catch (e: Exception) { 0L }
        try { Played.mark(next.track) } catch (_: Exception) { }   // heard once in this session: it will not come back
        android.util.Log.i("WavySet", "crossfade " + (nowPlaying?.track?.title ?: "?") + " -> " + next.track.title + " at=" + at + "ms fade=" + chosenFadeMs() + "ms")
        liveIsA = !liveIsA
        deck = if (liveIsA) "A" else "B"
        offsetMs = next.entryMs
        liveExitMs = next.exitMs
        readyB = null
        nowPlaying = next
        nextUp = queue.getOrNull(index + 2)
        countdown = 0
        scope.launch {
            // the next deck must be running before the ramp starts, otherwise the fade is silence into silence
            // beat-matched entry: when the two songs are close in tempo, the incoming deck is nudged into time and
            // returned to its own speed once the blend is done. Unknown or distant tempos stay untouched.
            val fromBpm = try { outgoing?.track?.let { DjMix.cached(it.id)?.bpm } } catch (e: Exception) { null }
            val toBpm = try { DjMix.cached(next.track.id)?.bpm } catch (e: Exception) { null }
            val nudge = DeckClock.tempoMatch(fromBpm, toBpm)
            if (nudge != 1f) {
                try { to?.setPlaybackParameters(androidx.media3.common.PlaybackParameters(nudge)) } catch (e: Exception) { }
                android.util.Log.i("WavyBlend", "tempo nudge " + fromBpm + " -> " + toBpm + " speed=" + nudge)
            } else {
                android.util.Log.i("WavyBlend", "tempo not matched (from=" + fromBpm + " to=" + toBpm + "), plain blend")
            }
            try { to?.playWhenReady = true; to?.play() } catch (e: Exception) { }
            val ready = try { to?.playbackState } catch (e: Exception) { -1 }
            android.util.Log.i("WavySet", "blend start from.vol=" + (try { from?.volume } catch (e: Exception) { -1f }) +
                " to.state=" + ready + " to.playing=" + (try { to?.isPlaying } catch (e: Exception) { false }))
            if (to == null || from == null) {
                // the deck that just became live must never be left at zero: that is silence with the clock running
                try { to?.volume = 1f } catch (e: Exception) { }
                android.util.Log.i("WavyVol", "blend had no pair (to=" + (to != null) + " from=" + (from != null) + "), live deck set to 1")
                return@launch
            }
            // equal-power ramp in 40 ms steps: A down and B up over the same window, so the room never goes quiet
            val fadeNow = chosenFadeMs()
            blendUntil = android.os.SystemClock.uptimeMillis() + fadeNow + 200L
            val steps = (fadeNow / 40L).toInt().coerceAtLeast(2)
            for (i in 0..steps) {
                val (a, b) = DeckClock.gain(i.toFloat() / steps)
                try {
                    from.volume = a
                    to.volume = b
                } catch (e: Exception) { }
                delay(40L)
            }
            try { to.volume = 1f } catch (e: Exception) { }
            // back to the song's own speed once it owns the room
            if (nudge != 1f) try { to.setPlaybackParameters(androidx.media3.common.PlaybackParameters(1f)) } catch (e: Exception) { }
            try { from.stop(); from.clearMediaItems() } catch (e: Exception) { }
            blendUntil = 0L
            advancing = false
            android.util.Log.i("WavySet", "blend done, old deck stopped vol=" + (try { to.volume } catch (e: Exception) { -1f }))
        }
    }

    /**
     * The queue ran out. Ask for more songs with the same answers and keep going: a set is a night, not a list of
     * thirty (Ayush, Dec 14). Only one fetch runs at a time, and a failure just means this song keeps playing.
     */
    private fun requestMore(ctx: Context) {
        val provider = more ?: return
        if (fetchingMore) return
        fetchingMore = true
        scope.launch {
            val t0 = android.os.SystemClock.uptimeMillis()
            val extra = try { provider(ctx) } catch (e: Exception) { emptyList() }
            val have = queue.map { it.track.id }.toHashSet()
            val fresh = extra.filter { it.track.id !in have }
            if (fresh.isNotEmpty()) {
                queue = queue + fresh
                android.util.Log.i("WavySet", "queue extended by " + fresh.size + " in " + (android.os.SystemClock.uptimeMillis() - t0) + "ms, now " + queue.size)
                if (nextUp == null) {
                    nextUp = queue.getOrNull(index + 1)
                    cueNext(ctx)
                }
            } else {
                android.util.Log.i("WavySet", "no more songs came back, holding the last one")
                note = "That is every song for these answers. Change the vibe for more."
            }
            fetchingMore = false
        }
    }

    /**
     * Reloads the song that failed (a signed url can expire, a stream can refuse), and after two tries lets the set
     * move on instead of sitting on a song that will not play (Ayush, Dec 14: "kai baar to bilkul bhi nahi play hota").
     */
    private fun recoverOrSkip(ctx: Context, cue: Cue, why: String) {
        val tries = retries[cue.track.id] ?: 0
        // the extractor that just failed is remembered, so the retry asks a different client instead of the same one
        if (lastClient.isNotBlank()) {
            try {
                com.wavy.music.utils.InnerTubeXPlayer.markStreamClientFailed(cue.track.id, lastClient)
                com.wavy.music.wavy.WavyLog.i("WavyPlay", "ruling out client " + lastClient + " for " + cue.track.id)
            } catch (e: Exception) { }
        }
        if (tries < 2 && cue.localUri == null) {
            retries[cue.track.id] = tries + 1
            // healing happens quietly: the listener should hear the song, not the plumbing
            note = ""
            com.wavy.music.wavy.WavyLog.i("WavyPlay", "reload " + cue.track.title + " try=" + (tries + 1) + " why=" + why)
            scope.launch {
                // a short, growing wait: a host that throttled the first fetch often answers the second one
                kotlinx.coroutines.delay(500L * (tries + 1))
                val ok = prepare(ctx, live(), cue.copy(entryMs = positionMs.coerceAtLeast(cue.entryMs), exitMs = cue.exitMs), fresh = true)
                com.wavy.music.wavy.WavyLog.i("WavyPlay", "reload ok=" + ok + " for " + cue.track.title)
                if (!ok) { note = cue.track.title + " will not play, skipping"; skipNow(ctx) }
            }
            return
        }
        // One more chance before the song is dropped: the same song, another upload. YouTube restricts individual
        // uploads (Mashooqa's official videos answer "unavailable" on every client) while the song itself has several
        // uploads that play fine (Ayush, 14 Dec).
        if (cue.localUri == null && !triedAlternate.contains(cue.track.id)) {
            triedAlternate.add(cue.track.id)
            note = ""
            scope.launch {
                val alt = alternateFor(cue.track) ?: run {
                    com.wavy.music.wavy.WavyLog.i("WavyPlay", "no alternate upload for " + cue.track.title)
                    giveUp(ctx, cue, tries); return@launch
                }
                com.wavy.music.wavy.WavyLog.i("WavyPlay", "alternate upload for " + cue.track.title + ": " + alt.id + " (" + alt.title + ")")
                val fixed = cue.copy(track = alt)
                if (prepare(ctx, live(), fixed, fresh = true)) {
                    try { S.put("alt_" + cue.track.id, alt.id) } catch (e: Exception) { }
                    nowPlaying = fixed
                    queue = queue.toMutableList().also { if (index in it.indices) it[index] = fixed }
                    note = ""
                    com.wavy.music.wavy.WavyLog.i("WavyPlay", "alternate upload plays: " + alt.title)
                } else {
                    giveUp(ctx, cue, tries)
                }
            }
            return
        }
        giveUp(ctx, cue, tries)
    }

    /** The song by another upload: same title, similar length, different video id. */
    private suspend fun alternateFor(t: Track): Track? = withContext(Dispatchers.IO) {
        try {
            val q = (t.title + " " + t.artist).trim()
            val arr = (com.wavy.music.wavy.Api.rpc("search_all", org.json.JSONObject().put("p_q", q).put("p_limit", 12)) as? org.json.JSONObject)
                ?.optJSONArray("songs")?.tracks().orEmpty()
            val want = Regex("[^\\p{L}\\p{N}]+").replace(t.title.lowercase(), " ").trim()
            arr.firstOrNull { c ->
                c.id != t.id &&
                    Regex("[^\\p{L}\\p{N}]+").replace(c.title.lowercase(), " ").trim() == want &&
                    (t.dur <= 0 || c.dur <= 0 || kotlin.math.abs(c.dur - t.dur) <= 10)
            }
        } catch (e: Exception) { null }
    }

    /** Out of chances: keep the song out of the next set for a day and move on. */
    private fun giveUp(ctx: Context, cue: Cue, tries: Int) {
        note = cue.track.title + " will not play, skipping"
        com.wavy.music.wavy.WavyLog.i("WavyPlay", "giving up on " + cue.track.title + " after " + tries + " tries: " + lastError + " src=" + source)
        // keep it out of the next set for a day, so the same dead source is not tried again and again
        try { S.put("dead_" + cue.track.id, System.currentTimeMillis().toString()) } catch (e: Exception) { }
        skipNow(ctx)
    }

    /** Moves to the next song even when the waiting deck is empty: this is the last-resort path. */
    private fun skipNow(ctx: Context) {
        val n = readyB
        if (n != null) { crossfade(n); index++; scope.launch { cueNext(ctx) }; return }
        scope.launch {
            index++
            var joined = false
            while (index < queue.size && !joined) {
                val c = resolved(ctx, queue[index])
                if (prepare(ctx, live(), c)) {
                    queue = queue.toMutableList().also { it[index] = c }
                    nowPlaying = c
                    nextUp = queue.getOrNull(index + 1)
                    joined = true
                } else index++
            }
            if (joined) { note = ""; cueNext(ctx) } else { requestMore(ctx) }
        }
    }

    private fun hostOf(url: String?): String = try {
        val u = android.net.Uri.parse(url ?: "")
        (u.host ?: "-") + (u.path?.take(24) ?: "")
    } catch (e: Exception) { "-" }

    /** Asks the source what it answers, without the token, so the log says 403 or 404 instead of "unspecified". */
    private fun probeSource(url: String?) {
        if (url.isNullOrBlank()) { com.wavy.music.wavy.WavyLog.i("WavyPlay", "probe skipped, no url"); return }
        try {
            val client = okhttp3.OkHttpClient.Builder().connectTimeout(5, java.util.concurrent.TimeUnit.SECONDS).build()
            val req = okhttp3.Request.Builder().url(url).header("Range", "bytes=0-1024").header("User-Agent", "Mozilla/5.0").build()
            client.newCall(req).execute().use { r ->
                com.wavy.music.wavy.WavyLog.i("WavyPlay", "probe host=" + hostOf(url) + " status=" + r.code + " len=" + (r.header("Content-Length") ?: "?"))
            }
        } catch (e: Exception) {
            com.wavy.music.wavy.WavyLog.i("WavyPlay", "probe failed host=" + hostOf(url) + " " + (e.javaClass.simpleName) + ": " + (e.message ?: "?"))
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
        // the clip is part of the item, so playing full means loading it again without a cut
        val cur = nowPlaying ?: return
        val p = live() ?: return
        scope.launch {
            val url = streamUrl(ctx = appCtx ?: return@launch, t = cur.track) ?: return@launch
            withContext(Dispatchers.Main) {
                p.setMediaItem(MediaItem.fromUri(url))
                p.prepare()
                p.seekTo(0)
                p.playWhenReady = true
                offsetMs = 0L
                liveExitMs = 0L
            }
        }
    }

    /**
     * Moves the hook on the song that is playing. The deck keeps its cut on this cue, so dragging IN or OUT on the
     * wave changes what is heard now, and the answer is saved for the next set.
     */
    fun setHook(entryMs: Long, exitMs: Long) {
        val cur = nowPlaying ?: return
        val a = entryMs.coerceAtLeast(0L)
        val b = exitMs.coerceAtLeast(a + 3_000L)
        val fixed = cur.copy(entryMs = a, exitMs = b)
        nowPlaying = fixed
        queue = queue.toMutableList().also { if (index in it.indices) it[index] = fixed }
        liveExitMs = b
        playFull = false
        try { S.put("hook_user_" + cur.track.id, a.toString() + "," + b.toString()) } catch (e: Exception) { }
        android.util.Log.i("WavySet", "hook set " + cur.track.title + " " + a + "-" + b + " pos " + positionMs)
    }

    /** Drops the song that is waiting next and cues the one after it. */
    fun removeNext(ctx: Context) {
        val gone = nextUp ?: return
        queue = queue.toMutableList().also { if (index + 1 < it.size) it.removeAt(index + 1) }
        nextUp = queue.getOrNull(index + 1)
        readyB = null
        scope.launch { cueNext(ctx) }
        android.util.Log.i("WavySet", "dropped from the queue: " + gone.track.title + " left=" + (queue.size - index - 1))
    }

    /**
     * Swaps the songs still to come without touching the one that is playing: change the vibe, the music keeps going.
     */
    fun replan(ctx: Context, rest: List<Cue>) {
        if (rest.isEmpty()) return
        val keep = queue.take(index + 1)
        queue = keep + rest
        nextUp = queue.getOrNull(index + 1)
        readyB = null
        scope.launch { cueNext(ctx) }
        android.util.Log.i("WavySet", "replanned: playing=" + nowPlaying?.track?.title + " next=" + nextUp?.track?.title + " queued=" + rest.size)
    }

    /** Pause or resume the live deck from the player screen. */
    fun togglePause() {
        val p = live() ?: return
        if (playing) {
            try { p.pause() } catch (e: Exception) { }
            playing = false
        } else {
            try { p.playWhenReady = true; p.play() } catch (e: Exception) { }
            playing = true
            // the heartbeat stops when the set is paused, so it has to be started again here: without this the set
            // stayed frozen after a pause and never advanced (Ayush, 14 Dec: "2 song play hua but ye ruk gaya")
            val c = appCtx
            if (c != null && (ticker == null || ticker?.isActive != true)) {
                ticker = scope.launch { run(c) }
                android.util.Log.i("WavySet", "heartbeat restarted after resume")
            }
        }
        android.util.Log.i("WavySet", "player pause toggled playing=" + playing)
    }

    fun seekTo(ms: Long) {
        live()?.seekTo(ms)
        android.util.Log.i("WavySet", "seek " + ms + "ms (correction)")
    }

    /** The live deck's own volume, for the audible proof. */
    fun deckVolume(): Float = try { live()?.volume ?: -1f } catch (e: Exception) { -1f }

    /** Whether the live deck says it is playing, for the audible proof. */
    fun deckPlaying(): Boolean = try { live()?.isPlaying ?: false } catch (e: Exception) { false }

    fun pauseDecks() { userPaused = true; try { deckA?.pause(); deckB?.pause() } catch (_: Exception) { } }

    fun resumeLive() { userPaused = false; try { live()?.play() } catch (_: Exception) { } }

    fun stop() {
        appCtx?.let { SetMediaService.stop(it) }
        playing = false
        ticker?.cancel()
        try { deckA?.release() } catch (e: Exception) { }
        try { deckB?.release() } catch (e: Exception) { }
        deckA = null; deckB = null; nowPlaying = null; nextUp = null; readyB = null
        PlayGate.pauseDecks = null; PlayGate.resumeDecks = null; note = ""; countdown = 0; lastError = ""
        more = null; fetchingMore = false
        android.util.Log.i("WavySet", "stopped")
    }
}
