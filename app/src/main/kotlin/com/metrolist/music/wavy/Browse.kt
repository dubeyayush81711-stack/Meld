// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.Image
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid

import androidx.compose.foundation.lazy.grid.items as gitems
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import android.widget.Toast
import androidx.compose.runtime.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wavy.music.R
import com.wavy.music.playback.PlayerConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
/** Shuffle for a library list (Main, 17 Dec): the list itself is shuffled and starts at its first song, and the
 *  player's own shuffle mode is switched off, so the order cannot be reshuffled underneath him after it starts. */
private fun playShuffled(pc: PlayerConnection?, list: List<Track>, title: String) {
    if (list.isEmpty()) return
    runCatching { pc?.player?.shuffleModeEnabled = false }
    playTracks(pc, list.shuffled(), 0, title + " \u00B7 Shuffle")
}

/** The Downloaded switch beside Play all: filled when it is on, outlined when it is off. */
@Composable
private fun DownloadedPill(on: Boolean, onClick: () -> Unit) {
    Text(if (on) "Downloaded only" else "Downloaded", Modifier.padding(start = 8.dp).clip(RoundedCornerShape(50))
        .then(if (on) Modifier.background(W.Pink) else Modifier.border(1.dp, W.Pink, RoundedCornerShape(50)))
        .clickable(onClick = onClick).padding(16.dp, 8.dp), style = ts(14, FontWeight.SemiBold, if (on) Color.White else W.Pink))
}

/** The pill beside Play all. Outlined rather than filled, so the two read as one control with Play all leading. */
@Composable
private fun ShufflePill(onClick: () -> Unit) {
    Text("Shuffle", Modifier.padding(start = 8.dp).clip(RoundedCornerShape(50)).border(1.dp, W.Pink, RoundedCornerShape(50))
        .clickable(onClick = onClick).padding(18.dp, 8.dp), style = ts(14, FontWeight.SemiBold, W.Pink))
}

data class LangTile(val lang: String, val title: String, val count: Int, val top: String)

private val langColors = mapOf(
    "punjabi" to listOf(Color(0xFFE94E8B), Color(0xFF8A1E45)), "international" to listOf(Color(0xFFE0483F), Color(0xFF8A241E)),
    "hindi" to listOf(Color(0xFFF59E42), Color(0xFF8A4A1E)), "bhojpuri" to listOf(Color(0xFF3FBF8A), Color(0xFF1E6E48)),
    "haryanvi" to listOf(Color(0xFFE2C23A), Color(0xFF7A6A22)), "south" to listOf(Color(0xFF3F9CF0), Color(0xFF1E3E8A)),
)

/** "On this phone" matches: everything Wavy itself knows - recently played, play counts, downloads and the app's store - ranked by how well the title or artist matches, then by play count. Fully offline. */
private suspend fun localSearch(q: String): List<Track> {
    val qq = q.trim().lowercase(); if (qq.length < 2) return emptyList()
    val byId = LinkedHashMap<String, Track>()
    try { Recent.load(); Recent.list.forEach { byId[it.id] = it } } catch (e: Exception) { }
    try { PlayCount.top(300).forEach { if (it.id !in byId) byId[it.id] = it } } catch (e: Exception) { }
    try {
        // Multi-token queries ("kesariya arijit") would miss a substring LIKE on the whole phrase, so also search per token; localTokenScore below does the AND-ranking. (dev-396)
        val toks = q.trim().split(Regex("\\s+")).filter { it.length >= 2 }.take(4)
        val variants = if (toks.size > 1) listOf(q.trim()) + toks else listOf(q.trim())
        for (vq in variants) {
            WDl.db?.searchSongsExtended(vq, 8)?.first()?.forEach { s ->
                val t = Track(s.song.id, s.song.title, s.artists.joinToString { it.name }, s.song.thumbnailUrl, s.song.duration, s.artists.firstOrNull()?.id, null)
                if (t.id !in byId) byId[t.id] = t
            }
        }
    } catch (e: Exception) { }
    return byId.values.mapNotNull { t ->
        val tl = t.title.lowercase(); val al = t.artist.lowercase()
        var sc = 0
        if (tl.startsWith(qq)) sc += 4 else if (tl.contains(qq)) sc += 2
        if (al.startsWith(qq)) sc += 3 else if (al.contains(qq)) sc += 1
        if (sc == 0) sc = localTokenScore(qq, t.title, t.artist)
        if (sc == 0) return@mapNotNull null
        sc += PlayCount.of(t.id).coerceAtMost(20) / 5
        t to sc
    }.sortedByDescending { it.second }.map { it.first }.take(6)
}

