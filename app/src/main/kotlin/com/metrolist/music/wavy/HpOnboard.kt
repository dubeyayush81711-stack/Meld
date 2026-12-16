// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.

package com.wavy.music.wavy

import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.zIndex
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wavy.music.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

/* ---------- welcome: black stage, a ring of tilted cards turning slowly, chip, headline, glass Get Started ---------- */

private val HP_CARD_HUES = listOf(0xFFE5541F, 0xFF1E5BD6, 0xFF9B2D8E, 0xFFD9951C, 0xFF14A86B, 0xFFD92B2B, 0xFF5CC3D1, 0xFF7A5CFF, 0xFFFF2D78, 0xFF2D8CFF)

@Composable
fun HpWelcome(onStart: () -> Unit) {
    var playing by remember { mutableStateOf(true) }
    val angle = remember { mutableFloatStateOf(0f) }
    val n = HP_CARD_HUES.size; val step = 360f / n
    LaunchedEffect(playing) {
        if (!playing || Reduce.on) return@LaunchedEffect
        var last = 0L
        while (true) { androidx.compose.runtime.withFrameNanos { t -> if (last != 0L) angle.floatValue = (angle.floatValue + (t - last) / 1e9f * 7.5f) % 360f; last = t } }
    }
    val order by remember { derivedStateOf { val a = (angle.floatValue / 4f).toInt() * 4f; (0 until n).sortedBy { Math.cos(Math.toRadians((a + it * step).toDouble())) } } }
    val cfg = LocalConfiguration.current
    val wide = cfg.screenWidthDp >= Breakpoints.MEDIUM
    val land = cfg.screenWidthDp > cfg.screenHeightDp
    Box(Modifier.fillMaxSize().background(Color(0xFF050505))) {
        var covers by remember { mutableStateOf<List<String>>(emptyList()) }
        LaunchedEffect(Unit) { covers = hpWelcomeCovers() }
        Box(Modifier.fillMaxSize().drawBehind { drawRect(Brush.radialGradient(0f to Color(0x1CFFFFFF), 0.18f to Color(0x09FFFFFF), 0.44f to Color.Transparent, center = androidx.compose.ui.geometry.Offset(size.width * 0.5f, size.height * 0.53f), radius = size.width * 1.1f)) })
        HpAlbumStream(covers, playing, Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().drawBehind { drawRect(Brush.radialGradient(0f to Color(0x99050505), 0.26f to Color(0x66050505), 0.52f to Color.Transparent, center = androidx.compose.ui.geometry.Offset(size.width * 0.5f, size.height * 0.52f), radius = size.width * 0.95f)) })
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color(0x8C000000), 0.18f to Color.Transparent, 0.82f to Color.Transparent, 1f to Color(0x8C000000))))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x75000000), 0.25f to Color.Transparent, 0.65f to Color.Transparent, 1f to Color(0xB8000000))))
        Column(Modifier.align(Alignment.Center).offset(y = cfg.screenHeightDp.dp * 0.02f).fillMaxWidth().padding(horizontal = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            HpPageIn(delayMs = 60) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (wide && !land) "Feel every song that moves you." else "Feel every song\nthat moves you.", style = ts(if (land) 32 else if (wide) 44 else 38, FontWeight.ExtraBold).copy(lineHeight = if (land) 36.sp else if (wide) 58.sp else 40.sp, letterSpacing = (-1).sp), textAlign = TextAlign.Center)
                    Spacer(Modifier.height(22.dp))
                    HpGlassButton("Get Started", true, onStart)
                }
            }
        }
    }
}

