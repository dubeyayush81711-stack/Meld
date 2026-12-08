// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.metrolist.music.R
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.graphics.asImageBitmap
import android.content.Context

data class WavyTheme(val id: String, val name: String, val accent: Color, val accent2: Color, val bg: Color, val home: String, val card: Color = Color(0xFF1B1B1B), val sheet: Color = Color(0xF5111B21), val base: Color = Color(0xFF0B0B0D))

/** Display choices. The default is the original hot pink. */
object Theming {
    val themes = listOf(
        WavyTheme("hotpink", "Hot pink (default)", Color(0xFFFF2D78), Color(0xFFC2185B), Color(0xFF0B0B0D), "midnight"),
        WavyTheme("pink", "Violet", Color(0xFF8B5CF6), Color(0xFFD946EF), Color(0xFF0B0B0D), "midnight"),
        WavyTheme("midnight", "Midnight", Color(0xFFFF2D78), Color(0xFFC2185B), Color(0xFF121212), "midnight"),
        WavyTheme("aurora", "Aurora (colourful Home)", Color(0xFFFF2D78), Color(0xFFC2185B), Color(0xFF0B0B0D), "aurora"),
        WavyTheme("purple", "Purple", Color(0xFFA855F7), Color(0xFF6D28D9), Color(0xFF0B0B0D), "midnight"),
        WavyTheme("blue", "Blue", Color(0xFF3B82F6), Color(0xFF1D4ED8), Color(0xFF0B0B0D), "midnight"),
        WavyTheme("green", "Green", Color(0xFF22C55E), Color(0xFF15803D), Color(0xFF0B0B0D), "midnight"),
        WavyTheme("orange", "Orange", Color(0xFFFB923C), Color(0xFFEA580C), Color(0xFF0B0B0D), "midnight"),
        WavyTheme("red", "Red", Color(0xFFEF4444), Color(0xFFB91C1C), Color(0xFF0B0B0D), "midnight"),
        WavyTheme("teal", "Teal", Color(0xFF14B8A6), Color(0xFF0F766E), Color(0xFF0B0B0D), "midnight"),
        WavyTheme("vice", "Neon sunset", Color(0xFFF76685), Color(0xFFFFA948), Color(0xFF120A1F), "aurora", Color(0xFF231338), Color(0xF51A0F2B), Color(0xFF0A0512)),
        WavyTheme("leonida", "Sunset", Color(0xFFFF4F8B), Color(0xFFFF9A3C), Color(0xFF1A0B2E), "aurora", Color(0xFF2A1240), Color(0xF5200E38), Color(0xFF0E0618)),
        WavyTheme("blackorange", "Black and orange", Color(0xFFFF7A1A), Color(0xFFC2410C), Color(0xFF000000), "midnight"),
    )
    private var loaded = false
    private val themeId = mutableStateOf("hotpink")
    private val fontId = mutableStateOf("inter")
    private fun load() { if (loaded) return; val sp = S.s("theme", ""); if (sp.isNotEmpty() || S.s("ui_font", "").isNotEmpty() || true) { loaded = true; if (!S.b("pink_back")) { S.put("pink_back", true); S.put("theme", "hotpink") }; if (!S.b("bg_black_v1")) { S.put("bg_black_v1", true); if (S.s("theme", "hotpink") in setOf("vice", "leonida", "aurora")) { S.put("theme", "hotpink"); S.put("home_look", "midnight") } }; themeId.value = S.s("theme", "hotpink"); fontId.value = S.s("ui_font", "inter") } }
    fun reload() { loaded = false; load() }
    fun cur(): WavyTheme { load(); return themes.firstOrNull { it.id == themeId.value } ?: themes[0] }
    fun fontKey(): String { load(); return fontId.value }
    fun setTheme(t: WavyTheme) { load(); themeId.value = t.id; S.put("theme", t.id); S.put("home_look", t.home); if (t.id == "vice" || t.id == "leonida") setFont("outfit") }
    fun setFont(id: String) { load(); fontId.value = id; S.put("ui_font", id) }
    fun reset() { setTheme(themes[0]); setFont("inter") }

