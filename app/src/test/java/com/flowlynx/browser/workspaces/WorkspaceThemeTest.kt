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

        override suspend fun listGlobalHistory(limit: Int): List<com.flowlynx.browser.storage.BrowsingHistoryEntity> = emptyList()
        override suspend fun getLatestGlobalHistoryEntry(): com.flowlynx.browser.storage.BrowsingHistoryEntity? = null
        override suspend fun getLatestGlobalHistoryForUrl(sanitizedUrl: String): com.flowlynx.browser.storage.BrowsingHistoryEntity? = null
        override suspend fun upsertGlobalHistoryEntry(entry: com.flowlynx.browser.storage.BrowsingHistoryEntity) = Unit
        override suspend fun deleteGlobalHistoryEntry(id: String) = Unit
        override suspend fun deleteGlobalHistoryForWorkspace(workspaceId: String) = Unit
        override suspend fun deleteAllGlobalHistory() = Unit
        override suspend fun countGlobalHistory(): Int = 0
        override suspend fun pruneOldestGlobalHistory(count: Int) = Unit
        override suspend fun listDownloadEntries(limit: Int): List<com.flowlynx.browser.storage.DownloadEntryEntity> = emptyList()
        override suspend fun getDownloadEntry(id: String): com.flowlynx.browser.storage.DownloadEntryEntity? = null
        override suspend fun getDownloadBySystemId(systemDownloadId: Long): com.flowlynx.browser.storage.DownloadEntryEntity? = null
        override suspend fun upsertDownloadEntry(entry: com.flowlynx.browser.storage.DownloadEntryEntity) = Unit
        override suspend fun deleteDownloadEntry(id: String) = Unit
        override suspend fun deleteCompletedDownloadEntries() = Unit
        override suspend fun countDownloadEntries(): Int = 0
        override suspend fun pruneOldestDownloadEntries(count: Int) = Unit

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
        // Private keeps its Obsidian-Violet primaryContainer identity (#452670) in both modes.
        assertEquals(
            WorkspaceTheme.OBSIDIAN_VIOLET_PRIVATE.primaryContainer,
            com.flowlynx.ui.theme.containerTintForTheme("#7B2CBF", true, false),
        )
        assertEquals(
            WorkspaceTheme.OBSIDIAN_VIOLET_PRIVATE.primaryContainer,
            com.flowlynx.ui.theme.containerTintForTheme("#7B2CBF", true, true),
        )
        assertEquals(
            0xFF452670.toInt(),
            com.flowlynx.ui.theme.containerTintForTheme("system", true, false),
        )
        assertEquals(
            0xFF452670.toInt(),
            com.flowlynx.ui.theme.containerTintForTheme("system", true, true),
        )
    }

    @Test
    fun surfaceColorForTheme_matrix() {
        // Private Mode always returns Obsidian-Violet #161122 regardless of theme or light/dark.
        assertEquals(0xFF161122.toInt(), com.flowlynx.ui.theme.surfaceColorForTheme("system", true, false))
        assertEquals(0xFF161122.toInt(), com.flowlynx.ui.theme.surfaceColorForTheme("system", true, true))
        assertEquals(0xFF161122.toInt(), com.flowlynx.ui.theme.surfaceColorForTheme("#B5461B", true, false))
        assertEquals(0xFF161122.toInt(), com.flowlynx.ui.theme.surfaceColorForTheme("#7B2CBF", true, true))

        // Curated palettes match exact V4 surface hexes.
        assertEquals(0xFFFCF8FF.toInt(), com.flowlynx.ui.theme.surfaceColorForTheme("#4B44D6", false, false))
        assertEquals(0xFF13131A.toInt(), com.flowlynx.ui.theme.surfaceColorForTheme("#4B44D6", false, true))
        assertEquals(0xFFFFF8F6.toInt(), com.flowlynx.ui.theme.surfaceColorForTheme("#b5461b", false, false))
        assertEquals(0xFF1A110E.toInt(), com.flowlynx.ui.theme.surfaceColorForTheme("#b5461b", false, true))

        // System & invalid fall back to Indigo Bloom surface.
        assertEquals(0xFFFCF8FF.toInt(), com.flowlynx.ui.theme.surfaceColorForTheme("system", false, false))
        assertEquals(0xFF13131A.toInt(), com.flowlynx.ui.theme.surfaceColorForTheme("system", false, true))
        assertEquals(0xFFFCF8FF.toInt(), com.flowlynx.ui.theme.surfaceColorForTheme("nope", false, false))
        assertEquals(0xFF13131A.toInt(), com.flowlynx.ui.theme.surfaceColorForTheme("nope", false, true))
    }

    // --- V4 curated palettes, 5-step tonal ladders, Obsidian-Violet, ColorScheme, Radii ---

    @Test
    fun curatedPalettes_matchExactV4TokensAndPassWcagBothModes() {
        assertEquals(7, WorkspaceTheme.PRESETS.size)
        assertEquals(WorkspaceTheme.PRESETS.size, WorkspaceTheme.PRESET_LABELS.size)
        assertEquals("System theme", WorkspaceTheme.presetLabel("system"))
        assertEquals("System theme", WorkspaceTheme.presetLabel(null))
        assertEquals("System theme", WorkspaceTheme.presetLabel("  "))
        assertNull(WorkspaceTheme.presetLabel("#7B2CBF"))
        assertNull(WorkspaceTheme.presetLabel("nope"))

        val expectedKeys = listOf(
            "#4B44D6" to "Indigo Bloom",
            "#B5461B" to "Terracotta Coral",
            "#1F6D45" to "Emerald Moss",
            "#8C5600" to "Amber Citrus",
            "#B4275B" to "Rose Berry",
            "#006A6A" to "Ocean Teal",
        )
        for ((hex, label) in expectedKeys) {
            assertEquals(label, WorkspaceTheme.presetLabel(hex))
            assertEquals(label, WorkspaceTheme.presetLabel(hex.lowercase()))
            val palette = WorkspaceTheme.paletteFor(hex.lowercase())!!
            assertEquals(hex, palette.key)
            assertEquals(label, palette.label)

            for (isDark in listOf(false, true)) {
                val expectedTokens = if (isDark) palette.dark else palette.light
                val resolved = WorkspaceTheme.deriveTonalTokens(hex.lowercase(), isPrivate = false, isDark = isDark)
                assertEquals(expectedTokens, resolved)

                // Every single role must be opaque (0xFF alpha).
                for (argb in resolved.allArgbValues()) {
                    assertEquals("Expected opaque alpha for $label (dark=$isDark)", 0xFF, (argb ushr 24) and 0xFF)
                }

                // Contrast invariants: body >= 4.5:1, large >= 3.0:1, onSurface/onSecondary/onTertiary >= 4.5:1.
                assertTrue(WorkspaceTheme.passesGate(hex, isDark))
                assertTrue(WorkspaceTheme.calculateContrast(resolved.onPrimary, resolved.primary) >= 4.5)
                assertTrue(WorkspaceTheme.calculateContrast(resolved.onPrimaryContainer, resolved.primaryContainer) >= 4.5)
                assertTrue(WorkspaceTheme.calculateContrast(resolved.primary, resolved.primaryContainer) >= 3.0)
                assertTrue(WorkspaceTheme.calculateContrast(resolved.onSecondaryContainer, resolved.secondaryContainer) >= 4.5)
                assertTrue(WorkspaceTheme.calculateContrast(resolved.onTertiaryContainer, resolved.tertiaryContainer) >= 4.5)
                assertTrue(WorkspaceTheme.calculateContrast(resolved.onSurface, resolved.surface) >= 4.5)
                assertTrue(WorkspaceTheme.calculateContrast(resolved.onSurface, resolved.surfaceContainerHighest) >= 4.5)
                assertTrue(WorkspaceTheme.calculateContrast(resolved.onSurfaceVariant, resolved.surface) >= 4.5)

                // Monotonic 5-step surfaceContainer* luminance ladder in both light and dark modes.
                if (isDark) {
                    assertTrue(WorkspaceTheme.relativeLuminance(resolved.surfaceContainerLowest) < WorkspaceTheme.relativeLuminance(resolved.surfaceContainerLow))
                    assertTrue(WorkspaceTheme.relativeLuminance(resolved.surfaceContainerLow) < WorkspaceTheme.relativeLuminance(resolved.surfaceContainer))
                    assertTrue(WorkspaceTheme.relativeLuminance(resolved.surfaceContainer) < WorkspaceTheme.relativeLuminance(resolved.surfaceContainerHigh))
                    assertTrue(WorkspaceTheme.relativeLuminance(resolved.surfaceContainerHigh) < WorkspaceTheme.relativeLuminance(resolved.surfaceContainerHighest))
                } else {
                    assertTrue(WorkspaceTheme.relativeLuminance(resolved.surfaceContainerLowest) > WorkspaceTheme.relativeLuminance(resolved.surfaceContainerLow))
                    assertTrue(WorkspaceTheme.relativeLuminance(resolved.surfaceContainerLow) > WorkspaceTheme.relativeLuminance(resolved.surfaceContainer))
                    assertTrue(WorkspaceTheme.relativeLuminance(resolved.surfaceContainer) > WorkspaceTheme.relativeLuminance(resolved.surfaceContainerHigh))
                    assertTrue(WorkspaceTheme.relativeLuminance(resolved.surfaceContainerHigh) > WorkspaceTheme.relativeLuminance(resolved.surfaceContainerHighest))
                }

                // ColorScheme reflects all 5 surfaceContainer* steps & key roles.
                val scheme = com.flowlynx.ui.theme.colorSchemeForWorkspace(
                    theme = hex.lowercase(),
                    isPrivate = false,
                    darkTheme = isDark,
                    dynamicAvailable = true,
                )
                assertEquals(androidx.compose.ui.graphics.Color(resolved.primary), scheme.primary)
                assertEquals(androidx.compose.ui.graphics.Color(resolved.onPrimary), scheme.onPrimary)
                assertEquals(androidx.compose.ui.graphics.Color(resolved.primaryContainer), scheme.primaryContainer)
                assertEquals(androidx.compose.ui.graphics.Color(resolved.onPrimaryContainer), scheme.onPrimaryContainer)
                assertEquals(androidx.compose.ui.graphics.Color(resolved.secondaryContainer), scheme.secondaryContainer)
                assertEquals(androidx.compose.ui.graphics.Color(resolved.tertiaryContainer), scheme.tertiaryContainer)
                assertEquals(androidx.compose.ui.graphics.Color(resolved.surface), scheme.surface)
                assertEquals(androidx.compose.ui.graphics.Color(resolved.surfaceContainerLowest), scheme.surfaceContainerLowest)
                assertEquals(androidx.compose.ui.graphics.Color(resolved.surfaceContainerLow), scheme.surfaceContainerLow)
                assertEquals(androidx.compose.ui.graphics.Color(resolved.surfaceContainer), scheme.surfaceContainer)
                assertEquals(androidx.compose.ui.graphics.Color(resolved.surfaceContainerHigh), scheme.surfaceContainerHigh)
                assertEquals(androidx.compose.ui.graphics.Color(resolved.surfaceContainerHighest), scheme.surfaceContainerHighest)
                assertEquals(androidx.compose.ui.graphics.Color(resolved.onSurface), scheme.onSurface)
                assertEquals(androidx.compose.ui.graphics.Color(resolved.onSurfaceVariant), scheme.onSurfaceVariant)
                assertEquals(androidx.compose.ui.graphics.Color(resolved.outlineVariant), scheme.outlineVariant)
            }
        }
    }

    @Test
    fun systemTheme_usesDynamicWhenAvailableElseIndigoBloom() {
        val fakeDynamicLight = androidx.compose.material3.lightColorScheme(
            primary = androidx.compose.ui.graphics.Color(0xFF112233),
        )
        val fakeDynamicDark = androidx.compose.material3.darkColorScheme(
            primary = androidx.compose.ui.graphics.Color(0xFFAABBCC),
        )
        for (input in listOf(null, "", "  ", "system", "SYSTEM")) {
            assertEquals(
                fakeDynamicLight,
                com.flowlynx.ui.theme.colorSchemeForWorkspace(
                    theme = input,
                    isPrivate = false,
                    darkTheme = false,
                    dynamicAvailable = true,
                    dynamicLight = fakeDynamicLight,
                    dynamicDark = fakeDynamicDark,
                ),
            )
            assertEquals(
                fakeDynamicDark,
                com.flowlynx.ui.theme.colorSchemeForWorkspace(
                    theme = input,
                    isPrivate = false,
                    darkTheme = true,
                    dynamicAvailable = true,
                    dynamicLight = fakeDynamicLight,
                    dynamicDark = fakeDynamicDark,
                ),
            )
            val fallbackLight = com.flowlynx.ui.theme.colorSchemeForWorkspace(
                theme = input,
                isPrivate = false,
                darkTheme = false,
                dynamicAvailable = false,
                dynamicLight = fakeDynamicLight,
                dynamicDark = fakeDynamicDark,
            )
            assertEquals(androidx.compose.ui.graphics.Color(0xFF4B44D6), fallbackLight.primary)
            assertEquals(androidx.compose.ui.graphics.Color(0xFFFCF8FF), fallbackLight.surface)
            assertEquals(androidx.compose.ui.graphics.Color(0xFFE9E6F2), fallbackLight.surfaceContainerHigh)

            val fallbackDark = com.flowlynx.ui.theme.colorSchemeForWorkspace(
                theme = input,
                isPrivate = false,
                darkTheme = true,
                dynamicAvailable = false,
                dynamicLight = fakeDynamicLight,
                dynamicDark = fakeDynamicDark,
            )
            assertEquals(androidx.compose.ui.graphics.Color(0xFFC2C1FF), fallbackDark.primary)
            assertEquals(androidx.compose.ui.graphics.Color(0xFF13131A), fallbackDark.surface)
            assertEquals(androidx.compose.ui.graphics.Color(0xFF2A2932), fallbackDark.surfaceContainerHigh)
        }
    }

    @Test
    fun privateMode_alwaysOverridesWithObsidianVioletInLightAndDark() {
        val fakeDynamicLight = androidx.compose.material3.lightColorScheme(
            primary = androidx.compose.ui.graphics.Color(0xFF112233),
        )
        val fakeDynamicDark = androidx.compose.material3.darkColorScheme(
            primary = androidx.compose.ui.graphics.Color(0xFFAABBCC),
        )
        for (theme in listOf(null, "system", "#4B44D6", "#B5461B", "#7B2CBF", "nope")) {
            for (isDark in listOf(false, true)) {
                val tokens = WorkspaceTheme.deriveTonalTokens(theme, isPrivate = true, isDark = isDark)
                assertEquals(WorkspaceTheme.OBSIDIAN_VIOLET_PRIVATE, tokens)
                assertEquals(0xFF161122.toInt(), tokens.surface)
                assertEquals(0xFF100C1A.toInt(), tokens.surfaceContainerLowest)
                assertEquals(0xFF1D172B.toInt(), tokens.surfaceContainerLow)
                assertEquals(0xFF231C34.toInt(), tokens.surfaceContainer)
                assertEquals(0xFF261E38.toInt(), tokens.surfaceContainerHigh)
                assertEquals(0xFF322848.toInt(), tokens.surfaceContainerHighest)
                assertEquals(0xFF452670.toInt(), tokens.primaryContainer)
                assertEquals(0xFFD8B8FF.toInt(), tokens.primary)
                for (argb in tokens.allArgbValues()) {
                    assertEquals(0xFF, (argb ushr 24) and 0xFF)
                }

                val scheme = com.flowlynx.ui.theme.colorSchemeForWorkspace(
                    theme = theme,
                    isPrivate = true,
                    darkTheme = isDark,
                    dynamicAvailable = true,
                    dynamicLight = fakeDynamicLight,
                    dynamicDark = fakeDynamicDark,
                )
                assertEquals(androidx.compose.ui.graphics.Color(0xFF161122), scheme.surface)
                assertEquals(androidx.compose.ui.graphics.Color(0xFF100C1A), scheme.surfaceContainerLowest)
                assertEquals(androidx.compose.ui.graphics.Color(0xFF1D172B), scheme.surfaceContainerLow)
                assertEquals(androidx.compose.ui.graphics.Color(0xFF231C34), scheme.surfaceContainer)
                assertEquals(androidx.compose.ui.graphics.Color(0xFF261E38), scheme.surfaceContainerHigh)
                assertEquals(androidx.compose.ui.graphics.Color(0xFF322848), scheme.surfaceContainerHighest)
                assertEquals(androidx.compose.ui.graphics.Color(0xFF452670), scheme.primaryContainer)
                assertEquals(androidx.compose.ui.graphics.Color(0xFFD8B8FF), scheme.primary)
                assertEquals(androidx.compose.ui.graphics.Color(0xFF4B3E66), scheme.outlineVariant)
            }
        }
        // Obsidian-Violet meets WCAG AA body and large contrast and monotonic dark tonal ladder.
        val priv = WorkspaceTheme.OBSIDIAN_VIOLET_PRIVATE
        assertTrue(WorkspaceTheme.calculateContrast(priv.onPrimary, priv.primary) >= 4.5)
        assertTrue(WorkspaceTheme.calculateContrast(priv.onPrimaryContainer, priv.primaryContainer) >= 4.5)
        assertTrue(WorkspaceTheme.calculateContrast(priv.primary, priv.primaryContainer) >= 3.0)
        assertTrue(WorkspaceTheme.calculateContrast(priv.onSecondaryContainer, priv.secondaryContainer) >= 4.5)
        assertTrue(WorkspaceTheme.calculateContrast(priv.onTertiaryContainer, priv.tertiaryContainer) >= 4.5)
        assertTrue(WorkspaceTheme.calculateContrast(priv.onSurface, priv.surface) >= 4.5)
        assertTrue(WorkspaceTheme.calculateContrast(priv.onSurface, priv.surfaceContainerHighest) >= 4.5)
        assertTrue(WorkspaceTheme.relativeLuminance(priv.surfaceContainerLowest) < WorkspaceTheme.relativeLuminance(priv.surfaceContainerLow))
        assertTrue(WorkspaceTheme.relativeLuminance(priv.surfaceContainerLow) < WorkspaceTheme.relativeLuminance(priv.surfaceContainer))
        assertTrue(WorkspaceTheme.relativeLuminance(priv.surfaceContainer) < WorkspaceTheme.relativeLuminance(priv.surfaceContainerHigh))
        assertTrue(WorkspaceTheme.relativeLuminance(priv.surfaceContainerHigh) < WorkspaceTheme.relativeLuminance(priv.surfaceContainerHighest))
    }

    @Test
    fun customLegacyHex_derivesOpaqueTonalLadderAndPreservesWcagAndAutoFix() {
        assertEquals(WorkspaceTheme.THEME_SYSTEM, WorkspaceTheme.autoFixToAccessibleTone("system"))
        assertEquals(WorkspaceTheme.THEME_SYSTEM, WorkspaceTheme.autoFixToAccessibleTone("SYSTEM"))
        assertEquals(WorkspaceTheme.THEME_SYSTEM, WorkspaceTheme.autoFixToAccessibleTone(null))

        for (seed in listOf("#7B2CBF", "#2E7D32", "#123456", "#000000", "#FFFFFF")) {
            val light = WorkspaceTheme.deriveTonalTokens(seed, isPrivate = false, isDark = false)
            val dark = WorkspaceTheme.deriveTonalTokens(seed, isPrivate = false, isDark = true)
            for (argb in light.allArgbValues() + dark.allArgbValues()) {
                assertEquals(0xFF, (argb ushr 24) and 0xFF)
            }
            // Monotonic 5-step tonal depth in both light and dark modes.
            assertTrue(WorkspaceTheme.relativeLuminance(light.surfaceContainerLowest) > WorkspaceTheme.relativeLuminance(light.surfaceContainerLow))
            assertTrue(WorkspaceTheme.relativeLuminance(light.surfaceContainerLow) > WorkspaceTheme.relativeLuminance(light.surfaceContainer))
            assertTrue(WorkspaceTheme.relativeLuminance(light.surfaceContainer) > WorkspaceTheme.relativeLuminance(light.surfaceContainerHigh))
            assertTrue(WorkspaceTheme.relativeLuminance(light.surfaceContainerHigh) > WorkspaceTheme.relativeLuminance(light.surfaceContainerHighest))

            assertTrue(WorkspaceTheme.relativeLuminance(dark.surfaceContainerLowest) < WorkspaceTheme.relativeLuminance(dark.surfaceContainerLow))
            assertTrue(WorkspaceTheme.relativeLuminance(dark.surfaceContainerLow) < WorkspaceTheme.relativeLuminance(dark.surfaceContainer))
            assertTrue(WorkspaceTheme.relativeLuminance(dark.surfaceContainer) < WorkspaceTheme.relativeLuminance(dark.surfaceContainerHigh))
            assertTrue(WorkspaceTheme.relativeLuminance(dark.surfaceContainerHigh) < WorkspaceTheme.relativeLuminance(dark.surfaceContainerHighest))

            // onSurface, onSurfaceVariant, onSecondaryContainer, and onTertiaryContainer keep >= 4.5:1.
            assertTrue(WorkspaceTheme.calculateContrast(light.onSecondaryContainer, light.secondaryContainer) >= 4.5)
            assertTrue(WorkspaceTheme.calculateContrast(light.onTertiaryContainer, light.tertiaryContainer) >= 4.5)
            assertTrue(WorkspaceTheme.calculateContrast(light.onSurface, light.surfaceContainerHighest) >= 4.5)
            assertTrue(WorkspaceTheme.calculateContrast(light.onSurfaceVariant, light.surfaceContainerHighest) >= 4.5)
            assertTrue(WorkspaceTheme.calculateContrast(dark.onSecondaryContainer, dark.secondaryContainer) >= 4.5)
            assertTrue(WorkspaceTheme.calculateContrast(dark.onTertiaryContainer, dark.tertiaryContainer) >= 4.5)
            assertTrue(WorkspaceTheme.calculateContrast(dark.onSurface, dark.surfaceContainerHighest) >= 4.5)
            assertTrue(WorkspaceTheme.calculateContrast(dark.onSurfaceVariant, dark.surfaceContainerHighest) >= 4.5)
        }

        // Invalid string falls back to Indigo Bloom in deriveTonalTokens & sanitizeTheme.
        for (invalid in listOf("nope", "#FFF", "#GGGGGG")) {
            assertEquals(WorkspaceManager.ERROR_BAD_THEME, WorkspaceManager.validateTheme(invalid))
            assertEquals(WorkspaceTheme.THEME_SYSTEM, WorkspaceTheme.sanitizeTheme(invalid))
            assertEquals(WorkspaceTheme.INDIGO_BLOOM.light, WorkspaceTheme.deriveTonalTokens(invalid, isPrivate = false, isDark = false))
            assertEquals(WorkspaceTheme.INDIGO_BLOOM.dark, WorkspaceTheme.deriveTonalTokens(invalid, isPrivate = false, isDark = true))
        }
    }

    @Test
    fun radiiScale_defaultVsExtraExpressive() {
        val normal = com.flowlynx.ui.theme.FlowlynxRadii.forExtraExpressive(false)
        assertEquals(28f, normal.card.value)
        assertEquals(32f, normal.sheet.value)
        assertEquals(20f, normal.cardInnerPreview.value)
        assertEquals(31f, normal.phonePill.value)
        assertEquals(36f, normal.wideRail.value)
        assertEquals(22f, normal.bubble.value)
        assertEquals(18f, normal.pinChip.value)
        assertEquals(18f, normal.actionRow.value)

        val extra = com.flowlynx.ui.theme.FlowlynxRadii.forExtraExpressive(true)
        assertEquals(34f, extra.card.value)
        assertEquals(38f, extra.sheet.value)
        assertEquals(20f, extra.cardInnerPreview.value)
        assertEquals(31f, extra.phonePill.value)
        assertEquals(36f, extra.wideRail.value)
        assertEquals(22f, extra.bubble.value)
        assertEquals(18f, extra.pinChip.value)
        assertEquals(18f, extra.actionRow.value)

        // flowlynxShapes() maps radii cleanly for both default and extra-expressive scales.
        val defaultShapes = com.flowlynx.ui.theme.flowlynxShapes(normal)
        assertEquals(androidx.compose.foundation.shape.RoundedCornerShape(normal.pinChip), defaultShapes.small)
        assertEquals(androidx.compose.foundation.shape.RoundedCornerShape(normal.bubble), defaultShapes.medium)
        assertEquals(androidx.compose.foundation.shape.RoundedCornerShape(normal.card), defaultShapes.large)
        assertEquals(androidx.compose.foundation.shape.RoundedCornerShape(normal.sheet), defaultShapes.extraLarge)

        val extraShapes = com.flowlynx.ui.theme.flowlynxShapes(extra)
        assertEquals(androidx.compose.foundation.shape.RoundedCornerShape(extra.card), extraShapes.large)
        assertEquals(androidx.compose.foundation.shape.RoundedCornerShape(extra.sheet), extraShapes.extraLarge)

        // FlowlynxMonoStyle uses offline bundled JetBrains Mono (zero network fetches).
        assertEquals(com.flowlynx.ui.theme.JetBrainsMonoFontFamily, com.flowlynx.ui.theme.FlowlynxMonoStyle.fontFamily)
        assertEquals(11f, com.flowlynx.ui.theme.FlowlynxMonoStyle.fontSize.value)
        assertEquals(15f, com.flowlynx.ui.theme.FlowlynxMonoStyle.lineHeight.value)
    }

    // --- TalkBack labels ---
    @Test
    fun themeLabels_announceIdentityAndVerdictWithoutColorAlone() {
        val systemLabel = WorkspaceManager.themeStatusLabel("system", false)
        assertTrue(systemLabel.contains("System theme"))
        assertTrue(systemLabel.contains("Pass") || systemLabel.contains("Fail"))
        val curatedLabel = WorkspaceManager.themeStatusLabel("#4b44d6", false)
        assertTrue(curatedLabel.contains("Indigo Bloom"))
        assertTrue(curatedLabel.contains("#4B44D6"))
        assertTrue(curatedLabel.contains("Pass"))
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
