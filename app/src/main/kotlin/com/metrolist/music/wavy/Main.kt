// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import com.kyant.backdrop.backdrops.layerBackdrop
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.offset
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.getValue
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import android.widget.Toast
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.hazeSource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.geometry.Offset
import coil3.compose.AsyncImage
import coil3.toBitmap
import coil3.request.allowHardware
import com.wavy.music.R
import com.wavy.music.extensions.toMediaItem
import com.wavy.music.playback.PlayerConnection
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onKeyEvent
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

@Composable
fun WavyApp(pc: PlayerConnection?) {
    val ctx0 = androidx.compose.ui.platform.LocalContext.current
    var stage by remember { mutableStateOf("splash") }
    // leaving the app stops the set: there is no media notification yet, so background audio would be a song the
    // listener cannot stop from outside (Ayush, Dec 14)
    val lifecycle = androidx.compose.ui.platform.LocalLifecycleOwner.current.lifecycle
    androidx.compose.runtime.DisposableEffect(lifecycle) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, ev ->
            // with the media controls running the set is allowed to keep playing outside the app; without them it
            // must not, because the listener would have no way to stop it (Ayush, Dec 14)
            if (ev == androidx.lifecycle.Lifecycle.Event.ON_STOP && SetDeck.nowPlaying != null &&
                !SetMediaService.notificationsAllowed(ctx0)) {
                android.util.Log.i("WavySet", "app went to the background, stopping the set")
                PartyPlayerState.open = false
                SetDeck.stop()
            }
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }
    var greetNext by remember { mutableStateOf("picker") }
    var afterMode by remember { mutableStateOf("welcome") }
    val taste = remember { Taste() }
    LaunchedEffect(Unit) {
        // Open fast: decide where to go while the logo shows, then leave after a short minimum (was a fixed 1.5 s wait).
        val t0 = android.os.SystemClock.elapsedRealtime()
        // CI demo sign-in door (only ever set when nobody is signed in; see WavyActivity)
        DemoLogin.pending.getAndSet(null)?.let { (em, pw) -> if (!Api.signedIn) try { Api.setRemember(true); Api.signIn(em, pw) } catch (e: Exception) { } }
        // A cold start always lands on Home. It used to resume the onboarding step, which is the set builder, so
        // opening the app dropped him straight into the builder (Ayush, 14 Dec). The builder now only opens when he
        // starts one himself, from the Music tab or the set buttons.
        val dest = if (!Api.signedIn) "welcome" else "main"
        // a phone that already knows where it is going does not need the long logo: 320 ms is enough to cover the first frame
        val known = Api.signedIn && S.b("onb_" + Api.uid)
        val left = (if (known) 320L else 650L) - (android.os.SystemClock.elapsedRealtime() - t0)
        if (left > 0) delay(left)
        // a CI route asked for a specific screen: it wins over the normal destination, once
        stage = CiRoute.pending?.also { CiRoute.pending = null } ?: dest
        // songs that could not be added while the phone was offline go in as soon as the app opens
        if (Api.signedIn) launch { try { Pending.flush(); ReportQueue.flush() } catch (e: Exception) { } }
    }
    // warm sign-in door: the demo intent can arrive while the app already sits on login; the splash effect above only runs once
    LaunchedEffect(DemoLogin.tick.intValue) {
        if (DemoLogin.tick.intValue > 0) {
            DemoLogin.pending.getAndSet(null)?.let { (em, pw) -> if (!Api.signedIn) try { Api.setRemember(true); Api.signIn(em, pw) } catch (e: Exception) { } }
            if (Api.signedIn && stage != "main") stage = try { if (onboardingDone()) "main" else "picker" } catch (e: Exception) { "main" }
        }
    }
    // CI only: play the track a probe named, through the same play path a tap uses, and log what it resolved to
    LaunchedEffect(CiPlay.tick.value, pc != null) {
        val qq = CiPlay.q.value.trim()
        if (qq.isEmpty() || pc == null || CiPlay.done.value == CiPlay.tick.value) return@LaunchedEffect
        CiPlay.done.value = CiPlay.tick.value
        val hits = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            try {
                com.metrolist.innertube.YouTube.search(qq, com.metrolist.innertube.YouTube.SearchFilter.FILTER_SONG).getOrNull()?.items.orEmpty()
                    .mapNotNull { it.asTrack() }.take(5)
            } catch (e: Exception) { emptyList<Track>() }
        }
        android.util.Log.i("WavyCiPlay", "q=" + qq + " found=" + hits.size + " first=" +
            (hits.firstOrNull()?.let { it.title + " | " + it.artist + " | " + it.id } ?: "none"))
        if (hits.isNotEmpty()) {
            if (CiPlay.loadOnly.value) {
                // load, do not start: the mini player and the player page render from the media item alone
                pc?.player?.setMediaItem(hits.first().toMeta().toMediaItem())
                pc?.player?.prepare()
                android.util.Log.i("WavyCiPlay", "loaded only: " + hits.first().title + " | " + hits.first().artist)
            } else playTracks(pc, listOf(hits.first()), 0, "CiPlay")
        }
    }
    LaunchedEffect(UseCase.forceOpen) { if (UseCase.forceOpen) { UseCase.forceOpen = false; stage = "usecase" } }
    LaunchedEffect(LangPick.forceOpen) { if (LangPick.forceOpen) { LangPick.forceOpen = false; stage = "langpick" } }
    LaunchedEffect(KindPick.forceOpen) { if (KindPick.forceOpen) { KindPick.forceOpen = false; stage = "kindpick" } }
    LaunchedEffect(NightPick.forceOpen) { if (NightPick.forceOpen) { NightPick.forceOpen = false; stage = "nightpick" } }
    LaunchedEffect(CrowdPick.forceOpen) { if (CrowdPick.forceOpen) { CrowdPick.forceOpen = false; stage = "crowdpick" } }
    LaunchedEffect(SetPlan.forceOpen) { if (SetPlan.forceOpen) { SetPlan.forceOpen = false; stage = "set" } }
    LaunchedEffect(TastePick.forceOpen) { if (TastePick.forceOpen) { TastePick.forceOpen = false; stage = "picker" } }
    // the builder takes the speakers while it is open, the same way the party room does (Ayush, Dec 13): the song pauses
    // and picks up again when the flow closes - unless a set is now playing through the decks
    var resumeAfterBuilder by remember { mutableStateOf(false) }
    LaunchedEffect(stage) {
        val inBuilder = stage in setOf("usecase", "langpick", "kindpick", "nightpick", "crowdpick", "set")
        if (inBuilder) {
            if (pc?.player?.isPlaying == true) { resumeAfterBuilder = true; pc?.pause() }
        } else if (resumeAfterBuilder) {
            resumeAfterBuilder = false
            if (pc?.player?.isPlaying != true && !PartyPlayerState.open) pc?.play()
        }
    }
    // in the builder one back press goes one question back, keeping the answers already given (Ayush, Dec 13);
    // the X is what leaves the whole flow
    androidx.activity.compose.BackHandler(enabled = stage in setOf("usecase", "langpick", "kindpick", "artistpick", "nightpick", "crowdpick", "set")) {
        stage = when (stage) {
            "set" -> "setconfirm"
            "setconfirm" -> "crowdpick"
            "crowdpick" -> "nightpick"
            "nightpick" -> "artistpick"
            "artistpick" -> "kindpick"
            "kindpick" -> "langpick"
            "langpick" -> "usecase"
            else -> "main"
        }
    }
    // the party player sits on top of whatever screen is open while the set plays
    if (PartyPlayerState.open) { PartyPlayerScreen { PartyPlayerState.open = false }; return }
    // the signed-in account's own settings are loaded once its Home opens; when they differ from the phone copy the screen is rebuilt with them
    LaunchedEffect(stage) { if (stage == "main" || stage.startsWith("ob") || stage == "picker") try { SettingsSync.sync(); YtAuth.restore(); SpAuth.restore() } catch (_: Exception) { } }
    // one-time notice: crash and error reports are on by default so problems get fixed; one tap turns them off
    var seNotice by remember { mutableStateOf(false) }
    LaunchedEffect(stage) { if (stage == "main" && !S.b("se_notice_v1")) S.put("se_notice_v1", true) }
    LaunchedEffect(stage) { if (stage == "main" && Perf.warmUpInBackground) { delay(3500); try { prefetchAudio() } catch (_: Exception) { } } }   // warm Podcasts and Audiobooks in the background   // Ayush: never ask about crash reports, they stay ON by default (Settings > About has the switch)
    val smartCtx = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(stage) { if (stage == "main") { kotlinx.coroutines.delay(15000); try { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { SmartDl.run(smartCtx); NewReleases.run(smartCtx) } } catch (_: Exception) {} } }
    if (seNotice) androidx.compose.material3.AlertDialog(onDismissRequest = { }, containerColor = Color(0xFF16121A),
        title = { Text("Help us fix problems", style = ts(20, FontWeight.Bold)) },
        text = { Text("Wavy sends crash and error reports (app version, screen, error text and phone model, no personal data) so bugs get fixed fast. You can turn this off any time in Settings > About and support.", style = ts(14, color = Color(0xFFCFC8D9))) },
        confirmButton = { Text("Keep on", Modifier.clickable { S.put("se_notice_v1", true); seNotice = false }.padding(12.dp), style = ts(15, FontWeight.SemiBold, W.Pink)) },
        dismissButton = { Text("Turn off", Modifier.clickable { S.put("send_errors2", false); S.put("se_notice_v1", true); seNotice = false }.padding(12.dp), style = ts(15, FontWeight.Medium, Color(0xFFB9B2C4))) })
    val d0 = androidx.compose.ui.platform.LocalDensity.current
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d0.density, minOf(d0.fontScale, 1f))) {
    androidx.compose.runtime.LaunchedEffect(Unit) { try { com.wavy.music.wavy.TapSound.init(ctx0) } catch (e: Exception) { } }
    // The curated set builds itself once, off the main thread and only when signed in: every song is resolved through the
    // deck's own path first, and whatever does not resolve is dropped and counted instead of being added to make the
    // number up. Idempotent, so a second launch is a no-op (main, 17 Dec).
    androidx.compose.runtime.LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(20_000)
        try { com.wavy.music.wavy.CuratedSet.ensure(ctx0) } catch (e: Exception) { }
    }
    androidx.compose.runtime.key(SettingsSync.epoch) {
    Box(Modifier.fillMaxSize().background(W.Bg)) {
        // the builder is a sequence of answers, so it moves sideways: forward slides in from the right, back from the
        // left, and the screen behind always moves the other way (Ayush, Dec 14: the builder should feel like steps)
        val stepOrder = mapOf("usecase" to 0, "langpick" to 1, "kindpick" to 2, "artistpick" to 3, "nightpick" to 4, "crowdpick" to 5, "setconfirm" to 6, "set" to 7)
        run {
            AnimatedContent(stage, transitionSpec = {
                if (initialState == "welcome" && targetState == "logo") fadeIn(tween(300)) togetherWith fadeOut(tween(300))
                else if (initialState == "logo") fadeIn(tween(380, easing = HpEase)) togetherWith fadeOut(tween(200))
                else if (initialState == "welcome" && targetState == "login") (fadeIn(tween(260, easing = HpEase)) + slideInHorizontally(tween(320, easing = HpEase)) { it / 5 }) togetherWith (fadeOut(tween(200, easing = HpEase)) + slideOutHorizontally(tween(320, easing = HpEase)) { -it / 8 })
                else if (initialState == "splash") fadeIn(tween(320)) togetherWith fadeOut(tween(320))
                else if (initialState in stepOrder && targetState in stepOrder) {
                    val fwd = (stepOrder[targetState] ?: 0) >= (stepOrder[initialState] ?: 0)
                    (fadeIn(tween(220, easing = HpEase)) + slideInHorizontally(tween(280, easing = HpEase)) { if (fwd) it / 4 else -it / 4 }) togetherWith
                        (fadeOut(tween(160, easing = HpEase)) + slideOutHorizontally(tween(280, easing = HpEase)) { if (fwd) -it / 6 else it / 6 })
                }
                else (fadeIn(tween(210, easing = HpEase)) + slideInVertically(tween(260, easing = HpEase)) { it / 40 }) togetherWith fadeOut(tween(140, easing = HpEase)) }, label = "stage") { s ->
            when (s) {
                "splash" -> SplashScreen()
                "welcome" -> WelcomeUi { stage = "login" }
                "logo" -> HpLogoReveal { stage = "login" }
                "login", "signin" -> LoginScreen { needs ->
                    // no default languages: the picker starts empty and only what he ticks counts (Ayush, 14 Dec)
                    val builderSteps = setOf("usecase", "langpick", "kindpick", "artistpick", "nightpick", "crowdpick", "setconfirm", "set", "done", "")
                    val resume = Onb.resume()
                    // an unfinished builder is not resumed on its own: Home first, the builder when he asks for it
                    greetNext = if (needs && resume !in builderSteps) resume else "main"; stage = "greet" }
                "greet" -> HpGreeting { stage = greetNext }
                "ob1" -> DobScreen(taste, { stage = "login" }) { stage = "ob2" }
                "ob2" -> GenderScreen(taste, { stage = "ob1" }) { stage = "ob3" }
                // the legacy Metrolist artist picker used to be next: a light Material screen with overlapping labels in
                // the middle of Wavy's dark builder (Main, 16 Dec: "there is no version of Wavy where that is what he
                // sees"). The legacy steps now hand over to Wavy's own artist step.
                "ob3" -> LanguagesScreen(taste) { stage = "artistpick" }
                "usecase" -> UseCaseScreen(S.s("sess_name", "")) { Onb.save("langpick"); stage = "langpick" }
                "langpick" -> LangPickerScreen { Onb.save("kindpick"); stage = "kindpick" }
                "kindpick" -> KindPickerScreen(onBack = { stage = "langpick" }, onDone = { Onb.save("artistpick"); stage = "artistpick" })
                "nightpick" -> NightPickerScreen(onBack = { stage = "artistpick" }, onDone = { Onb.save("crowdpick"); stage = "crowdpick" })
                // the builder's last answer starts the set by itself (Ayush, Dec 13: "and play hoga - song")
                // the last answer lands on a summary the listener can read and change before anything is built (Ayush, Dec 13)
                "crowdpick" -> CrowdPickerScreen(onBack = { stage = "nightpick" }, onDone = { Onb.finish(); stage = "setconfirm" })
                "setconfirm" -> SetConfirmScreen(onEdit = { stage = "usecase" }, onClose = { stage = "main" }, onBuild = { SetPlan.autoStart = true; stage = "set" }, onBack = { stage = "crowdpick" })
                "set" -> SetScreen(onChange = { stage = "usecase" }, onClose = { stage = "main" })
                // any saved resume value that still says "picker" lands on Wavy's own step, never the stock screen
                "picker", "artistpick" -> ArtistPickScreen(onBack = { stage = "kindpick" }, onDone = { Onb.save("nightpick"); stage = "nightpick" }, onClose = { stage = "main" })
                "prep" -> HpPreparing { stage = "main" }
                else -> Box(Modifier.fillMaxSize()) { Shell(pc) { try { pc?.player?.let { it.pause(); it.stop(); it.clearMediaItems() } } catch (_: Exception) {}; Api.signOut(); stage = "welcome" }; UpdateGate() }
            }
        }
        }
        val rl by ResetAuth.link
        val rsScope = rememberCoroutineScope()
        rl?.let { NewPasswordScreen(it) { ok -> ResetAuth.link.value = null; if (ok) rsScope.launch { stage = if (onboardingDone()) "main" else "langpick" } } }
    }
    }
    }
}

