// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The new-setting dot decides three things: which rows a launch should mark unseen, how a row is keyed, and which hub
 * category a page belongs to. All three are pure, so they are checked here rather than by opening the app.
 */
class SettingsNewRulesTest {

    private val table = mapOf(
        2 to listOf(SettingsNewRules.Row("display/accent-colour", "display")),
        3 to listOf(
            SettingsNewRules.Row("playback/gapless", "playback"),
            SettingsNewRules.Row("playback/crossfade", "playback"),
        ),
        5 to listOf(SettingsNewRules.Row("data/auto-clear", "data")),
    )

    @Test
    fun aFreshInstallIsNeverMarked() {
        // no record of a previous release: everything is new to this person, and dots everywhere are noise
        assertTrue(SettingsNewRules.dueIn(table, 0, 5).isEmpty())
    }

    @Test
    fun nothingIsMarkedWhenTheReleaseHasNotMoved() {
        assertTrue(SettingsNewRules.dueIn(table, 5, 5).isEmpty())
        assertTrue(SettingsNewRules.dueIn(table, 6, 5).isEmpty())
    }

    @Test
    fun skippedReleasesAreAllMarkedInOrder() {
        val due = SettingsNewRules.dueIn(table, 1, 3)
        assertEquals(listOf("display/accent-colour", "playback/gapless", "playback/crossfade"), due.map { it.key })
    }

    @Test
    fun onlyTheNewerReleasesAreMarked() {
        assertEquals(listOf("data/auto-clear"), SettingsNewRules.dueIn(table, 3, 5).map { it.key })
    }

    @Test
    fun aRowAlreadyWaitingStaysWaiting() {
        val now = SettingsNewRules.nextUnseen(setOf("playback/gapless"), SettingsNewRules.dueIn(table, 2, 3))
        assertEquals(setOf("playback/gapless", "playback/crossfade"), now)
    }

    @Test
    fun aRowIsKeyedByItsTitleUnderItsCategory() {
        assertEquals("display", SettingsNewRules.categoryOf("Appearance"))
        assertEquals("data", SettingsNewRules.categoryOf("Storage"))
        assertEquals("content/hide-video-only-songs", SettingsNewRules.rowKey("content", "Hide video-only songs"))
        assertEquals("privacy/screenshot-restrictions", SettingsNewRules.rowKey("privacy", "Screenshot restrictions"))
        assertNull(SettingsNewRules.rowKey(null, "Anything"))
        assertNull(SettingsNewRules.rowKey("display", "  "))
        assertNull(SettingsNewRules.categoryOf("Not a settings page"))
    }
}
