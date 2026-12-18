// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import android.content.Context

/**
 * A playback failure reports itself (Main, 15 Dec).
 *
 * He could not get the diagnostics file out of his phone: what he sent was the header and nothing else. So the app now
 * sends the same scrubbed bundle on its own when a track fails, at most once every ten minutes, and says nothing to
 * him about it. It must never block or crash: every step is wrapped, the work happens on its own thread, and a failed
 * insert is silent apart from one line in the app log.
 *
 * What goes up is exactly what Share diagnostics builds: the last two thousand Wavy lines, each already reduced to
 * scheme+host+path with query strings, signatures and tokens removed, plus the build, the device model, the API level
 * and the language codes. No account data, no library, no signed URLs. The table is insert-only for the app's key.
 */
object DiagUp {
    private const val MIN_GAP_MS = 10 * 60_000L
    private const val MAX_LINES = 2_000
    private const val TABLE = "/rest/v1/playback_diag"

    @Volatile private var running = false

    fun onPlaybackFailure(ctx: Context?, reason: String, detail: String, trackId: String = "") {
        try {
            val c = ctx?.applicationContext ?: return
            val now = System.currentTimeMillis()
            val last = S.s("diag_up_at", "").toLongOrNull() ?: 0L
            if (last > 0L && now - last < MIN_GAP_MS) {
                WavyLog.i("WavyDiag", "failure not sent: the last one went " + ((now - last) / 1000L) + "s ago")
                return
            }
            if (running) return
            running = true
            Thread {
                try {
                    send(c, reason, detail, trackId)
                } catch (t: Throwable) {
                    WavyLog.w("WavyDiag", "failure not sent: " + (t.message ?: t.javaClass.simpleName))
                } finally {
                    running = false
                }
            }.apply { isDaemon = true; name = "wavy-diag-up" }.start()
        } catch (t: Throwable) {
            // a diagnostics upload must never be the reason something breaks
        }
    }

    /**
     * One row on the first launch after an install (Main, 15 Dec): build, device model, API level, commit sha and a
     * timestamp, nothing else. It says an install is alive and that the upload path reaches us from that phone, and it
     * never repeats for the same build. No account, no library, no listening history, no log.
     */
    fun helloOnce(ctx: Context?) {
        try {
            val c = ctx?.applicationContext ?: return
            val sha = com.wavy.music.BuildConfig.GIT_SHA
            if (S.s("diag_hello_sha", "") == sha) return
            S.put("diag_hello_sha", sha)
            Thread {
                try {
                    val body = org.json.JSONObject()
                        .put("build", versionOf(c))
                        .put("device", (android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL).trim())
                        .put("android", android.os.Build.VERSION.SDK_INT)
                        .put("reason", "launch")
                        .put("detail", "sha=" + sha)
                    post(c, body)
                    WavyLog.i("WavyDiag", "hello sent sha=" + sha)
                } catch (t: Throwable) {
                    WavyLog.w("WavyDiag", "hello not sent: " + (t.message ?: t.javaClass.simpleName))
                }
            }.apply { isDaemon = true; name = "wavy-diag-hello" }.start()
        } catch (t: Throwable) {
        }
    }

    /**
     * One row per launch, at most one an hour (18 Dec). He reported a failure on 1.0.1610 and the server had no row for
     * that build at all, so there was no way to tell "the build is broken" from "he never opened it". The ping carries
     * the build, the sha and the device and nothing else; the app says nothing about it on screen.
     */
    fun launchPing(ctx: Context?) {
        try {
            val c = ctx?.applicationContext ?: return
            val now = System.currentTimeMillis()
            val last = S.s("diag_launch_at", "").toLongOrNull() ?: 0L
            if (last > 0L && now - last < 60 * 60_000L) return
            S.put("diag_launch_at", now.toString())
            Thread {
                try {
                    val body = org.json.JSONObject()
                        .put("build", versionOf(c))
                        .put("device", (android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL).trim())
                        .put("android", android.os.Build.VERSION.SDK_INT)
                        .put("reason", "launch")
                        .put("detail", "sha=" + com.wavy.music.BuildConfig.GIT_SHA)
                    post(c, body)
                    WavyLog.i("WavyDiag", "launch ping sent build=" + versionOf(c))
                } catch (t: Throwable) {
                    WavyLog.w("WavyDiag", "launch ping not sent: " + (t.message ?: t.javaClass.simpleName))
                }
            }.apply { isDaemon = true; name = "wavy-diag-launch" }.start()
        } catch (t: Throwable) {
        }
    }

    private fun versionOf(c: Context): String = runCatching {
        val pi = c.packageManager.getPackageInfo(c.packageName, 0)
        val code = if (android.os.Build.VERSION.SDK_INT >= 28) pi.longVersionCode else pi.versionCode.toLong()
        (pi.versionName ?: "?") + " (" + code + ")"
    }.getOrNull() ?: "?"

    private fun post(c: Context, json: org.json.JSONObject) {
        val payload = json.toString().toByteArray()
        val conn = (java.net.URL(Api.URL + TABLE).openConnection() as java.net.HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 8_000
            readTimeout = 8_000
            doOutput = true
            setRequestProperty("apikey", Api.KEY)
            setRequestProperty("Authorization", "Bearer " + Api.KEY)
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Prefer", "return=minimal")
        }
        try {
            conn.outputStream.use { it.write(payload) }
            WavyLog.i("WavyDiag", "posted http=" + conn.responseCode + " bytes=" + payload.size)
        } finally {
            runCatching { conn.disconnect() }
        }
    }

    private fun send(c: Context, reason: String, detail: String, trackId: String) {
        // the throttle is armed only after a send that really landed, so one failed insert cannot silence the next ten
        // minutes of failures (Main, 15 Dec: his log showed "not sent" for two minutes and the table stayed empty)
        var landed = false
        val build = runCatching {
            val pi = c.packageManager.getPackageInfo(c.packageName, 0)
            val code = if (android.os.Build.VERSION.SDK_INT >= 28) pi.longVersionCode else pi.versionCode.toLong()
            (pi.versionName ?: "?") + " (" + code + ")"
        }.getOrNull() ?: "?"
        val device = (android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL).trim()
        val body = WavyLog.dump("").lines().takeLast(MAX_LINES).joinToString("\n")
        val json = org.json.JSONObject()
            .put("build", build)
            .put("device", device)
            .put("android", android.os.Build.VERSION.SDK_INT)
            .put("reason", reason.take(300))
            .put("detail", detail.take(600))
            .put("track_id", trackId.take(40))
            .put("langs", runCatching { LangGuard.selected().joinToString(",") }.getOrDefault("").take(120))
            .put("log", body)
        val payload = json.toString().toByteArray()
        val conn = (java.net.URL(Api.URL + TABLE).openConnection() as java.net.HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 8_000
            readTimeout = 8_000
            doOutput = true
            setRequestProperty("apikey", Api.KEY)
            setRequestProperty("Authorization", "Bearer " + Api.KEY)
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Prefer", "return=minimal")
        }
        try {
            conn.outputStream.use { it.write(payload) }
            val code = conn.responseCode
            landed = code in 200..299
            WavyLog.i("WavyDiag", "failure sent http=" + code + " landed=" + landed + " bytes=" + payload.size + " reason=" + reason.take(80))
        } catch (t: Throwable) {
            WavyLog.w("WavyDiag", "failure insert threw: " + t.javaClass.simpleName + " " + (t.message ?: "-"))
        } finally {
            runCatching { conn.disconnect() }
            if (landed) S.put("diag_up_at", System.currentTimeMillis().toString())
        }
    }
}
