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
    val files = remember { mutableStateListOf<android.net.Uri>() }
    var busy by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(4)) { l -> l.forEach { if (files.size < 4 && it !in files) files.add(it) } }
    fun nameOf(u: android.net.Uri): String = try { ctx.contentResolver.query(u, null, null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(c.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)) else null } } catch (_: Exception) { null } ?: "attachment"
    SPage("Report a problem", onBack) {
        Text("Tell us what went wrong. Add a screenshot or a short screen recording if you can. The phone model, Android version and app version are sent with it.", Modifier.padding(20.dp, 14.dp, 20.dp, 10.dp), style = ts(14, color = W.Dim))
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
                    Api.post("bug_reports", JSONObject().put("source", "manual").put("text", text.trim()).put("device", Build.MANUFACTURER + " " + Build.MODEL)
                        .put("android", Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")").put("build", WAVY_BUILD).put("screen", ErrorLog.screen).put("logs", logs.take(6000)).put("media", paths))
                    Toast.makeText(ctx, "Report sent. Thank you.", Toast.LENGTH_SHORT).show(); onBack()
                } catch (e: Exception) { busy = false; Toast.makeText(ctx, (e as? ApiError)?.message ?: "Could not send. Check your connection.", Toast.LENGTH_SHORT).show() }
            }
        }.padding(vertical = 15.dp), style = ts(16, FontWeight.SemiBold), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}
