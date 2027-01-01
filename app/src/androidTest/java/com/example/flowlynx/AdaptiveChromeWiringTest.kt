package com.example.flowlynx

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.flowlynx.FlowlynxApp
import com.flowlynx.MainActivity
import com.flowlynx.R
import com.flowlynx.browser.storage.AppPreferences
import com.flowlynx.browser.toolbar.ChromeTestTags
import com.flowlynx.browser.toolbar.ToolbarFragment
import com.flowlynx.browser.toolbar.ToolbarListener
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/** Production-path wiring coverage for the pure-Compose adaptive chrome. */
@RunWith(AndroidJUnit4::class)
class AdaptiveChromeWiringTest {
    @get:Rule
    val compose = createEmptyComposeRule()
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private fun main(block: () -> Unit) = instrumentation.runOnMainSync(block)

    private var activity: MainActivity? = null
    private var app: FlowlynxApp? = null
    private var originalAutoMorph = true
    private var originalMagneticSnap = true
    private var originalSideRail: String? = null
    private var originalHandle: Pair<String, Float>? = null
    private var originalThemeMode: String = AppPreferences.DEFAULT_THEME_MODE
    private var originalExtraExpressiveRadii: Boolean = AppPreferences.DEFAULT_EXTRA_EXPRESSIVE_RADII
    private var originalWorkspaceId: UUID? = null
    private val createdWorkspaces = mutableListOf<UUID>()

    private fun launch(): MainActivity {
        val context = instrumentation.targetContext
        val a = instrumentation.startActivitySync(
            Intent(Intent.ACTION_MAIN)
                .setClassName(context, "com.flowlynx.MainActivity")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        ) as MainActivity
        activity = a
        val application = a.application as FlowlynxApp
        app = application
        compose.waitUntil(30000) { application.isStartupReady }
        compose.waitForIdle()
        var originWorkspace: UUID? = null
        main { originWorkspace = application.activeWorkspace().id }
        originalWorkspaceId = originWorkspace
        runBlocking {
            val prefs = requireNotNull(application.appPreferences)
            originalAutoMorph = prefs.autoMorphBubble.first()
            originalMagneticSnap = prefs.bubbleMagneticSnap.first()
            originalSideRail = prefs.sideRailPosition.first()
            originalHandle = prefs.handlePosition.first()
            originalThemeMode = prefs.themeMode.first()
            originalExtraExpressiveRadii = prefs.extraExpressiveRadii.first()
        }
        return a
    }

    private fun toolbar(a: MainActivity): ToolbarFragment =
        a.supportFragmentManager.findFragmentById(R.id.toolbar_fragment) as ToolbarFragment

    private fun awaitToolbar(a: MainActivity): ToolbarFragment {
        compose.waitUntil(10000) {
            var ready = false
            main { ready = toolbar(a).view != null }
            ready
        }
        return toolbar(a)
    }

    private fun createWorkspace(application: FlowlynxApp, name: String): UUID {
        lateinit var ws: UUID
        main { ws = application.createWorkspace(name, "🧪").id }
        createdWorkspaces.add(ws)
        return ws
    }

    @After
    fun restoreOwnedState() {
        val a = activity
        val application = app
        if (a != null) main { if (!a.isDestroyed) a.finish() }
        instrumentation.waitForIdleSync()
        if (application == null) return
        createdWorkspaces.asReversed().forEach { id ->
            main { runCatching { application.deleteWorkspace(id) } }
            runBlocking {
                var tail: kotlinx.coroutines.Job? = null
                main {
                    tail = FlowlynxApp::class.java.getDeclaredField("pendingDismissStorageTail")
                        .apply { isAccessible = true }.get(application) as? kotlinx.coroutines.Job
                }
                tail?.join()
                application.tabCoordinator.serialized { }
            }
        }
        originalWorkspaceId?.let { id ->
            main {
                application.workspaces.indexOfFirst { it.id == id }
                    .takeIf { it >= 0 }
                    ?.let(application::switchToWorkspace)
            }
        }
        runBlocking {
            val prefs = application.appPreferences ?: return@runBlocking
            prefs.setAutoMorphBubble(originalAutoMorph)
            prefs.setBubbleMagneticSnap(originalMagneticSnap)
            originalHandle?.let { (side, height) -> prefs.setHandlePosition(side, height) }
            prefs.setThemeMode(originalThemeMode)
            prefs.setExtraExpressiveRadii(originalExtraExpressiveRadii)
        }
    }