/** dark glass pill used on the welcome page: top-lit gradient, hairline border, slow sheen */
@Composable
fun HpGlassButton(label: String, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, pulse: Boolean = false) {
    val pi = remember { MutableInteractionSource() }; val pr by pi.collectIsPressedAsState()
    val shape = RoundedCornerShape(50)
    val rip = remember { androidx.compose.animation.core.Animatable(1f) }
    val scope = rememberCoroutineScope()
    Box(modifier.hpPress(pr && enabled).alpha(if (enabled) 1f else 0.38f).widthIn(min = 162.dp).height(48.dp)
        .shadow(14.dp, shape, ambientColor = Color(0x33000000), spotColor = Color(0x66000000)).clip(shape)
        .background(Brush.verticalGradient(listOf(Color(0xFF191919), Color(0xFF050505)))).hpRim()
        .hpSheen()
        .drawWithContent {
            drawContent()
            val v = rip.value
            if (v < 1f) drawCircle(Color.White.copy(alpha = 0.6f * (1f - v)), size.height / 2f * (4f * v), center)
        }
        .clickable(pi, null, enabled = enabled) { scope.launch { rip.snapTo(0f); rip.animateTo(1f, androidx.compose.animation.core.tween(600, easing = HpEase)) }; onClick() }.padding(horizontal = 36.dp), contentAlignment = Alignment.Center) {
        if (pulse && enabled && !Reduce.on) HpPulseLabel(label) else Text(label, style = ts(if (pulse) 17 else 14, FontWeight.SemiBold, Color(0xFFD4D4D8)).copy(letterSpacing = 0.3.sp))
    }
}

/** every letter breathes between .48 and 1 opacity, 2 s, each 80 ms after the one before (the Continue button on the reference) */
@Composable
fun HpPulseLabel(text: String) {
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "pl")
    Row(Modifier.clearAndSetSemantics { contentDescription = text }) {
        text.forEachIndexed { i, ch ->
            val a by t.animateFloat(0.48f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1000, easing = HpEaseInOut), androidx.compose.animation.core.RepeatMode.Reverse, androidx.compose.animation.core.StartOffset(i * 80)), label = "l$i")
            Text(ch.toString(), Modifier.graphicsLayer { alpha = a }, style = ts(17, FontWeight.SemiBold, Color(0xFFF0F0F2)).copy(letterSpacing = 0.3.sp, shadow = androidx.compose.ui.graphics.Shadow(Color(0x59FFFFFF), androidx.compose.ui.geometry.Offset.Zero, 6f)))
        }
    }
}

/* ---------- name + country (this replaces the e-mail and password login; a guest account is made behind it) ---------- */

class HpCountry(val code: String, val name: String) { val flag: String get() = code.uppercase().map { String(Character.toChars(0x1F1E6 + (it - 'A'))) }.joinToString("") }

private val HP_POPULAR = listOf("IN", "US", "GB", "CA", "AU", "KR", "JP", "BR", "MX", "DE", "FR")
private val HP_ALL: List<HpCountry> by lazy {
    val l = java.util.Locale.ENGLISH
    java.util.Locale.getISOCountries().map { HpCountry(it, java.util.Locale("", it).getDisplayCountry(l)) }.filter { it.name.isNotBlank() }.sortedBy { it.name }
}
fun hpDefaultLangs(cc: String): List<String> = if (cc == "IN") listOf("Hindi", "Punjabi", "International") else listOf("International")

/**
 * Starts a guest. The quiet account is made when the phone can reach the server, because then his guest history can
 * follow him if he signs in later. When it cannot, the same guest starts anyway and everything stays on the phone:
 * a guest must never be blocked by a login or by the network (Ayush, Dec 14).
 */
suspend fun hpCreateGuest(name: String, cc: String, taste: Taste) {
    val r = java.security.SecureRandom()
    fun rnd(n: Int) = (1..n).map { "abcdefghjkmnpqrstuvwxyz23456789"[r.nextInt(31)] }.joinToString("")
    val email = "guest-" + rnd(12) + "@guest.wavy.app"; val pw = rnd(28)
    S.put("guest_mode", true)
    S.put("country", cc); S.put("guest_name", name)
    var online = true
    try {
        Api.setRemember(true)
        Api.signUp(email, pw)
        S.put("guest_cred", TokenVault.enc("$email|$pw"))
    } catch (e: Exception) {
        online = false
    }
    S.put("guest_offline", !online)
    if (online) { try { Api.rpc("set_profile", JSONObject().put("p_name", name)) } catch (_: Exception) { } }
    // no default languages for a guest account either: he picks them, and only those count (Ayush, 14 Dec)
    taste.dob = ""; taste.langs.clear()
    try { taste.save() } catch (_: Exception) { }
}