/** Carries the CI demo sign-in request from the activity intent to the first compose pass. */
object DemoLogin { val pending = java.util.concurrent.atomic.AtomicReference<Pair<String, String>?>(null); val tick = androidx.compose.runtime.mutableIntStateOf(0) }

private val tabs = listOf("Home" to R.drawable.wi_home, "Search" to R.drawable.wi_search, "Music" to R.drawable.wi_music, "Your Library" to R.drawable.wi_library)

@Composable
fun Shell(pc: PlayerConnection?, onSignOut: () -> Unit) {
    var tab by remember { mutableIntStateOf(S.s("start_tab", "0").toIntOrNull()?.coerceIn(0, 3) ?: 0) }
    var full by remember { mutableStateOf(false) }
    var homeSeen by remember { mutableStateOf(false) }
    var searchSeen by remember { mutableStateOf(false) }
    var musicSeen by remember { mutableStateOf(false) }
    var musicReel by remember { mutableStateOf(false) }
    var page by remember { mutableStateOf<String?>(null) }
    run { val c = androidx.compose.ui.platform.LocalContext.current; val bvm: com.wavy.music.viewmodels.BackupRestoreViewModel = androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel(); LaunchedEffect(Unit) { kotlinx.coroutines.delay(25000); AutoBackup.maybeRun(c, bvm) } }
    var savedPlaylist by remember { mutableStateOf<SavedPlaylist?>(null) }
    var savedFromYt by remember { mutableStateOf(false) }
    var spList by remember { mutableStateOf<SpList?>(null) }
    DisposableEffect(Unit) { SavedPlaylistNav.open = { sp, yt -> savedPlaylist = sp; savedFromYt = yt; page = "saved_playlist" }; onDispose { SavedPlaylistNav.open = null } }
    // A YouTube playlist link opened from outside the app lands here once the app is up.
    LaunchedEffect(YtLink.open.value) { val id = YtLink.open.value ?: return@LaunchedEffect; YtLink.open.value = null; savedPlaylist = SavedPlaylist(id, "YouTube playlist", null, null); savedFromYt = false; page = "saved_playlist" }
    val widgetRoute by WidgetRoute.value
    val widgetCtx = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(widgetRoute, pc) {
        if ((widgetRoute?.startsWith("recent:") == true || widgetRoute?.startsWith("wplay:") == true) && pc == null) return@LaunchedEffect
        when (widgetRoute) {
            "search" -> { page = null; tab = 1 }
            "party" -> page = "party"
            "recent" -> page = "recent"
            "settings" -> page = "set:hub"
            "identify" -> { page = null; FindPage.open = true }
            else -> if (widgetRoute?.startsWith("wplay:") == true) {
                val wid = widgetRoute!!.removePrefix("wplay:")
                val t = WavyMusicWidgets.lookup(widgetCtx, wid) ?: Recent.list.firstOrNull { it.id == wid }
                if (t != null) playTracks(pc, listOf(t), 0, "Widget")
            } else if (widgetRoute?.startsWith("recent:") == true) {
                Recent.load()
                val index = Recent.list.indexOfFirst { it.id == widgetRoute!!.removePrefix("recent:") }
                if (index >= 0) playTracks(pc, Recent.list, index, "Recently played")
                page = "recent"
            } else if (widgetRoute?.startsWith("artist:") == true) {
                // demo/deep-link route: "artist::<name>" or "artist:<id>:<name>" opens the artist page
                page = widgetRoute
            }
        }
        WidgetRoute.value.value = null
    }
    val meta by (pc?.mediaMetadata ?: remember { kotlinx.coroutines.flow.MutableStateFlow(null) }).collectAsState()
    val ctx = LocalContext.current
    val micLauncher = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { WavyFx.refresh() }
    fun askMic() { if (ctx.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) micLauncher.launch(android.Manifest.permission.RECORD_AUDIO) }
    val btLauncher = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { WavyFx.updateDevice(); WavyFx.refresh() }
    LaunchedEffect(Unit) { if (android.os.Build.VERSION.SDK_INT >= 31 && ctx.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) != android.content.pm.PackageManager.PERMISSION_GRANTED) btLauncher.launch(android.Manifest.permission.BLUETOOTH_CONNECT) }
    LaunchedEffect(pc) { if (pc != null) WavyFx.attach(ctx, pc) }
    // when neither deck can fetch audio, the set goes to the app's own player instead of dying silent
    LaunchedEffect(pc) { com.wavy.music.wavy.SetDeck.onFallback = if (pc == null) null else { list -> playTracks(pc, list, 0, "Tonight's set") } }
    // the decks play through the app player's own data source, so a song that plays in the app plays in a set
    LaunchedEffect(pc) { com.wavy.music.wavy.SetDeck.dsfProvider = if (pc == null) null else ({ pc.service.wavyDsf }) }
    LaunchedEffect(pc) { com.wavy.music.wavy.SetDeck.onTakeOver = if (pc == null) null else ({ try { pc.player.pause() } catch (e: Exception) { } }) }
    // count a play after 15 s of listening so Favourites and recommendations learn
    LaunchedEffect(meta?.id) {
        val id = meta?.id ?: return@LaunchedEffect
        delay(15000)
        // Private listening (Settings > Content): nothing is recorded, on the phone or the server.
        if (!S.b("private_listening")) {
            // a play for a song that was never ingested used to be rejected by the tracks foreign key and lost: the
            // server function creates the minimal row first (16 Dec)
            try {
                val m0 = meta
                Api.rpc("play_record", JSONObject().put("p_id", id)
                    .put("p_title", m0?.title ?: "")
                    .put("p_artist", m0?.artists?.joinToString { it.name } ?: "")
                    .put("p_cover", m0?.thumbnailUrl ?: "")
                    .put("p_dur", (m0?.duration ?: 0L).toInt()))
            } catch (e: Exception) { }
            meta?.let { m -> WrappedLog.log(m.id, m.title, m.artists.joinToString { it.name }, m.artists.firstOrNull()?.id, m.duration ?: 0) }
            meta?.let { m -> Recent.add(Track(m.id, m.title, m.artists.joinToString { it.name }, m.thumbnailUrl, m.duration, m.artists.firstOrNull()?.id, m.album?.title)) }
        }
        if (S.b("share_now")) NowPlaying.publish(meta)
    }
    // queue verifier (rule based): shortly after a song starts, upcoming auto-queued songs in another language or junk uploads are removed.
    // Skipped when the queue is locked, in a party, or when the song now playing is itself not in his languages (he chose it on purpose).
    LaunchedEffect(meta?.id) {
        val pl = pc?.player ?: return@LaunchedEffect
        if (meta == null || S.b("queue_locked") || PartyState.active || S.b("verify_queue_off")) return@LaunchedEffect
        delay(2500)
        try {
            fun tr(i: Int): Track { val it = pl.getMediaItemAt(i); val md = it.mediaMetadata; return Track(it.mediaId, md.title?.toString().orEmpty(), md.artist?.toString().orEmpty(), null, 0, null, null) }
            val cur = pl.currentMediaItemIndex
            if (cur < 0 || cur >= pl.mediaItemCount || !LangGuard.ok(tr(cur))) return@LaunchedEffect
            var i = minOf(cur + 12, pl.mediaItemCount - 1)
            while (i > cur) { if (!LangGuard.ok(tr(i))) pl.removeMediaItem(i); i-- }
            // up next follows what is playing: if the song now playing is clearly one language (script or known artist words), upcoming songs clearly in ANOTHER language are dropped. Skipped if fewer than 3 upcoming songs would stay, so autoplay never runs dry.
            run {
                val cl = LangGuard.lang(tr(cur)) ?: return@run
                val up = (cur + 1 until pl.mediaItemCount).filter { it <= cur + 12 }
                val off = up.filter { val l = LangGuard.lang(tr(it)); l != null && l != cl }
                if (off.isNotEmpty() && up.size - off.size >= 3) for (k in off.reversed()) pl.removeMediaItem(k)
            }
            // mood continuity (keyword rule on title and artist, not a classifier): after a devotional song only devotional songs follow. Skipped if fewer than 2 upcoming songs would stay, so autoplay never runs dry.
            if (Devotion.isDevotional(tr(cur))) {
                val up = (cur + 1 until pl.mediaItemCount).filter { it <= cur + 12 }
                if (up.count { Devotion.isDevotional(tr(it)) } >= 2) for (k in up.reversed()) if (!Devotion.isDevotional(tr(k))) pl.removeMediaItem(k)
            }
            // approximate mood continuity (keyword rule): songs tagged with a different mood than the one playing are dropped, untagged songs stay. Skipped if fewer than 3 upcoming songs would remain.
            run {
                val mc = Devotion.mood(tr(cur)); if (mc == null || Devotion.isDevotional(tr(cur))) return@run
                val up = (cur + 1 until pl.mediaItemCount).filter { it <= cur + 12 }
                val bad = up.filter { val mk = Devotion.mood(tr(it)); mk != null && mk != mc }
                if (bad.isNotEmpty() && up.size - bad.size >= 3) for (k in bad.reversed()) pl.removeMediaItem(k)
            }
            // AI check (wavy-verify): asks the model which of the next songs do not fit the chosen languages or are low-quality uploads. Silent if the function is not reachable.
            val last = minOf(cur + 10, pl.mediaItemCount - 1)
            if (last > cur && !S.b("verify_ai_off")) {
                val arr = org.json.JSONArray(); for (k in cur + 1..last) { val t = tr(k); arr.put(JSONObject().put("id", t.id).put("title", t.title).put("artist", t.artist)) }
                val now = tr(cur)
                val r = Api.fn("wavy-verify", JSONObject().put("langs", org.json.JSONArray(LangGuard.selected())).put("now", JSONObject().put("title", now.title).put("artist", now.artist)).put("items", arr))
                val rm = r?.optJSONArray("remove")
                if (rm != null) for (q in 0 until rm.length()) {
                    val id = rm.optString(q); val c2 = pl.currentMediaItemIndex
                    for (k in pl.mediaItemCount - 1 downTo c2 + 1) if (pl.getMediaItemAt(k).mediaId == id) { pl.removeMediaItem(k); break }
                }
            }
        } catch (e: Exception) { }
    }
    // taste profile: how long each song was really heard (finished, partly, skipped)
    LaunchedEffect(meta?.id) {
        val m = meta ?: return@LaunchedEffect
        val tr = Track(m.id, m.title, m.artists.joinToString { it.name }, m.thumbnailUrl, m.duration, m.artists.firstOrNull()?.id, m.album?.title)
        TasteProfile.see(tr)
        var pos = 0L
        try { while (true) { delay(1500); pos = try { pc?.player?.currentPosition ?: pos } catch (e: Exception) { pos } } }
        finally { val p = pos; val d = m.duration * 1000L; Thread { try { TasteProfile.played(tr, p, d) } catch (e: Exception) { } }.start() }
    }
    // one-time migration: Ambient light defaults to off (Ayush Dec 4) - turn it off once for people who had it on
    LaunchedEffect(Unit) { if (!S.b("mig_glow_off")) { S.put("reel_glow", false); S.put("mig_glow_off", true) } }
    LaunchedEffect(Unit) { RecentNav.open = { page = "recent" }; JamNav.open = { page = "party" } }
    LaunchedEffect(Unit) { ArtistNav.open = { id, n -> page = "artist:" + (id ?: "") + ":" + n } }
    BackHandler(full) { full = false }
    // one step back at a time, exactly the way you came (Settings sub-pages return to the page that opened them, not always the hub)
    val pageHist = remember { androidx.compose.runtime.mutableStateListOf<String>() }
    LaunchedEffect(page) { val c = page; if (c == null) pageHist.clear() else if (pageHist.lastOrNull() != c) pageHist.add(c) }
    BackHandler(!full && page != null) {
        pageHist.removeLastOrNull()
        val prev = pageHist.lastOrNull()
        if (prev != null) pageHist.removeLastOrNull()
        page = when {
            prev != null -> prev
            page == "report" || page == "wrapped" || page == "support" || page == "set:licenses" -> "set:about"
            else -> null
        }
    }
    BackHandler(!full && page == null && tab != 0) { tab = 0 }
    val haze = dev.chrisbanes.haze.rememberHazeState()
    // landscape: keep every section in a centred column so nothing stretches, clips behind a camera cut-out or crowds the bars
    val cfg = androidx.compose.ui.platform.LocalConfiguration.current
    // wide screens (tablets, landscape): keep sections in a centred column so nothing stretches; tablets get a wider column
    // wide = tablets and phones in LANDSCAPE: a left navigation rail and full-width content (no phone-strip, no bottom bar).
    // Portrait stays the phone layout everywhere (Ayush Dec 4: vertical view mat bigado) - a tablet held upright gets the bottom bar, never the floating rail.
    // Material 3 / iPad rule: the width breakpoint decides the navigation, not the orientation. Compact (<600dp, a
    // phone in portrait) keeps the bottom bar; Medium (600-839, a tablet in portrait) and Expanded (840+) get the rail,
    // and a phone in landscape lands in Medium too, which is what the rail's compact form is for.
    val wide = Breakpoints.wide(cfg.screenWidthDp)
    // the rail is a landscape thing: a tablet held upright gets the bottom bar in thumb reach (Ayush, Dec 13),
    // while a wide screen in landscape keeps the rail. Content layouts keep using `wide`.
    val railNav = Breakpoints.rail(cfg.screenWidthDp, cfg.screenHeightDp)
    // the left rail takes over from the bottom bar on wide screens; this much room is reserved for it (rail width + its margin + a small gap)
    // Expanded (>840dp) gets the full sidebar, Medium the rail, Compact the bottom bar; the fold choice sticks
    val expanded = Breakpoints.expanded(cfg.screenWidthDp)
    var sideOpen by remember { mutableStateOf(S.b("nav_side_open", true)) }
    val showSidebar = wide && expanded && sideOpen
    // landscape tablets: the rail/sidebar becomes a full-height flush panel (no floating card, no seam), like the Spotify desktop sidebar; portrait tablets and phones keep the floating rail
    val flushNav = wide && cfg.screenWidthDp > cfg.screenHeightDp && cfg.screenHeightDp >= 480
    androidx.compose.runtime.SideEffect { GlassBoost.on = wide && cfg.screenWidthDp > cfg.screenHeightDp }
    androidx.compose.runtime.LaunchedEffect(Unit) { Diag.start() }
    // Settings (hub and every sub-page) is a full-screen detail page: no bottom bar over its rows and no rail gutter beside it (Ayush Dec 4: "setting kholne pe navbar hat jaaye")
    val settingsPage = page?.startsWith("set:") == true
    val railW = if (settingsPage) 0.dp else if (showSidebar && railNav) (if (flushNav) 260.dp else 252.dp) else if (railNav) (if (flushNav || cfg.screenHeightDp < 480) 76.dp else 88.dp) else 0.dp
    val capDp = 0
    val sideGap = 0.dp
    Box(Modifier.fillMaxSize().background(Color(0xFF0B0B0D)).padding(horizontal = sideGap).trackTap()
        // keyboard (tablet with a keyboard): Space plays or pauses, Ctrl+Right / Ctrl+Left skip; typing in a text field is never touched because a field consumes its keys first
        .onKeyEvent { ev -> val c = pc; if (c == null || ev.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) false else when {
            ev.key == androidx.compose.ui.input.key.Key.Spacebar -> { c.togglePlayPause(); true }
            ev.isCtrlPressed && ev.key == androidx.compose.ui.input.key.Key.DirectionRight -> { c.seekToNext(); true }
            ev.isCtrlPressed && ev.key == androidx.compose.ui.input.key.Key.DirectionLeft -> { c.seekToPrevious(); true }
            else -> false } }) {
        // rail space: everything below draws to the right of it; the full-screen player lives OUTSIDE this box so its background bleeds edge to edge in landscape (Ayush Dec 4: "mobile view me katne lag raha hai, full screen pe ho")
        // Every top-level screen lives inside this box, so the system navigation bar is consumed once here: no row,
        // no dock and no mini player ends up under the bar (Main, 16 Dec, from the 1280x800 pictures). A screen that
        // applies its own windowInsetsPadding adds nothing, because these insets are already consumed.
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)).windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)).padding(start = railW)) {
        WatchLensBudget()
        WatchTilt()
        FocusHost(pc)
        val lensLayer = androidx.compose.ui.graphics.rememberGraphicsLayer()
        val navBd = com.kyant.backdrop.backdrops.rememberLayerBackdrop()
        Box(Modifier.fillMaxSize().then(if (hpEnh() && GlassBlur.active && CanBlur) Modifier.layerBackdrop(navBd) else Modifier).then(if (GlassBlur.active && CanBlur) Modifier.hazeSource(haze).then(if (LensBudget.allowed) Modifier.drawWithContent { lensLayer.record { this@drawWithContent.drawContent() }; drawLayer(lensLayer) } else Modifier) else Modifier)) {
            // Home and Search stay alive too: switching tabs no longer refetches the feed or the search page, so a tab
            // opens on what was already there instead of rebuilding itself (Ayush, Dec 11: "touch kiya to 2-5 second")
            if (tab == 0) homeSeen = true
            if (tab == 1) searchSeen = true
            // An inactive tab stays composed (so it never refetches) and swallows its own touches. It used to do that
            // with a full-screen Box drawn ON TOP of the other tabs, which ate every tap and swipe on Home and Search
            // (found on device, Dec 12: "touch dead on search and home only"). Now the block sits inside the tab itself,
            // and the ACTIVE tab is raised with zIndex: the invisible tab boxes are full-screen siblings drawn after it,
            // so without that they still cover Home/Search and take every tap and drag (Ayush, Dec 12: "home pe kuch nahi hota").
            if (homeSeen) Box(Modifier.fillMaxSize().zIndex(if (tab == 0) 1f else 0f).graphicsLayer { alpha = if (tab == 0) 1f else 0f }.then(if (tab != 0) Modifier.pointerInput(Unit) { awaitPointerEventScope { while (true) { awaitPointerEvent().changes.forEach { it.consume() } } } } else Modifier)) {
                HomeScreen(pc, onSearch = { tab = 1 }, onSignOut = onSignOut, onProfile = { page = "editprofile" }, onParty = { page = "party" }, onSettings = { page = "set:hub" }, onUpdates = { page = "updates" }, onPlaylist = { id, n -> page = "pl:$id:$n" })
            }
            if (searchSeen) Box(Modifier.fillMaxSize().zIndex(if (tab == 1) 1f else 0f).graphicsLayer { alpha = if (tab == 1) 1f else 0f }.then(if (tab != 1) Modifier.pointerInput(Unit) { awaitPointerEventScope { while (true) { awaitPointerEvent().changes.forEach { it.consume() } } } } else Modifier)) {
                SearchScreen(pc, onLang = { l -> page = "lang:" + l.lang + ":" + l.title }, onProfile = { page = "editprofile" }, initial = "")
            }
            // the Music feed stays alive once opened, so coming back resumes the same song and page
            if (tab == 2) musicSeen = true
            if (musicSeen) Box(Modifier.fillMaxSize().zIndex(if (tab == 2) 1f else 0f).graphicsLayer { alpha = if (tab == 2) 1f else 0f }.then(if (tab != 2) Modifier.pointerInput(Unit) { awaitPointerEventScope { while (true) { awaitPointerEvent().changes.forEach { it.consume() } } } } else Modifier)) {
                MusicFeed(pc, onSearch = { tab = 1 }, active = tab == 2)
            }
            AnimatedContent(tab, transitionSpec = { (fadeIn(tween(220)) + slideInHorizontally(tween(260)) { w -> if (targetState > initialState) w / 7 else -w / 7 }) togetherWith (fadeOut(tween(140)) + slideOutHorizontally(tween(260)) { w -> if (targetState > initialState) -w / 7 else w / 7 }) }, label = "tab") { t ->
                when (t) {
                    0 -> Box(Modifier.fillMaxSize())
                    1 -> Box(Modifier.fillMaxSize())
                    2 -> Box(Modifier.fillMaxSize())
                    3 -> LibraryScreen(pc, onProfile = { page = "editprofile" }, onPlaylist = { id, n -> page = "pl:$id:$n" }, onAddArtists = { page = "picker" }, onYtSignIn = { page = "yt_signin" }, onSpSignIn = { page = "sp_signin" }, onSpOpen = { spList = it; page = "sp_playlist" }, onParty = { page = "party" })
                    else -> Backdrop { Box(Modifier.fillMaxSize().statusBarsPadding(), contentAlignment = Alignment.Center) {
                        Text(tabs[t].first + " is coming in the next build.", style = ts(16, color = W.Dim)) } }
                }
            }
        }
        AnimatedVisibility(page != null, enter = slideInHorizontally(if (settingsPage) tween(300, easing = androidx.compose.animation.core.CubicBezierEasing(0.22f, 1f, 0.36f, 1f)) else androidx.compose.animation.core.spring(0.82f, 380f)) { if (settingsPage) it else it / 3 } + fadeIn(tween(220)) + androidx.compose.animation.scaleIn(androidx.compose.animation.core.spring(0.9f, 400f), initialScale = 0.96f), exit = slideOutHorizontally(tween(250)) { if (settingsPage) it else it / 3 } + fadeOut(tween(200))) {
            val p = remember { page ?: "" }.let { page ?: it }
            // consume stray touches on empty areas so taps never fall through to Home underneath (Ayush: settings black areas touch-through)
            Box(Modifier.fillMaxSize().background(W.Bg).windowInsetsPadding(WindowInsets.navigationBars).pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false).consume() } }) {
                // Tablet in landscape (Expanded, 840dp+): a playlist opens as a detail pane next to the list, the way an
                // iPad does it, instead of covering the whole screen (Ayush, Dec 12; Material 3 says two panes here).
                if (wide && expanded && p.startsWith("pl:")) {
                    Row(Modifier.fillMaxSize().background(W.Bg)) {
                        Box(Modifier.weight(0.40f).fillMaxHeight()) {
                            key("md_library") { LibraryScreen(pc, onProfile = { page = "editprofile" }, onPlaylist = { id, n -> page = "pl:$id:$n" }, onAddArtists = { page = "picker" }, onYtSignIn = { page = "yt_signin" }, onSpSignIn = { page = "sp_signin" }, onSpOpen = { spList = it; page = "sp_playlist" }, onParty = { page = "party" }) }
                        }
                        Box(Modifier.width(1.dp).fillMaxHeight().background(Color(0x1AFFFFFF)))
                        Box(Modifier.weight(0.60f).fillMaxHeight()) {
                            val parts = p.split(":", limit = 3)
                            key(p) { TrackListScreen(parts[2], pc, { page = null }, plId = parts[1].toLongOrNull()?.takeIf { parts[2] != "Favourites" }) { loadPlaylistTracks(parts[1].toLong(), parts[2] == "Favourites") } }
                        }
                    }
                } else when {
                    p.startsWith("artist:") -> { val parts = p.split(":", limit = 3); key(p) { ArtistScreen(parts[1].ifBlank { null }, parts[2], pc) { page = null } } }
                    p.startsWith("lang:") -> { val parts = p.split(":"); LangListScreen(parts[2], parts[1], pc) { page = null } }
                    p.startsWith("pl:") -> { val parts = p.split(":", limit = 3); TrackListScreen(parts[2], pc, { page = null }, plId = parts[1].toLongOrNull()?.takeIf { parts[2] != "Favourites" }) { loadPlaylistTracks(parts[1].toLong(), parts[2] == "Favourites") } }
                    p == "saved_playlist" -> savedPlaylist?.let { SavedPlaylistScreen(it, pc, savedFromYt) { page = null } }
                    p == "yt_signin" -> YtSignInPage(onDone = { page = null }, onBack = { page = null })
                    p == "sp_signin" -> SpSignInPage(onDone = { page = null }, onBack = { page = null })
                    p == "sp_playlist" -> spList?.let { SpPlaylistScreen(it, pc) { page = null } }
                    p == "recent" -> TrackListScreen("Recently played", pc, { page = null }) { Recent.list }
                    p == "picker" || p == "artistpick" -> ArtistPickScreen(onBack = { page = null }, onDone = { page = null }, onClose = { page = null })
                    p == "party" -> PartyScreen(pc) { page = null }
                    p == "report" -> ReportScreen { page = "set:about" }
                    p == "wrapped" -> WrappedScreen { page = "set:about" }
                    p == "updates" -> UpdatesPage { page = null }
                    p == "agent" -> AiChatScreen("agent", "Ultron", "Hey, I am Ultron, your music buddy. Tell me your mood, an artist or a language and I will find your next song. You can ask how Wavy works too.", pc, { page = it }) { page = null }
                    p == "support" -> AiChatScreen("support", "Ultron", "Ultron here. Ask how anything in Wavy works. If something is broken, describe it and tap Send a bug report.", pc, { page = it }) { page = "set:about" }
                    p == "profile" -> ProfileScreen(onBack = { page = null }, onSignOut = onSignOut, onSettings = { page = "set:hub" })
                    p == "editprofile" -> EditProfileRoute { page = null }
                    p == "set:hub" -> SettingsHub({ page = null }, onSignOut) { page = it }
                    p == "set:content" -> ContentSettings({ page = "set:hub" }) { page = "set:languages" }
                    p == "set:languages" -> MusicLanguageSettings { page = "set:content" }
                    p == "set:display" -> DisplaySettings({ page = "set:hub" }) { page = it }
                    p == "set:behavior" -> BehaviorSettings { page = "set:display" }
                    p == "set:playback" -> PlaybackSettings({ page = "set:hub" }, { askMic() }) { page = it }
                    p == "set:data" -> DataSettings { page = "set:hub" }
                    p == "set:sound" -> SoundProfiles { page = "set:hub" }
                    p == "set:dj" -> DjSettings(pc, { page = "set:hub" }) { page = it }
                    p == "set:eq" -> EqualizerPage(pc) { page = "set:hub" }
                    p == "set:fx" -> SoundFxSettings({ page = "set:hub" }, { askMic() }) { page = it }
                    p == "set:adv" -> AdvancedSettings(pc, go = { page = it }) { page = "set:hub" }
                    p == "set:diag" -> DiagScreen { page = "set:hub" }
                    p == "set:mostplayed" -> MostPlayedSettings(pc) { page = "set:history" }
                    p == "set:apps" -> AppsSettings { page = "set:hub" }
                    p == "set:notif" -> NotifSettings { page = "set:hub" }
                    p == "set:ultron" -> UltronSettings({ page = "set:hub" }) { page = "agent" }
                    p == "set:accounts" -> AccountsSettings({ page = "set:hub" }, onSignOut = onSignOut) { page = it }
                    p == "set:history" -> ListeningHistorySettings({ page = "set:hub" }) { page = it }
                    p == "set:lyrics" -> LyricsSettings { page = "set:hub" }
                    p == "set:privacy" -> ListeningHistorySettings({ page = "set:hub" }) { page = it }
                    p == "set:links" -> SupportedLinksPage { page = "set:hub" }
                    p == "set:updates" -> UpdatesPage { page = "set:hub" }
                    p == "set:licenses" -> LicensesPage { page = "set:about" }
                    p == "set:alarm" -> AlarmPage { page = "set:playback" }
                    p == "set:backup" -> BackupSettings { page = "set:hub" }
                    p == "set:scrobble" -> ScrobbleSettings { page = "set:accounts" }
                    p == "set:about" -> AboutSettings({ page = "set:hub" }, onSignOut) { page = it }
                    p == "set:install" -> InstallHelpPage { page = "set:about" }
                }
            }
        }
        ReportNav.open = { page = "report" }
        SoundFxNav.open = { page = "set:fx" }
        // CI only: a route handed in by the pre-flight opens that page
        // CI only: open a tab by index, because the wide layout navigates with an icon-only rail and the harness cannot
        // tap a label that is not drawn there (16 Dec: the search and settings captures were silently the Home page)
        LaunchedEffect(CiOpen.tick.intValue) {
            CiOpen.page?.let { p -> page = p; CiOpen.page = null }
            CiOpen.tab?.let { t -> page = null; full = false; tab = t.coerceIn(0, tabs.size - 1); CiOpen.tab = null }
            CiOpen.full?.let { f -> page = null; full = f; CiOpen.full = null }
        }
        val chat = page == "agent" || page == "support"
        val authPage = page == "yt_signin" || page == "sp_signin" || page == "picker"   // Google sign-in WebView: no nav bar or mini player over the form
        // In a party room the bottom mini player steps aside for the island at the top (Ayush, 26 Nov), so the room
        // and the song it is playing stay in sight on every tab, not just on the party screen.
        val inRoom = PartyState.active && page != "party"
        val miniShown = meta != null && pc != null && tab != 2 && !chat && page != "party" && !authPage && !inRoom
        val barShown = !railNav && !chat && page != "party" && !authPage && !settingsPage   // the bottom bar is the phone (narrow) navigation; wide screens use the rail; settings pages get neither
        LaunchedEffect(tab) { ErrorLog.screen = listOf("home", "search", "music", "library", "profile").getOrElse(tab) { "tab" + tab } }
        if (pc != null) LaunchedEffect(pc) { pc.error.collect { e -> if (e != null) ErrorLog.report("playback", "Playback error " + e.errorCodeName, e) } }
        // the full-screen player covers the navigation (Ayush: rail was overlapping the landscape player)
        if (!full && !settingsPage) { if (showSidebar && railNav) WideSidebar(tab, Modifier.align(Alignment.CenterStart).offset(x = -railW), flush = flushNav, onSel = { page = null; full = false; tab = it }, onPlaylist = { id, n -> page = "pl:$id:$n" }, onCollapse = { sideOpen = false; S.put("nav_side_open", false) })
        else if (railNav) WideRail(tab, Modifier.align(Alignment.CenterStart).offset(x = -railW), flush = flushNav, onExpand = if (expanded) ({ sideOpen = true; S.put("nav_side_open", true) }) else null) { page = null; full = false; tab = it } }
        val chromeDensity = androidx.compose.ui.platform.LocalDensity.current
        CompositionLocalProvider(LocalNavBackdrop provides navBd, LocalLensSource provides (if (GlassBlur.active && CanBlur && LensBudget.allowed) lensLayer else null)) { if (miniShown || barShown) Column(Modifier.align(Alignment.BottomCenter).then(Modifier.onGloballyPositioned { co -> BottomChrome.h = with(chromeDensity) { co.size.height.toDp() } }).then(Modifier.background(Brush.verticalGradient(0f to Color.Transparent, 0.3f to Color(0x99000000), 0.65f to Color(0xE6000000), 1f to Color(0xE6000000))))) {
            // while the page scrolls the two pills drift apart and float, back together on a spring when it settles
            val sep by androidx.compose.animation.core.animateFloatAsState(if (UiScroll.busy) 1f else 0f, androidx.compose.animation.core.spring(dampingRatio = 0.72f, stiffness = 260f), label = "sep")
            // landscape tablet: the mini player docks as a full-width bar (Spotify-style now-playing bar), not a small floating pill
            // wide screens have no bottom NavBar (it owns the system-nav inset on phones), so the mini
            // player must clear the nav bar itself - else it docks half under it and taps die in the system zone (Ayush Dec 4: "mini player tap doesn't expand")
            // a set that is playing keeps its own bar here, so leaving the set player never hides the music: tapping it
            // goes straight back to where the set is (Ayush, 14 Dec: reopening the app must not lose the player)
            val setBar = SetDeck.playing
            if (setBar && !PartyPlayerState.open) Box(Modifier.fillMaxWidth().then(if (!barShown) Modifier.navigationBarsPadding().padding(bottom = 8.dp) else Modifier), contentAlignment = Alignment.Center) {
                Box(Modifier.widthIn(max = if (wide && !flushNav) 440.dp else Dp.Unspecified)) {
                    SetMiniBar(onOpen = { PartyPlayerState.open = true })
                }
            }
            if (miniShown) Box(Modifier.fillMaxWidth().then(if (!barShown) Modifier.navigationBarsPadding().padding(bottom = 8.dp) else Modifier), contentAlignment = Alignment.Center) { Box(Modifier.widthIn(max = if (wide && !flushNav) 440.dp else Dp.Unspecified)) { MiniPlayer(pc, if (GlassBlur.active && CanBlur) haze else null, docked = flushNav) { full = true } } }
if (barShown) { if (miniShown) Spacer(Modifier.height((3 + sep * 6).dp)); Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Box(Modifier.widthIn(max = Dp.Unspecified)) { NavBar(tab, if (GlassBlur.active && CanBlur) haze else null, onDouble = { if (tabs[it].first == "Music") MusicRefresh.n++ }) { page = null; full = false; tab = it } } } }
        } }
        if (meta != null && pc != null && !full && (inRoom || (tab != 2 && (page == "agent" || page == "support")))) IslandPill(pc) { if (PartyState.active) { page = "party"; full = false } else { page = null; full = false; tab = 2 } }
        SideEffect { PartyState.foreground = (page == "party") }
        if (PartyState.active && page != "party") { Box(Modifier.size(0.dp)) { PartyScreen(pc) { page = null } } }
        PartyChooser(pc)
        CompositionLocalProvider(LocalSheetHaze provides (if (GlassBlur.active && CanBlur) haze else null)) { SheetHost.content?.invoke() }
        StrobeOverlay()
        }
        // Identifying Songs is its own full screen too (Ayush, Dec 12: "sheet nahi, apna screen"), so it sits past the rail
        if (FindPage.open) IdentifyingSongsScreen(pc)
        // back from identify lands on Search (Ayush, Dec 13: "back karne pe search page aaye")
        LaunchedEffect(FindPage.open) {
            if (!FindPage.open && FindPage.goSearch) { FindPage.goSearch = false; page = null; full = false; tab = 1 }
        }
        // one back press closes one thing: a detail page, then the full player, then back to Home. Never the whole app.
        androidx.activity.compose.BackHandler(enabled = !FindPage.open && !settingsPage && (page != null || full || tab != 0)) {
            when {
                page != null -> page = null
                full -> full = false
                tab != 0 -> tab = 0
            }
        }
        // A row that is half scrolled shows its top half and stops dead at the edge, which reads as a broken row
        // (Main, 16 Dec: "the Appearance row is cut through the middle of its subtitle"). A short fade just above the
        // navigation bar reads as "there is more below" instead. It draws over the scroll edge of every screen, and it
        // never covers the navigation bar itself.
        val navBarDp = with(androidx.compose.ui.platform.LocalDensity.current) {
            WindowInsets.navigationBars.getBottom(this).toDp()
        }
        Box(Modifier.align(Alignment.BottomCenter).offset(y = -navBarDp).fillMaxWidth().height(26.dp).background(
            Brush.verticalGradient(listOf(Color.Transparent, Color(0xFF0B0B0D)))))

        // full-bleed player: sits in the outer box, past the cutout/navigation inset padding; PlayerScreen pads its own content inside the safe area
        AnimatedVisibility(full && pc != null, enter = slideInVertically(androidx.compose.animation.core.spring(0.86f, 380f)) { it } + fadeIn(tween(200)),
            exit = slideOutVertically(tween(300)) { it } + fadeOut(tween(200))) {
            if (pc != null) PlayerScreen(pc) { full = false }
        }
    }
}

