// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.animateFloat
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
import com.wavy.music.R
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
        // one shape for every sheet (Sheet.kt): part-way open, scrolls inside itself, clear of the system bar
        WavySheet({ close() }, maxFraction = 0.68f, header = {
            SheetTitle(title)
            Text("Switches apply to this page right away.", Modifier.padding(horizontal = 22.dp).padding(bottom = 6.dp), style = ts(13, color = W.Dim))
        }) {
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
    val nI = items.size
    // endless ring: a huge virtual page count starting in the middle, items repeat
    val st = androidx.compose.runtime.key(nI) { rememberPagerState(initialPage = nI * 500) { nI * 1000 } }
    val cur = st.currentPage % nI
    val sc = rememberCoroutineScope()
    val wide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= Breakpoints.MEDIUM
    val tint by rememberArtTint(items[cur].art)
    val base = if (tint.alpha > 0.01f) tint else Color(0xFF3A3A42)
    val deep = androidx.compose.ui.graphics.lerp(base, Color.Black, 0.62f)
    BoxWithConstraints(
        Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 6.dp)
            .height(if (landscape) (if (wide) 440.dp else 320.dp) else (if (wide) 480.dp else 410.dp))
            // Ayush Dec 9: the hero sits on the app's own background, no red / cover-tint panel
    ) {
        val cw = maxWidth
        // Ayush Dec 9: only the cover ring and the title stay (no label, counter, watermark, arrows or hint)
        val cardW = if (landscape) kotlin.math.min(cw.value * (if (wide) 0.36f else 0.56f), 360f).dp else if (wide) 230.dp else 190.dp
        val cardH = if (landscape) cardW else cardW * 1.5f
        // portrait carries the book's tilt room (14dp above it) and two lines of title below, so the page is taller than
        // the card by enough for both
        val pagerH = cardH + if (landscape) 30.dp else 62.dp
        Box(Modifier.fillMaxWidth().align(Alignment.TopCenter).padding(top = 14.dp)) {
            val drag by st.interactionSource.collectIsDraggedAsState()
            LaunchedEffect(drag, items.size) {
                if (!drag && !Reduce.on) while (true) { delay(3200); if (items.size > 1) st.animateScrollToPage(st.currentPage + 1, animationSpec = hpTween(900)) }
            }
            HorizontalPager(st, Modifier.fillMaxWidth().height(pagerH), beyondViewportPageCount = 2,
                contentPadding = PaddingValues(horizontal = (cw - cardW) / 2),
                pageSpacing = if (landscape) 14.dp else (-46).dp,
                flingBehavior = androidx.compose.foundation.pager.PagerDefaults.flingBehavior(state = st, pagerSnapDistance = androidx.compose.foundation.pager.PagerSnapDistance.atMost(4), snapAnimationSpec = androidx.compose.animation.core.spring(0.85f, 160f))) { pi ->
                val i = pi % nI
                val off = ((st.currentPage - pi) + st.currentPageOffsetFraction)
                val a = kotlin.math.abs(off).coerceAtMost(2.2f)
                Box(Modifier.size(cardW, pagerH).zIndex(10f - a).graphicsLayer {
                    if (!Reduce.on) {
                        if (landscape) {
                            // ring: the cards sit on a circle and the whole ring turns as it swipes (Ayush: "round round ghoom raha")
                            val th = (off * 50f).coerceIn(-100f, 100f); val rad = Math.toRadians(th.toDouble())
                            val ringR = cardW.value * 0.95f * density
                            translationX = off * (cardW.value + 14f) * density - (ringR * Math.sin(rad)).toFloat()
                            rotationY = (-th * 0.8f).coerceIn(-65f, 65f)
                            cameraDistance = 14f * density
                            val depth = Math.cos(rad).toFloat().coerceIn(0.2f, 1f)
                            val k = 0.45f + 0.55f * depth * depth; scaleX = k; scaleY = k
                            alpha = (0.3f + 0.7f * depth).coerceIn(0f, 1f)
                        } else {
                            val k = 1f - 0.21f * a; scaleX = k; scaleY = k
                            alpha = 1f - 0.22f * a
                            translationY = 10f * a * density
                        }
                    }
                }.pressScale().clickable { if (pi == st.currentPage) onOpen(items[i]) else sc.launch { st.animateScrollToPage(pi, animationSpec = hpTween(420)) } }, contentAlignment = Alignment.TopCenter) {
                    if (landscape) {
                        CurvedCover(items[i].art, cardW, cardH)
                        Box(Modifier.size(cardW, cardH).clip(RoundedCornerShape(14.dp)).graphicsLayer { alpha = (a * 0.45f).coerceAtMost(0.5f) }.background(Color.Black))
                    } else {
                        // real 3D book (Book3D): turns with the ring, leans toward a finger while pressed, sways a little at rest
                        val src = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                        val down by src.collectIsPressedAsState()
                        val lean by androidx.compose.animation.core.animateFloatAsState(if (down) -10f else 0f, androidx.compose.animation.core.spring(0.7f, 260f), label = "lean")
                        val sway by androidx.compose.animation.core.rememberInfiniteTransition(label = "sway").animateFloat(-3f, 3f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(3600, easing = androidx.compose.animation.core.FastOutSlowInEasing), androidx.compose.animation.core.RepeatMode.Reverse), label = "swayV")
                        val signed = ((pi - st.currentPage) - st.currentPageOffsetFraction)   // right of centre = positive
                        val yaw = 16f + (signed * -30f).coerceIn(-70f, 70f) + lean + (if (a < 0.5f) sway else 0f)
                        // The book is drawn into a canvas and tilted, so its top edge leaves the canvas and the pager
                        // clipped it: the centre card's artwork and title were cut at the top edge (main, 17 Dec). The
                        // canvas now sits a little inside the page and the title follows it, which gives the tilt room
                        // without shrinking the card on the phone.
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(top = 14.dp)) {
                            Book3D(items[i].art, yaw, 7f - (if (down) 4f else 0f), Modifier.size(cardW, cardH).graphicsLayer { val lift = if (down) 1.05f else 1f; scaleX = lift; scaleY = lift }.clickable(interactionSource = src, indication = null) { if (pi == st.currentPage) onOpen(items[i]) else sc.launch { st.animateScrollToPage(pi, animationSpec = hpTween(420)) } })
                            Text(items[i].name, Modifier.width(cardW).padding(top = 4.dp), style = ts(12, FontWeight.SemiBold, Color.White.copy(alpha = (1f - 0.45f * a).coerceIn(0.3f, 1f))), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        // centre card's title and author, under the shelf
        if (landscape) Column(Modifier.fillMaxWidth().align(Alignment.BottomCenter).padding(bottom = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            key(cur) {
                val inA = remember { androidx.compose.animation.core.Animatable(0f) }
                LaunchedEffect(Unit) { inA.animateTo(1f, androidx.compose.animation.core.tween(420, easing = HpEase)) }
                Column(Modifier.graphicsLayer { alpha = inA.value; translationY = (1f - inA.value) * 14f * density }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(items[cur].name, Modifier.padding(horizontal = 24.dp), style = ts(if (landscape) 16 else 15, FontWeight.SemiBold), textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (items[cur].author.isNotBlank()) Text(items[cur].author, style = ts(12, color = Color(0x99FFFFFF)), textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
