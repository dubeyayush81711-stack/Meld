package com.wavy.music.wavy

import org.junit.Assert.*
import org.junit.Test

class SetAdmissionTest {
    private val answer = SetFilter.Answer(setOf("hindi"), emptySet(), "Only bangers", "")
    private val dance = Track("abcdefghijk", "Tamma Tamma", "Bappi Lahiri", null, 230, null, null)
    private val romance = Track("bcdefghijkl", "Tum Hi Ho", "Arijit Singh", null, 230, null, null)
    private val unknown = Track("cdefghijklm", "Tu Mil Jaaye", "Arijit Singh", null, 230, null, null)
    init { LangGuard.rememberChart("hindi", listOf(dance, romance, unknown)) }

    @Test fun popularityAndRequiredMoodAreIndependentGates() {
        val pool = PoolQuality.select(listOf(PoolQuality.Evidence(romance, rank = 1),
            PoolQuality.Evidence(unknown, rank = 2), PoolQuality.Evidence(dance, rank = 3)), "hindi", 100).map { it.track }
        assertEquals(listOf(dance), SetAdmission.select(pool, answer, setOf("hindi|Dance"), emptySet()).map { it.track })
        assertTrue(SetAdmission.select(pool, answer, setOf("hindi|Romantic"), emptySet()).isEmpty())
        assertTrue(SetAdmission.select(pool, answer.copy(occasion = "Birthday"), emptySet(), emptySet()).isEmpty())
    }

    @Test fun selectedArtistAndDuplicateNeverBypassARequiredGate() {
        assertTrue(SetAdmission.select(listOf(dance), answer.copy(artists = setOf("Arijit Singh")), emptySet(), emptySet()).isEmpty())
        assertTrue(SetAdmission.select(listOf(dance), answer, emptySet(), setOf(dance.id)).isEmpty())
        assertNull(SetAdmission.mood(dance.copy(artist = "Another Artist")))
        assertFalse(SetAdmission.nightMatches("Peak", null))
    }
}
