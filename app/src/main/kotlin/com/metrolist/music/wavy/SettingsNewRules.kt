// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

/**
 * The decisions behind the new-setting dot, with nothing but Kotlin in them, so they can be checked without an app:
 * which rows a launch marks unseen, how a row is keyed, and which hub category a page belongs to. The Compose side
 * (state, storage, the dot itself) lives in SettingsNew.
 *
 * The key is the app's versionCode, which now moves with every build (app/build.gradle.kts derives it from the CI run
 * number), so a row added in a release shows up on the first launch after that release is installed.
 */
object SettingsNewRules {

    /** A row that is new in some release, and the hub category it sits under. */
    data class Row(val key: String, val category: String)

    /**
     * versionCode -> the rows that version added. Add an entry in the same commit that adds the setting, using the
     * versionCode that build will carry (the CI run number plus 1000); until then this stays empty, which is not an error.
     */
    val byVersion: Map<Int, List<Row>> = mapOf(
        // 6012 to listOf(Row("display/accent-colour", "display")),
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
    fun due(lastVersion: Int, currentVersion: Int): List<Row> = dueIn(byVersion, lastVersion, currentVersion)

    /** The same choice over a supplied table, so the rule can be checked without waiting for a release to ship. */
    fun dueIn(table: Map<Int, List<Row>>, lastVersion: Int, currentVersion: Int): List<Row> {
        if (lastVersion <= 0) return emptyList()
        if (currentVersion <= lastVersion) return emptyList()
        return table.filterKeys { it > lastVersion && it <= currentVersion }
            .toSortedMap().values.flatten()
    }

    /** Unseen keys after a launch: whatever was already unseen plus whatever this launch brings. */
    fun nextUnseen(alreadyUnseen: Set<String>, due: List<Row>): Set<String> = alreadyUnseen + due.map { it.key }
}
