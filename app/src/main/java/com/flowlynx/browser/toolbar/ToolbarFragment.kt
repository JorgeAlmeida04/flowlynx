package com.flowlynx.browser.toolbar

import android.annotation.SuppressLint
import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.activity.OnBackPressedCallback
import androidx.fragment.app.Fragment
import com.flowlynx.R
import com.google.android.material.button.MaterialButton
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

class ToolbarFragment : Fragment(R.layout.tool_bar) {
    var listener: ToolbarListener? = null

    private lateinit var urlBar: TextInputEditText
    private lateinit var urlInputLayout: TextInputLayout
    private lateinit var urlPill: MaterialButton
    private lateinit var btnSecurity: MaterialButton
    private var pendingUrl: String? = null
    private var pendingEmoji: String? = null
    private var pendingTabCount: Int? = null
    private var pendingCanGoBack: Boolean? = null
    private var pendingCanGoForward: Boolean? = null

    /** Last committed page URL (domain source + cancel-restore value). RAM only. */
    private var lastUrl: String = ""

    /** Collapsed (pill) vs expanded (editor) state. */
    private var expanded: Boolean = false

    /** Monotonic time of the last expand request (timing-contract probe). */
    private var expandRequestUptime: Long = -1L

    /**
     * Back-cancel: enabled only while expanded. First Back cancels editing
     * and hides the keyboard with no page-history or workspace change.
     */
    private val backCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            if (UrlPill.shouldConsumeBack(expanded)) {
                cancelExpandedInput()
            }
        }
    }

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

        try {
            requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, backCallback)
        } catch (_: Exception) {
        }
        backCallback.isEnabled = expanded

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
            pendingCanGoBack?.let { btnBack.isEnabled = it }
            pendingCanGoForward?.let { btnForward.isEnabled = it }
            pendingEmoji = null
            pendingTabCount = null
            pendingCanGoBack = null
            pendingCanGoForward = null
            pendingTheme = com.flowlynx.browser.workspaces.WorkspaceTheme.THEME_SYSTEM
            pendingPrivate = false
        } else {
            pendingCanGoBack?.let { btnBack.isEnabled = it }
            pendingCanGoForward?.let { btnForward.isEnabled = it }
            if (pendingCanGoBack != null || pendingCanGoForward != null) {
                pendingCanGoBack = null
                pendingCanGoForward = null
            }
        }

        urlPill.setOnClickListener {
            expand()
        }
        btnSecurity.setOnClickListener {
            listener?.onSecurityInfoClicked()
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
            listener?.onTabsClick()
        }
        btnTabs.setOnLongClickListener {
            listener?.onTabsLongPress()
            true
        }

        btnWorkspaces.setOnClickListener {
            listener?.onWorkspaceClick()
        }
        btnWorkspaces.setOnLongClickListener {
            listener?.onWorkspaceLongPress()
            true
        }

        btnBack.setOnClickListener {
            listener?.onBackClicked()
        }

        btnForward.setOnClickListener {
            listener?.onForwardClicked()
        }

        btnMenu.setOnClickListener {
            listener?.onMenuClick()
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

    override fun onDestroyView() {
        listener = null
        try {
            backCallback.isEnabled = false
            backCallback.remove()
        } catch (_: Exception) {
        }
        super.onDestroyView()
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
        expandRequestUptime = SystemClock.uptimeMillis()
        if (!::urlBar.isInitialized) return
        expanded = true
        applyExpandedVisibility()
        try {
            backCallback.isEnabled = true
        } catch (_: Exception) {
        }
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
        try {
            backCallback.isEnabled = false
        } catch (_: Exception) {
        }
        hideKeyboard()
        try {
            urlBar.clearFocus()
        } catch (_: Exception) {
        }
        renderCollapsed()
    }

    /** Back/cancel: restore the committed URL, hide keyboard, no history change. */
    private fun cancelExpandedInput() {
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
                listener?.onGoCLicked(raw)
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
            val lock = UrlPill.lockStateFor(lastUrl)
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
            back.isEnabled = canGoBack
            forward.isEnabled = canGoForward
        } else {
            pendingCanGoBack = canGoBack
            pendingCanGoForward = canGoForward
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
