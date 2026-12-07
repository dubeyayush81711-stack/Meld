// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.media3.exoplayer.offline.Download

/** Smart downloads (off by default): on Wi-Fi, quietly saves the songs you play most that are not saved yet. At most 10 per day. */
object SmartDl {
    fun run(ctx: Context) {
        if (!S.b("smart_dl", false)) return
        val day = System.currentTimeMillis() / 86_400_000L
        if (S.s("smart_dl_day") == day.toString()) return
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return
        val wifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        if (!wifi) return
        val util = WDl.util ?: return
        val have = util.downloads.value
        val want = PlayCount.top(30).filter { have[it.id]?.state != Download.STATE_COMPLETED && have[it.id] == null }.take(10)
        if (want.isEmpty()) { S.put("smart_dl_day", day.toString()); return }
        want.forEach { WDl.start(it) }
        S.put("smart_dl_day", day.toString())
    }
}
