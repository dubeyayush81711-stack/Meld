// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

/** Two distinct firm acceleration pulses, with a quiet gap. Time is monotonic. */
internal class DoubleShakeDetector {
    private var first = -1L
    private var armed = true
    private var cooldownUntil = 0L

    fun reset() { first = -1L; armed = true; cooldownUntil = 0L }

    fun sample(g: Float, now: Long): Boolean {
        if (first >= 0 && now - first > 1500L) first = -1L
        // Re-arm once the hand settles back near rest. 1.6 was too strict: during a real
        // double shake the magnitude rarely dips that low, so the second pulse never armed.
        if (g < 1.35f) armed = true
        // Pulse at 2.4g (was 3.2): a firm shake peaks around 2.5-3g on most phones, so 3.2
        // almost never fired and read as "shake to skip does not work" (Ayush, Vivo A12).
        if (!armed || g < 2.4f || now < cooldownUntil) return false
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
