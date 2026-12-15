// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import androidx.compose.foundation.*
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
import com.wavy.music.constants.*
import com.wavy.music.utils.rememberPreference

/** Lyrics timing offset in ms. Positive = lyrics appear later (for Bluetooth audio that arrives late). Read by every lyrics view. */
object LyricOff { val ms: Long get() = S.s("lyric_off_ms", "0").toLongOrNull()?.coerceIn(-2000L, 2000L) ?: 0L }

/** A row of small chips (one selected). */
@Composable
fun SChips(options: List<Pair<String, String>>, selected: String, onPick: (String) -> Unit) {
    androidx.compose.foundation.layout.FlowRow(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (id, label) ->
            Text(label, Modifier.clip(RoundedCornerShape(50)).background(if (id == selected) W.Pink else Color(0x2EFFFFFF)).clickable { onPick(id) }.padding(horizontal = 14.dp, vertical = 8.dp), style = ts(13, FontWeight.Medium))
        }
    }
}

/** A row that opens a small text box. Saved only when the user taps Save. */
@Composable
fun STextRow(title: String, desc: String, value: String, hint: String = "", onSave: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var txt by remember(value) { mutableStateOf(value) }
    SNav(title, desc, if (value.isBlank()) "Not set" else value) { txt = value; open = true }
    if (open) androidx.compose.ui.window.Dialog(onDismissRequest = { open = false }) {
        Column(Modifier.fillMaxWidth().glassSolid(RoundedCornerShape(24.dp)).padding(20.dp)) {
            Text(title, style = ts(18, FontWeight.SemiBold))
            Box(Modifier.padding(top = 14.dp).fillMaxWidth().glass(RoundedCornerShape(14.dp), 0.8f).padding(14.dp)) {
                if (txt.isEmpty() && hint.isNotEmpty()) Text(hint, style = ts(15, color = Color(0x88FFFFFF)))
                BasicTextField(txt, { txt = it }, singleLine = true, textStyle = ts(15, FontWeight.Medium), cursorBrush = SolidColor(W.Pink), modifier = Modifier.fillMaxWidth())
            }
            Row(Modifier.padding(top = 16.dp).fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Text("Cancel", Modifier.clip(RoundedCornerShape(50)).clickable { open = false }.padding(horizontal = 16.dp, vertical = 8.dp), style = ts(15, FontWeight.Medium, W.Dim))
                Text("Save", Modifier.clip(RoundedCornerShape(50)).background(W.Pink).clickable { onSave(txt.trim()); open = false }.padding(horizontal = 20.dp, vertical = 8.dp), style = ts(15, FontWeight.SemiBold))
            }
        }
    }
}

@Composable
fun LyricsSettings(onBack: () -> Unit) {
    SPage("Lyrics", onBack) {
        SSection("Timing")
        var off by remember { mutableIntStateOf(LyricOff.ms.toInt()) }
        SNote("Lyrics timing offset: ${if (off > 0) "+" else ""}$off ms. Use a positive number when you hear the song later than you see the lyrics, which Bluetooth headphones do. Use a negative number to show the lyrics earlier.")
        SSlider("Timing offset", (off + 1000f) / 2000f) { f -> off = (((f * 2000f - 1000f) / 50f).toInt() * 50).coerceIn(-1000, 1000); S.put("lyric_off_ms", off.toString()) }
        Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf("-50" to -50, "+50" to 50, "Reset" to 0).forEach { (l, d) ->
                Text(l, Modifier.clip(RoundedCornerShape(50)).background(Color(0x2EFFFFFF)).clickable { off = if (l == "Reset") 0 else (off + d).coerceIn(-1000, 1000); S.put("lyric_off_ms", off.toString()) }.padding(horizontal = 16.dp, vertical = 8.dp), style = ts(13, FontWeight.Medium))
            }
        }
        SDivider()
        SSection("Where lyrics come from")
        SNote("Wavy asks several open lyrics sources at the same time and shows the first one that has time-synced lines. You can also type or paste your own lyrics for a song from the player; yours always win.")
        SSection("Display")
        SNote("Tap the lyrics in the player to switch the caption style. Reduce animations (Content and display) also calms the lyrics.")
    }
}

