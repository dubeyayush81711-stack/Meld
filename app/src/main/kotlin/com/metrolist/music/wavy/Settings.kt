// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.wavy.music.R
import com.wavy.music.constants.*
import androidx.compose.ui.text.style.TextOverflow
import com.wavy.music.playback.PlayerConnection
import com.wavy.music.utils.rememberEnumPreference
import com.wavy.music.utils.rememberPreference

@Composable
fun SPage(title: String, onBack: () -> Unit, scroll: ScrollState? = null, compact: Boolean = false, cat: String? = SettingsNew.categoryOf(title), content: @Composable ColumnScope.() -> Unit) {
    // one scroll state per page, kept across visits: coming back from a sub-page lands where you left, not at the top
    val saved = androidx.compose.runtime.saveable.rememberSaveable("sp_" + title, saver = androidx.compose.foundation.ScrollState.Saver) { ScrollState(0) }
    val st = scroll ?: saved
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        // insets come from the container above when it applies them; windowInsetsPadding consumes them, so this adds
        // nothing there and still clears the navigation bar when the container leaves it to the screen
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars)) {
            // own header instead of BackBar: the settings title is left-aligned like every row under it
            Box(Modifier.fillMaxWidth().background(Color.Black)) {
                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = if (compact) 6.dp else 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.wi_back), null, Modifier.size(30.dp).clickable(onClick = onBack), tint = Color.White)
                    Text(title, Modifier.weight(1f).padding(start = 12.dp), style = ts(20, FontWeight.SemiBold), textAlign = androidx.compose.ui.text.style.TextAlign.Start)
                }
            }
            // widthIn must come before fillMaxWidth, or the min-width constraint cancels the cap (settings rows were full-width on tablets)
            Column(Modifier.weight(1f).widthIn(max = 700.dp).fillMaxWidth().align(Alignment.CenterHorizontally).verticalScroll(st).padding(bottom = 120.dp)) {   // clears the docked mini player; the bottom bar no longer floats over settings
                // every row under this page knows which hub category it belongs to, so the new-setting dot can find it
                androidx.compose.runtime.CompositionLocalProvider(SettingsNew.LocalCategory provides cat) { content() }
            }
        }
    }
}

@Composable fun SSection(t: String) {
    // a short screen cannot spare 28dp above every section heading
    val shortS = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 480
    Text(t, Modifier.padding(start = 20.dp, top = if (shortS) 14.dp else 28.dp, bottom = 8.dp), style = ts(20, FontWeight.Bold, if (Theming.cur().id == "vice") W.Pink else Color.White))
}
@Composable fun SNote(t: String) = Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).glass(RoundedCornerShape(16.dp), 0.6f).padding(horizontal = 16.dp, vertical = 12.dp)) { Text("\u24D8  ", style = ts(13, color = W.Dim)); Text(t, style = ts(13, color = W.Dim)) }
@Composable fun SDivider() = Box(Modifier.fillMaxWidth().padding(vertical = 8.dp).height(1.dp).background(Color(0x22FFFFFF)))

@Composable
fun dsBool(key: androidx.datastore.preferences.core.Preferences.Key<Boolean>, def: Boolean): MutableState<Boolean> {
    var v by rememberPreference(key, def)
    return object : MutableState<Boolean> {
        override var value: Boolean get() = v; set(x) { v = x }
        override fun component1() = value; override fun component2(): (Boolean) -> Unit = { value = it }
    }
}

@Composable
fun SToggle(title: String, desc: String, state: MutableState<Boolean>) {
    val hap = androidx.compose.ui.platform.LocalHapticFeedback.current
    val cat = SettingsNew.LocalCategory.current
    val unseen = SettingsNew.isUnseen(cat, title)
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp).glass(RoundedCornerShape(16.dp), 0.8f).liquidPress().toggleable(value = state.value, role = androidx.compose.ui.semantics.Role.Switch, onValueChange = { v -> hapticTick(hap, androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove); SettingsNew.clear(cat, title); state.value = v }).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) { Text(title, style = ts(17, FontWeight.Medium)); Text(desc, style = ts(13, color = Color(0xFFB9B2C4))) }
        if (unseen) SNewDot()
        Switch2(state.value)
    }
}

@Composable
fun Switch2(on: Boolean) {
    val x by androidx.compose.animation.core.animateDpAsState(if (on) 24.dp else 2.dp, androidx.compose.animation.core.spring(dampingRatio = 0.6f, stiffness = 520f), label = "sw")
    // the thumb stretches while it travels and settles round, like a drop of glass
    val travel = kotlin.math.abs(x.value - (if (on) 24f else 2f)) / 22f
    val thumbW = 28.dp + 8.dp * travel.coerceIn(0f, 1f)
    val track by androidx.compose.animation.animateColorAsState(if (on) W.Pink else Color(0x44FFFFFF), androidx.compose.animation.core.tween(220), label = "swc")
    Box(Modifier.width(58.dp).height(32.dp).clip(CircleShape).background(track, CircleShape).border(1.dp, Color.White.copy(alpha = 0.28f), CircleShape)) {
        Box(Modifier.offset(x = x, y = 2.dp).width(thumbW).height(28.dp).clip(CircleShape).background(Brush.verticalGradient(listOf(Color.White, Color(0xFFE9E4EF)))).border(0.8.dp, Color.White.copy(alpha = 0.7f), CircleShape))
    }
}

@Composable
fun SRadio(title: String, desc: String, selected: Boolean, dot: Color? = null, onClick: () -> Unit) {
    val ring = if (selected) W.Pink else Color(0xFF8A8A90)
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp).glass(RoundedCornerShape(16.dp), 0.8f).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (dot != null) Box(Modifier.padding(end = 12.dp).size(14.dp).clip(CircleShape).background(dot))
        Column(Modifier.weight(1f)) { Text(title, style = ts(17, FontWeight.Medium)); if (desc.isNotEmpty()) Text(desc, style = ts(13, color = Color(0xFFB9B2C4))) }
        Box(Modifier.size(26.dp).border(2.dp, ring, CircleShape), contentAlignment = Alignment.Center) { if (selected) Box(Modifier.size(12.dp).clip(CircleShape).background(W.Pink)) }
    }
}

/** A row that opens a bottom sheet of radio options, persisted in S. */
@Composable
fun SPick(title: String, desc: String = "", options: List<Pair<String, String>>, key: String, def: String) {
    var cur by remember(key) { mutableStateOf(S.s(key, def)) }
    var open by remember { mutableStateOf(false) }
    SNav(title, desc, options.firstOrNull { it.first == cur }?.second) { open = true }
    if (open) ShowSheet({ open = false }) { close ->
        BackHandler { close() }
        // one shape for every sheet (Sheet.kt): part-way open, scrolls inside itself, clear of the system bar
        WavySheet({ close() }, maxFraction = 0.62f, header = { SheetTitle(title) }) {
            options.forEach { (id, label) ->
                SRadio(label, "", cur == id) { cur = id; S.put(key, id); close() }
            }
        }
    }
}

/** Hub row: a small monochrome icon, the title and subtitle, and a chevron, the way the reference's hub reads. */
@Composable
fun SNavIcon(icon: Int, title: String, desc: String = "", cat: String? = null, onClick: () -> Unit) {
    // cat is set on the nine hub rows: that dot means "something under here is new" and survives opening the category
    val catDot = cat != null && SettingsNew.categoryHasUnseen(cat)
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp).glass(RoundedCornerShape(16.dp), 0.8f).liquidPress().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(icon), null, Modifier.size(21.dp), tint = Color(0xFFC9C4D2))
        Column(Modifier.weight(1f).padding(start = 14.dp)) { Text(title, style = ts(17, FontWeight.Medium)); if (desc.isNotEmpty()) Text(desc, style = ts(13, color = Color(0xFFB9B2C4))) }
        if (catDot) SNewDot()
        Icon(painterResource(R.drawable.navigate_next), null, Modifier.size(18.dp), tint = Color(0x59FFFFFF))
    }
}

