// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.music.extensions.toMediaItem
import com.metrolist.music.playback.PlayerConnection
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

data class Pod(val name: String, val author: String, val art: String?, val feed: String)
data class Ep(val title: String, val url: String, val dur: Int, val date: String, val video: Boolean = false, val src: String = "")
fun epKey(e: Ep) = Integer.toHexString(e.src.ifEmpty { e.url }.hashCode())
suspend fun finalEp(e: Ep): Ep = e.copy(url = finalUrl(e.url), src = e.src.ifEmpty { e.url })

private val podHttp = OkHttpClient.Builder().connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS).readTimeout(20, java.util.concurrent.TimeUnit.SECONDS).followRedirects(true).build()
private fun podGet(url: String): String? = try { podHttp.newCall(Request.Builder().url(url).header("User-Agent", "Mozilla/5.0").build()).execute().use { if (it.isSuccessful) it.body?.string() else null } } catch (e: Exception) { null }

/** Public podcast directory search (no key). Returns shows that have a real RSS feed. */
private val podSearchCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<Pod>>>()

/** Lists kept on the phone (not synced) so Podcasts and Audiobooks open at once even right after the app starts. */
object DiskPods {
    fun get(key: String): Pair<Long, List<Pod>>? = try {
        val o = JSONObject(S.s("dc_$key", "").ifEmpty { return null }); val a = o.getJSONArray("l")
        o.getLong("t") to (0 until a.length()).map { a.getJSONObject(it) }.map { Pod(it.optString("n"), it.optString("a"), it.optString("i").ifBlank { null }, it.optString("f")) }
    } catch (e: Exception) { null }
    fun put(key: String, l: List<Pod>) { try { S.put("dc_$key", JSONObject().put("t", System.currentTimeMillis()).put("l", org.json.JSONArray().also { a -> l.forEach { a.put(JSONObject().put("n", it.name).put("a", it.author).put("i", it.art ?: "").put("f", it.feed)) } }).toString()) } catch (e: Exception) { } }
}

/** Same search: memory first, then the copy saved on the phone (shown at once, refreshed in the background when older than 20 minutes), then the network. */
@OptIn(kotlinx.coroutines.DelicateCoroutinesApi::class)
suspend fun searchPods(term: String): List<Pod> {
    podSearchCache[term]?.let { if (System.currentTimeMillis() - it.first < 20 * 60_000L) return it.second }
    DiskPods.get("p_$term")?.let { d ->
        podSearchCache[term] = d
        if (System.currentTimeMillis() - d.first >= 20 * 60_000L) kotlinx.coroutines.GlobalScope.launch(Dispatchers.IO) { val r = searchPodsNet(term); if (r.isNotEmpty()) { podSearchCache[term] = System.currentTimeMillis() to r; DiskPods.put("p_$term", r) } }
        return d.second
    }
    val r = searchPodsNet(term)
    if (r.isNotEmpty()) { podSearchCache[term] = System.currentTimeMillis() to r; DiskPods.put("p_$term", r) }
    return r
}

/** Low-priority warm-up shortly after the app opens: the first shelves of Podcasts and Audiobooks are fetched in parallel and saved, so the tabs open full. */
suspend fun prefetchAudio() = withContext(Dispatchers.IO) {
    kotlinx.coroutines.coroutineScope {
        val cs = this
        listOf("Hindi", "Comedy", "News India", "Motivation", "Technology").map { q -> cs.async { try { searchPods(q) } catch (_: Exception) { } } } +
        listOf("/genre/%5Eliterary", "/genre/%5Emyster", "/genre/%5Eadventure", "?").map { q -> cs.async { try { librivox(q) } catch (_: Exception) { } } }
    }.awaitAll()
}


