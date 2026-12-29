package com.flowlynx.browser.storage

import com.flowlynx.browser.tabs.TabSessionCoordinator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Spec 6.4 purge guards: scope isolation, capability matrix, generation
 * rejection of late callbacks, marker replay before expose, private
 * RAM-only, cancel-no-op, and failure-retry pins. Pure JVM (no
 * Android/Gecko types); never carries URLs or browsing data.
 */
class BrowsingDataPurgeTest {

    private val coordinator = TabSessionCoordinator()

    @Test
    fun emptySelection_isBlockedCancelNoOp() {
        val selection = BrowsingDataPurge.Selection(
            emptySet(),
            BrowsingDataPurge.Scope.ACTIVE_WORKSPACE,
        )
        val support = BrowsingDataPurge.supportFor(selection)
        assertTrue(support is BrowsingDataPurge.Support.Blocked)
        assertEquals(
            BrowsingDataPurge.BLOCKED_NO_CATEGORY,
            (support as BrowsingDataPurge.Support.Blocked).reasonCode,
        )
        assertFalse(BrowsingDataPurge.isSelectionCommittable(emptySet()))
        // Cancel/no-op never touches the engine.
        assertEquals(0L, BrowsingDataPurge.globalEngineFlagsFor(emptySet()))
        assertFalse(BrowsingDataPurge.needsWorkspaceEngineClear(emptySet()))
        assertFalse(BrowsingDataPurge.needsGlobalEngineClear(emptySet()))
    }

    @Test fun fullMatrix_blocksUnsupportedAndMixedSelections() {
        for (bits in 0..7) for (scope in BrowsingDataPurge.Scope.entries)
            for (privateOpen in listOf(false, true)) for (verified in listOf(false, true)) {
                val categories = BrowsingDataPurge.categoriesFromBits(bits)
                val selection = BrowsingDataPurge.Selection(categories, scope)
                val expectedReason = when {
                    bits == 0 -> BrowsingDataPurge.BLOCKED_NO_CATEGORY
                    scope == BrowsingDataPurge.Scope.ACTIVE_WORKSPACE && bits and 2 != 0 -> BrowsingDataPurge.BLOCKED_WORKSPACE_COOKIES
                    scope == BrowsingDataPurge.Scope.ACTIVE_WORKSPACE && bits and 4 != 0 -> BrowsingDataPurge.BLOCKED_WORKSPACE_CACHE
                    privateOpen && !verified && bits and 6 != 0 -> BrowsingDataPurge.BLOCKED_PRIVATE_GLOBAL
                    else -> null
                }
                val support = BrowsingDataPurge.supportFor(selection, privateOpen, verified)
                assertEquals(expectedReason, (support as? BrowsingDataPurge.Support.Blocked)?.reasonCode)
                assertEquals(expectedReason == null, BrowsingDataPurge.isSelectionCommittable(selection, privateOpen, verified))
            }
    }

    @Test fun confirmedOperationCopiesCategoriesAndTarget() {
        val categories = mutableSetOf(BrowsingDataPurge.Category.HISTORY)
        val id = java.util.UUID.randomUUID()
        val operation = BrowsingDataPurge.ConfirmedPurge(categories, BrowsingDataPurge.Target.Workspace(id))
        categories.add(BrowsingDataPurge.Category.CACHE)
        assertEquals(setOf(BrowsingDataPurge.Category.HISTORY), operation.categories)
        assertEquals(BrowsingDataPurge.Target.Workspace(id), operation.target)
        assertFalse(BrowsingDataPurge.shouldClearPreviews(setOf(BrowsingDataPurge.Category.COOKIES_SITE_DATA)))
        assertTrue(BrowsingDataPurge.shouldClearPreviews(setOf(BrowsingDataPurge.Category.CACHE)))
    }

