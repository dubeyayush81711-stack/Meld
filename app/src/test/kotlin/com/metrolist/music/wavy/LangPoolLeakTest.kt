package com.wavy.music.wavy

import org.junit.Assert.*
import org.junit.Test

class LangPoolLeakTest {
    private fun song(id: String, title: String, artist: String) = Track(id, title, artist, null, 220, null, null)
    private val hindi = song("h", "तुम ही हो", "Arijit Singh")
    private val punjabi = song("p", "ਪਿਆਰ ਦਾ ਗੀਤ", "Karan Aujla")
    private val bhojpuri = song("b", "हमार सइयाँ", "Pawan Singh")
    private val english = song("e", "Shape of You", "Ed Sheeran")
    private val englishWithRegionalArtist = song("ea", "Dance Tonight", "Pawan Singh")
    private val romanHindi = song("rh", "Tum Hi Ho", "Arijit Singh")
    private val romanPunjabi = song("rp", "Kudi Punjab Di", "Karan Aujla")
    private val romanBhojpuri = song("rb", "Lollipop Lagelu (Bhojpuri)", "Pawan Singh")
    private val unknown = song("u", "Falling Stars", "Unknown")
    private val ambiguous = song("d", "सपना", "Unknown")
    private val mixedScript = song("m", "हमार Dance", "Pawan Singh")
    private val inputs = listOf(hindi, punjabi, bhojpuri, english, englishWithRegionalArtist,
        romanHindi, romanPunjabi, romanBhojpuri, unknown, ambiguous, mixedScript)

    @Test fun hindiAndPunjabiKeepRomanizedSongsButRejectEnglishAndUnknown() {
        LangGuard.rememberChart("hindi", listOf(english, englishWithRegionalArtist, romanHindi))
        LangGuard.rememberChart("punjabi", listOf(english, romanPunjabi))
        val pool = LangPool.keep(inputs, "hindi") + LangPool.keep(inputs, "punjabi")
        assertEquals(listOf("h", "rh", "p", "rp"), pool.map { it.id })
        assertEquals(setOf("h", "rh", "p", "rp"), LangGuard.strictFilter(inputs, setOf("hindi", "punjabi")).map { it.id }.toSet())
    }

    @Test fun bhojpuriKeepsRomanizedSongsWithoutAdmittingEnglishByAKnownArtist() {
        LangGuard.rememberChart("bhojpuri", listOf(english, englishWithRegionalArtist, romanBhojpuri))
        val pool = LangPool.keep(inputs, "bhojpuri")
        assertEquals(listOf("b", "rb"), pool.map { it.id })
        val picks = SetFilter.select(SetFilter.Answer(setOf("bhojpuri"), setOf("Pawan Singh"), "", ""),
            mapOf("Pawan Singh" to inputs), inputs, inputs, emptySet())
        assertEquals(listOf("b", "rb"), picks.map { it.track.id })
    }

    @Test fun internationalChartEvidenceCannotBeOverwrittenByARegionalChart() {
        val crossover = song("cross-listed", "Kudi Punjab Di", "Karan Aujla")
        LangGuard.rememberChart("international", listOf(crossover))
        LangGuard.rememberChart("punjabi", listOf(crossover))
        assertFalse(LangGuard.eligible(crossover, setOf("punjabi")))
        assertTrue(LangGuard.eligible(crossover, setOf("english")))
    }

    @Test fun englishNeedsExplicitOptInAndAnExactRegionalSelectionWinsOverMixed() {
        assertFalse(LangGuard.eligible(english, emptySet()))
        assertFalse(LangGuard.eligible(english, setOf("any")))
        assertFalse(LangGuard.eligible(english, setOf("any", "hindi")))
        assertTrue(LangGuard.eligible(english, setOf("hindi", "English")))
        assertFalse(LangGuard.eligible(punjabi, setOf("any", "hindi")))
        assertFalse(LangGuard.eligible(song("tl", "తెలుగు పాట", "Artist"), setOf("tamil")))
    }
}
