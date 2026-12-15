package com.wavy.music.recognition

import com.metrolist.innertube.YouTube
import com.metrolist.innertube.models.SongItem
import com.wavy.music.utils.isSpotifyId
import com.metrolist.shazamkit.models.RecognitionResult
import kotlinx.coroutines.CancellationException
import timber.log.Timber

/**
 * Turns a recognised track into something this app can actually play.
 *
 * A recognition result carries a title and an artist, not a video id we can trust (the id in the
 * recognition response is often missing for regional catalogue). So the title and artist are
 * searched here and the results are matched against the recognition with [RecognitionMatcher].
 * No match means no playback: the caller falls back to the search screen instead of playing a
 * different song.
 */
internal object RecognitionResolver {
    private const val TAG = "RecognitionResolver"

    suspend fun resolve(result: RecognitionResult): SongItem? {
        val target = RecognitionTarget(title = result.title, artist = result.artist)
        val query = listOf(result.title, result.artist).filter { it.isNotBlank() }.joinToString(" ")
        if (query.isBlank()) return null

        return try {
            for (filter in listOf(YouTube.SearchFilter.FILTER_SONG, YouTube.SearchFilter.FILTER_VIDEO)) {
                val songs =
                    YouTube.search(query, filter)
                        .getOrNull()
                        ?.items
                        .orEmpty()
                        .filterIsInstance<SongItem>()
                        .filterNot { it.id.isSpotifyId() }
                val match = RecognitionMatcher.bestMatch(target, songs.map { it.toCandidate() })
                Timber.tag(TAG).d("query=%s results=%d matched=%s", query, songs.size, match?.id ?: "none")
                if (match != null) {
                    val song = songs.first { it.id == match.id }
                    Timber.tag(TAG).i(
                        "matched id=%s title=%s artists=%s",
                        song.id,
                        song.title,
                        song.artists.joinToString { it.name },
                    )
                    return song
                }
            }
            Timber.tag(TAG).i("no match for query=%s", query)
            null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Timber.tag(TAG).w(error, "Recognition lookup failed")
            null
        }
    }
}

internal fun SongItem.toCandidate(): RecognitionCandidate =
    RecognitionCandidate(
        id = id,
        title = title,
        artists = artists.map { it.name },
    )

/**
 * Stable identity for a recognition history row, also used to attach the resolved video id to an
 * already saved row.
 */
internal val RecognitionResult.historyTrackId: String
    get() = trackId.ifBlank { "$title:$artist" }
