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

    @Test fun anEmptyTitleNeverMatches() {
        assertFalse(AltSource.matches("", "Anyone", "Some Song", "Anyone"))
        assertFalse(AltSource.matches("Song", "Artist", "", ""))
    }

    @Test fun normalisationDropsBracketsAndPunctuation() {
        assertTrue(AltSource.norm("Song (From \"Film\")") == "song")
        assertTrue(AltSource.norm("Song  -  Remix!") == "song remix")
    }
}