@Composable
fun SNav(title: String, desc: String = "", value: String? = null, onClick: () -> Unit) {
    val cat = SettingsNew.LocalCategory.current
    val unseen = SettingsNew.isUnseen(cat, title)
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp).glass(RoundedCornerShape(16.dp), 0.8f).liquidPress().clickable { SettingsNew.clear(cat, title); onClick() }.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(title, style = ts(17, FontWeight.Medium)); if (desc.isNotEmpty()) Text(desc, style = ts(13, color = Color(0xFFB9B2C4))) }
        if (unseen) SNewDot()
        if (value != null) Text(value, style = ts(14, FontWeight.Medium, W.Pink))
    }
}

@Composable
fun SSlider(title: String, v: Float, onChange: (Float) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp).glass(RoundedCornerShape(16.dp), 0.8f).padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(title, style = ts(15, FontWeight.Medium))
        Spacer(Modifier.height(4.dp))
        AppleBar(v.coerceIn(0f, 1f), onSeekTo = { onChange(it) }, onDrag = { f -> if (f != null) onChange(f) })
    }
}

@Composable
fun SettingsHub(onBack: () -> Unit, onSignOut: () -> Unit = {}, go: (String) -> Unit) {
    // a phone in landscape is 294dp tall: the header, the account row and the search field used to fill it, so the hub
    // opened on nothing at all (pre-flight 1280x588, 16 Dec). The header and the account row tighten on a short screen
    // so the first section and its rows are on the page from the first frame.
    val shortHub = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 480
    // the hub keeps its scroll spot when you come back from a sub-page
    SPage("Settings", onBack, scroll = androidx.compose.runtime.saveable.rememberSaveable(saver = ScrollState.Saver) { ScrollState(0) }, compact = shortHub) {
        Spacer(Modifier.height(if (shortHub) 2.dp else 10.dp))
        if (hpEnh()) run {
            val ctxH = LocalContext.current
            val signed = Api.signedIn
            val nm = remember(signed) { if (signed) S.s("guest_name", "").ifBlank { Api.email.substringBefore("@") } else "" }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = if (shortHub) 2.dp else 6.dp).glass(RoundedCornerShape(22.dp), 0.9f).padding(if (shortHub) 10.dp else 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(if (shortHub) 38.dp else 52.dp).clip(CircleShape).background(W.Grad), contentAlignment = Alignment.Center) {
                    val av = if (signed) rememberAvatar(ctxH) else null
                    if (av != null) androidx.compose.foundation.Image(av.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                    else Text(if (signed) nm.take(1).uppercase().ifEmpty { "W" } else "?", style = ts(22, FontWeight.Bold)) }
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text(if (signed) nm else "Not signed in", style = ts(if (shortHub) 16 else 18, FontWeight.Bold), maxLines = 1)
                    if (!shortHub) Text(if (signed) "Your Wavy account" else "Likes, playlists and Party need an account", style = ts(13, color = Color(0xFFB9B2C4)))
                }
                if (!signed) Text("Sign in", Modifier.clickable { go("set:accounts") }.padding(horizontal = 14.dp, vertical = 8.dp).clip(RoundedCornerShape(50)).background(W.Pink), style = ts(14, FontWeight.SemiBold))
            }
        }
        // search sits above the sections, the way it does in the app this arrangement came from
        var q by remember { mutableStateOf("") }
        val hits = remember(q) { SettingsSearch.query(q) }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = if (shortHub) 4.dp else 10.dp).glass(RoundedCornerShape(50), 0.8f).padding(horizontal = 18.dp, vertical = if (shortHub) 8.dp else 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("\u2315", style = ts(17, color = W.Dim))
            androidx.compose.foundation.text.BasicTextField(
                value = q,
                onValueChange = { q = it },
                modifier = Modifier.weight(1f).padding(start = 12.dp),
                textStyle = ts(15, color = Color.White),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(W.Pink),
                singleLine = true,
                decorationBox = { inner -> Box { if (q.isEmpty()) Text("Search settings", style = ts(15, color = W.Dim)); inner() } },
            )
            if (q.isNotEmpty()) Text("Clear", Modifier.clickable { q = "" }.padding(start = 10.dp), style = ts(13, FontWeight.Medium, W.Pink))
        }
        if (q.isNotBlank()) {
            if (hits.isEmpty()) SNote("No setting matches \"" + q + "\".")
            else hits.forEach { e -> SNav(e.title, e.page) { q = ""; go(e.route) } }
            Spacer(Modifier.height(30.dp))
        } else {
        // the storage row carries the live number, the way the reference does
        var storageLine by remember { mutableStateOf("") }
        val hubCtx = LocalContext.current
        LaunchedEffect(Unit) {
            val sz = withContext(Dispatchers.IO) { runCatching { StorageGuard.sizes(hubCtx) }.getOrNull() }
            if (sz != null) {
                fun mb(b: Long) = if (b >= 1_000_000_000L) "%.1f GB".format(b / 1e9) else "%.0f MB".format(b / 1e6)
                storageLine = mb(sz.app + sz.cache) + " used  ·  " + mb(sz.free) + " free"
            }
        }
        // Ultron AI and Advanced options sit at the top, each opening its own page (Main, 19 Dec). The extras live inside
        // Advanced, not on this list, so the hub stays short and every switch has exactly one home.
        SSection("Wavy")
        SNavIcon(R.drawable.discover_tune, "Ultron AI", "Chat, voice reply, how it talks") { go("set:ultron") }
        SNavIcon(R.drawable.tune, "Advanced options", "Audio and playback extras, and the experimental ones") { go("set:adv") }
        SSection("Interface")
        SNavIcon(R.drawable.palette, "Appearance", "Theme, fonts and player appearance", cat = "display") { go("set:display") }
        SNavIcon(R.drawable.language, "Content", "Language, feed, discovery", cat = "content") { go("set:content") }
        SSection("Playback")
        SNavIcon(R.drawable.play, "Player and audio", "Audio, transitions, queue", cat = "playback") { go("set:playback") }
        SNavIcon(R.drawable.lyrics, "Lyrics", "Lyric fetching and translation", cat = "lyrics") { go("set:lyrics") }
        SSection("Privacy and security")
        SNavIcon(R.drawable.security, "Privacy", "History, screenshot restrictions", cat = "privacy") { go("set:privacy") }
        SSection("Storage and data")
        SNavIcon(R.drawable.storage, "Storage", storageLine.ifBlank { "Downloads, cache and the space Wavy uses" }, cat = "data") { go("set:data") }
        SNavIcon(R.drawable.restore, "Backup and import", "Back up your library or import it from other apps", cat = "backup") { go("set:backup") }
        SSection("Application and about")
        SNavIcon(R.drawable.link, "Open supported links", "Choose which links open in Wavy", cat = "links") { go("set:links") }
        SNavIcon(R.drawable.info, "About Wavy", "Developer, community links and licenses", cat = "about") { go("set:about") }
        }

    }
}

