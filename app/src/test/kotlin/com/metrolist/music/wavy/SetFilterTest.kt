// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The acceptance test Ayush asked for: two artists, one language, one mood. Every song in the set has to come from
 * those answers, and this test fails the build when the chain stops holding.
 */
class SetFilterTest {

    private fun track(id: String, artist: String, dur: Int = 200) = Track(id, "Song $id", artist, null, dur, null, null)

    private val answer = SetFilter.Answer(
        languages = setOf("punjabi"),
        artists = setOf("Karan Aujla", "Diljit Dosanjh"),
        night = "Only bangers",
        crowd = "10-20",
        occasion = "Party",
    )

    private val karan = (1..6).map { track("k$it", "Karan Aujla") }
    private val diljit = (1..4).map { track("d$it", "Diljit Dosanjh") }
    private val others = (1..5).map { track("o$it", "Some Other Artist") }
    private val charts = (1..5).map { track("c$it", "Chart Artist") }

    @Test
    fun pickedArtistsComeFirstAndNothingForeignAppearsWhileTheirPoolLasts() {
        val picks = SetFilter.select(
            answer = answer,
            artistSongs = mapOf("Karan Aujla" to karan, "Diljit Dosanjh" to diljit),
            languagePool = others,
            chartPool = charts,
            playedIds = emptySet(),
        )
        val pickedArtists = picks.take(10)
        assertTrue("the first ten songs must be the picked artists' own songs",
            pickedArtists.all { it.track.artist == "Karan Aujla" || it.track.artist == "Diljit Dosanjh" })
        assertEquals("every picked artist song is in the set", 10, pickedArtists.size)
        assertEquals("nothing repeats", picks.size, picks.map { it.track.id }.toSet().size)
    }

    @Test
    fun otherArtistsOnlyArriveAfterThePickedPoolIsEmptyAndTheyAreLabelled() {
        val picks = SetFilter.select(answer, mapOf("Karan Aujla" to karan, "Diljit Dosanjh" to diljit), others, charts, emptySet())
        val firstForeign = picks.indexOfFirst { it.track.artist == "Some Other Artist" || it.track.artist == "Chart Artist" }
        assertTrue("the picked artists' songs come first", firstForeign >= 10)
        assertTrue("a foreign song says why it is there", picks[firstForeign].reason.startsWith("language") || picks[firstForeign].reason.startsWith("chart"))
    }

    @Test
    fun aPlayedSongNeverComesBack() {
        val played = setOf("k1", "k2", "d1")
        val picks = SetFilter.select(answer, mapOf("Karan Aujla" to karan, "Diljit Dosanjh" to diljit), others, charts, played)
        assertTrue("nothing already played is in the set", picks.none { it.track.id in played })
    }

    @Test
    fun anArtistWithNoSongForTheStageStaysWithABestAvailableSong() {
        // every Karan song is rated too low for Only bangers, so he cannot be dropped, only marked as a fallback
        val picks = SetFilter.select(answer, mapOf("Karan Aujla" to karan), emptyList(), emptyList(), emptySet()) { 3 }
        assertTrue("the artist is still in the set", picks.any { it.track.artist == "Karan Aujla" })
        assertTrue("and the fallback is recorded", picks.any { it.reason == SetFilter.Reason.ARTIST_FALLBACK })
    }

    @Test
    fun nightMatchIsUsedInsideTheArtistWhenItExists() {
        val rated = karan.associate { it.id to (if (it.id == "k1" || it.id == "k2") 9 else 4) }
        val picks = SetFilter.select(answer, mapOf("Karan Aujla" to karan), emptyList(), emptyList(), emptySet()) { rated[it.id] }
        assertEquals("the two bangers come first", listOf("k1", "k2"), picks.take(2).map { it.track.id })
        assertTrue("the matched ones are labelled as picks", picks.take(2).all { it.reason == SetFilter.Reason.ARTIST })
    }

    @Test
    fun crowdSizeMovesTheEnergyWhenThePlannerSaidNothing() {
        val quiet = SetFilter.select(answer.copy(crowd = "4-6"), mapOf("Karan Aujla" to karan), emptyList(), emptyList(), emptySet())
        val big = SetFilter.select(answer.copy(crowd = "20+"), mapOf("Karan Aujla" to karan), emptyList(), emptyList(), emptySet())
        assertTrue("a small room gets lower energy than a dancefloor", quiet.first().energy < big.first().energy)
    }

    @Test
    fun thereIsNoSongCap() {
        val many = (1..400).map { track("m$it", "Karan Aujla") }
        val picks = SetFilter.select(answer, mapOf("Karan Aujla" to many), emptyList(), emptyList(), emptySet())
        assertEquals("the whole pool is used, not thirty songs", 400, picks.size)
    }

    @Test
    fun aSongThatNamesAnotherLanguageIsRefused() {
        val hindi = Track("1", "Chunnari Chunnari", "Anu Malik", null, 240, null, null)
        val tamil = Track("2", "Nache Nache (From \"The RajaSaab\") (Tamil)", "Thaman S", null, 240, null, null)
        assertTrue(SetFilter.fitsLanguage(hindi, setOf("hindi")))
        assertFalse(SetFilter.fitsLanguage(tamil, setOf("hindi")))
        // a south selection keeps it, and a song whose language cannot be read is never thrown out
        assertTrue(SetFilter.fitsLanguage(tamil, setOf("tamil")))
        assertTrue(SetFilter.fitsLanguage(Track("3", "Some Song", "Unknown", null, 200, null, null), setOf("hindi")))
    }
}
