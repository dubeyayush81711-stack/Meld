// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlinx.coroutines.async
import org.json.JSONArray
import org.json.JSONObject

private var tileCache: List<Pair<String, String>>? = null

/** (language code, title) pairs from the backend. */
suspend fun languageTiles(): List<Pair<String, String>> {
    tileCache?.let { return it }
    val arr = try { Api.rpc("language_tiles") as? JSONArray } catch (e: Exception) { null } ?: return emptyList()
    val l = (0 until arr.length()).map { arr.getJSONObject(it) }.map { it.getString("lang") to it.getString("title") }
    tileCache = l
    return l
}

/** One page of the Music tab feed for the chosen languages (titles). Empty selection = the mixed For You feed. Ranked by the backend's chart rank, interleaved across languages. */
suspend fun feedPage(titles: List<String>, offset: Int, seed: String): List<Track> {
    // never show a song the user already heard. The first three pages are fetched at the same time (was one after the other), more only if still short.
    val out = ArrayList<Track>(); val seen = HashSet<String>()
    val step = if (titles.isEmpty()) 30 else 24 * titles.size
    val first = kotlinx.coroutines.coroutineScope {
        (0 until 3).map { k -> async { try { rawPage(titles, offset + k * step, seed) } catch (e: Exception) { if (k == 0) throw e else emptyList() } } }.map { it.await() }
    }
    for (raw in first) for (t in Played.filter(LangGuard.filter(raw))) if (seen.add(t.id)) out.add(t)
    var off = offset + 3 * step; var tries = 0
    while (tries < 3 && out.size < 12) {
        val raw = try { rawPage(titles, off, seed) } catch (e: Exception) { emptyList() }
        if (raw.isEmpty()) break
        for (t in Played.filter(LangGuard.filter(raw))) if (seen.add(t.id)) out.add(t)
        off += raw.size; tries++
    }
    // The server lists are small (Hindi has about 120 songs) and heard songs are removed, so when few are left, fill up from live YouTube Music searches (rotating topics), still limited to the selected languages and never heard before.
    if (out.size < 20 && titles.isNotEmpty()) {
        val topics = listOf("new %s songs 2026", "latest %s hit songs", "%s romantic songs", "%s sad songs", "%s party songs", "%s trending songs", "%s old classic songs")
        val base = (seed.hashCode() and Int.MAX_VALUE).toLong() + FeedRot.n
        val junk = Regex("(?i)cover|karaoke|slowed|reverb|8d|sped up|remix|instrumental")
        val extra = try { kotlinx.coroutines.coroutineScope {
            titles.flatMap { lg -> val l = when (lg.lowercase()) { "south" -> "tamil telugu"; "international" -> "english"; else -> lg.lowercase() }
                (0 until 2).map { k -> async { try { kotlinx.coroutines.withTimeoutOrNull(8000) { liveSongs(topics[((base + k) % topics.size).toInt()].format(l)).tracks() } ?: emptyList() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { emptyList<Track>() } } } }.map { it.await() }.flatten()
        } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { emptyList() }
        for (t in Played.filter(LangGuard.filter(extra.filter { !junk.containsMatchIn(it.title) }))) if (seen.add(t.id)) out.add(t)
    }
    return out
}

/** Manual refresh moves the language lists deeper (8 songs per press, wraps after 11) so the Refresh button brings songs that were not on screen before. */
object FeedRot { @Volatile var n = 0; fun next() { n = (n + 1) % 12 } }

private suspend fun rawPage(titles: List<String>, offset: Int, seed: String): List<Track> {
    if (titles.isEmpty()) return (Api.rpc("player_feed_ig", JSONObject().put("p_limit", 30).put("p_offset", offset).put("p_region", "IN").put("p_seed", seed)) as? JSONArray).tracks()
    val tiles = languageTiles()
    val southLanguages = setOf("tamil", "telugu", "kannada", "malayalam")
    val codes = titles.mapNotNull { t -> if (t.lowercase() in southLanguages) t.lowercase() else tiles.firstOrNull { it.second.equals(t, true) || it.first.equals(t, true) }?.first }
    if (codes.isEmpty()) return emptyList()
    val per = 24
    val lists = kotlinx.coroutines.coroutineScope {
        codes.map { c -> async { try { kotlinx.coroutines.withTimeoutOrNull(8000) { (Api.rpc("language_top", JSONObject().put("p_lang", if (c in southLanguages) "south" else c).put("p_limit", per).put("p_offset", offset / codes.size + FeedRot.n * 8).also { if (c in southLanguages) it.put("p_sublang", c) }) as? JSONArray).chartTracks(c) } ?: emptyList() } catch (e: Exception) { emptyList() } } }.map { it.await() }
    }
    val out = ArrayList<Track>()
    for (i in 0 until per) for (l in lists) l.getOrNull(i)?.let { if (LangGuard.quality(it)) out.add(it) }
    return out.chunked(6).flatMap { g -> g.sortedBy { Math.abs((seed + it.id).hashCode()) % 100 } }
}

private val NK_JUNK = Regex("\\(.*?\\)|\\[.*?\\]|official|video|audio|lyrical|lyrics|\\bhd\\b|[^a-z0-9\u0900-\u0DFF ]")
private val NK_WS = Regex("\\s+")
private val NK_SPLIT = Regex("[,&]| x | feat\\.?")
fun normKey(t: Track) = (t.title.lowercase().replace(NK_JUNK, " ").replace(NK_WS, " ").trim() + "|" + t.artist.lowercase().split(NK_SPLIT).first().trim())

/** Songs the user has already seen in the language feed; kept across refreshes so repeats do not come back. */
object Played {
    private var mem: LinkedHashSet<String>? = null
    @Synchronized fun reset() { mem = null; Thread { S.put("played_hist", "") }.start() }
    @Synchronized private fun load(): LinkedHashSet<String> = mem ?: LinkedHashSet(S.s("played_hist").split("\n").filter { it.isNotBlank() }).also { mem = it }
    @Synchronized fun mark(t: Track) { val h = load(); h.remove(t.id); h.add(t.id); h.remove("k:" + normKey(t)); h.add("k:" + normKey(t)); while (h.size > 4000) h.remove(h.first()); val snap = h.joinToString("\n"); Thread { S.put("played_hist", snap) }.start() }
    /** The ids already heard, without the name keys, so a plan can exclude them by id. */
    fun ids(): Set<String> = load().filter { !it.startsWith("k:") }.toSet()

    fun filter(list: List<Track>): List<Track> {
        val h = load(); val seen = HashSet<String>(); val out = ArrayList<Track>()
        for (t in list) { val k = "k:" + normKey(t); if (t.id in h || k in h) continue; if (!seen.add(k) || !seen.add(t.id)) continue; out.add(t) }
        return out
    }
}

/** Every song that was opened, even if it stopped a moment later. Newest first, one entry per song, last 100. */
object Recent {
    var list by androidx.compose.runtime.mutableStateOf<List<Track>>(emptyList())
    private var loaded = false
    private fun key() = "recent_tracks_" + (Api.uid ?: "")
    @Synchronized fun reset() { loaded = false; list = emptyList() }
    @Synchronized fun load() {
        if (loaded) return; loaded = true
        // One-time fresh start (owner's choice): the server rows were cleared, so this phone's old history, taste and like cache go too. Language choice stays.
        if (!S.b("fresh_start_v1")) { S.clearPrefix("taste_v1", "played_hist", "recent_tracks_", "liked_"); try { TasteProfile.reset(); Played.reset(); PlayCount.reset() } catch (e: Exception) { }; S.put("fresh_start_v1", true) }
        list = try { val a = org.json.JSONArray(S.s(key(), "[]")); (0 until a.length()).map { val o = a.getJSONObject(it); Track(o.getString("i"), o.getString("t"), o.getString("a"), o.optString("c").ifBlank { null }, o.optInt("d"), o.optString("x").ifBlank { null }, o.optString("l").ifBlank { null }) } } catch (e: Exception) { emptyList() }
    }
    @Synchronized fun add(t: Track) {
        load(); PlayCount.bump(t); val n = (listOf(t) + list.filter { it.id != t.id }).take(100); list = n
        val snap = org.json.JSONArray().also { a -> n.forEach { a.put(org.json.JSONObject().put("i", it.id).put("t", it.title).put("a", it.artist).put("c", it.cover ?: "").put("d", it.dur).put("x", it.artistId ?: "").put("l", it.album ?: "")) } }.toString()
        Thread { S.put(key(), snap) }.start()
    }
}

/** Preserve the actual sublanguage on the combined South chart. */
internal fun JSONArray?.chartTracks(code: String): List<Track> {
    if (this == null) return emptyList()
    return (0 until length()).mapNotNull { i -> optJSONObject(i)?.let { row ->
        row.toTrack().also { track ->
            LangGuard.rememberChart(row.optString("sublang").ifBlank { code }, listOf(track))
        }
    } }
}

/** Chart seeds stay inside each selected language, never the India-wide feed. */
suspend fun selectedChartPicks(perLanguage: Int = 18): List<Track> = kotlinx.coroutines.coroutineScope {
    val selected = LangGuard.selected().map { LangGuard.canonical(it) }.distinct()
    if (selected.isEmpty()) return@coroutineScope emptyList()
    val lists = selected.map { code -> async {
        try {
            val southLanguage = code in setOf("tamil", "telugu", "kannada", "malayalam")
            val args = JSONObject().put("p_lang", if (southLanguage) "south" else code).put("p_limit", perLanguage)
            if (southLanguage) args.put("p_sublang", code)
            val rows = (Api.rpc("language_top", args) as? JSONArray).chartTracks(code)
            rows.filter { LangGuard.matches(it, code) }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { emptyList<Track>() }
    } }.map { it.await() }
    // popularity first: the language charts decide the order. The curated famous list only fills gaps when a chart
    // comes back short, so a shelf never falls to obscure uploads (Ayush, Dec 11)
    val out = ArrayList<Track>()
    for (i in 0 until perLanguage) lists.forEach { it.getOrNull(i)?.let(out::add) }
    if (out.size < perLanguage) {
        selected.forEach { code -> Curated.warm(code); Curated.cached(code).forEach { if (out.size < perLanguage && out.none { o -> o.id == it.id }) out.add(it) } }
    }
    out.distinctBy { it.id }
}

suspend fun Feed.withLanguageCharts(): Feed {
    val chart = selectedChartPicks()
    // No language picks and no readable history: there is nothing to filter by, so the feed is left exactly as served.
    if (chart.isEmpty()) return copy(sections = sections.map { sec -> if (sec.tracks.isEmpty()) sec else sec.copy(tracks = LangGuard.filter(sec.tracks)) })
    val made = sections.firstOrNull { it.type == "made_for_you" }
    val mixed = ArrayList<Track>(); val personal = made?.tracks.orEmpty()
    for (i in 0 until maxOf(personal.size, chart.size * 2)) {
        personal.getOrNull(i)?.let(mixed::add)
        if (i % 2 == 0) chart.getOrNull(i / 2)?.let(mixed::add)
    }
    val daily = (made ?: Section("made_for_you", "made_for_you", "Made for you", "Your languages", null, emptyList(), emptyList(), emptyList()))
        .copy(tracks = varied(mixed.distinctBy { it.id }, 3).take(40))
    val regional = Section("language_hits", "trending", "Hits in your languages", "From language charts", chart.firstOrNull()?.cover, chart, emptyList(), emptyList())
    // two rows so the shelf is honest about what it is: this week's releases, and the songs that stay famous
    val newOnes = chart.filter { NewRelease.isRecent(it) }
    // only the languages this listener actually plays: a Bhojpuri listener never gets an English hit here
    val langs = LangGuard.selected().map { LangGuard.canonical(it) }.distinct()
    // cache only here: the shelf must never wait on catalogue lookups while the app is opening. "All-time hits" is the
    // hand-written famous list, not this week's chart: the chart is mostly new releases, so calling it all-time was wrong
    val allTime = try {
        val l = ArrayList<Track>()
        for (code in langs) {
            Curated.warmFamous(code)
            val src = Curated.famousCached(code).ifEmpty { Curated.cached(code) }
            for (t in src) if (l.none { it.id == t.id }) l.add(t)
        }
        l.take(18)
    } catch (e: Exception) { emptyList() }
    val extra = ArrayList<Section>()
    if (newOnes.isNotEmpty()) extra.add(Section("new_releases", "trending", "New releases", "Fresh in your languages", newOnes.firstOrNull()?.cover, newOnes, emptyList(), emptyList()))
    if (allTime.isNotEmpty()) extra.add(Section("all_time_hits", "trending", "All-time hits", "The ones everyone knows", allTime.firstOrNull()?.cover, allTime, emptyList(), emptyList()))
    // every shelf, not only the chart rows, must speak the listener's languages: a personal mix or an album row that
    // slipped in an English or Punjabi song for a Hindi-only listener is exactly what he kept reporting (Ayush, Dec 12).
    // A song whose language cannot be read from its text is kept: a wrong guess must never empty a shelf.
    val clean = (listOf(daily, regional) + extra + sections.filter { it.type != "made_for_you" && it.type != "trending" })
        .map { sec -> if (sec.tracks.isEmpty()) sec else sec.copy(tracks = LangGuard.filter(sec.tracks)) }
        // A shelf used to be deleted when the language filter left fewer than three songs on it, which is how the feed
        // lost shelf after shelf: the filter is right to drop a song it cannot prove, but dropping the whole row hides
        // everything the row still had (main, 17 Dec: the home feed came back with By occasion, the mood chips and Hot
        // for you, and little else). A shelf now goes only when nothing on it survives the filter.
        .filter { it.tracks.isNotEmpty() || it.type == "made_for_you" }
    return copy(sections = clean)
}
