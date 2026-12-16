// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The one-time question after sign-in: what is Wavy for?
 *
 * Four plain cards, a skip, and the answer is kept so it is never asked again. The answer is meant to steer what
 * the app offers first - a house party and a café want different music - so it is stored under one key that the
 * rest of the app can read.
 */
/**
 * CI only: a screen to open once the app has finished deciding where to go. The splash decides the stage after a
 * short delay, so a route that simply sets a flag before that would be overwritten; this is read by the splash
 * itself instead.
 */
object CiRoute {
    @Volatile var pending: String? = null
}

object UseCase {
    /** The four choices, exactly as specified. */
    val OPTIONS = listOf(
        "House parties" to "Friends, family, my place",
        "I'm a DJ" to "Gigs, sets, warm-ups",
        "Weddings & events" to "Sangeet, birthdays, office parties",
        "Café or bar" to "Music for a venue",
    )

    /** CI only: opens the screen so it can be photographed on a phone and a tablet. */
    private val forceState = androidx.compose.runtime.mutableStateOf(false)
    var forceOpen: Boolean
        get() = forceState.value
        set(v) { forceState.value = v }

    fun chosen(): String = S.s("usecase", "")
    fun done(): Boolean = S.b("usecase_done", false)

    fun pick(title: String) {
        S.put("usecase", title)
        S.put("usecase_done", true)
    }
}

/** Display face for the big uppercase type: Anton, bundled with the app. */
private val Display = Anton

@Composable
fun UseCaseScreen(name: String, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val accent = Theming.cur().accent
    val ink = Color(0xFF070707)
    val who = name.ifBlank { S.s("sess_name", "").ifBlank { "there" } }

    BoxWithConstraints(Modifier.fillMaxSize().background(ink).drawBehindPinkBloom()) {
        val wide = maxWidth >= Breakpoints.MEDIUM_DP
        val pad = if (wide) 40.dp else 24.dp
        // 44sp on a phone; on a wide screen the heading scales with the width, held between 48 and 84
        val headSize = if (wide) (maxWidth.value * 0.065f).coerceIn(48f, 84f).sp else 44.sp
        val cardH = if (wide) 112.dp else 96.dp

        Column(
            Modifier.fillMaxSize().padding(horizontal = pad, vertical = 40.dp)
                .widthIn(max = 1152.dp).align(Alignment.TopCenter)
        ) {
            Text("Wavy", style = androidx.compose.ui.text.TextStyle(
                fontFamily = Display, fontWeight = FontWeight.Normal, fontSize = 30.sp,
                letterSpacing = 5.sp, color = accent
            ))

            Spacer(Modifier.height(if (wide) 36.dp else 28.dp))
            Text(
                "Welcome, $who.\nWhat's Wavy for?",
                style = androidx.compose.ui.text.TextStyle(
                    fontFamily = Display, fontWeight = FontWeight.Normal, fontSize = headSize,
                    lineHeight = headSize * 0.9f, color = Color.White
                )
            )

            Spacer(Modifier.height(if (wide) 40.dp else 28.dp))
            val rows = if (wide) UseCase.OPTIONS.chunked(2) else UseCase.OPTIONS.chunked(1)
            rows.forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    row.forEach { (title, sub) ->
                        UseCaseCard(title, sub, cardH, wide, Modifier.weight(1f)) {
                            UseCase.pick(title)
                            onDone()
                        }
                    }
                    if (row.size == 1 && wide) Spacer(Modifier.weight(1f))
                }
                Spacer(Modifier.height(16.dp))
            }

            Spacer(Modifier.height(16.dp))
            Text("SKIP →", Modifier.clickable { onDone() }.padding(vertical = 8.dp),
                style = androidx.compose.ui.text.TextStyle(
                    fontFamily = Display, fontWeight = FontWeight.Normal, fontSize = 24.sp,
                    letterSpacing = 4.sp, color = Color.White.copy(alpha = 0.5f)
                ))
        }
    }
}

@Composable
private fun UseCaseCard(title: String, sub: String, h: androidx.compose.ui.unit.Dp, wide: Boolean, mod: Modifier, onTap: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.98f else 1f, label = "cardScale")
    val border = if (pressed) Color.White.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.14f)
    val shape = RoundedCornerShape(24.dp)
    Column(
        mod.heightIn(min = h).scale(scale).clip(shape)
            .background(Color.White.copy(alpha = 0.05f))
            .border(1.dp, border, shape)
            .clickable(interactionSource = src, indication = null, onClick = onTap)
            .padding(if (wide) 24.dp else 20.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Text(title.uppercase(), style = androidx.compose.ui.text.TextStyle(
            fontFamily = Display, fontWeight = FontWeight.Normal, fontSize = 36.sp, lineHeight = 36.sp, color = Color.White
        ))
        Text(sub, Modifier.padding(top = 12.dp), style = androidx.compose.ui.text.TextStyle(
            fontFamily = Inter, fontWeight = FontWeight.Normal, fontSize = 18.sp, color = Color.White.copy(alpha = 0.55f)
        ), textAlign = TextAlign.Start)
    }
}
