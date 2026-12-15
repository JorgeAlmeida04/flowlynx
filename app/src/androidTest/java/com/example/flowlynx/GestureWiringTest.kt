package com.example.flowlynx

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.Settings
import android.view.InputDevice
import android.view.MotionEvent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.flowlynx.FlowlynxApp
import com.flowlynx.MainActivity
import com.flowlynx.R
import com.flowlynx.browser.tabs.OverviewMotion
import com.flowlynx.browser.tabs.TabPreviewCache
import com.flowlynx.browser.tabs.TabsSheet
import com.flowlynx.browser.toolbar.ChromeTestTags
import com.flowlynx.browser.toolbar.DockGestures
import com.flowlynx.browser.toolbar.ToolbarFragment
import com.flowlynx.browser.toolbar.ToolbarListener
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Handoff/wiring for pure-Compose CAP-2 & spec 3.3 region-locked gestures:
 * window-injected touches on the live Phone pill prove the Compose arbiter
 * routes pill tab-scrub, outer-bar workspace swipe, and whole-bar upward swipe
 * to [ToolbarListener] without leaking across axes or expanded editors.
 */
@RunWith(AndroidJUnit4::class)
class GestureWiringTest {
    @get:Rule
    val compose = createEmptyComposeRule()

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

        override fun scrubPreviewLabel(stepsFromStart: Int): String? = "Untrusted long page title ".repeat(200)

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
        compose.waitUntil(10_000) {
            val ready = (toolbar.activity?.application as? FlowlynxApp)?.isStartupReady == true
            val pillNodes = compose.onAllNodesWithTag(ChromeTestTags.URL_PILL).fetchSemanticsNodes()
            ready && pillNodes.isNotEmpty() && pillNodes.first().boundsInWindow.width > 0f
        }
    }

    /** Scrub-test-local startup handling for fresh profiles that focus the URL editor. */
    private fun waitForScrubDock(toolbar: ToolbarFragment) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        compose.waitUntil(30_000) {
            (toolbar.activity?.application as? FlowlynxApp)?.isStartupReady == true
        }
        instrumentation.runOnMainSync {
            if (toolbar.isUrlExpanded()) toolbar.cancelExpandedInput()
        }
        waitForDock(toolbar)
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

    private fun screenBoundsForTag(activity: AppCompatActivity, tag: String): Rect {
        val winBounds = compose.onNodeWithTag(tag).assertIsDisplayed().fetchSemanticsNode().boundsInWindow
        val winLoc = IntArray(2)
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            activity.window.decorView.getLocationOnScreen(winLoc)
        }
        return winBounds.translate(winLoc[0].toFloat(), winLoc[1].toFloat())
    }

    private fun injectDrag(
        x: Float,
        y: Float,
        dx: Float,
        dy: Float,
        cancel: Boolean = false,
        onMidStep: (() -> Unit)? = null,
    ) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val down = SystemClock.uptimeMillis()
        for (step in 0..6) {
            val action = when (step) {
                0 -> MotionEvent.ACTION_DOWN
                6 -> if (cancel) MotionEvent.ACTION_CANCEL else MotionEvent.ACTION_UP
                else -> MotionEvent.ACTION_MOVE
            }
            val e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x + dx * step / 6f, y + dy * step / 6f, 0)
            e.source = InputDevice.SOURCE_TOUCHSCREEN
            instrumentation.sendPointerSync(e)
            e.recycle()
            Thread.sleep(20)
            if (step == 3) onMidStep?.invoke()
        }
        instrumentation.waitForIdleSync()
        compose.waitForIdle()
    }

    private fun coordinatorOf(activity: AppCompatActivity): FlowlynxApp {
        val field = MainActivity::class.java.getDeclaredField("coordinator")
        field.isAccessible = true
        return field.get(activity) as FlowlynxApp
    }

    @Test
    fun windowInjectedGesturesTraversePureComposeChrome() = windowGestures(false)

    @android.annotation.SuppressLint("RestrictedApi")
    @Test
    fun constrainedPaneKeepsControlReachabilityAndWindowGestureOwnership() = windowGestures(true)

    @android.annotation.SuppressLint("RestrictedApi")
    private fun windowGestures(constrained: Boolean) {
        if (constrained) androidx.window.layout.WindowInfoTracker.overrideDecorator(object : androidx.window.layout.WindowInfoTrackerDecorator {
            override fun decorate(tracker: androidx.window.layout.WindowInfoTracker) = object : androidx.window.layout.WindowInfoTracker {
                override fun windowLayoutInfo(activity: android.app.Activity): kotlinx.coroutines.flow.Flow<androidx.window.layout.WindowLayoutInfo> {
                    val bounds = activity.windowManager.currentWindowMetrics.bounds
                    val d = activity.resources.displayMetrics.density
                    fun feature(rect: android.graphics.Rect, vertical: Boolean) = object : androidx.window.layout.FoldingFeature {
                        override val bounds = rect
                        override val isSeparating = true
                        override val occlusionType = androidx.window.layout.FoldingFeature.OcclusionType.FULL
                        override val orientation = if (vertical) androidx.window.layout.FoldingFeature.Orientation.VERTICAL else androidx.window.layout.FoldingFeature.Orientation.HORIZONTAL
                        override val state = androidx.window.layout.FoldingFeature.State.HALF_OPENED
                    }
                    return kotlinx.coroutines.flow.flowOf(
                        androidx.window.layout.WindowLayoutInfo(
                            listOf(
                                feature(android.graphics.Rect((140 * d).toInt(), 0, bounds.width() - (140 * d).toInt(), bounds.height()), true),
                                feature(android.graphics.Rect(0, (200 * d).toInt(), bounds.width(), bounds.height()), false),
                            ),
                        ),
                    )
                }
            }
        })
        val activity = launchMain()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        var original: java.util.UUID? = null
        var fixture: java.util.UUID? = null
        var toolbar: ToolbarFragment? = null
        try {
            toolbar = requireNotNull(toolbarOf(activity))
            waitForDock(toolbar)
            ensureCollapsed(activity, toolbar)
            val app = coordinatorOf(activity)
            instrumentation.runOnMainSync {
                original = app.activeWorkspace().id
                fixture = app.createWorkspace("Window gesture fixture", "📂").id
                repeat(3) { app.createTab() }
                toolbar.configureLayout(isWide = false, right = false)
                toolbar.cancelExpandedInput()
                toolbar.revealControls()
            }
            instrumentation.waitForIdleSync()
            instrumentation.runOnMainSync { toolbar.cancelExpandedInput() }
            instrumentation.waitForIdleSync()
            compose.waitForIdle()

            val d = activity.resources.displayMetrics.density
            // Exercise upward swipe starting over every primary control in the Phone pill.
            for (tag in listOf(ChromeTestTags.URL_PILL, ChromeTestTags.BTN_SECURITY, ChromeTestTags.BTN_TABS, ChromeTestTags.BTN_MENU, ChromeTestTags.DRAG_BAR)) {
                val bounds = screenBoundsForTag(activity, tag)
                injectDrag(
                    x = bounds.center.x,
                    y = bounds.center.y,
                    dx = 0f,
                    dy = -80 * d,
                    onMidStep = {
                        instrumentation.runOnMainSync {
                            toolbar.onPageScroll(0)
                            toolbar.onPageScroll((120 * d).toInt())
                            assertTrue("axis-locked gestures remain protected from page momentum", !toolbar.controlsHidden())
                        }
                    },
                )
                val overviewDeadline = SystemClock.uptimeMillis() + 5000
                var overview = false
                while (!overview && SystemClock.uptimeMillis() < overviewDeadline) {
                    instrumentation.runOnMainSync { overview = activity.supportFragmentManager.findFragmentByTag("TabsSheet")?.isAdded == true }
                    if (!overview) Thread.sleep(50)
                }
                instrumentation.runOnMainSync {
                    assertTrue("upward stream over $tag must open production overview", overview)
                    assertEquals("one overview", 1, activity.supportFragmentManager.fragments.filterIsInstance<com.flowlynx.browser.tabs.TabsSheet>().size)
                    assertTrue("child tap must be cancelled", !toolbar.isUrlExpanded())
                    assertTrue("menu child must be cancelled", activity.supportFragmentManager.findFragmentByTag("BrowserSurfaceSheet") == null)
                    (activity.supportFragmentManager.findFragmentByTag("TabsSheet") as androidx.fragment.app.DialogFragment).dismissNow()
                }
                instrumentation.waitForIdleSync()
                compose.waitForIdle()
            }

            val recorder = RecordingListener()
            instrumentation.runOnMainSync { toolbar.listener = recorder }
            compose.waitForIdle()

            val pillBounds = screenBoundsForTag(activity, ChromeTestTags.URL_PILL)
            val dx = DockGestures.SCRUB_STEP_DP * d * 1.5f
            injectDrag(
                x = pillBounds.center.x,
                y = pillBounds.center.y,
                dx = dx,
                dy = 0f,
                onMidStep = {
                    val previews = compose.onAllNodesWithTag(ChromeTestTags.SCRUB_PREVIEW).fetchSemanticsNodes()
                    if (previews.isNotEmpty()) {
                        val previewBounds = previews.first().boundsInWindow
                        val barBounds = compose.onNodeWithTag(ChromeTestTags.PHONE_PILL).fetchSemanticsNode().boundsInWindow
                        assertTrue("preview stays inside phone pill", previewBounds.left >= barBounds.left - 1f && previewBounds.right <= barBounds.right + 1f)
                    }
                },
            )
            assertEquals(listOf(DockGestures.stepsFromDisplacement(dx, DockGestures.SCRUB_STEP_DP * d)), recorder.commits)

            injectDrag(pillBounds.center.x, pillBounds.center.y, dx, 0f, cancel = true)
            assertEquals(1, recorder.commits.size)
            assertEquals(1, recorder.cancels)

            // Short, downward, and cancelled vertical drags never open overview or scrub.
            injectDrag(pillBounds.center.x, pillBounds.center.y, 0f, -24 * d)
            injectDrag(pillBounds.center.x, pillBounds.center.y, 0f, 20 * d)
            injectDrag(pillBounds.center.x, pillBounds.center.y, 0f, -80 * d, cancel = true)
            assertEquals(0, recorder.ups)
            assertEquals(1, recorder.commits.size)

            if (!constrained) {
                // Pointer handoff must never manufacture an upward release from another finger.
                val downTime = SystemClock.uptimeMillis()
                val px = pillBounds.center.x
                val py = pillBounds.center.y
                fun pointers(action: Int, ids: IntArray, ys: FloatArray) {
                    val properties = ids.map { id -> MotionEvent.PointerProperties().apply { this.id = id; toolType = MotionEvent.TOOL_TYPE_FINGER } }.toTypedArray()
                    val coordinates = ys.map { yVal -> MotionEvent.PointerCoords().apply { this.x = px; this.y = yVal; pressure = 1f; size = 1f } }.toTypedArray()
                    val e = MotionEvent.obtain(
                        downTime,
                        SystemClock.uptimeMillis(),
                        action,
                        ids.size,
                        properties,
                        coordinates,
                        0,
                        0,
                        1f,
                        1f,
                        0,
                        0,
                        InputDevice.SOURCE_TOUCHSCREEN,
                        0,
                    )
                    instrumentation.sendPointerSync(e)
                    e.recycle()
                }
                pointers(MotionEvent.ACTION_DOWN, intArrayOf(0), floatArrayOf(py))
                pointers(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), intArrayOf(0, 1), floatArrayOf(py, py - 80 * d))
                pointers(MotionEvent.ACTION_POINTER_UP, intArrayOf(0, 1), floatArrayOf(py, py - 80 * d))
                pointers(MotionEvent.ACTION_UP, intArrayOf(1), floatArrayOf(py - 80 * d))
                assertEquals(0, recorder.ups)
                assertEquals(1, recorder.commits.size)
            }

            // Expanded editor owns drags without triggering overview or scrub.
            instrumentation.runOnMainSync {
                toolbar.focusUrlInput()
            }
            compose.waitForIdle()
            val editorBounds = screenBoundsForTag(activity, ChromeTestTags.URL_INPUT)
            injectDrag(editorBounds.center.x, editorBounds.center.y, 0f, -80 * d)
            instrumentation.runOnMainSync {
                assertTrue("Compose editor remains active", toolbar.isUrlExpanded())
                assertEquals(0, recorder.ups)
                assertEquals(1, recorder.commits.size)
            }
        } finally {
            instrumentation.runOnMainSync {
                toolbar?.listener = activity as ToolbarListener
                val app = coordinatorOf(activity)
                original?.let { id -> app.workspaces.indexOfFirst { it.id == id }.takeIf { it >= 0 }?.let(app::switchToWorkspace) }
                fixture?.let { assertTrue(app.deleteWorkspace(it)) }
                activity.finish()
            }
            if (constrained) androidx.window.layout.WindowInfoTracker.reset()
        }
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
            var density = 1f
            instrumentation.runOnMainSync {
                toolbar.configureLayout(isWide = false, right = false)
                toolbar.updateToolbarButtons("X", 3)
                toolbar.listener = recorder
                density = toolbar.requireContext().resources.displayMetrics.density
            }
            compose.waitForIdle()
            val pillBounds = screenBoundsForTag(activity, ChromeTestTags.URL_PILL)
            assertTrue("Production URL pill must be measured", pillBounds.width > 0f)
            val stepPx = DockGestures.SCRUB_STEP_DP * density
            val dx = stepPx * 2 + stepPx / 2
            val expected = DockGestures.stepsFromDisplacement(dx, stepPx)
            assertTrue(expected > 0)
            injectDrag(pillBounds.center.x, pillBounds.center.y, dx, 0f)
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
            var slop = 0
            instrumentation.runOnMainSync {
                toolbar.configureLayout(isWide = false, right = false)
                toolbar.updateToolbarButtons("X", 3)
                toolbar.listener = recorder
                slop = android.view.ViewConfiguration.get(toolbar.requireContext()).scaledTouchSlop
            }
            compose.waitForIdle()
            val pillBounds = screenBoundsForTag(activity, ChromeTestTags.URL_PILL)
            assertTrue("Production URL pill must be measured", pillBounds.width > 0f)
            injectDrag(pillBounds.center.x, pillBounds.center.y, slop + 100f, 0f, cancel = true)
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
            instrumentation.runOnMainSync {
                toolbar.configureLayout(isWide = false, right = false)
                toolbar.updateToolbarButtons("X", 3)
                toolbar.listener = recorder
            }
            compose.waitForIdle()
            val pillBounds = screenBoundsForTag(activity, ChromeTestTags.URL_PILL)
            assertTrue("Production URL pill must be measured", pillBounds.width > 0f)
            val down = SystemClock.uptimeMillis()
            val cx = pillBounds.center.x
            val cy = pillBounds.center.y
            fun send(action: Int, x: Float) {
                val e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, cy, 0)
                e.source = InputDevice.SOURCE_TOUCHSCREEN
                instrumentation.sendPointerSync(e)
                e.recycle()
                Thread.sleep(20)
            }
            send(MotionEvent.ACTION_DOWN, cx)
            send(MotionEvent.ACTION_MOVE, cx + 150f)
            send(MotionEvent.ACTION_MOVE, cx + 2f)
            send(MotionEvent.ACTION_UP, cx + 2f)
            instrumentation.waitForIdleSync()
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
            instrumentation.runOnMainSync {
                toolbar.configureLayout(isWide = false, right = false)
                toolbar.listener = recorder
            }
            compose.waitForIdle()
            val dragBar = screenBoundsForTag(activity, ChromeTestTags.DRAG_BAR)
            assertTrue("Phone drag bar must be measured", dragBar.width > 0f)
            injectDrag(dragBar.center.x, dragBar.center.y, -140f, 0f)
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
            var d = 1f
            instrumentation.runOnMainSync {
                toolbar.configureLayout(isWide = false, right = false)
                toolbar.listener = recorder
                d = activity.resources.displayMetrics.density
            }
            compose.waitForIdle()
            val dragBar = screenBoundsForTag(activity, ChromeTestTags.DRAG_BAR)
            assertTrue("Phone drag bar must be measured", dragBar.width > 0f)
            injectDrag(dragBar.center.x, dragBar.center.y, 0f, -90 * d)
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
        val coordinator = coordinatorOf(activity)
        var original: java.util.UUID? = null
        var fixture: java.util.UUID? = null
        try {
            val toolbar = toolbarOf(activity) ?: return
            waitForDock(toolbar)
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            instrumentation.runOnMainSync {
                original = coordinator.activeWorkspace().id
                fixture = coordinator.createWorkspace("Gesture scrub fixture", "📂").id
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
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                original?.let { id -> coordinator.workspaces.indexOfFirst { it.id == id }.takeIf { it >= 0 }?.let(coordinator::switchToWorkspace) }
                fixture?.let { org.junit.Assert.assertTrue(coordinator.deleteWorkspace(it)) }
                activity.finish()
            }
        }
    }

    @Test
    fun phoneScrubShowsHeroMidDragAndCommitsOrCancelsWithoutChangingTheTab() {
        val activity = launchMain()
        val mainActivity = activity as MainActivity
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = coordinatorOf(activity)
        val toolbar = requireNotNull(toolbarOf(activity))
        var original: java.util.UUID? = null
        var fixture: java.util.UUID? = null
        val keys = listOf(Settings.Global.ANIMATOR_DURATION_SCALE, Settings.Global.TRANSITION_ANIMATION_SCALE)
        val prior = keys.associateWith { Settings.Global.getFloat(activity.contentResolver, it, 1f) }
        fun setScale(key: String, value: Float) {
            ParcelFileDescriptor.AutoCloseInputStream(
                instrumentation.uiAutomation.executeShellCommand("settings put global $key $value"),
            ).use { it.readBytes() }
        }
        try {
            keys.forEach { setScale(it, 1f) }
            waitForScrubDock(toolbar)
            ensureCollapsed(activity, toolbar)
            lateinit var tab: com.flowlynx.browser.tabs.Tab
            var fakeSession: org.mozilla.geckoview.GeckoSession? = null
            instrumentation.runOnMainSync {
                original = app.activeWorkspace().id
                val ws = app.createWorkspace("Scrub hero fixture", "📂")
                fixture = ws.id
                tab = app.createTab().apply {
                    title = "Scrub hero card"
                    currentUrl = "https://fixture.example/scrub"
                    previewDocumentReady = true
                }
                fakeSession = org.mozilla.geckoview.GeckoSession(
                    org.mozilla.geckoview.GeckoSessionSettings.Builder()
                        .contextId(ws.id.toString()).build(),
                ).apply { open(app.runtime); setActive(false) }
                tab.session = fakeSession
                val bitmap = Bitmap.createBitmap(600, 1000, Bitmap.Config.ARGB_8888)
                Canvas(bitmap).apply {
                    drawColor(Color.rgb(205, 224, 206))
                    drawRect(24f, 120f, 576f, 420f, android.graphics.Paint().apply { color = Color.rgb(60, 90, 70) })
                }
                assertTrue(TabPreviewCache.putOnDeactivate(tab.id, bitmap, false))
                toolbar.configureLayout(isWide = false, right = false)
                toolbar.cancelExpandedInput()
                toolbar.revealControls()
            }
            instrumentation.waitForIdleSync()
            compose.waitForIdle()
            val d = activity.resources.displayMetrics.density
            val pill = screenBoundsForTag(activity, ChromeTestTags.URL_PILL)
            val cx = pill.center.x
            val cy = pill.center.y
            fun send(
                action: Int,
                upDp: Float,
                downTime: Long,
                eventTime: Long = SystemClock.uptimeMillis(),
            ) {
                val event = MotionEvent.obtain(downTime, eventTime, action, cx, cy - upDp * d, 0)
                event.source = InputDevice.SOURCE_TOUCHSCREEN
                instrumentation.sendPointerSync(event)
                event.recycle()
            }
            fun begin(): Long = SystemClock.uptimeMillis().also { send(MotionEvent.ACTION_DOWN, 0f, it) }
            fun currentSheet(): TabsSheet? {
                var host: TabsSheet? = null
                instrumentation.runOnMainSync {
                    host = activity.supportFragmentManager.findFragmentByTag("TabsSheet") as? TabsSheet
                }
                return host
            }
            fun waitSheet(): TabsSheet {
                var host: TabsSheet? = null
                val deadline = SystemClock.uptimeMillis() + 5000
                while (host == null && SystemClock.uptimeMillis() < deadline) {
                    compose.waitForIdle()
                    host = currentSheet()
                    if (host == null) SystemClock.sleep(20)
                }
                return requireNotNull(host) { "overview sheet must appear mid-drag" }
            }
            fun awaitSheetGone() {
                val deadline = SystemClock.uptimeMillis() + 8000
                var gone = false
                while (!gone && SystemClock.uptimeMillis() < deadline) {
                    compose.waitForIdle()
                    instrumentation.runOnMainSync {
                        val backdrop = activity.findViewById<android.view.ViewGroup>(com.flowlynx.R.id.root_horizontal)
                            .findViewWithTag<android.view.View>("overview-backdrop")
                        gone = activity.supportFragmentManager.findFragmentByTag("TabsSheet") == null &&
                            (backdrop == null || backdrop.visibility == android.view.View.GONE)
                    }
                    if (!gone) SystemClock.sleep(20)
                }
                if (!gone) {
                    var debug = ""
                    instrumentation.runOnMainSync {
                        val host = activity.supportFragmentManager.findFragmentByTag("TabsSheet") as? TabsSheet
                        debug = "host=${host != null}, added=${host?.isAdded}, closing=${host?.isClosing}, scrub=${host?.isScrubControlled}, progress=${host?.heroProgress()}, alpha=${host?.contentAlphaValue}"
                    }
                    throw AssertionError("overview sheet must dismiss/return to page: $debug")
                }
            }
            fun awaitNoSheet() {
                compose.waitForIdle()
                assertNull("released/aborted scrub must not reopen a sheet", currentSheet())
            }
            fun awaitSettled(host: TabsSheet, timeoutMs: Long = 8000) {
                val deadline = SystemClock.uptimeMillis() + timeoutMs
                var settled = false
                while (!settled && SystemClock.uptimeMillis() < deadline) {
                    compose.waitForIdle()
                    instrumentation.runOnMainSync {
                        settled = host.isAdded && !host.isClosing &&
                            host.contentAlphaValue == 1f && !host.pageCardRunning
                    }
                    if (!settled) SystemClock.sleep(16)
                }
                assertTrue("overview must settle", settled)
            }
            fun assertTabUnchanged(session: org.mozilla.geckoview.GeckoSession?) {
                instrumentation.runOnMainSync {
                    assertSame(tab, app.activeTabOrNull())
                    assertSame(session, tab.session)
                    assertEquals(tab.id, app.activeTabOrNull()?.id)
                }
            }

            // Slow 40dp upward drag: mid-drag sheet follows clamped p, release cancels.
            val cancelDown = begin()
            Thread.sleep(20)
            for (step in 1..3) {
                send(MotionEvent.ACTION_MOVE, 10f * step, cancelDown)
                Thread.sleep(30)
            }
            instrumentation.waitForIdleSync()
            compose.waitForIdle()
            val cancelHost = waitSheet()
            var midProgress = -1f
            var midFrame: Rect? = null
            instrumentation.runOnMainSync {
                midProgress = cancelHost.heroProgress()
                midFrame = cancelHost.pageCardFrame
                assertTrue(mainActivity.hasActiveScrubForTest())
                assertTrue(mainActivity.activeScrubProgressForTest() > 0f)
            }
            assertTrue("live scrub is externally controlled", cancelHost.isScrubControlled)
            assertEquals(OverviewMotion.progressForScrub(30f), midProgress, .08f)
            val frameDeadline = SystemClock.uptimeMillis() + 3000
            while (midFrame == null && SystemClock.uptimeMillis() < frameDeadline) {
                compose.waitForIdle()
                instrumentation.runOnMainSync { midFrame = cancelHost.pageCardFrame }
            }
            assertNotNull("hero snapshot frame follows the finger", midFrame)
            assertTrue("clamped mid-progress geometry is between card and page", cancelHost.heroProgress() in .01f.. .99f)
            send(MotionEvent.ACTION_MOVE, 40f, cancelDown)
            Thread.sleep(40)
            send(MotionEvent.ACTION_UP, 40f, cancelDown)
            instrumentation.waitForIdleSync()
            awaitSheetGone()
            instrumentation.runOnMainSync { assertFalse(mainActivity.hasActiveScrubForTest()) }
            assertTabUnchanged(fakeSession)

            // Mid-scrub navigation cleanup dismisses the sheet, clears the token, and
            // a later release cannot reopen a stale/frozen overlay.
            val navDown = begin()
            Thread.sleep(16)
            for (step in 1..3) {
                send(MotionEvent.ACTION_MOVE, 15f * step, navDown)
                Thread.sleep(16)
            }
            compose.waitForIdle()
            val navHost = waitSheet()
            assertTrue(navHost.isScrubControlled)
            instrumentation.runOnMainSync {
                assertTrue(mainActivity.hasActiveScrubForTest())
                activity.onBackPressedDispatcher.onBackPressed()
            }
            awaitSheetGone()
            instrumentation.runOnMainSync { assertFalse(mainActivity.hasActiveScrubForTest()) }
            send(MotionEvent.ACTION_MOVE, 90f, navDown)
            send(MotionEvent.ACTION_UP, 90f, navDown)
            instrumentation.waitForIdleSync()
            awaitNoSheet()
            assertTabUnchanged(fakeSession)

            // Fast 100dp drag crosses p > 0.26 and commits open at the settled card.
            val commitDown = begin()
            val sessionBeforeCommit = tab.session
            Thread.sleep(16)
            for (step in 1..5) {
                send(MotionEvent.ACTION_MOVE, 20f * step, commitDown)
                Thread.sleep(16)
            }
            compose.waitForIdle()
            val commitHost = waitSheet()
            var commitMid = 0f
            instrumentation.runOnMainSync { commitMid = commitHost.heroProgress() }
            assertTrue("commit drag tracks p 1:1", commitMid > .3f && commitMid < .9f)
            send(MotionEvent.ACTION_UP, 100f, commitDown)
            instrumentation.waitForIdleSync()
            awaitSettled(commitHost)
            instrumentation.runOnMainSync {
                assertSame(tab, app.activeTabOrNull())
                assertSame(sessionBeforeCommit, tab.session)
                commitHost.dismissNow()
            }
            awaitSheetGone()

            // Fast flick below p=0.26 commits by velocity (>0.45dp/ms).
            val flickDown = SystemClock.uptimeMillis()
            send(MotionEvent.ACTION_DOWN, 0f, flickDown, flickDown)
            send(MotionEvent.ACTION_MOVE, 22f, flickDown, flickDown + 8)
            send(MotionEvent.ACTION_MOVE, 44f, flickDown, flickDown + 16)
            send(MotionEvent.ACTION_MOVE, 64f, flickDown, flickDown + 24)
            send(MotionEvent.ACTION_UP, 64f, flickDown, flickDown + 32)
            instrumentation.waitForIdleSync()
            val flickHost = waitSheet()
            awaitSettled(flickHost)
            assertFalse(flickHost.isScrubControlled)
            instrumentation.runOnMainSync { flickHost.dismissNow() }
            awaitSheetGone()
            assertTabUnchanged(sessionBeforeCommit)

            // Same fast flick held still past the bounded velocity window decays to
            // zero, so p<0.26 cancels instead of committing on a stale velocity.
            val pauseDown = SystemClock.uptimeMillis()
            send(MotionEvent.ACTION_DOWN, 0f, pauseDown, pauseDown)
            send(MotionEvent.ACTION_MOVE, 22f, pauseDown, pauseDown + 8)
            send(MotionEvent.ACTION_MOVE, 44f, pauseDown, pauseDown + 16)
            send(MotionEvent.ACTION_MOVE, 64f, pauseDown, pauseDown + 24)
            compose.waitForIdle()
            val pauseHost = waitSheet()
            assertTrue(pauseHost.isScrubControlled)
            send(MotionEvent.ACTION_UP, 64f, pauseDown, pauseDown + 250)
            instrumentation.waitForIdleSync()
            awaitSheetGone()
            assertTabUnchanged(sessionBeforeCommit)

            // Reduced motion: no mid-drag scrub frames; below 48dp stays closed,
            // just above 48dp opens directly at the final settled state.
            setScale(Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
            SystemClock.sleep(150)
            compose.waitForIdle()
            val belowDown = begin()
            Thread.sleep(20)
            for (step in 1..4) {
                send(MotionEvent.ACTION_MOVE, 10f * step, belowDown)
                Thread.sleep(30)
            }
            instrumentation.waitForIdleSync()
            compose.waitForIdle()
            assertNull("reduced motion below threshold has no mid-drag scrub", currentSheet())
            send(MotionEvent.ACTION_UP, 40f, belowDown)
            instrumentation.waitForIdleSync()
            awaitNoSheet()
            instrumentation.runOnMainSync { assertFalse(mainActivity.hasActiveScrubForTest()) }

            val reducedDown = begin()
            Thread.sleep(20)
            for (step in 1..5) {
                send(MotionEvent.ACTION_MOVE, 10f * step, reducedDown)
                Thread.sleep(30)
            }
            instrumentation.waitForIdleSync()
            compose.waitForIdle()
            assertNull("reduced motion has no mid-drag scrub even above 48dp", currentSheet())
            send(MotionEvent.ACTION_UP, 50f, reducedDown)
            instrumentation.waitForIdleSync()
            val reducedHost = waitSheet()
            awaitSettled(reducedHost, 5000)
            instrumentation.runOnMainSync {
                assertFalse("reduced motion jumps directly to the final overview", reducedHost.isScrubControlled)
                assertNull(reducedHost.pageCardFrame)
                assertFalse(reducedHost.pageCardRunning)
                reducedHost.dismissNow()
            }
            awaitSheetGone()
            assertTabUnchanged(sessionBeforeCommit)

            // Controlled late capture: with an empty cache the scrub sheet starts
            // without a hero frame and adopts the delivered capture while still
            // under live scrub control.
            setScale(Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
            SystemClock.sleep(150)
            compose.waitForIdle()
            var captureSuccess: ((Bitmap?) -> Unit)? = null
            instrumentation.runOnMainSync {
                TabPreviewCache.remove(tab.id)
                assertFalse(TabPreviewCache.hasPreview(tab.id))
                mainActivity.previewCaptureResult = { success, _ -> captureSuccess = success }
                val gv = activity.findViewById<org.mozilla.geckoview.GeckoView>(com.flowlynx.R.id.my_geckoview)
                gv.setSession(requireNotNull(fakeSession))
                toolbar.configureLayout(isWide = false, right = false)
                toolbar.cancelExpandedInput()
                toolbar.revealControls()
            }
            instrumentation.waitForIdleSync()
            compose.waitForIdle()
            val captureDown = begin()
            Thread.sleep(20)
            for (step in 1..4) {
                send(MotionEvent.ACTION_MOVE, 10f * step, captureDown)
                Thread.sleep(30)
            }
            instrumentation.waitForIdleSync()
            compose.waitForIdle()
            val captureHost = waitSheet()
            instrumentation.runOnMainSync {
                assertTrue(captureHost.isScrubControlled)
                assertNull("no cached preview means no hero frame yet", captureHost.pageCardFrame)
                assertFalse(captureHost.pageCardRunning)
            }
            val capturedBitmap = Bitmap.createBitmap(600, 1000, Bitmap.Config.ARGB_8888).apply {
                val canvas = Canvas(this)
                canvas.drawColor(Color.rgb(220, 210, 190))
                canvas.drawRect(24f, 120f, 576f, 420f, android.graphics.Paint().apply { color = Color.rgb(90, 60, 70) })
            }
            instrumentation.runOnMainSync {
                val deliver = requireNotNull(captureSuccess) { "lock-time bounded capture must begin" }
                deliver.invoke(capturedBitmap)
            }
            compose.waitUntil(5000) {
                compose.waitForIdle()
                var adopted = false
                instrumentation.runOnMainSync {
                    adopted = captureHost.isScrubControlled && captureHost.pageCardRunning &&
                        captureHost.pageCardFrame != null
                }
                adopted
            }
            instrumentation.runOnMainSync {
                assertTrue("late capture adopts under live scrub control", captureHost.isScrubControlled)
                assertTrue(captureHost.pageCardRunning)
                assertNotNull(captureHost.pageCardFrame)
                assertTrue(captureHost.heroProgress() in .01f.. .99f)
            }
            send(MotionEvent.ACTION_UP, 40f, captureDown)
            instrumentation.waitForIdleSync()
            awaitSheetGone()
            assertTabUnchanged(sessionBeforeCommit)
        } finally {
            try {
                instrumentation.runOnMainSync {
                    try {
                        toolbar.listener = activity as ToolbarListener
                        mainActivity.previewCaptureResult = null
                        original?.let { id ->
                            app.workspaces.indexOfFirst { it.id == id }.takeIf { it >= 0 }?.let(app::switchToWorkspace)
                        }
                        fixture?.let { id ->
                            app.workspaces.firstOrNull { it.id == id }?.tabs?.forEach { tab ->
                                runCatching { tab.session?.close() }
                            }
                            if (app.workspaces.any { it.id == id }) assertTrue(app.deleteWorkspace(id))
                        }
                    } finally {
                        activity.finish()
                    }
                }
            } finally {
                keys.forEach { setScale(it, prior.getValue(it)) }
            }
        }
    }

    @Test
    fun routing_workspaceSwipeSwitchesOnceAndNoOpsAtEnds() {
        val activity = launchMain()
        val coordinator = coordinatorOf(activity)
        var original: java.util.UUID? = null
        var fixture: java.util.UUID? = null
        try {
            val toolbar = toolbarOf(activity) ?: return
            waitForDock(toolbar)
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            instrumentation.runOnMainSync {
                original = coordinator.activeWorkspace().id
                if (coordinator.workspaces.size < 2) fixture = coordinator.createWorkspace("Gesture workspace fixture", "📂").id
            }
            var ws = -1
            var count = 0
            instrumentation.runOnMainSync {
                ws = coordinator.workspaceIndex
                count = coordinator.workspaces.size
            }
            assertTrue(count >= 2)
            val listener = activity as ToolbarListener
            // Existing devices may contain many workspaces; test the boundary directly.
            instrumentation.runOnMainSync { coordinator.switchToWorkspace(count - 2); listener.onWorkspaceSwipe(1) }
            instrumentation.runOnMainSync { ws = coordinator.workspaceIndex }
            assertEquals(count - 1, ws)
            // Outward swipe at the end: no switch.
            instrumentation.runOnMainSync { listener.onWorkspaceSwipe(1) }
            instrumentation.runOnMainSync { ws = coordinator.workspaceIndex }
            assertEquals(count - 1, ws)
            instrumentation.runOnMainSync { coordinator.switchToWorkspace(1); listener.onWorkspaceSwipe(-1) }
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
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                original?.let { id -> coordinator.workspaces.indexOfFirst { it.id == id }.takeIf { it >= 0 }?.let(coordinator::switchToWorkspace) }
                fixture?.let { org.junit.Assert.assertTrue(coordinator.deleteWorkspace(it)) }
                activity.finish()
            }
        }
    }
}
