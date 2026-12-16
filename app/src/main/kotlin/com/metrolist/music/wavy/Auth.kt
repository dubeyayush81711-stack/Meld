// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import androidx.compose.ui.draw.shadow
import android.content.Intent
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items as lazyItems
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.widget.Toast
import coil3.compose.AsyncImage
import com.wavy.music.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

@Composable
fun SplashScreen() {
    // Ayush's entry look: the rounded-square W icon with its soft glow on dark, static, nothing else
    Box(Modifier.fillMaxSize().background(W.Bg), contentAlignment = Alignment.Center) {
        Box(Modifier.size(260.dp).alpha(0.5f).background(Brush.radialGradient(listOf(Color(0x66FF2D78), Color.Transparent)), CircleShape))
        Image(painterResource(R.mipmap.ic_launcher_static), null, Modifier.size(112.dp).clip(RoundedCornerShape(28.dp)))
    }
}

/** After Get Started: the Wavy logo tile fades and scales in on black with a prismatic rim of light turning round it, then hands over to the login page. */
@Composable
fun HpLogoReveal(onDone: () -> Unit) {
    val done by rememberUpdatedState(onDone)
    val sc = remember { Animatable(0.72f) }; val al = remember { Animatable(0f) }; val out = remember { Animatable(1f) }
    val inf = rememberInfiniteTransition(label = "logoRim")
    val ang by inf.animateFloat(0f, 360f, infiniteRepeatable(tween(2400, easing = LinearEasing)), label = "logoAng")
    LaunchedEffect(Unit) {
        launch { al.animateTo(1f, tween(420, easing = HpEase)) }
        launch { sc.animateTo(1f, spring(dampingRatio = 0.62f, stiffness = 220f)) }
        delay(1250)
        launch { sc.animateTo(0.94f, tween(380, easing = HpEase)) }
        out.animateTo(0f, tween(380, easing = HpEase))
        done()
    }
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        Box(Modifier.graphicsLayer { scaleX = sc.value; scaleY = sc.value; alpha = al.value * out.value }
            .size(150.dp).drawWithContent {
                val r = 36.dp.toPx(); val w = 5.dp.toPx()
                val brush = object : androidx.compose.ui.graphics.ShaderBrush() {
                    override fun createShader(size: androidx.compose.ui.geometry.Size): android.graphics.Shader {
                        val sh = android.graphics.SweepGradient(size.width / 2f, size.height / 2f,
                            intArrayOf(0xFF6FA8FF.toInt(), 0xFFFF2D78.toInt(), 0xFFFFD27A.toInt(), 0xFF7DF0D2.toInt(), 0xFF6FA8FF.toInt()), null)
                        sh.setLocalMatrix(android.graphics.Matrix().apply { setRotate(ang, size.width / 2f, size.height / 2f) })
                        return sh
                    }
                }
                drawRoundRect(brush, alpha = 0.35f, cornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r), style = androidx.compose.ui.graphics.drawscope.Stroke(w * 3.2f))
                drawContent()
                drawRoundRect(brush, cornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r), style = androidx.compose.ui.graphics.drawscope.Stroke(w))
            }.padding(5.dp).clip(RoundedCornerShape(32.dp)).background(Color(0xFF0B0B0D)), contentAlignment = Alignment.Center) {
            Image(painterResource(R.mipmap.ic_launcher_static), null, Modifier.size(120.dp).clip(RoundedCornerShape(28.dp)))
        }
    }
}

@Composable
fun WelcomeScreen(onStart: () -> Unit) { WelcomeUi(onStart) }

@Composable
fun PillField(value: String, onChange: (String) -> Unit, hint: String, password: Boolean = false, keyboard: KeyboardType = KeyboardType.Text) {
    var show by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().height(58.dp).border(1.dp, Color(0x66FFFFFF), RoundedCornerShape(50)).padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text(hint, style = ts(15, FontWeight.Medium, Color(0xCCFFFFFF)))
            BasicTextField(value, onChange, singleLine = true, textStyle = ts(15, FontWeight.Medium), cursorBrush = SolidColor(W.Pink),
                keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else keyboard),
                visualTransformation = if (password && !show) PasswordVisualTransformation() else VisualTransformation.None, modifier = Modifier.fillMaxWidth())
        }
        if (password) Icon(painterResource(if (show) R.drawable.visibility_off else R.drawable.visibility), null, Modifier.size(22.dp).clickable { show = !show }, tint = Color(0xB3FFFFFF))
    }
}