/** True while the person is using Wavy without an account of their own. */
fun guestMode(): Boolean = S.b("guest_mode", false)

/**
 * Guest entry from the first screen: no name, no country, nothing typed, straight into the app. It still makes the
 * quiet account when the phone can reach the server, because that is what gives search and the catalogue a session;
 * when it cannot, the guest starts anyway and everything that works offline keeps working.
 */
suspend fun hpStartLocalGuest(taste: Taste) {
    S.put("guest_mode", true)
    if (S.s("country").isBlank()) S.put("country", "IN")
    if (Api.uid.isEmpty()) {
        try { hpCreateGuest("Guest", S.s("country", "IN"), taste) } catch (e: Exception) { S.put("guest_offline", true) }
    }
}

@Composable
fun HpNameScreen(taste: Taste, onDone: () -> Unit, onHaveAccount: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var cc by remember { mutableStateOf<HpCountry?>(null) }
    var sheet by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var welcomed by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val ready = name.trim().length >= 2 && cc != null && !busy
    Box(Modifier.fillMaxSize()) {
        HpOnbBg()
        androidx.compose.animation.AnimatedVisibility(welcomed, Modifier.fillMaxSize().zIndex(5f), enter = androidx.compose.animation.fadeIn(hpTween(500)), exit = androidx.compose.animation.fadeOut(hpTween(200))) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFFFFD3E3), Color(0xFFD9457F), Color(0xFF3A0B2B)))), contentAlignment = Alignment.Center) {
                HpMist()
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Welcome,", style = ts(22, FontWeight.Medium, Color(0xE6FFFFFF)))
                    Text(name.trim().uppercase(), style = ts(34, FontWeight.ExtraBold).copy(letterSpacing = 3.sp))
                }
            }
        }
        Column(Modifier.align(Alignment.Center).widthIn(max = 520.dp).fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding().padding(horizontal = 18.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            HpPageIn {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Enter Your Name", style = ts(30, FontWeight.Bold).copy(shadow = androidx.compose.ui.graphics.Shadow(Color(0x66000000), androidx.compose.ui.geometry.Offset(0f, 2f), 8f)))
                    Spacer(Modifier.height(10.dp))
                    Text("What should we call you, and where are you tuning in from?", style = ts(14, color = Color(0xE6FFFFFF)), textAlign = TextAlign.Center)
                    Spacer(Modifier.height(26.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f).height(54.dp).clip(RoundedCornerShape(50)).background(Color(0x40FFFFFF)).border(1.2.dp, Color(0x99FFFFFF), RoundedCornerShape(50)).padding(horizontal = 20.dp), contentAlignment = Alignment.CenterStart) {
                            if (name.isEmpty()) Text("Your name", style = ts(16, FontWeight.Medium, Color(0xCC2B3350)))
                            BasicTextField(name, { if (it.length <= 24) name = it }, singleLine = true, textStyle = ts(16, FontWeight.Medium, Color(0xFF111522)), cursorBrush = SolidColor(Color(0xFF111522)), modifier = Modifier.fillMaxWidth())
                        }
                        Row(Modifier.height(54.dp).clip(RoundedCornerShape(50)).background(Color(0x40FFFFFF)).border(1.2.dp, Color(0x99FFFFFF), RoundedCornerShape(50)).clickable { sheet = true }.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(cc?.flag ?: "\uD83C\uDF10", style = ts(18))
                            Text(cc?.code ?: "Country", Modifier.padding(start = 8.dp), style = ts(14, FontWeight.SemiBold, Color(0xFF111522)))
                            Icon(painterResource(R.drawable.expand_more), null, Modifier.padding(start = 4.dp).size(18.dp), tint = Color(0xFF111522))
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    HpGlassButton(if (busy) "Please wait" else "Continue", ready, pulse = true, onClick = {
                        val c = cc ?: return@HpGlassButton
                        busy = true; err = null
                        scope.launch { try { hpCreateGuest(name.trim(), c.code, taste); welcomed = true; kotlinx.coroutines.delay(1700); onDone() } catch (e: ApiError) { err = humanErr(e); busy = false } catch (e: Exception) { err = "Could not start. Check your connection."; busy = false } }
                    }, modifier = Modifier.fillMaxWidth())
                    if (err != null) Text(err!!, Modifier.padding(top = 12.dp), style = ts(13, color = Color(0xFFFFD0DA)), textAlign = TextAlign.Center)
                    Text("I already have an account", Modifier.padding(top = 22.dp).clickable(onClick = onHaveAccount).padding(8.dp), style = ts(13, FontWeight.Medium, Color(0xCCFFFFFF)))
                    // Ayush, Dec 14: "continue as a guest ka option do jisme login na karna pade". No account, no server,
                    // nothing blocked: the guest keeps his history, likes and sets on this phone.
                    Text("Continue as guest", Modifier.padding(top = 10.dp).clickable {
                        if (busy) return@clickable
                        busy = true
                        scope.launch { try { hpStartLocalGuest(taste) } catch (e: Exception) { } finally { onDone() } }
                    }.padding(10.dp), style = ts(14, FontWeight.SemiBold, Color(0xFFFFFFFF)))
                }
            }
        }
        HpCountrySheet(sheet, { sheet = false }) { cc = it; sheet = false }
    }
}

