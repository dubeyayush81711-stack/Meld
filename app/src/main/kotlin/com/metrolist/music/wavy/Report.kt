// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import android.os.Build
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Report a problem: text, optional photos and videos, and the phone details a fix needs. Goes to the app's own private storage and table (free), never to a third party. */
@Composable
fun ReportScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf("bug") }
    var sent by remember { mutableStateOf(false) }
    val files = remember { mutableStateListOf<android.net.Uri>() }
    var busy by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(4)) { l -> l.forEach { if (files.size < 4 && it !in files) files.add(it) } }
    fun nameOf(u: android.net.Uri): String = try { ctx.contentResolver.query(u, null, null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(c.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)) else null } } catch (_: Exception) { null } ?: "attachment"
    SPage("Report a problem", onBack) {
        if (sent) {
            Column(Modifier.fillMaxWidth().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Your report is accepted.", style = ts(22, FontWeight.Bold), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                Text("Thank you. It goes straight to the app owner with your phone details, so a fix can actually be made.", Modifier.padding(top = 10.dp), style = ts(14, color = W.Dim), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                Text("Done", Modifier.padding(top = 24.dp).fillMaxWidth().clip(RoundedCornerShape(50)).background(W.Pink).clickable { onBack() }.padding(vertical = 15.dp), style = ts(16, FontWeight.SemiBold), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
            return@SPage
        }
        Text("Tell us what went wrong. Add a screenshot or a short screen recording if you can. The phone model, Android version and app version are sent with it.", Modifier.padding(20.dp, 14.dp, 20.dp, 10.dp), style = ts(14, color = W.Dim))
        Row(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("bug" to "It is broken", "idea" to "I have an idea").forEach { (k, label) ->
                Box(Modifier.clip(RoundedCornerShape(50)).then(if (kind == k) Modifier.background(W.Pink) else Modifier.background(Color(0x1AFFFFFF))).clickable { kind = k }.padding(horizontal = 16.dp, vertical = 9.dp)) {
                    Text(label, style = ts(14, FontWeight.Medium))
                }
            }
        }
        Box(Modifier.padding(horizontal = 20.dp).fillMaxWidth().heightIn(min = 130.dp).clip(RoundedCornerShape(16.dp)).background(Color(0x1AFFFFFF)).border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(16.dp)).padding(14.dp)) {
            if (text.isEmpty()) Text("What happened? Which screen?", style = ts(15, color = Color(0x99FFFFFF)))
            BasicTextField(text, { if (it.length <= 1500) text = it }, textStyle = ts(15), cursorBrush = SolidColor(W.Pink), modifier = Modifier.fillMaxWidth())
        }
        Text("Add photo or video", Modifier.padding(20.dp, 14.dp, 20.dp, 0.dp).clip(RoundedCornerShape(50)).glass(RoundedCornerShape(50), 0.8f).pressScale().clickable(enabled = !busy && files.size < 4) { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }.padding(20.dp, 10.dp), style = ts(14, FontWeight.Medium))
        files.forEachIndexed { i, u ->
            Row(Modifier.padding(20.dp, 8.dp, 20.dp, 0.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(nameOf(u), Modifier.weight(1f), style = ts(13, color = Color(0xFFDDDDDD)), maxLines = 1)
                Text("Remove", Modifier.clickable { files.removeAt(i) }.padding(8.dp), style = ts(13, FontWeight.Medium, W.Pink))
            }
        }
        Text(if (busy) "Sending..." else "Send report", Modifier.padding(20.dp, 22.dp, 20.dp, 0.dp).fillMaxWidth().clip(RoundedCornerShape(50)).background(if (text.trim().length >= 5 && !busy) W.Pink else Color(0x33FFFFFF)).clickable(enabled = text.trim().length >= 5 && !busy) {
            busy = true
            scope.launch {
                try {
                    val uid = Api.uid ?: throw ApiError("Sign in first")
                    val paths = JSONArray()
                    files.forEachIndexed { i, u ->
                        val mime = ctx.contentResolver.getType(u) ?: "application/octet-stream"
                        val bytes = withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(u)?.use { it.readBytes() } } ?: return@forEachIndexed
                        if (bytes.size > 40 * 1024 * 1024) { Toast.makeText(ctx, "A file is over 40 MB and was skipped", Toast.LENGTH_SHORT).show(); return@forEachIndexed }
                        val ext = mime.substringAfter('/').substringBefore(';').ifBlank { "bin" }
                        val p = "$uid/${System.currentTimeMillis()}_$i.$ext"
                        Api.storagePut("bug-media", p, bytes, mime); paths.put(p)
                    }
                    val logs = (PartyLog.lines.takeLast(40)).joinToString("\n")
                    Api.post("bug_reports", JSONObject().put("source", "manual").put("kind", kind).put("text", text.trim()).put("device", Build.MANUFACTURER + " " + Build.MODEL)
                        .put("android", Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")").put("build", WAVY_BUILD).put("screen", ErrorLog.screen).put("logs", logs.take(6000)).put("media", paths))
                    sent = true
                } catch (e: Exception) {
                    busy = false
                    // a report must not be lost because the network blinked: keep it on the phone and send it later
                    val queued = ReportQueue.save(kind, text.trim())
                    if (queued) { Toast.makeText(ctx, "Saved. It will be sent when you are back online.", Toast.LENGTH_LONG).show(); onBack() }
                    else Toast.makeText(ctx, (e as? ApiError)?.message ?: "Could not send. Check your connection.", Toast.LENGTH_SHORT).show()
                }
            }
        }.padding(vertical = 15.dp), style = ts(16, FontWeight.SemiBold), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}


/** Reports written while offline, sent on the next start or the next successful send. */
object ReportQueue {
    private const val KEY = "dc_report_q"

    fun save(kind: String, text: String): Boolean = try {
        val arr = JSONArray(S.s(KEY, "[]").ifBlank { "[]" })
        if (arr.length() >= 20) return false
        arr.put(JSONObject().put("kind", kind).put("text", text).put("at", System.currentTimeMillis()))
        S.put(KEY, arr.toString()); true
    } catch (e: Exception) { false }

    fun count(): Int = try { JSONArray(S.s(KEY, "[]").ifBlank { "[]" }).length() } catch (e: Exception) { 0 }

    suspend fun flush() {
        if (!Api.signedIn) return
        val arr = try { JSONArray(S.s(KEY, "[]").ifBlank { "[]" }) } catch (e: Exception) { return }
        if (arr.length() == 0) return
        val left = JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val ok = try {
                Api.post("bug_reports", JSONObject().put("source", "manual").put("kind", o.optString("kind", "bug")).put("text", o.optString("text"))
                    .put("device", Build.MANUFACTURER + " " + Build.MODEL)
                    .put("android", Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")").put("build", WAVY_BUILD))
                true
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { false }
            if (!ok) left.put(o)
        }
        S.put(KEY, left.toString())
    }
}
