package com.example.flowlynx

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.flowlynx.FlowlynxApp
import com.flowlynx.browser.recovery.RecoveryQuality
import com.flowlynx.browser.tabs.Tab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Collections
import java.util.UUID

/**
 * Device handoff for spec 2-3 workspace switching: switch orchestration
 * across resident/reload/empty targets asserting session residency,
 * currentUrl, loading/empty callbacks, timing fields, and old-session
 * release before target attach (resident sessions survive the round trip
 * with identity intact; empty targets never gain a session). Runs against
 * the real application instance, so every coordinator call happens on the
 * main thread via [androidx.test.platform.app.Instrumentation.runOnMainSync];
 * state is captured on main and asserted on the test thread. Needs a device;
 * deferred to a device run.
 */
@RunWith(AndroidJUnit4::class)
class WorkspaceSwitchHandoffTest {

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

    private class SwitchRecorder : FlowlynxApp.UiCallbacks {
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

    private fun findTab(tabId: UUID): Tab? {
        for (workspace in app.workspaces) {
            for (tab in workspace.tabs) {
                if (tab.id == tabId) return tab
            }
        }
        return null
    }

    @Test
    fun switchAcrossResidentReloadEmpty_targets() {
        onMain { app.ensureDefaultWorkspace() }
        val startWs = onMainGet { app.workspaceIndex }

        // Probe A: resident target via real navigation (navigate handoff style).
        onMain { app.createWorkspace("SwitchResident", "\uD83E\uDDEA") }
        val wsResidentId = onMainGet { app.activeWorkspace().id }
        val wsResident = onMainGet { app.workspaceIndex }
        onMain { app.navigate("example.com") }
        assertTrue(
            "resident session was not created",
            awaitCondition { onMainGet { app.activeTabOrNull()?.session } != null },
        )
        assertEquals("https://example.com", onMainGet { app.activeTabOrNull()?.currentUrl })
        val residentTabId = onMainGet { app.activeTabOrNull()!!.id }
        val residentSession = onMainGet { app.activeTabOrNull()?.session }

        // Probe B: reload target (suspended tab with only a safe URL).
        onMain { app.createWorkspace("SwitchReload", "\uD83D\uDD01") }
        val wsReloadId = onMainGet { app.activeWorkspace().id }
        val wsReload = onMainGet { app.workspaceIndex }
        onMain {
            val tab = app.activeTabOrNull()!!
            tab.currentUrl = "https://example.com/switch-reload"
            tab.recoveryQuality = RecoveryQuality.RELOAD_ONLY
            tab.recoveryFallbackUrl = "https://example.com/switch-reload"
        }

        // Probe C: empty target (zero sessions, URL entry usable).
        onMain { app.createWorkspace("SwitchEmpty", "\uD83D\uDCED") }
        val wsEmptyId = onMainGet { app.activeWorkspace().id }
        val wsEmpty = onMainGet { app.workspaceIndex }

        val previous = app.uiCallbacks
        val recorder = SwitchRecorder()
        onMain { app.uiCallbacks = recorder }
        try {
            // --- Empty switch: zero sessions, empty card + URL focus. ---
            onMain { app.switchToWorkspace(wsEmpty) }
            assertEquals(wsEmpty, onMainGet { app.workspaceIndex })
            assertNull(onMainGet { app.activeTabOrNull()?.session })
            assertEquals("", onMainGet { app.activeTabOrNull()?.currentUrl })
            assertTrue(recorder.emptyShown == true)
            assertTrue(recorder.focusRequests > 0)
            assertTrue(onMainGet { app.lastWorkspaceSwitchElapsedMillis } >= 0)
            assertTrue(
                onMainGet { app.lastWorkspaceSwitchOutcome } == "workspace-switch:within-150ms" ||
                    onMainGet { app.lastWorkspaceSwitchOutcome } == "workspace-switch:exceeded-150ms",
            )

            // --- Reload switch: session created, safe URL kept, honest text. ---
            onMain { app.switchToWorkspace(wsReload) }
            assertEquals(wsReload, onMainGet { app.workspaceIndex })
            assertTrue(onMainGet { app.activeTabOrNull()?.session } != null)
            assertEquals(
                "https://example.com/switch-reload",
                onMainGet { app.activeTabOrNull()?.currentUrl },
            )
            assertTrue(recorder.loadingTexts.contains("Reloading page…"))
            assertTrue(recorder.emptyShown == false)
            assertTrue(onMainGet { app.lastWorkspaceSwitchElapsedMillis } >= 0)

            // --- Resident switch: same session instance, no reload, live URL kept. ---
            onMain { app.switchToWorkspace(wsResident) }
            assertEquals(wsResident, onMainGet { app.workspaceIndex })
            assertTrue(onMainGet { app.activeTabOrNull()?.session } === residentSession)
            assertEquals("https://example.com", onMainGet { app.activeTabOrNull()?.currentUrl })
            assertTrue(recorder.emptyShown == false)

            // --- Round trip: old-session release never closes resident sessions,
            // --- and the empty target never gains one.
            onMain { app.switchToWorkspace(wsEmpty) }
            onMain { app.switchToWorkspace(wsResident) }
            assertTrue(onMainGet { app.activeTabOrNull()?.session } === residentSession)
            assertTrue(onMainGet { findTab(residentTabId)?.session } === residentSession)
            onMain { app.switchToWorkspace(wsEmpty) }
            assertNull(onMainGet { app.activeTabOrNull()?.session })
        } finally {
            onMain { app.uiCallbacks = previous }
            onMain {
                runCatching { app.switchToWorkspace(startWs) }
                runCatching { app.deleteWorkspace(wsResidentId) }
                runCatching { app.deleteWorkspace(wsReloadId) }
                runCatching { app.deleteWorkspace(wsEmptyId) }
            }
        }
    }
}
