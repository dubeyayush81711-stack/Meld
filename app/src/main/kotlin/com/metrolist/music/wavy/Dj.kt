// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.metrolist.music.playback.PlayerConnection
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Settings > DJ: the live-mix tools that work on Wavy's player today.
 * What is NOT here (and why, honestly): real BPM and song-key detection needs a beat-tracking
 * engine we do not have, and two-deck beatmatching needs a second audio path; both are listed
 * on the page instead of pretending.
 */
@Composable
fun DjSettings(pc: PlayerConnection?, onBack: () -> Unit, go: (String) -> Unit = {}) {
    val scope = rememberCoroutineScope()
    SPage("DJ", onBack) {
        SSection("Mix")
        run {
            var sweep by remember { mutableStateOf(S.f("dj_sweep", 0f)) }
            SSlider("Filter sweep", sweep) { v ->
                sweep = v; S.put("dj_sweep", v)
                // 0 = off, then a rising high-pass from 40 Hz to 8 kHz (log feel), like the big knob on a DJ deck
                WavyFx.setDjCutoff(if (v < 0.02f) 0f else (40f * Math.pow(200.0, v.toDouble())).toFloat())
            }
            SNote("Sweep up while a song plays: the sound thins out like a DJ filter. Back to zero brings the full sound in.")
        }
        SDivider()
        SSection("Low, mid, high")
        run {
            // DJ-style 3-band EQ through Wavy's in-player engine; centre is flat, and while any knob is off centre it takes over the equaliser
            fun lv(k: String) = S.f(k, 0.5f)
            var lo by remember { mutableStateOf(lv("dj_eq_low")) }
            var mid by remember { mutableStateOf(lv("dj_eq_mid")) }
            var hi by remember { mutableStateOf(lv("dj_eq_high")) }
            fun db(v: Float) = ((v - 0.5f) * 24f)
            SSlider("Low: " + (if (db(lo) >= 0) "+" else "") + "%.0f".format(db(lo)) + " dB", lo) { v -> lo = v; S.put("dj_eq_low", v); WavyFx.refresh() }
            SSlider("Mid: " + (if (db(mid) >= 0) "+" else "") + "%.0f".format(db(mid)) + " dB", mid) { v -> mid = v; S.put("dj_eq_mid", v); WavyFx.refresh() }
            SSlider("High: " + (if (db(hi) >= 0) "+" else "") + "%.0f".format(db(hi)) + " dB", hi) { v -> hi = v; S.put("dj_eq_high", v); WavyFx.refresh() }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.End) {
                Text("Reset", Modifier.clip(RoundedCornerShape(50)).glass(RoundedCornerShape(50), 0.8f).pressScale().clickable { lo = 0.5f; mid = 0.5f; hi = 0.5f; S.put("dj_eq_low", 0.5f); S.put("dj_eq_mid", 0.5f); S.put("dj_eq_high", 0.5f); WavyFx.refresh() }.padding(horizontal = 16.dp, vertical = 8.dp), style = ts(13, FontWeight.Medium))
            }
            SNote("Kill the bass mid-song, push the highs for a build-up. Centre is flat; when every knob is centred your normal equaliser is back.")
        }
        SDivider()
        SSection("Speed and pitch")
        run {
            var tempo by remember { mutableStateOf(S.f("speed", 1f)) }
            var pitchSt by remember { mutableStateOf(S.f("pitch_st", 0f)) }
            SSlider("Tempo: " + "%.2f".format(tempo) + "x", (tempo - 0.5f) / 1.5f) { v ->
                tempo = (0.5f + v * 1.5f).coerceIn(0.5f, 2f); S.put("speed", tempo); WavyFx.refresh()
            }
            SSlider("Pitch: " + (if (pitchSt >= 0.5f) "+" else "") + "%.1f".format((pitchSt - 0.5f) * 12f) + " semitones", pitchSt) { v ->
                pitchSt = v.coerceIn(0f, 1f); S.put("pitch_st", pitchSt); WavyFx.refresh()
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.End) {
                Text("Reset", Modifier.clip(RoundedCornerShape(50)).glass(RoundedCornerShape(50), 0.8f).pressScale().clickable { tempo = 1f; pitchSt = 0.5f; S.put("speed", 1f); S.put("pitch_st", 0.5f); WavyFx.refresh() }.padding(horizontal = 16.dp, vertical = 8.dp), style = ts(13, FontWeight.Medium))
            }
        }
        SDivider()
        SSection("Loop a part")
        run {
            var aMs by remember { mutableStateOf(S.s("dj_loop_a", "").toLongOrNull() ?: -1L) }
            var bMs by remember { mutableStateOf(S.s("dj_loop_b", "").toLongOrNull() ?: -1L) }
            var loopOn by remember { mutableStateOf(S.b("dj_loop_on")) }
            fun fmt(ms: Long) = if (ms < 0) "--:--" else "%d:%02d".format(ms / 60000, (ms / 1000) % 60)
            LaunchedEffect(loopOn, aMs, bMs) {
                while (loopOn && aMs >= 0 && bMs > aMs && pc != null) {
                    val cur = try { pc.player.currentPosition } catch (e: Exception) { 0L }
                    if (cur >= bMs - 40) try { pc.player.seekTo(aMs) } catch (e: Exception) { }
                    delay(120)
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("A " + fmt(aMs), Modifier.clip(RoundedCornerShape(50)).glass(RoundedCornerShape(50), 0.8f).pressScale().clickable { aMs = try { pc?.player?.currentPosition ?: -1L } catch (e: Exception) { -1L }; S.put("dj_loop_a", aMs.toString()) }.padding(horizontal = 18.dp, vertical = 10.dp), style = ts(14, FontWeight.Medium))
                Text("B " + fmt(bMs), Modifier.clip(RoundedCornerShape(50)).glass(RoundedCornerShape(50), 0.8f).pressScale().clickable { bMs = try { pc?.player?.currentPosition ?: -1L } catch (e: Exception) { -1L }; S.put("dj_loop_b", bMs.toString()) }.padding(horizontal = 18.dp, vertical = 10.dp), style = ts(14, FontWeight.Medium))
                Spacer(Modifier.weight(1f))
                Box(Modifier.clip(CircleShape).clickable { loopOn = !loopOn; S.put("dj_loop_on", loopOn) }) { Switch2(loopOn) }
            }
            SNote("Tap A at the start of the part, B at the end, then switch the loop on. The part repeats until you switch it off. The loop watches the song while this page or the player is open.")
        }
        SDivider()
        SSection("Blend and effects")
        SNav("Crossfade and DJ-style blend", "One song melts into the next; lives in Playback") { go("set:playback") }
        SToggle("Echo", "A repeat of the sound trails each beat.", boolPref("fx_echo"))
        SToggle("Reverb", "Adds a hall around the sound.", boolPref("fx_reverb"))
        SDivider()
        SSection("Not in Wavy yet")
        SNote("Automatic BPM and song-key detection: needs a beat-tracking engine. Wavy does not have one that is right often enough, so it is not shown as a feature.")
        SNote("Two-deck beatmatching (mixing two songs at once): Wavy plays one song at a time today.")
        Spacer(Modifier.height(20.dp))
    }
}
