// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

/** Wavy Wrapped: opt-in listening log kept in the user's own account (play_events, readable and deletable only by them). */
object WrappedLog {
    @Volatile private var warned = false
    fun on(): Boolean = S.b("wrapped_on", false) && !S.b("private_listening")
    suspend fun log(id: String, title: String, artist: String, artistId: String?, durSec: Int) {
        if (!on() || Api.uid.isEmpty()) return
        // A refused insert used to vanish here, so the listening log could stay empty for weeks without a trace
        // (19 Dec: every insert was denied 42501 because the table's grant was missing). The first failure now says so.
        try {
            Api.post("play_events", JSONObject().put("track_id", id).put("title", title.take(200)).put("artist", artist.take(200)).put("artist_id", artistId ?: JSONObject.NULL).put("dur_s", durSec.coerceIn(0, 7200)))
        } catch (e: Exception) {
            if (!warned) { warned = true; com.wavy.music.wavy.WavyLog.w("WavyWrapped", "play_events refused: " + (e.message ?: e.javaClass.simpleName)) }
        }
    }
}

private class Ev(val ts: Long, val id: String, val title: String, val artist: String, val dur: Int)

private fun parseTs(s: String): Long = try { java.time.OffsetDateTime.parse(s).toInstant().toEpochMilli() } catch (_: Exception) { 0L }

