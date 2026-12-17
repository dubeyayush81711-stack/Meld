package com.wavy.music.wavy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchRankTest {
    private fun row(title: String, artists: String, position: Int, duration: Int? = 200,
                    official: Boolean = true, views: Long? = null) =
        SearchRank.Row(title, artists, duration, official, views, position)

    private fun titles(query: String, rows: List<SearchRank.Row>) =
        SearchRank.order(query, rows).map { rows[it].title }

    @Test fun theExactTitleByTheExactArtistLeadsHoweverDeepItSat() {
        val rows = listOf(
            row("Tum Hi Ho (Lofi Flip)", "Some DJ", 0),
            row("Hum Hi Hum", "Other Singer", 1),
            row("Tum Hi Ho", "Arijit Singh", 2),
            row("Tum Hi Ho (Cover)", "Random Uploader", 3),
        )
        val order = titles("Tum Hi Ho Arijit Singh", rows)
        assertEquals("Tum Hi Ho", order.first())
        assertEquals("Tum Hi Ho (Cover)", order.last())
    }

    @Test fun anArtistWrittenWithAnXStillMatches() {
        // "JAILSON X SON" is one artist written two ways, not a title and an artist
        val rows = listOf(
            row("Some Unrelated Song", "Nobody", 0),
            row("Midnight", "Jailson x Son", 1),
        )
        assertEquals(listOf("Midnight", "Some Unrelated Song"), titles("JAILSON X SON", rows))
    }

    @Test fun officialAudioAndFilmAnnotationsDoNotBreakAnExactTitle() {
        val rows = listOf(
            row("Kesariya (From \"Brahmastra\")", "Pritam, Arijit Singh", 0),
            row("Kesariya", "Arijit Singh", 1),
            row("Kesariya (Cover)", "Cover Crew", 2),
        )
        // both of the exact ones are class 1 or 0, the cover is last; the annotated one is not pushed down for its bracket
        val order = titles("Kesariya Arijit Singh", rows)
        assertEquals("Kesariya", order.first())
        assertTrue(order.indexOf("Kesariya (From \"Brahmastra\")") < order.indexOf("Kesariya (Cover)"))
    }

    @Test fun aCoverWithTheExactTitleIsStillLast() {
        val rows = listOf(
            row("Kesariya (Cover)", "Some Band", 0),
            row("Kesariya", "Arijit Singh", 1),
            row("Unrelated", "Nobody", 2),
        )
        assertEquals("Kesariya", titles("Kesariya", rows).first())
        assertEquals("Kesariya (Cover)", titles("Kesariya", rows).last())
    }

    @Test fun aSpedUpVersionIsLastEvenWhenItsTitleIsExact() {
        val rows = listOf(
            row("Kesariya (Sped Up)", "Arijit Singh", 0),
            row("Kesariya", "Arijit Singh", 1),
        )
        assertEquals(listOf("Kesariya", "Kesariya (Sped Up)"), titles("Kesariya", rows))
    }

    @Test fun aTypoStillFindsTheSongAndKeepsTheSourceOrderForTheRest() {
        val rows = listOf(
            row("Kesariya", "Arijit Singh", 0),
            row("Kesariya Tera Ishq", "Pritam", 1),
            row("Unrelated Thing", "Nobody", 2),
        )
        val order = titles("kesariyaa", rows)
        assertEquals("Kesariya", order.first())
        // the unrelated row is still there, at the end, not dropped
        assertEquals(3, order.size)
        assertEquals("Unrelated Thing", order.last())
    }

    @Test fun nothingIsEverDroppedAndTheOrderIsStable() {
        val rows = listOf(
            row("A", "One", 0), row("A", "Two", 1), row("B", "One", 2), row("A (Remix)", "One", 3),
            row("C", "Three", 4), row("A", "One", 5),
        )
        val once = SearchRank.order("A One", rows)
        val twice = SearchRank.order("A One", rows)
        assertEquals(once, twice)
        assertEquals(rows.indices.toSet(), once.toSet())
        assertEquals(rows.size, once.size)
    }

    @Test fun officialAndViewsBreakTiesInsideTheSameClass() {
        val rows = listOf(
            row("Kesariya", "Arijit Singh", 0, official = false),
            row("Kesariya", "Arijit Singh", 1, official = true, views = 100),
            row("Kesariya", "Arijit Singh", 2, official = true, views = 900),
        )
        val order = SearchRank.order("Kesariya Arijit Singh", rows)
        assertEquals(listOf(2, 1, 0), order)
    }

    @Test fun anArtistOnlyQueryRanksThatArtistFirst() {
        val rows = listOf(
            row("Song By Someone", "Someone Else", 0),
            row("Their Song", "Diljit Dosanjh", 1),
        )
        assertEquals(listOf(1, 0), SearchRank.order("Diljit Dosanjh", rows))
    }
}
