// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import android.content.Context
import android.util.Log
import java.io.BufferedOutputStream
import java.io.DataOutputStream
import java.io.File

/**
 * CI only: writes a ten-minute WAV to the cache, then analyses it exactly the way the blend analyser does, and logs
 * what the analysis cost. It exists so the memory claim is a measured number from a real device run, not a guess.
 */
object MixProbe {
    private fun usedMb(): Long { val r = Runtime.getRuntime(); return (r.totalMemory() - r.freeMemory()) / (1024 * 1024) }

    fun run(ctx: Context) {
        Thread {
            val f = File(ctx.cacheDir, "mix_probe.wav")
            try {
                val rate = 44_100
                val seconds = 600
                val dataLen = rate.toLong() * seconds * 2
                DataOutputStream(BufferedOutputStream(f.outputStream())).use { o ->
                    fun le32(v: Long) { o.write((v and 0xFF).toInt()); o.write(((v shr 8) and 0xFF).toInt()); o.write(((v shr 16) and 0xFF).toInt()); o.write(((v shr 24) and 0xFF).toInt()) }
                    fun le16(v: Int) { o.write(v and 0xFF); o.write((v shr 8) and 0xFF) }
                    o.write("RIFF".toByteArray()); le32(36 + dataLen); o.write("WAVE".toByteArray())
                    o.write("fmt ".toByteArray()); le32(16); le16(1); le16(1); le32(rate.toLong()); le32(rate * 2L); le16(2); le16(16)
                    o.write("data".toByteArray()); le32(dataLen)
                    // a real 220 Hz tone with a slow beat, so the analyser has something to find
                    val buf = ByteArray(8192)
                    var written = 0L
                    var n = 0L
                    while (written < dataLen) {
                        var i = 0
                        while (i + 1 < buf.size) {
                            val v = (Math.sin(2.0 * Math.PI * 220.0 * n / rate) * 12000).toInt()
                            buf[i] = (v and 0xFF).toByte(); buf[i + 1] = ((v shr 8) and 0xFF).toByte(); i += 2; n++
                        }
                        o.write(buf); written += buf.size
                    }
                }
                val before = usedMb()
                val t0 = System.currentTimeMillis()
                val pcm = DjMix.decodePcm(f, 30)
                val took = System.currentTimeMillis() - t0
                val peak = usedMb()
                val limitMb = Runtime.getRuntime().maxMemory() / (1024 * 1024)
                Log.i("WavyMix", "probe: heapLimit=" + limitMb + " MB, file=" + (f.length() / (1024 * 1024)) + " MB, samples=" + (pcm?.first?.size ?: 0) + ", rate=" + (pcm?.second ?: 0) +
                    ", heap before=" + before + " MB after=" + peak + " MB, growth=" + (peak - before) + " MB, took=" + took + " ms")
            } catch (e: Throwable) {
                Log.w("WavyMix", "probe failed: " + e)
            } finally {
                try { f.delete() } catch (e: Exception) { }
            }
        }.start()
    }
}
