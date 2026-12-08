// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.ui.res.painterResource
import com.metrolist.music.R
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.withStyle
import org.json.JSONArray
import org.json.JSONObject

/** AI helpers. Every call can fail (limits, network, provider down); callers always keep a normal fallback. */
object Ai {
    suspend fun chat(task: String, history: List<Pair<String, String>>): String? = try {
        val msgs = JSONArray(); history.takeLast(10).forEach { msgs.put(JSONObject().put("role", it.first).put("content", it.second)) }
        val r = Api.fn("wavy-ai", JSONObject().put("task", task).put("messages", msgs))
        r?.optString("reply")?.takeIf { it.isNotBlank() }
    } catch (e: Exception) { lastErr = (e as? ApiError)?.let { "E" + it.code } ?: ("E:" + (e::class.simpleName ?: "x")); null }

    var lastErr = ""

    class Reply(val text: String, val react: String)

    /** Who is asking and what they like, from this phone only: sent with each Ultron message so the answer can be personal. */
    suspend fun context(task: String, lastUser: String): JSONObject {
        val o = JSONObject()
        o.put("style", if (S.s("ultron_style", "flirty") == "friendly") "friendly" else "flirty")
        S.s("ultron_gender", "").takeIf { it == "male" || it == "female" }?.let { o.put("gender", it) }
        val nm = S.s("profile_name_cache", "").ifBlank { try { (Api.rpc("profile_stats") as? JSONObject)?.optString("name").orEmpty().also { if (it.isNotBlank()) S.put("profile_name_cache", it) } } catch (e: Exception) { "" } }; if (nm.isNotBlank()) o.put("name", nm)
        try { Recent.load(); val top = Recent.list.flatMap { it.artist.split(",", "&").map { a -> a.trim() } }.filter { it.isNotBlank() }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(4).map { it.key }; if (top.isNotEmpty()) o.put("taste", "listens to " + top.joinToString(", ")) } catch (e: Exception) { }
        if (task == "agent" && lastUser.length in 3..80 && Regex("(?i)\\b(song|songs|gaane|gana|gaana|suggest|recommend|playlist|mood|sad|party|romantic|chill|workout|play|sunao|track)\\b").containsMatchIn(lastUser)) {
            try {
                val r = Api.rpc("search_all", JSONObject().put("p_q", lastUser).put("p_limit", 8)) as? JSONObject
                val a = r?.optJSONArray("tracks"); val cat = JSONArray()
                if (a != null) for (i in 0 until minOf(a.length(), 8)) { val t = a.getJSONObject(i); cat.put(t.optString("title") + " - " + t.optString("artist")) }
                if (cat.length() > 0) o.put("catalog", cat)
            } catch (e: Exception) { }
        }
        return o
    }

    suspend fun chatFull(task: String, history: List<Pair<String, String>>): Reply? = try {
        val msgs = JSONArray(); history.takeLast(20).forEach { msgs.put(JSONObject().put("role", it.first).put("content", it.second)) }
        val body = context(task, history.lastOrNull { it.first == "user" }?.second ?: "").put("task", task).put("messages", msgs)
        val r = Api.fn("wavy-ai", body)
        val t = r?.optString("reply")?.takeIf { it.isNotBlank() }
        if (t == null) null else Reply(t, r.optString("react"))
    } catch (e: Exception) { lastErr = (e as? ApiError)?.let { "E" + it.code } ?: ("E:" + (e::class.simpleName ?: "x")); null }

    /** Returns the ids in the order the AI prefers, or null so the caller keeps its own order. */
    suspend fun rerank(query: String, langs: List<String>, items: List<Track>): List<String>? = try {
        if (items.size < 3) null else {
            val arr = JSONArray(); items.take(40).forEach { arr.put(JSONObject().put("id", it.id).put("title", it.title).put("artist", it.artist)) }
            val r = Api.fn("wavy-ai", JSONObject().put("task", "rerank").put("query", query).put("langs", JSONArray(langs)).put("items", arr))
            val o = r?.optJSONArray("order"); if (o == null) null else (0 until o.length()).map { o.getString(it) }
        }
    } catch (e: Exception) { null }

    suspend fun reorder(query: String, langs: List<String>, items: List<Track>): List<Track> {
        val order = rerank(query, langs, items) ?: return items
        val pos = order.withIndex().associate { it.value to it.index }
        val head = items.take(40).sortedBy { pos[it.id] ?: Int.MAX_VALUE }
        return head + items.drop(40)
    }

