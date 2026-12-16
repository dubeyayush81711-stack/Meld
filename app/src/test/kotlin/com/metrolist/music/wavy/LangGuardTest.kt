// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The strict language rule for a set: pick one language, get one language (Ayush, 14 Dec: "me bhojpuri ek hi select kar
 * raha but punjabi hindi auto select ho ja raha hai"). A smaller set in the right language is the correct answer.
 */
class LangGuardTest {

    private fun t(id: String, title: String, artist: String) = Track(id, title, artist, null, 200, null, null)

    private val bhojpuri = t("b1", "सइयाँ हमार", "Pawan Singh")
    private val hindi = t("h1", "तुम ही हो", "Arijit Singh")
    private val punjabi = t("p1", "ਪੰਜਾਬੀ ਗੀਤ", "Karan Aujla")
    private val unknown = t("u1", "Song 42", "Some Band")

    @Test
    fun onlyTheChosenLanguageSurvives() {
        val pool = listOf(bhojpuri, hindi, punjabi, unknown)
        val kept = LangGuard.strictFilter(pool, listOf("bhojpuri"))
        assertEquals("only the bhojpuri song", listOf("b1"), kept.map { it.id })
    }

    @Test
    fun aSongWithNoReadableLanguageIsLeftOutNotGuessedIn() {
        val kept = LangGuard.strictFilter(listOf(unknown), listOf("bhojpuri"))
        assertTrue("an unreadable song cannot be proven to be in the language", kept.isEmpty())
    }

    @Test
    fun noSelectionFailsClosed() {
        val pool = listOf(bhojpuri, hindi, punjabi, unknown)
        assertEquals(0, LangGuard.strictFilter(pool, emptyList()).size)
    }

    @Test fun anEditorialListIsTheLanguageEvidenceForASharedScript() {
        // Rajasthani shares Devanagari with Hindi: this title carries no marker of its own and the singer is not one
        // of the known Rajasthani names, so nothing inside the song can say which language it is.
        val t = Track("edtest00001", "केसरिया बालम आओ नी", "Some Folk Singer", null, 200, null, null)
        assertNull(LangGuard.verifiedLanguage(t))
        // a chart or an editorial playlist that names the language is that evidence, and only when it names one
        LangGuard.rememberChart("rajasthani", listOf(t))
        assertEquals("rajasthani", LangGuard.verifiedLanguage(t))
    }
}
