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

private fun DrawScope.dotTexture() {
    val step = 20.dp.toPx(); val r = 1.15.dp.toPx()
    val col = Color(0xFF8A3050)
    var y = step / 2f
    while (y < size.height) {
        var x = step / 2f
        while (x < size.width) { drawCircle(col.copy(alpha = 0.10f), r, Offset(x, y)); x += step }
        y += step
    }
}

/** Light version of the onboarding backdrop: Wavy-tinted blush, dots, two soft glows. */
@Composable
fun HpOnbBgLight() {
    Canvas(Modifier.fillMaxSize()) {
        drawRect(Brush.verticalGradient(listOf(ObBgTop, ObBgBot)))
        dotTexture()
        drawCircle(Brush.radialGradient(0f to Color(0x40FF2D78), 1f to Color.Transparent, center = Offset(size.width * 0.22f, size.height * 0.16f), radius = size.width * 0.55f), size.width * 0.55f, Offset(size.width * 0.22f, size.height * 0.16f))
        drawCircle(Brush.radialGradient(0f to Color(0x33AA78FF), 1f to Color.Transparent, center = Offset(size.width * 0.85f, size.height * 0.34f), radius = size.width * 0.5f), size.width * 0.5f, Offset(size.width * 0.85f, size.height * 0.34f))
    }
}
