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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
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
 * quality-ranked pools the app plays. Languages under the minimum stay hidden
 * until the catalogue can support them.
 */
/** Set by the player so a language change can end the queue that was built for the old choice. */
object LangSwitch {
    var onSelectionChanged: ((Set<String>, Set<String>) -> Unit)? = null
}

object LangPick {
    /** key -> label, in the order the cards appear. */
    val LANGS get() = ALL
    private val ALL = listOf(
        "any" to "Any language",
        "hindi" to "Hindi", "punjabi" to "Punjabi", "bhojpuri" to "Bhojpuri", "marathi" to "Marathi",
        "haryanvi" to "Haryanvi", "rajasthani" to "Rajasthani", "tamil" to "Tamil", "telugu" to "Telugu", "gujarati" to "Garba / Gujarati",
        "kannada" to "Kannada", "malayalam" to "Malayalam", "bengali" to "Bengali", "english" to "English",
        "spanish" to "Spanish", "korean" to "Korean", "japanese" to "Japanese",
    )
    val WEDDING = listOf("hindi", "punjabi", "gujarati")

    /** Writes the first-run default without going through the change hook: nothing was playing for it to clear. */
    fun saveDefault(sel: Set<String>) {
        val u = Api.uid ?: ""
        S.put("my_langs_$u", sel.joinToString(","))
        S.put("feed_langs", sel.joinToString(","))
        android.util.Log.i("WavyPicker", "no language stored: defaulted to " + sel.joinToString(","))
    }

