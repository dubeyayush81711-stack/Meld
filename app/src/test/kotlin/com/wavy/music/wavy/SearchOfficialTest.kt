package com.wavy.music.wavy

import com.metrolist.innertube.models.Artist
import com.metrolist.innertube.models.SongItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchOfficialTest {
    private fun song(id: String, title: String, artist: String, duration: Int? = 200) =
        SongItem(id = id, title = title, artists = listOf(Artist(artist, null)), thumbnail = "", duration = duration,
            musicVideoType = "MUSIC_VIDEO_TYPE_ATV")

    private fun titles(query: String, items: List<SongItem>) =
        SearchRank.officialOnly(query, items).map { it.title }

    @Test fun aCopyOfTheSameTitleBySomeoneElseIsHidden() {
        val items = listOf(
            song("1", "Pasoori", "Ali Sethi"),
            song("2", "Pasoori", "Nawazish Nasri"),
            song("3", "Pasoori", "Vikas Tank"),
        )
        assertEquals(listOf("Pasoori"), titles("Pasoori", items))
        assertEquals(3, items.size) // the input is untouched
    }

    @Test fun versionsAndCopyPhrasesAreHidden() {
        val items = listOf(
            song("1", "Kesariya", "Arijit Singh"),
            song("2", "Kesariya (Cover)", "Some Band"),
            song("3", "Kesariya (Sped Up)", "Arijit Singh"),
            song("4", "Kesariya (Originally Performed by Arijit Singh)", "Backing Business"),
        )
        assertEquals(listOf("Kesariya"), titles("Kesariya", items))
    }

    @Test fun aDifferentSongByAnotherArtistStays() {
        val items = listOf(
            song("1", "Kesariya", "Arijit Singh"),
            song("2", "Raataan Lambiyan", "Jubin Nautiyal"),
            song("3", "Kesariya Balam", "Mame Khan"),
        )
        val kept = titles("Kesariya", items)
        assertTrue(kept.contains("Kesariya"))
        assertTrue(kept.contains("Raataan Lambiyan"))
        assertTrue(kept.contains("Kesariya Balam"))
    }

    @Test fun aSearchWithTheArtistNameAlsoHidesTheCopy() {
        val items = listOf(
            song("1", "Kesariya", "Arijit Singh"),
            song("2", "Kesariya", "Nawazish Nasri"),
        )
        assertEquals(listOf("Kesariya"), titles("Kesariya Arijit Singh", items))
        assertEquals("1", SearchRank.officialOnly("Kesariya Arijit Singh", items).first().id)
    }

    @Test fun whenNothingOfficialIsLeftTheListIsEmptySoTheScreenCanSayWhy() {
        val items = listOf(
            song("1", "Kesariya (Cover)", "Some Band"),
            song("2", "Kesariya (Lofi Flip)", "A DJ"),
        )
        assertTrue(SearchRank.officialOnly("Kesariya", items).isEmpty())
    }

    @Test fun theFilterIsOffUntilHeTurnsItOn() {
        // nothing stored means off; turning it on is a stored preference the app reads on the next open
        assertFalse(SearchRank.official())
        SearchRank.setOfficial(true)
        SearchRank.setOfficial(false)
    }
}