    suspend fun bugReport(text: String, history: List<Pair<String, String>>): Boolean = try {
        val h = history.takeLast(8).joinToString("\n") { it.first + ": " + it.second.take(300) }
        // one copy with the phone details goes to bug_reports too (private table the app owner reads), tagged so a user calling a feature bad or useless can be spotted
        try { Api.post("bug_reports", JSONObject().put("source", "agent").put("text", text.take(1500)).put("device", android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL).put("android", android.os.Build.VERSION.RELEASE + " (API " + android.os.Build.VERSION.SDK_INT + ")").put("build", WAVY_BUILD).put("screen", ErrorLog.screen).put("logs", h.take(3000))) } catch (_: Exception) { }
        Api.fn("wavy-ai", JSONObject().put("task", "bug").put("text", text.take(1500)).put("context", h).put("build", WAVY_BUILD))?.optBoolean("ok", false) ?: false
    } catch (e: Exception) { false }
}

/* Ultron can act inside the app: the model answers with hidden [[act:...]] tags and this phone runs them.
   play:<search> plays music; pause/resume/next/prev control the player; volume:<0-100>; open:<page> opens a screen;
   toggle:<key>:<on|off> flips a safe display setting. Anything else in the tags is ignored. */
private val ACT_RE = Regex("\\[\\[act:([^:\\]]+):?([^\\]]*)\\]\\]")
private val AI_ROUTES = setOf("set:hub", "set:content", "set:display", "set:playback", "set:dj", "set:data", "set:backup", "set:accounts", "set:about", "set:sound", "set:eq", "party", "recent", "wrapped", "updates")
private val AI_TOGGLES = setOf("reel_video", "datasaver_on", "recs_personal", "ultron_speak", "fx_bass_boost", "fx_voice", "fx_enhance", "fx_surround", "fx_spatial", "smart_dl", "pocket", "pause_unplug", "auto_resume", "stop_after_song", "share_now", "gym_mode")

suspend fun aiExec(pc: com.metrolist.music.playback.PlayerConnection?, tag: String, arg: String, onRoute: (String) -> Unit): String? = when (tag.lowercase()) {
    "play" -> {
        if (arg.isBlank()) null
        else {
            val r = (Api.rpc("search_all", JSONObject().put("p_q", arg).put("p_limit", 10)) as? JSONObject)?.optJSONArray("tracks").tracks()
            if (r.isNullOrEmpty()) "I could not find that one - say the song and singer." else { playTracks(pc, r, 0, arg); null }
        }
    }
    "pause" -> { pc?.player?.pause(); null }
    "resume" -> { pc?.player?.play(); null }
    "next" -> { pc?.player?.seekToNext(); null }
    "prev" -> { pc?.player?.seekToPrevious(); null }
    "volume" -> { arg.trim().toIntOrNull()?.let { pc?.service?.playerVolume?.value = it.coerceIn(0, 100) / 100f }; null }
    "open" -> { if (arg in AI_ROUTES) onRoute(arg); null }
    "toggle" -> { val k = arg.substringBeforeLast(":"); val v = arg.substringAfterLast(":"); if (k in AI_TOGGLES && (v == "on" || v == "off")) S.put(k, v == "on"); null }
    else -> null
}

