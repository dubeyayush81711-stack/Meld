// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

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
}

@Composable
fun PartyPlayerScreen(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val ink = Color(0xFF070707)
    val accent = Theming.cur().accent
    val cur = SetDeck.nowPlaying
    val next = SetDeck.nextUp
    var agentLine by remember { mutableStateOf("Cueing the next track") }

    // the AGENT line follows the engine: what it is about to do, said plainly
    LaunchedEffect(cur?.track?.id, next?.track?.id) {
        agentLine = when {
            next == null -> "Holding this one, the next song is still loading"
            cur == null -> "Cueing the first track"
            cur.why.isNotBlank() -> cur.why
            else -> "Cutting at " + mmss2(cur.exitMs) + ", bringing the next one in"
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(ink).drawBehindPinkBloom()) {
        val wide = maxWidth >= 600.dp
        val pad = if (wide) 40.dp else 24.dp
        val titleSize = if (wide) (maxWidth.value * 0.14f).coerceIn(64f, 210f).sp else 56.sp

        Column(Modifier.fillMaxSize().padding(horizontal = pad, vertical = 20.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Wavy", style = TextStyle(fontFamily = Anton, fontSize = 28.sp, letterSpacing = 5.sp, color = accent))
                Spacer(Modifier.weight(1f))
                Row(Modifier.clip(RoundedCornerShape(50)).border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(50))
                    .padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        (LangPick.current().take(3).joinToString(" · ").ifBlank { "Any language" }) + " · " + NightPick.chosen().ifBlank { "Party" } + " · " + CrowdPick.chosen(),
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = TextStyle(fontFamily = Anton, fontSize = if (wide) 18.sp else 14.sp, letterSpacing = 1.sp, color = Color.White.copy(alpha = 0.75f))
                    )
                }
                Spacer(Modifier.width(12.dp))
                Box(Modifier.size(48.dp).clip(CircleShape).border(2.dp, Color.White.copy(alpha = 0.3f), CircleShape).clickable { onClose() },
                    contentAlignment = Alignment.Center) { Text("✕", style = TextStyle(fontFamily = Inter, fontSize = 18.sp, color = Color.White.copy(alpha = 0.85f))) }
            }

            Spacer(Modifier.height(24.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                // which deck is live comes from the engine, not from a guess
                val liveA = SetDeck.deck == "A"
                Text("DECK A", style = TextStyle(fontFamily = Anton, fontSize = 16.sp, letterSpacing = 3.sp, color = Color.White.copy(alpha = if (liveA) 1f else 0.4f)))
                Spacer(Modifier.width(10.dp))
                Text(if (liveA) "LIVE" else "CUEING", style = TextStyle(fontFamily = Anton, fontSize = 16.sp, letterSpacing = 3.sp, color = if (liveA) accent else Color.White.copy(alpha = 0.35f)))
                Spacer(Modifier.width(24.dp))
                Text("DECK B", style = TextStyle(fontFamily = Anton, fontSize = 16.sp, letterSpacing = 3.sp, color = Color.White.copy(alpha = if (liveA) 0.4f else 1f)))
                Spacer(Modifier.width(10.dp))
                Text(if (liveA) "CUEING" else "LIVE", style = TextStyle(fontFamily = Anton, fontSize = 16.sp, letterSpacing = 3.sp, color = if (liveA) Color.White.copy(alpha = 0.35f) else accent))
                if (SetDeck.countdown > 0 && next != null) {
                    Spacer(Modifier.weight(1f))
                    Text("MIXING INTO " + next.track.title.uppercase().take(18) + " IN " + SetDeck.countdown,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = TextStyle(fontFamily = Anton, fontSize = 16.sp, letterSpacing = 2.sp, color = accent))
                }
            }

            Spacer(Modifier.height(12.dp))
            Text((cur?.track?.title ?: "Nothing playing").uppercase(), maxLines = 3, overflow = TextOverflow.Ellipsis,
                style = TextStyle(fontFamily = Anton, fontSize = titleSize, lineHeight = titleSize * 0.86f, color = Color.White))
            Text(cur?.track?.artist.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = TextStyle(fontFamily = Inter, fontSize = if (wide) 32.sp else 22.sp, color = Color.White.copy(alpha = 0.75f)))

            Spacer(Modifier.height(20.dp))
            Waveform(cur, accent, Modifier.fillMaxWidth().height(if (wide) 130.dp else 96.dp))

            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("AGENT", style = TextStyle(fontFamily = Anton, fontSize = 16.sp, letterSpacing = 3.sp, color = accent))
                Spacer(Modifier.width(12.dp))
                Text(agentLine.uppercase(), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = TextStyle(fontFamily = Anton, fontSize = 16.sp, letterSpacing = 1.sp, color = Color.White.copy(alpha = 0.8f)))
            }
            // the debug line: what the player is actually doing, so a screenshot from a phone says enough
            if (S.b("dbg_player", false)) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "dbg  in " + mmss2(cur?.entryMs ?: 0L) + "  out " + mmss2(cur?.exitMs ?: 0L) +
                        "  pos " + mmss2(SetDeck.positionMs) + "  deck " + SetDeck.deck +
                        "  src " + SetDeck.source.ifBlank { "-" } +
                        (if (SetDeck.lastError.isNotBlank()) "  err " + SetDeck.lastError else ""),
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = TextStyle(fontFamily = Inter, fontSize = 12.sp, color = Color(0xFFB9B2C4))
                )
            }
            // when the audio will not load, the deck says so here instead of sitting there silent
            if (SetDeck.note.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(SetDeck.note, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = TextStyle(fontFamily = Inter, fontSize = 15.sp, color = accent))
            }

            Spacer(Modifier.weight(1f))
            Text("NEXT · " + (next?.track?.title ?: "-"), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = TextStyle(fontFamily = Inter, fontSize = 16.sp, color = Color.White.copy(alpha = 0.55f)))
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Box(Modifier.weight(1f).height(if (wide) 110.dp else 84.dp).clip(RoundedCornerShape(28.dp))
                    .background(accent).clickable { SetDeck.skip(ctx) }, contentAlignment = Alignment.Center) {
                    Text("SKIP", style = TextStyle(fontFamily = Anton, fontSize = if (wide) 64.sp else 44.sp, letterSpacing = 3.sp, color = ink))
                }
                Box(Modifier.weight(1f).height(if (wide) 110.dp else 84.dp).clip(RoundedCornerShape(28.dp))
                    .border(4.dp, Color.White.copy(alpha = 0.8f), RoundedCornerShape(28.dp))
                    .clickable { SetDeck.playFullNow() }, contentAlignment = Alignment.Center) {
                    Text("PLAY FULL", style = TextStyle(fontFamily = Anton, fontSize = if (wide) 64.sp else 44.sp, letterSpacing = 3.sp, color = Color.White))
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                "IN " + mmss2(cur?.entryMs ?: 0) + "   OUT " + mmss2(cur?.exitMs ?: 0) + "   ·   " +
                    mmss2(SetDeck.positionMs) + " / " + mmss2((cur?.track?.dur ?: 0) * 1000L),
                style = TextStyle(fontFamily = Anton, fontSize = 18.sp, letterSpacing = 2.sp, color = Color.White.copy(alpha = 0.6f))
            )
        }
    }
}

