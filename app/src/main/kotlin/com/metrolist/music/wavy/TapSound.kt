// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import android.content.Context
import android.media.AudioManager

/**
 * A quiet click on a tap, so a touch is heard as well as felt (Ayush, 14 Dec).
 *
 * It uses the phone's own key-click effect through the audio manager: the sound is already loaded by the system, so it
 * lands with the finger instead of after it, and it stays consistent. Our own volume, lowered while music is playing so
 * it sits under the song instead of over it. One toggle, one volume, and it is off with a single switch.
 */
object TapSound {
    private var am: AudioManager? = null
    private var lastAt = 0L

    fun init(ctx: Context) {
        if (am == null) am = ctx.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }

    /** Called by the press feedback that already exists, so the click and the haptic arrive together. */
    fun tap(ctx: Context) {
        try {
            if (!S.b("tap_sound", true)) return
            val now = android.os.SystemClock.uptimeMillis()
            // one click per press: a second one within 60 ms is the same touch being delivered twice
            if (now - lastAt < 60L) return
            lastAt = now
            if (am == null) init(ctx)
            val a = am ?: return
            val chosen = S.s("tap_vol").toFloatOrNull() ?: 0.35f
            // under the music, never over it
            val v = (chosen * if (a.isMusicActive) 0.5f else 1f).coerceIn(0f, 1f)
            a.playSoundEffect(AudioManager.FX_KEY_CLICK, v)
        } catch (e: Exception) { }
    }
}
