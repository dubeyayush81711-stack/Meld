/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.wavy.music.playback

import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.datasource.DataSpec

internal data class CachedStreamUrl(
    val url: String,
    val requestHeaders: Map<String, String>,
    val clientName: String,
    val requireBoundedRange: Boolean = false,
    val rangeChunkSizeBytes: Long = 0L,
    val useRangeChunks: Boolean = false,
)

internal fun DataSpec.withResolvedStream(stream: CachedStreamUrl): DataSpec {
    val resolved =
        withUri(stream.url.toUri())
            .withRequestHeaders(httpRequestHeaders + stream.requestHeaders)
    if ((!stream.requireBoundedRange && !stream.useRangeChunks) || stream.rangeChunkSizeBytes <= 0L) {
        return resolved
    }
    val boundedLength =
        if (length == C.LENGTH_UNSET.toLong()) {
            stream.rangeChunkSizeBytes
        } else {
            minOf(length, stream.rangeChunkSizeBytes)
        }
    return resolved.subrange(0, boundedLength)
}

internal class StreamUrlCache(
    private val maxEntries: Int = 500,
    private val currentTimeMillis: () -> Long = System::currentTimeMillis,
) {
    private data class Entry(
        val stream: CachedStreamUrl,
        val expiresAtMillis: Long,
        // A URL whose expiry the resolver did not give us has no expiry: it must never be thrown away by the clock.
        // His log (realme RMP2102, 15 Dec) showed a fresh URL counted as stale the instant it was stored, because an
        // unknown lifetime was stored as "expires now", so every track looped through four routes and never played.
        val expiryKnown: Boolean = true,
    )

    private val entries =
        object : LinkedHashMap<String, Entry>(0, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>): Boolean =
                size > maxEntries
        }
    private val generations = HashMap<String, Long>()

    init {
        require(maxEntries > 0) { "maxEntries must be greater than zero" }
    }

    operator fun get(mediaId: String): CachedStreamUrl? =
        synchronized(entries) {
            val entry = entries[mediaId] ?: return@synchronized null
            if (entry.expiryKnown && entry.expiresAtMillis <= currentTimeMillis()) {
                entries.remove(mediaId)
                advanceGeneration(mediaId)
                null
            } else {
                entry.stream
            }
        }

    fun clientName(mediaId: String): String? =
        synchronized(entries) { entries[mediaId]?.stream?.clientName }

    /**
     * How long the cached URL has left, in seconds. -1 when the resolver gave no expiry (so it must never be refreshed
     * on a timer), 0 when there is no entry at all or the expiry is known and has already lapsed.
     */
    fun remainingSeconds(mediaId: String): Long = synchronized(entries) {
        val e = entries[mediaId] ?: return@synchronized 0L
        if (!e.expiryKnown) return@synchronized -1L
        ((e.expiresAtMillis - currentTimeMillis()) / 1000L).coerceAtLeast(0L)
    }

    /**
     * Seconds left on the expiry the stream URL itself carries, or -1 when it carries none we can read. A URL with no
     * expire parameter, or one that has already lapsed, is reported as unknown rather than as expired: a URL we were
     * just handed is played, and only a lifetime we can actually read is ever allowed to make it look stale.
     */
    fun urlExpirySeconds(url: String): Long {
        val m = Regex("[?&]expire=(\\d{9,12})").find(url) ?: return -1L
        val at = m.groupValues[1].toLongOrNull() ?: return -1L
        val left = at - currentTimeMillis() / 1000L
        return if (left <= 0L) -1L else left
    }

    fun generation(mediaId: String): Long =
        synchronized(entries) { generations[mediaId] ?: 0L }

    fun put(
        mediaId: String,
        url: String,
        requestHeaders: Map<String, String>,
        clientName: String,
        expiresInSeconds: Int,
        requireBoundedRange: Boolean = false,
        rangeChunkSizeBytes: Long = 0L,
        useRangeChunks: Boolean = false,
        expectedGeneration: Long = generation(mediaId),
    ): Boolean {
        val now = currentTimeMillis()
        val fromTtl = expiresInSeconds.coerceAtLeast(0).toLong() * 1_000L
        val fromUrl = urlExpirySeconds(url) * 1_000L
        // a lifetime the resolver did not give (0, negative, or a Long.MIN_VALUE style sentinel) is not a lifetime
        val ttlMillis = if (fromTtl > 0L) fromTtl else if (fromUrl > 0L) fromUrl else -1L
        val expiryKnown = ttlMillis > 0L
        val expiresAtMillis =
            if (!expiryKnown) Long.MAX_VALUE
            else runCatching { Math.addExact(now, ttlMillis) }.getOrDefault(Long.MAX_VALUE)

        synchronized(entries) {
            if ((generations[mediaId] ?: 0L) != expectedGeneration) return false
            entries[mediaId] =
                Entry(
                    stream =
                        CachedStreamUrl(
                            url = url,
                            requestHeaders = requestHeaders.toMap(),
                            clientName = clientName,
                            requireBoundedRange = requireBoundedRange,
                            rangeChunkSizeBytes = rangeChunkSizeBytes,
                            useRangeChunks = useRangeChunks,
                        ),
                    expiresAtMillis = expiresAtMillis,
                    expiryKnown = expiryKnown,
                )
            return true
        }
    }

    fun invalidate(mediaId: String) {
        synchronized(entries) {
            entries.remove(mediaId)
            advanceGeneration(mediaId)
        }
    }

    private fun advanceGeneration(mediaId: String) {
        generations[mediaId] = (generations[mediaId] ?: 0L) + 1L
    }
}