    @Test
    fun globalFlags_areCategoryIsolated() {
        val cookiesFlags = BrowsingDataPurge.globalEngineFlagsFor(
            setOf(BrowsingDataPurge.Category.COOKIES_SITE_DATA),
        )
        val cacheFlags = BrowsingDataPurge.globalEngineFlagsFor(
            setOf(BrowsingDataPurge.Category.CACHE),
        )
        // Cookie flags never include cache bits; cache never includes cookie/storage bits.
        assertEquals(0L, cookiesFlags and BrowsingDataPurge.ENGINE_ALL_CACHES)
        assertEquals(
            0L,
            cacheFlags and (
                BrowsingDataPurge.ENGINE_COOKIES or BrowsingDataPurge.ENGINE_DOM_STORAGES or
                    BrowsingDataPurge.ENGINE_AUTH_SESSIONS or BrowsingDataPurge.ENGINE_PERMISSIONS
                ),
        )
        // History alone needs no engine call in either scope.
        assertEquals(0L, BrowsingDataPurge.globalEngineFlagsFor(setOf(BrowsingDataPurge.Category.HISTORY)))
        assertFalse(
            BrowsingDataPurge.needsGlobalEngineClear(setOf(BrowsingDataPurge.Category.HISTORY)),
        )
        // Combined selection unions both flag sets exactly.
        val combined = BrowsingDataPurge.globalEngineFlagsFor(
            setOf(BrowsingDataPurge.Category.COOKIES_SITE_DATA, BrowsingDataPurge.Category.CACHE),
        )
        assertEquals(cookiesFlags or cacheFlags, combined)
    }

    @Test
    fun workspaceScope_engineMatrix() {
        // The void context clear remains a legacy replay decision; fresh engine categories block.
        assertTrue(
            BrowsingDataPurge.needsWorkspaceEngineClear(
                setOf(BrowsingDataPurge.Category.COOKIES_SITE_DATA),
            ),
        )
        assertFalse(
            BrowsingDataPurge.needsWorkspaceEngineClear(
                setOf(BrowsingDataPurge.Category.CACHE),
            ),
        )
        assertFalse(
            BrowsingDataPurge.needsWorkspaceEngineClear(
                setOf(BrowsingDataPurge.Category.HISTORY),
            ),
        )
        assertTrue(BrowsingDataPurge.workspaceEngineClearsFullContext())
    }

    @Test
    fun scopeIsolation_activeTouchesOnlyActive() {
        val ordered = listOf("ws-a", "ws-b", "ws-c")
        assertEquals(
            listOf("ws-b"),
            BrowsingDataPurge.affectedWorkspaceIds(
                "ws-b",
                ordered,
                BrowsingDataPurge.Scope.ACTIVE_WORKSPACE,
            ),
        )
        assertEquals(
            ordered,
            BrowsingDataPurge.affectedWorkspaceIds(
                "ws-b",
                ordered,
                BrowsingDataPurge.Scope.ALL_WORKSPACES,
            ),
        )
        // Unknown active id touches nothing (never over-clears).
        assertTrue(
            BrowsingDataPurge.affectedWorkspaceIds(
                "ws-unknown",
                ordered,
                BrowsingDataPurge.Scope.ACTIVE_WORKSPACE,
            ).isEmpty(),
        )
        assertTrue(
            BrowsingDataPurge.affectedWorkspaceIds(
                null,
                ordered,
                BrowsingDataPurge.Scope.ACTIVE_WORKSPACE,
            ).isEmpty(),
        )
    }

    @Test
    fun generationBump_rejectsLateCallbacks() {
        var tabGeneration = 4L
        val callbackGeneration = 4L
        assertFalse(coordinator.isStaleCallback(tabGeneration, callbackGeneration))
        assertFalse(coordinator.isRecoveryStale(tabGeneration, callbackGeneration))
        // Purge bumps the generation: late callbacks with the old generation
        // are rejected so pre-purge state cannot regenerate.
        tabGeneration += 1
        assertTrue(coordinator.isStaleCallback(tabGeneration, callbackGeneration))
        assertTrue(coordinator.isRecoveryStale(tabGeneration, callbackGeneration))
    }

