// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.imageLoader
import coil3.request.allowHardware
import coil3.toBitmap
import com.metrolist.innertube.YouTube
import com.metrolist.innertube.models.SongItem
import com.metrolist.innertube.models.WatchEndpoint
import com.wavy.music.R
import com.wavy.music.playback.PlayerConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Card colours for the player detail sections. Restyle here.
object PX {
    val card = Color(0xFF2A2A2D)
    val lyricsCard = Color(0xFF7A1B3A)
    val chip = Color(0xFF3A3A3E)
}

data class LyricLine(val t: Long, val text: String)

fun parseLyrics(raw: String): List<LyricLine> {
    val lead = Regex("^((?:\\[\\d+:\\d+(?:[.:]\\d+)?\\])+)(.*)$")
    val one = Regex("\\[(\\d+):(\\d+)(?:[.:](\\d+))?]")
    val word = Regex("<\\d+:\\d+(?:[.:]\\d+)?>")
    var offset = 0L
    Regex("\\[offset:\\s*([+-]?\\d+)\\s*]", RegexOption.IGNORE_CASE).find(raw)?.let { offset = it.groupValues[1].toLongOrNull() ?: 0L }
    val out = ArrayList<LyricLine>()
    var synced = false
    for (l in raw.lines()) {
        val m = lead.find(l.trim())
        if (m != null) {
            val tx = m.groupValues[2].replace(word, "").replace(Regex("\\s+"), " ").trim()
            if (tx.isEmpty()) continue
            // a chorus line can carry several timestamps: one entry for each
            for (t in one.findAll(m.groupValues[1])) {
                val ms = (t.groupValues[1].toLong() * 60 + t.groupValues[2].toLong()) * 1000 + (t.groupValues[3].padEnd(3, '0').take(3).toLongOrNull() ?: 0)
                out.add(LyricLine((ms - offset).coerceAtLeast(0), tx)); synced = true
            }
        } else if (l.isNotBlank() && !l.trim().startsWith("[")) out.add(LyricLine(-1, l.trim()))
    }
    return if (synced) out.filter { it.t >= 0 }.sortedBy { it.t } + out.filter { it.t < 0 } else out
}

fun SongItem.toTrack() = Track(id, title, artists.joinToString { it.name }, thumbnail, duration ?: 0, artists.firstOrNull()?.id, album?.name)

fun stripContacts(s: String?): String? = s?.replace(Regex("[\\w.+-]+@[\\w-]+\\.[\\w.-]+"), "")?.replace(Regex("(?i)contact\\s*:?"), "")?.trim()?.takeIf { it.isNotBlank() }

/** The follow row points at artists(id). Artists from live YouTube are not in that table yet, so save them first. */
suspend fun ensureArtistRow(id: String, name: String, thumb: String?): Boolean = try {
    val have = (Api.get("artists?select=id&id=eq." + java.net.URLEncoder.encode(id, "UTF-8") + "&limit=1") as? org.json.JSONArray)?.length() ?: 0
    if (have > 0) true else {
        Api.post("artists", org.json.JSONObject().put("id", id).put("name", name).put("thumbnail_url", thumb ?: ""))
        true
    }
} catch (e: Exception) { false }

/** null when the server could not be asked. */
suspend fun isFollowing(id: String): Boolean? = try {
    if (Api.uid.isEmpty()) null else ((Api.get("user_artists?artist_id=eq." + java.net.URLEncoder.encode(id, "UTF-8") + "&user_id=eq." + Api.uid + "&select=artist_id") as? org.json.JSONArray)?.length() ?: 0) > 0
} catch (e: Exception) { null }

/** user_artists requires user_id (its row security checks it against the session), and the artist must exist in artists first. */
suspend fun followArtist(id: String, name: String, thumb: String?): Boolean {
    if (!Api.signedIn) return true   // signed out: local only
    return try {
        if (!ensureArtistRow(id, name, thumb)) return false
        Api.post("user_artists", org.json.JSONObject().put("artist_id", id).put("user_id", Api.uid), true)
        true
    } catch (e: Exception) { false }
}

suspend fun unfollowArtist(id: String): Boolean {
    if (!Api.signedIn) return true
    return try { Api.delete("user_artists?artist_id=eq." + java.net.URLEncoder.encode(id, "UTF-8") + "&user_id=eq." + Api.uid); true } catch (e: Exception) { false }
}

