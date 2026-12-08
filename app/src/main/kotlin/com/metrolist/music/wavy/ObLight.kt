// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/* Onboarding in the light style from Ayush's reference video (Dec 9): pale blush background with a fine dot
   texture, a big white orb rising from the bottom, floating glass bubbles, dark text, swipe-up to continue.
   Wavy's own pink stays as tiny accents only; nothing dark or heavy here. */

// Wavy's own colour, in a light professional form: the background is white with a few percent of the brand accent, never peach and never dark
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

@Composable
private fun ObStage(content: @Composable BoxScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(ObBgTop, ObBgBot)))) {
        Canvas(Modifier.fillMaxSize()) { dotTexture() }
        content()
    }
}

/** The big white glossy orb that rises from the bottom edge. */
@Composable
private fun WhiteOrb(modifier: Modifier, bob: Float) {
    Canvas(modifier.graphicsLayer { translationY = bob }) {
        val r = size.minDimension / 2f
        // soft shadow on the surface above the orb
        drawCircle(Brush.radialGradient(0f to Color(0x33000000), 1f to Color.Transparent, center = Offset(size.width / 2f, size.height * 0.02f), radius = size.width * 0.42f), size.width * 0.42f, Offset(size.width / 2f, size.height * 0.02f))
        drawCircle(Brush.radialGradient(0f to Color.White, 0.72f to Color(0xFFFDF6F9), 1f to Color(0xFFF6E4EC), center = Offset(size.width * 0.38f, size.height * 0.30f), radius = r * 1.15f), r, Offset(size.width / 2f, size.height / 2f))
    }
}

/** One floating glass bubble: white ring, pastel tint, soft shadow. */
@Composable
private fun Bubble(sizeDp: Float, tint: Color, phase: Float) {
    val inf = rememberInfiniteTransition(label = "bub")
    val f by inf.animateFloat(0f, 1f, infiniteRepeatable(tween((2600 + (phase * 1400).toInt()), easing = CubicBezierEasing(.42f, 0f, .58f, 1f)), androidx.compose.animation.core.RepeatMode.Reverse), label = "bf")
    Canvas(Modifier.size(sizeDp.dp).graphicsLayer { translationY = -6.dp.toPx() * f; translationX = 3.dp.toPx() * f }) {
        val r = size.minDimension / 2f
        drawCircle(Color(0x2E000000).copy(alpha = 0.10f), r * 0.96f, Offset(size.width / 2f, size.height / 2f + r * 0.10f))
        drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.92f), tint.copy(alpha = 0.55f), tint.copy(alpha = 0.80f)), center = Offset(size.width * 0.36f, size.height * 0.32f), radius = r * 1.25f), r * 0.9f, Offset(size.width / 2f, size.height / 2f))
        drawCircle(Color.White.copy(alpha = 0.95f), r * 0.9f, Offset(size.width / 2f, size.height / 2f), style = Stroke(r * 0.09f))
        drawCircle(tint.copy(alpha = 0.65f), r * 0.985f, Offset(size.width / 2f, size.height / 2f), style = Stroke(r * 0.035f))
        drawCircle(Color.White.copy(alpha = 0.85f), r * 0.16f, Offset(size.width * 0.34f, size.height * 0.28f))
    }
}

