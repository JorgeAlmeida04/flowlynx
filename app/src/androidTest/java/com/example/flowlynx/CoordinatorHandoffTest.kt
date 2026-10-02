package com.example.flowlynx

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.flowlynx.FlowlynxApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Best-effort handoff coverage for the coordinator tab/workspace lifecycle and
 * the navigate-to-loadUri/currentUrl caller path. Runs against the real
 * application instance, so every coordinator call happens on the main thread
 * via [androidx.test.platform.app.Instrumentation.runOnMainSync]; state is
 * captured on main and asserted on the test thread.
 */
@RunWith(AndroidJUnit4::class)
class CoordinatorHandoffTest {

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val app get() = instrumentation.targetContext.applicationContext as FlowlynxApp

    private fun onMain(action: () -> Unit) {
        instrumentation.runOnMainSync(action)
    }

    @Test
    fun defaultWorkspace_seedHandoffLeavesUsableState() {
        onMain { app.ensureDefaultWorkspace() }
        val counts = intArrayOf(0, 0, -1)
        onMain {
            counts[0] = app.workspaces.size
            counts[1] = app.activeWorkspace().tabs.size
            counts[2] = app.activeWorkspace().activeTabIndex
        }
        assertTrue(counts[0] >= 1)
        assertTrue(counts[1] >= 1)
        assertTrue(counts[2] in 0 until counts[1])
    }

    @Test
    fun tabLifecycle_createSwitchCloseHandoff() {
        onMain { app.ensureDefaultWorkspace() }
        val before = intArrayOf(0, 0)
        onMain {
            before[0] = app.activeWorkspace().tabs.size
            before[1] = app.activeWorkspace().activeTabIndex
        }

        onMain { app.createTab() }
        val created = intArrayOf(0, -1)
        onMain {
            created[0] = app.activeWorkspace().tabs.size
            created[1] = app.activeWorkspace().activeTabIndex
        }
        assertEquals(before[0] + 1, created[0])
        assertEquals(created[0] - 1, created[1])

        onMain { app.switchToTab(before[1]) }
        val switched = intArrayOf(-1)
        onMain { switched[0] = app.activeWorkspace().activeTabIndex }
        assertEquals(before[1], switched[0])

        onMain { app.closeTab(created[0] - 1) }
        val closed = intArrayOf(0, -1)
        onMain {
            closed[0] = app.activeWorkspace().tabs.size
            closed[1] = app.activeWorkspace().activeTabIndex
        }
        assertEquals(created[0] - 1, closed[0])
        assertTrue(closed[1] in 0 until closed[0])
    }

    @Test
    fun tabSwitch_staleCurrentIndexDoesNotCrash() {
        onMain { app.ensureDefaultWorkspace() }
        onMain {
            app.activeWorkspace().activeTabIndex = 999
            app.switchToTab(0)
        }
        val index = intArrayOf(-1)
        val size = intArrayOf(0)
        onMain {
            index[0] = app.activeWorkspace().activeTabIndex
            size[0] = app.activeWorkspace().tabs.size
        }
        assertEquals(0, index[0])
        assertTrue(size[0] >= 1)
    }

    @Test
    fun workspaceLifecycle_createSwitchHandoffWithStaleClamp() {
        onMain { app.ensureDefaultWorkspace() }
        val before = intArrayOf(0)
        onMain { before[0] = app.workspaces.size }

        onMain { app.createWorkspace() }
        val created = intArrayOf(0, -1)
        onMain {
            created[0] = app.workspaces.size
            created[1] = app.workspaceIndex
        }
        assertEquals(before[0] + 1, created[0])
        assertEquals(created[0] - 1, created[1])

        onMain { app.switchToWorkspace(0) }
        val back = intArrayOf(-1)
        onMain { back[0] = app.workspaceIndex }
        assertEquals(0, back[0])

        onMain {
            app.workspaces[created[0] - 1].activeTabIndex = 999
            app.switchToWorkspace(created[0] - 1)
        }
        val clamped = intArrayOf(-1, 0)
        onMain {
            clamped[0] = app.workspaceIndex
            val tabs = app.activeWorkspace().tabs
            clamped[1] = tabs.size
            assertTrue(app.activeWorkspace().activeTabIndex in tabs.indices)
        }
        assertEquals(created[0] - 1, clamped[0])
        assertTrue(clamped[1] >= 1)

        onMain { app.switchToWorkspace(0) }
    }

    @Test
    fun navigate_updatesCurrentUrlWithResolvedTarget() {
        onMain { app.ensureDefaultWorkspace() }
        val urls = arrayOfNulls<String>(2)
        onMain {
            app.navigate("example.com")
            urls[0] = app.activeTab().currentUrl
            app.navigate("hello world")
            urls[1] = app.activeTab().currentUrl
        }
        assertEquals("https://example.com", urls[0])
        assertEquals("https://duckduckgo.com/?q=hello%20world", urls[1])
    }
}
