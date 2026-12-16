// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import com.metrolist.innertube.YouTube
import com.metrolist.innertube.models.AlbumItem
import com.metrolist.innertube.models.ArtistItem
import com.metrolist.innertube.models.SongItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The famous songs of the artists he picked.
 *
 * A guest list is supply, not a filter. The chart carries a handful of a singer's hits at most: of the ten Punjabi
 * artists picked on 16 Dec, the chart and curated pool held six of their 966 top songs. So a picked artist is read
 * from their own page, most played first, and those songs join the pool the set is built from.
 *
 * Nothing is invented: the page is the evidence, and a page with no song section returns nothing.
 */
internal object ArtistSupply {
    /** Enough of a singer's hits to fill a set from three or four of them. */
    const val PER_ARTIST = 40
    private const val PAGES = 3
    private const val TTL = 6 * 3_600_000L

    private val cache = HashMap<String, Pair<Long, List<Track>>>()

    suspend fun tracks(name: String, limit: Int = PER_ARTIST): List<Track> {
        val key = RecCheck.norm(name)
        cache[key]?.let { (at, list) -> if (System.currentTimeMillis() - at < TTL && list.isNotEmpty()) return list.take(limit) }
        val got = try { fetch(name, limit) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { emptyList() }
        if (got.isNotEmpty()) cache[key] = System.currentTimeMillis() to got
        return got
    }

    private suspend fun fetch(name: String, limit: Int): List<Track> = withContext(Dispatchers.IO) {
        val wanted = RecCheck.norm(name)
        val id = wavySearchTyped(name, "Artists").items.filterIsInstance<ArtistItem>()
            .firstOrNull { wanted.isNotBlank() && (RecCheck.norm(it.title).contains(wanted) || wanted.contains(RecCheck.norm(it.title))) }
            ?.id ?: return@withContext emptyList()
        val page = YouTube.artist(id).getOrNull() ?: return@withContext emptyList()
        // The song section, never the videos shelf: a video is not a song the deck can blend.
        val songSecs = page.sections.filter { s -> s.items.any { it is SongItem } && s.items.none { it is AlbumItem } }
        val popular = songSecs.firstOrNull { !it.title.contains("video", true) } ?: return@withContext emptyList()
        val out = ArrayList<Track>()
        popular.items.filterIsInstance<SongItem>().forEach { out += it.toTrack() }
        popular.moreEndpoint?.let { more ->
            val first = YouTube.artistItems(more).getOrNull()
            first?.items?.filterIsInstance<SongItem>()?.forEach { out += it.toTrack() }
            var tok = first?.continuation
            var n = 0
            while (tok != null && n < PAGES && out.size < limit) {
                val page2 = YouTube.artistItemsContinuation(tok).getOrNull() ?: break
                page2.items.filterIsInstance<SongItem>().forEach { out += it.toTrack() }
                tok = page2.continuation
                n++
            }
        }
        // Most played first: his famous songs, not his newest uploads.
        val views = try { viewCounts(out.map { it.id }.take(60)) } catch (e: Exception) { emptyMap() }
        out.distinctBy { it.id }.sortedByDescending { views[it.id] ?: -1L }.take(limit)
    }
}
