package com.example.flowlynx

import android.content.Intent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.*
import androidx.test.espresso.matcher.ViewMatchers.*
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.flowlynx.FlowlynxApp
import com.flowlynx.MainActivity
import com.flowlynx.browser.tabs.Tab
import com.flowlynx.browser.tabs.TabsSheet
import com.flowlynx.browser.workspaces.Workspace
import org.hamcrest.CoreMatchers.containsString
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import kotlinx.coroutines.flow.first

/** Approved acceptance paths through MainActivity's real sheet and coordinator commands. */
@RunWith(AndroidJUnit4::class)
class CompactAcceptanceTest {
    private fun moveCount(count: Int) = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext.resources.getQuantityString(com.flowlynx.R.plurals.move_tab_count, count, count)
    private fun workspaceCount(name: String, count: Int) = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext.resources.getQuantityString(com.flowlynx.R.plurals.workspace_tab_count, count, name, count)
    private fun openTabsDescription(name: String, count: Int) = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext.resources.getQuantityString(com.flowlynx.R.plurals.open_tabs_announcement, count, count, name)
    @get:Rule val compose = createEmptyComposeRule()
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val fixtureSuffix = UUID.randomUUID().toString().take(8)
    private fun main(block: () -> Unit) = instrumentation.runOnMainSync(block)
    private var fixtureActivity: MainActivity? = null
    private var cleanupComplete = false
    private val fixtureIds = mutableListOf<UUID>()
    private var originalWorkspace: UUID? = null
    private var originalBudget = com.flowlynx.browser.tabs.TabPreviewCache.MAX_PREVIEW_BUDGET_BYTES
    private var originalHandle: Pair<String, Float>? = null
    private fun launch(): MainActivity {
        val activity = instrumentation.startActivitySync(Intent(Intent.ACTION_MAIN)
            .setClassName(instrumentation.targetContext, "com.flowlynx.MainActivity")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        fixtureActivity = activity
        compose.waitUntil(30000) { (activity.application as FlowlynxApp).isStartupReady }
        compose.waitForIdle()
        val app = activity.application as FlowlynxApp
        main { originalWorkspace = app.activeWorkspace().id }
        originalBudget = com.flowlynx.browser.tabs.TabPreviewCache.configuredBudgetBytes()
        originalHandle = kotlinx.coroutines.runBlocking { app.appPreferences!!.handlePosition.first() }
        awaitFixtureStorage(app)
        assertCompactFixture(activity)
        return activity
    }
    private fun reveal(action: SemanticsNodeInteraction) {
        val content = compose.onNodeWithTag("overview-content")
        val distance = action.fetchSemanticsNode().positionInRoot.y - content.fetchSemanticsNode().positionInRoot.y
        content.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.ScrollBy) { it(0f, distance) }
        action.performScrollTo()
    }
    private fun overviewMore() { compose.onNodeWithTag("overview-menu-button").performClick() }
    private fun cardMenu(label: String) {
        compose.onNodeWithTag("compact-tab-cards").performScrollToNode(hasText(label))
        compose.onNodeWithContentDescription("Actions for tab $label").performScrollTo().performClick()
    }
    private fun sheet(activity: MainActivity) = activity.supportFragmentManager.findFragmentByTag("TabsSheet") as TabsSheet
    @org.junit.After fun ensureFixtureCleanup() { fixtureActivity?.let { cleanup(it, fixtureIds) } }
    private fun awaitFixtureStorage(app: FlowlynxApp) = kotlinx.coroutines.runBlocking {
        var stage = "tail lookup"
        try {
            kotlinx.coroutines.withTimeout(30000) {
                var tail: kotlinx.coroutines.Job? = null
                main { tail = FlowlynxApp::class.java.getDeclaredField("pendingDismissStorageTail")
                    .apply { isAccessible = true }.get(app) as? kotlinx.coroutines.Job }
                stage = "queued storage"
                tail?.join()
                stage = "coordinator gate"
                app.tabCoordinator.serialized { }
            }
        } catch (error: kotlinx.coroutines.TimeoutCancellationException) {
            throw AssertionError("Acceptance fixture did not settle $stage within 30000ms", error)
        }
    }
    private fun cleanup(activity: MainActivity, ids: List<UUID>) {
        if (cleanupComplete) return
        val app = activity.application as FlowlynxApp
        var retiredOwners = false
        try {
            try { compose.waitForIdle() } finally {
                var ownedIds = emptyList<UUID>()
                main {
                    if (!activity.isDestroyed && !activity.supportFragmentManager.isStateSaved) {
                        activity.supportFragmentManager.fragments.filterIsInstance<androidx.fragment.app.DialogFragment>().forEach { it.dismissNow() }
                    }
                    originalWorkspace?.let { id -> app.workspaces.indexOfFirst { it.id == id }.takeIf { it >= 0 }?.let(app::switchToWorkspace) }
                    ownedIds = (ids + app.workspaces.filter { it.name.contains(fixtureSuffix) }.map { it.id }).distinct()
                }
                awaitFixtureStorage(app)
                ownedIds.asReversed().forEach { id ->
                    main {
                        if (app.workspaces.any { it.id == id }) assertTrue("fixture deletion", app.deleteWorkspace(id))
                        assertTrue("fixture must be absent after cleanup", app.workspaces.none { it.id == id })
                    }
                    awaitFixtureStorage(app)
                }
                retiredOwners = true
            }
        } finally {
            // Even a failed preparation must restore configuration and release UI.
            main {
                com.flowlynx.browser.tabs.TabPreviewCache.configure(originalBudget)
                activity.finish()
            }
            originalHandle?.let { (side, height) -> kotlinx.coroutines.runBlocking {
                app.appPreferences!!.setHandlePosition(side, height)
            } }
            compose.waitForIdle()
            awaitFixtureStorage(app)
            cleanupComplete = retiredOwners
        }
    }

