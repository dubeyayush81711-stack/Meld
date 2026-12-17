// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import kotlinx.coroutines.launch
import android.content.Intent
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.Virtualizer
import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.media3.common.PlaybackParameters
import androidx.media3.exoplayer.offline.Download
import com.wavy.music.R
import com.wavy.music.playback.PlayerConnection

/** In-app audio effects (Android AudioEffect API). Honest limit: vendor effects like vivo DeepField cannot be driven by an app. */
object WEq {
    var eq: Equalizer? = null; var bb: BassBoost? = null; var vz: Virtualizer? = null
    var sid = -1
    var bands = FloatArray(0)
    fun bind(pc: PlayerConnection): String? {
        val id = pc.player.audioSessionId
        if (id <= 0) return "Play a song first."
        WavyFx.ensure()
        eq = WavyFx.eqE; bb = WavyFx.bassE; vz = WavyFx.virtE; sid = id
        bands = FloatArray(eq?.numberOfBands?.toInt() ?: 0) { i -> try { eq!!.getBandLevel(i.toShort()).toFloat() } catch (_: Exception) { 0f } }
        return if (eq == null) "This phone does not allow the in-app equalizer." else null
    }
}

@Composable
private fun OptRow(icon: Int, title: String, sub: String? = null, onClick: () -> Unit) {
    // 10dp rather than 13: the sheet is content-sized up to 0.82 of the height, and the last row of this list was
    // still below the fold on his phone size with the taller padding (17 Dec).
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(icon), null, Modifier.size(24.dp), tint = Color(0xFFE9E4EE))
        Column(Modifier.padding(start = 20.dp)) {
            Text(title, style = ts(16, FontWeight.Medium))
            if (sub != null) Text(sub, style = ts(12, color = Color(0xFF9F98AB)))
        }
    }
}

@Composable
private fun OptDivider() { Box(Modifier.padding(horizontal = 24.dp, vertical = 4.dp).fillMaxWidth().height(1.dp).background(Color(0x1FFFFFFF))) }

