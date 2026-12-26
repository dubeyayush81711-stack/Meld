// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.CoroutineStart
import android.content.Intent
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.json.JSONArray
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import dev.chrisbanes.haze.hazeSource
import androidx.compose.runtime.*
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.palette.graphics.Palette
import coil3.compose.AsyncImage
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.wavy.music.R
import com.wavy.music.playback.PlayerConnection
import kotlinx.coroutines.delay

fun fmt(ms: Long): String { val s = (ms / 1000).coerceAtLeast(0); return "%d:%02d".format(s / 60, s % 60) }

/**
 * Player style, from the community screenshot he forwarded on 17 Dec (settings > player style > classic, with the top
 * centre empty and "now playing" wanted there). Three looks of our own, not a copy of anyone's artwork:
 * wavy is the glass player he has now, classic is flat and plain, modern puts a vinyl disc behind the cover.
 */
fun playerStyle(): String = CiOpen.style ?: S.s("player_style", "").ifBlank { "wavy" }
fun playerStyleLabel(): String = when (playerStyle()) { "classic" -> "Classic"; "modern" -> "Modern"; else -> "Wavy" }

/** How much of the width the artwork takes on the player: s leaves room around it, m is the size it opens with today, l is edge to edge. */
fun playerCoverSize(): String = S.s("player_cover", "").ifBlank { "m" }

/** The player backdrop picked from a 3-dot menu (Ayush Dec 4): tint is the unchanged default; falls back to the older Display toggle. */
fun playerBgMode(): String = S.s("player_bg", "").ifBlank { if (S.b("player_cover_bg")) "cover" else "tint" }
fun playerBgLabel(): String = when (playerBgMode()) { "black" -> "Plain black"; "ambient" -> "Ambient light"; "cover" -> "Song cover"; else -> "Colour tint" }

