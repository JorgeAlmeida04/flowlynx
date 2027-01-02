package com.flowlynx.browser.tabs

import android.content.Context
import android.graphics.Bitmap
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.dp
import com.flowlynx.browser.toolbar.SafeChromeOverlay
import com.flowlynx.browser.toolbar.SwipeDismissUndoHostLayout
import com.flowlynx.browser.workspaces.WorkspaceTheme
import com.flowlynx.ui.theme.Flowlynx_Theme
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * In-window, zero-flash Tab Manager overlay hosted directly inside `MainActivity`'s
 * root FrameLayout.
 *
 * Eliminates every source of native Dialog/BottomSheet flash on both phones and
 * high-res tablets:
 * - Zero separate Android Window or SurfaceFlinger layer swap
 * - Zero `onWindowFocusChanged` / `BottomSheetBehavior` Frame-1 layout jump
 * - Zero `withTimeoutOrNull` / `snapshotFlow` stall: computes an exact mathematical
 *   card target rect on Frame 0 and seamlessly refines from `onPreviewBounds` on Frame 1
 * - 1:1 lockstep toolbar progress callback so the Phone pill / Tablet rail glides
 *   away and back in exact sync with the live webpage minimizing into its card.
 */
internal class TabOverviewOverlay(
    private val context: Context,
    private val onProgressChanged: (Float) -> Unit,
    private val onHidden: () -> Unit,
) {
    private companion object {
        const val OPEN_SPRING_DAMPING = 0.88f
        const val OPEN_SPRING_STIFFNESS = 360f
        const val CLOSE_SPRING_DAMPING = 0.92f
        const val CLOSE_SPRING_STIFFNESS = 460f
        const val HERO_VISIBILITY_THRESHOLD = 0.002f
    }
    private var presentation by mutableStateOf<TabsSheet.Presentation?>(null)
    private var open by mutableStateOf(false)
    private var closing by mutableStateOf(false)
    private var scrubControlled by mutableStateOf(false)
    private var sessionNonce by mutableIntStateOf(0)

    private val heroProgressState = mutableFloatStateOf(0f)
    private var motionTabId by mutableStateOf<UUID?>(null)
    private var motionBitmap by mutableStateOf<Bitmap?>(null)
    private var heroOverlayActive by mutableStateOf(false)

    private val previewBounds = mutableMapOf<UUID, Rect>()
    private var coordinatorRevision by mutableIntStateOf(0)
    private var rebindRevision by mutableIntStateOf(0)
    private var searchRequestRevision by mutableIntStateOf(0)
    private var pendingSearchOpen by mutableStateOf(false)
    private var selectorIndex = 0
    private var selectorOffset = 0
    private var collapseWorkspaceList: (() -> Boolean)? = null
    private var handledCrossSearchChord = false
    private var hostOriginInRoot by mutableStateOf(Offset.Zero)
    private var hostSizePx by mutableStateOf(androidx.compose.ui.unit.IntSize.Zero)

    private val composeView: ComposeView = ComposeView(context).apply {
        isSaveEnabled = false
        isSaveFromParentEnabled = false
        isClickable = true
        isFocusable = true
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setContent { OverlayContent() }
    }

    private val nativeUndoHost: SwipeDismissUndoHostLayout = SwipeDismissUndoHostLayout(context).apply {
        id = android.R.id.content
        isSaveEnabled = false
        // Clear both the bottom New Workspace / + New Tab row (~64dp) and the
        // Workspace Switcher Dock pills (~68dp) above it so the Undo banner
        // never obscures workspace switching in Tab Overview.
        val overviewBottomDockClearancePx = (140f * context.resources.displayMetrics.density).toInt()
        setPadding(0, 0, 0, overviewBottomDockClearancePx)
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(this) { hostView, insets ->
            val safe = insets.getInsets(
                androidx.core.view.WindowInsetsCompat.Type.systemBars() or
                    androidx.core.view.WindowInsetsCompat.Type.displayCutout(),
            )
            hostView.setPadding(safe.left, safe.top, safe.right, safe.bottom + overviewBottomDockClearancePx)
            insets
        }
    }

    internal val undoHost: FrameLayout
        get() = nativeUndoHost

    val isVisible: Boolean get() = open && presentation != null
    val isClosing: Boolean get() = closing
    val isPrepared: Boolean get() = presentation != null

    /**
     * Compose the hidden overview tree ahead of time. Keeps the overlay's
     * ComposeView attached and laid out while INVISIBLE so the first tap on the
     * Tab Manager only has to update state and make the view visible instead
     * of paying a cold Compose composition + layout pass on the main thread.
     */
    fun prewarm(next: TabsSheet.Presentation) {
        if (open || closing) return
        if (presentation == null) {
            presentation = next
            view.visibility = View.INVISIBLE
        }
    }

    /** Refresh the warm hidden tree after tab/workspace/title changes without opening it. */
    fun updateHidden(next: TabsSheet.Presentation) {
        if (open || closing || presentation == null) return
        if (presentation?.workspaceId != next.workspaceId) previewBounds.clear()
        presentation = next
    }
    val workspaceId: UUID? get() = presentation?.workspaceId
    val isScrubControlled: Boolean get() = scrubControlled

    fun disposeComposition() {
        composeView.disposeComposition()
    }

    val view: FrameLayout = FrameLayout(context).apply {
        visibility = View.GONE
        isSaveEnabled = false
        isSaveFromParentEnabled = false
        addView(
            composeView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
        addView(
            nativeUndoHost,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
    }

    /** Show (or smoothly rebind) the in-window Tab Manager with zero window creation delay. */
    fun show(
        next: TabsSheet.Presentation,
        heroBitmap: Bitmap?,
        initialScrubProgress: Float? = null,
        openSearch: Boolean = false,
    ) {
        val motion = OverviewMotion.enabled(context)
        val alreadyShowing = open && presentation != null && !closing
        if (alreadyShowing && initialScrubProgress == null) {
            updatePresentation(next)
            if (openSearch) openCrossWorkspaceSearch()
            return
        }
        // Interrupted close: reverse smoothly from the current progress instead of
        // restarting from zero, so rapid tap-tap-tap never snaps or flashes.
        val reversingClose = open && closing && presentation != null &&
            initialScrubProgress == null && motion
        if (reversingClose) {
            val resumedP = OverviewMotion.clampProgress(heroProgressState.floatValue)
            presentation = next
            closing = false
            scrubControlled = false
            motionTabId = next.activeTabId?.let { runCatching { UUID.fromString(it) }.getOrNull() }
            val resolvedBitmap = heroBitmap?.takeUnless { it.isRecycled }
                ?: motionTabId?.let { snapshotFor(next, it) }
            motionBitmap = resolvedBitmap
            heroOverlayActive = resolvedBitmap != null && next.pageViewport != null && !next.pageViewport.isEmpty
            heroProgressState.floatValue = resumedP
            onProgressChanged(resumedP)
            open = true
            sessionNonce++
            if (openSearch) {
                pendingSearchOpen = true
                searchRequestRevision++
            }
            view.visibility = View.VISIBLE
            return
        }
        val sameWorkspace = presentation?.workspaceId == next.workspaceId
        if (!sameWorkspace) previewBounds.clear()
        presentation = next
        closing = false
        scrubControlled = initialScrubProgress != null && motion
        motionTabId = next.activeTabId?.let { runCatching { UUID.fromString(it) }.getOrNull() }
        val resolvedBitmap = heroBitmap?.takeUnless { it.isRecycled } ?: motionTabId?.let { snapshotFor(next, it) }
        motionBitmap = if (motion) resolvedBitmap else null
        heroOverlayActive = motion && motionBitmap != null && next.pageViewport != null && !next.pageViewport.isEmpty
        val startProgress = when {
            !motion -> 1f
            initialScrubProgress != null -> OverviewMotion.clampProgress(initialScrubProgress)
            else -> 0f
        }
        heroProgressState.floatValue = startProgress
        onProgressChanged(startProgress)
        open = true
        sessionNonce++
        if (openSearch) {
            pendingSearchOpen = true
            searchRequestRevision++
        }
        view.visibility = View.VISIBLE
    }

    /** Rebind to a new workspace presentation while already open (cross-fades inside Compose). */
    fun updatePresentation(next: TabsSheet.Presentation): Boolean {
        if (!open || closing) return false
        previewBounds.clear()
        presentation = next
        motionTabId = next.activeTabId?.let { runCatching { UUID.fromString(it) }.getOrNull() }
        motionBitmap = null
        heroOverlayActive = false
        scrubControlled = false
        heroProgressState.floatValue = 1f
        onProgressChanged(1f)
        coordinatorRevision++
        rebindRevision++
        if (!pendingSearchOpen) searchRequestRevision = 0
        return true
    }

    fun setScrubProgress(progress: Float) {
        if (!open || closing) return
        val p = OverviewMotion.clampProgress(progress)
        scrubControlled = true
        heroProgressState.floatValue = p
        onProgressChanged(p)
        val current = presentation
        if (!heroOverlayActive && motionBitmap == null && current != null) {
            val id = motionTabId
            val bmp = id?.let { snapshotFor(current, it) }
            if (bmp != null && current.pageViewport != null && !current.pageViewport.isEmpty) {
                motionBitmap = bmp
                heroOverlayActive = true
            }
        }
    }

    fun commitScrub() {
        if (!open || closing) return
        scrubControlled = false
    }

    /**
     * Seamlessly promote a freshly captured live bitmap into an active hero
     * transition so an interactive scrub or rapid tab-overview open never
     * flashes an outdated preview frame.
     */
    fun updateHeroBitmap(tabId: UUID, bitmap: Bitmap) {
        if (!open || closing || bitmap.isRecycled) return
        if (motionTabId == tabId) {
            motionBitmap = bitmap
        }
    }

    fun refreshOwnedState() {
        coordinatorRevision++
    }

    fun openCrossWorkspaceSearch() {
        if (!open || closing) return
        pendingSearchOpen = true
        searchRequestRevision++
    }

    fun collapseTransient(): Boolean = collapseWorkspaceList?.invoke() == true

    fun handleKeyEvent(event: KeyEvent): Boolean {
        if (!open || closing) return false
        if (event.keyCode == KeyEvent.KEYCODE_K && (event.isCtrlPressed || event.isMetaPressed)) {
            return when (event.action) {
                KeyEvent.ACTION_DOWN -> {
                    if (event.repeatCount != 0) return false
                    handledCrossSearchChord = true
                    openCrossWorkspaceSearch()
                    true
                }
                KeyEvent.ACTION_UP -> {
                    if (!handledCrossSearchChord) return false
                    handledCrossSearchChord = false
                    true
                }
                else -> false
            }
        }
        return false
    }

    /** Smoothly expand the selected/active tab card back to full-screen and hide. */
    fun dismissAnimated(targetTabId: UUID? = null) {
        val current = presentation
        if (!open || current == null || closing) return
        if (!OverviewMotion.enabled(context)) {
            dismissImmediate()
            return
        }
        val resolvedId = targetTabId
            ?: current.currentActiveId()?.let { runCatching { UUID.fromString(it) }.getOrNull() }
            ?: motionTabId
        motionTabId = resolvedId
        val bmp = resolvedId?.let { snapshotFor(current, it) }
        motionBitmap = bmp
        heroOverlayActive = bmp != null && current.pageViewport != null && !current.pageViewport.isEmpty
        scrubControlled = false
        closing = true
    }

    /** Immediately hide without animation (e.g., opening another sheet or Activity stop). */
    fun dismissImmediate() {
        val wasOpen = open || closing
        val onDismissCallback = presentation?.onDismissed
        open = false
        closing = false
        scrubControlled = false
        heroOverlayActive = false
        motionBitmap = null
        motionTabId = null
        collapseWorkspaceList = null
        heroProgressState.floatValue = 0f
        onProgressChanged(0f)
        // Keep the presentation + Compose tree alive while invisible so the next
        // open is a warm state update instead of a cold composition/layout pass.
        view.visibility = View.INVISIBLE
        if (wasOpen) {
            runCatching { onDismissCallback?.invoke() }
            onHidden()
        }
    }

    private fun finishAnimatedDismiss() {
        dismissImmediate()
    }

    private fun snapshotFor(pres: TabsSheet.Presentation, id: UUID): Bitmap? {
        val tab = pres.tabs.firstOrNull { it.id == id && !it.pendingDelete && !it.pendingDismiss } ?: return null
        if (tab.session == null || !tab.previewDocumentReady || tab.certBlocked || tab.isCrashed || tab.restoreFailed || tab.loadFailed) {
            return null
        }
        if ((tab.isPrivate || pres.isPrivateWorkspace) && !pres.privatePreviewsSecure) return null
        return TabPreviewCache.get(id)?.takeUnless { it.isRecycled }
    }

    private fun isPresentationPrivate(target: TabsSheet.Presentation): Boolean =
        target.isPrivateWorkspace || target.workspaces.any { it.id == target.workspaceId && it.isPrivate }

    private fun themeForPresentation(target: TabsSheet.Presentation): String =
        target.workspaces.firstOrNull { it.id == target.workspaceId }?.theme ?: WorkspaceTheme.THEME_SYSTEM

    /**
     * Deterministic Frame-0 card preview rect estimate in overlay-local pixels.
     * Matches `CompactTabOverview`'s centered card proportions (`min(0.78 * w, 360dp)`)
     * so the hero minimize animation starts on Frame 0 with zero delay and gets
     * subpixel-refined by `onPreviewBounds` on Frame 1.
     */
    private fun estimatedCardPreviewRect(
        rootWidthPx: Float,
        rootHeightPx: Float,
        density: Float,
        hasPins: Boolean,
        safeTopPx: Float,
        safeBottomPx: Float,
    ): Rect {
        if (rootWidthPx <= 0f || rootHeightPx <= 0f) return Rect.Zero
        val cardWidthPx = minOf(rootWidthPx * 0.78f, 360f * density)
        val innerPaddingPx = 10f * density
        val left = (rootWidthPx - cardWidthPx) / 2f + innerPaddingPx
        val right = left + (cardWidthPx - innerPaddingPx * 2f).coerceAtLeast(48f)
        // Match SafeChromeOverlay systemBars/cutout + handle (19dp) + header (52dp) + optional pins (52dp)
        // + list vertical padding (8dp) + card padding (10dp) + card title header (38dp) + spacing (8dp).
        val topChromePx = (if (hasPins) 187f else 135f) * density
        val bottomDockReservePx = 148f * density
        val top = safeTopPx + topChromePx
        val bottom = (rootHeightPx - safeBottomPx - bottomDockReservePx - innerPaddingPx)
            .coerceAtLeast(top + 120f * density)
        return Rect(left, top, right, bottom)
    }

    @Composable
    private fun OverlayContent() {
        val current = presentation ?: return

        val motion = rememberOverviewMotionEnabled()
        val focus = LocalFocusManager.current
        val density = LocalDensity.current
        val dockIndicatorMemory = remember { WorkspaceDockIndicatorMemory() }
        val contentScale = remember { Animatable(1f) }
        val radius20Px = with(density) { PageCardGeometry.PREVIEW_CORNER_RADIUS_DP.dp.toPx() }
        val safeInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
        val safeTopPx = safeInsets.getTop(density).toFloat()
        val safeBottomPx = safeInsets.getBottom(density).toFloat()

        LaunchedEffect(current.workspaceId, open) { if (open) focus.clearFocus(force = true) }

        // Main hero open / close animation driver. Runs only while open; prewarm stays idle.
        LaunchedEffect(open, sessionNonce, closing, motion, scrubControlled) {
            if (!open) {
                contentScale.snapTo(1f)
                return@LaunchedEffect
            }
            if (scrubControlled) {
                contentScale.snapTo(1f)
                if (!motion) {
                    scrubControlled = false
                    heroOverlayActive = false
                    motionBitmap = null
                    val snapped = if (closing) 0f else 1f
                    heroProgressState.floatValue = snapped
                    onProgressChanged(snapped)
                    if (closing) finishAnimatedDismiss()
                }
                return@LaunchedEffect
            }
            val target = if (closing) 0f else 1f
            val scaleTarget = if (closing) 0.94f else 1f
            val start = OverviewMotion.clampProgress(heroProgressState.floatValue)
            if (motion) {
                val hasHero = motionBitmap != null && current.pageViewport != null && !current.pageViewport.isEmpty
                heroOverlayActive = hasHero
                if (!hasHero && !closing) contentScale.snapTo(0.94f)
                // Anchor the spring start after Frame 0 paints so initial visibility / texture
                // upload work never eats the first 80-100ms of the hero flight.
                withFrameNanos { }
                val heroSpec = if (closing) {
                    spring(
                        dampingRatio = CLOSE_SPRING_DAMPING,
                        stiffness = CLOSE_SPRING_STIFFNESS,
                        visibilityThreshold = HERO_VISIBILITY_THRESHOLD,
                    )
                } else {
                    spring(
                        dampingRatio = OPEN_SPRING_DAMPING,
                        stiffness = OPEN_SPRING_STIFFNESS,
                        visibilityThreshold = HERO_VISIBILITY_THRESHOLD,
                    )
                }
                coroutineScope {
                    launch {
                        animate(
                            initialValue = start,
                            targetValue = target,
                            animationSpec = heroSpec,
                        ) { value, _ ->
                            val clamped = OverviewMotion.clampProgress(value)
                            heroProgressState.floatValue = clamped
                            onProgressChanged(clamped)
                        }
                    }
                    launch {
                        if (hasHero) {
                            contentScale.snapTo(1f)
                        } else {
                            contentScale.animateTo(scaleTarget, heroSpec)
                        }
                    }
                }
            } else {
                heroProgressState.floatValue = target
                onProgressChanged(target)
                contentScale.snapTo(1f)
            }
            if (closing) {
                heroOverlayActive = false
                finishAnimatedDismiss()
            } else {
                heroOverlayActive = false
                motionBitmap = null
            }
        }

        Flowlynx_Theme(
            isPrivate = isPresentationPrivate(current),
            workspaceTheme = themeForPresentation(current),
            themeMode = current.themeMode,
            extraExpressiveRadii = current.extraExpressiveRadii,
        ) {
            val bitmap = motionBitmap?.takeUnless { it.isRecycled }
            val pageViewport = current.pageViewport
            val overlayVisible = open && motion && bitmap != null && pageViewport != null && !pageViewport.isEmpty && heroOverlayActive
            val heroProgressLambda: () -> Float = { heroProgressState.floatValue }
            val background by animateColorAsState(
                MaterialTheme.colorScheme.surface,
                tween(if (motion) OverviewMotion.WORKSPACE_MS else 0),
                label = "In-window overview background",
            )
            val hasPins = !isPresentationPrivate(current) && current.currentPins().isNotEmpty()

            Surface(
                modifier = Modifier
                    .fillMaxSize()
                    .onGloballyPositioned { coords ->
                        hostOriginInRoot = coords.positionInWindow()
                        hostSizePx = coords.size
                    }
                    .drawBehind {
                        val p = heroProgressState.floatValue
                        val alpha = when {
                            !open -> 0f
                            motion -> (p * 1.4f).coerceIn(0f, 1f)
                            closing -> 0f
                            else -> 1f
                        }
                        if (alpha > 0.001f) drawRect(background.copy(alpha = alpha))
                    },
                color = Color.Transparent,
            ) {
                Box(Modifier.fillMaxSize()) {
                    SafeChromeOverlay(preferRight = false, avoidIme = false) {
                        Box(Modifier.fillMaxSize().clipToBounds()) {
                            val transition = updateTransition(current.workspaceId, label = "Overview workspace")
                            transition.AnimatedContent(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        val p = heroProgressState.floatValue
                                        // Smoothly bloom the Tab Manager chrome & card frame in behind the shrinking page.
                                        alpha = when {
                                            !open -> 1f
                                            motion -> if (overlayVisible) {
                                                ((p - 0.08f) / 0.72f).coerceIn(0.001f, 1f)
                                            } else {
                                                p
                                            }
                                            closing -> 0f
                                            else -> 1f
                                        }
                                        val scale = if (motion && !overlayVisible) {
                                            if (scrubControlled) 0.94f + 0.06f * p else contentScale.value
                                        } else {
                                            1f
                                        }
                                        scaleX = scale
                                        scaleY = scale
                                    },
                                contentKey = { it },
                                transitionSpec = {
                                    val enterMs = if (motion) 230 else 0
                                    val exitMs = if (motion) 160 else 0
                                    (fadeIn(tween(enterMs, easing = OverviewMotion.EMPHASIZED_DECELERATE)) +
                                        scaleIn(
                                            tween(enterMs, easing = OverviewMotion.EMPHASIZED_DECELERATE),
                                            initialScale = 0.975f,
                                        )) togetherWith
                                        (fadeOut(tween(exitMs, easing = OverviewMotion.EMPHASIZED_ACCELERATE)) +
                                            scaleOut(
                                                tween(exitMs, easing = OverviewMotion.EMPHASIZED_ACCELERATE),
                                                targetScale = 1.015f,
                                            ))
                                },
                            ) { workspace ->
                                var previous by remember(workspace) { mutableStateOf(current) }
                                SideEffect { if (workspace == current.workspaceId) previous = current }
                                val binding = if (workspace == current.workspaceId) current else previous
                                val active = open && binding === presentation && !closing
                                val currentActive by rememberUpdatedState(active)
                                Box(
                                    Modifier
                                        .fillMaxSize()
                                        .pointerInput(Unit) {
                                            awaitPointerEventScope {
                                                while (true) {
                                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                                    if (!currentActive) event.changes.forEach { it.consume() }
                                                }
                                            }
                                        },
                                ) {
                                    RenderOverview(
                                        binding = binding,
                                        heroProgress = if (open && overlayVisible) heroProgressLambda else { { 1f } },
                                        dockIndicatorMemory = dockIndicatorMemory,
                                        hiddenHeroTabId = if (open && overlayVisible) motionTabId else null,
                                    )
                                }
                            }
                        }
                    }

                    // Pure GPU hero page-to-card minimize / expand layer directly in the same window.
                    if (overlayVisible) {
                        PageCardSnapshot(
                            bitmap = bitmap,
                            modifier = Modifier.graphicsLayer {
                                // Hold full opacity through the flight and cross-fade out cleanly over
                                // the final 8% while the card preview underneath rises to alpha=1.
                                alpha = ((1f - heroProgressState.floatValue) / 0.08f).coerceIn(0f, 1f)
                            },
                            frame = {
                                val page = pageViewport.translate(-hostOriginInRoot)
                                val measuredTarget = motionTabId?.let { previewBounds[it] }?.translate(-hostOriginInRoot)
                                val fallbackTarget = estimatedCardPreviewRect(
                                    rootWidthPx = hostSizePx.width.toFloat().takeIf { it > 0f } ?: page.width,
                                    rootHeightPx = hostSizePx.height.toFloat().takeIf { it > 0f } ?: page.height,
                                    density = density.density,
                                    hasPins = hasPins,
                                    safeTopPx = safeTopPx,
                                    safeBottomPx = safeBottomPx,
                                )
                                val destination = measuredTarget ?: fallbackTarget.takeUnless { it.isEmpty } ?: page
                                PageCardGeometry.frame(page, destination, heroProgressState.floatValue)
                            },
                            cornerRadius = {
                                PageCardGeometry.cornerRadius(heroProgressState.floatValue, radius20Px)
                            },
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun RenderOverview(
        binding: TabsSheet.Presentation,
        heroProgress: () -> Float,
        dockIndicatorMemory: WorkspaceDockIndicatorMemory,
        hiddenHeroTabId: UUID?,
    ) {
        fun active() = open && binding === presentation && !closing && binding.isCurrentOwner()
        fun withBoundTab(id: UUID, command: (Int) -> Unit) {
            if (!active()) return
            val index = binding.tabs.indexOfFirst { it.id == id && !it.pendingDelete && !it.pendingDismiss }
            if (index >= 0) command(index)
        }
        val secure = binding.privatePreviewsSecure
        val safeName = if (!secure && (binding.isPrivateWorkspace || binding.workspaces.any { it.id == binding.workspaceId && it.isPrivate })) {
            "Private workspace"
        } else {
            binding.workspaceName
        }
        val registerCollapse = remember(binding) {
            { callback: (() -> Boolean)? -> if (binding === presentation) collapseWorkspaceList = callback }
        }
        val activePresentationPrivate = isPresentationPrivate(binding)
        CompactTabOverview(
            tabs = binding.tabs,
            activeId = binding.currentActiveId(),
            workspaceName = safeName,
            workspaces = binding.workspaces,
            workspaceId = binding.workspaceId,
            secure = secure,
            pins = if (activePresentationPrivate) emptyList() else binding.currentPins(),
            onWorkspace = { if (active()) binding.onWorkspaceSelected(it) },
            onManage = { if (active()) binding.onManageWorkspaces(it) },
            onSelect = { id ->
                withBoundTab(id) { index ->
                    binding.onTabSelected(index)
                    dismissAnimated(targetTabId = id)
                }
            },
            onClose = { id -> withBoundTab(id, binding.onTabClosed) },
            onNew = {
                if (active()) {
                    dismissImmediate()
                    binding.onNewTabClicked()
                }
            },
            onDismissOverview = { if (active()) dismissAnimated() },
            onDuplicate = { id -> withBoundTab(id, binding.onTabDuplicated) },
            onPin = { id, pin -> withBoundTab(id, if (pin) binding.onPinTab else binding.onUnpinTab) },
            onRetry = { id -> withBoundTab(id, binding.onRetryTab) },
            onReorder = { id, direction ->
                if (active()) {
                    val visible = binding.tabs.filterNot { it.pendingDelete || it.pendingDismiss }
                    val from = visible.indexOfFirst { it.id == id }
                    val to = from + direction
                    if (from in visible.indices && to in visible.indices) binding.onTabMoved(from, to)
                }
            },
            onMove = { ids ->
                if (active()) {
                    val indices = ids.mapNotNull { id ->
                        binding.tabs.indexOfFirst { it.id == id && !it.pendingDelete && !it.pendingDismiss }.takeIf { it >= 0 }
                    }
                    if (indices.size == 1) binding.onMoveSingleRequest(indices[0])
                    else if (indices.isNotEmpty()) binding.onMoveBatchRequest(indices)
                }
            },
            onCloseAll = { if (active()) binding.onCloseAllClicked() },
            onOpenPin = { if (active()) { binding.onOpenPin(it); dismissAnimated() } },
            onCollapseRegistration = registerCollapse,
            coordinatorRevision = coordinatorRevision,
            interactive = open && binding === presentation && !closing,
            selectorPosition = selectorIndex to selectorOffset,
            onPreviewBounds = { id, bounds ->
                if (binding === presentation && !closing) {
                    val next = bounds?.takeUnless { it.isEmpty }
                    if (next == null) previewBounds.remove(id) else previewBounds[id] = next
                }
            },
            onSelectorPositionChanged = { index, offset ->
                if (binding === presentation) {
                    selectorIndex = index
                    selectorOffset = offset
                }
            },
            isPrivate = isPresentationPrivate(binding),
            heroProgress = heroProgress,
            historyProvider = binding.historyProvider,
            onEditWorkspace = { id -> if (active()) binding.onEditWorkspace(id) },
            onEnterPrivateMode = { if (active()) binding.onEnterPrivateMode() },
            onCreatePrivateWorkspace = { if (active()) binding.onCreatePrivateWorkspace() },
            onOpenSearchTab = { workspaceId, tabId ->
                if (active()) {
                    val accepted = binding.onOpenSearchTab(workspaceId, tabId)
                    if (accepted && !closing && binding === presentation) dismissAnimated(targetTabId = tabId)
                }
            },
            onOpenHistoryUrl = { url ->
                if (active()) {
                    val accepted = binding.onOpenHistoryUrl(url)
                    if (accepted && !closing && binding === presentation) dismissAnimated()
                }
            },
            searchRequestRevision = searchRequestRevision,
            rebindRevision = rebindRevision,
            indicatorMemory = dockIndicatorMemory,
            onSearchRequestConsumed = { if (binding === presentation) pendingSearchOpen = false },
            onBatchClose = { ids ->
                if (active()) {
                    val liveIds = ids.filter { id ->
                        binding.tabs.any { it.id == id && !it.pendingDelete && !it.pendingDismiss }
                    }
                    if (liveIds.isNotEmpty()) binding.onBatchClose(liveIds)
                }
            },
            onDirectMove = { tabId, destWorkspaceId ->
                if (active()) {
                    val live = binding.tabs.any { it.id == tabId && !it.pendingDelete && !it.pendingDismiss }
                    if (live) binding.onDirectMoveToWorkspace(tabId, destWorkspaceId)
                }
            },
            onOpenHistory = { if (active()) binding.onOpenHistory() },
            onOpenExtensions = { if (active()) binding.onOpenExtensions() },
            onOpenSettings = { if (active()) binding.onOpenSettings() },
            extensionCount = binding.extensionCountProvider(),
            historyCount = binding.historyCountProvider(),
            hasPendingPrivateHolds = binding.hasPendingPrivateHoldsProvider(),
            hiddenHeroTabId = hiddenHeroTabId,
            hiddenWarm = !open && !closing,
        )
    }
}
