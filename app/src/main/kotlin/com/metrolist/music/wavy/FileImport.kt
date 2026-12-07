// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Reads a playlist file (M3U / M3U8 or CSV) into song titles and artists. Songs are then matched by search, like a link import. */
object FileImport {
    const val MAX = 300

    private fun csvLine(line: String): List<String> {
        val out = mutableListOf<String>(); val cur = StringBuilder(); var q = false
        for (c in line) when {
            c == '"' -> q = !q
            c == ',' && !q -> { out.add(cur.toString()); cur.setLength(0) }
            else -> cur.append(c)
        }
        out.add(cur.toString()); return out.map { it.trim() }
    }

    fun parse(text: String, fileName: String): SpPlaylist {
        val name = fileName.substringBeforeLast('.').ifBlank { "Imported playlist" }
        val lines = text.replace("\uFEFF", "").lines().map { it.trim() }.filter { it.isNotEmpty() }
        val out = ArrayList<SpTrack>()
        if (lines.firstOrNull()?.startsWith("#EXTM3U") == true || lines.any { it.startsWith("#EXTINF") }) {
            for (l in lines) if (l.startsWith("#EXTINF:")) {
                val t = l.substringAfter(',', "").trim()
                if (t.isBlank()) continue
                val a = t.substringBefore(" - ", ""); val ti = if (t.contains(" - ")) t.substringAfter(" - ") else t
                out.add(SpTrack(ti.trim(), a.split(';').map { it.trim() }.filter { it.isNotEmpty() }, 0))
            }
        } else {
            val head = csvLine(lines.firstOrNull() ?: "").map { it.lowercase() }
            val hasHead = head.any { it.contains("title") || it.contains("track") || it.contains("song") || it.contains("name") }
            val ti = if (hasHead) head.indexOfFirst { it.contains("track name") || it.contains("title") || it.contains("song") || it.contains("track") || it == "name" }.let { if (it < 0) 0 else it } else 0
            val ai = if (hasHead) head.indexOfFirst { it.contains("artist") } else 1
            for (l in lines.drop(if (hasHead) 1 else 0)) {
                val c = csvLine(l)
                val t = c.getOrNull(ti).orEmpty()
                if (t.isBlank() || t.startsWith("#") || t.startsWith("http")) continue
                val art = if (ai >= 0) c.getOrNull(ai).orEmpty() else ""
                out.add(SpTrack(t, art.split(';', ',').map { it.trim() }.filter { it.isNotEmpty() }, 0))
            }
        }
        val cut = out.take(MAX)
        return SpPlaylist(name, cut, out.size)
    }

    fun read(ctx: Context, uri: Uri): Pair<String, String> {
        var name = "Imported playlist"
        ctx.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) name = it.getString(0) ?: name }
        val text = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
        return name to text
    }
}

@Composable
fun FileImportDialog(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<SpotifyImport.Imported?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true; error = null
        scope.launch {
            try {
                val pl = withContext(Dispatchers.IO) { val (n, t) = FileImport.read(ctx, uri); FileImport.parse(t, n) }
                if (pl.tracks.isEmpty()) error = "No songs found in that file. Use an M3U or CSV playlist."
                else result = SpotifyImport.importList(pl) { s -> status = s }
            } catch (e: SpotifyImport.Fail) { error = e.msg }
            catch (e: Exception) { error = "Import failed. Check the file and your connection, then try again." }
            busy = false
        }
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = { if (!busy) onClose() }) {
        Column(Modifier.fillMaxWidth().glassSolid(RoundedCornerShape(24.dp)).padding(22.dp)) {
            Text("Import a playlist file", style = ts(20, FontWeight.Bold))
            val r = result
            if (r != null) {
                Text("Added ${r.added} of ${r.total} songs to \"${r.name}\"." + if (r.missed > 0) " ${r.missed} could not be matched." else "", Modifier.padding(top = 14.dp), style = ts(15, color = Color(0xFFD6D0E0)))
                Row(Modifier.padding(top = 18.dp).fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Text("Done", Modifier.clip(RoundedCornerShape(50)).background(W.Pink).clickable { onClose() }.padding(horizontal = 18.dp, vertical = 10.dp), style = ts(15, FontWeight.SemiBold))
                }
            } else {
                Text("Pick an M3U or CSV file. Up to ${FileImport.MAX} songs are matched to Wavy by title and artist.", Modifier.padding(top = 8.dp), style = ts(13, color = Color(0xFFB9B2C4)))
                if (busy) Text(status.ifBlank { "Reading the file..." }, Modifier.padding(top = 12.dp), style = ts(14, color = W.Pink))
                error?.let { Text(it, Modifier.padding(top = 12.dp), style = ts(14, color = Color(0xFFFF6B6B))) }
                Row(Modifier.padding(top = 18.dp).fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Text("Cancel", Modifier.clip(RoundedCornerShape(50)).clickable(enabled = !busy) { onClose() }.padding(horizontal = 16.dp, vertical = 10.dp), style = ts(15, FontWeight.Medium, W.Dim))
                    Text(if (busy) "Importing..." else "Choose file", Modifier.padding(start = 8.dp).clip(RoundedCornerShape(50)).background(if (busy) Color(0x33FFFFFF) else W.Pink).clickable(enabled = !busy) { pick.launch(arrayOf("*/*")) }.padding(horizontal = 18.dp, vertical = 10.dp), style = ts(15, FontWeight.SemiBold))
                }
            }
        }
    }
}
