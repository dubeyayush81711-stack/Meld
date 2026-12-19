// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import androidx.compose.foundation.background
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.currentStateAsState
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.widget.Toast
import coil3.compose.AsyncImage
import com.wavy.music.R
import kotlinx.coroutines.delay
import com.wavy.music.extensions.toMediaItem
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.*
import androidx.compose.material3.*
import android.content.Intent
import com.wavy.music.playback.PlayerConnection

val PARTY_THEMES = listOf("Wavy" to Color(0xFF0B0B0D), "Ocean" to Color(0xFF0B2A4A), "Forest" to Color(0xFF0E3A2A), "Sunset" to Color(0xFF4A1E0B), "Midnight" to Color(0xFF14142E))
fun partyTheme(key: String): Color = PARTY_THEMES.firstOrNull { it.first == S.s("party_theme_$key", "Wavy") }?.second ?: PARTY_THEMES[0].second

private var lastAdd = "" to 0L

private suspend fun call(fn: String, vararg kv: Pair<String, Any?>): Any? {
    // a double tap must not put the same song in the queue twice
    if (fn == "party_add_external_song") {
        val vid = kv.firstOrNull { it.first == "p_video_id" }?.second?.toString() ?: ""
        val now = System.currentTimeMillis()
        if (vid == lastAdd.first && now - lastAdd.second < 4000) return null
        lastAdd = vid to now
    }
    val o = JSONObject(); kv.forEach { o.put(it.first, it.second ?: JSONObject.NULL) }
    val t0 = android.os.SystemClock.elapsedRealtime()
    val result = Api.rpc(fn, o)
    if (fn !in setOf("party_state", "party_pulse", "party_time", "party_locks", "party_mine", "party_mark")) {
        PartyRealtime.poke((result as? JSONObject)?.takeIf { it.has("v") && it.has("st") })
        if (fn in setOf("party_set_playback", "party_next")) PartyLog.add("$fn saved in ${android.os.SystemClock.elapsedRealtime() - t0} ms; realtime=${PartyRealtime.connected}")
    }
    return result
}

@Composable
fun PartyScreen(pc: PlayerConnection?, onBack: () -> Unit) {
    val scope = rememberCoroutineScope(); val ctx = LocalContext.current
    var pid by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf("") }; var code by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }; var busy by remember { mutableStateOf(false) }
    var step by remember { mutableIntStateOf(0) }
    var optLock by remember { mutableStateOf(false) }; var optApprove by remember { mutableStateOf(false) }; var optControl by remember { mutableStateOf(true) }; var optTheme by remember { mutableStateOf("Wavy") }; val optLocks = remember { mutableStateMapOf("add" to false, "skip" to false, "chat" to false, "voice" to false) }
    LaunchedEffect(Unit) { try { val a = call("party_mine") as? JSONArray; if (a != null && a.length() > 0 && a.getJSONObject(0).optString("status") == "active") pid = a.getJSONObject(0).optString("id") } catch (e: Exception) { } }
    val openPid = pid
    if (openPid != null) { PartyRoom(pc, openPid, onLeft = { pid = null; step = 0 }, onBack = onBack); return }
    if (step == 1) {
        PartyBackdrop(tint = PARTY_THEMES.first { it.first == optTheme }.second) {
            Column(Modifier.align(Alignment.TopCenter).widthIn(max = 640.dp).fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 22.dp).verticalScroll(rememberScrollState())) {
                BackBar("Room settings", { step = 0 })
                Text("Set it up first. You can change all of this live once the room is running.", style = ts(14, color = Color(0xFFCFC8D9)))
                Spacer(Modifier.height(16.dp))
                PillField(name, { name = it }, "Party name")
                Spacer(Modifier.height(14.dp))
                Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(18.dp)).padding(horizontal = 16.dp, vertical = 6.dp)) {
                    listOf(Triple("Everyone can control playback", optControl, { v: Boolean -> optControl = v }), Triple("Approve people before they join", optApprove, { v: Boolean -> optApprove = v }), Triple("Lock the invite code", optLock, { v: Boolean -> optLock = v })).forEach { (l, v, set) ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) { Text(l, Modifier.weight(1f), style = ts(15)); WSwitch(v, { set(it) }) } }
                }
                Spacer(Modifier.height(18.dp))
                Text("Lock for members (you can still allow people one by one)", style = ts(13, color = Color(0xFFCFC8D9)))
                Spacer(Modifier.height(6.dp))
                Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(18.dp)).padding(horizontal = 16.dp, vertical = 6.dp)) {
                    listOf("add" to "Adding songs", "skip" to "Skip votes", "chat" to "Chat", "voice" to "Voice clips").forEach { (k, l) ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) { Text(l, Modifier.weight(1f), style = ts(15)); WSwitch(optLocks[k] == true, { optLocks[k] = it }) } }
                }
                Spacer(Modifier.height(18.dp))
                Text("Room theme", style = ts(16, FontWeight.SemiBold)); Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PARTY_THEMES.forEach { (n, c) -> Box(Modifier.size(46.dp).clip(CircleShape).background(c).border(if (optTheme == n) 3.dp else 1.dp, if (optTheme == n) W.Pink else Color(0x55FFFFFF), CircleShape).clickable { optTheme = n }) }
                }
                Spacer(Modifier.height(28.dp))
                Box(Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(50)).background(W.Pink).clickable(enabled = !busy) {
                    busy = true; err = null
                    scope.launch { try {
                        val id = ((call("party_create", "p_name" to name.ifBlank { "Party" }) as JSONObject).optString("id"))
                        try { call("party_settings", "p_party" to id, "p_invite_locked" to optLock, "p_require_approval" to optApprove, "p_default_can_control" to optControl) } catch (e: Exception) { }
                        optLocks.forEach { (k, on) -> if (on) try { call("party_set_lock", "p_party" to id, "p_feature" to k, "p_locked" to true) } catch (e: Exception) { } }
                        S.put("party_theme_$id", optTheme); pid = id
                    } catch (e: Exception) { err = humanErr(e) }; busy = false }
                }, contentAlignment = Alignment.Center) { Text(if (busy) "Creating..." else "Create room", style = ts(17, FontWeight.SemiBold)) }
                err?.let { Text(it, Modifier.padding(top = 14.dp), style = ts(14, color = Color(0xFFFF6B8A))) }
                Spacer(Modifier.height(40.dp))
            }
        }
        return
    }
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val enter by animateFloatAsState(if (shown) 1f else 0f, tween(500, easing = FastOutSlowInEasing), label = "enter")
    var scanTick by remember { mutableStateOf(0) }
    var scanMsg by remember { mutableStateOf<String?>(null) }
    var scanOpen by remember { mutableStateOf(false) }
    val joinWith: (String, Boolean) -> Unit = { c, fromScan ->
        busy = true; err = null
        scope.launch { try { val r = call("party_join", "p_code" to c) as JSONObject
            scanOpen = false
            if (r.optString("status") == "pending") { err = "Waiting for the host to approve you. Try again in a moment." ; Toast.makeText(ctx, "Join request sent", Toast.LENGTH_SHORT).show() } else pid = r.optString("id") } catch (e: Exception) { err = partyErr(e); if (fromScan) { scanMsg = err; scanTick++ } else Toast.makeText(ctx, err, Toast.LENGTH_SHORT).show() }; busy = false }
    }
    val linkCode by PartyLink.code
    LaunchedEffect(linkCode) { linkCode?.let { code = it; PartyLink.code.value = null } }
    val accent = W.Pink
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Column(Modifier.align(Alignment.TopCenter).widthIn(max = 640.dp).fillMaxSize().statusBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp).graphicsLayer { alpha = enter; translationY = (1f - enter) * 40f }) {
            BackBar("Party", onBack)
            Spacer(Modifier.height(24.dp))
            Text("Join a room", style = ts(32, FontWeight.Bold))
            Spacer(Modifier.height(22.dp))
                BasicTextField(code, { v -> code = (partyCodeFrom(v) ?: v.uppercase().filter { it.isLetterOrDigit() }).take(6) }, singleLine = true,
                    textStyle = ts(1, color = Color.Transparent), cursorBrush = SolidColor(Color.Transparent),
                    keyboardOptions = KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Characters, imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { if (code.length >= 4 && !busy) joinWith(code, false) }),
                    decorationBox = { inner ->
                      Box {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (i in 0 until 6) {
                                val on = i == code.length.coerceAtMost(5)
                                Box(Modifier.weight(1f).height(62.dp).glass(RoundedCornerShape(16.dp), 0.8f).border(if (on) 2.dp else 1.dp, if (on) accent else Color(0x44FFFFFF), RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
                                    Text(code.getOrNull(i)?.toString() ?: "", style = ts(26, FontWeight.Bold))
                                }
                            }
                        }
                        Box(Modifier.matchParentSize().alpha(0.01f)) { inner() }
                      }
                    })
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Paste", Modifier.clip(RoundedCornerShape(50)).clickable {
                    try { val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager; val t = cm.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString() ?: ""; val c = partyCodeFrom(t); if (c != null) code = c else Toast.makeText(ctx, "No Wavy room code in the clipboard", Toast.LENGTH_SHORT).show() } catch (e: Exception) { }
                }.padding(horizontal = 6.dp, vertical = 6.dp), style = ts(13, FontWeight.Medium, accent))
                Text("Scan QR", Modifier.clip(RoundedCornerShape(50)).clickable(enabled = !busy) { scanOpen = true }.padding(horizontal = 6.dp, vertical = 6.dp), style = ts(13, FontWeight.Medium, accent))
            }
            Spacer(Modifier.height(18.dp))
            Box(Modifier.fillMaxWidth().height(56.dp).then(if (code.length >= 4) Modifier.clip(RoundedCornerShape(50)).background(accent) else Modifier.glass(RoundedCornerShape(50), 0.8f)).clickable(enabled = !busy && code.length >= 4) { joinWith(code, false) }, contentAlignment = Alignment.Center) { Text(if (busy) "Joining..." else "Join", style = ts(17, FontWeight.SemiBold)) }
            err?.let { Text(it, Modifier.padding(top = 14.dp), style = ts(14, color = Color(0xFFFF6B8A))) }
            Spacer(Modifier.height(28.dp))
            Row(Modifier.fillMaxWidth().glass(RoundedCornerShape(22.dp), 0.8f).padding(start = 18.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.foundation.text.BasicTextField(name, { name = it.take(30) }, Modifier.weight(1f), singleLine = true, textStyle = ts(16),
                    cursorBrush = SolidColor(accent), decorationBox = { inner -> if (name.isEmpty()) Text("Start your own room", style = ts(16, color = Color(0x99FFFFFF))); inner() })
                Box(Modifier.size(46.dp).clip(CircleShape).background(accent).clickable { step = 1 }, contentAlignment = Alignment.Center) { Icon(painterResource(R.drawable.wi_up), "Set up room", Modifier.size(22.dp).graphicsLayer { rotationZ = 90f }, tint = Color.White) }
            }
            if (scanOpen) QrScanDialog(onCode = { c -> code = c; joinWith(c, true) }, onClose = { scanOpen = false }, resultMsg = scanMsg, resultTick = scanTick)
            Spacer(Modifier.height(20.dp))
        }
    }
}

