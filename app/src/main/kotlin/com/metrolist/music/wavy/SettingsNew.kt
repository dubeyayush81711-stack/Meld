// Copyright (C) 2026 Ayush Dubey. Wavy additions, licensed under GPL-3.0.
package com.wavy.music.wavy

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp

/**
 * The dot on a settings row that arrived in an update (Ayush, 17 Dec: "put a small dot on the Settings category that got
 * something new, and inside that category the same dot on the exact new setting ... no changelog reading required").
 *
 * The decisions live in SettingsNewRules, which has no Compose in it and is checked by unit test. This file holds the
 * part that needs a screen: the live state, the settings store, and the dot.
 *
 * Rules, in the order they matter:
 *  - A fresh install shows no dots. Everything is new to a new user, and a hub of dots on day one is noise.
 *  - Opening a row clears that row. Opening its category does not, or the row dot would never do its job.
 *  - A category carries a dot while any row under it is still unseen.
 *  - Seen state is per account, because it lives in the settings store that an account switch reloads.
 */
object SettingsNew {

    private const val K_VERSION = "sn_version"
    private const val K_SEEN = "sn_seen_install"
    private const val K_UNSEEN = "sn_unseen"

    private var loaded = false
    private var unseen by mutableStateOf<Set<String>>(emptySet())

    fun categoryOf(pageTitle: String): String? = SettingsNewRules.categoryOf(pageTitle)

    /** The version of the app that is running now: the key the new-row table is written against. */
    private fun currentVersionCode(): Int = runCatching { com.wavy.music.BuildConfig.VERSION_CODE }.getOrDefault(0)

    /**
     * Called once from S.init, before any settings screen composes, and again when the account changes. Writing the
     * settings store during composition would recompose the screen being drawn, so the whole decision happens here and
     * the rows only read it. Writes go through putAllRaw: this is bookkeeping, not a setting, and it must not
     * reconfigure the audio chain.
     */
    fun warm() {
        if (loaded) return
        loaded = true
        runCatching {
            if (!S.b(K_SEEN, false)) {
                // first run of this feature: no dots, just a starting point
                S.putAllRaw(mapOf(K_VERSION to currentVersionCode().toString(), K_SEEN to true, K_UNSEEN to ""))
                return@runCatching
            }
            val running = currentVersionCode()
            val last = S.s(K_VERSION, "0").toIntOrNull() ?: 0
            val already = S.s(K_UNSEEN, "").split(',').filter { it.isNotBlank() }.toSet()
            val now = SettingsNewRules.nextUnseen(already, SettingsNewRules.due(last, running))
            val w = mutableMapOf<String, Any>(K_UNSEEN to now.joinToString(","))
            if (running > last) w[K_VERSION] = running.toString()
            S.putAllRaw(w)
            unseen = now
        }
    }

    /** The account changed: the store this reads was reloaded, so decide again from the new account's state. */
    fun reload() {
        loaded = false
        unseen = emptySet()
        warm()
    }

    /** True while this row is still unseen. Never true on a fresh install, because nothing is marked unseen there. */
    fun isUnseen(category: String?, title: String): Boolean {
        if (!loaded) return false
        val k = SettingsNewRules.rowKey(category, title) ?: return false
        return unseen.contains(k)
    }

    /** True while any row under this category is unseen. */
    fun categoryHasUnseen(category: String): Boolean {
        if (!loaded) return false
        return unseen.any { it.startsWith(category + "/") }
    }

    /** Opening the row clears its dot. Called from the row itself, never from its category. */
    fun clear(category: String?, title: String) {
        if (!loaded) return
        val k = SettingsNewRules.rowKey(category, title) ?: return
        if (!unseen.contains(k)) return
        unseen = unseen - k
        runCatching { S.putAllRaw(mapOf(K_UNSEEN to unseen.joinToString(","))) }
    }

    /** Which settings page the rows currently being composed belong to. Null outside settings pages. */
    val LocalCategory = staticCompositionLocalOf<String?> { null }
}

/** The dot itself: small, one accent colour, nothing else. */
@androidx.compose.runtime.Composable
fun SNewDot(modifier: Modifier = Modifier) {
    Box(modifier.padding(end = 10.dp).size(7.dp).clip(CircleShape).background(W.Pink))
}