    @OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
    private fun variable(res: Int): FontFamily = FontFamily(*listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map { w ->
        Font(res, w, variationSettings = FontVariation.Settings(FontVariation.weight(w.weight)))
    }.toTypedArray())

    val fonts: List<Pair<String, String>> = listOf("inter" to "Inter (default)", "figtree" to "Figtree", "poppins" to "Poppins", "nunito" to "Nunito", "outfit" to "Outfit", "manrope" to "Manrope", "space_grotesk" to "Space Grotesk")
    private val families = HashMap<String, FontFamily>()
    fun family(id: String = fontKey()): FontFamily = families.getOrPut(id) {
        when (id) {
            "inter" -> Inter
            "poppins" -> Poppins
            "nunito" -> variable(R.font.nunito)
            "outfit" -> variable(R.font.outfit)
            "manrope" -> variable(R.font.manrope)
            "space_grotesk" -> variable(R.font.space_grotesk)
            else -> Figtree
        }
    }
}

@Composable
fun DisplaySettings(onBack: () -> Unit, go: (String) -> Unit = {}) {
    var confirm by remember { mutableStateOf(false) }
    val sel = Theming.cur().id; val font = Theming.fontKey()
    SPage("Display", onBack) {
        SNote("Only changes how Wavy looks. The default is the look you already have. Songs and audio are never touched.")
        run {
            var enh by remember { mutableStateOf(S.b("look_enhanced", true)) }
            Text("Look", Modifier.padding(start = 20.dp, top = 20.dp, bottom = 8.dp), style = ts(20, FontWeight.Bold))
            Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth().glass(RoundedCornerShape(50), 0.8f).padding(4.dp)) {
                listOf(false to "Normal", true to "Enhanced").forEach { (v, label) ->
                    Text(label, Modifier.weight(1f).clip(RoundedCornerShape(50)).then(if (enh == v) Modifier.background(W.Pink) else Modifier).clickable { enh = v; S.put("look_enhanced", v); Look.enh = v }.padding(vertical = 11.dp), style = ts(15, FontWeight.SemiBold), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
            Text(if (enh) "Enhanced: the new look with the Home hero, 3D shelves, glass and the animated welcome." else "Normal: the look from before the redesign. Original welcome, Home, Music tab, Search, Library, login, podcasts and profile page. Changes right away.", Modifier.padding(20.dp, 8.dp), style = ts(13, color = Color(0xFFB9B2C4)))
        }
        SToggle("Full glass blur", when {
            !CanBlur -> "Real blur needs Android 12 or newer. This phone shows frosted glass instead."
            GlassBlur.full && !LensBudget.allowed -> "Blur is on. The extra lens effect was paused this session because frames were slow."
            GlassBlur.full -> "Blur is on: navbar, mini player and sheets blur what is behind them."
            else -> "Turn on for real background blur on the navbar, mini player and sheets."
        }, GlassBlur.state)
        SSection("Player")
        SToggle("Full cover background", "On: the song's cover fills the Music tab and player background, dimmed so text stays readable. Off: a smooth background made from the cover's colours.", boolPref("player_cover_bg", false))
        SSection("Home")
        SToggle("Hero carousel", "Big swiping cards at the top of Home, Podcasts and Audiobooks. On Home, turning it on hides the Liked Songs, Daily Mix and Listen Together tiles.", remember { object : MutableState<Boolean> { override var value: Boolean get() = HomeFlags.hero.value; set(v) { HomeFlags.hero.value = v; S.put("home_hero_on", v) }; override fun component1() = value; override fun component2(): (Boolean) -> Unit = { value = it } } })
        SToggle("Let's listen grid", "A grid of songs picked from your taste, shown near the top of Home.", remember { object : MutableState<Boolean> { override var value: Boolean get() = HomeFlags.grid.value; set(v) { HomeFlags.grid.value = v; S.put("home_grid_on", v) }; override fun component1() = value; override fun component2(): (Boolean) -> Unit = { value = it } } })
        SSection("Theme")
        Theming.themes.forEach { t ->
            val desc = when (t.id) {
                "aurora" -> "The colourful Home you had before."
                "midnight" -> "Dark grey, calm and clean."
                "leonida" -> "Hot pink to orange sunset, teal glow, warm night purple. A different mood on every screen."
                "vice" -> "Neon pink and sunset orange on deep purple, bold type."
                else -> ""
            }
            SRadio(t.name, desc, sel == t.id, dot = t.accent) { Theming.setTheme(t) }
        }
        SSection("Font")
        Theming.fonts.forEach { (id, name) ->
            SRadio(name, "The quick brown fox jumps over the lazy dog", font == id) { Theming.setFont(id) }
        }
        SSection("Behavior")
        SNav("Behavior", "Taps, swipes and haptics") { go("set:behavior") }
        SSection("Wallpaper")
        WallpaperSettings()
        SSection("Reset")
        SNav("Reset display", "Go back to the default look and font") { confirm = true }
        Spacer(Modifier.height(24.dp))
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Reset display?") },
        text = { Text("Your theme and font go back to the default.") },
        confirmButton = { TextButton({ Theming.reset(); confirm = false }) { Text("Reset") } },
        dismissButton = { TextButton({ confirm = false }) { Text("Cancel") } },
    )
}


/** Optional Home wallpaper from the user's own photo. Saved on this phone only, resized, with a dark layer so text stays readable. */
object Wallpaper {
    var version by mutableIntStateOf(0)
    private fun file(c: Context) = java.io.File(c.filesDir, "wallpaper.jpg")
    fun has(c: Context) = file(c).exists()
    fun bytes(c: Context): ByteArray = file(c).readBytes()
    fun writeBytes(c: Context, b: ByteArray) { file(c).writeBytes(b) }
    fun deleteFile(c: Context) { file(c).delete() }
    fun load(c: Context): android.graphics.Bitmap? = try { file(c).takeIf { it.exists() }?.let { android.graphics.BitmapFactory.decodeFile(it.path) } } catch (t: Throwable) { null }
    fun blur(@Suppress("UNUSED_PARAMETER") v: Int): Float = S.s("wp_blur", "0.25").toFloatOrNull()?.coerceIn(0f, 1f) ?: 0.25f
    fun setBlur(x: Float) { S.put("wp_blur", "%.2f".format(java.util.Locale.US, x)); version++ }
    /** blur = shrink then let the GPU stretch it back (bilinear): cheap on a slow phone, approximate look */
    fun loadBlurred(c: Context, b: Float): android.graphics.Bitmap? {
        val src = load(c) ?: return null
        if (b <= 0.01f) return src
        val f = 1f / (1f + b * 14f)
        return android.graphics.Bitmap.createScaledBitmap(src, maxOf(8, (src.width * f).toInt()), maxOf(8, (src.height * f).toInt()), true)
    }
    fun import(c: Context, uri: android.net.Uri): Boolean = try {
        val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        c.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, o) }
        var sample = 1; while (maxOf(o.outWidth, o.outHeight) / sample > 1600) sample *= 2
        val bmp = c.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }) }
        if (bmp == null) false else { file(c).outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, it) }; version++; SettingsSync.wallpaperChanged(c); true }
    } catch (t: Throwable) { false }
    fun clear(c: Context) { file(c).delete(); S.put("wp_places", "home"); S.put("wp_blur", "0.25"); version++; SettingsSync.wallpaperChanged(c) }
    fun places(@Suppress("UNUSED_PARAMETER") v: Int): Set<String> = S.s("wp_places", "home").split(',').filter { it.isNotBlank() }.toSet()
    fun toggle(p: String) { val s = places(0).toMutableSet(); if (!s.add(p)) s.remove(p); S.put("wp_places", s.joinToString(",")); version++ }
}