fun partyErr(e: Exception): String { val m = (e.message ?: "").lowercase(); return when {
    "party not found" in m -> "No room with that code, or that room has ended."; "invite locked" in m -> "The host locked this room."; "party full" in m -> "This room is full."
    "removed" in m -> "You were removed from this room."; else -> humanErr(e) } }

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun PartyRoom(pc: PlayerConnection?, pid: String, onLeft: () -> Unit, onBack: () -> Unit) {
    val scope = rememberCoroutineScope(); val ctx = LocalContext.current
    // The room is its own playback space: the user's own queue is stopped on entry, and everything stops when the room is left or ends.
    val leaveRoom = { PartyState.local = false; PartyState.localPaused = false; PartyState.pick = null; try { pc?.player?.setPlaybackSpeed(S.f("speed", 1f).coerceIn(0.5f, 2f)) } catch (_: Exception) { }; PartyState.active = false; PartyState.pid = null; PartyState.full = false; try { pc?.player?.let { it.pause(); it.clearMediaItems() } } catch (_: Exception) { }; onLeft() }
    var calOpen by remember(pid) { mutableStateOf(false) }
    LaunchedEffect(pid) { if (pid == null) return@LaunchedEffect; PartyClock.run(false); while (true) { delay(60000); val keep = PartyClock.state; try { PartyClock.run() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { }; if (PartyClock.state == "failed" && keep == "done") PartyClock.state = "done" } }
    if (calOpen && pid != null) CalibrationCard(scope) { calOpen = false }
    // The room screen is rebuilt each time the user goes Home and comes back (a hidden copy keeps the room alive in between). Only a real first entry clears the user's own queue; a re-attach keeps the room song playing and just adopts the server's track and position on the next poll.
    LaunchedEffect(pid) { val attached = PartyState.active && PartyState.pid == pid; PartyState.pid = pid.toString(); PartyState.appCtx = ctx.applicationContext; PartyState.active = true; if (!attached) try { pc?.player?.let { it.pause(); it.clearMediaItems() } } catch (_: Exception) { } }
    var st by remember { mutableStateOf<JSONObject?>(null) }
    var tab by remember { mutableIntStateOf(0) }
    val syncEngine = remember { PartySyncEngine() }   // one owner for every seek/stall/scheduled-start flag below
    // coming back (from Home, from another app, screen on) re-syncs at once: the seek throttle is lifted and the drift reading starts fresh, so nobody has to re-sync by hand
    val lifeOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifeOwner) {
        val ob = androidx.lifecycle.LifecycleEventObserver { _, ev -> if (ev == androidx.lifecycle.Lifecycle.Event.ON_RESUME && PartyState.active) { syncEngine.driftHistory.clear(); syncEngine.onStallRecovered(android.os.SystemClock.elapsedRealtime()); PartyLog.add("back in the room, resyncing") } }
        lifeOwner.lifecycle.addObserver(ob); syncEngine.onStallRecovered(android.os.SystemClock.elapsedRealtime())
        onDispose { lifeOwner.lifecycle.removeObserver(ob) }
    }
    // the room state changes rarely, the position changes every poll: only a real change recomposes the screen, the drift loop gets every poll through this channel
    val livePulse = remember { kotlinx.coroutines.channels.Channel<JSONObject>(kotlinx.coroutines.channels.Channel.CONFLATED) }
    val lastKey = remember { arrayOfNulls<String>(1) }
    val syncT = remember { longArrayOf(0L, 0L) }  // [0] round trip ms of the last poll, [1] when it arrived
    var driftMs by remember { mutableIntStateOf(0) }
    var showLog by remember { mutableStateOf(false) }
    var showBlocked by remember { mutableStateOf(false) }
    var showPeople by remember { mutableStateOf(false) }
    var showQr by remember { mutableStateOf(false) }
    var nameDlg by remember { mutableStateOf(false) }
    var nameText by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }; var q by remember { mutableStateOf("") }; var showUltron by remember { mutableStateOf(false) }; var lastUltronAsk by remember { mutableLongStateOf(0L) }
    var found by remember { mutableStateOf<List<Track>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var acs by remember { mutableStateOf<List<String>>(emptyList()) }
    var tick by remember { mutableIntStateOf(0) }
    val pokedRemote = remember { booleanArrayOf(false) }
    androidx.compose.runtime.DisposableEffect(pid) { val id = pid; val poke: () -> Unit = { pokedRemote[0] = true; tick++ }
        // a play, pause or seek reaches this phone inside the push itself: apply it now, the read that follows confirms or corrects it
        val fast: (JSONObject) -> Unit = { j -> val cur = st; val pb = cur?.optJSONObject("playback")
            if (pb != null && pb.optLong("queue_id") == j.optLong("q") && j.optLong("v") > pb.optLong("version")) {
                val n = JSONObject(cur.toString()); n.getJSONObject("playback").put("version", j.getLong("v")).put("is_playing", j.getBoolean("playing")).put("position_ms", j.getLong("pos")).put("server_time", j.getString("st")); if (j.has("pos_at")) n.getJSONObject("playback").put("pos_at", j.getString("pos_at"))
                st = n; livePulse.trySend(n) } }
        if (id != null) PartyRealtime.start(id, poke, fast); onDispose { PartyRealtime.stopFor(poke) } }
    LaunchedEffect(tick) { if (tick > 0) { if (pokedRemote[0]) pokedRemote[0] = false else PartyRealtime.poke() } }
    var settings by remember { mutableStateOf(false) }
    var showMic by remember { mutableStateOf(false) }
    var lockInfo by remember { mutableStateOf<JSONObject?>(null) }
    LaunchedEffect(pid, tick) { try { lockInfo = call("party_locks", "p_party" to pid) as? JSONObject } catch (e: Exception) { } }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { PartyState.full = false } }
    // a member who pauses on their own phone while the room is playing steps out of the sync until they tap "Back to party"; a pause that came from the host never does this
    androidx.compose.runtime.DisposableEffect(pc) {
        val pl = pc?.player
        val l = object : androidx.media3.common.Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!playWhenReady && reason == androidx.media3.common.Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST && PartyState.active && !PartyState.local && PartyState.playing && android.os.SystemClock.elapsedRealtime() - PartyState.changedAt > 2500) { PartyState.localPaused = true; PartyState.local = true; PartyLog.add("you paused on your phone, out of the room until Back to party") }
            }
        }
        pl?.addListener(l)
        onDispose { pl?.removeListener(l) }
    }
    // Keep screen on in Party (Settings > Advanced): the room stays visible while it is open.
    val partyView = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(Unit) {
        val win = (partyView.context as? android.app.Activity)?.window
        if (S.b("party_keep_screen")) win?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { if (S.b("party_keep_screen")) win?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
    // a stall is this phone falling behind the room: when playback recovers, the next drift reading may correct at once
    androidx.compose.runtime.DisposableEffect(pc) {
        val pl = pc?.player
        var bufAt = 0L
        val l = object : androidx.media3.common.Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == androidx.media3.common.Player.STATE_BUFFERING) bufAt = android.os.SystemClock.elapsedRealtime()
                if (playbackState == androidx.media3.common.Player.STATE_READY && bufAt > 0) {
                    val stalled = android.os.SystemClock.elapsedRealtime() - bufAt; bufAt = 0
                    if (stalled > 400 && PartyState.active) { syncEngine.onStallRecovered(android.os.SystemClock.elapsedRealtime()); PartyLog.add("recovered from a ${stalled} ms stall, resyncing") }
                }
            }
        }
        pl?.addListener(l)
        onDispose { pl?.removeListener(l) }
    }
    // WiFi <-> mobile data changes the round trip and often drops the socket: re-measure the clock and latency right away
    androidx.compose.runtime.DisposableEffect(pid) {
        val cm = ctx.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
        val cb = object : android.net.ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: android.net.Network) { scope.launch { PartyLog.add("network changed, recalibrating"); try { PartyClock.run() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { } } }
            override fun onLost(network: android.net.Network) { scope.launch { PartyLog.add("network lost") } }
        }
        try { cm?.registerDefaultNetworkCallback(cb) } catch (e: Exception) { }
        onDispose { try { cm?.unregisterNetworkCallback(cb) } catch (e: Exception) { } }
    }
    // Bluetooth in or out changes the sound delay; latency() reads the live output from the next reading on, so just drop the stale median
    androidx.compose.runtime.DisposableEffect(pid) {
        val amd = ctx.getSystemService(android.content.Context.AUDIO_SERVICE) as? android.media.AudioManager
        val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
        val dc = object : android.media.AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out android.media.AudioDeviceInfo>?) { syncEngine.driftHistory.clear(); PartyLog.add("sound output changed, re-measuring delay") }
            override fun onAudioDevicesRemoved(removed: Array<out android.media.AudioDeviceInfo>?) { syncEngine.driftHistory.clear(); PartyLog.add("sound output changed, re-measuring delay") }
        }
        amd?.registerAudioDeviceCallback(dc, mainHandler)
        onDispose { amd?.unregisterAudioDeviceCallback(dc) }
    }
    val partyLife = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    // Slim pulse: version numbers and play position only (about 0.3 KB). The full room state downloads only when a version moved — on a weak link the big read every poll was the delay.
    val pulseState = remember { intArrayOf(0, 1) }  // [0] consecutive pulse failures, [1] pulse still enabled
    fun sigState(r: JSONObject): String { val pb = r.optJSONObject("playback"); return listOf(pb?.optLong("version") ?: -1L, pb?.optLong("queue_id") ?: -1L, r.optLong("sv", -1L), r.optString("my_status"), r.optBoolean("ended")).joinToString("|") }
    fun sigPulse(p: JSONObject): String = listOf(p.optLong("v", -1L), p.optLong("q", -1L), p.optLong("sv", -1L), p.optString("my_status"), p.optBoolean("ended")).joinToString("|")
    LaunchedEffect(pid, tick) { partyLife.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.CREATED) { while (true) { try { val t0 = android.os.SystemClock.elapsedRealtime(); var r: JSONObject? = null
        if (pulseState[1] == 1) {
            val pu = try { call("party_pulse", "p_party" to pid) as? JSONObject } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { pulseState[0]++; if (pulseState[0] >= 3) { pulseState[1] = 0; PartyLog.add("pulse unavailable, full read every poll") }; null }
            if (pu != null) {
                pulseState[0] = 0
                val cur = st
                if (cur != null && cur.optJSONObject("playback") != null && sigPulse(pu) == sigState(cur)) {
                    // nothing changed: refresh the drift numbers only, keep the heavy state we already have
                    val n = JSONObject(cur.toString())
                    n.getJSONObject("playback").put("position_ms", pu.optLong("pos")).put("server_time", pu.optString("st")).put("pos_at", pu.optString("pos_at"))
                    r = n
                }
            }
        }
        if (r == null) r = call("party_state", "p_party" to pid) as? JSONObject
        val t1 = android.os.SystemClock.elapsedRealtime(); syncT[0] = t1 - t0; syncT[1] = t1; if (r != null) { livePulse.trySend(r); val pbo = r.optJSONObject("playback"); val keep = pbo?.opt("position_ms"); val kt = pbo?.opt("server_time"); pbo?.remove("position_ms"); pbo?.remove("server_time"); val key = r.toString(); if (key != lastKey[0]) { lastKey[0] = key; pbo?.put("position_ms", keep); pbo?.put("server_time", kt); st = r } else { pbo?.put("position_ms", keep); pbo?.put("server_time", kt) } } else st = null; if (t1 - t0 > 800) PartyLog.add("slow poll ${t1 - t0} ms") } catch (e: Exception) { PartyLog.add("poll failed: ${e.javaClass.simpleName}") }; delay(if (partyLife.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) (if (PartyRealtime.connected) (PartyRoomSync.pollBaseMs() + ((st?.optJSONArray("members")?.let { m -> (0 until m.length()).count { m.getJSONObject(it).optString("status") == "active" } } ?: 0) - 4).coerceIn(0, 5) * 180L) else 1500L) else 2500L) } } }
    // the room search uses the same ranking as the main search: songs from the live catalog first, our own table only as a fallback
    LaunchedEffect(q) { if (q.length < 2) { found = emptyList(); acs = emptyList(); searching = false; return@LaunchedEffect }; searching = true; delay(200)
        val qq = q.trim()
        scope.launch { acs = autocomplete(qq).filter { !it.equals(qq, true) }.take(5) }
        val live = try { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { roomSearch(qq, 15) } } catch (e: Exception) { emptyList() }
        found = if (live.isNotEmpty()) live else try { ((Api.rpc("search_all", JSONObject().put("p_q", qq).put("p_limit", 20)) as? JSONObject)?.optJSONArray("songs")).tracks() } catch (e: Exception) { emptyList() }; searching = false }
    val s = st
    // keep this phone in step with the room
    LaunchedEffect(s?.optJSONObject("playback")?.optInt("version"), s?.optJSONObject("playback")?.optString("queue_id"), s?.optJSONObject("playback")?.optJSONObject("track")?.optString("id"), PartyState.local, PartyState.rejoin) {
        if (PartyState.local) return@LaunchedEffect
        val pb = s?.optJSONObject("playback") ?: return@LaunchedEffect; val tr = pb.optJSONObject("track")?.toTrack() ?: return@LaunchedEffect
        if (pc == null) return@LaunchedEffect
        val running = pb.optBoolean("is_playing")
        // Scheduled start: the server stamps when the room's playback last changed (pos_at). Every phone in the room,
        // the acting one included, starts that change at the same server instant (pos_at + START_DELAY), preloaded and
        // waiting, instead of "whenever its own poll happened to arrive" - that poll spread was the audible delay.
        val stMs = try { java.time.OffsetDateTime.parse(pb.optString("server_time")).toInstant().toEpochMilli() } catch (e: Exception) { 0L }
        val posAtMs = try { java.time.OffsetDateTime.parse(pb.optString("pos_at")).toInstant().toEpochMilli() } catch (e: Exception) { 0L }
        val anchored = running && stMs > 0 && posAtMs > 0 && PartyClock.state == "done"
        val rawPos0 = if (anchored) PartySyncMath.rawPosition(pb.optLong("position_ms"), stMs, posAtMs) else pb.optLong("position_ms")
        val rawPos = rawPos0.coerceIn(0L, (tr.dur * 1000L).takeIf { it > 0 } ?: 3L * 3600 * 1000)
        if (pc.mediaMetadata.value?.id != tr.id) {
            playTracks(pc, listOf(tr), 0, "Party")
            if (anchored) pc.player.pause()
        }
        if (anchored) {
            val waitMs = PartySyncMath.startAnchor(posAtMs) - (System.currentTimeMillis() + PartyClock.offsetMs)
            if (waitMs > 0) {
                var tries = 0
                // keep pausing while the queue loads: playQueue flips playWhenReady=true from a service coroutine,
                // and that must not win while the anchor is still ahead
                while (pc.player.currentMediaItem?.mediaId != tr.id && tries < 20) { pc.player.pause(); delay(150); tries++ }
                if (pc.player.currentMediaItem?.mediaId == tr.id) {
                    pc.player.pause()
                    pc.player.seekTo(PartySyncMath.anchorTarget(rawPos, PartyClock.latency()))
                    syncEngine.scheduleStart(android.os.SystemClock.elapsedRealtime(), waitMs)
                    PartyLog.add("party: scheduled start in $waitMs ms")
                    delay(waitMs)
                    pc.player.play()
                    return@LaunchedEffect
                }
                PartyLog.add("party: preload missed the anchor, starting at the live position")
            }
        }
        val pos0 = (PartyClock.roomPosition(pb) ?: (pb.optLong("position_ms") + if (running) PartyClock.oneWay else 0L)) + if (running) PartyClock.seekLead.coerceAtMost(900L) + PartyClock.latency() else 0L
        // A stale room (host gone, is_playing stuck true) keeps advancing the server position past the song end:
        // never seek past the known duration or the position counter shows hours of nonsense (demo found: 3179:09).
        val roomDur = pc.player.duration.takeIf { it > 0 } ?: (tr.dur * 1000L).takeIf { it > 0 } ?: 3L * 3600 * 1000   // unknown duration: 3h sanity cap, a stale room must not seek into the void before the stream resolves (demo: 56h seek, player stuck buffering)
        val pos = pos0.coerceIn(0L, roomDur)
        if (kotlin.math.abs(pc.player.currentPosition - pos) > 250) pc.player.seekTo(pos)
        if (pb.optBoolean("is_playing")) pc.player.play() else pc.player.pause()
    }
    // continuous drift correction: the server position is as of the reply; add half the round trip, compare with this phone, nudge the speed a little instead of jumping
    LaunchedEffect(pc) { for (live in livePulse) run drift@{
        val pb = live.optJSONObject("playback") ?: return@drift
        val tr = pb.optJSONObject("track")?.toTrack() ?: return@drift
        val p = pc?.player ?: return@drift
        if (PartyState.local) return@drift
        if (syncEngine.scheduled(android.os.SystemClock.elapsedRealtime())) return@drift
        val own = S.f("speed", 1f).coerceIn(0.5f, 2f)
        // alone in the room there is nobody to stay in step with: never touch the speed
        val activeN = live.optJSONArray("members")?.let { m -> (0 until m.length()).count { m.getJSONObject(it).optString("status") == "active" } } ?: 0
        // the host's phone is the reference and a room with nobody else has nobody to follow: sync never seeks, pauses or changes the speed there
        if (activeN <= 1 || live.optString("my_role") == "admin") { if (p.playbackParameters.speed != own) p.setPlaybackSpeed(own); return@drift }
        if (!pb.optBoolean("is_playing") || pc?.mediaMetadata?.value?.id != tr.id || p.playbackState != androidx.media3.common.Player.STATE_READY) return@drift
        val stamped = PartyClock.roomPosition(pb)
        if (stamped == null && syncT[0] > 800L) return@drift
        val expected = PartySyncMath.expectedPosition(stamped, pb.optLong("position_ms"), PartyClock.oneWay, syncT[0])
        val raw = (p.currentPosition - expected - PartyClock.latency()).toInt()
        syncEngine.addDrift(raw)
        val drift = PartySyncMath.medianOfLast3(syncEngine.driftHistory)
        driftMs = drift
        val now = android.os.SystemClock.elapsedRealtime(); val since = syncEngine.sinceSeek(now)
        if (syncEngine.seekLanded(now)) { PartyClock.seekLead = PartySyncMath.landedLead(PartyClock.seekLead, raw); PartyLog.add("seek landed ${raw} ms off, lead now ${PartyClock.seekLead} ms") }
        when (val act = PartySyncMath.decide(drift, since, expected, PartyClock.seekLead, PartyClock.latency())) {
            is PartySyncMath.Action.HardSeek -> {
                PartyLog.add("hard seek, was $drift ms off (aiming ${PartyClock.seekLead} ms ahead)")
                p.seekTo(act.targetMs); syncEngine.recordSeek(now)
                p.setPlaybackSpeed(S.f("speed", 1f).coerceIn(0.5f, 2f))
            }
            is PartySyncMath.Action.SpeedNudge -> p.setPlaybackSpeed(own * act.factor)
            PartySyncMath.Action.Steady -> p.setPlaybackSpeed(own)
        }
    } }
    // gapless: keep the room's next TWO songs loaded right behind the current one on every phone, so a change (and the one
    // after it) needs no new load - a phone that stalls re-buffers on its own and never holds the room back
    val nextTr = s?.optJSONArray("queue")?.optJSONObject(0)?.optJSONObject("track")?.toTrack()
    val next2Tr = s?.optJSONArray("queue")?.optJSONObject(1)?.optJSONObject("track")?.toTrack()
    val roomTr = s?.optJSONObject("playback")?.optJSONObject("track")?.toTrack()
    // shared room volume (Ayush Dec 4): the slider shows only when "Party volume control" is on in Settings.
    // The room follows the host's volume through the in-app player volume - the old stream-volume path never saw slider
    // drags at all, which is why lowering it on one phone did nothing on the other.
    val amg = remember { ctx.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager }
    val isHost = s?.optString("my_role") == "admin"
    val volCtrl = S.b("party_volume_ctrl")
    val syncVol = s?.optJSONObject("settings")?.optBoolean("sync_host_volume") == true
    val shareVol = syncVol || volCtrl
    val hostVol = if (s?.isNull("host_volume") == false) s.optInt("host_volume", -1) else -1
    var vol by remember { mutableFloatStateOf(pc?.service?.playerVolume?.value ?: 1f) }
    var volPush by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    LaunchedEffect(isHost, shareVol) {
        var last = -1
        // hardware-button changes on the host still broadcast (the slider pushes directly, below).
        // Only a CHANGE of the phone's own volume is sent: comparing with the last sent value made this loop overwrite the slider's room volume with the hardware volume every 2 s.
        while (isHost && shareVol) {
            val v = amg.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) * 100 / amg.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            if (v != last && (last >= 0 || hostVol < 0)) { try { call("party_set_host_volume", "p_party" to pid, "p_vol" to v); PartyLog.add("host volume $v%") } catch (e: Exception) { PartyLog.add("host volume failed: ${e.message}") } }
            last = v
            delay(2000)
        }
    }
    LaunchedEffect(isHost, shareVol, hostVol) {
        if (!isHost && shareVol && hostVol >= 0) {
            val fv = (hostVol / 100f).coerceIn(0f, 1f)
            if (vol != fv) { vol = fv; pc?.service?.playerVolume?.value = fv; PartyLog.add("volume follows the room: $hostVol%") }
        }
    }
    // host phone adds guests' song suggestions by itself when "Auto-approve song suggestions" is on (only suggestions sent after it was turned on)
    val autoSug = s?.optJSONObject("settings")?.optBoolean("auto_approve_suggestions") == true
    LaunchedEffect(isHost, autoSug, s?.optJSONArray("messages")?.length()) {
        if (!isHost || !autoSug) return@LaunchedEffect
        val arr = s?.optJSONArray("messages") ?: return@LaunchedEffect
        val key = "party_auto_$pid"
        var maxId = 0L; for (i in 0 until arr.length()) maxId = maxOf(maxId, arr.getJSONObject(i).optLong("id"))
        val last = S.s(key).toLongOrNull()
        if (last == null) { S.put(key, maxId.toString()); return@LaunchedEffect }
        val fresh = (0 until arr.length()).map { arr.getJSONObject(it) }.filter { it.optLong("id") > last && it.optString("body").startsWith("\u266AREQ|") }.sortedBy { it.optLong("id") }
        for (m in fresh) {
            val f = m.optString("body").split("|")
            try { call("party_add_external_song", "p_party" to pid, "p_video_id" to (f.getOrNull(1) ?: ""), "p_title" to (f.getOrNull(2) ?: ""), "p_artist" to (f.getOrNull(3) ?: ""), "p_cover" to "https://i.ytimg.com/vi/${f.getOrNull(1) ?: ""}/mqdefault.jpg", "p_dur" to (f.getOrNull(4)?.toIntOrNull() ?: 0)); PartyLog.add("auto-added ${f.getOrNull(2)}") } catch (e: Exception) { PartyLog.add("auto-add failed") }
        }
        S.put(key, maxOf(maxId, last).toString())
    }
    LaunchedEffect(nextTr?.id, next2Tr?.id, roomTr?.id) {
        val p = pc?.player ?: return@LaunchedEffect
        if (roomTr == null) return@LaunchedEffect
        var tries = 0
        while (p.currentMediaItem?.mediaId != roomTr.id && tries < 20) { delay(500); tries++ }
        if (p.currentMediaItem?.mediaId != roomTr.id) return@LaunchedEffect
        val i = p.currentMediaItemIndex
        val want = listOfNotNull(nextTr, next2Tr).take(PartyRoomSync.prefetchCount())
        val have = (i + 1 until p.mediaItemCount).map { p.getMediaItemAt(it).mediaId }
        if (have == want.map { it.id }) return@LaunchedEffect
        if (p.mediaItemCount > i + 1) p.removeMediaItems(i + 1, p.mediaItemCount)
        want.forEach { p.addMediaItem(it.toMeta().toMediaItem()) }
        if (want.isNotEmpty()) PartyLog.add("preloaded next ${want.size}: ${want.joinToString { it.title }}")
    }
    // the phone that controls the room moves it on as soon as this phone has rolled into the preloaded song
    LaunchedEffect((s?.optBoolean("my_can_control") == true), nextTr?.id, roomTr?.id, s?.optJSONObject("playback")?.optLong("queue_id")) {
        val p = pc?.player ?: return@LaunchedEffect
        // wait until this phone is on the room's song and remember where it is: the same song can sit in the queue twice in a row, so the id alone cannot tell "rolled on" from "still playing"
        var tries = 0
        while (roomTr != null && p.currentMediaItem?.mediaId != roomTr.id && tries < 20) { delay(500); tries++ }
        val startIdx = p.currentMediaItemIndex
        while ((s?.optBoolean("my_can_control") == true) && nextTr != null && roomTr != null) {
            delay(400)
            if (p.currentMediaItem?.mediaId == nextTr.id && p.currentMediaItemIndex > startIdx) { try { call("party_next", "p_party" to pid, "p_ended_queue" to (s?.optJSONObject("playback")?.optLong("queue_id") ?: 0L)) } catch (e: Exception) { PartyLog.add("auto next failed: ${e.message}") }; break }
        }
    }
    LaunchedEffect(s?.optString("my_status")) { if (s?.optString("my_status") == "removed") { Toast.makeText(ctx, "You were removed from this room", Toast.LENGTH_SHORT).show(); leaveRoom() } }
    LaunchedEffect(s?.optBoolean("ended")) { if (s?.optBoolean("ended") == true) { Toast.makeText(ctx, "The party ended", Toast.LENGTH_SHORT).show(); leaveRoom() } }
    if (s == null || s.optString("my_status") != "active") { Box(Modifier.fillMaxSize().background(Color(0xFF050507)), contentAlignment = Alignment.Center) { Text(if (s?.optString("my_status") == "pending") "Waiting for the host to let you in..." else "Joining...", style = ts(16, color = W.Dim)) }; return }
    val admin = s.optString("my_role") == "admin"; val can = s.optBoolean("my_can_control"); val muted = s.optBoolean("my_muted")
    LaunchedEffect(admin) { if (admin) PartyLog.add("you are the host now") }   // covers the silent-host handover too
    val pb = s.getJSONObject("playback"); val cur = pb.optJSONObject("track")?.toTrack(); val playing = pb.optBoolean("is_playing"); val qid = pb.optLong("queue_id")
    val members = s.getJSONArray("members"); val queue = s.getJSONArray("queue"); val msgs = s.getJSONArray("messages")
    // a song the listener removed leaves the list at once, and comes back only if the server refused (Ayush, Dec 13)
    var hiddenIds by remember { mutableStateOf(setOf<Long>()) }
    // ready handshake: tell the room when this phone has the current song loaded and can play it.
    // Keep signalling for up to 2 minutes: a slow phone used to give up after 15 s and sit under "Loading..." forever
    // (Ayush's second phone, Dec 4). The effect restarts when the song changes, so there is no stale loop.
    LaunchedEffect(cur?.id, qid) {
        val t = cur ?: return@LaunchedEffect; val v = pb.optLong("version"); if (v <= 0) return@LaunchedEffect
        val pl = pc?.player ?: return@LaunchedEffect
        var tries = 0
        while (tries < 240) {
            if (pl.currentMediaItem?.mediaId == t.id && pl.playbackState == androidx.media3.common.Player.STATE_READY) { try { call("party_ready", "p_party" to pid, "p_v" to v) } catch (e: Exception) { PartyLog.add("ready signal failed: ${e.message}") }; break }
            delay(500); tries++
        }
    }
    // The room outlives this screen (Main keeps the room mounted while it is active), so the buffering rule follows
    // the room, not the screen: leaving the party page used to drop the 9 s wait while still in the room.
    androidx.compose.runtime.SideEffect { PartyBuffer.inRoom = PartyState.active }
    // load watchdog with a recovery ladder (Ayush Dec 5: second phone stuck on "Catching up" / "Loading song..."). Every 12 s without a ready
    // song: steps 1-2 reload the song, steps 3-6 reset the player completely (stop, clear, load again, which also resolves a fresh stream).
    // After the last step the status row says so and a tap on it tries again, instead of an endless loader.
    var loadStuck by remember { mutableStateOf(false) }
    var retryTick by remember { mutableIntStateOf(0) }
    val roomPlayingNow = rememberUpdatedState(playing)
    LaunchedEffect(cur?.id, qid, retryTick) {
        val t = cur ?: return@LaunchedEffect
        val pl = pc?.player ?: return@LaunchedEffect
        loadStuck = false
        var n = 0
        while (n < 6) {
            var waited = 0
            while (waited < 24) {
                if (pl.currentMediaItem?.mediaId == t.id && pl.playbackState == androidx.media3.common.Player.STATE_READY) return@LaunchedEffect
                if (pl.playbackState == androidx.media3.common.Player.STATE_ENDED) return@LaunchedEffect
                delay(500); waited++
            }
            n++
            PartyLog.add("room song not ready in 12 s, recovery step $n of 6" + if (n >= 3) " (full player reset)" else "")
            if (n >= 3) { try { pl.stop(); pl.clearMediaItems() } catch (e: Exception) { } }
            playTracks(pc, listOf(t), 0, "Party")
        }
        loadStuck = true
        PartyLog.add("room song still not loading after 6 recovery steps, waiting for a tap on the status row")
    }
    // mid-song stall watchdog: the room is playing, this phone has been buffering or stopped on an error for 10 s, so start the ladder again.
    LaunchedEffect(cur?.id, qid) {
        val t = cur ?: return@LaunchedEffect
        val pl = pc?.player ?: return@LaunchedEffect
        var stalled = 0
        while (true) {
            delay(1000)
            val bad = roomPlayingNow.value && pl.currentMediaItem?.mediaId == t.id &&
                (pl.playbackState == androidx.media3.common.Player.STATE_BUFFERING || pl.playbackState == androidx.media3.common.Player.STATE_IDLE)
            stalled = if (bad) stalled + 1 else 0
            if (stalled == 10) { PartyLog.add("stalled 10 s mid-song, restarting recovery"); retryTick++; stalled = 0 }
        }
    }
    // real read state for the ticks: every phone reports the newest message it has received, and the newest one it has looked at in the chat
    val lifeNow by partyLife.currentStateAsState()
    val newestMsg = (0 until msgs.length()).maxOfOrNull { msgs.getJSONObject(it).optLong("id") } ?: 0L
    val lookingAtChat = tab == 1 && lifeNow.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
    LaunchedEffect(newestMsg, lookingAtChat) { if (newestMsg > 0) { try { call("party_mark", "p_party" to pid, "p_delivered" to newestMsg, "p_read" to (if (lookingAtChat) newestMsg else 0L)) } catch (e: Exception) { } } }
    SideEffect { PartyState.canControl = can; PartyState.title = cur?.title ?: ""; PartyState.artist = cur?.artist ?: ""; PartyState.thumb = cur?.cover; if (PartyState.playing != playing) PartyState.changedAt = android.os.SystemClock.elapsedRealtime(); PartyState.playing = playing; PartyState.members = members.length() }
    val skip = s.getJSONObject("skip")
    // the one who can control moves the room to the next song when this one ends
    LaunchedEffect(can, qid) { while (can && qid != 0L) { delay(1500); if (pc?.player?.playbackState == androidx.media3.common.Player.STATE_ENDED) { try { call("party_next", "p_party" to pid, "p_ended_queue" to qid) } catch (e: Exception) { PartyLog.add("ended next failed: ${e.message}") }; break } } }
    var themeTick by remember { mutableIntStateOf(0) }
    // this phone's own background choice for the room: a soft gradient (default), the playing song's cover, the room's photo, or a flat solid colour
    val bgMode = S.s("party_bgmode_$pid", "gradient")
    val bgPath = s.optString("bg_path").takeIf { it.isNotBlank() && it != "null" }
    var bgBmp by remember { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    LaunchedEffect(bgPath, bgMode) {
        bgBmp = if (bgPath == null || bgMode != "photo") null else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Api.storageGet("party-bg", bgPath)?.let { b -> try { android.graphics.BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap() } catch (e: Exception) { null } } }
    }
    var coverBmp by remember { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    LaunchedEffect(cur?.cover, bgMode) {
        coverBmp = if (bgMode != "cover" || cur?.cover == null) null else Api.urlBytes(cur!!.cover!!)?.let { b -> try { android.graphics.BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap() } catch (e: Exception) { null } }
    }
    val effBg = if (bgMode == "cover") coverBmp else bgBmp
    val effBlur = if (bgMode == "cover") 60 else s.optInt("bg_blur")
    val pickBg = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            try {
                val bytes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    ctx.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, o) }
                    var sample = 1; while (maxOf(o.outWidth, o.outHeight) / sample > 1600) sample *= 2
                    val bmp = ctx.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }) } ?: throw ApiError("Could not read the photo")
                    val out = java.io.ByteArrayOutputStream(); bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, out); out.toByteArray()
                }
                val path = "$pid/bg${System.currentTimeMillis() / 1000}.jpg"
                Api.storagePut("party-bg", path, bytes, "image/jpeg")
                call("party_set_background", "p_party" to pid, "p_path" to path, "p_blur" to s.optInt("bg_blur")); tick++
            } catch (e: Exception) { Toast.makeText(ctx, "Could not set the background. Try a smaller photo.", Toast.LENGTH_SHORT).show() }
        }
    }
    var confirmEnd by remember { mutableStateOf(false) }
    PartyBackdrop(tint = remember(themeTick, bgMode) { partyTheme(pid) }, bg = effBg, blur = effBlur, solid = bgMode == "solid") {
        val imeOpen = WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0
        val hideTop = imeOpen && tab == 1
        Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.wi_back), null, Modifier.size(26.dp).clickable(onClick = onBack), tint = Color.White)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(s.optString("name"), style = ts(20, FontWeight.Bold), maxLines = 1)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (admin) "You are the host  ·  ${members.length()} listening" else "${members.length()} listening", style = ts(13, color = Color(0xFFCFC8D9)))
                        RoomTimer(s.optString("created_at")) } }
                Spacer(Modifier.width(16.dp)); Icon(painterResource(R.drawable.settings), null, Modifier.size(24.dp).clickable { settings = true }, tint = Color.White)
            }
            val headerBlock: @Composable () -> Unit = { Column {
            Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp).fillMaxWidth().glass(RoundedCornerShape(20.dp)).padding(horizontal = 16.dp, vertical = 10.dp)) {
                Text("Room code", style = ts(12, color = Color(0xFFCFC8D9)))
                Text(s.optString("code"), style = ts(30, FontWeight.Bold, W.Pink), maxLines = 1, softWrap = false)
                Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.height(40.dp).glass(RoundedCornerShape(50), 0.8f).clickable { (ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("code", s.optString("code"))); Toast.makeText(ctx, "Code copied", Toast.LENGTH_SHORT).show() }.padding(horizontal = 16.dp), contentAlignment = Alignment.Center) { Text("Copy", style = ts(14, FontWeight.SemiBold), maxLines = 1) }
                Spacer(Modifier.width(8.dp))
                Box(Modifier.height(40.dp).glass(RoundedCornerShape(50), 0.8f).clickable { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "Join my Wavy party! Room code: ${s.optString("code")}\n\nGet the app (Android, tap the APK, allow install from this source if asked): $WAVY_DOWNLOAD\n\nAlready have Wavy? Tap this link, then tap Join: com.wavy.app://party?code=${s.optString("code")}\n\nOr open Wavy > Party, type the code or tap Scan QR."), "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.padding(horizontal = 16.dp), contentAlignment = Alignment.Center) { Text("Invite", style = ts(14, FontWeight.SemiBold), maxLines = 1) }
                Spacer(Modifier.width(8.dp))
                Box(Modifier.height(40.dp).glass(RoundedCornerShape(50), 0.8f).clickable { showQr = true }.padding(horizontal = 16.dp), contentAlignment = Alignment.Center) { Text("QR", style = ts(14, FontWeight.SemiBold), maxLines = 1) }
                }
            }
            // now playing
            Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth().glass(RoundedCornerShape(16.dp)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(cur?.cover, 64.dp, 10)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(cur?.title ?: "Nothing playing yet", style = ts(17, FontWeight.SemiBold), maxLines = 1)
                    Text(cur?.artist ?: "Add a song to the queue", style = ts(13, color = Color(0xFFCFC8D9)), maxLines = 1) }
                if (cur != null) {
                    if (can) Icon(painterResource(if (playing) R.drawable.wavy_pause else R.drawable.wavy_play), null, Modifier.size(40.dp).clickable { scope.launch { try { call("party_set_playback", "p_party" to pid, "p_is_playing" to !playing, "p_position_ms" to (pc?.player?.currentPosition ?: 0L)); tick++ } catch (e: Exception) { PartyLog.add("play/pause failed: ${e.message}") } } }, tint = Color.White)
                    Spacer(Modifier.width(10.dp))
                    Icon(painterResource(R.drawable.wavy_next), null, Modifier.size(34.dp).clickable { scope.launch { try { if (can) call("party_next", "p_party" to pid, "p_ended_queue" to qid) else call("party_skip_vote", "p_party" to pid); tick++ } catch (e: Exception) { PartyLog.add("next/skip failed: ${e.message}") } } }, tint = Color.White)
                }
            }
            // thin progress line under the card: each phone reads its own synced player, so everyone sees the room's position
            if (cur != null && pc != null) {
                var linePos by remember(cur.id) { mutableStateOf(0L) }
                LaunchedEffect(cur.id) { while (true) { linePos = pc.player.currentPosition.coerceAtLeast(0L); kotlinx.coroutines.delay(500) } }
                val frac = if (cur.dur > 0) (linePos / (cur.dur * 1000f)).coerceIn(0f, 1f) else 0f
                Box(Modifier.padding(horizontal = 20.dp, vertical = 2.dp).fillMaxWidth().height(3.dp).clip(RoundedCornerShape(50)).background(Color(0x22FFFFFF))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(frac).clip(RoundedCornerShape(50)).background(W.Pink))
                }
            }
            if (cur != null && pc != null) {
                // time-synced lyrics in the same style as the big player. Every phone loads and follows them on its own synced player, so host and guests see the same line.
                var plyr by remember(cur.id) { mutableStateOf<List<LyricLine>>(emptyList()) }
                var plDone by remember(cur.id) { mutableStateOf(false) }
                var pLine by remember(cur.id) { mutableIntStateOf(-1) }
                var pPos by remember(cur.id) { mutableStateOf(0L) }
                var pStyle by remember { mutableIntStateOf(S.f("lyric_style", 0f).toInt()) }
                LaunchedEffect(cur.id) { plyr = try { fetchLyrics(ctx, cur.id, cur.title, cur.artist, cur.dur, null).filter { it.t >= 0 } } catch (e: Exception) { emptyList() }; plDone = true }
                LaunchedEffect(cur.id, plyr) { while (true) { val p = pc.player.currentPosition.coerceAtLeast(0L); pPos = p; pLine = plyr.indexOfLast { it.t <= p - LyricOff.ms }; delay(200) } }
                // fixed height, clipped: a longer lyric line scrolls inside its own box and never pushes the room header down (Ayush, Dec 11)
                Box(Modifier.padding(horizontal = 20.dp, vertical = 10.dp).fillMaxWidth().height(120.dp).clipToBounds(), contentAlignment = Alignment.CenterStart) {
                    if (plyr.isNotEmpty() && pLine >= 0) LyricsView(plyr, pLine, pPos, pStyle, Modifier.fillMaxWidth().clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) { pStyle = (pStyle + 1) % LYRIC_STYLES.size; S.put("lyric_style", pStyle.toFloat()) })
                    else if (plDone && plyr.isEmpty()) Text("No synced lyrics for this song", style = ts(13, color = Color(0xFFCFC8D9)))
                }
            }
            run {
                // shared volume slider: only when "Party volume control" is on in Settings (Ayush Dec 4: the always-on slider lagged the app;
                // the option belongs in Settings and appears here only when switched on). The host's drags broadcast to the room, debounced.
                if (volCtrl) {
                // each person sets their own volume in the room; the host can lock it for members
                val volLocked = lockInfo?.optJSONObject("locks")?.optBoolean("volume") == true && s?.optString("my_role") != "admin" &&
                    (lockInfo?.optJSONArray("mine")?.let { a -> (0 until a.length()).none { a.optString(it) == "volume" } } ?: true)
                LaunchedEffect(volLocked) { if (volLocked) { vol = 1f; pc?.service?.playerVolume?.value = 1f } }
                Row(Modifier.padding(horizontal = 20.dp, vertical = 2.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (volLocked) "Volume locked by host" else "Volume", Modifier.width(if (volLocked) 150.dp else 64.dp), style = ts(12, color = Color(0xFFCFC8D9)))
                    androidx.compose.material3.Slider(vol, { v -> vol = v; pc?.service?.playerVolume?.value = v
                        if (isHost && !volLocked) { volPush?.cancel(); volPush = scope.launch { delay(400); try { call("party_set_host_volume", "p_party" to pid, "p_vol" to (v * 100).toInt()); PartyLog.add("room volume ${(v * 100).toInt()}%") } catch (e: Exception) { PartyLog.add("room volume failed: ${e.message}") } } } }, Modifier.weight(1f), enabled = !volLocked, colors = androidx.compose.material3.SliderDefaults.colors(thumbColor = W.Pink, activeTrackColor = W.Pink, inactiveTrackColor = Color(0x33FFFFFF), disabledThumbColor = Color(0x55FFFFFF), disabledActiveTrackColor = Color(0x33FFFFFF)))
                }
                }
            }
            if (cur != null && !can) Text("Skip votes ${skip.optInt("votes")}/${skip.optInt("needed")}", Modifier.padding(start = 20.dp, top = 6.dp), style = ts(12, color = Color(0xFFCFC8D9)))
            val inSyncPad = if (androidx.compose.ui.platform.LocalConfiguration.current.let { it.screenWidthDp >= Breakpoints.EXPANDED && it.screenWidthDp > it.screenHeightDp }) 0.dp else 4.dp
            Row(Modifier.padding(horizontal = 16.dp, vertical = inSyncPad).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                // honest state: while THIS phone has not finished loading the room's song, say "Loading song..." instead of a stale "Catching up"
                val stillLoading = cur != null && !(pc?.player?.currentMediaItem?.mediaId == cur.id && pc.player.playbackState == androidx.media3.common.Player.STATE_READY)
                val link = PartySyncMath.linkState(PartyClock.state, PartyRealtime.connected, driftMs, stillLoading)
                Row(Modifier.glass(RoundedCornerShape(50), 0.8f).clickable { if (loadStuck) retryTick++ else calOpen = true }.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(when (link) { PartySyncMath.PartyLink.InStep -> Color(0xFF5BE38A); PartySyncMath.PartyLink.CatchingUp, PartySyncMath.PartyLink.Reconnecting, PartySyncMath.PartyLink.Loading -> Color(0xFFFFB454); else -> W.Pink }))
                    Text(if (loadStuck) "Could not load - tap to retry" else when (link) { PartySyncMath.PartyLink.InStep -> "In sync"; PartySyncMath.PartyLink.Loading -> "Loading song..."; PartySyncMath.PartyLink.CatchingUp -> "Catching up"; PartySyncMath.PartyLink.Reconnecting -> "Reconnecting..."; PartySyncMath.PartyLink.Connecting -> "Connecting..."; else -> "Syncing with the room" }, Modifier.padding(start = 8.dp), style = ts(12, FontWeight.Medium, Color(0xFFCFC8D9)))
                }
                Spacer(Modifier.weight(1f))
                Text(if (PartyState.full) "Exit full screen" else "Full screen", Modifier.clip(RoundedCornerShape(50)).clickable { PartyState.full = !PartyState.full }.padding(horizontal = 6.dp, vertical = 6.dp), style = ts(12, color = W.Pink))
            }
            } }
            val tabsBlock: @Composable () -> Unit = {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Queue", "Chat", "People").forEachIndexed { i, n -> Box(Modifier.weight(1f).then(if (tab == i) Modifier.clip(RoundedCornerShape(50)).background(W.Pink) else Modifier.glass(RoundedCornerShape(50), 0.8f)).clickable { tab = i }.padding(vertical = 9.dp), contentAlignment = Alignment.Center) { Text(n, style = ts(14, FontWeight.SemiBold), maxLines = 1) } }
                Box(Modifier.weight(1f).glass(RoundedCornerShape(50), 0.8f).clickable { showUltron = true }.padding(vertical = 9.dp), contentAlignment = Alignment.Center) { Text("Ultron", style = ts(14, FontWeight.SemiBold), maxLines = 1) }
            }
            }
            val wide = androidx.compose.ui.platform.LocalConfiguration.current.let { it.screenWidthDp >= Breakpoints.EXPANDED && it.screenWidthDp > it.screenHeightDp }
            val restBlock: @Composable ColumnScope.() -> Unit = {
            // shown from the app root, not in a Dialog window: a Dialog got no status bar or keyboard insets, so the input sat under the keyboard and bubbles ran under the status bar
            if (showUltron) ShowSheet(onGone = { showUltron = false }) { dismiss -> androidx.activity.compose.BackHandler(true) { dismiss() }; Box(Modifier.fillMaxSize()) { AiChatScreen("agent", "Ultron", "Hey, it's Ultron. This chat is private: only you see it, even inside the room.", pc) { dismiss() } } }
            when (tab) {
                0 -> Column(Modifier.weight(1f)) {
                    val searchRow: @Composable () -> Unit = {
                    var qFocus by remember { mutableStateOf(false) }
                    val qFocusA by animateFloatAsState(if (qFocus) 1f else 0f, tween(220), label = "qfocus")
                    Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(48.dp).graphicsLayer { val k = 1f + 0.015f * qFocusA; scaleX = k; scaleY = k }.glass(RoundedCornerShape(50), 0.9f + 0.7f * qFocusA).padding(start = 16.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(painterResource(R.drawable.wi_search), null, Modifier.padding(end = 10.dp).size(20.dp), tint = Color(0xB3FFFFFF))
                        androidx.compose.foundation.text.BasicTextField(q, { q = it }, Modifier.weight(1f).onFocusChanged { qFocus = it.isFocused }, singleLine = true, textStyle = ts(15),
                            cursorBrush = SolidColor(W.Pink), decorationBox = { inner -> if (q.isEmpty()) Text("Search a song to add", style = ts(15, color = Color(0x99FFFFFF))); inner() })
                        Icon(painterResource(R.drawable.wi_mic), "Voice search", tint = Color.White, modifier = Modifier.size(34.dp).clip(CircleShape).clickable { showMic = true }.padding(5.dp))
                    }
                    }
                    if (showMic) MicScreen(onClose = { showMic = false }, onResult = { said -> showMic = false; q = said })
                    var plShow by remember { mutableStateOf(false) }
                    var myPls by remember { mutableStateOf<List<Pair<Long, String>>>(emptyList()) }
                    val plLink: @Composable () -> Unit = {
                    Text("Add one of my playlists", Modifier.padding(start = 20.dp, top = 8.dp, bottom = 4.dp).clickable { plShow = !plShow; if (plShow) scope.launch { myPls = try { val arr = (Api.rpc("profile_stats") as? JSONObject)?.optJSONArray("playlists"); (0 until (arr?.length() ?: 0)).map { arr!!.getJSONObject(it) }.map { it.optLong("id") to (if (it.optBoolean("is_favourite")) "Favourites" else it.optString("name")) } } catch (e: Exception) { emptyList() } } }, style = ts(13, FontWeight.SemiBold, W.Pink))
                    }
                    val plList: @Composable () -> Unit = {
                    if (plShow) Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp)) {
                        if (myPls.isEmpty()) Text("No playlists found.", style = ts(13, color = W.Dim))
                        myPls.forEach { (plId, plName) -> Text(plName, Modifier.fillMaxWidth().clickable { plShow = false; scope.launch { try { val n = call("party_add_playlist", "p_party" to pid, "p_playlist" to plId); tick++; Toast.makeText(ctx, "Added $n songs from $plName", Toast.LENGTH_SHORT).show() } catch (e: Exception) { Toast.makeText(ctx, humanErr(e), Toast.LENGTH_SHORT).show() } } }.padding(vertical = 9.dp), style = ts(15), maxLines = 1) }
                    }
                    }
                    val curId = cur?.id
                    var sugg by remember(curId) { mutableStateOf<List<Track>>(emptyList()) }
                    LaunchedEffect(curId) {
                        if (curId == null) return@LaunchedEffect
                        sugg = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            try {
                                val r = com.metrolist.innertube.YouTube.next(com.metrolist.innertube.models.WatchEndpoint(videoId = curId, playlistId = "RDAMVM" + curId)).getOrNull()
                                Played.filter(LangGuard.filter((r?.items ?: emptyList()).mapNotNull { it.asTrack() }.filter { it.id != curId && LangGuard.matches(it, cur?.let { c -> LangGuard.lang(c) }) })).filter { TasteProfile.affinity(it.artist) >= -2.5 }.sameVibe(cur?.title ?: "", 8)
                            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { emptyList() }
                        }
                    }
                    val addSong = { t: Track -> scope.launch { try { call("party_add_external_song", "p_party" to pid, "p_video_id" to t.id, "p_title" to t.title, "p_artist" to t.artist, "p_cover" to (t.cover ?: ""), "p_dur" to t.dur); q = ""; tick++ } catch (e: Exception) { Toast.makeText(ctx, humanErr(e), Toast.LENGTH_SHORT).show() } } }
                    LazyColumn(Modifier.weight(1f).edgeFade(), contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp), flingBehavior = hpFling()) {
                        if (!wide) item { headerBlock() }
                        if (!wide) item { tabsBlock() }
                        item { searchRow() }
                        if (q.length >= 2 && acs.isNotEmpty()) item { LazyRow(Modifier.padding(top = 8.dp), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(acs) { a -> Text(a, Modifier.glass(RoundedCornerShape(50), 0.8f).clickable { q = a }.padding(horizontal = 14.dp, vertical = 7.dp), style = ts(13), maxLines = 1) } } }
                        if (q.length >= 2 && found.isEmpty()) item { Text(if (searching) "Searching..." else "No songs found. Try the artist name or fewer words.", Modifier.padding(horizontal = 20.dp, vertical = 14.dp), style = ts(13, color = W.Dim)) }
                        item { plLink() }
                        item { plList() }
                        if (q.length < 2 && cur != null) {
                            item { Text("Now playing", Modifier.padding(start = 20.dp, top = 6.dp, bottom = 4.dp), style = ts(15, FontWeight.SemiBold, Color(0xFFCFC8D9))) }
                            item { Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).glass(RoundedCornerShape(18.dp), 0.8f).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Cover(cur.cover, 48.dp, 8)
                                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) { Text(cur.title, style = ts(16, FontWeight.SemiBold), maxLines = 1); Text(cur.artist, style = ts(12, color = Color(0xFFB9B2C4)), maxLines = 1) }
                            } }
                            if (sugg.isNotEmpty()) {
                                item { Text("Suggested to add", Modifier.padding(start = 20.dp, top = 14.dp, bottom = 2.dp), style = ts(15, FontWeight.SemiBold, Color(0xFFCFC8D9))) }
                                items(sugg) { t -> TrackRow(t, null) { addSong(t) } }
                            }
                            if (queue.length() > 0) item { Text("Queue", Modifier.padding(start = 20.dp, top = 14.dp, bottom = 2.dp), style = ts(15, FontWeight.SemiBold, Color(0xFFCFC8D9))) }
                        }
                        if (q.length >= 2) items(found) { t -> TrackRow(t, null) { scope.launch { try { call("party_add_external_song", "p_party" to pid, "p_video_id" to t.id, "p_title" to t.title, "p_artist" to t.artist, "p_cover" to (t.cover ?: ""), "p_dur" to t.dur); q = ""; tick++ } catch (e: Exception) { Toast.makeText(ctx, humanErr(e), Toast.LENGTH_SHORT).show() } } } }
                        else if (queue.length() == 0) item { Column(Modifier.fillMaxWidth().padding(top = 36.dp, start = 32.dp, end = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(painterResource(R.drawable.wi_queue), null, Modifier.size(56.dp), tint = Color(0x66FFFFFF))
                            Text("The queue is empty", Modifier.padding(top = 14.dp), style = ts(18, FontWeight.SemiBold))
                            Text("Search a song above, or add one of your playlists. Everyone in the room can vote on what plays next.", Modifier.padding(top = 6.dp), style = ts(13, color = Color(0xFFCFC8D9)), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        } }
                        else items((0 until queue.length()).map { queue.getJSONObject(it) }.filter { it.optLong("id") !in hiddenIds }, key = { it.optLong("id") }) { it2 ->
                            val t = it2.getJSONObject("track").toTrack(); val id = it2.optLong("id")
                            Row(Modifier.animateItem().fillMaxWidth().padding(horizontal = 20.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                                Cover(t.cover, 52.dp, 8)
                                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) { Text(t.title, style = ts(16, FontWeight.SemiBold), maxLines = 1); Text("${t.artist} · added by ${it2.optString("added_by_name")}", style = ts(12, color = Color(0xFFB9B2C4)), maxLines = 1) }
                                Text("${it2.optInt("votes")}", style = ts(14, color = if (it2.optBoolean("voted")) W.Pink else Color.White))
                                Icon(painterResource(R.drawable.wi_up), null, Modifier.padding(start = 6.dp).size(26.dp).clickable { scope.launch { try { call("party_vote", "p_party" to pid, "p_queue" to id); tick++ } catch (e: Exception) { } } }, tint = if (it2.optBoolean("voted")) W.Pink else Color.White)
                                if (can) Icon(painterResource(R.drawable.wavy_play), null, Modifier.padding(start = 8.dp).size(28.dp).clickable { scope.launch { try { call("party_play_now", "p_party" to pid, "p_queue" to id); tick++ } catch (e: Exception) { } } }, tint = Color.White)
                                run {
                                    var rm by remember { mutableStateOf(false) }
                                    var plPick by remember { mutableStateOf(false) }
                                    if (plPick) AddToPlaylistDialog(t.id) { plPick = false }
                                    val mine = admin || (Api.uid.isNotEmpty() && it2.optString("added_by") == Api.uid)
                                    // a bottom sheet, like the player's 3-dot: it opens half way, scrolls inside and never moves the room behind it
                                    Icon(painterResource(R.drawable.wi_more), "More", Modifier.padding(start = 4.dp).size(30.dp).clip(CircleShape).clickable { rm = true }.padding(3.dp), tint = Color.White)
                                    if (rm) ShowSheet(onGone = { rm = false }) { dismiss ->
                                        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 10.dp)) {
                                            Text(t.title, Modifier.padding(20.dp, 6.dp), style = ts(17, FontWeight.SemiBold), maxLines = 1)
                                            PMenuItem(text = { Text("Add to playlist") }) { dismiss(); plPick = true }
                                            if (mine) PMenuItem(text = { Text("Remove from queue", color = Color(0xFFFF6B8A)) }) {
                                                dismiss()
                                                hiddenIds = hiddenIds + id
                                                scope.launch {
                                                    try {
                                                        call("party_remove_song", "p_party" to pid, "p_queue" to id)
                                                        android.util.Log.i("WavyParty", "removed queue id=" + id)
                                                        tick++
                                                    } catch (e: Exception) {
                                                        hiddenIds = hiddenIds - id
                                                        android.util.Log.i("WavyParty", "remove failed id=" + id + ": " + (e.message ?: "?"))
                                                        Toast.makeText(ctx, humanErr(e), Toast.LENGTH_SHORT).show()
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            } }
                    }
                }
                1 -> Column(Modifier.weight(1f)) {
                    var reqMode by remember { mutableStateOf(false) }
                    // rebuilt only when a new snapshot of the room arrives, not on every redraw of the chat
                    val allMsgs = remember(msgs) { (0 until msgs.length()).map { msgs.getJSONObject(it) } }
                    val reacts = remember(allMsgs) { reactionMap(allMsgs) }
                    var hidden by remember { mutableStateOf(S.s("pm_hidden_$pid", "").split(",").filter { it.isNotBlank() }.toSet()) }
                    val chatList = remember(allMsgs, hidden) { allMsgs.filter { !it.optString("body").startsWith(REACT_TAG) && it.optString("id") !in hidden }.reversed() }
                    var replyTo by remember { mutableStateOf<JSONObject?>(null) }
                    val sendReact: (String, String) -> Unit = { mid, emo -> scope.launch { try { call("party_send_message", "p_party" to pid, "p_body" to "$REACT_TAG$mid|$emo"); tick++ } catch (e: Exception) { Toast.makeText(ctx, humanErr(e), Toast.LENGTH_SHORT).show() } } }
                    val chatState = androidx.compose.foundation.lazy.rememberLazyListState()
                    WatchScroll(chatState.isScrollInProgress)
                    val atBottom = chatState.firstVisibleItemIndex <= 1
                    var lastSeen by remember { mutableIntStateOf(chatList.size) }
                    LaunchedEffect(chatList.size, atBottom) { if (atBottom) { lastSeen = chatList.size; if (chatList.isNotEmpty()) chatState.animateScrollToItem(0) } }
                    var menuMsg by remember { mutableStateOf<JSONObject?>(null) }
                    var reads by remember { mutableStateOf(emptyList<JSONObject>()) }
                    LaunchedEffect(pid) { while (true) { try { val a = Api.get("party_reads?party_id=eq.$pid&select=user_id,last_delivered_id,last_read_id") as? JSONArray; reads = (0 until (a?.length() ?: 0)).map { a!!.getJSONObject(it) } } catch (e: Exception) { }; kotlinx.coroutines.delay(8000) } }
                    val others = (0 until members.length()).map { members.getJSONObject(it) }.filter { it.optString("status") == "active" && it.optString("user_id") != Api.uid }.map { it.optString("user_id") }
                    // one tick = sent, two grey = every other member's phone has it, two coloured = every other member has opened the chat since
                    fun tickOf(m: JSONObject): Pair<String, Color> {
                        val id = m.optLong("id"); val grey = Color(0xCCFFFFFF)
                        if (others.isEmpty()) return "\u2713" to grey
                        fun row(u: String) = reads.firstOrNull { it.optString("user_id") == u }
                        return when {
                            others.all { (row(it)?.optLong("last_read_id") ?: 0L) >= id } -> "\u2713\u2713" to Color(0xFF7DF9FF)
                            others.all { (row(it)?.optLong("last_delivered_id") ?: 0L) >= id } -> "\u2713\u2713" to grey
                            else -> "\u2713" to grey
                        }
                    }
                    Box(Modifier.weight(1f)) {
                    LazyColumn(Modifier.fillMaxSize(), state = chatState, reverseLayout = true, contentPadding = PaddingValues(16.dp)) {
                        itemsIndexed(chatList, key = { _, m -> m.optLong("id") }) { idx, m ->
                            val body = m.optString("body")
                            val older = chatList.getOrNull(idx + 1); val newer = chatList.getOrNull(idx - 1)
                            val zNow = msgTime(m); val zOld = older?.let { msgTime(it) }
                            if (zNow != null && (zOld == null || zOld.toLocalDate() != zNow.toLocalDate())) Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                                Text(dayLabel(zNow), Modifier.glass(RoundedCornerShape(50), 0.8f).padding(horizontal = 12.dp, vertical = 4.dp), style = ts(12, FontWeight.Medium, Color(0xFFCFC8D9)))
                            }
                            val groupedWithOlder = older != null && isPlainMsg(older) && isPlainMsg(m) && older.optString("user_id") == m.optString("user_id") && zOld != null && zNow != null && zOld.toLocalDate() == zNow.toLocalDate() && java.time.Duration.between(zOld, zNow).abs().toMinutes() < 5
                            val groupedWithNewer = newer != null && isPlainMsg(newer) && isPlainMsg(m) && newer.optString("user_id") == m.optString("user_id") && msgTime(newer).let { zn -> zn != null && zNow != null && zn.toLocalDate() == zNow.toLocalDate() && java.time.Duration.between(zNow, zn).abs().toMinutes() < 5 }
                            if (body.startsWith(ULTRON_TAG)) {
                                Column(Modifier.padding(vertical = 6.dp)) {
                                    Text("Ultron (AI)", style = ts(12, FontWeight.SemiBold, color = W.Pink))
                                    Text(body.removePrefix(ULTRON_TAG), Modifier.padding(top = 4.dp).widthIn(max = 300.dp).glass(RoundedCornerShape(16.dp)).padding(horizontal = 12.dp, vertical = 8.dp), style = ts(15))
                                }
                            } else if (body.startsWith("\u266AREQ|")) {
                                val f = body.split("|"); val vid = f.getOrNull(1) ?: ""; val ti = f.getOrNull(2) ?: ""; val ar = f.getOrNull(3) ?: ""; val du = f.getOrNull(4)?.toIntOrNull() ?: 0
                                val cv = "https://i.ytimg.com/vi/$vid/mqdefault.jpg"
                                Column(Modifier.padding(vertical = 6.dp)) {
                                    Text(m.optString("name") + " suggests a song", style = ts(12, FontWeight.SemiBold, color = W.Pink))
                                    Row(Modifier.padding(top = 4.dp).fillMaxWidth().glass(RoundedCornerShape(14.dp)).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Cover(cv, 52.dp, 8)
                                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) { Text(ti, style = ts(15, FontWeight.SemiBold), maxLines = 1); Text(ar, style = ts(12, color = Color(0xFFCFC8D9)), maxLines = 1) }
                                        Text("Add", Modifier.glass(RoundedCornerShape(50), 0.8f).clickable { scope.launch { try { call("party_add_external_song", "p_party" to pid, "p_video_id" to vid, "p_title" to ti, "p_artist" to ar, "p_cover" to cv, "p_dur" to du); tick++; Toast.makeText(ctx, "Added to the queue", Toast.LENGTH_SHORT).show() } catch (e: Exception) { Toast.makeText(ctx, humanErr(e), Toast.LENGTH_SHORT).show() } } }.padding(16.dp, 8.dp), style = ts(14, FontWeight.SemiBold, Color.White))
                                    }
                                }
                            } else if (body.startsWith("\uD83C\uDF99VOICE|")) {
                                val f = body.split("|"); val vp = f.getOrNull(1) ?: ""; val total = f.getOrNull(2)?.toIntOrNull() ?: 0; val wave = f.getOrNull(3) ?: ""
                                val mine = m.optString("user_id") == Api.uid
                                var vState by remember(vp) { mutableStateOf(0) }
                                var vProg by remember(vp) { mutableStateOf(0f) }
                                var vSpeed by remember(vp) { mutableStateOf(1f) }
                                val hold = remember(vp) { arrayOfNulls<android.media.MediaPlayer>(1) }
                                DisposableEffect(vp) { onDispose { try { hold[0]?.release() } catch (e: Exception) { }; hold[0] = null } }
                                LaunchedEffect(vState) { while (vState == 2) { val p = hold[0]; vProg = try { if (p != null && p.duration > 0) p.currentPosition.toFloat() / p.duration else 0f } catch (e: Exception) { 0f }; kotlinx.coroutines.delay(120) } }
                                val shownSec = if (vState == 2) (total * (1f - vProg)).toInt().coerceAtLeast(0) else total
                                val hhmm = try { java.time.OffsetDateTime.parse(m.optString("created_at")).atZoneSameInstant(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("HH:mm")) } catch (e: Exception) { "" }
                                Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 1.dp).pointerInput(m) { var acc = 0f; detectHorizontalDragGestures(onDragEnd = { if (acc > 120f) replyTo = m; acc = 0f }, onDragCancel = { acc = 0f }) { _, d -> acc += d } }, horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
                                    Column(Modifier.widthIn(max = 280.dp).clip(RoundedCornerShape(18.dp)).background(if (mine) W.Pink.copy(alpha = 0.55f) else Color(0x26FFFFFF)).combinedClickable(onClick = { }, onLongClick = { menuMsg = m }).padding(horizontal = 12.dp, vertical = 8.dp)) {
                                        if (!mine) Text(m.optString("name"), style = ts(12, FontWeight.SemiBold, color = W.Pink))
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Box(Modifier.size(38.dp).clip(CircleShape).background(Color(0x33FFFFFF)).clickable(enabled = vState != 1) {
                                                if (vState == 2) { try { hold[0]?.release() } catch (e: Exception) { }; hold[0] = null; vState = 0; vProg = 0f }
                                                else { vState = 1
                                                scope.launch { try {
                                                    val bytes = Api.storageGet("party-voice", vp) ?: throw ApiError("gone")
                                                    val fl = java.io.File(ctx.cacheDir, "vc_" + vp.hashCode() + ".m4a"); kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { fl.writeBytes(bytes) }
                                                    val mp = android.media.MediaPlayer(); mp.setDataSource(fl.absolutePath); mp.prepare(); hold[0] = mp; mp.setOnCompletionListener { try { it.release() } catch (e: Exception) { }; hold[0] = null; vState = 0; vProg = 0f }
                                                    mp.start(); try { mp.playbackParams = mp.playbackParams.setSpeed(vSpeed) } catch (e: Exception) { }; vState = 2
                                                } catch (e: Exception) { vState = 0; Toast.makeText(ctx, "This voice clip is not available.", Toast.LENGTH_SHORT).show() } } }
                                            }, contentAlignment = Alignment.Center) {
                                                if (vState == 1) Text("\u2026", style = ts(16, FontWeight.Bold)) else Icon(painterResource(if (vState == 2) R.drawable.wavy_pause else R.drawable.wavy_play), null, Modifier.size(22.dp), tint = Color.White)
                                            }
                                            androidx.compose.foundation.Canvas(Modifier.padding(horizontal = 10.dp).width(116.dp).height(30.dp)) {
                                                val real = wave.length >= 8; val n = if (real) wave.length else 28; val gap = size.width / n
                                                for (i in 0 until n) {
                                                    val lvl = if (real) (wave[i] - '0').coerceIn(0, 9) / 9f else 0.25f; val h = (0.12f + 0.88f * lvl) * size.height
                                                    drawLine(if (i.toFloat() / n < vProg) Color.White else Color(0x66FFFFFF), androidx.compose.ui.geometry.Offset(i * gap + gap / 2, (size.height - h) / 2), androidx.compose.ui.geometry.Offset(i * gap + gap / 2, (size.height + h) / 2), strokeWidth = gap * 0.55f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                                                }
                                            }
                                            Text(if (vSpeed == 1f) "1x" else if (vSpeed == 2f) "2x" else "1.5x", Modifier.glass(RoundedCornerShape(50), 0.8f).clickable {
                                                vSpeed = if (vSpeed == 1f) 1.5f else if (vSpeed == 1.5f) 2f else 1f
                                                try { hold[0]?.let { it.playbackParams = it.playbackParams.setSpeed(vSpeed) } } catch (e: Exception) { }
                                            }.padding(horizontal = 8.dp, vertical = 3.dp), style = ts(11, FontWeight.SemiBold))
                                        }
                                        Row(Modifier.align(Alignment.End)) {
                                            Text("${shownSec / 60}:${"%02d".format(shownSec % 60)}  $hhmm", style = ts(10, color = Color(0xCCFFFFFF)))
                                            if (mine) { val (tk, tc) = tickOf(m); Text(" $tk", style = ts(11, FontWeight.Bold, tc)) }
                                        }
                                    }
                                }
                            } else {
                                val mine = m.optString("user_id") == Api.uid
                                val hhmm = try { java.time.OffsetDateTime.parse(m.optString("created_at")).atZoneSameInstant(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("HH:mm")) } catch (e: Exception) { "" }
                                Row(Modifier.fillMaxWidth().padding(top = if (groupedWithOlder) 2.dp else 8.dp, bottom = 1.dp).pointerInput(m) { var acc = 0f; detectHorizontalDragGestures(onDragEnd = { if (acc > 120f && body != DEL_TAG) replyTo = m; acc = 0f }, onDragCancel = { acc = 0f }) { _, d -> acc += d } }, horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
                                    val tailR = 5.dp; val fullR = 18.dp
                                    Column(Modifier.widthIn(max = 280.dp).clip(RoundedCornerShape(topStart = if (!mine && groupedWithOlder) tailR else fullR, topEnd = if (mine && groupedWithOlder) tailR else fullR, bottomStart = if (mine || groupedWithNewer) fullR else tailR, bottomEnd = if (!mine || groupedWithNewer) fullR else tailR)).background(if (mine) W.Pink.copy(alpha = 0.55f) else Color(0x26FFFFFF)).combinedClickable(onClick = { }, onLongClick = { menuMsg = m }).padding(horizontal = 12.dp, vertical = 8.dp)) {
                                        if (!mine && !groupedWithOlder) Text(m.optString("name"), style = ts(12, FontWeight.SemiBold, color = W.Pink))
                                        val rp = replyParts(body)
                                        if (rp != null) Column(Modifier.padding(bottom = 4.dp).clip(RoundedCornerShape(8.dp)).background(Color(0x26000000)).padding(horizontal = 8.dp, vertical = 4.dp)) {
                                            Text(rp[1], style = ts(11, FontWeight.SemiBold, Color(0xFFE6D7FF)), maxLines = 1); Text(rp[2], style = ts(12, color = Color(0xFFE6E0F0)), maxLines = 1)
                                        }
                                        if (body == DEL_TAG) Text("This message was deleted", style = ts(14, color = Color(0xB3FFFFFF)).copy(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)) else Text(shownText(body), style = ts(15))
                                        if (hhmm.isNotEmpty() && !groupedWithNewer) Row(Modifier.align(Alignment.End)) {
                                            Text(hhmm, style = ts(10, color = Color(0xCCFFFFFF)))
                                            if (mine && body != DEL_TAG) { val (tk, tc) = tickOf(m); Text(" $tk", style = ts(11, FontWeight.Bold, tc)) }
                                        }
                                    }
                                }
                                val rx = reacts[m.optString("id")]
                                if (rx != null && rx.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
                                    rx.values.groupBy { it }.entries.sortedByDescending { it.value.size }.forEach { (emo, l) ->
                                        val minee = rx[Api.uid] == emo
                                        Text("$emo ${l.size}", Modifier.padding(horizontal = 2.dp).clip(RoundedCornerShape(50)).background(if (minee) W.Pink.copy(alpha = 0.45f) else Color(0x26FFFFFF)).clickable { sendReact(m.optString("id"), if (minee) "-" else emo) }.padding(horizontal = 8.dp, vertical = 3.dp), style = ts(12, FontWeight.Medium))
                                    }
                                }
                            }
                        }
                    }
                    if (!atBottom) {
                        val unread = (chatList.size - lastSeen).coerceAtLeast(0)
                        Box(Modifier.align(Alignment.BottomEnd).padding(14.dp).size(44.dp).glass(CircleShape).clickable { scope.launch { chatState.animateScrollToItem(0) } }, contentAlignment = Alignment.Center) {
                            Icon(painterResource(R.drawable.wi_up), null, Modifier.size(22.dp).rotate(180f), tint = Color.White)
                            if (unread > 0) Text(if (unread > 99) "99+" else "$unread", Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-6).dp).clip(CircleShape).background(W.Pink).padding(horizontal = 6.dp, vertical = 1.dp), style = ts(11, FontWeight.Bold))
                        }
                    }
                    }
                    menuMsg?.let { mm -> androidx.compose.ui.window.Dialog({ menuMsg = null }) { Column(Modifier.glassSolid(RoundedCornerShape(22.dp)).padding(vertical = 6.dp)) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("\uD83D\uDC4D", "\u2764\uFE0F", "\uD83D\uDE02", "\uD83D\uDE2E", "\uD83D\uDE4F", "\uD83D\uDD25").forEach { e ->
                                Text(e, Modifier.clip(CircleShape).background(Color(0x1AFFFFFF)).clickable { val cur = reacts[mm.optString("id")]?.get(Api.uid); sendReact(mm.optString("id"), if (cur == e) "-" else e); menuMsg = null }.padding(8.dp), style = ts(22))
                            }
                        }
                        PMenuItem(text = { Text("Reply") }, onClick = { replyTo = mm; menuMsg = null })
                        PMenuItem(text = { Text("Copy") }, onClick = { try { (ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("message", shownText(mm.optString("body")))); Toast.makeText(ctx, "Copied", Toast.LENGTH_SHORT).show() } catch (e: Exception) { }; menuMsg = null })
                        PMenuItem(text = { Text("Delete for me") }, onClick = { hidden = hidden + mm.optString("id"); S.put("pm_hidden_$pid", hidden.joinToString(",")); menuMsg = null })
                        if (mm.optString("user_id") == Api.uid && mm.optString("body") != DEL_TAG) PMenuItem(text = { Text("Delete for everyone", color = Color(0xFFFF6B8A)) }, onClick = { menuMsg = null; scope.launch { try { call("party_delete_message", "p_party" to pid, "p_id" to mm.optLong("id")); tick++ } catch (e: Exception) { Toast.makeText(ctx, humanErr(e), Toast.LENGTH_SHORT).show() } } })
                    } } }
                    if (reqMode) Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp).fillMaxWidth().glass(RoundedCornerShape(20.dp), 0.8f).padding(bottom = 6.dp)) {
                        Row(Modifier.padding(start = 16.dp, top = 10.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Suggest a song", Modifier.weight(1f), style = ts(16, FontWeight.SemiBold))
                            Text("Close", Modifier.clip(RoundedCornerShape(50)).clickable { reqMode = false; q = "" }.padding(horizontal = 12.dp, vertical = 6.dp), style = ts(14, FontWeight.SemiBold, W.Pink))
                        }
                        PillField(q, { q = it }, "Search a song to suggest")
                        LazyColumn(Modifier.heightIn(max = 220.dp)) {
                            if (q.length < 2) item { Text("Type at least 2 letters.", Modifier.padding(16.dp), style = ts(13, color = Color(0xFFB9B2C4))) }
                            else if (found.isEmpty()) item { Text("No results yet. Check the spelling or try the artist name.", Modifier.padding(16.dp), style = ts(13, color = Color(0xFFB9B2C4))) }
                            items(if (q.length >= 2) found else emptyList()) { t -> TrackRow(t, null) {
                                val body = "\u266AREQ|${t.id}|${t.title.take(70).replace("|", " ")}|${t.artist.take(50).replace("|", " ")}|${t.dur}"
                                reqMode = false; q = ""
                                scope.launch { try { call("party_send_message", "p_party" to pid, "p_body" to body); tick++; Toast.makeText(ctx, "Suggested to the room", Toast.LENGTH_SHORT).show() } catch (e: Exception) { Toast.makeText(ctx, humanErr(e), Toast.LENGTH_SHORT).show() } } } }
                        }
                    }
                    val typers = remember { androidx.compose.runtime.mutableStateMapOf<String, Long>() }
                    var typeTick by remember { mutableLongStateOf(0L) }
                    DisposableEffect(Unit) { PartyRealtime.onTyping = { n -> typers[n] = System.currentTimeMillis() }; onDispose { PartyRealtime.onTyping = null } }
                    LaunchedEffect(typers.size) { while (typers.isNotEmpty()) { kotlinx.coroutines.delay(1000); val t = System.currentTimeMillis(); typers.filter { t - it.value > 4000 }.keys.toList().forEach { typers.remove(it) }; typeTick = t } }
                    if (typers.isNotEmpty()) Text(typers.keys.take(2).joinToString(" and ") + (if (typers.size == 1) " is typing..." else " are typing..."), Modifier.padding(horizontal = 18.dp), style = ts(12, color = Color(0xFFB9B2C4)))
                    replyTo?.let { rt -> Row(Modifier.padding(horizontal = 12.dp).fillMaxWidth().glass(RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text("Replying to " + rt.optString("name"), style = ts(12, FontWeight.SemiBold, color = W.Pink)); Text(shownText(rt.optString("body")).take(80), style = ts(13, color = Color(0xFFCFC8D9)), maxLines = 1) }
                        Text("\u2715", Modifier.clip(CircleShape).clickable { replyTo = null }.padding(8.dp), style = ts(14))
                    } }
                    var lastTypeSent by remember { mutableLongStateOf(0L) }
                    val meName = (0 until members.length()).map { members.getJSONObject(it) }.firstOrNull { it.optString("user_id") == Api.uid }?.optString("name") ?: ""
                    if (!muted) Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(painterResource(R.drawable.wi_music), null, Modifier.padding(end = 10.dp).size(28.dp).clickable { reqMode = !reqMode; q = "" }, tint = if (reqMode) W.Pink else Color.White)
                        var rec by remember { mutableStateOf<android.media.MediaRecorder?>(null) }
                        var recFile by remember { mutableStateOf<java.io.File?>(null) }
                        var recStart by remember { mutableLongStateOf(0L) }
                        val allAmps = remember { ArrayList<Int>() }
                        fun stopAndSend() {
                            val r = rec ?: return; val fl = recFile ?: return; rec = null
                            val secs = ((System.currentTimeMillis() - recStart) / 1000).toInt().coerceAtLeast(1)
                            try { r.stop() } catch (e: Exception) { }; r.release()
                            if (secs < 1) return
                            // 32 bars from the real mic level of this recording, one digit each
                            val src = allAmps.toList(); val wave = if (src.isEmpty()) "" else (0 until 32).joinToString("") { i ->
                                val lo = src.size * i / 32; val hi = maxOf(lo + 1, src.size * (i + 1) / 32)
                                val v = src.subList(lo.coerceAtMost(src.size - 1), hi.coerceAtMost(src.size)).maxOrNull() ?: 0
                                (kotlin.math.sqrt(v / 32767f) * 9f).toInt().coerceIn(0, 9).toString() }
                            scope.launch { try {
                                val bytes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { fl.readBytes() }
                                val path = "$pid/${System.currentTimeMillis() / 1000}_${Api.uid.take(8)}.m4a"
                                Api.storagePut("party-voice", path, bytes, "audio/mp4")
                                call("party_send_message", "p_party" to pid, "p_body" to "\uD83C\uDF99VOICE|$path|$secs|$wave"); tick++
                            } catch (e: Exception) { Toast.makeText(ctx, "Could not send the voice clip.", Toast.LENGTH_SHORT).show() } }
                        }
                        var recSecs by remember { mutableIntStateOf(0) }
                        var locked by remember { mutableStateOf(false) }
                        val amps = remember { androidx.compose.runtime.mutableStateListOf<Int>() }
                        val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
                        LaunchedEffect(rec) {
                            amps.clear(); allAmps.clear()
                            while (rec != null) {
                                recSecs = ((System.currentTimeMillis() - recStart) / 1000).toInt()
                                val lvl = try { rec?.maxAmplitude ?: 0 } catch (e: Exception) { 0 }
                                amps.add(lvl); if (amps.size > 36) amps.removeAt(0); allAmps.add(lvl)
                                kotlinx.coroutines.delay(100)
                            }
                            recSecs = 0; locked = false
                        }
                        fun cancelRec() { val r = rec ?: return; rec = null; try { r.stop() } catch (e: Exception) { }; r.release(); try { recFile?.delete() } catch (e: Exception) { } }
                        fun startRec() {
                            try {
                                val fl = java.io.File(ctx.cacheDir, "rec_${System.currentTimeMillis()}.m4a"); recFile = fl
                                // the voice-communication source turns on the phone's own noise suppression, echo cancelling and gain control where the device has them
                                val r = android.media.MediaRecorder(); r.setAudioSource(android.media.MediaRecorder.AudioSource.VOICE_COMMUNICATION); r.setOutputFormat(android.media.MediaRecorder.OutputFormat.MPEG_4)
                                r.setAudioEncoder(android.media.MediaRecorder.AudioEncoder.AAC); r.setAudioEncodingBitRate(48000); r.setAudioSamplingRate(32000); r.setMaxDuration(60000); r.setOutputFile(fl.absolutePath)
                                r.setOnInfoListener { _, what, _ -> if (what == android.media.MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) stopAndSend() }
                                r.prepare(); r.start(); rec = r; recStart = System.currentTimeMillis()
                            } catch (e: Exception) { rec = null; Toast.makeText(ctx, "Could not start recording.", Toast.LENGTH_SHORT).show() }
                        }
                        val micPerm = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok -> if (ok) startRec() }
                        DisposableEffect(Unit) { onDispose { try { rec?.stop() } catch (e: Exception) { }; rec?.release() } }
                        // hold to record, slide up to lock, slide left to cancel, release to send
                        val lockPx = with(androidx.compose.ui.platform.LocalDensity.current) { 70.dp.toPx() }
                        val cancelPx = with(androidx.compose.ui.platform.LocalDensity.current) { 90.dp.toPx() }
                        if (msg.isBlank() || rec != null) Icon(painterResource(R.drawable.wi_mic), null, Modifier.padding(end = 10.dp).size(28.dp).pointerInput(Unit) {
                            awaitEachGesture {
                                awaitFirstDown()
                                if (rec != null) { waitForUpOrCancellation(); return@awaitEachGesture }
                                if (ctx.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) { micPerm.launch(android.Manifest.permission.RECORD_AUDIO); waitForUpOrCancellation(); return@awaitEachGesture }
                                startRec(); hapticTick(haptic, androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                                var dx = 0f; var dy = 0f; var gone = false
                                while (true) {
                                    val c = awaitPointerEvent().changes.firstOrNull() ?: break
                                    if (!c.pressed) {
                                        if (!gone && !locked) { if (System.currentTimeMillis() - recStart < 700) { cancelRec(); Toast.makeText(ctx, "Hold the mic to record", Toast.LENGTH_SHORT).show() } else stopAndSend() }
                                        break
                                    }
                                    dx += c.positionChange().x; dy += c.positionChange().y
                                    if (!gone && !locked && dy < -lockPx) { locked = true; hapticTick(haptic, androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress) }
                                    if (!gone && !locked && dx < -cancelPx) { gone = true; cancelRec(); hapticTick(haptic, androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress) }
                                    c.consume()
                                }
                            }
                        }, tint = if (rec != null) Color(0xFFFF4D6D) else Color.White)
                        if (rec != null) Row(Modifier.weight(1f).height(58.dp).glass(RoundedCornerShape(50)).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (locked) Icon(painterResource(R.drawable.wi_trash), "Delete", Modifier.size(32.dp).clip(CircleShape).clickable { cancelRec() }.padding(4.dp), tint = Color(0xFFFF6B8A))
                            else Text("\u25CF", style = ts(14, color = Color(0xFFFF4D6D)))
                            Text("${recSecs / 60}:${"%02d".format(recSecs % 60)}", Modifier.padding(start = 8.dp), style = ts(15, FontWeight.Medium))
                            if (locked) androidx.compose.foundation.Canvas(Modifier.weight(1f).height(30.dp).padding(horizontal = 12.dp)) {
                                val n = amps.size; val gap = size.width / 36f
                                amps.forEachIndexed { i, v -> val h = (v / 12000f).coerceIn(0.08f, 1f) * size.height; drawLine(W.Pink, androidx.compose.ui.geometry.Offset(i * gap + gap / 2, (size.height - h) / 2), androidx.compose.ui.geometry.Offset(i * gap + gap / 2, (size.height + h) / 2), strokeWidth = gap * 0.55f, cap = androidx.compose.ui.graphics.StrokeCap.Round) }
                            }
                            else {
                                Text("\u2039 Slide to cancel", Modifier.weight(1f).padding(start = 12.dp), style = ts(14, color = Color(0xFFCFC8D9)))
                                Icon(painterResource(R.drawable.lock_open), "Slide up to lock", Modifier.size(22.dp), tint = Color(0xFFCFC8D9))
                            }
                            if (locked) Icon(painterResource(R.drawable.wi_up), "Send", Modifier.size(36.dp).clip(CircleShape).background(W.Pink).clickable { stopAndSend() }.padding(6.dp), tint = Color.White)
                        } else Box(Modifier.weight(1f)) { PillField(msg, { msg = it; val tn = System.currentTimeMillis(); if (it.isNotEmpty() && meName.isNotBlank() && tn - lastTypeSent > 2500) { lastTypeSent = tn; PartyRealtime.typing(meName) } }, "Message") }
                        if (rec == null && msg.isNotBlank()) Icon(painterResource(R.drawable.wi_up), null, Modifier.padding(start = 10.dp).size(30.dp).clickable { if (msg.isNotBlank()) { val rt = replyTo; val b = if (rt != null) "$REPLY_TAG${rt.optString("id")}|${rt.optString("name").replace("|", " ").take(30)}|${shownText(rt.optString("body")).replace("|", " ").take(60)}|$msg" else msg; msg = ""; replyTo = null; scope.launch { try { call("party_send_message", "p_party" to pid, "p_body" to b.take(500)); tick++
                            if (b.trimStart().startsWith("@ultron", ignoreCase = true)) {
                                val nowMs = System.currentTimeMillis()
                                if (nowMs - lastUltronAsk < 15000) Toast.makeText(ctx, "Ultron needs a few seconds between questions.", Toast.LENGTH_SHORT).show()
                                else { lastUltronAsk = nowMs
                                    val ask = b.trimStart().drop(7).trim().ifBlank { "Say hi to the room and tell what you can help with." }
                                    // "@ultron play blue eyes": a song request is searched and queued, it does not go to the chat model
                                    val songAsk = (SONG_ASK.find(ask) ?: SONG_ASK_AFTER.find(ask))?.groupValues?.get(1)?.trim()
                                    if (songAsk != null) {
                                        val hit = try { roomSearch(songAsk, 1).firstOrNull() } catch (e: Exception) { null }
                                        val said = if (hit == null) "I could not find \"${songAsk.take(40)}\". Try the artist name too."
                                        else try { call("party_add_external_song", "p_party" to pid, "p_video_id" to hit.id, "p_title" to hit.title, "p_artist" to hit.artist, "p_cover" to hit.cover, "p_dur" to hit.dur); "Added ${hit.title} by ${hit.artist} to the queue." }
                                            catch (e: Exception) { "I could not add that: ${humanErr(e)}" }
                                        call("party_send_message", "p_party" to pid, "p_body" to (ULTRON_TAG + said.take(380))); tick++
                                    } else {
                                    val rep = Ai.chatFull("room", listOf("user" to ask.take(300)))
                                    if (rep != null) { call("party_send_message", "p_party" to pid, "p_body" to (ULTRON_TAG + rep.text.take(380))); tick++ }
                                    else Toast.makeText(ctx, "Ultron could not answer right now.", Toast.LENGTH_SHORT).show() } } } } catch (e: Exception) { Toast.makeText(ctx, humanErr(e), Toast.LENGTH_SHORT).show() } } } }, tint = W.Pink)
                    } else Text("You are muted by the host.", Modifier.padding(16.dp), style = ts(13, color = W.Dim))
                }
                else -> LazyColumn(Modifier.weight(1f).edgeFade(), contentPadding = PaddingValues(bottom = 24.dp), flingBehavior = hpFling()) {
                    item {
                        Text("Listening (${members.length()})", Modifier.padding(start = 20.dp, top = 12.dp, bottom = 2.dp), style = ts(18, FontWeight.Bold))
                    }
                    items((0 until members.length()).map { members.getJSONObject(it) }, key = { it.optString("user_id") }) { m ->
                        val uid = m.optString("user_id"); var menu by remember { mutableStateOf(false) }
                        Row(Modifier.animateItem().fillMaxWidth().padding(horizontal = 20.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(42.dp).clip(CircleShape).background(W.Grad), contentAlignment = Alignment.Center) {
                                val pav = if (uid == Api.uid) rememberAvatar(androidx.compose.ui.platform.LocalContext.current) else null
                                if (pav != null) androidx.compose.foundation.Image(pav.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                                else Text(m.optString("name").take(1).uppercase(), style = ts(18, FontWeight.Bold)) }
                            Column(Modifier.weight(1f).padding(start = 12.dp)) { Text(m.optString("name"), style = ts(16, FontWeight.SemiBold))
                                val lastSeenMs = try { java.time.OffsetDateTime.parse(m.optString("last_seen")).toInstant().toEpochMilli() } catch (e: Exception) { 0L }
                                // no heartbeat for 15 s means that phone dropped (app killed or network dead); the room keeps going without it
                                val gone = m.optString("status") == "active" && lastSeenMs > 0 && (System.currentTimeMillis() + PartyClock.offsetMs) - lastSeenMs > 15000
                                val loading = m.optString("status") == "active" && m.optLong("ready_v", 0L).let { it > 0 && it < s.optJSONObject("playback")?.optLong("version") ?: 0L }.let { lag ->
                                    // the playback version moves on every pause and seek, so a member who has not re-reported yet is not "loading": only say so after 8 s of lag on the same version
                                    val key = uid + ":" + (s.optJSONObject("playback")?.optLong("version") ?: 0L); val now = android.os.SystemClock.elapsedRealtime()
                                    if (!lag) { PartyLoadSeen.map.remove(key); false } else now - PartyLoadSeen.map.getOrPut(key) { now } > 8000L }
                                if (gone) Text("Reconnecting...", style = ts(12, color = Color(0xFFFFB454)))
                                else if (loading) Text("Loading...", style = ts(12, color = Color(0xFFFFB454)))
                                else Text(when { m.optString("status") == "pending" -> "Wants to join"; m.optString("role") == "admin" -> "Host"; !m.optBoolean("can_control") -> "Listen only"; m.optBoolean("muted") -> "Muted"; else -> "Can control" }, style = ts(12, color = Color(0xFFB9B2C4))) }
                            if (uid != Api.uid) FollowChip(uid)
                            if (admin && m.optString("role") != "admin") Box {
                                if (m.optString("status") == "pending") Row { listOf("approve" to "Approve", "reject" to "Reject").forEach { (a, l) -> Text(l, Modifier.padding(start = 12.dp).clickable { scope.launch { try { call("party_member_action", "p_party" to pid, "p_user" to uid, "p_action" to a); tick++ } catch (e: Exception) { } } }, style = ts(14, FontWeight.SemiBold, if (a == "approve") W.Pink else Color.White)) } }
                            }
                        }
                    }
                    item {
                        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp).height(52.dp).clip(RoundedCornerShape(50)).background(Color(0xFFE5354F)).clickable { if (admin) confirmEnd = true else scope.launch { try { call("party_leave", "p_party" to pid); leaveRoom() } catch (e: Exception) { } } }, contentAlignment = Alignment.Center) { Text(if (admin) "End party" else "Leave room", style = ts(16, FontWeight.SemiBold)) }
                    }
                }
            }
            }
            if (wide) Row(Modifier.weight(1f).widthIn(max = 1280.dp).align(Alignment.CenterHorizontally)) {
                Column(Modifier.width(400.dp).fillMaxHeight().verticalScroll(rememberScrollState())) { headerBlock() }
                Column(Modifier.weight(1f).fillMaxHeight()) { tabsBlock(); restBlock() }
            } else {
                if (!hideTop && tab != 0) headerBlock()
                if (tab != 0) tabsBlock()
                restBlock()
            }
        }
        if (showQr) QrShowDialog(s.optString("code")) { showQr = false }
        if (nameDlg) AlertDialog(onDismissRequest = { nameDlg = false }, title = { Text("Your name in this room") }, text = { androidx.compose.material3.OutlinedTextField(nameText, { nameText = it.take(24) }, singleLine = true, placeholder = { Text("Leave empty for your profile name") }) },
            confirmButton = { Text("Save", Modifier.clickable { nameDlg = false; scope.launch { try { call("party_set_name", "p_party" to pid, "p_name" to nameText); tick++ } catch (e: Exception) { } } }.padding(12.dp), color = W.Pink) },
            dismissButton = { Text("Cancel", Modifier.clickable { nameDlg = false }.padding(12.dp), color = Color.White) })
        if (confirmEnd) AlertDialog(onDismissRequest = { confirmEnd = false }, title = { Text("End party for everyone?") }, text = { Text("Everyone in the room is removed and the room closes.") },
            confirmButton = { Text("End party", Modifier.clickable { confirmEnd = false; scope.launch { try { Api.storageClear("party-voice", pid.toString()); call("party_end", "p_party" to pid); leaveRoom() } catch (e: Exception) { } } }.padding(12.dp), color = Color(0xFFFF6B8A)) },
            dismissButton = { Text("Cancel", Modifier.clickable { confirmEnd = false }.padding(12.dp), color = Color.White) })
        if (settings) {
            val set = s.getJSONObject("settings"); val lk = lockInfo?.optJSONObject("locks")
            val myName = (0 until members.length()).map { members.getJSONObject(it) }.firstOrNull { it.optString("user_id") == Api.uid }?.optString("name") ?: ""
            PSheet("Room settings", { settings = false }) {
                PGroup("You") {
                    PRow("Your name in this room", myName, { Text("Change", color = W.Pink) }) { nameText = ""; nameDlg = true }
                }
                if (admin) {
                    PGroup("Room") {
                        PRow("Lock invite code", "Nobody new can join with the code", { WSwitch(set.optBoolean("invite_locked"), { nv -> scope.launch { try { call("party_settings", "p_party" to pid, "p_invite_locked" to nv); tick++ } catch (e: Exception) { } } }) })
                        PRow("Everyone can control playback", "Play, pause, skip and seek", { WSwitch(set.optBoolean("default_can_control"), { nv -> scope.launch { try { call("party_settings", "p_party" to pid, "p_default_can_control" to nv); tick++ } catch (e: Exception) { } } }) })
                        PRow("Auto-approve join requests", "People get in without waiting for you", { WSwitch(!set.optBoolean("require_approval"), { nv -> scope.launch { try { call("party_settings", "p_party" to pid, "p_require_approval" to !nv); tick++ } catch (e: Exception) { } } }) })
                        PRow("Auto-approve song suggestions", "Guests' suggestions join the queue by themselves", { WSwitch(set.optBoolean("auto_approve_suggestions"), { nv -> scope.launch { try { call("party_set_flags", "p_party" to pid, "p_auto_approve_suggestions" to nv); tick++ } catch (e: Exception) { } } }) })
                        PRow("Sync host volume", "Guests' phones follow your volume", { WSwitch(set.optBoolean("sync_host_volume"), { nv -> scope.launch { try { call("party_set_flags", "p_party" to pid, "p_sync_host_volume" to nv); tick++ } catch (e: Exception) { } } }) })
                    }
                    PGroup("Lock for members (you can still allow people one by one)") {
                        listOf(Triple("add", "Adding songs", "Members cannot add songs"), Triple("skip", "Skip votes", "Members cannot vote to skip"), Triple("chat", "Chat", "Members cannot send messages"), Triple("voice", "Voice clips", "Members cannot send voice clips"), Triple("volume", "Volume control", "Members cannot change their own volume in the room")).forEach { (k, l, d) ->
                            PRow(l, d, { WSwitch(lk?.optBoolean(k) == true, { nv -> scope.launch { try { call("party_set_lock", "p_party" to pid, "p_feature" to k, "p_locked" to nv); tick++ } catch (e: Exception) { Toast.makeText(ctx, "Could not change this", Toast.LENGTH_SHORT).show() } } }) })
                        }
                    }
                    PGroup("People and permissions") {
                        val others = (0 until members.length()).map { members.getJSONObject(it) }.filter { it.optString("role") != "admin" && it.optString("status") == "active" }
                        if (others.isEmpty()) PRow("Nobody else is here yet", "", {})
                        others.forEach { m ->
                            val uid = m.optString("user_id"); var menu by remember(uid) { mutableStateOf(false) }
                            PRow(m.optString("name"), when { !m.optBoolean("can_control") -> "Listen only"; m.optBoolean("muted") -> "Chat muted"; else -> "Can control" }, {
                                Box {
                                    Icon(painterResource(R.drawable.wi_more), null, Modifier.size(28.dp), tint = Color.White)
                                    if (menu) androidx.compose.ui.window.Dialog({ menu = false }) { Column(Modifier.glassSolid(RoundedCornerShape(22.dp)).padding(vertical = 6.dp)) {
                                        listOf(if (m.optBoolean("can_control")) "listen_only" to "Listen only" else "allow_control" to "Allow control", if (m.optBoolean("muted")) "unmute" to "Unmute chat" else "mute" to "Mute chat", "remove" to "Remove").forEach { (a, l) ->
                                            PMenuItem(text = { Text(l) }, onClick = { menu = false; scope.launch { try { call("party_member_action", "p_party" to pid, "p_user" to uid, "p_action" to a); tick++ } catch (e: Exception) { } } }) }
                                        val gr = lockInfo?.optJSONObject("members")?.optJSONArray(uid)
                                        val has = (0 until (gr?.length() ?: 0)).any { gr!!.optString(it) == "add" }
                                        PMenuItem(text = { Text(if (has) "Take back song adding" else "Let add songs") }, onClick = { menu = false; scope.launch { try { call("party_grant", "p_party" to pid, "p_user" to uid, "p_feature" to "add", "p_on" to !has); tick++ } catch (e: Exception) { } } })
                                    }
                                    }
                                }
                            }) { menu = true }
                        }
                    }
                    val blocked = s.optJSONArray("blocked")
                    PGroup("Blocked people (${blocked?.length() ?: 0})") {
                        if ((blocked?.length() ?: 0) == 0) PRow("Nobody is blocked", "People you remove or reject can't rejoin until you unblock them", {})
                        for (i in 0 until (blocked?.length() ?: 0)) { val b = blocked!!.getJSONObject(i)
                            PRow(b.optString("name"), "", { Text("Unblock", color = W.Pink) }) { scope.launch { try { call("party_unblock", "p_party" to pid, "p_user" to b.optString("user_id")); tick++ } catch (e: Exception) { } } } }
                    }
                    PGroup("Look") {
                        PRow("Background on this phone", "Only changes what you see", { Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf("gradient" to "Gradient", "cover" to "Cover", "photo" to "Room photo", "solid" to "Solid").forEach { (m, l) -> Text(l, Modifier.clip(RoundedCornerShape(50)).background(if (bgMode == m) W.Pink else Color(0x26FFFFFF)).clickable { S.put("party_bgmode_$pid", m); tick++ }.padding(horizontal = 10.dp, vertical = 5.dp), style = ts(12, FontWeight.Medium)) } } }) { }
                        PRow("Room background", if (bgPath != null) "Custom photo" else "Default", { Text("Choose photo", color = W.Pink) }) { pickBg.launch("image/*") }
                        if (bgPath != null) {
                            PRow("Remove background", "", { Text("Remove", color = W.Pink) }) { scope.launch { try { call("party_reset_background", "p_party" to pid); tick++ } catch (e: Exception) { } } }
                            PRow("Background blur", "", { Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                listOf("Sharp" to 0, "Soft" to 40, "Blurry" to 90).forEach { (l, v) -> Text(l, Modifier.clickable { scope.launch { try { call("party_set_background_blur", "p_party" to pid, "p_blur" to v); tick++ } catch (e: Exception) { } } }, color = if (s.optInt("bg_blur") == v) W.Pink else Color(0xFFB9B2C4)) } } })
                        }
                        PRow("Room theme", "", { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { PARTY_THEMES.forEach { (n, c) -> Box(Modifier.size(30.dp).clip(CircleShape).background(c).border(if (S.s("party_theme_$pid", "Wavy") == n) 3.dp else 1.dp, if (S.s("party_theme_$pid", "Wavy") == n) W.Pink else Color(0x55FFFFFF), CircleShape).clickable { S.put("party_theme_$pid", n); themeTick++ }) } } })
                        PRow("New code", "The old code stops working", { Text("Make new", color = W.Pink) }) { scope.launch { try { call("party_settings", "p_party" to pid, "p_new_code" to true); tick++ } catch (e: Exception) { } } }
                    }
                }
                PGroup("Logs") {
                    PRow(if (showLog) "Hide logs" else "View logs", "What this phone did in the room", { Text(if (showLog) "Hide" else "Show", color = W.Pink) }) { showLog = !showLog }
                    if (showLog) Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
                        if (PartyLog.lines.isEmpty()) Text("No events yet.", style = ts(11, color = Color(0xFFB9B2C4)))
                        PartyLog.lines.takeLast(40).reversed().forEach { Text(it, style = ts(11, color = Color(0xFFB9B2C4))) }
                    }
                }
            }
        }
    }
}


