// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.shadow
import androidx.compose.animation.core.animateFloat
import androidx.compose.runtime.getValue
import androidx.compose.ui.draw.drawBehind
import com.wavy.music.extensions.toMediaItem
import android.widget.Toast
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.border
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import android.content.Intent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.blur
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.draw.clipToBounds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.palette.graphics.Palette
import coil3.compose.AsyncImage
import android.annotation.SuppressLint
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.compose.ui.viewinterop.AndroidView
import coil3.imageLoader
import coil3.request.ImageRequest
import androidx.compose.ui.graphics.compositeOver
import coil3.request.allowHardware
import coil3.toBitmap
import com.wavy.music.R
import com.wavy.music.playback.PlayerConnection
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject

suspend fun likeTrack(id: String): Boolean = try {
    val fav = favId()
    val target = heartPlaylistId() ?: fav
    if (target == null) false else {
        ensureTrackRow(id)
        Api.post("playlist_tracks", JSONObject().put("playlist_id", target).put("track_id", id).put("position", (System.currentTimeMillis() / 1000).toInt()).put("added_by", Api.uid), true)
        // the taste signal only belongs to the favourite playlist; a chosen playlist is just a playlist
        if (target == fav) { try { TasteProfile.liked(id) } catch (e: Exception) { }; SpSync.liked(id, true) }
        true
    }
} catch (e: Exception) { false }


class VideoBridge(val onTime: (Float) -> Unit, val onErr: (Int) -> Unit) {
    @JavascriptInterface fun onTime(t: Float) = onTime.invoke(t)
    @JavascriptInterface fun onErr(c: Int) = onErr.invoke(c)
    @JavascriptInterface fun onState(c: Int) {}
}

private val videoCandCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<VCand>>>()