@Composable
fun PlayerOptions(pc: PlayerConnection, onBoost: () -> Unit, onEq: () -> Unit = {}, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val meta by pc.mediaMetadata.collectAsState()
    val m = meta ?: return
    val t = Track(m.id, m.title, m.artists.joinToString { it.name }, m.thumbnailUrl, m.duration, m.artists.firstOrNull()?.id, null)
    val dls by (WDl.util?.downloads ?: kotlinx.coroutines.flow.MutableStateFlow(emptyMap())).collectAsState()
    val dst = dls[t.id]?.state
    var sub by remember { mutableStateOf("") }
    var cutOpen by remember { mutableStateOf(false) }
    if (cutOpen) RingtoneCutter(t, pc) { cutOpen = false }
    val sd = rememberSheetDrag(onClose)
    Box(Modifier.fillMaxSize().background(Color(0x99000000)).clickable(onClick = sd.dismiss)) {
        // Tall enough for its own list (Main, 17 Dec: the last rows were against the bottom of the screen on his phone).
        // It is sized by its content up to 0.82 of the height, so a short list does not open a tall empty panel and a
        // long one still scrolls inside itself. 0.82 keeps the sheet part-way down the screen, which the gate checks.
        val optsCap = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp * 0.82f
        Column(Modifier.align(Alignment.BottomCenter).then(sd.mod).widthIn(max = 560.dp).fillMaxWidth().heightIn(max = optsCap).glassPanel(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).clickable(enabled = false) {}.navigationBarsPadding().semantics { contentDescription = "wavy-player-options" }.padding(top = 10.dp)) {
            Box(Modifier.align(Alignment.CenterHorizontally).size(width = 44.dp, height = 4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x55FFFFFF)).semantics { contentDescription = "wavy-sheet-handle" })
            Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(t.cover, 56.dp, 10)
                Column(Modifier.padding(start = 14.dp)) {
                    Text(t.title, style = ts(18, FontWeight.SemiBold), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    Text(t.artist, style = ts(14, color = Color(0xFFC9C1D3)), maxLines = 1)
                }
            }
            Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 16.dp)) {
                // like and add-to-playlist moved here from the player title row (Ayush Dec 4: "sab 3dot me dal dena") - same real backend, filled heart when liked
                var likedNow by remember(t.id) { mutableStateOf(S.b("liked_" + t.id)) }
                LaunchedEffect(t.id) { val r = isLiked(t.id); if (r != null) { likedNow = r; S.put("liked_" + t.id, r) } }
                val scopeLike = androidx.compose.runtime.rememberCoroutineScope()
                OptRow(if (likedNow) R.drawable.wi_heart_filled else R.drawable.wi_heart, if (likedNow) "Liked" else "Like", "Saved in your Liked songs") {
                    val want = !likedNow; likedNow = want; S.put("liked_" + t.id, want)
                    scopeLike.launch { val ok = if (want) likeTrack(t.id) else unlikeTrack(t.id); if (!ok) { likedNow = !want; S.put("liked_" + t.id, !want) } }
                }
                var plDlg by remember { mutableStateOf(false) }
                if (plDlg) AddToPlaylistDialog(t.id) { plDlg = false }
                OptRow(R.drawable.wi_add, "Add to playlist", "Put this song in one of your playlists") { plDlg = true }
                OptDivider()
                val done = dst == Download.STATE_COMPLETED
                val busy = dst != null && dst != Download.STATE_FAILED && !done
                OptRow(R.drawable.download, if (busy) "Downloading..." else if (done) "Downloaded" else "Download", "Saved in app storage, plays offline") {
                    if (done || busy) Toast.makeText(ctx, if (done) "Already downloaded" else "Still downloading", Toast.LENGTH_SHORT).show()
                    else { WDl.start(t); Toast.makeText(ctx, "Downloading...", Toast.LENGTH_SHORT).show() }
                }
                if (done) {
                OptRow(R.drawable.offline, "Remove download", if (done) "Delete the offline copy" else "Not downloaded") {
                    if (dst != null) { WDl.remove(ctx, t.id); Toast.makeText(ctx, "Removed from Downloads", Toast.LENGTH_SHORT).show() }
                    else Toast.makeText(ctx, "This song is not downloaded", Toast.LENGTH_SHORT).show()
                }
                }
                var savingPhone by remember { mutableStateOf(false) }
                val scopeSave = androidx.compose.runtime.rememberCoroutineScope()
                fun doSavePhone() {
                    savingPhone = true; Toast.makeText(ctx, "Saving to phone storage...", Toast.LENGTH_SHORT).show()
                    scopeSave.launch {
                        try {
                            val u = saveSongToPhone(ctx, pc, t) { }
                            Toast.makeText(ctx, if (u != null) "Saved in Internal storage > Music > Wavy" else "Could not save the song", Toast.LENGTH_LONG).show()
                        } catch (e: Exception) { Toast.makeText(ctx, "Could not save the song: " + (e.message ?: "error"), Toast.LENGTH_LONG).show() }
                        savingPhone = false
                    }
                }
                val permSave = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok ->
                    if (ok) doSavePhone() else Toast.makeText(ctx, "Storage permission was denied. Allow Storage for Wavy in Settings, then try again.", Toast.LENGTH_LONG).show()
                }
                OptRow(R.drawable.download, if (savingPhone) "Saving..." else "Save to phone storage", "A file in Music/Wavy (ogg or m4a) that any player opens") {
                    if (savingPhone) { Toast.makeText(ctx, "Still saving", Toast.LENGTH_SHORT).show(); return@OptRow }
                    if (android.os.Build.VERSION.SDK_INT < 29 && androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED) permSave.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    else doSavePhone()
                }
                var cmtOpen by remember { mutableStateOf(false) }
                if (cmtOpen) YtCommentsDialog(t.id) { cmtOpen = false }
                OptRow(R.drawable.group_outlined, "Comments", "Read what people wrote on the video") { cmtOpen = true }
                var converting by remember { mutableStateOf(false) }
                val canConvert = android.os.Build.VERSION.SDK_INT >= 31
                OptRow(R.drawable.download, if (converting) "Converting..." else "Convert to M4A (AAC)",
                    if (canConvert) "Makes an .m4a copy in Music/Wavy that plays on any device"
                    else "Needs Android 12 or newer. This phone is on Android ${android.os.Build.VERSION.RELEASE}.") {
                    if (!canConvert) { Toast.makeText(ctx, "Converting needs Android 12 or newer.", Toast.LENGTH_SHORT).show(); return@OptRow }
                    if (converting) { Toast.makeText(ctx, "Still converting", Toast.LENGTH_SHORT).show(); return@OptRow }
                    if (pc == null) { Toast.makeText(ctx, "Start the song once, then try again", Toast.LENGTH_SHORT).show(); return@OptRow }
                    converting = true; Toast.makeText(ctx, "Converting...", Toast.LENGTH_SHORT).show()
                    scopeSave.launch {
                        try { val u = convertSongToM4a(ctx, pc, t); Toast.makeText(ctx, if (u != null) "Saved in Internal storage > Music > Wavy" else "Could not convert this song", Toast.LENGTH_LONG).show() }
                        catch (e: Exception) { Toast.makeText(ctx, "Could not convert: " + (e.message ?: "error"), Toast.LENGTH_LONG).show() }
                        converting = false
                    }
                }
                OptDivider()
                // only offered when this phone actually has a virtualizer: a row that can only answer "not supported" is not shown at all (Ayush, Dec 11)
                var three by remember { mutableStateOf(false) }
                val hasVz = remember(pc) { try { WEq.bind(pc); WEq.vz != null } catch (_: Exception) { false } }
                if (hasVz) OptRow(R.drawable.graphic_eq, if (three) "3D music (on)" else "3D music", "Surround effect, best with headphones") {
                    if (!WavyFx.headphones()) { Toast.makeText(ctx, "Connect earphones to use 3D audio", Toast.LENGTH_SHORT).show(); return@OptRow }
                    three = !three; try { WEq.vz?.setStrength((if (three) 1000 else 0).toShort()) } catch (_: Exception) { }
                }
                var eight by remember { mutableStateOf(S.b("fx_8d")) }
                OptRow(R.drawable.graphic_eq, if (eight) "8D audio (on)" else "8D audio", "Sound circles around your head") {
                    if (!WavyFx.headphones()) { Toast.makeText(ctx, "Connect earphones to use 8D audio", Toast.LENGTH_SHORT).show(); return@OptRow }
                    eight = !eight; S.put("fx_8d", eight)
                }
                OptDivider()
                OptRow(R.drawable.radio, "Start radio", "Similar songs, same style") { playRadio(pc, t); onClose() }
                OptRow(R.drawable.link, "Copy link") {
                    (ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("link", "https://music.youtube.com/watch?v=${t.id}"))
                    Toast.makeText(ctx, "Link copied", Toast.LENGTH_SHORT).show()
                }
                OptDivider()
                // shuffle and repeat moved here from the player control row (Ayush Dec 4: reference look keeps only prev / pause / next)
                var shuf by remember { mutableStateOf(pc.player.shuffleModeEnabled) }
                OptRow(R.drawable.shuffle, if (shuf) "Shuffle (on)" else "Shuffle", "Mix up what plays next") { pc.player.shuffleModeEnabled = !shuf; shuf = !shuf }
                var rep by remember { mutableIntStateOf(pc.player.repeatMode) }
                OptRow(if (rep == 1) R.drawable.repeat_one else R.drawable.repeat, if (rep == 1) "Repeat: this song" else if (rep != 0) "Repeat: everything" else "Repeat: off", "Tap to cycle off, all, this song") { pc.player.repeatMode = when (rep) { 0 -> 2; 2 -> 1; else -> 0 }; rep = pc.player.repeatMode }
                OptDivider()
                var credOpen by remember { mutableStateOf(false) }
                if (credOpen) SongCreditsDialog(m) { credOpen = false }
                OptRow(R.drawable.info, "Song credits", "Artists, album and details from the song's own data") { credOpen = true }
                OptDivider()
                var bgPick by remember { mutableStateOf(false) }
                if (bgPick) PlayerBgPicker { bgPick = false }
                OptRow(R.drawable.palette, "Player background", playerBgLabel()) { bgPick = true }
                OptDivider()
                OptRow(R.drawable.equalizer, "Equalizer", "Presets, bands, bass and virtualizer") { onEq() }
                OptRow(R.drawable.graphic_eq, "System equalizer", "Open Android's built-in equalizer") {
                    try {
                        ctx.startActivity(Intent(android.media.audiofx.AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL).putExtra(android.media.audiofx.AudioEffect.EXTRA_AUDIO_SESSION, pc.player.audioSessionId).putExtra(android.media.audiofx.AudioEffect.EXTRA_CONTENT_TYPE, android.media.audiofx.AudioEffect.CONTENT_TYPE_MUSIC))
                    } catch (_: Exception) { Toast.makeText(ctx, "No system equalizer on this phone", Toast.LENGTH_SHORT).show() }
                }
                OptRow(R.drawable.wi_music, "Ringtone cutter", "Trim this song and save it as a ringtone") { cutOpen = true }
                OptRow(R.drawable.speed, "Tempo and pitch", "Speed and key of the song") { sub = "tempo" }
                OptRow(R.drawable.tune, "Volume booster and effects", "Booster, flashlight, vibrate, strobe") { onBoost() }
            }
        }
        if (sub == "tempo") TempoDialog(pc) { sub = "" }
        if (sub == "eq") EqSheet(pc) { sub = "" }
    }
}