/** Party screens sit on pure black. The room colour is only a faint glow at the top. */
@Composable
fun PartyBackdrop(tint: Color, bg: androidx.compose.ui.graphics.ImageBitmap? = null, blur: Int = 0, solid: Boolean = false, content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit) {
    // the default "Wavy" room theme is plain black; the colour washes only appear when a room picks another theme
    val plain = tint == PARTY_THEMES.first().second && !solid
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(W.Bg).drawBehind {
        if (solid) drawRect(tint.copy(alpha = if (tint == PARTY_THEMES.first().second) 0f else 0.22f))
        else if (!plain) {
            drawRect(Brush.verticalGradient(listOf(tint.copy(alpha = 0.16f), Color.Transparent), 0f, size.height * 0.4f))
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, W.Pink.copy(alpha = 0.16f)), size.height * 0.62f, size.height))
        }
    }) {
        if (bg != null) {
            androidx.compose.foundation.Image(bg, null, Modifier.fillMaxSize().then(if (blur > 0) Modifier.blur((blur / 4).dp) else Modifier), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Color(0x99000000)))
        } else WallpaperLayer("party")
        content()
    }
}


/** True while this phone is in a Party room. The normal mini player is replaced by the island pill, and room songs are the only ones playing. */
/** The user's sync profile (Settings > Party Mode): how hard this phone works to stay in step with the room. */
object PartyRoomSync {
    fun profile(): String = S.s("party_sync_profile", "balanced")
    fun pollBaseMs(): Long = when (profile()) { "tight" -> 700L; "saver" -> 1600L; else -> 900L }
    fun prefetchCount(): Int = when (profile()) { "saver" -> 1; else -> S.f("party_prefetch", Perf.partyPrefetch.toFloat()).toInt().coerceIn(1, 3) }
}