@Composable
fun ContentSettings(onBack: () -> Unit, onLanguages: () -> Unit = {}) {
    var explicit by rememberPreference(HideExplicitKey, false)
    val ctx0 = LocalContext.current
    SPage("Content", onBack) {
        SSection("Language and region")
        SNav("Languages for music", "Set your preferred languages for music recommendations.") { onLanguages() }
        SDivider()
        SSection("Filtering")
        SToggle("Allow explicit content", "Explicit content (labeled with the E tag) is playable. When off, explicit songs are skipped.", object : MutableState<Boolean> {
            override var value: Boolean get() = !explicit; set(v) { explicit = !v }
            override fun component1() = value; override fun component2(): (Boolean) -> Unit = { value = it } })
        SToggle("Hide video-only songs", "Songs that only exist as a music video are left out of lists and the endless queue.", dsBool(HideVideoSongsKey, false))
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).glass(RoundedCornerShape(16.dp), 0.6f).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text("Clear what Wavy learned about your taste", style = ts(15, FontWeight.Medium)); Text("Forgets every play, skip, like and not-interested signal, plus the hidden-songs list. Charts stay.", style = ts(12, color = Color(0xFFB9B2C4))) }
            Text("Clear", Modifier.border(1.dp, Color(0xFFFF6B8A), RoundedCornerShape(50)).clip(RoundedCornerShape(50)).clickable {
                TasteProfile.reset(); Hidden.reset(); SongStats.reset(); Thread { Played.reset() }.start()
                android.widget.Toast.makeText(ctx0, "Taste data cleared", android.widget.Toast.LENGTH_SHORT).show()
                HomeRefresh.n++
            }.padding(horizontal = 18.dp, vertical = 8.dp), style = ts(14, FontWeight.SemiBold, Color(0xFFFF6B8A)))
        }
        SDivider()
        SSection("Videos")
        SToggle("Song videos", "Play the music video behind the song in the Music tab and the big player. Off by default.", boolPref("reel_video", false))
        SNote("When off, Music tab plays audio only.")
        SDivider()
        SSection("Home")
        SToggle("Personalised picks", "Home learns from what you play, like, skip and mark not interested. It stays on this phone; nothing is uploaded. When off, Home shows only charts and language picks.", boolPref("recs_personal", true))
        SDivider()
        SSection("Sharing")
        val shareNow = boolPref("share_now", false)
        SToggle("Share what I'm listening to", "People you follow see the song you are playing under Friends listening now. Off by default. Turning it off removes it right away.", object : MutableState<Boolean> {
            override var value: Boolean get() = shareNow.value; set(v) { shareNow.value = v; if (!v) NowPlaying.clearAsync() }
            override fun component1() = value; override fun component2(): (Boolean) -> Unit = { value = it } })
        SDivider()
        SSection("Network")
        ProxySettingsRows()
    }
}

/** Streaming/download quality picker: opens a bottom sheet of radio options, persisted in the engine's settings store. */
@Composable
fun QualityPick(title: String, desc: String, key: androidx.datastore.preferences.core.Preferences.Key<String>) {
    var cur by rememberPreference(key, "AUTO")
    var open by remember { mutableStateOf(false) }
    val names = linkedMapOf("AUTO" to "Automatic", "LOW" to "Low", "HIGH" to "High")
    val descs = mapOf("AUTO" to "Adjusts to your connection and data saver.", "LOW" to "Saves the most data.", "HIGH" to "Best quality the song has.")
    SNav(title, desc, names[cur]) { open = true }
    if (open) ShowSheet({ open = false }) { close ->
        BackHandler { close() }
        WavySheet({ close() }, maxFraction = 0.62f, header = { SheetTitle(title) }) {
            names.forEach { (id, label) -> SRadio(label, descs[id] ?: "", cur == id) { cur = id; close() } }
        }
    }
}

/** Sound effects: everything you switch while listening. Reached from the player's 3-dot so it is not a second home in Settings. */
object SoundFxNav { var open: (() -> Unit)? = null }

@Composable
fun SoundFxSettings(onBack: () -> Unit, askMic: () -> Unit = {}, go: (String) -> Unit = {}) {
    SPage("Sound effects", onBack) {
        SSection("Sound")
        // One switch that puts the whole chain out of the way: the stream reaches the speaker untouched.
        SToggle("Original audio", "Play the song exactly as the stream gives it, with no effect, gain or normalisation. On by default; turn it off to use the effects below.", boolPref("fx_original", true))
        SSection("EQ")
        SNav("Equalizer", "Presets, bands and the fine curve.") { go("set:eq") }
        var tr by floatPref("treble", 0.5f)
        SSlider("Treble", tr) { tr = it }
        var bs by floatPref("bassknob", 0.3f)
        SSlider("Bass", bs) { bs = it }
        SDivider()
        SSection("Effects")
        SToggle("Enhance sound", "Clearer vocals and finer detail in every song. Off by default: the song plays untouched until you turn it on.", boolPref("fx_enhance", false))
        run {
            val sr = boolPref("fx_surround", false)
            SToggle("Surround sound", "Wider, room-filling sound on any output.", sr)
            if (sr.value) { var sl by floatPref("fx_surround_level", 0.65f); SSlider("Surround strength", sl) { sl = it } }
        }
        run {
            val hp = WavyFx.device.value.first.let { it == "earbuds" || it == "wired" }
            val sp = boolPref("fx_spatial", false)
            val e8 = boolPref("fx_8d", false)
            SToggle("3D audio", if (hp) "Wider sound that feels like it comes from around you." else "Wider sound. Best with earphones, still works on the speaker.", sp)
            if (sp.value) { var am by floatPref("fx_spatial_amt", 0.5f); SSlider("3D strength", am) { am = it } }
            SToggle("8D audio", if (hp) "Sound slowly circles around your head." else "Sound circles around you. Needs earphones to feel right.", e8)
            if (e8.value) { var sp8 by floatPref("fx_8d_speed", 0.3f); EightDDirection(); SSlider("Rotation speed", sp8) { sp8 = it }; var dp8 by floatPref("fx_8d_depth", 0.8f); SSlider("8D depth", dp8) { dp8 = it } }
            if (sp.value && e8.value) Text("8D is on, so 3D is paused. Turn 8D off to hear 3D.", Modifier.padding(20.dp, 4.dp), style = ts(13, color = Color(0xFFB9B2C4)))
        }
        ReverbEchoRows()
        SToggle("Voice boost", "Clearer, louder vocals.", boolPref("fx_voice", false))
        SDivider()
        SSection("Loudness")
        SToggle("Steady volume", "Every song plays at a consistent loudness. Off by default so the song keeps its own dynamics.", dsBool(AudioNormalizationKey, false))
        run {
            val ld = boolPref("fx_loudness", false)
            SToggle("Loudness", "Quiet songs sound fuller without cranking the volume.", ld)
            if (ld.value) { var ll by floatPref("fx_loudness_level", 0.45f); SSlider("Loudness amount", ll) { ll = it } }
        }
        SDivider()
    }
}