@Composable
fun NavBar(sel: Int, haze: dev.chrisbanes.haze.HazeState? = null, onDouble: (Int) -> Unit = {}, onSel: (Int) -> Unit) {
    var lastTap by remember { mutableStateOf(-1 to 0L) }
    val hap = androidx.compose.ui.platform.LocalHapticFeedback.current
    val pill = RoundedCornerShape(34.dp)
    val bdG = if (hpEnh() && haze != null) LocalNavBackdrop.current else null
    // a soft dark fade so the floating pill stays readable over any list, then the glass pill itself
    // the system gesture strip is mostly empty glass below the labels, so only a third of it is kept as a gap: the bar sits nearer the screen edge
    // The system navigation bar is consumed once by the app container above, so this is only the pill's own margin:
    // deriving it from the inset again doubled the gap and left the bar floating an inch above the system buttons with
    // page content showing underneath (Main, 16 Dec: "navbar niche ho").
    val gap = 6.dp
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
        val tabW = (maxWidth - 36.dp - 8.dp) / tabs.size
        // The indicator follows a finger dragged across the bar and settles on a tab when it is let go (Main, 15 Dec).
        // One Animatable is the single source of truth: the spring can be interrupted at any moment by a new drag,
        // which is what makes it feel like a liquid rather than a snap.
        val navScope = rememberCoroutineScope()
        val rest = tabW * sel
        val offset = remember(tabW) { androidx.compose.animation.core.Animatable(rest, androidx.compose.ui.unit.Dp.VectorConverter) }
        var dragging by remember { mutableStateOf(false) }
        var crossed by remember { mutableStateOf(sel) }
        LaunchedEffect(rest, dragging) {
            if (!dragging) offset.animateTo(rest, androidx.compose.animation.core.spring(dampingRatio = 0.8f, stiffness = 150f, visibilityThreshold = 0.05.dp))
        }
        val ind = offset.value
        // tagged so the pre-flight can read the pill's real bounds out of the accessibility dump at any size
        Box(Modifier.semantics { contentDescription = "wavy-nav-pill" }.padding(start = 18.dp, end = 18.dp, top = 6.dp, bottom = gap).fillMaxWidth()
            .then(if (bdG != null) Modifier.clip(pill).backdropGlass(bdG, pill) else Modifier)
            .then(if (haze != null && bdG == null) Modifier.clip(pill).hazeBlur(input = dev.chrisbanes.haze.HazeInput.Sources(haze), style = dev.chrisbanes.haze.blur.HazeBlurStyle { blurRadius(22.dp) }) else Modifier)
            .then(if (haze != null && bdG == null) Modifier.lensMagnify(pill) else Modifier)
            .background(Color(if (haze != null) 0x70141414L else 0xEE141414L), pill).glassClassic(pill, 0.9f).liquidPress()
            .pointerInput(tabW, tabs.size) {
                detectHorizontalDragGestures(
                    onDragStart = { dragging = true; crossed = (offset.value.value / tabW.value).roundToInt().coerceIn(0, tabs.size - 1) },
                    onDragEnd = {
                        dragging = false
                        val target = (offset.value.value / tabW.value).roundToInt().coerceIn(0, tabs.size - 1)
                        navScope.launch {
                            offset.animateTo(tabW * target, androidx.compose.animation.core.spring(dampingRatio = 0.72f, stiffness = 320f, visibilityThreshold = 0.05.dp))
                        }
                        if (target != sel) { hapticTick(hap, androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove); onSel(target) }
                    },
                    onDragCancel = {
                        dragging = false
                        navScope.launch { offset.animateTo(tabW * sel, androidx.compose.animation.core.spring(dampingRatio = 0.8f, stiffness = 200f)) }
                    },
                ) { change, amount ->
                    change.consume()
                    val max = (tabW * (tabs.size - 1)).value
                    val next = (offset.value.value + amount / density).coerceIn(0f, max)
                    navScope.launch { offset.snapTo(next.dp) }
                    // a tick as the indicator passes each tab, so the finger feels where it is without looking
                    val at = (next / tabW.value).roundToInt().coerceIn(0, tabs.size - 1)
                    if (at != crossed) { crossed = at; hapticTick(hap, androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove) }
                }
            }) {
            // Colour follows what is actually behind the bar: the blurred page content is sampled from the recorded
            // screen layer (a thin strip behind the bar, averaged to one colour, twice a second, only while blur is on).
            // Without blur there is no recorded layer, so it falls back to the song's own tint.
            val lens = LocalLensSource.current
            var pageTint by remember { mutableStateOf(Color.Transparent) }
            if (haze != null && lens != null) {
                LaunchedEffect(lens) {
                    while (true) {
                        if (ind != tabW * sel) { kotlinx.coroutines.delay(120); continue }   // no screen capture while the lens is travelling: it costs frames exactly when the glide needs them
                        try {
                            val shot = lens.toImageBitmap()
                            val bmp = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                                val full = shot.asAndroidBitmap()
                                val w = full.width; val h = full.height
                                if (w <= 0 || h <= 0) null else {
                                    val strip = android.graphics.Bitmap.createBitmap(full, 0, (h * 0.85f).toInt().coerceIn(0, h - 1), w, (h * 0.15f).toInt().coerceIn(1, h))
                                    val px = android.graphics.Bitmap.createScaledBitmap(strip, 1, 1, true).getPixel(0, 0)
                                    full.recycle(); strip.recycle(); px
                                }
                            }
                            if (bmp != null) pageTint = Color(bmp)
                        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { }
                        kotlinx.coroutines.delay(500)
                    }
                }
            }
            val navTint by animateColorAsState(when {
                pageTint != Color.Transparent -> pageTint.copy(alpha = 0.30f)
                MiniTint.c == Color.Transparent -> Theming.cur().accent2.copy(alpha = 0.10f)
                else -> MiniTint.c.copy(alpha = 0.30f)
            }, tween(1100), label = "navTint")   // slow fade so a page change never flashes the bar a new colour
            Box(Modifier.matchParentSize().clip(pill).background(Brush.verticalGradient(listOf(navTint, navTint.copy(alpha = navTint.alpha * 0.25f)))))
            // the selected tab sits in a clear glass lens that slides to the next one; no fill of its own, so no grey or brown haze beside the icon
            val bubble = RoundedCornerShape(28.dp)
            Box(Modifier.padding(4.dp).offset(x = ind).width(tabW).height(56.dp)
                // while it travels the lens stretches a little and flattens, like a drop of liquid in motion
                .graphicsLayer { val nearest = (ind.value / tabW.value).roundToInt().coerceIn(0, tabs.size - 1); val d = (kotlin.math.abs(ind.value - tabW.value * nearest) / tabW.value).coerceIn(0f, 1f); scaleX = 1f + 0.14f * d; scaleY = 1f - 0.05f * d }
                .then(if (haze != null) Modifier.lensMagnify(bubble, 1.3f) else Modifier)
                // No rim on the selected lens: a 1dp ring on a capsule this small, inside the pill's own rim, read as a
                // circle inside a circle (Ayush, 16 Dec). A soft fill that fades downward keeps the pill the only
                // outline on screen while the lens still slides and stretches.
                .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = if (haze != null) 0.10f else 0.14f), Color.White.copy(alpha = 0.02f))), bubble))
            Row(Modifier.fillMaxWidth().padding(4.dp)) {
                tabs.forEachIndexed { i, (name, icon) ->
                    val on = i == sel
                    // the icon grows as the indicator arrives over it, whichever way it is arriving
                    val near = (1f - (kotlin.math.abs(ind.value - tabW.value * i) / tabW.value)).coerceIn(0f, 1f)
                    val col by animateColorAsState(if (near > 0.5f) W.Pink else Color(0xFFD2CDD9), tween(160), label = "c")
                    val sc = 1f + 0.14f * near
                Column(Modifier.weight(1f).height(56.dp).pressSwell().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { hapticTick(hap, androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove); val now = System.currentTimeMillis(); onSel(i); if (lastTap.first == i && now - lastTap.second < 400) { onDouble(i); lastTap = -1 to 0L } else lastTap = i to now }, verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(painterResource(if (i == 0 && on) R.drawable.wi_home_filled else icon), null, Modifier.size(26.dp).graphicsLayer { scaleX = sc; scaleY = sc }, tint = col)
                        Text(name, style = ts(11, FontWeight.Medium, col), maxLines = 1)
                    }
                }
            }
        }
    }
}

