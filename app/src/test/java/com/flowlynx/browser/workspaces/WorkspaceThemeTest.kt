package com.flowlynx.browser.workspaces

import com.flowlynx.browser.storage.MetadataRepository
import com.flowlynx.browser.storage.TabDeletionMarker
import com.flowlynx.browser.storage.TabEntity
import com.flowlynx.browser.storage.TabPendingDismiss
import com.flowlynx.browser.storage.TabSnapshot
import com.flowlynx.browser.storage.WorkspaceDeletionMarker
import com.flowlynx.browser.storage.WorkspaceEntity
import com.flowlynx.browser.storage.BrowserDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Workspace theme matrix (story 2.4): inherited vs signature fallback,
 * hex validation, WCAG-AA contrast gate + Auto-Fix, persistence of standard
 * themes vs RAM-only private themes, cancel-preserve, and TalkBack labels.
 * Pure JVM (no device harness).
 */
class WorkspaceThemeTest {

    // --- Inherited vs signature fallback ---

    @Test
    fun systemTheme_resolvesToSignatureFallback() {
        val light = WorkspaceTheme.deriveSurfaces("system", false)
        val dark = WorkspaceTheme.deriveSurfaces("system", true)
        assertEquals(
            WorkspaceTheme.parseHexToArgb(WorkspaceTheme.SIGNATURE_LIGHT_CONTAINER_HEX),
            light.container,
        )
        assertEquals(
            WorkspaceTheme.parseHexToArgb(WorkspaceTheme.SIGNATURE_DARK_CONTAINER_HEX),
            dark.container,
        )
        assertTrue(light.passes)
        assertTrue(dark.passes)
        // Blank/null also inherit.
        assertTrue(WorkspaceTheme.isSystemTheme(null))
        assertTrue(WorkspaceTheme.isSystemTheme("  "))
        assertTrue(WorkspaceTheme.isSystemTheme("System"))
    }

    @Test
    fun presets_allPassBothModes() {
        for (preset in WorkspaceTheme.PRESETS) {
            assertTrue(
                "preset $preset should pass light, got ${WorkspaceTheme.statusLabel(preset, false)}",
                WorkspaceTheme.passesGate(preset, false),
            )
            assertTrue(
                "preset $preset should pass dark, got ${WorkspaceTheme.statusLabel(preset, true)}",
                WorkspaceTheme.passesGate(preset, true),
            )
        }
    }

    // --- Hex validation ---

    @Test
    fun invalidHex_isRejected() {
        assertNull(WorkspaceTheme.normalizeHex(null))
        assertNull(WorkspaceTheme.normalizeHex(""))
        assertNull(WorkspaceTheme.normalizeHex("system"))
        assertNull(WorkspaceTheme.normalizeHex("#FFF"))
        assertNull(WorkspaceTheme.normalizeHex("#GGGGGG"))
        assertNull(WorkspaceTheme.normalizeHex("7B2CBF"))
        assertNull(WorkspaceTheme.normalizeHex("#7B2CBFX"))
        assertEquals(WorkspaceManager.ERROR_BAD_THEME, WorkspaceManager.validateTheme("#FFF"))
        assertEquals(WorkspaceManager.ERROR_BAD_THEME, WorkspaceManager.validateTheme("red"))
        assertNull(WorkspaceManager.validateTheme("system"))
        assertNull(WorkspaceManager.validateTheme("#7b2cbf"))
    }

    @Test
    fun validHex_normalizesToUppercase() {
        assertEquals("#7B2CBF", WorkspaceTheme.normalizeHex("  #7b2cbf "))
        assertEquals("#7B2CBF", WorkspaceManager.sanitizeTheme("#7b2cbf"))
        assertEquals("system", WorkspaceManager.sanitizeTheme(null))
        assertEquals("system", WorkspaceManager.sanitizeTheme("  "))
        assertEquals("system", WorkspaceManager.sanitizeTheme("SYSTEM"))
    }

    // --- Contrast gate + Auto-Fix ---

    @Test
    fun nearWhiteTint_failsLightGateAndAutoFixPasses() {
        // Near-white can never hold 3:1 large contrast on a light container.
        assertFalse(WorkspaceTheme.passesGate("#EEEEEE", false))
        val fixed = WorkspaceTheme.autoFixToAccessibleTone("#EEEEEE")
        assertTrue(WorkspaceTheme.isValidHex(fixed))
        assertTrue(WorkspaceTheme.passesGate(fixed, false))
        assertTrue(WorkspaceTheme.passesGate(fixed, true))
    }

