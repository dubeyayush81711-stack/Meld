// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Settings belong to the signed-in account. They are saved in the user's own row (row-level security: only that user can read or write it)
 * and the chosen wallpaper in the user's own private storage folder. No tokens, passwords or caches are stored.
 * A copy stays on the phone so the app works offline; it is tagged with the account it belongs to and never shown to a different account.
 */
object SettingsSync {
    fun isSynced(key: String) = SettingsRules.isSynced(key)

    var epoch by mutableIntStateOf(0)
        private set
    @Volatile var applying = false
        private set
    private var appCtx: Context? = null
    private var meta: android.content.SharedPreferences? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private var doneFor = ""

    fun init(ctx: Context) { appCtx = ctx.applicationContext; meta = appCtx!!.getSharedPreferences("wavy_sync", Context.MODE_PRIVATE) }

    private fun owner(): String? = meta?.getString("owner", null)
    private fun snapshot(): JSONObject {
        val o = JSONObject()
        S.allSettings().forEach { (k, v) -> if (isSynced(k)) o.put(k, v) }
        o.put("_wp", appCtx?.let { Wallpaper.has(it) } ?: false)
        o.put("_wpv", meta?.getLong("wpv", 0L) ?: 0L)
        return o
    }

    /** Called by S when any setting is written. */
    fun changed(key: String) {
        if (applying || !isSynced(key) || !Api.signedIn || Api.uid.isEmpty() || owner() != Api.uid) return
        meta?.edit()?.putBoolean("dirty", true)?.apply()
        job?.cancel()
        job = scope.launch { delay(1500); try { push() } catch (_: Exception) { } }
    }

    private suspend fun push() {
        val uid = Api.uid; if (uid.isEmpty() || owner() != uid) return
        Api.post("user_settings", JSONObject().put("user_id", uid).put("data", snapshot()).put("updated_at", java.time.Instant.now().toString()), upsert = true)
        meta?.edit()?.putBoolean("dirty", false)?.apply()
    }

    fun wallpaperChanged(c: Context) {
        meta?.edit()?.putLong("wpv", System.currentTimeMillis())?.putBoolean("dirty", true)?.apply()
        if (!Api.signedIn || owner() != Api.uid) return
        job?.cancel()
        job = scope.launch {
            try {
                val uid = Api.uid
                if (Wallpaper.has(c)) Api.storagePut("user-wallpaper", "$uid/wallpaper.jpg", Wallpaper.bytes(c), "image/jpeg") else Api.storageClear("user-wallpaper", uid)
                push()
            } catch (_: Exception) { }
        }
    }

    /** Called when the signed-in account is known (Home opens). Safe to call again; it runs once per account per app start. */
    suspend fun sync() {
        val c = appCtx ?: return
        val uid = Api.uid; if (!Api.signedIn || uid.isEmpty() || doneFor == uid) return
        val m = meta ?: return
        var reachable = true; var remote: JSONObject? = null
        try {
            val r = Api.get("user_settings?select=data&user_id=eq.$uid") as? JSONArray
            remote = r?.optJSONObject(0)?.optJSONObject("data")
        } catch (e: Exception) { reachable = false }
        val plan = SettingsRules.plan(owner(), uid, reachable, remote != null, m.getBoolean("dirty", false), m.getBoolean("need_pull", false))
        when (plan) {
            SettingsRules.Plan.KEEP_LOCAL -> { m.edit().putString("owner", uid).apply() }
            SettingsRules.Plan.PUSH_LOCAL -> { m.edit().putString("owner", uid).apply(); try { push(); doneFor = uid } catch (_: Exception) { m.edit().putBoolean("dirty", true).apply() }; return }
            SettingsRules.Plan.APPLY_REMOTE -> { m.edit().putString("owner", uid).putBoolean("need_pull", false).apply(); applyRemote(c, remote!!, uid); doneFor = uid; return }
            SettingsRules.Plan.RESET_AND_PUSH_NOTHING -> { m.edit().putString("owner", uid).putBoolean("dirty", false).putBoolean("need_pull", false).apply(); resetLocal(c); doneFor = uid; return }
            SettingsRules.Plan.RESET_THEN_PULL_LATER -> { m.edit().putString("owner", uid).putBoolean("need_pull", true).putBoolean("dirty", false).apply(); resetLocal(c) }
        }
        // offline: try again on the next start
    }