class PartyPick(val list: List<Track>, val index: Int, val title: String?)
object PartyState { var localPaused by mutableStateOf(false); var changedAt = 0L; var local by mutableStateOf(false); var rejoin by mutableIntStateOf(0); var pick by mutableStateOf<PartyPick?>(null); var pid: String? = null; var canControl = false; var appCtx: android.content.Context? = null; var foreground = true; var active by mutableStateOf(false); var full by mutableStateOf(false)
    var title by mutableStateOf(""); var artist by mutableStateOf(""); var thumb by mutableStateOf<String?>(null); var playing by mutableStateOf(false); var members by mutableIntStateOf(0) }


/** Home card shown only while you are in a live party (real: asked from the server). Tap to return to it. */
@Composable
fun PartyLive(onParty: () -> Unit) {
    var nm by remember { mutableStateOf<String?>(null) }
    val act = PartyState.active
    LaunchedEffect(act) {
        if (!act) nm = null
        while (true) {
            nm = try { val a = call("party_mine") as? JSONArray; if (a != null && a.length() > 0 && a.getJSONObject(0).optString("status") == "active") a.getJSONObject(0).optString("name").ifBlank { "Your party" } else null } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { nm }
            kotlinx.coroutines.delay(15000)
        }
    }
    val n = nm ?: return
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clip(RoundedCornerShape(16.dp)).background(W.Pink.copy(alpha = 0.22f)).clickable(onClick = onParty).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text("Your party is live", style = ts(12, color = Color(0xB3FFFFFF))); Text(n, style = ts(18, FontWeight.SemiBold), maxLines = 1) }
        Text("Rejoin", style = ts(14, FontWeight.SemiBold, W.Pink))
    }
}

