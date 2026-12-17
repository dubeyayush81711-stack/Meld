package com.wavy.music.wavy

import android.content.Context
import android.media.AudioManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.wavy.music.R
import com.wavy.music.playback.PlayerConnection
import kotlin.math.roundToInt

/** Reference 10-band gain curves in dB; interpolated onto however many bands the device actually has. */
private val EQ_PRESETS: List<Pair<String, FloatArray>> = listOf(
    "FLAT" to floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f),
    "ROCK" to floatArrayOf(3f, 2f, 0f, -1f, -1f, 1f, 2f, 3f, 3f, 3f),
    "POP" to floatArrayOf(-1f, 2f, 4f, 5f, 5f, 4f, 2f, 1f, 2f, 2f),
    "HIP HOP" to floatArrayOf(5f, 4f, 2f, 0f, -1f, -1f, 1f, 0f, 1f, 2f),
    "CLASSICAL" to floatArrayOf(3f, 2f, 0f, 0f, 0f, 0f, -1f, -1f, 2f, 3f),
    "ELECTRONIC" to floatArrayOf(4f, 3f, 1f, 0f, -1f, 1f, 3f, 4f, 4f, 3f),
    "BASS BOOST" to floatArrayOf(6f, 5f, 3f, 1f, 0f, 0f, 0f, 0f, 0f, 0f),
    "TREBLE BOOST" to floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 1f, 3f, 5f, 6f),
    "VOCAL" to floatArrayOf(-2f, -1f, 0f, 2f, 4f, 4f, 3f, 1f, 0f, -1f),
)

private fun presetValues(name: String, n: Int): List<Float> {
    val ref = EQ_PRESETS.firstOrNull { it.first == name }?.second ?: return List(n) { 0.5f }
    return (0 until n).map { i ->
        val x = i * (ref.size - 1f) / (n - 1).coerceAtLeast(1)
        val j = x.toInt().coerceIn(0, (ref.size - 2).coerceAtLeast(0))
        val db = if (ref.size == 1) ref[0] else ref[j] + (ref[j + 1] - ref[j]) * (x - j)
        (0.5f + db / 30f).coerceIn(0f, 1f)
    }
}

