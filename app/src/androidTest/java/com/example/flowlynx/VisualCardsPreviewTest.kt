package com.example.flowlynx

import android.graphics.Bitmap
import android.view.WindowManager
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.flowlynx.browser.tabs.Tab
import com.flowlynx.browser.tabs.TabPreviewCache
import com.flowlynx.browser.tabs.TabsSheet
import com.flowlynx.browser.workspaces.Workspace
import org.junit.Assert.*
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/** Real Android cache lifetime and production Compose preview/privacy wiring. */
@RunWith(AndroidJUnit4::class)
class VisualCardsPreviewTest {
    @get:Rule val compose = createEmptyComposeRule()
    private fun bitmap(color: Int = 0xFFFF00FF.toInt()) =
        Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888).also { it.eraseColor(color) }
    @After fun resetCache() {
        TabPreviewCache.clear()
        TabPreviewCache.configure(TabPreviewCache.MAX_PREVIEW_BUDGET_BYTES)
    }

    @Test fun boundedStore_evictsEldestDropsClosedAndPurgesPrivate() {
        TabPreviewCache.clear(); TabPreviewCache.configure(1000)
        val first = UUID.randomUUID(); val second = UUID.randomUUID(); val third = UUID.randomUUID()
        val retainedByReader = bitmap()
        assertTrue(TabPreviewCache.putOnDeactivate(first, retainedByReader, false))
        assertTrue(TabPreviewCache.putOnDeactivate(second, bitmap(), false))
        assertTrue(TabPreviewCache.putOnDeactivate(third, bitmap(), true))
        assertNull(TabPreviewCache.get(first))
        assertFalse("eviction must not recycle an image still held by Compose", retainedByReader.isRecycled)
        assertEquals(0xFFFF00FF.toInt(), retainedByReader.getPixel(0, 0))
        assertNotNull(TabPreviewCache.get(second)); assertNotNull(TabPreviewCache.get(third))
        assertEquals(800, TabPreviewCache.snapshotBytes())
        val request = requireNotNull(TabPreviewCache.captureRequests.begin(second))
        TabPreviewCache.remove(second)
        assertFalse(TabPreviewCache.captureRequests.complete(second, request))
        assertNull(TabPreviewCache.get(second)); assertEquals(400, TabPreviewCache.snapshotBytes())
        val privateRequest = requireNotNull(TabPreviewCache.captureRequests.begin(third))
        TabPreviewCache.evictAllPrivate()
        assertFalse(TabPreviewCache.captureRequests.complete(third, privateRequest))
        assertNull(TabPreviewCache.get(third)); assertEquals(0, TabPreviewCache.snapshotBytes())
    }

    private fun show(private: Boolean, secure: Boolean, block: (TabsSheet, Tab, ActivityScenario<com.flowlynx.MainActivity>) -> Unit) {
        TabPreviewCache.clear(); TabPreviewCache.configure(TabPreviewCache.MAX_PREVIEW_BUDGET_BYTES)
        val tab = Tab(title = "Fixture card", currentUrl = "https://fixture.example/", isPrivate = private)
        val ws = Workspace(name = "Fixture workspace", emoji = "📂", isPrivate = private)
        ws.tabs.add(tab)
        assertTrue(TabPreviewCache.putOnDeactivate(tab.id, bitmap(), private))
        launchCompactFixture(compose).use { scenario ->
            lateinit var sheet: TabsSheet
            scenario.onActivity {
                sheet = TabsSheet(ws.tabs, {}, {}, {}, isPrivateWorkspace = private,
                    workspaceName = ws.name, workspaces = listOf(ws), workspaceId = ws.id,
                    privatePreviewsSecure = secure)
                sheet.showNow(it.supportFragmentManager, "TabsSheet")
            }
            compose.onNodeWithTag("compact-tab-cards").assertExists()
            block(sheet, tab, scenario)
        }
    }

    @Test fun privateWithoutSecure_excludesCardPreviewAndWorkspaceIdentity() = show(true, false) { sheet, _, scenario ->
        compose.onNodeWithText("Fixture card").assertDoesNotExist()
        compose.onNodeWithText("fixture.example", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithContentDescription("Page preview for fixture.example", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText("Fixture workspace").assertDoesNotExist()
        compose.onNodeWithText("All workspaces").performClick()
        compose.onAllNodesWithContentDescription(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext.resources.getQuantityString(com.flowlynx.R.plurals.workspace_tab_count, 1, "Fixture workspace", 1)).assertCountEquals(0)
        scenario.onActivity { assertEquals(0, sheet.requireDialog().window!!.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) }
    }

    @Test fun privateWithSecure_rendersPreviewOnlyAfterDialogEnforcement() = show(true, true) { sheet, _, scenario ->
        scenario.onActivity {
            val win = sheet.requireDialog().window!!
            assertTrue(win.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
            val controller = androidx.core.view.WindowCompat.getInsetsController(win, win.decorView)
            assertFalse(controller.isAppearanceLightStatusBars)
            assertFalse(controller.isAppearanceLightNavigationBars)
        }
        compose.onNodeWithTag("private-mode-badge").assertExists()
        compose.onNodeWithText("Fixture workspace").assertExists()
        compose.onNodeWithText("Fixture card").assertExists()
        compose.onNodeWithContentDescription("Page preview for fixture.example", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Pin").assertDoesNotExist()
    }

    @Test fun composedPreviewRetirement_switchesToHonestFallbackAndAcceptsReplacement() = show(false, false) { _, tab, scenario ->
        compose.onNodeWithTag("private-mode-badge").assertDoesNotExist()
        val preview = compose.onNodeWithContentDescription("Page preview for fixture.example", useUnmergedTree = true)
        preview.assertExists()
        val reader = TabPreviewCache.get(tab.id)!!
        scenario.onActivity { TabPreviewCache.remove(tab.id) }
        preview.assertDoesNotExist()
        compose.onNodeWithText("fixture.example", useUnmergedTree = true).assertExists()
        assertFalse(reader.isRecycled)
        scenario.onActivity { TabPreviewCache.putOnDeactivate(tab.id, bitmap(0xFF00FF00.toInt()), false) }
        preview.assertExists()
        scenario.onActivity { TabPreviewCache.configure(1) }
        preview.assertDoesNotExist()
        compose.onNodeWithText("fixture.example", useUnmergedTree = true).assertExists()
    }
}