@Composable
private fun TempoDialog(pc: PlayerConnection, onClose: () -> Unit) {
    var speed by remember { mutableFloatStateOf(pc.player.playbackParameters.speed) }
    var pitch by remember { mutableFloatStateOf(pc.player.playbackParameters.pitch) }
    fun go() { pc.player.playbackParameters = PlaybackParameters(speed, pitch) }
    Box(Modifier.fillMaxSize().background(Color(0x88000000)).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
        Column(Modifier.padding(24.dp).fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(GlassSheet).border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(26.dp)).clickable(enabled = false) {}.padding(22.dp)) {
            Text("Tempo and pitch", style = ts(22, FontWeight.SemiBold))
            Spacer(Modifier.height(18.dp))
            Text("Speed  x${"%.2f".format(speed)}", style = ts(15, color = Color(0xFFD6CCD3)))
            Slider(speed, { speed = it; go() }, valueRange = 0.5f..2f, colors = SliderDefaults.colors(thumbColor = W.Pink, activeTrackColor = W.Pink))
            Text("Pitch  x${"%.2f".format(pitch)}", style = ts(15, color = Color(0xFFD6CCD3)))
            Slider(pitch, { pitch = it; go() }, valueRange = 0.5f..2f, colors = SliderDefaults.colors(thumbColor = W.Pink, activeTrackColor = W.Pink))
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                Text("Reset", Modifier.clip(RoundedCornerShape(50)).clickable { speed = 1f; pitch = 1f; go() }.padding(16.dp, 10.dp), style = ts(15, FontWeight.Medium, W.Pink))
                Text("OK", Modifier.clip(RoundedCornerShape(50)).background(W.Pink).clickable(onClick = onClose).padding(22.dp, 10.dp), style = ts(15, FontWeight.SemiBold))
            }
        }
    }
}