@Composable
private fun WSwitch(checked: Boolean, onChange: (Boolean) -> Unit) = Switch(checked, onChange, colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = W.Pink, checkedBorderColor = W.Pink))

/** Real events of this phone's room connection, newest last, kept in memory only. */
object PartyLog {
    val lines = androidx.compose.runtime.mutableStateListOf<String>()
    fun add(msg: String) { val t = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date()); lines.add("$t  $msg"); while (lines.size > 200) lines.removeAt(0) }
}

/** While this phone is in a room, a song picked anywhere in the app goes to the room instead of playing alone: it sets the room's now playing if this phone can control it, otherwise it is suggested to the room. */
object PartyBridge {
    fun route(t: Track) {
        val pid = PartyState.pid ?: return
        val ctx = PartyState.appCtx
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main).launch {
            fun say(m: String) { if (ctx != null) Toast.makeText(ctx, m, Toast.LENGTH_SHORT).show() }
            try {
                if (PartyState.canControl) {
                    val q = (call("party_add_external_song", "p_party" to pid, "p_video_id" to t.id, "p_title" to t.title, "p_artist" to t.artist, "p_cover" to "https://i.ytimg.com/vi/${t.id}/mqdefault.jpg", "p_dur" to t.dur) as? Number)?.toLong()
                    // a tap anywhere in the app used to cut the song for everyone in the room; now it only joins the room queue (the play button on the queue row is the explicit way)
                    if (q != null) { PartyLog.add("added to room queue: ${t.title}"); say("Added to the room queue") }
                } else {
                    call("party_send_message", "p_party" to pid, "p_body" to "\u266AREQ|${t.id}|${t.title.take(70).replace("|", " ")}|${t.artist.take(50).replace("|", " ")}|${t.dur}")
                    say("Suggested to the room")
                }
            } catch (e: Exception) { say(partyErr(e)) }
        }
    }
}

