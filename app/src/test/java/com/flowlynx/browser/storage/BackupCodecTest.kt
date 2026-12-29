package com.flowlynx.browser.storage

import com.flowlynx.browser.toolbar.FullscreenPolicy
import com.flowlynx.browser.workspaces.WorkspaceTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM verification for PR 4: Privacy-Safe Versioned JSON Backup & Restore.
 */
class BackupCodecTest {

    @Test
    fun roundTrip_preservesStandardWorkspacesTriColorEmojiTabsAndSettings() {
        val triTheme = WorkspaceTheme.formatTriColor("#4B44D6", "#1F6D45", "#B4275B")
        val doc = BackupCodec.buildDocument(
            appVersion = "1.4.0",
            exportedAtEpochMs = 1_798_530_000_000L,
            sourceWorkspaces = listOf(
                BackupCodec.SourceWorkspace(
                    name = "Fox Studio",
                    icon = "emoji:🦊",
                    theme = triTheme,
                    sortOrder = 0,
                    isPrivate = false,
                    tabs = listOf(
                        BackupCodec.SourceTab(
                            rawUrl = "https://en.wikipedia.org/wiki/Firefox?token=secret123#section",
                            title = "Firefox - Wikipedia",
                            isPrivate = false,
                            hidden = false,
                            isPinned = true,
                        ),
                    ),
                ),
                BackupCodec.SourceWorkspace(
                    name = "Gaming",
                    icon = "vec:gaming",
                    theme = "#006A6A",
                    sortOrder = 1,
                    isPrivate = false,
                    tabs = listOf(
                        BackupCodec.SourceTab(
                            rawUrl = "https://www.mozilla.org/",
                            title = "Mozilla",
                            isPrivate = false,
                            hidden = false,
                            isPinned = false,
                        ),
                    ),
                ),
            ),
            sourceSettings = BackupCodec.BackupSettings(
                themeMode = AppPreferences.THEME_MODE_DARK,
                extraExpressiveRadii = true,
                searchEngineUrl = AppPreferences.SEARCH_STARTPAGE,
                desktopSiteDefault = true,
                wideTabLayoutMode = AppPreferences.WIDE_TAB_LAYOUT_ZEN_SIDEBAR,
                sideRailPosition = AppPreferences.SIDE_RAIL_LEFT,
                backgroundPlayEnabled = true,
                autoPipEnabled = false,
                fullscreenOrientationMode = FullscreenPolicy.ORIENTATION_STAY_PORTRAIT,
                maxActiveSessions = 4,
                autoMorphBubble = false,
                bubbleMagneticSnap = true,
            ),
        )

        val json = BackupCodec.encode(doc)
        // Sensitive query params and fragments must never appear in serialized JSON.
        assertFalse(json.contains("secret123"))
        assertFalse(json.contains("token="))
        assertFalse(json.contains("#section"))

        val parsed = BackupCodec.decode(json) as BackupCodec.ParseResult.Success
        assertEquals(BackupCodec.SCHEMA_VERSION, parsed.document.schemaVersion)
        assertEquals("1.4.0", parsed.document.appVersion)
        assertEquals(2, parsed.preview.workspaceCount)
        assertEquals(2, parsed.preview.tabCount)
        assertEquals(1, parsed.preview.customPaletteCount)
        assertTrue(parsed.preview.hasSettings)
        assertTrue(parsed.preview.summaryLine().contains("2 workspaces"))
        assertTrue(parsed.preview.summaryLine().contains("2 tabs"))
        assertTrue(parsed.preview.summaryLine().contains("1 custom palette"))
        assertTrue(parsed.preview.summaryLine().contains("settings"))

        val ws0 = parsed.document.workspaces[0]
        assertEquals("Fox Studio", ws0.name)
        assertEquals("emoji:🦊", ws0.icon)
        assertEquals(triTheme, ws0.theme)
        assertEquals("https://en.wikipedia.org/wiki/Firefox", ws0.tabs[0].url)
        assertTrue(ws0.tabs[0].pinned)

        val ws1 = parsed.document.workspaces[1]
        assertEquals("vec:gaming", ws1.icon)

        val settings = parsed.document.settings
        assertNotNull(settings)
        assertEquals(AppPreferences.THEME_MODE_DARK, settings?.themeMode)
        assertEquals(FullscreenPolicy.ORIENTATION_STAY_PORTRAIT, settings?.fullscreenOrientationMode)
        assertEquals(4, settings?.maxActiveSessions)
    }

