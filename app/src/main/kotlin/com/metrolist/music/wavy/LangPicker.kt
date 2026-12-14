// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/**
 * Onboarding step 2: which languages the room wants.
 *
 * Every card carries the real number of songs Wavy can serve in that language right now, worked out from the same
 * curated lists the app plays, so nothing here is invented: a language with nothing behind it shows as coming soon
 * instead of pretending. The choice is saved where the rest of the app already reads languages from.
 */
object LangPick {
    /** key -> label, in the order the cards appear. */
    val LANGS get() = ALL.filter { it.first !in THIN }
    /** Measured under the strict language rule, 14 Dec: below 40 proven songs, so not offered until the catalogue is deeper. */
    val THIN = setOf("marathi", "telugu", "gujarati")
    private val ALL = listOf(
        "any" to "Any language",
        "hindi" to "Hindi", "punjabi" to "Punjabi", "bhojpuri" to "Bhojpuri", "marathi" to "Marathi",
        "haryanvi" to "Haryanvi", "tamil" to "Tamil", "telugu" to "Telugu", "gujarati" to "Garba / Gujarati",
        "kannada" to "Kannada", "malayalam" to "Malayalam", "bengali" to "Bengali", "english" to "English",
        "spanish" to "Spanish", "korean" to "Korean", "japanese" to "Japanese",
    )
    val WEDDING = listOf("hindi", "punjabi", "gujarati")

    fun save(sel: Set<String>) {
        val u = Api.uid ?: ""
        // one list, written to both keys: the builder used to write only this one while the Music tab kept its own,
        // and the stale tab value won, so picking only Bhojpuri still gave Hindi and Punjabi (Ayush, 14 Dec)
        S.put("my_langs_$u", sel.joinToString(","))
        S.put("feed_langs", sel.joinToString(","))
        LangGuard.reset()
    }

    /** CI only: opens this step so both layouts can be photographed. */
    private val forceState = androidx.compose.runtime.mutableStateOf(false)
    var forceOpen: Boolean
        get() = forceState.value
        set(v) { forceState.value = v }

    fun current(): Set<String> = try { LangGuard.selected().toSet() } catch (e: Exception) { emptySet() }

    /** What the listener ticked himself, and nothing else: no guessed or defaulted language counts as a choice. */
    fun saved(): Set<String> = try {
        val u = Api.uid ?: ""
        val mine = S.s("my_langs_$u")
        mine.split(",").map { it.trim() }.filter { it.isNotBlank() }.map { LangGuard.canonical(it) }.toSet()
    } catch (e: Exception) { emptySet() }
}

