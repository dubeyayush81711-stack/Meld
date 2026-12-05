// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.metrolist.music.playback.PlayerConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

private val abHttp = OkHttpClient()

/** Free public-domain audiobooks from the LibriVox catalogue (real recordings, real chapter files). */
suspend fun librivox(path: String): List<Pod> = withContext(Dispatchers.IO) {
    try {
        val url = "https://librivox.org/api/feed/audiobooks$path" + (if (path.contains("?")) "&" else "?") + "format=json&coverart=1&limit=20"
        val body = abHttp.newCall(Request.Builder().url(url).build()).execute().use { if (it.isSuccessful) it.body?.string() else null } ?: return@withContext emptyList()
        val a = JSONObject(body).optJSONArray("books") ?: return@withContext emptyList()
        (0 until a.length()).map { a.getJSONObject(it) }.mapNotNull { b ->
            val rss = b.optString("url_rss"); if (!rss.startsWith("http")) return@mapNotNull null
            val au = b.optJSONArray("authors")?.optJSONObject(0)
            val name = if (au != null) (au.optString("first_name") + " " + au.optString("last_name")).trim() else ""
            Pod(b.optString("title"), name, b.optString("coverart_jpg").ifBlank { null }?.replaceFirst("http://", "https://"), rss.replaceFirst("http://", "https://"))
        }
    } catch (e: Exception) { emptyList() }
}

@Composable
fun AudiobooksTab(pc: PlayerConnection?) {
    var term by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Pod>?>(null) }
    var open by remember { mutableStateOf<Pod?>(null) }
    var eps by remember { mutableStateOf<List<Ep>?>(null) }
    var shelves by remember { mutableStateOf<List<Pair<String, List<Pod>>>>(emptyList()) }
    val sc = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        shelves = listOf("Great first audiobooks" to "/genre/%5Eliterary", "Mystery and crime" to "/genre/%5Emyster", "Adventure" to "/genre/%5Eadventure", "Classics" to "?").map { (n, p) -> n to librivox(p).take(12) }.filter { it.second.isNotEmpty() }
    }
    LaunchedEffect(open) { eps = null; open?.let { eps = loadEpisodes(it.feed) } }
    androidx.activity.compose.BackHandler(enabled = open != null) { open = null }
    HpPageIn(Modifier.fillMaxWidth()) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        val o = open
        if (o != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Cover(o.art, 110.dp, 14)
                Column(Modifier.padding(start = 14.dp)) { Text(o.name, style = ts(20, FontWeight.Bold), maxLines = 3, overflow = TextOverflow.Ellipsis); Text(o.author, style = ts(14, color = W.Dim), maxLines = 1) }
            }
            Text("Back to audiobooks", Modifier.padding(vertical = 12.dp).glass(RoundedCornerShape(50), 0.8f).clickable { open = null }.padding(16.dp, 8.dp), style = ts(14, FontWeight.Medium))
            val e = eps
            if (e == null) Text("Loading chapters...", Modifier.padding(8.dp), style = ts(14, color = W.Dim))
            else if (e.isEmpty()) Text("No playable chapters found.", Modifier.padding(8.dp), style = ts(14, color = W.Dim))
            else e.forEachIndexed { i, ep ->
                Row(Modifier.fillMaxWidth().pressScale().clickable { sc.launch { val fixed = e.toMutableList(); fixed[i] = e[i].copy(url = finalUrl(e[i].url)); playEpisodes(pc, o, fixed, i) } }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(ep.title, style = ts(16, FontWeight.Medium), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (ep.dur > 0) Text("${ep.dur / 60} min", style = ts(13, color = W.Dim))
                    }
                    Text("Play", Modifier.padding(start = 10.dp).clip(RoundedCornerShape(50)).background(W.Pink).padding(14.dp, 7.dp), style = ts(13, FontWeight.SemiBold))
                }
            }
        } else {
            Row(Modifier.fillMaxWidth().height(48.dp).glass(RoundedCornerShape(50), 0.8f).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    if (term.isEmpty()) Text("Search audiobooks", style = ts(16, color = Color(0xAAFFFFFF)))
                    BasicTextField(term, { term = it }, singleLine = true, textStyle = ts(16), cursorBrush = SolidColor(W.Pink), modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { val t = term.trim(); if (t.isNotEmpty()) { results = null; sc.launch { results = librivox("/title/%5E" + java.net.URLEncoder.encode(t, "UTF-8")) } } }))
                }
            }
            Spacer(Modifier.height(14.dp))
            if (term.isNotBlank() && (results != null || true) && results != null) {
                val r = results!!
                Text("Results", style = ts(20, FontWeight.SemiBold)); Spacer(Modifier.height(8.dp))
                if (r.isEmpty()) Text("No audiobooks found. Search matches the start of the title.", style = ts(14, color = W.Dim))
                r.forEach { p -> Row(Modifier.fillMaxWidth().pressScale().clickable { open = p }.padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Cover(p.art, 64.dp, 10); Column(Modifier.padding(start = 14.dp)) { Text(p.name, style = ts(16, FontWeight.SemiBold), maxLines = 2, overflow = TextOverflow.Ellipsis); Text(p.author, style = ts(13, color = W.Dim), maxLines = 1) } } }
            } else {
                if (shelves.isEmpty()) Text("Loading audiobooks...", Modifier.padding(8.dp), style = ts(14, color = W.Dim))
                shelves.forEach { (n, l) ->
                    Text(n, Modifier.padding(top = 10.dp, bottom = 8.dp), style = ts(20, FontWeight.SemiBold))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        l.forEach { p -> Column(Modifier.width(130.dp).pressScale().clickable { open = p }) { Cover(p.art, 130.dp, 12); Text(p.name, Modifier.padding(top = 6.dp), style = ts(13, FontWeight.Medium), maxLines = 2, overflow = TextOverflow.Ellipsis); Text(p.author, style = ts(11, color = W.Dim), maxLines = 1) } }
                    }
                }
            }
        }
    }
    }
}
