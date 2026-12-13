// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The hook derivation, against a real heatmap pulled from YouTube for video W5NgXKe4SJk (235 s). If this stops landing
 * on a sensible chorus window, the set goes back to playing intros and the build should fail (Ayush, Dec 14).
 */
class HeatmapTest {

    // intensityScoreNormalized, one value per bucket, exactly as the endpoint returned them
    private val heat = floatArrayOf(0.7877f, 0.5353f, 0.6013f, 0.6109f, 0.6515f, 0.6693f, 0.7418f, 0.7344f, 0.7677f, 0.7474f, 0.7821f, 0.8029f, 0.8905f, 0.9086f, 0.9128f, 0.9256f, 0.9376f, 0.9594f, 0.9493f, 0.9677f, 0.9326f, 0.9466f, 0.8969f, 0.8965f, 0.8523f, 0.8678f, 0.8352f, 0.8280f, 0.8341f, 0.8422f, 0.8421f, 0.8759f, 0.8740f, 0.8516f, 0.8653f, 0.8402f, 0.8682f, 0.8476f, 0.8691f, 0.8453f, 0.8474f, 0.8266f, 0.8469f, 0.8282f, 0.8500f, 0.8350f, 0.8766f, 0.8533f, 0.8735f, 0.8625f, 0.8513f, 0.8533f, 0.8197f, 0.8281f, 0.8289f, 0.8235f, 0.7990f, 0.8274f, 0.8138f, 0.8634f, 0.8615f, 0.8847f, 0.9151f, 0.9462f, 0.9580f, 1.0000f, 0.9616f, 0.9426f, 0.8895f, 0.8340f, 0.8227f, 0.7655f, 0.7415f, 0.7102f, 0.7190f, 0.6883f, 0.7350f, 0.7049f, 0.7444f, 0.7341f, 0.7516f, 0.7172f, 0.6970f, 0.6819f, 0.6165f, 0.5778f, 0.5154f, 0.4582f, 0.4182f, 0.3862f, 0.3414f, 0.3241f, 0.2980f, 0.2687f, 0.2314f, 0.1912f, 0.1511f, 0.1246f, 0.0691f, 0.0000f)
    private val starts = longArrayOf(0L, 2350L, 4700L, 7050L, 9400L, 11750L, 14100L, 16450L, 18800L, 21150L, 23500L, 25850L, 28200L, 30550L, 32900L, 35250L, 37600L, 39950L, 42300L, 44650L, 47000L, 49350L, 51700L, 54050L, 56400L, 58750L, 61100L, 63450L, 65800L, 68150L, 70500L, 72850L, 75200L, 77550L, 79900L, 82250L, 84600L, 86950L, 89300L, 91650L, 94000L, 96350L, 98700L, 101050L, 103400L, 105750L, 108100L, 110450L, 112800L, 115150L, 117500L, 119850L, 122200L, 124550L, 126900L, 129250L, 131600L, 133950L, 136300L, 138650L, 141000L, 143350L, 145700L, 148050L, 150400L, 152750L, 155100L, 157450L, 159800L, 162150L, 164500L, 166850L, 169200L, 171550L, 173900L, 176250L, 178600L, 180950L, 183300L, 185650L, 188000L, 190350L, 192700L, 195050L, 197400L, 199750L, 202100L, 204450L, 206800L, 209150L, 211500L, 213850L, 216200L, 218550L, 220900L, 223250L, 225600L, 227950L, 230300L, 232650L)
    private val durationMs = 235_000L

    private fun points() = starts.indices.map { starts[it] to heat[it] }

    @Test
    fun windowIsASensibleChorusAndInsideTheSong() {
        val w = Heatmap.window(points(), durationMs)
        assertTrue("a window must be found", w != null)
        val (a, b) = w!!
        assertTrue("inside the song", a >= 0 && b <= durationMs)
        assertTrue("at least twenty seconds", b - a >= 20_000L)
        assertTrue("never longer than ninety seconds", b - a <= 90_000L)
    }

    @Test
    fun windowCoversTheHottestPartOfTheCurve() {
        val (a, b) = Heatmap.window(points(), durationMs)!!
        val peakAt = starts[heat.indices.maxByOrNull { heat[it] }!!]
        val covered = points().filter { it.first in a..b }.maxOf { it.second }
        assertTrue("the window holds the song's hottest moment, peak at " + peakAt, covered >= heat.max() * 0.9f)
    }

    @Test
    fun aFlatCurveStillGivesAWindowInsideTheSong() {
        val flat = (0 until 100).map { (it * 2000L) to 0.5f }
        val w = Heatmap.window(flat, 200_000L)
        assertTrue("a flat curve still yields something playable", w != null)
        assertTrue(w!!.second <= 200_000L)
    }
}
