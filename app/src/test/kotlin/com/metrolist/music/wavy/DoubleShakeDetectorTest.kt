package com.metrolist.music.wavy
import org.junit.Assert.*
import org.junit.Test
class DoubleShakeDetectorTest {
    @Test fun twoFirmDistinctPulses() {
        val d = DoubleShakeDetector()
        assertFalse(d.sample(3.5f, 100))
        assertFalse(d.sample(3.6f, 500)) // one sustained pulse
        assertFalse(d.sample(1f, 600))
        assertTrue(d.sample(3.5f, 800))
        assertFalse(d.sample(1f, 900))
        assertFalse(d.sample(4f, 1200)) // cooldown
    }
    @Test fun gentleOrLateShakesDoNotSkip() {
        val d = DoubleShakeDetector()
        for (t in 0L..1000L step 100L) assertFalse(d.sample(2.2f, t)) // below the 2.4g pulse
        assertFalse(d.sample(3.4f, 1200))
        assertFalse(d.sample(1f, 1400))
        assertFalse(d.sample(3.4f, 2900))
        assertFalse(d.sample(1f, 3000))
        assertTrue(d.sample(3.4f, 3400))
    }
    @Test fun realisticFirmDoubleShakeFires() {
        // Ayush's case: a normal firm double shake peaks around 2.5-3g with only a brief settle.
        val d = DoubleShakeDetector()
        assertFalse(d.sample(3.0f, 100))
        assertFalse(d.sample(1.3f, 400))
        assertTrue(d.sample(2.8f, 600))
    }
}
