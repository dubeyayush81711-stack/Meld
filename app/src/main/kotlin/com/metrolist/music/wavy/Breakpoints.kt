package com.wavy.music.wavy

import androidx.compose.ui.unit.dp

/**
 * The one place that decides how wide the screen is and what that changes.
 *
 * Before this file the same numbers were written out at every call site: `screenWidthDp >= 600`,
 * `maxWidth >= 600.dp`, `>= 840`, `>= 1024`, each with its own idea of what "wide" means. A screen could then be a
 * tablet to one row of the layout and a phone to the next. Everything that depends on width asks here instead.
 *
 * The numbers are the ones already measured on the reference sizes (588, 800, 1280 wide), so wiring a screen to this
 * file does not move a single pixel: only the place the decision lives changes.
 *
 *   Compact  (<600dp)   phone in portrait: bottom pill navigation, two columns
 *   Medium   (600-840)  tablet in portrait, phone in landscape: left rail, more columns
 *   Expanded (>840dp)   tablet in landscape: rail plus the wide sidebar
 */
enum class WidthClass { Compact, Medium, Expanded }

object Breakpoints {
    /** The width at which a screen stops being a phone. */
    const val MEDIUM = 600

    /** The same two thresholds as Dp, for the call sites that measure a box instead of the screen. */
    val MEDIUM_DP = MEDIUM.dp
    val EXPANDED_DP = EXPANDED.dp
    val WIDE_DP = 1024.dp

    /** The width at which a screen has room for the sidebar. */
    const val EXPANDED = 840

    fun of(widthDp: Int): WidthClass = when {
        widthDp > EXPANDED -> WidthClass.Expanded
        widthDp >= MEDIUM -> WidthClass.Medium
        else -> WidthClass.Compact
    }

    /** Tablet-class width: the rail replaces the bottom pill, and content layouts may sit side by side. */
    fun wide(widthDp: Int): Boolean = widthDp >= MEDIUM

    /** Room for the sidebar beside the rail. */
    fun expanded(widthDp: Int): Boolean = widthDp > EXPANDED

    /**
     * The navigation form. Material's rule: width decides the navigation, not the orientation. A tablet held upright
     * keeps the bottom pill in thumb reach (Ayush, Dec 13); a wide screen in landscape gets the rail.
     */
    fun rail(widthDp: Int, heightDp: Int): Boolean = wide(widthDp) && widthDp > heightDp

    /** The full sidebar: expanded width, held in landscape. */
    fun sidebar(widthDp: Int, heightDp: Int): Boolean = expanded(widthDp) && widthDp > heightDp

    /** Card grids on the browse surface. */
    fun gridCols(widthDp: Int): Int = when {
        widthDp >= EXPANDED -> 4
        widthDp >= 560 -> 3
        else -> 2
    }

    /** The denser tile row (artists, mixes). */
    fun tileCols(widthDp: Int): Int = when {
        widthDp >= EXPANDED -> 5
        widthDp >= 560 -> 4
        else -> 3
    }

    /** Playlist covers: two on a phone, three on a tablet held upright, four when expanded. */
    fun playlistCols(widthDp: Int): Int = when {
        widthDp >= EXPANDED -> 4
        widthDp >= MEDIUM -> 3
        else -> 2
    }

    /** A wide screen in landscape, the shape that gets the rail and the side-by-side layouts. */
    fun landscape(widthDp: Int, heightDp: Int): Boolean = widthDp > heightDp
}
