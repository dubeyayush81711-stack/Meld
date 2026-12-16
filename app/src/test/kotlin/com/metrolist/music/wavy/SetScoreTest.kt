package com.wavy.music.wavy

import org.junit.Assert.*
import org.junit.Test

class SetScoreTest {
    private fun song(i: Int, artist: String = "Artist $i") =
        Track("scoretest0$i", "तुम ही हो $i", artist, null, 200, null, null)

    @Test fun aFamousSongWithGoodTasteBeatsAFamousSongHeSkips() {
        val loved = SetScore.Signals(fame = 0.9, mood = 1.0, plays = 8, skips = 0, completions = 7, daysSince = 30.0)
        val skipped = SetScore.Signals(fame = 0.9, mood = 1.0, plays = 6, skips = 1, completions = 0, daysSince = 30.0)
        assertTrue(SetScore.score(loved) > SetScore.score(skipped))
    }

    @Test fun moodEvidenceIsWorthMoreThanAFreshnessBonus() {
        val matched = SetScore.Signals(fame = 0.5, mood = 1.0, daysSince = 8.0)
        val unmatched = SetScore.Signals(fame = 0.5, mood = 0.0, daysSince = null)
        assertTrue(SetScore.score(matched) > SetScore.score(unmatched))
    }

    @Test fun aSongHeKeptSkippingStopsComingBack() {
        val twice = SetScore.Signals(fame = 1.0, mood = 1.0, plays = 4, skips = 2, completions = 0, daysSince = 10.0)
        assertTrue(SetScore.blocked(twice))
        assertFalse("finished once in between, so it is not written off", SetScore.blocked(twice.copy(completions = 1)))
        assertFalse("ten days is past the fortnight rule only when it never finished", SetScore.blocked(twice.copy(daysSince = 20.0)))
        val thrice = SetScore.Signals(fame = 1.0, mood = 1.0, plays = 6, skips = 3, completions = 2, daysSince = 20.0)
        assertTrue(SetScore.blocked(thrice))
        assertFalse(SetScore.blocked(thrice.copy(daysSince = 40.0)))
    }

    @Test fun nothingRepeatsInsideAWeek() {
        assertTrue(SetScore.blocked(SetScore.Signals(fame = 1.0, mood = 1.0, plays = 9, skips = 0, completions = 9, daysSince = 6.9)))
        assertFalse(SetScore.blocked(SetScore.Signals(fame = 1.0, mood = 1.0, plays = 9, skips = 0, completions = 9, daysSince = 7.1)))
    }

    @Test fun aChartPositionDecidesHowFamousASongIs() {
        val top = song(1)
        val deep = song(2)
        val curated = song(3)
        PoolQuality.select(listOf(PoolQuality.Evidence(top, rank = 1), PoolQuality.Evidence(deep, rank = 90),
            PoolQuality.Evidence(curated, curated = true)), "hindi", 100)
        assertEquals(1.0, SetScore.fameOf(top), 0.001)
        assertTrue(SetScore.fameOf(deep) < 0.2)
        assertEquals(1.0, SetScore.fameOf(curated), 0.001)
    }

    @Test fun aSetNeverRepeatsAnArtistMoreThanTwiceOrRepeatsItself() {
        val tracks = (1..9).map { i -> song(i, artist = "Singer " + (i % 3)) }
        LangGuard.rememberChart("hindi", tracks)
        val answer = SetFilter.Answer(setOf("hindi"), emptySet(), "", "")
        val result = SetAdmission.select(tracks, answer, emptySet(), emptySet(), emptyMap(), emptyMap())
        assertEquals("three artists, two songs each", 6, result.cues.size)
        assertEquals(2, result.cues.count { QueueSeed.artistKey(it.track.artist) == QueueSeed.artistKey("Singer 0") })
        assertEquals(2, SetScore.artistCap(9))
        assertEquals(3, SetScore.artistCap(30))
    }

    @Test fun everyFifthSlotGoesToSomethingHeHasNeverHeard() {
        val tracks = (1..10).map { i -> song(i) }
        LangGuard.rememberChart("hindi", tracks)
        val answer = SetFilter.Answer(setOf("hindi"), emptySet(), "", "")
        // eight songs he knows well, two he has never heard: the fifth slot must be one of the new ones
        val heard = tracks.take(8).associate { it.id to SetScore.Signals(fame = 0.9, mood = 0.0, plays = 5, completions = 5, daysSince = 30.0) }
        val signals: (Track) -> SetScore.Signals = { t -> heard[t.id] ?: SetScore.Signals(fame = 0.4, mood = 0.0, daysSince = null) }
        val result = SetAdmission.select(tracks, answer, emptySet(), emptySet(), emptyMap(), emptyMap(), signals)
        assertEquals(10, result.cues.size)
        assertTrue("the fifth song is one he has not heard", result.cues[4].track in tracks.takeLast(2))
        assertFalse("the first four are the songs he knows", result.cues.take(4).any { it.track in tracks.takeLast(2) })
    }

    @Test fun theReasonOnARowSaysWhyItIsThere() {
        val why = SetScore.why(SetScore.Signals(fame = 1.0, mood = 1.0, plays = 4, skips = 0, completions = 3,
            liked = true, added = true, sameHour = true, daysSince = 30.0), "playlist and audio match")
        assertTrue(why.contains("Curated hit"))
        assertTrue(why.contains("playlist and audio match"))
        assertTrue(why.contains("finished 3 times"))
        assertTrue(why.contains("liked"))
        assertTrue(why.contains("on your playlist"))
        assertTrue(why.contains("your hour"))
        assertTrue(SetScore.why(SetScore.Signals(fame = 0.4, mood = 0.0), "").contains("new for you"))
    }

    @Test fun aartiIsItsOwnKindAndOnlyAPlaylistCanProveIt() {
        assertEquals("aarti", SetAdmission.key("Aarti / Bhakti"))
        assertEquals("aarti", SetAdmission.key("aarti"))
        assertEquals("aarti", SetAdmission.key("Bhakti"))
        // a devotional song with audio but no devotional list is not admitted: the mood is semantic, like a wedding
        val tracks = (1..6).map { i -> song(i) }
        LangGuard.rememberChart("hindi", tracks)
        val profiles = tracks.associate { it.id to SetAdmission.Profile(120.0, 0.20, 0.40) }
        val answer = SetFilter.Answer(setOf("hindi"), emptySet(), "", "").copy(occasion = "Aarti / Bhakti")
        assertTrue(SetAdmission.select(tracks, answer, emptySet(), emptySet(), profiles, emptyMap()).cues.isEmpty())
        val listed = mapOf(("hindi" to "aarti") to tracks.take(4).map { it.id }.toSet())
        val result = SetAdmission.select(tracks, answer, emptySet(), emptySet(), profiles, listed)
        assertEquals(4, result.cues.size)
        assertEquals(3, result.tier)
    }

    @Test fun tempoClassFoldsHalfAndDoubleTimeIntoOneGroove() {
        assertEquals(SetScore.tempoClass(72.0), SetScore.tempoClass(144.0))
        assertEquals(SetScore.tempoClass(90.0), SetScore.tempoClass(180.0))
        assertNull(SetScore.tempoClass(null))
        assertNull(SetScore.tempoClass(0.0))
        // two songs 30 BPM apart in the same octave are far apart, which is what the queue needs to see
        assertTrue(kotlin.math.abs(SetScore.tempoClass(120.0)!! - SetScore.tempoClass(150.0)!!) >= 30)
    }
}
