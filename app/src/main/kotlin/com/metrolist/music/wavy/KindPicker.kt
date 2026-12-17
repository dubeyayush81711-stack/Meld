// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.text.style.TextOverflow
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/**
 * Onboarding step 3: what kind of songs inside each chosen language.
 *
 * Everything here is optional: leave a language untouched and the room takes anything in it. The number on each
 * chip is what the catalogue really returns for that combination right now, so a chip with nothing behind it says
 * so instead of looking available.
 */
object KindPick {
    /** Kinds offered per language; the ones the catalogue knows for the others come from the same list. */
    // Aarti / Bhakti is a kind of its own (Ayush, 16 Dec: devotional is what makes a Bhojpuri crowd go crazy). Every
    // language below has devotional playlists behind it; the counts are in the log line the picker already prints.
    private val BY_LANG = mapOf(
        "hindi" to listOf("Dance", "Retro", "Romantic", "Sufi", "Desi Hip-Hop", "Aarti / Bhakti"),
        "punjabi" to listOf("Party", "Wedding", "Sad", "Gym / Workout", "Aarti / Bhakti"),
        "bhojpuri" to listOf("Party", "Aarti / Bhakti"),
        "marathi" to listOf("Party", "Romantic", "Aarti / Bhakti"),
        "haryanvi" to listOf("Party", "Dance", "Aarti / Bhakti"),
        "rajasthani" to listOf("Party", "Aarti / Bhakti"),
        "tamil" to listOf("Party", "Romantic", "Aarti / Bhakti"),
        "telugu" to listOf("Party", "Romantic", "Aarti / Bhakti"),
        "kannada" to listOf("Party", "Aarti / Bhakti"),
        "malayalam" to listOf("Party", "Aarti / Bhakti"),
        "bengali" to listOf("Party", "Aarti / Bhakti"),
        "gujarati" to listOf("Garba", "Party", "Aarti / Bhakti"),
        "english" to listOf("Party", "Pop", "Hip-Hop"),
    )

    fun kinds(lang: String): List<String> = BY_LANG[lang] ?: listOf("Party")

    /** key is "lang|kind" */
    fun save(sel: Set<String>) {
        val u = Api.uid ?: ""
        S.put("my_kinds_$u", sel.joinToString(","))
    }

    fun current(): Set<String> = S.s("my_kinds_" + (Api.uid ?: "")).split(",").filter { it.contains("|") }.toSet()

    /** CI only: open this step for its screenshots. */
    private val forceState = androidx.compose.runtime.mutableStateOf(false)
    var forceOpen: Boolean
        get() = forceState.value
        set(v) { forceState.value = v }

    suspend fun count(lang: String, kind: String): Int = LangPool.ensure(lang).let { pool ->
        val listed = SetMoodEvidence.membership(LangGuard.canonical(lang), SetAdmission.key(kind))
        pool.count { it.id in listed }
    }

}

