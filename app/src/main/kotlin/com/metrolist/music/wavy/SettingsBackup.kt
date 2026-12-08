// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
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
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.metrolist.lastfm.LastFM
import com.metrolist.music.BuildConfig
import com.metrolist.music.constants.*
import com.metrolist.music.utils.rememberPreference
import com.metrolist.music.viewmodels.BackupRestoreViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Daily copy of the on-phone library data into the app's own folder (last 5 kept). Off by default. */
object AutoBackup {
    fun maybeRun(ctx: Context, vm: BackupRestoreViewModel) {
        if (!S.b("auto_backup", false)) return
        val last = S.s("last_backup_ms", "0").toLongOrNull() ?: 0L
        if (System.currentTimeMillis() - last < 24 * 3600_000L) return
        val dir = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "backups").also { it.mkdirs() }
        val f = File(dir, "wavy-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date()) + ".backup")
        val ht = android.os.HandlerThread("wavy-autobackup").also { it.start() }   // the backup shows a message, which needs a thread with a looper
        android.os.Handler(ht.looper).post {
            try { vm.backup(ctx, Uri.fromFile(f)); if (f.exists() && f.length() > 0) S.put("last_backup_ms", System.currentTimeMillis().toString()) } catch (_: Exception) { }
            try { dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(5)?.forEach { it.delete() } } catch (_: Exception) { }
            ht.quitSafely()
        }
    }
}

@Composable
fun BackupSettings(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val vm: BackupRestoreViewModel = hiltViewModel()
    var lastMs by remember { mutableStateOf(S.s("last_backup_ms", "0").toLongOrNull() ?: 0L) }
    val autoState = remember { object : MutableState<Boolean> { var v by mutableStateOf(S.b("auto_backup", false)); override var value: Boolean get() = v; set(x) { v = x; S.put("auto_backup", x) }; override fun component1() = value; override fun component2(): (Boolean) -> Unit = { value = it } } }
    var pending by remember { mutableStateOf<Uri?>(null) }
    var showImport by remember { mutableStateOf(false) }
    val make = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) { vm.backup(ctx, uri); lastMs = System.currentTimeMillis(); S.put("last_backup_ms", lastMs.toString()) }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) pending = uri }
    SPage("Backup and restore", onBack) {
        SSection("Backup")
        SNote("A backup file holds the library data stored on this phone: downloads list, local playlists and likes, and engine settings. Your Wavy account settings are saved to your account by themselves.")
        SNav("Back up now", "Save a backup file to a place you choose.") { make.launch("wavy-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date()) + ".backup") }
        SToggle("Auto backup", "Once a day, Wavy saves a backup inside its own folder on this phone and keeps the last 5. Off by default.", autoState)
        SNav("Last backup", if (lastMs > 0) SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(lastMs)) else "No backup yet") { }
        SDivider()
        SSection("Import")
        SNav("Import a playlist file", "Bring in an M3U or CSV playlist. Songs are matched by title and artist.") { showImport = true }
        SSection("Restore")
        SNav("Restore from a backup file", "Replaces the library data on this phone with the file's.") { pick.launch(arrayOf("application/octet-stream", "*/*")) }
    }
    if (showImport) FileImportDialog { showImport = false }
    pending?.let { u ->
        androidx.compose.ui.window.Dialog(onDismissRequest = { pending = null }) {
            Column(Modifier.fillMaxWidth().glassSolid(RoundedCornerShape(24.dp)).padding(20.dp)) {
                Text("Restore this backup?", style = ts(18, FontWeight.SemiBold))
                Text("The library data on this phone will be replaced by the file. Wavy may restart.", Modifier.padding(top = 8.dp), style = ts(14, color = Color(0xFFB9B2C4)))
                Row(Modifier.padding(top = 16.dp).fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Text("Cancel", Modifier.clip(RoundedCornerShape(50)).clickable { pending = null }.padding(horizontal = 16.dp, vertical = 8.dp), style = ts(15, FontWeight.Medium, W.Dim))
                    Text("Restore", Modifier.clip(RoundedCornerShape(50)).background(W.Pink).clickable { vm.restore(ctx, u); pending = null }.padding(horizontal = 20.dp, vertical = 8.dp), style = ts(15, FontWeight.SemiBold))
                }
            }
        }
    }
}

