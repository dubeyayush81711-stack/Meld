// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.PresetReverb
import android.media.audiofx.Virtualizer
import android.media.audiofx.Visualizer
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.MutableState as _MS
import androidx.media3.common.Player
import com.wavy.music.playback.PlayerConnection
import kotlin.math.sqrt

/** Reduce effects: no blur, no drifting backdrop, no moving wave. On by default for a smooth feel. */
object Reduce {
    var on by mutableStateOf(false)
    val state: MutableState<Boolean> = object : MutableState<Boolean> {
        override var value: Boolean get() = on; set(v) { on = v; S.put("reduce_fx", v); S.put("reduce_fx_user", true) }
        override fun component1() = value
        override fun component2(): (Boolean) -> Unit = { value = it }
    }
}

/** Glass blur: on = real blur behind the navigation bar and the mini player, off = the same glass without blur (frosted), lighter on a slow phone. */
object GlassBlur {
    var full by mutableStateOf(S.b("glass_blur", false))
    /** Battery saver (Settings > Advanced): pauses blur and lens effects until it is turned off. */
    var saver by mutableStateOf(S.b("battery_saver", false))
    /** Blur actually showing: the person's choice, minus the battery saver pause. */
    val active: Boolean get() = full && !saver
    val saverState: MutableState<Boolean> = object : MutableState<Boolean> {
        override var value: Boolean get() = saver; set(v) { saver = v; S.put("battery_saver", v) }
        override fun component1() = value
        override fun component2(): (Boolean) -> Unit = { value = it }
    }
    val state: MutableState<Boolean> = object : MutableState<Boolean> {
        override var value: Boolean get() = full; set(v) { full = v; S.put("glass_blur", v) }
        override fun component1() = value
        override fun component2(): (Boolean) -> Unit = { value = it }
    }
}

/** The application context, set once at startup, so a failure deep in playback can report itself without a Context. */
object AppCtx {
    @Volatile var ctx: android.content.Context? = null
}