    fun save(sel: Set<String>) {
        val u = Api.uid ?: ""
        val before = saved()
        // one list, written to both keys: the builder used to write only this one while the Music tab kept its own,
        // and the stale tab value won, so picking only Bhojpuri still gave Hindi and Punjabi (Ayush, 14 Dec)
        S.put("my_langs_$u", sel.joinToString(","))
        S.put("feed_langs", sel.joinToString(","))
        LangGuard.reset()
        // a set is built for the languages chosen when it was built: when the choice itself changes, the player is told
        // so a song from the old choice cannot keep playing under the new one (Main, 15 Dec)
        if (before != sel.map { LangGuard.canonical(it) }.toSet()) {
            try { LangSwitch.onSelectionChanged?.invoke(before, sel) } catch (e: Exception) { }
        }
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
internal fun rememberVettedLanguageCounts(): Map<String, Int> {
    val counts = remember { mutableStateMapOf<String, Int>() }
    LaunchedEffect(Unit) {
        val limit = kotlinx.coroutines.sync.Semaphore(3)
        LangPick.LANGS.filterNot { it.first == "any" }.forEach { (key, _) ->
            launch {
                limit.acquire()
                try {
                    // bounded: a language whose pool never answers must not hold the whole grid back (portrait showed
                    // three tiles and a hole, 15 Dec)
                    val n = kotlinx.coroutines.withTimeoutOrNull(9_000) { LangPool.ensure(key).size }
                    counts[key] = n ?: LangPool.cached(key).size
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) { counts[key] = LangPool.cached(key).size }
                finally { limit.release() }
            }
        }
    }
    return counts
}

/**
 * Which languages a picker may offer right now. Every language shows from the first frame; once its count is known a
 * language with no songs at all drops out. A thin language stays: hiding one he asked for is worse than showing a thin
 * one. The Music sheet and the settings page kept their own `count >= MIN_GOOD` filter, so while the pools were still
 * being measured they offered five of the sixteen (pre-flight, 16 Dec).
 */
internal fun offeredLanguages(counts: Map<String, Int>, includeAny: Boolean = false): List<Pair<String, String>> =
    LangPick.LANGS.filter { (key, _) ->
        if (key == "any") includeAny else counts[key] == null || (counts[key] ?: 0) > 0
    }

@Composable
fun LangPickerScreen(onDone: () -> Unit) {
    val ink = Color(0xFF070707)
    val accent = Theming.cur().accent
    // Only what he ticked himself. The screen used to open on the guessed defaults, so tapping Bhojpuri left Hindi and
    // Punjabi ticked as well and the set came back mixed (Ayush, 14 Dec: "me bhojpuri ek hi select kar raha but punjabi
    // hindi auto select ho ja raha hai"). Nothing is pre-ticked now; Any language is a card he can choose.
    var sel by remember { mutableStateOf(LangPick.saved()) }
    val counts = rememberVettedLanguageCounts()
    val lite = PerfProfile.lite || Reduce.on

    // a tile may only be shown once its count is known: filtering on an unknown count dropped languages from the grid
    // while the pools were still being measured, which is what left portrait with three tiles and a hole
    // Every language is offered from the first frame (Main, 16 Dec: the step showed "Checking which languages have
    // enough songs..." and nothing else, with NEXT live on an empty screen). The count check fills in afterwards and
    // never decides what exists; a language whose pool is still being measured is still selectable.
    val measured = LangPick.LANGS.all { (key, _) -> key == "any" || counts[key] != null }
    // Every language shows from the first frame; once its count is known, a language with no songs at all drops out
    // (Main, 16 Dec: "do not show languages with no songs"). A language with only a few songs stays: hiding a language
    // he asked for is worse than showing a thin one.
    val offered = offeredLanguages(counts, includeAny = true)
    val availableKeys = LangPick.LANGS.map { LangGuard.canonical(it.first) }.toSet()
    val effective = sel.intersect(availableKeys)

    BoxWithConstraints(Modifier.fillMaxSize().background(ink).drawBehindPinkBloom()) {
        val wide = maxWidth >= Breakpoints.MEDIUM_DP
        val short = maxHeight < 560.dp
        // landscape tablets get a third column; everything narrower stays at two
        val threeAcross = maxWidth >= 900.dp && maxWidth > maxHeight
        val pad = if (wide) 40.dp else 24.dp
        val h1 = if (short) 40.sp else if (wide) (maxWidth.value * 0.085f).coerceIn(56f, 120f).sp else 44.sp
        // one line per layout pass: what the screen was given and what it decided to show, so a portrait that renders
        // nothing says which of the two it was (Ayush's picker, 15 Dec)
        android.util.Log.i("WavyPicker", "w=" + maxWidth.value + " h=" + maxHeight.value + " wide=" + wide + " three=" + threeAcross +
            " measured=" + measured + " offered=" + offered.size + " counts=" + counts.entries.joinToString(",") { it.key + ":" + it.value })

        // The action bar is a real footer in the layout, not an overlay: the scrolling area gets the height that is left,
        // so the grid can never be covered and never collapses to nothing (Main, 15 Dec: portrait showed an empty grid
        // with the subtitle pushed to the bottom under the button).
        Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).fillMaxWidth().widthIn(max = 1100.dp).padding(horizontal = pad).verticalScroll(rememberScrollState())) {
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

            Spacer(Modifier.height(if (short) 14.dp else if (wide) 48.dp else 24.dp))
            Text("What are we playing?", modifier = Modifier.onSizeChanged { android.util.Log.i("WavyPicker", "title h=" + it.height + " w=" + it.width) },
                style = TextStyle(fontFamily = Anton, fontSize = h1, lineHeight = h1 * 0.9f, color = Color.White))

            // ---- subtitle and the wedding shortcut ----
            // On a narrow screen this row used to measure 996 px tall - the pill and the sentence were fighting for the
            // width and the text wrapped into a column that swallowed the grid (measured 15 Dec, w=384dp).
            Row(Modifier.fillMaxWidth().heightIn(max = 96.dp).padding(top = 18.dp).onSizeChanged { android.util.Log.i("WavyPicker", "subtitleRow h=" + it.height + " w=" + it.width) }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("Pick every language the room wants.", Modifier.weight(1f), maxLines = if (short) 1 else 3, overflow = TextOverflow.Ellipsis,
                    style = TextStyle(fontFamily = Inter, fontSize = if (short) 14.sp else if (wide) 24.sp else 18.sp, color = Color.White.copy(alpha = 0.6f)))
                WeddingPill(wide, lite) {
                    sel = LangPick.WEDDING.toSet().intersect(availableKeys)
                    if (sel.isEmpty()) return@WeddingPill
                    Builder.setLangs(sel)
                    onDone()
                }
            }

            Spacer(Modifier.height(if (short) 10.dp else if (wide) 32.dp else 18.dp))

            // ---- language cards: always drawn, the count check is a line of text, never a gate ----
            if (!measured) {
                Text("Counting songs for each language", style = TextStyle(fontFamily = Inter, fontSize = if (wide) 16.sp else 13.sp, color = Color.White.copy(alpha = 0.45f)))
                Spacer(Modifier.height(if (short) 6.dp else 10.dp))
            }
            val cols = if (threeAcross) 3 else 2
            val rows = offered.chunked(cols)
            android.util.Log.i("WavyPicker", "grid rows=" + rows.size + " cols=" + cols + " offered=" + offered.size)
            rows.forEachIndexed { r, row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    row.forEachIndexed { c, (key, label) ->
                        val n = counts[key]
                        // a tile is never dead: the count only tells the room how full a language is, it does not gate it
                        val ready = true
                        val canonical = LangGuard.canonical(key)
                        val on = canonical in sel
                        LangCard(
                            label = label, count = n, selected = on, enabled = ready,
                            wide = wide && !short, index = r * 2 + c, lite = lite, accent = accent,
                            mod = Modifier.weight(1f)
                        ) {
                            sel = if (on) sel - canonical else if (key == "any") setOf("any") else sel - "any" + canonical
                        }
                    }
                    if (row.size == 1 && wide) Spacer(Modifier.weight(1f))
                }
                Spacer(Modifier.height(if (short) 8.dp else if (wide) 16.dp else 10.dp))
            }

            Spacer(Modifier.height(if (short) 10.dp else if (wide) 28.dp else 16.dp))
        }

