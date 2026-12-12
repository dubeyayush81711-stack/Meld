// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * What the phone itself says about a "touch dead" report.
 *
 * A tap that does nothing can mean two very different things: the tap never reached the app, or the app was busy and
 * dropped it. This keeps a count of every press the app received and a record of how late its own heartbeat ran (a
 * late beat means the main thread was blocked). Both are cheap enough to leave running: a 500 ms tick and two counters.
 * Settings > Diagnostics shows them and shares the whole report as text, so a report from a phone without a cable
 * still carries evidence (Ayush, Dec 12: touch dead on Home, no way to pull a logcat).
 */
object Diag {
    /** Every press that reached the app since it started, and when the last one arrived. */
    val taps = AtomicInteger()
    private val lastTapAt = AtomicLong(0)

    /** Main-thread lateness: how far behind its own 500 ms tick the app fell, in ms, newest last. */
    private val late = ConcurrentLinkedQueue<Long>()
    private const val LATE_MS = 400L
    private var started = false

    fun noteTap() {
        taps.incrementAndGet()
        lastTapAt.set(System.currentTimeMillis())
    }

    fun start() {
        if (started) return
        started = true
        val h = android.os.Handler(android.os.Looper.getMainLooper())
        var expected = android.os.SystemClock.uptimeMillis() + 500
        val beat = object : Runnable {
            override fun run() {
                val now = android.os.SystemClock.uptimeMillis()
                val lateBy = now - expected
                if (lateBy > LATE_MS) {
                    late.add(lateBy)
                    while (late.size > 40) late.poll()
                }
                expected = now + 500
                h.postDelayed(this, 500)
            }
        }
        h.postDelayed(beat, 500)
    }

    fun lateCount() = late.size
    fun worstLate() = late.maxOrNull() ?: 0L

    /** The whole report as plain text, meant to be read on another phone. */
    fun summary(ctx: Context): String {
        val f = SimpleDateFormat("HH:mm:ss", Locale.US)
        val sb = StringBuilder()
        sb.appendLine("Wavy diagnostics")
        sb.appendLine("phone: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
        sb.appendLine("android: ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})")
        sb.appendLine("cores: ${Runtime.getRuntime().availableProcessors()}")
        sb.appendLine("heap limit: ${Runtime.getRuntime().maxMemory() / (1024 * 1024)} MB")
        sb.appendLine("app: ${runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "?"}")
        sb.appendLine("soft graphics: ${PerfProfile.softGfx}")
        sb.appendLine("profile tier: ${Perf.tier} (0 light, 1 normal, 2 roomy)")
        sb.appendLine("animation quality: ${Perf.quality} (0 low, 1 medium, 2 high; setting=${S.s("perf_quality", "auto")})")
        sb.appendLine("ram: ${Perf.ramMb} MB, cores: ${Perf.cores}, low-ram device: ${Perf.lowRamDevice}, battery saver: ${Perf.powerSave}")
        sb.appendLine("artwork width: ${Perf.imageWidth} px, image cache on disk: ${Perf.diskCacheCapMb} MB, reel prefetch: ${Perf.prefetchPages}")
        sb.appendLine()
        val lt = lastTapAt.get()
        sb.appendLine("taps received since launch: ${taps.get()}")
        sb.appendLine("last tap: " + if (lt == 0L) "none" else f.format(Date(lt)))
        sb.appendLine()
        sb.appendLine("main thread late by >${LATE_MS} ms: ${late.size} time(s)")
        if (late.isNotEmpty()) {
            sb.appendLine("worst: ${late.maxOrNull()} ms")
            sb.appendLine("recent (ms): " + late.toList().takeLast(20).joinToString(" "))
        }
        return sb.toString()
    }

    fun share(ctx: Context) {
        val i = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Wavy diagnostics")
            putExtra(Intent.EXTRA_TEXT, summary(ctx))
        }
        runCatching { ctx.startActivity(Intent.createChooser(i, "Share diagnostics").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}

@Composable
fun DiagScreen(onBack: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(1000); tick++ } }
    SPage("Diagnostics", onBack) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text("If a tap does nothing, open this page and share the report. It says how many taps the app actually got and whether it was busy when they arrived.", style = ts(13, color = Color(0xFFB9B2C4)))
            Spacer(Modifier.height(14.dp))
            Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(18.dp), 0.9f).padding(16.dp)) {
                val s = remember(tick) { Diag.summary(ctx) }
                Text(s, style = ts(13))
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Share report", Modifier.weight(1f).clip(RoundedCornerShape(50)).background(W.Pink).clickable { Diag.share(ctx) }.padding(vertical = 13.dp), style = ts(15, FontWeight.SemiBold), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                Text("Refresh", Modifier.clip(RoundedCornerShape(50)).glass(RoundedCornerShape(50), 0.8f).clickable { tick++ }.padding(horizontal = 22.dp, vertical = 13.dp), style = ts(15, FontWeight.Medium))
            }
        }
    }
}
