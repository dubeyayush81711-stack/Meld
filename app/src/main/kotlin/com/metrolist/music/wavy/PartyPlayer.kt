// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.animation.animateColorAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.em
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The party player: two decks, the hook marked on the wave, and one line that says what the app is doing.
 *
 * It is a window onto SetDeck, not a second player: every control here calls the same engine the set screen
 * started, so what is drawn and what is heard cannot drift apart.
 */
object PartyPlayerState {
    private val openState = androidx.compose.runtime.mutableStateOf(false)
    var open: Boolean
        get() = openState.value
        set(v) { openState.value = v }
    /** CI only: open straight on the full player for the song that is playing, so a run can photograph it. */
    var openBig: Boolean = false
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun PartyPlayerScreen(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val ink = Color(0xFF070707)
    val accent = Theming.cur().accent
    val scope = rememberCoroutineScope()
    val cur = SetDeck.nowPlaying
    val next = SetDeck.nextUp
    var agentLine by remember { mutableStateOf("Cueing the next track") }
    // reduced motion: the same screen with the movement taken out (Ayush, Dec 13)
    val lite = S.b("lite", false)
    // the row of the song that is playing opens the full player on it, so he lands where the music is (Ayush, 14 Dec)
    var big by remember { mutableStateOf(PartyPlayerState.openBig) }
    LaunchedEffect(Unit) { PartyPlayerState.openBig = false }

    // one back leaves the player: the same step the X takes, never a surprise
    BackHandler { onClose() }

    var aiOffline by remember { mutableStateOf(false) }
    var did by remember { mutableStateOf("nothing yet") }
    LaunchedEffect(cur?.track?.id, next?.track?.id) {
        // what the deck is doing, for the model to say in its own words
        val local = when {
            next == null -> "Holding this one, the next song is still loading"
            cur == null -> "Cueing the first track"
            cur.why.isNotBlank() -> cur.why
            else -> "Cutting at " + mmss2(cur.exitMs) + ", bringing the next one in"
        }
        agentLine = local
        val said = try {
            Gateway.say(
                now = cur?.track?.title ?: "", artist = cur?.track?.artist ?: "",
                cut = mmss2(cur?.exitMs ?: 0L), next = next?.track?.title ?: "",
                night = NightPick.chosen(), crowd = CrowdPick.chosen(), party = OccasionPick.current(),
                did = did,
            )
        } catch (e: Exception) { null }
        if (said != null) { agentLine = said.line; aiOffline = false } else { aiOffline = true }
    }

    // the hand-over: the song that just left slides off, the new one comes in from the side (spec: 1.5s bezier)
    val enter = remember { Animatable(1f) }
    LaunchedEffect(cur?.track?.id) {
        if (lite) { enter.snapTo(1f); return@LaunchedEffect }
        enter.snapTo(0f)
        enter.animateTo(1f, tween(1500, easing = androidx.compose.animation.core.CubicBezierEasing(0.76f, 0f, 0.18f, 1f)))
    }
    val p = enter.value
    // the changeover slab: a skewed accent band crosses the screen while the next deck takes over (spec, measured)
    val slab = remember { Animatable(0f) }
    LaunchedEffect(cur?.track?.id) {
        if (lite) return@LaunchedEffect
        slab.snapTo(0f)
        kotlinx.coroutines.delay(420)
        slab.animateTo(1f, tween(1050, easing = androidx.compose.animation.core.FastOutSlowInEasing))
        slab.snapTo(0f)
    }
    // the agent line types itself on, the way the recording shows it
    var shown by remember { mutableStateOf("") }
    LaunchedEffect(agentLine) {
        shown = ""
        for (i in 1..agentLine.length) {
            shown = agentLine.take(i)
            kotlinx.coroutines.delay(16)
        }
    }
    // the first-song hint: it is only useful before the listener knows they can drag the hook
    var hint by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(9000); hint = false }
    // CHANGE THE VIBE: the sheet edits the answers live and the queue is re-planned behind the song that is playing
    var sheet by remember { mutableStateOf(false) }
    var vNight by remember { mutableStateOf(NightPick.chosen()) }
    var vCrowd by remember { mutableStateOf(CrowdPick.chosen()) }
    var vLangs by remember { mutableStateOf(LangPick.current()) }
    var vArtists by remember { mutableStateOf(ArtistPick.current()) }
    var vKinds by remember { mutableStateOf(KindPick.current()) }
    var vParty by remember { mutableStateOf(OccasionPick.current()) }
    var catalogue by remember { mutableStateOf<List<String>>(emptyList()) }
    var replanning by remember { mutableStateOf(false) }
    LaunchedEffect(sheet) { if (sheet && catalogue.isEmpty()) catalogue = try { artistCatalogue() } catch (e: Exception) { emptyList() } }
    val changed = vNight != NightPick.chosen() || vCrowd != CrowdPick.chosen() || vLangs != LangPick.current() ||
        vArtists != ArtistPick.current() || vKinds != KindPick.current() || vParty != OccasionPick.current()

    val pulse = rememberInfiniteTransition(label = "pulse")
    val pulseA by pulse.animateFloat(0.55f, 1f, infiniteRepeatable(tween(1400), RepeatMode.Reverse), label = "a")

