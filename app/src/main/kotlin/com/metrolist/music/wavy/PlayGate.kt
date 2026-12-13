// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.metrolist.music.wavy

/**
 * One flag that says the listener paused on purpose.
 *
 * The Music feed starts a song when its page settles, the hook watcher skips ahead, and a set hands over to the
 * player when it ends. Any of those could start audio again a moment after a pause, which is what "pause does not
 * stop it, it stops only when I leave the section" looks like (Ayush, Dec 13). They all check this flag first; the
 * play button clears it.
 */
object PlayGate {
    @Volatile var userPaused = false

    /** A set's decks are players of their own: they pause and resume with the app's play button. */
    @Volatile var pauseDecks: (() -> Unit)? = null
    @Volatile var resumeDecks: (() -> Unit)? = null
}
