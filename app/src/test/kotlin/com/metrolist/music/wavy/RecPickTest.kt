// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The recommendation variety rule, checked the way Ayush asked: twenty songs, no repeats, no artist three in a row. */
class RecPickTest {

    private fun track(id: String, artist: String) = Track(id, "Song $id", artist, null, 200, null, null)

    // a pool shaped like a real one: a few artists the listener plays a lot, and a long tail of one-song artists
    private val pool = buildList {
        repeat(9) { add(track("a$it", "Karan Aujla")) }
        repeat(7) { add(track("b$it", "Diljit Dosanjh")) }
        repeat(30) { add(track("c$it", "Artist $it")) }
    }

    @Test
    fun twentyPicksWithNoRepeatsAndNoArtistThreeInARow() {
        val picks = RecPick.varied(pool, 20)
        assertEquals("twenty songs", 20, picks.size)
        assertEquals("nothing repeats", 20, picks.map { it.track.id }.toSet().size)
        val artists = picks.map { it.track.artist }
        for (i in 2 until artists.size) {
            assertTrue("no artist three picks running at " + i, !(artists[i] == artists[i - 1] && artists[i] == artists[i - 2]))
        }
        val per = artists.groupingBy { it }.eachCount()
        assertTrue("at most three songs per artist", per.values.all { it <= 3 })
    }

    @Test
    fun aSingleArtistPoolStopsAtThreeAndIsNotSilentlyShort() {
        // the three-per-artist rule is a rule, not a preference: it holds even when the pool has one artist in it
        val one = (1..5).map { track("x$it", "Solo") }
        val picks = RecPick.varied(one, 20)
        assertEquals("three from one artist", 3, picks.size)
    }

    @Test
    fun everyPickCarriesItsReason() {
        val picks = RecPick.varied(pool, 6) { "familiar artist" }
        assertTrue("each pick says why", picks.all { it.reason == "familiar artist" })
    }
}
