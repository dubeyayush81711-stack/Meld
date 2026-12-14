// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import androidx.compose.material3.Text
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wavy.music.extensions.toMediaItem
import com.wavy.music.playback.PlayerConnection
import com.wavy.music.playback.queues.ListQueue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer

/**
 * Ready-made playlists for the moments people actually play music for: a wedding, a party, a birthday,
 * old Bollywood. Every song is a real song that the catalogue returns for a search, so a card never plays
 * a placeholder. Names and picks are Wavy's own: no other service's playlist is copied.
 */
object Collections {
    data class Shelf(val id: String, val name: String, val tracks: List<Track>, val group: String = "occasion")

    /** One moment people build a playlist for: the songs everyone knows, and the single words the catalogue answers to. */
    private data class Theme(val id: String, val name: String, val seeds: List<String>, val words: List<String>)

    /**
     * Seeds are song names, and they are asked for one by one. The words are the short queries the catalogue really
     * answers: a phrase like "wedding hindi songs" comes back with nought to two rows, while "mehndi" or "sangeet"
     * comes back with a dozen (measured against the live function, 14 Dec).
     */
    private val themes = listOf(
        Theme("wedding", "Wedding", listOf(
            "Mehndi Laga Ke Rakhna", "Bole Chudiyan", "Suraj Hua Maddham", "Tujhe Dekha To",
            "Kuch Kuch Hota Hai", "Aaj Hai Sagai", "Pehla Nasha", "Mere Yaar Ki Shaadi Hai"),
            listOf("wedding", "sangeet", "mehndi", "baraat", "shaadi", "dulhan", "shaadi songs")),
        Theme("party", "Party", listOf(
            "Kala Chashma", "Badtameez Dil", "Desi Girl", "Chammak Challo", "London Thumakda",
            "Gallan Goodiyaan", "Tune Maari Entriyaan", "Ghungroo", "Kar Gayi Chull"),
            listOf("party", "club", "dance", "nachle", "bhangra", "dj", "party songs")),
        Theme("birthday", "Birthday", listOf(
            "Happy Birthday", "Birthday Bash", "Janamdin", "Birthday"),
            listOf("birthday", "janamdin", "birthday songs")),
        Theme("old", "Old Bollywood", listOf(
            "Lag Ja Gale", "Mera Joota Hai Japani", "Kahin Door Jab Din Dhal Jaye",
            "Zindagi Ek Safar Hai Suhana", "Chura Liya Hai Tumne", "O Mere Dil Ke Chain",
            "Dum Maro Dum", "Abhi Na Jao Chhod Kar", "Tere Bina Zindagi Se", "Dil Kya Kare",
            "Mere Naina Sawan Bhadon"),
            listOf("old is gold", "kishore kumar", "lata mangeshkar", "retro", "mohammed rafi", "mukesh")),
    )

    /** The languages he can get a playlist for. Only the ones the catalogue really has songs for are shown. */
    /** A language card needs at least this many proven songs; fewer and it is not offered at all. */
    const val MIN_CARD = 40
    private val LANGS = listOf("hindi", "punjabi", "bhojpuri", "haryanvi", "rajasthani", "marathi", "tamil", "telugu", "gujarati", "international")
    private val LANG_NAMES = mapOf(
        "hindi" to "Hindi", "punjabi" to "Punjabi", "bhojpuri" to "Bhojpuri", "haryanvi" to "Haryanvi",
        "rajasthani" to "Rajasthani", "marathi" to "Marathi", "tamil" to "Tamil", "telugu" to "Telugu",
        "gujarati" to "Gujarati", "international" to "English",
    )

    /** Fills a card up to ~100 songs: no repeats (the same song uploaded twice counts once), and no artist takes more than four of them. */
    internal fun fill(list: List<Track>, limit: Int = 100, perArtist: Int = 4): List<Track> {
        val out = ArrayList<Track>(limit)
        val seen = HashSet<String>()
        val byArtist = HashMap<String, Int>()
        for (t in list) {
            if (t.id.isBlank() || !seen.add(t.id)) continue
            // the same song is often uploaded several times: one entry per song, not per upload
            if (!seen.add("k:" + QueueSeed.songKey(t))) continue
            val a = norm(t.artist)
            val n = byArtist[a] ?: 0
            if (a.isNotBlank() && n >= perArtist) continue
            byArtist[a] = n + 1
            out.add(t)
            if (out.size >= limit) break
        }
        return out
    }

