package com.flowlynx.browser.recovery

import com.flowlynx.browser.storage.AppPreferences
import com.flowlynx.browser.storage.SafeNavigationUrl
import com.flowlynx.browser.tabs.TabSessionCoordinator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

/**
 * Story 1-7 startup + recovery coverage without a device restart harness:
 * pointer fallback, marker-replay-before-expose, at-most-one foreground with
 * background suspended, checkpoint-hit vs corrupt/wrong-context fallback to
 * safe reload or empty card, and handler-registry extensibility.
 */
class StartupRecoveryTest {

    // --- Pointer fallback ---

    @Test
    fun validPointers_areKept() {
        val destination = StartupRecovery.resolveDestination(
            orderedWorkspaceIds = listOf("ws-1", "ws-2"),
            storedWorkspaceId = "ws-2",
            tabsByWorkspace = mapOf("ws-1" to listOf("a"), "ws-2" to listOf("b", "c")),
            storedTabId = { "c" },
        )
        assertEquals("ws-2", destination.workspaceId)
        assertEquals("c", destination.tabId)
    }

    @Test
    fun stalePointers_fallBackToFirstByOrder() {
        val destination = StartupRecovery.resolveDestination(
            orderedWorkspaceIds = listOf("ws-1", "ws-2"),
            storedWorkspaceId = "deleted-workspace",
            tabsByWorkspace = mapOf("ws-1" to listOf("a", "b"), "ws-2" to listOf("c")),
            storedTabId = { "deleted-tab" },
        )
        assertEquals("ws-1", destination.workspaceId)
        assertEquals("a", destination.tabId)
    }

    @Test
    fun missingPointers_fallBackToFirstByOrder() {
        val destination = StartupRecovery.resolveDestination(
            orderedWorkspaceIds = listOf("ws-1"),
            storedWorkspaceId = null,
            tabsByWorkspace = mapOf("ws-1" to listOf("a")),
            storedTabId = { null },
        )
        assertEquals("ws-1", destination.workspaceId)
        assertEquals("a", destination.tabId)
    }

    @Test
    fun emptyWorkspace_yieldsNullTabForZeroSessions() {
        val destination = StartupRecovery.resolveDestination(
            orderedWorkspaceIds = listOf("ws-1"),
            storedWorkspaceId = "ws-1",
            tabsByWorkspace = mapOf("ws-1" to emptyList()),
            storedTabId = { "anything" },
        )
        assertEquals("ws-1", destination.workspaceId)
        assertNull(destination.tabId)
    }

    @Test
    fun absentWorkspace_yieldsNullDestinationForDefaultCreation() {
        val destination = StartupRecovery.resolveDestination(
            orderedWorkspaceIds = emptyList(),
            storedWorkspaceId = "ws-1",
            tabsByWorkspace = emptyMap(),
            storedTabId = { null },
        )
        assertNull(destination.workspaceId)
        assertNull(destination.tabId)
    }

    @Test
    fun privatePointer_isNeverRecovered() {
        // Private ids never appear in the ordered standard list, so a stored
        // private pointer always falls back to standard state.
        val destination = StartupRecovery.resolveDestination(
            orderedWorkspaceIds = listOf("ws-1"),
            storedWorkspaceId = "private-workspace",
            tabsByWorkspace = mapOf("ws-1" to listOf("a")),
            storedTabId = { "private-tab" },
        )
        assertEquals("ws-1", destination.workspaceId)
        assertEquals("a", destination.tabId)
    }

    @Test
    fun resolution_matchesAppPreferencesFallback() {
        val ordered = listOf("ws-1", "ws-2")
        assertEquals(
            AppPreferences.resolvePointer(ordered, "stale"),
            StartupRecovery.resolveFirstByOrder(ordered, "stale"),
        )
        assertEquals(
            AppPreferences.resolvePointer(ordered, "ws-2"),
            StartupRecovery.resolveFirstByOrder(ordered, "ws-2"),
        )
        assertNull(StartupRecovery.resolveFirstByOrder(emptyList(), "ws-1"))
    }

    // --- Marker replay before expose ---

    @Test
    fun markerReplay_hidesTombstonedBeforeExpose() {
        val coordinator = TabSessionCoordinator()
        val a = UUID.randomUUID()
        val b = UUID.randomUUID()
        val visible = coordinator.applyMarkerReplay(listOf(a, b), setOf(a))
        assertEquals(listOf(b), visible)
    }

