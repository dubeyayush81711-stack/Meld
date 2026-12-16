// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/** Ranked song-level evidence shared by the language cards and set builder. */
object LangPool {
    /** Bumped when a pool is written, so a shelf that showed the chart can redraw with the deep pool. */
    private val versionState = androidx.compose.runtime.mutableIntStateOf(0)
    var version: Int
        get() = versionState.intValue
        private set(v) { versionState.intValue = v }
    // v7: the fame gate moved from the top 50 to the top 100, so a v6 pool is short by construction.
    private const val KEY = "dc_lang_pool_v7_"
    private const val MAX_AGE_MS = Refresh.CHART_MS
    const val WANT = 100
    /**
     * The floor for showing a language at all. It was 40, which hid Bhojpuri at 39 verified hits and every southern
     * language, so the wizard offered five languages out of seventeen (Ayush, 16 Dec). Three songs make a set, so
     * ten verified hits is the point where a language can actually be played and not a number on a card.
     */
    const val MIN_GOOD = 10
    private const val PER_ARTIST = 4

    private fun key(lang: String) = KEY + LangGuard.canonical(lang)

    /** The pool as it is already on the phone. Never waits on the network. */
    fun cached(lang: String): List<Track> = keep(decode(S.s(key(lang), "")) + LangWarm.cached(lang), lang)

    fun fresh(lang: String): Boolean {
        val raw = S.s(key(lang), "")
        if (raw.isBlank()) return false
        val at = try { JSONObject(raw).optLong("at", 0L) } catch (e: Exception) { 0L }
        val size = try { JSONObject(raw).optJSONArray("tracks")?.length() ?: 0 } catch (e: Exception) { 0 }
        val ttl = if (size >= MIN_GOOD) MAX_AGE_MS else 30 * 60_000L
        return System.currentTimeMillis() - at < ttl
    }

    suspend fun ensure(lang: String, want: Int = WANT): List<Track> {
        val have = cached(lang)
        if (fresh(lang)) return have
        val code = LangGuard.canonical(lang)
        return locks.getOrPut(code) { kotlinx.coroutines.sync.Mutex() }.withLock {
            if (fresh(code)) cached(code) else build(code, want)
        }
    }

    private val locks = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.sync.Mutex>()
    private val south = setOf("tamil", "telugu", "kannada", "malayalam")

    private suspend fun chart(code: String): List<PoolQuality.Evidence> {
        val out = ArrayList<PoolQuality.Evidence>()
        for (p in 0 until 3) {
            val args = JSONObject().put("p_lang", if (code in south) "south" else code)
                .put("p_limit", 100).put("p_offset", p * 100)
            if (code in south) args.put("p_sublang", code)
            val rows = Api.rpc("language_top", args) as? JSONArray ?: break
            var past = false
            for (index in 0 until rows.length()) {
                val row = rows.optJSONObject(index) ?: continue
                val track = row.toTrack()
                LangGuard.rememberChart(row.optString("sublang").ifBlank { code }, listOf(track))
                val rank = row.optInt("rank").takeIf { it > 0 }
                // the rows arrive in chart order, so once a rank is past the fame gate nothing later can qualify
                if (rank != null && rank > PoolQuality.FAME_RANK) { past = true; break }
                out.add(PoolQuality.Evidence(track, rank))
            }
            if (past || rows.length() < 100) break
        }
        return out
    }

    private suspend fun build(code: String, want: Int): List<Track> = withContext(Dispatchers.IO) {
        val (chart, curated) = kotlinx.coroutines.coroutineScope {
            val liveChart = async { chart(code) }
            val verifiedCurated = async { Curated.verifiedFamous(code) }
            liveChart.await() to verifiedCurated.await()
        }
        fun rank(list: List<PoolQuality.Evidence>) = PoolQuality.select(list, code, want) { t ->
            val plays = SongStats.of(t.id)
            PoolQuality.Listens(plays?.completions ?: 0, plays?.skips ?: 0)
        }
        var ranked = rank(chart + curated)
        var editorial = 0
        // The chart mirror carries nothing for Rajasthani, Bengali, Gujarati or Marathi. Editorial playlists for the
        // language are the only honest source there, and they are consulted only when the chart comes up short.
        if (ranked.size < MIN_GOOD) {
            val extra = LangEditorial.tracks(code)
            if (extra.isNotEmpty()) {
                LangGuard.rememberChart(code, extra)
                val merged = rank(chart + curated + extra.map { PoolQuality.Evidence(it, curated = true) })
                editorial = merged.size - ranked.size
                ranked = merged
            }
        }
        val pool = ranked.map { it.track }
        S.put(key(code), encode(pool, System.currentTimeMillis()))
        version++
        android.util.Log.i("WavyLang", "quality $code total=${pool.size} chart=${ranked.count { it.rank != null }} curated=${ranked.count { it.curated && it.rank == null }} editorial=$editorial searchOnly=0 visible=${pool.size >= MIN_GOOD}")
        pool
    }

    fun offered(pool: List<Track>): List<Track> = pool.takeIf { it.size >= MIN_GOOD }.orEmpty()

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
