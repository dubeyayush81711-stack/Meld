// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import androidx.compose.animation.*
import androidx.compose.foundation.*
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.gestures.draggable
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.metrolist.music.R

/** Side drawer that slides in from the left edge when the profile photo is tapped: profile, Recents, Updates, Party, Settings. */
@Composable
fun HpDrawer(open: Boolean, bd: com.kyant.backdrop.backdrops.LayerBackdrop?, name: String, onClose: () -> Unit, onProfile: () -> Unit, onRecents: () -> Unit, onParty: () -> Unit, onSettings: () -> Unit, onUpdates: () -> Unit = onSettings, onSearch: () -> Unit = {}) {
    androidx.activity.compose.BackHandler(enabled = open) { onClose() }
    Box(Modifier.fillMaxSize().zIndex(20f)) {
        AnimatedVisibility(open, enter = fadeIn(hpTween(260)), exit = fadeOut(hpTween(220))) {
            Box(Modifier.fillMaxSize().background(Color(0x99000000)).clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { onClose() })
        }
        var drag by remember { mutableStateOf(0f) }
        LaunchedEffect(open) { drag = 0f }
        val dragState = androidx.compose.foundation.gestures.rememberDraggableState { d -> drag = (drag + d).coerceAtMost(0f) }
        AnimatedVisibility(open, Modifier.align(Alignment.CenterStart), enter = slideInHorizontally(hpTween(300)) { -it } + fadeIn(hpTween(200)), exit = slideOutHorizontally(hpTween(260)) { -it } + fadeOut(hpTween(200))) {
            val wPx = with(androidx.compose.ui.platform.LocalDensity.current) { 285.dp.toPx() }
            Column(Modifier.fillMaxHeight().width(285.dp).graphicsLayer { translationX = drag }.draggable(dragState, androidx.compose.foundation.gestures.Orientation.Horizontal, onDragStopped = { v -> if (drag < -wPx * 0.3f || v < -900f) onClose() else drag = 0f }).then(if (bd != null) Modifier.backdropGlass(bd, androidx.compose.ui.graphics.RectangleShape).background(Color(0xCC000000)) else Modifier.background(Brush.verticalGradient(listOf(Color(0xFF0A0A0A), Color.Black, Color.Black)))).border(0.5.dp, Color(0x26FFFFFF)).statusBarsPadding().navigationBarsPadding().clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) {}.padding(vertical = 18.dp)) {
                Row(Modifier.fillMaxWidth().clickable { onClose(); onProfile() }.padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(46.dp).clip(CircleShape).background(W.Grad), contentAlignment = Alignment.Center) {
                        val av = rememberAvatar(androidx.compose.ui.platform.LocalContext.current)
                        if (av != null) androidx.compose.foundation.Image(av.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                        else Text(name.take(1).uppercase().ifEmpty { "W" }, style = ts(20, FontWeight.Bold))
                    }
                    Column(Modifier.padding(start = 12.dp)) { Text(name.ifBlank { "Wavy" }, style = ts(18, FontWeight.Bold), maxLines = 1); Text("View profile", style = ts(12, color = W.Dim)) }
                }
                Spacer(Modifier.height(14.dp))
                listOf(Triple("Search", R.drawable.search, onSearch), Triple("Recently played", R.drawable.history, onRecents), Triple("Listen together", R.drawable.group_outlined, onParty), Triple("See updates", R.drawable.update, onUpdates), Triple("Settings and privacy", R.drawable.settings, onSettings)).forEachIndexed { i, (t, ic, f) ->
                    HpPageIn(Modifier.fillMaxWidth(), delayMs = 60 + i * 45) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp).clip(RoundedCornerShape(16.dp)).background(Color(0x0AFFFFFF)).border(1.dp, Color(0x1AFFFFFF), RoundedCornerShape(16.dp)).pressScale().clickable { onClose(); f() }.padding(horizontal = 12.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(painterResource(ic), null, Modifier.size(22.dp), tint = Color.White)
                            Text(t, Modifier.padding(start = 16.dp).weight(1f), style = ts(16, FontWeight.SemiBold))
                            if (false) Text("New", Modifier.padding(end = 8.dp).clip(RoundedCornerShape(50)).background(Color(0x26FFFFFF)).padding(horizontal = 8.dp, vertical = 2.dp), style = ts(10, FontWeight.SemiBold))
                            Icon(painterResource(R.drawable.arrow_forward), null, Modifier.size(18.dp), tint = Color(0x80FFFFFF))
                        }
                    }
                }
            }
        }
    }
}
