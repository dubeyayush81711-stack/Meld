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