    val (tintA, tintB) = rememberSongTint(cur?.track?.id, cur?.track?.cover)
    val bgA by androidx.compose.animation.animateColorAsState(tintA, androidx.compose.animation.core.tween(420), label = "deckTintA")
    val bgB by androidx.compose.animation.animateColorAsState(tintB, androidx.compose.animation.core.tween(460), label = "deckTintB")
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().background(Brush.verticalGradient(listOf(bgA, bgB, ink)))) {
        val wide = maxWidth >= 600.dp
        val pad = if (wide) 40.dp else 20.dp
        val titleSize = if (wide) (maxWidth.value * 0.12f).coerceIn(56f, 150f).sp else 44.sp
        val slabWidth = maxWidth
        val total = ((cur?.track?.dur ?: 0) * 1000L).coerceAtLeast(1L)

        Column(Modifier.fillMaxSize().widthIn(max = 1100.dp).align(Alignment.TopCenter).padding(horizontal = pad, vertical = 16.dp)) {
            // top bar: the name, what this set is, the clock, and the way out
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Wavy", style = TextStyle(fontFamily = Anton, fontSize = 26.sp, letterSpacing = 5.sp, color = accent))
                Spacer(Modifier.width(12.dp))
                Row(Modifier.weight(1f, fill = false).clip(RoundedCornerShape(50)).border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(50))
                    .clickable { sheet = true }.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        Builder.summary(),
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                        style = TextStyle(fontFamily = Inter, fontSize = if (wide) 14.sp else 12.sp, color = Color.White.copy(alpha = 0.7f))
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("CHANGE", style = TextStyle(fontFamily = Anton, fontSize = if (wide) 13.sp else 11.sp, letterSpacing = 1.sp, color = accent))
                }
                Spacer(Modifier.weight(1f))
                // pause, with the clock the spec asks for
                Row(Modifier.clip(RoundedCornerShape(50)).border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(50))
                    .clickable { SetDeck.togglePause() }.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (SetDeck.playing) "❚❚" else "▶", style = TextStyle(fontFamily = Inter, fontSize = 13.sp, color = Color.White))
                    Spacer(Modifier.width(8.dp))
                    Text(mmss2(SetDeck.positionMs) + " / " + mmss2(cur?.track?.dur?.times(1000L) ?: 0L),
                        style = TextStyle(fontFamily = Anton, fontSize = if (wide) 15.sp else 13.sp, letterSpacing = 1.sp, color = Color.White.copy(alpha = 0.8f)))
                }
                Spacer(Modifier.width(10.dp))
                Box(Modifier.size(42.dp).clip(CircleShape).border(1.dp, Color.White.copy(alpha = 0.3f), CircleShape).clickable { onClose() },
                    contentAlignment = Alignment.Center) { Text("✕", style = TextStyle(fontFamily = Inter, fontSize = 16.sp, color = Color.White.copy(alpha = 0.85f))) }
            }

            Spacer(Modifier.height(if (wide) 22.dp else 14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                val liveA = SetDeck.deck == "A"
                // the live deck breathes; the other one waits its turn
                Box(Modifier.size(8.dp).graphicsLayer { alpha = if (lite) 1f else pulseA }.clip(CircleShape).background(accent))
                Spacer(Modifier.width(8.dp))
                Text("DECK " + (if (liveA) "A" else "B"), style = TextStyle(fontFamily = Anton, fontSize = 15.sp, letterSpacing = 3.sp, color = Color.White))
                Spacer(Modifier.width(8.dp))
                // LIVE means the audio is actually moving. A player that was told to play but is not is "STARTING",
                // so the screen can never claim sound that is not there (Ayush, 14 Dec: LIVE at 0:00, no audio).
                Text(
                    if (SetDeck.audioMoving) "· LIVE" else if (SetDeck.playing) "· STARTING" else "· PAUSED",
                    style = TextStyle(fontFamily = Anton, fontSize = 15.sp, letterSpacing = 3.sp, color = if (SetDeck.audioMoving) accent else Color.White.copy(alpha = 0.45f))
                )
                Spacer(Modifier.width(16.dp))
                Text("DECK " + (if (liveA) "B" else "A") + " · CUE", style = TextStyle(fontFamily = Anton, fontSize = 15.sp, letterSpacing = 3.sp, color = Color.White.copy(alpha = 0.35f)))
                if (SetDeck.countdown > 0 && next != null) {
                    Spacer(Modifier.weight(1f))
                    Text("MIXING IN " + SetDeck.countdown, style = TextStyle(fontFamily = Anton, fontSize = 15.sp, letterSpacing = 2.sp, color = accent))
                }
            }

            Spacer(Modifier.height(if (wide) 14.dp else 8.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            // the song block: this is what moves during a hand-over
            Column(Modifier.weight(1f).clickable { if (cur != null) big = true }.graphicsLayer {
                translationX = (1f - p) * size.width * 1.18f
                scaleX = 0.56f + 0.44f * p
                scaleY = 0.56f + 0.44f * p
                alpha = p * (if (SetDeck.playing) 1f else 0.35f)
            }) {
                Text((cur?.track?.title ?: "Nothing playing").uppercase(), maxLines = 3, overflow = TextOverflow.Ellipsis,
                    style = TextStyle(fontFamily = Anton, fontSize = titleSize, lineHeight = titleSize * 0.86f,
                        letterSpacing = (0.18f - 0.19f * p).em, color = Color.White))
                Text(cur?.track?.artist.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = TextStyle(fontFamily = Inter, fontSize = if (wide) 26.sp else 18.sp, color = Color.White.copy(alpha = 0.7f)))
            }
            // the deck that is waiting: named, with the song it holds, so the hand-over is never a surprise
            if (wide) Column(Modifier.widthIn(max = 320.dp).padding(start = 24.dp), horizontalAlignment = Alignment.End) {
                val liveA = SetDeck.deck == "A"
                Text("DECK " + (if (liveA) "B" else "A") + " · CUEING", style = TextStyle(fontFamily = Anton, fontSize = 14.sp, letterSpacing = 3.sp, color = Color.White.copy(alpha = 0.4f)))
                Text((next?.track?.title ?: "Nothing cued").uppercase(), maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = TextStyle(fontFamily = Anton, fontSize = 22.sp, lineHeight = 23.sp, color = Color.White.copy(alpha = 0.45f)), textAlign = androidx.compose.ui.text.style.TextAlign.End)
                Text(next?.track?.artist.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = TextStyle(fontFamily = Inter, fontSize = 14.sp, color = Color.White.copy(alpha = 0.35f)))
            }
            }

            Spacer(Modifier.height(if (wide) 14.dp else 8.dp))
            // the wave: drag IN or OUT and the cut moves for real
            Waveform(cur, accent, Modifier.fillMaxWidth().height(if (wide) 140.dp else 96.dp)) { a, b ->
                SetDeck.setHook(a, b)
                // it says what it learned, and the same cut comes back the next time this song is planned
                agentLine = "Noted: " + mmss2(a) + ". Drags like this teach me where " +
                    (cur?.track?.title ?: "this song") + " really kicks in"
                did = "dragged the hook to " + mmss2(a) + " on " + (cur?.track?.title ?: "this song")
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth()) {
                Text("IN " + mmss2(cur?.entryMs ?: 0L), style = TextStyle(fontFamily = Anton, fontSize = 14.sp, letterSpacing = 2.sp, color = accent))
                Spacer(Modifier.weight(1f))
                Text("OUT " + mmss2(cur?.exitMs ?: 0L), style = TextStyle(fontFamily = Anton, fontSize = 14.sp, letterSpacing = 2.sp, color = accent))
            }

            if (hint) Text("Don't like where it landed? Drag to your favourite part.",
                Modifier.padding(top = 6.dp),
                style = TextStyle(fontFamily = Inter, fontSize = if (wide) 14.sp else 12.sp, color = Color.White.copy(alpha = 0.55f)))
            Spacer(Modifier.height(if (wide) 14.dp else 8.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(if (aiOffline) "AGENT · OFFLINE" else "AGENT", style = TextStyle(fontFamily = Anton, fontSize = 14.sp, letterSpacing = 3.sp, color = accent))
                Spacer(Modifier.width(10.dp))
                Text(shown.uppercase(), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                    style = TextStyle(fontFamily = Inter, fontSize = if (wide) 15.sp else 13.sp, color = Color.White.copy(alpha = 0.75f)))
                Text("✕ REMOVE NEXT", Modifier.clickable { SetDeck.removeNext(ctx) }.padding(horizontal = 8.dp, vertical = 6.dp),
                    style = TextStyle(fontFamily = Anton, fontSize = 12.sp, letterSpacing = 1.sp, color = Color.White.copy(alpha = 0.6f)))
                Text("＋ PLAY NEXT", Modifier.clickable { SetDeck.skip(ctx) }.padding(horizontal = 8.dp, vertical = 6.dp),
                    style = TextStyle(fontFamily = Anton, fontSize = 12.sp, letterSpacing = 1.sp, color = accent))
            }

            // the debug line: what the player is actually doing, so a screenshot from a phone says enough
            if (S.b("dbg_player", false)) {
                Text(
                    "dbg  in " + mmss2(cur?.entryMs ?: 0L) + "  out " + mmss2(cur?.exitMs ?: 0L) +
                        "  pos " + mmss2(SetDeck.positionMs) + "  deck " + SetDeck.deck +
                        "  src " + SetDeck.source.ifBlank { "-" } +
                        (if (SetDeck.lastError.isNotBlank()) "  err " + SetDeck.lastError else ""),
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = TextStyle(fontFamily = Inter, fontSize = 11.sp, color = Color(0xFFB9B2C4))
                )
            }
            if (SetDeck.note.isNotBlank() || SetDeck.lastError.isNotBlank()) {
                Text(
                    (if (SetDeck.note.isNotBlank()) SetDeck.note else "This deck cannot play the song") +
                        (if (SetDeck.lastError.isNotBlank()) "  ·  " + SetDeck.lastError else "") +
                        "  ·  " + SetDeck.source.ifBlank { "no source" },
                    maxLines = 3, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp, end = 12.dp),
                    style = TextStyle(fontFamily = Inter, fontSize = 13.sp, lineHeight = 17.sp, color = accent))
            }

            Spacer(Modifier.weight(1f))
            Text("NEXT · " + (next?.track?.title ?: "-"), maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clickable { if (next != null) big = true },
                style = TextStyle(fontFamily = Inter, fontSize = 14.sp, color = Color.White.copy(alpha = 0.5f)))
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.weight(1f).height(if (wide) 92.dp else 68.dp).clip(RoundedCornerShape(24.dp))
                    .background(accent).clickable { SetDeck.skip(ctx) }, contentAlignment = Alignment.Center) {
                    Text("SKIP", style = TextStyle(fontFamily = Anton, fontSize = if (wide) 46.sp else 34.sp, letterSpacing = 3.sp, color = ink))
                }
                Box(Modifier.weight(1f).height(if (wide) 92.dp else 68.dp).clip(RoundedCornerShape(24.dp))
                    .border(3.dp, Color.White.copy(alpha = 0.75f), RoundedCornerShape(24.dp))
                    .clickable { SetDeck.playFullNow() }, contentAlignment = Alignment.Center) {
                    Text("PLAY FULL", style = TextStyle(fontFamily = Anton, fontSize = if (wide) 46.sp else 34.sp, letterSpacing = 3.sp, color = Color.White))
                }
            }
            Spacer(Modifier.height(10.dp))
            // minimise keeps the music going: the player drops away and the set carries on
            Text("MINIMISE", Modifier.align(Alignment.CenterHorizontally).clickable { onClose() }.padding(vertical = 6.dp),
                style = TextStyle(fontFamily = Anton, fontSize = 13.sp, letterSpacing = 3.sp, color = Color.White.copy(alpha = 0.45f)))
        }

        // the full player for the song the set is on right now
        if (big) BigSetPlayer(cur, next, accent, ink) { big = false }

        // the vibe sheet comes up on a spring and drops away quickly, so changing what plays next feels like one motion
        androidx.compose.animation.AnimatedVisibility(
            visible = sheet,
            enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(150)) +
                if (Reduce.on) androidx.compose.animation.EnterTransition.None
                else androidx.compose.animation.slideInVertically(androidx.compose.animation.core.spring(dampingRatio = 0.8f, stiffness = 340f)) { it },
            exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(140)) +
                if (Reduce.on) androidx.compose.animation.ExitTransition.None
                else androidx.compose.animation.slideOutVertically(androidx.compose.animation.core.tween(180)) { it / 2 },
        ) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.72f)).clickable { sheet = false }) {
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().widthIn(max = 760.dp)
                    .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(Color(0xFF121012))
                    .padding(20.dp).verticalScroll(rememberScrollState())) {
                    Text("CHANGE THE VIBE", style = TextStyle(fontFamily = Anton, fontSize = 28.sp, letterSpacing = 2.sp, color = Color.White))
                    Text("The song keeps playing. Whatever you change here changes what comes next.",
                        Modifier.padding(top = 4.dp),
                        style = TextStyle(fontFamily = Inter, fontSize = 13.sp, color = Color.White.copy(alpha = 0.55f)))

                    VibeChips("WHICH IN THE NIGHT", NightPick.OPTIONS.map { it.first }, accent, ink, { it == vNight }) { vNight = it }
                    VibeChips("HOW MANY GUESTS", CrowdPick.OPTIONS.map { it.first }, accent, ink, { it == vCrowd }) { vCrowd = it }
                    VibeChips("LANGUAGES", LangPick.LANGS.map { it.first }, accent, ink, { it in vLangs }) { k -> vLangs = if (k in vLangs) vLangs - k else vLangs + k }
                    if (catalogue.isNotEmpty()) VibeChips("ARTIST (OPTIONAL)", catalogue.take(24), accent, ink, { it in vArtists }) { a -> vArtists = if (a in vArtists) vArtists - a else vArtists + a }
                    val styleOpts = vLangs.flatMap { l -> KindPick.kinds(l) }.distinct().map { it.substringAfter("|") }
                    if (styleOpts.isNotEmpty()) VibeChips("STYLE (OPTIONAL)", styleOpts, accent, ink, { k -> vKinds.any { it.substringAfter("|").equals(k, true) } }) { k ->
                        vKinds = if (vKinds.any { it.substringAfter("|").equals(k, true) }) vKinds.filterNot { it.substringAfter("|").equals(k, true) }.toSet()
                        else vKinds + (vLangs.firstOrNull() ?: "hindi") + "|" + k
                    }
                    VibeChips("PARTY", OccasionPick.OPTIONS, accent, ink, { it == vParty }) { vParty = if (vParty == it) "" else it }

                    val label = when {
                        replanning -> "RE-PLANNING…"
                        !changed -> "NO CHANGES YET"
                        else -> "APPLY · KEEP PLAYING"
                    }
                    Text(label, Modifier.padding(top = 20.dp).fillMaxWidth()
                        .clip(RoundedCornerShape(50))
                        .background(if (changed && !replanning) accent else Color.White.copy(alpha = 0.12f))
                        .clickable(enabled = changed && !replanning) {
                            replanning = true
                            scope.launch {
                                NightPick.save(vNight)
                                CrowdPick.save(vCrowd)
                                LangPick.save(vLangs)
                                ArtistPick.save(vArtists)
                                KindPick.save(vKinds)
                                OccasionPick.save(vParty)
                                val fresh = try { SetPlan.cues(ctx) } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                                catch (e: Exception) { emptyList() }
                                if (fresh.isNotEmpty()) SetDeck.replan(ctx, fresh) else {
                                    SetDeck.stop()
                                    android.widget.Toast.makeText(ctx, com.wavy.music.R.string.wavy_famous_set_empty, android.widget.Toast.LENGTH_LONG).show()
                                }
                                replanning = false
                                sheet = false
                            }
                        }.padding(vertical = 16.dp),
                        style = TextStyle(fontFamily = Anton, fontSize = 20.sp, letterSpacing = 2.sp, color = if (changed && !replanning) ink else Color.White.copy(alpha = 0.5f)),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
        }

        // the slab rides over everything for about a second, then it is gone
        if (slab.value > 0.001f) {
            Box(Modifier.matchParentSize().clipToBounds()) {
                val w = slabWidth
                Box(Modifier.fillMaxHeight().width(w * 0.10f).offset(x = (slab.value * (w.value * 1.35f) - w.value * 0.2f).dp)
                    .graphicsLayer { rotationZ = -18f }.background(accent)) {
                    Text((next?.track?.title ?: "").uppercase(), maxLines = 3, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.align(Alignment.Center).graphicsLayer { rotationZ = 18f }.padding(6.dp),
                        style = TextStyle(fontFamily = Anton, fontSize = 18.sp, letterSpacing = 1.sp, color = ink))
                }
            }
        }
    }
}

