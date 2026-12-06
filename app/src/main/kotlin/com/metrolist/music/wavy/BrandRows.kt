// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.metrolist.music.R

// Spotify and YouTube names and marks appear only on their own connect/sign-in surfaces (Ayush, Dec 7 1:18 AM exception).
val SpotifyGreen = Color(0xFF1ED760)
val YouTubeRed = Color(0xFFFF3B30)

/** Accounts page row: brand mark, title, short line, opens that service's own sign-in. */
@Composable
fun BrandAccountRow(spotify: Boolean, onClick: () -> Unit) {
    val tint = if (spotify) SpotifyGreen else YouTubeRed
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp).glass(RoundedCornerShape(16.dp), 0.8f).liquidPress().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(if (spotify) R.drawable.spotify else R.drawable.youtube_mark), null, Modifier.size(34.dp).clip(CircleShape).background(tint.copy(alpha = 0.16f)).padding(6.dp), tint = tint)
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(if (spotify) "Connect Spotify" else "Connect YouTube", style = ts(17, FontWeight.Medium))
            Text(if (spotify) "Your playlists and liked songs show in Your Library. The login stays encrypted on this phone." else "Your playlists show in Your Library. The login stays encrypted on this phone.", style = ts(13, color = Color(0xFFB9B2C4)))
        }
    }
}

/** Small round glass pill for the Library header: the mark, with a ring when that account is connected. */
@Composable
fun BrandPill(spotify: Boolean, connected: Boolean, onClick: () -> Unit) {
    val tint = if (spotify) SpotifyGreen else YouTubeRed
    Box(Modifier.size(34.dp).clip(CircleShape).background(tint.copy(alpha = if (connected) 0.28f else 0.14f)).border(1.dp, tint.copy(alpha = if (connected) 0.9f else 0.45f), CircleShape).pressScale().clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(painterResource(if (spotify) R.drawable.spotify else R.drawable.youtube_mark), if (spotify) "Spotify" else "YouTube", Modifier.size(20.dp), tint = tint)
    }
}