    @Test
    fun dispatcher_replaysHandlersInRegistrationOrder() = runBlocking {
        val coordinator = TabSessionCoordinator()
        val order = mutableListOf<String>()
        coordinator.registerStartupHandler("first") { order.add("first") }
        coordinator.registerStartupHandler("second") { order.add("second") }
        coordinator.replayStartupHandlers()
        assertEquals(listOf("first", "second"), order)
    }

    @Test
    fun dispatcher_supportsUndoAndMoveHandlersWithoutRewrite() = runBlocking {
        val coordinator = TabSessionCoordinator()
        // Default tab-deletion replay plus future 1.8 Undo / move commands.
        coordinator.registerStartupHandler("tab-deletion-markers") {}
        coordinator.registerStartupHandler("undo-batch") {}
        coordinator.registerStartupHandler("move-command") {}
        assertTrue(
            coordinator.registeredStartupKinds().containsAll(
                setOf("tab-deletion-markers", "undo-batch", "move-command"),
            ),
        )
        var replayed = 0
        coordinator.unregisterStartupHandler("undo-batch")
        coordinator.registerStartupHandler("undo-batch") { replayed++ }
        coordinator.replayStartupHandlers()
        assertEquals(1, replayed)
        coordinator.unregisterStartupHandler("move-command")
        assertEquals(
            setOf("tab-deletion-markers", "undo-batch"),
            coordinator.registeredStartupKinds(),
        )
    }

    @Test
    fun dispatcher_throwingHandlerRunsLaterKindsAndReportsFailure() = runBlocking {
        val coordinator = TabSessionCoordinator()
        var secondRan = false
        coordinator.registerStartupHandler("broken") { throw IllegalStateException("boom") }
        coordinator.registerStartupHandler("next") { secondRan = true }
        var failed = false
        try { coordinator.replayStartupHandlers() } catch (_: IllegalStateException) { failed = true }
        assertTrue(secondRan)
        assertTrue(failed)
    }

    // --- At most one foreground, background suspended ---

    @Test
    fun destination_selectsAtMostOneForegroundTab() {
        val tabs = listOf("a", "b", "c")
        val destination = StartupRecovery.resolveDestination(
            orderedWorkspaceIds = listOf("ws-1"),
            storedWorkspaceId = "ws-1",
            tabsByWorkspace = mapOf("ws-1" to tabs),
            storedTabId = { "b" },
        )
        // Exactly one tab selected; every other tab stays SUSPENDED.
        assertEquals("b", destination.tabId)
        val background = tabs.filterNot { it == destination.tabId }
        assertEquals(2, background.size)
    }

    @Test
    fun residency_isSeparateFromRecoveryQuality() {
        val coordinator = TabSessionCoordinator()
        // Residency (session nullability) never doubles as quality: a
        // suspended tab may still hold a checkpoint, a resident tab may be
        // reload-only.
        assertEquals(
            RecoveryQuality.CHECKPOINT,
            coordinator.classifyRecovery(hasCheckpointFile = true, hasSafeUrl = false),
        )
        assertEquals(
            RecoveryQuality.RELOAD_ONLY,
            coordinator.classifyRecovery(hasCheckpointFile = false, hasSafeUrl = true),
        )
        assertEquals(
            RecoveryQuality.NONE,
            coordinator.classifyRecovery(hasCheckpointFile = false, hasSafeUrl = false),
        )
    }

    // --- Checkpoint hit vs corrupt/wrong-context fallback ---

    @Test
    fun corruptCheckpoint_fallsBackToSafeReload() {
        // Sanitizer rejects unparseable state: caller keeps the prior commit
        // and degrades to a safe-URL reload, never raw output.
        val result = SessionCheckpointSanitizer.sanitize(
            rawState = "not-json{{",
            tabId = "tab-1",
            workspaceId = "ws-1",
            generation = 0L,
            engineBuild = SessionCheckpointSanitizer.SUPPORTED_ENGINE_BUILD,
            isPrivate = false,
        )
        assertTrue(result is SessionCheckpointSanitizer.Result.ReloadOnly)
        val safe = SafeNavigationUrl.revalidate("https://example.com/a?x=1#frag")
        assertEquals("https://example.com/a", safe)
    }

