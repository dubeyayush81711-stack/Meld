// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.metrolist.innertube.YouTube
import com.metrolist.innertube.models.SongItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** One song read from a public Spotify playlist. Only title, artists and length are used. */
data class SpTrack(val title: String, val artists: List<String>, val durationSec: Int)
class SpPlaylist(val name: String, val tracks: List<SpTrack>, val total: Int)

/**
 * Reads a public Spotify playlist without any login or stored cookie: it asks open.spotify.com for an anonymous
 * web-player token, then reads the playlist page the same way the Spotify web player does. This is an unofficial
 * route, so every failure is reported as a plain message and nothing is stored.
 */
object SpotifyImport {
    private const val UA = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/139.0.0.0 Safari/537.36"
    private const val FETCH_HASH = "346811f856fb0b7e4f6c59f8ebea78dd081c6e2fb01b77c954b26259d5fc6763"
    const val MAX_TRACKS = 200

    class Fail(val msg: String) : Exception(msg)

    /** Accepts https://open.spotify.com/playlist/ID?si=..., intl-xx paths, or spotify:playlist:ID. */
    fun parseId(text: String): String? {
        val t = text.trim()
        Regex("spotify:playlist:([A-Za-z0-9]{10,30})").find(t)?.let { return it.groupValues[1] }
        Regex("open\\.spotify\\.com/(?:[a-z\\-]+/)?playlist/([A-Za-z0-9]{10,30})").find(t)?.let { return it.groupValues[1] }
        return null
    }

