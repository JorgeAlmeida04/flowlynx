package com.flowlynx.browser.toolbar

import android.annotation.SuppressLint
import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.fragment.app.Fragment
import com.flowlynx.R
import com.google.android.material.button.MaterialButton
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

class ToolbarFragment : Fragment(R.layout.tool_bar) {
    var listener: ToolbarListener? = null
    private var startupReady = true
    private val actionListener: ToolbarListener? get() = listener.takeIf { startupReady }
    fun setStartupReady(ready: Boolean) {
        startupReady = ready
        if (!ready) {
            view?.clearFocus()
            if (::urlBar.isInitialized) {
                urlBar.clearFocus()
                val ime = context?.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                ime?.hideSoftInputFromWindow(urlBar.windowToken, 0)
            }
        }
        if (::urlBar.isInitialized) urlBar.isEnabled = ready
        dockTargets.forEach { it.isEnabled = ready }
        view?.importantForAccessibility = if (ready) View.IMPORTANT_FOR_ACCESSIBILITY_AUTO else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }

    private lateinit var urlBar: TextInputEditText
    private lateinit var urlInputLayout: TextInputLayout
    private lateinit var urlPill: MaterialButton
    private lateinit var btnSecurity: MaterialButton
    private lateinit var scrubPreview: TextView

    /**
     * Spec 3.3 region arbitration state. One recognizer owns each gesture
     * after touch-slop/axis lock; all constants route through [DockGestures]
     * so the math stays unit-tested without Android.
     */
    private var lastTabCount: Int = 0
    private var touchSlopPx: Int = 0
    private var scrubStepPx: Float = 1f
    private val dockTargets = mutableListOf<View>()

    /** Pill scrub: horizontal drag over the collapsed pill scrubs tabs. */
    private var scrubDownX = 0f
    private var scrubDownY = 0f
    private var scrubActive = false
    private var scrubSteps = 0

    /** Outer dock: horizontal switches workspace, upward opens tabs. */
    private var dockDownX = 0f
    private var dockDownY = 0f
    private var dockDownValid = false
    private var dockAxis = DockGestures.Axis.UNDECIDED
    private var pendingUrl: String? = null
    private var pendingEmoji: String? = null
    private var pendingTabCount: Int? = null
    private var pendingCanGoBack: Boolean? = null
    private var pendingCanGoForward: Boolean? = null

    /** Last committed page URL (domain source + cancel-restore value). RAM only. */
    private var lastUrl: String = ""

    /**
     * Spec 6.3 engine-truthful lock signal: the foreground tab's last
     * `onSecurityChange.isSecure`, or null when no signal arrived yet
     * (scheme-derived fallback renders instead). RAM only.
     */
    private var lastEngineSecure: Boolean? = null

    /**
     * Spec 6.3 engine-truthful lock refresh: records the foreground tab's
     * security signal and re-renders the collapsed pill (no-op before view
     * init; the pending signal applies at the next render).
     */
    fun updateSecurityState(engineSecure: Boolean?) {
        lastEngineSecure = engineSecure
        if (::urlBar.isInitialized) {
            try {
                renderCollapsed()
            } catch (_: Exception) {
            }
        }
    }

    /** Collapsed (pill) vs expanded (editor) state. */
    private var expanded: Boolean = false

    companion object {
        /** Dimmed alpha for a Back/Forward direction whose tap cannot go. */
        private const val NAV_DISABLED_ALPHA = 0.38f
    }

    /** Monotonic time of the last expand request (timing-contract probe). */
    private var expandRequestUptime: Long = -1L

    @SuppressLint("ClickableViewAccessibility")
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        urlBar = view.findViewById(R.id.url_bar)
        urlInputLayout = view.findViewById(R.id.url_input_layout)
        urlPill = view.findViewById(R.id.url_pill)
        btnSecurity = view.findViewById(R.id.btn_security)
        val btnTabs = view.findViewById<MaterialButton>(R.id.btn_tabs)
        val btnWorkspaces = view.findViewById<MaterialButton>(R.id.btn_workspace)
        val btnBack = view.findViewById<MaterialButton>(R.id.btn_back)
        val btnForward = view.findViewById<MaterialButton>(R.id.btn_forward)
        val btnMenu = view.findViewById<MaterialButton>(R.id.btn_menu)

