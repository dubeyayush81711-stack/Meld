// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.metrolist.music.playback.PlayerConnection
import com.metrolist.music.ui.screens.USER_AGENT_DESKTOP
import com.metrolist.music.ui.screens.applyLoginLayoutFix
import com.metrolist.music.utils.BrokenLogin
import com.metrolist.spotify.Spotify
import com.metrolist.spotify.SpotifyAuth
import com.metrolist.spotify.SpotifyMapper
import com.metrolist.spotify.models.SpotifyTrack
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The second music account. The session cookie is encrypted with TokenVault (Android Keystore), stored per Wavy
 * account on this phone only, and never synced or uploaded. Short-lived access tokens are fetched from it on demand.
 */
object SpAuth {
    var connected by mutableStateOf(false); private set
    var name by mutableStateOf(""); private set
    var epoch by mutableIntStateOf(0); private set
    private var restoredFor: String? = null
    private var tokenExp = 0L
    private fun k(s: String) = "sp_" + s + "_" + Api.uid

    fun restore() {
        if (restoredFor == Api.uid) return
        restoredFor = Api.uid
        Spotify.accessToken = null; tokenExp = 0L
        if (TokenVault.dec(S.s(k("dc"), "")).isEmpty()) { connected = false; name = ""; return }
        name = S.s(k("name"), ""); connected = true; epoch++
    }

    /** A valid access token, fetched from the stored session when the last one is about to expire. */
    suspend fun ensure(): Boolean = withContext(Dispatchers.IO) {
        if (!connected) return@withContext false
        if (Spotify.accessToken != null && System.currentTimeMillis() < tokenExp - 60_000) return@withContext true
        val dc = TokenVault.dec(S.s(k("dc"), "")); if (dc.isEmpty()) return@withContext false
        val t = SpotifyAuth.fetchAccessToken(dc, TokenVault.dec(S.s(k("key"), ""))).getOrNull() ?: return@withContext false
        Spotify.accessToken = t.accessToken; tokenExp = t.accessTokenExpirationTimestampMs
        true
    }

    suspend fun onSignedIn(dc: String, key: String): Boolean = withContext(Dispatchers.IO) {
        val t = SpotifyAuth.fetchAccessToken(dc, key).getOrNull() ?: return@withContext false
        Spotify.accessToken = t.accessToken; tokenExp = t.accessTokenExpirationTimestampMs
        val me = Spotify.me().getOrNull()
        S.put(k("dc"), TokenVault.enc(dc)); S.put(k("key"), TokenVault.enc(key))
        S.put(k("name"), me?.displayName ?: me?.id ?: "")
        restoredFor = Api.uid; name = S.s(k("name"), ""); connected = true; epoch++
        true
    }

    fun signOut() {
        S.removeSettings { it.startsWith("sp_") && it.endsWith("_" + Api.uid) }
        try { CookieManager.getInstance().removeAllCookies(null); CookieManager.getInstance().flush() } catch (_: Exception) { }
        Spotify.accessToken = null; tokenExp = 0L; connected = false; name = ""; epoch++
    }

    fun cachedPlaylists(): List<SpList> = try {
        val a = JSONArray(S.s(k("pl"), "[]"))
        (0 until a.length()).map { a.getJSONObject(it) }.map { SpList(it.getString("id"), it.getString("name"), it.optString("cover").takeIf(String::isNotBlank), it.optInt("n")) }
    } catch (_: Exception) { emptyList() }

    /** Liked songs first, then every playlist on the account. Throws when the account cannot be reached. */
    suspend fun loadPlaylists(): List<SpList> {
        if (!ensure()) throw IllegalStateException("no token")
        val out = ArrayList<SpList>()
        val liked = withContext(Dispatchers.IO) { Spotify.likedSongs(limit = 1) }.getOrNull()
        out.add(SpList(LIKED, "Liked songs", null, liked?.total ?: 0))
        val pls = withContext(Dispatchers.IO) { Spotify.myPlaylists(limit = 50) }.getOrThrow()
        pls.items.filter { it.id.isNotBlank() }.forEach { out.add(SpList(it.id, it.name, SpotifyMapper.getPlaylistThumbnail(it), it.tracks?.total ?: 0)) }
        val a = JSONArray()
        out.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("cover", it.cover.orEmpty()).put("n", it.count)) }
        S.put(k("pl"), a.toString())
        return out
    }
    const val LIKED = "__liked__"
    fun syncLikes() = connected && S.b("sp_sync_likes", false)
}

data class SpList(val id: String, val name: String, val cover: String?, val count: Int)

