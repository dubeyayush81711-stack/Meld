// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * One deep pool per language, so a language never has "a handful" of songs (Ayush, 14 Dec: "English, Rajasthani ye sab
 * songs aur songs ke language sab kamm").
 *
 * Three sources, in this order, because they are the only real ones Wavy has:
 *   1. the language's own chart, read to the end (the catalogue holds 147-196 rows for the languages it covers);
 *   2. the hand-written famous list for that language, resolved against the catalogue;
 *   3. live searches, starting from that language's own artists and moments, then from the artists those searches
 *      actually return, which is what carries a thin language (Rajasthani, Marathi, Tamil) to a hundred songs.
 *
 * Only tracks with positive evidence for the requested language are eligible. Duplicate uploads of one song count once,
 * and one artist takes at most four slots, so the pool has real variety.
 *
 * The pool is cached on the phone, so a card and the set builder read exactly the same songs.
 */
object LangPool {
    /** Bumped when a pool is written, so a shelf that showed the chart can redraw with the deep pool. */
    private val versionState = androidx.compose.runtime.mutableIntStateOf(0)
    var version: Int
        get() = versionState.intValue
        private set(v) { versionState.intValue = v }
    private const val KEY = "dc_lang_pool_v4_"
    private const val MAX_AGE_MS = 7L * 24 * 3_600_000L
    const val WANT = 100
    private const val PER_ARTIST = 4

    /** Artists and moments that belong to the language. Short words only: the catalogue answers phrases with nothing. */
    private val seeds: Map<String, List<String>> = mapOf(
        "rajasthani" to listOf(
            "rajasthani folk", "mame khan", "kutle khan", "kalbeliya", "ghoomar", "padharo mhare desh",
            "kesariya balam", "nimbuda", "chirmi", "mangniyar", "been music", "bhopa", "rajasthani songs",
            "marwadi songs", "gorbandh", "banna", "chokhi dhani", "jaisalmer", "udaipur", "bikaner",
            "folk rajasthan", "langa", "manganiyar", "dhola maru", "jhumar", "gavri", "terah taali",
        ),
        "marathi" to listOf(
            "ajay atul", "marathi songs", "sairat", "lai bhari", "marathi hit", "ajay gogavale",
            "ketaki mategaonkar", "shreya ghoshal marathi", "marathi romantic", "marathi lavani", "natya geet",
            "bhakti marathi", "marathi folk", "pune", "marathi garba", "marathi old songs", "asha bhosle marathi",
        ),
        "tamil" to listOf(
            "anirudh", "a r rahman", "yuvan shankar raja", "sid sriram", "harris jayaraj", "tamil hit",
            "tamil melody", "ilayaraja", "tamil kuthu", "tamil love", "vijay songs", "ajith songs",
            "tamil folk", "tamil old songs", "santhosh narayanan", "g v prakash",
        ),
        "telugu" to listOf(
            "devi sri prasad", "thaman", "sid sriram telugu", "telugu hit", "telugu melody", "telugu mass",
            "telugu love", "telugu folk", "keeravani", "telugu old songs", "telugu kuthu", "telugu romantic",
        ),
        "gujarati" to listOf(
            "gujarati garba", "gujarati raas", "navratri", "gujarati songs", "gujarati folk", "kinjal dave",
            "falguni pathak", "gujarati romantic", "gujarati old songs", "dandiya",
        ),
        "haryanvi" to listOf(
            "haryanvi", "sapna choudhary", "masoom sharma", "renuka panwar", "amit saini rohtakiya",
            "haryanvi dance", "haryanvi folk", "haryanvi romantic", "khasa aala chahar", "raj mawar",
        ),
        "bhojpuri" to listOf(
            "bhojpuri", "pawan singh", "khesari lal", "neelkamal singh", "shilpi raj", "bhojpuri dance",
            "bhojpuri romantic", "bhojpuri folk", "golu gold", "nirahua", "bhojpuri old songs", "pramod premi",
        ),
        "punjabi" to listOf(
            "punjabi", "sidhu moose wala", "diljit dosanjh", "ap dhillon", "karan aujla", "shubh",
            "punjabi romantic", "punjabi bhangra", "punjabi old songs", "jubin nautiyal punjabi", "ammy virk",
            "guru randhawa", "b praak", "harrdy sandhu", "punjabi sad",
        ),
        "hindi" to listOf(
            "arijit singh", "hindi songs", "hindi romantic", "hindi sad", "bollywood hit", "hindi old songs",
            "kishore kumar", "lata mangeshkar", "shreya ghoshal", "jubin nautiyal", "hindi dance", "hindi 90s",
            "hindi party", "atif aslam", "sonu nigam", "hindi melody",
        ),
        "international" to listOf(
            "ed sheeran", "taylor swift", "the weeknd", "drake", "billie eilish", "post malone", "dua lipa",
            "ariana grande", "bruno mars", "coldplay", "imagine dragons", "harry styles", "selena gomez",
            "justin bieber", "rihanna", "eminem", "adele", "charlie puth", "pop hits", "english songs",
            "hip hop", "rock classics", "english romantic", "edm",
        ),
    )

    fun hasSeeds(lang: String): Boolean = seeds.containsKey(LangGuard.canonical(lang))

    private fun key(lang: String) = KEY + LangGuard.canonical(lang)

    /** The pool as it is already on the phone. Never waits on the network. */
    fun cached(lang: String): List<Track> = keep(decode(S.s(key(lang), "")), lang)

