// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * Playlists, done so a create or an add either works or says why.
 *
 * Three things used to go wrong here (Ayush, Dec 11): the create screen showed a bare "Could not save" for every
 * reason, adding a song that was already in the list failed with a duplicate-key error, and a slow or missing network
 * threw the tap away. Now: the server's own reason is shown, "already in this playlist" is a normal answer instead of
 * an error, the song's row is written with an upsert so it can never trip over an existing one, and a failed add is
 * kept and retried instead of lost.
 */
object PlaylistApi {

    sealed class Added {
        data object Ok : Added()
        data object Already : Added()
        data class Later(val reason: String) : Added()
        data class Failed(val reason: String) : Added()
    }

    /** A row for tracks(yt_video_id) built from what the player already knows, used when the catalogue lookup fails. */
    data class Meta(val title: String, val artist: String, val durationS: Int, val thumb: String?)

    private suspend fun <T> retry(times: Int = 2, block: suspend () -> T): T {
        var last: Exception? = null
        repeat(times) { i ->
            try { return block() } catch (e: ApiError) {
                last = e
                // a network drop or a server hiccup is worth one more try; a refused row is not
                if (e.code != 0 && e.code !in 500..599) throw e
                if (i < times - 1) kotlinx.coroutines.delay(700)
            }
        }
        throw last ?: ApiError("Could not reach the server", 0)
    }

    /** Creates a playlist and returns its id. Throws ApiError with the server's reason. */
    suspend fun create(name: String): Long {
        if (!Api.signedIn) throw ApiError(AccountGate.LABEL, 401)
        // the server's own sentence is the useful one ("cannot insert a non-DEFAULT value into column id", a policy
        // refusal, a name clash): it is shown as-is instead of a generic "could not"
        val rows = try {
            retry { Api.postRows("playlists", JSONObject().put("owner_id", Api.uid).put("name", name.trim())) }
        } catch (e: ApiError) { throw e
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (e: Exception) { throw ApiError(e.message ?: "Could not reach the server", 0) }
        var id = rows?.optJSONObject(0)?.optLong("id") ?: 0L
        // the row exists but came back without an id (a policy can allow the insert and hide the row): read it back
        // by name before telling the person anything went wrong (Ayush, Dec 11: the playlist appeared but the app said it failed)
        if (id == 0L) {
            id = try {
                val enc = java.net.URLEncoder.encode(name.trim(), "UTF-8")
                val arr = retry { Api.get("playlists?select=id&owner_id=eq.${Api.uid}&name=eq.$enc&order=created_at.desc&limit=1") as? JSONArray }
                arr?.optJSONObject(0)?.optLong("id") ?: 0L
            } catch (e: Exception) { 0L }
        }
        if (id == 0L) throw ApiError("The playlist was not created. Try again.", 0)
        return id
    }

    /** Writes the song into tracks() if it is not there yet. Never fails on a row that already exists. */
    private suspend fun ensureTrack(trackId: String, meta: Meta?): Boolean {
        val have = retry { (Api.get("tracks?select=yt_video_id&yt_video_id=eq." + java.net.URLEncoder.encode(trackId, "UTF-8") + "&limit=1") as? JSONArray)?.length() ?: 0 }
        if (have > 0) return true
        var title = meta?.title; var artist = meta?.artist; var dur = meta?.durationS ?: 0; var thumb = meta?.thumb
        if (title.isNullOrBlank()) {
            val s = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.metrolist.innertube.YouTube.queue(listOf(trackId)).getOrNull()?.firstOrNull() }
            if (s != null) { title = s.title; artist = s.artists.joinToString { it.name }; dur = s.duration ?: 0; thumb = s.thumbnail }
        }
        val body = JSONObject().put("yt_video_id", trackId)
            .put("title", title ?: "Unknown song")
            .put("artist", artist?.takeIf { it.isNotBlank() } ?: "Unknown")
            .put("cover_url", "https://i.ytimg.com/vi/$trackId/hqdefault.jpg")
            .put("thumbnail_url", thumb ?: "https://i.ytimg.com/vi/$trackId/hqdefault.jpg")
            .put("duration_s", dur)
        // upsert: two taps at once, or a row another phone wrote a second ago, must not fail the add
        retry { Api.postRows("tracks", body, ignoreDuplicates = true) }
        return true
    }