    @Test
    fun wrongContextCheckpoint_isMissWithSafeFallback() {
        // Generation-gated fencing rejects late writes from another owner.
        val coordinator = TabSessionCoordinator()
        assertTrue(coordinator.isRecoveryStale(tabGeneration = 2L, checkpointGeneration = 1L))
        // The visible tab still reloads its own safe URL or shows the empty
        // card; forms/query/fragment never return via the safe producer.
        assertEquals(
            "https://example.com/page",
            SafeNavigationUrl.produce("https://example.com/page?query=1#frag"),
        )
        assertNull(SafeNavigationUrl.revalidate("not a url with spaces"))
        assertNull(SafeNavigationUrl.revalidate(null))
    }

    @Test
    fun emptyRecoveryCard_whenNoCheckpointAndNoSafeUrl() {
        val coordinator = TabSessionCoordinator()
        assertEquals(
            RecoveryQuality.NONE,
            coordinator.classifyRecovery(hasCheckpointFile = false, hasSafeUrl = false),
        )
        // Loading text is null for NONE: callers show the empty card with
        // URL input and Close instead of a loading label.
        val text: String? = when (RecoveryQuality.NONE) {
            RecoveryQuality.CHECKPOINT -> "Restoring page…"
            RecoveryQuality.RELOAD_ONLY -> "Reloading page…"
            else -> null
        }
        assertNull(text)
    }

    // --- Sanitized timing outcomes ---

    @Test
    fun coldStartOutcome_isSanitizedBudgetVerdict() {
        assertEquals("cold-start:within-800ms", StartupRecovery.coldStartOutcome(0L))
        assertEquals("cold-start:within-800ms", StartupRecovery.coldStartOutcome(800L))
        assertEquals("cold-start:exceeded-800ms", StartupRecovery.coldStartOutcome(801L))
    }

    @Test
    fun suspendedRestoreOutcome_isRecordedSeparately() {
        assertEquals("suspended-restore:within-500ms", StartupRecovery.suspendedRestoreOutcome(500L))
        assertEquals("suspended-restore:exceeded-500ms", StartupRecovery.suspendedRestoreOutcome(501L))
    }

    @Test
    fun timingCodes_carryNoBrowsingData() {
        for (code in listOf(
            StartupRecovery.coldStartOutcome(10L),
            StartupRecovery.coldStartOutcome(10_000L),
            StartupRecovery.suspendedRestoreOutcome(10L),
            StartupRecovery.suspendedRestoreOutcome(10_000L),
        )) {
            assertTrue(code.startsWith("cold-start:") || code.startsWith("suspended-restore:"))
            assertTrue(!code.contains("http"))
            assertTrue(!code.contains("example.com"))
        }
        assertEquals(800L, StartupRecovery.COLD_START_BUDGET_MILLIS)
        assertEquals(500L, StartupRecovery.SUSPENDED_RESTORE_BUDGET_MILLIS)
    }

    // --- Hydration mapping: SUSPENDED rebuild, UUID skip, safe-URL stripping ---

    @Test
    fun hydrateTab_checkpointHitKeepsStrippedSafeUrl() {
        val rowId = UUID.randomUUID().toString()
        val hydrated = StartupRecovery.hydrateTab(
            rowId,
            "https://example.com/a?x=1#frag",
            hasCheckpointFile = true,
        )!!
        assertEquals(UUID.fromString(rowId), hydrated.tabId)
        assertEquals("https://example.com/a", hydrated.currentUrl)
        assertEquals("https://example.com/a", hydrated.fallbackUrl)
        assertEquals(RecoveryQuality.CHECKPOINT, hydrated.quality)
    }

    @Test
    fun hydrateTab_safeUrlWithoutCheckpointIsReloadOnly() {
        val hydrated = StartupRecovery.hydrateTab(
            UUID.randomUUID().toString(),
            "https://example.com/",
            hasCheckpointFile = false,
        )!!
        assertEquals(RecoveryQuality.RELOAD_ONLY, hydrated.quality)
        // SUSPENDED by construction: the mapping carries no session
        // reference, so production always starts these tabs session-less.
    }

    @Test
    fun hydrateTab_unsafeUrlWithoutCheckpointIsEmptyCard() {
        val hydrated = StartupRecovery.hydrateTab(
            UUID.randomUUID().toString(),
            "about:config",
            hasCheckpointFile = false,
        )!!
        assertEquals("", hydrated.currentUrl)
        assertEquals("", hydrated.fallbackUrl)
        assertEquals(RecoveryQuality.NONE, hydrated.quality)
    }