@Composable
fun PSheet(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0xEE0C0C10), Color(0xF4101016))))) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 12.dp, top = 18.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f), style = ts(30, FontWeight.Bold))
                    Text("Done", Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onClose).padding(horizontal = 16.dp, vertical = 10.dp), color = W.Pink, style = ts(17, FontWeight.SemiBold))
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 32.dp), content = content)
            }
        }
    }
}

@Composable
fun PGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Text(title, Modifier.padding(start = 6.dp, top = 22.dp, bottom = 8.dp), style = ts(15, FontWeight.SemiBold, Color(0xFFCFC8D9)))
    Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(20.dp), 0.8f), content = content)
}

@Composable
fun PRow(title: String, desc: String, trailing: @Composable () -> Unit, onClick: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) { Text(title, style = ts(17, FontWeight.Medium)); if (desc.isNotEmpty()) Text(desc, style = ts(13, color = Color(0xFFB9B2C4))) }
        trailing()
    }
}

private val msgTimeCache = object : LinkedHashMap<String, java.time.ZonedDateTime?>(256, 0.75f, true) { override fun removeEldestEntry(e: MutableMap.MutableEntry<String, java.time.ZonedDateTime?>?) = size > 600 }
/** Parsing a timestamp for every message on every redraw was wasteful; each one is parsed once and kept. */
private fun msgTime(m: JSONObject): java.time.ZonedDateTime? { val k = m.optString("created_at"); synchronized(msgTimeCache) { if (msgTimeCache.containsKey(k)) return msgTimeCache[k] }
    val z = try { java.time.OffsetDateTime.parse(k).atZoneSameInstant(java.time.ZoneId.systemDefault()) } catch (e: Exception) { null }; synchronized(msgTimeCache) { msgTimeCache[k] = z }; return z }