/** The thin progress line at the foot of the mini player. It ticks on its own so the pill above it stays still. */
@Composable
fun MiniPos(pc: PlayerConnection, id: String, fallback: Long, mod: Modifier = Modifier) {
    var pos by remember { mutableLongStateOf(0L) }
    LaunchedEffect(id) { while (true) { pos = pc.player.currentPosition; delay(500) } }
    val dur = pc.player.duration.takeIf { it > 0 } ?: fallback
    Box(mod.padding(horizontal = 20.dp).padding(bottom = 6.dp).fillMaxWidth().height(2.dp).clip(RoundedCornerShape(1.dp)).background(Color(0x2EFFFFFF))) {
        Box(Modifier.fillMaxWidth((pos.toFloat() / dur.coerceAtLeast(1)).coerceIn(0f, 1f)).fillMaxHeight().background(Brush.horizontalGradient(listOf(Theming.cur().accent2, Theming.cur().accent))))
    }
}

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
fun MiniPlayer(pc: PlayerConnection, haze: dev.chrisbanes.haze.HazeState? = null, docked: Boolean = false, onOpen: () -> Unit) {
    val bdG = if (hpEnh() && haze != null) LocalNavBackdrop.current else null
    val meta by pc.mediaMetadata.collectAsState()
    val playing by pc.isPlaying.collectAsState()
    val m = meta ?: return
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var tint by remember { mutableStateOf(Color(0xFF3A1428)) }
    LaunchedEffect(m.thumbnailUrl) {
        val u = m.thumbnailUrl ?: return@LaunchedEffect
        try {
            val p = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                val r = coil3.SingletonImageLoader.get(ctx).execute(coil3.request.ImageRequest.Builder(ctx).data(u).allowHardware(false).build())
                val b = (r as? coil3.request.SuccessResult)?.image?.toBitmap() ?: return@withContext null
                androidx.palette.graphics.Palette.from(b).generate()
            }
            if (p != null) {
                val c = p.getDarkMutedColor(p.getMutedColor(p.getDominantColor(0xFF3A1428.toInt())))
                val hsv = FloatArray(3); android.graphics.Color.colorToHSV(c, hsv)
                hsv[2] = hsv[2].coerceIn(0.26f, 0.44f); hsv[1] = hsv[1].coerceAtMost(0.85f)
                tint = Color(android.graphics.Color.HSVToColor(hsv))
            }
        } catch (_: Exception) {}
    }
    val tintA by androidx.compose.animation.animateColorAsState(tint, label = "tint")
    val fl by androidx.compose.animation.core.animateFloatAsState(if (UiScroll.busy) 1f else 0f, androidx.compose.animation.core.spring(dampingRatio = 0.72f, stiffness = 260f), label = "fl")
    SideEffect { MiniTint.c = tintA }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { MiniTint.c = Color.Transparent } }
    var addDlg by remember { mutableStateOf(false) }   // long-press the mini player to add the song to a playlist
    val shape = if (docked) RoundedCornerShape(16.dp) else RoundedCornerShape(percent = 50)   // docked: a wide now-playing bar; otherwise a full pill, like the navbar below it
    val ta = if (haze != null) 0.5f else 1f   // with real blur behind it the tint lets the page show through
    Box(Modifier.semantics { contentDescription = "wavy-mini-player" }.padding(horizontal = if (docked) 10.dp else 16.dp).fillMaxWidth().height(if (docked) 64.dp else 62.dp).graphicsLayer { scaleX = 1f - 0.02f * fl; scaleY = 1f - 0.02f * fl }.clip(shape)
        .then(if (bdG != null) Modifier.clip(shape).backdropGlass(bdG, shape) else Modifier)
        .then(if (haze != null && bdG == null) Modifier.clip(shape).hazeBlur(input = dev.chrisbanes.haze.HazeInput.Sources(haze), style = dev.chrisbanes.haze.blur.HazeBlurStyle { blurRadius(22.dp) }) else Modifier)
        .then(if (haze != null && bdG == null) Modifier.lensMagnify(shape) else Modifier)
        .background(Color(0xFF131313).copy(alpha = if (haze != null) 0.5f else 1f)).background(Brush.linearGradient(listOf(tintA.copy(alpha = 0.92f * ta), tintA.copy(alpha = 0.78f * ta), tintA.copy(alpha = 0.92f * ta)))).background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.06f), Color.Transparent)))
        .border(0.8.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.10f), Color.White.copy(alpha = 0.03f))), shape).combinedClickable(onClick = onOpen, onLongClick = { addDlg = true }).liquidPress()
        .then(if (docked) Modifier.pointerInput(Unit) { var acc = 0f; detectVerticalDragGestures(onDragStart = { acc = 0f }, onDragEnd = { if (acc < -40f) onOpen() }) { _, d -> acc += d } } else Modifier)   // docked bar: swipe up opens the full player
        .pointerInput(Unit) { var acc = 0f; detectHorizontalDragGestures(onDragStart = { acc = 0f }, onDragEnd = { if (S.s("beh_mini_swipe", "off") == "track") { if (acc < -140f) pc.seekToNext() else if (acc > 140f) pc.seekToPrevious() } }) { c, d -> if (S.s("beh_mini_swipe", "off") == "track") { c.consume(); acc += d } } }) {
        if (addDlg) AddToPlaylistDialog(m.id) { addDlg = false }
        // the cover is a vinyl circle that turns while the track plays and stops when it pauses (Ayush, 16 Dec: "live
        // circle"). The angle is advanced from the frame clock, so it never restarts or jumps on a recomposition, and it
        // is clipped to its own circle so no square corner can hang below the pill.
        var spin by remember { mutableStateOf(0f) }
        LaunchedEffect(playing, m.id) {
            if (!playing) return@LaunchedEffect
            var last = 0L
            while (true) {
                val now = androidx.compose.runtime.withFrameNanos { it }
                if (last != 0L) {
                    val dt = (now - last) / 1_000_000_000f
                    spin = (spin + dt * 12f) % 360f
                }
                last = now
            }
        }
        Row(Modifier.fillMaxSize().padding(start = 9.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            // the cover toggles play and pause; the rest of the row still opens the player, so neither tap is swallowed
            // (main, 17 Dec: he asked for the cover to act like the cover does elsewhere)
            AsyncImage(m.thumbnailUrl?.let { u -> if ((u.contains("googleusercontent.com") || u.contains("ggpht.com")) && u.contains("=")) u.substringBeforeLast("=") + "=w192-h192-l90-rj" else u }, null, Modifier.size(44.dp).graphicsLayer { rotationZ = spin }.clip(CircleShape).background(W.Card).clickable { pc.togglePlayPause() }.semantics { contentDescription = "Play or pause" }, contentScale = ContentScale.Crop)
            Column(Modifier.weight(1f).padding(horizontal = 11.dp)) {
                Text(m.title, style = ts(14, FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(m.artists.joinToString { it.name }, style = ts(11, color = Color(0xB0FFFFFF)), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(painterResource(if (playing) R.drawable.wavy_pause else R.drawable.wavy_play), if (playing) "Pause" else "Play", Modifier.size(40.dp).pressScale().clickable { pc.togglePlayPause() }.padding(7.dp), tint = Color.White)
            Icon(painterResource(R.drawable.wavy_next_ff), "Next song", Modifier.size(40.dp).pressScale().clickable { pc.seekToNext() }.padding(8.dp), tint = Color.White)
        }
        MiniPos(pc, m.id, m.duration * 1000L, Modifier.align(Alignment.BottomStart))
    }
}

@Composable
fun Cover(url: String?, size: androidx.compose.ui.unit.Dp, radius: Int = 10, modifier: Modifier = Modifier) {
    AsyncImage(url, null, modifier.size(size).clip(RoundedCornerShape(radius.dp)).background(Brush.linearGradient(listOf(Color(0xFF1E1E22), Color(0xFF131313)))), contentScale = ContentScale.Crop)
}

@Composable
fun HomeScreen(pc: PlayerConnection?, onSearch: () -> Unit, onSignOut: () -> Unit, onProfile: () -> Unit, onParty: () -> Unit = {}, onSettings: () -> Unit = {}, onUpdates: () -> Unit = onSettings, onPlaylist: (Long, String) -> Unit = { _, _ -> }) {
    // read here, in the composable body: the feed load below runs inside a LaunchedEffect, where a composable call
    // like LocalContext.current is a compile error
    val homeCtx = androidx.compose.ui.platform.LocalContext.current
    var feed by remember { mutableStateOf<Feed?>(HomeMem.feed) }
    // the cached Home is parsed off the main thread so opening the app does not stall
    LaunchedEffect(Unit) { if (HomeMem.feed != null) return@LaunchedEffect; val c = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { try { S.s("home_feed_cache_" + Api.uid, "").takeIf { it.length > 20 }?.let { parseFeed(JSONObject(it)) } } catch (e: Exception) { null } }; if (feed == null) { feed = c; HomeMem.feed = c } }
    var name by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var refreshing by remember { mutableStateOf(false) }
    LaunchedEffect(reload) {
        // coming back to Home must not refetch: a fresh memory cache is shown as is (Ayush, Dec 11)
        if (reload == 0 && HomeMem.feed != null && System.currentTimeMillis() - HomeMem.at < 120_000L) { refreshing = false; return@LaunchedEffect }
        // A cold launch reuses the feed already stored on this phone when it is younger than half an hour. The server's
        // payload is about 220 KB and it was being pulled on every single launch - his phone, and 104 times per gate on
        // the emulator - which is the bulk of this project's Supabase egress (Main, 19 Dec). Pull-to-refresh and any
        // return after 30 minutes still fetch, so the feed stays current.
        if (reload == 0 && feed != null) {
            val cachedAt = S.s("home_feed_at_" + Api.uid, "").toLongOrNull() ?: 0L
            if (cachedAt > 0L && System.currentTimeMillis() - cachedAt < 30 * 60_000L) {
                com.wavy.music.wavy.WavyLog.i("WavyFeed", "home feed from this phone, " + ((System.currentTimeMillis() - cachedAt) / 60_000L) + " min old, not fetched again")
                refreshing = false
                return@LaunchedEffect
            }
        }
        err = null
        try {
            // a dead network must not leave Home on its shimmer forever: the whole load gets a hard deadline
            val answered = kotlinx.coroutines.withTimeoutOrNull(25000L) {
            // the name request goes out together with the feed instead of after it: one round trip less on a cold open
            val nameJob = async(kotlinx.coroutines.Dispatchers.IO) {
                try { (Api.get("profiles?id=eq.${Api.uid}&select=name") as? JSONArray)?.optJSONObject(0)?.optString("name").orEmpty() } catch (e: Exception) { "" }
            }
            runCatching { userLanguages() }; LangGuard.reset()
            // A cold or busy database can cancel the query at its 8 s limit: one quiet retry turns that into a Home
            // that takes a moment longer instead of a Home that fails (pre-flight emulator, 16 Dec: four 57014s).
            // It never fires with no network: there the first failure is certain to repeat, and a retry only doubles
            // the wait before the same error. The retry is logged once per Home load so its frequency is measurable.
            val online = try {
                val cm = homeCtx.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
                cm?.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
            } catch (e: Exception) { true }
            val raw = try { Api.rpc("home_feed") as JSONObject } catch (e: Exception) {
                if (!online) throw e
                com.wavy.music.wavy.WavyLog.w("WavyFeed", "home_feed failed once (" + (e.message ?: "?") + "), retrying after 700 ms")
                kotlinx.coroutines.delay(700)
                Api.rpc("home_feed") as JSONObject
            }
            // parsing a large feed and the language charts is CPU work: keep it off the frame thread so the
            // screen is already scrolling while it happens
            val built = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { parseFeed(raw)?.withLanguageCharts() }
            feed = built
            HomeMem.feed = built; HomeMem.at = System.currentTimeMillis()
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                try {
                    val s = raw.toString()
                    if (s.length < 400_000) { S.put("home_feed_cache_" + Api.uid, s); S.put("home_feed_at_" + Api.uid, System.currentTimeMillis().toString()) }
                } catch (_: Exception) { }
            }
            name = nameJob.await().ifBlank { Api.email.substringBefore("@") }
            true
            }
            if (answered == null) {
                ErrorLog.report("home", "home feed gave no answer in 25 s (uid=" + Api.uid + ")")
                // still show real songs: the public language charts need no account feed, and the line has to say so
                // instead of reading like the page is empty while shelves are on it (Main, 14 Dec)
                var showedChart = false
                if (feed == null) try {
                    val chart = selectedChartPicks(18)
                    if (chart.isNotEmpty()) { val f = Feed(listOf(Section("language_hits", "trending", "Hits in your languages", "From the language charts", chart.firstOrNull()?.cover, chart, emptyList(), emptyList())), null); feed = f; HomeMem.feed = f; HomeMem.at = System.currentTimeMillis(); showedChart = true }
                } catch (e: Exception) { }
                err = if (showedChart) "Your feed did not load, so this is the language charts. Check your internet and try again."
                      else "Your feed did not load. The playlists below still work. Check your internet and try again."
            }
        } catch (e: ApiError) { err = humanErr(e) } catch (e: Exception) { err = "Something went wrong." }
        refreshing = false
    }
    var cat by remember { mutableStateOf("All") }
    // CI only: pick the Music tab's category by name, because the chip it belongs to can sit off the edge of a phone
    LaunchedEffect(CiOpen.tick.intValue) { CiOpen.cat?.let { c -> cat = c; CiOpen.cat = null } }
    var tiles by remember { mutableStateOf<List<Triple<Long, String, String?>>>(emptyList()) }
    var chill by remember { mutableStateOf<List<Track>>(emptyList()) }
    LaunchedEffect(reload) {
        try {
            val a = (Api.rpc("profile_stats") as? JSONObject)?.optJSONArray("playlists")
            tiles = (0 until (a?.length() ?: 0)).map { a!!.getJSONObject(it) }.filter { !it.optBoolean("is_favourite") }
                .map { Triple(it.getLong("id"), it.optString("name"), if (it.isNull("cover_url")) null else it.optString("cover_url")) }
        } catch (e: Exception) { }
    }
    var chillTry by remember { mutableIntStateOf(0) }
    var chillFail by remember { mutableStateOf(false) }
    LaunchedEffect(cat, chillTry) {
        if (cat == "Chill" && chill.isEmpty()) { chillFail = false
            try { chill = LangGuard.filter((Api.rpc("search_all", JSONObject().put("p_q", "chill").put("p_limit", 30)) as? JSONObject)?.optJSONArray("songs").tracks()); if (chill.isEmpty()) chillFail = true } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { chillFail = true } }
    }
    val st = rememberLazyListState()
    WatchScroll(st.isScrollInProgress)
    val shift = if (st.firstVisibleItemIndex == 0) st.firstVisibleItemScrollOffset else 4000
    // Default Home look "Midnight": Spotify-dark #121212 base (sampled from the reference screenshot) with a very soft tonal lift at the top and a faint vignette. Static, so it costs nothing on slow phones. "Aurora" is the old multicolour look, chosen in Settings > Display.
    val aurora = S.s("home_look", "midnight") == "aurora"
    var heroArt by remember { mutableStateOf<String?>(null) }
    var drawer by remember { mutableStateOf(false) }
    var editPage by remember { mutableStateOf<String?>(null) }
    val homeBd = com.kyant.backdrop.backdrops.rememberLayerBackdrop()
    val artTint by rememberArtTint(heroArt)
    // Home proves itself: "Liked Songs" is a tile here and in the Library, so it cannot tell the two apart (Main, 16 Dec)
    Box(Modifier.fillMaxSize().semantics { contentDescription = "wavy-home" }.background(if (aurora) W.Bg else if (hpEnh()) Color.Black else Color(0xFF121212))) {
        Box(Modifier.fillMaxSize().then(if (hpEnh()) Modifier.layerBackdrop(homeBd) else Modifier)) {
        if (aurora) Backdrop(Modifier.fillMaxWidth().height(1400.dp).offset { IntOffset(0, -shift) }, tint = Color(0xFF2B0B3A)) {}
        else if (hpEnh()) Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black, 1f to Color.Black))) else Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0xFF242424), 0.28f to Color(0xFF161616), 0.7f to Color(0xFF121212), 1f to Color(0xFF0D0D0D))))
        WallpaperLayer()
        if (false && !aurora && cat == "All" && hpEnh()) Box(Modifier.fillMaxSize().drawBehind { drawRect(Brush.radialGradient(0f to artTint.copy(alpha = artTint.alpha * 0.42f), 0.55f to artTint.copy(alpha = artTint.alpha * 0.14f), 1f to Color.Transparent, center = androidx.compose.ui.geometry.Offset(size.width / 2f, size.height * 0.20f), radius = size.width * 1.15f)) })
        }
        HpDrawer(drawer, homeBd, name, { drawer = false }, onProfile, { RecentNav.open?.invoke(); Unit }, onParty, onSettings, onUpdates, onSearch)
        val f = feed
        // read outside the LazyListScope lambda: it is not a @Composable context
        val widePairHome = androidx.compose.ui.platform.LocalConfiguration.current.let { it.screenWidthDp >= Breakpoints.EXPANDED && it.screenWidthDp > it.screenHeightDp }
        @OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
        androidx.compose.material3.pulltorefresh.PullToRefreshBox(isRefreshing = refreshing, onRefresh = {
            refreshing = true; reload++
        }, modifier = Modifier.fillMaxSize().statusBarsPadding()) {
        LazyColumn(state = st, contentPadding = PaddingValues(bottom = BottomChrome.pad), modifier = Modifier.fillMaxSize().edgeFade(), flingBehavior = hpFling()) {
            col {
                if (!hpEnh()) {
                Row(Modifier.padding(horizontal = 16.dp).padding(top = 12.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    var hr by remember { mutableIntStateOf(java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)) }
                    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(60000); hr = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) } }
                    Column(Modifier.weight(1f)) {
                        Text(if (hr in 5..11) "Good morning" else if (hr in 12..16) "Good afternoon" else if (hr in 17..20) "Good evening" else "Good night", style = ts(13, color = Color(0x99FFFFFF)))
                        Text("Home", style = ts(34, FontWeight.Bold))
                    }
                    listOf(Triple(R.drawable.history, { RecentNav.open?.invoke(); Unit }, 0), Triple(R.drawable.group_outlined, onParty, 1), Triple(R.drawable.settings, onSettings, 2)).forEach { (ic, f, _) ->
                        Box(Modifier.padding(start = 6.dp).size(40.dp).glass(CircleShape).clickable(onClick = f), contentAlignment = Alignment.Center) {
                            Icon(painterResource(ic), null, Modifier.size(20.dp), tint = Color.White) }
                    }
                    Box(Modifier.padding(start = 6.dp).size(40.dp).clip(CircleShape).background(W.Grad).clickable(onClick = onProfile), contentAlignment = Alignment.Center) {
                        val hav = rememberAvatar(androidx.compose.ui.platform.LocalContext.current)
                        if (hav != null) androidx.compose.foundation.Image(hav.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                        else Text(name.take(1).uppercase().ifEmpty { "W" }, style = ts(20, FontWeight.Bold)) }
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    listOf("All", "Music", "Chill", "Mood", "Podcasts").forEach { c ->
                        Box(Modifier.height(34.dp).then(if (c == cat) Modifier.clip(RoundedCornerShape(50)).background(W.Pink) else Modifier.glass(RoundedCornerShape(50))).clickable { cat = c }.padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                            Text(c, style = ts(13, if (c == cat) FontWeight.SemiBold else FontWeight.Medium), maxLines = 1, softWrap = false)
                        }
                    }
                }
                } else {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 12.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(42.dp).clip(CircleShape).background(W.Grad).pressScale().clickable { if (hpEnh()) drawer = true else onProfile() }, contentAlignment = Alignment.Center) {
                        val hav = rememberAvatar(androidx.compose.ui.platform.LocalContext.current)
                        if (hav != null) androidx.compose.foundation.Image(hav.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                        else Text(name.take(1).uppercase().ifEmpty { "W" }, style = ts(20, FontWeight.Bold)) }
                    Row(Modifier.weight(1f).graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }.drawWithContent { drawContent(); drawRect(Brush.horizontalGradient(0.88f to Color.Black, 1f to Color.Transparent), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn) }.horizontalScroll(rememberScrollState()).padding(start = 8.dp, end = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        listOf("All", "Music", "Audiobooks", "Podcasts", "Chill").forEach { c ->
                            Box(Modifier.height(38.dp).clip(RoundedCornerShape(50)).then(if (c == cat) Modifier.background(Brush.linearGradient(listOf(W.Pink, W.Violet, W.Violet))).border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(50)) else Modifier.backdropGlass(homeBd, RoundedCornerShape(50)).border(0.8.dp, Color(0x40FFFFFF), RoundedCornerShape(50))).pressScale().clickable { cat = c }.padding(horizontal = 13.dp), contentAlignment = Alignment.Center) {
                                Text(c, style = ts(14, if (c == cat) FontWeight.SemiBold else FontWeight.Medium, Color.White), maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
                }
                Spacer(Modifier.height(10.dp))
            }
            if (cat == "Mood") item { MoodAgentTab(pc) } else if (cat == "Podcasts") item { PodcastsTab(pc, onEdit = { editPage = "pod" }) } else if (cat == "Audiobooks") item { AudiobooksTab(pc, onEdit = { editPage = "ab" }) } else if (cat == "Chill") item {
                Column {
                    Text("Chill", Modifier.padding(start = 20.dp, bottom = 12.dp), style = ts(24, FontWeight.SemiBold))
                    if (chill.isEmpty() && !chillFail) Text("Loading...", Modifier.padding(24.dp), style = ts(14, color = W.Dim))
                    if (chill.isEmpty() && chillFail) Text("Could not load chill songs. Tap to retry.", Modifier.padding(24.dp).clickable { chillTry++ }, style = ts(14, FontWeight.SemiBold, W.Pink))
                    chill.forEachIndexed { i, t -> TrackRow(t, pc) { playTracks(pc, chill, i, "Chill") } }
                }
            } else {
                val homeHeroOn = PageFlags.onKey("home_hero_on", false).value; val homeGridOn = PageFlags.onKey("home_grid_on", false).value
                if (cat == "All" && f != null && homeHeroOn) item { HpHero(f, pc, onArt = { heroArt = it }, stacked = st.firstVisibleItemIndex == 0 && st.firstVisibleItemScrollOffset < 240) }
                if (cat == "All" && f != null && homeGridOn) item { HpStartListening(f, pc) }
                if (cat == "All" && f != null && !homeHeroOn && PageFlags.on("home", "tiles")) item { QuickTiles(f.favouritesId, tiles, onPlaylist, onParty, f.sections.firstOrNull { it.type == "made_for_you" && it.tracks.isNotEmpty() }?.let { m -> { playTracks(pc, m.tracks, 0, m.title) } }) }
                if (cat == "All" && PageFlags.on("home", "party")) item { PartyLive(onParty) }
                if (cat == "All" && PageFlags.on("home", "friends")) item { FriendsNow(pc) }
                if (cat == "All" && PageFlags.on("home", "recent")) { item { RecentList(pc) } }
                if (f != null && !homeHeroOn) item { Hero(f, pc) }
                if (f != null && cat == "All" && PageFlags.on("home", "foryou")) item { ForYouShelf(pc) }
                if (cat == "All") item { CollectionsShelf(pc) }
                if (cat == "All" && PageFlags.on("home", "smart")) item { BestOfShelf(pc) }
                if (cat == "All" && PageFlags.on("home", "smart")) item { RelatedShelf(pc) }
                if (cat == "All" && PageFlags.on("home", "smart")) { item { BecauseShelf(pc) }; item { DiscoverShelf(pc) } }
                if (cat == "All" && PageFlags.on("home", "smart")) item { ReplayMixShelf(pc) }
                if (cat == "All" && PageFlags.on("home", "smart")) item { LikedSeedShelf(pc) }
                if (f == null) item {
                    Box(Modifier.fillMaxWidth().padding(60.dp), contentAlignment = Alignment.Center) {
                        if (err != null) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(err!!, style = ts(14, color = W.Dim)); Spacer(Modifier.height(12.dp))
                            Text("Try again", Modifier.clip(RoundedCornerShape(50)).background(W.Pink).clickable { reload++ }.padding(20.dp, 10.dp), style = ts(14, FontWeight.SemiBold))
                        } else HomeShimmer()
                    }
                } else if (PageFlags.on("home", "feedsec")) feedItems(f, pc, widePairHome, onEdit = { editPage = "home" }) else col { EditPageButton("Edit Home") { editPage = "home" } }
            }
        }
        }
        when (editPage) {
            "home" -> EditPageSheet("home", "Edit Home", listOf(
                EditRow("hero", "Hero cards", "Big swiping cards at the top of Home", false, "home_hero_on"),
                EditRow("grid", "Let's listen grid", "Songs picked from your taste, near the top", false, "home_grid_on"),
                EditRow("tiles", "Quick picks", "Liked Songs, Daily Mix and Listen Together tiles", true),
                EditRow("recent", "Recently played", "Pick up where you left off"),
                EditRow("foryou", "For you", "Made from what you replay"),
                EditRow("smart", "Smart shelves", "Best of, related and replay mixes", true),
                EditRow("party", "Listen Together card", "", true),
                EditRow("friends", "Friends listening", "", true),
                EditRow("feedsec", "More sections", "Charts, moods and shelves below"))) { editPage = null }
            "pod" -> EditPageSheet("pod", "Edit Podcasts", listOf(
                EditRow("hero", "Featured podcasts hero", "Big 3D swiping shows at the top", false),
                EditRow("top", "Top podcasts", ""),
                EditRow("cats", "Category shelves", ""),
                EditRow("fyp", "Episodes for you", ""))) { editPage = null }
            "ab" -> EditPageSheet("ab", "Edit Audiobooks", listOf(
                EditRow("hero", "Featured shelf hero", "Big 3D swiping books at the top", false),
                EditRow("cats", "Browse categories", ""),
                EditRow("shelves", "Bookshelves", ""))) { editPage = null }
        }
    }
}

