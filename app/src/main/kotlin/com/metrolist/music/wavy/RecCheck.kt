// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

/**
 * Deciding whether a recognition answer is really the song, and whether that song can actually be played.
 *
 * Two answers that name the same song only have to be compared; a single answer has to be checked against the
 * catalogue before it is called a hit, because the same song is written several ways across uploads
 * ("Lollipop Lagelu" / "Lollypop Lageli", "Kesariya" / "Kesariya (From \"Brahmastra\")"). Comparing those titles by
 * exact words fails on every transliteration, which is most of what a Hindi or Bhojpuri library contains, so the
 * comparison here is on character pairs instead.
 *
 * Plain Kotlin, no Android: the rule is covered by a unit test.
 */
object RecCheck {

    private val JUNK = Regex("\\(.*?\\)|\\[.*?\\]|(?i)\\b(official|video|audio|lyrical|lyrics|song|full|hd|4k|from)\\b")
    private val NOT_WORD = Regex("[^\\p{L}\\p{N}]+")

    fun norm(s: String): String = s.lowercase().replace(JUNK, " ").replace(NOT_WORD, " ").trim()

    /** Character-pair overlap of two titles, 0..1. "lollipop lagelu" vs "lollypop lageli" scores about 0.6. */
    fun similarity(a: String, b: String): Double {
        val x = norm(a)
        val y = norm(b)
        if (x.isEmpty() || y.isEmpty()) return 0.0
        if (x == y) return 1.0
        if (x.length < 2 || y.length < 2) return if (x == y) 1.0 else 0.0
        val bx = HashMap<String, Int>()
        for (i in 0 until x.length - 1) { val g = x.substring(i, i + 2); bx[g] = (bx[g] ?: 0) + 1 }
        var hits = 0
        var total = 0
        for (i in 0 until y.length - 1) { val g = y.substring(i, i + 2); total++; val n = bx[g] ?: 0; if (n > 0) { hits++; bx[g] = n - 1 } }
        val sizeX = x.length - 1
        return 2.0 * hits / (sizeX + total).toDouble()
    }

    /** The title is the same song when one is a clear start of the other, or the character pairs mostly agree. */
    fun sameTitle(a: String, b: String): Boolean {
        val x = norm(a)
        val y = norm(b)
        if (x.isEmpty() || y.isEmpty()) return false
        if (x == y) return true
        if (x.startsWith(y) || y.startsWith(x)) return true
        return similarity(x, y) >= 0.7
    }

    /**
     * Artists match when one name holds the other ("Arijit Singh" holds "Pritam & Arijit Singh"), or when most of the
     * shorter name is shared. One shared word is not enough on its own: "Arijit Singh" and "Pawan Singh" only share a
     * surname, and treating them as one artist is how the wrong singer's song gets shown as the found song.
     */
    fun sameArtist(a: String, b: String): Boolean {
        val x = norm(a)
        val y = norm(b)
        if (x.isEmpty() || y.isEmpty()) return false
        if (x.contains(y) || y.contains(x)) return true
        val wx = x.split(" ").filter { it.length > 2 }.toSet()
        val wy = y.split(" ").filter { it.length > 2 }.toSet()
        if (wx.isEmpty() || wy.isEmpty()) return false
        val shared = (wx intersect wy).size
        return shared.toDouble() / minOf(wx.size, wy.size) >= 0.6
    }

    /** Two answers name the same song when the titles agree and, if both named an artist, the artists agree too. */
    fun agree(aTitle: String, aArtist: String, bTitle: String, bArtist: String): Boolean {
        if (!sameTitle(aTitle, bTitle)) return false
        if (aArtist.isBlank() || bArtist.isBlank()) return true
        return sameArtist(aArtist, bArtist)
    }

    /**
     * The song that can really be played, out of what the catalogue returned for this answer. Null when nothing
     * returned is the same song: a recognition that cannot be played is reported honestly instead of guessed at.
     */
    fun verify(title: String, artist: String, candidates: List<Track>): Track? {
        var best: Track? = null
        var bestScore = 0.0
        for (t in candidates) {
            if (t.id.isBlank()) continue
            val ts = similarity(title, t.title)
            val artistOk = sameArtist(artist, t.artist)
            if (!artistOk && artist.isNotBlank()) continue
            if (!sameTitle(title, t.title)) continue
            val score = 0.7 * ts + 0.3 * (if (artistOk) 1.0 else 0.0)
            if (score > bestScore) { bestScore = score; best = t }
        }
        return best
    }

    /**
     * How sure the answer is, from what the routes said. Two routes naming the same song and a playable song in the
     * catalogue is as sure as a free service gets; a single unverified answer is a lead, and is shown as one.
     */
    fun confidence(routes: Int, agreed: Boolean, verified: Boolean): Float = when {
        verified && routes >= 2 && agreed -> 0.95f
        verified -> 0.8f
        agreed && routes >= 2 -> 0.6f
        else -> 0.45f
    }
}