/** The wave, with the part that will play marked between IN and OUT and the playhead where the deck really is. */
@Composable
private fun Waveform(cue: SetDeck.Cue?, accent: Color, mod: Modifier, onHook: (Long, Long) -> Unit = { _, _ -> }) {
    val ctx = LocalContext.current
    val view = androidx.compose.ui.platform.LocalView.current
    var bars by remember(cue?.track?.id) { mutableStateOf<FloatArray?>(null) }
    LaunchedEffect(cue?.track?.id) {
        val t = cue?.track ?: return@LaunchedEffect
        bars = try { RemixAudio.cached(ctx, t.id) } catch (e: Exception) { null }
    }
    val total = ((cue?.track?.dur ?: 0) * 1000L).coerceAtLeast(1L)
    // dragging: whichever marker the finger is closer to follows it, and the cut is handed to the deck on release
    var aMs by remember(cue?.track?.id) { mutableStateOf(cue?.entryMs ?: 0L) }
    var bMs by remember(cue?.track?.id) { mutableStateOf(cue?.exitMs ?: 0L) }
    var dragW by remember { mutableStateOf(0f) }
    var dragging by remember { mutableStateOf(0) }   // 0 none, 1 in, 2 out
    fun at(x: Float): Long = ((x / dragW.coerceAtLeast(1f)) * total).toLong().coerceIn(0L, total)
    Canvas(mod.background(Color.White.copy(alpha = 0.03f)).clip(RoundedCornerShape(18.dp))
        .onSizeChanged { dragW = it.width.toFloat() }
        .pointerInput(cue?.track?.id) {
            detectDragGestures(
                onDragStart = { o ->
                    dragging = if (kotlin.math.abs(o.x - (aMs.toFloat() / total * size.width)) <= kotlin.math.abs(o.x - (bMs.toFloat() / total * size.width))) 1 else 2
                    view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                },
                onDrag = { ch, d ->
                    ch.consume()
                    val x = ch.position.x
                    // magnetic markers: close to the start, the end, the other marker or the part playing right now,
                    // and the marker snaps to it instead of stopping a few pixels short (Ayush, Dec 14)
                    val tol = (total / 80).coerceAtLeast(400L)
                    fun magnet(v: Long, vararg targets: Long): Long {
                        var best = v
                        var gap = tol
                        for (t in targets) { val g = kotlin.math.abs(v - t); if (g < gap) { gap = g; best = t } }
                        return best
                    }
                    if (dragging == 1) {
                        aMs = magnet(at(x), 0L, bMs - 3_000L, SetDeck.positionMs).coerceAtMost(bMs - 3_000L).coerceAtLeast(0L)
                    } else {
                        bMs = magnet(at(x), total, aMs + 3_000L, SetDeck.positionMs).coerceAtLeast(aMs + 3_000L).coerceAtMost(total)
                    }
                },
                onDragEnd = { dragging = 0; view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK); onHook(aMs, bMs) },
                onDragCancel = { dragging = 0 }
            )
        }) {
        val n = 64
        val w = size.width / n
        val data = bars
        val posX = (SetDeck.positionMs.toFloat() / total * size.width).coerceIn(0f, size.width)
        val inX = (aMs.toFloat() / total * size.width).coerceIn(0f, size.width)
        val outX = (bMs.toFloat() / total * size.width).coerceIn(0f, size.width)
        for (i in 0 until n) {
            val x = i * w
            val h = data?.let { d -> (d[(i * d.size / n).coerceIn(0, d.size - 1)]).coerceIn(0.05f, 1f) } ?: (0.25f + 0.5f * ((i * 37) % 11) / 11f)
            val bh = size.height * h * 0.9f
            val inHook = x in inX..outX
            val colour = when {
                inHook && x <= posX -> Color.White.copy(alpha = 0.7f)
                inHook -> accent.copy(alpha = 0.85f)
                x <= posX -> Color.White.copy(alpha = 0.3f)
                else -> Color.White.copy(alpha = 0.12f)
            }
            drawRoundRect(colour, topLeft = Offset(x + w * 0.15f, (size.height - bh) / 2), size = androidx.compose.ui.geometry.Size(w * 0.7f, bh),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(3f, 3f))
        }
        drawLine(accent, Offset(inX, 0f), Offset(inX, size.height), strokeWidth = if (dragging == 1) 5f else 3f)
        drawLine(accent, Offset(outX, 0f), Offset(outX, size.height), strokeWidth = if (dragging == 2) 5f else 3f)
        drawLine(Color.White, Offset(posX, 0f), Offset(posX, size.height), strokeWidth = 3f)
    }
}