private fun isPlainMsg(m: JSONObject): Boolean { val b = m.optString("body"); return !b.startsWith("\u266AREQ|") && !b.startsWith("\uD83C\uDF99VOICE|") && !b.startsWith(REACT_TAG) && !b.startsWith(ULTRON_TAG) }
private val SONG_ASK = Regex("^(?:please\\s+)?(?:play|add|queue|chala|chalao|laga|lagao|baja|bajao)\\s+(?:the\\s+)?(?:song\\s+)?(.{2,80})$", RegexOption.IGNORE_CASE)
/** The verb after the name, the way it is said in Hinglish: "pardesi sajanwa laga do", "kesariya play karo". */
private val SONG_ASK_AFTER = Regex("^(?:(?:bhai|yaar|ultron|please)\\s+)*(?:the\\s+)?(.{2,80}?)\\s+(?:(?:song|gana|gaana)\\s+)?(?:laga|lagao|chala|chalao|baja|bajao|play|add|queue)(?:\\s+(?:do|de|dena|karo|kar|kardo|na|please|yaar|bhai))*$", RegexOption.IGNORE_CASE)
private const val ULTRON_TAG = "\u26A1ULTRON|"
private const val REACT_TAG = "\u2605REACT|"
private const val REPLY_TAG = "\u21A9REPLY|"
/** A reply message: tag|id|name|quoted text|text. Returns [id, name, quote, text], or null for a plain message. */
private fun replyParts(b: String): List<String>? { if (!b.startsWith(REPLY_TAG)) return null; val f = b.removePrefix(REPLY_TAG).split("|", limit = 4); return if (f.size == 4) f else null }
private const val DEL_TAG = "\u2205DELETED"
private fun shownText(b: String): String = if (b.startsWith("\uD83C\uDF99VOICE|")) "Voice message" else replyParts(b)?.get(3) ?: b
/** Latest reaction of each person per message: message id -> (user id -> emoji). "-" removes it. */
private fun reactionMap(all: List<JSONObject>): Map<String, Map<String, String>> {
    val out = HashMap<String, MutableMap<String, String>>()
    all.forEach { m -> val b = m.optString("body"); if (b.startsWith(REACT_TAG)) { val f = b.removePrefix(REACT_TAG).split("|"); if (f.size == 2) { val e = out.getOrPut(f[0]) { HashMap() }; if (f[1] == "-") e.remove(m.optString("user_id")) else e[m.optString("user_id")] = f[1] } } }
    return out
}
private fun dayLabel(z: java.time.ZonedDateTime): String { val today = java.time.LocalDate.now(z.zone); val d = z.toLocalDate(); return when { d == today -> "Today"; d == today.minusDays(1) -> "Yesterday"; else -> d.format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy")) } }

@Composable
fun PMenuItem(text: @Composable () -> Unit, onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 3.dp).glass(RoundedCornerShape(14.dp), 0.8f).clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 14.dp)) { ProvideTextStyle(ts(17, FontWeight.Medium)) { text() } }
}