        // Query text stays volatile: never in saved state.
        urlBar.isSaveEnabled = false

        // Spec 3.4: system Back ordering lives in the single Activity
        // callback (editor -> sheet -> page -> system); the fragment owns no
        // competing dispatcher callback so LIFO order stays deterministic.

        // Editor owns horizontal selection/cursor drags: disallow ancestors
        // (dock gesture detectors) from intercepting, but return false so the
        // editor still handles the gesture itself. The listener never consumes
        // clicks (always returns false; ACTION_UP is forwarded to
        // performClick), so click accessibility behavior is unchanged.
        val editorTouchIsolation = View.OnTouchListener { v, event ->
            if (UrlPill.consumesEditorTouch()) {
                when (event?.actionMasked) {
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE ->
                        try {
                            v.parent?.requestDisallowInterceptTouchEvent(true)
                        } catch (_: Exception) {
                        }
                    // Accessibility: acknowledge taps so TalkBack click
                    // actions still register; the editor keeps handling text.
                    MotionEvent.ACTION_UP -> try {
                        v.performClick()
                    } catch (_: Exception) {
                    }
                }
            }
            false
        }
        urlBar.setOnTouchListener(editorTouchIsolation)

        // Spec 3.3 gesture setup: slop/step budgets plus the pill + button
        // targets that own their touches (outer-dock detection ignores them).
        try {
            scrubPreview = view.findViewById(R.id.scrub_preview)
        } catch (_: Exception) {
        }
        try {
            touchSlopPx = ViewConfiguration.get(requireContext()).scaledTouchSlop
        } catch (_: Exception) {
            touchSlopPx = 0
        }
        try {
            scrubStepPx = DockGestures.SCRUB_STEP_DP * requireContext().resources.displayMetrics.density
        } catch (_: Exception) {
            scrubStepPx = 1f
        }
        dockTargets.clear()
        dockTargets.add(urlPill)
        dockTargets.add(btnSecurity)
        dockTargets.add(btnTabs)
        dockTargets.add(btnWorkspaces)
        dockTargets.add(btnBack)
        dockTargets.add(btnForward)
        dockTargets.add(btnMenu)
        dockTargets.add(urlInputLayout)
        // The volatile preview overlays the pill region while scrubbing, so
        // dock-background detection treats it as pill-owned, never outer dock.
        try {
            if (::scrubPreview.isInitialized) dockTargets.add(scrubPreview)
        } catch (_: Exception) {
        }
        attachPillScrubDetector()
        attachOuterDockDetector(view)
        attachGestureAccessibilityActions(btnWorkspaces)

        pendingUrl?.let {
            lastUrl = it
            urlBar.setText(it)
            pendingUrl = null
        }
        renderCollapsed()
        applyExpandedVisibility()
        if (pendingEmoji != null || pendingTabCount != null) {
            pendingEmoji?.let { emoji ->
                btnWorkspaces.text = emoji
            }
            pendingTabCount?.let { count ->
                btnTabs.text = count.toString()
            }
            applyWorkspaceTint(btnWorkspaces, pendingTheme, pendingPrivate)
            pendingCanGoBack?.let { applyHistoryNavEnabled(btnBack, it) }
            pendingCanGoForward?.let { applyHistoryNavEnabled(btnForward, it) }
            pendingEmoji = null
            pendingTabCount = null
            pendingCanGoBack = null
            pendingCanGoForward = null
            pendingTheme = com.flowlynx.browser.workspaces.WorkspaceTheme.THEME_SYSTEM
            pendingPrivate = false
        } else {
            pendingCanGoBack?.let { applyHistoryNavEnabled(btnBack, it) }
            pendingCanGoForward?.let { applyHistoryNavEnabled(btnForward, it) }
            if (pendingCanGoBack != null || pendingCanGoForward != null) {
                pendingCanGoBack = null
                pendingCanGoForward = null
            }
        }

        urlPill.setOnClickListener {
            expand()
        }
        btnSecurity.setOnClickListener {
            actionListener?.onSecurityInfoClicked()
        }

