package com.example.flowlynx

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.flowlynx.FlowlynxApp
import com.flowlynx.browser.recovery.AndroidKeystoreCrypto
import com.flowlynx.browser.recovery.RecoveryQuality
import com.flowlynx.browser.recovery.RecoveryStorage
import com.flowlynx.browser.tabs.Tab
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Collections
import java.util.UUID

/**
 * Device handoff for spec 1-4 recovery wiring: commit quality transitions,
 * private/stale rejection, restore Hit/Miss/empty-card branching, and a
 * platform-Keystore round-trip. Needs a device; deferred to a device run.
 */
@RunWith(AndroidJUnit4::class)
class RecoveryHandoffTest {

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val app get() = instrumentation.targetContext.applicationContext as FlowlynxApp

    private fun onMain(action: () -> Unit) {
        instrumentation.runOnMainSync(action)
    }

    private fun <T> onMainGet(block: () -> T): T {
        val out = arrayOfNulls<Any>(1)
        instrumentation.runOnMainSync {
            @Suppress("UNCHECKED_CAST")
            out[0] = block() as Any
        }
        @Suppress("UNCHECKED_CAST")
        return out[0] as T
    }

    private class RecoveryRecorder : FlowlynxApp.UiCallbacks {
        val loadingTexts = Collections.synchronizedList(mutableListOf<String?>())
        @Volatile var emptyShown: Boolean? = null
        @Volatile var focusRequests = 0
        override fun onUrlChanged(url: String?) {}
        override fun onToolbarStateChanged(emoji: String, tabCount: Int, theme: String, isPrivate: Boolean) {}
        override fun onFocusUrlInput() {
            focusRequests++
        }
        override fun onDuplicateBlocked(reason: String) {}
        override fun onRecoveryLoading(text: String?) {
            loadingTexts.add(text)
        }
        override fun onEmptyRecoveryChanged(show: Boolean) {
            emptyShown = show
        }
    }

