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

    private fun drainStorage() = kotlinx.coroutines.runBlocking {
        onMainGet { FlowlynxApp::class.java.getDeclaredField("pendingDismissStorageTail")
            .apply { isAccessible = true }.get(app) as? kotlinx.coroutines.Job }?.join()
        app.tabCoordinator.serialized { }
    }

    private fun <T> onMainGet(block: () -> T): T {
        val out = arrayOfNulls<Any>(1)
        instrumentation.runOnMainSync {
            out[0] = block()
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

    private class Pages : AutoCloseable {
        private val server = java.net.ServerSocket(0)
        val base = "http://127.0.0.1:${server.localPort}"
        private val worker = kotlin.concurrent.thread(isDaemon = true) {
            while (!server.isClosed) {
                try { server.accept().use { socket ->
                    val reader = socket.getInputStream().bufferedReader()
                    reader.readLine()
                    while (!reader.readLine().isNullOrEmpty()) { }
                    val body = "<html><title>Switch fixture ready</title><body>Fixture</body></html>".toByteArray()
                    socket.getOutputStream().apply {
                        write("HTTP/1.1 200 OK\r\nContent-Type: text/html\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        write(body); flush()
                    }
                } } catch (_: Exception) { if (server.isClosed) break }
            }
        }
        override fun close() { server.close(); worker.join(1000) }
    }

    @Test
    fun switchAcrossResidentReloadEmpty_targets() {
        Pages().use { pages -> androidx.test.core.app.ActivityScenario.launch(com.flowlynx.MainActivity::class.java).use {
            assertTrue("Startup must finish", awaitCondition(30000) { app.isStartupReady })
            val original = onMainGet { app.activeWorkspace().id }
            val created = mutableListOf<UUID>()
            val previous = app.uiCallbacks
            try {
                onMain { app.createWorkspace("SwitchResident", "🧪").also { created.add(it.id) } }
                val residentIndex = onMainGet { app.workspaceIndex }
                onMain { app.createTab(); app.navigate("${pages.base}/resident") }
                assertTrue("resident session was not created", awaitCondition { onMainGet { app.activeTabOrNull()?.session != null } })
                assertTrue("Real resident document must commit", awaitCondition { onMainGet { app.activeTabOrNull()?.title == "Switch fixture ready" } })
                val residentId = onMainGet { app.activeTabOrNull()!!.id }
                val residentSession = onMainGet { app.activeTabOrNull()!!.session }
                onMain { app.createWorkspace("SwitchReload", "🔁").also { created.add(it.id) } }
                val reloadIndex = onMainGet { app.workspaceIndex }
                onMain {
                    val tab = app.createTab()
                    tab.currentUrl = "${pages.base}/reload"
                    tab.recoveryQuality = RecoveryQuality.RELOAD_ONLY
                    tab.recoveryFallbackUrl = tab.currentUrl
                }
                onMain { app.createWorkspace("SwitchEmpty", "📭").also { created.add(it.id) } }
                val emptyIndex = onMainGet { app.workspaceIndex }
                val recorder = SwitchRecorder()
                // Creation selects the empty workspace; exercise a real handoff
                // into it rather than a same-owner no-op.
                onMain { app.switchToWorkspace(residentIndex); app.uiCallbacks = recorder }
                onMain { app.switchToWorkspace(emptyIndex) }
                assertEquals(emptyIndex, onMainGet { app.workspaceIndex })
                assertNull(onMainGet { app.activeTabOrNull() })
                assertEquals(0, onMainGet { app.activeWorkspace().visibleCount() })
                assertTrue(recorder.emptyShown == true)
                assertTrue(recorder.focusRequests > 0)
                assertTrue(onMainGet { app.lastWorkspaceSwitchElapsedMillis } >= 0)
                assertTrue(onMainGet { app.lastWorkspaceSwitchOutcome } in listOf("workspace-switch:within-150ms", "workspace-switch:exceeded-150ms"))
                onMain { app.switchToWorkspace(reloadIndex) }
                assertEquals(reloadIndex, onMainGet { app.workspaceIndex })
                assertTrue(onMainGet { app.activeTabOrNull()?.session != null })
                assertEquals("${pages.base}/reload", onMainGet { app.activeTabOrNull()!!.currentUrl })
                assertTrue(recorder.loadingTexts.contains("Reloading page…"))
                assertTrue(recorder.emptyShown == false)
                assertTrue(onMainGet { app.lastWorkspaceSwitchElapsedMillis } >= 0)
                onMain { app.switchToWorkspace(residentIndex) }
                assertEquals(residentIndex, onMainGet { app.workspaceIndex })
                assertTrue(onMainGet { app.activeTabOrNull()?.session } === residentSession)
                assertEquals("${pages.base}/resident", onMainGet { app.activeTabOrNull()!!.currentUrl })
                assertTrue(recorder.emptyShown == false)
                onMain { app.switchToWorkspace(emptyIndex); app.switchToWorkspace(residentIndex) }
                assertTrue(onMainGet { app.activeTabOrNull()?.session } === residentSession)
                assertTrue(onMainGet { findTab(residentId)?.session } === residentSession)
                onMain { app.switchToWorkspace(emptyIndex) }
                assertNull(onMainGet { app.activeTabOrNull() })
                assertEquals(0, onMainGet { app.activeWorkspace().visibleCount() })
            } finally {
                onMain {
                    app.uiCallbacks = previous
                    app.switchToWorkspace(app.workspaces.indexOfFirst { it.id == original })
                }
                drainStorage()
                created.asReversed().forEach { id ->
                    onMain { assertTrue("Switch fixture deletion", app.deleteWorkspace(id)) }
                    drainStorage()
                }
            }
        } }
    }
}
