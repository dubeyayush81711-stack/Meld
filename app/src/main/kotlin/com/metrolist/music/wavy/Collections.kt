// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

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
import com.metrolist.music.extensions.toMediaItem
import com.metrolist.music.playback.PlayerConnection
import com.metrolist.music.playback.queues.ListQueue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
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
    data class Shelf(val id: String, val name: String, val tracks: List<Track>)

    /** search seeds, in the order they should appear on the card */
    private val themes = listOf(
        Triple("wedding", "Wedding", listOf(
            "Mehndi Laga Ke Rakhna", "Bole Chudiyan", "Suraj Hua Maddham", "Tujhe Dekha To",
            "Kuch Kuch Hota Hai", "Aaj Hai Sagai", "Pehla Nasha", "Mere Yaar Ki Shaadi Hai")),
        Triple("party", "Party", listOf(
            "Kala Chashma", "Badtameez Dil", "Desi Girl", "Chammak Challo", "London Thumakda",
            "Gallan Goodiyaan", "Tune Maari Entriyaan", "Ghungroo", "Kar Gayi Chull")),
        Triple("birthday", "Birthday", listOf(
            "Happy Birthday", "Birthday Bash", "Janamdin", "Birthday")),
        Triple("old", "Old Bollywood", listOf(
            "Lag Ja Gale", "Mera Joota Hai Japani", "Kahin Door Jab Din Dhal Jaye",
            "Zindagi Ek Safar Hai Suhana", "Chura Liya Hai Tumne", "O Mere Dil Ke Chain",
            "Dum Maro Dum", "Abhi Na Jao Chhod Kar", "Tere Bina Zindagi Se", "Dil Kya Kare",
            "Mere Naina Sawan Bhadon")),
    )

    private const val KEY = "dc_coll_v1"   // dc_ = plain data cache, so writing it never reconfigures the audio chain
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
        val r = try { Api.rpc("search_all", JSONObject().put("p_q", seed).put("p_limit", 6)) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
        val songs = (r as? JSONObject)?.optJSONArray("songs").tracks()
        if (songs.isNullOrEmpty()) return null
        val ns = norm(seed)
        val named = songs.filter { val t = norm(it.title); t.isNotBlank() && (t == ns || t.contains(ns) || ns.contains(t)) }
        if (named.isEmpty()) return null
        return named.firstOrNull { !noisy.containsMatchIn(it.title) } ?: named.first()
    }

    /** All four cards at once, and the seeds of each card at once: the first Home visit must not wait on 30 searches in a row. */
    suspend fun resolveAll(): List<Shelf> = withContext(Dispatchers.IO) {
        kotlinx.coroutines.coroutineScope {
            val jobs = themes.map { (id, name, seeds) ->
                async {
                    val picks = seeds.map { seed -> async { try { pick(seed) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null } } }.awaitAll()
                    val got = ArrayList<Track>()
                    val seen = HashSet<String>()
                    for (t in picks) { if (t != null && seen.add(t.id)) { got.add(t); if (got.size >= 12) break } }
                    if (got.size < 3) null else Shelf(id, name, got)
                }
            }
            jobs.awaitAll().filterNotNull().also { save(it) }
        }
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
                arr.put(JSONObject().put("id", s.id).put("name", s.name).put("tracks", tr))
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
            if (tracks.size < 3) null else Shelf(s.optString("id"), s.optString("name"), tracks)
        }
    }
}

/** The row of moment playlists. A tap queues the whole card with shuffle off and starts the first song. */
@Composable
fun CollectionsShelf(pc: PlayerConnection?) {
    var shelves by remember { mutableStateOf(Collections.cached()) }
    LaunchedEffect(Unit) {
        if (shelves.isNotEmpty() && Collections.isFresh()) return@LaunchedEffect
        val got = try { Collections.resolveAll() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { emptyList() }
        if (got.isNotEmpty()) shelves = got
    }
    if (shelves.isEmpty()) return
    Column(Modifier.fillMaxWidth()) {
        Text("Playlists for you", Modifier.padding(start = 20.dp, bottom = 12.dp), style = ts(20, FontWeight.SemiBold))
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(shelves, key = { it.id }) { s ->
                Box(Modifier.width(152.dp).height(152.dp).clip(RoundedCornerShape(18.dp)).clickable {
                    val p = pc ?: return@clickable
                    try { p.player.shuffleModeEnabled = false } catch (e: Exception) { }
                    p.playQueue(ListQueue(s.name, s.tracks.map { it.toMeta().toMediaItem() }, 0))
                }) {
                    Cover(s.tracks.firstOrNull()?.cover, 152.dp, 18)
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color(0xB3000000))))
                    Column(Modifier.align(Alignment.BottomStart).padding(12.dp)) {
                        Text(s.name, style = ts(17, FontWeight.Bold, Color.White), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${s.tracks.size} songs", style = ts(11, color = Color(0xCCFFFFFF)), maxLines = 1)
                    }
                }
            }
        }
        Spacer(Modifier.height(28.dp))
    }
}