private var topPodsCache: Pair<String, List<Pod>>? = null
/** The real chart: Apple's public top-podcasts list for the user's country, in chart order (most listened first), with feed links from the lookup. */
suspend fun topPods(cc: String): List<Pod> = withContext(Dispatchers.IO) {
    topPodsCache?.let { if (it.first == cc && it.second.isNotEmpty()) return@withContext it.second }
    try {
        val code = cc.lowercase().ifBlank { "in" }
        val chart = podGet("https://itunes.apple.com/$code/rss/toppodcasts/limit=15/json") ?: return@withContext emptyList()
        val e = JSONObject(chart).optJSONObject("feed")?.optJSONArray("entry") ?: return@withContext emptyList()
        val ids = (0 until e.length()).map { e.getJSONObject(it).optJSONObject("id")?.optJSONObject("attributes")?.optString("im:id").orEmpty() }.filter { it.isNotBlank() }
        if (ids.isEmpty()) return@withContext emptyList()
        val body = podGet("https://itunes.apple.com/lookup?entity=podcast&id=" + ids.joinToString(",")) ?: return@withContext emptyList()
        val a = JSONObject(body).optJSONArray("results") ?: return@withContext emptyList()
        val byId = (0 until a.length()).map { a.getJSONObject(it) }.filter { it.optString("feedUrl").startsWith("http") }.associateBy { it.optLong("collectionId").toString() }
        val out = ids.mapNotNull { id -> byId[id]?.let { Pod(it.optString("collectionName"), it.optString("artistName"), it.optString("artworkUrl600").ifBlank { null }, it.optString("feedUrl").replaceFirst("http://", "https://")) } }
        if (out.isNotEmpty()) topPodsCache = cc to out
        out
    } catch (e: Exception) { emptyList() }
}

suspend fun searchPodsNet(term: String): List<Pod> = withContext(Dispatchers.IO) {
    val body = podGet("https://itunes.apple.com/search?media=podcast&entity=podcast&limit=20&term=" + java.net.URLEncoder.encode(term, "UTF-8")) ?: return@withContext emptyList()
    try {
        val a = JSONObject(body).optJSONArray("results") ?: return@withContext emptyList()
        (0 until a.length()).map { a.getJSONObject(it) }.filter { it.optString("feedUrl").startsWith("http") }
            .map { Pod(it.optString("collectionName"), it.optString("artistName"), it.optString("artworkUrl600").ifBlank { null }, it.optString("feedUrl").replaceFirst("http://", "https://")) }
    } catch (e: Exception) { emptyList() }
}

private fun durSec(s: String?): Int {
    if (s.isNullOrBlank()) return 0
    val p = s.trim().split(":").mapNotNull { it.toIntOrNull() }
    return when (p.size) { 1 -> p[0]; 2 -> p[0] * 60 + p[1]; 3 -> p[0] * 3600 + p[1] * 60 + p[2]; else -> 0 }
}

