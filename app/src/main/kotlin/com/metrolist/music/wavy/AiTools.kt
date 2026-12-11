// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.metrolist.music.playback.PlayerConnection
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Three AI tools that run on the free model behind the wavy-ai2 function (key lives on the server, never in the app).
 * Plain-language search, a mood playlist, and a lyric line. Every one of them falls back to the normal search when the
 * model is slow or down, and nothing but the words the listener typed is sent.
 */
object AiTools {
    private suspend fun call(task: String, body: JSONObject): JSONObject? = try {
        Api.fn("wavy-ai2", body.put("task", task))
    } catch (e: Exception) { null }

    suspend fun search(q: String): JSONObject? = call("search", JSONObject().put("q", q))
    suspend fun mood(m: String): JSONObject? = call("mood", JSONObject().put("mood", m))
    suspend fun lyrics(line: String): JSONObject? = call("lyrics", JSONObject().put("line", line))

    /** Turns "song - artist" names into real catalogue tracks, keeping the model's order. */
    suspend fun resolve(names: List<String>): List<Track> {
        val out = ArrayList<Track>()
        for (n in names.take(12)) {
            try {
                val arr = (Api.rpc("search_all", JSONObject().put("p_q", n).put("p_limit", 3)) as? JSONObject)?.optJSONArray("tracks")?.tracks()
                val t = arr?.firstOrNull() ?: continue
                if (out.none { it.id == t.id }) out.add(t)
            } catch (e: Exception) { }
        }
        return out
    }

    /** Songs the model named, as playable tracks. Empty means the model named nothing the catalogue has. */
    suspend fun songsFrom(r: JSONObject?): List<Track> {
        val arr = r?.optJSONArray("songs") ?: return emptyList()
        return resolve((0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } })
    }
}

@Composable
fun AiToolsSheet(onClose: () -> Unit, pc: PlayerConnection?) {
    var text by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var songs by remember { mutableStateOf(listOf<Track>()) }
    val scope = rememberCoroutineScope()

    fun run(kind: String) {
        val q = text.trim()
        if (q.isBlank() || busy) return
        busy = true; status = "Thinking..."; songs = emptyList()
        scope.launch {
            when (kind) {
                "lyrics" -> {
                    val r = AiTools.lyrics(q)
                    val title = r?.optString("title").orEmpty()
                    if (title.isBlank()) status = "Could not name that song. Try one more line."
                    else {
                        val found = AiTools.resolve(listOf(if (r?.optString("artist").orEmpty().isBlank()) title else "$title - ${r?.optString("artist")}"))
                        songs = found
                        status = if (found.isEmpty()) "Sounds like \"$title\", but it is not in the catalogue." else "That is \"$title\"."
                    }
                }
                "mood" -> {
                    val r = AiTools.mood(q)
                    val found = AiTools.songsFrom(r)
                    if (found.isEmpty()) status = "The model did not name songs the catalogue has. Try different words."
                    else {
                        val name = r?.optString("title").orEmpty().ifBlank { "AI mix" }.take(40)
                        try {
                            val id = PlaylistApi.create(name)
                            found.forEach { PlaylistApi.add(id, it.id) }
                            status = "Saved \"$name\" - ${found.size} songs."
                        } catch (e: Exception) { status = "Made the list but could not save it: " + (e as? ApiError)?.message }
                        songs = found
                    }
                }
                else -> {
                    val r = AiTools.search(q)
                    val found = AiTools.songsFrom(r)
                    songs = found
                    status = when {
                        found.isEmpty() -> "Nothing matched. Say it another way."
                        else -> r?.optString("note").orEmpty().ifBlank { "${found.size} songs." }
                    }
                }
            }
            busy = false
        }
    }

    Dialog(onDismissRequest = onClose) {
        Column(Modifier.fillMaxWidth().glassSolid(RoundedCornerShape(24.dp)).padding(20.dp)) {
            Text("AI tools", style = ts(20, FontWeight.Bold))
            Text("Say it in your own words, a mood, or a lyric line. Free models, and only your words are sent.", Modifier.padding(top = 4.dp), style = ts(13, color = Color(0xFFB9B2C4)))
            Row(Modifier.padding(top = 14.dp).fillMaxWidth().glass(RoundedCornerShape(14.dp), 0.8f).padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                BasicTextField(text, { text = it.take(160) }, Modifier.fillMaxWidth(), singleLine = true, textStyle = ts(16), cursorBrush = SolidColor(W.Pink),
                    decorationBox = { inner -> if (text.isEmpty()) Text("gym ke liye punjabi, ya \"tum hi ho\"", style = ts(16, color = Color(0x99FFFFFF))); inner() })
            }
            Row(Modifier.padding(top = 12.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Find songs" to "search", "Mood playlist" to "mood", "Lyrics" to "lyrics").forEach { (label, kind) ->
                    Text(label, Modifier.clip(RoundedCornerShape(50)).background(if (busy) Color(0x22FFFFFF) else W.Pink).clickable(enabled = !busy) { run(kind) }.padding(horizontal = 14.dp, vertical = 9.dp), style = ts(14, FontWeight.SemiBold))
                }
            }
            if (status.isNotBlank()) Text(status, Modifier.padding(top = 12.dp), style = ts(13, color = Color(0xFFB9B2C4)))
            if (songs.isNotEmpty()) Column(Modifier.padding(top = 8.dp).heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
                songs.forEachIndexed { i, t ->
                    Column(Modifier.fillMaxWidth().clickable { onClose(); playTracks(pc, songs, i, t.title) }.padding(vertical = 8.dp)) {
                        Text(t.title, style = ts(15, FontWeight.Medium), maxLines = 1)
                        Text(t.artist, style = ts(12, color = Color(0xFFB9B2C4)), maxLines = 1)
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text("Close", Modifier.align(Alignment.End).clip(RoundedCornerShape(50)).clickable { onClose() }.padding(horizontal = 14.dp, vertical = 8.dp), style = ts(14, FontWeight.Medium, Color(0xFFCFC8D9)))
        }
    }
}