    @Test
    fun purgeEpoch_staleCommitsRejected() {
        val epoch = coordinator.beginBrowsingDataPurge()
        assertTrue(coordinator.shouldCommitPurge(wasCancelled = false, epochStale = false))
        // Cancel never commits (cancel-no-op pin).
        assertFalse(coordinator.shouldCommitPurge(wasCancelled = true, epochStale = false))
        // A superseding run invalidates the older epoch (failure-retry pin).
        coordinator.invalidateBrowsingDataPurge()
        assertTrue(coordinator.isBrowsingDataPurgeStale(epoch))
        assertFalse(
            coordinator.shouldCommitPurge(
                wasCancelled = false,
                epochStale = coordinator.isBrowsingDataPurgeStale(epoch),
            ),
        )
        val fresh = coordinator.currentPurgeEpoch()
        assertFalse(coordinator.isBrowsingDataPurgeStale(fresh))
    }

    @Test
    fun markerBits_roundTrip() {
        val categories = setOf(
            BrowsingDataPurge.Category.HISTORY,
            BrowsingDataPurge.Category.CACHE,
        )
        val bits = BrowsingDataPurge.categoriesToBits(categories)
        assertEquals(categories, BrowsingDataPurge.categoriesFromBits(bits))
        assertEquals(
            BrowsingDataPurge.HISTORY_BIT or BrowsingDataPurge.CACHE_BIT,
            bits,
        )
        // Scope keys: one workspace id, or ALL for global.
        assertEquals(
            "ws-a",
            BrowsingDataPurge.scopeKeyFor(BrowsingDataPurge.Scope.ACTIVE_WORKSPACE, "ws-a"),
        )
        assertEquals(
            BrowsingDataPurge.ALL_SCOPE_KEY,
            BrowsingDataPurge.scopeKeyFor(BrowsingDataPurge.Scope.ALL_WORKSPACES, "ws-a"),
        )
    }

    @Test
    fun replayBeforeExpose_clearsOnlyAffectedHistory() {
        val rows = listOf(
            BrowsingDataPurge.PurgeRow("ws-a", "tab-1"),
            BrowsingDataPurge.PurgeRow("ws-a", "tab-2"),
            BrowsingDataPurge.PurgeRow("ws-b", "tab-3"),
        )
        // Workspace marker clears history URLs for its workspace only.
        val workspaceCleared = BrowsingDataPurge.rowsRequiringHistoryClear(
            listOf(BrowsingDataPurge.MarkerSpec("ws-a", BrowsingDataPurge.HISTORY_BIT)),
            rows,
        )
        assertEquals(setOf("tab-1", "tab-2"), workspaceCleared)
        // Global marker clears every row; unaffected fixtures never appear otherwise.
        val globalCleared = BrowsingDataPurge.rowsRequiringHistoryClear(
            listOf(
                BrowsingDataPurge.MarkerSpec(
                    BrowsingDataPurge.ALL_SCOPE_KEY,
                    BrowsingDataPurge.HISTORY_BIT,
                ),
            ),
            rows,
        )
        assertEquals(setOf("tab-1", "tab-2", "tab-3"), globalCleared)
        // Non-history markers clear no URLs.
        val noneCleared = BrowsingDataPurge.rowsRequiringHistoryClear(
            listOf(
                BrowsingDataPurge.MarkerSpec(
                    "ws-a",
                    BrowsingDataPurge.COOKIES_BIT or BrowsingDataPurge.CACHE_BIT,
                ),
            ),
            rows,
        )
        assertTrue(noneCleared.isEmpty())
    }

    @Test
    fun privatePurge_isRamOnly() {
        // Private scopes never durably write and never trigger engine clears.
        assertFalse(BrowsingDataPurge.shouldWriteDurable(isPrivate = true))
        assertTrue(BrowsingDataPurge.shouldWriteDurable(isPrivate = false))
        assertFalse(BrowsingDataPurge.shouldClearEngineForPrivate())
    }

