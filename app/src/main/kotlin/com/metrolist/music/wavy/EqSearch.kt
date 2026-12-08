// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.metrolist.music.eq.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Gives Compose screens the app-wide EQ profile store the player listens to. Set by WavyActivity. */
object WEqRepo { var repo: EQProfileRepository? = null }

private fun generic(name: String, bands: List<ParametricEQBand>, pre: Double) =
    SavedEQProfile(id = "wavy_generic_" + name.lowercase().replace(" ", "_"), name = "General $name preset", deviceModel = "General $name",
        bands = bands, preamp = pre, source = "Wavy", rig = "general", isCustom = true)

private val genericPresets = listOf(
    generic("earbuds", listOf(ParametricEQBand(105.0, 3.0, 0.7, FilterType.LSC), ParametricEQBand(3000.0, 1.5, 1.0, FilterType.PK), ParametricEQBand(9000.0, 1.0, 0.7, FilterType.HSC)), -3.5),
    generic("over-ear", listOf(ParametricEQBand(100.0, 2.5, 0.7, FilterType.LSC), ParametricEQBand(3500.0, 1.0, 1.0, FilterType.PK), ParametricEQBand(9000.0, 1.5, 0.7, FilterType.HSC)), -3.0),
    generic("speaker", listOf(ParametricEQBand(120.0, 2.0, 0.7, FilterType.LSC), ParametricEQBand(2500.0, 1.0, 1.0, FilterType.PK), ParametricEQBand(8000.0, 1.5, 0.7, FilterType.HSC)), -2.5),
    generic("car", listOf(ParametricEQBand(80.0, 3.5, 0.7, FilterType.LSC), ParametricEQBand(2500.0, -1.5, 1.0, FilterType.PK), ParametricEQBand(9000.0, 2.0, 0.7, FilterType.HSC)), -4.0),
)