/** Simple persisted settings. Keys are plain strings. */
object S {
    private var sp: android.content.SharedPreferences? = null
    fun init(ctx: Context) { AppCtx.ctx = ctx.applicationContext; SettingsSync.init(ctx); if (sp == null) { sp = ctx.applicationContext.getSharedPreferences("wavy_settings", Context.MODE_PRIVATE); if (!sp!!.getBoolean("fx_v110", false)) sp!!.edit().putBoolean("reduce_fx", true).putBoolean("fx_v110", true).apply(); if (!sp!!.getBoolean("fx_v151", false)) sp!!.edit().putBoolean("reduce_fx", false).putBoolean("fx_v151", true).apply(); PerfProfile.detect(ctx); if (!sp!!.getBoolean("se_v2", false)) sp!!.edit().putBoolean("send_errors", true).putBoolean("se_v2", true).apply(); if (!sp!!.getBoolean("np_v1", false)) sp!!.edit().putBoolean("newpipe_backup", true).putBoolean("np_v1", true).apply(); Reduce.on = if (sp!!.getBoolean("reduce_fx_user", false)) sp!!.getBoolean("reduce_fx", false) else PerfProfile.lite; SettingsNew.warm() } }
    fun allSettings(): Map<String, Any> = sp?.all?.filterValues { it != null }?.mapValues { it.value as Any } ?: emptyMap()
    fun removeSettings(match: (String) -> Boolean) { val e = sp?.edit() ?: return; sp?.all?.keys?.filter(match)?.forEach { e.remove(it) }; e.apply() }
    fun putAllRaw(m: Map<String, Any>) { val e = sp?.edit() ?: return; m.forEach { (k, v) -> when (v) { is Boolean -> e.putBoolean(k, v); is Float -> e.putFloat(k, v); is Number -> e.putFloat(k, v.toFloat()); is String -> e.putString(k, v) } }; e.apply() }
    /** Re-reads the settings that live in memory (after an account change). */
    fun reloadStates() {
        GlassBlur.full = b("glass_blur", false)
        Reduce.on = if (b("reduce_fx_user", false)) b("reduce_fx", false) else PerfProfile.lite
        Theming.reload(); LensBudget.allowed = true; WavyFx.refresh()
        SettingsNew.reload()
    }
    fun clearPrefix(vararg p: String) { val e = sp?.edit() ?: return; sp?.all?.keys?.filter { k -> p.any { k.startsWith(it) } }?.forEach { e.remove(it) }; e.apply() }
    fun keysWithPrefix(p: String): List<String> = sp?.all?.keys?.filter { it.startsWith(p) } ?: emptyList()
    fun b(k: String, d: Boolean = false) = sp?.getBoolean(k, d) ?: d
    fun f(k: String, d: Float = 0f) = sp?.getFloat(k, d) ?: d
    fun s(k: String, d: String = "") = sp?.getString(k, d) ?: d
    fun put(k: String, v: Any) { val e = sp?.edit() ?: return; when (v) { is Boolean -> e.putBoolean(k, v); is Float -> e.putFloat(k, v); is String -> e.putString(k, v) }; e.apply(); SettingsSync.changed(k); if (QUIET.none { k.startsWith(it) }) WavyFx.refresh() }
    // data caches and UI-only prefs: writing them must not reconfigure the audio chain (that was a source of stutter, and it ran on whatever thread saved)
    private val QUIET = listOf("hook_start_", "dc_", "saved_playlists_", "pend_", "played_hist", "recent_tracks_", "feed_cache_", "home_feed_cache_", "taste_v1", "liked_", "hide_", "queue_locked", "home_hero_on", "home_grid_on", "feed_langs", "fname_", "fthumb_", "follow_", "followmeta_", "fame_cache", "my_langs_", "mood_", "home_look", "lyric_style", "reel_vq", "party_theme_", "party_bgmode_", "ab_lang", "ui_font", "theme", "sec_", "de_")
}

@Composable
fun boolPref(key: String, def: Boolean = false): MutableState<Boolean> {
    val st = remember(key) { mutableStateOf(S.b(key, def)) }
    return remember(key) { object : MutableState<Boolean> {
        override var value: Boolean get() = st.value; set(v) { st.value = v; S.put(key, v) }
        override fun component1() = value
        override fun component2(): (Boolean) -> Unit = { value = it }
    } }
}

@Composable
fun floatPref(key: String, def: Float = 0f): MutableState<Float> {
    val st = remember(key) { mutableStateOf(S.f(key, def)) }
    return remember(key) { object : MutableState<Float> {
        override var value: Float get() = st.value; set(v) { st.value = v; S.put(key, v) }
        override fun component1() = value
        override fun component2(): (Float) -> Unit = { value = it }
    } }
}

/** Audio effects, beat effects and smart controls. Everything is best effort: a device without an effect simply skips it. */
@kotlin.OptIn(androidx.media3.common.util.UnstableApi::class)
object WavyFx {
    private var ctx: Context? = null
    private var pc: PlayerConnection? = null
    private var session = 0
    private var eq: Equalizer? = null; private var bass: BassBoost? = null; private var virt: Virtualizer? = null
    private var rev: PresetReverb? = null; private var loud: LoudnessEnhancer? = null; private var vis: Visualizer? = null
    private var sensors: SensorManager? = null
    private var lastBeat = 0L; private var avg = 0f
    private val shakeDetector = DoubleShakeDetector()
    val beat = mutableStateOf(0L)
    val level = mutableStateOf(FloatArray(24))
    var torchOn = false
    private var devReg = false