@Composable
fun PlaybackSettings(onBack: () -> Unit, askMic: () -> Unit = {}, go: (String) -> Unit = {}) {
    var auto by rememberPreference(AutoLoadMoreKey, true)
    var gap by rememberPreference(CrossfadeGaplessKey, true)
    SPage("Player and audio", onBack) {
        SSection("Audio quality")
        QualityPick("Streaming quality on Wi-Fi", "Used when you are on a Wi-Fi network.", AudioQualityWifiKey)
        QualityPick("Streaming quality on mobile data", "Used when you are on mobile data.", AudioQualityMobileKey)
        QualityPick("Download quality", "Applies to new downloads. A song already downloaded plays from its saved copy.", DownloadAudioQualityKey)
        SDivider()
        SSection("Sound")
        SNav("Sound profiles", "Earbuds, speaker and car detection") { go("set:sound") }

        SToggle("Gapless playback", "Removes any gaps or pauses that may occur in between tracks.", object : MutableState<Boolean> {
            override var value: Boolean get() = gap; set(v) { gap = v }; override fun component1() = value; override fun component2(): (Boolean) -> Unit = { value = it } })
        SDivider()
        SSection("Queue and sessions")
        SToggle("Remember my queue", "Wavy restores the songs you were playing when you open it again.", dsBool(PersistentQueueKey, true))
        SToggle("No repeats in the queue", "Songs already in the queue are not added a second time.", dsBool(PreventDuplicateTracksInQueueKey, false))
        SToggle("Keep the playlist first when shuffling", "Shuffle mixes the playlist you started from before songs that were added later.", dsBool(ShufflePlaylistFirstKey, false))
        SToggle("No endless queue on repeat all", "When repeat all is on, Wavy loops your queue instead of adding new songs.", dsBool(DisableLoadMoreWhenRepeatAllKey, false))
        SToggle("Skip songs that fail to play", "If a song cannot play, Wavy moves to the next one by itself.", dsBool(AutoSkipNextOnErrorKey, false))
        SToggle("Stop after the current song when the sleep timer ends", "The sleep timer lets the song finish before it stops.", dsBool(SleepTimerStopAfterCurrentSongKey, false))
        SDivider()
        SSection("Listening controls")
        SToggle("DJ blend", "The next song starts at its hook and blends in, using the same engine as Remix. Off by default. If Wavy cannot find the beat, it says so and plays a plain transition instead of guessing.", boolPref("dj_blend", false))
        SToggle("Start songs at the best part", "On: a song you have heard before starts at its hook instead of the beginning. Off: every song starts at 0:00.", boolPref("hook_play", false))
        run {
            // the heart's destination: Liked songs by default, or any playlist he made. The list is his own, from the server.
            var heartOpts by remember { mutableStateOf(listOf("" to "Liked songs")) }
            LaunchedEffect(Unit) {
                heartOpts = try {
                    val a = (Api.rpc("profile_stats") as? org.json.JSONObject)?.optJSONArray("playlists")
                    listOf("" to "Liked songs") + (0 until (a?.length() ?: 0)).mapNotNull { i ->
                        val o = a!!.getJSONObject(i)
                        if (o.optBoolean("is_favourite")) null else o.optLong("id").toString() to o.optString("name")
                    }
                } catch (e: Exception) { listOf("" to "Liked songs") }
            }
            Column(Modifier.semantics { contentDescription = "wavy-heart-target" }) {
                SPick("Heart saves to", "Where the heart puts a song. Liked songs by default, or any playlist you made.", heartOpts, "heart_pl", "")
            }
        }
        run {
            var stopOnClear by rememberPreference(StopMusicOnTaskClearKey, true)
            SToggle("Keep playing after closing", "If off, removing Wavy from recents stops playback.", object : MutableState<Boolean> {
                override var value: Boolean get() = !stopOnClear; set(v) { stopOnClear = !v }; override fun component1() = value; override fun component2(): (Boolean) -> Unit = { value = it } })
        }
        run {
            var pz by rememberPreference(PauseAtZeroVolumeKey, false)
            SToggle("Pause when volume reaches zero", "Playback pauses when the volume is set to 0.", object : MutableState<Boolean> {
                override var value: Boolean get() = pz; set(v) { pz = v }; override fun component1() = value; override fun component2(): (Boolean) -> Unit = { value = it } })
        }
        run {
            var rc by rememberPreference(ResumeOnBluetoothConnectKey, false)
            SToggle("Resume when headphones reconnect", "If playback paused because headphones were removed, it resumes when they connect again.", object : MutableState<Boolean> {
                override var value: Boolean get() = rc; set(v) { rc = v }; override fun component1() = value; override fun component2(): (Boolean) -> Unit = { value = it } })
        }
        run {
            var ps by rememberPreference(PersistentShuffleKey, false)
            SToggle("Persistent Shuffle", "Remember the shuffle setting even after closing the app.", object : MutableState<Boolean> {
                override var value: Boolean get() = ps; set(v) { ps = v }; override fun component1() = value; override fun component2(): (Boolean) -> Unit = { value = it } })
        }
        SToggle("Show queue history", "Show previously played songs in the queue.", boolPref("queue_show_history", true))
        SDivider()
        SSection("SponsorBlock")
        run {
            var sb by rememberPreference(SponsorBlockEnabledKey, false)
            SToggle("SponsorBlock", "Skips sponsor, intro and non-music parts that people marked on YouTube videos. Sends only a short hash of the video id.", object : MutableState<Boolean> {
                override var value: Boolean get() = sb; set(v) { sb = v }; override fun component1() = value; override fun component2(): (Boolean) -> Unit = { value = it } })
        }
        SDivider()
        SSection("YouTube extras (all off by default)")
        SToggle("Dislike count", "Shows the dislike count under the artist, from Return YouTube Dislike. Sends the video id to returnyoutubedislikeapi.com.", boolPref("ryd_on", false))
        SToggle("Backup stream finder", "If a song will not play, Wavy tries a second method to find the audio. On by default since 14 Dec.", boolPref("newpipe_backup", true))
        SToggle("Better titles", "Uses clearer titles that the DeArrow community wrote, when there is one. Sends a short hash of the video id.", boolPref("dearrow_on", false))
        SDivider()
        SSection("Party")
        // Ayush Dec 4: the room volume control belongs in Settings and appears in the room only when switched on (the always-on slider lagged the app)
        SToggle("Party volume control", "Show a volume slider in the Party room. The room follows the host's volume on every phone that has this on.", boolPref("party_volume_ctrl", false))
        SToggle("Endless queue", "When the queue runs out, Wavy keeps adding songs related to what is playing, in your languages, without repeats.", object : MutableState<Boolean> {
            override var value: Boolean get() = auto; set(v) { auto = v }; override fun component1() = value; override fun component2(): (Boolean) -> Unit = { value = it } })
        SDivider()
        SSection("Beat effects")
        SNote("Beat effects listen to the song's own sound. Android asks for the microphone permission for that, nothing is recorded.")
        val flash = boolPref("fx_flash", false); val vib = boolPref("fx_vibrate", false); val strobe = boolPref("fx_strobe", false)
        SToggle("Beat-sync flashlight", "Flashlight flashes on the beat.", flash)
        SToggle("Beat-sync vibrate", "Phone vibrates on the beat.", vib)
        SToggle("Color Strobe", "Screen colors change with the beat.", strobe)
        SToggle("Live visualizer", "Waves and bars in the player.", boolPref("fx_visualizer", true))
        if (flash.value || vib.value || strobe.value) askMic()
        SDivider()
        SSection("Smart modes")
        SToggle("Gym mode", "Loud, bass heavy, screen stays on.", boolPref("gym_mode", false))
        SDivider()
        SSection("Audio focus and silence")
        SToggle("Pause for calls and other apps", "Wavy pauses when a call or another app needs the sound. Turn off to keep playing over them.", dsBool(AudioFocusEnabledKey, true))
        SToggle("Skip silence instantly", "When skip silence is on, jump past quiet parts at once instead of fading.", dsBool(SkipSilenceInstantKey, false))
        SToggle("SponsorBlock notice", "Shows a small message when a part is skipped.", dsBool(SponsorBlockShowToastKey, false))
        SDivider()
        SNav("Music alarm", "Wake up to a playlist") { go("set:alarm") }
    }
}

