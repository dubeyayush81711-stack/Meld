// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

/** The DJ Mix maths, checked against audio we can describe exactly. */
class DjAnalysisTest {

    private val sr = 44100

    /** A kick every beat at the given tempo, with a quiet tail: the simplest possible dance track. */
    private fun clickTrack(bpm: Double, seconds: Double, startAt: Double = 0.0, level: Float = 0.9f): FloatArray {
        val n = (sr * seconds).toInt()
        val pcm = FloatArray(n)
        val beat = 60.0 / bpm
        var t = startAt
        while (t < seconds) {
            val start = (t * sr).toInt()
            for (i in 0 until (sr * 0.03).toInt()) {
                if (start + i >= n) break
                pcm[start + i] += (level * sin(2 * PI * 60.0 * i / sr) * (1.0 - i / (sr * 0.03))).toFloat()
            }
            t += beat
        }
        return pcm
    }

    @Test
    fun findsTheTempoOfAClickTrack() {
        for (bpm in listOf(96.0, 120.0, 128.0, 140.0)) {
            val tempo = DjAnalysis.estimateTempo(
                DjAnalysis.onsetEnvelope(clickTrack(bpm, 12.0), sr),
                512 * 1000.0 / sr,
            )
            assertNotNull("no tempo for $bpm", tempo)
            assertEquals("wrong tempo for $bpm", bpm, tempo!!.bpm, 2.0)
        }
    }

    @Test
    fun silenceHasNoTempo() {
        assertNull(DjAnalysis.estimateTempo(DjAnalysis.onsetEnvelope(FloatArray(sr * 5), sr), 512 * 1000.0 / sr))
    }

    /** Quiet clicks for a while, then the same clicks loud: one buffer, so the hook has somewhere to be. */
    private fun twoPartTrack(bpm: Double, quietSec: Double, loudSec: Double): FloatArray {
        val n = (sr * (quietSec + loudSec)).toInt()
        val pcm = FloatArray(n)
        fun clicks(fromSec: Double, toSec: Double, level: Float) {
            val beat = 60.0 / bpm
            var t = fromSec
            while (t < toSec) {
                val start = (t * sr).toInt()
                for (i in 0 until (sr * 0.03).toInt()) {
                    if (start + i >= n) break
                    pcm[start + i] += (level * sin(2 * PI * 60.0 * i / sr) * (1.0 - i / (sr * 0.03))).toFloat()
                }
                t += beat
            }
        }
        clicks(0.0, quietSec, 0.05f)
        clicks(quietSec, quietSec + loudSec, 0.95f)
        return pcm
    }

    @Test
    fun theLoudPartBecomesTheHook() {
        // 20 quiet seconds, then 20 loud seconds: the loud stretch is the hook
        val pcm = twoPartTrack(128.0, 20.0, 20.0)
        val r = DjAnalysis.analyze(pcm, sr)
        assertNotNull("no analysis", r)
        assertTrue("hook starts too early: ${r!!.hookStartMs}", r.hookStartMs >= 12_000)
        assertTrue("hook ends too early: ${r.hookEndMs}", r.hookEndMs > r.hookStartMs)
        assertTrue("hook runs past the audio", r.hookEndMs <= pcm.size * 1000L / sr)
    }

    @Test
    fun blendOnlyWhenTheTemposAreClose() {
        assertTrue(DjAnalysis.bpmCompatible(128.0, 130.0))
        assertTrue(!DjAnalysis.bpmCompatible(128.0, 150.0))
        assertTrue(!DjAnalysis.bpmCompatible(0.0, 120.0))
    }
}
