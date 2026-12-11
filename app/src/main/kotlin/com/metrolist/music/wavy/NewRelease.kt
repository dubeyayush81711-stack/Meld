// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

/** Which shelf a song belongs to: this year's releases, or the ones that stay famous. */
object NewRelease {
    /** A song counts as a new release when its catalogue row says it came out in the last 18 months. */
    fun isRecent(t: Track): Boolean {
        val y = yearOf(t) ?: return false
        val now = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
        return y >= now - 1
    }

    /** Reads the year out of a title or album tag like "(2025)" or "2024". Null when the row says nothing. */
    fun yearOf(t: Track): Int? {
        val text = (t.title + " " + (t.album ?: ""))
        val m = Regex("(19|20)\\d{2}").findAll(text).mapNotNull { it.value.toIntOrNull() }.toList()
        return m.maxOrNull()?.takeIf { it in 1950..2100 }
    }
}