        urlBar.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO) {
                handleSubmit()
                true
            } else {
                false
            }
        }

        btnTabs.setOnClickListener {
            actionListener?.onTabsClick()
        }
        btnTabs.setOnLongClickListener {
            actionListener?.onTabsLongPress()
            true
        }

        btnWorkspaces.setOnClickListener {
            actionListener?.onWorkspaceClick()
        }
        btnWorkspaces.setOnLongClickListener {
            actionListener?.onWorkspaceLongPress()
            true
        }

        btnBack.setOnClickListener {
            actionListener?.onBackClicked()
        }
        btnBack.setOnLongClickListener {
            actionListener?.onBackLongPress()
            true
        }
        try {
            btnBack.tooltipText = getString(R.string.tooltip_back_history)
        } catch (_: Exception) {
        }

        btnForward.setOnClickListener {
            actionListener?.onForwardClicked()
        }
        btnForward.setOnLongClickListener {
            actionListener?.onForwardLongPress()
            true
        }
        try {
            btnForward.tooltipText = getString(R.string.tooltip_forward_history)
        } catch (_: Exception) {
        }

        btnMenu.setOnClickListener {
            actionListener?.onMenuClick()
        }
    }

    /**
     * Spec 3.3 pill scrub: collapsed-pill horizontal drag previews ordered
     * tabs with a floating volatile indicator + CLOCK_TICK per boundary.
     * Release activates once via the host; cancel (or return to start)
     * restores with no activation. Taps fall through to expand; the expanded
     * editor and single-tab pills never scrub.
     */
    @SuppressLint("ClickableViewAccessibility")
    private fun attachPillScrubDetector() {
        urlPill.setOnTouchListener { v, event ->
            if (DockGestures.shouldIgnoreDockGesture(expanded, startedInEditor = false)) {
                return@setOnTouchListener false
            }
            when (event?.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    scrubDownX = event.x
                    scrubDownY = event.y
                    scrubActive = false
                    scrubSteps = 0
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!scrubActive) {
                        val dx = event.x - scrubDownX
                        val dy = event.y - scrubDownY
                        if (DockGestures.lockAxis(dx, dy, touchSlopPx.toFloat()) !=
                            DockGestures.Axis.HORIZONTAL
                        ) {
                            return@setOnTouchListener false
                        }
                        // Single tab: no scrub; the tap proceeds to expand.
                        if (!UrlPill.isScrubbable(lastTabCount)) return@setOnTouchListener false
                        scrubActive = true
                        scrubSteps = 0
                        try {
                            v.parent?.requestDisallowInterceptTouchEvent(true)
                        } catch (_: Exception) {
                        }
                        showScrubPreview(0)
                    }
                    val steps = DockGestures.stepsFromDisplacement(event.x - scrubDownX, scrubStepPx)
                    if (steps != scrubSteps) {
                        scrubSteps = steps
                        showScrubPreview(steps)
                        tickHaptic(v)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!scrubActive) return@setOnTouchListener false
                    scrubActive = false
                    hideScrubPreview()
                    val steps = scrubSteps
                    scrubSteps = 0
                    if (DockGestures.shouldCommitScrub(steps, cancelled = false, lastTabCount)) {
                        actionListener?.onPillScrubCommit(steps)
                    } else {
                        actionListener?.onPillScrubCancel()
                    }
                    // Consumed: a scrub release never also expands the editor.
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    if (!scrubActive) return@setOnTouchListener false
                    scrubActive = false
                    hideScrubPreview()
                    scrubSteps = 0
                    actionListener?.onPillScrubCancel()
                    true
                }
                else -> false
            }
        }
    }

    /**
     * Spec 3.3 outer dock: drags starting outside pill/button targets lock
     * to one axis after slop. Horizontal release switches one adjacent
     * workspace (ends/cancel switch nothing); upward release opens the
     * existing tab-selection surface with no horizontal commit. Stays inside
     * dock bounds: system edges/Predictive Back are never captured, and the
     * expanded editor keeps first ownership of its drags.
     */
    @SuppressLint("ClickableViewAccessibility")
    private fun attachOuterDockDetector(root: View) {
        root.setOnTouchListener { v, event ->
            if (DockGestures.shouldIgnoreDockGesture(expanded, startedInEditor = false)) {
                return@setOnTouchListener false
            }
            when (event?.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val edgeMask = MotionEvent.EDGE_LEFT or MotionEvent.EDGE_RIGHT or
                        MotionEvent.EDGE_TOP or MotionEvent.EDGE_BOTTOM
                    if (event.edgeFlags and edgeMask != 0) {
                        dockDownValid = false
                        return@setOnTouchListener false
                    }
                    dockDownX = event.x
                    dockDownY = event.y
                    dockAxis = DockGestures.Axis.UNDECIDED
                    dockDownValid = !touchStartsInPillOrButton(v, event.x, event.y)
                    // Claim only outer-dock streams; children keep their taps.
                    dockDownValid
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!dockDownValid) return@setOnTouchListener false
                    if (dockAxis == DockGestures.Axis.UNDECIDED) {
                        dockAxis = DockGestures.lockAxis(
                            event.x - dockDownX,
                            event.y - dockDownY,
                            touchSlopPx.toFloat(),
                        )
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!dockDownValid) return@setOnTouchListener false
                    dockDownValid = false
                    val axis = dockAxis
                    dockAxis = DockGestures.Axis.UNDECIDED
                    when (axis) {
                        DockGestures.Axis.HORIZONTAL -> {
                            val dx = event.x - dockDownX
                            val direction = DockGestures.directionFromDx(dx)
                            if (direction != 0 &&
                                kotlin.math.abs(dx) >= touchSlopPx.toFloat()
                            ) {
                                actionListener?.onWorkspaceSwipe(direction)
                            }
                        }
                        DockGestures.Axis.VERTICAL -> {
                            val dy = event.y - dockDownY
                            if (DockGestures.isUpward(dy) &&
                                kotlin.math.abs(dy) >= touchSlopPx.toFloat()
                            ) {
                                actionListener?.onDockSwipeUp()
                            }
                        }
                        DockGestures.Axis.UNDECIDED -> {}
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    dockDownValid = false
                    dockAxis = DockGestures.Axis.UNDECIDED
                    false
                }
                else -> false
            }
        }
    }

    /** True when the dock-background touch starts inside a pill/button target. */
    private fun touchStartsInPillOrButton(root: View, x: Float, y: Float): Boolean {
        val rootLoc = IntArray(2)
        try {
            root.getLocationOnScreen(rootLoc)
        } catch (_: Exception) {
            return false
        }
        for (child in dockTargets) {
            try {
                if (child.visibility != View.VISIBLE) continue
                if (child.width <= 0 || child.height <= 0) continue
                val loc = IntArray(2)
                child.getLocationOnScreen(loc)
                val left = (loc[0] - rootLoc[0]).toFloat()
                val top = (loc[1] - rootLoc[1]).toFloat()
                if (x >= left && x < left + child.width && y >= top && y < top + child.height) {
                    return true
                }
            } catch (_: Exception) {
            }
        }
        return false
    }

    /**
     * Spec 3.3 TalkBack/keyboard single actions: Previous/Next Tab on the
     * pill, Previous/Next Workspace on the workspace target. They invoke the
     * same switch commands as the drags with identity/state announcements.
     */
    private fun attachGestureAccessibilityActions(btnWorkspaces: MaterialButton) {
        try {
            ViewCompat.addAccessibilityAction(
                urlPill,
                getString(R.string.action_prev_tab),
            ) { _, _ ->
                actionListener?.onPreviousTab()
                true
            }
            ViewCompat.addAccessibilityAction(
                urlPill,
                getString(R.string.action_next_tab),
            ) { _, _ ->
                actionListener?.onNextTab()
                true
            }
            val historyLabel = try {
                getString(R.string.action_show_history)
            } catch (_: Exception) {
                "Show history"
            }
            try {
                val back = view?.findViewById<MaterialButton>(R.id.btn_back)
                if (back != null) {
                    ViewCompat.addAccessibilityAction(back, historyLabel) { _, _ ->
                        actionListener?.onBackLongPress()
                        true
                    }
                }
            } catch (_: Exception) {
            }
            try {
                val forward = view?.findViewById<MaterialButton>(R.id.btn_forward)
                if (forward != null) {
                    ViewCompat.addAccessibilityAction(forward, historyLabel) { _, _ ->
                        actionListener?.onForwardLongPress()
                        true
                    }
                }
            } catch (_: Exception) {
            }
            ViewCompat.addAccessibilityAction(
                btnWorkspaces,
                getString(R.string.action_prev_workspace),
            ) { _, _ ->
                actionListener?.onPreviousWorkspace()
                true
            }
            ViewCompat.addAccessibilityAction(
                btnWorkspaces,
                getString(R.string.action_next_workspace),
            ) { _, _ ->
                actionListener?.onNextWorkspace()
                true
            }
        } catch (_: Exception) {
        }
    }

    /** Floating volatile preview (title/domain, never full URL/query). */
    private fun showScrubPreview(steps: Int) {
        try {
            if (!::scrubPreview.isInitialized) return
            val label = try {
                actionListener?.scrubPreviewLabel(steps)
            } catch (_: Exception) {
                null
            }
            val fallback = try {
                urlPill.text?.toString().orEmpty()
            } catch (_: Exception) {
                ""
            }
            val text = label?.takeIf { it.isNotBlank() } ?: fallback
            scrubPreview.text = text
            val announced = try {
                getString(R.string.scrub_preview_desc, text)
            } catch (_: Exception) {
                text
            }
            scrubPreview.contentDescription = announced
            if (scrubPreview.visibility != View.VISIBLE) {
                // Instant show/hide (0 ms motion): nothing to animate, so
                // reduced-motion needs no separate path here.
                scrubPreview.visibility = View.VISIBLE
            }
            scrubPreview.announceForAccessibility(announced)
        } catch (_: Exception) {
        }
    }

    private fun hideScrubPreview() {
        try {
            if (::scrubPreview.isInitialized) scrubPreview.visibility = View.GONE
        } catch (_: Exception) {
        }
    }

    /** CLOCK_TICK per scrub boundary, gated on the user haptic setting. */
    private fun tickHaptic(v: View) {
        try {
            if (!DockGestures.shouldPlayHaptic(v.isHapticFeedbackEnabled)) return
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        } catch (_: Exception) {
        }
    }

    /**
     * CONFIRM haptic for a committed workspace switch. The host calls this
     * only after a real switch (boundary/cancel performs no switch, so no
     * haptic fires there).
     */
    fun playConfirmHaptic() {
        try {
            val root = view ?: return
            if (!DockGestures.shouldPlayHaptic(root.isHapticFeedbackEnabled)) return
            root.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        } catch (_: Exception) {
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        // Privacy: query/full input text never enters saved state. The editor
        // is saveEnabled=false, and no input text is written here.
        try {
            outState.remove("url_bar")
            outState.remove("query")
            outState.remove("url_input")
        } catch (_: Exception) {
        }
        super.onSaveInstanceState(outState)
    }

    override fun onPause() {
        super.onPause()
        // A mid-gesture backgrounding must not leak an owned stream: drop
        // scrub/dock state and hide the volatile preview without committing.
        resetGestureState()
    }

    override fun onDestroyView() {
        resetGestureState()
        dockTargets.clear()
        listener = null
        super.onDestroyView()
    }

    /**
     * Drop in-flight scrub/dock ownership without firing any callback.
     * Cancel semantics apply: nothing was released, so nothing activates.
     */
    private fun resetGestureState() {
        scrubActive = false
        scrubSteps = 0
        dockDownValid = false
        dockAxis = DockGestures.Axis.UNDECIDED
        hideScrubPreview()
    }

    /**
     * Expansion entry point shared by the pill, lock-adjacent text, Compose
     * dock/side-rail taps, and URL-focus callbacks. Shows focused input with
     * the soft keyboard immediately (≤ 100 ms budget, no delayed posts for
     * the focus itself).
     */
    fun focusUrlInput() {
        expand()
    }

    /** True while the expanded editor owns input. */
    fun isUrlExpanded(): Boolean = expanded

    /** Spec 3.4 Activity-ordering entry point: true while the editor owns input. */
    fun isExpanded(): Boolean = expanded

    /** Last expand request time (monotonic ms); -1 before the first expand. */
    fun lastExpandRequestUptime(): Long = expandRequestUptime

    fun updateUrlText(url: String?) {
        val next = url ?: ""
        lastUrl = next
        if (::urlBar.isInitialized) {
            renderCollapsed()
            if (!expanded) {
                val current = urlBar.text?.toString()
                if (current != next) {
                    urlBar.setText(next)
                }
            }
        } else {
            pendingUrl = next
        }
    }

    /**
     * Expand in place: hide the pill, show the editor, focus with keyboard.
     * Focus is requested synchronously; keyboard show is posted once to the
     * already-attached view (no artificial delay).
     */
    private fun expand() {
        if (!startupReady) return
        expandRequestUptime = SystemClock.uptimeMillis()
        if (!::urlBar.isInitialized) return
        expanded = true
        applyExpandedVisibility()
        urlBar.post {
            try {
                urlBar.requestFocus()
            } catch (_: Exception) {
            }
            try {
                urlBar.selectAll()
            } catch (_: Exception) {
            }
            try {
                val imm = context?.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                imm?.showSoftInput(urlBar, InputMethodManager.SHOW_IMPLICIT)
            } catch (_: Exception) {
            }
        }
    }

    /** Collapse after submit: hide editor + keyboard, show pill. */
    private fun collapseAfterSubmit() {
        expanded = false
        applyExpandedVisibility()
        hideKeyboard()
        try {
            urlBar.clearFocus()
        } catch (_: Exception) {
        }
        renderCollapsed()
    }

    /** Back/cancel: restore the committed URL, hide keyboard, no history change. */
    fun cancelExpandedInput() {
        try {
            urlBar.setText(lastUrl)
        } catch (_: Exception) {
        }
        collapseAfterSubmit()
    }

    /** Router-null path from the host: brief local error, stays expanded. */
    fun showSubmitError() {
        if (!::urlBar.isInitialized) return
        if (!expanded) expand()
        try {
            val root = view ?: return
            Snackbar.make(root, R.string.url_router_error, Snackbar.LENGTH_SHORT).show()
        } catch (_: Exception) {
        }
    }

    private fun handleSubmit() {
        if (!::urlBar.isInitialized) return
        val raw = try {
            urlBar.text?.toString() ?: ""
        } catch (_: Exception) {
            ""
        }
        when (val decision = UrlPill.classifySubmit(raw)) {
            is UrlPill.SubmitDecision.NoopCollapse -> {
                // Empty/whitespace: silent collapse, no navigation, no session.
                collapseAfterSubmit()
            }
            is UrlPill.SubmitDecision.Navigate -> {
                actionListener?.onGoCLicked(raw)
                collapseAfterSubmit()
            }
            is UrlPill.SubmitDecision.RouterError -> {
                // Unresolvable: brief local error, stays expanded, no navigation.
                showSubmitError()
            }
        }
    }

    private fun applyExpandedVisibility() {
        if (!::urlBar.isInitialized) return
        try {
            if (expanded) {
                urlPill.visibility = View.GONE
                btnSecurity.visibility = View.GONE
                urlInputLayout.visibility = View.VISIBLE
            } else {
                urlPill.visibility = View.VISIBLE
                btnSecurity.visibility = View.VISIBLE
                urlInputLayout.visibility = View.GONE
            }
        } catch (_: Exception) {
        }
    }

    @SuppressLint("SetTextI18n")
    private fun renderCollapsed() {
        if (!::urlPill.isInitialized) return
        try {
            val domain = UrlPill.domainLabelFor(lastUrl)
            urlPill.text = domain.ifEmpty {
                try {
                    getString(R.string.url_hint)
                } catch (_: Exception) {
                    ""
                }
            }
            try {
                urlPill.contentDescription = getString(R.string.desc_url_pill_collapsed)
            } catch (_: Exception) {
            }
        } catch (_: Exception) {
        }
        try {
            val lock = UrlPill.lockStateFor(lastUrl, lastEngineSecure)
            btnSecurity.text = when (lock) {
                UrlPill.LockState.SECURE -> "🔒"
                UrlPill.LockState.NOT_SECURE -> "⚠"
                UrlPill.LockState.NONE -> "ⓘ"
            }
            btnSecurity.contentDescription = getString(
                when (lock) {
                    UrlPill.LockState.SECURE -> R.string.desc_lock_secure
                    UrlPill.LockState.NOT_SECURE -> R.string.desc_lock_insecure
                    UrlPill.LockState.NONE -> R.string.desc_lock_none
                },
            )
            btnSecurity.tooltipText = btnSecurity.contentDescription
        } catch (_: Exception) {
        }
    }

    private fun hideKeyboard() {
        try {
            val imm = context?.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.hideSoftInputFromWindow(urlBar.windowToken, 0)
        } catch (_: Exception) {
        }
    }

    fun updateToolbarButtons(
        emoji: String,
        tabCount: Int,
        theme: String = com.flowlynx.browser.workspaces.WorkspaceTheme.THEME_SYSTEM,
        isPrivate: Boolean = false,
    ) {
        // Spec 3.3: scrub gating (single tab never scrubs) follows the same
        // visible count shown on the badge.
        lastTabCount = tabCount
        val workspaceButton = view?.findViewById<MaterialButton>(R.id.btn_workspace)
        val tabsButton = view?.findViewById<MaterialButton>(R.id.btn_tabs)
        if (workspaceButton != null && tabsButton != null) {
            workspaceButton.text = emoji
            tabsButton.text = tabCount.toString()
            applyWorkspaceTint(workspaceButton, theme, isPrivate)
        } else {
            pendingEmoji = emoji
            pendingTabCount = tabCount
            pendingTheme = theme
            pendingPrivate = isPrivate
        }
    }

    /**
     * Back/Forward enabled state derived from the navigation delegate
     * ([FlowlynxApp.canGoBack]/[FlowlynxApp.canGoForward]). Never reads a
     * nonexistent `session.canGoBack` property.
     */
    fun updateNavigationEnabled(canGoBack: Boolean, canGoForward: Boolean) {
        val back = view?.findViewById<MaterialButton>(R.id.btn_back)
        val forward = view?.findViewById<MaterialButton>(R.id.btn_forward)
        if (back != null && forward != null) {
            applyHistoryNavEnabled(back, canGoBack)
            applyHistoryNavEnabled(forward, canGoForward)
        } else {
            pendingCanGoBack = canGoBack
            pendingCanGoForward = canGoForward
        }
    }

    /**
     * Spec 3.4 tap/long-press split: the view stays enabled so long-press
     * (and its TalkBack action) always fires — even at the oldest position or
     * on single-page tabs where the empty/current-only sheet is the only
     * history surface. Taps keep disabled visuals (dimmed) and gating
     * (non-clickable) when the direction cannot go.
     */
    private fun applyHistoryNavEnabled(button: MaterialButton, canGo: Boolean) {
        try {
            button.isEnabled = true
            button.isClickable = canGo
            button.alpha = if (canGo) 1f else NAV_DISABLED_ALPHA
        } catch (_: Exception) {
        }
    }

    private var pendingTheme: String =
        com.flowlynx.browser.workspaces.WorkspaceTheme.THEME_SYSTEM
    private var pendingPrivate: Boolean = false

    /** Pill/toolbar tint from the per-workspace theme; private keeps its secure identity. */
    private fun applyWorkspaceTint(
        workspaceButton: MaterialButton,
        theme: String,
        isPrivate: Boolean,
    ) {
        try {
            val dark = (context?.resources?.configuration?.uiMode
                ?.and(android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                ) == android.content.res.Configuration.UI_MODE_NIGHT_YES
            val tint = com.flowlynx.ui.theme.containerTintForTheme(theme, isPrivate, dark)
            workspaceButton.backgroundTintList =
                android.content.res.ColorStateList.valueOf(tint)
        } catch (_: Exception) {
            try {
                val dark = (context?.resources?.configuration?.uiMode
                    ?.and(android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                    ) == android.content.res.Configuration.UI_MODE_NIGHT_YES
                val fallback = com.flowlynx.ui.theme.containerTintForTheme(
                    com.flowlynx.browser.workspaces.WorkspaceTheme.THEME_SYSTEM,
                    isPrivate,
                    dark,
                )
                workspaceButton.backgroundTintList =
                    android.content.res.ColorStateList.valueOf(fallback)
            } catch (_: Exception) {
            }
        }
    }
}