    @Test fun largeNamedListWrapsAndScrolls_manyTabsSearchOnlyCurrentWorkspaceAndPagingKeepsIdentity() {
        DuplicatePage("<html><head><title>Collection card 60</title></head><body>Controlled collection page</body></html>").use { collectionPage ->
        fun phase(value: String) = instrumentation.sendStatus(2, android.os.Bundle().apply { putString("collectionPhase", value) })
        phase("launch")
        val activity = launch()
        phase("setup")
        val app = activity.application as FlowlynxApp
        val ids = fixtureIds
        try {
            lateinit var source: Workspace; lateinit var target: Workspace; lateinit var active: UUID
            val name = "Long wrapping workspace collection 47 $fixtureSuffix"
            repeat(48) { i ->
                main {
                    val ws = app.createWorkspace(if (i == 47) name else "Acceptance collection $i $fixtureSuffix", "📂")
                    ids.add(ws.id)
                    if (i == 0) source = ws
                    if (i == 47) target = ws
                }
                awaitFixtureStorage(app)
                if (i % 8 == 7) phase("created-${i + 1}")
            }
            main {
                target.tabs.addAll(List(120) { index ->
                    Tab(title = "Collection card $index", currentUrl = if (index == 60)
                        "${collectionPage.base}/collection"
                        else "https://fixture$index.example/")
                })
                target.activeTabIndex = 60; active = target.tabs[60].id
                source.tabs.add(Tab(title = "Foreign unique needle"))
                app.switchToWorkspace(app.workspaces.indexOfFirst { it.id == source.id })
                activity.onTabsClick()
            }
            phase("named-list")
            compose.onNodeWithText("All workspaces").performClick()
            val row = hasContentDescription(workspaceCount(name, 120))
            compose.onNodeWithTag("named-workspace-list").performScrollToNode(row)
            val fullName = compose.onNodeWithText(name, useUnmergedTree = true)
            val layouts = mutableListOf<TextLayoutResult>()
            fullName.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(layouts) }
            assertTrue("full workspace name must wrap", layouts.single().lineCount > 1)
            assertFalse(layouts.single().hasVisualOverflow)
            compose.onAllNodes(row).onLast().assertIsDisplayed().performClick()
            compose.onNodeWithText(name).assertIsDisplayed()
            main { assertEquals(target.id, app.activeWorkspace().id); assertEquals(active, app.activeTabOrNull()?.id); assertEquals(120, target.visibleCount()) }
            phase("paging")
            compose.waitUntil(20000) {
                var ready = false
                main { ready = target.tabs[60].title == "Collection card 60" && target.tabs[60].previewDocumentReady }
                ready
            }
            val first = compose.onNodeWithText("Collection card 60")
            reveal(first)
            val cards = compose.onNodeWithTag("compact-tab-cards")
            val beforePage = cards.fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.HorizontalScrollAxisRange].value()
            var sessions = emptyList<org.mozilla.geckoview.GeckoSession?>()
            main { sessions = target.tabs.map { it.session } }
            cards.performTouchInput {
                if (activity.resources.configuration.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL) swipeRight() else swipeLeft()
            }
            val afterPage = cards.fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.HorizontalScrollAxisRange].value()
            assertTrue("horizontal swipe must page the collection", afterPage > beforePage)
            main {
                assertEquals(active, app.activeTabOrNull()?.id); assertEquals(120, target.visibleCount()); assertEquals(0, app.pendingDismissCount())
                target.tabs.forEachIndexed { index, tab -> assertSame("paging must not create/replace sessions", sessions[index], tab.session) }
            }
            phase("search")
            val search = compose.onNodeWithContentDescription("Search tabs in current workspace")
            search.performTextInput("Foreign unique needle")
            compose.onNodeWithText("No matching tabs").assertExists()
            search.performTextReplacement("fixture119.example")
            compose.onNodeWithText("Collection card 119").assertExists()
            compose.onNodeWithText("Collection card 60").assertDoesNotExist()
            main { assertEquals(active, app.activeTabOrNull()?.id); assertEquals(120, target.visibleCount()) }
            overviewMore()
            compose.onNodeWithText("Select / Batch Move").performClick()
            val lastCard = compose.onNodeWithText("Collection card 119")
            reveal(lastCard); lastCard.performClick()
            compose.onNodeWithContentDescription(moveCount(1)).assertExists()
            // Switching resets search and batch state, even to a zero-tab workspace.
            compose.onNodeWithText("All workspaces").performScrollTo().performClick()
            val emptyName = "Acceptance collection 46 $fixtureSuffix"
            compose.onNodeWithTag("named-workspace-list").performScrollToNode(hasContentDescription(workspaceCount(emptyName, 0)))
            compose.onAllNodesWithContentDescription(workspaceCount(emptyName, 0)).onLast().performClick()
            compose.onNodeWithText("No tabs in this workspace").assertExists()
            compose.onNodeWithTag("overview-menu-button").assertExists()
            main { assertEquals(0, app.activeWorkspace().visibleCount()); assertNull(app.activeTabOrNull()) }
        } finally { phase("cleanup"); cleanup(activity, ids); phase("finished") }
        }
    }

    @Test fun filteredProductionCloseAllDismissesEveryOwnedTabAndUndoRestoresUuids() {
        val activity = launch(); val app = activity.application as FlowlynxApp
        try {
            lateinit var owner: Workspace; lateinit var foreign: Workspace
            lateinit var original: List<UUID>; lateinit var foreignPin: Tab
            main {
                foreign = app.createWorkspace("Foreign survivor $fixtureSuffix", "📂"); fixtureIds.add(foreign.id)
                foreignPin = Tab(title = "Foreign pin", currentUrl = "https://foreign.invalid/")
                foreign.tabs.add(foreignPin); assertTrue(app.pinTab(foreignPin.id))
                owner = app.createWorkspace("Close scope $fixtureSuffix", "📂"); fixtureIds.add(owner.id)
                owner.tabs.addAll(List(3) { Tab(title = if (it == 0) "Matching close" else "Hidden close $it", currentUrl = "https://close$it.invalid/") })
                assertTrue(app.pinTab(owner.tabs[2].id))
                original = owner.tabs.map { it.id }
                (activity.supportFragmentManager.findFragmentById(com.flowlynx.R.id.toolbar_fragment) as com.flowlynx.browser.toolbar.ToolbarFragment).cancelExpandedInput()
                activity.onTabsClick()
            }
            compose.onNodeWithContentDescription("Search tabs in current workspace").performTextInput("Matching close")
            compose.onNodeWithText("Hidden close 1").assertDoesNotExist()
            overviewMore()
            val closeAll = compose.onNodeWithContentDescription(TabsSheet.closeAllContentDescription(true))
            closeAll.performScrollTo().performClick()
            main {
                assertEquals(3, app.pendingDismissCount()); assertEquals(0, owner.visibleCount())
                assertTrue(owner.tabs.all { it.pendingDismiss }); assertEquals(listOf(foreignPin.id), foreign.tabs.map { it.id })
                assertTrue(foreignPin.isSharedPinned); assertFalse(foreignPin.pendingDismiss)
            }
            onView(withId(com.google.android.material.R.id.snackbar_action)).inRoot(isDialog()).perform(click())
            main {
                assertEquals(0, app.pendingDismissCount()); assertEquals(original, owner.visibleTabs().map { it.id })
                assertTrue(owner.tabs[2].isSharedPinned); assertTrue(foreignPin.isSharedPinned)
                assertEquals(listOf(foreignPin.id), foreign.tabs.map { it.id })
            }
        } finally { cleanup(activity, fixtureIds) }
    }

    @Test fun productionPinUnpinPreservesOriginalOwnerAndUpdatesSharedProjection() {
        val activity = launch(); val app = activity.application as FlowlynxApp
        try {
            lateinit var owner: Workspace; lateinit var other: Workspace; lateinit var tab: Tab
            main {
                other = app.createWorkspace("Pin observer $fixtureSuffix", "📂"); fixtureIds.add(other.id)
                owner = app.createWorkspace("Pin owner $fixtureSuffix", "📂"); fixtureIds.add(owner.id)
                tab = Tab(title = "Pin target", currentUrl = "https://pin.invalid/"); owner.tabs.add(tab)
                (activity.supportFragmentManager.findFragmentById(com.flowlynx.R.id.toolbar_fragment) as com.flowlynx.browser.toolbar.ToolbarFragment).cancelExpandedInput()
                activity.onTabsClick()
            }
            cardMenu("Pin target")
            compose.onNodeWithContentDescription("Pin tab Pin target").performClick()
            main {
                assertTrue(tab.isSharedPinned); assertSame(tab, owner.tabs.single())
                app.switchToWorkspace(app.workspaces.indexOf(other))
                assertTrue(app.sharedPinEntries().any { it.tabId == tab.id.toString() && it.ownerWorkspaceId == owner.id.toString() })
                assertEquals(0, other.visibleCount())
                app.switchToWorkspace(app.workspaces.indexOf(owner)); activity.onTabsClick()
            }
            cardMenu("Pin target")
            compose.onNodeWithContentDescription("Unpin tab Pin target").performClick()
            main {
                assertFalse(tab.isSharedPinned); assertSame(tab, owner.tabs.single())
                app.switchToWorkspace(app.workspaces.indexOf(other))
                assertTrue(app.sharedPinEntries().none { it.tabId == tab.id.toString() })
                assertEquals(0, other.visibleCount()); assertEquals(1, owner.visibleCount())
            }
        } finally { cleanup(activity, fixtureIds) }
    }

    @Test fun productionFailedCardRetryKeepsLiveAddressWithStableOwnerAndUuid() {
        DuplicatePage().use { page ->
            val activity = launch(); val app = activity.application as FlowlynxApp
            try {
                lateinit var owner: Workspace; lateinit var tab: Tab
                main {
                    owner = app.createWorkspace("Retry owner $fixtureSuffix", "📂"); fixtureIds.add(owner.id)
                    tab = Tab(title = "Failed retry", currentUrl = "${page.base}/retry?secret=value#fragment", loadFailed = true)
                    owner.tabs.add(tab)
                    (activity.supportFragmentManager.findFragmentById(com.flowlynx.R.id.toolbar_fragment) as com.flowlynx.browser.toolbar.ToolbarFragment).cancelExpandedInput()
                    activity.onTabsClick()
                }
                val retry = compose.onNodeWithContentDescription("Retry tab Failed retry"); reveal(retry); retry.performClick()
                compose.waitUntil(15000) { var loaded = false; main { loaded = tab.title == "Duplicate served page" && tab.currentUrl == "${page.base}/retry?secret=value#fragment" && !tab.loadFailed }; loaded }
                main {
                    assertEquals(owner.id, app.activeWorkspace().id); assertSame(tab, owner.tabs.single())
                    assertEquals(tab.id, app.activeTabOrNull()?.id); assertEquals(1, owner.visibleCount()); assertNotNull(tab.session)
                }
            } finally { cleanup(activity, fixtureIds) }
        }
    }

    @Test fun renderedReorderDisablesDuringComposeSearchAndReenablesWhenCleared() {
        val activity = launch(); val app = activity.application as FlowlynxApp
        try {
            lateinit var owner: Workspace
            main {
                owner = app.createWorkspace("Reorder query $fixtureSuffix", "📂"); fixtureIds.add(owner.id)
                owner.tabs.addAll(List(3) { Tab(title = "Query card $it", currentUrl = "https://query$it.invalid/") }); owner.activeTabIndex = 1
                (activity.supportFragmentManager.findFragmentById(com.flowlynx.R.id.toolbar_fragment) as com.flowlynx.browser.toolbar.ToolbarFragment).cancelExpandedInput()
                activity.onTabsClick()
            }
            cardMenu("Query card 1")
            val earlier = compose.onNodeWithContentDescription("Move earlier tab Query card 1")
            val later = compose.onNodeWithContentDescription("Move later tab Query card 1")
            earlier.assertIsEnabled(); later.assertIsEnabled()
            instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            val search = compose.onNodeWithContentDescription("Search tabs in current workspace")
            search.performTextInput("Query card")
            cardMenu("Query card 1")
            earlier.assertIsNotEnabled(); later.assertIsNotEnabled()
            instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            search.performTextClearance()
            cardMenu("Query card 1")
            earlier.assertIsEnabled(); later.assertIsEnabled()
        } finally { cleanup(activity, fixtureIds) }
    }

    @Test fun productionDuplicateCreatesSelectedSafeCopyAndKeepsSourcePin() {
        DuplicatePage().use { page ->
        val activity = launch()
        val app = activity.application as FlowlynxApp
        try {
            lateinit var source: Tab
            main {
                val ws = app.createWorkspace("Duplicate source $fixtureSuffix", "📂"); fixtureIds.add(ws.id)
                source = app.createTab(); source.title = "Duplicate fixture"
                source.currentUrl = "${page.base}/path?private=query#fragment"
                assertTrue(app.pinTab(source.id))
                (activity.supportFragmentManager.findFragmentById(com.flowlynx.R.id.toolbar_fragment) as com.flowlynx.browser.toolbar.ToolbarFragment).cancelExpandedInput()
                activity.onTabsClick()
            }
            cardMenu("Duplicate fixture")
            compose.onNodeWithContentDescription("Duplicate tab Duplicate fixture").performClick()
            compose.waitUntil(10000) {
                var loaded = false
                main { loaded = app.activeTabOrNull()?.let { it.id != source.id && it.title == "Duplicate served page" && it.currentUrl == "${page.base}/path" } == true }
                loaded
            }
            main {
                val copy = app.activeTab()
                assertNotEquals(source.id, copy.id)
                assertEquals("${page.base}/path", copy.currentUrl)
                assertFalse(copy.isSharedPinned)
                assertTrue(source.isSharedPinned)
                assertTrue(app.activeWorkspace().tabs.any { it === source })
                assertEquals("${page.base}/path?private=query#fragment", source.currentUrl)
                assertEquals(2, app.activeWorkspace().visibleCount())
            }
        } finally { cleanup(activity, fixtureIds) }
        }
    }

    private class DuplicatePage(private val document: String = "<html><head><title>Duplicate served page</title></head><body>Controlled duplicate</body></html>", private val beforeResponse: () -> Unit = {}) : AutoCloseable {
        private val server = java.net.ServerSocket(0)
        val base = "http://127.0.0.1:${server.localPort}"
        private val worker = Thread {
            while (!server.isClosed) try {
                server.accept().use { socket ->
                    val input = socket.getInputStream().bufferedReader()
                    while (true) { val line = input.readLine() ?: break; if (line.isEmpty()) break }
                    beforeResponse()
                    val body = document.toByteArray()
                    socket.getOutputStream().apply {
                        write("HTTP/1.1 200 OK\r\nContent-Type: text/html\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        write(body); flush()
                    }
                }
            } catch (_: java.io.IOException) { }
        }.apply { isDaemon = true; start() }
        override fun close() { server.close(); worker.join(1000) }
    }

    @Test fun productionCardReorderAndBatchMove_preserveSelectedIdentityAndRejectObsoleteSheetCommands() {
        val activity = launch()
        val app = activity.application as FlowlynxApp
        val ids = fixtureIds
        try {
            lateinit var source: Workspace; lateinit var dest: Workspace
            lateinit var original: List<UUID>; lateinit var staleClose: () -> Boolean
            val destinationName = "Acceptance move destination $fixtureSuffix"
            main {
                dest = app.createWorkspace(destinationName, "📂"); ids.add(dest.id)
                ids.add(app.createPrivateWorkspace("Acceptance private destination $fixtureSuffix", "🔒").id)
                source = app.createWorkspace("Acceptance move source $fixtureSuffix", "📂"); ids.add(source.id)
                source.tabs.addAll(List(3) { Tab(title = "Move card $it", currentUrl = "https://move$it.example/") })
                original = source.tabs.map { it.id }
                activity.onTabsClick()
            }
            staleClose = compose.onNodeWithContentDescription("Close tab Move card 0").fetchSemanticsNode()
                .config[androidx.compose.ui.semantics.SemanticsActions.OnClick].action!!
            cardMenu("Move card 0")
            compose.onNodeWithText("Move later").performClick()
            main { assertEquals(listOf(original[1], original[0], original[2]), source.visibleTabs().map { it.id }); assertEquals(original[0], app.activeTabOrNull()?.id) }
            overviewMore()
            compose.onNodeWithText("Select / Batch Move").performClick()
            compose.onNodeWithText("Move card 0").performClick()
            compose.onNodeWithTag("compact-tab-cards").performScrollToNode(hasText("Move card 2"))
            compose.onNodeWithText("Move card 2").performClick()
            compose.onNodeWithContentDescription(moveCount(2)).performScrollTo().performClick()
            main {
                val picker = activity.supportFragmentManager.findFragmentByTag("MoveDestinationSheet") as com.flowlynx.browser.workspaces.MoveDestinationSheet
                assertTrue(picker.requireDialog().window!!.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_SECURE != 0)
            }
            onView(withText(containsString(destinationName))).perform(scrollTo(), click())
            onView(withContentDescription("Confirm Move to the selected workspace")).perform(scrollTo(), click())
            compose.waitUntil(30000) { var done = false; main { done = dest.visibleCount() == 2 && source.visibleCount() == 1 }; done }
            main {
                assertEquals(listOf(original[1]), source.visibleTabs().map { it.id })
                assertEquals(setOf("https://move0.example/", "https://move2.example/"), dest.tabs.map { it.currentUrl }.toSet())
                assertTrue(dest.tabs.none { it.id in original }) // Existing Move semantics create destination UUIDs.
                assertTrue(staleClose()) // Detached owner token must reject this retained callback.
                assertEquals(1, source.visibleCount()); assertEquals(2, dest.visibleCount()); assertEquals(0, app.pendingDismissCount())
            }
        } finally { cleanup(activity, ids) }
    }

    @Test fun createAndManageEditorReturnToOverview_preservingZeroTabWorkspaces() {
        val activity = launch()
        val app = activity.application as FlowlynxApp
        val ids = fixtureIds
        try {
            val name = "Acceptance created empty $fixtureSuffix"
            val renamed = "Acceptance renamed empty $fixtureSuffix"
            main { val ws = app.createWorkspace("Acceptance existing empty $fixtureSuffix", "📂"); ids.add(ws.id); activity.onTabsClick() }
            compose.onNodeWithText("Create workspace").performClick()
            compose.onNodeWithText("Workspace name").performTextInput(name)
            compose.onNodeWithText("Create", substring = false).performScrollTo().performClick()
            main { ids.add(app.activeWorkspace().id) }
            compose.waitUntil(5000) { compose.onNodeWithText(name).isDisplayed() }
            compose.onNodeWithText(name).assertIsDisplayed()
            main { assertEquals(0, app.activeWorkspace().visibleCount()); assertNull(app.activeTabOrNull()); assertEquals(1, activity.supportFragmentManager.fragments.filterIsInstance<TabsSheet>().size) }
            overviewMore()
            compose.onNodeWithText("Manage workspaces").performClick()
            compose.onNode(hasContentDescription("Actions for workspace", substring = true) and hasContentDescription(name, substring = true)).performScrollTo().performClick()
            compose.onNodeWithText("Edit", substring = false).performClick()
            compose.onNodeWithText("Workspace name").performTextReplacement(renamed)
            compose.onNodeWithText("Save", substring = false).performScrollTo().performClick()
            compose.waitUntil(5000) { compose.onNodeWithText(renamed).isDisplayed() }
            compose.onNodeWithText(renamed).assertIsDisplayed()
            compose.onNodeWithText("No tabs in this workspace").assertExists()
            main { assertTrue(ids.all { id -> app.workspaces.first { it.id == id }.visibleCount() == 0 }); assertNull(app.activeTabOrNull()) }
        } finally { cleanup(activity, ids) }
    }

    @Test fun overviewNewTabFocusesEditorAfterDismissingTheSheet() {
        val activity = launch()
        val app = activity.application as FlowlynxApp
        try {
            main {
                val workspace = app.createWorkspace("New tab focus $fixtureSuffix", "📂")
                fixtureIds.add(workspace.id)
                (activity.supportFragmentManager.findFragmentById(com.flowlynx.R.id.toolbar_fragment)
                    as com.flowlynx.browser.toolbar.ToolbarFragment).cancelExpandedInput()
                activity.onTabsClick()
            }
            compose.onNodeWithText("New tab", substring = false).performScrollTo().performClick()
            var editorReady = false
            compose.waitUntil(5000) {
                main {
                    val toolbar = activity.supportFragmentManager.findFragmentById(com.flowlynx.R.id.toolbar_fragment)
                        as com.flowlynx.browser.toolbar.ToolbarFragment
                    editorReady = toolbar.isUrlExpanded() && toolbar.isEditorFocused()
                }
                editorReady
            }
            main {
                assertFalse(activity.supportFragmentManager.fragments.any { it is TabsSheet && it.isAdded })
                assertEquals(1, app.activeWorkspace().visibleCount())
                assertNull(app.activeTabOrNull()?.session)
            }
        } finally { cleanup(activity, fixtureIds) }
    }

    private fun workspaceMenu(name: String) {
        compose.onNode(hasContentDescription("Actions for workspace", substring = true) and hasContentDescription(name, substring = true))
            .performScrollTo().performClick()
    }

    @Test fun productionPrivateEditorCreationNeverEntersDurableSnapshot() {
        val activity = launch(); val app = activity.application as FlowlynxApp
        try {
            lateinit var standard: Workspace
            main { standard = app.createWorkspace("Private editor control $fixtureSuffix", "📂"); fixtureIds.add(standard.id); activity.onWorkspaceClick() }
            compose.onNodeWithText("New private workspace", substring = false).performScrollTo().performClick()
            main {
                val manager = activity.supportFragmentManager.findFragmentByTag("WorkspacesSheet") as androidx.fragment.app.DialogFragment
                assertTrue(manager.requireDialog().window!!.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_SECURE != 0)
            }
            val name = "Private editor $fixtureSuffix"
            compose.onNodeWithText("Workspace name").performTextInput(name)
            compose.onNodeWithText("Create", substring = false).performScrollTo().performClick()
            lateinit var privateId: UUID; lateinit var privateTabId: UUID
            main {
                val created = app.activeWorkspace(); fixtureIds.add(created.id)
                assertEquals(name, created.name); assertTrue(created.isPrivate)
                privateId = created.id; privateTabId = app.createTab().id
                app.persistMetadataSnapshot()
            }
            awaitFixtureStorage(app)
            kotlinx.coroutines.runBlocking {
                val dao = app.metadataRepository!!.browserDao()
                assertNotNull("snapshot still stores the standard control", dao.getWorkspace(standard.id.toString()))
                assertNull("private workspace must stay RAM-only", dao.getWorkspace(privateId.toString()))
                assertNull("private tab must stay RAM-only", dao.getTab(privateTabId.toString()))
            }
        } finally { cleanup(activity, fixtureIds) }
    }

    @Test fun productionWorkspaceDeleteAndPrivateCloseCancelBackAndConfirmOnlyTarget() {
        val activity = launch(); val app = activity.application as FlowlynxApp
        try {
            lateinit var standard: Workspace; lateinit var private: Workspace; lateinit var survivor: Workspace
            main {
                standard = app.createWorkspace("Delete target $fixtureSuffix", "📂"); fixtureIds.add(standard.id)
                private = app.createPrivateWorkspace("Close target $fixtureSuffix", "🌿"); fixtureIds.add(private.id)
                survivor = app.createWorkspace("Keep target $fixtureSuffix", "📚"); fixtureIds.add(survivor.id)
            }
            for (target in listOf(standard, private)) {
                var before = emptySet<UUID>()
                main { before = app.workspaces.map { it.id }.toSet(); activity.onWorkspaceClick() }
                fun request() {
                    workspaceMenu(target.name)
                    compose.onNodeWithText(if (target.isPrivate) "Close private workspace" else "Delete workspace", substring = false).performClick()
                    compose.waitUntil(5000) {
                        var ready = false
                        main { ready = (activity.supportFragmentManager.findFragmentByTag("WorkspacesSheet") as? androidx.fragment.app.DialogFragment)
                            ?.dialog?.window?.decorView?.let { it.hasWindowFocus() && !it.isLayoutRequested } == true }
                        ready
                    }
                }
                request()
                compose.onNodeWithText("Cancel", substring = false).performScrollTo().performClick()
                main { assertEquals(before, app.workspaces.map { it.id }.toSet()) }
                request()
                instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
                compose.waitForIdle()
                compose.waitUntil(5000) { !compose.onNodeWithText("This cannot be undone.", substring = true).isDisplayed() }
                compose.onNodeWithText("This cannot be undone.", substring = true).assertDoesNotExist()
                main {
                    assertEquals(before, app.workspaces.map { it.id }.toSet())
                    assertTrue((activity.supportFragmentManager.findFragmentByTag("WorkspacesSheet") as androidx.fragment.app.DialogFragment).dialog!!.isShowing)
                }
                request()
                compose.onNodeWithText(if (target.isPrivate) "Close" else "Delete", substring = false).performScrollTo().performClick()
                compose.waitUntil(5000) { var removed = false; main { removed = app.workspaces.none { it.id == target.id } }; removed }
                main {
                    assertEquals(before - target.id, app.workspaces.map { it.id }.toSet())
                    assertTrue(app.workspaces.any { it.id == survivor.id })
                }
            }
        } finally { cleanup(activity, fixtureIds) }
    }

    @Test fun productionPresetSaveReopensSelectedAndRetainsTheme() {
        val activity = launch(); val app = activity.application as FlowlynxApp
        try {
            lateinit var target: Workspace
            main { target = app.createWorkspace("Preset target $fixtureSuffix", "📂"); fixtureIds.add(target.id); activity.onWorkspaceClick() }
            workspaceMenu(target.name)
            compose.onNodeWithText("Edit", substring = false).performClick()
            compose.onNodeWithContentDescription("Indigo Bloom", substring = false).performScrollTo().performClick().assertIsSelected()
            compose.onNodeWithText("Save", substring = false).performScrollTo().performClick()
            val expected = com.flowlynx.browser.workspaces.WorkspaceTheme.PRESETS[1]
            main { assertEquals(expected, target.theme); app.persistMetadataSnapshot() }
            awaitFixtureStorage(app)
            kotlinx.coroutines.runBlocking { assertEquals(expected, app.metadataRepository!!.browserDao().getWorkspace(target.id.toString())!!.theme) }
            main { activity.onWorkspaceClick() }
            workspaceMenu(target.name)
            compose.onNodeWithText("Edit", substring = false).performClick()
            compose.onNodeWithContentDescription("Indigo Bloom", substring = false).performScrollTo().assertIsSelected()
            compose.onNodeWithText("Cancel", substring = false).performScrollTo().performClick()
            main { assertEquals(expected, target.theme) }
        } finally { cleanup(activity, fixtureIds) }
    }

    @Test fun workspaceValidationMarksOnlyTheCorrectFieldAndRevealsInvalidColor() {
        val activity = launch(); val app = activity.application as FlowlynxApp
        try {
            lateinit var target: Workspace
            main { target = app.createWorkspace("Validation target $fixtureSuffix", "📂"); fixtureIds.add(target.id); app.createTab(); activity.onWorkspaceClick() }
            compose.onAllNodesWithText("Standard, 1 tabs", substring = false).assertCountEquals(0)
            workspaceMenu(target.name)
            compose.onNodeWithText("Edit", substring = false).performClick()
            compose.onNodeWithTag("private-mode-badge").assertDoesNotExist()
            val errorKey = androidx.compose.ui.semantics.SemanticsProperties.Error
            val hasError = SemanticsMatcher("field has error") { it.config.contains(errorKey) }
            val noError = SemanticsMatcher("field has no error") { !it.config.contains(errorKey) }
            val name = compose.onNodeWithText("Workspace name")
            val emoji = compose.onNodeWithText("Emoji (optional)")
            emoji.performTextReplacement("bad emoji")
            compose.onNodeWithText("Save", substring = false).performScrollTo().performClick()
            emoji.assert(hasError); name.assert(noError)
            emoji.performTextReplacement("🌿")
            compose.onNodeWithText("Advanced color options", substring = false).performScrollTo().performClick()
            val color = compose.onNodeWithText("Custom color: system or #RRGGBB")
            color.performTextReplacement("bad color")
            compose.onNodeWithText("Hide advanced color options", substring = false).performScrollTo().performClick()
            compose.onNodeWithText("Save", substring = false).performScrollTo().performClick()
            color.assertExists().assert(hasError); name.assert(noError); emoji.assert(noError)
            color.performTextReplacement("#EEEEEE")
            compose.onNodeWithText("Save", substring = false).performScrollTo().performClick()
            color.assert(hasError)
            compose.onNodeWithText("Use accessible tone", substring = false).performScrollTo().performClick()
            color.assert(noError)
            name.performTextClearance()
            compose.onNodeWithText("Save", substring = false).performScrollTo().performClick()
            name.assert(hasError)
            main { assertEquals("Validation target $fixtureSuffix", target.name); assertEquals("📂", target.emoji); assertEquals("system", target.theme) }
        } finally { cleanup(activity, fixtureIds) }
    }

    @Test fun privateWorkspaceSheetShowsBadgeAndLightSystemBarIcons() {
        val activity = launch(); val app = activity.application as FlowlynxApp
        try {
            lateinit var privateWs: Workspace
            main {
                privateWs = app.createPrivateWorkspace("Private sheet $fixtureSuffix", "🔒"); fixtureIds.add(privateWs.id)
                val activityController = androidx.core.view.WindowCompat.getInsetsController(activity.window, activity.window.decorView)
                assertFalse(activityController.isAppearanceLightStatusBars)
                assertFalse(activityController.isAppearanceLightNavigationBars)
                activity.onWorkspaceClick()
            }
            main {
                val sheet = activity.supportFragmentManager.findFragmentByTag("WorkspacesSheet") as androidx.fragment.app.DialogFragment
                val win = sheet.requireDialog().window!!
                val controller = androidx.core.view.WindowCompat.getInsetsController(win, win.decorView)
                assertFalse(controller.isAppearanceLightStatusBars)
                assertFalse(controller.isAppearanceLightNavigationBars)
            }
            workspaceMenu(privateWs.name)
            compose.onNodeWithText("Edit", substring = false).performClick()
            compose.onNodeWithTag("private-mode-badge").assertExists()
            compose.onNodeWithText("Cancel", substring = false).performScrollTo().performClick()
        } finally { cleanup(activity, fixtureIds) }
    }

    @Test fun openOverviewCapturesWhenLoadingPageBecomesReady() {
        val gate = java.util.concurrent.CountDownLatch(1)
        DuplicatePage("<html><head><title>Ready preview</title><meta name='viewport' content='width=device-width,initial-scale=1'></head><body style='margin:0;background:#f5f5f5'><div style='height:240px;background:#446688'>Ready preview</div></body></html>",
            beforeResponse = { gate.await(15, java.util.concurrent.TimeUnit.SECONDS) }).use { page ->
            val activity = launch(); val app = activity.application as FlowlynxApp
            try {
                lateinit var tab: Tab; lateinit var session: org.mozilla.geckoview.GeckoSession
                main {
                    val ws = app.createWorkspace("Loading preview $fixtureSuffix", "📂"); fixtureIds.add(ws.id)
                    tab = app.createTab(); activity.onGoCLicked("${page.base}/preview")
                }
                compose.waitUntil(10000) { var loading = false; main { loading = tab.session != null && !tab.previewDocumentReady }; loading }
                main { session = tab.session!!; activity.onTabsClick() }
                // Entry capture/presentation runs asynchronously; wait for the actual card.
                compose.waitUntil(5000) { compose.onAllNodesWithTag("tab-preview-${tab.id}").fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithText("Preview unavailable").assertExists()
                main { assertNull(com.flowlynx.browser.tabs.TabPreviewCache.get(tab.id)) }
                gate.countDown()
                compose.waitUntil(15000) { var captured = false; main { captured = tab.previewDocumentReady && com.flowlynx.browser.tabs.TabPreviewCache.get(tab.id) != null }; captured }
                compose.onNodeWithContentDescription("Page preview for 127.0.0.1").assertExists()
                main {
                    assertSame(session, tab.session); assertEquals(tab.id, app.activeTabOrNull()?.id)
                    assertEquals(1, app.activeWorkspace().visibleCount())
                }
            } finally { gate.countDown(); cleanup(activity, fixtureIds) }
        }
    }

    @Test fun drawerMetadataUpdatesWithoutChangingNavigationOrOwner() {
        val activity = launch(); val app = activity.application as FlowlynxApp
        try {
            lateinit var ws: Workspace; lateinit var tab: Tab
            main {
                ws = app.createWorkspace("Drawer metadata $fixtureSuffix", "📂"); fixtureIds.add(ws.id)
                tab = app.createTab(); tab.currentUrl = ""
                activity.onMenuClick()
            }
            compose.onNodeWithTag("page-quick-copy_url").assertIsNotEnabled()
            compose.onNodeWithTag("page-panel-move_tab").assertIsNotEnabled()
            main {
                tab.currentUrl = "https://after.invalid/"
                activity.onUrlChanged(tab.currentUrl)
                app.pinTab(tab.id)
                activity.onToolbarStateChanged(ws.emoji, ws.visibleCount(), ws.theme, ws.isPrivate)
            }
            compose.onNodeWithTag("page-quick-copy_url").assertIsEnabled()
            compose.onNodeWithTag("page-panel-move_tab").assertIsEnabled()
            compose.onNodeWithText("Pinned").assertIsDisplayed()
            main { assertEquals(tab.id, app.activeTabOrNull()?.id); assertFalse(app.canGoBack); assertFalse(app.canGoForward) }
        } finally { cleanup(activity, fixtureIds) }
    }

    @Test fun siteSettingsDecisionsSurviveInterveningPagePermissionPrompt() {
        DuplicatePage().use { page ->
            val activity = launch(); val app = activity.application as FlowlynxApp
            try {
                lateinit var ws: Workspace; lateinit var tab: Tab
                main { ws = app.createWorkspace("Site prompt $fixtureSuffix", "📂"); fixtureIds.add(ws.id); activity.onGoCLicked("${page.base}/permissions"); tab = app.activeTab() }
                compose.waitUntil(20000) { var ready = false; main { ready = tab.title == "Duplicate served page" }; ready }
                main { activity.onSecurityInfoClicked() }
                compose.onNodeWithText("Camera", substring = false).assertExists()
                var responses = 0
                main {
                    val permission = requireNotNull(org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission.fromJson(
                        org.json.JSONObject().put("uri", page.base).put("principal", "").put("perm", "geolocation").put("value", 1)))
                    tab.session!!.permissionDelegate!!.onContentPermissionRequest(tab.session!!, permission)!!.accept { responses++ }
                }
                compose.waitUntil(10000) { var showing = false; main { showing = (MainActivity::class.java.getDeclaredField("permissionDialog").apply { isAccessible = true }.get(activity) as? android.app.Dialog)?.isShowing == true }; showing }
                onView(withText(com.flowlynx.R.string.permission_deny)).inRoot(isDialog()).perform(click())
                compose.waitUntil(5000) { responses == 1 }
                compose.onNodeWithContentDescription("Camera: Ask. Change permission").performScrollTo().performClick()
                compose.onNodeWithText("Block", substring = false).performClick()
                compose.waitUntil(5000) { kotlinx.coroutines.runBlocking { app.siteDecisionsFor(ws.id.toString(), page.base, false)[com.flowlynx.browser.permissions.SitePermissions.Capability.CAMERA] } == com.flowlynx.browser.permissions.SitePermissions.Decision.BLOCK }
                main { assertEquals(tab.id, app.activeTabOrNull()?.id) }
            } finally { cleanup(activity, fixtureIds) }
        }
    }

    /** Controlled local page only; never captures a private window or user browsing data. */
    private fun captureCandySurface(name: String) {
        compose.waitForIdle()
        check(android.view.inspector.WindowInspector.getGlobalWindowViews().none { view ->
            view.isShown && ((view.layoutParams as? android.view.WindowManager.LayoutParams)?.flags ?: 0) and android.view.WindowManager.LayoutParams.FLAG_SECURE != 0
        }) { "Controlled screenshots must not capture private/secure surfaces" }
        val bitmap = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        val folder = instrumentation.targetContext.cacheDir
        java.io.File(folder, "candy-$name.png").outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    @Test fun selectingAnotherPageMorphsItsOwnPreviewAndKeepsTheDestinationSession() {
        val firstHtml = "<html><head><title>First reading page</title><meta name='viewport' content='width=device-width,initial-scale=1'></head><body style='margin:0;background:#c7daca;min-height:4000px'><h1>First reading page</h1></body></html>"
        val secondHtml = firstHtml.replace("First reading page", "Second reading page").replace("#c7daca", "#f0ccdd")
        DuplicatePage(firstHtml).use { firstPage -> DuplicatePage(secondHtml).use { secondPage ->
            val activity = launch(); val app = activity.application as FlowlynxApp
            try {
                lateinit var first: Tab; lateinit var second: Tab
                main {
                    fixtureIds.add(app.createWorkspace("Reading transition", "●").id)
                    first = app.createTab(); activity.onGoCLicked("${firstPage.base}/first")
                }
                compose.waitUntil(20000) { var ready = false; main { ready = first.title == "First reading page" && first.previewDocumentReady }; ready }
                compose.waitUntil(10000) {
                    val pixels = instrumentation.uiAutomation.takeScreenshot()
                    val ready = pixels != null && (pixels.getPixel(pixels.width / 2, pixels.height / 3) and 0xFFFFFF) == 0xC7DACA
                    pixels?.recycle(); ready
                }
                compose.waitUntil(10000) { var ready = false; main { ready = com.flowlynx.browser.tabs.TabPreviewCache.hasPreview(first.id) }; ready }
                main { second = app.createTab(); activity.onGoCLicked("${secondPage.base}/second") }
                compose.waitUntil(20000) { var ready = false; main { ready = second.title == "Second reading page" && second.previewDocumentReady }; ready }
                compose.waitUntil(10000) {
                    val pixels = instrumentation.uiAutomation.takeScreenshot()
                    val ready = pixels != null && (pixels.getPixel(pixels.width / 2, pixels.height / 3) and 0xFFFFFF) == 0xF0CCDD
                    pixels?.recycle(); ready
                }
                val session = first.session
                main { activity.onTabsClick() }
                compose.waitUntil(5000) { compose.onAllNodesWithText("Reading transition").fetchSemanticsNodes().isNotEmpty() }
                compose.waitUntil(5000) { var ready = false; main { ready = sheet(activity).contentAlphaValue == 1f }; ready }
                compose.onNodeWithTag("compact-tab-cards").performScrollToNode(hasTestTag("tab-card-${first.id}"))
                val card = compose.onNodeWithTag("tab-preview-${first.id}").fetchSemanticsNode().boundsInRoot
                compose.mainClock.autoAdvance = false
                compose.onNodeWithTag("tab-title-${first.id}").performClick()
                compose.mainClock.advanceTimeBy(80)
                main {
                    assertSame(session, first.session)
                    assertEquals(first.id, app.activeTabOrNull()?.id)
                    val host = sheet(activity)
                    val frame = requireNotNull(host.pageCardFrame) { "cache=${com.flowlynx.browser.tabs.TabPreviewCache.hasPreview(first.id)}, bounds=${TabsSheet::class.java.getDeclaredField("previewBounds").apply { isAccessible = true }.get(host)}, alpha=${host.contentAlphaValue}" }
                    assertTrue("Reverse transition starts at the selected card", frame.width >= card.width)
                    assertTrue(host.pageCardRunning)
                    assertEquals("${firstPage.base}/first", first.currentUrl)
                }
                captureCandySurface("selected-page-midpoint")
                compose.mainClock.advanceTimeBy(400)
                compose.mainClock.autoAdvance = true
                compose.waitUntil(5000) { var gone = false; main { gone = activity.supportFragmentManager.findFragmentByTag("TabsSheet") == null }; gone }
                main { assertSame(session, first.session); assertEquals(first.id, app.activeTabOrNull()?.id); activity.onTabsClick() }
                compose.waitUntil(5000) { compose.onAllNodesWithText("Reading transition").fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithContentDescription("Search tabs in current workspace").performTextInput("Second reading page")
                compose.onNodeWithTag("tab-card-${first.id}").assertDoesNotExist()
                compose.mainClock.autoAdvance = false
                lateinit var filteredHost: TabsSheet
                main {
                    filteredHost = sheet(activity)
                    assertTrue(com.flowlynx.browser.tabs.TabPreviewCache.hasPreview(first.id))
                    filteredHost.requireDialog().cancel()
                }
                compose.mainClock.advanceTimeBy(64)
                main { assertNull("Hidden active card must not supply stale exit geometry", filteredHost.pageCardFrame) }
                compose.mainClock.autoAdvance = true
                compose.waitUntil(5000) { var gone = false; main { gone = activity.supportFragmentManager.findFragmentByTag("TabsSheet") == null }; gone }
            } finally { compose.mainClock.autoAdvance = true; cleanup(activity, fixtureIds) }
        } }
    }

    /** Same synthetic RAM preview on both application revisions; phase only gates new assertions. */
    @Test fun previewLedCardCapture_recordsComparableGeometry() {
        val activity = launch(); val app = activity.application as FlowlynxApp
        val phase = InstrumentationRegistry.getArguments().getString("previewCardPhase", "after")
        try {
            lateinit var tab: Tab
            main {
                val ws = app.createWorkspace("Field notes collection", "●"); fixtureIds.add(ws.id)
                tab = app.createTab().apply { title = "Field notes"; currentUrl = "https://fixture.example/notes" }
                // Geometry fixture: an opened resident session without navigation
                // delegates keeps unrelated document callbacks from retiring its image.
                tab.session = org.mozilla.geckoview.GeckoSession(
                    org.mozilla.geckoview.GeckoSessionSettings.Builder().contextId(ws.id.toString()).build(),
                ).apply { open(app.runtime); setActive(false) }
                (activity.supportFragmentManager.findFragmentById(com.flowlynx.R.id.toolbar_fragment) as com.flowlynx.browser.toolbar.ToolbarFragment).cancelExpandedInput()
                activity.onTabsClick()
            }
            compose.waitUntil(10000) {
                var ready = false
                main {
                    val host = activity.supportFragmentManager.findFragmentByTag("TabsSheet") as? TabsSheet
                    ready = host != null && host.contentAlphaValue == 1f && !host.pageCardRunning
                }
                ready
            }
            // Publish after entry/initial-document callbacks so comparison captures
            // prove the same synthetic image is visible, rather than a fallback.
            main {
                tab.title = "Field notes"
                tab.currentUrl = "https://fixture.example/notes"
                val bitmap = android.graphics.Bitmap.createBitmap(600, 1000, android.graphics.Bitmap.Config.ARGB_8888)
                android.graphics.Canvas(bitmap).apply {
                    drawColor(android.graphics.Color.rgb(251, 250, 246))
                    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(41, 46, 48); textSize = 42f }
                    drawText("Make room for curiosity.", 24f, 96f, paint)
                    paint.color = android.graphics.Color.rgb(219, 228, 218)
                    drawRect(24f, 144f, 576f, 500f, paint)
                }
                assertTrue(com.flowlynx.browser.tabs.TabPreviewCache.putOnDeactivate(tab.id, bitmap, false))
                assertSame(bitmap, com.flowlynx.browser.tabs.TabPreviewCache.get(tab.id))
                sheet(activity).refreshOwnedState()
            }
            compose.onNodeWithContentDescription("Page preview for fixture.example", useUnmergedTree = true).assertExists()
            compose.onNodeWithText("Preview unavailable").assertDoesNotExist()
            val previewNode = compose.onNodeWithTag("tab-preview-${tab.id}")
            compose.onNodeWithTag("tab-title-${tab.id}").performScrollTo()
            fun bounds(node: SemanticsNodeInteraction): androidx.compose.ui.geometry.Rect {
                val value = node.fetchSemanticsNode()
                return androidx.compose.ui.geometry.Rect(value.positionInRoot, androidx.compose.ui.geometry.Size(value.size.width.toFloat(), value.size.height.toFloat()))
            }
            val card = bounds(compose.onNodeWithTag("tab-card-${tab.id}"))
            val preview = bounds(previewNode)
            val title = bounds(compose.onNodeWithTag("tab-title-${tab.id}"))
            val menu = bounds(compose.onNodeWithContentDescription("Actions for tab Field notes"))
            val close = bounds(compose.onNodeWithContentDescription("Close tab Field notes"))
            fun rect(rect: androidx.compose.ui.geometry.Rect) = org.json.JSONArray(listOf(rect.left, rect.top, rect.right, rect.bottom))
            val metrics = org.json.JSONObject().apply {
                put("phase", phase); put("density", activity.resources.displayMetrics.density)
                put("fontScale", activity.resources.configuration.fontScale)
                put("widthDp", activity.resources.configuration.screenWidthDp)
                put("rtl", activity.resources.configuration.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL)
                put("card", rect(card)); put("preview", rect(preview)); put("title", rect(title))
                put("menu", rect(menu)); put("close", rect(close)); put("previewArea", preview.width * preview.height)
            }
            java.io.File(instrumentation.targetContext.cacheDir, "preview-card-metrics.json").writeText(metrics.toString(2))
            captureCandySurface("preview-card")
            val minimum = 48f * activity.resources.displayMetrics.density
            for (control in if (phase == "baseline") emptyList() else listOf(menu, close)) {
                assertTrue("48dp control width", control.width >= minimum - 1f)
                assertTrue("48dp control height", control.height >= minimum - 1f)
            }
            assertFalse(title.overlaps(menu)); assertFalse(title.overlaps(close))
            if (phase != "baseline") {
                compose.onNodeWithText("Active", substring = false).assertDoesNotExist()
                compose.onNodeWithTag("tab-current-${tab.id}", useUnmergedTree = true).assertExists()
                compose.onNodeWithTag("tab-status-${tab.id}").assertDoesNotExist()
                compose.onAllNodesWithText("fixture.example", useUnmergedTree = true).assertCountEquals(1)
                previewNode.assertIsSelected().assert(hasContentDescription("Active", substring = true))
            }
        } finally { cleanup(activity, fixtureIds) }
    }

    @Test fun cardTitleAndControlsAlignWithoutOverlappingAtCurrentFontScale() {
        val activity = launch(); val app = activity.application as FlowlynxApp
        try {
            lateinit var tab: Tab
            main {
                fixtureIds.add(app.createWorkspace("Title alignment", "●").id)
                tab = app.createTab().apply { title = "A thoughtful reading list with a long page title" }
                activity.onTabsClick()
            }
            compose.onNodeWithTag("tab-title-${tab.id}").performScrollTo()
            val identity = compose.onNodeWithTag("tab-identity-${tab.id}").fetchSemanticsNode().boundsInRoot
            val title = compose.onNodeWithTag("tab-label-${tab.id}", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val menu = compose.onNodeWithContentDescription("Actions for tab ${tab.title}").fetchSemanticsNode().boundsInRoot
            val close = compose.onNodeWithContentDescription("Close tab ${tab.title}").fetchSemanticsNode().boundsInRoot
            val card = compose.onNodeWithTag("tab-card-${tab.id}").fetchSemanticsNode().boundsInRoot
            assertFalse("Title must not overlap actions", title.overlaps(menu))
            assertFalse("Title must not overlap close", title.overlaps(close))
            assertFalse("Identity must not overlap actions", identity.overlaps(menu))
            assertFalse("Identity must not overlap close", identity.overlaps(close))
            assertTrue(identity.left >= card.left)
            assertTrue(identity.right <= card.right)
            val rtl = activity.resources.configuration.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL
            assertTrue(if (rtl) close.right <= menu.left + 1f else menu.right <= close.left + 1f)
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithTag("tab-label-${tab.id}", useUnmergedTree = true)
                .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(layouts) }
            assertTrue("Title preserves its two-line limit", layouts.single().lineCount <= 2)
            if (activity.resources.configuration.fontScale < 1.5f) {
                assertEquals("Identity and actions share vertical center", menu.center.y, identity.center.y, 2f)
                assertEquals(menu.center.y, close.center.y, 2f)
            }
        } finally { cleanup(activity, fixtureIds) }
    }

    @Test fun previewLedIdentityKeepsCurrentAndBatchCuesDistinctWithoutRepeatingDomain() {
        val activity = launch(); val app = activity.application as FlowlynxApp
        try {
            lateinit var tab: Tab; lateinit var other: Tab
            main {
                val ws = app.createWorkspace("Identity cues", "●"); fixtureIds.add(ws.id)
                tab = app.createTab().apply { title = ""; currentUrl = "https://identity.example/" }
                tab.session = app.createNewSession(ws.id, tab)
                other = Tab(title = "Other identity", currentUrl = "https://other.example/")
                ws.tabs.add(other)
                activity.onTabsClick()
            }
            compose.onAllNodesWithText("identity.example", useUnmergedTree = true).assertCountEquals(1)
            compose.onNodeWithTag("tab-current-${tab.id}", useUnmergedTree = true).assertExists()
            compose.onNodeWithTag("tab-batch-${tab.id}", useUnmergedTree = true).assertDoesNotExist()
            compose.onNodeWithTag("tab-preview-${tab.id}").assertIsSelected()
            overviewMore(); compose.onNodeWithText("Select / Batch Move").performClick()
            compose.onNodeWithTag("tab-preview-${tab.id}").assertIsNotSelected()
            compose.onNodeWithTag("tab-current-${tab.id}", useUnmergedTree = true).assertExists()
            compose.onNodeWithTag("tab-batch-${tab.id}", useUnmergedTree = true).assertDoesNotExist()
            compose.onNodeWithTag("tab-title-${tab.id}").performScrollTo().performClick()
            compose.onNodeWithTag("tab-current-${tab.id}", useUnmergedTree = true)
                .assert(hasContentDescription("Current tab"))
            compose.onNodeWithTag("tab-batch-${tab.id}", useUnmergedTree = true)
                .assert(hasContentDescription("Selected for batch"))
            compose.onNodeWithTag("tab-preview-${tab.id}").assertIsSelected()
            captureCandySurface("preview-card-batch")
            compose.onNodeWithTag("tab-title-${tab.id}").performClick()
            val cards = compose.onNodeWithTag("compact-tab-cards")
            cards.performScrollToNode(hasText("Other identity"))
            compose.onNodeWithTag("tab-title-${other.id}").performScrollTo().performClick()
            compose.onNodeWithTag("tab-preview-${other.id}").assertIsSelected()
            compose.onNodeWithTag("tab-batch-${other.id}", useUnmergedTree = true).assertExists()
            compose.onNodeWithTag("tab-current-${other.id}", useUnmergedTree = true).assertDoesNotExist()
            cards.performScrollToNode(hasText("identity.example"))
            compose.onNodeWithTag("tab-preview-${tab.id}").assertIsNotSelected()
            compose.onNodeWithTag("tab-current-${tab.id}", useUnmergedTree = true).assertExists()
            compose.onNodeWithTag("tab-batch-${tab.id}", useUnmergedTree = true).assertDoesNotExist()
            main { assertEquals(tab.id, app.activeTabOrNull()?.id); assertNotNull(tab.session) }
        } finally { cleanup(activity, fixtureIds) }
    }

    @Test fun exceptionalCardStatusesKeepActionsAndRetryInFlightDisabled() {
        val activity = launch(); val app = activity.application as FlowlynxApp
        try {
            lateinit var tab: Tab
            main {
                val ws = app.createWorkspace("Exceptional cards", "●"); fixtureIds.add(ws.id)
                tab = app.createTab().apply { title = "Status card"; currentUrl = "https://status.example/"; loadFailed = true; retryInFlight = true }
                tab.session = app.createNewSession(ws.id, tab)
                activity.onTabsClick()
            }
            val retry = compose.onNodeWithContentDescription("Retry tab Status card")
            retry.performScrollTo().assertIsNotEnabled()
            compose.onNodeWithText("Couldn't load").assertExists()
            compose.onNodeWithTag("tab-preview-${tab.id}").assert(hasContentDescription("Couldn't load", substring = true))
            captureCandySurface("preview-card-error")
            fun update(block: () -> Unit) { main { block(); sheet(activity).refreshOwnedState() }; compose.waitForIdle() }
            update { tab.retryInFlight = false }
            retry.assertIsEnabled()
            update { tab.loadFailed = false; tab.isReloading = true }
            compose.onNodeWithText("Reloading").assertExists(); retry.assertDoesNotExist()
            for (status in listOf("Tab crashed", "This page could not be restored", "Certificate blocked")) {
                update {
                    tab.isReloading = false; tab.isCrashed = status == "Tab crashed"
                    tab.restoreFailed = status == "This page could not be restored"; tab.certBlocked = status == "Certificate blocked"
                }
                compose.onNodeWithText(status).assertExists()
                compose.onNodeWithContentDescription("Open to recover tab Status card").performScrollTo().assertIsEnabled()
                compose.onNodeWithTag("tab-preview-${tab.id}").assert(hasContentDescription(status, substring = true))
            }
            update {
                tab.certBlocked = false; tab.session?.close(); tab.session = null
                tab.recoveryQuality = com.flowlynx.browser.recovery.RecoveryQuality.CHECKPOINT
            }
            compose.onNodeWithText("Suspended").assertExists()
            update { tab.recoveryQuality = com.flowlynx.browser.recovery.RecoveryQuality.RELOAD_ONLY }
            compose.onNodeWithText("Will reload").assertExists()
        } finally { cleanup(activity, fixtureIds) }
    }

    @Test fun approvedSurfaces_keepLoadedCanvasClearAndUseCurrentTheme() {
        DuplicatePage("<html><head><title>Field notes</title><meta name='viewport' content='width=device-width,initial-scale=1'></head><body style='background:#fbfaf6;color:#292e30;padding:28px;font-family:serif'><small>FIELD NOTES</small><h1 style='font-size:36px'>Make room for curiosity.</h1><div style='height:180px;background:#dbe4da;border-radius:16px'></div><p>A local page for visual verification.</p></body></html>").use { page ->
        val activity = launch(); val app = activity.application as FlowlynxApp
        try {
            lateinit var tab: Tab
            main {
                val ws = app.createWorkspace("Class Prep", "📚"); fixtureIds.add(ws.id)
                tab = app.createTab()
                activity.onGoCLicked("${page.base}/notes")
            }
            compose.waitUntil(20000) { var ready = false; main { ready = tab.title == "Field notes" && tab.previewDocumentReady }; ready }
            // Page-stop and UI idle are separate from the compositor's next frame.
            instrumentation.waitForIdleSync()
            Thread.sleep(350)
            main {
                (activity.supportFragmentManager.findFragmentById(com.flowlynx.R.id.toolbar_fragment) as com.flowlynx.browser.toolbar.ToolbarFragment).cancelExpandedInput()
                // A delayed empty callback must not put guidance back above a live document.
                activity.onEmptyRecoveryChanged(true)
                assertEquals(android.view.View.GONE, activity.findViewById<android.view.View>(com.flowlynx.R.id.empty_recovery_card).visibility)
                val page = activity.findViewById<android.view.View>(com.flowlynx.R.id.my_geckoview)
                val location = IntArray(2); page.getLocationOnScreen(location)
                val inset = androidx.core.view.ViewCompat.getRootWindowInsets(activity.window.decorView)!!.getInsets(androidx.core.view.WindowInsetsCompat.Type.statusBars()).top
                assertTrue("Web content respects status bar", location[1] >= inset)
            }
            compose.onNodeWithText("Search or enter an address below.").assertDoesNotExist()
            compose.waitUntil(10000) {
                val pixels = instrumentation.uiAutomation.takeScreenshot()
                val painted = pixels != null && (pixels.getPixel(pixels.width/2, pixels.height*3/4) and 0xFFFFFF) == 0xFBFAF6
                pixels?.recycle()
                painted
            }
            val theme = if (activity.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES) "dark" else "light"
            captureCandySurface("browse-$theme")
            main { activity.onTabsClick() }
            compose.waitUntil(5000) { compose.onAllNodesWithText("Class Prep").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Class Prep").assertIsDisplayed()
            compose.onNodeWithText("Duplicate").assertDoesNotExist()
            compose.onNodeWithText("Move earlier").assertDoesNotExist()
            compose.onNodeWithText("New tab").performScrollTo().assertIsDisplayed()
            compose.waitUntil(10000) {
                var captured = false
                main { captured = com.flowlynx.browser.tabs.TabPreviewCache.get(tab.id) != null }
                captured
            }
            compose.onNodeWithContentDescription("Page preview for 127.0.0.1").assertIsDisplayed()
            compose.onNodeWithText("Preview unavailable").assertDoesNotExist()
            // Check the page's top padding inside the measured image, independent
            // of sheet width, heading wrapping, and the decorative page block.
            compose.waitUntil(5000) { var ready = false; main { ready = sheet(activity).contentAlphaValue == 1f && !sheet(activity).pageCardRunning }; ready }
            compose.waitUntil(10000) {
                val bounds = compose.onNodeWithContentDescription("Page preview for 127.0.0.1").fetchSemanticsNode().boundsInWindow
                val origin = IntArray(2)
                main { sheet(activity).requireDialog().window!!.decorView.getLocationOnScreen(origin) }
                val pixels = instrumentation.uiAutomation.takeScreenshot()
                val x = (origin[0] + bounds.left + 8).toInt()
                val y = (origin[1] + bounds.top + 8).toInt()
                val painted = pixels != null && x in 0 until pixels.width && y in 0 until pixels.height &&
                    (pixels.getPixel(x, y) and 0xFFFFFF) == 0xFBFAF6
                pixels?.recycle()
                painted
            }
            captureCandySurface("overview-$theme")
            main { (activity.supportFragmentManager.findFragmentByTag("TabsSheet") as TabsSheet).dismissNow(); activity.onMenuClick() }
            compose.onNodeWithText("Quick actions").assertIsDisplayed()
            compose.onNodeWithText("Site settings").assertExists()
            captureCandySurface("menu-$theme")
            compose.onNodeWithText("Settings", substring = false).performClick()
            compose.onNodeWithText("Search & Link Handling").assertIsDisplayed()
            compose.onNodeWithText("Navigation & Controls").assertIsDisplayed()
            captureCandySurface("settings-$theme")
        } finally { cleanup(activity, fixtureIds) }
        }
    }

    @Test fun workspaceOverviewReplacementNeverExposesLivePageOutsideCards() {
        DuplicatePage("<html><head><title>Opaque transition fixture</title><meta name='viewport' content='width=device-width,initial-scale=1'></head><body style='margin:0;background:#ff00ff;min-height:4000px'>Controlled transition page</body></html>").use { page ->
            val activity = launch(); val app = activity.application as FlowlynxApp
            val watching = java.util.concurrent.atomic.AtomicBoolean(false)
            val frames = java.util.concurrent.atomic.AtomicInteger(0)
            val leaks = java.util.concurrent.atomic.AtomicInteger(0)
            val samplerFailure = java.util.concurrent.atomic.AtomicReference<Throwable?>(null)
            val firstFrame = java.util.concurrent.CountDownLatch(1)
            val animationKeys = listOf("window_animation_scale", "transition_animation_scale", "animator_duration_scale")
            val priorScales = animationKeys.associateWith { android.provider.Settings.Global.getFloat(activity.contentResolver, it, 1f) }
            fun setScales(scales: Map<String, Float>) {
                scales.forEach { (key, value) ->
                    android.os.ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand("settings put global $key $value"))
                        .use { it.readBytes() }
                }
            }
            var watcher: Thread? = null
            fun hasPagePixels(bitmap: android.graphics.Bitmap): Boolean {
                for (x in listOf(bitmap.width / 100, bitmap.width * 3 / 100, bitmap.width * 97 / 100, bitmap.width * 99 / 100)) {
                    for (y in listOf(25, 40, 55, 70).map { bitmap.height * it / 100 }) {
                        val pixel = bitmap.getPixel(x, y)
                        val red = android.graphics.Color.red(pixel); val green = android.graphics.Color.green(pixel); val blue = android.graphics.Color.blue(pixel)
                        if (minOf(red, blue) > 32 && green * 3 < minOf(red, blue)) return true
                    }
                }
                return false
            }
            try {
                setScales(animationKeys.associateWith { 1f })
                animationKeys.forEach { assertEquals(1f, android.provider.Settings.Global.getFloat(activity.contentResolver, it), 0f) }
                main { assertTrue("Screenshot fixture must contain only standard workspaces", app.workspaces.none { it.isPrivate }) }
                lateinit var loaded: Workspace; lateinit var empty: Workspace; lateinit var tab: Tab
                main {
                    empty = app.createWorkspace("Empty transition $fixtureSuffix", "○"); fixtureIds.add(empty.id)
                    loaded = app.createWorkspace("Loaded transition $fixtureSuffix", "●"); fixtureIds.add(loaded.id)
                    tab = app.createTab(); activity.onGoCLicked("${page.base}/transition")
                }
                compose.waitUntil(20000) { var ready = false; main { ready = tab.title == "Opaque transition fixture" && tab.previewDocumentReady }; ready }
                val session = tab.session
                compose.waitUntil(10000) {
                    val bitmap = instrumentation.uiAutomation.takeScreenshot()
                    val ready = bitmap != null && hasPagePixels(bitmap); bitmap?.recycle(); ready
                }
                main { activity.onTabsClick() }
                compose.onNodeWithText(loaded.name, substring = false).assertIsDisplayed()
                lateinit var overview: TabsSheet; lateinit var overviewWindow: android.view.Window
                main { overview = sheet(activity); overviewWindow = overview.requireDialog().window!! }
                compose.waitUntil(10000) {
                    val bitmap = instrumentation.uiAutomation.takeScreenshot()
                    val ready = bitmap != null && !hasPagePixels(bitmap); bitmap?.recycle(); ready
                }
                watching.set(true)
                watcher = Thread {
                    try {
                        while (watching.get()) {
                            val bitmap = instrumentation.uiAutomation.takeScreenshot() ?: continue
                            try {
                                frames.incrementAndGet()
                                if (hasPagePixels(bitmap)) {
                                    if (leaks.incrementAndGet() == 1) java.io.File(instrumentation.targetContext.cacheDir, "overview-transition-leak.png")
                                        .outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                                }
                                firstFrame.countDown()
                            } finally { bitmap.recycle() }
                        }
                    } catch (failure: Throwable) {
                        samplerFailure.set(failure); watching.set(false); firstFrame.countDown()
                    }
                }.apply { isDaemon = true; start() }
                assertTrue("Frame sampler must be ready before the first replacement", firstFrame.await(10, java.util.concurrent.TimeUnit.SECONDS))
                samplerFailure.get()?.let { throw AssertionError("Frame sampler failed", it) }
                repeat(4) { index ->
                    val before = frames.get()
                    val destination = if (index % 2 == 0) empty else loaded
                    compose.onNodeWithContentDescription(workspaceCount(destination.name, destination.visibleCount())).performClick()
                    compose.onNodeWithText(destination.name, substring = false).assertIsDisplayed()
                    main { assertSame("Workspace switches keep one overview", overview, sheet(activity)); assertSame(overviewWindow, sheet(activity).requireDialog().window) }
                    // Capture real presentation frames between input events, with OS animations enabled.
                    Thread.sleep(180)
                    samplerFailure.get()?.let { throw AssertionError("Frame sampler failed", it) }
                    assertTrue("Each replacement must have presented-frame samples", frames.get() > before)
                    instrumentation.sendStatus(2, android.os.Bundle().apply {
                        putInt("transitionIndex", index); putInt("transitionFrames", frames.get() - before)
                    })
                }
                watching.set(false); watcher.join(3000)
                assertFalse("Frame sampler must terminate", watcher.isAlive)
                samplerFailure.get()?.let { throw AssertionError("Frame sampler failed", it) }
                assertTrue("Must inspect presented frames", frames.get() >= 4)
                assertEquals("The live document must never appear outside its preview during overview replacement", 0, leaks.get())
                main {
                    assertEquals("Overview window transitions are deferred", 0, sheet(activity).dialog!!.window!!.attributes.windowAnimations)
                }
                androidx.test.espresso.Espresso.pressBack()
                compose.waitUntil(10000) {
                    var uncovered = false
                    main { uncovered = activity.supportFragmentManager.findFragmentByTag("TabsSheet") == null &&
                        activity.findViewById<android.view.ViewGroup>(com.flowlynx.R.id.root_horizontal)
                            .findViewWithTag<android.view.View>("overview-backdrop").visibility == android.view.View.GONE }
                    val bitmap = if (uncovered) instrumentation.uiAutomation.takeScreenshot() else null
                    val ready = bitmap != null && hasPagePixels(bitmap); bitmap?.recycle(); ready
                }
                main {
                    assertSame(session, tab.session); assertEquals("${page.base}/transition", tab.currentUrl); assertSame(tab, app.activeTabOrNull())
                    assertEquals(android.view.View.GONE, activity.findViewById<android.view.ViewGroup>(com.flowlynx.R.id.root_horizontal)
                        .findViewWithTag<android.view.View>("overview-backdrop").visibility)
                }
            } finally {
                watching.set(false); watcher?.join(3000)
                try { cleanup(activity, fixtureIds) } finally { setScales(priorScales) }
            }
        }
    }

    @Test fun workspaceMotionKeepsWindowAndRejectsOutgoingActions() {
        val activity = launch(); val app = activity.application as FlowlynxApp
        val keys = listOf("window_animation_scale", "transition_animation_scale", "animator_duration_scale")
        val prior = keys.associateWith { android.provider.Settings.Global.getFloat(activity.contentResolver, it, 1f) }
        fun setScales(values: Map<String, Float>) {
            values.forEach { (key, value) -> android.os.ParcelFileDescriptor.AutoCloseInputStream(
                instrumentation.uiAutomation.executeShellCommand("settings put global $key $value")).use { it.readBytes() } }
        }
        try {
            setScales(keys.associateWith { 1f })
            lateinit var source: Workspace; lateinit var destination: Workspace; lateinit var tab: Tab
            main {
                destination = app.createWorkspace("Motion destination $fixtureSuffix", "○"); fixtureIds.add(destination.id)
                source = app.createWorkspace("Motion source $fixtureSuffix", "●"); fixtureIds.add(source.id)
                tab = app.createTab(); tab.title = "Motion source card"
                activity.onTabsClick()
            }
            compose.waitForIdle()
            val staleClose = compose.onNodeWithContentDescription("Close tab Motion source card").fetchSemanticsNode()
                .config[androidx.compose.ui.semantics.SemanticsActions.OnClick].action!!
            val staleNew = compose.onNodeWithText("New tab", substring = false).fetchSemanticsNode()
                .config[androidx.compose.ui.semantics.SemanticsActions.OnClick].action!!
            val staleWorkspace = compose.onNodeWithContentDescription(workspaceCount(source.name, 1)).fetchSemanticsNode()
                .config[androidx.compose.ui.semantics.SemanticsActions.OnClick].action!!
            cardMenu("Motion source card")
            val staleMove = compose.onNodeWithContentDescription("Move tab Motion source card").fetchSemanticsNode()
                .config[androidx.compose.ui.semantics.SemanticsActions.OnClick].action!!
            val stalePin = compose.onNodeWithContentDescription("Pin tab Motion source card").fetchSemanticsNode()
                .config[androidx.compose.ui.semantics.SemanticsActions.OnClick].action!!
            instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            compose.waitForIdle()
            val selectDestination = compose.onNodeWithContentDescription(workspaceCount(destination.name, 0)).fetchSemanticsNode()
                .config[androidx.compose.ui.semantics.SemanticsActions.OnClick].action!!
            lateinit var host: TabsSheet; lateinit var window: android.view.Window
            main { host = sheet(activity); window = host.requireDialog().window!! }
            compose.mainClock.autoAdvance = false
            main { assertTrue(selectDestination()) }
            compose.mainClock.advanceTimeByFrame()
            compose.mainClock.advanceTimeBy(70)
            compose.waitForIdle()
            captureCandySurface("workspace-motion-midpoint")
            compose.onNodeWithText("Motion source card", substring = false).assertDoesNotExist()
            main {
                assertSame(host, sheet(activity)); assertSame(window, host.requireDialog().window)
                assertEquals(destination.id, host.workspaceId)
                assertTrue("Workspace content has an intermediate animated state", host.workspaceTransitionRunning)
                assertTrue(staleClose()); assertTrue(staleNew()); assertTrue(staleWorkspace()); assertTrue(staleMove()); assertTrue(stalePin())
                assertTrue(source.tabs.any { it === tab }); assertEquals(0, app.pendingDismissCount())
                assertFalse(tab.isSharedPinned); assertEquals(0, destination.visibleCount()); assertEquals(destination.id, app.activeWorkspace().id)
                assertNull(activity.supportFragmentManager.findFragmentByTag("MoveDestinationSheet"))
            }
            compose.mainClock.advanceTimeBy(350); compose.waitForIdle()
            main { assertFalse(host.workspaceTransitionRunning) }
            // Reverse after the first transition has actually reached an intermediate frame.
            main { app.switchToWorkspace(app.workspaces.indexOf(source)); activity.onTabsClick() }
            compose.mainClock.advanceTimeByFrame(); compose.mainClock.advanceTimeBy(70); compose.waitForIdle()
            main { assertTrue(host.workspaceTransitionRunning); assertSame(host, sheet(activity)) }
            main { app.switchToWorkspace(app.workspaces.indexOf(destination)); activity.onTabsClick() }
            compose.mainClock.advanceTimeByFrame(); compose.mainClock.advanceTimeBy(70); compose.waitForIdle()
            main { assertTrue(host.workspaceTransitionRunning); assertEquals(destination.id, host.workspaceId); assertTrue(staleClose()) }
            compose.mainClock.advanceTimeBy(350); compose.waitForIdle()
            main { assertSame(host, sheet(activity)); assertEquals(destination.id, host.workspaceId); assertTrue(staleClose()); assertFalse(tab.pendingDismiss) }
            compose.onNodeWithText(destination.name, substring = false).assertIsDisplayed()
            val expandWorkspaces = compose.onNodeWithText("All workspaces", substring = false).fetchSemanticsNode()
                .config[androidx.compose.ui.semantics.SemanticsActions.OnClick].action!!
            main { assertTrue(expandWorkspaces()) }
            compose.mainClock.advanceTimeByFrame(); compose.waitForIdle()
            main { assertTrue("Reused content retains the current Back/collapse handler", host.collapseWorkspaceList()) }
            compose.mainClock.advanceTimeByFrame(); compose.waitForIdle()
            compose.mainClock.autoAdvance = true
            setScales(keys.associateWith { if (it == "animator_duration_scale") 0f else 1f })
            main { app.switchToWorkspace(app.workspaces.indexOf(source)); activity.onTabsClick() }
            compose.waitForIdle()
            main { assertSame(host, sheet(activity)); assertEquals(source.id, host.workspaceId); assertFalse(host.workspaceTransitionRunning) }
            setScales(keys.associateWith { if (it == "transition_animation_scale") 0f else 1f })
            main { app.switchToWorkspace(app.workspaces.indexOf(destination)); activity.onTabsClick() }
            compose.waitForIdle()
            main { assertEquals(destination.id, host.workspaceId); assertFalse(host.workspaceTransitionRunning) }
            main {
                val private = app.createPrivateWorkspace("Private motion $fixtureSuffix", "🔒"); fixtureIds.add(private.id)
                activity.onTabsClick()
                assertSame(host, sheet(activity)); assertSame(window, host.requireDialog().window)
                assertEquals(private.id, host.workspaceId)
                assertTrue("Private rebind secures the existing window before rendering", window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_SECURE != 0)
                app.switchToWorkspace(app.workspaces.indexOf(source)); activity.onTabsClick()
                assertTrue("Do not downgrade protection while outgoing content can exist", window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_SECURE != 0)
            }
            androidx.test.espresso.Espresso.pressBack()
            compose.waitUntil(5000) { var gone = false; main { gone = activity.supportFragmentManager.findFragmentByTag("TabsSheet") == null }; gone }
        } finally {
            compose.mainClock.autoAdvance = true
            try { cleanup(activity, fixtureIds) } finally { setScales(prior) }
        }
    }

    @Test fun missingPreviewOverviewFallsBackToFadeScaleWithoutHeroSnapshot() {
        val activity = launch(); val app = activity.application as FlowlynxApp
        val keys = listOf("window_animation_scale", "transition_animation_scale", "animator_duration_scale")
        val prior = keys.associateWith { android.provider.Settings.Global.getFloat(activity.contentResolver, it, 1f) }
        fun setScales(values: Map<String, Float>) {
            values.forEach { (key, value) ->
                android.os.ParcelFileDescriptor.AutoCloseInputStream(
                    instrumentation.uiAutomation.executeShellCommand("settings put global $key $value"),
                ).use { it.readBytes() }
            }
        }
        try {
            setScales(keys.associateWith { 1f })
            lateinit var tab: Tab
            main {
                fixtureIds.add(app.createWorkspace("No preview fallback $fixtureSuffix", "○").id)
                tab = app.createTab()
                (activity.supportFragmentManager.findFragmentById(com.flowlynx.R.id.toolbar_fragment)
                    as com.flowlynx.browser.toolbar.ToolbarFragment).cancelExpandedInput()
                activity.onTabsClick()
            }
            compose.waitUntil(10000) {
                var ready = false
                main { ready = activity.supportFragmentManager.findFragmentByTag("TabsSheet") is TabsSheet }
                ready
            }
            val host = sheet(activity)
            main {
                assertFalse("missing preview is never an externally controlled scrub", host.isScrubControlled)
                assertNull("no preview means no hero snapshot frame", host.pageCardFrame)
                assertFalse("no preview means no hero snapshot overlay", host.pageCardRunning)
            }
            compose.waitUntil(10000) { host.contentAlphaValue == 1f && !host.pageCardRunning }
            main {
                assertFalse("settled fallback clears scrub control", host.isScrubControlled)
                assertNull(host.pageCardFrame)
                assertSame(tab, app.activeTabOrNull())
                host.dismissNow()
            }
            compose.waitUntil(5000) {
                var gone = false
                main { gone = activity.supportFragmentManager.findFragmentByTag("TabsSheet") == null }
                gone
            }
        } finally {
            compose.waitForIdle()
            try { cleanup(activity, fixtureIds) } finally { setScales(prior) }
        }
    }

    @Test fun wideSideSheetKeepsNonHeroFadeScaleEvenWithHealthyPreview() {
        val activity = launch(); val app = activity.application as FlowlynxApp
        val widthDp = activity.resources.configuration.screenWidthDp
        lateinit var tab: Tab
        var session: org.mozilla.geckoview.GeckoSession? = null
        try {
            org.junit.Assume.assumeTrue("Wide side-sheet fallback requires a wide window", widthDp >= 600)
            main {
                val ws = app.createWorkspace("Wide hero fallback $fixtureSuffix", "○"); fixtureIds.add(ws.id)
                tab = app.createTab().apply {
                    title = "Wide fallback card"; currentUrl = "https://fixture.example/wide"; previewDocumentReady = true
                }
                session = org.mozilla.geckoview.GeckoSession(
                    org.mozilla.geckoview.GeckoSessionSettings.Builder().contextId(ws.id.toString()).build(),
                ).apply { open(app.runtime); setActive(false) }
                tab.session = session
                val bitmap = android.graphics.Bitmap.createBitmap(600, 1000, android.graphics.Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(android.graphics.Color.rgb(205, 224, 206))
                assertTrue(com.flowlynx.browser.tabs.TabPreviewCache.putOnDeactivate(tab.id, bitmap, false))
                (activity.supportFragmentManager.findFragmentById(com.flowlynx.R.id.toolbar_fragment)
                    as com.flowlynx.browser.toolbar.ToolbarFragment).cancelExpandedInput()
                activity.onTabsClick()
            }
            compose.waitUntil(10000) {
                var ready = false
                main { ready = activity.supportFragmentManager.findFragmentByTag("TabsSheet") is TabsSheet }
                ready
            }
            val host = sheet(activity)
            compose.waitUntil(10000) { host.contentAlphaValue == 1f && !host.pageCardRunning }
            main {
                assertTrue("fixture must be a wide side sheet", TabsSheet.isWideLayout(widthDp))
                assertFalse("wide side sheet is non-hero fade/scale fallback", host.isScrubControlled)
                assertNull("wide side sheet must not draw a full-page hero snapshot", host.pageCardFrame)
                assertFalse("wide side sheet must not run hero overlay", host.pageCardRunning)
                assertEquals(1f, host.contentAlphaValue, 0f)
                assertFalse("wide fallback settles without scrub control", host.isScrubControlled)
                assertSame(tab, app.activeTabOrNull())
                assertSame(session, tab.session)
                host.dismissNow()
            }
            compose.waitUntil(5000) {
                var gone = false
                main { gone = activity.supportFragmentManager.findFragmentByTag("TabsSheet") == null }
                gone
            }
        } finally {
            try { session?.close() } catch (_: Exception) { }
            compose.waitForIdle()
            cleanup(activity, fixtureIds)
        }
    }

    @Test fun overviewCancellationDuringEntryIsContinuousAndHonorsLiveReducedMotion() {
        val activity = launch(); val app = activity.application as FlowlynxApp
        val keys = listOf("window_animation_scale", "transition_animation_scale", "animator_duration_scale")
        val prior = keys.associateWith { android.provider.Settings.Global.getFloat(activity.contentResolver, it, 1f) }
        fun scales(animator: Float, transition: Float) {
            val requested = keys.associateWith { key -> when (key) {
                "animator_duration_scale" -> animator; "transition_animation_scale" -> transition; else -> 1f
            } }
            val pending = java.util.concurrent.ConcurrentHashMap.newKeySet<String>().apply {
                addAll(requested.filter { (key, value) -> android.provider.Settings.Global.getFloat(activity.contentResolver, key, 1f) != value }.keys)
            }
            val delivered = java.util.concurrent.CountDownLatch(pending.size)
            val observer = object : android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean, uri: android.net.Uri?) {
                    val key = uri?.lastPathSegment ?: return
                    if (pending.remove(key)) delivered.countDown()
                }
            }
            pending.toList().forEach { activity.contentResolver.registerContentObserver(android.provider.Settings.Global.getUriFor(it), false, observer) }
            try {
                requested.forEach { (key, value) -> android.os.ParcelFileDescriptor.AutoCloseInputStream(
                    instrumentation.uiAutomation.executeShellCommand("settings put global $key $value")).use { it.readBytes() } }
                assertTrue("Settings notifications must arrive before advancing the paused frame clock", delivered.await(5, java.util.concurrent.TimeUnit.SECONDS))
                instrumentation.waitForIdleSync()
            } finally { activity.contentResolver.unregisterContentObserver(observer) }
        }
        try {
            scales(1f, 1f)
            compose.mainClock.autoAdvance = false
            main { val ws = app.createWorkspace("Entry motion $fixtureSuffix", "●"); fixtureIds.add(ws.id); app.createTab(); activity.onTabsClick() }
            compose.mainClock.advanceTimeByFrame(); compose.mainClock.advanceTimeBy(70); compose.waitForIdle()
            lateinit var host: TabsSheet; lateinit var window: android.view.Window; var beforeScale = 0f; var beforeAlpha = 0f
            main {
                host = sheet(activity); window = host.requireDialog().window!!
                beforeScale = host.contentScaleValue; beforeAlpha = host.contentAlphaValue
                assertTrue(beforeAlpha > 0f && beforeAlpha < 1f)
                host.requireDialog().cancel()
                assertEquals("Cancellation does not change the current scale", beforeScale, host.contentScaleValue, .0001f)
            }
            compose.mainClock.advanceTimeByFrame(); compose.waitForIdle()
            main {
                assertSame(window, host.requireDialog().window)
                assertTrue("The first exit frame continues rather than jumping scale", host.contentScaleValue - beforeScale in 0f.. .02f)
            }
            compose.mainClock.advanceTimeBy(65); compose.waitForIdle()
            main {
                assertTrue(host.requireDialog().isShowing)
                assertTrue(host.contentAlphaValue < beforeAlpha && host.contentAlphaValue > 0f)
                assertTrue(host.contentScaleValue >= beforeScale)
            }
            scales(0f, 1f)
            instrumentation.waitForIdleSync()
            compose.mainClock.advanceTimeByFrame(); compose.waitForIdle()
            compose.waitUntil(5000) {
                var gone = false; main { gone = activity.supportFragmentManager.findFragmentByTag("TabsSheet") == null }; gone
            }
            // Either reduced-motion signal independently gives a fully presented entry.
            main { activity.onTabsClick() }
            compose.mainClock.advanceTimeByFrame(); compose.waitForIdle()
            main { assertEquals(1f, sheet(activity).contentAlphaValue, 0f); sheet(activity).dismissNow() }
            scales(1f, 0f)
            main { activity.onTabsClick() }
            compose.mainClock.advanceTimeByFrame(); compose.waitForIdle()
            main { assertEquals(1f, sheet(activity).contentAlphaValue, 0f); sheet(activity).requireDialog().cancel() }
            compose.waitForIdle()
            compose.waitUntil(5000) {
                var gone = false; main { gone = activity.supportFragmentManager.findFragmentByTag("TabsSheet") == null }; gone
            }
        } finally {
            compose.mainClock.autoAdvance = true
            try { cleanup(activity, fixtureIds) } finally {
                keys.forEach { key -> android.os.ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand("settings put global $key ${prior.getValue(key)}")).use { it.readBytes() } }
            }
        }
    }

    @Test fun siteChoicesHaveCompleteLabelsAndApplyOnlyTheirCapability() {
        DuplicatePage().use { page ->
            val activity = launch(); val app = activity.application as FlowlynxApp
            try {
                lateinit var ws: Workspace
                main { ws = app.createWorkspace("Site choices", "📂"); fixtureIds.add(ws.id); activity.onGoCLicked("${page.base}/permissions") }
                compose.waitUntil(20000) { var loaded = false; main { loaded = app.activeTabOrNull()?.title == "Duplicate served page" }; loaded }
                main { activity.onSecurityInfoClicked() }
                compose.onNodeWithText("Camera", substring = false).assertExists()
                main { activity.onSecurityInfoClicked() } // Duplicate entry keeps the visible owner live.
                for (capability in com.flowlynx.browser.permissions.SitePermissions.Capability.entries) {
                    val label = com.flowlynx.browser.permissions.SitePermissions.labelFor(capability).replaceFirstChar { it.uppercase() }
                    val labelNode = compose.onNodeWithText(label, substring = false)
                    labelNode.performScrollTo()
                    val layouts = mutableListOf<TextLayoutResult>()
                    labelNode.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(layouts) }
                    assertFalse("Complete capability label", layouts.single().hasVisualOverflow)
                    for ((choice, prior) in listOf("Allow" to "Ask", "Block" to "Allow", "Reset permission" to "Block")) {
                        compose.onNodeWithContentDescription("$label: $prior. Change permission").performScrollTo().performClick()
                        compose.onNodeWithText(choice, substring = false).performClick()
                        val expected = when (choice) {
                            "Allow" -> com.flowlynx.browser.permissions.SitePermissions.Decision.ALLOW
                            "Block" -> com.flowlynx.browser.permissions.SitePermissions.Decision.BLOCK
                            else -> null
                        }
                        compose.waitUntil(5000) { kotlinx.coroutines.runBlocking { app.siteDecisionsFor(ws.id.toString(), page.base, false)[capability] } == expected }
                        val states = kotlinx.coroutines.runBlocking { app.siteDecisionsFor(ws.id.toString(), page.base, false) }
                        assertTrue("Other capabilities remain untouched", states.keys.all { it == capability })
                    }
                }
                val theme = if (activity.resources.configuration.fontScale >= 1.9f) "large-font" else "normal-font"
                captureCandySurface("site-$theme")
            } finally { cleanup(activity, fixtureIds) }
        }
    }

    @Test fun workspaceDraftCancellationFailureAndPrivateFirstFrame_areSafe() {
        val activity = launch(); val app = activity.application as FlowlynxApp
        try {
            main { fixtureIds.add(app.createWorkspace("Draft owner", "📂").id) }
            lateinit var draft: com.flowlynx.browser.workspaces.WorkspaceSheet
            main {
                draft = com.flowlynx.browser.workspaces.WorkspaceSheet(app.workspaces, app.workspaceIndex, {}, {},
                    startCreating = true, onSaveWorkspace = { _, _, _, _, _ -> false })
                draft.showNow(activity.supportFragmentManager, "DraftFixture")
                assertTrue("Secure before entering any draft", draft.requireDialog().window!!.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_SECURE != 0)
            }
            compose.onNodeWithText("Workspace name").performTextInput("Retained draft")
            compose.onNodeWithText("Create", substring = false).performScrollTo().performClick()
            compose.onNodeWithText("Could not save workspace. Your draft is kept. Try again.").assertIsDisplayed()
            compose.onNodeWithText("Workspace name").assertTextContains("Retained draft").assert(
                SemanticsMatcher("backend error is global") { !it.config.contains(androidx.compose.ui.semantics.SemanticsProperties.Error) })
            compose.onNodeWithText("Cancel", substring = false).performScrollTo().performClick()
            main { assertTrue(app.workspaces.none { it.name == "Retained draft" }) }
        } finally {
            main { (activity.supportFragmentManager.findFragmentByTag("DraftFixture") as? androidx.fragment.app.DialogFragment)?.dismissNow() }
            cleanup(activity, fixtureIds)
        }
    }

    @Test fun drawerShowsFullWorkspaceName_andBackForwardNavigateExistingSession() {
        val activity = launch()
        val app = activity.application as FlowlynxApp
        val ids = fixtureIds
        try {
            val name = "Long wrapping workspace browser drawer $fixtureSuffix"
            lateinit var tab: Tab
            main {
                val ws = app.createWorkspace(name, "📂"); ids.add(ws.id)
                tab = app.createTab()
                tab.session = app.createNewSession(ws.id, tab)
                MainActivity::class.java.getDeclaredMethod("attachActiveSession").apply { isAccessible = true }.invoke(activity)
                tab.session!!.loadUri("data:text/html,<html><title>Drawer fixture</title><body>Fixture</body></html>")
            }
            compose.waitUntil(20000) { var ready = false; main { ready = tab.title == "Drawer fixture" }; ready }
            // Two local rendered documents exercise real Gecko history without network requests.
            main { tab.session!!.loadUri("data:text/html,<html><title>Drawer second fixture</title><body>Second fixture</body></html>") }
            compose.waitUntil(10000) { var ready = false; main { ready = app.canGoBack && tab.title == "Drawer second fixture" }; ready }
            val session = tab.session
            main { activity.onMenuClick() }
            compose.onNodeWithText(name, substring = true).assertIsDisplayed()
            compose.onNodeWithContentDescription("Close menu").performClick()
            compose.waitForIdle()
            main { activity.onBackClicked() }
            compose.waitUntil(10000) { var ready = false; main { ready = app.canGoForward && tab.title == "Drawer fixture" }; ready }
            main { assertSame(session, app.activeTabOrNull()?.session); assertEquals(tab.id, app.activeTabOrNull()?.id); activity.onForwardClicked() }
            compose.waitUntil(10000) { var ready = false; main { ready = !app.canGoForward && app.canGoBack && tab.title == "Drawer second fixture" }; ready }
            main { assertSame(session, app.activeTabOrNull()?.session); assertEquals(tab.id, app.activeTabOrNull()?.id) }
        } finally { cleanup(activity, ids) }
    }

    @Test fun dockPillLongPressOpensDirectWorkspaceEditorAndReturnsToOverview() {
        val activity = launch(); val app = activity.application as FlowlynxApp
        try {
            val name = "Dock edit target $fixtureSuffix"
            val renamed = "Dock renamed $fixtureSuffix"
            main {
                fixtureIds.add(app.createWorkspace(name, "📂").id)
                (activity.supportFragmentManager.findFragmentById(com.flowlynx.R.id.toolbar_fragment)
                    as com.flowlynx.browser.toolbar.ToolbarFragment).cancelExpandedInput()
                activity.onTabsClick()
            }
            compose.waitUntil(5000) {
                compose.onAllNodesWithContentDescription(workspaceCount(name, 0)).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag("workspace-dock").assertIsDisplayed()
            compose.onNodeWithTag("workspace-dock-indicator").assertExists()
            compose.onNodeWithContentDescription(workspaceCount(name, 0)).performTouchInput { longClick() }
            compose.waitUntil(5000) {
                compose.onAllNodesWithText("Edit workspace").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("Edit workspace").assertIsDisplayed()
            compose.onNodeWithText("Cancel", substring = false).performScrollTo().performClick()
            compose.waitUntil(5000) {
                activity.supportFragmentManager.findFragmentByTag("WorkspacesSheet") == null &&
                    activity.supportFragmentManager.findFragmentByTag("TabsSheet") != null
            }
            compose.waitUntil(5000) {
                compose.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithContentDescription(workspaceCount(name, 0)).performTouchInput { longClick() }
            compose.waitUntil(5000) {
                compose.onAllNodesWithText("Edit workspace").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("Workspace name").performTextReplacement(renamed)
            compose.onNodeWithText("Save", substring = false).performScrollTo().performClick()
            compose.waitUntil(10000) {
                var saved = false
                main { saved = app.workspaces.any { it.id in fixtureIds && it.name == renamed } }
                saved && activity.supportFragmentManager.findFragmentByTag("WorkspacesSheet") == null &&
                    activity.supportFragmentManager.findFragmentByTag("TabsSheet") != null
            }
            compose.waitUntil(5000) {
                compose.onAllNodesWithText(renamed).fetchSemanticsNodes().isNotEmpty()
            }
        } finally { cleanup(activity, fixtureIds) }
    }

    @Test fun sharedPinsStripFiltersPinOnlyMatchesAndHidesInPrivateMode() {
        val activity = launch(); val app = activity.application as FlowlynxApp
        try {
            lateinit var owner: Workspace; lateinit var observer: Workspace; lateinit var pinned: Tab
            var privateBefore = emptySet<UUID>()
            main {
                privateBefore = app.workspaces.filter { it.isPrivate }.map { it.id }.toSet()
                owner = app.createWorkspace("Pin strip owner $fixtureSuffix", "📌"); fixtureIds.add(owner.id)
                pinned = Tab(title = "Pinned chip page", currentUrl = "https://pinstrip.example/")
                owner.tabs.add(pinned); assertTrue(app.pinTab(pinned.id))
                observer = app.createWorkspace("Pin strip observer $fixtureSuffix", "📂"); fixtureIds.add(observer.id)
                observer.tabs.add(Tab(title = "Unrelated card", currentUrl = "https://unrelated.example/"))
                app.switchToWorkspace(app.workspaces.indexOfFirst { it.id == observer.id })
                (activity.supportFragmentManager.findFragmentById(com.flowlynx.R.id.toolbar_fragment)
                    as com.flowlynx.browser.toolbar.ToolbarFragment).cancelExpandedInput()
                activity.onTabsClick()
            }
            val label = "pinstrip.example · Pin strip owner $fixtureSuffix"
            compose.waitUntil(5000) { compose.onAllNodesWithTag("shared-pins").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("shared-pins").performScrollToNode(hasText(label))
            compose.onNodeWithText(label).assertExists()
            assertTrue("Shared Pins strip sits above the carousel",
                compose.onNodeWithTag("shared-pins").fetchSemanticsNode().boundsInRoot.top <=
                    compose.onNodeWithTag("compact-tab-cards").fetchSemanticsNode().boundsInRoot.top)
            assertTrue("Workspace Dock sits below the carousel",
                compose.onNodeWithTag("workspace-dock").fetchSemanticsNode().boundsInRoot.top >=
                    compose.onNodeWithTag("compact-tab-cards").fetchSemanticsNode().boundsInRoot.top)
            val localSearch = compose.onNodeWithContentDescription("Search tabs in current workspace")
            localSearch.performTextInput("pinstrip.example")
            compose.onNodeWithText("No matching tabs").assertDoesNotExist()
            compose.onNodeWithText(label).assertExists()
            localSearch.performTextClearance()
            compose.onNodeWithText("Private").performClick()
            compose.waitUntil(10000) {
                var ready = false
                main {
                    ready = app.activeWorkspace().isPrivate
                    if (ready) {
                        val created = app.workspaces.firstOrNull { it.isPrivate && it.id !in privateBefore }
                        if (created != null && created.id !in fixtureIds) fixtureIds.add(created.id)
                    }
                }
                ready
            }
            compose.waitUntil(5000) {
                compose.onAllNodesWithTag("shared-pins").fetchSemanticsNodes().isEmpty()
            }
            compose.onNodeWithTag("shared-pins").assertDoesNotExist()
            compose.onNodeWithText(label).assertDoesNotExist()
            main {
                val sheet = activity.supportFragmentManager.findFragmentByTag("TabsSheet") as androidx.fragment.app.DialogFragment
                assertTrue(sheet.requireDialog().window!!.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_SECURE != 0)
                assertTrue(activity.window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_SECURE != 0)
            }
        } finally { cleanup(activity, fixtureIds) }
    }

    @Test fun crossWorkspaceSearchReturnsBadgedTabsPinsHistoryAndDismissesActions() {
        val activity = launch(); val app = activity.application as FlowlynxApp
        try {
            lateinit var owner: Workspace; lateinit var target: Workspace
            lateinit var pinned: Tab; lateinit var targetTab: Tab
            val ownerName = "Search owner $fixtureSuffix"
            val targetName = "Search target $fixtureSuffix"
            main {
                val historyOwner = app.createWorkspace("Search history source $fixtureSuffix", "🕘"); fixtureIds.add(historyOwner.id)
                historyOwner.tabs.add(Tab(title = "History holder", currentUrl = "https://history.fixture.example/old?tok=secret#frag").apply {
                    latestStateCopy = com.flowlynx.browser.recovery.RecoveryJson.stringify(
                        linkedMapOf(
                            "history" to linkedMapOf(
                                "entries" to listOf(
                                    linkedMapOf("url" to "https://history.fixture.example/old?tok=secret#frag"),
                                ),
                                "index" to 1,
                            ),
                        ),
                    )
                })
                owner = app.createWorkspace(ownerName, "📌"); fixtureIds.add(owner.id)
                pinned = Tab(title = "Searchable Owner Page", currentUrl = "https://search.fixture.example/page?q=secret#frag")
                owner.tabs.add(pinned); pinned.isSharedPinned = true
                target = app.createWorkspace(targetName, "📂"); fixtureIds.add(target.id)
                targetTab = Tab(title = "Active target page", currentUrl = "https://active.fixture.example/start")
                target.tabs.add(targetTab)
                app.switchToWorkspace(app.workspaces.indexOfFirst { it.id == target.id })
                (activity.supportFragmentManager.findFragmentById(com.flowlynx.R.id.toolbar_fragment)
                    as com.flowlynx.browser.toolbar.ToolbarFragment).cancelExpandedInput()
                activity.onTabsClick()
            }
            fun openSearch() {
                compose.onNodeWithContentDescription("Search tabs, pins, and history").performClick()
                compose.waitUntil(5000) {
                    compose.onAllNodesWithTag("cross-workspace-search").fetchSemanticsNodes().isNotEmpty()
                }
            }
            openSearch()
            compose.onNodeWithTag("cross-workspace-search").performTextInput("Searchable Owner Page")
            compose.onNodeWithContentDescription("Open tab Searchable Owner Page in $ownerName").assertExists().performClick()
            compose.waitUntil(10000) {
                var done = false
                main {
                    done = app.activeWorkspace().id == owner.id && app.activeTabOrNull()?.id == pinned.id &&
                        activity.supportFragmentManager.findFragmentByTag("TabsSheet") == null
                }
                done
            }
            main {
                app.switchToWorkspace(app.workspaces.indexOfFirst { it.id == target.id })
                activity.onTabsClick()
            }
            openSearch()
            compose.onNodeWithTag("cross-workspace-search").performTextInput(ownerName)
            compose.onNode(hasContentDescription("Open pinned tab", substring = true) and
                hasContentDescription(ownerName, substring = true) and hasText("Pin"))
                .assertExists().performClick()
            compose.waitUntil(10000) {
                var done = false
                main {
                    done = app.activeWorkspace().id == owner.id && app.activeTabOrNull()?.id == pinned.id &&
                        activity.supportFragmentManager.findFragmentByTag("TabsSheet") == null
                }
                done
            }
            main {
                app.switchToWorkspace(app.workspaces.indexOfFirst { it.id == target.id })
                activity.onTabsClick()
            }
            openSearch()
            compose.onNodeWithTag("cross-workspace-search").performTextInput("history.fixture.example")
            compose.onNodeWithContentDescription("Open history item history.fixture.example").assertExists().performClick()
            compose.waitUntil(10000) {
                var done = false
                main {
                    done = app.activeWorkspace().id == target.id &&
                        app.activeTabOrNull()?.currentUrl == "https://history.fixture.example/old" &&
                        activity.supportFragmentManager.findFragmentByTag("TabsSheet") == null
                }
                done
            }
            main { activity.onTabsClick() }
            openSearch()
            compose.onNodeWithTag("cross-workspace-search").performTextInput("zzz-no-match-zzz")
            compose.onNodeWithText("No matching tabs, pins, or history").assertExists()
        } finally { cleanup(activity, fixtureIds) }
    }

    @Test fun standardSearchExcludesPrivateAndPrivateSearchHidesPins() {
        val activity = launch(); val app = activity.application as FlowlynxApp
        try {
            val standardName = "Search isolation standard $fixtureSuffix"
            val privateName = "Search isolation private $fixtureSuffix"
            lateinit var privateWs: Workspace
            main {
                val standard = app.createWorkspace(standardName, "📂"); fixtureIds.add(standard.id)
                val standardPinned = Tab(title = "Standard pin needle", currentUrl = "https://standard-needle.example/")
                standard.tabs.add(standardPinned); assertTrue(app.pinTab(standardPinned.id))
                privateWs = app.createPrivateWorkspace(privateName, "🔒"); fixtureIds.add(privateWs.id)
                privateWs.tabs.add(Tab(title = "Private active page", currentUrl = "https://private-active.example/", isPrivate = true))
                privateWs.tabs.add(Tab(title = "Secret RAM needle", currentUrl = "https://secret-needle.example/", isPrivate = true))
                privateWs.activeTabIndex = 0
                app.switchToWorkspace(app.workspaces.indexOfFirst { it.id == standard.id })
                (activity.supportFragmentManager.findFragmentById(com.flowlynx.R.id.toolbar_fragment)
                    as com.flowlynx.browser.toolbar.ToolbarFragment).cancelExpandedInput()
                activity.onTabsClick()
            }
            compose.waitUntil(5000) {
                compose.onAllNodesWithContentDescription("Search tabs, pins, and history").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithContentDescription("Search tabs, pins, and history").performClick()
            compose.waitUntil(5000) {
                compose.onAllNodesWithTag("cross-workspace-search").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag("cross-workspace-search").performTextInput("Secret RAM needle")
            compose.onNodeWithContentDescription("Secret RAM needle", substring = true).assertDoesNotExist()
            compose.onNode(hasText("Secret RAM needle") and !hasSetTextAction()).assertDoesNotExist()
            compose.onNodeWithText("No matching tabs, pins, or history").assertExists()
            // Switch to the private workspace via its dock pill and search private RAM.
            val privateDescription = "Private workspace. ${workspaceCount(privateName, 2)}"
            compose.onNodeWithContentDescription(privateDescription).performClick()
            compose.waitUntil(10000) { var ready = false; main { ready = app.activeWorkspace().id == privateWs.id }; ready }
            compose.waitUntil(5000) {
                compose.onAllNodesWithContentDescription("Search tabs, pins, and history").fetchSemanticsNodes().isNotEmpty() &&
                    compose.onAllNodesWithTag("cross-workspace-search").fetchSemanticsNodes().isEmpty()
            }
            compose.onNodeWithContentDescription("Search tabs, pins, and history").performClick()
            compose.waitUntil(5000) {
                compose.onAllNodesWithTag("cross-workspace-search").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag("cross-workspace-search").performTextInput("Secret RAM needle")
            compose.onNodeWithContentDescription("Open private tab Secret RAM needle in Private").assertExists()
            compose.onNodeWithText("Private").assertExists()
            compose.onNodeWithTag("cross-workspace-search").performTextReplacement("Standard pin needle")
            compose.onNode(hasContentDescription("Open pinned tab", substring = true)).assertDoesNotExist()
        } finally { cleanup(activity, fixtureIds) }
    }

    @Test fun privateEntryLongPressOpensDirectPrivateCreateEditorAndCreatesRamOnlyWorkspace() {
        val activity = launch(); val app = activity.application as FlowlynxApp
        try {
            val hostName = "Private entry host $fixtureSuffix"
            val privateName = "Private direct create $fixtureSuffix"
            main {
                fixtureIds.add(app.createWorkspace(hostName, "📂").id)
                (activity.supportFragmentManager.findFragmentById(com.flowlynx.R.id.toolbar_fragment)
                    as com.flowlynx.browser.toolbar.ToolbarFragment).cancelExpandedInput()
                activity.onTabsClick()
            }
            compose.waitUntil(5000) {
                compose.onAllNodesWithContentDescription("Private").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithContentDescription("Private").performTouchInput { longClick() }
            compose.waitUntil(5000) {
                compose.onAllNodesWithText("New private workspace").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("New private workspace").assertIsDisplayed()
            compose.onNodeWithTag("private-mode-badge").assertExists()
            compose.onNodeWithText(com.flowlynx.browser.workspaces.WorkspaceManager.PRIVATE_LIFETIME_NOTICE).assertExists()
            main {
                val sheet = activity.supportFragmentManager.findFragmentByTag("WorkspacesSheet") as androidx.fragment.app.DialogFragment
                assertTrue(sheet.requireDialog().window!!.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_SECURE != 0)
            }
            compose.onNodeWithText("Cancel", substring = false).performScrollTo().performClick()
            compose.waitUntil(5000) {
                activity.supportFragmentManager.findFragmentByTag("WorkspacesSheet") == null &&
                    activity.supportFragmentManager.findFragmentByTag("TabsSheet") != null
            }
            compose.waitUntil(5000) {
                compose.onAllNodesWithContentDescription("Private").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithContentDescription("Private").performTouchInput { longClick() }
            compose.waitUntil(5000) {
                compose.onAllNodesWithText("New private workspace").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("Workspace name").performTextInput(privateName)
            compose.onNodeWithText("Create", substring = false).performScrollTo().performClick()
            compose.waitUntil(10000) {
                var done = false
                main {
                    val active = app.activeWorkspace()
                    done = active.isPrivate && active.name == privateName
                }
                done
            }
            lateinit var privateId: UUID
            main {
                val active = app.activeWorkspace()
                privateId = active.id; fixtureIds.add(active.id)
                assertEquals(privateName, active.name); assertTrue(active.isPrivate)
                assertEquals(0, active.visibleCount())
                app.persistMetadataSnapshot()
            }
            awaitFixtureStorage(app)
            kotlinx.coroutines.runBlocking {
                val dao = app.metadataRepository!!.browserDao()
                assertNull("direct private workspace must stay RAM-only", dao.getWorkspace(privateId.toString()))
            }
            compose.waitUntil(5000) {
                activity.supportFragmentManager.findFragmentByTag("WorkspacesSheet") == null &&
                    activity.supportFragmentManager.findFragmentByTag("TabsSheet") != null
            }
        } finally { cleanup(activity, fixtureIds) }
    }

    @Test fun nonActivePrivateDockPillLongPressOpensPrivateEditorAndCancelReturnsToOverview() {
        val activity = launch(); val app = activity.application as FlowlynxApp
        try {
            val hostName = "Private edit host $fixtureSuffix"
            val privateName = "Non-active private target $fixtureSuffix"
            lateinit var host: Workspace
            main {
                host = app.createWorkspace(hostName, "📂"); fixtureIds.add(host.id)
                val privateWs = app.createPrivateWorkspace(privateName, "🔒"); fixtureIds.add(privateWs.id)
                app.switchToWorkspace(app.workspaces.indexOfFirst { it.id == host.id })
                (activity.supportFragmentManager.findFragmentById(com.flowlynx.R.id.toolbar_fragment)
                    as com.flowlynx.browser.toolbar.ToolbarFragment).cancelExpandedInput()
                activity.onTabsClick()
            }
            val privateDescription = "Private workspace. ${workspaceCount(privateName, 0)}"
            compose.waitUntil(5000) {
                compose.onAllNodesWithContentDescription(privateDescription).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithContentDescription(privateDescription).performTouchInput { longClick() }
            compose.waitUntil(5000) {
                compose.onAllNodesWithText("Edit workspace").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("Edit workspace").assertIsDisplayed()
            compose.onNodeWithTag("private-mode-badge").assertExists()
            compose.onNodeWithText(com.flowlynx.browser.workspaces.WorkspaceManager.PRIVATE_LIFETIME_NOTICE).assertExists()
            main {
                val sheet = activity.supportFragmentManager.findFragmentByTag("WorkspacesSheet") as androidx.fragment.app.DialogFragment
                val win = sheet.requireDialog().window!!
                assertTrue(win.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_SECURE != 0)
                val darkUi = activity.resources.configuration.uiMode and
                    android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES
                val expectedSurface = com.flowlynx.ui.theme.surfaceColorForTheme(
                    com.flowlynx.browser.workspaces.WorkspaceTheme.THEME_SYSTEM, isPrivate = true, darkTheme = darkUi,
                )
                assertEquals(expectedSurface, (win.decorView.background as android.graphics.drawable.ColorDrawable).color)
            }
            compose.onNodeWithText("Cancel", substring = false).performScrollTo().performClick()
            compose.waitUntil(5000) {
                activity.supportFragmentManager.findFragmentByTag("WorkspacesSheet") == null &&
                    activity.supportFragmentManager.findFragmentByTag("TabsSheet") != null
            }
            compose.waitUntil(5000) {
                compose.onAllNodesWithText(hostName).fetchSemanticsNodes().isNotEmpty()
            }
        } finally { cleanup(activity, fixtureIds) }
    }

    @Test fun directEditValidationAndRemovedTargetKeepDraftAndFieldErrors() {
        val activity = launch(); val app = activity.application as FlowlynxApp
        try {
            val hostName = "Edit validation host $fixtureSuffix"
            val targetName = "Edit validation target $fixtureSuffix"
            lateinit var target: Workspace
            main {
                fixtureIds.add(app.createWorkspace(hostName, "📂").id)
                target = app.createWorkspace(targetName, "📂"); fixtureIds.add(target.id)
                (activity.supportFragmentManager.findFragmentById(com.flowlynx.R.id.toolbar_fragment)
                    as com.flowlynx.browser.toolbar.ToolbarFragment).cancelExpandedInput()
                activity.onTabsClick()
            }
            compose.waitUntil(5000) {
                compose.onAllNodesWithContentDescription(workspaceCount(targetName, 0)).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithContentDescription(workspaceCount(targetName, 0)).performTouchInput { longClick() }
            compose.waitUntil(5000) {
                compose.onAllNodesWithText("Edit workspace").fetchSemanticsNodes().isNotEmpty()
            }
            val nameField = compose.onNodeWithText("Workspace name")
            nameField.performTextClearance()
            compose.onNodeWithText("Save", substring = false).performScrollTo().performClick()
            compose.onNodeWithText(com.flowlynx.browser.workspaces.WorkspaceManager.ERROR_BLANK_NAME).assertExists()
            nameField.assertExists()
            var fallbackName = ""
            main {
                assertTrue(app.deleteWorkspace(target.id))
                fallbackName = app.activeWorkspace().name
            }
            nameField.performTextInput("Removed draft kept")
            compose.onNodeWithText("Save", substring = false).performScrollTo().performClick()
            compose.onNodeWithText("Workspace no longer exists.").assertExists()
            compose.onNodeWithText("Workspace name").assertTextContains("Removed draft kept")
            compose.onNodeWithText("Cancel", substring = false).performScrollTo().performClick()
            compose.waitUntil(5000) {
                activity.supportFragmentManager.findFragmentByTag("WorkspacesSheet") == null &&
                    activity.supportFragmentManager.findFragmentByTag("TabsSheet") != null
            }
            compose.waitUntil(5000) {
                compose.onAllNodesWithText(fallbackName).fetchSemanticsNodes().isNotEmpty()
            }
        } finally { cleanup(activity, fixtureIds) }
    }

    @Test fun blankCrossWorkspaceSearchShowsPromptThenTypedNoMatch() {
        val activity = launch(); val app = activity.application as FlowlynxApp
        try {
            val name = "Blank search host $fixtureSuffix"
            main {
                fixtureIds.add(app.createWorkspace(name, "📂").id)
                (activity.supportFragmentManager.findFragmentById(com.flowlynx.R.id.toolbar_fragment)
                    as com.flowlynx.browser.toolbar.ToolbarFragment).cancelExpandedInput()
                activity.onTabsClick()
            }
            compose.waitUntil(5000) {
                compose.onAllNodesWithContentDescription("Search tabs, pins, and history").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithContentDescription("Search tabs, pins, and history").performClick()
            compose.waitUntil(5000) {
                compose.onAllNodesWithTag("cross-workspace-search").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("Search open tabs, pins, and history").assertExists()
            compose.onNodeWithText("No matching tabs, pins, or history").assertDoesNotExist()
            compose.onNodeWithTag("cross-workspace-search").performTextInput("zzz-no-such-result-zzz")
            compose.onNodeWithText("No matching tabs, pins, or history").assertExists()
            compose.onNodeWithText("Search open tabs, pins, and history").assertDoesNotExist()
        } finally { cleanup(activity, fixtureIds) }
    }

    @Test fun privateDrawerName_isProtectedByItsOwnSecureWindow() {
        val activity = launch()
        val app = activity.application as FlowlynxApp
        val ids = fixtureIds
        try {
            val name = "Acceptance secure drawer $fixtureSuffix"
            main { ids.add(app.createPrivateWorkspace(name, "🔒").id); activity.onMenuClick() }
            compose.onNodeWithText(name, substring = true).assertIsDisplayed()
            main {
                val dialog = (activity.supportFragmentManager.findFragmentByTag("BrowserSurfaceSheet") as androidx.fragment.app.DialogFragment).requireDialog()
                assertTrue(dialog.window!!.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_SECURE != 0)
            }
            instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        } finally { cleanup(activity, ids) }
    }

    @Test fun batchCloseCountdownUndoAndPrivateImmediateWipeFollowCap5AndCap6() {
        val activity = launch(); val app = activity.application as FlowlynxApp
        try {
            lateinit var standard: Workspace
            lateinit var priv: Workspace
            lateinit var originalIds: List<UUID>
            main {
                standard = app.createWorkspace("CAP5 Standard $fixtureSuffix", "📂"); fixtureIds.add(standard.id)
                standard.tabs.addAll(List(3) { Tab(title = "Batch tab $it", currentUrl = "https://batch$it.example/") })
                originalIds = standard.tabs.map { it.id }
                priv = app.createPrivateWorkspace("CAP5 Private $fixtureSuffix", "🔒"); fixtureIds.add(priv.id)
                priv.tabs.addAll(List(2) { Tab(title = "Secret tab $it", currentUrl = "https://secret$it.example/", isPrivate = true) })
                app.switchToWorkspace(app.workspaces.indexOf(standard))
                (activity.supportFragmentManager.findFragmentById(com.flowlynx.R.id.toolbar_fragment)
                    as com.flowlynx.browser.toolbar.ToolbarFragment).cancelExpandedInput()
                activity.onTabsClick()
            }
            // Batch close via OverviewScopedMenu -> BatchActionBar -> countdown Undo Snackbar.
            overviewMore()
            compose.onNodeWithTag("overview-scoped-menu").assertIsDisplayed()
            compose.onNodeWithText("Downloads").assertDoesNotExist()
            compose.onNodeWithText("Desktop site").assertDoesNotExist()
            compose.onNodeWithText("Select / Batch Move").performClick()
            compose.onNodeWithTag("batch-action-bar").assertIsDisplayed()
            compose.onNodeWithTag("batch-select-all-button").performClick()
            compose.onNodeWithTag("batch-close-button").performClick()
            main {
                assertEquals(3, app.pendingDismissCount())
                assertEquals(0, standard.visibleCount())
                val host = sheet(activity).undoHost!!
                assertNotNull("Countdown bar must attach to Undo Snackbar", host.findViewWithTag<android.view.View>("undo_countdown_bar"))
            }
            onView(withId(com.google.android.material.R.id.snackbar_action)).inRoot(isDialog()).perform(click())
            main {
                assertEquals(0, app.pendingDismissCount())
                assertEquals(originalIds, standard.visibleTabs().map { it.id })
                app.switchToWorkspace(app.workspaces.indexOf(priv))
                activity.onTabsClick()
            }
            // Private Close All wipes immediately with zero Undo.
            overviewMore()
            compose.onNodeWithText("Private Overview").assertIsDisplayed()
            compose.onNodeWithText("Close All Private Tabs").performClick()
            main {
                assertEquals(0, priv.visibleCount())
                assertEquals(0, app.pendingDismissCount())
            }
            onView(withText("Closed all Private tabs")).inRoot(isDialog()).check(
                androidx.test.espresso.assertion.ViewAssertions.matches(
                    androidx.test.espresso.matcher.ViewMatchers.isDisplayed(),
                ),
            )
        } finally { cleanup(activity, fixtureIds) }
    }

    @Test fun pageScopedMenuOmitsUnbackedAndOverviewControlsAndTogglesDesktopInline() {
        val activity = launch(); val app = activity.application as FlowlynxApp
        try {
            lateinit var tab: Tab
            main {
                val ws = app.createWorkspace("CAP6 Page $fixtureSuffix", "📂"); fixtureIds.add(ws.id)
                tab = app.createTab().apply { title = "Scoped page"; currentUrl = "https://scoped.example/" }
                activity.onMenuClick()
            }
            compose.onNodeWithTag("page-scoped-menu").assertIsDisplayed()
            compose.onNodeWithText("Reload").assertIsDisplayed()
            compose.onNodeWithText("Pin").assertIsDisplayed()
            compose.onNodeWithText("Copy URL").assertIsDisplayed()
            compose.onNodeWithText("Private").assertIsDisplayed()
            compose.onNodeWithText("History").assertExists()
            compose.onNodeWithText("Extensions").assertExists()
            compose.onNodeWithText("Move Tab").assertExists()
            compose.onNodeWithText("Site settings").assertExists()
            compose.onNodeWithText("Settings").assertExists()
            compose.onNodeWithText("Downloads").assertDoesNotExist()
            compose.onNodeWithText("Reader").assertDoesNotExist()
            compose.onNodeWithText("Select / Batch Move").assertDoesNotExist()
            compose.onNodeWithTag("page-desktop-site-row").performScrollTo().performClick()
            main { assertTrue(tab.desktopSite) }
            instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        } finally { cleanup(activity, fixtureIds) }
    }

    @Test fun pageScopedMenuQuickActionsCopyQueryFragmentPinReloadAndPrivate() {
        val activity = launch(); val app = activity.application as FlowlynxApp
        try {
            val fullUrl = "https://scoped.example/article?q=alpha#section-2"
            lateinit var tab: Tab
            main {
                val ws = app.createWorkspace("CAP6 Actions $fixtureSuffix", "📂"); fixtureIds.add(ws.id)
                tab = app.createTab().apply { title = "Query page"; currentUrl = fullUrl }
                activity.onMenuClick()
            }
            // Copy URL preserves query and fragment without logging/toasting URL.
            compose.onNodeWithTag("page-quick-copy_url").performClick()
            main {
                val cm = activity.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                assertEquals(fullUrl, cm.primaryClip?.getItemAt(0)?.text?.toString())
                activity.onMenuClick()
            }
            // Pin toggles shared pin state.
            compose.onNodeWithTag("page-quick-pin").performClick()
            main {
                assertTrue(tab.isSharedPinned)
                activity.onMenuClick()
            }
            // Reload invokes coordinator reload path and dismisses menu.
            compose.onNodeWithTag("page-quick-reload").performClick()
            compose.waitUntil(5000) {
                var closed = false
                main { closed = activity.supportFragmentManager.findFragmentByTag("BrowserSurfaceSheet") == null }
                closed
            }
            // Private quick tile enters Private Mode and marks copied private URL sensitive on API 33+.
            main { activity.onMenuClick() }
            compose.onNodeWithTag("page-quick-private").performClick()
            compose.waitUntil(5000) {
                var isPriv = false
                main { isPriv = app.activeWorkspace().isPrivate }
                isPriv
            }
            main {
                fixtureIds.add(app.activeWorkspace().id)
                app.activeTabOrNull()?.currentUrl = "https://private.example/doc?token=redacted#top"
                activity.onMenuClick()
            }
            compose.onNodeWithTag("page-quick-copy_url").performClick()
            main {
                val cm = activity.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                val clip = cm.primaryClip
                assertEquals("https://private.example/doc?token=redacted#top", clip?.getItemAt(0)?.text?.toString())
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                    assertTrue(clip?.description?.extras?.getBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE) == true)
                }
            }
        } finally { cleanup(activity, fixtureIds) }
    }

}
