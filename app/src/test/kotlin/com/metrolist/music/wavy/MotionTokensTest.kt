// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionTokensTest {
    @Test fun staggerGrowsThenCaps() {
        Reduce.on = false
        assertEquals(0, Motion.stagger(0))
        assertEquals(Motion.STAGGER_MS, Motion.stagger(1))
        assertEquals(8 * Motion.STAGGER_MS, Motion.stagger(8))
        assertEquals(8 * Motion.STAGGER_MS, Motion.stagger(500))
    }

    @Test fun reduceEffectsRemovesStagger() {
        Reduce.on = true
        try { assertEquals(0, Motion.stagger(5)) } finally { Reduce.on = false }
    }

    @Test fun durationsStayWithinBrief() {
        assertTrue(Motion.MICRO < Motion.SHORT && Motion.SHORT < Motion.MEDIUM && Motion.MEDIUM < Motion.LONG)
        assertTrue(Motion.LONG <= 450)
    }
}
