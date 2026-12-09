// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.metrolist.music.playback.PlayerConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

private val abHttp = OkHttpClient()

/** Language of each LibriVox book (the feed has it; the search API cannot filter by it, so Wavy filters itself). */
private val bookLang = java.util.concurrent.ConcurrentHashMap<String, String>()

/** Free public-domain audiobooks from the LibriVox catalogue (real recordings, real chapter files). */
private val bookCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<Pod>>>()

/** Same lookup, remembered for 20 minutes so the Audiobooks tab opens at once the second time. */
@OptIn(kotlinx.coroutines.DelicateCoroutinesApi::class)
suspend fun librivox(path: String): List<Pod> {
    bookCache[path]?.let { if (System.currentTimeMillis() - it.first < 20 * 60_000L) return it.second }
    DiskPods.get("b_$path")?.let { d ->
        bookCache[path] = d
        if (System.currentTimeMillis() - d.first >= 20 * 60_000L) kotlinx.coroutines.GlobalScope.launch(kotlinx.coroutines.Dispatchers.IO) { val r = librivoxNet(path); if (r.isNotEmpty()) { bookCache[path] = System.currentTimeMillis() to r; DiskPods.put("b_$path", r) } }
        return d.second
    }
    val r = librivoxNet(path)
    if (r.isNotEmpty()) { bookCache[path] = System.currentTimeMillis() to r; DiskPods.put("b_$path", r) }
    return r
}


private var topBooksCache: List<Pod>? = null
/** Most listened audiobooks first: the Internet Archive's download counts for the free public-domain library, matched to the library's own listing. */
suspend fun topBooks(): List<Pod> = withContext(Dispatchers.IO) {
    topBooksCache?.let { if (it.isNotEmpty()) return@withContext it }
    try {
        val url = "https://archive.org/advancedsearch.php?q=collection%3Alibrivoxaudio+AND+mediatype%3Aaudio&fl%5B%5D=title&sort%5B%5D=downloads+desc&rows=24&output=json"
        val body = abHttp.newCall(Request.Builder().url(url).build()).execute().use { if (it.isSuccessful) it.body?.string() else null } ?: return@withContext emptyList()
        val docs = JSONObject(body).optJSONObject("response")?.optJSONArray("docs") ?: return@withContext emptyList()
        val titles = (0 until docs.length()).map { docs.getJSONObject(it).optString("title") }
            .map { it.substringBefore(", by ").replace(Regex("\\s*\\(.*\\)\\s*$"), "").trim() }.filter { it.isNotBlank() }.distinct().take(14)
        val found = kotlinx.coroutines.coroutineScope {
            titles.map { t -> async { try { val r = librivox("/title/%5E" + java.net.URLEncoder.encode(t, "UTF-8")); r.firstOrNull { it.name.equals(t, true) } ?: r.firstOrNull() } catch (e: Exception) { null } } }.awaitAll()
        }
        val out = found.filterNotNull().distinctBy { it.feed }.take(12)
        if (out.isNotEmpty()) topBooksCache = out
        out
    } catch (e: Exception) { emptyList() }
}

suspend fun librivoxNet(path: String): List<Pod> = withContext(Dispatchers.IO) {
    try {
        val url = "https://librivox.org/api/feed/audiobooks$path" + (if (path.contains("?")) "&" else "?") + "format=json&coverart=1&limit=20"
        val body = abHttp.newCall(Request.Builder().url(url).build()).execute().use { if (it.isSuccessful) it.body?.string() else null } ?: return@withContext emptyList()
        val a = JSONObject(body).optJSONArray("books") ?: return@withContext emptyList()
        (0 until a.length()).map { a.getJSONObject(it) }.mapNotNull { b ->
            val rss = b.optString("url_rss"); if (!rss.startsWith("http")) return@mapNotNull null
            val au = b.optJSONArray("authors")?.optJSONObject(0)
            val name = if (au != null) (au.optString("first_name") + " " + au.optString("last_name")).trim() else ""
            val feed = rss.replaceFirst("http://", "https://")
            bookLang[feed] = b.optString("language")
            Pod(b.optString("title"), name, b.optString("coverart_jpg").ifBlank { null }?.replaceFirst("http://", "https://"), feed)
        }
    } catch (e: Exception) { emptyList() }
}

