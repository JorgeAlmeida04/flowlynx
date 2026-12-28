package com.flowlynx.browser.storage

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class MediaPreferencesTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun newPrefs(): AppPreferences {
        val file = File(tempFolder.newFolder(), "media_prefs.preferences_pb")
        val ds = PreferenceDataStoreFactory.create(produceFile = { file })
        return AppPreferences(ds)
    }

    @Test
    fun v130Defaults_enabledForFreshAndUpgraders() = runBlocking {
        val prefs = newPrefs()
        assertTrue(prefs.backgroundPlayEnabled.first())
        assertTrue(prefs.autoPipEnabled.first())
        assertTrue(prefs.autoUpdateCheckEnabled.first())
        assertNull(prefs.lastSeenVersionCode.first())
        assertEquals(0L, prefs.lastUpdateCheckEpochMs.first())
    }

    @Test
    fun mediaAndReleasePreferences_persistUpdatesCleanly() = runBlocking {
        val prefs = newPrefs()
        prefs.setBackgroundPlayEnabled(false)
        prefs.setAutoPipEnabled(false)
        prefs.setAutoUpdateCheckEnabled(false)
        prefs.setLastSeenVersionCode(4)
        prefs.setLastUpdateCheckEpochMs(1_735_000_000_000L)

        assertFalse(prefs.backgroundPlayEnabled.first())
        assertFalse(prefs.autoPipEnabled.first())
        assertFalse(prefs.autoUpdateCheckEnabled.first())
        assertEquals(4, prefs.lastSeenVersionCode.first())
        assertEquals(1_735_000_000_000L, prefs.lastUpdateCheckEpochMs.first())
    }

    @Test
    fun sanitizers_ignoreInvalidVersionCodeAndNegativeEpoch() = runBlocking {
        val prefs = newPrefs()
        prefs.setLastSeenVersionCode(0)
        prefs.setLastSeenVersionCode(-3)
        prefs.setLastUpdateCheckEpochMs(-100L)

        assertNull(prefs.lastSeenVersionCode.first())
        assertEquals(0L, prefs.lastUpdateCheckEpochMs.first())
    }
}