@Composable
fun WallpaperLayer(place: String = "home") {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val v = Wallpaper.version
    val bl = Wallpaper.blur(v)
    val bmp by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, v, bl) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Wallpaper.loadBlurred(ctx, bl)?.also { BackdropLuma.measure(it) }?.asImageBitmap() } }
    val b = bmp
    if (b != null && place in Wallpaper.places(v)) {
        androidx.compose.foundation.Image(b, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        // a sharp photo needs a strong scrim for text; the more it is blurred the more it can show through, like a blurry photo instead of going black
        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.62f - 0.30f * bl)))
        return
    }
    if (Theming.cur().id == "leonida") LeonidaBg(place)
}

@Composable
fun WallpaperSettings() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val v = Wallpaper.version
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) { val ok = Wallpaper.import(ctx, uri); if (ok) S.put("wp_places", "home,search,library,player,party,artist"); android.widget.Toast.makeText(ctx, if (ok) "Wallpaper set on Home" else "Could not use that photo.", android.widget.Toast.LENGTH_SHORT).show() }
    }
    SNav("Custom background", if (Wallpaper.has(ctx)) "Your photo, stored only on this phone. Tap to change." else "Pick any photo from your gallery. It stays on this phone.") { pick.launch("image/*") }
    if (v >= 0 && Wallpaper.has(ctx)) {
        val on = Wallpaper.places(v)
        listOf("home" to "Home", "library" to "Your Library", "search" to "Search", "party" to "Party room", "player" to "Player", "artist" to "Artist page").forEach { (k, l) ->
            SNav("Show on $l", if (k in on) "On. Tap to turn off." else "Off. Tap to turn on.") { Wallpaper.toggle(k) }
        }
        SSlider("Blur: " + (Wallpaper.blur(v) * 100).toInt() + "%", Wallpaper.blur(v)) { Wallpaper.setBlur(it) }
        SNav("Reset background", "Remove your photo and go back to the theme background") { Wallpaper.clear(ctx) }
    }
}


