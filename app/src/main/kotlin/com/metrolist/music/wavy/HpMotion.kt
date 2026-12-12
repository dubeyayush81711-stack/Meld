import androidx.compose.foundation.background
// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.

package com.metrolist.music.wavy

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

/**
 * Motion tokens measured from the reference site's own stylesheet (Dec 5): the main curve is cubic-bezier(0.22, 1, 0.36, 1),
 * pages enter with a 210 ms fade plus a 6 px rise, taps scale to about 0.97 in 120 ms, sheets and cards take 280 to 340 ms.
 * Everything here is Wavy's own code, only the timings and curves are copied.
 */
val HpEase = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
val HpEaseInOut = CubicBezierEasing(0.65f, 0f, 0.35f, 1f)
val HpEaseStd = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)

fun <T> hpTween(ms: Int = 300, delay: Int = 0): TweenSpec<T> = tween((ms * Perf.animScale).toInt().coerceAtLeast(90), delay, HpEase)

/** page enter: opacity 0 to 1 and translateY 6 px to 0 over 210 ms (hpxPagePoseIn) */
@Composable
fun HpPageIn(modifier: Modifier = Modifier, delayMs: Int = 0, content: @Composable () -> Unit) {
    if (Reduce.on) { Box(modifier) { content() }; return }
    val st = remember { MutableTransitionState(false).apply { targetState = true } }
    val px = with(androidx.compose.ui.platform.LocalDensity.current) { 6.dp.roundToPx() }
    AnimatedVisibility(st, modifier, enter = fadeIn(tween(210, delayMs, HpEase)) + slideInVertically(tween(210, delayMs, HpEase)) { px }) { content() }
}

/** staggered list rise (hpxRise): opacity 0 to 1, translateY 0.42em to 0, scale .96 to 1 */
@Composable
fun Modifier.hpRise(index: Int, stepMs: Int = 28, capMs: Int = 360): Modifier {
    if (Reduce.on) return this
    val p = remember { Animatable(0f) }
    LaunchedEffect(Unit) { p.animateTo(1f, tween(380, minOf(index * stepMs, capMs), HpEase)) }
    val dy = with(androidx.compose.ui.platform.LocalDensity.current) { 8.dp.toPx() }
    return this.graphicsLayer { val v = p.value; alpha = v; translationY = (1f - v) * dy; val s = 0.96f + 0.04f * v; scaleX = s; scaleY = s }
}

/** tap feedback: scale to 0.97 in 120 ms and back */
@Composable
fun Modifier.hpPress(pressed: Boolean): Modifier {
    val s by animateFloatAsState(if (pressed) 0.97f else 1f, tween(120, easing = HpEase), label = "hpPress")
    return this.graphicsLayer { scaleX = s; scaleY = s }
}

/** diagonal highlight sweeping across a glass surface (glass-sheen-sweep), 25 degrees, -120% to 220% */
@Composable
fun Modifier.hpSheen(periodMs: Int = 3600, alpha: Float = 0.14f): Modifier {
    if (Reduce.on) return this
    val t by rememberInfiniteTransition(label = "sheen").animateFloat(0f, 1f, infiniteRepeatable(tween(periodMs, easing = HpEaseInOut), RepeatMode.Restart), label = "sheenT")
    return this.drawBehind {
        val w = size.width; val x = -1.2f * w + t * 3.4f * w
        drawRect(Brush.linearGradient(listOf(Color.Transparent, Color.White.copy(alpha = alpha), Color.Transparent), Offset(x, 0f), Offset(x + w * 0.5f, size.height * 0.6f)))
    }
}

/** loading shimmer (hpxShimmer) */
@Composable
fun Modifier.hpShimmer(): Modifier {
    if (PerfProfile.softGfx) return this.background(Color.White.copy(alpha = 0.06f))
    val t by rememberInfiniteTransition(label = "shim").animateFloat(-1f, 2f, infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Restart), label = "shimT")
    return this.drawBehind {
        val w = size.width
        drawRect(Color.White.copy(alpha = 0.06f))
        drawRect(Brush.linearGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.12f), Color.Transparent), Offset(t * w, 0f), Offset(t * w + w * 0.6f, size.height)))
    }
}