suspend fun loadEpisodes(feed: String): List<Ep> = withContext(Dispatchers.IO) {
    val xml = podGet(feed) ?: return@withContext emptyList()
    val out = ArrayList<Ep>()
    try {
        val p = android.util.Xml.newPullParser()
        p.setFeature(org.xmlpull.v1.XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        p.setInput(java.io.StringReader(xml))
        var inItem = false; var title = ""; var url = ""; var dur = ""; var date = ""; var vid = false
        var ev = p.eventType
        while (ev != org.xmlpull.v1.XmlPullParser.END_DOCUMENT && out.size < 60) {
            if (ev == org.xmlpull.v1.XmlPullParser.START_TAG) {
                when (p.name) {
                    "item" -> { inItem = true; title = ""; url = ""; dur = ""; date = ""; vid = false }
                    "title" -> if (inItem) title = p.nextText().trim()
                    "enclosure" -> if (inItem) { url = p.getAttributeValue(null, "url") ?: ""; vid = (p.getAttributeValue(null, "type") ?: "").startsWith("video") }
                    "itunes:duration" -> if (inItem) dur = p.nextText()
                    "pubDate" -> if (inItem) date = p.nextText().trim()
                }
            } else if (ev == org.xmlpull.v1.XmlPullParser.END_TAG && p.name == "item") {
                inItem = false
                if (url.startsWith("http") && title.isNotBlank()) out.add(Ep(title, url.replaceFirst("http://", "https://"), durSec(dur), date.take(16), vid))
            }
            ev = p.next()
        }
    } catch (e: Exception) { }
    out
}

/** Follows redirects (tracking prefixes, http to https) so the player gets the final audio address. Returns the original on any failure. */
suspend fun finalUrl(u: String): String = withContext(Dispatchers.IO) {
    try { podHttp.newCall(Request.Builder().url(u).head().header("User-Agent", "Mozilla/5.0").build()).execute().use { r -> if (r.isSuccessful) r.request.url.toString() else u } } catch (e: Exception) { u }
}

fun playEpisodes(pc: PlayerConnection?, pod: Pod, eps0: List<Ep>, index: Int) {
    if (pc == null || eps0.isEmpty()) return
    val eps = eps0
    val items = eps.map { e ->
        val id = "local:pod" + epKey(e)
        Track(id, e.title, pod.name, pod.art, e.dur, null, pod.name).toMeta().toMediaItem().buildUpon().setUri(e.url).build()
    }
    pc.playQueue(com.metrolist.music.playback.queues.ListQueue(title = pod.name, items = items, startIndex = index.coerceIn(0, items.size - 1)))
}

/** Episode lists on the phone too, so a show's episodes open at once (refreshed in the background after 30 minutes). */
object DiskEps {
    fun get(feed: String): Pair<Long, List<Ep>>? = try {
        val o = JSONObject(S.s("de_" + Integer.toHexString(feed.hashCode()), "").ifEmpty { return null }); val a = o.getJSONArray("l")
        o.getLong("t") to (0 until a.length()).map { a.getJSONObject(it) }.map { Ep(it.optString("t"), it.optString("u"), it.optInt("d"), it.optString("p"), it.optBoolean("v")) }
    } catch (e: Exception) { null }
    fun put(feed: String, l: List<Ep>) { try { S.put("de_" + Integer.toHexString(feed.hashCode()), JSONObject().put("t", System.currentTimeMillis()).put("l", org.json.JSONArray().also { a -> l.take(60).forEach { a.put(JSONObject().put("t", it.title).put("u", it.url).put("d", it.dur).put("p", it.date).put("v", it.video)) } }).toString()) } catch (e: Exception) { } }
}

@OptIn(kotlinx.coroutines.DelicateCoroutinesApi::class)
suspend fun loadEpisodesFast(feed: String): List<Ep> {
    DiskEps.get(feed)?.let { d ->
        if (System.currentTimeMillis() - d.first >= 30 * 60_000L) kotlinx.coroutines.GlobalScope.launch(Dispatchers.IO) { val r = loadEpisodes(feed); if (r.isNotEmpty()) DiskEps.put(feed, r) }
        return d.second
    }
    val r = loadEpisodes(feed)
    if (r.isNotEmpty()) DiskEps.put(feed, r)
    return r
}

@Composable
fun PodcastsTab(pc: PlayerConnection?, onEdit: () -> Unit = {}) {
    var term by remember { mutableStateOf("") }
    var shows by remember { mutableStateOf<List<Pod>?>(null) }
    var label by remember { mutableStateOf("Popular searches") }
    var open by remember { mutableStateOf<Pod?>(null) }
    var eps by remember { mutableStateOf<List<Ep>?>(null) }
    val defaults = remember { listOf("Hindi", "Comedy", "News India", "Motivation", "Technology") }
    var sections by remember { mutableStateOf<List<Pair<String, List<Pod>>>>(emptyList()) }
    var chip by remember { mutableStateOf("All") }
    val chipQ = remember { mapOf("Stories and Horror" to "horror stories", "Deep Conversations" to "interviews conversations", "True Crime" to "true crime", "Science and Mindset" to "science mindset", "Business and Tech" to "business technology") }
    var fyp by remember { mutableStateOf<List<Ep>>(emptyList()) }
    var fypPod by remember { mutableStateOf<Pod?>(null) }
    LaunchedEffect(chip) { val qs0 = if (chip == "All") defaults else listOf(chipQ[chip] ?: chip); if (qs0.none { podSearchCache.containsKey(it) }) sections = emptyList(); val qs = if (chip == "All") defaults else listOf(chipQ[chip] ?: chip); sections = kotlinx.coroutines.coroutineScope { val cs = this; qs.map { q -> cs.async { q to searchPods(q).take(8) } }.awaitAll() }.filter { it.second.isNotEmpty() } }
    LaunchedEffect(sections) { val p = sections.firstOrNull()?.second?.firstOrNull(); fypPod = p; fyp = if (p != null) loadEpisodesFast(p.feed).take(5) else emptyList() }
    LaunchedEffect(open) { eps = null; open?.let { eps = loadEpisodesFast(it.feed) } }
    androidx.activity.compose.BackHandler(enabled = open != null) { open = null }
    val sc = rememberCoroutineScope()
    LaunchedEffect(pc) {
        while (true) {
            delay(5000)
            val pl = pc?.player ?: continue
            val id = pl.currentMediaItem?.mediaId ?: continue
            if (!id.startsWith("local:pod") || !pl.isPlaying) continue
            val k = id.removePrefix("local:pod"); val pos = pl.currentPosition; val d = pl.duration
            if (d > 0 && pos > d - 15000) { S.put("pedone_$k", "1") } else { S.put("pedone_$k", ""); S.put("pepos_$k", pos.toString()) }
        }
    }
    val tintC by rememberArtTint(open?.art)
    Column(Modifier.fillMaxWidth().drawBehind { drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(tintC.copy(alpha = if (hpEnh()) tintC.alpha * 0.1f else 0f), androidx.compose.ui.graphics.Color.Transparent), endY = size.height.coerceAtMost(1400f))) }.padding(horizontal = 16.dp)) {
        val o = open
        if (o != null) {
            if (!hpEnh()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Cover(o.art, 96.dp, 12)
                    Column(Modifier.padding(start = 14.dp)) { Text(o.name, style = ts(20, FontWeight.Bold), maxLines = 2, overflow = TextOverflow.Ellipsis); Text(o.author, style = ts(14, color = W.Dim), maxLines = 1) }
                }
                Text("Back to podcasts", Modifier.padding(vertical = 12.dp).glass(RoundedCornerShape(50), 0.8f).clickable { open = null }.padding(16.dp, 8.dp), style = ts(14, FontWeight.Medium))
            } else HpShowHeader(o, "pod", { open = null }) { val e0 = eps; if (!e0.isNullOrEmpty()) sc.launch { val fixed = e0.toMutableList(); fixed[0] = finalEp(e0[0]); playEpisodes(pc, o, fixed, 0) } }
            val e = eps
            if (e == null) Text("Loading episodes...", Modifier.padding(8.dp), style = ts(14, color = W.Dim))
            else if (e.isEmpty()) Text("This feed has no playable episodes.", Modifier.padding(8.dp), style = ts(14, color = W.Dim))
            else {
                var tab by remember(o.feed) { mutableStateOf("All") }
                if (hpEnh()) Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("All", "Video", "In progress", "Saved").forEach { t ->
                        Text(t, Modifier.clip(RoundedCornerShape(50)).background(if (tab == t) W.Pink else Color.White.copy(alpha = 0.1f)).clickable { tab = t }.padding(14.dp, 7.dp), style = ts(13, FontWeight.SemiBold))
                    }
                }
                var tick by remember { mutableStateOf(0) }
                val shown = e.withIndex().filter { (_, ep) -> val k = epKey(ep); when (tab) { "Video" -> ep.video; "In progress" -> S.s("pepos_$k", "").isNotEmpty() && S.s("pedone_$k", "") != "1"; "Saved" -> S.s("pesave_$k", "") == "1"; else -> true } }
                if (shown.isEmpty()) Text(when (tab) { "Video" -> "No video episodes in this show."; "In progress" -> "Episodes you start will show up here."; else -> "Tap Save on an episode to keep it here." }, Modifier.padding(8.dp), style = ts(14, color = W.Dim))
                key(tick, tab) { shown.forEach { (i, ep) ->
                    val k = epKey(ep); val saved = S.s("pesave_$k", "") == "1"; val posS = (S.s("pepos_$k", "").toLongOrNull() ?: 0L) / 1000
                    Row(Modifier.fillMaxWidth().clickable { S.put("pepos_$k", S.s("pepos_$k", "0").ifEmpty { "0" }); sc.launch { val fixed = e.toMutableList(); fixed[i] = finalEp(e[i]); playEpisodes(pc, o, fixed, i) } }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(ep.title, style = ts(16, FontWeight.Medium), maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(listOf(ep.date, if (ep.dur > 0) "${ep.dur / 60} min" else "", if (posS > 5 && S.s("pedone_$k", "") != "1") "resume at ${posS / 60}:${"%02d".format(posS % 60)}" else "").filter { it.isNotBlank() }.joinToString(" \u00B7 "), style = ts(13, color = W.Dim))
                        }
                        if (hpEnh()) Text(if (saved) "Saved" else "Save", Modifier.padding(start = 8.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.12f)).clickable { S.put("pesave_$k", if (saved) "" else "1"); tick++ }.padding(12.dp, 7.dp), style = ts(13, FontWeight.Medium))
                        Text("Play", Modifier.padding(start = 8.dp).clip(RoundedCornerShape(50)).background(W.Pink).padding(14.dp, 7.dp), style = ts(13, FontWeight.SemiBold))
                    }
                } }
            }
        } else {
            Row(Modifier.fillMaxWidth().height(48.dp).glass(RoundedCornerShape(50), 0.8f).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    if (term.isEmpty()) Text(if (hpEnh()) "What do you want to listen to?" else "Search podcasts", style = ts(16, color = Color(0xAAFFFFFF)))
                    BasicTextField(term, { term = it }, singleLine = true, textStyle = ts(16), cursorBrush = SolidColor(W.Pink), modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { val t = term.trim(); if (t.isNotEmpty()) { label = "Results for \"$t\""; shows = null; sc.launch { shows = searchPods(t) } } }))
                }
            }
            Spacer(Modifier.height(if (hpEnh()) 12.dp else 14.dp))
            if (term.isBlank() && hpEnh()) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (listOf("All") + chipQ.keys).forEach { c ->
                        Text(c, Modifier.then(if (c == chip) Modifier.clip(RoundedCornerShape(50)).background(Color.White) else Modifier.glass(RoundedCornerShape(50), 0.8f)).pressScale().clickable { chip = c }.padding(horizontal = 16.dp, vertical = 8.dp), style = ts(13, FontWeight.Medium, if (c == chip) Color.Black else Color.White), maxLines = 1, softWrap = false)
                    }
                }
                Spacer(Modifier.height(8.dp))
                if (PageFlags.on("pod", "hero", false)) {
                    val chartTop by produceState(emptyList<Pod>()) { value = topPods(S.s("country", "IN")) }
                    val flow = (if (chartTop.size >= 4) chartTop else sections.flatMap { it.second }.distinctBy { it.feed }).take(10)
                    if (flow.size >= 2) CoverFlowHero(flow, "Podcasts", "Featured", "Swipe to browse \u00B7 tap a show to explore", landscape = true) { open = it }
                    Spacer(Modifier.height(6.dp))
                }
            }
            val sr = shows
            if (term.isNotBlank() && label.startsWith("Results")) {
                Text(label, style = ts(20, FontWeight.SemiBold)); Spacer(Modifier.height(8.dp))
                if (sr == null) Text("Searching...", style = ts(14, color = W.Dim))
                else if (sr.isEmpty()) Text("No podcasts found.", style = ts(14, color = W.Dim))
                else sr.forEach { PodRow(it) { open = it } }
            } else {
                if (sections.isEmpty()) Text("Loading podcasts...", Modifier.padding(8.dp), style = ts(14, color = W.Dim))
                sections.forEachIndexed { si, (n0, l) ->
                    val n = if (si == 0 && hpEnh()) "Top podcasts" else n0
                    if ((si == 0 && PageFlags.on("pod", "top")) || (si > 0 && PageFlags.on("pod", "cats"))) {
                    Text(n, Modifier.padding(top = 10.dp, bottom = 8.dp), style = ts(20, FontWeight.SemiBold))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        l.forEach { p -> Column(Modifier.width(120.dp).clickable { open = p }) { Cover(p.art, 120.dp, 12); Text(p.name, Modifier.padding(top = 6.dp), style = ts(13, FontWeight.Medium), maxLines = 2, overflow = TextOverflow.Ellipsis) } }
                    }
                    }
                }
                if (hpEnh() && PageFlags.on("pod", "fyp") && fyp.isNotEmpty() && fypPod != null) {
                    val fp = fypPod!!
                    Text("Episodes for you", Modifier.padding(top = 14.dp, bottom = 6.dp), style = ts(20, FontWeight.SemiBold))
                    fyp.forEachIndexed { i, ep -> Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).glass(RoundedCornerShape(16.dp), 0.7f).pressScale().clickable { sc.launch { val fx = fyp.toMutableList(); fx[i] = finalEp(fyp[i]); playEpisodes(pc, fp, fx, i) } }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Cover(fp.art, 52.dp, 10)
                        Column(Modifier.weight(1f).padding(start = 12.dp)) { Text(ep.title, style = ts(14, FontWeight.Medium), maxLines = 2, overflow = TextOverflow.Ellipsis); Text(fp.name, style = ts(12, color = W.Dim), maxLines = 1) }
                    } }
                }
                if (hpEnh()) EditPageButton("Edit Podcasts", onEdit)
            }
        }
    }
}

