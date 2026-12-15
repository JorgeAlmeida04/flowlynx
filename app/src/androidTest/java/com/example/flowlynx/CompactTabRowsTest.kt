package com.example.flowlynx

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.flowlynx.browser.storage.AppPreferences
import com.flowlynx.browser.tabs.Tab
import com.flowlynx.browser.tabs.TabsSheet
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Regression coverage migrated from retired compact rows to the production card sheet. */
@RunWith(AndroidJUnit4::class)
class CompactTabRowsTest {
    private fun moveCount(count: Int) = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext.resources.getQuantityString(com.flowlynx.R.plurals.move_tab_count, count, count)
    private fun workspaceCount(name: String, count: Int) = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext.resources.getQuantityString(com.flowlynx.R.plurals.workspace_tab_count, count, name, count)
    @get:Rule val compose = createEmptyComposeRule()
    private val backing = MutableList(3) { Tab(title = "Card $it", currentUrl = "https://card$it.example/") }
    private val selected = mutableListOf<Int>()
    private val closed = mutableListOf<Int>()
    private val moved = mutableListOf<Pair<Int, Int>>()
    private val batches = mutableListOf<List<Int>>()
    private val batchClosed = mutableListOf<List<java.util.UUID>>()
    private val directMoved = mutableListOf<Pair<java.util.UUID, java.util.UUID>>()
    private var owner = true
    private lateinit var sheet: TabsSheet

    private inner class SheetFixture(private val scenario: ActivityScenario<com.flowlynx.MainActivity>) : java.io.Closeable {
        fun onActivity(action: (com.flowlynx.MainActivity) -> Unit) { scenario.onActivity { action(it) } }
        override fun close() {
            // Gesture-only assertions do not advance Compose's test clock. Drain
            // the fling before native ActivityScenario waits for Android idle.
            compose.waitForIdle()
            scenario.onActivity { if (sheet.isAdded && !it.supportFragmentManager.isStateSaved) sheet.dismissNow() }
            compose.waitForIdle()
            scenario.close()
        }
    }