/** Cluster of floating bubbles across the top, like the reference. */
@Composable
private fun BubbleField() {
    // bubble tints stay in Wavy's own family: brand pink, deep raspberry, logo violet, soft rose
    val pink = Color(0xFFFF5A9B); val violet = Color(0xFFAA78FF); val blue = Color(0xFFC2185B); val peach = Color(0xFFFF9CC0)
    BoxWithConstraints(Modifier.fillMaxWidth().height(300.dp)) {
        val w = maxWidth.value
        fun xp(f: Float) = (w * f).dp
        Bubble(64f, pink, 0.0f); Box(Modifier.offset(xp(0.16f), 26.dp)) { Bubble(52f, violet, 0.3f) }
        Box(Modifier.offset(xp(0.30f), 90.dp)) { Bubble(74f, blue, 0.6f) }
        Box(Modifier.offset(xp(0.05f), 120.dp)) { Bubble(40f, peach, 0.15f) }
        Box(Modifier.offset(xp(0.44f), 12.dp)) { Bubble(46f, pink, 0.45f) }
        Box(Modifier.offset(xp(0.56f), 110.dp)) { Bubble(56f, peach, 0.75f) }
        Box(Modifier.offset(xp(0.68f), 40.dp)) { Bubble(80f, violet, 0.25f) }
        Box(Modifier.offset(xp(0.80f), 120.dp)) { Bubble(44f, blue, 0.55f) }
        Box(Modifier.offset(xp(0.88f), 16.dp)) { Bubble(58f, pink, 0.85f) }
        Box(Modifier.offset(xp(0.24f), 190.dp)) { Bubble(34f, violet, 0.95f) }
        Box(Modifier.offset(xp(0.62f), 200.dp)) { Bubble(38f, pink, 0.5f) }
        Box(Modifier.offset(xp(0.86f), 210.dp)) { Bubble(30f, peach, 0.35f) }
    }
}

/** Light version of the onboarding backdrop for the artist picker: Wavy-tinted blush, dots, two soft glows. */
@Composable
fun HpOnbBgLight() {
    androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
        drawRect(Brush.verticalGradient(listOf(ObBgTop, ObBgBot)))
        dotTexture()
        drawCircle(Brush.radialGradient(0f to Color(0x40FF2D78), 1f to Color.Transparent, center = Offset(size.width * 0.22f, size.height * 0.16f), radius = size.width * 0.55f), size.width * 0.55f, Offset(size.width * 0.22f, size.height * 0.16f))
        drawCircle(Brush.radialGradient(0f to Color(0x33AA78FF), 1f to Color.Transparent, center = Offset(size.width * 0.85f, size.height * 0.34f), radius = size.width * 0.5f), size.width * 0.5f, Offset(size.width * 0.85f, size.height * 0.34f))
    }
}

/* ============================== WELCOME (light) ============================== */
@Composable
fun WelcomeLight(onEnter: () -> Unit) {
    var leaving by remember { mutableStateOf(false) }
    val rise = remember { Animatable(0f) }
    val orbRise = remember { Animatable(120f) }
    LaunchedEffect(Unit) { orbRise.animateTo(0f, tween(1100, easing = CubicBezierEasing(.2f, .8f, .2f, 1f))) }
    LaunchedEffect(leaving) { if (leaving) { orbRise.animateTo(-260f, tween(450, easing = CubicBezierEasing(.4f, 0f, .2f, 1f))); delay(300); onEnter() } }
    val inf = rememberInfiniteTransition(label = "worb")
    val bob by inf.animateFloat(0f, 1f, infiniteRepeatable(tween(4200, easing = CubicBezierEasing(.42f, 0f, .58f, 1f)), androidx.compose.animation.core.RepeatMode.Reverse), label = "wob")
    var drag by remember { mutableStateOf(0f) }
    ObStage {
        WhiteOrb(Modifier.align(Alignment.BottomCenter).offset(y = 300.dp + orbRise.value.dp + (drag / 3f).dp).size(560.dp), bob = -10.dp.value * bob)
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.weight(1f))
            Text("A new era of", style = androidx.compose.ui.text.TextStyle(fontFamily = Poppins, fontWeight = FontWeight.Medium, fontSize = androidx.compose.ui.unit.TextUnit(26f, androidx.compose.ui.unit.TextUnitType.Sp), color = ObInk, textAlign = TextAlign.Center), modifier = Modifier.graphicsLayer { alpha = 0.35f + 0.65f * rise.value })
            Text("music is here.", style = androidx.compose.ui.text.TextStyle(fontFamily = Poppins, fontWeight = FontWeight.Medium, fontSize = androidx.compose.ui.unit.TextUnit(26f, androidx.compose.ui.unit.TextUnitType.Sp), color = ObInk, textAlign = TextAlign.Center), modifier = Modifier.graphicsLayer { alpha = 0.35f + 0.65f * rise.value })
            Spacer(Modifier.weight(1f))
            Text("Swipe up to enter", Modifier.padding(bottom = 34.dp).graphicsLayer { alpha = 0.55f + 0.3f * bob }, style = androidx.compose.ui.text.TextStyle(fontFamily = Poppins, fontWeight = FontWeight.Normal, fontSize = androidx.compose.ui.unit.TextUnit(13f, androidx.compose.ui.unit.TextUnitType.Sp), color = ObGrey))
        }
        // the swipe-up gesture lives on the whole screen
        Box(Modifier.fillMaxSize().pointerInput(Unit) {
            detectVerticalDragGestures(onDragEnd = { if (drag < -90f && !leaving) leaving = true; drag = 0f }, onDragCancel = { drag = 0f }) { _, dy -> drag = (drag + dy).coerceIn(-220f, 0f) }
        })
        LaunchedEffect(Unit) { rise.animateTo(1f, tween(900)) }
    }
}