/** Small chooser shown from both 3-dot menus: plain black, ambient light that moves with the song, or the cover as the background. */
@Composable
fun PlayerBgPicker(onClose: () -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        Column(Modifier.widthIn(max = 340.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Color(0xFF17171B)).padding(vertical = 8.dp)) {
            Text("Player background", Modifier.padding(horizontal = 20.dp, vertical = 12.dp), style = ts(17, FontWeight.Bold))
            listOf("tint" to "Colour tint", "black" to "Plain black", "ambient" to "Ambient light", "cover" to "Song cover").forEach { (k, label) ->
                val on = playerBgMode() == k
                Row(Modifier.fillMaxWidth().clickable { S.put("player_bg", k); S.put("player_cover_bg", k == "cover"); onClose() }.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(18.dp).clip(CircleShape).border(2.dp, if (on) W.Pink else Color(0x66FFFFFF), CircleShape).then(if (on) Modifier.background(W.Pink, CircleShape) else Modifier))
                    Text(label, Modifier.padding(start = 14.dp), style = ts(15, if (on) FontWeight.SemiBold else FontWeight.Medium))
                }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable
fun PlayerScreen(pc: PlayerConnection, onClose: () -> Unit) {
    val pBackdrop = com.kyant.backdrop.backdrops.rememberLayerBackdrop()
    val ctx = LocalContext.current
    val meta by pc.mediaMetadata.collectAsState()
    val playing by pc.isPlaying.collectAsState()
    val shuffle by pc.shuffleModeEnabled.collectAsState()
    val qTitle by pc.queueTitle.collectAsState()
    val m = meta
    val style = playerStyle()
    val coverSize = playerCoverSize()
    // Classic draws no glass at all: every control that is a glass pill in the other two styles is plain here.
    fun pg(shape: androidx.compose.ui.graphics.Shape): Modifier = if (style == "classic") Modifier else Modifier.glass(shape)
    // The disc keeps its angle across tracks (remembered here, not keyed on the song) and only turns while a song is
    // really playing: paused, reduced motion, or any other style leaves it still where it stopped.
    val discAngle = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(playing, style) {
        if (style != "modern" || !playing || Reduce.on) return@LaunchedEffect
        var last = 0L
        while (true) {
            androidx.compose.runtime.withFrameNanos { now ->
                if (last != 0L) discAngle.floatValue = (discAngle.floatValue + (now - last) / 1_000_000_000f * 9f) % 360f
                last = now
            }
        }
    }
    var pos by remember { mutableLongStateOf(0L) }
    var drag by remember { mutableStateOf<Float?>(null) }
    var showQueue by remember { mutableStateOf(false) }
    // one clean cross-fade between the player and Playing Next: the two views are never both visible at full strength
    val qA by androidx.compose.animation.core.animateFloatAsState(if (showQueue) 1f else 0f, (if (hpEnh()) androidx.compose.animation.core.tween(420, easing = androidx.compose.animation.core.CubicBezierEasing(0.22f, 1f, 0.36f, 1f)) else androidx.compose.animation.core.tween(220)), label = "qA")
    var showAdv by remember { mutableStateOf(false) }
    var showOpts by remember { mutableStateOf(false) }
    var showEq by remember { mutableStateOf(false) }
    // CI only: open the queue or the equalizer directly. Both sit behind a tap at the bottom of a long scrolling
    // player, which the harness could not reach at any of the four sizes (16 Dec), so it asks by route instead.
    androidx.compose.runtime.LaunchedEffect(com.wavy.music.wavy.CiOpen.tick.intValue) {
        when (com.wavy.music.wavy.CiOpen.sheet) {
            "queue" -> showQueue = true
            "eq" -> showEq = true
        }
    }
    val scroll = rememberScrollState()
    var fullLy by remember { mutableStateOf<List<LyricLine>?>(null) }
    // One lyric document at a time (he photographed two songs' lyrics side by side, 16 Dec). The overlay holds the
    // lines it was opened with, so it closes the moment the track changes: a stale document can never sit on screen
    // next to the new track's lyrics.
    val lyTrackId = pc.mediaMetadata.collectAsState().value?.id
    LaunchedEffect(lyTrackId) { if (fullLy != null) fullLy = null }
    // A small cover on the left with the song's own words beside it, controls under them (Ayush, 2 Dec). Fetched
    // quietly for the song that is playing, once per song. A song with no timed words keeps the big cover exactly as
    // it is today, so nothing on this page is ever an empty box pretending to be lyrics.
    var sideLy by remember { mutableStateOf<List<LyricLine>?>(null) }
    LaunchedEffect(lyTrackId) {
        sideLy = null
        val id = lyTrackId ?: return@LaunchedEffect
        val mm = m ?: return@LaunchedEffect
        sideLy = try {
            fetchLyrics(ctx, id, mm.title, mm.artists.joinToString { it.name }, mm.duration ?: 0, mm.album?.title).filter { it.t >= 0 }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { emptyList() }
        // one line per song, so his own phone can say whether the words actually arrived for what he played
        com.wavy.music.wavy.WavyLog.i("WavyLyrics", "side lyrics id=" + id + " lines=" + (sideLy?.size ?: 0))
    }
    val scope = rememberCoroutineScope()
    LaunchedEffect(m?.id) { while (true) { pos = pc.player.currentPosition; delay(if (pc.player.isPlaying) 400 else 1000) } }
    // start a song at its best part: the number is already cached for anything heard once, and a song the listener
    // asked to hear in full is left alone
    LaunchedEffect(m?.id) {
        val mm = m ?: return@LaunchedEffect
        val id = mm.id
        if (id.isBlank()) return@LaunchedEffect
        // Off by default (Main, 17 Dec): a fresh track starts at 0:00, and starting at the best part is something he
        // turns on. It used to be on, which is why songs he had heard before appeared to begin partway in.
        if (!S.b("hook_play", false)) return@LaunchedEffect
        if (Hook.isPlayFull(id)) return@LaunchedEffect
        val known = Hook.cached(ctx, id)
        if (known != null) {
            if (pc.player.currentPosition < 2_500) {
                pc.seekTo(known)
                android.util.Log.i("WavyHook", "start " + id + " at " + known + "ms (cached)")
            }
            return@LaunchedEffect
        }
        // nothing cached yet: work it out once in the background, then use it next time this song plays
        val track = Track(id, mm.title, mm.artists.joinToString { it.name }, mm.thumbnailUrl, mm.duration, null, null)
        val ms = try { Hook.of(ctx, track) } catch (e: Exception) { return@LaunchedEffect }
        if (pc.player.currentPosition < 2_500 && ms > 4_000) {
            pc.seekTo(ms)
            android.util.Log.i("WavyHook", "start " + id + " at " + ms + "ms (just worked out)")
        }
    }
    val dur = pc.player.duration.takeIf { it > 0 } ?: ((m?.duration ?: 0) * 1000L)
    // the colours belong to the song, not to the screen: a song that has been seen before shows its own tint at once,
    // and a new song always recomputes (the old key was the thumbnail url alone, which left the first tint in place)
    var tint by remember { mutableStateOf(Color(0xFF55091F)) }
    var tint2 by remember { mutableStateOf(Color(0xFF3A0A1E)) }
    LaunchedEffect(m?.id, m?.thumbnailUrl) {
        val u = m?.thumbnailUrl
        if (u.isNullOrBlank()) {
            // no artwork on this one: back to the plain player colour instead of wearing the last song's tint
            tint = Color(0xFF55091F); tint2 = Color(0xFF3A0A1E)
            android.util.Log.i("WavyTint", "song=" + (m?.id ?: "-") + " has no artwork, plain tint")
            return@LaunchedEffect
        }
        val key = "tint_" + (m?.id ?: "")
        val cached = S.s(key)
        if (cached.contains(",")) {
            val parts = cached.split(",")
            parts.getOrNull(0)?.toIntOrNull()?.let { tint = Color(it) }
            parts.getOrNull(1)?.toIntOrNull()?.let { tint2 = Color(it) }
        }
        try {
            // the decode and the palette run off the frame thread: doing it inline made the player take a beat to appear (Ayush, Dec 11)
            val p = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                val r = ctx.imageLoader.execute(ImageRequest.Builder(ctx).data(u).allowHardware(false).build())
                val bmp = r.image?.toBitmap() ?: return@withContext null
                Palette.from(bmp).generate()
            } ?: return@LaunchedEffect
            val c = p.getDominantColor(p.getMutedColor(0xFF55091F.toInt()))
            val hsv = FloatArray(3); android.graphics.Color.colorToHSV(c, hsv)
            hsv[2] = hsv[2].coerceIn(0.45f, 0.72f); hsv[1] = hsv[1].coerceAtLeast(0.35f)
            tint = Color(android.graphics.Color.HSVToColor(hsv))
            val c2 = p.getVibrantColor(p.getLightMutedColor(c)); val h2 = FloatArray(3); android.graphics.Color.colorToHSV(c2, h2)
            h2[2] = h2[2].coerceIn(0.35f, 0.6f); h2[1] = h2[1].coerceIn(0.25f, 0.6f)
            tint2 = Color(android.graphics.Color.HSVToColor(h2))
            try { S.put(key, tint.toArgb().toString() + "," + tint2.toArgb().toString()) } catch (_: Exception) { }
            android.util.Log.i("WavyTint", "song=" + (m?.id ?: "-") + " tint=#" + Integer.toHexString(android.graphics.Color.HSVToColor(hsv)) + " tint2=#" + Integer.toHexString(android.graphics.Color.HSVToColor(h2)))
        } catch (e: Exception) { android.util.Log.i("WavyTint", "palette failed for " + (m?.id ?: "-") + ": " + (e.message ?: "?")) }
    }
    val bg by androidx.compose.animation.animateColorAsState(tint, tween(240), label = "bg")
    val bg2 by androidx.compose.animation.animateColorAsState(tint2, tween(260), label = "bg2")
    val coverBg = boolPref("player_cover_bg", false)
    val bgMode = playerBgMode()
    // "black" swaps only the backdrop; everything above it (glass, text, art) is identical to the default tint look
    // Classic is a flat look of its own: the song's colour is still there, but only as a whisper at the top of a dark
    // screen, with no radial glow and no glass anywhere on the controls.
    val bgBrush = when {
        bgMode == "black" -> Brush.verticalGradient(listOf(Color(0xFF101010), Color(0xFF0A0A0A), Color(0xFF050505)))
        style == "classic" -> Brush.verticalGradient(listOf(bg.copy(alpha = 0.34f).compositeOver(Color(0xFF0B0B0D)), Color(0xFF08080A), Color(0xFF050506)))
        else -> Brush.verticalGradient(listOf(bg, bg.copy(alpha = 0.55f).compositeOver(W.Base), W.Base))
    }
    // the player follows the finger when pulled down, then closes into the mini player past 160 px, or springs back
    val pullY = remember { androidx.compose.animation.core.Animatable(0f) }
    val pullScope = rememberCoroutineScope()
    // the content column scrolls and eats vertical drags, so the pull-down is also caught as leftover scroll at the top (works from the art area and anywhere on the page)
    val sheetOpenNow by rememberUpdatedState(showQueue || showOpts || showAdv || fullLy != null)
    val closeNow by rememberUpdatedState(onClose)
    val pullNsc = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: androidx.compose.ui.geometry.Offset, source: NestedScrollSource): androidx.compose.ui.geometry.Offset {
                if (pullY.value > 0f && available.y < 0f) { val n = (pullY.value + available.y).coerceAtLeast(0f); val used = n - pullY.value; pullScope.launch(start = CoroutineStart.UNDISPATCHED) { pullY.snapTo(n) }; return androidx.compose.ui.geometry.Offset(0f, used) }
                return androidx.compose.ui.geometry.Offset.Zero
            }
            override fun onPostScroll(consumed: androidx.compose.ui.geometry.Offset, available: androidx.compose.ui.geometry.Offset, source: NestedScrollSource): androidx.compose.ui.geometry.Offset {
                if (!sheetOpenNow && available.y > 0f && source == NestedScrollSource.Drag) { val n = pullY.value + available.y; pullScope.launch(start = CoroutineStart.UNDISPATCHED) { pullY.snapTo(n) }; return androidx.compose.ui.geometry.Offset(0f, available.y) }
                return androidx.compose.ui.geometry.Offset.Zero
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (pullY.value > 0f) { if (pullY.value > 160f || available.y > 1800f) closeNow() else pullY.animateTo(0f, androidx.compose.animation.core.spring(0.8f, 400f)); return available }
                return Velocity.Zero
            }
        }
    }
    WatchLensBudget()
    val playerBackdrop = androidx.compose.ui.graphics.rememberGraphicsLayer()
    val lensOn = GlassBlur.active && CanBlur && LensBudget.allowed && pullY.value == 0f
    val sheetHaze = dev.chrisbanes.haze.rememberHazeState()
    Box(Modifier.fillMaxSize().semantics { contentDescription = "wavy-player" }.nestedScroll(pullNsc)
        .pointerInput(Unit) { detectTapGestures { if (S.b("beh_bg_tap_close", false) && !(showQueue || showOpts || showAdv || showEq || fullLy != null)) onClose() } }
        .graphicsLayer { translationY = pullY.value; val f = (pullY.value / 900f).coerceIn(0f, 1f); scaleX = 1f - 0.14f * f; scaleY = 1f - 0.14f * f; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f); shape = androidx.compose.foundation.shape.RoundedCornerShape((28f * f).dp); clip = f > 0f; alpha = (1f - pullY.value / 1400f).coerceIn(0.4f, 1f) }.background(bgBrush)
        .pointerInput(showQueue || showOpts || showAdv || fullLy != null) { if (!(showQueue || showOpts || showAdv || fullLy != null)) detectVerticalDragGestures(
            onDragEnd = { if (pullY.value > 160f) onClose() else pullScope.launch { pullY.animateTo(0f, androidx.compose.animation.core.spring(0.8f, 400f)) } },
            onDragCancel = { pullScope.launch { pullY.animateTo(0f) } }
        ) { _, d -> pullScope.launch { pullY.snapTo((pullY.value + d).coerceAtLeast(0f)) } } }) {
        // everything under the sheets is one blur source, so the 3-dot sheets frost the real player
        Box(Modifier.fillMaxSize().hazeSource(sheetHaze)) {
        // Record only the backdrop, never the controls that replay it. This avoids recursive layers.
        Box(Modifier.fillMaxSize().layerBackdrop(pBackdrop).then(if (lensOn) Modifier.drawWithContent {
            playerBackdrop.record { this@drawWithContent.drawContent() }; drawLayer(playerBackdrop)
        } else Modifier).background(bgBrush).then(if (bgMode == "black" || style == "classic") Modifier else Modifier.background(Brush.radialGradient(listOf(bg2.copy(alpha = 0.55f), Color.Transparent), center = androidx.compose.ui.geometry.Offset(900f, 1500f), radius = 1100f)).background(Brush.radialGradient(listOf(bg.copy(alpha = 0.5f), Color.Transparent), center = androidx.compose.ui.geometry.Offset(100f, 300f), radius = 900f)).grain())) {
            // the theme background (a chosen photo or the theme's own art) is the base, not a lid over the cover:
            // it used to be drawn last, which hid the song cover completely whenever a wallpaper was set
            WallpaperLayer("player")
            // Display toggle (Ayush 5:43): the cover itself as the background, dimmed so text stays readable.
            // Crossfaded on the cover URL, so a new song brings its own backdrop in smoothly instead of swapping it.
            if ((bgMode == "cover" || coverBg.value) && !Reduce.on) {
                // keyed on the song, not only its url: a song with no cover used to leave the previous one on screen
                androidx.compose.animation.Crossfade(m?.id to hiRes(m?.thumbnailUrl), animationSpec = androidx.compose.animation.core.tween(280), label = "coverBg") { key ->
                    val u = key.second
                    if (u != null) AsyncImage(u, null, Modifier.fillMaxSize().graphicsLayer { alpha = 0.62f }, contentScale = ContentScale.Crop)
                    else Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(bg, bg2))))
                }
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x22000000), 0.55f to Color(0x66000000), 1f to Color(0xCC000000))))
            }
            // Song videos setting: the music video plays behind the player (muted, synced to the audio), dimmed so the controls stay readable
            val pVideo = boolPref("reel_video", false)
            if (pVideo.value && m?.id != null && !Reduce.on) {
                StreamVideo(m.id, pc, Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x80000000), 0.5f to Color(0x66000000), 1f to Color(0xCC000000))))
            }
            // ambient light: the same moving colour glow the reel uses, calmer while paused
            if (bgMode == "ambient" && !Reduce.on) ReelGlow(bg, if (playing) 1f else 0.4f)
        }
        CompositionLocalProvider(LocalLensSource provides (if (lensOn) playerBackdrop else null)) {
        Column(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - qA; val sc = if (hpEnh()) 1f - 0.04f * qA else 1f; scaleX = sc; scaleY = sc }.then(if (androidx.compose.ui.platform.LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }) Modifier.padding(horizontal = androidx.compose.ui.platform.LocalConfiguration.current.let { if (it.screenWidthDp >= 900) ((it.screenWidthDp - 1040) / 2).coerceAtLeast(40).dp else 40.dp }) else Modifier).then(androidx.compose.ui.platform.LocalConfiguration.current.let { if (it.screenWidthDp >= Breakpoints.MEDIUM && it.screenWidthDp <= it.screenHeightDp) Modifier.padding(horizontal = ((it.screenWidthDp - 600) / 2).dp) else Modifier }).then(if ((showOpts || showAdv || fullLy != null) && !Reduce.on && !GlassBlur.full) Modifier.blur(20.dp) else Modifier).windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)).statusBarsPadding().navigationBarsPadding().verticalScroll(scroll).padding(horizontal = 14.dp)) {
            Box(Modifier.fillMaxWidth().height(36.dp).pointerInput(Unit) { detectTapGestures { showQueue = false } }.pointerInput(Unit) { var dy = 0f; detectVerticalDragGestures(onDragStart = { dy = 0f }, onVerticalDrag = { c, d -> c.consume(); dy += d }, onDragEnd = { if (dy > 40f) showQueue = false }, onDragCancel = { }) }, contentAlignment = Alignment.TopCenter) { Box(Modifier.padding(top = if (androidx.compose.ui.platform.LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }) 4.dp else 8.dp).size(44.dp, 5.dp).clip(RoundedCornerShape(50)).background(Color(0x66FFFFFF))) }
            Row(Modifier.fillMaxWidth().padding(vertical = if (androidx.compose.ui.platform.LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }) 4.dp else 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.wi_down), null, Modifier.size(44.dp).then(pg(CircleShape)).clickable(onClick = onClose).padding(7.dp), tint = Color.White)
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Now playing", style = ts(11, color = Color(0xCCFFFFFF)), maxLines = 1)
                    Text(qTitle ?: "Wavy", style = ts(14, FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.size(44.dp))   // the "..." menu lives on the title row now, like his reference
            }
            FocusPill()
            Spacer(Modifier.height(10.dp))
            // Apple Music behaviour: the art shrinks a little when paused and springs back to full size on play
            val artScale by androidx.compose.animation.core.animateFloatAsState(if (playing) 1f else 0.88f, androidx.compose.animation.core.spring(0.55f, 260f), label = "artScale")
            val land = androidx.compose.ui.platform.LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }
            val artRadius = if (style == "classic") 8.dp else 22.dp
            val artBlock: @Composable (Modifier) -> Unit = { am ->
            Box(am.graphicsLayer { scaleX = artScale; scaleY = artScale }) {
                // Modern: a vinyl disc the same size as the artwork sits behind it and is pushed right, so a slice of
                // disc shows past the cover's edge and the disc peeks above and below it. It turns while the song plays
                // and holds its angle when it stops, so it never snaps back to the top between tracks.
                if (style == "modern") {
                    // the disc is the cover's own size, not the whole block: a record that is bigger than its sleeve
                    // reads as a circle behind a square, which is what the first capture showed
                    Box(Modifier.fillMaxWidth(0.86f).aspectRatio(1f).align(Alignment.CenterEnd).graphicsLayer { rotationZ = discAngle.floatValue }.clip(CircleShape).background(Color(0xFF0D0A10))) {
                        AsyncImage(hiRes(m?.thumbnailUrl), null, Modifier.fillMaxSize().graphicsLayer { alpha = 0.92f }, contentScale = ContentScale.Crop)
                        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                            val r = size.minDimension / 2f
                            for (i in 1..8) drawCircle(Color(0x33000000), radius = r * (0.50f + 0.058f * i), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.3f))
                        }
                        Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color.Transparent, Color(0x66000000)))))
                    }
                }
                Box(Modifier.align(Alignment.CenterStart).fillMaxWidth(if (style == "modern") 0.86f else 1f).aspectRatio(1f).shadow(28.dp, RoundedCornerShape(artRadius), ambientColor = Color.Black, spotColor = Color.Black)) {
                    androidx.compose.animation.Crossfade(hiRes(m?.thumbnailUrl), animationSpec = androidx.compose.animation.core.tween(300), label = "art") { u -> AsyncImage(u, null, Modifier.fillMaxSize().clip(RoundedCornerShape(artRadius)).background(W.Card), contentScale = ContentScale.Crop) }
                }
            }
            }
            val titleBlock: @Composable () -> Unit = {
            val xId = m?.id ?: ""
            val deArrowOn = S.b("dearrow_on", false); val rydOn = S.b("ryd_on", false)
            val betterT by produceState<String?>(null, xId, deArrowOn) { value = null; if (deArrowOn && xId.isNotEmpty()) value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { YtExtras.betterTitle(xId) } }
            val dislikeN by produceState<Long?>(null, xId, rydOn) { value = null; if (rydOn && xId.isNotEmpty()) value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { YtExtras.dislikes(xId) } }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    androidx.compose.animation.Crossfade(com.wavy.music.wavy.CiOpen.title ?: betterT ?: m?.title ?: "", animationSpec = androidx.compose.animation.core.tween(250), label = "tt") { tt -> Text(tt, style = ts(22, FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.basicMarquee()) }
                    Text((m?.artists?.joinToString { it.name } ?: "") + (dislikeN?.let { "  \u00B7  ${YtExtras.compact(it)} dislikes" } ?: ""), style = ts(16, color = Color(0xFFD6CCD3)), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                // like and add-to-playlist live inside this menu now (Ayush Dec 4: "sab 3dot me dal dena")
                Icon(painterResource(R.drawable.wi_dots), "Player options", Modifier.padding(start = 12.dp).size(44.dp).then(pg(CircleShape)).clickable { showOpts = true }.padding(10.dp), tint = Color.White)
            }
            }
            // seek bar: elapsed on the left, REMAINING on the right like the reference player Ayush sent (Dec 4)
            val seekBlock: @Composable () -> Unit = {
            var w by remember { mutableIntStateOf(1) }
            val frac = drag ?: (pos.toFloat() / dur.coerceAtLeast(1)).coerceIn(0f, 1f)
            AppleBar(frac, onSeekTo = { pc.seekTo((it * dur).toLong()) }, onDrag = { drag = it })
            Row(Modifier.fillMaxWidth()) {
                Text(fmt((frac * dur).toLong()), style = ts(12, color = Color(0xFFD6CCD3))); Spacer(Modifier.weight(1f)); Text("-" + fmt(dur - (frac * dur).toLong()), style = ts(12, color = Color(0xFFD6CCD3)))
            }
            }
            // Reference look (Ayush Dec 4): three big WHITE glass buttons - previous, pause, next. Shuffle and repeat
            // live in the player options sheet now, and there is no volume slider row (he asked for it gone).
            val controlsBlock: @Composable () -> Unit = {
            // Landscape phones are short: slightly smaller transport buttons so the whole column fits without scrolling.
            val cSide = if (land) 56.dp else 64.dp
            val cMain = if (land) 76.dp else 88.dp
            val cGap = if (land) 24.dp else 28.dp
            Row(Modifier.fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally).padding(vertical = if (land) 2.dp else 6.dp).padding(horizontal = if (land) 20.dp else 26.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                Icon(painterResource(R.drawable.ap_rew), "Previous song", Modifier.size(cSide).clip(CircleShape).clickable { pc.seekToPrevious() }.padding(6.dp), tint = Color.White)
                Spacer(Modifier.width(cGap))
                // the ring is gone (Ayush, 17 Dec): the tap target keeps its size, and a faint scrim under the icon does
                // the contrast work the glass circle used to do, so a light cover cannot swallow a white play button
                Box(Modifier.size(cMain).then(if (hpEnh() && style != "classic") Modifier.glass(CircleShape) else Modifier).clip(CircleShape).clickable { pc.togglePlayPause() }.padding(10.dp)) { androidx.compose.animation.Crossfade(playing, animationSpec = androidx.compose.animation.core.tween(160), label = "pp") { pl -> Icon(painterResource(if (pl) R.drawable.ap_pause else R.drawable.ap_play), if (pl) "Pause" else "Play", Modifier.fillMaxSize(), tint = Color.White) } }
                Spacer(Modifier.width(cGap))
                Icon(painterResource(R.drawable.ap_ff), "Next song", Modifier.size(cSide).clip(CircleShape).clickable { pc.seekToNext() }.padding(6.dp), tint = Color.White)
            }
            }
            // Ayush 12:16 landscape reference: big art on the left, title/seek/controls stacked on the right
            // A tablet held upright gets the same two-column player as a phone on its side (Ayush, 2 Dec): cover on the
            // left, words and controls on the right, instead of one wide cover stretched across the middle.
            val cfgNow = androidx.compose.ui.platform.LocalConfiguration.current
            val tabletUp = !land && cfgNow.screenWidthDp >= Breakpoints.MEDIUM
            if (land || tabletUp) {
                // cover size also sets how much room the art takes in landscape, where the height is what is scarce
                val ahMul = when (coverSize) { "s" -> 0.82f; "l" -> 1.08f; else -> 1f }
                val hCap = ((cfgNow.screenHeightDp - 250).coerceAtLeast(150)) * ahMul
                // upright, the height is plentiful and the width is not, so the cover is capped by half the width
                val ah = (if (tabletUp) minOf(hCap, cfgNow.screenWidthDp * 0.5f - 60f) else hCap).toInt().coerceAtLeast(140)
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { artBlock(Modifier.sizeIn(maxWidth = ah.dp, maxHeight = ah.dp).fillMaxWidth().aspectRatio(1f)) }
                    Column(Modifier.weight(1f).padding(start = 22.dp)) {
                        titleBlock()
                        Spacer(Modifier.height(10.dp))
                        seekBlock()
                        Spacer(Modifier.height(6.dp))
                        controlsBlock()
                    }
                }
                Spacer(Modifier.height(6.dp))
            } else {
                // Cover size from Appearance. Medium is exactly the size the player has always opened with, so nobody
                // who never opens the setting sees the player change.
                val wideArt = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= Breakpoints.MEDIUM
                val side = sideLy
                if (side != null && side.isNotEmpty()) {
                    // cover small on the left, the words on the right, controls under them (Ayush, 2 Dec). Tapping the
                    // words opens the full lyrics page, so the small view is a window, not a dead end.
                    val sci = side.indexOfLast { it.t in 0..(pos - LyricOff.ms) }.coerceAtLeast(0)
                    Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(0.38f)) { artBlock(Modifier.fillMaxWidth().aspectRatio(1f)) }
                        Box(Modifier.weight(0.62f).padding(start = 18.dp).clickable { fullLy = side }) { LyricsView(side, sci, pos, 0, Modifier.fillMaxWidth()) }
                    }
                    Spacer(Modifier.height(22.dp))
                } else {
                val artMod = when (coverSize) {
                    "s" -> Modifier.fillMaxWidth(if (wideArt) 0.62f else 0.66f)
                    "l" -> Modifier.fillMaxWidth(if (wideArt) 0.94f else 1f).padding(horizontal = if (wideArt) 0.dp else 6.dp)
                    else -> if (wideArt) Modifier.fillMaxWidth(0.82f) else Modifier.fillMaxWidth().padding(horizontal = 30.dp)
                }
                artBlock(if (wideArt) artMod.align(Alignment.CenterHorizontally) else artMod)
                Spacer(Modifier.height(26.dp))
                }
                titleBlock()
                Spacer(Modifier.height(22.dp))
                seekBlock()
                Spacer(Modifier.height(10.dp))
                controlsBlock()
                Spacer(Modifier.height(20.dp))
            }
            Spacer(Modifier.height(if (land) 8.dp else 24.dp))
            // bottom row like his reference: lyrics left, output/cast in the middle, queue on the right
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                val dev by WavyFx.device
                Icon(painterResource(R.drawable.lyrics), "Lyrics", Modifier.size(44.dp).then(pg(CircleShape)).clickable {
                    val mm = m ?: return@clickable
                    scope.launch {
                        val l = fetchLyrics(ctx, mm.id, mm.title, mm.artists.joinToString { it.name }, mm.duration ?: 0, mm.album?.title)
                        fullLy = l
                    }
                }.padding(10.dp), tint = Color.White)
                Row(Modifier.then(pg(RoundedCornerShape(50))).clickable {
                    val ok = try { ctx.startActivity(Intent("com.android.settings.panel.action.MEDIA_OUTPUT").putExtra("com.android.settings.panel.extra.PACKAGE_NAME", ctx.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true } catch (e: Exception) { false }
                    if (!ok) try { ctx.startActivity(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { }
                }.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(if (dev.first == "earbuds") R.drawable.bluetooth else R.drawable.cast), null, Modifier.size(22.dp), tint = if (dev.first == "earbuds") W.Pink else Color.White)
                    Text(dev.second, Modifier.padding(start = 8.dp), style = ts(13, FontWeight.Medium, if (dev.first == "earbuds") W.Pink else Color(0xFFE9E4EE)), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
                Icon(painterResource(R.drawable.wi_queue), "Queue", Modifier.size(44.dp).then(pg(CircleShape)).clickable { showQueue = true }.padding(10.dp), tint = Color.White)
            }
            if (m != null) PlayerDetails(pc, m.id, m.title, m.artists.joinToString { it.name }, m.artists.map { it.name to it.id }, m.thumbnailUrl, m.album?.title, (m.duration ?: 0)) { fullLy = it }
        }
        } // player backdrop lens provider
        // sticky bar when scrolled
        if (scroll.value > 900 && m != null) Row(Modifier.fillMaxWidth().background(GlassBar).statusBarsPadding().padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(m.title, style = ts(16, FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(m.artists.joinToString { it.name }, style = ts(13, color = Color(0xFFD6CCD3)), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            var miniLiked by remember(m.id) { mutableStateOf(S.b("liked_${m.id}")) }
            Icon(painterResource(if (miniLiked) R.drawable.wi_heart_filled else R.drawable.wi_heart), null, Modifier.size(30.dp).clickable { val want = !miniLiked; miniLiked = want; S.put("liked_${m.id}", want); scope.launch { val ok = if (want) likeTrack(m.id) else unlikeTrack(m.id); if (!ok) { miniLiked = !want; S.put("liked_${m.id}", !want) } } }, tint = if (miniLiked) W.Pink else Color.White)
            Spacer(Modifier.width(16.dp))
            Icon(painterResource(if (playing) R.drawable.wavy_pause else R.drawable.wavy_play), null, Modifier.size(30.dp).clickable { if (pc.player.isPlaying) pc.player.pause() else pc.player.play() }, tint = Color.White)
        }
        }
        fullLy?.let { FullLyrics(pc, m?.title ?: "", m?.artists?.joinToString { it.name } ?: "", it, m?.thumbnailUrl) { fullLy = null } }
        // in-player queue state (Ayush Dec 4 reference): tapping the queue icon swaps the art view for Playing Next,
        // no sheet, the per-song colour background keeps animating behind it
        if (showQueue || qA > 0.01f) {
            val p = pc.player
            val idx by pc.currentMediaItemIndex.collectAsState()
            var qN by remember { mutableIntStateOf(0) }
            var lockQ by remember { mutableStateOf(S.b("queue_locked")) }
            val hapQ = androidx.compose.ui.platform.LocalHapticFeedback.current
            val items = remember(idx, qN) { (0 until p.mediaItemCount).map { p.getMediaItemAt(it) } }
            // No surface of its own: the queue sits on the player's own backdrop, so opening it never swaps the
                // cover-derived colour for a neutral black, and closing it cannot flash a different colour either.
                Column(Modifier.fillMaxSize().graphicsLayer { alpha = qA; val enhQ = hpEnh(); translationY = if (enhQ) (1f - qA) * 36.dp.toPx() else 0f; val sc = if (enhQ) 0.97f + 0.03f * qA else 1f; scaleX = sc; scaleY = sc }.pointerInput(Unit) { detectTapGestures { showQueue = false } }.windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)).statusBarsPadding().navigationBarsPadding().then(if (androidx.compose.ui.platform.LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }) Modifier.padding(horizontal = androidx.compose.ui.platform.LocalConfiguration.current.let { if (it.screenWidthDp >= 900) ((it.screenWidthDp - 1040) / 2).coerceAtLeast(40).dp else 40.dp }) else Modifier).then(androidx.compose.ui.platform.LocalConfiguration.current.let { if (it.screenWidthDp >= Breakpoints.MEDIUM && it.screenWidthDp <= it.screenHeightDp) Modifier.padding(horizontal = ((it.screenWidthDp - 600) / 2).dp) else Modifier }).padding(horizontal = 22.dp).semantics { contentDescription = "wavy-queue" }) {
                Box(Modifier.align(Alignment.CenterHorizontally).padding(top = if (androidx.compose.ui.platform.LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }) 4.dp else 8.dp).size(44.dp, 5.dp).clip(RoundedCornerShape(50)).background(Color(0x66FFFFFF)))
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Cover(hiRes(m?.thumbnailUrl), 42.dp, 10)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(m?.title ?: "", style = ts(15, FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(m?.artists?.joinToString { it.name } ?: "", style = ts(12, color = Color(0xFFD6CCD3)), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Icon(painterResource(R.drawable.wi_dots), "Player options", Modifier.size(40.dp).glass(CircleShape).clickable { showOpts = true }.padding(9.dp), tint = Color.White)
                }
                var autoQ by com.wavy.music.utils.rememberPreference(com.wavy.music.constants.AutoLoadMoreKey, true)
                Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Playing Next", Modifier.weight(1f), style = ts(22, FontWeight.Bold))
                    var shufQ by remember { mutableStateOf(p.shuffleModeEnabled) }
                    var repQ by remember { mutableIntStateOf(p.repeatMode) }
                    Icon(painterResource(R.drawable.shuffle), "Shuffle", Modifier.padding(end = 8.dp).size(36.dp).clip(CircleShape).then(if (shufQ) Modifier.background(W.Pink, CircleShape) else Modifier.glass(CircleShape)).clickable { p.shuffleModeEnabled = !shufQ; shufQ = !shufQ }.padding(8.dp), tint = Color.White)
                    Icon(painterResource(if (repQ == 1) R.drawable.repeat_one else R.drawable.repeat), "Repeat", Modifier.padding(end = 8.dp).size(36.dp).clip(CircleShape).then(if (repQ != 0) Modifier.background(W.Pink, CircleShape) else Modifier.glass(CircleShape)).clickable { p.repeatMode = when (repQ) { 0 -> 2; 2 -> 1; else -> 0 }; repQ = p.repeatMode }.padding(8.dp), tint = Color.White)
                    Icon(painterResource(if (lockQ) R.drawable.lock else R.drawable.lock_open), if (lockQ) "Queue locked" else "Queue unlocked", Modifier.padding(end = 8.dp).size(36.dp).clip(CircleShape).then(if (lockQ) Modifier.background(W.Pink, CircleShape) else Modifier.glass(CircleShape)).clickable { lockQ = !lockQ; S.put("queue_locked", lockQ) }.padding(8.dp), tint = Color.White)
                    // Endless queue switch moved to its own labelled row below
                }
                Row(Modifier.fillMaxWidth().padding(bottom = 10.dp).clickable { autoQ = !autoQ }, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text("Endless queue", style = ts(16, FontWeight.Medium)); Text("Keeps adding songs related to what is playing, in your languages, with no repeats.", style = ts(12, color = Color(0xFFB9B2C4))) }
                    Switch2(autoQ)
                }
                var dragIdx by remember { mutableIntStateOf(-1) }
                val dragDy = remember { androidx.compose.animation.core.Animatable(0f) }
                val qScope = rememberCoroutineScope()
                val rowPx = with(androidx.compose.ui.platform.LocalDensity.current) { 60.dp.toPx() }
                val dragTarget = if (dragIdx >= 0) (dragIdx + Math.round(dragDy.value / rowPx)).coerceIn(0, items.size - 1) else -1
                Box(Modifier.weight(1f)) {
                    LazyColumn(Modifier.fillMaxSize(), flingBehavior = hpFling()) {
                        itemsIndexed(items, key = { i, it -> it.mediaId + "#" + i }) { i, it ->
                            if (i < idx) return@itemsIndexed
                            val now = i == idx
                            // rows slide out of the way while you drag, and the dropped row springs into its exact slot
                            val shiftY by androidx.compose.animation.core.animateDpAsState(if (dragIdx >= 0 && i != dragIdx) when {
                                dragTarget > dragIdx && i in (dragIdx + 1)..dragTarget -> (-60).dp
                                dragTarget in 0..(dragIdx - 1) && i in dragTarget until dragIdx -> 60.dp
                                else -> 0.dp
                            } else 0.dp, androidx.compose.animation.core.spring(0.85f, 380f), label = "qshift")
                            Row(Modifier.fillMaxWidth().height(60.dp).zIndex(if (dragIdx == i) 1f else 0f).graphicsLayer { translationY = if (dragIdx == i) dragDy.value else shiftY.toPx(); alpha = if (dragIdx == i) 0.85f else 1f }.then(if (now || dragIdx == i) Modifier.background(Color(0x22FFFFFF)) else Modifier).pointerInput(i, items.size, lockQ) { if (!lockQ) detectDragGesturesAfterLongPress(onDragStart = { hapQ.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); dragIdx = i; qScope.launch { dragDy.snapTo(0f) } }, onDrag = { c, d -> c.consume(); qScope.launch { dragDy.snapTo(dragDy.value + d.y) } }, onDragEnd = { val to = (i + Math.round(dragDy.value / rowPx)).coerceIn(0, items.size - 1); qScope.launch { dragDy.animateTo((to - i) * rowPx, Motion.settle<Float>()); if (to != i) { p.moveMediaItem(i, to); qN++ }; dragIdx = -1; dragDy.snapTo(0f) } }, onDragCancel = { qScope.launch { dragDy.animateTo(0f, Motion.settle<Float>()); dragIdx = -1 } }) }.clickable { p.seekTo(i, 0); p.play() }.padding(end = 4.dp, top = 7.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                                Cover(it.mediaMetadata.artworkUri?.toString(), 46.dp, 8)
                                Column(Modifier.weight(1f).padding(horizontal = 13.dp)) {
                                    Text(it.mediaMetadata.title?.toString() ?: "", style = ts(15, FontWeight.SemiBold, if (now) W.Pink else Color.White), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(it.mediaMetadata.artist?.toString() ?: "", style = ts(12, color = W.Dim), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                if (lockQ) Icon(painterResource(R.drawable.lock), null, Modifier.padding(horizontal = 12.dp).size(18.dp), tint = W.Dim) else Text("\u2261", Modifier.pointerInput(i, items.size) { detectDragGestures(
                                    onDragStart = { dragIdx = i; qScope.launch { dragDy.snapTo(0f) } },
                                    onDrag = { c, d -> c.consume(); qScope.launch { dragDy.snapTo(dragDy.value + d.y) } },
                                    onDragEnd = { val to = (i + Math.round(dragDy.value / rowPx)).coerceIn(0, items.size - 1); qScope.launch { dragDy.animateTo((to - i) * rowPx, Motion.settle<Float>()); if (to != i) { p.moveMediaItem(i, to); qN++ }; dragIdx = -1; dragDy.snapTo(0f) } },
                                    onDragCancel = { qScope.launch { dragDy.animateTo(0f, Motion.settle<Float>()); dragIdx = -1 } }) }.padding(horizontal = 12.dp, vertical = 8.dp), style = ts(22, color = W.Dim))
                            }
                        }
                    }
                    // list fades out softly at the bottom
                    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(28.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.0f)))))
                }
                val qFrac = drag ?: (pos.toFloat() / dur.coerceAtLeast(1)).coerceIn(0f, 1f)
                AppleBar(qFrac, onSeekTo = { pc.seekTo((it * dur).toLong()) }, onDrag = { drag = it })
                Row(Modifier.fillMaxWidth()) {
                    Text(fmt((qFrac * dur).toLong()), style = ts(12, color = Color(0xFFD6CCD3))); Spacer(Modifier.weight(1f)); Text("-" + fmt(dur - (qFrac * dur).toLong()), style = ts(12, color = Color(0xFFD6CCD3)))
                }
                Row(Modifier.fillMaxWidth().padding(top = 19.dp, bottom = 51.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    Icon(painterResource(R.drawable.ap_rew), "Previous song", Modifier.size(64.dp).clip(CircleShape).clickable { pc.seekToPrevious() }.padding(6.dp), tint = Color.White)
                    Spacer(Modifier.width(28.dp))
                    Box(Modifier.size(88.dp).then(if (hpEnh()) Modifier.glass(CircleShape) else Modifier).clip(CircleShape).clickable { pc.togglePlayPause() }.padding(10.dp)) { androidx.compose.animation.Crossfade(playing, animationSpec = androidx.compose.animation.core.tween(160), label = "ppq") { pl -> Icon(painterResource(if (pl) R.drawable.ap_pause else R.drawable.ap_play), if (pl) "Pause" else "Play", Modifier.fillMaxSize(), tint = Color.White) } }
                    Spacer(Modifier.width(28.dp))
                    Icon(painterResource(R.drawable.ap_ff), "Next song", Modifier.size(64.dp).clip(CircleShape).clickable { pc.seekToNext() }.padding(6.dp), tint = Color.White)
                }
                Row(Modifier.fillMaxWidth().padding(bottom = 28.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.lyrics), "Lyrics", Modifier.size(44.dp).then(pg(CircleShape)).clickable {
                        val mm = m ?: return@clickable
                        scope.launch {
                            val l = fetchLyrics(ctx, mm.id, mm.title, mm.artists.joinToString { it.name }, mm.duration ?: 0, mm.album?.title)
                            fullLy = l
                        }
                    }.padding(10.dp), tint = Color.White)
                    val devQ by WavyFx.device
                    Row(Modifier.then(pg(RoundedCornerShape(50))).clickable {
                        val ok = try { ctx.startActivity(Intent("com.android.settings.panel.action.MEDIA_OUTPUT").putExtra("com.android.settings.panel.extra.PACKAGE_NAME", ctx.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true } catch (e: Exception) { false }
                        if (!ok) try { ctx.startActivity(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { }
                    }.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(painterResource(if (devQ.first == "earbuds") R.drawable.bluetooth else R.drawable.cast), null, Modifier.size(22.dp), tint = if (devQ.first == "earbuds") W.Pink else Color.White)
                        Text(devQ.second, Modifier.padding(start = 8.dp), style = ts(13, FontWeight.Medium, if (devQ.first == "earbuds") W.Pink else Color(0xFFE9E4EE)), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                    Icon(painterResource(R.drawable.wi_queue), "Close queue", Modifier.size(44.dp).clip(CircleShape).background(W.Pink, CircleShape).clickable { showQueue = false }.padding(10.dp), tint = Color.White)
                }
            }
        }
        androidx.compose.runtime.CompositionLocalProvider(LocalSheetHaze provides sheetHaze) {
        // a stream that will not load says so on the player itself, with the code, and offers the next song:
        // a silent screen is never the answer (Ayush, Dec 13)
        val pErr by pc.error.collectAsState()
        val pErrId by pc.errorMediaId.collectAsState()
        // the notice belongs to the track that failed: it shows only while that track is the one in front, so it can
        // never sit over a song that is playing fine
        if (pErr != null && pErrId != null && pErrId == m?.id) {
            // the notice sits at the bottom of the window: without the system inset it was drawn over the phone's own
            // navigation buttons (pre-flight 588x1280, 16 Dec)
            Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(horizontal = 14.dp, vertical = 8.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xCC2A0A12)).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    // plain words, no error codes: by the time this shows, every route for this track has been tried
                    Text("This song would not play", style = ts(13, FontWeight.SemiBold))
                    Text(plainPlaybackCause(pErr!!), style = ts(11, color = Color(0xFFB9B2C4)), maxLines = 2)
                }
                Text("Next", Modifier.clip(RoundedCornerShape(50)).background(W.Pink).clickable { try { pc.seekToNext(); pc.play() } catch (e: Exception) { } }.padding(horizontal = 14.dp, vertical = 8.dp), style = ts(12, FontWeight.SemiBold))
            }
        }
        // no debug text on the player: state, position and error codes belong in the log and in playback_diag, never
        // on his screen (Main, 15 Dec)
        if (showOpts) PlayerOptions(pc, onBoost = { showOpts = false; showAdv = true }, onEq = { showOpts = false; showEq = true }) { showOpts = false }
        }
        if (showAdv) AdvancedPlayer(pc) { showAdv = false }
        if (showEq) EqualizerPage(pc) { showEq = false }
    }
}

