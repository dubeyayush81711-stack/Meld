package com.metrolist.music.wavy

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.metrolist.music.R
import com.metrolist.music.playback.PlayerConnection

/** Study/deep-work timer: music pauses when a round ends, a 5-minute break follows, then the next round is one tap.
 * Session-only on purpose: the clock stops if the app is killed, no background alarm. */
object Focus {
    var endAt by mutableLongStateOf(0L)          // 0 = off
    var roundMin by mutableIntStateOf(25)
    var onBreak by mutableStateOf(false)
    var rounds by mutableIntStateOf(0)
    val active get() = endAt > 0L
    fun start(min: Int) { roundMin = min; onBreak = false; endAt = System.currentTimeMillis() + min * 60_000L }
    fun startBreak() { onBreak = true; endAt = System.currentTimeMillis() + 5 * 60_000L }
    fun stop() { endAt = 0L; onBreak = false }
}

/** App-level ticker and the round/break end dialogs. Lives in the shell so it fires on any screen. */
@Composable
fun FocusHost(pc: PlayerConnection?) {
    var endKind by remember { mutableIntStateOf(0) }   // 1 = round ended, 2 = break ended
    LaunchedEffect(Focus.endAt) {
        while (Focus.active) {
            if (System.currentTimeMillis() >= Focus.endAt) {
                try { pc?.player?.pause() } catch (_: Exception) { }
                if (Focus.onBreak) endKind = 2 else { Focus.rounds++; endKind = 1 }
                Focus.endAt = 0L
                break
            }
            kotlinx.coroutines.delay(1000)
        }
    }
    if (endKind != 0) androidx.compose.ui.window.Dialog(onDismissRequest = { endKind = 0 }) {
        Column(Modifier.fillMaxWidth().glassSolid(RoundedCornerShape(24.dp)).padding(vertical = 8.dp)) {
            Text(if (endKind == 1) "Focus round done" else "Break over", Modifier.padding(20.dp, 12.dp, 20.dp, 2.dp), style = ts(19, FontWeight.SemiBold))
            Text(
                if (endKind == 1) "${Focus.roundMin} minutes of focused listening done" + (if (Focus.rounds > 1) " - round ${Focus.rounds} today." else ".") + " Music paused. Take a 5-minute break?"
                else "Music paused for the break. Ready for the next round?",
                Modifier.padding(20.dp, 4.dp, 20.dp, 8.dp), style = ts(14, color = Color(0xFFB9B2C4)))
            Text(if (endKind == 1) "Start 5 min break" else "Start ${Focus.roundMin} min focus", Modifier.padding(horizontal = 20.dp, vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(W.Pink).clickable {
                if (endKind == 1) Focus.startBreak() else Focus.start(Focus.roundMin); endKind = 0
            }.padding(vertical = 13.dp), style = ts(15, FontWeight.SemiBold), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Text(if (endKind == 1) "Keep going" else "Done for now", Modifier.padding(horizontal = 20.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { endKind = 0 }.padding(vertical = 12.dp), style = ts(15, FontWeight.Medium, Color(0xFFB9B2C4)), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}

/** The small live countdown on the Now Playing screen while a round or break runs. */
@Composable
fun FocusPill() {
    if (!Focus.active) return
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Focus.endAt) { while (Focus.active) { now = System.currentTimeMillis(); kotlinx.coroutines.delay(1000) } }
    val left = ((Focus.endAt - now) / 1000).coerceAtLeast(0)
    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.clip(RoundedCornerShape(50)).background(Color(0x2EFFFFFF)).padding(start = 16.dp, end = 8.dp, top = 7.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Text((if (Focus.onBreak) "Break " else "Focus ") + fmt(left * 1000), style = ts(14, FontWeight.SemiBold))
            Icon(painterResource(R.drawable.wi_close), "Stop focus timer", Modifier.padding(start = 8.dp).size(26.dp).clip(CircleShape).clickable { Focus.stop() }.padding(4.dp), tint = Color.White)
        }
    }
}
