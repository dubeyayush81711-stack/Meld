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
    private val romanPunjabi = song("rp", "Softly", "Karan Aujla")
    private val romanBhojpuri = song("rb", "Lollipop Lagelu (Bhojpuri)", "Pawan Singh")
    private val unknown = song("u", "Falling Stars", "Unknown")
    private val ambiguous = song("d", "सपना", "Unknown")
    private val mixedScript = song("m", "हमार Dance", "Pawan Singh")
    private val inputs = listOf(hindi, punjabi, bhojpuri, english, englishWithRegionalArtist,
        romanHindi, romanPunjabi, romanBhojpuri, unknown, ambiguous, mixedScript)

    @Test fun hindiAndPunjabiRejectContaminatedPools() {
        // Simulate chart pollution. Search, curated, and history candidates face the same gate.
        LangGuard.rememberChart("hindi", inputs)
        LangGuard.rememberChart("punjabi", inputs)
        val pool = LangPool.keep(inputs, "hindi") + LangPool.keep(inputs, "punjabi")
        assertEquals(listOf("h", "p"), pool.map { it.id })
        assertEquals(pool, LangGuard.strictFilter(inputs, setOf("hindi", "punjabi")))
        assertTrue(pool.none { it.title.any { c -> c in 'A'..'Z' || c in 'a'..'z' } })
    }

    @Test fun bhojpuriRejectsMixedAndLatinEvenForBhojpuriArtists() {
        LangGuard.rememberChart("bhojpuri", inputs)
        val pool = LangPool.keep(inputs, "bhojpuri")
        assertEquals(listOf("b"), pool.map { it.id })
        val picks = SetFilter.select(SetFilter.Answer(setOf("bhojpuri"), setOf("Pawan Singh"), "", ""),
            mapOf("Pawan Singh" to inputs), inputs, inputs, emptySet())
        assertEquals(listOf("b"), picks.map { it.track.id })
        assertTrue(pool.none { it.title.any { c -> c in 'A'..'Z' || c in 'a'..'z' } })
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
