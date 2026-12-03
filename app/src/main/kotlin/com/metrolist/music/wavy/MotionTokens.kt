// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

/**
 * The one place motion timing lives. Springs: soft, snappy, bouncy. Durations: micro 120, short 200, medium 300, long 450 ms.
 * With Reduce effects on, every spec collapses to a short plain fade-speed tween so nothing bounces or overshoots.
 */
object Motion {
    const val MICRO = 120
    const val SHORT = 200
    const val MEDIUM = 300
    const val LONG = 450
    const val STAGGER_MS = 50
    val Decelerate = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    private fun <T> reduced(): FiniteAnimationSpec<T> = tween(MICRO)
    fun <T> soft(): FiniteAnimationSpec<T> = if (Reduce.on) reduced() else spring(dampingRatio = 0.85f, stiffness = 380f)
    fun <T> snappy(): FiniteAnimationSpec<T> = if (Reduce.on) reduced() else spring(dampingRatio = 0.75f, stiffness = 900f)
    fun <T> bouncy(): FiniteAnimationSpec<T> = if (Reduce.on) reduced() else spring(dampingRatio = 0.6f, stiffness = 320f)
    fun <T> micro(): FiniteAnimationSpec<T> = tween(MICRO, easing = Decelerate)
    fun <T> short(): FiniteAnimationSpec<T> = tween(if (Reduce.on) MICRO else SHORT, easing = Decelerate)
    fun <T> medium(): FiniteAnimationSpec<T> = tween(if (Reduce.on) MICRO else MEDIUM, easing = Decelerate)
    fun <T> long(): FiniteAnimationSpec<T> = tween(if (Reduce.on) SHORT else LONG, easing = Decelerate)
    /** Delay for the n-th item of a staggered entrance, capped so long lists never wait. */
    fun stagger(index: Int): Int = if (Reduce.on) 0 else (index.coerceAtMost(8)) * STAGGER_MS
}

/** Fade and rise-in for list rows the first time they appear. The first few rows are staggered; later rows (scrolled into view) just fade quickly. */
@androidx.compose.runtime.Composable
fun Modifier.enterStagger(index: Int): Modifier {
    val a = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(if (Reduce.on) 1f else 0f) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        if (a.value < 1f) { kotlinx.coroutines.delay(Motion.stagger(if (index < 8) index else 0).toLong()); a.animateTo(1f, Motion.medium()) }
    }
    return this.graphicsLayer {
        alpha = a.value
        translationY = (1f - a.value) * 14.dp.toPx()
    }
}