private fun mmss2(ms: Long): String { val s = ms / 1000; return (s / 60).toString() + ":" + (s % 60).toString().padStart(2, '0') }

/** One titled row of chips inside the change-the-vibe sheet. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun VibeChips(title: String, options: List<String>, accent: Color, ink: Color, isOn: (String) -> Boolean, tap: (String) -> Unit) {
    Text(title, Modifier.padding(top = 16.dp), style = TextStyle(fontFamily = Anton, fontSize = 15.sp, letterSpacing = 2.sp, color = accent))
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o ->
            val on = isOn(o)
            Text(o.uppercase(), maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clip(RoundedCornerShape(50))
                    .background(if (on) accent else Color.Transparent)
                    .border(2.dp, if (on) accent else Color.White.copy(alpha = 0.25f), RoundedCornerShape(50))
                    .clickable { tap(o) }.padding(horizontal = 14.dp, vertical = 8.dp),
                style = TextStyle(fontFamily = Anton, fontSize = 14.sp, letterSpacing = 1.sp, color = if (on) ink else Color.White.copy(alpha = 0.85f)))
        }
    }
}

/** The full player for the track a set is playing: the same audio, nothing restarted, a bigger surface to land on. */
@androidx.compose.runtime.Composable
private fun BigSetPlayer(cur: SetDeck.Cue?, next: SetDeck.Cue?, accent: Color, ink: Color, onBack: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val pos = SetDeck.positionMs
    val durMs = ((cur?.track?.dur ?: 0) * 1000L).coerceAtLeast(1L)
    androidx.activity.compose.BackHandler { onBack() }
    // The artwork is sized from the space that is actually there, so portrait gets a square that fits the width and
    // leaves room for the words and the controls, and landscape gets the same treatment instead of a squeezed copy
    // (Ayush's tablet, 15 Dec: cropped art, title printed over it, progress bar off the edge, half the screen empty).
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val side = 24.dp
        val art = minOf(maxWidth - side * 2, maxHeight * 0.42f)
        Column(Modifier.fillMaxSize().padding(horizontal = side), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(top = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("PLAYING", Modifier.clickable { onBack() }, style = TextStyle(fontFamily = Anton, fontSize = 16.sp, letterSpacing = 3.sp, color = accent))
                Spacer(Modifier.weight(1f))
                Box(Modifier.size(42.dp).clip(CircleShape).border(1.dp, Color.White.copy(alpha = 0.3f), CircleShape).clickable { onBack() }, contentAlignment = Alignment.Center) {
                    Text("✕", style = TextStyle(fontFamily = Inter, fontSize = 16.sp, color = Color.White.copy(alpha = 0.85f)))
                }
            }
            Spacer(Modifier.height(16.dp))
            Box(Modifier.size(art).clip(RoundedCornerShape(28.dp)).background(Color(0xFF16121A))) {
                val cover = cur?.track?.cover
                if (cover != null) coil3.compose.AsyncImage(cover, cur.track.title, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                else Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFF2B0B3A), Color(0xFF070707)))))
            }
            Spacer(Modifier.height(20.dp))
            // the words sit under the art, never on it, and never wider than the art itself
            Text((cur?.track?.title ?: "Nothing playing").uppercase(), maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = art),
                style = TextStyle(fontFamily = Anton, fontSize = 30.sp, lineHeight = 32.sp, letterSpacing = 0.4.sp, color = Color.White),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Text(cur?.track?.artist.orEmpty(), Modifier.padding(top = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = TextStyle(fontFamily = Inter, fontSize = 15.sp, color = Color.White.copy(alpha = 0.7f)))
            // whatever room is left goes here, so the controls sit together at the bottom instead of leaving dead space
            Spacer(Modifier.weight(1f))
            Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.14f))) {
                Box(Modifier.fillMaxWidth((pos.toFloat() / durMs.toFloat()).coerceIn(0f, 1f)).height(4.dp).background(accent))
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Text(mmss2(pos), style = TextStyle(fontFamily = Inter, fontSize = 13.sp, color = Color.White.copy(alpha = 0.6f)))
                Spacer(Modifier.weight(1f))
                Text(mmss2(durMs), style = TextStyle(fontFamily = Inter, fontSize = 13.sp, color = Color.White.copy(alpha = 0.6f)))
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.weight(1f).height(62.dp).clip(RoundedCornerShape(22.dp)).background(accent).clickable { SetDeck.skip(ctx) }, contentAlignment = Alignment.Center) {
                    Text("SKIP", style = TextStyle(fontFamily = Anton, fontSize = 26.sp, letterSpacing = 3.sp, color = ink))
                }
                Box(Modifier.weight(1f).height(62.dp).clip(RoundedCornerShape(22.dp)).border(2.dp, Color.White.copy(alpha = 0.6f), RoundedCornerShape(22.dp)).clickable { if (SetDeck.playing) SetDeck.pauseDecks() else SetDeck.resumeLive() }, contentAlignment = Alignment.Center) {
                    Text(if (SetDeck.playing) "PAUSE" else "PLAY", style = TextStyle(fontFamily = Anton, fontSize = 26.sp, letterSpacing = 3.sp, color = Color.White))
                }
            }
            Spacer(Modifier.height(12.dp))
            Text("NEXT · " + (next?.track?.title ?: "-"), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = TextStyle(fontFamily = Inter, fontSize = 14.sp, color = Color.White.copy(alpha = 0.5f)))
            Spacer(Modifier.height(18.dp))
        }
    }
}

        // the full player for the song the set is on right now
        if (big) BigSetPlayer(cur, next, accent, ink) { big = false }

        // the vibe sheet comes up on a spring and drops away quickly, so changing what plays next feels like one motion
        androidx.compose.animation.AnimatedVisibility(
            visible = sheet,
            enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(150)) +
                if (Reduce.on) androidx.compose.animation.EnterTransition.None
                else androidx.compose.animation.slideInVertically(androidx.compose.animation.core.spring(dampingRatio = 0.8f, stiffness = 340f)) { it },
            exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(140)) +
                if (Reduce.on) androidx.compose.animation.ExitTransition.None
                else androidx.compose.animation.slideOutVertically(androidx.compose.animation.core.tween(180)) { it / 2 },
        ) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.72f)).clickable { sheet = false }) {
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().widthIn(max = 760.dp)
                    .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(Color(0xFF121012))
                    .padding(20.dp).verticalScroll(rememberScrollState())) {
                    Text("CHANGE THE VIBE", style = TextStyle(fontFamily = Anton, fontSize = 28.sp, letterSpacing = 2.sp, color = Color.White))
                    Text("The song keeps playing. Whatever you change here changes what comes next.",
                        Modifier.padding(top = 4.dp),
                        style = TextStyle(fontFamily = Inter, fontSize = 13.sp, color = Color.White.copy(alpha = 0.55f)))

                    VibeChips("WHICH IN THE NIGHT", NightPick.OPTIONS.map { it.first }, accent, ink, { it == vNight }) { vNight = it }
                    VibeChips("HOW MANY GUESTS", CrowdPick.OPTIONS.map { it.first }, accent, ink, { it == vCrowd }) { vCrowd = it }
                    VibeChips("LANGUAGES", LangPick.LANGS.map { it.first }, accent, ink, { it in vLangs }) { k -> vLangs = if (k in vLangs) vLangs - k else vLangs + k }
                    if (catalogue.isNotEmpty()) VibeChips("ARTIST (OPTIONAL)", catalogue.take(24), accent, ink, { it in vArtists }) { a -> vArtists = if (a in vArtists) vArtists - a else vArtists + a }
                    val styleOpts = vLangs.flatMap { l -> KindPick.kinds(l) }.distinct().map { it.substringAfter("|") }
                    if (styleOpts.isNotEmpty()) VibeChips("STYLE (OPTIONAL)", styleOpts, accent, ink, { k -> vKinds.any { it.substringAfter("|").equals(k, true) } }) { k ->
                        vKinds = if (vKinds.any { it.substringAfter("|").equals(k, true) }) vKinds.filterNot { it.substringAfter("|").equals(k, true) }.toSet()
                        else vKinds + (vLangs.firstOrNull() ?: "hindi") + "|" + k
                    }
                    VibeChips("PARTY", OccasionPick.OPTIONS, accent, ink, { it == vParty }) { vParty = if (vParty == it) "" else it }

                    val label = when {
                        replanning -> "RE-PLANNING…"
                        !changed -> "NO CHANGES YET"
                        else -> "APPLY · KEEP PLAYING"
                    }
                    Text(label, Modifier.padding(top = 20.dp).fillMaxWidth()
                        .clip(RoundedCornerShape(50))
                        .background(if (changed && !replanning) accent else Color.White.copy(alpha = 0.12f))
                        .clickable(enabled = changed && !replanning) {
                            replanning = true
                            scope.launch {
                                NightPick.save(vNight)
                                CrowdPick.save(vCrowd)
                                LangPick.save(vLangs)
                                ArtistPick.save(vArtists)
                                KindPick.save(vKinds)
                                OccasionPick.save(vParty)
                                val fresh = try { SetPlan.cues(ctx) } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                                catch (e: Exception) { emptyList() }
                                if (fresh.isNotEmpty()) SetDeck.replan(ctx, fresh) else {
                                    SetDeck.stop()
                                    android.widget.Toast.makeText(ctx, com.wavy.music.R.string.wavy_famous_set_empty, android.widget.Toast.LENGTH_LONG).show()
                                }
                                replanning = false
                                sheet = false
                            }
                        }.padding(vertical = 16.dp),
                        style = TextStyle(fontFamily = Anton, fontSize = 20.sp, letterSpacing = 2.sp, color = if (changed && !replanning) ink else Color.White.copy(alpha = 0.5f)),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
        }

        // the slab rides over everything for about a second, then it is gone
        if (slab.value > 0.001f) {
            Box(Modifier.matchParentSize().clipToBounds()) {
                val w = slabWidth
                Box(Modifier.fillMaxHeight().width(w * 0.10f).offset(x = (slab.value * (w.value * 1.35f) - w.value * 0.2f).dp)
                    .graphicsLayer { rotationZ = -18f }.background(accent)) {
                    Text((next?.track?.title ?: "").uppercase(), maxLines = 3, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.align(Alignment.Center).graphicsLayer { rotationZ = 18f }.padding(6.dp),
                        style = TextStyle(fontFamily = Anton, fontSize = 18.sp, letterSpacing = 1.sp, color = ink))
                }
            }
        }
    }
}

