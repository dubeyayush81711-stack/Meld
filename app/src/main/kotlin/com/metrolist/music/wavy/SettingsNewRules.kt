// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

/**
 * The decisions behind the new-setting dot, with nothing but Kotlin in them, so they can be checked without an app:
 * which rows a launch marks unseen, how a row is keyed, and which hub category a page belongs to. The Compose side
 * (state, storage, the dot itself) lives in SettingsNew.
 *
 * Releases are counted by hand because the app's versionCode is pinned: the build marker in Theme.kt is a test marker
 * ("t-616"), which the versionCode formula does not read, so every build ships as 28 and comparing it would never see an
 * update. RELEASE goes up by one in the build that adds settings rows.
 */
object SettingsNewRules {

    /** A row that is new in some release, and the hub category it sits under. */
    data class Row(val key: String, val category: String)

    /** Bump this in the build that adds settings, and add that number to [byRelease] with the rows it brought. */
    const val RELEASE = 1

    /** Release number -> the rows that release added. Empty until a release adds settings; that is not an error. */
    val byRelease: Map<Int, List<Row>> = mapOf(
        // 2 to listOf(Row("display/accent-colour", "display")),
    )

    /** The nine hub rows, by the key the pages below them report. */
    private val CATEGORIES = mapOf(
        "Appearance" to "display",
        "Content" to "content",
        "Player and audio" to "playback",
        "Lyrics" to "lyrics",
        "Privacy" to "privacy",
        "Storage" to "data",
        "Backup and import" to "backup",
        "Open supported links" to "links",
        "About Wavy" to "about",
    )

    /** Which hub category a settings page belongs to, from the page's own title. Unknown pages get no dots. */
    fun categoryOf(pageTitle: String): String? = CATEGORIES[pageTitle]

    /** A stable key for one row: its category and its title, lowercased with runs of anything else folded to a dash. */
    fun rowKey(category: String?, title: String): String? {
        if (category == null) return null
        val slug = title.lowercase().map { if (it.isLetterOrDigit()) it else '-' }.joinToString("")
            .split('-').filter { it.isNotEmpty() }.joinToString("-")
        if (slug.isEmpty()) return null
        return category + "/" + slug
    }

    /**
     * The rows a launch should mark unseen: everything declared for a release after the one the user last ran, up to and
     * including the one running now. A user with no record (fresh install, or the first build carrying this feature) gets
     * nothing, and is simply moved to the current release.
     */
    fun due(lastRelease: Int, currentRelease: Int): List<Row> = dueIn(byRelease, lastRelease, currentRelease)

    /** The same choice over a supplied table, so the rule can be checked without waiting for a release to ship. */
    fun dueIn(table: Map<Int, List<Row>>, lastRelease: Int, currentRelease: Int): List<Row> {
        if (lastRelease <= 0) return emptyList()
        if (currentRelease <= lastRelease) return emptyList()
        return table.filterKeys { it > lastRelease && it <= currentRelease }
            .toSortedMap().values.flatten()
    }

    /** Unseen keys after a launch: whatever was already unseen plus whatever this launch brings. */
    fun nextUnseen(alreadyUnseen: Set<String>, due: List<Row>): Set<String> = alreadyUnseen + due.map { it.key }
}
