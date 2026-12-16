// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import coil3.compose.AsyncImage
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import com.wavy.music.playback.PlayerConnection
import kotlinx.coroutines.launch
import org.json.JSONObject

/** The Identifying Songs page is its own full screen (Ayush, Dec 12: "sheet nahi, apna screen"). */
object FindPage {
    var open by mutableStateOf(false)
    /** Back from here lands on Search, not on whatever was under it (Ayush, Dec 13). */
    var goSearch = false
}

/**
 * "Identifying Songs": the reference layout Ayush picked (Behance 219367743), in Wavy's pink instead of the
 * purple/teal of the mock. Big mic in a soft ring, "Listening" while it hears the room, then the song it found
 * with that artist's top songs under it.
 *
 * The listening itself is FindSong: this file only draws it. On a light phone the rings stop moving (one still ring
 * instead of three travelling ones), so a page that is open for a few seconds does not cost frames.
 */
@Composable
fun IdentifyingSongsScreen(pc: PlayerConnection?) {
    val ctx = LocalContext.current
    // 0 need permission, 1 listening, 2 found, 3 no match, 4 denied, 5 ready (waiting for a tap)
    // the page opens ready instead of listening at once (Ayush, Dec 13: opening it did not behave): the mic starts
    // the listen, so nothing is recorded before the listener asked for it
    var phase by remember { mutableIntStateOf(if (FindSong.canRecord(ctx)) 5 else 0) }
    var status by remember { mutableStateOf("Listening") }
    var result by remember { mutableStateOf<FindSong.Match?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    var tops by remember { mutableStateOf<List<Track>>(emptyList()) }
    var adding by remember { mutableStateOf<String?>(null) }
    // a granted permission leaves the page ready, not recording: the mic starts on the tap, always the same way
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok -> phase = if (ok) 5 else 4 }
    // the microphone never keeps recording while the app is in the background: leaving the app stops the take and the
    // page comes back ready to start again
    val life = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(life) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_STOP && phase == 1) {
                try { FindSong.cancel() } catch (_: Exception) { }
                phase = 5
            }
        }
        life.lifecycle.addObserver(obs)
        onDispose { life.lifecycle.removeObserver(obs) }
    }
    LaunchedEffect(phase, attempt, FindSong.ciTick) {
        if (phase != 1) return@LaunchedEffect
        status = "Listening"
        // a hard ceiling on the whole attempt: whatever goes wrong, the page never sits on "Matching..." for ever
        val m = try {
            kotlinx.coroutines.withTimeoutOrNull(30_000) {
                val ci = FindSong.ciFile
                if (ci != null) { FindSong.ciFile = null; FindSong.identifyFile(ci) { status = it } }
                else FindSong.listen(ctx, { status = it }) { lead -> result = lead; phase = 2 }   // the first three seconds show as a lead while the rest is still recording
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Throwable) { null }
        result = m
        phase = if (m != null) 2 else 3
    }
    // CI only: a recognition the route already finished is shown as the result instead of recording again
    LaunchedEffect(FindSong.ciTick) {
        val r = FindSong.ciResult ?: return@LaunchedEffect
        FindSong.ciResult = null
        result = r
        phase = if (r != null) 2 else 3
    }
    // the microphone must not hear Wavy's own song (Ayush, Dec 13): the player pauses while this screen is open and
    // picks up where it left off when the screen closes. If the listener starts something during the listen, that wins.
    var resumeOnExit by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        val p = pc?.player
        if (p != null && p.isPlaying) { resumeOnExit = true; pc?.pause() }
        onDispose { if (resumeOnExit && pc?.player?.isPlaying != true) { try { pc?.play() } catch (e: Exception) { } } }
    }
    // back leaves the screen instead of sitting on a half-finished listen: the take stops and the page closes
    androidx.activity.compose.BackHandler {
        try { FindSong.cancel() } catch (e: Exception) { }
        FindPage.goSearch = true
        FindPage.open = false
    }
    LaunchedEffect(Unit) { if (phase == 0) ask.launch(android.Manifest.permission.RECORD_AUDIO) }
    // wake the recognition backend while the listener gets ready, so the first request does not pay a cold start
    LaunchedEffect(Unit) { try { Gateway.warm() } catch (e: Exception) { } }
    // the found song, and the songs around it, so the page has something under the result card
    LaunchedEffect(result) {
        val m = result ?: return@LaunchedEffect
        // the song that was identified comes first, from the catalogue's own answer for its title and artist: the page
        // used to open on the artist's most popular song, which is a different song whenever the match was not the
        // artist's biggest hit (Ayush, 14 Dec: right song and artist)
        val found = try {
            (Api.rpc("search_all", JSONObject().put("p_q", (m.title + " " + m.artist).trim()).put("p_limit", 12)) as? JSONObject)?.optJSONArray("songs").tracks().orEmpty()
        } catch (e: Exception) { emptyList() }
        val hit = found.firstOrNull { m.trackId != null && it.id == m.trackId }
        tops = if (hit != null) listOf(hit) + found.filter { it.id != hit.id } else {
            val around = try {
                (Api.rpc("search_all", JSONObject().put("p_q", m.artist.ifBlank { m.title }).put("p_limit", 12)) as? JSONObject)?.optJSONArray("songs").tracks()
            } catch (e: Exception) { emptyList() }
            around
        }
        // any match goes straight to the song's page, the way a search does (Ayush, Dec 13: "vo likh ke page khul jaye",
        // "ye na aaye" - no card). Nothing starts by itself: the page opens with the song loaded and paused. When the
        // match was only a lead, a short toast says so instead of a whole screen.
        // Nothing starts by itself (Ayush, 16 Dec: "the song should not start playing by itself, only when the play
        // button is pressed"). The card is inert on appear and on tap; only the play control starts the track.
        if (m.score < 0.8f) android.widget.Toast.makeText(ctx, "Not sure about this one - tap the mic again if it is wrong.", android.widget.Toast.LENGTH_LONG).show()
    }
    // CI only: the emulator has no microphone, so a real match can never be produced there. With the global
    // "wavy_ci_card" set to 1 the result card renders with a fixed sample match so the layout can be photographed.
    // It is off for every real install: nothing sets it except the test harness.
    val cardDemo = remember { runCatching { android.provider.Settings.Global.getString(ctx.contentResolver, "wavy_ci_card") == "1" }.getOrDefault(false) }
    val listening = phase == 1
    val pulse = rememberInfiniteTransition(label = "idr")
    val k by pulse.animateFloat(0f, 1f, infiniteRepeatable(tween(1800), RepeatMode.Restart), label = "idk")
    val cur: com.wavy.music.models.MediaMetadata? = pc?.mediaMetadata?.collectAsState()?.value

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        // the soft pink bloom behind the button, painted once (no per-frame work)
        Box(Modifier.fillMaxSize().drawBehindPinkBloom())
        // the nav pill floats over this page, so the card keeps room for it at the bottom (pre-flight: the album line
        // was sitting behind the bar at both portrait sizes, 16 Dec). Wide layouts navigate with the rail and have no
        // pill, so they only keep clear of the system bar.
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        // a phone in landscape is 294dp tall: the 300dp ring alone was taller than the window and pushed the result
        // card off the bottom of the page (pre-flight, 1280x588, 16 Dec). The ring now shrinks to the room it has.
        val ringH = if (maxHeight < 430.dp) (maxHeight * 0.42f).coerceAtLeast(96.dp) else 300.dp
        Column(Modifier.fillMaxSize().padding(bottom = if (maxWidth >= Breakpoints.MEDIUM_DP) 8.dp else 92.dp)) {
            // ---- top: two-line title on the left, avatar + menu on the right (an X while it listens) ----
            Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 14.dp, top = 10.dp), verticalAlignment = Alignment.Top) {
                Text("Identifying\nSongs", style = ts(27, FontWeight.Bold, Color.White))
                Spacer(Modifier.weight(1f))
                if (listening) {
                    Text("Listening", Modifier.align(Alignment.CenterVertically), style = ts(14, FontWeight.Medium, Color(0xFFE9D5E4)))
                    Box(Modifier.padding(start = 12.dp).size(36.dp).clip(CircleShape).background(Color(0x1FFFFFFF)).clickable { FindPage.open = false }, contentAlignment = Alignment.Center) {
                        Text("✕", style = ts(15, FontWeight.SemiBold))
                    }
                } else {
                    Box(Modifier.size(38.dp).clip(CircleShape).background(W.Grad), contentAlignment = Alignment.Center) {
                        val av = rememberAvatar(ctx)
                        if (av != null) androidx.compose.foundation.Image(av.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        else Text(Api.email.take(1).uppercase().ifEmpty { "W" }, style = ts(16, FontWeight.Bold))
                    }
                    Box(Modifier.padding(start = 8.dp).size(38.dp).clip(CircleShape).background(Color(0x1FFFFFFF)).clickable { RecentNav.open?.invoke() }, contentAlignment = Alignment.Center) {
                        Text("⋮", style = ts(18, FontWeight.Bold))
                    }
                    // the close button is there in every state, not only while it listens: a result left the listener with
                    // no way out except the system back, which did nothing (Ayush, Dec 13: "ye hatta hi nahi")
                    Box(Modifier.padding(start = 8.dp).size(38.dp).clip(CircleShape).background(Color(0x1FFFFFFF)).clickable {
                        try { FindSong.cancel() } catch (e: Exception) { }
                        FindPage.goSearch = true
                        FindPage.open = false
                    }, contentAlignment = Alignment.Center) {
                        Text("✕", style = ts(15, FontWeight.SemiBold))
                    }
                }
            }

            Spacer(Modifier.weight(1f))
            // ---- the mic in its ring ----
            Box(Modifier.fillMaxWidth().height(ringH), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(ringH)) {
                    val c = Offset(size.width / 2f, size.height / 2f)
                    val base = size.minDimension * 0.30f
                    val moving = listening && !PerfProfile.softGfx
                    // the ring itself: a pink to magenta arc that never sits still while it listens
                    drawCircle(Brush.sweepGradient(listOf(W.Pink, Color(0xFFFF5FA8), W.Violet, W.Pink), center = c), radius = base, center = c, style = Stroke(width = 3.dp.toPx()))
                    if (listening) {
                        if (moving) {
                            for (i in 0..2) {
                                val t = ((k + i / 3f) % 1f)
                                drawCircle(Color(0xFFFF4FA3).copy(alpha = 0.30f * (1f - t)), radius = base * (1f + 0.55f * t), center = c, style = Stroke(width = 2.dp.toPx()))
                            }
                        } else {
                            drawCircle(Color(0xFFFF4FA3).copy(alpha = 0.22f), radius = base * 1.18f, center = c, style = Stroke(width = 2.dp.toPx()))
                        }
                    }
                }
                Box(Modifier.size((ringH * 0.55f).coerceIn(64.dp, 112.dp)).clip(CircleShape).background(Brush.linearGradient(listOf(W.Pink, W.Violet))).clickable(enabled = !listening) {
                    if (pc?.player?.isPlaying == true) { resumeOnExit = true; pc?.pause() }   // nothing of ours in the room while it listens
                    attempt++; phase = 1
                }, contentAlignment = Alignment.Center) {
                    Text("♪", style = ts(44, FontWeight.Bold, Color.White))
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                when (phase) {
                    0 -> "Allow the microphone, then tap the mic."
                    5 -> "Tap the mic and hold the phone towards the music."
                    1 -> status
                    2 -> if ((result?.score ?: 0f) >= 0.8f) "Found it" else "Might be this - listen again if it is wrong"
                    3 -> "Nothing matched. Move closer to the speaker and try again."
                    else -> "Microphone is blocked in Android settings."
                },
                Modifier.fillMaxWidth().padding(horizontal = 30.dp), style = ts(13, color = Color(0xFFB9B2C4)), textAlign = TextAlign.Center
            )
            if (phase == 3 || phase == 4) Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.Center) {
                if (phase == 3) Text("Try again", Modifier.clip(RoundedCornerShape(50)).background(W.Pink).clickable { attempt++; phase = 1 }.padding(horizontal = 24.dp, vertical = 11.dp), style = ts(14, FontWeight.SemiBold))
                if (phase == 4) Text("Open settings", Modifier.clip(RoundedCornerShape(50)).background(W.Pink).clickable {
                    try { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", ctx.packageName, null)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { }
                }.padding(horizontal = 24.dp, vertical = 11.dp), style = ts(14, FontWeight.SemiBold))
            }
            Spacer(Modifier.weight(1f))

            // ---- the result, or My Music while nothing is found yet ----
            val sample = if (cardDemo) FindSong.Match(
                title = "The Humma Song",
                artist = "A.R. Rahman, Badshah, Tanishk Bagchi, Shashaa Tirupati",
                score = 0.9f,
                album = "OK Jaanu (Original Motion Picture Soundtrack)",
                cover = null,
                link = null,
                via = "sample",
            ) else null
            val m = result ?: sample
            if ((phase == 2 || sample != null) && m != null) {
                ResultCard(m, tops.firstOrNull(),
                    onPlay = { if (tops.isNotEmpty()) playTracks(pc, tops, 0, "Identified song") },
                    onAdd = { tops.firstOrNull()?.id?.let { adding = it } },
                    onAgain = { result = null; tops = emptyList(); status = "Listening"; attempt++; phase = 1 })
                if (tops.isNotEmpty()) {
                    Text("Top Songs", Modifier.padding(start = 22.dp, top = 18.dp, bottom = 6.dp), style = ts(15, FontWeight.Bold))
                    tops.take(4).forEachIndexed { i, t ->
                        Row(Modifier.fillMaxWidth().clickable { playTracks(pc, tops, i, "Identified song") }.padding(horizontal = 22.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(42.dp).clip(RoundedCornerShape(8.dp)).background(Color(0x14FFFFFF))) {
                                androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(com.wavy.music.R.drawable.wavy_play), null, Modifier.padding(12.dp), alpha = 0.7f)
                            }
                            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                Text(t.title, style = ts(14, FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(t.artist, style = ts(12, color = Color(0xFFB9B2C4)), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text(mmss(t.dur), style = ts(12, color = Color(0xFFB9B2C4)))
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            } else {
                Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("My Music", style = ts(16, FontWeight.Bold))
                    Spacer(Modifier.weight(1f))
                    Text("View all", Modifier.clip(RoundedCornerShape(50)).background(Color(0x1AFFFFFF)).clickable { FindPage.open = false; RecentNav.open?.invoke() }.padding(horizontal = 14.dp, vertical = 6.dp), style = ts(12, FontWeight.Medium))
                }
                val now = cur
                if (now != null) Row(Modifier.padding(horizontal = 22.dp, vertical = 10.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0x12FFFFFF)).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(46.dp).clip(RoundedCornerShape(10.dp)).background(Color(0x1FFFFFFF))) {
                        AsyncImage(hiRes(now.thumbnailUrl), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    }
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(now.title, style = ts(14, FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(now.artists.joinToString { it.name }, style = ts(12, color = Color(0xFFB9B2C4)), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(mmss(now.duration ?: 0), style = ts(12, color = Color(0xFFB9B2C4)))
                }
                Spacer(Modifier.height(16.dp))
            }
        }
        }
        adding?.let { id -> AddToPlaylistDialog(id, null) { adding = null } }
    }
}

@Composable
private fun ResultCard(m: FindSong.Match, top: Track?, onPlay: () -> Unit, onAdd: () -> Unit, onAgain: () -> Unit) {
    // Portrait first (Ayush, 16 Dec): the artist and album wrap onto a second line instead of being cut with an
    // ellipsis, and the chips sit on two rows so none of them is squeezed into a column of single characters.
    Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp).clip(RoundedCornerShape(18.dp)).background(Brush.linearGradient(listOf(Color(0x33FF4FA3), Color(0x14FFFFFF)))).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.Top) {
                Box(Modifier.size(64.dp).clip(RoundedCornerShape(12.dp)).background(Color(0x1FFFFFFF))) {
                    val art = top?.cover ?: m.cover
                    if (art != null) AsyncImage(hiRes(art), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    else Text("♪", Modifier.align(Alignment.Center), style = ts(24, FontWeight.Bold, Color(0x66FFFFFF)))
                }
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(m.title, style = ts(16, FontWeight.Bold), maxLines = 2)
                    Text(m.artist, style = ts(13, color = Color(0xFFD6C8D2)), maxLines = 2)
                    if (m.album.isNotBlank()) Text(m.album, Modifier.padding(top = 2.dp), style = ts(11, color = Color(0xFFB9A6B4)), maxLines = 2)
                }
                Box(Modifier.padding(start = 8.dp).size(46.dp).clip(CircleShape).background(W.Pink).clickable(enabled = top != null, onClick = onPlay), contentAlignment = Alignment.Center) {
                    androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(com.wavy.music.R.drawable.wavy_play), null, Modifier.size(22.dp))
                }
            }
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Add to Playlist", Modifier.clip(RoundedCornerShape(50)).background(Color(0x2BFFFFFF)).clickable(enabled = top != null, onClick = onAdd).padding(horizontal = 12.dp, vertical = 6.dp), style = ts(12, FontWeight.Medium), maxLines = 1, softWrap = false)
                Text("Listen again", Modifier.clip(RoundedCornerShape(50)).background(Color(0x2BFFFFFF)).clickable(onClick = onAgain).padding(horizontal = 12.dp, vertical = 6.dp), style = ts(12, FontWeight.Medium), maxLines = 1, softWrap = false)
            }
            if (m.link != null) {
                val ctx2 = LocalContext.current
                Row(Modifier.padding(top = 6.dp)) {
                    Text("Open in another app", Modifier.clip(RoundedCornerShape(50)).background(Color(0x2BFFFFFF)).clickable {
                        try { ctx2.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(m.link)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { }
                    }.padding(horizontal = 12.dp, vertical = 6.dp), style = ts(12, FontWeight.Medium), maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

private fun mmss(sec: Int): String = if (sec <= 0) "" else "%d:%02d".format(sec / 60, sec % 60)

/** one static pink bloom at the top of the page: cheap on every phone, no animation */
internal fun Modifier.drawBehindPinkBloom(): Modifier = this.then(
    Modifier.drawBehind {
        drawRect(Brush.radialGradient(listOf(Color(0x59FF3D9A), Color(0x1A7A2BD6), Color.Transparent), center = Offset(size.width * 0.5f, size.height * 0.42f), radius = size.width * 0.95f))
    }
)