    @Test
    fun autoFix_passesForArbitrarySeeds() {
        for (seed in listOf("#EEEEEE", "#F5A524", "#E5484D", "#2E7D32", "#7B2CBF", "#123456")) {
            val fixed = WorkspaceTheme.autoFixToAccessibleTone(seed)
            assertTrue(
                "fixed $seed -> $fixed should pass light",
                WorkspaceTheme.passesGate(fixed, false),
            )
            assertTrue(
                "fixed $seed -> $fixed should pass dark",
                WorkspaceTheme.passesGate(fixed, true),
            )
        }
    }

    @Test
    fun statusLabel_reportsRatioAndVerdict() {
        val pass = WorkspaceTheme.statusLabel("system", false)
        assertTrue(pass.contains("Pass"))
        assertTrue(pass.contains(":1"))
        val fail = WorkspaceTheme.statusLabel("#EEEEEE", false)
        assertTrue(fail.contains("Fail"))
    }

    // --- Persistence: standard persists, private stays RAM-only ---

    private class FakeWorkspaceDao : BrowserDao {
        val workspaces = LinkedHashMap<String, WorkspaceEntity>()
        val tabs = LinkedHashMap<String, TabEntity>()
        val markers = LinkedHashMap<String, TabDeletionMarker>()
        val pending = LinkedHashMap<String, TabPendingDismiss>()
        val workspaceMarkers = LinkedHashMap<String, WorkspaceDeletionMarker>()

        override fun observeWorkspaces(): Flow<List<WorkspaceEntity>> =
            flowOf(workspaces.values.sortedBy { it.sortOrder })

        override suspend fun listWorkspaces(): List<WorkspaceEntity> =
            workspaces.values.sortedBy { it.sortOrder }

        override suspend fun upsertWorkspace(workspace: WorkspaceEntity) {
            workspaces[workspace.id] = workspace
        }

        override suspend fun getWorkspace(workspaceId: String): WorkspaceEntity? =
            workspaces[workspaceId]

        override suspend fun deleteWorkspaceRow(workspaceId: String) {
            workspaces.remove(workspaceId)
        }

        override fun observeTabs(workspaceId: String): Flow<List<TabEntity>> =
            flowOf(tabs.values.filter { it.workspaceId == workspaceId }.sortedBy { it.sortOrder })

        override suspend fun listTabs(workspaceId: String): List<TabEntity> =
            tabs.values.filter { it.workspaceId == workspaceId }.sortedBy { it.sortOrder }

        override suspend fun upsertTab(tab: TabEntity) {
            tabs[tab.id] = tab
        }

        override suspend fun upsertTabs(tabs: List<TabEntity>) {
            tabs.forEach { this.tabs[it.id] = it }
        }

        override suspend fun deleteTabsForWorkspace(workspaceId: String) {
            tabs.entries.removeIf { it.value.workspaceId == workspaceId }
        }

        override suspend fun deleteTabsExcept(workspaceId: String, keepIds: List<String>) {
            tabs.entries.removeIf { it.value.workspaceId == workspaceId && it.key !in keepIds }
        }

        override suspend fun deleteTab(tabId: String) {
            tabs.remove(tabId)
        }

        override suspend fun updateLastAccessed(tabId: String, accessedAt: Long) {}

        override suspend fun updateLastAccessedBulk(tabIds: List<String>, accessedAt: Long) {}

        override suspend fun upsertDeletionMarker(marker: TabDeletionMarker) {
            markers[marker.id] = marker
        }

        override suspend fun getDeletionMarker(tabId: String): TabDeletionMarker? = markers[tabId]

        override suspend fun listDeletionMarkers(workspaceId: String): List<TabDeletionMarker> =
            markers.values.filter { it.workspaceId == workspaceId }

        override suspend fun listAllDeletionMarkers(): List<TabDeletionMarker> = markers.values.toList()

        override suspend fun deleteDeletionMarker(tabId: String) {
            markers.remove(tabId)
        }

        override suspend fun deleteMarkersForWorkspace(workspaceId: String) {
            markers.entries.removeIf { it.value.workspaceId == workspaceId }
        }

        override suspend fun bumpMarkerAttempts(tabId: String) {}

        override suspend fun upsertPendingDismiss(marker: TabPendingDismiss) {
            pending[marker.id] = marker
        }

        override suspend fun getPendingDismiss(tabId: String): TabPendingDismiss? = pending[tabId]

        override suspend fun listPendingDismisses(workspaceId: String): List<TabPendingDismiss> =
            pending.values.filter { it.workspaceId == workspaceId }

        override suspend fun listAllPendingDismisses(): List<TabPendingDismiss> = pending.values.toList()

        override suspend fun deletePendingDismiss(tabId: String) {
            pending.remove(tabId)
        }

        override suspend fun deletePendingDismissesForWorkspace(workspaceId: String) {
            pending.entries.removeIf { it.value.workspaceId == workspaceId }
        }

        override suspend fun bumpPendingDismissAttempts(tabId: String) {}