    private fun awaitCondition(timeoutMs: Long = 10000, pollMs: Long = 100, cond: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            try {
                if (cond()) return true
            } catch (_: Exception) {
            }
            Thread.sleep(pollMs)
        }
        return try {
            cond()
        } catch (_: Exception) {
            false
        }
    }

    private fun fixtureJson(): String =
        """{"history":[{"url":"https://example.com/a?x=1#frag","scrollX":5,"scrollY":6,"zoom":1.25,"formData":{"u":"x"}}],"currentIndex":0,"version":1}"""

    private fun canonicalState(): String =
        """{"currentIndex":0,"history":[{"domain":"example.com","scrollX":0,"scrollY":0,"url":"https://example.com/a","zoom":1}],"version":1}"""

    private fun withProbeWorkspace(block: (startWs: Int) -> Unit) {
        onMain { app.ensureDefaultWorkspace() }
        val startWs = onMainGet { app.workspaceIndex }
        onMain { app.createWorkspace("RecoveryProbe", "\uD83E\uDDEA") }
        try {
            block(startWs)
        } finally {
            onMain {
                val ws = app.activeWorkspace()
                while (ws.tabs.size > 1) {
                    app.closeTab(ws.tabs.size - 1)
                }
                app.switchToWorkspace(startWs)
            }
        }
    }

    private fun findTab(tabId: UUID): Tab? {
        for (workspace in app.workspaces) {
            for (tab in workspace.tabs) {
                if (tab.id == tabId) return tab
            }
        }
        return null
    }

    @Test
    fun commitWiring_sanitizedCheckpointBecomesCheckpointQuality() {
        withProbeWorkspace {
            val tabId = onMainGet {
                val tab = app.createTab()
                tab.currentUrl = "https://example.com/a?x=1#frag"
                tab.latestStateCopy = fixtureJson()
                app.requestCheckpoint(tab)
                tab.id
            }
            val committed = awaitCondition {
                onMainGet { findTab(tabId)?.recoveryQuality } == RecoveryQuality.CHECKPOINT
            }
            assertTrue("checkpoint was not committed", committed)
            assertTrue(app.checkpointFile(tabId).isFile)
            assertEquals(
                "https://example.com/a",
                onMainGet { findTab(tabId)?.recoveryFallbackUrl },
            )
        }
    }

    @Test
    fun commitDrain_privateAfterQueue_rejectedWithNoFile() {
        withProbeWorkspace {
            val tabId = onMainGet {
                val tab = app.createTab()
                tab.currentUrl = "https://example.com/a"
                tab.latestStateCopy = fixtureJson()
                tab.id
            }
            // Hold the serialized gate on a worker thread so the queued drain
            // snapshots after the privacy mutation below.
            val holderThread = Thread {
                runBlocking {
                    app.tabCoordinator.serialized { delay(4000) }
                }
            }
            holderThread.start()
            Thread.sleep(400)
            onMain {
                findTab(tabId)?.let { app.requestCheckpoint(it) }
            }
            onMain { findTab(tabId)?.isPrivate = true }
            holderThread.join()
            val downgraded = awaitCondition {
                onMainGet { findTab(tabId)?.recoveryQuality } == RecoveryQuality.RELOAD_ONLY
            }
            assertTrue("private drain was not rejected", downgraded)
            assertFalse(app.checkpointFile(tabId).isFile)
            onMain { findTab(tabId)?.isPrivate = false }
        }
    }

    @Test
    fun storage_privateAndStaleWrites_rejected() {
        val dir = File(app.cacheDir, "recovery-handoff-tmp").apply { mkdirs() }
        try {
            val store = RecoveryStorage(dir, AndroidKeystoreCrypto("flowlynx_test_handoff_v1"))
            val tabId = UUID.randomUUID().toString()
            assertTrue(
                store.commit(tabId, "ws-1", 1L, true, canonicalState()) { true } is
                    RecoveryStorage.CommitResult.Rejected,
            )
            assertTrue(
                store.commit(tabId, "ws-1", 1L, false, canonicalState()) { false } is
                    RecoveryStorage.CommitResult.Rejected,
            )
            assertFalse(File(dir, "$tabId.state").exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun keystoreCrypto_roundTripViaStorage() {
        val dir = File(app.cacheDir, "recovery-handoff-ks").apply { mkdirs() }
        try {
            val store = RecoveryStorage(dir, AndroidKeystoreCrypto("flowlynx_test_handoff_v2"))
            val tabId = UUID.randomUUID().toString()
            assertTrue(
                store.commit(tabId, "ws-1", 1L, false, canonicalState()) { true } is
                    RecoveryStorage.CommitResult.Committed,
            )
            val loaded = store.load(tabId, "ws-1", 1L)
            assertTrue(loaded is RecoveryStorage.LoadResult.Hit)
            assertEquals("https://example.com/a", (loaded as RecoveryStorage.LoadResult.Hit).safeFallbackUrl)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun restoreHit_unrestorableState_fallsBackToReload() {
        withProbeWorkspace {
            val ids = onMainGet {
                val tabA = app.createTab()
                tabA.currentUrl = "https://example.com/a"
                tabA.latestStateCopy = fixtureJson()
                app.requestCheckpoint(tabA)
                val tabB = app.createTab()
                tabA.id to tabB.id
            }
            val (tabA, tabB) = ids
            assertTrue(
                "setup checkpoint missing",
                awaitCondition {
                    onMainGet { findTab(tabA)?.recoveryQuality } == RecoveryQuality.CHECKPOINT
                },
            )
            val previous = app.uiCallbacks
            val recorder = RecoveryRecorder()
            onMain { app.uiCallbacks = recorder }
            try {
                onMain {
                    val ws = app.activeWorkspace()
                    ws.tabs.indexOfFirst { it.id == tabB }.takeIf { it != -1 }?.let { app.switchToTab(it) }
                }
                onMain {
                    val ws = app.activeWorkspace()
                    ws.tabs.indexOfFirst { it.id == tabA }.takeIf { it != -1 }?.let { app.switchToTab(it) }
                }
                assertTrue(
                    "restore did not fall back to reload",
                    awaitCondition {
                        onMainGet { findTab(tabA)?.recoveryQuality } == RecoveryQuality.RELOAD_ONLY
                    },
                )
                assertEquals(
                    "https://example.com/a",
                    onMainGet { findTab(tabA)?.currentUrl },
                )
                assertTrue(recorder.loadingTexts.contains("Reloading page…"))
            } finally {
                onMain { app.uiCallbacks = previous }
            }
        }
    }

    @Test
    fun restoreMiss_emptyRecoveryCard() {
        withProbeWorkspace {
            val ids = onMainGet {
                val tabA = app.createTab()
                tabA.currentUrl = ""
                tabA.recoveryFallbackUrl = ""
                val tabB = app.createTab()
                tabA.id to tabB.id
            }
            val (tabA, tabB) = ids
            onMain { app.recoveryStorage?.delete(tabA.toString()) }
            val previous = app.uiCallbacks
            val recorder = RecoveryRecorder()
            onMain { app.uiCallbacks = recorder }
            try {
                val focusBefore = recorder.focusRequests
                onMain {
                    val ws = app.activeWorkspace()
                    val tab = ws.tabs.firstOrNull { it.id == tabA } ?: return@onMain
                    try {
                        tab.session?.close()
                    } catch (_: Exception) {
                    }
                    tab.session = null
                    ws.tabs.indexOfFirst { it.id == tabB }.takeIf { it != -1 }?.let { app.switchToTab(it) }
                    ws.tabs.indexOfFirst { it.id == tabA }.takeIf { it != -1 }?.let { app.switchToTab(it) }
                }
                assertTrue(
                    "empty recovery card was not shown",
                    awaitCondition {
                        onMainGet { findTab(tabA)?.recoveryQuality } == RecoveryQuality.NONE &&
                            recorder.emptyShown == true
                    },
                )
                assertTrue(recorder.focusRequests > focusBefore)
            } finally {
                onMain { app.uiCallbacks = previous }
            }
        }
    }
}
