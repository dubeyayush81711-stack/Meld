// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL

private class UpdRow(val build: String, val date: String, val notes: String)

/** View-only page opened from the profile drawer: which build this phone has and the real list of past updates with their notes. Never prompts or installs. */
@Composable
fun UpdatesPage(onBack: () -> Unit) {
    var rows by remember { mutableStateOf<List<UpdRow>?>(null) }; var failed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        // Ayush (Dec 9): past update history cleared in the app; the list stays empty until he asks for new entries.
        rows = emptyList(); return@LaunchedEffect
        try {
            rows = withContext(Dispatchers.IO) {
                val c = URL("https://api.github.com/repos/dubeyayush81711-stack/Meld/releases?per_page=30").openConnection() as HttpURLConnection
                c.connectTimeout = 10000; c.readTimeout = 15000; c.setRequestProperty("Accept", "application/vnd.github+json")
                if (c.responseCode != 200) throw java.io.IOException("HTTP " + c.responseCode)
                val a = JSONArray(c.inputStream.bufferedReader().use { it.readText() }); val out = ArrayList<Pair<Int, UpdRow>>()
                for (i in 0 until a.length()) {
                    val r = a.getJSONObject(i); if (r.optBoolean("draft")) continue
                    val n = Regex("^wavy-test-(\\d+)$").find(r.optString("tag_name"))?.groupValues?.get(1)?.toInt() ?: continue
                    val body = (if (r.isNull("body")) "" else r.optString("body")).replace(Regex("(?m)^#+\\s*"), "").trim().takeIf { it.isNotBlank() } ?: "Fixes and improvements."
                    out.add(n to UpdRow("Wavy test $n", r.optString("published_at").take(10), body))
                }
                out.sortedByDescending { it.first }.map { it.second }
            }
        } catch (e: Exception) { failed = true }
    }
    SPage("Updates", onBack) {
        // the version on screen is the version actually installed, read from the package, not a constant that can
        // drift behind it (found on the 1280x800 picture, 16 Dec: the page said 0.1 while the build was 0.9.28)
        val ctx = androidx.compose.ui.platform.LocalContext.current
        val installed = androidx.compose.runtime.remember {
            runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull().orEmpty()
                .ifBlank { WAVY_VERSION }
        }

        Column(Modifier.padding(20.dp, 14.dp)) {
            Text("This phone", style = ts(13, color = W.Dim))
            Text("Wavy  ·  version $installed", Modifier.padding(top = 4.dp), style = ts(20, FontWeight.Bold))
        }
        UpdateSettingsRows()
        Text("Past updates", Modifier.padding(20.dp, 6.dp, 20.dp, 8.dp), style = ts(13, color = W.Dim))
        val l = rows
        if (l == null) Text(if (failed) "Could not load the update list. Check your connection." else "Loading...", Modifier.padding(20.dp, 4.dp), style = ts(14, color = W.Dim))
        else if (l.isEmpty()) Text("No updates listed yet.", Modifier.padding(20.dp, 4.dp), style = ts(14, color = W.Dim))
        else l.forEach { u ->
            Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().glass(RoundedCornerShape(16.dp)).padding(14.dp)) {
                Row { Text(u.build, Modifier.weight(1f), style = ts(16, FontWeight.SemiBold)); Text(u.date, style = ts(12, color = W.Dim)) }
                Text(u.notes.take(900), Modifier.padding(top = 6.dp), style = ts(13, color = Color(0xFFDDD6E6)))
            }
        }
        Spacer(Modifier.height(30.dp))
    }
}
