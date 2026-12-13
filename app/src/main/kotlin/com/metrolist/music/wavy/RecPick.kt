// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

/**
 * Turning a ranked pool into the list that actually gets shown.
 *
 * The rule Ayush asked for: songs for him, in his language, nothing he has already heard, and never the same artist
 * three picks running (Dec 14: "song recommendation bhi theek karo"). The variety rule used to live inline in the
 * ranking call, where nothing could test it. It is plain Kotlin here so a unit test fails the build if it stops
 * holding.
 */
object RecPick {

    /** One chosen song and the plain reason it is in the list. */
    data class Item(val track: Track, val reason: String)

    private fun key(s: String) = s.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    /**
     * Picks up to [n] songs in the pool's own order, skipping any artist already in the last three picks and holding
     * every artist to at most three songs. When only one artist is left the rule bends rather than ending the list,
     * which is what a small pool needs. [reasonFor] says why each song is there, in words the log and the UI can use.
     */
    fun varied(pool: List<Track>, n: Int, reasonFor: (Track) -> String = { "for you" }): List<Item> {
        val out = ArrayList<Item>()
        val count = HashMap<String, Int>()
        val left = ArrayList(pool)
        while (out.size < n && left.isNotEmpty()) {
            val recent = out.takeLast(3).map { key(it.track.artist) }
            val pick = left.firstOrNull { key(it.artist) !in recent && (count[key(it.artist)] ?: 0) < 3 }
                ?: left.firstOrNull { (count[key(it.artist)] ?: 0) < 3 }
                ?: break
            left.remove(pick)
            val k = key(pick.artist)
            count[k] = (count[k] ?: 0) + 1
            out.add(Item(pick, reasonFor(pick)))
        }
        return out
    }
}