/** Chat screen used by both the Wavy agent and the support helper. History is saved per user on the server (own rows only). */
@Composable
fun AiChatScreen(task: String, title: String, hello: String, pc: com.metrolist.music.playback.PlayerConnection? = null, onRoute: (String) -> Unit = {}, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var msgs by remember { mutableStateOf(listOf("assistant" to hello)) }
    val reacts = remember { androidx.compose.runtime.mutableStateMapOf<Int, String>() }
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var reported by remember { mutableStateOf<String?>(null) }
    var speak by remember { mutableStateOf(S.b("ultron_speak")) }
    var style by remember { mutableStateOf(S.s("ultron_style", "flirty")) }
    var gender by remember { mutableStateOf(S.s("ultron_gender", "")) }
    val st = rememberLazyListState()
    WatchScroll(st.isScrollInProgress)
    var genJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var typing by remember { mutableIntStateOf(-1) }   // index of the reply being revealed
    var shown by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        try {
            val a = Api.get("ultron_messages?task=eq.$task&select=role,content&order=id.desc&limit=40") as? JSONArray
            if (a != null && a.length() > 0) msgs = listOf("assistant" to hello) + (0 until a.length()).reversed().map { a.getJSONObject(it).let { o -> o.getString("role") to o.getString("content") } }
        } catch (e: Exception) { }
    }
    LaunchedEffect(msgs.size, busy) { if (msgs.isNotEmpty()) st.animateScrollToItem(msgs.size) }
    LaunchedEffect(shown / 40) { if (typing >= 0) st.scrollToItem(msgs.size) }
    val tts = remember { arrayOfNulls<android.speech.tts.TextToSpeech>(1) }
    DisposableEffect(Unit) { onDispose { try { tts[0]?.stop(); tts[0]?.shutdown() } catch (e: Exception) { } } }
    fun say(t: String) {
        try {
            val cur = tts[0]
            if (cur != null) { cur.speak(spokenText(t), android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "u"); return }
            tts[0] = android.speech.tts.TextToSpeech(ctx) { ok -> if (ok == android.speech.tts.TextToSpeech.SUCCESS) { try { tts[0]?.language = java.util.Locale("en", "IN"); tts[0]?.speak(spokenText(t), android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "u") } catch (e: Exception) { } } }
        } catch (e: Exception) { }
    }
    fun save(role: String, text: String) { scope.launch { try { Api.post("ultron_messages", JSONObject().put("task", task).put("role", role).put("content", text.take(2000))) } catch (e: Exception) { } } }
    fun generate() {
        val userIdx = msgs.indexOfLast { it.first == "user" }
        busy = true
        genJob = scope.launch {
            // one silent retry: the free model quota can be busy for a second
            // a slow or dead connection must end in the Retry message, never in a "Thinking..." that never goes away
            suspend fun once() = try { kotlinx.coroutines.withTimeoutOrNull(20000L) { Ai.chatFull(task, msgs) } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
            var r = once()
            if (r == null) { delay(1500); r = once() }
            ensureActive()
            val raw = r?.text ?: "Abhi thoda busy hoon, ek minute baad Retry dabana."
            // run any app actions Ultron asked for, then show the text without the hidden tags
            val acts = if (r == null) emptyList() else ACT_RE.findAll(raw).toList()
            val txt = ACT_RE.replace(raw, "").replace(Regex("\\s+\\n"), "\n").trim().ifBlank { raw }
            for (a in acts) { try { aiExec(pc, a.groupValues[1], a.groupValues[2], onRoute)?.let { msgs = msgs + ("assistant" to it) } } catch (e: Exception) { } }
            if (r != null) { save("assistant", txt); if (r.react.isNotBlank() && userIdx >= 0) reacts[userIdx] = r.react.take(8); if (speak) say(txt) }
            // clear busy BEFORE the reply joins the list: one frame with both the bubble and "Thinking..." overlapped on slow phones
            busy = false
            msgs = msgs + ("assistant" to txt)
            typing = msgs.lastIndex; shown = 0
            try { while (shown < txt.length) { shown = minOf(txt.length, shown + 3); delay(16) } } finally { typing = -1 }
        }
    }
    fun send(t: String) {
        if (t.isBlank() || busy || typing >= 0) return
        msgs = msgs + ("user" to t.trim()); save("user", t.trim()); input = ""
        generate()
    }
    fun stop() {
        if (typing in msgs.indices) msgs = msgs.toMutableList().also { it[typing] = "assistant" to it[typing].second.take(shown) }
        genJob?.cancel(); busy = false; typing = -1
        try { tts[0]?.stop() } catch (e: Exception) { }
    }
    fun regenerate() {
        if (busy || typing >= 0 || msgs.lastOrNull()?.first != "assistant" || msgs.size < 3) return
        msgs = msgs.dropLast(1); generate()
    }
    fun newChat() {
        stop()
        scope.launch { try { Api.delete("ultron_messages?task=eq.$task") } catch (e: Exception) { } }
        msgs = listOf("assistant" to hello); reacts.clear()
    }
    var showMic by remember { mutableStateOf(false) }
    if (showMic) MicScreen(onClose = { showMic = false }, onResult = { said -> showMic = false; send(said) })
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF050507), Color(0xFF0A0A0A), Color(0xFF0B0B0D))))) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().background(GlassBar)) { BackBar(title, onBack) }
            LazyColumn(Modifier.weight(1f).padding(horizontal = 16.dp), state = st, verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(top = 14.dp, bottom = 14.dp), flingBehavior = hpFling()) {
                itemsIndexed(msgs, key = { idx, _ -> idx }) { idx, (role, text) ->
                    val me = role == "user"
                    val body = if (idx == typing) text.take(shown) else text
                    Column(Modifier.animateItem().fillMaxWidth(), horizontalAlignment = if (me) Alignment.End else Alignment.Start) {
                        if (me) Text(body, Modifier.widthIn(max = 300.dp).clip(RoundedCornerShape(18.dp)).background(W.Pink).padding(horizontal = 14.dp, vertical = 10.dp), style = ts(15, color = Color.White))
                        else Text(markdown(body), Modifier.fillMaxWidth().padding(end = 12.dp).glass(RoundedCornerShape(18.dp), 0.6f).padding(horizontal = 14.dp, vertical = 10.dp), style = ts(15, color = Color.White))
                        reacts[idx]?.let { Text(it, Modifier.padding(top = 2.dp, end = 6.dp).glass(RoundedCornerShape(50), 0.8f).padding(horizontal = 8.dp, vertical = 2.dp), style = ts(13)) }
                        if (!me && idx == msgs.lastIndex && idx > 0 && !busy && typing < 0) Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            ChatAction("Copy") {
                                try { (ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("reply", text)); android.widget.Toast.makeText(ctx, "Copied", android.widget.Toast.LENGTH_SHORT).show() } catch (e: Exception) { }
                            }
                            if (msgs.size >= 3) ChatAction("Retry") { regenerate() }
                            ChatAction("New chat") { newChat() }
                        }
                    }
                }
                if (task == "agent" && msgs.size == 1) item {
                    Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Suggest something for my mood", "Songs like what I play", "Gaane sunao, chill vibe").forEach { p -> ChatAction(p) { send(p) } }
                    }
                }
                if (busy) item { Text("Thinking...", Modifier.animateItem().padding(top = 2.dp), style = ts(14, color = W.Dim)) }
                if (task == "support") item {
                    Text(reported ?: "Send a bug report", Modifier.clip(RoundedCornerShape(50)).border(1.dp, Color(0x66FFFFFF), RoundedCornerShape(50)).clickable(enabled = reported == null) {
                        val last = msgs.lastOrNull { it.first == "user" }?.second ?: ""
                        if (last.isBlank()) reported = "Describe the problem first, then tap again" else scope.launch { reported = "Sending..."; reported = if (Ai.bugReport(last, msgs)) "Bug report sent. Thank you!" else "Could not send. Try again later." }
                    }.padding(horizontal = 18.dp, vertical = 10.dp), style = ts(14, FontWeight.Medium))
                }
            }
            Row(Modifier.fillMaxWidth().background(GlassBar).navigationBarsPadding().imePadding().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.wi_mic), "Voice input", Modifier.clip(androidx.compose.foundation.shape.CircleShape).background(Color(0x33FFFFFF)).clickable { showMic = true }.padding(12.dp).size(24.dp), tint = Color.White)
                Spacer(Modifier.width(8.dp))
                androidx.compose.foundation.text.BasicTextField(input, { input = it }, Modifier.weight(1f).glass(RoundedCornerShape(24.dp), 0.8f).padding(horizontal = 16.dp, vertical = 12.dp),
                    textStyle = ts(15, color = Color.White), maxLines = 5, cursorBrush = androidx.compose.ui.graphics.SolidColor(W.Pink), decorationBox = { inner -> if (input.isEmpty()) Text("Message", style = ts(15, color = W.Dim)); inner() })
                Spacer(Modifier.width(10.dp))
                val working = busy || typing >= 0
                Text(if (working) "Stop" else "Send", Modifier.then(if (working || input.isNotBlank()) Modifier.clip(RoundedCornerShape(50)).background(W.Pink) else Modifier.glass(RoundedCornerShape(50), 0.8f)).clickable { if (working) stop() else send(input) }.padding(horizontal = 18.dp, vertical = 12.dp), style = ts(15, FontWeight.SemiBold))
            }
        }
    }
}

