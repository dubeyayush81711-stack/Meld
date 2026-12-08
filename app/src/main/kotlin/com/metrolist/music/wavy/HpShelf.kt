// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.collectIsDraggedAsState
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.music.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Per-page section switches, written by the Edit sheet at the end of each page. All default ON except the heroes (OFF). */
object PageFlags {
    private val states = HashMap<String, MutableState<Boolean>>()
    private fun keyOf(page: String, id: String) = "sec_" + page + "_" + id
    fun sec(page: String, id: String, def: Boolean = true): MutableState<Boolean> =
        states.getOrPut(keyOf(page, id)) { mutableStateOf(S.b(keyOf(page, id), def)) }
    fun set(page: String, id: String, v: Boolean, def: Boolean = true) {
        val st = sec(page, id, def); if (st.value != v) { st.value = v }
        S.put(keyOf(page, id), v)
    }
    fun on(page: String, id: String, def: Boolean = true): Boolean = sec(page, id, def).value
    /** a flag that already has its own stored key (keeps earlier choices working) */
    fun onKey(key: String, def: Boolean = true): MutableState<Boolean> = states.getOrPut(key) { mutableStateOf(S.b(key, def)) }
    fun setKey(key: String, v: Boolean, def: Boolean = true) { val st = onKey(key, def); if (st.value != v) { st.value = v }; S.put(key, v) }
}

data class EditRow(val id: String, val label: String, val desc: String, val def: Boolean = true, val fullKey: String? = null)

/** The small pill at the very end of a page's scroll: opens that page's Edit sheet. */
@Composable
fun EditPageButton(label: String, onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 8.dp), contentAlignment = Alignment.Center) {
        Row(Modifier.glass(RoundedCornerShape(50), 0.8f).pressScale().clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.settings), null, Modifier.size(15.dp), tint = Color(0xCCFFFFFF))
            Spacer(Modifier.width(8.dp))
            Text(label, style = ts(13, FontWeight.Medium, Color(0xE6FFFFFF)))
        }
    }
}

/** One Edit sheet per page: hero switch plus a switch for every section. Lives at the screen root so a list reload or scroll never closes it. */
@Composable
fun EditPageSheet(page: String, title: String, rows: List<EditRow>, onClose: () -> Unit) {
    ShowSheet(onClose) { close ->
        androidx.activity.compose.BackHandler { close() }
        Box(Modifier.fillMaxSize().background(Color(0x99000000)).clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) { close() }) {
            Column(Modifier.align(Alignment.BottomCenter).widthIn(max = 560.dp).fillMaxWidth().glassPanel(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).clickable(enabled = false) {}.navigationBarsPadding().padding(bottom = 16.dp)) {
                Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 10.dp, bottom = 6.dp).size(width = 44.dp, height = 4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x55FFFFFF)))
                Text(title, Modifier.padding(horizontal = 22.dp, vertical = 10.dp), style = ts(20, FontWeight.SemiBold))
                Text("Switches apply to this page right away.", Modifier.padding(horizontal = 22.dp).padding(bottom = 6.dp), style = ts(13, color = W.Dim))
                rows.forEach { r ->
                    val st = if (r.fullKey != null) PageFlags.onKey(r.fullKey, r.def) else PageFlags.sec(page, r.id, r.def)
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp).glass(RoundedCornerShape(16.dp), 0.8f).pressScale().clickable { val v = !st.value; if (r.fullKey != null) PageFlags.setKey(r.fullKey, v, r.def) else PageFlags.set(page, r.id, v, r.def) }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(end = 16.dp)) { Text(r.label, style = ts(16, FontWeight.Medium)); if (r.desc.isNotBlank()) Text(r.desc, style = ts(12, color = Color(0xFFB9B2C4))) }
                        Switch2(st.value)
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }
}