        // ---- the action, as a footer the grid cannot run under ----
        val enabled = effective.isNotEmpty()
        Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp).navigationBarsPadding().padding(bottom = 16.dp).onSizeChanged { android.util.Log.i("WavyPicker", "footer h=" + it.height + " w=" + it.width) }) {
            val src = remember { MutableInteractionSource() }
            val pressed by src.collectIsPressedAsState()
            val sc by androidx.compose.animation.core.animateFloatAsState(if (pressed) 0.97f else 1f, label = "nextScale")
            Box(
                Modifier.fillMaxWidth().height(if (short) 56.dp else if (wide) 96.dp else 80.dp).scale(sc)
                    .clip(RoundedCornerShape(24.dp))
                    .background(if (enabled) accent else Color.White.copy(alpha = 0.12f))
                    .clickable(interactionSource = src, indication = null, enabled = enabled) {
                        Builder.setLangs(effective)
                        onDone()
                    },
                contentAlignment = Alignment.Center
            ) {
                Text("NEXT", style = TextStyle(
                    fontFamily = Anton, fontSize = if (short) 28.sp else if (wide) 44.sp else 36.sp, letterSpacing = 4.sp,
                    color = if (enabled) ink else Color.White.copy(alpha = 0.35f)
                ))
            }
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
        mod.heightIn(min = if (wide) 144.dp else 88.dp).scale(sc * (0.96f + 0.04f * appear))
            .clip(shape)
            .background(if (selected) accent.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.05f))
            .border(1.dp, border, shape)
            .clickable(interactionSource = src, indication = null, enabled = enabled, onClick = onTap)
            .padding(if (wide) 24.dp else 14.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label.uppercase(), maxLines = 2, overflow = TextOverflow.Ellipsis, style = TextStyle(
            fontFamily = Anton, fontSize = if (wide) 48.sp else 26.sp, lineHeight = if (wide) 48.sp else 28.sp,
            color = if (enabled) Color.White else Color.White.copy(alpha = 0.4f)
        ))
        // no song counts on the tiles (Ayush, Dec 13: "count mat karo song"): the name is the whole label
        Spacer(Modifier.height(if (wide) 18.dp else 4.dp))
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
