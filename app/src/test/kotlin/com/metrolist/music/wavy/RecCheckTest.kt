// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Recognition answers checked against the real spellings the catalogue returns. */
class RecCheckTest {

    private fun t(id: String, title: String, artist: String) = Track(id, title, artist, null, 200, null, null)

    @Test
    fun aTransliteratedTitleIsStillTheSameSong() {
        // real pair, seen in the catalogue: the Bhojpuri hit is uploaded as "Lollypop Lageli"
        assertTrue(RecCheck.sameTitle("Lollipop Lagelu", "Lollypop Lageli"))
        assertTrue(RecCheck.sameTitle("Kesariya", "Kesariya (From \"Brahmastra\")"))
        assertTrue(RecCheck.sameTitle("Tum Hi Ho", "Tum Hi Ho - Aashiqui 2"))
    }

    @Test
    fun differentSongsDoNotCollide() {
        assertFalse(RecCheck.sameTitle("Tum Hi Ho", "Channa Mereya"))
        assertFalse(RecCheck.sameTitle("Kesariya", "Kesariya Tera Ishq Hai"))
        assertFalse(RecCheck.sameArtist("Arijit Singh", "Diljit Dosanjh"))
        // a song whose title only starts the same is kept out by the artist check, not by the title alone
        assertNull(RecCheck.verify("Kesariya", "Arijit Singh", listOf(t("x", "Kesariya Tera Ishq Hai", "Pawan Singh"))))
    }

    @Test
    fun anArtistCreditedWithOthersStillMatches() {
        assertTrue(RecCheck.sameArtist("Arijit Singh", "Pritam & Arijit Singh"))
        assertTrue(RecCheck.sameArtist("Pawan Singh", "Pawan Singh"))
        assertTrue(RecCheck.sameArtist("Pritam", "Pritam, Arijit Singh"))
    }

    @Test
    fun thePlayableSongIsPickedOutOfWhatTheCatalogueReturned() {
        val rows = listOf(
            t("a", "Kesariya Tera Ishq Hai", "Arijit Singh"),
            t("b", "Kesariya", "Pritam & Arijit Singh"),
            t("c", "Kesariya (Lofi)", "Some Dj"),
        )
        assertEquals("b", RecCheck.verify("Kesariya", "Arijit Singh", rows)?.id)
    }

    @Test
    fun aMatchWithNothingPlayableIsNotCalledAHit() {
        val rows = listOf(t("a", "Some Other Song", "Someone Else"), t("", "Kesariya", "Arijit Singh"))
        assertNull("a blank id cannot be played", RecCheck.verify("Kesariya", "Arijit Singh", rows))
    }

    @Test
    fun twoRoutesThatAgreeScoreHigherThanOneLead() {
        assertTrue(RecCheck.confidence(2, agreed = true, verified = true) > 0.9f)
        assertTrue(RecCheck.confidence(1, agreed = false, verified = true) > RecCheck.confidence(1, agreed = false, verified = false))
        assertTrue("a single unverified answer is a lead, not a certainty", RecCheck.confidence(1, agreed = false, verified = false) < 0.5f)
    }

    @Test
    fun agreementNeedsBothTitleAndArtist() {
        assertTrue(RecCheck.agree("Kesariya", "Arijit Singh", "Kesariya", "Pritam & Arijit Singh"))
        assertFalse(RecCheck.agree("Kesariya", "Arijit Singh", "Kesariya", "Diljit Dosanjh"))
        assertTrue("an answer with no artist cannot contradict the title", RecCheck.agree("Kesariya", "", "Kesariya", "Arijit Singh"))
    }
}