@Composable
fun HpCountrySheet(show: Boolean, onClose: () -> Unit, onPick: (HpCountry) -> Unit) {
    var q by remember { mutableStateOf("") }
    AnimatedVisibility(show, enter = fadeIn(tween(220, easing = HpEase)), exit = fadeOut(tween(180, easing = HpEase))) {
        Box(Modifier.fillMaxSize().background(Color(0x99000000)).clickable(MutableInteractionSource(), null, onClick = onClose))
    }
    AnimatedVisibility(show, Modifier.fillMaxSize(), enter = slideInVertically(tween(320, easing = HpEase)) { it }, exit = slideOutVertically(tween(240, easing = HpEase)) { it }) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            Column(Modifier.fillMaxWidth().widthIn(max = 560.dp).fillMaxHeight(0.8f).clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).background(Color(0xFF14161E)).clickable(MutableInteractionSource(), null) { }.navigationBarsPadding()) {
                Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 10.dp).size(40.dp, 4.dp).clip(RoundedCornerShape(50)).background(Color(0x44FFFFFF)))
                Row(Modifier.padding(start = 20.dp, end = 12.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Select your country", style = ts(19, FontWeight.Bold))
                        Text("Popular artists, podcasts and trends adapt to your region", style = ts(12, color = W.Dim))
                    }
                    Icon(painterResource(R.drawable.wi_close), "Close", Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onClose).padding(10.dp), tint = Color.White)
                }
                Box(Modifier.padding(16.dp).fillMaxWidth().height(48.dp).clip(RoundedCornerShape(12.dp)).background(Color(0x14FFFFFF)).border(1.dp, Color(0x22FFFFFF), RoundedCornerShape(12.dp)).padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) {
                    if (q.isEmpty()) Text("Search country (e.g. India, USA, Japan)", style = ts(14, color = W.Dim))
                    BasicTextField(q, { q = it }, singleLine = true, textStyle = ts(15), cursorBrush = SolidColor(W.Pink), modifier = Modifier.fillMaxWidth())
                }
                val shown = remember(q) {
                    if (q.isBlank()) HP_POPULAR.mapNotNull { c -> HP_ALL.firstOrNull { it.code == c } } + HP_ALL.filter { it.code !in HP_POPULAR }
                    else HP_ALL.filter { it.name.contains(q.trim(), true) || it.code.equals(q.trim(), true) }
                }
                LazyColumn(Modifier.weight(1f)) {
                    if (q.isBlank()) item { Text("Popular Regions", Modifier.padding(horizontal = 20.dp, vertical = 6.dp), style = ts(12, FontWeight.SemiBold, W.Dim)) }
                    items(shown, key = { it.code }) { c ->
                        Row(Modifier.fillMaxWidth().clickable { onPick(c) }.padding(horizontal = 20.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(c.flag, style = ts(22)); Text(c.name, Modifier.padding(start = 14.dp).weight(1f), style = ts(15, FontWeight.Medium)); Text(c.code, style = ts(12, color = W.Dim))
                        }
                    }
                }
            }
        }
    }
}