/* ============================== LOGIN (light) ============================== */
@Composable
fun LoginLight(busy: Boolean, toast: Pair<Int, String>?, onGoogle: () -> Unit) {
    ObStage {
        toast?.let { (_, m) ->
            Box(Modifier.statusBarsPadding().padding(top = 14.dp).clip(RoundedCornerShape(50)).background(Color(0xFF2E2830)).padding(horizontal = 18.dp, vertical = 9.dp)) {
                Text(m, style = androidx.compose.ui.text.TextStyle(fontFamily = Poppins, fontWeight = FontWeight.Medium, fontSize = androidx.compose.ui.unit.TextUnit(13f, androidx.compose.ui.unit.TextUnitType.Sp), color = Color.White), maxLines = 2)
            }
        }
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.TopCenter) {
                BubbleField()
                Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Meet Wavy.", style = androidx.compose.ui.text.TextStyle(fontFamily = Poppins, fontWeight = FontWeight.SemiBold, fontSize = androidx.compose.ui.unit.TextUnit(30f, androidx.compose.ui.unit.TextUnitType.Sp), color = ObInk, textAlign = TextAlign.Center))
                    Spacer(Modifier.height(6.dp))
                    Text("Your music, beautifully personal.", style = androidx.compose.ui.text.TextStyle(fontFamily = Poppins, fontWeight = FontWeight.Normal, fontSize = androidx.compose.ui.unit.TextUnit(15f, androidx.compose.ui.unit.TextUnitType.Sp), color = ObGrey, textAlign = TextAlign.Center))
                }
            }
            Box(Modifier.padding(horizontal = 28.dp).padding(bottom = 40.dp).fillMaxWidth().widthIn(max = 420.dp).height(58.dp).clip(RoundedCornerShape(50)).background(Color.White).clickable(enabled = !busy, interactionSource = remember { MutableInteractionSource() }, indication = null) { onGoogle() }, contentAlignment = Alignment.Center) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Canvas(Modifier.size(20.dp)) {
                        val w = size.width; val h = size.height
                        drawArc(Color(0xFF4285F4), -90f, 180f, true, size = size)
                        drawArc(Color(0xFF34A853), 90f, 70f, true, size = size)
                        drawArc(Color(0xFFFBBC05), 160f, 75f, true, size = size)
                        drawArc(Color(0xFFEA4335), 235f, 75f, true, size = size)
                        drawCircle(Color.White, w * 0.30f, Offset(w / 2f, h / 2f))
                        drawRect(Color(0xFF4285F4), Offset(w / 2f, h * 0.44f), androidx.compose.ui.geometry.Size(w * 0.5f, h * 0.12f))
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(if (busy) "Signing in..." else "Continue with Google", style = androidx.compose.ui.text.TextStyle(fontFamily = Poppins, fontWeight = FontWeight.Medium, fontSize = androidx.compose.ui.unit.TextUnit(16f, androidx.compose.ui.unit.TextUnitType.Sp), color = ObInk))
                }
            }
        }
    }
}