/** Leonida Sunset: each screen gets its own sunset mood from plain gradients (cheap to draw on a slow phone). Own colours only. */
@Composable
fun LeonidaBg(place: String) {
    val stops: List<Pair<Float, Color>> = when (place) {
        "search" -> listOf(0f to Color(0xFF0F2B3D), .45f to Color(0xFF2B1650), 1f to Color(0xFF1A0B2E))
        "library" -> listOf(0f to Color(0xFF3A0F4D), .5f to Color(0xFF7A1C5E), 1f to Color(0xFF1A0B2E))
        "player" -> listOf(0f to Color(0xFF2B1650), .5f to Color(0xFFB8265F), 1f to Color(0xFFFF8A3D))
        "party" -> listOf(0f to Color(0xFF0E3B46), .5f to Color(0xFF8A1E6B), 1f to Color(0xFFFF4F8B))
        else -> listOf(0f to Color(0xFF1A0B2E), .55f to Color(0xFF5A1A5E), 1f to Color(0xFFFF6A5C))
    }
    if (place != "party") {
        androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(R.drawable.wavy_leonida_bg), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(Color(0x66000000)))
        return
    }
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(*stops.toTypedArray())))
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.radialGradient(listOf(Color(0x3300E5D0), Color.Transparent), center = androidx.compose.ui.geometry.Offset(0f, 0f), radius = 900f)))
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(Color(0x66000000)))
}


/** Home extras, both off by default so Home looks as it always did. Read by the Home list, written by the Display page. */
object HomeFlags {
    val hero by lazy { mutableStateOf(S.b("home_hero_on", false)) }
    val grid by lazy { mutableStateOf(S.b("home_grid_on", false)) }
}
