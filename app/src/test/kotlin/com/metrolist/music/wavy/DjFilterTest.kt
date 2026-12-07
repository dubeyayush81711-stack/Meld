package com.metrolist.music.wavy

import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertTrue
import org.junit.Test

class DjFilterTest {
    private fun rms(freq: Double, cutoff: Double): Double {
        val rate = 44100; val h = HighPassStage(); val h2 = HighPassStage()
        h.set(cutoff, rate); h2.set(cutoff, rate)
        var sum = 0.0; var n = 0
        for (i in 0 until rate) {
            val y = h2.run(h.run(0.5 * sin(2.0 * PI * freq * i / rate)))
            if (i > rate / 2) { sum += y * y; n++ }
        }
        return sqrt(sum / n)
    }

    @Test fun bassIsCutAndHighsPass() {
        val inRms = 0.5 / sqrt(2.0)
        assertTrue("100 Hz should drop a lot at 900 Hz cutoff", rms(100.0, 900.0) < inRms * 0.05)
        assertTrue("8 kHz should pass at 900 Hz cutoff", rms(8000.0, 900.0) > inRms * 0.95)
        assertTrue("100 Hz should pass at 30 Hz cutoff", rms(100.0, 30.0) > inRms * 0.9)
    }
}
