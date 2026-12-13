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
fun ProfileScreen(onBack: () -> Unit, onSignOut: () -> Unit, onSettings: () -> Unit) {
    if (!hpEnh()) { LegacyProfileScreen(onBack, onSignOut, onSettings); return }
    val scope = rememberCoroutineScope()
    var stats by remember { mutableStateOf<JSONObject?>(null) }
    var editing by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(reload) { try { stats = Api.rpc("profile_stats") as? JSONObject } catch (e: Exception) { } }
    val name = stats?.optString("name").orEmpty().ifBlank { Api.email.substringBefore("@") }
    val ctxP = androidx.compose.ui.platform.LocalContext.current
    val country = ""
    val following = remember { followedArtistIds().map { Triple(it, S.s("fname_$it"), S.s("fthumb_$it").ifBlank { null }) }.filter { it.second.isNotBlank() } }
    LaunchedEffect(Unit) { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { try { Recent.load() } catch (e: Exception) { } } }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Box(Modifier.fillMaxWidth().height(360.dp).background(Brush.verticalGradient(listOf(Color(0xFF1A0A12), Color.Black))))
        Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 140.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(top = 14.dp)) { Icon(painterResource(R.drawable.wi_back), null, Modifier.size(30.dp).pressScale().clickable(onClick = onBack), tint = Color.White) }
            Spacer(Modifier.height(10.dp))
            HpPageIn {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(124.dp).border(2.dp, Color.White, CircleShape).padding(5.dp).clip(CircleShape).background(W.Grad), contentAlignment = Alignment.Center) {
                    val pav = rememberAvatar(ctxP)
                    if (pav != null) androidx.compose.foundation.Image(pav.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                    else Text(name.take(1).uppercase(), style = ts(54, FontWeight.Bold)) }
                Spacer(Modifier.height(14.dp))
                Text(name, style = ts(28, FontWeight.Bold))
                if (country.isNotBlank()) Text(country, style = ts(14, color = Color(0xFFB9B2C4)))
            }
            }
            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxWidth().glass(RoundedCornerShape(20.dp), 0.8f).padding(vertical = 14.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                listOf("Followers" to (stats?.optInt("followers") ?: 0), "Following" to (stats?.optInt("following") ?: 0), "Playlists" to (stats?.optJSONArray("playlists")?.length() ?: 0)).forEach { (l, n) ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) { Text("$n", style = ts(22, FontWeight.Bold)); Text(l, style = ts(12, color = Color(0xFFB9B2C4))) } }
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Edit", Modifier.glass(RoundedCornerShape(50), 0.9f).pressScale().clip(RoundedCornerShape(50)).clickable { editing = true }.padding(horizontal = 28.dp, vertical = 10.dp), style = ts(15, FontWeight.SemiBold))
                Text("Settings", Modifier.glass(RoundedCornerShape(50), 0.9f).pressScale().clip(RoundedCornerShape(50)).clickable(onClick = onSettings).padding(horizontal = 24.dp, vertical = 10.dp), style = ts(15, FontWeight.Medium))
                Text("Sign out", Modifier.glass(RoundedCornerShape(50), 0.6f).pressScale().clip(RoundedCornerShape(50)).clickable(onClick = onSignOut).padding(horizontal = 22.dp, vertical = 10.dp), style = ts(15, color = Color(0xFFE6DDEA)))
            }
            Spacer(Modifier.height(18.dp))
            // the party entry: one row, and it says what tonight's set will be built from
            val langs = LangPick.current()
            val night = NightPick.chosen()
            val crowd = CrowdPick.chosen()
            val chip = listOf(
                if (langs.isEmpty() || "any" in langs) "Any language" else langs.joinToString(", ") { it.replaceFirstChar { c -> c.uppercase() } },
                night.ifBlank { "No night stage yet" },
                crowd.ifBlank { "No crowd size yet" },
            ).joinToString("  ·  ")
            Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(20.dp), 0.85f).pressScale().clip(RoundedCornerShape(20.dp))
                .clickable { SetPlan.forceOpen = true }.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tonight's set", style = ts(18, FontWeight.Bold))
                    Spacer(Modifier.weight(1f))
                    Text("PARTY MODE", style = ts(11, FontWeight.Bold, W.Pink))
                }
                Spacer(Modifier.height(6.dp))
                Text(chip, style = ts(13, color = W.Dim), maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Text("Thirty songs, hook to hook, mixed for the night. Tap to build or start it.", style = ts(12, color = Color(0xFF8E8698)))
            }
            Spacer(Modifier.height(10.dp))
            // the step-by-step builder (Ayush, Dec 13): one question per screen, and the answers become a real set
            Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(20.dp), 0.85f).pressScale().clip(RoundedCornerShape(20.dp))
                .clickable { UseCase.forceOpen = true }.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Build a set", style = ts(18, FontWeight.Bold))
                    Spacer(Modifier.weight(1f))
                    Text("STEP BY STEP", style = ts(11, FontWeight.Bold, W.Pink))
                }
                Spacer(Modifier.height(6.dp))
                Text("What it is for, which languages, what kind of night, how big the crowd. One question at a time, and the answers make a set that plays hook to hook.", style = ts(13, color = W.Dim), maxLines = 3, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(26.dp))
            Column(Modifier.fillMaxWidth()) {
                Text("Following", style = ts(22, FontWeight.Bold)); Spacer(Modifier.height(10.dp))
                if (following.isEmpty()) Text("Artists you follow show here.", style = ts(15, color = W.Dim))
                else Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    following.forEach { (id, nm, th) -> Column(Modifier.width(88.dp).pressScale().clickable { ArtistNav.open?.invoke(id, nm) }, horizontalAlignment = Alignment.CenterHorizontally) {
                        Cover(th, 88.dp, 44, Modifier.border(1.5.dp, Color(0x55FFFFFF), CircleShape)); Text(nm, Modifier.padding(top = 6.dp), style = ts(12), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) } }
                }
                Spacer(Modifier.height(24.dp))
                Text("Playlists", style = ts(22, FontWeight.Bold)); Spacer(Modifier.height(10.dp))
                val pl = stats?.optJSONArray("playlists")
                if (pl == null || pl.length() == 0) Text("No playlists yet. Playlists you add will show here.", style = ts(15, color = W.Dim))
                else (0 until pl.length()).map { pl.getJSONObject(it) }.forEach { p ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).glass(RoundedCornerShape(16.dp), 0.7f).padding(14.dp)) {
                        Text(if (p.optBoolean("is_favourite")) "Favourites" else p.optString("name"), Modifier.weight(1f), style = ts(16, FontWeight.Medium), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        Text("${p.optInt("track_count")} songs", style = ts(13, color = W.Dim)) }
                }
                Spacer(Modifier.height(24.dp))
                Text("Recently played", style = ts(22, FontWeight.Bold)); Spacer(Modifier.height(10.dp))
                val rp = Recent.list.take(6)
                if (rp.isEmpty()) Text("Nothing played yet.", style = ts(15, color = W.Dim))
                else Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    rp.forEach { t -> Column(Modifier.width(110.dp)) { Cover(t.cover, 110.dp, 14); Text(t.title, Modifier.padding(top = 6.dp), style = ts(12, FontWeight.Medium), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis); Text(t.artist, style = ts(11, color = W.Dim), maxLines = 1) } }
                }
            }
        }
        if (editing) EditProfile(name, onClose = { editing = false }) { n ->
            scope.launch { try { Api.rpc("set_profile", JSONObject().put("p_name", n)); reload++; editing = false } catch (e: Exception) { } }
        }
    }
}

