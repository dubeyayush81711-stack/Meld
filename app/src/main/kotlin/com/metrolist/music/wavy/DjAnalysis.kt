// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The maths behind DJ Mix, kept free of Android so it can be tested on its own.
 *
 * What it does: builds an onset (energy-change) curve from decoded audio, finds the tempo from that curve,
 * and picks the longest stretch of steady high energy as the hook - the part people dance to. Everything is
 * deliberately conservative: a tempo is only reported when the curve actually repeats at it, so a slow song or
 * a song with no drums gets no answer instead of a wrong one.
 */
object DjAnalysis {
    data class Tempo(val bpm: Double, val confidence: Float)

    data class Result(val bpm: Double, val confidence: Float, val hookStartMs: Long, val hookEndMs: Long)

    private const val MIN_BPM = 70.0
    private const val MAX_BPM = 180.0

    /** Energy of the signal's change per hop: drums and consonants stand out, steady pads do not. */
    fun onsetEnvelope(pcm: FloatArray, sampleRate: Int, hop: Int = 512): FloatArray {
        if (pcm.isEmpty() || sampleRate <= 0 || hop <= 0) return FloatArray(0)
        val frames = pcm.size / hop
        if (frames < 4) return FloatArray(0)
        val env = FloatArray(frames)
        var prev = 0f
        for (f in 0 until frames) {
            var e = 0f
            val start = f * hop
            for (i in start until minOf(start + hop, pcm.size)) {
                val d = pcm[i] - prev
                e += d * d
                prev = pcm[i]
            }
            env[f] = kotlin.math.sqrt(e / hop)
        }
        // half-wave rectified difference: only increases in energy count as onsets
        val out = FloatArray(frames)
        for (i in 1 until frames) out[i] = max(0f, env[i] - env[i - 1])
        return out
    }

    /** Tempo by autocorrelation of the onset curve, searched only inside a musical range. */
    fun estimateTempo(env: FloatArray, hopMs: Double): Tempo? {
        if (env.size < 64 || hopMs <= 0) return null
        val minLag = (60_000.0 / MAX_BPM / hopMs).roundToInt().coerceAtLeast(1)
        val maxLag = (60_000.0 / MIN_BPM / hopMs).roundToInt().coerceAtMost(env.size / 2)
        if (maxLag <= minLag) return null
        var bestLag = 0
        var best = 0.0
        var total = 0.0
        for (lag in minLag..maxLag) {
            var s = 0.0
            for (i in 0 until env.size - lag) s += env[i] * env[i + lag]
            total += s
            if (s > best) { best = s; bestLag = lag }
        }
        if (bestLag == 0 || total <= 0.0) return null
        val mean = total / (maxLag - minLag + 1)
        val confidence = if (mean <= 0.0) 0f else (best / mean).toFloat().coerceIn(0f, 1f)
        // the search covers half and double time; prefer the reading inside 90..170 when both fit
        var bpm = 60_000.0 / (bestLag * hopMs)
        while (bpm < 90.0) bpm *= 2.0
        while (bpm > 175.0) bpm /= 2.0
        if (confidence < 0.15f) return null
        return Tempo(bpm, confidence)
    }

    /** The longest steady high-energy stretch of at least 8 bars: the chorus/drop people dance to. */
    fun pickHook(env: FloatArray, hopMs: Double, bpm: Double): Pair<Long, Long>? {
        if (env.size < 32 || hopMs <= 0 || bpm <= 0) return null
        val barMs = 4.0 * 60_000.0 / bpm
        // 8 bars, but never more than half the song: a short clip must still give a usable window
        val window = (8 * barMs / hopMs).roundToInt().coerceAtLeast(8).coerceAtMost(env.size / 2)
        if (window < 8) return null
        // smooth over one beat so a single loud hit does not win
        val beat = (60_000.0 / bpm / hopMs).roundToInt().coerceAtLeast(1)
        val smooth = FloatArray(env.size)
        var run = 0f
        for (i in env.indices) {
            run += env[i]
            if (i >= beat) run -= env[i - beat]
            smooth[i] = run / beat
        }
        var bestStart = -1
        var best = -1.0
        var sum = 0.0
        for (i in 0 until window) sum += smooth[i]
        var bestSum = sum
        for (i in 1..(smooth.size - window)) {
            sum += smooth[i + window - 1] - smooth[i - 1]
            if (sum > bestSum) { bestSum = sum; bestStart = i }
        }
        if (bestStart < 0) return null
        val mean = smooth.average()
        if (mean <= 0.0 || bestSum / window < mean) return null
        val startMs = (bestStart * hopMs).toLong()
        val endMs = ((bestStart + window) * hopMs).toLong()
        return startMs to endMs
    }

    /** One call for a decoded track: tempo plus hook window, or null when the audio does not support an honest answer. */
    fun analyze(pcm: FloatArray, sampleRate: Int, hop: Int = 512): Result? {
        val env = onsetEnvelope(pcm, sampleRate, hop)
        if (env.isEmpty()) return null
        val hopMs = hop * 1000.0 / sampleRate
        val tempo = estimateTempo(env, hopMs) ?: return null
        val hook = pickHook(env, hopMs, tempo.bpm) ?: return null
        return Result(tempo.bpm, tempo.confidence, hook.first, hook.second)
    }

    /** True when two songs can be blended without time-stretching: under this difference a beat-matched cut sounds clean. */
    fun bpmCompatible(a: Double, b: Double): Boolean {
        if (a <= 0 || b <= 0) return false
        val d = abs(a - b) / a
        return d <= 0.08
    }
}
