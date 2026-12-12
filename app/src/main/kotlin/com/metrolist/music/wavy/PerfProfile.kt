// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer

/** Picks a lighter look from fixed device facts, not from timing. The manual "Reduce animations" switch always wins. */
object PerfProfile {
    /** Pure and unit-tested. memClassMb is ActivityManager.memoryClass. */
    fun isLite(lowRam: Boolean, memClassMb: Int, sdk: Int): Boolean = lowRam || memClassMb in 1..127 || sdk < 26

    /** Same decision plus the core count: a four-core phone with a small heap runs the light look too. */
    fun isLite(lowRam: Boolean, memClassMb: Int, sdk: Int, cores: Int): Boolean =
        isLite(lowRam, memClassMb, sdk) || (cores in 1..4 && memClassMb in 1..255)

    @Volatile var lite: Boolean = false
        private set

    fun detect(ctx: Context) {
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val cores = try { Runtime.getRuntime().availableProcessors() } catch (e: Exception) { 8 }
        lite = isLite(am?.isLowRamDevice == true, am?.memoryClass ?: 0, Build.VERSION.SDK_INT, cores)
    }

    /** Animation length scaled for the profile: 1x normally, 0.6x on a lite device. */
    fun ms(base: Int): Int = if (lite) (base * 0.6f).toInt() else base

    /** Devices without RenderEffect blur (API < 31) are the weak-GPU generation: continuous redraw effects (tilt shine, edge fades, press springs) cost real frames there, so they get the static look. Layout, colours and content are identical. */
    // one switch for every decorative animation: the quality level decides, so Settings can raise or lower it
    val softGfx: Boolean get() = Perf.quality == 0
}

/** A short fade when a row first appears. Skipped with Reduce animations and on lite devices. */
@Composable
fun Modifier.rowEnter(): Modifier {
    if (Reduce.on || PerfProfile.softGfx) return this
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) { a.animateTo(1f, tween(PerfProfile.ms(180))) }
    return this.graphicsLayer { alpha = a.value }
}
