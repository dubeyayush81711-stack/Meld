package com.wavy.music.wavy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtistAliasTest {
    @Test fun tamilNameAnswersToItsLatinSpelling() {
        val name = "இளையராஜா"
        assertTrue(ArtistAlias.matches("ilaiyaraja", name))
        assertTrue(ArtistAlias.matches("Ilaiyaraaja", name))
        assertTrue(ArtistAlias.matches("ilayaraja", name))
        // and the other way round: a query in the stored script still finds it
        assertTrue(ArtistAlias.matches("இளையராஜா", name))
    }

    @Test fun anirudhAgainstTamilScript() {
        assertTrue(ArtistAlias.matches("anirudh", "அனிருத்"))
        assertTrue(ArtistAlias.matches("Anirudh Ravichander", "அனிருத் ரவிச்சந்தர்"))
    }

    @Test fun sidSriramAgainstTeluguScript() {
        assertTrue(ArtistAlias.matches("sid sriram", "సిద్ శ్రీరాం"))
        assertTrue(ArtistAlias.matches("sidsriram", "సిద్ శ్రీరాం"))
    }

    @Test fun deviSriPrasadAgainstTeluguScript() {
        assertTrue(ArtistAlias.matches("devi sri prasad", "దేవి శ్రీ ప్రసాద్"))
    }

    @Test fun shreyaGhoshalAgainstBengaliScript() {
        assertTrue(ArtistAlias.matches("shreya ghoshal", "শ্রেয়া ঘোষাল"))
        assertTrue(ArtistAlias.matches("shreya", "শ্রেয়া ঘোষাল"))
    }

    @Test fun pawanSinghAgainstDevanagari() {
        assertTrue(ArtistAlias.matches("pawan singh", "पवन सिंह"))
        assertTrue(ArtistAlias.matches("pawan", "पवन सिंह"))
    }

    @Test fun vijayPrakashAgainstKannadaScript() {
        assertTrue(ArtistAlias.matches("vijay prakash", "ವಿಜಯ್ ಪ್ರಕಾಶ್"))
    }

    @Test fun vineethSreenivasanAgainstMalayalamScript() {
        assertTrue(ArtistAlias.matches("vineeth sreenivasan", "വിനീത് ശ്രീനിവാസൻ"))
    }

    @Test fun aDifferentArtistIsNotAMatch() {
        assertFalse(ArtistAlias.matches("arijit singh", "இளையராஜா"))
        assertFalse(ArtistAlias.matches("pawan singh", "శ్రేయా ఘోషల్"))
    }

    @Test fun latinNamesKeepWorkingTheWayTheyDid() {
        assertTrue(ArtistAlias.matches("arijit", "Arijit Singh"))
        assertTrue(ArtistAlias.matches("Singh", "Arijit Singh"))
        assertTrue(ArtistAlias.matches("", "Anyone"))
    }

    @Test fun theLatinReadingIsReadable() {
        // not a claim of perfect romanization, just that it is the name and not noise
        assertEquals("ilaiyaraja", ArtistAlias.latin("இளையராஜா").replace("aa", "a"))
        assertTrue(ArtistAlias.latin("पवन सिंह").startsWith("pavan"))
        assertTrue(ArtistAlias.native("పవన్"))
        assertFalse(ArtistAlias.native("Arijit Singh"))
    }
}