@Composable
fun QuickTiles(favId: Long?, tiles: List<Triple<Long, String, String?>>, onPlaylist: (Long, String) -> Unit, onParty: () -> Unit, onDaily: (() -> Unit)?) {
    data class Q(val n: String, val sub: String?, val cover: String?, val icon: Int, val go: () -> Unit)
    val all = buildList {
        if (favId != null) add(Q("Liked Songs", null, null, R.drawable.wi_heart_filled) { onPlaylist(favId, "Favourites") })
        if (onDaily != null) add(Q("Daily Mix", "Made for you", null, R.drawable.library_music, onDaily))
        add(Q("Listen Together", "With friends", null, R.drawable.group_outlined, onParty))
        add(Q("Tonight's set", "Party mode", null, R.drawable.library_music) { SetPlan.forceOpen = true })
        tiles.forEach { (id, n, c) -> add(Q(n, null, c, R.drawable.library_music) { onPlaylist(id, n) }) }
    }.take(6)
    val tabletTiles = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= Breakpoints.MEDIUM
    val th = if (tabletTiles) 58.dp else 47.dp
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        all.chunked(if (tabletTiles) 3 else 2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { q ->
                    Row(Modifier.weight(1f).height(th).glass(RoundedCornerShape(14.dp)).clickable(onClick = q.go), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(th).background(W.Grad), contentAlignment = Alignment.Center) {
                            if (q.cover != null) Cover(q.cover, th, 0)
                            else Icon(painterResource(q.icon), null, Modifier.size(22.dp), tint = Color.White)
                        }
                        // Portrait first (Ayush, 16 Dec: "song text is being cut in mobile view"): a tile label wraps
                        // whole onto a second line instead of being cut with an ellipsis.
                        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                            Text(q.n, style = ts(if (tabletTiles) 15 else 13, FontWeight.Medium), maxLines = 2)
                            if (q.sub != null) Text(q.sub, style = ts(if (tabletTiles) 11 else 10, color = Color(0x99FFFFFF)), maxLines = 1)
                        }
                    }
                }
                repeat((if (tabletTiles) 3 else 2) - pair.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
    Spacer(Modifier.height(10.dp))
}

