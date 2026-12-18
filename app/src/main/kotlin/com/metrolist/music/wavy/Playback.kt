// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import com.wavy.music.extensions.metadata
import com.wavy.music.extensions.toMediaItem
import com.wavy.music.models.MediaMetadata
import com.wavy.music.playback.PlayerConnection
import com.wavy.music.playback.queues.ListQueue
import com.wavy.music.playback.queues.Queue
import androidx.media3.common.MediaItem
import com.metrolist.innertube.YouTube
import com.metrolist.innertube.models.WatchEndpoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * CI only: the one door the probe uses to play a named track, so a failure can be pinned on the track rather than on
 * a tap that missed. WavyActivity fills it in from an intent extra that only the CI emulator can set; Main consumes it
 * once the player connection exists.
 */
object CiPlay {
    val q = androidx.compose.runtime.mutableStateOf("")
    val tick = androidx.compose.runtime.mutableStateOf(0)
    val done = androidx.compose.runtime.mutableStateOf(0)
    /** CI only: put a track in the player without starting it, so the mini player and the player page can be
     *  photographed on a build machine that cannot fetch a stream. Nothing about it reaches a real user. */
    val loadOnly = androidx.compose.runtime.mutableStateOf(false)
}

/**
 * The name of every track the app has queued, kept by id.
 *
 * The player can be asked for a track before it knows anything about it: the item arrives as a bare id, the phone's
 * songs table has no row for it because it came from the online feed, and the current item's metadata is not readable
 * yet. On 18 Dec that left the resolver with an empty title, so Saavn and iTunes were asked with "" and his tap died
 * on "This track is unavailable" while the prefetcher, which had the name, matched the same song on Saavn in the same
 * second. Every queue path records the name here, and the resolver reads it before it gives up on a track.
 */
/**
 * The URL a provider already matched for a track, kept by id for a quarter of an hour.
 *
 * Main, 18 Dec: resolve the track before it becomes a queue item. The prefetcher matches Saavn while a set is being
 * built, and until now that result was thrown away, so the player asked the network again at the moment of play and
 * sometimes asked it with no name at all. What the prefetcher finds is now kept here, and the resolver hands it over
 * directly when it is fresh.
 */
object PlayUrls {
    private const val FRESH_MS = 15 * 60_000L
    private val m = java.util.concurrent.ConcurrentHashMap<String, Pair<String, Long>>()
    fun put(id: String, url: String, client: String) { if (id.isNotBlank() && url.isNotBlank()) m[id] = url to System.currentTimeMillis() }
    fun fresh(id: String): String? = m[id]?.let { (u, at) -> u.takeIf { System.currentTimeMillis() - at < FRESH_MS } }
}

object PlayNames {
    private val m = java.util.concurrent.ConcurrentHashMap<String, Pair<String, String>>()
    fun put(id: String, title: String, artist: String) { if (id.isNotBlank() && title.isNotBlank()) m[id] = title to artist }
    fun title(id: String): String = m[id]?.first.orEmpty()
    fun artist(id: String): String = m[id]?.second.orEmpty()
}

fun Track.toMeta() = MediaMetadata(
    id = id, title = title,
    artists = listOf(MediaMetadata.Artist(artistId, artist)),
    duration = dur, thumbnailUrl = cover,
    album = album?.let { MediaMetadata.Album(id = "wavy:" + it.hashCode(), title = it) },
)

/**
 * The one path every tap uses: a card, a row, a search result, a play button. The list the listener tapped is played as
 * it is, because it was already gated when it was built; filtering it again here emptied cards and rows and made the tap
 * do nothing at all (Ayush's tablet, 15 Dec). Only the endless tail is gated, by the tapped song's own language.
 */