/** Drops emoji, markup and line breaks so the voice reads the reply as one natural sentence flow. */
private fun spokenText(t: String): String = t
    .replace(Regex("[\\p{So}\\p{Cs}\\u200d\\ufe0f*_`#~>]"), "")
    .replace(Regex("\\s*\\n+\\s*"), ", ")
    .replace(Regex("\\s{2,}"), " ")
    .trim()

@Composable
private fun ChatAction(label: String, onClick: () -> Unit) {
    Text(label, Modifier.glass(RoundedCornerShape(50), 0.8f).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp), style = ts(12, FontWeight.Medium, Color(0xFFCFC8D9)))
}

/** Small subset of markdown: **bold**, `code` and "- " bullets. Unmatched markers stay as plain text. */
private fun markdown(t: String): AnnotatedString = buildAnnotatedString {
    val marks = Regex("\\*\\*(.+?)\\*\\*|`([^`]+)`")
    val bullet = Regex("^\\s*[-*] ")
    t.lines().forEachIndexed { i, raw ->
        if (i > 0) append("\n")
        val line = if (bullet.containsMatchIn(raw)) "\u2022 " + raw.replaceFirst(bullet, "") else raw
        var pos = 0
        for (m in marks.findAll(line)) {
            append(line.substring(pos, m.range.first))
            if (m.groupValues[1].isNotEmpty()) withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(m.groupValues[1]) }
            else withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = Color(0x33FFFFFF))) { append(m.groupValues[2]) }
            pos = m.range.last + 1
        }
        append(line.substring(pos))
    }
}
