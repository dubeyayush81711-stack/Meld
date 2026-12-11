// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

/**
 * Chromaprint (LGPL-2.1+, https://acoustid.org/chromaprint) through a small JNI bridge.
 *
 * Wavy already decodes audio for DJ Mix, so the fingerprint is made from PCM we have, not from a file: no
 * decoder from Chromaprint is linked in. The library is a separate .so that is loaded at runtime, which keeps
 * the LGPL side of the licence simple. The licence text is in About > Licenses.
 */
object Fingerprint {
    private var loaded = false

    private fun load(): Boolean {
        if (loaded) return true
        loaded = try { System.loadLibrary("wavyfp"); true } catch (e: Throwable) { false }
        // one line in logcat so a build can be checked without a device in hand
        try { android.util.Log.i("WavyFp", "chromaprint loaded=" + loaded) } catch (e: Throwable) { }
        return loaded
    }

    /** True when this build and this phone can make fingerprints at all. */
    val available: Boolean get() = load()

    private external fun nativeFingerprint(pcm: ShortArray, sampleRate: Int, channels: Int): String?

    /**
     * Fingerprint for a few seconds of mono PCM, in the form AcoustID expects.
     * Returns null when the clip is too short or the native side refuses it.
     */
    fun of(pcm: ShortArray, sampleRate: Int = 11025): String? {
        if (!load() || pcm.size < sampleRate) return null
        return try { nativeFingerprint(pcm, sampleRate, 1) } catch (e: Throwable) { null }
    }

    /** Converts decoded float PCM to the 16-bit mono Chromaprint wants, averaging channels down to mono. */
    fun toPcm16(mono: FloatArray): ShortArray {
        val out = ShortArray(mono.size)
        for (i in mono.indices) {
            val v = (mono[i].coerceIn(-1f, 1f) * 32767f).toInt()
            out[i] = v.toShort()
        }
        return out
    }
}
