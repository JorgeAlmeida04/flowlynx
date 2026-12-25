package com.flowlynx.browser.toolbar

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.flowlynx.browser.storage.AppPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ZenSidebarPolicyTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `phone viewports never show docked Zen sidebar even when Zen mode is enabled`() {
        assertFalse(
            ZenSidebarPolicy.isEligible(
                isWide = false,
                wideTabLayoutMode = AppPreferences.WIDE_TAB_LAYOUT_ZEN_SIDEBAR,
                isFullscreen = false,
            ),
        )
        assertFalse(
            ZenSidebarPolicy.shouldShowDockedSidebar(
                isWide = false,
                wideTabLayoutMode = AppPreferences.WIDE_TAB_LAYOUT_ZEN_SIDEBAR,
                sidebarOpen = true,
                isFullscreen = false,
            ),
        )
        assertTrue(
            ZenSidebarPolicy.shouldShowFloatingChrome(
                isWide = false,
                wideTabLayoutMode = AppPreferences.WIDE_TAB_LAYOUT_ZEN_SIDEBAR,
                sidebarOpen = true,
                isFullscreen = false,
            ),
        )
        assertEquals(
            ZenSidebarPolicy.TabsAction.OPEN_CARD_VIEW,
            ZenSidebarPolicy.onTabsButtonAction(
                isWide = false,
                wideTabLayoutMode = AppPreferences.WIDE_TAB_LAYOUT_ZEN_SIDEBAR,
                sidebarOpen = false,
            ),
        )
    }

    @Test
    fun `wide Zen sidebar hides floating vertical pill when unfolded and restores it when collapsed`() {
        assertTrue(
            ZenSidebarPolicy.shouldShowFloatingChrome(
                isWide = true,
                wideTabLayoutMode = AppPreferences.WIDE_TAB_LAYOUT_ZEN_SIDEBAR,
                sidebarOpen = false,
                isFullscreen = false,
            ),
        )
        assertFalse(
            ZenSidebarPolicy.shouldShowDockedSidebar(
                isWide = true,
                wideTabLayoutMode = AppPreferences.WIDE_TAB_LAYOUT_ZEN_SIDEBAR,
                sidebarOpen = false,
                isFullscreen = false,
            ),
        )

        assertEquals(
            ZenSidebarPolicy.TabsAction.OPEN_ZEN_SIDEBAR,
            ZenSidebarPolicy.onTabsButtonAction(
                isWide = true,
                wideTabLayoutMode = AppPreferences.WIDE_TAB_LAYOUT_ZEN_SIDEBAR,
                sidebarOpen = false,
            ),
        )

        assertTrue(
            ZenSidebarPolicy.shouldShowDockedSidebar(
                isWide = true,
                wideTabLayoutMode = AppPreferences.WIDE_TAB_LAYOUT_ZEN_SIDEBAR,
                sidebarOpen = true,
                isFullscreen = false,
            ),
        )
        assertFalse(
            ZenSidebarPolicy.shouldShowFloatingChrome(
                isWide = true,
                wideTabLayoutMode = AppPreferences.WIDE_TAB_LAYOUT_ZEN_SIDEBAR,
                sidebarOpen = true,
                isFullscreen = false,
            ),
        )

        assertEquals(
            ZenSidebarPolicy.TabsAction.COLLAPSE_ZEN_SIDEBAR,
            ZenSidebarPolicy.onTabsButtonAction(
                isWide = true,
                wideTabLayoutMode = AppPreferences.WIDE_TAB_LAYOUT_ZEN_SIDEBAR,
                sidebarOpen = true,
            ),
        )
    }

    @Test
    fun `fullscreen hides both docked Zen sidebar and floating chrome`() {
        assertFalse(
            ZenSidebarPolicy.shouldShowDockedSidebar(
                isWide = true,
                wideTabLayoutMode = AppPreferences.WIDE_TAB_LAYOUT_ZEN_SIDEBAR,
                sidebarOpen = true,
                isFullscreen = true,
            ),
        )
        assertFalse(
            ZenSidebarPolicy.shouldShowFloatingChrome(
                isWide = true,
                wideTabLayoutMode = AppPreferences.WIDE_TAB_LAYOUT_ZEN_SIDEBAR,
                sidebarOpen = true,
                isFullscreen = true,
            ),
        )
    }

    @Test
    fun `wide Card View mode keeps existing Card View overview on Tabs click`() {
        assertEquals(
            ZenSidebarPolicy.TabsAction.OPEN_CARD_VIEW,
            ZenSidebarPolicy.onTabsButtonAction(
                isWide = true,
                wideTabLayoutMode = AppPreferences.WIDE_TAB_LAYOUT_CARD_VIEW,
                sidebarOpen = false,
            ),
        )
        assertFalse(
            ZenSidebarPolicy.shouldShowDockedSidebar(
                isWide = true,
                wideTabLayoutMode = AppPreferences.WIDE_TAB_LAYOUT_CARD_VIEW,
                sidebarOpen = true,
                isFullscreen = false,
            ),
        )
    }

    @Test
    fun `edge symmetry mirrors stored vertical rail position and RTL leading edge`() {
        assertFalse(ZenSidebarPolicy.isDockedRight(AppPreferences.SIDE_RAIL_LEFT, isRtl = false))
        assertTrue(ZenSidebarPolicy.isDockedRight(AppPreferences.SIDE_RAIL_RIGHT, isRtl = false))
        assertFalse(ZenSidebarPolicy.isDockedRight(null, isRtl = false))
        assertTrue(ZenSidebarPolicy.isDockedRight(null, isRtl = true))
    }

    @Test
    fun `sidebar width respects minimum content viewport floor across foldables and tablets`() {
        // At exact 600dp wide breakpoint: 600 - 320 = 280dp max
        assertEquals(280f, ZenSidebarPolicy.maxSidebarWidthDp(600f), 0.01f)
        assertEquals(280f, ZenSidebarPolicy.clampSidebarWidthDp(400f, 600f), 0.01f)

        // Foldable inner screen ~673dp: 673 - 320 = 353dp max
        assertEquals(353f, ZenSidebarPolicy.maxSidebarWidthDp(673f), 0.01f)
        assertEquals(353f, ZenSidebarPolicy.clampSidebarWidthDp(420f, 673f), 0.01f)

        // Tablet 1280dp: capped at MAX_SIDEBAR_WIDTH_DP (440dp)
        assertEquals(440f, ZenSidebarPolicy.maxSidebarWidthDp(1280f), 0.01f)
        assertEquals(440f, ZenSidebarPolicy.clampSidebarWidthDp(600f, 1280f), 0.01f)
        assertEquals(220f, ZenSidebarPolicy.clampSidebarWidthDp(100f, 1280f), 0.01f)
        assertEquals(280f, ZenSidebarPolicy.clampSidebarWidthDp(Float.NaN, 1280f), 0.01f)
    }

    @Test
    fun `ghost drag left-docked widens right, narrows left, and collapses past floor`() {
        val density = 2f
        val viewportPx = 1280f * density

        // Dragging right +80dp widens 280dp -> 360dp
        val widened = ZenSidebarPolicy.resolveGhostDrag(
            startWidthDp = 280f,
            dragDeltaXPx = 80f * density,
            dockRight = false,
            viewportWidthPx = viewportPx,
            density = density,
        )
        assertFalse(widened.willCollapse)
        assertEquals(360f, widened.previewWidthDp, 0.01f)
        assertEquals(360f * density, widened.guideXPx, 0.01f)
        assertEquals(
            ZenSidebarPolicy.GhostCommitResult.CommitWidth(360f),
            ZenSidebarPolicy.resolveGhostCommit(widened, cancelled = false, startWidthDp = 280f, viewportWidthDp = 1280f),
        )

        // Dragging left -140dp (280 -> 140 < 160 floor) arms collapse
        val collapsed = ZenSidebarPolicy.resolveGhostDrag(
            startWidthDp = 280f,
            dragDeltaXPx = -140f * density,
            dockRight = false,
            viewportWidthPx = viewportPx,
            density = density,
        )
        assertTrue(collapsed.willCollapse)
        assertEquals(
            ZenSidebarPolicy.GhostCommitResult.CollapseToPill,
            ZenSidebarPolicy.resolveGhostCommit(collapsed, cancelled = false, startWidthDp = 280f, viewportWidthDp = 1280f),
        )

        // Cancelled collapse drag restores original width without collapsing
        assertEquals(
            ZenSidebarPolicy.GhostCommitResult.CommitWidth(280f),
            ZenSidebarPolicy.resolveGhostCommit(collapsed, cancelled = true, startWidthDp = 280f, viewportWidthDp = 1280f),
        )
    }

    @Test
    fun `ghost drag right-docked widens left, narrows right, and collapses past floor`() {
        val density = 2f
        val viewportPx = 1280f * density

        // Right-docked: dragging LEFT (-60dp) widens 280dp -> 340dp
        val widened = ZenSidebarPolicy.resolveGhostDrag(
            startWidthDp = 280f,
            dragDeltaXPx = -60f * density,
            dockRight = true,
            viewportWidthPx = viewportPx,
            density = density,
        )
        assertFalse(widened.willCollapse)
        assertEquals(340f, widened.previewWidthDp, 0.01f)
        assertEquals((1280f - 340f) * density, widened.guideXPx, 0.01f)

        // Right-docked: dragging RIGHT (+150dp -> 130dp < 160dp floor) arms collapse
        val collapsed = ZenSidebarPolicy.resolveGhostDrag(
            startWidthDp = 280f,
            dragDeltaXPx = 150f * density,
            dockRight = true,
            viewportWidthPx = viewportPx,
            density = density,
        )
        assertTrue(collapsed.willCollapse)
        assertEquals(
            ZenSidebarPolicy.GhostCommitResult.CollapseToPill,
            ZenSidebarPolicy.resolveGhostCommit(collapsed, cancelled = false, startWidthDp = 280f, viewportWidthDp = 1280f),
        )
    }

    @Test
    fun `setting state disables option on slab phones and hints on closed foldables`() {
        assertEquals(
            ZenSidebarPolicy.WideTabSettingState.ACTIVE_LARGE_SCREEN,
            ZenSidebarPolicy.resolveSettingState(isWide = true, hasHingeSensor = false),
        )
        assertEquals(
            ZenSidebarPolicy.WideTabSettingState.ACTIVE_LARGE_SCREEN,
            ZenSidebarPolicy.resolveSettingState(isWide = true, hasHingeSensor = true),
        )
        assertEquals(
            ZenSidebarPolicy.WideTabSettingState.CLOSED_FOLDABLE_HINT,
            ZenSidebarPolicy.resolveSettingState(isWide = false, hasHingeSensor = true),
        )
        assertEquals(
            ZenSidebarPolicy.WideTabSettingState.DISABLED_SLAB_PHONE,
            ZenSidebarPolicy.resolveSettingState(isWide = false, hasHingeSensor = false),
        )
    }

    @Test
    fun `AppPreferences persists and sanitizes wideTabLayoutMode and zenSidebarWidthDp`() = runBlocking {
        val dsFile = File(tempFolder.root, "zen_prefs.preferences_pb")
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val ds = PreferenceDataStoreFactory.create(scope = scope) { dsFile }
            val prefs = AppPreferences(ds)

            assertEquals(AppPreferences.WIDE_TAB_LAYOUT_CARD_VIEW, prefs.wideTabLayoutMode.first())
            assertEquals(AppPreferences.DEFAULT_ZEN_SIDEBAR_WIDTH_DP, prefs.zenSidebarWidthDp.first(), 0.01f)

            prefs.setWideTabLayoutMode(AppPreferences.WIDE_TAB_LAYOUT_ZEN_SIDEBAR)
            assertEquals(AppPreferences.WIDE_TAB_LAYOUT_ZEN_SIDEBAR, prefs.wideTabLayoutMode.first())

            prefs.setWideTabLayoutMode("INVALID_TOKEN")
            assertEquals(AppPreferences.WIDE_TAB_LAYOUT_CARD_VIEW, prefs.wideTabLayoutMode.first())

            prefs.setZenSidebarWidthDp(350f)
            assertEquals(350f, prefs.zenSidebarWidthDp.first(), 0.01f)

            prefs.setZenSidebarWidthDp(999f)
            assertEquals(AppPreferences.MAX_ZEN_SIDEBAR_WIDTH_DP, prefs.zenSidebarWidthDp.first(), 0.01f)

            prefs.setZenSidebarWidthDp(50f)
            assertEquals(AppPreferences.MIN_ZEN_SIDEBAR_WIDTH_DP, prefs.zenSidebarWidthDp.first(), 0.01f)
        } finally {
            scope.cancel()
        }
    }
}