@Composable
fun DataSettings(onBack: () -> Unit) {
    val ctx = LocalContext.current
    var cacheMb by rememberPreference(MaxSongCacheSizeKey, StorageGuard.CAP_MB)
    var cleared by remember { mutableIntStateOf(0) }
    var freed by remember { mutableStateOf(0L) }
    fun gb(b: Long) = if (b > 1_000_000_000) "%.1f GB".format(b / 1e9) else "%.1f MB".format(b / 1e6)
    SPage("Storage", onBack) {
        SSection("Downloads")
        SToggle("Smart downloads", "On Wi-Fi, saves the songs you play most (up to 10 a day) so they play offline. Off by default.", boolPref("smart_dl", false))
        SSection("Storage")
        Text("Space used by Wavy", Modifier.padding(horizontal = 20.dp), style = ts(17, FontWeight.Medium))
        Spacer(Modifier.height(10.dp))
        var sizes by remember { mutableStateOf(StorageGuard.Sizes(0, 0, 0, 0)) }
        LaunchedEffect(cleared) { withContext(Dispatchers.IO) { sizes = StorageGuard.sizes(ctx) } }
        val barTotal = (sizes.app + sizes.data + sizes.cache + sizes.free).coerceAtLeast(1L)
        Row(Modifier.padding(horizontal = 20.dp).fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xFF444448))) {
            Box(Modifier.weight((sizes.app.toFloat() / barTotal).coerceAtLeast(0.01f)).fillMaxHeight().background(Color(0xFF3F9CF0)))
            Box(Modifier.weight((sizes.data.toFloat() / barTotal).coerceAtLeast(0.005f)).fillMaxHeight().background(Color(0xFF8A7BF0)))
            Box(Modifier.weight((sizes.cache.toFloat() / barTotal).coerceAtLeast(0.005f)).fillMaxHeight().background(W.Pink))
            Box(Modifier.weight((sizes.free.toFloat() / barTotal).coerceAtLeast(0.01f)).fillMaxHeight())
        }
        Spacer(Modifier.height(12.dp))
        listOf(
            "Wavy app" to gb(sizes.app),
            "Wavy data" to gb(sizes.data),
            "Wavy cache" to gb(sizes.cache),
            "Free on phone" to gb(sizes.free),
        ).forEach { (n, v) ->
            Row(Modifier.padding(horizontal = 20.dp, vertical = 5.dp)) { Text(n, Modifier.weight(1f), style = ts(15)); Text(v, style = ts(15, color = Color(0xFFB9B2C4))) } }
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text("Clear cache", style = ts(17, FontWeight.Medium)); Text("Removes cached songs and pictures. The song playing right now stays.", style = ts(13, color = Color(0xFFB9B2C4))) }
            Text(if (freed > 0) "Freed " + gb(freed) else "Clear", Modifier.border(1.dp, Color.White, RoundedCornerShape(50)).clip(RoundedCornerShape(50)).clickable {
                freed = StorageGuard.clearCache(ctx); cleared++ }.padding(horizontal = 20.dp, vertical = 8.dp), style = ts(14, FontWeight.SemiBold))
        }
        Text("Cache limit", Modifier.padding(horizontal = 20.dp), style = ts(17, FontWeight.Medium))
        Text("Cached songs stay under ${cacheMb} MB; the songs you have not played for longest go first.", Modifier.padding(horizontal = 20.dp), style = ts(13, color = Color(0xFFB9B2C4)))
        Slider(((cacheMb - StorageGuard.MIN_CAP_MB) / (StorageGuard.CAP_MB - StorageGuard.MIN_CAP_MB).toFloat()).coerceIn(0f, 1f), { cacheMb = (StorageGuard.MIN_CAP_MB + it * (StorageGuard.CAP_MB - StorageGuard.MIN_CAP_MB)).toInt() / 4 * 4 }, Modifier.padding(horizontal = 20.dp), colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = W.Pink, inactiveTrackColor = Color(0xFF444448)))
        SNote("Wavy keeps cached songs under ${StorageGuard.CAP_MB} MB and clears anything older than a week by itself. Pictures are capped separately at ${StorageGuard.IMAGE_CAP_MB} MB. A new limit applies the next time you open Wavy.")
        StorageExtraRows()
    }
}

@Composable
fun UltronSettings(onBack: () -> Unit, openChat: () -> Unit) {
    var style by remember { mutableStateOf(S.s("ultron_style", "flirty")) }
    var gender by remember { mutableStateOf(S.s("ultron_gender", "")) }
    val scope = rememberCoroutineScope()
    var cleared by remember { mutableStateOf(false) }
    SPage("Ultron", onBack) {
        SNav("Open chat", "Talk to Ultron") { openChat() }
        SDivider()
        SRadio("Flirty", "Playful and teasing.", style != "friendly") { style = "flirty"; S.put("ultron_style", style) }
        SRadio("Friendly", "Warm and easygoing.", style == "friendly") { style = "friendly"; S.put("ultron_style", style) }
        SDivider()
        SRadio("I am male", "", gender == "male") { gender = "male"; S.put("ultron_gender", gender) }
        SRadio("I am female", "", gender == "female") { gender = "female"; S.put("ultron_gender", gender) }
        SRadio("Prefer not to say", "Ultron will not guess.", gender == "") { gender = ""; S.put("ultron_gender", gender) }
        SDivider()
        SToggle("Voice reply", "Ultron reads its answers aloud.", boolPref("ultron_speak", false))
        SNav("Clear chat history", if (cleared) "Cleared" else "Removes your chat with Ultron from the server.") {
            scope.launch { try { Api.delete("ultron_messages?task=eq.agent"); cleared = true } catch (e: Exception) { } }
        }
    }
}

@Composable
fun NotifSettings(onBack: () -> Unit) {
    SPage("Notifications", onBack) {
        Text("Choose which push notifications you'd like to get.", Modifier.padding(20.dp), style = ts(15, color = Color(0xFFB9B2C4)))
        val nrPerm = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { }
        val nrOn = boolPref("new_release_notif", false)
        LaunchedEffect(nrOn.value) { if (nrOn.value && android.os.Build.VERSION.SDK_INT >= 33) nrPerm.launch(android.Manifest.permission.POST_NOTIFICATIONS) }
        SToggle("New releases from artists you follow", "A notification when a followed artist puts out something new. Checked when you open Wavy, up to twice a day. Off by default.", nrOn)
    }
}

