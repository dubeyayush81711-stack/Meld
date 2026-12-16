// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Onboarding step 5: how many people are in the room.
 *
 * One answer, and tapping it moves on to the set. Kept with the other answers; the set screen reads all of them.
 */
object CrowdPick {
    val OPTIONS = listOf(
        "4-6" to "Music you can talk over",
        "10-20" to "A proper party",
        "20+" to "A dancefloor",
    )

    fun chosen(): String = S.s("crowd_size", "")
    fun save(v: String) { S.put("crowd_size", v) }

    /** CI only: open this step for its screenshots. */
    private val forceState = androidx.compose.runtime.mutableStateOf(false)
    var forceOpen: Boolean
        get() = forceState.value
        set(v) { forceState.value = v }
}

/** Where the onboarding flow is, so a phone that stops halfway resumes on the step it left. */
object Onb {
    private const val KEY = "onb_step"

    fun save(step: String) { S.put(KEY, step) }
    fun resume(): String = S.s(KEY, "").ifBlank { "usecase" }
    fun finish() { S.put(KEY, "done"); S.put("usecase_done", true) }
    fun finished(): Boolean = S.s(KEY, "") == "done"
}

@Composable
fun CrowdPickerScreen(onBack: () -> Unit, onDone: () -> Unit) {
    val ink = Color(0xFF070707)
    val accent = Theming.cur().accent
    var picked by remember { mutableStateOf(CrowdPick.chosen()) }

    BoxWithConstraints(Modifier.fillMaxSize().background(ink).drawBehindPinkBloom()) {
        val wide = maxWidth >= Breakpoints.MEDIUM_DP
        val pad = if (wide) 40.dp else 24.dp
        val h1 = if (wide) (maxWidth.value * 0.085f).coerceIn(56f, 120f).sp else 44.sp
        val cols = if (maxWidth >= Breakpoints.WIDE_DP) 3 else if (wide) 2 else 1
        val cardH = if (wide) (maxHeight.value * 0.22f).coerceIn(160f, 280f).dp else 96.dp

        // the system bar is at the foot of a phone: without this the last card sat under it (pre-flight 588x1280, 16 Dec)
        Column(Modifier.fillMaxSize().widthIn(max = 1100.dp).align(Alignment.TopCenter).padding(horizontal = pad).verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(top = 28.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Wavy", style = TextStyle(fontFamily = Anton, fontSize = 30.sp, letterSpacing = 5.sp, color = accent))
                Spacer(Modifier.weight(1f))
                Text("5 / 5", Modifier.padding(end = 16.dp), style = TextStyle(fontFamily = Inter, fontSize = 16.sp, color = Color.White.copy(alpha = 0.5f)))
                Box(Modifier.size(56.dp).clip(CircleShape).border(2.dp, Color.White.copy(alpha = 0.3f), CircleShape)
                    .clickable { onDone() }, contentAlignment = Alignment.Center) {
                    Text("✕", style = TextStyle(fontFamily = Inter, fontSize = 22.sp, color = Color.White.copy(alpha = 0.85f)))
                }
            }

            Text("← BACK", Modifier.padding(top = 24.dp).clickable { onBack() },
                style = TextStyle(fontFamily = Anton, fontSize = 24.sp, letterSpacing = 3.sp, color = Color.White.copy(alpha = 0.6f)))

            Spacer(Modifier.height(if (wide) 40.dp else 28.dp))
            Text("How many people?", style = TextStyle(fontFamily = Anton, fontSize = h1, lineHeight = h1 * 0.9f, color = Color.White))

            Spacer(Modifier.height(if (wide) 40.dp else 28.dp))
            CrowdPick.OPTIONS.chunked(cols).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    row.forEach { (title, sub) ->
                        CrowdCard(title, sub, cardH, wide, accent, picked == title, Modifier.weight(1f)) {
                            picked = title
                            CrowdPick.save(title)
                            onDone()
                        }
                    }
                    repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                }
                Spacer(Modifier.height(16.dp))
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun CrowdCard(title: String, sub: String, h: androidx.compose.ui.unit.Dp, wide: Boolean, accent: Color, selected: Boolean, mod: Modifier, onTap: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val sc by animateFloatAsState(if (pressed) 0.98f else 1f, label = "crowdScale")
    val shape = RoundedCornerShape(24.dp)
    val border = if (selected) accent else if (pressed) Color.White.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.14f)
    Column(
        mod.heightIn(min = h).scale(sc).clip(shape)
            .background(if (selected) accent.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.05f))
            .border(1.dp, border, shape)
            .clickable(interactionSource = src, indication = null, onClick = onTap)
            .padding(if (wide) 24.dp else 20.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Text(title.uppercase(), style = TextStyle(
            fontFamily = Anton, fontSize = if (wide) (44 + h.value * 0.1f).coerceAtMost(80f).sp else 36.sp,
            lineHeight = if (wide) (44 + h.value * 0.1f).coerceAtMost(80f).sp else 36.sp, color = Color.White
        ))
        Text(sub, Modifier.padding(top = 12.dp), style = TextStyle(
            fontFamily = Inter, fontSize = if (wide) 20.sp else 18.sp, color = Color.White.copy(alpha = 0.55f)
        ))
    }
}
