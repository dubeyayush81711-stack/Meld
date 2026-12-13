// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.metrolist.music.playback.PlayerConnection
import com.metrolist.music.playback.queues.ListQueue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** One song in a remix, with the slice of it that the mix plays. */
data class MixSong(val id: String, val title: String, val artist: String, val cover: String?, val dur: Int, var inMs: Long, var outMs: Long)

/** A saved remix: its name and its songs, in order. */
data class Mix(val name: String, val songs: List<MixSong>) {
    fun toJson(): String = JSONObject().put("name", name).put("songs", JSONArray().also { a ->
        songs.forEach { s -> a.put(JSONObject().put("id", s.id).put("t", s.title).put("ar", s.artist).put("c", s.cover).put("d", s.dur).put("i", s.inMs).put("o", s.outMs)) }
    }).toString()

    companion object {
        fun fromJson(s: String): Mix? = try {
            val o = JSONObject(s); val a = o.getJSONArray("songs")
            Mix(o.optString("name", "Remix"), (0 until a.length()).map { i ->
                val j = a.getJSONObject(i)
                MixSong(j.getString("id"), j.optString("t"), j.optString("ar"), if (j.isNull("c")) null else j.optString("c"), j.optInt("d"), j.optLong("i"), j.optLong("o"))
            })
        } catch (e: Exception) { null }
    }
}

/** The remix being built right now, shared so a song can be added from any 3-dot menu (Ayush, Dec 12). */
object RemixDraft {
    var songs by mutableStateOf<List<MixSong>>(emptyList())
    var name by mutableStateOf("")

    fun add(t: Track) {
        if (songs.any { it.id == t.id }) return
        songs = songs + MixSong(t.id, t.title, t.artist, t.cover, t.dur, 0L, (t.dur * 1000L).coerceAtMost(45_000L))
    }
}

/** Saved remixes on this phone, so a mix made once can be opened and played again. */
object MixStore {
    private fun listKey() = "remix_names"
    fun names(): List<String> = S.s(listKey(), "").split('\n').filter { it.isNotBlank() }
    fun load(name: String): Mix? = S.s("remix_" + name, "").takeIf { it.isNotBlank() }?.let { Mix.fromJson(it) }
    fun save(m: Mix) {
        S.put("remix_" + m.name, m.toJson())
        val n = names().toMutableList(); if (m.name !in n) n.add(0, m.name)
        S.put(listKey(), n.take(20).joinToString("\n"))
    }
    fun delete(name: String) {
        S.put("remix_" + name, "")
        S.put(listKey(), names().filter { it != name }.joinToString("\n"))
    }
}

/**
 * The loudness strip the hook handles are dragged on.
 *
 * The whole song is fetched once and read by the platform decoder, and only one number per bar is kept, so a four
 * minute song costs a few hundred floats instead of 40 MB of samples. The strip is cached next to the audio, so a
 * second open is instant and a light phone never decodes the same song twice.
 */
object RemixAudio {
    private const val BARS = 180

    private fun cacheFile(ctx: Context, id: String) = File(ctx.cacheDir, "env_$id.txt")

    fun cached(ctx: Context, id: String): FloatArray? = try {
        val f = cacheFile(ctx, id)
        if (!f.exists()) null else f.readText().trim().split(' ').mapNotNull { it.toFloatOrNull() }.toFloatArray().takeIf { it.size > 8 }
    } catch (e: Exception) { null }

