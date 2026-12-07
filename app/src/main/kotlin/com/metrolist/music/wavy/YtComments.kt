// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Read-only list of the video's public comments. Opens only when the user taps it; nothing is sent about the user. */
@Composable
fun YtCommentsDialog(videoId: String, onClose: () -> Unit) {
    var rows by remember { mutableStateOf<List<NewPipeFallback.Cmt>?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(videoId) {
        val r = withContext(Dispatchers.IO) { NewPipeFallback.comments(videoId) }
        if (r == null) failed = true else rows = r
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        Column(Modifier.fillMaxWidth().heightIn(max = 560.dp).glassSolid(RoundedCornerShape(24.dp)).padding(vertical = 14.dp)) {
            Text("Comments", Modifier.padding(20.dp, 6.dp), style = ts(18, FontWeight.SemiBold))
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                when {
                    failed -> Text("Could not load comments. Comments may be off for this video, or there is no internet.", Modifier.padding(20.dp), style = ts(14, color = Color(0xFFB9B2C4)))
                    rows == null -> Text("Loading...", Modifier.padding(20.dp), style = ts(14, color = Color(0xFFB9B2C4)))
                    rows!!.isEmpty() -> Text("No comments on this video.", Modifier.padding(20.dp), style = ts(14, color = Color(0xFFB9B2C4)))
                    else -> rows!!.forEach { c ->
                        Column(Modifier.padding(20.dp, 8.dp)) {
                            Text(c.who + (if (c.whenText.isNotBlank()) "  ·  " + c.whenText else ""), style = ts(12, color = Color(0xFFB9B2C4)), maxLines = 1)
                            Text(c.text, Modifier.padding(top = 2.dp), style = ts(14))
                            if (c.likes > 0) Text("${c.likes} likes", Modifier.padding(top = 2.dp), style = ts(12, color = W.Dim))
                        }
                    }
                }
            }
            Text("Close", Modifier.padding(20.dp, 10.dp, 20.dp, 4.dp).then(Modifier.clickable(onClick = onClose)), style = ts(15, FontWeight.Medium, W.Pink))
        }
    }
}
