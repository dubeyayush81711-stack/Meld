package com.wavy.music.wavy

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The second source may only be used when the song really is the same song. */
class AltSourceTest {
    @Test fun theSameSongWithADifferentSuffixMatches() {
        assertTrue(AltSource.matches("Ucha Lamba Kad", "Anand Raj Anand", "Ucha Lamba Kad", "Anand Raj Anand"))
        assertTrue(AltSource.matches("Ucha Lamba Kad (From \"Welcome To The Jungle\")", "Anand Raj Anand", "Ucha Lamba Kad", "Anand Raj Anand, Akshay"))
    }

    @Test fun aDifferentSongNeverMatches() {
        assertFalse(AltSource.matches("Kesariya", "Arijit Singh", "Kesariya Balam", "Someone Else"))
        assertFalse(AltSource.matches("Tum Hi Ho", "Arijit Singh", "Tum Hi Ho", "A R Rahman"))
    }

    @Test fun aFragmentOfALongVideoTitleIsNotTheSameSong() {
        // his own diag log, 16 Dec: the wanted artist was blank, so the title alone decided, and the catalogue's
        // "Aaja Baby" was accepted for a much longer upload title
        assertFalse(AltSource.matches("Aaja Baby Seat Pe | Tu Gaddi Ghani Bhagava Hai | Vikram, Khushi Baliyan | New Haryanvi Song 2022", "", "Aaja Baby", "Nakash Aziz - Aaja Baby"))
        // with an artist to compare, a title word repeated in the credit is still not an artist name
        assertFalse(AltSource.matches("Tum Hi Ho", "Arijit Singh", "Tum Hi Ho", "Mithoon - Tum Hi Ho"))
        // the real singer in the credit still matches
        assertTrue(AltSource.matches("Tum Hi Ho", "Arijit Singh", "Tum Hi Ho", "Arijit Singh - Tum Hi Ho"))
    }

    @Test fun theLengthHasToAgreeWithinEightSeconds() {
        assertTrue(AltSource.durationOk(166, 170_000L))
        assertFalse(AltSource.durationOk(200, 166_000L))
    }

    @Test fun anEmptyTitleNeverMatches() {
        assertFalse(AltSource.matches("", "Anyone", "Some Song", "Anyone"))
        assertFalse(AltSource.matches("Song", "Artist", "", ""))
    }

    @Test fun normalisationDropsBracketsAndPunctuation() {
        assertTrue(AltSource.norm("Song (From \"Film\")") == "song")
        assertTrue(AltSource.norm("Song  -  Remix!") == "song remix")
    }
}