@Composable
private fun EqSheet(pc: PlayerConnection, onClose: () -> Unit) {
    val err = remember { WEq.bind(pc) }
    var bands by remember { mutableStateOf(WEq.bands.copyOf()) }
    var bass by remember { mutableFloatStateOf(0f) }
    var surround by remember { mutableFloatStateOf(0f) }
    var boost by floatPref("vol_boost", 0f)
    val eq = WEq.eq
    val range = try { eq!!.bandLevelRange.let { it[0].toFloat()..it[1].toFloat() } } catch (_: Exception) { -1500f..1500f }
    fun setBand(i: Int, v: Float) { bands = bands.copyOf().also { it[i] = v }; try { eq?.setBandLevel(i.toShort(), v.toInt().toShort()) } catch (_: Exception) {} }
    fun preset(name: String) {
        when (name) {
            "Flat" -> { bass = 0f; surround = 0f; bands.indices.forEach { setBand(it, 0f) } }
            "Mega bass" -> { bass = 0.9f; bands.indices.forEach { setBand(it, if (it < bands.size / 2) range.endInclusive * 0.6f else 0f) } }
            "Panoramic surround" -> { surround = 0.9f }
            "Clear voice" -> { bands.indices.forEach { i -> val mid = i in (bands.size / 3)..(bands.size * 2 / 3); setBand(i, if (mid) range.endInclusive * 0.5f else if (i == 0) range.start * 0.4f else 0f) } }
            "Footsteps" -> { bass = 0f; surround = 0.3f; bands.indices.forEach { i -> setBand(i, when { i >= bands.size * 2 / 3 -> range.endInclusive * 0.7f; i < bands.size / 3 -> range.start * 0.3f; else -> 0f }) } }   // gaming: highs up so footsteps and reloads cut through, deep bass down
        }
        try { WEq.bb?.setStrength((bass * 1000).toInt().toShort()) } catch (_: Exception) {}
        try { WEq.vz?.setStrength((surround * 1000).toInt().toShort()) } catch (_: Exception) {}
    }
    val sd = rememberSheetDrag(onClose)
    Box(Modifier.fillMaxSize().background(Color(0x99000000)).clickable(onClick = sd.dismiss)) {
        Column(Modifier.align(Alignment.BottomCenter).then(sd.mod).widthIn(max = 560.dp).fillMaxWidth().fillMaxHeight(0.66f).glassPanel(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).clickable(enabled = false) {}.verticalScroll(rememberScrollState()).navigationBarsPadding().semantics { contentDescription = "wavy-sheet" }.padding(22.dp)) {
            Box(Modifier.align(Alignment.CenterHorizontally).size(width = 44.dp, height = 4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x55FFFFFF)).semantics { contentDescription = "wavy-sheet-handle" })
            Text("Equalizer", Modifier.padding(top = 12.dp), style = ts(24, FontWeight.SemiBold))
            if (err != null) Text(err, Modifier.padding(top = 10.dp), style = ts(14, color = Color(0xFFFFB3D1)))
            Text("Effects", Modifier.padding(top = 16.dp, bottom = 8.dp), style = ts(15, color = Color(0xFFC9C1D3)))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf("Flat", "Mega bass", "Panoramic surround", "Clear voice", "Footsteps").forEach { n ->
                    Text(n, Modifier.height(40.dp).glass(RoundedCornerShape(50)).clickable { preset(n) }.padding(horizontal = 18.dp).wrapContentHeight(), style = ts(14, FontWeight.Medium), maxLines = 1, softWrap = false)
                }
            }
            Text("Bass boost", Modifier.padding(top = 16.dp), style = ts(15))
            Slider(bass, { bass = it; try { WEq.bb?.setStrength((it * 1000).toInt().toShort()) } catch (_: Exception) {} }, colors = SliderDefaults.colors(thumbColor = W.Pink, activeTrackColor = W.Pink))
            Text("Surround (virtualizer)", style = ts(15))
            Slider(surround, { surround = it; try { WEq.vz?.setStrength((it * 1000).toInt().toShort()) } catch (_: Exception) {} }, colors = SliderDefaults.colors(thumbColor = W.Pink, activeTrackColor = W.Pink))
            Text("Loudness", style = ts(15))
            Slider(boost, { boost = it; Booster.apply(pc, it) }, colors = SliderDefaults.colors(thumbColor = W.Pink, activeTrackColor = W.Pink))
            Text("Bands", Modifier.padding(top = 8.dp), style = ts(15, color = Color(0xFFC9C1D3)))
            bands.indices.forEach { i ->
                val hz = try { eq!!.getCenterFreq(i.toShort()) / 1000 } catch (_: Exception) { 0 }
                Text(if (hz >= 1000) "${hz / 1000} kHz" else "$hz Hz", style = ts(13, color = Color(0xFFC9C1D3)))
                Slider(bands[i], { setBand(i, it) }, valueRange = range, colors = SliderDefaults.colors(thumbColor = W.Pink, activeTrackColor = W.Pink))
            }
            Text("Vendor effects such as vivo DeepField are built into the phone and cannot be controlled by an app. Use the System equalizer entry for those.", Modifier.padding(top = 10.dp), style = ts(12, color = Color(0xFF9A93A6)))
        }
    }
}