@Composable
fun ListeningHistorySettings(onBack: () -> Unit, go: (String) -> Unit) {
    SPage("Privacy", onBack) {
        SSection("Listening history")
        SToggle("Private listening", "Pauses your listening history: songs you play are not saved to Recently played and do not shape recommendations until you turn this back off.", boolPref("private_listening", false))
        var recentCleared by remember { mutableStateOf(false) }
        SNav("Clear recently played", if (recentCleared) "Cleared" else "Removes the Recently played list on this phone. Your liked songs stay.") {
            if (!recentCleared) { S.clearPrefix("recent_tracks_"); Recent.reset(); PlayCount.reset(); recentCleared = true }
        }
        SNav("Most played", "Your most played songs on this phone, by real play count") { go("set:mostplayed") }
        SToggle("Pause search history", "Searches are not saved on this phone while this is on.", dsBool(PauseSearchHistoryKey, false))
        SToggle("Block screenshots", "Hides Wavy from screenshots and the recent apps view.", dsBool(DisableScreenshotKey, false))
        SDivider()
        SSection("Downloads from likes")
        var dl by rememberPreference(AutoDownloadOnLikeKey, false)
        SToggle("Download songs you like", "Saves a song for offline play when you heart it, at your download quality. Removing a like never deletes a download. Off by default.", object : MutableState<Boolean> {
            override var value: Boolean get() = dl; set(v) { dl = v }; override fun component1() = value; override fun component2(): (Boolean) -> Unit = { value = it } })
        SToggle("Smart downloads", "On Wi-Fi, saves the songs you play most (up to 10 a day) so they play offline. Off by default.", boolPref("smart_dl", false))
        SDivider()
        SSection("Diagnostics")
        SToggle("Send error reports", "On by default so problems get fixed. Sends crashes and errors (app version, screen, error text, phone model). No personal data. Turn off anytime.", boolPref("send_errors2", true))
        SToggle("Show what the player is doing", "A small line on the party player with the hook in, the cut, the position and which deck is live. For reporting a problem; off by default.", boolPref("dbg_player", false))
        ShareDiagnosticsRow()
    }
}

/** Reverb presets, echo and 8D direction, shown inside Pro audio. */
@Composable
fun ReverbEchoRows() {
    val rev = boolPref("fx_reverb", false)
    SToggle("Reverb", "Place the music in a room, hall or plate.", rev)
    if (rev.value) {
        var p by remember { mutableStateOf(S.s("fx_rev_preset", "hall")) }
        SChips(listOf("room" to "Room", "hall" to "Hall", "plate" to "Plate"), p) { p = it; S.put("fx_rev_preset", it) }
    }
    val echo = boolPref("fx_echo", false)
    SToggle("Echo", "Repeats the sound with a delay. Best with headphones.", echo)
    if (echo.value) {
        var ms by floatPref("fx_echo_ms", 400f); var fb by floatPref("fx_echo_fb", 0.45f); var mx by floatPref("fx_echo_mix", 0.3f)
        SChips(listOf("slap" to "Slapback", "quarter" to "Quarter", "dub" to "Dub"), "") { id ->
            when (id) { "slap" -> { ms = 110f; fb = 0.2f; mx = 0.25f }; "quarter" -> { ms = 400f; fb = 0.45f; mx = 0.3f }; else -> { ms = 650f; fb = 0.6f; mx = 0.35f } }
        }
        SSlider("Time: ${ms.toInt()} ms", (ms - 60f) / 840f) { ms = (60f + it * 840f).toInt().toFloat() }
        SSlider("Repeats: ${(fb * 100).toInt()}%", fb / 0.8f) { fb = (it * 0.8f * 100).toInt() / 100f }
        SSlider("Mix: ${(mx * 100).toInt()}%", mx / 0.6f) { mx = (it * 0.6f * 100).toInt() / 100f }
    }
}

@Composable
fun EightDDirection() {
    var d by remember { mutableStateOf(S.s("fx_8d_dir", "lr")) }
    SChips(listOf("lr" to "Left to right", "rl" to "Right to left"), d) { d = it; S.put("fx_8d_dir", it) }
}