@Composable
fun EditProfile(name: String, onClose: () -> Unit, onSave: (String) -> Unit) {
    var n by remember { mutableStateOf(name) }
    Box(Modifier.fillMaxSize().background(Color(0xFF050507))) { Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 20.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.wi_close), null, Modifier.size(30.dp).clickable(onClick = onClose), tint = Color.White)
            Text("Edit profile", Modifier.weight(1f), style = ts(20, FontWeight.Bold), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Text("Save", Modifier.clickable { if (n.isNotBlank()) onSave(n.trim()) }, style = ts(20, FontWeight.Bold, Color(0xFFFF3D8B)))
        }
        Spacer(Modifier.height(10.dp))
        val pctx = androidx.compose.ui.platform.LocalContext.current
        val av = rememberAvatar(pctx)
        val picker = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()) { u -> if (u != null) kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch { AvatarStore.save(pctx, u) } }
        Box(Modifier.align(Alignment.CenterHorizontally).size(140.dp).clip(CircleShape).background(W.Grad).clickable { picker.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly)) }, contentAlignment = Alignment.Center) {
            if (av != null) androidx.compose.foundation.Image(av.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
            else Text(n.take(1).uppercase(), style = ts(70, FontWeight.Bold)) }
        Text("Change photo", Modifier.align(Alignment.CenterHorizontally).clickable { picker.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly)) }.padding(top = 12.dp, bottom = 4.dp), style = ts(15, FontWeight.SemiBold, W.Pink))
        if (av != null) Text("Remove photo", Modifier.align(Alignment.CenterHorizontally).clickable { AvatarStore.remove(pctx) }.padding(vertical = 6.dp), style = ts(14, color = W.Dim))
        Spacer(Modifier.height(36.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Name", Modifier.width(110.dp), style = ts(20, FontWeight.Bold))
            BasicTextField(n, { if (it.length <= 40) n = it }, singleLine = true, textStyle = ts(20), cursorBrush = SolidColor(W.Pink), modifier = Modifier.weight(1f))
        }
        Box(Modifier.fillMaxWidth().padding(top = 12.dp).height(1.dp).background(Color(0x33FFFFFF)))
    } }
}

@Composable
fun EditProfileRoute(onClose: () -> Unit) {
    var name by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { name = try { (Api.rpc("profile_stats") as? JSONObject)?.optString("name").orEmpty().ifBlank { Api.email.substringBefore("@") } } catch (e: Exception) { Api.email.substringBefore("@") } }
    val n = name ?: return
    EditProfile(n, onClose = onClose) { v -> scope.launch { try { Api.rpc("set_profile", JSONObject().put("p_name", v)) } catch (e: Exception) { }; onClose() } }
}
