package com.flowlynx.browser.input

import com.flowlynx.browser.storage.AppPreferences
import com.flowlynx.browser.storage.BackupCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FlowlynxHapticsTest {

    @Test
    fun shouldPerform_requiresBothAppSettingAndSystemViewSetting() {
        assertTrue(FlowlynxHaptics.shouldPerform(appEnabled = true, viewEnabled = true))
        assertFalse(FlowlynxHaptics.shouldPerform(appEnabled = false, viewEnabled = true))
        assertFalse(FlowlynxHaptics.shouldPerform(appEnabled = true, viewEnabled = false))
        assertFalse(FlowlynxHaptics.shouldPerform(appEnabled = false, viewEnabled = false))
    }

    @Test
    fun appPreferences_resolveHapticFeedbackDefaultsToTrueAndHonorsStoredValue() {
        assertTrue(AppPreferences.DEFAULT_HAPTIC_FEEDBACK_ENABLED)
        assertTrue(AppPreferences.resolveHapticFeedbackEnabled(null))
        assertTrue(AppPreferences.resolveHapticFeedbackEnabled(true))
        assertFalse(AppPreferences.resolveHapticFeedbackEnabled(false))
    }

    @Test
    fun backupCodec_roundTripsHapticFeedbackEnabledSetting() {
        val doc = BackupCodec.BackupDocument(
            schemaVersion = BackupCodec.SCHEMA_VERSION,
            appVersion = "1.5.0",
            exportedAtEpochMs = 1_700_000_000_000L,
            workspaces = emptyList(),
            settings = BackupCodec.BackupSettings(hapticFeedbackEnabled = false),
        )
        val encoded = BackupCodec.encode(doc)
        val decoded = BackupCodec.decode(encoded)
        assertTrue(decoded is BackupCodec.ParseResult.Success)
        val parsed = (decoded as BackupCodec.ParseResult.Success).document
        assertEquals(false, parsed.settings?.hapticFeedbackEnabled)
    }
}