    private fun show(
        mode: String = AppPreferences.TAB_SWITCHER_COMPACT_LIST,
        workspaces: List<com.flowlynx.browser.workspaces.Workspace> = emptyList(),
        isPrivate: Boolean = false,
    ): SheetFixture {
        val scenario = launchCompactFixture(compose)
        scenario.onActivity {
            (it.supportFragmentManager.findFragmentById(com.flowlynx.R.id.toolbar_fragment) as com.flowlynx.browser.toolbar.ToolbarFragment).cancelExpandedInput()
            sheet = TabsSheet(
                TabsSheet.Presentation(
                    tabs = backing,
                    onTabSelected = { selected.add(it) },
                    onNewTabClicked = {},
                    onTabClosed = { closed.add(it) },
                    onTabMoved = { from, to -> moved.add(from to to) },
                    onMoveBatchRequest = { batches.add(it) },
                    onBatchClose = { batchClosed.add(it) },
                    onDirectMoveToWorkspace = { tabId, destId -> directMoved.add(tabId to destId) },
                    isPrivateWorkspace = isPrivate,
                    isCurrentOwner = { owner },
                    initialSwitcherMode = mode,
                    workspaces = workspaces,
                    workspaceId = workspaces.firstOrNull()?.id,
                    workspaceName = workspaces.firstOrNull()?.name ?: "Tabs",
                ),
            )
            sheet.showNow(it.supportFragmentManager, "TabsSheet")
        }
        compose.onNodeWithTag("compact-tab-cards").assertExists()
        compose.waitUntil(5000) {
            var ready = false
            scenario.onActivity {
                ready = sheet.dialog?.window?.decorView?.hasWindowFocus() == true &&
                    androidx.core.view.ViewCompat.getRootWindowInsets(it.window.decorView)?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime()) != true
            }
            ready
        }
        return SheetFixture(scenario)
    }
    private fun card(index: Int) = compose.onNodeWithTag("tab-card-${backing[index].id}")
    private fun reveal(action: SemanticsNodeInteraction) {
        // The page and each card scroll independently at large fonts/short heights.
        val content = compose.onNodeWithTag("overview-content")
        val distance = action.fetchSemanticsNode().positionInRoot.y - content.fetchSemanticsNode().positionInRoot.y
        content.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.ScrollBy) { it(0f, distance) }
        action.performScrollTo()
    }

    private fun more() { compose.onNodeWithTag("overview-menu-button").performClick() }
    private fun cardMenu(index: Int) {
        compose.onNodeWithContentDescription("Actions for tab Card $index").performScrollTo().performClick()
    }

    @Test fun tapCard_selectsAndDismisses() {
        show().use {
            compose.onNodeWithText("Card 0").performClick()
            assertEquals(listOf(0), selected)
            compose.waitUntil { !sheet.isAdded }
        }
    }

    @Test fun horizontalPaging_peeksNextCardWithoutSelectingOrClosing() {
        show().use {
            reveal(compose.onNodeWithText("Card 0"))
            compose.onNodeWithTag("compact-tab-cards").performTouchInput {
                swipe(androidx.compose.ui.geometry.Offset(width * .8f, centerY), androidx.compose.ui.geometry.Offset(width * .3f, centerY), 600)
            }
            compose.waitForIdle()
            compose.onNodeWithText("Card 1").assertIsDisplayed()
            assertTrue(selected.isEmpty()); assertTrue(closed.isEmpty()); assertTrue(sheet.isAdded)
            compose.onNodeWithTag("compact-tab-cards").performTouchInput { swipeRight() }
            // Drain the Compose fling before ActivityScenario.close waits on Android idle.
            compose.waitForIdle()
            assertTrue(selected.isEmpty()); assertTrue(closed.isEmpty())
        }
    }

    @Test fun swipeUpCardPastThresholdClosesWhileBatchModeSuspendsSwipe() {
        show().use {
            reveal(compose.onNodeWithText("Card 0"))
            // Swipe up past -75dp closes Card 0.
            card(0).performTouchInput {
                swipe(
                    start = androidx.compose.ui.geometry.Offset(centerX, height * 0.8f),
                    end = androidx.compose.ui.geometry.Offset(centerX, height * 0.1f),
                    durationMillis = 250,
                )
            }
            compose.waitForIdle()
            assertEquals(listOf(0), closed)
            assertTrue(selected.isEmpty())
            assertTrue(sheet.isAdded)

            // Enter Batch Mode: vertical swipe-up is suspended.
            more()
            compose.onNodeWithText("Select / Batch Move").performClick()
            compose.onNodeWithTag("batch-action-bar").assertIsDisplayed()
            card(0).performTouchInput {
                swipe(
                    start = androidx.compose.ui.geometry.Offset(centerX, height * 0.8f),
                    end = androidx.compose.ui.geometry.Offset(centerX, height * 0.1f),
                    durationMillis = 250,
                )
            }
            compose.waitForIdle()
            assertEquals("Batch mode must suspend swipe-up close", listOf(0), closed)
        }
    }

    @Test fun cardPopoverSelectMultipleSwapsDockForBatchBarAndClosesSelected() {
        show().use {
            cardMenu(0)
            compose.onNodeWithText("Select Multiple…").performClick()
            compose.onNodeWithTag("batch-action-bar").assertIsDisplayed()
            compose.onNodeWithTag("workspace-dock").assertDoesNotExist()
            compose.onNodeWithTag("batch-count-label").assertTextEquals("1 selected")
            compose.onNodeWithTag("batch-select-all-button").performClick()
            compose.onNodeWithTag("batch-count-label").assertTextEquals("3 selected")
            compose.onNodeWithTag("batch-select-all-button").assertTextEquals("Deselect all")
            compose.onNodeWithTag("batch-close-button").performClick()
            compose.waitForIdle()
            assertEquals(1, batchClosed.size)
            assertEquals(backing.map { it.id }.toSet(), batchClosed.single().toSet())
            compose.onNodeWithTag("workspace-dock").assertExists()
        }
    }

    @Test fun privateModeHidesPinMoveOnCardMenuAndBatchBarAndBlocksPrivateToStandardDrag() {
        backing.forEach { it.isPrivate = true }
        val priv = com.flowlynx.browser.workspaces.Workspace("Secret", "🔒", backing.toMutableList(), isPrivate = true)
        val std = com.flowlynx.browser.workspaces.Workspace("Standard", "🌐", mutableListOf(), isPrivate = false)
        show(workspaces = listOf(priv, std), isPrivate = true).use {
            cardMenu(0)
            compose.onNodeWithText("Pin").assertDoesNotExist()
            compose.onNodeWithText("Move to workspace").assertDoesNotExist()
            compose.onNodeWithText("Select Multiple…").performClick()
            compose.onNodeWithTag("batch-action-bar").assertIsDisplayed()
            compose.onNodeWithTag("batch-move-button").assertDoesNotExist()
            compose.onNodeWithTag("batch-close-button").assertIsEnabled()
            compose.onNodeWithTag("batch-exit-button").performClick()
            compose.waitForIdle()
            // Dragging private card down onto standard pill must not invoke direct move.
            val stdBounds = compose.onNodeWithTag("workspace-pill-${std.id}").fetchSemanticsNode().boundsInRoot
            val cardBounds = card(0).fetchSemanticsNode().boundsInRoot
            card(0).performTouchInput {
                down(androidx.compose.ui.geometry.Offset(centerX, centerY))
                moveTo(androidx.compose.ui.geometry.Offset(stdBounds.center.x - cardBounds.left, stdBounds.center.y - cardBounds.top))
                up()
            }
            compose.waitForIdle()
            assertTrue("Private -> Standard drag must be blocked", directMoved.isEmpty())
        }
    }

    @Test fun standardDragDownToEligiblePillInvokesDirectMove() {
        val source = com.flowlynx.browser.workspaces.Workspace("Source", "📂", backing.toMutableList(), isPrivate = false)
        val dest = com.flowlynx.browser.workspaces.Workspace("Dest", "🌿", mutableListOf(), isPrivate = false)
        show(workspaces = listOf(source, dest), isPrivate = false).use {
            val destBounds = compose.onNodeWithTag("workspace-pill-${dest.id}").fetchSemanticsNode().boundsInRoot
            val cardBounds = card(0).fetchSemanticsNode().boundsInRoot
            card(0).performTouchInput {
                down(androidx.compose.ui.geometry.Offset(centerX, centerY))
                moveTo(androidx.compose.ui.geometry.Offset(centerX, centerY + 60f))
                moveTo(androidx.compose.ui.geometry.Offset(destBounds.center.x - cardBounds.left, destBounds.center.y - cardBounds.top))
                up()
            }
            compose.waitForIdle()
            assertEquals(listOf(backing[0].id to dest.id), directMoved)
        }
    }

    @Test fun legacyModePreferences_alwaysRenderLazyCardsAndSearchManyTabs() {
        backing.addAll(List(57) { Tab(title = "Collection ${it + 3}") })
        show().use {
            compose.onNodeWithText("Visual Cards").assertDoesNotExist()
            compose.onNodeWithText("Compact List").assertDoesNotExist()
            compose.onNodeWithText("Collection 59").assertDoesNotExist() // lazy, offscreen
            compose.onNodeWithContentDescription("Search tabs in current workspace").performTextInput("Collection 59")
            compose.onNodeWithTag("tab-card-${backing.last().id}").assertExists()
            compose.onNodeWithText("Card 0").assertDoesNotExist()
            assertTrue(selected.isEmpty()); assertTrue(closed.isEmpty())
        }
    }

    @Test fun explicitClose_resolvesUuidAfterBackingOrderChangesAndRejectsRetiredTab() {
        show(AppPreferences.TAB_SWITCHER_VISUAL_CARDS).use { scenario ->
            val close = compose.onNodeWithContentDescription("Close tab Card 0")
            val action = close.fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsActions.OnClick].action!!
            scenario.onActivity { backing.add(0, Tab(title = "Inserted")) }
            scenario.onActivity { assertTrue(action()) }
            assertEquals(listOf(1), closed)
            scenario.onActivity { backing.removeAt(1); assertTrue(action()) }
            assertEquals("retired UUID must never target its replacement", listOf(1), closed)
        }
    }

    @Test fun accessibleReorder_usesCurrentUuidAndRejectsStaleOwner() {
        show().use { scenario ->
            // Buttons are reachable by accessibility/semantics without a drag gesture.
            cardMenu(0)
            compose.onAllNodesWithText("Move earlier").onFirst().assertIsNotEnabled()
            val later = compose.onAllNodesWithText("Move later").onFirst()
            val action = later.fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsActions.OnClick].action!!
            later.performClick()
            assertEquals(listOf(0 to 1), moved)
            scenario.onActivity { owner = false; action() }
            assertEquals(listOf(0 to 1), moved)
            scenario.onActivity { owner = true; backing.removeAt(0); action() }
            assertEquals(listOf(0 to 1), moved)
        }
    }

    @Test fun coordinatorRetirementReconcilesBatchCountAndDisablesMove() {
        show().use { scenario ->
            more()
            compose.onNodeWithText("Select / Batch Move").performClick()
            compose.onNodeWithText("Card 0").performClick()
            compose.onNodeWithContentDescription(moveCount(1)).assertIsEnabled()
            scenario.onActivity {
                backing[0].pendingDismiss = true
                sheet.refreshOwnedState()
            }
            compose.onNodeWithContentDescription(moveCount(0)).assertIsNotEnabled()
            compose.onNodeWithTag("batch-close-button").assertIsNotEnabled()
            assertTrue(batches.isEmpty())
        }
    }

    @Test fun filteredCloseAllAnnouncesWholeWorkspaceScope() {
        show().use {
            compose.onNodeWithContentDescription("Search tabs in current workspace").performTextInput("Card 0")
            more()
            compose.onNodeWithContentDescription("Close all tabs in this workspace, including tabs hidden by search").assertExists()
            compose.onNodeWithText("All 3 tabs in this workspace, including tabs hidden by search").assertIsDisplayed()
        }
    }

    @Test fun blankEmojiAndPrivateIdentityRemainVisibleAndAnnounced() {
        val standard = com.flowlynx.browser.workspaces.Workspace("No emoji", "")
        val private = com.flowlynx.browser.workspaces.Workspace("Private garden", "🌿", isPrivate = true)
        show(workspaces = listOf(standard, private)).use {
            compose.onNodeWithText("◈", substring = false).assertIsDisplayed()
            val description = "Private workspace. " + workspaceCount(private.name, 0)
            compose.onNodeWithContentDescription(description).assertIsDisplayed()
            compose.onNodeWithText("🔒 🌿", substring = false).assertIsDisplayed()
            compose.onNodeWithText("All workspaces").performClick()
            compose.onAllNodesWithContentDescription(description).assertCountEquals(2)
            compose.onAllNodesWithText("🔒 🌿", substring = false).assertCountEquals(2)
        }
    }

    @Test fun recoveryCardsExplainCertCrashAndRestoreAndOpenExistingRecovery() {
        backing[0].certBlocked = true; backing[0].loadFailed = true
        backing[1].isCrashed = true; backing[2].restoreFailed = true
        show().use {
            val cards = compose.onNodeWithTag("compact-tab-cards")
            for ((index, status) in listOf("Certificate blocked", "Tab crashed", "This page could not be restored").withIndex()) {
                cards.performScrollToNode(hasText("Card $index"))
                compose.onNodeWithText(status, substring = false).assertExists()
                compose.onNodeWithContentDescription("Open to recover tab Card $index").assertExists()
            }
            cards.performScrollToNode(hasText("Card 0"))
            compose.onNodeWithContentDescription("Retry tab Card 0").assertDoesNotExist()
            compose.onNodeWithContentDescription("Open to recover tab Card 0").performScrollTo().performClick()
            assertEquals(listOf(0), selected)
            assertTrue(backing[0].certBlocked)
            assertTrue(backing.all { it.session == null })
        }
    }

    @Test fun batchMove_resolvesSelectedUuidsAndRejectsStaleOwner() {
        show().use { scenario ->
            more()
            compose.onNodeWithText("Select / Batch Move").performClick()
            compose.onNodeWithText("Card 0").performClick()
            compose.onNodeWithTag("compact-tab-cards").performScrollToNode(hasText("Card 1"))
            compose.onNodeWithText("Card 1").performClick()
            val move = compose.onNodeWithContentDescription(moveCount(2))
            val action = move.fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsActions.OnClick].action!!
            scenario.onActivity { backing.add(0, Tab(title = "Inserted")); action() }
            assertEquals(listOf(listOf(1, 2)), batches)
            scenario.onActivity { owner = false; action() }
            assertEquals(listOf(listOf(1, 2)), batches)
            scenario.onActivity { owner = true; backing[1].pendingDismiss = true; backing[2].pendingDelete = true; action() }
            assertEquals(listOf(listOf(1, 2)), batches)
        }
    }
}

internal fun launchCompactFixture(compose: androidx.compose.ui.test.junit4.ComposeTestRule): ActivityScenario<com.flowlynx.MainActivity> {
    val scenario = ActivityScenario.launch(com.flowlynx.MainActivity::class.java)
    var app: com.flowlynx.FlowlynxApp? = null
    scenario.onActivity { app = it.application as com.flowlynx.FlowlynxApp }
    compose.waitUntil(30000) { app!!.isStartupReady }
    scenario.onActivity { assertCompactFixture(it) }
    return scenario
}

/** Matrix runs prove the app sees the requested configuration, not just adb settings. */
internal fun assertCompactFixture(activity: com.flowlynx.MainActivity) {
    val args = androidx.test.platform.app.InstrumentationRegistry.getArguments()
    val config = activity.resources.configuration
    args.getString("expectedWide")?.let { assertEquals(it.toBoolean(), config.screenWidthDp >= 600) }
    args.getString("expectedFontScale")?.let { assertEquals(it.toFloat(), config.fontScale, 0.01f) }
    args.getString("expectedRtl")?.let { assertEquals(it.toBoolean(), config.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL) }
}