@Composable
fun FollowButton(artistId: String?, name: String, big: Boolean = false, thumb: String? = null) {
    val ctx = LocalContext.current
    var on by remember(artistId) { mutableStateOf(artistId != null && S.b("follow_$artistId")) }
    val scope = rememberCoroutineScope()
    // Correct the local guess with the server state, so a follow made on another device shows here too.
    LaunchedEffect(artistId) {
        if (artistId != null && Api.signedIn) {
            val r = isFollowing(artistId)
            if (r != null && r != on) { on = r; S.put("follow_$artistId", r); if (r) { S.put("fname_$artistId", name); if (thumb != null) S.put("fthumb_$artistId", thumb) } }
        }
    }
    Text(if (on) "Following" else "Follow", Modifier.clip(RoundedCornerShape(50)).border(1.dp, Color(0xFF9A9A9A), RoundedCornerShape(50)).clickable(enabled = artistId != null) {
        if (artistId == null) return@clickable
        val want = !on
        on = want; S.put("follow_$artistId", want)
        if (want) { S.put("fname_$artistId", name); if (thumb != null) S.put("fthumb_$artistId", thumb) }
        scope.launch {
            val ok = if (want) followArtist(artistId, name, thumb) else unfollowArtist(artistId)
            if (!ok) {
                on = !want; S.put("follow_$artistId", !want)
                android.widget.Toast.makeText(ctx, if (want) "Could not follow. Try again." else "Could not unfollow. Try again.", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }.padding(horizontal = if (big) 22.dp else 16.dp, vertical = if (big) 12.dp else 8.dp), style = ts(if (big) 16 else 14, FontWeight.SemiBold))
}

@Composable
fun PlayerDetails(pc: PlayerConnection, id: String, title: String, artistNames: String, artists: List<Pair<String, String?>>, cover: String?, album: String?, durSec: Int, onFullLyrics: (List<LyricLine>) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var lyrics by remember(id) { mutableStateOf<List<LyricLine>>(emptyList()) }
    var pos by remember { mutableLongStateOf(0L) }
    LaunchedEffect(id) {
        lyrics = fetchLyrics(ctx, id, title, artistNames, durSec, album)
    }
    LaunchedEffect(id) { while (true) { pos = pc.player.currentPosition; delay(500) } }
    val mainId = artists.firstOrNull()?.second
    var page by remember(id) { mutableStateOf<com.metrolist.innertube.pages.ArtistPage?>(null) }
    LaunchedEffect(mainId) { if (mainId != null) page = withContext(Dispatchers.IO) { YouTube.artist(mainId).getOrNull() } }
    Column(Modifier.fillMaxWidth().padding(top = 28.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (false && lyrics.isNotEmpty()) {
            val synced = lyrics.any { it.t >= 0 }
            val cur = if (synced) lyrics.indexOfLast { it.t in 0..(pos - LyricOff.ms) }.coerceAtLeast(0) else 0
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(PX.lyricsCard).padding(20.dp)) {
                Text("Lyrics preview", style = ts(18, FontWeight.Bold))
                Spacer(Modifier.height(12.dp))
                lyrics.drop((cur - 1).coerceAtLeast(0)).take(5).forEachIndexed { i, l ->
                    val isCur = (i + (cur - 1).coerceAtLeast(0)) == cur
                    Text(l.text, Modifier.padding(vertical = 4.dp), style = ts(if (isCur) 22 else 19, FontWeight.Bold, if (isCur) Color.White else Color(0xFFF5A3BD)))
                }
                Spacer(Modifier.height(12.dp))
                Text("Show lyrics", Modifier.clip(RoundedCornerShape(50)).background(Color.White).clickable { onFullLyrics(lyrics) }.padding(horizontal = 22.dp, vertical = 12.dp), style = ts(16, FontWeight.Bold, Color.Black))
            }
        }
        val pg = page
        if (pg != null) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(PX.card)) {
                Box {
                    AsyncImage(pg.artist.thumbnail, null, Modifier.fillMaxWidth().height(240.dp), contentScale = ContentScale.Crop)
                    Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to Color(0x66000000), 0.5f to Color.Transparent)))
                    Text("About the artist", Modifier.padding(18.dp), style = ts(20, FontWeight.Bold))
                }
                Column(Modifier.padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(pg.artist.title, style = ts(26, FontWeight.Bold))
                            (pg.monthlyListenerCount ?: pg.subscriberCountText)?.let { Text(it, style = ts(15, color = Color(0xFFB8B8B8))) }
                        }
                        FollowButton(mainId, pg.artist.title, big = true)
                    }
                    stripContacts(pg.description)?.let { Spacer(Modifier.height(12.dp)); Text(it, style = ts(15, color = Color(0xFFC8C8C8)), maxLines = 6, overflow = TextOverflow.Ellipsis) }
                }
            }
            // Explore
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(PX.card).padding(16.dp)) {
                Text("Explore ${pg.artist.title}", style = ts(20, FontWeight.Bold))
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    @Composable fun Card(label: String, img: String?, load: suspend () -> List<Track>) {
                        Box(Modifier.weight(1f).aspectRatio(0.62f).clip(RoundedCornerShape(12.dp)).background(Color(0xFF111111)).clickable {
                            scope.launch { val l = try { LangGuard.filter(load()) } catch (e: Exception) { emptyList() }; if (l.isNotEmpty()) playTracks(pc, l, 0, label) else android.widget.Toast.makeText(ctx, "No matching songs available. Try again later.", android.widget.Toast.LENGTH_SHORT).show() }
                        }) {
                            AsyncImage(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.4f to Color.Transparent, 1f to Color(0xCC000000))))
                            Text(label, Modifier.align(Alignment.BottomStart).padding(10.dp), style = ts(16, FontWeight.Bold), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Card("Songs by ${pg.artist.title}", pg.artist.thumbnail) { withContext(Dispatchers.IO) { pg.sections.flatMap { it.items }.filterIsInstance<SongItem>().map { it.toTrack() } } }
                    Card("Similar to ${pg.artist.title}", cover) { withContext(Dispatchers.IO) { LangGuard.filterKeep(pg.artist.radioEndpoint?.let { YouTube.next(it).getOrNull()?.items?.map { s -> s.toTrack() } } ?: emptyList()) } }
                    Card("Similar to $title", cover) { withContext(Dispatchers.IO) { LangGuard.filterKeep(YouTube.next(WatchEndpoint(videoId = id, playlistId = "RDAMVM$id")).getOrNull()?.items?.map { s -> s.toTrack() }?.filter { it.id != id }?.distinctBy { it.id } ?: emptyList()) } }
                }
            }
        }
        // Credits
        var all by remember(id) { mutableStateOf(false) }
        if (artists.isNotEmpty()) Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(PX.card).padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Credits", Modifier.weight(1f), style = ts(20, FontWeight.Bold))
                if (artists.size > 3) Text(if (all) "Show less" else "Show all", Modifier.clickable { all = !all }, style = ts(15, FontWeight.SemiBold, W.Pink))
            }
            artists.take(if (all) artists.size else 3).forEachIndexed { i, a ->
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(a.first, style = ts(18, FontWeight.SemiBold))
                        Text("Main Artist", style = ts(14, color = Color(0xFFB8B8B8)))
                    }
                    FollowButton(a.second, a.first)
                }
            }
        }
        Spacer(Modifier.height(30.dp))
    }
}