@Composable
fun AboutSettings(onBack: () -> Unit, onSignOut: () -> Unit = {}, go: (String) -> Unit = {}) {
    val ctx = LocalContext.current
    val ver = remember { try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName } catch (e: Exception) { "1.0.0" } }
    var resetAsk by remember { mutableStateOf(false) }
    val resetScope = rememberCoroutineScope()
    SPage("About Wavy", onBack) {
        Row(Modifier.padding(20.dp, 20.dp, 20.dp, 0.dp), verticalAlignment = Alignment.CenterVertically) { Text("Developer", Modifier.weight(1f), style = ts(18, FontWeight.Medium)); Text("Ayush Dubey", Modifier, style = ts(16, FontWeight.Medium)) }
        Row(Modifier.padding(20.dp, 14.dp, 20.dp, 0.dp), verticalAlignment = Alignment.CenterVertically) { val c0 = LocalContext.current
            Text("Follow", Modifier.weight(1f), style = ts(18, FontWeight.Medium))
            Text("@theayush.ad", Modifier.clickable { try { c0.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://instagram.com/theayush.ad")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { } }.padding(vertical = 5.dp), style = ts(16, FontWeight.Normal, Color(0xFFB9B2C4))) }
        Row(Modifier.padding(20.dp, 20.dp, 20.dp, 0.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Designer", Modifier.weight(1f), style = ts(18, FontWeight.Medium))
            Text("Naman Verma", Modifier, style = ts(16, FontWeight.Medium))
        }
        Row(Modifier.padding(20.dp, 14.dp, 20.dp, 0.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Follow", Modifier.weight(1f), style = ts(18, FontWeight.Medium))
            Text("@aaa_aaryann", Modifier.clickable {
                try { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://instagram.com/aaa_aaryann"))) } catch (_: Exception) { }
            }.padding(vertical = 5.dp), style = ts(16, FontWeight.Normal, Color(0xFFB9B2C4)))
        }
        SDivider()
        SSection("App")
        SNav("Updates", if (Updater.checking) "Checking..." else "Version $ver · check for a newer build") { go("set:updates") }
        SNav("Advanced options", "Sleep timer, party, smart controls and more") { go("set:adv") }
        SNav("Diagnostics", "Tap count and main-thread stalls") { go("set:diag") }
        SNav("Account", "Your profile, sign-in and playlist import accounts") { go("set:accounts") }
        SDivider()
        SSection("Community and support")

        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).glass(RoundedCornerShape(20.dp), 0.8f)) {
            SNav("Alternate website", "bangersongs.vercel.app") { try { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://bangersongs.vercel.app"))) } catch (_: Exception) {} }
            SNav("Licenses", "Open-source parts Wavy is built on") { go("set:licenses") }
            SNav("Wavy Wrapped", "Your year in music. Private, opt-in, deletable.") { go("wrapped") }
            SNav("Report a problem", "Send a description with photos or a video.") { go("report") }
            SNav("Install help", "If Android shows a warning while installing") { go("set:install") }
        }
        SDivider()
        SSection("This phone")
        SNav("Reset all settings", "Puts every setting back to how Wavy ships. Your history, likes and saved playlists stay.") { resetAsk = true }
        SNav("Sign out", "Leave this account on this phone") { onSignOut() }
        if (resetAsk) {
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { resetAsk = false },
                title = { Text("Reset all settings?", style = ts(18, FontWeight.Bold)) },
                text = {
                    Text(
                        "Every setting goes back to how Wavy ships: DJ blend and crossfade on, tap sound with haptic on, and your other tweaks gone. Your listening history, likes, saved playlists and picked languages are not touched.",
                        style = ts(14),
                    )
                },
                confirmButton = {
                    Text("Reset", Modifier.clickable { resetAsk = false; resetScope.launch { SettingsReset.run(ctx) } }.padding(12.dp), style = ts(15, FontWeight.SemiBold, Color(0xFFFF6B8A)))
                },
                dismissButton = {
                    Text("Cancel", Modifier.clickable { resetAsk = false }.padding(12.dp), style = ts(15))
                },
            )
        }
    }
}

@Composable
fun MostPlayedSettings(pc: PlayerConnection?, onBack: () -> Unit) {
    var rows by remember { mutableStateOf<List<Track>>(emptyList()) }
    LaunchedEffect(Unit) { rows = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { PlayCount.top(25) } }
    SPage("Most played and Replay Mix", onBack) {
        if (rows.isEmpty()) SNote("Nothing here yet. Songs you play build this list, counted on this phone only.")
        else Box(Modifier.padding(horizontal = 20.dp, vertical = 8.dp).fillMaxWidth().height(52.dp).clip(RoundedCornerShape(50)).background(if (hpEnh()) androidx.compose.ui.graphics.Brush.linearGradient(listOf(W.Pink, W.Violet, W.Violet)) else androidx.compose.ui.graphics.Brush.linearGradient(listOf(W.Pink, W.Pink)))
            .clickable { if (pc != null) { val mix = rows.shuffled(); playTracks(pc, mix, 0, "Replay Mix") } }, contentAlignment = Alignment.Center) { Text("Play Replay Mix (shuffled)", style = ts(16, FontWeight.SemiBold)) }
        rows.forEachIndexed { i, t ->
            Row(Modifier.fillMaxWidth().clickable { if (pc != null) playTracks(pc, rows, i, "Most played") }.padding(horizontal = 20.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(t.cover, 48.dp, 10)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(t.title, style = ts(16, FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(t.artist, style = ts(13, color = Color(0xFFB9B2C4)), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text("${PlayCount.countOf(t.id)} plays", Modifier.padding(start = 10.dp), style = ts(13, color = W.Dim))
            }
        }
    }
}

@Composable
fun AppsSettings(onBack: () -> Unit) {
    SPage("Apps and devices", onBack) {
        SSection("In the car")
        SNote("Always pay full attention to the road and abide by all traffic regulations.")
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun AdvancedSettings(pc: PlayerConnection?, go: (String) -> Unit = {}, onBack: () -> Unit) {
    var skip by rememberPreference(SkipSilenceKey, false)
    var speed by floatPref("speed", 1f)
    var sleepOpen by remember { mutableStateOf(false) }
    var sleepLabel by remember { mutableStateOf("Off") }
    SPage("Advanced options", onBack) {
        SSection("Listening")
        SNav("Sleep timer", "Music stops automatically.", sleepLabel) { sleepOpen = !sleepOpen }
        if (sleepOpen) androidx.compose.foundation.layout.FlowRow(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0, 15, 30, 45, 60).forEach { m ->
                Text(if (m == 0) "Off" else "$m min", Modifier.clip(RoundedCornerShape(50)).background(if (sleepLabel == (if (m == 0) "Off" else "$m min")) W.Pink else Color(0x2EFFFFFF)).clickable {
                    sleepLabel = if (m == 0) "Off" else "$m min"
                    try { if (m == 0) pc?.service?.sleepTimer?.clear() else pc?.service?.sleepTimer?.start(m) } catch (e: Exception) { }
                }.padding(horizontal = 14.dp, vertical = 8.dp), style = ts(13, FontWeight.Medium)) }
        }
        SNote("Playback speed: %.1fx. Adjust from 0.5x to 2x below.".format(speed))
        SSlider("Speed", (speed - 0.5f) / 1.5f) { speed = (0.5f + it * 1.5f).let { s -> (s * 10).toInt() / 10f } }
        SToggle("Skip silence", "Skips silent parts in songs.", object : MutableState<Boolean> {
            override var value: Boolean get() = skip; set(v) { skip = v }; override fun component1() = value; override fun component2(): (Boolean) -> Unit = { value = it } })
        SDivider()
        SSection("Sound")
        SToggle("Pocket Mode", "Auto boosts bass and volume when in your pocket.", boolPref("pocket", false))
        SDivider()
        SSection("Party Mode")
        SNote("Phones in a room start every change at the same server instant and keep correcting drift after that. These tune how hard this phone works to stay in step.")
        SToggle("Keep screen on in Party", "The screen stays awake while a party room is open.", boolPref("party_keep_screen", false))
        run {
            var syncProfile by remember { mutableStateOf(S.s("party_sync_profile", "balanced")) }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp).glass(RoundedCornerShape(16.dp), 0.8f).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 16.dp)) {
                    Text("Sync profile", style = ts(17, FontWeight.Medium))
                    Text(when (syncProfile) {
                        "tight" -> "Tight: checks the room a little faster. Best on good WiFi."
                        "saver" -> "Data saver: checks less often and preloads one song ahead."
                        else -> "Balanced: the default. Preloads two songs ahead."
                    }, style = ts(13, color = Color(0xFFB9B2C4)))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("tight" to "Tight", "balanced" to "Balanced", "saver" to "Saver").forEach { (k, l) ->
                        Text(l, Modifier.clip(RoundedCornerShape(50)).background(if (syncProfile == k) W.Pink else Color(0x22FFFFFF)).clickable { syncProfile = k; S.put("party_sync_profile", k) }.padding(horizontal = 10.dp, vertical = 5.dp), style = ts(12, FontWeight.Medium, Color.White))
                    }
                }
            }
        }
        run {
            var pre by remember { mutableStateOf(S.f("party_prefetch", 2f).toInt().coerceIn(1, 3)) }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp).glass(RoundedCornerShape(16.dp), 0.8f).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 16.dp)) {
                    Text("Preload ahead in Party", style = ts(17, FontWeight.Medium))
                    Text("Songs kept loaded behind the one playing, so changes need no load. More uses more data.", style = ts(13, color = Color(0xFFB9B2C4)))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(1, 2, 3).forEach { n ->
                        Text("$n", Modifier.clip(RoundedCornerShape(50)).background(if (pre == n) W.Pink else Color(0x22FFFFFF)).clickable { pre = n; S.put("party_prefetch", n.toFloat()) }.padding(horizontal = 12.dp, vertical = 5.dp), style = ts(12, FontWeight.Medium, Color.White))
                    }
                }
            }
        }
        run {
            var latOpen by remember { mutableStateOf(false) }
            var adj by remember { mutableStateOf(PartyClock.manualMs()) }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp).glass(RoundedCornerShape(16.dp), 0.8f).clickable { adj = PartyClock.manualMs(); latOpen = true }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 16.dp)) {
                    Text("Party sound delay", style = ts(17, FontWeight.Medium))
                    Text("Fine-tune the delay on this output so every phone in a room lands together.", style = ts(13, color = Color(0xFFB9B2C4)))
                }
                Text("${PartyClock.autoLatency() + PartyClock.manualMs()} ms", style = ts(15, FontWeight.SemiBold, W.Pink))
            }
            if (latOpen) androidx.compose.ui.window.Dialog(onDismissRequest = { latOpen = false }) {
                Column(Modifier.fillMaxWidth().glassSolid(RoundedCornerShape(28.dp)).padding(horizontal = 24.dp, vertical = 26.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Sound delay on ${PartyClock.outputName()}", style = ts(18, FontWeight.Bold))
                    Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Box(Modifier.size(40.dp).glass(CircleShape, 0.8f).clickable { adj -= 20; PartyClock.setManualMs(adj) }, contentAlignment = Alignment.Center) { Text("\u2212", style = ts(20, FontWeight.SemiBold)) }
                        Text("${PartyClock.autoLatency() + adj} ms", Modifier.widthIn(min = 84.dp), style = ts(18, FontWeight.Bold), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        Box(Modifier.size(40.dp).glass(CircleShape, 0.8f).clickable { adj += 20; PartyClock.setManualMs(adj) }, contentAlignment = Alignment.Center) { Text("+", style = ts(20, FontWeight.SemiBold)) }
                    }
                    Text("If this phone sounds late compared to the room, press +. If early, press \u2212.", Modifier.padding(top = 10.dp), style = ts(12, color = W.Dim), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    Text("Done", Modifier.padding(top = 18.dp).clip(RoundedCornerShape(50)).background(W.Pink).clickable { latOpen = false }.padding(horizontal = 26.dp, vertical = 10.dp), style = ts(15, FontWeight.SemiBold, Color.White))
                }
            }
        }
        SDivider()
        SSection("Smart controls")
        SToggle("Shake to skip", "Two firm shakes within 1.5 seconds skip a song.", boolPref("shake", false))
        SToggle("Battery saver", "Pauses background blur and the liquid glass effect until you turn this off. Music keeps playing as usual.", GlassBlur.saverState)
        SToggle("Auto-resume on headphones", "Music resumes when headphones connect.", boolPref("auto_resume", true))
        SToggle("Pause when headphones unplug", "Pauses when headphones are unplugged.", boolPref("pause_unplug", true))
        SToggle("Stop after current song", "Stops after the current song ends.", boolPref("stop_after_song", false))
        SDivider()
        // Everything new lives in Advanced options, not the main Settings list (Ayush, 1 Dec).
        SSection("Data and privacy")
        SToggle("Save data", "Loads artwork at half resolution everywhere, so lists and covers use much less data. Songs still play at your chosen audio quality.", boolPref("datasaver_on", false))
        SNote("Applies to artwork loaded after the switch; cached artwork keeps its quality.")
        SDivider()
        SSection("Start screen")
        var startTab by remember { mutableIntStateOf(S.s("start_tab", "0").toIntOrNull()?.coerceIn(0, 3) ?: 0) }
        listOf("Home", "Search", "Music", "Your Library").forEachIndexed { i, n ->
            SRadio(n, if (i == 0) "The default." else "", startTab == i) { startTab = i; S.put("start_tab", i.toString()) }
        }
        SDivider()
        SSection("Ultron")
        SNav("Ultron AI", "Style, voice reply and chat history") { go("set:ultron") }
    }
}

