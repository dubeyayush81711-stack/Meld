// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

/**
 * The answers, in one place.
 *
 * Everything the set does is derived from what the listener said: the languages, the artists, the night, the room and
 * the occasion. Each of those used to be read straight from its own little store by whichever screen needed it, so two
 * screens could disagree and a choice made on one did not reach the other (Ayush, 14 Dec: "jo information hai usi ke
 * hisaab se song play ho").
 *
 * Every screen asks this object and nothing else, and writes through it, so there is one version of the truth. The
 * stores behind it are unchanged, so nothing already saved is lost.
 */
object Builder {
    /** Bumped on every change, so a screen that reads any answer recomposes when one changes. */
    var version by mutableIntStateOf(0)
        private set

    fun langs(): Set<String> = LangPick.saved()
    fun artists(): Set<String> = try { ArtistPick.current() } catch (e: Exception) { emptySet() }
    fun night(): String = NightPick.chosen()
    fun crowd(): String = CrowdPick.chosen()
    fun occasion(): String = OccasionPick.current()

    /** True when he asked for a mix instead of naming languages. */
    fun anyLanguage(): Boolean = langs().let { it.isEmpty() || "any" in it }

    fun setLangs(v: Set<String>) { LangPick.save(v); bump() }
    fun setArtists(v: Set<String>) { ArtistPick.save(v); bump() }

    /** The answer object the set is built from. One builder, one answer. */
    fun answer(): SetFilter.Answer = SetFilter.Answer(
        languages = langs(),
        artists = artists(),
        night = night(),
        crowd = crowd(),
        occasion = occasion(),
    )

    /** What the pill shows: only the languages he picked, and only the night and room he picked. */
    fun summary(): String = listOf(
        langs().joinToString(" · ").ifBlank { "Any language" },
        night().ifBlank { "Any time of night" },
        crowd().ifBlank { "Any crowd" },
        occasion(),
    ).filter { it.isNotBlank() }.joinToString(" · ")

    private fun bump() {
        version++
        LangGuard.reset()
    }
}
