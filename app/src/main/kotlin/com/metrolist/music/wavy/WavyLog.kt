// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Our own log, kept in memory so "Share diagnostics" works on a release build (reading logcat needs a permission a
 * normal app does not have). Every line is also written to logcat as before. Query strings are stripped on the way in,
 * so a signed stream URL never leaves the phone with its key in it.
 */
object WavyLog {
    private const val MAX_LINES = 4_000
    private val ring = ArrayDeque<String>(MAX_LINES)
    private val stamp = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    /** Anything that looks like a URL or a query string is reduced to scheme, host and path. */
    fun scrub(text: String): String =
        text.replace(Regex("(https?://[^\\s?]+)\\?[^\\s]*"), "$1")
            .replace(Regex("([?&](?:expire|sig|signature|key|token|pot|sparams|ip|id)=[^&\\s]+)"), "")
            .replace(Regex("eyJ[A-Za-z0-9_\\-]{10,}\\.[A-Za-z0-9_\\-]{10,}\\.[A-Za-z0-9_\\-]{10,}"), "<token>")

    fun i(tag: String, message: String) {
        android.util.Log.i(tag, message)
        add(tag, message)
    }

    fun w(tag: String, message: String) {
        android.util.Log.w(tag, message)
        add(tag, message)
    }

    fun e(tag: String, message: String) {
        android.util.Log.e(tag, message)
        add(tag, message)
    }

    private fun add(tag: String, message: String) {
        synchronized(ring) {
            if (ring.size >= MAX_LINES) ring.removeFirst()
            ring.addLast(stamp.format(Date()) + " " + tag + ": " + scrub(message))
        }
    }

    /** The last lines, newest last, ready to share. */
    fun dump(header: String = ""): String = synchronized(ring) {
        buildString {
            if (header.isNotBlank()) { appendLine(header); appendLine() }
            ring.forEach { appendLine(it) }
        }
    }

    fun size(): Int = synchronized(ring) { ring.size }
}