@Composable
fun Hero(f: Feed, pc: PlayerConnection?) {
    val s = f.sections.firstOrNull { it.type == "made_for_you" && it.tracks.isNotEmpty() } ?: f.sections.firstOrNull { it.type == "trending" && it.tracks.isNotEmpty() } ?: return
    Column(Modifier.padding(horizontal = 16.dp)) {
        Text("For you today", Modifier.padding(bottom = 12.dp), style = ts(22, FontWeight.Bold))
        Row(Modifier.fillMaxWidth().glass(RoundedCornerShape(26.dp)).clickable { playTracks(pc, s.tracks, 0, s.title) }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(s.tracks.first().cover ?: s.cover, 108.dp, 18)
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text("Playlist", Modifier.glass(RoundedCornerShape(50)).padding(horizontal = 9.dp, vertical = 2.dp), style = ts(10, FontWeight.SemiBold, Color(0xFFFFD6E4)), maxLines = 1, softWrap = false)
                Text(s.title, Modifier.padding(top = 6.dp), style = ts(16, FontWeight.Bold), maxLines = 2)
                Text(s.tracks.map { it.artist }.distinct().take(3).joinToString(", "), style = ts(12, color = Color(0xFFB9B2C4)), maxLines = 3)
            }
            Box(Modifier.size(50.dp).clip(CircleShape).background(Brush.verticalGradient(listOf(W.Pink, W.Pink2))), contentAlignment = Alignment.Center) { Icon(painterResource(R.drawable.wavy_play), null, Modifier.size(24.dp), tint = Color.White) }
        }
    }
    Spacer(Modifier.height(26.dp))
}