    fun fresh(lang: String): Boolean {
        val raw = S.s(key(lang), "")
        if (raw.length < 40) return false
        val at = try { JSONObject(raw).optLong("at", 0L) } catch (e: Exception) { 0L }
        return System.currentTimeMillis() - at < MAX_AGE_MS
    }

    /** The pool, built if the phone does not have a fresh one. A card and the set builder both call this. */
    suspend fun ensure(lang: String, want: Int = WANT): List<Track> {
        val have = cached(lang)
        if (have.size >= want || (have.isNotEmpty() && fresh(lang))) return have
        return build(lang, want)
    }

    /** Reads the whole language chart, page by page. */
    private suspend fun chart(lang: String, pages: Int = 3): List<Track> {
        val code = LangGuard.canonical(lang)
        val out = ArrayList<Track>()
        for (p in 0 until pages) {
            val rows = try {
                Api.rpc("language_top", JSONObject().put("p_lang", code).put("p_limit", 100).put("p_offset", p * 100)) as? JSONArray
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null } ?: break
            if (rows.length() == 0) break
            out.addAll(rows.chartTracks(code))
            if (rows.length() < 100) break
        }
        return out
    }

    private suspend fun search(q: String, limit: Int = 24): List<Track> = try {
        (Api.rpc("search_all", JSONObject().put("p_q", q).put("p_limit", limit)) as? JSONObject)?.optJSONArray("songs")?.tracks().orEmpty()
    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { emptyList() }

    /** Builds one language's pool: chart, famous list, then live searches and the artists those searches name. */
    suspend fun build(lang: String, want: Int = WANT): List<Track> = withContext(Dispatchers.IO) {
        val code = LangGuard.canonical(lang)
        val got = ArrayList<Track>()
        got.addAll(chart(code))
        got.addAll(try { Curated.famous(code, 30) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { emptyList() })
        var pool = keep(got, code)
        val words = seeds[code].orEmpty()
        if (pool.size < want && words.isNotEmpty()) {
            val first = kotlinx.coroutines.coroutineScope {
                words.map { q -> async { search(q) } }.map { it.await() }
            }
            first.forEach { got.addAll(it) }
            pool = keep(got, code)
            // the artists the searches actually returned are the best seeds for the rest: a thin language has no chart
            // to read, so this is what carries it to a hundred songs
            if (pool.size < want) {
                val used = words.map { it.lowercase() }.toSet()
                val names = pool.map { QueueSeed.artistKey(it.artist) }.filter { it.length > 2 && it !in used }.distinct().take(14)
                val more = kotlinx.coroutines.coroutineScope { names.map { n -> async { search(n, 20) } }.map { it.await() } }
                more.forEach { got.addAll(it) }
                pool = keep(got, code)
            }
        }
        if (pool.isNotEmpty()) { S.put(key(code), encode(pool, System.currentTimeMillis())); version++ }
        android.util.Log.i("WavyLang", "pool " + code + " chart=" + got.size + " kept=" + pool.size + " want=" + want)
        pool
    }

    /**
     * Keeps only songs verified as this language, one entry per song, and at most four
     * songs per artist so the pool has real variety instead of one singer's discography.
     */
    fun keep(list: List<Track>, lang: String): List<Track> {
        val code = LangGuard.canonical(lang)
        val out = ArrayList<Track>()
        val seen = HashSet<String>()
        val per = HashMap<String, Int>()
        for (t in list) {
            if (t.id.isBlank() || t.title.isBlank()) continue
            if (!LangGuard.eligible(t, listOf(code))) continue
            if (!seen.add(t.id)) continue
            if (!seen.add(QueueSeed.songKey(t))) continue
            val a = QueueSeed.artistKey(t.artist)
            if (a.isNotBlank() && (per[a] ?: 0) >= PER_ARTIST) continue
            per[a] = (per[a] ?: 0) + 1
            out.add(t)
        }
        return out
    }

    private fun encode(list: List<Track>, at: Long): String {
        val arr = JSONArray()
        list.forEach { t ->
            arr.put(JSONObject().put("i", t.id).put("t", t.title).put("a", t.artist)
                .put("c", t.cover ?: "").put("d", t.dur).put("ai", t.artistId ?: "").put("al", t.album ?: "")
                .put("cl", JSONArray(LangGuard.chartLanguages(t).toList())))
        }
        return JSONObject().put("at", at).put("tracks", arr).toString()
    }

    private fun decode(raw: String): List<Track> {
        if (raw.isBlank()) return emptyList()
        return try {
            val arr = JSONObject(raw).optJSONArray("tracks") ?: return emptyList()
            (0 until arr.length()).mapNotNull { i ->
                val t = arr.optJSONObject(i) ?: return@mapNotNull null
                val id = t.optString("i")
                if (id.isBlank()) null else Track(id, t.optString("t"), t.optString("a"),
                    t.optString("c").takeIf { it.isNotBlank() }, t.optInt("d"),
                    t.optString("ai").takeIf { it.isNotBlank() }, t.optString("al").takeIf { it.isNotBlank() }).also { track ->
                    t.optJSONArray("cl")?.let { labels ->
                        for (index in 0 until labels.length()) LangGuard.rememberChart(labels.optString(index), listOf(track))
                    }
                }
            }
        } catch (e: Exception) { emptyList() }
    }
}
