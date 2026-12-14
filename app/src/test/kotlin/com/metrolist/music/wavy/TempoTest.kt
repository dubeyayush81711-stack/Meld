// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

/** The tempo estimate, checked on click tracks whose speed is known exactly. */
class TempoTest {

    private val rate = 22_050

    /** A click track: a short tone burst on every beat, with a little noise floor so it is not a perfect toy. */
    private fun clickTrack(bpm: Int, seconds: Int = 20): FloatArray {
        val n = rate * seconds
        val out = FloatArray(n)
        val beat = (60.0 / bpm * rate).toInt()
        var i = 0
        while (i < n) {
            for (k in 0 until (rate * 0.02).toInt()) {
                val idx = i + k
                if (idx < n) out[idx] = (sin(2 * PI * 220.0 * k / rate) * 0.8).toFloat() * (1f - k / (rate * 0.02f))
            }
            i += beat
        }
        for (j in 0 until n) out[j] += ((j * 37) % 13) * 0.0005f
        return out
    }

    @Test
    fun findsA120BeatTrack() {
        val got = Tempo.bpm(clickTrack(120), rate)
        assertTrue("120 bpm, got $got", got != null && kotlin.math.abs(got - 120) <= 3)
    }

    @Test
    fun findsA90BeatTrack() {
        val got = Tempo.bpm(clickTrack(90), rate)
        assertTrue("90 bpm, got $got", got != null && kotlin.math.abs(got - 90) <= 3)
    }

    @Test
    fun silenceHasNoTempo() {
        assertEquals(null, Tempo.bpm(FloatArray(rate * 5), rate))
    }

    @Test
    fun closeTemposAreNudgedAndFarOnesAreLeftAlone() {
        assertTrue(Tempo.closeEnough(120, 126))
        assertTrue(!Tempo.closeEnough(120, 150))
        assertEquals(1.0f, Tempo.speedTo(120, 150), 0.001f)
        assertTrue(Tempo.speedTo(120, 126) in 1.04f..1.06f)
    }
}
