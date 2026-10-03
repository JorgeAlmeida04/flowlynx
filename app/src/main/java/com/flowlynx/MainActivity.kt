package com.flowlynx

import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.lifecycleScope
import com.flowlynx.browser.settings.PoolSettingsRow
import com.flowlynx.browser.storage.AppPreferences
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.flowlynx.browser.tabs.TabSessionCoordinator
import com.flowlynx.browser.tabs.TabsSheet
import com.flowlynx.browser.toolbar.ToolbarFragment
import com.flowlynx.browser.toolbar.ToolbarListener
import com.flowlynx.browser.workspaces.WorkspaceSheet
import com.google.android.material.color.DynamicColors
import com.google.android.material.snackbar.Snackbar
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView

class MainActivity : AppCompatActivity(), ToolbarListener, FlowlynxApp.UiCallbacks {

    private lateinit var coordinator: FlowlynxApp
    private lateinit var geckoView: GeckoView
    private lateinit var toolbarFragment: ToolbarFragment
    private var recoveryStatus: android.widget.TextView? = null
    private var emptyRecoveryCard: android.view.View? = null
    private var poolDialogShown: Boolean = false
    /** Single rolling Undo banner: at most one, reset per dismissal. */
    private var undoSnackbar: Snackbar? = null
    /**
     * Per-workspace selected-tab RAM map (private selections never reach
     * DataStore/Bundle; standard pointers stay owned by AppPreferences).
     */
    private val workspaceTabSelectionRam: MutableMap<String, Int> = mutableMapOf()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DynamicColors.applyToActivityIfAvailable(this)
        setContentView(R.layout.activity_main)

        coordinator = application as FlowlynxApp
        coordinator.ensureDefaultWorkspace()
        coordinator.uiCallbacks = this

        geckoView = findViewById(R.id.my_geckoview)
        recoveryStatus = findViewById(R.id.recovery_status)
        emptyRecoveryCard = findViewById(R.id.empty_recovery_card)
        findViewById<android.view.View>(R.id.btn_recovery_close)?.setOnClickListener {
            showEmptyRecovery(false)
            try {
                toolbarFragment.focusUrlInput()
            } catch (_: Exception) {
            }
        }
        toolbarFragment =
            supportFragmentManager.findFragmentById(R.id.toolbar_fragment) as ToolbarFragment
        toolbarFragment.listener = this