    private fun http(url: String, headers: Map<String, String>, body: String? = null): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15000; c.readTimeout = 30000
        c.setRequestProperty("User-Agent", UA)
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        if (body != null) { c.requestMethod = "POST"; c.doOutput = true; c.outputStream.use { it.write(body.toByteArray()) } }
        val code = c.responseCode
        val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
        if (code !in 200..299) throw Fail("HTTP $code")
        return text
    }

    private fun base32(s: String): ByteArray {
        val a = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
        var bits = 0; var v = 0
        val out = java.io.ByteArrayOutputStream()
        for (ch in s.trimEnd('=').uppercase()) {
            val i = a.indexOf(ch); if (i < 0) continue
            v = (v shl 5) or i; bits += 5
            if (bits >= 8) { out.write((v shr (bits - 8)) and 0xFF); bits -= 8 }
        }
        return out.toByteArray()
    }

    private fun totp(secret: String, serverSec: Long): String {
        val mac = javax.crypto.Mac.getInstance("HmacSHA1")
        mac.init(javax.crypto.spec.SecretKeySpec(base32(secret), "HmacSHA1"))
        val msg = java.nio.ByteBuffer.allocate(8).putLong(serverSec / 30).array()
        val h = mac.doFinal(msg)
        val o = h[h.size - 1].toInt() and 15
        val bin = ((h[o].toInt() and 0x7F) shl 24) or ((h[o + 1].toInt() and 0xFF) shl 16) or ((h[o + 2].toInt() and 0xFF) shl 8) or (h[o + 3].toInt() and 0xFF)
        return "%06d".format(bin % 1_000_000)
    }

    private fun token(): String {
        val origin = mapOf("Origin" to "https://open.spotify.com", "Referer" to "https://open.spotify.com/")
        val gist = JSONObject(http("https://api.github.com/gists/22ed9c6ba463899e933427f7de1f0eef", mapOf("Accept" to "application/json")))
        val content = gist.getJSONObject("files").let { f -> f.getJSONObject(f.keys().next()).getString("content") }
        val arr = org.json.JSONArray(content)
        val n = arr.getJSONObject(arr.length() - 1)
        val st = JSONObject(http("https://open.spotify.com/api/server-time", origin)).getLong("serverTime")
        val code = totp(n.getString("s"), st)
        val r = JSONObject(http("https://open.spotify.com/api/token?reason=init&productType=web-player&totp=$code&totpServer=$code&totpVer=${n.getInt("v")}", origin))
        return r.optString("accessToken").takeIf { it.isNotBlank() } ?: throw Fail("no token")
    }

    /** Reads up to [MAX_TRACKS] songs. [onProgress] gets the number read so far. */
    fun read(id: String, onProgress: (Int) -> Unit = {}): SpPlaylist {
        val tok = try { token() } catch (e: Exception) { throw Fail("Spotify did not let the app read playlists right now. Try again later.") }
        val h = mapOf("Authorization" to "Bearer $tok", "Origin" to "https://open.spotify.com", "Referer" to "https://open.spotify.com/", "app-platform" to "WebPlayer", "Accept" to "application/json", "Content-Type" to "application/json;charset=UTF-8")
        val out = ArrayList<SpTrack>(); var name = ""; var total = 0; var offset = 0
        while (offset < MAX_TRACKS) {
            val body = JSONObject().put("variables", JSONObject().put("uri", "spotify:playlist:$id").put("offset", offset).put("limit", 100).put("enableWatchFeedEntrypoint", false))
                .put("operationName", "fetchPlaylist").put("extensions", JSONObject().put("persistedQuery", JSONObject().put("version", 1).put("sha256Hash", FETCH_HASH))).toString()
            val j = try { JSONObject(http("https://api-partner.spotify.com/pathfinder/v2/query", h, body)) } catch (e: Exception) { throw Fail("Spotify did not let the app read this playlist. Check that it is public, or try again later.") }
            val pl = j.optJSONObject("data")?.optJSONObject("playlistV2")
            if (pl == null) {
                val err = j.optJSONArray("errors")?.optJSONObject(0)?.optString("message").orEmpty()
                throw Fail(if (err.contains("PersistedQuery", true)) "Spotify changed something and the import needs an update." else "Could not find that playlist. Check that it is public.")
            }
            if (name.isEmpty()) name = pl.optString("name")
            val content = pl.optJSONObject("content") ?: break
            total = content.optInt("totalCount", total)
            val items = content.optJSONArray("items") ?: break
            if (items.length() == 0) break
            for (i in 0 until items.length()) {
                val d = items.optJSONObject(i)?.optJSONObject("itemV2")?.optJSONObject("data") ?: continue
                if (d.optString("__typename") != "Track") continue
                val title = d.optString("name"); if (title.isBlank()) continue
                val ar = d.optJSONObject("artists")?.optJSONArray("items")
                val artists = (0 until (ar?.length() ?: 0)).mapNotNull { ar!!.optJSONObject(it)?.optJSONObject("profile")?.optString("name")?.takeIf { s -> s.isNotBlank() } }
                val ms = d.optJSONObject("trackDuration")?.optLong("totalMilliseconds") ?: 0L
                out.add(SpTrack(title, artists, (ms / 1000).toInt()))
            }
            offset += items.length(); onProgress(out.size)
            if (offset >= total) break
        }
        if (out.isEmpty()) throw Fail("That playlist has no songs the app can read.")
        return SpPlaylist(name.ifBlank { "Spotify playlist" }, out.take(MAX_TRACKS), total)
    }

    private fun norm(s: String) = s.lowercase().replace(Regex("\\(.*?\\)|\\[.*?]"), " ").replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    private val versionWords = Regex("(?i)\\b(live|cover|karaoke|acoustic|remix|sped up|slowed|reverb|tribute|instrumental|reprise|lofi)\\b")

    /** Picks the YouTube Music song that best fits: same title words, an artist in common, similar length.
     * A weak match is skipped (never replaced by a wrong song), and a studio song never settles for a live/cover version. */
    suspend fun match(t: SpTrack): SongItem? {
        suspend fun searchOnce(query: String): Pair<SongItem?, Double> {
            val items = withContext(Dispatchers.IO) { YouTube.search(query, YouTube.SearchFilter.FILTER_SONG).getOrNull()?.items.orEmpty() }.filterIsInstance<SongItem>().take(6)
            val tt = norm(t.title).split(" ").filter { it.length > 1 }.toSet()
            val ta = t.artists.map { norm(it) }.filter { it.isNotBlank() }
            val tHasVer = versionWords.containsMatchIn(t.title)
            var best: SongItem? = null; var bestScore = 0.0
            for (s in items) {
                val st = norm(s.title).split(" ").filter { it.length > 1 }.toSet()
                val titleSim = if (tt.isEmpty()) 0.0 else tt.count { it in st }.toDouble() / tt.size
                val sa = s.artists.joinToString(" ") { norm(it.name) }
                val artistHit = if (ta.isEmpty() || ta.any { it.isNotBlank() && (sa.contains(it) || it.contains(sa)) }) 1.0 else 0.0
                val d = s.duration
                val durSim = if (d == null || t.durationSec <= 0) 0.5 else (1.0 - (Math.abs(d - t.durationSec) / 20.0)).coerceIn(0.0, 1.0)
                var score = titleSim * 0.5 + artistHit * 0.3 + durSim * 0.2
                if (!tHasVer && versionWords.containsMatchIn(s.title)) score -= 0.25   // a studio song must not land on a live/cover recording
                if (score > bestScore) { bestScore = score; best = s }
            }
            return best to bestScore
        }
        val q = (t.title + " " + t.artists.take(2).joinToString(" ")).trim()
        var (best, bestScore) = searchOnce(q)
        if (bestScore < 0.6) {
            // look deeper: the title without its version tags often finds the real studio track
            val plain = (t.title.replace(Regex("\\(.*?\\)|\\[.*?]"), " ").replace(Regex("\\s+"), " ").trim() + " " + t.artists.take(1).joinToString(" ")).trim()
            if (!plain.equals(q, true)) {
                val (b2, s2) = searchOnce(plain)
                if (s2 > bestScore) { best = b2; bestScore = s2 }
            }
        }
        return if (bestScore >= 0.6) best else null
    }

    private suspend fun saveRow(s: SongItem) {
        val have = (Api.get("tracks?select=yt_video_id&yt_video_id=eq." + java.net.URLEncoder.encode(s.id, "UTF-8") + "&limit=1") as? org.json.JSONArray)?.length() ?: 0
        if (have > 0) return
        Api.post("tracks", JSONObject().put("yt_video_id", s.id).put("title", s.title).put("artist", s.artists.joinToString { it.name }.ifBlank { "Unknown" })
            .put("cover_url", "https://i.ytimg.com/vi/${s.id}/hqdefault.jpg").put("thumbnail_url", s.thumbnail).put("duration_s", s.duration ?: 0))
    }

    class Imported(val name: String, val added: Int, val missed: Int, val total: Int)

    /** Reads the playlist, matches each song, creates a Wavy playlist and adds what matched. */
    suspend fun importFrom(link: String, status: (String) -> Unit): Imported {
        val id = parseId(link) ?: throw Fail("That is not a Spotify playlist link.")
        status("Reading the playlist...")
        val pl = withContext(Dispatchers.IO) { read(id) { status("Reading the playlist... $it") } }
        return importList(pl, status)
    }

    /** Matches every song of an already-read list, creates a Wavy playlist and adds what matched. Used by the Spotify link and by file import. */
    suspend fun importList(pl: SpPlaylist, status: (String) -> Unit): Imported {
        // the server's own sentence goes to the person: "could not create" alone hides the real reason (Ayush, Dec 11)
        val pid = try { PlaylistApi.create(pl.name.take(60)) } catch (e: Exception) {
            val why = (e as? ApiError)?.let { if (it.code > 0) "${it.message} (HTTP ${it.code})" else it.message } ?: e.message
            throw Fail("Could not create the playlist: " + (why ?: "no reason from the server"))
        }
        if (pid == 0L) throw Fail("Could not create the playlist: the server returned no id.")
        var added = 0; var missed = 0; val seen = HashSet<String>()
        pl.tracks.forEachIndexed { i, t ->
            status("Matching songs ${i + 1} of ${pl.tracks.size}")
            try {
                val m = match(t)
                if (m == null) missed++
                else if (seen.add(m.id)) { saveRow(m); PlaylistApi.add(pid, m.id, PlaylistApi.Meta(m.title, m.artists.joinToString { it.name }, m.duration ?: 0, m.thumbnail)); added++ }
            } catch (e: Exception) { missed++ }
        }
        if (added == 0) { try { Api.delete("playlists?id=eq.$pid") } catch (e: Exception) { }; throw Fail("None of the songs could be matched. Try again later.") }
        return Imported(pl.name, added, missed, pl.tracks.size)
    }
}

