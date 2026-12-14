// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager

/**
 * One profile per device, read once at startup: how much work this phone can carry without lagging.
 * Everything Wavy tunes (image cache, prefetch, animation length, background work) asks this instead of
 * guessing, so a low-end phone gets the light version and a flagship keeps the full one.
 */
object Perf {
    var cores: Int = Runtime.getRuntime().availableProcessors()
        private set
    var ramMb: Int = 2048
        private set
    var api: Int = Build.VERSION.SDK_INT
        private set
    var lowRamDevice: Boolean = false
        private set
    var powerSave: Boolean = false
        private set
    /** 0 = light (low RAM, few cores, battery saver), 1 = normal, 2 = roomy */
    var tier: Int = 1
        private set
    var ready: Boolean = false
        private set

    fun init(ctx: Context) {
        if (ready) return
        try {
            val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val mi = ActivityManager.MemoryInfo()
            am.getMemoryInfo(mi)
            ramMb = (mi.totalMem / (1024L * 1024L)).toInt()
            lowRamDevice = am.isLowRamDevice
        } catch (e: Exception) { }
        try {
            powerSave = (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).isPowerSaveMode
        } catch (e: Exception) { }
        // a demo can pin the profile from adb (settings put global wavy_tier 0) so the light path can be shown on
        // any emulator; a phone never has this set, so its own facts decide
        val forced = try { android.provider.Settings.Global.getInt(ctx.contentResolver, "wavy_tier", -1) } catch (e: Exception) { -1 }
        tier = if (forced in 0..2) forced else when {
            lowRamDevice || powerSave || ramMb <= 2600 || cores <= 4 -> 0
            ramMb >= 6000 && cores >= 8 -> 2
            else -> 1
        }
        ready = true
        // the profile goes to logcat as well as the Diagnostics page: a demo can read it without opening a screen
        try { android.util.Log.i("WavyPerf", "tier=" + tier + " quality=" + quality + " ram=" + ramMb + "MB cores=" + cores + " lowRam=" + lowRamDevice + " batterySaver=" + powerSave + " artwork=" + imageWidth + " diskCache=" + diskCacheCapMb + "MB prefetch=" + prefetchPages) } catch (e: Exception) { }
    }

    /** Animation quality, the way a game has graphics levels: 0 low, 1 medium, 2 high.
     *  Auto follows the phone's tier; the person can pin it in Settings > Display. */
    val quality: Int
        get() = when (S.s("perf_quality", "auto")) {
            "low" -> 0
            "medium" -> 1
            "high" -> 2
            else -> when {
                tier == 0 || api < 29 -> 0
                tier == 2 && api >= 31 -> 2
                else -> 1
            }
        }

    /** Long, flowing motion on a good phone; shorter and cheaper where every frame counts. */
    val animScale: Float get() = if (tier == 0) 0.7f else 1f

    /** Share of the app's memory the image cache may use. */
    val memCacheFrac: Float get() = when (tier) { 0 -> 0.10f; 2 -> 0.25f; else -> 0.18f }

    /** How many upcoming songs the party room prepares in advance. */
    val partyPrefetch: Int get() = if (tier == 0) 1 else 2

    /** Background warm-up (podcast and audiobook files) only where there is room for it. */
    val warmUpInBackground: Boolean get() = tier > 0

    /** Artwork cache on disk, MB: a phone with little room keeps a small cache and Coil evicts the rest. The user's
     *  own setting can lower this, never raise it. */
    val diskCacheCapMb: Int get() = when (tier) { 0 -> 24; 2 -> 64; else -> StorageGuard.IMAGE_CAP_MB }

    /** Width asked for artwork: a small phone decodes a small bitmap instead of a 1024 one it has to shrink again. */
    val imageWidth: Int get() = when (tier) { 0 -> 544; 2 -> 1024; else -> 768 }

    /** Pages the Music reel keeps ready ahead of the current one; a light phone keeps none. */
    val prefetchPages: Int get() = if (tier == 0) 0 else 1

    /** Songs per home shelf row: a light phone asks for fewer rows of work at once. */
    val shelfTake: Int get() = if (tier == 0) 8 else 15
}