@Composable
fun EqDeviceSearch(onBack: () -> Unit) {
    androidx.activity.compose.BackHandler { onBack() }
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    val repo = WEqRepo.repo
    val search = remember { GitHubAutoEqSearch(ctx.applicationContext) }
    var q by remember { mutableStateOf("") }
    var indexState by remember { mutableStateOf(if (search.isDatabaseCached()) "ready" else "loading") }
    var results by remember { mutableStateOf<List<String>>(emptyList()) }
    var note by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val active by (repo?.activeProfile?.collectAsState() ?: remember { mutableStateOf<SavedEQProfile?>(null) })
    LaunchedEffect(Unit) {
        val ok = withContext(Dispatchers.IO) { search.buildIndex() }
        indexState = if (ok) "ready" else "failed"
    }
    LaunchedEffect(q, indexState) {
        if (indexState != "ready" || q.trim().length < 2) { results = emptyList(); return@LaunchedEffect }
        delay(250)
        results = withContext(Dispatchers.IO) {
            val full = search.searchModels(q.trim(), 40).keys.toList()
            if (full.isNotEmpty()) full else {
                // fuzzy: every word must appear (any order), then any word of 3+ letters, ignoring spaces and dashes
                val toks = q.lowercase().split(Regex("[^a-z0-9]+")).filter { it.length >= 2 }
                val all = LinkedHashMap<String, Int>()
                toks.forEach { t -> search.searchModels(t, 400).keys.forEach { n -> val l = n.lowercase().replace(Regex("[^a-z0-9]+"), ""); all[n] = (all[n] ?: 0) + (if (l.contains(t)) 1 else 0) } }
                val need = toks.size
                val strict = all.filter { it.value >= need }.keys.toList()
                if (strict.isNotEmpty()) strict.take(40) else all.entries.sortedByDescending { it.value }.map { it.key }.take(25)
            }
        }
    }
    fun applyProfile(p: SavedEQProfile, msg: String) {
        val r = repo ?: run { note = "The sound engine is not ready. Close and reopen Wavy."; return }
        scope.launch { r.saveProfile(p); r.setActiveProfile(p.id); note = msg }
    }
    SPage("Find your headphones", onBack) {
        Text("Type the name of your earphones, headphones or earbuds, any brand. Wavy tunes the equalizer from public lab measurements of that model (AutoEq project, MIT license; measurements by oratory1990, crinacle, Rtings and others).", Modifier.padding(20.dp, 12.dp), style = ts(14, color = Color(0xFFB9B2C4)))
        Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(50.dp).clip(RoundedCornerShape(50)).background(Color(0x22FFFFFF)).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                if (q.isEmpty()) Text("Search a model, e.g. Sony WH-1000XM4", style = ts(15, color = Color(0xAAFFFFFF)))
                BasicTextField(q, { q = it }, singleLine = true, textStyle = ts(16), cursorBrush = SolidColor(W.Pink), modifier = Modifier.fillMaxWidth())
            }
        }
        active?.let { a ->
            Row(Modifier.padding(20.dp, 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text("Equalizer on: ${a.name}", style = ts(15, FontWeight.SemiBold)); Text(if (a.source == "Wavy") "General preset, not measured for your exact model" else "Measured by ${a.source}${if (a.rig != "unknown") " on ${a.rig}" else ""}", style = ts(12, color = Color(0xFFB9B2C4))) }
                Text("Turn off", Modifier.clickable { scope.launch { repo?.setActiveProfile(null); note = "Equalizer turned off." } }, style = ts(14, FontWeight.Medium, W.Pink))
            }
        }
        val ql = q.lowercase()
        val kind = when {
            Regex("airdopes|buds|tws|neo|earbud|in-?ear|iem|pods|nord|ear ?\\(|bullets|wireless z|neckband").containsMatchIn(ql) -> 0
            Regex("rockerz|over-?ear|headphone|studio|wh-|qc|\\bxm|\\bmomentum|\\bpro\\b|\\bhd ?[0-9]|\\bdt ?[0-9]").containsMatchIn(ql) -> 1
            Regex("speaker|stone|soundbar|\\bflip|\\bgo\\b|party|home theat").containsMatchIn(ql) -> 2
            Regex("\\bcar\\b").containsMatchIn(ql) -> 3
            else -> -1
        }
        if (q.trim().length >= 2 && indexState == "ready") {
            val best = if (kind >= 0) genericPresets[kind] else genericPresets[0]
            Row(Modifier.fillMaxWidth().clickable { applyProfile(best, "Applied ${best.name} for \"${q.trim()}\". Tuned by type, not measured for your exact model.") }.padding(20.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text("Closest tune for \"${q.trim()}\": ${best.name}", style = ts(16, FontWeight.SemiBold)); Text(if (results.isEmpty()) "No lab measurement of this model is public. This is tuned by the type of device." else "Or pick a measured model below.", style = ts(13, color = W.Dim)) }
                Text(if (active?.id == best.id) "On" else "Apply", style = ts(14, FontWeight.Medium, W.Pink))
            }
        }
        note?.let { Text(it, Modifier.padding(20.dp, 8.dp), style = ts(14, FontWeight.Medium, W.Pink)) }
        when {
            indexState == "loading" -> Text("Loading the headphone list (first time only)...", Modifier.padding(20.dp), style = ts(14, color = W.Dim))
            indexState == "failed" -> Text("Could not load the headphone list. Check your internet and open this page again. You can still use a general preset below.", Modifier.padding(20.dp), style = ts(14, color = W.Dim))
            q.trim().length >= 2 && results.isEmpty() -> Text("No measured profile found for \"${q.trim()}\". No exact match means no lab measurement for that model, so pick a general preset below. It is a safe starting point, not a custom tune.", Modifier.padding(20.dp), style = ts(14, color = W.Dim))
        }
        results.forEach { name ->
            Text(name, Modifier.fillMaxWidth().clickable(enabled = !busy) {
                busy = true; note = "Loading $name..."
                scope.launch {
                    val variants = withContext(Dispatchers.IO) { search.getVariantsForModel(name) }
                    val entry = variants.firstOrNull { it.source.equals("oratory1990", true) } ?: variants.firstOrNull()
                    val eq = entry?.let { search.loadEQ(it) }
                    if (entry == null || eq == null || eq.bands.isEmpty()) note = "Could not load the measurement for $name. Try again or pick a general preset."
                    else applyProfile(SavedEQProfile(id = "autoeq_" + (entry.source + entry.rig + entry.label).hashCode(), name = entry.label, deviceModel = entry.label, bands = eq.bands, preamp = eq.preamp, source = entry.source, rig = entry.rig, isCustom = true), "Applied ${entry.label}, measured by ${entry.source}${if (entry.rig.isNotBlank()) " on ${entry.rig}" else ""}.")
                    busy = false
                }
            }.padding(20.dp, 13.dp), style = ts(16, FontWeight.Medium))
        }
        SDivider()
        SSection("General presets (no exact model)")
        genericPresets.forEach { p ->
            Row(Modifier.fillMaxWidth().clickable { applyProfile(p, "Applied ${p.name}. It is general, not measured for your exact model.") }.padding(20.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(p.name, Modifier.weight(1f), style = ts(16, FontWeight.Medium)); Text(if (active?.id == p.id) "On" else "Use", style = ts(14, FontWeight.Medium, W.Pink))
            }
        }
        Spacer(Modifier.height(40.dp))
    }
}
