package com.metrolist.music.wavy

import org.junit.Assert.*
import org.junit.Test

class LanguageGuardTest {
    private fun song(title: String, artist: String, id: String = title) = Track(id, title, artist, null, 210, null, null)

    @Test fun regionalArtists() {
        assertEquals("bhojpuri", LangGuard.lang(song("Nach Nagin Jaisan", "Raushan Rohi & Khushi Kakkar")))
        assertEquals("bhojpuri", LangGuard.lang(song("Haranawe Dhai Dhai Dabata", "Samar Singh")))
        assertEquals("haryanvi", LangGuard.lang(song("Fortuner", "Raj Mawar & Ruchika Jangid")))
        assertEquals("haryanvi", LangGuard.lang(song("Boom Shaka", "KR\$NA & Dhanda Nyoliwala")))
        assertEquals("international", LangGuard.lang(song("Shape of You", "Ed Sheeran")))
        assertEquals("hindi", LangGuard.lang(song("Tum Hi Ho", "Arijit Singh")))
        assertEquals("punjabi", LangGuard.lang(song("Softly", "Karan Aujla & Ikky")))
    }
    @Test fun explicitLanguageWinsOverSharedSinger() {
        assertEquals("tamil", LangGuard.lang(song("Nache Nache (Tamil)", "Thaman S, Nakash Aziz & Brinda")))
    }
    @Test fun chartProvenanceWinsOverSharedComposer() {
        val track = song("Endhayya Saami", "Ajay-Atul & Karthik", "chart-test")
        LangGuard.rememberChart("telugu", listOf(track))
        assertEquals("telugu", LangGuard.lang(track))
    }
    @Test fun englishAliasAndJunk() {
        assertEquals(LangGuard.canonical("English"), LangGuard.canonical("International"))
        assertFalse(LangGuard.quality(song("Photo Zoom Zoom Slowed", "Neelkamal Singh")))
        assertFalse(LangGuard.quality(song("Teaser", "Pawan Singh")))
        assertTrue(LangGuard.quality(song("Bindani", "Renuka Panwar")))
    }
    @Test fun hindiChartDoesNotKeepPunjabiHits() {
        val a = song("3 Shaukk", "Avvy Sra, Karan Aujla & Jyotica Tangri", "chart-punj-in-hindi")
        LangGuard.rememberChart("hindi", listOf(a))
        assertEquals("punjabi", LangGuard.lang(a))
        val b = song("Tu Mil Jaaye", "Arijit Singh, Madhubanti Bagchi, Sachin-Jigar & Kumaar", "chart-hindi-ok")
        LangGuard.rememberChart("hindi", listOf(b))
        assertEquals("hindi", LangGuard.lang(b))
    }

    // A fresh install has no history and no pick: the phone's own language decides, so an Indian phone opens Hindi.
    @Test fun freshInstallFollowsThePhone() {
        assertEquals(setOf("hindi"), LangGuard.localeLangs(java.util.Locale("en", "IN")))
        assertEquals(setOf("hindi"), LangGuard.localeLangs(java.util.Locale("hi", "IN")))
        assertEquals(setOf("punjabi"), LangGuard.localeLangs(java.util.Locale("pa", "IN")))
        assertEquals(setOf("tamil"), LangGuard.localeLangs(java.util.Locale("ta", "IN")))
        assertEquals(emptySet<String>(), LangGuard.localeLangs(java.util.Locale("en", "US")))
    }
}