@Composable
fun SearchScreen(pc: PlayerConnection?, onLang: (LangTile) -> Unit, onProfile: () -> Unit, initial: String) {
    var q by remember { mutableStateOf("") }
    var tiles by remember { mutableStateOf<List<LangTile>>(emptyList()) }
    var res by remember { mutableStateOf<JSONObject?>(null) }
    var filter by remember { mutableStateOf("All") }
    val scopeS = rememberCoroutineScope()
    var err by remember { mutableStateOf<String?>(null) }
    var tilesTry by remember { mutableIntStateOf(0) }
    LaunchedEffect(tilesTry) {
        err = null
        try {
            // a failed call must say so here instead of leaving the page with its six tiles and nothing under them
            val arr = kotlinx.coroutines.withTimeoutOrNull(15000L) { Api.rpc("language_tiles") as? JSONArray }
            if (arr == null) { err = "No answer from the music service. Check your internet and try again."; ErrorLog.report("browse", "language_tiles gave no answer in 15 s"); return@LaunchedEffect }
            tiles = coroutineScope {
                (0 until arr.length()).map { arr.getJSONObject(it) }.map { o ->
                    async {
                        val top = try { (Api.rpc("language_top", JSONObject().put("p_lang", o.getString("lang")).put("p_limit", 2)) as? JSONArray).tracks().joinToString(", ") { it.title } } catch (e: Exception) { "" }
                        LangTile(o.getString("lang"), o.getString("title"), o.optInt("song_count"), top)
                    }
                }.map { it.await() }
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { err = humanErr(e); ErrorLog.report("browse", "language_tiles failed: " + (e.message ?: "?")) }
    }
    var sugg by remember { mutableStateOf<List<String>>(emptyList()) }
    var trending by remember { mutableStateOf<List<Track>>(emptyList()) }
    LaunchedEffect(Unit) {
        // real chart rank (cross-list: YouTube Music + Instagram + Spotify India), best first, only the user's languages; re-read every 30 min while open
        while (true) {
            try { val got = LangGuard.filter((Api.rpc("player_trending", JSONObject().put("p_limit", 30).put("p_region", "IN")) as? JSONArray).tracks()).take(10); if (got.isNotEmpty()) trending = got } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { }
            kotlinx.coroutines.delay(30 * 60_000L)
        }
    }
    val ctxS = androidx.compose.ui.platform.LocalContext.current
    var hist by remember { mutableStateOf(loadHistory(ctxS)) }
    LaunchedEffect(q) {
        if (q.trim().length < 2) { sugg = emptyList(); return@LaunchedEffect }
        delay(150)
        val ytm = try { com.metrolist.innertube.YouTube.searchSuggestions(q.trim()).getOrNull()?.queries ?: emptyList() } catch (e: Exception) { emptyList() }
        val ac = autocomplete(q.trim())
        sugg = TasteProfile.rankSuggestions((ytm.take(3) + ac + ytm.drop(3)).map { it.trim() }.filter { it.isNotEmpty() && !it.equals(q.trim(), true) }.distinctBy { it.lowercase() }).take(6)
    }
    var liveSongs by remember { mutableStateOf<List<Track>>(emptyList()) }
    LaunchedEffect(q) {
        if (q.trim().length < 2) { liveSongs = emptyList(); return@LaunchedEffect }
        // He asked for results while he types, not after he stops (20 Dec). 300 ms was a pause he could feel, so it is
        // 120 ms now, and the previous results stay on screen while the new query runs instead of blanking the list.
        delay(120)
        val qq = q.trim()
        val started = android.os.SystemClock.elapsedRealtime()
        var raw = 0
        var how = "direct"
        val got = withContext(Dispatchers.IO) {
            suspend fun ask(text: String): List<com.metrolist.innertube.models.YTItem> = try {
                com.metrolist.innertube.YouTube.search(text, com.metrolist.innertube.YouTube.SearchFilter.FILTER_SONG).getOrNull()?.items.orEmpty()
            } catch (e: Exception) { emptyList() }
            fun keep(text: String, items: List<com.metrolist.innertube.models.YTItem>, strict: Boolean): List<Track> =
                rankTyped(text, items).mapNotNull { it.asTrack() }
                    .filter { if (strict) LangGuard.ok(it) && TasteProfile.affinity(it.artist) >= -2.5 else LangGuard.quality(it) }
                    .distinctBy { normKey(it) }.take(10)
            try {
                val items = ask(qq)
                raw = items.size
                var kept = keep(qq, items, true)
                // A longer, more specific query must never be worse than a shorter one (Main, 20 Dec: 10 characters
                // found five songs, 17 found none). Two ways that used to happen: the service answers a long phrase
                // with nothing at all, and our own language and taste filters can empty a list that did come back.
                if (kept.isEmpty()) {
                    val words = qq.split(" ").filter { it.isNotBlank() }
                    if (words.size > 2) {
                        val shorter = words.take(2).joinToString(" ")
                        val more = ask(shorter)
                        val again = keep(shorter, more, true)
                        if (again.isNotEmpty()) { kept = again; how = "words" }
                    }
                }
                // A thin answer is still a wrong answer: the service returns about twenty songs for a five-letter
                // query, and his phone showed two, because a song whose language cannot be named is dropped exactly
                // like a wrong one. Songs the app can name as another language still stay out; the ones it simply
                // cannot name fill the list up to ten (21 Dec: 5 characters, 2 songs).
                if (kept.size < 5 && items.isNotEmpty()) {
                    val have = kept.map { normKey(it) }.toHashSet()
                    val unknown = rankTyped(qq, items).mapNotNull { it.asTrack() }
                        .filter { LangGuard.quality(it) && LangGuard.verifiedLanguage(it) == null && normKey(it) !in have }
                        .distinctBy { normKey(it) }
                    if (unknown.isNotEmpty()) {
                        how = if (kept.isEmpty()) "unknown" else "unknown-fill"
                        kept = (kept + unknown).take(10)
                    }
                }
                if (kept.isEmpty() && items.isNotEmpty()) {
                    val loose = keep(qq, items, false)
                    if (loose.isNotEmpty()) { kept = loose; how = "loose" }
                }
                kept
            } catch (e: Exception) { how = "failed"; emptyList<Track>() }
        }
        // One line per search with the time it took, so "faster" is a number in his log and not a feeling.
        com.wavy.music.wavy.WavyLog.i("WavySearch", "chars=" + qq.length + " raw=" + raw + " songs=" + got.size + " via=" + how + " ms=" +
            (android.os.SystemClock.elapsedRealtime() - started) + " results=" + if (got.isEmpty()) "empty" else "shown")
        liveSongs = got
    }
    var submitted by remember { mutableStateOf<String?>(null) }
    // Songs already on this phone (played, liked, downloaded: the app's own store) jump to the top; works offline.
    var localSongs by remember { mutableStateOf<List<Track>>(emptyList()) }
    LaunchedEffect(q, submitted) {
        val qq = (submitted ?: q).trim()
        if (qq.length < 2) { localSongs = emptyList(); return@LaunchedEffect }
        delay(120)
        localSongs = withContext(Dispatchers.IO) { localSearch(qq) }
    }
    var summary by remember { mutableStateOf<List<SSection>?>(null) }
    var typed by remember { mutableStateOf<List<com.metrolist.innertube.models.YTItem>?>(null) }
    // Official only: off unless he turns it on, and the one place a search result may be hidden (Main, 17 Dec).
    var official by remember { mutableStateOf(SearchRank.official()) }
    var nextTok by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var showMic by remember { mutableStateOf(false) }
    val askRec = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok -> if (ok) FindPage.open = true }
    fun findSong() {
        if (!FindSong.available) return
        if (FindSong.canRecord(ctxS)) FindPage.open = true else askRec.launch(android.Manifest.permission.RECORD_AUDIO)
    }
    var vscores by remember { mutableStateOf<Map<String, Float>>(emptyMap()) }
    LaunchedEffect(summary, typed) {
        val ids = ((summary?.flatMap { it.items } ?: emptyList()) + (typed ?: emptyList())).filterIsInstance<com.metrolist.innertube.models.SongItem>().map { it.id }.distinct().take(15)
        if (ids.size < 2) { vscores = emptyMap(); return@LaunchedEffect }
        try { Fame.warm(((summary?.flatMap { it.items } ?: emptyList()) + (typed ?: emptyList())).filterIsInstance<com.metrolist.innertube.models.SongItem>().flatMap { s -> s.artists.map { it.id } }) } catch (e: Exception) { }
        vscores = try { viewScores(ids) } catch (e: Exception) { emptyMap() }
    }
    val speech = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { r ->
        val said = r.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!said.isNullOrBlank()) { q = said; submitted = said.trim(); filter = "All"; saveHistory(ctxS, said.trim()) }
    }
    fun listen(prompt: String) {
        showMic = false
        try {
            speech.launch(android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
                .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "hi-IN")
                .putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, prompt))
        } catch (e: Exception) { err = "Voice input is not available on this phone." }
    }
    fun go(text: String) { val t = text.trim(); if (t.length < 1) return; q = t; filter = "All"; submitted = t; saveHistory(ctxS, t); hist = loadHistory(ctxS) }

    val kbc = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    LaunchedEffect(submitted, filter) {
        val sq = submitted ?: return@LaunchedEffect
        err = null; busy = true
        try {
            if (filter == "All") { typed = null; summary = wavySearchSummary(sq) }
            else { summary = null; typed = null; val p = wavySearchTyped(sq, filter); typed = p.items; nextTok = p.next }
        } catch (e: Exception) { err = "Search failed. Check your connection." }
        busy = false
        try { kbc?.hide() } catch (e: Exception) { }
    }
    val meta by (pc?.mediaMetadata ?: remember { kotlinx.coroutines.flow.MutableStateFlow(null) }).collectAsState()
    val playing by (pc?.isPlaying ?: remember { kotlinx.coroutines.flow.MutableStateFlow(false) }).collectAsState()
    if (showMic) MicScreen(onClose = { showMic = false }, onResult = { said -> showMic = false; q = said; submitted = said; filter = "All"; saveHistory(ctxS, said); hist = loadHistory(ctxS) })
    var searchFocused by remember { mutableStateOf(false) }
    var page by remember { mutableStateOf(false) }
    val focusReq = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.activity.compose.BackHandler(enabled = page) { page = false; q = ""; submitted = null }
    LaunchedEffect(searchFocused) { if (searchFocused) page = true }
    LaunchedEffect(page) { if (page) { try { focusReq.requestFocus() } catch (e: Exception) { } } }
    Box(Modifier.fillMaxSize().background(if (hpEnh()) Color.Black else W.Bg)) {
        WallpaperLayer("search")
        LazyColumn(Modifier.align(Alignment.TopCenter).widthIn(max = androidx.compose.ui.platform.LocalConfiguration.current.let { if (it.screenWidthDp >= Breakpoints.EXPANDED && it.screenWidthDp > it.screenHeightDp) 1080.dp else 720.dp }).fillMaxSize().statusBarsPadding().edgeFade(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = BottomChrome.pad), flingBehavior = hpFling()) {
            col {
                // a soft focus: the bar swells a hair and its glass brightens while it is being typed in
                val focusA by androidx.compose.animation.core.animateFloatAsState(if (searchFocused) 1f else 0f, androidx.compose.animation.core.tween(220), label = "sfocus")
                if (!page && hpEnh()) Text("Search", Modifier.padding(bottom = 10.dp), style = ts(30, FontWeight.Bold))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (page && q.isEmpty()) { Icon(painterResource(R.drawable.wi_back), null, Modifier.padding(end = 12.dp).size(28.dp).clickable { page = false; q = ""; submitted = null }, tint = Color.White) }
                    Row(Modifier.weight(1f).height(56.dp).semantics { contentDescription = "wavy-search-page" }.graphicsLayer { val k = 1f + 0.015f * focusA; scaleX = k; scaleY = k }.glass(RoundedCornerShape(50), 1f + 0.8f * focusA).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { page = true; focusReq.requestFocus() }.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(painterResource(R.drawable.wi_search), null, Modifier.size(24.dp), tint = Color.White)
                        Spacer(Modifier.width(12.dp))
                        Box(Modifier.weight(1f)) {
                            if (q.isEmpty()) Text(if (page) "Songs, artists, albums" else "Search", style = ts(17, color = Color(0x99FFFFFF)), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                            BasicTextField(q, { q = it; submitted = null }, singleLine = true, textStyle = ts(18), cursorBrush = SolidColor(W.Pink), modifier = Modifier.fillMaxWidth().focusRequester(focusReq).onFocusChanged { searchFocused = it.isFocused }, keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search), keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { go(q) }))
                        }
                        if (q.isNotEmpty()) Icon(painterResource(R.drawable.wi_close), null, Modifier.size(22.dp).clickable { q = ""; submitted = null }, tint = Color.White)
                        // find the song playing around the phone: fingerprint on the phone, open AcoustID database, then Wavy's own catalogue
                        if (FindSong.available) Icon(painterResource(R.drawable.graphic_eq), null, Modifier.padding(start = 10.dp).size(24.dp).clickable { findSong() }, tint = W.Pink)
                    }
                    if (!page) { Spacer(Modifier.width(12.dp)); Avatar(40, onProfile) }
                }
                Spacer(Modifier.height(16.dp))
            }
            if (q.isEmpty() && page && hist.isEmpty()) col {
                Column(Modifier.fillMaxWidth().padding(top = if (trending.isNotEmpty()) 8.dp else 120.dp, bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Play what you love", style = ts(22, FontWeight.Bold))
                    Spacer(Modifier.height(6.dp))
                    Text("Search for artists, songs, playlists.", style = ts(15, color = W.Dim))
                }
            }
            if (q.isEmpty() && hist.isNotEmpty() && page) col {
                Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Recent searches", Modifier.weight(1f), style = ts(20, FontWeight.SemiBold))
                    Text("Clear all", Modifier.clickable { clearHistory(ctxS); hist = emptyList() }.padding(8.dp), style = ts(14, FontWeight.Medium, W.Pink))
                }
                hist.forEach { h ->
                    Row(Modifier.fillMaxWidth().clickable { go(h) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(painterResource(R.drawable.history), null, Modifier.size(20.dp), tint = W.Dim)
                        Text(h, Modifier.weight(1f).padding(start = 14.dp), style = ts(16), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Icon(painterResource(R.drawable.wi_close), null, Modifier.size(34.dp).clip(CircleShape).clickable { hist = removeHistory(ctxS, h) }.padding(7.dp), tint = W.Dim)
                    }
                }
                Spacer(Modifier.height(14.dp))
            }
            if (q.isEmpty() && !page) col { Spacer(Modifier.height(18.dp)) }
            if (q.isEmpty() && !page) {
                // the start screen opens with the songs, then the moods and the rest (Ayush, Dec 12: "sabse upar songs ki top list")
                if (trending.isNotEmpty()) col {
                    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Top hits", Modifier.weight(1f), style = ts(24, FontWeight.SemiBold))
                        Text("Play all", Modifier.clickable { playTracks(pc, trending, 0, "Top hits") }.padding(8.dp), style = ts(14, FontWeight.Medium, W.Pink))
                    }
                    trending.forEachIndexed { i, t -> TrackRow(t, pc) { playTracks(pc, trending, i, "Top hits") } }
                    Spacer(Modifier.height(22.dp))
                }
                val m = meta
                if (m != null) col {
                    Text("Continue Listening", style = ts(24, FontWeight.SemiBold)); Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth().glass(RoundedCornerShape(16.dp), 0.9f).clickable { pc?.togglePlayPause() }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Cover(m.thumbnailUrl, 56.dp, 8)
                        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                            Text(m.title, style = ts(18, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (playing) "Playing" else "Paused", style = ts(14, color = W.Pink))
                        }
                        Icon(painterResource(if (playing) R.drawable.wavy_pause else R.drawable.wavy_play), null, Modifier.size(34.dp), tint = Color.White)
                    }
                    Spacer(Modifier.height(26.dp))
                }
                if (tiles.isNotEmpty()) col {
                    Text("Browse by language", style = ts(24, FontWeight.SemiBold)); Spacer(Modifier.height(12.dp))
                    tiles.chunked(gridCols(androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp)).forEach { pair ->
                        Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            pair.forEach { t ->
                                val c = langColors[t.lang] ?: listOf(W.Pink, W.Maroon)
                                val lctx = LocalContext.current
                                val rid = when (t.lang) { "punjabi" -> R.drawable.lang_punjabi; "hindi" -> R.drawable.lang_hindi; "bhojpuri" -> R.drawable.lang_bhojpuri; "haryanvi" -> R.drawable.lang_haryanvi; "international" -> R.drawable.lang_international; "south" -> R.drawable.lang_south; else -> 0 }
                                Box(Modifier.weight(1f).height(150.dp).rowEnter().clip(RoundedCornerShape(14.dp)).background(Brush.linearGradient(c)).clickable { onLang(t) }) {
                                    if (rid != 0) {
                                        Image(painterResource(rid), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x55000000), 1f to Color(0xCC000000))))
                                    }
                                    Column(Modifier.fillMaxSize().padding(16.dp)) {
                                        Text(t.title, style = ts(22, FontWeight.SemiBold), maxLines = 1, softWrap = false)
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
                col {
                Text("Browse all", Modifier.padding(bottom = 10.dp), style = ts(20, FontWeight.Bold))
                val cats = listOf("Music" to "top hits", "Party" to "party songs", "Romantic" to "romantic songs", "Chill" to "chill songs", "Devotional" to "devotional songs", "Workout" to "workout songs")
                val tones = listOf(W.Pink, Color(0xFF1FA67A), Color(0xFF5B4BE0), Color(0xFF2C7BF0), Color(0xFFE08A24), Color(0xFFE0245E))
                @Composable fun tile(i: Int, mod: Modifier) { val (n, qs) = cats[i]
                    Box(mod.hpRise(i).clip(RoundedCornerShape(18.dp)).background(Brush.linearGradient(listOf(tones[i].copy(alpha = 0.6f), Color(0x11FFFFFF)))).border(0.7.dp, Color(0x33FFFFFF), RoundedCornerShape(18.dp)).hpSheen(4200 + 300 * i, 0.1f).pressScale().clickable { go(qs) }.padding(14.dp)) { Text(n, style = ts(17, FontWeight.Bold)) } }
                Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    tile(0, Modifier.weight(1f).height(190.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) { tile(1, Modifier.fillMaxWidth().height(60.dp)); tile(2, Modifier.fillMaxWidth().height(60.dp)); tile(3, Modifier.fillMaxWidth().height(60.dp)) }
                }
                Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    tile(4, Modifier.weight(1f).height(70.dp)); tile(5, Modifier.weight(1f).height(70.dp))
                }
                if (err != null) Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(err!!, Modifier.weight(1f), style = ts(14, color = W.Dim))
                    Text("Try again", Modifier.clip(RoundedCornerShape(50)).background(W.Pink).clickable { tilesTry++ }.padding(16.dp, 8.dp), style = ts(13, FontWeight.SemiBold))
                }
                Spacer(Modifier.height(8.dp))
                }
            } else if (submitted == null) {
                val ql = q.trim().lowercase()
                val hm = hist.filter { it.lowercase().contains(ql) && !it.equals(q.trim(), true) }.take(3)
                val fy = if (ql.isEmpty()) TasteProfile.forYouSuggestions(6) else emptyList()
                val rows = if (ql.isEmpty()) fy.map { it to hist.any { h -> h.equals(it, true) } } else (hm.map { it to true } + sugg.filter { s0 -> hm.none { it.equals(s0, true) } }.map { it to false }).take(8)
                col {
                    (if (ql.isNotEmpty() && liveSongs.isNotEmpty()) rows.take(4) else rows).forEach { (sg, isHist) ->
                        Row(Modifier.fillMaxWidth().clickable { go(sg) }.padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(painterResource(if (isHist) R.drawable.history else R.drawable.wi_search), null, Modifier.size(20.dp), tint = W.Dim)
                            Text(sg, Modifier.weight(1f).padding(start = 14.dp), style = ts(16), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Icon(painterResource(R.drawable.arrow_forward), null, Modifier.size(18.dp).clickable { q = sg }, tint = W.Dim)
                        }
                    }
                }
                // text suggestions stay right under the search bar; song results follow below
                if (ql.isNotEmpty() && localSongs.isNotEmpty()) {
                    col { Text("On this phone", Modifier.padding(top = 10.dp, bottom = 2.dp), style = ts(15, FontWeight.SemiBold, W.Dim)) }
                    localSongs.forEachIndexed { i, t -> col(key = "loc_" + t.id) { TrackRow(t, pc) { try { kbc?.hide() } catch (e: Exception) { }; playTracks(pc, localSongs, i, "On this phone") } } }
                }
                if (ql.isNotEmpty()) { val lk = localSongs.map { normKey(it) }.toHashSet(); liveSongs.filter { normKey(it) !in lk }.forEachIndexed { i, t -> col(key = "ls_" + t.id) { TrackRow(t, pc) { try { kbc?.hide() } catch (e: Exception) { }; playTracks(pc, liveSongs, i, "Search") } } } }
            } else {
                col {
                    Row(Modifier.padding(bottom = 14.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(if (official) "OFFICIAL ONLY \u00b7 ON" else "OFFICIAL ONLY",
                            Modifier.then(if (official) Modifier.clip(RoundedCornerShape(50)).background(Color.White) else Modifier.glass(RoundedCornerShape(50)))
                                .clickable { official = !official; SearchRank.setOfficial(official) }
                                .padding(horizontal = 16.dp, vertical = 9.dp),
                            style = ts(15, FontWeight.Medium, if (official) Color.Black else Color.White), maxLines = 1, softWrap = false)
                        listOf("All", "Songs", "Videos", "Albums", "Artists", "Playlists").forEach { f ->
                            Text(f, Modifier.then(if (f == filter) Modifier.clip(RoundedCornerShape(50)).background(Color.White) else Modifier.glass(RoundedCornerShape(50))).clickable { filter = f }.padding(horizontal = 18.dp, vertical = 9.dp), style = ts(15, FontWeight.Medium, if (f == filter) Color.Black else Color.White), maxLines = 1, softWrap = false)
                        }
                    }
                }
                val keepOfficial = { items: List<com.metrolist.innertube.models.YTItem> ->
                    if (official) SearchRank.officialOnly(submitted ?: "", items) else items
                }
                val sm = summary?.map { SSection(it.title, byViews(keepOfficial(dedupeItems(it.items)), vscores)) }
                val ty = typed?.let { byViews(keepOfficial(dedupeItems(it)), vscores) }
                // The filter can empty a list, so it has to say what it hid instead of showing nothing.
                val hidAll = official && when {
                    filter == "All" -> summary.orEmpty().any { it.items.isNotEmpty() } && sm.orEmpty().all { it.items.isEmpty() }
                    else -> typed.orEmpty().isNotEmpty() && ty.orEmpty().isEmpty()
                }
                if (filter == "All" && sm != null) {
                    if (localSongs.isNotEmpty()) {
                        col { Text("On this phone", Modifier.padding(top = 6.dp, bottom = 2.dp), style = ts(20, FontWeight.SemiBold)) }
                        localSongs.forEachIndexed { i, t -> col(key = "loc2_" + t.id) { TrackRow(t, pc) { playTracks(pc, localSongs, i, "On this phone") } } }
                    }
                    val songsAll = sm.flatMap { it.items }.mapNotNull { it.asTrack() }
                    // the old search page started with the best few results under "Top hits", then the sections (Ayush, Dec 11)
                    val topHits = sm.firstOrNull()?.items?.take(3).orEmpty()
                    if (topHits.isNotEmpty()) {
                        col { Text("Top hits", Modifier.padding(top = 6.dp, bottom = 6.dp), style = ts(22, FontWeight.SemiBold)) }
                        topHits.forEach { it0 -> col { ResultRow(it0, pc, songsAll, onArtist = { n -> go(n); filter = "Songs" }) } }
                    }
                    sm.forEach { sec ->
                        col { Text(sec.title, Modifier.padding(top = 14.dp, bottom = 6.dp), style = ts(20, FontWeight.SemiBold)) }
                        sec.items.forEach { it0 -> col { ResultRow(it0, pc, songsAll, onArtist = { n -> go(n); filter = "Songs" }) } }
                    }
                    if (hidAll) col { Text("No official upload found for this search. Turn Official only off to see the other results.", Modifier.padding(vertical = 14.dp), style = ts(15, color = W.Dim)) }
                    if (sm.isEmpty() && !busy) col { Text(err ?: "No results.", style = ts(15, color = W.Dim)) }
                } else if (ty != null) {
                    val songsAll = ty.mapNotNull { it.asTrack() }
                    ty.forEach { it0 -> col { ResultRow(it0, pc, songsAll, onArtist = { n -> go(n); filter = "Songs" }) } }
                    if (nextTok != null) col { Text("Load more", Modifier.padding(vertical = 14.dp).clip(RoundedCornerShape(50)).glass(RoundedCornerShape(50)).clickable { val tk = nextTok; nextTok = null; if (tk != null) scopeS.launch { val p = wavySearchMore(tk); typed = (typed.orEmpty() + p.items).distinctBy { it.id }; nextTok = p.next } }.padding(horizontal = 22.dp, vertical = 10.dp), style = ts(14, FontWeight.Medium)) }
                    if (hidAll) col { Text("No official upload found for this search. Turn Official only off to see the other results.", Modifier.padding(vertical = 14.dp), style = ts(15, color = W.Dim)) }
                    if (ty.isEmpty()) col { Text(err ?: "No results.", style = ts(15, color = W.Dim)) }
                }
                if (busy) col { Text("Searching...", Modifier.padding(vertical = 16.dp), style = ts(14, color = W.Dim)) }
            }
        }
    }
}