fun playTracks(pc: PlayerConnection?, list: List<Track>, index: Int, title: String?): PlayResult {
    if (pc == null) {
        com.wavy.music.wavy.WavyLog.w("WavyPlay", "no player connection yet, nothing started for " + (title ?: "-"))
        PlaybackHealth.failed("The player is not ready yet.", "title=" + (title ?: "-"))
        return PlayResult.NoPlayer
    }
    val playable = PlaybackRules.playable(list)
    if (playable.isEmpty()) {
        com.wavy.music.wavy.WavyLog.w("WavyPlay", "nothing to play for " + (title ?: "-") + ": the list had no playable ids")
        try { ErrorLog.report("play", "empty list title=" + (title ?: "-") + " given=" + list.size) } catch (e: Exception) { }
        PlaybackHealth.failed("This list has no songs that can be played.", "title=" + (title ?: "-") + " given=" + list.size)
        return PlayResult.EmptyList
    }
    playable.forEach { PlayNames.put(it.id, it.title, it.artist) }
    val i = PlaybackRules.startIndex(playable.size, index)
    if (PartyState.active && PartyState.pid != null && title != "Party" && !PartyState.local) { PartyState.pick = PartyPick(playable, i, title); return PlayResult.Started(playable.size, playable[i].id) }
    // the room decides what comes next; a radio tail here would let the phone wander off to songs the room never chose
    if (title == "Party") { pc.playQueue(ListQueue(title, playable.map { it.toMeta().toMediaItem() }, i)); PlaybackHealth.started(playable.size, playable[i].id); return PlayResult.Started(playable.size, playable[i].id) }
    val picked = playable[i]
    com.wavy.music.wavy.WavyLog.i("WavyPlay", "start title=" + (title ?: "-") + " tracks=" + playable.size + " at=" + i +
        " first=" + picked.id + " start-offset=0ms (every press of play starts at the top of the track)")
    return try {
        pc.playQueue(RadioTailQueue(title, playable.map { it.toMeta().toMediaItem() }, i, picked.id, LangGuard.seedLanguage(picked), picked))
        PlaybackHealth.started(playable.size, picked.id)
        PlayResult.Started(playable.size, picked.id)
    } catch (e: Exception) {
        com.wavy.music.wavy.WavyLog.e("WavyPlay", "queue failed for " + (title ?: "-") + ": " + (e.message ?: "?"))
        PlaybackHealth.failed("This list could not be queued.", e.message ?: "")
        PlayResult.Failed(e.message ?: "queue failed")
    }
}

/** The list the user tapped, then endless songs: YouTube Music's radio for the tapped song (popular songs of the same style), added when the list is nearly done. The player's own filters (language, heard, junk) still apply. Continues while the source has pages, stopping after two network failures. */
class RadioTailQueue(val title: String?, val items: List<MediaItem>, val startIndex: Int, val seedId: String, val seedLanguage: String? = null, val seedTrack: Track? = null) : Queue {
    override val preloadItem: MediaMetadata? = null
    private var ep = WatchEndpoint(videoId = seedId, playlistId = "RDAMVM$seedId")
    private var cont: String? = null
    private var exhausted = false
    private var failures = 0
    private val have = items.map { it.mediaId }.toHashSet()
    override suspend fun getInitialStatus() = Queue.Status(title, items, startIndex)
    override fun hasNextPage() = !exhausted && failures < 2
    override suspend fun nextPage(): List<MediaItem> = withContext(Dispatchers.IO) {
        try {
            // Skip empty filtered pages without stalling the tail at its first cross-language batch.
            repeat(3) {
                val r = YouTube.next(ep, cont).getOrThrow()
                ep = r.endpoint; cont = r.continuation; failures = 0
                exhausted = cont == null
                val good = QueueGate.filter(r.items.map { it.toMediaItem() }.filter { it.mediaId !in have }, language = seedLanguage)
                val planned = planTail(good)
                planned.forEach { have.add(it.mediaId) }
                if (planned.isNotEmpty() || exhausted) return@withContext planned
            }
            emptyList()
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { failures++; emptyList() }
    }

    /**
     * The radio page, ordered by what this phone really knows: the songs he has played before that fit the song on
     * screen first, a real share of famous songs mixed through, the rest as the radio served it, and never a repeat or
     * a language he did not pick (Ayush, 14 Dec: queue from his own listening, related to the song playing).
     */
    private suspend fun planTail(page: List<MediaItem>): List<MediaItem> {
        if (page.isEmpty()) return page
        val byId = HashMap<String, MediaItem>()
        page.forEach { byId[it.mediaId] = it }
        val seed = seedTrack ?: Track(seedId, "", "", null, 0, null, null)
        return try {
            val tracks = page.mapNotNull { m ->
                val md = m.metadata ?: return@mapNotNull null
                Track(md.id, md.title, md.artists.joinToString { a -> a.name }, md.thumbnailUrl, md.duration, md.artists.firstOrNull()?.id, md.album?.title)
            }
            if (tracks.isEmpty()) return page
            val pool = QueueSeedSource.pool(tracks, seed, seedLanguage, page.size)
            val picks = QueueSeed.plan(pool, seed, seedLanguage, heard = have, want = page.size)
            if (picks.isEmpty()) return page
            picks.forEach { p -> android.util.Log.i("WavyQueue", "tail " + p.track.title + " · " + p.track.artist + " · " + p.reason) }
            picks.map { p -> byId[p.track.id] ?: p.track.toMeta().toMediaItem() }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { page }
    }
}
