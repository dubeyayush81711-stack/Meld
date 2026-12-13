// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import android.content.Context
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

/**
 * The crash that happened where nobody could see it.
 *
 * A crash in the background, or one where the crash screen could not be opened, leaves no trace on the phone: the app
 * just disappears and the next open looks normal. So every crash writes a short note first, and the next open says
 * what happened, in our own words, with one button that sends it to us (Ayush, Dec 14: a silent crash dialog).
 */
object CrashNote {
    private const val KEY = "crash_note"
    private const val AT = "crash_note_at"
    private const val WEEK = 7L * 24L * 60L * 60L * 1000L

    /** Called from the crash handler before the process goes away. Never throws. */
    fun arm(ctx: Context, log: String) {
        try {
            S.put(KEY, log.take(6000))
            S.put(AT, System.currentTimeMillis().toString())
        } catch (_: Exception) { }
    }

    /** The note for the previous run, when it is recent enough to still mean something. */
    fun pending(): String? {
        val text = S.s(KEY)
        if (text.isBlank()) return null
        val at = S.s(AT).toLongOrNull() ?: 0L
        if (System.currentTimeMillis() - at > WEEK) { clear(); return null }
        return text
    }

    fun clear() {
        try { S.put(KEY, ""); S.put(AT, "0") } catch (_: Exception) { }
    }
}

/**
 * Says plainly that the last run ended badly, and sends the note when asked. It sits above the home screen once, so
 * the app opens normally afterwards.
 */
@Composable
fun CrashNoteDialog() {
    var note by remember { mutableStateOf<String?>(null) }
    var sent by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { note = CrashNote.pending() }
    val text = note ?: return
    AlertDialog(
        onDismissRequest = { CrashNote.clear(); note = null },
        title = { Text(if (sent) "Report sent" else "Wavy closed on its own last time") },
        text = {
            Text(
                if (sent) "Thank you. The details went to the Wavy team, with no account information in them."
                else "It did not have to. Sending the last few lines helps us fix it, and it never leaves your account details behind."
            )
        },
        confirmButton = {
            TextButton(onClick = {
                if (sent) { CrashNote.clear(); note = null } else {
                    try { ErrorLog.report("crash", text.take(1200), null) } catch (_: Exception) { }
                    sent = true
                }
            }) { Text(if (sent) "Close" else "Send") }
        },
        dismissButton = if (sent) null else { { TextButton(onClick = { CrashNote.clear(); note = null }) { Text("Not now") } } },
    )
}