        override suspend fun getTab(tabId: String): TabEntity? = tabs[tabId]

        override suspend fun upsertWorkspaceMarker(marker: WorkspaceDeletionMarker) {
            workspaceMarkers[marker.id] = marker
        }

        override suspend fun getWorkspaceMarker(workspaceId: String): WorkspaceDeletionMarker? =
            workspaceMarkers[workspaceId]

        override suspend fun listWorkspaceMarkers(): List<WorkspaceDeletionMarker> =
            workspaceMarkers.values.toList()

        override suspend fun deleteWorkspaceMarker(workspaceId: String) {
            workspaceMarkers.remove(workspaceId)
        }

        override suspend fun bumpWorkspaceMarkerAttempts(workspaceId: String) {
            workspaceMarkers[workspaceId]?.let {

                workspaceMarkers[workspaceId] = it.copy(attempts = it.attempts + 1)
            }
        }
        override suspend fun upsertOriginPermission(permission: com.flowlynx.browser.storage.OriginPermissionEntity) = Unit
        override suspend fun getOriginPermission(workspaceId: String, origin: String, capability: String): com.flowlynx.browser.storage.OriginPermissionEntity? = null
        override suspend fun listOriginPermissions(workspaceId: String, origin: String): List<com.flowlynx.browser.storage.OriginPermissionEntity> = emptyList()
        override suspend fun deleteOriginPermission(workspaceId: String, origin: String, capability: String) = Unit
        override suspend fun deletePermissionsForWorkspace(workspaceId: String) = Unit
        // Spec 6.4 purge markers + history URL clearing (rows preserved).
        val purgeMarkers = LinkedHashMap<String, com.flowlynx.browser.storage.BrowsingDataPurgeMarker>()

        override suspend fun clearHistoryUrlsForWorkspace(workspaceId: String) {
            tabs.values.filter { it.workspaceId == workspaceId }.forEach {
                tabs[it.id] = it.copy(safeUrl = "", domainLabel = "")
            }
        }

        override suspend fun clearHistoryUrlsForAll() {
            tabs.keys.toList().forEach { id ->
                tabs[id]?.let { tabs[id] = it.copy(safeUrl = "", domainLabel = "") }
            }
        }

        override suspend fun upsertPurgeMarker(marker: com.flowlynx.browser.storage.BrowsingDataPurgeMarker) {
            purgeMarkers[marker.id] = marker
        }

        override suspend fun getPurgeMarker(scopeKey: String): com.flowlynx.browser.storage.BrowsingDataPurgeMarker? =
            purgeMarkers[scopeKey]

        override suspend fun listPurgeMarkers(): List<com.flowlynx.browser.storage.BrowsingDataPurgeMarker> =
            purgeMarkers.values.toList()

        override suspend fun deletePurgeMarker(scopeKey: String) {
            purgeMarkers.remove(scopeKey)
        }

        override suspend fun bumpPurgeMarkerAttempts(scopeKey: String) {
            purgeMarkers[scopeKey]?.let { purgeMarkers[scopeKey] = it.copy(attempts = it.attempts + 1) }
        }

    }

    @Test
    fun standardTheme_persistsThroughSnapshotAndRename(): Unit = runBlocking {
        val dao = FakeWorkspaceDao()
        val repo = MetadataRepository(dao, Dispatchers.Unconfined)
        repo.saveWorkspaceSnapshot(
            "ws-1", "One", "💼", "#7B2CBF", 0, emptyList(),
        )
        assertEquals("#7B2CBF", dao.getWorkspace("ws-1")!!.theme)
        // Rename without a theme preserves the saved palette (cancel-preserve).
        assertTrue(repo.renameWorkspace("ws-1", "Uno", "💼"))
        assertEquals("#7B2CBF", dao.getWorkspace("ws-1")!!.theme)
        // Rename with a theme updates the palette.
        assertTrue(repo.renameWorkspace("ws-1", "Uno", "💼", "#2E7D32"))
        assertEquals("#2E7D32", dao.getWorkspace("ws-1")!!.theme)
        // Invalid hex is rejected and preserves the palette.
        assertFalse(repo.renameWorkspace("ws-1", "Uno", "💼", "nope"))
        assertEquals("#2E7D32", dao.getWorkspace("ws-1")!!.theme)
    }

