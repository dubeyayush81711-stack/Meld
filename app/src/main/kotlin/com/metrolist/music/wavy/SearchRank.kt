// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import com.metrolist.innertube.models.AlbumItem
import com.metrolist.innertube.models.ArtistItem
import com.metrolist.innertube.models.PlaylistItem
import com.metrolist.innertube.models.SongItem
import com.metrolist.innertube.models.YTItem

/**
 * The order search results are shown in, and the one filter allowed to hide any. The source's own order is not ours to
 * change, but the order we present is.
 *
 * Four classes, in this precedence, and nothing else decides which class a result is in:
 * 1. the exact title by the exact artist,
 * 2. the exact title by someone else,
 * 3. a similar title, or the right artist,
 * 4. everything unrelated, and last of all covers, remixes, sped-up, lo-fi and 8D versions.
 *
 * Inside a class the tie-breakers are: how much of the artist's name the query carries, whether the row looks like an
 * official release, the view count where the caller already knows it, a plausible song length, and finally the
 * source's own position. The last one is what keeps a typo search working: nothing matches exactly, so the source's
 * order stands.
 *
 * Rules this file keeps: ordering never drops a result; the same query and the same rows always produce the same
 * order; no network, and nothing allocated per comparison.
 *
 * On "official": a search row carries no channel name, so nothing here can tell a Topic channel from a re-upload of
 * the same recording. Measured on 16 Dec, every song row of five searches carried MUSIC_VIDEO_TYPE_ATV, the official
 * Kesariya and a 231-play re-upload alike. So "official" is a proxy, never a claim of authenticity: an art track or a
 * row with an album.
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
    /** Phrases that say, in the title, that this is somebody else's recording of the song. */
    private val COPIES = listOf("originally performed", "made famous", "in the style of", "backing track",
        "as made popular", "tribute to")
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
        return VERSIONS.any { w -> t.contains(w) && !q.contains(w) } || COPIES.any { t.contains(it) }
    }

    /** A cheap consonant skeleton, so "kesariyaa" and "kesariya" meet. */
    private fun phon(x: String): String = fold(x).replace(KEEP, "")
        .replace(DOUBLES, "$1").replace(ASPIRATE, "").replace(VOWELS, "")

    /** What one row looks like against the query. Parsed once per row and shared by the order and the filter. */
    private class P(
        val core: String, val artists: List<String>, val artistScore: Int,
        val exact: Boolean, val similar: Boolean, val version: Boolean,
    )

    private fun parse(query: String, row: Row, q: String, qTok: List<String>, qPhon: String): P {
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
        val exact = titleCore == q || (qTitle.isNotEmpty() && titleCore == qTitle.joinToString(" ")) ||
            (artistOnly && artistScore > 0 && titleCore == q)
        val overlap = if (qTitle.isEmpty()) 0.0 else qTitle.count { w -> titleTok.any { it.startsWith(w) } } / qTitle.size.toDouble()
        val similar = overlap >= 0.6 ||
            (qPhon.length >= 4 && titleTok.isNotEmpty() &&
                phon(titleCore).let { it.contains(qPhon) || (qPhon.contains(it) && it.length >= 4) })
        return P(titleCore, artTok, artistScore, exact, similar, version(row.title, query))
    }

    /**
     * The order to show the rows in, as indices into [rows]. Every index appears exactly once.
     */
    fun order(query: String, rows: List<Row>): List<Int> {
        val q = fold(query)
        if (q.isEmpty() || rows.isEmpty()) return rows.indices.toList()
        val qTok = tokens(query)
        val qPhon = phon(q)
        val keyed = rows.mapIndexed { i, row ->
            val p = parse(query, row, q, qTok, qPhon)
            val artistOnly = qTok.isNotEmpty() && qTok.all { it in p.artists || it in STOP }
            val bucket = when {
                p.version -> 4
                p.exact && p.artistScore > 0 -> 0
                p.exact -> 1
                artistOnly && p.artistScore > 0 -> 0
                p.similar || p.artistScore > 0 -> 2
                else -> 3
            }
            val dur = row.durationSec
            Cand(i, bucket, p.artistScore, row.official, row.views,
                dur != null && dur in 45..600, row.position.takeIf { it != 0 } ?: i)
        }
        return keyed.sortedWith(
            compareBy<Cand> { it.bucket }
                .thenByDescending { it.artistScore }
                .thenByDescending { if (it.official) 1 else 0 }
                .thenByDescending { it.views ?: -1L }
                .thenByDescending { if (it.durationOk) 1 else 0 }
                .thenBy { it.position }
                .thenBy { it.index }
        ).map { it.index }
    }

    private class Cand(
        val index: Int, val bucket: Int, val artistScore: Int, val official: Boolean,
        val views: Long?, val durationOk: Boolean, val position: Int,
    )

    /** Reorders the results we were given. Never drops one, never asks the network for anything. */
    fun rank(query: String, items: List<YTItem>, views: Map<String, Long> = emptyMap()): List<YTItem> {
        if (items.size < 2) return items
        val rows = items.mapIndexed { i, it -> rowOf(it, i, views[it.id]) }
        return order(query, rows).map { items[it] }
    }

    /**
     * Hides copies, and only copies. This is the one place a result may be dropped, and only when the listener turned
     * the filter on. What it can see is the title and the credited artists, so it hides three things:
     * 1. a version: cover, remix, sped-up, slowed, lo-fi, 8D, instrumental, karaoke, mashup, tribute, or a title that
     *    says "originally performed by", "made famous by", "in the style of", "backing track";
     * 2. an upload of the same title credited to someone other than the artist of the best match, which is what a
     *    re-upload and a copy look like in the rows we receive;
     * 3. nothing else: a different song by a different artist stays, because the row cannot prove it is a copy.
     * It cannot tell a Topic channel from a re-upload of the same recording, so it makes no claim of authenticity.
     */
    fun officialOnly(query: String, items: List<YTItem>): List<YTItem> {
        if (items.isEmpty()) return items
        val q = fold(query)
        if (q.isEmpty()) return items.filterNot { version(it.title, query) }
        val qTok = tokens(query)
        val qPhon = phon(q)
        val rows = items.mapIndexed { i, it -> rowOf(it, i, null) }
        val parsed = rows.map { parse(query, it, q, qTok, qPhon) }
        val anchor = order(query, rows).map { parsed[it] }
            .firstOrNull { !it.version && (it.exact || it.similar || it.artistScore > 0) }
        return items.filterIndexed { i, item ->
            val p = parsed[i]
            when {
                p.version -> false
                anchor == null -> true
                p.core != anchor.core -> true
                // the same title by the same artist is the same record; by anyone else it is a copy
                p.artists.any { a -> anchor.artists.any { it == a } } -> true
                else -> false
            }
        }
    }

    /** The filter is off unless he turned it on, and it stays the way he left it. */
    private const val KEY = "search_official_v1"

    fun official(): Boolean = try { S.s(KEY) == "1" } catch (e: Exception) { false }

    fun setOfficial(on: Boolean) { try { S.put(KEY, if (on) "1" else "0") } catch (e: Exception) { } }

    private fun rowOf(it: YTItem, position: Int, views: Long?): Row = when (it) {
        is SongItem -> Row(it.title, it.artists.joinToString(", ") { a -> a.name }, it.duration,
            it.album != null || it.musicVideoType == "MUSIC_VIDEO_TYPE_ATV", views, position)
        is AlbumItem -> Row(it.title, it.artists?.joinToString(", ") { a -> a.name }.orEmpty(), null, true, views, position)
        is PlaylistItem -> Row(it.title, it.author?.name.orEmpty(), null, true, views, position)
        is ArtistItem -> Row(it.title, it.title, null, true, views, position)
        else -> Row(it.title, "", null, false, views, position)
    }
}
