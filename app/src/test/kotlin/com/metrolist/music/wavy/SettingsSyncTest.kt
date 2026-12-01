package com.metrolist.music.wavy

import com.metrolist.music.wavy.SettingsRules.Plan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSyncTest {
    @Test fun settingsAreSynced() { listOf("theme", "glass_blur", "reduce_fx", "wp_places", "fx_8d", "eq_60", "ui_font", "datasaver").forEach { assertTrue(it, SettingsRules.isSynced(it)) } }
    @Test fun cachesAndFlagsAreNot() { listOf("feed_cache_x", "played_hist", "liked_abc", "pend_login", "pend_last_uid", "upd_skip", "fx_v110", "fx_v151", "pink_back", "profile_name_cache", "a", "r", "access", "refresh", "token").forEach { assertFalse(it, SettingsRules.isSynced(it)) } }
    @Test fun otherAccountsCopyIsNeverUploadedOrShown() {
        assertEquals(Plan.RESET_AND_PUSH_NOTHING, SettingsRules.plan("A", "B", true, false, true, false))
        assertEquals(Plan.APPLY_REMOTE, SettingsRules.plan("A", "B", true, true, true, false))
        assertEquals(Plan.RESET_THEN_PULL_LATER, SettingsRules.plan("A", "B", false, false, true, false))
    }
    @Test fun sameAccountOfflineKeepsLocal() = assertEquals(Plan.KEEP_LOCAL, SettingsRules.plan("A", "A", false, false, false, false))
    @Test fun sameAccountUnsyncedChangesWin() = assertEquals(Plan.PUSH_LOCAL, SettingsRules.plan("A", "A", true, true, true, false))
    @Test fun sameAccountCleanTakesServer() = assertEquals(Plan.APPLY_REMOTE, SettingsRules.plan("A", "A", true, true, false, false))
    @Test fun needPullTakesServer() = assertEquals(Plan.APPLY_REMOTE, SettingsRules.plan("A", "A", true, true, true, true))
    @Test fun firstEverSyncUploadsPhoneCopy() = assertEquals(Plan.PUSH_LOCAL, SettingsRules.plan(null, "A", true, false, false, false))
}