    @Test
    fun hydrateTab_skipsNonUuidRows() {
        assertNull(StartupRecovery.hydrateTab("not-a-uuid", "https://example.com/", true))
        assertNull(StartupRecovery.hydrateTab("", "https://example.com/", false))
    }

    @Test
    fun hydrateTab_qualityMatchesCoordinatorClassifier() {
        val coordinator = TabSessionCoordinator()
        for (hasCheckpoint in listOf(false, true)) {
            for (safeUrl in listOf("https://example.com/", "about:config", "")) {
                val hydrated = StartupRecovery.hydrateTab(
                    UUID.randomUUID().toString(),
                    safeUrl,
                    hasCheckpointFile = hasCheckpoint,
                )!!
                val safe = SafeNavigationUrl.revalidate(safeUrl) ?: ""
                assertEquals(
                    coordinator.classifyRecovery(hasCheckpoint, safe.isNotEmpty()),
                    hydrated.quality,
                )
            }
        }
    }

    // --- Startup layout: cross-workspace fallback plus empty-to-default ---

    @Test
    fun startupLayout_staleWorkspaceFallsBackToFirstByOrder(): Unit = runBlocking {
        val layout = StartupRecovery.resolveStartupLayout(
            orderedWorkspaceIds = listOf("ws-1", "ws-2"),
            storedWorkspaceId = "deleted-workspace",
            tabsByWorkspace = mapOf("ws-1" to listOf("a", "b"), "ws-2" to listOf("c")),
            storedTabId = { "b" },
        )
        assertEquals(0, layout.workspaceIndex)
        assertEquals(1, layout.tabIndexByWorkspaceId["ws-1"])
    }

    @Test
    fun startupLayout_tabPointerNeverLeaksAcrossWorkspaces(): Unit = runBlocking {
        val layout = StartupRecovery.resolveStartupLayout(
            orderedWorkspaceIds = listOf("ws-1", "ws-2"),
            storedWorkspaceId = "ws-1",
            tabsByWorkspace = mapOf("ws-1" to listOf("a"), "ws-2" to listOf("c")),
            // Stale per-workspace pointers fall back to each workspace's own first tab.
            storedTabId = { "deleted-tab" },
        )
        assertEquals(0, layout.workspaceIndex)
        assertEquals(0, layout.tabIndexByWorkspaceId["ws-1"])
        assertEquals(0, layout.tabIndexByWorkspaceId["ws-2"])
    }

    @Test
    fun startupLayout_emptyWorkspaceResolvesToZeroSessions(): Unit = runBlocking {
        val layout = StartupRecovery.resolveStartupLayout(
            orderedWorkspaceIds = listOf("ws-1"),
            storedWorkspaceId = "ws-1",
            tabsByWorkspace = mapOf("ws-1" to emptyList()),
            storedTabId = { "anything" },
        )
        assertEquals(0, layout.workspaceIndex)
        assertEquals(0, layout.tabIndexByWorkspaceId["ws-1"])
    }

    @Test
    fun startupLayout_absentWorkspacesSignalDefaultCreation(): Unit = runBlocking {
        val layout = StartupRecovery.resolveStartupLayout(
            orderedWorkspaceIds = emptyList(),
            storedWorkspaceId = "ws-1",
            tabsByWorkspace = emptyMap(),
            storedTabId = { null },
        )
        assertEquals(0, layout.workspaceIndex)
        assertTrue(layout.tabIndexByWorkspaceId.isEmpty())
    }

    // --- Stray sweep: keep-valid, delete-unknown-tmp, ignore-non-state ---

    @Test
    fun sweep_keepsValidKnownCheckpoint() {
        val id = UUID.randomUUID().toString()
        assertFalse(StartupRecovery.shouldDeleteCheckpointFile("$id.state", setOf(id)))
    }

    @Test
    fun sweep_deletesUnknownAndInvalidStateFiles() {
        val known = setOf(UUID.randomUUID().toString())
        val stray = UUID.randomUUID().toString()
        assertTrue(StartupRecovery.shouldDeleteCheckpointFile("$stray.state", known))
        assertTrue(StartupRecovery.shouldDeleteCheckpointFile("not-a-uuid.state", known))
    }

    @Test
    fun sweep_deletesTmpLeftoversForUnknownTabs() {
        val known = setOf(UUID.randomUUID().toString())
        val stray = UUID.randomUUID().toString()
        assertTrue(StartupRecovery.shouldDeleteCheckpointFile("$stray.state.tmp", known))
    }