/** The cause of a playback failure in words a listener can act on, without codes or stack talk. */
private fun plainPlaybackCause(e: androidx.media3.common.PlaybackException): String = when {
    e.errorCode == androidx.media3.common.PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND ->
        "Its audio is no longer at that link, and the fresh links did not work either."
    e.errorCode == androidx.media3.common.PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ->
        "The music service refused to send this one, and the retries did not get through."
    e.errorCode == androidx.media3.common.PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
        e.errorCode == androidx.media3.common.PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
        "The connection dropped and did not come back."
    e.errorCode == androidx.media3.common.PlaybackException.ERROR_CODE_DECODING_FAILED ||
        e.errorCode == androidx.media3.common.PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ->
        "This phone could not decode it."
    else -> "Its audio did not load, after every route was tried."
}

@Composable
fun QueueSheet(pc: PlayerConnection, onClose: () -> Unit) {
    val idx by pc.currentMediaItemIndex.collectAsState()
    val p = pc.player
    var items by remember { mutableStateOf((0 until p.mediaItemCount).map { p.getMediaItemAt(it) }) }
    fun durOf(m: androidx.media3.common.MediaItem): Int = (m.localConfiguration?.tag as? com.wavy.music.models.MediaMetadata)?.duration?.takeIf { it > 0 } ?: 0
    val total = items.sumOf { durOf(it) }
    var locked by remember { mutableStateOf(S.b("queue_locked")) }
    val hapS = androidx.compose.ui.platform.LocalHapticFeedback.current
    var dragIdx by remember { mutableIntStateOf(-1) }
    val dragDy = remember { androidx.compose.animation.core.Animatable(0f) }
    val qScopeS = rememberCoroutineScope()
    val rowPx = with(androidx.compose.ui.platform.LocalDensity.current) { 64.dp.toPx() }
    val dragTargetS = if (dragIdx >= 0) (dragIdx + Math.round(dragDy.value / rowPx)).coerceIn(0, items.size - 1) else -1
    val sd = rememberSheetDrag(onClose)
    Box(Modifier.fillMaxSize().background(Color(0x99000000)).clickable(onClick = sd.dismiss)) {
        Column(Modifier.align(Alignment.BottomCenter).then(sd.mod).widthIn(max = 560.dp).fillMaxWidth().fillMaxHeight(0.66f).glassPanel(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).clickable(enabled = false) {}.navigationBarsPadding().semantics { contentDescription = "wavy-sheet" }.padding(top = 6.dp)) {
            // the same handle every sheet carries, so it reads as a sheet you can drag rather than a panel that appeared
            Box(Modifier.align(Alignment.CenterHorizontally).padding(bottom = 8.dp).size(width = 44.dp, height = 4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x55FFFFFF)).semantics { contentDescription = "wavy-sheet-handle" })
            Row(Modifier.fillMaxWidth().padding(end = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Playing Next", Modifier.padding(start = 22.dp).weight(1f), style = ts(22, FontWeight.Bold))
                var shufQ by remember { mutableStateOf(p.shuffleModeEnabled) }
                var repQ by remember { mutableIntStateOf(p.repeatMode) }
                Icon(painterResource(R.drawable.shuffle), null, Modifier.padding(end = 8.dp).size(36.dp).clip(CircleShape).background(if (shufQ) W.Pink else Color(0x22FFFFFF)).clickable { p.shuffleModeEnabled = !shufQ; shufQ = !shufQ }.padding(8.dp), tint = Color.White)
                Icon(painterResource(if (repQ == 1) R.drawable.repeat_one else R.drawable.repeat), null, Modifier.padding(end = 8.dp).size(36.dp).clip(CircleShape).background(if (repQ != 0) W.Pink else Color(0x22FFFFFF)).clickable { p.repeatMode = when (repQ) { 0 -> 2; 2 -> 1; else -> 0 }; repQ = p.repeatMode }.padding(8.dp), tint = Color.White)
                Icon(painterResource(if (locked) R.drawable.lock else R.drawable.lock_open), if (locked) "Queue locked" else "Queue unlocked", Modifier.size(36.dp).clip(CircleShape).then(if (locked) Modifier.background(W.Pink, CircleShape) else Modifier.glass(CircleShape)).clickable { locked = !locked; S.put("queue_locked", locked) }.padding(8.dp), tint = Color.White)
            }
            Text("${items.size} songs" + if (total > 0) " \u00B7 ${if (total >= 3600) "${total / 3600} hr " else ""}${(total % 3600) / 60} min" else "", Modifier.padding(start = 22.dp, bottom = 10.dp), style = ts(13, color = W.Dim))
            val showHist = S.b("queue_show_history", true)
            LazyColumn(Modifier.navigationBarsPadding(), flingBehavior = hpFling()) {
                itemsIndexed(items, key = { i, it -> it.mediaId + "#" + i }) { i, it ->
                    if (i < idx && !showHist) return@itemsIndexed
                    val now = i == idx
                    val shiftY by androidx.compose.animation.core.animateDpAsState(if (dragIdx >= 0 && i != dragIdx) when {
                        dragTargetS > dragIdx && i in (dragIdx + 1)..dragTargetS -> (-64).dp
                        dragTargetS in 0..(dragIdx - 1) && i in dragTargetS until dragIdx -> 64.dp
                        else -> 0.dp
                    } else 0.dp, Motion.soft<androidx.compose.ui.unit.Dp>(), label = "qshiftS")
                    Row(Modifier.fillMaxWidth().height(64.dp).zIndex(if (dragIdx == i) 1f else 0f).graphicsLayer { translationY = if (dragIdx == i) dragDy.value else shiftY.toPx(); alpha = if (dragIdx == i) 0.85f else if (i < idx) 0.55f else 1f }.then(if (now || dragIdx == i) Modifier.background(Color(0x22FFFFFF)) else Modifier).pointerInput(i, items.size, locked) { if (!locked) detectDragGesturesAfterLongPress(onDragStart = { hapS.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); dragIdx = i; qScopeS.launch { dragDy.snapTo(0f) } }, onDrag = { c, d -> c.consume(); qScopeS.launch { dragDy.snapTo(dragDy.value + d.y) } }, onDragEnd = { val to = (i + Math.round(dragDy.value / rowPx)).coerceIn(0, items.size - 1); qScopeS.launch { dragDy.animateTo((to - i) * rowPx, Motion.settle<Float>()); if (to != i) { p.moveMediaItem(i, to); items = (0 until p.mediaItemCount).map { k -> p.getMediaItemAt(k) } }; dragIdx = -1; dragDy.snapTo(0f) } }, onDragCancel = { qScopeS.launch { dragDy.animateTo(0f, Motion.settle<Float>()); dragIdx = -1 } }) }.clickable { p.seekTo(i, 0); p.play() }.padding(start = 22.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Cover(it.mediaMetadata.artworkUri?.toString(), 48.dp, 8)
                        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                            Text(it.mediaMetadata.title?.toString() ?: "", style = ts(15, FontWeight.SemiBold, if (now) W.Pink else Color.White), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(it.mediaMetadata.artist?.toString() ?: "", style = ts(12, color = W.Dim), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (locked) Icon(painterResource(R.drawable.lock), null, Modifier.padding(horizontal = 12.dp).size(18.dp), tint = W.Dim) else Text("\u2261", Modifier.pointerInput(i, items.size) { detectDragGestures(
                            onDragStart = { dragIdx = i; qScopeS.launch { dragDy.snapTo(0f) } },
                            onDrag = { c, d -> c.consume(); qScopeS.launch { dragDy.snapTo(dragDy.value + d.y) } },
                            onDragEnd = { val to = (i + Math.round(dragDy.value / rowPx)).coerceIn(0, items.size - 1); qScopeS.launch { dragDy.animateTo((to - i) * rowPx, Motion.settle<Float>()); if (to != i) { p.moveMediaItem(i, to); items = (0 until p.mediaItemCount).map { k -> p.getMediaItemAt(k) } }; dragIdx = -1; dragDy.snapTo(0f) } },
                            onDragCancel = { qScopeS.launch { dragDy.animateTo(0f, Motion.settle<Float>()); dragIdx = -1 } }) }.padding(horizontal = 12.dp, vertical = 10.dp), style = ts(24, color = W.Dim))
                        if (!now && !locked) Text("\u2715", Modifier.clickable { p.removeMediaItem(i); items = (0 until p.mediaItemCount).map { k -> p.getMediaItemAt(k) } }.padding(10.dp), style = ts(14, color = W.Dim))
                    }
                }
            }
        }
    }
}


internal suspend fun favId(): Long? = try {
    val pls = (Api.rpc("profile_stats") as? JSONObject)?.optJSONArray("playlists")
    (0 until (pls?.length() ?: 0)).map { pls!!.getJSONObject(it) }.firstOrNull { it.optBoolean("is_favourite") }?.optLong("id")
} catch (e: Exception) { null }

/** Where the heart saves: the playlist picked in Settings, or the favourite playlist when none is picked. */
suspend fun heartPlaylistId(): Long? = S.s("heart_pl", "").toLongOrNull() ?: favId()

/** null when the server could not be asked. */
suspend fun isLiked(id: String): Boolean? = try {
    val f = heartPlaylistId()
    if (f == null) null else ((Api.get("playlist_tracks?playlist_id=eq.$f&track_id=eq." + java.net.URLEncoder.encode(id, "UTF-8") + "&select=track_id") as? JSONArray)?.length() ?: 0) > 0
} catch (e: Exception) { null }

suspend fun unlikeTrack(id: String): Boolean = try {
    val f = heartPlaylistId()
    if (f == null) false else {
        Api.delete("playlist_tracks?playlist_id=eq.$f&track_id=eq." + java.net.URLEncoder.encode(id, "UTF-8"))
        // the like signal only belongs to the favourite playlist; a chosen playlist is just a playlist
        if (f == favId()) SpSync.liked(id, false)
        true
    }
} catch (e: Exception) { false }

/** A playlist row points at tracks(yt_video_id). Songs that came from live YouTube are not in that table yet, so save them first. */
suspend fun ensureTrackRow(id: String): Boolean = try {
    val have = (Api.get("tracks?select=yt_video_id&yt_video_id=eq." + java.net.URLEncoder.encode(id, "UTF-8") + "&limit=1") as? org.json.JSONArray)?.length() ?: 0
    if (have > 0) true else {
        val s = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.metrolist.innertube.YouTube.queue(listOf(id)).getOrNull()?.firstOrNull() }
        if (s == null) false else {
            Api.post("tracks", org.json.JSONObject().put("yt_video_id", id).put("title", s.title).put("artist", s.artists.joinToString { it.name }.ifBlank { "Unknown" }).put("cover_url", "https://i.ytimg.com/vi/$id/hqdefault.jpg").put("thumbnail_url", s.thumbnail).put("duration_s", s.duration ?: 0))
            true
        }
    }
} catch (e: Exception) { false }

@Composable
fun AddToPlaylistDialog(trackId: String, meta: PlaylistApi.Meta? = null, onClose: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var pls by remember { mutableStateOf<List<Pair<Long, String>>?>(null) }
    var creating by remember { mutableStateOf(false) }
    var nm by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        // two ways in: the profile RPC, and the playlists table itself. A list that came back empty from one of them
        // used to leave the sheet with nothing to tap, which reads as "adding a song does nothing" (Ayush, Dec 11).
        val fromRpc = try {
            val arr = (Api.rpc("profile_stats") as? JSONObject)?.optJSONArray("playlists")
            (0 until (arr?.length() ?: 0)).map { arr!!.getJSONObject(it) }.filter { !it.optBoolean("is_favourite") }.map { it.optLong("id") to it.optString("name") }
        } catch (e: Exception) { emptyList() }
        pls = if (fromRpc.isNotEmpty()) fromRpc else try {
            val arr = Api.get("playlists?select=id,name,is_favourite&order=created_at.desc&limit=50") as? org.json.JSONArray
            (0 until (arr?.length() ?: 0)).map { arr!!.getJSONObject(it) }.filter { !it.optBoolean("is_favourite") }.map { it.optLong("id") to it.optString("name") }
        } catch (e: Exception) { emptyList() }
    }
    // the song's own details, when the caller has them: a row can then be written even if the catalogue lookup fails
    suspend fun put(id: Long) = PlaylistApi.add(id, trackId, meta)
    fun toast(r: PlaylistApi.Added, name: String) = android.widget.Toast.makeText(ctx, PlaylistApi.message(r, name), if (r is PlaylistApi.Added.Failed) android.widget.Toast.LENGTH_LONG else android.widget.Toast.LENGTH_SHORT).show()
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        Column(Modifier.fillMaxWidth().glassSolid(RoundedCornerShape(24.dp)).padding(vertical = 14.dp)) {
            Text("Add to playlist", Modifier.padding(20.dp, 6.dp, 20.dp, 10.dp), style = ts(18, FontWeight.SemiBold))
            if (creating) {
                Row(Modifier.padding(horizontal = 20.dp).fillMaxWidth().glass(RoundedCornerShape(14.dp), 0.8f).padding(horizontal = 14.dp, vertical = 12.dp)) {
                    androidx.compose.foundation.text.BasicTextField(nm, { nm = it.take(60) }, Modifier.fillMaxWidth(), singleLine = true, textStyle = ts(16), cursorBrush = androidx.compose.ui.graphics.SolidColor(W.Pink),
                        decorationBox = { inner -> if (nm.isEmpty()) Text("Playlist name", style = ts(16, color = Color(0x99FFFFFF))); inner() })
                }
                Text("Create and add", Modifier.padding(20.dp, 14.dp, 20.dp, 6.dp).clip(RoundedCornerShape(50)).background(if (nm.isBlank()) Color(0x33FFFFFF) else W.Pink).clickable(enabled = nm.isNotBlank()) {
                    val name = nm.trim(); onClose()
                    // app scope: the dialog is gone by now, so a scope from this composition would cancel the request
                    PlaylistApi.createAndAdd(name, trackId, meta) { r, n -> toast(r, n) }
                }.padding(horizontal = 18.dp, vertical = 10.dp), style = ts(15, FontWeight.SemiBold))
            } else {
                Row(Modifier.fillMaxWidth().clickable { creating = true }.padding(20.dp, 13.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.wi_add), null, Modifier.size(22.dp), tint = W.Pink)
                    Text("Create new playlist", Modifier.padding(start = 12.dp), style = ts(16, FontWeight.SemiBold, W.Pink))
                }
                val l = pls
                if (l == null) Text("Loading...", Modifier.padding(20.dp), style = ts(14, color = W.Dim))
                else if (l.isEmpty()) Text("No playlists yet. Create the first one above.", Modifier.padding(20.dp, 6.dp), style = ts(14, color = W.Dim))
                else Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                    l.forEach { (id, name) -> Text(name, Modifier.fillMaxWidth().clickable { onClose(); PlaylistApi.addDetached(id, trackId, meta) { r -> toast(r, name) } }.padding(20.dp, 13.dp), style = ts(16), maxLines = 1) }
                    if (Pending.count() > 0) Text("Songs waiting for a connection will be added automatically.", Modifier.padding(20.dp, 6.dp), style = ts(13, color = W.Dim))
                }
            }
        }
    }
}

