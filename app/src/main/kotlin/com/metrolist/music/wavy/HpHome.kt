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
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.gestures.draggable
import androidx.compose.ui.zIndex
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

/** Home hero: a 3D stack of cards (spec measured on the reference: step .54 of card width, depth as scale, 14 deg turn, 6 deg lean, side cards dimmed), springs for fling and settle. Art and data are Wavy's own. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun HpHero(f: Feed?, pc: PlayerConnection?, onArt: (String?) -> Unit = {}, override: List<Track>? = null, badge: String = "FOR YOU", onPick: ((Int) -> Unit)? = null) {
    val sec = f?.let { hpSection(it) }
    val src: List<Track> = override ?: sec?.tracks ?: return
    val ttl = if (override != null) "Music" else sec?.title ?: ""
    val items = src.take(9)
    if (items.isEmpty()) return
    val n = items.size
    val pos = remember { androidx.compose.animation.core.Animatable(0f) }
    val sc = rememberCoroutineScope()
    val wide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 600
    val cur = pos.value.let { Math.round(it).coerceIn(0, n - 1) }
    LaunchedEffect(cur) { onArt(items.getOrNull(cur)?.cover) }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        val cardW = if (wide) 330.dp else maxWidth * 0.80f
        val cardH = cardW * 1.10f
        val stepPx = with(androidx.compose.ui.platform.LocalDensity.current) { cardW.toPx() * 0.54f }
        fun settle(target: Int, v: Float = 0f) { sc.launch {
            val spec = if (kotlin.math.abs(v) > 1800f) androidx.compose.animation.core.spring<Float>(0.76f, 460f) else if (kotlin.math.abs(v) < 300f) androidx.compose.animation.core.spring(0.82f, 205f) else androidx.compose.animation.core.spring(0.84f, 320f)
            pos.animateTo(target.coerceIn(0, n - 1).toFloat(), spec) } }
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.fillMaxWidth().height(cardH + 20.dp)
                .draggable(androidx.compose.foundation.gestures.rememberDraggableState { dx -> sc.launch { pos.snapTo((pos.value - dx / stepPx).coerceIn(-0.25f, n - 0.75f)) } }, androidx.compose.foundation.gestures.Orientation.Horizontal,
                    onDragStopped = { v -> val tgt = Math.round(pos.value - v / stepPx * 0.18f); settle(tgt, v) }), contentAlignment = Alignment.TopCenter) {
                (0 until n).sortedByDescending { kotlin.math.abs(it - pos.value) }.forEach { i ->
                    val t = items[i]
                    val nn = i - pos.value; val an = kotlin.math.abs(nn)
                    if (an < 3f) key(i) {
                        val active = an < 0.5f
                        Box(Modifier.size(cardW, cardH).zIndex(50f - an * 10f)
                            .graphicsLayer {
                                translationX = nn * stepPx
                                val k = (1f - 0.15f * an).coerceAtLeast(0.3f); scaleX = k; scaleY = k
                                if (!Reduce.on) { rotationY = -14f * nn; rotationZ = 6f * nn; cameraDistance = 15f * density }
                                alpha = if (an >= 2.5f) (3f - an) * 2f else 1f
                                shadowElevation = if (active) 28f else 10f; shape = RoundedCornerShape(40.dp); clip = true
                            }
                            .border(if (active) 1.5.dp else 1.dp, Color.White.copy(alpha = if (active) 0.24f else 0.08f), RoundedCornerShape(40.dp))
                            .pressScale().clickable { if (kotlin.math.abs(i - pos.value) < 0.5f) (onPick?.invoke(i) ?: playTracks(pc, src, i, ttl)) else settle(i) }) {
                            Cover(t.cover, 500.dp, 0, Modifier.fillMaxSize())
                            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Transparent, 0.25f to Color.Transparent, 0.55f to Color(0x66000000), 1f to Color(0xEB000000))))
                            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = (0.45f * an).coerceAtMost(0.45f))))
                            val ta = (1f - an * 2f).coerceIn(0f, 1f)
                            Box(Modifier.fillMaxSize().graphicsLayer { alpha = ta }) {
                                Text(badge, Modifier.padding(16.dp).glass(RoundedCornerShape(50)).padding(horizontal = 11.dp, vertical = 4.dp), style = ts(10, FontWeight.Bold).copy(letterSpacing = 1.sp))
                                Column(Modifier.align(Alignment.BottomStart).padding(start = 20.dp, bottom = 20.dp, end = 84.dp)) {
                                    Text(t.title, style = ts(22, FontWeight.Bold).copy(letterSpacing = (-0.4).sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text(t.artist, style = ts(13, FontWeight.Medium, Color(0xCCFFFFFF)), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Box(Modifier.align(Alignment.BottomEnd).padding(16.dp).size(48.dp).clip(CircleShape).background(Brush.verticalGradient(listOf(Color.White, Color(0xFFD4D4D4)))), contentAlignment = Alignment.Center) {
                                    Icon(painterResource(R.drawable.wavy_play), null, Modifier.size(22.dp), tint = Color.Black)
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Row(Modifier.clip(RoundedCornerShape(50)).background(Brush.linearGradient(listOf(Color(0x24FFFFFF), Color(0x0DFFFFFF), Color(0x1CFFFFFF)))).border(1.dp, Color(0x38FFFFFF), RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).clip(CircleShape).background(Color(0x1AFFFFFF)).pressScale().clickable { settle(cur - 1) }, contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.expand_more), null, Modifier.size(22.dp).graphicsLayer { rotationZ = 90f }, tint = Color.White) }
                Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    items.indices.forEach { i ->
                        val sel = i == cur
                        val w by androidx.compose.animation.core.animateDpAsState(if (sel) 18.dp else 6.dp, hpTween(280), label = "dot")
                        Box(Modifier.height(6.dp).width(w).clip(CircleShape).background(if (sel) Color.White else Color(0x66FFFFFF)))
                    }
                }
                Text("%02d / %02d".format(cur + 1, n), Modifier.padding(end = 10.dp), style = ts(12, FontWeight.Medium, Color(0xB3FFFFFF)))
                Box(Modifier.size(40.dp).clip(CircleShape).background(Color(0x1AFFFFFF)).pressScale().clickable { settle(cur + 1) }, contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.expand_more), null, Modifier.size(22.dp).graphicsLayer { rotationZ = -90f }, tint = Color.White) }
            }
            Spacer(Modifier.height(18.dp))
        }
    }
}

/** "Start listening" list: art, title, artist, the usual song menu. */
@Composable
fun HpStartListening(f: Feed, pc: PlayerConnection?) {
    val s = hpSection(f) ?: return
    val list = s.tracks.drop(6).ifEmpty { s.tracks }.take(8)
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Text("Jump into a session based on your tastes", Modifier.padding(start = 4.dp), style = ts(12, color = Color(0xB3FFFFFF)))
        Text(remember { val n = S.s("sess_name", "").ifBlank { S.s("guest_name", "") }.ifBlank { Api.email.substringBefore("@").takeIf { it.isNotBlank() && !it.startsWith("guest-") }.orEmpty() }.trim().substringBefore(" ").replaceFirstChar { it.uppercase() }; if (n.isBlank()) "Let's listen" else "Let's listen, $n" }, Modifier.padding(start = 4.dp, bottom = 10.dp), style = ts(22, FontWeight.Bold))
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


/** Music tab landing: pure black, the song cards stacked in the middle (same motion as the Home hero). Tapping the front card plays it and opens the reel. */
@Composable
fun MusicLanding(pc: PlayerConnection?, onSearch: () -> Unit, onOpen: () -> Unit) {
    var songs by remember { mutableStateOf(loadFeedCache(S.s("feed_langs", "Punjabi,Haryanvi"))) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        // retries every 6 s until songs arrive, so the tab fills itself once the network is back
        while (songs.size < 6) {
            try {
                val got = feedPage(S.s("feed_langs", "Punjabi,Haryanvi").split(",").filter { it.isNotBlank() }, 0, System.currentTimeMillis().toString())
                if (got.isNotEmpty()) { songs = got; failed = false } else failed = true
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { failed = true }
            if (songs.size < 6) kotlinx.coroutines.delay(6000)
        }
    }
    val scope = rememberCoroutineScope()
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Music", style = ts(28, FontWeight.Bold)); Spacer(Modifier.weight(1f))
            Box(Modifier.size(40.dp).clip(CircleShape).glass(CircleShape).pressScale().clickable { onSearch() }, contentAlignment = Alignment.Center) { Icon(painterResource(R.drawable.search), null, Modifier.size(20.dp), tint = Color.White) }
        }
        Box(Modifier.fillMaxSize().padding(bottom = 90.dp), contentAlignment = Alignment.Center) {
            if (songs.size >= 2) HpHero(null, pc, override = songs, badge = "PICKED", onPick = { i -> playTracks(pc, songs, i, "Music"); scope.launch { kotlinx.coroutines.delay(600); onOpen() } })
            else Text(if (failed) "Can't reach the music service. Retrying..." else "Finding songs for you...", style = ts(14, color = Color(0xB3FFFFFF)))
        }
    }
}