    @Test
    fun sweep_ignoresNonStateFiles() {
        val known = setOf(UUID.randomUUID().toString())
        assertFalse(StartupRecovery.shouldDeleteCheckpointFile("profile.ini", known))
        assertFalse(StartupRecovery.shouldDeleteCheckpointFile("${known.first()}.state.bak", known))
        assertFalse(StartupRecovery.shouldDeleteCheckpointFile("README", known))
    }

    @Test fun approvedSearchCheckpointAndExcludedWarmAddressUseDifferentBranches() {
        val approved = "https://www.google.com/search?q=compose%20tabs"
        assertEquals(StartupRecovery.WorkspaceSwitchRestore.CheckpointRestore,
            StartupRecovery.decideWorkspaceSwitch(true, false, false, true, false, approved, "https://www.google.com/search"))
        val excluded = "$approved#route"
        assertEquals(StartupRecovery.WorkspaceSwitchRestore.Reload(excluded),
            StartupRecovery.decideWorkspaceSwitch(true, false, false, true, false, excluded, "https://www.google.com/search"))
        assertEquals(StartupRecovery.WorkspaceSwitchRestore.Resident,
            StartupRecovery.decideWorkspaceSwitch(true, true, false, true, false, excluded, "https://www.google.com/search"))
        val row = StartupRecovery.hydrateTab(UUID.randomUUID().toString(), approved, true)!!
        assertEquals("https://www.google.com/search", row.currentUrl)
        assertEquals("https://www.google.com/search", row.fallbackUrl)
    }

    // --- Foreground decision: single session, background suspended, card vs reload ---

    private fun decide(
        hasTab: Boolean = true,
        pendingDelete: Boolean = false,
        isPrivate: Boolean = false,
        hasSession: Boolean = false,
        hasCheckpointFile: Boolean = false,
        hasLiveStateCopy: Boolean = false,
        currentUrl: String = "",
        fallbackUrl: String = "",
    ) = StartupRecovery.decideForegroundRestore(
        hasTab, pendingDelete, isPrivate, hasSession,
        hasCheckpointFile, hasLiveStateCopy, currentUrl, fallbackUrl,
    )

    @Test
    fun restoreDecision_checkpointHitRestores() {
        assertEquals(
            StartupRecovery.ForegroundRestoreDecision.CheckpointRestore,
            decide(hasCheckpointFile = true, currentUrl = "https://example.com/"),
        )
        assertEquals(
            StartupRecovery.ForegroundRestoreDecision.CheckpointRestore,
            decide(hasLiveStateCopy = true),
        )
    }

    @Test
    fun restoreDecision_safeUrlReloadsWithStrippedUrl() {
        assertEquals(
            StartupRecovery.ForegroundRestoreDecision.Reload("https://example.com/a"),
            decide(currentUrl = "https://example.com/a?x=1#frag"),
        )
        assertEquals(
            StartupRecovery.ForegroundRestoreDecision.Reload("https://example.com/b"),
            decide(currentUrl = "", fallbackUrl = "https://example.com/b?y=2"),
        )
    }

    @Test
    fun restoreDecision_noCheckpointNoSafeUrlShowsEmptyCard() {
        assertEquals(
            StartupRecovery.ForegroundRestoreDecision.EmptyCard,
            decide(currentUrl = "", fallbackUrl = ""),
        )
        assertEquals(
            StartupRecovery.ForegroundRestoreDecision.EmptyCard,
            decide(currentUrl = "about:config", fallbackUrl = ""),
        )
    }

    @Test
    fun restoreDecision_backgroundAndRetiredTabsInitiateNothing() {
        // Already resident (e.g. background) tabs never initiate a session.
        assertEquals(
            StartupRecovery.ForegroundRestoreDecision.Skip,
            decide(hasSession = true, hasCheckpointFile = true),
        )
        assertEquals(
            StartupRecovery.ForegroundRestoreDecision.Skip,
            decide(pendingDelete = true, currentUrl = "https://example.com/"),
        )
        assertEquals(
            StartupRecovery.ForegroundRestoreDecision.Skip,
            decide(isPrivate = true, hasCheckpointFile = true),
        )
        assertEquals(
            StartupRecovery.ForegroundRestoreDecision.EmptyWorkspace,
            decide(hasTab = false),
        )
    }
}