private fun androidx.compose.foundation.lazy.LazyListScope.feedItems(f: Feed, pc: PlayerConnection?, widePair: Boolean = false, onEdit: () -> Unit = {}) {
    val first = f.sections.firstOrNull { it.type == "made_for_you" } ?: f.sections.firstOrNull { it.type == "trending" }
    // one song shows once on Home: later sections drop songs already shown above (kept as is if fewer than 4 would remain)
    val shown = HashSet<String>(); first?.tracks?.forEach { shown.add(normKey(it)) }
    fun dd(s: Section): Section { if (s.tracks.isEmpty()) return s; val fr = s.tracks.filter { normKey(it) !in shown }; val use = if (fr.size >= 4) fr else s.tracks; use.forEach { shown.add(normKey(it)) }; return if (use.size == s.tracks.size) s else s.copy(tracks = use) }
    fun render(s0: Section) {
        if (s0.type == "artist_mix" || (s0 === first) || S.b("hide_" + s0.id)) return
        val s = dd(s0)
        when {
            s.albums.isNotEmpty() -> col(s.id) {
                CardShelf(s, pc)
                Spacer(Modifier.height(28.dp))
            }
            s.artists.isNotEmpty() -> col(s.id) {
                SectionHeader(s.title)
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    itemsIndexed(s.artists) { _, a ->
                        Column(Modifier.width(122.dp).clickable { ArtistNav.open?.invoke(a.id, a.name) }, horizontalAlignment = Alignment.CenterHorizontally) {
                            Cover(a.thumb, 122.dp, 61, Modifier.border(1.8.dp, Color(0x24FFFFFF), CircleShape))
                            Text(a.name, Modifier.padding(top = 8.dp), style = ts(13, FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (s.title.contains("might like", true)) {
                                val ctx2 = androidx.compose.ui.platform.LocalContext.current
                                val scope2 = rememberCoroutineScope()
                                var on by remember(a.id) { mutableStateOf(S.b("follow_" + a.id)) }
                                Text(if (on) "Following" else "Follow", Modifier.padding(top = 6.dp).clip(RoundedCornerShape(14.dp)).background(if (on) W.Pink else Color(0x12FFFFFF)).border(0.7.dp, if (on) W.Pink else Color(0x4DFFFFFF), RoundedCornerShape(14.dp))
                                    .clickable {
                                        // real follow, same path as the artist page button: local flag for the library list + server row so it holds on his other devices (Ayush Dec 4: "follow sach me ho")
                                        val want = !on
                                        on = want; S.put("follow_" + a.id, want)
                                        if (want) { S.put("fname_" + a.id, a.name); if (a.thumb != null) S.put("fthumb_" + a.id, a.thumb) }
                                        scope2.launch {
                                            val ok = if (want) followArtist(a.id, a.name, a.thumb) else unfollowArtist(a.id)
                                            if (!ok) { on = !want; S.put("follow_" + a.id, !want); android.widget.Toast.makeText(ctx2, "Could not reach the server. Try again.", android.widget.Toast.LENGTH_SHORT).show() }
                                        }
                                    }.padding(horizontal = 14.dp, vertical = 4.dp), style = ts(11, FontWeight.Medium))
                            }
                        }
                    }
                }
                Spacer(Modifier.height(28.dp))
            }
            s.type == "trending" -> col(s.id) {
                SectionHeader(s.title)
                s.tracks.take(5).forEachIndexed { i, t ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${i + 1}", Modifier.padding(start = 16.dp).width(26.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            style = ts(22, FontWeight.Bold, Color.Transparent).copy(drawStyle = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.2f), color = if (i < 3) W.Pink else Color(0x80FFFFFF)))
                        Box(Modifier.weight(1f)) { TrackRow(t, pc) { playTracks(pc, s.tracks, i, s.title) } }
                    }
                }
                Spacer(Modifier.height(28.dp))
            }
            s.tracks.isNotEmpty() -> col(s.id) {
                if (s.type == "more_like") Row(Modifier.padding(start = 20.dp, bottom = 12.dp).clickable { ArtistNav.open?.invoke(null, s.title.removePrefix("More like ")) }, verticalAlignment = Alignment.CenterVertically) {
                    Cover(s.cover, 46.dp, 23)
                    Column(Modifier.padding(start = 12.dp)) {
                        Text("More like", style = ts(13, color = Color(0xFFB9B2C4)))
                        Text(s.title.removePrefix("More like "), style = ts(22, FontWeight.SemiBold))
                    }
                } else Unit
                if (s.type != "more_like") CardShelf(s, pc) else LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    itemsIndexed(s.tracks) { i, t -> MiniCard(t.cover, t.title, t.artist) { playTracks(pc, s.tracks, i, s.title) } }
                }
                Spacer(Modifier.height(28.dp))
            }
        }
    }
    val rest = f.sections.filter { it.type != "artist_mix" && it !== first && !S.b("hide_" + it.id) }
    val ml = rest.filter { it.type == "more_like" }
    val trend = rest.firstOrNull { it.type == "trending" }
    val arts = rest.filter { it.artists.isNotEmpty() && it.type != "more_like" }
    val others = rest.filter { it.type != "more_like" && it !== trend && it !in arts }
    // On wide landscape screens, pair consecutive card shelves two per row so Home needs about half the vertical scrolling (Ayush: thoda jada scroll karna pad rha hai). Portrait is untouched.
    fun pairable(s: Section) = s.albums.isNotEmpty() || (s.tracks.isNotEmpty() && s.type != "trending" && s.type != "more_like")
    fun pairRun(sections: List<Section>) {
        var i = 0
        while (i < sections.size) {
            val a = sections[i]; val b = sections.getOrNull(i + 1)
            if (widePair && b != null && pairable(a) && pairable(b)) {
                val da = dd(a); val db2 = dd(b)
                col("pair_" + a.id + "_" + b.id) {
                    Row(Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) { CardShelf(da, pc) }
                        Column(Modifier.weight(1f)) { CardShelf(db2, pc) }
                    }
                    Spacer(Modifier.height(28.dp))
                }
                i += 2
            } else { render(a); i += 1 }
        }
    }
    pairRun(listOfNotNull(ml.getOrNull(0), arts.getOrNull(0)))
    col { MoodsGrid(pc) }
    val trendD = trend?.let { dd(it) }
    if (trendD != null && trendD.tracks.size >= 3) col(trendD.id) { PagedTracks("Hot for you", trendD.tracks, pc, "Updated daily") }
    if (!S.b("hide_mood_top")) col { MoodRow("Biggest in India", "top", pc) }
    ml.getOrNull(1)?.let { render(it) }
    col { LiveRow(pc) }
    pairRun(arts.drop(1))
    ml.getOrNull(2)?.let { render(it) }
    col { WeddingRow(pc) }
    pairRun(ml.drop(3))
    pairRun(others)
    col { MoodRow("Chill", "chill", pc) }
    if (!S.b("hide_mood_party")) col { MoodRow("Party and dance", "party", pc) }
    col { MoodRow("Gaming", "gaming", pc) }
    col { MoodRow("Focus and study", "focus", pc) }
    col { MoodRow("Meditation", "meditation", pc) }
    val mixes = f.sections.filter { it.type == "artist_mix" }
    if (mixes.isNotEmpty()) col {
        SectionHeader("To get you started")
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            itemsIndexed(mixes) { _, s -> BigCard(s.tracks.firstOrNull()?.cover ?: s.cover, s.title, s.subtitle) { playTracks(pc, s.tracks, 0, s.title) } }
        }
        Spacer(Modifier.height(28.dp))
    }
    col { EditPageButton("Edit Home", onEdit) }
}

@Composable
fun HomeEditor(secs: List<Pair<String, String>>) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
        Text(if (open) "Done" else "Edit Home", Modifier.glass(RoundedCornerShape(50), 0.8f).clickable { open = !open }.padding(18.dp, 9.dp), style = ts(14, FontWeight.Medium))
        if (open) {
            Text("Switch sections off. Changes show the next time you open Home.", Modifier.padding(top = 10.dp, bottom = 4.dp), style = ts(12, color = W.Dim))
            (listOf("mood_party" to "Party and dance", "mood_top" to "Top hits for you") + secs).forEach { (k, t) ->
                var on by remember(k) { mutableStateOf(!S.b("hide_$k")) }
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(t, Modifier.weight(1f), style = ts(15), maxLines = 1)
                    androidx.compose.material3.Switch(on, { v -> on = v; S.put("hide_$k", !v) })
                }
            }
        }
        Spacer(Modifier.height(30.dp))
    }
}

@Composable
fun SectionHeader(t: String) {
    val sub = when {
        t.startsWith("Chill") -> "Slow it down"; t.startsWith("Party") -> "Turn it up"; t.startsWith("Top hits") -> "Made from what you replay"
        t.startsWith("Albums") -> "From artists you play"; t.contains("favourite artists", true) -> "Most played"; t.contains("might like", true) -> "Fresh voices"
        t.startsWith("Recently") -> "Pick up where you left off"; t.startsWith("Trending") -> "Updated daily"; else -> null }
    Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
        if (sub != null) Text(sub, style = ts(12, color = Color(0x94FFFFFF)))
        Text(t, style = ts(20, FontWeight.SemiBold))
    }
}