    private fun screenBoundsForTag(a: MainActivity, tag: String): Rect {
        val winBounds = compose.onNodeWithTag(tag).assertIsDisplayed().fetchSemanticsNode().boundsInWindow
        val winLoc = IntArray(2)
        main { a.window.decorView.getLocationOnScreen(winLoc) }
        return winBounds.translate(winLoc[0].toFloat(), winLoc[1].toFloat())
    }

    private fun injectHorizontalSwipe(x0: Float, x1: Float, y: Float) {
        val down = SystemClock.uptimeMillis()
        for (step in 0..6) {
            val action = when (step) {
                0 -> MotionEvent.ACTION_DOWN
                6 -> MotionEvent.ACTION_UP
                else -> MotionEvent.ACTION_MOVE
            }
            val e = MotionEvent.obtain(
                down,
                SystemClock.uptimeMillis(),
                action,
                x0 + (x1 - x0) * step / 6f,
                y,
                0,
            )
            e.source = InputDevice.SOURCE_TOUCHSCREEN
            instrumentation.sendPointerSync(e)
            e.recycle()
            Thread.sleep(20)
        }
        instrumentation.waitForIdleSync()
        compose.waitForIdle()
    }

    @Test
    fun wideRailControlsPersistDockCopyUrlAndExtensionCount() {
        val a = launch()
        val application = requireNotNull(app)
        val t = awaitToolbar(a)
        runBlocking { application.appPreferences!!.setSideRailPosition(AppPreferences.SIDE_RAIL_LEFT) }
        main {
            t.configureLayout(true, false)
            t.cancelExpandedInput()
            t.revealControls()
            t.updateToolbarButtons("X", 0)
            t.updateUrlText("https://example.com/path?q=1")
            t.updateExtensionCount(7)
        }
        compose.waitForIdle()
        compose.onNodeWithTag(ChromeTestTags.WIDE_RAIL).assertIsDisplayed()
        compose.onNodeWithText("7").assertExists()

        compose.onNodeWithTag(ChromeTestTags.BTN_RAIL_SWAP).performClick()
        compose.waitUntil(5000) {
            runBlocking { application.appPreferences!!.sideRailPosition.first() } == AppPreferences.SIDE_RAIL_RIGHT
        }
        compose.onNodeWithTag(ChromeTestTags.BTN_RAIL_SWAP).performClick()
        compose.waitUntil(5000) {
            runBlocking { application.appPreferences!!.sideRailPosition.first() } == AppPreferences.SIDE_RAIL_LEFT
        }

        val recorder = RecordingListener()
        main { t.listener = recorder }
        compose.onNodeWithTag(ChromeTestTags.BTN_EXTENSIONS).performClick()
        compose.onNodeWithTag(ChromeTestTags.BTN_RAIL_SWAP).performClick()
        compose.waitForIdle()
        assertEquals(listOf("extensions", "rail:RIGHT"), recorder.events)

        // Drag-to-dock uses the same persisted callback.
        recorder.events.clear()
        main { t.configureLayout(true, false) }
        runBlocking { application.appPreferences!!.setSideRailPosition(AppPreferences.SIDE_RAIL_LEFT) }
        compose.waitForIdle()
        val handle = screenBoundsForTag(a, ChromeTestTags.RAIL_DRAG_HANDLE)
        val width = a.windowManager.currentWindowMetrics.bounds.width()
        injectHorizontalSwipe(handle.center.x, width * 0.85f, handle.center.y)
        compose.waitUntil(5000) { recorder.events.contains("rail:RIGHT") }

        main { t.listener = a }
        compose.onNodeWithTag(ChromeTestTags.URL_PILL).performClick()
        compose.waitUntil(5000) {
            compose.onAllNodesWithTag(ChromeTestTags.OMNIBOX_POPOUT).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag(ChromeTestTags.BTN_COPY_URL).performClick()
        val clipboard = a.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        assertEquals("https://example.com/path?q=1", clipboard.primaryClip?.getItemAt(0)?.text?.toString())
    }

    @Test
    fun composeOmniboxTypingImeSubmitAndCancelUseProductionEditor() {
        val a = launch()
        val t = awaitToolbar(a)
        val recorder = RecordingListener()
        main {
            t.configureLayout(false, false)
            t.cancelExpandedInput()
            t.revealControls()
            t.updateUrlText("https://example.com/committed?q=secret")
            t.listener = recorder
        }
        compose.waitForIdle()
        compose.onNodeWithTag(ChromeTestTags.URL_PILL).performClick()
        compose.waitUntil(5000) {
            compose.onAllNodesWithTag(ChromeTestTags.URL_INPUT).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag(ChromeTestTags.URL_INPUT).performTextReplacement("example.org/search terms")
        compose.onNodeWithTag(ChromeTestTags.URL_INPUT).performImeAction()
        compose.waitUntil(5000) { recorder.goUrls.isNotEmpty() }
        assertEquals("example.org/search terms", recorder.goUrls.last())
        compose.waitForIdle()
        assertFalse(t.isUrlExpanded())

        main { t.focusUrlInput() }
        compose.waitUntil(5000) {
            compose.onAllNodesWithTag(ChromeTestTags.URL_INPUT).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag(ChromeTestTags.URL_INPUT).performTextReplacement("unsent draft")
        // First tap clears text while keeping editor expanded and keyboard ready.
        compose.onNodeWithTag(ChromeTestTags.BTN_CLOSE_OMNIBOX).performClick()
        compose.waitForIdle()
        assertTrue(t.isUrlExpanded())
        assertEquals("", t.currentDraftUrl())
        // Second tap on an empty field closes the editor and restores the committed URL.
        compose.onNodeWithTag(ChromeTestTags.BTN_CLOSE_OMNIBOX).performClick()
        compose.waitForIdle()
        assertFalse(t.isUrlExpanded())
        assertEquals("https://example.com/committed?q=secret", t.currentDraftUrl())
    }

    @Test
    fun primaryChromeControlsInvokeCallbacksThroughCompose() {
        val a = launch()
        val t = awaitToolbar(a)
        val recorder = RecordingListener()
        main {
            t.configureLayout(false, false)
            t.cancelExpandedInput()
            t.revealControls()
            t.updateUrlText("https://example.com/")
            t.updateNavigationEnabled(true, true)
            t.updateToolbarButtons("X", 2)
            t.listener = recorder
        }
        compose.waitForIdle()
        compose.onNodeWithTag(ChromeTestTags.BTN_BACK).performClick()
        compose.onNodeWithTag(ChromeTestTags.BTN_FORWARD).performClick()
        compose.onNodeWithTag(ChromeTestTags.BTN_SECURITY).performClick()
        compose.onNodeWithTag(ChromeTestTags.BTN_TABS).performClick()
        compose.onNodeWithTag(ChromeTestTags.BTN_MENU).performClick()
        compose.onNodeWithTag(ChromeTestTags.BTN_BACK).performTouchInput { longClick() }
        compose.onNodeWithTag(ChromeTestTags.URL_PILL).performClick()
        compose.waitForIdle()
        assertEquals(
            listOf("back", "forward", "security", "tabs", "menu", "backLong"),
            recorder.events,
        )
        assertTrue(t.isUrlExpanded())
    }

    @Test
    fun controlsSwitchesPersistAndDriveChromePreferenceWiring() {
        val a = launch()
        val application = requireNotNull(app)
        val t = awaitToolbar(a)
        runBlocking {
            application.appPreferences!!.setAutoMorphBubble(true)
            application.appPreferences!!.setBubbleMagneticSnap(true)
        }
        main { a.onMenuClick() }
        compose.waitUntil(5000) {
            compose.onNodeWithText("Settings", substring = false).isDisplayed()
        }
        compose.onNodeWithText("Settings", substring = false).performClick()
        compose.waitUntil(5000) {
            compose.onAllNodesWithTag("settings-panel").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("settings-hub-controls").performScrollTo().performClick()
        compose.waitUntil(5000) {
            compose.onAllNodesWithTag("settings-auto-morph-row").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("settings-auto-morph-row").performScrollTo().performClick()
        compose.waitUntil(5000) {
            runBlocking { application.appPreferences!!.autoMorphBubble.first() } == false
        }
        compose.onNodeWithTag("settings-magnetic-snap-row").performScrollTo().performClick()
        compose.waitUntil(5000) {
            runBlocking { application.appPreferences!!.bubbleMagneticSnap.first() } == false
        }
        compose.onNodeWithTag("settings-back-button").performClick()
        compose.waitUntil(5000) {
            compose.onAllNodesWithTag("settings-panel").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("settings-back-button").performClick()
        compose.waitForIdle()

        main {
            t.cancelExpandedInput()
            t.revealControls()
            t.setEmptySurfaceVisible(false)
            val density = a.resources.displayMetrics.density
            t.onPageScroll(0)
            t.onPageScroll((60 * density).toInt())
        }
        compose.waitForIdle()
        assertFalse("auto-morph disabled must not hide chrome", t.controlsHidden())

        runBlocking { application.appPreferences!!.setAutoMorphBubble(true) }
        compose.waitUntil(5000) {
            var hidden = false
            main {
                t.revealControls()
                val density = a.resources.displayMetrics.density
                t.onPageScroll(0)
                t.onPageScroll((60 * density).toInt())
                hidden = t.controlsHidden()
            }
            hidden
        }
    }

    @Test
    fun appearanceControlsPersistAndApplyThemeModeAndExtraRadii() {
        val a = launch()
        val application = requireNotNull(app)
        awaitToolbar(a)
        runBlocking {
            application.appPreferences!!.setThemeMode(AppPreferences.THEME_MODE_SYSTEM)
            application.appPreferences!!.setExtraExpressiveRadii(false)
        }
        main { a.onMenuClick() }
        compose.waitUntil(5000) {
            compose.onNodeWithText("Settings", substring = false).isDisplayed()
        }
        compose.onNodeWithText("Settings", substring = false).performClick()
        compose.waitUntil(5000) {
            compose.onAllNodesWithTag("settings-panel").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("settings-hub-appearance").performScrollTo().performClick()
        compose.waitUntil(5000) {
            compose.onAllNodesWithTag("settings-theme-mode-dark").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("settings-theme-mode-dark").performScrollTo().performClick()
        compose.waitUntil(5000) {
            runBlocking { application.appPreferences!!.themeMode.first() } == AppPreferences.THEME_MODE_DARK
        }
        compose.onNodeWithTag("settings-theme-mode-dark").assertIsSelected()
        var expectedSurface = 0
        var actualSurface = 0
        main {
            val ws = application.activeWorkspace()
            expectedSurface = com.flowlynx.ui.theme.surfaceColorForTheme(ws.theme, ws.isPrivate, true)
            actualSurface = (a.findViewById<android.view.View>(R.id.root_horizontal).background
                as? android.graphics.drawable.ColorDrawable)?.color ?: 0
        }
        assertEquals(expectedSurface, actualSurface)
        compose.onNodeWithTag("settings-extra-radii-row").performScrollTo().performClick()
        compose.waitUntil(5000) {
            runBlocking { application.appPreferences!!.extraExpressiveRadii.first() }
        }
        compose.onNodeWithTag("settings-extra-radii-row").assertIsOn()
        compose.onNodeWithTag("settings-back-button").performClick()
        compose.waitUntil(5000) {
            compose.onAllNodesWithTag("settings-panel").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("settings-back-button").performClick()
        compose.waitForIdle()
    }

    @Test
    fun navigationFromEmptySurfaceAutoMorphsAndHonorsDisabledSetting() {
        val a = launch()
        val application = requireNotNull(app)
        val ws = createWorkspace(application, "Wiring auto-morph")
        val t = awaitToolbar(a)
        try {
            runBlocking {
                application.appPreferences!!.setAutoMorphBubble(true)
                application.appPreferences!!.setBubbleMagneticSnap(true)
            }
            compose.waitForIdle()
            main {
                application.createTab()
                a.onGoCLicked("https://example.org/")
            }
            compose.waitUntil(5000) {
                var hidden = false
                main { hidden = t.controlsHidden() && application.activeWorkspace().id == ws }
                hidden
            }

            main {
                t.revealControls()
                t.setEmptySurfaceVisible(false)
            }
            runBlocking { application.appPreferences!!.setAutoMorphBubble(false) }
            Thread.sleep(200)
            compose.waitForIdle()
            main {
                application.createTab()
                a.onGoCLicked("https://example.net/")
                t.setEmptySurfaceVisible(false)
            }
            compose.waitForIdle()
            assertFalse("auto-morph disabled must not collapse on navigation", t.controlsHidden())
        } finally {
            createdWorkspaces.remove(ws)
            main { runCatching { application.deleteWorkspace(ws) } }
            runBlocking { application.tabCoordinator.serialized { } }
            originalWorkspaceId?.let { id ->
                main {
                    application.workspaces.indexOfFirst { it.id == id }
                        .takeIf { it >= 0 }
                        ?.let(application::switchToWorkspace)
                }
            }
        }
    }

    @Test
    fun composeEditorDraftNeverEntersSavedState() {
        val a = launch()
        val t = awaitToolbar(a)
        main {
            t.configureLayout(false, false)
            t.cancelExpandedInput()
            t.revealControls()
            t.updateUrlText("https://example.com/page?q=committed")
        }
        compose.waitForIdle()
        compose.onNodeWithTag(ChromeTestTags.URL_PILL).performClick()
        compose.waitUntil(5000) {
            compose.onAllNodesWithTag(ChromeTestTags.URL_INPUT).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag(ChromeTestTags.URL_INPUT).performTextReplacement("private query secret")
        val saved = Bundle()
        main { t.onSaveInstanceState(saved) }
        assertNull(saved.getString("url_bar"))
        assertNull(saved.getString("query"))
        assertNull(saved.getString("url_input"))
        val values = saved.keySet().mapNotNull { key ->
            @Suppress("DEPRECATION")
            (saved.get(key) as? CharSequence)?.toString()
        }
        assertFalse(values.any { it.contains("private query secret") })
    }

    private class RecordingListener : ToolbarListener {
        val events = mutableListOf<String>()
        val goUrls = mutableListOf<String>()
        override fun onGoCLicked(url: String) {
            goUrls.add(url)
            events.add("go")
        }
        override fun onBackClicked() { events.add("back") }
        override fun onForwardClicked() { events.add("forward") }
        override fun onBackLongPress() { events.add("backLong") }
        override fun onForwardLongPress() { events.add("forwardLong") }
        override fun onSecurityInfoClicked() { events.add("security") }
        override fun onMenuClick() { events.add("menu") }
        override fun onTabsClick() { events.add("tabs") }
        override fun onTabsLongPress() { events.add("tabsLong") }
        override fun onWorkspaceClick() { events.add("workspace") }
        override fun onExtensionsClick() { events.add("extensions") }
        override fun onRailSideChanged(position: String) { events.add("rail:$position") }
    }
}
