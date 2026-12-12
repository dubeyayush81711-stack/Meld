// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.metrolist.innertube.YouTube
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Brings a YouTube or YouTube Music playlist into a Wavy playlist.
 *
 * Unlike the Spotify import nothing has to be matched: a YouTube playlist already names the exact videos Wavy plays,
 * so the ids are copied straight across and every song keeps its own recording. The playlist is read page by page
 * through the same music client the rest of the app uses; a private or deleted playlist says so instead of failing
 * silently.
 */
object YtImport {
    const val MAX_TRACKS = 500

    class Fail(val msg: String) : Exception(msg)

    /** Accepts a full link (watch?v=..&list=ID, /playlist?list=ID, youtu.be/..?list=ID), music.youtube.com links, or a bare id. */
    fun parseId(text: String): String? {
        val t = text.trim()
        Regex("[?&]list=([A-Za-z0-9_-]{10,60})").find(t)?.let { return it.groupValues[1] }
        Regex("^([A-Za-z0-9_-]{12,60})$").find(t)?.let { return it.groupValues[1] }
        return null
    }

    class Imported(val name: String, val added: Int, val total: Int)

    /** Reads the playlist, creates a Wavy playlist and adds every song it could write. */
    suspend fun importFrom(link: String, status: (String) -> Unit): Imported {
        val id = parseId(link) ?: throw Fail("That is not a YouTube playlist link.")
        status("Reading the playlist...")
        val page = withContext(Dispatchers.IO) { YouTube.playlist(id).getOrNull() }
            ?: throw Fail("Could not read that playlist. It may be private or removed.")
        val name = page.playlist.title.ifBlank { "YouTube playlist" }
        val ids = LinkedHashSet<String>()
        page.songs.forEach { ids += it.id }
        var cont = page.continuation
        while (cont != null && ids.size < MAX_TRACKS) {
            val next = withContext(Dispatchers.IO) { YouTube.playlistContinuation(cont).getOrNull() } ?: break
            next.songs.forEach { ids += it.id }
            cont = next.continuation
            status("Reading the playlist... ${ids.size} songs")
        }
        val songs = ids.take(MAX_TRACKS)
        if (songs.isEmpty()) throw Fail("That playlist has no songs in it.")

        val pid = try { PlaylistApi.create(name.take(60)) } catch (e: Exception) {
            val why = (e as? ApiError)?.let { if (it.code > 0) "${it.message} (HTTP ${it.code})" else it.message } ?: e.message
            throw Fail("Could not create the playlist: " + (why ?: "no reason from the server"))
        }
        var added = 0
        songs.forEachIndexed { i, sid ->
            status("Adding songs ${i + 1} of ${songs.size}")
            val r = try { PlaylistApi.add(pid, sid) } catch (e: Exception) { PlaylistApi.Added.Failed(e.message ?: "no reason") }
            if (r !is PlaylistApi.Added.Failed) added++
        }
        if (added == 0) {
            try { Api.delete("playlists?id=eq.$pid") } catch (e: Exception) { }
            throw Fail("None of the songs could be added. Try again later.")
        }
        return Imported(name, added, songs.size)
    }
}

@Composable
fun YtImportDialog(onClose: () -> Unit, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    var link by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<YtImport.Imported?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    androidx.compose.ui.window.Dialog(onDismissRequest = { if (!busy) onClose() }) {
        Column(Modifier.fillMaxWidth().glassSolid(RoundedCornerShape(24.dp)).padding(22.dp)) {
            Text("Import from YouTube", style = ts(20, FontWeight.Bold))
            val r = result
            if (r != null) {
                Text("Added ${r.added} of ${r.total} songs to \"${r.name}\".", Modifier.padding(top = 14.dp), style = ts(15, color = Color(0xFFD6CCD3)))
                Row(Modifier.padding(top = 18.dp).fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Text("Done", Modifier.clip(RoundedCornerShape(50)).background(W.Pink).clickable { onDone(); onClose() }.padding(horizontal = 18.dp, vertical = 10.dp), style = ts(15, FontWeight.SemiBold))
                }
            } else {
                Text("Paste a public YouTube or YouTube Music playlist link. Up to ${YtImport.MAX_TRACKS} songs are copied as they are.", Modifier.padding(top = 8.dp), style = ts(13, color = Color(0xFFB9B2C4)))
                Row(Modifier.padding(top = 14.dp).fillMaxWidth().glass(RoundedCornerShape(14.dp), 0.8f).padding(horizontal = 14.dp, vertical = 12.dp)) {
                    androidx.compose.foundation.text.BasicTextField(link, { link = it; error = null }, Modifier.fillMaxWidth(), singleLine = true, enabled = !busy, textStyle = ts(15), cursorBrush = SolidColor(W.Pink),
                        decorationBox = { inner -> if (link.isEmpty()) Text("https://music.youtube.com/playlist?list=...", style = ts(15, color = Color(0x99FFFFFF))); inner() })
                }
                if (busy) Text(status, Modifier.padding(top = 12.dp), style = ts(14, color = W.Pink))
                error?.let { Text(it, Modifier.padding(top = 12.dp), style = ts(14, color = Color(0xFFFF6B6B))) }
                Row(Modifier.padding(top = 18.dp).fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Text("Cancel", Modifier.clip(RoundedCornerShape(50)).clickable(enabled = !busy, onClick = onClose).padding(horizontal = 16.dp, vertical = 10.dp), style = ts(15, FontWeight.Medium, Color(0xFFCFC8D9)))
                    val ok = link.isNotBlank() && !busy
                    Text(if (busy) "Importing..." else "Import", Modifier.padding(start = 8.dp).clip(RoundedCornerShape(50)).background(if (ok) W.Pink else Color(0x33FFFFFF)).clickable(enabled = ok) {
                        busy = true; error = null
                        scope.launch {
                            try { result = YtImport.importFrom(link) { s -> status = s } }
                            catch (e: YtImport.Fail) { error = e.msg }
                            catch (e: Exception) { error = "Import failed. Check your connection and try again." }
                            busy = false
                        }
                    }.padding(horizontal = 18.dp, vertical = 10.dp), style = ts(15, FontWeight.SemiBold))
                }
            }
        }
    }
}
