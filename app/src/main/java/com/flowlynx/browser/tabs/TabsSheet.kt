package com.flowlynx.browser.tabs

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.DragEvent
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.flowlynx.browser.recovery.RecoveryQuality
import com.flowlynx.browser.storage.AppPreferences
import com.flowlynx.browser.storage.SafeNavigationUrl
import com.flowlynx.browser.workspaces.WorkspaceManager
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.button.MaterialButton
import com.google.android.material.shape.CornerFamily
import com.google.android.material.shape.ShapeAppearanceModel
import java.util.Locale

/**
 * Tab management surface (story 2.5): owned-tab rows with Pin/Unpin,
 * single-tab Move, inline destination recovery (Will reload / Reloading /
 * Couldn't load + Retry), a shared Pinned section referencing original tabs,
 * and an explicit `Select tabs` batch mode with highlighted rows.
 *
 * Selection is transient, keyed by stable tab UUIDs, never persisted.
 * Shared pins open the original owner tab; they are never batch candidates.
 */
class TabsSheet(
    private val tabs: List<Tab>, // We pass the list of tabs in!
    private val onTabSelected: (Int) -> Unit, // A callback for when a tab is clicked
    private val onNewTabClicked: () -> Unit, // A callback for the "New Tab" button
    private val onTabClosed: (Int) -> Unit,
    private val onTabDuplicated: (Int) -> Unit = {},
    private val onTabMoved: (Int, Int) -> Unit = { _, _ -> },
    private val onCloseAllClicked: () -> Unit = {},
    private val onPinTab: (Int) -> Unit = {},
    private val onUnpinTab: (Int) -> Unit = {},
    private val onRetryTab: (Int) -> Unit = {},
    private val onMoveSingleRequest: (Int) -> Unit = {},
    private val onMoveBatchRequest: (List<Int>) -> Unit = {},
    private val pinnedEntries: List<WorkspaceManager.SharedPinEntry> = emptyList(),
    private val onOpenPin: (String) -> Unit = {},
    private val isPrivateWorkspace: Boolean = false,
    initialSwitcherMode: String = AppPreferences.DEFAULT_TAB_SWITCHER_MODE,
    private val activeTabId: String? = null,
    private val onSwitcherModeChanged: (String) -> Unit = {},
    private val onDismissed: () -> Unit = {},
    /**
     * Spec 4.3 FLAG_SECURE gate: the host enforces `FLAG_SECURE` before
     * showing private previews (MainActivity calls `updateSecureFlag()`
     * before the sheet opens and passes true). When false, private cards
     * always render the domain-plus-fallback icon even if a bitmap exists.
     */
    private val privatePreviewsSecure: Boolean = true,
) : BottomSheetDialogFragment() {

    /**
     * Spec 4.1 dual-mode state: global Compact List / Visual Cards choice,
     * sanitized on init (unknown/blank -> COMPACT_LIST). Selection anchors
     * ([selectedIds], [selectionMode]) are never cleared by a mode toggle.
     */
    private var switcherMode: String =
        AppPreferences.sanitizeTabSwitcherMode(initialSwitcherMode)

    companion object {
        /** Cross-fade budget: <=100 ms, 0 ms under reduced motion. */
        const val CROSSFADE_MS = 80L

        /** Tap-select sheet dismiss budget: <=100 ms, 0 ms reduced motion. */
        const val TAP_SELECT_DISMISS_MS = 100L

        /** Compact row density: fixed minimum height for scanability. */
        const val COMPACT_ROW_MIN_HEIGHT_DP = 48

        /** Extra height per wrapped text line inside a dense compact row. */
        const val COMPACT_EXTRA_LINE_DP = 20

        /** Horizontal swipe-to-dismiss fraction of row width. */
        const val DISMISS_FRACTION = 0.4f

        /** Rows visible without scroll on 6-in 1080p baseline. */
        const val VISIBLE_ROWS_WITHOUT_SCROLL = 7

        /** Inter-row spacing used for the bounded scroll viewport math. */
        const val ROW_SPACING_DP = 8

        /** Font scale above which compact rows reflow to two lines. */
        const val LARGE_FONT_SCALE = 1.3f

        fun crossfadeDurationMs(reducedMotion: Boolean): Long =
            if (reducedMotion) 0L else CROSSFADE_MS

        fun tapSelectDismissMs(reducedMotion: Boolean): Long =
            if (reducedMotion) 0L else TAP_SELECT_DISMISS_MS

        /** Snap-back budget reuses the dismiss budget: 100 ms, 0 ms reduced. */
        fun snapBackDurationMs(reducedMotion: Boolean): Long =
            tapSelectDismissMs(reducedMotion)

        /**
         * Reduced motion honors both the animator scale and the system
         * transition-animation scale (plus their unreadable/absent states).
         * Either signal at 0 ms renders 0 ms transitions.
         */
        fun isReducedMotionScales(animatorScale: Float?, transitionScale: Float?): Boolean =
            animatorScale == 0f || transitionScale == 0f

        /** Wide (>= 600 dp) presents the same controls as a side sheet. */
        fun isWideLayout(widthDp: Int): Boolean = widthDp >= 600

        /**
         * Neutral item label: title when present, else domain-only fallback,
         * else "New Tab". Never the full URL/query.
         */
        fun neutralLabel(title: String, domainFallback: String): String =
            when {
                title.isNotBlank() -> title
                domainFallback.isNotBlank() -> domainFallback
                else -> "New Tab"
            }

        /**
         * Neutral domain-initial fallback glyph (no network fetch, no bitmap).
         * Prefers the domain initial, then title initial, else "N".
         */
        fun fallbackInitial(title: String, domainFallback: String): String {
            val fromDomain = domainFallback.trim().firstOrNull()
            if (fromDomain != null && fromDomain.isLetterOrDigit()) {
                return fromDomain.uppercaseChar().toString()
            }
            val fromTitle = title.trim().firstOrNull()
            if (fromTitle != null && fromTitle.isLetterOrDigit()) {
                return fromTitle.uppercaseChar().toString()
            }
            return "N"
        }

        /** 40% width dismissal threshold in px for a row of [widthPx]. */
        fun dismissThresholdPx(widthPx: Int): Float =
            (widthPx.coerceAtLeast(0) * DISMISS_FRACTION)

        /** True when a horizontal drag of [dxPx] passes the 40% threshold. */
        fun shouldDismissBySwipe(dxPx: Float, widthPx: Int): Boolean {
            if (widthPx <= 0) return false
            if (!dxPx.isFinite()) return false
            return kotlin.math.abs(dxPx) >= dismissThresholdPx(widthPx)
        }

        /** Compact rows stay single-line until >130% font scale, then 2 lines. */
        fun maxLinesForFontScale(fontScale: Float): Int =
            if (fontScale > LARGE_FONT_SCALE) 2 else 1

        /** True once a drag is horizontal-dominant past touch slop. */
        fun shouldStartSwipe(dxPx: Float, dyPx: Float, slopPx: Int): Boolean {
            if (!dxPx.isFinite() || !dyPx.isFinite()) return false
            val ax = kotlin.math.abs(dxPx)
            return ax > slopPx.coerceAtLeast(0).toFloat() && ax > kotlin.math.abs(dyPx)
        }

        /** True once vertical motion dominates an in-progress swipe: bail out. */
        fun shouldBailToVertical(dxPx: Float, dyPx: Float, slopPx: Int): Boolean {
            if (!dxPx.isFinite() || !dyPx.isFinite()) return false
            val ay = kotlin.math.abs(dyPx)
            return ay > slopPx.coerceAtLeast(0).toFloat() && ay > kotlin.math.abs(dxPx)
        }

        /** Clamp row translation to +-one row width so rows can't be flung off. */
        fun clampSwipeTranslation(dxPx: Float, widthPx: Int): Float {
            if (!dxPx.isFinite()) return 0f
            if (widthPx <= 0) return dxPx
            val w = widthPx.toFloat()
            return dxPx.coerceIn(-w, w)
        }

        /**
         * Resolve a stable tab UUID to its current backing index at gesture
         * completion. Returns -1 when the tab is gone or hidden (pending
         * delete/dismiss): the caller snaps back instead of closing.
         */
        fun resolveBackingIndex(
            backingIds: List<String>,
            hiddenIds: Set<String>,
            tabId: String,
        ): Int {
            val index = backingIds.indexOf(tabId)
            if (index == -1 || tabId in hiddenIds) return -1
            return index
        }

        /** Reorder guard: both visible indices must be in range. */
        fun isValidReorder(fromVisible: Int, toVisible: Int, size: Int): Boolean {
            if (size <= 1) return false
            if (fromVisible !in 0 until size) return false
            if (toVisible !in 0 until size) return false
            return fromVisible != toVisible
        }

        /** Estimated compact row height: 48 dp single-line, +20 dp per wrap. */
        fun compactRowHeightDp(maxLines: Int): Int =
            COMPACT_ROW_MIN_HEIGHT_DP + ((maxLines - 1).coerceAtLeast(0) * COMPACT_EXTRA_LINE_DP)

        /**
         * Bounded scroll viewport height (dp) showing >=7 full rows without
         * scrolling. Scales with the applied max-lines so 7 two-line rows
         * still fit above 130% font; at 200% scale rows may outgrow the
         * estimate and fewer rows are allowed. Null when everything fits.
         */
        fun rowsViewportHeightDp(visibleCount: Int, maxLines: Int = 1): Int? =
            if (visibleCount > VISIBLE_ROWS_WITHOUT_SCROLL) {
                VISIBLE_ROWS_WITHOUT_SCROLL * (compactRowHeightDp(maxLines) + ROW_SPACING_DP)
            } else {
                null
            }

        /** TalkBack Close action label with the same tab-count suffix as rows. */
        fun closeActionLabel(label: String, countSuffix: String): String =
            "Close tab $label, $countSuffix"

        /**
         * Spec 4.3 honest card status from residency + recovery quality.
         * Residency is never conflated with recovery quality: a live session
         * is Active, a suspended tab with a checkpoint is Suspended, a
         * suspended tab with only a safe URL Will reload, and a fresh tab
         * with no recovery info is Suspended (no reload promised, no
         * preserved-form claim).
         */
        fun cardStatusText(hasSession: Boolean, quality: RecoveryQuality): String =
            when {
                hasSession -> "Active"
                quality == RecoveryQuality.CHECKPOINT -> "Suspended"
                quality == RecoveryQuality.RELOAD_ONLY -> "Will reload"
                else -> "Suspended"
            }

        /**
         * Spec 4.3 preview-slot decision: domain label plus neutral fallback
         * icon renders immediately on cache miss, eviction, or post-restart
         * (no retry loop), and private bitmaps never render unless the host
         * enforced FLAG_SECURE first.
         */
        fun shouldShowCardFallback(
            hasPreview: Boolean,
            isPrivate: Boolean,
            secureEnforced: Boolean,
        ): Boolean {
            if (isPrivate && !secureEnforced) return true
            return !hasPreview
        }

        /** TalkBack card announcement: identity, recovery status, order. */
        fun cardContentDescription(
            label: String,
            status: String,
            positionOneBased: Int,
            count: Int,
            isActive: Boolean,
        ): String {
            val verb = if (isActive) "Selected" else "Select"
            return "$verb tab $label, $status, tab $positionOneBased of $count"
        }

        /** TalkBack Move Up/Down action label with the tab-count suffix. */
        fun moveActionLabel(label: String, countSuffix: String, up: Boolean): String =
            "Move tab $label ${if (up) "up" else "down"}, $countSuffix"

        // --- Spec 4.4 transient filter + organization guards (pure-JVM). ---
        //
        // Filtering is local, case-insensitive substring on volatile
        // titles/domains, transient (never persisted/logged), and survives
        // mode toggle within the surface. Close All always targets the whole
        // active workspace, never the filtered subset. Filtered reorder stays
        // disabled until the filter clears (no unambiguous before/after
        // anchors while filtered).

        /** Accessible empty-results text; copy-free, no browsing data. */
        const val FILTER_EMPTY_MESSAGE: String = "No matching tabs"

        /** Accessible search field description. */
        const val FILTER_HINT: String = "Search tabs"

        /** Hard cap shared by the search field LengthFilter and sanitize. */
        const val FILTER_MAX_LENGTH: Int = 200

        /** View tag for the transient search field (focus-restore lookup). */
        const val SEARCH_INPUT_TAG: String = "tabs_sheet_search_input"

        /** Volatile-only sanitization: trim + bound length, never persisted/logged. */
        fun sanitizeFilterQuery(raw: String?): String {
            if (raw.isNullOrEmpty()) return ""
            return raw.trim().take(FILTER_MAX_LENGTH)
        }

        /** True when a non-blank filter is active. */
        fun isFilterActive(query: String): Boolean = query.trim().isNotEmpty()

        /**
         * Local real-time match: case-insensitive substring on volatile
         * title or domain. Blank query matches everything (Clear restores).
         * Locale.ROOT so casing never depends on the device language.
         */
        fun matchesTabFilter(title: String, domain: String, query: String): Boolean {
            val q = query.trim().lowercase(Locale.ROOT)
            if (q.isEmpty()) return true
            return title.lowercase(Locale.ROOT).contains(q) ||
                domain.lowercase(Locale.ROOT).contains(q)
        }

        /** Pinned-section match on volatile domain label or owner name. */
        fun matchesPinnedFilter(domainLabel: String, ownerName: String, query: String): Boolean {
            val q = query.trim().lowercase(Locale.ROOT)
            if (q.isEmpty()) return true
            return domainLabel.lowercase(Locale.ROOT).contains(q) ||
                ownerName.lowercase(Locale.ROOT).contains(q)
        }

        /**
         * Filtered-reorder guard: reorder is allowed only with no active
         * filter. While filtered, positions lack unambiguous before/after
         * anchors, so controls stay disabled until the filter clears.
         */
        fun canReorderWhileFiltered(query: String): Boolean = query.trim().isEmpty()

        /**
         * Accessible empty-results message when a filter is active but
         * nothing matches. Null when no message should show (no filter, or
         * at least one match). Never includes browsing data.
         */
        fun filterEmptyMessage(filteredCount: Int, query: String): String? {
            if (!isFilterActive(query)) return null
            if (filteredCount != 0) return null
            return FILTER_EMPTY_MESSAGE
        }

        /** Close All scope: always the whole active workspace, never filtered matches. */
        fun isCloseAllScopedToFilter(): Boolean = false

        /** Close All visibility: whole-workspace count, never the filtered subset. */
        fun shouldShowCloseAll(visibleCount: Int): Boolean = visibleCount > 0

        /**
         * Close All TalkBack scope cue. The visible label stays "Close All";
         * while filtering the description discloses whole-workspace scope.
         */
        fun closeAllContentDescription(filterActive: Boolean): String =
            if (filterActive) {
                "Close all tabs in this workspace, including tabs hidden by search"
            } else {
                "Close all tabs in this workspace"
            }

        /**
         * Volatile domain label for one URL: safe-URL host or empty. Never
         * the full URL/query, never persisted. The exact composition the
         * sheet rows, cards, and filter share.
         */
        fun domainLabelForUrl(currentUrl: String): String {
            if (currentUrl.isBlank()) return ""
            return runCatching {
                SafeNavigationUrl.domainLabel(
                    SafeNavigationUrl.produce(currentUrl),
                )
            }.getOrDefault("")
        }

        /** Filtered subset preserving stable order; blank query returns all. */
        fun applyTabFilter(inputs: List<TabFilterInput>, query: String): List<TabFilterInput> {
            if (!isFilterActive(query)) return inputs
            return inputs.filter { matchesTabFilter(it.title, it.domain, query) }
        }
    }

    /** Data-only filter input so the matrix stays unit-testable. */
    data class TabFilterInput(
        val title: String,
        val domain: String,
    )

    /** Transient batch selection keyed by stable tab UUIDs; never persisted. */
    private val selectedIds = LinkedHashSet<String>()

    /** Explicit `Select tabs` mode; tapping toggles selection without opening. */
    private var selectionMode: Boolean = false

    /**
     * Spec 4.4 transient filter query: volatile RAM-only, never persisted,
     * logged, or written to saved state. Survives Compact<->Cards toggle
     * (switchMode never clears it) and Clear restores the full list.
     */
    private var filterQuery: String = ""

    private var rootLayout: LinearLayout? = null
    internal var rowsScroller: android.widget.ScrollView? = null
    internal var cardsScroller: android.widget.ScrollView? = null
    private var density: Float = 1f

    /** TalkBack action ids per tab UUID ("$tabId:close/up/down"); test-visible. */
    internal val rowActionIds = mutableMapOf<String, Int>()

    /** Selection/scroll anchors preserved across mode cross-fades. */
    private var anchoredScrollY: Int = 0

    @SuppressLint("ResourceType")
    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
        density = resources.displayMetrics.density
        val root = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpToPx(16), dpToPx(16), dpToPx(16), dpToPx(16))
        }
        rootLayout = root
        populate()
        return root
    }

    private fun dpToPx(dp: Int): Int = (dp * density).toInt()

    override fun onStart() {
        super.onStart()
        applyAdaptivePresentation()
    }

    override fun onDismiss(dialog: android.content.DialogInterface) {
        try {
            rootLayout?.animate()?.cancel()
        } catch (_: Exception) {
        }
        super.onDismiss(dialog)
        // Dismiss via handle/scrim/Back: focus returns to the invoker via
        // the host callback; selection is unchanged and no session spawns.
        try {
            onDismissed()
        } catch (_: Exception) {
        }
    }

    override fun onDestroyView() {
        try {
            rootLayout?.animate()?.cancel()
        } catch (_: Exception) {
        }
        rootLayout = null
        rowsScroller = null
        cardsScroller = null
        super.onDestroyView()
    }

    /**
     * Spec 4.1 adaptive presentation: same controls in a side sheet at
     * >=600 dp (end-anchored, fixed width) while sidebar tabs stay
     * accessible underneath. Compact widths keep the bottom-sheet default.
     */
    private fun applyAdaptivePresentation() {
        try {
            val widthDp = resources.configuration.screenWidthDp
            if (!isWideLayout(widthDp)) return
            val window = dialog?.window ?: return
            val widthPx = (400 * density).toInt().coerceAtLeast(dpToPx(320))
            window.setLayout(widthPx, ViewGroup.LayoutParams.MATCH_PARENT)
            window.setGravity(Gravity.END)
        } catch (_: Exception) {
        }
    }

    /** True when animator or transition scales request 0 ms transitions. */
    private fun isReducedMotion(): Boolean {
        return try {
            val resolver = requireContext().contentResolver
            val animator = android.provider.Settings.Global.getFloat(
                resolver,
                android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            )
            val transition = android.provider.Settings.Global.getFloat(
                resolver,
                android.provider.Settings.Global.TRANSITION_ANIMATION_SCALE,
                1f,
            )
            isReducedMotionScales(animator, transition)
        } catch (_: Exception) {
            false
        }
    }

    /** Persist + cross-fade to the new mode, preserving anchors. */
    private fun switchMode(next: String) {
        // Anchor: keep batch selection + scroll position across the toggle.
        // Spec 4.4: filterQuery is volatile and survives the toggle untouched
        // (transitionModeState never assigns it).
        val currentScroll = try {
            rowsScroller?.scrollY ?: cardsScroller?.scrollY ?: rootLayout?.scrollY ?: 0
        } catch (_: Exception) {
            0
        }
        if (!transitionModeState(next)) return
        anchoredScrollY = currentScroll
        try {
            onSwitcherModeChanged(switcherMode)
        } catch (_: Exception) {
        }
        val duration = crossfadeDurationMs(isReducedMotion())
        val root = rootLayout
        if (root == null || duration <= 0L) {
            populate(restoreScrollY = anchoredScrollY)
            return
        }
        try {
            root.animate().alpha(0f).setDuration(duration / 2).withEndAction {
                populate(restoreScrollY = anchoredScrollY)
                try {
                    root.alpha = 0f
                    root.animate().alpha(1f).setDuration(duration / 2).start()
                } catch (_: Exception) {
                    root.alpha = 1f
                }
            }.start()
        } catch (_: Exception) {
            populate(restoreScrollY = anchoredScrollY)
        }
    }

    private fun populate(restoreScrollY: Int = 0) {
        val root = rootLayout ?: return
        val ctx = runCatching { requireContext() }.getOrNull() ?: return
        root.removeAllViews()
        rowsScroller = null
        cardsScroller = null
        rowActionIds.clear()
        @Suppress("ResourceType")
        val buildRows = {
            buildTabRows(ctx, root)
        }
        buildRows()
        if (restoreScrollY != 0) {
            try {
                val scroller = rowsScroller ?: cardsScroller
                if (scroller != null) {
                    scroller.post { runCatching { scroller.scrollTo(0, restoreScrollY) } }
                } else {
                    root.scrollTo(0, restoreScrollY)
                }
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Volatile domain label for one tab: safe-URL domain or empty. Never the
     * full URL/query, never persisted. Shared by compact, cards, and filter.
     */
    private fun domainFor(tab: Tab): String = domainLabelForUrl(tab.currentUrl)

    /**
     * Pure mode state transition shared by [switchMode] and tests: sanitize
     * the next mode and assign it. [filterQuery] is deliberately untouched so
     * the transient filter survives Compact<->Cards toggles.
     */
    internal fun transitionModeState(next: String): Boolean {
        val sanitized = AppPreferences.sanitizeTabSwitcherMode(next)
        if (sanitized == switcherMode) return false
        switcherMode = sanitized
        return true
    }

    /** Test-only writer for the transient filter (sanitized like typing). */
    internal fun setFilterForTest(query: String) {
        filterQuery = sanitizeFilterQuery(query)
    }

    /** Test-only reader for the transient filter. */
    internal fun filterForTest(): String = filterQuery

    /** Test-only reader for the current switcher mode. */
    internal fun switcherModeForTest(): String = switcherMode

    /**
     * Clear the transient filter (Clear button path). Returns true when
     * anything was cleared; the caller repopulates to restore the full list.
     */
    internal fun clearFilterState(): Boolean {
        if (filterQuery.isEmpty()) return false
        filterQuery = ""
        return true
    }

    /** Reorder affordance gate used by every reorder control. */
    internal fun isReorderEnabled(): Boolean = canReorderWhileFiltered(filterQuery)

    /** Whole-workspace visible count backing Close All (never filtered). */
    internal fun wholeWorkspaceVisibleCount(): Int =
        tabs.count { !it.pendingDelete && !it.pendingDismiss }

    /**
     * Close All handler decision on whole-workspace scope: runs the existing
     * workspace-wide command and reports whether it ran. The caller dismisses
     * the sheet afterwards. Headless-safe (no dismiss here) for tests.
     */
    internal fun performCloseAll(): Boolean {
        if (!shouldShowCloseAll(wholeWorkspaceVisibleCount())) return false
        try {
            onCloseAllClicked()
        } catch (_: Exception) {
            return false
        }
        return true
    }

    /**
     * Resolve a stable tab UUID to its current backing index and run the same
     * dismissal command as the explicit close button. Returns false when the
     * tab is gone (caller snaps back). Internal for instrumented tests.
     */
    internal fun closeTabById(tabId: String): Boolean {
        val backingIds = tabs.map { it.id.toString() }
        val hidden = tabs.filter { it.pendingDelete || it.pendingDismiss }
            .map { it.id.toString() }.toSet()
        val current = resolveBackingIndex(backingIds, hidden, tabId)
        if (current == -1) return false
        try {
            onTabClosed(current)
        } catch (_: Exception) {
            return false
        }
        try {
            dismiss()
        } catch (_: Exception) {
            // Sheet already gone mid-gesture; close still ran.
        }
        return true
    }

    /**
     * Spec 4.3 tap-select: resolve the stable tab UUID to its current backing
     * index at tap time and run the existing switch command, dismissing the
     * sheet synchronously (well within the <=100 ms budget, 0 ms reduced
     * motion). Returns false when the tab is gone (no selection change).
     * Internal for instrumented tests.
     */
    internal fun selectTabById(tabId: String): Boolean {
        val backingIds = tabs.map { it.id.toString() }
        val hidden = tabs.filter { it.pendingDelete || it.pendingDismiss }
            .map { it.id.toString() }.toSet()
        val current = resolveBackingIndex(backingIds, hidden, tabId)
        if (current == -1) return false
        try {
            onTabSelected(current)
        } catch (_: Exception) {
            return false
        }
        try {
            dismiss()
        } catch (_: Exception) {
            // Sheet already gone mid-tap; selection still ran.
        }
        return true
    }

    /**
     * Spec 4.2 horizontal swipe-to-dismiss: past 40% row width the same
     * [onTabClosed] command + rolling 4000 ms Undo batch runs; subthreshold
     * or cancel snaps back, and vertical scroll never dismisses. The returned
     * listener is attached to both the row background and the row's tap
     * target (button) so swipes starting on either dismiss; clicks still work
     * because the listener returns false until a horizontal swipe trips, and
     * consumes the gesture once it does (suppressing the tap).
     *
     * The tab is resolved from its stable UUID tag to the *current* backing
     * index at completion: a tab that vanished mid-gesture snaps back.
     * Internal for instrumented swipe tests.
     */
    @SuppressLint("ClickableViewAccessibility")
    internal fun swipeTouchListener(
        row: View,
        tabId: String,
        reducedMotion: Boolean,
    ): View.OnTouchListener {
        val slop = try {
            android.view.ViewConfiguration.get(row.context).scaledTouchSlop
        } catch (_: Exception) {
            (8 * density).toInt().coerceAtLeast(8)
        }
        return object : View.OnTouchListener {
            var downX = 0f
            var downY = 0f
            var activePointerId = -1
            var swiping = false

            fun snapBack(v: View) {
                val duration = snapBackDurationMs(reducedMotion)
                if (duration <= 0L) {
                    v.translationX = 0f
                } else {
                    try {
                        v.animate().translationX(0f).setDuration(duration).start()
                    } catch (_: Exception) {
                        v.translationX = 0f
                    }
                }
            }

            fun release(v: View) {
                try {
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                } catch (_: Exception) {
                }
            }

            fun complete(v: View, dx: Float) {
                release(v)
                if (shouldDismissBySwipe(dx, v.width)) {
                    // Resolve the UUID tag to the current backing index: the
                    // build-time position may be stale if tabs changed.
                    if (!closeTabById(tabId)) {
                        snapBack(v)
                    }
                } else {
                    snapBack(v)
                }
                activePointerId = -1
                swiping = false
            }

            override fun onTouch(v: View, event: android.view.MotionEvent): Boolean {
                when (event.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> {
                        try {
                            v.animate().cancel()
                        } catch (_: Exception) {
                        }
                        activePointerId = event.getPointerId(0)
                        downX = event.x
                        downY = event.y
                        swiping = false
                        return false
                    }
                    android.view.MotionEvent.ACTION_POINTER_DOWN -> {
                        // Extra fingers never hijack the tracked swipe.
                        return swiping
                    }
                    android.view.MotionEvent.ACTION_MOVE -> {
                        val pointerIndex = event.findPointerIndex(activePointerId)
                        if (pointerIndex == -1) return false
                        val dx = event.getX(pointerIndex) - downX
                        val dy = event.getY(pointerIndex) - downY
                        if (!swiping) {
                            if (shouldStartSwipe(dx, dy, slop)) {
                                swiping = true
                                try {
                                    v.parent?.requestDisallowInterceptTouchEvent(true)
                                } catch (_: Exception) {
                                }
                            } else {
                                return false
                            }
                        } else if (shouldBailToVertical(dx, dy, slop)) {
                            // User turned vertical mid-swipe: hand back to
                            // the scroll container instead of dismissing.
                            snapBack(v)
                            release(v)
                            activePointerId = -1
                            swiping = false
                            return false
                        }
                        v.translationX = clampSwipeTranslation(dx, v.width)
                        return true
                    }
                    android.view.MotionEvent.ACTION_UP -> {
                        val pointerIndex = event.findPointerIndex(activePointerId)
                        if (!swiping || pointerIndex == -1) {
                            activePointerId = -1
                            swiping = false
                            return false
                        }
                        complete(
                            v,
                            event.getX(pointerIndex) - downX,
                        )
                        return true
                    }
                    android.view.MotionEvent.ACTION_POINTER_UP -> {
                        if (event.getPointerId(event.actionIndex) != activePointerId) {
                            return swiping
                        }
                        if (!swiping) {
                            activePointerId = -1
                            return false
                        }
                        complete(
                            v,
                            event.getX(event.actionIndex) - downX,
                        )
                        return true
                    }
                    android.view.MotionEvent.ACTION_CANCEL -> {
                        if (!swiping) {
                            activePointerId = -1
                            return false
                        }
                        release(v)
                        snapBack(v)
                        activePointerId = -1
                        swiping = false
                        return true
                    }
                    else -> return false
                }
            }
        }
    }

    @SuppressLint("ResourceType")
    private fun buildTabRows(ctx: android.content.Context, root: LinearLayout) {
        val dpToPx = { dp: Int -> (dp * density).toInt() }

        val visible = tabs.mapIndexedNotNull { index, tab ->
            if (tab.pendingDelete || tab.pendingDismiss) null else index to tab
        }
        // Prune stale selection against current visible owned ids so the
        // count and Move never stay inflated after close/move.
        selectedIds.retainAll(visible.map { it.second.id.toString() }.toSet())

        // --- Spec 4.1 dual-mode segmented toggle (always visible, even empty). ---
        val toggleRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            contentDescription = "Tab switcher view mode"
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                setMargins(0, 0, 0, dpToPx(8))
            }
        }
        val isCompact = switcherMode == AppPreferences.TAB_SWITCHER_COMPACT_LIST
        val compactBtn = MaterialButton(ctx).apply {
            text = "Compact List"
            isCheckable = true
            isChecked = isCompact
            isSelected = isCompact
            contentDescription = if (isCompact) {
                "Compact List mode, selected"
            } else {
                "Compact List mode"
            }
            insetTop = 0
            insetBottom = 0
            minimumHeight = dpToPx(48)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(0, 0, dpToPx(4), 0)
            }
            setOnClickListener { switchMode(AppPreferences.TAB_SWITCHER_COMPACT_LIST) }
        }
        val visualBtn = MaterialButton(ctx).apply {
            text = "Visual Cards"
            isCheckable = true
            isChecked = !isCompact
            isSelected = !isCompact
            contentDescription = if (!isCompact) {
                "Visual Cards mode, selected"
            } else {
                "Visual Cards mode"
            }
            insetTop = 0
            insetBottom = 0
            minimumHeight = dpToPx(48)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { switchMode(AppPreferences.TAB_SWITCHER_VISUAL_CARDS) }
        }
        toggleRow.addView(compactBtn)
        toggleRow.addView(visualBtn)
        root.addView(toggleRow)

        // --- Spec 4.4 transient search header: local case-insensitive
        // title/domain filter, volatile only (never persisted/logged), kept
        // across Compact<->Cards toggle via [filterQuery]. Clear restores. ---
        val filterActive = isFilterActive(filterQuery)
        val allowReorder = isReorderEnabled()
        val searchRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                setMargins(0, 0, 0, dpToPx(8))
            }
        }
        val searchInput = android.widget.EditText(ctx).apply {
            tag = SEARCH_INPUT_TAG
            hint = FILTER_HINT
            contentDescription = FILTER_HINT
            setSingleLine(true)
            // Filter-style input with no personalized learning: transient
            // query text must never feed keyboards, history, or saved state.
            inputType = (
                android.text.InputType.TYPE_CLASS_TEXT or
                    android.text.InputType.TYPE_TEXT_VARIATION_FILTER
                )
            imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            isSaveEnabled = false
            filters = arrayOf(android.text.InputFilter.LengthFilter(FILTER_MAX_LENGTH))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            minimumHeight = dpToPx(48)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(0, 0, dpToPx(8), 0)
            }
            setText(filterQuery)
            setSelection(text?.length ?: 0)
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: android.text.Editable?) {
                    val next = sanitizeFilterQuery(s?.toString())
                    if (next == filterQuery) return
                    filterQuery = next
                    // Keep the list scroll anchor across filter keystrokes.
                    val savedScroll = try {
                        rowsScroller?.scrollY ?: cardsScroller?.scrollY ?: 0
                    } catch (_: Exception) {
                        0
                    }
                    populate(restoreScrollY = savedScroll)
                    // Restore focus to the recreated search field so typing
                    // continues without dismissal; selection stays at the end.
                    try {
                        val recreated =
                            root.findViewWithTag<android.widget.EditText>(SEARCH_INPUT_TAG)
                        recreated?.requestFocus()
                        recreated?.setSelection(recreated.text?.length ?: 0)
                    } catch (_: Exception) {
                    }
                }
            })
        }
        searchRow.addView(searchInput)
        searchRow.addView(
            MaterialButton(ctx).apply {
                text = "Clear"
                contentDescription = "Clear search"
                insetTop = 0
                insetBottom = 0
                minimumHeight = dpToPx(48)
                isEnabled = filterActive
                setOnClickListener {
                    val savedScroll = try {
                        rowsScroller?.scrollY ?: cardsScroller?.scrollY ?: 0
                    } catch (_: Exception) {
                        0
                    }
                    if (clearFilterState()) populate(restoreScrollY = savedScroll)
                }
            },
        )
        root.addView(searchRow)

        // Filtered derivation: stable UUID order from visibleTabs(), local
        // real-time subset on volatile title/domain. Selection pruning above
        // uses the full visible set so filtering never drops selection.
        val filtered = if (!filterActive) {
            visible
        } else {
            visible.filter { (_, tab) ->
                matchesTabFilter(tab.title, domainFor(tab), filterQuery)
            }
        }
        val filteredPins = if (isPrivateWorkspace) {
            emptyList()
        } else if (!filterActive) {
            pinnedEntries
        } else {
            pinnedEntries.filter { matchesPinnedFilter(it.domainLabel, it.ownerName, filterQuery) }
        }

        // --- Empty workspace: toggle + empty state with URL entry path. ---
        // No session is opened here; New Tab creates a session-less tab and
        // focuses URL input via the host callback.
        if (visible.isEmpty() && (pinnedEntries.isEmpty() || isPrivateWorkspace) && !filterActive) {
            root.addView(
                TextView(ctx).apply {
                    text = "No tabs open"
                    contentDescription = "No tabs open in this workspace"
                    textSize = 14f
                    setPadding(0, dpToPx(4), 0, dpToPx(8))
                },
            )
        }

        // Accessible empty-results message when the filter matches nothing.
        // Never echoes titles/URLs; Clear restores the full list.
        val emptyMessage = filterEmptyMessage(filtered.size + filteredPins.size, filterQuery)
        if (emptyMessage != null) {
            root.addView(
                TextView(ctx).apply {
                    text = emptyMessage
                    contentDescription = emptyMessage
                    textSize = 14f
                    setPadding(0, dpToPx(4), 0, dpToPx(8))
                },
            )
        }

        // --- Shared Pinned section (standard workspaces only). ---
        // Spec 4.4: filtered by the same transient query; tap switches to the
        // owning workspace/account via the existing command (no copy).
        if (!isPrivateWorkspace && filteredPins.isNotEmpty()) {
            root.addView(
                TextView(ctx).apply {
                    text = "Pinned"
                    contentDescription = "Pinned tabs shared from other workspaces"
                    textSize = 14f
                    setTypeface(null, android.graphics.Typeface.BOLD)
                    setPadding(0, 0, 0, dpToPx(4))
                },
            )
            for (entry in filteredPins) {
                val label = WorkspaceManager.sharedPinLabel(entry)
                val row = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply {
                        setMargins(0, 0, 0, dpToPx(8))
                    }
                }
                val openBtn = MaterialButton(ctx).apply {
                    text = "📌 $label"
                    contentDescription = "Open pinned tab $label in its owning workspace"
                    shapeAppearanceModel = ShapeAppearanceModel.builder()
                        .setAllCorners(CornerFamily.ROUNDED, 48f)
                        .build()
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    minimumHeight = dpToPx(48)
                    setOnClickListener {
                        onOpenPin(entry.tabId)
                        dismiss()
                    }
                }
                row.addView(openBtn)
                root.addView(row)
            }
        }

        // --- Header: title + Select tabs toggle. ---
        val headerRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                setMargins(0, 0, 0, dpToPx(8))
            }
        }
        headerRow.addView(
            TextView(ctx).apply {
                text = if (selectionMode) {
                    val count = selectedIds.size
                    if (count == 0) "Select tabs" else "Selected $count"
                } else {
                    "Tabs"
                }
                contentDescription = if (selectionMode) {
                    val count = selectedIds.size
                    if (count == 0) "Select tabs mode. No tabs selected." else "$count tabs selected."
                } else {
                    "Tabs"
                }
                textSize = 16f
                setTypeface(null, android.graphics.Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            },
        )
        if (!selectionMode) {
            headerRow.addView(
                MaterialButton(ctx).apply {
                    text = "Select tabs"
                    contentDescription = "Enter tab selection mode"
                    insetTop = 0
                    insetBottom = 0
                    minimumHeight = dpToPx(48)
                    setOnClickListener {
                        selectionMode = true
                        selectedIds.clear()
                        populate()
                    }
                },
            )
        }
        root.addView(headerRow)

        // --- Spec 4.3 Visual Cards: 2-column scrolling grid of hardened
        // cards. Each card shows a bounded RAM-only preview slot (bitmap, or
        // domain label plus neutral fallback icon on miss/eviction/restart),
        // favicon, volatile title/domain fallback, domain, a >=48 dp close
        // target, a selected ring, and honest Active/Suspended/Will reload
        // text with TalkBack status. Stable order/count from the same visible
        // list + stable ids; tap selects via the existing switchToTab command
        // path and 40% swipe / close share the same Undo dismissal command;
        // no sessions are opened, activated, or closed here.
        // Spec 4.4: grid renders the transient filtered subset; reorder has no
        // card affordance while filtered (guard lives on rows). ---
        if (switcherMode == AppPreferences.TAB_SWITCHER_VISUAL_CARDS && !selectionMode) {
            val reducedMotion = isReducedMotion()
            val grid = android.widget.GridLayout(ctx).apply {
                columnCount = 2
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
            }
            for ((position, entry) in filtered.withIndex()) {
                val tab = entry.second
                val tabId = tab.id.toString()
                val domain = domainFor(tab)
                val base = neutralLabel(tab.title, domain)
                val isActive = tabId == activeTabId
                val status = cardStatusText(tab.session != null, tab.recoveryQuality)
                val countSuffix = "tab ${position + 1} of ${filtered.size}"
                val cardDesc = cardContentDescription(base, status, position + 1, filtered.size, isActive)
                val card = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    // Stable UUID rendering: tag follows the tab id, never position.
                    tag = tabId
                    layoutParams = android.widget.GridLayout.LayoutParams().apply {
                        width = 0
                        columnSpec = android.widget.GridLayout.spec(
                            position % 2,
                            1f,
                        )
                        setMargins(dpToPx(4), dpToPx(4), dpToPx(4), dpToPx(4))
                    }
                }
                // Preview slot: bounded RAM-only bitmap when present and
                // allowed, else domain label + neutral fallback icon rendered
                // immediately (no retry loop; card stays selectable). A
                // recycled bitmap (post-eviction race) falls back like a miss.
                val rawBitmap = try {
                    if (tab.isPrivate && !privatePreviewsSecure) {
                        null
                    } else {
                        TabPreviewCache.get(tab.id)
                    }
                } catch (_: Exception) {
                    null
                }
                val bitmap = try {
                    if (rawBitmap?.isRecycled == true) null else rawBitmap
                } catch (_: Exception) {
                    null
                }
                if (!shouldShowCardFallback(bitmap != null, tab.isPrivate, privatePreviewsSecure)) {
                    val preview = android.widget.ImageView(ctx).apply {
                        contentDescription = null
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                        scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            dpToPx(96),
                        )
                        try {
                            setImageBitmap(bitmap)
                        } catch (_: Exception) {
                        }
                    }
                    card.addView(preview)
                } else {
                    val fallbackBox = LinearLayout(ctx).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            dpToPx(96),
                        )
                    }
                    fallbackBox.addView(
                        TextView(ctx).apply {
                            text = fallbackInitial(tab.title, domain)
                            contentDescription = null
                            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                            gravity = Gravity.CENTER
                            textSize = 24f
                            setTypeface(null, android.graphics.Typeface.BOLD)
                        },
                    )
                    fallbackBox.addView(
                        TextView(ctx).apply {
                            text = domain.ifEmpty { "New Tab" }
                            contentDescription = null
                            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                            gravity = Gravity.CENTER
                            textSize = 12f
                            maxLines = 1
                            ellipsize = android.text.TextUtils.TruncateAt.END
                        },
                    )
                    card.addView(fallbackBox)
                }
                // Title row: favicon slot (neutral initial only, decorative)
                // plus the select control announcing identity + status + order.
                val titleRow = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    )
                }
                titleRow.addView(
                    TextView(ctx).apply {
                        text = fallbackInitial(tab.title, domain)
                        contentDescription = null
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                        gravity = Gravity.CENTER
                        textSize = 14f
                        setTypeface(null, android.graphics.Typeface.BOLD)
                        layoutParams = LinearLayout.LayoutParams(dpToPx(32), dpToPx(32)).apply {
                            setMargins(0, 0, dpToPx(8), 0)
                        }
                    },
                )
                val selectBtn = MaterialButton(ctx).apply {
                    text = base
                    contentDescription = cardDesc
                    // Stable UUID tag so tests can find the labeled button.
                    tag = tabId
                    minimumHeight = dpToPx(48)
                    maxLines = 1
                    isSingleLine = true
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    insetTop = 0
                    insetBottom = 0
                    shapeAppearanceModel = ShapeAppearanceModel.builder()
                        .setAllCorners(CornerFamily.ROUNDED, 48f)
                        .build()
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    if (isActive) {
                        try {
                            val ta = context.obtainStyledAttributes(
                                intArrayOf(com.google.android.material.R.attr.colorOutline),
                            )
                            strokeWidth = (2 * density).toInt()
                            setStrokeColor(ColorStateList.valueOf(ta.getColor(0, 0)))
                            ta.recycle()
                        } catch (_: Exception) {
                        }
                    }
                    setOnClickListener {
                        selectTabById(tabId)
                    }
                }
                titleRow.addView(selectBtn)
                card.addView(titleRow)
                // Meta row: domain + honest recovery status (decorative; the
                // select control announces) plus the >=48 dp close target
                // sharing the same dismissal command as swipe.
                val metaRow = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    )
                }
                metaRow.addView(
                    TextView(ctx).apply {
                        text = if (domain.isEmpty()) status else "$domain • $status"
                        contentDescription = null
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                        textSize = 12f
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    },
                )
                metaRow.addView(
                    MaterialButton(ctx).apply {
                        text = "X"
                        contentDescription = closeActionLabel(base, countSuffix)
                        tooltipText = contentDescription
                        shapeAppearanceModel = ShapeAppearanceModel.builder()
                            .setAllCorners(CornerFamily.ROUNDED, 48f)
                            .build()
                        insetTop = 0
                        insetBottom = 0
                        setPadding(0, 0, 0, 0)
                        minWidth = 0
                        minimumWidth = 0
                        layoutParams = LinearLayout.LayoutParams(dpToPx(48), dpToPx(48))
                        setOnClickListener {
                            closeTabById(tabId)
                        }
                    },
                )
                card.addView(metaRow)
                // 40% swipe on the card or its select target runs the same
                // Undo dismissal; subthreshold/cancel snaps back and vertical
                // scroll hands back to the grid scroller (never dismisses).
                card.setOnTouchListener(
                    swipeTouchListener(card, tabId, reducedMotion),
                )
                selectBtn.setOnTouchListener(
                    swipeTouchListener(card, tabId, reducedMotion),
                )
                // TalkBack Close equivalent on the announced select control.
                try {
                    rowActionIds["$tabId:close"] =
                        androidx.core.view.ViewCompat.addAccessibilityAction(
                            selectBtn,
                            closeActionLabel(base, countSuffix),
                        ) { _, _ ->
                            closeTabById(tabId)
                            true
                        }
                } catch (_: Exception) {
                }
                grid.addView(card)
            }
            // Bounded grid viewport reuses the shared compact cap so very
            // large workspaces scroll instead of mis-measuring the sheet.
            val cardsViewportDp = rowsViewportHeightDp(filtered.size)
            val gridScroll = android.widget.ScrollView(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    if (cardsViewportDp != null) dpToPx(cardsViewportDp) else LinearLayout.LayoutParams.WRAP_CONTENT,
                )
                isFillViewport = false
                addView(grid)
            }
            cardsScroller = gridScroll
            root.addView(gridScroll)
            // Footer stays shared: New Tab is the URL entry path for empty
            // and populated workspaces alike.
            val newTabButton = MaterialButton(ctx).apply {
                text = "+ New Tab"
                contentDescription = "Create a new tab"
                shapeAppearanceModel = ShapeAppearanceModel.builder()
                    .setAllCorners(CornerFamily.ROUNDED, 48f)
                    .build()
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    setMargins(0, dpToPx(8), 0, 0)
                }
                setOnClickListener {
                    onNewTabClicked()
                    dismiss()
                }
            }
            root.addView(newTabButton)
            return
        }

        // --- Spec 4.2 dense compact rows in a bounded scroll viewport. ---
        // >=7 full >=48 dp rows visible at 6-in 1080p baseline; extra rows
        // scroll. Scroll position is anchored across mode toggles.
        val fontScale = try {
            ctx.resources.configuration.fontScale
        } catch (_: Exception) {
            1f
        }
        val rowMaxLines = maxLinesForFontScale(fontScale)
        val reducedMotion = isReducedMotion()
        val rowsBox = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        val viewportDp = rowsViewportHeightDp(filtered.size, rowMaxLines)
        val rowsScroll = android.widget.ScrollView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                if (viewportDp != null) dpToPx(viewportDp) else LinearLayout.LayoutParams.WRAP_CONTENT,
            )
            isFillViewport = false
            // Never intercept horizontal swipes as vertical scrolls: the row
            // claims horizontal-dominant gestures via disallow-intercept.
            addView(rowsBox)
        }
        rowsScroller = rowsScroll
        root.addView(rowsScroll)

        for ((position, entry) in filtered.withIndex()) {
            val (index, tab) = entry
            val domain = domainFor(tab)
            // Volatile only: never persisted, never the full URL/query.
            val baseLabel = neutralLabel(tab.title, domain)
            val qualitySuffix = ResidentPoolPolicy.suspendLabelSuffix(
                tab.session != null,
                tab.recoveryQuality,
            ).ifEmpty {
                if (tab.session != null) {
                    when (tab.recoveryQuality) {
                        RecoveryQuality.CHECKPOINT -> " • Restoring"
                        RecoveryQuality.RELOAD_ONLY -> " • Reloading"
                        else -> ""
                    }
                } else {
                    ""
                }
            }
            // Inline destination recovery state (durable across dismiss: RAM on the tab).
            val recoverySuffix = when {
                tab.loadFailed -> " • Couldn't load"
                tab.isReloading -> " • Reloading"
                tab.session == null && (tab.currentUrl.isNotEmpty() || tab.recoveryFallbackUrl.isNotEmpty()) ->
                    " • Will reload"
                else -> ""
            }
            val label = baseLabel + qualitySuffix + recoverySuffix
            val selected = tab.id.toString() in selectedIds
            val isActiveRow = tab.id.toString() == activeTabId
            // TalkBack identity/count/selection/recovery in one announcement.
            // Spec 4.4: count reflects the transient filtered subset.
            val countSuffix = "tab ${position + 1} of ${filtered.size}"
            val rowIdentityDesc = if (selectionMode) {
                if (selected) "Selected tab $label, $countSuffix" else "Not selected tab $label, $countSuffix"
            } else if (isActiveRow) {
                "Selected tab $label, $countSuffix"
            } else {
                "Select tab $label, $countSuffix"
            }

            val tabRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                // Stable UUID rendering: tag follows the tab id, never position.
                tag = tab.id.toString()
                minimumHeight = dpToPx(COMPACT_ROW_MIN_HEIGHT_DP)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    setMargins(0, 0, 0, dpToPx(8))
                }
                if (selectionMode && selected) {
                    // Tinted background plus clear outline; no checkbox controls.
                    try {
                        val ta = context.obtainStyledAttributes(
                            intArrayOf(
                                com.google.android.material.R.attr.colorSecondaryContainer,
                                com.google.android.material.R.attr.colorOutline,
                            ),
                        )
                        backgroundTintList = ColorStateList.valueOf(ta.getColor(0, 0))
                        ta.recycle()
                    } catch (_: Exception) {
                    }
                }
                setOnDragListener { _, event ->
                    if (selectionMode || !allowReorder) {
                        false
                    } else if (event.action == DragEvent.ACTION_DROP) {
                        val from = try {
                            event.clipData.getItemAt(0).text.toString().toInt()
                        } catch (_: Exception) {
                            -1
                        }
                        if (from != -1 && from != position) {
                            onTabMoved(from, position)
                            dismiss()
                        }
                        true
                    } else {
                        event.action == DragEvent.ACTION_DRAG_STARTED ||
                            event.action == DragEvent.ACTION_DRAG_ENTERED ||
                            event.action == DragEvent.ACTION_DRAG_LOCATION ||
                            event.action == DragEvent.ACTION_DRAG_ENDED
                    }
                }
            }

            val tabButton = MaterialButton(ctx).apply {
                // Spec 4.2 dense compact item: title/domain fallback with the
                // active dot as the single active marker (no text prefix).
                // Order/count come from the same visible list; tap reuses
                // switchToTab and dismisses <=100 ms (0 ms reduced motion).
                // No sessions opened/closed here.
                text = label
                contentDescription = rowIdentityDesc
                // Stable UUID tag so tests can find the labeled button.
                tag = tab.id.toString()
                minimumHeight = dpToPx(COMPACT_ROW_MIN_HEIGHT_DP)
                // >130% font reflows to 2 lines; baseline stays single-line.
                maxLines = rowMaxLines
                isSingleLine = rowMaxLines == 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                shapeAppearanceModel = ShapeAppearanceModel.builder()
                    .setAllCorners(CornerFamily.ROUNDED, 48f)
                    .build()
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    setMargins(0, 0, dpToPx(4), 0)
                }
                if (selectionMode && selected) {
                    try {
                        val ta = context.obtainStyledAttributes(
                            intArrayOf(com.google.android.material.R.attr.colorOutline),
                        )
                        strokeWidth = (2 * density).toInt()
                        setStrokeColor(ColorStateList.valueOf(ta.getColor(0, 0)))
                        ta.recycle()
                    } catch (_: Exception) {
                    }
                }
                setOnClickListener {
                    if (selectionMode) {
                        val id = tab.id.toString()
                        if (!selectedIds.remove(id)) selectedIds.add(id)
                        populate()
                    } else {
                        onTabSelected(index)
                        dismiss()
                    }
                }
            }

            // Favicon slot: neutral domain-initial fallback only (no fetch,
            // no bitmap, no persistence). Decorative; the button announces.
            val faviconFallback = TextView(ctx).apply {
                text = fallbackInitial(tab.title, domain)
                contentDescription = null
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                gravity = Gravity.CENTER
                textSize = 14f
                setTypeface(null, android.graphics.Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(dpToPx(32), dpToPx(32)).apply {
                    setMargins(0, 0, dpToPx(8), 0)
                }
            }
            // Active dot: visible marker for the foreground tab (decorative;
            // selection is announced by the button description).
            val activeDot = TextView(ctx).apply {
                text = "●"
                contentDescription = null
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                textSize = 8f
                visibility = if (isActiveRow && !selectionMode) View.VISIBLE else View.INVISIBLE
                layoutParams = LinearLayout.LayoutParams(dpToPx(16), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    setMargins(0, 0, dpToPx(4), 0)
                }
            }
            tabRow.addView(faviconFallback)
            tabRow.addView(activeDot)
            tabRow.addView(tabButton)

            if (!selectionMode) {
                // Swipe starts on the row background or the tap target; each
                // view gets its own listener driving the shared row offset.
                tabRow.setOnTouchListener(
                    swipeTouchListener(tabRow, tab.id.toString(), reducedMotion),
                )
                tabButton.setOnTouchListener(
                    swipeTouchListener(tabRow, tab.id.toString(), reducedMotion),
                )
                // TalkBack Close/Move equivalents live on the labeled button
                // (the reachable announced control), with tab-count suffixes.
                try {
                    rowActionIds["${tab.id}:close"] =
                        androidx.core.view.ViewCompat.addAccessibilityAction(
                            tabButton,
                            closeActionLabel(label, countSuffix),
                        ) { _, _ ->
                            closeTabById(tab.id.toString())
                            true
                        }
                    // Spec 4.4 filtered-reorder guard: no unambiguous
                    // before/after anchors while filtered, so Move actions
                    // stay disabled until the filter clears.
                    if (allowReorder && isValidReorder(position, position - 1, filtered.size)) {
                        rowActionIds["${tab.id}:up"] =
                            androidx.core.view.ViewCompat.addAccessibilityAction(
                                tabButton,
                                moveActionLabel(label, countSuffix, true),
                            ) { _, _ ->
                                onTabMoved(position, position - 1)
                                dismiss()
                                true
                            }
                    }
                    if (allowReorder && isValidReorder(position, position + 1, filtered.size)) {
                        rowActionIds["${tab.id}:down"] =
                            androidx.core.view.ViewCompat.addAccessibilityAction(
                                tabButton,
                                moveActionLabel(label, countSuffix, false),
                            ) { _, _ ->
                                onTabMoved(position, position + 1)
                                dismiss()
                                true
                            }
                    }
                } catch (_: Exception) {
                }
            }

            if (selectionMode) {
                rowsBox.addView(tabRow)
                // Inline retry stays out of selection mode (simplified actions).
                continue
            }

            // Inline retry for failed committed destinations (≥ 48dp target).
            if (tab.loadFailed) {
                val retryBtn = MaterialButton(ctx).apply {
                    text = "Retry"
                    contentDescription = "Retry loading $label"
                    tooltipText = contentDescription
                    shapeAppearanceModel = ShapeAppearanceModel.builder()
                        .setAllCorners(CornerFamily.ROUNDED, 48f)
                        .build()
                    insetTop = 0
                    insetBottom = 0
                    setPadding(0, 0, 0, 0)
                    minWidth = 0
                    minimumWidth = 0
                    isEnabled = !tab.retryInFlight
                    layoutParams = LinearLayout.LayoutParams(dpToPx(72), dpToPx(48)).apply {
                        setMargins(0, 0, dpToPx(4), 0)
                    }
                    setOnClickListener {
                        onRetryTab(index)
                        dismiss()
                    }
                }
                tabRow.addView(retryBtn)
            }

            val pinBtn = if (tab.isSharedPinned) {
                MaterialButton(ctx).apply {
                    text = "📍"
                    contentDescription = "Unpin tab $label. The original tab stays open."
                    tooltipText = contentDescription
                    shapeAppearanceModel = ShapeAppearanceModel.builder()
                        .setAllCorners(CornerFamily.ROUNDED, 48f)
                        .build()
                    insetTop = 0
                    insetBottom = 0
                    setPadding(0, 0, 0, 0)
                    minWidth = 0
                    minimumWidth = 0
                    layoutParams = LinearLayout.LayoutParams(dpToPx(48), dpToPx(48)).apply {
                        setMargins(0, 0, dpToPx(4), 0)
                    }
                    setOnClickListener {
                        onUnpinTab(index)
                        dismiss()
                    }
                }
            } else {
                MaterialButton(ctx).apply {
                    text = "📌"
                    // The coordinator always rejects pins from private
                    // workspaces, so the control stays disabled there.
                    val pinBlocked = tab.isPrivate || isPrivateWorkspace
                    contentDescription = when {
                        isPrivateWorkspace -> "Pin unavailable in private workspaces"
                        tab.isPrivate -> "Pin unavailable for private tab $label"
                        else -> "Pin tab $label to all workspaces"
                    }
                    tooltipText = contentDescription
                    shapeAppearanceModel = ShapeAppearanceModel.builder()
                        .setAllCorners(CornerFamily.ROUNDED, 48f)
                        .build()
                    insetTop = 0
                    insetBottom = 0
                    setPadding(0, 0, 0, 0)
                    minWidth = 0
                    minimumWidth = 0
                    isEnabled = !pinBlocked
                    layoutParams = LinearLayout.LayoutParams(dpToPx(48), dpToPx(48)).apply {
                        setMargins(0, 0, dpToPx(4), 0)
                    }
                    setOnClickListener {
                        onPinTab(index)
                        dismiss()
                    }
                }
            }
            tabRow.addView(pinBtn)

            val moveBtn = MaterialButton(ctx).apply {
                text = "⇄"
                contentDescription = "Move tab $label to another workspace"
                tooltipText = contentDescription
                shapeAppearanceModel = ShapeAppearanceModel.builder()
                    .setAllCorners(CornerFamily.ROUNDED, 48f)
                    .build()
                insetTop = 0
                insetBottom = 0
                setPadding(0, 0, 0, 0)
                minWidth = 0
                minimumWidth = 0
                layoutParams = LinearLayout.LayoutParams(dpToPx(48), dpToPx(48)).apply {
                    setMargins(0, 0, dpToPx(4), 0)
                }
                setOnClickListener {
                    // Single surface: dismiss this sheet before the picker
                    // opens so sheets never stack.
                    dismiss()
                    onMoveSingleRequest(index)
                }
            }
            tabRow.addView(moveBtn)

            val dragHandle = MaterialButton(ctx).apply {
                text = "⠿"
                // Spec 4.4: while filtered, reorder lacks unambiguous
                // anchors, so the handle stays disabled until Clear.
                contentDescription = if (allowReorder) {
                    "Reorder tab $label. Use move up or down to reorder."
                } else {
                    "Reorder unavailable while search is active. Clear search to reorder."
                }
                tooltipText = contentDescription
                shapeAppearanceModel = ShapeAppearanceModel.builder()
                    .setAllCorners(CornerFamily.ROUNDED, 48f)
                    .build()
                insetTop = 0
                insetBottom = 0
                setPadding(0, 0, 0, 0)
                minWidth = 0
                minimumWidth = 0
                isFocusable = true
                isEnabled = allowReorder
                layoutParams = LinearLayout.LayoutParams(dpToPx(48), dpToPx(48)).apply {
                    setMargins(0, 0, dpToPx(4), 0)
                }
                setOnLongClickListener { view ->
                    if (!allowReorder) return@setOnLongClickListener false
                    val data = ClipData.newPlainText("tab-position", position.toString())
                    view.startDragAndDrop(data, View.DragShadowBuilder(tabRow), null, 0)
                    true
                }
            }

            val duplicateBtn = MaterialButton(ctx).apply {
                text = "⧉"
                contentDescription = "Duplicate tab $label"
                tooltipText = contentDescription
                shapeAppearanceModel = ShapeAppearanceModel.builder()
                    .setAllCorners(CornerFamily.ROUNDED, 48f)
                    .build()
                insetTop = 0
                insetBottom = 0
                setPadding(0, 0, 0, 0)
                minWidth = 0
                minimumWidth = 0
                layoutParams = LinearLayout.LayoutParams(dpToPx(48), dpToPx(48)).apply {
                    setMargins(0, 0, dpToPx(4), 0)
                }
                setOnClickListener {
                    onTabDuplicated(index)
                    dismiss()
                }
            }

            val moveUpBtn = MaterialButton(ctx).apply {
                text = "↑"
                contentDescription = if (allowReorder) {
                    "Move tab $label up"
                } else {
                    "Move tab $label up unavailable while search is active"
                }
                tooltipText = contentDescription
                shapeAppearanceModel = ShapeAppearanceModel.builder()
                    .setAllCorners(CornerFamily.ROUNDED, 48f)
                    .build()
                insetTop = 0
                insetBottom = 0
                setPadding(0, 0, 0, 0)
                minWidth = 0
                minimumWidth = 0
                isEnabled = allowReorder && position > 0
                layoutParams = LinearLayout.LayoutParams(dpToPx(48), dpToPx(48)).apply {
                    setMargins(0, 0, dpToPx(4), 0)
                }
                setOnClickListener {
                    if (allowReorder && position > 0) {
                        onTabMoved(position, position - 1)
                        dismiss()
                    }
                }
            }

            val moveDownBtn = MaterialButton(ctx).apply {
                text = "↓"
                contentDescription = if (allowReorder) {
                    "Move tab $label down"
                } else {
                    "Move tab $label down unavailable while search is active"
                }
                tooltipText = contentDescription
                shapeAppearanceModel = ShapeAppearanceModel.builder()
                    .setAllCorners(CornerFamily.ROUNDED, 48f)
                    .build()
                insetTop = 0
                insetBottom = 0
                setPadding(0, 0, 0, 0)
                minWidth = 0
                minimumWidth = 0
                isEnabled = allowReorder && position < filtered.size - 1
                layoutParams = LinearLayout.LayoutParams(dpToPx(48), dpToPx(48)).apply {
                    setMargins(0, 0, dpToPx(4), 0)
                }
                setOnClickListener {
                    if (allowReorder && position < filtered.size - 1) {
                        onTabMoved(position, position + 1)
                        dismiss()
                    }
                }
            }

            val closeBtn = MaterialButton(ctx).apply {
                text = "X"
                // Explicit close shares identical semantics with swipe
                // dismissal: same onTabClosed command + rolling Undo batch,
                // and the same TalkBack Close equivalence.
                contentDescription = "Close tab $label, $countSuffix"
                tooltipText = contentDescription
                shapeAppearanceModel = ShapeAppearanceModel.builder()
                    .setAllCorners(CornerFamily.ROUNDED, 48f)
                    .build()
                insetTop = 0
                insetBottom = 0
                setPadding(0, 0, 0, 0)
                minWidth = 0
                minimumWidth = 0
                layoutParams = LinearLayout.LayoutParams(dpToPx(48), dpToPx(48))
                setOnClickListener {
                    onTabClosed(index)
                    dismiss()
                }
            }

            tabRow.addView(dragHandle)
            tabRow.addView(duplicateBtn)
            tabRow.addView(moveUpBtn)
            tabRow.addView(moveDownBtn)
            tabRow.addView(closeBtn)
            rowsBox.addView(tabRow)
        }

        // --- Selection-mode action row: count, Move, Cancel. ---
        if (selectionMode) {
            val actionRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    setMargins(0, dpToPx(8), 0, 0)
                }
            }
            val cancelBtn = MaterialButton(ctx).apply {
                text = "Cancel"
                contentDescription = "Cancel tab selection without changing anything"
                insetTop = 0
                insetBottom = 0
                minimumHeight = dpToPx(48)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    setMargins(0, 0, dpToPx(8), 0)
                }
                setOnClickListener {
                    selectionMode = false
                    selectedIds.clear()
                    populate()
                }
            }
            val moveBtn = MaterialButton(ctx).apply {
                text = "Move"
                contentDescription = if (selectedIds.isEmpty()) {
                    "Move selected tabs. Disabled with no owned tabs selected."
                } else {
                    "Move ${selectedIds.size} selected tabs"
                }
                insetTop = 0
                insetBottom = 0
                minimumHeight = dpToPx(48)
                isEnabled = selectedIds.isNotEmpty()
                setOnClickListener {
                    // Map stable ids back to current indices of owned tabs,
                    // then hand off to the single destination picker without
                    // stacking sheets.
                    val indices = visible.mapNotNull { (index, tab) ->
                        if (tab.id.toString() in selectedIds) index else null
                    }
                    if (indices.isNotEmpty()) {
                        dismiss()
                        onMoveBatchRequest(indices)
                    }
                }
            }
            actionRow.addView(cancelBtn)
            actionRow.addView(moveBtn)
            root.addView(actionRow)
            return
        }

        val newTabButton = MaterialButton(ctx).apply {
            text = "+ New Tab"
            contentDescription = "Create a new tab"
            shapeAppearanceModel = ShapeAppearanceModel.builder()
                .setAllCorners(CornerFamily.ROUNDED, 48f)
                .build()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                setMargins(0, dpToPx(8), 0, 0)
            }
            val ta = ctx.obtainStyledAttributes(
                intArrayOf(
                    com.google.android.material.R.attr.colorTertiaryContainer,
                    com.google.android.material.R.attr.colorOnTertiaryContainer,
                ),
            )
            backgroundTintList = ColorStateList.valueOf(ta.getColor(0, 0))
            setTextColor(ta.getColor(1, 0))
            ta.recycle()
            setOnClickListener {
                onNewTabClicked()
                dismiss()
            }
        }
        root.addView(newTabButton)

        // Spec 4.4: Close All always targets the whole active workspace,
        // never the filtered subset (isCloseAllScopedToFilter() == false).
        // The label stays "Close All"; the description discloses scope.
        if (shouldShowCloseAll(visible.size)) {
            val closeAllButton = MaterialButton(ctx).apply {
                text = "Close All"
                contentDescription = closeAllContentDescription(filterActive)
                shapeAppearanceModel = ShapeAppearanceModel.builder()
                    .setAllCorners(CornerFamily.ROUNDED, 48f)
                    .build()
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    setMargins(0, dpToPx(8), 0, 0)
                }
                setOnClickListener {
                    if (performCloseAll()) {
                        try {
                            dismiss()
                        } catch (_: Exception) {
                        }
                    }
                }
            }
            root.addView(closeAllButton)
        }
    }
}