@Composable
fun LoginScreen(onDone: (needsPicker: Boolean) -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    val done by rememberUpdatedState(onDone)
    var busy by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf<Pair<Int, String>?>(null) }
    fun say(m: String) { toast = Pair((toast?.first ?: 0) + 1, m) }
    var signupMode by remember { mutableStateOf(false) }; var prefill by remember { mutableStateOf("") }
    fun login(email: String, pw: String) {
        Api.setRemember(true); busy = true
        scope.launch {
            try {
                val exists = try { Api.emailExists(email) } catch (e: Exception) { true }
                if (!exists) { busy = false; prefill = email; signupMode = true; say("No account for this email yet. Create one to get in."); return@launch }
                Api.signIn(email, pw)
                busy = false; done(!onboardingDone())
            } catch (e: ApiError) { busy = false; say(if (e.code in 400..403) "Wrong password. Try again or tap Forgot password." else humanErr(e)) } catch (e: Exception) { busy = false; say("Something went wrong. Check your connection.") }
        }
    }
    fun create(email: String, name: String, pw: String) {
        Api.setRemember(true); busy = true
        scope.launch {
            try {
                val exists = try { Api.emailExists(email) } catch (e: Exception) { false }
                if (exists) { busy = false; prefill = email; signupMode = false; say("This email already has an account. Sign in instead."); return@launch }
                Api.signUp(email, pw, name)
                busy = false; done(!onboardingDone())
            } catch (e: ApiError) { busy = false; say(humanErr(e)) } catch (e: Exception) { busy = false; say("Something went wrong. Check your connection.") }
        }
    }
    val gr by GoogleAuth.result
    LaunchedEffect(gr) {
        val r = gr ?: return@LaunchedEffect
        GoogleAuth.result.value = null
        if (r.third != null) { say(r.third!!); return@LaunchedEffect }
        busy = true
        // own coroutine: clearing result above restarts this effect, which used to cancel the sign-in half way and show the error toast
        scope.launch {
            try { Api.setRemember(true); Api.oauthSession(r.first, r.second); busy = false; done(!onboardingDone()) }
            catch (e: ApiError) { busy = false; say(humanErr(e)) } catch (e: Exception) { busy = false; say("Sign-in failed. Check your connection.") }
        }
    }
    LoginUi(busy, toast, signupMode, prefill, { e, p, _ -> login(e, p) }, { e, n, p -> create(e, n, p) },
        { try { ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(Api.googleUrl()))) } catch (e: Exception) { say("No browser found to open sign-in.") } },
        { e -> if (e.isBlank()) say("Enter your email first") else scope.launch {
            try { Api.recover(e); say("If this email has an account, a reset link was sent.") } catch (x: ApiError) { say(humanErr(x)) } catch (x: Exception) { say("Something went wrong. Check your connection.") } } },
        { toSignup, e -> prefill = e; signupMode = toSignup },
        onGuest = {
            if (!busy) {
                busy = true
                scope.launch {
                    try { hpStartLocalGuest(Taste()) } catch (e: Exception) { } finally { busy = false; done(!onboardingDone()) }
                }
            }
        })
}

/** Artists behind a language's top songs: the song rows carry artist names, which are matched to the artist catalog. */
suspend fun langArtists(code: String): List<ArtistItem> {
    val tr = Api.rpc("language_top", JSONObject().put("p_lang", code).put("p_limit", 100).put("p_offset", 0)) as? JSONArray ?: return emptyList()
    val count = LinkedHashMap<String, Int>(); val orig = HashMap<String, String>()
    for (i in 0 until tr.length()) {
        val raw = tr.getJSONObject(i).optString("artist")
        raw.split(",", "&", " feat. ", " ft. ", " x ").map { it.trim().replace(Regex("\\s+"), " ") }.filter { it.length > 1 }.distinct().forEach { n ->
            val k = n.lowercase(); count[k] = (count[k] ?: 0) + 1; orig.putIfAbsent(k, n) }
    }
    // International = the international chart minus every artist who also appears in the Hindi, Punjabi or South chart (backend chart data, so Indian artists stay out)
    if (code == "international") {
        val indian = HashSet<String>()
        for (c in listOf("hindi", "punjabi", "south")) try {
            val a = Api.rpc("language_top", JSONObject().put("p_lang", c).put("p_limit", 100).put("p_offset", 0)) as? JSONArray ?: continue
            for (i in 0 until a.length()) a.getJSONObject(i).optString("artist").split(",", "&", " feat. ", " ft. ", " x ").forEach { indian.add(it.trim().replace(Regex("\\s+"), " ").lowercase()) }
        } catch (e: Exception) { }
        count.keys.removeAll(indian)
    }
    val names = count.entries.sortedByDescending { it.value }.take(120).map { orig[it.key]!! }
    if (names.isEmpty()) return emptyList()
    val inList = names.joinToString(",") { "\"" + it.replace("\"", "") + "\"" }
    val rows = Api.get("artists?name=in.(" + java.net.URLEncoder.encode(inList, "UTF-8") + ")&select=id,name,thumbnail_url&limit=200") as? JSONArray ?: return emptyList()
    val found = (0 until rows.length()).map { rows.getJSONObject(it) }.associateBy { it.optString("name").lowercase() }
    return names.mapNotNull { n -> found[n.lowercase()]?.let { ArtistItem(it.optString("id"), it.optString("name"), if (it.isNull("thumbnail_url")) null else it.optString("thumbnail_url")) } }
}