/** The wave, with the part that will play marked between IN and OUT and the playhead where the deck really is. */
@Composable
private fun Waveform(cue: SetDeck.Cue?, accent: Color, mod: Modifier, onHook: (Long, Long) -> Unit = { _, _ -> }) {
    val ctx = LocalContext.current
    val view = androidx.compose.ui.platform.LocalView.current
    var bars by remember(cue?.track?.id) { mutableStateOf<FloatArray?>(null) }
    LaunchedEffect(cue?.track?.id) {
        val t = cue?.track ?: return@LaunchedEffect
        bars = try { RemixAudio.cached(ctx, t.id) } catch (e: Exception) { null }
    }
    val total = ((cue?.track?.dur ?: 0) * 1000L).coerceAtLeast(1L)
    // dragging: whichever marker the finger is closer to follows it, and the cut is handed to the deck on release
    var aMs by remember(cue?.track?.id) { mutableStateOf(cue?.entryMs ?: 0L) }
    var bMs by remember(cue?.track?.id) { mutableStateOf(cue?.exitMs ?: 0L) }
    var dragW by remember { mutableStateOf(0f) }
    var dragging by remember { mutableStateOf(0) }   // 0 none, 1 in, 2 out
    fun at(x: Float): Long = ((x / dragW.coerceAtLeast(1f)) * total).toLong().coerceIn(0L, total)
    Canvas(mod.background(Color.White.copy(alpha = 0.03f)).clip(RoundedCornerShape(18.dp))
        .onSizeChanged { dragW = it.width.toFloat() }
        .pointerInput(cue?.track?.id) {
            detectDragGestures(
                onDragStart = { o ->
                    dragging = if (kotlin.math.abs(o.x - (aMs.toFloat() / total * size.width)) <= kotlin.math.abs(o.x - (bMs.toFloat() / total * size.width))) 1 else 2
                    view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                },
                onDrag = { ch, d ->
                    ch.consume()
                    val x = ch.position.x
                    // magnetic markers: close to the start, the end, the other marker or the part playing right now,
                    // and the marker snaps to it instead of stopping a few pixels short (Ayush, Dec 14)
                    val tol = (total / 80).coerceAtLeast(400L)
                    fun magnet(v: Long, vararg targets: Long): Long {
                        var best = v
                        var gap = tol
                        for (t in targets) { val g = kotlin.math.abs(v - t); if (g < gap) { gap = g; best = t } }
                        return best
                    }
                    if (dragging == 1) {
                        aMs = magnet(at(x), 0L, bMs - 3_000L, SetDeck.positionMs).coerceAtMost(bMs - 3_000L).coerceAtLeast(0L)
                    } else {
                        bMs = magnet(at(x), total, aMs + 3_000L, SetDeck.positionMs).coerceAtLeast(aMs + 3_000L).coerceAtMost(total)
                    }
                },
                onDragEnd = { dragging = 0; view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK); onHook(aMs, bMs) },
                onDragCancel = { dragging = 0 }
            )
        }) {
        val n = 64
        val w = size.width / n
        val data = bars
        val posX = (SetDeck.positionMs.toFloat() / total * size.width).coerceIn(0f, size.width)
        val inX = (aMs.toFloat() / total * size.width).coerceIn(0f, size.width)
        val outX = (bMs.toFloat() / total * size.width).coerceIn(0f, size.width)
        for (i in 0 until n) {
            val x = i * w
            val h = data?.let { d -> (d[(i * d.size / n).coerceIn(0, d.size - 1)]).coerceIn(0.05f, 1f) } ?: (0.25f + 0.5f * ((i * 37) % 11) / 11f)
            val bh = size.height * h * 0.9f
            val inHook = x in inX..outX
            val colour = when {
                inHook && x <= posX -> Color.White.copy(alpha = 0.7f)
                inHook -> accent.copy(alpha = 0.85f)
                x <= posX -> Color.White.copy(alpha = 0.3f)
                else -> Color.White.copy(alpha = 0.12f)
            }
            drawRoundRect(colour, topLeft = Offset(x + w * 0.15f, (size.height - bh) / 2), size = androidx.compose.ui.geometry.Size(w * 0.7f, bh),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(3f, 3f))
        }
        drawLine(accent, Offset(inX, 0f), Offset(inX, size.height), strokeWidth = if (dragging == 1) 5f else 3f)
        drawLine(accent, Offset(outX, 0f), Offset(outX, size.height), strokeWidth = if (dragging == 2) 5f else 3f)
        drawLine(Color.White, Offset(posX, 0f), Offset(posX, size.height), strokeWidth = 3f)
    }
}