@Composable
fun EqualizerPage(pc: PlayerConnection?, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val bands = remember { WavyFx.eqBands() }
    val n = bands.size
    var preset by remember { mutableStateOf(S.s("eq_preset", "FLAT")) }
    var eqOn = boolPref("fx_eq_on", false)   // off until the person switches it on
    var curveView by remember { mutableStateOf(false) }
    var tab by remember { mutableIntStateOf(0) }
    val vals = remember(n) { mutableStateListOf<Float>().also { l -> repeat(n) { i -> l.add(S.f("eq_$i", 0.5f)) } } }

    val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    var vol by remember { mutableFloatStateOf(am.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVol) }

    fun setBand(i: Int, v: Float) {
        vals[i] = v; S.put("eq_$i", v)
        if (preset != "CUSTOM") { preset = "CUSTOM"; S.put("eq_preset", "CUSTOM") }
    }
    fun applyPreset(name: String) {
        val vs = presetValues(name, n)
        vs.forEachIndexed { i, v -> vals[i] = v; S.put("eq_$i", v) }
        preset = name; S.put("eq_preset", name)
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        // The insets come BEFORE the scroll: applied after it they pad the content instead of the viewport, so the
        // scrolling area still ran to the bottom of the window and its labels were drawn over the navigation bar
        // (main measured it on the 10:37 screenshot, 17 Dec). Before the scroll, the viewport itself ends above the bar.
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            // top bar: back, title, view toggle, power
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).glass(RoundedCornerShape(50)).clickable { onClose() }, contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.arrow_back), null, tint = Color.White, modifier = Modifier.size(20.dp))
                }
                Text("Equalizer", Modifier.padding(start = 14.dp).weight(1f).semantics { contentDescription = "wavy-equalizer" }, style = ts(22, FontWeight.SemiBold))
                Box(Modifier.size(40.dp).glass(RoundedCornerShape(50)).clickable { curveView = !curveView }, contentAlignment = Alignment.Center) {
                    Icon(painterResource(if (curveView) R.drawable.equalizer else R.drawable.graphic_eq), "View", tint = W.Pink, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(10.dp))
                Box(Modifier.height(34.dp).glass(RoundedCornerShape(50)).clickable { eqOn.value = !eqOn.value }.padding(horizontal = 14.dp).wrapContentHeight()) {
                    Text(if (eqOn.value) "ON" else "OFF", style = ts(13, FontWeight.Bold, if (eqOn.value) W.Pink else Color(0xFF8A8494)))
                }
            }

            // preset chips
            // Wrapped, not scrolled: a horizontally scrolling row cut the last preset at the screen edge, and a cut
            // word reads as a defect rather than as "scroll me" (Ayush spotted "HIP H" at 588 wide, 17 Dec).
            androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                EQ_PRESETS.forEach { (name, _) ->
                    val on = preset == name
                    Text(name, Modifier
                        .height(38.dp)
                        .glass(RoundedCornerShape(50))
                        .background(if (on) W.Pink.copy(alpha = 0.28f) else Color.Transparent, RoundedCornerShape(50))
                        .clickable { applyPreset(name) }
                        .padding(horizontal = 16.dp)
                        .wrapContentHeight(),
                        style = ts(13, if (on) FontWeight.Bold else FontWeight.Medium, if (on) Color.White else Color(0xFFC9C1D3)), maxLines = 1, softWrap = false)
                }
                val on = preset == "CUSTOM"
                Text("CUSTOM", Modifier
                    .height(38.dp)
                    .glass(RoundedCornerShape(50))
                    .background(if (on) W.Pink.copy(alpha = 0.28f) else Color.Transparent, RoundedCornerShape(50))
                    .padding(horizontal = 16.dp)
                    .wrapContentHeight(),
                    style = ts(13, if (on) FontWeight.Bold else FontWeight.Medium, if (on) Color.White else Color(0xFFC9C1D3)), maxLines = 1, softWrap = false)
            }

            // main card
            Column(Modifier.fillMaxWidth().padding(top = 8.dp).glassPanel(RoundedCornerShape(28.dp)).padding(18.dp)) {
                Text(preset, Modifier.align(Alignment.CenterHorizontally).height(30.dp).glass(RoundedCornerShape(50)).background(W.Pink.copy(alpha = 0.22f), RoundedCornerShape(50)).padding(horizontal = 18.dp).wrapContentHeight(), style = ts(13, FontWeight.Bold))
                Spacer(Modifier.height(14.dp))
                if (n == 0) {
                    Text("Start a song first so the equalizer can attach to it.", style = ts(14, color = Color(0xFFC9C1D3)))
                } else if (!curveView) {
                    // Ten 40dp sliders do not fit a phone's width, and the old answer was a scrolling row that cut the
                    // last band and its label ("50" instead of "500 Hz", 17 Dec). On a narrow screen the bands wrap into
                    // rows of five instead, so nothing is cut and every label is readable.
                    val wideBands = Breakpoints.wide(androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp)
                    if (n <= 7 || wideBands) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            bands.forEachIndexed { i, (_, hz) -> BandSlider(vals[i], hz) { setBand(i, it) } }
                        }
                    } else {
                        bands.indices.chunked(5).forEach { group ->
                            Row(Modifier.fillMaxWidth().padding(top = if (group.first() == 0) 0.dp else 10.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                                group.forEach { i -> BandSlider(vals[i], bands[i].second) { setBand(i, it) } }
                            }
                        }
                    }
                } else {
                    ResponseCurve(vals)
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Bass", "Low mids", "High mids").forEachIndexed { i, t ->
                            val on = tab == i
                            Text(t, Modifier.height(34.dp).glass(RoundedCornerShape(50)).background(if (on) W.Pink.copy(alpha = 0.28f) else Color.Transparent, RoundedCornerShape(50)).clickable { tab = i }.padding(horizontal = 14.dp).wrapContentHeight(), style = ts(13, if (on) FontWeight.Bold else FontWeight.Medium))
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    val lo = tab * n / 3; val hi = (tab + 1) * n / 3
                    (lo until hi.coerceAtLeast(lo + 1).coerceAtMost(n)).forEach { i ->
                        val db = ((vals[i] - 0.5f) * 30).roundToInt()
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${bands[i].second} Hz", Modifier.width(62.dp), style = ts(13, color = Color(0xFFC9C1D3)))
                            Slider(vals[i], { setBand(i, it) }, Modifier.weight(1f), colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = W.Pink, inactiveTrackColor = Color(0xFF3A3A3E)))
                            Text(if (db > 0) "+$db" else "$db", Modifier.width(34.dp), style = ts(12, color = Color(0xFFC9C1D3)))
                        }
                    }
                }
            }

            // bass boost + virtualizer dials
            Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val bassOn = boolPref("fx_bass_boost", false); val bassLv = floatPref("fx_bass_level", 0.5f)
                ArcDial("Bass boost", bassOn.value, bassLv.value, { bassOn.value = it }, { bassLv.value = it }, Modifier.weight(1f))
                val vzOn = boolPref("fx_surround", false); val vzLv = floatPref("fx_surround_level", 0.65f)
                ArcDial("Virtualizer", vzOn.value, vzLv.value, { vzOn.value = it }, { vzLv.value = it }, Modifier.weight(1f))
            }

            // volume
            Column(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 24.dp).glassPanel(RoundedCornerShape(24.dp)).padding(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Volume", Modifier.weight(1f), style = ts(16, FontWeight.SemiBold))
                    Text("${(vol * 100).roundToInt()}%", style = ts(14, FontWeight.Medium, W.Pink))
                }
                Slider(vol, { vol = it; am.setStreamVolume(AudioManager.STREAM_MUSIC, (it * maxVol).roundToInt(), 0) },
                    colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = W.Pink, inactiveTrackColor = Color(0xFF3A3A3E)))
            }
        }
    }
}