/** Artist names from Apple's public top-songs chart for a country (free, no key). Features and collaborations are split so each artist counts once. */
fun countryChartArtists(cc: String): List<String> {
    val c = okhttp3.OkHttpClient.Builder().callTimeout(12, java.util.concurrent.TimeUnit.SECONDS).build()
    val body = c.newCall(okhttp3.Request.Builder().url("https://itunes.apple.com/$cc/rss/topsongs/limit=100/json").build()).execute().use { if (it.isSuccessful) it.body?.string() else null } ?: return emptyList()
    val e = JSONObject(body).optJSONObject("feed")?.optJSONArray("entry") ?: return emptyList()
    val count = LinkedHashMap<String, Int>()
    for (i in 0 until e.length()) {
        val raw = e.getJSONObject(i).optJSONObject("im:artist")?.optString("label") ?: continue
        raw.split(",", "&", " feat. ", " ft. ", " x ", " and ").map { it.trim() }.filter { it.length > 1 }.forEach { count[it] = (count[it] ?: 0) + 1 }
    }
    return count.entries.sortedByDescending { it.value }.map { it.key }
}

@Composable
fun ArtistPicker(taste: Taste?, onDone: () -> Unit) {
    var chip by remember { mutableStateOf<String?>(null) }
    // a guest has not chosen languages yet: fall back to the languages the app is already set to, then to India's
    // own catalogue, so a Hindi or Punjabi listener never opens the picker onto a wall of Western artists
    val codes = remember {
        taste?.codes().orEmpty().ifEmpty {
            val picked = try { LangPick.current().toList() } catch (e: Exception) { emptyList() }
            val cc = S.s("country", "").lowercase()
            if (picked.isNotEmpty()) picked else if (cc.isEmpty() || cc == "in") listOf("hindi", "punjabi") else emptyList()
        }
    }
    val scope = rememberCoroutineScope()
    var q by remember { mutableStateOf("") }
    var limit by remember { mutableIntStateOf(30) }
    var intlLimit by remember { mutableIntStateOf(30) }
    var artists by remember { mutableStateOf<List<ArtistItem>>(emptyList()) }
    val picked = remember { mutableStateListOf<String>() }
    val webFound = remember { HashMap<String, ArtistItem>() }
    var countryList by remember { mutableStateOf<List<ArtistItem>>(emptyList()) }
    LaunchedEffect(Unit) {
        // famous artists of the user's own country: Apple's public country charts give the names, the music search gives the artist pages
        val cc = S.s("country", "").lowercase()
        if (cc.length == 2 && cc != "in") try {
            val names = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { countryChartArtists(cc) }
            val out = ArrayList<ArtistItem>()
            for (n in names.take(24)) {
                val a = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { try { com.metrolist.innertube.YouTube.search(n, com.metrolist.innertube.YouTube.SearchFilter.FILTER_ARTIST).getOrNull()?.items.orEmpty().filterIsInstance<com.metrolist.innertube.models.ArtistItem>().firstOrNull { it.id.startsWith("UC") && it.title.lowercase().contains(n.lowercase().take(6)) } } catch (e: Exception) { null } } ?: continue
                val ai = ArtistItem(a.id, a.title, a.thumbnail); webFound[ai.id] = ai; out.add(ai)
                if (out.size % 4 == 0) countryList = out.toList()
            }
            countryList = out.toList()
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { }
    }
    var busy by remember { mutableStateOf(false) }; var err by remember { mutableStateOf<String?>(null) }
    val byLang = remember { mutableStateMapOf<String, List<ArtistItem>>() }
    LaunchedEffect(codes) {
        for (c in codes) { if (byLang[c] == null) byLang[c] = try { langArtists(c) } catch (e: Exception) { emptyList() } }
    }
    LaunchedEffect(q, limit) {
        if (q.isNotEmpty()) delay(300)
        try {
            val cat = (Api.rpc("search_artists", JSONObject().put("p_q", q).put("p_limit", if (q.isEmpty()) limit else 60)) as? JSONArray).artistItems()
            // worldwide: when the catalog has few matches, add artists straight from the music search so any artist can be found
            val web = if (q.trim().length >= 2 && cat.size < 12) try { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.metrolist.innertube.YouTube.search(q.trim(), com.metrolist.innertube.YouTube.SearchFilter.FILTER_ARTIST).getOrNull()?.items.orEmpty().filterIsInstance<com.metrolist.innertube.models.ArtistItem>().filter { it.id.startsWith("UC") }.map { ArtistItem(it.id, it.title, it.thumbnail) }.also { l -> l.forEach { webFound[it.id] = it } } } } catch (e: Exception) { emptyList() } else emptyList()
            artists = (cat + web).distinctBy { it.id }
            err = null
        } catch (e: ApiError) { err = humanErr(e) } catch (e: Exception) { err = "Could not load artists. Check your connection." }
    }
    val langMode = q.isEmpty() && codes.isNotEmpty()
    val baseArtists: List<ArtistItem> = if (!langMode) artists else {
        val src = if (chip != null) byLang[chip!!].orEmpty() else {
            val ls = codes.map { byLang[it].orEmpty() }; val out = ArrayList<ArtistItem>()
            for (i in 0 until (ls.maxOfOrNull { it.size } ?: 0)) ls.forEach { l -> l.getOrNull(i)?.let { out.add(it) } }
            out
        }
        src.distinctBy { it.id }.ifEmpty { if (codes.any { byLang[it] == null }) emptyList() else artists }.let { l -> if (chip == "international") l.take(intlLimit) else l }
    }
    val shownArtists: List<ArtistItem> = if (q.isEmpty() && countryList.isNotEmpty()) (countryList + baseArtists).distinctBy { it.id } else baseArtists
    val names = remember { mutableStateMapOf<String, String>() }
    val tablet = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= Breakpoints.MEDIUM
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        HpOnbBgLight()
        Column(Modifier.fillMaxHeight().widthIn(max = 1000.dp).fillMaxWidth().statusBarsPadding().navigationBarsPadding()) {
            HpPageIn {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Choose Your Favorite Artists", Modifier.padding(start = 24.dp, top = 36.dp, end = 24.dp), style = ts(30, FontWeight.Bold, Color(0xFF2E2830)).copy(lineHeight = 36.sp), textAlign = TextAlign.Center)
                    Text("Optional. Pick a few artists you love, or skip. We tune the music around them.", Modifier.padding(start = 28.dp, top = 8.dp, end = 28.dp), style = ts(14, color = Color(0xFF7A6E76)), textAlign = TextAlign.Center)
                }
            }
            Row(Modifier.padding(22.dp, 20.dp, 22.dp, 12.dp).fillMaxWidth().height(52.dp).clip(RoundedCornerShape(50)).background(Color(0x47FFFFFF)).border(1.dp, Color(0x80FFFFFF), RoundedCornerShape(50)).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.wi_search), null, Modifier.size(20.dp), tint = Color(0xFF1B2136))
                Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f)) {
                    if (q.isEmpty()) Text("Search artists", style = ts(16, FontWeight.Medium, Color(0xCC1B2136)))
                    BasicTextField(q, { q = it }, singleLine = true, textStyle = ts(16, FontWeight.Medium, Color(0xFF111522)), cursorBrush = SolidColor(Color(0xFF111522)), modifier = Modifier.fillMaxWidth())
                }
            }
            androidx.compose.animation.AnimatedVisibility(picked.isNotEmpty(), enter = androidx.compose.animation.fadeIn(hpTween(220)) + androidx.compose.animation.expandVertically(hpTween(260)), exit = androidx.compose.animation.fadeOut(hpTween(160)) + androidx.compose.animation.shrinkVertically(hpTween(200))) {
                LazyRow(contentPadding = PaddingValues(horizontal = 22.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 10.dp)) {
                    lazyItems(picked.toList(), key = { it }) { id ->
                        Row(Modifier.clip(RoundedCornerShape(50)).background(Color(0x33FFFFFF)).border(1.dp, Color(0x55FFFFFF), RoundedCornerShape(50)).clickable { picked.remove(id) }.padding(start = 14.dp, end = 10.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(names[id] ?: "", style = ts(13, FontWeight.Medium, Color(0xFF2E2830))); Icon(painterResource(R.drawable.wi_close), null, Modifier.padding(start = 6.dp).size(14.dp), tint = Color(0xFF7A6E76))
                        }
                    }
                }
            }
            Box(Modifier.weight(1f)) {
                LazyVerticalGrid(if (tablet) GridCells.Adaptive(120.dp) else GridCells.Fixed(3), contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 110.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.fillMaxSize()) {
                    itemsIndexed(shownArtists, key = { _, it -> it.id }) { idx, a ->
                        val on = a.id in picked
                        val sc by animateFloatAsState(if (on) 0.94f else 1f, spring(0.55f, 380f), label = "sc")
                        Column(Modifier.hpRise(idx).clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) { if (on) picked.remove(a.id) else { picked.add(a.id); names[a.id] = a.name } }, horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.size(92.dp).graphicsLayer { scaleX = sc; scaleY = sc }, contentAlignment = Alignment.Center) {
                                Box(Modifier.fillMaxSize().shadow(6.dp, CircleShape, clip = false, ambientColor = Color(0x33000000), spotColor = Color(0x33000000)).clip(CircleShape).background(Brush.linearGradient(listOf(Color(0x33FFFFFF), Color(0x0DFFFFFF)))).border(if (on) 3.dp else 2.dp, if (on) Color.White else Color(0x80FFFFFF), CircleShape)) {
                                    if (a.thumb != null) AsyncImage(a.thumb, a.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Box(Modifier.fillMaxSize().hpShimmer())
                                }
                                androidx.compose.animation.AnimatedVisibility(on, Modifier.align(Alignment.BottomEnd), enter = androidx.compose.animation.scaleIn(hpTween(200)) + androidx.compose.animation.fadeIn(hpTween(160)), exit = androidx.compose.animation.scaleOut(hpTween(140)) + androidx.compose.animation.fadeOut(hpTween(120))) {
                                    Box(Modifier.size(26.dp).clip(CircleShape).background(Color(0xFF111522)).border(1.5.dp, Color.White, CircleShape), contentAlignment = Alignment.Center) { Icon(painterResource(R.drawable.wi_check), null, Modifier.size(15.dp), tint = Color.White) }
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(a.name, style = ts(13, FontWeight.SemiBold, Color(0xFF2E2830)), textAlign = TextAlign.Center, maxLines = 2)
                        }
                    }
                    if (!langMode && q.isEmpty() && artists.size >= limit) item {
                        Box(Modifier.size(92.dp).clip(CircleShape).background(Color(0x33FFFFFF)).border(1.5.dp, Color(0x80FFFFFF), CircleShape).clickable { limit += 30 }, contentAlignment = Alignment.Center) {
                            Text("More", style = ts(15, FontWeight.SemiBold, Color(0xFF2E2830)), textAlign = TextAlign.Center) }
                    }
                }
                if (err != null) Text(err!!, Modifier.align(Alignment.TopCenter).padding(horizontal = 22.dp), style = ts(13, color = W.Violet))
                val ready = true   // optional: picking nobody is a valid answer, the room still gets a full set
                Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(0f to Color.Transparent, 0.45f to Color(0xFF140A10), 1f to Color(0xFF0B0B0D))).padding(start = 22.dp, end = 22.dp, top = 30.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (picked.isEmpty()) "Optional \u00b7 pick a few or skip" else "${picked.size} selected", style = ts(14, FontWeight.SemiBold, Color(0xFF2E2830)))
                    Spacer(Modifier.weight(1f))
                    HpGlassButton(if (busy) "Please wait" else if (picked.isEmpty()) "Skip" else "Continue", ready && !busy, {
                        busy = true; err = null
                        scope.launch {
                            try {
                                val ids = JSONArray(); picked.forEach { ids.put(it) }
                                taste?.let { try { it.save() } catch (e: Exception) { } }
                                // skipping is a real answer: nothing is sent, nothing is invented
                                if (picked.isNotEmpty()) run { val ex = JSONArray(); picked.forEach { id -> webFound[id]?.let { ex.put(JSONObject().put("id", it.id).put("name", it.name).put("thumb", it.thumb ?: "")) } }; if (ex.length() > 0) Api.rpc("save_artists_ext", JSONObject().put("p_ids", ids).put("p_items", ex)) else Api.rpc("save_artists", JSONObject().put("p_ids", ids)) }
                                onDone()
                            } catch (e: ApiError) { err = humanErr(e); busy = false }
                        }
                    })
                }
            }
        }
    }
}

object GoogleAuth { val result = androidx.compose.runtime.mutableStateOf<Triple<String, String, String?>?>(null) }
