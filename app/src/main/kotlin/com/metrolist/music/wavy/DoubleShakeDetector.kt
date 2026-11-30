// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0-or-later.
package com.metrolist.music.wavy

/** Two distinct firm acceleration pulses, with a quiet gap. Time is monotonic. */
internal class DoubleShakeDetector {
    private var first = -1L
    private var armed = true
    private var cooldownUntil = 0L

    fun reset() { first = -1L; armed = true; cooldownUntil = 0L }

    fun sample(g: Float, now: Long): Boolean {
        if (first >= 0 && now - first > 1500L) first = -1L
        if (g < 1.6f) armed = true
        if (!armed || g < 3.2f || now < cooldownUntil) return false
        armed = false
        if (first >= 0 && now - first in 250L..1500L) {
            first = -1L
            cooldownUntil = now + 1800L
            return true
        }
        if (first < 0) first = now
        return false
    }
}
