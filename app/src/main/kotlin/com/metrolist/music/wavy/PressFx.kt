// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0-or-later.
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

/** Cheap press feedback: the card shrinks a little under the finger and springs back. Watches touches without consuming them, so taps and scrolls still work. */
fun Modifier.pressScale(): Modifier = composed {
    var down by remember { mutableStateOf(false) }
    val s = animateFloatAsState(if (down) 0.96f else 1f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium), label = "press")
    val g = animateFloatAsState(if (down) 1f else 0f, spring(stiffness = Spring.StiffnessMediumLow), label = "glow")
    this.pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false); down = true; waitForUpOrCancellation(); down = false } }
        .graphicsLayer { scaleX = s.value; scaleY = s.value }
        .drawBehind { if (g.value > 0.01f) drawRect(androidx.compose.ui.graphics.Brush.radialGradient(listOf(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.16f * g.value), androidx.compose.ui.graphics.Color.Transparent), radius = size.maxDimension * 0.7f)) }
}

/** Press feedback for small tappables: they swell a touch under the finger and spring back. Watches touches without consuming them, so taps and scrolls still work. */
fun Modifier.pressSwell(): Modifier = composed {
    var down by remember { mutableStateOf(false) }
    val s = animateFloatAsState(if (down) 1.07f else 1f, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium), label = "swell")
    val g = animateFloatAsState(if (down) 1f else 0f, spring(stiffness = Spring.StiffnessMediumLow), label = "glow")
    this.pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false); down = true; waitForUpOrCancellation(); down = false } }
        .graphicsLayer { scaleX = s.value; scaleY = s.value }
        .drawBehind { if (g.value > 0.01f) drawRect(androidx.compose.ui.graphics.Brush.radialGradient(listOf(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.16f * g.value), androidx.compose.ui.graphics.Color.Transparent), radius = size.maxDimension * 0.7f)) }
}

/** Convex-lens look for small glass elements: a soft specular spot near the top and a dimmer lower rim, like light on curved glass. Cheap: one radial gradient, drawn once per layout. */
fun Modifier.lens(): Modifier = this.drawBehind {
    val r = size.minDimension
    drawCircle(androidx.compose.ui.graphics.Brush.radialGradient(listOf(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.14f), androidx.compose.ui.graphics.Color.Transparent), center = androidx.compose.ui.geometry.Offset(size.width / 2f, size.height * 0.28f), radius = r * 0.9f))
    drawLine(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(androidx.compose.ui.graphics.Color.Transparent, androidx.compose.ui.graphics.Color.White.copy(alpha = 0.18f), androidx.compose.ui.graphics.Color.Transparent)), androidx.compose.ui.geometry.Offset(size.width * 0.22f, size.height - 1f), androidx.compose.ui.geometry.Offset(size.width * 0.78f, size.height - 1f), strokeWidth = 1f)
}

/** Scroll-edge dissolve: content fades out toward the top edge instead of being cut off hard under the status bar. Uses one offscreen layer, so it turns off with Reduce animations or when the glass budget says the phone is slow. */
fun Modifier.edgeFade(height: androidx.compose.ui.unit.Dp = 22.dp): Modifier = if (Reduce.on || !LensBudget.allowed) this else this
    .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(0f to androidx.compose.ui.graphics.Color.Transparent, 1f to androidx.compose.ui.graphics.Color.Black, endY = height.toPx()), size = androidx.compose.ui.geometry.Size(size.width, height.toPx()), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
    }
