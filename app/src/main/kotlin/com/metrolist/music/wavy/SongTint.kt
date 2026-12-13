// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.palette.graphics.Palette
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap

/**
 * The colours of a song, taken from its own artwork.
 *
 * Keyed on the song id and the artwork url together: the old player keyed the cache on the thumbnail alone, so a new
 * song could keep the previous tint (Ayush, Dec 14: "song background change nahi ho raha"). A cached pair is shown at
 * once, a new song recomputes off the frame thread, and the caller animates between them.
 */
@Composable
fun rememberSongTint(id: String?, cover: String?): Pair<Color, Color> {
    val ctx = LocalContext.current
    var tint by remember(id) { mutableStateOf(Color(0xFF55091F)) }
    var tint2 by remember(id) { mutableStateOf(Color(0xFF3A0A1E)) }
    LaunchedEffect(id, cover) {
        if (id.isNullOrBlank() || cover.isNullOrBlank()) return@LaunchedEffect
        val key = "tint_" + id
        val cached = S.s(key)
        if (cached.contains(",")) {
            val parts = cached.split(",")
            parts.getOrNull(0)?.toIntOrNull()?.let { tint = Color(it) }
            parts.getOrNull(1)?.toIntOrNull()?.let { tint2 = Color(it) }
        }
        try {
            val p = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                val r = ctx.imageLoader.execute(ImageRequest.Builder(ctx).data(cover).allowHardware(false).build())
                val bmp = r.image?.toBitmap() ?: return@withContext null
                Palette.from(bmp).generate()
            } ?: return@LaunchedEffect
            val c = p.getDominantColor(p.getMutedColor(0xFF55091F.toInt()))
            val hsv = FloatArray(3); android.graphics.Color.colorToHSV(c, hsv)
            hsv[2] = hsv[2].coerceIn(0.45f, 0.72f); hsv[1] = hsv[1].coerceAtLeast(0.35f)
            tint = Color(android.graphics.Color.HSVToColor(hsv))
            val c2 = p.getVibrantColor(p.getLightMutedColor(c)); val h2 = FloatArray(3); android.graphics.Color.colorToHSV(c2, h2)
            h2[2] = h2[2].coerceIn(0.35f, 0.6f); h2[1] = h2[1].coerceIn(0.25f, 0.6f)
            tint2 = Color(android.graphics.Color.HSVToColor(h2))
            try { S.put(key, tint.value.toString() + "," + tint2.value.toString()) } catch (e: Exception) { }
            android.util.Log.i("WavyTint", "deck song=" + id + " tint=" + tint + " tint2=" + tint2)
        } catch (e: Exception) {
            android.util.Log.i("WavyTint", "deck palette failed for " + id + ": " + (e.message ?: "?"))
        }
    }
    return tint to tint2
}