    @Test
    fun confirmation_explainsEffectsWithoutBrowsingData() {
        val activeName = "Work"
        val effects = BrowsingDataPurge.confirmationEffects(
            BrowsingDataPurge.Selection(
                setOf(
                    BrowsingDataPurge.Category.HISTORY,
                    BrowsingDataPurge.Category.COOKIES_SITE_DATA,
                    BrowsingDataPurge.Category.CACHE,
                ),
                BrowsingDataPurge.Scope.ACTIVE_WORKSPACE,
            ),
            activeName,
        )
        val joined = effects.joinToString("\n")
        assertTrue(joined.contains("Work"))
        assertTrue(joined.contains("history", ignoreCase = true))
        assertTrue(joined.contains("cookies", ignoreCase = true))
        assertTrue(joined.contains("cached files", ignoreCase = true))
        // Workspace identity preserved note always present.
        assertTrue(joined.contains("order", ignoreCase = true))
        assertFalse(joined.contains("whole workspace context", ignoreCase = true))
        assertTrue(BrowsingDataPurge.confirmationEffects(BrowsingDataPurge.Selection(
            setOf(BrowsingDataPurge.Category.HISTORY), BrowsingDataPurge.Scope.ALL_WORKSPACES), null)
            .joinToString().contains("including any opened before clearing completes"))
        // Nothing sensitive: no URLs, queries, or fragments leak into text.
        assertFalse(joined.contains("http"))
        assertFalse(joined.contains("?"))
        assertFalse(joined.contains("#"))
    }

    @Test
    fun clearHistory_preservesOpenTabsByDefaultAndClosesOnlyWhenOptedIn() {
        val defaultHistory = BrowsingDataPurge.Selection(
            categories = setOf(BrowsingDataPurge.Category.HISTORY),
            scope = BrowsingDataPurge.Scope.ACTIVE_WORKSPACE,
        )
        assertFalse(defaultHistory.closeOpenTabs)
        assertFalse(BrowsingDataPurge.shouldCloseOpenTabs(defaultHistory.closeOpenTabs))
        assertFalse(BrowsingDataPurge.shouldClearDurableTabUrls(defaultHistory.categories, defaultHistory.closeOpenTabs))
        assertTrue(BrowsingDataPurge.shouldClearHistoryUrls(defaultHistory.categories))
        val defaultEffects = BrowsingDataPurge.confirmationEffects(defaultHistory, "Personal").joinToString("\n")
        assertTrue(defaultEffects.contains("open tabs stay open", ignoreCase = true))
        assertFalse(defaultEffects.contains("Closes open tabs", ignoreCase = true))

        val closeTabsSelection = BrowsingDataPurge.Selection(
            categories = setOf(BrowsingDataPurge.Category.HISTORY),
            scope = BrowsingDataPurge.Scope.ACTIVE_WORKSPACE,
            closeOpenTabs = true,
        )
        assertTrue(BrowsingDataPurge.shouldCloseOpenTabs(closeTabsSelection.closeOpenTabs))
        assertTrue(BrowsingDataPurge.shouldClearDurableTabUrls(closeTabsSelection.categories, closeTabsSelection.closeOpenTabs))
        val closeEffects = BrowsingDataPurge.confirmationEffects(closeTabsSelection, "Personal").joinToString("\n")
        assertTrue(closeEffects.contains("Closes open tabs", ignoreCase = true))

        // Close open tabs alone is also a committable purge selection.
        val closeOnly = BrowsingDataPurge.Selection(
            categories = emptySet(),
            scope = BrowsingDataPurge.Scope.ACTIVE_WORKSPACE,
            closeOpenTabs = true,
        )
        assertTrue(BrowsingDataPurge.isSelectionCommittable(closeOnly))
        val bitsWithClose = BrowsingDataPurge.markerBitsFor(setOf(BrowsingDataPurge.Category.HISTORY), closeOpenTabs = true)
        assertTrue(BrowsingDataPurge.hasCloseOpenTabsBit(bitsWithClose))
        assertEquals(setOf(BrowsingDataPurge.Category.HISTORY), BrowsingDataPurge.categoriesFromBits(bitsWithClose))
    }
}
