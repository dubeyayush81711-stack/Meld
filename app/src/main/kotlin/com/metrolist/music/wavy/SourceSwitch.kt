// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import java.util.concurrent.ConcurrentHashMap

/**
 * What a song should do when the stream it was given fails in the middle.
 *
 * Two shapes showed up on his phone. A stream that ends early (java.io.EOFException in SampleQueue.sampleData, 21 Dec):
 * the file itself stopped, so handing the player the same URL again cannot help. And a stream whose container breaks at
 * 116 s (ERROR_CODE_PARSING_CONTAINER_MALFORMED from MatroskaExtractor, 24 Dec): the first bytes passed the audio check
 * and the rest of the file was not what it claimed. In both cases the answer is the other source, not the same one:
 *   - if the catalogue served the bad file, that song is played from YouTube next,
 *   - if YouTube served it, the catalogue match that was refused for a name mismatch is accepted instead.
 * Two switches per play, then the song is allowed to end, so a song nobody can serve stops instead of looping.
 */
object SourceSwitch {
    private val switches = ConcurrentHashMap<String, Int>()
    private val wantSaavn = ConcurrentHashMap.newKeySet<String>()
    private val wantYoutube = ConcurrentHashMap.newKeySet<String>()

    /** True when this song must take the catalogue match even if its name does not match exactly. */
    fun forcedSaavn(mediaId: String): Boolean = wantSaavn.contains(mediaId)

    /** True when this song must not be served from the catalogue again. */
    fun forcedYoutube(mediaId: String): Boolean = wantYoutube.contains(mediaId)

    fun count(mediaId: String): Int = switches[mediaId] ?: 0

    /**
     * Record a mid-song failure from [failedClient] and return the switch number, or 0 when this song has had its two
     * tries. [failedClient] is the client that served the URL, as recorded when it was handed over.
     */
    fun noteFailure(mediaId: String, failedClient: String?): Int {
        val n = (switches[mediaId] ?: 0) + 1
        if (n > 2) return 0
        switches[mediaId] = n
        if (failedClient != null && failedClient.startsWith("saavn")) {
            wantYoutube.add(mediaId)
            wantSaavn.remove(mediaId)
        } else {
            wantSaavn.add(mediaId)
            wantYoutube.remove(mediaId)
        }
        return n
    }

    /** The source this song should come from after a failure, for the log line. */
    fun target(mediaId: String): String = when {
        wantYoutube.contains(mediaId) -> "youtube"
        wantSaavn.contains(mediaId) -> "saavn"
        else -> "-"
    }

    /** Forget a song once it starts fresh, so a later play gets its two tries back. */
    fun clear(mediaId: String) {
        switches.remove(mediaId); wantSaavn.remove(mediaId); wantYoutube.remove(mediaId)
    }
}