    /** The whole song's audio, kept in the cache while a remix is being built. */
    private suspend fun fullAudio(ctx: Context, track: Track): File? = withContext(Dispatchers.IO) {
        val out = File(ctx.cacheDir, "mixfull_${track.id}.audio")
        if (out.exists() && out.length() > 512 * 1024) return@withContext out
        try {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
            val data = com.metrolist.music.utils.InnerTubeXPlayer.playerResponseForPlayback(
                track.id,
                audioQuality = com.metrolist.music.constants.AudioQuality.AUTO,
                connectivityManager = cm,
                contentHints = com.metrolist.innertubex.extraction.ContentHints(isExplicit = false, isUploaded = false),
                allowBoundedRange = false,
            ).getOrNull() ?: return@withContext null
            val req = okhttp3.Request.Builder().get().url(data.streamUrl).apply {
                data.streamHeaders.forEach { (k, v) -> header(k, v) }
            }.build()
            val client = okhttp3.OkHttpClient.Builder().proxy(com.metrolist.innertube.YouTube.proxy).build()
            client.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return@withContext null
                r.body?.byteStream()?.use { i -> out.outputStream().use { o -> i.copyTo(o, 64 * 1024) } }
            }
            if (out.length() < 512 * 1024) { out.delete(); return@withContext null }
            out
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { try { out.delete() } catch (_: Exception) { }; null }
    }

    /** Bars for the whole song, 0..1. Null when the audio could not be read. */
    suspend fun envelope(ctx: Context, track: Track, onStatus: (String) -> Unit = {}): FloatArray? = withContext(Dispatchers.IO) {
        cached(ctx, track.id)?.let { return@withContext it }
        onStatus("Reading the song...")
        val file = fullAudio(ctx, track) ?: return@withContext null
        onStatus("Drawing the wave...")
        val bars = decodeBars(file, BARS) ?: return@withContext null
        try { cacheFile(ctx, track.id).writeText(bars.joinToString(" ") { (it * 1000).toInt().toString() }) } catch (e: Exception) { }
        bars
    }

    /** Streams the file through the decoder and keeps only the loudness of each bar. */
    private fun decodeBars(file: File, bars: Int): FloatArray? {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(file.absolutePath)
            var track = -1; var format: MediaFormat? = null
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) { track = i; format = f; break }
            }
            if (track < 0 || format == null) return null
            ex.selectTrack(track)
            val rate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) format.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 44100
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L
            val total = if (durationUs > 0) (durationUs * rate / 1_000_000L) else rate * 240L
            val sum = DoubleArray(bars); val cnt = LongArray(bars)
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec.configure(format, null, null, 0)
            codec.start()
            val info = MediaCodec.BufferInfo()
            var eos = false; var done = 0L
            while (!eos) {
                val inIdx = codec.dequeueInputBuffer(10_000)
                if (inIdx >= 0) {
                    val buf = codec.getInputBuffer(inIdx)!!
                    val n = ex.readSampleData(buf, 0)
                    if (n < 0) codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    else { codec.queueInputBuffer(inIdx, 0, n, ex.sampleTime, 0); ex.advance() }
                }
                var outIdx = codec.dequeueOutputBuffer(info, 10_000)
                while (outIdx >= 0) {
                    val b: ByteBuffer = codec.getOutputBuffer(outIdx)!!
                    b.order(ByteOrder.LITTLE_ENDIAN)
                    val shorts = info.size / 2
                    var i = 0
                    while (i < shorts) {
                        val idx = ((done * bars) / total).toInt().coerceIn(0, bars - 1)
                        val v = b.getShort(i * 2) / 32768f
                        sum[idx] += (v * v).toDouble(); cnt[idx]++; done++; i++
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) eos = true
                    if (done > total) { eos = true; break }
                    outIdx = codec.dequeueOutputBuffer(info, 0)
                }
            }
            if (done < rate) return null
            val out = FloatArray(bars) { i -> if (cnt[i] == 0L) 0f else Math.sqrt(sum[i] / cnt[i]).toFloat() }
            val peak = out.maxOrNull() ?: 0f
            if (peak <= 0.0001f) return null
            // scale so the strip fills the row whatever the song's own level is
            return FloatArray(bars) { (out[it] / peak).coerceIn(0f, 1f) }
        } catch (e: Exception) { return null
        } finally {
            try { codec?.stop() } catch (e: Exception) { }
            try { codec?.release() } catch (e: Exception) { }
            try { ex.release() } catch (e: Exception) { }
        }
    }
}