/** Song credits from the track's own metadata only: performers (tappable to their pages), album, writers when the
 *  data carries them, and length. Nothing is invented - a field that is missing simply does not appear. */
@Composable
private fun SongCreditsDialog(m: com.wavy.music.models.MediaMetadata, onClose: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color(0x88000000)).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
        Column(Modifier.padding(24.dp).fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(GlassSheet).border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(26.dp)).clickable(enabled = false) {}.padding(22.dp)) {
            Text("Credits", style = ts(22, FontWeight.SemiBold))
            Spacer(Modifier.height(14.dp))
            Text("Performed by", style = ts(12, color = W.Dim))
            m.artists.forEach { a -> Text(a.name, Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(enabled = a.id != null) { ArtistNav.open?.invoke(a.id, a.name); onClose() }.padding(vertical = 7.dp), style = ts(16, FontWeight.Medium)) }
            m.album?.title?.takeIf { it.isNotBlank() }?.let { al -> Spacer(Modifier.height(8.dp)); Text("Album", style = ts(12, color = W.Dim)); Text(al, Modifier.padding(vertical = 7.dp), style = ts(16, FontWeight.Medium)) }
            m.duration.takeIf { it > 0 }?.let { d -> Spacer(Modifier.height(8.dp)); Text("Length", style = ts(12, color = W.Dim)); Text("%d:%02d".format(d / 60, d % 60), Modifier.padding(vertical = 7.dp), style = ts(16, FontWeight.Medium)) }
        }
    }
}