/** A cover bent like a curved page: vertical slices, each turned a little more towards the edges (measured from the reference spec: about +/- 26 degrees). */
@Composable
fun CurvedCover(url: String?, w: androidx.compose.ui.unit.Dp, h: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier, slices: Int = 9, bend: Float = 25.7f) {
    if (Reduce.on) { Box(modifier.size(w, h).clip(RoundedCornerShape(14.dp))) { coil3.compose.AsyncImage(url, null, Modifier.fillMaxSize().background(Color(0xFF1E1E22)), contentScale = ContentScale.Crop) }; return }
    val sliceW = w / slices
    Row(modifier.size(w, h)) {
        for (i in 0 until slices) {
            val t = (i / (slices - 1f)) * 2f - 1f
            val shape = when (i) {
                0 -> RoundedCornerShape(topStart = 14.dp, bottomStart = 14.dp)
                slices - 1 -> RoundedCornerShape(topEnd = 14.dp, bottomEnd = 14.dp)
                else -> RectangleShape
            }
            Box(Modifier.width(sliceW).fillMaxHeight().graphicsLayer {
                rotationY = -t * bend
                cameraDistance = 18f * density
                this.shape = shape; clip = true
            }) {
                coil3.compose.AsyncImage(url, null, Modifier.requiredWidth(w).fillMaxHeight().offset(x = -(sliceW * i)).background(Color(0xFF1E1E22)), contentScale = ContentScale.Crop)
                // soft shading so the curve reads as round, not faceted
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = kotlin.math.abs(t) * 0.28f }.background(Color.Black))
            }
        }
    }
}

