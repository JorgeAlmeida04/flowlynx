package com.example.flowlynx

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.flowlynx.FlowlynxApp
import com.flowlynx.browser.tabs.Tab
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Device coverage for the app-layer tab flows (spec 1-3): last-tab close to
 * the empty workspace with marker/row cleanup, safe vs unsafe duplicate,
 * switch gating on pending-delete/unsafe URLs, snapshot mapping with stable
 * ids and the correct active pointer, and a 50-cycle open/navigate/close
 * stress run. Needs a device to run; unit tests cover the same logic on JVM.
 */
@RunWith(AndroidJUnit4::class)
class TabFlowsTest {

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val app get() = instrumentation.targetContext.applicationContext as FlowlynxApp

    private fun onMain(action: () -> Unit) {
        instrumentation.runOnMainSync(action)
    }

    private class RecordingCallbacks : FlowlynxApp.UiCallbacks {
        @Volatile var focusRequests = 0
        val blockedReasons = mutableListOf<String>()
        override fun onUrlChanged(url: String?) {}
        override fun onToolbarStateChanged(emoji: String, tabCount: Int, theme: String, isPrivate: Boolean) {}
        override fun onFocusUrlInput() {
            focusRequests++
        }
        override fun onDuplicateBlocked(reason: String) {
            blockedReasons.add(reason)
        }
        override fun onRecoveryLoading(text: String?) {}
        override fun onEmptyRecoveryChanged(show: Boolean) {}
    }

    private fun withCallbacks(block: (RecordingCallbacks) -> Unit) {
        val previous = arrayOfNulls<FlowlynxApp.UiCallbacks>(1)
        val recording = RecordingCallbacks()
        onMain {
            previous[0] = app.uiCallbacks
            app.uiCallbacks = recording
        }
        try {
            block(recording)
        } finally {
            onMain { app.uiCallbacks = previous[0] }
        }
    }