/** show / book header like the reference: centred art with a soft glow, name, author, a Follow (saved on this device) and a Play button */
@Composable
fun HpShowHeader(p: Pod, kind: String, onBack: () -> Unit, onPlay: () -> Unit) {
    val key = "follow_" + kind + "_" + Integer.toHexString(p.feed.hashCode())
    var on by remember(key) { mutableStateOf(S.s(key, "") == "1") }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth()) { Text("Back", Modifier.glass(RoundedCornerShape(50), 0.8f).pressScale().clickable { onBack() }.padding(16.dp, 8.dp), style = ts(14, FontWeight.Medium)) }
        Spacer(Modifier.height(14.dp))
        // reveal: the cover lifts up off the shelf and tilts upright on a soft spring, then name, author and the buttons follow one after another (all graphicsLayer, so nothing recomposes while it plays)
        val fl = remember(p.feed) { androidx.compose.animation.core.Animatable(0f) }
        val r1 = remember(p.feed) { androidx.compose.animation.core.Animatable(0f) }
        val r2 = remember(p.feed) { androidx.compose.animation.core.Animatable(0f) }
        val r3 = remember(p.feed) { androidx.compose.animation.core.Animatable(0f) }
        LaunchedEffect(p.feed) {
            launch { fl.animateTo(1f, androidx.compose.animation.core.spring(0.78f, 140f)) }
            launch { delay(140); r1.animateTo(1f, androidx.compose.animation.core.tween(520, easing = HpEase)) }
            launch { delay(230); r2.animateTo(1f, androidx.compose.animation.core.tween(520, easing = HpEase)) }
            launch { delay(330); r3.animateTo(1f, androidx.compose.animation.core.spring(0.7f, 260f)) }
        }
        Cover(p.art, 190.dp, 16, Modifier.graphicsLayer {
            val v = fl.value
            rotationY = (1f - v) * -70f; rotationX = (1f - v) * 14f; cameraDistance = 16f * density
            translationY = (1f - v) * 70f * density
            val k = 0.62f + 0.38f * v; scaleX = k; scaleY = k; alpha = (v * 2.4f).coerceIn(0f, 1f)
            shadowElevation = 36f * v; shape = RoundedCornerShape(16.dp); clip = true
        })
        Text(p.name, Modifier.padding(top = 14.dp).graphicsLayer { alpha = r1.value; translationY = (1f - r1.value) * 24f * density }, style = ts(22, FontWeight.Bold), textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
        Text(p.author, Modifier.graphicsLayer { alpha = r2.value; translationY = (1f - r2.value) * 20f * density }, style = ts(14, color = W.Dim), maxLines = 1)
        Row(Modifier.padding(top = 12.dp, bottom = 10.dp).graphicsLayer { alpha = r3.value.coerceIn(0f, 1f); translationY = (1f - r3.value) * 28f * density; val k = 0.9f + 0.1f * r3.value; scaleX = k; scaleY = k }, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(remember { val n = S.s("sess_name", "").ifBlank { S.s("guest_name", "") }.ifBlank { Api.email.substringBefore("@").takeIf { it.isNotBlank() && !it.startsWith("guest-") }.orEmpty() }.trim().substringBefore(" ").replaceFirstChar { it.uppercase() }; if (n.isBlank()) "Let\'s listen" else "Let\'s listen, $n" }, Modifier.clip(RoundedCornerShape(50)).background(Color.White).pressScale().clickable { onPlay() }.padding(26.dp, 9.dp), style = ts(14, FontWeight.Bold, Color.Black), maxLines = 1)
            Text(if (on) "Following" else "Follow", Modifier.clip(RoundedCornerShape(50)).then(if (on) Modifier.background(W.Pink) else Modifier.glass(RoundedCornerShape(50), 0.8f)).pressScale().clickable { on = !on; S.put(key, if (on) "1" else ""); if (on) S.put("followmeta_$kind" + "_" + Integer.toHexString(p.feed.hashCode()), org.json.JSONObject().put("name", p.name).put("author", p.author).put("art", p.art ?: "").put("feed", p.feed).toString()) else S.put("followmeta_$kind" + "_" + Integer.toHexString(p.feed.hashCode()), "") }.padding(22.dp, 9.dp), style = ts(14, FontWeight.SemiBold))
        }
    }
}

@Composable
private fun PodRow(p: Pod, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = click).padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Cover(p.art, 64.dp, 10)
        Column(Modifier.padding(start = 14.dp)) { Text(p.name, style = ts(16, FontWeight.SemiBold), maxLines = 2, overflow = TextOverflow.Ellipsis); Text(p.author, style = ts(13, color = W.Dim), maxLines = 1) }
    }
}
