// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** First-run page: the user picks Normal or Enhanced. Both modes have every feature; only the look differs. */
@Composable
fun ModeChoiceScreen(onChosen: () -> Unit) {
    var sel by remember { mutableStateOf(true) }
    val iconGrad = Brush.linearGradient(listOf(Color(0xFFFF6AA8), Color(0xFFE0186F), Color(0xFF8D1A86)))
    Column(Modifier.fillMaxSize().background(Color.Black).statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(24.dp))
        Text("Choose your look", style = ts(28, FontWeight.Bold))
        Text("Every feature works in both. Only the design is different. You can change this any time in Settings > Display.", Modifier.padding(top = 8.dp, bottom = 22.dp), style = ts(14, color = Color(0xFFB9B2C4)))
        @Composable fun card(enh: Boolean, title: String, desc: String) {
            val on = sel == enh
            Column(Modifier.fillMaxWidth().padding(bottom = 14.dp).clip(RoundedCornerShape(24.dp)).background(Color(0x14FFFFFF))
                .border(if (on) 2.dp else 1.dp, if (on) (if (enh) Color(0xFFFF6AA8) else W.Pink) else Color(0x33FFFFFF), RoundedCornerShape(24.dp))
                .clickable { sel = enh }.padding(16.dp)) {
                // small drawn preview of the home header
                Box(Modifier.fillMaxWidth().height(96.dp).clip(RoundedCornerShape(16.dp)).background(if (enh) Color.Black else Color(0xFF121212)).padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(28.dp).clip(CircleShape).background(iconGrad))
                        listOf("All", "Music", "Chill").forEachIndexed { i, _ ->
                            Box(Modifier.padding(start = 6.dp).width(38.dp).height(22.dp).clip(RoundedCornerShape(50)).then(
                                if (i == 0) Modifier.background(if (enh) iconGrad else Brush.linearGradient(listOf(W.Pink, W.Pink))) else Modifier.background(Color(0x22FFFFFF)).border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(50))))
                        }
                        Spacer(Modifier.weight(1f))
                        Box(Modifier.width(48.dp).height(26.dp).clip(RoundedCornerShape(50)).background(Color(0x22FFFFFF)).border(1.dp, Color(0x44FFFFFF), RoundedCornerShape(50)))
                    }
                    Row(Modifier.align(Alignment.BottomStart), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        repeat(3) { Box(Modifier.size(width = 54.dp, height = 30.dp).clip(RoundedCornerShape(10.dp)).background(if (enh) Color(0x26FFFFFF) else Color(0x1AFFFFFF))) }
                    }
                }
                Text(title, Modifier.padding(top = 12.dp), style = ts(18, FontWeight.SemiBold))
                Text(desc, Modifier.padding(top = 4.dp), style = ts(14, color = Color(0xFFB9B2C4)))
            }
        }
        card(true, "Enhanced", "The new design: liquid-glass look with the new icon colours, a richer Home, animated welcome and smoother motion.")
        card(false, "Normal", "The classic Wavy look: pink accents on a plain dark background, the familiar Home and screens.")
        Spacer(Modifier.weight(1f))
        Box(Modifier.fillMaxWidth().padding(top = 8.dp).height(54.dp).clip(RoundedCornerShape(50)).background(Brush.linearGradient(listOf(Color(0xFFFF6AA8), Color(0xFFE0186F)))).clickable {
            S.put("look_enhanced", sel); Look.enh = sel; S.put("look_chosen_v1", true); onChosen()
        }, contentAlignment = Alignment.Center) { Text("Continue with " + (if (sel) "Enhanced" else "Normal"), style = ts(16, FontWeight.SemiBold)) }
    }
}
