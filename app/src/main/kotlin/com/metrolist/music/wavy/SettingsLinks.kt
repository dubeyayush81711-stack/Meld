// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * Settings > Supported links. Android owns the decision about which links open in an app, so this page shows what
 * Wavy actually asks for and hands the switch over to Android's own screen instead of faking one here.
 */
@Composable
fun SupportedLinksPage(onBack: () -> Unit) {
    val ctx = LocalContext.current
    SPage("Supported links", onBack) {
        SNote("Android decides which links open in Wavy. This page lists the links Wavy asks for; the switch for them lives in Android's own settings, so the row below opens that screen.")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            SNav("Links that open in Wavy", "Opens Android's Open by default screen for Wavy") {
                try {
                    ctx.startActivity(
                        Intent(Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS, Uri.parse("package:" + ctx.packageName))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                } catch (e: Exception) {
                    android.widget.Toast.makeText(ctx, "Android did not open that screen on this phone.", android.widget.Toast.LENGTH_LONG).show()
                }
            }
        } else {
            SNote("This phone runs Android " + Build.VERSION.SDK_INT + ", which has no per-app link screen. Wavy still opens its own links.")
        }
        SSection("Links Wavy opens")
        LinkType("Wavy sign-in links", "com.wavy.app://login")
        LinkType("Password reset links", "com.wavy.app://reset")
        LinkType("Party invites", "com.wavy.app://party")
        LinkType("Playlist links", "youtube.com/playlist, music.youtube.com/playlist, m.youtube.com/playlist")
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun LinkType(title: String, value: String) {
    androidx.compose.foundation.layout.Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
        Text(title, style = ts(16, FontWeight.Medium))
        Text(value, style = ts(13, color = androidx.compose.ui.graphics.Color(0xFFB9B2C4)))
    }
}
