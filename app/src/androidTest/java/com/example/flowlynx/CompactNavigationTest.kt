package com.example.flowlynx

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.flowlynx.FlowlynxApp
import com.flowlynx.MainActivity
import com.flowlynx.R
import com.flowlynx.browser.tabs.Tab
import com.flowlynx.browser.toolbar.ChromeTestTags
import com.flowlynx.browser.toolbar.ToolbarFragment
import org.junit.Assert.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class CompactNavigationTest {
    private fun moveCount(count: Int) = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext.resources.getQuantityString(com.flowlynx.R.plurals.move_tab_count, count, count)
    private fun workspaceCount(name: String, count: Int) = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext.resources.getQuantityString(com.flowlynx.R.plurals.workspace_tab_count, count, name, count)
    @get:Rule val compose = createEmptyComposeRule()
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private fun main(block: () -> Unit) = instrumentation.runOnMainSync(block)
    private val fixtureActivities = mutableSetOf<MainActivity>()
    private fun launch(): MainActivity {
        val context = instrumentation.targetContext
        val activity = instrumentation.startActivitySync(Intent(Intent.ACTION_MAIN)
            .setClassName(context, "com.flowlynx.MainActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        fixtureActivities.add(activity)
        compose.waitUntil(30000) { (activity.application as FlowlynxApp).isStartupReady }
        compose.waitForIdle()
        rememberFixture(activity)
        assertCompactFixture(activity)
        return activity
    }
    private var fixtureApp: FlowlynxApp? = null
    private var originalWorkspace: UUID? = null
    private var originalHandle: Pair<String, Float>? = null
    private var originalBudget = com.flowlynx.browser.tabs.TabPreviewCache.MAX_PREVIEW_BUDGET_BYTES
    private val createdWorkspaces = mutableListOf<UUID>()
    private fun rememberFixture(activity: MainActivity) {
        fixtureActivities.add(activity)
        if (fixtureApp != null) return
        val app = activity.application as FlowlynxApp
        fixtureApp = app
        main { originalWorkspace = app.activeWorkspace().id }
        originalHandle = runBlocking { app.appPreferences!!.handlePosition.first() }
        originalBudget = com.flowlynx.browser.tabs.TabPreviewCache.configuredBudgetBytes()
    }
    private fun createWorkspace(app: FlowlynxApp, name: String, emoji: String) =
        app.createWorkspace(name, emoji).also { createdWorkspaces.add(it.id) }
    private fun createPrivateWorkspace(app: FlowlynxApp, name: String, emoji: String) =
        app.createPrivateWorkspace(name, emoji).also { createdWorkspaces.add(it.id) }
    @After fun restoreOnlyOwnedFixtureState() {
        main { fixtureActivities.forEach { if (!it.isDestroyed) it.finish() } }
        instrumentation.waitForIdleSync()
        val app = fixtureApp ?: return
        main {
            originalWorkspace?.let { id -> app.workspaces.indexOfFirst { it.id == id }.takeIf { it >= 0 }?.let(app::switchToWorkspace) }
        }
        // Give lifecycle/focus events a main-loop turn between owned deletions.
        // Native session retirement and snapshot construction must not turn
        // fixture cleanup into one long input-blocking UI transaction.
        createdWorkspaces.asReversed().forEach { id ->
            main { assertTrue("Test workspace cleanup", app.deleteWorkspace(id)) }
            runBlocking {
                var tail: kotlinx.coroutines.Job? = null
                main { tail = FlowlynxApp::class.java.getDeclaredField("pendingDismissStorageTail")
                    .apply { isAccessible = true }.get(app) as? kotlinx.coroutines.Job }
                tail?.join()
                app.tabCoordinator.serialized { }
            }
        }
        main {
            com.flowlynx.browser.tabs.TabPreviewCache.configure(originalBudget)
        }
        originalHandle?.let { (side, height) -> runBlocking { app.appPreferences!!.setHandlePosition(side, height) } }
    }
    private fun toolbar(activity: MainActivity) = activity.supportFragmentManager.findFragmentById(R.id.toolbar_fragment) as ToolbarFragment

    private fun liveChromeFixture(activity: MainActivity) {
        val app = fixtureApp!!
        val ws = createWorkspace(app, "Live chrome fixture", "🌐")
        val tab = app.createTab()
        tab.currentUrl = "https://chrome-fixture.invalid/"
        tab.session = app.createNewSession(ws.id, tab)
        MainActivity::class.java.getDeclaredMethod("attachActiveSession").apply { isAccessible = true }.invoke(activity)
    }

    @Test fun hiddenChromeUpwardAndHandleDragKeepPageAndSelection() {
        val activity = launch()
        try {
            val app = activity.application as FlowlynxApp
            var original: UUID? = null
            var width = 0; var height = 0
            var moved: Pair<String, Float>? = null
            runBlocking { app.appPreferences!!.setHandlePosition("RIGHT", .6f) }
            main { liveChromeFixture(activity) }
            compose.waitForIdle()
            main {
                val toolbar = toolbar(activity)
                toolbar.cancelExpandedInput()
                toolbar.configureHandle("RIGHT", .6f)
                original = app.activeTabOrNull()?.id
                val page = activity.findViewById<View>(R.id.my_geckoview)
                width = page.width; height = page.height
                toolbar.onPageScroll(0)
                toolbar.onPageScroll((48 * activity.resources.displayMetrics.density).toInt())
                assertTrue(toolbar.controlsHidden())
                toolbar.onPageScroll(0)
                assertTrue(toolbar.controlsHidden())
            }
            val dragAcross = -width * .8f
            val dragUp = -height * .1f
            compose.onNodeWithContentDescription("Show browser controls").assertIsDisplayed().performTouchInput {
                swipe(center, center + androidx.compose.ui.geometry.Offset(dragAcross, dragUp))
            }
            compose.waitUntil(5000) {
                moved = runBlocking { app.appPreferences!!.handlePosition.first() }
                moved?.first == "LEFT"
            }
            main {
                assertTrue(toolbar(activity).controlsHidden())
                assertEquals("LEFT", moved?.first)
                assertTrue(requireNotNull(moved).second < .6f)
                assertEquals(original, app.activeTabOrNull()?.id)
                assertEquals(width, activity.findViewById<View>(R.id.my_geckoview).width)
                assertEquals(height, activity.findViewById<View>(R.id.my_geckoview).height)
            }
            compose.onNodeWithContentDescription("Show browser controls").performClick()
            main { assertFalse(toolbar(activity).controlsHidden()); assertEquals(original, app.activeTabOrNull()?.id) }
        } finally { main { activity.finish() } }
    }

    @Test fun handleDragPersistsThroughProductionRecreation() {
        val scenario = androidx.test.core.app.ActivityScenario.launch(MainActivity::class.java)
        var activity: MainActivity? = null
        try {
            scenario.onActivity { activity = it }
            compose.waitUntil(30000) { (activity!!.application as FlowlynxApp).isStartupReady }
            rememberFixture(activity!!)
            val app = fixtureApp!!
            scenario.onActivity { liveChromeFixture(it) }
            runBlocking { app.appPreferences!!.setHandlePosition("RIGHT", .7f) }
            compose.waitForIdle()
            scenario.onActivity {
                toolbar(it).cancelExpandedInput()
                toolbar(it).onPageScroll(0)
                toolbar(it).onPageScroll((60 * it.resources.displayMetrics.density).toInt())
            }
            val node = compose.onNodeWithContentDescription("Show browser controls")
            val before = node.fetchSemanticsNode().boundsInWindow
            node.performTouchInput { swipe(center, center + androidx.compose.ui.geometry.Offset(-before.left * .85f, -150f)) }
            var saved: Pair<String, Float>? = null
            compose.waitUntil(5000) {
                saved = runBlocking { app.appPreferences!!.handlePosition.first() }
                saved!!.first == "LEFT" && saved!!.second < .7f
            }
            scenario.recreate()
            scenario.onActivity {
                activity = it
                toolbar(it).cancelExpandedInput()
                toolbar(it).onPageScroll(0)
                toolbar(it).onPageScroll((60 * it.resources.displayMetrics.density).toInt())
            }
            compose.waitForIdle()
            val restored = compose.onNodeWithContentDescription("Show browser controls").assertIsDisplayed().fetchSemanticsNode().boundsInWindow
            assertTrue("restored physical left edge", restored.left < before.left / 2)
            val dragged = saved!!
            assertEquals(dragged, runBlocking { app.appPreferences!!.handlePosition.first() })
            scenario.onActivity {
                val root = it.findViewById<View>(R.id.toolbar_fragment)
                val insets = androidx.core.view.ViewCompat.getRootWindowInsets(root)!!
                val safe = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                val available = root.height - safe.top - safe.bottom - restored.height
                assertEquals(safe.top + available * dragged.second, restored.top, 12f * it.resources.displayMetrics.density)
            }
        } finally { scenario.close() }
    }

    @Test fun abandonedReplacementKeepsOverviewAndManagerCommands() {
        val activity = launch()
        try {
            val app = fixtureApp!!
            lateinit var ws: com.flowlynx.browser.workspaces.Workspace
            main {
                ws = createWorkspace(app, "Abandoned owner", "📂")
                ws.tabs.add(Tab(title = "Still owned", currentUrl = "https://owned.invalid/"))
                toolbar(activity).cancelExpandedInput(); activity.onTabsClick()
            }
            compose.waitForIdle()
            fun failBoth(request: () -> Unit) {
                val delayed = mutableListOf<Runnable>()
                main {
                    activity.beforeSheetCommit = { throw IllegalStateException("Controlled rejected commit") }
                    activity.sheetRetryPoster = { delayed.add(it) }
                    request()
                }
                compose.waitUntil(5000) { delayed.isNotEmpty() }
                main { delayed.single().run(); activity.beforeSheetCommit = null }
            }
            failBoth { activity.onWorkspaceClick() }
            compose.onNodeWithContentDescription("Close tab Still owned").performScrollTo().performClick()
            main { assertEquals(1, app.pendingDismissCount()); app.undoPendingDismissals(); activity.onWorkspaceClick() }
            failBoth { activity.onTabsClick() }
            compose.onNodeWithText("New workspace", substring = false).performScrollTo().performClick()
            compose.onNodeWithText("Workspace name").performTextInput("Still managed")
            compose.onNodeWithText("Create", substring = false).performScrollTo().performClick()
            main { assertEquals("Still managed", app.activeWorkspace().name); createdWorkspaces.add(app.activeWorkspace().id) }
        } finally { main { activity.beforeSheetCommit = null; activity.finish() } }
    }

    @Test fun retainedMoveConfirmationRejectsEveryRetirementBoundary() {
        val scenario = androidx.test.core.app.ActivityScenario.launch(MainActivity::class.java)
        var activity: MainActivity? = null
        try {
            scenario.onActivity { activity = it }
            compose.waitUntil(30000) { (activity!!.application as FlowlynxApp).isStartupReady }
            rememberFixture(activity!!)
            val app = fixtureApp!!
            lateinit var source: com.flowlynx.browser.workspaces.Workspace
            lateinit var dest: com.flowlynx.browser.workspaces.Workspace
            lateinit var tab: Tab
            scenario.onActivity {
                dest = createWorkspace(app, "Retained destination", "📂")
                source = createWorkspace(app, "Retained source", "📂")
                tab = Tab(title = "Retained move", currentUrl = "https://retained.invalid/"); source.tabs.add(tab)
                toolbar(it).cancelExpandedInput()
            }
            fun retain(): (String) -> Unit {
                lateinit var confirm: (String) -> Unit
                scenario.onActivity {
                    MainActivity::class.java.getDeclaredMethod("showMovePicker", List::class.java, String::class.java)
                        .apply { isAccessible = true }.invoke(it, listOf(tab.id), "Retained move")
                    val picker = it.supportFragmentManager.findFragmentByTag("MoveDestinationSheet")!!
                    @Suppress("UNCHECKED_CAST")
                    confirm = picker.javaClass.getDeclaredField("onConfirm").apply { isAccessible = true }.get(picker) as (String) -> Unit
                }
                return confirm
            }
            fun replay(confirm: (String) -> Unit) {
                main { confirm(dest.id.toString()) }
                kotlinx.coroutines.runBlocking { app.tabCoordinator.serialized { } }
                main { assertEquals(listOf(tab.id), source.tabs.map { it.id }); assertEquals(0, dest.visibleCount()) }
            }
            var confirm = retain()
            scenario.onActivity { (it.supportFragmentManager.findFragmentByTag("MoveDestinationSheet") as androidx.fragment.app.DialogFragment).dismissNow() }
            replay(confirm)
            confirm = retain(); scenario.onActivity { it.onWorkspaceClick() }; replay(confirm)
            confirm = retain(); scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED); replay(confirm)
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
            confirm = retain()
            scenario.onActivity { MainActivity::class.java.getDeclaredMethod("onSaveInstanceState", Bundle::class.java).apply { isAccessible = true }.invoke(it, Bundle()) }
            replay(confirm)
            scenario.recreate(); scenario.onActivity { activity = it; fixtureActivities.add(it) }
            confirm = retain()
            main {
                val owner = app.uiCallbacks
                try { app.uiCallbacks = null; confirm(dest.id.toString()) } finally { app.uiCallbacks = owner }
            }
            run {
                main { assertEquals(listOf(tab.id), source.tabs.map { it.id }); assertEquals(0, dest.visibleCount()) }
            }
            scenario.recreate(); scenario.onActivity { activity = it; fixtureActivities.add(it) }; replay(confirm)
            // Normal confirmation is covered through the actual rendered Move in acceptance.
        } finally { scenario.close() }
    }

    @android.annotation.SuppressLint("RestrictedApi")
    @Test fun activityUndoIsFoldSafeTouchableAndResumesOnlyOriginalWindow() {
        installFold(false)
        val scenario = androidx.test.core.app.ActivityScenario.launch(MainActivity::class.java)
        var activity: MainActivity? = null
        try {
            scenario.onActivity { activity = it }
            compose.waitUntil(30000) { (activity!!.application as FlowlynxApp).isStartupReady }
            rememberFixture(activity!!); val app = fixtureApp!!
            scenario.onActivity {
                val ws = createWorkspace(app, "Activity Undo", "📂")
                ws.tabs.addAll(List(3) { Tab(title = "Activity undo $it", currentUrl = "https://undo.invalid/$it") })
                toolbar(it).cancelExpandedInput(); it.onTabsClick()
            }
            compose.onNodeWithTag("compact-tab-cards").performScrollToNode(hasContentDescription("Close tab Activity undo 0"))
            compose.onNodeWithContentDescription("Close tab Activity undo 0").performScrollTo().performClick()
            var deadline = 0L
            scenario.onActivity {
                deadline = app.pendingExpiryUptime()
                (it.supportFragmentManager.findFragmentByTag("TabsSheet") as androidx.fragment.app.DialogFragment).dismissNow()
            }
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
            Thread.sleep(200)
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
            var x = 0f; var y = 0f
            compose.waitUntil(3000) {
                var ready = false
                main {
                    assertEquals(deadline, app.pendingExpiryUptime())
                    val action = activity!!.findViewById<View>(com.google.android.material.R.id.snackbar_action)
                    if (action?.isShown == true && action.width > 0) {
                        val rect = android.graphics.Rect(); assertTrue(action.getGlobalVisibleRect(rect))
                        val d = activity!!.resources.displayMetrics.density
                        val window = activity!!.windowManager.currentWindowMetrics.bounds
                        val hinge = android.graphics.Rect(0, window.height()-(300*d).toInt(), window.width(), window.height()-(110*d).toInt())
                        assertFalse("Activity Undo clears hinge", android.graphics.Rect.intersects(rect, hinge))
                        assertTrue(rect.height() >= 48*d-1)
                        x = rect.exactCenterX(); y = rect.exactCenterY(); ready = true
                    }
                }; ready
            }
            val down = android.os.SystemClock.uptimeMillis()
            for (action in listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP)) {
                val e = android.view.MotionEvent.obtain(down, android.os.SystemClock.uptimeMillis(), action, x, y, 0)
                e.source = android.view.InputDevice.SOURCE_TOUCHSCREEN; instrumentation.sendPointerSync(e); e.recycle()
            }
            compose.waitUntil(3000) { var restored = false; main { restored = app.pendingDismissCount() == 0 && app.activeWorkspace().visibleCount() == 3 }; restored }
            scenario.onActivity { it.onTabsClick() }
            compose.onNodeWithTag("compact-tab-cards").performScrollToNode(hasContentDescription("Close tab Activity undo 0"))
            compose.onNodeWithContentDescription("Close tab Activity undo 0").performScrollTo().performClick()
            scenario.onActivity { deadline = app.pendingExpiryUptime() }
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
            Thread.sleep((deadline-android.os.SystemClock.elapsedRealtime()+200).coerceAtLeast(0L))
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
            main {
                assertEquals(0, app.pendingDismissCount())
                val action = activity!!.findViewById<View>(com.google.android.material.R.id.snackbar_action)
                assertTrue(action == null || !action.isShown || !action.isEnabled)
            }
        } finally { scenario.close(); androidx.window.layout.WindowInfoTracker.reset() }
    }

    @Test fun externalUserDismissalsConsumeExactlyTheirDeliveryWithoutOpening() {
        val scenario = androidx.test.core.app.ActivityScenario.launch(MainActivity::class.java)
        var activity: MainActivity? = null
        var routing: String? = null
        var app: FlowlynxApp? = null
        try {
            scenario.onActivity { activity = it }
            compose.waitUntil(30000) { (activity!!.application as FlowlynxApp).isStartupReady }
            rememberFixture(activity!!); app = fixtureApp!!
            routing = runBlocking { app.appPreferences!!.externalIntentRouting.first() }
            runBlocking { app.appPreferences!!.setExternalIntentRouting(com.flowlynx.browser.storage.AppPreferences.ROUTING_PROMPT) }
            scenario.onActivity { createWorkspace(app, "Dismiss external", "📂") }
            val before = app.workspaces.sumOf { it.visibleCount() }
            for (route in listOf("Back", "scrim", "drag", "Cancel")) {
                scenario.onActivity { deliverExternal(it, "https://external-fixture.invalid/$route") }
                compose.waitUntil(10000) { var ready = false; main { ready = activity!!.supportFragmentManager.findFragmentByTag("MoveDestinationSheet")?.isAdded == true }; ready }
                if (route == "scrim" || route == "drag") {
                    // Bound this fixture's sheet so it has a real outside scrim
                    // even when the device already has many existing workspaces.
                    main {
                        val picker = activity!!.supportFragmentManager.findFragmentByTag("MoveDestinationSheet") as androidx.fragment.app.DialogFragment
                        val dialog = picker.requireDialog() as com.google.android.material.bottomsheet.BottomSheetDialog
                        val bottom = dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)!!
                        val height = activity!!.windowManager.currentWindowMetrics.bounds.height() / 2
                        dialog.behavior.maxHeight = height
                        bottom.layoutParams = bottom.layoutParams.apply { this.height = height }
                        bottom.requestLayout()
                    }
                    instrumentation.waitForIdleSync()
                }
                when (route) {
                    "Back" -> instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
                    "Cancel" -> androidx.test.espresso.Espresso.onView(androidx.test.espresso.matcher.ViewMatchers.withContentDescription("Cancel without changing anything"))
                        .perform(androidx.test.espresso.action.ViewActions.scrollTo(), androidx.test.espresso.action.ViewActions.click())
                    else -> {
                        var x = 0f; var y = 0f; var end = 0f
                        main {
                            val picker = activity!!.supportFragmentManager.findFragmentByTag("MoveDestinationSheet") as androidx.fragment.app.DialogFragment
                            val bottom = picker.requireDialog().findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
                            val loc = IntArray(2); bottom.getLocationOnScreen(loc)
                            x = loc[0]+bottom.width/2f
                            if (route == "scrim") { y = loc[1]/2f; assertTrue("visible scrim", loc[1] > 0); end = y }
                            else { y = loc[1]+8*activity!!.resources.displayMetrics.density; end = activity!!.windowManager.currentWindowMetrics.bounds.bottom-2f }
                        }
                        val down = android.os.SystemClock.uptimeMillis()
                        for (i in 0..12) {
                            val action = if (i == 0) android.view.MotionEvent.ACTION_DOWN else if (i == 12) android.view.MotionEvent.ACTION_UP else android.view.MotionEvent.ACTION_MOVE
                            val e = android.view.MotionEvent.obtain(down, android.os.SystemClock.uptimeMillis(), action, x, y+(end-y)*i/12, 0)
                            e.source = android.view.InputDevice.SOURCE_TOUCHSCREEN; instrumentation.sendPointerSync(e); e.recycle(); Thread.sleep(15)
                        }
                    }
                }
                compose.waitUntil(5000) { app.pendingExternalDelivery() == null }
                scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
                scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
                scenario.recreate(); scenario.onActivity { activity = it; fixtureActivities.add(it) }
                main { assertNull(app.pendingExternalDelivery()); assertEquals(before, app.workspaces.sumOf { it.visibleCount() }); assertNull(activity!!.supportFragmentManager.findFragmentByTag("MoveDestinationSheet")) }
            }
        } finally {
            main { app?.pendingExternalDelivery()?.takeIf { it.dataString?.startsWith("https://external-fixture.invalid/") == true }?.let { app?.consumeExternalDelivery(it) } }
            routing?.let { runBlocking { app!!.appPreferences!!.setExternalIntentRouting(it) } }
            scenario.close()
        }
    }

    @Test fun delayedSheetRetryCannotReplaceNewerSameWorkspaceSurfaceOrDrawer() {
        val activity = launch()
        try {
            val app = fixtureApp!!
            main { createWorkspace(app, "Retry fixture", "📂") }
            val delayed = mutableListOf<Runnable>()
            main {
                activity.sheetRetryPoster = { delayed.add(it) }
                activity.beforeSheetCommit = { throw IllegalStateException("Controlled active transaction") }
                activity.onTabsClick()
            }
            compose.waitUntil(5000) { delayed.isNotEmpty() }
            main {
                activity.beforeSheetCommit = null
                activity.onWorkspaceClick()
            }
            compose.waitForIdle()
            main {
                val newer = activity.supportFragmentManager.findFragmentByTag("WorkspacesSheet")
                assertNotNull(newer)
                delayed.removeAt(0).run()
                assertSame(newer, activity.supportFragmentManager.findFragmentByTag("WorkspacesSheet"))
                assertNull(activity.supportFragmentManager.findFragmentByTag("TabsSheet"))
                activity.beforeSheetCommit = { throw IllegalStateException("Controlled active transaction") }
                activity.onTabsClick()
            }
            compose.waitUntil(5000) { delayed.isNotEmpty() }
            main {
                activity.beforeSheetCommit = null
                activity.onMenuClick()
                delayed.removeAt(0).run()
                assertNull(activity.supportFragmentManager.findFragmentByTag("TabsSheet"))
            }
            compose.onAllNodesWithText("History", substring = false).onFirst().assertIsDisplayed()
            instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        } finally {
            main { activity.beforeSheetCommit = null; activity.finish() }
        }
    }

    @Test fun successfulLateCompositorResultsRejectDocumentTransitionsAndCloseUndoWithBoundedBursts() {
        val activity = launch()
        try {
            val app = fixtureApp!!
            val cache = com.flowlynx.browser.tabs.TabPreviewCache
            val capture = MainActivity::class.java.getDeclaredMethod("capturePreviewForSession", org.mozilla.geckoview.GeckoSession::class.java).apply { isAccessible = true }
            var delivery: ((android.graphics.Bitmap?) -> Unit)? = null
            var nativeCalls = 0
            lateinit var tab: Tab
            main {
                val ws = createWorkspace(app, "Controlled capture", "📷")
                tab = app.createTab()
                tab.session = app.createNewSession(ws.id, tab)
                MainActivity::class.java.getDeclaredMethod("attachActiveSession").apply { isAccessible = true }.invoke(activity)
                toolbar(activity).cancelExpandedInput()
            }
            compose.waitUntil(10000) { cache.captureRequests.inFlightCount() == 0 }
            main {
                activity.previewCaptureResult = { success, _ -> nativeCalls++; delivery = success }
                val session = tab.session!!
                fun pixels() = android.graphics.Bitmap.createBitmap(32, 32, android.graphics.Bitmap.Config.ARGB_8888).also {
                    it.eraseColor(android.graphics.Color.RED); it.setPixel(16, 16, android.graphics.Color.BLUE)
                }
                session.progressDelegate!!.onPageStop(session, true)
                capture.invoke(activity, session)
                val valid = pixels()
                assertNotNull("controlled capture must enter native boundary", delivery)
                delivery!!(valid)
                assertNotNull("control result must publish", cache.get(tab.id))
                val transitions = listOf<() -> Unit>(
                    { app.navigate("https://next.fixture.example/") },
                    { session.progressDelegate!!.onPageStart(session, tab.currentUrl) },
                    { app.goBack() },
                    { app.goForward() },
                    { session.navigationDelegate!!.onLocationChange(session, "https://same.fixture.example/", mutableListOf(), false) },
                    { app.closeTab(app.activeWorkspace().activeTabIndex); app.undoPendingDismissals() },
                )
                for (transition in transitions) {
                    session.progressDelegate!!.onPageStop(session, true)
                    cache.putOnDeactivate(tab.id, pixels(), false)
                    capture.invoke(activity, session)
                    val calls = nativeCalls
                    repeat(100) { capture.invoke(activity, session) }
                    assertEquals(calls, nativeCalls)
                    transition()
                    assertNull("transition must discard old cached pixels immediately", cache.get(tab.id))
                    assertEquals(1, cache.captureRequests.inFlightCount())
                    repeat(100) { capture.invoke(activity, session) }
                    assertEquals(calls, nativeCalls)
                    val stale = pixels()
                    delivery!!(stale)
                    assertTrue("callback must release stale native pixels", stale.isRecycled)
                    assertEquals(0, cache.captureRequests.inFlightCount())
                    assertNull("successful late callback must not republish", cache.get(tab.id))
                }
                activity.previewCaptureResult = null
            }
        } finally { main { activity.previewCaptureResult = null; activity.finish() } }
    }

    @Test fun successfulExternalChoiceIsConsumedBeforeDetachmentAndSurvivesInterruption() {
        val scenario = androidx.test.core.app.ActivityScenario.launch(MainActivity::class.java)
        var activity: MainActivity? = null
        var routing: String? = null
        var app: FlowlynxApp? = null
        try {
            scenario.onActivity { activity = it }
            compose.waitUntil(30000) { (activity!!.application as FlowlynxApp).isStartupReady }
            rememberFixture(activity!!); app = fixtureApp!!
            routing = runBlocking { app.appPreferences!!.externalIntentRouting.first() }
            runBlocking { app.appPreferences!!.setExternalIntentRouting(com.flowlynx.browser.storage.AppPreferences.ROUTING_PROMPT) }
            lateinit var target: com.flowlynx.browser.workspaces.Workspace
            scenario.onActivity { target = createWorkspace(app, "Confirmed external", "📂"); deliverExternal(it, "https://external-fixture.invalid/confirmed") }
            compose.waitUntil(10000) { var ready = false; main { ready = activity!!.supportFragmentManager.findFragmentByTag("MoveDestinationSheet")?.isAdded == true }; ready }
            scenario.onActivity {
                val sheet = it.supportFragmentManager.findFragmentByTag("MoveDestinationSheet")!!
                @Suppress("UNCHECKED_CAST")
                val confirm = sheet.javaClass.getDeclaredField("onConfirm").apply { isAccessible = true }.get(sheet) as (String) -> Unit
                // Production confirmation, deliberately before the button's dismiss().
                confirm(target.id.toString())
                assertTrue(sheet.isAdded)
                assertNull("successful choice already consumed its exact delivery", app.pendingExternalDelivery())
                assertEquals(1, target.visibleCount())
            }
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
            scenario.recreate(); scenario.onActivity { activity = it; fixtureActivities.add(it) }
            compose.waitForIdle()
            main {
                assertNull(app.pendingExternalDelivery()); assertEquals(1, target.visibleCount())
                assertNull(activity!!.supportFragmentManager.findFragmentByTag("MoveDestinationSheet"))
            }
            // A failed destination is not a successful Open and remains queued.
            scenario.onActivity { deliverExternal(it, "https://external-fixture.invalid/failed") }
            compose.waitUntil(10000) { var ready = false; main { ready = activity!!.supportFragmentManager.findFragmentByTag("MoveDestinationSheet")?.isAdded == true }; ready }
            scenario.onActivity {
                val sheet = it.supportFragmentManager.findFragmentByTag("MoveDestinationSheet")!!
                @Suppress("UNCHECKED_CAST")
                val confirm = sheet.javaClass.getDeclaredField("onConfirm").apply { isAccessible = true }.get(sheet) as (String) -> Unit
                confirm(UUID.randomUUID().toString())
                assertNotNull(app.pendingExternalDelivery()); assertEquals(1, target.visibleCount())
            }
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
            main { assertNotNull(app.pendingExternalDelivery()) }
        } finally {
            main { app?.pendingExternalDelivery()?.takeIf { it.dataString?.startsWith("https://external-fixture.invalid/") == true }?.let { app?.consumeExternalDelivery(it) } }
            routing?.let { old -> runBlocking { app!!.appPreferences!!.setExternalIntentRouting(old) } }
            scenario.close()
        }
    }

    @Test fun undoRehostingKeepsOriginalDeadlineAndCommitRemovesOverviewAction() {
        val activity = launch()
        try {
            val app = fixtureApp!!
            main {
                val ws = createWorkspace(app, "Undo deadline", "📂")
                ws.tabs.addAll(List(3) { Tab(title = "Deadline $it", currentUrl = "https://deadline.invalid/$it") })
                ws.activeTabIndex = 0; toolbar(activity).cancelExpandedInput(); activity.onTabsClick()
            }
            compose.onNodeWithContentDescription("Close tab Deadline 0").performScrollTo().performClick()
            var deadline = 0L
            main { deadline = app.pendingExpiryUptime(); assertTrue(deadline > android.os.SystemClock.elapsedRealtime()) }
            Thread.sleep(750)
            main { (activity.supportFragmentManager.findFragmentByTag("TabsSheet") as com.flowlynx.browser.tabs.TabsSheet).dismissNow() }
            Thread.sleep(400)
            main { activity.onTabsClick(); assertEquals(deadline, app.pendingExpiryUptime()) }
            lateinit var action: View
            compose.waitUntil(5000) {
                var visible = false
                main {
                    val bar = (activity.supportFragmentManager.findFragmentByTag("TabsSheet") as? com.flowlynx.browser.tabs.TabsSheet)
                        ?.dialog?.findViewById<View>(com.google.android.material.R.id.snackbar_action)
                    if (bar?.isShown == true) { action = bar; visible = true }
                }; visible
            }
            // Reopening close to expiry cannot grant another four seconds.
            Thread.sleep((deadline - android.os.SystemClock.elapsedRealtime() - 800).coerceAtLeast(0L))
            main {
                (activity.supportFragmentManager.findFragmentByTag("TabsSheet") as com.flowlynx.browser.tabs.TabsSheet).dismissNow()
                activity.onTabsClick(); assertEquals(deadline, app.pendingExpiryUptime())
            }
            compose.waitUntil(6000) { var expired = false; main { expired = app.pendingDismissCount() == 0 }; expired }
            main {
                assertTrue("retired banner cannot offer Undo", !action.isShown || !action.isEnabled)
                val banner = (activity.supportFragmentManager.findFragmentByTag("TabsSheet") as? com.flowlynx.browser.tabs.TabsSheet)
                    ?.dialog?.findViewById<View>(com.google.android.material.R.id.snackbar_action)
                assertTrue(banner == null || !banner.isShown || !banner.isEnabled)
                app.closeTab(0)
                assertTrue("new dismissal gets a new rolling window", app.pendingExpiryUptime() > deadline)
                app.undoPendingDismissals()
            }
        } finally { main { activity.finish() } }
    }

    @android.annotation.SuppressLint("RestrictedApi")
    @Test fun overviewUndoUsesFoldSafePaneAndReceivesInjectedTouch() {
        installFold(false)
        val activity = launch()
        try {
            val app = fixtureApp!!
            main {
                val ws = createWorkspace(app, "Fold safe Undo", "📂")
                ws.tabs.addAll(List(2) { Tab(title = "Fold Undo $it", currentUrl = "https://undo.invalid/$it") })
                ws.activeTabIndex = 0; toolbar(activity).cancelExpandedInput(); activity.onTabsClick()
            }
            compose.onNodeWithContentDescription("Close tab Fold Undo 0").performScrollTo().performClick()
            var x = 0f; var y = 0f
            compose.waitUntil(3000) {
                var ready = false
                main {
                    val sheet = activity.supportFragmentManager.findFragmentByTag("TabsSheet") as com.flowlynx.browser.tabs.TabsSheet
                    val action = sheet.dialog?.findViewById<View>(com.google.android.material.R.id.snackbar_action)
                    if (action?.isShown == true && action.width > 0) {
                        val rect = android.graphics.Rect(); action.getGlobalVisibleRect(rect)
                        val origin = IntArray(2); action.getLocationOnScreen(origin)
                        val d = activity.resources.displayMetrics.density
                        val window = activity.windowManager.currentWindowMetrics.bounds
                        val hinge = android.graphics.Rect(0, window.height() - (300*d).toInt(), window.width(), window.height() - (110*d).toInt())
                        val bounds = android.graphics.Rect(origin[0], origin[1], origin[0]+action.width, origin[1]+action.height)
                        assertFalse("Undo target must clear the hinge", android.graphics.Rect.intersects(bounds, hinge))
                        val hostOrigin = IntArray(2); sheet.undoHost!!.getLocationOnScreen(hostOrigin)
                        assertTrue(bounds.top >= hostOrigin[1]); assertTrue(bounds.bottom <= hostOrigin[1]+sheet.undoHost!!.height)
                        x = bounds.exactCenterX(); y = bounds.exactCenterY(); ready = true
                    }
                }; ready
            }
            val down = android.os.SystemClock.uptimeMillis()
            for (action in listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP)) {
                val event = android.view.MotionEvent.obtain(down, android.os.SystemClock.uptimeMillis(), action, x, y, 0)
                event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
                instrumentation.sendPointerSync(event); event.recycle()
            }
            compose.waitUntil(3000) { var restored = false; main { restored = app.activeWorkspace().visibleCount() == 2 && app.pendingDismissCount() == 0 }; restored }
        } finally { main { activity.finish() }; androidx.window.layout.WindowInfoTracker.reset() }
    }

    @Test fun workspaceManagerRejectsRetainedMutationsAfterReplacementStopAndUiHandoff() {
        val scenario = androidx.test.core.app.ActivityScenario.launch(MainActivity::class.java)
        var activity: MainActivity? = null
        try {
            scenario.onActivity { activity = it }
            compose.waitUntil(30000) { (activity!!.application as FlowlynxApp).isStartupReady }
            rememberFixture(activity!!)
            val app = fixtureApp!!
            scenario.onActivity {
                createWorkspace(app, "Guard first", "📂"); createPrivateWorkspace(app, "Guard private", "🔒")
                createWorkspace(app, "Guard selected", "📂"); toolbar(it).cancelExpandedInput()
            }
            fun retainCommands(): () -> Unit {
                lateinit var replay: () -> Unit
                scenario.onActivity {
                    it.onWorkspaceClick()
                    val sheet = it.supportFragmentManager.findFragmentByTag("WorkspacesSheet") as com.flowlynx.browser.workspaces.WorkspaceSheet
                    val fields = listOf("onWorkspaceSwitched", "onNewWorkspaceClicked", "onCreateWorkspace", "onCreatePrivateWorkspace", "onRenameWorkspace", "onMoveWorkspace", "onDeleteWorkspace", "onClosePrivateWorkspace", "onSaveWorkspace")
                        .associateWith { name -> sheet.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(sheet) }
                    val privateIndex = app.workspaces.indexOfFirst { ws -> ws.id in createdWorkspaces && ws.isPrivate }
                    val standardIndex = app.workspaces.indexOfFirst { ws -> ws.id in createdWorkspaces && !ws.isPrivate }
                    @Suppress("UNCHECKED_CAST")
                    replay = {
                        val before = app.workspaces.map { ws -> Triple(ws.id, ws.name, ws.tabs.map { tab -> tab.id }) }
                        val active = app.activeWorkspace().id
                        (fields["onWorkspaceSwitched"] as (Int) -> Unit)(standardIndex)
                        (fields["onNewWorkspaceClicked"] as () -> Unit)()
                        (fields["onCreateWorkspace"] as (String, String, String) -> Unit)("Retired create", "📂", "system")
                        (fields["onCreatePrivateWorkspace"] as (String, String, String) -> Unit)("Retired private", "🔒", "system")
                        (fields["onRenameWorkspace"] as (Int, String, String, String) -> Unit)(standardIndex, "Retired rename", "📂", "system")
                        (fields["onMoveWorkspace"] as (Int, Int) -> Unit)(standardIndex, privateIndex)
                        assertFalse((fields["onDeleteWorkspace"] as (Int) -> Boolean)(standardIndex))
                        assertFalse((fields["onClosePrivateWorkspace"] as (Int) -> Boolean)(privateIndex))
                        assertFalse((fields["onSaveWorkspace"] as (UUID?, Boolean, String, String, String) -> Boolean)(
                            app.workspaces[standardIndex].id, false, "Retired save", "📂", "system"))
                        assertEquals(before, app.workspaces.map { ws -> Triple(ws.id, ws.name, ws.tabs.map { tab -> tab.id }) })
                        assertEquals(active, app.activeWorkspace().id)
                    }
                }
                return replay
            }
            var replay: (() -> Unit)? = retainCommands()
            scenario.onActivity { it.onTabsClick(); replay!!() }
            replay = null
            replay = retainCommands()
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED); main { replay!!() }
            replay = null
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
            val handedOff = retainCommands()
            var previous: FlowlynxApp.UiCallbacks? = null
            scenario.onActivity {
                previous = app.uiCallbacks
                app.uiCallbacks = object : FlowlynxApp.UiCallbacks {
                    override fun onFocusUrlInput() {}
                    override fun onDuplicateBlocked(reason: String) {}
                    override fun onRecoveryLoading(text: String?) {}
                    override fun onEmptyRecoveryChanged(show: Boolean) {}
                    override fun onUrlChanged(url: String?) {}
                    override fun onToolbarStateChanged(emoji: String, tabCount: Int, theme: String, isPrivate: Boolean) {}
                }
                handedOff()
                app.uiCallbacks = previous
            }
            scenario.recreate(); scenario.onActivity { fixtureActivities.add(it) }
            main { handedOff() }
        } finally { scenario.close() }
    }

    @Test fun workspaceSelectorAndNamedRowsUseLocalizedZeroOneManyCounts() {
        val activity = launch()
        try {
            val app = fixtureApp!!
            val owners = mutableListOf<com.flowlynx.browser.workspaces.Workspace>()
            val suffix = UUID.randomUUID().toString().take(8)
            main {
                repeat(3) { count ->
                    val ws = createWorkspace(app, "Plural owner $count $suffix", "📂")
                    ws.tabs.addAll(List(count) { Tab(title = "Plural card $it") }); owners.add(ws)
                }
                toolbar(activity).cancelExpandedInput(); activity.onTabsClick()
            }
            owners.forEachIndexed { count, ws ->
                val description = workspaceCount(ws.name, count)
                compose.onNodeWithTag("compact-workspace-selector").performScrollToNode(hasContentDescription(description))
                compose.onNodeWithContentDescription(description).assertIsDisplayed()
            }
            compose.onNodeWithText("All workspaces").performScrollTo().performClick()
            owners.forEachIndexed { count, ws ->
                val description = activity.resources.getQuantityString(if (count == 2) R.plurals.workspace_tab_count_selected else R.plurals.workspace_tab_count, count, ws.name, count)
                compose.onNodeWithTag("named-workspace-list").performScrollToNode(hasContentDescription(description))
                compose.onAllNodesWithContentDescription(description).onLast().assertIsDisplayed()
            }
        } finally { main { activity.finish() } }
    }

    @Test fun toolbarBadgeUsesLocalizedFullWorkspaceNameForZeroOneManyAndSwitching() {
        val activity = launch()
        try {
            val app = fixtureApp!!
            lateinit var first: com.flowlynx.browser.workspaces.Workspace
            lateinit var second: com.flowlynx.browser.workspaces.Workspace
            main { first = createWorkspace(app, "Full workspace\nidentity", "📂"); second = createWorkspace(app, "Other full workspace", "📂") }
            fun assertBadge(name: String, count: Int) {
                val expected = activity.resources.getQuantityString(R.plurals.badge_announcement, count, count, name)
                val node = compose.onNodeWithTag(ChromeTestTags.BTN_TABS).assertIsDisplayed()
                node.assertContentDescriptionEquals(expected)
            }
            for (count in listOf(0, 1, 3)) {
                main { while (second.visibleCount() < count) app.createTab(); toolbar(activity).cancelExpandedInput() }
                compose.waitForIdle(); assertBadge(second.name, count)
            }
            main { app.switchToWorkspace(app.workspaces.indexOf(first)); toolbar(activity).cancelExpandedInput() }
            compose.waitForIdle(); assertBadge(first.name, 0)
        } finally { main { activity.finish() } }
    }

    @Test fun residentFailureAndReloadSpeakTheSameStatusAsVisibleCard() {
        val activity = launch()
        try {
            val app = fixtureApp!!
            lateinit var tab: Tab
            main {
                val ws = createWorkspace(app, "Card status", "📂")
                tab = app.createTab(); tab.title = "Status fixture"; tab.session = app.createNewSession(ws.id, tab)
                tab.session!!.loadUri("data:text/html,<title>Status fixture</title><body>Controlled status</body>")
                toolbar(activity).cancelExpandedInput()
            }
            compose.waitUntil(20000) { var ready = false; main { ready = tab.title == "Status fixture" && tab.currentUrl.startsWith("data:") && tab.previewDocumentReady }; ready }
            main {
                tab.loadFailed = true; activity.onTabsClick()
            }
            compose.onNode(hasClickAction() and hasContentDescription("Couldn't load", substring = true)).assertExists()
            compose.onNodeWithText("Couldn't load").assertExists()
            main {
                tab.loadFailed = false; tab.isReloading = true
                (activity.supportFragmentManager.findFragmentByTag("TabsSheet") as com.flowlynx.browser.tabs.TabsSheet).refreshOwnedState()
            }
            compose.onNode(hasClickAction() and hasContentDescription("Reloading", substring = true)).assertExists()
            compose.onNodeWithText("Reloading").assertExists()
        } finally { main { activity.finish() } }
    }

    @Test fun drawerUpdatesEnabledActionsWhileForegroundDelegateChanges() {
        val activity = launch()
        try {
            val app = fixtureApp!!
            lateinit var tab: Tab
            main {
                val ws = createWorkspace(app, "Live drawer", "📂"); tab = app.createTab()
                tab.currentUrl = ""; tab.session = app.createNewSession(ws.id, tab)
                MainActivity::class.java.getDeclaredMethod("attachActiveSession").apply { isAccessible = true }.invoke(activity)
                toolbar(activity).cancelExpandedInput(); activity.onMenuClick()
            }
            compose.onNodeWithTag("page-quick-reload").assertIsNotEnabled()
            compose.onNodeWithTag("page-quick-copy_url").assertIsNotEnabled()
            main {
                tab.currentUrl = "https://drawer-fixture.invalid/"
                activity.onUrlChanged(tab.currentUrl)
            }
            compose.onNodeWithTag("page-quick-reload").assertIsEnabled()
            compose.onNodeWithTag("page-quick-copy_url").assertIsEnabled()
            main {
                tab.currentUrl = "about:blank"
                activity.onUrlChanged(tab.currentUrl)
            }
            compose.onNodeWithTag("page-quick-reload").assertIsNotEnabled()
            compose.onNodeWithTag("page-quick-copy_url").assertIsNotEnabled()
        } finally { main { activity.finish() } }
    }

    @Test fun foregroundScrollDuringEditingModalAndHeldGestureDoesNotAccumulate() {
        val activity = launch()
        try {
            main { liveChromeFixture(activity); toolbar(activity).cancelExpandedInput() }
            val app = fixtureApp!!
            lateinit var tab: Tab; var y = 0; var d = 1f
            main { tab = app.activeTab(); d = activity.resources.displayMetrics.density }
            fun scroll(dp: Int) = main { y += (dp*d).toInt(); tab.session!!.scrollDelegate!!.onScrollChanged(tab.session!!, 0, y) }
            fun freshTravelHides(phase: String) {
                compose.waitUntil(5000) {
                    var ready = false
                    main { ready = activity.hasWindowFocus() && activity.supportFragmentManager.findFragmentByTag("BrowserSurfaceSheet") == null }
                    ready
                }
                scroll(47); main { assertFalse("protected travel cannot carry over", toolbar(activity).controlsHidden()) }
                scroll(2); main { assertTrue("fresh downward travel hides after $phase; gesture=" + ToolbarFragment::class.java.getDeclaredField("gestureActive").apply { isAccessible = true }.getBoolean(toolbar(activity)), toolbar(activity).controlsHidden()); toolbar(activity).revealControls() }
            }
            scroll(0); scroll(35)
            main { toolbar(activity).focusUrlInput() }; compose.waitForIdle()
            scroll(200); main { assertFalse(toolbar(activity).controlsHidden()); toolbar(activity).cancelExpandedInput() }
            freshTravelHides("editor")
            main { activity.onMenuClick() }; scroll(200)
            main { assertFalse(toolbar(activity).controlsHidden()) }
            compose.onNodeWithContentDescription("Close menu").assertIsDisplayed().performClick()
            freshTravelHides("menu")
            var x = 0f; var targetY = 0f
            val pillBounds = compose.onNodeWithTag(ChromeTestTags.URL_PILL).assertIsDisplayed().fetchSemanticsNode().boundsInWindow
            main {
                val winLoc = IntArray(2)
                activity.window.decorView.getLocationOnScreen(winLoc)
                x = winLoc[0] + (pillBounds.left + pillBounds.right) / 2f
                targetY = winLoc[1] + (pillBounds.top + pillBounds.bottom) / 2f
            }
            val down = android.os.SystemClock.uptimeMillis()
            fun pointer(action: Int) {
                val event = android.view.MotionEvent.obtain(down, android.os.SystemClock.uptimeMillis(), action, x, targetY, 0)
                event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN; instrumentation.sendPointerSync(event); event.recycle()
            }
            pointer(android.view.MotionEvent.ACTION_DOWN); scroll(200)
            main { assertFalse(toolbar(activity).controlsHidden()) }
            pointer(android.view.MotionEvent.ACTION_CANCEL); freshTravelHides("cancelled gesture")
            main { assertEquals(tab.id, app.activeTabOrNull()?.id) }
        } finally { main { activity.finish() } }
    }

    @Test fun productionHandleAccessibilityMovesAndDrawerPickerPersistGeometryAndSelection() {
        val activity = launch()
        try {
            main { liveChromeFixture(activity); toolbar(activity).cancelExpandedInput() }
            val app = fixtureApp!!
            val selected = app.activeTab().id
            runBlocking { app.appPreferences!!.setHandlePosition("RIGHT", .6f) }
            compose.waitForIdle()
            main { toolbar(activity).onPageScroll(0); toolbar(activity).onPageScroll((60*activity.resources.displayMetrics.density).toInt()) }
            val handle = compose.onNodeWithContentDescription("Show browser controls")
            val initial = handle.fetchSemanticsNode().boundsInWindow
            fun move(label: String) {
                val actions = handle.fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsActions.CustomActions]
                main { assertTrue(actions.single { it.label == label }.action()) }
                compose.waitForIdle()
            }
            move("Move handle left"); move("Move handle up")
            val moved = handle.assertIsDisplayed().fetchSemanticsNode().boundsInWindow
            assertTrue(moved.left < initial.left); assertTrue(moved.top < initial.top)
            compose.waitUntil(5000) { runBlocking { app.appPreferences!!.handlePosition.first() }.let { it.first == "LEFT" && kotlin.math.abs(it.second - .45f) < .001f } }
            main { assertTrue(toolbar(activity).controlsHidden()); assertEquals(selected, app.activeTab().id) }
            move("Move handle right"); move("Move handle down")
            handle.performClick()
            for ((entry, expected) in listOf("Left edge" to ("LEFT" to .6f), "Move up" to ("LEFT" to .45f),
                "Right edge" to ("RIGHT" to .45f), "Move down" to ("RIGHT" to .6f), "Left edge" to ("LEFT" to .6f))) {
                main { activity.onMenuClick() }
                compose.onNodeWithText("Settings", substring = false).performScrollTo().performClick()
                compose.waitUntil(5000) {
                    compose.onAllNodesWithTag("settings-hub-controls").fetchSemanticsNodes().isNotEmpty()
                }
                compose.onNodeWithTag("settings-hub-controls").performScrollTo().performClick()
                compose.waitUntil(5000) {
                    compose.onAllNodesWithTag("settings-handle-position-row").fetchSemanticsNodes().isNotEmpty()
                }
                compose.onNodeWithTag("settings-handle-position-row").performScrollTo().performClick()
                androidx.test.espresso.Espresso.onView(androidx.test.espresso.matcher.ViewMatchers.withText(entry))
                    .inRoot(androidx.test.espresso.matcher.RootMatchers.isDialog()).perform(androidx.test.espresso.action.ViewActions.click())
                compose.waitUntil(5000) { runBlocking { app.appPreferences!!.handlePosition.first() }.let { it.first == expected.first && kotlin.math.abs(it.second - expected.second) < .001f } }
                main { assertFalse(toolbar(activity).controlsHidden()); assertEquals(selected, app.activeTab().id) }
            }
            main { toolbar(activity).onPageScroll(0); toolbar(activity).onPageScroll((60*activity.resources.displayMetrics.density).toInt()) }
            assertTrue(handle.assertIsDisplayed().fetchSemanticsNode().boundsInWindow.left < initial.left)
        } finally { main { activity.finish() } }
    }

    @Test fun permissionPromptOverOverviewPreservesVisibleCommands() {
        val activity = launch()
        try {
            val app = fixtureApp!!
            lateinit var tab: Tab
            main {
                val ws = createWorkspace(app, "Permission overview", "📂")
                tab = app.createTab()
                tab.currentUrl = "https://permission-overview.invalid/"
                tab.session = app.createNewSession(ws.id, tab)
                MainActivity::class.java.getDeclaredMethod("attachActiveSession").apply { isAccessible = true }.invoke(activity)
                toolbar(activity).cancelExpandedInput()
                tab.session!!.loadUri("data:text/html,<title>Permission overview fixture</title><body>Fixture</body>")
            }
            compose.waitUntil(20000) { var ready = false; main { ready = tab.title == "Permission overview fixture" }; ready }
            main { activity.onTabsClick() }
            compose.waitUntil(5000) { compose.onAllNodesWithText("New tab", substring = false).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("New tab").assertExists()
            var responses = 0
            main {
                val permission = requireNotNull(org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission.fromJson(
                    org.json.JSONObject().put("uri", "https://permission-overview.invalid").put("principal", "").put("perm", "geolocation").put("value", 1)))
                val session = tab.session!!
                session.permissionDelegate!!.onContentPermissionRequest(session, permission)!!.accept { responses++ }
            }
            compose.waitUntil(10000) {
                var visible = false
                main { visible = MainActivity::class.java.getDeclaredField("permissionDialog").apply { isAccessible = true }.get(activity) != null }
                visible
            }
            androidx.test.espresso.Espresso.onView(androidx.test.espresso.matcher.ViewMatchers.withText(com.flowlynx.R.string.permission_deny))
                .inRoot(androidx.test.espresso.matcher.RootMatchers.isDialog()).perform(androidx.test.espresso.action.ViewActions.click())
            compose.waitUntil(10000) { responses == 1 }
            compose.onNodeWithText("New tab").performScrollTo().performClick()
            main { assertEquals("visible overview commands remain live", 2, app.activeWorkspace().visibleCount()) }
        } finally { main { activity.finish() } }
    }

    private fun deliverExternal(activity: MainActivity, url: String) {
        MainActivity::class.java.getDeclaredMethod("onNewIntent", Intent::class.java).apply { isAccessible = true }
            .invoke(activity, Intent(activity.intent).setAction(Intent.ACTION_VIEW).setData(android.net.Uri.parse(url)))
    }

    @Test fun unchosenExternalPromptSurvivesStopResumeAndRecreationWithoutDuplicateOpen() {
        val scenario = androidx.test.core.app.ActivityScenario.launch(MainActivity::class.java)
        var activity: MainActivity? = null
        var routing: String? = null
        var app: FlowlynxApp? = null
        try {
            scenario.onActivity { activity = it }
            compose.waitUntil(30000) { (activity!!.application as FlowlynxApp).isStartupReady }
            rememberFixture(activity!!)
            app = fixtureApp!!
            routing = runBlocking { app.appPreferences!!.externalIntentRouting.first() }
            runBlocking { app.appPreferences!!.setExternalIntentRouting(com.flowlynx.browser.storage.AppPreferences.ROUTING_PROMPT) }
            lateinit var target: com.flowlynx.browser.workspaces.Workspace
            val name = "External target ${UUID.randomUUID().toString().take(6)}"
            scenario.onActivity {
                target = createWorkspace(app, name, "📂")
                deliverExternal(it, "https://external-fixture.invalid/once")
            }
            fun awaitPrompt() = compose.waitUntil(10000) {
                var visible = false
                main { visible = activity!!.supportFragmentManager.findFragmentByTag("MoveDestinationSheet")?.isAdded == true }
                visible
            }
            awaitPrompt()
            instrumentation.sendStatus(2, Bundle().apply { putString("phase", "external-initial-prompt") })
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
            main { assertNotNull(app.pendingExternalDelivery()); assertEquals(0, target.visibleCount()) }
            instrumentation.sendStatus(2, Bundle().apply { putString("phase", "external-stopped-retained") })
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
            awaitPrompt()
            instrumentation.sendStatus(2, Bundle().apply { putString("phase", "external-resumed-prompt") })
            scenario.recreate()
            scenario.onActivity { activity = it }
            awaitPrompt()
            main { assertNotNull(app.pendingExternalDelivery()); assertEquals(0, target.visibleCount()) }
            instrumentation.sendStatus(2, Bundle().apply { putString("phase", "external-recreated-prompt") })
            androidx.test.espresso.Espresso.onView(androidx.test.espresso.matcher.ViewMatchers.withText(org.hamcrest.CoreMatchers.containsString(name)))
                .perform(androidx.test.espresso.action.ViewActions.scrollTo(), androidx.test.espresso.action.ViewActions.click())
            androidx.test.espresso.Espresso.onView(androidx.test.espresso.matcher.ViewMatchers.withContentDescription("Confirm Open to the selected workspace"))
                .perform(androidx.test.espresso.action.ViewActions.scrollTo(), androidx.test.espresso.action.ViewActions.click())
            compose.waitUntil(10000) { var done = false; main { done = app.pendingExternalDelivery() == null }; done }
            main { assertEquals(1, target.visibleCount()) }
            instrumentation.sendStatus(2, Bundle().apply { putString("phase", "external-opened-once") })
            scenario.recreate(); scenario.onActivity { activity = it }
            compose.waitForIdle()
            main { assertNull(app.pendingExternalDelivery()); assertEquals(1, target.visibleCount()) }
            // Explicit Cancel consumes its separate delivery without navigation.
            scenario.onActivity { deliverExternal(it, "https://external-fixture.invalid/cancel") }
            awaitPrompt()
            androidx.test.espresso.Espresso.onView(androidx.test.espresso.matcher.ViewMatchers.withText("Cancel"))
                .perform(androidx.test.espresso.action.ViewActions.scrollTo(), androidx.test.espresso.action.ViewActions.click())
            compose.waitUntil(10000) { var done = false; main { done = app.pendingExternalDelivery() == null }; done }
            main { assertEquals(1, target.visibleCount()) }
        } finally {
            main {
                app?.pendingExternalDelivery()?.takeIf { it.dataString?.startsWith("https://external-fixture.invalid/") == true }
                    ?.let { app?.consumeExternalDelivery(it) }
            }
            routing?.let { old -> runBlocking { app!!.appPreferences!!.setExternalIntentRouting(old) } }
            scenario.close()
        }
    }

    @Test fun liveEngineTitleUpdatesOpenSearchAndBatchSemanticsUseCurrentSelection() {
        val activity = launch()
        try {
            val app = fixtureApp!!
            lateinit var first: Tab; lateinit var second: Tab
            main {
                val ws = createWorkspace(app, "Metadata semantics", "📂")
                first = app.createTab(); first.title = "Foreground fixture"
                first.session = app.createNewSession(ws.id, first)
                second = Tab(title = "Background fixture", currentUrl = "https://background.invalid/")
                ws.tabs.add(second)
                toolbar(activity).cancelExpandedInput()
                activity.onTabsClick()
            }
            val search = compose.onNodeWithContentDescription("Search tabs in current workspace")
            search.performTextInput("Delayed title")
            compose.onNodeWithText("No matching tabs").assertExists()
            main { first.session!!.contentDelegate!!.onTitleChange(first.session!!, "Delayed title") }
            compose.onNode(hasText("Delayed title") and !hasSetTextAction()).assertExists()
            search.performTextClearance()
            compose.onNodeWithContentDescription("Actions for tab Delayed title").performScrollTo().performClick()
            compose.onNodeWithContentDescription("Move tab Delayed title").assertExists()
            compose.onNodeWithContentDescription("Duplicate tab Delayed title").assertExists()
            compose.onNodeWithContentDescription("Pin tab Delayed title").assertExists()
            compose.onNodeWithContentDescription("Move later tab Delayed title").assertExists()
            instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            compose.waitForIdle()
            if (compose.onNodeWithContentDescription("Move tab Delayed title").isDisplayed()) {
                instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
                compose.waitForIdle()
            }
            compose.onNodeWithContentDescription("Move tab Delayed title").assertDoesNotExist()
            compose.onNodeWithTag("overview-menu-button").performClick()
            compose.onNodeWithText("Select / Batch Move").performClick()
            val foreground = compose.onNode(hasClickAction() and hasContentDescription("Select tab Delayed title", substring = true))
            foreground.assertIsNotSelected()
            compose.onNodeWithTag("compact-tab-cards").performScrollToNode(hasText("Background fixture"))
            val background = compose.onNode(hasClickAction() and hasContentDescription("Select tab Background fixture", substring = true))
            background.performScrollTo().performClick()
            compose.onNode(hasClickAction() and hasContentDescription("Selected tab Background fixture", substring = true)).assertIsSelected()
            compose.onNodeWithTag("compact-tab-cards").performScrollToNode(hasText("Delayed title"))
            compose.onNode(hasClickAction() and hasContentDescription("Select tab Delayed title", substring = true)).assertIsNotSelected()
            main { assertEquals(first.id, app.activeTabOrNull()?.id) }
        } finally { main { activity.finish() } }
    }

    @Test fun productionSessionAttachmentResetsFreshScrollBaseline() {
        val activity = launch()
        try {
            val app = fixtureApp!!
            main {
                val ws = createWorkspace(app, "Scroll attachment", "📂")
                val first = app.createTab(); first.currentUrl = "https://scroll-fixture.invalid/first"; first.session = app.createNewSession(ws.id, first)
                val second = app.createTab(); second.currentUrl = "https://scroll-fixture.invalid/second"; second.session = app.createNewSession(ws.id, second)
                val attach = MainActivity::class.java.getDeclaredMethod("attachActiveSession").apply { isAccessible = true }
                attach.invoke(activity)
                toolbar(activity).cancelExpandedInput()
                val density = activity.resources.displayMetrics.density
                fun scroll(tab: Tab, y: Int) = tab.session!!.scrollDelegate!!.onScrollChanged(tab.session!!, 0, y)
                scroll(second, 0); scroll(second, (40 * density).toInt())
                assertFalse(toolbar(activity).controlsHidden())
                app.switchToTab(ws.tabs.indexOf(first)); attach.invoke(activity)
                scroll(first, 10000)
                assertFalse("restored initial position is baseline only", toolbar(activity).controlsHidden())
                scroll(first, 10000 + (47 * density).toInt())
                assertFalse(toolbar(activity).controlsHidden())
                scroll(first, 10000 + (49 * density).toInt())
                assertTrue(toolbar(activity).controlsHidden())
            }
        } finally { main { activity.finish() } }
    }

    @Test fun captureFailureRecoversFlightAndSuccessfulResultsRejectMovePurgeSessionAndUiReplacement() {
        fun phase(name: String) = instrumentation.sendStatus(2, Bundle().apply { putString("capturePhase", name) })
        phase("launch")
        val activity = launch()
        val app = fixtureApp!!
        val cache = com.flowlynx.browser.tabs.TabPreviewCache
        var delivery: ((android.graphics.Bitmap?) -> Unit)? = null
        var failure: ((Throwable) -> Unit)? = null
        var replacementActivity: MainActivity? = null
        val capture = MainActivity::class.java.getDeclaredMethod("capturePreviewForSession", org.mozilla.geckoview.GeckoSession::class.java).apply { isAccessible = true }
        val attach = MainActivity::class.java.getDeclaredMethod("attachActiveSession").apply { isAccessible = true }
        fun pixels() = android.graphics.Bitmap.createBitmap(32, 32, android.graphics.Bitmap.Config.ARGB_8888).also {
            it.eraseColor(android.graphics.Color.RED); it.setPixel(16, 16, android.graphics.Color.BLUE)
        }
        try {
            for (retirement in listOf("move", "purge", "session", "ui")) {
                phase("$retirement/create")
                lateinit var tab: Tab
                lateinit var ws: com.flowlynx.browser.workspaces.Workspace
                main {
                    ws = createWorkspace(app, "Retired capture $retirement", "📂")
                    tab = app.createTab(); tab.currentUrl = "https://capture-fixture.invalid/"
                    tab.session = app.createNewSession(ws.id, tab)
                    attach.invoke(activity)
                    toolbar(activity).cancelExpandedInput()
                    tab.session!!.loadUri("data:text/html,<title>Capture fixture $retirement</title><body>Fixture</body>")
                }
                compose.waitUntil(20000) { var loaded = false; main { loaded = tab.title == "Capture fixture $retirement" }; loaded }
                compose.waitUntil(10000) { cache.captureRequests.inFlightCount() == 0 }
                phase("$retirement/capture")
                main {
                    activity.previewCaptureResult = { success, error -> delivery = success; failure = error }
                    tab.session!!.progressDelegate!!.onPageStop(tab.session!!, true)
                    capture.invoke(activity, tab.session!!)
                    assertEquals(1, cache.captureRequests.inFlightCount())
                    assertNotNull("controlled capture must enter failure boundary", failure)
                    failure!!(IllegalStateException("Controlled failure"))
                    assertEquals("failure releases slot", 0, cache.captureRequests.inFlightCount())
                    capture.invoke(activity, tab.session!!)
                    delivery!!(pixels())
                    assertNotNull("retry after failure publishes", cache.get(tab.id))
                    cache.remove(tab.id)
                    capture.invoke(activity, tab.session!!)
                    assertEquals(1, cache.captureRequests.inFlightCount())
                }
                val held = requireNotNull(delivery)
                phase("$retirement/retire")
                when (retirement) {
                    "move" -> {
                        lateinit var dest: com.flowlynx.browser.workspaces.Workspace
                        main { dest = createWorkspace(app, "Capture move destination", "📂") }
                        val outcome = runBlocking { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                            tab.currentUrl = "https://capture-fixture.invalid/"
                            app.moveTabsToWorkspace(listOf(tab.id), dest.id)
                        } }
                        assertEquals(1, outcome.succeeded)
                    }
                    "purge" -> {
                        // Setup snapshots and Move storage must settle before the
                        // unchanged purge-observation window starts.
                        runBlocking { kotlinx.coroutines.withTimeout(30000) {
                            var preceding: kotlinx.coroutines.Job? = null
                            main { preceding = FlowlynxApp::class.java.getDeclaredField("pendingDismissStorageTail")
                                .apply { isAccessible = true }.get(app) as? kotlinx.coroutines.Job }
                            preceding?.join()
                            app.tabCoordinator.serialized { }
                        } }
                        val outcome = java.util.concurrent.atomic.AtomicReference<Boolean?>(null)
                        main { app.clearBrowsingData(setOf(com.flowlynx.browser.storage.BrowsingDataPurge.Category.HISTORY),
                            com.flowlynx.browser.storage.BrowsingDataPurge.Scope.ACTIVE_WORKSPACE) { outcome.set(it) } }
                        compose.waitUntil(20000) { outcome.get() != null }
                        // Assert on the test thread: production guards completion
                        // callbacks, so an assertion inside one can be swallowed.
                        assertTrue("Purge must succeed (${app.lastBrowsingDataPurgeError})", outcome.get() == true)
                    }
                    "session" -> main {
                        val old = tab.session!!
                        tab.session = app.createNewSession(ws.id, tab)
                        attach.invoke(activity)
                        old.close()
                    }
                    "ui" -> {
                        main { activity.recreate() }
                        compose.waitUntil(10000) { var replaced = false; main { replaced = app.uiCallbacks is MainActivity && app.uiCallbacks !== activity }; replaced }
                        main { replacementActivity = app.uiCallbacks as MainActivity }
                    }
                }
                phase("$retirement/reject")
                main {
                        val stale = pixels()
                        held(stale)
                        assertTrue("native result released after $retirement", stale.isRecycled)
                        assertEquals(0, cache.captureRequests.inFlightCount())
                        assertNull("retired success rejected after $retirement", cache.get(tab.id))
                }
                main { activity.previewCaptureResult = null }
            }
        } finally { phase("finish"); main {
            // Even a failed fixture must settle its controlled native result;
            // invalidation alone intentionally keeps the global flight charged.
            delivery?.invoke(null)
            activity.previewCaptureResult = null
            replacementActivity?.finish(); activity.finish()
        } }
    }

    @android.annotation.SuppressLint("RestrictedApi")
    private fun installFold(vertical: Boolean) {
        androidx.window.layout.WindowInfoTracker.overrideDecorator(object : androidx.window.layout.WindowInfoTrackerDecorator {
            override fun decorate(tracker: androidx.window.layout.WindowInfoTracker) = object : androidx.window.layout.WindowInfoTracker {
                override fun windowLayoutInfo(activity: android.app.Activity): kotlinx.coroutines.flow.Flow<androidx.window.layout.WindowLayoutInfo> {
                    val window = activity.windowManager.currentWindowMetrics.bounds
                    val d = activity.resources.displayMetrics.density
                    val rect = if (vertical) android.graphics.Rect((100*d).toInt(), 0, (120*d).toInt(), window.height())
                        else android.graphics.Rect(0, window.height()-(300*d).toInt(), window.width(), window.height()-(110*d).toInt())
                    val fold = object : androidx.window.layout.FoldingFeature {
                        override val bounds = rect
                        override val isSeparating = true
                        override val occlusionType = androidx.window.layout.FoldingFeature.OcclusionType.FULL
                        override val orientation = if (vertical) androidx.window.layout.FoldingFeature.Orientation.VERTICAL else androidx.window.layout.FoldingFeature.Orientation.HORIZONTAL
                        override val state = androidx.window.layout.FoldingFeature.State.HALF_OPENED
                    }
                    return kotlinx.coroutines.flow.flowOf(androidx.window.layout.WindowLayoutInfo(listOf(fold)))
                }
            }
        })
    }

    @android.annotation.SuppressLint("RestrictedApi")
    @Test fun completeChromeGroupAvoidsShortBottomFoldAndNarrowVerticalPaneWithIme() {
        for (vertical in listOf(false, true)) {
            installFold(vertical)
            var activity: MainActivity? = null
            try {
                activity = launch()
                val host = activity
                main {
                    val ws = createWorkspace(fixtureApp!!, "Fold controls", "📂")
                    val tab = fixtureApp!!.createTab()
                    tab.session = fixtureApp!!.createNewSession(ws.id, tab)
                    MainActivity::class.java.getDeclaredMethod("attachActiveSession").apply { isAccessible = true }.invoke(host)
                    toolbar(host).cancelExpandedInput()
                    toolbar(host).configureLayout(host.resources.configuration.screenWidthDp >= 600, false)
                }
                compose.waitForIdle()
                for (tag in listOf(ChromeTestTags.BTN_SECURITY, ChromeTestTags.URL_PILL, ChromeTestTags.BTN_TABS, ChromeTestTags.BTN_MENU)) {
                    val node = compose.onNodeWithTag(tag).assertIsDisplayed()
                    val rect = node.fetchSemanticsNode().boundsInWindow
                    val d = host.resources.displayMetrics.density
                    val bounds = host.windowManager.currentWindowMetrics.bounds
                    if (tag != ChromeTestTags.BTN_SECURITY) {
                        assertTrue("target width >= 48dp for $tag", rect.width >= (48 * d) - 1f)
                        assertTrue("target height >= 48dp for $tag", rect.height >= (48 * d) - 1f)
                    }
                    if (vertical) assertTrue(rect.right <= 100 * d + 1f || rect.left >= 120 * d - 1f)
                    else {
                        val above = rect.bottom <= bounds.height() - 300 * d + 1f
                        val below = rect.top >= bounds.height() - 110 * d - 1f
                        assertTrue("every control stays clear of the hinge", above || below)
                        // A compact horizontal group can fit the 110dp lower pane.
                        // The complete wide rail cannot and must use the upper pane.
                        if (host.resources.configuration.screenWidthDp >= 600)
                            assertTrue("complete wide group uses the usable upper pane", above)
                    }
                }
                main { toolbar(host).focusUrlInput() }
                compose.waitUntil(10000) { var visible = false; main { visible = androidx.core.view.ViewCompat.getRootWindowInsets(host.window.decorView)?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime()) == true }; visible }
                // IME visibility can arrive a frame before its final inset/layout.
                // Wait for the same geometry contract asserted below, not only the flag.
                compose.waitUntil(10000) {
                    val nodes = compose.onAllNodesWithTag(ChromeTestTags.URL_INPUT).fetchSemanticsNodes()
                    if (nodes.isEmpty()) return@waitUntil false
                    val rect = nodes.first().boundsInWindow
                    var ready = false
                    main {
                        val ime = androidx.core.view.ViewCompat.getRootWindowInsets(host.window.decorView)
                            ?.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime())?.bottom ?: 0
                        ready = ime > 0 && rect.bottom <= host.windowManager.currentWindowMetrics.bounds.height() - ime + 1f
                    }
                    ready
                }
                val editorRect = compose.onNodeWithTag(ChromeTestTags.URL_INPUT).assertIsDisplayed().fetchSemanticsNode().boundsInWindow
                main {
                    val ime = androidx.core.view.ViewCompat.getRootWindowInsets(host.window.decorView)!!.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime()).bottom
                    val minimum = (48 * host.resources.displayMetrics.density) - 1f
                    assertTrue("editor has a full touch target", editorRect.width >= minimum && editorRect.height >= minimum)
                    assertTrue(editorRect.bottom <= host.windowManager.currentWindowMetrics.bounds.height() - ime + 1f)
                }
            } finally { activity?.let { main { it.finish() } }; androidx.window.layout.WindowInfoTracker.reset() }
        }
    }

    @Test fun recoveryActionsAreTouchableAlongsideFloatingChrome() {
        val activity = launch()
        try {
            main {
                createWorkspace(fixtureApp!!, "Recovery controls", "📂")
                val tab = fixtureApp!!.createTab()
                tab.currentUrl = "https://recovery-fixture.invalid/"
                tab.isOffline = true; tab.hasCachedCopy = true
                toolbar(activity).cancelExpandedInput()
                activity.onErrorSurfaceChanged()
            }
            compose.waitForIdle()
            val clicks = mutableListOf<Int>()
            for (id in listOf(R.id.btn_recovery_retry, R.id.btn_recovery_cached, R.id.btn_recovery_close)) {
                main { activity.findViewById<View>(id).setOnClickListener { clicks.add(id) } }
                // Physical Espresso injection must reach the actual target above chrome.
                androidx.test.espresso.Espresso.onView(androidx.test.espresso.matcher.ViewMatchers.withId(id))
                    .perform(androidx.test.espresso.action.ViewActions.scrollTo(), androidx.test.espresso.action.ViewActions.click())
                main { assertTrue(clicks.contains(id)) }
            }
        } finally { main { activity.finish() } }
    }

    @Test fun newlineRichWorkspaceNameSharesScrollRangeWithOverviewAndDrawerActions() {
        val activity = launch()
        try {
            val name = (1..20).joinToString("\n") { "W" }
            main { createWorkspace(fixtureApp!!, name, "📂"); activity.onTabsClick() }
            val title = compose.onNodeWithText(name)
            title.performScrollTo()
            val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            title.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(layouts) }
            assertEquals(20, layouts.single().lineCount)
            assertFalse(layouts.single().hasVisualOverflow)
            compose.onNodeWithText("Create workspace").assertIsDisplayed()
            compose.onNodeWithContentDescription("Search tabs in current workspace").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("New tab").performScrollTo().assertIsDisplayed()
            main { activity.onMenuClick() }
            val drawerName = compose.onNodeWithText(name, substring = true)
            drawerName.performScrollTo()
            val drawerLayouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            drawerName.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(drawerLayouts) }
            assertTrue(drawerLayouts.single().lineCount >= 20)
            compose.onNodeWithText("Settings", substring = false).performScrollTo().performClick()
            main { assertNotNull(activity.supportFragmentManager.findFragmentByTag("BrowserSurfaceSheet")) }
        } finally { main { activity.finish() } }
    }

    @Test fun drawerExposesDisabledNavigationAndHistoryReturnsFocusToMenu() {
        val activity = launch()
        try {
            main {
                createWorkspace(fixtureApp!!, "Drawer focus fixture", "📂")
                fixtureApp!!.createTab()
                toolbar(activity).cancelExpandedInput()
                activity.onMenuClick()
            }
            compose.onNodeWithTag("page-quick-reload").assertIsNotEnabled()
            compose.onNodeWithTag("page-quick-copy_url").assertIsNotEnabled()
            compose.onAllNodesWithText("History", substring = false).onFirst().performScrollTo().performClick()
            compose.waitForIdle()
            main { assertNotNull(activity.supportFragmentManager.findFragmentByTag("HistorySheet")) }
            instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            compose.waitUntil(5000) {
                val nodes = compose.onAllNodesWithTag(ChromeTestTags.BTN_MENU).fetchSemanticsNodes()
                nodes.any { it.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.Focused) { false } }
            }
        } finally { main { activity.finish() } }
    }

    @android.annotation.SuppressLint("RestrictedApi")
    @Test fun shortPaneOverviewKeepsFullNameSearchAndActionsReachableWithVisibleIme() {
        val tracker = androidx.window.layout.WindowInfoTracker
        tracker.overrideDecorator(object : androidx.window.layout.WindowInfoTrackerDecorator {
            override fun decorate(tracker: androidx.window.layout.WindowInfoTracker) = object : androidx.window.layout.WindowInfoTracker {
                override fun windowLayoutInfo(activity: android.app.Activity): kotlinx.coroutines.flow.Flow<androidx.window.layout.WindowLayoutInfo> {
                    val window = activity.windowManager.currentWindowMetrics.bounds
                    val top = window.height() - (240 * activity.resources.displayMetrics.density).toInt()
                    val fold = object : androidx.window.layout.FoldingFeature {
                        override val bounds = android.graphics.Rect(0, top, window.width(), top + 24)
                        override val isSeparating = true
                        override val occlusionType = androidx.window.layout.FoldingFeature.OcclusionType.FULL
                        override val orientation = androidx.window.layout.FoldingFeature.Orientation.HORIZONTAL
                        override val state = androidx.window.layout.FoldingFeature.State.HALF_OPENED
                    }
                    return kotlinx.coroutines.flow.flowOf(androidx.window.layout.WindowLayoutInfo(listOf(fold)))
                }
            }
        })
        var activity: MainActivity? = null
        try {
            activity = launch()
            val host = activity
            val name = "Full wrapping workspace name for short fold panes"
            main { createWorkspace(fixtureApp!!, name, "📂"); host.onTabsClick() }
            val title = compose.onNodeWithText(name)
            title.performScrollTo().assertIsDisplayed()
            val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            title.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(layouts) }
            assertFalse("full name remains readable", layouts.single().hasVisualOverflow)
            val search = compose.onNodeWithContentDescription("Search tabs in current workspace")
            search.performScrollTo().assertIsDisplayed().performClick().performTextInput("fixture")
            compose.waitUntil(10000) {
                var visible = false
                main {
                    val sheet = host.supportFragmentManager.findFragmentByTag("TabsSheet") as com.flowlynx.browser.tabs.TabsSheet
                    visible = androidx.core.view.ViewCompat.getRootWindowInsets(sheet.requireDialog().window!!.decorView)
                        ?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime()) == true
                }
                visible
            }
            search.performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("New tab").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("Create workspace").assertIsDisplayed()
        } finally { activity?.let { main { it.finish() } }; tracker.reset() }
    }

    @Test fun bottomEditorClearsVisibleImeAndStaysBottomAnchored() {
        val activity = launch()
        try {
            main { toolbar(activity).focusUrlInput() }
            compose.waitUntil(10000) {
                var visible = false
                main { visible = androidx.core.view.ViewCompat.getRootWindowInsets(activity.window.decorView)
                    ?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime()) == true }
                visible
            }
            compose.waitForIdle()
            val editorRect = compose.onNodeWithTag(ChromeTestTags.URL_INPUT).assertIsDisplayed().fetchSemanticsNode().boundsInWindow
            main {
                val insets = androidx.core.view.ViewCompat.getRootWindowInsets(activity.window.decorView)!!
                val ime = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime()).bottom
                assertTrue("a real IME must be visible", ime > 0)
                val windowBottom = activity.windowManager.currentWindowMetrics.bounds.height()
                val keyboardTop = windowBottom - ime
                assertTrue("editor clears visible IME", editorRect.bottom <= keyboardTop + 1f)
                if (activity.resources.configuration.screenWidthDp < 600) {
                    assertTrue("phone editor stays at bottom safe edge", keyboardTop - editorRect.bottom < 64 * activity.resources.displayMetrics.density)
                }
            }
        } finally { main { activity.finish() } }
    }

    @Test fun namedWorkspaceSwitchPreservesTargetAndEmptyWorkspace() {
        val activity = launch()
        try {
            val app = activity.application as FlowlynxApp
            lateinit var targetId: UUID; lateinit var emptyId: UUID; lateinit var activeId: UUID
            val suffix = UUID.randomUUID().toString().take(6)
            val name = "A long named navigation workspace $suffix"
            val emptyName = "Empty workspace $suffix"
            main {
                val target = createWorkspace(app, name, "💼")
                targetId = target.id
                target.tabs.add(Tab(title = "First page")); target.tabs.add(Tab(title = "Second page"))
                target.activeTabIndex = 1; activeId = target.tabs[1].id
                val empty = createWorkspace(app, emptyName, "📂"); emptyId = empty.id
                assertEquals(0, empty.visibleCount())
                app.switchToWorkspace(app.workspaces.indexOfFirst { it.id == targetId })
                activity.onTabsClick()
            }
            compose.onNodeWithText(name).assertIsDisplayed()
            compose.onNodeWithText("All workspaces").performClick()
            main { activity.onBackPressedDispatcher.onBackPressed() }
            compose.onNodeWithText("All workspaces").assertIsDisplayed().performClick()
            compose.onNodeWithTag("named-workspace-list").performScrollToNode(hasContentDescription(workspaceCount(emptyName, 0)))
            compose.onAllNodesWithContentDescription(workspaceCount(emptyName, 0)).onLast().performClick()
            compose.waitForIdle()
            main {
                assertEquals(emptyId, app.activeWorkspace().id); assertEquals(0, app.activeWorkspace().visibleCount()); assertNull(app.activeTabOrNull())
                assertEquals(1, activity.supportFragmentManager.fragments.count { it is com.flowlynx.browser.tabs.TabsSheet })
            }
            compose.onNodeWithText("No tabs in this workspace").assertIsDisplayed()
            compose.onNodeWithText("All workspaces").performClick()
            compose.onNodeWithTag("named-workspace-list").performScrollToNode(hasContentDescription(workspaceCount(name, 2)))
            compose.onAllNodesWithContentDescription(workspaceCount(name, 2)).onLast().performClick()
            compose.waitForIdle()
            main { assertEquals(targetId, app.activeWorkspace().id); assertEquals(activeId, app.activeTabOrNull()?.id) }
            compose.onNodeWithContentDescription("Search tabs in current workspace").performTextInput("First")
            compose.onNodeWithText("First page").assertExists()
            compose.onNodeWithText("Second page").assertDoesNotExist()
            val closeNode = compose.onNodeWithContentDescription("Close tab First page")
            val content = compose.onNodeWithTag("overview-content")
            val distance = closeNode.fetchSemanticsNode().positionInRoot.y - content.fetchSemanticsNode().positionInRoot.y
            content.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.ScrollBy) { it(0f, distance) }
            closeNode.performScrollTo().assertIsDisplayed().performClick()
            main { assertEquals(1, app.activeWorkspace().visibleCount()) }
            compose.waitUntil(2000) {
                var visible = false
                main {
                    val sheet = activity.supportFragmentManager.findFragmentByTag("TabsSheet") as com.flowlynx.browser.tabs.TabsSheet
                    visible = sheet.requireDialog().findViewById<View>(com.google.android.material.R.id.snackbar_action)?.isShown == true
                }
                visible
            }
            main {
                val sheet = activity.supportFragmentManager.findFragmentByTag("TabsSheet") as com.flowlynx.browser.tabs.TabsSheet
                sheet.requireDialog().findViewById<View>(com.google.android.material.R.id.snackbar_action).performClick()
                assertEquals(2, app.activeWorkspace().visibleCount())
                assertEquals(activeId, app.activeTabOrNull()?.id)
            }
            compose.onNodeWithText("First page").assertExists()
        } finally { main { activity.finish() } }
    }

    @Test fun sharedPinSelectionOpensOriginalOwnerAndDismissesOverview() {
        val activity = launch()
        try {
            val app = activity.application as FlowlynxApp
            val ownerName = "Pin owner ${UUID.randomUUID().toString().take(6)}"
            lateinit var ownerId: UUID; lateinit var tabId: UUID
            main {
                ownerId = createWorkspace(app, ownerName, "📌").id
                tabId = app.createTab().id
                assertTrue(app.pinTab(tabId))
                createWorkspace(app, "Pin destination", "📂")
                activity.onTabsClick()
            }
            val label = "New Tab · $ownerName"
            compose.onNodeWithTag("shared-pins").performScrollToNode(hasText(label))
            val shared = compose.onNodeWithText(label)
            val content = compose.onNodeWithTag("overview-content")
            val distance = shared.fetchSemanticsNode().positionInRoot.y - content.fetchSemanticsNode().positionInRoot.y
            content.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.ScrollBy) { it(0f, distance) }
            shared.assertIsDisplayed().performClick()
            compose.waitForIdle()
            main {
                assertEquals(ownerId, app.activeWorkspace().id)
                assertEquals(tabId, app.activeTabOrNull()?.id)
                assertFalse(activity.supportFragmentManager.fragments.any { it is com.flowlynx.browser.tabs.TabsSheet })
            }
        } finally { main { activity.finish() } }
    }

    @Test fun compositorPreviewsAreDistinctBoundedAndCannotReturnAfterClose() {
        val activity = launch()
        try {
            val app = activity.application as FlowlynxApp
            val capture = MainActivity::class.java.getDeclaredMethod("capturePreviewForSession", org.mozilla.geckoview.GeckoSession::class.java).apply { isAccessible = true }
            val attach = MainActivity::class.java.getDeclaredMethod("attachActiveSession").apply { isAccessible = true }
            fun renderedPreview(first: String, second: String): Pair<UUID, Int> {
                lateinit var id: UUID
                main {
                    val ws = createWorkspace(app, "Pixel fixture", "🌐")
                    val tab = app.createTab(); id = tab.id
                    tab.session = app.createNewSession(ws.id, tab)
                    attach.invoke(activity)
                    val html = "<html><body style='margin:0'><div style='height:50vh;background:$first'></div><div style='height:150vh;background:$second'></div></body></html>"
                    tab.session!!.loadUri("data:text/html," + android.net.Uri.encode(html))
                    toolbar(activity).cancelExpandedInput()
                }
                var firstPixel = 0
                var nextCapture = 0L
                compose.waitUntil(20000) {
                    var ready = false
                    main {
                        val bitmap = com.flowlynx.browser.tabs.TabPreviewCache.get(id)
                        if (bitmap != null) {
                            val top = bitmap.getPixel(bitmap.width / 2, bitmap.height / 4)
                            val bottom = bitmap.getPixel(bitmap.width / 2, bitmap.height * 3 / 4)
                            ready = top == android.graphics.Color.parseColor(first) && bottom == android.graphics.Color.parseColor(second)
                            if (ready) {
                                assertTrue(maxOf(bitmap.width, bitmap.height) <= com.flowlynx.browser.tabs.TabPreviewCache.PREVIEW_MAX_DIM_PX)
                                assertTrue(com.flowlynx.browser.tabs.TabPreviewCache.snapshotBytes() <= 12 * 1024 * 1024)
                                firstPixel = top
                            }
                        }
                        if (!ready && android.os.SystemClock.uptimeMillis() >= nextCapture) {
                            capture.invoke(activity, app.activeTabOrNull()!!.session!!)
                            nextCapture = android.os.SystemClock.uptimeMillis() + 500
                        }
                    }
                    ready
                }
                return id to firstPixel
            }
            val first = renderedPreview("#ff0000", "#0000ff")
            main {
                val page = activity.findViewById<View>(R.id.my_geckoview)
                val origin = IntArray(2); page.getLocationOnScreen(origin)
                val down = android.os.SystemClock.uptimeMillis()
                val x = origin[0] + page.width / 2f
                val start = origin[1] + page.height * .7f
                for (step in 0..10) {
                    val action = when (step) { 0 -> android.view.MotionEvent.ACTION_DOWN; 10 -> android.view.MotionEvent.ACTION_UP; else -> android.view.MotionEvent.ACTION_MOVE }
                    val event = android.view.MotionEvent.obtain(down, down + step * 20, action, x, start - step * 60, 0)
                    event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
                    activity.dispatchTouchEvent(event); event.recycle()
                }
            }
            compose.waitUntil(5000) {
                var hidden = false
                main { hidden = toolbar(activity).controlsHidden() }
                hidden
            }
            val second = renderedPreview("#00ff00", "#ffff00")
            assertNotEquals(first.second, second.second)
            main {
                val tab = app.activeTabOrNull()!!
                capture.invoke(activity, tab.session!!)
                app.closeTab(app.activeWorkspace().activeTabIndex)
                app.undoPendingDismissals()
                assertNull(com.flowlynx.browser.tabs.TabPreviewCache.get(second.first))
            }
            compose.waitForIdle()
            main { assertNull(com.flowlynx.browser.tabs.TabPreviewCache.get(second.first)) }
        } finally { main { activity.finish() } }
    }

    @android.annotation.SuppressLint("RestrictedApi")
    @Test fun horizontalFoldKeepsEditorAndHandleInSafePane() {
        val tracker = androidx.window.layout.WindowInfoTracker
        tracker.overrideDecorator(object : androidx.window.layout.WindowInfoTrackerDecorator {
            override fun decorate(tracker: androidx.window.layout.WindowInfoTracker): androidx.window.layout.WindowInfoTracker =
                object : androidx.window.layout.WindowInfoTracker {
                    override fun windowLayoutInfo(activity: android.app.Activity): kotlinx.coroutines.flow.Flow<androidx.window.layout.WindowLayoutInfo> {
                        val bounds = activity.windowManager.currentWindowMetrics.bounds
                        val fold = object : androidx.window.layout.FoldingFeature {
                            override val bounds = android.graphics.Rect(0, bounds.height() / 2, bounds.width(), bounds.height() / 2 + 24)
                            override val isSeparating = true
                            override val occlusionType = androidx.window.layout.FoldingFeature.OcclusionType.FULL
                            override val orientation = androidx.window.layout.FoldingFeature.Orientation.HORIZONTAL
                            override val state = androidx.window.layout.FoldingFeature.State.HALF_OPENED
                        }
                        return kotlinx.coroutines.flow.flowOf(androidx.window.layout.WindowLayoutInfo(listOf(fold)))
                    }
                }
        })
        var activity: MainActivity? = null
        try {
            activity = launch()
            val host = activity
            main { liveChromeFixture(host); toolbar(host).focusUrlInput() }
            compose.waitForIdle()
            val editorBounds = compose.onNodeWithTag(ChromeTestTags.URL_INPUT).assertIsDisplayed().fetchSemanticsNode().boundsInWindow
            main {
                val hingeTop = host.windowManager.currentWindowMetrics.bounds.height() / 2
                assertTrue("Editor must avoid the fold in a usable pane", editorBounds.bottom <= hingeTop + 1f || editorBounds.top >= hingeTop + 24 - 1f)
                toolbar(host).cancelExpandedInput()
                toolbar(host).onPageScroll(0)
                toolbar(host).onPageScroll((48 * host.resources.displayMetrics.density).toInt())
            }
            val handle = compose.onNodeWithContentDescription("Show browser controls").assertIsDisplayed().fetchSemanticsNode().boundsInWindow
            main {
                val hingeTop = host.windowManager.currentWindowMetrics.bounds.height() / 2
                assertTrue("Handle must avoid the hinge", handle.bottom <= hingeTop || handle.top >= hingeTop + 24)
            }
        } finally {
            activity?.let { main { it.finish() } }
            tracker.reset()
        }
    }

    @Test fun cancelledPendingEditorCannotFocusOrShowImeOverMenu() {
        val activity = launch()
        try {
            main { liveChromeFixture(activity); toolbar(activity).cancelExpandedInput() }
            compose.waitUntil(5000) { var ready = false; main { ready = activity.hasWindowFocus() }; ready }
            main {
                val bar = toolbar(activity)
                fun pending() = ToolbarFragment::class.java.getDeclaredField("pendingEditorFocus").apply { isAccessible = true }.get(bar) as Runnable
                bar.focusUrlInput()
                val collapsed = pending()
                bar.cancelExpandedInput()
                collapsed.run()
                assertFalse(bar.isUrlExpanded())
                assertFalse(bar.isEditorFocused())
                bar.focusUrlInput()
                val retired = pending()
                activity.onMenuClick()
                retired.run()
                bar.focusUrlInput() // A live modal also rejects a later focus request.
                assertFalse(bar.isUrlExpanded())
            }
            compose.waitUntil(5000) {
                var ready = false
                main {
                    val decor = (activity.supportFragmentManager.findFragmentByTag("BrowserSurfaceSheet") as? androidx.fragment.app.DialogFragment)?.dialog?.window?.decorView
                    val ime = androidx.core.view.ViewCompat.getRootWindowInsets(activity.window.decorView)?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime()) == true
                    ready = decor?.hasWindowFocus() == true && !ime && !toolbar(activity).isUrlExpanded()
                }
                ready
            }
            compose.onNodeWithText("Quick actions").assertIsDisplayed()
            main { assertFalse(toolbar(activity).isEditorFocused()) }
        } finally { main { activity.finish() } }
    }

    @Test fun privateGroupedMenuAndSettingsRetireBeforeRecreationAndRejectRetainedActions() {
        val scenario = androidx.test.core.app.ActivityScenario.launch(MainActivity::class.java)
        try {
            var app: FlowlynxApp? = null
            var host: MainActivity? = null
            scenario.onActivity { app = it.application as FlowlynxApp; host = it }
            compose.waitUntil(30000) { app!!.isStartupReady }
            rememberFixture(host!!)
            lateinit var workspaceId: UUID
            scenario.onActivity {
                workspaceId = createPrivateWorkspace(app!!, "Private grouped surface", "🔒").id
                it.onMenuClick()
            }
            compose.waitUntil(5000) {
                var ready = false
                scenario.onActivity { ready = (it.supportFragmentManager.findFragmentByTag("BrowserSurfaceSheet") as? androidx.fragment.app.DialogFragment)
                    ?.dialog?.window?.decorView?.let { decor -> decor.hasWindowFocus() && !decor.isLayoutRequested } == true }
                ready
            }
            compose.onNodeWithText("Settings", substring = false).performClick()
            compose.waitUntil(5000) { compose.onAllNodesWithTag("settings-panel").fetchSemanticsNodes().isNotEmpty() }
            compose.waitUntil(5000) {
                var ready = false
                scenario.onActivity { ready = (it.supportFragmentManager.findFragmentByTag("BrowserSurfaceSheet") as? androidx.fragment.app.DialogFragment)
                    ?.dialog?.window?.decorView?.let { decor -> decor.hasWindowFocus() && !decor.isLayoutRequested } == true }
                ready
            }
            val retained = compose.onNodeWithTag("settings-hub-controls").performScrollTo().fetchSemanticsNode()
                .config[androidx.compose.ui.semantics.SemanticsActions.OnClick].action!!
            scenario.onActivity {
                val sheet = it.supportFragmentManager.findFragmentByTag("BrowserSurfaceSheet") as androidx.fragment.app.DialogFragment
                val sheetWin = sheet.requireDialog().window!!
                assertTrue(sheetWin.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
                val sheetBars = androidx.core.view.WindowCompat.getInsetsController(sheetWin, sheetWin.decorView)
                assertFalse(sheetBars.isAppearanceLightStatusBars)
                assertFalse(sheetBars.isAppearanceLightNavigationBars)
                val activityBars = androidx.core.view.WindowCompat.getInsetsController(it.window, it.window.decorView)
                assertFalse(activityBars.isAppearanceLightStatusBars)
                assertFalse(activityBars.isAppearanceLightNavigationBars)
            }
            scenario.recreate()
            scenario.onActivity {
                assertEquals(workspaceId, app!!.activeWorkspace().id)
                assertFalse(it.supportFragmentManager.fragments.any { fragment -> fragment is com.flowlynx.browser.menu.BrowserSurfaceSheet })
                val windows = android.view.inspector.WindowInspector.getGlobalWindowViews().size
                assertTrue(retained())
                assertEquals("retired callback cannot open a dialog", windows, android.view.inspector.WindowInspector.getGlobalWindowViews().size)
                it.onMenuClick()
            }
            compose.onNodeWithText("Quick actions").assertExists()
            scenario.onActivity {
                val saved = Bundle()
                MainActivity::class.java.getDeclaredMethod("onSaveInstanceState", Bundle::class.java).apply { isAccessible = true }.invoke(it, saved)
                assertTrue("private menu leaves no payload", saved.isEmpty)
                assertFalse(it.supportFragmentManager.fragments.any { fragment -> fragment is com.flowlynx.browser.menu.BrowserSurfaceSheet })
            }
        } finally { scenario.close() }
    }

    @Test fun recreationDropsOverviewPayloadAndKeepsSelection() {
        val scenario = androidx.test.core.app.ActivityScenario.launch(MainActivity::class.java)
        try {
            var app: FlowlynxApp? = null
            scenario.onActivity { app = it.application as FlowlynxApp }
            compose.waitUntil(30000) { app!!.isStartupReady }
            var host: MainActivity? = null
            scenario.onActivity { host = it }
            rememberFixture(host!!)
            var workspaceId: UUID? = null; var tabId: UUID? = null
            scenario.onActivity {
                val ws = createWorkspace(app!!, "Recreation navigation", "🔄")
                app!!.createTab(); workspaceId = ws.id; tabId = app!!.activeTabOrNull()!!.id
                it.onTabsClick()
            }
            compose.onNodeWithText("All workspaces").performClick()
            scenario.recreate()
            scenario.onActivity {
                assertEquals(workspaceId, app!!.activeWorkspace().id)
                assertEquals(tabId, app!!.activeTabOrNull()?.id)
                assertFalse(it.supportFragmentManager.fragments.any { fragment -> fragment is com.flowlynx.browser.tabs.TabsSheet })
            }
        } finally { scenario.close() }
    }

    @Test fun ctrlKOpensSearchClosedHandlesOpenDialogMetaRepeatAndModalGuard() {
        val activity = launch()
        try {
            val app = fixtureApp!!
            main {
                val ws = createWorkspace(app, "CtrlK fixture", "📂")
                ws.tabs.add(Tab(title = "CtrlK target", currentUrl = "https://ctrlk.invalid/"))
                toolbar(activity).cancelExpandedInput()
            }
            fun keyEvent(action: Int, meta: Int, repeat: Int = 0) = android.view.KeyEvent(
                android.os.SystemClock.uptimeMillis(),
                android.os.SystemClock.uptimeMillis(),
                action,
                android.view.KeyEvent.KEYCODE_K,
                repeat,
                meta,
            )
            fun dispatchFromActivity(meta: Int, repeat: Int = 0): Boolean {
                var handled = false
                main {
                    handled = activity.dispatchKeyEvent(keyEvent(android.view.KeyEvent.ACTION_DOWN, meta, repeat))
                    activity.dispatchKeyEvent(keyEvent(android.view.KeyEvent.ACTION_UP, meta, 0))
                }
                return handled
            }
            fun dispatchFromDialog(meta: Int, repeat: Int = 0): Boolean {
                var handled = false
                main {
                    val sheet = activity.supportFragmentManager.findFragmentByTag("TabsSheet")
                        as com.flowlynx.browser.tabs.TabsSheet
                    val dialog = sheet.requireDialog()
                    handled = dialog.dispatchKeyEvent(keyEvent(android.view.KeyEvent.ACTION_DOWN, meta, repeat))
                    dialog.dispatchKeyEvent(keyEvent(android.view.KeyEvent.ACTION_UP, meta, 0))
                }
                return handled
            }
            val ctrl = android.view.KeyEvent.META_CTRL_ON or android.view.KeyEvent.META_CTRL_LEFT_ON
            val metaOnly = android.view.KeyEvent.META_META_ON or android.view.KeyEvent.META_META_LEFT_ON

            // Overview closed: Ctrl+K opens the overview and focuses Tab Search.
            assertTrue(dispatchFromActivity(ctrl))
            compose.waitUntil(10000) {
                activity.supportFragmentManager.findFragmentByTag("TabsSheet") != null &&
                    compose.onAllNodesWithTag("cross-workspace-search").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag("cross-workspace-search").assertIsDisplayed().assertIsFocused()
            compose.onNodeWithTag("cross-workspace-search").performTextInput("CtrlK target")
            compose.onNodeWithContentDescription("Open tab CtrlK target in CtrlK fixture").assertExists()

            // Close Tab Search but keep the overview sheet open, then dispatch
            // the chord through the real dialog window.
            compose.onNodeWithContentDescription("Close tab search").performClick()
            compose.waitUntil(5000) {
                compose.onAllNodesWithTag("cross-workspace-search").fetchSemanticsNodes().isEmpty()
            }
            main { assertNotNull(activity.supportFragmentManager.findFragmentByTag("TabsSheet")) }
            assertTrue(dispatchFromDialog(ctrl))
            compose.waitUntil(5000) {
                compose.onAllNodesWithTag("cross-workspace-search").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag("cross-workspace-search").assertIsFocused()

            // Already-open search preserves the typed query and refocuses.
            compose.onNodeWithTag("cross-workspace-search").performTextInput("CtrlK target")
            assertTrue(dispatchFromDialog(ctrl))
            compose.waitForIdle()
            compose.onNodeWithTag("cross-workspace-search").assertIsFocused().assertTextContains("CtrlK target")

            instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            compose.waitUntil(5000) {
                compose.onAllNodesWithTag("cross-workspace-search").fetchSemanticsNodes().isEmpty()
            }
            instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            compose.waitUntil(5000) {
                activity.supportFragmentManager.findFragmentByTag("TabsSheet") == null
            }

            // Repeat key-down is not handled and does not open/re-run search.
            assertFalse(dispatchFromActivity(ctrl, repeat = 1))
            compose.waitForIdle()
            main { assertNull(activity.supportFragmentManager.findFragmentByTag("TabsSheet")) }

            // Meta-only modifier is accepted.
            assertTrue(dispatchFromActivity(metaOnly))
            compose.waitUntil(10000) {
                activity.supportFragmentManager.findFragmentByTag("TabsSheet") != null &&
                    compose.onAllNodesWithTag("cross-workspace-search").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag("cross-workspace-search").assertIsFocused()
            instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            compose.waitUntil(5000) {
                compose.onAllNodesWithTag("cross-workspace-search").fetchSemanticsNodes().isEmpty()
            }
            instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            compose.waitUntil(5000) {
                activity.supportFragmentManager.findFragmentByTag("TabsSheet") == null
            }

            // Modal guard: Ctrl+K is ignored while another modal sheet is open.
            main { toolbar(activity).cancelExpandedInput(); activity.onWorkspaceClick() }
            compose.waitUntil(5000) {
                activity.supportFragmentManager.findFragmentByTag("WorkspacesSheet") != null
            }
            assertFalse(dispatchFromActivity(ctrl))
            compose.waitForIdle()
            main {
                assertNotNull(activity.supportFragmentManager.findFragmentByTag("WorkspacesSheet"))
                assertNull(activity.supportFragmentManager.findFragmentByTag("TabsSheet"))
                (activity.supportFragmentManager.findFragmentByTag("WorkspacesSheet") as? androidx.fragment.app.DialogFragment)?.dismissNow()
            }
            compose.waitForIdle()
        } finally { main { activity.finish() } }
    }

    @Test fun privateNamedRowsAreSecureAndTransientSheetsAreAbsentFromSavedState() {
        val activity = launch()
        try {
            val app = activity.application as FlowlynxApp
            main {
                createPrivateWorkspace(app, "Private navigation", "🔒")
                activity.onTabsClick()
            }
            compose.onNodeWithText("Private navigation").assertIsDisplayed()
            compose.onNodeWithTag("private-mode-badge").assertIsDisplayed()
            main {
                val sheet = activity.supportFragmentManager.findFragmentByTag("TabsSheet") as com.flowlynx.browser.tabs.TabsSheet
                val sheetWin = sheet.requireDialog().window!!
                assertTrue(sheetWin.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
                val sheetBars = androidx.core.view.WindowCompat.getInsetsController(sheetWin, sheetWin.decorView)
                assertFalse(sheetBars.isAppearanceLightStatusBars)
                assertFalse(sheetBars.isAppearanceLightNavigationBars)
                val saved = Bundle()
                val method = MainActivity::class.java.getDeclaredMethod("onSaveInstanceState", Bundle::class.java).apply { isAccessible = true }
                method.invoke(activity, saved)
                assertFalse(activity.supportFragmentManager.fragments.any { it is com.flowlynx.browser.tabs.TabsSheet })
                assertTrue(saved.isEmpty)
            }
        } finally { main { activity.finish() } }
    }

    @Test fun overviewScopedMenuBackClosesMenuBeforeSheetAndPanelDismissesOverview() {
        val activity = launch()
        try {
            val app = activity.application as FlowlynxApp
            main {
                createWorkspace(app, "Scoped Nav", "📂")
                app.createTab().apply { title = "Nav tab"; currentUrl = "https://nav.example/" }
                toolbar(activity).cancelExpandedInput()
                activity.onTabsClick()
            }
            compose.onNodeWithTag("overview-menu-button").performClick()
            compose.onNodeWithTag("overview-scoped-menu").assertIsDisplayed()
            instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            compose.waitForIdle()
            compose.onNodeWithTag("overview-scoped-menu").assertDoesNotExist()
            main { assertNotNull("Back must close menu before TabsSheet", activity.supportFragmentManager.findFragmentByTag("TabsSheet")) }
            compose.onNodeWithTag("overview-menu-button").performClick()
            compose.onNodeWithTag("overview-panel-settings").performClick()
            compose.waitUntil(5000) {
                var switched = false
                main {
                    switched = activity.supportFragmentManager.findFragmentByTag("TabsSheet") == null &&
                        activity.supportFragmentManager.findFragmentByTag("BrowserSurfaceSheet") != null
                }
                switched
            }
        } finally { main { activity.finish() } }
    }

    @Test fun overviewScopedMenuHistoryZeroTabAndExtensionsHandoffsDismissOverview() {
        val activity = launch()
        try {
            val app = activity.application as FlowlynxApp
            main {
                createWorkspace(app, "Empty Scoped Nav", "📂")
                toolbar(activity).cancelExpandedInput()
                activity.onTabsClick()
            }
            compose.onNodeWithTag("overview-menu-button").performClick()
            compose.onNodeWithTag("overview-panel-history").performClick()
            compose.waitUntil(5000) {
                var ready = false
                main {
                    ready = activity.supportFragmentManager.findFragmentByTag("TabsSheet") == null &&
                        activity.supportFragmentManager.findFragmentByTag("HistorySheet") != null
                }
                ready
            }
            main {
                (activity.supportFragmentManager.findFragmentByTag("HistorySheet") as? androidx.fragment.app.DialogFragment)?.dismissNow()
                activity.onTabsClick()
            }
            compose.onNodeWithTag("overview-menu-button").performClick()
            compose.onNodeWithTag("overview-panel-extensions").performClick()
            compose.waitUntil(5000) {
                var ready = false
                main { ready = activity.supportFragmentManager.findFragmentByTag("TabsSheet") == null }
                ready
            }
        } finally { main { activity.finish() } }
    }

    @Test fun historyPanelFiltersSelectsOriginalIndexAndClearRoutesToPurge() {
        val activity = launch()
        try {
            val app = activity.application as FlowlynxApp
            main {
                createWorkspace(app, "History panel fixture", "🕘")
                app.createTab().apply {
                    title = "History tab"
                    currentUrl = "https://c.example/three"
                    latestStateCopy = com.flowlynx.browser.recovery.RecoveryJson.stringify(
                        linkedMapOf(
                            "history" to linkedMapOf(
                                "entries" to listOf(
                                    linkedMapOf("url" to "https://a.example/one"),
                                    linkedMapOf("url" to "https://b.example/two"),
                                    linkedMapOf("url" to "https://c.example/three"),
                                ),
                                "index" to 3,
                            ),
                        ),
                    )
                }
                toolbar(activity).cancelExpandedInput()
                activity.onBackLongPress()
            }
            compose.waitUntil(5000) {
                compose.onAllNodesWithTag("history-panel").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("3 entries").assertExists()
            compose.onNodeWithTag("history-filter-input").performTextInput("b.example")
            compose.waitUntil(5000) {
                compose.onAllNodesWithTag("history-entry-1").fetchSemanticsNodes().isNotEmpty() &&
                    compose.onAllNodesWithTag("history-entry-0").fetchSemanticsNodes().isEmpty()
            }
            val selectedIndex = java.util.concurrent.atomic.AtomicInteger(-1)
            main {
                val sheet = activity.supportFragmentManager.findFragmentByTag("HistorySheet")
                    as com.flowlynx.browser.history.HistorySheet
                sheet.onEntrySelected = { selectedIndex.set(it) }
            }
            compose.onNodeWithTag("history-entry-1").performClick()
            compose.waitUntil(5000) { selectedIndex.get() == 1 }
            compose.waitUntil(5000) {
                var gone = false
                main { gone = activity.supportFragmentManager.findFragmentByTag("HistorySheet") == null }
                gone
            }

            main {
                toolbar(activity).cancelExpandedInput()
                activity.onBackLongPress()
            }
            compose.waitUntil(5000) {
                compose.onAllNodesWithTag("history-clear-button").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag("history-clear-button").performClick()
            compose.waitUntil(5000) {
                var opened = false
                main {
                    opened = activity.supportFragmentManager.findFragmentByTag("HistorySheet") == null &&
                        activity.supportFragmentManager.findFragmentByTag("BrowserSurfaceSheet") != null
                }
                opened
            }
            compose.onNodeWithText("Clear browsing data").assertExists()
        } finally { main { activity.finish() } }
    }

    @Test fun extensionsPanelShowsEmptyStateAndKeepsDraftOnInvalidUrl() {
        val activity = launch()
        try {
            main {
                toolbar(activity).cancelExpandedInput()
                activity.onMenuClick()
            }
            compose.waitUntil(5000) {
                compose.onAllNodesWithText("Extensions", substring = false).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("Extensions", substring = false).performScrollTo().performClick()
            compose.waitUntil(5000) {
                compose.onAllNodesWithTag("extensions-panel").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag("extensions-empty-state").assertExists()
            compose.onNodeWithTag("extensions-url-input").performTextInput("http://insecure.example/addon.xpi")
            compose.onNodeWithTag("extensions-install-url-button").performClick()
            compose.waitUntil(5000) {
                compose.onAllNodesWithText("Enter a direct HTTPS .xpi link.").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag("extensions-panel").assertExists()
            compose.onNodeWithTag("extensions-url-input").assertTextContains("http://insecure.example/addon.xpi")
        } finally { main { activity.finish() } }
    }

    @Test fun privateHistoryAndExtensionPopupSheetsAreRemovedBeforeSavedState() {
        val activity = launch()
        try {
            val app = activity.application as FlowlynxApp
            main {
                createPrivateWorkspace(app, "Private history sheet", "🔒")
                app.createTab().apply {
                    currentUrl = "https://private.example/path"
                    latestStateCopy = com.flowlynx.browser.recovery.RecoveryJson.stringify(
                        linkedMapOf(
                            "history" to linkedMapOf(
                                "entries" to listOf(linkedMapOf("url" to "https://private.example/path")),
                                "index" to 1,
                            ),
                        ),
                    )
                }
                toolbar(activity).cancelExpandedInput()
                activity.onBackLongPress()
            }
            compose.waitUntil(5000) {
                compose.onAllNodesWithTag("history-panel").fetchSemanticsNodes().isNotEmpty()
            }
            main {
                val sheet = activity.supportFragmentManager.findFragmentByTag("HistorySheet")
                    as androidx.fragment.app.DialogFragment
                val win = sheet.requireDialog().window!!
                assertTrue(win.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
                val bars = androidx.core.view.WindowCompat.getInsetsController(win, win.decorView)
                assertFalse(bars.isAppearanceLightStatusBars)
                assertFalse(bars.isAppearanceLightNavigationBars)
                val saved = Bundle()
                MainActivity::class.java.getDeclaredMethod("onSaveInstanceState", Bundle::class.java)
                    .apply { isAccessible = true }.invoke(activity, saved)
                assertFalse(activity.supportFragmentManager.fragments.any {
                    it is com.flowlynx.browser.history.HistorySheet
                })
                assertTrue(saved.isEmpty)
            }
            main {
                val popup = com.flowlynx.browser.extensions.ExtensionPopupSheet(
                    popupTitle = "Popup fixture",
                    closeLabel = "Close",
                )
                popup.show(activity.supportFragmentManager, "ExtensionPopupSheet")
            }
            compose.waitUntil(5000) {
                compose.onAllNodesWithTag("extension-popup-sheet").fetchSemanticsNodes().isNotEmpty()
            }
            main {
                val saved = Bundle()
                MainActivity::class.java.getDeclaredMethod("onSaveInstanceState", Bundle::class.java)
                    .apply { isAccessible = true }.invoke(activity, saved)
                assertFalse(activity.supportFragmentManager.fragments.any {
                    it is com.flowlynx.browser.extensions.ExtensionPopupSheet
                })
                assertTrue(saved.isEmpty)
            }
        } finally { main { activity.finish() } }
    }
}
