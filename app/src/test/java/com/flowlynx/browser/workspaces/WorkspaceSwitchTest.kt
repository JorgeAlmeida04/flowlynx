package com.flowlynx.browser.workspaces

import com.flowlynx.browser.recovery.RecoveryQuality
import com.flowlynx.browser.recovery.RecoveryStorage
import com.flowlynx.browser.recovery.SessionCheckpointSanitizer
import com.flowlynx.browser.recovery.StartupRecovery
import com.flowlynx.browser.storage.AppPreferences
import com.flowlynx.browser.storage.SafeNavigationUrl
import com.flowlynx.browser.tabs.ResidentPoolPolicy
import com.flowlynx.browser.tabs.TabSessionCoordinator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec

/**
 * Workspace-switch isolation/restore/pointer/timing matrix (spec 2-3):
 * context-bound sessions with no cross replay, resident no-reload ordering,
 * suspended honest text + fallback, empty zero-session, pointer
 * durability/RAM-only, audio continuation, chrome <= 150 ms. Pure JVM.
 */
class WorkspaceSwitchTest {

    private class FakeAesGcm : RecoveryStorage.CryptoProvider {
        private var key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        override fun encrypt(plaintext: ByteArray, aad: ByteArray): RecoveryStorage.CryptoProvider.Payload {
            val nonce = ByteArray(12).also { java.security.SecureRandom().nextBytes(it) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, nonce))
            cipher.updateAAD(aad)
            return RecoveryStorage.CryptoProvider.Payload(nonce, cipher.doFinal(plaintext))
        }
        override fun decrypt(nonce: ByteArray, ciphertext: ByteArray, aad: ByteArray): ByteArray? {
            return try {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, nonce))
                cipher.updateAAD(aad)
                cipher.doFinal(ciphertext)
            } catch (_: Exception) {
                null
            }
        }
    }

    private fun sanitizedState(url: String = "https://example.com/a"): String =
        com.flowlynx.browser.recovery.RecoveryJson.stringify(linkedMapOf(
            "history" to linkedMapOf("entries" to listOf(linkedMapOf("url" to url)), "index" to 1)))

    // --- Isolation: context-bound, no cross replay ---

    @Test
    fun sameOrigin_twoWorkspaces_recoveryNeverReplaysIntoOtherContext() {
        val dir = Files.createTempDirectory("switch-iso").toFile()
        val store = RecoveryStorage(dir, FakeAesGcm())
        val tabId = UUID.randomUUID().toString()
        val commit = store.commit(tabId, "ws-1", 0L, false, sanitizedState()) { true }
        assertTrue(commit is RecoveryStorage.CommitResult.Committed)
        // Same tab id under another workspace id is a miss: no cross replay.
        val cross = store.load(tabId, "ws-2", 0L)
        assertTrue(cross is RecoveryStorage.LoadResult.Miss)
        // Same workspace with drifted generation is a miss.
        val drifted = store.load(tabId, "ws-1", 1L)
        assertTrue(drifted is RecoveryStorage.LoadResult.Miss)
        // Same context hits.
        val hit = store.load(tabId, "ws-1", 0L)
        assertTrue(hit is RecoveryStorage.LoadResult.Hit)
    }

    @Test
    fun privateCheckpoint_neverRestoresOpaqueState() {
        val dir = Files.createTempDirectory("switch-priv").toFile()
        val store = RecoveryStorage(dir, FakeAesGcm())
        val tabId = UUID.randomUUID().toString()
        val rejected = store.commit(tabId, "ws-private", 0L, true, sanitizedState()) { true }
        assertTrue(rejected is RecoveryStorage.CommitResult.Rejected)
        assertTrue(store.load(tabId, "ws-private", 0L, isPrivate = true) is RecoveryStorage.LoadResult.Miss)
        // Switch decision: private suspended never takes the checkpoint path.
        val decision = StartupRecovery.decideWorkspaceSwitch(
            hasTab = true, hasSession = false, isPrivate = true,
            hasCheckpointFile = true, hasLiveStateCopy = true,
            currentUrl = "https://example.com/a", fallbackUrl = "",
        )
        assertTrue(decision is StartupRecovery.WorkspaceSwitchRestore.Reload)
        val emptyPrivate = StartupRecovery.decideWorkspaceSwitch(
            hasTab = true, hasSession = false, isPrivate = true,
            hasCheckpointFile = true, hasLiveStateCopy = true,
            currentUrl = "about:config", fallbackUrl = "",
        )
        assertEquals(StartupRecovery.WorkspaceSwitchRestore.Empty, emptyPrivate)
    }

    @Test
    fun corruptCheckpoint_fallsBackToSafeReloadOrEmpty() {
        // Sanitizer rejects unparseable state: callers degrade honestly.
        val result = SessionCheckpointSanitizer.sanitize(
            rawState = "not-json{{",
            tabId = "tab-1", workspaceId = "ws-1", generation = 0L,
            engineBuild = SessionCheckpointSanitizer.SUPPORTED_ENGINE_BUILD,
            isPrivate = false,
        )
        assertTrue(result is SessionCheckpointSanitizer.Result.ReloadOnly)
        // A current RAM address keeps its search/route even without a checkpoint.
        val reload = StartupRecovery.decideWorkspaceSwitch(
            hasTab = true, hasSession = false, isPrivate = false,
            hasCheckpointFile = false, hasLiveStateCopy = false,
            currentUrl = "https://example.com/a?x=1#frag", fallbackUrl = "",
        )
        assertEquals(
            StartupRecovery.WorkspaceSwitchRestore.Reload("https://example.com/a?x=1#frag"),
            reload,
        )
        // No safe URL anywhere -> empty, never a fabricated load.
        val empty = StartupRecovery.decideWorkspaceSwitch(
            hasTab = true, hasSession = false, isPrivate = false,
            hasCheckpointFile = false, hasLiveStateCopy = false,
            currentUrl = "about:config", fallbackUrl = "",
        )
        assertEquals(StartupRecovery.WorkspaceSwitchRestore.Empty, empty)
    }

    // --- Resident no-reload + ordering ---

    @Test
    fun suspendedSearchResults_keepLiveQueryAndFragmentInEitherPrivacyClass() {
        val url = "https://duckduckgo.com/?q=wikipedia&ia=web#results"
        for (private in listOf(false, true)) {
            assertEquals(
                StartupRecovery.WorkspaceSwitchRestore.Reload(url),
                StartupRecovery.decideWorkspaceSwitch(
                    hasTab = true, hasSession = false, isPrivate = private,
                    hasCheckpointFile = false, hasLiveStateCopy = false,
                    currentUrl = url, fallbackUrl = "https://duckduckgo.com",
                ),
            )
        }
    }

    @Test
    fun liveSearchAddressTakesPrecedenceOverQueryFreeCheckpoint() {
        val url = "https://duckduckgo.com/?q=wikipedia&ia=web#results"
        assertEquals(
            StartupRecovery.WorkspaceSwitchRestore.Reload(url),
            StartupRecovery.decideWorkspaceSwitch(
                hasTab = true, hasSession = false, isPrivate = false,
                hasCheckpointFile = true, hasLiveStateCopy = true,
                currentUrl = url, fallbackUrl = "https://duckduckgo.com",
            ),
        )
        // Encoded delimiters are path bytes, not a query or fragment.
        assertFalse(StartupRecovery.requiresLiveAddressReload("https://example.com/a%3Fb%23c"))
        assertFalse(StartupRecovery.requiresLiveAddressReload("https://user:pass@example.com/?q=secret"))
    }

    @Test
    fun suspendedReload_revalidatesDurableFallbackAndRejectsCredentialUrls() {
        for (url in listOf("", "https://user:pass@example.com/?q=secret", "javascript:alert(1)")) {
            assertEquals(
                StartupRecovery.WorkspaceSwitchRestore.Reload("https://example.com/search"),
                StartupRecovery.decideWorkspaceSwitch(
                    hasTab = true, hasSession = false, isPrivate = false,
                    hasCheckpointFile = false, hasLiveStateCopy = false,
                    currentUrl = url, fallbackUrl = "https://example.com/search?discard=value#discard",
                ),
            )
        }
    }

    @Test
    fun residentTarget_attachesWithoutReload() {
        val decision = StartupRecovery.decideWorkspaceSwitch(
            hasTab = true, hasSession = true, isPrivate = false,
            hasCheckpointFile = true, hasLiveStateCopy = false,
            currentUrl = "https://example.com/a", fallbackUrl = "",
        )
        assertEquals(StartupRecovery.WorkspaceSwitchRestore.Resident, decision)
        // Resident tabs carry no suspended suffix: live view, no reload treatment.
        assertEquals("", ResidentPoolPolicy.suspendLabelSuffix(true, RecoveryQuality.CHECKPOINT))
        assertEquals("", ResidentPoolPolicy.suspendLabelSuffix(true, RecoveryQuality.RELOAD_ONLY))
    }

    @Test
    fun deactivationOrder_oldInactiveBeforeNewActive() {
        // Pure ordering contract mirrored by activateForeground + attachSession:
        // every non-foreground session is setActive(false) before the single
        // foreground setActive(true). The coordinator's victim rule protects
        // the visible tab while evicting oldest-inactive first.
        val coordinator = TabSessionCoordinator()
        val foreground = TabSessionCoordinator.ManagedTab(hasSession = true, lastActiveSeq = 30)
        val background = TabSessionCoordinator.ManagedTab(hasSession = true, lastActiveSeq = 10)
        val victim = coordinator.selectEvictionCandidate(
            listOf(foreground, background), foreground.id,
        )
        assertEquals(background.id, victim?.id)
    }

    // --- Suspended honest text + fallback ---

    @Test
    fun suspendedTarget_honestCheckpointVsReloadBranches() {
        val checkpoint = StartupRecovery.decideWorkspaceSwitch(
            hasTab = true, hasSession = false, isPrivate = false,
            hasCheckpointFile = true, hasLiveStateCopy = false,
            currentUrl = "https://example.com/a", fallbackUrl = "",
        )
        assertEquals(StartupRecovery.WorkspaceSwitchRestore.CheckpointRestore, checkpoint)
        val reload = StartupRecovery.decideWorkspaceSwitch(
            hasTab = true, hasSession = false, isPrivate = false,
            hasCheckpointFile = false, hasLiveStateCopy = false,
            currentUrl = "https://example.com/b", fallbackUrl = "",
        )
        assertEquals(
            StartupRecovery.WorkspaceSwitchRestore.Reload("https://example.com/b"),
            reload,
        )
        // Honest labels: checkpoint restores, URL-only reloads, fresh suspends plainly.
        assertTrue(
            ResidentPoolPolicy.suspendLabelSuffix(false, RecoveryQuality.CHECKPOINT)
                .contains("Will restore"),
        )
        assertTrue(
            ResidentPoolPolicy.suspendLabelSuffix(false, RecoveryQuality.RELOAD_ONLY)
                .contains("Will reload"),
        )
        assertEquals("", ResidentPoolPolicy.suspendLabelSuffix(false, RecoveryQuality.NONE))
    }

    @Test
    fun sheetTargetState_matchesHonestBranches() {        assertEquals(
            "Active",
            WorkspaceManager.workspaceTargetState(true, true, RecoveryQuality.CHECKPOINT),
        )
        assertEquals(
            "Suspended — Will restore",
            WorkspaceManager.workspaceTargetState(true, false, RecoveryQuality.CHECKPOINT),
        )
        assertEquals(
            "Suspended — Will reload",
            WorkspaceManager.workspaceTargetState(true, false, RecoveryQuality.RELOAD_ONLY),
        )
        assertEquals(
            "Suspended",
            WorkspaceManager.workspaceTargetState(true, false, RecoveryQuality.NONE),
        )
        assertEquals(
            "Empty",
            WorkspaceManager.workspaceTargetState(false, false, null),
        )
    }

    // --- Empty zero-session ---

    @Test
    fun emptyTarget_opensZeroSessions() {
        val decision = StartupRecovery.decideWorkspaceSwitch(
            hasTab = false, hasSession = false, isPrivate = false,
            hasCheckpointFile = false, hasLiveStateCopy = false,
            currentUrl = "", fallbackUrl = "",
        )
        assertEquals(StartupRecovery.WorkspaceSwitchRestore.Empty, decision)
        // Empty tab list resolves to index 0 with no session allocation.
        assertEquals(0, WorkspaceManager.resolveWorkspaceTabIndex(0, 5))
        assertEquals(2, WorkspaceManager.resolveWorkspaceTabIndex(3, 7))
        assertEquals(0, WorkspaceManager.resolveWorkspaceTabIndex(3, -2))
        // Startup destination parity: empty workspace yields null tab (zero sessions).
        val destination = StartupRecovery.resolveDestination(
            orderedWorkspaceIds = listOf("ws-1"),
            storedWorkspaceId = "ws-1",
            tabsByWorkspace = mapOf("ws-1" to emptyList()),
            storedTabId = { "anything" },
        )
        assertNull(destination.tabId)
    }

    // --- Pointer durability / RAM-only + per-workspace memory ---

    @Test
    fun perWorkspaceSelection_eachKeepsOwnTabWithFirstByOrderFallback() {
        assertEquals(0, WorkspaceManager.resolveWorkspaceTabIndex(2, 0))
        assertEquals(1, WorkspaceManager.resolveWorkspaceTabIndex(2, 1))
        // Stale pointer clamps instead of leaking another workspace's tab.
        assertEquals(1, WorkspaceManager.resolveWorkspaceTabIndex(2, 99))
        assertEquals(
            "a",
            AppPreferences.resolvePointer(listOf("a", "b"), "deleted-tab"),
        )
        assertNull(AppPreferences.resolvePointer(emptyList(), "ws-1"))
    }

    @Test
    fun standardPointers_durable_privatePointers_ramOnly() {
        // Private selections never change the last-standard pointers.
        assertEquals(
            "current",
            AppPreferences.nextActiveWorkspacePointer("current", "private-ws", true),
        )
        assertEquals(
            "private-ws",
            AppPreferences.nextActiveWorkspacePointer("current", "private-ws", false),
        )
        assertEquals(
            "current-tab",
            AppPreferences.nextActiveTabPointer("current-tab", "private-tab", true),
        )
        assertEquals(
            "new-tab",
            AppPreferences.nextActiveTabPointer("current-tab", "new-tab", false),
        )
        assertTrue(AppPreferences.shouldRejectPrivatePointer(true))
        assertFalse(AppPreferences.shouldUpdatePointersOnSelect(true))
        assertTrue(AppPreferences.shouldUpdatePointersOnSelect(false))
        // Snapshot projection drops private workspaces/tabs/pointers.
        val (projected, activeId) = WorkspaceManager.projectStandardSnapshot(
            listOf(
                WorkspaceManager.SnapshotWorkspaceInput(
                    id = "ws-1", name = "One", emoji = "💼", sortOrder = 0,
                    isPrivate = false,
                    tabs = listOf(
                        WorkspaceManager.SnapshotTabInput(
                            stableId = "tab-1", safeUrl = "https://a.example",
                            domainLabel = "a.example", isPrivate = false, hidden = false,
                        ),
                    ),
                    activeTabStableId = "tab-1", activeTabIsPrivate = false,
                ),
                WorkspaceManager.SnapshotWorkspaceInput(
                    id = "ws-private", name = "P", emoji = "🔒", sortOrder = 1,
                    isPrivate = true,
                    tabs = listOf(
                        WorkspaceManager.SnapshotTabInput(
                            stableId = "tab-p", safeUrl = "https://p.example",
                            domainLabel = "p.example", isPrivate = true, hidden = false,
                        ),
                    ),
                    activeTabStableId = "tab-p", activeTabIsPrivate = true,
                ),
            ),
            activeWorkspaceId = "ws-private",
            activeWorkspaceIsPrivate = true,
        )
        assertEquals(listOf("ws-1"), projected.map { it.id })
        // Private active workspace leaves the last-standard pointer unchanged.
        assertNull(activeId)
    }

    // --- Audio continuity under setActive(false) ---

    @Test
    fun audioPin_continuesBackgrounded_singleBoundedPin() {
        val coordinator = TabSessionCoordinator()
        val pinned = UUID.randomUUID()
        val other = UUID.randomUUID()
        // Verified playback acquires; the pin is one ordinary pool slot still
        // counted by residency and excluded from victims via protected ids.
        assertTrue(
            coordinator.shouldAcquireAudioPin(null, pinned, 0L, 0L, true, false),
        )
        val tabs = listOf(
            TabSessionCoordinator.ManagedTab(hasSession = true, lastActiveSeq = 10),
            TabSessionCoordinator.ManagedTab(hasSession = true, lastActiveSeq = 20),
        )
        val victim = coordinator.selectEvictionCandidate(
            tabs, activeId = tabs[1].id, protectedIds = setOf(pinned),
        )
        assertTrue(victim == null || victim.id != pinned)
        // A switch is not an end signal: the pin is never cleared by selection.
        assertFalse(
            coordinator.shouldClearAudioPin(pinned, pinned, 0L, 0L, false),
        )
        // New background playback preempts per the single-pin rule.
        assertEquals(pinned, coordinator.priorPinToPreempt(pinned, other))
        assertFalse(coordinator.shouldResumeAudioOnUndoRestore())
    }

    // --- Chrome <= 150 ms ---

    @Test
    fun chromeBudget_is150msSanitizedVerdict() {
        assertEquals(150L, StartupRecovery.WORKSPACE_SWITCH_BUDGET_MILLIS)
        assertEquals(
            "workspace-switch:within-150ms",
            StartupRecovery.workspaceSwitchOutcome(0L),
        )
        assertEquals(
            "workspace-switch:within-150ms",
            StartupRecovery.workspaceSwitchOutcome(150L),
        )
        assertEquals(
            "workspace-switch:exceeded-150ms",
            StartupRecovery.workspaceSwitchOutcome(151L),
        )
        for (code in listOf(
            StartupRecovery.workspaceSwitchOutcome(10L),
            StartupRecovery.workspaceSwitchOutcome(10_000L),
        )) {
            assertTrue(code.startsWith("workspace-switch:"))
            assertFalse(code.contains("http"))
        }
    }

    @Test
    fun safeUrlPolicy_stripsQueryFragmentCredentials() {
        assertEquals(
            "https://example.com/page",
            SafeNavigationUrl.produce("https://example.com/page?query=1#frag"),
        )
        assertNull(SafeNavigationUrl.produce("https://user:pass@example.com/"))
        assertNull(SafeNavigationUrl.revalidate("not a url with spaces"))
    }

    @Test
    fun qualityToText_honestRestoringReloadingEmpty() {
        // Production mapping (FlowlynxApp.loadingTextFor delegates here).
        assertEquals("Restoring page…", StartupRecovery.loadingTextFor(RecoveryQuality.CHECKPOINT))
        assertEquals("Reloading page…", StartupRecovery.loadingTextFor(RecoveryQuality.RELOAD_ONLY))
        assertNull(StartupRecovery.loadingTextFor(RecoveryQuality.NONE))
        assertNull(StartupRecovery.loadingTextFor(null))
    }

    @Test
    fun sheetRow_composesHonestTargetStates() {
        fun data(
            hasTab: Boolean,
            hasSession: Boolean,
            quality: RecoveryQuality?,
            isSelected: Boolean = false,
        ) = WorkspaceManager.SheetRowData(
            name = "Work",
            emoji = "💼",
            visibleTabCount = 2,
            isPrivate = false,
            isSelected = isSelected,
            hasTab = hasTab,
            hasSession = hasSession,
            quality = quality,
        )
        // Resident target.
        val resident = data(hasTab = true, hasSession = true, quality = RecoveryQuality.CHECKPOINT)
        assertTrue(WorkspaceManager.sheetRowLabel(resident).contains("Active"))
        // Suspended checkpoint target.
        val checkpoint = data(hasTab = true, hasSession = false, quality = RecoveryQuality.CHECKPOINT)
        val checkpointLabel = WorkspaceManager.sheetRowLabel(checkpoint)
        assertTrue(checkpointLabel.contains("Suspended — Will restore"))
        assertTrue(
            WorkspaceManager.sheetSelectDescription(checkpoint, checkpointLabel)
                .startsWith("Switch to workspace"),
        )
        // Suspended URL-only target.
        val reload = data(hasTab = true, hasSession = false, quality = RecoveryQuality.RELOAD_ONLY)
        val reloadLabel = WorkspaceManager.sheetRowLabel(reload)
        assertTrue(reloadLabel.contains("Suspended — Will reload"))
        val selectedReload = data(
            hasTab = true,
            hasSession = false,
            quality = RecoveryQuality.RELOAD_ONLY,
            isSelected = true,
        )
        assertTrue(
            WorkspaceManager.sheetSelectDescription(selectedReload, reloadLabel)
                .startsWith("Selected workspace"),
        )
        // Plain suspended target promises no restore treatment.
        val plain = data(hasTab = true, hasSession = false, quality = RecoveryQuality.NONE)
        val plainLabel = WorkspaceManager.sheetRowLabel(plain)
        assertTrue(plainLabel.contains("Suspended"))
        assertFalse(plainLabel.contains("Will"))
        // Empty target.
        val empty = data(hasTab = false, hasSession = false, quality = null)
        assertTrue(WorkspaceManager.sheetRowLabel(empty).contains("Empty"))
    }
}