/** the featured 3D shelf: books tilt and shrink away from the centre, the middle one stands up and glows */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun HpBookShelf(books: List<Pod>, onOpen: (Pod) -> Unit) {
    if (books.isEmpty()) return
    val st = rememberPagerState(initialPage = books.size / 2) { books.size }
    val sc = rememberCoroutineScope()
    val cur = st.currentPage
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("FEATURED SHELF", style = ts(11, FontWeight.SemiBold, Color(0xB3FFFFFF)).copy(letterSpacing = 2.4.sp))
        Text("  \u00B7  " + books[cur].name, Modifier.weight(1f), style = ts(11, color = Color(0x73FFFFFF)), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("%02d / %02d".format(cur + 1, books.size), style = ts(11, FontWeight.Medium, Color(0x80FFFFFF)))
    }
    Box(Modifier.fillMaxWidth().height(310.dp), contentAlignment = Alignment.Center) {
        Text("Audiobooks", style = ts(64, FontWeight.ExtraBold, Color(0x12FFFFFF)).copy(letterSpacing = (-2).sp), maxLines = 1)
        HorizontalPager(st, Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 110.dp), pageSpacing = (-34).dp, flingBehavior = androidx.compose.foundation.pager.PagerDefaults.flingBehavior(state = st, pagerSnapDistance = androidx.compose.foundation.pager.PagerSnapDistance.atMost(6), snapAnimationSpec = androidx.compose.animation.core.spring(0.85f, 140f))) { i ->
            val off = ((st.currentPage - i) + st.currentPageOffsetFraction)
            val a = kotlin.math.abs(off).coerceAtMost(2f)
            Box(Modifier.fillMaxWidth().height(290.dp).graphicsLayer {
                // each book hinges around its bottom edge, up to 30 degrees, saturating with distance from the centre
                rotationY = (off * 38f).coerceIn(-60f, 60f)
                rotationX = (Math.tanh(off.toDouble()) * 6.0).toFloat()
                cameraDistance = 14f * density
                val k = 1f - 0.16f * a; scaleX = k; scaleY = k
                alpha = 1f - 0.28f * a
                translationY = 14f * a * density
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f)
            }.pressScale().clickable { onOpen(books[i]) }, contentAlignment = Alignment.Center) {
                Box {
                    Cover(books[i].art, 190.dp, 10, Modifier.graphicsLayer { shadowElevation = 30f; shape = RoundedCornerShape(10.dp); clip = true })
                    // page edge: a pale stripe stack on the right side of the book
                    Row(Modifier.align(Alignment.CenterEnd).offset(x = 5.dp).height(184.dp), horizontalArrangement = Arrangement.spacedBy(1.dp)) { repeat(3) { Box(Modifier.width(1.5.dp).fillMaxHeight().background(Color(0x66FFFFFF))) } }
                    if (i == cur) Text("OPEN", Modifier.align(Alignment.BottomEnd).padding(8.dp).glass(RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 4.dp), style = ts(9, FontWeight.Bold).copy(letterSpacing = 1.6.sp))
                }
            }
        }
        listOf(-1 to Alignment.CenterStart, 1 to Alignment.CenterEnd).forEach { (d, al) ->
            Box(Modifier.align(al).padding(horizontal = 4.dp).size(40.dp).glass(androidx.compose.foundation.shape.CircleShape).clickable { sc.launch { st.animateScrollToPage((cur + d).coerceIn(0, books.size - 1), animationSpec = hpTween(420)) } }, contentAlignment = Alignment.Center) {
                androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(com.metrolist.music.R.drawable.expand_more), null, Modifier.size(22.dp).graphicsLayer { rotationZ = if (d < 0) 90f else -90f }, tint = Color.White) }
        }
    }
    Text("Tap any book to open  \u00B7  Slide to browse", Modifier.fillMaxWidth(), style = ts(11, color = Color(0x80FFFFFF)), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
}

private val abCats = listOf("Fiction and Literature" to "%5Eliterary", "Self-Help" to "%5Eself", "Mystery and Crime" to "%5Emyster", "Sci-Fi and Fantasy" to "%5Escience", "Adventure" to "%5Eadventure", "Romance" to "%5Eromance", "Classics" to "%5Eclassic", "Poetry" to "%5Epoetry")

