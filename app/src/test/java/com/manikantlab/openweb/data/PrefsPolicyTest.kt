package com.manikantlab.openweb.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure JVM tests for the profile backup preference policy. */
class PrefsPolicyTest {

    @Test
    fun restorablePrefsIncludeDisplayAndBrowsingSettings() {
        listOf(
            "theme_mode_v2",
            "toolbar_position",
            "font_zoom",
            "block_images",
            "strip_tracking_params",
            "search_engine_id",
            "bookmarks",
            "history"
        ).forEach { key ->
            assertTrue("Expected restorable key: $key", Prefs.isRestorablePrefKey(key))
        }
    }

    @Test
    fun restorablePrefsRejectSecretsSecuritySwitchesAndRuntimeState() {
        listOf(
            "",
            "vault_credentials",
            "ai_api_key",
            "ai_endpoint",
            "ai_model",
            "ai_enabled",
            "secret_token",
            "dev_whitelist",
            "web_debugging",
            "downloads",
            "saved_tabs",
            "saved_pages",
            "total_trackers"
        ).forEach { key ->
            assertFalse("Expected blocked key: $key", Prefs.isRestorablePrefKey(key))
        }
    }
}
