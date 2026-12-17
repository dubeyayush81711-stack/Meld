// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/**
 * Step three: the guest list. The artists picked here come from the same catalogue the set is built from, and the
 * planner is told about them, so the set really leans towards them instead of this being a decoration (Ayush, Dec 13).
 */
object ArtistPick {
    private val selState = androidx.compose.runtime.mutableStateOf<Set<String>>(emptySet())

    fun current(): Set<String> = selState.value

    fun save(v: Set<String>) {
        selState.value = v
        try { S.put("artist_pick", v.joinToString("\u0001")) } catch (e: Exception) { }
    }

    fun load() {
        if (selState.value.isNotEmpty()) return
        val raw = try { S.s("artist_pick", "") } catch (e: Exception) { "" }
        selState.value = raw.split("\u0001").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    }

    private val forceState = androidx.compose.runtime.mutableStateOf(false)
    var forceOpen: Boolean
        get() = forceState.value
        set(v) { forceState.value = v }
}

/** CI only: opens the taste picker so it can be photographed on the real build. */
object TastePick {
    private val f = androidx.compose.runtime.mutableStateOf(false)
    var forceOpen: Boolean
        get() = f.value
        set(v) { f.value = v }
}

/** Nobody has chosen a language yet: an Indian listener gets India's catalogue first, never a wall of Western names. */
private fun defaultLangs(): List<String> {
    val cc = try { S.s("country", "").lowercase() } catch (e: Exception) { "" }
    return if (cc.isEmpty() || cc == "in") listOf("hindi", "punjabi") else listOf("english")
}

/** The artists the app already has songs for, in the chosen languages: real names, never a made-up list. */
private var catalogueCache: Pair<Long, List<String>>? = null
private var byLangCache: Triple<Long, Map<String, List<String>>, String>? = null

/** Artists per language, most frequent first: the guest list only offers the languages the room asked for. */
suspend fun artistCatalogueByLang(force: Boolean = false): Map<String, List<String>> {
    // the cache is keyed by the chosen languages: a list built for one language must never answer for another
    val langKey = LangPick.current().sorted().joinToString(",")
    val hit = byLangCache
    if (!force && hit != null && hit.third == langKey && System.currentTimeMillis() - hit.first < 6 * 3_600_000L && hit.second.isNotEmpty()) return hit.second
    var langs = LangPick.current().toList().ifEmpty { LangPick.saved().toList() }.ifEmpty { defaultLangs() }
    if ("any" in langs) langs = listOf("hindi", "punjabi", "english", "tamil", "telugu")
    val out = LinkedHashMap<String, List<String>>()
    for (l in langs) {
        val list = try { Curated.forLanguage(l, 40) } catch (e: Exception) { emptyList() }
        val counts = LinkedHashMap<String, Int>()
        list.forEach { t ->
            t.artist.split(",", "&", " feat", " ft.").map { it.trim() }.filter { it.length > 1 }.forEach { a ->
                counts[a] = (counts[a] ?: 0) + 1
            }
        }
        out[l] = counts.entries.sortedByDescending { it.value }.map { it.key }
    }
    byLangCache = Triple(System.currentTimeMillis(), out, langKey)
    return out
}

