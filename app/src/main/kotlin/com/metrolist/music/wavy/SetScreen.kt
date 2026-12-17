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
import kotlinx.coroutines.async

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
    var cues by remember { mutableStateOf<List<SetDeck.Cue>>(emptyList()) }
    var building by remember { mutableStateOf(true) }
    var editIdx by remember { mutableStateOf(-1) }   // the row whose hook is being edited
    var reqOpen by remember { mutableStateOf(false) }
    var reqQ by remember { mutableStateOf("") }
    var reqRes by remember { mutableStateOf<List<SetDeck.Cue>>(emptyList()) }
    var reqNote by remember { mutableStateOf("") }

    val emptyMessage = androidx.compose.ui.res.stringResource(com.wavy.music.R.string.wavy_famous_set_empty)
    val requestEmpty = androidx.compose.ui.res.stringResource(com.wavy.music.R.string.wavy_famous_request_empty)
    var buildError by remember { mutableStateOf("") }
    var buildTry by remember { mutableStateOf(0) }
    // While the build runs, the songs that already passed the cheap gates are shown as they arrive, so the screen fills
    // from the top instead of holding skeletons until the last analysis finishes (main, 17 Dec).
    LaunchedEffect(buildTry) {
        repeat(120) {
            if (cues.isNotEmpty()) return@LaunchedEffect
            val p = SetPlan.partial
            if (p.isNotEmpty()) { cues = p; return@LaunchedEffect }
            kotlinx.coroutines.delay(500)
        }
    }
    LaunchedEffect(buildTry) {
        building = true
        SetPlan.partial = emptyList()
        buildError = ""
        var timedOut = false
        cues = try {
            val built = kotlinx.coroutines.withTimeoutOrNull(35_000) { SetPlan.cues(ctx) }
            if (built == null) { timedOut = true; emptyList() } else built
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { emptyList() }
        android.util.Log.i("WavySet", "set built with " + cues.size + " songs try=" + buildTry + " timedOut=" + timedOut)
        // A set that cannot reach the floor says what was short and how many songs it needs, in the engine's own
        // words, instead of a generic line: the sentence names the floor (30) and the next thing to try (Main, 16 Dec).
        // A build that ran out of time is not a build that found nothing. Saying "no proven hits" when nothing was ever
        // proven or rejected is a claim that is not true, and it sends him to change his mood for no reason (main, 17 Dec).
        if (cues.isEmpty()) buildError = when {
            timedOut -> "Building the set took longer than 35 seconds, so nothing was ready in time. Try again, or pick fewer languages."
            else -> SetPlan.lastNote.ifBlank { emptyMessage }
        }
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
            SetDeck.start(ctx, cues)
            PartyPlayerState.open = true
            android.util.Log.i("WavySet", "ci autostart with " + cues.size + " songs")
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(ink).drawBehindPinkBloom()) {
        val wide = maxWidth >= Breakpoints.MEDIUM_DP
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
                if (building) "Building the set..." else androidx.compose.ui.res.stringResource(com.wavy.music.R.string.wavy_famous_set_count, cues.size),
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
                Text(androidx.compose.ui.res.stringResource(com.wavy.music.R.string.wavy_search_matched_set), Modifier.weight(1f, fill = false), style = TextStyle(fontFamily = Inter, fontSize = 16.sp, color = Color.White.copy(alpha = 0.6f)),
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

        // Search can reorder approved tracks, never add an unverified one.
        if (reqOpen) {
            androidx.compose.ui.window.Dialog(onDismissRequest = { reqOpen = false }) {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Color(0xFF141014)).padding(20.dp)) {
                    Text(androidx.compose.ui.res.stringResource(com.wavy.music.R.string.wavy_search_matched_set), style = TextStyle(fontFamily = Anton, fontSize = 26.sp, letterSpacing = 2.sp, color = Color.White))
                    Text(androidx.compose.ui.res.stringResource(com.wavy.music.R.string.wavy_search_matched_set_help), Modifier.padding(top = 4.dp),
                        style = TextStyle(fontFamily = Inter, fontSize = 13.sp, color = Color.White.copy(alpha = 0.55f)))
                    Box(Modifier.fillMaxWidth().padding(top = 14.dp).clip(RoundedCornerShape(14.dp))
                        .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(14.dp)).padding(horizontal = 14.dp, vertical = 12.dp)) {
                        if (reqQ.isEmpty()) Text("Song or artist", style = TextStyle(fontFamily = Inter, fontSize = 15.sp, color = Color.White.copy(alpha = 0.4f)))
                        androidx.compose.foundation.text.BasicTextField(value = reqQ, onValueChange = { reqQ = it }, singleLine = true,
                            textStyle = TextStyle(fontFamily = Inter, fontSize = 15.sp, color = Color.White),
                            cursorBrush = androidx.compose.ui.graphics.SolidColor(accent), modifier = Modifier.fillMaxWidth())
                    }
                    Text("SEARCH", Modifier.padding(top = 12.dp).clip(RoundedCornerShape(50)).background(accent)
                        .clickable {
                            if (reqQ.isBlank()) return@clickable
                            val query = reqQ.trim()
                            reqRes = cues.filter { it.track.title.contains(query, true) || it.track.artist.contains(query, true) }.take(8)
                            reqNote = if (reqRes.isEmpty()) requestEmpty else ""
                        }.padding(horizontal = 20.dp, vertical = 10.dp),
                        style = TextStyle(fontFamily = Anton, fontSize = 18.sp, letterSpacing = 2.sp, color = ink))
                    reqRes.forEach { candidate ->
                        val sg = candidate.track
                        Row(Modifier.fillMaxWidth().padding(top = 10.dp).clickable {
                            if (cues.none { it.track.id == sg.id }) return@clickable
                            val first = cues.firstOrNull()?.track?.id
                            if (first != sg.id) cues = listOf(candidate) + cues.filterNot { it.track.id == sg.id }
                            reqNote = sg.title
                            reqOpen = false; reqRes = emptyList(); reqQ = ""
                        }, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(sg.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(fontFamily = Inter, fontSize = 15.sp, color = Color.White))
                                Text(sg.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(fontFamily = Inter, fontSize = 13.sp, color = Color.White.copy(alpha = 0.55f)))
                            }
                        }
                    }
                    if (reqRes.isEmpty() && reqNote == requestEmpty) Text(requestEmpty, Modifier.padding(top = 10.dp), style = TextStyle(color = accent))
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
                    SetDeck.start(ctx, cues)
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

    /** What the last build was made of, so the screen can say it in one line instead of only a song count. */
    @Volatile var lastNote = ""

    /**
     * Songs the build already knows are playable, published as soon as the cheap gates have run and before the audio work
     * finishes. The screen shows these instead of skeletons while the rest of the build runs, so a slow build gives him a
     * usable partial set rather than a spinner and then nothing (main, 17 Dec).
     */
    @Volatile var partial: List<SetDeck.Cue> = emptyList()

    suspend fun cues(ctx: android.content.Context): List<SetDeck.Cue> {
        val started = System.currentTimeMillis()
        val answer = Builder.answer()
        val kinds = KindPick.current()
        if (answer.languages.isEmpty()) return emptyList()
        val selected = answer.languages - "any"
        val southern = listOf("tamil", "telugu", "kannada", "malayalam")
        val regional = listOf("hindi", "punjabi", "bhojpuri", "haryanvi") + southern
        val explicit = selected.isNotEmpty()
        val langs = when {
            !explicit -> regional
            "south" in selected -> (selected - "south") + southern
            else -> selected
        }.toList()
        // Refresh what he actually plays, in the background, at most every six hours and never on mobile data.
        if (Refresh.mayWarm(ctx)) {
            val warm = langs.take(3)
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                warm.forEach { lang ->
                    runCatching { LangPool.ensure(lang) }
                    // The four southern charts cannot prove their own songs, so their own lists warm the pool here,
                    // in the background: the language screen never waits on this.
                    runCatching { LangWarm.refresh(lang) }
                }
            }
        }
        // A pool already on the phone is used as it is. Only an explicit pick, or the two languages the app opens on,
        // pays for a fresh chart: a cold "Any language" used to wait on seven charts before it could pick a song.
        val mayFetch = if (explicit) langs.toSet() else setOf("hindi", "punjabi")
        val ranked = kotlinx.coroutines.coroutineScope {
            val limit = kotlinx.coroutines.sync.Semaphore(3)
            langs.map { lang -> async {
                val have = LangPool.cached(lang)
                if (have.size >= SetAdmission.MIN_SET && LangPool.fresh(lang)) return@async have
                if (lang !in mayFetch) return@async have
                limit.acquire()
                try {
                    kotlinx.coroutines.withTimeoutOrNull(6_000) { LangPool.ensure(lang) } ?: have
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) { have }
                finally { limit.release() }
            } }.map { it.await() }
        }
        val tPools = System.currentTimeMillis()
        // Preserve each language's evidence order and interleave languages. Tracks never come from outside these pools.
        val candidates = (0 until (ranked.maxOfOrNull { it.size } ?: 0)).flatMap { i -> ranked.mapNotNull { it.getOrNull(i) } }
        val played = Played.ids()
        val moment = SetAdmission.key(answer.occasion)
        // The chart is thin next to what the playlists hold: Hindi has 83 proven chart and curated songs, while the
        // playlist that names each kind carries 90-300 more (measured, 16 Dec). So every requested kind also draws
        // from the playlists that name it, and the songs it brings are marked as belonging to that kind.
        val extra = ArrayList<Track>()
        val extraListed = HashMap<Pair<String, String>, MutableSet<String>>()
        if (kinds.isNotEmpty() || moment.isNotBlank()) {
            val asked = (kinds.mapNotNull { raw ->
                raw.substringBefore('|').let { l -> LangGuard.canonical(l) to SetAdmission.key(raw.substringAfter('|')) }
            } + langs.map { it to moment.takeIf { m -> m.isNotBlank() } })
                .filter { it.second != null }.map { it.first to it.second!! }.distinct().take(4)
            for ((lang, kind) in asked) {
                val got = SetMoodEvidence.tracks(lang, kind)
                if (got.isNotEmpty()) {
                    LangGuard.rememberChart(lang, got)
                    extra += got.filter { it.id !in played && !Refresh.Dead.isDead(it.id) }
                    extraListed.getOrPut(lang to kind) { HashSet() } += got.map { it.id }
                }
            }
        }
        // The guest list is supply, not a filter. A singer's famous songs live on their own page, not in the chart:
        // of the ten Punjabi artists picked on 16 Dec, the chart and curated pool carried six of their 966 top songs,
        // which is why picking artists used to shrink the set instead of filling it. So every picked artist is read
        // from their page, most played first, and those songs join the pool for the language the artist belongs to.
        val artistPicked = HashSet<String>()
        if (answer.artists.isNotEmpty()) {
            val want = answer.artists.toList().take(6)
            val fetched = kotlinx.coroutines.coroutineScope {
                val limit = kotlinx.coroutines.sync.Semaphore(3)
                want.map { name -> async {
                    limit.acquire()
                    try { name to ArtistSupply.tracks(name) }
                    catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (e: Exception) { name to emptyList<Track>() }
                    finally { limit.release() }
                } }.map { it.await() }
            }
            for ((name, list) in fetched) {
                if (list.isEmpty()) { android.util.Log.i("WavySet", "artist=$name supply=0"); continue }
                // The artist's language is read from his own songs first: whichever picked language they already
                // verify to. With a single language picked there is nothing to read, so that is the answer.
                val lang = langs.firstOrNull { l -> list.any { LangGuard.verifiedLanguage(it) == l } }
                    ?: langs.firstOrNull() ?: "punjabi"
                // A song whose own title says another language (a Hindi film track by a Punjabi singer) is not
                // relabelled: it is left out of this artist's supply instead.
                val usable = list.filter { t -> LangGuard.verifiedLanguage(t)?.let { it == lang } ?: true }
                if (usable.isEmpty()) { android.util.Log.i("WavySet", "artist=$name supply=${list.size} usable=0"); continue }
                LangGuard.rememberChart(lang, usable)
                extra += usable.filter { it.id !in played && !Refresh.Dead.isDead(it.id) }
                artistPicked += usable.map { it.id }
                android.util.Log.i("WavySet", "artist=$name lang=$lang supply=${list.size} usable=${usable.size}")
            }
        }
        // The cheap gates run first, so audio is only ever measured for a song that could actually be played.
        val available = SetAdmission.survivors((candidates + extra.distinctBy { it.id }), answer, played)
        // published before the audio work starts: these songs passed every cheap gate, so they are the honest partial
        partial = available.take(40).map { SetDeck.Cue(it, 0L, 0L, 0) }
        val profiles = available.mapNotNull { t -> SetMoodEvidence.cached(t.id)?.let { t.id to it } }.toMap().toMutableMap()
        val moodNeeded = SetAdmission.needsAudio(answer, kinds)
        val membership = if (moodNeeded) kotlinx.coroutines.coroutineScope {
            val sizes = langs.mapIndexed { i, l -> l to ranked[i].size }.toMap()
            val requested = langs.flatMap { lang ->
                val styles = kinds.mapNotNull { raw ->
                    val code = LangGuard.canonical(raw.substringBefore('|'))
                    raw.substringAfter('|', "").takeIf { code == lang || code == "any" || (code == "south" && lang in southern) }?.let(SetAdmission::key)
                }
                (styles + listOf(moment) + if (moment == "birthday") listOf("party") else emptyList())
                    .filter { it.isNotBlank() }.distinct().map { lang to it }
            }.distinct()
                // the occasion first, then the languages with the most to choose from, and never more than ten lookups
                .sortedWith(compareBy({ if (it.second == moment) 0 else 1 }, { -(sizes[it.first] ?: 0) }))
                .take(10)
            val limit = kotlinx.coroutines.sync.Semaphore(4)
            requested.map { pair -> async {
                limit.acquire()
                try { pair to SetMoodEvidence.membership(pair.first, pair.second) } finally { limit.release() }
            } }.map { it.await() }.toMap()
        } else emptyMap()
        val tEvidence = System.currentTimeMillis()
        if (moodNeeded) {
            // Playlist-listed songs first: they are the ones a mood can still be proven for.
            val listed = membership.values.flatten().toHashSet()
            val cold = available.filterNot { it.id in profiles }.distinctBy { it.id }
                .sortedByDescending { it.id in listed }.take(SetMoodEvidence.COLD_LIMIT)
            kotlinx.coroutines.withTimeoutOrNull(9_000) {
                cold.chunked(3).forEach { group ->
                    group.map { t -> async { SetMoodEvidence.measure(ctx, t)?.let { t.id to it } } }
                        .mapNotNull { it.await() }.forEach { (id, p) -> profiles[id] = p }
                }
            }
        }
        val listed = membership.toMutableMap()
        extraListed.forEach { (pair, ids) -> listed[pair] = listed[pair].orEmpty() + ids }
        // A mix or a set is never handed over short: the floor is thirty songs, the target forty, and the engine
        // widens the pool (audio, then the repeat window, then the kind) before it says there is not enough.
        val result = SetAdmission.select(available, answer, kinds, played, profiles, listed,
            TasteSignals::signals, SetAdmission.FLOOR, artistPicked)
        lastNote = result.note
        val picks = result.cues
        langs.forEach { lang ->
            val group = available.filter { LangGuard.verifiedLanguage(it) == lang }
            android.util.Log.i("WavySet", "lang=$lang famous=${group.size} energy=${group.count { it.id in profiles }} occasion=$moment selected=${picks.count { LangGuard.verifiedLanguage(it.track) == lang }}")
        }
        android.util.Log.i("WavySet", "plan songs=" + picks.size + " tier=" + result.tier + " stage=" + result.stage + " floor=" + SetAdmission.FLOOR + " target=" + SetAdmission.TARGET +
            " ms=" + (System.currentTimeMillis() - started) +
            " pools=" + (tPools - started) + " evidence=" + (tEvidence - tPools) + " audio=" + (System.currentTimeMillis() - tEvidence) +
            " candidates=" + candidates.size + " survivors=" + available.size + " measured=" + profiles.size +
            " membership=" + membership.size + (if (result.note.isBlank()) "" else " note=" + result.note))
        // The order the set is played in: tempo classes climb, a singer's songs run together, hits come early.
        val flowing = Flow.order(picks)
        android.util.Log.i("WavySet", "flow bands=" + flowing.map { Flow.band(it.energy) }.joinToString("") +
            " artists=" + flowing.map { QueueSeed.artistKey(it.track.artist) }.distinct().size)
        return flowing.map { p -> SetDeck.Cue(p.track, 0L, 0L, p.energy, p.reason) }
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
        val wide = maxWidth >= Breakpoints.MEDIUM_DP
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
