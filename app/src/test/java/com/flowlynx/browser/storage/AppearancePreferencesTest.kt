package com.flowlynx.browser.storage

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.flowlynx.browser.workspaces.WorkspaceTheme
import com.flowlynx.ui.theme.FlowlynxRadii
import com.flowlynx.ui.theme.resolveDarkTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AppearancePreferencesTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun appearanceKeysAndDefaults_areStable() {
        assertEquals("theme_mode", AppPreferences.THEME_MODE.name)
        assertEquals("extra_expressive_radii", AppPreferences.EXTRA_EXPRESSIVE_RADII.name)
        assertEquals("system", AppPreferences.DEFAULT_THEME_MODE)
        assertFalse(AppPreferences.DEFAULT_EXTRA_EXPRESSIVE_RADII)
    }

    @Test
    fun sanitizeThemeMode_normalizesValidAndFallsBackOnInvalid() {
        assertEquals(AppPreferences.THEME_MODE_SYSTEM, AppPreferences.sanitizeThemeMode(null))
        assertEquals(AppPreferences.THEME_MODE_SYSTEM, AppPreferences.sanitizeThemeMode(""))
        assertEquals(AppPreferences.THEME_MODE_SYSTEM, AppPreferences.sanitizeThemeMode("   "))
        assertEquals(AppPreferences.THEME_MODE_SYSTEM, AppPreferences.sanitizeThemeMode("auto"))
        assertEquals(AppPreferences.THEME_MODE_SYSTEM, AppPreferences.sanitizeThemeMode("system"))
        assertEquals(AppPreferences.THEME_MODE_LIGHT, AppPreferences.sanitizeThemeMode("light"))
        assertEquals(AppPreferences.THEME_MODE_LIGHT, AppPreferences.sanitizeThemeMode("  LIGHT  "))
        assertEquals(AppPreferences.THEME_MODE_DARK, AppPreferences.sanitizeThemeMode("dark"))
        assertEquals(AppPreferences.THEME_MODE_DARK, AppPreferences.sanitizeThemeMode(" Dark "))
    }

    @Test
    fun resolveExtraExpressiveRadii_handlesNullAndBooleans() {
        assertFalse(AppPreferences.resolveExtraExpressiveRadii(null))
        assertFalse(AppPreferences.resolveExtraExpressiveRadii(false))
        assertTrue(AppPreferences.resolveExtraExpressiveRadii(true))
    }

    @Test
    fun resolveDarkTheme_respectsThemeModeAndFallsBackToSystem() {
        assertFalse(resolveDarkTheme(AppPreferences.THEME_MODE_SYSTEM, systemDark = false))
        assertTrue(resolveDarkTheme(AppPreferences.THEME_MODE_SYSTEM, systemDark = true))
        assertFalse(resolveDarkTheme(AppPreferences.THEME_MODE_LIGHT, systemDark = false))
        assertFalse(resolveDarkTheme(AppPreferences.THEME_MODE_LIGHT, systemDark = true))
        assertTrue(resolveDarkTheme(AppPreferences.THEME_MODE_DARK, systemDark = false))
        assertTrue(resolveDarkTheme(AppPreferences.THEME_MODE_DARK, systemDark = true))
        assertTrue(resolveDarkTheme("invalid_token", systemDark = true))
        assertFalse(resolveDarkTheme(null, systemDark = false))
    }

    @Test
    fun privateMode_remainsObsidianVioletRegardlessOfThemeMode() {
        val lightResolved = resolveDarkTheme(AppPreferences.THEME_MODE_LIGHT, systemDark = false)
        val darkResolved = resolveDarkTheme(AppPreferences.THEME_MODE_DARK, systemDark = true)
        val privateInLight = WorkspaceTheme.deriveTonalTokens(
            theme = WorkspaceTheme.PRESETS.last(),
            isPrivate = true,
            isDark = lightResolved,
        )
        val privateInDark = WorkspaceTheme.deriveTonalTokens(
            theme = WorkspaceTheme.SIGNATURE_LIGHT_PRIMARY_HEX,
            isPrivate = true,
            isDark = darkResolved,
        )
        assertEquals(WorkspaceTheme.OBSIDIAN_VIOLET_PRIVATE, privateInLight)
        assertEquals(WorkspaceTheme.OBSIDIAN_VIOLET_PRIVATE, privateInDark)
    }

    @Test
    fun extraExpressiveRadii_mapsToV4TokenValues() {
        val defaultRadii = FlowlynxRadii.forExtraExpressive(false)
        val extraRadii = FlowlynxRadii.forExtraExpressive(true)
        assertEquals(28f, defaultRadii.card.value)
        assertEquals(32f, defaultRadii.sheet.value)
        assertEquals(34f, extraRadii.card.value)
        assertEquals(38f, extraRadii.sheet.value)
    }

    @Test
    fun dataStore_persistsThemeModeAndExtraExpressiveRadii() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val file = File(tempFolder.root, "appearance.preferences_pb")
            val store = PreferenceDataStoreFactory.create(scope = scope) { file }
            val prefs = AppPreferences(store)

            assertEquals(AppPreferences.THEME_MODE_SYSTEM, prefs.themeMode.first())
            assertFalse(prefs.extraExpressiveRadii.first())

            prefs.setThemeMode("DARK")
            prefs.setExtraExpressiveRadii(true)
            assertEquals(AppPreferences.THEME_MODE_DARK, prefs.themeMode.first())
            assertTrue(prefs.extraExpressiveRadii.first())

            assertEquals(
                AppPreferences.THEME_MODE_DARK to true,
                prefs.readAppearanceSnapshot(),
            )

            prefs.setThemeMode("unknown-value")
            prefs.setExtraExpressiveRadii(false)
            assertEquals(AppPreferences.THEME_MODE_SYSTEM, prefs.themeMode.first())
            assertFalse(prefs.extraExpressiveRadii.first())
            assertEquals(
                AppPreferences.THEME_MODE_SYSTEM to false,
                prefs.readAppearanceSnapshot(),
            )
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun chromeUiPrefs_persistsAndStreamsAppIconVariantAndDarkMode() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val file = File(tempFolder.root, "app_icon_chrome_ui.preferences_pb")
            val store = PreferenceDataStoreFactory.create(scope = scope) { file }
            val prefs = AppPreferences(store)

            val initial = prefs.chromeUiPrefs.first()
            assertEquals(com.flowlynx.browser.settings.AppIconPolicy.DEFAULT_ICON_VARIANT, initial.appIconVariant)
            assertEquals(com.flowlynx.browser.settings.AppIconPolicy.DEFAULT_ICON_DARK, initial.appIconDark)

            prefs.setAppIcon("PURPLE", dark = true)
            val updated = prefs.chromeUiPrefs.first()
            assertEquals(com.flowlynx.browser.settings.AppIconPolicy.ICON_PURPLE, updated.appIconVariant)
            assertTrue(updated.appIconDark)

            prefs.setAppIcon("invalid-icon", dark = false)
            val fallback = prefs.chromeUiPrefs.first()
            assertEquals(com.flowlynx.browser.settings.AppIconPolicy.ICON_DEFAULT, fallback.appIconVariant)
            assertFalse(fallback.appIconDark)
        } finally {
            scope.cancel()
        }
    }
}