@Composable
fun StreamVideo(id: String, pc: PlayerConnection?, modifier: Modifier, onDiag: (String) -> Unit = {}) {
    val ctx = LocalContext.current
    var cands by remember(id) { mutableStateOf<List<VCand>>(videoCandCache[id]?.takeIf { System.currentTimeMillis() - it.first < 90 * 60_000L }?.second ?: emptyList()) }
    var idx by remember(id) { mutableIntStateOf(0) }
    var ready by remember(id, idx) { mutableStateOf(false) }
    var arOv by remember(id) { mutableFloatStateOf(0f) }
    LaunchedEffect(id) {
        if (cands.isNotEmpty()) return@LaunchedEffect
        onDiag("video: loading")
        val (list, why) = fetchVideoCandidates(id)
        if (list.isEmpty()) onDiag(why.ifEmpty { "no video stream" }) else videoCandCache[id] = System.currentTimeMillis() to list
        cands = list
    }
    val cap = S.s("reel_vq", "auto").toIntOrNull() ?: 0
    val ordered = remember(cands, cap) { if (cap <= 0) cands else cands.filter { it.h in 1..cap }.sortedByDescending { it.h } + cands.filter { it.h !in 1..cap }.sortedBy { it.h } }
    val cand = ordered.getOrNull(idx) ?: return
    val frameAlpha by animateFloatAsState(if (ready) 1f else 0f, tween(if (Reduce.on) 0 else 220), label = "videoFrame")
    val ex = remember(cand.url) {
        androidx.media3.exoplayer.ExoPlayer.Builder(ctx).build().apply {
            volume = 0f
            val http = androidx.media3.datasource.DefaultHttpDataSource.Factory().setUserAgent(cand.ua).setAllowCrossProtocolRedirects(true)
            val dsf = if (cand.hls || !cand.chunked) http else androidx.media3.datasource.DataSource.Factory { ChunkedDS(http) }
            val item = androidx.media3.common.MediaItem.fromUri(cand.url)
            if (cand.hls) setMediaSource(androidx.media3.exoplayer.hls.HlsMediaSource.Factory(dsf).createMediaSource(item))
            else setMediaSource(androidx.media3.exoplayer.source.ProgressiveMediaSource.Factory(dsf).createMediaSource(item))
            prepare()
        }
    }
    DisposableEffect(ex) {
        val l = object : androidx.media3.common.Player.Listener {
            override fun onRenderedFirstFrame() { ready = true; onDiag("playing via ${cand.client} ${if (cand.hls) "HLS" else cand.h.toString() + "p"}${if (cand.chunked) "" else " plain"} (${idx + 1}/${cands.size})") }
            override fun onVideoSizeChanged(vs: androidx.media3.common.VideoSize) { if (vs.height > 0 && vs.width > 0) arOv = vs.width * vs.pixelWidthHeightRatio / vs.height }
            override fun onPlayerError(e: androidx.media3.common.PlaybackException) { ready = false; val code = (generateSequence(e as Throwable?) { it.cause }.filterIsInstance<androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException>().firstOrNull())?.responseCode
                onDiag("video err ${e.errorCodeName} ${code ?: ""} ${cand.client} ${if (cand.hls) "HLS" else cand.h.toString() + "p"}${if (cand.chunked) "" else " plain"} (${idx + 1}/${cands.size})"); if (idx < cands.size - 1) idx++ }
        }
        ex.addListener(l)
        onDispose { ex.removeListener(l); ex.release() }
    }
    LaunchedEffect(ex, pc) {
        var bufferingSince = 0L
        while (true) {
            val p = pc?.player
            if (p != null) {
                val want = p.currentPosition
                ex.playWhenReady = p.isPlaying
                // A seek while buffering restarts loading on slow links and can leave video stuck forever.
                if (ex.playbackState == androidx.media3.common.Player.STATE_READY && kotlin.math.abs(ex.currentPosition - want) > 900) ex.seekTo(want)
                if (p.isPlaying && ex.playbackState == androidx.media3.common.Player.STATE_BUFFERING) {
                    if (bufferingSince == 0L) bufferingSince = android.os.SystemClock.elapsedRealtime()
                    if (android.os.SystemClock.elapsedRealtime() - bufferingSince > 12000L && idx < ordered.lastIndex) { ready = false; idx++; break }
                } else bufferingSince = 0L
            }
            delay(250)
        }
    }
    val tvRef = remember(ex) { mutableStateOf<android.view.TextureView?>(null) }
    val lifeOwner = (ctx as androidx.lifecycle.LifecycleOwner)
    DisposableEffect(ex, lifeOwner) {
        val o = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_START || e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                // coming back from Recents: the video surface was torn down, attach it again and jump to the audio position
                tvRef.value?.let { try { ex.clearVideoTextureView(it); ex.setVideoTextureView(it) } catch (_: Exception) {} }
                pc?.player?.let { p -> try { if (ex.playbackState == androidx.media3.common.Player.STATE_IDLE) ex.prepare() } catch (_: Exception) {}; ex.seekTo(p.currentPosition); ex.playWhenReady = p.isPlaying }
            }
        }
        lifeOwner.lifecycle.addObserver(o)
        onDispose { lifeOwner.lifecycle.removeObserver(o) }
    }
    // coming back to this tab builds a new player and surface; re-attach shortly after and restart a stalled player
    LaunchedEffect(ex) {
        for (d in longArrayOf(300, 700, 1500)) {
            delay(d)
            if (!ready) tvRef.value?.let { try { ex.setVideoTextureView(it) } catch (_: Exception) {} }
            try { if (ex.playbackState == androidx.media3.common.Player.STATE_IDLE) ex.prepare() } catch (_: Exception) {}
            pc?.player?.let { p -> try { if (!ready) ex.seekTo(p.currentPosition); ex.playWhenReady = p.isPlaying } catch (_: Exception) {} }
        }
    }
    val ar = if (arOv > 0f) arOv else cand.w.toFloat() / cand.h.coerceAtLeast(1)
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.clipToBounds()) {
        val h = maxHeight
        val fh = minOf(h * 0.9f, (maxWidth / ar) * 2f); val fw = fh * ar
        AndroidView(modifier = Modifier.graphicsLayer { alpha = frameAlpha }.align(Alignment.Center).offset(y = -(h * 0.04f)).requiredSize(fw, fh), factory = { c -> android.view.TextureView(c).also { tvRef.value = it; ex.setVideoTextureView(it) } })
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun MusicFeed(pc: PlayerConnection?, onSearch: () -> Unit = {}, active: Boolean = true) {
    var showFx by remember { mutableStateOf(false) }
    val lyricsPref = boolPref("reel_lyrics", true); var showOpts by remember { mutableStateOf(false) }; var showEq by remember { mutableStateOf(false) }
    val glowPref = boolPref("reel_glow", false); val videoPref = boolPref("reel_video", false); val hookPref = boolPref("reel_hook", false)
    val videoOn = videoPref.value
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val playing by (pc?.isPlaying ?: remember { MutableStateFlow(false) }).collectAsState()
    val meta by (pc?.mediaMetadata ?: remember { MutableStateFlow(null) }).collectAsState()
    var feed by remember { mutableStateOf<List<Track>>(loadFeedCache(LangGuard.selected().joinToString(","))) }
    var err by remember { mutableStateOf<String?>(null) }
    var seed by remember { mutableStateOf(System.currentTimeMillis().toString()) }
    var refreshN by remember { mutableIntStateOf(0) }
    var loadingMore by remember { mutableStateOf(false) }
    // the song that is playing when the tab opens stays first, so nothing restarts
    var first by remember { mutableStateOf(meta?.let { m -> Track(m.id, m.title, m.artists.joinToString { it.name }, m.thumbnailUrl, m.duration, m.artists.firstOrNull()?.id, m.album?.title) }) }
    var userMoved by remember { mutableStateOf(false) }
    var followed by remember { mutableStateOf<List<Track>>(emptyList()) }
    LaunchedEffect(Unit) { followed = followedSongs() }
    val langs = remember(Builder.version, HomeRefresh.n) { LangGuard.selected() }
    var showLang by remember { mutableStateOf(false) }
    var feedGen by remember { mutableIntStateOf(0) }
    var reloading by remember { mutableStateOf(false) }
    var langSkip by remember { mutableStateOf(true) }
    var note by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(note) { if (note != null) { delay(3500); note = null } }
    LaunchedEffect(refreshN, langs) {
        var attempt = 0
        feed = LangGuard.filter(feed)
        if (langs.isEmpty()) { reloading = false; return@LaunchedEffect }
        val ask = if (langs == listOf("any")) emptyList() else langs.filterNot { it == "any" }
        reloading = refreshN > 0 || !langSkip
        while (true) {
            try {
                if (refreshN > 0 && attempt == 0) TasteProfile.invalidate()
                // one attempt may never hang the refresh: 25 s at most, then it counts as a failed try
                val got = kotlinx.coroutines.withTimeoutOrNull(25000L) { LangGuard.filter(TasteProfile.blend(mixFollowed(feedPage(ask, 0, seed), followedSongs()), TasteProfile.recommendQuick())) } ?: emptyList()
                // a refresh must bring songs that are not on screen already; otherwise look deeper and try again
                val curIds = feed.map { it.id }.toHashSet()
                if (refreshN > 0 && got.isNotEmpty() && got.count { it.id !in curIds } < 3) { FeedRot.next(); attempt++; if (attempt >= 4) { note = "No new songs right now. Try again in a minute."; break }; delay(600L); continue }
                // A one- or two-song answer is not a loaded tab: it cannot scroll, and the next launch asks again
                // (19 Dec: "music tab has only 1 song(s) after a load" on his phone, three times in one gate). A thin
                // answer now looks deeper on the next slice and keeps the best it saw if the budget runs out.
                if (got.isNotEmpty()) {
                    if (got.size >= 5 || attempt >= 3) {
                        if (refreshN > 0) { first = null; feedGen++; note = "Songs updated" }
                        if (refreshN > 0 || feed.isEmpty() || got.size >= feed.size) feed = got
                        err = null
                        saveFeedCache(langs.joinToString(","), feed)
                        break
                    }
                    if (feed.size < got.size) feed = got
                    FeedRot.next(); attempt++
                    if (attempt >= 4) { err = null; saveFeedCache(langs.joinToString(","), feed); break }
                    delay(600L); continue
                }
                if (feed.isNotEmpty() && refreshN == 0) break
                if (refreshN > 0) FeedRot.next()   // nothing new in this slice (all already heard): look deeper on the next try instead of repeating the same fetch
            } catch (e: ApiError) { err = humanErr(e) } catch (e: Exception) { err = "No connection. Retrying..." }
            attempt++; if (attempt >= 4) {
                if (refreshN > 0) note = "Could not update. Try again."
                if (feed.isEmpty()) err = err ?: "Wavy's song lists came back empty. Tap to retry."
                ErrorLog.report("feed", "music tab still empty after 4 tries (langs=" + langs.joinToString(",") + " shown=" + err + ")")
                break
            }
            delay(1200L * attempt)
        }
        reloading = false
    }
    LaunchedEffect(meta?.id) {
        val m = meta ?: return@LaunchedEffect
        if (first?.id != m.id && feed.none { it.id == m.id }) first = Track(m.id, m.title, m.artists.joinToString { it.name }, m.thumbnailUrl, m.duration, m.artists.firstOrNull()?.id, m.album?.title)
    }
    val tracks = remember(feed, refreshN, first, meta?.id, langs) {
        val curId = meta?.id
        val head = listOfNotNull(first).filter { LangGuard.eligible(it, langs) }; val hk = head.map { normKey(it) }.toSet()
        val permitted = LangGuard.strictFilter(feed, langs)
        val curKey = permitted.firstOrNull { it.id == curId }?.let { normKey(it) }
        val strict = head + permitted.filter { it.id != first?.id && (it.id == curId || (normKey(it) !in hk && normKey(it) != curKey)) }.distinctBy { if (it.id == curId) "cur:" + it.id else normKey(it) }
        // A strict language pick can leave a loaded tab holding one or two songs, because a song whose language cannot
        // be verified at all is dropped just like a wrong one (a second phone, 18 and 20 Dec: "music tab has only 1
        // song(s)"). Fill up to six from the songs whose language is merely unknown, never from a known wrong one, so
        // the tab can scroll while the pick still keeps out everything it can name.
        if (strict.size >= 6) strict else {
            val have = strict.map { normKey(it) }.toHashSet()
            val unknown = feed.filter { LangGuard.quality(it) && LangGuard.verifiedLanguage(it) == null && normKey(it) !in have }
            strict + unknown.distinctBy { normKey(it) }.take(6 - strict.size)
        }
    }
    // a very short list cannot scroll: say so in the error log, so a "the tab does not scroll" report has a reason next to it
    LaunchedEffect(tracks.size) { if (tracks.size in 1..2) ErrorLog.report("feed", "music tab has only " + tracks.size + " song(s) after a load (langs=" + langs.joinToString(",") + ")") }
    if (tracks.isEmpty()) {
        Box(Modifier.fillMaxSize().background(Color.Black)) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                // the spinner means "still working", never "gave up quietly": an error always shows with a retry
                if (err == null && langs.isNotEmpty()) androidx.compose.material3.CircularProgressIndicator(Modifier.size(34.dp), color = W.Pink, strokeWidth = 3.dp)
                Spacer(Modifier.height(14.dp))
                if (langs.isEmpty()) {
                    Text(androidx.compose.ui.res.stringResource(com.wavy.music.R.string.wavy_pick_language_for_music), style = ts(15, color = W.Dim))
                    Text(androidx.compose.ui.res.stringResource(com.wavy.music.R.string.wavy_pick_mixed_music), Modifier.padding(top = 12.dp).clickable {
                        Builder.setLangs(setOf("any"))
                    }, style = ts(15, FontWeight.SemiBold, W.Pink))
                } else Text(err ?: "Getting your songs ready...", style = ts(15, color = W.Dim))
                if (err != null) Text("Tap to retry", Modifier.padding(top = 12.dp).clickable { err = null; refreshN++ }, style = ts(15, FontWeight.SemiBold, W.Pink))
            }
        } }
        return
    }
    var queueOwned by remember { mutableStateOf(false) }
    var lastDriven by remember { mutableIntStateOf(-1) }
    val pager = rememberPagerState { tracks.size }
    WatchScroll(pager.isScrollInProgress)
    LaunchedEffect(pager.settledPage, videoOn, active) {
        if (!videoOn || !active) return@LaunchedEffect
        val next = tracks.getOrNull(pager.settledPage + 1) ?: return@LaunchedEffect
        if (videoCandCache[next.id]?.let { System.currentTimeMillis() - it.first < 90 * 60_000L } == true) return@LaunchedEffect
        delay(500)
        val (candidates, _) = fetchVideoCandidates(next.id)
        if (candidates.isNotEmpty()) {
            if (videoCandCache.size > 24) videoCandCache.clear()
            videoCandCache[next.id] = System.currentTimeMillis() to candidates
        }
    }
    // No fixed limit (Ayush, Dec 13): when the list nears its end the next page is fetched and appended, and it keeps
    // going for as long as the source keeps giving songs. Three empty pages in a row means the source is exhausted.
    var emptyPages by remember { mutableIntStateOf(0) }
    LaunchedEffect(pager.settledPage, tracks.size) {
        if (langs.isNotEmpty() && tracks.size - pager.settledPage <= 5 && !loadingMore && emptyPages < 3) {
            loadingMore = true
            try {
                val more = feedPage(langs.filterNot { it == "any" }, feed.size, seed)
                val have = feed.map { normKey(it) }.toHashSet()
                // the same song can come back under another video id: normKey catches that, so nothing repeats
                val add = LangGuard.filter(TasteProfile.blend(mixFollowed(more, followed, HashSet(have)), TasteProfile.cached(), have)).filter { have.add(normKey(it)) }
                if (add.isEmpty()) emptyPages++ else { emptyPages = 0; feed = feed + add; saveFeedCache(langs.joinToString(","), feed) }
                android.util.Log.i("WavyFeed", "page got=" + more.size + " added=" + add.size + " total=" + feed.size + " emptyPages=" + emptyPages)
            } catch (e: Exception) { emptyPages++ }
            loadingMore = false
        }
    }
    LaunchedEffect(MusicRefresh.n) { if (MusicRefresh.n > 0) { FeedRot.next(); seed = System.currentTimeMillis().toString(); queueOwned = false; userMoved = true; first = null; refreshN++ } }
    LaunchedEffect(langs) { if (langSkip) langSkip = false else { FeedRot.next(); seed = System.currentTimeMillis().toString(); queueOwned = false; userMoved = true; first = null; refreshN++ } }
    LaunchedEffect(refreshN) { if (refreshN > 0) { lastDriven = 0; pager.scrollToPage(0) } }
    // when the song changes by itself (auto next, notification, screen off/on), the pager follows it; it never forces a song
    LaunchedEffect(meta?.id, first?.id, tracks.size) {
        val idx = tracks.indexOfFirst { it.id == meta?.id }
        if (idx < 0) { meta?.let { m -> first = Track(m.id, m.title, m.artists.joinToString { it.name }, m.thumbnailUrl, m.duration, m.artists.firstOrNull()?.id, m.album?.title) } }
        if (idx >= 0 && idx != pager.currentPage && !pager.isScrollInProgress) { lastDriven = idx; pager.scrollToPage(idx) }
    }
    var pull by remember { mutableFloatStateOf(0f) }
    val nsc = remember {
        object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
            override fun onPostScroll(consumed: androidx.compose.ui.geometry.Offset, available: androidx.compose.ui.geometry.Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): androidx.compose.ui.geometry.Offset {
                if (pager.currentPage == 0 && available.y > 0) pull += available.y else if (available.y < 0) pull = 0f
                return androidx.compose.ui.geometry.Offset.Zero
            }
            override suspend fun onPostFling(consumed: androidx.compose.ui.unit.Velocity, available: androidx.compose.ui.unit.Velocity): androidx.compose.ui.unit.Velocity {
                if (pull > 160f) { seed = System.currentTimeMillis().toString(); queueOwned = false; refreshN++ }
                pull = 0f
                return androidx.compose.ui.unit.Velocity.Zero
            }
        }
    }
    LaunchedEffect(pager.interactionSource) { pager.interactionSource.interactions.collect { if (it is androidx.compose.foundation.interaction.DragInteraction.Start) userMoved = true } }
    LaunchedEffect(meta?.id) { meta?.let { m -> Played.mark(Track(m.id, m.title.toString(), m.artists.joinToString { it.name }, null, 0, null, null)) } }
    var genSeen by remember { mutableIntStateOf(0) }
    LaunchedEffect(pager.settledPage, pc != null, feedGen, active) {
        if (pc == null || !active || PartyState.active) return@LaunchedEffect   // inside a room only the room decides what plays
        if (PlayGate.userPaused) return@LaunchedEffect   // the listener paused: the feed does not start it again by itself
        if (feedGen != genSeen) { genSeen = feedGen; lastDriven = -1; queueOwned = false; if (pager.settledPage != 0) { pager.scrollToPage(0); return@LaunchedEffect } }
        val cur = tracks[pager.settledPage.coerceAtMost(tracks.size - 1)]
        Played.mark(cur)
        if (meta?.id == cur.id) { lastDriven = pager.settledPage; return@LaunchedEffect }
        if (lastDriven == pager.settledPage) return@LaunchedEffect
        // opening the tab never replaces what is already playing; only a swipe or a refresh does
        if (!userMoved && refreshN == 0 && pc.player.mediaItemCount > 0) { lastDriven = pager.settledPage; return@LaunchedEffect }
        lastDriven = pager.settledPage
        if (queueOwned && pager.settledPage < pc.player.mediaItemCount && pc.player.getMediaItemAt(pager.settledPage).mediaId == cur.id) pc.player.seekTo(pager.settledPage, 0L).also { pc.player.play() }
        else { playTracks(pc, tracks, pager.settledPage, "Music"); queueOwned = true }
    }
    // if a song does not start, nudge it once, then move on to the next one
    LaunchedEffect(meta?.id, pc) {
        val p = pc?.player ?: return@LaunchedEffect
        if (meta == null) return@LaunchedEffect
        var waited = 0
        while (waited < 16_000) {
            delay(500); waited += 500
            if (p.isPlaying || !p.playWhenReady) return@LaunchedEffect
            if (waited == 8_000) { try { p.prepare(); p.play() } catch (_: Exception) { } }
        }
        // a slow connection that is still buffering is not a dead song: only skip when the player has really given up
        if (!p.isPlaying && p.playWhenReady && !PlayGate.userPaused && p.playbackState != androidx.media3.common.Player.STATE_BUFFERING && p.hasNextMediaItem()) { try { p.seekToNext(); p.play() } catch (_: Exception) { } }
    }
    val hooked = remember { HashSet<String>() }
    LaunchedEffect(pager.settledPage, meta?.id, hookPref.value, active) {
        if (!hookPref.value || !active) return@LaunchedEffect
        val cur = tracks.getOrNull(pager.settledPage) ?: return@LaunchedEffect
        val p = pc?.player ?: return@LaunchedEffect
        if (meta?.id != cur.id) return@LaunchedEffect
        var tries = 0
        while (p.duration <= 0 && tries < 20) { delay(250); tries++ }
        val dur = p.duration
        var start = 0L
        if (dur > 75_000 && hooked.add(cur.id)) { start = (dur * 0.30).toLong().coerceAtMost(dur - 40_000); p.seekTo(start) }
        else if (dur > 75_000) start = (dur * 0.30).toLong().coerceAtMost(dur - 40_000)
        if (dur <= 75_000) return@LaunchedEffect
        // play only the hook (about 25 s), then move to the next song
        while (true) {
            delay(500)
            if (meta?.id != cur.id) return@LaunchedEffect
            if (p.isPlaying && p.currentPosition >= start + 25_000 && pager.settledPage < tracks.size - 1) { userMoved = true; pager.animateScrollToPage(pager.settledPage + 1); return@LaunchedEffect }
        }
    }
    val sheetHaze = rememberHazeState()
    Box(Modifier.fillMaxSize()) {
        VerticalPager(pager, Modifier.fillMaxSize().hazeSource(sheetHaze).then(if ((showFx || showOpts)) Modifier.blur(20.dp) else Modifier).nestedScroll(nsc), userScrollEnabled = true, beyondViewportPageCount = Perf.prefetchPages, key = { tracks[it].id },
            // reel feel: a light flick or a short drag (about a fifth of the screen) moves to the next song and snaps quickly; the default needed half a screen
            flingBehavior = androidx.compose.foundation.pager.PagerDefaults.flingBehavior(state = pager, pagerSnapDistance = androidx.compose.foundation.pager.PagerSnapDistance.atMost(1), snapPositionalThreshold = 0.18f, snapAnimationSpec = androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = 900f))) { page ->
            val t = tracks[page]
            var tint by remember(t.id) { mutableStateOf(Color(0xFF7A1B3A)) }
            var liked by remember(t.id) { mutableStateOf(S.b("liked_${t.id}")) }
            LaunchedEffect(t.id) { val r = isLiked(t.id); if (r != null && r != liked) { liked = r; S.put("liked_${t.id}", r) } }
            val toggleLike: () -> Unit = {
                val want = !liked
                liked = want; S.put("liked_${t.id}", want)
                scope.launch {
                    val ok = if (want) likeTrack(t.id) else unlikeTrack(t.id)
                    if (!ok) { liked = !want; S.put("liked_${t.id}", !want); android.widget.Toast.makeText(ctx, "Could not save. Try again.", android.widget.Toast.LENGTH_SHORT).show() }
                }
            }
            LaunchedEffect(t.cover) {
                val u = t.cover ?: return@LaunchedEffect
                try {
                    // decode + palette off the frame thread: on the feed this ran for every card and made taps feel late
                    val c = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                        val bmp = ctx.imageLoader.execute(ImageRequest.Builder(ctx).data(u).allowHardware(false).build()).image?.toBitmap() ?: return@withContext null
                        val p = Palette.from(bmp).generate(); p.getDarkVibrantColor(p.getDarkMutedColor(0xFF7A1B3A.toInt()))
                    } ?: return@LaunchedEffect
                    tint = Color(c)
                } catch (e: Exception) { }
            }
            val bg by animateColorAsState(tint, tween(500), label = "fb")
            if (active && pager.settledPage == page) { androidx.compose.runtime.SideEffect { MiniTint.c = tint }; androidx.compose.runtime.DisposableEffect(Unit) { onDispose { if (MiniTint.c == tint) MiniTint.c = Color.Transparent } } }
            var diag by remember(t.id) { mutableStateOf("") }
            var pos by remember(t.id) { mutableLongStateOf(0L) }
            LaunchedEffect(page, meta?.id) { while (true) { pos = if (meta?.id == t.id) (pc?.player?.currentPosition ?: 0L) else 0L; delay(250) } }
            var lyricStyle by remember { mutableIntStateOf(S.f("lyric_style", 0f).toInt()) }
            val coverBg = boolPref("player_cover_bg", false)
            var showPlain by remember(t.id) { mutableStateOf(false) }
            var lyrics by remember(t.id) { mutableStateOf<List<LyricLine>>(emptyList()) }
            LaunchedEffect(t.id) { lyrics = fetchLyrics(ctx, t.id, t.title, t.artist, t.dur, t.album) }
            LaunchedEffect(diag) { if (diag.startsWith("playing via")) { delay(5000); diag = "" } }
            var burst by remember(t.id) { mutableIntStateOf(0) }
            var flash by remember(t.id) { mutableIntStateOf(0) }
            var flashN by remember(t.id) { mutableIntStateOf(0) }
            LaunchedEffect(flashN) { if (flashN > 0) { delay(700); flash = 0 } }
            val hs by animateFloatAsState(if (burst > 0) 1f else 0f, tween(350), label = "h")
            LaunchedEffect(burst) { if (burst > 0) { delay(700); burst = 0 } }
            // tablets and phones in landscape: art on one side, details and controls on the other, nothing overlapping
            val lcfg = androidx.compose.ui.platform.LocalConfiguration.current
            val twoPane = false   // Ayush: the tablet shows the same vertical player as the phone (art on top, details below), not side by side
            val wideTwo = lcfg.screenWidthDp >= Breakpoints.MEDIUM && lcfg.screenWidthDp * 100 > lcfg.screenHeightDp * 115   // Ayush 12:15: tablet landscape = art left (small), lyrics right, like/share + seekbar under the art
            val wideCol = lcfg.screenWidthDp >= Breakpoints.MEDIUM
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(bg, bg.copy(alpha = 0.55f).compositeOver(W.Base), W.Base))).background(Brush.radialGradient(listOf(bg.copy(alpha = 0.5f), Color.Transparent), center = androidx.compose.ui.geometry.Offset(100f, 300f), radius = 900f)).background(Brush.radialGradient(listOf(bg.copy(alpha = 0.4f), Color.Transparent), center = androidx.compose.ui.geometry.Offset(900f, 1500f), radius = 1100f))   // same soft colour wash as the big player
                .pointerInput(t.id) { detectTapGestures(
                    onTap = { pc?.player?.let { p -> if (p.isPlaying) p.pause() else p.play() }; flash = 1; flashN++ },
                    onDoubleTap = { o ->
                        val p = pc?.player
                        val dt = S.s("beh_dtap", "like")   // Settings > Gestures: what a double tap does in the Music tab
                        if (dt == "seek" && o.x < size.width * 0.33f) { p?.seekTo((p.currentPosition - 10000).coerceAtLeast(0)); flash = 2; flashN++ }
                        else if (dt == "seek" && o.x > size.width * 0.67f) { p?.seekTo(p.currentPosition + 10000); flash = 3; flashN++ }
                        else if (dt != "off") { if (!liked) toggleLike(); burst++ }
                    }) }) {
                if (glowPref.value && page == pager.settledPage && active && playing) ReelGlow(bg)
                if (videoOn) {
                    // Keep real cover art behind the surface until the first video frame, including failures.
                    AsyncImage(hiRes(t.cover), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x66000000), 1f to Color(0xCC000000))))
                    if (page == pager.settledPage && active && !wideTwo) StreamVideo(t.id, pc, Modifier.fillMaxSize()) { diag = it }
                    if (glowPref.value && page == pager.settledPage && active && playing) ReelGlow(bg, 0.55f)
                    run {
                        val synced = if (lyricsPref.value) lyrics.filter { it.t >= 0 } else emptyList()
                        val ci = synced.indexOfLast { it.t <= pos - LyricOff.ms }
                        if (synced.isNotEmpty() && ci >= 0) { Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(420.dp).background(Brush.verticalGradient(0f to Color.Transparent, 1f to Color(0x99000000)))); 
if (synced.isNotEmpty() && ci >= 0) LyricsView(synced, ci, pos, lyricStyle, Modifier.align(Alignment.TopStart).statusBarsPadding().padding(start = 16.dp, end = 90.dp, top = 64.dp).fillMaxWidth(0.7f).clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) { lyricStyle = (lyricStyle + 1) % LYRIC_STYLES.size; S.put("lyric_style", lyricStyle.toFloat()) }) }
                    }
                } else {
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        val heroH = (maxHeight - 392.dp).coerceIn(300.dp, maxWidth)
                        val side = (maxWidth - 64.dp).coerceAtMost(maxHeight - (if (wideCol) 470.dp else 520.dp)).coerceAtLeast(200.dp)
                        var art by remember(t.id) { mutableStateOf(t.cover) }
                        LaunchedEffect(t.id) { art = squareArt(t) ?: t.cover }
                        // backdrop: full cover image only when the Display toggle is on, dimmed for readability;
                        // off = pure cover-colour gradient (Ayush 5:43)
                        if (coverBg.value && !Reduce.on) {
                            AsyncImage(hiRes(art), null, Modifier.fillMaxSize().graphicsLayer { alpha = 0.5f }, contentScale = ContentScale.Crop)
                            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x33000000), 1f to Color(0xB3000000))))
                        }
                        if (wideTwo) { } else if (twoPane) {
                            val artSide = (maxHeight - 150.dp).coerceIn(200.dp, maxWidth * 0.44f)
                            Box(Modifier.align(Alignment.CenterStart).padding(start = 40.dp, top = 24.dp).size(artSide).shadow(24.dp, RoundedCornerShape(22.dp), clip = false, ambientColor = Color.Black, spotColor = Color.Black).clip(RoundedCornerShape(22.dp)).background(Color(0xFF181818))) {
                                AsyncImage(hiRes(art), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            }
                        } else                         Column(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 64.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.size(side).shadow(24.dp, RoundedCornerShape(22.dp), clip = false, ambientColor = Color.Black, spotColor = Color.Black).clip(RoundedCornerShape(22.dp)).background(Color(0xFF181818))) {
                                AsyncImage(hiRes(art), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            }
                            // lyric strip under the art: clipped and capped so it can never paint over the title (Ayush 5:43 overlap bug)
                            Box(Modifier.fillMaxWidth().padding(top = 14.dp).heightIn(min = 56.dp, max = 84.dp).clipToBounds()) {
                                val synced = if (lyricsPref.value) lyrics.filter { it.t >= 0 } else emptyList()
                                val ci = synced.indexOfLast { it.t <= pos - LyricOff.ms }
                            if (synced.isNotEmpty() && ci >= 0) LyricsView(synced, ci, pos, lyricStyle, Modifier.align(Alignment.CenterStart).padding(horizontal = 28.dp).clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) { lyricStyle = (lyricStyle + 1) % LYRIC_STYLES.size; S.put("lyric_style", lyricStyle.toFloat()) })
                            else if (lyricsPref.value && lyrics.none { it.t >= 0 } && lyrics.isNotEmpty()) Text("Lyrics", Modifier.align(Alignment.CenterStart).padding(start = 28.dp).clip(RoundedCornerShape(50)).background(Color(0x55000000)).border(1.dp, Color(0x66FFFFFF), RoundedCornerShape(50)).clickable { showPlain = true }.padding(horizontal = 20.dp, vertical = 9.dp), style = ts(15, FontWeight.SemiBold))
                            }
                        }
                    }
                }
                if (showPlain) androidx.compose.ui.window.Dialog(onDismissRequest = { showPlain = false }, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
                    Box(Modifier.fillMaxSize().background(W.Base).statusBarsPadding()) {
                        androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 80.dp, bottom = 60.dp)) {
                            item { Text(t.title, style = ts(22, FontWeight.Bold)); Text(t.artist, Modifier.padding(bottom = 18.dp), style = ts(15, color = Color(0xB3FFFFFF))) }
                            items(lyrics.size) { i -> Text(lyrics[i].text, Modifier.padding(vertical = 5.dp), style = ts(19, FontWeight.Medium)) }
                        }
                        Icon(painterResource(R.drawable.wi_close), "Close", Modifier.padding(20.dp).size(28.dp).clickable { showPlain = false }, tint = Color.White)
                    }
                }
                if (flash == 1) Box(Modifier.align(Alignment.Center).size(84.dp).clip(CircleShape).background(Color(0x88000000)), contentAlignment = Alignment.Center) { Icon(painterResource(if (playing) R.drawable.wavy_play else R.drawable.wavy_pause), null, Modifier.size(46.dp), tint = Color.White) }
                if (flash > 1) Text(when (flash) { 2 -> "-10s"; else -> "+10s" }, Modifier.align(when (flash) { 2 -> Alignment.CenterStart; 3 -> Alignment.CenterEnd; else -> Alignment.Center }).padding(horizontal = 40.dp).clip(RoundedCornerShape(50)).background(Color(0x88000000)).padding(horizontal = 18.dp, vertical = 10.dp), style = ts(18, FontWeight.SemiBold))
                if (hs > 0.01f) Icon(painterResource(R.drawable.wi_heart_filled), null, Modifier.align(Alignment.Center).size((60 + 80 * hs).dp), tint = W.Pink.copy(alpha = hs))
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x55000000), 0.2f to Color.Transparent, 0.62f to Color.Transparent, 1f to Color(0xDD000000))))
                Row(Modifier.align(Alignment.TopStart).fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 12.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.clip(RoundedCornerShape(50)).clickable { showLang = true }.semantics { contentDescription = "wavy-language-chip" }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        val nowLang = remember(pager.currentPage, tracks.size) { tracks.getOrNull(pager.currentPage)?.let { LangGuard.lang(it) }?.replaceFirstChar { c -> c.uppercase() } }
                        Text(nowLang ?: (if (langs.isEmpty()) "For You" else langs.joinToString(" + ")), style = ts(18, FontWeight.SemiBold), maxLines = 1)
                        Icon(painterResource(R.drawable.wi_down), null, Modifier.size(22.dp), tint = Color.White)
                    }
                    Spacer(Modifier.weight(1f))
                    if (reloading) androidx.compose.material3.CircularProgressIndicator(Modifier.padding(8.dp).size(24.dp), color = W.Pink, strokeWidth = 2.dp) else Icon(painterResource(R.drawable.refresh), null, Modifier.clickable(enabled = !reloading) { FeedRot.next(); seed = System.currentTimeMillis().toString(); queueOwned = false; userMoved = true; first = null; refreshN++ }.padding(8.dp).size(24.dp), tint = if (reloading) W.Pink else Color.White)
                    Icon(painterResource(R.drawable.wi_search), null, Modifier.clickable { onSearch() }.padding(8.dp).size(24.dp), tint = Color.White)
                    Icon(painterResource(R.drawable.wi_more), null, Modifier.clickable { showFx = true }.padding(8.dp).size(24.dp), tint = Color.White)
                }
                if (reloading) androidx.compose.material3.LinearProgressIndicator(Modifier.align(Alignment.TopCenter).fillMaxWidth().statusBarsPadding().height(2.dp), color = W.Pink, trackColor = Color.Transparent)
                if (wideTwo) {
                    val artSide = (lcfg.screenHeightDp - 56 - 56 - 28).coerceIn(210, 600).dp
                    val synced2 = if (lyricsPref.value) lyrics.filter { it.t >= 0 } else emptyList()
                    val ci2 = synced2.indexOfLast { it.t <= pos - LyricOff.ms }
                    var art2 by remember(t.id) { mutableStateOf(t.cover) }
                    LaunchedEffect(t.id) { art2 = squareArt(t) ?: t.cover }
                    val dur2 = ((if (meta?.id == t.id) pc?.player?.duration?.takeIf { it > 0 } else null) ?: (t.dur * 1000L)).coerceAtLeast(1)
                    fun mm(ms: Long): String { val x = (ms / 1000).coerceAtLeast(0); return "%d:%02d".format(x / 60, x % 60) }
                    Row(Modifier.align(Alignment.Center).fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(start = 32.dp, end = 40.dp, top = 56.dp, bottom = 56.dp), horizontalArrangement = Arrangement.Start, verticalAlignment = Alignment.CenterVertically) {
                        val vidHere = videoOn && page == pager.settledPage && active
                        val boxW = if (vidHere) minOf(artSide * 1.6f, (lcfg.screenWidthDp * 0.56f).dp) else artSide
                        Box(Modifier.width(boxW).height(artSide).shadow(24.dp, RoundedCornerShape(22.dp), clip = false, ambientColor = Color.Black, spotColor = Color.Black).clip(RoundedCornerShape(22.dp)).background(Color(0xFF181818))) {
                            AsyncImage(hiRes(art2), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            // tablet landscape: the music video plays inside the art frame, not behind it where the frame hid it
                            if (vidHere) StreamVideo(t.id, pc, Modifier.fillMaxSize()) { diag = it }
                        }
                        Spacer(Modifier.width(56.dp))
                        Column(Modifier.weight(1f).height(artSide), verticalArrangement = Arrangement.Center) {
                        if (synced2.isNotEmpty() && ci2 >= 0) {
                            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.CenterStart) {
                                LyricsView(synced2, ci2, pos, lyricStyle, Modifier.clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) { lyricStyle = (lyricStyle + 1) % LYRIC_STYLES.size; S.put("lyric_style", lyricStyle.toFloat()) })
                            }
                        } else if (lyricsPref.value && lyrics.isNotEmpty()) {
                            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.CenterStart) {
                                Text("Lyrics", Modifier.clip(RoundedCornerShape(50)).background(Color(0x55000000)).border(1.dp, Color(0x66FFFFFF), RoundedCornerShape(50)).clickable { showPlain = true }.padding(horizontal = 20.dp, vertical = 9.dp), style = ts(15, FontWeight.SemiBold))
                            }
                        }
                            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(t.title, style = ts(30, FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(t.artist, Modifier.weight(1f, fill = false), style = ts(18, color = Color(0xDDFFFFFF)), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Spacer(Modifier.width(8.dp)); FollowButton(t.artistId, t.artist)
                                    }
                                }
                                @Composable fun Act2(icon: Int, tint: Color = Color.White, on: () -> Unit) = Box(Modifier.padding(start = 10.dp).size(54.dp).clip(CircleShape).background(Color(0x22FFFFFF)).liquidPress().clickable { on() }, contentAlignment = Alignment.Center) { Icon(painterResource(icon), null, Modifier.size(28.dp), tint = tint) }
                                Act2(if (liked) R.drawable.wi_heart_filled else R.drawable.wi_heart, if (liked) W.Pink else Color.White) { toggleLike() }
                                Act2(R.drawable.wi_share) { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "${t.title} - ${t.artist}\nhttps://music.youtube.com/watch?v=${t.id}"), "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                            }
                            Spacer(Modifier.height(14.dp))
                            Column(Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
                            WavySeek((pos.toFloat() / dur2).coerceIn(0f, 1f), playing && meta?.id == t.id, androidx.compose.ui.graphics.lerp(bg, Color.White, 0.82f), onSeekTo = { f -> pc?.seekTo((f * dur2).toLong()) }, modifier = Modifier.fillMaxWidth())
                            Row(Modifier.fillMaxWidth()) { Text(mm(if (dur2 > 1) pos.coerceAtMost(dur2) else pos), style = ts(12, color = Color(0xCCFFFFFF))); Spacer(Modifier.weight(1f)); Text(mm(dur2), style = ts(12, color = Color(0xCCFFFFFF))) }
                            }
                        }
                    }
                }
                if (!wideTwo) Column((if (twoPane) Modifier.align(Alignment.CenterEnd).fillMaxWidth(0.46f).navigationBarsPadding().padding(end = 40.dp, top = 40.dp, bottom = 24.dp) else (if (wideCol) Modifier.align(Alignment.BottomCenter).widthIn(max = 640.dp) else Modifier.align(Alignment.BottomStart)).fillMaxWidth().navigationBarsPadding().padding(start = 24.dp, end = 24.dp, bottom = 84.dp))) {
                    Text(t.title, style = ts(26, FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(t.artist, Modifier.weight(1f, fill = false), style = ts(17, color = Color(0xDDFFFFFF)), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.width(12.dp))
                        FollowButton(t.artistId, t.artist)
                    }
                    Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        @Composable fun Act(icon: Int, tint: Color = Color.White, on: () -> Unit) = Box(Modifier.size(44.dp).clip(CircleShape).background(Color(0x22FFFFFF)).liquidPress().clickable { on() }, contentAlignment = Alignment.Center) { Icon(painterResource(icon), null, Modifier.size(24.dp), tint = tint) }
                        Act(if (liked) R.drawable.wi_heart_filled else R.drawable.wi_heart, if (liked) W.Pink else Color.White) { toggleLike() }
                        Act(R.drawable.wi_share) { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "${t.title} - ${t.artist}\nhttps://music.youtube.com/watch?v=${t.id}"), "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    }
                    Spacer(Modifier.height(10.dp))
                    val dur = ((if (meta?.id == t.id) pc?.player?.duration?.takeIf { it > 0 } else null) ?: (t.dur * 1000L)).coerceAtLeast(1)
                    WavySeek((pos.toFloat() / dur).coerceIn(0f, 1f), playing && meta?.id == t.id, androidx.compose.ui.graphics.lerp(bg, Color.White, 0.82f), onSeekTo = { f -> pc?.seekTo((f * dur).toLong()) })
                    fun mmss(ms: Long): String { val s = (ms / 1000).coerceAtLeast(0); return "%d:%02d".format(s / 60, s % 60) }
                    Row(Modifier.fillMaxWidth()) { Text(mmss(if (dur > 1) pos.coerceAtMost(dur) else pos), style = tn(ts(12, color = Color(0xCCFFFFFF)))); Spacer(Modifier.weight(1f)); Text(mmss(dur), style = tn(ts(12, color = Color(0xCCFFFFFF)))) }
                    // no transport row in the reel: Ayush Dec 4 - "music section se ye hatana hai, 324 ke pehle ke build me ye nahi tha". Tap the art to pause, swipe for next/previous.
                    if (twoPane) {
                            Box(Modifier.fillMaxWidth().padding(top = 18.dp).heightIn(min = 64.dp, max = 140.dp)) {
                                val synced = if (lyricsPref.value) lyrics.filter { it.t >= 0 } else emptyList()
                                val ci = synced.indexOfLast { it.t <= pos - LyricOff.ms }
                            if (synced.isNotEmpty() && ci >= 0) LyricsView(synced, ci, pos, lyricStyle, Modifier.align(Alignment.CenterStart).padding(horizontal = 0.dp).clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) { lyricStyle = (lyricStyle + 1) % LYRIC_STYLES.size; S.put("lyric_style", lyricStyle.toFloat()) })
                            else if (lyricsPref.value && lyrics.none { it.t >= 0 } && lyrics.isNotEmpty()) Text("Lyrics", Modifier.align(Alignment.CenterStart).padding(start = 0.dp).clip(RoundedCornerShape(50)).background(Color(0x55000000)).border(1.dp, Color(0x66FFFFFF), RoundedCornerShape(50)).clickable { showPlain = true }.padding(horizontal = 20.dp, vertical = 9.dp), style = ts(15, FontWeight.SemiBold))
                            }
                    }
                }
            }
        }
        note?.let { n -> Text(n, Modifier.align(Alignment.TopCenter).zIndex(9f).statusBarsPadding().padding(top = 64.dp).clip(RoundedCornerShape(50)).background(Color(0xE614080F)).padding(horizontal = 16.dp, vertical = 7.dp), style = ts(13, FontWeight.Medium)) }
        if (reloading) Text("Updating songs...", Modifier.align(Alignment.TopCenter).zIndex(9f).statusBarsPadding().padding(top = 64.dp).clip(RoundedCornerShape(50)).background(Color(0xE614080F)).padding(horizontal = 16.dp, vertical = 7.dp), style = ts(13, FontWeight.Medium))
        var cutOpen by remember { mutableStateOf(false) }
        if (cutOpen) { val ct0 = tracks.getOrNull(pager.currentPage); if (ct0 != null) RingtoneCutter(ct0, pc) { cutOpen = false } }
        run {
            val bufState by (pc?.playbackState ?: remember { MutableStateFlow(0) }).collectAsState()
            if (bufState == androidx.media3.common.Player.STATE_BUFFERING && meta != null && !playing)
                androidx.compose.material3.CircularProgressIndicator(Modifier.align(Alignment.Center).size(38.dp), color = Color.White.copy(alpha = 0.85f), strokeWidth = 3.dp)
        }
        if (showLang) CompositionLocalProvider(LocalSheetHaze provides sheetHaze) {
            // The sheet has to be anchored to the window, not to the page box: in landscape the page box is shorter
            // than the screen and the sheet drew at the top of it, clipped and with its second row of chips cut off
            // (pre-flight 1280x588 and 1280x800, 16 Dec). A full-screen box of its own fixes the anchor at every size.
            Box(Modifier.fillMaxSize()) {
            val counts = rememberVettedLanguageCounts()
            // the same list the picker offers, not just the languages whose pools had already answered: the sheet used
            // to filter on `count >= MIN_GOOD`, so while the pools were still being measured it showed five of sixteen
            // (pre-flight, 16 Dec)
            val titles = offeredLanguages(counts)
            Box(Modifier.fillMaxSize().background(Color(0x99000000)).clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) { showLang = false })
            val sdL = rememberSheetDrag { showLang = false }
            // The panel stops above the nav pill and scrolls inside itself: the sheet sits on the page layer, so a
            // panel anchored to the screen bottom drew its last rows behind the floating pill (pre-flight, 16 Dec), and
            // the full language list is taller than the space a short screen leaves.
            // the bottom pill is only there on a phone: on a wide screen the rail is at the side, so the panel may use
            // the height that padding was reserving
            val langCfg = androidx.compose.ui.platform.LocalConfiguration.current
            val langRail = Breakpoints.rail(langCfg.screenWidthDp, langCfg.screenHeightDp)
            val sheetRoom = (langCfg.screenHeightDp.dp * 0.62f)
            Column(Modifier.align(Alignment.BottomCenter).then(sdL.mod).padding(start = 12.dp, end = 12.dp, bottom = if (langRail) 20.dp else 106.dp).widthIn(max = 560.dp).fillMaxWidth().heightIn(max = sheetRoom).glassPanel(RoundedCornerShape(24.dp)).semantics { contentDescription = "wavy-lang-sheet" }) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 18.dp)) {
                Box(Modifier.fillMaxWidth().height(28.dp).pointerInput(Unit) { detectVerticalDragGestures { _, d -> if (d > 10f) showLang = false } }, contentAlignment = Alignment.Center) { Box(Modifier.size(width = 40.dp, height = 4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x55FFFFFF)).semantics { contentDescription = "wavy-sheet-handle" }) }
                Text("What do you want to hear?", style = ts(18, FontWeight.SemiBold))
                Text("Pick one or more. The feed follows them.", Modifier.padding(top = 4.dp, bottom = 14.dp), style = ts(13, color = Color(0xFFB9B2C4)))
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    @Composable fun Chip(label: String, on: Boolean, click: () -> Unit) = Text(label, Modifier.then(if (on) Modifier.clip(RoundedCornerShape(50)).background(W.Pink) else Modifier.glass(RoundedCornerShape(50), 0.8f).lens()).clickable { click() }.padding(horizontal = 18.dp, vertical = 10.dp), style = ts(15, FontWeight.Medium))
                    Chip("Mixed", langs == listOf("any")) { Builder.setLangs(setOf("any")); showLang = false }
                    titles.forEach { (code, label) -> val key = LangGuard.canonical(code); val on = key in langs
                        Chip(label, on) {
                            Builder.setLangs((if (on) langs.filterNot { it == key } else langs.filterNot { it == "any" } + key).toSet())
                        } }
                }
                }
            }
            }
        }
        if (showOpts && pc != null) CompositionLocalProvider(LocalSheetHaze provides sheetHaze) { PlayerOptions(pc, onBoost = {}, onEq = { showOpts = false; showEq = true }, onClose = { showOpts = false }) }
        if (showEq && pc != null) EqualizerPage(pc) { showEq = false }
        if (showFx) CompositionLocalProvider(LocalSheetHaze provides sheetHaze) {
            Box(Modifier.fillMaxSize().background(Color(0x66000000)).pointerInput(Unit) { detectVerticalDragGestures { _, d -> if (d > 10f) showFx = false } }.clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) { showFx = false })
            BoxWithConstraints(Modifier.align(Alignment.BottomCenter).padding(start = 8.dp, end = 8.dp, bottom = 96.dp)) {
            val fxScroll = rememberScrollState()
            val fxDrag = remember { androidx.compose.animation.core.Animatable(0f) }
            val fxScope = rememberCoroutineScope()
            val eat = remember { object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
                override fun onPreScroll(available: androidx.compose.ui.geometry.Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): androidx.compose.ui.geometry.Offset {
                    val dy = available.y
                    if (dy < 0f && fxDrag.value > 0f) { val n = (fxDrag.value + dy).coerceAtLeast(0f); val used = n - fxDrag.value; fxScope.launch { fxDrag.snapTo(n) }; return androidx.compose.ui.geometry.Offset(0f, used) }
                    return androidx.compose.ui.geometry.Offset.Zero
                }
                override fun onPostScroll(consumed: androidx.compose.ui.geometry.Offset, available: androidx.compose.ui.geometry.Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): androidx.compose.ui.geometry.Offset {
                    if (available.y > 0f && source == androidx.compose.ui.input.nestedscroll.NestedScrollSource.UserInput) fxScope.launch { fxDrag.snapTo(fxDrag.value + available.y) }
                    return available
                }
                override suspend fun onPreFling(available: androidx.compose.ui.unit.Velocity): androidx.compose.ui.unit.Velocity {
                    if (fxDrag.value <= 0f) return androidx.compose.ui.unit.Velocity.Zero
                    if (available.y > 1400f || fxDrag.value > 260f) { fxDrag.animateTo(2400f, androidx.compose.animation.core.tween(160)); showFx = false }
                    else fxDrag.animateTo(0f, androidx.compose.animation.core.spring(stiffness = 600f))
                    return available
                }
                override suspend fun onPostFling(consumed: androidx.compose.ui.unit.Velocity, available: androidx.compose.ui.unit.Velocity): androidx.compose.ui.unit.Velocity = available
            } }
            Column(Modifier.fillMaxWidth().heightIn(max = maxHeight * 0.80f).offset { androidx.compose.ui.unit.IntOffset(0, fxDrag.value.toInt()) }.glassPanel(RoundedCornerShape(26.dp))
                .nestedScroll(eat)
                .verticalScroll(fxScroll).padding(top = 14.dp, bottom = 20.dp)) {
                Box(Modifier.fillMaxWidth().height(30.dp).pointerInput(Unit) { detectVerticalDragGestures(onDragEnd = { fxScope.launch { if (fxDrag.value > 200f) { fxDrag.animateTo(2400f, androidx.compose.animation.core.tween(160)); showFx = false } else fxDrag.animateTo(0f) } }) { _, d -> fxScope.launch { fxDrag.snapTo((fxDrag.value + d).coerceAtLeast(0f)) } } }, contentAlignment = Alignment.Center) { Box(Modifier.size(width = 40.dp, height = 4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x55FFFFFF))) }
                Text("Music features", Modifier.padding(horizontal = 24.dp, vertical = 8.dp), style = ts(18, FontWeight.SemiBold))
                SToggle("Video player", "Play the music video behind the song. Off shows the cover.", videoPref)
                VideoQualityRow()
                SToggle("Lyrics", "Show synced lyrics on the cover when a song has them.", lyricsPref)
                SToggle("Ambient light", "Soft moving colour glow that follows the song. Works with the video and with the cover.", glowPref)
                SToggle("Hook only", "Play about 25 seconds of each song, then move to the next.", hookPref)
                SToggle("Full glass blur", "Background-adaptive blur on the bar, mini player and player controls. Falls back if frames are slow.", GlassBlur.state)
                SToggle("Reduce effects", "Turns off the drifting background, the moving wave and other moving effects. Blur stays on. Smoother on slower phones.", Reduce.state)
                val cur = meta
                if (cur != null) {
                    @Composable fun Row2(title: String, sub: String, on: () -> Unit) = Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp).glass(RoundedCornerShape(16.dp), 0.8f).clickable { on() }.padding(horizontal = 16.dp, vertical = 12.dp)) { Text(title, style = ts(17, FontWeight.Medium)); Text(sub, style = ts(13, color = Color(0xFFB9B2C4))) }
                    Row2("Copy link", "Copy the link of this song.") {
                        (ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("song", "https://music.youtube.com/watch?v=${cur.id}")); showFx = false
                    }
                    val ct = tracks.getOrNull(pager.settledPage)
                    if (ct != null) {
                        Text("This song", Modifier.padding(horizontal = 24.dp, vertical = 8.dp), style = ts(14, FontWeight.SemiBold, W.Pink))
                        Row2("Add to favourites", "Save it to your liked songs.") { scope.launch { Toast.makeText(ctx, if (likeTrack(ct.id)) "Added to Favourites" else "Could not add. Try again.", Toast.LENGTH_SHORT).show() } }
                        Row2("Play next", "Plays right after this song.") { pc?.playNext(ct.toMeta().toMediaItem()); Toast.makeText(ctx, "Playing next", Toast.LENGTH_SHORT).show() }
                        Row2("Ringtone cutter", "Trim the song and save it as a ringtone.") { cutOpen = true; showFx = false }
                        Row2("Add to queue", "Adds it to the end of the queue.") { pc?.addToQueue(ct.toMeta().toMediaItem()); Toast.makeText(ctx, "Added to queue", Toast.LENGTH_SHORT).show() }
                        var plDlg by remember { mutableStateOf(false) }
                        Row2("Add to playlist", "Pick one of your playlists, or make a new one.") { plDlg = true }
                        if (plDlg) AddToPlaylistDialog(ct.id) { plDlg = false }
                        var sleepMin by remember { mutableIntStateOf(SleepTimer.chosen) }
                        Row2("Sleep timer", if (sleepMin == 0) "Off. Tap to pause the music after 15, 30 or 60 minutes." else "Set for $sleepMin min from when you picked it. Tap to change.") {
                            sleepMin = when (sleepMin) { 0 -> 15; 15 -> 30; 30 -> 60; else -> 0 }
                            SleepTimer.set(pc, sleepMin)
                        }
                    }
                    if (pc != null) Row2("Player options", "Equalizer, tempo and pitch, download and more for this song.") { showFx = false; showOpts = true }
                }
            }
            }
        }
    }
}
/** Double-tapping the Music item in the nav bar bumps this; the feed refreshes. */
object MusicRefresh { var n by androidx.compose.runtime.mutableIntStateOf(0) }