@Composable
fun KindPickerScreen(onBack: () -> Unit, onDone: () -> Unit) {
    val ink = Color(0xFF070707)
    val accent = Theming.cur().accent
    var sel by remember { mutableStateOf(KindPick.current()) }
    val counts = remember { mutableStateMapOf<String, Int>() }
    val langs = remember { LangPick.current().toList().ifEmpty { listOf("hindi") } }

    LaunchedEffect(langs) {
        langs.forEach { lang ->
            KindPick.kinds(lang).forEach { kind ->
                kotlinx.coroutines.coroutineScope {
                    launch {
                        val n = try { KindPick.count(lang, kind) } catch (e: Exception) { 0 }
                        counts["$lang|$kind"] = n
                    }
                }
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(ink).drawBehindPinkBloom()) {
        val wide = maxWidth >= Breakpoints.MEDIUM_DP
        val pad = if (wide) 40.dp else 24.dp
        val h1 = if (wide) (maxWidth.value * 0.085f).coerceIn(56f, 120f).sp else 44.sp
        // four kinds across, the way the reference screen lays them out (Ayush, Dec 13): one row per language
        val cols = if (maxWidth < 600.dp) 2 else 4

        Column(Modifier.fillMaxSize().widthIn(max = 1100.dp).align(Alignment.TopCenter).padding(horizontal = pad).navigationBarsPadding().verticalScroll(rememberScrollState())) {
            Row(Modifier.fillMaxWidth().padding(top = 28.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Wavy", style = TextStyle(fontFamily = Anton, fontSize = 30.sp, letterSpacing = 5.sp, color = accent))
                Spacer(Modifier.weight(1f))
                Text("2 / 5", Modifier.padding(end = 16.dp), style = TextStyle(fontFamily = Inter, fontSize = 16.sp, color = Color.White.copy(alpha = 0.5f)))
                Box(Modifier.size(56.dp).clip(CircleShape).border(2.dp, Color.White.copy(alpha = 0.3f), CircleShape)
                    .clickable { onDone() }, contentAlignment = Alignment.Center) {
                    Text("✕", style = TextStyle(fontFamily = Inter, fontSize = 22.sp, color = Color.White.copy(alpha = 0.85f)))
                }
            }

            Text("← BACK", Modifier.padding(top = 24.dp).clickable { onBack() },
                style = TextStyle(fontFamily = Anton, fontSize = 24.sp, letterSpacing = 3.sp, color = Color.White.copy(alpha = 0.6f)))

            Spacer(Modifier.height(if (wide) 36.dp else 24.dp))
            Text("What kind?", style = TextStyle(fontFamily = Anton, fontSize = h1, lineHeight = h1 * 0.9f, color = Color.White))
            Text("Optional. Skip a language to take anything in it.", Modifier.padding(top = 12.dp),
                style = TextStyle(fontFamily = Inter, fontSize = if (wide) 24.sp else 20.sp, color = Color.White.copy(alpha = 0.6f)))

            langs.forEach { lang ->
                val kinds = KindPick.kinds(lang)
                // a language with a single kind still shows it: skipping the section left the whole step blank for
                // anyone who picked one of those languages (Ayush, 14 Dec: Bhojpuri showed an empty "What kind?")
                if (kinds.isNotEmpty()) {
                    Spacer(Modifier.height(32.dp))
                    if (kinds.size > 1) Text(lang.uppercase(), Modifier.padding(bottom = 12.dp),
                        style = TextStyle(fontFamily = Anton, fontSize = 30.sp, letterSpacing = 3.sp, color = Color.White.copy(alpha = 0.6f)))
                    kinds.chunked(cols).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            row.forEach { kind ->
                                val key = "$lang|$kind"
                                val n = counts[key]
                                KindChip(
                                    title = kind, count = n, selected = key in sel, wide = wide, accent = accent,
                                    mod = Modifier.weight(1f)
                                ) { sel = if (key in sel) sel - key else sel + key }
                            }
                            repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                        Spacer(Modifier.height(16.dp))
                    }
                }
            }
            // the NEXT pill floats over this list, so the list keeps room for it at the bottom (Ayush, 16 Dec: "17 ready"
            // was cut off behind NEXT)
            Spacer(Modifier.height(if (wide) 140.dp else 120.dp))
        }

        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 24.dp).navigationBarsPadding().padding(bottom = 16.dp)) {
            val src = remember { MutableInteractionSource() }
            val pressed by src.collectIsPressedAsState()
            val sc by animateFloatAsState(if (pressed) 0.97f else 1f, label = "nextScale2")
            Box(
                Modifier.align(Alignment.CenterEnd).widthIn(min = if (wide) 260.dp else 200.dp).height(if (wide) 88.dp else 72.dp).scale(sc).clip(RoundedCornerShape(24.dp))
                    .background(accent).clickable(interactionSource = src, indication = null) {
                        KindPick.save(sel)
                        onDone()
                    }.padding(horizontal = 32.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("NEXT", style = TextStyle(fontFamily = Anton, fontSize = if (wide) 40.sp else 32.sp, letterSpacing = 4.sp, color = ink))
            }
        }
    }
}

@Composable
private fun KindChip(title: String, count: Int?, selected: Boolean, wide: Boolean, accent: Color, mod: Modifier, onTap: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val sc by animateFloatAsState(if (pressed) 0.98f else 1f, label = "kindScale")
    val shape = RoundedCornerShape(24.dp)
    val border = if (selected) accent else if (pressed) Color.White.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.14f)
    Column(
        mod.heightIn(min = if (wide) 112.dp else 96.dp).scale(sc).clip(shape)
            .background(if (selected) accent.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.05f))
            .border(1.dp, border, shape)
            .clickable(interactionSource = src, indication = null, onClick = onTap)
            .padding(if (wide) 24.dp else 20.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Text(title.uppercase(), maxLines = 2, overflow = TextOverflow.Ellipsis, style = TextStyle(
            fontFamily = Anton, fontSize = if (wide) 48.sp else 32.sp, lineHeight = if (wide) 48.sp else 34.sp, color = Color.White
        ))
        Text(
            when {
                count == null -> "counting..."
                // a kind is a preference, not a promise: it stays selectable even when the quick count comes back empty,
                // and it never says "coming soon" (Ayush, Dec 13: every kind tile was dead)
                count == 0 -> "no exact match right now"
                // honest about a thin pool instead of a bare "2 ready" that reads like a broken set (Main, 14 Dec).
                // Short enough to fit a narrow card: the long sentence ran to the card edge and under NEXT
                // (Ayush's phone, 16 Dec).
                count < 10 -> "$count in this kind, rest from the language"
                else -> "$count ready"
            },
            Modifier.padding(top = 10.dp),
            // portrait first: two lines at most, never clipped at the card edge
            maxLines = 2, overflow = TextOverflow.Ellipsis,
            style = TextStyle(fontFamily = Inter, fontSize = if (wide) 20.sp else 15.sp, lineHeight = if (wide) 24.sp else 18.sp, color = Color.White.copy(alpha = 0.55f))
        )
    }
}