/** Scrobbling: sends what you play to your own listening-history account. Login happens here with your own account; nothing is shared with anyone else. */
@Composable
fun ScrobbleSettings(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var user by rememberPreference(LastFMUsernameKey, "")
    var session by rememberPreference(LastFMSessionKey, "")
    val onS = dsBool(EnableLastFMScrobblingKey, false)
    val npS = dsBool(LastFMUseNowPlaying, false)
    val likesS = dsBool(LastFMUseSendLikes, false)
    var uName by remember { mutableStateOf("") }
    var uPass by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    var dlg by remember { mutableStateOf(false) }
    var ownKey by rememberPreference(com.metrolist.music.constants.LastFMOwnApiKey, "")
    var ownSecret by rememberPreference(com.metrolist.music.constants.LastFMOwnSecretKey, "")
    var keyOk by remember { mutableStateOf(LastFM.isInitialized()) }
    var kIn by remember { mutableStateOf("") }
    var sIn by remember { mutableStateOf("") }
    SPage("Scrobbling", onBack) {
        if (!keyOk) {
            SNote("Last.fm needs a free developer key that belongs to you. Make one at last.fm/api/account/create (any app name), then paste the API key and the shared secret here. They stay on this phone only.")
            Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().glass(RoundedCornerShape(14.dp), 0.8f).padding(14.dp)) {
                if (kIn.isEmpty()) Text("API key", style = ts(15, color = Color(0x88FFFFFF)))
                androidx.compose.foundation.text.BasicTextField(kIn, { kIn = it.trim() }, singleLine = true, textStyle = ts(15, FontWeight.Medium), cursorBrush = androidx.compose.ui.graphics.SolidColor(W.Pink))
            }
            Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().glass(RoundedCornerShape(14.dp), 0.8f).padding(14.dp)) {
                if (sIn.isEmpty()) Text("Shared secret", style = ts(15, color = Color(0x88FFFFFF)))
                androidx.compose.foundation.text.BasicTextField(sIn, { sIn = it.trim() }, singleLine = true, textStyle = ts(15, FontWeight.Medium), cursorBrush = androidx.compose.ui.graphics.SolidColor(W.Pink), visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
            }
            SNav("Save key", "Then you can log in with your own account.") {
                if (kIn.length >= 20 && sIn.length >= 20) { ownKey = kIn; ownSecret = sIn; LastFM.initialize(kIn, sIn); keyOk = true }
                else err = "Both values are 32 characters long. Check you copied them fully."
            }
            err?.let { SNote(it) }
        } else if (session.isBlank()) {
            SNote("Log in to your Last.fm account to record what you play. Off until you log in.")
            SNav("Log in", "Use your own account. Wavy never sees it on a server.") { err = null; dlg = true }
        } else {
            SNav("Logged in", user.ifBlank { "Account" }) { }
            SToggle("Scrobble what I play", "Songs you play are added to your history there.", onS)
            SToggle("Show now playing", "Shows the song you are playing right now.", npS)
            SToggle("Send my likes", "Hearting a song also loves it there.", likesS)
            SNav("Log out", "Stops scrobbling on this phone.") { session = ""; user = ""; onS.value = false; LastFM.sessionKey = null }
        }
    }
    if (dlg) androidx.compose.ui.window.Dialog(onDismissRequest = { if (!busy) dlg = false }) {
        Column(Modifier.fillMaxWidth().glassSolid(RoundedCornerShape(24.dp)).padding(20.dp)) {
            Text("Log in", style = ts(18, FontWeight.SemiBold))
            fun field(v: String, hint: String, set: (String) -> Unit, pw: Boolean) = @Composable {
                Box(Modifier.padding(top = 12.dp).fillMaxWidth().glass(RoundedCornerShape(14.dp), 0.8f).padding(14.dp)) {
                    if (v.isEmpty()) Text(hint, style = ts(15, color = Color(0x88FFFFFF)))
                    androidx.compose.foundation.text.BasicTextField(v, set, singleLine = true, textStyle = ts(15, FontWeight.Medium), cursorBrush = androidx.compose.ui.graphics.SolidColor(W.Pink), visualTransformation = if (pw) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None, modifier = Modifier.fillMaxWidth())
                }
            }
            field(uName, "Last.fm username", { uName = it }, false)()
            field(uPass, "Password", { uPass = it }, true)()
            err?.let { Text(it, Modifier.padding(top = 10.dp), style = ts(13, color = Color(0xFFFF6B8A))) }
            Row(Modifier.padding(top = 16.dp).fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Text("Cancel", Modifier.clip(RoundedCornerShape(50)).clickable { if (!busy) dlg = false }.padding(horizontal = 16.dp, vertical = 8.dp), style = ts(15, FontWeight.Medium, W.Dim))
                Text(if (busy) "Logging in" else "Log in", Modifier.clip(RoundedCornerShape(50)).background(W.Pink).clickable(enabled = !busy) {
                    if (uName.isBlank() || uPass.isBlank()) { err = "Enter your username and password."; return@clickable }
                    if (!LastFM.isInitialized()) { err = "Add your Last.fm developer key first."; return@clickable }
                    busy = true; err = null
                    scope.launch(Dispatchers.IO) {
                        LastFM.getMobileSession(uName.trim(), uPass).onSuccess { a ->
                            user = a.session.name; session = a.session.key; LastFM.sessionKey = a.session.key
                            scope.launch(Dispatchers.Main) { busy = false; dlg = false; uPass = "" }
                        }.onFailure { e ->
                            scope.launch(Dispatchers.Main) { busy = false; err = if (e is LastFM.LastFmException && e.code == 4) "Wrong username or password." else "Could not log in. Check your connection and try again." }
                        }
                    }
                }.padding(horizontal = 20.dp, vertical = 8.dp), style = ts(15, FontWeight.SemiBold))
            }
        }
    }
}

