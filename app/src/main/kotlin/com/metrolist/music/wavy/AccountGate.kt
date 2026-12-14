// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * Ayush, Dec 14: a guest can play, build a set and keep his own history. Where something genuinely needs an account,
 * the app says exactly this and offers the way in; it never blocks the screen and never fails silently.
 */
object AccountGate {
    const val LABEL = "Login with your account"
}

/** Inline, tappable account hint. Drop it in place of a wall, not on top of one. */
@Composable
fun SLoginWithAccount(onSignIn: () -> Unit, note: String? = null) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0x1AFFFFFF))
            .clickable { onSignIn() }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            AccountGate.LABEL,
            style = ts(14, FontWeight.SemiBold, Color(0xFFF0F0F2)),
        )
        if (note != null) Text("  " + note, style = ts(13, color = Color(0xFFB9B2C4)))
    }
}