@Composable
fun AccountsSettings(onBack: () -> Unit, onSignOut: () -> Unit = {}, go: (String) -> Unit = {}) {
    SPage("Accounts", onBack) {
        SNote("The accounts actually connected in Wavy. Nothing here is shared publicly.")
        SSection("Sign-in account")
        if (Api.uid.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp).glass(RoundedCornerShape(16.dp), 0.8f).padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(Api.email.ifBlank { "Signed in" }, style = ts(17, FontWeight.Medium))
                    Text("Connected", style = ts(13, color = W.Pink))
                }
                Text("Sign out", Modifier.clip(RoundedCornerShape(50)).clickable { onSignOut() }.padding(horizontal = 14.dp, vertical = 8.dp), style = ts(14, FontWeight.Medium, Color(0xFFFF6B8A)))
            }
        } else {
            SNote(
                if (guestMode()) "You are using Wavy as a guest. Your history, likes and sets stay on this phone, and they are kept if you sign in later."
                else "Not signed in. Everything that does not need an account keeps working as a guest.",
            )
            SLoginWithAccount(onSignIn = { go("yt_signin") })
        }
        SSection("YouTube")
        if (YtAuth.connected) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp).glass(RoundedCornerShape(16.dp), 0.8f).padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(YtAuth.accountName.ifBlank { YtAuth.accountEmail }.ifBlank { "Connected account" }, style = ts(17, FontWeight.Medium))
                    if (YtAuth.accountEmail.isNotBlank()) Text(YtAuth.accountEmail, style = ts(13, color = Color(0xFFB9B2C4)))
                    Text("Connected. Your playlists show in Your Library.", style = ts(13, color = W.Pink))
                }
                Text("Disconnect", Modifier.clip(RoundedCornerShape(50)).clickable { YtAuth.signOut() }.padding(horizontal = 14.dp, vertical = 8.dp), style = ts(14, FontWeight.Medium, Color(0xFFFF6B8A)))
            }
        } else {
            BrandAccountRow(false) { go("yt_signin") }
        }
        SSection("Spotify")
        if (SpAuth.connected) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp).glass(RoundedCornerShape(16.dp), 0.8f).padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(SpAuth.name.ifBlank { "Connected account" }, style = ts(17, FontWeight.Medium))
                    Text("Connected. Your playlists show in Your Library.", style = ts(13, color = W.Pink))
                }
                Text("Disconnect", Modifier.clip(RoundedCornerShape(50)).clickable { SpAuth.signOut() }.padding(horizontal = 14.dp, vertical = 8.dp), style = ts(14, FontWeight.Medium, Color(0xFFFF6B8A)))
            }
            SToggle("Keep my likes in sync", "A song you heart in Wavy is also liked there, and removing the heart removes it. Only songs that match for sure are changed. Off by default.", boolPref("sp_sync_likes", false))
        } else {
            BrandAccountRow(true) { go("sp_signin") }
        }
        Spacer(Modifier.height(6.dp))
        SNav("Scrobbling", "Record what you play in your own history account") { go("set:scrobble") }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