@Composable
fun FullLyrics(pc: PlayerConnection, title: String, artist: String, lines: List<LyricLine>, cover: String? = null, onClose: () -> Unit) {
    var pos by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) { while (true) { pos = pc.player.currentPosition; delay(250) } }
    // Each song gets its own backdrop from its cover art, like the reel background. Falls back to the classic maroon.
    val ctx = LocalContext.current
    var tint by remember(cover) { mutableStateOf(PX.lyricsCard) }
    LaunchedEffect(cover) {
        if (cover == null) return@LaunchedEffect
        try {
            val bmp = ctx.imageLoader.execute(coil3.request.ImageRequest.Builder(ctx).data(cover).allowHardware(false).build()).image?.toBitmap() ?: return@LaunchedEffect
            val p = androidx.palette.graphics.Palette.from(bmp).generate()
            tint = Color(p.getDarkVibrantColor(p.getDarkMutedColor(0xFF7A1B3A.toInt())))
        } catch (e: Exception) { }
    }
    val bg by androidx.compose.animation.animateColorAsState(tint, androidx.compose.animation.core.tween(500), label = "lybg")
    val synced = lines.any { it.t >= 0 }
    // One line per opening, naming the document this page is showing. "One document at a time" is asserted in the
    // fixture at four sizes, but his phone has never said anything about this page, so nothing proves it for him
    // (Main, 19 Dec). After this, his own log answers it: the id, how many lines, and whether they are his own text.
    LaunchedEffect(title, lines.size) {
        com.wavy.music.wavy.WavyLog.i("WavyLyrics", "lyrics page doc=" + (pc.player.currentMediaItem?.mediaId ?: "-") +
            " lines=" + lines.size + " synced=" + synced + " own=" + (lines.isNotEmpty() && lines.none { it.t >= 0 }))
    }
    // Hold on the last line whose timestamp has actually passed: during an instrumental the highlight stays put and never runs ahead.
    val cur = if (synced) lines.indexOfLast { it.t in 0..(pos - LyricOff.ms) }.coerceAtLeast(0) else -1
    val st = rememberLazyListState()
    WatchScroll(st.isScrollInProgress)
    LaunchedEffect(cur) { if (cur >= 0) st.animateScrollToItem((cur - 1).coerceAtLeast(0)) }
    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(bg, Color(0xFF14080F)))).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.wi_down), null, Modifier.size(32.dp).clickable(onClick = onClose), tint = Color.White)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(title, style = ts(17, FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(artist, style = ts(14, color = Color(0xE6FFFFFF)), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val songId = pc.player.currentMediaItem?.mediaId
            var edit by remember { mutableStateOf(false) }
            var draft by remember { mutableStateOf("") }
            if (songId != null) {
                Text(if (lines.isEmpty()) "Add lyrics" else "Edit", Modifier.clip(RoundedCornerShape(50)).background(Color(0x33FFFFFF)).clickable { draft = UserLyrics.get(ctx, songId) ?: lines.joinToString("\n") { it.text }; edit = true }.padding(horizontal = 16.dp, vertical = 8.dp), style = ts(14, FontWeight.SemiBold))
            }
            if (edit && songId != null) androidx.compose.ui.window.Dialog(onDismissRequest = { edit = false }) {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Color(0xFF1B1B1F)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Your lyrics", style = ts(18, FontWeight.Bold))
                    Text("Paste the words. Plain lines work. Lines like [01:23.45] words are shown in time with the song. Saved only on this phone and used before online lyrics.", style = ts(13, color = Color(0xB3FFFFFF)))
                    androidx.compose.foundation.text.BasicTextField(draft, { draft = it }, Modifier.fillMaxWidth().height(240.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFF2A2A2D)).padding(12.dp), textStyle = ts(15), cursorBrush = androidx.compose.ui.graphics.SolidColor(W.Pink))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Remove mine", Modifier.weight(1f).clip(RoundedCornerShape(50)).background(Color(0x22FFFFFF)).clickable { UserLyrics.set(ctx, songId, ""); edit = false; android.widget.Toast.makeText(ctx, "Removed. Close and reopen lyrics to reload.", android.widget.Toast.LENGTH_SHORT).show() }.padding(vertical = 12.dp), style = ts(14, FontWeight.SemiBold), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        Text("Save", Modifier.weight(1f).clip(RoundedCornerShape(50)).background(W.Pink).clickable { UserLyrics.set(ctx, songId, draft); edit = false; android.widget.Toast.makeText(ctx, "Saved. Close and reopen lyrics to see it.", android.widget.Toast.LENGTH_SHORT).show() }.padding(vertical = 12.dp), style = ts(14, FontWeight.SemiBold), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
            }
        }
        if (lines.isEmpty()) Text("No lyrics found for this song. Tap Add lyrics to paste your own.", Modifier.padding(24.dp), style = ts(15, color = Color(0xB3FFFFFF)))
        LazyColumn(Modifier.weight(1f).padding(horizontal = 22.dp), state = st, flingBehavior = hpFling()) {
            itemsIndexed(lines) { i, l ->
                // Apple Music lyrics behaviour: the current line is large and bright, the others shrink and fade with distance; tap a line to seek
                val on = cur < 0 || i == cur
                val la by androidx.compose.animation.core.animateFloatAsState(if (on) 1f else if (kotlin.math.abs(i - cur) <= 2) 0.45f else 0.28f, androidx.compose.animation.core.tween(300), label = "lyA")
                val ls by androidx.compose.animation.core.animateFloatAsState(if (on) 1f else 0.9f, androidx.compose.animation.core.spring(0.8f, 300f), label = "lyS")
                Text(l.text, Modifier.padding(vertical = 12.dp).graphicsLayer { scaleX = ls; scaleY = ls; alpha = la; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f) }.clickable(enabled = l.t >= 0) { pc.seekTo(l.t) }, style = ts(30, FontWeight.ExtraBold, Color.White))
            }
            item { Spacer(Modifier.height(80.dp)) }
        }
    }
}
