// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.metrolist.innertube.YouTube
import com.metrolist.innertube.models.WatchEndpoint
import com.metrolist.music.playback.PlayerConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Radio results made fresher: official-style versions first (no previews, remixes or live cuts unless the seed song is one), at most two songs per lead artist so one singer cannot take over, same order otherwise. */
fun List<Track>.sameVibe(seedTitle: String, take: Int): List<Track> {
    val ver = Regex("(?i)\\b(remix|preview|live|instrumental|version)\\b")
    val seedHas = ver.containsMatchIn(seedTitle)
    val perArtist = HashMap<String, Int>()
    return distinctBy { it.id }.filter { seedHas || !ver.containsMatchIn(it.title) }.filter {
        val k = it.artist.split(",", "&").first().trim().lowercase()
        val n = (perArtist[k] ?: 0) + 1; perArtist[k] = n; n <= 2
    }.take(take)
}

private val relatedCache = HashMap<String, List<Track>>()
private val bestCache = HashMap<String, List<Track>>()

/** Real data: songs YouTube Music's own radio returns for a seed song, same language as the seed, hidden and skipped artists removed. */
@Composable
private fun SeedShelf(seed: Track, head: String, context: String, pc: PlayerConnection?, fresh: Boolean = false) {
    val languageKey = LangGuard.selected().sorted().joinToString(",")
    val cacheKey = seed.id + "|" + languageKey + (if (fresh) "|new" else "")
    var list by remember(cacheKey) { mutableStateOf(relatedCache[cacheKey] ?: emptyList<Track>()) }
    LaunchedEffect(cacheKey) {
        if (list.isNotEmpty()) return@LaunchedEffect
        val got = withContext(Dispatchers.IO) {
            try {
                val r = YouTube.next(WatchEndpoint(videoId = seed.id, playlistId = "RDAMVM" + seed.id)).getOrNull()
                Hidden.filter(Played.filter(LangGuard.filter((r?.items ?: emptyList()).mapNotNull { it.asTrack() }.filter { it.id != seed.id && LangGuard.matches(it, LangGuard.lang(seed)) }))).filter { TasteProfile.affinity(it.artist) >= -2.5 && (!fresh || TasteProfile.affinity(it.artist) <= 0.5) }.sameVibe(seed.title, 15)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { emptyList() }
        }
        if (got.isNotEmpty()) { relatedCache[cacheKey] = got; list = got }
    }
    if (list.size < 4) return
    Column {
        HomeHead(head)
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            itemsIndexed(list) { i, t -> MiniCard(t.cover, t.title, t.artist) { playTracks(pc, list, i, context) } }
        }
        Spacer(Modifier.height(26.dp))
    }
}

/** Songs YouTube Music's own radio returns for the song you played last. */
@Composable
fun RelatedShelf(pc: PlayerConnection?) {
    if (!S.b("recs_personal", true)) return
    val last = Recent.list.firstOrNull() ?: return
    SeedShelf(last, "More like " + last.title.take(28), "More like " + last.title, pc)
}

/** "Because you listened to X": seeded by a song the user plays a lot that is NOT the last one, so it does not repeat the More-like shelf. */
@Composable
fun BecauseShelf(pc: PlayerConnection?) {
    if (!S.b("recs_personal", true)) return
    val lastId = Recent.list.firstOrNull()?.id
    val seed = remember(lastId) { PlayCount.top(6).firstOrNull { it.id != lastId && it.id.isNotBlank() } } ?: return
    SeedShelf(seed, "Because you listened to " + seed.title.take(24), "Because you listened to " + seed.title, pc)
}

/** Real data: YouTube Music search for the songs of the artist you play most, kept only if that artist is on the song. */
@Composable
fun BestOfShelf(pc: PlayerConnection?) {
    if (!S.b("recs_personal", true)) return
    val a = remember { TasteProfile.topArtists(1).firstOrNull() } ?: return
    val cacheKey = a + "|" + LangGuard.selected().sorted().joinToString(",")
    var list by remember(cacheKey) { mutableStateOf(bestCache[cacheKey] ?: emptyList<Track>()) }
    LaunchedEffect(cacheKey) {
        if (list.isNotEmpty()) return@LaunchedEffect
        val got = try {
            Hidden.filter(LangGuard.filter(liveSongs("$a top songs").tracks())).filter { it.artist.contains(a, ignoreCase = true) }.take(15)
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { emptyList() }
        if (got.isNotEmpty()) { bestCache[cacheKey] = got; list = got }
    }
    if (list.size < 4) return
    Column {
        HomeHead("Best of $a")
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            itemsIndexed(list) { i, t -> MiniCard(t.cover, t.title, t.artist) { playTracks(pc, list, i, "Best of $a") } }
        }
        Spacer(Modifier.height(26.dp))
    }
}

/** Replay mix: the songs you keep coming back to, from real play counts on this phone. Songs you often skip and songs marked not interested are left out. */
@Composable
fun ReplayMixShelf(pc: PlayerConnection?) {
    if (!S.b("recs_personal", true)) return
    val list = remember { Hidden.filter(PlayCount.top(30).filter { it.id.isNotBlank() && SongStats.skipRatio(it.id) < 0.5f }).take(20) }
    if (list.size < 6) return
    Column {
        HomeHead("Replay mix")
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            itemsIndexed(list) { i, t -> MiniCard(t.cover, t.title, t.artist) { playTracks(pc, list, i, "Replay mix") } }
        }
        Spacer(Modifier.height(26.dp))
    }
}

/** "Because you liked X": seeded by a song you hearted and played recently (not the last one played), so likes steer suggestions, not only play counts. */
@Composable
fun LikedSeedShelf(pc: PlayerConnection?) {
    if (!S.b("recs_personal", true)) return
    val lastId = Recent.list.firstOrNull()?.id
    val seed = remember(lastId) { Recent.list.firstOrNull { it.id != lastId && it.id.isNotBlank() && S.b("liked_" + it.id) } } ?: return
    SeedShelf(seed, "Because you liked " + seed.title.take(24), "Because you liked " + seed.title, pc)
}

/** "New to you": the same radio idea, but only songs by artists you do not play yet, seeded by a song of a different artist than the Because shelf. Real YouTube Music data, nothing invented. */
@Composable
fun DiscoverShelf(pc: PlayerConnection?) {
    if (!S.b("recs_personal", true)) return
    val lastId = Recent.list.firstOrNull()?.id
    val seed = remember(lastId) {
        val top = PlayCount.top(12).filter { it.id.isNotBlank() && it.id != lastId }
        val used = top.firstOrNull()?.let { TasteProfile.key(it.artist) }
        top.firstOrNull { TasteProfile.key(it.artist) != used } ?: top.getOrNull(1)
    } ?: return
    SeedShelf(seed, "New to you", "New to you", pc, fresh = true)
}