@Composable
fun ResultRow(it0: com.metrolist.innertube.models.YTItem, pc: PlayerConnection?, songs: List<Track>, onArtist: (String) -> Unit) {
    val t = it0.asTrack()
    if (t != null) { TrackRow(t, pc) { playTracks(pc, songs, songs.indexOfFirst { it.id == t.id }.coerceAtLeast(0), "Search") }; return }
    val artist = it0 is com.metrolist.innertube.models.ArtistItem
    Row(Modifier.fillMaxWidth().clickable { if (artist) (ArtistNav.open?.invoke(it0.id, it0.title) ?: onArtist(it0.title)) else playItem(pc, it0) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Cover(it0.thumbnail, 56.dp, if (artist) 50 else 10)
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(it0.title, style = ts(16, FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(it0.sub(), style = ts(13, color = W.Dim), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (it0 is com.metrolist.innertube.models.PlaylistItem) {
            val revision = SavedPlaylists.revision
            val saved = remember(revision, it0.id) { SavedPlaylists.all().any { it.id == it0.id.removePrefix("VL") } }
            Text(if (saved) "Saved" else "Save", Modifier.clickable { SavedPlaylists.toggle(it0) }.padding(12.dp), style = ts(13, FontWeight.SemiBold, W.Pink))
        }
    }
}

@Composable
fun Avatar(size: Int, onClick: () -> Unit) {
    var name by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { try { name = ((Api.get("profiles?id=eq.${Api.uid}&select=name") as? JSONArray)?.optJSONObject(0)?.optString("name")).orEmpty().ifBlank { Api.email } } catch (e: Exception) { } }
    val av = rememberAvatar(androidx.compose.ui.platform.LocalContext.current)
    Box(Modifier.size(size.dp).clip(CircleShape).background(W.Grad).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        if (av != null) Image(av.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Text(name.take(1).uppercase().ifEmpty { "W" }, style = ts(size / 2, FontWeight.Bold)) }
}

@Composable
fun BackBar(title: String, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(R.drawable.wi_back), null, Modifier.size(30.dp).clickable(onClick = onBack), tint = Color.White)
        Text(title, Modifier.weight(1f), style = ts(20, FontWeight.SemiBold), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Spacer(Modifier.size(30.dp))
    }
}

@Composable
fun TrackListScreen(title: String, pc: PlayerConnection?, onBack: () -> Unit, plId: Long? = null, load: suspend () -> List<Track>) {
    // open with what this list showed last time, then refresh quietly underneath: a playlist must never open on a blank screen (Ayush, Dec 11)
    val cacheKey = "tl:" + title + ":" + (plId ?: 0)
    var list by remember { mutableStateOf<List<Track>?>(ListCache.get(cacheKey)) }
    var err by remember { mutableStateOf<String?>(null) }
    // Downloaded only (Main, 17 Dec): the same switch the saved-playlist screen has, for Liked Songs and the user's
    // own playlists. It only changes what this screen shows and what Play all starts from.
    var onlyDl by remember(cacheKey) { mutableStateOf(false) }
    val dlsNow by (WDl.util?.downloads ?: kotlinx.coroutines.flow.MutableStateFlow(emptyMap())).collectAsState()
    val doneNow = WDl.doneIds(dlsNow)
    val scope = rememberCoroutineScope(); val ctx = LocalContext.current
    LaunchedEffect(cacheKey) {
        try { val fresh = load(); list = fresh; ListCache.put(cacheKey, fresh) } catch (e: ApiError) { if (list == null) err = humanErr(e) }
    }
    Box(Modifier.fillMaxSize().background(W.Bg)) {
        Column(Modifier.fillMaxSize()) {
            BackBar(title, onBack)
            val l = list
            if (l == null) { if (err != null) Text(err!!, Modifier.padding(24.dp), style = ts(15, color = W.Dim)) else ListSkeleton() }
            else if (l.isEmpty()) Text("Nothing here yet.", Modifier.padding(24.dp), style = ts(15, color = W.Dim))
            else androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
                val shown = if (onlyDl) l.filter { it.id in doneNow } else l
                val twoPane = maxWidth >= Breakpoints.EXPANDED_DP
                Row(Modifier.fillMaxSize().then(if (twoPane) Modifier.widthIn(max = 1180.dp).align(Alignment.TopCenter) else Modifier), horizontalArrangement = Arrangement.Center) {
                    if (twoPane) Column(Modifier.width(320.dp).padding(24.dp, 12.dp, 8.dp, 0.dp)) {
                        Cover(l.firstOrNull()?.cover, 272.dp, 18)
                        Text(title, Modifier.padding(top = 16.dp), style = ts(24, FontWeight.Bold), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("${shown.size} songs" + (if (onlyDl) " downloaded" else ""), Modifier.padding(top = 4.dp), style = ts(14, color = W.Dim))
                        Text("Play all", Modifier.padding(top = 16.dp).clip(RoundedCornerShape(50)).background(W.Pink).clickable { playTracks(pc, shown, 0, title) }.padding(28.dp, 11.dp), style = ts(15, FontWeight.SemiBold))
                        if (doneNow.isNotEmpty()) Row(Modifier.padding(top = 10.dp)) { DownloadedPill(onlyDl) { onlyDl = !onlyDl } }
                    }
                    LazyColumn(Modifier.then(if (twoPane) Modifier.weight(1f) else Modifier.widthIn(max = 800.dp).fillMaxWidth()).fillMaxHeight().edgeFade(), contentPadding = PaddingValues(bottom = BottomChrome.pad), flingBehavior = hpFling()) {
                        if (title == "Favourites" && pc != null) col { FavPlayer(pc) }
                        if (!twoPane) col { Row(Modifier.padding(16.dp, 4.dp, 16.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("${shown.size} songs" + (if (onlyDl) " downloaded" else ""), Modifier.weight(1f), style = ts(14, color = W.Dim))
                            Text("Play all", Modifier.clip(RoundedCornerShape(50)).background(W.Pink).clickable { playTracks(pc, shown, 0, title) }.padding(20.dp, 9.dp), style = ts(14, FontWeight.SemiBold))
                            if (doneNow.isNotEmpty()) DownloadedPill(onlyDl) { onlyDl = !onlyDl } } }
                        if (onlyDl && shown.isEmpty()) col { Text("Nothing in this list is downloaded yet.", Modifier.padding(20.dp), style = ts(14, color = W.Dim)) }
                        shown.forEachIndexed { i, t -> col {
                    val rm: (() -> Unit)? = if (plId == null) null else ({ scope.launch { try { Api.delete("playlist_tracks?playlist_id=eq.$plId&track_id=eq.${t.id}"); list = list?.filter { it.id != t.id } } catch (e: Exception) { Toast.makeText(ctx, "Could not remove. Try again.", Toast.LENGTH_SHORT).show() } } })
                            TrackRow(t, pc, rm) { playTracks(pc, shown, i, title) }
                        } }
                    }
                }
            }
        }
    }
}

/** The real YouTube Music India chart, as the daily refresh job stored it: rank order, first 50 that are known tracks. */
/** The daily India list. The server refreshes it every few hours; the older mixed list is the fallback if it is ever empty. */
suspend fun loadChart(): List<Track> {
    suspend fun rowsOf(source: String) = Api.get("chart_tracks?source=eq.$source&region=eq.IN&select=track_id,rank&order=rank.asc&limit=70") as? JSONArray
    val rows = rowsOf("spotify")?.takeIf { it.length() >= 20 } ?: rowsOf("ytmusic") ?: return emptyList()
    val ids = (0 until rows.length()).map { rows.getJSONObject(it).getString("track_id") }
    if (ids.isEmpty()) return emptyList()
    val inList = ids.joinToString(",") { "\"" + it + "\"" }
    val t = Api.get("tracks?yt_video_id=in.(${java.net.URLEncoder.encode(inList, "UTF-8")})&select=yt_video_id,title,artist,cover_url,thumbnail_url,duration_s,artist_id,album") as? JSONArray
    val by = (0 until (t?.length() ?: 0)).map { t!!.getJSONObject(it).toTrack() }.associateBy { it.id }
    return ids.mapNotNull { by[it] }.take(50)
}

suspend fun loadPlaylistTracks(id: Long, newestFirst: Boolean = false): List<Track> {
    val rows = Api.get("playlist_tracks?playlist_id=eq.$id&select=track_id,position&order=position." + (if (newestFirst) "desc" else "asc") + "&limit=200") as? JSONArray ?: return emptyList()
    val ids = (0 until rows.length()).map { rows.getJSONObject(it).getString("track_id") }
    if (ids.isEmpty()) return emptyList()
    val inList = ids.joinToString(",") { "\"" + it + "\"" }
    val t = Api.get("tracks?yt_video_id=in.(${java.net.URLEncoder.encode(inList, "UTF-8")})&select=yt_video_id,title,artist,cover_url,thumbnail_url,duration_s,artist_id,album") as? JSONArray
    val by = (0 until (t?.length() ?: 0)).map { t!!.getJSONObject(it).toTrack() }.associateBy { it.id }
    return ids.mapNotNull { by[it] }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(pc: PlayerConnection?, onProfile: () -> Unit, onPlaylist: (Long, String) -> Unit, onAddArtists: () -> Unit, onYtSignIn: () -> Unit = {}, onSpSignIn: () -> Unit = {}, onSpOpen: (SpList) -> Unit = {}, onParty: () -> Unit = {}) {
    var createSheet by remember { mutableStateOf(false) }
    var aiSheet by remember { mutableStateOf(false) }
    var lists by remember { mutableStateOf<List<Triple<Long, String, String?>>>(emptyList()) }
    var playlistCounts by remember { mutableStateOf<Map<Long, Int>>(emptyMap()) }
    var playlistError by remember { mutableStateOf(false) }
    var artists by remember { mutableStateOf<List<ArtistItem>>(emptyList()) }
    var chip by remember { mutableStateOf("Playlists") }
    // CI only: open a named library chip, because the chip can sit off the edge of a phone
    LaunchedEffect(CiOpen.tick.intValue) { CiOpen.libChip?.let { c -> chip = c; CiOpen.libChip = null } }
    androidx.activity.compose.BackHandler(enabled = chip != "Playlists") { chip = "Playlists" }
    val ctx = LocalContext.current
    val orderPrefs = remember { ctx.getSharedPreferences("wavy_order", 0) }
    var menuFor by remember { mutableStateOf<Triple<Long, String, String?>?>(null) }
    val scope = rememberCoroutineScope()
    var reloadN by remember { mutableIntStateOf(0) }
    var newDlg by remember { mutableStateOf(false) }
    var renameFor by remember { mutableStateOf<Triple<Long, String, String?>?>(null) }
    var artistRemove by remember { mutableStateOf<ArtistItem?>(null) }
    var unfollowFor by remember { mutableStateOf<Triple<String, String, String?>?>(null) }
    fun applyOrder(l: List<Triple<Long, String, String?>>): List<Triple<Long, String, String?>> {
        val ord = (orderPrefs.getString("pl", "") ?: "").split(",").mapNotNull { it.toLongOrNull() }
        return l.sortedBy { val i = ord.indexOf(it.first); if (i < 0) Int.MAX_VALUE else i }
    }
    fun move(id: Long, d: Int) {
        val cur = lists.toMutableList(); val i = cur.indexOfFirst { it.first == id }; val j = i + d
        if (i < 0 || j < 0 || j >= cur.size) return
        val x = cur.removeAt(i); cur.add(j, x); lists = cur
        orderPrefs.edit().putString("pl", cur.joinToString(",") { it.first.toString() }).apply()
    }
    LaunchedEffect(reloadN) {
        try {
            val s = Api.rpc("profile_stats") as? JSONObject
            val a = s?.optJSONArray("playlists")
            if (a != null) playlistCounts = (0 until a.length()).map { a.getJSONObject(it) }.associate { it.getLong("id") to it.optInt("track_count") }
            playlistError = a == null
            if (a != null) lists = (0 until a.length()).map { a.getJSONObject(it) }.map { Triple(it.getLong("id"), if (it.optBoolean("is_favourite")) "Favourites" else it.optString("name"), if (it.isNull("cover_url")) null else it.optString("cover_url")) }.let { l -> applyOrder(l) }
            artists = (Api.get("user_artists?select=artists(id,name,thumbnail_url)&order=created_at.asc") as? JSONArray)?.let { r ->
                (0 until r.length()).mapNotNull { r.getJSONObject(it).optJSONObject("artists") }.map { ArtistItem(it.optString("id"), it.optString("name"), if (it.isNull("thumbnail_url")) null else it.optString("thumbnail_url")) } } ?: emptyList()
        } catch (e: Exception) { playlistError = true }
    }
    if (createSheet) HpCreateSheet({ createSheet = false }, { newDlg = true }, onSpSignIn, onParty, { aiSheet = true })
    if (aiSheet) AiToolsSheet({ aiSheet = false }, pc)
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var az by remember { mutableStateOf(false) }
    var asList by remember { mutableStateOf(false) }
    val cfgL = androidx.compose.ui.platform.LocalConfiguration.current
    // Portrait keeps the classic list (Ayush: vertical pehle jaisa); landscape defaults to the grid; a manual toggle persists.
    var plList by remember { mutableStateOf(S.b("pl_list", !(cfgL.screenWidthDp > cfgL.screenHeightDp && cfgL.screenWidthDp >= Breakpoints.MEDIUM))) }
    val q = query.trim().lowercase()
    // a marker only this screen has, so the gate can prove the library rather than a screenshot that might be Home
    Box(Modifier.fillMaxSize().semantics { contentDescription = "wavy-library" }.background(if (true) Color.Black else W.Bg)) {
        WallpaperLayer("library")
        LazyColumn(Modifier.align(Alignment.TopCenter).widthIn(max = if (cfgL.screenWidthDp >= Breakpoints.EXPANDED && cfgL.screenWidthDp > cfgL.screenHeightDp) 1080.dp else 800.dp).fillMaxSize().statusBarsPadding().edgeFade(), contentPadding = PaddingValues(bottom = BottomChrome.pad), flingBehavior = hpFling()) {
            col { Row(Modifier.padding(16.dp, 12.dp, 16.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(38, onProfile)
                if (searching) {
                    BasicTextField(query, { query = it }, Modifier.padding(start = 14.dp).weight(1f).clip(RoundedCornerShape(8.dp)).background(Color(0xFF2A2A2A)).padding(12.dp, 9.dp), singleLine = true,
                        textStyle = ts(16), cursorBrush = SolidColor(Color.White))
                    Icon(painterResource(R.drawable.wi_close), null, Modifier.padding(start = 12.dp).size(28.dp).clickable { query = ""; searching = false }, tint = Color.White)
                } else {
                    // One line, never wrapped (18 Dec): at 588 wide the avatar, two brand pills, the search and the add
                    // button left the title about one character of room, and it stacked "Yo / ur / Lib / rar / y" down
                    // the screen. The pills are the least important thing in this row, so on a narrow screen they go
                    // and the title keeps the room.
                    val narrowLib = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 420
                    // 20sp on a narrow screen: one line still cut "Your Library" to "Your Libr..." at 24sp (18 Dec)
                    Text("Your Library", Modifier.padding(start = 14.dp).weight(1f), style = ts(if (narrowLib) 20 else 24, FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (!narrowLib) Row(Modifier.padding(end = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { BrandPill(true, SpAuth.connected) { onSpSignIn() }; BrandPill(false, YtAuth.connected) { onYtSignIn() } }
                    Icon(painterResource(R.drawable.wi_search), null, Modifier.size(30.dp).clickable { searching = true }, tint = Color.White)
                    Icon(painterResource(R.drawable.wi_add), if (chip == "Artists" || chip == "Following") "Add artists" else "New playlist", Modifier.padding(start = 22.dp).size(32.dp).clickable { if (chip == "Artists" || chip == "Following") onAddArtists() else if (true) createSheet = true else newDlg = true }, tint = Color.White)
                }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Playlists", "Artists", "Following", "Downloads", "Ringtones", "Stats").forEach { c -> Text(c, Modifier.clip(RoundedCornerShape(50)).then(if (c == chip) Modifier.background(W.Pink) else if (true) Modifier.glass(RoundedCornerShape(50)) else Modifier.background(Color(0xFF2A2A2A))).liquidPress().clickable { chip = c }.padding(horizontal = 16.dp, vertical = 8.dp), style = ts(14, FontWeight.Medium), maxLines = 1, softWrap = false) }
            }
            if (chip != "Downloads" && chip != "Ringtones" && chip != "Following" && chip != "Stats") Row(Modifier.fillMaxWidth().padding(16.dp, 14.dp, 16.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).clickable { az = !az }, verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.wavy_sort), null, Modifier.size(22.dp), tint = Color.White)
                    Text(if (az) "A-Z" else "Recents", Modifier.padding(start = 12.dp), style = ts(15, FontWeight.Bold))
                }
                if (chip == "Artists") Icon(painterResource(if (asList) R.drawable.grid_view else R.drawable.list), null, Modifier.size(24.dp).clickable { asList = !asList }, tint = Color.White)
                if (chip == "Playlists" && cfgL.screenWidthDp > cfgL.screenHeightDp && cfgL.screenWidthDp >= Breakpoints.MEDIUM) Icon(painterResource(if (plList) R.drawable.grid_view else R.drawable.list), null, Modifier.size(24.dp).clickable { plList = !plList; S.put("pl_list", plList) }, tint = Color.White)
            }
            Spacer(Modifier.height(6.dp)) }
            if (chip == "Playlists" && q.isEmpty()) col { LibTiles(lists.firstOrNull { it.second == "Favourites" }?.first, onPlaylist) { chip = it } }
            if (chip == "India50") col {
                var chart by remember { mutableStateOf<List<Track>?>(null) }
                LaunchedEffect(Unit) { chart = try { LangGuard.filterKeep(loadChart()) } catch (e: Exception) { emptyList() } }
                val cl = chart
                if (cl == null) Text("Loading the chart...", Modifier.padding(24.dp), style = ts(15, color = W.Dim))
                else if (cl.isEmpty()) EmptyCard("The chart is not available right now. Try again later.")
                else {
                    Text("India chart, refreshed through the day; shown in your languages.", Modifier.padding(16.dp, 0.dp, 16.dp, 8.dp), style = ts(12, color = W.Dim))
                    Row(Modifier.padding(16.dp, 4.dp, 16.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${cl.size} songs", Modifier.weight(1f), style = ts(14, color = W.Dim))
                        Text("Play all", Modifier.clip(RoundedCornerShape(50)).background(W.Pink).clickable { playTracks(pc, cl, 0, "Top 50 India") }.padding(20.dp, 9.dp), style = ts(14, FontWeight.SemiBold))
                        ShufflePill { playShuffled(pc, cl, "Top 50 India") }
                    }
                    cl.forEachIndexed { i, t -> TrackRow(t, pc) { playTracks(pc, cl, i, "Top 50 India") } }
                }
            }
            if (chip == "Top 50" || chip == "History") col {
                LaunchedEffect(Unit) { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Recent.load() } }
                val rl = Recent.list
                val tl = if (chip == "Top 50") rl.filter { PlayCount.of(it.id) > 0 }.sortedByDescending { PlayCount.of(it.id) }.take(50) else rl
                if (tl.isEmpty()) EmptyCard("Nothing here yet. Play some songs and they show up.")
                else {
                    Row(Modifier.padding(16.dp, 4.dp, 16.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${tl.size} songs", Modifier.weight(1f), style = ts(14, color = W.Dim))
                        Text("Play all", Modifier.clip(RoundedCornerShape(50)).background(W.Pink).clickable { playTracks(pc, tl, 0, chip) }.padding(20.dp, 9.dp), style = ts(14, FontWeight.SemiBold))
                        ShufflePill { playShuffled(pc, tl, chip) }
                    }
                    tl.forEachIndexed { i, t -> TrackRow(t, pc) { playTracks(pc, tl, i, chip) } }
                }
            } else if (chip == "Following") col {
                var fv by remember { mutableStateOf(0) }
                LaunchedEffect(followedArtistIds()) {
                    // pull the server's follow rows into the local flags so follows made on his other device show here too (Ayush Dec 4: follow must be real)
                    if (Api.signedIn && Api.uid.isNotEmpty()) try {
                        val rows = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Api.get("user_artists?user_id=eq." + Api.uid + "&select=artist_id") as? org.json.JSONArray }
                        rows?.let { r -> for (i in 0 until r.length()) { val id = r.optJSONObject(i)?.optString("artist_id") ?: continue; if (id.isNotBlank() && !S.b("follow_" + id, true)) S.put("follow_" + id, true) }; fv++ }
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { }
                    // artists followed from the Home shelf in older builds were saved without a name; fetch it once
                    val miss = followedArtistIds().filter { S.s("fname_$it").isBlank() }
                    if (miss.isNotEmpty()) { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { miss.forEach { id -> try { com.metrolist.innertube.YouTube.artist(id).getOrNull()?.let { r -> S.put("fname_$id", r.artist.title); r.artist.thumbnail?.let { S.put("fthumb_$id", it) } } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { } } }; fv++ }
                }
                val fl = fv.let { followedArtistIds().map { Triple(it, S.s("fname_$it"), S.s("fthumb_$it").ifBlank { null }) }.filter { it.second.isNotBlank() } }
                if (fl.isEmpty()) EmptyCard("Artists you follow show here. Open an artist and tap Follow. Their popular songs get extra weight in your picks.")
                else fl.forEach { (id, nm, th) -> Row(Modifier.fillMaxWidth().combinedClickable(onClick = { ArtistNav.open?.invoke(id, nm) }, onLongClick = { unfollowFor = Triple(id, nm, th) }).padding(16.dp, 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Cover(th, 64.dp, 32)
                    Column(Modifier.padding(start = 16.dp)) { Text(nm, style = ts(17, FontWeight.SemiBold), maxLines = 1); Text("Following · hold to unfollow", style = ts(14, color = W.Dim)) } } }
            } else if (chip == "Stats") col { StatsTab(pc) } else if (chip == "Ringtones") col { TonesTab() } else if (chip == "Downloads") col {
                val dls by (WDl.util?.downloads ?: kotlinx.coroutines.flow.MutableStateFlow(emptyMap())).collectAsState()
                val ids = WDl.doneIds(dls)
                val tl by produceState(emptyList<Track>(), ids) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { ids.mapNotNull { WDl.toTrack(it) } } }
                if (tl.isEmpty()) EmptyCard(run {
                    val act = dls.values.count { it.state != androidx.media3.exoplayer.offline.Download.STATE_COMPLETED && it.state != androidx.media3.exoplayer.offline.Download.STATE_FAILED && it.state != androidx.media3.exoplayer.offline.Download.STATE_REMOVING }
                    val bad = dls.values.count { it.state == androidx.media3.exoplayer.offline.Download.STATE_FAILED }
                    if (act > 0) "$act song(s) still downloading. They show here when finished." else if (bad > 0) "$bad download(s) failed. Open the song, tap the tune icon and choose Download to try again." else "Open a song in the player, tap the tune icon and choose Download. Downloaded songs play offline."
                })
                else {
                    Row(Modifier.padding(16.dp, 4.dp, 16.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${tl.size} downloaded", Modifier.weight(1f), style = ts(14, color = W.Dim))
                        Text("Play all", Modifier.clip(RoundedCornerShape(50)).background(W.Pink).clickable { playTracks(pc, tl, 0, "Downloads") }.padding(20.dp, 9.dp), style = ts(14, FontWeight.SemiBold))
                        ShufflePill { playShuffled(pc, tl, "Downloads") }
                    }
                    tl.forEachIndexed { i, t -> TrackRow(t, pc) { playTracks(pc, tl, i, "Downloads") } }
                }
            } else if (chip == "Playlists") {
                val plShown = (if (az) lists.sortedBy { it.second.lowercase() } else lists).filter { q.isEmpty() || it.second.lowercase().contains(q) }
                if (plList) plShown.forEach { (id, name, cover) -> col {
                    Row(Modifier.fillMaxWidth().then(if (true) Modifier.padding(horizontal = 12.dp, vertical = 4.dp).hpRise(0).glass(RoundedCornerShape(18.dp), 0.8f).pressScale() else Modifier).combinedClickable(onClick = { onPlaylist(id, name) }, onLongClick = { menuFor = Triple(id, name, cover) }).then(if (true) Modifier.padding(horizontal = 10.dp, vertical = 8.dp) else Modifier.padding(horizontal = 16.dp, vertical = 7.dp)), verticalAlignment = Alignment.CenterVertically) {
                        if (cover != null) Cover(cover, 64.dp, 12) else Box(Modifier.size(64.dp).clip(RoundedCornerShape(12.dp)).background(W.Grad), contentAlignment = Alignment.Center) {
                            Icon(painterResource(R.drawable.wi_heart_filled), null, Modifier.size(30.dp), tint = Color.White) }
                        Column(Modifier.weight(1f).padding(start = 16.dp)) { Text(name, style = ts(17, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis); Text("${playlistCounts[id] ?: 0} songs", style = ts(14, color = W.Dim)) }
                    } } }
                else col {
                    val plCols = Breakpoints.playlistCols(androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp)
                    plShown.chunked(plCols).forEach { rowPl ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            rowPl.forEach { (id, name, cover) ->
                                Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).liquidPress().combinedClickable(onClick = { onPlaylist(id, name) }, onLongClick = { menuFor = Triple(id, name, cover) })) {
                                    if (cover != null) coil3.compose.AsyncImage(cover, null, Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(14.dp)).background(Brush.linearGradient(listOf(Color(0xFF1E1E22), Color(0xFF131313)))), contentScale = ContentScale.Crop)
                                    else Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(14.dp)).background(W.Grad), contentAlignment = Alignment.Center) { Icon(painterResource(R.drawable.wi_heart_filled), null, Modifier.size(42.dp), tint = Color.White) }
                                    Text(name, Modifier.padding(top = 8.dp), style = ts(15, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${playlistCounts[id] ?: 0} songs", Modifier.padding(top = 1.dp, bottom = 6.dp), style = ts(13, color = W.Dim))
                                }
                            }
                            repeat(plCols - rowPl.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
                if (lists.size > 1) col { Text("Hold a playlist to move or delete it", Modifier.padding(20.dp, 6.dp), style = ts(13, color = W.Dim)) }
                val savedRevision = SavedPlaylists.revision
                val savedLists = SavedPlaylists.all().filter { q.isEmpty() || it.name.lowercase().contains(q) }
                if (savedLists.isNotEmpty()) col { Text("Saved playlists", Modifier.padding(16.dp, 20.dp, 16.dp, 8.dp), style = ts(22, FontWeight.Bold)) }
                savedLists.forEach { saved -> col {
                    Row(Modifier.fillMaxWidth().clickable { SavedPlaylistNav.open?.invoke(saved, false) }.padding(16.dp, 7.dp), verticalAlignment = Alignment.CenterVertically) {
                        Cover(saved.cover, 64.dp, 12)
                        Column(Modifier.weight(1f).padding(start = 16.dp)) {
                            Text(saved.name, style = ts(17, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(saved.count ?: "Saved playlist", style = ts(14, color = W.Dim))
                        }
                    }
                } }

                col {
                    val ytEpoch = YtAuth.epoch
                    var ytLists by remember { mutableStateOf(YtAuth.cachedPlaylists()) }
                    var ytFailed by remember { mutableStateOf(false) }
                    LaunchedEffect(ytEpoch, reloadN) {
                        YtAuth.restore()
                        if (YtAuth.connected) ytLists = try { val l = YtAuth.loadPlaylists(); ytFailed = false; l } catch (e: Exception) { ytFailed = true; YtAuth.cachedPlaylists() }
                    }
                    if (q.isEmpty() && (YtAuth.connected || false)) Row(Modifier.fillMaxWidth().padding(16.dp, 20.dp, 16.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("YouTube", Modifier.weight(1f), style = ts(22, FontWeight.Bold))
                        if (YtAuth.connected) Text("Disconnect", Modifier.clickable { YtAuth.signOut() }.padding(8.dp), style = ts(13, color = W.Dim))
                    }
                    if (!YtAuth.connected) { if (q.isEmpty() && false) Row(Modifier.fillMaxWidth().padding(16.dp, 0.dp).glass(RoundedCornerShape(16.dp), 0.8f).clickable { onYtSignIn() }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(painterResource(R.drawable.wi_add), null, Modifier.size(26.dp), tint = W.Pink)
                        Column(Modifier.padding(start = 14.dp)) {
                            Text("Sign in with Google", style = ts(16, FontWeight.SemiBold))
                            Text("Your YouTube playlists show here. The login stays encrypted on this phone.", style = ts(12, color = W.Dim))
                        }
                    } } else {
                        if (YtAuth.accountName.isNotBlank() && q.isEmpty()) Text(YtAuth.accountName + (if (YtAuth.accountEmail.isNotBlank()) "  ·  " + YtAuth.accountEmail else ""), Modifier.padding(16.dp, 0.dp, 16.dp, 6.dp), style = ts(12, color = W.Dim))
                        if (ytLists.isEmpty()) Text(if (ytFailed) "Could not load your YouTube playlists. Check your connection, or sign in again." else "Loading your YouTube playlists...", Modifier.padding(16.dp, 6.dp).clickable { reloadN++ }, style = ts(14, color = if (ytFailed) W.Pink else W.Dim))
                        ytLists.filter { q.isEmpty() || it.name.lowercase().contains(q) }.forEach { saved -> Row(Modifier.fillMaxWidth().clickable { SavedPlaylistNav.open?.invoke(saved, true) }.padding(16.dp, 7.dp), verticalAlignment = Alignment.CenterVertically) {
                            Cover(saved.cover, 64.dp, 12)
                            Column(Modifier.weight(1f).padding(start = 16.dp)) {
                                Text(saved.name, style = ts(17, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text((saved.count ?: "Playlist") + "  ·  YouTube", style = ts(14, color = W.Dim))
                            }
                        } }
                    }
                }
                col {
                    val spEpoch = SpAuth.epoch
                    var spLists by remember { mutableStateOf(SpAuth.cachedPlaylists()) }
                    var spFailed by remember { mutableStateOf(false) }
                    LaunchedEffect(spEpoch, reloadN) {
                        SpAuth.restore()
                        if (SpAuth.connected) spLists = try { val l = SpAuth.loadPlaylists(); spFailed = false; l } catch (e: Exception) { spFailed = true; SpAuth.cachedPlaylists() }
                    }
                    if (q.isEmpty() && (SpAuth.connected || false)) Row(Modifier.fillMaxWidth().padding(16.dp, 20.dp, 16.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Linked playlists", Modifier.weight(1f), style = ts(22, FontWeight.Bold))
                        if (SpAuth.connected) Text("Disconnect", Modifier.clickable { SpAuth.signOut(); spLists = emptyList() }.padding(8.dp), style = ts(13, color = W.Dim))
                    }
                    if (!SpAuth.connected) { if (q.isEmpty() && false) Row(Modifier.fillMaxWidth().padding(16.dp, 0.dp).glass(RoundedCornerShape(16.dp), 0.8f).clickable { onSpSignIn() }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(painterResource(R.drawable.wi_add), null, Modifier.size(26.dp), tint = W.Pink)
                        Column(Modifier.padding(start = 14.dp)) {
                            Text("Sign in with Spotify", style = ts(16, FontWeight.SemiBold))
                            Text("Your playlists and liked songs show here. The login stays encrypted on this phone.", style = ts(12, color = W.Dim))
                        }
                    } } else {
                        if (SpAuth.name.isNotBlank() && q.isEmpty()) Text(SpAuth.name, Modifier.padding(16.dp, 0.dp, 16.dp, 6.dp), style = ts(12, color = W.Dim))
                        if (spLists.isEmpty()) Text(if (spFailed) "Could not load your playlists. Check your connection, or sign in again." else "Loading your playlists...", Modifier.padding(16.dp, 6.dp).clickable { reloadN++ }, style = ts(14, color = W.Dim))
                        spLists.filter { q.isEmpty() || it.name.lowercase().contains(q) }.forEach { sp -> Row(Modifier.fillMaxWidth().clickable { onSpOpen(sp) }.padding(16.dp, 7.dp), verticalAlignment = Alignment.CenterVertically) {
                            Cover(sp.cover, 64.dp, 12)
                            Column(Modifier.weight(1f).padding(start = 16.dp)) {
                                Text(sp.name, style = ts(17, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(if (sp.count > 0) "${sp.count} songs" else "Playlist", style = ts(14, color = W.Dim))
                            }
                        } }
                    }
                }
                if (q.isEmpty()) col {
                    LaunchedEffect(Unit) { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Recent.load() } }
                    val rl = Recent.list.take(8)
                    if (rl.isNotEmpty()) {
                        Text("Recently played", Modifier.padding(16.dp, 20.dp, 16.dp, 6.dp), style = ts(22, FontWeight.Bold))
                        rl.forEachIndexed { i, t -> TrackRow(t, pc) { playTracks(pc, rl, i, "Recently played") } }
                    }
                }
                if (playlistError) col { if (true) LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(6000); reloadN++ } }; Text("Could not load playlists. Retrying... tap to retry now.", Modifier.padding(20.dp).clickable { reloadN++ }, style = ts(14, color = W.Pink)) }
                if (lists.isEmpty() && savedLists.isEmpty() && !playlistError) col { Text("Songs you like (the heart) land in Favourites. Playlists you add show here.", Modifier.padding(24.dp), style = ts(15, color = W.Dim)) }
            } else col {
                val shown = (if (az) artists.sortedBy { it.name.lowercase() } else artists).filter { q.isEmpty() || it.name.lowercase().contains(q) }
                if (asList) {
                    shown.forEach { a -> Row(Modifier.fillMaxWidth().combinedClickable(onClick = { ArtistNav.open?.invoke(a.id, a.name) }, onLongClick = { artistRemove = a }).padding(16.dp, 7.dp), verticalAlignment = Alignment.CenterVertically) {
                        Cover(a.thumb, 64.dp, 32)
                        Column(Modifier.padding(start = 16.dp)) { Text(a.name, style = ts(17, FontWeight.SemiBold), maxLines = 1); Text("Artist · hold to remove", style = ts(14, color = W.Dim)) } } }
                    Row(Modifier.fillMaxWidth().clickable(onClick = onAddArtists).padding(16.dp, 7.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(64.dp).clip(CircleShape).background(Color(0xFF2A2A2A)), contentAlignment = Alignment.Center) { Icon(painterResource(R.drawable.wi_add), null, Modifier.size(28.dp), tint = Color(0xFFBDB8C4)) }
                        Text("Add artists", Modifier.padding(start = 16.dp), style = ts(17, FontWeight.SemiBold)) }
                } else {
                    val cells = shown.map { it as ArtistItem? } + listOf<ArtistItem?>(null)
                    cells.chunked(Breakpoints.tileCols(androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp)).forEach { row ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            row.forEach { a ->
                                if (a != null) Column(Modifier.weight(1f).rowEnter().combinedClickable(onClick = { ArtistNav.open?.invoke(a.id, a.name) }, onLongClick = { artistRemove = a })) { Cover(a.thumb, 108.dp, 54, Modifier.align(Alignment.CenterHorizontally))
                                    Text(a.name, Modifier.padding(top = 8.dp), style = ts(16), maxLines = 2); Text("Artist", style = ts(14, color = W.Dim)) }
                                else Column(Modifier.weight(1f).clickable(onClick = onAddArtists)) {
                                    Box(Modifier.size(108.dp).align(Alignment.CenterHorizontally).clip(CircleShape).background(Color(0xFF2A2A2A)), contentAlignment = Alignment.Center) { Icon(painterResource(R.drawable.wi_add), null, Modifier.size(36.dp), tint = Color(0xFFBDB8C4)) }
                                    Text("Add artists", Modifier.padding(top = 8.dp), style = ts(16)) }
                            }
                            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }

    var spImport by remember { mutableStateOf(false) }
    if (spImport) SpotifyImportDialog(onClose = { spImport = false; newDlg = false }, onDone = { reloadN++ })
    var ytImport by remember { mutableStateOf(false) }
    if (ytImport) YtImportDialog(onClose = { ytImport = false; newDlg = false }, onDone = { reloadN++ })
    if (newDlg || renameFor != null) {
        val editing = renameFor
        var nm by remember(editing) { mutableStateOf(editing?.second ?: "") }
        val close = { newDlg = false; renameFor = null }
        androidx.compose.ui.window.Dialog(onDismissRequest = close) {
            Column(Modifier.fillMaxWidth().glassSolid(RoundedCornerShape(24.dp)).padding(22.dp)) {
                Text(if (editing == null) "New playlist" else "Rename playlist", style = ts(20, FontWeight.Bold))
                Row(Modifier.padding(top = 16.dp).fillMaxWidth().glass(RoundedCornerShape(14.dp), 0.8f).padding(horizontal = 14.dp, vertical = 12.dp)) {
                    BasicTextField(nm, { nm = it.take(60) }, Modifier.fillMaxWidth(), singleLine = true, textStyle = ts(16), cursorBrush = SolidColor(W.Pink),
                        decorationBox = { inner -> if (nm.isEmpty()) Text("Playlist name", style = ts(16, color = Color(0x99FFFFFF))); inner() })
                }
                if (editing == null) Text("Import from Spotify", Modifier.padding(top = 14.dp).clip(RoundedCornerShape(50)).clickable { spImport = true }.padding(vertical = 6.dp), style = ts(14, FontWeight.Medium, W.Pink))
                if (editing == null) Text("Import from YouTube", Modifier.padding(top = 2.dp).clip(RoundedCornerShape(50)).clickable { ytImport = true }.padding(vertical = 6.dp), style = ts(14, FontWeight.Medium, W.Pink))
                Row(Modifier.padding(top = 18.dp).fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Text("Cancel", Modifier.clip(RoundedCornerShape(50)).clickable(onClick = close).padding(horizontal = 16.dp, vertical = 10.dp), style = ts(15, FontWeight.Medium, Color(0xFFCFC8D9)))
                    Text(if (editing == null) "Create" else "Save", Modifier.padding(start = 8.dp).clip(RoundedCornerShape(50)).background(if (nm.isBlank()) Color(0x33FFFFFF) else W.Pink).clickable(enabled = nm.isNotBlank()) {
                        val name = nm.trim(); close()
                        scope.launch {
                            try {
                                if (editing == null) PlaylistApi.create(name)
                                else Api.patch("playlists?id=eq.${editing.first}", JSONObject().put("name", name))
                                reloadN++
                            } catch (e: ApiError) { Toast.makeText(ctx, e.message ?: "Could not save. Try again.", Toast.LENGTH_LONG).show() }
                            catch (e: Exception) { Toast.makeText(ctx, "Could not save. Try again.", Toast.LENGTH_SHORT).show() }
                        }
                    }.padding(horizontal = 18.dp, vertical = 10.dp), style = ts(15, FontWeight.SemiBold))
                }
            }
        }
    }

    artistRemove?.let { a ->
        androidx.compose.ui.window.Dialog(onDismissRequest = { artistRemove = null }) {
            Column(Modifier.fillMaxWidth().glassSolid(RoundedCornerShape(24.dp)).padding(22.dp)) {
                Text("Remove artist?", style = ts(20, FontWeight.Bold))
                Text(a.name + " leaves your Artists list. Their songs stay in your playlists.", Modifier.padding(top = 10.dp), style = ts(14, color = Color(0xFFB9B2C4)))
                Row(Modifier.padding(top = 18.dp).fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Text("Cancel", Modifier.clip(RoundedCornerShape(50)).clickable { artistRemove = null }.padding(horizontal = 16.dp, vertical = 10.dp), style = ts(15, FontWeight.Medium, Color(0xFFCFC8D9)))
                    Text("Remove", Modifier.padding(start = 8.dp).clip(RoundedCornerShape(50)).background(W.Pink).clickable {
                        artistRemove = null
                        scope.launch { try { if (unfollowArtist(a.id)) reloadN++ else Toast.makeText(ctx, "Could not remove. Try again.", Toast.LENGTH_SHORT).show() } catch (e: Exception) { Toast.makeText(ctx, "Could not remove. Try again.", Toast.LENGTH_SHORT).show() } }
                    }.padding(horizontal = 18.dp, vertical = 10.dp), style = ts(15, FontWeight.SemiBold))
                }
            }
        }
    }
    unfollowFor?.let { (id, nm, _) ->
        androidx.compose.ui.window.Dialog(onDismissRequest = { unfollowFor = null }) {
            Column(Modifier.fillMaxWidth().glassSolid(RoundedCornerShape(24.dp)).padding(22.dp)) {
                Text("Unfollow artist?", style = ts(20, FontWeight.Bold))
                Text(nm + " leaves your Following list.", Modifier.padding(top = 10.dp), style = ts(14, color = Color(0xFFB9B2C4)))
                Row(Modifier.padding(top = 18.dp).fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Text("Cancel", Modifier.clip(RoundedCornerShape(50)).clickable { unfollowFor = null }.padding(horizontal = 16.dp, vertical = 10.dp), style = ts(15, FontWeight.Medium, Color(0xFFCFC8D9)))
                    Text("Unfollow", Modifier.padding(start = 8.dp).clip(RoundedCornerShape(50)).background(W.Pink).clickable {
                        S.put("follow_" + id, false); unfollowFor = null; reloadN++
                        scope.launch { try { unfollowArtist(id) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { } }   // local flag off + server row off, so it stays unfollowed on every device
                    }.padding(horizontal = 18.dp, vertical = 10.dp), style = ts(15, FontWeight.SemiBold))
                }
            }
        }
    }
    menuFor?.let { m ->
        androidx.compose.ui.window.Dialog(onDismissRequest = { menuFor = null }) {
            Column(Modifier.fillMaxWidth().glassSolid(RoundedCornerShape(24.dp)).padding(vertical = 14.dp)) {
                Text(m.second, Modifier.padding(20.dp, 6.dp, 20.dp, 10.dp), style = ts(18, FontWeight.SemiBold), maxLines = 1)
                if (m.second != "Favourites") Text("Rename", Modifier.fillMaxWidth().clickable { renameFor = m; menuFor = null }.padding(20.dp, 14.dp), style = ts(16))
                Text("Move up", Modifier.fillMaxWidth().clickable { move(m.first, -1); menuFor = null }.padding(20.dp, 14.dp), style = ts(16))
                Text("Move down", Modifier.fillMaxWidth().clickable { move(m.first, 1); menuFor = null }.padding(20.dp, 14.dp), style = ts(16))
                if (m.second != "Favourites") Text("Delete playlist", Modifier.fillMaxWidth().clickable {
                    val id = m.first; menuFor = null
                    scope.launch { try { Api.delete("playlists?id=eq.$id"); lists = lists.filter { it.first != id } } catch (e: Exception) { } }
                }.padding(20.dp, 14.dp), style = ts(16, color = Color(0xFFFF6B6B)))
            }
        }
    }
}

// Player strip shown on top of the Favourites page.
@Composable
fun FavPlayer(pc: PlayerConnection) {
    val meta by pc.mediaMetadata.collectAsState()
    val playing by pc.isPlaying.collectAsState()
    var pos by remember { mutableLongStateOf(0L) }
    LaunchedEffect(meta?.id) { while (true) { pos = pc.player.currentPosition; kotlinx.coroutines.delay(500) } }
    val m = meta ?: return
    val dur = (pc.player.duration.takeIf { it > 0 } ?: (m.duration * 1000L)).coerceAtLeast(1)
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp).glass(RoundedCornerShape(18.dp)).padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            coil3.compose.AsyncImage(m.thumbnailUrl, null, Modifier.size(72.dp).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(m.title, style = ts(18, FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(m.artists.joinToString { it.name }, style = ts(14, color = W.Dim), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(painterResource(R.drawable.wavy_prev), null, Modifier.size(34.dp).clickable { pc.seekToPrevious() }, tint = Color.White)
            Box(Modifier.padding(horizontal = 8.dp).size(48.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color.White).clickable { if (pc.player.isPlaying) pc.player.pause() else pc.player.play() }, contentAlignment = Alignment.Center) {
                Icon(painterResource(if (playing) R.drawable.wavy_pause else R.drawable.wavy_play), null, Modifier.size(26.dp), tint = Color.Black) }
            Icon(painterResource(R.drawable.wavy_next), null, Modifier.size(34.dp).clickable { pc.seekToNext() }, tint = Color.White)
        }
        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxWidth().height(3.dp).background(Color(0x55FFFFFF))) { Box(Modifier.fillMaxWidth((pos.toFloat() / dur).coerceIn(0f, 1f)).fillMaxHeight().background(W.Pink)) }
    }
}

/** Endless list for one language: backend chart first (Most viewed) or fresh searches (Latest), then older famous songs from YouTube Music, deduped, paged with continuation tokens. */
class LangPager(val code: String, val title: String, val latest: Boolean) {
    val seen = HashSet<String>()
    private var off = 0; private var backendDone = latest
    private var cont: String? = null; private var qi = 0
    private val queries: List<String> = (if (latest) listOf("new $title songs 2026", "latest $title songs", "$title new releases") else emptyList()) +
        listOf("best $title songs of all time", "$title evergreen hits", "top $title songs 2025", "$title hit songs 2024", "$title old classics", "$title hit songs 2023", "$title superhit songs 2022", "$title songs 2021", "$title songs 2020", "$title hits 2019", "$title hits 2018", "$title hits 2017", "$title hits 2016", "$title hits 2015")
    var exhausted = false
    suspend fun more(): List<Track> {
        val out = ArrayList<Track>()
        var guard = 0
        while (out.size < 15 && !exhausted && guard++ < 6) {
            var got: List<Track> = emptyList()
            if (!backendDone) {
                got = try { (Api.rpc("language_top", JSONObject().put("p_lang", code).put("p_limit", 30).put("p_offset", off)) as? JSONArray).tracks() } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; emptyList() }
                off += 30; if (got.size < 30) backendDone = true
            } else {
                val r = withContext(Dispatchers.IO) {
                    try {
                        val c = cont
                        if (c != null) com.metrolist.innertube.YouTube.searchContinuation(c).getOrNull()?.let { it.items to it.continuation }
                        else if (qi < queries.size) com.metrolist.innertube.YouTube.search(queries[qi++], com.metrolist.innertube.YouTube.SearchFilter.FILTER_SONG).getOrNull()?.let { it.items to it.continuation }
                        else null
                    } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; null }
                }
                if (r == null) { if (cont != null) cont = null else if (qi >= queries.size) exhausted = true }
                else { cont = r.second; got = r.first.mapNotNull { it.asTrack() } }
            }
            got.forEach { if (seen.add(it.id)) out.add(it) }
        }
        return Fame.lift(out)
    }
}

/** Language tile screen: "Most viewed" and "Latest hits" are both endless. */
@Composable
fun LangListScreen(title: String, code: String, pc: PlayerConnection?, onBack: () -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    val pagers = remember(code) { listOf(LangPager(code, title, false), LangPager(code, title, true)) }
    val lists = remember(code) { listOf(mutableStateListOf<Track>(), mutableStateListOf<Track>()) }
    var loading by remember { mutableStateOf(false) }
    val state = rememberLazyListState()
    WatchScroll(state.isScrollInProgress)
    val pager = pagers[tab]; val l = lists[tab]
    LaunchedEffect(tab, l.size) {
        if (loading || pager.exhausted) return@LaunchedEffect
        val last = state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
        if (l.isEmpty() || last >= l.size - 6) { loading = true; try { l.addAll(pager.more()) } finally { loading = false } }
    }
    LaunchedEffect(tab) { snapshotFlow { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { last ->
        if (!loading && !pager.exhausted && l.isNotEmpty() && last >= l.size - 6) { loading = true; try { l.addAll(pager.more()) } finally { loading = false } } } }
    val name = if (tab == 0) "Most viewed in $title" else "Latest $title hits"
    Box(Modifier.fillMaxSize().background(W.Bg)) {
        Column(Modifier.fillMaxSize()) {
            BackBar(title, onBack)
            Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf("Most viewed", "Latest hits").forEachIndexed { i, s ->
                    Text(s, Modifier.then(if (tab == i) Modifier.clip(RoundedCornerShape(50)).background(W.Pink) else Modifier.glass(RoundedCornerShape(50), 0.8f)).clickable { tab = i }.padding(horizontal = 18.dp, vertical = 9.dp), style = ts(14, FontWeight.Medium))
                }
            }
            if (l.isEmpty()) Text(if (pager.exhausted) "Nothing here yet." else "Loading...", Modifier.padding(24.dp), style = ts(15, color = W.Dim))
            else LazyColumn(Modifier.edgeFade(), state = state, contentPadding = PaddingValues(bottom = BottomChrome.pad), flingBehavior = hpFling()) {
                col { Row(Modifier.padding(20.dp, 8.dp, 20.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(name, Modifier.weight(1f), style = ts(14, color = W.Dim))
                    Text("Play all", Modifier.clip(RoundedCornerShape(50)).background(W.Pink).clickable { playTracks(pc, l.toList(), 0, name) }.padding(20.dp, 9.dp), style = ts(14, FontWeight.SemiBold)) } }
                l.forEachIndexed { i, t -> col { TrackRow(t, pc) { playTracks(pc, l.toList(), i, name) } } }
                if (loading) col { Text("Loading more...", Modifier.padding(20.dp), style = ts(13, color = W.Dim)) }
            }
        }
    }
}

@Composable
fun EmptyCard(text: String) = if (!hpEnh()) Text(text, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).glass(RoundedCornerShape(20.dp), 0.8f).padding(20.dp), style = ts(15, color = W.Dim)) else Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).glass(RoundedCornerShape(24.dp), 0.8f).padding(horizontal = 22.dp, vertical = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Box(Modifier.size(52.dp).clip(CircleShape).background(W.Pink.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) { Text("\u266A", style = ts(24, FontWeight.Bold, W.Pink)) }
    Spacer(Modifier.height(14.dp))
    Text(text, style = ts(15, color = W.Dim), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
}


/** Last successful list per screen, kept in memory so reopening a playlist, chart or album is instant. */
object ListCache {
    private val m = java.util.concurrent.ConcurrentHashMap<String, List<Track>>()
    fun get(k: String): List<Track>? = m[k]
    fun put(k: String, v: List<Track>) { if (v.isNotEmpty()) m[k] = v }
    fun clear() = m.clear()
}

/** Placeholder rows while a list loads: the shape of the screen, not the word "Loading". */
@Composable
fun ListSkeleton(rows: Int = 9) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        repeat(rows) {
            Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(52.dp).clip(RoundedCornerShape(10.dp)).background(Color(0x1AFFFFFF)))
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Box(Modifier.fillMaxWidth(0.62f).height(12.dp).clip(RoundedCornerShape(50)).background(Color(0x1AFFFFFF)))
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.fillMaxWidth(0.38f).height(10.dp).clip(RoundedCornerShape(50)).background(Color(0x12FFFFFF)))
                }
            }
        }
    }
}
