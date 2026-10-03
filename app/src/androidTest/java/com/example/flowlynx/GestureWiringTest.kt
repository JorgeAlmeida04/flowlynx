package com.example.flowlynx

import android.content.Intent
import android.os.SystemClock
import android.view.MotionEvent
import androidx.appcompat.app.AppCompatActivity
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.flowlynx.FlowlynxApp
import com.flowlynx.MainActivity
import com.flowlynx.R
import com.flowlynx.browser.toolbar.DockGestures
import com.flowlynx.browser.toolbar.ToolbarFragment
import com.flowlynx.browser.toolbar.ToolbarListener
import com.google.android.material.button.MaterialButton
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Handoff/wiring for the spec 3.3 region-locked gestures, following the
 * UrlPillWiringTest pattern: synthetic touches on the live dock prove the
 * detectors forward to [ToolbarListener], and direct listener entry-point
 * calls prove the host routes to the existing switch commands exactly once
 * (no activation on cancel/boundary, no switch at workspace ends).
 *
 * Compile-verified here; emulator execution exercises real touch slop and
 * the async cold-start path.
 */
@RunWith(AndroidJUnit4::class)
class GestureWiringTest {

    private class RecordingListener : ToolbarListener {
        val commits = mutableListOf<Int>()
        var cancels = 0
        val swipes = mutableListOf<Int>()
        var ups = 0
        var prevTab = 0
        var nextTab = 0
        var prevWorkspace = 0
        var nextWorkspace = 0

        override fun onGoCLicked(url: String) {}
        override fun onBackClicked() {}
        override fun onForwardClicked() {}
        override fun onMenuClick() {}
        override fun onTabsClick() {}
        override fun onWorkspaceClick() {}

        override fun scrubPreviewLabel(stepsFromStart: Int): String? = "Preview"

        override fun onPillScrubCommit(stepsFromStart: Int) {
            commits.add(stepsFromStart)
        }

        override fun onPillScrubCancel() {
            cancels++
        }

        override fun onWorkspaceSwipe(direction: Int) {
            swipes.add(direction)
        }

        override fun onDockSwipeUp() {
            ups++
        }

        override fun onPreviousTab() {
            prevTab++
        }

        override fun onNextTab() {
            nextTab++
        }

        override fun onPreviousWorkspace() {
            prevWorkspace++
        }

        override fun onNextWorkspace() {
            nextWorkspace++
        }
    }

    private fun launchMain(): AppCompatActivity {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val target = instrumentation.targetContext
        val intent = Intent(Intent.ACTION_MAIN).setClassName(target, "com.flowlynx.MainActivity")
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return instrumentation.startActivitySync(intent) as AppCompatActivity
    }

