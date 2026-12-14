package com.wavy.music.wavy

import org.junit.Assert.*
import org.junit.Test

/**
 * The rule Ayush cares about most (Main, 14 Dec): unless he picks English or international, no English or international
 * song may reach a set. A song whose language cannot be established does not go in either: the gate fails closed.
 */
class SetLanguageLeakTest {
    private fun song(id: String, title: String, artist: String) = Track(id, title, artist, null, 220, null, null)
    private val hindi = song("h", "तुम ही हो", "Arijit Singh")
    private val punjabi = song("p", "ਪਿਆਰ ਦਾ ਗੀਤ", "Karan Aujla")
    private val romanHindi = song("rh", "Tum Hi Ho", "Arijit Singh")
    private val romanPunjabi = song("rp", "Kudi Punjab Di", "Karan Aujla")
    private val english = song("e", "Shape of You", "Ed Sheeran")
    private val englishByRegionalArtist = song("ea", "Dance Tonight", "Karan Aujla")
    private val unknown = song("u", "Falling Stars", "Somebody")

    @Test fun aHindiAndPunjabiSetCarriesNoEnglishAndNothingUnclassified() {
        // the chart is what makes a romanised title provable: without it the guard has no positive evidence
        LangGuard.rememberChart("hindi", listOf(hindi, romanHindi, english))
        LangGuard.rememberChart("punjabi", listOf(punjabi, romanPunjabi, englishByRegionalArtist))
        val all = listOf(hindi, punjabi, romanHindi, romanPunjabi, english, englishByRegionalArtist, unknown)
        val picks = SetFilter.select(
            SetFilter.Answer(setOf("hindi", "punjabi"), emptySet<String>(), "", ""),
            emptyMap(), all, all, emptySet(),
        )
        assertTrue("a Hindi and Punjabi set must still have songs in it", picks.isNotEmpty())
        val ids = picks.map { it.track.id }
        assertFalse("a known English song reached the set: " + ids, ids.contains("e"))
        assertFalse("an English song by a regional artist reached the set: " + ids, ids.contains("ea"))
        assertFalse("a song with no readable language reached the set: " + ids, ids.contains("u"))
        picks.forEach { assertNotEquals("international", LangGuard.verifiedLanguage(it.track)) }
    }

    @Test fun theSameSetDropsEnglishWhenTheSelectionIsWidenedToMixed() {
        LangGuard.rememberChart("hindi", listOf(hindi, romanHindi, english))
        val picks = SetFilter.select(
            SetFilter.Answer(setOf("any", "hindi"), emptySet<String>(), "", ""),
            emptyMap(), listOf(hindi, romanHindi, english), listOf(hindi, romanHindi, english), emptySet(),
        )
        assertFalse(picks.any { it.track.id == "e" })
    }
}
