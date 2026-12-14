// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

/**
 * Tempo from the audio itself.
 *
 * A real DJ blend needs to know how fast each song is and where its beats fall. We already decode the audio for the
 * waveform, so the tempo can be measured on the phone with no service, no key and no upload: the energy envelope is
 * built in short hops, its rises are kept, and the spacing that repeats most often wins. Plain Kotlin, so a unit test
 * can prove it on a click track before any of it is trusted on a song.
 */
object Tempo {
    private const val HOP_MS = 10
    private const val MIN_BPM = 60
    private const val MAX_BPM = 200

    /** Beats per minute of a mono signal, or null when the signal is too short or too flat to tell. */
    fun bpm(samples: FloatArray, sampleRate: Int): Int? {
        if (sampleRate <= 0 || samples.size < sampleRate) return null
        val hop = (sampleRate * HOP_MS / 1000).coerceAtLeast(1)
        val frames = samples.size / hop
        if (frames < 50) return null
        val env = FloatArray(frames)
        for (i in 0 until frames) {
            var s = 0f
            val base = i * hop
            for (j in 0 until hop) {
                val v = samples[base + j]
                s += v * v
            }
            env[i] = kotlin.math.sqrt(s / hop)
        }
        // rises only: a beat is where the energy jumps, not where it is high
        val onset = FloatArray(frames)
        for (i in 1 until frames) onset[i] = (env[i] - env[i - 1]).coerceAtLeast(0f)
        val mean = onset.average().toFloat()
        if (mean <= 1e-6) return null
        val minLag = (60_000 / MAX_BPM) / HOP_MS
        val maxLag = (60_000 / MIN_BPM) / HOP_MS
        var bestLag = -1
        var bestScore = 0.0
        for (lag in minLag..maxLag) {
            if (lag >= frames) break
            var s = 0.0
            for (i in lag until frames) s += onset[i].toDouble() * onset[i - lag]
            // normalise so a long lag is not favoured just for having more terms
            val score = s / (frames - lag)
            if (score > bestScore) { bestScore = score; bestLag = lag }
        }
        if (bestLag <= 0 || bestScore <= 0.0) return null
        val bpm = (60_000.0 / (bestLag * HOP_MS)).toInt()
        return if (bpm in MIN_BPM..MAX_BPM) bpm else null
    }

    /** True when two tempos are close enough to nudge into each other (a DJ's usual window). */
    fun closeEnough(a: Int?, b: Int?, tolerance: Float = 0.08f): Boolean {
        if (a == null || b == null || a <= 0 || b <= 0) return false
        val x = a.toFloat()
        val y = b.toFloat()
        // half and double time count as the same pulse
        val d = minOf(kotlin.math.abs(x - y), kotlin.math.abs(x - y * 2f), kotlin.math.abs(x * 2f - y))
        return d / x <= tolerance
    }

    /** How much to speed the incoming song up so its beats land with the outgoing one (1.0 = no change). */
    fun speedTo(fromBpm: Int?, toBpm: Int?): Float {
        if (fromBpm == null || toBpm == null || fromBpm <= 0 || toBpm <= 0) return 1f
        val r = toBpm.toFloat() / fromBpm.toFloat()
        val fixed = when {
            r in 0.94f..1.06f -> r
            (r * 2f) in 0.94f..1.06f -> r * 2f
            (r / 2f) in 0.94f..1.06f -> r / 2f
            else -> 1f
        }
        return fixed.coerceIn(0.94f, 1.06f)
    }
}