    /** Real songs for one search, minus the noise versions (remix, karaoke, cover, sped up). */
    private suspend fun collect(query: String, take: Int = 10): List<Track> {
        val r = try {
            kotlinx.coroutines.withTimeoutOrNull(8_000) { Api.rpc("search_all", JSONObject().put("p_q", query).put("p_limit", take + 6)) }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
        val songs = (r as? JSONObject)?.optJSONArray("songs").tracks() ?: return emptyList()
        return songs.filter { !noisy.containsMatchIn(it.title) }.take(take)
    }

    /** One language card from that language's own pool: the same widened pool the set builder reads. */
    private suspend fun langShelf(code: String): Shelf? {
        // the pool is built once per language and shared: the card used to read one chart page while the builder read
        // another, so the two could disagree about how many songs a language really has (Ayush, 14 Dec)
        // never make the card wait on a cold build (about sixty requests): show what is cached, build behind it, and let
        // the next pass pick up the deeper pool
        val have = LangPool.cached(code)
        var source = "cached"
        var pool = have
        if (have.size < LangPool.WANT) {
            // a cold pool may still be building: ask for it briefly, and never leave the card empty because of it
            val got = try { kotlinx.coroutines.withTimeoutOrNull(5_000) { LangPool.ensure(code, LangPool.WANT) } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
            if (got != null && got.size > pool.size) { pool = got; source = "pool" }
            if (pool.isEmpty()) {
                // no chart rows for this language (Gujarati, Rajasthani, Marathi have none): give the pool the time it
                // needs rather than showing no card at all, then fall back to the chart for anything left
                val built = try { kotlinx.coroutines.withTimeoutOrNull(12_000) { LangPool.build(code, LangPool.WANT) } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
                if (built != null && built.size > pool.size) { pool = built; source = "pool" }
                if (pool.isEmpty()) {
                    pool = try { Curated.forLanguage(code, 60) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { emptyList() }
                    source = "chart"
                }
            }
            if (pool.size < LangPool.WANT) {
                val bg = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO)
                bg.launch { try { LangPool.build(code, LangPool.WANT) } catch (e: Exception) { } }
            }
        }
        val tracks = fill(LangGuard.strictFilter(pool, listOf(code)))
        // one log line per card: which pool it read and how many songs it holds, so the numbers on screen can be traced
        android.util.Log.i("WavyPool", "card " + code + " source=" + source + " cached=" + have.size + " used=" + pool.size + " shown=" + tracks.size)
        // a card with a handful of songs is not a playlist, but a card with nothing is a bug: keep the real ones
        if (tracks.size < MIN_CARD) return null  // below the floor a card is hidden, never shown thin (Main, 14 Dec)
        return Shelf("lang_" + code, LANG_NAMES[code] ?: code, tracks, group = "language")
    }

    /** The languages the cards may speak: what the listener picked, and every language only when he asked for a mix. */
    internal fun allowedLangs(): List<String> {
        val picked = try { LangGuard.selected().map { LangGuard.canonical(it) }.filter { it in LANGS }.distinct() } catch (e: Exception) { emptyList() }
        return if (picked.isEmpty() && "any" in LangGuard.selected()) LANGS.filterNot { it == "international" } else picked
    }

    private const val KEY = "dc_coll_v2"   // dc_ = plain data cache, so writing it never reconfigures the audio chain
    private const val MAX_AGE_MS = 14L * 24 * 60 * 60 * 1000

    private fun norm(s: String): String =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFKD).replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()

    private val noisy = Regex("(?i)\\b(remix|remixed|sped up|slowed|jhankar|reverb|lofi|lo-fi|8d|bass boosted|cover|karaoke|instrumental|live|version|mix)\\b")

    fun cached(): List<Shelf> {
        val raw = S.s(KEY, "")
        if (raw.isBlank()) return emptyList()
        return try { parse(JSONObject(raw)) } catch (e: Exception) { emptyList() }
    }

    fun isFresh(): Boolean {
        val raw = S.s(KEY, "")
        if (raw.isBlank()) return false
        return try {
            val at = JSONObject(raw).optLong("at", 0L)
            System.currentTimeMillis() - at < MAX_AGE_MS
        } catch (e: Exception) { false }
    }

    /** Best real match for one seed: the closest title, clean studio version first. */
    private suspend fun pick(seed: String): Track? {
        val r = try {
            kotlinx.coroutines.withTimeoutOrNull(8_000) { Api.rpc("search_all", JSONObject().put("p_q", seed).put("p_limit", 6)) }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
        val songs = (r as? JSONObject)?.optJSONArray("songs").tracks()
        if (songs.isNullOrEmpty()) return null
        val ns = norm(seed)
        val named = songs.filter { val t = norm(it.title); t.isNotBlank() && (t == ns || t.contains(ns) || ns.contains(t)) }
        if (named.isEmpty()) return null
        return named.firstOrNull { !noisy.containsMatchIn(it.title) } ?: named.first()
    }

    /**
     * The cards are built once per process, off the screen's own lifecycle: a Home row that scrolls out of the list, or
     * a person who taps Browse while the pool is still building, used to cancel the whole build and leave Home with no
     * cards at all (proven on the emulator, 14 Dec: eleven restarts, then nothing). Each card is published the moment it
     * is ready, so "By language" lands in about a second and "By occasion" fills in behind it.
     */
    private val buildScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO + kotlinx.coroutines.SupervisorJob())
    private val building = java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile private var ready: List<Shelf> = emptyList()
    @Volatile private var lastFailAt = 0L
    @Volatile private var readySelection: Set<String>? = null
    /** Bumped as each card is ready; the Home row redraws on it instead of waiting for the whole pool. */
    var version by mutableStateOf(0)
        private set

    /** What the cards should show right now: this run's cards first, then the saved ones. */
    fun current(): List<Shelf> = ready.ifEmpty { cached() }.mapNotNull { shelf ->
        val tracks = LangGuard.filter(shelf.tracks)
        shelf.copy(tracks = tracks).takeIf { tracks.isNotEmpty() }
    }

    fun ensure() {
        val selection = LangGuard.selected().toSet()
        if (selection.isEmpty()) return
        val have = current()
        if (have.isNotEmpty() && isFresh() && readySelection == selection) {
            if (ready.isEmpty()) { ready = have; version++ }
            return
        }
        if (System.currentTimeMillis() - lastFailAt < 60_000L) return
        if (!building.compareAndSet(false, true)) return
        buildScope.launch {
            try {
                val got = resolveAll { list ->
                    if (selection == LangGuard.selected().toSet()) { ready = list; version++ }
                }
                if (selection == LangGuard.selected().toSet()) {
                    readySelection = selection
                    ready = got
                    if (got.isNotEmpty()) save(got) else lastFailAt = System.currentTimeMillis()
                }
                android.util.Log.i("WavyPool", "build done shelves=" + got.size + " version=" + version)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                lastFailAt = System.currentTimeMillis()
                android.util.Log.w("WavyPool", "build failed: " + (e.message ?: "?"))
            } finally { building.set(false); version++ }
        }
    }

    /** All the cards at once, and the seeds of each card at once: the first Home visit must not wait on 30 searches in a row. */
    suspend fun resolveAll(publish: (List<Shelf>) -> Unit = {}): List<Shelf> = withContext(Dispatchers.IO) {
        kotlinx.coroutines.coroutineScope {
            // Both rows respect the current explicit language picks.
            val chosen = try { LangGuard.selected().map { LangGuard.canonical(it) }.filter { it in LANGS }.distinct() } catch (e: Exception) { emptyList<String>() }
            val picked = allowedLangs()
            val occasionLangs: List<String?> = if ("any" in LangGuard.selected() && chosen.isEmpty()) listOf(null) else chosen
            val out = java.util.Collections.synchronizedList(ArrayList<Shelf>())
            fun push(s: Shelf?) {
                if (s == null) return
                synchronized(out) { if (out.none { it.id == s.id }) out.add(s) }
                publish(out.toList())
            }
            val occasionJobs = themes.flatMap { th ->
                occasionLangs.map { lang -> async { push(try { occasion(th, lang, occasionLangs.size > 1) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }) } }
            }
            val langJobs = picked.map { code -> async { push(try { langShelf(code) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }) } }
            langJobs.awaitAll()
            occasionJobs.awaitAll()
            val done = out.toList()
            android.util.Log.i("WavyPool", "resolveAll langs=" + picked.size + " shelves=" + done.size + " (lang=" + done.count { it.group == "language" } + " occasion=" + done.count { it.group == "occasion" } + ")")
            done
        }
    }

    /**
     * One card: the songs everybody knows for that moment, the catalogue's short answers for that moment, and the
     * language's own chart as the tail so the card really reaches about a hundred songs instead of stopping at a dozen.
     */
    private suspend fun occasion(th: Theme, lang: String?, splitByLanguage: Boolean): Shelf? {
        val picks = kotlinx.coroutines.coroutineScope {
            th.seeds.map { seed -> async { try { pick(seed) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null } } }.awaitAll()
        }
        // Reject candidates with no positive language evidence.
        fun fits(t: Track) = if (lang == null) LangGuard.ok(t) else LangGuard.matches(t, lang)
        val got = ArrayList<Track>()
        picks.filterNotNull().forEach { t -> if (fits(t)) got.add(t) }
        for (w in th.words) {
            if (got.size >= 60) break
            got.addAll(collect(w))
        }
        // the language's chart behind them: real songs of the same language, so the card is a playlist and not a sampler
        if (got.size < 60 && lang != null) {
            val chart = try {
                val rows = Api.rpc("language_top", JSONObject().put("p_lang", lang).put("p_limit", 100).put("p_offset", 0)) as? JSONArray
                rows.chartTracks(lang)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { emptyList() }
            got.addAll(chart)
        }
        // nothing that clearly belongs to another language, so a Hindi card never carries a Punjabi song
        val same = got.filter { fits(it) }
        val done = fill(same)
        if (done.size < 3) return null
        val label = if (splitByLanguage && lang != null) th.name + " \u00b7 " + (LANG_NAMES[lang] ?: lang) else th.name
        return Shelf("occ_" + th.id + (if (lang != null) "_" + lang else ""), label, done)
    }

    private fun save(list: List<Shelf>) {
        try {
            val arr = JSONArray()
            list.forEach { s ->
                val tr = JSONArray()
                s.tracks.forEach { t ->
                    tr.put(JSONObject().put("i", t.id).put("t", t.title).put("a", t.artist)
                        .put("c", t.cover ?: "").put("d", t.dur).put("ai", t.artistId ?: "").put("al", t.album ?: ""))
                }
                arr.put(JSONObject().put("id", s.id).put("name", s.name).put("g", s.group).put("tracks", tr))
            }
            S.put(KEY, JSONObject().put("at", System.currentTimeMillis()).put("shelves", arr).toString())
        } catch (e: Exception) { }
    }

    private fun parse(o: JSONObject): List<Shelf> {
        val arr = o.optJSONArray("shelves") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val s = arr.optJSONObject(i) ?: return@mapNotNull null
            val tr = s.optJSONArray("tracks") ?: JSONArray()
            val tracks = (0 until tr.length()).mapNotNull { j ->
                val t = tr.optJSONObject(j) ?: return@mapNotNull null
                val id = t.optString("i")
                if (id.isBlank()) null else Track(id, t.optString("t"), t.optString("a"),
                    t.optString("c").takeIf { it.isNotBlank() }, t.optInt("d"),
                    t.optString("ai").takeIf { it.isNotBlank() }, t.optString("al").takeIf { it.isNotBlank() })
            }
            if (tracks.size < 3) null else Shelf(s.optString("id"), s.optString("name"), tracks, s.optString("g", "occasion"))
        }
    }
}

/** Playlists for you, split into the two ways people look for them: by language and by occasion. A tap plays the
 *  whole card from the first song, shuffle off, which is what "Play all" means here. */
@Composable
fun CollectionsShelf(pc: PlayerConnection?) {
    // the pool lives outside this row: leaving Home no longer throws the build away, and each card redraws as it lands
    val poolVersion = Collections.version
    var shelves by remember { mutableStateOf(Collections.current()) }
    LaunchedEffect(poolVersion, Builder.version, HomeRefresh.n) {
        shelves = Collections.current()
        Collections.ensure()
    }
    android.util.Log.i("WavyPool", "shelf row cards=" + shelves.size + " version=" + poolVersion)
    if (shelves.isEmpty()) { android.util.Log.i("WavyPool", "shelf hidden: nothing to show"); return }
    Column(Modifier.fillMaxWidth()) {
        Text("Playlists for you", Modifier.padding(start = 20.dp, bottom = 4.dp), style = ts(20, FontWeight.SemiBold))
        listOf("language" to "By language", "occasion" to "By occasion").forEach { (group, heading) ->
            val list = shelves.filter { it.group == group }
            if (list.isEmpty()) return@forEach
            Text(heading, Modifier.padding(start = 20.dp, top = 14.dp, bottom = 10.dp), style = ts(16, FontWeight.SemiBold, color = Color(0xFFB9B2C4)))
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                items(list, key = { it.id }) { s -> CollectionCard(s, pc) }
            }
        }
        Spacer(Modifier.height(28.dp))
    }
}

@Composable
private fun CollectionCard(s: Collections.Shelf, pc: PlayerConnection?) {
    Box(Modifier.width(152.dp).height(152.dp).clip(RoundedCornerShape(18.dp)).clickable {
        val p = pc ?: return@clickable
        try { p.player.shuffleModeEnabled = false } catch (e: Exception) { }
        val tracks = LangGuard.filter(s.tracks)
        if (tracks.isNotEmpty()) p.playQueue(ListQueue(s.name, tracks.map { it.toMeta().toMediaItem() }, 0))
    }) {
        Cover(s.tracks.firstOrNull()?.cover, 152.dp, 18)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color(0xB3000000))))
        Column(Modifier.align(Alignment.BottomStart).padding(12.dp)) {
            Text(s.name, style = ts(17, FontWeight.Bold, Color.White), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text((if (s.tracks.size == 1) "1 song" else s.tracks.size.toString() + " songs") + " \u00B7 Play all", style = ts(11, color = Color(0xCCFFFFFF)), maxLines = 1)
        }
    }
}
