// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/**
 * Tonight's set: the songs the onboarding answers produced, each with the part that will play and how hard it hits.
 *
 * The list is what the two-deck player will actually play, in order, so nothing here is decoration: the times shown
 * are the hook in and the cut out that SetDeck uses.
 */
@Composable
fun SetScreen(onChange: () -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val view = androidx.compose.ui.platform.LocalView.current
    val ink = Color(0xFF070707)
    val accent = Theming.cur().accent
    val scope = rememberCoroutineScope()
    var cues by remember { mutableStateOf<List<SetDeck.Cue>>(emptyList()) }
    var building by remember { mutableStateOf(true) }
    var editIdx by remember { mutableStateOf(-1) }   // the row whose hook is being edited
    var reqOpen by remember { mutableStateOf(false) }
    var reqQ by remember { mutableStateOf("") }
    var reqRes by remember { mutableStateOf<List<Gateway.Song>>(emptyList()) }
    var reqBusy by remember { mutableStateOf(false) }
    var reqNote by remember { mutableStateOf("") }

    var buildError by remember { mutableStateOf("") }
    var buildTry by remember { mutableStateOf(0) }
    LaunchedEffect(buildTry) {
        building = true
        buildError = ""
        // the picked artists' songs are a quick fetch, so the set shows up in seconds and the rest fills in behind it
        val quick = try { kotlinx.coroutines.withTimeoutOrNull(15_000) { SetPlan.cues(ctx, fast = true) } ?: emptyList() } catch (e: Exception) { emptyList() }
        if (quick.isNotEmpty()) { cues = quick; building = false }
        android.util.Log.i("WavySet", "quick set " + quick.size + " songs try=" + buildTry)
        val full = try { kotlinx.coroutines.withTimeoutOrNull(35_000) { SetPlan.cues(ctx) } ?: emptyList() } catch (e: Exception) { emptyList() }
        if (full.isNotEmpty()) cues = full
        android.util.Log.i("WavySet", "set built with " + cues.size + " songs try=" + buildTry + " full=" + full.size)
        if (cues.isEmpty()) buildError = "The set did not come together. Check the connection and try again."
        building = false
        // the list opens at once and the hooks fill in behind it, so nobody waits for thirty analyses before seeing the set
        if (cues.isNotEmpty()) {
            launch {
                var filled = 0
                cues.forEach { c ->
                    if (c.exitMs > c.entryMs) return@forEach
                    val (a, b) = try { Hook.range(ctx, c.track, c.energy) } catch (e: Exception) { 0L to 0L }
                    if (b > a) {
                        cues = cues.map { if (it.track.id == c.track.id && it.exitMs <= it.entryMs) it.copy(entryMs = a, exitMs = b) else it }
                        filled++
                        android.util.Log.i("WavySet", "hook filled " + c.track.title + " " + a + "-" + b)
                    }
                }
                android.util.Log.i("WavySet", "hooks filled " + filled + "/" + cues.size)
            }
        }
        if (SetPlan.autoStart && cues.isNotEmpty()) {
            SetPlan.autoStart = false
            SetDeck.start(ctx, cues, moreSongs = { c -> SetPlan.cues(c) })
            PartyPlayerState.open = true
            android.util.Log.i("WavySet", "ci autostart with " + cues.size + " songs")
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(ink).drawBehindPinkBloom()) {
        val wide = maxWidth >= 600.dp
        val pad = if (wide) 40.dp else 24.dp
        val h1 = if (wide) (maxWidth.value * 0.07f).coerceIn(48f, 84f).sp else 44.sp

        Column(Modifier.fillMaxSize().widthIn(max = 1100.dp).align(Alignment.TopCenter).padding(horizontal = pad)) {
            Row(Modifier.fillMaxWidth().padding(top = 28.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Wavy", style = TextStyle(fontFamily = Anton, fontSize = 30.sp, letterSpacing = 5.sp, color = accent))
                Spacer(Modifier.weight(1f))
                Text(if (wide) "← CHANGE ANSWERS" else "← BACK", Modifier.clickable { onChange() },
                    style = TextStyle(fontFamily = Anton, fontSize = 20.sp, letterSpacing = 2.sp, color = Color.White.copy(alpha = 0.6f)))
                Spacer(Modifier.width(16.dp))
                Box(Modifier.size(56.dp).clip(CircleShape).border(2.dp, Color.White.copy(alpha = 0.3f), CircleShape)
                    .clickable { onClose() }, contentAlignment = Alignment.Center) {
                    Text("✕", style = TextStyle(fontFamily = Inter, fontSize = 22.sp, color = Color.White.copy(alpha = 0.85f)))
                }
            }

            Spacer(Modifier.height(20.dp))
            Text("Tonight's set", style = TextStyle(fontFamily = Anton, fontSize = h1, lineHeight = h1 * 0.9f, color = Color.White))
            Text(
                if (building) "Building the set..." else "The first " + cues.size + " songs · more keep coming all night, same vibe",
                Modifier.padding(top = 8.dp),
                style = TextStyle(fontFamily = Inter, fontSize = 20.sp, color = Color.White.copy(alpha = 0.6f)),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text("Best with the phone plugged into a speaker.", Modifier.padding(top = 6.dp),
                style = TextStyle(fontFamily = Inter, fontSize = 16.sp, color = Color.White.copy(alpha = 0.45f)),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            // a song the room wants that the plan missed: search it and it joins the set (Ayush, Dec 13)
            // one line each on a narrow phone: the label gives way with an ellipsis, the button never gets pushed off
            Row(Modifier.padding(top = 12.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Missing a song? Request it", Modifier.weight(1f, fill = false), style = TextStyle(fontFamily = Inter, fontSize = 16.sp, color = Color.White.copy(alpha = 0.6f)),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.width(12.dp))
                Text("+ SEARCH", Modifier.clip(RoundedCornerShape(50)).border(2.dp, accent, RoundedCornerShape(50))
                    .clickable { reqOpen = true }.padding(horizontal = 16.dp, vertical = 8.dp),
                    style = TextStyle(fontFamily = Anton, fontSize = 15.sp, letterSpacing = 2.sp, color = accent))
            }
            if (reqNote.isNotBlank()) Text(reqNote, Modifier.padding(top = 8.dp),
                style = TextStyle(fontFamily = Inter, fontSize = 15.sp, color = accent))

            Spacer(Modifier.height(16.dp))
            if (buildError.isNotBlank()) {
                Text(buildError, Modifier.padding(top = 12.dp),
                    style = TextStyle(fontFamily = Inter, fontSize = 16.sp, color = accent))
                Text("TRY AGAIN", Modifier.padding(top = 12.dp).clip(RoundedCornerShape(50)).background(accent)
                    .clickable { buildTry++ }.padding(horizontal = 20.dp, vertical = 10.dp),
                    style = TextStyle(fontFamily = Anton, fontSize = 18.sp, letterSpacing = 2.sp, color = ink))
            }
            // while it builds the screen shows that it is working: a spinner and skeleton rows, never an empty page
            if (building && cues.isEmpty()) {
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.CircularProgressIndicator(Modifier.size(22.dp), color = accent, strokeWidth = 2.dp)
                    Text("Picking the songs for tonight...", Modifier.padding(start = 12.dp), style = TextStyle(fontFamily = Inter, fontSize = 16.sp, color = Color.White.copy(alpha = 0.7f)))
                }
                // the skeleton breathes while the songs are being picked, so the screen never looks frozen
                val pulse = rememberInfiniteTransition(label = "skeleton").animateFloat(
                    initialValue = if (Reduce.on) 1f else 0.45f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
                    label = "skeletonAlpha",
                )
                Column(Modifier.weight(1f).graphicsLayer { alpha = pulse.value }) {
                    repeat(6) { i ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(52.dp).clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.06f)))
                            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                                Box(Modifier.fillMaxWidth(0.55f).height(14.dp).clip(RoundedCornerShape(7.dp)).background(Color.White.copy(alpha = 0.07f)))
                                Spacer(Modifier.height(8.dp))
                                Box(Modifier.fillMaxWidth(0.35f).height(11.dp).clip(RoundedCornerShape(6.dp)).background(Color.White.copy(alpha = 0.05f)))
                            }
                        }
                    }
                }
            } else
            LazyColumn(Modifier.weight(1f)) {
                itemsIndexed(cues, key = { _, c -> c.track.id }) { i, c ->
                    var dy by remember(c.track.id) { mutableStateOf(0f) }
                    val rowPx = with(androidx.compose.ui.platform.LocalDensity.current) { 76.dp.toPx() }
                    // the row being dragged lifts off the list: a little bigger, a little brighter, and it settles back
                    val lift by androidx.compose.animation.core.animateFloatAsState(
                        targetValue = if (dy != 0f) 1f else 0f,
                        animationSpec = androidx.compose.animation.core.spring(
                            dampingRatio = 0.7f,
                            stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow,
                        ),
                        label = "rowLift",
                    )
                    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp)
                            .graphicsLayer {
                                translationY = dy
                                val l = if (Reduce.on) 0f else lift
                                scaleX = 1f + 0.02f * l
                                scaleY = 1f + 0.02f * l
                                alpha = 1f - 0.08f * l
                            }
                            .clickable { editIdx = i }.pressScale(),
                        verticalAlignment = Alignment.CenterVertically) {
                        // the handle is the drag: hold it and the row follows the finger, the list settles on release
                        Text("⋮⋮", Modifier.width(28.dp).pointerInput(c.track.id, cues.size) {
                            detectDragGestures(
                                onDragStart = { view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS) },
                                onDrag = { ch, d -> ch.consume(); dy += d.y },
                                onDragEnd = {
                                    view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                                    val to = (i + Math.round(dy / rowPx)).coerceIn(0, cues.size - 1)
                                    if (to != i) { cues = cues.toMutableList().also { it.add(to, it.removeAt(i)) } }
                                    dy = 0f
                                },
                                onDragCancel = { dy = 0f })
                        }, style = TextStyle(fontFamily = Inter, fontSize = 16.sp, color = Color.White.copy(alpha = 0.35f)))
                        Text((i + 1).toString().padStart(2, '0'), Modifier.width(34.dp),
                            style = TextStyle(fontFamily = Anton, fontSize = 24.sp, color = Color.White.copy(alpha = 0.35f)))
                        Column(Modifier.weight(1f)) {
                            Text(c.track.title.uppercase(), maxLines = 2, overflow = TextOverflow.Ellipsis,
                                style = TextStyle(fontFamily = Anton, fontSize = if (wide) 30.sp else 28.sp, lineHeight = if (wide) 31.sp else 29.sp, color = Color.White))
                            Text(c.track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = TextStyle(fontFamily = Inter, fontSize = if (wide) 18.sp else 16.sp, color = Color.White.copy(alpha = 0.55f)))
                        }
                        if (wide) EnergyMeter(c.energy, accent)
                        Text(if (c.exitMs > c.entryMs) mmssPair(c.entryMs, c.exitMs) else "…", Modifier.padding(start = 16.dp),
                            style = TextStyle(fontFamily = Anton, fontSize = 20.sp, color = Color.White.copy(alpha = 0.6f)))
                        Box(Modifier.padding(start = 12.dp).size(if (wide) 56.dp else 48.dp).clip(RoundedCornerShape(16.dp))
                            .border(2.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(16.dp))
                            .clickable { cues = cues.filterIndexed { j, _ -> j != i } }, contentAlignment = Alignment.Center) {
                            Text("✕", style = TextStyle(fontFamily = Inter, fontSize = 16.sp, color = Color.White.copy(alpha = 0.7f)))
                        }
                    }
                    Box(Modifier.fillMaxWidth().height(2.dp).background(Color.White.copy(alpha = 0.1f)))
                }
                item { Spacer(Modifier.height(120.dp)) }
            }
        }

        // requesting a song: search the same catalogue the app plays from, and the pick joins tonight's set
        if (reqOpen) {
            androidx.compose.ui.window.Dialog(onDismissRequest = { reqOpen = false }) {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Color(0xFF141014)).padding(20.dp)) {
                    Text("REQUEST A SONG", style = TextStyle(fontFamily = Anton, fontSize = 26.sp, letterSpacing = 2.sp, color = Color.White))
                    Text("Search it, tap it, and it goes into the set.", Modifier.padding(top = 4.dp),
                        style = TextStyle(fontFamily = Inter, fontSize = 13.sp, color = Color.White.copy(alpha = 0.55f)))
                    Box(Modifier.fillMaxWidth().padding(top = 14.dp).clip(RoundedCornerShape(14.dp))
                        .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(14.dp)).padding(horizontal = 14.dp, vertical = 12.dp)) {
                        if (reqQ.isEmpty()) Text("Song or artist", style = TextStyle(fontFamily = Inter, fontSize = 15.sp, color = Color.White.copy(alpha = 0.4f)))
                        androidx.compose.foundation.text.BasicTextField(value = reqQ, onValueChange = { reqQ = it }, singleLine = true,
                            textStyle = TextStyle(fontFamily = Inter, fontSize = 15.sp, color = Color.White),
                            cursorBrush = androidx.compose.ui.graphics.SolidColor(accent), modifier = Modifier.fillMaxWidth())
                    }
                    Text(if (reqBusy) "SEARCHING…" else "SEARCH", Modifier.padding(top = 12.dp).clip(RoundedCornerShape(50)).background(accent)
                        .clickable {
                            if (reqQ.isBlank()) return@clickable
                            reqBusy = true
                            scope.launch {
                                val found = try { Gateway.search(reqQ, 6) } catch (e: Exception) { emptyList() }
                                reqRes = found.filter { sg ->
                                    val track = Track(sg.link.orEmpty().substringAfter("v=", "").substringBefore("&"), sg.title, sg.artist, sg.cover, 0, null, sg.album)
                                    track.id.isNotBlank() && LangGuard.ok(track)
                                }
                                reqBusy = false
                                if (reqRes.isEmpty()) reqNote = "Nothing came back for that. Try the artist's name."
                            }
                        }.padding(horizontal = 20.dp, vertical = 10.dp),
                        style = TextStyle(fontFamily = Anton, fontSize = 18.sp, letterSpacing = 2.sp, color = ink))
                    reqRes.forEach { sg ->
                        Row(Modifier.fillMaxWidth().padding(top = 10.dp).clickable {
                            val t = Track(sg.link.orEmpty().substringAfter("v=").substringBefore("&"), sg.title, sg.artist, sg.cover, 0, null, sg.album)
                            if (!LangGuard.ok(t)) return@clickable
                            cues = cues + SetDeck.Cue(t, 0L, 0L, 6, "You asked for this one")
                            reqNote = "Got it. " + sg.title + " is in the set."
                            reqOpen = false; reqRes = emptyList(); reqQ = ""
                        }, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(sg.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(fontFamily = Inter, fontSize = 15.sp, color = Color.White))
                                Text(sg.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(fontFamily = Inter, fontSize = 13.sp, color = Color.White.copy(alpha = 0.55f)))
                            }
                            Text("+ ADD", style = TextStyle(fontFamily = Anton, fontSize = 15.sp, letterSpacing = 1.sp, color = accent))
                        }
                    }
                    Text("Close", Modifier.padding(top = 16.dp).clickable { reqOpen = false },
                        style = TextStyle(fontFamily = Inter, fontSize = 15.sp, color = Color.White.copy(alpha = 0.6f)))
                }
            }
        }

        // the hook editor: the two ends of the slice and how hard the song hits, saved with the song so it is used next time
        val editing = cues.getOrNull(editIdx)
        if (editing != null) {
            var a by remember(editing.track.id) { mutableStateOf(editing.entryMs / 1000f) }
            var b by remember(editing.track.id) { mutableStateOf(editing.exitMs / 1000f) }
            var en by remember(editing.track.id) { mutableStateOf(editing.energy) }
            val total = (editing.track.dur.takeIf { it > 0 } ?: 210).toFloat()
            androidx.compose.ui.window.Dialog(onDismissRequest = { editIdx = -1 }) {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Color(0xFF141014)).padding(20.dp)) {
                    Text(editing.track.title.uppercase(), maxLines = 2, overflow = TextOverflow.Ellipsis, style = TextStyle(fontFamily = Anton, fontSize = 26.sp, color = Color.White))
                    Text("Where this song comes in and goes out", Modifier.padding(top = 4.dp), style = TextStyle(fontFamily = Inter, fontSize = 13.sp, color = Color.White.copy(alpha = 0.55f)))
                    Text("IN  " + mmss(a * 1000), Modifier.padding(top = 16.dp), style = TextStyle(fontFamily = Inter, fontSize = 15.sp, color = accent))
                    androidx.compose.material3.Slider(value = a, onValueChange = { a = it.coerceAtMost(b - 3f).coerceAtLeast(0f) }, valueRange = 0f..total, colors = androidx.compose.material3.SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent))
                    Text("OUT  " + mmss(b * 1000), style = TextStyle(fontFamily = Inter, fontSize = 15.sp, color = accent))
                    androidx.compose.material3.Slider(value = b, onValueChange = { b = it.coerceAtLeast(a + 3f).coerceAtMost(total) }, valueRange = 0f..total, colors = androidx.compose.material3.SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent))
                    Text("ENERGY  " + en + "/10", Modifier.padding(top = 10.dp), style = TextStyle(fontFamily = Inter, fontSize = 15.sp, color = Color.White.copy(alpha = 0.75f)))
                    androidx.compose.material3.Slider(value = en.toFloat(), onValueChange = { en = it.toInt().coerceIn(1, 10) }, valueRange = 1f..10f, steps = 8, colors = androidx.compose.material3.SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent))
                    Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Save", Modifier.weight(1f).clip(RoundedCornerShape(50)).background(accent).clickable {
                            val ni = (a * 1000).toLong(); val no = (b * 1000).toLong()
                            cues = cues.mapIndexed { j, cc -> if (j == editIdx) cc.copy(entryMs = ni, exitMs = no, energy = en) else cc }
                            try { S.put("hook_start_r_" + editing.track.id, ni.toString() + "," + no.toString()) } catch (e: Exception) { }
                            editIdx = -1
                        }.padding(vertical = 14.dp), style = TextStyle(fontFamily = Anton, fontSize = 20.sp, letterSpacing = 2.sp, color = ink), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        Text("Cancel", Modifier.weight(1f).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.1f)).clickable { editIdx = -1 }.padding(vertical = 14.dp), style = TextStyle(fontFamily = Inter, fontSize = 15.sp, color = Color.White), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
            }
        }

        // sticky approve bar, with the list padded above so the last row is never hidden behind it
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, ink, ink)))
            .navigationBarsPadding().padding(horizontal = 24.dp, vertical = 16.dp)) {
            val enabled = cues.isNotEmpty()
            Box(Modifier.fillMaxWidth().height(if (wide) 96.dp else 80.dp).clip(RoundedCornerShape(24.dp))
                .onGloballyPositioned { l ->
                    if (android.provider.Settings.Global.getString(ctx.contentResolver, "wavy_ci_demo") == "1") {
                        val b = l.boundsInWindow()
                        android.util.Log.i("WavySet", "approve center=" + (b.left + b.width / 2).toInt() + "," + (b.top + b.height / 2).toInt())
                    }
                }
                .background(if (enabled) accent else accent.copy(alpha = 0.4f))
                .clickable(enabled = enabled) {
                    // the set asks for more of the same when it runs out, so a long night never stops at a cut
                    SetDeck.start(ctx, cues, moreSongs = { c -> SetPlan.cues(c) })
                    PartyPlayerState.open = true
                }, contentAlignment = Alignment.Center) {
                Text("APPROVE & PLAY", style = TextStyle(
                    fontFamily = Anton, fontSize = if (wide) (40 + (if (wide) 28f else 0f)).sp else 36.sp,
                    letterSpacing = 3.sp, color = ink
                ))
            }
        }
    }
}