val LocalNavBackdrop = androidx.compose.runtime.compositionLocalOf<com.kyant.backdrop.backdrops.LayerBackdrop?> { null }

/** Liquid-glass background (Kyant0 Backdrop, Apache-2.0). Android 13+: blur + lens refraction. Android 12: blur only. Older: the normal Wavy glass. */
fun Modifier.backdropGlass(bd: com.kyant.backdrop.backdrops.LayerBackdrop, shape: androidx.compose.ui.graphics.Shape = androidx.compose.foundation.shape.CircleShape): Modifier =
    if (android.os.Build.VERSION.SDK_INT >= 31) this.drawBackdrop(
        backdrop = bd,
        shape = { shape },
        effects = { vibrancy(); blur(6.dp.toPx()); if (android.os.Build.VERSION.SDK_INT >= 33) lens(14.dp.toPx(), 22.dp.toPx()) },
        onDrawSurface = { drawRect(Color.White.copy(alpha = 0.14f)) }
    ) else this.lensMagnify(shape, 1.18f).glass(shape, 1.2f).edgeRefract(shape)


/** Phones below Android 12 have no blur or lens shader. This adds the visible part of the liquid-glass look that works anywhere: a bright inner rim that is strongest at the top-left and bottom-right (light bending around the edge) and a soft second ring just inside it. Plain strokes, so it costs almost nothing per frame. */
fun Modifier.edgeRefract(shape: androidx.compose.ui.graphics.Shape): Modifier = this.drawWithContent {
    drawContent()
    val o = shape.createOutline(size, layoutDirection, this)
    val w = size.width; val h = size.height
    val rim = androidx.compose.ui.graphics.Brush.linearGradient(
        listOf(Color.White.copy(alpha = 0.55f), Color.White.copy(alpha = 0.04f), Color.White.copy(alpha = 0.30f)),
        start = androidx.compose.ui.geometry.Offset(0f, 0f), end = androidx.compose.ui.geometry.Offset(w, h))
    val olPath = androidx.compose.ui.graphics.Path().apply { addOutline(o) }
    clipPath(olPath) {
        drawPath(olPath, rim, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx()))
        drawPath(olPath, androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color.White.copy(alpha = 0.16f), Color.Transparent, Color.White.copy(alpha = 0.10f)), start = androidx.compose.ui.geometry.Offset(0f, 0f), end = androidx.compose.ui.geometry.Offset(w, h)), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 7.dp.toPx()))
    }
}
