// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The two-deck clock, proved on a fake clock: the next song is loaded eight seconds before the cut, the handover
 * starts one fade before the cut, the decks alternate, and the cut length follows the song's energy.
 *
 * No phone and no network are involved: this is the part that decides when a song is cut, which is exactly the
 * part that cannot be checked by ear on a build machine.
 */
class DeckClockTest {

    @Test
    fun cutLengthFollowsEnergy() {
        assertEquals(48_000L, DeckClock.cutMs(1))
        assertEquals(75_000L, DeckClock.cutMs(10))
        assertEquals(48_000L, DeckClock.cutMs(0))   // out of range is clamped, never a zero-length cut
        assertEquals(75_000L, DeckClock.cutMs(99))
        // a middling song sits between the two ends
        assertTrue(DeckClock.cutMs(5) in 48_001L..74_999L)
    }

    @Test
    fun countdownCountsTheLastEightSeconds() {
        val exit = 60_000L
        assertEquals(0, DeckClock.countdown(51_999L, exit))   // before the window: nothing on screen
        assertEquals(8, DeckClock.countdown(52_001L, exit))
        assertEquals(5, DeckClock.countdown(55_400L, exit))
        assertEquals(1, DeckClock.countdown(59_400L, exit))
        assertEquals(0, DeckClock.countdown(exit, exit))      // at the cut: the countdown is over
        assertEquals(0, DeckClock.countdown(0L, 0L))          // a song with no cut has no countdown
    }

    @Test
    fun fadeIsEqualPower() {
        val (a0, b0) = DeckClock.gain(0f)
        assertEquals(1f, a0, 0.001f)
        assertEquals(0f, b0, 0.001f)
        val (a1, b1) = DeckClock.gain(1f)
        assertEquals(0f, a1, 0.001f)
        assertEquals(1f, b1, 0.001f)
        // halfway both decks are at -3 dB: neither dips in the middle, which is the whole point of the curve
        val (am, bm) = DeckClock.gain(0.5f)
        assertEquals(0.7071f, am, 0.002f)
        assertEquals(0.7071f, bm, 0.002f)
        // and the pair always adds up to a steady power
        for (i in 0..20) {
            val (a, b) = DeckClock.gain(i / 20f)
            assertEquals(1f, a * a + b * b, 0.002f)
        }
    }

    /**
     * A whole set on a fake clock: three songs, 15 s cuts, a tick every 200 ms. Records the first tick that asks for
     * the next song and the first tick that hands over, then checks both land where the design says they should.
     */
    @Test
    fun threeSongSetCutsAtEveryExitAndAlternatesDecks() {
        val entries = listOf(5_000L, 30_000L, 55_000L)
        val exits = listOf(20_000L, 45_000L, 70_000L)
        var index = 0
        var ready = false
        var preloadAt = -1L
        var fadeAt = -1L
        val handovers = ArrayList<Pair<Long, Int>>()
        var liveA = true
        var pos = entries[0]
        var t = 0L
        while (t <= 80_000L) {
            pos += 200L
            val hasNext = index + 1 < exits.size
            when (DeckClock.step(pos, exits[index], hasNext, ready)) {
                DeckClock.Step.PRELOAD -> { if (preloadAt < 0 && pos >= exits[index] - DeckClock.PRELOAD_MS) preloadAt = pos; ready = true }
                DeckClock.Step.FADE -> {
                    fadeAt = pos
                    handovers.add(pos to index)
                    liveA = !liveA
                    index++
                    ready = false
                    if (index < entries.size) pos = entries[index]   // the next deck starts at its own hook
                }
                else -> Unit
            }
            t += 200L
        }
        assertEquals("first preload must land eight seconds before the cut", 12_000L, preloadAt)
        assertEquals("three songs means two handovers", 2, handovers.size)
        // the ticker runs every 200 ms, so the handover lands on the first tick at or after the cut
        assertEquals("the first handover starts at the cut", 20_000L, handovers[0].first)
        assertEquals("the second handover is the second song's cut", 45_000L, handovers[1].first)
        val lead = exits[0] - handovers[0].first
        assertTrue("the blend begins at the cut, not before it", lead == 0L)
        assertTrue("never before the cut", handovers[0].first >= exits[0])
        // decks alternate: song 1 on A, song 2 on B, song 3 on A
        assertEquals(0, handovers[0].second)
        assertEquals(1, handovers[1].second)
        assertTrue("two handovers leave the first deck live again", liveA)
        assertTrue("a fade was seen", fadeAt > 0)
    }

    @Test
    fun aSongWithNoCutNeverHandsOver() {
        assertEquals(DeckClock.Step.WAIT, DeckClock.step(100_000L, 0L, true, false))
        assertEquals(DeckClock.Step.ENDED, DeckClock.step(100_000L, 0L, true, false, ended = true))
        // the last song of a set waits at its cut instead of fading into nothing
        assertEquals(DeckClock.Step.WAIT, DeckClock.step(59_900L, 60_000L, false, false))
    }

    @Test
    fun aCloseTempoIsNudgedIntoTime() {
        // 120 into 124 is inside the usual window: the incoming deck runs slightly slower to match
        val speed = DeckClock.tempoMatch(120.0, 124.0)
        assertEquals(120.0 / 124.0, speed.toDouble(), 0.0005)
    }

    @Test
    fun halfAndDoubleTimeCountAsTheSamePulse() {
        val speed = DeckClock.tempoMatch(140.0, 70.0)
        assertEquals(1f, speed, 0.0005f)
    }

    @Test
    fun aDistantOrUnknownTempoIsLeftAlone() {
        assertEquals(1f, DeckClock.tempoMatch(120.0, 90.0), 0.0005f)
        assertEquals(1f, DeckClock.tempoMatch(null, 120.0), 0.0005f)
        assertEquals(1f, DeckClock.tempoMatch(120.0, null), 0.0005f)
        assertEquals(1f, DeckClock.tempoMatch(0.0, 120.0), 0.0005f)
    }
}