    @Test
    fun privacyExclusions_stripPrivateWorkspacesPrivateTabsHiddenTabsAndUnsafeUrls() {
        val doc = BackupCodec.buildDocument(
            appVersion = "1.4.0",
            exportedAtEpochMs = 1L,
            sourceWorkspaces = listOf(
                BackupCodec.SourceWorkspace(
                    name = "Private Vault",
                    icon = "🔒",
                    theme = "system",
                    sortOrder = 0,
                    isPrivate = true,
                    tabs = listOf(
                        BackupCodec.SourceTab("https://secret.private.test/bank", "Bank", isPrivate = true, hidden = false, isPinned = false),
                    ),
                ),
                BackupCodec.SourceWorkspace(
                    name = "Standard",
                    icon = "💼",
                    theme = "system",
                    sortOrder = 1,
                    isPrivate = false,
                    tabs = listOf(
                        BackupCodec.SourceTab("https://private-tab.test/a", "Private", isPrivate = true, hidden = false, isPinned = false),
                        BackupCodec.SourceTab("https://deleted.test/b", "Deleted", isPrivate = false, hidden = true, isPinned = false),
                        BackupCodec.SourceTab("https://user:pass@creds.test/login", "Creds", isPrivate = false, hidden = false, isPinned = false),
                        BackupCodec.SourceTab("javascript:alert(1)", "XSS", isPrivate = false, hidden = false, isPinned = false),
                        BackupCodec.SourceTab("https://example.com/safe?auth=xyz", "Safe", isPrivate = false, hidden = false, isPinned = false),
                    ),
                ),
            ),
            sourceSettings = null,
        )

        val json = BackupCodec.encode(doc)
        assertFalse(json.contains("Private Vault"))
        assertFalse(json.contains("secret.private.test"))
        assertFalse(json.contains("private-tab.test"))
        assertFalse(json.contains("deleted.test"))
        assertFalse(json.contains("user:pass"))
        assertFalse(json.contains("javascript:"))
        assertFalse(json.contains("auth=xyz"))

        assertEquals(1, doc.workspaces.size)
        assertEquals(1, doc.workspaces[0].tabs.size)
        assertEquals("https://example.com/safe", doc.workspaces[0].tabs[0].url)
    }

    @Test
    fun exportOptions_respectIndividualCheckboxes() {
        val workspacesOnly = BackupCodec.buildDocument(
            appVersion = "1.4.0",
            exportedAtEpochMs = 1L,
            sourceWorkspaces = listOf(
                BackupCodec.SourceWorkspace(
                    name = "Work",
                    icon = "💼",
                    theme = "system",
                    sortOrder = 0,
                    isPrivate = false,
                    tabs = listOf(BackupCodec.SourceTab("https://example.com", "Example", false, false, false)),
                ),
            ),
            sourceSettings = BackupCodec.BackupSettings(),
            options = BackupCodec.ExportOptions(includeWorkspaces = true, includeTabs = false, includeSettings = false),
        )
        assertEquals(1, workspacesOnly.workspaces.size)
        assertEquals(0, workspacesOnly.workspaces[0].tabs.size)
        assertNull(workspacesOnly.settings)
    }

    @Test
    fun decode_rejectsMalformedUnsupportedAndEmptyPayloadsCleanly() {
        assertTrue(BackupCodec.decode("") is BackupCodec.ParseResult.Error)
        assertTrue(BackupCodec.decode("not json") is BackupCodec.ParseResult.Error)
        assertTrue(BackupCodec.decode("""{"schemaVersion":99,"workspaces":[]}""") is BackupCodec.ParseResult.Error)
        assertTrue(BackupCodec.decode("""{"schemaVersion":1,"workspaces":[]}""") is BackupCodec.ParseResult.Error)
        assertTrue(BackupCodec.decode("""{"workspaces":[]}""") is BackupCodec.ParseResult.Error)
    }

    @Test
    fun zoomAndMediaChipPreferences_clampStepFormatAndRoundTripInBackup() {
        assertEquals(1.0f, AppPreferences.resolvePageZoomFactor(null), 0.001f)
        assertEquals(1.0f, AppPreferences.sanitizePageZoomFactor(Float.NaN), 0.001f)
        assertEquals(0.80f, AppPreferences.sanitizePageZoomFactor(0.10f), 0.001f)
        assertEquals(1.50f, AppPreferences.sanitizePageZoomFactor(3.00f), 0.001f)
        assertEquals(1.15f, AppPreferences.stepPageZoomFactor(1.0f, 3), 0.001f)
        assertEquals(0.90f, AppPreferences.stepPageZoomFactor(1.0f, -2), 0.001f)
        assertEquals("115%", AppPreferences.formatPageZoomPercent(1.15f))
        assertEquals("100%", AppPreferences.formatPageZoomPercent(1.0f))
        assertTrue(AppPreferences.resolveShowActiveMediaChip(null))
        assertFalse(AppPreferences.resolveShowActiveMediaChip(false))

        val doc = BackupCodec.buildDocument(
            appVersion = "1.5.0",
            exportedAtEpochMs = 123456789L,
            sourceWorkspaces = emptyList(),
            sourceSettings = BackupCodec.BackupSettings(
                showActiveMediaChip = false,
                pageZoomFactor = 1.25f,
            ),
            options = BackupCodec.ExportOptions(includeWorkspaces = false, includeTabs = false, includeSettings = true),
        )
        val encoded = BackupCodec.encode(doc)
        val parsed = BackupCodec.decode(encoded) as BackupCodec.ParseResult.Success
        val settings = parsed.document.settings!!
        assertFalse(settings.showActiveMediaChip)
        assertEquals(1.25f, settings.pageZoomFactor, 0.001f)
    }
}