/** Wake-up alarms that start a playlist. Uses the engine's alarm store and scheduler. */
@Composable
fun AlarmPage(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val db = hiltViewModel<BackupRestoreViewModel>().database
    val scope = rememberCoroutineScope()
    val playlists by db.playlistsByNameAsc().collectAsState(initial = emptyList())
    var alarms by remember { mutableStateOf<List<com.metrolist.music.playback.alarm.MusicAlarmEntry>>(emptyList()) }
    var pickFor by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { alarms = withContext(Dispatchers.IO) { com.metrolist.music.playback.alarm.MusicAlarmStore.load(ctx) } }
    fun commit(n: List<com.metrolist.music.playback.alarm.MusicAlarmEntry>) {
        alarms = n
        scope.launch(Dispatchers.IO) { com.metrolist.music.playback.alarm.MusicAlarmScheduler.scheduleAll(ctx, n); com.metrolist.music.playback.alarm.MusicAlarmStore.load(ctx).let { alarms = it } }
    }
    SPage("Music alarm", onBack) {
        SNote("Wake up to your own playlist. Each alarm plays the playlist you pick at its time. Pick a playlist first, then switch the alarm on.")
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as? android.app.AlarmManager
        if (android.os.Build.VERSION.SDK_INT >= 31 && am?.canScheduleExactAlarms() == false)
            SNav("Allow exact alarms", "Android needs this so the alarm rings on time.") {
                try { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).setData(Uri.parse("package:" + ctx.packageName))) } catch (_: Exception) { }
            }
        alarms.forEach { a ->
            val pl = playlists.firstOrNull { it.id == a.playlistId }
            val t = String.format(Locale.US, "%02d:%02d", a.hour, a.minute)
            SSection(t)
            SNav("Time", "Tap to change", t) {
                android.app.TimePickerDialog(ctx, { _, h, m -> commit(alarms.map { if (it.id == a.id) it.copy(hour = h, minute = m) else it }) }, a.hour, a.minute, android.text.format.DateFormat.is24HourFormat(ctx)).show()
            }
            SNav("Playlist", "Plays when the alarm rings", pl?.title ?: "Not chosen") { pickFor = a.id }
            SToggle("Random first song", "Start with a random song from the playlist.", object : MutableState<Boolean> {
                override var value: Boolean get() = a.randomSong; set(v) { commit(alarms.map { if (it.id == a.id) it.copy(randomSong = v) else it }) }
                override fun component1() = value; override fun component2(): (Boolean) -> Unit = { value = it } })
            SToggle("On", if (pl == null) "Choose a playlist first." else "Rings every day at this time.", object : MutableState<Boolean> {
                override var value: Boolean get() = a.enabled; set(v) { if (!v || pl != null) commit(alarms.map { if (it.id == a.id) it.copy(enabled = v) else it }) }
                override fun component1() = value; override fun component2(): (Boolean) -> Unit = { value = it } })
            SNav("Delete this alarm", "") { commit(alarms.filterNot { it.id == a.id }) }
        }
        SDivider()
        SNav("Add an alarm", "") { commit(alarms + com.metrolist.music.playback.alarm.MusicAlarmStore.createEmpty().copy(enabled = false, playlistId = "")) }
    }
    pickFor?.let { id ->
        androidx.compose.ui.window.Dialog(onDismissRequest = { pickFor = null }) {
            Column(Modifier.fillMaxWidth().heightIn(max = 480.dp).glassSolid(RoundedCornerShape(24.dp)).padding(20.dp)) {
                Text("Choose a playlist", style = ts(18, FontWeight.SemiBold))
                if (playlists.isEmpty()) Text("You have no playlists yet.", Modifier.padding(top = 12.dp), style = ts(14, color = Color(0xFFB9B2C4)))
                Column(Modifier.verticalScroll(rememberScrollState()).padding(top = 8.dp)) {
                    playlists.forEach { p ->
                        Text(p.title, Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { commit(alarms.map { if (it.id == id) it.copy(playlistId = p.id) else it }); pickFor = null }.padding(horizontal = 8.dp, vertical = 12.dp), style = ts(16, FontWeight.Medium))
                    }
                }
            }
        }
    }
}
