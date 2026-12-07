// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.metrolist.innertube.YouTube
import com.metrolist.innertube.models.AlbumItem
import com.metrolist.music.R

/** New release alerts for artists you follow (off by default). Checked when Wavy opens, at most twice a day. It is not a background service. */
object NewReleases {
    fun run(ctx: Context) {
        if (!S.b("new_release_notif", false)) return
        val now = System.currentTimeMillis()
        if (now - (S.s("nr_last").toLongOrNull() ?: 0L) < 12 * 3_600_000L) return
        S.put("nr_last", now.toString())
        val ids = followedArtistIds().take(15)
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("wavy_releases", "New releases", NotificationManager.IMPORTANCE_DEFAULT))
        val canPost = Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        ids.forEach { id ->
            try {
                val page = kotlinx.coroutines.runBlocking { YouTube.artist(id).getOrNull() } ?: return@forEach
                val newest = page.sections.firstNotNullOfOrNull { s -> s.items.filterIsInstance<AlbumItem>().firstOrNull() } ?: return@forEach
                val key = "nr_seen_$id"; val seen = S.s(key)
                S.put(key, newest.id)
                if (seen.isNotBlank() && seen != newest.id && canPost) {
                    val n = NotificationCompat.Builder(ctx, "wavy_releases").setSmallIcon(R.drawable.small_icon)
                        .setContentTitle(page.artist.title + " has something new").setContentText(newest.title).setAutoCancel(true).build()
                    NotificationManagerCompat.from(ctx).notify(id.hashCode(), n)
                }
            } catch (_: Exception) { }
        }
    }
}