@Composable
private fun EnergyMeter(energy: Int, accent: Color) {
    Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        repeat(10) { i ->
            val h = (8 + i * 3).dp
            Box(Modifier.width(2.dp).height(h).background(if (i < energy) accent else Color.White.copy(alpha = 0.15f)))
        }
    }
}

private fun mmss(ms: Float): String {
    val t = (ms / 1000f).toInt()
    return (t / 60).toString() + ":" + (t % 60).toString().padStart(2, '0')
}

private fun mmssPair(a: Long, b: Long): String {
    fun f(ms: Long): String { val s = ms / 1000; return (s / 60).toString() + ":" + (s % 60).toString().padStart(2, '0') }
    return f(a) + "–" + f(b)
}

private var hitsCache: Pair<Long, Set<String>>? = null

/** The national hits chart, remembered for ten minutes so a rebuild of the set does not refetch it. */
private suspend fun hitsChart(): Set<String> {
    val hit = hitsCache
    if (hit != null && System.currentTimeMillis() - hit.first < 10 * 60_000L) return hit.second
    val ids = loadChart().map { it.id }.toSet()
    if (ids.isNotEmpty()) hitsCache = System.currentTimeMillis() to ids
    return ids
}

/** Turns the onboarding answers into an ordered list of songs. */
object SetPlan {
    /** CI only: opens the set screen so both layouts can be photographed. */
    /** CI only: start the set as soon as it is built, so the deck handover can be read from the log. */
    @Volatile var autoStart = false

