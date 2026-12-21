// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import java.util.concurrent.ConcurrentHashMap

/**
 * What a song should do after its stream ended early.
 *
 * His phone stops mid-song with java.io.EOFException in SampleQueue.sampleData, which means the file itself ended, not
 * that the network dropped (21 Dec, twice in one evening). Handing the player the same URL again cannot fix that, and
 * the old code did it six or seven times in twenty seconds before giving up. So after an early end:
 *   1. the catalogue match that was refused for a title/artist mismatch is accepted instead, because a different
 *      recording of the right song is better than the same broken file, and
 *   2. the stream client that served the truncated file is not used again for that song.
 * After two switches the song is allowed to fail, so a song nobody can serve ends instead of looping.
 */
object SourceSwitch {
    private val switches = ConcurrentHashMap<String, Int>()
    private val forced = ConcurrentHashMap.newKeySet<String>()

    /** True when this song must take the catalogue match even if its name does not match exactly. */
    fun forced(mediaId: String): Boolean = forced.contains(mediaId)

    /** How many times this song has already been switched. */
    fun count(mediaId: String): Int = switches[mediaId] ?: 0

    /** Record an early end and return the switch number, or 0 when this song has had its two tries. */
    fun noteEarlyEnd(mediaId: String): Int {
        val n = (switches[mediaId] ?: 0) + 1
        if (n > 2) return 0
        switches[mediaId] = n
        forced.add(mediaId)
        return n
    }

    /** Forget a song once it plays again from the start, so a later play gets its two tries back. */
    fun clear(mediaId: String) { switches.remove(mediaId); forced.remove(mediaId) }
}