@Composable
fun SpotifyImportDialog(onClose: () -> Unit, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    var link by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<SpotifyImport.Imported?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    androidx.compose.ui.window.Dialog(onDismissRequest = { if (!busy) onClose() }) {
        Column(Modifier.fillMaxWidth().glassSolid(RoundedCornerShape(24.dp)).padding(22.dp)) {
            Text("Import from Spotify", style = ts(20, FontWeight.Bold))
            val r = result
            if (r != null) {
                Text("Added ${r.added} of ${r.total} songs to \"${r.name}\"." + if (r.missed > 0) " ${r.missed} could not be matched." else "", Modifier.padding(top = 14.dp), style = ts(15, color = Color(0xFFD6CCD3)))
                Row(Modifier.padding(top = 18.dp).fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Text("Done", Modifier.clip(RoundedCornerShape(50)).background(W.Pink).clickable { onDone(); onClose() }.padding(horizontal = 18.dp, vertical = 10.dp), style = ts(15, FontWeight.SemiBold))
                }
            } else {
                Text("Paste a public playlist link from Spotify. Up to ${SpotifyImport.MAX_TRACKS} songs are matched to Wavy.", Modifier.padding(top = 8.dp), style = ts(13, color = Color(0xFFB9B2C4)))
                Row(Modifier.padding(top = 14.dp).fillMaxWidth().glass(RoundedCornerShape(14.dp), 0.8f).padding(horizontal = 14.dp, vertical = 12.dp)) {
                    androidx.compose.foundation.text.BasicTextField(link, { link = it; error = null }, Modifier.fillMaxWidth(), singleLine = true, enabled = !busy, textStyle = ts(15), cursorBrush = SolidColor(W.Pink),
                        decorationBox = { inner -> if (link.isEmpty()) Text("https://open.spotify.com/playlist/...", style = ts(15, color = Color(0x99FFFFFF))); inner() })
                }
                if (busy) Text(status, Modifier.padding(top = 12.dp), style = ts(14, color = W.Pink))
                error?.let { Text(it, Modifier.padding(top = 12.dp), style = ts(14, color = Color(0xFFFF6B6B))) }
                Row(Modifier.padding(top = 18.dp).fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Text("Cancel", Modifier.clip(RoundedCornerShape(50)).clickable(enabled = !busy, onClick = onClose).padding(horizontal = 16.dp, vertical = 10.dp), style = ts(15, FontWeight.Medium, Color(0xFFCFC8D9)))
                    val ok = link.isNotBlank() && !busy
                    Text(if (busy) "Importing..." else "Import", Modifier.padding(start = 8.dp).clip(RoundedCornerShape(50)).background(if (ok) W.Pink else Color(0x33FFFFFF)).clickable(enabled = ok) {
                        busy = true; error = null
                        scope.launch {
                            try { result = SpotifyImport.importFrom(link) { s -> status = s } }
                            catch (e: SpotifyImport.Fail) { error = e.msg }
                            catch (e: Exception) { error = "Import failed. Check your connection and try again." }
                            busy = false
                        }
                    }.padding(horizontal = 18.dp, vertical = 10.dp), style = ts(15, FontWeight.SemiBold))
                }
            }
        }
    }
}