/**
 * The remix editor (Ayush, Dec 12: his brother's wedding, no waiting on anyone else).
 *
 * Add songs, set each one's slice by hand on its wave (or let Wavy find the hook), then play: the mix plays those
 * slices back to back with the player's own crossfade, so there is no gap, no click and no rebuild between songs.
 * A mix can be saved on the phone and opened again, and exported as one WAV to share.
 */
@Composable
fun RemixScreen(pc: PlayerConnection?, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var songs by RemixDraft::songs
    var name by RemixDraft::name
    LaunchedEffect(Unit) { if (name.isBlank()) name = "Remix " + java.text.SimpleDateFormat("d MMM", java.util.Locale.US).format(java.util.Date()) }
    var busy by remember { mutableStateOf("") }
    var picker by remember { mutableStateOf<List<Pair<Long, String>>?>(null) }
    var saved by remember { mutableStateOf(MixStore.names()) }
    var openWave by remember { mutableStateOf<String?>(null) }

    fun toMix() = Mix(name, songs)
    fun play() {
        if (songs.isEmpty() || pc == null) return
        val tracks = songs.map { Track(it.id, it.title, it.artist, it.cover, it.dur, null, null) }
        val infos = songs.associate { it.id to DjMix.Info(0.0, 0f, it.inMs, it.outMs) }
        pc.playQueue(ListQueue("Remix", DjMix.setQueue("Remix", tracks, infos), 0))
    }

    SPage("Remix", onBack) {
        Column(Modifier.fillMaxWidth().widthIn(max = 900.dp).align(Alignment.CenterHorizontally).padding(horizontal = 16.dp)) {
            // ---- the mix: its name, and the three things you do with it ----
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.foundation.text.BasicTextField(name, { name = it.take(40) }, Modifier.weight(1f).glass(RoundedCornerShape(12.dp), 0.8f).padding(horizontal = 12.dp, vertical = 10.dp), singleLine = true, textStyle = ts(15), cursorBrush = androidx.compose.ui.graphics.SolidColor(W.Pink))
                Text("Save", Modifier.clip(RoundedCornerShape(50)).background(W.Pink).clickable(enabled = songs.isNotEmpty()) { MixStore.save(toMix()); saved = MixStore.names(); android.widget.Toast.makeText(ctx, "Saved", android.widget.Toast.LENGTH_SHORT).show() }.padding(horizontal = 16.dp, vertical = 10.dp), style = ts(14, FontWeight.SemiBold))
            }
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Add songs", Modifier.clip(RoundedCornerShape(50)).background(W.Pink).clickable {
                    scope.launch {
                        picker = withContext(Dispatchers.IO) {
                            try {
                                val arr = Api.get("playlists?select=id,name,created_at,playlist_tracks(count)&order=created_at.desc&limit=40") as? JSONArray ?: return@withContext emptyList()
                                val seen = HashSet<String>()
                                (0 until arr.length()).mapNotNull { i ->
                                    val o = arr.getJSONObject(i)
                                    val n = o.optString("name").ifBlank { "Untitled" }
                                    if (!seen.add(n.lowercase())) null
                                    else Triple(o.optLong("id"), n, o.optJSONArray("playlist_tracks")?.optJSONObject(0)?.optInt("count", 0) ?: 0)
                                }
                            } catch (e: Exception) { emptyList() }
                        }
                    }
                }.padding(horizontal = 18.dp, vertical = 10.dp), style = ts(14, FontWeight.SemiBold))
                Text("Play mix", Modifier.clip(RoundedCornerShape(50)).glass(RoundedCornerShape(50), 0.8f).clickable(enabled = songs.isNotEmpty()) { play() }.padding(horizontal = 18.dp, vertical = 10.dp), style = ts(14, FontWeight.Medium))
                if (songs.isNotEmpty()) Text("Export", Modifier.clip(RoundedCornerShape(50)).glass(RoundedCornerShape(50), 0.8f).onGloballyPositioned { l ->
                    // CI only: publish the button's own centre so the demo can tap the real control instead of guessing a spot
                    if (android.provider.Settings.Global.getString(ctx.contentResolver, "wavy_ci_demo") == "1") {
                        val b = l.boundsInWindow()
                        android.util.Log.i("WavyRemix", "export center=" + (b.left + b.width / 2).toInt() + "," + (b.top + b.height / 2).toInt())
                    }
                }.clickable {
                    busy = "Rendering the remix..."
                    scope.launch {
                        val tracks = songs.map { Track(it.id, it.title, it.artist, it.cover, it.dur, null, null) }
                        val infos = songs.associate { it.id to DjMix.Info(0.0, 0f, it.inMs, it.outMs) }
                        val f = DjMix.renderRemix(ctx, tracks, infos) { i, n -> busy = "Rendering $i/$n" }
                        busy = ""
                        if (f != null) { DjMix.note(f); DjMix.share(ctx, f) } else android.widget.Toast.makeText(ctx, "Could not render the remix.", android.widget.Toast.LENGTH_LONG).show()
                    }
                }.padding(horizontal = 18.dp, vertical = 10.dp), style = ts(14, FontWeight.Medium))
                Spacer(Modifier.weight(1f))
                if (songs.isNotEmpty()) Text(songs.size.toString() + " song" + (if (songs.size == 1) "" else "s"), style = ts(12, color = Color(0xFFB9B2C4)))
            }
            if (busy.isNotBlank()) Text(busy, Modifier.padding(top = 10.dp), style = ts(13, color = W.Pink))

            // ---- the hook editor: one song at a time, with room for the wave and its two handles ----
            val sel = songs.firstOrNull { it.id == openWave } ?: songs.firstOrNull()
            if (sel != null) {
                Column(Modifier.fillMaxWidth().padding(top = 14.dp).clip(RoundedCornerShape(18.dp)).background(Color(0x14FFFFFF)).padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(46.dp).clip(RoundedCornerShape(10.dp)).background(Color(0x1FFFFFFF)), contentAlignment = Alignment.Center) {
                            Text("\u266A", style = ts(20, FontWeight.Bold, Color(0x66FFFFFF)))
                        }
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(sel.title, style = ts(16, FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(sel.artist, style = ts(12, color = Color(0xFFB9B2C4)), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text(mmss(sel.inMs / 1000) + " - " + mmss(sel.outMs / 1000), Modifier.clip(RoundedCornerShape(50)).background(Color(0x22FF4FA3)).padding(horizontal = 12.dp, vertical = 6.dp), style = ts(12, FontWeight.SemiBold, W.Pink))
                    }
                    // the wave, tall enough to drag a handle with a thumb
                    WaveStrip(ctx, sel, open = true, height = 116.dp) { v -> songs = songs.map { if (it.id == sel.id) v else it } }
                    Text("Drag either white line to set where the mix comes in and goes out.", Modifier.padding(top = 2.dp), style = ts(11, color = Color(0xFF8E8698)))
                    Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Auto hook", Modifier.clip(RoundedCornerShape(50)).background(Color(0x2BFFFFFF)).clickable {
                            scope.launch {
                                busy = "Finding the hook of " + sel.title + "..."
                                val info = DjMix.analyzeTrack(ctx, Track(sel.id, sel.title, sel.artist, sel.cover, sel.dur, null, null))
                                busy = ""
                                if (info != null) songs = songs.map { if (it.id == sel.id) it.copy(inMs = info.hookStartMs, outMs = info.hookEndMs) else it }
                                else android.widget.Toast.makeText(ctx, "Could not analyse this song.", android.widget.Toast.LENGTH_SHORT).show()
                            }
                        }.padding(horizontal = 14.dp, vertical = 8.dp), style = ts(12, FontWeight.Medium))
                        Text("Preview", Modifier.clip(RoundedCornerShape(50)).background(Color(0x2BFFFFFF)).clickable {
                            if (pc != null) pc.playQueue(ListQueue("Remix preview", DjMix.setQueue("Remix preview", listOf(Track(sel.id, sel.title, sel.artist, sel.cover, sel.dur, null, null)), mapOf(sel.id to DjMix.Info(0.0, 0f, sel.inMs, sel.outMs))), 0))
                        }.padding(horizontal = 14.dp, vertical = 8.dp), style = ts(12, FontWeight.Medium))
                        Text("Remove", Modifier.clip(RoundedCornerShape(50)).background(Color(0x14FFFFFF)).clickable { songs = songs.filter { it.id != sel.id }; openWave = null }.padding(horizontal = 14.dp, vertical = 8.dp), style = ts(12, color = Color(0xFFB9B2C4)))
                    }
                }
            }

            // ---- the mix, one compact row per song: tap a row to edit its hook above ----
            if (songs.isEmpty()) {
                Text("No songs yet. Tap Add songs, then set each song's hook on its wave.", Modifier.padding(top = 20.dp), style = ts(13, color = Color(0xFFB9B2C4)))
            } else {
                Text("In the mix", Modifier.padding(top = 18.dp, bottom = 4.dp), style = ts(13, FontWeight.Bold, Color(0xFFB9B2C4)))
                Column(Modifier.fillMaxWidth()) {
                    songs.forEachIndexed { i, s ->
                        val on = s.id == (sel?.id ?: "")
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(12.dp)).background(if (on) Color(0x1FFF4FA3) else Color(0x0DFFFFFF)).clickable { openWave = s.id }.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text((i + 1).toString(), Modifier.width(22.dp), style = ts(12, FontWeight.Bold, if (on) W.Pink else Color(0xFF8E8698)))
                            Column(Modifier.weight(1f)) {
                                Text(s.title, style = ts(14, FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(s.artist, style = ts(11, color = Color(0xFFB9B2C4)), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text(mmss(s.inMs / 1000) + "-" + mmss(s.outMs / 1000), style = ts(11, color = if (on) W.Pink else Color(0xFFB9B2C4)))
                        }
                    }
                }
            }

            // ---- saved mixes: open one again, or delete it ----
            if (saved.isNotEmpty()) {
                Text("Saved remixes", Modifier.padding(top = 20.dp, bottom = 4.dp), style = ts(13, FontWeight.Bold, Color(0xFFB9B2C4)))
                saved.take(6).forEach { n ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { MixStore.load(n)?.let { m -> name = m.name; songs = m.songs } }.padding(vertical = 9.dp, horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(n, Modifier.weight(1f), style = ts(14))
                        Text("Open", style = ts(12, FontWeight.Medium, W.Pink))
                        Text("Delete", Modifier.padding(start = 14.dp).clickable { MixStore.delete(n); saved = MixStore.names() }, style = ts(12, color = Color(0xFFB9B2C4)))
                    }
                }
            }
        }

        // pick a playlist and add its songs: one row per playlist, with how many songs it holds
        picker?.let { list ->
            androidx.compose.ui.window.Dialog(onDismissRequest = { picker = null }) {
                Column(Modifier.fillMaxWidth().widthIn(max = 520.dp).glassSolid(RoundedCornerShape(22.dp)).padding(18.dp)) {
                    Text("Add songs from", style = ts(18, FontWeight.Bold))
                    Text("A playlist's songs come into the mix, in their own order.", Modifier.padding(top = 2.dp, bottom = 10.dp), style = ts(12, color = Color(0xFFB9B2C4)))
                    Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                        list.take(20).forEach { (id, n, c) ->
                            Row(Modifier.fillMaxWidth().clickable {
                                picker = null
                                scope.launch {
                                    busy = "Adding songs..."
                                    val tracks = try { withContext(Dispatchers.IO) { loadPlaylistTracks(id) } } catch (e: Exception) { emptyList() }
                                    val add = tracks.filter { t -> songs.none { it.id == t.id } }.map { t -> MixSong(t.id, t.title, t.artist, t.cover, t.dur, 0L, (t.dur * 1000L).coerceAtMost(45_000L)) }
                                    songs = songs + add
                                    busy = ""
                                }
                            }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(n, Modifier.weight(1f), style = ts(15), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(c.toString() + " songs", style = ts(12, color = Color(0xFFB9B2C4)))
                            }
                        }
                        if (list.isEmpty()) Text("No playlists yet. Make one in Library, then come back.", style = ts(13, color = Color(0xFFB9B2C4)))
                    }
                    Text("Close", Modifier.padding(top = 12.dp).clip(RoundedCornerShape(50)).background(Color(0x22FFFFFF)).clickable { picker = null }.padding(horizontal = 18.dp, vertical = 9.dp), style = ts(14, FontWeight.Medium))
                }
            }
        }
    }
}

