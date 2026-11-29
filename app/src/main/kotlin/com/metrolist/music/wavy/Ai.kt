package com.metrolist.music.wavy

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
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
        Api.fn("wavy-ai", JSONObject().put("task", "bug").put("text", text.take(1500)).put("context", h).put("build", WAVY_BUILD))?.optBoolean("ok", false) ?: false
    } catch (e: Exception) { false }
}

/** Chat screen used by both the Wavy agent and the support helper. History is saved per user on the server (own rows only). */
@Composable
fun AiChatScreen(task: String, title: String, hello: String, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var msgs by remember { mutableStateOf(listOf("assistant" to hello)) }
    val reacts = remember { androidx.compose.runtime.mutableStateMapOf<Int, String>() }
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var reported by remember { mutableStateOf<String?>(null) }
    var speak by remember { mutableStateOf(S.b("ultron_speak")) }
    var showOptions by remember { mutableStateOf(false) }
    var style by remember { mutableStateOf(S.s("ultron_style", "flirty")) }
    var gender by remember { mutableStateOf(S.s("ultron_gender", "")) }
    val st = rememberLazyListState()
    LaunchedEffect(Unit) {
        try {
            val a = Api.get("ultron_messages?task=eq.$task&select=role,content&order=id.desc&limit=40") as? JSONArray
            if (a != null && a.length() > 0) msgs = listOf("assistant" to hello) + (0 until a.length()).reversed().map { a.getJSONObject(it).let { o -> o.getString("role") to o.getString("content") } }
        } catch (e: Exception) { }
    }
    LaunchedEffect(msgs.size, busy) { if (msgs.isNotEmpty()) st.animateScrollToItem(msgs.size) }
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
    fun send(t: String) {
        if (t.isBlank() || busy) return
        val userIdx = msgs.size
        msgs = msgs + ("user" to t.trim()); save("user", t.trim()); input = ""; busy = true
        scope.launch {
            val r = Ai.chatFull(task, msgs)
            val txt = r?.text ?: ("I can't reach the assistant right now. Please try again in a bit. (" + (Ai.lastErr.ifEmpty { "E:empty" }) + ")")
            if (r != null) { save("assistant", txt); if (r.react.isNotBlank()) reacts[userIdx] = r.react.take(8); if (speak) say(txt) }
            msgs = msgs + ("assistant" to txt)
            busy = false
        }
    }
    val mic = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { res ->
        val said = res.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (res.resultCode == android.app.Activity.RESULT_OK && !said.isNullOrBlank()) send(said)
    }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF050507), Color(0xFF09090D), Color(0xFF0B0B10))))) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().background(GlassBar)) { BackBar(title, onBack) }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.End) {
                Text("Options", Modifier.clip(RoundedCornerShape(50)).background(Color(0x22FFFFFF)).clickable { showOptions = true }.padding(horizontal = 14.dp, vertical = 6.dp), style = ts(12, FontWeight.Medium))
            }
            if (showOptions) androidx.compose.ui.window.Dialog({ showOptions = false }) {
                Column(Modifier.clip(RoundedCornerShape(24.dp)).background(Color(0xFF14141A)).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Ultron options", style = ts(18, FontWeight.Bold))
                    if (task == "agent") {
                        OptionRow("Style", if (style == "friendly") "Friendly" else "Flirty") { style = if (style == "friendly") "flirty" else "friendly"; S.put("ultron_style", style) }
                        OptionRow("I am", when (gender) { "male" -> "Male"; "female" -> "Female"; else -> "Prefer not to say" }) { gender = when (gender) { "" -> "male"; "male" -> "female"; else -> "" }; S.put("ultron_gender", gender) }
                    }
                    OptionRow("Voice reply", if (speak) "On" else "Off") { speak = !speak; S.put("ultron_speak", speak); if (!speak) try { tts[0]?.stop() } catch (e: Exception) { } }
                    OptionRow("Chat history", "Clear") { scope.launch { try { Api.delete("ultron_messages?task=eq.$task") } catch (e: Exception) { }; msgs = listOf("assistant" to hello); reacts.clear(); showOptions = false } }
                }
            }
            LazyColumn(Modifier.weight(1f).padding(horizontal = 16.dp), state = st, verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(top = 14.dp, bottom = 14.dp)) {
                itemsIndexed(msgs) { idx, (role, text) ->
                    val me = role == "user"
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (me) Alignment.End else Alignment.Start) {
                        Text(text, Modifier.widthIn(max = 300.dp).clip(RoundedCornerShape(18.dp)).background(if (me) W.Pink else Color(0x33FFFFFF)).padding(horizontal = 14.dp, vertical = 10.dp), style = ts(15, color = Color.White))
                        reacts[idx]?.let { Text(it, Modifier.padding(top = 2.dp, end = 6.dp).clip(RoundedCornerShape(50)).background(Color(0x26FFFFFF)).padding(horizontal = 8.dp, vertical = 2.dp), style = ts(13)) }
                    }
                }
                if (busy) item { Text("Thinking...", style = ts(14, color = W.Dim)) }
                if (task == "support") item {
                    Text(reported ?: "Send a bug report", Modifier.clip(RoundedCornerShape(50)).border(1.dp, Color(0x66FFFFFF), RoundedCornerShape(50)).clickable(enabled = reported == null) {
                        val last = msgs.lastOrNull { it.first == "user" }?.second ?: ""
                        if (last.isBlank()) reported = "Describe the problem first, then tap again" else scope.launch { reported = "Sending..."; reported = if (Ai.bugReport(last, msgs)) "Bug report sent. Thank you!" else "Could not send. Try again later." }
                    }.padding(horizontal = 18.dp, vertical = 10.dp), style = ts(14, FontWeight.Medium))
                }
            }
            Row(Modifier.fillMaxWidth().background(GlassBar).navigationBarsPadding().imePadding().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("\uD83C\uDF99", Modifier.clip(androidx.compose.foundation.shape.CircleShape).background(Color(0x33FFFFFF)).clickable {
                    try {
                        val i = android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "en-IN").putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "Talk to Ultron")
                        mic.launch(i)
                    } catch (e: Exception) { android.widget.Toast.makeText(ctx, "Voice typing is not available on this phone.", android.widget.Toast.LENGTH_SHORT).show() }
                }.padding(horizontal = 12.dp, vertical = 10.dp), style = ts(18))
                Spacer(Modifier.width(8.dp))
                androidx.compose.foundation.text.BasicTextField(input, { input = it }, Modifier.weight(1f).clip(RoundedCornerShape(24.dp)).background(Color(0x33FFFFFF)).padding(horizontal = 16.dp, vertical = 12.dp),
                    textStyle = ts(15, color = Color.White), cursorBrush = androidx.compose.ui.graphics.SolidColor(W.Pink), decorationBox = { inner -> if (input.isEmpty()) Text("Message", style = ts(15, color = W.Dim)); inner() })
                Spacer(Modifier.width(10.dp))
                Text("Send", Modifier.clip(RoundedCornerShape(50)).background(W.Pink).clickable { send(input) }.padding(horizontal = 18.dp, vertical = 12.dp), style = ts(15, FontWeight.SemiBold))
            }
        }
    }
}

@Composable
private fun OptionRow(label: String, value: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0x14FFFFFF)).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = ts(15))
        Text(value, style = ts(15, FontWeight.SemiBold, color = W.Pink))
    }
}

/** Drops emoji, markup and line breaks so the voice reads the reply as one natural sentence flow. */
private fun spokenText(t: String): String = t
    .replace(Regex("[\\p{So}\\p{Cs}\\u200d\\ufe0f*_`#~>]"), "")
    .replace(Regex("\\s*\\n+\\s*"), ", ")
    .replace(Regex("\\s{2,}"), " ")
    .trim()
