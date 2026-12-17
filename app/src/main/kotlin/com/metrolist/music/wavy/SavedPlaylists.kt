// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import com.metrolist.innertube.YouTube
import com.metrolist.innertube.models.PlaylistItem
import com.wavy.music.playback.PlayerConnection
import com.wavy.music.playback.queues.YouTubePlaylistQueue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** Saved public playlists are device-local, separated by Wavy account. No cookies or sessions. */
data class SavedPlaylist(val id: String, val name: String, val cover: String?, val count: String?)
object SavedPlaylists {
    var revision by mutableIntStateOf(0)
        private set
    private fun key() = "saved_playlists_" + Api.uid
    fun all(): List<SavedPlaylist> = try {
        val a = JSONArray(S.s(key(), "[]"))
        (0 until a.length()).map { a.getJSONObject(it) }.map {
            SavedPlaylist(it.getString("id"), it.getString("name"), it.optString("cover").takeIf(String::isNotBlank), it.optString("count").takeIf(String::isNotBlank))
        }
    } catch (_: Exception) { emptyList() }
    fun toggle(p: PlaylistItem) {
        val id = p.id.removePrefix("VL")
        val old = all()
        write(if (old.any { it.id == id }) old.filterNot { it.id == id } else old + SavedPlaylist(id, p.title, p.thumbnail, p.songCountText))
    }
    fun remove(id: String) = write(all().filterNot { it.id == id })
    private fun write(rows: List<SavedPlaylist>) {
        val a = JSONArray()
        rows.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("cover", it.cover.orEmpty()).put("count", it.count.orEmpty())) }
        S.put(key(), a.toString()); revision++
    }
}

@Composable
fun SavedPlaylistScreen(p: SavedPlaylist, pc: PlayerConnection?, fromYouTube: Boolean = false, onBack: () -> Unit) {
    var songs by remember(p.id) { mutableStateOf<List<com.metrolist.innertube.models.SongItem>>(emptyList()) }
    var continuation by remember(p.id) { mutableStateOf<String?>(null) }
    var busy by remember(p.id) { mutableStateOf(true) }
    var error by remember(p.id) { mutableStateOf(false) }
    var retry by remember(p.id) { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    // "Downloaded only" (Main, 17 Dec): a playlist is often wanted offline, and the phone's own downloads are the
    // honest list of what will really play without a network. The filter never changes what the playlist is, only what
    // this screen shows and what Play all starts from.
    var onlyDl by remember(p.id) { mutableStateOf(false) }
    val dlsNow by (WDl.util?.downloads ?: kotlinx.coroutines.flow.MutableStateFlow(emptyMap())).collectAsState()
    val doneNow = WDl.doneIds(dlsNow)
    val shown = if (onlyDl) songs.filter { it.id in doneNow } else songs
    fun play(index: Int) {
        val track = shown.getOrNull(index)?.asTrack() ?: return
        if (PartyState.active && PartyState.pid != null) PartyBridge.route(track)
        // with the filter on, the queue has to be the filtered list, or the index would point at a different song
        else if (onlyDl) playTracks(pc, shown.mapNotNull { it.asTrack() }, index, p.name + " (downloaded)")
        else pc?.playQueue(YouTubePlaylistQueue(p.id, p.name, songs, continuation, index))
    }
    LaunchedEffect(p.id, retry) {
        busy = true; error = false
        try {
            val result = withContext(Dispatchers.IO) { YouTube.playlist(p.id).getOrThrow() }
            songs = result.songs; continuation = result.songsContinuation
        } catch (_: Exception) { error = true }
        busy = false
    }
    androidx.activity.compose.BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().background(W.Bg)) {
        BackBar(p.name, onBack)
        LazyColumn(Modifier.edgeFade(), contentPadding = PaddingValues(bottom = BottomChrome.pad), flingBehavior = hpFling()) {
            item { Row(Modifier.padding(18.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Cover(p.cover, 92.dp, 16)
                Column {
                    Text(p.count ?: "Saved playlist", style = ts(14, color = W.Dim))
                    Text(if (fromYouTube) "From your YouTube account" else "Saved on this device", style = ts(12, color = W.Dim))
                    if (!fromYouTube) Text("Remove from Library", Modifier.clickable { SavedPlaylists.remove(p.id); onBack() }.padding(vertical = 8.dp), style = ts(13, color = W.Pink))
                }
            } }
            if (songs.isNotEmpty()) item {
                Row(Modifier.padding(18.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text("Play all", Modifier.clipForPlaylist().clickable {
                        play(0)
                    }.padding(18.dp, 10.dp), style = ts(15, FontWeight.SemiBold))
                    if (doneNow.isNotEmpty()) {
                        Text(if (onlyDl) "Downloaded only" else "Downloaded", Modifier.padding(start = 10.dp)
                            .then(if (onlyDl) Modifier.background(W.Pink, RoundedCornerShape(50)) else Modifier.border(1.dp, W.Pink, RoundedCornerShape(50)))
                            .clickable { onlyDl = !onlyDl }.padding(16.dp, 8.dp), style = ts(14, FontWeight.SemiBold))
                    }
                }
                if (onlyDl && shown.isEmpty()) Text("Nothing in this playlist is downloaded yet.", Modifier.padding(horizontal = 18.dp, vertical = 6.dp), style = ts(14, color = W.Dim))
            }
            itemsIndexed(shown, key = { i, s -> s.id + i }) { i, song ->
                song.asTrack()?.let { t -> TrackRow(t, pc) {
                    play(i)
                } }
            }
            if (busy) item { Text("Loading...", Modifier.padding(20.dp), style = ts(14, color = W.Dim)) }
            if (error) item { Text("Could not load playlist. Tap to retry.", Modifier.padding(20.dp).clickable { retry++ }, style = ts(14, color = W.Pink)) }
            if (!busy && !error && songs.isEmpty()) item { Text("No available songs in this playlist.", Modifier.padding(20.dp), style = ts(14, color = W.Dim)) }
            if (continuation != null && !busy) item {
                Text("Load more", Modifier.padding(20.dp).clickable {
                    scope.launch {
                        busy = true
                        try {
                            val page = withContext(Dispatchers.IO) { YouTube.playlistContinuation(continuation!!).getOrThrow() }
                            songs = (songs + page.songs).distinctBy { it.id }; continuation = page.continuation
                        } catch (_: Exception) { error = true }
                        busy = false
                    }
                }, style = ts(14, color = W.Pink))
            }
        }
    }
}
private fun Modifier.clipForPlaylist() = this.background(W.Pink, RoundedCornerShape(50))

object SavedPlaylistNav { var open: ((SavedPlaylist, Boolean) -> Unit)? = null }

/** A YouTube playlist link opened from outside the app: the id the playlist page should load. */
object YtLink { val open = androidx.compose.runtime.mutableStateOf<String?>(null) }