@Composable
fun AudiobooksTab(pc: PlayerConnection?, onEdit: () -> Unit = {}) {
    var term by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Pod>?>(null) }
    var open by remember { mutableStateOf<Pod?>(null) }
    var eps by remember { mutableStateOf<List<Ep>?>(null) }
    var shelves by remember { mutableStateOf<List<Pair<String, List<Pod>>>>(emptyList()) }
    val sc = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        shelves = listOf("Great first audiobooks" to "/genre/%5Eliterary", "Mystery and crime" to "/genre/%5Emyster", "Adventure" to "/genre/%5Eadventure", "Classics" to "?").let { l -> kotlinx.coroutines.coroutineScope { val cs = this; l.map { (n, p) -> cs.async { n to librivox(p).take(12) } }.awaitAll() } }.filter { it.second.isNotEmpty() }
    }
    LaunchedEffect(open) { eps = null; open?.let { eps = loadEpisodesFast(it.feed) } }
    androidx.activity.compose.BackHandler(enabled = open != null) { open = null }
    HpPageIn(Modifier.fillMaxWidth()) {
    val tintC by rememberArtTint(open?.art)
    Column(Modifier.fillMaxWidth().drawBehind { drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(tintC.copy(alpha = tintC.alpha * 0.1f), androidx.compose.ui.graphics.Color.Transparent), endY = size.height.coerceAtMost(1400f))) }.padding(horizontal = 16.dp)) {
        val o = open
        if (o != null) {
            HpShowHeader(o, "book", { open = null }) { val e0 = eps; if (!e0.isNullOrEmpty()) sc.launch { val fixed = e0.toMutableList(); fixed[0] = e0[0].copy(url = finalUrl(e0[0].url)); playEpisodes(pc, o, fixed, 0) } }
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
            var libMode by remember { mutableStateOf(false) }
            var langMenu by remember { mutableStateOf(false) }
            var langTick by remember { mutableIntStateOf(0) }
            val lang = remember(langTick) { S.s("ab_lang", "") }
            // header: Your Library on the left, language filter on the right (the search pill sits below, like the reference)
            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Your Library", Modifier.clip(RoundedCornerShape(50)).then(if (libMode) Modifier.background(W.Pink) else Modifier.glass(RoundedCornerShape(50), 0.8f)).pressScale().clickable { libMode = !libMode }.padding(horizontal = 16.dp, vertical = 8.dp), style = ts(13, FontWeight.SemiBold))
                Spacer(Modifier.weight(1f))
                Box {
                    Text(if (lang.isBlank()) "All languages" else lang, Modifier.clip(RoundedCornerShape(50)).glass(RoundedCornerShape(50), 0.8f).pressScale().clickable { langMenu = !langMenu }.padding(horizontal = 14.dp, vertical = 8.dp), style = ts(13, FontWeight.Medium))
                    if (langMenu) Column(Modifier.align(Alignment.TopEnd).padding(top = 40.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFF1B1B1F)).padding(vertical = 4.dp)) {
                        listOf("" to "All languages", "English" to "English", "Hindi" to "Hindi", "German" to "German", "French" to "French", "Spanish" to "Spanish").forEach { (code, label) ->
                            Text(label, Modifier.fillMaxWidth().clickable { S.put("ab_lang", code); langTick++; langMenu = false }.padding(horizontal = 16.dp, vertical = 9.dp), style = ts(14, if (lang == code) FontWeight.SemiBold else FontWeight.Normal, if (lang == code) W.Pink else Color.White))
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().height(48.dp).glass(RoundedCornerShape(50), 0.8f).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    if (term.isEmpty()) Text("Search audiobooks", style = ts(16, color = Color(0xAAFFFFFF)))
                    BasicTextField(term, { term = it }, singleLine = true, textStyle = ts(16), cursorBrush = SolidColor(W.Pink), modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { val t = term.trim(); if (t.isNotEmpty()) { results = null; sc.launch { results = librivox("/title/%5E" + java.net.URLEncoder.encode(t, "UTF-8")) } } }))
                }
            }
            Spacer(Modifier.height(14.dp))
            if (libMode) {
                // followed books, saved on this device when you tap Follow on a book
                val mine = S.keysWithPrefix("followmeta_book_").mapNotNull { k -> S.s(k).takeIf { it.isNotBlank() } }.mapNotNull { j -> try { val o = org.json.JSONObject(j); Pod(o.optString("name"), o.optString("author"), o.optString("art").ifBlank { null }, o.optString("feed")) } catch (e: Exception) { null } }
                Spacer(Modifier.height(6.dp))
                if (mine.isEmpty()) Text("Books you follow live here. Open any book and tap Follow.", Modifier.padding(8.dp), style = ts(14, color = W.Dim))
                mine.forEach { p -> Row(Modifier.fillMaxWidth().pressScale().clickable { open = p }.padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Cover(p.art, 64.dp, 10); Column(Modifier.padding(start = 14.dp)) { Text(p.name, style = ts(16, FontWeight.SemiBold), maxLines = 2, overflow = TextOverflow.Ellipsis); Text(p.author, style = ts(13, color = W.Dim), maxLines = 1) } } }
            } else if (term.isNotBlank() && (results != null || true) && results != null) {
                val r = results!!.filter { lang.isBlank() || (bookLang[it.feed] ?: "") .startsWith(lang, true) || !bookLang.containsKey(it.feed) }
                Text("Results", style = ts(20, FontWeight.SemiBold)); Spacer(Modifier.height(8.dp))
                if (r.isEmpty()) Text(if (lang.isBlank()) "No audiobooks found. Search matches the start of the title." else "Nothing in $lang here yet - try All languages.", style = ts(14, color = W.Dim))
                r.forEach { p -> Row(Modifier.fillMaxWidth().pressScale().clickable { open = p }.padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Cover(p.art, 64.dp, 10); Column(Modifier.padding(start = 14.dp)) { Text(p.name, style = ts(16, FontWeight.SemiBold), maxLines = 2, overflow = TextOverflow.Ellipsis); Text(p.author, style = ts(13, color = W.Dim), maxLines = 1) } } }
            } else {
                if (shelves.isEmpty()) Text("Loading audiobooks...", Modifier.padding(8.dp), style = ts(14, color = W.Dim))
                if (PageFlags.on("ab", "hero", false)) {
                    val topB by produceState(emptyList<Pod>()) { value = topBooks() }
                    val feat = (if (topB.size >= 4) topB else shelves.flatMap { it.second }.distinctBy { it.feed }).take(12)
                    if (feat.size >= 2) CoverFlowHero(feat, "Audiobooks", "Featured Shelf", "Tap any book to open \u00B7 slide to browse", landscape = false) { p -> open = p }
                    Spacer(Modifier.height(4.dp))
                }
                shelves.forEachIndexed { si, (n, l0) ->
                    val l = l0.filter { lang.isBlank() || !bookLang.containsKey(it.feed) || (bookLang[it.feed] ?: "").startsWith(lang, true) }
                    if (si == 1 && PageFlags.on("ab", "cats")) {
                        Text("Browse categories", Modifier.padding(top = 14.dp, bottom = 8.dp), style = ts(20, FontWeight.SemiBold))
                        val tints = listOf(Color(0xFF7B5CFF), Color(0xFF1FB57A), Color(0xFFE5484D), Color(0xFF2F7DE1), Color(0xFFE08A1E), Color(0xFFD6409F), Color(0xFF2E9CA6), Color(0xFF8A6E4B))
                        abCats.chunked(2).forEachIndexed { r, row ->
                            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                row.forEachIndexed { c, (nm, q) ->
                                    Box(Modifier.weight(1f).height(72.dp).clip(RoundedCornerShape(14.dp)).background(tints[(r * 2 + c) % tints.size]).pressScale().clickable { term = nm; results = null; sc.launch { results = librivox("/genre/$q") } }.padding(12.dp)) {
                                        Text(nm, style = ts(15, FontWeight.Bold), maxLines = 2)
                                    }
                                }
                            }
                        }
                    }
                    if (PageFlags.on("ab", "shelves") && l.isNotEmpty()) {
                    Text(n, Modifier.padding(top = 10.dp, bottom = 8.dp), style = ts(20, FontWeight.SemiBold))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        l.forEach { p -> Column(Modifier.width(130.dp).pressScale().clickable { open = p }) { Cover(p.art, 130.dp, 12); Text(p.name, Modifier.padding(top = 6.dp), style = ts(13, FontWeight.Medium), maxLines = 2, overflow = TextOverflow.Ellipsis); Text(p.author, style = ts(11, color = W.Dim), maxLines = 1) } }
                    }
                    }
                }
                EditPageButton("Edit Audiobooks", onEdit)
            }
        }
    }
    }
}