@Composable
fun ProxySettingsRows() {
    var on by rememberPreference(ProxyEnabledKey, false)
    var url by rememberPreference(ProxyUrlKey, "")
    var type by rememberPreference(ProxyTypeKey, "HTTP")
    SToggle("Proxy", "Send Wavy's music requests through a proxy, for songs blocked in your country. Off by default. Takes effect the next time you open Wavy.", object : MutableState<Boolean> {
        override var value: Boolean get() = on; set(v) { on = v }; override fun component1() = value; override fun component2(): (Boolean) -> Unit = { value = it } })
    if (on) {
        STextRow("Proxy address", "Host and port, like 10.0.0.2:8080", url, "host:port") { url = it }
        SChips(listOf("HTTP" to "HTTP", "SOCKS" to "SOCKS"), type) { type = it }
    }
}

@Composable
fun StorageExtraRows() {
    var songCache by rememberPreference(EnableSongCacheKey, true)
    var pre by rememberPreference(PreCacheTracksKey, 0)
    var preWifi by rememberPreference(PreCacheOnlyWifiKey, true)
    var img by rememberPreference(MaxImageCacheSizeKey, StorageGuard.IMAGE_CAP_MB)
    SSection("Song cache")
    SToggle("Cache songs while playing", "Keeps recently played songs on this phone so they start faster and replay without data.", object : MutableState<Boolean> {
        override var value: Boolean get() = songCache; set(v) { songCache = v }; override fun component1() = value; override fun component2(): (Boolean) -> Unit = { value = it } })
    SToggle("Get the next songs ready", "Loads the next songs in the queue ahead of time. Uses some extra data.", object : MutableState<Boolean> {
        override var value: Boolean get() = pre > 0; set(v) { pre = if (v) 2 else 0 }; override fun component1() = value; override fun component2(): (Boolean) -> Unit = { value = it } })
    if (pre > 0) SToggle("Only on Wi-Fi", "Skips getting songs ready on mobile data.", object : MutableState<Boolean> {
        override var value: Boolean get() = preWifi; set(v) { preWifi = v }; override fun component1() = value; override fun component2(): (Boolean) -> Unit = { value = it } })
    SSection("Picture cache")
    SNote("Picture cache limit: $img MB. Wavy never keeps more than 128 MB of pictures. Applies the next time you open Wavy.")
    SSlider("Picture cache", ((img - 16).coerceIn(0, 112)) / 112f) { img = (16 + it * 112).toInt() / 8 * 8 }
}

/** About > Licenses: a quiet list of the open-source parts Wavy is built on (legal credit). */
@Composable
fun LicensesPage(onBack: () -> Unit) {
    // Names here are only the pieces actually compiled into this build, each with its real licence. The fork's lineage
    // lives in the source and the repository, not in the app (Ayush, 15 Dec: no upstream credit, no links on this screen).
    val rows = listOf(
        "InnerTubeX" to "GPL-3.0 - YouTube stream extraction",
        "QuackJS" to "GPL-3.0 - JavaScript engine for stream signatures",
        "Haze" to "Apache-2.0 - blur and glass effects",
        "Backdrop" to "Apache-2.0 - liquid glass lens (Android 13+)",
        "NewPipe Extractor" to "GPL-3.0 - backup stream finder",
        "Material Kolor" to "MIT - colours from artwork",
        "Coil" to "Apache-2.0 - image loading",
        "Media3 (ExoPlayer)" to "Apache-2.0 - audio playback",
        "Ktor" to "Apache-2.0 - network",
        "Kuromoji" to "Apache-2.0 - Japanese text",
        "Jetpack Compose and AndroidX" to "Apache-2.0 - app UI",
        "Kotlin and kotlinx" to "Apache-2.0 - language and coroutines",
        "Figtree font" to "SIL OFL-1.1 - app text",
        "Chromaprint (AcoustID)" to "LGPL-2.1+ - audio fingerprinting for finding a song by listening. Linked as a separate library; the full licence text is in the Wavy source under app/src/main/cpp/chromaprint/LICENSE.md"
    )
    SPage("Licenses", onBack) {
        SNote("Wavy is free software under the GNU General Public License v3.0. These open-source parts are used, with thanks to their authors.")
        // One quiet style for the whole screen: no name leads, nothing is bold, every line reads at the same weight and
        // colour (Ayush, 15 Dec: the bright bold name over a dim licence line is the treatment he wants gone).
        rows.forEach { (n, l) ->
            Text(
                n + " - " + l,
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp).glass(RoundedCornerShape(16.dp), 0.8f).padding(horizontal = 16.dp, vertical = 12.dp),
                style = ts(14, FontWeight.Normal, Color(0xFFB9B2C4)),
            )
        }
    }
}