    private suspend fun resetLocal(c: Context) {
        withContext(Dispatchers.Main) {
            applying = true
            try { S.removeSettings { isSynced(it) }; Wallpaper.deleteFile(c); meta?.edit()?.putLong("wpv", 0L)?.apply(); S.reloadStates(); Wallpaper.version++; epoch++ } finally { applying = false }
        }
    }

    private suspend fun applyRemote(c: Context, d: JSONObject, uid: String) {
        val wantWp = d.optBoolean("_wp", false); val wpv = d.optLong("_wpv", 0L)
        var bytes: ByteArray? = null
        if (wantWp && wpv != (meta?.getLong("wpv", -1L) ?: -1L)) bytes = try { Api.storageGet("user-wallpaper", "$uid/wallpaper.jpg") } catch (_: Exception) { null }
        withContext(Dispatchers.Main) {
            applying = true
            try {
                val before = S.allSettings().filter { isSynced(it.key) }.toString()
                val next = HashMap<String, Any>()
                d.keys().forEach { k -> if (isSynced(k)) next[k] = d.get(k).let { v -> if (v is Number && v !is Int) v.toFloat() else v } }
                S.removeSettings { isSynced(it) }
                S.putAllRaw(next)
                if (!wantWp) { Wallpaper.deleteFile(c); meta?.edit()?.putLong("wpv", wpv)?.apply() }
                else if (bytes != null) { Wallpaper.writeBytes(c, bytes); meta?.edit()?.putLong("wpv", wpv)?.apply() }
                S.reloadStates(); Wallpaper.version++
                if (before != S.allSettings().filter { isSynced(it.key) }.toString() || bytes != null) epoch++
            } finally { applying = false }
        }
    }

    fun onSignOut() { doneFor = ""; job?.cancel() }
}

/** Pure rules, kept apart so they run in plain unit tests. */
object SettingsRules {
    enum class Plan { PUSH_LOCAL, APPLY_REMOTE, RESET_AND_PUSH_NOTHING, RESET_THEN_PULL_LATER, KEEP_LOCAL }

    private val exact = setOf(
        "fx_strobe", "ultron_gender", "ultron_style", "speed", "fx_flash", "fx_vibrate", "fx_knobs", "wp_places", "wp_blur", "theme", "ui_font", "home_look",
        "vol_boost", "stop_after_song", "shake", "reel_vq", "pocket", "lyric_style", "gym_mode", "treble", "share_now", "reel_video", "pause_unplug",
        "glass_blur", "reduce_fx", "reduce_fx_user", "fx_voice", "fx_visualizer", "fx_reverb", "fx_bass_boost", "fx_8d_speed", "fx_8d_depth", "fx_spatial_amt", "fx_8d", "fx_spatial", "fx_night",
        "verify_ai_off", "ultron_speak", "bassknob", "auto_switch", "auto_resume", "verify_queue_off", "reel_lyrics", "reel_hook", "reel_glow", "datasaver",
        "hide_mood_top", "hide_mood_party", "send_errors", "datasaver_on", "private_listening", "party_keep_screen",
    )
    private val notSynced = setOf("fx_v110", "fx_v151")

    /** Pure and unit-tested: which saved keys are account settings. Caches, history, tokens and one-time flags are not. */
    fun isSynced(key: String): Boolean = key !in notSynced && (key in exact || key.startsWith("eq_") || key.startsWith("fx_"))

    /** Pure and unit-tested: what to do at sign-in, from who owns the phone copy and what the server says. */
    fun plan(owner: String?, uid: String, remoteReachable: Boolean, hasRemote: Boolean, dirty: Boolean, needPull: Boolean): Plan = when {
        !remoteReachable -> if (owner == null || owner == uid) Plan.KEEP_LOCAL else Plan.RESET_THEN_PULL_LATER
        hasRemote -> if (owner == uid && dirty && !needPull) Plan.PUSH_LOCAL else Plan.APPLY_REMOTE
        owner == null || owner == uid -> Plan.PUSH_LOCAL
        else -> Plan.RESET_AND_PUSH_NOTHING
    }
}