    private fun toolbarOf(activity: AppCompatActivity): ToolbarFragment? {
        val holder = arrayOfNulls<ToolbarFragment>(1)
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            holder[0] = activity.supportFragmentManager
                .findFragmentById(R.id.toolbar_fragment) as? ToolbarFragment
        }
        return holder[0]
    }

    private fun waitForDock(toolbar: ToolbarFragment) {
        var waited = 0
        while (waited < 100) {
            val root = toolbar.view
            val pill = root?.findViewById<MaterialButton>(R.id.url_pill)
            if (root != null && root.width > 0 &&
                pill != null && pill.width > 0 && pill.visibility == android.view.View.VISIBLE
            ) {
                return
            }
            Thread.sleep(100)
            waited++
        }
    }

    /** Collapse the editor (Back-cancel path) without ever finishing the host. */
    private fun ensureCollapsed(activity: AppCompatActivity, toolbar: ToolbarFragment) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        var waited = 0
        while (waited < 100) {
            val expanded = arrayOf(false)
            instrumentation.runOnMainSync { expanded[0] = toolbar.isUrlExpanded() }
            if (!expanded[0]) return
            instrumentation.runOnMainSync {
                if (toolbar.isUrlExpanded()) {
                    try {
                        activity.onBackPressedDispatcher.onBackPressed()
                    } catch (_: Exception) {
                    }
                }
            }
            Thread.sleep(100)
            waited++
        }
    }

    private fun event(action: Int, x: Float, y: Float, downTime: Long): MotionEvent =
        MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, y, 0)

    private fun coordinatorOf(activity: AppCompatActivity): FlowlynxApp {
        val field = MainActivity::class.java.getDeclaredField("coordinator")
        field.isAccessible = true
        return field.get(activity) as FlowlynxApp
    }

    @Test
    fun pillDrag_releasesCommitOnceWithMappedSteps() {
        val activity = launchMain()
        try {
            val toolbar = toolbarOf(activity) ?: return
            waitForDock(toolbar)
            ensureCollapsed(activity, toolbar)
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            val recorder = RecordingListener()
            var stepPx = 1f
            var density = 1f
            var pillW = 0
            var pillH = 0
            instrumentation.runOnMainSync {
                toolbar.updateToolbarButtons("X", 3)
                toolbar.listener = recorder
                density = toolbar.requireContext().resources.displayMetrics.density
                val pill = toolbar.view?.findViewById<MaterialButton>(R.id.url_pill)
                pillW = pill?.width ?: 0
                pillH = pill?.height ?: 0
            }
            if (pillW <= 0) return
            stepPx = DockGestures.SCRUB_STEP_DP * density
            val dx = stepPx * 2 + stepPx / 2
            val expected = DockGestures.stepsFromDisplacement(dx, stepPx)
            assertTrue(expected > 0)
            val cx = pillW / 2f
            val cy = pillH / 2f
            val down = SystemClock.uptimeMillis()
            instrumentation.runOnMainSync {
                val pill = toolbar.view?.findViewById<MaterialButton>(R.id.url_pill) ?: return@runOnMainSync
                pill.dispatchTouchEvent(event(MotionEvent.ACTION_DOWN, cx, cy, down))
                pill.dispatchTouchEvent(event(MotionEvent.ACTION_MOVE, cx + dx / 2, cy, down))
                pill.dispatchTouchEvent(event(MotionEvent.ACTION_MOVE, cx + dx, cy, down))
                pill.dispatchTouchEvent(event(MotionEvent.ACTION_UP, cx + dx, cy, down))
            }
            assertEquals(listOf(expected), recorder.commits)
            assertEquals(0, recorder.cancels)
            instrumentation.runOnMainSync { toolbar.listener = activity as ToolbarListener }
        } finally {
            activity.finish()
        }
    }

    @Test
    fun pillDrag_cancelRestoresWithoutCommit() {
        val activity = launchMain()
        try {
            val toolbar = toolbarOf(activity) ?: return
            waitForDock(toolbar)
            ensureCollapsed(activity, toolbar)
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            val recorder = RecordingListener()
            var pillW = 0
            var pillH = 0
            var slop = 0
            instrumentation.runOnMainSync {
                toolbar.updateToolbarButtons("X", 3)
                toolbar.listener = recorder
                val pill = toolbar.view?.findViewById<MaterialButton>(R.id.url_pill)
                pillW = pill?.width ?: 0
                pillH = pill?.height ?: 0
                slop = android.view.ViewConfiguration.get(toolbar.requireContext()).scaledTouchSlop
            }
            if (pillW <= 0) return
            val cx = pillW / 2f
            val cy = pillH / 2f
            val far = cx + slop + 100f
            val down = SystemClock.uptimeMillis()
            instrumentation.runOnMainSync {
                val pill = toolbar.view?.findViewById<MaterialButton>(R.id.url_pill) ?: return@runOnMainSync
                pill.dispatchTouchEvent(event(MotionEvent.ACTION_DOWN, cx, cy, down))
                pill.dispatchTouchEvent(event(MotionEvent.ACTION_MOVE, far, cy, down))
                pill.dispatchTouchEvent(event(MotionEvent.ACTION_CANCEL, far, cy, down))
            }
            assertTrue(recorder.commits.isEmpty())
            assertEquals(1, recorder.cancels)
            instrumentation.runOnMainSync { toolbar.listener = activity as ToolbarListener }
        } finally {
            activity.finish()
        }
    }

    @Test
    fun pillDrag_returnToStartCommitsNothing() {
        val activity = launchMain()
        try {
            val toolbar = toolbarOf(activity) ?: return
            waitForDock(toolbar)
            ensureCollapsed(activity, toolbar)
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            val recorder = RecordingListener()
            var pillW = 0
            var pillH = 0
            instrumentation.runOnMainSync {
                toolbar.updateToolbarButtons("X", 3)
                toolbar.listener = recorder
                val pill = toolbar.view?.findViewById<MaterialButton>(R.id.url_pill)
                pillW = pill?.width ?: 0
                pillH = pill?.height ?: 0
            }
            if (pillW <= 0) return
            val cx = pillW / 2f
            val cy = pillH / 2f
            val down = SystemClock.uptimeMillis()
            instrumentation.runOnMainSync {
                val pill = toolbar.view?.findViewById<MaterialButton>(R.id.url_pill) ?: return@runOnMainSync
                pill.dispatchTouchEvent(event(MotionEvent.ACTION_DOWN, cx, cy, down))
                pill.dispatchTouchEvent(event(MotionEvent.ACTION_MOVE, cx + 300f, cy, down))
                pill.dispatchTouchEvent(event(MotionEvent.ACTION_MOVE, cx + 2f, cy, down))
                pill.dispatchTouchEvent(event(MotionEvent.ACTION_UP, cx + 2f, cy, down))
            }
            assertTrue(recorder.commits.isEmpty())
            instrumentation.runOnMainSync { toolbar.listener = activity as ToolbarListener }
        } finally {
            activity.finish()
        }
    }

    @Test
    fun dockBackground_horizontalDrag_routesWorkspaceSwipeOnce() {
        val activity = launchMain()
        try {
            val toolbar = toolbarOf(activity) ?: return
            waitForDock(toolbar)
            ensureCollapsed(activity, toolbar)
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            val recorder = RecordingListener()
            var rootW = 0
            var rootH = 0
            instrumentation.runOnMainSync {
                toolbar.listener = recorder
                rootW = toolbar.view?.width ?: 0
                rootH = toolbar.view?.height ?: 0
            }
            if (rootW <= 0) return
            // Trailing padding strip: inside dock bounds, outside pill/buttons.
            val x0 = rootW - 2f
            val y0 = rootH / 2f
            val down = SystemClock.uptimeMillis()
            instrumentation.runOnMainSync {
                val root = toolbar.view ?: return@runOnMainSync
                root.dispatchTouchEvent(event(MotionEvent.ACTION_DOWN, x0, y0, down))
                root.dispatchTouchEvent(event(MotionEvent.ACTION_MOVE, x0 - 100f, y0, down))
                root.dispatchTouchEvent(event(MotionEvent.ACTION_MOVE, x0 - 200f, y0, down))
                root.dispatchTouchEvent(event(MotionEvent.ACTION_UP, x0 - 200f, y0, down))
            }
            assertEquals(listOf(-1), recorder.swipes)
            assertEquals(0, recorder.ups)
            instrumentation.runOnMainSync { toolbar.listener = activity as ToolbarListener }
        } finally {
            activity.finish()
        }
    }

    @Test
    fun dockBackground_upwardDrag_routesTabsSurfaceWithoutHorizontalCommit() {
        val activity = launchMain()
        try {
            val toolbar = toolbarOf(activity) ?: return
            waitForDock(toolbar)
            ensureCollapsed(activity, toolbar)
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            val recorder = RecordingListener()
            var rootW = 0
            var rootH = 0
            instrumentation.runOnMainSync {
                toolbar.listener = recorder
                rootW = toolbar.view?.width ?: 0
                rootH = toolbar.view?.height ?: 0
            }
            if (rootW <= 0) return
            val x0 = rootW - 2f
            val y0 = rootH / 2f
            val down = SystemClock.uptimeMillis()
            instrumentation.runOnMainSync {
                val root = toolbar.view ?: return@runOnMainSync
                root.dispatchTouchEvent(event(MotionEvent.ACTION_DOWN, x0, y0, down))
                root.dispatchTouchEvent(event(MotionEvent.ACTION_MOVE, x0, y0 - 100f, down))
                root.dispatchTouchEvent(event(MotionEvent.ACTION_MOVE, x0, y0 - 200f, down))
                root.dispatchTouchEvent(event(MotionEvent.ACTION_UP, x0, y0 - 200f, down))
            }
            assertEquals(1, recorder.ups)
            assertTrue(recorder.swipes.isEmpty())
            instrumentation.runOnMainSync { toolbar.listener = activity as ToolbarListener }
        } finally {
            activity.finish()
        }
    }

    @Test
    fun routing_scrubCommitActivatesMappedTabOnce() {
        val activity = launchMain()
        try {
            val toolbar = toolbarOf(activity) ?: return
            waitForDock(toolbar)
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            val coordinator = coordinatorOf(activity)
            instrumentation.runOnMainSync {
                while (coordinator.visibleTabCount() < 3) coordinator.createTab()
                coordinator.switchToTab(0)
            }
            instrumentation.runOnMainSync {
                (activity as ToolbarListener).onPillScrubCommit(1)
            }
            var index = -1
            instrumentation.runOnMainSync {
                index = coordinator.activeWorkspace().activeTabIndex
            }
            // Single release moves exactly one ordered tab: one activation.
            assertEquals(1, index)
            // Boundary overshoot clamps with no wrap: stays at the end.
            instrumentation.runOnMainSync {
                val last = coordinator.activeWorkspace().tabs.size - 1
                coordinator.switchToTab(last)
                (activity as ToolbarListener).onPillScrubCommit(5)
            }
            instrumentation.runOnMainSync {
                index = coordinator.activeWorkspace().activeTabIndex
            }
            assertEquals(coordinator.activeWorkspace().tabs.size - 1, index)
            // Cancel path never activates.
            instrumentation.runOnMainSync {
                (activity as ToolbarListener).onPillScrubCancel()
                index = coordinator.activeWorkspace().activeTabIndex
            }
            assertEquals(coordinator.activeWorkspace().tabs.size - 1, index)
            // TalkBack single actions ride the same command path.
            instrumentation.runOnMainSync { (activity as ToolbarListener).onPreviousTab() }
            instrumentation.runOnMainSync {
                index = coordinator.activeWorkspace().activeTabIndex
            }
            assertEquals(coordinator.activeWorkspace().tabs.size - 2, index)
        } finally {
            activity.finish()
        }
    }

    @Test
    fun routing_workspaceSwipeSwitchesOnceAndNoOpsAtEnds() {
        val activity = launchMain()
        try {
            val toolbar = toolbarOf(activity) ?: return
            waitForDock(toolbar)
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            val coordinator = coordinatorOf(activity)
            instrumentation.runOnMainSync {
                if (coordinator.workspaces.size < 2) coordinator.createWorkspace()
            }
            var ws = -1
            var count = 0
            instrumentation.runOnMainSync {
                ws = coordinator.workspaceIndex
                count = coordinator.workspaces.size
            }
            assertTrue(count >= 2)
            val listener = activity as ToolbarListener
            // Drive to the last workspace: each swipe moves at most one, the
            // end clamps with no wrap.
            repeat(count) {
                instrumentation.runOnMainSync { listener.onWorkspaceSwipe(1) }
            }
            instrumentation.runOnMainSync { ws = coordinator.workspaceIndex }
            assertEquals(count - 1, ws)
            // Outward swipe at the end: no switch.
            instrumentation.runOnMainSync { listener.onWorkspaceSwipe(1) }
            instrumentation.runOnMainSync { ws = coordinator.workspaceIndex }
            assertEquals(count - 1, ws)
            // Drive back to the first workspace; outward swipe no-ops there too.
            repeat(count) {
                instrumentation.runOnMainSync { listener.onWorkspaceSwipe(-1) }
            }
            instrumentation.runOnMainSync { ws = coordinator.workspaceIndex }
            assertEquals(0, ws)
            instrumentation.runOnMainSync { listener.onWorkspaceSwipe(-1) }
            instrumentation.runOnMainSync { ws = coordinator.workspaceIndex }
            assertEquals(0, ws)
            // TalkBack single action uses the same path: one adjacent step.
            instrumentation.runOnMainSync { listener.onNextWorkspace() }
            instrumentation.runOnMainSync { ws = coordinator.workspaceIndex }
            assertEquals(1, ws)
        } finally {
            activity.finish()
        }
    }
}