/** The wave, with the part that will play marked between IN and OUT and the playhead where the deck really is. */
@Composable
private fun Waveform(cue: SetDeck.Cue?, accent: Color, mod: Modifier) {
    val ctx = LocalContext.current
    var bars by remember(cue?.track?.id) { mutableStateOf<FloatArray?>(null) }
    LaunchedEffect(cue?.track?.id) {
        val t = cue?.track ?: return@LaunchedEffect
        bars = try { RemixAudio.cached(ctx, t.id) } catch (e: Exception) { null }
    }
    val total = ((cue?.track?.dur ?: 0) * 1000L).coerceAtLeast(1L)
    Canvas(mod.background(Color.White.copy(alpha = 0.03f)).clip(RoundedCornerShape(18.dp))) {
        val n = 64
        val w = size.width / n
        val data = bars
        val posX = (SetDeck.positionMs.toFloat() / total * size.width).coerceIn(0f, size.width)
        val inX = ((cue?.entryMs ?: 0).toFloat() / total * size.width).coerceIn(0f, size.width)
        val outX = ((cue?.exitMs ?: 0).toFloat() / total * size.width).coerceIn(0f, size.width)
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
        drawLine(accent, Offset(inX, 0f), Offset(inX, size.height), strokeWidth = 3f)
        drawLine(accent, Offset(outX, 0f), Offset(outX, size.height), strokeWidth = 3f)
        drawLine(Color.White, Offset(posX, 0f), Offset(posX, size.height), strokeWidth = 3f)
    }
}

private fun mmss2(ms: Long): String { val s = ms / 1000; return (s / 60).toString() + ":" + (s % 60).toString().padStart(2, '0') }