fun hpCountryLabel(code: String): String = if (code.length == 2) java.util.Locale("", code).getDisplayCountry(java.util.Locale.ENGLISH).let { HpCountry(code, it).flag + " " + it } else code

/** the step after the artist picker: a short "Preparing your Home" screen with a ring of dots and a filling line, then Home opens */
@Composable
fun HpPreparing(onDone: () -> Unit) {
    val prog = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) { prog.animateTo(1f, androidx.compose.animation.core.tween(1900, easing = HpEaseInOut)); kotlinx.coroutines.delay(150); onDone() }
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "prep")
    val spin by t.animateFloat(0f, 360f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(4000, easing = androidx.compose.animation.core.LinearEasing)), label = "spin")
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        HpOnbBgLight()
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(90.dp).graphicsLayer { rotationZ = spin * (360f / 360f) }, contentAlignment = Alignment.Center) {
                val delays = listOf(0, 400, 800, 1200, 1600)
                for (i in 0 until 5) {
                    val ph by t.animateFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(2000, easing = HpEaseInOut), androidx.compose.animation.core.RepeatMode.Reverse, androidx.compose.animation.core.StartOffset(delays[i])), label = "d$i")
                    Box(Modifier.fillMaxSize().graphicsLayer { rotationZ = i * 72f }, contentAlignment = Alignment.TopCenter) {
                        Box(Modifier.size(14.dp).graphicsLayer { val k = 1f - 0.7f * ph; scaleX = k; scaleY = k; translationY = 32.dp.toPx() * ph; alpha = 1f - 0.8f * ph }.clip(CircleShape).background(W.Violet))
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            Text("Your Wavy", style = ts(24, FontWeight.Bold, Color(0xFF2E2830))); Text("is ready", style = ts(24, FontWeight.Bold, Color(0xFF2E2830)))
            Spacer(Modifier.height(16.dp))
            val steps = listOf("Finding your favorite artists...", "Tuning your mix...", "Almost there...")
            Text(steps[(prog.value * 2.99f).toInt().coerceIn(0, 2)], style = ts(13, color = Color(0xFF7A6E76)))
            Spacer(Modifier.height(14.dp))
            Box(Modifier.width(150.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x338A3050))) { Box(Modifier.fillMaxWidth(prog.value).fillMaxHeight().background(W.Violet)) }
        }
    }
}


/** real album art for the welcome strip from the free public music catalogue (no key); empty when offline, the strip then shows plain glass tiles */
suspend fun hpWelcomeCovers(): List<String> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
    try {
        val c = okhttp3.OkHttpClient()
        val out = LinkedHashSet<String>()
        for (t in listOf("bollywood hits", "punjabi pop", "arijit singh", "lofi hindi")) {
            val body = c.newCall(okhttp3.Request.Builder().url("https://itunes.apple.com/search?media=music&entity=album&limit=12&country=IN&term=" + java.net.URLEncoder.encode(t, "UTF-8")).build()).execute().use { if (it.isSuccessful) it.body?.string() else null } ?: continue
            val a = org.json.JSONObject(body).optJSONArray("results") ?: continue
            for (i in 0 until a.length()) { val o = a.getJSONObject(i); o.optString("artworkUrl100").takeIf { it.startsWith("http") }?.let { out.add(it.replace("100x100", "300x300") + "\u0001" + o.optString("collectionName").substringBefore(" (").substringBefore(" - ") + "\u0001" + o.optString("artistName")) } }
        }
        out.toList().take(24)
    } catch (e: Exception) { emptyList() }
}