/** The song's loudness strip with two handles: drag either one to set where the mix comes in and goes out. */
@Composable
private fun WaveStrip(ctx: Context, s: MixSong, open: Boolean, height: androidx.compose.ui.unit.Dp = 56.dp, onChange: (MixSong) -> Unit) {
    var bars by remember(s.id) { mutableStateOf(RemixAudio.cached(ctx, s.id)) }
    var loading by remember(s.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val totalMs = (s.dur * 1000L).coerceAtLeast(1L)
    LaunchedEffect(s.id) {
        if (bars == null && !loading) {
            loading = true
            bars = RemixAudio.envelope(ctx, Track(s.id, s.title, s.artist, s.cover, s.dur, null, null))
            loading = false
        }
    }
    val b = bars
    Box(Modifier.fillMaxWidth().height(height).padding(top = 6.dp)) {
        if (b == null) {
            Text(if (loading) "Reading the wave..." else "No wave for this song - set the hook with Auto.", Modifier.align(Alignment.CenterStart), style = ts(11, color = Color(0xFF8E8698)))
        } else {
            val inF = (s.inMs.toFloat() / totalMs).coerceIn(0f, 1f)
            val outF = (s.outMs.toFloat() / totalMs).coerceIn(0f, 1f)
            Canvas(Modifier.fillMaxSize().pointerInput(s.id, b.size, totalMs) {
                fun setAt(x: Float, w: Float) {
                    val f = (x / w).coerceIn(0f, 1f)
                    val ms = (f * totalMs).toLong()
                    val dIn = kotlin.math.abs(f - (s.inMs.toFloat() / totalMs))
                    val dOut = kotlin.math.abs(f - (s.outMs.toFloat() / totalMs))
                    onChange(if (dIn <= dOut) s.copy(inMs = ms.coerceAtMost(s.outMs - 3000).coerceAtLeast(0)) else s.copy(outMs = ms.coerceAtLeast(s.inMs + 3000).coerceAtMost(totalMs)))
                }
                detectDragGestures(onDragStart = { setAt(it.x, size.width.toFloat()) }, onDrag = { c, _ -> setAt(c.position.x, size.width.toFloat()) })
            }) {
                val w = size.width; val h = size.height
                val step = w / b.size
                b.forEachIndexed { i, v ->
                    val bh = (v * h * 0.9f).coerceAtLeast(1f)
                    val inside = i.toFloat() / b.size >= inF && i.toFloat() / b.size <= outF
                    drawRect(if (inside) W.Pink else Color(0x33FFFFFF), topLeft = Offset(i * step, (h - bh) / 2f), size = androidx.compose.ui.geometry.Size(step * 0.7f, bh))
                }
                drawRect(Color.White, topLeft = Offset(inF * w - 1.5f, 0f), size = androidx.compose.ui.geometry.Size(3f, h))
                drawRect(Color.White, topLeft = Offset(outF * w - 1.5f, 0f), size = androidx.compose.ui.geometry.Size(3f, h))
            }
        }
    }
}

private fun mmss(sec: Long): String = if (sec <= 0) "0:00" else "%d:%02d".format(sec / 60, sec % 60)
