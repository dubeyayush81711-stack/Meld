package com.metrolist.music.wavy

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PerfProfileTest {
    @Test fun lowRamFlagIsLite() = assertTrue(PerfProfile.isLite(true, 256, 33))
    @Test fun smallMemoryClassIsLite() = assertTrue(PerfProfile.isLite(false, 96, 33))
    @Test fun oldAndroidIsLite() = assertTrue(PerfProfile.isLite(false, 256, 24))
    @Test fun normalPhoneIsNotLite() = assertFalse(PerfProfile.isLite(false, 256, 31))
    @Test fun unknownMemoryIsNotLiteByItself() = assertFalse(PerfProfile.isLite(false, 0, 31))
}
