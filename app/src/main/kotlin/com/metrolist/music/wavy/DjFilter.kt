// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** One high-pass filter stage (2nd order, Butterworth). Pure math, so it can be unit tested. */
class HighPassStage {
    private var b0 = 1.0; private var b1 = 0.0; private var b2 = 0.0; private var a1 = 0.0; private var a2 = 0.0
    private var x1 = 0.0; private var x2 = 0.0; private var y1 = 0.0; private var y2 = 0.0
    fun set(cutoffHz: Double, rate: Int) {
        val w0 = 2.0 * PI * cutoffHz.coerceIn(10.0, rate * 0.45) / rate
        val c = cos(w0); val al = sin(w0) / (2.0 * 0.70710678)
        val a0 = 1.0 + al
        b0 = (1.0 + c) / 2.0 / a0; b1 = -(1.0 + c) / a0; b2 = b0; a1 = -2.0 * c / a0; a2 = (1.0 - al) / a0
    }
    fun reset() { x1 = 0.0; x2 = 0.0; y1 = 0.0; y2 = 0.0 }
    fun run(x: Double): Double {
        val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
        x2 = x1; x1 = x; y2 = y1; y1 = y
        return y
    }
}

/**
 * DJ-style transition helper. The service sets [cutoffHz] while a crossfade runs: the song fading out loses its bass
 * (cutoff sweeps up) and the song coming in gains its bass (cutoff sweeps down). 0 means off and the audio is copied untouched.
 * Works on 16-bit stereo only; anything else passes through.
 */
class DjFilterAudioProcessor : BaseAudioProcessor() {
    @Volatile var cutoffHz: Float = 0f
    private var rate = 44100
    private val l = arrayOf(HighPassStage(), HighPassStage())
    private val r = arrayOf(HighPassStage(), HighPassStage())
    private var cur = 0.0
    private var active = false

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT || inputAudioFormat.channelCount != 2) return AudioProcessor.AudioFormat.NOT_SET
        rate = inputAudioFormat.sampleRate
        return inputAudioFormat
    }

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) { l.forEach { it.reset() }; r.forEach { it.reset() }; cur = 0.0; active = false }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val n = inputBuffer.remaining()
        if (n == 0) return
        val out = replaceOutputBuffer(n)
        val target = cutoffHz.toDouble()
        if (target < 25.0 && cur < 25.0) {
            if (active) { l.forEach { it.reset() }; r.forEach { it.reset() }; active = false }
            out.put(inputBuffer); out.flip(); return
        }
        active = true
        // glide to the new cutoff in log steps so the sweep has no zipper noise
        cur = if (cur < 25.0) maxOf(target, 25.0) else cur * Math.pow(maxOf(target, 20.0) / cur, 0.35)
        l.forEach { it.set(cur, rate) }; r.forEach { it.set(cur, rate) }
        val frames = n / 4
        for (i in 0 until frames) {
            var a = inputBuffer.short / 32768.0; var b = inputBuffer.short / 32768.0
            a = l[1].run(l[0].run(a)); b = r[1].run(r[0].run(b))
            out.putShort((a * 32767.0).coerceIn(-32768.0, 32767.0).toInt().toShort())
            out.putShort((b * 32767.0).coerceIn(-32768.0, 32767.0).toInt().toShort())
        }
        out.flip()
    }
}