object SleepTimer {
    /** Uses the player service's own sleep timer, so it survives this screen closing and fades the music out. */
    var chosen = 0
    fun set(pc: com.wavy.music.playback.PlayerConnection?, min: Int) {
        chosen = min
        try { if (min <= 0) pc?.service?.sleepTimer?.clear() else pc?.service?.sleepTimer?.start(min) } catch (e: Exception) { }
    }
}

private val artCache = HashMap<String, String?>()
/** Best square artwork for a song: the album art YouTube Music has for it, not the 16:9 video frame. */
suspend fun squareArt(t: Track): String? {
    if (artCache.containsKey(t.id)) return artCache[t.id]
    val u = try { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.metrolist.innertube.YouTube.queue(listOf(t.id)).getOrNull()?.firstOrNull()?.thumbnail } } catch (e: Exception) { null }
    val good = u?.takeIf { it.contains("googleusercontent.com") || it.contains("ggpht.com") }
    artCache[t.id] = good
    return good
}

internal fun loadFeedCache(langs: String): List<Track> = try {
    val a = org.json.JSONArray(S.s("feed_cache_" + langs, "[]"))
    LangGuard.filter((0 until a.length()).map { val o = a.getJSONObject(it); Track(o.getString("i"), o.getString("t"), o.getString("a"), o.optString("c").ifBlank { null }, o.optInt("d"), o.optString("x").ifBlank { null }, o.optString("l").ifBlank { null }) })
} catch (e: Exception) { emptyList() }
private fun saveFeedCache(langs: String, l: List<Track>) { try {
    val a = org.json.JSONArray(); l.take(60).forEach { a.put(org.json.JSONObject().put("i", it.id).put("t", it.title).put("a", it.artist).put("c", it.cover ?: "").put("d", it.dur).put("x", it.artistId ?: "").put("l", it.album ?: "")) }
    S.put("feed_cache_" + langs, a.toString())
} catch (_: Exception) { } }


