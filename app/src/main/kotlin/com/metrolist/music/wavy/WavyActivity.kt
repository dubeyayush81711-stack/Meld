// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import kotlinx.coroutines.launch
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import androidx.activity.ComponentActivity
import androidx.compose.ui.unit.dp
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.wavy.music.db.MusicDatabase
import com.wavy.music.playback.MusicService
import com.wavy.music.playback.MusicService.MusicBinder
import com.wavy.music.playback.PlayerConnection
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/** How long the app keeps its hand on the playback service after it leaves the screen with nothing playing. */
private const val RELEASE_AFTER_MS = 50_000L

@AndroidEntryPoint
class WavyActivity : ComponentActivity() {
    @Inject lateinit var database: MusicDatabase
    @Inject lateinit var downloadUtil: com.wavy.music.playback.DownloadUtil
    @Inject lateinit var eqRepo: com.wavy.music.eq.data.EQProfileRepository

    private var connection: PlayerConnection? = null
    private var releaseJob: kotlinx.coroutines.Job? = null
    private var pc by mutableStateOf<PlayerConnection?>(null)
    private var bound = false

    private val sc = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            if (service is MusicBinder) {
                connection = PlayerConnection(this@WavyActivity, service, database, lifecycleScope)
                pc = connection
            }
        }
        override fun onServiceDisconnected(name: ComponentName?) { connection?.dispose() }
    }

    /** CI only: StrictMode logs every disk or network call that happens on the main thread, with its stack. */
    private fun armStrictModeForCi() {
        if (android.provider.Settings.Global.getString(contentResolver, "wavy_ci_demo") != "1") return
        try {
            android.os.StrictMode.setThreadPolicy(
                android.os.StrictMode.ThreadPolicy.Builder()
                    .detectDiskReads().detectDiskWrites().detectNetwork().detectCustomSlowCalls()
                    .penaltyLog().build()
            )
            android.os.StrictMode.setVmPolicy(android.os.StrictMode.VmPolicy.Builder().detectLeakedClosableObjects().penaltyLog().build())
            android.util.Log.i("WavyPerf", "strictmode armed")
        } catch (e: Exception) { }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        armStrictModeForCi()
        // when the phone is busy elsewhere, the thread that draws our frames gets the CPU first (a phone may refuse; then nothing changes)
        try { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DISPLAY) } catch (_: Exception) {}
        // ask for the screen's highest refresh rate at the current resolution; phones that top out at 60 or 90 Hz simply keep that
        // the fastest mode the screen offers on a phone that can drive it; a lite phone keeps the default mode so it stays cool (Ayush, Dec 11)
        if (!com.wavy.music.wavy.PerfProfile.lite) try { val d = if (android.os.Build.VERSION.SDK_INT >= 30) display else @Suppress("DEPRECATION") windowManager.defaultDisplay; val cur = d?.mode; val best = d?.supportedModes?.filter { cur != null && it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }?.maxByOrNull { it.refreshRate }; if (best != null) window.attributes = window.attributes.also { it.preferredDisplayModeId = best.modeId } } catch (_: Exception) {}
        enableEdgeToEdge()
        // landscape phones with a camera cutout: draw into the cutout strip instead of leaving a black bar (the app already pads its content by the cutout inset)
        if (android.os.Build.VERSION.SDK_INT >= 28) window.attributes = window.attributes.also { it.layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
        Api.init(this); S.init(this); ErrorLog.init(this); handleLink(intent)
        com.wavy.music.wavy.WavyLog.i("WavyBoot", "build " + com.wavy.music.BuildConfig.VERSION_NAME + " sha=" + com.wavy.music.BuildConfig.GIT_SHA)
        // the launch heartbeat: one row per launch, at most one an hour, so a phone that reports a failure can be tied to
        // the build it is running (18 Dec: he reported 1.0.1610 and no row existed for that build anywhere)
        try { com.wavy.music.wavy.DiagUp.launchPing(this) } catch (_: Exception) {}
        // the second source is checked once, in the background: a provider that no longer resolves must say so once
        // instead of hiding behind found=false on every track (saavn.dev did exactly that, 15 Dec)
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { com.wavy.music.wavy.AltSource.checkProvider() } }
        WDl.util = downloadUtil; WDl.db = database; WEqRepo.repo = eqRepo
        setContent { val d = androidx.compose.ui.platform.LocalDensity.current; androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density, minOf(d.fontScale, 1f))) { androidx.compose.material3.MaterialTheme(colorScheme = androidx.compose.material3.darkColorScheme(primary = com.wavy.music.wavy.Theming.cur().accent, surface = Color(0xFF131313), background = Color(0xFF0B0B0D), surfaceVariant = Color(0xFF1C1C1C), surfaceContainer = Color(0xFF181818), surfaceContainerHigh = Color(0xFF1C1C1C), surfaceContainerHighest = Color(0xFF222222), surfaceContainerLow = Color(0xFF131313), surfaceContainerLowest = Color(0xFF0B0B0D), onSurface = Color.White, onSurfaceVariant = Color(0xFFB9B2C4), onBackground = Color.White, outline = Color(0x33FFFFFF), outlineVariant = Color(0x22FFFFFF)), shapes = androidx.compose.material3.Shapes(extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(16.dp), small = androidx.compose.foundation.shape.RoundedCornerShape(16.dp), medium = androidx.compose.foundation.shape.RoundedCornerShape(20.dp), large = androidx.compose.foundation.shape.RoundedCornerShape(24.dp), extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(28.dp))) { WavyApp(pc); com.wavy.music.wavy.CrashNoteDialog(); com.wavy.music.wavy.CiSongSheet(pc) } } }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); handleLink(intent) }

    private fun handleLink(i: Intent?) {
        i?.getStringExtra("wavy_widget_route")?.let { route ->
            // "remix" and "identify" open the two new screens straight (a demo or a shortcut can land on them)
            if (route in setOf("search", "party", "recent", "settings", "remix", "identify") || route.startsWith("recent:") || route.startsWith("wplay:")) WidgetRoute.value.value = route
            // CI only: walk the song-recognition steps on a wav pushed over adb and log each one (the emulator has no microphone)
            if (route == "demo_fp" && android.provider.Settings.Global.getString(contentResolver, "wavy_ci_demo") == "1") {
                val path = i.getStringExtra("wavy_fp_file") ?: "/sdcard/wavy_fp.wav"
                lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    val tag = "WavyFp"
                    try {
                        val f = java.io.File(path)
                        android.util.Log.i(tag, "file exists=" + f.exists() + " bytes=" + f.length())
                        val pcm = com.wavy.music.wavy.DjMix.decodePcm(f, 8)
                        android.util.Log.i(tag, "decoded samples=" + (pcm?.first?.size ?: -1) + " rate=" + (pcm?.second ?: -1))
                        if (pcm != null) {
                            val p16 = com.wavy.music.wavy.Fingerprint.toPcm16(pcm.first)
                            val fp = com.wavy.music.wavy.Fingerprint.of(p16, pcm.second)
                            android.util.Log.i(tag, "fingerprint=" + (fp ?: "null") + " len=" + (fp?.length ?: 0))
                            android.util.Log.i(tag, "acoustid " + (com.wavy.music.wavy.FindSong.rawLookup(fp ?: "", (pcm.first.size / pcm.second)) ?: "null"))
                            android.util.Log.i(tag, "match=" + com.wavy.music.wavy.FindSong.ciMatch(fp ?: "", (pcm.first.size / pcm.second)))
                        }
                    } catch (e: Exception) { android.util.Log.e(tag, "failed: " + (e.message ?: "?")) }
                }
            }
            // CI only: start a real set of three songs so the deck handover can be read from the log
            if (route == "demo_set" && android.provider.Settings.Global.getString(contentResolver, "wavy_ci_demo") == "1") {
                com.wavy.music.wavy.CiRoute.pending = "set"
                com.wavy.music.wavy.SetPlan.autoStart = true
                android.util.Log.i("WavySet", "ci set requested")
            }
            // CI only: time the two-deck cut on a silent file, since a build machine cannot fetch a song
            if (route == "demo_deck" && android.provider.Settings.Global.getString(contentResolver, "wavy_ci_demo") == "1") {
                com.wavy.music.wavy.CiRoute.pending = "main"
                com.wavy.music.wavy.DeckProof.run(this)
            }
            // CI only: two real tones through the real decks, so the run can prove sound is produced at volume 1.0
            if (route == "demo_deck_audio" && android.provider.Settings.Global.getString(contentResolver, "wavy_ci_demo") == "1") {
                com.wavy.music.wavy.CiRoute.pending = "main"
                com.wavy.music.wavy.DeckProof.runAudible(this)
            }
            // CI and debug only: record a few seconds of what is really playing and run the recognition stage on it, so
            // the hit rate is measured on our own playback instead of on files someone has to send (Main, 15 Dec)
            if (route == "demo_fp_live" && android.provider.Settings.Global.getString(contentResolver, "wavy_ci_demo") == "1") {
                val secs = i?.getIntExtra("fp_secs", 8) ?: 8
                val count = (i?.getIntExtra("fp_count", 1) ?: 1).coerceIn(1, 20)
                lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    repeat(count) { n ->
                        val f = java.io.File(cacheDir, "fp_live_" + n + ".wav")
                        val bytes = com.wavy.music.wavy.FpTap.record(f, secs)
                        android.util.Log.i("WavyFind", "live clip=" + n + " bytes=" + bytes + " secs=" + secs)
                        if (bytes > 0) {
                            val t0 = android.os.SystemClock.elapsedRealtime()
                            val m = try { com.wavy.music.wavy.FindSong.identifyFile(f) { } } catch (e: Exception) { null }
                            android.util.Log.i("WavyFind", "live result=" + n + " match=" + (m?.let { it.title + " | " + it.artist } ?: "none") +
                                " took=" + (android.os.SystemClock.elapsedRealtime() - t0) + "ms bytes=" + bytes)
                        }
                        try { Thread.sleep(3_000) } catch (e: InterruptedException) { }
                    }
                }
            }
            // CI only: play one named track, so the probe can tell a dead track from a dead device
            if (route == "demo_play" && android.provider.Settings.Global.getString(contentResolver, "wavy_ci_demo") == "1") {
                com.wavy.music.wavy.CiPlay.loadOnly.value = false
                com.wavy.music.wavy.CiPlay.q.value = i.getStringExtra("demo_q").orEmpty()
                com.wavy.music.wavy.CiPlay.tick.value++
                android.util.Log.i("WavyCiPlay", "asked q=" + com.wavy.music.wavy.CiPlay.q.value)
            }
            // CI only: open the Music tab on a lyric fixture, so the song page can be photographed with lyrics that
            // are guaranteed to exist and are known line for line (no stream needed)
            if (route == "demo_lyrics" && android.provider.Settings.Global.getString(contentResolver, "wavy_ci_demo") == "1") {
                com.wavy.music.wavy.LyricsFixture.which = i.getStringExtra("wavy_lyrics").orEmpty().ifBlank { "a" }
                com.wavy.music.wavy.CiOpen.tab = 2
                com.wavy.music.wavy.CiOpen.tick.intValue++
                android.util.Log.i("WavyCiLyrics", "fixture=" + com.wavy.music.wavy.LyricsFixture.which)
            }
            // CI only: put a named track in the player without playing it, so the mini player can be photographed
            if (route == "demo_load" && android.provider.Settings.Global.getString(contentResolver, "wavy_ci_demo") == "1") {
                com.wavy.music.wavy.CiPlay.loadOnly.value = true
                com.wavy.music.wavy.CiPlay.q.value = i.getStringExtra("demo_q").orEmpty()
                com.wavy.music.wavy.CiPlay.tick.value++
                android.util.Log.i("WavyCiPlay", "asked to load only q=" + com.wavy.music.wavy.CiPlay.q.value)
            }
            // CI only: open the full player for the song the set is on, for the portrait and landscape screenshots
            if (route == "demo_bigplayer" && android.provider.Settings.Global.getString(contentResolver, "wavy_ci_demo") == "1") {
                com.wavy.music.wavy.PartyPlayerState.openBig = true
                com.wavy.music.wavy.PartyPlayerState.open = true
                android.util.Log.i("WavySet", "ci full player requested")
            }
            // CI only: stop the deck proof, so the memory after a release can be measured too
            if (route == "demo_deck_stop" && android.provider.Settings.Global.getString(contentResolver, "wavy_ci_demo") == "1") {
                com.wavy.music.wavy.SetDeck.stop()
                android.util.Log.i("WavySet", "deck proof stopped on request")
            }
            // CI only: build a real set with Hindi as the only chosen language, so the log can show nothing else got in
            if (route == "demo_set_hi" && android.provider.Settings.Global.getString(contentResolver, "wavy_ci_demo") == "1") {
                com.wavy.music.wavy.LangPick.save(setOf("hindi"))
                android.util.Log.i("WavySet", "ci set requested with languages=[hindi] only")
                com.wavy.music.wavy.CiRoute.pending = "set"
                com.wavy.music.wavy.SetPlan.autoStart = true
                com.wavy.music.wavy.SetPlan.forceOpen = true   // the app is already running, so the stage is opened live
            }
            // CI only: open the taste artist picker the way an Indian guest sees it (no languages chosen yet)
            if (route == "demo_artistpick" && android.provider.Settings.Global.getString(contentResolver, "wavy_ci_demo") == "1") {
                com.wavy.music.wavy.S.put("country", i?.getStringExtra("demo_country") ?: "in")
                com.wavy.music.wavy.LangPick.save(emptySet())
                android.util.Log.i("WavySet", "ci artist picker opened, country=" + com.wavy.music.wavy.S.s("country", ""))
                // "artistpick" is Wavy's own dark guest-list step. "picker" is the old light Metrolist screen, which
                // this route used to open: the pre-flight photographed that instead (16 Dec).
                com.wavy.music.wavy.CiRoute.pending = "artistpick"
                com.wavy.music.wavy.TastePick.forceOpen = true
            }
            // CI only: save a language choice and nothing else, so a run can photograph Home afterwards
            if (route == "demo_lang_save" && android.provider.Settings.Global.getString(contentResolver, "wavy_ci_demo") == "1") {
                com.wavy.music.wavy.LangPick.save(setOf(i?.getStringExtra("demo_lang") ?: "bhojpuri"))
                com.wavy.music.wavy.HomeRefresh.n++
                android.util.Log.i("WavySet", "ci language saved=" + com.wavy.music.wavy.LangPick.current())
            }
            // CI only: open the builder's "What kind?" step for one language, the step that rendered blank for Bhojpuri
            if (route == "demo_kind" && android.provider.Settings.Global.getString(contentResolver, "wavy_ci_demo") == "1") {
                com.wavy.music.wavy.LangPick.save(setOf(i?.getStringExtra("demo_lang") ?: "bhojpuri"))
                android.util.Log.i("WavySet", "ci kind step opened for lang=" + com.wavy.music.wavy.LangPick.current())
                com.wavy.music.wavy.KindPick.forceOpen = true
                com.wavy.music.wavy.CiRoute.pending = "kindpick"
            }
            // CI only: open a sheet directly, without a tap, so a sheet can be photographed at every size
            if (route == "demo_sheet" && android.provider.Settings.Global.getString(contentResolver, "wavy_ci_demo") == "1") {
                com.wavy.music.wavy.CiOpen.sheet = i.getStringExtra("wavy_sheet").orEmpty().ifBlank { "songmenu" }
                com.wavy.music.wavy.CiOpen.tick.intValue++
                android.util.Log.i("WavyCiSheet", "sheet=" + com.wavy.music.wavy.CiOpen.sheet)
            }
            // CI only: open any in-app page by its internal route ("set:hub", "updates", "pl:<id>:<name>"), so the
            // pre-flight can photograph every screen without a chain of taps.
            if (route == "demo_page" && android.provider.Settings.Global.getString(contentResolver, "wavy_ci_demo") == "1") {
                com.wavy.music.wavy.CiOpen.page = i.getStringExtra("wavy_page").orEmpty().ifBlank { null }
                // am start --es always arrives as a string, so read the string form first and fall back to the typed one
                if (i.hasExtra("wavy_tab")) com.wavy.music.wavy.CiOpen.tab =
                    (i.getStringExtra("wavy_tab")?.trim()?.toIntOrNull() ?: i.getIntExtra("wavy_tab", 0))
                if (i.hasExtra("wavy_cat")) com.wavy.music.wavy.CiOpen.cat = i.getStringExtra("wavy_cat").orEmpty().ifBlank { null }
                if (i.hasExtra("wavy_libchip")) com.wavy.music.wavy.CiOpen.libChip = i.getStringExtra("wavy_libchip").orEmpty().ifBlank { null }
                if (i.hasExtra("wavy_full")) com.wavy.music.wavy.CiOpen.full =
                    (i.getStringExtra("wavy_full")?.trim()?.toBooleanStrictOrNull() ?: i.getBooleanExtra("wavy_full", false))
                // CI only: force a player style for this launch, so the pre-flight can photograph Classic and Modern
                // without anyone tapping through Appearance first. Memory only, never written to the saved settings.
                if (i.hasExtra("wavy_style")) com.wavy.music.wavy.CiOpen.style = i.getStringExtra("wavy_style").orEmpty().ifBlank { null }
                // CI only: a title override, so the pre-flight can photograph a title that really overflows the row.
                // Every demo_page sets it, so a page without the extra clears the one before it and it cannot
                // leak into the next capture. Gated by the same wavy_ci_demo switch as every other demo route.
                com.wavy.music.wavy.CiOpen.title = i.getStringExtra("wavy_title")?.takeIf { it.isNotBlank() }
                com.wavy.music.wavy.CiOpen.tick.intValue++
            }
            // CI only: open the Identifying Songs page so its result card can be photographed in portrait. The card
            // itself only draws a sample match when the harness has set the global "wavy_ci_card" to 1, because the
            // emulator has no microphone and a real match can never happen there.
            if (route == "demo_card" && android.provider.Settings.Global.getString(contentResolver, "wavy_ci_demo") == "1") {
                com.wavy.music.wavy.FindPage.open = true
                android.util.Log.i("WavySet", "ci result card opened, sample=" + android.provider.Settings.Global.getString(contentResolver, "wavy_ci_card"))
            }
            // CI only: measure what analysing a long track costs the heap
            if (route == "demo_mix" && android.provider.Settings.Global.getString(contentResolver, "wavy_ci_demo") == "1") {
                com.wavy.music.wavy.MixProbe.run(this)
            }
            // CI only: open the set screen for its screenshots
            if (route == "set" && android.provider.Settings.Global.getString(contentResolver, "wavy_ci_demo") == "1") {
                com.wavy.music.wavy.SetPlan.forceOpen = true; com.wavy.music.wavy.CiRoute.pending = "set"
            }
            // CI only: open the crowd-size step for its screenshots
            if (route == "crowdpick" && android.provider.Settings.Global.getString(contentResolver, "wavy_ci_demo") == "1") {
                com.wavy.music.wavy.CrowdPick.forceOpen = true; com.wavy.music.wavy.CiRoute.pending = "crowdpick"
            }
            // CI only: open the night-stage step for its screenshots
            if (route == "nightpick" && android.provider.Settings.Global.getString(contentResolver, "wavy_ci_demo") == "1") {
                com.wavy.music.wavy.NightPick.forceOpen = true; com.wavy.music.wavy.CiRoute.pending = "nightpick"
            }
            // CI only: open the kind step for its screenshots
            if (route == "kindpick" && android.provider.Settings.Global.getString(contentResolver, "wavy_ci_demo") == "1") {
                com.wavy.music.wavy.KindPick.forceOpen = true; com.wavy.music.wavy.CiRoute.pending = "kindpick"
            }
            // CI only: open the language step for its screenshots
            if (route == "langpick" && android.provider.Settings.Global.getString(contentResolver, "wavy_ci_demo") == "1") {
                com.wavy.music.wavy.LangPick.forceOpen = true; com.wavy.music.wavy.CiRoute.pending = "langpick"
            }
            // CI only: open the one-time what-is-Wavy-for screen for its screenshots
            if (route == "usecase" && android.provider.Settings.Global.getString(contentResolver, "wavy_ci_demo") == "1") {
                com.wavy.music.wavy.UseCase.forceOpen = true; com.wavy.music.wavy.CiRoute.pending = "usecase"
            }
            // CI only: recognise a file pushed over adb through the same screen the microphone feeds (the emulator has no mic)
            if (route == "demo_identify" && android.provider.Settings.Global.getString(contentResolver, "wavy_ci_demo") == "1") {
                // the route does the whole recognition itself and hands the answer to the screen, so nothing depends
                // on the order the screen and this intent happen to run in
                val path = i.getStringExtra("wavy_id_file") ?: "/sdcard/wavy_id.wav"
                val f = java.io.File(path)
                android.util.Log.i("WavyFind", "ci file queued: " + path + " exists=" + f.exists() + " bytes=" + f.length())
                com.wavy.music.wavy.FindPage.open = true
                lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    val m = try { com.wavy.music.wavy.FindSong.identifyFile(f) { } } catch (e: Exception) {
                        android.util.Log.i("WavyFind", "ci identify failed: " + (e.message ?: "?")); null
                    }
                    android.util.Log.i("WavyFind", "ci result=" + (m?.let { it.title + " | " + it.artist } ?: "none"))
                    com.wavy.music.wavy.FindSong.ciResult = m
                    com.wavy.music.wavy.FindSong.ciTick++
                }
            }
            // CI demo sign-in: only when nobody is signed in, with the demo account's own credentials passed in the intent
            if (route == "demo_login" && !Api.signedIn && android.provider.Settings.Global.getString(contentResolver, "wavy_ci_demo") == "1") {   // only honoured when the CI emulator set this system flag over adb; no app or user on a real phone can set it
                val em = i.getStringExtra("demo_email").orEmpty(); val pw = i.getStringExtra("demo_pass").orEmpty()
                if (em.isNotBlank() && pw.isNotBlank()) { DemoLogin.pending.set(em to pw); DemoLogin.tick.intValue++ }
            }
            i.removeExtra("wavy_widget_route")
        }
        val d = i?.data ?: return
        // A YouTube playlist link (youtube.com/playlist?list=...): open the playlist page in Wavy.
        if (d.scheme == "https" && (d.host ?: "").endsWith("youtube.com") && (d.path ?: "").startsWith("/playlist")) {
            d.getQueryParameter("list")?.takeIf { it.isNotBlank() }?.let { YtLink.open.value = it.removePrefix("VL") }
            i.data = null
            return
        }
        // A Wavy party invite link: com.wavy.app://party?code=ABCD. It only opens the Party page with the code typed in; the user still taps Join.
        if (d.scheme == "com.wavy.app" && d.host == "party") {
            val c = (d.getQueryParameter("code") ?: d.lastPathSegment ?: "").uppercase().filter { it.isLetterOrDigit() }.take(12)
            if (c.length >= 4) { PartyLink.code.value = c; WidgetRoute.value.value = "party" }
            i.data = null
            return
        }
        if (d.scheme != "com.wavy.app" || (d.host != "login" && d.host != "reset")) return
        // Only accept a link this phone asked for (Google tap or reset request in the last 2 hours), so a crafted link cannot sign the user into someone else's account.
        val asked = S.s("pend_" + d.host, "0").toLongOrNull() ?: 0L
        if (System.currentTimeMillis() - asked > 2 * 3600_000L) { i.data = null; return }
        val raw = d.encodedFragment ?: d.encodedQuery ?: ""
        i.data = null   // handled once: a rotate or re-create must not replay the link
        val m = raw.split("&").filter { it.contains("=") }.associate { it.substringBefore("=") to (try { java.net.URLDecoder.decode(it.substringAfter("="), "UTF-8") } catch (e: Exception) { "" }) }
        val host = d.host ?: return
        val bad = if (host == "reset") "This reset link is not valid or has expired." else (m["error_description"] ?: "Sign-in did not finish.")
        fun out(t: Triple<String, String, String?>) { if (host == "reset") ResetAuth.link.value = t else GoogleAuth.result.value = t }
        // Tokens placed straight in a link are refused: only a one-time code that matches this phone's secret is accepted.
        val code = m["code"]
        if (code.isNullOrEmpty()) { out(Triple("", "", bad)); return }
        kotlinx.coroutines.MainScope().launch {
            try { val (a, r) = Api.exchangeCode(host, code); out(Triple(a, r, null)) } catch (e: Exception) { out(Triple("", "", bad)) }
        }
    }

    override fun onStart() {
        super.onStart()
        // back on screen: the release planned when the app went away is off
        releaseJob?.cancel(); releaseJob = null
        val askedPrefs = getSharedPreferences("wavy_flags", MODE_PRIVATE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !askedPrefs.getBoolean("asked_notif", false) &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) { askedPrefs.edit().putBoolean("asked_notif", true).apply(); ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1000) }
        // The service is only bound here. It used to be started as a foreground service on every visit, which put a
        // permanent notification in the shade and a process in the background with nothing playing (Ayush, 14 Dec).
        if (!bound) { bindService(Intent(this, MusicService::class.java), sc, BIND_AUTO_CREATE); bound = true }
    }

    override fun onStop() {
        super.onStop()
        // Nothing is playing: after the same grace the service uses, let go of it too, so the app is not left running
        // in the background. While music plays the binding stays, so playback in the background keeps working.
        val playing = try { pc?.player?.isPlaying == true } catch (e: Exception) { false }
        if (!playing) releaseJob = lifecycleScope.launch {
            kotlinx.coroutines.delay(RELEASE_AFTER_MS)
            val stillPlaying = try { pc?.player?.isPlaying == true } catch (e: Exception) { false }
            if (!stillPlaying) releaseService()
        }
    }

    /** Drop the binding and the player connection: with nothing playing there is nothing left for this process to hold. */
    private fun releaseService() {
        if (bound) { try { unbindService(sc) } catch (e: Exception) { }; bound = false }
        try { connection?.dispose() } catch (e: Exception) { }
        connection = null
        pc = null
        android.util.Log.i("WavyIdle", "released the playback service with nothing playing")
    }

    override fun onDestroy() {
        releaseJob?.cancel()
        if (bound) { try { unbindService(sc) } catch (e: Exception) { }; bound = false }
        connection?.dispose()
        super.onDestroy()
    }
}

object PartyLink { val code = androidx.compose.runtime.mutableStateOf<String?>(null) }
object WidgetRoute { val value = androidx.compose.runtime.mutableStateOf<String?>(null) }