@Composable
fun LangPickerScreen(onDone: () -> Unit) {
    val ink = Color(0xFF070707)
    val accent = Theming.cur().accent
    val scope = rememberCoroutineScope()
    // Only what he ticked himself. The screen used to open on the guessed defaults, so tapping Bhojpuri left Hindi and
    // Punjabi ticked as well and the set came back mixed (Ayush, 14 Dec: "me bhojpuri ek hi select kar raha but punjabi
    // hindi auto select ho ja raha hai"). Nothing is pre-ticked now; Any language is a card he can choose.
    var sel by remember { mutableStateOf(LangPick.saved()) }
    val counts = remember { mutableStateMapOf<String, Int>() }
    val lite = PerfProfile.lite || Reduce.on

    // real counts, once per language, from the lists the app actually plays
    LaunchedEffect(Unit) {
        LangPick.LANGS.forEach { (key, _) ->
            launch {
                // the count is the widened pool when the phone already has it; otherwise the cheap chart count, so
                // opening the picker never starts ten heavy builds at once
                val cachedPool = LangPool.cached(key).size
                val n = if (key == "any") 60 else if (cachedPool > 0) cachedPool else try { Curated.forLanguage(key, 60).size } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { 0 }
                counts[key] = n
                android.util.Log.i("WavyLang", "count " + key + "=" + n)
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(ink).drawBehindPinkBloom()) {
        val wide = maxWidth >= 600.dp
        // landscape tablets get a third column; everything narrower stays at two
        val threeAcross = maxWidth >= 900.dp && maxWidth > maxHeight
        val pad = if (wide) 40.dp else 24.dp
        val h1 = if (wide) (maxWidth.value * 0.085f).coerceIn(56f, 120f).sp else 44.sp

        Column(Modifier.fillMaxSize().widthIn(max = 1100.dp).align(Alignment.TopCenter).padding(horizontal = pad).verticalScroll(rememberScrollState())) {
            // ---- header: wordmark, who is playing, which step ----
            Row(Modifier.fillMaxWidth().padding(top = 28.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Wavy", style = TextStyle(fontFamily = Anton, fontSize = 30.sp, letterSpacing = 5.sp, color = accent))
                Spacer(Modifier.weight(1f))
                Box(Modifier.size(40.dp).clip(CircleShape).background(accent), contentAlignment = Alignment.Center) {
                    Text("A", style = TextStyle(fontFamily = Anton, fontSize = 24.sp, color = ink))
                }
                Text("MY SETS", Modifier.padding(start = 20.dp), style = TextStyle(fontFamily = Anton, fontSize = if (wide) 30.sp else 24.sp, letterSpacing = 2.sp, color = Color.White.copy(alpha = 0.7f)))
                Text("1 / 5", Modifier.padding(start = 20.dp), style = TextStyle(fontFamily = Inter, fontSize = 16.sp, color = Color.White.copy(alpha = 0.5f)))
            }

            Spacer(Modifier.height(if (wide) 48.dp else 32.dp))
            Text("What are we playing?", style = TextStyle(fontFamily = Anton, fontSize = h1, lineHeight = h1 * 0.9f, color = Color.White))

            // ---- subtitle and the wedding shortcut ----
            Row(Modifier.fillMaxWidth().padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Text("Pick every language the room wants.", style = TextStyle(fontFamily = Inter, fontSize = if (wide) 24.sp else 20.sp, color = Color.White.copy(alpha = 0.6f)))
                WeddingPill(wide, lite) {
                    sel = LangPick.WEDDING.toSet()
                    scope.launch { LangPick.save(sel) }
                    onDone()
                }
            }

            Spacer(Modifier.height(if (wide) 32.dp else 28.dp))

            // ---- language cards ----
            val cols = if (threeAcross) 3 else 2
            val rows = LangPick.LANGS.chunked(cols)
            rows.forEachIndexed { r, row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    row.forEachIndexed { c, (key, label) ->
                        val n = counts[key]
                        val ready = n == null || n > 0
                        val on = key in sel
                        LangCard(
                            label = label, count = n, selected = on, enabled = ready,
                            wide = wide, index = r * 2 + c, lite = lite, accent = accent,
                            mod = Modifier.weight(1f)
                        ) {
                            sel = if (on) sel - key else sel + key
                        }
                    }
                    if (row.size == 1 && wide) Spacer(Modifier.weight(1f))
                }
                Spacer(Modifier.height(16.dp))
            }

            // A thin language stays thin: the set gets shorter instead of quietly borrowing another language.
            val thin = sel.filter { it != "any" }.mapNotNull { k -> counts[k]?.let { n -> if (n in 1..14) k to n else null } }
            thin.forEach { (k, n) ->
                Text("Only " + n + " " + k.replaceFirstChar { it.uppercase() } + " songs right now, so the set will be shorter. Nothing else gets mixed in.",
                    Modifier.padding(top = 6.dp),
                    style = TextStyle(fontFamily = Inter, fontSize = 17.sp, color = accent))
            }
            Text("Coming soon: Rajasthani, Kannada, Malayalam.", Modifier.padding(top = 4.dp),
                style = TextStyle(fontFamily = Inter, fontSize = 18.sp, color = Color.White.copy(alpha = 0.45f)))

            Spacer(Modifier.height(28.dp))
        }

        // ---- sticky NEXT ----
        val enabled = sel.isNotEmpty()
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 24.dp).navigationBarsPadding().padding(bottom = 16.dp)) {
            val src = remember { MutableInteractionSource() }
            val pressed by src.collectIsPressedAsState()
            val sc by androidx.compose.animation.core.animateFloatAsState(if (pressed) 0.97f else 1f, label = "nextScale")
            Box(
                Modifier.fillMaxWidth().height(if (wide) 96.dp else 80.dp).scale(sc)
                    .clip(RoundedCornerShape(24.dp))
                    .background(if (enabled) accent else Color.White.copy(alpha = 0.12f))
                    .clickable(interactionSource = src, indication = null, enabled = enabled) {
                        LangPick.save(sel)
                        onDone()
                    },
                contentAlignment = Alignment.Center
            ) {
                Text("NEXT", style = TextStyle(
                    fontFamily = Anton, fontSize = if (wide) 44.sp else 36.sp, letterSpacing = 4.sp,
                    color = if (enabled) ink else Color.White.copy(alpha = 0.35f)
                ))
            }
        }
    }
}