    @Test
    fun privateSnapshotProjection_neverCarriesThemeDurably() {
        val (persisted, activeId) = WorkspaceManager.projectStandardSnapshot(
            listOf(
                WorkspaceManager.SnapshotWorkspaceInput(
                    id = "ws-std",
                    name = "Std",
                    emoji = "💼",
                    theme = "#7B2CBF",
                    sortOrder = 0,
                    isPrivate = false,
                    tabs = emptyList(),
                    activeTabStableId = null,
                    activeTabIsPrivate = false,
                ),
                WorkspaceManager.SnapshotWorkspaceInput(
                    id = "ws-priv",
                    name = "Priv",
                    emoji = "\uD83D\uDD12",
                    theme = "#E5484D",
                    sortOrder = 1,
                    isPrivate = true,
                    tabs = emptyList(),
                    activeTabStableId = null,
                    activeTabIsPrivate = false,
                ),
            ),
            activeWorkspaceId = "ws-priv",
            activeWorkspaceIsPrivate = true,
        )
        // Standard theme persists; private never reaches the durable projection.
        assertEquals(1, persisted.size)
        assertEquals("ws-std", persisted[0].id)
        assertEquals("#7B2CBF", persisted[0].theme)
        // Private selection leaves the last-standard pointer unchanged (null here).
        assertNull(activeId)
    }

    // --- Coordinator save-block + pill/private tint ---

    @Test
    fun renameWorkspace_rejectsFailingContrastAndPreservesPalette(): Unit = runBlocking {
        val dao = FakeWorkspaceDao()
        val repo = MetadataRepository(dao, Dispatchers.Unconfined)
        repo.saveWorkspaceSnapshot(
            "ws-1", "One", "💼", "#2E7D32", 0, emptyList(),
        )
        assertEquals("#2E7D32", dao.getWorkspace("ws-1")!!.theme)
        // #EEEEEE fails the light-mode gate: save blocked, palette preserved.
        assertFalse(repo.renameWorkspace("ws-1", "Uno", "💼", "#EEEEEE"))
        assertEquals("#2E7D32", dao.getWorkspace("ws-1")!!.theme)
    }

    @Test
    fun containerTintForTheme_matrix() {
        // Custom tints derive from the seed.
        assertEquals(
            WorkspaceTheme.deriveSurfaces("#7B2CBF", false).container,
            com.flowlynx.ui.theme.containerTintForTheme("#7B2CBF", false, false),
        )
        assertEquals(
            WorkspaceTheme.deriveSurfaces("#7B2CBF", true).container,
            com.flowlynx.ui.theme.containerTintForTheme("#7B2CBF", false, true),
        )
        // System resolves to the signature fallback container.
        assertEquals(
            WorkspaceTheme.deriveSurfaces("system", false).container,
            com.flowlynx.ui.theme.containerTintForTheme("system", false, false),
        )
        assertEquals(
            WorkspaceTheme.deriveSurfaces("system", true).container,
            com.flowlynx.ui.theme.containerTintForTheme("system", false, true),
        )
        // Invalid input falls back to the system container, never near-signature custom.
        assertEquals(
            WorkspaceTheme.deriveSurfaces("system", false).container,
            com.flowlynx.ui.theme.containerTintForTheme("nope", false, false),
        )
        assertEquals(
            WorkspaceTheme.deriveSurfaces("system", true).container,
            com.flowlynx.ui.theme.containerTintForTheme("nope", false, true),
        )
        // Private keeps its graphite-purple secure identity in both modes.
        assertEquals(
            WorkspaceTheme.parseHexToArgb(WorkspaceTheme.PRIVATE_LIGHT_SURFACE_HEX),
            com.flowlynx.ui.theme.containerTintForTheme("#7B2CBF", true, false),
        )
        assertEquals(
            WorkspaceTheme.parseHexToArgb(WorkspaceTheme.PRIVATE_DARK_SURFACE_HEX),
            com.flowlynx.ui.theme.containerTintForTheme("#7B2CBF", true, true),
        )
        assertEquals(
            0xFFF4EFFC.toInt(),
            com.flowlynx.ui.theme.containerTintForTheme("system", true, false),
        )
        assertEquals(
            0xFF14111D.toInt(),
            com.flowlynx.ui.theme.containerTintForTheme("system", true, true),
        )
    }

    // --- TalkBack labels ---
    @Test
    fun themeLabels_announceIdentityAndVerdictWithoutColorAlone() {
        val systemLabel = WorkspaceManager.themeStatusLabel("system", false)
        assertTrue(systemLabel.contains("System theme"))
        assertTrue(systemLabel.contains("Pass") || systemLabel.contains("Fail"))
        val customLabel = WorkspaceManager.themeStatusLabel("#7b2cbf", true)
        assertTrue(customLabel.contains("#7B2CBF"))
        assertTrue(customLabel.contains("dark"))
        val description = WorkspaceManager.themeEditorDescription("#EEEEEE", false)
        assertTrue(description.contains("Fail"))
        assertTrue(description.contains("Auto-Fix"))
        // Failing tint differs from its fixed tone.
        assertNotEquals(
            "#EEEEEE",
            WorkspaceTheme.autoFixToAccessibleTone("#EEEEEE"),
        )
    }
}