        // Fast interactive path: toolbar/URL input render immediately from
        // in-memory state without waiting for Room/DataStore/file IO,
        // network, or background hydration (800 ms reference target excludes
        // page completion and full DOM recovery).
        attachActiveSession()
        toolbarFragment.updateUrlText(coordinator.activeTabOrNull()?.currentUrl ?: "")
        toolbarFragment.updateToolbarButtons(
            coordinator.activeWorkspace().emoji,
            coordinator.visibleTabCount(),
            coordinator.activeWorkspace().theme,
            coordinator.activeWorkspace().isPrivate,
        )
        if (coordinator.activeTabOrNull()?.session == null) {
            toolbarFragment.focusUrlInput()
        }
        // Rotation destroys the banner but the batch lives in the Application:
        // re-show while a batch is pending (no-op otherwise).
        if (coordinator.pendingDismissCount() > 0) {
            showUndoSnackbar()
        }
        // Cold-start orchestrator runs off the fast path: hydrate standard
        // metadata, replay committed cleanup before exposing tabs, resolve
        // pointers with fallback, and initiate at most one foreground
        // session (background tabs stay SUSPENDED). Foreground attach with
        // deactivate-before-activate happens when ready.
        lifecycleScope.launch {
            runCatching { coordinator.performColdStartRecovery() }
            if (isFinishing || isDestroyed) return@launch
            attachActiveSession()
            toolbarFragment.updateUrlText(coordinator.activeTabOrNull()?.currentUrl ?: "")
            toolbarFragment.updateToolbarButtons(
                coordinator.activeWorkspace().emoji,
                coordinator.visibleTabCount(),
                coordinator.activeWorkspace().theme,
                coordinator.activeWorkspace().isPrivate,
            )
            if (coordinator.activeTabOrNull()?.session == null) {
                try {
                    toolbarFragment.focusUrlInput()
                } catch (_: Exception) {
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        try {
            val current =
                supportFragmentManager.findFragmentById(R.id.toolbar_fragment) as? ToolbarFragment
            if (current != null) {
                toolbarFragment = current
            }
        } catch (_: Exception) {
        }
        if (::toolbarFragment.isInitialized) {
            toolbarFragment.listener = this
        }
        if (::coordinator.isInitialized) {
            try {
                coordinator.activateForeground()
            } catch (_: Exception) {
            }
        }
    }

    override fun onDestroy() {
        if (::coordinator.isInitialized && coordinator.uiCallbacks === this) {
            coordinator.uiCallbacks = null
        }
        if (::toolbarFragment.isInitialized && toolbarFragment.listener === this) {
            toolbarFragment.listener = null
        }
        if (::geckoView.isInitialized) {
            try {
                geckoView.session?.setActive(false)
            } catch (_: Exception) {
            }
            try {
                geckoView.releaseSession()
            } catch (_: Exception) {
            }
        }
        super.onDestroy()
    }

    private fun attachSession(session: GeckoSession?) {
        // FLAG_SECURE precedes the first private frame: enable before attach
        // when the active workspace is private, retain while any private
        // content/preview is visible.
        updateSecureFlag()
        if (session == null) {
            try {
                geckoView.session?.setActive(false)
            } catch (_: Exception) {
            }
            try {
                geckoView.releaseSession()
            } catch (_: Exception) {
            }
            return
        }
        val current = try {
            geckoView.session
        } catch (_: Exception) {
            null
        }
        // Release-before-attach ordering: deactivate the old foreground and
        // release the old view before attaching/activating the target, so a
        // switch never shows two sessions at once.
        if (current != null && current !== session) {
            try {
                current.setActive(false)
            } catch (_: Exception) {
            }
            try {
                geckoView.releaseSession()
            } catch (_: Exception) {
            }
        }
        try {
            if (geckoView.session !== session) {
                geckoView.setSession(session)
            }
        } catch (_: Exception) {
            try {
                geckoView.releaseSession()
            } catch (_: Exception) {
            }
            try {
                geckoView.setSession(session)
            } catch (_: Exception) {
                return
            }
        }
        try {
            session.setActive(true)
        } catch (_: Exception) {
        }
    }

    private fun attachActiveSession() {
        rememberWorkspaceSelectionRam()
        attachSession(coordinator.activeTabOrNull()?.session)
        refreshRecoveryUi()
    }

    /**
     * FLAG_SECURE wiring: enabled before the first private frame and retained
     * while any private content/preview is visible (active private workspace
     * or active private tab). Fail closed: lookup failure defaults to secure.
     * Ordinary backgrounding retains RAM state (no purge here).
     */
    private fun updateSecureFlag(forceSecure: Boolean = false) {
        val activePrivate = try {
            val ws = coordinator.workspaces.getOrNull(coordinator.workspaceIndex)
                ?: return setSecure(true)
            ws.isPrivate || ws.activeTabOrNull()?.isPrivate == true
        } catch (_: Exception) {
            true
        }
        val secure = forceSecure || activePrivate
        setSecure(secure)
    }

    private fun setSecure(secure: Boolean) {
        try {
            if (secure) {
                window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
            } else {
                window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
            }
        } catch (_: Exception) {
        }
    }

    /** Record the per-workspace selected-tab index in RAM only. */
    private fun rememberWorkspaceSelectionRam() {
        try {
            val ws = coordinator.workspaces.getOrNull(coordinator.workspaceIndex) ?: return
            workspaceTabSelectionRam[ws.id.toString()] = ws.activeTabIndex
        } catch (_: Exception) {
        }
    }

    /** Drop a closed workspace id from the RAM selection map. */
    fun evictWorkspaceSelectionRam(workspaceId: String) {
        try {
            workspaceTabSelectionRam.remove(workspaceId)
        } catch (_: Exception) {
        }
    }

    /** No private ID/label/tab/pointer in saved-instance-state. */
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        try {
            val activePrivate = coordinator.workspaces
                .getOrNull(coordinator.workspaceIndex)?.isPrivate == true
            if (activePrivate) {
                // Process death discards private without callback: drop any
                // retained view-hierarchy state that could carry private URLs.
                outState.clear()
            }
        } catch (_: Exception) {
        }
    }

    private fun refreshToolbar() {
        val workspace = coordinator.activeWorkspace()
        toolbarFragment.updateUrlText(coordinator.activeTabOrNull()?.currentUrl ?: "")
        toolbarFragment.updateToolbarButtons(
            workspace.emoji,
            coordinator.visibleTabCount(),
            workspace.theme,
            workspace.isPrivate,
        )
        refreshRecoveryUi()
    }

    /** Honest loading text by actual recovery quality; empty card when NONE. */
    private fun refreshRecoveryUi() {
        val tab = coordinator.activeTabOrNull()
        val quality = tab?.recoveryQuality
        val hasSession = tab?.session != null
        // Suspended targets show async Restoring/Reloading treatment (same
        // honest text the switch command posts); resident targets show live
        // loading text only; NONE shows the empty card with URL input.
        val text = if (tab != null && !hasSession &&
            (quality == com.flowlynx.browser.recovery.RecoveryQuality.CHECKPOINT ||
                quality == com.flowlynx.browser.recovery.RecoveryQuality.RELOAD_ONLY)
        ) {
            suspendedTextFor(hasSession, quality)
        } else {
            quality?.let { coordinator.loadingTextFor(it) }
        }
        showRecoveryLoading(text)
        val showEmpty = tab != null && tab.session == null &&
            (quality == null || quality == com.flowlynx.browser.recovery.RecoveryQuality.NONE)
        showEmptyRecovery(showEmpty)
    }

    private fun showRecoveryLoading(text: String?) {
        runOnUiThread {
            val view = recoveryStatus ?: return@runOnUiThread
            if (text.isNullOrEmpty()) {
                view.visibility = android.view.View.GONE
            } else {
                view.text = text
                view.contentDescription = text
                view.visibility = android.view.View.VISIBLE
            }
        }
    }

    private fun showEmptyRecovery(show: Boolean) {
        runOnUiThread {
            val card = emptyRecoveryCard ?: return@runOnUiThread
            card.visibility = if (show) android.view.View.VISIBLE else android.view.View.GONE
        }
    }

    override fun onGoCLicked(url: String) {
        coordinator.navigate(url)
        attachActiveSession()
        refreshToolbar()
    }

    override fun onBackClicked() {
        coordinator.goBack()
    }

    override fun onForwardClicked() {
        coordinator.goForward()
    }

    override fun onMenuClick() {
        showPoolSettings()
    }

    /** Overflow menu entry: downward-only resident-pool override (UX-DR25). */
    private fun showPoolSettings() {
        if (poolDialogShown) return
        val app = coordinator
        val prefs = app.appPreferences
        if (prefs == null) {
            Toast.makeText(this, "Settings unavailable right now.", Toast.LENGTH_SHORT).show()
            return
        }
        poolDialogShown = true
        lifecycleScope.launch {
            val stored = try {
                prefs.maxActiveSessions.first()
            } catch (_: Exception) {
                AppPreferences.DEFAULT_MAX_ACTIVE_SESSIONS
            }
            val tier = app.deviceTier
            val latched = app.pressureLatched
            val composeView = ComposeView(this@MainActivity).apply {
                setContent {
                    // Stateful so the radio recomposes immediately on write
                    // without waiting for the DataStore flow round-trip.
                    var current by remember(stored) { mutableStateOf(stored) }
                    PoolSettingsRow(
                        storedOverride = current,
                        deviceTier = tier,
                        pressureLatched = latched,
                        onOverrideChange = { next ->
                            current = next
                            lifecycleScope.launch {
                                runCatching { prefs.setMaxActiveSessions(next) }
                            }
                        },
                    )
                }
            }
            MaterialAlertDialogBuilder(this@MainActivity)
                .setTitle("Resident sessions")
                .setView(composeView)
                .setPositiveButton("Done", null)
                .setOnDismissListener {
                    poolDialogShown = false
                    try {
                        composeView.disposeComposition()
                    } catch (_: Exception) {
                    }
                }
                .show()
        }
    }

    /**
     * Honest suspended label from residency + recovery quality: a nonresident
     * tab with a checkpoint restores (`Restoring page…`), with only a safe
     * URL reloads (`Reloading page…`), otherwise it is simply suspended.
     * Matches the async treatment posted by the workspace-switch command.
     */
    private fun suspendedTextFor(
        hasSession: Boolean,
        quality: com.flowlynx.browser.recovery.RecoveryQuality?,
    ): String? = coordinator.loadingTextFor(quality)

    override fun onTabsClick() {
        val sheet = TabsSheet(
            tabs = coordinator.activeWorkspace().tabs,
            onTabSelected = { index ->
                coordinator.switchToTab(index)
                attachActiveSession()
                refreshToolbar()
            },
            onNewTabClicked = {
                coordinator.createTab()
                attachActiveSession()
                refreshToolbar()
            },
            onTabClosed = { index ->
                val closingActive =
                    index == coordinator.activeWorkspace().activeTabIndex
                val closingSession = coordinator.activeWorkspace().tabs.getOrNull(index)?.session
                coordinator.closeTab(index)
                if (closingActive && closingSession != null && geckoView.session === closingSession) {
                    try {
                        geckoView.releaseSession()
                    } catch (_: Exception) {
                    }
                }
                attachActiveSession()
                refreshToolbar()
                showUndoSnackbar()
            },
            onTabDuplicated = { index ->
                coordinator.duplicateTab(index)
                attachActiveSession()
                refreshToolbar()
            },
            onTabMoved = { from, to ->
                coordinator.moveTab(from, to)
                refreshToolbar()
            },
            onCloseAllClicked = {
                val activeSession = coordinator.activeTabOrNull()?.session
                coordinator.closeAllTabs()
                // Detach the released foreground view; empty workspace keeps URL focus.
                if (activeSession != null) {
                    try {
                        if (geckoView.session === activeSession) geckoView.releaseSession()
                    } catch (_: Exception) {
                    }
                }
                attachActiveSession()
                refreshToolbar()
                showUndoSnackbar()
            },
        )
        sheet.show(supportFragmentManager, "TabsSheet")
    }

    /**
     * Single rolling Undo banner rooted at the Activity: `Tab closed · UNDO`
     * / `N tabs closed · UNDO ALL` for 4000 ms monotonic, reset per dismissal
     * with no overlapping banners. TalkBack announces the single banner once.
     */
    private fun showUndoSnackbar() {
        val count = try {
            coordinator.pendingDismissCount()
        } catch (_: Exception) {
            0
        }
        if (count <= 0) return
        val root = findViewById<android.view.View>(android.R.id.content) ?: return
        val banner = coordinator.undoBannerText()
        // Split banner into message + action for TalkBack-once announcement.
        val parts = banner.split(" · ")
        val message = parts.getOrNull(0) ?: banner
        val actionLabel = parts.getOrNull(1) ?: "UNDO"
        try {
            undoSnackbar?.dismiss()
        } catch (_: Exception) {
        }
        val bar = Snackbar.make(root, message, TabSessionCoordinator.UNDO_WINDOW_MILLIS.toInt())
        try {
            // Single announcement: message + action in one live-region event.
            bar.view.contentDescription = banner
        } catch (_: Exception) {
        }
        bar.setAction(actionLabel) {
            try {
                coordinator.undoPendingDismissals()
            } catch (_: Exception) {
            }
            attachActiveSession()
            refreshToolbar()
        }
        bar.addCallback(object : Snackbar.Callback() {
            override fun onDismissed(transientBottomBar: Snackbar?, event: Int) {
                if (transientBottomBar !== undoSnackbar) return
                undoSnackbar = null
                // Commit ownership sits with the coordinator's monotonic timer:
                // only the banner timeout commits here. The action already
                // undid (empty batch), and swipe/manual/consecutive dismissals
                // (e.g. rotation, rolling reset) must not commit.
                if (event == DISMISS_EVENT_TIMEOUT) {
                    try {
                        coordinator.commitPendingDismissals()
                    } catch (_: Exception) {
                    }
                    attachActiveSession()
                    refreshToolbar()
                }
            }
        })
        undoSnackbar = bar
        try {
            bar.show()
        } catch (_: Exception) {
            undoSnackbar = null
        }
    }

    override fun onWorkspaceClick() {
        // Mixed-sheet secure retention: any private row keeps FLAG_SECURE
        // while the sheet (with private previews/rows) is visible.
        val hasPrivateRow = coordinator.workspaces.any { it.isPrivate }
        if (hasPrivateRow) updateSecureFlag(forceSecure = true)
        val sheet = WorkspaceSheet(
            workspaces = coordinator.workspaces,
            activeWorkspaceIndex = coordinator.workspaceIndex,
            onWorkspaceSwitched = { index ->
                coordinator.switchToWorkspace(index)
                attachActiveSession()
                refreshToolbar()
            },
            onNewWorkspaceClicked = {
                coordinator.createWorkspace()
                attachActiveSession()
                refreshToolbar()
            },
            onCreateWorkspace = { name, emoji, theme ->
                try {
                    coordinator.createWorkspace(name, emoji, theme)
                } catch (e: Exception) {
                    val msg = e.message?.takeIf { it.isNotBlank() } ?: "Could not create workspace."
                    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                }
                attachActiveSession()
                refreshToolbar()
            },
            onCreatePrivateWorkspace = { name, emoji, theme ->
                try {
                    coordinator.createPrivateWorkspace(name, emoji, theme)
                } catch (e: Exception) {
                    val msg = e.message?.takeIf { it.isNotBlank() } ?: "Could not create workspace."
                    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                }
                attachActiveSession()
                refreshToolbar()
            },
            onRenameWorkspace = { index, name, emoji, theme ->
                val id = coordinator.workspaces.getOrNull(index)?.id
                if (id == null) {
                    Toast.makeText(this, "Workspace not found.", Toast.LENGTH_SHORT).show()
                } else if (!coordinator.renameWorkspace(id, name, emoji, theme)) {
                    Toast.makeText(this, "Could not save workspace.", Toast.LENGTH_SHORT).show()
                }
                refreshToolbar()
            },
            onMoveWorkspace = { from, to ->
                coordinator.reorderWorkspaces(from, to)
                refreshToolbar()
            },
            onDeleteWorkspace = { index ->
                val target = coordinator.workspaces.getOrNull(index)
                if (target == null) {
                    Toast.makeText(this, "Workspace not found.", Toast.LENGTH_SHORT).show()
                    false
                } else if (target.isPrivate) {
                    // Private confirm-close lives in-sheet; this path is a
                    // fallback that purges RAM-only with no disk artifact.
                    val isActiveTarget = index == coordinator.workspaceIndex
                    val doomed = target.tabs.mapNotNull { it.session }.toSet() +
                        setOfNotNull(coordinator.activeTabOrNull()?.session?.takeIf { isActiveTarget })
                    val closed = coordinator.closePrivateWorkspace(target.id)
                    if (!closed) {
                        Toast.makeText(this, "Could not close private workspace.", Toast.LENGTH_SHORT).show()
                        false
                    } else {
                        evictWorkspaceSelectionRam(target.id.toString())
                        try {
                            val current = geckoView.session
                            if (current != null && current in doomed) geckoView.releaseSession()
                        } catch (_: Exception) {
                        }
                        attachActiveSession()
                        refreshToolbar()
                        true
                    }
                } else {
                    val isActiveTarget = index == coordinator.workspaceIndex
                    val doomedSession = target.tabs.mapNotNull { it.session }.toSet() +
                        setOfNotNull(coordinator.activeTabOrNull()?.session?.takeIf { isActiveTarget })
                    val deleted = coordinator.deleteWorkspace(target.id)
                    if (!deleted) {
                        Toast.makeText(
                            this,
                            "Cannot delete the last workspace.",
                            Toast.LENGTH_SHORT,
                        ).show()
                        false
                    } else {
                        // Detach the view if it showed a session from the deleted workspace.
                        try {
                            val current = geckoView.session
                            if (current != null && current in doomedSession) {
                                geckoView.releaseSession()
                            }
                        } catch (_: Exception) {
                        }
                        attachActiveSession()
                        refreshToolbar()
                        true
                    }
                }
            },
            onClosePrivateWorkspace = { index ->
                val target = coordinator.workspaces.getOrNull(index)
                if (target == null) {
                    Toast.makeText(this, "Workspace not found.", Toast.LENGTH_SHORT).show()
                    false
                } else {
                    val isActiveTarget = index == coordinator.workspaceIndex
                    val doomed = target.tabs.mapNotNull { it.session }.toSet() +
                        setOfNotNull(coordinator.activeTabOrNull()?.session?.takeIf { isActiveTarget })
                    val closed = coordinator.closePrivateWorkspace(target.id)
                    if (!closed) {
                        Toast.makeText(this, "Could not close private workspace.", Toast.LENGTH_SHORT).show()
                        false
                    } else {
                        evictWorkspaceSelectionRam(target.id.toString())
                        try {
                            val current = geckoView.session
                            if (current != null && current in doomed) geckoView.releaseSession()
                        } catch (_: Exception) {
                        }
                        attachActiveSession()
                        refreshToolbar()
                        true
                    }
                }
            },
        )
        sheet.show(supportFragmentManager, "WorkspacesSheet")
        try {
            // Mixed-sheet retention clears back to active-workspace state on dismiss.
            sheet.dialog?.setOnDismissListener { updateSecureFlag() }
        } catch (_: Exception) {
        }
    }

    override fun onUrlChanged(url: String?) {
        runOnUiThread {
            toolbarFragment.updateUrlText(url)
        }
    }

    override fun onToolbarStateChanged(emoji: String, tabCount: Int, theme: String, isPrivate: Boolean) {
        runOnUiThread {
            toolbarFragment.updateToolbarButtons(emoji, tabCount, theme, isPrivate)
        }
    }

    override fun onFocusUrlInput() {
        runOnUiThread {
            try {
                toolbarFragment.focusUrlInput()
            } catch (_: Exception) {
            }
        }
    }

    override fun onDuplicateBlocked(reason: String) {
        runOnUiThread {
            try {
                Toast.makeText(this, reason, Toast.LENGTH_LONG).show()
            } catch (_: Exception) {
            }
        }
    }

    override fun onRecoveryLoading(text: String?) {
        showRecoveryLoading(text)
    }

    override fun onEmptyRecoveryChanged(show: Boolean) {
        showEmptyRecovery(show)
    }
}
