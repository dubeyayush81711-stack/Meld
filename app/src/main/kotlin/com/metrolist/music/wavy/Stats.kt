// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.wavy.music.playback.PlayerConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Listening stats from real data on this phone: the songs you played (Recent) and how many times (PlayCount). */
@Composable
fun StatsTab(pc: PlayerConnection?) {
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { Recent.load() } }
    val rl = Recent.list
    val played = rl.filter { PlayCount.of(it.id) > 0 }
    if (played.isEmpty()) {
        Text("Play some songs and your stats show up here.", Modifier.padding(24.dp).semantics { contentDescription = "wavy-stats" }, style = ts(15, color = W.Dim))
        return
    }
    // sort: how the two lists are ordered. Plays by default; recent follows the order you actually played them in; time weighs each song by its length.
    var sort = remember { mutableStateOf(S.s("stats_sort", "plays")) }
    fun pick(v: String) { sort.value = v; S.put("stats_sort", v) }
    val byRecency = { t: Track -> rl.indexOfFirst { it.id == t.id }.let { if (it < 0) 999 else it } }
    val byTime = { t: Track -> PlayCount.of(t.id).toLong() * t.dur }
    val topSongs = when (sort.value) {
        "recent" -> played.sortedBy { byRecency(it) }
        "time" -> played.sortedByDescending { byTime(it) }
        else -> played.sortedByDescending { PlayCount.of(it.id) }
    }.take(10)
    val plays = played.sumOf { PlayCount.of(it.id) }
    val mins = played.sumOf { PlayCount.of(it.id).toLong() * it.dur } / 60
    // artists carry the same measure as the songs: plays, the most recent song you played by them, or their total minutes
    val artistScore = HashMap<String, Long>()
    played.forEach { t ->
        val a = t.artist.split(",", "&").firstOrNull()?.trim().orEmpty()
        if (a.isNotEmpty()) {
            val v = when (sort.value) {
                "recent" -> (1000 - byRecency(t)).toLong()
                "time" -> byTime(t)
                else -> PlayCount.of(t.id).toLong()
            }
            artistScore[a] = (artistScore[a] ?: 0L) + v
        }
    }
    val topArtists = artistScore.entries.sortedByDescending { it.value }.take(5)
    Column(Modifier.padding(horizontal = 16.dp).semantics { contentDescription = "wavy-stats" }) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatBox("Plays", plays.toString(), Modifier.weight(1f))
            StatBox("Songs", played.size.toString(), Modifier.weight(1f))
            StatBox("Minutes", "~$mins", Modifier.weight(1f))
        }
        Text("Minutes counts every play as the full song length, so it is approximate. Based on songs played on this phone.", Modifier.padding(top = 8.dp), style = ts(12, color = W.Dim))
        // scrolls sideways rather than clipping: three labels do not fit a 346dp phone side by side
        Row(Modifier.padding(top = 14.dp).horizontalScroll(rememberScrollState()).semantics { contentDescription = "wavy-stats-sort" }, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SortPill("Most played", sort.value == "plays") { pick("plays") }
            SortPill("Recently played", sort.value == "recent") { pick("recent") }
            SortPill("Longest played", sort.value == "time") { pick("time") }
        }
        Text("Top artists", Modifier.padding(top = 20.dp, bottom = 8.dp), style = ts(22, FontWeight.Bold))
        topArtists.forEachIndexed { i, e -> StatLine((i + 1).toString(), e.key, if (sort.value == "time") "${e.value / 60} min" else if (e.value == 1L) "1 play" else "${e.value} plays") }
    }
    Text(if (sort.value == "recent") "Last played" else "Top songs", Modifier.padding(start = 16.dp, top = 20.dp, bottom = 4.dp), style = ts(22, FontWeight.Bold))
    topSongs.forEachIndexed { i, t -> TrackRow(t, pc) { playTracks(pc, topSongs, i, "Top songs") } }
}

/** One sort choice on the stats screen. The chosen one is pink, the rest glass. */
@Composable
private fun SortPill(label: String, on: Boolean, onClick: () -> Unit) {
    Text(label, Modifier.clip(RoundedCornerShape(50))
        .then(if (on) Modifier.background(W.Pink) else Modifier.glass(RoundedCornerShape(50), 0.8f))
        .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 7.dp),
        style = ts(13, FontWeight.Medium), maxLines = 1)
}

@Composable
private fun StatBox(label: String, value: String, modifier: Modifier) {
    Column(modifier.glass(RoundedCornerShape(16.dp), 0.8f).padding(14.dp)) {
        Text(value, style = ts(24, FontWeight.Bold))
        Text(label, style = ts(13, color = W.Dim))
    }
}

@Composable
private fun StatLine(rank: String, name: String, sub: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(rank, Modifier.size(28.dp), style = ts(16, FontWeight.Bold, W.Pink))
        Text(name, Modifier.weight(1f), style = ts(16, FontWeight.SemiBold), maxLines = 1)
        Text(sub, style = ts(13, color = W.Dim))
    }
}
