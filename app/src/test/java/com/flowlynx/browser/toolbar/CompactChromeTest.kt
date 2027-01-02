package com.flowlynx.browser.toolbar

import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import com.flowlynx.browser.tabs.Tab
import com.flowlynx.browser.tabs.TabPreviewCache
import com.flowlynx.browser.workspaces.Workspace
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class CompactChromeTest {
    @Test fun hideRequires48DpAndUpwardNeverReveals() {
        val state = CompactChromeState()
        state.scroll(0, 2f, false)
        state.scroll(60, 2f, false)
        assertFalse(state.hidden)
        state.scroll(96, 2f, false)
        assertTrue(state.hidden)
        state.scroll(0, 2f, false)
        assertTrue(state.hidden)
    }
    @Test fun manualRevealResetsTravelAndProtectedFlowsNeverHide() {
        val state = CompactChromeState()
        state.scroll(0, 1f, false); state.scroll(48, 1f, false)
        state.reveal()
        state.scroll(95, 1f, false)
        assertFalse(state.hidden)
        state.scroll(96, 1f, false); assertTrue(state.hidden)
        state.reveal()
        state.scroll(500, 1f, true); state.scroll(600, 1f, true)
        assertFalse(state.hidden)
        state.scroll(647, 1f, false); assertFalse(state.hidden)
    }
    @Test fun rebindDropsOldScrollBaselineWithoutRevealing() {
        val state = CompactChromeState()
        state.scroll(0, 1f, false); state.scroll(48, 1f, false)
        state.resetScroll(); state.scroll(10000, 1f, false)
        assertTrue(state.hidden)
        state.reveal(); state.resetScroll(); state.scroll(10000, 1f, false)
        assertFalse(state.hidden)
    }
    @Test fun handleClampsOnlyGlobalGeometryAndSnapsToPhysicalEdge() {
        assertEquals("LEFT", CompactHandle.side(49f, 100f))
        assertEquals("RIGHT", CompactHandle.side(50f, 100f))
        assertEquals(0f, CompactHandle.top(-1f, 200f))
        assertEquals(200f, CompactHandle.top(2f, 200f))
        assertEquals(0f, CompactHandle.top(.6f, -20f))
        assertEquals(.6f, CompactHandle.height(Float.NaN))
    }
    @Test fun safePaneAvoidsHorizontalAndVerticalHinges() {
        val vertical = ChromeFold(390, 0, 410, 900, true)
        assertEquals(ChromePane(0, 0, 390, 900), chromeSafePane(800, 900, listOf(vertical), false))
        assertEquals(ChromePane(410, 0, 800, 900), chromeSafePane(800, 900, listOf(vertical), true))
        val horizontal = ChromeFold(0, 400, 800, 430, false)
        assertEquals(ChromePane(0, 430, 800, 900), chromeSafePane(800, 900, listOf(horizontal), false))
    }
    @Test fun retiredNativeCapturesStayChargedUntilCallbackSettles() {
        val requests = TabPreviewCache.CaptureRequests()
        val id = UUID.randomUUID()
        for (invalidate in listOf<() -> Unit>({ requests.invalidate(id) }, { requests.clear() })) {
            val token = requireNotNull(requests.begin(id))
            invalidate()
            assertFalse(requests.isCurrent(id, token))
            repeat(1000) { assertNull(requests.begin(UUID.randomUUID())) }
            assertEquals(1, requests.inFlightCount())
            assertFalse(requests.complete(id, token))
            assertEquals(0, requests.inFlightCount())
        }
        val fresh = requireNotNull(requests.begin(id))
        repeat(1000) { assertNull(requests.begin(id)) }
        assertTrue(requests.complete(id, fresh))
        assertFalse(requests.complete(id, fresh))
    }
    @Test fun narrowPreferredFoldPaneUsesOppositeUsablePane() {
        assertEquals(ChromePane(40, 0, 800, 900), chromeSafePane(800, 900, listOf(ChromeFold(20, 0, 40, 900, true)), false))
        assertEquals(ChromePane(0, 0, 760, 900), chromeSafePane(800, 900, listOf(ChromeFold(760, 0, 780, 900, true)), true))
        assertEquals(ChromePane(0, 0, 800, 840), chromeSafePane(800, 900, listOf(ChromeFold(0, 840, 800, 880, false)), true))
        assertEquals(ChromePane(0, 40, 800, 100), chromeSafePane(800, 100, listOf(ChromeFold(0, 20, 800, 40, false)), false))
    }
    @Test fun foldSelectionUsesCompleteGroupAndScrollFallbackNeverSpansHinge() {
        assertEquals(ChromePane(20, 0, 800, 900), chromeSafePane(800, 900,
            listOf(ChromeFold(-10, 0, 20, 900, true)), false))
        assertEquals(ChromePane(0, 20, 800, 900), chromeSafePane(800, 900,
            listOf(ChromeFold(0, -10, 800, 20, false)), false))
        val horizontal = ChromeFold(0, 600, 800, 790, false)
        assertEquals(ChromePane(0, 0, 800, 600), chromeSafePane(800, 900, listOf(horizontal), false,
            fitsControls = { w, h -> w >= 200 && h >= 300 }))
        val vertical = ChromeFold(140, 0, 160, 900, true)
        assertEquals(ChromePane(160, 0, 800, 900), chromeSafePane(800, 900, listOf(vertical), false,
            fitsControls = { w, h -> w >= 240 && h >= 64 }))
        assertEquals(ChromePane(0, 0, 800, 600), chromeSafePane(800, 900, listOf(horizontal), false,
            fitsControls = { _, _ -> false }))
    }
    @Test fun handleWriterPersistsOnlyGeometryAndRetainsLegacyMode() = kotlinx.coroutines.runBlocking {
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO + kotlinx.coroutines.SupervisorJob())
        val dir = java.nio.file.Files.createTempDirectory("compact-handle-prefs").toFile()
        try {
            val store = androidx.datastore.preferences.core.PreferenceDataStoreFactory.create(scope = scope) {
                java.io.File(dir, "test.preferences_pb")
            }
            val preferences = com.flowlynx.browser.storage.AppPreferences(store)
            preferences.setTabSwitcherMode("COMPACT_LIST")
            preferences.setHandlePosition("LEFT", 2f)
            assertEquals("LEFT" to 1f, preferences.handlePosition.first())
            preferences.setHandlePosition("INVALID", .2f)
            assertEquals("LEFT" to 1f, preferences.handlePosition.first())
            assertEquals(setOf("tab_switcher_mode", "compact_handle_side", "compact_handle_height"),
                store.data.first().asMap().keys.map { it.name }.toSet())
            assertEquals("COMPACT_LIST", preferences.resolvedTabSwitcherMode())
        } finally { scope.cancel(); dir.deleteRecursively() }
    }
    @Test fun ownedCountsExcludeDismissalsAndDoNotCountForeignPins() {
        val suspended = Tab()
        val pin = Tab(isSharedPinned = true)
        val ws = Workspace("A long workspace name", "A", mutableListOf(suspended, pin, Tab(pendingDelete = true), Tab(pendingDismiss = true)))
        val foreign = Workspace("Foreign", "B", mutableListOf(Tab(isSharedPinned = true)))
        assertEquals(2, ws.visibleCount()); assertEquals(1, foreign.visibleCount())
        assertEquals(0, Workspace("Empty", "E").visibleCount())
    }

    @Test fun autoMorphGatingBlocksScrollAndNavigationCollapseWhenDisabled() {
        val state = CompactChromeState()
        assertTrue(state.autoMorphEnabled)
        state.autoMorphEnabled = false
        state.scroll(0, 1f, false)
        state.scroll(120, 1f, false)
        assertFalse(state.hidden)
        state.collapseForNavigation(protected = false)
        assertFalse(state.hidden)

        state.autoMorphEnabled = true
        state.collapseForNavigation(protected = true)
        assertFalse(state.hidden)
        state.collapseForNavigation(protected = false)
        assertTrue(state.hidden)
        state.reveal()
        assertFalse(state.hidden)
    }

    @Test fun manualBubbleCollapseWorksEvenWhenAutoMorphDisabledAndHonorsProtected() {
        val state = CompactChromeState()
        state.autoMorphEnabled = false
        assertFalse(state.collapseManually(protected = true))
        assertFalse(state.hidden)
        assertTrue(state.collapseManually(protected = false))
        assertTrue(state.hidden)
        state.reveal()
        assertFalse(state.hidden)
    }

    @Test fun bubbleArrowRotationPointsInwardOnPhoneAndWide() {
        // Phone: lower region points up (0°), upper region points down (180°).
        assertEquals(0f, BubbleGeometry.arrowRotationDegrees(false, 300f, 500f, 56f, 400f, 800f), 0.001f)
        assertEquals(180f, BubbleGeometry.arrowRotationDegrees(false, 300f, 100f, 56f, 400f, 800f), 0.001f)
        // Wide: right half points left (-90°), left half points right (+90°).
        assertEquals(-90f, BubbleGeometry.arrowRotationDegrees(true, 700f, 400f, 56f, 800f, 900f), 0.001f)
        assertEquals(90f, BubbleGeometry.arrowRotationDegrees(true, 20f, 400f, 56f, 800f, 900f), 0.001f)
    }

    @Test fun bubbleDragReleaseClampsToSafePaneAndHonorsMagneticSnapSetting() {
        val paneW = 400f
        val paneH = 800f
        val size = 56f
        val inset = 12f

        // Magnetic snap enabled: snaps X to nearest 12px inset while clamping Y.
        val snapLeft = BubbleGeometry.resolveReleasePosition(120f, -50f, size, paneW, paneH, inset, magneticSnap = true)
        assertEquals(12f, snapLeft.xPx, 0.001f)
        assertEquals(12f, snapLeft.yPx, 0.001f)

        val snapRight = BubbleGeometry.resolveReleasePosition(260f, 950f, size, paneW, paneH, inset, magneticSnap = true)
        assertEquals(paneW - size - inset, snapRight.xPx, 0.001f)
        assertEquals(paneH - size - inset, snapRight.yPx, 0.001f)

        // Magnetic snap disabled: keeps clamped X without snapping to an edge.
        val freeMid = BubbleGeometry.resolveReleasePosition(160f, 300f, size, paneW, paneH, inset, magneticSnap = false)
        assertEquals(160f, freeMid.xPx, 0.001f)
        assertEquals(300f, freeMid.yPx, 0.001f)

        // Non-finite coordinates fall back safely inside inset bounds.
        val nonFinite = BubbleGeometry.clampPosition(Float.NaN, Float.POSITIVE_INFINITY, size, paneW, paneH, inset)
        assertEquals(12f, nonFinite.xPx, 0.001f)
        assertEquals(12f, nonFinite.yPx, 0.001f)
    }

    @Test fun bubbleMorphVectorTargetsExactCenterAndBubbleOverBarScale() {
        val phoneVector = BubbleGeometry.morphVector(
            barLeftPx = 12f,
            barTopPx = 726f,
            barWidthPx = 366f,
            barHeightPx = 62f,
            bubbleXPx = 322f,
            bubbleYPx = 400f,
            bubbleSizePx = 56f,
        )
        assertEquals((322f + 28f) - (12f + 183f), phoneVector.dxPx, 0.001f)
        assertEquals((400f + 28f) - (726f + 31f), phoneVector.dyPx, 0.001f)
        assertEquals(56f / 366f, phoneVector.scaleX, 0.0001f)
        assertEquals(56f / 62f, phoneVector.scaleY, 0.0001f)

        val railVector = BubbleGeometry.morphVector(
            barLeftPx = 14f,
            barTopPx = 200f,
            barWidthPx = 72f,
            barHeightPx = 400f,
            bubbleXPx = 12f,
            bubbleYPx = 500f,
            bubbleSizePx = 56f,
        )
        assertEquals(56f / 72f, railVector.scaleX, 0.0001f)
        assertEquals(56f / 400f, railVector.scaleY, 0.0001f)
    }

    @Test fun bubbleGestureExclusionRectIsBoundedToVisibleBubbleAndCappedAt200Dp() {
        val normal = BubbleGeometry.exclusionRectPx(bubbleXPx = 12f, bubbleYPx = 240f, bubbleSizePx = 112f, density = 2f)
        assertEquals(112, normal.width)
        assertEquals(112, normal.height)
        assertTrue(normal.height <= (200f * 2f).toInt())

        val oversized = BubbleGeometry.exclusionRectPx(bubbleXPx = -10f, bubbleYPx = -5f, bubbleSizePx = 700f, density = 2f)
        assertEquals(0, oversized.left)
        assertEquals(0, oversized.top)
        assertEquals(400, oversized.height)
    }

    @Test fun wideOmniboxPopoutWidthAndBubbleRailSideFollowSpec() {
        assertEquals(296f, BubbleGeometry.omniboxPopoutWidthDp(400f), 0.001f)
        assertEquals(350f, BubbleGeometry.omniboxPopoutWidthDp(800f), 0.001f)
        assertEquals("LEFT", BubbleGeometry.railSideForBubble(12f, 56f, 800f))
        assertEquals("RIGHT", BubbleGeometry.railSideForBubble(732f, 56f, 800f))
        assertEquals(
            com.flowlynx.browser.storage.AppPreferences.SIDE_RAIL_LEFT,
            BubbleGeometry.bubbleSideForWideDock(railRight = false),
        )
        assertEquals(
            com.flowlynx.browser.storage.AppPreferences.SIDE_RAIL_RIGHT,
            BubbleGeometry.bubbleSideForWideDock(railRight = true),
        )
        assertEquals(62f, BubbleGeometry.PHONE_PILL_HEIGHT_DP, 0.001f)
        assertEquals(72f, BubbleGeometry.WIDE_RAIL_WIDTH_DP, 0.001f)
        assertEquals(46f, BubbleGeometry.BUBBLE_SIZE_DP, 0.001f)
        assertEquals(48f, BubbleGeometry.BUBBLE_TOUCH_TARGET_DP, 0.001f)
        assertEquals(0.78f, BubbleGeometry.SPATIAL_SPRING_DAMPING, 0.001f)
        assertEquals(31f, com.flowlynx.ui.theme.FlowlynxRadii.Default.phonePill.value, 0.001f)
        assertEquals(36f, com.flowlynx.ui.theme.FlowlynxRadii.Default.wideRail.value, 0.001f)
        assertEquals(22f, com.flowlynx.ui.theme.FlowlynxRadii.Default.bubble.value, 0.001f)
    }

    @Test fun bubblePreferencesDefaultTrueAndPersistCleanly() = kotlinx.coroutines.runBlocking {
        assertTrue(com.flowlynx.browser.storage.AppPreferences.resolveAutoMorphBubble(null))
        assertTrue(com.flowlynx.browser.storage.AppPreferences.resolveBubbleMagneticSnap(null))
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO + kotlinx.coroutines.SupervisorJob())
        val dir = java.nio.file.Files.createTempDirectory("bubble-prefs").toFile()
        try {
            val store = androidx.datastore.preferences.core.PreferenceDataStoreFactory.create(scope = scope) {
                java.io.File(dir, "test.preferences_pb")
            }
            val preferences = com.flowlynx.browser.storage.AppPreferences(store)
            assertTrue(preferences.autoMorphBubble.first())
            assertTrue(preferences.bubbleMagneticSnap.first())

            preferences.setAutoMorphBubble(false)
            preferences.setBubbleMagneticSnap(false)
            assertFalse(preferences.autoMorphBubble.first())
            assertFalse(preferences.bubbleMagneticSnap.first())
            assertEquals(
                setOf("auto_morph_bubble", "bubble_magnetic_snap"),
                store.data.first().asMap().keys.map { it.name }.toSet(),
            )

            preferences.setAutoMorphBubble(true)
            preferences.setBubbleMagneticSnap(true)
            assertTrue(preferences.autoMorphBubble.first())
            assertTrue(preferences.bubbleMagneticSnap.first())
        } finally {
            scope.cancel()
            dir.deleteRecursively()
        }
    }

    @Test fun bubbleOpacityIsTranslucentAtRestAndBrightensWhileDragging() {
        assertTrue(BubbleGeometry.BUBBLE_IDLE_ALPHA in 0.35f..0.75f)
        assertTrue(BubbleGeometry.BUBBLE_CONTAINER_ALPHA in 0.50f..0.85f)
        assertTrue(BubbleGeometry.BUBBLE_DRAG_ALPHA > BubbleGeometry.BUBBLE_IDLE_ALPHA)
        assertTrue(BubbleGeometry.BUBBLE_DRAG_ALPHA <= 1f)
    }

    @Test fun snackbarFastSwipeDismissWorksBidirectionallyLeftAndRight() {
        val density = 2f
        val barWidth = 600f
        // Distance dismiss in both directions (>= min(150px, 144px) = 144px).
        assertTrue(SnackbarSwipeDismiss.shouldDismiss(dxPx = 150f, widthPx = barWidth, velocityPxPerSec = 0f, density = density))
        assertTrue(SnackbarSwipeDismiss.shouldDismiss(dxPx = -150f, widthPx = barWidth, velocityPxPerSec = 0f, density = density))
        // Fast flick dismiss in both directions (>= 24dp = 48px and >= 600dp/s = 1200px/s).
        assertTrue(SnackbarSwipeDismiss.shouldDismiss(dxPx = 60f, widthPx = barWidth, velocityPxPerSec = 1400f, density = density))
        assertTrue(SnackbarSwipeDismiss.shouldDismiss(dxPx = -60f, widthPx = barWidth, velocityPxPerSec = -1400f, density = density))
        // Opposite-direction pull-back or tiny accidental drag never dismisses.
        assertFalse(SnackbarSwipeDismiss.shouldDismiss(dxPx = 60f, widthPx = barWidth, velocityPxPerSec = -1400f, density = density))
        assertFalse(SnackbarSwipeDismiss.shouldDismiss(dxPx = 20f, widthPx = barWidth, velocityPxPerSec = 200f, density = density))
        assertFalse(SnackbarSwipeDismiss.shouldDismiss(dxPx = -20f, widthPx = barWidth, velocityPxPerSec = -200f, density = density))
    }

    @Test fun verticalShortVideoDetectionTucksBubbleOnShortsAndLeavesNormalPagesFullSize() {
        assertTrue(BubbleGeometry.isVerticalShortVideoUrl("https://m.youtube.com/shorts/abc123"))
        assertTrue(BubbleGeometry.isVerticalShortVideoUrl("https://www.youtube.com/shorts/xyz789?feature=share"))
        assertTrue(BubbleGeometry.isVerticalShortVideoUrl("https://www.instagram.com/reel/abc/"))
        assertTrue(BubbleGeometry.isVerticalShortVideoUrl("https://www.tiktok.com/@user/video/123"))
        assertFalse(BubbleGeometry.isVerticalShortVideoUrl("https://m.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertFalse(BubbleGeometry.isVerticalShortVideoUrl("https://example.com/"))
        assertFalse(BubbleGeometry.isVerticalShortVideoUrl(""))
        assertFalse(BubbleGeometry.isVerticalShortVideoUrl(null))
        assertTrue(BubbleGeometry.SHORTS_TUCK_WIDTH_DP < BubbleGeometry.BUBBLE_SIZE_DP / 2f)
    }

    @Test fun scrollUpRevealIsOffByDefaultAndRevealsWhenEnabled() {
        val state = CompactChromeState()
        assertFalse(state.scrollUpRevealEnabled)
        state.scroll(0, 2f, false)
        state.scroll(120, 2f, false)
        assertTrue(state.hidden)
        // Default OFF: scrolling upward keeps bubble collapsed.
        state.scroll(0, 2f, false)
        assertTrue(state.hidden)

        // Opt-in ON: scrolling upward past 36dp reveals the bar cleanly.
        state.scrollUpRevealEnabled = true
        state.scroll(200, 2f, false)
        state.scroll(150, 2f, false) // 25dp upward -> still hidden
        assertTrue(state.hidden)
        state.scroll(120, 2f, false) // 40dp total upward -> revealed!
        assertFalse(state.hidden)
    }

    @Test fun bubbleOpacitySanitizesWithinSafetyFloorAndPersists() = kotlinx.coroutines.runBlocking {
        assertEquals(0.20f, com.flowlynx.browser.storage.AppPreferences.sanitizeBubbleAlpha(0f), 0.001f)
        assertEquals(0.20f, com.flowlynx.browser.storage.AppPreferences.sanitizeBubbleAlpha(-0.5f), 0.001f)
        assertEquals(1.0f, com.flowlynx.browser.storage.AppPreferences.sanitizeBubbleAlpha(1.8f), 0.001f)
        assertEquals(0.62f, com.flowlynx.browser.storage.AppPreferences.sanitizeBubbleAlpha(Float.NaN), 0.001f)
        assertEquals("75%", com.flowlynx.browser.storage.AppPreferences.formatBubbleAlphaPercent(0.75f))
        assertEquals(1.0f, BubbleGeometry.resolvedBubbleContainerAlpha(1.0f), 0.001f)
        assertEquals(BubbleGeometry.BUBBLE_CONTAINER_ALPHA, BubbleGeometry.resolvedBubbleContainerAlpha(0.62f), 0.001f)
        assertEquals(BubbleGeometry.BUBBLE_MIN_CONTAINER_ALPHA, BubbleGeometry.resolvedBubbleContainerAlpha(0.20f), 0.001f)

        // Dual-contrast rim and glyph floors stay legible even at minimum 20% glass fill.
        assertTrue(BubbleGeometry.resolvedBubbleOuterHaloAlpha(0.20f) >= 0.40f)
        assertTrue(BubbleGeometry.resolvedBubbleInnerStrokeAlpha(0.20f) >= 0.55f)
        assertTrue(BubbleGeometry.resolvedBubbleGlyphAlpha(0.20f) >= 0.70f)
        assertTrue(BubbleGeometry.resolvedBubbleOuterHaloAlpha(1.0f) >= BubbleGeometry.resolvedBubbleOuterHaloAlpha(0.20f))
        assertTrue(BubbleGeometry.resolvedBubbleInnerStrokeAlpha(1.0f) >= BubbleGeometry.resolvedBubbleInnerStrokeAlpha(0.20f))
        assertTrue(BubbleGeometry.resolvedBubbleGlyphAlpha(1.0f) >= BubbleGeometry.resolvedBubbleGlyphAlpha(0.20f))

        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO + kotlinx.coroutines.SupervisorJob())
        val dir = java.nio.file.Files.createTempDirectory("bubble-opacity-prefs").toFile()
        try {
            val store = androidx.datastore.preferences.core.PreferenceDataStoreFactory.create(scope = scope) {
                java.io.File(dir, "test.preferences_pb")
            }
            val preferences = com.flowlynx.browser.storage.AppPreferences(store)
            assertFalse(preferences.bubbleScrollUpReveal.first())
            assertFalse(preferences.bubbleAnchored.first())
            assertEquals(0.62f, preferences.bubbleAlpha.first(), 0.001f)
            preferences.setBubbleScrollUpReveal(true)
            preferences.setBubbleAnchored(true)
            preferences.setBubbleAlpha(0.85f)
            assertTrue(preferences.bubbleScrollUpReveal.first())
            assertTrue(preferences.bubbleAnchored.first())
            assertEquals(0.85f, preferences.bubbleAlpha.first(), 0.001f)
        } finally {
            scope.cancel()
            dir.deleteRecursively()
        }
    }

    @Test fun anchoredBubbleLocksToFactoryDefaultStartPositionIgnoringPriorDrag() {
        val phoneAnchored = BubbleGeometry.anchoredRestingPosition(
            wide = false,
            railRight = false,
            bubbleSizePx = 46f,
            paneWidthPx = 400f,
            paneHeightPx = 800f,
            insetPx = 12f,
        )
        val factoryDefault = BubbleGeometry.restingPosition(
            handleSide = com.flowlynx.browser.storage.AppPreferences.DEFAULT_HANDLE_SIDE,
            handleHeight = com.flowlynx.browser.storage.AppPreferences.DEFAULT_HANDLE_HEIGHT,
            bubbleSizePx = 46f,
            paneWidthPx = 400f,
            paneHeightPx = 800f,
            insetPx = 12f,
        )
        assertEquals(factoryDefault, phoneAnchored)

        val wideLeftAnchored = BubbleGeometry.anchoredRestingPosition(
            wide = true,
            railRight = false,
            bubbleSizePx = 46f,
            paneWidthPx = 900f,
            paneHeightPx = 700f,
            insetPx = 12f,
        )
        assertEquals(12f, wideLeftAnchored.xPx, 0.001f)
        assertEquals(
            BubbleGeometry.restingPosition(
                handleSide = com.flowlynx.browser.storage.AppPreferences.SIDE_RAIL_LEFT,
                handleHeight = com.flowlynx.browser.storage.AppPreferences.DEFAULT_HANDLE_HEIGHT,
                bubbleSizePx = 46f,
                paneWidthPx = 900f,
                paneHeightPx = 700f,
                insetPx = 12f,
            ),
            wideLeftAnchored,
        )
    }
}