/** two soft colour blobs drifting slowly (hpxGlowDrift and hpxGlowDrift2) */
@Composable
fun HpGlowDrift(a: Color, b: Color, modifier: Modifier = Modifier) {
    if (Reduce.on || PerfProfile.softGfx) { Box(modifier); return }
    val inf = rememberInfiniteTransition(label = "glow")
    val t1 by inf.animateFloat(0f, 1f, infiniteRepeatable(tween(16000, easing = HpEaseInOut), RepeatMode.Reverse), label = "g1")
    val t2 by inf.animateFloat(0f, 1f, infiniteRepeatable(tween(21000, easing = HpEaseInOut), RepeatMode.Reverse), label = "g2")
    Box(modifier.drawBehind {
        val w = size.width; val h = size.height
        val c1 = Offset(w * (0.5f - 0.14f + 0.28f * t1), h * (0.35f - 0.08f + 0.18f * t1)); val r1 = w * (0.55f + 0.2f * t1)
        val c2 = Offset(w * (0.5f + 0.16f - 0.34f * t2), h * (0.7f + 0.08f - 0.16f * t2)); val r2 = w * (0.5f + 0.15f * (1f - t2))
        drawCircle(Brush.radialGradient(listOf(a.copy(alpha = 0.55f * (0.7f + 0.3f * t1)), Color.Transparent), c1, r1), r1, c1)
        drawCircle(Brush.radialGradient(listOf(b.copy(alpha = 0.45f * (0.35f + 0.65f * t2)), Color.Transparent), c2, r2), r2, c2)
    })
}

/** like heart: scale 1 to 1.14 and back over the press (hpxLikePop) */
@Composable
fun hpPopScale(trigger: Any?): Float {
    val s = remember { Animatable(1f) }
    LaunchedEffect(trigger) { s.animateTo(1.14f, tween(110, easing = HpEase)); s.animateTo(1f, tween(160, easing = HpEase)) }
    return s.value
}

/** a rim of light that travels slowly around the button edge (the highlight seen moving along the reference buttons) */
fun Modifier.hpRim(widthDp: Float = 1.3f, periodMs: Int = 8000): Modifier = composed {
    // no travelling rim on the light look: a redraw every frame on a weak phone is what kept it busy while idle
    if (PerfProfile.softGfx) return@composed this
    val t = rememberInfiniteTransition(label = "rim")
    val a by t.animateFloat(0f, 360f, infiniteRepeatable(tween(periodMs, easing = LinearEasing)), label = "rimA")
    drawWithContent {
        drawContent()
        val w = widthDp.dp.toPx(); val r = size.height / 2f
        val stroke = androidx.compose.ui.graphics.drawscope.Stroke(w)
        drawRoundRect(Color(0x59FFFFFF), cornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r), style = stroke)
        val brush = object : androidx.compose.ui.graphics.ShaderBrush() {
            override fun createShader(size: androidx.compose.ui.geometry.Size): android.graphics.Shader {
                val sh = android.graphics.SweepGradient(size.width / 2f, size.height / 2f,
                    intArrayOf(0x00FFFFFF, 0x00FFFFFF, 0xCC9DBDFF.toInt(), 0xFFFFFFFF.toInt(), 0xCCFFE2A8.toInt(), 0x00FFFFFF, 0x00FFFFFF, 0xCC9DBDFF.toInt(), 0xFFFFFFFF.toInt(), 0xCCFFE2A8.toInt(), 0x00FFFFFF, 0x00FFFFFF),
                    floatArrayOf(0f, 0.12f, 0.16f, 0.20f, 0.24f, 0.28f, 0.62f, 0.66f, 0.70f, 0.74f, 0.78f, 1f))
                sh.setLocalMatrix(android.graphics.Matrix().apply { setRotate(a, size.width / 2f, size.height / 2f) })
                return sh
            }
        }
        drawRoundRect(brush, cornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r), style = stroke)
    }
}

/** Quicker, longer fling for every vertical list (Ayush: scrolling up and down must feel fast). Lower friction and a small velocity boost over the stock fling. */
class HpFling(private val spec: androidx.compose.animation.core.DecayAnimationSpec<Float>) : androidx.compose.foundation.gestures.FlingBehavior {
    override suspend fun androidx.compose.foundation.gestures.ScrollScope.performFling(initialVelocity: Float): Float {
        val v0 = initialVelocity * 1.2f
        if (kotlin.math.abs(v0) <= 1f) return initialVelocity
        var last = 0f
        androidx.compose.animation.core.AnimationState(0f, v0).animateDecay(spec) {
            val delta = value - last
            val used = scrollBy(delta)
            last = value
            if (kotlin.math.abs(delta - used) > 0.5f) cancelAnimation()
        }
        return 0f
    }
}

@androidx.compose.runtime.Composable
fun hpFling(): androidx.compose.foundation.gestures.FlingBehavior = androidx.compose.runtime.remember { HpFling(androidx.compose.animation.core.exponentialDecay(frictionMultiplier = if (hpEnh()) 0.62f else 1f)) }

/** Look setting: Enhanced (default) is the redesign, Normal keeps the earlier look. */
object Look { var enh by androidx.compose.runtime.mutableStateOf<Boolean?>(null) }
fun hpEnh(): Boolean = true
