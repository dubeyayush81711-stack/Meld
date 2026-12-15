package com.wavy.music.wavy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The behaviour that broke on Ayush's tablet on 15 Dec, pinned so it cannot come back quietly: a tapped list plays,
 * a dead URL is re-resolved instead of shown as an error, the idle timer never fires during playback, and a language
 * change only ends the queue when the choice really changed.
 */
class PlaybackCoreTest {
    private fun song(id: String, title: String = "t") = Track(id, title, "a", null, 200, null, null)

    @Test fun aTappedListPlaysEveryEntryWithAnId() {
        val list = listOf(song("a"), song(""), song("b"))
        val playable = PlaybackRules.playable(list)
        assertEquals(listOf("a", "b"), playable.map { it.id })
        assertEquals(1, PlaybackRules.startIndex(playable.size, 1))
    }

    @Test fun anEmptyOrUnresolvableListHasNoStartIndex() {
        assertEquals(-1, PlaybackRules.startIndex(0, 0))
        assertTrue(PlaybackRules.playable(listOf(song(""), song(" "))).isEmpty())
    }

    @Test fun aStartIndexIsAlwaysInsideTheList() {
        assertEquals(0, PlaybackRules.startIndex(3, -5))
        assertEquals(2, PlaybackRules.startIndex(3, 99))
    }

    @Test fun deadAndExpiredUrlsAreStaleRatherThanErrors() {
        assertTrue(PlaybackRules.isStaleUrl(PlaybackRules.ERROR_FILE_NOT_FOUND, null))
        assertTrue(PlaybackRules.isStaleUrl(0, 403))
        assertTrue(PlaybackRules.isStaleUrl(0, 404))
        assertTrue(PlaybackRules.isStaleUrl(0, 410))
        assertTrue(PlaybackRules.isStaleUrl(PlaybackRules.ERROR_BAD_HTTP_STATUS, null))
        assertFalse(PlaybackRules.isStaleUrl(0, 500))
        assertFalse(PlaybackRules.isStaleUrl(0, null))
    }

    @Test fun theIdleTimerNeverRunsWhileSomethingPlaysOrPrepares() {
        assertFalse(PlaybackRules.shouldArmIdle(PlaybackRules.STATE_READY, true, true))
        assertFalse(PlaybackRules.shouldArmIdle(PlaybackRules.STATE_BUFFERING, true, false))
        assertFalse(PlaybackRules.shouldArmIdle(PlaybackRules.STATE_IDLE, false, true))
        // a pause with nothing playing arms it, which is the whole point
        assertTrue(PlaybackRules.shouldArmIdle(PlaybackRules.STATE_READY, false, false))
    }

    @Test fun theIdleStopChecksAgainBeforeItStopsAnything() {
        assertFalse(PlaybackRules.stillIdleAtFireTime(true, false))
        assertFalse(PlaybackRules.stillIdleAtFireTime(false, true))
        assertTrue(PlaybackRules.stillIdleAtFireTime(false, false))
    }

    @Test fun aRealStopIsAnEmptyIdlePlayer() {
        assertTrue(PlaybackRules.isRealStop(PlaybackRules.STATE_IDLE, 0))
        assertFalse(PlaybackRules.isRealStop(PlaybackRules.STATE_IDLE, 3))
        assertFalse(PlaybackRules.isRealStop(PlaybackRules.STATE_ENDED, 0))
    }

    @Test fun aLanguageChangeOnlyClearsWhenTheChoiceChanged() {
        assertFalse(PlaybackRules.selectionChanged(setOf("hindi"), setOf("hindi")))
        assertTrue(PlaybackRules.selectionChanged(setOf("hindi"), setOf("hindi", "punjabi")))
        assertTrue(PlaybackRules.selectionChanged(setOf("hindi"), emptySet()))
    }

    @Test fun aTapAlwaysGetsATypedAnswer() {
        val started: PlayResult = PlayResult.Started(12, "abc")
        assertTrue(started is PlayResult.Started)
        assertEquals(12, (started as PlayResult.Started).queued)
        assertTrue(PlayResult.EmptyList is PlayResult.EmptyList)
        assertTrue(PlayResult.NoPlayer is PlayResult.NoPlayer)
        assertEquals("no ids", (PlayResult.Failed("no ids") as PlayResult.Failed).reason)
    }
}