    /** Adds a song to a playlist. "Already there" is a success, not an error. */
    suspend fun add(playlistId: Long, trackId: String, meta: Meta? = null): Added {
        if (!Api.signedIn) return Added.Failed(AccountGate.LABEL)
        return try {
            ensureTrack(trackId, meta)
            val rows = retry {
                Api.postRows("playlist_tracks", JSONObject()
                    .put("playlist_id", playlistId)
                    .put("track_id", trackId)
                    .put("position", nextPosition(playlistId))
                    .put("added_by", Api.uid), ignoreDuplicates = true)
            }
            // every playlist add is one place, so the recommender's "added" term is never blind (Main, 16 Dec)
            runCatching {
                TasteProfile.addedToPlaylist(
                    Track(trackId, meta?.title.orEmpty(), meta?.artist.orEmpty(), meta?.thumb, meta?.durationS ?: 0, null, null)
                )
            }
            if (rows != null && rows.length() == 0) Added.Already else Added.Ok
        } catch (e: ApiError) {
            if (e.code == 0) { Pending.save(playlistId, trackId, meta); Added.Later(e.message ?: "No connection") }
            else Added.Failed(e.message ?: "Could not add this song")
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (e: Exception) { Pending.save(playlistId, trackId, meta); Added.Later(e.message ?: "No connection") }
    }

    /** End of the list, so a new song lands last even when older rows used a timestamp. */
    private suspend fun nextPosition(playlistId: Long): Int {
        val arr = retry { Api.get("playlist_tracks?select=position&playlist_id=eq.$playlistId&order=position.desc&limit=1") as? JSONArray }
        val top = arr?.optJSONObject(0)?.optInt("position") ?: 0
        return if (top < 1000000) top + 1 else (System.currentTimeMillis() / 1000).toInt()
    }

    /**
     * The add sheet closes the moment a playlist is tapped, and a coroutine started in that dialog's composition
     * scope dies with it - the request never reached the server and the playlist stayed empty (found on device,
     * Dec 11: "E2El" created, 0 songs, no error). These run on an app scope so the add survives the sheet closing.
     */
    private val app = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate)

    fun addDetached(playlistId: Long, trackId: String, meta: Meta?, onResult: (Added) -> Unit) {
        app.launch { val r = try { add(playlistId, trackId, meta) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Added.Failed(e.message ?: "Could not add this song") }; onResult(r) }
    }

    fun createAndAdd(name: String, trackId: String, meta: Meta?, onResult: (Added, String) -> Unit) {
        app.launch {
            val id = try { create(name) } catch (e: ApiError) { onResult(Added.Failed(e.message ?: "Could not create the playlist"), name); return@launch }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { onResult(Added.Failed("Could not create the playlist"), name); return@launch }
            val r = try { add(id, trackId, meta) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Added.Failed(e.message ?: "Could not add this song") }
            onResult(r, name)
        }
    }

    fun message(a: Added, name: String): String = when (a) {
        is Added.Ok -> "Added to $name"
        is Added.Already -> "Already in $name"
        is Added.Later -> "No connection. It will be added to $name when you're back online."
        is Added.Failed -> a.reason
    }
}

/** Adds that could not reach the server, kept on the phone and retried on the next start or the next add. */
object Pending {
    private const val KEY = "pend_pl_add"

    fun save(playlistId: Long, trackId: String, meta: PlaylistApi.Meta?) {
        try {
            val arr = JSONArray(S.s(KEY, "[]").ifBlank { "[]" })
            if ((0 until arr.length()).any { arr.getJSONObject(it).optLong("pl") == playlistId && arr.getJSONObject(it).optString("tid") == trackId }) return
            arr.put(JSONObject().put("pl", playlistId).put("tid", trackId)
                .put("title", meta?.title ?: "").put("artist", meta?.artist ?: "").put("dur", meta?.durationS ?: 0).put("thumb", meta?.thumb ?: ""))
            S.put(KEY, arr.toString())
        } catch (e: Exception) { }
    }

    fun count(): Int = try { JSONArray(S.s(KEY, "[]").ifBlank { "[]" }).length() } catch (e: Exception) { 0 }

    /** Best effort, one row at a time; a row that keeps failing stays for next time. */
    suspend fun flush() {
        if (!Api.signedIn) return
        val arr = try { JSONArray(S.s(KEY, "[]").ifBlank { "[]" }) } catch (e: Exception) { return }
        if (arr.length() == 0) return
        val left = JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val meta = PlaylistApi.Meta(o.optString("title"), o.optString("artist"), o.optInt("dur"), o.optString("thumb").takeIf { it.isNotBlank() })
            when (val r = PlaylistApi.add(o.optLong("pl"), o.optString("tid"), meta)) {
                is PlaylistApi.Added.Ok, is PlaylistApi.Added.Already -> { }
                is PlaylistApi.Added.Failed -> { }   // a refused row will never work: drop it
                is PlaylistApi.Added.Later -> left.put(o)
            }
        }
        S.put(KEY, left.toString())
    }
}
