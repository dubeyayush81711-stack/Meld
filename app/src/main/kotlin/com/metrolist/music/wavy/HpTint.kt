// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import androidx.compose.animation.animateColorAsState
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.palette.graphics.Palette
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** the colour of an image (real pixels, via Palette), animated, so a page can wear the art's colour like the reference does. Transparent until loaded. */
@Composable
fun rememberArtTint(url: String?): State<Color> {
    val ctx = LocalContext.current
    var target by remember { mutableStateOf(Color.Transparent) }
    LaunchedEffect(url) {
        if (url.isNullOrBlank()) { target = Color.Transparent; return@LaunchedEffect }
        val c = withContext(Dispatchers.IO) {
            try {
                val r = SingletonImageLoader.get(ctx).execute(ImageRequest.Builder(ctx).data(url).allowHardware(false).size(96).build())
                val bmp = (r as? SuccessResult)?.image?.toBitmap() ?: return@withContext null
                val p = Palette.from(bmp).maximumColorCount(12).generate()
                val sw = p.vibrantSwatch ?: p.dominantSwatch ?: p.mutedSwatch
                sw?.rgb?.let { Color(it) }
            } catch (e: Exception) { null }
        }
        target = c ?: Color.Transparent
    }
    return animateColorAsState(target, hpTween(700), label = "artTint")
}

/** slow drifting mist behind the sign-in screens: soft white clouds that wander and breathe (Wavy's own drawing, motion idea from the reference) */
@Composable
fun HpMist(modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier) {
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "mist")
    val a by t.animateFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(26000, easing = androidx.compose.animation.core.LinearEasing), androidx.compose.animation.core.RepeatMode.Reverse), label = "a")
    val b by t.animateFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(34000, easing = androidx.compose.animation.core.LinearEasing), androidx.compose.animation.core.RepeatMode.Reverse), label = "b")
    androidx.compose.foundation.Canvas(modifier.fillMaxSize()) {
        val w = size.width; val h = size.height
        fun blob(cx: Float, cy: Float, r: Float, al: Float) = drawCircle(androidx.compose.ui.graphics.Brush.radialGradient(listOf(Color.White.copy(alpha = al), Color.Transparent), center = androidx.compose.ui.geometry.Offset(cx, cy), radius = r), r, androidx.compose.ui.geometry.Offset(cx, cy))
        blob(w * (0.15f + 0.6f * a), h * (0.12f + 0.08f * b), w * 0.75f, 0.42f)
        blob(w * (0.85f - 0.6f * b), h * (0.30f + 0.10f * a), w * 0.65f, 0.30f)
        blob(w * (0.30f + 0.4f * b), h * (0.52f - 0.08f * a), w * 0.55f, 0.16f)
    }
}

/** shared sign-in background (name, artists, loader): the reference's light-to-dusk vertical gradient with two drifting glows and a rising depth layer */
@Composable
fun HpOnbBg(modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier) {
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "onbbg")
    fun alt(ms: Int) = androidx.compose.animation.core.infiniteRepeatable<Float>(androidx.compose.animation.core.tween(ms, easing = HpEaseInOut), androidx.compose.animation.core.RepeatMode.Reverse)
    val g1 by t.animateFloat(0f, 1f, alt(8000), label = "g1")
    val g2 by t.animateFloat(0f, 1f, alt(12000), label = "g2")
    val dp by t.animateFloat(0f, 1f, alt(10000), label = "dp")
    androidx.compose.foundation.Canvas(modifier.fillMaxSize()) {
        val w = size.width; val h = size.height
        drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(0f to Color(0xFFC2CFE6), 0.24f to Color(0xFFD9E1EF), 0.42f to Color(0xFFB4C0D4), 0.54f to Color(0xFF7D8CAB), 0.60f to Color(0xFF5F6F8D), 0.66f to Color(0xFF4A5873), 0.82f to Color(0xFF343E56), 1f to Color(0xFF232838)))
        // glow 1: ellipse 62% x 32% at 45% 32%, drifts (-14%,-8%) scale .9 -> (14%,10%) scale 1.3
        run {
            val sc = 0.9f + 0.4f * g1; val cx = w * (0.45f - 0.14f + 0.28f * g1); val cy = h * (0.32f - 0.08f + 0.18f * g1)
            val rx = w * 0.62f * sc; val ry = h * 0.32f * sc
            androidx.compose.ui.graphics.drawscope.withTransform({ translate(cx, cy); scale(1f, ry / rx, androidx.compose.ui.geometry.Offset.Zero) }) {
                drawCircle(androidx.compose.ui.graphics.Brush.radialGradient(0f to Color(0xFFF5F8FC), 0.78f to Color.Transparent, center = androidx.compose.ui.geometry.Offset.Zero, radius = rx), rx, androidx.compose.ui.geometry.Offset.Zero)
            }
        }
        run {
            val sc = 1.2f - 0.3f * g2; val cx = w * (0.72f + 0.12f - 0.24f * g2); val cy = h * (0.24f + 0.08f - 0.16f * g2)
            val rx = w * 0.54f * sc; val ry = h * 0.30f * sc
            androidx.compose.ui.graphics.drawscope.withTransform({ translate(cx, cy); scale(1f, ry / rx, androidx.compose.ui.geometry.Offset.Zero) }) {
                drawCircle(androidx.compose.ui.graphics.Brush.radialGradient(0f to Color(0xBFD7E2F4), 0.78f to Color.Transparent, center = androidx.compose.ui.geometry.Offset.Zero, radius = rx), rx, androidx.compose.ui.geometry.Offset.Zero)
            }
        }
        val ty = h * (-0.10f + 0.22f * dp)
        androidx.compose.ui.graphics.drawscope.withTransform({ translate(0f, ty) }) {
            drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(0f to Color.Transparent, 0.26f to Color(0x85566482), 0.58f to Color(0xD9343E56), 1f to Color(0xFF1E2332)), topLeft = androidx.compose.ui.geometry.Offset(0f, 0f), size = size)
        }
    }
}