    private fun awaitCondition(timeoutMs: Long = 8000, pollMs: Long = 100, cond: () -> Boolean): Boolean {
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

    @Test
    fun lastTabClose_leavesZeroTabsAndSessionsWithCleanup() {
        onMain { app.ensureDefaultWorkspace() }
        val startWs = intArrayOf(0)
        onMain { startWs[0] = app.workspaceIndex }
        onMain { app.createWorkspace("CloseProbe", "\uD83E\uDDEA") }
        val wsId = arrayOfNulls<String>(1)
        onMain { wsId[0] = app.activeWorkspace().id.toString() }

        onMain { app.closeTab(0) }
        val state = intArrayOf(-1, -1, -1)
        onMain {
            state[0] = app.activeWorkspace().tabs.size
            state[1] = app.residentSessionCount()
            state[2] = app.visibleTabCount()
        }
        assertEquals(0, state[0])
        assertEquals(0, state[1])
        assertEquals(0, state[2])

        val repo = app.metadataRepository
        if (repo != null && wsId[0] != null) {
            val cleaned = awaitCondition {
                runBlocking {
                    repo.pendingDeletionIds(wsId[0]!!).isEmpty() &&
                        repo.listVisibleTabs(wsId[0]!!).isEmpty()
                }
            }
            assertTrue("marker/row cleanup did not complete", cleaned)
        }

        onMain { app.createTab() }
        onMain { app.switchToWorkspace(startWs[0]) }
    }

    @Test
    fun duplicate_safeInsertsAfterSourceAndActivatesWhileUnsafeBlocked() {
        onMain { app.ensureDefaultWorkspace() }
        withCallbacks { recording ->
            val initial = intArrayOf(0)
            onMain { initial[0] = app.activeWorkspace().tabs.size }
            onMain {
                app.createTab()
                app.activeTab().currentUrl = "https://example.com/a?x=1#frag"
            }
            val srcIdx = intArrayOf(-1)
            val srcId = arrayOfNulls<String>(1)
            onMain {
                srcIdx[0] = app.activeWorkspace().activeTabIndex
                srcId[0] = app.activeTab().id.toString()
            }

            val dup = arrayOfNulls<Tab>(1)
            val activeAfter = intArrayOf(-1)
            onMain {
                dup[0] = app.duplicateTab(srcIdx[0])
                activeAfter[0] = app.activeWorkspace().activeTabIndex
            }
            assertNotNull(dup[0])
            assertEquals(srcIdx[0] + 1, activeAfter[0])
            assertTrue(srcId[0] != dup[0]!!.id.toString())
            assertEquals("https://example.com/a", dup[0]!!.currentUrl)

            onMain { app.activeTab().currentUrl = "https://user:pass@example.com/" }
            val blockedBefore = recording.blockedReasons.size
            val refused = arrayOfNulls<Tab>(1)
            onMain { refused[0] = app.duplicateTab(activeAfter[0]) }
            assertNull(refused[0])
            assertEquals(blockedBefore + 1, recording.blockedReasons.size)

            onMain {
                val ws = app.activeWorkspace()
                while (ws.tabs.size > initial[0]) {
                    app.closeTab(ws.tabs.size - 1)
                }
            }
        }
    }

    @Test
    fun switch_ignoresPendingDeleteAndClearsUnsafeUrlWithFocus() {
        onMain { app.ensureDefaultWorkspace() }
        withCallbacks { recording ->
            val initial = intArrayOf(0)
            onMain { initial[0] = app.activeWorkspace().tabs.size }
            onMain { app.createTab() }
            onMain { app.createTab() }
            val activeBefore = intArrayOf(-1)
            onMain { activeBefore[0] = app.activeWorkspace().activeTabIndex }

            // Pending-delete tabs are never selected.
            onMain { app.activeWorkspace().tabs[activeBefore[0]].pendingDelete = true }
            onMain { app.switchToTab(activeBefore[0]) }
            val stillActive = intArrayOf(-1)
            onMain { stillActive[0] = app.activeWorkspace().activeTabIndex }
            assertEquals(activeBefore[0], stillActive[0])
            onMain { app.activeWorkspace().tabs[activeBefore[0]].pendingDelete = false }

            // Unsafe URL with no session falls back to the empty card with focus.
            val focusBefore = recording.focusRequests
            onMain {
                val ws = app.activeWorkspace()
                val target = (activeBefore[0] + 1) % ws.tabs.size
                ws.tabs[target].session = null
                ws.tabs[target].currentUrl = "ftp://example.com/f"
                app.switchToTab(target)
            }
            val cleared = arrayOfNulls<String>(1)
            onMain { cleared[0] = app.activeTab().currentUrl }
            assertEquals("", cleared[0])
            assertTrue(recording.focusRequests > focusBefore)

            onMain {
                val ws = app.activeWorkspace()
                while (ws.tabs.size > initial[0]) {
                    app.closeTab(ws.tabs.size - 1)
                }
            }
        }
    }

    @Test
    fun snapshotMapping_excludesTombstonesWithStableActivePointer() {
        onMain { app.ensureDefaultWorkspace() }
        val startWs = intArrayOf(0)
        onMain { startWs[0] = app.workspaceIndex }
        onMain { app.createWorkspace("SnapshotProbe", "\uD83E\uDDEA") }
        val wsId = arrayOfNulls<String>(1)
        onMain { wsId[0] = app.activeWorkspace().id.toString() }
        onMain { app.createTab() }
        onMain { app.createTab() }
        val idA = arrayOfNulls<String>(1)
        val idB = arrayOfNulls<String>(1)
        onMain {
            val ws = app.activeWorkspace()
            idA[0] = ws.tabs[ws.tabs.size - 2].id.toString()
            idB[0] = ws.tabs[ws.tabs.size - 1].id.toString()
        }
        onMain { app.persistMetadataSnapshot() }

        val repo = app.metadataRepository
        if (repo != null && wsId[0] != null) {
            val bothVisible = awaitCondition {
                runBlocking {
                    val ids = repo.listVisibleTabs(wsId[0]!!).map { it.id }.toSet()
                    ids.contains(idA[0]) && ids.contains(idB[0])
                }
            }
            assertTrue("stable snapshot rows missing", bothVisible)

            onMain {
                val ws = app.activeWorkspace()
                val indexA = ws.tabs.indexOfFirst { it.id.toString() == idA[0] }
                app.closeTab(indexA)
            }
            val tombstoneHidden = awaitCondition {
                runBlocking {
                    val ids = repo.listVisibleTabs(wsId[0]!!).map { it.id }.toSet()
                    !ids.contains(idA[0]) && ids.contains(idB[0])
                }
            }
            assertTrue("tombstone was not excluded", tombstoneHidden)

            val prefs = app.appPreferences
            if (prefs != null) {
                val pointerOk = awaitCondition {
                    runBlocking { prefs.activeTabId(wsId[0]!!).first() } == idB[0]
                }
                assertTrue("active pointer does not follow the stable id", pointerOk)
            }
        }

        onMain {
            val ws = app.activeWorkspace()
            while (ws.tabs.size > 1) {
                app.closeTab(ws.tabs.size - 1)
            }
            app.switchToWorkspace(startWs[0])
        }
    }

    @Test
    fun fiftyCycleStress_noCrashAndZeroResidents() {
        onMain { app.ensureDefaultWorkspace() }
        val startWs = intArrayOf(0)
        onMain { startWs[0] = app.workspaceIndex }
        onMain { app.createWorkspace("StressProbe", "\uD83E\uDDEA") }

        repeat(50) {
            onMain {
                app.createTab()
                app.navigate("example.com")
                app.closeTab(app.activeWorkspace().activeTabIndex)
            }
        }

        val state = intArrayOf(-1, -1)
        onMain {
            state[0] = app.activeWorkspace().tabs.size
            state[1] = app.residentSessionCount()
        }
        assertEquals(1, state[0])
        assertEquals(0, state[1])

        onMain { app.switchToWorkspace(startWs[0]) }
    }
}