/** the welcome strip: a row of covers drifting left forever (seamless loop), softly faded at the edges and top and bottom */
@Composable
fun HpCoverBand(covers: List<String>, run: Boolean, modifier: Modifier = Modifier) {
    val items = if (covers.isEmpty()) List(12) { null } else covers
    val off = remember { mutableFloatStateOf(0f) }
    BoxWithConstraints(modifier.graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            drawRect(Brush.horizontalGradient(0f to Color.Transparent, 0.12f to Color.Black, 0.88f to Color.Black, 1f to Color.Transparent), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
            drawRect(Brush.verticalGradient(0f to Color.Transparent, 0.18f to Color.Black, 0.82f to Color.Black, 1f to Color.Transparent), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
        }) {
        val h = maxHeight; val tile = h * 0.86f; val gap = 10.dp
        val loopPx = with(androidx.compose.ui.platform.LocalDensity.current) { (tile + gap).toPx() * items.size }
        LaunchedEffect(run, items.size) {
            if (!run) return@LaunchedEffect
            var last = 0L
            while (true) androidx.compose.runtime.withFrameNanos { t -> if (last != 0L) off.floatValue = (off.floatValue + (t - last) / 1e9f * 26f * 2.6f) % loopPx; last = t }
        }
        Box(Modifier.fillMaxSize().clipToBounds()) {
            Row(Modifier.wrapContentWidth(unbounded = true, align = Alignment.Start).align(Alignment.CenterStart).graphicsLayer { translationX = -off.floatValue }, horizontalArrangement = Arrangement.spacedBy(gap)) {
                repeat(2) { r -> items.forEachIndexed { i, u ->
                    if (u != null) Cover(u, tile, 12) else Box(Modifier.size(tile).clip(RoundedCornerShape(12.dp)).background(Color(HP_CARD_HUES[i % HP_CARD_HUES.size]).copy(alpha = 0.5f)))
                } }
            }
        }
    }
}

/** welcome album stream: two rows of cards fly out of the centre toward the screen edges, growing, turning and fading (curves and numbers measured on the reference). */
@Composable
fun HpAlbumStream(covers: List<String>, run: Boolean, modifier: Modifier = Modifier) {
    val clock = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(run) {
        if (!run) return@LaunchedEffect
        var last = 0L
        while (true) androidx.compose.runtime.withFrameNanos { t -> if (last != 0L) clock.floatValue += (t - last) / 1e9f; last = t }
    }
    val cnt = 14
    BoxWithConstraints(modifier) {
        val sw = with(androidx.compose.ui.platform.LocalDensity.current) { maxWidth.toPx() }
        val contW = sw * 1.76f
        for (row in 0..1) for (k in 0 until cnt) {
            val idx = (k * 3 + row) % (if (covers.isEmpty()) 1 else covers.size)
            val parts = covers.getOrNull(idx)?.split('\u0001'); val url = parts?.getOrNull(0); val cname = parts?.getOrNull(1) ?: ""; val cart = parts?.getOrNull(2) ?: ""
            Box(Modifier.align(Alignment.Center).width(100.dp).height(139.dp).graphicsLayer {
                val tt = clock.floatValue - (if (row == 1) 1f else 0f)
                val p = (((tt / 18f) + k / cnt.toFloat()) % 1f + 1f) % 1f
                val a = (3.2f / 25f) * Math.pow((46f / 3.2f).toDouble(), p.toDouble()).toFloat()
                val l = 44f - 54f * Math.pow((1f - p).toDouble(), 3.1).toFloat()
                val c = 6f + 22f * p
                val dir = if (row == 0) 1f else -1f
                val wpx = a * 0.30f * contW
                val scale = wpx / 100.dp.toPx()
                scaleX = scale; scaleY = scale
                translationX = dir * l / 100f * contW
                rotationY = -dir * c
                cameraDistance = 16f * density
                alpha = if (p < 0.12f) p / 0.12f else if (p > 0.88f) (1f - p) / 0.12f else 1f
                // later in the cycle is nearer the viewer: draw order follows scale through the shadow only (Compose z-order is composition order)
            }) {
                Box(Modifier.fillMaxSize().clip(RoundedCornerShape(5.dp)).border(1.dp, Color(0x38FFFFFF), RoundedCornerShape(5.dp))) {
                    if (url != null) Cover(url, 100.dp, 0, Modifier.fillMaxSize().graphicsLayer { scaleX = 1.38f; scaleY = 1.38f })
                    else Box(Modifier.fillMaxSize().background(Color(HP_CARD_HUES[(k + row) % HP_CARD_HUES.size]).copy(alpha = 0.55f)))
                }
                if (cname.isNotEmpty()) Column(Modifier.align(Alignment.TopStart).offset(y = 145.dp).requiredWidth(100.dp).graphicsLayer {
                    val tt = clock.floatValue - (if (row == 1) 1f else 0f)
                    val p = (((tt / 18f) + k / cnt.toFloat()) % 1f + 1f) % 1f
                    alpha = ((p - 0.5f) / 0.25f).coerceIn(0f, 1f)
                }) {
                    Text(cname, style = ts(8, FontWeight.SemiBold, Color(0xFFEDEDF0)), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    Text(cart, style = ts(6, FontWeight.Medium, Color(0x99FFFFFF)), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
            }
        }
    }
}


/** Country selector for the login page. Defaults to the phone's region; the choice is remembered and picks the artists shown first. */
@Composable
fun HpCountryPill(modifier: Modifier = Modifier) {
    var code by remember { mutableStateOf(S.s("country", "").ifBlank { java.util.Locale.getDefault().country.ifBlank { "IN" }.also { S.put("country", it) } }) }
    var sheet by remember { mutableStateOf(false) }
    val c = remember(code) { HpCountry(code, java.util.Locale("", code).getDisplayCountry(java.util.Locale.ENGLISH)) }
    Row(modifier.height(54.dp).clip(RoundedCornerShape(50)).glass(RoundedCornerShape(50), 0.9f).clickable { sheet = true }.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(c.flag, style = ts(18)); Text(c.name, Modifier.padding(start = 10.dp).weight(1f), style = ts(15, FontWeight.Medium), maxLines = 1)
        Icon(painterResource(R.drawable.expand_more), null, Modifier.size(20.dp), tint = Color.White)
    }
    HpCountrySheet(sheet, { sheet = false }) { code = it.code; S.put("country", it.code); sheet = false }
}

/** "Welcome, NAME" after sign-in: the Google account name, or the email prefix. Fades in on the misty backdrop, then hands on. */
@Composable
fun HpGreeting(onDone: () -> Unit) {
    val done by rememberUpdatedState(onDone)
    val name = remember { S.s("sess_name", "").ifBlank { S.s("guest_name", "") }.ifBlank { Api.email.substringBefore("@") }.trim().ifBlank { "there" } }
    val a1 = remember { androidx.compose.animation.core.Animatable(0f) }; val a2 = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) {
        launch { a1.animateTo(1f, hpTween(500)) }
        delay(350); a2.animateTo(1f, hpTween(650))
        delay(1100); done()
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        HpOnbBgLight()   // full pink with a soft white light from the top: no dot pattern behind the name
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Welcome,", Modifier.graphicsLayer { alpha = a1.value; translationY = (1f - a1.value) * 14f }, style = ts(22, FontWeight.Medium, Color(0xFF7A6E76)))
            Text(name.uppercase(), Modifier.padding(horizontal = 24.dp).graphicsLayer { alpha = a2.value; translationY = (1f - a2.value) * 18f }, style = ts(34, FontWeight.ExtraBold, Color(0xFF2E2830)).copy(letterSpacing = 3.sp), maxLines = 1, textAlign = TextAlign.Center)
        }
    }
}