fun BehaviorSettings(onBack: () -> Unit) {
    SPage("Behavior", onBack) {
        SNote("Small touches that change how Wavy answers your taps and swipes. Everything here can be turned off.")
        SSection("Player")
        SToggle("Tap background to close player", "Tap the empty area behind the song art to close the player.", boolPref("beh_bg_tap_close", false))
        SToggle("Haptic feedback", "A small vibration when you tap and hold things.", boolPref("beh_haptics", true))
        SSection("Swipes")
        SPick("Swipe right on a song", "What a right swipe does in song lists.", listOf("queue" to "Add to queue", "next" to "Play next", "like" to "Like", "off" to "Nothing"), "beh_swipe_right", "queue")
        SPick("Swipe left on a song", "What a left swipe does in song lists.", listOf("off" to "Nothing", "queue" to "Add to queue", "next" to "Play next", "like" to "Like"), "beh_swipe_left", "off")
        SPick("Double tap in the Music tab", "Like is the default. Seek jumps 10 seconds back or forward from the left or right side.", listOf("like" to "Like the song", "seek" to "Seek 10 seconds (sides), like (middle)", "off" to "Nothing"), "beh_dtap", "like")
        SPick("Swipe on the mini player", "Swipe left or right on the bar at the bottom.", listOf("off" to "Nothing", "track" to "Change track"), "beh_mini_swipe", "off")
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
fun SoundProfiles(onBack: () -> Unit) {
    var eqFind by remember { mutableStateOf(false) }
    if (eqFind) { EqDeviceSearch { eqFind = false }; return }
    var msGuide by remember { mutableStateOf(false) }
    if (msGuide) { MultiSpeakerGuide { msGuide = false }; return }
    val (kind, dev) = remember { WavyFx.currentDevice() }
    var edit by remember { mutableStateOf<String?>(null) }
    val profiles = listOf("earbuds" to ("Earphones / Earbuds" to "Clear vocals, safe volume limit, spatial feel"), "wired" to ("Wired / AUX" to "Flat studio sound, no delay"), "phone" to ("Phone speaker" to "Loudness + voice boost"))
    SPage("Sound profiles", onBack) {
        Text("When earbuds, headphones or speakers connect, Wavy detects them and adjusts the sound automatically.", Modifier.padding(20.dp), style = ts(14, color = Color(0xFFB9B2C4)))
        SNav("Play on many speakers", "What works for 2, 3 or more speakers, in plain words") { msGuide = true }
        SNav("Find your headphones", "Search any earphone or headphone and tune the equalizer for it") { eqFind = true }
        SSection("Now connected")
        Row(Modifier.padding(20.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(dev, style = ts(17, FontWeight.Medium)); Text("${profiles.first { it.first == kind }.second.first} profile ON", style = ts(13, color = Color(0xFFB9B2C4))) }
            Text("Active", style = ts(14, FontWeight.Medium, W.Pink)) }
        SDivider()
        SSection("Auto sound profiles")
        profiles.forEach { (k, d) ->
            Row(Modifier.padding(20.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text(d.first, style = ts(17, FontWeight.Medium)); Text(d.second, style = ts(13, color = Color(0xFFB9B2C4))) }
                Text("Edit", Modifier.clickable { edit = if (edit == k) null else k }, style = ts(14, FontWeight.Medium, W.Pink)) }
            if (edit == k) {
                var b by floatPref("prof_${k}_bass", 0f); var sp by floatPref("prof_${k}_space", 0f); var l by floatPref("prof_${k}_loud", 0f)
                SSlider("Bass", b) { b = it }; SSlider("Spatial", sp) { sp = it }; SSlider("Loudness", l) { l = it }
            }
        }
        SDivider()
        SSection("Smart options")
        SToggle("Auto-switch profile", "The profile switches automatically when the device changes.", boolPref("auto_switch", true))
    }
}

@Composable
fun MusicLanguageSettings(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val counts = rememberVettedLanguageCounts()
    // the same list the picker offers: this page hid ten of the sixteen languages while their pools were still being
    // measured (pre-flight, 16 Dec)
    val choices = offeredLanguages(counts)
    val available = choices.map { LangGuard.canonical(it.first) }.toSet()
    val selected = remember { mutableStateListOf<String>().apply { addAll(LangGuard.selected().flatMap { if (it == "south") listOf("tamil", "telugu", "kannada", "malayalam") else listOf(it.lowercase()) }) } }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    SPage("Music languages", onBack) {
        SNote("Only these languages are used for recommendations.")
        choices.forEach { (code, name) ->
            val key = LangGuard.canonical(code)
            SRadio(name, "", key in selected) {
                if (key in selected) selected.remove(key) else selected.add(key)
            }
        }
        SNav(if (saving) "Saving..." else "Save languages", error ?: "Choose at least one language.") {
            val visibleSelection = selected.filter { it in available }.toSet()
            if (!saving && visibleSelection.isNotEmpty()) {
                saving = true; error = null
                scope.launch {
                    try {
                        if (Api.signedIn) Api.post("user_prefs", org.json.JSONObject().put("user_id", Api.uid).put("languages", org.json.JSONArray(visibleSelection.toList())), true)
                        Builder.setLangs(visibleSelection)
                        resetLanguageCaches(); MusicRefresh.n++; onBack()
                    } catch (e: Exception) { error = "Could not save. Try again." }
                    saving = false
                }
            }
        }
    }
}


/** The honest install steps: a sideloaded app always gets Android's protection prompt, so say what it is and how to get past it calmly. */
@Composable
fun InstallHelpPage(onBack: () -> Unit) {
    SPage("Install help", onBack) {
        Text("Wavy is installed from a file, not from the Play Store, so Android shows its protection prompt. That prompt is about where the app came from, not about Wavy being unsafe.", Modifier.padding(20.dp, 16.dp), style = ts(15, color = Color(0xFFCFC8D9)))
        val steps = listOf(
            "Tap More details on the warning, then Install anyway.",
            "If Android says unknown apps are blocked: Settings > Apps > the app you opened the file with (Chrome, Files) > Install unknown apps > Allow.",
            "If Play Protect offers to scan the file, you can scan it; it reports no problem on Wavy builds.",
            "Always update from the same link, so the new file has the same signature as the one already installed.",
        )
        steps.forEachIndexed { i, t ->
            Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.Top) {
                Text("${i + 1}", Modifier.width(26.dp), style = ts(15, FontWeight.Bold, W.Pink))
                Text(t, style = ts(15))
            }
        }
        Text("Nothing in Wavy asks for money, ads or a login to a third-party account. If a screen does, it is not Wavy.", Modifier.padding(20.dp, 16.dp), style = ts(13, color = W.Dim))
    }
}


/** One tap sends what the app itself recorded; lives in Settings > Privacy > Diagnostics. */
@Composable
fun ShareDiagnosticsRow() {
        val shareCtx = androidx.compose.ui.platform.LocalContext.current
        SNav("Share diagnostics", "Send the last few thousand app log lines") {
            try {
                val dir = java.io.File(shareCtx.cacheDir, "diag").apply { mkdirs() }
                val f = java.io.File(dir, "wavy-diagnostics.txt")
                val head = "Wavy diagnostics\nbuild=" + com.wavy.music.BuildConfig.VERSION_NAME +
                    " device=" + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL +
                    " android=" + android.os.Build.VERSION.SDK_INT +
                    " langs=" + LangGuard.selected().joinToString(",") +
                    " lines=" + WavyLog.size() + "\n\n"
                f.writeText(WavyLog.dump(head))
                val uri = androidx.core.content.FileProvider.getUriForFile(shareCtx, shareCtx.packageName + ".FileProvider", f)
                val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(android.content.Intent.EXTRA_STREAM, uri)
                    putExtra(android.content.Intent.EXTRA_SUBJECT, "Wavy diagnostics")
                    addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                shareCtx.startActivity(android.content.Intent.createChooser(send, "Send diagnostics"))
            } catch (e: Exception) {
                android.widget.Toast.makeText(shareCtx, "Could not prepare the file: " + (e.message ?: "?"), android.widget.Toast.LENGTH_LONG).show()
            }
        }
}
