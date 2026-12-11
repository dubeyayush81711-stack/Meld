// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import androidx.compose.runtime.Composable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp

/* Light backdrop shared by the post-login setup screens (greeting, artist picker, preparing).
   The light welcome/login experiment was dropped on Ayush's call (Dec 9): those screens are back to the
   classic dark glass design; this file only keeps the tinted backdrop the setup screens use. */

// Wavy's own colour, in a light professional form: white with a few percent of the brand accent, never peach and never dark
val ObBgTop = Color(0xFFFFF7FA)
val ObBgBot = Color(0xFFFDE7F0)
val ObInk = Color(0xFF2E2830)
val ObGrey = Color(0xFF9A8A92)

/** Wavy's light backdrop: a full pink wash with a soft whitish light at the top. No dots, no pattern (Ayush, Dec 11). */
val ObPinkTop = Color(0xFFFFFBFD)
val ObPinkMid = Color(0xFFFFD9E8)
val ObPinkBot = Color(0xFFFF9CC6)

@Composable
fun HpOnbBgLight() {
    Canvas(Modifier.fillMaxSize()) {
        drawRect(Brush.verticalGradient(listOf(ObPinkTop, ObPinkMid, ObPinkBot)))
        // one broad white light from the top so the pink stays soft and the text on it stays readable
        drawCircle(Brush.radialGradient(0f to Color(0x99FFFFFF), 0.55f to Color(0x33FFFFFF), 1f to Color.Transparent, center = Offset(size.width * 0.5f, size.height * 0.02f), radius = size.width * 1.05f), size.width * 1.05f, Offset(size.width * 0.5f, size.height * 0.02f))
    }
}