@Composable
fun WrappedScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var on by remember { mutableStateOf(S.b("wrapped_on", false)) }
    var events by remember { mutableStateOf<List<Ev>?>(null) }
    var period by remember { mutableStateOf("Year") }
    var confirmDelete by remember { mutableStateOf(false) }
    val year = remember { Calendar.getInstance().get(Calendar.YEAR) }
    suspend fun load() {
        try {
            val a = Api.get("play_events?select=ts,track_id,title,artist,dur_s&order=ts.desc&limit=10000") as? JSONArray ?: JSONArray()
            events = (0 until a.length()).map { val o = a.getJSONObject(it); Ev(parseTs(o.optString("ts")), o.optString("track_id"), o.optString("title"), o.optString("artist"), o.optInt("dur_s")) }
        } catch (_: Exception) { events = emptyList() }
    }
    LaunchedEffect(on) { if (on) load() }
    SPage("Wavy Wrapped", onBack) {
        if (!on) {
            Text("Your year in music", Modifier.padding(20.dp, 16.dp, 20.dp, 6.dp), style = ts(24, FontWeight.Bold))
            Text("Turn this on and Wavy keeps a private log of what you play: the song, the artist and how long it is. At the end of the year you get your top songs, top artists and minutes as a story card you can share.", Modifier.padding(horizontal = 20.dp), style = ts(14, color = Color(0xFFCFC8D9)))
            Text("Only you can read this log. It lives in your own Wavy account, is never shared or sold, and you can turn it off or delete all of it here at any time. Only plays from today on are counted.", Modifier.padding(20.dp, 12.dp), style = ts(13, color = W.Dim))
            Text("Turn on and start saving", Modifier.padding(20.dp, 10.dp).fillMaxWidth().clip(RoundedCornerShape(50)).background(W.Pink).clickable { S.put("wrapped_on", true); on = true }.padding(vertical = 15.dp), style = ts(16, FontWeight.SemiBold), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            return@SPage
        }
        val all = events
        Row(Modifier.padding(16.dp, 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Week", "Month", "Year").forEach { p -> Text(p, Modifier.clip(RoundedCornerShape(50)).then(if (p == period) Modifier.background(W.Pink) else Modifier.glass(RoundedCornerShape(50))).clickable { period = p }.padding(horizontal = 18.dp, vertical = 8.dp), style = ts(14, FontWeight.Medium)) }
        }
        if (all == null) { Text("Loading...", Modifier.padding(20.dp), style = ts(14, color = W.Dim)); return@SPage }
        val cutoff = System.currentTimeMillis() - when (period) { "Week" -> 7L; "Month" -> 30L; else -> 365L } * 86_400_000L
        val ev = all.filter { it.ts >= cutoff }
        if (ev.isEmpty()) {
            Text("Nothing here yet. Songs you play from now on show up in this list.", Modifier.padding(20.dp), style = ts(14, color = W.Dim))
        } else {
            val mins = ev.sumOf { it.dur } / 60
            val topSongs = ev.groupBy { it.id }.values.sortedByDescending { it.size }.take(5).map { Triple(it[0].title, it[0].artist, it.size) }
            val ap = HashMap<String, Int>(); ev.forEach { e -> val a = e.artist.split(",", "&").firstOrNull()?.trim().orEmpty(); if (a.isNotEmpty()) ap[a] = (ap[a] ?: 0) + 1 }
            val topArtists = ap.entries.sortedByDescending { it.value }.take(5)
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                WBox("Plays", ev.size.toString(), Modifier.weight(1f)); WBox("Minutes", mins.toString(), Modifier.weight(1f)); WBox("Songs", ev.map { it.id }.toSet().size.toString(), Modifier.weight(1f))
            }
            Text("Top artists", Modifier.padding(20.dp, 22.dp, 20.dp, 6.dp), style = ts(20, FontWeight.Bold))
            topArtists.forEachIndexed { i, e -> WLine(i + 1, e.key, "${e.value} plays") }
            Text("Top songs", Modifier.padding(20.dp, 22.dp, 20.dp, 6.dp), style = ts(20, FontWeight.Bold))
            topSongs.forEachIndexed { i, t -> WLine(i + 1, t.first, t.second + "  ·  " + t.third + " plays") }
            Text("Share my story", Modifier.padding(20.dp, 24.dp, 20.dp, 0.dp).fillMaxWidth().clip(RoundedCornerShape(50)).background(W.Pink).clickable {
                try {
                    val bmp = wrappedBitmap(period, year, ev.size, mins.toLong(), topArtists.map { it.key }, topSongs.map { it.first })
                    val f = java.io.File(ctx.cacheDir, "wavy-wrapped.png"); f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    val uri = androidx.core.content.FileProvider.getUriForFile(ctx, "${ctx.packageName}.FileProvider", f)
                    ctx.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).setType("image/png").putExtra(android.content.Intent.EXTRA_STREAM, uri).addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share your Wrapped"))
                } catch (e: Exception) { android.widget.Toast.makeText(ctx, "Could not share the card", android.widget.Toast.LENGTH_SHORT).show() }
            }.padding(vertical = 15.dp), style = ts(16, FontWeight.SemiBold), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
        Text("Minutes add up the length of every song you played, so it is approximate.", Modifier.padding(20.dp, 14.dp, 20.dp, 0.dp), style = ts(12, color = W.Dim))
        Text("Stop saving my listening", Modifier.padding(20.dp, 18.dp, 20.dp, 0.dp).clickable { S.put("wrapped_on", false); on = false }.padding(vertical = 6.dp), style = ts(14, FontWeight.Medium, W.Pink))
        Text(if (confirmDelete) "Tap again to delete everything" else "Delete all my saved listening", Modifier.padding(20.dp, 4.dp, 20.dp, 30.dp).clickable {
            if (!confirmDelete) confirmDelete = true else scope.launch { try { Api.delete("play_events?user_id=eq." + Api.uid); events = emptyList(); confirmDelete = false; android.widget.Toast.makeText(ctx, "Deleted", android.widget.Toast.LENGTH_SHORT).show() } catch (_: Exception) { android.widget.Toast.makeText(ctx, "Could not delete. Check your connection.", android.widget.Toast.LENGTH_SHORT).show() } }
        }.padding(vertical = 6.dp), style = ts(14, FontWeight.Medium, Color(0xFFFF6B8A)))
    }
}

@Composable private fun WBox(label: String, value: String, m: Modifier) = Column(m.glass(RoundedCornerShape(16.dp), 0.8f).padding(14.dp)) { Text(value, style = ts(24, FontWeight.Bold)); Text(label, style = ts(12, color = W.Dim)) }
@Composable private fun WLine(n: Int, a: String, b: String) = Row(Modifier.padding(horizontal = 20.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(n.toString(), Modifier.width(28.dp), style = ts(16, FontWeight.Bold, W.Pink)); Column { Text(a, style = ts(15, FontWeight.SemiBold), maxLines = 1); Text(b, style = ts(12, color = W.Dim), maxLines = 1) } }

/** 1080x1920 story card drawn directly: black, pink glow, big numbers, top artists and songs. */
private fun wrappedBitmap(period: String, year: Int, plays: Int, mins: Long, artists: List<String>, songs: List<String>): Bitmap {
    val w = 1080; val h = 1920; val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(bmp)
    c.drawColor(android.graphics.Color.BLACK)
    val glow = Paint().apply { shader = android.graphics.RadialGradient(w * 0.5f, 380f, 900f, intArrayOf(0x88FF2D78.toInt(), 0x00000000), null, Shader.TileMode.CLAMP) }
    c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), glow)
    fun p(sz: Float, bold: Boolean, col: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = sz; color = col; typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL) }
    c.drawText("wavy", 80f, 150f, p(64f, true, android.graphics.Color.WHITE))
    c.drawText("Wrapped " + (if (period == "Year") year.toString() else "this " + period.lowercase()), 80f, 300f, p(92f, true, 0xFFFF2D78.toInt()))
    c.drawText(mins.toString(), 80f, 560f, p(220f, true, android.graphics.Color.WHITE)); c.drawText("minutes listened", 80f, 630f, p(56f, false, 0xFFCFC8D9.toInt()))
    c.drawText("$plays plays", 80f, 720f, p(56f, true, android.graphics.Color.WHITE))
    c.drawText("Top artists", 80f, 900f, p(60f, true, 0xFFFF2D78.toInt()))
    artists.take(5).forEachIndexed { i, a -> c.drawText("${i + 1}  " + a.take(24), 80f, 990f + i * 84f, p(56f, false, android.graphics.Color.WHITE)) }
    c.drawText("Top songs", 80f, 1480f, p(60f, true, 0xFFFF2D78.toInt()))
    songs.take(5).forEachIndexed { i, s -> c.drawText("${i + 1}  " + s.take(26), 80f, 1570f + i * 70f, p(48f, false, android.graphics.Color.WHITE)) }
    return bmp
}
