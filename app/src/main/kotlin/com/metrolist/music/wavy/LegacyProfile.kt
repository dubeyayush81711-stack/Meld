// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.metrolist.music.R
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

@Composable
fun LegacyProfileScreen(onBack: () -> Unit, onSignOut: () -> Unit, onSettings: () -> Unit) {
    val scope = rememberCoroutineScope()
    var stats by remember { mutableStateOf<JSONObject?>(null) }
    var editing by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(reload) { try { stats = Api.rpc("profile_stats") as? JSONObject } catch (e: Exception) { } }
    val name = stats?.optString("name").orEmpty().ifBlank { Api.email.substringBefore("@") }
    Box(Modifier.fillMaxSize().background(W.Base)) {
        Box(Modifier.fillMaxWidth().height(330.dp).background(Brush.verticalGradient(listOf(Color(0xFF1C1C1C), Color(0xFF111111), W.Base))))
        Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 20.dp)) {
            Row(Modifier.padding(top = 14.dp)) { Icon(painterResource(R.drawable.wi_back), null, Modifier.size(30.dp).clickable(onClick = onBack), tint = Color.White) }
            Spacer(Modifier.height(28.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(100.dp).clip(CircleShape).background(W.Grad), contentAlignment = Alignment.Center) {
                    val pav = rememberAvatar(androidx.compose.ui.platform.LocalContext.current)
                    if (pav != null) androidx.compose.foundation.Image(pav.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                    else Text(name.take(1).uppercase(), style = ts(50, FontWeight.Bold)) }
                Column(Modifier.padding(start = 20.dp)) {
                    Text(name, style = ts(28, FontWeight.Bold))
                    Text("${stats?.optInt("followers") ?: 0} followers \u00B7 ${stats?.optInt("following") ?: 0} following", style = ts(15, color = Color(0xFFE6DDEA)))
                }
            }
            Spacer(Modifier.height(18.dp))
            Row {
                Text("Edit", Modifier.border(2.dp, Color.White, RoundedCornerShape(50)).clip(RoundedCornerShape(50)).clickable { editing = true }.padding(horizontal = 32.dp, vertical = 10.dp), style = ts(16, FontWeight.SemiBold))
                Spacer(Modifier.width(12.dp))
                Text("Settings", Modifier.border(1.dp, Color(0x77FFFFFF), RoundedCornerShape(50)).clip(RoundedCornerShape(50)).clickable(onClick = onSettings).padding(horizontal = 24.dp, vertical = 10.dp), style = ts(15, color = Color(0xCCFFFFFF)))
                Spacer(Modifier.width(12.dp))
                Text("Sign out", Modifier.border(1.dp, Color(0x77FFFFFF), RoundedCornerShape(50)).clip(RoundedCornerShape(50)).clickable(onClick = onSignOut).padding(horizontal = 24.dp, vertical = 10.dp), style = ts(15, color = Color(0xCCFFFFFF)))
            }
            Spacer(Modifier.height(90.dp))
            Text("Playlists", style = ts(24, FontWeight.Bold)); Spacer(Modifier.height(10.dp))
            val pl = stats?.optJSONArray("playlists")
            if (pl == null || pl.length() == 0) Text("No playlists yet. Playlists you add will show here.", style = ts(15, color = W.Dim))
            else (0 until pl.length()).map { pl.getJSONObject(it) }.forEach { p ->
                Text((if (p.optBoolean("is_favourite")) "Favourites" else p.optString("name")) + "  \u00B7  ${p.optInt("track_count")} songs", Modifier.padding(vertical = 8.dp), style = ts(16, FontWeight.Medium))
            }
        }
        if (editing) EditProfile(name, onClose = { editing = false }) { n ->
            scope.launch { try { Api.rpc("set_profile", JSONObject().put("p_name", n)); reload++; editing = false } catch (e: Exception) { } }
        }
    }
}