    private val forceState = androidx.compose.runtime.mutableStateOf(false)
    var forceOpen: Boolean
        get() = forceState.value
        set(v) { forceState.value = v }

    /** Energy curve by night stage: warming builds, peak stays high, winding down eases off. */
    fun energyFor(i: Int, n: Int): Int {
        val stage = NightPick.chosen()
        val x = if (n <= 1) 0f else i.toFloat() / (n - 1)
        return when (stage) {
            "Only bangers" -> 9
            "Warming up" -> (4 + 6 * x).toInt().coerceIn(1, 10)
            "Peak" -> (8 + (if (i % 3 == 0) 2 else 1)).coerceIn(1, 10)
            "Winding down" -> (10 - 6 * x).toInt().coerceIn(1, 10)
            else -> (6 + (if (i % 2 == 0) 1 else 0)).coerceIn(1, 10)
        }
    }

    /**
     * The set as the player will play it: songs for the chosen languages, ordered by the backend's planner when it
     * answers, with each song's hook range worked out locally (the planner never hears audio).
     */
    suspend fun cues(ctx: android.content.Context, fast: Boolean = false): List<SetDeck.Cue> {
        val pools = buildPools(ctx, fast)
        if (pools.language.isEmpty() && pools.chart.isEmpty() && pools.artistSongs.values.all { it.isEmpty() }) return emptyList()
        // one source of truth for the answers: the same object every screen shows
        val answer = Builder.answer()
        // the planner is asked for real ratings and a reason per song, with a ceiling; if it does not answer the chain
        // still runs, on the room's own energy curve (Ayush, Dec 14)
        val candidates = (pools.artistSongs.values.flatten() + pools.language + pools.chart).distinctBy { it.id }
        val rows = if (fast) null else try {
            kotlinx.coroutines.withTimeoutOrNull(20_000) {
                Gateway.plan(
                    languages = answer.languages.toList(),
                    kinds = KindPick.current().map { it.substringAfter("|") },
                    night = answer.night,
                    crowd = answer.crowd,
                    songs = candidates.map { Gateway.Song(it.title, it.artist, "", it.cover, it.id) },
                    party = answer.occasion,
                )
            }
        } catch (e: Exception) { android.util.Log.i("WavySet", "planner failed: " + (e.message ?: "?")); null }
        val ratingById = HashMap<String, Int>()
        val whyById = HashMap<String, String>()
        rows?.forEach { r ->
            val t = r.id.toIntOrNull()?.let { candidates.getOrNull(it) } ?: candidates.firstOrNull { it.id == r.id }
            t?.let { ratingById[it.id] = r.energy; if (r.why.isNotBlank()) whyById[it.id] = r.why }
        }
        val picks = SetFilter.select(
            answer = answer,
            artistSongs = pools.artistSongs,
            languagePool = pools.language,
            chartPool = pools.chart,
            playedIds = Played.ids(),
            rating = { ratingById[it.id] },
        )
        val reasons = picks.groupingBy { it.reason }.eachCount()
        android.util.Log.i("WavySet", "plan answer langs=" + answer.languages + " artists=" + answer.artists +
            " night=" + answer.night + " crowd=" + answer.crowd + " occasion=" + answer.occasion +
            " rated=" + ratingById.size + " picks=" + picks.size + " reasons=" + reasons +
            " obeys=" + SetFilter.obeys(answer, picks))
        picks.take(10).forEach { android.util.Log.i("WavySet", "pick " + it.track.title + " · " + it.track.artist + " · " + it.reason + " · e" + it.energy) }
        // only the first few hooks are worked out now: the deck works a song out when it is about to load it
        return picks.mapIndexed { i, p ->
            val (a, b) = if (i < 3) try { Hook.range(ctx, p.track, p.energy) } catch (e: Exception) { 0L to 0L } else 0L to 0L
            SetDeck.Cue(p.track, a, b, p.energy, whyById[p.track.id] ?: p.reason)
        }
    }