/** Two soft colour blobs drifting slowly. Plain gradients only, no blur, so it stays cheap on slow phones. */
@Composable
fun ReelGlow(tint: Color, strength: Float = 1f) {
    if (PerfProfile.softGfx) return
    val tr = androidx.compose.animation.core.rememberInfiniteTransition(label = "glow")
    val a by tr.animateFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(9000, easing = androidx.compose.animation.core.LinearEasing), androidx.compose.animation.core.RepeatMode.Reverse), label = "ga")
    val b by tr.animateFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(13000, easing = androidx.compose.animation.core.LinearEasing), androidx.compose.animation.core.RepeatMode.Reverse), label = "gb")
    Box(Modifier.fillMaxSize().drawBehind {
        val r = size.maxDimension * 0.55f
        val c1 = androidx.compose.ui.geometry.Offset(size.width * (0.15f + 0.7f * a), size.height * (0.25f + 0.2f * b))
        val c2 = androidx.compose.ui.geometry.Offset(size.width * (0.85f - 0.7f * b), size.height * (0.7f - 0.2f * a))
        drawCircle(Brush.radialGradient(listOf(W.Pink.copy(alpha = 0.22f * strength), Color.Transparent), c1, r), r, c1)
        drawCircle(Brush.radialGradient(listOf(tint.copy(alpha = 0.55f * strength), Color.Transparent), c2, r), r, c2)
    })
}