suspend fun artistCatalogue(force: Boolean = false): List<String> {
    val hit = catalogueCache
    if (!force && hit != null && System.currentTimeMillis() - hit.first < 6 * 3_600_000L && hit.second.isNotEmpty()) return hit.second
    var langs = LangPick.current().toList().ifEmpty { LangPick.saved().toList() }.ifEmpty { defaultLangs() }
    if ("any" in langs) langs = listOf("hindi", "punjabi", "english", "tamil", "telugu")
    val out = LinkedHashMap<String, Int>()
    for (l in langs) {
        val list = try { Curated.forLanguage(l, 40) } catch (e: Exception) { emptyList() }
        list.forEach { t ->
            t.artist.split(",", "&", " feat", " ft.").map { it.trim() }.filter { it.length > 1 }.forEach { a ->
                out[a] = (out[a] ?: 0) + 1
            }
        }
    }
    val list = out.entries.sortedByDescending { it.value }.map { it.key }.take(120)
    catalogueCache = System.currentTimeMillis() to list
    return list
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ArtistPickScreen(onBack: () -> Unit, onDone: () -> Unit, onClose: () -> Unit) {
    val ink = Color(0xFF070707)
    val accent = Theming.cur().accent
    val scope = rememberCoroutineScope()
    var sel by remember { mutableStateOf(ArtistPick.current()) }
    var all by remember { mutableStateOf<List<String>>(emptyList()) }
    var q by remember { mutableStateOf("") }
    // the languages chosen in step one decide whose names this screen offers at all
    var inScope by remember { mutableStateOf<Set<String>>(emptySet()) }
    var dropped by remember { mutableStateOf(0) }

    // re-scope whenever the chosen languages change, so the chips are never a list from another language
    val langKey = LangPick.current().sorted().joinToString(",")
    LaunchedEffect(langKey) {
        ArtistPick.load()
        sel = ArtistPick.current()
        val byLang = try { artistCatalogueByLang() } catch (e: Exception) { emptyMap() }
        val chosen = LangPick.current()
        val scope = if (chosen.isEmpty() || "any" in chosen) byLang.keys else chosen.filter { it in byLang }
        val merged = LinkedHashMap<String, Int>()
        scope.forEach { l -> (byLang[l] ?: emptyList()).forEachIndexed { i, a -> if (merged[a] == null) merged[a] = i } }
        all = merged.entries.sortedBy { it.value }.map { it.key }
        inScope = all.toSet()
        // a name picked for a language that is no longer chosen is dropped, and the screen says so
        val kept = sel.filter { it in inScope }.toSet()
        if (kept.size != sel.size) {
            val gone = sel - kept
            sel = kept
            ArtistPick.save(kept)
            dropped = gone.size
        }
        android.util.Log.i("WavySet", "guest scope langs=" + scope.joinToString(",") + " artists=" + all.size + " dropped=" + dropped)
    }
    // the search box asks the app's own artist index, not just the chips that happen to be loaded
    var extra by remember { mutableStateOf<List<String>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf("") }
    var elsewhere by remember { mutableStateOf<List<String>>(emptyList()) }
    var nothing by remember { mutableStateOf(false) }
    LaunchedEffect(q) {
        val term = q.trim()
        nothing = false; elsewhere = emptyList()
        if (term.length < 2) { extra = emptyList(); searching = false; return@LaunchedEffect }
        searching = true
        kotlinx.coroutines.delay(280)   // debounce: one request per pause in typing, not one per letter
        val found = LinkedHashSet<String>()
        // 1. the whole artist index, through the server-side search: a partial name in any case finds the artist, and
        //    the answer is ranked by how many songs of the chosen languages that artist actually has. Reading the table
        //    directly from the app was refused by its row rules, which is why search came back empty (Ayush, 14 Dec).
        val chosen = LangPick.current().map { it.lowercase() }.filter { it.isNotBlank() }
        try {
            val args = org.json.JSONObject().put("p_q", term).put("p_limit", 30)
            if (chosen.isNotEmpty()) args.put("p_langs", org.json.JSONArray(chosen))
            val arr = Api.rpc("search_artists_lang", args) as? org.json.JSONArray
            for (i in 0 until (arr?.length() ?: 0)) arr?.optJSONObject(i)?.optString("name")?.takeIf { it.isNotBlank() }?.let { found.add(it) }
        } catch (e: Exception) { android.util.Log.i("WavySet", "artist search rpc failed: " + (e.message ?: "?")) }
        // 2. the chips already loaded, which are already in the chosen languages
        // the chips already loaded, matched on the stored spelling and on its Latin reading, so "ilaiyaraja" finds
        // an artist the catalogue stores as இளையராஜா
        all.filter { ArtistAlias.matches(term, it) }.take(10).forEach { found.add(it) }
        // 3. nothing in these languages? then say so, and offer the names that do exist so he can tap one himself
        if (found.isEmpty() && chosen.isNotEmpty()) {
            try {
                val arr = Api.rpc("search_artists", org.json.JSONObject().put("p_q", term).put("p_limit", 12)) as? org.json.JSONArray
                for (i in 0 until (arr?.length() ?: 0)) arr?.optJSONObject(i)?.optString("name")?.takeIf { it.isNotBlank() }?.let { elsewhere = elsewhere + it }
            } catch (e: Exception) { }
        }
        extra = found.toList()
        nothing = extra.isEmpty() && elsewhere.isEmpty()
        searched = term
        searching = false
        android.util.Log.i("WavySet", "artist search '" + term + "' found=" + extra.size + " elsewhere=" + elsewhere.size)
    }
    var showAll by remember { mutableStateOf(false) }
    // a phone should not compose 120 chips to show a list nobody reads: the first forty are the ones people pick from
    val names = (if (q.isBlank()) all else extra)
        .distinct().let { if (q.isBlank() && !showAll) it.take(40) else it.take(if (q.isBlank()) 200 else 30) }

    BoxWithConstraints(Modifier.fillMaxSize().background(ink).drawBehindPinkBloom()) {
        val wide = maxWidth >= Breakpoints.MEDIUM_DP
        val pad = if (wide) 40.dp else 24.dp
        val h1 = if (wide) (maxWidth.value * 0.075f).coerceIn(48f, 104f).sp else 40.sp

        // the system bar is at the foot of a phone: without this the last row sat under it (pre-flight 588x1280, 16 Dec)
        Column(Modifier.fillMaxSize().widthIn(max = 1100.dp).align(Alignment.TopCenter).padding(horizontal = pad).navigationBarsPadding().verticalScroll(rememberScrollState())) {
            Row(Modifier.fillMaxWidth().padding(top = 28.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Wavy", style = TextStyle(fontFamily = Anton, fontSize = 30.sp, letterSpacing = 5.sp, color = accent))
                Spacer(Modifier.weight(1f))
                Text("3 / 5", Modifier.padding(end = 16.dp), style = TextStyle(fontFamily = Inter, fontSize = 16.sp, color = Color.White.copy(alpha = 0.5f)))
                Box(Modifier.size(56.dp).clip(CircleShape).border(2.dp, Color.White.copy(alpha = 0.3f), CircleShape)
                    .clickable { onClose() }, contentAlignment = Alignment.Center) {
                    Text("✕", style = TextStyle(fontFamily = Inter, fontSize = 22.sp, color = Color.White.copy(alpha = 0.85f)))
                }
            }

            Text("← BACK", Modifier.padding(top = 24.dp).clickable { onBack() },
                style = TextStyle(fontFamily = Anton, fontSize = 24.sp, letterSpacing = 3.sp, color = Color.White.copy(alpha = 0.6f)))

            Spacer(Modifier.height(if (wide) 36.dp else 24.dp))
            Text("Who's on the guest list?", style = TextStyle(fontFamily = Anton, fontSize = h1, lineHeight = h1 * 0.9f, color = Color.White))
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Optional. Pick the artists you love; most of the set will be theirs.",
                    modifier = Modifier.weight(1f),
                    style = TextStyle(fontFamily = Inter, fontSize = if (wide) 20.sp else 16.sp, color = Color.White.copy(alpha = 0.6f)))
                Spacer(Modifier.size(12.dp))
                Text("SKIP · SURPRISE ME →", Modifier.clip(RoundedCornerShape(50)).border(2.dp, accent, RoundedCornerShape(50))
                    .clickable { sel = emptySet(); scope.launch { ArtistPick.save(sel) }; onDone() }
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                    style = TextStyle(fontFamily = Anton, fontSize = if (wide) 18.sp else 15.sp, letterSpacing = 2.sp, color = accent))
            }

            Spacer(Modifier.height(20.dp))
            // the search box: it filters the list as it is typed
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(16.dp))
                .padding(horizontal = 16.dp, vertical = 14.dp)) {
                if (q.isEmpty()) Text("Find any artist", style = TextStyle(fontFamily = Inter, fontSize = 16.sp, color = Color.White.copy(alpha = 0.4f)))
                BasicTextField(
                    value = q, onValueChange = { q = it }, singleLine = true,
                    textStyle = TextStyle(fontFamily = Inter, fontSize = 16.sp, color = Color.White),
                    cursorBrush = SolidColor(accent),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(Modifier.height(20.dp))
            if (dropped > 0) Text("Removed " + dropped + " artist(s) that are not in the languages you picked.",
                Modifier.padding(bottom = 10.dp), style = TextStyle(fontFamily = Inter, fontSize = 14.sp, color = accent))
            if (q.isNotBlank() && searching) {
                Text("Searching artists…", style = TextStyle(fontFamily = Inter, fontSize = 15.sp, color = accent))
            } else if (names.isEmpty() && q.isNotBlank() && elsewhere.isNotEmpty()) {
                Text("Not in " + LangPick.current().joinToString("/").ifBlank { "your languages" } + ". These exist, tap one to add it:",
                    style = TextStyle(fontFamily = Inter, fontSize = 15.sp, color = accent))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    elsewhere.forEach { a ->
                        Text(a.uppercase(), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clip(RoundedCornerShape(50))
                                .border(2.dp, accent.copy(alpha = 0.6f), RoundedCornerShape(50))
                                .clickable {
                                    sel = sel + a
                                    scope.launch { ArtistPick.save(sel) }
                                    q = ""; extra = emptyList(); elsewhere = emptyList()
                                }
                                .pressScale()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            style = TextStyle(fontFamily = Anton, fontSize = if (wide) 18.sp else 15.sp, letterSpacing = 1.sp, color = Color.White.copy(alpha = 0.85f)))
                    }
                }
            } else if (names.isEmpty() && q.isNotBlank()) {
                // Say what was actually searched. Step 1 matches the stored spelling and its Latin reading on this
                // phone; the catalogue itself still stores one spelling, so a name romanised differently can be missed
                // until it does (step 2). The line stays until then.
                Text("No artist found for \"" + searched + "\". Wavy matched the stored spelling and its Latin reading; a name romanised differently may still be missed.",
                    style = TextStyle(fontFamily = Inter, fontSize = 15.sp, color = Color.White.copy(alpha = 0.6f)))
            } else if (names.isEmpty()) {
                Text("No names yet. The catalogue is still loading.", style = TextStyle(fontFamily = Inter, fontSize = 15.sp, color = Color.White.copy(alpha = 0.5f)))
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                names.forEach { a ->
                    val on = a in sel
                    Text(a.uppercase(), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clip(RoundedCornerShape(50))
                            .background(if (on) accent else Color.Transparent)
                            .border(2.dp, if (on) accent else Color.White.copy(alpha = 0.3f), RoundedCornerShape(50))
                            .clickable {
                                sel = if (on) sel - a else sel + a
                                scope.launch { ArtistPick.save(sel) }
                                // a tap on a search result adds it and clears the box, so the chips show the choice
                                if (q.isNotBlank()) { q = ""; extra = emptyList() }
                            }
                            .pressScale()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        style = TextStyle(fontFamily = Anton, fontSize = if (wide) 18.sp else 15.sp, letterSpacing = 1.sp, color = if (on) ink else Color.White.copy(alpha = 0.85f)))
                }
            }
            if (q.isBlank() && !showAll && all.size > 40) {
                Text("SHOW ALL " + all.size + " →", Modifier.padding(top = 14.dp).clip(RoundedCornerShape(50))
                    .border(2.dp, accent, RoundedCornerShape(50)).clickable { showAll = true }
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                    style = TextStyle(fontFamily = Anton, fontSize = if (wide) 18.sp else 15.sp, letterSpacing = 2.sp, color = accent))
            }
            Spacer(Modifier.height(120.dp))
        }

        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(horizontal = 24.dp, vertical = 16.dp)) {
            Text("NEXT →", Modifier.align(Alignment.CenterEnd).clip(RoundedCornerShape(24.dp)).background(accent)
                .clickable { onDone() }.padding(horizontal = 28.dp, vertical = 18.dp),
                style = TextStyle(fontFamily = Anton, fontSize = 26.sp, letterSpacing = 3.sp, color = ink))
        }
    }
}