/**
 * The featured shelf hero (audiobooks: standing books; podcasts: curved landscape cards), measured from the design spec:
 * a rounded box with a radial wash in the current cover's colour, a small caps label and counter at the top,
 * a giant faint word behind the cards, chevrons on the sides, an OPEN tag on the centre card and a hint at the bottom.
 * Data and art are Wavy's own.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun CoverFlowHero(
    items: List<Pod>,
    watermark: String,
    label: String,
    hint: String,
    landscape: Boolean,
    onOpen: (Pod) -> Unit,
) {
    if (items.size < 2) return
    val st = rememberPagerState { items.size }
    val cur = st.currentPage.coerceIn(0, items.size - 1)
    val sc = rememberCoroutineScope()
    val wide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 600
    val tint by rememberArtTint(items[cur].art)
    val base = if (tint.alpha > 0.01f) tint else Color(0xFF3A3A42)
    val deep = androidx.compose.ui.graphics.lerp(base, Color.Black, 0.62f)
    BoxWithConstraints(
        Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 6.dp)
            .height(if (landscape) (if (wide) 480.dp else 380.dp) else (if (wide) 540.dp else 430.dp))
            .clip(RoundedCornerShape(24.dp))
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(24.dp))
            .drawBehind {
                val w = size.width; val h = size.height
                drawRect(Brush.radialGradient(
                    0f to base.copy(alpha = 0.68f), 0.56f to deep.copy(alpha = 0.94f), 1f to Color(0xFF0C0C10),
                    center = androidx.compose.ui.geometry.Offset(w * 0.28f, h * 0.44f), radius = kotlin.math.max(w, h) * 1.1f))
                drawRect(Brush.radialGradient(listOf(base.copy(alpha = 0.24f), Color.Transparent), center = androidx.compose.ui.geometry.Offset(w * 0.30f, h * 0.48f), radius = w * 0.62f))
            }
    ) {
        val cw = maxWidth
        // the giant faint word behind the cards
        Text(watermark, Modifier.align(Alignment.TopCenter).padding(top = if (wide) 40.dp else 46.dp).graphicsLayer { alpha = 0.12f },
            style = ts((cw.value * 0.14f).toInt(), FontWeight.Black).copy(letterSpacing = (-2).sp), maxLines = 1, softWrap = false)
        // top strip: small caps label + current name, counter on the right
        Row(Modifier.fillMaxWidth().align(Alignment.TopCenter).padding(horizontal = 20.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label.uppercase(), style = ts(11, FontWeight.SemiBold, Color(0xB3FFFFFF)).copy(letterSpacing = 2.4.sp))
            Text("  \u00B7  " + items[cur].name, Modifier.weight(1f), style = ts(11, color = Color(0x73FFFFFF)), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("%02d / %02d".format(cur + 1, items.size), style = ts(11, FontWeight.Medium, Color(0x80FFFFFF)))
        }
        val cardW = if (landscape) kotlin.math.min(cw.value * (if (wide) 0.56f else 0.66f), 560f).dp else if (wide) 230.dp else 190.dp
        val cardH = if (landscape) cardW * 9f / 16f else cardW * 1.5f
        val pagerH = cardH + if (landscape) 30.dp else 36.dp
        Box(Modifier.fillMaxWidth().align(Alignment.Center).padding(top = 30.dp)) {
            val drag by st.interactionSource.collectIsDraggedAsState()
            LaunchedEffect(drag, items.size) {
                if (!drag && !Reduce.on) while (true) { delay(4500); if (items.size > 1) st.animateScrollToPage((st.currentPage + 1) % items.size, animationSpec = hpTween(700)) }
            }
            HorizontalPager(st, Modifier.fillMaxWidth().height(pagerH),
                contentPadding = PaddingValues(horizontal = (cw - cardW) / 2),
                pageSpacing = if (landscape) 14.dp else (-46).dp,
                flingBehavior = androidx.compose.foundation.pager.PagerDefaults.flingBehavior(state = st, pagerSnapDistance = androidx.compose.foundation.pager.PagerSnapDistance.atMost(4), snapAnimationSpec = androidx.compose.animation.core.spring(0.85f, 160f))) { i ->
                val off = ((st.currentPage - i) + st.currentPageOffsetFraction)
                val a = kotlin.math.abs(off).coerceAtMost(2.2f)
                Box(Modifier.size(cardW, pagerH).zIndex(10f - a).graphicsLayer {
                    if (!Reduce.on) {
                        if (landscape) {
                            rotationY = (-off * 34f).coerceIn(-62f, 62f)
                            cameraDistance = 14f * density
                            val k = 1f - 0.14f * a; scaleX = k; scaleY = k
                            alpha = 1f - 0.30f * a
                        } else {
                            rotationY = (off * 46f).coerceIn(-64f, 64f)
                            rotationX = (Math.tanh(off.toDouble()) * 6.0).toFloat()
                            cameraDistance = 14f * density
                            val k = 1f - 0.15f * a; scaleX = k; scaleY = k
                            alpha = 1f - 0.26f * a
                            translationY = 12f * a * density
                            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f)
                        }
                    }
                }.pressScale().clickable { if (i == cur) onOpen(items[i]) else sc.launch { st.animateScrollToPage(i, animationSpec = hpTween(420)) } }, contentAlignment = Alignment.TopCenter) {
                    if (landscape) {
                        CurvedCover(items[i].art, cardW, cardH)
                        Box(Modifier.size(cardW, cardH).clip(RoundedCornerShape(14.dp)).graphicsLayer { alpha = (a * 0.45f).coerceAtMost(0.5f) }.background(Color.Black))
                    } else {
                        Box {
                            Cover(items[i].art, cardW, 12, Modifier.size(cardW, cardH).graphicsLayer { shadowElevation = if (a < 0.5f) 34f else 10f; shape = RoundedCornerShape(12.dp); clip = true })
                            // page edges on the right side of the book
                            Row(Modifier.align(Alignment.CenterEnd).offset(x = 5.dp).height(cardH - 6.dp), horizontalArrangement = Arrangement.spacedBy(1.dp)) { repeat(3) { Box(Modifier.width(1.5.dp).fillMaxHeight().background(Color(0x66FFFFFF))) } }
                            Box(Modifier.size(cardW, cardH).clip(RoundedCornerShape(12.dp)).graphicsLayer { alpha = (a * 0.45f).coerceAtMost(0.5f) }.background(Color.Black))
                            if (i == cur) Text("OPEN", Modifier.align(Alignment.BottomEnd).padding(10.dp).glass(RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 4.dp), style = ts(9, FontWeight.Bold).copy(letterSpacing = 1.6.sp))
                        }
                    }
                }
            }
            listOf(-1 to Alignment.CenterStart, 1 to Alignment.CenterEnd).forEach { (d, al) ->
                Box(Modifier.align(al).padding(horizontal = 10.dp).size(44.dp).glass(CircleShape).pressScale().clickable { sc.launch { st.animateScrollToPage(((cur + d) % items.size + items.size) % items.size, animationSpec = hpTween(420)) } }, contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.expand_more), null, Modifier.size(22.dp).graphicsLayer { rotationZ = if (d < 0) 90f else -90f }, tint = Color.White) }
            }
        }
        // centre card's title and author, under the shelf
        Column(Modifier.fillMaxWidth().align(Alignment.BottomCenter).padding(bottom = 34.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            key(cur) {
                val inA = remember { androidx.compose.animation.core.Animatable(0f) }
                LaunchedEffect(Unit) { inA.animateTo(1f, androidx.compose.animation.core.tween(420, easing = HpEase)) }
                Column(Modifier.graphicsLayer { alpha = inA.value; translationY = (1f - inA.value) * 14f * density }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(items[cur].name, Modifier.padding(horizontal = 24.dp), style = ts(if (landscape) 16 else 15, FontWeight.SemiBold), textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (items[cur].author.isNotBlank()) Text(items[cur].author, style = ts(12, color = Color(0x99FFFFFF)), textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Text(hint, Modifier.fillMaxWidth().align(Alignment.BottomCenter).padding(bottom = 14.dp), style = ts(11, FontWeight.Medium, Color(0x80FFFFFF)), textAlign = TextAlign.Center)
    }
}