/** Ticking clock in the room header: how long this party has been going (from the room's own created_at, counted by the server-calibrated clock). Keeps its 1 s beat inside itself so the rest of the screen does not redraw every second. */
@Composable
fun RoomTimer(createdAt: String) {
    val startMs = remember(createdAt) { try { java.time.OffsetDateTime.parse(createdAt).toInstant().toEpochMilli() } catch (e: Exception) { 0L } }
    if (startMs <= 0) return
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(startMs) { while (true) { delay(1000); nowMs = System.currentTimeMillis() + PartyClock.offsetMs } }
    val sec = ((nowMs - startMs) / 1000).coerceAtLeast(0L)
    Text("  ·  " + (if (sec >= 3600) "%d:%02d:%02d".format(sec / 3600, (sec % 3600) / 60, sec % 60) else "%02d:%02d".format((sec % 3600) / 60, sec % 60)), style = ts(13, color = Color(0xFFCFC8D9)), maxLines = 1)
}

/** Real clock calibration against the server: many tiny timed round trips, keep the fastest ones (least network noise), take their median offset. Nothing here is estimated from thin air; every number shown is a measurement taken on this phone. */
object PartyClock {
    const val SAMPLES = 12
    var n by mutableIntStateOf(0)
    var ok by mutableIntStateOf(0)                // measurements that got an answer
    var state by mutableStateOf("idle")          // idle, running, done, failed
    var bestRtt by mutableIntStateOf(0)           // fastest round trip, ms
    var medRtt by mutableIntStateOf(0)            // median of the fastest half, ms
    var offsetMs by mutableLongStateOf(0L)        // server clock minus this phone's clock, ms
    @Volatile var seekLead = 400L                  // learned: how far behind a seek lands (ms), so the next seek aims ahead by this much
    @Volatile var oneWay = 0L                      // best-case one-way delay used for sync, ms (0 = not calibrated)
    @Volatile private var lastDone = 0L
    /** Where the room is right now, from the server's own stamp: position as of its clock time plus the time that has passed since by the calibrated clock. Independent of how long this reply took to arrive. Null until the clock is calibrated. */
    fun roomPosition(pb: JSONObject): Long? {
        if (state != "done") return null
        val stamp = pb.optString("server_time").takeIf { it.isNotBlank() } ?: return null
        val at = try { java.time.OffsetDateTime.parse(stamp).toInstant().toEpochMilli() } catch (e: Exception) { return null }
        val passed = if (pb.optBoolean("is_playing")) (System.currentTimeMillis() + offsetMs - at).coerceIn(0L, 15000L) else 0L
        return pb.optLong("position_ms") + passed
    }
    /** What is playing out of this phone right now: Bluetooth earphones add a delay between the player's position and the sound reaching the ear, a speaker or a wire adds almost none. */
    private fun output(): Pair<String, Boolean> {
        val am = PartyState.appCtx?.getSystemService(android.content.Context.AUDIO_SERVICE) as? android.media.AudioManager ?: return "phone" to false
        val bt = try { am.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { it.type == 8 || it.type == 26 || it.type == 27 || it.type == 23 } } catch (e: Exception) { null }
        return if (bt != null) ("bt_" + bt.productName.toString().lowercase().take(24)) to true else "phone" to false
    }
    /** Automatic part: a typical Bluetooth delay, because Android does not report the real one reliably. */
    fun autoLatency(): Long = if (output().second) 180L else 0L
    /** Manual part, saved per output (each Bluetooth earphone by name, speaker and wire together). */
    fun manualMs(): Long = S.f("party_lat_" + output().first, 0f).toLong()
    fun setManualMs(v: Long) { S.put("party_lat_" + output().first, v.coerceIn(-300L, 600L).toFloat()) }
    fun outputName(): String = output().let { if (it.second) it.first.removePrefix("bt_").ifBlank { "Bluetooth" } else "Speaker or wire" }
    /** Total delay this phone's sound has behind its player position; the player is aimed that far ahead of the room so the sound lands together. */
    fun latency(): Long = autoLatency() + manualMs()
    suspend fun run(force: Boolean = true) {
        if (!force && state == "done" && android.os.SystemClock.elapsedRealtime() - lastDone < 300_000L) return
        val prev = state
        if (prev != "done") state = "running"
        n = 0; ok = 0
        val rtts = ArrayList<Long>(); val offs = ArrayList<Pair<Long, Long>>()
        try {
            for (i in 0 until SAMPLES) {
                val t0 = System.currentTimeMillis(); val m0 = android.os.SystemClock.elapsedRealtime()
                val srv = (call("party_time") as? Number)?.toLong()
                val rtt = android.os.SystemClock.elapsedRealtime() - m0
                if (srv != null) { rtts.add(rtt); offs.add(rtt to (srv - (t0 + rtt / 2))); ok = offs.size }
                n = i + 1
                kotlinx.coroutines.delay(120)
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { }
        if (offs.size < 4) { if (prev != "done") state = "failed"; PartyLog.add("clock calibration failed (${offs.size} samples)"); return }
        val fast = offs.sortedBy { it.first }.take(maxOf(3, offs.size / 3))
        bestRtt = fast.first().first.toInt(); medRtt = fast.map { it.first }.sorted()[fast.size / 2].toInt()
        offsetMs = fast.map { it.second }.sorted()[fast.size / 2]
        oneWay = maxOf(1L, fast.first().first / 2)
        lastDone = android.os.SystemClock.elapsedRealtime(); state = "done"; PartyLog.add("clock calibrated: ${offs.size} samples, best round trip ${bestRtt} ms, offset ${offsetMs} ms")
    }
}

@Composable
fun CalibrationCard(scope: kotlinx.coroutines.CoroutineScope, onClose: () -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        Column(Modifier.fillMaxWidth().glassSolid(RoundedCornerShape(28.dp)).padding(horizontal = 24.dp, vertical = 26.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val st = PartyClock.state
            Box(Modifier.size(76.dp), contentAlignment = Alignment.Center) {
                when (st) {
                    "running" -> CircularProgressIndicator(progress = { maxOf(0.08f, PartyClock.n / PartyClock.SAMPLES.toFloat()) }, modifier = Modifier.fillMaxSize(), color = W.Pink, trackColor = Color(0x22FFFFFF), strokeWidth = 4.dp)
                    else -> {
                        val c = if (st == "done") Color(0xFF5BE38A) else Color(0xFFFFB454)
                        Box(Modifier.fillMaxSize().clip(CircleShape).background(c.copy(alpha = 0.16f)).border(2.dp, c, CircleShape), contentAlignment = Alignment.Center) { Text(if (st == "done") "\u2713" else "!", style = ts(30, FontWeight.Bold, c)) }
                    }
                }
            }
            Text(when (st) { "done" -> "In sync"; "failed" -> "Sync is limited"; else -> "Syncing with the room" }, Modifier.padding(top = 18.dp), style = ts(20, FontWeight.Bold))
            Text(when (st) {
                "done" -> "Playback lines up with the room" + (if (PartyClock.bestRtt > 0) ". Clock difference ${PartyClock.offsetMs} ms, round trip ${PartyClock.bestRtt} ms." else ".")
                "failed" -> "Couldn't reach the room clock. Playback still follows the room, just less exactly."
                else -> "This only takes a few seconds."
            }, Modifier.padding(top = 6.dp), style = ts(14, color = Color(0xFFCFC8D9)), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            run {
                var adj by remember { mutableStateOf(PartyClock.manualMs()) }
                Column(Modifier.padding(top = 18.dp).fillMaxWidth().glass(RoundedCornerShape(18.dp), 0.8f).padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Sound delay on ${PartyClock.outputName()}", style = ts(13, color = Color(0xFFCFC8D9)))
                    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Box(Modifier.size(40.dp).glass(CircleShape, 0.8f).clickable { adj -= 20; PartyClock.setManualMs(adj) }, contentAlignment = Alignment.Center) { Text("\u2212", style = ts(20, FontWeight.SemiBold)) }
                        Text("${PartyClock.autoLatency() + adj} ms", Modifier.widthIn(min = 84.dp), style = ts(18, FontWeight.Bold), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        Box(Modifier.size(40.dp).glass(CircleShape, 0.8f).clickable { adj += 20; PartyClock.setManualMs(adj) }, contentAlignment = Alignment.Center) { Text("+", style = ts(20, FontWeight.SemiBold)) }
                    }
                    Text("If this phone sounds late, press +. If early, press \u2212.", Modifier.padding(top = 8.dp), style = ts(12, color = W.Dim), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
            if (st != "running") Row(Modifier.padding(top = 22.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (st == "failed") Box(Modifier.clip(RoundedCornerShape(50)).background(W.Pink).clickable { scope.launch { try { PartyClock.run() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { } } }.padding(horizontal = 24.dp, vertical = 11.dp)) { Text("Retry", style = ts(15, FontWeight.SemiBold)) }
                Box(Modifier.glass(RoundedCornerShape(50), 0.8f).clickable(onClick = onClose).padding(horizontal = 24.dp, vertical = 11.dp)) { Text("Close", style = ts(15, FontWeight.SemiBold)) }
            }
        }
    }
}

/** First time a member was seen lagging behind a playback version; People shows "Loading..." only after it has lasted a while. */
object PartyLoadSeen { val map = java.util.concurrent.ConcurrentHashMap<String, Long>() }


/** In a party, playing a song from another page asks first: the room or just this phone. */
@Composable
fun PartyChooser(pc: PlayerConnection?) {
    val pk = PartyState.pick
    if (pk != null) androidx.compose.ui.window.Dialog(onDismissRequest = { PartyState.pick = null }) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Color(0xFF111114)).padding(20.dp)) {
            Text(pk.list[pk.index].title, style = ts(16, FontWeight.SemiBold), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Text("You are in a party", Modifier.padding(top = 2.dp, bottom = 14.dp), style = ts(13, color = Color(0xFFCFC8D9)))
            Box(Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(50)).background(W.Pink).clickable { PartyState.pick = null; PartyBridge.route(pk.list[pk.index]) }, contentAlignment = Alignment.Center) { Text("Play in party", style = ts(15, FontWeight.SemiBold)) }
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(50)).background(Color(0x22FFFFFF)).clickable { PartyState.pick = null; PartyState.local = true; playTracks(pc, pk.list, pk.index, pk.title) }, contentAlignment = Alignment.Center) { Text("Play on your device", style = ts(15, FontWeight.SemiBold)) }
        }
    }
    if (PartyState.active && PartyState.local) Box(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 6.dp), contentAlignment = Alignment.TopCenter) {
        Row(Modifier.clip(RoundedCornerShape(50)).background(Color(0xEE1A1A1E)).clickable { PartyState.local = false; PartyState.localPaused = false; PartyState.rejoin++ }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (PartyState.localPaused) "Paused on your device  ·  " else "Playing on your device  ·  ", style = ts(12, color = Color(0xFFCFC8D9))); Text("Back to party", style = ts(12, FontWeight.SemiBold, W.Pink))
        }
    }
}
