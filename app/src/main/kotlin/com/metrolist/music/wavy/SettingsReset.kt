// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import android.content.Context
import androidx.datastore.preferences.core.edit
import com.wavy.music.utils.dataStore

/**
 * Ayush, Dec 14: "Reset all settings" must put every setting back to how Wavy ships, and the app has to be in that
 * state immediately, without a restart. Settings are cleared, so each one falls back to the default it is read with
 * (DJ blend on, crossfade on, tap sound with haptic on, backup extractor on). His own data is not a setting: listening
 * history, likes, saved playlists, the languages he picked and his profile stay exactly as they are.
 */
object SettingsReset {
    private val KEEP = listOf(
        "played_hist", "recent_tracks_", "liked_", "saved_playlists_", "taste_v1", "follow_", "followmeta_",
        "my_langs_", "sess_name", "sess_name_uid", "pend_last_uid", "guest_", "country", "fname_", "fthumb_",
        "profile_name_cache", "dc_", "hide_", "queue_locked",
    )

    suspend fun run(ctx: Context) {
        S.removeSettings { key -> KEEP.none { key.startsWith(it) } }
        // upstream settings live in DataStore; clearing it returns every one of them to its shipped default
        runCatching { ctx.applicationContext.dataStore.edit { it.clear() } }
        // read the new values into memory now, so the next tap already behaves like a fresh install
        runCatching { S.reloadStates() }
        runCatching { WavyFx.refresh() }
    }
}
