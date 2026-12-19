// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import android.content.Context
import android.media.AudioManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.wavy.music.R
import kotlinx.coroutines.delay

/** Apple Music style thin bar with a small dot. Used for song progress and for volume. Tap to jump, drag to scrub. onDrag(null) means the finger lifted. */
@Composable
fun AppleBar(frac: Float, onSeekTo: (Float) -> Unit, onDrag: (Float?) -> Unit, modifier: Modifier = Modifier, color: Color = Color.White) {
    var dragging by remember { mutableStateOf(false) }
    var last by remember { mutableFloatStateOf(0f) }
    Box(
        modifier.fillMaxWidth().height(28.dp)
            .pointerInput(Unit) { detectTapGestures { o -> onSeekTo((o.x / size.width).coerceIn(0f, 1f)) } }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { o -> dragging = true; last = (o.x / size.width).coerceIn(0f, 1f); onDrag(last) },
                    onHorizontalDrag = { c, _ -> c.consume(); last = (c.position.x / size.width).coerceIn(0f, 1f); onDrag(last) },
                    onDragEnd = { dragging = false; onSeekTo(last); onDrag(null) },
                    onDragCancel = { dragging = false; onDrag(null) }
                )
            }
    ) {
        Canvas(Modifier.fillMaxWidth().height(28.dp)) {
            // The thin line he asked for twice (9 Dec: "the thin line in the big player that moves with the song").
            // It was here but faint - a 2.5dp track at 30% white, which reads as nothing on a dark cover. It is now
            // unmistakable: a full-width 3dp track at 42%, the played part in Wavy's pink at full strength, and the
            // dot always drawn rather than only while dragging.
            val h = (if (dragging) 5.dp else 3.dp).toPx()
            val y = (size.height - h) / 2f
            drawRoundRect(Color.White.copy(alpha = 0.42f), Offset(0f, y), Size(size.width, h), CornerRadius(h / 2f))
            val w = size.width * frac.coerceIn(0f, 1f)
            val played = if (color == Color.White) Color(0xFFFF6B8A) else color
            drawRoundRect(played.copy(alpha = 1f), Offset(0f, y), Size(w.coerceAtLeast(h), h), CornerRadius(h / 2f))
            if (dragging) {
                val tw = 34.dp.toPx(); val th = 22.dp.toPx(); val tl = (w - tw / 2f).coerceIn(0f, size.width - tw); val ty = (size.height - th) / 2f
                drawRoundRect(Color.White.copy(alpha = 0.30f), Offset(tl, ty), Size(tw, th), CornerRadius(th / 2f))
                drawRoundRect(Color.White.copy(alpha = 0.75f), Offset(tl, ty), Size(tw, th), CornerRadius(th / 2f), style = androidx.compose.ui.graphics.drawscope.Stroke(1.2.dp.toPx()))
            } else {
                drawCircle(played, 4.5.dp.toPx(), Offset(w, size.height / 2f))
                drawCircle(Color.White, 2.dp.toPx(), Offset(w, size.height / 2f))
            }
        }
    }
}

/** Real system media volume (the phone's music stream), with speaker icons like Apple Music. */


private val grainBmp: androidx.compose.ui.graphics.ImageBitmap by lazy {
    val n = 160; val r = java.util.Random(7); val px = IntArray(n * n)
    for (i in px.indices) { val v = r.nextInt(256); px[i] = android.graphics.Color.argb(if (r.nextInt(3) == 0) 255 else 0, v, v, v) }
    android.graphics.Bitmap.createBitmap(px, n, n, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
}
/** Fine film grain over a gradient: breaks up banding and gives the soft colour wash its premium texture. */
fun Modifier.grain(alpha: Float = 0.07f): Modifier = drawBehind {
    val b = androidx.compose.ui.graphics.ShaderBrush(androidx.compose.ui.graphics.ImageShader(grainBmp, androidx.compose.ui.graphics.TileMode.Repeated, androidx.compose.ui.graphics.TileMode.Repeated))
    drawRect(b, alpha = alpha)
}