/** Wavy hearts and Spotify liked songs stay in step (when the person turned it on): the same song is added or removed on the other side. */
object SpSync {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private fun norm(s: String) = s.lowercase().replace(Regex("\\(.*?\\)|\\[.*?]"), " ").replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    /** Fire and forget: called after a Wavy heart is added or removed. Never blocks or fails the heart itself. */
    fun liked(videoId: String, want: Boolean) {
        if (!SpAuth.syncLikes()) return
        scope.launch {
            try {
                val row = (Api.get("tracks?select=title,artist&yt_video_id=eq." + java.net.URLEncoder.encode(videoId, "UTF-8") + "&limit=1") as? JSONArray)?.optJSONObject(0) ?: return@launch
                val title = row.optString("title"); val artist = row.optString("artist")
                if (title.isBlank() || !SpAuth.ensure()) return@launch
                val found = Spotify.search("$title $artist", listOf("track"), limit = 5).getOrNull()?.tracks?.items.orEmpty()
                val tt = norm(title).split(" ").filter { it.length > 1 }.toSet()
                val best = found.firstOrNull { c ->
                    val ct = norm(c.name).split(" ").filter { it.length > 1 }.toSet()
                    val a = c.artists.any { norm(artist).contains(norm(it.name)) && norm(it.name).isNotBlank() }
                    a && tt.isNotEmpty() && tt.count { it in ct }.toDouble() / tt.size >= 0.8
                } ?: return@launch   // no sure match: leave Spotify alone rather than like the wrong song
                val uri = best.uri ?: ("spotify:track:" + best.id)
                if (want) Spotify.addToLibrary(listOf(uri)) else Spotify.removeFromLibrary(listOf(uri))
            } catch (_: Exception) { }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SpSignInPage(onDone: () -> Unit, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val scope = rememberCoroutineScope()
    val started = remember { AtomicBoolean(false) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    fun cookies(): Map<String, String> = CookieManager.getInstance().getCookie("https://open.spotify.com").orEmpty().split(";")
        .mapNotNull { c -> c.trim().split("=", limit = 2).takeIf { it.size == 2 && it[0].isNotBlank() }?.let { it[0].trim() to it[1].trim() } }.toMap()
    fun finish(view: WebView?) {
        val m = cookies(); val dc = m["sp_dc"]
        if (dc.isNullOrBlank() || !started.compareAndSet(false, true)) return
        busy = true; failed = false
        view?.stopLoading(); view?.loadUrl("about:blank")
        scope.launch {
            val ok = SpAuth.onSignedIn(dc, m["sp_key"].orEmpty())
            if (ok) onDone() else { busy = false; failed = true; started.set(false) }
        }
    }
    Column(Modifier.fillMaxSize().background(W.Bg)) {
        BackBar("Sign in with Spotify", onBack)
        if (failed) Row(Modifier.fillMaxWidth().padding(20.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Could not finish sign-in. Check your connection and try again.", Modifier.weight(1f), style = ts(14, color = W.Dim))
            Text("Try again", Modifier.clickable { failed = false; attempt++ }.padding(10.dp), style = ts(14, FontWeight.SemiBold, W.Pink))
        }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            key(attempt) {
                AndroidView(factory = { c ->
                    val cm = CookieManager.getInstance(); cm.setAcceptCookie(true); cm.removeAllCookies(null); cm.flush()
                    WebView(c).apply {
                        cm.setAcceptThirdPartyCookies(this, true)
                        settings.javaScriptEnabled = true; settings.domStorageEnabled = true; settings.databaseEnabled = true
                        settings.loadWithOverviewMode = true; settings.useWideViewPort = true
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                        settings.javaScriptCanOpenWindowsAutomatically = true
                        settings.userAgentString = USER_AGENT_DESKTOP
                        val bl = BrokenLogin.nextId("wavy")
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) {
                                applyLoginLayoutFix(bl, view)
                                if (url?.startsWith("https://open.spotify.com") == true) finish(view)
                            }
                            override fun shouldOverrideUrlLoading(view: WebView?, request: android.webkit.WebResourceRequest?): Boolean {
                                if (request?.url?.toString()?.startsWith("https://open.spotify.com") == true) { finish(view) }
                                return false
                            }
                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {}
                        }
                        loadUrl(SpotifyAuth.LOGIN_URL)
                    }
                }, modifier = Modifier.fillMaxSize())
            }
            if (busy && !failed) Column(Modifier.align(Alignment.Center).fillMaxSize().background(W.Bg), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = W.Pink)
                Text("Finishing sign-in...", Modifier.padding(top = 14.dp), style = ts(15, color = W.Dim))
            }
        }
        Text("You sign in on the official page. Wavy keeps only a session on this phone, encrypted, and never uploads it. You can disconnect any time.",
            Modifier.padding(20.dp, 10.dp, 20.dp, 26.dp), style = ts(12, color = W.Dim))
    }
}

private class SpRow(val uid: String?, val t: SpotifyTrack)

/** Songs of one linked playlist (or the Liked songs list). A song is matched to a playable version when it is tapped. */
@Composable
fun SpPlaylistScreen(p: SpList, pc: PlayerConnection?, onBack: () -> Unit) {
    var rows by remember(p.id) { mutableStateOf<List<SpRow>>(emptyList()) }
    var busy by remember(p.id) { mutableStateOf(true) }
    var error by remember(p.id) { mutableStateOf(false) }
    var more by remember(p.id) { mutableStateOf(false) }
    var retry by remember(p.id) { mutableIntStateOf(0) }
    var note by remember(p.id) { mutableStateOf("") }
    var matching by remember(p.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val liked = p.id == SpAuth.LIKED
    suspend fun page(offset: Int): Pair<List<SpRow>, Boolean> {
        if (liked) {
            val r = withContext(Dispatchers.IO) { Spotify.likedSongs(limit = 100, offset = offset) }.getOrThrow()
            return r.items.map { SpRow(null, it.track) } to (offset + r.items.size < r.total)
        }
        val r = withContext(Dispatchers.IO) { Spotify.playlistTracks(p.id, limit = 100, offset = offset) }.getOrThrow()
        return r.items.mapNotNull { i -> i.track?.takeIf { !i.isLocal && it.id.isNotBlank() }?.let { SpRow(i.uid, it) } } to (offset + r.items.size < r.total)
    }
    LaunchedEffect(p.id, retry) {
        busy = true; error = false
        try { if (!SpAuth.ensure()) throw IllegalStateException(); val (l, m) = page(0); rows = l; more = m } catch (_: Exception) { error = true }
        busy = false
    }
    fun play(index: Int) {
        if (matching) return
        matching = true; note = "Finding the song..."
        scope.launch {
            val slice = rows.drop(index).take(8)
            val gate = Semaphore(4)
            val found = slice.map { r -> async { gate.withPermit { try { SpotifyImport.match(SpTrack(r.t.name, r.t.artists.map { it.name }, r.t.durationMs / 1000)) } catch (_: Exception) { null } } } }.awaitAll()
            val tracks = found.mapNotNull { it?.asTrack() }
            matching = false
            if (found.firstOrNull() == null) note = "That song has no good match here, so it was skipped." else { note = ""; playTracks(pc, tracks, 0, p.name) }
        }
    }
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().background(W.Bg)) {
        BackBar(p.name, onBack)
        LazyColumn(Modifier.edgeFade(), contentPadding = PaddingValues(bottom = 210.dp), flingBehavior = hpFling()) {
            item { Row(Modifier.padding(18.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Cover(p.cover, 92.dp, 16)
                Column {
                    Text(if (p.count > 0) "${p.count} songs" else "Playlist", style = ts(14, color = W.Dim))
                    Text("From your linked account", style = ts(12, color = W.Dim))
                    if (note.isNotBlank()) Text(note, Modifier.padding(top = 6.dp), style = ts(12, color = W.Pink))
                }
            } }
            if (rows.isNotEmpty()) item { Text("Play all", Modifier.padding(18.dp).background(W.Pink, androidx.compose.foundation.shape.RoundedCornerShape(50)).clickable { play(0) }.padding(18.dp, 10.dp), style = ts(15, FontWeight.SemiBold)) }
            itemsIndexed(rows, key = { i, r -> r.t.id + i }) { i, r ->
                Row(Modifier.fillMaxWidth().clickable { play(i) }.padding(16.dp, 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Cover(SpotifyMapper.getTrackThumbnailMedium(r.t), 56.dp, 10)
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Text(r.t.name, style = ts(16, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(r.t.artists.joinToString { it.name }, style = ts(13, color = W.Dim), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (liked || r.uid != null) Text("Remove", Modifier.clickable {
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                if (liked) Spotify.removeFromLibrary(listOf(r.t.uri ?: ("spotify:track:" + r.t.id))).isSuccess
                                else Spotify.removeTracksFromPlaylist(p.id, listOf(Spotify.PlaylistItemRef(r.t.uri ?: ("spotify:track:" + r.t.id), r.uid ?: ""))).isSuccess
                            }
                            if (ok) { rows = rows.filter { it !== r }; note = "" } else note = "Could not remove it. Only playlists you own can be changed."
                        }
                    }.padding(8.dp), style = ts(12, color = W.Dim))
                }
            }
            if (busy) item { Text("Loading...", Modifier.padding(20.dp), style = ts(14, color = W.Dim)) }
            if (error) item { Text("Could not load this playlist. Tap to retry.", Modifier.padding(20.dp).clickable { retry++ }, style = ts(14, color = W.Pink)) }
            if (!busy && !error && rows.isEmpty()) item { Text("No songs here.", Modifier.padding(20.dp), style = ts(14, color = W.Dim)) }
            if (more && !busy) item { Text("Load more", Modifier.padding(20.dp).clickable {
                scope.launch { busy = true; try { val (l, m) = page(rows.size); rows = rows + l; more = m } catch (_: Exception) { error = true }; busy = false }
            }, style = ts(14, color = W.Pink)) }
        }
    }
}
