// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.unit.dp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.changedToUp

/** Watches until the tracked finger lifts WITHOUT consuming the up: waitForUpOrCancellation consumes it, which silently cancels clickable/combinedClickable on the same element on low-end devices (the mini player tap was one). */
private suspend fun androidx.compose.ui.input.pointer.AwaitPointerEventScope.awaitUpNoConsume(downId: androidx.compose.ui.input.pointer.PointerId) {
    while (true) {
        val ch = awaitPointerEvent().changes.firstOrNull { it.id == downId } ?: return
        if (ch.changedToUp()) return
    }
}

/** Cheap press feedback: the card shrinks a little under the finger and springs back. Watches touches without consuming them, so taps and scrolls still work. */
fun Modifier.pressScale(): Modifier = composed {
    if (PerfProfile.softGfx) return@composed this@composed
    var down by remember { mutableStateOf(false) }
    val s = animateFloatAsState(if (down) 0.96f else 1f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium), label = "press")
    val g = animateFloatAsState(if (down) 1f else 0f, spring(stiffness = Spring.StiffnessMediumLow), label = "glow")
    this.pointerInput(Unit) { awaitEachGesture { val d = awaitFirstDown(requireUnconsumed = false); down = true; awaitUpNoConsume(d.id); down = false } }
        .graphicsLayer { scaleX = s.value; scaleY = s.value }
        .drawBehind { if (g.value > 0.01f) drawRect(androidx.compose.ui.graphics.Brush.radialGradient(listOf(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.16f * g.value), androidx.compose.ui.graphics.Color.Transparent), radius = size.maxDimension * 0.7f)) }
}

/** Press feedback for small tappables: a round halo under the finger and a small swell, so a tab or an icon lights up
 * as a soft circle of glass instead of filling its whole rectangular cell (that read as a square box on the nav bar).
 * Watches touches without consuming them, so taps and scrolls still work. */
fun Modifier.pressSwell(): Modifier = composed {
    if (PerfProfile.softGfx) return@composed this@composed
    var down by remember { mutableStateOf(false) }
    val s = animateFloatAsState(if (down) 1.07f else 1f, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium), label = "swell")
    val g = animateFloatAsState(if (down) 1f else 0f, spring(stiffness = Spring.StiffnessMediumLow), label = "glow")
    this.pointerInput(Unit) { awaitEachGesture { val d = awaitFirstDown(requireUnconsumed = false); down = true; awaitUpNoConsume(d.id); down = false } }
        .graphicsLayer { scaleX = s.value; scaleY = s.value }
        .drawBehind {
            if (g.value > 0.01f) {
                // a circle that fits inside the control: radius follows the short side, never the whole rectangle
                val r = size.minDimension * 0.5f
                val c = androidx.compose.ui.geometry.Offset(size.width / 2f, size.height / 2f)
                drawCircle(androidx.compose.ui.graphics.Brush.radialGradient(listOf(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.15f * g.value), androidx.compose.ui.graphics.Color.White.copy(alpha = 0.05f * g.value), androidx.compose.ui.graphics.Color.Transparent), center = c, radius = r), radius = r, center = c)
            }
        }
}

/** Convex-lens look for small glass elements: a soft specular spot near the top and a dimmer lower rim, like light on curved glass. Cheap: one radial gradient, drawn once per layout. */
fun Modifier.lens(): Modifier = this.drawBehind {
    val r = size.minDimension
    drawCircle(androidx.compose.ui.graphics.Brush.radialGradient(listOf(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.14f), androidx.compose.ui.graphics.Color.Transparent), center = androidx.compose.ui.geometry.Offset(size.width / 2f, size.height * 0.28f), radius = r * 0.9f))
    drawLine(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(androidx.compose.ui.graphics.Color.Transparent, androidx.compose.ui.graphics.Color.White.copy(alpha = 0.18f), androidx.compose.ui.graphics.Color.Transparent)), androidx.compose.ui.geometry.Offset(size.width * 0.22f, size.height - 1f), androidx.compose.ui.geometry.Offset(size.width * 0.78f, size.height - 1f), strokeWidth = 1f)
}

/** Scroll-edge dissolve: content fades out toward the top edge instead of being cut off hard under the status bar. Uses one offscreen layer, so it turns off with Reduce animations or when the glass budget says the phone is slow. */
fun Modifier.edgeFade(height: androidx.compose.ui.unit.Dp = 22.dp): Modifier = if (Reduce.on || !LensBudget.allowed || PerfProfile.softGfx) this else this
    .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(0f to androidx.compose.ui.graphics.Color.Transparent, 1f to androidx.compose.ui.graphics.Color.Black, endY = height.toPx()), size = androidx.compose.ui.geometry.Size(size.width, height.toPx()), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
    }

/** Liquid-touch press: the surface squashes under the finger (a touch wider, visibly flatter) and springs back with
 * a soft overshoot, while a small specular spot gathers under the fingertip, like pressing water under glass.
 * Watches touches without consuming them, so taps and scrolls keep working; the squash lets go the moment the
 * finger starts a scroll. Lighter version (quick plain scale, no specular) with Reduce animations or a low-end phone. */
fun Modifier.liquidPress(): Modifier = composed {
    if (Reduce.on || PerfProfile.softGfx || !LensBudget.allowed) {
        var downL by remember { mutableStateOf(false) }
        val sl = animateFloatAsState(if (downL) 0.98f else 1f, androidx.compose.animation.core.tween(90), label = "lp")
        this@composed.pointerInput(Unit) { awaitEachGesture { val d = awaitFirstDown(requireUnconsumed = false); downL = true; awaitUpNoConsume(d.id); downL = false } }
            .graphicsLayer { scaleX = sl.value; scaleY = sl.value }
    } else {
        var down by remember { mutableStateOf(false) }
        var touch by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
        val sx = animateFloatAsState(if (down) 1.015f else 1f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMedium), label = "lpx")
        val sy = animateFloatAsState(if (down) 0.94f else 1f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMedium), label = "lpy")
        val gl = animateFloatAsState(if (down) 1f else 0f, spring(stiffness = Spring.StiffnessMediumLow), label = "lpg")
        this@composed.pointerInput(Unit) {
            awaitEachGesture {
                val d = awaitFirstDown(requireUnconsumed = false)
                down = true; touch = d.position
                var active = true
                while (active) {
                    val ch = awaitPointerEvent().changes.firstOrNull { it.id == d.id }
                    if (ch == null || ch.changedToUp() || (ch.position - d.position).getDistance() > viewConfiguration.touchSlop) active = false
                }
                down = false
            }
        }
            .graphicsLayer { scaleX = sx.value; scaleY = sy.value }
            .drawWithContent {
                drawContent()
                if (gl.value > 0.01f) drawCircle(androidx.compose.ui.graphics.Brush.radialGradient(listOf(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.16f * gl.value), androidx.compose.ui.graphics.Color.Transparent), center = touch, radius = size.minDimension * 0.7f), center = touch, radius = size.minDimension * 0.7f)
            }
    }
}
