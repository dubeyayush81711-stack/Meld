package com.wavy.music.wavy

import org.junit.Assert.*
import org.junit.Test

class PoolQualityTest {
    private fun song(id: Int, title: String = "तुम ही हो $id", artist: String = "Arijit Singh") =
        Track(id.toString().padStart(11, '0'), title, artist, null, 200, null, null)

    @Test fun onlyTrackLevelProofAdmitsASong() {
        val chart = song(1)
        val curated = song(2)
        val search = song(3)
        val badId = song(4).copy(id = "not-an-id")
        val foreign = song(5, "Shape of You", "Ed Sheeran")
        val output = PoolQuality.select(listOf(PoolQuality.Evidence(chart, rank = 1),
            PoolQuality.Evidence(curated, curated = true), PoolQuality.Evidence(search),
            PoolQuality.Evidence(song(6), rank = 101), PoolQuality.Evidence(badId, rank = 2), PoolQuality.Evidence(foreign, rank = 3)), "hindi", 100)
        assertEquals(listOf(chart, curated), output.map { it.track })
    }

    @Test fun aTopHundredPositionIsAProvenHitButAChartRowBelowItIsNot() {
        val inside = song(1)
        val edge = song(2)
        val outside = song(3)
        val output = PoolQuality.select(listOf(PoolQuality.Evidence(inside, rank = 50), PoolQuality.Evidence(edge, rank = 100),
            PoolQuality.Evidence(outside, rank = 101)), "hindi", 100)
        assertEquals(listOf(inside, edge), output.map { it.track })
    }

    @Test fun countsChartAndCuratedOnceAndNeverAllowsMoreThanFourFromOneArtist() {
        val top = song(1)
        val tracks = listOf(PoolQuality.Evidence(top, rank = 2), PoolQuality.Evidence(top, curated = true)) +
            (2..10).map { PoolQuality.Evidence(song(it), rank = it + 2) } +
            PoolQuality.Evidence(song(11, artist = "Sonu Nigam"), rank = 20) +
            PoolQuality.Evidence(top.copy(id = "ABCDEFGHIJK"), rank = 25)
        val output = PoolQuality.select(tracks, "hindi", 100)
        assertEquals(5, output.size)
        assertEquals(4, output.count { it.track.artist == "Arijit Singh" })
        assertTrue(output.first().curated)
        assertEquals(2, output.first().rank)
    }

    @Test fun repeatListeningSeparatesComparableTracksAndWeakPoolsStayHidden() {
        val a = song(1)
        val b = song(2)
        val ranked = PoolQuality.select(listOf(PoolQuality.Evidence(a, rank = 49), PoolQuality.Evidence(b, rank = 50)), "hindi", 100) {
            if (it.id == a.id) PoolQuality.Listens(skips = 3) else PoolQuality.Listens(completions = 3)
        }
        assertEquals(b, ranked.first().track)
        assertTrue(LangPool.offered(ranked.map { it.track }).isEmpty())
    }

    @Test fun searchResultDoesNotBecomeCuratedWithoutMatchingTheSeed() {
        val wrongArtist = song(1, "Tum Hi Ho", "Sonu Nigam")
        val wrongTrack = song(2, "Tum Hi Ho (Reprise)")
        val match = song(3, "Tum Hi Ho")
        assertNull(PoolQuality.matchCurated("Tum Hi Ho - Arijit Singh", listOf(wrongArtist, wrongTrack), "hindi"))
        assertEquals(match, PoolQuality.matchCurated("Tum Hi Ho - Arijit Singh", listOf(wrongArtist, wrongTrack, match), "hindi"))
    }
}