    /** The three pools the chain draws from, in its own order of preference. */
    class Pools(val artistSongs: Map<String, List<Track>>, val language: List<Track>, val chart: List<Track>)

    /** A song whose source refused to play in the last day is left out of the pools. */
    fun alive(t: Track): Boolean {
        val at = try { S.s("dead_" + t.id).toLongOrNull() ?: 0L } catch (e: Exception) { 0L }
        return at == 0L || System.currentTimeMillis() - at > 24 * 3_600_000L
    }

    suspend fun buildPools(ctx: android.content.Context, fast: Boolean = false): Pools {
        ArtistPick.load()
        val selection = Builder.langs()
        if (selection.isEmpty()) return Pools(emptyMap(), emptyList(), emptyList())
        val langs = if (selection == setOf("any")) listOf("hindi", "punjabi", "tamil", "telugu") else selection.filterNot { it == "any" }
        val guests = ArtistPick.current().toList()
        val artistSongs = LinkedHashMap<String, List<Track>>()
        for (g in guests) {
            val found = try { kotlinx.coroutines.withTimeoutOrNull(7_000) { Gateway.recommend(g, 20) } } catch (e: Exception) { null }
            val list = (found ?: emptyList()).mapNotNull { sg ->
                val id = sg.link.orEmpty().substringAfter("v=", "").substringBefore("&")
                if (id.isBlank()) null else Track(id, sg.title, sg.artist.ifBlank { g }, sg.cover, 0, null, sg.album)
            }
            artistSongs[g] = LangGuard.strictFilter(list, selection).filter(::alive)
            android.util.Log.i("WavySet", "artist pool " + g + " songs=" + list.size)
        }
        val guestIds = artistSongs.values.flatten().map { it.id }.toSet()
        // A picked artist is the point of the set. While the quick pass is still fetching their songs, nothing else is
        // allowed to stand in for them: the set used to open on a language fill by another artist while the picked
        // artist's song sat in the queue behind it (Ayush, 14 Dec: "dusare artist ka song aa gaya").
        if (guests.isNotEmpty() && guestIds.isEmpty()) {
            android.util.Log.i("WavySet", "guest pool came back empty for " + guests.size + " artists, falling through to the fills")
        }
        if (guests.isNotEmpty() && fast && guestIds.isNotEmpty()) {
            android.util.Log.i("WavySet", "fast pass: guest songs only (" + guestIds.size + ")")
            return Pools(artistSongs, emptyList(), emptyList())
        }
        val language = LinkedHashMap<String, Track>()
        for (l in langs) {
            // the same widened pool the language cards read, so a card and the builder never disagree about how many
            // songs a language has. A cached pool is instant; a cold one is given a few seconds and then the chart.
            val list = try {
                LangPool.offered(kotlinx.coroutines.withTimeoutOrNull(8_000) { LangPool.ensure(l) } ?: LangPool.cached(l))
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { emptyList() }
            // strict: a chart carries neighbours (the Hindi chart holds Punjabi and English hits), and only the chosen
            // languages may reach the set. A song whose language cannot be read is left out rather than guessed in.
            val kept = LangGuard.strictFilter(list, selection)
            kept.forEach { if (it.id !in guestIds && alive(it)) language.putIfAbsent(it.id, it) }
        }
        // the kinds the room picked widen the pool on purpose: each one asks the catalogue for its own songs in that
        // language, so a tile that offers a kind has a real pool behind it (Main, 14 Dec: a tile said "2 ready")
        if (!fast) {
            for (sel in KindPick.current()) {
                val lang = sel.substringBefore("|"); val kind = sel.substringAfter("|")
                if (lang.isBlank() || kind.isBlank()) continue
                val got = try { kotlinx.coroutines.withTimeoutOrNull(12_000) { KindPick.pool(lang, kind, 80) } ?: emptyList() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { emptyList() }
                val kept = LangGuard.strictFilter(got, selection)
                var added = 0
                kept.forEach { if (it.id !in guestIds && alive(it) && language.putIfAbsent(it.id, it) == null) added++ }
                android.util.Log.i("WavySet", "kind pool " + lang + "/" + kind + " got=" + got.size + " added=" + added)
            }
        }
        val hits = if (fast) emptySet<String>() else try { hitsChart() } catch (e: Exception) { emptySet<String>() }
        val chart = LinkedHashMap<String, Track>()
        if (!fast) try {
            val national = loadChart()
            // the national hits chart is every language at once, so it is filtered the same way before it can fill a set
            val usable = LangGuard.strictFilter(national, selection)
            usable.forEach { if (it.id !in guestIds && it.id !in language) chart.putIfAbsent(it.id, it) }
        } catch (e: Exception) { }
        android.util.Log.i("WavySet", "pools langs=" + langs.joinToString(",") + " artists=" + guests.size +
            " artistSongs=" + guestIds.size + " language=" + language.size + " chart=" + chart.size + " hits=" + hits.size)
        return Pools(artistSongs, language.values.toList(), chart.values.toList())
    }

    /** Songs for the chosen languages, from the same lists the app already plays. */
    suspend fun build(ctx: android.content.Context): List<Track> {
        // the saved guest list has to be in memory before the set is built, not only while the artist screen is open
        ArtistPick.load()
        val selection = Builder.langs()
        if (selection.isEmpty()) return emptyList()
        val langs = if (selection == setOf("any")) listOf("hindi", "punjabi", "tamil", "telugu") else selection.filterNot { it == "any" }
        // "Any language" means a mix: the widest lists the app already has, not one language's charts
        val out = LinkedHashMap<String, Track>()
        // quality signal: where the song sits in its language chart, and whether it is on the national hits chart.
        // That is the only real popularity data the catalogue has (no play counts), so it decides the pool
        val pos = HashMap<String, Int>()
        val want = 30
        for (l in langs) {
            val list = try { LangPool.offered(LangPool.ensure(l)) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { emptyList() }
            LangGuard.strictFilter(list, selection).forEachIndexed { i, t -> out.putIfAbsent(t.id, t); if (i < (pos[t.id] ?: 99)) pos[t.id] = i }
        }
        val hits = try { hitsChart() } catch (e: Exception) { emptySet<String>() }
        android.util.Log.i("WavySet", "pool=" + out.size + " hitsChart=" + hits.size)
        // the guest list comes first and it is fetched, not just reordered: the charts rarely hold the artists picked,
        // so the set used to ignore the answer entirely (Ayush, Dec 14: "jo artist select kiye uske according nahi aaya")
        val guests = ArtistPick.current().toList()
        val guestTracks = ArrayList<Track>()
        // asked one by one with a ceiling each and a ceiling on the whole round, so a slow artist cannot hold the
        // build up and the set still opens
        val found = ArrayList<Pair<String, List<Gateway.Song>>>()
        val guestStart = android.os.SystemClock.uptimeMillis()
        for (g in guests.take(6)) {
            if (android.os.SystemClock.uptimeMillis() - guestStart > 12_000L) break
            val r = try { kotlinx.coroutines.withTimeoutOrNull(6_000) { Gateway.recommend(g, 6) } } catch (e: Exception) { null }
            found.add(g to (r ?: emptyList()))
        }
        for ((g, songs) in found) {
            songs.forEach { sg ->
                val id = sg.link.orEmpty().substringAfter("v=", "").substringBefore("&")
                if (id.isNotBlank() && guestTracks.none { it.id == id } && out.values.none { it.id == id }) {
                    val candidate = Track(id, sg.title, sg.artist.ifBlank { g }, sg.cover, 0, null, sg.album)
                    if (LangGuard.eligible(candidate, selection)) guestTracks.add(candidate)
                }
            }
            android.util.Log.i("WavySet", "guest " + g + " songs=" + songs.size)
        }
        // nothing already heard in this session comes back (Ayush, Dec 13): a song plays once, then the set picks past it
        var tracks = Played.filter(out.values.toList()).ifEmpty { out.values.toList() }
        if (guestTracks.isNotEmpty()) {
            // the picked artists lead, the charts fill in behind them
            tracks = Played.filter(guestTracks).ifEmpty { guestTracks } + tracks.filter { t -> guestTracks.none { it.id == t.id } }
        }
        android.util.Log.i("WavySet", "guest list=" + guests.joinToString(",") + " guestSongs=" + guestTracks.size + " total=" + tracks.size)
        // score every candidate: a picked artist wins, then a national hit, then a high chart position
        val scored = tracks.map { t ->
            val guest = guests.any { g -> t.artist.contains(g, true) }
            val rank = pos[t.id] ?: 60
            val score = (if (guest) 400 else 0) + (if (t.id in hits) 150 else 0) + (120 - rank.coerceIn(0, 60))
            val why = when {
                guest -> "picked artist"
                t.id in hits -> "hits chart"
                else -> "chart #" + (rank + 1)
            }
            Triple(t, score, why)
        }.sortedByDescending { it.second }
        scored.take(12).forEach { android.util.Log.i("WavySet", "pick " + it.first.title + " why=" + it.third + " score=" + it.second) }
        tracks = scored.map { it.first }.take(want)
        android.util.Log.i("WavySet", "picked=" + tracks.size + " from=" + scored.size)
        // the language lists can come back empty on a fresh account; the charts are always there
        if (tracks.isEmpty()) {
            // even the last resort stays inside the chosen languages
            val chartNow = try { loadChart() } catch (e: Exception) { emptyList() }
            tracks = LangGuard.strictFilter(chartNow, selection).take(want)
            android.util.Log.i("WavySet", "plan fell back to the charts: " + tracks.size)
        }
        android.util.Log.i("WavySet", "plan langs=" + langs.joinToString(",") + " songs=" + tracks.size + " night=" + NightPick.chosen() + " crowd=" + CrowdPick.chosen())
        return tracks
    }
}

/**
 * What the builder heard, before anything is built (Ayush, Dec 13: "is screen se pehle ek aur screen aani chahiye").
 * The answers as chips, one tap back to change them, and one button that actually starts the set.
 */
@Composable
fun SetConfirmScreen(onEdit: () -> Unit, onClose: () -> Unit, onBuild: () -> Unit, onBack: () -> Unit = onEdit) {
    val ink = Color(0xFF070707)
    val accent = Theming.cur().accent
    val langs = LangPick.current()
    val kinds = KindPick.current()
    val night = NightPick.chosen()
    val crowd = CrowdPick.chosen()
    BoxWithConstraints(Modifier.fillMaxSize().background(ink).drawBehindPinkBloom()) {
        val wide = maxWidth >= 600.dp
        val pad = if (wide) 40.dp else 24.dp
        Column(Modifier.fillMaxSize().widthIn(max = 1100.dp).align(Alignment.TopCenter).padding(horizontal = pad).verticalScroll(rememberScrollState())) {
            Row(Modifier.fillMaxWidth().padding(top = 28.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Wavy", style = TextStyle(fontFamily = Anton, fontSize = 30.sp, letterSpacing = 5.sp, color = accent))
                Spacer(Modifier.weight(1f))
                Text("CHANGE ANSWERS", Modifier.clickable { onEdit() }, style = TextStyle(fontFamily = Anton, fontSize = 20.sp, letterSpacing = 2.sp, color = Color.White.copy(alpha = 0.75f)))
                Box(Modifier.padding(start = 16.dp).size(40.dp).clip(CircleShape).border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape).clickable { onClose() }, contentAlignment = Alignment.Center) { Text("✕", style = TextStyle(fontSize = 16.sp, color = Color.White)) }
            }
            Spacer(Modifier.height(if (wide) 40.dp else 28.dp))
            Text("Ready to build", style = TextStyle(fontFamily = Anton, fontSize = if (wide) 72.sp else 52.sp, lineHeight = (if (wide) 66f else 48f).sp, color = Color.White))
            Text("Here is what the set will be made of. Change anything, or build it.", Modifier.padding(top = 12.dp), style = TextStyle(fontFamily = Inter, fontSize = 18.sp, color = Color.White.copy(alpha = 0.6f)))
            Spacer(Modifier.height(24.dp))
            listOf(
                "Languages" to (if (langs.isEmpty() || "any" in langs) "Any language" else langs.joinToString(", ") { it.replaceFirstChar { c -> c.uppercase() } }),
                "Kinds" to (if (kinds.isEmpty()) "Anything in those languages" else kinds.map { it.substringAfter("|") }.joinToString(", ")),
                "The night" to night.ifBlank { "Not set" },
                "The crowd" to crowd.ifBlank { "Not set" },
                "Guest list" to (ArtistPick.current().take(6).joinToString(", ").ifBlank { "Surprise me" }),
            ).forEach { (k, v) ->
                Column(Modifier.fillMaxWidth().padding(vertical = 5.dp).clip(RoundedCornerShape(18.dp)).background(Color.White.copy(alpha = 0.05f)).clickable { onEdit() }.padding(horizontal = 18.dp, vertical = 16.dp)) {
                    Text(k.uppercase(), style = TextStyle(fontFamily = Inter, fontSize = 12.sp, letterSpacing = 2.sp, color = Color.White.copy(alpha = 0.45f)))
                    Text(v, Modifier.padding(top = 4.dp), style = TextStyle(fontFamily = Inter, fontSize = 19.sp, color = Color.White))
                }
            }
            Spacer(Modifier.height(28.dp))
            Text("BUILD MY SET", Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(accent).clickable { onBuild() }.padding(vertical = 20.dp), style = TextStyle(fontFamily = Anton, fontSize = 26.sp, letterSpacing = 2.sp, color = ink), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Spacer(Modifier.height(40.dp))
        }
    }
}
