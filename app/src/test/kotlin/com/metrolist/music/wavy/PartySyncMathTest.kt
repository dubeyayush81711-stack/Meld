package com.metrolist.music.wavy

import com.metrolist.music.wavy.PartySyncMath.Action
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PartySyncMathTest {

    @Test
    fun `median of up to 3 readings ignores one slow reply`() {
        assertEquals(120, PartySyncMath.medianOfLast3(listOf(100, 120, 9000)))
        assertEquals(120, PartySyncMath.medianOfLast3(listOf(9000, 100, 120, 140)))
        assertEquals(50, PartySyncMath.medianOfLast3(listOf(50)))
        assertEquals(200, PartySyncMath.medianOfLast3(listOf(100, 200)))   // two readings: upper one, same as the app
    }

    @Test
    fun `expected position prefers the server stamp`() {
        assertEquals(60_000L, PartySyncMath.expectedPosition(60_000L, 50_000L, 80L, 200L))
    }

    @Test
    fun `expected position without a stamp adds capped travel time`() {
        // one-way known: capped at half the round trip plus 150
        assertEquals(50_250L, PartySyncMath.expectedPosition(null, 50_000L, 500L, 200L))
        assertEquals(50_080L, PartySyncMath.expectedPosition(null, 50_000L, 80L, 200L))
        // uncalibrated: plain half round trip
        assertEquals(50_100L, PartySyncMath.expectedPosition(null, 50_000L, 0L, 200L))
    }

    @Test
    fun `small drift is steady`() {
        assertEquals(Action.Steady, PartySyncMath.decide(40, 10_000L, 0L, 400L, 0L))
        assertEquals(Action.Steady, PartySyncMath.decide(-40, 10_000L, 0L, 400L, 0L))
        assertEquals(Action.Steady, PartySyncMath.decide(0, 10_000L, 0L, 400L, 0L))
    }

    @Test
    fun `mid drift nudges speed and clamps at 4 percent`() {
        val a = PartySyncMath.decide(60, 10_000L, 0L, 400L, 0L)
        assertTrue(a is Action.SpeedNudge)
        assertEquals(0.97f, (a as Action.SpeedNudge).factor, 0.0001f)   // proportional below 80 ms
        assertEquals(0.96f, (PartySyncMath.decide(200, 10_000L, 0L, 400L, 0L) as Action.SpeedNudge).factor, 0.0001f)   // clamped at 4 percent above that

        val behind = PartySyncMath.decide(-100, 10_000L, 0L, 400L, 0L)
        assertEquals(1.04f, ((behind as Action.SpeedNudge).factor), 0.0001f)   // -0.05 clamps to -0.04

        // beyond the clamp the nudge never exceeds 4 percent either way
        assertEquals(0.96f, (PartySyncMath.decide(299, 10_000L, 0L, 400L, 0L) as Action.SpeedNudge).factor, 0.0001f)
        assertEquals(1.04f, (PartySyncMath.decide(-299, 10_000L, 0L, 400L, 0L) as Action.SpeedNudge).factor, 0.0001f)
    }

    @Test
    fun `big drift hard seeks only after the wait`() {
        // 500 ms off but a seek happened 1 s ago: too soon, nudge instead
        assertTrue(PartySyncMath.decide(500, 1_000L, 60_000L, 400L, 0L) is Action.SpeedNudge)
        // same drift after the wait: hard seek
        assertTrue(PartySyncMath.decide(500, 3_000L, 60_000L, 400L, 0L) is Action.HardSeek)
    }

    @Test
    fun `running ahead by over a second hard seeks sooner`() {
        assertTrue(PartySyncMath.decide(1_200, 1_500L, 60_000L, 400L, 0L) is Action.HardSeek)
        // behind by the same amount still waits the full 2.5 s
        assertTrue(PartySyncMath.decide(-1_200, 1_500L, 60_000L, 400L, 0L) is Action.SpeedNudge)
    }

    @Test
    fun `hard seek target aims at the room with no lead when ahead`() {
        val ahead = PartySyncMath.decide(500, 3_000L, 60_000L, 400L, 120L) as Action.HardSeek
        assertEquals(60_120L, ahead.targetMs)
    }

    @Test
    fun `hard seek target adds capped lead and latency when behind`() {
        val behind = PartySyncMath.decide(-500, 3_000L, 60_000L, 400L, 120L) as Action.HardSeek
        assertEquals(60_520L, behind.targetMs)
        // lead above 900 is capped
        val capped = PartySyncMath.decide(-500, 3_000L, 60_000L, 2_000L, 0L) as Action.HardSeek
        assertEquals(60_900L, capped.targetMs)
        // target never goes negative
        val clamped = PartySyncMath.decide(-500, 3_000L, -10L, 0L, 0L) as Action.HardSeek
        assertEquals(0L, clamped.targetMs)
    }

    @Test
    fun `landed seek teaches the next lead and stays in bounds`() {
        // seek landed 100 ms behind the room: aim 50 ms further ahead next time
        assertEquals(450L, PartySyncMath.landedLead(400L, -100))
        // landed ahead: aim less far ahead
        assertEquals(350L, PartySyncMath.landedLead(400L, 100))
        // bounds
        assertEquals(0L, PartySyncMath.landedLead(10L, 100))
        assertEquals(1_000L, PartySyncMath.landedLead(990L, -100))
        // a wild miss teaches nothing
        assertEquals(400L, PartySyncMath.landedLead(400L, 2_000))
        assertEquals(400L, PartySyncMath.landedLead(400L, -2_000))
    }

    @Test
    fun `raw position removes the elapsed time the server added`() {
        // stored 50_000 at pos_at, server answered 2_000 later with 52_000: raw is 50_000 again
        assertEquals(50_000L, PartySyncMath.rawPosition(52_000L, 1_000_000L, 998_000L))
        // without stamps the advanced value passes through (older server)
        assertEquals(52_000L, PartySyncMath.rawPosition(52_000L, 0L, 0L))
        // never negative
        assertEquals(0L, PartySyncMath.rawPosition(100L, 1_000_000L, 998_000L))
    }

    @Test
    fun `every phone starts a change at the same server instant`() {
        assertEquals(998_000L + PartySyncMath.START_DELAY_MS, PartySyncMath.startAnchor(998_000L))
    }

    @Test
    fun `anchor target leads the room position by the output delay`() {
        assertEquals(50_000L + PartySyncMath.START_DELAY_MS + 180L, PartySyncMath.anchorTarget(50_000L, 180L))
        assertEquals(50_000L + PartySyncMath.START_DELAY_MS, PartySyncMath.anchorTarget(50_000L, 0L))
        assertEquals(0L, PartySyncMath.anchorTarget(-500L, -1200L))
    }

    @Test
    fun `link state folds clock socket and drift into one answer`() {
        assertEquals(PartySyncMath.PartyLink.Reconnecting, PartySyncMath.linkState("failed", false, 0))
        assertEquals(PartySyncMath.PartyLink.Syncing, PartySyncMath.linkState("running", true, 0))
        assertEquals(PartySyncMath.PartyLink.Connecting, PartySyncMath.linkState("idle", false, 0))
        assertEquals(PartySyncMath.PartyLink.CatchingUp, PartySyncMath.linkState("done", true, 450))
        assertEquals(PartySyncMath.PartyLink.CatchingUp, PartySyncMath.linkState("done", true, -450))
        assertEquals(PartySyncMath.PartyLink.InStep, PartySyncMath.linkState("done", true, 40))
        // a failed clock with a live socket still follows the room, just less exactly
        assertEquals(PartySyncMath.PartyLink.Syncing, PartySyncMath.linkState("failed", true, 0))
    }

    @Test
    fun `loading the room song beats a stale drift reading`() {
        // this phone has not finished loading the song: say Loading even if the last drift reading was large or small
        assertEquals(PartySyncMath.PartyLink.Loading, PartySyncMath.linkState("done", true, 450, loading = true))
        assertEquals(PartySyncMath.PartyLink.Loading, PartySyncMath.linkState("done", true, 40, loading = true))
        // loading never hides a broken connection
        assertEquals(PartySyncMath.PartyLink.Reconnecting, PartySyncMath.linkState("failed", false, 0, loading = true))
        assertEquals(PartySyncMath.PartyLink.Connecting, PartySyncMath.linkState("idle", false, 0, loading = true))
    }

    @Test
    fun `engine owns seek stall and scheduled-start flags without contradiction`() {
        val e = PartySyncEngine()
        // scheduled start: drift pauses, history cleared
        e.addDrift(100); e.scheduleStart(10_000L, 1_200L)
        assertTrue(e.scheduled(10_500L)); assertTrue(e.driftHistory.isEmpty())
        assertTrue(!e.scheduled(10_000L + 1_200L + 601L))
        // stall recovery jumps the seek throttle exactly once
        e.onStallRecovered(20_000L)
        assertTrue(e.sinceSeek(20_100L) > 1_000_000_000L)
        assertEquals(20_100L, e.sinceSeek(20_100L))   // consumed: back to normal (no seek yet)
        // hard seek records time and asks for a landing check
        e.recordSeek(30_000L)
        assertTrue(!e.seekLanded(30_500L))            // too early
        assertTrue(e.seekLanded(31_000L))             // inside the 700-8000 window, once
        assertTrue(!e.seekLanded(31_500L))            // already consumed
        assertEquals(1_500L, e.sinceSeek(31_500L))
        // drift history keeps the last three
        e.addDrift(1); e.addDrift(2); e.addDrift(3); e.addDrift(4)
        assertEquals(listOf(2, 3, 4), e.driftHistory)
    }
}
