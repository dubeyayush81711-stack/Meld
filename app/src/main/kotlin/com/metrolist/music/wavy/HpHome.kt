// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.metrolist.music.R
import com.metrolist.music.playback.PlayerConnection
import kotlinx.coroutines.launch

private fun hpSection(f: Feed): Section? =
    f.sections.firstOrNull { it.type == "made_for_you" && it.tracks.isNotEmpty() } ?: f.sections.firstOrNull { it.type == "trending" && it.tracks.isNotEmpty() }

/** Home hero: tilted carousel cards, "FOR YOU" chip, play button and a prev / dots / next pill (layout and motion copied from the reference, art and data are Wavy's own). */
@Composable
fun HpHero(f: Feed, pc: PlayerConnection?, onArt: (String?) -> Unit = {}) {
    val s = hpSection(f) ?: return
    val items = s.tracks.take(6)
    if (items.isEmpty()) return
    val st = rememberPagerState { items.size }
    val sc = rememberCoroutineScope()
    val wide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 600
    LaunchedEffect(st.currentPage) { onArt(items.getOrNull(st.currentPage)?.cover) }
    Column(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        HorizontalPager(st, Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = if (wide) 120.dp else 44.dp), pageSpacing = 14.dp) { p ->
            val t = items[p]
            val off = ((st.currentPage - p) + st.currentPageOffsetFraction).coerceIn(-1f, 1f)
            Box(Modifier.fillMaxWidth().then(if (wide) Modifier.height(300.dp) else Modifier.aspectRatio(1f))
                .graphicsLayer {
                    if (!Reduce.on) { val a = kotlin.math.abs(off); scaleX = 1f - 0.08f * a; scaleY = 1f - 0.08f * a; rotationY = -off * 14f; cameraDistance = 14f * density; alpha = 1f - 0.35f * a }
                }
                .clip(RoundedCornerShape(28.dp)).pressScale().clickable { playTracks(pc, s.tracks, p, s.title) }) {
                Cover(t.cover, 400.dp, 0, Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color(0xE6000000))))
                Text("FOR YOU", Modifier.padding(14.dp).glass(RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 4.dp), style = ts(10, FontWeight.Bold))
                Column(Modifier.align(Alignment.BottomStart).padding(start = 18.dp, bottom = 16.dp, end = 80.dp)) {
                    Text(t.title, style = ts(22, FontWeight.Bold), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(t.artist, style = ts(14, color = Color(0xCCFFFFFF)), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box(Modifier.align(Alignment.BottomEnd).padding(14.dp).size(52.dp).clip(CircleShape).background(Color.White), contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.wavy_play), null, Modifier.size(24.dp), tint = Color.Black)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.glass(RoundedCornerShape(50)).padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(32.dp).clip(CircleShape).clickable { sc.launch { st.animateScrollToPage((st.currentPage - 1).coerceAtLeast(0), animationSpec = hpTween(340)) } }, contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.expand_more), null, Modifier.size(20.dp).graphicsLayer { rotationZ = 90f }, tint = Color.White) }
            Row(Modifier.padding(horizontal = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                items.indices.forEach { i ->
                    val sel = i == st.currentPage
                    val w by androidx.compose.animation.core.animateDpAsState(if (sel) 18.dp else 6.dp, hpTween(280), label = "dot")
                    Box(Modifier.height(6.dp).width(w).clip(CircleShape).background(if (sel) Color.White else Color(0x66FFFFFF)))
                }
            }
            Box(Modifier.size(32.dp).clip(CircleShape).clickable { sc.launch { st.animateScrollToPage((st.currentPage + 1).coerceAtMost(items.size - 1), animationSpec = hpTween(340)) } }, contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.expand_more), null, Modifier.size(20.dp).graphicsLayer { rotationZ = -90f }, tint = Color.White) }
        }
        Spacer(Modifier.height(18.dp))
    }
}

/** "Start listening" list: art, title, artist, the usual song menu. */
@Composable
fun HpStartListening(f: Feed, pc: PlayerConnection?) {
    val s = hpSection(f) ?: return
    val list = s.tracks.drop(6).ifEmpty { s.tracks }.take(8)
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Text("Jump into a session based on your tastes", Modifier.padding(start = 4.dp), style = ts(12, color = Color(0xB3FFFFFF)))
        Text("Start listening", Modifier.padding(start = 4.dp, bottom = 10.dp), style = ts(22, FontWeight.Bold))
        list.chunked(2).forEachIndexed { r, pair ->
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEachIndexed { c, t ->
                    val i = r * 2 + c
                    Row(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).glass(RoundedCornerShape(14.dp), 0.7f).pressScale().clickable { playTracks(pc, list, i, "Start listening") }.padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Cover(t.cover, 48.dp, 10)
                        Column(Modifier.padding(start = 8.dp).weight(1f)) {
                            Text(t.title, style = ts(13, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(t.artist, style = ts(11, color = Color(0xB3FFFFFF)), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
    Spacer(Modifier.height(18.dp))
}

/** Library "+" bottom sheet: Create playlist, Import playlist (the account connect flow), Start a Jam (Wavy's Party room). */
@Composable
fun HpCreateSheet(onClose: () -> Unit, onNew: () -> Unit, onImport: () -> Unit, onJam: () -> Unit) {
    ShowSheet(onClose) { close ->
        androidx.activity.compose.BackHandler { close() }
        Box(Modifier.fillMaxSize().background(Color(0x99000000)).clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) { close() }) {
            Column(Modifier.align(Alignment.BottomCenter).widthIn(max = 560.dp).fillMaxWidth().glassPanel(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).clickable(enabled = false) {}.navigationBarsPadding().padding(bottom = 16.dp)) {
                Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 10.dp, bottom = 6.dp).size(width = 44.dp, height = 4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x55FFFFFF)))
                Text("Create", Modifier.padding(horizontal = 22.dp, vertical = 10.dp), style = ts(20, FontWeight.SemiBold))
                listOf(Triple("Create playlist", "Make a new playlist.", onNew), Triple("Import playlist", "Bring in playlists from a connected account.", onImport), Triple("Start a Jam", "Open a Party room and listen together.", onJam)).forEach { (t, d, f) ->
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).glass(RoundedCornerShape(18.dp), 0.8f).pressScale().clickable { close(); f() }.padding(16.dp)) {
                        Text(t, style = ts(17, FontWeight.SemiBold)); Text(d, style = ts(13, color = Color(0xFFB9B2C4))) }
                }
            }
        }
    }
}