private fun mmss2(ms: Long): String { val s = ms / 1000; return (s / 60).toString() + ":" + (s % 60).toString().padStart(2, '0') }

/** One titled row of chips inside the change-the-vibe sheet. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun VibeChips(title: String, options: List<String>, accent: Color, ink: Color, isOn: (String) -> Boolean, tap: (String) -> Unit) {
    Text(title, Modifier.padding(top = 16.dp), style = TextStyle(fontFamily = Anton, fontSize = 15.sp, letterSpacing = 2.sp, color = accent))
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o ->
            val on = isOn(o)
            Text(o.uppercase(), maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clip(RoundedCornerShape(50))
                    .background(if (on) accent else Color.Transparent)
                    .border(2.dp, if (on) accent else Color.White.copy(alpha = 0.25f), RoundedCornerShape(50))
                    .clickable { tap(o) }.padding(horizontal = 14.dp, vertical = 8.dp),
                style = TextStyle(fontFamily = Anton, fontSize = 14.sp, letterSpacing = 1.sp, color = if (on) ink else Color.White.copy(alpha = 0.85f)))
        }
    }
}

/** The full player for the track a set is playing: the same audio, nothing restarted, a bigger surface to land on. */
@androidx.compose.runtime.Composable
private fun BigSetPlayer(cur: SetDeck.Cue?, next: SetDeck.Cue?, accent: Color, ink: Color, onBack: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val pos = SetDeck.positionMs
    val durMs = ((cur?.track?.dur ?: 0) * 1000L).coerceAtLeast(1L)
    androidx.activity.compose.BackHandler { onBack() }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Column(Modifier.fillMaxSize().padding(horizontal = 24.dp).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(top = 28.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("PLAYING", Modifier.clickable { onBack() }, style = TextStyle(fontFamily = Anton, fontSize = 16.sp, letterSpacing = 3.sp, color = accent))
                Spacer(Modifier.weight(1f))
                Box(Modifier.size(42.dp).clip(CircleShape).border(1.dp, Color.White.copy(alpha = 0.3f), CircleShape).clickable { onBack() }, contentAlignment = Alignment.Center) {
                    Text("✕", style = TextStyle(fontFamily = Inter, fontSize = 16.sp, color = Color.White.copy(alpha = 0.85f)))
                }
            }
            Spacer(Modifier.height(28.dp))
            Box(Modifier.fillMaxWidth().heightIn(max = 380.dp).aspectRatio(1f).clip(RoundedCornerShape(28.dp)).background(Color(0xFF16121A))) {
                val art = cur?.track?.cover
                if (art != null) coil3.compose.AsyncImage(art, cur.track.title, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                else Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFF2B0B3A), Color(0xFF070707)))))
            }
            Spacer(Modifier.height(24.dp))
            Text((cur?.track?.title ?: "Nothing playing").uppercase(), maxLines = 3, overflow = TextOverflow.Ellipsis,
                style = TextStyle(fontFamily = Anton, fontSize = 34.sp, lineHeight = 34.sp, letterSpacing = 0.4.sp, color = Color.White),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Text(cur?.track?.artist.orEmpty(), Modifier.padding(top = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = TextStyle(fontFamily = Inter, fontSize = 16.sp, color = Color.White.copy(alpha = 0.7f)))
            Spacer(Modifier.height(18.dp))
            Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.14f))) {
                Box(Modifier.fillMaxWidth((pos.toFloat() / durMs.toFloat()).coerceIn(0f, 1f)).height(4.dp).background(accent))
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Text(mmss2(pos), style = TextStyle(fontFamily = Inter, fontSize = 13.sp, color = Color.White.copy(alpha = 0.6f)))
                Spacer(Modifier.weight(1f))
                Text(mmss2(durMs), style = TextStyle(fontFamily = Inter, fontSize = 13.sp, color = Color.White.copy(alpha = 0.6f)))
            }
            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.weight(1f).height(64.dp).clip(RoundedCornerShape(22.dp)).background(accent).clickable { SetDeck.skip(ctx) }, contentAlignment = Alignment.Center) {
                    Text("SKIP", style = TextStyle(fontFamily = Anton, fontSize = 28.sp, letterSpacing = 3.sp, color = ink))
                }
                Box(Modifier.weight(1f).height(64.dp).clip(RoundedCornerShape(22.dp)).border(2.dp, Color.White.copy(alpha = 0.6f), RoundedCornerShape(22.dp)).clickable { if (SetDeck.playing) SetDeck.pauseDecks() else SetDeck.resumeLive() }, contentAlignment = Alignment.Center) {
                    Text(if (SetDeck.playing) "PAUSE" else "PLAY", style = TextStyle(fontFamily = Anton, fontSize = 28.sp, letterSpacing = 3.sp, color = Color.White))
                }
            }
            Spacer(Modifier.height(14.dp))
            Text("NEXT · " + (next?.track?.title ?: "-"), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = TextStyle(fontFamily = Inter, fontSize = 14.sp, color = Color.White.copy(alpha = 0.5f)))
            Spacer(Modifier.height(24.dp))
        }
    }
}