@Composable
fun BigCard(cover: String?, label: String, sub: String?, onClick: () -> Unit) {
    Column(Modifier.width(216.dp).pressScale().clickable(onClick = onClick)) {
        Box {
            Cover(cover, 216.dp, 18, Modifier.height(122.dp).width(216.dp))
            Text(label, Modifier.align(Alignment.BottomStart).padding(9.dp).clip(RoundedCornerShape(11.dp)).background(Color(0x73101016)).border(0.7.dp, Color(0x40FFFFFF), RoundedCornerShape(11.dp)).padding(horizontal = 11.dp, vertical = 4.dp),
                style = ts(11, FontWeight.Medium, Color.White), maxLines = 1)
        }
        if (sub != null) Text(sub, Modifier.padding(top = 7.dp), style = ts(11, color = Color(0x8CFFFFFF)), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun MiniCard(cover: String?, title: String, sub: String, onClick: () -> Unit) {
    Column(Modifier.width(148.dp).pressScale().clickable(onClick = onClick)) {
        Cover(cover, 148.dp, 18)
        Text(title, Modifier.padding(top = 8.dp), style = ts(13, FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(sub, style = ts(11, color = Color(0x8CFFFFFF)), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** One card shelf (header + horizontal cards), shared by the single-column and the paired wide-landscape rendering. */
@Composable
private fun CardShelf(s: Section, pc: PlayerConnection?) {
    SectionHeader(s.title)
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        if (s.albums.isNotEmpty()) itemsIndexed(s.albums) { _, a -> MiniCard(a.cover, a.title, a.artist) { playTracks(pc, a.tracks, 0, a.title) } }
        else itemsIndexed(s.tracks) { i, t -> MiniCard(t.cover, t.title, t.artist) { playTracks(pc, s.tracks, i, s.title) } }
    }
}

@Composable
fun TrackRow(t: Track, pc: PlayerConnection?, onRemove: (() -> Unit)? = null, forceMenu: Boolean = false, onPlay: () -> Unit) {
    var menu by remember { mutableStateOf(forceMenu) }
    var pick by remember { mutableStateOf(false) }
    var cutOpen by remember { mutableStateOf(false) }
    var bgPick by remember { mutableStateOf(false) }
    if (bgPick) PlayerBgPicker { bgPick = false }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    if (pick) AddToPlaylistDialog(t.id) { pick = false }
    if (cutOpen) RingtoneCutter(t, pc) { cutOpen = false }
    val current by (pc?.mediaMetadata ?: kotlinx.coroutines.flow.MutableStateFlow<com.wavy.music.models.MediaMetadata?>(null)).collectAsState()
    val isCurrent = current?.id == t.id
    // Behavior settings: horizontal swipe actions on song rows. Off by default per direction.
    val swipeR = S.s("beh_swipe_right", "queue"); val swipeL = S.s("beh_swipe_left", "off")
    var swipeX by remember { mutableFloatStateOf(0f) }
    fun swipeAct(act: String) {
        when (act) {
            "next" -> { pc?.playNext(t.toMeta().toMediaItem()); Toast.makeText(ctx, "Will play next", Toast.LENGTH_SHORT).show() }
            "queue" -> { pc?.addToQueue(t.toMeta().toMediaItem()); Toast.makeText(ctx, "Added to queue", Toast.LENGTH_SHORT).show() }
            "like" -> scope.launch { Toast.makeText(ctx, if (likeTrack(t.id)) "Added to Favourites" else "Could not add. Try again.", Toast.LENGTH_SHORT).show() }
        }
    }
    Box(Modifier.offset { androidx.compose.ui.unit.IntOffset(swipeX.toInt(), 0) }.pointerInput(swipeR, swipeL) {
        if (swipeR != "off" || swipeL != "off") detectHorizontalDragGestures(
            onDragEnd = { if (swipeX > 260f) swipeAct(swipeR) else if (swipeX < -260f) swipeAct(swipeL); swipeX = 0f },
            onDragCancel = { swipeX = 0f }
        ) { c, d -> c.consume(); swipeX = (swipeX + d).coerceIn(if (swipeL != "off") -340f else 0f, if (swipeR != "off") 340f else 0f) }
    }) {
    Row(Modifier.fillMaxWidth().rowEnter().pressScale().background(if (isCurrent) Brush.horizontalGradient(listOf(W.Pink.copy(alpha = 0.14f), Color.Transparent)) else Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent)))
        .clickable(onClick = onPlay).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Cover(t.cover, 56.dp, 10)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(t.title, style = ts(16, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(t.artist, style = ts(13, color = Color(0xFFB9B2C4)), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box {
            Icon(painterResource(R.drawable.wi_more), "Song options", Modifier.size(34.dp).clip(CircleShape).clickable { menu = true }.padding(4.dp), tint = Color(0xFFB9B2C4))
            if (menu) {
                val dls by (WDl.util?.downloads ?: kotlinx.coroutines.flow.MutableStateFlow(emptyMap())).collectAsState()
                val isDone = WDl.doneIds(dls).contains(t.id)
                ShowSheet({ menu = false }) { close ->
                    BackHandler { close() }
                    val sdM = rememberSheetDrag { close() }
                    Box(Modifier.fillMaxSize().background(Color(0x99000000)).clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) { close(); pick = false }) {
                        // The song menu used to grow to its content: eleven rows filled the screen, the handle sat at the
                        // very top, and the last row was cut off by the system bar (Ayush, 16 Dec: "slam open, weird").
                        // It now opens part-way with the handle in view and scrolls inside itself, so the rest is a
                        // drag away and the final row can always come fully into view above the system bar.
                        // 0.80 rather than 0.62: the same reason as the player options sheet, this list is long and
                        // the bottom rows were against the system bar. Still part-way down, which the gate checks.
                        val sheetCap = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp * 0.80f)
                        Column(Modifier.align(Alignment.BottomCenter).then(sdM.mod).widthIn(max = 560.dp).fillMaxWidth().glassPanel(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).clickable(enabled = false) {}.navigationBarsPadding().semantics { contentDescription = "wavy-song-sheet" }) {
                            Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 10.dp).size(width = 44.dp, height = 4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x55FFFFFF)).semantics { contentDescription = "wavy-sheet-handle" })
                            Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Cover(t.cover, 56.dp, 10)
                                Column(Modifier.padding(start = 14.dp)) {
                                    Text(t.title, style = ts(18, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(t.artist, style = ts(14, color = Color(0xFFC9C1D3)), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            Box(Modifier.heightIn(max = (sheetCap - 132.dp).coerceAtLeast(70.dp))) {
                            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 10.dp)) {
                            // One clean row, a plain icon: the icon used to sit in a circle inside a rounded card, which
                            // is the same circle-in-a-rectangle look he objected to on the nav (Ayush, 16 Dec).
                            @Composable fun R2(icon: Int, title: String, sub: String?, red: Boolean = false, go: () -> Unit) {
                                Row(Modifier.fillMaxWidth().clickable(onClick = go).padding(horizontal = 22.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(painterResource(icon), null, Modifier.size(22.dp), tint = if (red) Color(0xFFFF6B8A) else Color(0xFFE9E4EE))
                                    Column(Modifier.padding(start = 18.dp)) {
                                        Text(title, style = ts(16, FontWeight.Medium, if (red) Color(0xFFFF6B8A) else Color.White))
                                        if (sub != null) Text(sub, style = ts(12, color = Color(0xFF9F98AB)))
                                    }
                                }
                                Box(Modifier.fillMaxWidth().padding(start = 62.dp, end = 22.dp).height(1.dp).background(Color(0x14FFFFFF)))
                            }
                                R2(R.drawable.wavy_next, "Play next", "Plays right after this song") { close(); pc?.playNext(t.toMeta().toMediaItem()) }
                                R2(R.drawable.wi_queue, "Add to queue", "Adds to the end of the queue") { close(); pc?.addToQueue(t.toMeta().toMediaItem()) }
                                if (onRemove != null) R2(R.drawable.wi_trash, "Remove from this playlist", null, red = true) { close(); onRemove() }
                                R2(R.drawable.wi_music, "Ringtone cutter", "Trim the song and save it as a ringtone") { close(); cutOpen = true }
                                R2(R.drawable.wi_listplus, "Add to playlist", "Pick one of your playlists") { close(); pick = true }
                                R2(R.drawable.wi_heart, "Like", "Add to Favourites") { close(); scope.launch { Toast.makeText(ctx, if (likeTrack(t.id)) "Added to Favourites" else "Could not add. Try again.", Toast.LENGTH_SHORT).show() } }
                                R2(R.drawable.group_outlined, "Start a Jam", "Listen together in a Party room") { close(); JamNav.open?.invoke() }
                                if (!t.artistId.isNullOrBlank()) R2(R.drawable.wi_library, "Go to artist", t.artist) { close(); ArtistNav.open?.invoke(t.artistId, t.artist) }
                                R2(R.drawable.wi_close, "Not interested", "Show fewer songs like this") { close(); TasteProfile.notInterested(t); HomeRefresh.n++; Toast.makeText(ctx, "Got it. Fewer songs like this.", Toast.LENGTH_SHORT).show() }
                                R2(R.drawable.wi_share, "Share", "Send the song link") {
                                    close()
                                    ctx.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                                        .putExtra(android.content.Intent.EXTRA_TEXT, "${t.title} - ${t.artist}\nhttps://music.youtube.com/watch?v=${t.id}"), "Share").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                                }
                                R2(R.drawable.download, if (isDone) "Downloaded" else "Download", "Saved in app storage, plays offline") { close(); if (isDone) Toast.makeText(ctx, "Already downloaded", Toast.LENGTH_SHORT).show() else { WDl.start(t); Toast.makeText(ctx, "Downloading...", Toast.LENGTH_SHORT).show() } }
                                val saveToPhone = rememberSaveToPhone(pc, t) { close() }
                                R2(R.drawable.download, "Save to phone storage", "A file in Music/Wavy (ogg or m4a) that any player opens") { saveToPhone() }
                                if (isDone) R2(R.drawable.wi_trash, "Remove download", "Delete the offline copy", red = true) { close(); WDl.remove(ctx, t.id); Toast.makeText(ctx, "Removed from Downloads", Toast.LENGTH_SHORT).show() }
                                R2(R.drawable.palette, "Player background", playerBgLabel()) { close(); bgPick = true }
                            }
                            }
                        }
                    }
                }
            }
        }
    }
    }
}

fun LazyListScope.col(key: Any? = null, content: @Composable ColumnScope.() -> Unit) { item(key = key) { Column(content = content) } }

object MiniTint { var c by androidx.compose.runtime.mutableStateOf(Color.Transparent) }

/**
 * How tall the floating chrome really is at the bottom of the screen (the nav pill, plus the mini player when it is
 * showing), measured from the layout instead of guessed. Every scrollable page pads its last row by this much so
 * nothing can sit under the pills (Main, 16 Dec: the podcast card was sliced off by the navigation bar).
 */
object BottomChrome {
    var h by androidx.compose.runtime.mutableStateOf(0.dp)
    /** The bottom padding a page uses: the measured chrome plus a little air, or the old 210dp until it is measured. */
    val pad: androidx.compose.ui.unit.Dp get() = if (h > 0.dp) h + 18.dp else 210.dp
}


object JamNav { var open: (() -> Unit)? = null }
object RecentNav { var open: (() -> Unit)? = null }
/** CI only: the page the pre-flight asks for, by its internal route, so it can photograph any screen directly. */
object CiOpen { var page: String? = null; var tab: Int? = null; var full: Boolean? = null; var cat: String? = null; var libChip: String? = null; var sheet: String? = null; var style: String? = null; var title: String? = null; val tick = androidx.compose.runtime.mutableIntStateOf(0) }

/** Opened from the player's three-dot menu and from Settings: the same report screen either way. */
/** The last Home feed, kept in memory so returning to Home shows it at once instead of rebuilding it. */
object HomeMem { @Volatile var feed: Feed? = null; @Volatile var at: Long = 0L }

object ReportNav { var open: (() -> Unit)? = null }


/** Left navigation rail for tablets and phones in landscape: the same four tabs as the bottom bar, as glass icons with labels. */
@Composable
fun WideRail(sel: Int, modifier: Modifier = Modifier, flush: Boolean = false, onExpand: (() -> Unit)? = null, onSel: (Int) -> Unit) {
    val shape = RoundedCornerShape(28.dp)
    val compact = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 480   // phones in landscape: icons only, and the rail scrolls if still too tall
    // flush (landscape tablet): full-height panel pinned to the left edge, solid, one hairline divider - no margins, no rounded card, no seam
    val panel = if (flush) modifier.fillMaxHeight().width(76.dp).background(Color(0xFF101012))
        .drawBehind { drawLine(Color(0x14FFFFFF), androidx.compose.ui.geometry.Offset(size.width - 0.5f, 0f), androidx.compose.ui.geometry.Offset(size.width - 0.5f, size.height), 1.dp.toPx()) }
        .windowInsetsPadding(WindowInsets.statusBars).windowInsetsPadding(WindowInsets.navigationBars).padding(vertical = 14.dp)
    else modifier.fillMaxHeight().padding(start = 10.dp).windowInsetsPadding(WindowInsets.statusBars).windowInsetsPadding(WindowInsets.navigationBars).padding(vertical = 8.dp).width(if (compact) 56.dp else 68.dp)
        .clip(shape).background(Color(0xEE141414), shape).glassClassic(shape, 0.9f).padding(vertical = if (compact) 8.dp else 14.dp)
    Column(panel,
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceEvenly) {
        tabs.forEachIndexed { i, (name, icon) ->
            val on = i == sel
            val col = if (on) W.Pink else Color(0xB3FFFFFF)
            Column(Modifier.width(if (compact) 46.dp else 60.dp).heightIn(min = 48.dp).clip(RoundedCornerShape(18.dp)).background(if (on) Color(0x26FF2D78) else Color.Transparent)
                .clickable { onSel(i) }.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Icon(painterResource(if (i == 0 && on) R.drawable.wi_home_filled else icon), null, Modifier.size(if (flush) 26.dp else 24.dp), tint = col)
                if (!compact) Text(name.removePrefix("Your "), style = ts(if (flush) 11 else 10, FontWeight.Medium, col), maxLines = 1)
            }
        }
        if (onExpand != null) Icon(painterResource(R.drawable.wi_back), "Widen the sidebar", Modifier.clip(CircleShape).clickable { onExpand() }.padding(6.dp).size(30.dp).graphicsLayer { rotationZ = 180f }, tint = Color(0xB3FFFFFF))
    }
}

/** Expanded screens: a full sidebar with the app mark, labelled navigation and the first playlists; folds back to the rail. */
@Composable
fun WideSidebar(sel: Int, modifier: Modifier = Modifier, flush: Boolean = false, onSel: (Int) -> Unit, onPlaylist: (Long, String) -> Unit, onCollapse: () -> Unit) {
    val shape = RoundedCornerShape(28.dp)
    var pls by remember { mutableStateOf<List<Pair<Long, String>>>(emptyList()) }
    LaunchedEffect(Unit) {
        try {
            val sObj = Api.rpc("profile_stats") as? JSONObject
            val a = sObj?.optJSONArray("playlists")
            if (a != null) pls = (0 until a.length()).map { a.getJSONObject(it) }.map { it.getLong("id") to (if (it.optBoolean("is_favourite")) "Favourites" else it.optString("name")) }.take(5)
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { }
    }
    // flush (landscape tablet): full-height panel pinned to the left edge, solid, one hairline divider - same contents, no margins, no rounded card, no seam
    val panel = if (flush) modifier.fillMaxHeight().width(260.dp).background(Color(0xFF101012))
        .drawBehind { drawLine(Color(0x14FFFFFF), androidx.compose.ui.geometry.Offset(size.width - 0.5f, 0f), androidx.compose.ui.geometry.Offset(size.width - 0.5f, size.height), 1.dp.toPx()) }
        .windowInsetsPadding(WindowInsets.statusBars).windowInsetsPadding(WindowInsets.navigationBars).padding(horizontal = 16.dp, vertical = 14.dp)
    else modifier.fillMaxHeight().padding(start = 10.dp).windowInsetsPadding(WindowInsets.statusBars).windowInsetsPadding(WindowInsets.navigationBars).padding(vertical = 8.dp).width(232.dp)
        .clip(shape).background(Color(0xEE141414), shape).glassClassic(shape, 0.9f).padding(horizontal = 12.dp, vertical = 14.dp)
    Column(panel) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.foundation.Image(painterResource(R.mipmap.ic_launcher_static), null, Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)))
            Text("Wavy", Modifier.padding(start = 10.dp).weight(1f), style = ts(19, FontWeight.Bold))
            Icon(painterResource(R.drawable.wi_back), "Narrow the sidebar", Modifier.clip(CircleShape).clickable { onCollapse() }.padding(6.dp).size(30.dp), tint = Color(0xB3FFFFFF))
        }
        Spacer(Modifier.height(16.dp))
        tabs.forEachIndexed { i, (name, icon) ->
            val on = i == sel
            val col = if (on) W.Pink else Color(0xB3FFFFFF)
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if (on) Color(0x26FF2D78) else Color.Transparent)
                .clickable { onSel(i) }.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(if (i == 0 && on) R.drawable.wi_home_filled else icon), null, Modifier.size(24.dp), tint = col)
                Text(name.removePrefix("Your "), Modifier.padding(start = 14.dp), style = ts(15, FontWeight.Medium, col), maxLines = 1)
            }
        }
        if (pls.isNotEmpty()) {
            Text("YOUR LIBRARY", Modifier.padding(start = 12.dp, top = 20.dp, bottom = 4.dp), style = ts(11, FontWeight.Bold, Color(0x80FFFFFF)))
            pls.forEach { (id, name) ->
                Text(name, Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onPlaylist(id, name) }.padding(horizontal = 12.dp, vertical = 9.dp), style = ts(14, color = Color(0xB3FFFFFF)), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}


/** Sign-in and set-up screens keep a comfortable form width on tablets and landscape phones, centred, instead of stretching edge to edge. */
@Composable
fun Narrow(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) { Box(Modifier.widthIn(max = 520.dp).fillMaxHeight()) { content() } }
}

/** The set's own mini bar: the track the set is on, a pause, and one tap back into the set player. */
@Composable
fun SetMiniBar(onOpen: () -> Unit) {
    val cur = SetDeck.nowPlaying
    val ctx = androidx.compose.ui.platform.LocalContext.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp).clip(RoundedCornerShape(18.dp))
        .background(Color(0xE6141016)).clickable { onOpen() }.padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF231B2B)))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(cur?.track?.title ?: "Your set", maxLines = 1, overflow = TextOverflow.Ellipsis, style = ts(14, FontWeight.SemiBold))
            Text(if (SetDeck.audioMoving) "SET · PLAYING" else "SET · " + (cur?.track?.artist ?: ""), maxLines = 1, overflow = TextOverflow.Ellipsis, style = ts(11, color = W.Dim))
        }
        Box(Modifier.size(36.dp).clip(CircleShape).clickable { if (SetDeck.playing) SetDeck.pauseDecks() else SetDeck.resumeLive() }, contentAlignment = Alignment.Center) {
            Text(if (SetDeck.playing) "II" else "▶", style = ts(15, FontWeight.Bold, W.Pink))
        }
    }
}

/**
 * CI only: the song menu on demand, for the pre-flight.
 *
 * The sheet used to be photographed by tapping the three dots on a Home row, which only exists on a phone: a wide
 * Home is tiles and a rail, so the sheet could never be opened there and the class fix went unphotographed on the
 * sizes where a sheet is most likely to break (16 Dec). This composes one row with its menu already open, so the
 * sheet draws at every size without a tap. Nothing calls it except the harness route.
 */
@Composable
fun CiSongSheet(pc: PlayerConnection?) {
    CiOpen.tick.intValue
    if (CiOpen.sheet != "songmenu") return
    Box(Modifier.size(0.dp)) {
        TrackRow(Track("wavy_ci_fixture", "Dealer", "Diljit, Da Future & Virk Andaaz", null, 180, null, null), pc, forceMenu = true) { }
    }
}
