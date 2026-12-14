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
import org.json.JSONArray
import org.json.JSONObject

/**
 * Onboarding step 3: what kind of songs inside each chosen language.
 *
 * Everything here is optional: leave a language untouched and the room takes anything in it. The number on each
 * chip is what the catalogue really returns for that combination right now, so a chip with nothing behind it says
 * so instead of looking available.
 */
object KindPick {
    /** Kinds offered per language; the ones the catalogue knows for the others come from the same list. */
    private val BY_LANG = mapOf(
        "hindi" to listOf("Dance", "Retro", "Romantic", "Sufi", "Desi Hip-Hop"),
        "punjabi" to listOf("Party", "Wedding", "Sad", "Gym / Workout"),
        "bhojpuri" to listOf("Party"),
        "marathi" to listOf("Party", "Romantic"),
        "haryanvi" to listOf("Party", "Dance"),
        "tamil" to listOf("Party", "Romantic"),
        "telugu" to listOf("Party", "Romantic"),
        "gujarati" to listOf("Garba", "Party"),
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

    /** How many songs the catalogue really returns for one kind in one language. */
    /**
     * What the catalogue can actually draw for one language and kind, counted from the same pools the set builds from:
     * the language chart, the curated famous list and a live search for the kind's own words. It used to be a single
     * ten-result search, which is why a Bhojpuri tile said "2 ready" while the playlist for the same thing holds 39.
     */
    suspend fun count(lang: String, kind: String): Int {
        val k = "kindcount2_${lang}_${kind.replace(" ", "").replace("/", "")}"
        val stamp = S.s(k + "_t").toLongOrNull() ?: 0L
        val cached = S.s(k).toIntOrNull()
        if (cached != null && System.currentTimeMillis() - stamp < 24 * 3_600_000L) return cached
        val n = try { pool(lang, kind).size } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { 0 }
        if (n > 0) { S.put(k, n.toString()); S.put(k + "_t", System.currentTimeMillis().toString()) }
        return n
    }

    /** The words a kind means, so a chart song can be counted under it. Latin and the way people actually type it. */
    private val KIND_WORDS = mapOf(
        "party" to listOf("party", "party", "dance", "club", "dj", "nachle", "nach", "bhangra", "celebration"),
        "dance" to listOf("dance", "nachle", "nach", "club", "beat", "remix", "dj"),
        "romantic" to listOf("love", "pyaar", "pyar", "ishq", "mohabbat", "romantic", "dil", "saath", "tere", "meri"),
        "sad" to listOf("sad", "gam", "judaai", "bewafa", "alone", "tanha", "broken", "dukhi"),
        "wedding" to listOf("wedding", "shaadi", "shadi", "sangeet", "mehndi", "baraat", "dulhan", "dulha", "vivah"),
        "retro" to listOf("retro", "old", "classic", "kishore", "rd burman", "lata", "asha", "mohd rafi", "evergreen"),
        "sufi" to listOf("sufi", "qawwali", "khuda", "maula", "rab", "nusrat", "rahat fateh"),
        "desi hip-hop" to listOf("hip hop", "hip-hop", "rap", "divine", "emiway", "mc stan", "krsna", "seedhe maut"),
        "gym / workout" to listOf("gym", "workout", "beast", "power", "motivation", "hard", "energy"),
        "pop" to listOf("pop", "hit", "top", "chart"),
        "garba" to listOf("garba", "dandiya", "navratri", "gujarati"),
    )

    private fun matchesKind(t: Track, kind: String): Boolean {
        val words = KIND_WORDS[kind.lowercase()] ?: listOf(kind.lowercase())
        val hay = (t.title + " " + t.artist).lowercase()
        return words.any { hay.contains(it) }
    }

    /** Every song the catalogue can offer for this language and kind, de-duplicated, in the order the set would use it. */
    suspend fun pool(lang: String, kind: String, want: Int = 120): List<Track> = kotlinx.coroutines.coroutineScope {
        val out = LinkedHashMap<String, Track>()
        val l = lang.lowercase()
        // 1. the language chart, the same list the Music tab plays
        try {
            val code = if (l in setOf("tamil", "telugu", "kannada", "malayalam")) "south" else l
            val args = JSONObject().put("p_lang", code).put("p_limit", 100).put("p_offset", 0)
            if (code == "south") args.put("p_sublang", l)
            (Api.rpc("language_top", args) as? JSONArray).chartTracks(code)
                .filter { it.id.isNotBlank() && LangGuard.matches(it, lang) }
                .forEach { out[it.id] = it }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { }
        // 2. the curated famous list for the language (the hand-written big hits)
        try {
            Curated.warmFamous(lang)
            (Curated.famousCached(lang).ifEmpty { Curated.cached(lang) })
                .filter { it.id.isNotBlank() && LangGuard.matches(it, lang) }
                .forEach { if (out.size < want) out[it.id] = it }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { }
        // 3. a live search for the kind's own words, in that language
        val queries = listOf("$kind $lang songs", "$kind $lang hits", "$lang $kind playlist")
        for (q in queries) {
            if (out.size >= want) break
            try {
                val got = (Api.rpc("search_all", JSONObject().put("p_q", q).put("p_limit", 50)) as? JSONObject)?.optJSONArray("songs")?.tracks().orEmpty()
                got.filter { it.id.isNotBlank() && LangGuard.matches(it, lang) && matchesKind(it, kind) }
                    .forEach { if (out.size < want) out[it.id] = it }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { }
        }
        // 4. anything else the language already has, so a thin kind still draws from real songs of that language
        if (out.size < 25) {
            try {
                Curated.forLanguage(lang, 60).filter { it.id.isNotBlank() && LangGuard.matches(it, lang) }
                    .forEach { if (out.size < want) out[it.id] = it }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { }
        }
        out.values.toList()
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
        val wide = maxWidth >= 600.dp
        val pad = if (wide) 40.dp else 24.dp
        val h1 = if (wide) (maxWidth.value * 0.085f).coerceIn(56f, 120f).sp else 44.sp
        // four kinds across, the way the reference screen lays them out (Ayush, Dec 13): one row per language
        val cols = if (maxWidth < 600.dp) 2 else 4

        Column(Modifier.fillMaxSize().widthIn(max = 1100.dp).align(Alignment.TopCenter).padding(horizontal = pad).verticalScroll(rememberScrollState())) {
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
            Spacer(Modifier.height(24.dp))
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
        Text(title.uppercase(), style = TextStyle(
            fontFamily = Anton, fontSize = if (wide) 48.sp else 36.sp, lineHeight = if (wide) 48.sp else 36.sp, color = Color.White
        ))
        Text(
            when {
                count == null -> "counting..."
                // a kind is a preference, not a promise: it stays selectable even when the quick count comes back empty,
                // and it never says "coming soon" (Ayush, Dec 13: every kind tile was dead)
                count == 0 -> "no exact match right now"
                // honest about a thin pool instead of a bare "2 ready" that reads like a broken set (Main, 14 Dec)
                count < 10 -> "$count songs in this kind - the set fills the rest with the language"
                else -> "$count ready"
            },
            Modifier.padding(top = 12.dp),
            style = TextStyle(fontFamily = Inter, fontSize = if (wide) 20.sp else 18.sp, color = Color.White.copy(alpha = 0.55f))
        )
    }
}