@Composable
private fun BandSlider(value: Float, hz: String, onChange: (Float) -> Unit) {
    val v by rememberUpdatedState(value)
    val db = ((value - 0.5f) * 30).roundToInt()
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(if (db > 0) "+$db" else "$db", style = ts(12, FontWeight.Medium, Color(0xFFC9C1D3)))
        Spacer(Modifier.height(6.dp))
        BoxWithConstraints(Modifier.width(40.dp).height(190.dp)) {
            val hpx = constraints.maxHeight.toFloat()
            Canvas(Modifier.fillMaxSize()
                .pointerInput(Unit) { detectDragGestures { c, d -> c.consume(); onChange((v - d.y / hpx).coerceIn(0f, 1f)) } }
                .pointerInput(Unit) { detectTapGestures { off -> onChange((1f - off.y / hpx).coerceIn(0f, 1f)) } }) {
                val tw = 10.dp.toPx(); val cx = size.width / 2; val r = CornerRadius(tw / 2)
                drawRoundRect(Color(0xFF3A3A3E), Offset(cx - tw / 2, 0f), Size(tw, size.height), r)
                val fy = size.height * (1f - value)
                drawRoundRect(W.Pink, Offset(cx - tw / 2, fy), Size(tw, size.height - fy), r)
                drawCircle(Color.White, radius = 13.dp.toPx(), center = Offset(cx, fy))
                drawCircle(W.Pink, radius = 8.dp.toPx(), center = Offset(cx, fy))
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(if (hz.endsWith("k")) "${hz}Hz" else "$hz Hz", style = ts(12, color = Color(0xFF8A8494)), maxLines = 1, softWrap = false)
    }
}

@Composable
private fun ResponseCurve(vals: List<Float>) {
    Canvas(Modifier.fillMaxWidth().height(170.dp)) {
        val n = vals.size; if (n == 0) return@Canvas
        val mid = size.height / 2
        val pad = 18.dp.toPx()
        // grid
        drawLine(Color(0xFF3A3A3E), Offset(0f, mid), Offset(size.width, mid), 1.dp.toPx())
        val xs = (0 until n).map { pad + (size.width - 2 * pad) * it / (n - 1).coerceAtLeast(1) }
        val ys = vals.map { mid - (it - 0.5f) * size.height * 0.86f }
        // fill under curve down to the center line
        val fill = Path()
        fill.moveTo(xs.first(), mid)
        for (i in xs.indices) fill.lineTo(xs[i], ys[i])
        fill.lineTo(xs.last(), mid); fill.close()
        drawPath(fill, W.Pink.copy(alpha = 0.14f))
        val line = Path(); line.moveTo(xs.first(), ys.first())
        for (i in 1 until n) line.lineTo(xs[i], ys[i])
        drawPath(line, W.Pink, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
        xs.forEachIndexed { i, x -> drawCircle(Color.White, 4.dp.toPx(), Offset(x, ys[i])) }
    }
}

@Composable
private fun ArcDial(title: String, on: Boolean, value: Float, onToggle: (Boolean) -> Unit, onValue: (Float) -> Unit, modifier: Modifier = Modifier) {
    val v by rememberUpdatedState(value)
    Column(modifier.glassPanel(RoundedCornerShape(24.dp)).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(100.dp).pointerInput(Unit) { detectDragGestures { c, d -> c.consume(); onValue((v - d.y / 300f).coerceIn(0f, 1f)) } }) {
            Canvas(Modifier.fillMaxSize()) {
                val st = Stroke(8.dp.toPx(), cap = StrokeCap.Round)
                val inset = 5.dp.toPx()
                val arcSize = Size(size.width - 2 * inset, size.height - 2 * inset)
                drawArc(Color(0xFF3A3A3E), 135f, 270f, false, topLeft = Offset(inset, inset), size = arcSize, style = st)
                drawArc(if (on) W.Pink else Color(0xFF6E6A74), 135f, 270f * value, false, topLeft = Offset(inset, inset), size = arcSize, style = st)
            }
            Text("${(value * 100).roundToInt()}%", Modifier.align(Alignment.Center), style = ts(17, FontWeight.Bold))
        }
        Spacer(Modifier.height(8.dp))
        // The label sits above the switch, on the full width of the dial: beside the switch it had about 120dp and broke
        // inside the word ("Bass boos / t", "Virtual / izer"), which reads as a broken layout (17 Dec).
        Text(title, Modifier.fillMaxWidth(), style = ts(14, FontWeight.Medium), maxLines = 2)
        Spacer(Modifier.height(4.dp))
        Box(Modifier.clickable { onToggle(!on) }) { Switch2(on) }
    }
}
