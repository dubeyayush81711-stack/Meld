// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween

/**
 * One motion language for the whole app (Ayush, Dec 13: "mera app me physics lagao").
 *
 * Everything that moves uses these two springs, so a sheet, a list row and a screen all feel like the same hand:
 * [snappy] for things that follow the finger or answer a tap, [soft] for things that travel on their own.
 * On a phone that asked for fewer effects, or the low-end profile, both fall back to a short tween instead of a
 * spring, so nothing costs frames where frames are scarce.
 */
object Motion {
    private val lite get() = PerfProfile.lite || Reduce.on

    /** Answers a tap or follows a finger: a little faster, settles without a bounce. */
    fun <T> snappy(): AnimationSpec<T> = if (lite) tween(140) else spring(dampingRatio = 0.9f, stiffness = 620f)

    /** Travels on its own (a row shifting, a sheet settling): softer, one small overshoot at most. */
    fun <T> soft(): AnimationSpec<T> = if (lite) tween(200) else spring(dampingRatio = 0.82f, stiffness = 380f)

    /** For a list that is being dragged: a spring that does not wobble at all while the finger is down. */
    fun <T> settle(): AnimationSpec<T> = if (lite) tween(120) else spring(dampingRatio = 1f, stiffness = 900f)
}