    fun attach(c: Context, p: PlayerConnection) {
        S.init(c); ctx = c.applicationContext
        if (pc === p) return
        pc = p
        p.player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) { rebuild() }
            override fun onIsPlayingChanged(isPlaying: Boolean) { if (isPlaying) refresh() }
            override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && S.b("stop_after_song")) { pc?.player?.pause(); S.put("stop_after_song", false) }
            }
        })
        if (!devReg) { devReg = true
        val am = ctx!!.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.registerAudioDeviceCallback(object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) {
                if (S.b("auto_resume", true) && added.any { it.isSink && (it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET || it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) } && S.b("paused_by_unplug"))
                    { S.put("paused_by_unplug", false); pc?.player?.play() }
                updateDevice(); refresh()
            }
            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) { if (pc?.player?.isPlaying == true) S.put("paused_by_unplug", true); updateDevice(); refresh() }
        }, null)
        try {
            ctx!!.registerReceiver(object : android.content.BroadcastReceiver() {
                override fun onReceive(c: Context?, i: android.content.Intent?) { updateDevice(); refresh() }
            }, android.content.IntentFilter().apply {
                addAction(android.bluetooth.BluetoothDevice.ACTION_ACL_CONNECTED); addAction(android.bluetooth.BluetoothDevice.ACTION_ACL_DISCONNECTED)
                addAction(android.bluetooth.BluetoothAdapter.ACTION_STATE_CHANGED); addAction(android.media.AudioManager.ACTION_HEADSET_PLUG) })
        } catch (e: Exception) { }
        }
        updateDevice()
        rebuild()
    }

    /** Device kind now in use: earbuds, bt_speaker, dj, wired, phone, car */
    /** Live output device (kind, name); updated by audio-device and Bluetooth connection events, so the UI reacts at once. */
    val device = mutableStateOf("phone" to "Phone speaker")
    fun updateDevice() { val d = currentDevice(); if (device.value != d) device.value = d; if (d.first == "earbuds" && d.second == "Bluetooth headphones") resolveBtNameAsync(d.first) }

    /** The address lookup can come back empty on some phones; the A2DP profile proxy still knows the connected earphones' name. */
    private fun resolveBtNameAsync(kind: String) {
        val c = ctx ?: return
        if (android.os.Build.VERSION.SDK_INT >= 31 && c.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) != android.content.pm.PackageManager.PERMISSION_GRANTED) return
        Thread {
            try {
                val ad = (c.getSystemService(Context.BLUETOOTH_SERVICE) as? android.bluetooth.BluetoothManager)?.adapter ?: return@Thread
                val latch = java.util.concurrent.CountDownLatch(1)
                ad.getProfileProxy(c, object : android.bluetooth.BluetoothProfile.ServiceListener {
                    override fun onServiceConnected(p: Int, proxy: android.bluetooth.BluetoothProfile) {
                        try {
                            if (p == android.bluetooth.BluetoothProfile.A2DP) {
                                val n = (proxy as? android.bluetooth.BluetoothA2dp)?.connectedDevices?.firstOrNull()?.name
                                if (!n.isNullOrBlank() && device.value.first == kind) device.value = kind to n
                            }
                        } catch (e: Exception) { }
                        try { ad.closeProfileProxy(p, proxy) } catch (e: Exception) { }
                        latch.countDown()
                    }
                    override fun onServiceDisconnected(p: Int) { latch.countDown() }
                }, android.bluetooth.BluetoothProfile.A2DP)
                latch.await(2, java.util.concurrent.TimeUnit.SECONDS)
            } catch (e: Exception) { }
        }.start()
    }

    /** The connected headphone's own name. productName can be the phone's name on some devices, so the name comes from the device address. */
    private fun btName(info: AudioDeviceInfo): String {
        val c = ctx ?: return "Bluetooth headphones"
        val phone = listOf(android.os.Build.MODEL, android.os.Build.DEVICE)
        var local: String? = null
        val canRead = android.os.Build.VERSION.SDK_INT < 31 || c.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) == android.content.pm.PackageManager.PERMISSION_GRANTED
        try {
            if (canRead) {
                val ad = (c.getSystemService(Context.BLUETOOTH_SERVICE) as? android.bluetooth.BluetoothManager)?.adapter
                local = ad?.name
                val addr = if (android.os.Build.VERSION.SDK_INT >= 28) info.address else ""
                if (ad != null && !addr.isNullOrBlank() && android.bluetooth.BluetoothAdapter.checkBluetoothAddress(addr)) {
                    val n = ad.getRemoteDevice(addr).name
                    if (!n.isNullOrBlank()) return n
                }
            }
        } catch (e: Exception) { }
        val n = info.productName?.toString().orEmpty()
        if (n.isBlank() || n.equals("Bluetooth", true) || n.equals(local, true) || phone.any { it.equals(n, true) }) return "Bluetooth headphones"
        return n
    }

    fun headphones(): Boolean = currentDevice().first.let { it == "earbuds" || it == "wired" }

    fun currentDevice(): Pair<String, String> {
        val am = ctx?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return "phone" to "Phone speaker"
        val outs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        outs.firstOrNull { it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET }?.let { return "wired" to (it.productName?.toString()?.takeIf { n -> n.isNotBlank() && !n.equals(android.os.Build.MODEL, true) } ?: "Wired headphones") }
        outs.firstOrNull { it.type == AudioDeviceInfo.TYPE_USB_HEADSET || it.type == AudioDeviceInfo.TYPE_LINE_ANALOG }?.let { return "wired" to (it.productName?.toString()?.takeIf { n -> n.isNotBlank() && !n.equals(android.os.Build.MODEL, true) } ?: "Wired / AUX") }
        outs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || it.type == AudioDeviceInfo.TYPE_HEARING_AID ||
            (android.os.Build.VERSION.SDK_INT >= 31 && (it.type == AudioDeviceInfo.TYPE_BLE_HEADSET || it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER || it.type == AudioDeviceInfo.TYPE_BLE_BROADCAST)) }
            ?.let { return "earbuds" to btName(it) }
        return "phone" to "Phone speaker"
    }

    val eqE get() = eq
    val bassE get() = bass
    val virtE get() = virt
    val loudE get() = loud
    /** Other screens reuse these instances: a second instance of the same effect on one session takes control away from the first. */
    fun ensure() { if (eq == null && pc != null) rebuild() }

    private fun rebuild() {
        val p = pc ?: return
        val id = try { p.player.audioSessionId } catch (e: Exception) { 0 }
        if (id <= 0) return
        release(); session = id
        try { bass = BassBoost(0, id) } catch (e: Exception) { }
        try { virt = Virtualizer(0, id) } catch (e: Exception) { }
        try { rev = PresetReverb(0, id) } catch (e: Exception) { }
        try { loud = LoudnessEnhancer(id) } catch (e: Exception) { }
        refresh()
    }

    private fun release() {
        listOf<android.media.audiofx.AudioEffect?>(eq, bass, virt, rev, loud).forEach { try { it?.release() } catch (e: Exception) { } }
        stopVis(); eq = null; bass = null; virt = null; rev = null; loud = null
    }

    fun refresh() {
        val c = ctx ?: return
        val p = pc ?: return
        try { val sp = S.f("speed", 1f).coerceIn(0.5f, 2f); val pitch = Math.pow(2.0, ((S.f("pitch_st", 0.5f) - 0.5f) * 12f).toDouble()).toFloat(); p.player.setPlaybackParameters(androidx.media3.common.PlaybackParameters(sp, pitch)) } catch (e: Exception) { }
        try { p.player.setHandleAudioBecomingNoisy(S.b("pause_unplug", true)) } catch (e: Exception) { }
        val (kind, _) = currentDevice()
        val auto = S.b("auto_switch", false)   // off unless the person turned profiles on: a stored per-device profile must never change the sound by itself
        // profile values (per device kind), editable in Sound profiles
        fun prof(name: String, def: Float) = if (auto) S.f("prof_${kind}_$name", def) else def
        // Original audio: the song is played exactly as the stream gives it, no effect and no gain touch (Ayush, Dec 11)
        val original = S.b("fx_original", true)
        val dBass = 0f
        val dSpace = 0f
        val dLoud = 0f
        var bassV = prof("bass", dBass); var spaceV = prof("space", dSpace); var loudV = prof("loud", dLoud)
        if (original) { bassV = 0f; spaceV = 0f; loudV = 0f }
        if (!original && S.b("fx_bass_boost")) bassV = maxOf(bassV, S.f("fx_bass_level", 0.6f))
        if (!original && S.b("fx_knobs")) bassV = maxOf(bassV, S.f("bassknob", 0.3f))
        if (!original && S.b("fx_surround")) spaceV = maxOf(spaceV, S.f("fx_surround_level", 0.65f))
        if (!original && S.b("fx_loudness")) loudV = maxOf(loudV, S.f("fx_loudness_level", 0.45f))
        if (!original && S.b("fx_enhance")) loudV = maxOf(loudV, 0.2f)
        loudV = loudV.coerceIn(0f, 1f)
        if (kind != "earbuds" && kind != "wired" && !S.b("fx_surround")) spaceV = 0f   // 3D audio only with earphones; Surround sound works on any output
        if (S.b("gym_mode")) bassV = 0.85f
        if (pocket) { bassV = maxOf(bassV, 0.6f) }
        run {
            val hp = kind == "earbuds" || kind == "wired"
            WavySpatial.night = !original && S.b("fx_night")
            WavySpatial.gain = if (original) 1f else 1f + S.f("vol_boost", 0f).coerceIn(0f, 1f)
            // the peak line on his phone could not say which stage pushed it to full scale; this is where it is decided
            GainLedger.set("spatial", WavySpatial.gain)
            GainLedger.set("loudAmt", loudV)
            GainLedger.set("bassAmt", bassV)
            WavySpatial.rotationHz = 0.05f + 0.35f * S.f("fx_8d_speed", 0.3f)
            WavySpatial.amount3d = S.f("fx_spatial_amt", 0.5f); WavySpatial.depth8d = S.f("fx_8d_depth", 0.8f)
            WavySpatial.mode = if (original) 0 else if (S.b("fx_8d")) 2 else if (S.b("fx_spatial")) 1 else 0
            WavySpatial.dir = if (S.s("fx_8d_dir", "lr") == "rl") -1f else 1f
            WavySpatial.echo = !original && S.b("fx_echo"); WavySpatial.echoMs = S.f("fx_echo_ms", 400f); WavySpatial.echoFb = S.f("fx_echo_fb", 0.45f); WavySpatial.echoMix = S.f("fx_echo_mix", 0.3f)
        }
        try { bass?.let { it.setStrength((bassV * 1000).toInt().toShort()); it.enabled = bassV > 0.01f } } catch (e: Exception) { }
        try { virt?.let {
            if (it.strengthSupported) it.setStrength((spaceV * 1000).toInt().toShort())
            if (android.os.Build.VERSION.SDK_INT >= 28 && spaceV > 0.01f) { try {
                val mode = Virtualizer.VIRTUALIZATION_MODE_BINAURAL
                if (it.canVirtualize(android.media.AudioFormat.CHANNEL_OUT_STEREO, mode)) it.forceVirtualizationMode(mode)
            } catch (e: Exception) { } }
            it.enabled = spaceV > 0.01f } } catch (e: Exception) { }
        try { loud?.let { it.setTargetGain(((loudV + (if (pocket && !S.b("fx_night")) 0.2f else 0f) + (if (S.b("gym_mode")) 0.5f else 0f)) * 1000).toInt() ); it.enabled = it.targetGain > 0 } } catch (e: Exception) { }
        try {
            rev?.let { val on = S.b("fx_reverb"); it.preset = if (on) when (S.s("fx_rev_preset", "hall")) { "room" -> PresetReverb.PRESET_MEDIUMROOM; "plate" -> PresetReverb.PRESET_PLATE; else -> PresetReverb.PRESET_LARGEHALL } else PresetReverb.PRESET_NONE; it.enabled = on }
        } catch (e: Exception) { }
        try {
            eq?.let { e ->
                val n = e.numberOfBands.toInt(); val r = e.bandLevelRange; val lo = r[0]; val hi = r[1]
                val gains = eqBandGains01(n)
                var nonFlat = false
                for (i in 0 until n) {
                    if (kotlin.math.abs(gains[i] - 0.5f) > 0.005f) nonFlat = true
                    e.setBandLevel(i.toShort(), (lo + (hi - lo) * gains[i]).toInt().toShort())
                }
                // one equaliser only: when the parametric processors are carrying the curve (or a measured headphone
                // profile is on), the system effect stays off, otherwise both would shape the same audio twice.
                val parametricCarries = eqProcs.isNotEmpty() && ctx?.getSharedPreferences("nanosonic_eq_profiles", Context.MODE_PRIVATE)?.getString("active_profile_id", null) == null
                e.enabled = nonFlat && S.b("fx_eq_on", false) && !parametricCarries
            }
        } catch (e: Exception) { }
        // the same curve through Wavy's in-player engine, so the equaliser is audible on every device
        try {
            // a measured headphone profile (Find your headphones) wins over the manual sliders
            // nothing shapes the sound until the equaliser is switched on, not even a saved headphone profile (Ayush, Dec 11)
            val eqOn = S.b("fx_eq_on", false)
            val autoEqActive = eqOn && ctx?.getSharedPreferences("nanosonic_eq_profiles", Context.MODE_PRIVATE)?.getString("active_profile_id", null) != null
            if (eqProcs.isNotEmpty() && !eqOn) eqProcs.forEach { it.disable() }
            if (eqProcs.isNotEmpty() && !autoEqActive && eqOn) {
                // DJ low/mid/high knobs win over the manual sliders while any of them is off centre
                val djDb = doubleArrayOf((S.f("dj_eq_low", 0.5f) - 0.5f) * 24.0, (S.f("dj_eq_mid", 0.5f) - 0.5f) * 24.0, (S.f("dj_eq_high", 0.5f) - 0.5f) * 24.0)
                if (djDb.any { kotlin.math.abs(it) > 0.3 }) {
                    val peak = djDb.max()
                    val prof = com.wavy.music.eq.data.ParametricEQ(if (peak > 0) -minOf(peak, 6.0) else 0.0, listOf(
                        com.wavy.music.eq.data.ParametricEQBand(200.0, djDb[0], 0.9, com.wavy.music.eq.data.FilterType.LSC),
                        com.wavy.music.eq.data.ParametricEQBand(1000.0, djDb[1], 0.8, com.wavy.music.eq.data.FilterType.PK),
                        com.wavy.music.eq.data.ParametricEQBand(5000.0, djDb[2], 0.9, com.wavy.music.eq.data.FilterType.HSC)))
                    eqProcs.forEach { it.applyProfile(prof) }
                } else run {
                val freqs = eqFreqs(); val n = freqs.size
                if (n > 0) {
                    val gains = eqBandGains01(n)
                    val db = DoubleArray(n) { ((gains[it] - 0.5f) * 30.0) }
                    val on = db.any { kotlin.math.abs(it) > 0.2 } && S.b("fx_eq_on", false)
                    if (on) {
                        val peak = db.max()
                        // preamp never takes away more than 6 dB: a boost should not make the whole song quieter
                        val prof = com.wavy.music.eq.data.ParametricEQ(if (peak > 0) -minOf(peak, 6.0) else 0.0, (0 until n).take(20).map { com.wavy.music.eq.data.ParametricEQBand(freqs[it], db[it], 1.0, com.wavy.music.eq.data.FilterType.PK, true) })
                        eqProcs.forEach { it.applyProfile(prof) }
                    } else eqProcs.forEach { it.disable() }
                }
                }
            }
        } catch (e: Exception) { }
        setupVis(); setupSensors(c)
        try { if (!S.b("fx_flash") && torchOn) torch(false) } catch (e: Exception) { }
    }

    /** The phone's own EQ engine when it has one, else Wavy's in-app engine's 10 bands (the sliders always have something to drive). */
    fun eqBands(): List<Pair<Int, String>> {
        val e = eq
        if (e != null) return (0 until e.numberOfBands.toInt()).map { i -> val hz = e.getCenterFreq(i.toShort()) / 1000; i to (if (hz >= 1000) "${hz / 1000}k" else "$hz") }
        return STANDARD_BANDS_HZ.mapIndexed { i, hz -> i to (if (hz >= 1000) "${hz / 1000}k" else "$hz") }
    }
    /** actual centre frequency (Hz) per slider band, from the device engine or the standard set */
    private fun eqFreqs(): DoubleArray {
        val e = eq
        if (e != null) return DoubleArray(e.numberOfBands.toInt()) { e.getCenterFreq(it.toShort()) / 1000.0 }
        return STANDARD_BANDS_HZ.map { it.toDouble() }.toDoubleArray()
    }
    private val STANDARD_BANDS_HZ = listOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)

    // Wavy's own EQ in the audio path itself (biquad filters inside the player): the device EQ is missing or ignored on many phones, this one always sounds.
    private val eqProcs = java.util.concurrent.CopyOnWriteArrayList<com.wavy.music.eq.audio.CustomEqualizerAudioProcessor>()
    fun registerEqProcessor(p: com.wavy.music.eq.audio.CustomEqualizerAudioProcessor) { eqProcs.addIfAbsent(p); refresh() }
    fun unregisterEqProcessor(p: com.wavy.music.eq.audio.CustomEqualizerAudioProcessor) { eqProcs.remove(p) }

    // DJ filter-sweep knob (Settings > DJ), driven live
    private val djProcs = java.util.concurrent.CopyOnWriteArrayList<DjFilterAudioProcessor>()
    fun registerDjProcessor(p: DjFilterAudioProcessor) { djProcs.addIfAbsent(p); p.cutoffHz = djCutoff }
    fun unregisterDjProcessor(p: DjFilterAudioProcessor) { djProcs.remove(p) }
    @Volatile private var djCutoff = 0f
    fun setDjCutoff(hz: Float) { djCutoff = hz; djProcs.forEach { it.cutoffHz = hz } }

    /** one shared computation of the per-band gain (0..1, 0.5 flat) incl. the treble knob / voice / enhance adjustments */
    private fun eqBandGains01(n: Int): FloatArray {
        val treble = if (S.b("fx_knobs")) S.f("treble", 0.5f) else 0.5f
        val out = FloatArray(n)
        for (i in 0 until n) {
            var g = S.f("eq_$i", 0.5f)
            if (S.b("fx_knobs") && i >= n / 2) g += (treble - 0.5f)
            if (S.b("fx_voice") && i in (n / 3)..(2 * n / 3)) g += 0.15f
            if (S.b("fx_enhance") && i > n / 2) g += 0.12f
            if (S.b("fx_enhance") && i <= n / 5) g -= 0.05f
            out[i] = g.coerceIn(0f, 1f)
        }
        return out
    }

    // ---- beat effects and visualizer ----
    private fun wantVis() = S.b("fx_flash") || S.b("fx_vibrate") || S.b("fx_strobe") || S.b("fx_visualizer", true)
    private fun stopVis() { try { vis?.enabled = false; vis?.release() } catch (e: Exception) { }; vis = null }
    private fun setupVis() {
        val c = ctx ?: return
        if (!wantVis()) { stopVis(); return }
        if (c.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) return
        if (vis != null || session <= 0) return
        try {
            val v = Visualizer(session); v.captureSize = Visualizer.getCaptureSizeRange()[1].coerceAtMost(1024)
            v.setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
                override fun onWaveFormDataCapture(vz: Visualizer?, w: ByteArray?, r: Int) {}
                override fun onFftDataCapture(vz: Visualizer?, fft: ByteArray?, r: Int) { fft?.let { onFft(it) } }
            }, Visualizer.getMaxCaptureRate() / 2, false, true)
            v.enabled = true; vis = v
        } catch (e: Exception) { vis = null }
    }

    private fun onFft(f: ByteArray) {
        val bands = 24; val out = FloatArray(bands); val n = f.size / 2
        for (b in 0 until bands) {
            val s = (n * (b / bands.toFloat()) * (b / bands.toFloat())).toInt().coerceAtLeast(1); val e = (n * ((b + 1) / bands.toFloat()) * ((b + 1) / bands.toFloat())).toInt().coerceAtLeast(s + 1).coerceAtMost(n - 1)
            var m = 0f; for (k in s..e) { val re = f[2 * k].toFloat(); val im = f[2 * k + 1].toFloat(); m += sqrt(re * re + im * im) }
            out[b] = (m / (e - s + 1) / 90f).coerceIn(0f, 1f)
        }
        level.value = out
        val bassE = (out[0] + out[1] + out[2]) / 3f
        avg = avg * 0.92f + bassE * 0.08f
        val now = System.currentTimeMillis()
        if (bassE > avg * 1.35f + 0.08f && now - lastBeat > 220) {
            lastBeat = now; beat.value = now
            if (S.b("fx_vibrate")) vibrate()
            if (S.b("fx_flash")) { torch(true); android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ torch(false) }, 90) }
        }
    }

    private fun vibrate() {
        try {
            val v = ctx?.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
            if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(40, VibrationEffect.DEFAULT_AMPLITUDE)) else @Suppress("DEPRECATION") v.vibrate(40)
        } catch (e: Exception) { }
    }

    private var flashId: String? = null
    private fun torch(on: Boolean) {
        try {
            val cm = ctx?.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return
            // The flash camera id is looked up once, not on every beat.
            val id = flashId ?: cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }?.also { flashId = it } ?: return
            cm.setTorchMode(id, on); torchOn = on
        } catch (e: Exception) { }
    }

    // ---- sensors: pocket mode and shake to skip ----
    private var pocket = false
    private var sensorsOn = false
    private val sl = object : SensorEventListener {
        override fun onAccuracyChanged(s: Sensor?, a: Int) {}
        override fun onSensorChanged(e: SensorEvent) {
            if (e.sensor.type == Sensor.TYPE_PROXIMITY) {
                val near = e.values[0] < (e.sensor.maximumRange.coerceAtMost(5f)).coerceAtLeast(1f) && e.values[0] < 3f
                if (near != pocket && S.b("pocket", false)) { pocket = near; refresh() }
            } else if (e.sensor.type == Sensor.TYPE_ACCELEROMETER && S.b("shake")) {
                val g = sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2]) / 9.81f
                if (shakeDetector.sample(g, android.os.SystemClock.elapsedRealtime())) pc?.seekToNext()
            }
        }
    }
    private fun setupSensors(c: Context) {
        val want = S.b("pocket", false) || S.b("shake")
        val sm = sensors ?: (c.getSystemService(Context.SENSOR_SERVICE) as SensorManager).also { sensors = it }
        if (want && !sensorsOn) {
            sm.getDefaultSensor(Sensor.TYPE_PROXIMITY)?.let { sm.registerListener(sl, it, SensorManager.SENSOR_DELAY_NORMAL) }
            sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let { sm.registerListener(sl, it, SensorManager.SENSOR_DELAY_GAME) }
            shakeDetector.reset()
            sensorsOn = true
        } else if (!want && sensorsOn) { sm.unregisterListener(sl); sensorsOn = false; pocket = false; shakeDetector.reset() }
    }
}