@Composable
private fun LangCard(
    label: String, count: Int?, selected: Boolean, enabled: Boolean, wide: Boolean,
    index: Int, lite: Boolean, accent: Color, mod: Modifier, onTap: () -> Unit
) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val sc by androidx.compose.animation.core.animateFloatAsState(if (pressed) 0.98f else 1f, label = "langScale")
    // a staggered arrival, skipped entirely on a phone that asked for fewer effects
    var shown by remember { mutableStateOf(lite) }
    LaunchedEffect(Unit) { if (!lite) { kotlinx.coroutines.delay(40L * index); shown = true } }
    val appear by androidx.compose.animation.core.animateFloatAsState(if (shown) 1f else 0f, label = "langIn")
    val shape = RoundedCornerShape(24.dp)
    val border = when {
        selected -> accent
        pressed -> Color.White.copy(alpha = 0.6f)
        else -> Color.White.copy(alpha = 0.14f)
    }
    Column(
        mod.heightIn(min = if (wide) 144.dp else 112.dp).scale(sc * (0.96f + 0.04f * appear))
            .clip(shape)
            .background(if (selected) accent.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.05f))
            .border(1.dp, border, shape)
            .clickable(interactionSource = src, indication = null, enabled = enabled, onClick = onTap)
            .padding(if (wide) 24.dp else 20.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label.uppercase(), style = TextStyle(
            fontFamily = Anton, fontSize = if (wide) 48.sp else 36.sp, lineHeight = if (wide) 48.sp else 36.sp,
            color = if (enabled) Color.White else Color.White.copy(alpha = 0.4f)
        ))
        // no song counts on the tiles (Ayush, Dec 13: "count mat karo song"): the name is the whole label
        Spacer(Modifier.height(if (wide) 18.dp else 12.dp))
    }
}

/** The wedding shortcut: a gradient pill with a slowly turning marigold. */
@Composable
private fun WeddingPill(wide: Boolean, lite: Boolean, onTap: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val sc by androidx.compose.animation.core.animateFloatAsState(if (pressed) 0.97f else 1f, label = "pillScale")
    val spin = rememberInfiniteTransition(label = "marigold")
    val angle by if (lite) remember { mutableStateOf(0f) } else spin.animateFloat(
        0f, 360f, infiniteRepeatable(tween(40_000, easing = LinearEasing)), label = "marigoldSpin"
    )
    Row(
        Modifier.scale(sc).clip(RoundedCornerShape(50))
            .background(Brush.horizontalGradient(listOf(Color(0xFFFFD166), Color(0xFFFFB703), Color(0xFFFB8500))))
            .clickable(interactionSource = src, indication = null, onClick = onTap)
            .padding(start = 6.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Canvas(Modifier.size(28.dp)) {
            val c = Offset(size.width / 2, size.height / 2)
            val r = size.minDimension / 2
            rotate(angle, c) {
                repeat(12) { i ->
                    rotate(i * 30f, c) { drawCircle(Color(0xFFD62828), radius = r * (11f / 14f), center = c.copy(y = c.y - r * (11f / 14f) * 0.55f)) }
                }
                repeat(10) { i ->
                    rotate(i * 36f, c) { drawCircle(Color(0xFFF77F00), radius = r * (8f / 14f), center = c.copy(y = c.y - r * (8f / 14f) * 0.5f)) }
                }
                drawCircle(Color(0xFFFFD166), radius = r * (5f / 14f), center = c)
            }
        }
        Text("HAVING A SHAADI? →", Modifier.padding(start = 6.dp), style = TextStyle(
            fontFamily = Anton, fontSize = if (wide) 20.sp else 18.sp, letterSpacing = 2.sp, color = Color(0xFF5C0A17)
        ))
    }
}
