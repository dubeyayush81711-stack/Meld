package com.wavy.music.recognition

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class RecognitionMatcherTest {
    private fun candidate(
        id: String,
        title: String,
        vararg artists: String,
    ) = RecognitionCandidate(id = id, title = title, artists = artists.toList())

    @Test
    fun `collaboration artist joined with X matches split catalogue artists`() {
        // Recognised as one artist string, catalogue credits two artists.
        val target = RecognitionTarget(title = "Sapphire", artist = "JAILSON X SON")
        val result = candidate("v1", "Sapphire", "Jailson", "Son")

        // Both artists are credited, so the artist side is a full 100 on top of an exact title.
        assertEquals(200, RecognitionMatcher.score(target, result))
    }

    @Test
    fun `collaboration artist joined with ampersand matches split catalogue artists`() {
        val target = RecognitionTarget(title = "Kesariya", artist = "Arijit Singh & Pritam")
        val result = candidate("v1", "Kesariya", "Arijit Singh", "Pritam")

        assertEquals(200, RecognitionMatcher.score(target, result))
    }

    @Test
    fun `featured artist inside the title still matches the main artist credit`() {
        val target = RecognitionTarget(title = "Kesariya", artist = "Arijit Singh")
        val result = candidate("v1", "Kesariya (feat. Pritam)", "Arijit Singh")

        // Title matches once the feature annotation is stripped (80), artist exactly (100).
        assertEquals(180, RecognitionMatcher.score(target, result))
    }

    @Test
    fun `official audio annotation in the catalogue title matches the bare title`() {
        val target = RecognitionTarget(title = "Kesariya", artist = "Arijit Singh")
        val result = candidate("v1", "Kesariya (Official Audio)", "Arijit Singh")

        assertEquals(180, RecognitionMatcher.score(target, result))
    }

    @Test
    fun `lyric video annotation in the catalogue title matches the bare title`() {
        val target = RecognitionTarget(title = "Tum Hi Ho", artist = "Arijit Singh")
        val result = candidate("v1", "Tum Hi Ho (Lyric Video)", "Arijit Singh")

        assertEquals(180, RecognitionMatcher.score(target, result))
    }

    @Test
    fun `topic channel artist name matches the plain artist`() {
        val target = RecognitionTarget(title = "Kesariya", artist = "Arijit Singh")
        val result = candidate("v1", "Kesariya", "Arijit Singh - Topic")

        assertEquals(200, RecognitionMatcher.score(target, result))
    }

    @Test
    fun `artist and title video naming matches the recognised track`() {
        val target = RecognitionTarget(title = "Kesariya", artist = "Arijit Singh")
        val result = candidate("v1", "Arijit Singh - Kesariya (Official Video)", "Arijit Singh")

        assertEquals(160, RecognitionMatcher.score(target, result))
    }

    @Test
    fun `same title by another artist is not a match`() {
        val target = RecognitionTarget(title = "Kesariya", artist = "Arijit Singh")
        val result = candidate("v1", "Kesariya", "Neha Kakkar")

        assertEquals(0, RecognitionMatcher.score(target, result))
    }

    @Test
    fun `a remix is not the recognised recording`() {
        val target = RecognitionTarget(title = "Kesariya", artist = "Arijit Singh")
        val result = candidate("v1", "Kesariya (Remix)", "Arijit Singh")

        assertEquals(0, RecognitionMatcher.score(target, result))
    }

    @Test
    fun `a live version is not the recognised recording`() {
        val target = RecognitionTarget(title = "Kesariya", artist = "Arijit Singh")
        val result = candidate("v1", "Kesariya (Live)", "Arijit Singh")

        assertEquals(0, RecognitionMatcher.score(target, result))
    }

    @Test
    fun `different clean explicit version is not a match`() {
        val target = RecognitionTarget(title = "Bandana (Explicit)", artist = "Arijit Singh")
        val result = candidate("v1", "Arijit Singh - Bandana (Clean)", "Arijit Singh")

        assertEquals(0, RecognitionMatcher.score(target, result))
    }

    @Test
    fun `matching clean explicit version is a match`() {
        val target = RecognitionTarget(title = "Bandana (Explicit)", artist = "Arijit Singh")
        val result = candidate("v1", "Arijit Singh - Bandana (Explicit)", "Arijit Singh")

        // Title comes from the video half of "Artist - Title" (70), artist exactly (100).
        assertEquals(170, RecognitionMatcher.score(target, result))
    }

    @Test
    fun `best match skips a cover and picks the recognised artist`() {
        val target = RecognitionTarget(title = "Kesariya", artist = "Arijit Singh")
        val candidates =
            listOf(
                candidate("cover", "Kesariya", "Some Cover Band"),
                candidate("right", "Kesariya (Official Audio)", "Arijit Singh"),
                candidate("other", "Kesariya", "Neha Kakkar"),
            )

        val best = RecognitionMatcher.bestMatch(target, candidates)

        assertNotNull(best)
        assertEquals("right", best?.id)
    }

    @Test
    fun `best match returns null when nothing matches`() {
        val target = RecognitionTarget(title = "Kesariya", artist = "Arijit Singh")
        val candidates =
            listOf(
                candidate("cover", "Kesariya", "Some Cover Band"),
                candidate("other", "Channa Mereya", "Arijit Singh"),
            )

        assertNull(RecognitionMatcher.bestMatch(target, candidates))
    }

    @Test
    fun `blank target never matches`() {
        val target = RecognitionTarget(title = "", artist = "")
        val result = candidate("v1", "Kesariya", "Arijit Singh")

        assertEquals(0, RecognitionMatcher.score(target, result))
    }
}
