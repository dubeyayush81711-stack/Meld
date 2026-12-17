// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import com.metrolist.innertube.models.AlbumItem
import com.metrolist.innertube.models.ArtistItem
import com.metrolist.innertube.models.PlaylistItem
import com.metrolist.innertube.models.SongItem
import com.metrolist.innertube.models.YTItem

/**
 * The order search results are shown in. The source's own order is not ours to change, but the order we present is.
 *
 * Four classes, in this precedence, and nothing else decides which class a result is in:
 * 1. the exact title by the exact artist,
 * 2. the exact title by someone else,
 * 3. a similar title, or the right artist,
 * 4. everything unrelated, and last of all covers, remixes, sped-up, lo-fi and 8D versions.
 *
 * Inside a class the tie-breakers are: how much of the artist's name the query carries, whether the row is an official
 * release, the view count where the caller already knows it, a plausible song length, and finally the source's own
 * position. The last one is what keeps a typo search working: nothing matches exactly, so the source's order stands.
 *
 * Rules this file keeps: no result is ever dropped, only moved; the same query and the same rows always produce the
 * same order; no network, no allocation per comparison.
 */
internal object SearchRank {
    /** One result, as the ranker needs it. Everything here is already on the row we received. */
    data class Row(
        val title: String,
        val artists: String,
        val durationSec: Int? = null,
        val official: Boolean = false,
        val views: Long? = null,
        val position: Int = 0,
    )

    private val STOP = setOf("x", "and", "feat", "ft", "with", "vs", "the", "a", "an", "of")
    /** Words that mark a version of a song rather than the song. Bare "version" and "reprise" are left out: both can
     *  name the only recording of a song, and demoting those would be worse than leaving a cover where it is. */
    private val VERSIONS = listOf("cover", "remix", "remixed", "mashup", "sped up", "speed up", "nightcore", "slowed",
        "reverb", "lofi", "lo-fi", "8d", "instrumental", "karaoke", "acapella", "ringtone", "flip", "tribute")
    private val BRACKETED = Regex("\\([^)]*\\)|\\[[^\\]]*\\]")
    private val NON_WORD = Regex("[^\\p{L}\\p{N}]+")
    // Compiled once: this runs on every keystroke's results, so nothing here is built per row or per comparison.
    private val MARKS = Regex("\\p{M}+")
    private val SPACES = Regex("\\s+")
    private val KEEP = Regex("[^a-z0-9 ]")
    private val DOUBLES = Regex("(.)\\1+")
    private val ASPIRATE = Regex("h(?=\\b|[aeiou])")
    private val VOWELS = Regex("[aeiouy]")

    fun fold(x: String): String = java.text.Normalizer.normalize(x.lowercase(), java.text.Normalizer.Form.NFD)
        .replace(MARKS, "").replace(NON_WORD, " ").replace(SPACES, " ").trim()

    /** The title without its annotations: "(Official Audio)", "[Lyric Video]", "(From \"Jatt & Juliet 3\")". */
    private fun core(title: String): String = fold(BRACKETED.replace(title, " "))

    private fun tokens(x: String): List<String> = fold(x).split(' ').filter { it.isNotEmpty() }

    private fun version(title: String, query: String): Boolean {
        val t = fold(title)
        val q = fold(query)
        return VERSIONS.any { w -> t.contains(w) && !q.contains(w) }
    }

    /** A cheap consonant skeleton, so "kesariyaa" and "kesariya" meet. */
    private fun phon(x: String): String = fold(x).replace(KEEP, "")
        .replace(DOUBLES, "$1").replace(ASPIRATE, "").replace(VOWELS, "")

    private class Cand(
        val index: Int, val bucket: Int, val artistScore: Int, val official: Boolean,
        val views: Long?, val durationOk: Boolean, val position: Int,
    )

    /**
     * The order to show the rows in, as indices into [rows]. Every index appears exactly once.
     */
    fun order(query: String, rows: List<Row>): List<Int> {
        val q = fold(query)
        if (q.isEmpty() || rows.isEmpty()) return rows.indices.toList()
        val qTok = tokens(query)
        val qPhon = phon(q)
        val out = ArrayList<Cand>(rows.size)
        rows.forEachIndexed { i, row ->
            val titleCore = core(row.title)
            val titleTok = tokens(titleCore)
            val artTok = tokens(row.artists).filter { it !in STOP }
            // The query without the artist's own words is the title he is looking for: "kesariya arijit singh".
            val qTitle = qTok.filter { it !in artTok }
            val artistScore = when {
                artTok.isEmpty() -> 0
                artTok.all { it in qTok } -> 2
                artTok.count { it in qTok } * 2 >= artTok.size -> 1
                else -> 0
            }
            val artistOnly = qTok.isNotEmpty() && qTok.all { it in artTok || it in STOP }
            val exact = titleCore == q || (qTitle.isNotEmpty() && titleCore == qTitle.joinToString(" "))
            val overlap = if (qTitle.isEmpty()) 0.0 else qTitle.count { w -> titleTok.any { it.startsWith(w) } } / qTitle.size.toDouble()
            val similar = overlap >= 0.6 ||
                (qPhon.length >= 4 && titleTok.isNotEmpty() && phon(titleCore).let { it.contains(qPhon) || (qPhon.contains(it) && it.length >= 4) })
            val bucket = when {
                version(row.title, query) -> 4
                exact && artistScore > 0 -> 0
                exact -> 1
                artistOnly && artistScore > 0 -> 0
                similar || artistScore > 0 -> 2
                else -> 3
            }
            val dur = row.durationSec
            out.add(Cand(i, bucket, artistScore, row.official, row.views,
                dur != null && dur in 45..600, row.position.takeIf { it != 0 } ?: i))
        }
        return out.sortedWith(
            compareBy<Cand> { it.bucket }
                .thenByDescending { it.artistScore }
                .thenByDescending { if (it.official) 1 else 0 }
                .thenByDescending { it.views ?: -1L }
                .thenByDescending { if (it.durationOk) 1 else 0 }
                .thenBy { it.position }
                .thenBy { it.index }
        ).map { it.index }
    }

    /** Reorders the results we were given. Never drops one, never asks the network for anything. */
    fun rank(query: String, items: List<YTItem>, views: Map<String, Long> = emptyMap()): List<YTItem> {
        if (items.size < 2) return items
        val rows = items.mapIndexed { i, it -> rowOf(it, i, views[it.id]) }
        return order(query, rows).map { items[it] }
    }

    private fun rowOf(it: YTItem, position: Int, views: Long?): Row = when (it) {
        is SongItem -> Row(it.title, it.artists.joinToString(", ") { a -> a.name }, it.duration,
            it.album != null || it.musicVideoType == "MUSIC_VIDEO_TYPE_ATV", views, position)
        is AlbumItem -> Row(it.title, it.artists?.joinToString(", ") { a -> a.name }.orEmpty(), null, true, views, position)
        is PlaylistItem -> Row(it.title, it.author?.name.orEmpty(), null, true, views, position)
        is ArtistItem -> Row(it.title, it.title, null, true, views, position)
        else -> Row(it.title, "", null, false, views, position)
    }
}
