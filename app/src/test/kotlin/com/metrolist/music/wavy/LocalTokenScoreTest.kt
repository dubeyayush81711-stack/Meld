package com.metrolist.music.wavy

import org.junit.Assert.assertEquals
import org.junit.Test

class LocalTokenScoreTest {

    @Test
    fun `multi-word query matches in any order`() {
        assertEquals(1, localTokenScore("ho tum", "Tum Hi Ho", "Aashiqui 2"))
    }

    @Test
    fun `words can split across title and artist`() {
        assertEquals(1, localTokenScore("kesariya arijit", "Kesariya", "Arijit Singh"))
    }

    @Test
    fun `missing word scores zero`() {
        assertEquals(0, localTokenScore("tum bin jaa", "Tum Hi Ho", "Aashiqui 2"))
    }

    @Test
    fun `single word stays with substring rules`() {
        assertEquals(0, localTokenScore("kesariya", "Kesariya", "Arijit Singh"))
    }

    @Test
    fun `empty query scores zero`() {
        assertEquals(0, localTokenScore("", "Kesariya", "Arijit Singh"))
        assertEquals(0, localTokenScore("   ", "Kesariya", "Arijit Singh"))
    }

    @Test
    fun `case and accents are folded`() {
        assertEquals(1, localTokenScore("BEYONCE halo", "Halo", "Beyoncé"))
    }
}
